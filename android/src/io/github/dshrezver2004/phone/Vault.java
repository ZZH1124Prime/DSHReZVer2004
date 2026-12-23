package io.github.dshrezver2004.phone;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import com.google.gson.Gson;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Only connection state and receipt IDs. Neither message text nor workspaces are written. */
final class Vault implements DeviceSpace.Storage,BlueStore.Sealed {
    private final AtomicFile file;
    private final String KEY;
    private final byte[] binding;
    private final Gson codec=new Gson();
    Vault(Context context){this(context,"connection.v1",false);}
    Vault(Context context,String filename,boolean blue){
        file=new AtomicFile(new File(context.getNoBackupFilesDir(),filename));
        KEY=blue?"dshrez.blue.v1":"dshrez.connection.v1";
        binding=blue?filename.getBytes(StandardCharsets.UTF_8):null;
    }
    private SecretKey key(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        SecretKey key=(SecretKey)ks.getKey(KEY,null);
        if(key!=null)return key;
        if(!create)throw new IOException();
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        return generator.generateKey();
    }
    public synchronized <T>T read(Class<T> type,T fallback)throws IOException{
        byte[] raw;
        try{raw=file.readFully();}
        catch(FileNotFoundException e){if(file.getBaseFile().exists())throw e;return fallback;}
        try {
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Arrays.copyOf(raw,12)));
            if(binding!=null)c.updateAAD(binding);
            String json=new String(c.doFinal(raw,12,raw.length-12),StandardCharsets.UTF_8);
            return codec.fromJson(json,type);
        }catch(Exception e){throw new Host.Failure("安全存储不可读，请先在电脑撤销设备并核实会话。");}
    }
    public void delete()throws IOException{
        if(binding==null||!file.getBaseFile().getName().matches("blue[.][0-9a-f-]{36}[.][0-9]+([.]summary)?"))throw new IOException();
        file.delete();if(file.getBaseFile().exists())throw new IOException();
    }
    public synchronized void write(Object s)throws IOException{
        FileOutputStream out=null;
        try{
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE,key(true));
            if(c.getIV().length!=12)throw new IOException();
            if(binding!=null)c.updateAAD(binding);
            byte[] data=c.doFinal(codec.toJson(s).getBytes(StandardCharsets.UTF_8));
            out=file.startWrite();out.write(c.getIV());out.write(data);out.getFD().sync();
            file.finishWrite(out);out=null;
            if(binding==null&&!codec.toJsonTree(s).equals(read(com.google.gson.JsonObject.class,null)))throw new IOException();
        }catch(Exception fail){
            if(out!=null)file.failWrite(out);
            throw new Host.Failure("安全存储写入失败，请核查电脑上的任务状态。");
        }
    }
}
