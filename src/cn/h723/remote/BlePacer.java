package cn.h723.remote;

/** Fixed offline-selected limits. No exploratory commands on the car.
 * The caller always bypasses this gate for STOP and release. */
final class BlePacer {
    // Reproduce with RadioLab train. gap (ms), outstanding threshold,
    // congestion slope (%), RTT entry (ms). Each session owns its filter.
    static BlePacer active(){return new BlePacer(40,3,55,60);}
    final int gap,window,backoff,knee;
    private int rtt=60;
    private boolean congested;
    private long fastUntil,prev=-1,older=-1;
    BlePacer(int gap,int window,int backoff,int knee){
        this.knee=knee;
        this.gap=gap;
        this.window=window;
        this.backoff=backoff;
    }

    void echo(int millis,long time){
        // Two spaced-out echo advances within 78 ms are evidence that
        // short bursts can drain. Batch callbacks do not count as two slots.
        if(older>=0 && time-older<=78 && time-prev>=18 && prev-older>=18 && millis<100)fastUntil=time+2200;
        if(millis>=145)fastUntil=0;
        older=prev;
        prev=time;
        rtt=(3*rtt+millis+2)/4;
        if(rtt>=knee)congested=true;
        else if(rtt<=knee-12)congested=false;
    }
    void reset(){rtt=60;congested=false;fastUntil=0;prev=older=-1;}

    // Only an actual advancing board echo frees a slot. Wake at the
    // watchdog deadline even if the notification channel goes silent.
    long delay(long sinceSend,long outstanding,long echoAge){
        // When saturated, wait for progress, but leave one bounded recovery
        // opportunity in case the module dropped a notification.
        int interval=congested && backoff>0?
            Math.min(68,40+Math.max(0,rtt-55)*backoff/100):gap;
        if(outstanding>=window)interval=Math.max(interval,70);
        // A missing notification on an otherwise quick link should not starve
        // the next possible acknowledgement. Remain bounded by the outstanding count.
        if(backoff>0 && rtt<70 && echoAge>=110 && outstanding<=window)
            interval=Math.min(interval,35);
        if(backoff>0 && prev>=0 && fastUntil>prev && rtt<96 && outstanding<5)interval=35;
        return Math.max(0,Math.min(interval-sinceSend,Wire.ACK_TIMEOUT_MS-echoAge));
    }
}
