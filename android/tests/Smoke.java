package io.github.dshrezver2004.phone;
import java.io.*;
import com.google.gson.*;
import java.util.*;
public class Smoke {
    static void check(boolean x){if(!x)throw new AssertionError();}
    static final Gson GSON=new Gson();
    static String disk;
    static Host reopen(){
        return new Host(disk==null?new Host.State():GSON.fromJson(disk,Host.State.class),s->disk=GSON.toJson(s));
    }
    // Only test assertions need an additional flattened copy of the history.
    static String transcript(Host.Snapshot s){
        StringBuilder b=new StringBuilder();
        for(Follow.Part p:s.parts)b.append(p.body).append('\n');
        return b.toString();
    }
    static Host.Snapshot finished(Host h,String id)throws Exception{
        for(int i=0;i<48;i++){
            Host.Snapshot s=h.read(id,60);
            if(!s.locked)return s;
            Thread.sleep(130);
        }
        throw new AssertionError("not idle");
    }
    static final class Observer implements Follow.Listener {
        volatile String prior="";
        volatile long completedSeq=-1;
        public void completed(long seq){completedSeq=seq;}
        public void other(String route,long seq,boolean done){if(done)prior=route;}
        final List<Follow.Part> data=Collections.synchronizedList(new ArrayList<>());
        volatile boolean lost;
        public void update(Follow.Part live,String status){if(live!=null)data.add(live);}
        volatile Follow.Approval approval; public void pending(Follow.Approval a){approval=a;}
        public void sync(){}
        final java.util.concurrent.CountDownLatch disconnect=new java.util.concurrent.CountDownLatch(1);
        public void lost(){lost=true;disconnect.countDown();}
        // WebSocket onClose and transport shutdown may be on different threads.
        void awaitLost()throws InterruptedException{
            check(disconnect.await(2400,java.util.concurrent.TimeUnit.MILLISECONDS)&&lost);
        }
        void waitFor(int n)throws Exception{
            for(int i=0;i<65&&!lost&&data.size()<n;i++)Thread.sleep(80);
            if(lost||data.size()<n)throw new AssertionError("Stream closed="+lost+" visible updates="+data.size());
        }
    }
    static final BufferedReader replies=new BufferedReader(new InputStreamReader(System.in));
    static void desktop(String action)throws Exception{
        System.out.println(action);System.out.flush();check("done".equals(replies.readLine()));
    }
    static void refused(Host h,String method,JsonObject a)throws Exception{
        try{h.rpc(method,a);throw new AssertionError("Allowed "+method);}catch(IOException expected){}
    }
    static void deniedStream(Host h,String endpoint,JsonObject args)throws Exception{
        String origin=h.state.endpoint;
        Map<String,String> headers=new HashMap<>();
        headers.put("Origin",origin);headers.put("Cookie",h.state.cookie);
        final boolean[] arrived={false,false};
        org.java_websocket.client.WebSocketClient socket=new org.java_websocket.client.WebSocketClient(
            java.net.URI.create("wss"+origin.substring(5)+"/api/remote.mux"),headers){
            public void onOpen(org.java_websocket.handshake.ServerHandshake response){
                send(Host.obj("type","open","streamId",UUID.randomUUID().toString(),"endpoint",endpoint,"payload",Host.obj("args",args)).toString());
            }
            public void onMessage(String raw){
                String type=Host.text(JsonParser.parseString(raw).getAsJsonObject(),"type");
                arrived[0]="error".equals(type);arrived[1]|="item".equals(type);
            }
            public void onClose(int c,String r,boolean b){}
            public void onError(Exception e){}
        };
        check(socket.connectBlocking(6,java.util.concurrent.TimeUnit.SECONDS));
        Thread.sleep(380);socket.closeBlocking();check(arrived[0]&&!arrived[1]);
    }
    public static void main(String[] args)throws Exception{
        Thread.setDefaultUncaughtExceptionHandler((t,e)->{e.printStackTrace();System.exit(1);});
        if(args.length>1){
            try{reopen().connect(args[0],new char[16]);throw new AssertionError("Untrusted test certificate accepted");}
            catch(javax.net.ssl.SSLHandshakeException expected){System.out.println("PASS untrusted TLS certificate refused");}
            return;
        }
        for(String bad:new String[]{"https://google.com","http://a.internal","https://10.0.0.1/?token=bogus","https://x@a.internal","https://127.0.0.1","https://[::1]","https://100.128.0.1","https://10.0.0.1/a"}){
            try{Host.origin(bad);throw new AssertionError();}catch(Host.Failure expected){}
        }
        for(String good:new String[]{"https://a.ts.net","https://z.home.arpa","https://[fd00::1]","https://100.64.0.2","https://192.168.1.1:8079/"})Host.origin(good);
        Host h=reopen();
        char[] incorrect=UUID.randomUUID().toString().toCharArray();
        try{h.connect(args[0],incorrect);throw new AssertionError();}catch(Host.Failure e){check(e.getMessage().contains("密码"));}
        check(!h.state.paired()&&incorrect[0]==0);
        char[] secret=replies.readLine().toCharArray();
        h.connect(args[0],secret);check(secret[0]==0&&reopen().state.paired());
        System.out.println("PASS private trusted HTTPS, bad password denied, new credential persisted without PC approval");
        h=reopen();
        h.identify();List<JsonObject> rows=h.list();check(rows.size()==1);
        String id=Host.text(rows.get(0),"sessionId");h.state.sid=id;h.save();
        Host.Snapshot seen=finished(h,id);
        check(transcript(seen).contains("合成测试 Z1") && transcript(seen).contains("本地预览")&&!seen.checked&&!transcript(seen).contains("working-directory"));
        Follow.Fold fold=new Follow.Fold();
        Transcript disclosure=new Transcript();
        fold.reset("one");
        String[] types={"reasoning-delta","text-delta","reasoning-delta","text-delta"};
        for(int i=0;i<4;i++){
            check(fold.accept(Host.obj("type","chunk","attemptId","one","index",i,"revision",i+1,"chunk",Host.obj("type",types[i],"text",String.valueOf(i)))));
            if(i==0){check(!disclosure.visible(fold.current()));check(disclosure.toggle(fold.current()));}
        }
        check(fold.current().body.equals("13")&&fold.current().thought.equals("02")&&disclosure.visible(fold.current()));
        check(!disclosure.toggle(fold.current())&&disclosure.toggle(fold.current()));
        check(!disclosure.toggle(new Follow.Part("none",false,"hello","")));
        check(!fold.accept(Host.obj("type","chunk","attemptId","one","index",3,"revision",4)));
        try{fold.accept(Host.obj("type","chunk","attemptId","one","index",6,"revision",5));throw new AssertionError();}
        catch(IllegalStateException expected){}
        try{fold.add("text-delta",new String(new char[2_000_000]));throw new AssertionError();}
        catch(IllegalArgumentException expected){}
        check(fold.current().body.equals("13")&&fold.body.capacity()<1000);
        System.out.println("PASS duplicate stream frame ignored, gap and oversized delta rejected before append");
        fold.reset("long");
        fold.add("reasoning-delta",String.join("",Collections.nCopies(51200,"摘")));
        String frozen=fold.current().thought;
        for(int i=0;i<200;i++){
            fold.add("text-delta","回答");
            check(fold.current().thought==frozen);
        }
        fold.reset("other");check(fold.current().thought.isEmpty()&&fold.current().body.isEmpty());
        System.out.println("PASS interleaved public presentation, default collapse, expand/update, collapse and reopen");
        Observer first=new Observer();
        Follow stream=new Follow(h,seen,first);stream.start();Thread.sleep(430);
        h.submit(seen,"Android 一",false);
        first.waitFor(3);
        check(first.data.get(0).thought.equals("公开摘要一")&&first.data.get(0).body.isEmpty());
        check(first.data.get(2).body.equals("本地预览")&&first.data.get(2).thought.endsWith("摘要二"));
        stream.close();
        // Switch backend with an in-flight remote answer. No local network
        // calls: only this Blue instance receives the fixture connection.
        String oldRoute=h.state.route(id),priorDisk=disk;
        Blue.Config local=new Blue.Config();local.provider.id="deepseek-official";
        local.key=BlueSmoke.fake;local.model="deepseek-flash";
        BlueSmoke.status=200;BlueSmoke.event=BlueSmoke.part("content","独立回复")+BlueSmoke.done;
        Blue.Turn isolated=new Blue.Turn("手机问题");
        new Blue(BlueSmoke.Model::new).chat(local,Collections.emptyList(),isolated,t->{});
        check(BlueSmoke.calls==1&&isolated.done&&isolated.reply.equals("独立回复"));
        check(priorDisk.equals(disk)&&!disk.contains(BlueSmoke.fake));
        h=reopen();check(oldRoute.equals(h.state.route(h.state.sid)));
        Observer second=new Observer();
        stream=new Follow(h,h.read(id,60),second);stream.start();
        second.waitFor(2);
        check(second.data.get(0).body.startsWith("本地预览")&&second.data.get(0).thought.endsWith("摘要二"));
        check(second.data.get(0).key.equals(first.data.get(2).key));
        check(second.data.stream().noneMatch(x->x.body.contains("独立回复"))&&BlueSmoke.calls==1);
        System.out.println("PASS remote live -> local once -> reconnect original attempt, identical provider IDs isolated");
        System.out.println("PASS live public summary / answer, reconnect baseline with same attempt");
        Host.Snapshot next=finished(h,id);
        stream.close();
        Follow.Part note=next.parts.get(next.parts.size()-1);
        if(h.state.summaryV1)check(note.thought.isEmpty()&&note.notes.size()==1&&h.summary(id,note.notes.get(0)).endsWith("摘要二"));
        else check(note.thought.endsWith("摘要二"));
        check(transcript(next).contains("Android 一")&&next.cursor>seen.cursor);
        try{h.submit(seen,"旧会话副本",false);throw new AssertionError();}catch(Host.Failure expected){}
        System.out.println("PASS list, correct history and continuation, stale view rejected");
        try{h.submit(next,"Android 二",false); throw new AssertionError();}catch(IOException expected){}
        h=reopen();check(h.state.uncertain()&&h.state.sid.equals(id));h.identify();
        Host.Snapshot after=finished(h,id);check(!h.state.uncertain()&&transcript(after).contains("Android 二"));
        System.out.println("PASS dropped ACK, cold reopen, receipt reconciliation, no resubmission");
        Observer stopped=new Observer();
        stream=new Follow(h,after,stopped);stream.start();Thread.sleep(400);
        h.submit(after,"Android stop",false);
        stopped.waitFor(1);
        check(stopped.data.get(0).thought.isEmpty());
        Host.Snapshot underway=h.read(id,60);
        h.stop(underway);
        Host.Snapshot cancelled=finished(h,id);
        stream.close();
        check(cancelled.checked&&!cancelled.running);
        System.out.println("PASS no public summary, live stop, interrupted turn requires explicit continuation");
        Follow.Approval previous=null;
        for(boolean allow:new boolean[]{true,false}){
            Observer audit=new Observer();
            Host.Snapshot snapshot=finished(h,id);
            stream=new Follow(h,snapshot,audit);stream.start();Thread.sleep(350);
            h.submit(snapshot,"Android permission "+(allow?"allow":"deny"),true);
            for(int n=0;n<55&&audit.approval==null;n++)Thread.sleep(120);
            Follow.Approval approval=audit.approval;
            check(approval!=null&&"bash".equals(approval.tool)&&!approval.call.isEmpty()&&!approval.reason.isEmpty());
            Thread.sleep(300);
            check(h.live(id).getAsJsonArray("pendingInput").toString().contains("approval"));
            if(previous!=null){
                try{h.decide(stream,previous,true);throw new AssertionError();}
                catch(Host.Failure expected){}
            }
            // A stale approval must be rejected before even selecting a carrier.
            Host.State other=new Host.State();other.sid=h.state.sid;
            other.endpoint="lan://192.168.114.10";other.cookie="synthetic";
            Host stranger=new Host(other,x->{});
            Nearby.Connector original=Nearby.lan;
            Nearby.lan=addr->{throw new AssertionError("cross-device approval reached transport");};
            try{
                for(int trial=0;trial<2;trial++){
                    other.hostId=trial==0?UUID.randomUUID().toString():h.state.hostId;
                    other.deviceId=trial==1?UUID.randomUUID().toString():h.state.deviceId;
                    try{stranger.decide(stream,approval,false);throw new AssertionError();}
                    catch(Host.Failure expected){}
                }
            }finally{Nearby.lan=original;}
            if(allow&&"1".equals(System.getenv("QA_GUI_CRASH"))){
                desktop("GUI-CRASH");
                check(h.live(id).getAsJsonArray("pendingInput").toString().contains("approval"));
                try{h.decide(stream,approval,true);throw new AssertionError("expected lost response");}
                catch(IOException expected){}
                stream.close();
                h=reopen();h.identify();
                Host.Snapshot reconciled=finished(h,id);
                check(!reconciled.locked&&reconciled.cursor>snapshot.cursor);
                System.out.println("PASS lost approval ACK, same mobile identity rereads completed turn without GUI");
                int decisions=0;
                for(JsonElement row:h.session("page",Host.obj("address",Host.obj("kind","session","sessionId",id),
                        "throughSeq",reconciled.cursor,"maxMessages",60)).getAsJsonArray("records")){
                    JsonObject ev=Host.child(row.getAsJsonObject(),"event");
                    if(!"approval/decided".equals(Host.text(ev,"type")))continue;
                    decisions++;
                    JsonObject result=Host.child(ev,"data");
                    check(result.size()==0||(result.size()==1&&"allowed-once".equals(Host.text(result,"outcome"))));
                    System.out.println("PASS mobile approval history entries="+decisions+" result-present="+result.has("outcome"));
                }
                check(decisions==1);
            }else if(!allow&&"1".equals(System.getenv("QA_GUI_CRASH"))){
                desktop("CLI-DENY");
                for(int n=0;n<25&&stream.current(approval);n++)Thread.sleep(100);
                check(!stream.current(approval));
                try{h.decide(stream,approval,true);throw new AssertionError("stale decision");}
                catch(Host.Failure expected){}
            }else h.decide(stream,approval,allow);
            Host.Snapshot decided=finished(h,id);stream.close();previous=approval;
            if("1".equals(System.getenv("QA_GUI_CRASH"))){
                List<String> outcomes=new ArrayList<>();
                for(Follow.Part part:decided.parts)if(part.receipt){
                    check(!part.user&&part.thought.isEmpty());
                    outcomes.add(part.body);
                }
                boolean old="1".equals(System.getenv("QA_OLD_RECEIPTS"));
                String neutral="工具审批 · 已结束，结果未提供";
                check(outcomes.size()==(allow?1:2));
                check(outcomes.get(0).equals(old?neutral:"工具审批 · 已允许一次"));
                if(!allow){
                    check(outcomes.get(1).equals(old?neutral:"工具审批 · 已拒绝"));
                    desktop("GUI-REOPEN");
                }
                System.out.println("PASS durable approval labels on mobile="+outcomes.size()+" legacy="+old);
            }
        }
        System.out.println("PASS approval remains pending, explicit once, stale decision refused, explicit rejection");
        refused(h,"rez/mode",Host.obj("action","panel","sid",id));
        for(String op:new String[]{"credentials/describe","credentials/set","models/catalog","settings/read","session/selectModel","session/rename","remoteConnection/pairingRequests","deviceHub/list","workspace/create"})
            refused(new Host(GSON.fromJson(disk,Host.State.class),s->{}),op,Host.obj());
        check(!h.list().toString().contains("cwd"));
        refused(h,"session/state",Host.obj("request",Host.obj("sessionId",id,"apiKey","forbidden")));
        deniedStream(h,"settings/watch",Host.obj());
        deniedStream(h,"session/follow",Host.obj("request",Host.obj("address",Host.obj("kind","session","sessionId",id),"maxMessages",2,"assistantStream",true,"activate",true)));
        System.out.println("PASS unrelated and activation-enabled subscriptions refused");
        if(h.state.providersV1){
            RemoteModels book=RemoteModels.read(h);
            Blue.Provider custom=new Blue.Provider();
            custom.id="fixture-native";custom.baseUrl="https://fixture.invalid/v1";custom.name="Fixture";
            ModelBook.Model a=new ModelBook.Model("test-a","A",64000,8192);
            String inputKey=UUID.randomUUID().toString();
            custom.baseUrl="https://127.0.0.1";
            try{book.append(h,custom,a,inputKey);throw new AssertionError();}catch(Host.Failure expected){check(expected.getMessage().contains("检查"));}
            custom.baseUrl="https://fixture.invalid/v1";
            book.append(h,custom,a,inputKey);
            check(!disk.contains(inputKey));book=RemoteModels.read(h);
            check(book.canAdd(custom.id)&&book.view.providers.get(custom.id).models.containsKey(a.id));
            check(!GSON.toJson(book.view).contains(inputKey));
            try{book.append(h,custom,a,inputKey);throw new AssertionError();}catch(Host.Failure exists){}
            book.append(h,custom,new ModelBook.Model("tenant/test-b","B",128000,8192),null);
            book=RemoteModels.read(h);
            check(book.view.providers.get(custom.id).models.size()==2);
            check(!book.view.providers.get(custom.id).models.containsKey("unexpected"));
            String original=book.view.active;
            book.select(h,custom.id,"tenant/test-b");
            book=RemoteModels.read(h);check(book.view.selected(custom.id,"tenant/test-b"));
            if(!original.isEmpty()){
                String[] ids=original.split("#",2);book.select(h,ids[0],ids[1]);
            }else book.select(h,"deepseek-official","deepseek-flash");
            check(h.state.lastGrant.isEmpty()&&h.state.change.isEmpty());
            System.out.println("PASS native provider insert, append-only models, opaque key, session selection and release");
        }
        Takeover red=new Takeover(id);red.request(h);
        check(Takeover.active(red.call(h,"sync")));
        refused(h,"rez/mode",Host.obj("action","allow","sid",id,"id",red.id));

        JsonObject sync=red.call(h,"sync");check(Takeover.active(sync));
        h.ticket=red.id;
        check(h.read(id,2).more);
        check(!h.read(id,2,h.read(id,2).first).parts.isEmpty());
        refused(h,"rez/mode",Host.obj("action","apply","sid",id,"id",red.id,"seq",sync.get("seq"),"field","url","value","forbidden","request",UUID.randomUUID().toString()));
        JsonObject rename=red.change(h,sync,"title","受控会话");
        check(Host.flag(rename,"applied",true));
        desktop("CONFLICT");
        Thread.sleep(480);
        JsonObject conflict=red.change(h,rename,"title","不应覆盖");
        check(Host.flag(conflict,"applied",false)&&"桌面修改".equals(Host.text(conflict,"title")));
        Thread.sleep(480);
        String model="";
        for(JsonElement el:sync.getAsJsonArray("choices")){
            String key=Host.text(el.getAsJsonObject(),"key");if(Host.text(el.getAsJsonObject(),"label").startsWith("deepseek-official · ")&&!key.equals(Host.text(sync,"selected")))model=key;
        }
        check(!model.isEmpty());
        JsonObject changed=red.change(h,conflict,"model",model);
        check(Host.flag(changed,"applied",true)&&Host.text(changed,"selected").equals(model));
        desktop("CHECK-MODEL");
        Thread.sleep(480);
        try{red.change(h,changed,"title","回执丢失");throw new AssertionError();}catch(IOException expected){}
        h=reopen();check(!h.state.change.isEmpty());
        check(Takeover.reconcile(h).contains("已确认")&&h.state.change.isEmpty());
        check("expired".equals(Host.text(red.call(h,"status"),"phase")));
        System.out.println("PASS restricted routes, local consent, readback, concurrent desktop conflict, session-only model, dropped edit ACK and explicit exit");
        red=new Takeover(id);red.request(h);
        h.ticket=red.id;Observer redStream=new Observer();
        stream=new Follow(h,h.read(id,20),redStream);stream.start();Thread.sleep(460);
        check(!redStream.lost);
        h.submit(h.read(id,20),"Android stop 接管下的增量回复",true);
        redStream.waitFor(1);desktop("END");
        for(int i=0;i<35&&!redStream.lost;i++)Thread.sleep(80);
        check(redStream.lost);refused(h,"session/state",Host.obj("request",Host.obj("sessionId",id)));
        h=reopen();Takeover.reconcile(h);
        System.out.println("PASS desktop revocation cuts live stream and refused stale scope");
        red=new Takeover(id);red.request(h);
        check(Takeover.active(red.call(h,"status")));
        if(!"1".equals(System.getenv("QA_LIFETIME")))Thread.sleep(14500);
        check(Takeover.active(red.call(h,"status")));
        desktop("UNPERMIT");
        check("expired".equals(Host.text(red.call(h,"status"),"phase")));
        Takeover.reconcile(h);
        try{new Takeover(id).request(h);throw new AssertionError();}catch(Host.Failure expected){check(expected.getMessage().contains("未获设置"));}
        if(h.state.providersV1){
            try{RemoteModels.read(h);throw new AssertionError();}catch(Host.Failure denied){check(!denied.unauthorized);}
        }
        check(!h.list().isEmpty());
        System.out.println("PASS no PC presence required, withdrawal denies new grants while ordinary read remains");
        Set<String> priorRooms=new HashSet<>();
        for(JsonObject row:h.list())check(priorRooms.add(Host.text(row,"sessionId")));
        check(priorRooms.contains(id));
        if(!"1".equals(System.getenv("QA_GUI_CRASH")))check(priorRooms.size()==1);
        refused(h,"rez/mode",Host.obj("action","new","id",UUID.randomUUID().toString(),"cwd","/tmp"));
        boolean workspaceTest="1".equals(System.getenv("QA_LIFETIME"));
        String target="",alternative="";
        if(workspaceTest){
            System.out.println("WORKSPACE");System.out.flush();
            target=replies.readLine();alternative=replies.readLine();
            for(JsonObject row:h.list())priorRooms.add(Host.text(row,"sessionId"));
        }
        check(h.state.workspaceV1);
        JsonObject work=h.rpc("rez/mode",Host.obj("action","workspaces"));
        check(!Host.text(work,"selected").isEmpty()&&!work.toString().contains("path"));
        if(workspaceTest)check(Host.text(work,"selected").equals(target));
        check(h.newConversation(true)&&!h.state.sid.equals(id));
        JsonObject actual=h.rpc("rez/mode",Host.obj("action","workspaces"));
        check(work.equals(actual));
        String created=h.state.sid;
        check(priorRooms.add(created));
        Set<String> nextRooms=new HashSet<>();
        for(JsonObject row:h.list())check(nextRooms.add(Host.text(row,"sessionId")));
        check(priorRooms.equals(nextRooms));
        Host.Snapshot fresh=h.read(created,10);check(!fresh.locked&&!fresh.checked);
        if(workspaceTest){
            Thread.sleep(4120);
            h.state.workspace=alternative;
            check(h.newConversation(true)&&!h.state.sid.equals(created));
            check(priorRooms.add(h.state.sid));
            desktop("CHECK-WORKSPACE "+created+" "+h.state.sid);
            h.state.workspace="";
        }
        h.state.sid=id;h.save();
        System.out.println("PASS native workspace, no prompt or arbitrary path");
        Observer ordinary=new Observer();stream=new Follow(h,h.read(id,20),ordinary);stream.start();Thread.sleep(460);
        check(!ordinary.lost);
        if("1".equals(System.getenv("QA_LIFETIME"))){
            desktop("CLOSE-SHELL");
            check(!ordinary.lost&&h.live(id).has("cursor"));
            System.out.println("PASS same authenticated feed after 2 GTK opens, tray, reopen and desktop exit, no resubmission");
        }
        System.out.println("REVOKE");System.out.flush();
        check("revoked".equals(replies.readLine()));
        for(int i=0;i<35&&!ordinary.lost;i++)Thread.sleep(80);check(ordinary.lost);
        try{h.list();throw new AssertionError();}catch(Host.Failure ex){check(ex.unauthorized);}
        check(!reopen().state.paired());
        System.out.println("PASS Z1 device revocation, local credential invalidation");
        h=reopen();h.connect(args[0],replies.readLine().toCharArray());h.identify();h.list();
        red=new Takeover(id);red.request(h);h.ticket=red.id;check(Takeover.active(red.call(h,"sync")));
        Observer rotated=new Observer();stream=new Follow(h,h.read(id,20),rotated);stream.start();Thread.sleep(490);
        check(!rotated.lost);String original=h.state.deviceId;
        desktop("ROTATE");
        for(int i=0;i<35&&!rotated.lost;i++)Thread.sleep(80);check(rotated.lost);
        try{red.call(h,"status");throw new AssertionError();}catch(Host.Failure denied){check(denied.unauthorized);}
        h=reopen();check(!h.state.paired());
        try{h.connect(args[0],replies.readLine().toCharArray());throw new AssertionError();}catch(Host.Failure e){check(e.getMessage().contains("密码"));}
        h.connect(args[0],replies.readLine().toCharArray());h=reopen();h.identify();
        check(!h.state.deviceId.equals(original)&&h.state.sid.equals(id)&&h.list().size()==priorRooms.size());
        check(!Takeover.active(red.call(h,"status")));
        System.out.println("PASS rotation closed live red stream, old token/lease/password refused; new device resumes original session");
    }
}
