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
    // A negative-only rolling index. It contains no message text and is never
    // exported. A possible match is verified against the sealed turn.
    private final LinkedHashMap<String,BitSet> hints=new LinkedHashMap<>(64,.75f,true);
    private static int hash(String s,int i){return (s.charAt(i)*113+s.charAt(i+1))&4095;}
    private static BitSet filter(String s){
        BitSet result=new BitSet(4096);
        for(int i=0;i<s.length()-1;i++)result.set(hash(s,i));
        return result;
    }
    String match(String id,int n,String query)throws IOException{
        String key=id+"#"+n;
        synchronized(hints){
            BitSet hint=hints.get(key);
            if(hint!=null)for(int i=0;i<query.length()-1;i++)if(!hint.get(hash(query,i)))return null;
        }
        Blue.Turn t=storage.seal("blue."+UUID.fromString(id)+"."+n).read(Blue.Turn.class,null);
        if(t==null)return null;
        String content=(t.question+"\n"+t.reply).toLowerCase(Locale.ROOT);
        if(t.done&&query.length()>1)synchronized(hints){
            if(!hints.containsKey(key))hints.put(key,filter(content));
            if(hints.size()>1024)hints.remove(hints.keySet().iterator().next());
        }
        int at=content.indexOf(query);
        if(at<0)return null;
        String original=t.question+"\n"+t.reply;
        int start=Math.max(0,Math.min(at-36,original.length()-1)),end=Math.min(original.length(),at+100);
        return original.substring(start,end).replace('\n',' ').trim();
    }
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
    private Sealed note(String id,int n){return storage.seal("blue."+UUID.fromString(id)+"."+n+".summary");}
    String summary(String id,long index)throws IOException{
        if(index<0||index>Integer.MAX_VALUE)throw new IOException();
        String text=note(id,(int)index).read(String.class,null);
        if(text==null)throw new IOException();
        return text;
    }
    void checkpoint(Blue.Config c,int n,Blue.Turn t)throws IOException{
        if(t.summary.isEmpty()){entry(c,n).write(t);return;}
        // Publish the sealed body before publishing its reference. Old single-file
        // entries are split lazily once, preserving their original encrypted backup on error.
        note(c.current,n).write(t.summary);
        Blue.Turn view=new Blue.Turn(t.question);view.hasSummary=true;view.summaryLength=t.summary.length();view.done=t.done;
        view.reply=t.reply;view.status=t.status;view.draftText=t.draftText;
        entry(c,n).write(view);
    }
    private Blue.Turn load(Blue.Config c,int n)throws IOException{
        Blue.Turn t=entry(c,n).read(Blue.Turn.class,null);
        if(t==null)throw new IOException();
        if(!t.summary.isEmpty()){
            try{checkpoint(c,n,t);t.summaryLength=t.summary.length();t.summary="";t.hasSummary=true;}catch(IOException ignored){}
        }
        return t;
    }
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
        synchronized(hints){hints.keySet().removeIf(k->k.startsWith(id+"#"));}
        for(int n=0;n<count;n++){storage.seal("blue."+id+"."+n).delete();note(id,n).delete();}
    }
    List<Blue.Turn> forward(Blue.Config c,int start,int upper)throws IOException{
        List<Blue.Turn> result=new ArrayList<>();int size=0;
        for(int k=start;k<Math.min(start+PAGE_TURNS,upper)&&(result.size()<2||size<PAGE_CHARS);k++){
            Blue.Turn t=load(c,k);
            result.add(t);size+=t.question.length()+t.reply.length()+t.summary.length();
        }
        return result;
    }
    List<Blue.Turn> read(Blue.Config c,int end)throws IOException{
        return read(c,end,0L);
    }
    // Only a display window has a deadline. The model context never depends on disk speed.
    List<Blue.Turn> read(Blue.Config c,int end,long deadline)throws IOException{
        List<Blue.Turn> page=new ArrayList<>();
        int chars=0;
        for(int n=end-1;n>=Math.max(0,end-PAGE_TURNS)&&(page.size()<2||chars<PAGE_CHARS);n--){
            Blue.Turn t=load(c,n);
            chars+=t.question.length()+t.reply.length()+t.summary.length();page.add(t);
            if(deadline!=0&&page.size()>=2&&System.nanoTime()>=deadline)break;
        }
        Collections.reverse(page);return page;
    }
}
