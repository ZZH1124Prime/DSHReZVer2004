package io.github.dshrezver2004.phone;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;
import static io.github.dshrezver2004.phone.Host.*;

/** Read-only rc.4 session/follow. No prompt, cancel, or approval is replayed by this stream. */
final class Follow implements AutoCloseable {
    static final class Part {
        final String key,body,thought;
        final boolean user,receipt;
        int noteSize,units;long seq=-1;
        // Immutable event sequence numbers, or local turn offsets. -1 denotes a live attempt.
        final java.util.List<Long> notes=new java.util.ArrayList<>();
        boolean hasNote(){return !notes.isEmpty()||!thought.isEmpty();}
        Part ref(long seq){notes.add(seq);return this;}
        Part(String key,boolean user,String body,String thought){
            this(key,user,body,thought,false);
        }
        private Part(String key,boolean user,String body,String thought,boolean receipt){
            this.key=key;this.user=user;this.body=body;this.thought=thought;this.receipt=receipt;
        }
        static Part from(JsonObject e){
            JsonObject d=child(e,"data");
            if("approval/decided".equals(text(e,"type"))){
                // The locally tapped button is never proof of the outcome.
                String result=text(d,"outcome");
                String label="allowed-once".equals(result)?"工具审批 · 已允许一次":
                        "rejected".equals(result)?"工具审批 · 已拒绝":"工具审批 · 已结束，结果未提供";
                return new Part("e"+e.get("seq").getAsLong(),false,label,"",true);
            }
            boolean user="user/message".equals(text(e,"type"))&&"user".equals(text(child(d,"source"),"kind"));
            if(!user&&!"assistant/message".equals(text(e,"type")))return null;
            JsonObject msg=user?d:child(d,"message");
            if(!msg.has("content")||!msg.get("content").isJsonArray())return null;
            StringBuilder body=new StringBuilder(),reason=new StringBuilder();
            for(JsonElement atom:msg.getAsJsonArray("content")){
                JsonObject block=atom.getAsJsonObject();
                String type=text(block,"type");
                if("text".equals(type))body.append(text(block,"text"));
                if(!user&&"reasoning".equals(type))reason.append(text(block,"text"));
            }
            long seq=e.get("seq").getAsLong();
            Part part=new Part("e"+seq,user,body.toString(),reason.toString());part.seq=seq;
            if(msg.has("length"))part.units=msg.get("length").getAsInt();
            if(!user&&flag(msg,"summary",true)){
                part.ref(seq);
                if(msg.has("noteSize"))part.noteSize=msg.get("noteSize").getAsInt();
            }
            return body.length()==0&&!part.hasNote()?null:part;
        }
    }
    static final class Approval {
        final String client,event,agent,tool,reason,call;
        Approval(String client,JsonObject f){
            this.client=client;event=text(f,"eventId");agent=text(f,"agentId");
            JsonObject d=child(f,"request");tool=text(d,"toolName");call=text(d,"callId");
            String localized=text(child(d,"displayReason"),"zh");
            reason=localized.isEmpty()?text(d,"reason"):localized;
        }
    }
    interface Listener {
        void update(Part live,String status);
        void pending(Approval approval);
        void sync();
        void lost();
        default void completed(long seq){}
        default void other(String route,long seq,boolean done){}
        default void ready(long cursor){}
    }
    /** Match only publicly presented text/reasoning blocks. No replay metadata, signatures, or tool arguments. */
    static final class Fold {
        String attempt="";boolean thin;
        long next,revision=-1;
        final StringBuilder body=new StringBuilder(),reason=new StringBuilder();
        private String lastText="",lastSummary="";
        void reset(String id){
            attempt=id;thin=false;body.setLength(0);reason.setLength(0);next=0;
            lastText=lastSummary="";
            if(body.capacity()>65536)body.trimToSize();
            if(reason.capacity()>65536)reason.trimToSize();
        }
        Part current(){
            // Both builders only append within an attempt. Do not copy a completed
            // thought block again while subsequent answer fragments stream in.
            if(lastText.length()!=body.length())lastText=body.toString();
            if(lastSummary.length()!=reason.length())lastSummary=reason.toString();
            Part p=new Part("a"+attempt,false,lastText,thin?"":lastSummary);
            return thin?p.ref(-1):p;
        }
        void add(String type,String delta) {
            if("summary-ref".equals(type)){
                if(!thin&&!delta.isEmpty()){thin=true;reason.append('1');}
                return;
            }
            StringBuilder dst;
            if("text-delta".equals(type)||"text-chunks".equals(type))dst=body;
            else if("reasoning-delta".equals(type)||"reasoning-chunks".equals(type))dst=reason;
            else return;
            if(delta.length()>2_000_000-body.length()-reason.length())throw new IllegalArgumentException();
            dst.append(delta);
        }
        void begin(JsonObject baseline){
            JsonObject a=child(baseline,"activeAttempt");reset(text(a,"attemptId"));
            revision=baseline.has("revision")?baseline.get("revision").getAsLong():-1;
            if(attempt.isEmpty())return;
            next=a.get("nextIndex").getAsLong();
            for(JsonElement group:a.getAsJsonArray("stream")){
                JsonObject g=group.getAsJsonObject();
                if(g.has("texts"))for(JsonElement t:g.getAsJsonArray("texts"))add(text(g,"type"),t.getAsString());
            }
        }
        boolean accept(JsonObject f){
            String k=text(f,"type"),id=text(f,"attemptId");
            long n=f.get("revision").getAsLong();
            if(n<=revision)return false;
            revision=n;
            if("start".equals(k)){reset(id);return true;}
            if(!attempt.equals(id)||id.isEmpty()||next!=f.get("index").getAsLong())throw new IllegalStateException();
            if("chunk".equals(k)){
                next++;
                JsonObject c=child(f,"chunk");
                int before=body.length()+reason.length();
                add(text(c,"type"),text(c,"text"));return body.length()+reason.length()!=before;
            }
            return false;
        }
    }
    private final String sid,route,stream=UUID.randomUUID().toString(),events=UUID.randomUUID().toString();
    private final Fold fold=new Fold();
    private volatile Listener listener;
    void handoff(Listener next){listener=next;if(approval!=null)next.pending(approval);}
    private final Transport.Stream socket;
    private String client="";
    private volatile boolean closed;
    private volatile Approval approval;
    private volatile boolean running,ready;
    private volatile long lastChunk;
    // The feed pushes changes. Poll only as a fallback for missed signals and
    // half-open links. Leases, approvals and silent generation retain fast checks.
    static int pollDelay(Follow feed,Snapshot s,boolean granted){
        if(feed==null)return 3100;
        if(!feed.ready||!feed.socket.isOpen()||feed.closed)return 2400;
        if(granted)return s.locked?2400:3500;
        if(!s.locked)return feed.running?2400:11000;
        long chunk=feed.lastChunk;
        return s.running&&feed.running&&chunk!=0&&System.nanoTime()-chunk<1200000000L
                &&feed.approval==null?4300:2400;
    }
    private long lastEmit;
    private int emitted;
    private final long opening;
    private final java.util.Map<String,String> waiting=new java.util.HashMap<>();
    private static final java.util.LinkedHashMap<String,Long> pendingEnd=new java.util.LinkedHashMap<>();
    static synchronized void retain(String route,long cursor){
        pendingEnd.put(route,cursor);
        while(pendingEnd.size()>2)pendingEnd.remove(pendingEnd.keySet().iterator().next());
    }
    static synchronized void drop(String route){pendingEnd.remove(route);}
    private void previous(Host h,JsonArray frames){
        if(!h.state.completionV1||!h.ticket.isEmpty())return;
        String prefix=h.state.route("");
        synchronized(Follow.class){
            pendingEnd.remove(route);
            for(java.util.Map.Entry<String,Long> old:pendingEnd.entrySet()){
                if(!old.getKey().startsWith(prefix))continue;
                String id=UUID.randomUUID().toString();waiting.put(id,old.getKey());
                JsonObject view=obj("address",obj("kind","session","sessionId",old.getKey().substring(prefix.length())),
                                   "assistantStream",false,"maxMessages",4);
                frames.add(obj("type","open","streamId",id,"endpoint","session/follow",
                    "payload",obj("args",obj("request",view,"completionAfter",old.getValue()))));
            }
        }
    }
    Follow(Host h,Snapshot seen,Listener target) throws IOException {this(h,seen,target,false,"");}
    Follow(Host h,Snapshot seen,Listener target,boolean thin,String note) throws IOException {
        if(!h.state.paired()||!h.state.route(seen.id).equals(seen.route)||!seen.id.equals(h.state.sid))throw new Failure("请重新选择会话。");
        sid=seen.id;route=seen.route;opening=seen.cursor;listener=target;
        JsonArray frames=new JsonArray();
        JsonObject request=obj("address",obj("kind","session","sessionId",sid),"assistantStream",true,"maxMessages",12);
        JsonObject args=obj("request",request);
        if(thin&&h.state.summaryV1)args.addProperty("thin",true);
        if(thin&&h.state.summaryV1&&!note.isEmpty())args.addProperty("note",note);
        JsonObject packet=obj("args",args);
        if(!h.ticket.isEmpty())packet.addProperty("ticket",h.ticket);
        frames.add(obj("type","open","streamId",stream,"endpoint","session/follow","payload",packet));
        frames.add(obj("type","open","streamId",events,"endpoint","$events","payload",obj("args",obj())));
        previous(h,frames);
        socket=Transport.forState(h.state).feed(frames,msg->{
            try{if(!closed)receive(msg);}catch(RuntimeException problem){disconnect();}
        },this::disconnect);
    }
    void start(){socket.start();}
    private synchronized void disconnect(){
        if(!closed){close();listener.lost();}
    }
    public synchronized void close(){
        if(closed)return;
        closed=true;approval=null;running=false;
        socket.close();
    }
    boolean healthy(){return ready&&!closed&&socket.isOpen();}
    boolean running(){return running&&!closed;}
    boolean belongsTo(Host.State state){return sid.equals(state.sid)&&route.equals(state.route(sid));}
    boolean current(Approval a){return !closed&&socket.isOpen()&&a!=null&&a==approval&&sid.equals(a.agent);}
    private void receive(JsonObject msg){
        String id=text(msg,"streamId");
        if(waiting.containsKey(id)){
            JsonObject x=child(msg,"value");
            if("item".equals(text(msg,"type"))&&"settled".equals(text(x,"type"))&&x.has("seq")){
                String ended=waiting.remove(id);drop(ended);
                listener.other(ended,x.get("seq").getAsLong(),flag(x,"done",true));
            }
            return;
        }
        if(!events.equals(id)&&!stream.equals(id))return;
        if(!"item".equals(text(msg,"type"))){disconnect();return;}
        JsonObject value=child(msg,"value");
        String type=text(value,"type");
        if(events.equals(id)){
            if("ready".equals(type))client=text(value,"clientId");
            if("cancel".equals(type)&&approval!=null&&approval.event.equals(text(value,"eventId"))){
                approval=null;listener.pending(null);listener.sync();
            }
            if("waterfall".equals(type)&&"approval/request".equals(text(value,"event"))&&
               sid.equals(text(value,"agentId"))&&!client.isEmpty()&&!text(value,"eventId").isEmpty()){
                approval=new Approval(client,value);listener.pending(approval);
            }
            return;
        }
        if("snapshot".equals(type)){
            fold.begin(child(value,"assistantStream"));emitted=fold.body.length()+fold.reason.length();lastEmit=0;
            if(!fold.attempt.isEmpty()){running=true;listener.update(fold.current(),"正在生成");}
            ready=true;listener.ready(value.get("cursor").getAsLong());
            if(value.has("last")&&value.get("last").getAsLong()>opening)listener.completed(value.get("last").getAsLong());
            if(value.get("cursor").getAsLong()!=opening)listener.sync();
        }else if("assistant-stream".equals(type)){
            JsonObject f=child(value,"frame");
            boolean changed=fold.accept(f);
            if(changed){
                running=true;
                int length=fold.body.length()+fold.reason.length();
                long now=System.nanoTime();lastChunk=now;
                if(length==0){emitted=0;lastEmit=0;}
                // Batch snapshots before copying the StringBuilders, not just on the UI thread.
                long gap=length<512?0:length<4096?48000000L:length<16000?96000000L:200000000L;
                if(length>0&&(lastEmit==0||now-lastEmit>=gap)){
                    lastEmit=now;emitted=length;listener.update(fold.current(),fold.body.length()>0?"正在生成":"正在思考");
                }
            }else if("end".equals(text(f,"type"))){
                boolean dropped="abandoned".equals(text(child(f,"outcome"),"kind"));
                if(!dropped&&emitted<fold.body.length()+fold.reason.length())listener.update(fold.current(),"正在生成");
                fold.reset("");emitted=0;lastEmit=0;
                if(dropped)listener.update(null,"正在核对结果");
                listener.sync();
            }
        }else if("event".equals(type)){
            JsonObject e=child(value,"event");
            String kind=text(e,"type");
            if("turn/start".equals(kind)){running=true;listener.sync();}
            else if("turn/end".equals(kind)){
                running=false;drop(route);
                if("completed".equals(text(child(child(e,"data"),"reason"),"kind"))&&e.has("seq"))listener.completed(e.get("seq").getAsLong());
                listener.sync();
            }
            else if("assistant/message".equals(kind)||"user/message".equals(kind))listener.sync();
            else if(kind.startsWith("tool/"))listener.update(null,kind.endsWith("end")?"工具执行完成":"工具执行中");
            else if("approval/decided".equals(kind)){approval=null;listener.pending(null);listener.sync();}
        }
    }
}
