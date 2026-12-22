package cn.h723.remote;

/** Fig. 6 of the rescue course. Millimetres from the lower left, clockwise from map up. */
final class MatchTrack {
    static final int SIZE=3000, RED=1, BLUE=2;
    final int spawn,zone,initial;
    private final double cos,sin;
    // One point per 20 mm initially. Decimate old samples in place on long runs.
    final float[] trail=new float[4096];
    int count,heading,status;
    double x,y;
    private int session=-1;
    boolean live;

    MatchTrack(int start,int safe,int angle){
        if(start<1 || start>4 || safe<RED || safe>BLUE || angle<0 || angle>=360)
            throw new IllegalArgumentException("Choose a start, safe zone and heading");
        spawn=start;zone=safe;initial=angle;
        cos=Math.cos(Math.toRadians(angle));
        sin=Math.sin(Math.toRadians(angle));
        reset();
    }
    static int startX(int n){return n==1 || n==3?150:2850;}
    static int startY(int n){return n<=2?2850:150;}
    private void reset(){
        x=startX(spawn);y=startY(spawn);heading=initial;
        count=0;
        append();
    }
    private void append(){
        if(count*2==trail.length){
            count/=2;
            for(int i=1;i<count;i++){
                trail[i*2]=trail[i*4];
                trail[i*2+1]=trail[i*4+1];
            }
        }
        trail[count*2]=(float)x;trail[count*2+1]=(float)y;
        count++;
    }
    boolean started(){return session>=0;}
    boolean outside(){return x<-.5 || x>SIZE+.5 || y<-.5 || y>SIZE+.5;}
    double offset(){return Math.hypot(x-startX(spawn),y-startY(spawn));}
    void observe(Wire.Fix fix){
        if(fix==null){live=false;return;}
        if(!live || session!=fix.session)reset();
        session=fix.session;
        live=true;
        status=fix.status;
        if(status!=Wire.Fix.VALID)return;
        // The board sends absolute displacements in the axes at arming.
        // The instantaneous yaw is already integrated into these vectors.
        x=startX(spawn)+fix.right*cos+fix.forward*sin;
        y=startY(spawn)+fix.forward*cos-fix.right*sin;
        heading=(initial+fix.heading)%360;
        if(Math.hypot(x-trail[count*2-2],y-trail[count*2-1])>=20)append();
    }
    String warning(){
        if(!live)return started()?"定位暂停":"";
        switch(status){
            case Wire.Fix.WAIT:return "等待定位";
            case Wire.Fix.ENCODER:return "编码器中断";
            case Wire.Fix.STEERING:return "舵角中断";
            case Wire.Fix.RANGE:return "坐标超量程";
            default:return outside()?"估计已出界":"";
        }
    }
}
