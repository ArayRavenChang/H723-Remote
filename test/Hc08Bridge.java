package cn.h723.remote;

import java.io.*;
import java.nio.file.*;
import java.util.Random;

public final class Hc08Bridge {
    static final int SWITCH=100005, COUNT=2*SWITCH;
    static int mode(int n){return new int[]{Wire.IDLE,Wire.RATE,Wire.DRIVE,Wire.CW,Wire.CCW}[n%5];}
    static int rpm(int n){return 1+n%Wire.MAX_RPM;}
    static byte[] frame(int n){
        int mode=mode(n);
        boolean drive=mode==Wire.RATE || mode==Wire.DRIVE;
        int x=n%201-100,y=100-n*3%201,ax=n*7%201-100,ay=n*11%201-100;
        if(x*x+y*y>10000)x=0;
        if(ax*ax+ay*ay>10000)ay=0;
        return Wire.command(n,mode,drive?x:0,drive?y:0,rpm(n),
             drive?ax:0,mode==Wire.DRIVE?ay:0,
             n%3,Wire.DEFAULT_DOWN,Wire.DEFAULT_UP,n>=SWITCH);
    }
    public static void main(String[] args)throws Exception{
        if("write".equals(args[0])){
            try(OutputStream out=new BufferedOutputStream(Files.newOutputStream(Path.of(args[1])))){
                for(int i=0;i<COUNT;i++)out.write(frame(i));
            }
            return;
        }
        Random rng=new Random(808);
        Wire.StatusReader reader=new Wire.StatusReader();
        byte[] data=Files.readAllBytes(Path.of(args[1]));
        int count=0,parts=0;
        for(int offset=0;offset<data.length;){
            int end=Math.min(data.length,offset+1+rng.nextInt(20));
            parts++;
            while(offset<end)if(reader.feed(data[offset++])){
                if(reader.legacy() || reader.seq()!=(count&255) || reader.state()!=Wire.ARMED ||
                   reader.heading()!=count%360 || reader.rpm()!=rpm(count) || reader.ceiling()!=Wire.MAX_RPM ||
                   reader.liftStatus()!=Wire.FREE || reader.position()!=count%4096)
                    throw new AssertionError("ACK mismatch at "+count);
                Wire.Fix p=reader.fix();
                if(count<SWITCH?p!=null:p==null || p.right!=count%6001-3000 || p.forward!=3000-count%6001 ||
                   p.session!=(count&31) || p.status!=Wire.Fix.VALID || p.heading!=count%360)
                    throw new AssertionError("Match telemetry at "+count);
                count++;
            }
        }
        if(count!=COUNT)throw new AssertionError("Lost ACKs");
        System.out.println("PASS "+count+" Android -> C -> Android frames in "+parts+" simulated BLE notifications");
    }
}
