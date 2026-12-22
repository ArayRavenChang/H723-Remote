package cn.h723.remote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** One captured finger owns the stick until release, even outside the circle. */
final class StickView extends View {
    interface Input {
        boolean beginStick(boolean aim);
        void moveStick(boolean aim,float x,float y);
        void releaseStick(boolean aim);
    }
    private static final String[] PERCENT=new String[101];
    static {for(int i=0;i<=100;i++)PERCENT[i]=i+"%";}
    private final Input input;
    private final boolean aim;
    private int heading=-1;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private Shader lens,bowl;
    private float lensSize;
    private void optics(float r){
        lensSize=Math.min(r*.25f,24*density);
        bowl=new RadialGradient(0,0,r,new int[]{0x08344054,0x26151e2d,0x52101b28,0x16162234},
                new float[]{0,.72f,.96f,1},Shader.TileMode.CLAMP);
        lens=new RadialGradient(-.28f*lensSize,-.42f*lensSize,1.53f*lensSize,
                new int[]{0xfaffffff,0xbfe8f1f9,0x76889ab3,0xccf0f5ff},
                new float[]{0,.27f,.68f,1},Shader.TileMode.CLAMP);
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        if(radius()>0)optics(radius());
    }
    private final Sticks.Pad touch=new Sticks.Pad();
    private boolean armed;
    StickView(Context context,Input input,boolean aim){
        super(context);
        this.input=input;
        this.aim=aim;
        density=getResources().getDisplayMetrics().density;
        setContentDescription(aim?"车头朝向，向上为启用时的正前方，向右为九十度。":
                                  "八向移动，推得越远速度越快。");
        setFocusable(true);
    }
    void available(boolean value){if(armed!=value){armed=value;invalidate();}}
    void heading(int degrees){
        if(heading!=degrees){heading=degrees;invalidate();}
    }
    void snapped(int x,int y){
        touch.x=x*.01f;touch.y=y*.01f;
    }
    void release(){
        touch.reset();
        invalidate();
    }
    private float radius(){
        float half=Math.min(getWidth(),getHeight())*0.5f;
        return Math.max(0,Math.min(half-27*density,half*0.78f));
    }
    private void circle(Canvas c,float x,float y,float r,int color,boolean fill,float stroke){
        paint.setStyle(fill?Paint.Style.FILL:Paint.Style.STROKE);
        paint.setStrokeWidth(stroke*density);paint.setColor(color);c.drawCircle(x,y,r,paint);
        paint.setStyle(Paint.Style.FILL);
    }
    private void label(Canvas c,String text,float x,float y){
        paint.setTypeface(Typeface.DEFAULT_BOLD);paint.setTextSize(13*density);
        paint.setTextAlign(Paint.Align.CENTER);paint.setColor(armed?ConsoleStyle.INK:ConsoleStyle.MUTED);
        c.drawText(text,x,y-(paint.ascent()+paint.descent())/2,paint);
    }
    @Override public void onDraw(Canvas c){
        float x=getWidth()/2f,y=getHeight()/2f,r=radius(),d=density;
        if(r<=0)return;
        int accent=aim?ConsoleStyle.SKY:ConsoleStyle.ACCENT;
        boolean active=touch.id>=0;
        float force=Math.min(1f,(float)Math.hypot(touch.x,touch.y));
        float tx=x+touch.x*r,ty=y-touch.y*r;
        c.save();
        c.translate(x,y);
        paint.setShader(bowl);
        circle(c,0,0,r,0xffffffff,true,0);
        paint.setShader(null);c.restore();
        circle(c,x,y,r,active?0xddeff6ff:armed?0x80eff6ff:ConsoleStyle.LINE,false,1);
        circle(c,x,y,r*.66f,0x22ffffff,false,1);
        paint.setStrokeCap(Paint.Cap.ROUND);
        // Each tick reads the current finger, independent of radio latency.
        c.save();
        int ticks=aim?60:64;
        for(int i=0;i<ticks;i++){
            boolean major=i%(aim?5:8)==0;
            paint.setColor(active && i<force*ticks?accent:major?0x8feef5ff:0x36e5efff);
            paint.setStrokeWidth((major?2:1)*d);
            c.drawLine(x,y-r*.92f,x,y-r*(major?.82f:.88f),paint);
            c.rotate(360f/ticks,x,y);
        }
        c.restore();
        paint.setColor(0x38e5efff);paint.setStrokeWidth(d);
        c.drawLine(x-r*.76f,y,x+r*.76f,y,paint);
        c.drawLine(x,y-r*.76f,x,y+r*.76f,paint);
        if(!aim){
            float a=r*.54f;
            c.drawLine(x-a,y-a,x+a,y+a,paint);
            c.drawLine(x-a,y+a,x+a,y-a,paint);
        }
        label(c,aim?"0°":"前",x,y-r-14*d);
        label(c,aim?"180°":"后",x,y+r+14*d);
        label(c,aim?"270°":"左",x-r-13*d,y);
        label(c,aim?"90°":"右",x+r+13*d,y);
        if(active){
            paint.setStrokeWidth(3*d);paint.setColor(0xccebf4ff);
            c.drawLine(x,y,tx,ty,paint);
            circle(c,x,y,3*d,accent,true,0);
            paint.setTextAlign(aim?Paint.Align.RIGHT:Paint.Align.LEFT);
            paint.setColor(accent);paint.setTextSize(13*d);
            c.drawText(PERCENT[Math.round(force*100)],aim?2*x-10*d:10*d,16*d,paint);
        }
        if(aim && heading>=0){
            c.save();
            c.rotate(heading,x,y);
            paint.setColor(ConsoleStyle.GOLD);
            paint.setStrokeWidth(3*d);
            c.drawLine(x,y,x,y-r*.91f,paint);
            c.drawLine(x,y-r*.94f,x-r*.09f,y-r*.80f,paint);
            c.drawLine(x,y-r*.94f,x+r*.09f,y-r*.80f,paint);
            c.restore();
        }
        // Only the lens flexes. Its center always follows the input immediately.
        c.save();c.translate(tx,ty);
        circle(c,0,2*d,lensSize*1.04f,0x35111925,true,0);
        if(active)c.rotate((float)Math.toDegrees(Math.atan2(-touch.y,touch.x)),0,0);
        c.scale(1+.11f*force,1-.055f*force);
        paint.setShader(lens);
        circle(c,0,0,lensSize,armed?0xffffffff:0x90ffffff,true,0);
        paint.setShader(null);
        circle(c,0,0,lensSize,armed?0xeaffffff:0x75ffffff,false,1);
        c.restore();
    }
    private void sample(MotionEvent e,int index){
        float dx=e.getX(index)-getLeft()-getWidth()/2f;
        float dy=getTop()+getHeight()/2f-e.getY(index);
        if(!touch.sample(e.getPointerId(index),dx,dy,radius(),false))return;
        input.moveStick(aim,touch.x*100,touch.y*100);
        invalidate();
    }

    // Events are split by Android between the two full panels, including
    // their margins around the circle. Movement needs no further hit test.
    boolean onPadTouch(MotionEvent e){
        int action=e.getActionMasked();
        if(touch.id<0){
            if(action!=MotionEvent.ACTION_DOWN && action!=MotionEvent.ACTION_POINTER_DOWN)return false;
            if(!armed || radius()<=0 || !input.beginStick(aim))return false;
            int index=e.getActionIndex();
            touch.capture(e.getPointerId(index));
            sample(e,index);
            return true;
        }
        int i=e.findPointerIndex(touch.id);
        if(action==MotionEvent.ACTION_CANCEL || i<0 || action==MotionEvent.ACTION_UP ||
           (action==MotionEvent.ACTION_POINTER_UP && i==e.getActionIndex())){
            release();
            input.releaseStick(aim);
        }else if(action==MotionEvent.ACTION_MOVE)sample(e,i);
        return true;
    }
}
