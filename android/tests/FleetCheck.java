package io.github.dshrezver2004.phone;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import static io.github.dshrezver2004.phone.Smoke.*;

/** The five production TLS listeners and network mappings are all local fixtures. */
public final class FleetCheck{
    static final int N=5;
    static final String[] keys=new String[N],pins=new String[N],routes=new String[N];
    static final int[] ports=new int[N];
    static final SpaceSmoke.Disk disk=new SpaceSmoke.Disk();
    static DeviceSpace space=new DeviceSpace(disk,Takeover::reconcile);
    static String sid="";
    static String ip(int i){return "192.168.8."+(100+i);}
    static Host use(int i)throws Exception{
        check(space.activate(keys[i],false,false));Nearby.idle();
        Host h=space.open();h.reconnect(0);check(routes[i].equals(h.state.route(sid)));
        return h;
    }
    static void inspect(Host h,int i)throws Exception{
        Host.Snapshot s=finished(h,sid);
        check(s.title.equals("Host "+i)&&s.route.equals(routes[i])&&!h.state.uncertain());
        for(int j=0;j<N;j++)check(transcript(s).contains("from-host-"+j)==(i==j));
    }
    public static void main(String[] args)throws Exception{
        Thread.setDefaultUncaughtExceptionHandler((t,e)->{e.printStackTrace();System.exit(1);});
        Nearby.foreground=true;
        Nearby.lan=a->{
            int index=Integer.parseInt(a.substring(a.lastIndexOf('.')+1))-100;
            if(ports[index]<1)throw new ConnectException();
            return new Socket("127.0.0.1",ports[index]);
        };
        for(int i=0;i<N;i++){
            String[] row=replies.readLine().split(" ");
            pins[i]=row[1];ports[i]=Integer.parseInt(row[0]);
            if(i==0)sid=row[3];else check(row[3].equals(sid));
            Host.State s=Host.authenticate("lan://"+ip(i),row[2].toCharArray(),"",pins[i]);
            space.enroll(s,i>0,space.open().state.route(""));
            keys[i]=SpaceSmoke.active(space);
            Host h=space.open();h.identify();h.state.sid=sid;h.save();routes[i]=h.state.route(sid);
            check(finished(h,sid).title.equals("Host "+i));
            Nearby.idle();
        }
        check(new HashSet<>(Arrays.asList(routes)).size()==N);
        System.out.println("PASS five real TLS identities, independent credentials and identical session IDs");
        // Let A's reply reach the app only after B has opened the same session id.
        Host first=use(0);Host.Snapshot snapshot=finished(first,sid);
        CountDownLatch ack=new CountDownLatch(1),late=new CountDownLatch(1);
        Host delayed=new Host(first.state,s->{
            if(s.request.isEmpty()){
                ack.countDown();
                try{check(late.await(10,TimeUnit.SECONDS));}catch(InterruptedException ex){throw new IOException(ex);}
            }
            first.save();
        });
        FutureTask<Boolean> peer=new FutureTask<>(()->{
            try{delayed.submit(snapshot,"Android 一 from-host-0",false);return false;}
            catch(Host.Failure f){return f.getMessage().contains("已忽略旧回执");}
        });
        new Thread(peer).start();
        check(ack.await(8,TimeUnit.SECONDS));
        Host second=use(1);
        try{second.submit(snapshot,"wrong peer",false);throw new AssertionError();}catch(Host.Failure expected){}
        second.submit(finished(second,sid),"Android 二 from-host-1",false);
        late.countDown();check(peer.get(4,TimeUnit.SECONDS));
        for(int i=2;i<N;i++){
            Host h=use(i);
            h.submit(finished(h,sid),"Android 二 from-host-"+i,false);
        }
        space=new DeviceSpace(disk,Takeover::reconcile);
        check(space.rows(0).get(0).unsettled);
        for(int i=0;i<N;i++)inspect(use(i),i);
        System.out.println("PASS late acknowledgement after switch, overlapping replies, cold receipt recovery, foreign snapshot denied");
        long[] times=new long[30];
        for(int i=0;i<times.length;i++){
            long start=System.nanoTime();
            inspect(use(i%N),i%N);
            times[i]=(System.nanoTime()-start)/1000;
        }
        Arrays.sort(times);
        System.out.println("PASS 30 full switches with RPC readback p50/p95 us "+times[15]+"/"+times[28]);
        Host h=use(3);
        Takeover lease=new Takeover(sid);lease.request(h);
        int saved=ports[3];ports[3]=0;Nearby.idle();
        check(!space.activate(keys[2],false,false));
        check(space.rows(0).get(3).unsettled);
        inspect(space.open(),2);
        ports[3]=saved;long start=System.nanoTime();
        space.activate(keys[3],false,false);Nearby.idle();h=space.open();
        Takeover.reconcile(h);h.reconnect(0);inspect(h,3);
        check(!Takeover.active(lease.call(h,"status")));
        System.out.println("PASS offline lease reconciliation and readback us "+(System.nanoTime()-start)/1000);
        System.out.println("ROTATE 3");String rotated=replies.readLine();
        try{space.reroute(keys[3],ip(3));throw new AssertionError();}
        catch(Host.Failure revoked){check(revoked.unauthorized);}
        h=space.open();check(!h.state.paired());
        Host.State fresh=Host.authenticate("lan://"+ip(3),rotated.toCharArray(),h.state.hostId,pins[3]);
        space.enroll(fresh,false,h.state.route(""));check(!routes[3].equals(fresh.route(sid)));routes[3]=fresh.route(sid);
        for(int i=0;i<N;i++)inspect(use(i),i);
        System.out.println("PASS one rotated password, same Host and session, new device, four unrelated identities unchanged");
        use(0);Nearby.idle();int swap=ports[0];ports[0]=ports[1];ports[1]=swap;
        try{space.open().reconnect(0);throw new AssertionError();}catch(Host.Failure changed){check(changed.getMessage().contains("指纹"));}
        check(space.open().state.paired());
        System.out.println("PASS mismatched TLS pin rejected before automatic reconnect");
        space.reroute(keys[0],ip(1));inspect(use(0),0);
        space.activate(keys[1],false,false);Nearby.idle();
        space.reroute(keys[1],ip(0));inspect(use(1),1);
        for(int i=0;i<N;i++)inspect(use(i),i);
        System.out.println("PASS two swapped private IP addresses, pin and original Host still required");
        h=use(4);Nearby.idle();
        System.out.println("CERT 4");int previous=ports[4];ports[4]=Integer.parseInt(replies.readLine());
        try{h.reconnect(0);throw new AssertionError();}catch(Host.Failure mismatch){check(mismatch.getMessage().contains("指纹"));}
        check(space.open().state.pin.equals(pins[4]));
        ports[4]=previous;inspect(use(4),4);
        System.out.println("PASS changed certificate on same Host and address refused; trusted pin retained");
        String[] extra=new String[N];
        for(int i=0;i<N;i++){
            h=use(i);Host stale=space.open();Host.Snapshot old=h.read(sid,60);
            check(h.newConversation(true));extra[i]=h.state.sid;
            check(!sid.equals(extra[i])&&h.list().size()==2);
            try{stale.save();throw new AssertionError("stale same-Host save");}catch(Host.Failure expected){}
            try{h.submit(old,"stale room",false);throw new AssertionError();}catch(Host.Failure expected){}
        }
        space=new DeviceSpace(disk,Takeover::reconcile);
        for(int i=N-1;i>=0;i--){
            h=use(i);check(h.state.sid.equals(extra[i])&&h.read(extra[i],60).parts.isEmpty());
            h.state.sid=sid;h.save();inspect(h,i);
        }
        System.out.println("PASS ten rooms, same-Host stale writer refused, independent selections after restart");
        Nearby.idle();System.exit(0);
    }
}
