package io.github.dshrezver2004.phone;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.google.gson.stream.*;

/** Public trust anchor transferred by the owner. Never obtained from discovery or a server. */
final class ConnectionInfo {
    final String host,pin,relay;
    final List<String> lan;
    private ConnectionInfo(String host,String pin,String relay,List<String> lan){
        this.host=host;this.pin=pin;this.relay=relay.isEmpty()?"":"relay://"+relay.substring(8);
        this.lan=Collections.unmodifiableList(lan);
    }
    private static Host.Failure invalid(){return new Host.Failure("连接信息无效，请使用电脑导出的原文件。");}
    static ConnectionInfo read(InputStream input)throws IOException{
        if(input==null)throw invalid();
        byte[] buf=new byte[4097];int n=0;
        while(n<buf.length){
            int count=input.read(buf,n,buf.length-n);
            if(count<0)break;
            if(count==0)throw invalid();
            n+=count;
        }
        if(n==buf.length)throw invalid();
        JsonReader r=new JsonReader(new StringReader(new String(buf,0,n,StandardCharsets.UTF_8)));
        String host="",pin="",relay="",format="";
        Set<String> seen=new HashSet<>();List<String> lan=new ArrayList<>();
        try{
            r.beginObject();
            while(r.hasNext()){
                String field=r.nextName();
                if(!seen.add(field))throw invalid();
                if("lan".equals(field)){
                    r.beginArray();
                    while(r.hasNext()){
                        if(lan.size()>=16||r.peek()!=JsonToken.STRING)throw invalid();
                        String a=r.nextString();
                        if(!Nearby.endpoint(a).equals("lan://"+a))throw invalid();
                        lan.add(a);
                    }
                    r.endArray();continue;
                }
                if(r.peek()!=JsonToken.STRING)throw invalid();
                switch(field){
                    case "format":format=r.nextString();break;
                    case "sha256":pin=r.nextString();break;
                    case "hostId":host=r.nextString();break;
                    case "relay":relay=r.nextString();break;
                    default:throw invalid();
                }
            }
            r.endObject();
            if(seen.size()!=5||r.peek()!=JsonToken.END_DOCUMENT||!"dshrez-link-v1".equals(format)||
                    !UUID.fromString(host).toString().equals(host)||!pin.matches("[a-f0-9]{64}")||
                    (!relay.isEmpty()&&!Nearby.validRelay(relay)))throw invalid();
            return new ConnectionInfo(host,pin,relay,lan);
        }catch(IOException|RuntimeException ex){throw invalid();}
    }
    void verify(Host.State enrolled,String address)throws Host.Failure{
        if(enrolled!=null&&(!enrolled.hostId.isEmpty()&&!host.equals(enrolled.hostId)||
                !enrolled.pin.isEmpty()&&!pin.equals(enrolled.pin)))throw new Host.Failure("电脑身份与设备记录不符。");
        if(!Nearby.local(address)||address.startsWith("relay://")&&!relay.equals(address))
            throw new Host.Failure("连接地址与导入的信息不符。");
    }
}
