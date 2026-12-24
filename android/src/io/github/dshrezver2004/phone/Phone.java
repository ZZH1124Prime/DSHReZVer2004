package io.github.dshrezver2004.phone;

import static io.github.dshrezver2004.phone.Palette.*;
import android.app.Activity;
import android.app.Dialog;
import android.app.AlertDialog;
import android.os.*;
import android.view.*;
import android.view.inputmethod.*;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.text.InputType;
import android.widget.*;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.SSLException;
import java.io.IOException;

/** Native, single-owner companion. Backgrounding pauses reads. Only a tap can enqueue a new prompt. */
public final class Phone extends Activity {
    private Stone stone;
    private Picker picker;
    private LinearLayout fileRow;
    private HorizontalScrollView fileStrip;
    private TextView modelChip;
    private String drawnRoute="";
    private boolean posting;
    private volatile int transfer;
    private Notices notices;
    private boolean systemPage;
    private Radio radio;
    private Runnable permissionResult;
    private BluetoothPicker nearbyPicker;
    private static final int BT_PERMISSION=603;
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code==Notices.REQUEST){
            systemPage=false;
            if(pending!=null&&active)notices.review(pending);
        }
        if(code==BT_PERMISSION){
            Runnable task=permissionResult;permissionResult=null;
            if(!radio.permitted()){if(active&&task!=null)Toast.makeText(this,"可在「设置 → 系统权限」允许附近设备。",Toast.LENGTH_SHORT).show();return;}
            if(task!=null&&active)task.run();
            else if(task!=null&&documentPause)importResult=task;
        }
    }
    private void pickNearby(boolean bt,View owner,java.util.function.Consumer<String> use){
        if(!active||!owner.isAttachedToWindow())return;
        final Dialog parent=panels.top();
        final int stamp=generation;
        if(bt){
            Runnable open=()->{
                if(!active||stamp!=generation||!owner.isAttachedToWindow()||!panels.current(parent))return;
                if(!radio.permitted()){Toast.makeText(this,"可在「设置 → 系统权限」允许附近设备。",Toast.LENGTH_LONG).show();return;}
                BluetoothPicker picker=new BluetoothPicker(this,radio,stone,panels,address->{
                    if(active&&stamp==generation&&panels.current(parent)&&owner.isAttachedToWindow())use.accept(address);
                });
                nearbyPicker=picker;
                picker.show(()->{if(nearbyPicker==picker)nearbyPicker=null;});
            };
            if(BluetoothPicker.canScan(this))open.run();
            else if(permissionResult==null){
                permissionResult=open;requestPermissions(BluetoothPicker.permissions(),BT_PERMISSION);
            }
            return;
        }
        Toast.makeText(this,"正在查找局域网电脑…",Toast.LENGTH_SHORT).show();
        radio.discover(items->{
            if(!active||generation!=stamp||!owner.isAttachedToWindow()||!panels.current(parent))return;
            if(items.isEmpty()){
                Toast.makeText(this,"未发现电脑，可直接输入局域网 IP。",Toast.LENGTH_LONG).show();return;
            }
            String[] keys=items.keySet().toArray(new String[0]);
            alert(new AlertDialog.Builder(this).setItems(items.values().toArray(new String[0]),
                 (d,i)->use.accept(keys[i])).setNegativeButton("取消",null).create());
        });
    }
    private static final int TRUST_FILE=640;
    private java.util.function.Consumer<ConnectionInfo> importing;
    private Runnable importResult;
    private void chooseInfo(java.util.function.Consumer<ConnectionInfo> target){
        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        importing=target;
        try{startActivityForResult(pick,TRUST_FILE);}
        catch(android.content.ActivityNotFoundException e){
            importing=null;Toast.makeText(this,"文件选择器不可用。",Toast.LENGTH_SHORT).show();
        }
    }
    private void importFile(Intent data,java.util.function.Consumer<ConnectionInfo> target){
        android.net.Uri doc=data.getData();
        if(doc==null||!"content".equals(doc.getScheme()))return;
        final int stamp=generation;
        BLUE_IO.execute(()->{
            try(java.io.InputStream in=getContentResolver().openInputStream(doc)){
                ConnectionInfo info=ConnectionInfo.read(in);
                main.post(()->{if(active&&stamp==generation)target.accept(info);});
            }catch(Exception e){
                main.post(()->{if(active&&stamp==generation)Toast.makeText(this,"无法读取电脑连接信息。",Toast.LENGTH_LONG).show();});
            }
        });
    }
    private void selectInfo(ConnectionInfo info,ConnectionInfo[] trusted,EditText url,Dialog parent){
        if(!panels.current(parent)||!url.isAttachedToWindow()||!url.isEnabled())return;
        List<String> routes=new ArrayList<>(info.lan);
        if(!info.relay.isEmpty())routes.add("HTTPS · "+info.relay.substring(8));
        int bluetooth=routes.size();
        routes.add("蓝牙");routes.add("其他局域网 IP");
        AlertDialog d=new AlertDialog.Builder(this).setTitle("仅信任本人从电脑导出并妥善传输的文件")
            .setItems(routes.toArray(new String[0]),(menu,i)->{
                panels.back();
                trusted[0]=info;url.setError(null);
                if(i<bluetooth)url.setText(i<info.lan.size()?info.lan.get(i):info.relay);
                else{
                    url.setText("");
                    if(i==bluetooth)main.post(()->pickNearby(true,url,a->{url.setText(a);focusPassword(url);}));
                    else{url.setHint("局域网 IP");url.requestFocus();}
                }
            }).setNegativeButton("取消",null).create();
        alert(d);
    }
    private void focusPassword(EditText url){
        EditText secret=(EditText)url.getTag();
        if(secret!=null)secret.requestFocus();
    }
    private void pathPicker(LinearLayout form,EditText url,ConnectionInfo[] trusted){
        boolean allowHttps=trusted!=null;
        Button choose=button("查找电脑  ▾",false,()->{});
        stone.row(choose,false);choose.setGravity(Gravity.CENTER);choose.setTextSize(14);
        choose.setContentDescription("连接方式");
        String[] modes=allowHttps?new String[]{"局域网 · 自动查找","蓝牙","HTTPS","导入电脑连接信息"}:new String[]{"局域网 · 自动查找","蓝牙"};
        choose.setOnClickListener(v->{
            if(!url.isEnabled())return;
            AlertDialog menu=new AlertDialog.Builder(this).setItems(modes,(dialog,i)->{
                if(i==3){
                    panels.back();Dialog parent=panels.top();
                    main.post(()->{if(active&&panels.current(parent)&&url.isAttachedToWindow())
                        chooseInfo(info->selectInfo(info,trusted,url,parent));});
                    return;
                }
                if(i==2){trusted[0]=null;url.setText("");url.setHint("https://你的主机.home.arpa");url.requestFocus();return;}
                panels.back();
                main.post(()->pickNearby(i==1,url,a->{url.setText(a.replaceFirst("^lan://",""));url.setError(null);
                    if(trusted!=null){
                        trusted[0]=null;
                        View submit=(View)form.getTag();
                        if(submit!=null){
                            final int stamp=generation;
                            SERIAL.execute(()->{
                                boolean known=false;
                                try{
                                    for(DeviceSpace.Row row:vault.rows(System.currentTimeMillis()))
                                        if(row.paired&&row.local){known=true;break;}
                                }catch(Exception ignored){}
                                final boolean resume=known;
                                main.post(()->{
                                    if(!active||stamp!=generation||!submit.isAttachedToWindow()||
                                       !contents(url).equals(a.replaceFirst("^lan://","")))return;
                                    if(resume)submit.performClick();else focusPassword(url);
                                });
                            });
                        }
                    }}));
            }).setNegativeButton("取消",null).create();
            alert(menu);
        });
        add(form,choose,FULL,dp(48),0,0);
    }
    private void changePath(DeviceSpace.Row row){
        LinearLayout form=stack(true);form.setPadding(dp(18),dp(10),dp(18),dp(6));
        EditText address=input("局域网 IP",false);
        pathPicker(form,address,null);
        if(row.paths.length>1)menuRow(form,"自动选择",()->address.setText("自动选择"));
        String[] direct={null};
        for(String a:row.paths)if(!row.endpoint.equals(a)&&Nearby.local(a))
            if(a.startsWith(P2p.PREFIX)){direct[0]=a;menuRow(form,"P2P",()->address.setText("P2P"));}
            else menuRow(form,a.startsWith("relay://")?"HTTPS · 自建中继":a.replaceFirst("^lan://",""),()->address.setText(a));
        add(form,address,FULL,AUTO,0,4);
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(this).setView(scroll).setNegativeButton("取消",null).setPositiveButton("连接",null).create();
        alert(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            final String target;
            try{target="自动选择".contentEquals(address.getText())?null:"P2P".contentEquals(address.getText())&&direct[0]!=null?direct[0]:Nearby.endpoint(address.getText().toString().trim());}
            catch(Exception invalid){address.setError("请选择蓝牙设备或输入电脑的局域网 IP。");return;}
            if(job&&!identified&&pendingText.isEmpty()){generation++;job=false;Nearby.cancelOpening();}
            if(job){address.setError("正在核对当前连接，请稍后重试。");return;}
            if(!panels.begin(dialog))return;
            main.removeCallbacks(tick);job=true;
            final int at=generation;
            SERIAL.execute(()->{
                try{
                    Nearby.keepOnly(vault.reroute(row.key,target));
                    main.post(()->{
                        if(generation!=at||!active)return;
                        job=false;panels.unlock(dialog);resetSurface();identified=false;disconnected=false;
                        frame("loading");restore();
                    });
                }catch(Exception e){main.post(()->{
                    if(generation!=at||!active)return;
                    job=false;panels.unlock(dialog);address.setError(e instanceof Host.Failure?e.getMessage():"连接失败，已保留原通道。");after(3000);
                });}
            });
        });
    }
    private BackupSheet backup;
    private final Panels panels=new Panels();
    private boolean documentPause;
    private Runnable pausedResult;
    private void alert(AlertDialog d){stone.dialog(d);panels.open(d);}
    private boolean ordinary(){return !blue;}
    private void menuRow(LinearLayout body,String text,Runnable task){
        menuRow(body,text,task,false);
    }
    private void menuRow(LinearLayout body,String text,Runnable task,boolean footer){
        Button row=button(text,false,task);
        stone.row(row,false);
        if(footer)row.setTextSize(16);
        row.setEllipsize(android.text.TextUtils.TruncateAt.END);add(body,row,FULL,dp(footer?56:52),0,0);
    }
    private void drawerClose(LinearLayout header,android.app.Dialog window){
        Button close=button("×",false,()->panels.close(window));
        close.setContentDescription("关闭");
        int size=52;
        close.setPadding(0,0,0,0);close.setIncludeFontPadding(false);
        close.setGravity(Gravity.CENTER);close.setTextSize(29);
        add(header,close,dp(size),dp(size),0,0);
    }
    private void connectionHelp(LinearLayout body){
        menuRow(body,"帮助",()->{
            Dialog d=new Dialog(this);d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout wrap=stack(true),bar=stack(false);
            wrap.setPadding(dp(16),dp(16),dp(16),dp(22));
            bar.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);drawerClose(bar,d);
            add(wrap,bar,FULL,AUTO,0,0);
            TextView note=text("同一局域网可查找电脑或输入 IP。在「查找电脑」选择蓝牙，点选可被发现的电脑并确认系统配对。首次连接请核对电脑「手机连接」的指纹。私有 HTTPS 仍可直接输入地址。连接电脑无需在手机上输入模型密钥。",14,DIM,false);
            note.setPadding(dp(10),0,dp(10),dp(12));add(wrap,note,FULL,AUTO,0,8);
            d.setContentView(wrap);d.getWindow().setBackgroundDrawable(surface(CHALK,18));
            panels.open(d);d.getWindow().setLayout(Math.min(dp(360),root.getWidth()-dp(32)),AUTO);
        });
    }
    private View ordinaryDrawer(ScrollView content){
        LinearLayout layout=stack(true),foot=stack(true);
        layout.setGravity(Gravity.TOP);
        add(layout,content,FULL,0,1,0);
        menuRow(foot,"设备空间",this::devices,true);
        menuRow(foot,"设置",()->drawer(true),true);
        foot.setPadding(dp(16),dp(6),dp(16),dp(52));
        layout.setOnApplyWindowInsetsListener((v,insets)->{
            int bottom=Build.VERSION.SDK_INT>=30?
                insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()).bottom:
                insets.getSystemWindowInsetBottom();
            foot.setPadding(dp(16),dp(6),dp(16),Math.max(dp(52),bottom+dp(24)));
            return insets;
        });
        add(layout,foot,FULL,AUTO,0,0);
        return layout;
    }
    private void drawer(boolean settings){
        if(!active)return;
        final int key=generation;
        Dialog d=new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout body=stack(true);body.setPadding(dp(16),dp(18),dp(16),dp(18));
        body.setGravity(Gravity.TOP);
        ScrollView wrapper=new ScrollView(this);wrapper.addView(body);wrapper.setFillViewport(true);
        View content=wrapper;
        LinearLayout identity=stack(false);
        identity.setPadding(dp(8),0,0,dp(16));
        if(!settings)add(identity,art(R.drawable.welcome),dp(29),dp(29),0,0);
        add(identity,new View(this),0,0,1,0);
        drawerClose(identity,d);add(body,identity,FULL,AUTO,0,0);
        if(settings){
            if(blue){
                if(exchange==null&&!stopping)menuRow(body,"模型与提供商",this::blueSettings);
                if(exchange==null&&!stopping&&!blueRoom.isEmpty()&&"blue".equals(view)){
                    menuRow(body,"重命名当前会话",()->localEdit(false));
                    menuRow(body,"删除当前会话",()->localEdit(true));
                }
            }else if(state!=null&&state.paired()){
                add(body,text((disconnected?"连接中断 · ":"")+(state.hostName.isEmpty()?state.endpoint:state.hostName),14,disconnected?RED:MOSS,false),FULL,AUTO,0,10);
                if(!blankRemote&&!state.sid.isEmpty()&&"room".equals(view)){
                    menuRow(body,"模型与提供商",()->remoteSettings(false));
                    menuRow(body,"重命名当前会话",()->remoteSettings(true));
                }
                if(state.workspaceV1&&state.create)menuRow(body,"新会话工作区",this::chooseWorkspace);
            }
            if(exchange==null&&!stopping)
                menuRow(body,"加密备份与恢复",()->backup.open(state==null?"":state.endpoint));
            if(exchange==null&&!stopping){
                menuRow(body,"通知",()->systemPage=notices.settings(true));
                menuRow(body,"系统权限",()->systemPage=notices.settings(false));
            }
            if(ordinary())connectionHelp(body);
        }else{
            if(blue||state!=null&&state.paired()){
                String selected=blue?blueRoom:blankRemote?"":state.sid;
                if(!"list".equals(view))menuRow(body,"历史",this::backToList);
                if(blue||state.create)menuRow(body,"新会话",this::createRoom);
                LinearLayout recent=stack(true);add(body,recent,FULL,AUTO,0,6);
                final boolean independent=blue;
                final String owner=blue?"":state.route("");
                if(independent||identified&&!disconnected&&!job&&!stoppedRetries)(blue?BLUE_IO:SERIAL).execute(()->{
                    try{
                        HistorySource reader;
                        if(independent)reader=new HistorySource.Local(local);
                        else{
                            if(key!=generation)return;
                            Host h=vault.open();
                            if(!owner.equals(h.state.route(""))||!h.state.paired())return;
                            reader=new HistorySource.Remote(h);
                        }
                        Host.Catalog items=reader.list(7,null);
                        main.post(()->{
                            if(!active||generation!=key||!panels.contains(d)||blue!=independent||
                                !blue&&(state==null||!state.route("").equals(owner)))return;
                            for(JsonObject item:items){
                                String id=Host.text(item,"sessionId");
                                menuRow(recent,Host.title(item),()->{
                                    select(id);
                                });
                                if(id.equals(selected))recent.getChildAt(recent.getChildCount()-1).setBackground(surface(0xffebe6dd,13));
                            }
                        });
                    }catch(Exception e){main.post(()->{
                        if(active&&generation==key&&panels.contains(d))add(recent,text("最近会话暂不可用",12,DIM,false),FULL,AUTO,0,0);
                    });}
                });
            }
            if(ordinary())content=ordinaryDrawer(wrapper);
            else{
                add(body,new View(this),FULL,0,1,8);
                if(!blue)menuRow(body,"设备空间",this::devices);
                menuRow(body,"设置",()->drawer(true));
            }
        }
        d.setContentView(content);d.setCanceledOnTouchOutside(true);
        Window window=d.getWindow();window.setBackgroundDrawable(surface(CHALK,20));window.setGravity(Gravity.START);
        panels.open(d);window.setLayout(Math.min(dp(328),Math.max(dp(232),root.getWidth()-dp(54))),FULL);
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        if(picker!=null&&picker.result(request,result,data))return;
        if(request==TRUST_FILE){
            java.util.function.Consumer<ConnectionInfo> target=importing;importing=null;
            if(target!=null&&result==RESULT_OK&&data!=null){
                Runnable read=()->importFile(data,target);
                if(active)read.run();else importResult=read;
            }
            return;
        }
        if(backup!=null&&backup.result(request,result,data))return;
        super.onActivityResult(request,result,data);
    }
    private void suggestion(EditText url){
        BLUE_IO.execute(()->{
            try{
                String hint=new Vault(getApplicationContext(),"private.prefill",true).read(String.class,"");
                if(!hint.isEmpty()){
                    String address=Host.origin(hint);
                    main.post(()->{if(active&&url.isAttachedToWindow()&&url.length()==0&&!url.hasFocus()&&"login".equals(view))url.setText(address);});
                }
            }catch(Exception ignored){/* an optional suggestion is never used for authentication */}
        });
    }
    private static final int FULL=-1,AUTO=-2;
    private static final ExecutorService SERIAL=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile int generation;
    private int failures, limit=12;
    private static final ExecutorService DIRECTORY=Executors.newSingleThreadExecutor();
    private volatile boolean active;
    private boolean job,identified,foreground;
    private Meter meter;
    private boolean viewing(String route){
        return active&&foreground&&panels.top()==null&&page!=null&&route.equals(page.route);
    }
    private void handoff(){
        if(blue||state==null||!state.paired()||stoppedRetries||"paused".equals(view))return;
        if(page!=null&&(page.running||channel!=null&&channel.running()))Follow.retain(page.route,page.cursor);
        if(Continuity.transfer(this,vault,SERIAL,state,page,channel,linkRetries)){
            channel=null;channelGeneration++;
        }
    }
    private volatile int searchEpoch;
    private String searching="";
    private boolean loadingHits;
    private Runnable pendingSearch;
    private static final ExecutorService SEARCH=Executors.newSingleThreadExecutor();
    private LinearLayout root,bar;
    private TextView status,modeTitle;
    private ScrollView history;
    private Button send;
    private final Pages pages=new Pages();
    private TurnRail rail;
    private ProgressBar spinner;
    private boolean paging,holding,touched,syncPending;
    private int pageEpoch,recoverPages;
    private static final ExecutorService PREFETCH=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"history-idle");t.setPriority(Thread.MIN_PRIORITY);return t;
    });
    private static final ExecutorService BACKFILL=Executors.newSingleThreadExecutor();
    private final static ExecutorService BLUE_IO=Executors.newSingleThreadExecutor();
    private Eye eye;
    private boolean blue,changing,blankRemote;
    private String blankRoute="";
    private static final ExecutorService LOCAL_CALL=Executors.newSingleThreadExecutor();
    private static final java.util.concurrent.atomic.AtomicInteger independentCalls=new java.util.concurrent.atomic.AtomicInteger();
    // The process owns a paid request until it finishes. Recreated views attach
    // by the immutable local room id, without starting another provider call.
    private static final Map<String,BlueProvider> inFlight=new HashMap<>();
    private static final Map<String,Follow.Part> latestLocal=new HashMap<>();
    private static java.lang.ref.WeakReference<Phone> viewer=new java.lang.ref.WeakReference<>(null);
    private java.util.function.Supplier<BlueProvider> providerFactory=Blue::new;
    private static Phone watching(String id,BlueProvider call){
        Phone screen=viewer.get();
        return screen!=null&&screen.active&&screen.blue&&screen.exchange==call&&
            id.equals(screen.blueRoom)&&"blue".equals(screen.view)?screen:null;
    }
    private BlueStore local;
    private BlueProvider exchange;
    private boolean stopping;

    private String syncNote="";
    private Blue.Provider blueProvider=new Blue.Provider();
    private String blueRoom="",blueRoomName="",blueModel="";
    private boolean blueConfigured;
    private View blueComposer,blueSetup;
    private EditText loginAddress;

    private EditText draft;
    private DeviceSpace vault;
    private boolean disconnected;
    private int linkRetries;
    private boolean stoppedRetries;
    private void resetRetry(){linkRetries=0;stoppedRetries=false;retryAt=0;}
    private void connecting(){
        if(blue||state==null||!state.paired())return;
        notice((linkRetries>0?"正在重连 "+linkRetries+"/"+Host.RECONNECT_LIMIT:"正在连接")+" · 取消",false);
        status.setMinimumHeight(dp(44));
        status.setOnClickListener(v->disconnect());
    }
    private void reconnectManually(){
        if(job||!active||blue||state==null||!state.paired()||"paused".equals(view))return;
        resetRetry();identified=false;failures=0;notice("正在重连…",false);refresh();
    }
    private void recoverLink(long delay){
        main.removeCallbacks(tick);
        if(linkRetries>=Host.RECONNECT_LIMIT){
            stoppedRetries=true;Continuity.connected(this,false);
            notice(state.uncertain()?"提交待核对 · 点此重连":"连接已中断 · 点此重试",true);
            status.setOnClickListener(v->reconnectManually());
            status.setMinimumHeight(dp(42));
            if(send!=null)send.setEnabled(false);
            return;
        }
        linkRetries++;after(delay);
    }
    private void nextRead(Exception e){
        // Never schedule on a rejected credential, a changed identity or
        // an unavailable local permission. A late page is also bounded.
        if(e instanceof Host.Failure||e instanceof SSLException){
            stoppedRetries=true;main.removeCallbacks(tick);
            if(state.paired()){
                status.setOnClickListener(v->reconnectManually());status.setMinimumHeight(dp(44));
            }
            return;
        }
        recoverLink(retryDelay(state,e,failures++));
    }
    private Host.State state;
    private Host.Snapshot page;
    private String savedText="",draftId="",view="";
    private ListView remoteHistory;
    private String unsent="",localDraft="",localDraftId="";
    private interface Work {Object run(Host h)throws Exception;}
    private interface Result {void done(Object value);}
    private int dp(float n){ return Math.round(n*getResources().getDisplayMetrics().density); }
    private LinearLayout stack(boolean vertical){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private void add(LinearLayout parent,View v,int w,int h,float weight,int top){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w,h,weight);
        p.topMargin=dp(top);parent.addView(v,p);
    }
    private TextView text(String s,int size,int color,boolean bold){
        TextView v=new TextView(this);
        v.setTextSize(size);v.setTextColor(color);v.setText(s);
        v.setLineSpacing(dp(2),1);v.setSaveEnabled(false);
        if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return v;
    }
    private GradientDrawable surface(int color,int radius){
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);d.setCornerRadius(dp(radius));
        d.setStroke(dp(1),color==RED?RED:EDGE);
        return d;
    }
    private Button button(String label,boolean primary,Runnable action){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);
        b.setTextSize(15);stone.carve(b,primary);
        b.setOnClickListener(v->action.run());return b;
    }
    private ImageView art(int id){
        ImageView i=new ImageView(this);i.setImageResource(id);i.setScaleType(ImageView.ScaleType.FIT_CENTER);
        i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return i;
    }
    private EditText input(String hint,boolean multiline){
        EditText e=new EditText(this);e.setTextColor(INK);e.setHintTextColor(DIM);e.setTextSize(15);e.setMinHeight(dp(48));
        e.setHint(hint);e.setBackground(stone.field());e.setSaveEnabled(false);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        e.setPadding(dp(14),dp(11),dp(14),dp(11));
        e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|
            (multiline?InputType.TYPE_TEXT_FLAG_MULTI_LINE:InputType.TYPE_TEXT_VARIATION_URI));
        e.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_ACTION_NONE);
        e.setMaxLines(multiline?5:1);return e;
    }
    private View insetInput(EditText field){
        LinearLayout box=stack(true);box.setPadding(dp(16),dp(12),dp(16),dp(4));
        add(box,field,FULL,AUTO,0,0);return box;
    }
    private void frame(String screen){
        warmEpoch++;if(history!=null)history.removeCallbacks(toBottom);
        if(!blue&&page!=null&&!page.id.isEmpty()&&(page.running||channel!=null&&channel.running()))
            Follow.retain(page.route,page.cursor);
        disconnectStream();cards.clear();partial=null;liveNote=pendingText="";transcript.clear();chat=null;empty=null;history=null;retryAt=0;

        if(draft!=null){
            if("blue".equals(view)){localDraft=draft.getText().toString();localDraftId=page==null?"":page.id;}else savedText=draft.getText().toString();
            draft=null;
        }
        pages.clear();pageEpoch++;paging=holding=touched=syncPending=false;recoverPages=0;
        rail=null;spinner=null;
        fileStrip=null;fileRow=null;modelChip=null;drawnRoute="";posting=false;
        blueComposer=blueSetup=null;loginAddress=null;
        searchEpoch++;searching="";loadingHits=false;
        if(pendingSearch!=null)main.removeCallbacks(pendingSearch);
        remoteHistory=null;root.removeAllViews();view=screen;page=null;send=null;
        bar=stack(false);
        eye=new Eye(this,this::toggleBackend,this::leave);
        Button menu=button("菜单",false,()->drawer(false));
        stone.symbol(menu,"菜单");add(bar,menu,dp(48),dp(48),0,0);
        TextView title=modeTitle=text(EyeActions.title(blue),14,INK,true);title.setGravity(Gravity.CENTER);
        title.setSingleLine();title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if("room".equals(screen)||"blue".equals(screen)){
            title.setMinimumHeight(dp(48));
            title.setOnClickListener(v->{if(blue)blueSettings();else remoteSettings(false);});
            title.setContentDescription("模型与提供商");
        }
        add(bar,title,0,AUTO,1,0);add(bar,eye,dp(48),dp(48),0,0);
        add(root,bar,FULL,dp(48),0,0);
        status=text("",12,MOSS,false);
        status.setPadding(0,0,0,dp(3));status.setIncludeFontPadding(false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(root,status,FULL,AUTO,0,0);
    }
    private void notice(String msg,boolean error){
        if(status.isClickable()){status.setOnClickListener(null);status.setClickable(false);status.setMinimumHeight(0);}
        if(!error&&("正在思考".equals(msg)||"正在生成".equals(msg))&&partial!=null&&
                (!partial.body.isEmpty()||partial.hasNote()))msg="";
        if(!msg.contentEquals(status.getText()))status.setText(msg);
        status.setTextColor(error?RED:MOSS);
        boolean quiet=!error&&(msg.isEmpty()||msg.equals("可继续对话")||msg.startsWith("已连接 · "));
        status.setVisibility(quiet?View.GONE:View.VISIBLE);
    }
    private void after(long ms){
        main.removeCallbacks(tick);
        if(active&&!blue&&!changing&&!stoppedRetries)main.postDelayed(tick,syncPending&&identified?Math.min(ms,155):ms);
    }
    private final Runnable tick=()->{if(!job&&active){refresh();}};
    private void run(Work work,Result done){run(work,done,this::fault);}
    private void run(Work work,Result done,java.util.function.Consumer<Exception> rejected){
        if(job||!active||blue)return;
        main.removeCallbacks(tick);job=true;
        int stamp=generation;
        SERIAL.execute(()->{
            if(generation!=stamp)return;
            Host h=null;Object out;
            try{h=vault.open();if(generation!=stamp)return;out=work.run(h);}
            catch(Exception problem){out=problem;}
            final Host archive=h;final Object value=out;
            Runnable deliver=()->{
                if(!active||stamp!=generation)return;
                job=false;
                state=archive!=null?archive.state:null;
                try{
                    if(value instanceof Exception){rejected.accept((Exception)value);return;}
                    failures=0;done.done(value);
                }finally{
                    if(syncPending&&!job&&!blue&&!disconnected&&!stoppedRetries)after(155);
                    indicate();
                }
            };
            main.post(()->{
                if(!active&&documentPause&&stamp==generation)pausedResult=deliver;
                else deliver.run();
            });
        });
    }
    private void readFailure(Exception error){
        if(state==null||!state.paired()||error instanceof SSLException||state.uncertain()||!state.change.isEmpty()){fault(error);return;}
        // Preserve the current room, draft, scroll, and live stream. Only mark
        // a link offline if the carrier failed, not on a late history response.
        if(error instanceof IOException&&!(error instanceof Host.Failure)&&!(error instanceof Nearby.ReadTimeout)){
            disconnected=true;identified=false;observe(false);
        }
        if(send!=null)send.setEnabled(false);
        if(!"list".equals(view)&&!"room".equals(view)&&!"offline".equals(view))fallback();
        notice(error instanceof Host.Failure?error.getMessage():disconnected?"连接中断，正在恢复…":"读取稍慢，正在重试…",true);
        nextRead(error);
    }
    private void fault(Exception error){
        if(error instanceof java.io.IOException&&!(error instanceof Host.Failure)){
            disconnected=true;identified=false;
            if(state!=null)observe(false);
        }
        if(changing){
            leave();
            syncNote=error instanceof Host.Failure?error.getMessage():"连接中断，正在核对原会话。";
            notice(syncNote,true);
            return;
        }
        pendingText="";drawHistory();disconnectStream();
        String msg=error instanceof Host.Failure?error.getMessage():(error instanceof java.net.SocketTimeoutException||error.getCause() instanceof java.net.SocketTimeoutException)?"连接超时，正在核对状态。":
            error instanceof SSLException?"TLS 验证失败，请检查证书和私有入口。":"连接中断，恢复后将重新读取状态。";
        if(state==null){frame("offline");add(root,button("重新读取",false,this::restore),FULL,dp(50),0,12);notice(msg,true);return;}
        if(!state.paired()){
            main.removeCallbacks(tick);resetRetry();identified=false;disconnectStream();Continuity.connected(this,false);
            login();notice(msg,true);return;
        }
        if(state.uncertain()){
            msg="上次提交未确认，正在核对。";
        }
        if(!unsent.isEmpty()&&draft!=null&&!state.uncertain())draft.setText(unsent);
        unsent="";
        if(!"room".equals(view)&&!"list".equals(view))fallback();
        notice(msg,true);
        if(send!=null){send.setEnabled(false);send.setAlpha(.42f);}
        if(draft!=null)draft.setEnabled(true);
        nextRead(error);
    }
    static long retryDelay(Host.State s,Exception error,int attempt){
        boolean linkDown=error instanceof Nearby.Unavailable&&!s.uncertain()&&s.change.isEmpty();
        if(linkDown&&attempt==0)return 400;
        // When an old lease needs reconciliation, split one 7.2 s backoff into
        // two intervals. Later retries keep their schedule even after two crashes.
        if(linkDown&&attempt>=2&&!s.lastGrant.isEmpty()&&s.creating.isEmpty()){
            if(attempt==2)return 2100;
            if(attempt==3)return 5100;
            attempt--;
        }
        return Math.min(24000L,1800L<<Math.min(4,attempt));
    }
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        android.content.Context process=getApplicationContext();
        P2p.initialize=()->computer.iroh.IrohAndroid.installAndroidContext(process);
        picker=new Picker(this,this::showFiles,msg->notice(msg,true));
        radio=new Radio(this);notices=new Notices(this);
        blue=saved!=null&&saved.getBoolean("localChat",false);
        stone=new Stone(getResources().getDisplayMetrics().density);
        vault=new DeviceSpace(new Vault(getApplicationContext()),Takeover::reconcile);
        String label="";
        try{label=BluetoothResults.clean(android.provider.Settings.Global.getString(getContentResolver(),"device_name"));}
        catch(RuntimeException ignored){}
        if(label.isEmpty())label=BluetoothResults.clean(Build.MODEL);
        if(label.length()>60)label=label.substring(0,60);
        vault.phoneLabel=label.isEmpty()?"Android":label;
        local=new BlueStore(name->new Vault(getApplicationContext(),name,true));
        backup=new BackupSheet(this,stone,BLUE_IO,local,panels,(model,configured,profile)->{
            if(blue){blueProvider=profile;updateBlueSettings(model,configured);}
            else if(loginAddress!=null&&loginAddress.length()==0)suggestion(loginAddress);
        });
        root=stack(true);root.setGravity(Gravity.TOP);root.setBackgroundColor(CHALK);
        root.setPadding(dp(14),dp(1),dp(14),dp(6));
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,w)->{
            android.graphics.Insets bars=w.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(dp(14)+bars.left,dp(1)+bars.top,dp(14)+bars.right,dp(6)+bars.bottom);
            return w;
        });
        setContentView(root);frame("loading");
    }
    @Override protected void onSaveInstanceState(Bundle bundle){
        super.onSaveInstanceState(bundle);
        bundle.putBoolean("localChat",blue);
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;if(meter!=null)meter.resume();
    }
    @Override protected void onPause(){
        foreground=false;if(meter!=null)meter.pause();super.onPause();
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);
        if(active)goToNotice();
    }
    private boolean goToNotice(){
        String route=Notices.consume(this,getIntent());if(route.isEmpty())return false;
        if(page!=null&&route.equals(page.route)&&active&&foreground){
            panels.clear();return false;
        }
        String[] keys=route.split("#",-1);
        if(keys.length==2&&keys[0].equals("local")){
            handoff();resetSurface();exchange=null;stopping=false;blue=true;blankRemote=false;
            frame("loading");openBlue(c->c.select(keys[1]));return true;
        }
        if(keys.length!=3||keys[2].isEmpty())return false;
        Continuity.foreground();resetSurface();exchange=null;stopping=false;blue=blankRemote=false;
        frame("loading");notice("正在连接",false);
        run(h->{
            if(!route.equals(h.state.route(keys[2]))||vault.paused()||!h.state.paired())return null;
            h.reconnect(0);
            HistorySource source=new HistorySource.Remote(h);
            Host.Snapshot latest=source.page(keys[2],Pages.Budget.of(h.state).count(),-1,null);
            source.select(keys[2]);return latest;
        },v->{
            if(v==null){restore();devices();return;}
            identified=true;disconnected=false;Continuity.connected(this,true);room((Host.Snapshot)v);
        });
        return true;
    }
    @Override protected void onStart(){
        super.onStart();viewer=new java.lang.ref.WeakReference<>(this);main.removeCallbacks(restRadio);systemPage=false;active=true;Nearby.foreground=true;backup.resume();
        if(!blue&&!blankRemote&&!"list".equals(view))Continuity.foreground();
        if(goToNotice())return;
        if(!blue&&Continuity.exhausted(state)&&!stoppedRetries){
            stoppedRetries=disconnected=true;identified=false;job=false;
            notice("连接已中断 · 点此重试",true);status.setMinimumHeight(dp(44));status.setOnClickListener(v->reconnectManually());return;
        }
        if(importResult!=null){Runnable read=importResult;importResult=null;main.post(read);}
        if(documentPause){
            documentPause=false;
            if(nearbyPicker!=null)nearbyPicker.resume();
            if(pausedResult!=null){
                Runnable deliver=pausedResult;pausedResult=null;deliver.run();return;
            }
            if(!blue&&state!=null&&state.paired()&&!"paused".equals(view))after(150);
            return;
        }
        if(!searching.isEmpty()&&remoteHistory!=null){
            job=false;requestHits((SessionRows)remoteHistory.getAdapter(),false);return;
        }
        if(stoppedRetries&&!blue){job=false;return;}
        generation++;job=false;identified=false;if(blue){if("list".equals(view))select("");else openBlue(null);}else restore();
    }
    private final Runnable restRadio=()->{if(!active)SERIAL.execute(()->{if(!Nearby.foreground&&!Continuity.owns())Nearby.idle();});};
    @Override protected void onStop(){
        foreground=false;if(meter!=null)meter.pause();handoff();active=false;searchEpoch++;loadingHits=false;warmEpoch++;pageEpoch++;paging=false;holding=false;
        if(spinner!=null)spinner.setVisibility(View.GONE);
        Nearby.foreground=false;radio.stop();main.removeCallbacks(restRadio);main.postDelayed(restRadio,10000);documentPause=posting||picker.picking()||systemPage||backup.picking()||importing!=null||permissionResult!=null||(nearbyPicker!=null&&nearbyPicker.pause());backup.pause();main.removeCallbacks(tick);
        disconnectStream();
        if(documentPause){super.onStop();return;}
        if(nearbyPicker!=null)nearbyPicker.close();
        panels.clear();pausedResult=null;generation++;if(!blue&&!identified)Nearby.cancelOpening();
        changing=false;eye.phase(0,0);
        modeTitle.setText(EyeActions.title(blue));
        if(send!=null)send.setEnabled(false);
        // A completed background write must not reappear as an unsent draft.
        unsent="";
        super.onStop();
    }
    @Override protected void onDestroy(){transfer++;picker.destroy();if(nearbyPicker!=null)nearbyPicker.close();super.onDestroy();}
    private void restore(){
        if(!blankRemote)notice("正在读取本机状态…",false);
        run(h->{
            if(!h.state.ticketId.isEmpty()||!h.state.secret.isEmpty()||!h.state.code.isEmpty()){
                h.state.clearTicket();h.save();
            }
            if(vault.paused())return null;
            // The next refresh performs lease reconciliation and identity
            // verification on the same bounded retry path.
            return "";
        },v->{
            if(v==null){
                frame("paused");notice("已断开",false);
                compact(root,button("连接",false,this::devices),20);return;
            }
            if(!((String)v).isEmpty())syncNote=(String)v;
            if(state.paired())refresh();
            else if(blankRemote&&page!=null){notice("",false);send.setEnabled(true);}
            else login();
        });
    }
    private void compact(LinearLayout group,Button button,int gap){
        LinearLayout.LayoutParams box=new LinearLayout.LayoutParams(AUTO,AUTO);
        box.gravity=Gravity.CENTER_HORIZONTAL;box.topMargin=dp(gap);group.addView(button,box);
    }
    private TextView centered(String label,int size,int ink,boolean bold){
        TextView t=text(label,size,ink,bold);t.setGravity(Gravity.CENTER);return t;
    }
    private LinearLayout panel(ScrollView scroll){return panel(scroll,root);}
    private LinearLayout panel(ScrollView scroll,LinearLayout holder){
        LinearLayout group=stack(true);
        group.setGravity(Gravity.CENTER);group.setPadding(dp(5),dp(14),dp(5),dp(14));
        scroll.setFillViewport(true);scroll.setClipToPadding(false);
        scroll.addView(group,new ScrollView.LayoutParams(FULL,AUTO));
        add(holder,scroll,FULL,0,1,0);
        return group;
    }
    private void login(){
        frame("login");
        savedText=draftId="";
        notice("",false);
        addressForm(root,null);
    }
    private void addDevice(){
        Dialog d=new Dialog(this);d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout content=stack(true),header=stack(false);
        content.setPadding(dp(16),dp(22),dp(16),dp(16));
        header.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);drawerClose(header,d);
        add(content,header,FULL,AUTO,0,0);
        addressForm(content,d);
        d.setContentView(content);d.getWindow().setBackgroundDrawable(surface(CHALK,18));
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        panels.open(d);d.getWindow().setLayout(FULL,FULL);
    }
    private void addressForm(LinearLayout holder,Dialog dialog){
        boolean adding=dialog!=null;
        ScrollView scroll=new ScrollView(this);
        LinearLayout form=panel(scroll,holder);
        EditText url=input("局域网 IP 或私有 HTTPS 地址",false);
        url.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        String[] verifiedPin={adding?"":state.pin};
        String[] checkedAddress={adding?"":state.endpoint};
        ConnectionInfo[] imported={null};
        if(adding||!state.hostId.startsWith("legacy-"))pathPicker(form,url,imported);
        url.setContentDescription("连接地址");
        if(!adding){
            loginAddress=url;url.setText(state.endpoint);
            if(state.endpoint.isEmpty())suggestion(url);else if(state.hostId.startsWith("legacy-"))url.setEnabled(false);
        }
        add(form,url,FULL,AUTO,0,0);
        EditText password=stone.secret(this,"连接密码");
        url.setTag(password);add(form,stone.connectionField(password),FULL,AUTO,0,12);
        TextView error=text("",13,RED,false);error.setVisibility(View.GONE);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(form,error,FULL,AUTO,0,8);
        Button action=button("连接",false,()->{});
        stone.badge(action);action.setContentDescription("连接");
        compact(form,action,18);form.setTag(action);
        action.setOnClickListener(v->{
            if(!active||!action.isEnabled()||state==null||!panels.current(dialog))return;
            final String value;
            try{value=Nearby.input(url.getText().toString());}
            catch(Host.Failure invalid){url.setError(invalid.getMessage());url.requestFocus();return;}
            if(password.length()>256){password.setError("请输入连接密码。");password.requestFocus();return;}
            ConnectionInfo info=imported[0];
            if(info!=null)try{info.verify(adding?null:state,value);}
            catch(Host.Failure invalid){url.setError(invalid.getMessage());return;}
            if(!adding&&!state.pin.isEmpty()&&!Nearby.local(value)){
                url.setError("已绑定电脑指纹，请使用原电脑的安全通道。");return;
            }
            if(info==null&&value.startsWith("relay://")&&(adding||!value.equals(state.endpoint)||state.pin.isEmpty())){
                url.setError("请先通过已验证的电脑连接，再切换中继。");return;
            }
            final String trusted=info!=null?info.pin:!Nearby.local(value)?"":!adding&&!state.pin.isEmpty()?state.pin:checkedAddress[0].equals(value)?verifiedPin[0]:"";
            if(Nearby.local(value)&&trusted.isEmpty()){
                url.setEnabled(false);action.setEnabled(false);error.setVisibility(View.GONE);
                final int probe=generation;
                SERIAL.execute(()->{
                    try{
                        if(generation!=probe)return;
                        String pin=vault.trustedPin(value,"");
                        if(pin.isEmpty())Nearby.probe(value);
                        else throw new Nearby.Fingerprint(pin);
                    }
                    catch(Exception ex){
                        boolean remembered=false;
                        if(ex instanceof Nearby.Fingerprint)try{remembered=!vault.trustedPin(value,((Nearby.Fingerprint)ex).pin).isEmpty();}catch(Exception ignored){}
                        final boolean known=remembered;
                        main.post(()->{
                        if(generation!=probe||!active||!url.isAttachedToWindow())return;
                        url.setEnabled(true);action.setEnabled(true);
                        if(!panels.current(dialog))return;
                        if(ex instanceof Nearby.Fingerprint){
                            Nearby.Fingerprint fp=(Nearby.Fingerprint)ex;
                            if(known){checkedAddress[0]=value;verifiedPin[0]=fp.pin;action.performClick();return;}
                            AlertDialog verify=new AlertDialog.Builder(this).setTitle("核对电脑连接指纹")
                                .setMessage(fp.display()+"\n\n请与电脑「手机连接」逐组核对。")
                                .setNegativeButton("取消",null).setPositiveButton("完全一致",null).create();
                            alert(verify);
                            verify.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(clicked->{
                                if(!panels.current(verify))return;
                                panels.close(verify);checkedAddress[0]=value;verifiedPin[0]=fp.pin;
                                main.post(()->{if(active&&generation==probe&&panels.current(dialog))action.performClick();});
                            });
                        }else{
                            error.setText(ex instanceof Host.Failure?ex.getMessage():value.startsWith("bt://")?"蓝牙连接失败，请确认电脑已在「手机连接」开启蓝牙通道。":"无法核对电脑指纹，请检查连接方式和地址。");error.setVisibility(View.VISIBLE);
                        }
                    });}
                });
                return;
            }
            final char[] entry=new char[password.length()];
            password.getText().getChars(0,entry.length,entry,0);password.getText().clear();
            final int stamp=generation;
            final String route=state.route(""),expected=info!=null?info.host:adding?"":state.hostId;
            boolean editable=url.isEnabled();
            action.setEnabled(false);url.setEnabled(false);password.setEnabled(false);error.setVisibility(View.GONE);
            java.util.function.Consumer<Exception> failed=e->{
                if(!active||generation!=stamp||!action.isAttachedToWindow())return;
                action.setEnabled(true);url.setEnabled(editable);password.setEnabled(true);
                error.setText(e instanceof Host.Failure?e.getMessage():e instanceof SSLException?"TLS 验证失败，请检查证书和私有入口。":
                    e instanceof java.net.SocketTimeoutException?"连接超时。":"无法连接，请检查地址和网络。");
                error.setVisibility(View.VISIBLE);
            };
            SERIAL.execute(()->{
                try{
                    if(generation!=stamp)return;
                    Host.State candidate=vault.reuse(value,trusted,route);
                    if(generation!=stamp)return;
                    if(candidate==null&&entry.length==0)throw new Host.Failure("请输入连接密码。");
                    if(candidate!=null&&!expected.isEmpty()&&!expected.equals(candidate.hostId))
                        throw new Host.Failure("电脑身份已变化。");
                    Host.State verified=candidate!=null?candidate:Host.authenticate(value,entry,expected,trusted);
                    main.post(()->{
                        if(!active||generation!=stamp||!action.isAttachedToWindow()||!panels.current(dialog)){
                            failed.accept(new Host.Failure("连接已中断。"));return;
                        }
                        if(adding&&!panels.begin(dialog))return;
                        SERIAL.execute(()->{
                            try{
                                if(generation!=stamp)return;
                                vault.enroll(verified,adding||candidate!=null,route);Nearby.keepOnly(value);
                                main.post(()->{
                                    if(!active||generation!=stamp)return;
                                    resetSurface();savedText=draftId="";disconnected=false;state=null;
                                    frame("loading");restore();
                                });
                            }catch(Exception e){main.post(()->{if(adding)panels.unlock(dialog);failed.accept(e);});}
                        });
                    });
                }catch(Exception e){main.post(()->failed.accept(e));}finally{Arrays.fill(entry,(char)0);}
            });
        });
        password.setOnEditorActionListener((v,id,event)->id==EditorInfo.IME_ACTION_DONE&&action.performClick());
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int height=b-t;if(height<=0||height==ob-ot)return;
            LinearLayout.LayoutParams ap=(LinearLayout.LayoutParams)action.getLayoutParams();
            ap.topMargin=dp(height<dp(314)?10:18);action.setLayoutParams(ap);
            if(password.hasFocus())scroll.post(()->{
                if(!scroll.isAttachedToWindow()||!password.hasFocus())return;
                scroll.scrollTo(0,Math.min(Math.max(0,password.getTop()-dp(8)),Math.max(0,action.getBottom()+dp(6)-scroll.getHeight())));
            });
        });
    }
    private void fallback(){
        frame("offline");
        LinearLayout row=stack(false);row.setGravity(Gravity.CENTER);
        add(row,editorAction("重试",true,this::reconnectManually),AUTO,AUTO,0,0);
        add(row,editorAction("历史",false,this::backToList),AUTO,AUTO,0,0);
        add(row,editorAction("设备空间",false,this::devices),AUTO,AUTO,0,0);
        add(root,row,FULL,AUTO,0,4);
    }
    private void observe(boolean online){
        final String route=state.route("");final long now=System.currentTimeMillis();
        SERIAL.execute(()->{try{vault.observed(route,online,now);}catch(Exception ignored){/* availability is only a hint */}});
    }
    private void devices(){
        if(!active||blue||changing)return;
        final Dialog parent=panels.top();
        final int key=generation;
        DIRECTORY.execute(()->{
            try{
                List<DeviceSpace.Row> rows=vault.savedRows(System.currentTimeMillis());
                main.post(()->{if(active&&generation==key&&panels.current(parent))showDevices(rows);});
            }catch(Exception e){main.post(()->{if(active&&generation==key&&panels.current(parent))Toast.makeText(this,"设备空间暂时无法读取。",Toast.LENGTH_SHORT).show();});}
        });
    }
    private int qualityColor(double score){
        double k=Math.min(1,Math.max(0,score));
        return android.graphics.Color.rgb((int)(157-78*k),(int)(72+34*k),(int)(60+24*k));
    }
    private final class Meter extends LinearLayout implements Runnable {
        final TextView latency=text("延时 —",12,DIM,false),rate=text("速率 —",12,DIM,false);
        final DeviceSpace.Row row;
        final Dialog owner;
        volatile int epoch;
        long ms;double mb;
        boolean dirty;
        Meter(DeviceSpace.Row row,Dialog owner){
            super(Phone.this);this.row=row;this.owner=owner;
            setOrientation(HORIZONTAL);setPadding(dp(32),0,dp(8),dp(6));
            add(this,latency,0,AUTO,4,0);add(this,rate,0,AUTO,6,0);
            ms=row.lastMs;mb=row.lastRate;render(false);
        }
        private void render(boolean live){
            latency.setText(ms>0?"延时 "+ms+"ms":"延时 —");rate.setText("速率 "+Pages.Budget.label(mb));
            latency.setTextColor(live&&ms>0?qualityColor(1-(ms-50)/500.0):DIM);
            rate.setTextColor(live&&mb>0?qualityColor(Math.log10(1+mb*100)/2):DIM);
        }
        public void onVisibilityAggregated(boolean shown){
            super.onVisibilityAggregated(shown);if(shown)resume();else pause();
        }
        protected void onDetachedFromWindow(){pause();if(meter==this)meter=null;super.onDetachedFromWindow();}
        void pause(){
            removeCallbacks(this);epoch++;
            if(dirty&&vault!=null){
                dirty=false;final long delay=ms;final double speed=mb;
                final String key=row.key,link=row.link;
                DIRECTORY.execute(()->{try{vault.rememberQuality(key,link,delay,speed);}catch(IOException ignored){}});
            }
        }
        void resume(){pause();if(row.active&&active&&foreground&&isShown())run();}
        public void run(){
            if(!row.active||!active||!foreground||!isAttachedToWindow()||!isShown()||!panels.current(owner))return;
            Pages.Budget b=state!=null&&state.paired()&&identified&&!disconnected&&!stoppedRetries&&
                !"paused".equals(view)&&row.link.equals(Pages.Budget.identity(state))?Pages.Budget.of(state):null;
            boolean live=b!=null&&b.recent()&&b.latency()>0&&b.rate()>0;
            if(live){ms=b.latency();mb=b.rate();dirty=true;}
            render(live);
            if(b!=null&&state.qualityV1&&Nearby.local(state.endpoint)&&!posting&&!job&&!paging&&
               (page==null||!page.running)&&(channel==null||!channel.running())&&b.probeDue()){
                int stamp=epoch,key=generation;Host.State copy=state.reader();
                PREFETCH.execute(()->Nearby.measure(copy,()->stamp==epoch&&key==generation));
            }
            postDelayed(this,1800);
        }
    }
    private void linkQuality(LinearLayout body,Dialog owner,DeviceSpace.Row row){
        Meter bar=new Meter(row,owner);if(row.active)meter=bar;add(body,bar,FULL,AUTO,0,0);
    }
    private void showDevices(List<DeviceSpace.Row> rows){
        Dialog d=new Dialog(this);d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout body=stack(true);body.setPadding(dp(16),dp(22),dp(16),dp(28));
        ScrollView list=new ScrollView(this);list.addView(body);
        LinearLayout header=stack(false);header.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        drawerClose(header,d);
        add(body,header,FULL,AUTO,0,0);
        menuRow(body,"添加设备",this::addDevice);
        if(state!=null&&state.paired()&&!view.equals("paused"))menuRow(body,"断开",this::disconnect);
        for(DeviceSpace.Row row:rows){
            String label=!row.name.isEmpty()?row.name:row.endpoint.startsWith("bt://")?"蓝牙电脑 · "+row.endpoint.substring(row.endpoint.length()-5):row.endpoint.replaceFirst("^https://","");
            LinearLayout line=stack(false);
            Button target=button(label,false,()->connectDevice(row));
            stone.row(target,false);target.setTag(row.name);
            Drawable pc=getDrawable(R.drawable.rez_computer).mutate();
            pc.setTint(row.active?MOSS:INK);pc.setBounds(0,0,dp(18),dp(18));target.setCompoundDrawablesRelative(pc,null,null,null);
            target.setCompoundDrawablePadding(dp(8));
            if(row.active)target.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
            target.setContentDescription("连接 "+label);
            add(line,target,0,dp(52),1,0);
            TextView stateLabel=text(row.unsettled?"待核对":row.active&&row.paired&&disconnected&&!stoppedRetries?"重连中":row.status,12,"已连接".equals(row.status)||"在线".equals(row.status)?MOSS:DIM,false);
            add(line,stateLabel,AUTO,AUTO,0,0);
            Button options=button("⋯",false,()->{});
            options.setOnClickListener(v->deviceOptions(row,target,v));
            options.setContentDescription(label+" · 管理");add(line,options,dp(48),dp(48),0,0);
            add(body,line,FULL,AUTO,0,2);linkQuality(body,d,row);
        }
        d.setContentView(list);d.setCanceledOnTouchOutside(true);
        Window window=d.getWindow();window.setBackgroundDrawable(surface(CHALK,18));window.setGravity(Gravity.START);
        panels.open(d);window.setLayout(Math.min(dp(360),Math.max(dp(234),root.getWidth()-dp(38))),FULL);
    }
    private void connectDevice(DeviceSpace.Row row){
        if(row.active&&row.paired&&!"paused".equals(view)&&state!=null&&state.paired()){
            if(job){
                if(!pendingText.isEmpty())return;
                resetSurface();disconnected=true;
            }else panels.clear();
            main.removeCallbacks(tick);
            if(stoppedRetries||disconnected||"offline".equals(view)){
                resetRetry();identified=false;failures=0;
                notice("正在重连…",false);
            }
            refresh();return;
        }
        switchDevice(row.key,false,false);
    }
    private void deviceOptions(DeviceSpace.Row row,Button target,View options){
        String[] labels=row.local&&row.paired&&row.active?
            new String[]{"重命名","重新连接","从手机移除","切换通道"}:new String[]{"重命名","重新连接","从手机移除"};
        String last=row.lastOnline==0?"":(" · "+android.text.format.DateFormat.format("MM-dd HH:mm",row.lastOnline));
        AlertDialog actions=new AlertDialog.Builder(this).setTitle(row.endpoint+"\n"+row.status+last).setItems(labels,null).create();
        alert(actions);
        // Android's default list handler would dismiss the options before the edit/confirm dialog.
        actions.getListView().setOnItemClickListener((parent,view,i,id)->{
            if(!panels.current(actions))return;
            if(i==1&&row.paired){connectDevice(row);return;}
            if(i==3){changePath(row);return;}
            String current=(String)target.getTag();
            String label=current.isEmpty()?row.endpoint:current;
            if(i==0){
                EditText name=input("电脑名称",false);name.setInputType(InputType.TYPE_CLASS_TEXT);
                name.setText(current);
                AlertDialog rename=new AlertDialog.Builder(this).setTitle(row.endpoint).setView(insetInput(name))
                    .setNegativeButton("取消",null).setPositiveButton("确定",null).create();
                alert(rename);
                rename.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                    String value=name.getText().toString().trim();
                    saveLocal(rename,SERIAL,()->{
                        vault.rename(row.key,value);
                        return ()->{
                            target.setText(value);target.setContentDescription("连接 "+value);
                            target.setTag(value);options.setContentDescription(value+" · 管理");
                        };
                    },name::setError);
                });
                return;
            }
            AlertDialog confirm=new AlertDialog.Builder(this).setTitle(label)
                .setMessage(i==1&&row.unsettled&&!row.paired?
                    "请先核对未确认的操作。重新连接只保留旧请求编号，不会重发。":
                    "将移除此手机保存的设备凭据。")
                .setNegativeButton("取消",null).setPositiveButton(i==1?"重新连接":"移除",(d,n)->switchDevice(row.key,i==1,i==2)).create();
            alert(confirm);
        });
    }
    private void disconnect(){
        if(!active||changing||blue)return;
        Continuity.connected(this,false);blankRemote=false;resetSurface();int key=generation;disconnected=false;
        frame("loading");savedText=draftId="";state=null;
        SERIAL.execute(()->{
            if(key!=generation)return;
            String report="";
            try{if(!vault.pause())report="未收到退出回执，原会话已停止续租。";}
            catch(Exception e){report="断开未确认，请核对设备状态。";}
            Nearby.idle();String note=report;
            main.post(()->{if(active&&key==generation){restore();if(!note.isEmpty())Toast.makeText(this,note,Toast.LENGTH_LONG).show();}});
        });
    }
    private void switchDevice(String id,boolean repair,boolean remove){
        if(!active||changing||blue)return;
        Continuity.connected(this,false);blankRemote=false;resetSurface();int key=generation;disconnected=false;failures=0;
        frame("loading");savedText=draftId="";state=null;limit=12;
        notice("正在切换…",false);
        SERIAL.execute(()->{
            if(key!=generation)return;
            String problem="";
            try{if(!vault.activate(id,repair,remove))problem="原设备未确认退出，已停止续租。";}
            catch(Exception e){problem=e instanceof Host.Failure?e.getMessage():"设备切换失败。";}
            Nearby.idle();final String alert=problem;
            main.post(()->{if(!active||generation!=key)return;
                frame("offline");restore();
                if(!alert.isEmpty()){notice(alert,true);Toast.makeText(this,alert,Toast.LENGTH_LONG).show();}
            });
        });
    }
    private void refresh(){
        if(!active||blue||changing||job||state==null||view.equals("paused")||!searching.isEmpty())return;
        if(!state.paired()){login();return;}
        if(stoppedRetries)return;
        syncPending=false;final boolean register=!identified;
        if(register&&(!blankRemote||linkRetries>0))connecting();indicate();
        final boolean blank=blankRemote;
        final int pathAttempt=Math.max(0,failures-1);
        final boolean[] changedPath={false};
        Host.Snapshot previous=page;
        final int count=limit;
        final long window=-1;
        final JsonObject[] observed=new JsonObject[1];
        run(h->{
            if(!h.state.lastGrant.isEmpty()&&(register||h.state.change.isEmpty())){
                String note=Takeover.reconcile(h,pathAttempt);
                if(!note.isEmpty())observed[0]=Host.obj("note",note);
            }
            if(register){
                changedPath[0]=h.reconnect(pathAttempt);
                if(h.state.hostName.isEmpty()&&h.state.endpoint.startsWith("bt://")){
                    String name=radio.known(h.state.endpoint);
                    if(!name.isEmpty()){h.state.hostName=name;h.save();}
                }
            }
            if(blank)return Boolean.TRUE;
            if(!h.state.creating.isEmpty()&&h.state.create&&!h.state.uncertain()&&h.state.lastGrant.isEmpty())h.newConversation(false);
            if(h.state.sid.isEmpty())return new HistorySource.Remote(h).list(40,null);
            if(window<0&&!register&&previous!=null&&(!previous.locked||previous.running)&&
               !h.state.uncertain()&&h.state.change.isEmpty()&&previous.route.equals(h.state.route(h.state.sid))
               &&previous.unchanged(h.live(h.state.sid)))return previous;
            return new HistorySource.Remote(h).page(h.state.sid,count,window,previous);
        },v->{
            boolean restored=disconnected;disconnected=false;identified=true;observe(true);Continuity.connected(this,true);
            if(Boolean.TRUE.equals(v)){
                resetRetry();if(send!=null)send.setEnabled(true);
                notice("",false);return;
            }
            if(v instanceof List<?>||channel!=null&&channel.healthy())resetRetry();
            if(observed[0]!=null)syncNote=Host.text(observed[0],"note");
            if(v instanceof Host.Snapshot){
                room((Host.Snapshot)v);
            }
            else sessions((List<?>)v);
            if(!state.creating.isEmpty())notice("新建结果未知，已保留请求编号。",true);
            if((restored||changedPath[0])&&state!=null&&!state.uncertain()&&state.change.isEmpty()&&status.getCurrentTextColor()!=RED){
                String path=state.endpoint.startsWith(P2p.PREFIX)?"P2P":state.endpoint.startsWith("bt://")?"蓝牙":state.endpoint.startsWith("relay://")?"HTTPS 中继":"局域网";
                notice(changedPath[0]?"已通过"+path+"重连":"已重连",false);
            }
        },this::readFailure);
    }
    private final class SessionRows extends BaseAdapter {
        List<?> rows;
        final boolean create=blue||state.create;
        HistorySource.Hits results;
        String pendingSid=blue?"":state.pendingSid;
        boolean more;
        final HistorySource.Days days=new HistorySource.Days();
        SessionRows(List<?> rows){this.rows=rows;days.rebuild(rows);more=rows instanceof Host.Catalog&&((Host.Catalog)rows).more;}
        void next(){
            if(!searching.isEmpty()){if(results!=null&&results.more&&!loadingHits)requestHits(this,true);return;}
            if(!active||job||!more||remoteHistory==null||remoteHistory.getAdapter()!=this||rows.isEmpty())return;
            final JsonObject last=(JsonObject)rows.get(rows.size()-1);
            loadCatalog(last,v->{
                if(remoteHistory==null||remoteHistory.getAdapter()!=this)return;
                Host.Catalog next=(Host.Catalog)v;
                Set<String> ids=new HashSet<>();Host.Catalog combined=new Host.Catalog();
                for(Object row:rows){JsonObject r=(JsonObject)row;ids.add(Host.text(r,"sessionId"));combined.add(r);}
                for(JsonObject r:next)if(ids.add(Host.text(r,"sessionId")))combined.add(r);
                more=next.more&&combined.size()>rows.size();combined.more=more;
                refresh(combined);notice("",false);
            },e->{
                if(!blue&&(state==null||!state.paired())){fault(e);return;}
                notice("未能加载更多，滑动重试",true);
            });
        }
        public int getCount(){return results!=null?results.size()+(results.more?1:0):days.visible.size()+(more?1:0);}
        public JsonObject getItem(int position){
            if(results!=null)return position>=results.size()?null:results.get(position);
            return position==days.visible.size()?null:days.visible.get(position);
        }
        public long getItemId(int position){return position;}
        public int getViewTypeCount(){return 3;}
        public int getItemViewType(int i){return getItem(i)==null?2:HistorySource.Days.header(getItem(i))?1:0;}
        String id(int position){
            JsonObject x=getItem(position);
            return x==null?"":HistorySource.Days.header(x)?"#"+Host.text(x,"_day"):Host.text(x,"sessionId");
        }
        void activate(int pos,View v){
            JsonObject row=getItem(pos);
            if(row==null){next();return;}
            if(!HistorySource.Days.header(row)){select(id(pos));return;}
            int offset=v==null?0:v.getTop();
            days.toggle(row);days.rebuild(rows);notifyDataSetChanged();
            remoteHistory.setSelectionFromTop(pos,offset);
        }
        public View getView(int position,View recycled,ViewGroup parent){
            if(getItemViewType(position)!=0){
                TextView h=recycled==null?text("",13,MOSS,true):(TextView)recycled;
                h.setMinHeight(dp(44));h.setGravity(Gravity.CENTER_VERTICAL);
                h.setSingleLine();h.setEllipsize(android.text.TextUtils.TruncateAt.END);
                h.setPadding(dp(6),0,dp(6),0);
                JsonObject header=getItem(position);
                if(header==null){h.setText("加载更多");return h;}
                int total=header.get("count").getAsInt(),count=header.get("shown").getAsInt();
                String label=Host.text(header,"label");
                h.setText((count==total?"▾  ":"▸  ")+label+"   "+(count>0&&count<total?count+"/":"")+total);
                h.setContentDescription((count==total?"折叠 ":"展开 ")+label);
                return h;
            }
            LinearLayout card=(LinearLayout)recycled;
            if(card==null){
                card=stack(true);card.setPadding(dp(6),dp(7),dp(6),dp(7));
                card.setBackgroundColor(CHALK);
                TextView label=text("",14,INK,false);
                label.setMaxLines(2);label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                add(card,label,FULL,AUTO,0,0);
                add(card,text("",12,DIM,false),FULL,AUTO,0,2);
            }
            JsonObject row=getItem(position);
            ((TextView)card.getChildAt(0)).setText(Host.title(row));
            boolean busy=Host.flag(row,"running",true);
            TextView detail=(TextView)card.getChildAt(1);
            detail.setTextColor(busy?RED:DIM);
            String action=id(position).equals(pendingSid)?"核对回执":busy?"进行中":"查看会话";
            long when=row.get("updatedAt").getAsLong();
            if(row.has("rounds"))action=row.get("rounds").getAsInt()+" 轮";
            String snippet=Host.text(row,"snippet");
            detail.setMaxLines(2);detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
            detail.setText(!snippet.isEmpty()?snippet:when==0?action:action+"  ·  "+android.text.format.DateUtils.getRelativeTimeSpanString(when));
            return card;
        }
        void refresh(List<?> next){
            more=next instanceof Host.Catalog&&((Host.Catalog)next).more;
            if(pendingSid.equals(blue?"":state.pendingSid)&&rows.equals(next)&&java.time.ZoneId.systemDefault().getId().equals(days.zone))return;
            // Keep the same row and pixel offset when another device moves a newer
            // session to the front. At the top, always show the newest session.
            int at=remoteHistory.getFirstVisiblePosition();
            View top=remoteHistory.getChildAt(0);
            int offset=top==null?0:top.getTop();
            String anchor=top!=null&&at>=0&&at<getCount()&&(at>0||offset<0)?id(at):"";
            rows=next;days.rebuild(rows);pendingSid=blue?"":state.pendingSid;notifyDataSetChanged();
            if(!anchor.isEmpty())for(int i=0;i<getCount();i++){
                if(anchor.equals(id(i))){remoteHistory.setSelectionFromTop(i,offset);break;}
            }
        }
    }
    private void loadCatalog(JsonObject last,Result done,java.util.function.Consumer<Exception> failed){
        if(!blue){run(h->new HistorySource.Remote(h).list(40,last),done,failed);return;}
        if(job)return;
        final int stamp=generation;job=true;
        BLUE_IO.execute(()->{
            try{
                Host.Catalog rows=new HistorySource.Local(local).list(40,last);
                main.post(()->{if(active&&generation==stamp&&blue){job=false;done.done(rows);}});
            }catch(Exception e){main.post(()->{if(active&&generation==stamp&&blue){job=false;failed.accept(e);}});}
        });
    }
    private void requestHits(SessionRows adapter,boolean append){
        if(!active||remoteHistory==null||adapter!=remoteHistory.getAdapter()||searching.isEmpty())return;
        int stamp=generation,op=++searchEpoch;loadingHits=true;
        final int offset=append?adapter.results.size():0;
        final String query=searching;
        final boolean independent=blue;
        final Host.State copy=blue?null:state.reader();
        HistorySource.Cancel cancel=()->!active||stamp!=generation||op!=searchEpoch;
        SEARCH.execute(()->{
            if(cancel.stale())return;
            try{
                HistorySource source=independent?new HistorySource.Local(local):new HistorySource.Remote(new Host(copy,s->{}));
                HistorySource.Hits result=source.search(query,offset,20,cancel);
                main.post(()->{
                    if(cancel.stale()||remoteHistory==null||adapter!=remoteHistory.getAdapter())return;
                    loadingHits=false;
                    if(append){
                        Set<String> ids=new HashSet<>();
                        for(JsonObject old:adapter.results)ids.add(Host.text(old,"sessionId"));
                        for(JsonObject item:result)if(ids.add(Host.text(item,"sessionId")))adapter.results.add(item);
                        adapter.results.more=result.more&&adapter.results.size()>offset;
                    }else adapter.results=result;
                    adapter.notifyDataSetChanged();if(!append)remoteHistory.setSelection(0);
                    notice(result.titleOnly?"仅搜索标题和工作区":adapter.results.isEmpty()?"未找到会话":result.capped&&!result.more?"请缩小搜索范围":"",false);
                });
            }catch(Exception e){main.post(()->{
                if(cancel.stale())return;
                loadingHits=false;notice(e instanceof Host.Failure?e.getMessage():"搜索暂不可用",true);
            });}
        });
    }
    private EditText searchBox(){
        EditText field=input("搜索会话",false);
        field.setSingleLine();field.setTextSize(14);field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
        field.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int n,int m){}
            public void afterTextChanged(android.text.Editable s){}
            public void onTextChanged(CharSequence s,int a,int n,int m){
                if(remoteHistory==null||!field.isAttachedToWindow())return;
                SessionRows adapter=(SessionRows)remoteHistory.getAdapter();
                if(pendingSearch!=null)main.removeCallbacks(pendingSearch);
                searchEpoch++;loadingHits=false;searching=s.toString().trim();main.removeCallbacks(tick);
                adapter.results=searching.isEmpty()?null:new HistorySource.Hits();
                adapter.notifyDataSetChanged();notice("",false);
                if(searching.isEmpty()){after(10000);return;}
                pendingSearch=()->requestHits(adapter,false);main.postDelayed(pendingSearch,240);
            }
        });
        field.setOnEditorActionListener((v,id,e)->{
            if(id!=EditorInfo.IME_ACTION_SEARCH)return false;
            ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(v.getWindowToken(),0);return true;
        });
        return field;
    }
    private void sessions(List<?> rows){
        if(!searching.isEmpty())return;
        if(rows.isEmpty()&&remoteHistory==null&&"list".equals(view)){
            notice("",false);after(10000);return;
        }
        if(remoteHistory!=null&&!rows.isEmpty()){
            SessionRows adapter=(SessionRows)remoteHistory.getAdapter();
            if(adapter.create==(blue||state.create)){
                if(adapter.rows.size()>rows.size()&&rows instanceof Host.Catalog&&((Host.Catalog)rows).more){
                    Set<String> known=new HashSet<>();Host.Catalog merged=new Host.Catalog();
                    for(Object x:rows){JsonObject r=(JsonObject)x;known.add(Host.text(r,"sessionId"));merged.add(r);}
                    for(Object x:adapter.rows){JsonObject r=(JsonObject)x;if(known.add(Host.text(r,"sessionId")))merged.add(r);}
                    merged.more=adapter.more;rows=merged;
                }
                adapter.refresh(rows);notice("",false);after(10000);return;
            }
        }
        if(!blue&&page!=null&&(page.running||channel!=null&&channel.running()))handoff();
        frame("list");
        notice("",false);
        if(blue)eye.phase(1,0xff158cff);
        LinearLayout header=stack(false);header.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        if(!rows.isEmpty()&&(blue||state.searchV1))add(header,searchBox(),0,dp(46),1,0);
        if(blue||state.create)add(header,button("新会话",false,this::createRoom),AUTO,dp(48),0,0);
        add(root,header,FULL,AUTO,0,6);
        if(rows.isEmpty()){
            add(root,art(R.drawable.welcome),FULL,dp(96),0,40);
            add(root,text("尚无会话。",15,DIM,false),FULL,AUTO,0,20);
        }else{
            SessionRows adapter=new SessionRows(rows);
            remoteHistory=new ListView(this);
            remoteHistory.setDivider(new ColorDrawable(0));remoteHistory.setDividerHeight(dp(1));
            remoteHistory.setSelector(new RippleDrawable(ColorStateList.valueOf(0x26554433),null,surface(PAPER,14)));
            remoteHistory.setDrawSelectorOnTop(true);
            remoteHistory.setAdapter(adapter);
            remoteHistory.setOnScrollListener(new AbsListView.OnScrollListener(){
                public void onScrollStateChanged(AbsListView l,int mode){}
                public void onScroll(AbsListView l,int first,int visible,int total){
                    if(!searching.isEmpty()){
                        if(first>0&&first+visible>=total-3)adapter.next();
                        return;
                    }
                    if(first>0)main.removeCallbacks(tick);
                    else if(!job&&total<=40)after(10000);
                    if(adapter.more&&first>0&&visible+first>=total-4&&adapter.days.visible.size()>20)adapter.next();
                }
            });
            remoteHistory.setOnItemClickListener((parent,v,i,item)->{
                if(parent==remoteHistory&&active&&i>=0&&i<adapter.getCount())adapter.activate(i,v);
            });
            add(root,remoteHistory,FULL,0,1,8);
        }
        after(10000);
    }
    private boolean busyLocal(){
        if(exchange==null&&!stopping)return false;
        Toast.makeText(this,"请先停止生成",Toast.LENGTH_SHORT).show();return true;
    }
    private void chooseWorkspace(){
        final Dialog parent=panels.top();
        final String owner=state.route("");
        run(h->h.rpc("rez/mode",Host.obj("action","workspaces")),data->{
            if(!panels.current(parent)||!owner.equals(state.route("")))return;
            JsonObject options=(JsonObject)data;
            ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
            ids.add("");labels.add("跟随电脑");
            for(com.google.gson.JsonElement item:options.getAsJsonArray("items")){
                String id=Host.text(item.getAsJsonObject(),"id"),name=Host.text(item.getAsJsonObject(),"title");
                ids.add(id);labels.add(name.isEmpty()?id.substring(0,8):name);
                if(id.equals(Host.text(options,"selected")))labels.set(0,"跟随电脑 · "+labels.get(labels.size()-1));
            }
            AlertDialog choice=new AlertDialog.Builder(this).setSingleChoiceItems(labels.toArray(new String[0]),ids.indexOf(state.workspace),null)
                .setNegativeButton("取消",null).create();
            alert(choice);
            choice.getListView().setOnItemClickListener((p,v,i,l)->saveLocal(choice,SERIAL,()->{
                Host h=vault.open();
                if(!owner.equals(h.state.route("")))throw new Host.Failure("设备已变化。");
                h.state.workspace=ids.get(i);h.save();
                return ()->{if(state!=null&&owner.equals(state.route("")))state.workspace=ids.get(i);};
            },message->Toast.makeText(this,message,Toast.LENGTH_SHORT).show()));
        },e->Toast.makeText(this,"无法读取工作区",Toast.LENGTH_SHORT).show());
    }
    private void createRoom(){
        if(blue){
            if(job||busyLocal())return;
            panels.clear();openBlue(HistorySource.Local::create);return;
        }
        if(job||changing||blue||state==null||!state.paired()||!state.create)return;
        if(!state.creating.isEmpty()){
            String marker=state.creating,route=state.route("");
            AlertDialog alert=new AlertDialog.Builder(this).setTitle("新建结果未知")
                .setMessage("请先查看历史。确认后只结束本机等待，不会再次创建。")
                .setNegativeButton("取消",null).setPositiveButton("已核对",(d,n)->run(h->{
                    if(route.equals(h.state.route(""))&&marker.equals(h.state.creating)&&!h.newConversation(false)){
                        h.state.creating="";h.save();
                    }
                    return null;},v->refresh())).create();
            alert(alert);return;
        }
        blankRemote=false;panels.clear();notice("正在创建会话…",false);
        run(h->new HistorySource.Remote(h).create(),v->{
            if(Boolean.TRUE.equals(v)){limit=12;frame("loading");}
            refresh();
        });
    }
    private void select(String id){
        if(job)return;
        if(!searching.isEmpty()){searchEpoch++;loadingHits=false;}
        if(blue){
            if(busyLocal())return;
            panels.clear();
            if(id.isEmpty())loadCatalog(null,r->sessions((List<?>)r),e->notice("历史暂不可用",true));
            else{if(page!=null&&id.equals(page.id))frame("loading");openBlue(c->c.select(id));}
            return;
        }
        panels.clear();
        final String owner=state.route(state.sid);
        final int count=state.summaryV1?Pages.Budget.of(state).count():state.endpoint.startsWith("bt://")?8:12;
        notice("正在读取…",false);
        run(h->{
            if(!owner.equals(h.state.route(h.state.sid)))throw new Host.Failure("设备已切换。");
            if(!h.state.paired()){h.state.sid=id;h.save();return null;}
            HistorySource source=new HistorySource.Remote(h);
            Object next=id.isEmpty()?source.list(40,null):source.page(id,count,-1,null);
            // The selection becomes authoritative only after a verified read.
            source.select(id);return next;
        },v->{
            limit=count;blankRemote=false;
            if(v==null)login();
            else if(v instanceof Host.Snapshot){
                if(page!=null&&page.route.equals(((Host.Snapshot)v).route))frame("loading");
                room((Host.Snapshot)v);
            }
            else sessions((List<?>)v);
        },e->{
            if(state==null||!state.paired()||e instanceof SSLException){fault(e);return;}
            notice(e instanceof Host.Failure?e.getMessage():"读取未完成，请重试",true);
            after(3400);
        });
    }
    private void backToList(){if(!changing)select("");}
    @Override public void onBackPressed(){
        if(panels.back())return;
        if(!blue&&state!=null&&state.paired()&&job&&!identified){disconnect();return;}
        if(changing)leave();
        else if(view.equals("blue")||view.equals("room")||view.equals("offline"))backToList();
        else super.onBackPressed();
    }
    private Markdown markdown;
    private LinearLayout chat;
    private Follow channel;
    private Follow.Part partial;
    private Follow.Approval pending;
    private Button approvalButton;
    private Transcript transcript=new Transcript();
    private final LinkedHashMap<String,Bubble> cards=new LinkedHashMap<>();
    private int channelGeneration;
    private long retryAt;
    private String pendingText="",submittedText="",submittedRoute="",liveNote="";
    private volatile int warmEpoch;
    private void warmLast(){
        if(page==null||page.id.isEmpty()||page.running||partial!=null||paging||posting||exchange!=null)return;
        final Pages.Budget budget=Pages.Budget.of(blue?null:state);
        if(!budget.spare()||Runtime.getRuntime().maxMemory()<96L*1024*1024)return;
        final int marker=++warmEpoch;
        final Host.Snapshot live=page;
        history.postDelayed(()->{
            if(marker!=warmEpoch||!budget.spare()||live!=page||!active||job||disconnected&&!blue||
               paging||posting||partial!=null||exchange!=null||!pages.atTail(page,blue)||history.canScrollVertically(1))return;
            for(int i=live.parts.size()-1;i>=0;i--){
                Follow.Part part=live.parts.get(i);
                Bubble row=cards.get(part.key);
                if(row==null||part.noteSize<=0||part.noteSize>12000||part.notes.size()!=1)continue;
                if(row.note.isEmpty()&&!row.readingNote&&!transcript.visible(part))loadNote(row,true);
                break;
            }
        },750);
    }
    private void loadNote(Bubble row){loadNote(row,false);}
    private void loadNote(Bubble row,boolean warm){
        Follow.Part part=row.shown;
        if(!warm&&!transcript.visible(part)||part.notes.isEmpty()||row.readingNote)return;
        if(part.notes.get(0)<0){
            // A single multiplexed feed owns approvals. On explicit disclosure,
            // subscribe to a fresh snapshot of just this running attempt.
            if(channel!=null&&!part.key.equals(liveNote)&&pending==null){
                liveNote=part.key;disconnectStream();watch();
            }
            return;
        }
        final int stamp=generation;
        final String route=page.route,id=page.id;
        final boolean localMode=blue;
        final Host.State copy=localMode?null:state.reader();
        row.readingNote=true;
        final int marker=warmEpoch;
        (warm?PREFETCH:localMode?BLUE_IO:BACKFILL).execute(()->{
            StringBuilder out=new StringBuilder();
            boolean ok=true;
            try{
                HistorySource reader=localMode?new HistorySource.Local(local):new HistorySource.Remote(new Host(copy,ignored->{}));
                for(long n:part.notes){
                    if(stamp!=generation||warm&&(marker!=warmEpoch||!Pages.Budget.of(copy).spare())){ok=false;break;}
                    if(out.length()>0)out.append('\n');
                    out.append(reader.summary(id,n));
                }
            }catch(Exception e){ok=false;}
            final String result=ok?out.toString():"";
            main.post(()->{
                row.readingNote=false;
                if(!active||generation!=stamp||page==null||!route.equals(page.route)||cards.get(part.key)!=row||
                   row.shown==null||!row.shown.notes.equals(part.notes))return;
                boolean open=transcript.visible(row.shown);
                if(!open&&(!warm||marker!=warmEpoch||result.length()>12000))return;
                row.note=result;row.noteFailed=!warm&&result.isEmpty();if(open)row.presentation();
            });
        });
    }
    private View empty;
    private class Bubble {
        final LinearLayout card=stack(true),actions=stack(false);
        final TextView body=text("",14,INK,false),thought=text("",12,DIM,false);
        final HorizontalScrollView tools=new HorizontalScrollView(Phone.this);
        final Button disclosure;
        final Segments reading=new Segments(),reasoning=new Segments();
        final LinearLayout bodyPage=stack(false),thoughtPage=stack(false);
        void segment(TextView label,LinearLayout pager,Segments slice,String original){
            final boolean follow=streaming;
            int total=slice.count(original),at=slice.index(original,follow);
            String visible=slice.show(original,follow);
            if(!visible.contentEquals(label.getText()))label.setText(visible);
            pager.setVisibility(total==1?View.GONE:View.VISIBLE);
            if(total==1)return;
            if(pager.getChildCount()==0){
                for(int direction:new int[]{-1,1}){
                    if(direction==1)add(pager,text("",12,DIM,false),AUTO,AUTO,0,0);
                    Button nav=button(direction==-1?"上一段":"下一段",false,()->{
                        String now=label==body?shown.body:noteBody();
                        slice.go(now,slice.index(now,streaming)+direction,streaming);
                        segment(label,pager,slice,now);
                        history.post(()->{if(history!=null&&label.isAttachedToWindow())history.scrollTo(0,card.getTop()+label.getTop()-dp(10));});
                    });
                    add(pager,nav,0,dp(48),1,0);
                }
            }
            pager.getChildAt(0).setEnabled(at>0);
            TextView labelPage=(TextView)pager.getChildAt(1);
            String current="  "+(at+1)+" / "+total+"  ";
            if(!current.contentEquals(labelPage.getText()))labelPage.setText(current);
            pager.getChildAt(2).setEnabled(at+1<total);
        }
        int piece=-1;
        String pieceText="";
        boolean fetching;
        void renderPiece(){
            int count=(shown.units+Segments.SIZE-1)/Segments.SIZE;
            if(piece<0){piece=count-1;pieceText=shown.body;}
            body.setText(pieceText);bodyPage.setVisibility(View.VISIBLE);
            if(bodyPage.getChildCount()==0){
                add(bodyPage,button("上一段",false,()->fetchPiece(-1)),0,dp(48),1,0);
                add(bodyPage,text("",12,DIM,false),AUTO,AUTO,0,0);
                add(bodyPage,button("下一段",false,()->fetchPiece(1)),0,dp(48),1,0);
            }
            bodyPage.getChildAt(0).setEnabled(!fetching&&piece>0);
            bodyPage.getChildAt(2).setEnabled(!fetching&&piece+1<count);
            ((TextView)bodyPage.getChildAt(1)).setText(fetching?" … ":"  "+(piece+1)+" / "+count+"  ");
        }
        void fetchPiece(int direction){
            if(fetching||blue||page==null||!active)return;
            int target=piece+direction;
            if(target<0||(long)target*Segments.SIZE>=shown.units)return;
            fetching=true;renderPiece();
            final Host.State read=state.reader();
            final Follow.Part src=shown;
            final int stamp=generation;
            BACKFILL.execute(()->{
                String answer="";
                try{if(stamp==generation)answer=new Host(read,x->{}).segment(read.sid,src.seq,target,src.units);}
                catch(Exception ignored){}
                final String value=answer;
                main.post(()->{
                    fetching=false;
                    if(!active||generation!=stamp||cards.get(src.key)!=this||shown.seq!=src.seq)return;
                    if(value.isEmpty())notice("读取失败，请重试",true);
                    else{piece=target;pieceText=value;}
                    renderPiece();
                    if(!value.isEmpty())history.post(()->{if(history!=null&&card.getParent()==chat)history.scrollTo(0,card.getTop()+body.getTop()-dp(10));});
                });
            });
        }
        String note="";
        boolean readingNote,noteFailed;
        String noteBody(){return shown.notes.isEmpty()?shown.thought:note;}
        Follow.Part shown;
        boolean streaming;
        Bubble(Follow.Part part){
            card.setGravity(Gravity.START);
            card.setPadding(0,0,0,0);
            body.setIncludeFontPadding(false);thought.setIncludeFontPadding(false);
            bodyPage.setVisibility(View.GONE);thoughtPage.setVisibility(View.GONE);tools.setVisibility(View.GONE);
            if(part.receipt){
                disclosure=null;
                body.setTextColor(DIM);body.setTextSize(13);
                add(card,body,FULL,AUTO,0,0);add(chat,card,FULL,AUTO,0,6);
                return;
            }
            if(part.user){
                card.setGravity(Gravity.END);
                GradientDrawable bubble=new GradientDrawable();bubble.setColor(0xffe8e5df);bubble.setCornerRadius(dp(16));
                body.setBackground(bubble);body.setPadding(dp(12),dp(8),dp(12),dp(8));
                body.setMaxWidth(Math.max(dp(180),Math.round(root.getWidth()*.78f)));
            }
            disclosure=button("思考过程",false,()->{
                if(shown!=null){
                    boolean open=transcript.toggle(shown);
                    noteFailed=false;
                    if(!open){
                        note="";thought.setText("");
                        if(shown.key.equals(liveNote)){
                            liveNote="";
                            if(channel!=null&&pending==null){disconnectStream();watch();}
                        }
                    }
                    presentation();
                }
            });
            disclosure.setTextSize(12);disclosure.setTextColor(DIM);disclosure.setMinHeight(0);disclosure.setMinimumHeight(0);
            disclosure.setPadding(0,0,dp(14),0);disclosure.setIncludeFontPadding(false);disclosure.setSingleLine(true);
            add(card,disclosure,AUTO,dp(32),0,0);
            thought.setTextIsSelectable(true);thought.setLineSpacing(dp(1),1);
            add(card,thoughtPage,FULL,AUTO,0,4);add(card,thought,FULL,AUTO,0,1);
            body.setTextIsSelectable(true);body.setLineSpacing(dp(2),1);
            add(card,bodyPage,FULL,AUTO,0,4);add(card,body,part.user?AUTO:FULL,AUTO,0,1);
            tools.setHorizontalScrollBarEnabled(false);tools.addView(actions);
            add(card,tools,FULL,AUTO,0,0);
            add(chat,card,FULL,AUTO,0,part.user?14:8);
        }
        void presentation(){
            boolean open=transcript.visible(shown);
            disclosure.setVisibility(shown.hasNote()?View.VISIBLE:View.GONE);
            disclosure.setText(open?"思考过程  ▴":"思考过程  ▾");
            disclosure.setContentDescription(open?"收起思考过程":"展开思考过程");
            thought.setVisibility(open?View.VISIBLE:View.GONE);
            if(open){
                if(noteBody().isEmpty()&&!noteFailed)loadNote(this);
                String actual=noteBody();
                segment(thought,thoughtPage,reasoning,actual.isEmpty()?(noteFailed?"读取失败，请重试":"加载中…"):actual);
            }else thoughtPage.setVisibility(View.GONE);
        }
        void bind(Follow.Part part,boolean live){
            if(part.receipt){
                if(shown==null||!shown.body.equals(part.body))body.setText(part.body);
                shown=part;return;
            }
            if(shown!=null&&shown.body.equals(part.body)&&shown.thought.equals(part.thought)&&shown.notes.equals(part.notes)&&streaming==live&&shown.key.equals(part.key))return;
            boolean delta=live&&streaming&&shown!=null;
            boolean sameBody=delta&&shown.body.equals(part.body);
            if(shown!=null&&!shown.notes.equals(part.notes)){note="";noteFailed=false;}
            boolean changedSummary=!delta||shown.hasNote()!=part.hasNote()||!shown.notes.equals(part.notes)||
                    (transcript.visible(part)&&!shown.thought.equals(part.thought));
            shown=part;streaming=live;
            if(changedSummary)presentation();
            if(sameBody)return;
            body.setVisibility(part.body.isEmpty()?View.GONE:View.VISIBLE);
            if(!delta){actions.removeAllViews();tools.setVisibility(View.GONE);}
            if(live||part.user||part.body.length()>Segments.SIZE||part.units>0){
                if(part.units>0)renderPiece();else segment(body,bodyPage,reading,part.body);
                if(!live&&!part.user&&(part.body.length()>Segments.SIZE||part.units>0))add(actions,button("复制当前段",false,()->{
                    android.content.ClipboardManager clip=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                    clip.setPrimaryClip(android.content.ClipData.newPlainText("回答片段",body.getText().toString()));
                    notice("已复制当前段",false);
                }),AUTO,dp(42),0,8);
            }else {
                List<String> blocks=markdown.show(body,part.body);
                int n=0;
                for(String literal:blocks){
                    if(++n>24)break;
                    Button copy=button(blocks.size()>1?"复制代码 "+n:"复制代码",false,()->{
                        android.content.ClipboardManager clip=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                        android.content.ClipData value=android.content.ClipData.newPlainText("代码",literal);
                        if(Build.VERSION.SDK_INT>=33){
                            PersistableBundle extras=new PersistableBundle();
                            extras.putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE,true);
                            value.getDescription().setExtras(extras);
                        }
                        clip.setPrimaryClip(value);
                        notice("代码已复制",false);
                    });
                    copy.setTextSize(13);
                    add(actions,copy,AUTO,dp(38),0,0);
                }
            }
            if(actions.getChildCount()>0)tools.setVisibility(View.VISIBLE);
        }
    }
    private void disconnectStream(){
        channelGeneration++;
        if(channel!=null)channel.close();
        channel=null;pending=null;notices.review(null);
        if(approvalButton!=null)approvalButton.setVisibility(View.GONE);
    }
    private boolean checkingRun;
    private void requestRunningCheck(){
        if(checkingRun)return;
        checkingRun=true;
        final int stamp=channelGeneration;
        main.postDelayed(()->{
            checkingRun=false;
            if(active&&channelGeneration==stamp&&page!=null&&!job&&!page.running)refresh();
        },140);
    }
    private void watch(){
        if(channel!=null||!active||page==null||page.id.isEmpty()||!"room".equals(view)||SystemClock.elapsedRealtime()<retryAt)return;
        final int generation=++channelGeneration;
        try{
            Continuity.foreground();
            Host replica=new Host(state.reader(),s->{});
            final String owner=page.route;
            channel=new Follow(replica,page,new Follow.Listener(){
                Follow.Part mostRecent;
                String phase;
                boolean queued;
                private boolean valid(){return active&&generation==channelGeneration&&page!=null&&"room".equals(view);}
                public synchronized void update(Follow.Part p,String msg){
                    mostRecent=p;phase=msg;
                    if(queued)return;
                    queued=true;
                    main.postDelayed(()->{
                        synchronized(this){
                            queued=false;
                            if(!valid())return;
                            if("正在核对结果".equals(phase)){mostRecent=null;partial=null;drawHistory();}
                            else if(mostRecent!=null){updateTail(mostRecent);mostRecent=null;}
                            notice(phase,false);
                            if(channel.running()&&!page.running){send.setEnabled(false);if(!job)requestRunningCheck();}
                        }
                    },48);
                }
                public void other(String route,long seq,boolean done){
                    if(done)main.post(()->notices.complete(route,seq,viewing(route)));
                }
                public void completed(long seq){
                    main.post(()->notices.complete(owner,seq,viewing(owner)));
                }
                public void pending(Follow.Approval p){
                    main.post(()->{if(valid()){
                        pending=p;notices.review(p);
                        approvalButton.setVisibility(p==null?View.GONE:View.VISIBLE);
                        if(p!=null)notice("等待你审核工具请求",true);
                    }});
                }
                public void sync(){main.post(()->{
                    if(!valid())return;
                    syncPending=true;
                    if(!job)after(155);
                });}
                public void lost(){main.post(()->{if(valid()){
                    disconnectStream();identified=false;disconnected=true;retryAt=SystemClock.elapsedRealtime()+1800;
                    notice("流连接中断，正在恢复原会话…",true);
                    if(!job)recoverLink(2100);indicate();
                }});}
            },true,liveNote.isEmpty()?"":liveNote.substring(1));
            channel.start();
        }catch(Exception e){disconnectStream();retryAt=SystemClock.elapsedRealtime()+3000;}
    }
    private void review(){
        Follow.Approval a=pending;
        Follow c=channel;
        if(a==null||c==null||!c.current(a)||job)return;
        approvalDialog(c,a);
    }
    private void approvalDialog(Follow c,Follow.Approval a){
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("审核工具请求")
            .setMessage(a.tool+"\n"+a.call+"\n\n"+(a.reason.isEmpty()?"请在电脑核对工具调用详情。":a.reason))
            .setNegativeButton("拒绝",(d,i)->decide(c,a,false))
            .setNeutralButton("稍后",null)
            .setPositiveButton("仅允许这一次",(d,i)->decide(c,a,true)).create();
        alert(dialog);
        if(a.call.isEmpty()||a.tool.isEmpty()||a.reason.isEmpty())dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
    }
    private void decide(Follow c,Follow.Approval a,boolean allow){
        if(job||channel!=c||!c.current(a))return;
        pending=null;notices.review(null);approvalButton.setVisibility(View.GONE);
        run(h->{h.decide(c,a,allow);return null;},v->{notice("已提交决定，正在核对状态…",false);refresh();});
    }
    private void stopTurn(){
        Host.Snapshot seen=page;
        if(job||seen==null||!seen.running)return;
        send.setEnabled(false);notice("正在请求停止…",false);
        run(h->{h.stop(seen);return null;},v->{notice("停止请求已送达",false);refresh();});
    }
    private void updateTail(Follow.Part next){
        warmEpoch++;Follow.Part before=partial;partial=next;
        if(page!=null&&!pages.atTail(page,blue)){pendingText="";return;}
        boolean same=before!=null&&before.key.equals(next.key)&&pendingText.isEmpty();
        pendingText="";
        Bubble tail=same?cards.get(next.key):null;
        if(tail==null||!tail.streaming||chat==null||chat.getChildCount()==0||
                chat.getChildAt(chat.getChildCount()-1)!=tail.card){drawHistory();return;}
        boolean bottom=!history.canScrollVertically(1);
        tail.bind(next,true);
        if(bottom)pinTail();
    }
    private final Runnable toBottom=()->{
        if(history!=null&&!holding&&page!=null&&pages.atTail(page,blue)){
            history.scrollTo(0,chat.getHeight());updateRail();
        }
    };
    private void pinTail(){
        history.removeCallbacks(toBottom);history.post(toBottom);
    }
    private void drawHistory(){
        if(chat==null||page==null)return;
        boolean live=pages.atTail(page,blue);
        boolean bottom=!holding&&live&&(cards.isEmpty()||!history.canScrollVertically(1));
        List<Follow.Part> all=Transcript.group(pages.displayed(page,blue));
        if(live&&!pendingText.isEmpty())all.add(new Follow.Part("sending",true,pendingText,""));
        if(live&&partial!=null)all.add(partial);
        if(all.isEmpty()){
            if(empty==null){
                history.setFillViewport(true);chat.setGravity(Gravity.CENTER);
                empty=art(R.drawable.welcome);add(chat,empty,FULL,dp(92),0,0);
            }
        }else if(empty!=null){chat.removeView(empty);empty=null;chat.setGravity(Gravity.START|Gravity.TOP);history.setFillViewport(false);}
        Set<String> keys=new HashSet<>();
        for(Follow.Part part:all)keys.add(part.key);
        Iterator<Map.Entry<String,Bubble>> it=cards.entrySet().iterator();
        while(it.hasNext()){
            Map.Entry<String,Bubble> item=it.next();
            if(!keys.contains(item.getKey())){chat.removeView(item.getValue().card);it.remove();}
        }
        int index=0;
        for(Follow.Part part:all){
            Bubble row=cards.get(part.key);
            if(row==null){row=new Bubble(part);cards.put(part.key,row);}
            if(chat.getChildAt(index)!=row.card){chat.removeView(row.card);chat.addView(row.card,index);}
            row.bind(part,part==partial);index++;
        }
        if(bottom){pinTail();warmLast();}
    }

    private String draftRoute(){return page==null?"":page.route;}
    private void attachments(){
        if(page==null||page.before>=0||picker.busy()||posting||blue&&busyLocal())return;
        String route=draftRoute();
        Sheet sheet=new Sheet();
        int[] icon={R.drawable.rez_gallery,R.drawable.rez_file,R.drawable.rez_camera};
        for(int i=0;i<Picker.OPTIONS.length;i++){
            final int action=i;
            Button option=button(Picker.OPTIONS[i],false,()->{
                panels.close(sheet.d);
                if(active&&route.equals(draftRoute()))picker.launch(route,action);
            });
            stone.row(option,false);
            Drawable graphic=getDrawable(icon[i]).mutate();
            graphic.setBounds(0,0,dp(21),dp(21));graphic.setTint(INK);
            option.setCompoundDrawablesRelative(graphic,null,null,null);
            option.setCompoundDrawablePadding(dp(14));
            add(sheet.body,option,FULL,dp(48),0,0);
        }
        sheet.show(null,null);
    }
    private void showFiles(){
        if(page==null||fileStrip==null)return;
        String key=drawnRoute=draftRoute();
        fileRow.removeAllViews();
        for(Picker.Item item:picker.items(key)){
            LinearLayout tile=stack(false);tile.setBackground(surface(CHALK,12));tile.setPadding(dp(7),0,0,0);
            if(item.thumbnail!=null){
                ImageView image=new ImageView(this);image.setImageBitmap(item.thumbnail);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setContentDescription(item.file.name);add(tile,image,dp(38),dp(38),0,0);
            }else{
                TextView label=text(item.file.name,12,INK,false);label.setSingleLine();
                label.setMaxWidth(dp(136));label.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                add(tile,label,AUTO,AUTO,0,0);
            }
            TextView remove=text("×",20,DIM,false);remove.setGravity(Gravity.CENTER);
            remove.setContentDescription("移除 "+item.file.name);remove.setFocusable(true);
            remove.setOnClickListener(v->{
                if(!posting&&exchange==null&&key.equals(draftRoute()))picker.remove(key,item);
            });
            add(tile,remove,dp(48),dp(48),0,0);add(fileRow,tile,AUTO,dp(48),0,0);
            add(fileRow,new View(this),dp(6),1,0,0);
        }
        fileStrip.setVisibility(fileRow.getChildCount()==0?View.GONE:View.VISIBLE);
    }
    private void setModelChip(){
        if(modelChip==null||page==null)return;
        String label=blue?(blueProvider.modelName.isEmpty()?Blue.display(blueModel):blueProvider.modelName):Blue.display(page.model);
        if(label.isEmpty())label="选择模型";
        modelChip.setText(label+"  ⌄");modelChip.setContentDescription("切换模型 · "+label);
    }
    private void compose(LinearLayout box){
        box.setBackground(surface(PAPER,22));box.setPadding(dp(5),dp(2),dp(5),dp(2));
        fileStrip=new HorizontalScrollView(this);fileStrip.setHorizontalScrollBarEnabled(false);
        fileRow=stack(false);fileRow.setPadding(dp(6),0,dp(4),0);fileStrip.addView(fileRow);
        fileStrip.setVisibility(View.GONE);add(box,fileStrip,FULL,AUTO,0,0);
        draft.setBackground(null);draft.setSingleLine(false);draft.setMinLines(1);draft.setMaxLines(5);
        draft.setTextSize(14);draft.setPadding(dp(10),dp(7),dp(10),dp(3));draft.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        draft.setIncludeFontPadding(false);draft.setMinHeight(dp(40));
        add(box,draft,FULL,AUTO,0,0);
        LinearLayout tools=stack(false);
        TextView plus=text("＋",23,INK,false);plus.setGravity(Gravity.CENTER);plus.setContentDescription("添加附件");
        plus.setFocusable(true);plus.setOnClickListener(v->attachments());
        plus.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22554433),null,surface(PAPER,24)));
        add(tools,plus,dp(48),dp(48),0,0);
        LinearLayout chooser=stack(false);chooser.setPadding(0,dp(8),0,dp(8));
        chooser.setFocusable(true);chooser.setOnClickListener(v->{
            if(page==null||posting||changing||blue&&busyLocal())return;
            if(blue)blueSettings(true);else remoteSettings(false,true);
        });
        modelChip=text("",13,INK,false);modelChip.setGravity(Gravity.CENTER);
        modelChip.setBackground(surface(CHALK,16));modelChip.setPadding(dp(12),0,dp(12),0);
        modelChip.setSingleLine();modelChip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        modelChip.setMaxWidth(dp(Math.max(116,Math.min(270,getResources().getConfiguration().screenWidthDp-148))));
        modelChip.setOnClickListener(v->chooser.performClick());
        add(chooser,modelChip,AUTO,dp(32),0,0);add(tools,chooser,AUTO,dp(48),0,0);
        add(tools,new View(this),0,1,1,0);stone.send(send);add(tools,send,dp(48),dp(48),0,0);
        add(box,tools,FULL,dp(48),0,0);
    }
    private void room(Host.Snapshot next){
        boolean build=!(blue?"blue":"room").equals(view)||page==null||!next.route.equals(page.route);
        if(build){
            frame(blue?"blue":"room");


            if(markdown==null)markdown=new Markdown(this);
            history=new ScrollView(this){
                @Override public boolean dispatchTouchEvent(MotionEvent e){
                    if(e.getActionMasked()==MotionEvent.ACTION_DOWN){touched=true;removeCallbacks(toBottom);}
                    if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&getScrollY()==0&&page!=null&&pages.more(page))turnPage(true);
                    return super.dispatchTouchEvent(e);
                }
            };
            chat=stack(true);chat.setGravity(Gravity.START);history.addView(chat);
            installViewport();
            approvalButton=button("查看待审批",true,this::review);
            approvalButton.setVisibility(View.GONE);
            compact(root,approvalButton,6);
            LinearLayout compose=stack(true);
            if(blue){
                blueSetup=button("设置手机 API Key",true,this::blueSettings);
                compact(root,(Button)blueSetup,8);blueComposer=compose;
                draft=input("输入消息",true);
                if(next.id.equals(localDraftId))draft.setText(localDraft);
                send=button("发送",false,()->{if(exchange!=null)stopBlue();else askBlue();});
            }else{
            draft=input(next.id.isEmpty()?"输入消息":"继续当前会话",true);
            if(draftId.equals(next.route))draft.setText(savedText);
            else savedText="";
            draftId=next.route;
            send=button("发送",false,()->{if(!state.change.isEmpty())reviewUnknown();else if(page!=null&&page.running)stopTurn();else submit();});
            }
            compose(compose);
            add(root,compose,FULL,AUTO,0,5);
        }
        if(!blue&&!build&&page!=null&&next.completed>page.cursor&&next.completed>=0)
            notices.complete(next.route,next.completed,viewing(next.route));
        if(partial!=null&&!next.parts.isEmpty()){
            Follow.Part tail=next.parts.get(next.parts.size()-1);
            if(!tail.user&&!tail.receipt&&(!next.locked||(!partial.body.isEmpty()&&tail.body.equals(partial.body)))){
                transcript.settle(partial,tail);liveNote="";partial=null;
            }
        }
        if(!next.locked)partial=null;
        if(!pendingText.isEmpty()&&(page==null||next.cursor>page.cursor||next.parts.size()>page.parts.size()))pendingText="";
        if(page!=next||build){
            boolean pinned=page==null||!history.canScrollVertically(1)&&pages.atTail(page,blue);
            if(!build)pages.advance(page,next,blue,pinned);
            page=next;drawHistory();updateRail();
        }
        if(!drawnRoute.equals(next.route))showFiles();
        setModelChip();
        if(next.matched&&submittedRoute.equals(next.route)){
            picker.clear(next.route);
            if(draft!=null&&draft.getText().toString().equals(submittedText))draft.setText("");
            submittedText=submittedRoute="";
        }
        if(!blue&&!next.id.isEmpty()&&next.before<0)watch();
        indicate();
        if(blue){
            eye.phase(1,0xff158cff);
            updateBlueSettings(blueModel,blueConfigured);
            if(next.before>=0){blueSetup.setVisibility(View.GONE);blueComposer.setVisibility(View.GONE);notice("只读",false);}
            else{
                notice(next.status,false);
                if(!next.retry.isEmpty()&&draft.length()==0)draft.setText(next.retry);
            }
            return;
        }
        if(next.id.isEmpty()){draft.setEnabled(true);send.setEnabled(true);stone.symbol(send,"发送");notice("",false);return;}
        if(next.before>=0){
            notice("正在查阅历史 · 返回最新页后可继续",false);send.setEnabled(false);draft.setEnabled(false);return;
        }
        notice(pending!=null?"等待你审核工具请求":next.status,state.uncertain()&&!next.locked);
        draft.setEnabled(true);
        if(!syncNote.isEmpty()){notice(syncNote,true);syncNote="";}
        if(!state.change.isEmpty()){
            stone.symbol(send,"核对");send.setEnabled(true);draft.setEnabled(false);
            notice("修改回执未知，请核实电脑后解除只读。",true);return;
        }
        boolean allowed=state.creating.isEmpty()&&!next.locked&&!state.uncertain();
        allowed=allowed||next.running;
        send.setEnabled(allowed);send.setAlpha(allowed?1f:.65f);

        stone.symbol(send,next.running?"停止":"发送");
        after(Follow.pollDelay(channel,next,false));
    }
    private final Runnable showSpinner=()->{
        if(spinner!=null&&active&&(paging||posting||!blue&&(job||disconnected&&!stoppedRetries)))
            spinner.setVisibility(View.VISIBLE);
    };
    private void indicate(){
        main.removeCallbacks(showSpinner);
        if(spinner==null)return;
        if(active&&(paging||posting||!blue&&(job||disconnected&&!stoppedRetries)))main.postDelayed(showSpinner,240);
        else spinner.setVisibility(View.GONE);
    }
    private void installViewport(){
        FrameLayout pane=new FrameLayout(this);
        pane.addView(history,FULL,FULL);
        if(blue){
            history.setVerticalScrollBarEnabled(false);chat.setPadding(0,0,dp(12),0);
            rail=new TurnRail(this,this::jump);
            FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(dp(29),FULL,Gravity.END);
            p.setMarginEnd(-dp(6));pane.addView(rail,p);
        }
        spinner=new ProgressBar(this,null,android.R.attr.progressBarStyleSmall);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(MOSS));
        spinner.setVisibility(View.GONE);spinner.setContentDescription("加载中");
        FrameLayout.LayoutParams spot=new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        spot.bottomMargin=dp(4);pane.addView(spinner,spot);add(root,pane,FULL,0,1,0);
        history.setOnScrollChangeListener((v,x,y,prevX,prevY)->{
            updateRail();
            if(!active||holding||page==null||y==prevY||!touched)return;
            int threshold=Math.max(dp(180),v.getHeight()/2);
            if(y<prevY&&y<threshold)turnPage(true);
            if(y>prevY&&chat.getHeight()-v.getHeight()-y<threshold)turnPage(false);
        });
    }
    private void updateRail(){
        if(rail==null||page==null||history==null||chat==null)return;
        long n=page.cursor;
        int focus=(int)Math.max(0,pages.first(page));
        int line=history.getScrollY()+dp(28);
        for(Map.Entry<String,Bubble> row:cards.entrySet()){
            String k=row.getKey();
            if(k.length()<2||k.charAt(0)!='q')continue;
            try{
                int index=Integer.parseInt(k.substring(1));
                n=Math.max(n,index+1L);
                if(row.getValue().card.getTop()<=line)focus=Math.max(focus,index);
            }catch(NumberFormatException ignored){}
        }
        if(pages.atTail(page,true)&&!history.canScrollVertically(1))focus=(int)n-1;
        rail.position((int)n,focus);
    }
    private void jump(int target){
        if(!active||!blue||page==null||target<0||target>page.cursor)return;
        touched=true;history.removeCallbacks(toBottom);
        Bubble row=cards.get("q"+target);
        if(row!=null){history.scrollTo(0,row.card.getTop());return;}
        if(target>=page.first){
            pages.clear();redrawAt("q"+target);return;
        }
        loadWindow(true,target+1L,target);
    }
    private void turnPage(boolean earlier){
        if(!active||paging||holding||page==null||!blue&&state==null)return;
        if(earlier?!pages.more(page):pages.atTail(page,blue))return;
        loadWindow(earlier,earlier?pages.first(page):pages.next(blue),-1);
    }
    private int localPageSize(){return blue||state==null||!state.summaryV1?limit:Pages.Budget.of(state).count();}
    private void loadWindow(boolean earlier,long cursor,int target){
        if(paging&&target<0)return;
        warmEpoch++;final int op=++pageEpoch,stamp=generation,size=localPageSize();
        final boolean localMode=blue;
        final Host.Snapshot live=page;
        final Host.State copy=localMode?null:state.reader();
        paging=true;indicate();
        (localMode?BLUE_IO:BACKFILL).execute(()->{
            try{
                HistorySource source=localMode?new HistorySource.Local(local):new HistorySource.Remote(new Host(copy,ignored->{}));
                Host.Snapshot incoming=earlier||!localMode?source.earlier(live,size,cursor):((HistorySource.Local)source).forward(live,(int)cursor);
                main.post(()->{
                    if(op!=pageEpoch)return;
                    paging=false;indicate();
                    if(!active||stamp!=generation||page==null||!live.route.equals(page.route))return;
                    if(target<0&&(earlier?cursor!=pages.first(page):pages.atTail(page,blue)||cursor!=pages.next(blue)))return;
                    recoverPages=0;
                    if(target>=0)pages.clear();
                    if(incoming.first<0||earlier&&incoming.first>=cursor)return;
                    if(earlier)pages.prepend(incoming,localMode);else pages.append(incoming,localMode);
                    redrawAt(target<0?null:"q"+target);
                });
            }catch(IOException|RuntimeException failure){
                main.post(()->{
                    if(op!=pageEpoch)return;
                    paging=false;indicate();
                    if(!active||stamp!=generation||page==null||!live.route.equals(page.route))return;
                    if(!localMode&&failure instanceof IOException&&!(failure instanceof Host.Failure)&&
                       !(failure instanceof SSLException)&&recoverPages<Host.RECONNECT_LIMIT){
                        int wait=700<<recoverPages++;
                        main.postDelayed(()->{
                            if(op==pageEpoch&&active&&stamp==generation&&page!=null&&!stoppedRetries)
                                turnPage(earlier);
                        },wait);
                    }else{
                        recoverPages=0;notice("未能加载这段记录，可继续滑动重试。",true);
                    }
                });
            }
        });
    }
    private void redrawAt(String key){
        // Preserve a real visible view's baseline even if the other end was evicted.
        final ScrollView scroller=history;
        View marker=null;
        for(int i=0;i<chat.getChildCount();i++){
            View v=chat.getChildAt(i);
            if(v.getBottom()>history.getScrollY()){marker=v;break;}
        }
        final View anchor=marker;
        final int offset=marker==null?0:marker.getTop()-scroller.getScrollY();
        holding=true;history.removeCallbacks(toBottom);
        drawHistory();
        scroller.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
            @Override public boolean onPreDraw(){
                if(scroller.getViewTreeObserver().isAlive())scroller.getViewTreeObserver().removeOnPreDrawListener(this);
                if(scroller!=history)return true;
                Bubble target=key==null?null:cards.get(key);
                if(target!=null)scroller.scrollTo(0,target.card.getTop());
                else if(anchor!=null&&anchor.getParent()==chat)scroller.scrollTo(0,anchor.getTop()-offset);
                holding=false;updateRail();
                return true;
            }
        });
        scroller.requestLayout();
    }
    // Entering remote mode never mutates the computer. Bind a new draft to
    // a real session only on Send; wait for native model readback before upload.
    private void startDraft(){
        if(state==null||!state.paired()){addDevice();return;}
        if(!identified){reconnectManually();return;}
        if(state.uncertain()||!state.creating.isEmpty()||!state.change.isEmpty()){
            notice("请先在历史中核对上次操作。",true);return;
        }
        if(draft.getText().toString().trim().isEmpty()&&picker.files(page.route).isEmpty())return;
        if(draft.length()>32000){notice("消息请控制在 32000 字以内。",true);return;}
        final Host.Snapshot pending=page;
        final String owner=state.route("");
        final int size=Pages.Budget.of(state).count();
        posting=true;send.setEnabled(false);draft.setEnabled(false);indicate();
        final Host.Snapshot[] created={null};
        run(h->{
            if(!owner.equals(h.state.route(""))||!h.newConversation(true))throw new Host.Failure("新建结果待核对。");
            Host.Snapshot room=created[0]=h.read(h.state.sid,size);
            if(!pending.model.isEmpty()&&(!pending.model.equals(room.model)||!pending.provider.equals(room.provider))){
                RemoteModels.read(h).select(h,pending.provider,pending.model);
                room=created[0]=h.read(h.state.sid,size);
                if(!pending.model.equals(room.model)||!pending.provider.equals(room.provider))
                    throw new Host.Failure("模型尚未生效，消息未发送。");
            }
            return room;
        },v->{
            bindDraft(pending,(Host.Snapshot)v);submit();
        },e->{
            posting=false;
            if(created[0]!=null)bindDraft(pending,created[0]);
            if(draft!=null)draft.setEnabled(true);
            if(send!=null)send.setEnabled(true);
            notice(e instanceof Host.Failure?e.getMessage():"会话未就绪，消息未发送。",true);
        });
    }
    private void bindDraft(Host.Snapshot pending,Host.Snapshot next){
        blankRemote=false;posting=false;picker.move(pending.route,next.route);
        draftId=next.route;room(next);
    }
    private void submit(){
        if(job||posting||picker.busy()){notice("正在处理，请稍候。",false);return;}
        if(blankRemote&&page!=null&&page.id.isEmpty()){startDraft();return;}
        if(page==null||page.locked||!active||blue||changing||state.uncertain())return;
        final Host.Snapshot seen=page;
        final String input=draft.getText().toString();
        final List<Parts.FilePart> files=picker.files(seen.route);
        if(input.trim().isEmpty()&&files.isEmpty())return;
        if(input.length()>32000){notice("消息请控制在 32000 字以内。",true);return;}
        final int stamp=generation,op=++transfer;
        warmEpoch++;submittedText=input;submittedRoute=seen.route;posting=true;indicate();unsent=input;pendingText=Parts.caption(input,files);drawHistory();
        send.setEnabled(false);draft.setEnabled(false);
        notice(files.isEmpty()?"正在发送…":"正在上传附件 · 取消",false);
        if(!files.isEmpty()){
            status.setMinimumHeight(dp(44));status.setOnClickListener(v->{
                if(posting&&op==transfer){transfer++;notice("正在核对进度…",false);}
            });
        }
        run(h->{h.submit(seen,input,true,files,()->stamp==generation&&op==transfer);return null;},v->{
            posting=false;picker.clear(seen.route);submittedText=submittedRoute=unsent=savedText="";draft.setText("");draft.setEnabled(true);
            notice("",false);refresh();
        },e->{
            posting=false;
            if(state!=null&&state.paired()&&!state.uncertain()){
                unsent=pendingText="";drawHistory();draft.setEnabled(true);send.setEnabled(true);
                if(e instanceof Host.Failure||op!=transfer){
                    notice(op!=transfer?"已取消上传":e.getMessage(),op==transfer);after(10000);return;
                }
            }
            fault(e);
        });
    }
    // All mode transitions invalidate callbacks, including delayed polls and dialogs.
    private void resetSurface(){
        resetRetry();
        generation++;Nearby.cancelOpening();panels.clear();job=false;main.removeCallbacks(tick);disconnectStream();identified=false;
        changing=false;syncNote="";pendingText=unsent="";

    }
    private void leave(){
        if(!active||(!blue&&!changing))return;
        // Do not cancel a paid call just because the user switched the view.
        exchange=null;stopping=false;
        // The blank composer does not take the previous room's subscription.
        // Its completion observer remains with the service until a real room opens.
        resetSurface();blue=false;blueRoom=blueRoomName=blueModel="";blueConfigured=false;
        blankRemote=true;blankRoute="draft#"+UUID.randomUUID();
        if(state==null)state=new Host.State();
        Host.Snapshot blank=new Host.Snapshot();blank.id="";blank.route=blankRoute;blank.title="";
        room(blank);restore();
    }
    private void toggleBackend(){
        if(!active||blue)return;
        handoff();resetSurface();blue=true;blankRemote=false;
        localDraft=localDraftId="";blueConfigured=false;
        Host.Snapshot blank=new Host.Snapshot();blank.id="";blank.route="local#draft";blank.title="";
        room(blank);openBlue(HistorySource.Local::create);
    }
    private void reviewUnknown(){
        if(job||state==null||state.change.isEmpty())return;
        String request=state.change;
        AlertDialog d=new AlertDialog.Builder(this).setTitle("上次修改结果未知")
            .setMessage("先核实电脑当前的标题和模型。解除只读不会重发、取消或确认原操作。")
            .setNegativeButton("再查一次",(x,n)->restore())
            .setPositiveButton("已核实，解除只读",(x,n)->run(h->{
                if(request.equals(h.state.change)){h.state.change="";h.state.lastGrant=h.state.lastRoom="";h.save();}return null;
            },v->refresh())).create();
        alert(d);
    }
    private interface LocalChange {void apply(HistorySource.Local source)throws Exception;}
    private void openBlue(LocalChange edit){
        if(!active||!blue)return;
        final int stamp=++generation;
        changing=true;
        if(!"blue".equals(view)&&!"list".equals(view)){frame("loading");eye.phase(.24f,0);}
        notice("",false);
        final long through=-1;
        BLUE_IO.execute(()->{
            try{
                HistorySource.Local source=new HistorySource.Local(local);
                Blue.Config cfg=source.cfg;
                if(edit!=null)edit.apply(source);
                else if(cfg.rooms.isEmpty())local.save(cfg);
                Host.Snapshot next=source.page(cfg.current,limit,through,null);

                Blue.Provider profile=cfg.provider;boolean configured=!cfg.key.isEmpty();String model=cfg.model;
                main.post(()->{
                    if(!active||stamp!=generation)return;
                    blueProvider=profile;blueModel=model;blueConfigured=configured;blueRoom=next.id;blueRoomName=next.title;
                    changing=false;stopping=false;exchange=inFlight.get(next.id);
                    if(exchange!=null&&next.before<0&&!next.parts.isEmpty()){
                        // The durable checkpoint is a recovery copy, not a second answer.
                        Follow.Part last=next.parts.get(next.parts.size()-1);
                        if(last.key.equals("b"+(next.cursor-1)))next.parts.remove(next.parts.size()-1);
                        next.retry=next.status="";
                    }
                    room(next);
                    if(exchange!=null){
                        Follow.Part live=latestLocal.get(next.id);
                        if(live!=null)updateTail(live);
                        draft.setText("");draft.setEnabled(false);send.setEnabled(true);stone.symbol(send,"停止");
                    }
                });
            }catch(Exception e){storageFailed(stamp);}
        });
    }
    private void storageFailed(int stamp){
        main.post(()->{
            if(!active||stamp!=generation)return;
            exchange=null;changing=false;
            notice("手机独立存储不可用，未重发。长按骷髅退出。",true);
            if(send!=null)send.setEnabled(false);
            add(root,button("重新读取",false,()->openBlue(null)),FULL,dp(48),0,8);
        });
    }
    private void bluePage(String id,String name,String model,boolean configured,int count,int end,List<Blue.Turn> turns){
        blueRoom=id;blueRoomName=name;blueModel=model;blueConfigured=configured;changing=false;stopping=false;
        room(HistorySource.Local.project(id,name,count,end,turns));
    }
    private void updateBlueSettings(String model,boolean configured){
        blueModel=model;blueConfigured=configured;setModelChip();
        if(blueComposer==null||blueSetup==null)return;
        if(draft!=null)draft.setHint("向 "+(blueProvider.modelName.isEmpty()?Blue.display(model):blueProvider.modelName)+" 提问");
        if(page!=null&&page.before>=0)return;
        if(exchange==null&&!stopping&&send!=null&&draft!=null){
            draft.setEnabled(true);send.setEnabled(configured);stone.symbol(send,"发送");
        }
        ((Button)blueSetup).setText(model.isEmpty()?"选择模型":"设置手机 API Key");
        blueComposer.setVisibility(configured?View.VISIBLE:View.GONE);
        blueSetup.setVisibility(configured?View.GONE:View.VISIBLE);
    }
    private void saveLocal(Dialog d,Executor worker,Callable<Runnable> write,java.util.function.Consumer<String> failed){
        if(!active||!panels.begin(d))return;
        final int stamp=generation;
        worker.execute(()->{
            try{
                Runnable update=write.call();
                main.post(()->{if(active&&stamp==generation)panels.accept(d,update);});
            }catch(Exception e){
                String reason=e instanceof Host.Failure?e.getMessage():"保存失败，请检查本机存储后重试。";
                main.post(()->{if(active&&stamp==generation&&panels.current(d)){
                    panels.unlock(d);failed.accept(reason);
                }});
            }
        });
    }
    private void localEdit(boolean remove){
        if(!blue||exchange!=null||changing||stopping||blueRoom.isEmpty())return;
        String target=blueRoom;int key=generation;
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(!blueRoomName.isEmpty()?blueRoomName:"新会话");
        EditText title=input("会话名称",false);title.setInputType(InputType.TYPE_CLASS_TEXT);
        if(remove)b.setMessage("仅删除此手机上的当前独立对话，无法恢复。");else b.setView(insetInput(title));
        if(!remove)title.setText(blueRoomName);
        AlertDialog dialog=b.setNegativeButton("取消",null).setPositiveButton(remove?"删除":"确定",null).create();
        alert(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!editing(key)||!target.equals(blueRoom))return;
            String value=title.getText().toString().trim();
            if(!remove&&(value.isEmpty()||value.length()>60)){title.setError("会话名称需为 1 到 60 个字符。");return;}
            saveLocal(dialog,BLUE_IO,()->{
                HistorySource.Local source=new HistorySource.Local(local);
                if(remove)source.delete(target);else source.rename(target,value);
                return ()->{
                    if(!remove)blueRoomName=value;
                    else{openBlue(null);}
                };
            },reason->{if(remove)dialog.setMessage(reason);else title.setError(reason);});
        });
    }
    private Button editorAction(String label,boolean primary,Runnable action){
        Button b=button(label,primary,action);
        b.setTextSize(14);b.setMinWidth(dp(52));b.setPadding(dp(10),0,dp(10),0);
        return b;
    }
    private boolean editing(int stamp){
        return active&&blue&&!changing&&!stopping&&exchange==null&&stamp==generation&&("blue".equals(view)||"list".equals(view));
    }
    private EditText apiField(LinearLayout body,String title,String value,boolean numeric){
        EditText e=input("",false);e.setTextSize(14);e.setSingleLine();e.setContentDescription(title);
        e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        if(numeric)e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(16)});
        e.setPadding(dp(10),dp(6),dp(10),dp(6));e.setText(value);e.setSelection(0);
        e.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_ACTION_NEXT);
        add(body,text(title,12,DIM,false),FULL,AUTO,0,8);add(body,e,FULL,AUTO,0,3);
        return e;
    }
    private LinearLayout[] apiColumns(LinearLayout body){
        if(getResources().getConfiguration().screenWidthDp<350||getResources().getConfiguration().fontScale>1.2f)
            return new LinearLayout[]{body,body};
        LinearLayout grid=stack(false),left=stack(true),right=stack(true);
        add(body,grid,FULL,AUTO,0,0);add(grid,left,0,AUTO,1,0);
        add(grid,new View(this),dp(8),1,0,0);add(grid,right,0,AUTO,1,0);
        return new LinearLayout[]{left,right};
    }
    private static String contents(EditText e){return e.getText().toString().trim();}
    private interface ModelEdit {void apply(ModelBook book)throws Host.Failure;}
    private void blueSettings(){blueSettings(false);}
    private void blueSettings(boolean quick){
        final int stamp=generation;final Dialog parent=panels.top();
        if(!editing(stamp))return;
        BLUE_IO.execute(()->{
            try{
                ModelBook book=local.open().book.visible();
                main.post(()->{
                    if(editing(stamp)&&panels.current(parent))new Models(book,stamp).show(quick);
                });
            }catch(Exception e){main.post(()->{
                if(editing(stamp))Toast.makeText(this,"模型设置读取失败",Toast.LENGTH_SHORT).show();
            });}
        });
    }
    private void remoteSettings(boolean rename){remoteSettings(rename,false);}
    private void remoteSettings(boolean rename,boolean quick){
        if(!active||blue||changing||state==null||!"room".equals(view))return;
        if(!state.paired()){addDevice();return;}
        final boolean blank=blankRemote;
        if(!blank&&state.sid.isEmpty())return;
        Dialog parent=panels.top();int stamp=generation;String target=state.route(state.sid);
        SERIAL.execute(()->{
            try{
                Host h=vault.open();
                if(!target.equals(h.state.route(h.state.sid)))return;
                RemoteModels remote=blank?RemoteModels.draft(h):RemoteModels.read(h);
                main.post(()->{
                    if(active&&!blue&&generation==stamp&&blank==blankRemote&&panels.current(parent)&&state!=null&&target.equals(state.route(state.sid)))
                        showRemote(remote,rename,quick||blank);
                });
            }catch(Exception e){main.post(()->{
                if(active&&generation==stamp&&panels.current(parent))
                    Toast.makeText(this,e instanceof Host.Failure?e.getMessage():"暂时无法读取电脑模型",Toast.LENGTH_SHORT).show();
            });}
        });
    }
    private void showRemote(RemoteModels remote,boolean rename){showRemote(remote,rename,false);}
    private void showRemote(RemoteModels remote,boolean rename,boolean quick){
        Models models=new Models(remote.view,generation);models.remote=remote;
        if(!rename){models.show(quick);return;}
        Sheet sheet=new Sheet();
        EditText title=apiField(sheet.body,"会话名称",remote.title,false);
        sheet.show(()->{
            String name=contents(title);
            models.commit(sheet,null,h->remote.rename(h,name));
        },null);
    }
    private interface RemoteEdit {void save(Host h)throws Exception;}
    private final class Sheet {
        final Dialog d=new Dialog(Phone.this);
        final LinearLayout body=stack(true),footer=stack(false);
        final TextView failure=text("",13,RED,false);
        Sheet(){
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            Window w=d.getWindow();
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.setBackgroundDrawable(surface(CHALK,16));
            body.setPadding(dp(16),dp(8),dp(16),dp(6));body.setGravity(Gravity.TOP);body.setFocusableInTouchMode(true);
            LinearLayout editor=stack(true);editor.setGravity(Gravity.TOP);
            ScrollView scroll=new ScrollView(Phone.this);scroll.addView(body);
            add(editor,scroll,FULL,AUTO,1,0);
            failure.setVisibility(View.GONE);failure.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            failure.setPadding(dp(16),dp(4),dp(16),0);add(editor,failure,FULL,AUTO,0,0);
            footer.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            footer.setPadding(dp(8),0,dp(8),dp(4));add(editor,footer,FULL,AUTO,0,0);
            d.setContentView(editor);d.setCanceledOnTouchOutside(true);
        }
        void fail(String message){failure.setText(message);failure.setVisibility(View.VISIBLE);}
        void show(Runnable save,Runnable cleanup){show(save,cleanup,"保存");}
        void show(Runnable save,Runnable cleanup,String label){
            add(footer,editorAction(save==null?"关闭":"取消",false,()->panels.close(d)),AUTO,AUTO,0,0);
            if(save!=null)add(footer,editorAction(label,true,save),AUTO,AUTO,0,0);
            panels.open(d,cleanup);
            d.getWindow().setLayout(Math.min(dp(410),Math.max(dp(220),root.getWidth()-dp(24))),AUTO);
        }
    }
    private final class Models {
        final int stamp;
        final Sheet home=new Sheet();
        ModelBook view;
        RemoteModels remote;
        void commit(Sheet sheet,Sheet parent,RemoteEdit edit){
            if(!active||blue||stamp!=generation||remote==null||state==null||
               !remote.route.equals(state.route(state.sid))||!panels.current(sheet.d))return;
            if(job||changing||page==null||page.running||page.locked){
                sheet.fail("请等待本轮结束。");return;
            }
            if(!panels.begin(sheet.d))return;
            boolean renameOnly=!panels.contains(home.d);
            main.removeCallbacks(tick);disconnectStream();
            run(h->{
                edit.save(h);
                if(sheet==home||renameOnly)return null;
                try{return RemoteModels.read(h);}catch(Exception unavailable){return null;}
            },data->{
                panels.accept(sheet.d,()->{});
                if(parent!=null)panels.close(parent.d);
                if(data instanceof RemoteModels&&panels.current(home.d)){
                    remote=(RemoteModels)data;view=remote.view;draw();
                }else if(panels.current(home.d))panels.close(home.d);
                refresh();
            },error->{
                panels.unlock(sheet.d);
                if(panels.current(sheet.d))sheet.fail(error instanceof Host.Failure?error.getMessage():"保存结果待核对，请重新连接。");
                identified=false;after(500);
            });
        }
        Models(ModelBook book,int stamp){this.stamp=stamp;this.view=book;}
        boolean quick;
        void show(boolean pickerOnly){
            quick=pickerOnly;
            draw();home.show(null,null);
        }
        void write(Sheet sheet,ModelEdit edit){
            if(remote!=null||!editing(stamp))return;
            saveLocal(sheet.d,BLUE_IO,()->{
                Blue.Config cfg=local.open();
                edit.apply(cfg.book);cfg.editDone();local.save(cfg);
                String model=cfg.model;Blue.Provider profile=cfg.provider;
                boolean saved=!cfg.key.isEmpty();ModelBook visible=cfg.book.visible();
                return ()->{
                    blueProvider=profile;updateBlueSettings(model,saved);
                    if(sheet!=home){view=visible;draw();}
                };
            },sheet::fail);
        }
        void draw(){
            LinearLayout body=home.body;body.removeAllViews();home.failure.setVisibility(View.GONE);
            if(!quick&&remote!=null)add(body,text(remote.name,13,MOSS,false),FULL,AUTO,0,4);
            for(ModelBook.Account a:view.providers.values()){
                String pid=a.base.id;
                LinearLayout line=stack(false);
                TextView title=text(a.base.name,15,INK,true);title.setMaxLines(2);
                add(line,title,0,AUTO,1,0);
                if(!quick&&remote==null){
                Button edit=editorAction(a.saved?"编辑":"设置 API Key",false,()->provider(a));
                edit.setContentDescription("编辑提供商 "+pid);add(line,edit,AUTO,AUTO,0,0);
                }else line.setMinimumHeight(dp(36));
                add(body,line,FULL,AUTO,0,0);
                for(ModelBook.Model m:a.models.values()){
                    boolean active=view.selected(pid,m.id);
                    LinearLayout row=stack(false);
                    LinearLayout choose=stack(true);choose.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                    choose.setPadding(dp(6),dp(4),dp(4),dp(4));choose.setMinimumHeight(dp(50));choose.setFocusable(true);
                    choose.setBackground(new RippleDrawable(ColorStateList.valueOf(0x26554433),null,surface(PAPER,9)));
                    TextView label=text((active?"✓  ":"")+m.title(),14,active?MOSS:INK,active);
                    label.setMaxLines(2);
                    add(choose,label,FULL,AUTO,0,0);
                    String detail=m.context>0&&m.output>0?ModelBook.label(m.context)+"  ·  "+ModelBook.label(m.output):m.title().equals(m.id)?"":m.id;
                    if(!detail.isEmpty())add(choose,text(detail,12,DIM,false),FULL,AUTO,0,1);
                    choose.setContentDescription("选择模型 "+m.id);
                    choose.setOnClickListener(v->{
                        if(remote!=null&&remote.sid.isEmpty()){
                            if(blankRemote&&page!=null&&page.id.isEmpty()&&state.route("").equals(remote.route)){
                                page.provider=pid;page.model=m.id;setModelChip();panels.close(home.d);
                            }
                        }else if(remote!=null){RemoteModels target=remote;commit(home,null,h->target.select(h,pid,m.id));}
                        else if(a.saved)write(home,b->b.choose(pid,m.id));else provider(a);
                    });
                    add(row,choose,0,AUTO,1,0);
                    if(!quick&&remote==null){
                    Button more=editorAction("⋯",false,()->model(a,m));more.setTextSize(19);
                    more.setContentDescription("编辑模型 "+m.id);
                    add(row,more,dp(48),dp(48),0,0);
                    }
                    add(body,row,FULL,AUTO,0,0);
                }
                if(!quick&&(remote==null||remote.canAdd(pid)))add(body,editorAction("添加模型",false,()->model(a,null)),AUTO,AUTO,0,0);
                View separator=new View(Phone.this);separator.setBackgroundColor(EDGE);add(body,separator,FULL,dp(1),0,0);
            }
            if(!quick&&(remote==null||remote.revision>=0))add(body,editorAction("添加提供商",true,()->provider(null)),AUTO,AUTO,0,2);
        }
        void remove(Sheet sheet,String pid,String mid,String label){
            Button button=editorAction("删除",false,()->alert(new AlertDialog.Builder(Phone.this)
                .setMessage("删除"+(mid.isEmpty()?"提供商及其模型":"模型")+"「"+label+"」？")
                .setNegativeButton("取消",null).setPositiveButton("删除",(d,i)->{
                    panels.back();write(sheet,b->b.remove(pid,mid));
                }).create()));
            button.setTextColor(RED);add(sheet.footer,button,AUTO,AUTO,0,0);
            add(sheet.footer,new View(Phone.this),0,1,1,0);
        }
        void model(ModelBook.Account a,ModelBook.Model old){model(a,old,null,null);}
        void model(ModelBook.Account a,ModelBook.Model old,Sheet parent,EditText field){
            Sheet sheet=new Sheet();LinearLayout body=sheet.body;
            ModelBook.Model m=old==null?a.make(""):old;
            EditText id=apiField(body,"模型 ID",m.id,false);
            EditText name=apiField(body,"模型显示名称",m.name,false);
            if(a.deepseek()){
                LinearLayout presets=stack(false);
                for(String preset:Blue.MODELS){
                    if(old==null&&a.models.containsKey(preset))continue;
                    Button shortcut=editorAction(preset,false,()->{id.setText(preset);name.setText(Blue.display(preset));});
                    shortcut.setTextSize(12);shortcut.setPadding(0,0,0,0);
                    add(presets,shortcut,AUTO,AUTO,0,0);
                }
                if(presets.getChildCount()>0)add(body,presets,FULL,AUTO,0,0);
            }
            LinearLayout[] columns=apiColumns(body);
            EditText context=apiField(columns[0],"上下文窗口",ModelBook.label(m.context),true);
            EditText output=apiField(columns[1],"最大输出 Token",ModelBook.label(m.output),true);
            if(old!=null)remove(sheet,a.base.id,m.id,m.title());
            sheet.show(()->{
                try{
                    String nextId=contents(id),title=contents(name);
                    if(!nextId.equals(m.id)&&title.equals(Blue.display(m.id)))title="";
                    ModelBook.Model next=new ModelBook.Model(nextId,title,ModelBook.tokens(contents(context)),ModelBook.tokens(contents(output)));
                    if(remote!=null){
                        RemoteModels target=remote;
                        next.profile(a.base).validateModel(next.id);
                        String secret=field==null?null:contents(field);
                        commit(sheet,parent,h->target.append(h,a.base,next,secret));
                        return;
                    }
                    next.profile(a.base).validate(next.id);
                    write(sheet,b->b.put(a.base.id,m.id,next));
                }catch(Host.Failure e){sheet.fail(e.getMessage());}
            },null);
        }
        void provider(ModelBook.Account a){
            Sheet sheet=new Sheet();LinearLayout body=sheet.body;
            Blue.Provider activeProfile=a==null?new Blue.Provider():a.base;
            String old=a==null?"":activeProfile.id;boolean saved=a!=null&&a.saved;
            LinearLayout[] columns=apiColumns(body);
            EditText id=apiField(columns[0],"提供商 ID",old,false);
            EditText name=apiField(columns[1],"显示名称",a==null?"":activeProfile.name,false);
            add(body,text("API 协议",12,DIM,false),FULL,AUTO,0,10);
            Button protocol=editorAction(activeProfile.protocol,false,()->{});
            protocol.setBackground(stone.field());protocol.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            protocol.setContentDescription("API 协议");protocol.setText(activeProfile.protocol+"  ▾");
            add(body,protocol,FULL,AUTO,0,3);
            EditText url=apiField(body,"Base URL",a==null?"":activeProfile.baseUrl,false);
            url.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
            String[] api={activeProfile.protocol};
            protocol.setOnClickListener(v->{
                String[] supported={Blue.OPENAI,Blue.ANTHROPIC};
                alert(new AlertDialog.Builder(Phone.this).setSingleChoiceItems(supported,Blue.OPENAI.equals(api[0])?0:1,(sel,index)->{
                    String base=contents(url);
                    if(Blue.DEFAULT.equals(base)||Blue.MESSAGES.equals(base))url.setText(index==0?Blue.DEFAULT:Blue.MESSAGES);
                    api[0]=supported[index];protocol.setText(api[0]+"  ▾");panels.back();
                }).setNegativeButton("取消",null).create());
            });
            EditText key=stone.secret(Phone.this,"");key.setContentDescription(remote==null?"手机 API Key":"电脑 API Key");
            key.setVisibility(saved?View.GONE:View.VISIBLE);
            LinearLayout keys=stack(false);
            add(keys,text(remote==null?"API Key":"电脑 API Key · "+remote.name,13,INK,true),0,AUTO,1,0);
            if(saved){
                TextView present=text("已设置",12,MOSS,false);add(keys,present,AUTO,AUTO,0,0);
                Button edit=editorAction("更换",false,()->{
                    present.setVisibility(View.GONE);key.setVisibility(View.VISIBLE);key.requestFocus();
                    key.post(()->{if(key.isAttachedToWindow()&&key.hasFocus())
                        getSystemService(InputMethodManager.class).showSoftInput(key,InputMethodManager.SHOW_IMPLICIT);});
                });
                edit.setContentDescription("更换 API Key");add(keys,edit,AUTO,AUTO,0,0);
                Button clear=editorAction("清除",false,()->write(sheet,b->b.providers.get(old).secret=""));
                clear.setContentDescription("清除 API Key");add(keys,clear,AUTO,AUTO,0,0);
            }
            add(body,keys,FULL,AUTO,0,10);add(body,key,FULL,AUTO,0,4);
            if(a!=null)remove(sheet,old,"",activeProfile.name);
            sheet.show(()->{
                String value=contents(key);
                Blue.Provider next=new Blue.Provider();next.id=contents(id);next.name=contents(name);
                next.protocol=api[0];next.baseUrl=contents(url).replaceFirst("/+$","");
                try{next.validate("model");}catch(Host.Failure e){sheet.fail(e.getMessage());return;}
                if(value.isEmpty()&&(!saved||!next.mayReuse(activeProfile))){
                    key.setVisibility(View.VISIBLE);key.setError(saved?"请为新地址输入 API Key。":"请输入 API Key。");key.requestFocus();return;
                }
                if(!value.isEmpty()&&!Blue.validKey(value)){
                    key.setError("API Key 格式不正确。");key.requestFocus();return;
                }
                if(remote!=null){
                    if(view.providers.containsKey(next.id)||!next.id.matches("[a-z][a-z0-9-]{0,47}")){
                        id.setError("请使用未占用的小写字母开头的 ID，可含数字和短横线。");return;
                    }
                    model(new ModelBook.Account(next,""),null,sheet,key);return;
                }
                write(sheet,b->b.provider(old,next,value));
            },()->key.getText().clear(),remote==null?"保存":"下一步");
        }
    }
    private void stopBlue(){
        BlueProvider run=exchange;exchange=null;
        if(run!=null){
            stopping=true;
            if(send!=null)send.setEnabled(false);
            if(active)notice("正在保留已有片段…",false);
            new Thread(run::stop,"blue-stop").start();
        }
    }
    // Roll to the same bounded window a cold read would expose, even if
    // the user keeps the chat open for several unusually large answers.
    private boolean fitsBlueWindow(Blue.Turn latest){
        if(page.parts.size()>2*BlueStore.PAGE_TURNS)return false;
        int chars=latest.reply.length()+latest.summary.length();
        for(int i=page.parts.size()-1;i>=0;i--){
            Follow.Part part=page.parts.get(i);
            chars+=part.body.length()+part.thought.length();
            if(part.user&&i>0&&chars>=BlueStore.PAGE_CHARS)return false;
        }
        return true;
    }
    private void askBlue(){
        if(!active||!blue||job||!blueConfigured||changing||stopping||exchange!=null||draft==null||page==null||page.before>=0)return;
        String input=draft.getText().toString();
        if(picker.busy()){notice("正在读取附件…",false);return;}
        final String key=draftRoute();final List<Parts.FilePart> files=picker.files(key);
        if((input.trim().isEmpty()&&files.isEmpty())||input.length()>32000){notice("请输入消息或选择附件。",true);return;}
        try{
            int bytes=Parts.localBudget(blueProvider,blueModel,files);
            if(bytes+input.getBytes(java.nio.charset.StandardCharsets.UTF_8).length+24>blueProvider.contextWindow-blueProvider.maxTokens)
                throw new Host.Failure("输入超出当前上下文，请缩短附件或切换模型。");
        }catch(Host.Failure problem){notice(problem.getMessage(),true);return;}
        final int stamp=generation;final String room=blueRoom;
        final String target=blueProvider.endpoint(),pid=blueProvider.id,model=blueModel;
        final String caption=Parts.caption(input,files);
        if(independentCalls.get()>=2){notice("请等待上一轮完成。",true);return;}
        if(inFlight.containsKey(room))return;
        viewer=new java.lang.ref.WeakReference<>(this);
        BlueProvider provider=exchange=providerFactory.get();inFlight.put(room,provider);independentCalls.incrementAndGet();Continuity.local(this,true);
        draft.setText("");draft.setEnabled(false);send.setCompoundDrawables(null,null,null,null);stone.symbol(send,"停止");
        page.parts.add(new Follow.Part("q"+page.cursor,true,caption,""));drawHistory();updateRail();
        notice("正在等待 "+blueProvider.name+"…",false);
        BLUE_IO.execute(()->{
            try{
                Blue.Config cfg=local.open();
                if(!cfg.current.equals(room)||cfg.key.isEmpty()||!model.equals(cfg.model)||
                    !target.equals(cfg.provider.endpoint())||!pid.equals(cfg.provider.id))throw new java.io.IOException();
                List<Blue.Turn> prior=local.read(cfg,cfg.rooms.getOrDefault(room,0));
                Blue.Turn t=new Blue.Turn(caption);t.files=files;t.original=input;
                if(!files.isEmpty())t.draftText=input;
                int n=local.reserve(cfg,t);
                LOCAL_CALL.execute(()->{
                try{
                long[] saved={SystemClock.elapsedRealtime()};
                provider.chat(cfg,prior,t,r->{
                    if(SystemClock.elapsedRealtime()-saved[0]>3000){
                        saved[0]=SystemClock.elapsedRealtime();
                        try{local.checkpoint(cfg,n,r);}catch(Exception e){provider.stop();}
                    }
                    Follow.Part next=new Follow.Part("phone"+n,false,r.reply,r.summary);
                    main.post(()->{
                        if(inFlight.get(room)!=provider)return;
                        latestLocal.put(room,next);
                        Phone live=watching(room,provider);
                        if(live!=null){
                            live.updateTail(next);live.notice(next.body.isEmpty()?"正在思考":"正在生成",false);
                        }
                    });
                });
                local.checkpoint(cfg,n,t);
                main.post(()->{
                    inFlight.remove(room,provider);latestLocal.remove(room);
                    Phone live=watching(room,provider);
                    if(t.done){picker.clear(key);notices.complete(key,n,live!=null&&live.viewing(key));}
                    if(live!=null&&live!=this){live.exchange=null;live.openBlue(null);return;}
                    if(!active||stamp!=generation){
                        if(active&&blue&&exchange==provider&&room.equals(blueRoom)){exchange=null;openBlue(null);}
                        return;
                    }
                    exchange=null;stopping=false;
                    if(!t.done||!fitsBlueWindow(t)){openBlue(null);return;}
                    Follow.Part finalPart=new Follow.Part("b"+n,false,t.reply,"");
                    if(!t.summary.isEmpty())finalPart.ref(n);
                    transcript.settle(partial,finalPart);page.cursor=n+1;
                    blueRoomName=cfg.names.getOrDefault(room,"");page.title=blueRoomName;
                    partial=null;page.parts.add(finalPart);drawHistory();updateRail();draft.setEnabled(true);stone.symbol(send,"发送");
                    notice("",false);
                });
                }catch(Exception e){main.post(()->{inFlight.remove(room,provider);latestLocal.remove(room);});storageFailed(stamp);}
                finally{independentCalls.decrementAndGet();main.post(()->Continuity.local(getApplicationContext(),false));}
                });
            }catch(Exception e){independentCalls.decrementAndGet();main.post(()->{inFlight.remove(room,provider);Continuity.local(getApplicationContext(),false);});storageFailed(stamp);}
        });
    }
}
