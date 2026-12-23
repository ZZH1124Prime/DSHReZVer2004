package io.github.dshrezver2004.phone;
import java.io.*;
import java.util.*;

/** One AES-GCM sealed file per turn. No blue record enters connection.v1. */
final class BlueStore {
    static final int PAGE_TURNS=12, PAGE_CHARS=180000;
    interface Sealed {
        <T>T read(Class<T> type,T fallback)throws IOException;
        void write(Object s)throws IOException;
        default void delete()throws IOException{throw new IOException();}
    }
    interface Backend {Sealed seal(String filename);}
    private final Backend storage;
    private final Sealed index;
    BlueStore(Backend s){storage=s;index=s.seal("blue.index");}
    Blue.Config open()throws IOException{
        Blue.Config blank=new Blue.Config();
        blank.provider.contextWindow=1000000;blank.provider.maxTokens=384000;
        Blue.Config cfg=index.read(Blue.Config.class,blank);
        cfg.normalize();return cfg;
    }
    void save(Blue.Config c)throws IOException{
        if(c.book!=null&&c.book.selected(c.provider.id,c.model))c.book.providers.get(c.provider.id).secret=c.key;
        index.write(c);
    }
    private Sealed entry(Blue.Config c,int n){
        return storage.seal("blue."+UUID.fromString(c.current)+"."+n);
    }
    void checkpoint(Blue.Config c,int n,Blue.Turn t)throws IOException{entry(c,n).write(t);}
    int reserve(Blue.Config c,Blue.Turn t)throws IOException{
        int n=c.rooms.getOrDefault(c.current,0);
        checkpoint(c,n,t);
        if(n==0&&!c.names.containsKey(c.current)){
            String first=t.question.trim().replaceAll("\\s+"," ");
            c.names.put(c.current,first.substring(0,first.offsetByCodePoints(0,Math.min(36,first.codePointCount(0,first.length())))));
        }
        c.rooms.remove(c.current);c.rooms.put(c.current,n+1);
        c.updated.put(c.current,System.currentTimeMillis());
        if(c.book!=null)c.book.choices.put(c.current,c.book.active);
        save(c);return n;
    }
    void delete(Blue.Config cfg,String id)throws IOException{
        if(!UUID.fromString(id).toString().equals(id)||!cfg.current.equals(id))throw new IOException();
        int count=cfg.rooms.getOrDefault(id,0);
        cfg.rooms.remove(id);cfg.names.remove(id);cfg.updated.remove(id);if(cfg.book!=null)cfg.book.choices.remove(id);cfg.current=UUID.randomUUID().toString();save(cfg);
        for(int n=0;n<count;n++)storage.seal("blue."+id+"."+n).delete();
    }
    List<Blue.Turn> read(Blue.Config c,int end)throws IOException{
        List<Blue.Turn> page=new ArrayList<>();
        int chars=0;
        for(int n=end-1;n>=Math.max(0,end-PAGE_TURNS)&&chars<PAGE_CHARS;n--){
            Blue.Turn t=entry(c,n).read(Blue.Turn.class,null);
            if(t==null)throw new IOException();
            chars+=t.question.length()+t.reply.length()+t.summary.length();page.add(t);
        }
        Collections.reverse(page);return page;
    }
}
