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
    // Match the pinned session-title first-prompt fallback, 5 words /
    // 40 UTF-8 bytes. No additional inference or provider request.
    static String firstTitle(String input){
        if(input==null)return "";
        String line=input.replaceAll("[\\p{Z}\\s]+"," ").replaceAll("[\\p{Cc}\\p{Cf}]","").trim();
        StringBuilder out=new StringBuilder();
        for(int i=0,words=1,bytes=0;i<line.length();){
            int cp=line.codePointAt(i);i+=Character.charCount(cp);
            if(cp==' '&&++words>5)break;
            bytes+=cp<128?1:cp<2048?2:cp<65536?3:4;
            if(bytes>40)break;
            out.appendCodePoint(cp);
        }
        return out.toString().trim();
    }
    String title(Blue.Config c,String id){
        String current=c.names.getOrDefault(id,"");
        if(!current.trim().isEmpty()||c.rooms.getOrDefault(id,0)==0)return current;
        try{
            Blue.Turn first=storage.seal("blue."+UUID.fromString(id)+".0").read(Blue.Turn.class,null);
            return first==null?"":firstTitle(first.question);
        }catch(IOException|IllegalArgumentException ignored){return "";}
    }
    int reserve(Blue.Config c,Blue.Turn t)throws IOException{
        int n=c.rooms.getOrDefault(c.current,0);
        checkpoint(c,n,t);
        if(n==0&&c.names.getOrDefault(c.current,"").trim().isEmpty())
            c.names.put(c.current,firstTitle(t.question));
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
