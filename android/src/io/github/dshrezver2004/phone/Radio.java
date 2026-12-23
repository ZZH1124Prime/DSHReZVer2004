package io.github.dshrezver2004.phone;

import android.Manifest;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.nsd.*;
import android.os.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Android-only discovery and duplex adapters. Discovery results never establish identity. */
final class Radio {
    private final Context app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private static final ScheduledExecutorService TIMER=Executors.newSingleThreadScheduledExecutor();
    private Search current;
    Radio(Context c){app=c.getApplicationContext();Nearby.bluetooth=this::dial;Nearby.relay=RelaySocket::dial;}
    boolean permitted(){return Build.VERSION.SDK_INT<31||app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;}
    BluetoothAdapter adapter()throws IOException{
        if(!permitted())throw new Host.Failure("请允许连接附近的蓝牙设备。");
        BluetoothManager m=(BluetoothManager)app.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter a=m==null?null:m.getAdapter();
        if(a==null||!a.isEnabled())throw new Host.Failure("请开启蓝牙。");
        return a;
    }
    Set<BluetoothDevice> paired()throws IOException{
        try{return adapter().getBondedDevices();}
        catch(SecurityException refused){throw new Host.Failure("无法读取已配对的蓝牙设备。");}
    }
    static void describe(BluetoothDevice d,Intent intent,Discovery events,boolean paired){
        String mac=d.getAddress();
        if(!BluetoothAdapter.checkBluetoothAddress(mac))return;
        String action=intent==null?"":intent.getAction();
        String extra=intent==null?null:intent.getStringExtra(BluetoothDevice.EXTRA_NAME);
        String cached=d.getName();
        String name=!BluetoothResults.clean(extra).isEmpty()?extra:cached;
        String alias=Build.VERSION.SDK_INT>=30?d.getAlias():null;
        if(alias!=null&&alias.equals(cached))alias="";
        BluetoothClass info=intent==null?null:intent.getParcelableExtra(BluetoothDevice.EXTRA_CLASS);
        if(info==null)info=d.getBluetoothClass();
        boolean hasService=false;
        ParcelUuid[] ids=d.getUuids();
        if(ids!=null)for(ParcelUuid id:ids)if(id!=null&&Nearby.SERVICE.equals(id.getUuid()))hasService=true;
        events.found("bt://"+mac,name,alias,info==null?-1:info.getDeviceClass(),paired,
            intent==null?Short.MIN_VALUE:intent.getShortExtra(BluetoothDevice.EXTRA_RSSI,Short.MIN_VALUE),
            hasService,intent==null||BluetoothDevice.ACTION_FOUND.equals(action));
    }
    interface Discovery {
        void found(String address,String name,String alias,int type,boolean paired,int rssi,boolean service,boolean seen);
        void finished();
        void bondChanged(BluetoothDevice device);
        void unavailable();
    }
    // System Bluetooth broadcasts come from a separate privileged package. Re-read
    // the current bond in the controller before ever allowing a route selection.
    Runnable observeDevices(Discovery events){
        BroadcastReceiver listener=new BroadcastReceiver(){
            @Override public void onReceive(Context c,Intent event){
                try{
                    String action=event.getAction();
                    if(BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)){adapter();return;}
                    if(BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action)){events.finished();return;}
                    BluetoothDevice d=event.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    if(d==null)return;
                    if(BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action))events.bondChanged(d);
                    describe(d,event,events,d.getBondState()==BluetoothDevice.BOND_BONDED);
                }catch(IOException|SecurityException e){events.unavailable();}
                catch(RuntimeException malformed){/* An invalid advertisement has no authority. */}
            }
        };
        IntentFilter f=new IntentFilter(BluetoothDevice.ACTION_FOUND);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        f.addAction(BluetoothDevice.ACTION_NAME_CHANGED);f.addAction(BluetoothDevice.ACTION_CLASS_CHANGED);
        if(Build.VERSION.SDK_INT>=30)f.addAction(BluetoothDevice.ACTION_ALIAS_CHANGED);
        f.addAction(BluetoothDevice.ACTION_UUID);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        if(Build.VERSION.SDK_INT>=33)app.registerReceiver(listener,f,Context.RECEIVER_EXPORTED);
        else app.registerReceiver(listener,f);
        return ()->app.unregisterReceiver(listener);
    }
    String known(String endpoint){
        if(!endpoint.startsWith("bt://")||!permitted())return "";
        try{
            BluetoothDevice d=adapter().getRemoteDevice(endpoint.substring(5));
            if(d.getBondState()!=BluetoothDevice.BOND_BONDED)return "";
            String name=BluetoothResults.clean(d.getName());
            return name.isEmpty()&&Build.VERSION.SDK_INT>=30?BluetoothResults.clean(d.getAlias()):name;
        }catch(IOException|RuntimeException ignored){return "";}
    }
    private Socket dial(String mac)throws IOException{
        try{
            long stamp=Nearby.currentAttempt();
            BluetoothAdapter a=adapter();
            if(BluetoothPicker.canScan(app)&&a.isDiscovering())a.cancelDiscovery();
            BluetoothDevice d=a.getRemoteDevice(mac);
            if(d.getBondState()!=BluetoothDevice.BOND_BONDED)throw new Host.Failure("请在「查找电脑」中选择蓝牙，重新配对。");
            BluetoothSocket b=d.createRfcommSocketToServiceRecord(Nearby.SERVICE);
            Nearby.watchOpening(b,stamp);
            ScheduledFuture<?> timeout=TIMER.schedule(()->quiet(b),14,TimeUnit.SECONDS);
            try{
                b.connect();
                return Duplex.wrap(b,b.getInputStream(),b.getOutputStream());
            }catch(IOException|RuntimeException e){quiet(b);throw e;}
            finally{timeout.cancel(false);Nearby.endOpening(b);}
        }catch(SecurityException e){throw new Host.Failure("蓝牙连接权限已撤销。");}
    }
    private static void quiet(Closeable c){try{c.close();}catch(IOException ignored){}}
    void stop(){if(current!=null)current.finish(false);}
    void discover(Consumer<Map<String,String>> done){
        stop();current=new Search(done);current.start();
    }
    private final class Search implements NsdManager.DiscoveryListener {
        final NsdManager nsd=(NsdManager)app.getSystemService(Context.NSD_SERVICE);
        final Consumer<Map<String,String>> callback;
        final LinkedHashMap<String,String> results=new LinkedHashMap<>();
        final Queue<NsdServiceInfo> pending=new ArrayDeque<>();
        final Runnable expiry=()->finish(true);
        boolean resolving,started;
        Search(Consumer<Map<String,String>> cb){callback=cb;}
        void start(){
            main.postDelayed(expiry,4200);
            try{nsd.discoverServices(Nearby.NSD,NsdManager.PROTOCOL_DNS_SD,this);started=true;}
            catch(RuntimeException e){finish(true);}
        }
        void finish(boolean report){
            if(current!=this)return;
            current=null;main.removeCallbacks(expiry);
            if(started)try{nsd.stopServiceDiscovery(this);}catch(RuntimeException ignored){}
            if(report)callback.accept(results);
        }
        void resolve(){
            if(current!=this||resolving||pending.isEmpty())return;
            resolving=true;
            try{nsd.resolveService(pending.remove(),new NsdManager.ResolveListener(){
                public void onResolveFailed(NsdServiceInfo info,int error){main.post(()->{resolving=false;resolve();});}
                public void onServiceResolved(NsdServiceInfo info){main.post(()->{
                    if(current!=Search.this)return;
                    try{
                        if(info.getPort()==Nearby.PORT&&info.getHost()!=null){
                            String ip=info.getHost().getHostAddress();
                            results.put(Nearby.endpoint(ip),info.getServiceName()+" · "+ip);
                        }
                    }catch(IOException ignored){}
                    resolving=false;resolve();
                });}
            });}catch(RuntimeException e){resolving=false;}
        }
        public void onServiceFound(NsdServiceInfo info){main.post(()->{
            if(current==this&&pending.size()<16&&results.size()<32){pending.add(info);resolve();}
        });}
        public void onServiceLost(NsdServiceInfo info){}
        public void onStartDiscoveryFailed(String type,int e){main.post(()->finish(true));}
        public void onStopDiscoveryFailed(String type,int e){}
        public void onDiscoveryStarted(String type){}
        public void onDiscoveryStopped(String type){}
    }
}
