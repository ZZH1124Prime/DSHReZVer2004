package io.github.dshrezver2004.phone;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import static io.github.dshrezver2004.phone.Palette.*;

/** Local-only document picker. No persisted URI permission and no access to the device session vault. */
final class BackupSheet {
    private static final int WRITE=3301, READ=3302;
    private final Activity owner;
    private final Stone stone;
    private final ExecutorService serial;
    private final BlueStore local;
    interface OnRestore{void accept(String model,boolean configured,Blue.Provider profile);}
    private final OnRestore updated;
    private final Panels panels;
    private boolean picking;
    private AlertDialog saving;
    private byte[] pending;
    private long serialNo;
    private String address="";
    private boolean active;
    BackupSheet(Activity context,Stone style,ExecutorService worker,BlueStore store,Panels stack,OnRestore done){
        owner=context;stone=style;serial=worker;local=store;panels=stack;updated=done;
    }
    private int dp(int value){return Math.round(value*owner.getResources().getDisplayMetrics().density);}
    private void report(String message){if(active)Toast.makeText(owner,message,Toast.LENGTH_LONG).show();}
    private boolean current(long token){return token==serialNo&&active&&!owner.isFinishing()&&!owner.isDestroyed();}
    boolean picking(){return picking;}
    void pause(){active=false;if(!picking){serialNo++;saving=null;pending=null;}}
    private Uri incoming;
    void resume(){active=true;if(incoming!=null){Uri doc=incoming;incoming=null;owner.getWindow().getDecorView().post(()->{if(active)password(doc);});}}
    private void show(AlertDialog dialog,Relief.Shape icon){show(dialog,icon,null);}
    private void show(AlertDialog dialog,Relief.Shape icon,Runnable cleanup){
        if(!active)return;
        stone.dialog(dialog,icon);panels.open(dialog,cleanup);
    }
    void open(String endpoint){
        address=endpoint;serialNo++;
        // Use two separate hit targets with pictograms. Narrow layouts and larger text stack.
        LinearLayout content=layout(),row=new LinearLayout(owner);
        android.content.res.Configuration cfg=owner.getResources().getConfiguration();
        boolean stacked=cfg.screenWidthDp<330||cfg.fontScale>1.15f;
        row.setOrientation(stacked?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        int wrap=ViewGroup.LayoutParams.WRAP_CONTENT;
        Button export=new Button(owner),restore=new Button(owner),cancel=new Button(owner);
        export.setText("备份手机设置");restore.setText("恢复手机设置");cancel.setText("取消");
        stone.documentAction(export,Relief.Shape.EXPORT);
        stone.documentAction(restore,Relief.Shape.IMPORT);
        stone.carve(cancel,false);
        for(Button b:new Button[]{export,restore}){
            row.addView(b,new LinearLayout.LayoutParams(stacked?wrap:0,wrap,stacked?0:1));
        }
        content.addView(row,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,wrap));
        LinearLayout.LayoutParams close=new LinearLayout.LayoutParams(wrap,wrap);
        close.gravity=Gravity.CENTER_HORIZONTAL;close.topMargin=dp(10);
        content.addView(cancel,close);
        ScrollView scroll=new ScrollView(owner);scroll.addView(content);
        AlertDialog dialog=new AlertDialog.Builder(owner).setView(scroll).create();
        export.setOnClickListener(v->{if(active)password(null);});
        restore.setOnClickListener(v->{if(active)choose(false);});
        cancel.setOnClickListener(v->panels.close(dialog));
        show(dialog,null);
    }
    private void choose(boolean writing){
        Intent intent=new Intent(writing?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        if(writing)intent.putExtra(Intent.EXTRA_TITLE,"DSHReZ-phone.rez");
        picking=true;
        try{owner.startActivityForResult(intent,writing?WRITE:READ);}
        catch(RuntimeException e){
            picking=false;pending=null;
            if(saving!=null){panels.unlock(saving);saving.setMessage("未找到可用的本地文件选择器。");saving=null;}
            else report("未找到可用的本地文件选择器。");
        }
    }
    boolean result(int request,int result,Intent data){
        if(request!=READ&&request!=WRITE)return false;
        picking=false;
        AlertDialog source=saving;saving=null;
        byte[] blob=pending;pending=null;
        Uri doc=data==null?null:data.getData();
        if(result!=Activity.RESULT_OK||doc==null||!"content".equals(doc.getScheme())){
            if(source!=null)panels.unlock(source);
            return true;
        }
        if(request==READ){
            incoming=doc;
            if(active)resume();
        }else if(blob!=null&&source!=null)serial.execute(()->{
            try(OutputStream out=owner.getContentResolver().openOutputStream(doc,"wt")){
                if(out==null)throw new IOException();
                out.write(blob);out.flush();
            }catch(Exception e){
                owner.runOnUiThread(()->{if(panels.current(source)){
                    panels.unlock(source);source.setMessage("备份写入失败，请重新选择文件。");
                }});
                return;
            }
            owner.runOnUiThread(()->panels.accept(source,()->report("已保存加密备份。")));
        });
        return true;
    }
    private EditText field(String hint){
        EditText e=stone.secret(owner,hint);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        return e;
    }
    private LinearLayout layout(){
        LinearLayout v=new LinearLayout(owner);v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(dp(16),dp(12),dp(16),dp(8));return v;
    }
    private CheckBox check(String label,boolean selected){
        CheckBox c=new CheckBox(owner);c.setText(label);c.setChecked(selected);c.setSaveEnabled(false);
        c.setMinHeight(dp(48));c.setTextColor(INK);return c;
    }
    private static char[] chars(EditText e){
        char[] buf=new char[e.length()];e.getText().getChars(0,e.length(),buf,0);return buf;
    }
    private void password(Uri doc){
        boolean writing=doc==null;
        LinearLayout body=layout();
        CheckBox include=check("同时备份手机 API Key",false);
        EditText first=field("备份口令 · 至少 12 个字符"),second=field("再次输入口令");
        if(writing)body.addView(include);
        body.addView(first);
        if(writing){
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(10);
            body.addView(second,lp);
        }
        ScrollView sc=new ScrollView(owner);sc.addView(body);
        AlertDialog dialog=new AlertDialog.Builder(owner)
          .setMessage(writing?"保存私有地址与手机模型。不含设备授权、电脑密钥或聊天记录。请保管好口令。":"请输入备份口令。验证后再选择要恢复的项目。")
          .setView(sc).setPositiveButton(writing?"选择保存位置":"验证",null).setNegativeButton("取消",null).create();
        show(dialog,writing?Relief.Shape.EXPORT:null,()->{first.getText().clear();second.getText().clear();});
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            final char[] secret=chars(first),confirm=chars(second);
            boolean match=!writing||Arrays.equals(secret,confirm);Arrays.fill(confirm,'\0');
            if(secret.length<12||!match){Arrays.fill(secret,'\0');first.setError("口令至少 12 个字符，两次输入需一致。");return;}
            if(!panels.begin(dialog)){Arrays.fill(secret,'\0');return;}
            boolean withKey=include.isChecked();String host=address;
            long ticket=++serialNo;
            serial.execute(()->{
                try{
                    if(writing){
                        Blue.Config cfg=local.open();
                        if(withKey&&cfg.key.isEmpty()){failure(dialog,ticket,"手机尚未设置 API Key。");return;}
                        byte[] sealed=new PortableConfig(host,cfg.model,withKey?cfg.key:"",cfg.provider).seal(secret);
                        owner.runOnUiThread(()->{
                            if(!current(ticket)||!panels.current(dialog))return;
                            first.getText().clear();second.getText().clear();
                            saving=dialog;pending=sealed;choose(true);
                        });
                    }else try(InputStream in=owner.getContentResolver().openInputStream(doc)){
                        PortableConfig value=PortableConfig.open(in,secret);
                        owner.runOnUiThread(()->{
                            if(!current(ticket)||!panels.current(dialog))return;
                            panels.accept(dialog,()->{});confirm(value);
                        });
                    }
                }catch(Exception e){failure(dialog,ticket,writing?"未能生成备份。":"口令不正确或文件不可用。");}
                finally{Arrays.fill(secret,'\0');}
            });
        });
    }
    private void failure(AlertDialog d,long ticket,String reason){
        owner.runOnUiThread(()->{
            if(current(ticket)&&panels.current(d)){panels.unlock(d);d.setMessage(reason);}
        });
    }
    private void confirm(PortableConfig restored){
        LinearLayout body=layout();
        CheckBox model=check("独立模型 · "+restored.model+"\n"+restored.provider.baseUrl,true),key=check("替换手机 API Key",false);
        CheckBox host=check("连接时填入 "+restored.suggestedAddress,true);
        if(!restored.suggestedAddress.isEmpty())body.addView(host);
        body.addView(model);if(!restored.phoneKey.isEmpty())body.addView(key);
        ScrollView scroll=new ScrollView(owner);scroll.addView(body);
        AlertDialog dialog=new AlertDialog.Builder(owner)
          .setMessage("保留现有会话和设备。卸载重装后需重新输入连接密码。")
          .setView(scroll).setNegativeButton("取消",null).setPositiveButton("恢复所选设置",null).create();
        show(dialog,Relief.Shape.IMPORT);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            boolean modelOk=model.isChecked(),keyOk=key.isChecked()&&!restored.phoneKey.isEmpty();
            boolean addressOk=host.isChecked()&&!restored.suggestedAddress.isEmpty();
            if(!modelOk&&!keyOk&&!addressOk){dialog.setMessage("请选择要恢复的项目。");return;}
            if(!panels.begin(dialog))return;
            long ticket=++serialNo;
            serial.execute(()->{
                try{
                    Blue.Config cfg=local.open();
                    if(keyOk&&!modelOk&&!restored.provider.mayReuse(cfg.provider)){
                        failure(dialog,ticket,"手机 API Key 的地址不同，请一并恢复模型设置。");return;
                    }
                    if(modelOk||keyOk){
                        cfg.configure(modelOk?restored.provider:cfg.provider,modelOk?restored.model:cfg.model,keyOk?restored.phoneKey:"");
                        local.save(cfg);
                    }
                    if(addressOk)new Vault(owner.getApplicationContext(),"private.prefill",true).write(restored.suggestedAddress);
                    final Blue.Provider profile=cfg.provider;final String savedModel=cfg.model;final boolean configured=!cfg.key.isEmpty();
                    owner.runOnUiThread(()->{
                        if(current(ticket))panels.accept(dialog,()->{
                            updated.accept(savedModel,configured,profile);report("所选设置已保存。");
                        });
                    });
                }catch(Host.Failure f){failure(dialog,ticket,f.getMessage());}catch(Exception e){failure(dialog,ticket,"部分设置可能未保存，请核对。");}
            });
        });
    }
}
