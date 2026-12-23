package io.github.dshrezver2004.phone;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.ImageView;

/** Static artwork. The fill changes only when a real handshake stage finishes. */
final class Eye extends ImageView {
    private float fill;
    private int color;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Bitmap mark;
    private static volatile Bitmap[] artwork;
    private static synchronized Bitmap[] sprites(android.content.res.Resources res){
        if(artwork==null)artwork=new Bitmap[]{
            BitmapFactory.decodeResource(res,R.drawable.rez_steel),
            BitmapFactory.decodeResource(res,R.drawable.rez_blue),
            BitmapFactory.decodeResource(res,R.drawable.welcome)};
        return artwork;
    }
    private final RectF bounds=new RectF();
    Eye(Context c,Runnable toggle,Runnable leave){
        super(c);
        setFocusable(true);setClickable(true);setLongClickable(true);
        GestureDetector gestures=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onDoubleTap(MotionEvent e){
                if(color==0&&fill==0)toggle.run();
                return true;
            }
            @Override public void onLongPress(MotionEvent e){performLongClick();}
        });
        setOnTouchListener((v,e)->{gestures.onTouchEvent(e);return true;});
        // TalkBack dispatches a semantic activation, not a raw tap.
        setOnClickListener(v->{
            android.view.accessibility.AccessibilityManager a=(android.view.accessibility.AccessibilityManager)c.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if(a!=null&&a.isTouchExplorationEnabled()&&color==0&&fill==0)toggle.run();
        });
        setOnLongClickListener(v->{if(color!=0||fill>0)leave.run();return true;});
        mark=sprites(getResources())[2];paint.setFilterBitmap(true);
        phase(0,0);
    }
    void phase(float stage,int rgb){
        fill=stage;color=rgb;
        setContentDescription(color==0?(fill>0?"正在打开，长按取消":"双击切换到独立聊天"):"长按切换到远程对话");
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas){
        float side=Math.min(getWidth(),getHeight())*.72f;
        canvas.save();canvas.translate((getWidth()-side)/2,(getHeight()-side)/2);
        bounds.set(0,0,side,side);paint.setShader(null);paint.setColorFilter(null);paint.setColor(Color.WHITE);
        Bitmap[] lit=artwork;
        if(color==0){
            canvas.save();canvas.clipRect(0,0,side,side*(1-fill)+side*.018f);
            canvas.drawBitmap(mark,null,bounds,paint);canvas.restore();
        }
        if(lit!=null&&color!=0)canvas.drawBitmap(lit[1],null,bounds,paint);
        else if(lit!=null&&fill>0){
            float boundary=side*(1-fill),fade=side*.018f;
            canvas.save();canvas.clipRect(0,boundary+fade,side,side);canvas.drawBitmap(lit[0],null,bounds,paint);canvas.restore();
            for(int i=0;i<4;i++){
                canvas.save();canvas.clipRect(0,boundary-fade+i*fade*.5f,side,boundary-fade+(i+1)*fade*.5f);
                paint.setAlpha(i*64+32);canvas.drawBitmap(lit[0],null,bounds,paint);canvas.restore();
            }
            paint.setAlpha(255);
        }
        canvas.restore();
    }
}
