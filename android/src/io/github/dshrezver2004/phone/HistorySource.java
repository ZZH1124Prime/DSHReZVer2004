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
            int start=last==null?0:ids.indexOf(text(last,"sessionId"))+1;
            if(start==0&&last!=null)return result;
            for(int i=start;i<ids.size()&&result.size()<size;i++){
                String id=ids.get(i);
                result.add(obj("sessionId",id,"running",false,"updatedAt",cfg.updated.getOrDefault(id,0L),
                    "rounds",cfg.rooms.get(id),"projections",obj("values",obj("title",cfg.names.getOrDefault(id,"")))));
            }
            result.more=start+result.size()<ids.size();
            return result;
        }
        public Snapshot page(String id,int size,long before,Snapshot prior)throws IOException{
            if(!id.equals(cfg.current))throw new Failure("会话已切换。");
            int count=cfg.rooms.getOrDefault(id,0);
            int end=before<0?count:(int)Math.min(count,before);
            return project(id,cfg.names.getOrDefault(id,""),count,end,storage.read(cfg,end));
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
