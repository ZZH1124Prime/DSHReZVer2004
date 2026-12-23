package io.github.dshrezver2004.phone;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.widget.ImageView;

/** Static artwork. The fill changes only when a real handshake stage finishes. */
final class Eye extends ImageView {
    private final GestureDetector gestures;
    private final EyeActions confirm;
    private float fill;
    private int color;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Bitmap mark;
    private static volatile Bitmap[] artwork;
    private static synchronized Bitmap[] sprites(android.content.res.Resources res){
        if(artwork==null)artwork=new Bitmap[]{
            BitmapFactory.decodeResource(res,R.drawable.rez_steel),
            BitmapFactory.decodeResource(res,R.drawable.rez_red),
            BitmapFactory.decodeResource(res,R.drawable.rez_blue),
            BitmapFactory.decodeResource(res,R.drawable.welcome)};
        return artwork;
    }
    private final RectF bounds=new RectF();
    Eye(Context c,Runnable single,Runnable twice,Runnable leave){
        super(c);
        setFocusable(true);setClickable(true);setLongClickable(true);
        confirm=new EyeActions(single,twice,leave);
        setOnClickListener(v->confirm.single());
        setOnLongClickListener(v->{confirm.hold();return true;});
        mark=sprites(getResources())[3];
        paint.setFilterBitmap(true);
        gestures=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
            public boolean onDown(MotionEvent e){return true;}
            public boolean onSingleTapConfirmed(MotionEvent e){if(isAttachedToWindow()&&hasWindowFocus())performClick();return true;}
            public boolean onDoubleTap(MotionEvent e){if(isAttachedToWindow()&&hasWindowFocus())confirm.twice();return true;}
            public void onLongPress(MotionEvent e){if(isAttachedToWindow()&&hasWindowFocus())performLongClick();}
        });
        phase(0,0);
    }
    @Override public boolean onTouchEvent(MotionEvent e){if(e.getActionMasked()==MotionEvent.ACTION_DOWN)confirm.down();gestures.onTouchEvent(e);return true;}
    void phase(float stage,int rgb){
        fill=stage;color=rgb;
        setContentDescription(color==0?(fill>0?"连接中，长按退出等待":"单击申请接管，双击独立聊天"):
            color==0xffff3624?"红眼接管，单击会话设置，长按退出":"蓝眼独立聊天，单击设置，长按退出");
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
        if(lit!=null&&color!=0)canvas.drawBitmap(lit[color==0xffff3624?1:2],null,bounds,paint);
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
