package io.github.dshrezver2004.phone;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;
import static io.github.dshrezver2004.phone.Host.*;

/** A key-free projection. Authority is requested only for the submitted edit,
 * never for browsing a conversation. Capture the original target, not a live
 * selection that might have changed between opening and saving the sheet. */
final class RemoteModels {
    final String route,sid,name,title;
    final long seq,revision;
    final ModelBook view=new ModelBook();
    private final Map<String,Long> versions=new HashMap<>();
    private final Map<String,String> keys=new HashMap<>();
    private final String selected;
    private static long number(JsonObject obj,String field){
        return obj.has(field)?obj.get(field).getAsLong():-1;
    }
    RemoteModels(State s,JsonObject raw)throws Failure{
        route=s.route(s.sid);sid=s.sid;title=text(raw,"title");
        name=s.hostName.isEmpty()?s.endpoint:s.hostName;
        seq=number(raw,"seq");revision=number(raw,"revision");selected=text(raw,"selected");
        if(seq<0||sid.isEmpty()&&!flag(raw,"draft",true)||!sid.equals(text(raw,"sid")))throw new Failure("会话已变化。");
        for(JsonElement el:raw.getAsJsonArray("providers")){
            JsonObject row=el.getAsJsonObject();
            Blue.Provider p=new Blue.Provider();
            p.id=text(row,"id");p.name=text(row,"name");
            // Non-DeepSeek profiles expose no URL, not even to the mobile view.
            if(!p.id.equals("deepseek-official"))p.baseUrl="";
            ModelBook.Account a=new ModelBook.Account(p,"");a.saved=true;
            view.providers.put(p.id,a);versions.put(p.id,number(row,"revision"));
            for(JsonElement entry:row.getAsJsonArray("models")){
                JsonObject m=entry.getAsJsonObject();String mid=text(m,"id"),key=text(m,"key");
                a.models.put(mid,new ModelBook.Model(mid,text(m,"name"),(int)number(m,"context"),(int)number(m,"output")));
                String ref=p.id+"#"+mid;keys.put(ref,key);
                if(key.equals(selected))view.active=ref;
            }
        }
    }
    boolean canAdd(String pid){return versions.containsKey(pid)&&versions.get(pid)>=0;}
    static RemoteModels draft(Host h)throws IOException{
        State view=h.state.reader();view.sid="";
        JsonObject result=h.rpc("rez/mode",obj("action","draft-models"));
        result.addProperty("draft",true);result.addProperty("seq",0);
        return new RemoteModels(view,result);
    }
    static RemoteModels read(Host h)throws IOException{
        State s=h.state;
        if(!s.paired()||s.sid.isEmpty())throw new Failure("请先打开电脑会话。");
        if(!s.lastGrant.isEmpty()||!s.change.isEmpty())throw new Failure("请先核对上次操作。");
        if(!s.providersV1)throw new Failure("请更新电脑端后再管理模型。");
        return new RemoteModels(s,new Takeover(s.sid).call(h,"book"));
    }
    private interface Edit { void write(Takeover lease)throws IOException; }
    private void authorized(Host h,Edit edit)throws IOException{
        if(!route.equals(h.state.route(h.state.sid))||!h.state.paired())throw new Failure("设备或会话已切换。");
        Takeover lease=new Takeover(sid);
        try{
            lease.request(h);
            edit.write(lease);
        }finally{
            if(h.state.lastGrant.equals(lease.id)&&h.state.paired())Takeover.reconcile(h);
        }
    }
    private void change(Host h,String field,String value)throws IOException{
        authorized(h,lease->{
            JsonObject now=lease.call(h,"status");
            if(!Takeover.active(now)||number(now,"seq")!=seq||!selected.equals(text(now,"selected")))
                throw new Failure("电脑会话已变化，请重新打开。");
            if(!flag(lease.change(h,now,field,value),"applied",true))throw new Failure("电脑未应用修改，请核对会话。");
        });
    }
    void select(Host h,String pid,String model)throws IOException{
        String key=keys.get(pid+"#"+model);
        if(key==null)throw new Failure("模型已变化。");
        change(h,"model",key);
    }
    void rename(Host h,String name)throws IOException{
        if(name.trim().isEmpty()||name.length()>60)throw new Failure("请填写 1 至 60 个字符。");
        change(h,"title",name.trim());
    }
    void append(Host h,Blue.Provider provider,ModelBook.Model m,String newSecret)throws IOException{
        String pid=provider.id;
        boolean create=newSecret!=null;
        if(create){
            if(!Blue.validKey(newSecret)||!pid.matches("[a-z][a-z0-9-]{0,47}")||view.providers.containsKey(pid))
                throw new Failure("请检查新提供商 ID 和 API Key。");
            m.profile(provider).validate(m.id);
        }else if(!canAdd(pid)||view.providers.get(pid).models.containsKey(m.id))throw new Failure("模型已存在或此提供商不可修改。");
        authorized(h,lease->{
            String request=UUID.randomUUID().toString();
            JsonObject profile=create?obj("name",provider.name,"baseURL",provider.baseUrl,"secret",newSecret,
                "api",provider.messages()?"anthropic-messages":"openai-completions"):null;
            JsonObject a=obj("action","append","sid",sid,"id",lease.id,"seq",seq,"request",request,
                "pid",pid,"revision",create?revision:versions.get(pid),"profile",profile,
                "model",obj("id",m.id,"name",m.title(),"contextWindow",m.context,"maxTokens",m.output));
            State s=h.state;
            s.changeHost=s.hostId;s.changeDevice=s.deviceId;s.change=request;s.lastOutcome="";h.save();
            String phase;
            try{phase=text(h.rpc("rez/mode",a),"phase");}
            finally{if(profile!=null)profile.remove("secret");}
            if(Arrays.asList("applied","invalid","conflict","refused","busy","incomplete").contains(phase)){s.change="";h.save();}
            if(!"applied".equals(phase))throw new Failure("conflict".equals(phase)?"提供商或模型已存在，或配置已变化。":
                "invalid".equals(phase)?"请检查提供商地址和模型参数。":"incomplete".equals(phase)?"已建提供商，请在电脑核对密钥。":
                "unknown".equals(phase)?"保存结果待核对。":"电脑暂时无法应用修改。");
        });
    }
}
