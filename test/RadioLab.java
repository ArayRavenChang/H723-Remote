package cn.h723.remote;

import java.util.*;

/**
 * Offline replay for a continuously dragged stick, followed by a release.
 * Times in milliseconds. No Android APIs, motors, GATT or network required.
 * The control group is a direct BLE port using the v1.7 35 ms minimum gap.
 */
public final class RadioLab {
    static final int END=4400;
    static final BlePacer FIXED=new BlePacer(35,999,0,0);
    static final int[] TRAIN={8,12,15,20,24,30,38,45,50,60};
    static final int[] HOLDOUT={8,10,15,18,25,30,35,40,45,50,55,60};
    static final int[] received=new int[END],ack=new int[END],sent=new int[END],samples=new int[END];
    static final class Run {
        double age;
        int stop,frames,maxQueue;
        boolean expired;
        double cost(){return age+stop*0.55+(expired?400:0)+frames*0.02;}
    }
    // Generate loss and delay by event time, independent of the policy's RNG stream.
    static int noise(long seed,int event,int salt){
        long z=seed+0x9e3779b97f4a7c15L*(event*17L+salt);
        z=(z^(z>>>30))*0xbf58476d1ce4e5b9L;
        z=(z^(z>>>27))*0x94d049bb133111ebL;
        return (int)((z^(z>>>31))&0x7fffffff);
    }
    static int slot(int t,int period,int phase){return ((t+period-1-phase)/period)*period+phase;}
    static Run run(BlePacer policy,long seed,int period,boolean stress){
        policy.reset();
        Random rng=new Random(seed);
        int STOP=3400+rng.nextInt(400);
        int phase=rng.nextInt(period),touch=new int[]{8,12,16,24,33}[rng.nextInt(5)];
        int slots=rng.nextBoolean()?1:2;
        boolean waitForRadio=rng.nextBoolean();
        int loss=stress?rng.nextInt(35):0; // residual application losses per thousand, after radio retries
        int stall=500+rng.nextInt(2300),duration=stress?10+rng.nextInt(65):0;
        Arrays.fill(received,0);Arrays.fill(ack,0);
        Run r=new Run();
        int issued=0,acked=0,echo=0,applied=0,lastArrival=0,latest=0;
        int last=-100,callback=0,air=-1,used=0,uart=0,replyEnd=0,notify=0;
        boolean pending=true,released=false;
        for(int t=0;t<END;t++){
            if(received[t]!=0){
                int n=received[t];
                if(n<0){r.stop=t-STOP;break;}
                applied=samples[n];lastArrival=t;
            }
            if(t>=STOP && t-lastArrival>=300){r.stop=t-STOP;break;}
            if(t<STOP && t>=300)r.age+=Math.min(300,t-applied);
            if(t<STOP && t-echo>=Wire.ACK_TIMEOUT_MS){
                r.expired=true;
                r.age+=(STOP-Math.max(t,300))*300.0;
                r.stop=300;
                break;
            }
            if(ack[t]>acked && t-sent[ack[t]]<Wire.ACK_TIMEOUT_MS && issued-ack[t]<=12){
                acked=ack[t];echo=sent[acked];policy.echo(t-echo,t);
            }
            if((t<STOP && t%touch==0) || t%40==0){latest=t;pending=true;}
            if(t==STOP){pending=true;released=true;}
            if(!pending || t<callback)continue;
            if(!released && policy.delay(t-last,issued-acked,t-echo)>0)continue;
            if(released && t-last<35 && last>=STOP)continue;
            pending=false;last=t;
            int n=++issued;sent[n]=t;samples[n]=latest;
            r.frames++;
            int next=slot(t+1,period,phase);
            if(next>air){air=next;used=0;}
            if(used>=slots){air+=period;used=0;}
            if(air>=stall && air<stall+duration){air=slot(stall+duration,period,phase);used=0;}
            used++;
            callback=(waitForRadio?air:t)+1+noise(seed,t,1)%5;
            r.maxQueue=Math.max(r.maxQueue,issued-acked);
            if(air>=END || noise(seed,air,2)%1000<loss)continue;
            // 17 B and 15 B, 8N1 at 9600 baud, plus a 5 ms firmware tick.
            uart=Math.max(air,uart)+18;
            if(uart>=END)continue;
            received[uart]=released?-n:n;
            if(released)continue;
            replyEnd=((Math.max(uart,replyEnd)+4)/5)*5+16;
            notify=Math.max(notify,slot(replyEnd,period,phase))+noise(seed,air,3)%(stress?15:4);
            if(notify<END && noise(seed,notify,4)%1000>=loss)ack[notify]=n;
        }
        if(!r.expired && r.stop<=0)r.stop=300;
        r.age/=(STOP-300);
        return r;
    }
    static String name(BlePacer p){return p.gap+"/"+p.window+"/"+p.backoff+"/"+p.knee;}
    static BlePacer train(int rounds){
        List<BlePacer> arms=new ArrayList<>();
        for(int gap:new int[]{20,23,26,28,30,32,35,38,40})
            for(int win:new int[]{3,4,5})
                for(int back:new int[]{40,45,50,55,60,65,70,80})
                    for(int knee:new int[]{55,60,66,70,75,80,85,90})
                        arms.add(new BlePacer(gap,win,back,knee));
        int n=arms.size();
        double[] value=new double[n];
        int[] count=new int[n];
        Random random=new Random(72308);
        for(int i=0;i<rounds;i++){
            int arm=0;
            double best=Double.NEGATIVE_INFINITY;
            for(int j=0;j<n;j++){
                double score=count[j]==0?Double.POSITIVE_INFINITY:value[j]+0.30*Math.sqrt(2*Math.log(i+1)/count[j]);
                if(score>best){arm=j;best=score;}
            }
            int p=TRAIN[random.nextInt(TRAIN.length)];
            long seed=random.nextLong();
            boolean stress=random.nextBoolean();
            Run control=run(FIXED,seed,p,stress),trial=run(arms.get(arm),seed,p,stress);
            double base=control.cost(),candidate=trial.cost();
            double reward=Math.max(0,Math.min(1,0.5+(base-candidate)/150.0));
            value[arm]+=(reward-value[arm])/++count[arm];
        }
        // Re-rank a shortlist on an independent validation stream. Do not train on test traces.
        List<Integer> shortlist=new ArrayList<>();
        for(int j=0;j<n;j++)shortlist.add(j);
        shortlist.sort((a,b)->Double.compare(value[b],value[a]));
        double lowest=Double.POSITIVE_INFINITY;
        BlePacer winner=null;
        for(int j:shortlist.subList(0,64)){
            BlePacer p=arms.get(j);
            double cost=0;
            int fastLost=0,cleanLost=0;
            for(int t=0;t<2000;t++){
                int period=(t/100)%2==0?TRAIN[t%TRAIN.length]:HOLDOUT[t%HOLDOUT.length];
                Run trace=run(p,100000L+t,period,(t/TRAIN.length)%2==1);
                cost+=trace.cost();
                if(period<=30 && trace.expired)fastLost++;
                if((t/TRAIN.length)%2==0 && trace.expired)cleanLost++;
            }
            // Extra penalty for dropping a healthy short-interval session.
            cost+=fastLost*3000+cleanLost*7500;
            if(cost<lowest){winner=p;lowest=cost;}
            System.out.printf(Locale.ROOT,"validation %s samples=%d reward=%.4f cost=%.2f%n",name(p),count[j],value[j],cost/2000);
        }
        System.out.println("UCB trials="+rounds+" candidates="+n+" validation=128000 selected="+name(winner));
        for(BlePacer p:new BlePacer[]{FIXED,winner})
            for(boolean stress:new boolean[]{false,true})for(boolean slow:new boolean[]{false,true})
                evaluate(p,1200,stress,slow,500000L);
        return winner;
    }
    static void evaluate(BlePacer p,int trials,boolean stress,boolean slow,long seed){
        int[] stops=new int[trials];
        int lost=0,peak=0;
        double age=0,frames=0,stopSum=0;
        for(int i=0;i<trials;i++){
            int period=HOLDOUT[(slow?6:0)+(i%6)];
            Run r=run(p,seed+i+(stress?100000:0)+(slow?200000:0),period,stress);
            if(r.expired)lost++;
            else{age+=r.age;stops[i-lost]=r.stop;stopSum+=r.stop;frames+=r.frames;}
            peak=Math.max(peak,r.maxQueue);
        }
        int ok=trials-lost;
        Arrays.sort(stops,0,ok);
        System.out.printf(Locale.ROOT,"%-9s %s %s trials=%d expired=%d complete=%d age=%.2f releaseMean=%.2f releaseP95=%d frames=%.1f peakOutstanding=%d%n",
            name(p),stress?"jitter":"clean ",slow?"35-60":"08-30",trials,lost,ok,age/ok,stopSum/ok,
            ok==0?-1:stops[(int)Math.ceil(ok*.95)-1],frames/ok,peak);
    }
    public static void main(String[] args){
        if(args.length>0 && args[0].equals("train")){
            BlePacer choice=train(432000);
            if(!name(choice).equals(name(BlePacer.active())))throw new AssertionError("Review offline selection before release");
            return;
        }
        for(boolean stress:new boolean[]{false,true})for(boolean slow:new boolean[]{false,true}){
            evaluate(FIXED,12000,stress,slow,8100000L);
            evaluate(BlePacer.active(),12000,stress,slow,8100000L);
        }
    }
}
