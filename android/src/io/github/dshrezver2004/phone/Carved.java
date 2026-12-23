package io.github.dshrezver2004.phone;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import static io.github.dshrezver2004.phone.Palette.*;

final class Carved extends Drawable {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path oct=new Path(),arrow=new Path();
    private final LinearGradient normal=new LinearGradient(0,2,0,42,0xffc2492e,0xff922314,Shader.TileMode.CLAMP);
    private final String action;
    Carved(String name){
        action=name;p.setStrokeCap(Paint.Cap.ROUND);
        oct.moveTo(12,2);oct.lineTo(32,2);oct.lineTo(42,12);oct.lineTo(42,32);
        oct.lineTo(32,42);oct.lineTo(12,42);oct.lineTo(2,32);oct.lineTo(2,12);oct.close();
        arrow.moveTo(22,32);arrow.lineTo(22,13);arrow.moveTo(12,23);arrow.lineTo(22,13);arrow.lineTo(32,23);
    }
    public boolean isStateful(){return true;}
    protected boolean onStateChange(int[] state){invalidateSelf();return true;}
    private boolean has(int state){for(int s:getState())if(s==state)return true;return false;}
    public void draw(Canvas c){
        Rect b=getBounds();float s=Math.min(b.width(),b.height())/("菜单".equals(action)?52f:61f);
        c.save();c.translate(b.exactCenterX(),b.exactCenterY());c.scale(s,s);c.translate(-22,-22);
        boolean on=has(android.R.attr.state_enabled),held=has(android.R.attr.state_pressed),focus=has(android.R.attr.state_focused);
        p.reset();p.setAntiAlias(true);p.setStrokeCap(Paint.Cap.ROUND);
        if(action.equals("菜单")){
            p.setColor(focus||held?RED:INK);p.setStrokeWidth(2);
            c.drawLine(12,16,32,16,p);c.drawLine(12,22,26,22,p);c.drawLine(12,28,32,28,p);
        }else{
            if(held)c.translate(0,1);
            if(on&&!held)p.setShader(normal);else p.setColor(on?0xff7d2015:EDGE);
            c.drawPath(oct,p);p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.2f);
            p.setColor(on?0xff902f1b:SHADOW);c.drawPath(oct,p);
            c.save();c.scale(.93f,.93f,22,22);p.setColor(held?0x65441009:0x80ffe7cf);c.drawPath(oct,p);c.restore();
            p.setColor(WHITE);p.setStrokeWidth(3);p.setStrokeCap(Paint.Cap.SQUARE);
            if(action.equals("停止")){p.setStyle(Paint.Style.FILL);c.drawRect(15,15,29,29,p);}
            else c.drawPath(arrow,p);
        }
        if(focus){p.setStyle(Paint.Style.STROKE);p.setColor(FOCUS);p.setStrokeWidth(1.5f);c.drawRoundRect(-1,-1,45,45,11,11,p);}
        c.restore();
    }
    public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    public void setAlpha(int n){}
    public void setColorFilter(ColorFilter f){}
}
