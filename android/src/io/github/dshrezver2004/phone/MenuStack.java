package io.github.dshrezver2004.phone;

import java.util.ArrayDeque;
import java.util.function.Consumer;

/** Local navigation owns live pages, never routes, session data or network commands. */
final class MenuStack<T> {
    private final ArrayDeque<T> path=new ArrayDeque<>();
    private final Consumer<T> show,hide,dismiss;
    MenuStack(Consumer<T> show,Consumer<T> hide,Consumer<T> dismiss){
        this.show=show;this.hide=hide;this.dismiss=dismiss;
    }
    T top(){return path.peek();}
    boolean contains(T page){return path.contains(page);}
    void push(T page){
        if(path.contains(page))return;
        if(top()!=null)hide.accept(top());
        path.push(page);
        show.accept(page);
    }
    // Native Back, outside taps and button dismissals may notify us asynchronously.
    void closed(T page){
        boolean wasTop=top()==page;
        if(path.removeFirstOccurrence(page)&&wasTop&&top()!=null)show.accept(top());
    }
    boolean back(){
        if(top()==null)return false;
        T page=path.pop();
        dismiss.accept(page);
        if(top()!=null)show.accept(top());
        return true;
    }
    boolean accept(T page,Runnable apply){
        if(top()!=page)return false;
        apply.run();
        return back();
    }
    void clear(){while(top()!=null)dismiss.accept(path.pop());}
}
