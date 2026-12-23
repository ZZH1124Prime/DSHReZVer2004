package io.github.dshrezver2004.phone;
import java.io.*;
import java.net.*;
import java.util.Arrays;import java.util.UUID;
import static io.github.dshrezver2004.phone.Smoke.*;
/** Real signed-admission path with a loopback carrier substitute. No physical radios. */
public final class LinkCheck {
    static void attachmentRound(Host h,String id)throws Exception{
        Host.Snapshot seen=finished(h,id);
        check(h.state.attachmentsV1&&h.state.summaryV1&&h.state.searchV1);
        check(h.rpc("rez/mode",Host.obj("action","draft-models")).has("providers"));
        System.out.println("Synthetic Host selection "+seen.provider+" "+seen.model);
        Parts.FilePart note=new Parts.FilePart("接收记录-测试.txt",("合成内容"+new String(new char[1100000]).replace((char)0,'1')).getBytes("UTF-8"));
        Parts.FilePart picture=new Parts.FilePart("测试图.png",java.util.Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="));
        check(h.rpc("rez/mode",note.meta(id)).get("offset").getAsInt()==0);
        check(h.rpc("rez/mode",note.part(id,0)).get("offset").getAsInt()==Parts.CHUNK);
        Nearby.idle();h=reopen();h.identify();
        check(h.rpc("rez/mode",note.meta(id)).get("offset").getAsInt()==Parts.CHUNK);
        try{h.rpc("rez/mode",note.part(id,0));throw new AssertionError("duplicate offset");}catch(Host.Failure ok){}
        System.out.println("PASS interrupted upload resumed on authenticated byte offset; stale offset refused");
        try{
            h.submit(seen,"取消",true,Arrays.asList(note,picture),()->false);throw new AssertionError("canceled upload sent");
        }catch(InterruptedIOException cancelled){check(!h.state.uncertain());}
        try{h.rpc("rez/mode",note.meta("unknown-session"));throw new AssertionError("wrong session");}
        catch(Host.Failure expected){}
        Observer remote=new Observer();
        try(Follow feed=new Follow(h,seen,remote,true,"")){
            feed.start();Thread.sleep(250);desktop("DESKTOP-MESSAGE");remote.waitFor(1);
            check(!remote.lost&&remote.data.get(0).thought.isEmpty());
        }
        try{h.submit(seen,"outdated phone",true);throw new AssertionError("competing prompt");}
        catch(Host.Failure expected){check(!h.state.uncertain());}
        seen=finished(h,id);check(transcript(seen).contains("电脑端的新问题"));
        com.google.gson.JsonObject hits=h.rpc("rez/mode",Host.obj("action","search","query","电脑端的新问题","offset",0,"count",20));
        System.out.println("Native search: titleOnly="+hits.get("titleOnly")+" rows="+hits.getAsJsonArray("items").size());
        if("1".equals(System.getenv("QA_INDEX")))check(hits.getAsJsonArray("items").size()==1&&!Host.flag(hits,"titleOnly",true));
        int fetched=0;
        for(Follow.Part b:seen.parts){
            check(b.thought.isEmpty());
            for(long seq:b.notes){check(!h.summary(id,seq).isEmpty());fetched++;}
        }
        check(fetched>0);
        System.out.println("PASS collapsed remote history, separately fetched summaries="+fetched);
        System.out.println("PASS remote subscription got desktop turn, competing stale submit rejected with no mutation");
        h.submit(seen,"附件测试",true,Arrays.asList(note,picture),()->true);
        Host.Snapshot after=finished(h,id);
        check(transcript(after).contains("接收记录-测试.txt")&&transcript(after).contains("测试图.png"));
        try{h.submit(seen,"附件测试",true);throw new AssertionError("stale");}catch(Host.Failure ok){}
        check(!h.state.uncertain());
        Host.Snapshot current=h.read(id,1);int count=1;
        while(current.more&&count++<20){
            long bound=current.first;
            current=new HistorySource.Remote(h).earlier(after,1,bound);
            check(current.first>=0&&current.first<bound);
        }
        check(count>=3&&!current.more);
        System.out.println("PASS one RPC per cursor to the original message: "+count+" pages");
        System.out.println("PASS file and image receipts delivered to native prompt once; names recovered");
        check(h.state.completionV1);
        String route=h.state.route(id);
        Follow.retain(route,seen.cursor);
        check(h.newConversation(true));
        Host.Snapshot empty=h.read(h.state.sid,6);
        Observer completion=new Observer();
        try(Follow events=new Follow(h,empty,completion,true,"")){
            events.start();
            for(int i=0;i<100&&completion.prior.isEmpty();i++)Thread.sleep(30);
            check(route.equals(completion.prior)&&!completion.lost&&completion.data.isEmpty());
        }
        System.out.println("PASS separate completion-only subscription caught a missed end for the previous session without content");
    }
    static void guards(Host h,Nearby.Connector normal,String lan)throws Exception{
        Nearby.idle();
        Nearby.lan=a->{throw new javax.net.ssl.SSLHandshakeException("fixture");};
        try{h.reconnect(0);throw new AssertionError();}catch(javax.net.ssl.SSLHandshakeException expected){}
        check(h.state.endpoint.equals(lan));
        Nearby.lan=a->{throw new ConnectException();};
        h.state.lastGrant="fixture";
        try{h.reconnect(0);throw new AssertionError();}catch(Nearby.Unavailable expected){}
        h.state.lastGrant="";h.state.change="in-flight";
        try{h.reconnect(0);throw new AssertionError();}catch(Nearby.Unavailable expected){}
        h.state.change="";Nearby.lan=normal;
        check(h.state.endpoint.equals(lan));
        System.out.println("PASS no fallback on TLS errors, active lease or pending mutation");
    }
    // Accelerated foreground/background cycles, still below the real Host quotas.
    static void endurance(Host h,String id,String lan,String bt)throws Exception{
        String route=h.state.route(id);Host.Snapshot page=finished(h,id);
        boolean longRun="30min".equals(System.getenv("QA_SOAK"));
        int rounds=longRun?30:10;
        for(int round=0;round<rounds;round++){
            long start=System.nanoTime();
            for(int k=0;k<20;k++){
                h.selectPath(k%2==0?bt:lan);
                check(route.equals(h.state.route(id)));
                if(k%3==0){
                    Observer o=new Observer();
                    try(Follow f=new Follow(h,page,o)){
                        f.start();
                        for(int j=0;j<80&&Follow.pollDelay(f,page,false)!=11000&&!o.lost;j++)Thread.sleep(25);
                        check(!o.lost&&Follow.pollDelay(f,page,false)==11000);
                    }
                }
                for(int i=0;i<10;i++)check(page.unchanged(h.live(id)));
                if(k%4==3){Nearby.foreground=false;Nearby.idle();Nearby.foreground=true;h=reopen();check(!h.reconnect(0));}
            }
            if(round==2||round==6){
                Observer o=new Observer();
                try(Follow f=new Follow(h,page,o)){
                    f.start();Thread.sleep(250);
                    h.submit(page,round==2?"Android stop":"Android 二",round==6);
                    o.waitFor(1);
                    if(round==2)h.stop(h.read(id,60));
                    page=finished(h,id);
                    check(!page.running&&page.checked==(round==2)&&!h.state.uncertain());
                }
            }
            boolean connected=longRun&&round%2==1;
            Observer observer=new Observer();
            try(Follow idle=connected?new Follow(h,page,observer):null){
                if(connected)idle.start();
                else{Nearby.foreground=false;Nearby.idle();}
                Thread.sleep(560);
                desktop("MEASURE busy"+round);
                Thread.sleep(Math.max(6500,(longRun?60000:11400)-(System.nanoTime()-start)/1000000));
                desktop("MEASURE rest"+round);
                if(connected)check(!observer.lost&&Follow.pollDelay(idle,page,false)==11000&&page.unchanged(h.live(id)));
            }
            Nearby.foreground=true;h=reopen();h.identify();
            check(route.equals(h.state.route(id))&&page.cursor==h.read(id,60).cursor);
        }
        Nearby.idle();
        System.out.println("PASS "+rounds*200+" state checks, "+rounds*20+" channel switches, "+rounds*7+
            " feed reopenings, "+rounds*5+" pauses, stop + explicit continuation");
    }
    static void crash(Host h,String id)throws Exception{
        String route=h.state.route(id);
        Takeover lease=new Takeover(id);
        lease.request(h);h.ticket=lease.id;
        check(Takeover.active(lease.call(h,"status")));
        Host.Snapshot page=finished(h,id);
        Observer observer=new Observer();
        try(Follow f=new Follow(h,page,observer)){
            f.start();Thread.sleep(300);
            h.submit(page,"Android stop / crash",false);
            observer.waitFor(1);
            desktop("CRASH");
            observer.awaitLost();
        }
        try{h.live(id);throw new AssertionError("dead Host returned state");}
        catch(Host.Failure expected){check(!expected.unauthorized&&expected.getMessage().contains("503"));}
        desktop("CARRIER-OFF");
        Nearby.idle();
        h=reopen();
        check(h.ticket.isEmpty()&&!h.state.lastGrant.isEmpty());
        try{Takeover.reconcile(h);throw new AssertionError("offline lease reconciled");}
        catch(Nearby.Unavailable expected){check(h.state.paired()&&h.state.lastGrant.equals(lease.id)&&route.equals(h.state.route(id)));}
        System.out.println("PASS reachable adapter reports HTTP 503; dead link only reports unavailable, ticket not restored");
        desktop("RESTORE");
        long verify=System.nanoTime();
        Takeover.reconcile(h);h.reconnect(0);
        check(!Takeover.active(lease.call(h,"status"))&&h.state.lastGrant.isEmpty());
        Host.Snapshot after=finished(h,id);
        check(!after.running&&after.checked&&route.equals(after.route)&&after.status.contains("中断"));
        System.out.println("PASS mobile reread and lease reconciliation after readiness ms "+millis(verify));
        try{h.submit(after,"Do not replay",false);throw new AssertionError("cold replay");}
        catch(Host.Failure expected){check(expected.getMessage().contains("明确接续"));}
        check(h.live(id).get("cursor").getAsLong()==after.cursor);
        Nearby.idle();
        System.out.println("PASS interrupted stream, old grant expired, same paired mobile and session, checked continuation only");
    }
    static ConnectionInfo parse(String raw)throws IOException{
        return ConnectionInfo.read(new ByteArrayInputStream(raw.getBytes("UTF-8")));
    }
    static long millis(long t){return (System.nanoTime()-t)/1_000_000L;}
    static void roaming(Host h,String sid,String lan,String relay,String v6,Nearby.Connector normal)throws Exception{
        String identity=h.state.route(sid);
        Nearby.relay=(name,pin)->RelaySocket.open(URI.create("wss://[::1]:"+v6+"/dshrez/v1"),pin);
        Thread.sleep(900);
        h.selectPath(relay);h.selectPath(lan);
        Host.Snapshot seen=finished(h,sid);
        Observer first=new Observer();Follow feed=new Follow(h,seen,first);feed.start();Thread.sleep(330);
        h.submit(seen,"Android 带宽",false);first.waitFor(2);
        String attempt=first.data.get(1).key;
        long start=System.nanoTime();
        Nearby.idle();first.awaitLost();feed.close();
        Nearby.lan=a->{throw new ConnectException();};
        check(h.reconnect(0)&&relay.equals(h.state.endpoint)&&identity.equals(h.state.route(sid)));
        long connected=millis(start);
        Observer resumed=new Observer();feed=new Follow(h,h.read(sid,60),resumed);
        feed.start();resumed.waitFor(1);
        check(attempt.equals(resumed.data.get(0).key));
        long visible=millis(start);
        desktop("HOLD-ONCE");
        StringBuilder full=new StringBuilder();
        for(int i=0;i<160;i++){full.append(i).append(':');for(int j=0;j<1024;j++)full.append("示例-x");full.append('。');}
        String body=full.toString();
        for(int n=0;n<160&&!body.equals(resumed.data.get(resumed.data.size()-1).body);n++)Thread.sleep(80);
        check(body.equals(resumed.data.get(resumed.data.size()-1).body));
        System.out.println("PASS IPv4 LAN to IPv6 WSS identified_ms "+connected+" first_resumed_ms "+visible+
            " complete_ms "+millis(start)+" body_bytes "+body.getBytes("UTF-8").length+" updates "+resumed.data.size());
        feed.close();
        seen=finished(h,sid);
        desktop("SLOW-PAGE");start=System.nanoTime();
        seen=h.read(sid,24); // Actual initial window on the phone.
        System.out.println("PASS intact latest page at 192 KiB/s elapsed_ms "+millis(start));
        desktop("NORMAL");
        check(!seen.more&&!seen.locked&&!seen.checked&&seen.parts.get(seen.parts.size()-1).body.equals(body));
        long[] rpc=new long[10];
        for(int i=0;i<rpc.length;i++){start=System.nanoTime();h.live(sid);rpc[i]=millis(start);}
        Arrays.sort(rpc);System.out.println("PASS degraded WSS RPC median_ms "+rpc[5]+" max_ms "+rpc[9]);
        for(int i=0;i<3;i++){
            desktop("BYTES");start=System.nanoTime();
            h.submit(seen,"handoff "+i,false);
            System.out.println("PASS verified submission "+i+" elapsed_ms "+millis(start));
            desktop("BYTES");
            try{h.submit(seen,"stale",false);throw new AssertionError();}
            catch(Host.Failure stale){check(!h.state.uncertain());}
            seen=finished(h,sid);
        }
        desktop("DROP-ACK");
        try{h.submit(seen,"receipt-loss",false);throw new AssertionError("receipt not lost");}
        catch(Nearby.Unavailable lost){check(h.state.uncertain());}
        Nearby.idle();Nearby.lan=normal;h=reopen();check(h.state.uncertain());
        Nearby.relay=(name,pin)->{throw new ConnectException();};
        start=System.nanoTime();
        check(h.reconnect(0)&&lan.equals(h.state.endpoint)&&identity.equals(h.state.route(sid)));
        Host.Snapshot last=finished(h,sid);
        check(!h.state.uncertain()&&transcript(last).contains("receipt-loss"));
        System.out.println("PASS dropped post-commit receipt, offline restart back to LAN ms "+millis(start));
        desktop("STALL");start=System.nanoTime();
        try{
            h.session("page",Host.obj("address",Host.obj("kind","session","sessionId",sid),
                         "throughSeq",last.cursor,"maxMessages",24));
            throw new AssertionError("disconnected history read accepted");
        }catch(Nearby.Unavailable expected){check(millis(start)<10000&&!h.state.uncertain());}
        System.out.println("PASS silent page still bounded by fast foreground probe ms "+millis(start));
        desktop("RESUME");Nearby.idle();
    }
    public static void main(String[] args)throws Exception{
        Thread.setDefaultUncaughtExceptionHandler((t,e)->{e.printStackTrace();System.exit(1);});
        Nearby.foreground=true;
        check(!Nearby.probeSafe("/api/session/prompt",Host.obj())&&!Nearby.probeSafe("/api/session/cancel",Host.obj()));
        check(!Nearby.probeSafe("/api/rez/mode",Host.obj("payload",Host.obj("args",Host.obj("action","apply")))));
        int port=Integer.parseInt(args[0]);
        Nearby.Connector normal=a->new Socket("127.0.0.1",port);
        Nearby.lan=normal;
        Nearby.bluetooth=a->{
            Socket mock=normal.dial(a);
            return Duplex.wrap(mock,mock.getInputStream(),mock.getOutputStream());
        };
        // Matching trust anchor, incorrect hostname. Do this before giving the
        // transport any device material, even the synthetic room identifier.
        try(Socket wrong=RelaySocket.open(URI.create("wss://localhost:"+args[2]+"/dshrez/v1"),
                                        String.join("",java.util.Collections.nCopies(64,"0")))){
            throw new AssertionError("relay accepted mismatched hostname");
        }catch(javax.net.ssl.SSLException expected){}
        System.out.println("PASS outer relay TLS rejected a trusted certificate for the wrong host");
        Nearby.relay=(name,pin)->RelaySocket.open(URI.create("wss://127.0.0.1:"+args[2]+"/dshrez/v1"),pin);
        String lan="lan://192.168.99.2",bt="bt://88:AA:BB:CC:DD:EE";
        for(String bad:new String[]{"172.32.0.1","127.0.0.1","8.8.8.8","10.1.2.3/","bt://invalid","192.168.0.1:4000","10.0.00.8","http://a"})
            try{Nearby.input(bad);throw new AssertionError();}catch(Host.Failure good){}
        com.google.gson.JsonObject spec=com.google.gson.JsonParser.parseString(replies.readLine()).getAsJsonObject();
        check(spec.get("version").getAsInt()==1&&spec.get("port").getAsInt()==Nearby.PORT);
        check(Nearby.PATH.equals(Host.text(spec,"path"))&&Nearby.NAME.equals(Host.text(spec,"serverName")));
        check(Nearby.NSD.equals(Host.text(spec,"service"))&&Nearby.SERVICE.toString().equals(Host.text(spec,"rfcomm")));
        String secret=replies.readLine();
        try{Host.authenticate(lan,secret.toCharArray(),"");throw new AssertionError();}
        catch(Nearby.Fingerprint first){check(args[1].equals(first.pin));}
        try{Host.authenticate(lan,secret.toCharArray(),"",UUID.randomUUID().toString());throw new AssertionError();}
        catch(Host.Failure ok){check(ok.getMessage().contains("指纹"));}
        System.out.println("PASS unverified and changed TLS identities rejected before enrollment");
        try{Host.authenticate(lan,UUID.randomUUID().toString().toCharArray(),"",args[1]);throw new AssertionError();}
        catch(Host.Failure ok){check(ok.getMessage().contains("密码"));}
        String raw=replies.readLine();
        ConnectionInfo info=parse(raw);
        check(info.pin.equals(args[1])&&info.lan.size()==1&&info.relay.equals("relay://bridge.fixture.internal"));
        for(String invalid:new String[]{raw.replace("192.168.99.2","127.0.0.1"),raw.replace("v1","v2"),
             raw.replace("fixture.internal","fixture.internal:500"),raw+raw,raw.replace("{","{\"format\":\"dshrez-link-v1\","),raw+new String(new char[4200])})
            try{parse(invalid);throw new AssertionError();}catch(Host.Failure ok){}
        for(String wrong:new String[]{"relay://other.fixture.internal","https://bridge.fixture.internal"})
            try{info.verify(null,wrong);throw new AssertionError();}catch(Host.Failure ok){}
        info.verify(null,info.relay);
        try{Host.authenticate(lan,secret.toCharArray(),UUID.randomUUID().toString(),info.pin);throw new AssertionError();}
        catch(Host.Failure expected){check(expected.getMessage().contains("身份"));}
        Host h=reopen();h.enroll(Host.authenticate(info.relay,secret.toCharArray(),info.host,info.pin));
        h.identify();check(info.host.equals(h.state.hostId));
        System.out.println("PASS first enrollment via exported public profile + nested relay TLS, malformed or changed profile refused");
        h.selectPath(bt);h.selectPath(lan);guards(h,normal,lan);
        h=reopen();h.identify();String id=Host.text(h.list().get(0),"sessionId");
        h.state.sid=id;h.save();
        if("1".equals(System.getenv("QA_PARTS"))){
            h.selectPath(bt);attachmentRound(h,id);System.exit(0);
        }
        if("1".equals(System.getenv("QA_ROAM"))){
            roaming(h,id,lan,info.relay,args[3],normal);System.exit(0);
        }
        if(Arrays.asList("1","30min").contains(System.getenv("QA_SOAK"))){
            endurance(h,id,lan,bt);h=reopen();h.identify();
            if(!"1".equals(System.getenv("QA_CRASH")))System.exit(0);
        }
        if("1".equals(System.getenv("QA_CRASH"))){crash(h,id);System.exit(0);}
        long[] times=new long[30];
        for(int i=0;i<times.length;i++){long at=System.nanoTime();h.live(id);times[i]=(System.nanoTime()-at)/1000;}
        Arrays.sort(times);System.out.println("PASS local 30 RPCs p50/p95 microseconds "+times[15]+"/"+times[28]);
        Host.Snapshot seen=finished(h,id);
        Observer first=new Observer();Follow feed=new Follow(h,seen,first);feed.start();Thread.sleep(400);
        h.submit(seen,"Android 一",false);first.waitFor(3);
        Nearby.idle();first.awaitLost();feed.close();
        String route=h.state.route(id),request=h.state.request;
        Nearby.lan=a->{throw new ConnectException();};
        Thread.sleep(90);
        DeviceSpace.Storage memory=new DeviceSpace.Storage(){
            String data=disk;
            public <T>T read(Class<T> type,T fallback){return GSON.fromJson(data,type);}
            public void write(Object object){data=GSON.toJson(object);}
        };
        DeviceSpace space=new DeviceSpace(memory,Takeover::reconcile);
        String key=space.rows(0).get(0).key;
        h=space.open();check(h.reconnect(0));Nearby.lan=normal;
        h=space.open();check(bt.equals(h.state.endpoint)&&route.equals(h.state.route(id))&&request.equals(h.state.request));
        Observer second=new Observer();feed=new Follow(h,h.read(id,60),second);feed.start();second.waitFor(1);
        check(first.data.get(2).key.equals(second.data.get(0).key));feed.close();
        System.out.println("PASS automatic LAN to simulated RFCOMM, same credential, same stream attempt");
        Host.Snapshot next=finished(h,id);check(transcript(next).indexOf("Android 一")==transcript(next).lastIndexOf("Android 一"));
        check(transcript(next).contains("Android 一"));
        space.reroute(key,lan);h=space.open();
        Observer big=new Observer();feed=new Follow(h,next,big);feed.start();Thread.sleep(350);
        check(Follow.pollDelay(feed,next,false)==11000&&Follow.pollDelay(feed,next,true)==3500);
        long start=System.nanoTime();
        h.submit(next,"Android 带宽",false);big.waitFor(2);
        Host.Snapshot busy=h.read(id,60);
        check(busy.running&&busy.locked&&Follow.pollDelay(feed,busy,false)==4300&&Follow.pollDelay(feed,busy,true)==2400);
        check(busy.unchanged(h.live(id)));
        check(!busy.unchanged(Host.obj("cursor",busy.cursor,"running",false)));
        String attempt=big.data.get(1).key;
        int beforeStall=big.data.size();
        desktop("STALL");long silence=System.nanoTime();
        try{h.live(id);throw new AssertionError();}catch(Nearby.Unavailable expected){}
        big.awaitLost();feed.close();
        Nearby.lan=a->{throw new ConnectException();};
        check(h.reconnect(0));Nearby.lan=normal;desktop("RESUME");
        check(h.state.endpoint.equals(bt)&&route.equals(h.state.route(id)));
        long recovery=(System.nanoTime()-silence)/1000000;
        check(big.data.size()>beforeStall&&recovery>=4600&&recovery<9200);
        System.out.println("PASS late stream delta during half-open, alternate verified, ms "+recovery);
        Observer recovered=new Observer();feed=new Follow(h,h.read(id,60),recovered);
        feed.start();recovered.waitFor(2);
        check(attempt.equals(recovered.data.get(0).key));
        check(recovered.data.get(0).body.startsWith(big.data.get(1).body));
        StringBuilder full=new StringBuilder();
        for(int i=0;i<160;i++){full.append(i).append(':');for(int j=0;j<1024;j++)full.append("示例-x");full.append('。');}
        String expectedBody=full.toString();
        for(int i=0;i<85&&!expectedBody.equals(recovered.data.get(recovered.data.size()-1).body);i++)Thread.sleep(80);
        check(expectedBody.equals(recovered.data.get(recovered.data.size()-1).body));
        long elapsed=(System.nanoTime()-start)/1000000;
        feed.close();next=finished(h,id);
        check(!busy.unchanged(h.live(id))&&next.parts.get(next.parts.size()-1).body.equals(expectedBody));
        System.out.println("PASS mixed Unicode stream interrupted + reattached, full bytes "+expectedBody.getBytes("UTF-8").length+
                           " in ms "+elapsed+" UI updates "+(big.data.size()+recovered.data.size())+" / 160 chunks");
        if("1".equals(System.getenv("QA_HISTORY"))){
            check(h.state.historyV1&&bt.equals(h.state.endpoint));
            Host.Catalog small=h.catalog(1,null);check(small.size()==1);
            Observer active=new Observer();
            try(Follow subscription=new Follow(h,next,active)){
                subscription.start();Thread.sleep(380);
                desktop("DROP-PAGE");long began=System.nanoTime();
                try{h.read(id,12);throw new AssertionError("late page accepted");}
                catch(Nearby.ReadTimeout ok){check(!active.lost&&next.unchanged(h.live(id)));}
                System.out.println("PASS missed history reply kept active feed and live RPC, ms "+millis(began));
                desktop("SLOW-HISTORY");began=System.nanoTime();
                final Host same=h;
                java.util.concurrent.FutureTask<Host.Snapshot> fetch=new java.util.concurrent.FutureTask<>(()->same.read(id,12));
                new Thread(fetch).start();Thread.sleep(900);
                long at=System.nanoTime();check(next.unchanged(same.live(id)));long probe=millis(at);
                Host.Snapshot older=fetch.get(40,java.util.concurrent.TimeUnit.SECONDS);
                check(!active.lost&&probe<1200&&millis(began)>13000&&older.parts.get(older.parts.size()-1).body.equals(expectedBody));
                System.out.println("PASS simulated RFCOMM page bytes "+expectedBody.getBytes("UTF-8").length+" ms "+millis(began)+" simultaneous live ms "+probe);
                Host viewer=new Host(same.state.reader(),unused->{});
                Pages.Budget budget=Pages.Budget.of(viewer.state);
                int measured=budget.count();long opened=System.nanoTime();
                HistorySource.Remote reader=new HistorySource.Remote(viewer);
                Host.Snapshot preview=reader.page(id,measured,-1,null);long openMs=millis(opened);
                Follow.Part answer=preview.parts.get(preview.parts.size()-1);
                check(answer.units==expectedBody.length()&&expectedBody.endsWith(answer.body)&&answer.body.length()<=Segments.SIZE+1);
                check(preview.parts.stream().filter(b->b.user).count()>=2&&answer.thought.isEmpty());
                check(!budget.spare()&&openMs<6000&&!active.lost);
                check(budget.latency()>0&&budget.rate()>0&&!Pages.Budget.label(budget.rate()).startsWith("0.00 "));
                System.out.println("PAGE slow latency "+budget.latency()+"ms effective "+Pages.Budget.label(budget.rate()));
                System.out.println("PASS slow first screen ms "+openMs+" messages "+measured+" last segment "+answer.body.length()+" total "+answer.units);
                desktop("END-HISTORY");began=System.nanoTime();
                for(int n:new int[]{0,4,20})check(viewer.segment(id,answer.seq,n,answer.units).equals(expectedBody.substring(n*Segments.SIZE,(n+1)*Segments.SIZE)));
                for(int round=0;round<4&&!budget.spare();round++)reader.page(id,6,-1,null);
                int fast=budget.count();long started=System.nanoTime();
                reader.page(id,fast,-1,null);
                System.out.println("PAGE normal first screen ms "+millis(started)+" messages "+fast+" speculative read eligible="+budget.spare());
                check(fast>measured);
                System.out.println("PAGE fast latency "+budget.latency()+"ms effective "+Pages.Budget.label(budget.rate()));
                began=System.nanoTime();
                Host.Snapshot delta=same.changed(id,12,older);
                check(delta.parts.get(delta.parts.size()-1).body.equals(expectedBody));
                System.out.println("PASS immutable cursor reuse ms "+millis(began));
                delta=same.read(id,1);int blocks=1;
                while(delta.more&&blocks<16){
                    long cursor=delta.first;
                    delta=same.read(id,2,cursor);
                    check(delta.first>=0&&delta.first<cursor);blocks++;
                }
                check(!delta.more&&blocks>1);System.out.println("PASS beforeSeq to origin, pages "+blocks);
            }
        }
        Thread.sleep(480);
        int threads=Thread.getAllStackTraces().size();
        for(int i=0;i<24;i++)space.reroute(key,i%2==0?lan:bt);
        Thread.sleep(550);
        int remaining=Thread.getAllStackTraces().size();
        System.out.println("PASS 24 path switches, JVM thread sample "+threads+" -> "+remaining);
        check(remaining<=threads+3);
        check(Thread.getAllStackTraces().keySet().stream().filter(thread->thread.getName().equals("rez-tls")).count()==2);
        space.reroute(key,lan);h=space.open();
        desktop("DELAY");long slow=System.nanoTime();
        check(!h.reconnect(0)&&h.state.endpoint.equals(lan));
        long healthy=(System.nanoTime()-slow)/1000000;
        check(healthy>=5450&&healthy<12900);
        System.out.println("PASS slow healthy RPC retained on original connection, ms "+healthy);
        desktop("STALL");long begin=System.nanoTime();
        check(h.reconnect(0));long ms=(System.nanoTime()-begin)/1000000;
        check(ms>=4600&&ms<9200&&bt.equals(h.state.endpoint)&&h.state.route(id).equals(route));
        desktop("RESUME");
        check(h.read(id,60).cursor==next.cursor);
        System.out.println("PASS half-open RPC timeout to verified alternate, ms "+ms);
        space.reroute(key,lan);h=space.open();
        Takeover control=new Takeover(id);control.request(h);
        com.google.gson.JsonObject before=control.call(h,"sync");String selected="";
        for(com.google.gson.JsonElement m:before.getAsJsonArray("choices")){
            String choice=Host.text(m.getAsJsonObject(),"key");
            if(!choice.equals(Host.text(before,"selected")))selected=choice;
        }
        check(!selected.isEmpty());
        // Only the reservation reaches storage; lose process state before the final receipt can be saved.
        Host durable=h;
        Host transientPeer=new Host(h.state,s->{if(s.change.isEmpty())throw new EOFException();durable.save();});
        transientPeer.ticket=control.id;
        try{control.change(transientPeer,before,"model",selected);throw new AssertionError();}catch(EOFException lost){}
        h=space.open();check(!h.state.change.isEmpty());
        Nearby.idle();Nearby.lan=a->{throw new ConnectException();};
        check(Takeover.reconcile(h).contains("已确认"));Nearby.lan=normal;
        check(bt.equals(h.state.endpoint)&&h.state.change.isEmpty()&&h.state.lastGrant.isEmpty());
        check("expired".equals(Host.text(control.call(h,"status"),"phase")));
        Takeover after=new Takeover(id);after.request(h);
        check(selected.equals(Host.text(after.call(h,"sync"),"selected")));Takeover.reconcile(h);
        System.out.println("PASS pending model receipt across interrupted persistence + offline LAN, verified exit, no auto-takeover");
        try{h.rpc("models/catalog",Host.obj());throw new AssertionError();}catch(Host.Failure expected){}
        try{space.reroute(key,"relay://other.fixture.internal");throw new AssertionError();}catch(Host.Failure expected){}
        space.reroute(key,"relay://bridge.fixture.internal");
        h=space.open();check(route.equals(h.state.route(id)));check(h.list().size()==1);
        check(space.rows(0).size()==1&&space.rows(0).get(0).paths.length==3);
        System.out.println("PASS HTTPS relay over a second TLS channel, full inner pin and original identity retained");
        if("1".equals(System.getenv("QA_HISTORY"))){
            String grant=h.state.deviceId;
            DeviceSpace reboot=new DeviceSpace(memory,Takeover::reconcile);reboot.phoneLabel="Synthetic Phone";
            h=reboot.open();h.identify();
            for(String path:new String[]{lan,bt,bt,lan}){
                String pin=reboot.trustedPin(path,"");check(info.pin.equals(pin));
                Host.State verified=reboot.reuse(path,pin,h.state.route(""));
                check(verified!=null&&grant.equals(verified.deviceId));
                reboot.enroll(verified,true,h.state.route(""));
                reboot=new DeviceSpace(memory,Takeover::reconcile);reboot.phoneLabel="Synthetic Phone";
                h=reboot.open();h.identify();
                check(id.equals(h.state.sid)&&grant.equals(h.state.deviceId)&&reboot.rows(0).size()==1);
            }
            System.out.println("PASS repeated discovery + 4 sealed store reopen, LAN / RFCOMM reuse original device without password");
            desktop("REMEMBER-DEVICE");
            Host other=new Host(Host.authenticate(bt,secret.toCharArray(),info.host,info.pin),x->{});
            String instance=UUID.randomUUID().toString();
            other.installation=host->Host.obj("action","installation","instance",instance,"label","Synthetic Phone");
            other.identify();
            Host renewal=new Host(Host.authenticate(bt,secret.toCharArray(),info.host,info.pin),x->{});
            renewal.installation=other.installation;renewal.identify();
            try{other.identify();throw new AssertionError();}catch(Host.Failure expected){check(expected.unauthorized);}
            h.identify();renewal.identify();desktop("REVOKE-OTHER");
            try{renewal.identify();throw new AssertionError();}catch(Host.Failure expected){check(expected.unauthorized);}
            h.identify();check(h.state.deviceId.equals(grant));
            check(h.list().size()==1);
            System.out.println("PASS two same-name installations separated; renewal retired exact old grant; exact revoke preserved first");
        }
        Observer open=new Observer();feed=new Follow(h,next,open);feed.start();Thread.sleep(420);
        desktop("ROTATE");
        open.awaitLost();
        try{h.identify();throw new AssertionError();}catch(Host.Failure expected){check(expected.unauthorized);}
        check(!space.open().state.paired());System.out.println("PASS password rotation closes feed + invalidates old device");
        Nearby.idle();System.exit(0);
    }
}
