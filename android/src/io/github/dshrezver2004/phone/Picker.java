package io.github.dshrezver2004.phone;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.os.Build;
import android.provider.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** A selected URI is read once. Route-scoped drafts hold bounded bytes, never a filesystem path. */
final class Picker {
    static final int FIRST=8640;
    static final String[] OPTIONS={"相册","文件","拍照"};
    private final Activity app;
    private Uri capture;
    private int request=-1;
    private String route="";
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    static final class Item {
        final Parts.FilePart file;
        Bitmap thumbnail;
        Item(Parts.FilePart f)throws Host.Failure{
            file=f;
            if(!f.image())return;
            BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(f.data,0,f.data.length,options);
            int w=options.outWidth,h=options.outHeight;
            if(w<=0||h<=0||w>16384||h>16384||(long)w*h>64000000L)throw new Host.Failure("图片尺寸过大或格式无效。");
            options.inJustDecodeBounds=false;options.inSampleSize=1;
            while(Math.max(w,h)/options.inSampleSize>160)options.inSampleSize*=2;
            thumbnail=BitmapFactory.decodeByteArray(f.data,0,f.data.length,options);
            if(thumbnail==null)throw new Host.Failure("无法读取图片。");
        }
    }
    private final Map<String,List<Item>> drafts=new HashMap<>();
    private final Runnable changed;
    private final Consumer<String> error;
    private boolean reading,closed;
    Picker(Activity a,Runnable redraw,Consumer<String> report){app=a;changed=redraw;error=report;}
    List<Item> items(String key){return drafts.getOrDefault(key,Collections.emptyList());}
    List<Parts.FilePart> files(String key){
        List<Parts.FilePart> list=new ArrayList<>();
        for(Item item:items(key))list.add(item.file);
        return list;
    }
    void remove(String key,Item item){
        List<Item> list=drafts.get(key);
        if(list!=null){list.remove(item);if(list.isEmpty())drafts.remove(key);changed.run();}
    }
    void move(String key,String to){
        List<Item> parts=drafts.remove(key);
        if(parts!=null)drafts.put(to,parts);
    }
    void clear(String key){if(drafts.remove(key)!=null)changed.run();}
    void destroy(){closed=true;drafts.clear();Capture.retire(app,capture);capture=null;}
    boolean picking(){return request!=-1;}
    boolean busy(){return reading||picking();}
    private int space(){
        int free=Parts.MAX;
        for(List<Item> list:drafts.values())for(Item item:list)free-=item.file.data.length;
        return free;
    }
    private Intent document(boolean image){
        return new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(image?"image/*":"*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }
    void launch(String owner,int action){
        if(owner.isEmpty()||busy()||closed)return;
        if(items(owner).size()>=Parts.COUNT||space()<=0||drafts.size()>=6&&!drafts.containsKey(owner)){
            error.accept("请先移除部分附件。");return;
        }
        request=FIRST+action;route=owner;
        try{
            Intent intent;
            if(action==2){
                capture=Capture.start(app);
                intent=new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT,capture)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                intent.setClipData(ClipData.newRawUri("JPEG",capture));
            }else if(action==0&&Build.VERSION.SDK_INT>=33)intent=new Intent("android.provider.action.PICK_IMAGES").setType("image/*");
            else intent=document(action==0);
            try{app.startActivityForResult(intent,request);}
            catch(ActivityNotFoundException e){
                if(action!=0||Build.VERSION.SDK_INT<33)throw e;
                app.startActivityForResult(document(true),request);
            }
        }catch(IOException|RuntimeException e){
            request=-1;Capture.retire(app,capture);capture=null;error.accept(action==2?"相机不可用。":"无法打开文件选择器。");
        }
    }
    boolean result(int code,int result,Intent intent){
        if(code<FIRST||code>FIRST+2)return false;
        if(request!=code)return true;
        request=-1;Uri photo=capture;capture=null;
        if(result!=Activity.RESULT_OK){Capture.retire(app,photo);return true;}
        Uri uri=photo!=null?photo:intent==null?null:intent.getData();
        final String key=route;final int budget=space();reading=true;
        IO.execute(()->{
            try{
                Item item=read(uri,budget,photo!=null,code==FIRST);
                app.runOnUiThread(()->{
                    reading=false;if(closed)return;
                    drafts.computeIfAbsent(key,k->new ArrayList<>()).add(item);changed.run();
                });
            }catch(IOException|RuntimeException ex){
                String msg=ex instanceof Host.Failure?ex.getMessage():"附件无法读取，请重新选择。";
                app.runOnUiThread(()->{reading=false;if(!closed)error.accept(msg);});
            }finally{Capture.retire(app,photo);}
        });
        return true;
    }
    private Item read(Uri uri,int budget,boolean camera,boolean photo)throws IOException{
        if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null)throw new IOException();
        ContentResolver resolver=app.getContentResolver();
        String name=camera?"照片.jpg":"";
        if(!camera){
            if(uri.getAuthority().contains("@")||uri.getAuthority().startsWith(app.getPackageName()))throw new IOException();
            try(Cursor c=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
                if(c!=null&&c.moveToFirst()){
                    int i=c.getColumnIndex(OpenableColumns.DISPLAY_NAME),n=c.getColumnIndex(OpenableColumns.SIZE);
                    if(i>=0&&!c.isNull(i))name=c.getString(i);
                    if(n>=0&&!c.isNull(n)&&c.getLong(n)>budget)throw new Host.Failure("附件合计不能超过 8 MiB。");
                }
            }
            if(name.isEmpty()||name.indexOf('.')<0){
                String mime=resolver.getType(uri);
                name="image/jpeg".equals(mime)?"图片.jpg":"image/png".equals(mime)?"图片.png":
                     "image/webp".equals(mime)?"图片.webp":"text/plain".equals(mime)?"文件.txt":"application/pdf".equals(mime)?"文件.pdf":"";
            }
        }
        try(InputStream in=camera?new FileInputStream(Capture.file(app,uri)):resolver.openInputStream(uri)){
            if(in==null)throw new IOException();
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] part=new byte[32768];
            for(int n;(n=in.read(part))>=0;){
                if(n==0)throw new IOException();
                if(bytes.size()+n>budget)throw new Host.Failure("附件合计不能超过 8 MiB。");
                bytes.write(part,0,n);
            }
            Item item=new Item(new Parts.FilePart(name,bytes.toByteArray()));
            if(photo&&!item.file.image())throw new Host.Failure("请选择支持的图片。");
            return item;
        }
    }
}
