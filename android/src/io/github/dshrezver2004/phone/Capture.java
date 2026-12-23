package io.github.dshrezver2004.phone;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.UUID;

/** One temporary JPEG, no directory mapping or persistent URI permission. */
public final class Capture extends ContentProvider {
    private static File dir(Context c){return new File(c.getCacheDir(),"capture");}
    private static String authority(Context c){return c.getPackageName()+".capture";}
    static void clean(Context c){
        File[] entries=dir(c).listFiles();
        if(entries!=null)for(File file:entries)
            if(file.getName().matches("[0-9a-f-]{36}\\.jpg")&&file.lastModified()<System.currentTimeMillis()-1800000L)file.delete();
    }
    static Uri start(Context c)throws IOException{
        File folder=dir(c);
        if(!folder.isDirectory()&&!folder.mkdir())throw new IOException();
        File file=new File(folder,UUID.randomUUID()+".jpg");
        if(!file.createNewFile())throw new IOException();
        return new Uri.Builder().scheme("content").authority(authority(c)).appendPath(file.getName()).build();
    }
    static File file(Context c,Uri u)throws FileNotFoundException{
        String name=u.getLastPathSegment();
        if(!authority(c).equals(u.getAuthority())||name==null||!name.matches("[0-9a-f-]{36}\\.jpg")||
            !("/"+name).equals(u.getEncodedPath()))throw new FileNotFoundException();
        File file=new File(dir(c),name);
        if(!file.isFile())throw new FileNotFoundException();
        return file;
    }
    static void retire(Context c,Uri u){
        if(u==null)return;
        c.revokeUriPermission(u,Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        try{file(c,u).delete();}catch(IOException ignored){}
    }
    @Override public boolean onCreate(){clean(getContext());return true;}
    @Override public String getType(Uri uri){return "image/jpeg";}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        return ParcelFileDescriptor.open(file(getContext(),uri),ParcelFileDescriptor.parseMode(mode)&~ParcelFileDescriptor.MODE_CREATE);
    }
    public Cursor query(Uri uri,String[] fields,String where,String[] args,String sort){
        try{
            File f=file(getContext(),uri);
            MatrixCursor result=new MatrixCursor(fields==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:fields);
            MatrixCursor.RowBuilder row=result.newRow();
            for(String field:result.getColumnNames()){
                if(OpenableColumns.DISPLAY_NAME.equals(field))row.add("photo.jpg");
                else if(OpenableColumns.SIZE.equals(field))row.add(f.length());
                else row.add(null);
            }
            return result;
        }catch(IOException e){return null;}
    }
    public Uri insert(Uri u,ContentValues values){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
