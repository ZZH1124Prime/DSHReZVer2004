package io.github.dshrezver2004.phone;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import java.util.concurrent.Executor;
import javax.net.ssl.SSLException;

/** One process, one authenticated peer and at most one subscription.
 * No boot receiver, alarm, screen lock, background discovery or prompt replay. */
public final class Continuity extends Service {
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final String CHANNEL="ongoing";
    private static final int ID=23;
    private static Continuity service;
    private static boolean remote,starting;
    private static int calls;
    private static volatile Link link;
    private static String exhausted="";
    private static int wanted(){
        return (remote?ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE:0)|
               (calls>0?ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC:0);
    }
    // Arming starts only from an explicit foreground connection or a local send.
    static void connected(Context c,boolean enabled){
        if(!enabled)foreground();
        if(enabled==remote&&(!enabled||service!=null||starting))return;
        remote=enabled;
        if(enabled)exhausted="";
        apply(c);
    }
    static void local(Context c,boolean begin){
        calls=Math.max(0,calls+(begin?1:-1));apply(c);
    }
    private static void apply(Context c){
        if(service!=null){service.update();return;}
        if(wanted()!=0&&!starting){
            try{starting=true;c.startForegroundService(new Intent(c,Continuity.class));}
            catch(RuntimeException denied){starting=false;}
        }
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        service=this;starting=false;update();return START_NOT_STICKY;
    }
    private void update(){
        int type=wanted();
        if(type==0){stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return;}
        NotificationManager manager=getSystemService(NotificationManager.class);
        NotificationChannel channel=new NotificationChannel(CHANNEL,"后台连接与生成",NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);channel.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);manager.createNotificationChannel(channel);
        PendingIntent show=PendingIntent.getActivity(this,0,new Intent(this,Phone.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.rez_notice)
            .setContentTitle("DSHReZVer2004").setContentText(calls>0?"正在生成":link!=null&&link.attempts>0?"正在重连":"远程连接中")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_SERVICE)
            .setOnlyAlertOnce(true).setOngoing(true).setContentIntent(show).build();
        try{
            if(Build.VERSION.SDK_INT>=29)startForeground(ID,n,type);else startForeground(ID,n);
        }catch(RuntimeException denied){stopSelf();}
    }
    @Override public void onTimeout(int id,int type){
        // Android 15 may exhaust the data-sync allowance. No automatic restart.
        foreground();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();
    }
    @Override public void onDestroy(){
        if(service==this){service=null;starting=false;foreground();}
        super.onDestroy();
    }
    static boolean exhausted(Host.State s){return s!=null&&exhausted.equals(s.route(""));}
    static void foreground(){
        Link prior=link;link=null;Nearby.idleLoss=null;
        if(prior!=null)prior.release();
    }
    static boolean owns(){return link!=null;}
    static boolean transfer(Context c,DeviceSpace directory,Executor serial,Host.State state,
                            Host.Snapshot page,Follow feed,int retries){
        if(link!=null)return true;
        if(!remote||!state.paired()||service==null&&!starting)return false;
        Link next=new Link(c.getApplicationContext(),directory,serial,state,page);
        link=next;next.attempts=retries;next.feed=feed;
        if(feed!=null){
            feed.handoff(next);
            if(!feed.healthy())next.retry();
        }else if(!next.sid.isEmpty())next.attach(false);
        else next.idle();
        return true;
    }
    // All state transitions occur on MAIN. Only paired reads run on the same
    // serial executor as DeviceSpace. No references to Activities or View trees.
    static final class Link implements Follow.Listener {
        final DeviceSpace vault;
        final Executor serial;
        final String owner,sid,route;
        String endpoint,pin;
        final Notices notices;
        final Context app;
        long baseline;
        int attempts,epoch;
        Follow feed;
        Runnable timer;
        volatile boolean released;
        Link(Context app,DeviceSpace vault,Executor serial,Host.State state,Host.Snapshot s){
            this.app=app;this.vault=vault;this.serial=serial;notices=new Notices(app);
            endpoint=state.endpoint;pin=state.pin;owner=state.route("");sid=s==null?"":s.id;route=state.route(sid);baseline=s==null?-1:s.cursor;
        }
        void release(){
            released=true;epoch++;
            if(timer!=null)MAIN.removeCallbacks(timer);
            if(feed!=null)feed.close();feed=null;
        }
        void idle(){
            // Idle LAN/RFCOMM carrier already handles its own keepalive.
            // Only a physical close requests a reconnect. No polling.
            Nearby.idleLoss=(address,identity)->MAIN.post(()->{
                if(link==this&&feed==null&&endpoint.equals(address)&&pin.equals(identity))retry();
            });
        }
        void retry(){
            if(link!=this||timer!=null)return;
            epoch++;Nearby.idleLoss=null;
            if(feed!=null)feed.close();feed=null;
            if(attempts>=Host.RECONNECT_LIMIT){end();return;}
            int delay=900<<attempts++;
            timer=()->{timer=null;attach(true);};
            MAIN.postDelayed(timer,delay);
            if(service!=null)service.update();
        }
        void end(){
            if(link!=this)return;
            exhausted=owner;connected(app,false);
        }
        void attach(boolean retry){
            if(link!=this)return;
            final int at=++epoch;
            serial.execute(()->{
                if(released)return;
                try{
                    Host h=vault.open();
                    if(vault.paused()||!h.state.paired()||!owner.equals(h.state.route(""))){MAIN.post(this::end);return;}
                    if(retry)h.reconnect(attempts-1);
                    if(released)return;
                    if(sid.isEmpty()){MAIN.post(()->{if(link==this&&at==epoch){endpoint=h.state.endpoint;pin=h.state.pin;attempts=0;idle();if(service!=null)service.update();}});return;}
                    // Browsing history clears the selected sid. A background
                    // observer may still read its own authenticated room, but
                    // must never replace the selection or consume its receipt.
                    Host observer=new Host(h.state.reader(),ignored->{});
                    observer.state.sid=sid;observer.preview=true;
                    Host.Snapshot latest=observer.read(sid,6);
                    MAIN.post(()->{
                        if(link!=this||at!=epoch)return;
                        if(latest.completed>baseline)completed(latest.completed);
                        baseline=latest.cursor;
                        try{feed=new Follow(observer,latest,this,true,"");feed.start();}
                        catch(Exception e){retry();}
                    });
                }catch(Host.Failure|SSLException terminal){MAIN.post(this::end);}
                catch(Exception failure){MAIN.post(()->{if(at==epoch)retry();});}
            });
        }
        public void ready(long cursor){MAIN.post(()->{
            if(link!=this)return;
            // A read and a subscription may straddle a completed turn.
            if(cursor>baseline)baseline=cursor;
            if(attempts>0&&service!=null){attempts=0;service.update();}
        });}
        public void other(String room,long seq,boolean done){
            if(done)MAIN.post(()->notices.complete(room,seq,false));
        }
        public void completed(long seq){MAIN.post(()->{
            if(link==this)notices.complete(route,seq,false);
        });}
        public void update(Follow.Part part,String status){/* DSH persists the authoritative stream. */}
        public void pending(Follow.Approval approval){MAIN.post(()->{if(link==this)notices.review(approval);});}
        public void sync(){}
        public void lost(){MAIN.post(()->{if(link==this)retry();});}
    }
}
