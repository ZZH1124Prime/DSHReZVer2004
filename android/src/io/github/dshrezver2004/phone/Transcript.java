package io.github.dshrezver2004.phone;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;

/** Per-view disclosure state. Only a tap reveals a public summary. */
final class Transcript {
    // Keep the original sequence keys for replay and receipts. Group only
    // adjacent assistant summaries up to the first answer or a role boundary.
    static List<Follow.Part> group(List<Follow.Part> items){
        List<Follow.Part> out=new ArrayList<>();
        for(int i=0;i<items.size();i++){
            Follow.Part p=items.get(i);
            if(!p.user&&!p.receipt&&p.body.isEmpty()&&!p.thought.isEmpty()){
                StringBuilder note=new StringBuilder(p.thought);
                String answer="";
                while(i+1<items.size()){
                    Follow.Part next=items.get(i+1);
                    if(next.user||next.receipt)break;
                    i++;
                    if(!next.thought.isEmpty())note.append("\n").append(next.thought);
                    if(!next.body.isEmpty()){answer=next.body;break;}
                }
                p=new Follow.Part(p.key,false,answer,note.toString());
            }
            out.add(p);
        }
        return out;
    }
    private final Set<String> expanded=new LinkedHashSet<>();
    boolean visible(Follow.Part p){return !p.thought.isEmpty()&&expanded.contains(p.key);}
    boolean toggle(Follow.Part p){
        if(p.thought.isEmpty())return false;
        if(!expanded.remove(p.key)){
            expanded.add(p.key);
            if(expanded.size()>256)expanded.remove(expanded.iterator().next());
        }
        return visible(p);
    }
    void settle(Follow.Part from,Follow.Part to){
        if(from!=null&&to!=null&&!to.user&&expanded.remove(from.key)&&!to.thought.isEmpty())expanded.add(to.key);
    }
    void clear(){expanded.clear();}
}
