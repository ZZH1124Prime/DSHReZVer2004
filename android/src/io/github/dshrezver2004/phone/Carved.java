package io.github.dshrezver2004.phone;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import static io.github.dshrezver2004.phone.Palette.*;

final class Carved extends Drawable {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path face=new Path(),arrow=new Path();
    private final LinearGradient normal=new LinearGradient(10,1,30,44,
        new int[]{0xfff7f2e8,0xffebe4d8,0xffe2d9ca,0xffc7bbac},new float[]{0,.39f,.78f,1},Shader.TileMode.CLAMP);
    private final String action;
    Carved(String name){
        action=name;p.setStrokeCap(Paint.Cap.ROUND);
        // A single bone escutcheon with a flat chisel cut and softened lower facets.
        face.moveTo(22,2);face.lineTo(36,8);face.quadTo(40,10,40,14);
        face.lineTo(40,30);face.lineTo(32,40);face.lineTo(12,40);face.lineTo(4,30);
        face.lineTo(4,14);face.quadTo(4,10,8,8);face.close();
        arrow.moveTo(22,31);arrow.lineTo(22,13);arrow.moveTo(13,22);arrow.lineTo(22,13);arrow.lineTo(31,22);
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
            if(on&&!held)p.setShader(normal);else p.setColor(on?0xffd5c9b9:0xffe7e3df);
            c.drawPath(face,p);p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.15f);
            p.setColor(on?0xffa69a89:0xffcac4bc);c.drawPath(face,p);
            p.setStrokeCap(Paint.Cap.SQUARE);p.setStrokeJoin(Paint.Join.MITER);p.setStrokeWidth(3.6f);
            boolean stop=action.equals("停止");
            if(stop)p.setStyle(Paint.Style.FILL);
            c.save();c.translate(0,1);p.setColor(0xb0fffaf1);
            if(stop)c.drawRect(15,15,29,29,p);else c.drawPath(arrow,p);c.restore();
            p.setColor(on?held?0xff67231a:0xff8c271b:0xffaca59c);
            if(stop)c.drawRect(15,15,29,29,p);else c.drawPath(arrow,p);
            if(on&&!held&&!stop){p.setStrokeWidth(2.2f);p.setColor(0xffb03622);c.translate(0,.4f);c.drawPath(arrow,p);}
        }
        if(focus){p.setStyle(Paint.Style.STROKE);p.setColor(FOCUS);p.setStrokeWidth(1.5f);c.drawRoundRect(-1,-1,45,45,11,11,p);}
        c.restore();
    }
    public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    public void setAlpha(int n){}
    public void setColorFilter(ColorFilter f){}
}
