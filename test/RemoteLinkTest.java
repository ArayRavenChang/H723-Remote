package cn.h723.remote;

import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Run the production session and writer, with a manually advanced monotonic clock. */
public final class RemoteLinkTest {
    static final class Pipe implements Radio {
        final boolean ble;
        final BlockingQueue<byte[]> sent=new LinkedBlockingQueue<>();
        final CountDownLatch closed=new CountDownLatch(1);
        final Semaphore gate=new Semaphore(0);
        volatile boolean blocked;
        Receiver receiver;
        Pipe(boolean ble){this.ble=ble;}
        public boolean ble(){return ble;}
        public void open(Receiver sink){receiver=sink;}
        public void write(byte[] packet)throws InterruptedException{
            sent.add(packet);
            if(blocked)gate.acquire();
        }
        public void close(){closed.countDown();gate.release();}
        byte[] next(int mode)throws Exception{
            byte[] packet=sent.poll(1500,TimeUnit.MILLISECONDS);
            if(packet==null || packet.length!=17 || packet[4]!=mode || (packet[16]&255)!=Wire.crc(packet))
                throw new AssertionError("Wanted "+mode+" received "+Arrays.toString(packet));
            return packet;
        }
        void deliver(byte[] packet){receiver.receive(packet,packet.length);}
    }
    static byte[] status(byte seq,int state){
        byte[] response={90,(byte)165,6,seq,(byte)state,60,0,114,0,92,0,Wire.FREE,(byte)128,14,0};
        response[14]=(byte)Wire.crc(response);
        return response;
    }
    static void expect(boolean result){if(!result)throw new AssertionError();}
    static void test(boolean ble)throws Exception{
        Pipe pipe=new Pipe(ble);
        AtomicLong now=new AtomicLong(1000);
        CountDownLatch ended=new CountDownLatch(1);
        RemoteLink link=new RemoteLink(pipe,now::get,(l,s)->ended.countDown());
        link.start();
        try{
            expect(pipe.next(Wire.STOP)[3]==0);
            for(int i=0;i<100 && !link.connected();i++)Thread.sleep(2);
            expect(link.connected() && !link.canDrive(now.get()));
            for(int i=0;i<200 && pipe.sent.isEmpty();i++){
                now.addAndGet(45);
                link.offer(Wire.IDLE,0,0,0,0,link.epoch());
                Thread.sleep(2);
            }
            byte[] first=pipe.next(Wire.IDLE);
            byte[] corrupt=status(first[3],Wire.ARMED);
            corrupt[7]^=1;
            pipe.deliver(corrupt);
            expect(!link.canDrive(now.get()));
            now.addAndGet(50);
            byte[] ready=status(first[3],Wire.READY);
            for(byte b:ready)pipe.deliver(new byte[]{b});
            expect(!link.canDrive(now.get()) && link.feedbackFresh(now.get()));
            pipe.deliver(status(first[3],Wire.ARMED));
            expect(link.canDrive(now.get()) && link.latency()==50);
            long epoch=link.epoch();
            pipe.blocked=true;
            link.offer(Wire.RATE,0,91,12,0,epoch);
            byte[] a=pipe.next(Wire.RATE);
            expect(a[6]==91 && a[9]==12);
            // A GATT write is still pending, even while motion and lift are updated.
            for(int i=0;i<2000;i++)link.offer(Wire.RATE,i%90,80,40,0,epoch);
            link.lift(Wire.DOWN,667,3712);
            link.releaseControls();
            link.offer(Wire.RATE,-16,55,50,0,epoch);
            expect(pipe.sent.isEmpty());
            pipe.blocked=false;pipe.gate.release();
            byte[] idle=pipe.next(Wire.IDLE);
            expect(idle[5]==0 && idle[9]==0 && idle[11]==Wire.DOWN);
            byte[] combined=new byte[30];
            System.arraycopy(status(a[3],Wire.ARMED),0,combined,0,15);
            System.arraycopy(status(idle[3],Wire.ARMED),0,combined,15,15);
            now.addAndGet(55);
            pipe.deliver(combined);
            now.addAndGet(35);
            link.offer(Wire.RATE,-16,55,50,0,epoch);
            byte[] mixed=pipe.next(Wire.RATE);
            expect(mixed[5]==-16 && mixed[6]==55 && mixed[9]==50 && mixed[11]==Wire.DOWN);
            // Left thumb stays forward. Right releases the turn button, then
            // taps each lift key. None of these packets may interrupt translation.
            Sticks thumbs=new Sticks();
            thumbs.begin(false);thumbs.move(false,0,78);
            for(int lift:new int[]{Wire.DOWN,Wire.UP}){
                int turn=lift==Wire.DOWN?-100:100;
                thumbs.begin(true);thumbs.move(true,turn,0);
                now.addAndGet(45);
                pipe.deliver(status(mixed[3],Wire.ARMED));
                link.offer(Wire.RATE,thumbs.x,thumbs.y,thumbs.aimX,thumbs.aimY,epoch);
                mixed=pipe.next(Wire.RATE);
                expect(mixed[6]==78 && mixed[9]==turn && mixed[10]==0);
                thumbs.release(true);
                now.addAndGet(45);
                pipe.deliver(status(mixed[3],Wire.ARMED));
                link.offer(Wire.RATE,thumbs.x,thumbs.y,thumbs.aimX,thumbs.aimY,epoch);
                mixed=pipe.next(Wire.RATE);
                expect(mixed[6]==78 && mixed[9]==0);
                now.addAndGet(45);
                pipe.deliver(status(mixed[3],Wire.ARMED));
                link.lift(lift,667,3712);
                mixed=pipe.next(Wire.RATE);
                expect(mixed[6]==78 && mixed[9]==0 && mixed[11]==lift);
            }
            System.out.println("PASS continuous forward + steering release + down/up, BLE="+ble);
            // One complete round through sequence zero, split at every possible seam.
            for(int i=0;i<300;i++){
                byte[] ack=status(mixed[3],Wire.ARMED);
                int split=i%16;
                now.addAndGet(45);
                pipe.deliver(Arrays.copyOfRange(ack,0,split));
                pipe.deliver(Arrays.copyOfRange(ack,split,ack.length));
                expect(link.canDrive(now.get()) && link.heading()==92 && link.position()==3712);
                link.offer(Wire.RATE,0,100,43,0,epoch);
                mixed=pipe.next(Wire.RATE);
            }
            long old=link.epoch();
            now.addAndGet(251);
            pipe.deliver(status(mixed[3],Wire.ARMED));
            link.offer(Wire.RATE,70,0,10,0,epoch);
            byte[] stop=pipe.next(Wire.STOP);
            expect(stop[11]==0 && link.epoch()!=old && !link.canDrive(now.get()));
            pipe.deliver(status(mixed[3],Wire.ARMED));
            expect(!link.canDrive(now.get()));
            now.addAndGet(90); // Unacknowledged BLE sessions use sparse neutral probes.
            link.offer(Wire.RATE,70,0,10,0,old);
            byte[] neutral=pipe.next(Wire.IDLE);
            expect(neutral[5]==0 && neutral[11]==0);
            // Simulate losing the STOP in transit: a fresh ARMED echo alone
            // must never resume motion. Retry until a disarmed state is seen.
            pipe.deliver(status(neutral[3],Wire.ARMED));
            expect(!link.canDrive(now.get()));
            pipe.next(Wire.STOP);
            now.addAndGet(90);
            link.offer(Wire.IDLE,0,0,0,0,link.epoch());
            neutral=pipe.next(Wire.IDLE);
            pipe.deliver(status(neutral[3],Wire.READY));
            pipe.deliver(status(neutral[3],Wire.ARMED));
            expect(link.canDrive(now.get()));
            link.offer(Wire.RATE,70,0,10,0,old);
            now.addAndGet(60);
            link.offer(Wire.RATE,70,0,10,0,old);
            pipe.next(Wire.IDLE);
            link.offer(Wire.STOP,0,0,0,0,link.epoch());
            expect(pipe.next(Wire.STOP)[11]==0);
            link.close();
            pipe.next(Wire.STOP);
            expect(ended.await(1,TimeUnit.SECONDS) && !link.connected());
            pipe.deliver(status(neutral[3],Wire.ARMED));
            expect(!link.canDrive(now.get()));
        }finally{link.close();pipe.gate.release();}
    }
    private static byte[] matchStatus(byte seq,int state){
        byte[] b=Arrays.copyOf(status(seq,state),20);
        b[2]=7;b[14]=(byte)0xfe;b[15]=(byte)0xff;b[16]=1;b[17]=2;b[18]=(byte)0xf9;
        b[19]=(byte)Wire.crc(b);
        return b;
    }
    private static void match(boolean ble)throws Exception{
        Pipe pipe=new Pipe(ble);
        AtomicLong now=new AtomicLong(1000);
        RemoteLink link=new RemoteLink(pipe,now::get,(l,s)->{});
        link.start();
        try{
            pipe.next(Wire.STOP);
            for(int i=0;i<200 && !link.connected();i++)Thread.sleep(2);
            expect(link.connected() && link.setMatch(true));
            byte[] p=pipe.next(Wire.IDLE);
            expect(p[2]==7);
            pipe.deliver(status(p[3],Wire.READY));
            expect(!link.feedbackFresh(now.get()));
            pipe.deliver(matchStatus(p[3],Wire.READY));
            expect(link.feedbackFresh(now.get()) && link.fix(now.get())==null);
            byte[] bad=matchStatus(p[3],Wire.ARMED);
            bad[15]^=1;
            pipe.deliver(bad);
            expect(link.fix(now.get())==null);
            for(int split=0;split<=20;split++){
                byte[] ack=matchStatus(p[3],Wire.ARMED);
                now.addAndGet(50);
                pipe.deliver(Arrays.copyOfRange(ack,0,split));
                pipe.deliver(Arrays.copyOfRange(ack,split,20));
                Wire.Fix f=link.fix(now.get());
                expect(f!=null && f.right==-2 && f.forward==513 && f.heading==92 && f.status==1 && f.session==31);
                expect(!link.setMatch(false));
                link.offer(Wire.RATE,0,80,25,0,link.epoch());
                p=pipe.next(Wire.RATE);
                expect(p[2]==7 && p[6]==80 && p[9]==25);
            }
            now.addAndGet(251);
            expect(link.fix(now.get())==null);
            link.offer(Wire.STOP,0,0,0,0,link.epoch());
            expect(pipe.next(Wire.STOP)[2]==7);
            expect(link.setMatch(false));
            expect(pipe.next(Wire.IDLE)[2]==6);
        }finally{link.close();}
    }
    public static void main(String[] args)throws Exception{
        match(true);match(false);
        System.out.println("PASS v7 split at 0..20, reject old ACK and CRC, lock modes, timeout and return to v6");
        test(true);
        test(false);
        System.out.println("PASS HC-08 and HC-04 sessions: STOP first, ACK framing, 2000 moves, lift, release, rollover, timeout, stale rejection, close");
    }
}
