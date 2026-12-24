package io.github.dshrezver2004.phone;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import android.app.*;
import android.bluetooth.*;
import android.content.Intent;
import android.net.nsd.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.lang.reflect.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import com.google.gson.*;
import java.io.*;
import java.util.concurrent.*;
import java.util.*;
import static org.junit.Assert.*;
/** Offline Robolectric 4.14.1, API 35, native graphics with generated resources.
 * The fixture injects in-memory stores and never starts real pairing or a model.
 * Optionally pass -Drez.ui.output pointing to a private temporary folder.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w360dp-h760dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
public class NavUi{
 Phone p;Panels panels;
 Object get(String n)throws Exception{Field f=Phone.class.getDeclaredField(n);f.setAccessible(true);return f.get(p);}
 void set(String n,Object o)throws Exception{Field f=Phone.class.getDeclaredField(n);f.setAccessible(true);f.set(p,o);}
 void call(String n,Object...args)throws Exception{for(Method m:Phone.class.getDeclaredMethods())if(m.getName().equals(n)&&m.getParameterCount()==args.length){m.setAccessible(true);m.invoke(p,args);return;}throw new AssertionError(n);}
 void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
 View root(){return panels.top()!=null?panels.top().getWindow().getDecorView():p.getWindow().getDecorView();}
 View find(View v,String label){
  if(v.getVisibility()!=View.VISIBLE)return null;
  if((v instanceof EditText&&label.equals(((EditText)v).getHint()))||label.equals(v.getContentDescription())||(v instanceof TextView&&label.contentEquals(((TextView)v).getText())))return v;
  if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){View r=find(((ViewGroup)v).getChildAt(i),label);if(r!=null)return r;}return null;
 }
 void tap(String name){View v=find(root(),name);assertNotNull(name,v);boolean clicked=v.performClick();assertTrue(name,clicked||v instanceof RadioButton && ((RadioButton)v).isChecked());idle();}
 void shot(String file)throws Exception{
  idle();
  assertEquals(file+" screenshot policy",0,p.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE);
  if(panels.top()!=null)assertEquals(file+" dialog screenshot policy",0,panels.top().getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE);
  View v=root();int w=v.getWidth(),h=v.getHeight();
  assertTrue(file+" "+w+"x"+h,w>0&&h>0);
  Bitmap bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
  v.draw(new Canvas(bmp));idle();v.draw(new Canvas(bmp));
  String output=System.getProperty("rez.ui.output");
  if(output!=null)try(FileOutputStream o=new FileOutputStream(new File(output,file+".png"))){bmp.compress(Bitmap.CompressFormat.PNG,95,o);}
  bmp.recycle();
 }
 void uiQueue(String executor)throws Exception{
  ((ExecutorService)get(executor)).submit(()->{}).get(3,TimeUnit.SECONDS);idle();
 }
 static final class Memory implements BlueStore.Sealed,DeviceSpace.Storage {
  private final Gson gson=new Gson();String data;boolean fail;
  public <T>T read(Class<T> c,T fallback){return data==null?fallback:gson.fromJson(data,c);}
  public void write(Object o)throws IOException{if(fail)throw new IOException();data=gson.toJson(o);}
 }
 EditText entry(String title){
  for(View v:root().getFocusables(View.FOCUS_FORWARD))
    if(v instanceof EditText&&title.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return (EditText)v;
  throw new AssertionError(title);
 }
 EditText input(View v){if(v.getVisibility()!=View.VISIBLE)return null;if(v instanceof EditText)return (EditText)v;
  if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){
   EditText r=input(((ViewGroup)v).getChildAt(i));if(r!=null)return r;}return null;}
 int nodes(View v){
  int n=1;
  if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)n+=nodes(((ViewGroup)v).getChildAt(i));
  return n;
 }
 @Test @Config(sdk=35,qualifiers="w358dp-h780dp-port-420dpi") public void compactHistory()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");
  Map<String,Memory> entries=new HashMap<>();
  BlueStore storage=new BlueStore(n->entries.computeIfAbsent(n,k->new Memory()));
  Blue.Config cfg=storage.open();cfg.key="synthetic-local-key";String first=cfg.current;
  for(int i=0;i<14;i++){
   Blue.Turn t=new Blue.Turn(i==0?"本地记录":"第 "+i+" 轮有哪些结果？");
   t.done=true;t.summary="公开摘要";t.reply="**已恢复**，原会话已保留。\n\n- 一次提交\n- 同一设备\n\n|操作|结果|\n|---|---|\n|状态|正常|\n\n```text\nready\n```";
   storage.reserve(cfg,t);
  }
  cfg.newRoom();Blue.Turn t=new Blue.Turn("另一会话");t.reply="第二条";t.done=true;storage.reserve(cfg,t);
  set("blue",true);set("active",true);set("local",storage);set("state",new Host.State());
  call("frame","loading");c.visible();idle();call("openBlue",(Object)null);uiQueue("BLUE_IO");
  tap("菜单");uiQueue("BLUE_IO");assertNotNull(find(root(),"本地记录"));tap("历史");uiQueue("BLUE_IO");
  ListView rows=(ListView)get("remoteHistory");assertEquals(3,rows.getCount());
  EditText query=(EditText)find(root(),"搜索会话");assertNotNull(query);
  query.setText("过期");query.setText("原会话已保留");
  Shadows.shadowOf(Looper.getMainLooper()).idleFor(260,TimeUnit.MILLISECONDS);uiQueue("SEARCH");
  assertEquals(1,rows.getCount());assertEquals(first,Host.text((JsonObject)rows.getItemAtPosition(0),"sessionId"));
  shot("history-search");
  rows.performItemClick(rows.getChildAt(0),0,0);uiQueue("BLUE_IO");
  assertEquals(first,get("blueRoom"));assertEquals(2L,((Host.Snapshot)get("page")).first);
  assertNull(find(root(),"更早"));assertNull(find(root(),"较新"));
  ScrollView scroll=(ScrollView)get("history");
  View marker=((LinearLayout)get("chat")).getChildAt(0);int offset=marker.getTop();
  scroll.dispatchTouchEvent(MotionEvent.obtain(0,1,MotionEvent.ACTION_DOWN,80,300,0));
  scroll.scrollTo(0,0);scroll.dispatchTouchEvent(MotionEvent.obtain(0,2,MotionEvent.ACTION_MOVE,80,340,0));
  uiQueue("BLUE_IO");assertEquals(offset,marker.getTop()-scroll.getScrollY());
  assertEquals(0L,((Pages)get("pages")).first((Host.Snapshot)get("page")));
  assertEquals(2L,((Host.Snapshot)get("page")).first);
  assertNotNull(find(root(),"本地记录"));assertNotNull(get("rail"));
  ((EditText)get("draft")).setText("草稿");p.onStop();p.onStart();uiQueue("BLUE_IO");
  assertTrue(((Button)get("send")).isEnabled());assertEquals("草稿",((EditText)get("draft")).getText().toString());
  assertNotNull(find(root(),"展开思考过程"));assertNull(find(root(),"公开摘要"));
  shot("compact");
  tap("展开思考过程");uiQueue("BLUE_IO");assertNotNull(find(root(),"公开摘要"));
  tap("收起思考过程");assertNull(find(root(),"公开摘要"));
  tap("菜单");uiQueue("BLUE_IO");tap("本地记录");uiQueue("BLUE_IO");
  assertEquals(2L,((Pages)get("pages")).first((Host.Snapshot)get("page")));
  assertFalse(((ScrollView)get("history")).canScrollVertically(1));
  System.out.println("PASS local literal search, disclosure on demand, same-session reopen starts at recent tail");
  System.out.println("PASS compact native "+root().getWidth()+"x"+root().getHeight()+" local recent + full list, older/newer, collapsed summary and foreground draft");
 }
 @Test public void dateRules()throws Exception{
  TimeZone old=TimeZone.getDefault();
  try{
   TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
   List<JsonObject> rows=new ArrayList<>();
   long midnight=java.time.Instant.parse("2026-10-05T00:00:00Z").toEpochMilli();
   for(int i=0;i<20;i++)rows.add(Host.obj("updatedAt",midnight+i,"sessionId","s"+i));
   HistorySource.Days d=new HistorySource.Days();d.rebuild(rows);
   assertEquals(21,d.visible.size());assertEquals("s19",Host.text(d.visible.get(1),"sessionId"));
   rows.add(Host.obj("updatedAt",midnight-1,"sessionId","older"));d.rebuild(rows);
   assertEquals(22,d.visible.size());assertTrue(HistorySource.Days.header(d.visible.get(21)));
   d.toggle(d.visible.get(21));d.rebuild(rows);assertEquals(23,d.visible.size());
   TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));d.rebuild(rows);
   assertEquals(21,d.visible.size());
   rows.add(Host.obj("updatedAt",midnight,"sessionId","other","workspaceId","other"));
   d.rebuild(rows);assertEquals(23,d.visible.size());
   assertEquals("新会话",Host.title(Host.obj("sessionId","secret-id")));
   assertEquals("正在生成…",Host.title(Host.obj("running",true)));
   assertEquals("原生设置",Host.title(Host.obj("projections",Host.obj("values",Host.obj("title","原生设置")))));
   assertEquals("one two three four five",BlueStore.firstTitle("one two three four five six"));
   assertEquals("问题",BlueStore.firstTitle(" 问题  "));
   assertTrue(BlueStore.firstTitle(String.join("",Collections.nCopies(64,"骨"))).getBytes("UTF-8").length<=40);
   System.out.println("PASS 20/21, local midnight, timezone, other workspace, native/blank/in-progress titles, UTF-8 fallback");
  }finally{TimeZone.setDefault(old);}
 }
 @Test public void historyList()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");
  Host.State s=new Host.State();s.endpoint="https://fixture.internal";s.cookie="synthetic";s.create=true;
  set("state",s);set("active",true);call("frame","loading");c.visible();idle();
  List<JsonObject> items=new ArrayList<>();
  for(int i=0;i<600;i++)items.add(Host.obj("sessionId","room-"+i,"updatedAt",123456789L,
    "projections",Host.obj("values",Host.obj("title","历史会话 "+i))));
  long start=System.nanoTime();
  call("sessions",items);idle();
  LinearLayout layout=(LinearLayout)get("root");
  View list=layout.getChildAt(layout.getChildCount()-1);
  System.out.println("HISTORY 600 rows nodes "+nodes(list)+" first layout us "+(System.nanoTime()-start)/1000);
  assertTrue("eager history inflation",nodes(list)<100);
  ListView view=(ListView)list;
  assertEquals(21,view.getCount());assertNotNull(find(view,"历史会话 0"));
  view.performItemClick(view.getChildAt(0),0,0);idle();assertEquals(601,view.getCount());
  view.performItemClick(view.getChildAt(0),0,0);idle();assertEquals(1,view.getCount());
  view.performItemClick(view.getChildAt(0),0,0);idle();assertEquals(601,view.getCount());
  view.setSelectionFromTop(351,-8);idle();
  assertNotNull(find(view,"历史会话 350"));int top=view.getChildAt(0).getTop();
  List<JsonObject> fresh=new ArrayList<>(items);fresh.add(0,Host.obj("sessionId","new","updatedAt",123456790L));
  call("sessions",fresh);idle();
  assertSame(view,layout.getChildAt(layout.getChildCount()-1));
  assertEquals(352,view.getFirstVisiblePosition());assertEquals(top,view.getChildAt(0).getTop());
  assertNotNull(find(view,"历史会话 350"));
  view.setSelection(601);idle();assertNotNull(find(view,"历史会话 599"));
  assertTrue(nodes(view)<100);
  // Use an unpaired vault: selecting the recycled last row must save its real id,
  // and a subsequent refresh has no permission to start any network operation.
  DeviceSpace offline=new DeviceSpace(new Memory(),h->{});set("vault",offline);
  assertTrue(view.performItemClick(view.getChildAt(view.getChildCount()-1),601,601));uiQueue("SERIAL");
  assertEquals("room-599",offline.open().state.sid);
  System.out.println("PASS first, middle, retained anchor on prepend, recycled last entry opens correct id");
  p.onStop();c.destroy();
 }
 @Config(qualifiers="zh-rCN-w360dp-h760dp-port-mdpi")
 @Test public void interruptedTakeoverBackoff(){
  Host.State s=new Host.State();
  IOException lost=new Nearby.Unavailable(new EOFException());
  assertEquals(7200,Phone.retryDelay(s,lost,2));
  s.lastGrant="expired";
  assertEquals(400,Phone.retryDelay(s,lost,0));
  assertEquals(3600,Phone.retryDelay(s,lost,1));
  assertEquals(2100,Phone.retryDelay(s,lost,2));
  assertEquals(5100,Phone.retryDelay(s,lost,3));
  assertEquals(7200,Phone.retryDelay(s,lost,2)+Phone.retryDelay(s,lost,3));
  assertEquals(14400,Phone.retryDelay(s,lost,4));
  assertEquals(24000,Phone.retryDelay(s,lost,30));
  assertEquals(7200,Phone.retryDelay(s,new javax.net.ssl.SSLHandshakeException("untrusted"),2));
  assertEquals(7200,Phone.retryDelay(s,new Host.Failure("denied"),2));
  s.change="pending";assertEquals(7200,Phone.retryDelay(s,lost,2));
  s.change="";s.creating="pending";assertEquals(7200,Phone.retryDelay(s,lost,2));
  s.creating="";s.request="pending";assertEquals(7200,Phone.retryDelay(s,lost,2));
  System.out.println("PASS bounded lease check, no shorter delay on TLS, denial or unknown operations");
 }
 void skullTap()throws Exception{
  View v=(View)get("eye");
  long t=SystemClock.uptimeMillis();
  for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
   MotionEvent e=MotionEvent.obtain(t,t+action*15,action,20,20,0);v.dispatchTouchEvent(e);e.recycle();
  }
 }
 @Test public void bluetoothRecovery()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");
  DeviceSpace store=new DeviceSpace(new Memory(),h->{});set("vault",store);
  Host.State s=new Host.State();s.endpoint="bt://88:AA:BB:CC:DD:EE";s.cookie="fixture";s.hostName="Test PC";
  s.pin=String.join("",Collections.nCopies(64,"a"));s.hostId=UUID.randomUUID().toString();s.deviceId=UUID.randomUUID().toString();
  store.enroll(s,false,store.open().state.route(""));
  store.rename(store.rows(0).get(0).key,"Test PC");
  set("state",s);set("active",true);call("frame","loading");c.visible();idle();
  Nearby.Connector original=Nearby.bluetooth;
  try(java.net.ServerSocket hold=new java.net.ServerSocket(0,1,java.net.InetAddress.getByName("127.0.0.1"))){
   hold.setSoTimeout(2000);
   Nearby.bluetooth=a->new java.net.Socket("127.0.0.1",hold.getLocalPort());
   call("refresh");
   try(java.net.Socket silent=hold.accept()){
    tap("菜单");Dialog d=panels.top();assertNotNull(d);tap("设备空间");uiQueue("DIRECTORY");
    assertNotSame(d,panels.top());assertNotNull(find(root(),"连接 Test PC"));
    tap("断开");uiQueue("SERIAL");uiQueue("SERIAL");assertEquals("paused",get("view"));
    assertTrue(store.open().state.paired());
   }
   int[] attempts={0};
   Nearby.bluetooth=a->{attempts[0]++;throw new java.net.ConnectException();};
   store.activate(store.rows(0).get(0).key,false,false);
   call("frame","loading");call("restore");uiQueue("SERIAL");uiQueue("SERIAL");
   for(int n=0;n<6;n++){
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(26,TimeUnit.SECONDS);uiQueue("SERIAL");
   }
   assertEquals(4,attempts[0]);assertTrue((Boolean)get("stoppedRetries"));assertTrue(store.open().state.paired());
   tap("菜单");tap("设备空间");uiQueue("DIRECTORY");assertNotNull(find(root(),"连接 Test PC"));
   panels.clear();idle();
   Nearby.bluetooth=a->{throw new Host.Failure("请开启蓝牙。");};
   call("reconnectManually");uiQueue("SERIAL");
   assertTrue((Boolean)get("stoppedRetries"));assertTrue(store.open().state.paired());assertNotNull(find(root(),"请开启蓝牙。"));
   System.out.println("PASS real stalled TLS, menu and Device Space accessible, canceled without deleting pairing, 1 dial + 3 retries, Bluetooth off stops");
  }finally{Nearby.bluetooth=original;Nearby.idle();c.destroy();}
 }
 @Test public void twoBackends() throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");
  set("vault",new DeviceSpace(new Memory(),h->{}));
  Map<String,Memory> saved=new HashMap<>();
  BlueStore local=new BlueStore(n->saved.computeIfAbsent(n,k->new Memory()));set("local",local);
  Blue.Config original=local.open();original.key="fake-local";Blue.Turn t=new Blue.Turn("历史只可点开");t.done=true;t.reply="已保存";
  local.reserve(original,t);
  set("state",new Host.State());set("active",true);call("login");c.visible();idle();
  skullTap();idle();assertFalse((Boolean)get("blue"));
  Shadows.shadowOf(Looper.getMainLooper()).idleFor(110,TimeUnit.MILLISECONDS);skullTap();
  uiQueue("BLUE_IO");assertTrue((Boolean)get("blue"));
  assertNull(find(root(),"历史只可点开"));assertTrue(((Host.Snapshot)get("page")).parts.isEmpty());
  assertNotNull(find(root(),"独立聊天"));tap("独立聊天");uiQueue("BLUE_IO");
  assertNotNull(find(root(),"添加提供商"));tap("关闭");
  skullTap();idle();assertTrue((Boolean)get("blue"));
  assertTrue(((View)get("eye")).performLongClick());uiQueue("SERIAL");assertFalse((Boolean)get("blue"));
  assertNotNull(find(root(),"远程对话"));assertNull(find(root(),"远程接管"));
  assertTrue(((Host.Snapshot)get("page")).id.isEmpty());assertTrue(((Host.Snapshot)get("page")).parts.isEmpty());
  assertNotNull(get("draft"));assertEquals(1,local.open().rooms.size());
  c.destroy();System.out.println("PASS actual skull toggle in both directions, local title picker and Back");
 }
 @Test public void launcher()throws Exception{
  p=Robolectric.buildActivity(Phone.class).create().get();
  android.graphics.drawable.Drawable icon=p.getDrawable(R.mipmap.ic_launcher);
  assertTrue(icon instanceof android.graphics.drawable.AdaptiveIconDrawable);
  icon.setBounds(0,0,192,192);
  Bitmap bmp=Bitmap.createBitmap(192,192,Bitmap.Config.ARGB_8888);
  icon.draw(new Canvas(bmp));
  String output=System.getProperty("rez.ui.output");
  if(output!=null)try(FileOutputStream o=new FileOutputStream(new File(output,"launcher.png"))){bmp.compress(Bitmap.CompressFormat.PNG,95,o);}
  assertTrue(android.graphics.Color.alpha(bmp.getPixel(96,96))==255);
 }
 @Test public void disruptedConnection()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");
  DeviceSpace mem=new DeviceSpace(new Memory(),h->{});set("vault",mem);
  Host.State s=new Host.State();s.endpoint="https://fixture.internal";s.cookie="fixture";s.create=true;
  s.sid="one";s.hostId=UUID.randomUUID().toString();s.deviceId=UUID.randomUUID().toString();
  mem.enroll(s,false,mem.open().state.route(""));
  set("state",s);set("active",true);call("frame","loading");c.visible();idle();
  call("sessions",Collections.singletonList(Host.obj("sessionId","one","updatedAt",System.currentTimeMillis()-60000,
    "projections",Host.obj("values",Host.obj("title","出行测试")))));idle();
  View list=find(root(),"出行测试");assertNotNull(list);
  call("fault",new Nearby.Unavailable(new java.net.SocketTimeoutException()));idle();
  assertNotNull(find(root(),"连接超时，正在核对状态。"));shot("timeout");
  call("fault",new javax.net.ssl.SSLHandshakeException("untrusted"));idle();
  assertNotNull(find(root(),"TLS 验证失败，请检查证书和私有入口。"));shot("identity");
  call("resetRetry");s.request="pending";s.pendingSid=s.sid;s.pendingHost=s.hostId;s.pendingDevice=s.deviceId;
  call("fault",new Nearby.Unavailable(new java.io.EOFException()));idle();
  assertNotNull(find(root(),"上次提交未确认，正在核对。"));shot("awaiting");
  assertSame(list,find(root(),"出行测试"));
  Handler main=(Handler)get("main");Runnable tick=(Runnable)get("tick");
  assertTrue(main.hasCallbacks(tick));
  call("resetRetry");for(int i=0;i<3;i++){call("recoverLink",30000L);assertTrue(main.hasCallbacks(tick));}
  call("recoverLink",30000L);assertFalse(main.hasCallbacks(tick));assertTrue((Boolean)get("stoppedRetries"));
  assertEquals(3,get("linkRetries"));call("resetRetry");assertFalse((Boolean)get("stoppedRetries"));
  p.onStop();uiQueue("SERIAL");assertFalse(main.hasCallbacks(tick));assertFalse(Nearby.foreground);
  assertEquals("pending",s.request);c.destroy();
  System.out.println("PASS timeout, TLS and lost submission states preserve list. Stop cancels foreground polling");
 }
 @Test public void restoredDecisions()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");
  Host.State state=new Host.State();set("state",state);
  // Inactive and no device credentials. Render only the restored page, no transport.
  set("active",false);call("frame","loading");c.visible();idle();
  Host.Snapshot page=new Host.Snapshot();
  page.route="fixture";page.id="one";page.checked=true;page.status="任务已中断，请核对上次结果";
  int seq=0;
  for(String answer:new String[]{"allowed-once","rejected","unrecognized-fixture-value"}){
   Follow.Part part=Follow.Part.from(Host.obj("type","approval/decided","seq",++seq,"data",Host.obj("outcome",answer,"reason","not-for-display")));
   assertTrue(part.receipt&&!part.user&&part.thought.isEmpty());
   page.parts.add(part);
  }
  call("room",page);idle();shot("receipts");
  assertNotNull(find(root(),page.status));
  for(String text:new String[]{"工具审批 · 已允许一次","工具审批 · 已拒绝","工具审批 · 已结束，结果未提供"}){
   View label=find(root(),text);assertNotNull(label);assertFalse(label.isClickable());
  }
  assertNull(find(root(),"查看待审批"));assertNull(find(root(),"not-for-display"));
  assertEquals(3,((LinearLayout)get("chat")).getChildCount());
  c.destroy();
  System.out.println("PASS durable receipts visible as noninteractive status, unknown outcome neutral, no pending action");
 }
 @Implements(NsdManager.class)
 public static class LocalDiscovery {
  @Implementation protected void init(){}
  @Implementation protected void discoverServices(String name,int protocol,NsdManager.DiscoveryListener cb){
   assertEquals("_dshrez._tcp",name);assertEquals(NsdManager.PROTOCOL_DNS_SD,protocol);
   NsdServiceInfo data=new NsdServiceInfo();data.setServiceName("测试电脑");data.setPort(32085);
   try{data.setHost(java.net.InetAddress.getByName("192.168.22.5"));}catch(Exception ex){throw new AssertionError(ex);}
   cb.onServiceFound(data);
  }
  @Implementation protected void resolveService(NsdServiceInfo info,NsdManager.ResolveListener cb){cb.onServiceResolved(info);}
  @Implementation protected void stopServiceDiscovery(NsdManager.DiscoveryListener cb){cb.onDiscoveryStopped("_dshrez._tcp");}
 }
 @Test @Config(shadows=LocalDiscovery.class) public void lanPicker()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");set("active",true);set("state",new Host.State());call("login");c.visible();idle();
  tap("连接方式");ListView paths=((AlertDialog)panels.top()).getListView();
  paths.performItemClick(paths.getChildAt(0),0,0);idle();
  Shadows.shadowOf(Looper.getMainLooper()).idleFor(4600,TimeUnit.MILLISECONDS);
  assertNotNull(panels.top());ListView results=((AlertDialog)panels.top()).getListView();
  assertEquals(1,results.getCount());results.performItemClick(results.getChildAt(0),0,0);idle();
  assertNull(panels.top());assertEquals("192.168.22.5",((EditText)find(root(),"连接地址")).getText().toString());
  System.out.println("PASS app LAN picker discovery, resolution and selected IPv4 via simulated NSD");
 }
 static BluetoothClass btClass(int value){
  Parcel tmp=Parcel.obtain();tmp.writeInt(value);tmp.setDataPosition(0);
  try{return BluetoothClass.CREATOR.createFromParcel(tmp);}finally{tmp.recycle();}
 }
 @Test public void notificationsAndSettings()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");set("active",true);set("state",new Host.State());call("login");c.visible();idle();
  NotificationManager m=p.getSystemService(NotificationManager.class);
  org.robolectric.shadows.ShadowNotificationManager manager=Shadows.shadowOf(m);
  assertNotNull(m.getNotificationChannel(Notices.CHANNEL));
  org.robolectric.shadows.ShadowApplication app=Shadows.shadowOf(p.getApplication());
  String permission=android.Manifest.permission.POST_NOTIFICATIONS;
  app.denyPermissions(permission);
  Notices reminders=(Notices)get("notices");
  Follow.Approval item=new Follow.Approval("test",Host.obj("eventId","one","agentId","sample","request",Host.obj("toolName","private","callId","synthetic")));
  reminders.review(item);assertEquals(0,manager.size());
  tap("菜单");tap("设置");Dialog settings=panels.top();
  tap("通知");
  assertArrayEquals(new String[]{permission},Shadows.shadowOf(p).getLastRequestedPermission().requestedPermissions);
  p.onRequestPermissionsResult(Notices.REQUEST,new String[]{permission},new int[]{-1});idle();
  tap("通知");assertEquals(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS,Shadows.shadowOf(p).getNextStartedActivity().getAction());
  p.onStop();p.onStart();idle();assertSame(settings,panels.top());
  tap("系统权限");assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Shadows.shadowOf(p).getNextStartedActivity().getAction());
  p.onStop();p.onStart();idle();assertSame(settings,panels.top());
  app.grantPermissions(permission);manager.setNotificationsEnabled(true);
  reminders.review(item);reminders.review(item);assertEquals(1,manager.size());
  Notification n=manager.getNotification(Notices.APPROVAL);assertNotNull(n.contentIntent);
  assertFalse(n.extras.toString().contains("private"));assertNull(n.actions);
  reminders.review(null);assertEquals(0,manager.size());
  System.out.println("PASS Android notification channel, denial, app settings + return, grant, dedup, private approval, withdrawal, no action");
 }
 @Test public void bluetoothPicker()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");set("active",true);set("state",new Host.State());call("login");c.visible();idle();
  org.robolectric.shadows.ShadowApplication app=Shadows.shadowOf(p.getApplication());
  app.grantPermissions(BluetoothPicker.permissions());
  BluetoothAdapter a=BluetoothAdapter.getDefaultAdapter();Shadows.shadowOf(a).setEnabled(true);
  BluetoothDevice saved=a.getRemoteDevice("02:00:00:00:00:01");
  Shadows.shadowOf(saved).setBondState(BluetoothDevice.BOND_BONDED);Shadows.shadowOf(saved).setName("合成音频设备");Shadows.shadowOf(saved).setAlias("测试耳机");Shadows.shadowOf(saved).setBluetoothClass(btClass(0x0418));
  Shadows.shadowOf(a).setBondedDevices(Collections.singleton(saved));
  tap("连接方式");ListView modes=((AlertDialog)panels.top()).getListView();
  modes.performItemClick(modes.getChildAt(1),1,1);idle();
  ListView choices=((AlertDialog)panels.top()).getListView();assertTrue(a.isDiscovering());
  for(int i=2;i<=22;i++){
    BluetoothDevice nearby=a.getRemoteDevice(String.format(Locale.US,"02:00:00:00:00:%02X",i));
    if(i<22)Shadows.shadowOf(nearby).setName("测试设备 "+i);
    p.sendBroadcast(new Intent(BluetoothDevice.ACTION_FOUND).putExtra(BluetoothDevice.EXTRA_DEVICE,nearby).putExtra(BluetoothDevice.EXTRA_RSSI,(short)(-80+i)));idle();
  }
  Shadows.shadowOf(Looper.getMainLooper()).idleFor(500,TimeUnit.MILLISECONDS);
  assertEquals(22,choices.getCount());
  BluetoothResults.Row headset=(BluetoothResults.Row)choices.getItemAtPosition(0);
  assertTrue(headset.paired);assertEquals("测试耳机",headset.title());assertEquals(R.drawable.rez_headphones,BluetoothPicker.icon(headset.type));
  BluetoothDevice computer=a.getRemoteDevice("02:00:00:00:00:16");
  p.sendBroadcast(new Intent(BluetoothDevice.ACTION_NAME_CHANGED).putExtra(BluetoothDevice.EXTRA_DEVICE,computer).putExtra(BluetoothDevice.EXTRA_NAME,"Z1"));
  p.sendBroadcast(new Intent(BluetoothDevice.ACTION_CLASS_CHANGED).putExtra(BluetoothDevice.EXTRA_DEVICE,computer).putExtra(BluetoothDevice.EXTRA_CLASS,btClass(0x001c0104)));
  p.sendBroadcast(new Intent(BluetoothDevice.ACTION_FOUND).putExtra(BluetoothDevice.EXTRA_DEVICE,computer).putExtra(BluetoothDevice.EXTRA_NAME,computer.getAddress()));
  Shadows.shadowOf(Looper.getMainLooper()).idleFor(500,TimeUnit.MILLISECONDS);
  assertEquals(22,choices.getCount());BluetoothResults.Row pc=(BluetoothResults.Row)choices.getItemAtPosition(1);
  assertEquals("Z1",pc.title());assertEquals(-58,pc.rssi);assertEquals(R.drawable.rez_computer,BluetoothPicker.icon(pc.type));
  assertNotNull(find(choices,"可用设备"));assertNotNull(find(choices,"已配对设备"));shot("bluetooth");
  assertTrue(choices.getChildCount()<choices.getCount());choices.setSelection(21);idle();assertTrue(choices.getFirstVisiblePosition()>0);
  a.cancelDiscovery();p.sendBroadcast(new Intent(BluetoothAdapter.ACTION_DISCOVERY_FINISHED));idle();
  Shadows.shadowOf(Looper.getMainLooper()).idleFor(1500,TimeUnit.MILLISECONDS);assertTrue(a.isDiscovering());
  choices.setSelection(0);idle();
  BluetoothDevice target=a.getRemoteDevice("02:00:00:00:00:16");
  Shadows.shadowOf(target).setCreatedBond(true);
  choices.performItemClick(choices.getChildAt(1),1,1);idle();assertFalse(a.isDiscovering());
  assertNotNull(find(root(),"请在手机和电脑上确认蓝牙配对。"));
  p.onStop();Shadows.shadowOf(target).setBondState(BluetoothDevice.BOND_BONDED);
  p.sendBroadcast(new Intent(BluetoothDevice.ACTION_BOND_STATE_CHANGED).putExtra(BluetoothDevice.EXTRA_DEVICE,target));idle();
  p.onStart();idle();assertNull(panels.top());
  assertEquals("bt://"+target.getAddress(),((EditText)find(root(),"连接地址")).getText().toString());
  uiQueue("SERIAL");assertTrue(find(root(),"连接密码").hasFocus());
  tap("连接方式");modes=((AlertDialog)panels.top()).getListView();modes.performItemClick(modes.getChildAt(1),1,1);idle();
  assertTrue(a.isDiscovering());p.onStop();idle();assertFalse(a.isDiscovering());
  p.onStart();idle();assertTrue(a.isDiscovering());
  ListView paired=((AlertDialog)panels.top()).getListView();
  paired.performItemClick(paired.getChildAt(0),0,0);idle();
  assertFalse(a.isDiscovering());assertNull(panels.top());assertEquals("bt://"+saved.getAddress(),((EditText)find(root(),"连接地址")).getText().toString());
  tap("连接方式");modes=((AlertDialog)panels.top()).getListView();modes.performItemClick(modes.getChildAt(1),1,1);idle();
  assertTrue(a.isDiscovering());tap("取消");assertFalse(a.isDiscovering());
  System.out.println("PASS app Bluetooth live 22 rows, late Z1 name and desktop class, paired alias and headphones, RSSI, scroll, rescan, createBond confirmation/background return, cancellation");
 }
 @Test public void pages()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");
  set("active",true);((BackupSheet)get("backup")).resume();set("state",new Host.State());call("login");c.visible();idle();
  assertNotNull(find(root(),"远程对话"));shot("ordinary");
  String bt=android.Manifest.permission.BLUETOOTH_CONNECT;
  org.robolectric.shadows.ShadowApplication app=Shadows.shadowOf(p.getApplication());
  Radio radio=(Radio)get("radio");int[] callbacks={0};
  app.denyPermissions(bt);assertFalse(radio.permitted());
  set("permissionResult",(Runnable)()->callbacks[0]++);
  p.onRequestPermissionsResult(603,new String[]{bt},new int[]{-1});idle();
  assertNull(get("permissionResult"));assertEquals(0,callbacks[0]);
  try{radio.paired();fail("Bluetooth accessed without permission");}catch(Host.Failure denied){}
  app.grantPermissions(bt);assertTrue(radio.permitted());
  p.onRequestPermissionsResult(603,new String[]{bt},new int[]{0});assertEquals(0,callbacks[0]);
  set("permissionResult",(Runnable)()->callbacks[0]++);
  p.onRequestPermissionsResult(603,new String[]{bt},new int[]{0});assertEquals(1,callbacks[0]);
  app.denyPermissions(bt);
  System.out.println("PASS Android Bluetooth denied, stale callback ignored, explicit grant runs once");
  tap("连接方式");shot("paths");
  assertNotNull(find(root(),"导入电脑连接信息"));
  assertNotNull(find(root(),"蓝牙"));assertNotNull(find(root(),"局域网 · 自动查找"));
  ListView choices=((AlertDialog)panels.top()).getListView();
  choices.performItemClick(choices.getChildAt(3),3,3);idle();
  assertNull(panels.top());
  org.robolectric.shadows.ShadowActivity.IntentForResult picked=Shadows.shadowOf(p).getNextStartedActivityForResult();
  assertEquals(android.content.Intent.ACTION_OPEN_DOCUMENT,picked.intent.getAction());
  assertTrue(picked.intent.getBooleanExtra(android.content.Intent.EXTRA_LOCAL_ONLY,false));
  android.net.Uri doc=android.net.Uri.parse("content://fixture/rez-link.json");
  String publicInfo=Host.obj("format","dshrez-link-v1","hostId",UUID.randomUUID().toString(),
       "sha256",String.join("",Collections.nCopies(64,"a")),"relay","https://bridge.fixture.internal",
       "lan",JsonParser.parseString("[\"192.168.99.44\"]")).toString();
  Shadows.shadowOf(p.getContentResolver()).registerInputStream(doc,new ByteArrayInputStream(publicInfo.getBytes("UTF-8")));
  p.onStop();p.onActivityResult(picked.requestCode,Activity.RESULT_OK,new android.content.Intent().setData(doc));
  p.onStart();idle();uiQueue("BLUE_IO");
  assertNotNull(find(root(),"192.168.99.44"));assertNotNull(find(root(),"HTTPS · bridge.fixture.internal"));
  ListView options=((AlertDialog)panels.top()).getListView();
  options.performItemClick(options.getChildAt(1),1,1);idle();
  assertNull(panels.top());
  assertEquals("relay://bridge.fixture.internal",((EditText)find(root(),"连接地址")).getText().toString());
  System.out.println("PASS local document handoff, background return, trusted relay selection without automatic submission");
  call("login");idle();
  set("vault",new DeviceSpace(new Memory(),h->{}));
  Nearby.Connector original=Nearby.lan;
  try{
    int[] probes={0};
    Nearby.lan=ip->{probes[0]++;throw new Nearby.Fingerprint("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");};
    EditText url=(EditText)find(root(),"连接地址"),pw=(EditText)find(root(),"连接密码");
    assertNotNull(url);assertNotNull(pw);
    url.setText("192.168.99.1");pw.requestFocus();
    android.content.ClipboardManager clip=p.getSystemService(android.content.ClipboardManager.class);
    clip.setPrimaryClip(android.content.ClipData.newPlainText("test","synthetic-device-only"));
    assertTrue(pw.isLongClickable());assertFalse(pw.isSaveEnabled());
    assertTrue(pw.onTextContextMenuItem(android.R.id.paste));assertEquals("synthetic-device-only",pw.getText().toString());
    assertNotNull(pw.getTransformationMethod());tap("显示连接密码");assertNull(pw.getTransformationMethod());
    tap("隐藏连接密码");assertNotNull(pw.getTransformationMethod());assertEquals("synthetic-device-only",pw.getText().toString());
    tap("连接");uiQueue("SERIAL");assertNotNull(find(root(),"完全一致"));
    tap("取消");assertEquals(1,probes[0]);assertTrue(pw.length()>0);
    tap("连接");uiQueue("SERIAL");tap("完全一致");uiQueue("SERIAL");
    assertEquals(3,probes[0]);assertEquals(0,pw.length());assertNull(panels.top());
    System.out.println("PASS login surface, cancel never sends password, explicit pin match returns to same form");
    call("login");idle();
  }finally{Nearby.lan=original;}
  Follow.Approval fakeApproval=new Follow.Approval("test",Host.obj("eventId","1","agentId","room","request",Host.obj("toolName","测试工具","callId","合成请求","reason","仅供隔离界面验收。")));
  call("approvalDialog",null,fakeApproval);idle();shot("approval");tap("稍后");assertNull(panels.top());
  tap("菜单");Dialog drawer=panels.top();shot("drawer");
  Memory saved=new Memory();DeviceSpace devices=new DeviceSpace(saved,h->{});set("vault",devices);
  for(int i=0;i<7;i++){
    Host.State sample=new Host.State();sample.endpoint="https://z"+i+".home.arpa";sample.hostId=UUID.randomUUID().toString();
    sample.deviceId=UUID.randomUUID().toString();sample.cookie="fixture";
    devices.enroll(sample,i!=0,devices.open().state.route(""));
  }
  tap("设备空间");uiQueue("DIRECTORY");Dialog device=panels.top();assertNotSame(drawer,device);shot("devices");
  tap("添加设备");shot("adding");tap("关闭");assertSame(device,panels.top());
  tap("⋯");Dialog opts=panels.top();shot("options");
  ListView menu=((AlertDialog)opts).getListView();menu.performItemClick(menu.getChildAt(0),0,0);idle();
  Dialog rename=panels.top();assertNotSame(rename,opts);shot("rename");
  input(root()).setText("");tap("确定");uiQueue("SERIAL");assertSame(rename,panels.top());
  input(root()).setText("办公室");tap("确定");uiQueue("SERIAL");assertSame(opts,panels.top());
  panels.top().onBackPressed();idle();assertSame(device,panels.top());assertNotNull(find(root(),"办公室"));
  tap("⋯");opts=panels.top();menu=((AlertDialog)opts).getListView();menu.performItemClick(menu.getChildAt(2),2,2);idle();shot("remove");
  tap("取消");assertSame(opts,panels.top());panels.top().onBackPressed();idle();
  tap("关闭");assertSame(drawer,panels.top());
  System.out.println("PASS 7-device UI, add/back, invalid rename retained, valid rename updates original list");
  tap("设置");Dialog settings=panels.top();assertNotSame(drawer,settings);shot("settings");
  tap("帮助");shot("help");tap("关闭");assertSame(settings,panels.top());
  tap("加密备份与恢复");Dialog backup=panels.top();shot("backup");tap("备份手机设置");shot("passphrase");
  panels.top().onBackPressed();idle();assertSame(backup,panels.top());
  BackupSheet sheet=(BackupSheet)get("backup");
  Method confirm=BackupSheet.class.getDeclaredMethod("confirm",PortableConfig.class);confirm.setAccessible(true);
  confirm.invoke(sheet,new PortableConfig("https://test.home.arpa",Blue.MODELS[1],""));idle();shot("restore");tap("取消");assertSame(backup,panels.top());
  tap("取消");assertSame(settings,panels.top());
  panels.top().onBackPressed();idle();assertSame(drawer,panels.top());
  tap("关闭");assertNull(panels.top());
  System.out.println("PASS dialog close/cancel/system back same parent + ordinary title");
  call("frame","room");idle();assertNotNull(find(root(),"远程对话"));
  Host.State mock=new Host.State();mock.sid="test";mock.hostName="工作电脑";
  JsonObject remoteRows=Host.obj("sid",mock.sid,"seq",4,"revision",3,"title","本次测试","selected","one",
    "providers",new Gson().toJsonTree(Collections.singletonList(Host.obj("id","provider","name","示例模型","revision",1,
        "models",new Gson().toJsonTree(Collections.singletonList(Host.obj("id","one","name","模型一","key","one")))))));
  call("showRemote",new RemoteModels(mock,remoteRows),false);idle();shot("remote-model");
  assertNull(find(root(),"编辑提供商 provider"));tap("添加提供商");shot("remote-add");
  EditText newKey=(EditText)find(root(),"电脑 API Key");assertNotNull(newKey);assertEquals(0,newKey.length());
  assertFalse(newKey.isSaveEnabled());assertNotNull(newKey.getTransformationMethod());tap("取消");
  tap("添加模型");shot("remote-append");tap("取消");tap("关闭");assertNull(panels.top());
  System.out.println("PASS same models sheet, paired computer adds only, secret starts blank, cancel leaves owner intact");
  Memory store=new Memory();BlueStore local=new BlueStore(n->store);
  Blue.Config cfg=local.open();cfg.key=UUID.randomUUID().toString();local.save(cfg);set("local",local);set("blue",true);
  call("bluePage",cfg.current,"历史名",cfg.model,true,0,0,Collections.emptyList());idle();shot("blue");assertNotNull(find(root(),"独立聊天"));
  EditText draft=(EditText)get("draft");draft.setText("未发的草稿");Object history=get("history");
  tap("菜单");drawer=panels.top();tap("设置");settings=panels.top();shot("blue-settings");
  tap("重命名当前会话");shot("chat-name");tap("取消");assertSame(settings,panels.top());
  tap("删除当前会话");shot("delete");tap("取消");assertSame(settings,panels.top());
  tap("模型与提供商");uiQueue("BLUE_IO");Dialog chooser=panels.top();shot("model");
  tap("编辑提供商 deepseek");tap("更换");EditText key=(EditText)find(root(),"手机 API Key");assertNotNull(key);assertEquals(0,key.length());
  assertFalse(key.isSaveEnabled());assertTrue(key.isLongClickable());assertNotNull(key.getTransformationMethod());
  key.requestFocus();p.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("test","a"));
  assertTrue(key.onTextContextMenuItem(android.R.id.paste));assertEquals("a",key.getText().toString());tap("保存");assertNotSame(chooser,panels.top());assertNotNull(key.getError());
  key.getText().clear();tap("取消");assertSame(chooser,panels.top());
  tap("添加模型");tap(Blue.MODELS[1]);panels.top().onBackPressed();idle();
  assertSame(chooser,panels.top());assertEquals(Blue.MODELS[0],local.open().model);
  tap("添加模型");Dialog editor=panels.top();tap(Blue.MODELS[1]);shot("model-edit");
  assertEquals("1M",entry("上下文窗口").getText().toString());assertEquals("384K",entry("最大输出 Token").getText().toString());
  entry("上下文窗口").setText("1m");entry("最大输出 Token").setText("384k");
  store.fail=true;tap("保存");uiQueue("BLUE_IO");assertSame(editor,panels.top());
  store.fail=false;tap("保存");uiQueue("BLUE_IO");assertSame(chooser,panels.top());
  assertEquals(2,local.open().book.providers.get("deepseek").models.size());shot("models");
  tap("选择模型 "+Blue.MODELS[1]);uiQueue("BLUE_IO");
  assertSame(settings,panels.top());assertEquals(Blue.MODELS[1],local.open().model);assertTrue(cfg.key.equals(local.open().key));
  tap("模型与提供商");uiQueue("BLUE_IO");chooser=panels.top();tap("编辑提供商 deepseek");shot("provider");
  assertNull(find(root(),"按用量计费"));tap(Blue.OPENAI+"  ▾");
  ListView protocols=((AlertDialog)panels.top()).getListView();protocols.performItemClick(protocols.getChildAt(1),1,1);idle();
  assertEquals(Blue.MESSAGES,entry("Base URL").getText().toString());tap("保存");uiQueue("BLUE_IO");assertSame(chooser,panels.top());
  tap("编辑模型 "+Blue.MODELS[1]);entry("模型 ID").setText("fixture/custom");
  entry("上下文窗口").setText("16384");entry("最大输出 Token").setText("2048");tap("保存");uiQueue("BLUE_IO");
  assertSame(chooser,panels.top());assertEquals("fixture/custom",local.open().model);assertEquals(2048,local.open().provider.maxTokens);
  assertTrue(local.open().provider.messages());assertEquals(16384,local.open().provider.contextWindow);
  tap("编辑模型 fixture/custom");assertEquals("fixture/custom",entry("模型 ID").getText().toString());tap("取消");
  tap("编辑提供商 deepseek");entry("Base URL").setText("https://example.invalid");tap("保存");
  assertNotSame(chooser,panels.top());assertNotNull(((EditText)find(root(),"手机 API Key")).getError());tap("取消");
  assertEquals(Blue.MESSAGES,local.open().provider.baseUrl);assertSame(chooser,panels.top());
  tap("编辑提供商 deepseek");tap("清除");uiQueue("BLUE_IO");assertTrue(local.open().key.isEmpty());
  assertSame(chooser,panels.top());tap("编辑提供商 deepseek");shot("model-empty");tap("取消");tap("关闭");assertSame(settings,panels.top());
  tap("关闭");assertSame(drawer,panels.top());tap("关闭");
  assertSame(history,get("history"));assertSame(draft,get("draft"));assertEquals("未发的草稿",draft.getText().toString());
  System.out.println("PASS 2 titles, local cancel/back/error/retry/save/explicit clear; same settings, history and draft");
  Blue.Turn turn=new Blue.Turn("本次任务有什么结果？");turn.done=true;turn.reply="**验证完成**。以下项目已检查。";turn.summary="一条可展开的公开摘要。";
  call("bluePage",cfg.current,"历史名",cfg.model,true,1,1,Collections.singletonList(turn));idle();
  tap("展开思考过程");shot("conversation");tap("收起思考过程");
  ((Host.Snapshot)get("page")).parts.add(new Follow.Part("question",true,"继续",""));
  Method fits=Phone.class.getDeclaredMethod("fitsBlueWindow",Blue.Turn.class);fits.setAccessible(true);
  assertTrue((Boolean)fits.invoke(p,turn));
  Blue.Turn longReply=new Blue.Turn("继续");longReply.reply=String.join("",Collections.nCopies(181000,"长"));
  assertFalse((Boolean)fits.invoke(p,longReply));
  // Measure binding, separately from frame timing, radio delays and the model.
  call("bluePage",cfg.current,"历史名",cfg.model,true,24,24,Collections.nCopies(24,turn));idle();
  EditText draft2=(EditText)get("draft");draft2.setText("输入保持");
  View firstCard=((LinearLayout)get("chat")).getChildAt(0);
  String chunk=String.join("",Collections.nCopies(8000,"示例 long code  \n"));
  String summary=String.join("",Collections.nCopies(6000,"摘要文字"));
  Method apply;
  try{apply=Phone.class.getDeclaredMethod("updateTail",Follow.Part.class);}
  catch(NoSuchMethodException baseline){apply=Phone.class.getDeclaredMethod("drawHistory");}
  apply.setAccessible(true);long[] us=new long[200];
  for(int i=-32;i<200;i++){
    Follow.Part part=new Follow.Part("synthetic",false,chunk+i,summary);
    if(apply.getParameterCount()==0)set("partial",part);
    long start=System.nanoTime();
    if(apply.getParameterCount()==0)apply.invoke(p);else apply.invoke(p,part);
    if(i>=0)us[i]=(System.nanoTime()-start)/1000;
  }
  Arrays.sort(us);idle();
  assertSame(firstCard,((LinearLayout)get("chat")).getChildAt(0));
  assertEquals("输入保持",draft2.getText().toString());
  assertEquals(49,((LinearLayout)get("chat")).getChildCount());
  System.out.println("PASS bind 48+1 history 120k body 24k summary 200 updates p50/p95 us "+us[100]+"/"+us[190]);
  View card=((LinearLayout)get("chat")).getChildAt(48);
  assertTrue(find(card,"上一段").performClick());idle();
  int count=new Segments().count(chunk+"199");String pinned="  "+(count-1)+" / "+count+"  ";
  assertNotNull(find(card,pinned));
  assertTrue(find(card,"展开思考过程").performClick());idle();
  String extra=String.join("",Collections.nCopies(6144,"追"));
  apply.invoke(p,new Follow.Part("synthetic",false,chunk+"199"+extra,summary));idle();
  assertNotNull(find(card,"  "+(count-1)+" / "+(count+1)+"  "));
  assertNotNull(find(card,"收起思考过程"));
  assertEquals("输入保持",draft2.getText().toString());
  assertSame(firstCard,((LinearLayout)get("chat")).getChildAt(0));
  System.out.println("PASS pinned earlier segment stays visible while tail grows; disclosure and draft preserved");
  set("blue",false);call("after",2500L);
  Handler handler=(Handler)get("main");Runnable tick=(Runnable)get("tick");
  assertTrue(handler.hasCallbacks(tick));assertTrue(Nearby.foreground);
  p.onStop();assertFalse(Nearby.foreground);assertFalse(handler.hasCallbacks(tick));
  call("after",2400L);assertFalse(handler.hasCallbacks(tick));uiQueue("SERIAL");
  System.out.println("PASS activity onStop cancels tick and suppresses background probes");
  c.destroy();
 }
 void drainPicker()throws Exception{
  Field f=Picker.class.getDeclaredField("IO");f.setAccessible(true);
  ((ExecutorService)f.get(null)).submit(()->{}).get(4,TimeUnit.SECONDS);
  idle();
 }
 @Test @Config(sdk=35,qualifiers="w358dp-h780dp-port-420dpi") public void composeTools()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");Map<String,Memory> files=new HashMap<>();
  BlueStore storage=new BlueStore(n->files.computeIfAbsent(n,k->new Memory()));
  Blue.Config cfg=storage.open();cfg.key="synthetic-only";
  cfg.book.put("deepseek","",new ModelBook.Model(Blue.MODELS[1],"Pro",1000000,384000));
  cfg.book.choose("deepseek",Blue.MODELS[0]);cfg.editDone();cfg.key="synthetic-only";
  storage.save(cfg);
  set("blue",true);set("active",true);set("local",storage);set("state",new Host.State());
  call("frame","loading");c.visible();idle();call("openBlue",(Object)null);uiQueue("BLUE_IO");
  EditText draft=(EditText)get("draft");draft.setText("请对比文件\n第二行");idle();
  tap("添加附件");shot("add-file");tap("相册");
  org.robolectric.shadows.ShadowActivity.IntentForResult r=Shadows.shadowOf(p).getNextStartedActivityForResult();
  assertEquals("android.provider.action.PICK_IMAGES",r.intent.getAction());
  p.onStop();p.onActivityResult(r.requestCode,Activity.RESULT_CANCELED,null);p.onStart();idle();
  assertSame(draft,get("draft"));assertEquals("请对比文件\n第二行",draft.getText().toString());
  tap("添加附件");tap("相册");r=Shadows.shadowOf(p).getNextStartedActivityForResult();
  android.net.Uri pic=android.net.Uri.parse("content://photo/pick/15");
  byte[] bytes=java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
  android.database.MatrixCursor row=new android.database.MatrixCursor(new String[]{"_display_name","_size"});
  row.addRow(new Object[]{"相册图.png",bytes.length});
  org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("photo",new ContentResolverDoc(row));
  Shadows.shadowOf(p.getContentResolver()).registerInputStream(pic,new ByteArrayInputStream(bytes));
  p.onStop();p.onActivityResult(r.requestCode,Activity.RESULT_OK,new Intent().setData(pic));p.onStart();drainPicker();
  tap("移除 相册图.png");
  tap("添加附件");tap("文件");r=Shadows.shadowOf(p).getNextStartedActivityForResult();
  assertEquals(Intent.ACTION_OPEN_DOCUMENT,r.intent.getAction());
  android.net.Uri doc=android.net.Uri.parse("content://fixture/document/41");
  android.database.MatrixCursor meta=new android.database.MatrixCursor(new String[]{"_display_name","_size"});
  meta.addRow(new Object[]{"问题笔记.txt",6});
  ContentResolverDoc stub=new ContentResolverDoc(meta);
  org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("fixture",stub);
  Shadows.shadowOf(p.getContentResolver()).registerInputStream(doc,new ByteArrayInputStream("你好".getBytes("UTF-8")));
  p.onStop();p.onActivityResult(r.requestCode,Activity.RESULT_OK,new Intent().setData(doc));p.onStart();
  drainPicker();assertNotNull(find(root(),"问题笔记.txt"));
  tap("添加附件");tap("拍照");r=Shadows.shadowOf(p).getNextStartedActivityForResult();
  assertEquals(android.provider.MediaStore.ACTION_IMAGE_CAPTURE,r.intent.getAction());
  android.net.Uri capture=r.intent.getParcelableExtra(android.provider.MediaStore.EXTRA_OUTPUT);
  assertTrue((r.intent.getFlags()&Intent.FLAG_GRANT_WRITE_URI_PERMISSION)!=0);
  assertNotNull(capture);
  File scratch=Capture.file(p,capture);
  Bitmap b=Bitmap.createBitmap(80,50,Bitmap.Config.ARGB_8888);b.eraseColor(0xff807555);
  try(FileOutputStream file=new FileOutputStream(scratch)){assertTrue(b.compress(Bitmap.CompressFormat.JPEG,87,file));}
  b.recycle();p.onStop();p.onActivityResult(r.requestCode,Activity.RESULT_OK,null);p.onStart();drainPicker();
  assertFalse(scratch.exists());assertNotNull(find(root(),"移除 照片.jpg"));shot("attachments");
  assertTrue(((TextView)get("modelChip")).performClick());uiQueue("BLUE_IO");shot("quick-model");
  assertNull(find(root(),"添加提供商"));tap("选择模型 "+Blue.MODELS[1]);uiQueue("BLUE_IO");
  assertEquals(Blue.MODELS[1],storage.open().model);assertNull(panels.top());
  tap("发送");assertNotNull(find(root(),"当前模型未声明图片输入，请切换模型。"));
  assertEquals(0,storage.open().rooms.getOrDefault(cfg.current,0).intValue());assertNotNull(find(root(),"移除 照片.jpg"));
  assertEquals("请对比文件\n第二行",draft.getText().toString());
  tap("移除 照片.jpg");tap("移除 问题笔记.txt");assertNull(find(root(),"问题笔记.txt"));
  assertTrue(((TextView)get("modelChip")).performClick());uiQueue("BLUE_IO");
  tap("选择模型 "+Blue.MODELS[0]);uiQueue("BLUE_IO");assertEquals(Blue.MODELS[0],storage.open().model);
  c.destroy();
  System.out.println("PASS native picker cancellation, SAF Unicode, camera URI and cleanup, thumbnails, model chip changes, incompatible image kept without a submission");
 }
 static final class ContentResolverDoc extends android.content.ContentProvider {
  final android.database.Cursor meta;
  ContentResolverDoc(android.database.Cursor m){meta=m;}
  public boolean onCreate(){return true;}
  public android.database.Cursor query(android.net.Uri u,String[] p,String s,String[] a,String o){return meta;}
  public String getType(android.net.Uri u){return "text/plain";}
  public android.net.Uri insert(android.net.Uri u,android.content.ContentValues v){throw new AssertionError();}
  public int delete(android.net.Uri u,String s,String[] a){throw new AssertionError();}
  public int update(android.net.Uri u,android.content.ContentValues v,String s,String[] a){throw new AssertionError();}
 }
 @Test public void turnNavigation()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");Map<String,Memory> files=new HashMap<>();
  BlueStore storage=new BlueStore(n->files.computeIfAbsent(n,k->new Memory()));
  Blue.Config cfg=storage.open();cfg.key="synthetic-only";
  for(int i=0;i<145;i++){
   Blue.Turn t=new Blue.Turn("第 "+(i+1)+" 个问题");
   t.reply="文字段落\n\n- 这是一条本机合成测试的消息。\n- 对话原文不改变。";t.done=true;storage.reserve(cfg,t);
  }
  set("blue",true);set("local",storage);set("active",true);set("state",new Host.State());
  call("frame","loading");c.visible();idle();call("openBlue",(Object)null);uiQueue("BLUE_IO");
  TurnRail rail=(TurnRail)get("rail");assertNotNull(rail);assertEquals(View.VISIBLE,rail.getVisibility());
  EditText draft=(EditText)get("draft");draft.setText("不丢草稿");
  for(int k:new int[]{5,15,24,98,122,143}){
   call("jump",k);uiQueue("BLUE_IO");idle();
   assertNotNull("missing turn "+k,find(root(),"第 "+(k+1)+" 个问题"));
   assertTrue(((LinearLayout)get("chat")).getChildCount()<=72);
   assertEquals("不丢草稿",draft.getText().toString());
  }
  int h=rail.getHeight();
  rail.dispatchTouchEvent(MotionEvent.obtain(0,1,MotionEvent.ACTION_DOWN,3,h/2,0));
  rail.dispatchTouchEvent(MotionEvent.obtain(0,2,MotionEvent.ACTION_MOVE,3,10,0));
  rail.dispatchTouchEvent(MotionEvent.obtain(0,3,MotionEvent.ACTION_UP,3,10,0));uiQueue("BLUE_IO");idle();
  assertNotNull(find(root(),"第 1 个问题"));
  for(int step=0;step<16;step++){
    call("turnPage",false);uiQueue("BLUE_IO");idle();
    assertTrue(((LinearLayout)get("chat")).getChildCount()<=72);
  }
  assertNotNull(find(root(),"第 145 个问题"));
  System.out.println("PASS 145 synthetic in-memory turns, 6 random seeks, drag to first, return to tail, <=72 mounted rows, draft kept");
  c.destroy();
 }
 @Test public void ongoingCompletion()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();set("active",true);panels=(Panels)get("panels");
  Map<String,Memory> disk=new HashMap<>();BlueStore storage=new BlueStore(n->disk.computeIfAbsent(n,k->new Memory()));
  set("local",storage);Blue.Config cfg=storage.open();cfg.key="dummy";String sid=cfg.current;
  Blue.Turn t=new Blue.Turn("用通知定位");t.reply="仅在会话中显示";t.done=true;storage.reserve(cfg,t);cfg.newRoom();storage.save(cfg);
  set("state",new Host.State());call("login");c.visible();idle();
  NotificationManager nm=p.getSystemService(NotificationManager.class);
  org.robolectric.shadows.ShadowNotificationManager manager=Shadows.shadowOf(nm);
  Shadows.shadowOf(p.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);manager.setNotificationsEnabled(true);
  Notices notices=(Notices)get("notices");
  Continuity.local(p,true);
  org.robolectric.android.controller.ServiceController<Continuity> lifecycle=Robolectric.buildService(Continuity.class).create().startCommand(0,1);
  assertNotNull(nm.getNotificationChannel("ongoing"));
  assertNotNull(nm.getNotificationChannel("answers"));
  String route="local#"+sid;
  notices.complete(route,0,true);notices.complete(route,0,false);
  assertEquals(0,Arrays.stream(nm.getActiveNotifications()).filter(x->x.getId()==19).count());
  notices.complete(route,1,false);
  android.service.notification.StatusBarNotification done=Arrays.stream(nm.getActiveNotifications()).filter(x->x.getId()==19).findFirst().get();
  assertEquals(Notification.VISIBILITY_PRIVATE,done.getNotification().visibility);
  assertFalse(done.getNotification().extras.toString().contains(t.reply));
  Intent click=Shadows.shadowOf(done.getNotification().contentIntent).getSavedIntent();
  assertFalse(click.toString().contains(sid));nm.cancel(done.getTag(),19);
  new Notices(p).complete(route,1,false);
  assertEquals(0,Arrays.stream(nm.getActiveNotifications()).filter(x->x.getId()==19).count());
  p.onNewIntent(click);uiQueue("BLUE_IO");assertEquals(sid,get("blueRoom"));assertNotNull(find(root(),"用通知定位"));
  assertTrue(Notices.consume(p,click).isEmpty());
  Continuity.local(p,false);lifecycle.destroy();c.destroy();
  System.out.println("PASS Android ongoing and completed channels, foreground suppressed, dedup after dismissal, opaque jump to local history");
 }
 @Test public void pairedP2pSelection()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");set("active",true);set("foreground",true);set("identified",true);
  Host.State h=new Host.State();h.deviceId="synthetic";h.cookie="fake";h.hostId="fixture";h.hostName="测试电脑";
  h.endpoint="bt://00:00:00:00:00:00";h.pin=String.join("",Collections.nCopies(64,"a"));
  h.links.add(h.endpoint);h.links.add("lan://192.168.70.2");h.links.add("p2p://"+String.join("",Collections.nCopies(64,"b")));
  set("state",h);call("frame","list");c.visible();idle();
  DeviceSpace.Book b=new DeviceSpace.Book();b.active=b.add();DeviceSpace.Slot slot=b.entries.get(b.active);slot.state=h;
  slot.quality.put(Pages.Budget.identity(h),new DeviceSpace.Sample(87,.035));
  call("showDevices",Arrays.asList(new DeviceSpace.Row(b.active,slot,b,0)));idle();
  assertNotNull(find(root(),"延时 87ms"));tap("⋯");
  ListView list=((AlertDialog)panels.top()).getListView();assertEquals("切换通道",list.getItemAtPosition(3));
  list.performItemClick(list.getChildAt(3),3,3);idle();
  assertNotNull(find(root(),"自动选择"));assertNotNull(find(root(),"192.168.70.2"));
  tap("P2P");shot("p2p-selector");
  assertEquals("P2P",((EditText)find(root(),"局域网 IP")).getText().toString());tap("取消");
  assertEquals("bt://00:00:00:00:00:00",h.endpoint);panels.clear();c.destroy();
  System.out.println("PASS DeviceSpace > options > switch > P2P > cancel preserves original Bluetooth route");
 }
 @Test public void visibleMeter()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");set("active",true);set("foreground",true);set("identified",true);
  Host.State h=new Host.State();h.deviceId="synthetic";h.cookie="fake";h.hostId="test";h.endpoint="bt://00:00:00:00:00:00";
  set("state",h);call("frame","list");c.visible();idle();
  DeviceSpace.Book b=new DeviceSpace.Book();b.active=b.add();DeviceSpace.Slot slot=b.entries.get(b.active);slot.state=h;
  Pages.Budget sample=Pages.Budget.of(h);
  sample.begin();sample.end(System.nanoTime()-50000000,120);
  sample.begin();sample.end(System.nanoTime()-1000000000,1100);
  call("showDevices",Arrays.asList(new DeviceSpace.Row(b.active,slot,b,0)));idle();
  View meter=(View)get("meter");Runnable work=(Runnable)meter;
  TextView rate=(TextView)((LinearLayout)meter).getChildAt(1);
  assertTrue(rate.getText().toString().contains("0.001"));assertTrue(meter.getHandler().hasCallbacks(work));
  shot("quality");
  p.onPause();idle();assertFalse(meter.getHandler().hasCallbacks(work));
  p.onResume();idle();assertTrue(meter.getHandler().hasCallbacks(work));
  tap("关闭");idle();assertFalse(new Handler(Looper.getMainLooper()).hasCallbacks(work));assertNull(get("meter"));
  c.destroy();
  System.out.println("PASS device meter shows low MB/s, pauses outside foreground, removes callback on close");
 }

 @Test public void backgroundLocal()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();panels=(Panels)get("panels");Map<String,Memory> disk=new java.util.concurrent.ConcurrentHashMap<>();
  BlueStore storage=new BlueStore(n->disk.computeIfAbsent(n,k->new Memory()));
  Blue.Config cfg=storage.open();cfg.key="dummy";storage.save(cfg);
  set("blue",true);set("active",true);set("local",storage);set("state",new Host.State());
  call("frame","loading");c.visible();idle();call("openBlue",(Object)null);uiQueue("BLUE_IO");
  NotificationManager nm=p.getSystemService(NotificationManager.class);
  Shadows.shadowOf(p.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
  Shadows.shadowOf(nm).setNotificationsEnabled(true);
  java.util.concurrent.Semaphore permit=new java.util.concurrent.Semaphore(0),received=new java.util.concurrent.Semaphore(0);
  int[] starts={0};
  set("providerFactory",(java.util.function.Supplier<BlueProvider>)()->new BlueProvider(){
   public void chat(Blue.Config b,List<Blue.Turn> history,Blue.Turn t,Blue.Progress sink){
    starts[0]++;
    for(int i=1;i<=3;i++){
      try{if(!permit.tryAcquire(6,TimeUnit.SECONDS))throw new AssertionError();}catch(Exception e){throw new AssertionError(e);}
      t.reply="片段"+i;t.done=i==3;t.status=t.done?"":"进行中";sink.changed(t);received.release();
    }
   }
   public void stop(){throw new AssertionError();}
  });
  ((EditText)get("draft")).setText("后台生成");call("askBlue");uiQueue("BLUE_IO");
  call("onPause");call("onStop");permit.release();assertTrue(received.tryAcquire(3,TimeUnit.SECONDS));idle();
  call("onStart");call("onResume");uiQueue("BLUE_IO");
  assertEquals("片段1",((Follow.Part)get("partial")).body);
  assertEquals(1,((Host.Snapshot)get("page")).parts.size());assertNotNull(find(root(),"停止"));
  permit.release();assertTrue(received.tryAcquire(3,TimeUnit.SECONDS));idle();
  assertEquals("片段2",((Follow.Part)get("partial")).body);
  call("onPause");call("onStop");permit.release();uiQueue("LOCAL_CALL");
  assertEquals(1,Arrays.stream(nm.getActiveNotifications()).filter(x->x.getId()==19).count());
  call("onStart");call("onResume");uiQueue("BLUE_IO");
  Host.Snapshot latest=(Host.Snapshot)get("page");
  assertEquals(2,latest.parts.size());assertEquals("片段3",latest.parts.get(1).body);
  assertEquals(1,starts[0]);assertNull(get("exchange"));assertTrue(((EditText)get("draft")).isEnabled());
  c.destroy();System.out.println("PASS paid local stream through two stop/start cycles, latest tail attached, exactly one call and one completion");
 }
 @Test public void idleRetryBudget()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();DeviceSpace store=new DeviceSpace(new Memory(),h->{});
  Host.State s=new Host.State();s.endpoint="bt://88:AA:BB:CC:DD:EE";s.cookie="fixture";s.hostName="Test PC";
  s.pin=String.join("",Collections.nCopies(64,"a"));s.hostId=UUID.randomUUID().toString();s.deviceId=UUID.randomUUID().toString();
  store.enroll(s,false,store.open().state.route(""));
  store.activate(store.rows(0).get(0).key,false,false);
  Nearby.Connector original=Nearby.bluetooth;
  Continuity.connected(p,true);
  org.robolectric.android.controller.ServiceController<Continuity> life=Robolectric.buildService(Continuity.class).create().startCommand(0,1);
  try{
   int[] attempts={0};Nearby.bluetooth=a->{attempts[0]++;throw new java.net.ConnectException();};
   assertTrue(Continuity.transfer(p,store,(ExecutorService)get("SERIAL"),s,null,null,0));
   Nearby.idleLoss.accept(s.endpoint,"another-pin");idle();
   Shadows.shadowOf(Looper.getMainLooper()).idleFor(2000,TimeUnit.MILLISECONDS);uiQueue("SERIAL");assertEquals(0,attempts[0]);
   Nearby.idleLoss.accept(s.endpoint,s.pin);idle();
   for(int n=0;n<5;n++){Shadows.shadowOf(Looper.getMainLooper()).idleFor(5,TimeUnit.SECONDS);uiQueue("SERIAL");}
   assertEquals(3,attempts[0]);assertFalse(Continuity.owns());assertTrue(Continuity.exhausted(s));assertTrue(store.open().state.paired());
  }finally{Nearby.bluetooth=original;Continuity.connected(p,false);life.destroy();c.destroy();}
  System.out.println("PASS background idle radio lost, unrelated carrier ignored, exactly three retries, pairing retained");
 }

 @Test public void postingWhileStopped()throws Exception{
  ActivityController<Phone> c=Robolectric.buildActivity(Phone.class).create();
  p=c.get();set("active",true);panels=(Panels)get("panels");
  DeviceSpace vault=new DeviceSpace(new Memory(),h->{});set("vault",vault);
  Host.State state=vault.open().state;set("state",state);call("frame","loading");c.visible();idle();
  set("posting",true);
  Class<?> work=Class.forName(Phone.class.getName()+"$Work"),result=Class.forName(Phone.class.getName()+"$Result");
  int[] counts=new int[2];
  java.util.concurrent.Semaphore pending=new java.util.concurrent.Semaphore(0);
  Object upload=Proxy.newProxyInstance(work.getClassLoader(),new Class[]{work},(target,m,args)->{
   counts[0]++;assertTrue(pending.tryAcquire(3,TimeUnit.SECONDS));return "ack";
  });
  Object receipt=Proxy.newProxyInstance(result.getClassLoader(),new Class[]{result},(target,m,args)->{
   assertEquals("ack",args[0]);counts[1]++;set("posting",false);return null;
  });
  call("run",upload,receipt);p.onStop();pending.release();uiQueue("SERIAL");
  assertEquals(1,counts[0]);assertEquals(0,counts[1]);assertNotNull(get("pausedResult"));
  p.onStart();idle();assertArrayEquals(new int[]{1,1},counts);assertFalse((Boolean)get("posting"));assertFalse((Boolean)get("job"));
  c.destroy();System.out.println("PASS paused explicit transfer, receipt deferred until activity resumed without replay");
 }
}
