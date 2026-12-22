package cn.h723.remote;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.MotionEvent;
import android.widget.LinearLayout;

/** Draw below the controls. Only a contact or its short fade requests frames. */
final class GlassScreen extends LinearLayout {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path ridge=new Path(),fold=new Path();
    private Shader sky,mist,veil,light;
    private float radius;
    private final Glow[] glows={new Glow(),new Glow()};

    GlassScreen(Context context){
        super(context);
        setWillNotDraw(false);
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        if(w<=0 || h<=0)return;
        sky=new LinearGradient(0,0,w,h,new int[]{0xff515c69,0xff222934,0xff383745,0xff525563},
                null,Shader.TileMode.CLAMP);
        mist=new RadialGradient(w*.17f,h*.07f,w*.48f,0x75899fae,0x00899fae,Shader.TileMode.CLAMP);
        veil=new LinearGradient(0,0,w*.08f,h*.85f,0xc6b6c6d6,0x00141e2b,Shader.TileMode.CLAMP);
        ridge.rewind();ridge.moveTo(0,.79f*h);
        ridge.cubicTo(.24f*w,1.06f*h,.57f*w,-.22f*h,w,.29f*h);
        ridge.lineTo(w,h);ridge.lineTo(0,h);ridge.close();
        fold.rewind();fold.moveTo(0,.44f*h);
        fold.cubicTo(.38f*w,-.05f*h,.74f*w,1.14f*h,w,.48f*h);
        fold.lineTo(w,h);fold.lineTo(0,h);fold.close();
        radius=Math.min(h*.53f,w*.26f);
        light=new RadialGradient(0,0,radius,new int[]{0x59f0f6ff,0x32d9eaff,0x00ccdeff},
                new float[]{0,.37f,1},Shader.TileMode.CLAMP);
    }
    @Override protected void onDraw(Canvas c){
        int w=getWidth(),h=getHeight();
        paint.setAlpha(255);
        paint.setShader(sky);c.drawRect(0,0,w,h,paint);
        paint.setShader(mist);c.drawRect(0,0,w,h,paint);
        paint.setShader(veil);paint.setAlpha(145);c.drawPath(ridge,paint);
        // A small refraction of the background ridge, never the controls.
        c.save();
        float shift=0;
        for(Glow glow:glows)shift+=(glow.y-h*.5f)*glow.amount*.08f;
        c.translate(0,shift);
        paint.setAlpha(95);c.drawPath(fold,paint);
        c.restore();
        paint.setShader(light);
        for(Glow glow:glows){
            if(glow.amount<=0)continue;
            c.save();
            c.translate(glow.x,glow.y);
            float scale=.7f+.3f*glow.amount;
            c.scale(scale,scale);
            paint.setAlpha(Math.round(255*glow.amount));
            c.drawCircle(0,0,radius,paint);
            c.restore();
        }
    }
    private final class Glow {
        int id=-1;
        float x,y,amount;
        final ValueAnimator fade=ValueAnimator.ofFloat(0,1);
        Glow(){
            fade.addUpdateListener(a->{amount=(Float)a.getAnimatedValue();invalidate();});
        }
        void to(float end){
            fade.cancel();
            fade.setFloatValues(amount,end);
            fade.setDuration(end==0?280:135);
            fade.start();
        }
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        boolean handled=super.dispatchTouchEvent(e);
        int a=e.getActionMasked(),index=e.getActionIndex();
        if(a==MotionEvent.ACTION_CANCEL || a==MotionEvent.ACTION_UP || !handled){
            for(Glow g:glows)if(g.id>=0){g.id=-1;g.to(0);}
        }else if(a==MotionEvent.ACTION_DOWN || a==MotionEvent.ACTION_POINTER_DOWN){
            for(Glow g:glows)if(g.id<0){
                g.id=e.getPointerId(index);g.x=e.getX(index);g.y=e.getY(index);g.to(1);break;
            }
        }else for(Glow g:glows)if(g.id>=0){
            int i=e.findPointerIndex(g.id);
            if(i<0 || (a==MotionEvent.ACTION_POINTER_UP && i==index)){
                g.id=-1;g.to(0);
            }else if(g.x!=e.getX(i) || g.y!=e.getY(i)){
                g.x=e.getX(i);g.y=e.getY(i);invalidate();
            }
        }
        return handled;
    }
    void clearLight(){
        for(Glow g:glows){g.fade.cancel();g.id=-1;g.amount=0;}
        invalidate();
    }
    @Override protected void onDetachedFromWindow(){clearLight();super.onDetachedFromWindow();}
}
