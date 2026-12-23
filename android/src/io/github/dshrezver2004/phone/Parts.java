package io.github.dshrezver2004.phone;

import static io.github.dshrezver2004.phone.Host.*;
import com.google.gson.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.security.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** In-memory draft parts, scoped to a single backend + session. Never included in the vault or backup. */
final class Parts {
    static final int MAX=8*1024*1024,CHUNK=96*1024,COUNT=4;
    static final class FilePart {
        final byte[] data;
        final String id=UUID.randomUUID().toString(),name,mime,digest;
        FilePart(String label,byte[] bytes)throws Failure{
            name=label.trim();
            if(name.isEmpty()||name.startsWith(".")||name.getBytes(StandardCharsets.UTF_8).length>180||
               name.matches("(?s).*[\\p{Cc}\\p{Cf}\\\\/:].*"))throw new Failure("请检查附件文件名。");
            data=bytes;
            if(bytes.length==0||bytes.length>MAX)throw new Failure("附件为空或超过 8 MiB。");
            String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
            if(!name.contains("."))throw new Failure("请选择有扩展名的文件。");
            if((ext.equals("jpg")||ext.equals("jpeg"))&&starts(0,255,216,255))mime="image/jpeg";
            else if(ext.equals("png")&&starts(0,137,80,78,71,13,10,26,10))mime="image/png";
            else if(ext.equals("webp")&&starts(0,82,73,70,70)&&starts(8,87,69,66,80))mime="image/webp";
            else if(ext.equals("pdf")&&starts(0,37,80,68,70,45))mime="application/pdf";
            else if(ext.matches("txt|log|md|markdown|csv|tsv|json|jsonl|toml|ya?ml|xml|tex|py|js|ts|java|kt|go|rs|sql|c|cc|cpp|h|hpp|css|html")){
                mime="text/plain";utf8();
            }else throw new Failure("请选择 JPEG、PNG、WebP、PDF 或 UTF-8 文本文件。");
            try{
                StringBuilder out=new StringBuilder();
                for(byte c:MessageDigest.getInstance("SHA-256").digest(bytes))out.append(String.format(Locale.ROOT,"%02x",c&255));
                digest=out.toString();
            }catch(GeneralSecurityException impossible){throw new AssertionError(impossible);}
        }
        boolean image(){return mime.startsWith("image/");}
        private boolean starts(int at,int... header){
            if(data.length<at+header.length)return false;
            for(int i=0;i<header.length;i++)if((data[i+at]&255)!=header[i])return false;
            return true;
        }
        String utf8()throws Failure{
            try{
                String value=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
                if(value.indexOf('\0')<0)return value;
            }catch(CharacterCodingException ignored){}
            throw new Failure("附件需要 UTF-8 文本。");
        }
        JsonObject meta(String sid){return obj("action","attachment","sid",sid,"id",id,"name",name,
                "size",data.length,"mime",mime,"sha256",digest);}
        JsonObject part(String sid,int offset){
            byte[] b=Arrays.copyOfRange(data,offset,Math.min(offset+CHUNK,data.length));
            return obj("action","chunk","sid",sid,"id",id,"offset",offset,"chunk",Base64.getEncoder().encodeToString(b));
        }
        void upload(Host h,String sid,BooleanSupplier active)throws IOException{
            // Start is also an offset query. A lost chunk receipt is resolved
            // by a new query on the same authenticated Host, never a prompt replay.
            int retries=0;
            for(;;){
                if(!active.getAsBoolean())throw new InterruptedIOException();
                try{
                    JsonObject reply=h.rpc("rez/mode",meta(sid));
                    int last=-1;
                    while(true){
                        if(!active.getAsBoolean())throw new InterruptedIOException();
                        switch(text(reply,"error")){
                            case "image":throw new Failure("当前电脑模型不支持图片，请切换模型。");
                            case "busy":throw new Failure("暂存空间已满，请稍后重试。");
                            case "expired":throw new Failure("附件已过期，请重新发送。");
                            case "invalid":throw new Failure("电脑无法处理该附件，请检查格式和大小。");
                        }
                        if(!reply.has("offset"))throw new Failure("电脑未确认附件。");
                        int n=reply.get("offset").getAsInt();
                        if(n==data.length&&flag(reply,"ready",true))return;
                        if(n<=last||n<0||n>=data.length||n%CHUNK!=0)throw new Failure("附件进度未确认，请重试。");
                        last=n;reply=h.rpc("rez/mode",part(sid,n));
                    }
                }catch(Nearby.Unavailable lost){
                    if(!active.getAsBoolean()||retries++>=2)throw lost;
                    // The next API call reconnects to the same pinned endpoint.
                }
            }
        }
    }
    static void validate(List<FilePart> parts)throws Failure{
        int bytes=0;for(FilePart f:parts)bytes+=f.data.length;
        if(parts.size()>COUNT||bytes>MAX)throw new Failure("最多 4 个附件，合计 8 MiB。");
    }
    static String caption(String text,List<FilePart> items){
        StringBuilder out=new StringBuilder(text);
        for(FilePart f:items){if(out.length()>0)out.append('\n');out.append("📎 ").append(f.name);}
        return out.toString();
    }
    static int localBudget(Blue.Provider provider,String model,List<FilePart> parts)throws Failure{
        validate(parts);
        int units=0;
        for(FilePart f:parts){
            if(f.image()){
                if(!provider.vision(model))throw new Failure("当前模型未声明图片输入，请切换模型。");
                units+=2048;
            }else if("text/plain".equals(f.mime))units+=f.data.length+256;
            else throw new Failure("独立聊天支持图片和 UTF-8 文本，暂不支持 PDF。");
        }
        return units;
    }
    static JsonArray content(boolean anthropic,String input,List<FilePart> files)throws Failure{
        JsonArray out=new JsonArray();
        for(FilePart f:files){
            if(f.image()){
                String payload=Base64.getEncoder().encodeToString(f.data);
                out.add(anthropic?obj("type","image","source",obj("type","base64","media_type",f.mime,"data",payload)):
                   obj("type","image_url","image_url",obj("url","data:"+f.mime+";base64,"+payload)));
            }else out.add(obj("type","text","text",f.name+"\n"+f.utf8()));
        }
        if(!input.trim().isEmpty())out.add(obj("type","text","text",input));
        return out;
    }
}
