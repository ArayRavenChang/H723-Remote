package cn.h723.remote;

/** One touch owner per pad. Releasing one pad leaves the other live. */
final class Sticks {
    // A finger stays with its original pad even when crossing the other one.
    static final class Pad {
        int id=-1;
        float x,y;
        boolean capture(int pointer){
            if(id!=-1)return false;
            id=pointer;
            return true;
        }
        boolean sample(int pointer,float dx,float dy,float radius,boolean horizontalOnly){
            if(id<0 || id!=pointer || radius<=0)return false;
            if(horizontalOnly)dy=0;
            float scale=Math.max(radius,(float)Math.hypot(dx,dy));
            x=dx/scale;
            y=dy/scale;
            return true;
        }
        void reset(){id=-1;x=y=0;}
    }

    int x,y,aimX,aimY;
    private boolean moving,aiming;

    boolean active(){return moving || aiming;}
    void begin(boolean aim){
        if(aim)aiming=true;
        else moving=true;
    }
    private static final int[] DX={0,1,1,1,0,-1,-1,-1}, DY={1,1,0,-1,-1,-1,0,1};
    private static final String[] LABELS={"↑ 前进","↗ 右前","→ 右移","↘ 右后","↓ 后退","↙ 左后","← 左移","↖ 左前"};
    private int sector=-1;
    String direction(){return sector<0?"摇杆回中":LABELS[sector];}

    void move(boolean aim,float horizontal,float vertical){
        if(aim && aiming){
            aimX=Math.round(horizontal);
            aimY=Math.round(vertical);
        }else if(!aim && moving){
            double length=Math.min(100,Math.hypot(horizontal,vertical));
            if(length<=8.00001){sector=-1;x=y=0;return;}
            // Clockwise from forward. A 3 degree overlap stops boundary chatter.
            double angle=Math.toDegrees(Math.atan2(horizontal,vertical));
            if(sector<0 || Math.abs(Math.IEEEremainder(angle-45*sector,360))>25.5)
                sector=(int)Math.round(angle/45)&7;
            int magnitude=(int)Math.round((sector&1)==0?length:length/Math.sqrt(2));
            x=DX[sector]*magnitude;
            y=DY[sector]*magnitude;
        }
    }
    void release(boolean aim){
        move(aim,0,0);
        if(aim)aiming=false;
        else moving=false;
    }
    void clear(){
        release(false);
        release(true);
    }
}
