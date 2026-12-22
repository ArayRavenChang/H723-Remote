package cn.h723.remote;

import java.util.Arrays;

public final class WireTest {
    private static void match(){
        for(int i=1;i<=4;i++)for(int zone=1;zone<=2;zone++)for(int angle=0;angle<360;angle++){
            MatchTrack t=new MatchTrack(i,zone,angle);
            int x=(i%2==0)?2850:150,y=i>2?150:2850;
            if(t.x!=x || t.y!=y || t.started())throw new AssertionError("Field origin");
            Wire.Fix fix=new Wire.Fix(-300,400,315,31,Wire.Fix.VALID);
            t.observe(fix);t.observe(fix);
            double bearing=Math.toDegrees(Math.atan2(t.x-x,t.y-y));
            if(t.heading!=(angle+315)%360 || Math.abs(t.offset()-500)>1e-5 ||
               Math.abs(Math.IEEEremainder(bearing-angle+36.869897646,360))>1e-5 ||
               t.count!=2)throw new AssertionError("Yaw applied twice or sample duplicated");
            t.observe(new Wire.Fix(0,0,0,31,Wire.Fix.ENCODER));
            if(Math.abs(t.offset()-500)>1e-5 || t.warning().isEmpty())throw new AssertionError("Encoder gap");
            t.observe(null);
            if(t.live || t.count!=2)throw new AssertionError("Lost stopped trace");
            t.observe(new Wire.Fix(0,0,0,31,Wire.Fix.VALID));
            if(t.count!=1 || t.offset()!=0)throw new AssertionError("Reconnect");
            t.observe(new Wire.Fix(5000,0,0,31,Wire.Fix.VALID));
            if(!t.outside() || t.warning().isEmpty())throw new AssertionError("Field exit");
            t.observe(new Wire.Fix(0,0,0,0,Wire.Fix.VALID));
            if(t.count!=1 || t.outside())throw new AssertionError("Session rollover");
        }
        MatchTrack longRun=new MatchTrack(3,2,90);
        for(int i=0;i<=15000;i++)longRun.observe(new Wire.Fix(0,i%2*1000,0,1,1));
        if(longRun.trail[0]!=150 || longRun.trail[1]!=150 || longRun.count>2048)
            throw new AssertionError("Trace memory");
        System.out.println("PASS 2880 field placements, signed distance, sample loss, frozen trace and rearm");
    }
    private static void console(){
        int count=0;
        for(float d:new float[]{1f,1.5f,2f,2.625f,3f,3.5f,4f}){
            for(int dp=180;dp<=600;dp++){
                int height=Math.round(dp*d);
                for(boolean race:new boolean[]{false,true}){
                    ConsoleLayout c=new ConsoleLayout(height,d,race);
                    int total=c.legend+c.feedback+2*c.gap+c.row+c.keys+c.spare;
                    if(total!=height || c.spare<0 || c.keys<Math.round(48*d) || c.row<Math.round(36*d))
                        throw new AssertionError("Clipped controls at "+dp+"dp, race="+race);
                    if(race && dp>=220 && c.spare<Math.round(57*d))
                        throw new AssertionError("No room for map");
                    if(height-c.keys-c.gap-Math.round(30*d)<Math.round(96*d))
                        throw new AssertionError("No room for sticks");
                    count++;
                }
            }
        }
        System.out.println("PASS "+count+" console height, density and race mode combinations");
    }
    private static void checkTurns(){
        TurnKeys keys=new TurnKeys();
        Sticks sticks=new Sticks();
        sticks.begin(false);
        sticks.move(false,0,78);
        for(int side:new int[]{TurnKeys.LEFT,TurnKeys.RIGHT}){
            for(boolean race:new boolean[]{false,true}){
                if(!keys.down(7,side) || keys.down(8,-side) || keys.ends(7,true,false))
                    throw new AssertionError("Turn ownership");
                sticks.begin(true);
                sticks.move(true,keys.value(),0);
                byte[] frame=Wire.command(0,Wire.RATE,sticks.x,sticks.y,60,sticks.aimX,sticks.aimY,
                                          0,0,0,race);
                if(frame[9]!=side*100 || frame[10]!=0 || frame[6]!=78)
                    throw new AssertionError("Wrong full-lock turn");
                if(!keys.ends(7,false,false) || !keys.ends(7,true,true) || !keys.ends(-1,true,false))
                    throw new AssertionError("Slide, lift, cancel or missing owner");
                keys.reset();sticks.release(true);
                if(keys.held() || keys.value()!=0 || sticks.y!=78 || sticks.aimX!=0)
                    throw new AssertionError("Forward interrupted");
            }
        }
        System.out.println("PASS v6/v7 turn buttons +/-100, ownership, release and forward continuity");
    }
    private static void checkOctants(){
        Sticks s=new Sticks();
        for(int degrees=0;degrees<360;degrees++)for(int power=0;power<=100;power++){
            s.begin(false);
            double a=Math.toRadians(degrees);
            s.move(false,(float)(power*Math.sin(a)),(float)(power*Math.cos(a)));
            if(power<=8 && (s.x!=0 || s.y!=0))throw new AssertionError("Center");
            if(power>8){
                double expected=Math.round(degrees/45.0)*45;
                double actual=Math.toDegrees(Math.atan2(s.x,s.y));
                if(Math.abs(Math.IEEEremainder(actual-expected,360))>.001 ||
                   Math.abs(Math.hypot(s.x,s.y)-power)>.71)throw new AssertionError("Direction or power");
            }
            s.release(false);
        }
        s.begin(false);
        s.move(false,0,100);s.move(false,43,95);
        if(s.x!=0)throw new AssertionError("Jitter");
        s.move(false,50,90);
        if(s.x!=71 || s.y!=71)throw new AssertionError("Diagonal");
        s.move(false,0,0);s.move(false,-50,87);
        if(s.x!=-71 || s.y!=71)throw new AssertionError("Reacquire");
        System.out.println("PASS 36360 stick angles/powers, overlap, release and diagonal normalization");
    }
    public static void main(String[] args){
        checkOctants();
        checkTurns();
        console();
        match();
        Sticks.Pad left=new Sticks.Pad(),right=new Sticks.Pad();
        if(!left.capture(30) || !right.capture(7) || left.capture(1))throw new AssertionError("Pointer ownership");
        for(int i=1;i<=2000;i++){
            if(!left.sample(30,3*i,-4*i,5,false) || !right.sample(7,-120,10*i,90,true) ||
               left.sample(7,10,20,5,false) || Math.abs(left.x-.6f)>.0001f || Math.abs(left.y+.8f)>.0001f ||
               right.x!=-1 || right.y!=0)throw new AssertionError("Outside pad or vertical yaw leakage");
        }
        right.reset();
        if(right.sample(7,100,100,60,false) || !left.sample(30,2,0,5,false) || left.x!=.4f ||
           !right.capture(23) || !right.sample(23,0,130,50,true) || right.x!=0 || right.y!=0)
            throw new AssertionError("Return, cancel and new finger");
        Sticks sticks=new Sticks();
        sticks.begin(false);
        sticks.move(false,4,100);
        if(sticks.x!=0 || sticks.y!=100)throw new AssertionError("Forward trim");
        sticks.move(false,-100,-3);
        if(sticks.x!=-100 || sticks.y!=0)throw new AssertionError("Strafe trim");
        sticks.move(false,-50,87);
        if(sticks.x!=-71 || sticks.y!=71)throw new AssertionError("Snap left forward");
        sticks.begin(true);
        sticks.move(true,71,-71);
        byte[] cmd={(byte)0xa5,0x5a,6,(byte)255,1,-50,87,44,1,71,-71,1,(byte)155,2,(byte)128,14,103};
        if(!Arrays.equals(Wire.command(255,Wire.DRIVE,-50,87,300,sticks.aimX,sticks.aimY,Wire.DOWN,Wire.DEFAULT_DOWN,Wire.DEFAULT_UP),cmd))
            throw new AssertionError("Mixed setpoint");
        byte[] rate={(byte)0xa5,0x5a,6,(byte)255,5,-50,87,44,1,71,0,1,(byte)155,2,(byte)128,14,59};
        if(!Arrays.equals(Wire.command(255,Wire.RATE,-50,87,300,71,0,Wire.DOWN,667,3712),rate))
            throw new AssertionError("Travel, turn rate and lift");
        sticks.release(false);
        if(!sticks.active() || sticks.x!=0 || sticks.y!=0 || sticks.aimX!=71 || sticks.aimY!=-71)
            throw new AssertionError("Left released first");
        sticks.begin(false);
        sticks.move(false,87,-50);
        sticks.release(true);
        if(!sticks.active() || sticks.x!=71 || sticks.y!=-71 || sticks.aimX!=0 || sticks.aimY!=0)
            throw new AssertionError("Right released first");
        sticks.clear();
        sticks.move(false,10,70);
        if(sticks.active() || sticks.x!=0 || sticks.y!=0)throw new AssertionError("Stale gesture");
        if(!Wire.validLift(1536,2560) || !Wire.validLift(2560,1536) || Wire.validLift(-1,500)
                || !Wire.validLift(667,3712) || Wire.validLift(500,510) || Wire.validLift(4090,5)
                || Wire.liftTravel(3712,667)!=1051 || Wire.liftTravel(667,3712)!=-1051
                || Wire.liftTravel(4095,0)!=1)throw new AssertionError("Lift limits");
        byte[] edge=Wire.command(17,Wire.DRIVE,12,-91,1626,20,1,Wire.UP,667,3712);
        if(edge[6]!=-90 || edge[7]!=90 || edge[8]!=6 || edge[11]!=Wire.UP ||
           (edge[16]&255)!=Wire.crc(edge))throw new AssertionError("Embedded sync");
        if(Wire.command(17,Wire.DRIVE,12,-91,1626,20,1,0,0,0)[6]!=-91)
            throw new AssertionError("Unexpected rounding without lift");
        byte[] stop=Wire.command(3,Wire.STOP,0,0,60,0,0,Wire.UP,2560,1536);
        if(stop[11]!=0 || stop[13]!=0 || stop[15]!=0)throw new AssertionError("Lift on stop");
        byte[] status={0x5a,(byte)0xa5,6,(byte)255,4,44,1,(byte)164,6,59,1,4,(byte)155,2,21};
        Wire.StatusReader reader=new Wire.StatusReader();
        byte[] legacy={0x5a,(byte)0xa5,1,(byte)255,4,60,0,29};
        for(int i=0;i<legacy.length;i++){
            if(reader.feed(legacy[i])!=(i==7))throw new AssertionError("Old status");
        }
        if(!reader.legacy())throw new AssertionError("Old firmware not detected");
        byte[] v2={0x5a,(byte)0xa5,2,(byte)255,4,44,1,(byte)164,6,(byte)138};
        for(int i=0;i<v2.length;i++){
            if(reader.feed(v2[i])!=(i==9))throw new AssertionError("V2 status");
        }
        if(!reader.legacy())throw new AssertionError("V2 firmware not detected");
        byte[] v3={0x5a,(byte)0xa5,3,(byte)255,4,44,1,(byte)164,6,59,1,36};
        for(int i=0;i<v3.length;i++){
            if(reader.feed(v3[i])!=(i==11))throw new AssertionError("V3 status");
        }
        if(!reader.legacy())throw new AssertionError("V3 firmware not detected");
        byte[] v4={0x5a,(byte)0xa5,4,(byte)255,4,44,1,(byte)164,6,59,1,5,0,6,(byte)174};
        for(int i=0;i<v4.length;i++){
            if(reader.feed(v4[i])!=(i==14))throw new AssertionError("V4 status");
        }
        if(!reader.legacy())throw new AssertionError("V4 firmware not detected");
        byte[] v5={0x5a,(byte)0xa5,5,(byte)255,4,44,1,(byte)164,6,59,1,4,(byte)155,2,(byte)242};
        for(int i=0;i<v5.length;i++){
            if(reader.feed(v5[i])!=(i==14))throw new AssertionError("V5 status");
        }
        if(!reader.legacy())throw new AssertionError("V5 firmware not detected");
        Wire.Acks timing=new Wire.Acks();
        for(int i=1;i<=6;++i)timing.next(35*i);
        if(!timing.accept(1,212) || !timing.fresh(220) || !timing.accept(1,247) ||
           timing.fresh(285) || timing.accept(1,285))throw new AssertionError("Echo age");
        for(int i=7;i<520;++i){
            long seq=timing.next(i*40+20);
            if(!timing.accept((int)seq&255,i*40+70) || timing.accept((int)(seq-1)&255,i*40+75)
                || !timing.after(seq-1) || timing.after(seq))throw new AssertionError("ACK wrap");
        }
        reader.feed(0x5a);reader.feed(0xa5);
        for(int i=0;i<status.length;i++){
            if(reader.feed(status[i]^(i==8?1:0)))throw new AssertionError("Bad CRC accepted");
        }
        for(int i=0;i<status.length;i++){
            if(reader.feed(status[i])!=(i==14))throw new AssertionError("Fragmented ACK");
        }
        if(reader.legacy() || reader.seq()!=255 || reader.rpm()!=300 ||
           reader.position()!=667 || reader.liftStatus()!=Wire.AT_DOWN || reader.heading()!=315 || reader.ceiling()!=1700 || reader.state()!=Wire.ARMED)throw new AssertionError();
        byte[] overlap=status.clone();
        for(int i=0;i<256;i++){
            overlap[3]=(byte)i;
            if(Wire.crc(overlap)==0x5a)break;
        }
        if(Wire.crc(overlap)!=0x5a)throw new AssertionError("Checksum fixture");
        for(int i=0;i<14;i++)reader.feed(overlap[i]);
        for(byte b:status)reader.feed(b);
        if(reader.seq()!=255 || reader.rpm()!=300)throw new AssertionError("Overlapping header");
        System.out.println("Android command and fragmented board reply match firmware wire vectors");
    }
}
