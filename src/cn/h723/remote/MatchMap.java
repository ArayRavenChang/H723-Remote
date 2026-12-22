package cn.h723.remote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.View;
import java.util.Locale;

/** Fixed orientation. All geometry is drawn in the 3000 mm field coordinate system. */
final class MatchMap extends View {
    private static final int PAPER=0xff262c36, LINE=ConsoleStyle.LINE, LIGHT=ConsoleStyle.INK,
            MINT=ConsoleStyle.ACCENT, GOLD=ConsoleStyle.GOLD, DIM=ConsoleStyle.MUTED, PINK=0xffcbc4d6;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final float dp;
    private final boolean readout;
    private MatchTrack track;
    private int spawn,zone,initial=-1;

    MatchMap(Context context,boolean readout){
        super(context);
        dp=getResources().getDisplayMetrics().density;
        this.readout=readout;
        pen.setTextAlign(Paint.Align.CENTER);
        pen.setTypeface(Typeface.DEFAULT_BOLD);
        pen.setStrokeJoin(Paint.Join.ROUND);
        setContentDescription("赛场地图，左下为原点，向右为 X，向上为 Y");
    }
    void show(MatchTrack value){
        track=value;
        if(value!=null)preview(value.spawn,value.zone,value.initial);
    }
    void preview(int n,int safe,int angle){
        spawn=n;zone=safe;initial=angle;
        invalidate();
    }
    private void fill(int color){pen.setStyle(Paint.Style.FILL);pen.setColor(color);}
    private void line(int color,float width){
        pen.setStyle(Paint.Style.STROKE);pen.setColor(color);pen.setStrokeWidth(width);
    }
    private void text(Canvas c,String s,float x,float y,float height,int color){
        fill(color);pen.setTextSize(height);
        c.drawText(s,x,y-(pen.ascent()+pen.descent())*.5f,pen);
    }
    private void safe(Canvas c,int id,float top,int color,float px){
        float bottom=top+360;
        fill(color);
        c.drawRect(1170,top,1830,bottom,pen);
        line(PAPER,Math.max(20,px));
        c.drawLine(1500,top,1500,bottom,pen);
        line(zone==id?GOLD:LINE,zone==id?2*px:px);
        c.drawRect(1170,top,1830,bottom,pen);
        if(zone==id){
            float y=top==0?bottom+100:top-100;
            line(GOLD,2*px);
            c.drawLine(1370,y,1630,y,pen);
        }
    }
    private void arrow(Canvas c,float x,float y,int heading,int color,float px){
        c.save();
        c.translate(x,y);c.rotate(heading);
        float r=Math.max(115,6*px);
        path.rewind();path.moveTo(0,-r*1.26f);path.lineTo(.83f*r,r);
        path.lineTo(0,.6f*r);path.lineTo(-.83f*r,r);path.close();
        line(0xff222732,3.5f*px);c.drawPath(path,pen);
        fill(color);c.drawPath(path,pen);
        c.restore();
    }
    private void axis(Canvas c,String label,double mm,float left,float mid,float width){
        float size=Math.min(dp*12,width*.30f);
        text(c,label+" / cm",left,mid-size*.82f,size*.84f,DIM);
        String value=String.format(Locale.ROOT,"%.1f",mm/10);
        pen.setTextSize(size);
        text(c,value,left,mid+size*.7f,Math.min(size,size*(width-2*dp)/pen.measureText(value)),LIGHT);
    }
    @Override protected void onDraw(Canvas c){
        float w=getWidth(),h=getHeight(),mid=h*.5f;
        float rail=readout?Math.min(42*dp,w*.19f):0;
        float side=Math.min(w-rail*2,h)-6*dp;
        if(side<=0)return;
        if(readout && track!=null){
            float margin=(w-side)*.5f;
            axis(c,"X",track.x,margin*.5f,mid,margin);
            axis(c,"Y",track.y,w-margin*.5f,mid,margin);
        }
        c.save();
        c.translate((w-side)*.5f,(h-side)*.5f);
        float scale=side/MatchTrack.SIZE,px=dp/scale;
        c.scale(scale,scale);
        fill(PAPER);c.drawRect(0,0,3000,3000,pen);
        for(int i=500;i<3000;i+=500){
            line(i==1500?0xff5e6977:LINE,.7f*px);
            c.drawLine(i,0,i,3000,pen);c.drawLine(0,i,3000,i,pen);
        }
        line(0xff919ba8,px);c.drawRect(0,0,3000,3000,pen);
        safe(c,MatchTrack.RED,0,0xffd38c8b,px);
        safe(c,MatchTrack.BLUE,2640,0xff88accf,px);
        fill(0xffb9b19d);c.drawRect(1380,1420,1620,1580,pen);
        for(int i=1;i<=4;i++){
            float x=MatchTrack.startX(i),y=3000-MatchTrack.startY(i);
            fill(i==spawn?0xff83788c:0xff4c4755);
            c.drawRect(x-150,y-150,x+150,y+150,pen);
            line(i==spawn?GOLD:PINK,px);
            c.drawRect(x-150,y-150,x+150,y+150,pen);
            text(c,String.valueOf(i),x,y,Math.max(223,8*px),LIGHT);
            line(0xff768290,Math.max(32,px*.75f));
            for(int k=230;k<=450;k+=110){
                float a=x+(x<1500?k:-k),b=y+(y<1500?k:-k);
                c.drawLine(a,y-146,a,y+146,pen);c.drawLine(x-146,b,x+146,b,pen);
            }
        }
        if(track!=null){
            c.save();
            c.clipRect(0,0,3000,3000);
            path.rewind();path.moveTo(track.trail[0],3000-track.trail[1]);
            for(int i=1;i<track.count;i++)path.lineTo(track.trail[2*i],3000-track.trail[2*i+1]);
            path.lineTo((float)track.x,3000-(float)track.y);
            line(MINT,1.6f*px);c.drawPath(path,pen);
            c.restore();
            // Only the on-screen arrow is clipped. The coordinate readouts stay unbounded.
            float x=(float)Math.max(0,Math.min(3000,track.x)),y=(float)Math.max(0,Math.min(3000,track.y));
            arrow(c,x,3000-y,track.heading,track.warning().isEmpty()?MINT:GOLD,px);
        }else if(spawn>0 && initial>=0){
            arrow(c,MatchTrack.startX(spawn),3000-MatchTrack.startY(spawn),initial,MINT,px);
        }
        c.restore();
    }
}
