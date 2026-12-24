package io.github.dshrezver2004.phone;

import java.util.*;
import static io.github.dshrezver2004.phone.Host.Snapshot;

/** The tail stays authoritative. Only older immutable windows scroll through the viewport.
 * Evicted remote windows carry cursor numbers, never views or copied message contents. */
final class Pages {
    /** A bounded rolling sample per link, never persisted. Unknown links
     * start small. Only a complete measured read can unlock speculation. */
    static final class Budget {
        private static final Map<String,Budget> samples=new LinkedHashMap<>(10,.75f,true);
        static synchronized Budget link(String id){
            Budget b=samples.computeIfAbsent(id,k->new Budget());
            if(samples.size()>10)samples.remove(samples.keySet().iterator().next());
            return b;
        }
        private int pending;
        private long last,lastRate,attempt;
        private double unitsPerMs,delay,smallReply;
        synchronized void begin(){pending++;}
        synchronized void end(long start,int units){
            pending=Math.max(0,pending-1);
            last=System.nanoTime();
            double elapsed=Math.max(1,(last-start)/1e6);
            if(units<=0){delay=unitsPerMs=smallReply=0;last=lastRate=0;return;}
            if(units<1024)smallReply=units/elapsed;
            if(units<1024||delay==0)delay=delay==0?elapsed:delay*.6+elapsed*.4;
            if(units>=1024){
                lastRate=last;
                double speed=units/elapsed;
                unitsPerMs=unitsPerMs==0||speed<unitsPerMs?speed:.5*(speed+unitsPerMs);
            }
        }
        synchronized boolean probeDue(){
            long now=System.nanoTime();
            if(pending>0||now-lastRate<20_000_000_000L||now-attempt<20_000_000_000L||now-last<2_000_000_000L)return false;
            attempt=now;return true;
        }
        synchronized boolean recent(){return last!=0&&System.nanoTime()-last<25_000_000_000L;}
        synchronized boolean spare(){
            return pending==0&&System.nanoTime()-lastRate<20_000_000_000L&&delay<120&&unitsPerMs>=280;
        }
        synchronized int count(){
            if(spare())return 16;
            if(pending>0||delay>=250||unitsPerMs<128||System.nanoTime()-lastRate>=20_000_000_000L)return 6;
            return 10;
        }
        synchronized long latency(){return last==0||delay<=0?0:Math.max(1,Math.round(delay));}
        synchronized double rate(){
            // Prefer actual bulk reads. Small replies still give a measured
            // application rate, but cannot authorize a speculative read.
            if(last==0)return 0;
            return (lastRate==0||last-lastRate>=20_000_000_000L?smallReply:unitsPerMs)/1000;
        }
        static String label(double mb){
            return mb<=0?"—":mb<.000001?"<0.000001 MB/s":String.format(Locale.ROOT,
                mb>=.01?"%.2f MB/s":mb>=.0001?"%.4f MB/s":"%.6f MB/s",mb);
        }
        static String identity(Host.State state){return state==null?"local":state.route("")+"#"+state.endpoint;}
        static Budget of(Host.State state){return link(identity(state));}
        static int utf8(String s){
            int n=0;
            for(int i=0;i<s.length();i++){
                char c=s.charAt(i);
                if(c<128)n++;
                else if(c<2048)n+=2;
                else if(Character.isHighSurrogate(c)&&i+1<s.length()&&Character.isLowSurrogate(s.charAt(i+1))){n+=4;i++;}
                else n+=3;
            }
            return n;
        }
    }
    private final Deque<Snapshot> older=new ArrayDeque<>();
    private final Deque<Long> ahead=new ArrayDeque<>();
    private static final int WINDOWS=2;
    void clear(){older.clear();ahead.clear();}
    long first(Snapshot live){return older.isEmpty()?live.first:older.peekFirst().first;}
    boolean more(Snapshot live){return first(live)>0&&(older.isEmpty()?live:older.peekFirst()).more;}
    boolean atTail(Snapshot live,boolean local){
        return local?older.isEmpty()||older.peekLast().before>=live.first:ahead.isEmpty();
    }
    long next(boolean local){return local?older.peekLast().before:ahead.getFirst();}
    void prepend(Snapshot incoming,boolean local){
        older.addFirst(incoming);
        if(older.size()>WINDOWS){
            Snapshot dropped=older.removeLast();
            if(!local)ahead.addFirst(dropped.before);
        }
    }
    void append(Snapshot incoming,boolean local){
        if(!local)ahead.removeFirst();
        older.addLast(incoming);
        if(older.size()>WINDOWS)older.removeFirst();
    }
    // A turn added on the computer can push a line out of the latest page
    // while the reader is looking at that very line. Keep the old prefix.
    void advance(Snapshot prior,Snapshot current,boolean local,boolean pinned){
        if(prior==null||prior==current||prior.first<0||prior.first>=current.first)return;
        if(!atTail(prior,local)){
            if(!local&&current.first>prior.first)ahead.addLast(current.first);
            return;
        }
        if(pinned){clear();return;}
        Snapshot retained=new Snapshot();
        retained.first=prior.first;retained.more=prior.more;retained.before=current.first;
        for(Follow.Part p:prior.parts){
            try{
                if(Long.parseLong(p.key.substring(1))<current.first)retained.parts.add(p);
            }catch(NumberFormatException ignored){}
        }
        if(retained.parts.isEmpty())return;
        if(!older.isEmpty()&&older.peekLast().parts.size()+retained.parts.size()<=24){
            Snapshot last=older.peekLast();last.parts.addAll(retained.parts);last.before=retained.before;
        }else older.addLast(retained);
        // Continue reading old messages, rather than dropping the user's anchor.
        if(older.size()>WINDOWS){Snapshot tail=older.removeLast();if(!local)ahead.addFirst(tail.before);}
    }
    List<Follow.Part> displayed(Snapshot live,boolean local){
        Map<String,Follow.Part> parts=new LinkedHashMap<>();
        for(Snapshot s:older)for(Follow.Part p:s.parts)parts.put(p.key,p);
        if(atTail(live,local))for(Follow.Part p:live.parts)parts.put(p.key,p);
        return new ArrayList<>(parts.values());
    }
}
