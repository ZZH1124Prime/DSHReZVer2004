package io.github.dshrezver2004.phone;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import java.security.cert.Certificate;
import static io.github.dshrezver2004.phone.Smoke.check;

final class BlueSmoke {
    static int status,calls;
    static String event;
    static boolean messages;
    static final String fake="phone-only-fixture";
    static class Model extends HttpsURLConnection {
        final ByteArrayOutputStream out=new ByteArrayOutputStream();
        Model(URL url){super(url);calls++;}
        public void disconnect(){}
        public void connect(){}
        public boolean usingProxy(){return false;}
        public String getCipherSuite(){throw new AssertionError();}
        public Certificate[] getLocalCertificates(){return null;}
        public Certificate[] getServerCertificates(){return null;}
        public OutputStream getOutputStream(){return out;}
        public int getResponseCode()throws IOException{
            check(!getInstanceFollowRedirects()&&getReadTimeout()==45000&&getConnectTimeout()==9000);
            if(messages){
                check(fake.equals(getRequestProperty("x-api-key"))&&getRequestProperty("Authorization")==null);
                check("2023-06-01".equals(getRequestProperty("anthropic-version")));
            }else check(("Bearer "+fake).equals(getRequestProperty("Authorization"))&&getRequestProperty("Cookie")==null);
            String packet=out.toString("UTF-8");
            check(!packet.contains(fake)&&!packet.contains("secret")&&!packet.contains("Z1")&&!packet.contains("tools"));
            check(packet.contains("手机问题")&&packet.contains(messages?"fixture/custom":"deepseek-flash")&&!packet.contains("reasoning_content"));
            JsonObject data=JsonParser.parseString(packet).getAsJsonObject();
            check(messages?!data.has("thinking"):"enabled".equals(Host.text(Host.child(data,"thinking"),"type")));
            check(data.get("max_tokens").getAsInt()==(messages?72:8192));
            if(messages)check(data.getAsJsonArray("messages").size()==1);
            if(status==0)throw new SocketTimeoutException();
            return status;
        }
        public InputStream getInputStream()throws IOException{return new ByteArrayInputStream(event.getBytes("UTF-8"));}
    }
    static String part(String type,String s){
        return "data: {\"choices\":[{\"delta\":"+Host.obj(type,s)+"}]}\n\n";
    }
    static final String done="data: {\"choices\":[{\"finish_reason\":\"stop\",\"delta\":{}}]}\n\ndata: [DONE]\n\n";
    public static void main(String[] args)throws Exception{
        Blue.Config edit=new Blue.Config();
        edit.configure(Blue.MODELS[0],fake);
        edit.configure(Blue.MODELS[1],"");
        check(fake.equals(edit.key)&&edit.model.equals(Blue.MODELS[1]));
        try{edit.configure(Blue.MODELS[0],"short");throw new AssertionError();}catch(IllegalArgumentException expected){}
        try{edit.configure("unknown","");throw new AssertionError();}catch(IllegalArgumentException expected){}
        check(fake.equals(edit.key)&&edit.model.equals(Blue.MODELS[1]));
        edit.clearKey();check(edit.key.isEmpty()&&edit.model.equals(Blue.MODELS[1]));
        System.out.println("PASS model-only save keeps credential, invalid drafts rejected, explicit clear");
        // No network connection can open here. Inspect only the synthetic transport.
        URL.setURLStreamHandlerFactory(s->"https".equals(s)?new URLStreamHandler(){
            protected URLConnection openConnection(URL u){
                check((messages?"https://example.invalid/service/v1/messages":"https://api.deepseek.com/chat/completions").equals(u.toString()));return new Model(u);
            }
        }:null);
        Host.State a=new Host.State(),b=new Host.State();a.sid=b.sid="same";a.bind(UUID.randomUUID().toString());b.bind(UUID.randomUUID().toString());
        check(!a.route(a.sid).equals(b.route(b.sid)));
        try{a.bind(b.hostId);throw new AssertionError();}catch(Host.Failure expected){}
        System.out.println("PASS two hosts same session ID kept separate");
        Blue.Config cfg=new Blue.Config();cfg.key=fake;
        List<Blue.Turn> history=new ArrayList<>();
        Blue.Turn t=new Blue.Turn("手机问题");status=200;
        event=part("reasoning_content","公开内容")+part("content","分段一")+part("content","分段二")+done;
        new Blue().chat(cfg,history,t,r->{});
        check(t.done&&t.reply.equals("分段一分段二")&&t.summary.equals("公开内容"));history.add(t);
        Blue.Config custom=new Gson().fromJson(Host.obj("model","deepseek-v4-pro","key",fake),Blue.Config.class);
        check(custom.provider.endpoint().equals(Blue.DEFAULT+"/chat/completions"));
        Blue.Provider profile=new Blue.Provider();
        profile.id="provider-1";profile.name="合成服务";profile.baseUrl="https://example.invalid/service/v1";
        profile.modelName="模型";profile.protocol=Blue.ANTHROPIC;profile.maxTokens=72;profile.contextWindow=128;
        try{custom.configure(profile,"fixture/custom","");throw new AssertionError();}catch(Host.Failure ok){}
        check(custom.model.equals("deepseek-v4-pro")&&custom.key.equals(fake));
        custom.configure(profile,"fixture/custom",fake);
        messages=true;
        event="data: "+Host.obj("type","content_block_start","content_block",Host.obj("type","thinking","thinking","公开"))+"\n\n"+
            "data: "+Host.obj("type","content_block_delta","delta",Host.obj("type","thinking_delta","thinking","摘要"))+"\n\n"+
            "data: "+Host.obj("type","content_block_delta","delta",Host.obj("type","signature_delta","signature","ignored"))+"\n\n"+
            "event: content_block_delta\ndata: "+Host.obj("type","content_block_delta","delta",Host.obj("type","text_delta","text","结果"))+"\n\n"+
            "data: "+Host.obj("type","message_delta","delta",Host.obj("stop_reason","end_turn"))+"\n\n"+
            "data: "+Host.obj("type","message_stop")+"\n\n";
        Blue.Turn result=new Blue.Turn("手机问题");new Blue().chat(custom,history,result,r->{});
        check(result.done&&"结果".equals(result.reply)&&"公开摘要".equals(result.summary));
        int prev=calls;
        result=new Blue.Turn("手机问题超出当前允许范围的输入长度");new Blue().chat(custom,history,result,r->{});
        check(calls==prev&&result.status.contains("上下文"));
        for(String url:new String[]{"http://example.invalid","https://example.invalid/?x=1","https://user@example.invalid"}){
            profile.baseUrl=url;try{profile.validate(custom.model);throw new AssertionError();}catch(Host.Failure ok){}
        }
        messages=false;
        System.out.println("PASS migrated 0.7.6 settings, endpoint-bound key, OpenAI + Anthropic credentials, routes, output limit, context and SSE.");
        int count=calls;
        for(int n:new int[]{401,402,429,500,503,302,0}){
            status=n;t=new Blue.Turn("手机问题");new Blue().chat(cfg,history,t,r->{});
            check(!t.done&&calls==++count&&(n==0?t.status.contains("超时"):t.status.equals(Blue.code(n))));
        }
        status=200;event=part("content","仅保留片段");
        t=new Blue.Turn("手机问题");new Blue().chat(cfg,history,t,r->{});
        check(!t.done&&t.reply.equals("仅保留片段")&&calls==++count);
        event+=part("content","迟到")+done;
        Blue stop=new Blue();t=new Blue.Turn("手机问题");stop.chat(cfg,history,t,r->stop.stop());
        check(!t.done&&!t.reply.contains("迟到")&&calls==++count);
        System.out.println("PASS blue HTTPS destination, isolated key, SSE, 401/402/429/5xx/redirect/timeout/truncation/stop, no replay");
        StringBuilder huge=new StringBuilder();
        for(int i=0;i<320;i++)huge.append(part("reasoning_content",String.join("",Collections.nCopies(32,"公开思考。"))));
        for(int i=0;i<1600;i++)huge.append(part("content",String.join("",Collections.nCopies(8,"example(); // 合成长代码\n"))));
        event=huge.append(done).toString();long start=System.nanoTime();
        int[] draws={0};t=new Blue.Turn("手机问题");new Blue().chat(cfg,history,t,r->draws[0]++);
        check(t.done&&t.reply.length()==256000&&t.summary.length()==51200&&draws[0]<100);
        Segments windows=new Segments();StringBuilder back=new StringBuilder();
        for(int i=0;i<windows.count(t.reply);i++){windows.go(t.reply,i,false);back.append(windows.show(t.reply,false));}
        check(back.toString().equals(t.reply));
        System.out.println("PASS blue 1920 SSE fragments, 256000 body + 51200 summary chars, "+draws[0]+" update callbacks, "+((System.nanoTime()-start)/1000000)+" ms JVM parse/reassemble");
        String batch=new String(new char[500000]).replace((char)0,'a');
        Blue.Turn capped=new Blue.Turn("手机问题");
        int priorCalls=calls;
        event=part("reasoning_content","摘要")+String.join("",Collections.nCopies(8,part("content",batch)))+done;
        new Blue().chat(cfg,history,capped,r->{});
        System.out.println("Blue combined characters saved: "+(capped.reply.length()+capped.summary.length()));
        check(!capped.done&&capped.reply.length()==3500000&&capped.summary.equals("摘要")&&calls==priorCalls+1);
        event=part("content","保留片段").replace("\n","\r\n")+part("content",batch+batch+batch)+done;
        Blue.Turn oversize=new Blue.Turn("手机问题");
        new Blue().chat(cfg,history,oversize,r->{});
        check(!oversize.done&&oversize.reply.equals("保留片段")&&calls==priorCalls+2);
        System.out.println("PASS blue oversized line + cumulative output bounded, previous complete fragments retained without retry");
        final Map<String,String> disk=new HashMap<>();
        final Gson gson=new Gson();
        BlueStore.Backend memory=name->new BlueStore.Sealed(){
            public <T>T read(Class<T> type,T fallback){return disk.containsKey(name)?gson.fromJson(disk.get(name),type):fallback;}
            public void write(Object data){disk.put(name,gson.toJson(data));}
            public void delete(){disk.remove(name);}
        };
        BlueStore store=new BlueStore(memory);
        Blue.Config legacy=new Blue.Config();legacy.key=fake;legacy.provider.maxTokens=17891;
        legacy.provider.contextWindow=349011;
        disk.put("blue.index",gson.toJson(legacy));
        Blue.Config revised=store.open();
        check(fake.equals(revised.key)&&revised.provider.maxTokens==17891&&revised.provider.contextWindow==349011);
        check(ModelBook.tokens("1M")==1000000&&ModelBook.tokens("1m")==1000000&&ModelBook.tokens("384k")==384000&&ModelBook.tokens("384K")==384000&&ModelBook.tokens("114514")==114514);
        check(ModelBook.label(1000000).equals("1M")&&ModelBook.label(384000).equals("384K"));
        ModelBook.Account account=revised.book.providers.get("deepseek");
        ModelBook.Model pro=account.make(Blue.MODELS[1]);check(pro.context==1000000&&pro.output==384000);
        revised.book.put("deepseek","",pro);
        String old=revised.current;
        store.reserve(revised,new Blue.Turn("第一组"));
        revised.newRoom();String second=revised.current;
        revised.book.choose("deepseek",pro.id);revised.editDone();
        store.reserve(revised,new Blue.Turn("第二组"));
        revised.newRoom();
        Blue.Provider another=new Blue.Provider();another.id="second";another.baseUrl="https://test.invalid";
        revised.book.provider("",another,"another-key");
        revised.book.put("second","",pro);revised.book.choose("second",pro.id);revised.editDone();
        store.reserve(revised,new Blue.Turn("第三组"));
        check(store.open().key.equals("another-key")&&!gson.toJson(revised.book.visible()).contains("another-key"));
        HistorySource.Local local=new HistorySource.Local(store);
        check(local.list(2,null).more&&local.list(2,local.list(2,null).get(1)).size()==1);
        local.select(old);check(store.open().provider.maxTokens==17891&&store.open().key.equals(fake));
        local.select(second);check(store.open().model.equals(pro.id)&&store.open().provider.maxTokens==384000&&store.open().key.equals(fake));
        local.cfg.book.remove("deepseek",pro.id);local.cfg.editDone();
        check(local.cfg.key.isEmpty()&&local.cfg.model.isEmpty());
        local.select(old);check(store.open().key.equals(fake));
        disk.clear();
        System.out.println("PASS legacy key and custom limits migrated, decimal K/M, 2 providers, 3 bindings, deletion no silent fallback");
        for(int n=0;n<320;n++)store.reserve(cfg,history.get(0));
        store.reserve(cfg,t);
        BlueStore cold=new BlueStore(memory);Blue.Config restored=cold.open();int left=restored.rooms.get(restored.current);
        check(left==321);int pages=0;
        check(cold.read(restored,50,System.nanoTime()-1).size()==2);
        check(cold.read(restored,50).size()==12);
        System.out.println("PASS slow local display budget retains two full turns, independent model context unchanged");
        while(left>0){
            List<Blue.Turn> page=cold.read(restored,left);check(page.size()>0&&page.size()<=12);
            if(pages==0)check(page.size()>=2&&page.get(page.size()-1).reply.equals(t.reply));pages++;left-=page.size();
        }
        restored.newRoom();check(!restored.current.equals(cfg.current)&&!restored.rooms.containsKey(restored.current));
        restored.current=cfg.current;cold.delete(restored,restored.current);check(cold.open().rooms.isEmpty()&&disk.size()==1);
        System.out.println("PASS 321 phone turns, "+pages+" bounded pages, cold recovery, separate new room (JVM storage fixture)");
        images();
    }
    static void images()throws Exception{
        String png="iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=";
        List<Parts.FilePart> parts=Arrays.asList(new Parts.FilePart("图.png",Base64.getDecoder().decode(png)),
            new Parts.FilePart("批注.md","待办事项".getBytes("UTF-8")));
        for(boolean anth:new boolean[]{false,true}){
            Blue.Config cfg=new Blue.Config();cfg.key=fake;
            if(anth){cfg.provider.protocol=Blue.ANTHROPIC;cfg.provider.baseUrl=Blue.MESSAGES;}
            Blue api=new Blue(u->new Model(u){
                public int getResponseCode()throws IOException{
                    String packet=out.toString("UTF-8");
                    check(!packet.contains(fake)&&!packet.contains("content://"));
                    JsonArray c=JsonParser.parseString(packet).getAsJsonObject().getAsJsonArray("messages").get(0).getAsJsonObject().getAsJsonArray("content");
                    JsonObject b=c.get(0).getAsJsonObject();
                    check(anth?png.equals(Host.text(Host.child(b,"source"),"data")):
                        ("data:image/png;base64,"+png).equals(Host.text(Host.child(b,"image_url"),"url")));
                    check("批注.md\n待办事项".equals(Host.text(c.get(1).getAsJsonObject(),"text"))&&c.size()==3);
                    return 200;
                }
            });
            event=anth?"data: "+Host.obj("type","content_block_delta","delta",Host.obj("type","text_delta","text","完成"))+"\n\n"+
                "data: "+Host.obj("type","message_delta","delta",Host.obj("stop_reason","end_turn"))+"\n\n"+
                "data: "+Host.obj("type","message_stop")+"\n\n":part("content","完成")+done;
            Blue.Turn t=new Blue.Turn("图片说明");t.files=parts;t.original=t.question;
            int before=calls;
            api.chat(cfg,Collections.emptyList(),t,r->{});
            check(t.done&&calls==before+1&&t.reply.equals("完成")&&!new Gson().toJson(t).contains(png));
            cfg.model="deepseek-v4-pro";api.chat(cfg,Collections.emptyList(),t,r->{});check(calls==before+1);
        }
        for(String bad:new String[]{"../x.txt","不支持.png","bad.txt"})try{
            new Parts.FilePart(bad,new byte[]{0,-1});throw new AssertionError();
        }catch(Host.Failure expected){}
        System.out.println("PASS local PNG + Unicode UTF8 content, both protocols once, unsupported model zero extra calls");
    }
}
