package io.github.dshrezver2004.phone;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.function.IntConsumer;

/** Local only. Drawing cost is bounded by the available screen height, not the turn count. */
final class TurnRail extends View {
    private final IntConsumer onPick;
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp;
    private int count,index,preview=-1;
    private float down;
    TurnRail(Context c,IntConsumer picked){
        super(c);onPick=picked;dp=getResources().getDisplayMetrics().density;
        setFocusable(true);setClickable(true);setVisibility(GONE);
        ink.setStrokeCap(Paint.Cap.ROUND);
    }
    void position(int n,int current){
        current=Math.max(0,Math.min(current,n-1));
        if(n==count&&index==current)return;
        count=n;index=current;
        setVisibility(count>1?VISIBLE:GONE);
        setContentDescription("提问 "+(index+1)+" / "+count);invalidate();
    }
    private float span(){return Math.min(getHeight()-20*dp,Math.max(1,count-1)*11*dp);}
    private float top(){return (getHeight()-span())*.5f;}
    private int target(float y){
        return Math.max(0,Math.min(count-1,Math.round((y-top())/Math.max(1f,span())*(count-1))));
    }
    @Override protected void onDraw(Canvas canvas){
        if(count<2||span()<1)return;
        int n=Math.max(2,Math.min(count,1+(int)(span()/(7*dp))));
        int focus=Math.round((preview<0?index:preview)*(float)(n-1)/(count-1));
        float x=getWidth()-dp*3;
        for(int i=0;i<n;i++){
            boolean current=i==focus;
            float y=top()+span()*i/(n-1);
            ink.setColor(current?Palette.RED:0x776e675d);
            ink.setStrokeWidth((current?2:1)*dp);
            canvas.drawLine(x-(current?12:6)*dp,y,x,y,ink);
        }
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if(count<=1||e.getY()<top()-16*dp||e.getY()>top()+span()+16*dp)return false;
                getParent().requestDisallowInterceptTouchEvent(true);
                down=e.getY();preview=target(down);invalidate();return true;
            case MotionEvent.ACTION_MOVE:
                preview=target(e.getY());invalidate();return true;
            case MotionEvent.ACTION_UP:
                preview=target(e.getY());performClick();return true;
            case MotionEvent.ACTION_CANCEL:preview=-1;invalidate();return true;
            default:return true;
        }
    }
    @Override public boolean performClick(){
        super.performClick();
        int value=preview>=0?preview:index;preview=-1;invalidate();
        if(value<count)onPick.accept(value);
        return true;
    }
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo node){
        super.onInitializeAccessibilityNodeInfo(node);
        node.setScrollable(true);
        if(index>0)node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        if(index<count-1)node.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
    }
    @Override public boolean performAccessibilityAction(int action,android.os.Bundle data){
        if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD&&index+1<count){onPick.accept(index+1);return true;}
        if(action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD&&index>0){onPick.accept(index-1);return true;}
        return super.performAccessibilityAction(action,data);
    }
}
