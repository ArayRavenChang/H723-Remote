package cn.h723.remote;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Translucent plates with opposing highlights on the two bevels. */
final class Glass extends Drawable {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density,radius;
    private final int tint;
    private Shader sheen,edge;
    private int opacity=255;
    Glass(float d,float radiusDp,int tint){
        density=d;radius=d*radiusDp;this.tint=tint;
    }
    @Override protected void onBoundsChange(Rect r){
        if(r.isEmpty())return;
        sheen=new LinearGradient(0,r.top,0,r.bottom,
                new int[]{0x2bffffff,0x08ffffff,0x080d101a,0x17e0efff},
                new float[]{0,.26f,.78f,1},Shader.TileMode.CLAMP);
        edge=new LinearGradient(r.left,r.top,r.right,r.bottom,
                new int[]{0xcaffffff,0x33ffffff,0x0fffffff,0x82f3f7ff},
                new float[]{0,.32f,.62f,1},Shader.TileMode.CLAMP);
    }
    @Override public void draw(Canvas c){
        Rect b=getBounds();
        if(b.isEmpty())return;
        float half=Math.max(.5f,.45f*density);
        float r=Math.min(radius,b.height()*.49f);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(tint);
        paint.setAlpha(Color.alpha(tint)*opacity/255);
        c.drawRoundRect(b.left,b.top,b.right,b.bottom,r,r,paint);
        paint.setAlpha(opacity);
        paint.setShader(sheen);
        c.drawRoundRect(b.left,b.top,b.right,b.bottom,r,r,paint);
        paint.setShader(edge);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(half*2);
        c.drawRoundRect(b.left+half,b.top+half,b.right-half,b.bottom-half,r,r,paint);
    }
    @Override public void setAlpha(int value){opacity=value;invalidateSelf();}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
