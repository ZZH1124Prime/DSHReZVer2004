package io.github.dshrezver2004.phone;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import javax.net.ssl.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.handshake.ServerHandshake;
import static io.github.dshrezver2004.phone.Host.*;

/** One authenticated TLS stream per endpoint, multiplexed over any reliable duplex carrier.
 * A first-contact probe always aborts the handshake. The caller must verify the
 * fingerprint against the desktop before connecting, even after discovery.
 */
final class Nearby extends Transport {
    static final int PORT=32085;
    static final String NSD="_dshrez._tcp",NAME="nearby.home.arpa",PATH="/rez/v1";
    static final UUID SERVICE=UUID.fromString("bc74bd58-ba87-4f51-94c4-f839cca15ebe");
    interface Connector {Socket dial(String address)throws IOException;}
    static volatile Connector bluetooth=address->{throw new Failure("蓝牙不可用。");};
    static volatile Connector lan=address->{
        Socket socket=new Socket(Proxy.NO_PROXY);
        try{socket.connect(new InetSocketAddress(InetAddress.getByName(address),PORT),6000);return socket;}
        catch(IOException e){socket.close();throw e;}
    };
    // Cancellation cannot wait on guard: a dial may own that monitor until
    // RFCOMM, TLS or WebSocket negotiation finishes. Close only captured handles.
    private static final AtomicLong epoch=new AtomicLong();
    private static final ConcurrentMap<Closeable,Long> opening=new ConcurrentHashMap<>();
    private static final ExecutorService aborter=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"close-dial");t.setDaemon(true);return t;
    });
    static long currentAttempt(){return epoch.get();}
    static void watchOpening(Closeable socket,long stamp)throws IOException{
        opening.put(socket,stamp);
        if(stamp!=epoch.get()){
            opening.remove(socket);socket.close();throw new InterruptedIOException();
        }
    }
    static void endOpening(Closeable socket){opening.remove(socket);}
    static void cancelOpening(){
        long now=epoch.incrementAndGet();
        opening.forEach((socket,stamp)->{
            if(stamp<now&&opening.remove(socket,stamp))aborter.execute(()->{
                try{socket.close();}catch(IOException ignored){}
            });
        });
    }
    // A carrier supplies only a reliable duplex byte stream. All carriers
    // enter the same pinned TLS handshake, admission and receipt protocol.
    interface Carrier {
        String normalize(String target)throws Failure;
        Socket dial(String target,String pin)throws IOException;
        default Socket dial(String target,String pin,P2p.Route route)throws IOException{return dial(target,pin);}
        default boolean requiresPin(){return false;}
    }
    private static final Map<String,Carrier> carriers=new ConcurrentHashMap<>();
    static void register(String scheme,Carrier carrier){
        if(!scheme.matches("[a-z][a-z0-9-]{0,15}")||"https".equals(scheme)||
            carriers.putIfAbsent(scheme,Objects.requireNonNull(carrier))!=null)
            throw new IllegalArgumentException("Invalid or duplicate carrier");
    }
    private static String scheme(String value){
        int i=value.indexOf("://");return i<0?"":value.substring(0,i);
    }
    static boolean local(String value){return carriers.containsKey(scheme(value));}
    static boolean validRelay(String origin){
        return origin.length()<=261&&origin.matches("https://(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?[.])+[a-z]{2,63}");
    }
    interface Relay{Socket dial(String name,String pin)throws IOException;}
    static volatile Relay relay=(n,p)->{throw new Failure("中继不可用。");};
    static {
        register("p2p",new P2p());
        register("lan",new Carrier(){
            public String normalize(String a)throws Failure{
                if(a.matches("(?:[0-9]{1,3}[.]){3}[0-9]{1,3}")){
                    String[] parts=a.split("[.]");int[] b=new int[4];
                    for(int i=0;i<4;i++){
                        b[i]=Integer.parseInt(parts[i]);if(b[i]>255||!Integer.toString(b[i]).equals(parts[i]))throw new Failure("局域网地址无效。");
                    }
                    if(b[0]==10||b[0]==172&&b[1]>=16&&b[1]<=31||b[0]==192&&b[1]==168)return a;
                }
                throw new Failure("请选择蓝牙设备或输入电脑的局域网 IPv4 地址。");
            }
            public Socket dial(String a,String pin)throws IOException{return lan.dial(a);}
        });
        register("bt",new Carrier(){
            public String normalize(String a)throws Failure{
                if(!a.matches("(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}"))throw new Failure("蓝牙地址无效。");
                return a.toUpperCase(Locale.ROOT);
            }
            public Socket dial(String a,String pin)throws IOException{return bluetooth.dial(a);}
        });
        register("relay",new Carrier(){
            public String normalize(String a)throws Failure{
                if(!validRelay("https://"+a))throw new Failure("中继地址无效。");return a;
            }
            public boolean requiresPin(){return true;}
            public Socket dial(String a,String pin)throws IOException{return relay.dial(a,pin);}
        });
    }
    static String endpoint(String value)throws Failure{
        String type=scheme(value);
        String target=type.isEmpty()?value:value.substring(type.length()+3);
        if(type.isEmpty())type="lan";
        Carrier carrier=carriers.get(type);
        if(carrier==null)throw new Failure("连接方式无效。");
        return type+"://"+carrier.normalize(target);
    }
    static String input(String value)throws Failure{
        String a=value.trim();return a.startsWith("https://")?origin(a):endpoint(a);
    }
    static final class Fingerprint extends IOException {
        final String pin;
        Fingerprint(String pin){this.pin=pin;}
        String display(){return pin.substring(0,32).toUpperCase(Locale.ROOT).replaceAll("(.{4})","$1 ").trim();}
    }
    private static final class Verifier implements X509TrustManager {
        final String expected;
        volatile String observed;
        Verifier(String pin){expected=pin;}
        public void checkClientTrusted(X509Certificate[] chain,String alg)throws CertificateException{throw new CertificateException();}
        public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
        public void checkServerTrusted(X509Certificate[] chain,String alg)throws CertificateException{
            if(chain==null||chain.length!=1)throw new CertificateException();
            try{
                X509Certificate leaf=chain[0];
                leaf.checkValidity();leaf.verify(leaf.getPublicKey());
                if(!leaf.getSubjectX500Principal().getName().equals("CN="+NAME))throw new CertificateException();
                StringBuilder hex=new StringBuilder();
                for(byte value:MessageDigest.getInstance("SHA-256").digest(leaf.getEncoded()))hex.append(String.format(Locale.ROOT,"%02x",value&255));
                observed=hex.toString();
                if(!observed.equals(expected))throw new CertificateException();
            }catch(GeneralSecurityException e){throw new CertificateException("Invalid link identity");}
        }
    }
    static void probe(String address)throws IOException{
        try(SSLSocket ignored=secure(address,"",null)){throw new IOException("Unverified identity");}
    }
    private static SSLSocket secure(String address,String pin,P2p.Route route)throws IOException{
        String value=endpoint(address);
        String type=scheme(value);
        Carrier adapter=carriers.get(type);
        if(adapter.requiresPin()&&!pin.matches("[a-f0-9]{64}"))throw new Failure("请先核对电脑指纹。");
        long stamp=currentAttempt();
        Socket carrier=adapter.dial(value.substring(type.length()+3),pin,route);
        watchOpening(carrier,stamp);
        Verifier verifier=new Verifier(pin);
        try{
            SSLContext ctx=SSLContext.getInstance("TLS");
            ctx.init(null,new TrustManager[]{verifier},null);
            SSLSocket s=(SSLSocket)ctx.getSocketFactory().createSocket(carrier,NAME,443,true);
            s.setSoTimeout(7500);s.startHandshake();
            if(!pin.equals(verifier.observed))throw new SSLHandshakeException("Unverified peer");
            s.setSoTimeout(0);return s;
        }catch(Exception e){
            try{carrier.close();}catch(IOException ignored){}
            if(verifier.observed!=null&&!verifier.observed.equals(pin)){
                if(pin.isEmpty())throw new Fingerprint(verifier.observed);
                throw new Failure("电脑连接指纹已变化，已阻止连接。");
            }
            if(e instanceof IOException)throw (IOException)e;
            throw new IOException("TLS");
        }finally{endOpening(carrier);}
    }
    // A queued observer is cheap; connecting is not. Never spawn one thread per tap.
    private static final ThreadPoolExecutor IO=new ThreadPoolExecutor(0,1,12,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(2),r->{Thread t=new Thread(r,"nearby");t.setDaemon(true);return t;});
    // Only a foreground read may probe an otherwise silent connection. Mutating
    // requests always keep their original receipt deadline, even after a lost ping.
    static volatile boolean foreground;
    static volatile java.util.function.BiConsumer<String,String> idleLoss;
    static boolean probeSafe(String route,JsonObject packet){
        switch(route){
            case "/api/session/state":case "/api/session/list":
            case "/api/session/projections":case "/api/session/page":return true;
            case "/api/rez/mode":
                String action=text(child(child(packet,"payload"),"args"),"action");
                return action.equals("capabilities")||action.equals("status")||action.equals("sync")||action.equals("receipt");
            default:return false;
        }
    }
    static final class Unavailable extends IOException {
        Unavailable(IOException cause){super("Link unavailable",cause);}
    }
    private static final Map<String,Peer> connections=new LinkedHashMap<>();
    private static final Object guard=new Object();
    // Invoked on the serial I/O executor, never Android's main thread.
    static void idle(){keepOnly("");}
    static void keepOnly(String endpoint){
        synchronized(guard){
            Iterator<Map.Entry<String,Peer>> it=connections.entrySet().iterator();
            while(it.hasNext()){
                Map.Entry<String,Peer> item=it.next();
                if(!endpoint.equals(item.getKey())){item.getValue().shutdown();it.remove();}
            }
        }
    }
    private static Peer peer(String endpoint,String pin,P2p.Route route)throws IOException{
        synchronized(guard){
            Peer p=connections.get(endpoint);
            if(p!=null&&!p.failed&&!p.carrier.isClosed()&&p.isOpen()&&p.pin.equals(pin)&&!pin.isEmpty())return p;
            if(p!=null){connections.remove(endpoint);p.shutdown();}
            while(connections.size()>=2)connections.remove(connections.keySet().iterator().next()).shutdown();
            long stamp=currentAttempt();
            SSLSocket tls=secure(endpoint,pin,route);
            watchOpening(tls,stamp);
            p=new Peer(tls,pin,endpoint.startsWith("bt://"));p.address=endpoint;
            try{
                if(!p.connectBlocking(6,TimeUnit.SECONDS))throw new IOException("Channel closed");
                connections.put(endpoint,p);
                return p;
            }catch(Exception e){p.shutdown();throw new IOException("Channel unavailable");}
            finally{endOpening(tls);}
        }
    }
    // A large unfragmented history frame can keep a pong queued behind it.
    // Count decrypted incomplete-frame bytes only. Leave validation, limits
    // and message delivery to the original RFC 6455 implementation.
    private static final class ReadDraft extends Draft_6455 {
        final AtomicLong partial;
        ReadDraft(AtomicLong partial){super(Collections.emptyList(),9*1024*1024);this.partial=partial;}
        @Override public ReadDraft copyInstance(){return new ReadDraft(partial);}
        @Override public List<org.java_websocket.framing.Framedata> translateFrame(java.nio.ByteBuffer data)
                throws org.java_websocket.exceptions.InvalidDataException {
            int at=data.position();
            List<org.java_websocket.framing.Framedata> frames=super.translateFrame(data);
            if(frames.isEmpty())partial.addAndGet(data.position()-at);
            return frames;
        }
    }
    // An expired history read is not evidence of a broken connection.
    static final class ReadTimeout extends SocketTimeoutException {}
    private static final class Request extends CompletableFuture<JsonObject> {
        final boolean sliced;
        StringBuilder page;
        volatile int count;int received;
        Request(boolean allowed){sliced=allowed;}
        void receive(JsonObject msg){
            if(msg.has("part")){
                String piece=text(msg,"part");
                if(!sliced||piece.isEmpty()||piece.length()>4096||msg.get("n").getAsInt()!=count||
                    count>=1550||!msg.get("last").getAsJsonPrimitive().isBoolean())throw new IllegalArgumentException();
                if(page==null)page=new StringBuilder();
                if(page.length()+piece.length()>6291456)throw new IllegalArgumentException();
                page.append(piece);count++;
                if(flag(msg,"last",true))complete(null);
            }else{
                if(page!=null||!msg.has("status")||!msg.has("body")||!msg.get("body").isJsonObject())throw new IllegalArgumentException();
                complete(msg);
            }
        }
    }
    private static final class Peer extends WebSocketClient {
        final SSLSocket carrier;
        final String pin;
        final ConcurrentHashMap<String,Request> requests=new ConcurrentHashMap<>();
        volatile Feed stream;
        volatile long lastInbound;
        final AtomicLong partial;
        boolean radio;
        String address;
        volatile boolean failed,closing;
        Peer(SSLSocket s,String pin,boolean radio){this(s,pin,new ReadDraft(new AtomicLong()));this.radio=radio;}
        private Peer(SSLSocket s,String pin,ReadDraft draft){
            super(URI.create("wss://"+NAME+PATH),draft,Collections.emptyMap(),6000);
            partial=draft.partial;
            this.pin=pin;carrier=s;setSocket(s);setConnectionLostTimeout(22);
        }
        public void onOpen(ServerHandshake response){}
        public void onClose(int code,String reason,boolean remote){fail();}
        public void onError(Exception e){fail();}
        void shutdown(){closing=true;try{carrier.close();}catch(IOException ignored){}fail();}
        synchronized void fail(){
            if(failed)return;failed=true;
            for(CompletableFuture<JsonObject> pending:requests.values())pending.completeExceptionally(new IOException("Link closed"));
            Feed f=stream;if(f!=null)f.lost();else if(!closing){java.util.function.BiConsumer<String,String> report=idleLoss;if(report!=null)report.accept(address,pin);}
        }
        volatile long pongs;
        @Override public void onWebsocketPong(org.java_websocket.WebSocket s,org.java_websocket.framing.Framedata frame){
            super.onWebsocketPong(s,frame);pongs++;
        }
        @Override public void onMessage(java.nio.ByteBuffer bad){shutdown();}
        JsonObject await(Request r,boolean probe,boolean page,long sent)
                throws InterruptedException,ExecutionException,TimeoutException,ReadTimeout {
            long bytes=partial.get(),initialPongs=pongs;
            if(probe&&foreground){
                try{return r.get(1600,TimeUnit.MILLISECONDS);}
                catch(TimeoutException slow){
                    long seen=pongs;
                    for(int n=0;n<2&&foreground&&seen==pongs;n++){
                        if(r.isDone())return r.get();
                        sendPing();
                        try{return r.get(1600,TimeUnit.MILLISECONDS);}
                        catch(TimeoutException missing){
                            if(n==1&&foreground&&seen==pongs&&(!page||r.count==0&&partial.get()==bytes)){
                                if(radio)break;
                                throw missing;
                            }
                        }
                    }
                }
            }
            long deadline=sent+TimeUnit.SECONDS.toNanos(13),cap=sent+TimeUnit.SECONDS.toNanos(120);
            int blocks=0;
            while(true){
                try{return r.get(Math.max(0,deadline-System.nanoTime()),TimeUnit.NANOSECONDS);}
                catch(TimeoutException slow){
                    if(!page){
                        if(probe&&pongs!=initialPongs)throw new ReadTimeout();
                        throw slow;
                    }
                    // Only progress on this specific request buys another interval.
                    // Other calls and live chat cannot keep a dead page alive.
                    long now=System.nanoTime();
                    if(now>=cap||blocks==r.count&&(r.sliced||bytes==partial.get())){
                        if(pongs!=initialPongs||r.count>0||partial.get()!=bytes)throw new ReadTimeout();
                        throw slow;
                    }
                    blocks=r.count;bytes=partial.get();deadline=Math.min(cap,now+TimeUnit.SECONDS.toNanos(13));
                }
            }
        }
        public void onMessage(String raw){
            lastInbound=System.nanoTime();
            try{
                JsonObject msg=JsonParser.parseString(raw).getAsJsonObject();String id=text(msg,"id");
                Request r=requests.get(id);
                if(r!=null){r.received+=Pages.Budget.utf8(raw);r.receive(msg);return;}
                Feed f=stream;
                if(f!=null&&f.id.equals(id)&&!f.closed){
                    if(msg.has("item"))f.receive.accept(msg.getAsJsonObject("item"));
                    else f.lost();
                }
            }catch(RuntimeException e){shutdown();}
        }
        Reply post(String route,JsonObject packet,String cookie)throws IOException{
            String id=UUID.randomUUID().toString();
            boolean page="/api/session/page".equals(route);
            Request r=new Request(page&&child(child(packet,"payload"),"args").has("window"));requests.put(id,r);
            try{
                long sent=System.nanoTime();
                send(obj("v",1,"id",id,"kind","post","cookie",cookie,"route",route,"body",packet).toString());
                JsonObject m=await(r,probeSafe(route,packet),page||"/api/session/list".equals(route),sent);
                if(m==null)return new Reply(200,JsonParser.parseString(r.page.toString()).getAsJsonObject(),"",r.received);
                String issued=text(m,"issued");
                if(!issued.isEmpty())issued=remoteCookie(Collections.singletonMap("Set-Cookie",Collections.singletonList(issued)));
                return new Reply(m.get("status").getAsInt(),child(m,"body"),issued,r.received);
            }catch(TimeoutException e){shutdown();throw new SocketTimeoutException();}
            catch(ExecutionException|InterruptedException|RuntimeException e){shutdown();throw new IOException("No receipt");}
            finally{requests.remove(id);}
        }
    }
    // Never dial, close, switch or health-check a busy socket for the meter.
    // Returning to the chat invalidates the generation even for an in-flight read.
    static void measure(State state,java.util.function.BooleanSupplier visible){
        Peer p;
        synchronized(guard){p=connections.get(state.endpoint);}
        if(p==null||!p.pin.equals(state.pin)||p.failed||!p.isOpen()||!p.requests.isEmpty()||
            p.stream!=null&&System.nanoTime()-p.lastInbound<3_500_000_000L||!visible.getAsBoolean())return;
        String id=UUID.randomUUID().toString(),op="rez/mode";
        Request r=new Request(false);
        JsonObject request=obj("type","client-request","rpcId",id,"method",op,"payload",obj("args",obj("action","quality")));
        p.requests.put(id,r);
        try{
            if(!visible.getAsBoolean()||p.requests.size()!=1)return;
            long start=System.nanoTime();
            p.send(obj("v",1,"id",id,"kind","post","cookie",state.cookie,"route","/api/"+op,"body",request).toString());
            JsonObject reply=child(r.get(3500,TimeUnit.MILLISECONDS),"body"),result=child(reply,"result");
            if(visible.getAsBoolean()&&id.equals(text(reply,"rpcId"))&&flag(result,"ok",true)&&text(child(result,"value"),"sample").length()==8192){
                Pages.Budget b=Pages.Budget.of(state);b.begin();b.end(start,r.received);
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(Exception ignored){/* A missed optional observation never disconnects a device. */}
        finally{p.requests.remove(id);}
    }
    private final class Feed implements Stream {
        final JsonArray frames;final Consumer<JsonObject> receive;final Runnable disconnected;
        final String id=UUID.randomUUID().toString();
        volatile Peer link;volatile boolean closed;
        Feed(JsonArray frames,Consumer<JsonObject> receive,Runnable lost){this.frames=frames;this.receive=receive;disconnected=lost;}
        public void start(){
            try{IO.execute(()->{
                try{
                    if(closed)return;
                    Peer p=peer(state.endpoint,state.pin,state.quic);
                    synchronized(this){
                        if(closed)return;
                        link=p;p.stream=this;
                        p.send(obj("v",1,"kind","open","id",id,"cookie",state.cookie,"body",frames).toString());
                    }
                }catch(Exception e){lost();}
            });}catch(RejectedExecutionException full){lost();}
        }
        void lost(){if(!closed)disconnected.run();}
        public boolean isOpen(){return !closed&&link!=null&&!link.failed&&link.isOpen()&&link.stream==this;}
        public synchronized void close(){
            closed=true;
            if(link!=null&&link.stream==this){
                link.stream=null;
                try{link.send(obj("v",1,"kind","close","id",id).toString());}catch(RuntimeException ignored){}
            }
        }
    }
    Nearby(State state){super(state);}
    Reply post(String route,JsonObject packet,boolean auth)throws IOException{
        long stamp=currentAttempt();
        try{
            Peer active=peer(state.endpoint,state.pin,state.quic);
            boolean read=probeSafe(route,packet)||route.startsWith("/pairing/")||route.endsWith("/reportRecognition");
            if(read)watchOpening(active.carrier,stamp);
            try{return active.post(route,packet,auth?state.cookie:"");}
            finally{if(read)endOpening(active.carrier);}
        }
        catch(Failure|SSLException|Fingerprint|ReadTimeout refused){throw refused;}
        catch(IOException lost){if(stamp!=currentAttempt())throw new InterruptedIOException();throw new Unavailable(lost);}
    }
    Stream feed(JsonArray frames,Consumer<JsonObject> receive,Runnable lost){return new Feed(frames,receive,lost);}
}
