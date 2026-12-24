package io.github.dshrezver2004.phone;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;

/**
 * A projection of authenticated Host identities. Only one slot can send.
 * The storage adapter seals the entire directory atomically; no credentials
 * appear in Row. Slot identity is local, stable even before first pairing.
 */
final class DeviceSpace {
    interface Storage {
        <T>T read(Class<T> type,T fallback)throws IOException;
        void write(Object value)throws IOException;
    }
    interface Release {void release(Host peer)throws IOException;}
    static final class Sample {
        long ms;
        double rate;
        Sample(long ms,double rate){this.ms=ms;this.rate=rate;}
        Sample(){}
    }
    static final class Slot {
        String name="";
        final ArrayList<String[]> unresolved=new ArrayList<>();
        long lastOnline,observed,revision;
        // Presentation snapshot only. Never used for path selection or authentication.
        LinkedHashMap<String,Sample> quality=new LinkedHashMap<>();
        boolean online;
        Host.State state=new Host.State();
    }
    static final class Book {
        boolean paused;
        // Separate random identifier per installation/Host, retained across
        // pairing renewal. Sealed, never sent to another computer or exported.
        LinkedHashMap<String,String> installations=new LinkedHashMap<>();
        int format=2;
        String active="";
        long generation;
        LinkedHashMap<String,Slot> entries=new LinkedHashMap<>();
        String add(){String k=UUID.randomUUID().toString();entries.put(k,new Slot());return k;}
    }
    static final class Row {
        final String key,name,endpoint,status,link;
        final long lastMs;
        final double lastRate;
        final String[] paths;
        final boolean local;
        final long lastOnline;
        final boolean active,paired,unsettled;
        Row(String key,Slot s,Book b,long now){
            this.key=key;name=s.name.isEmpty()?s.state.hostName:s.name;endpoint=s.state.endpoint;lastOnline=s.lastOnline;active=b.active.equals(key);
            link=Pages.Budget.identity(s.state);
            Sample previous=s.quality.get(link);
            lastMs=previous==null?0:previous.ms;
            lastRate=previous==null?0:previous.rate;
            LinkedHashSet<String> available=new LinkedHashSet<>();
            for(String x:s.state.links)if(!x.startsWith("relay://"))available.add(x);
            if(!s.state.relay.isEmpty())available.add(s.state.relay);
            paths=available.toArray(new String[0]);
            local=!s.state.pin.isEmpty()&&Nearby.local(endpoint);
            paired=s.state.paired();unsettled=unsettled(s.state);
            status=!paired?"未连接":active&&b.paused?"已断开":active&&s.online&&now>=s.observed&&now-s.observed<=60000?"已连接":(s.observed==0||now<s.observed||now-s.observed>60000)?"状态未知":s.online?"在线":"离线";
        }
    }
    private final Storage storage;
    private final Release release;
    private final Gson codec=new Gson();
    DeviceSpace(Storage storage,Release release){this.storage=storage;this.release=release;}
    private Book load()throws IOException{
        JsonObject doc=storage.read(JsonObject.class,new JsonObject());
        if(!doc.has("format")){
            if(doc.size()>0&&!doc.has("endpoint"))throw new Host.Failure("设备记录无法识别，已保留原数据。");
            Book first=new Book();first.active=first.add();
            first.entries.get(first.active).state=codec.fromJson(doc,Host.State.class);
            storage.write(first);return first;
        }
        Book b=codec.fromJson(doc,Book.class);
        if(b.format!=2||b.entries==null||b.entries.get(b.active)==null)
            throw new Host.Failure("设备空间版本不兼容。");
        return b;
    }
    private static boolean unsettled(Host.State s){
        return s.uncertain()||!s.creating.isEmpty()||!s.change.isEmpty()||!s.lastGrant.isEmpty();
    }
    private static Slot get(Book b,String key)throws IOException{
        Slot s=b.entries.get(key);
        if(s==null)throw new Host.Failure("设备列表已变化。");
        return s;
    }
    private static void unique(Book b,String key,Host.State s)throws IOException{
        for(Map.Entry<String,Slot> e:b.entries.entrySet()){
            if(e.getKey().equals(key))continue;
            Host.State other=e.getValue().state;
            // Two computers can swap DHCP addresses. Keep the previous address
            // as a hint, never as a substitute for the two pinned identities.
            boolean sameAddress=!s.endpoint.isEmpty()&&s.endpoint.equals(other.endpoint);
            boolean distinctLan=sameAddress&&s.endpoint.startsWith("lan://")&&
                !s.hostId.isEmpty()&&!other.hostId.isEmpty()&&!s.hostId.equals(other.hostId)&&
                !s.pin.equals(other.pin)&&s.pin.matches("[0-9a-f]{64}")&&other.pin.matches("[0-9a-f]{64}");
            if((sameAddress&&!distinctLan)||(!s.hostId.isEmpty()&&s.hostId.equals(other.hostId)))
                throw new Host.Failure("设备已存在，请从设备空间直接连接。");
        }
    }
    synchronized List<Row> rows(long now)throws IOException{
        return rows(load(),now);
    }
    // A credential probe may hold the update lock while RFCOMM dials.
    // Render only the last sealed snapshot, without migrating or writing it.
    List<Row> savedRows(long now)throws IOException{
        Book b=storage.read(Book.class,null);
        if(b==null||b.format!=2||b.entries==null)return Collections.emptyList();
        return rows(b,now);
    }
    private static List<Row> rows(Book b,long now){
        List<Row> out=new ArrayList<>();
        for(Map.Entry<String,Slot> e:b.entries.entrySet())
            if(!e.getValue().state.endpoint.isEmpty())out.add(new Row(e.getKey(),e.getValue(),b,now));
        return out;
    }
    // Do not switch away from an active conversation when opening or cancelling the address form.
    synchronized String trustedPin(String endpoint,String presented)throws IOException{
        String known="";
        for(Slot slot:load().entries.values()){
            Host.State s=slot.state;
            if(!s.pin.isEmpty()&&(s.endpoint.equals(endpoint)||s.links.contains(endpoint))){
                if(!known.isEmpty()&&!known.equals(s.pin)){known="";break;}
                known=s.pin;
            }
        }
        if(presented.isEmpty())return known;
        for(Slot slot:load().entries.values())if(presented.equals(slot.state.pin))return presented;
        return "";
    }
    synchronized Host.State reuse(String endpoint,String pin,String previousRoute)throws IOException{
        if(pin.isEmpty()&&Nearby.local(endpoint))return null;
        Book b=load();Slot prior=get(b,b.active);
        if(!prior.state.route("").equals(previousRoute))throw new Host.Failure("设备已切换。");
        for(Map.Entry<String,Slot> item:b.entries.entrySet()){
            Slot slot=item.getValue();
            if(!slot.state.paired()||!pin.equals(slot.state.pin)||pin.isEmpty()&&!endpoint.equals(slot.state.endpoint))continue;
            if(unsettled(prior.state)&&prior!=slot)throw new Host.Failure("请先核对当前设备的待处理操作。");
            if(!slot.state.lastGrant.isEmpty())throw new Host.Failure("请先核对会话设置。");
            Host h=new Host(slot.state,ignored->{});
            try{if(endpoint.equals(slot.state.endpoint))h.identify();else h.probePath(endpoint);}
            catch(Host.Failure error){
                if(!error.unauthorized)throw error;
                slot.revision++;slot.online=false;storage.write(b);return null;
            }
            return slot.state;
        }
        return null;
    }
    synchronized void enroll(Host.State verified,boolean adding,String previousRoute)throws IOException{
        Book b=load();Slot previous=get(b,b.active);
        if(!previous.state.route("").equals(previousRoute))throw new Host.Failure("当前设备已变化。");
        if(adding||previous.state.paired()){
            // Keep the original device grant and pending receipts when an
            // already known computer is discovered on a new pinned carrier.
            String same=null;
            for(Map.Entry<String,Slot> pair:b.entries.entrySet()){
                Host.State old=pair.getValue().state;
                if(old.hostId.isEmpty()||!old.hostId.equals(verified.hostId))continue;
                if(!old.pin.equals(verified.pin)||old.pin.isEmpty()&&!old.endpoint.equals(verified.endpoint))throw new Host.Failure("请从设备空间连接原电脑。");
                same=pair.getKey();break;
            }
            if(same==null)unique(b,"",verified);
            if(!previous.state.lastGrant.isEmpty()){
                release.release(open());b=load();
            }
            if(same!=null){
                Slot current=get(b,same);
                if(current.state.paired()){
                    Host peer=new Host(current.state,s->{});
                    if(!current.state.deviceId.equals(verified.deviceId))
                        throw new Host.Failure("设备凭据已更改，请重新连接。");
                    if(!current.state.endpoint.equals(verified.endpoint))peer.selectPath(verified.endpoint);
                    b.active=same;b.paused=false;b.generation++;current.revision++;storage.write(b);return;
                }
                b.active=same;
            }else b.active=b.add();
        }
        Slot target=get(b,b.active);
        new Host(target.state,s->{}).enroll(verified);
        unique(b,b.active,target.state);
        target.revision++;b.paused=false;b.generation++;storage.write(b);
    }
    // An address change never accepts a new fingerprint or a new principal.
    // Keep the original selection on failed probes and do not resend an operation.
    synchronized String reroute(String key,String input)throws IOException{
        Book book=load();Slot slot=get(book,key);Host.State s=slot.state;
        if(!key.equals(book.active))throw new Host.Failure("当前设备已变化。");
        try{
            Host h=new Host(s,x->{});
            h.selectPath(input==null?h.quickest():input);
        }
        catch(Host.Failure denied){
            // A revoked token must stay revoked even when probing a different path.
            if(denied.unauthorized&&!s.paired()){
                slot.revision++;slot.online=false;storage.write(book);
            }
            throw denied;
        }
        unique(book,key,s);
        slot.revision++;book.generation++;book.paused=false;
        slot.observed=slot.lastOnline=System.currentTimeMillis();slot.online=true;
        storage.write(book);return s.endpoint;
    }
    synchronized boolean paused()throws IOException{return load().paused;}
    synchronized boolean pause()throws IOException{
        Host h=open();boolean done=true;
        if(!h.state.lastGrant.isEmpty())try{release.release(h);}catch(IOException e){done=false;}
        Book b=load();b.paused=true;b.generation++;storage.write(b);return done;
    }
    String phoneLabel="";
    private synchronized JsonObject installation(String host)throws IOException{
        Book b=load();
        String key=b.installations.get(host);
        if(key==null){
            key=UUID.randomUUID().toString();b.installations.put(host,key);storage.write(b);
        }
        return Host.obj("action","installation","instance",key,"label",phoneLabel);
    }
    synchronized Host open()throws IOException{
        final Book b=load();final Slot owner=get(b,b.active);
        Host result=new Host(owner.state,s->{
            synchronized(DeviceSpace.this){
                Book now=load();Slot current=get(now,b.active);
                if(!b.active.equals(now.active)||now.generation!=b.generation||current.revision!=owner.revision)
                    throw new Host.Failure("设备已切换，已忽略旧回执。");
                unique(now,b.active,s);current.state=s;current.revision++;
                storage.write(now);owner.revision=current.revision;
            }
        });
        if(!phoneLabel.isEmpty())result.installation=this::installation;
        return result;
    }
    synchronized void rememberQuality(String key,String link,long ms,double rate)throws IOException{
        if(ms<=0||!Double.isFinite(rate)||rate<=0)return;
        Book b=load();Slot s=b.entries.get(key);
        if(s==null||!s.state.paired()||!link.equals(Pages.Budget.identity(s.state)))return;
        Sample old=s.quality.get(link);
        if(old!=null&&ms==old.ms&&rate==old.rate)return;
        s.quality.remove(link);s.quality.put(link,new Sample(ms,rate));
        while(s.quality.size()>12)s.quality.remove(s.quality.keySet().iterator().next());
        storage.write(b);
    }
    synchronized void observed(String route,boolean online,long now)throws IOException{
        Book b=load();Slot s=get(b,b.active);
        if(!s.state.route("").equals(route)||!s.state.paired())return;
        if(now<s.observed||s.observed!=0&&s.online==online&&now-s.observed<30000)return;
        s.online=online;s.observed=now;if(online)s.lastOnline=now;storage.write(b);
    }
    synchronized void rememberNames(java.util.function.Function<String,String> source)throws IOException{
        Book b=load();boolean changed=false;
        for(Slot slot:b.entries.values())if(slot.name.isEmpty()&&slot.state.hostName.isEmpty()&&slot.state.paired()){
            String name=source.apply(slot.state.endpoint);
            if(!name.isEmpty()){slot.state.hostName=name;changed=true;}
        }
        if(changed)storage.write(b);
    }
    synchronized void rename(String key,String name)throws IOException{
        String clean=name.trim();
        if(clean.isEmpty()||clean.length()>48||clean.matches(".*[\\p{Cc}\\p{Cf}].*")||clean.indexOf('\n')>=0)
            throw new Host.Failure("请输入 1 到 48 个可见字符。");
        Book b=load();get(b,key).name=clean;storage.write(b);
    }
    // No command, prompt or settings mutation is replayed here. When the
    // previous device is offline, its unsent exit stays bound to that device.
    synchronized boolean activate(String key,boolean repair,boolean remove)throws IOException{
        Book b=load();
        if(key!=null)get(b,key);
        if(remove&&key!=null&&!b.active.equals(key)){
            if(unsettled(get(b,key).state))throw new Host.Failure("请先核对这台设备未确认的操作。");
            b.entries.remove(key);storage.write(b);return true;
        }
        boolean released=true;
        Host old=open();
        if(!old.state.lastGrant.isEmpty()){
            try{release.release(old);}catch(IOException failure){released=false;}
            b=load();
        }
        if(key==null){
            for(Map.Entry<String,Slot> e:b.entries.entrySet())
                if(e.getValue().state.endpoint.isEmpty()){key=e.getKey();break;}
            if(key==null)key=b.add();
        }
        Slot slot=get(b,key);
        if((repair||remove)&&unsettled(slot.state)){
            Host.State s=slot.state;
            // Explicit repair only. Keep the previous identity and request ids
            // in a sealed, non-routable ledger. No credentials or retry payloads.
            if(!repair||s.paired())throw new Host.Failure("请先核对这台设备未确认的操作。");
            slot.unresolved.add(new String[]{s.hostId,s.deviceId,s.pendingSid,s.request,s.lastRoom,s.change,s.creating});
        }
        if(repair){
            Host.State next=new Host.State();next.hostId=slot.state.hostId;next.endpoint=slot.state.endpoint;
            next.hostName=slot.state.hostName;next.pin=slot.state.pin;next.links.addAll(slot.state.links);next.sid=slot.state.sid;slot.state=next;slot.observed=0;slot.online=false;
        }
        if(remove){
            b.entries.remove(key);
            key=b.entries.isEmpty()?b.add():b.entries.keySet().iterator().next();
        }
        // A previous online observation cannot prove that the new connection is live.
        Slot current=get(b,key);current.observed=0;current.online=false;
        b.active=key;b.paused=false;b.generation++;storage.write(b);return released;
    }
}
