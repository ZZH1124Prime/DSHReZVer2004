package io.github.dshrezver2004.phone;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.*;
import static io.github.dshrezver2004.phone.Host.*;

/** A short-lived reader scoped to a single authenticated peer or the local
 * encrypted index. Only the local implementation supports deleting a room. */
interface HistorySource {
    Catalog list(int size,JsonObject last)throws IOException;
    Snapshot page(String room,int size,long before,Snapshot prior)throws IOException;
    void select(String room)throws IOException;
    boolean create()throws IOException;
    // The same index drives both backends. Headers do not enter the
    // pagination cursor and expansion is scoped to one workspace and day.
    final class Days {
        static final int INITIAL=20;
        final Map<String,Boolean> choices=new HashMap<>();
        final List<JsonObject> visible=new ArrayList<>();
        String zone;
        static String day(JsonObject row,java.time.ZoneId z){
            long t=row.has("updatedAt")?row.get("updatedAt").getAsLong():0;
            return t<=0?"更早":java.time.Instant.ofEpochMilli(t).atZone(z).toLocalDate().toString();
        }
        static boolean header(JsonObject row){return row.has("_day");}
        void rebuild(List<?> source){
            java.time.ZoneId z=java.time.ZoneId.systemDefault();
            if(!z.getId().equals(zone)){choices.clear();zone=z.getId();}
            visible.clear();
            List<JsonObject> sorted=new ArrayList<>(source.size());
            for(Object x:source)sorted.add((JsonObject)x);
            sorted.sort((a,b)->Long.compare(b.get("updatedAt").getAsLong(),a.get("updatedAt").getAsLong()));
            Map<String,List<JsonObject>> grouped=new LinkedHashMap<>();
            for(JsonObject row:sorted){
                String key=text(row,"workspaceId")+"#"+day(row,z);
                grouped.computeIfAbsent(key,k->new ArrayList<>()).add(row);
            }
            Map<String,Integer> seen=new HashMap<>();
            for(Map.Entry<String,List<JsonObject>> g:grouped.entrySet()){
                String key=g.getKey();
                List<JsonObject> batch=g.getValue();
                JsonObject first=batch.get(0);
                String space=text(first,"workspaceId");
                int before=seen.getOrDefault(space,0),size=batch.size();
                seen.put(space,before+size);
                int count=choices.containsKey(key)?(choices.get(key)?size:0):Math.min(size,Math.max(0,INITIAL-before));
                String name=text(first,"workspaceTitle"),date=day(first,z);
                String label=name.isEmpty()?date:date+"  ·  "+name;
                visible.add(obj("_day",key,"label",label,"count",size,"shown",count));
                visible.addAll(batch.subList(0,count));
            }
        }
        void toggle(JsonObject row){
            choices.put(text(row,"_day"),row.get("shown").getAsInt()<row.get("count").getAsInt());
        }
    }
    final class Remote implements HistorySource {
        final Host h;
        Remote(Host h){this.h=h;}
        public Catalog list(int size,JsonObject cursor)throws IOException{return h.catalog(size,cursor);}
        public Snapshot page(String id,int size,long before,Snapshot prior)throws IOException{
            return before<0?h.changed(id,size,prior):h.read(id,size,before);
        }
        public void select(String id)throws IOException{
            if(!h.state.lastGrant.isEmpty())throw new Failure("请先核对会话设置。");
            h.state.sid=id;h.save();
        }
        public boolean create()throws IOException{return h.newConversation(true);}
    }
    final class Local implements HistorySource {
        final Blue.Config cfg;
        final BlueStore storage;
        Local(BlueStore s)throws IOException{storage=s;cfg=s.open();}
        public Catalog list(int size,JsonObject last){
            Catalog result=new Catalog();
            List<String> ids=new ArrayList<>(cfg.rooms.keySet());Collections.reverse(ids);
            ids.sort((a,b)->Long.compare(cfg.updated.getOrDefault(b,0L),cfg.updated.getOrDefault(a,0L)));
            int start=last==null?0:ids.indexOf(text(last,"sessionId"))+1;
            if(start==0&&last!=null)return result;
            for(int i=start;i<ids.size()&&result.size()<size;i++){
                String id=ids.get(i);
                result.add(obj("sessionId",id,"running",false,"updatedAt",cfg.updated.getOrDefault(id,0L),
                    "rounds",cfg.rooms.get(id),"projections",obj("values",obj("title",storage.title(cfg,id)))));
            }
            result.more=start+result.size()<ids.size();
            return result;
        }
        public Snapshot page(String id,int size,long before,Snapshot prior)throws IOException{
            if(!id.equals(cfg.current))throw new Failure("会话已切换。");
            int count=cfg.rooms.getOrDefault(id,0);
            int end=before<0?count:(int)Math.min(count,before);
            return project(id,storage.title(cfg,id),count,end,storage.read(cfg,end));
        }
        static Snapshot project(String id,String title,int count,int end,List<Blue.Turn> turns){
            Snapshot s=new Snapshot();s.id=id;s.route="local#"+id;s.title=title;s.cursor=count;
            s.first=end-turns.size();s.more=s.first>0;s.before=end==count?-1:end;s.locked=s.before>=0;
            long i=s.first;
            for(Blue.Turn t:turns){
                s.parts.add(new Follow.Part("q"+i,true,t.question,""));
                s.parts.add(new Follow.Part("b"+i++,false,t.done?t.reply:t.reply+"\n\n["+t.status+"]",t.summary));
                if(i==end&&!t.done){s.status=t.status+" · 可编辑后主动发送";s.retry=t.question;}
            }
            return s;
        }
        public void select(String id)throws IOException{cfg.selectRoom(id);storage.save(cfg);}
        public boolean create()throws IOException{cfg.newRoom();storage.save(cfg);return true;}
        void rename(String id,String name)throws IOException{
            if(!cfg.current.equals(id))throw new Failure("会话已切换。");
            cfg.names.put(id,name);storage.save(cfg);
        }
        void delete(String id)throws IOException{storage.delete(cfg,id);}
    }
}
