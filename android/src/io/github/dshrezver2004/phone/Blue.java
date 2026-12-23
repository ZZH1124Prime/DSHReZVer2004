package io.github.dshrezver2004.phone;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;
import java.util.*;
import static io.github.dshrezver2004.phone.Host.*;

/** Independent phone-only provider contract. It never receives a Host, pairing or tool registry. */
interface BlueProvider {
    void chat(Blue.Config cfg,List<Blue.Turn> context,Blue.Turn turn,Blue.Progress sink);
    void stop();
}
final class Blue implements BlueProvider {
    static final String DEFAULT="https://api.deepseek.com",MESSAGES=DEFAULT+"/anthropic";
    static final String OPENAI="OpenAI Chat Completions",ANTHROPIC="Anthropic Messages";
    static String display(String id){
        return "deepseek-flash".equals(id)?"DeepSeek-V4.1-Flash":"deepseek-v4-pro".equals(id)?"DeepSeek-V4-Pro":id;
    }
    static final class Provider {
        String id="deepseek",name="DeepSeek",protocol=OPENAI,baseUrl=DEFAULT,modelName="";
        int contextWindow=1048576,maxTokens=8192;
        boolean messages(){return ANTHROPIC.equals(protocol);}
        String endpoint(){
            if(!messages())return baseUrl.endsWith("/chat/completions")?baseUrl:baseUrl+"/chat/completions";
            if(baseUrl.endsWith("/v1/messages"))return baseUrl;
            return baseUrl+(baseUrl.endsWith("/v1")?"/messages":"/v1/messages");
        }
        boolean vision(String model){
            // Only advertise model families whose corresponding image contract is known.
            if(official())return "deepseek-flash".equals(model)||"deepseek-v4-flash-vision-exp".equals(model);
            String id=model.toLowerCase(Locale.ROOT);
            return messages()?id.matches("claude-(3-|sonnet-|opus-|haiku-).*"):
                id.matches("gpt-(4o|4[.]1|5)(-.*)?")||id.matches("claude-(3-|sonnet-|opus-|haiku-).*");
        }
        boolean mayReuse(Provider old){
            return endpoint().equals(old.endpoint())||official()&&old.official();
        }
        private boolean official(){return (DEFAULT.equals(baseUrl)||baseUrl.equals(DEFAULT+"/v1"))&&!messages()||(MESSAGES.equals(baseUrl)||baseUrl.equals(MESSAGES+"/v1"))&&messages();}
        private boolean label(String s){return s!=null&&s.length()<=80&&!s.trim().isEmpty()&&!s.matches("(?s).*[\\p{Cc}\\p{Cf}].*");}
        void validateModel(String model)throws Failure{
            if(model==null||!model.matches("[a-zA-Z0-9][a-zA-Z0-9_./:@+-]{0,191}")||modelName==null||!modelName.isEmpty()&&!label(modelName))
                throw new Failure("请检查模型 ID 和显示名称。");
            if(contextWindow<128||contextWindow>16777216||maxTokens<=0||maxTokens>contextWindow-32)
                throw new Failure("请为输入保留上下文空间，最大输出须为正数。");
        }
        void validate(String model)throws Failure{
            if(id==null||!id.matches("[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}")||!label(name))throw new Failure("请检查提供商 ID 和显示名称。");
            if(!messages()&&!OPENAI.equals(protocol))throw new Failure("请选择 API 协议。");
            validateModel(model);
            try{
                URI uri=new URI(baseUrl);
                if(baseUrl.length()>512||!"https".equals(uri.getScheme())||uri.getHost()==null||uri.getRawUserInfo()!=null||
                  uri.getRawFragment()!=null||uri.getRawQuery()!=null||baseUrl.contains("%")||!uri.toASCIIString().equals(baseUrl)||
                  !uri.equals(uri.normalize())||baseUrl.endsWith("/")||uri.getPort()==0||uri.getPort()>65535)throw new URISyntaxException("","invalid");
            }catch(Exception e){throw new Failure("Base URL 须为不含账号、参数和片段的 HTTPS 地址。");}
        }
    }
    static final String[] MODELS={"deepseek-flash","deepseek-v4-pro"};
    static boolean validKey(String value){return value.matches("[!-~]{8,512}");}
    static final class Config {
        String key="",model=MODELS[0];
        ModelBook book;
        LinkedHashMap<String,Long> updated=new LinkedHashMap<>();
        void normalize(){
            if(book==null)book=ModelBook.migrate(this);
            else book.project(this);
        }
        void editDone(){
            book.project(this);book.choices.put(current,book.active);
        }
        void selectRoom(String id)throws Failure{
            if(!rooms.containsKey(id))throw new Failure("会话已变化。");
            normalize();current=id;book.active=book.choices.getOrDefault(id,"");book.project(this);
        }
        Provider provider=new Provider();
        void configure(Provider next,String selection,String replacement)throws Failure{
            next.validate(selection);
            if(!replacement.isEmpty()&&!validKey(replacement))throw new Failure("手机 API Key 格式不正确。");
            if(replacement.isEmpty()&&!key.isEmpty()&&!next.mayReuse(provider))
                throw new Failure("地址已更改，请为新地址输入 API Key。");
            normalize();
            ModelBook.Account account=book.providers.get(next.id);
            if(replacement.isEmpty()&&account==null&&!key.isEmpty())throw new Failure("请为此提供商输入 API Key。");
            book.provider(account==null?"":next.id,next,replacement);
            book.put(next.id,account!=null&&account.models.containsKey(selection)?selection:"",
                 new ModelBook.Model(selection,next.modelName,next.contextWindow,next.maxTokens));
            book.choose(next.id,selection);editDone();
        }
        String current=UUID.randomUUID().toString();
        LinkedHashMap<String,String> names=new LinkedHashMap<>();
        LinkedHashMap<String,Integer> rooms=new LinkedHashMap<>();
        void configure(String selection,String replacement){
            if(!Arrays.asList(MODELS).contains(selection)||(!replacement.isEmpty()&&!validKey(replacement)))
                throw new IllegalArgumentException();
            model=selection;
            if(!replacement.isEmpty())key=replacement;
        }
        void clearKey(){if(book!=null&&book.providers.containsKey(provider.id))book.providers.get(provider.id).secret="";key="";}
        void newRoom(){if(rooms.getOrDefault(current,0)>0)current=UUID.randomUUID().toString();}
    }
    static final class Turn {
        String question,reply="",summary="",status="上次回答未完成，未重发";
        boolean done,hasSummary;int summaryLength;
        transient List<Parts.FilePart> files=Collections.emptyList();
        transient String original;
        String draftText;
        Turn(String input){question=input;}
    }
    interface Progress {void changed(Turn t);}
    interface Connection {HttpsURLConnection open(URL url)throws IOException;}
    private final Connection connection;
    Blue(){this(url->(HttpsURLConnection)url.openConnection());}
    Blue(Connection connection){this.connection=connection;}
    private volatile HttpsURLConnection current;
    private volatile boolean stopped;
    public void stop(){
        stopped=true;HttpsURLConnection c=current;
        if(c!=null)c.disconnect();
    }
    static String code(int n){
        switch(n){
        case 400:case 422:return "请求格式或上下文长度不合适，请调整输入";
        case 401:case 403:return "手机 API Key 无效或没有权限";
        case 402:return "手机 API 余额不足，请检查账户";
        case 429:return "请求过于频繁，请稍后手动重试";
        default:return n>=500?"模型服务暂时不可用，请稍后手动重试":"模型请求未完成 · HTTP "+n;
        }
    }
    private static byte[] payload(Config cfg,List<Turn> prior,Turn turn)throws Failure{
        cfg.provider.validate(cfg.model);
        String input=turn.original==null?turn.question:turn.original;
        int attached=Parts.localBudget(cfg.provider,cfg.model,turn.files);
        if((input.trim().isEmpty()&&turn.files.isEmpty())||input.length()>32000)
            throw new IllegalArgumentException();
        JsonArray messages=new JsonArray();
        // Reserve the requested output. UTF-8 bytes conservatively budget input
        // without shipping a tokenizer for each third-party endpoint.
        int available=cfg.provider.contextWindow-cfg.provider.maxTokens-24-attached-input.getBytes(StandardCharsets.UTF_8).length;
        if(available<0)throw new Failure("输入超出当前上下文预算，请缩短输入或调整模型设置。");
        int chars=0,first=prior.size();
        for(int i=prior.size()-1;i>=0;i--){
            Turn t=prior.get(i);if(!t.done)continue;
            chars+=t.question.length()+t.reply.length();
            if(chars>120000)break;
            available-=16+t.question.getBytes(StandardCharsets.UTF_8).length+t.reply.getBytes(StandardCharsets.UTF_8).length;
            if(available<0)break;
            first=i;
        }
        for(int i=first;i<prior.size();i++){
            Turn t=prior.get(i);if(!t.done)continue;
            messages.add(obj("role","user","content",t.question));
            messages.add(obj("role","assistant","content",t.reply));
        }
        if(turn.files.isEmpty())messages.add(obj("role","user","content",input));
        else messages.add(obj("role","user","content",Parts.content(cfg.provider.messages(),input,turn.files)));
        JsonObject request=obj("model",cfg.model,"messages",messages,"stream",true,"max_tokens",cfg.provider.maxTokens);
        // Opt in only for models documented to support this parameter.
        // Other providers may still emit public reasoning events.
        if(cfg.provider.official()&&Arrays.asList(MODELS).contains(cfg.model)){
            JsonObject enabled=obj("type","enabled");
            if(cfg.provider.messages()&&cfg.provider.maxTokens>=2048)
                enabled.addProperty("budget_tokens",Math.min(8192,cfg.provider.maxTokens/2));
            if(!cfg.provider.messages()||enabled.has("budget_tokens"))request.add("thinking",enabled);
        }
        return request.toString().getBytes(StandardCharsets.UTF_8);
    }
    // Bound a single SSE line before parsing or enlarging the transcript. A
    // malformed line must not erase preceding complete events in the same read.
    static final int MAX_LINE=1<<20,MAX_TURN=4_000_000;
    private static final class Lines{
        private final Reader source;
        private final char[] buf=new char[8192];
        private int at,end;
        Lines(Reader source){this.source=source;}
        String next()throws IOException{
            if(end<0)return null;
            StringBuilder line=null;
            for(;;){
                if(at==end){
                    at=0;end=source.read(buf);
                    if(end<0)return line==null?null:line.toString();
                }
                int first=at;
                while(at<end&&buf[at]!='\r'&&buf[at]!='\n')at++;
                int n=at-first;
                if(n>MAX_LINE-(line==null?0:line.length()))throw new LineTooLong();
                if(at<end){
                    at++;
                    if(line==null)return new String(buf,first,n);
                    return line.append(buf,first,n).toString();
                }
                if(line==null)line=new StringBuilder(n);
                line.append(buf,first,n);
            }
        }
    }
    private static final class LineTooLong extends IOException{}
    public void chat(Config cfg,List<Turn> context,Turn t,Progress sink){
        StringBuilder answer=new StringBuilder(),thought=new StringBuilder();
        long start=System.nanoTime(),last=0;
        t.reply=t.summary="";
        t.status="连接中断，已保留片段，未重发";
        HttpsURLConnection c=null;
        try{
            if(!validKey(cfg.key)){t.status=code(401);return;}
            byte[] body=payload(cfg,context,t);
            if(stopped)return;
            boolean anthropic=cfg.provider.messages();
            c=connection.open(new URL(cfg.provider.endpoint()));
            current=c;
            c.setConnectTimeout(9000);c.setReadTimeout(45000);c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);c.setRequestMethod("POST");c.setDoOutput(true);
            c.setFixedLengthStreamingMode(body.length);
            c.setRequestProperty("User-Agent","DSHReZ");c.setRequestProperty("Accept","text/event-stream");c.setRequestProperty("Content-Type","application/json");
            if(anthropic){
                c.setRequestProperty("x-api-key",cfg.key);
                c.setRequestProperty("anthropic-version","2023-06-01");
            }else c.setRequestProperty("Authorization","Bearer "+cfg.key);
            if(stopped)return;
            try(OutputStream out=c.getOutputStream()){out.write(body);}
            int n=c.getResponseCode();
            if(n!=200){t.status=code(n);return;}
            String finish="";
            try(Reader input=new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8)){
                Lines r=new Lines(input);
                for(String line;!stopped&&(line=r.next())!=null;){
                    long now=System.nanoTime();
                    if(now-start>600000000000L)throw new SocketTimeoutException();
                    if(!line.startsWith("data:"))continue;
                    String data=line.substring(5).trim();
                    if(!anthropic&&"[DONE]".equals(data)){
                        t.done="stop".equals(finish)&&answer.length()>0;
                        t.status=t.done?"":"length".equals(finish)?"已达回复长度上限，已保存片段":"回答未完成，已保存片段";
                        return;
                    }
                    JsonObject chunk=JsonParser.parseString(data).getAsJsonObject();
                    if(chunk.has("error")){t.status="服务返回错误，已保留片段";return;}
                    String content="",reason="";
                    if(anthropic){
                        String kind=text(chunk,"type");
                        if("message_stop".equals(kind)){
                            t.done=("end_turn".equals(finish)||"stop_sequence".equals(finish))&&answer.length()>0;
                            t.status=t.done?"":"max_tokens".equals(finish)?"已达回复长度上限，已保存片段":"回答未完成，已保存片段";
                            return;
                        }
                        if("message_delta".equals(kind)){finish=text(child(chunk,"delta"),"stop_reason");continue;}
                        if("content_block_start".equals(kind)){
                            JsonObject block=child(chunk,"content_block");
                            if("text".equals(text(block,"type")))content=text(block,"text");
                            else if("thinking".equals(text(block,"type")))reason=text(block,"thinking");
                            else continue;
                        }else if("content_block_delta".equals(kind)){
                            JsonObject delta=child(chunk,"delta");String type=text(delta,"type");
                            if("text_delta".equals(type))content=text(delta,"text");
                            else if("thinking_delta".equals(type))reason=text(delta,"thinking");
                            else if("summary_text_delta".equals(type))reason=text(delta,"text");
                            else continue;
                        }else continue;
                    }else{
                        JsonArray choices=chunk.getAsJsonArray("choices");
                        if(choices==null||choices.size()==0)continue;
                        JsonObject first=choices.get(0).getAsJsonObject(),delta=child(first,"delta");
                        if(!text(first,"finish_reason").isEmpty())finish=text(first,"finish_reason");
                        content=text(delta,"content");reason=text(delta,"reasoning_content");
                    }
                    int length=answer.length()+thought.length()+content.length()+reason.length();
                    if(length>MAX_TURN)throw new LineTooLong();
                    answer.append(content);thought.append(reason);
                    if(length>0&&now-last>(length>16000?250000000L:75000000L)){
                        if(t.reply.length()==answer.length()&&t.summary.length()==thought.length())continue;
                        last=now;
                        if(t.reply.length()!=answer.length())t.reply=answer.toString();
                        if(t.summary.length()!=thought.length())t.summary=thought.toString();
                        sink.changed(t);
                    }
                }
            }
        }catch(LineTooLong e){t.status="单次回答过长，已保存当前内容";}
        catch(Failure e){t.status=e.getMessage();}
        catch(SocketTimeoutException e){t.status="请求超时，保留已有片段，未重发";}
        catch(javax.net.ssl.SSLException e){t.status="安全连接未通过验证";}
        catch(Exception e){t.status="连接中断，已保留片段，未重发";}
        finally{
            current=null;if(c!=null)c.disconnect();
            if(t.reply.length()!=answer.length())t.reply=answer.toString();
            if(t.summary.length()!=thought.length())t.summary=thought.toString();
            if(stopped&&!t.done)t.status="已停止，保留已有片段";
        }
    }
}
