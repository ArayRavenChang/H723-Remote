package cn.h723.remote;

/** Usable height excludes toolbar, system insets and deck padding. */
final class ConsoleLayout {
    final int legend,feedback,gap,row,keys,spare;
    ConsoleLayout(int height,float density,boolean race){
        boolean compact=height<220*density;
        keys=Math.round(Math.max(48,Math.min(60,height/density*.20f))*density);
        legend=Math.round((compact?24:32)*density);
        feedback=Math.round((compact?20:24)*density);
        gap=Math.round((compact?4:6)*density);
        int room=height-legend-feedback-keys-gap*2;
        row=Math.max(0,Math.min(room,Math.round((race && compact?36:46)*density)));
        spare=room-row;
    }
}
