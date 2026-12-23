package io.github.dshrezver2004.phone;

import android.app.Dialog;
import android.view.View;
import android.view.ViewGroup;
import java.util.ArrayList;

/** Hiding an Android dialog keeps its original child views, focus, scroll and expansion state. */
final class Panels {
    private final MenuStack<Dialog> stack=new MenuStack<>(Dialog::show,Dialog::hide,Dialog::dismiss);
    Dialog top(){return stack.top();}
    boolean current(Dialog d){return stack.top()==d&&(d==null||d.isShowing());}
    boolean contains(Dialog d){return stack.contains(d);}
    void open(Dialog d){open(d,null);}
    void open(Dialog d,Runnable cleanup){
        d.setOnDismissListener(ignored->{
            unlock(d);stack.closed(d);
            if(cleanup!=null)cleanup.run();
        });
        stack.push(d);
    }
    private Dialog writing;
    private final ArrayList<View> frozen=new ArrayList<>();
    private void freeze(View v){
        if(v.isEnabled()&&(v instanceof android.widget.Button||v instanceof android.widget.EditText)){
            frozen.add(v);v.setEnabled(false);
        }
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++)freeze(group.getChildAt(i));
        }
    }
    // Only while committing an explicit local write. A failed write returns to the same draft.
    boolean begin(Dialog d){
        if(!current(d)||writing!=null)return false;
        writing=d;d.setCancelable(false);freeze(d.getWindow().getDecorView());return true;
    }
    void unlock(Dialog d){
        if(writing!=d)return;
        for(View v:frozen)v.setEnabled(true);
        frozen.clear();writing=null;d.setCancelable(true);
    }
    boolean back(){return writing!=null||stack.back();}
    void close(Dialog d){if(current(d))back();}
    void accept(Dialog d,Runnable update){if(current(d)){unlock(d);stack.accept(d,update);}}
    void clear(){if(writing!=null)unlock(writing);stack.clear();}
}
