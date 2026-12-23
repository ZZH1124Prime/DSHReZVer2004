package io.github.dshrezver2004.phone;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

/** Classic discovery is foreground-only. Pairing belongs to Android.
 * A bond selects a route only. The Host must still prove its identity over TLS. */
final class BluetoothPicker implements Radio.Discovery {
    private final Activity owner;
    private final Panels panels;
    private final Radio radio;
    private final Consumer<String> selected;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ArrayList<String> keys=new ArrayList<>();
    private final ArrayList<BluetoothResults.Row> rows=new ArrayList<>();
    private final ArrayAdapter<BluetoothResults.Row> adapter;
    private final TextView message;
    private final AlertDialog dialog;
    private BluetoothAdapter controller;
    private BluetoothDevice target;
    private boolean scanning,waiting,wasPairing;
    private Runnable unsubscribe;
    private final BluetoothResults results=new BluetoothResults();
    private boolean watching,touch,scrolling;
    private final Runnable refresh=this::refresh;
    private final Runnable again=this::scan;
    private final Runnable endScan=()->finishScan(true);
    private final Runnable timeout=()->fail("配对超时，请重试。");
    BluetoothPicker(Activity context,Radio r,Stone stone,Panels stack,Consumer<String> callback){
        owner=context;radio=r;panels=stack;selected=callback;
        int pad=Math.round(owner.getResources().getDisplayMetrics().density*16);
        message=new TextView(owner);message.setPadding(pad,pad,pad,pad/2);
        message.setTextColor(Palette.INK);message.setTextSize(14);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        adapter=new ArrayAdapter<BluetoothResults.Row>(owner,0,rows){
            @Override public View getView(int i,View prev,ViewGroup parent){
                DeviceLine line=prev instanceof DeviceLine?(DeviceLine)prev:new DeviceLine();
                line.show(rows.get(i),i==0||rows.get(i-1).group()!=rows.get(i).group());
                return line;
            }
        };
        dialog=new AlertDialog.Builder(owner).setCustomTitle(message).setAdapter(adapter,null)
            .setNegativeButton("取消",null).setNeutralButton("重新查找",null).create();
        stone.dialog(dialog);
    }
    private int dp(int n){return Math.round(owner.getResources().getDisplayMetrics().density*n);}
    static int icon(int type){
        switch(type&0x1f00){
            case BluetoothClass.Device.Major.COMPUTER:return R.drawable.rez_computer;
            case BluetoothClass.Device.Major.PHONE:return R.drawable.rez_phone;
            case BluetoothClass.Device.Major.AUDIO_VIDEO:
                if(type==BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES||
                   type==BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET||type==BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE)
                    return R.drawable.rez_headphones;
                return R.drawable.rez_audio;
            case BluetoothClass.Device.Major.PERIPHERAL:return R.drawable.rez_keyboard;
            default:return R.drawable.rez_radio;
        }
    }
    static String category(int type){
        int id=icon(type);
        if(id==R.drawable.rez_computer)return "电脑";
        if(id==R.drawable.rez_phone)return "手机";
        if(id==R.drawable.rez_headphones)return "耳机";
        if(id==R.drawable.rez_audio)return "音视频设备";
        if(id==R.drawable.rez_keyboard)return "外设";
        return "蓝牙设备";
    }
    private final class DeviceLine extends LinearLayout {
        final TextView section=new TextView(owner),title=new TextView(owner),detail=new TextView(owner),signal=new TextView(owner);
        final ImageView picture=new ImageView(owner);
        DeviceLine(){
            super(owner);setOrientation(VERTICAL);setPadding(dp(16),0,dp(16),0);
            section.setPadding(0,dp(12),0,dp(3));addView(section,new LayoutParams(-1,-2));
            LinearLayout line=new LinearLayout(owner);line.setGravity(Gravity.CENTER_VERTICAL);line.setMinimumHeight(dp(56));
            line.addView(picture,new LayoutParams(dp(24),dp(24)));
            LinearLayout labels=new LinearLayout(owner);labels.setOrientation(VERTICAL);
            labels.setPadding(dp(12),dp(6),dp(6),dp(6));
            for(TextView t:new TextView[]{title,detail}){
                t.setSingleLine(true);t.setEllipsize(android.text.TextUtils.TruncateAt.END);labels.addView(t,new LayoutParams(-1,-2));
            }
            line.addView(labels,new LayoutParams(0,-2,1));line.addView(signal,new LayoutParams(-2,-2));
            addView(line,new LayoutParams(-1,-2));
        }
        void show(BluetoothResults.Row r,boolean header){
            int group=r.group();
            section.setText(group==0?"已配对设备":group==1?"可用设备":"其他设备");
            section.setVisibility(header?VISIBLE:GONE);
            String name=r.title(),kind=category(r.type);
            title.setText(name.isEmpty()?kind:name);
            String prefix=(r.service?"DSHReZ · ":"")+(name.isEmpty()?"":kind+" · ");
            detail.setText(prefix+r.id.substring(5));signal.setText(r.signal());
            section.setTextSize(12);section.setTextColor(Palette.MOSS);
            title.setTextSize(15);title.setTextColor(Palette.INK);
            detail.setTextSize(12);detail.setTextColor(Palette.DIM);
            signal.setTextSize(12);signal.setTextColor(Palette.DIM);
            picture.setImageResource(icon(r.type));picture.setColorFilter(r.service?Palette.RED:Palette.INK);
        }
    }
    static String[] permissions(){
        if(Build.VERSION.SDK_INT>=31)return new String[]{Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.BLUETOOTH_SCAN};
        return new String[]{Build.VERSION.SDK_INT<29?Manifest.permission.ACCESS_COARSE_LOCATION:Manifest.permission.ACCESS_FINE_LOCATION};
    }
    static boolean canScan(Context c){
        for(String permission:permissions())if(c.checkSelfPermission(permission)!=PackageManager.PERMISSION_GRANTED)return false;
        return true;
    }
    void show(Runnable closed){
        panels.open(dialog,()->{close();closed.run();});
        ListView list=dialog.getListView();
        list.setVerticalScrollBarEnabled(true);
        list.setOnItemClickListener((l,v,i,id)->{if(i<keys.size())choose(keys.get(i));});
        list.setOnTouchListener((l,event)->{
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){touch=true;main.removeCallbacks(refresh);}
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){touch=false;schedule();}
            return false;
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScroll(AbsListView l,int first,int n,int total){}
            public void onScrollStateChanged(AbsListView l,int state){scrolling=state!=SCROLL_STATE_IDLE;if(!scrolling)schedule();}
        });
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->start());
        start();
    }
    private void start(){
        close();results.known.clear();keys.clear();rows.clear();adapter.notifyDataSetChanged();
        try{
            controller=radio.adapter();
            for(BluetoothDevice d:radio.paired())Radio.describe(d,null,this,true);
            refresh();
            if(!canScan(owner)){
                message.setText(Build.VERSION.SDK_INT>=31?"查找新设备需要附近设备权限。":"此版本 Android 查找新设备需要位置权限。");return;
            }
            if(Build.VERSION.SDK_INT<31&&Build.VERSION.SDK_INT>=28&&!owner.getSystemService(android.location.LocationManager.class).isLocationEnabled()){
                message.setText("此版本 Android 查找新设备需要打开定位。");return;
            }
            unsubscribe=radio.observeDevices(this);
            watching=true;scan();
        }catch(Exception e){message.setText(e instanceof Host.Failure?e.getMessage():"蓝牙不可用，请检查蓝牙和附近设备权限。");}
    }
    private void scan(){
        if(!watching||waiting||unsubscribe==null||target!=null||!panels.current(dialog))return;
        main.removeCallbacks(again);main.removeCallbacks(endScan);
        try{
            if(!controller.isDiscovering()&&!(scanning=controller.startDiscovery())){
                message.setText("蓝牙扫描暂不可用，正在重试…");main.postDelayed(again,4500);return;
            }
            message.setText("正在查找附近设备…");main.postDelayed(endScan,18000);
        }catch(RuntimeException e){watching=false;message.setText("请检查蓝牙和附近设备权限。");}
    }
    private void schedule(){
        main.removeCallbacks(refresh);
        if(!touch&&!scrolling&&target==null&&watching)main.postDelayed(refresh,230);
    }
    private long lastDraw;
    private void refresh(){
        if(touch||scrolling||target!=null||!panels.current(dialog))return;
        ListView list=dialog.getListView();
        lastDraw=SystemClock.uptimeMillis();
        int index=list.getFirstVisiblePosition();
        String anchor=index>0&&index<keys.size()?keys.get(index):null;
        int top=list.getChildCount()==0?0:list.getChildAt(0).getTop();
        keys.clear();rows.clear();
        for(BluetoothResults.Row row:results.sorted(SystemClock.elapsedRealtime())){
            keys.add(row.id);rows.add(row);
        }
        adapter.notifyDataSetChanged();
        if(anchor!=null&&keys.contains(anchor))list.setSelectionFromTop(keys.indexOf(anchor),top);
    }
    private void choose(String key){
        if(target!=null||!panels.current(dialog))return;
        try{
            stopScan();
            BluetoothDevice device=controller.getRemoteDevice(key.substring(5));
            target=device;
            if(device.getBondState()==BluetoothDevice.BOND_BONDED){complete();return;}
            if(unsubscribe==null){fail("查找新设备需要蓝牙权限。");return;}
            dialog.getListView().setEnabled(false);dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(false);
            message.setText("请在手机和电脑上确认蓝牙配对。");
            if(device.getBondState()!=BluetoothDevice.BOND_BONDING&&!device.createBond()){fail("无法发起配对，请重新查找。");return;}
            wasPairing=true;main.postDelayed(timeout,65000);
        }catch(RuntimeException e){fail("蓝牙不可用，请检查蓝牙权限。");}
    }
    private void complete(){
        if(target==null||waiting||!panels.current(dialog))return;
        String route="bt://"+target.getAddress();
        close();panels.close(dialog);selected.accept(route);
    }
    private void fail(String reason){
        target=null;wasPairing=false;main.removeCallbacks(timeout);
        dialog.getListView().setEnabled(true);dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(true);
        message.setText(reason);
        if(!waiting&&unsubscribe!=null&&canScan(owner)&&panels.current(dialog)){watching=true;main.postDelayed(again,2300);}
    }
    private void checkBond(){
        if(target==null)return;
        try{
            int bond=target.getBondState();
            if(bond==BluetoothDevice.BOND_BONDED)complete();
            else if(bond==BluetoothDevice.BOND_NONE&&wasPairing)fail("未完成配对，请重新选择电脑。");
        }catch(RuntimeException e){fail("蓝牙权限已撤销。");}
    }
    boolean pause(){
        if(!panels.current(dialog))return false;
        waiting=true;stopScan();touch=scrolling=false;
        return true;
    }
    void resume(){
        if(!waiting)return;
        waiting=false;
        if(target==null)start();else checkBond();
    }
    @Override public void unavailable(){
        if(unsubscribe==null||!panels.current(dialog))return;
        close();fail("请开启蓝牙并检查权限。");
    }
    @Override public void bondChanged(BluetoothDevice d){
        if(d.equals(target)&&panels.current(dialog))checkBond();
    }
    @Override public void finished(){if(watching)finishScan(false);}
    @Override public void found(String address,String name,String alias,int type,boolean paired,int rssi,boolean service,boolean seen){
        if(target!=null||!panels.current(dialog)||!watching&&!paired)return;
        results.add(address,name,alias,type,paired,rssi,service,seen,SystemClock.elapsedRealtime());
        if(!watching)return;
        if(!touch&&!scrolling&&SystemClock.uptimeMillis()-lastDraw>150)refresh();else schedule();
    }
    private void finishScan(boolean cancel){
        main.removeCallbacks(endScan);
        if(cancel&&scanning)try{controller.cancelDiscovery();}catch(RuntimeException ignored){}
        scanning=false;
        if(watching&&target==null){
            if(keys.isEmpty())message.setText("请确认电脑蓝牙已开启且可被发现。");
            main.removeCallbacks(again);main.postDelayed(again,1200);schedule();
        }
    }
    private void stopScan(){
        watching=false;main.removeCallbacks(again);main.removeCallbacks(refresh);finishScan(true);
    }
    void close(){
        stopScan();main.removeCallbacks(timeout);target=null;waiting=wasPairing=false;
        if(unsubscribe!=null){try{unsubscribe.run();}catch(IllegalArgumentException ignored){}unsubscribe=null;}
    }
}
