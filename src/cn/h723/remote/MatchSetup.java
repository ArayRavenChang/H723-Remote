package cn.h723.remote;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import static cn.h723.remote.ConsoleStyle.*;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Selection is provisional until all three answers have been confirmed. */
final class MatchSetup {
    interface Apply {void change(MatchTrack track);}
    private final Activity ui;
    final Dialog dialog;
    private final MatchMap map;
    private final Button[] starts=new Button[4],zones=new Button[2],angles=new Button[8];
    private final Button enter;
    private final TextView title;
    private int spawn,zone,angle=-1;

    MatchSetup(Activity activity,MatchTrack current,Apply apply){
        ui=activity;
        if(current!=null){spawn=current.spawn;zone=current.zone;angle=current.initial;}
        dialog=new Dialog(ui);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout body=new LinearLayout(ui);
        body.setPadding(dp(12),dp(10),dp(12),dp(10));
        body.setBackgroundColor(BASE);
        LinearLayout left=column();
        body.addView(left,new LinearLayout.LayoutParams(0,-1,1));
        left.addView(label("比赛模式   /   3 × 3 m"));
        map=new MatchMap(ui,false);
        left.addView(map,new LinearLayout.LayoutParams(-1,0,1));
        TextView tip=label("车心对准出生区中心\n上红下蓝 · 黄框为己方");
        tip.setTextColor(MUTED);tip.setTextSize(12);
        left.addView(tip);

        LinearLayout right=column();
        right.setPadding(dp(10),0,0,0);
        body.addView(right,new LinearLayout.LayoutParams(0,-1,1.78f));
        ScrollView scroll=new ScrollView(ui);
        right.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout form=column();
        scroll.addView(form);
        form.addView(label("1   出生点"));
        LinearLayout places=row(form);
        String[] names={"1 左上","2 右上","3 左下","4 右下"};
        for(int i=0;i<4;i++){
            final int id=i+1;
            starts[i]=option(places,names[i],v->{spawn=id;refresh();});
        }
        form.addView(label("2   己方安全区"));
        LinearLayout safe=row(form);
        zones[0]=option(safe,"红区 · 上方",v->{zone=MatchTrack.RED;refresh();});
        zones[1]=option(safe,"蓝区 · 下方",v->{zone=MatchTrack.BLUE;refresh();});

        title=label("");form.addView(title);
        LinearLayout directions=row(form);
        String[] arrow={"↑","↗","→","↘","↓","↙","←","↖"};
        for(int i=0;i<8;i++){
            final int deg=i*45;
            angles[i]=option(directions,arrow[i],v->{angle=deg;refresh();});
            fit(angles[i],1,18);angles[i].setContentDescription("车头朝向 "+deg+" 度");
        }
        LinearLayout adjust=row(form);
        for(int step:new int[]{-5,-1,1,5}){
            option(adjust,(step>0?"+":"")+step+"°",v->{
                angle=(Math.max(0,angle)+step+360)%360;
                refresh();
            });
        }
        LinearLayout footer=row(right);
        option(footer,"取消",v->dialog.dismiss());
        if(current!=null)option(footer,"退出比赛",v->{dialog.dismiss();apply.change(null);});
        enter=option(footer,current==null?"进入比赛":"重新定位",v->{
            dialog.dismiss();
            apply.change(new MatchTrack(spawn,zone,angle));
        });
        dialog.setContentView(body);
        refresh();
        dialog.show();
        Window window=dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(BASE));
        android.graphics.Rect frame=new android.graphics.Rect();
        ui.getWindow().getDecorView().getWindowVisibleDisplayFrame(frame);
        window.setLayout(Math.min(dp(840),frame.width()),Math.min(dp(420),frame.height()));
    }
    private int dp(int n){return Math.round(n*ui.getResources().getDisplayMetrics().density);}
    private LinearLayout column(){
        LinearLayout col=new LinearLayout(ui);
        col.setOrientation(LinearLayout.VERTICAL);col.setGravity(Gravity.CENTER_HORIZONTAL);
        return col;
    }
    private LinearLayout row(LinearLayout parent){
        LinearLayout row=new LinearLayout(ui);
        parent.addView(row,new LinearLayout.LayoutParams(-1,dp(40)));
        return row;
    }
    private TextView label(String text){
        TextView v=new TextView(ui);v.setText(text);v.setTextColor(INK);v.setTextSize(14);
        v.setTypeface(Typeface.DEFAULT_BOLD);v.setPadding(0,dp(3),0,dp(2));v.setGravity(Gravity.CENTER);
        return v;
    }
    private Button option(LinearLayout parent,String text,View.OnClickListener click){
        Button b=new Button(ui);
        b.setText(text);fit(b,1,14);b.setAllCaps(false);
        b.setPadding(0,0,0,0);b.setMinWidth(0);b.setMinimumWidth(0);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,-1,1);
        cell.setMargins(dp(2),dp(2),dp(2),dp(2));
        parent.addView(b,cell);style(b,false,ACCENT);
        return b;
    }
    private void style(Button b,boolean on,int accent){
        buttonFace(b,on?accent:PANEL);
        b.setTextColor(on?BASE:INK);b.setSelected(on);
    }
    private void refresh(){
        map.preview(spawn,zone,angle);
        for(int i=0;i<starts.length;i++)style(starts[i],i+1==spawn,ACCENT);
        style(zones[0],zone==MatchTrack.RED,0xffebbcbb);
        style(zones[1],zone==MatchTrack.BLUE,0xffbdcee7);
        for(int i=0;i<angles.length;i++)style(angles[i],i*45==angle,ACCENT);
        title.setText("3   初始车头   "+(angle<0?"请选择":angle+"°")+"   ·   上为 0°，顺时针增加");
        boolean complete=spawn!=0 && zone!=0 && angle>=0;
        enter.setEnabled(complete);enter.setAlpha(complete?1f:.5f);style(enter,complete,ACCENT);
    }
}
