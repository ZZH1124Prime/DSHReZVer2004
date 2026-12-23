package io.github.dshrezver2004.phone;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.widget.*;
import android.content.Context;
import android.view.*;
import android.os.Build;
import android.view.inputmethod.EditorInfo;
import android.text.InputType;
import static io.github.dshrezver2004.phone.Palette.*;

/** Native static stone surfaces. Keyboard focus and touch down stay distinguishable. */
final class Stone {
    private static final int[] DOWN={android.R.attr.state_pressed};
    private static final int[] FOCUSED={android.R.attr.state_focused};
    private static final int[] DISABLED={-android.R.attr.state_enabled};
    private static final int[] DEFAULT={};
    private final float density;
    Stone(float density){this.density=density;}
    private int dp(float v){return Math.round(v*density);}
    private GradientDrawable slab(int radius,int edge,int weight,int... colors) {
        GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TL_BR,colors);
        d.setCornerRadius(dp(radius));
        d.setStroke(dp(weight),edge);
        return d;
    }
    private void regular(Button b){
        b.setStateListAnimator(null);b.setAllCaps(false);
        b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setMinWidth(0);b.setMinimumWidth(0);
        b.setCompoundDrawablesRelative(null,null,null,null);
        b.setCompoundDrawablePadding(0);
        b.setBackgroundTintList(null);
    }
    private boolean danger(Button b){return b.getText().toString().matches("断开|拒绝|移除.*|清除.*");}
    void carve(Button b,boolean primary) {
        regular(b);
        b.setPadding(dp(10),0,dp(10),0);
        b.setTypeface(android.graphics.Typeface.DEFAULT,primary?android.graphics.Typeface.BOLD:android.graphics.Typeface.NORMAL);
        b.setTextColor(new ColorStateList(new int[][]{DISABLED,FOCUSED,DOWN,DEFAULT},
            new int[]{DIM,FOCUS,RED,danger(b)?RED:INK}));
        // No plate under the label. Keyboard focus and tap feedback are transient.
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x258b301f),null,null));
    }
    void badge(Button b){documentAction(b,Relief.Shape.LINK);}
    void documentAction(Button b,Relief.Shape type){
        if(type==null)return;
        carve(b,true);b.setGravity(android.view.Gravity.CENTER);
        boolean pair=type==Relief.Shape.LINK;
        boolean save=type==Relief.Shape.SAVE;
        int side=pair?68:save?42:52;
        int inset=dp(pair?15:8);
        b.setPadding(inset,dp(5),inset,dp(5));b.setCompoundDrawablePadding(dp(save?4:6));
        int resource=pair?R.drawable.rez_pair:save?R.drawable.rez_save:type==Relief.Shape.EXPORT?R.drawable.rez_backup:R.drawable.rez_restore;
        Drawable glyph=b.getContext().getDrawable(resource).mutate();glyph.setBounds(0,0,dp(side),dp(side));
        b.setCompoundDrawablesRelative(null,glyph,null,null);
        b.setMinWidth(dp(60));b.setMinimumWidth(dp(60));
        b.setMinHeight(dp(side+36));b.setMinimumHeight(dp(side+36));
        b.setTextSize(save?14:15);b.setSingleLine(false);
        android.view.ViewGroup.LayoutParams params=b.getLayoutParams();
        if(params!=null){params.height=android.view.ViewGroup.LayoutParams.WRAP_CONTENT;b.setLayoutParams(params);}
    }
    void send(Button b) {
        b.setStateListAnimator(null);b.setMinWidth(dp(48));b.setMinimumWidth(dp(48));b.setPadding(0,0,0,0);
        b.setTextSize(0,0);symbol(b,"发送");
    }
    void symbol(Button b,String text){
        if(text.contentEquals(b.getContentDescription()==null?"":b.getContentDescription()))return;
        b.setContentDescription(text);b.setText("");
        if(text.equals("发送")||text.equals("停止")||text.equals("菜单")){
            b.setTextSize(0,0);b.setBackground(new Carved(text));
        }else{
            b.setTextSize(14);b.setText(text);carve(b,true);b.setPadding(dp(5),0,dp(5),0);
        }
    }
    Drawable field(){
        StateListDrawable bg=new StateListDrawable();
        bg.addState(FOCUSED,slab(13,FOCUS,2,STONE,PAPER,PAPER));
        bg.addState(DEFAULT,slab(13,SHADOW,1,CHALK,PAPER));
        return bg;
    }
    EditText secret(Context context,String hint){
        // Let Android handle selection and explicit paste. Password input type
        // retains the platform's restrictions on exporting hidden credentials.
        EditText field=new EditText(context);
        field.setSaveEnabled(false);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setSingleLine();
        field.setTransformationMethod(new android.text.method.PasswordTransformationMethod(){
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){/* Never expose the last character. */}
        });
        field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_ACTION_DONE);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if(Build.VERSION.SDK_INT>=30)field.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        field.setHint(hint);field.setTextColor(INK);field.setHintTextColor(DIM);field.setTextSize(14);
        field.setMinHeight(dp(48));field.setBackground(field());field.setPadding(dp(12),dp(10),dp(12),dp(10));
        return field;
    }
    FrameLayout connectionField(EditText field){
        final android.text.method.TransformationMethod hidden=field.getTransformationMethod();
        class Eye extends View {
            final android.graphics.Paint pen=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            final android.graphics.Path rim=new android.graphics.Path();
            Eye(){
                super(field.getContext());setFocusable(true);setSaveEnabled(false);
                setBackground(new RippleDrawable(ColorStateList.valueOf(0x258b301f),null,null));
                rim.moveTo(2,12);rim.cubicTo(7,3,17,3,22,12);rim.cubicTo(17,21,7,21,2,12);
                pen.setStrokeWidth(1.65f);pen.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                setOnClickListener(v->reveal(field.getTransformationMethod()!=null));reveal(false);
            }
            void reveal(boolean show){
                int a=field.getSelectionStart(),b=field.getSelectionEnd();
                field.setTransformationMethod(show?null:hidden);
                if(a>=0&&b>=0)field.setSelection(a,b);
                setContentDescription(show?"隐藏连接密码":"显示连接密码");invalidate();
            }
            @Override public void onWindowFocusChanged(boolean focused){
                super.onWindowFocusChanged(focused);
                if(!focused&&field.getTransformationMethod()==null)reveal(false);
            }
            @Override protected void onDraw(android.graphics.Canvas c){
                boolean visible=field.getTransformationMethod()==null;
                c.save();c.scale(getWidth()/48f,getHeight()/48f);c.translate(12,12);
                pen.setStyle(android.graphics.Paint.Style.STROKE);pen.setColor(hasFocus()?FOCUS:visible?MOSS:DIM);
                c.drawPath(rim,pen);c.drawCircle(12,12,3,pen);
                if(!visible)c.drawLine(4,4,20,20,pen);
                c.restore();
            }
        }
        Eye eye=new Eye();
        field.addTextChangedListener(new android.text.TextWatcher(){
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void afterTextChanged(android.text.Editable value){if(value.length()==0&&field.getTransformationMethod()==null)eye.reveal(false);}
        });
        FrameLayout frame=new FrameLayout(field.getContext());
        field.setPaddingRelative(dp(12),dp(10),dp(50),dp(10));
        frame.addView(field,new FrameLayout.LayoutParams(-1,-2));
        frame.addView(eye,new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.END|Gravity.CENTER_VERTICAL));
        return frame;
    }
    void row(TextView label,boolean secondary){
        label.setTextSize(secondary?12:15);label.setTextColor(secondary?DIM:INK);
        label.setSingleLine(true);label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
    }
    private void fit(View view){
        if(view instanceof TextView){
            TextView t=(TextView)view;
            if(t instanceof Button&&!(t instanceof CompoundButton))return;
            boolean title=view.getId()==android.R.id.title||t.getTextSize()>17*t.getResources().getDisplayMetrics().scaledDensity;
            t.setTextSize(title?15:14);t.setTextColor(INK);
            if(view instanceof CompoundButton||view instanceof EditText||view instanceof CheckedTextView)
                t.setMinHeight(dp(48));
        }else if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)fit(group.getChildAt(i));
        }
    }
    void dialog(AlertDialog dialog){dialog(dialog,null);}
    void dialog(AlertDialog dialog,Relief.Shape shape) {
        Window w=dialog.getWindow();
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        w.setBackgroundDrawable(slab(16,EDGE,1,CHALK,CHALK));
        dialog.setOnShowListener(ignored->{
            int width=w.getWindowManager().getDefaultDisplay().getWidth();
            w.setLayout(Math.min(dp(388),Math.max(dp(200),width-dp(32))),WindowManager.LayoutParams.WRAP_CONTENT);
            fit(w.getDecorView());
            ListView list=dialog.getListView();
            if(list!=null)list.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener(){
                public void onChildViewAdded(View parent,View child){
                    fit(child);child.setMinimumHeight(dp(48));
                    if(child instanceof TextView)row((TextView)child,false);
                }
                public void onChildViewRemoved(View parent,View child){}
            });
            Button ok=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            Button cancel=dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            Button later=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            for(Button b:new Button[]{later,ok,cancel})if(b!=null){
                carve(b,b==ok);b.setTextSize(14);b.setMinWidth(dp(52));
            }
            if(ok!=null)documentAction(ok,shape);
        });
    }
}
