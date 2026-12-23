package io.github.dshrezver2004.phone;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Explicit local export of allowlisted phone-only settings. No Host.State, Vault or network access. */
final class PortableConfig {
    private static final byte[] V1="ReZ-phone-1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] V2="ReZ-phone-2".getBytes(StandardCharsets.US_ASCII);
    private static final int SALT=16, NONCE=12, HEAD=V1.length+SALT+NONCE, LIMIT=8192;
    final String suggestedAddress, model, phoneKey;
    final Blue.Provider provider;
    PortableConfig(String address,String model,String key) throws IOException {
        this(address,model,key,new Blue.Provider());
        if(!Arrays.asList(Blue.MODELS).contains(model))throw new IOException();
    }
    PortableConfig(String address,String model,String key,Blue.Provider settings)throws IOException{
        if(settings==null)throw new IOException();
        settings.validate(model);provider=settings;
        if(address==null||address.length()>400||model==null||
           key==null||!key.isEmpty()&&!key.matches("[!-~]{8,512}"))throw new IOException();
        this.suggestedAddress=address.isEmpty()?"":Host.origin(address);
        this.model=model;this.phoneKey=key;
    }
    private static Cipher engine(int mode,byte[] header,char[] password) throws GeneralSecurityException {
        if(password.length<12||password.length>256)throw new InvalidKeyException();
        PBEKeySpec spec=new PBEKeySpec(password,Arrays.copyOfRange(header,V1.length,V1.length+SALT),600000,256);
        byte[] derived=null;
        try {
            derived=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");
            aes.init(mode,new SecretKeySpec(derived,"AES"),new GCMParameterSpec(128,header,HEAD-NONCE,NONCE));
            aes.updateAAD(header);return aes;
        } finally {spec.clearPassword();if(derived!=null)Arrays.fill(derived,(byte)0);}
    }
    private static void put(ByteBuffer b,String s) {
        byte[] bytes=s.getBytes(StandardCharsets.UTF_8);
        try{b.putShort((short)bytes.length).put(bytes);}finally{Arrays.fill(bytes,(byte)0);}
    }
    private static String take(ByteBuffer b)throws IOException{
        if(b.remaining()<2)throw new IOException();
        int n=b.getShort()&0xffff;
        if(n>b.remaining())throw new IOException();
        int i=b.position();b.position(i+n);
        return new String(b.array(),i,n,StandardCharsets.UTF_8);
    }
    byte[] seal(char[] pw)throws GeneralSecurityException {
        byte[] head=new byte[HEAD];new SecureRandom().nextBytes(head);
        System.arraycopy(V2,0,head,0,V2.length);
        ByteBuffer body=ByteBuffer.allocate(4096);
        try {
            put(body,suggestedAddress);put(body,model);put(body,phoneKey);
            put(body,provider.id);put(body,provider.name);put(body,provider.protocol);put(body,provider.baseUrl);put(body,provider.modelName);
            body.putInt(provider.contextWindow).putInt(provider.maxTokens);
            Cipher aes=engine(Cipher.ENCRYPT_MODE,head,pw);
            byte[] data=aes.doFinal(body.array());
            return ByteBuffer.allocate(HEAD+data.length).put(head).put(data).array();
        }finally{Arrays.fill(body.array(),(byte)0);}
    }
    static PortableConfig open(InputStream in,char[] pw)throws IOException,GeneralSecurityException {
        if(in==null)throw new IOException();
        byte[] file=new byte[LIMIT];int size=0,n;
        while(size<file.length&&(n=in.read(file,size,file.length-size))!=-1){
            if(n<=0)throw new IOException();size+=n;
        }
        boolean legacy=size==HEAD+1024+16&&Arrays.equals(Arrays.copyOf(file,V1.length),V1);
        if(!legacy&&(size!=HEAD+4096+16||!Arrays.equals(Arrays.copyOf(file,V2.length),V2)))throw new IOException();
        byte[] plain=engine(Cipher.DECRYPT_MODE,Arrays.copyOf(file,HEAD),pw).doFinal(file,HEAD,size-HEAD);
        try {
            ByteBuffer b=ByteBuffer.wrap(plain);
            String address=take(b),model=take(b),key=take(b);
            PortableConfig p;
            if(legacy)p=new PortableConfig(address,model,key);
            else{
                Blue.Provider settings=new Blue.Provider();
                settings.id=take(b);settings.name=take(b);settings.protocol=take(b);settings.baseUrl=take(b);settings.modelName=take(b);
                if(b.remaining()<8)throw new IOException();
                settings.contextWindow=b.getInt();settings.maxTokens=b.getInt();
                p=new PortableConfig(address,model,key,settings);
            }
            while(b.hasRemaining())if(b.get()!=0)throw new IOException();
            return p;
        }finally{Arrays.fill(plain,(byte)0);}
    }
}
