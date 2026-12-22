package cn.h723.remote;

/** Binary wire format shared with App/remote_control.c. */
final class Wire {
    static final int IDLE=0, DRIVE=1, CW=2, CCW=3, STOP=4, RATE=5;
    static final int WAIT=0, DETECTING=1, READY=2, ALIGNING=3, ARMED=4, FAULT=5;
    static final int ACK_TIMEOUT_MS=250;
    static final int MATCH=7, REPORT_SIZE=20, MAX_RPM=1700, DEFAULT_RPM=60;

    static final int DOWN=1, UP=2, FREE=1, MOVING=3, AT_DOWN=4, AT_UP=5;
    static final int DEFAULT_UP=3712, DEFAULT_DOWN=667;
    static int liftTravel(int from,int to){
        int delta=to-from;
        if(delta>2048)delta-=4096;
        if(delta< -2048)delta+=4096;
        return delta;
    }
    static boolean validLift(int down,int up){
        return down>=0 && down<4096 && up>=0 && up<4096 && Math.abs(liftTravel(up,down))>=32;
    }

    static int crc(byte[] b){return crc(b,b.length);}
    private static int crc(byte[] b,int size) {
        int v=0;
        for(int i=2;i<size-1;i++){
            v^=b[i]&255;
            for(int j=0;j<8;j++)v=((v<<1)^((v&128)!=0?7:0))&255;
        }
        return v;
    }
    static byte[] command(int seq,int mode,int x,int y,int rpm,int aimX,int aimY,
                          int action,int down,int up){
        return command(seq,mode,x,y,rpm,aimX,aimY,action,down,up,false);
    }
    static byte[] command(int seq,int mode,int x,int y,int rpm,int aimX,int aimY,
                          int action,int down,int up,boolean match){
        if(rpm<1 || rpm>MAX_RPM)throw new IllegalArgumentException("RPM out of range");
        if(mode==RATE && aimY!=0)throw new IllegalArgumentException("Yaw uses horizontal axis only");
        if(action==0 || mode==STOP){
            action=down=up=0;
        }else if(action<DOWN || action>UP || !validLift(down,up)){
            throw new IllegalArgumentException("Invalid lift command");
        }
        // Keep a truncated command from interpreting the next frame's X
        // as DOWN/UP. At this one RPM/Y combination round by one stick
        // count, preserving the speed setting and the recorded endpoints.
        if(action!=0 && (y&255)==0xA5 && rpm==0x065A)y++;
        byte[] b={(byte)0xA5,0x5A,6,(byte)seq,(byte)mode,(byte)x,(byte)y,
                  (byte)rpm,(byte)(rpm>>8),(byte)aimX,(byte)aimY,(byte)action,
                  (byte)down,(byte)(down>>8),(byte)up,(byte)(up>>8),0};
        if(match)b[2]=MATCH;
        b[b.length-1]=(byte)crc(b);
        return b;
    }
    // Use the original send time. Neither bursty ACKs nor repeated echoes
    // extend the lifetime of a command. Sequence zero starts with STOP.
    static final class Acks {
        private final long[] times=new long[16];
        private long sent,acked=-1;
        long next(long now){
            times[(int)++sent&15]=now;
            return sent;
        }
        void clear(){acked=-1;}
        long outstanding(){return sent-acked;}
        long echoAge(long now){return acked>=1 && sent-acked<times.length?now-times[(int)acked&15]:ACK_TIMEOUT_MS;}
        boolean fresh(long now){
            return echoAge(now)<ACK_TIMEOUT_MS;
        }
        boolean after(long seq){return acked>seq;}
        boolean accept(int seq,long now){
            int lag=(int)(sent-seq)&255;
            long candidate=sent-lag;
            if(lag>12 || candidate<1 || candidate<acked || now-times[(int)candidate&15]>=ACK_TIMEOUT_MS)return false;
            acked=candidate;
            return true;
        }
    }
    static final class Fix {
        static final int WAIT=0,VALID=1,ENCODER=2,STEERING=3,RANGE=4;
        final int right,forward,heading,session,status;
        Fix(int x,int y,int angle,int run,int state){
            right=x;forward=y;heading=angle;session=run;status=state;
        }
    }
    static final class StatusReader {
        private final byte[] window=new byte[REPORT_SIZE],bytes=new byte[REPORT_SIZE];
        private int used;
        private boolean legacy;
        boolean feed(int value) {
            if(used==REPORT_SIZE){System.arraycopy(window,1,window,0,--used);}
            window[used++]=(byte)value;
            if(frame(REPORT_SIZE,MATCH) || frame(15,6)){
                if(state()>FAULT || liftStatus()>9 || position()>=4096 || heading()>=360 ||
                   ceiling()>MAX_RPM || rpm()>ceiling() || (state()==ARMED && rpm()==0) ||
                   (match() && (bytes[18]&7)>Fix.RANGE))return false;
                legacy=false;
            }else if(frame(8,1) || frame(10,2) || frame(12,3) || frame(15,4) || frame(15,5)){
                legacy=true;
            }else return false;
            // A missing checksum can overlap the 5A of a new notification.
            used=(value&255)==0x5A?1:0;
            window[0]=0x5A;
            return true;
        }
        private boolean frame(int size,int version){
            int start=used-size;
            if(start<0 || window[start]!=0x5A || (window[start+1]&255)!=0xA5 || window[start+2]!=version)return false;
            System.arraycopy(window,start,bytes,0,size);
            return (bytes[size-1]&255)==crc(bytes,size);
        }
        boolean match(){return bytes[2]==MATCH;}
        Fix fix(){
            if(!match() || state()!=ARMED)return null;
            return new Fix((bytes[14]&255)|(bytes[15]<<8),(bytes[16]&255)|(bytes[17]<<8),
                           heading(),(bytes[18]&255)>>3,bytes[18]&7);
        }
        int liftStatus(){return bytes[11]&255;}
        int position(){return (bytes[12]&255)|((bytes[13]&255)<<8);}
        int heading(){return (bytes[9]&255)|((bytes[10]&255)<<8);}
        boolean legacy(){return legacy;}
        int seq(){return bytes[3]&255;}
        int state(){return bytes[4]&255;}
        int rpm(){return (bytes[5]&255)|((bytes[6]&255)<<8);}
        int ceiling(){return (bytes[7]&255)|((bytes[8]&255)<<8);}
    }
}
