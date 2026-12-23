package io.github.dshrezver2004.phone;

import java.util.*;
import static io.github.dshrezver2004.phone.Host.Failure;

/** Sealed in the blue index. Each credential belongs to one provider;
 * the UI receives a key-free view. Room bindings are identifiers only. */
final class ModelBook {
    static int tokens(String input)throws Failure{
        String s=input.trim().toUpperCase(Locale.ROOT);
        if(!s.matches("[0-9]{1,9}([.][0-9]{1,6})?[KM]?"))throw new Failure("请输入整数或 K、M 数值。");
        int unit=s.endsWith("M")?1000000:s.endsWith("K")?1000:1;
        try{return new java.math.BigDecimal(unit==1?s:s.substring(0,s.length()-1))
            .multiply(java.math.BigDecimal.valueOf(unit)).intValueExact();}
        catch(ArithmeticException e){throw new Failure("令牌数量超出范围或不是整数。");}
    }
    static String label(int n){return n%1000000==0?n/1000000+"M":n%1000==0?n/1000+"K":String.valueOf(n);}
    static final class Model {
        String id,name;int context,output;
        Model(String id,String name,int context,int output){
            this.id=id;this.name=name;this.context=context;this.output=output;
        }
        String title(){return name.isEmpty()?Blue.display(id):name;}
        Blue.Provider profile(Blue.Provider base){
            Blue.Provider out=new Blue.Provider();
            out.name=base.name;out.id=base.id;out.baseUrl=base.baseUrl;out.protocol=base.protocol;
            out.modelName=name;out.contextWindow=context;out.maxTokens=output;
            return out;
        }
    }
    static final class Account {
        Blue.Provider base;
        String secret="";
        LinkedHashMap<String,Model> models=new LinkedHashMap<>();
        transient boolean saved;
        Account(Blue.Provider p,String key){base=p;secret=key;}
        boolean deepseek(){return Blue.DEFAULT.equals(base.baseUrl)||Blue.MESSAGES.equals(base.baseUrl);}
        Model make(String id){
            return new Model(id,Blue.display(id),deepseek()?1000000:128000,deepseek()?384000:8192);
        }
    }
    final LinkedHashMap<String,Account> providers=new LinkedHashMap<>();
    final HashMap<String,String> choices=new HashMap<>();
    String active="";
    private String ref(String provider,String model){return provider+"#"+model;}
    boolean selected(String p,String m){return active.equals(ref(p,m));}
    ModelBook visible(){
        ModelBook copy=new ModelBook();copy.active=active;
        for(Account a:providers.values()){
            Account safe=new Account(a.base,"");safe.saved=!a.secret.isEmpty();
            safe.models.putAll(a.models);copy.providers.put(a.base.id,safe);
        }
        return copy;
    }
    static ModelBook migrate(Blue.Config c){
        ModelBook b=new ModelBook();
        Account a=new Account(c.provider,c.key);
        b.providers.put(c.provider.id,a);
        a.models.put(c.model,new Model(c.model,c.provider.modelName,c.provider.contextWindow,c.provider.maxTokens));
        b.active=b.ref(a.base.id,c.model);
        // Old rooms shared a single model. Capture it before the first edit.
        for(String id:c.rooms.keySet())b.choices.put(id,b.active);
        return b;
    }
    void project(Blue.Config c){
        String[] pair=active.split("#",-1);
        Account a=providers.get(pair[0]);
        Model m=a!=null&&pair.length==2?a.models.get(pair[1]):null;
        if(m==null){c.key="";c.model="";c.provider=new Blue.Provider();return;}
        c.provider=m.profile(a.base);c.key=a.secret;c.model=m.id;
    }
    void choose(String p,String model)throws Failure{
        Account account=providers.get(p);
        if(account==null||!account.models.containsKey(model))throw new Failure("模型已变更，请重新选择。");
        active=ref(p,model);
    }
    private void replace(String from,String to){
        if(from.equals(active))active=to;
        for(Map.Entry<String,String> e:choices.entrySet())if(from.equals(e.getValue()))e.setValue(to);
    }
    void provider(String old,Blue.Provider profile,String key)throws Failure{
        profile.validate("model");
        Account a=providers.get(old);
        if(a==null&&!old.isEmpty())throw new Failure("提供商已变更。");
        if(!old.equals(profile.id)&&providers.containsKey(profile.id))throw new Failure("提供商 ID 已存在。");
        if(!key.isEmpty()&&!Blue.validKey(key))throw new Failure("手机 API Key 格式不正确。");
        if(a==null)a=new Account(profile,"");
        if(key.isEmpty()&&!a.secret.isEmpty()&&!profile.mayReuse(a.base))throw new Failure("请为新地址输入 API Key。");
        if(!old.equals(profile.id)){
            for(String id:a.models.keySet())replace(ref(old,id),ref(profile.id,id));
            providers.remove(old);
        }
        a.base=profile;if(!key.isEmpty())a.secret=key;
        providers.put(profile.id,a);
    }
    void put(String pid,String old,Model m)throws Failure{
        Account a=providers.get(pid);
        if(a==null||!old.isEmpty()&&!a.models.containsKey(old))throw new Failure("提供商或模型已变更。");
        m.profile(a.base).validate(m.id);
        if(!old.equals(m.id)&&a.models.containsKey(m.id))throw new Failure("模型 ID 已存在。");
        if(!old.isEmpty()&&!old.equals(m.id)){a.models.remove(old);replace(ref(pid,old),ref(pid,m.id));}
        a.models.put(m.id,m);
        if(active.isEmpty())active=ref(pid,m.id);
    }
    void remove(String pid,String mid)throws Failure{
        Account a=providers.get(pid);
        if(a==null)throw new Failure("提供商已变更。");
        if(mid.isEmpty()){
            for(String id:a.models.keySet())replace(ref(pid,id),"");
            providers.remove(pid);
        }else{a.models.remove(mid);replace(ref(pid,mid),"");}
        // Never silently send history to a different provider after deletion.
    }
}
