package io.github.dshrezver2004.phone;

import com.google.gson.*;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.handshake.ServerHandshake;
import static io.github.dshrezver2004.phone.Host.*;

/** Admission, request IDs and leases stay in Host. Adapters only transport one attempt. */
abstract class Transport {
    final State state;
    Transport(State state){this.state=state;}
    static Transport forState(State s)throws IOException {
        origin(s.endpoint);
        return Nearby.local(s.endpoint)?new Nearby(s):new PrivateHttps(s);
    }
    static final class Reply {
        final int status;final JsonObject body;final String cookie;
        final int units;
        Reply(int code,JsonObject data,String token){this(code,data,token,0);}
        Reply(int code,JsonObject data,String token,int size){status=code;body=data;cookie=token;units=size;}
    }
    interface Stream {void start();boolean isOpen();void close();}
    abstract Reply post(String route,JsonObject packet,boolean auth)throws IOException;
    abstract Stream feed(JsonArray frames,Consumer<JsonObject> receive,Runnable lost)throws IOException;
    static String remoteCookie(Map<String,List<String>> headers) throws Failure {
        for(Map.Entry<String,List<String>> header:headers.entrySet()){
            if(!"Set-Cookie".equalsIgnoreCase(header.getKey()))continue;
            for(String raw:header.getValue()){
                String[] parts=raw.split(";\\s*");
                if(!parts[0].startsWith("dsh-remote-"))continue;
                List<String> attrs=Arrays.asList(parts);
                if(!parts[0].matches("dsh-remote-[A-Za-z0-9_-]{43}=v[23][.][A-Za-z0-9_-]{1,4096}[.][A-Za-z0-9_-]{43}")||
                    !attrs.contains("Secure")||!attrs.contains("HttpOnly")||!attrs.contains("Path=/")||!attrs.contains("SameSite=Strict"))
                    throw new Failure("主机未返回受保护的设备凭据。");
                return parts[0];
            }
        }
        return "";
    }
}

final class PrivateHttps extends Transport {
    PrivateHttps(State state){super(state);}
    Reply post(String route,JsonObject packet,boolean auth)throws IOException{
        byte[] payload=packet.toString().getBytes(StandardCharsets.UTF_8);
        HttpsURLConnection c=(HttpsURLConnection)new URL(origin(state.endpoint)+route).openConnection();
        c.setConnectTimeout(6000); c.setReadTimeout(12000);
        c.setUseCaches(false); c.setInstanceFollowRedirects(false);
        c.setRequestMethod("POST"); c.setDoOutput(true);
        // Streaming mode prevents automatic resubmission of a buffered POST.
        c.setFixedLengthStreamingMode(payload.length);
        c.setRequestProperty("Content-Type","application/json");
        c.setRequestProperty("User-Agent","DSHReZVer2004/1.0 (Linux; Android; Mobile)");
        if(auth)c.setRequestProperty("Cookie",state.cookie);
        try {
            try(OutputStream out=c.getOutputStream()){out.write(payload);}
            int status=c.getResponseCode();
            if(status!=200)return new Reply(status,null,"");
            ByteArrayOutputStream buf=new ByteArrayOutputStream();
            try(InputStream in=c.getInputStream()){
                byte[] part=new byte[8192]; int n;
                while((n=in.read(part))!=-1){
                    if(buf.size()+n>6*1024*1024)throw new Failure("会话内容过大，请在电脑查看。");
                    buf.write(part,0,n);
                }
            }
            JsonObject body=JsonParser.parseString(buf.toString("UTF-8")).getAsJsonObject();
            return new Reply(status,body,auth?"":remoteCookie(c.getHeaderFields()),buf.size());
        }finally{Arrays.fill(payload,(byte)0);c.disconnect();}
    }
    Stream feed(JsonArray frames,Consumer<JsonObject> receive,Runnable lost)throws IOException {
        String root=origin(state.endpoint);
        Map<String,String> headers=new HashMap<>();
        headers.put("Origin",root);headers.put("Cookie",state.cookie);
        headers.put("User-Agent","DSHReZVer2004/1.0 (Linux; Android; Mobile)");
        WebSocketClient ws=new WebSocketClient(URI.create("wss"+root.substring(5)+"/api/remote.mux"),
                new Draft_6455(Collections.emptyList(),8*1024*1024),headers,6500){
            public void onOpen(ServerHandshake response){for(JsonElement f:frames)send(f.toString());}
            public void onMessage(String raw){
                try{receive.accept(JsonParser.parseString(raw).getAsJsonObject());}
                catch(RuntimeException problem){lost.run();}
            }
            public void onClose(int code,String reason,boolean remote){lost.run();}
            public void onError(Exception error){lost.run();}
        };
        ws.setConnectionLostTimeout(24);
        return new Stream(){
            public void start(){ws.connect();}
            public void close(){ws.close();}
            public boolean isOpen(){return ws.isOpen();}
        };
    }
}
