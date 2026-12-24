package io.github.dshrezver2004.phone;
import com.google.gson.*;
import java.io.*;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import java.net.*;
import java.security.cert.Certificate;
import static io.github.dshrezver2004.phone.Smoke.check;
public class SpaceSmoke {
    static class Disk implements DeviceSpace.Storage{
        Gson gson=new Gson();String blob;
        public <T>T read(Class<T> type,T fallback){return blob==null?fallback:gson.fromJson(blob,type);}
        public void write(Object value){blob=gson.toJson(value);}
    }
    static final Map<String,Host.State> registry=new HashMap<>();
    static int calls;
    // A transport substitute: the actual Host serialization, identity binding
    // and network selection run against seven distinct synthetic addresses.
    static final class Endpoint extends HttpsURLConnection{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        Endpoint(URL url){super(url);}
        public void connect(){} public void disconnect(){} public boolean usingProxy(){return false;}
        public String getCipherSuite(){throw new AssertionError();}
        public Certificate[] getLocalCertificates(){return null;}
        public Certificate[] getServerCertificates(){return null;}
        public OutputStream getOutputStream(){return bytes;}
        public int getResponseCode(){return 200;}
        public InputStream getInputStream()throws IOException{
            Host.State expected=registry.get(url.getHost());
            check(expected!=null&&getRequestProperty("Authorization")==null&&expected.cookie.equals(getRequestProperty("Cookie")));
            JsonObject sent=JsonParser.parseString(bytes.toString("UTF-8")).getAsJsonObject();
            String op=Host.text(sent,"method");check(url.getPath().equals("/api/"+op));
            JsonObject body;
            if(op.equals("rez/mode")){
                check(Host.text(Host.child(Host.child(sent,"payload"),"args"),"action").equals("capabilities"));
                body=Host.obj("hostId",expected.hostId,"deviceId",expected.deviceId,"version",2,
                  "features",JsonParser.parseString(expected.takeover?"[\"takeover.device\"]":"[]"));
            }else if(op.equals("deviceHub/reportRecognition")){
                check(Host.text(Host.child(Host.child(sent,"payload"),"args"),"evidence").equals(expected.profile));body=Host.obj();
            }else{
                check(op.equals("session/list"));
                JsonArray list=new JsonArray();list.add(Host.obj("sessionId","same","testSource",expected.hostId));body=Host.obj("items",list);
            }
            calls++;
            return new ByteArrayInputStream(Host.obj("rpcId",Host.text(sent,"rpcId"),"result",Host.obj("ok",true,"value",body)).toString().getBytes("UTF-8"));
        }
    }
    static final Disk disk=new Disk();
    static int exits;
    static boolean offline;
    static DeviceSpace reboot(){
        return new DeviceSpace(disk,h->{
            exits++;if(offline)throw new java.net.SocketTimeoutException();
            h.state.lastRoom=h.state.lastGrant="";h.save();
        });
    }
    static void fake(Host.State s,int i){
        s.hostId=UUID.randomUUID().toString();s.deviceId=UUID.randomUUID().toString();
        s.sid="same";s.endpoint="https://peer"+i+".internal";
        s.cookie=UUID.randomUUID().toString();s.profile=UUID.randomUUID().toString();
        s.takeover=(i%2==0);s.protocol=2;
    }
    static String active(DeviceSpace d)throws IOException{
        for(DeviceSpace.Row row:d.rows(10000))if(row.active)return row.key;
        throw new AssertionError();
    }
    public static void main(String[] args)throws Exception{
        URL.setURLStreamHandlerFactory(s->"https".equals(s)?new URLStreamHandler(){
            protected URLConnection openConnection(URL u){return new Endpoint(u);}
        }:null);
        Host.State legacy=new Host.State();fake(legacy,0);
        JsonObject old=disk.gson.toJsonTree(legacy).getAsJsonObject();old.remove("deviceId");old.remove("creating");
        disk.write(old);DeviceSpace dir=reboot();
        final int count=7;
        Host first=dir.open();check(first.state.cookie.equals(legacy.cookie)&&first.state.sid.equals("same"));
        List<String> keys=new ArrayList<>();Set<String> routes=new HashSet<>();
        List<Host.State> originals=new ArrayList<>();
        for(int i=0;i<count;i++){
            if(i>0)dir.activate(null,false,false);
            Host h=dir.open();if(i>0)fake(h.state,i);
            if(i==2){
                h.state.request="pending-2";h.state.pendingHost=h.state.hostId;h.state.pendingSid=h.state.sid;h.state.pendingDevice=h.state.deviceId;
            }
            if(i==3){h.state.lastGrant=UUID.randomUUID().toString();h.state.lastRoom="same";offline=true;}
            if(i==4)offline=false;
            if(i==5){h.state.lastGrant=UUID.randomUUID().toString();h.state.lastRoom="same";}
            h.save();keys.add(active(dir));dir.rename(keys.get(i),"工作站 "+i);dir.observed(h.state.route(""),true,10000);
            check(routes.add(h.state.route(h.state.sid)));
            if(i==0){h.state.deviceId=legacy.deviceId;h.save();}
            registry.put(new URL(h.state.endpoint).getHost(),h.state);
            originals.add(h.state);
        }
        check(exits==2);
        for(int i=0;i<count;i++){
            String link=Pages.Budget.identity(originals.get(i));
            dir.rememberQuality(keys.get(i),link,50+i,0.12+i);
            dir.rememberQuality(keys.get(i),link+"wrong",999,99.0);
        }
        for(DeviceSpace.Row row:reboot().rows(10000)){
            int i=keys.indexOf(row.key);check(row.lastMs==50+i&&row.lastRate==0.12+i);
        }
        System.out.println("PASS previous presentation sample retained for 7 distinct host/device/path identities");
        check(dir.rows(10000).size()==count&&dir.rows(10000).get(3).unsettled);
        dir.activate(keys.get(0),false,false);
        try{first.save();throw new AssertionError();}catch(Host.Failure stale){}
        for(int i=count-1;i>=0;i--){
            dir=reboot();dir.activate(keys.get(i),false,false);Host now=dir.open();Host.State oldS=originals.get(i);
            now.identify();check(now.list().get(0).get("testSource").getAsString().equals(oldS.hostId));
            check(now.state.cookie.equals(oldS.cookie)&&now.state.hostId.equals(oldS.hostId)&&now.state.deviceId.equals(oldS.deviceId)&&now.state.profile.equals(oldS.profile));
            check(now.state.takeover==oldS.takeover&&now.state.sid.equals("same"));
            check(now.state.uncertain()==(i==2));
            check(dir.rows(10000).get(i).name.equals("工作站 "+i));
        }
        check(calls==count*3);
        dir.observed(dir.open().state.route(""),false,13000);
        check(dir.rows(13000).get(0).status.equals("离线"));
        dir.observed(dir.open().state.route(""),true,12000);
        check(dir.rows(13000).get(0).status.equals("离线"));
        check(dir.rows(13000).get(0).lastOnline==10000);
        System.out.println("PASS earlier availability result cannot replace more recent offline report");
        check(dir.rows(90000).get(0).status.equals("状态未知"));
        dir.pause();dir=reboot();check(dir.paused());
        dir.activate(keys.get(4),false,false);check(!dir.paused());
        try{dir.activate(keys.get(2),false,true);throw new AssertionError();}catch(Host.Failure expected){}
        dir.activate(keys.get(0),false,true);check(dir.rows(90000).size()==count-1);
        dir.activate(keys.get(1),true,false);check(!dir.open().state.paired()&&dir.open().state.endpoint.equals(originals.get(1).endpoint));
        Host repaired=dir.open();String previous=repaired.state.route("");
        Host.State impostor=new Host.State();
        impostor.deviceId=UUID.randomUUID().toString();impostor.hostId=UUID.randomUUID().toString();
        impostor.endpoint=repaired.state.endpoint;impostor.cookie="synthetic";
        try{dir.enroll(impostor,false,previous);throw new AssertionError();}catch(Host.Failure expected){}
        check(!reboot().open().state.paired());
        impostor.hostId=repaired.state.hostId;impostor.endpoint="lan://192.168.9.9";
        impostor.pin="abc";dir.enroll(impostor,false,previous);
        check(reboot().open().state.endpoint.equals(impostor.endpoint)&&reboot().open().state.hostId.equals(impostor.hostId));
        check(reboot().open().state.paired()&&reboot().open().state.sid.equals(repaired.state.sid));
        try{dir.enroll(impostor,true,previous);throw new AssertionError();}catch(Host.Failure expected){}
        System.out.println("PASS wrong-host credential refused and re-enrollment preserves selected session");
        System.out.println("PASS 7 hosts, one shared sid, legacy v1 upgrade, distinct device/Host tokens, pending receipt, timeout, stale callback, offline, pause, restart, switch, rename/remove/repair");
    }
}
