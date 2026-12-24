package io.github.dshrezver2004.phone;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** rc.4 Web RPC for the owner's private-entry with password-v1 enrollment. No host token or model credentials. */
final class Host {
    static final int RECONNECT_LIMIT=3;
    static final class Failure extends IOException {
        final boolean unauthorized;
        Failure(String s) { this(s,false); }
        Failure(String s,boolean auth) { super(s); unauthorized=auth; }
    }
    static JsonObject obj(Object... pairs) {
        JsonObject o=new JsonObject();
        for(int i=0;i<pairs.length;i+=2) {
            String k=(String)pairs[i]; Object v=pairs[i+1];
            if(v instanceof Number)o.addProperty(k,(Number)v);
            else if(v instanceof String)o.addProperty(k,(String)v);
            else if(v instanceof Boolean)o.addProperty(k,(Boolean)v);
            else o.add(k,(JsonElement)v);
        }
        return o;
    }
    static String text(JsonObject o,String key) {
        JsonElement x=o.get(key);
        return x!=null&&x.isJsonPrimitive()&&x.getAsJsonPrimitive().isString()?x.getAsString():"";
    }
    static boolean flag(JsonObject o,String key,boolean value) {
        JsonElement x=o.get(key);
        return x!=null&&x.isJsonPrimitive()&&x.getAsJsonPrimitive().isBoolean()&&x.getAsBoolean()==value;
    }
    static JsonObject child(JsonObject o,String key) {
        JsonElement x=o.get(key);
        return x!=null&&x.isJsonObject()?x.getAsJsonObject():new JsonObject();
    }
    static boolean empty(JsonObject o,String key) {
        return o.has(key)&&o.get(key).isJsonArray()&&o.getAsJsonArray(key).size()==0;
    }
    static String origin(String input) throws Failure {
        try {
            if(Nearby.local(input.trim()))return Nearby.endpoint(input.trim());
            URI u=new URI(input.trim());
            String h=u.getHost();
            if(h==null||!"https".equals(u.getScheme())||u.getRawUserInfo()!=null||
                u.getRawFragment()!=null||u.getRawQuery()!=null||!(u.getRawPath().isEmpty()||u.getRawPath().equals("/"))||
                u.getPort()==0||u.getPort()>65535||u.getRawAuthority().endsWith(":")||h.contains("%"))throw new IllegalArgumentException();
            boolean ok=h.matches("([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?[.])+(?:internal|home[.]arpa|ts[.]net)");
            if(h.matches("[0-9]+(?:[.][0-9]+){3}")) {
                int[] v=new int[4]; int i=0;
                for(String part:h.split("[.]")){
                    int n=Integer.parseInt(part);
                    if(n>255||!Integer.toString(n).equals(part))throw new IllegalArgumentException();
                    v[i++]=n;
                }
                ok=v[0]==10||(v[0]==172&&v[1]>=16&&v[1]<=31)||(v[0]==192&&v[1]==168)||(v[0]==100&&v[1]>=64&&v[1]<=127);
            } else if(h.startsWith("[")&&h.endsWith("]")){
                byte[] b=InetAddress.getByName(h).getAddress();
                ok=b.length==16&&(b[0]&254)==252;
            }
            if(ok)return "https://"+u.getRawAuthority();
        } catch(Exception ignored) { /* Do not echo pasted input. */ }
        throw new Failure("请输入已授权的私有 HTTPS 根地址，不包含密钥、路径或参数。");
    }
    static final class State {
        String pin="",relay="",hostName="";
        P2p.Route quic;
        LinkedHashSet<String> links=new LinkedHashSet<>();
        String deviceId="",pendingDevice="",changeDevice="";
        String hostId="",pendingHost="",changeHost="";
        int protocol=1;
        boolean qualityV1,takeover,create,historyV1,workspaceV1,providersV1,attachmentsV1,summaryV1,searchV1,completionV1;
        String workspace="";
        String creating="",fresh="";
        String route(String room){return hostId+"#"+deviceId+"#"+room;}
        void bind(String current)throws Failure{
            if(!hostId.isEmpty()&&!hostId.equals(current)&&!hostId.startsWith("legacy-"))
                throw new Failure("主机身份已变化，请核实原设备。");
            hostId=current;
            if(uncertain()&&(pendingHost.isEmpty()||pendingHost.startsWith("legacy-")))pendingHost=current;
            if(!change.isEmpty()&&changeHost.isEmpty())changeHost=current;
        }
        String lastGrant="",lastRoom="",change="",lastOutcome="";
        String profile="",endpoint="",cookie="",sid="",request="",pendingSid="",ticketId="",secret="",code="";
        long expires=0,interval=2200;
        void clearTicket(){ticketId=secret=code="";expires=0;}
        void acknowledge(){request=pendingSid=pendingHost=pendingDevice="";}
        boolean uncertain(){return !request.isEmpty();}
        boolean paired(){return !cookie.isEmpty();}
        // An asynchronous page read cannot invalidate the active session on a late 401.
        State reader(){
            State copy=new State();
            copy.endpoint=endpoint;copy.hostId=hostId;copy.sid=sid;copy.deviceId=deviceId;
            copy.pin=pin;copy.cookie=cookie;copy.profile=profile;copy.relay=relay;copy.quic=quic;
            copy.protocol=protocol;copy.historyV1=historyV1;copy.summaryV1=summaryV1;copy.searchV1=searchV1;copy.completionV1=completionV1;
            return copy;
        }
    }
    interface Store { void persist(State s) throws IOException; }
    interface Installation {JsonObject details(String host)throws IOException;}
    Installation installation;
    final State state;
    String ticket="";
    private final Store store;
    Host(State s,Store store){state=s;this.store=store;}
    void save() throws IOException {store.persist(state);}
    private JsonObject post(String route,JsonObject packet,boolean auth) throws IOException {
        if(auth&&!state.paired())throw new Failure("请先连接。");
        Pages.Budget budget=Pages.Budget.of(state);
        long start=System.nanoTime();budget.begin();
        Transport.Reply response=null;
        try{response=Transport.forState(state).post(route,packet,auth);}
        finally{budget.end(start,response==null||response.status!=200?0:response.units);}
        int status=response.status;
        if(auth&&(status==401||status==403)){
            state.cookie="";state.takeover=state.create=false;
            if(state.change.isEmpty())state.lastGrant=state.lastRoom="";
            save();
            throw new Failure("连接已失效，请重新输入连接密码。",true);
        }
        if(status==404&&"/api/rez/mode".equals(route))return obj("legacy",true);
        if(!auth&&status==409)throw new Failure("电脑尚未设置连接密码。");
        if(!auth&&status==403)throw new Failure("连接密码错误或已过期。");
        if(!auth&&(status==400||status==404))throw new Failure("电脑不支持连接密码，请更新电脑端。");
        if(status==429)throw new Failure("请求过于频繁，请稍后再试。");
        if(status==408||status==504)throw new Failure("私有入口超时。请稍后查看原会话。");
        if(status>=500)throw new Failure("私有入口暂时不可用 · HTTP "+status+"。请稍后再试。");
        if(status!=200)throw new Failure("私有入口返回 HTTP "+status+"，请检查地址和授权。");
        JsonObject body=response.body;
        if(!auth&&route.equals("/pairing/status")&&"completed".equals(text(body,"status"))){
            String issued=response.cookie;
            if(issued.isEmpty())throw new Failure("授权尚未完成。");
            state.cookie=issued;
        }
        return body;
    }
    // The password is never a State field. Verify the retained host identity before sending it.
    static State authenticate(String input,char[] secret,String expectedHost)throws IOException{
        return authenticate(input,secret,expectedHost,"");
    }
    static State authenticate(String input,char[] secret,String expectedHost,String pin)throws IOException{
        try{
            State next=new State();next.endpoint=origin(input);next.pin=pin;next.links.add(next.endpoint);
            Host isolated=new Host(next,s->{});
            JsonObject hello=isolated.post("/pairing/request",obj("method","password-v1"),false);
            if(!"challenge".equals(text(hello,"status"))||!"password-v1".equals(text(hello,"method")))
                throw new Failure("电脑不支持连接密码，请更新电脑端。");
            String host=UUID.fromString(text(hello,"hostId")).toString();
            if(!expectedHost.isEmpty()&&!expectedHost.startsWith("legacy-")&&!host.equals(expectedHost))
                throw new Failure("主机身份已变化，请核实原设备。");
            String nonce=UUID.fromString(text(hello,"challenge")).toString();
            JsonObject body=obj("method","password-v1","hostId",host,"challenge",nonce,"password",new String(secret));
            JsonObject result;
            try{result=isolated.post("/pairing/status",body,false);}
            finally{body.remove("password");}
            if(!host.equals(text(result,"hostId"))||!next.paired()||!"completed".equals(text(result,"status")))
                throw new Failure("连接未完成。");
            next.hostId=host;next.deviceId=UUID.fromString(text(result,"deviceId")).toString();
            return next;
        }catch(IllegalArgumentException e){throw new Failure("电脑身份信息无效。");}
        finally{Arrays.fill(secret,(char)0);}
    }
    void enroll(State verified)throws IOException{
        if(!verified.paired()||verified.deviceId.isEmpty()||verified.hostId.isEmpty()||state.paired()||
           (!state.endpoint.isEmpty()&&!state.endpoint.equals(verified.endpoint)&&!state.hostId.isEmpty()&&
                (state.hostId.startsWith("legacy-")||!state.hostId.equals(verified.hostId))))
            throw new Failure("设备状态已变化，请核实设备。");
        state.bind(verified.hostId);
        if(!state.pin.isEmpty()&&!verified.pin.isEmpty()&&!state.pin.equals(verified.pin))
            throw new Failure("连接指纹已变化，请核实电脑身份。");
        if(!Nearby.local(verified.endpoint))state.links.clear();
        if(!verified.hostName.isEmpty())state.hostName=verified.hostName;
        state.quic=null;state.links.removeIf(a->a.startsWith(P2p.PREFIX));
        state.pin=verified.pin;
        state.links.addAll(verified.links);state.links.add(verified.endpoint);
        state.endpoint=verified.endpoint;state.deviceId=verified.deviceId;state.cookie=verified.cookie;
        state.clearTicket();state.create=state.takeover=false;
        // Keep unresolved receipts bound to the previous identity. Never replay them after rotation.
        state.lastGrant=state.lastRoom="";
        save();
    }
    void connect(String input,char[] secret)throws IOException{enroll(authenticate(input,secret,state.hostId));}
    // Read-only recovery: never retry an application command. Only a transport
    // failure can select a previously authenticated path for this same device.
    boolean reconnect(int step)throws IOException{
        try{identify();return false;}
        catch(Nearby.Unavailable offline){alternate(offline,step,false);return true;}
    }
    // Only called by the ordinary-mode receipt/lease cleanup path. Never transfers
    // an active controller or reissues apply, prompt, cancel or approval.
    void recoverExit(Nearby.Unavailable offline,int step)throws IOException{
        if(state.lastGrant.isEmpty())throw offline;
        alternate(offline,step,true);
    }
    private void alternate(Nearby.Unavailable offline,int step,boolean exit)throws IOException{
        if(!switchable(exit))throw offline;
        // One candidate per carrier before any historical LAN addresses.
        // Three obsolete DHCP addresses must not starve the other carriers.
        Map<String,String> latest=new LinkedHashMap<>();
        ArrayList<String> recent=new ArrayList<>(state.links);Collections.reverse(recent);
        for(String a:recent)if(!a.equals(state.endpoint)&&Nearby.local(a)&&
            (!a.startsWith("relay://")||a.equals(state.relay)))latest.putIfAbsent(a.split(":",2)[0],a);
        if(!state.relay.isEmpty()&&!state.relay.equals(state.endpoint))latest.putIfAbsent("relay",state.relay);
        List<String> paths=new ArrayList<>(latest.values());
        if(paths.isEmpty())throw offline;
        selectPath(paths.get(Math.floorMod(step,paths.size())),exit);
    }
    private boolean switchable(boolean exit){
        return state.paired()&&!state.pin.isEmpty()&&Nearby.local(state.endpoint)&&
                (exit||state.lastGrant.isEmpty()&&state.change.isEmpty())&&ticket.isEmpty()&&!state.deviceId.isEmpty();
    }
    // Only explicit path comparison probes alternate addresses. All candidates
    // must have the same stored certificate, Host and credential. Never replay a command.
    String quickest()throws IOException{
        if(!switchable(false)||state.uncertain()||!state.creating.isEmpty())
            throw new Failure("请先核对当前会话。");
        LinkedHashSet<String> routes=new LinkedHashSet<>();
        routes.add(state.endpoint);
        List<String> saved=new ArrayList<>(state.links);Collections.reverse(saved);
        if(!state.relay.isEmpty())routes.add(state.relay);
        Set<String> types=new HashSet<>();
        for(String route:saved)if(Nearby.local(route)&&!route.startsWith("relay://")&&
             types.add(route.split(":",2)[0]))routes.add(route);
        String fastest=null;long best=Long.MAX_VALUE;
        for(String route:routes){
            State probe=new State();probe.quic=state.quic;probe.pin=state.pin;probe.endpoint=route;probe.cookie=state.cookie;
            Host reader=new Host(probe,x->{});
            try{
                JsonObject args=obj("action","capabilities");
                for(int i=0;i<2;i++){
                    long start=System.nanoTime();
                    JsonObject caps=reader.rpc("rez/mode",args);
                    long ns=System.nanoTime()-start;
                    if(!state.hostId.equals(text(caps,"hostId"))||!state.deviceId.equals(text(caps,"deviceId")))
                        throw new Failure("电脑身份已变化。");
                    if(i==1&&ns<best){best=ns;fastest=route;}
                }
            }catch(Nearby.Unavailable|Nearby.ReadTimeout lost){/* Another verified path may be usable. */}
            catch(Failure error){
                if(error.unauthorized){state.cookie="";state.takeover=state.create=false;save();}
                throw error;
            }finally{Nearby.keepOnly(state.endpoint);}
        }
        if(fastest==null)throw new Failure("没有可用通道。");
        return fastest;
    }
    void selectPath(String address)throws IOException{selectPath(address,false);}
    void probePath(String address)throws IOException{selectPath(address,false,true);}
    private void selectPath(String address,boolean exit)throws IOException{selectPath(address,exit,false);}
    private void selectPath(String address,boolean exit,boolean probeOnly)throws IOException{
        if(!switchable(exit))throw new Failure("请先核对未完成的操作。");
        address=Nearby.endpoint(address);
        if(address.startsWith("relay://")&&!address.equals(state.relay))throw new Failure("请先从已连接电脑同步中继地址。");
        State probe=new State();probe.quic=state.quic;
        probe.pin=state.pin;probe.hostId=state.hostId;probe.deviceId=state.deviceId;probe.sid=state.sid;
        probe.endpoint=address;probe.cookie=state.cookie;probe.profile=state.profile;
        try{new Host(probe,x->{}).identify();}
        catch(Failure refusal){
            if(refusal.unauthorized){
                state.cookie="";state.takeover=state.create=false;save();
            }
            throw refusal;
        }
        if(!probe.route(probe.sid).equals(state.route(state.sid))||probe.protocol!=2||
                address.startsWith("relay://")&&!address.equals(probe.relay))throw new Failure("设备身份或连接信息已变化。");
        String old=state.endpoint;
        state.links.remove(old);state.links.add(old);state.links.remove(address);state.links.add(address);
        while(state.links.size()>12)state.links.remove(state.links.iterator().next());
        if(!probe.hostName.isEmpty())state.hostName=probe.hostName;
        state.endpoint=address;state.profile=probe.profile;state.relay=probe.relay;
        state.qualityV1=probe.qualityV1;state.create=probe.create;state.takeover=probe.takeover;state.protocol=probe.protocol;state.historyV1=probe.historyV1;state.workspaceV1=probe.workspaceV1;state.providersV1=probe.providersV1;state.attachmentsV1=probe.attachmentsV1;state.summaryV1=probe.summaryV1;state.searchV1=probe.searchV1;state.completionV1=probe.completionV1;
        try{save();}catch(IOException failed){state.endpoint=old;throw failed;}
        if(!probeOnly)Nearby.keepOnly(address);
    }
    void identify() throws IOException {
        JsonObject caps=rpc("rez/mode",obj("action","capabilities"));
        state.historyV1=state.workspaceV1=state.attachmentsV1=state.summaryV1=state.completionV1=state.searchV1=false;
        if(flag(caps,"legacy",true)){
            state.bind("legacy-"+UUID.nameUUIDFromBytes(state.endpoint.getBytes(StandardCharsets.UTF_8)));state.takeover=state.create=false;
        }else{
            String authority=UUID.fromString(text(caps,"hostId")).toString();
            state.bind(authority);
            String name=text(caps,"hostName").trim();
            if(!name.isEmpty()&&name.length()<=64&&!name.matches("(?s).*[\\p{Cc}\\p{Cf}].*"))state.hostName=name;
            String relay=text(caps,"relay");
            state.relay=!state.pin.isEmpty()&&Nearby.validRelay(relay)?"relay://"+relay.substring(8):"";
            state.protocol=caps.get("version").getAsInt();
            state.qualityV1=state.protocol==2&&caps.getAsJsonArray("features").contains(new JsonPrimitive("quality-v1"));
            state.historyV1=state.protocol==2&&caps.getAsJsonArray("features").contains(new JsonPrimitive("history-v1"));
            state.providersV1=state.protocol==2&&caps.getAsJsonArray("features").contains(new JsonPrimitive("providers-v1"));
            state.completionV1=state.protocol==2&&caps.getAsJsonArray("features").contains(new JsonPrimitive("completion-v1"));
            state.summaryV1=state.protocol==2&&caps.getAsJsonArray("features").contains(new JsonPrimitive("summary-v1"));
            state.searchV1=state.protocol==2&&caps.getAsJsonArray("features").contains(new JsonPrimitive("search-v1"));
            state.attachmentsV1=state.protocol==2&&caps.getAsJsonArray("features").contains(new JsonPrimitive("attachments-v1"));
            state.workspaceV1=state.protocol==2&&caps.getAsJsonArray("features").contains(new JsonPrimitive("workspace-v1"));
            state.create=state.protocol==2&&caps.getAsJsonArray("features").contains(new JsonPrimitive("chat.create"));
            state.takeover=state.protocol==2&&caps.getAsJsonArray("features").contains(new JsonPrimitive("takeover.device"));
            if(state.takeover||!state.pin.isEmpty()){
                String device=UUID.fromString(text(caps,"deviceId")).toString();
                if(!state.deviceId.isEmpty()&&!state.deviceId.equals(device))
                    throw new Failure("设备身份已变化，不能沿用原授权。");
                state.deviceId=device;
                if(state.uncertain()&&state.pendingDevice.isEmpty())state.pendingDevice=device;
                if(!state.change.isEmpty()&&state.changeDevice.isEmpty())state.changeDevice=device;
            }
        }
        save();
        if(installation!=null&&state.protocol==2&&caps.has("features")&&caps.getAsJsonArray("features").contains(new JsonPrimitive("installation-v1"))){
            JsonObject details=installation.details(state.hostId);
            rpc("rez/mode",details);
        }
        if(installation!=null&&state.protocol==2&&caps.has("features")&&!state.uncertain()&&state.change.isEmpty()){
            try{P2p.sync(this,caps);}
            catch(Failure e){if(e.unauthorized)throw e;}
            catch(Nearby.Unavailable|Nearby.ReadTimeout e){/* next authenticated session resumes binding */}
        }
        // Reproduce rc.4's random, per-origin browser profile. No hardware identifiers.
        if(state.profile.isEmpty()){state.profile=UUID.randomUUID().toString();save();}
        rpc("deviceHub/reportRecognition",obj("source","browser-profile","evidence",state.profile));
    }
    boolean newConversation(boolean create)throws IOException{
        if(!state.paired()||!state.create||state.deviceId.isEmpty()||!state.lastGrant.isEmpty()||state.uncertain()||!state.change.isEmpty())
            throw new Failure("当前无法新建，请先核对连接和上次操作。");
        if(create){
            if(!state.creating.isEmpty())throw new Failure("请先核对上一次新建结果。");
            state.creating=UUID.randomUUID().toString();save();
        }else if(state.creating.isEmpty())return false;
        JsonObject request=obj("action",create?"new":"lookup","id",state.creating);
        if(create&&state.workspaceV1&&!state.workspace.isEmpty())request.addProperty("workspaceId",state.workspace);
        JsonObject result=rpc("rez/mode",request);
        if("missing-workspace".equals(text(result,"phase"))){state.creating="";save();throw new Failure("请重新选择工作区。");}
        if("busy".equals(text(result,"phase"))){state.creating="";save();throw new Failure("操作频繁，请稍后再试。");}
        String room=text(result,"sid");
        if(!"ready".equals(text(result,"phase"))||!room.matches("session-rez-[a-f0-9]{24}"))return false;
        state.sid=state.fresh=room;state.creating="";save();return true;
    }
    JsonObject rpc(String op,JsonObject args) throws IOException {
        String id=UUID.randomUUID().toString();
        JsonObject packet=obj("args",args);
        if(!ticket.isEmpty()&&!"rez/mode".equals(op))packet.addProperty("ticket",ticket);
        JsonObject reply=post("/api/"+op,obj("type","client-request","rpcId",id,"method",op,"payload",packet),true);
        if("rez/mode".equals(op)&&flag(reply,"legacy",true))return reply;
        JsonObject result=child(reply,"result");
        if(!id.equals(text(reply,"rpcId")))throw new Failure("回执不匹配，请核对原会话。");
        if(!flag(result,"ok",true)){
            JsonObject problem=child(result,"error");
            String code=text(problem,"code");
            String capacity=text(child(problem,"details"),"capacity");
            if("devices".equals(capacity))throw new Failure("电脑已连接 30 台设备，请稍后重试。");
            if("queue".equals(capacity))throw new Failure("当前设备请求排队中，请稍后重试。");
            if("gateway/interactions-forbidden".equals(code))throw new Failure("主机未允许此操作，请核对会话和设备授权。");
            throw new Failure("主机未确认，请重新查看会话状态。");
        }
        if("deviceHub/reportRecognition".equals(op)||"$events/result".equals(op))return obj();
        return result.getAsJsonObject("value");
    }
    JsonObject session(String op,JsonObject args) throws IOException {
        return rpc("session/"+op,obj(op.equals("list")?"_request":"request",args));
    }
    static final class Catalog extends ArrayList<JsonObject> {
        boolean more;
    }
    Catalog catalog(int size,JsonObject last)throws IOException{
        Catalog out=new Catalog();
        if(!state.historyV1){out.addAll(list());return out;}
        JsonObject query=obj("count",size,"after",last==null?"":text(last,"sessionId"),
            "time",last==null?-1:last.get("updatedAt").getAsLong());
        JsonObject part=session("list",obj("catalog",query));
        for(JsonElement row:part.getAsJsonArray("items"))out.add(row.getAsJsonObject());
        out.more=!out.isEmpty()&&flag(part,"more",true);
        return out;
    }
    List<JsonObject> list() throws IOException {
        List<JsonObject> rows=new ArrayList<>();
        for(JsonElement e:session("list",obj()).getAsJsonArray("items")){
            JsonObject row=e.getAsJsonObject();
            if(!text(row,"sessionId").isEmpty()&&text(row,"parentSessionId").isEmpty())rows.add(row);
        }
        return rows;
    }
    static String title(JsonObject row){
        JsonObject values=child(child(row,"projections"),"values");
        String value=text(values,"title");
        if(value.isEmpty())value=text(child(values,"title"),"title");
        if(value.trim().isEmpty())value=text(row,"title");
        if(!value.trim().isEmpty())return value.trim();
        return flag(row,"running",true)?"正在生成…":"新会话";
    }
    static final class Snapshot {
        String route="",id,title,status="",retry="",model="",provider="";
        long cursor,before=-1,first=-1,completed=-1;
        boolean locked,checked,more,matched,running;
        private boolean verifiedHistory;
        final List<Follow.Part> parts=new ArrayList<>();
        // Only reuse a latest, matching projection. Running turns stay locked;
        // an approval or queued work still requires a complete snapshot.
        boolean unchanged(JsonObject live){
            return before<0&&(!locked||running)&&flag(live,"running",running)
                &&live.get("cursor").getAsLong()==cursor&&empty(live,"pendingInput")
                &&(flag(live,"active",false)||empty(live,"queue"));
        }
    }
    JsonObject live(String id) throws IOException{return session("state",obj("sessionId",id));}
    // Older pages need only immutable events. Never replace the active
    // session, running state, pending receipt or stream with this read.
    String summary(String id,long seq)throws IOException{
        if(!state.summaryV1||!id.equals(state.sid)||seq<0)throw new Failure("会话已变化。");
        JsonObject q=obj("address",obj("kind","session","sessionId",id),"throughSeq",seq,"maxMessages",1);
        JsonObject result=rpc("session/page",obj("request",q,"window",obj("note",seq)));
        if(!result.has("seq")||result.get("seq").getAsLong()!=seq)throw new IOException();
        return text(result,"summary");
    }
    String segment(String id,long seq,int index,int expected)throws IOException{
        if(!state.summaryV1||!id.equals(state.sid)||seq<0)throw new Failure("会话已变化。");
        JsonObject q=obj("address",obj("kind","session","sessionId",id),"throughSeq",seq,"maxMessages",1);
        JsonObject r=rpc("session/page",obj("request",q,"window",obj("seq",seq,"segment",index)));
        if(r.get("seq").getAsLong()!=seq||r.get("length").getAsInt()!=expected)throw new IOException();
        return text(r,"body");
    }
    boolean preview;
    Snapshot earlier(Snapshot head,int limit,long before)throws IOException{
        if(!head.route.equals(state.route(state.sid))||before<0||before>head.cursor)
            throw new Failure("会话已变化。");
        JsonObject q=obj("address",obj("kind","session","sessionId",head.id),
            "throughSeq",head.cursor,"maxMessages",limit,"beforeSeq",before);
        JsonObject mode=obj("since",-1,"check",false,"thin",true);
        if(preview)mode.addProperty("preview",true);
        JsonObject rows=state.summaryV1?rpc("session/page",obj("request",q,"window",mode)):session("page",q);
        Snapshot result=new Snapshot();result.route=head.route;result.id=head.id;
        result.cursor=head.cursor;result.before=before;result.more=flag(rows,"hasMore",true);
        for(JsonElement record:rows.getAsJsonArray("records")){
            JsonObject e=child(record.getAsJsonObject(),"event");
            long seq=e.get("seq").getAsLong();
            if(result.first<0)result.first=seq;
            Follow.Part part=Follow.Part.from(e);
            if(part!=null)result.parts.add(part);
        }
        return result;
    }
    Snapshot read(String id,int limit) throws IOException {return read(id,limit,-1);}
    Snapshot read(String id,int limit,long before) throws IOException {
        return read(id,limit,before,null,false);
    }
    Snapshot changed(String id,int limit,Snapshot prior)throws IOException{
        return read(id,limit,-1,prior,false);
    }
    private Snapshot read(String id,int limit,long before,Snapshot prior,boolean check) throws IOException {
        JsonObject item=null;
        if(state.historyV1){
            JsonArray rows=session("list",obj("catalog",obj("sid",id))).getAsJsonArray("items");
            if(rows.size()==1&&id.equals(text(rows.get(0).getAsJsonObject(),"sessionId")))item=rows.get(0).getAsJsonObject();
        }else for(JsonObject row:list())if(id.equals(text(row,"sessionId")))item=row;
        if(item==null||"migration-required".equals(text(item,"formatStatus")))
            throw new Failure("会话缺失或需要在电脑完成历史迁移。");
        JsonObject ref=obj("sessionId",id),projection=session("projections",ref);
        if(!"sequenced".equals(text(projection,"kind")))throw new Failure("无法核实会话序号。");
        Snapshot s=new Snapshot();s.id=id;s.route=state.route(id);s.title=title(item);s.cursor=projection.get("asOfSeq").getAsLong();
        JsonObject model=child(child(projection,"values"),"model");
        s.model=text(model,"id");s.provider=text(model,"provider");s.before=before;
        JsonObject in=child(child(projection,"values"),"inbox");
        if(in.has("queues"))in=child(in,"queues");
        // The sequenced journal through this cursor is immutable. Only reuse a
        // completed page covering the entire preflight window, never authority,
        // pending input, lease state, or an unconfirmed submission.
        if(check&&prior!=null&&prior.verifiedHistory&&state.protocol==2&&state.paired()
                &&state.lastGrant.isEmpty()&&ticket.isEmpty()&&!state.uncertain()
                &&prior.route.equals(s.route)&&prior.before<0&&!prior.locked&&!prior.checked){
            if(!s.model.equals(prior.model)||!s.provider.equals(prior.provider)||prior.cursor!=s.cursor||!flag(item,"running",false)||!flag(item,"agentAvailable",true)
                    ||!empty(in,"next-turn")||!empty(in,"next-step")||!prior.unchanged(live(id)))
                throw new Failure("会话状态已改变，请刷新核对。");
            return prior;
        }
        JsonObject window=obj("address",obj("kind","session","sessionId",id),"throughSeq",s.cursor,"maxMessages",limit);
        if(before>=0)window.addProperty("beforeSeq",before);
        boolean delta=state.historyV1&&!check&&prior!=null&&prior.before<0&&prior.first>=0&&prior.cursor<=s.cursor
            &&prior.route.equals(s.route)&&before<0;
        JsonObject mask=obj("since",delta?prior.cursor:-1,"check",check);
        if(state.summaryV1){
            mask.addProperty("thin",true);
            if(preview&&!check){
                mask.addProperty("preview",true);
                if(delta)mask.addProperty("from",prior.first);
            }
        }
        JsonObject page=state.historyV1?rpc("session/page",obj("request",window,"window",mask)):session("page",window);
        Map<String,Follow.Part> cached=new HashMap<>();
        if(delta)for(Follow.Part p:prior.parts)cached.put(p.key,p);
        boolean message=false;
        s.more=flag(page,"hasMore",true);
        String finish="";boolean started=false,unknown=false;
        for(JsonElement record:page.getAsJsonArray("records")){
            JsonObject e=child(record.getAsJsonObject(),"event"),d=child(e,"data");
            if(s.first<0&&e.has("seq"))s.first=e.get("seq").getAsLong();
            String kind=text(e,"type");
            if(kind.equals("assistant/message")||kind.equals("user/message"))message=true;
            Follow.Part bubble=flag(e,"cached",true)?cached.get("e"+e.get("seq").getAsLong()):Follow.Part.from(e);
            if(bubble!=null)s.parts.add(bubble);
            if("turn/start".equals(kind)){started=true;finish="";unknown=false;}
            if("turn/end".equals(kind)){started=false;finish=text(child(d,"reason"),"kind");if("completed".equals(finish))s.completed=e.get("seq").getAsLong();}
            if(!unknown&&kind.startsWith("tool/"))unknown=d.toString().contains("TOOL_OUTCOME_UNKNOWN");
            boolean user="user/message".equals(kind)&&"user".equals(text(child(d,"source"),"kind"));
            if(!user&&!"assistant/message".equals(kind))continue;
            if(user&&state.uncertain()&&state.hostId.equals(state.pendingHost)&&state.pendingDevice.equals(state.deviceId)&&state.pendingSid.equals(id)&&state.request.equals(text(child(d,"source"),"rpcId")))s.matched=true;
        }
        JsonObject live=live(id);
        boolean waiting=!empty(live,"pendingInput");
        s.running=flag(live,"running",true);
        s.locked=before>=0||waiting||started||!flag(item,"running",false)||!flag(live,"running",false)||
            live.get("cursor").getAsLong()!=s.cursor||!empty(in,"next-turn")||!empty(in,"next-step")||
            (flag(live,"active",true)&&!empty(live,"queue"));
        if(s.matched){state.acknowledge();save();}
        s.checked=unknown||!flag(item,"agentAvailable",true)||!"completed".equals(finish)||state.uncertain();
        s.verifiedHistory=!s.locked&&!s.checked&&(limit==60||flag(page,"hasMore",false));
        if(id.equals(state.fresh)&&!s.locked&&!state.uncertain()&&!message&&finish.isEmpty()&&!unknown)s.checked=false;
        s.status=waiting?"待审批":s.locked?"任务进行中 · 只读":state.uncertain()?"上次提交未确认，请核实结果":
            unknown?"上次工具结果未确认":"interrupted".equals(finish)?"上次任务已中断":
            "可继续对话";
        return s;
    }
    void stop(Snapshot seen) throws IOException {
        if(!state.route(seen.id).equals(seen.route)||!state.sid.equals(seen.id)||!seen.running)throw new Failure("任务状态已变化。");
        JsonObject live=live(seen.id);
        if(!flag(live,"running",true)||live.get("cursor").getAsLong()!=seen.cursor||!empty(live,"pendingInput"))
            throw new Failure("任务已变化或正在等待审批，请先刷新。");
        if(!flag(session("cancel",obj("sessionId",seen.id)),"accepted",true))
            throw new Failure("停止请求未确认，请查看会话。");
    }
    void decide(Follow channel,Follow.Approval approval,boolean allow) throws IOException {
        if(!channel.belongsTo(state)||!channel.current(approval))throw new Failure("该审批已经变化。");
        rpc("$events/result",obj("clientId",approval.client,"eventId",approval.event,
            "outcome",obj("kind","result","value",allow?"allowed-once":"rejected")));
    }
    void submit(Snapshot seen,String input,boolean checked) throws IOException {
        submit(seen,input,checked,Collections.emptyList(),()->true);
    }
    void submit(Snapshot seen,String input,boolean checked,List<Parts.FilePart> files,java.util.function.BooleanSupplier active) throws IOException {
        Parts.validate(files);
        if(!state.change.isEmpty()||(files.isEmpty()&&input.trim().isEmpty())||input.length()>32000||seen==null||!state.route(seen.id).equals(seen.route)||!seen.id.equals(state.sid)||seen.locked)
            throw new Failure("仅可向当前空闲会话发送新消息。");
        if(!files.isEmpty()&&!state.attachmentsV1)throw new Failure("请先更新电脑端以发送附件。");
        if(state.uncertain())throw new Failure("上次提交未确认，正在核对原会话。");
        for(Parts.FilePart file:files)file.upload(this,seen.id,active);
        if(!active.getAsBoolean())throw new java.io.InterruptedIOException();
        String prior=state.request;
        Snapshot now=read(seen.id,60,-1,seen,true);
        if(!active.getAsBoolean()||!now.provider.equals(seen.provider)||!now.model.equals(seen.model)||now.cursor!=seen.cursor||now.locked||!prior.equals(state.request))throw new Failure("会话状态已改变，请刷新核对。");
        if(state.uncertain()&&!state.pendingSid.equals(seen.id))throw new Failure("请先核查原会话的未确认提交。");
        if((now.checked||seen.checked)&&!checked)throw new Failure("请核实上一轮结果后明确接续。");
        String rid="rez-v1."+now.cursor+".android-"+UUID.randomUUID();
        state.fresh="";state.request=rid;state.pendingSid=seen.id;state.pendingHost=state.hostId;state.pendingDevice=state.deviceId;
        save(); // Persist the reservation before the one and only side-effecting call.
        JsonArray content=new JsonArray();
        if(!input.trim().isEmpty())content.add(obj("type","text","text",input));
        for(Parts.FilePart f:files)content.add(obj("type","file","upload",f.id));
        JsonObject ack=session("prompt",obj("sessionId",seen.id,"mode","queue","requestId",rid,"content",content));
        if(!flag(ack,"accepted",true))throw new Failure("受理结果未知，请查会话，勿重复提交。");
        state.acknowledge();save();
    }
}
