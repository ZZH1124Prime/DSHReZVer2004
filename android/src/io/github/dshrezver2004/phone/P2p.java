package io.github.dshrezver2004.phone;

import com.google.gson.*;
import java.io.*;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.*;
import static io.github.dshrezver2004.phone.Host.*;

/** A paired carrier only. Routes and the per-device secret are inside the
 * existing sealed DeviceSpace; no tokens, provider settings or prompts here. */
final class P2p implements Nearby.Carrier {
    static final String PREFIX="p2p://";
    static volatile Runnable initialize=()->{};
    static final class Route {
        byte[] seed;
        String server="",relay="",client="";
        List<String> addresses=new ArrayList<>();
        boolean ready(){return !client.isEmpty()&&!server.isEmpty()&&seed!=null&&seed.length==32;}
        String endpoint(){return PREFIX+server;}
    }
    private static boolean key(String s){return s!=null&&s.matches("[a-f0-9]{64}");}
    public String normalize(String name)throws Failure{
        if(!key(name))throw new Failure("请先从已连接电脑同步直连信息。");
        return name;
    }
    public boolean requiresPin(){return true;}
    public Socket dial(String name,String pin)throws IOException{throw new IOException("Not enrolled");}
    private static boolean address(String value){
        int i=value.lastIndexOf(':');
        if(i<1||!value.substring(i+1).matches("[1-9][0-9]{0,4}")||Integer.parseInt(value.substring(i+1))>65535)return false;
        try{return Nearby.endpoint("lan://"+value.substring(0,i)).equals("lan://"+value.substring(0,i));}
        catch(IOException invalid){return false;}
    }
    static void sync(Host h,JsonObject caps)throws IOException{
        State state=h.state;
        if(!state.paired()||state.pin.isEmpty()||state.deviceId.isEmpty())return;
        JsonObject offer=child(caps,"p2p");
        if(!caps.getAsJsonArray("features").contains(new JsonPrimitive("p2p-v1"))||!offer.has("addresses")){
            if(state.links.removeIf(x->x.startsWith(PREFIX)))h.save();
            return;
        }
        String server=text(offer,"server"),client=text(offer,"client"),relay=text(offer,"relay");
        if(!key(server)||(!relay.isEmpty()&&!Nearby.validRelay(relay))||!offer.get("addresses").isJsonArray())return;
        Route r=new Route(),prev=state.quic;
        if(prev!=null&&!prev.server.isEmpty()&&!prev.server.equals(server))return;
        for(JsonElement item:offer.getAsJsonArray("addresses")){
            if(r.addresses.size()>=4||!item.isJsonPrimitive()||!address(item.getAsString()))return;
            r.addresses.add(item.getAsString());
        }
        if(r.addresses.isEmpty()&&relay.isEmpty())return;
        r.server=server;r.relay=relay;
        if(prev!=null&&prev.seed!=null)r.seed=prev.seed;
        else{
            if(!client.isEmpty())return;
            r.seed=new byte[32];new SecureRandom().nextBytes(r.seed);
        }
        try{
            if(prev!=null&&prev.ready()&&prev.client.equals(client))r.client=client;
            else{
                initialize.run();
                r.client=IrohTransport.publicId(r.seed);
                if(!client.isEmpty()&&!client.equals(r.client))return;
                if(client.isEmpty()){
                    // Persist before the idempotent enrollment. A lost reply
                    // cannot require a fresh key or a password reset.
                    state.quic=r;h.save();
                    JsonObject done=h.rpc("rez/mode",obj("action","p2p-bind","server",server,"client",r.client));
                    if(!server.equals(text(done,"server"))||!r.client.equals(text(done,"client")))return;
                }
            }
        }catch(LinkageError|RuntimeException unsupported){return;}
        // Learn the physical LAN from this authenticated Host even if the
        // initial enrollment was by Bluetooth. Never infer trust from mDNS.
        boolean changed=prev==null||!r.relay.equals(prev.relay)||!r.addresses.equals(prev.addresses)||!r.client.equals(prev.client);
        state.quic=r;changed|=state.links.add(r.endpoint());
        for(String address:r.addresses){
            String lan="lan://"+address.substring(0,address.indexOf(':'));
            if(!lan.equals(state.endpoint))changed|=state.links.add(lan);
        }
        while(state.links.size()>12){
            String stale=null;
            for(String a:state.links)if(a.startsWith("lan://")&&!a.equals(state.endpoint)){stale=a;break;}
            if(stale==null)break;
            state.links.remove(stale);
        }
        if(changed)h.save();
    }
    // The test carrier substitutes only loopback candidates, never authentication.
    interface Connector {void connect(IrohTransport wire,Route r)throws IOException;}
    static volatile Connector connect=(w,r)->w.connect(r.seed,r.server,r.addresses,r.relay,false);
    public Socket dial(String name,String pin,Route route)throws IOException{
        if(route==null||!route.ready()||!name.equals(route.server)||!key(pin)
          ||!route.relay.isEmpty()&&!Nearby.validRelay(route.relay))throw new IOException("Invalid binding");
        for(String a:route.addresses)if(!address(a))throw new IOException("Invalid route");
        long attempt=Nearby.currentAttempt();
        try{
            initialize.run();
            IrohTransport wire=new IrohTransport();
            Nearby.watchOpening(wire,attempt);
            boolean handed=false;
            try{
                connect.connect(wire,route);
                Socket s=Duplex.wrap(wire,new InputStream(){
                    public int read(byte[] b,int off,int len)throws IOException{
                        if(len==0)return 0;
                        byte[] bytes=wire.receive(len);
                        if(bytes.length==0)return -1;
                        System.arraycopy(bytes,0,b,off,bytes.length);return bytes.length;
                    }
                    public int read()throws IOException{byte[] b=new byte[1];return read(b,0,1)<0?-1:b[0]&255;}
                },new OutputStream(){
                    public void write(byte[] b,int off,int len)throws IOException{wire.send(Arrays.copyOfRange(b,off,off+len));}
                    public void write(int b)throws IOException{wire.send(new byte[]{(byte)b});}
                });
                handed=true;return s;
            }finally{Nearby.endOpening(wire);if(!handed)wire.close();}
        }catch(LinkageError|RuntimeException e){throw new IOException("P2P unavailable");}
    }
}
