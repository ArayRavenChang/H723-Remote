package cn.h723.remote;

import java.io.IOException;

/** Single session. Coalesce drag events into one setpoint, never a motion queue. */
final class RemoteLink implements Radio.Receiver {
    interface Listener { void ended(RemoteLink link,String message); }
    interface Time { long now(); }
    private final Radio radio;
    private final Listener listener;
    private final Time time;
    private final BlePacer pace=BlePacer.active();
    private final Wire.StatusReader reader=new Wire.StatusReader();
    private int rtt=-1;
    private boolean connected,closing,finished,pending,stopPending,idlePending;
    private int mode,x,y,aimX,aimY,heading,boardState=Wire.WAIT,boardRpm,ceiling;
    private int requestedRpm=Wire.DEFAULT_RPM;
    private boolean legacy,match;
    private Wire.Fix fix;
    synchronized Wire.Fix fix(long now){return canDrive(now)?fix:null;}
    synchronized boolean setMatch(boolean value){
        if(boardState==Wire.ARMED || boardState==Wire.ALIGNING || mode!=Wire.IDLE || liftAction!=0)return false;
        if(match==value)return true;
        match=value;
        fix=null;legacy=false;
        boardState=Wire.WAIT;
        requireDisarmed=true;
        acks.clear();gestureEpoch++;
        if(connected()){idlePending=pending=true;notifyAll();}
        return true;
    }
    // A dropped STOP must never let the next session inherit an old physical arm.
    private boolean requireDisarmed=true;
    private int liftStatus,position,liftAction,down,up;
    private long liftEpoch;
    synchronized int liftStatus(){return liftStatus;}
    synchronized int position(){return position;}
    synchronized void lift(int action,int lowPoint,int highPoint){
        if(!canDrive(time.now()) || liftStatus<Wire.FREE || liftStatus>Wire.AT_UP ||
           !Wire.validLift(lowPoint,highPoint))return;
        liftEpoch=gestureEpoch;
        liftAction=action;
        down=lowPoint;
        up=highPoint;
        pending=true;
        notifyAll();
    }
    synchronized void cancelLift(){
        if(liftAction!=0){liftAction=0;pending=true;notifyAll();}
    }
    private final Wire.Acks acks=new Wire.Acks();
    private long lastStop;
    private long gestureEpoch,setpointEpoch;

    RemoteLink(Radio radio,Time time,Listener listener){
        this.radio=radio;this.time=time;this.listener=listener;
    }
    void start(){new Thread(this::connect,"Remote-tx").start();}
    boolean ble(){return radio.ble();}
    synchronized int latency(){return rtt;}
    synchronized boolean connected(){return connected && !closing;}
    synchronized int state(){return boardState;}
    synchronized int heading(){return heading;}
    synchronized int rpm(){return boardRpm;}
    synchronized int ceiling(){return ceiling;}
    synchronized boolean legacy(){return legacy;}
    synchronized void setRpm(int value){
        requestedRpm=Math.max(1,Math.min(value,Wire.MAX_RPM));
    }
    synchronized long epoch(){return gestureEpoch;}
    synchronized boolean feedbackFresh(long now){return acks.fresh(now);}
    synchronized boolean canDrive(long now){
        return !stopPending && acks.after(lastStop) && connected() && feedbackFresh(now) && boardState==Wire.ARMED;
    }
    synchronized void offer(int nextMode,int nextX,int nextY,int nextAimX,int nextAimY,long touchEpoch){
        if(!connected())return;
        if(nextMode==Wire.STOP){
            stopLocked();
        }
        if(nextMode!=Wire.IDLE && nextMode!=Wire.STOP &&
           (touchEpoch!=gestureEpoch || !canDrive(time.now()))){
            nextMode=Wire.IDLE;nextX=nextY=nextAimX=nextAimY=0;
        }
        mode=nextMode==Wire.STOP?Wire.IDLE:nextMode;
        setpointEpoch=touchEpoch;
        x=nextX;y=nextY;aimX=nextAimX;aimY=nextAimY;
        pending=true;notifyAll();
    }
    synchronized void releaseControls(){
        if(!connected())return;
        // A new touch cannot replace this release while the writer is busy.
        mode=Wire.IDLE;x=y=aimX=aimY=0;idlePending=pending=true;notifyAll();
    }
    private void stopLocked(){
        requireDisarmed=true;
        stopPending=pending=true;
        mode=Wire.IDLE;
        x=y=aimX=aimY=liftAction=0;
        boardState=Wire.WAIT;
        gestureEpoch++;
        notifyAll();
    }

    private void connect(){
        try{
            radio.open(this);
            synchronized(this){if(closing)return;}
            // Revoke the previous arm before any neutral or drive frame.
            radio.write(Wire.command(0,Wire.STOP,0,0,Wire.DEFAULT_RPM,0,0,0,0,0));
            synchronized(this){
                if(closing)return;
                connected=true;pending=true;notifyAll();
            }
            writeLoop();
        }catch(IOException ex){
            finish(ble() && ex.getMessage()!=null?ex.getMessage():"连接已断开，请检查模块和配对");
        }catch(InterruptedException|RuntimeException ex){finish("蓝牙连接失败，请检查蓝牙和应用权限");}
    }

    private void writeLoop()throws IOException,InterruptedException{
        long last=time.now();
        for(;;){
            byte[] packet;
            boolean closeAfter;
            synchronized(this){
                while(!finished && !closing && !stopPending && !idlePending){
                    long now=time.now();
                    boolean armed=boardState==Wire.ARMED;
                    if(armed && !feedbackFresh(now)){stopLocked();break;}
                    long delay=35-(now-last);
                    if(ble()){
                        // A stalled module must not build an idle backlog before arming.
                        delay=feedbackFresh(now)?pace.delay(now-last,acks.outstanding(),acks.echoAge(now)):
                              (acks.outstanding()<=1?40:85)-(now-last);
                    }
                    if(pending && delay<=0)break;
                    if(armed)wait(pending?Math.min(delay,Wire.ACK_TIMEOUT_MS-acks.echoAge(now)):
                                         Wire.ACK_TIMEOUT_MS-acks.echoAge(now));
                    else wait(pending?delay:0);
                }
                if(finished)return;
                long now=time.now();
                if(boardState==Wire.ARMED && !feedbackFresh(now))stopLocked();
                closeAfter=closing;
                int next=stopPending || closing?Wire.STOP:idlePending?Wire.IDLE:mode;
                if(next!=Wire.IDLE && next!=Wire.STOP && (setpointEpoch!=gestureEpoch || !canDrive(now))){
                    next=mode=Wire.IDLE;gestureEpoch++;
                }
                if(next==Wire.STOP || liftEpoch!=gestureEpoch || !canDrive(now))liftAction=0;
                boolean drive=next==Wire.DRIVE || next==Wire.RATE;
                long sent=acks.next(now);
                last=now;
                packet=Wire.command((int)sent,next,drive?x:0,drive?y:0,requestedRpm,
                                    drive?aimX:0,drive?aimY:0,liftAction,down,up,match);
                if(next==Wire.STOP)lastStop=sent;
                pending=idlePending && next==Wire.IDLE && mode!=Wire.IDLE;
                stopPending=idlePending=false;
            }
            radio.write(packet);
            if(closeAfter){
                if(ble())Thread.sleep(35);
                finish("已断开");
                return;
            }
        }
    }

    // Notification boundaries are independent of the 15- and 20-byte responses.
    public synchronized void receive(byte[] bytes,int length){
        if(!connected())return;
        for(int i=0;i<length;i++)if(reader.feed(bytes[i])){
            if(reader.legacy()){
                if(boardState==Wire.ARMED)stopLocked();
                legacy=true;boardState=Wire.WAIT;
                acks.clear();gestureEpoch++;
                continue;
            }
            if(reader.match()!=match)continue;
            long now=time.now();
            boolean stale=!feedbackFresh(now);
            if(stale && boardState==Wire.ARMED)stopLocked();
            long old=acks.outstanding();
            if(!acks.accept(reader.seq(),now))continue;
            if(acks.outstanding()<old){
                rtt=(int)acks.echoAge(now);
                pace.echo(rtt,now);
                notifyAll();
            }
            if(stopPending || !acks.after(lastStop))continue;
            if(requireDisarmed){
                if(reader.state()==Wire.ARMED || reader.state()==Wire.ALIGNING){
                    stopLocked();
                    continue;
                }
                requireDisarmed=false;
            }
            if(stale || (boardState==Wire.ARMED && reader.state()!=Wire.ARMED))gestureEpoch++;
            legacy=false;
            liftStatus=reader.liftStatus();
            position=reader.position();
            if(liftStatus<Wire.FREE || liftStatus>Wire.AT_UP ||
               (liftAction==Wire.UP && liftStatus==Wire.AT_UP) ||
               (liftAction==Wire.DOWN && liftStatus==Wire.AT_DOWN))liftAction=0;
            heading=reader.heading();
            fix=reader.fix();
            boardState=reader.state();boardRpm=reader.rpm();ceiling=reader.ceiling();
        }
    }

    void close(){
        boolean hadLink;
        synchronized(this){
            if(closing || finished)return;
            closing=true;hadLink=connected;notifyAll();
        }
        // Bound shutdown even when an Android write callback never arrives.
        new Thread(()->{
            try{if(hadLink)Thread.sleep(220);}catch(InterruptedException ignored){}
            finish("已断开");
        },"Remote-close").start();
    }
    public void failed(String reason){finish(reason);}
    private void finish(String message){
        synchronized(this){
            if(finished)return;
            finished=closing=true;connected=false;gestureEpoch++;
            notifyAll();
        }
        try{radio.close();}finally{listener.ended(this,message);}
    }
}
