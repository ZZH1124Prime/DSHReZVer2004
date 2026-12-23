package io.github.dshrezver2004.phone;

import com.google.gson.*;
import java.io.IOException;
import java.util.*;
import static io.github.dshrezver2004.phone.Host.*;

/** A capability is usable only with the same signed pairing, live lease and selected session.
 * Never restore a capability automatically after a process restart. */
final class Takeover {
    final String sid,id;
    Takeover(String sid){this(sid,UUID.randomUUID().toString());}
    Takeover(String sid,String id){this.sid=sid;this.id=id;}
    private JsonObject packet(String action){return obj("action",action,"sid",sid,"id",id);}
    JsonObject call(Host h,String op)throws IOException{
        if(!h.state.sid.equals(sid)&&!"exit".equals(op))throw new Failure("会话已切换。");
        return h.rpc("rez/mode",packet(op));
    }
    void request(Host h)throws IOException{
        if(!h.state.takeover)throw new Failure("请先将电脑更新到支持会话设置的版本。");
        if(h.state.uncertain()||!h.state.change.isEmpty())throw new Failure("请先核对上次操作。");
        if(!h.state.sid.equals(sid)||!h.state.lastGrant.isEmpty())throw new Failure("请先核对原会话。");
        JsonObject caps=h.rpc("rez/mode",obj("action","capabilities"));
        if(!h.state.hostId.equals(text(caps,"hostId"))||h.state.deviceId.isEmpty()||!h.state.deviceId.equals(text(caps,"deviceId")))
            throw new Failure("主机或设备身份已变化。");
        if(!flag(caps,"canTakeover",true))throw new Failure("此设备未获设置许可。");
        JsonObject a=packet("request");a.addProperty("challenge",text(caps,"challenge"));
        h.state.lastGrant=id;h.state.lastRoom=sid;h.save();
        String phase=text(h.rpc("rez/mode",a),"phase");
        if(!"active".equals(phase))throw new Failure("busy".equals(phase)?"主机正在处理其他操作，请稍后再试。":"设置权限已失效，请核对设备授权。");
    }
    static boolean active(JsonObject v){return "active".equals(text(v,"phase"));}
    static String label(JsonObject data){
        if(data.has("choices"))for(JsonElement e:data.getAsJsonArray("choices")){
            JsonObject m=e.getAsJsonObject();
            if(text(m,"key").equals(text(data,"selected")))return text(m,"label");
        }
        return "电脑默认模型";
    }
    JsonObject change(Host h,JsonObject before,String field,String value)throws IOException{
        if(!active(before)||!sid.equals(h.state.sid)||h.state.uncertain()||!h.state.change.isEmpty())
            throw new Failure("操作状态已变化，请核对会话。");
        JsonObject a=packet("apply");
        a.addProperty("request",UUID.randomUUID().toString());a.add("seq",before.get("seq"));
        a.addProperty("field",field);a.addProperty("value",value);
        h.state.lastOutcome="";h.state.changeHost=h.state.hostId;h.state.changeDevice=h.state.deviceId;h.state.change=text(a,"request");h.state.lastGrant=id;h.state.lastRoom=sid;h.save();
        JsonObject result=h.rpc("rez/mode",a);
        JsonObject after=call(h,"sync");
        if(!active(after))throw new Failure("授权已失效，请核对电脑会话。");
        boolean consistent="applied".equals(text(result,"phase"))&&after.get("seq").equals(result.get("seq"))&&
            value.equals(text(after,field.equals("model")?"selected":"title"));
        after.addProperty("applied",consistent);
        if(consistent||Arrays.asList("conflict","refused","busy").contains(text(result,"phase"))){
            h.state.change="";
            h.state.lastOutcome=(consistent?"电脑已确认":"电脑状态有变")+" · "+text(after,"title")+" · "+label(after);
            h.save();
        }
        return after;
    }
    static String reconcile(Host h)throws IOException{return reconcile(h,0);}
    static String reconcile(Host h,int step)throws IOException{
        try{return closeLease(h);}
        catch(Nearby.Unavailable offline){
            h.recoverExit(offline,step);
            return closeLease(h);
        }
    }
    private static String closeLease(Host h)throws IOException{
        State s=h.state;
        if(s.lastGrant.isEmpty()||!s.paired())return "";
        Takeover last=new Takeover(s.lastRoom,s.lastGrant);
        String result=s.lastOutcome;s.lastOutcome="";
        if(!s.change.isEmpty()){
            if(!s.hostId.equals(s.changeHost)||!s.deviceId.equals(s.changeDevice))throw new Failure("待核实的修改属于其他主机。");
            JsonObject a=last.packet("receipt");a.addProperty("request",s.change);
            JsonObject r=h.rpc("rez/mode",a);
            String phase=text(r,"phase");
            boolean known=Arrays.asList("applied","conflict","refused","invalid","incomplete","busy").contains(phase);
            if(known)s.change="";
            result=("applied".equals(phase)?"电脑已确认上次操作":known?"电脑未应用，状态已变化":"上次修改结果未知，仅可查阅")+" · "+text(r,"title");
        }
        if(!"released".equals(text(last.call(h,"exit"),"phase")))throw new Failure("请在电脑核对上次授权。");
        if(s.change.isEmpty()){s.lastRoom=s.lastGrant="";}
        h.save();return result;
    }
}
