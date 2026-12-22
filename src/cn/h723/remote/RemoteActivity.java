package cn.h723.remote;

import static cn.h723.remote.ConsoleStyle.*;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.bluetooth.BluetoothDevice;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

public final class RemoteActivity extends Activity implements StickView.Input {
    private GlassScreen screen;
    private int statusTone;
    private final BluetoothPicker picker=new BluetoothPicker(this,new BluetoothPicker.Listener(){
        public void chosen(BluetoothDevice device,boolean ble){attach(device,ble);}
        public void problem(String text){idleText=text;display(SystemClock.elapsedRealtime());}
    });
    private final Handler main=new Handler(Looper.getMainLooper());
    private TextView status,speed,confirmed;
    private Button connect,stop,slower,faster;
    private TextView travel;
    private Button liftSetup,lower,raise,steering;
    private LinearLayout deck,legend,controls;
    private View speedTop,speedBottom;
    private MatchTrack match;
    private MatchMap map;
    private Button race;
    private Wire.Fix lastFix;
    private Dialog raceDialog;
    private TextView aimTitle;
    private boolean rateMode;
    private String liftKey;
    private int down=-1,up=-1;
    private AlertDialog teaching;
    private TextView teachInfo;
    private Button recordDown,recordUp;
    private int taughtDown,taughtUp;
    private SeekBar slider;
    private int requestedRpm,ceiling=Wire.MAX_RPM;
    private static final int SLIDER_STEPS=4000;
    private StickView movement,aim;
    private LinearLayout turns;
    private final TurnKeys turnKeys=new TurnKeys();
    private Button leftTurn,rightTurn;
    private final Sticks sticks=new Sticks();
    private TextView headingValue;
    private RemoteLink link;
    private AppUpdater updates;
    private boolean foreground;
    private int command=Wire.IDLE;
    private long gestureEpoch;
    private String idleText="车上打开「手机遥控」 · 连接 HC-08 / HC-04";
    private final Runnable pulse=new Runnable(){
        @Override public void run(){
            if(!foreground)return;
            long now=SystemClock.elapsedRealtime();
            if(link!=null){
                if(command!=Wire.IDLE && (gestureEpoch!=link.epoch() || !link.canDrive(now)))clearGesture();
                sendControls();
            }
            display(now);
            main.postDelayed(this,40);
        }
    };
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BASE);getWindow().setNavigationBarColor(BASE);
        screen=new GlassScreen(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        if(Build.VERSION.SDK_INT>=35){
            screen.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets bars=insets.getInsets(android.view.WindowInsets.Type.systemBars()
                                                             |android.view.WindowInsets.Type.displayCutout());
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
            });
        }
        screen.setMotionEventSplittingEnabled(true);
        setContentView(screen);
        LinearLayout heading=row();
        rateMode=getPreferences(MODE_PRIVATE).getBoolean("rateMode",true);
        steering=button("",PANEL,SKY);
        steering.setTextSize(14);
        steering.setOnClickListener(v->{
            if(command!=Wire.IDLE || sticks.active())return;
            rateMode=!rateMode;
            getPreferences(MODE_PRIVATE).edit().putBoolean("rateMode",rateMode).apply();
            showMode();
        });
        heading.addView(steering,new LinearLayout.LayoutParams(-2,-1));
        race=button("比赛模式",PANEL,ACCENT);
        race.setTextSize(14);
        race.setOnClickListener(v->{
            if(canChangeMatch())raceDialog=new MatchSetup(this,match,this::changeMatch).dialog;
            else android.widget.Toast.makeText(this,"请先急停，再更改比赛设置",android.widget.Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams raceCell=new LinearLayout.LayoutParams(-2,-1);
        raceCell.leftMargin=dp(6);
        heading.addView(race,raceCell);
        status=label(idleText,13,MUTED,false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(4),0,dp(4),0);
        fit(status,2,13);
        LinearLayout.LayoutParams statusCell=new LinearLayout.LayoutParams(0,-1,1);
        statusCell.setMargins(dp(5),0,dp(5),0);
        heading.addView(status,statusCell);
        connect=button("连接蓝牙",ACCENT,BASE);
        connect.setTypeface(Typeface.DEFAULT_BOLD);
        connect.setOnClickListener(v->selectOrDisconnect());
        liftSetup=button("前框设置",PANEL,INK);
        liftSetup.setOnClickListener(v->teachLift());
        LinearLayout.LayoutParams setupCell=new LinearLayout.LayoutParams(-2,-1);
        setupCell.rightMargin=dp(6);
        Button version=button("",PANEL,MUTED);
        version.setTextSize(14);
        updates=new AppUpdater(this,version);
        heading.addView(version,setupCell);
        heading.addView(liftSetup,new LinearLayout.LayoutParams(setupCell));
        heading.addView(connect,new LinearLayout.LayoutParams(-2,-1));
        int width=getResources().getConfiguration().screenWidthDp;
        boolean compact=width<720;
        int inset=compact?4:10;
        heading.setPadding(dp(inset),dp(4),dp(inset),dp(4));
        for(Button b:new Button[]{steering,race,version,liftSetup,connect}){
            fit(b,1,width<560?11:compact?13:14);
            b.setPadding(dp(compact?4:10),0,dp(compact?4:10),0);
            // Bound the toolbar even when the update badge or link state changes.
            int cell=b==steering?98:84;
            b.getLayoutParams().width=dp(width<560?cell-26:compact?cell-14:cell);
        }
        screen.addView(heading,new LinearLayout.LayoutParams(-1,dp(50)));

        deck=row();
        deck.setMotionEventSplittingEnabled(true);
        deck.setBaselineAligned(false);
        deck.setPadding(dp(8),0,dp(8),dp(6));
        screen.addView(deck,new LinearLayout.LayoutParams(-1,0,1));
        movement=new StickView(this,this,false);
        aim=new StickView(this,this,true);
        TextView moveHint=label("推得越远越快",12,MUTED,false);
        headingValue=label("启用时的车头为 0°",12,GOLD,false);
        travel=label("摇杆回中",16,INK,true);
        travel.setGravity(Gravity.CENTER);
        travel.setBackground(new Glass(getResources().getDisplayMetrics().density,19,PLATE));
        fit(travel,1,16);
        addPad(deck,movement,"八向移动",ACCENT,moveHint,null,null);

        LinearLayout center=new LinearLayout(this){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                arrangeConsole(MeasureSpec.getSize(heightSpec));
                super.onMeasure(widthSpec,heightSpec);
            }
        };
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        int panelWidth=Math.max(180,Math.min(260,Math.round(width*0.30f)));
        deck.addView(center,new LinearLayout.LayoutParams(dp(panelWidth),-1));
        speedTop=new View(this);
        center.addView(speedTop,new LinearLayout.LayoutParams(-1,0,1));
        map=new MatchMap(this,true);
        map.setVisibility(View.GONE);
        map.setOnClickListener(v->reviewMatch());
        center.addView(map,new LinearLayout.LayoutParams(-1,0,1));
        addSpeedControl(center);
        confirmed=label("",12,MUTED,false);
        confirmed.setGravity(Gravity.CENTER);
        fit(confirmed,1,13);
        confirmed.setFontFeatureSettings("tnum");
        center.addView(confirmed,margin(-1,22,0));
        speedBottom=new View(this);
        center.addView(speedBottom,new LinearLayout.LayoutParams(-1,0,1));
        lower=button("↓  落框",PANEL,ACCENT);
        raise=button("↑  抬框",PANEL,SKY);
        lower.setOnClickListener(v->moveLift(Wire.DOWN));
        raise.setOnClickListener(v->moveLift(Wire.UP));
        stop=button("■   急停",STOP,Color.WHITE);
        stop.setTypeface(Typeface.DEFAULT_BOLD);
        stop.setTextSize(18);
        stop.setContentDescription("急停");
        stop.setOnClickListener(v->{clearGesture();if(link!=null)link.offer(Wire.STOP,0,0,0,0,gestureEpoch);display(SystemClock.elapsedRealtime());});
        stop.setOnTouchListener((v,event)->{
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){v.setPressed(true);v.performClick();}
            else if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL)v.setPressed(false);
            return true;
        });
        center.addView(stop,margin(-1,48,4));
        aimTitle=addPad(deck,aim,"",SKY,headingValue,lower,raise);
        showMode();
        if(Build.VERSION.SDK_INT>=29)deck.addOnLayoutChangeListener(
            (v,l,t,r,b,ol,ot,or,ob)->excludePadEdges());
    }
    private boolean canChangeMatch(){
        return command==Wire.IDLE && !sticks.active() && (link==null ||
               (link.state()!=Wire.ARMED && link.state()!=Wire.ALIGNING));
    }
    private void reviewMatch(){
        if(match==null || !match.started() || !canChangeMatch())return;
        MatchMap large=new MatchMap(this,false);
        large.show(match);
        int size=Math.min(dp(360),Math.max(dp(100),deck.getHeight()-dp(90)));
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);content.setGravity(Gravity.CENTER);
        content.setBackgroundColor(BASE);content.setPadding(dp(18),dp(8),dp(18),dp(8));
        content.addView(label(match.spawn+" 号出发  ·  "+(match.zone==MatchTrack.RED?"红区":"蓝区")+
                              "  ·  车头 "+match.heading+"°",14,INK,true));
        content.addView(large,new LinearLayout.LayoutParams(size,size));
        content.addView(label("X "+Math.round(match.x)+"    Y "+Math.round(match.y)+
                              "    距起点 "+Math.round(match.offset())+" mm",14,ACCENT,true));
        content.addView(label("最后有效位置  ·  轻触返回",12,MUTED,false));
        Dialog review=new Dialog(this);
        review.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        review.setContentView(content);
        content.setOnClickListener(v->review.dismiss());
        raceDialog=review;
        review.show();
    }
    private void changeMatch(MatchTrack next){
        if(!canChangeMatch() || (link!=null && !link.setMatch(next!=null))){
            android.widget.Toast.makeText(this,"请先急停，设置未改变",android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        clearGesture();
        match=next;lastFix=null;
        boolean raceMode=match!=null;
        race.setText(raceMode?"赛场设置":"比赛模式");
        race.setTextColor(raceMode?GOLD:ACCENT);
        speedTop.setVisibility(raceMode?View.GONE:View.VISIBLE);
        speedBottom.setVisibility(raceMode?View.GONE:View.VISIBLE);
        map.show(match);map.setVisibility(raceMode?View.VISIBLE:View.GONE);
        controls.requestLayout();
        display(SystemClock.elapsedRealtime());
    }
    private void arrangeConsole(int height){
        ConsoleLayout sizes=new ConsoleLayout(height,getResources().getDisplayMetrics().density,match!=null);
        legend.getLayoutParams().height=sizes.legend;
        confirmed.getLayoutParams().height=sizes.feedback;
        for(int i=0;i<controls.getChildCount();i++)
            controls.getChildAt(i).getLayoutParams().height=sizes.row;
        sizeRow(controls,sizes.row,sizes.gap);
        sizeRow(stop,sizes.keys,sizes.gap);
    }
    private static void sizeRow(View v,int height,int margin){
        LinearLayout.LayoutParams params=(LinearLayout.LayoutParams)v.getLayoutParams();
        params.height=height;
        params.topMargin=margin;
    }
    private String matchStatus(String message,boolean armed,boolean fresh,long now){
        Wire.Fix point=link!=null?link.fix(now):null;
        if(point!=lastFix){
            match.observe(point);lastFix=point;map.invalidate();
        }
        if(link!=null && link.connected() && !fresh)
            return "等待比赛回信 · 需主板 ver29 或退出比赛";
        if(armed && point!=null){
            String warning=match.warning();
            if(!warning.isEmpty())return warning+(match.outside()?" · 请核对实车位置":" · 地图暂停");
            return match.spawn+" 号 · "+(match.zone==MatchTrack.RED?"红区":"蓝区")+
                    " · 车头 "+match.heading+"° · 距起点 "+Math.round(match.offset()/10)+" cm";
        }
        if(match.started() && (link==null || (fresh && link.state()==Wire.READY)))
            return (link==null?"已断开":"已停用")+" · 距起点 "+Math.round(match.offset())+" mm\n点地图回看 · 重启前回出生点";
        if(fresh && link.state()==Wire.READY)
            return match.spawn+" 号出生点 · 车头 "+match.initial+"° · 按车上中键启用";
        return message;
    }
    private void showMode(){
        setText(steering,rateMode?"连续转向 ⇄":"指定角度 ⇄");
        steering.setContentDescription(rateMode?"切换为指定角度":"切换为连续转向");
        setText(aimTitle,rateMode?"左右转向":"车头朝向");
        aim.setVisibility(rateMode?View.GONE:View.VISIBLE);
        turns.setVisibility(rateMode?View.VISIBLE:View.GONE);
        display(SystemClock.elapsedRealtime());
    }
    private void excludePadEdges(){
        if(Build.VERSION.SDK_INT<29)return;
        int[] pos=new int[2];
        movement.getLocationInWindow(pos);
        int mid=pos[1]+movement.getHeight()/2;
        int half=Math.min(dp(100),movement.getHeight()/2);
        int width=getWindow().getDecorView().getWidth(),edge=dp(32);
        if(width>2*edge && half>0)getWindow().setSystemGestureExclusionRects(java.util.Arrays.asList(
            new Rect(0,mid-half,edge,mid+half),new Rect(width-edge,mid-half,width,mid+half)));
    }
    private void addPair(LinearLayout center,Button first,Button second,int height){
        LinearLayout buttons=row();
        center.addView(buttons,margin(-1,height,4));
        for(Button b:new Button[]{first,second}){
            fit(b,1,14);
            b.setPadding(0,0,0,0);
            LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,-1,1);
            cell.setMargins(dp(2),0,dp(2),0);
            buttons.addView(b,cell);
        }
    }

    private TextView addPad(LinearLayout deck,StickView stick,String title,int color,TextView caption,
                            Button first,Button second){
        // A captured joystick stream remains on the pad, even when crossing
        // the key row. A new down in that row goes only to the button.
        LinearLayout side=new LinearLayout(this){
            @Override protected void onMeasure(int widthSpec,int heightSpec){
                ConsoleLayout sizes=new ConsoleLayout(MeasureSpec.getSize(heightSpec),
                        getResources().getDisplayMetrics().density,match!=null);
                sizeRow(stick==aim?(View)first.getParent():travel,sizes.keys,sizes.gap);
                super.onMeasure(widthSpec,heightSpec);
            }
        };
        side.setOrientation(LinearLayout.VERTICAL);
        side.setMotionEventSplittingEnabled(true);
        LinearLayout pad=new LinearLayout(this){
            @Override public boolean dispatchTouchEvent(MotionEvent event){
                if(stick==aim && rateMode)return super.dispatchTouchEvent(event);
                return stick.onPadTouch(event);
            }
        };
        pad.setOrientation(LinearLayout.VERTICAL);
        pad.setGravity(Gravity.CENTER_HORIZONTAL);
        pad.setPadding(0,dp(3),0,dp(3));
        pad.setBackground(new Glass(getResources().getDisplayMetrics().density,26,PLATE));
        LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,-1,1);
        cell.setMargins(dp(5),0,dp(5),0);
        deck.addView(side,cell);
        side.addView(pad,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout line=row();
        line.setBaselineAligned(false);
        line.setPadding(dp(10),0,dp(10),0);
        pad.addView(line,new LinearLayout.LayoutParams(-1,dp(24)));
        TextView header=label(title,15,color,true);
        header.setGravity(Gravity.CENTER);
        boolean narrow=getResources().getConfiguration().screenWidthDp<620;
        fit(header,1,narrow?12:15);
        line.addView(header,new LinearLayout.LayoutParams(0,-1,1));
        caption.setGravity(Gravity.CENTER);
        fit(caption,1,narrow?10:12);
        line.addView(caption,new LinearLayout.LayoutParams(0,-1,2));
        pad.addView(stick,new LinearLayout.LayoutParams(-1,0,1));
        if(stick==aim){
            turns=new LinearLayout(this){
                @Override public boolean dispatchTouchEvent(MotionEvent e){return steer(e);}
            };
            turns.setPadding(dp(7),dp(5),dp(7),dp(5));
            leftTurn=turnButton("左转");
            rightTurn=turnButton("右转");
            pad.addView(turns,new LinearLayout.LayoutParams(-1,0,1));
        }
        if(stick==movement){
            side.addView(travel,margin(-1,48,4));
            return header;
        }
        addPair(side,first,second,48);
        for(Button b:new Button[]{first,second}){
            fit(b,1,16);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)b.getLayoutParams();
            lp.setMargins(b==first?0:dp(4),0,b==first?dp(4):0,0);
        }
        return header;
    }
    private Button turnButton(String label){
        Button b=new Button(this){
            final android.graphics.Paint arrow=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
                super.onSizeChanged(w,h,oldW,oldH);
                setPadding(0,Math.min(dp(48),h/3),0,0);
            }
            @Override protected void onDraw(android.graphics.Canvas c){
                super.onDraw(c);
                float x=getWidth()*.5f,y=getHeight()*.5f-getPaddingTop()*.50f;
                float length=Math.min(dp(17),Math.min(getWidth()*.19f,getHeight()*.115f));
                arrow.setColor(INK);arrow.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                arrow.setStrokeWidth(dp(3));
                c.save();
                c.translate(x,y);
                if(this==rightTurn)c.scale(-1,1);
                c.drawLine(-length,0,length,0,arrow);
                c.drawLine(-length,0,-length*.24f,-length*.76f,arrow);
                c.drawLine(-length,0,-length*.24f,length*.76f,arrow);
                c.restore();
            }
        };
        b.setText(label);b.setTextColor(INK);
        b.setMinWidth(0);b.setMinimumWidth(0);
        buttonFace(b,0x4446576a);
        b.setContentDescription("按住"+label+"，满推，松开锁定朝向");
        b.setClickable(true);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(0,0,0,0);
        fit(b,1,19);
        LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,-1,1);
        cell.setMargins(dp(4),0,dp(4),0);
        turns.addView(b,cell);
        return b;
    }
    private boolean inside(Button b,float x,float y){
        return x>=b.getLeft() && x<b.getRight() && y>=b.getTop() && y<b.getBottom();
    }
    private void resetTurns(){
        turnKeys.reset();
        leftTurn.setPressed(false);
        rightTurn.setPressed(false);
    }
    // Android splits events at deck level. Only the two turn keys share this stream.
    private boolean steer(MotionEvent e){
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            float x=e.getX(),y=e.getY();
            Button b=inside(leftTurn,x,y)?leftTurn:inside(rightTurn,x,y)?rightTurn:null;
            if(b==null || !b.isEnabled() ||
                    !turnKeys.down(e.getPointerId(0),b==leftTurn?TurnKeys.LEFT:TurnKeys.RIGHT))return false;
            if(!beginStick(true)){turnKeys.reset();return false;}
            moveStick(true,turnKeys.value(),0);
            b.drawableHotspotChanged(x-b.getLeft(),y-b.getTop());
            b.setPressed(true);
        }else if(turnKeys.held()){
            int index=e.findPointerIndex(turnKeys.owner());
            Button b=turnKeys.value()<0?leftTurn:rightTurn;
            boolean cancel=action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_UP
                    || action==MotionEvent.ACTION_POINTER_DOWN || action==MotionEvent.ACTION_POINTER_UP;
            if(turnKeys.ends(index<0?-1:e.getPointerId(index),
                    index>=0 && inside(b,e.getX(index),e.getY(index)),cancel)){
                resetTurns();
                releaseStick(true);
            }
        }
        return true;
    }
    private void addSpeedControl(LinearLayout content){
        legend=row();
        TextView title=label("满推设定",14,MUTED,true);
        fit(title,1,14);title.setGravity(Gravity.CENTER_VERTICAL);
        legend.setBaselineAligned(false);
        legend.addView(title,new LinearLayout.LayoutParams(0,-1,2));
        speed=label("",21,ACCENT,true);
        speed.setFontFeatureSettings("tnum");
        speed.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        fit(speed,1,21);
        legend.addView(speed,new LinearLayout.LayoutParams(0,-1,3));
        content.addView(legend,margin(-1,-2,0));
        controls=row();
        slower=button("−",PANEL,INK);
        faster=button("+",PANEL,INK);
        slower.setContentDescription("减 1 转每分钟");
        faster.setContentDescription("加 1 转每分钟");
        slower.setOnClickListener(v->setSpeed(requestedRpm-1,true));
        faster.setOnClickListener(v->setSpeed(requestedRpm+1,true));
        slider=new SeekBar(this);
        slider.setPadding(dp(12),0,dp(12),0);
        slider.setContentDescription("满推转速");
        slider.setMax(SLIDER_STEPS);
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(LINE));
        slider.setProgressTintList(ColorStateList.valueOf(ACCENT));
        slider.setThumbTintList(ColorStateList.valueOf(ACCENT));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int position,boolean fromUser){
                if(!fromUser)return;
                // Give fine low-speed adjustments more of the available drag distance.
                double fraction=position/(double)SLIDER_STEPS;
                setSpeed(1+(int)Math.round((ceiling-1)*fraction*fraction),false);
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){setSpeed(requestedRpm,true);}
        });
        controls.addView(slower,new LinearLayout.LayoutParams(dp(48),dp(44)));
        controls.addView(slider,new LinearLayout.LayoutParams(0,dp(48),1));
        controls.addView(faster,new LinearLayout.LayoutParams(dp(48),dp(44)));
        content.addView(controls,margin(-1,-2,4));
        setSpeed(getPreferences(MODE_PRIVATE).getInt("rpm",Wire.DEFAULT_RPM),true);
    }
    private void setSpeed(int rpm,boolean commit){
        requestedRpm=Math.max(1,Math.min(ceiling,rpm));
        setText(speed,requestedRpm+" rpm");
        if(link!=null)link.setRpm(requestedRpm);
        slower.setAlpha(requestedRpm>1?1f:.45f);
        faster.setAlpha(requestedRpm<ceiling?1f:.45f);
        slower.setEnabled(requestedRpm>1);
        faster.setEnabled(requestedRpm<ceiling);
        if(commit){
            double fraction=(requestedRpm-1.0)/Math.max(1,ceiling-1);
            slider.setProgress((int)Math.round(Math.sqrt(fraction)*SLIDER_STEPS));
            getPreferences(MODE_PRIVATE).edit().putInt("rpm",requestedRpm).apply();
        }
    }
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private LinearLayout.LayoutParams margin(int width,int height,int top){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(width<0?width:dp(width),height<0?height:dp(height));
        p.topMargin=dp(top);return p;
    }
    private LinearLayout row(){
        LinearLayout v=new LinearLayout(this);v.setGravity(Gravity.CENTER_VERTICAL);return v;
    }
    private TextView label(String text,int size,int color,boolean bold){
        TextView v=new TextView(this);v.setText(text);v.setTextSize(size);v.setTextColor(color);
        if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return v;
    }
    private Button button(String title,int fill,int color){
        Button b=new Button(this);b.setText(title);b.setTextSize(16);b.setAllCaps(false);b.setTextColor(color);
        b.setPadding(dp(12),0,dp(12),0);b.setMinWidth(0);b.setMinimumWidth(0);
        buttonFace(b,fill);return b;
    }
    private void selectOrDisconnect(){
        if(link!=null){disconnect("已断开。");return;}
        picker.show();
    }
    @Override public void onRequestPermissionsResult(int code,String[] perms,int[] results){
        super.onRequestPermissionsResult(code,perms,results);
        picker.permissionResult(code);
    }
    private void attach(BluetoothDevice device,boolean ble){
        if(!foreground || link!=null)return;
        clearGesture();
        // A v1.3 single-turn pair may describe the old mounting.
        try{liftKey="lift.arc."+device.getAddress();}
        catch(SecurityException ex){idleText="请允许附近设备权限。";display(SystemClock.elapsedRealtime());return;}
        down=getPreferences(MODE_PRIVATE).getInt(liftKey+".down",Wire.DEFAULT_DOWN);
        up=getPreferences(MODE_PRIVATE).getInt(liftKey+".up",Wire.DEFAULT_UP);
        Radio radio=ble?new BleUart(this,device):new ClassicUart(device);
        RemoteLink next=new RemoteLink(radio,SystemClock::elapsedRealtime,(ended,msg)->main.post(()->{
            if(link==ended){link=null;idleText=msg;clearGesture();display(SystemClock.elapsedRealtime());}
        }));
        next.setMatch(match!=null);
        next.setRpm(requestedRpm);
        link=next;next.start();display(SystemClock.elapsedRealtime());
    }
    private void moveLift(int action){
        if(foreground && hasWindowFocus() && link!=null)link.lift(action,down,up);
    }

    private boolean canSetup(){
        if(link==null || !link.feedbackFresh(SystemClock.elapsedRealtime()))return false;
        int state=link.state();
        return state==Wire.READY || state==Wire.DETECTING;
    }

    private void saveLift(int downValue,int upValue){
        if(!canSetup())return;
        down=downValue;
        up=upValue;
        getPreferences(MODE_PRIVATE).edit().putInt(liftKey+".down",down)
                .putInt(liftKey+".up",up).apply();
    }

    private void teachLift(){
        if(!canSetup())return;
        taughtDown=down;
        taughtUp=up;
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16),dp(6),dp(16),0);
        teachInfo=label("",14,ACCENT,false);
        panel.addView(teachInfo);
        recordDown=button("记下落框位",PANEL,INK);
        recordUp=button("记下抬框位",PANEL,INK);
        recordDown.setOnClickListener(v->{if(canSetup() && link.liftStatus()==Wire.FREE)taughtDown=link.position();});
        recordUp.setOnClickListener(v->{if(canSetup() && link.liftStatus()==Wire.FREE)taughtUp=link.position();});
        addPair(panel,recordDown,recordUp,40);
        Button preset=button("使用预设  ·  抬 3712 → 落 667",PANEL,ACCENT);
        preset.setTextSize(14);
        preset.setOnClickListener(v->{
            taughtDown=Wire.DEFAULT_DOWN;
            taughtUp=Wire.DEFAULT_UP;
            updateTeaching();
        });
        panel.addView(preset,margin(-1,38,4));
        teaching=new AlertDialog.Builder(this).setTitle("前框设置 · ID 3")
            .setView(panel).setNegativeButton("取消",null)
            .setNeutralButton("清空设置",(d,i)->saveLift(-1,-1))
            .setPositiveButton("保存",(d,i)->{
                if(Wire.validLift(taughtDown,taughtUp))saveLift(taughtDown,taughtUp);
            }).create();
        teaching.setOnDismissListener(d->teaching=null);
        teaching.show();
        updateTeaching();
    }

    private void updateTeaching(){
        if(teaching==null)return;
        if(!canSetup()){
            teaching.dismiss();
            return;
        }
        int state=link.liftStatus();
        boolean free=state==Wire.FREE;
        recordDown.setEnabled(free);
        recordUp.setEnabled(free);
        recordDown.setAlpha(free?1f:.45f);
        recordUp.setAlpha(free?1f:.45f);
        boolean valid=Wire.validLift(taughtDown,taughtUp);
        String current=state>=Wire.FREE && state<=Wire.AT_UP?"当前 "+link.position():LIFT_STATES[state];
        String note=current+"    抬框 "+(taughtUp<0?"—":taughtUp)
                   +"    落框 "+(taughtDown<0?"—":taughtDown);
        if(valid){
            int travel=Wire.liftTravel(taughtUp,taughtDown);
            note+="\n落框"+(travel>0?"递增":"递减")+" "+Math.abs(travel)+" 格";
            if(Math.abs(taughtDown-taughtUp)>2048)note+=" · 跨零";
        }else note+="\n请记录两个位置，间距至少 32 格";
        setText(teachInfo,note);
        teaching.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(valid);
    }

    private void disconnect(String message){
        clearGesture();RemoteLink old=link;link=null;if(old!=null)old.close();
        idleText=message;display(SystemClock.elapsedRealtime());
    }
    private boolean begin(int mode){
        if(!foreground || !hasWindowFocus() || link==null || command!=Wire.IDLE || !link.canDrive(SystemClock.elapsedRealtime()))return false;
        gestureEpoch=link.epoch();command=mode;return true;
    }
    public boolean beginStick(boolean aiming){
        if(!sticks.active()){
            if(!begin(rateMode?Wire.RATE:Wire.DRIVE))return false;
        }else if(link==null || gestureEpoch!=link.epoch() || !link.canDrive(SystemClock.elapsedRealtime())){
            releaseCommand();
            return false;
        }
        deck.requestDisallowInterceptTouchEvent(true);
        sticks.begin(aiming);
        return true;
    }
    public void moveStick(boolean aiming,float x,float y){
        sticks.move(aiming,x,y);
        if(!aiming)movement.snapped(sticks.x,sticks.y);
        if(link!=null && sticks.active())sendControls();
    }
    public void releaseStick(boolean aiming){
        sticks.release(aiming);
        if(sticks.active())sendControls();
        else releaseCommand();
    }
    private void sendControls(){
        link.offer(command,sticks.x,sticks.y,sticks.aimX,sticks.aimY,gestureEpoch);
    }
    private void releaseCommand(){clearGesture();if(link!=null)link.releaseControls();}
    private void clearGesture(){
        command=Wire.IDLE;
        sticks.clear();
        deck.requestDisallowInterceptTouchEvent(false);
        movement.release();
        aim.release();
        resetTurns();
    }
    private static final String[] LIFT_STATES={"离线","就绪","保持","动作中","已落下","已抬起",
        "报警","超范围","动作异常","ID 冲突"};
    private static final String[] STATES={"等待主板接收手机指令。","主板正在识别舵轮和陀螺仪。",
        "车已就绪。摇杆回中，在车上按中键启用。","舵轮正在对准，请稍候。","已启用，可以操控。","舵轮保护已触发。请查看车上状态，按中键重试。"};
    private void display(long now){
        boolean armed=link!=null && link.canDrive(now);
        String message=link==null?idleText:!link.connected()?(link.ble()?"正在连接 HC-08 并开启回信…":"正在连接 HC-04…"):
                link.legacy()?"请更新主板至 ver23。":
                !link.feedbackFresh(now)?"蓝牙已连，等待 UART10 主板应答…":STATES[link.state()];
        if(armed)message=link.ble()?"HC-08 已启用  ·  回信 "+link.latency()+" ms":"HC-04 已启用";
        else if(link!=null && link.feedbackFresh(now) && link.state()==Wire.ARMED)
            message="操控已锁定 · 等待主板确认";
        steering.setEnabled(command==Wire.IDLE);
        steering.setAlpha(command==Wire.IDLE?1f:.55f);
        setText(connect,link==null?"连接蓝牙":"断开");
        boolean fresh=link!=null && link.feedbackFresh(now);
        int limit=fresh?link.ceiling():0;
        if(limit>0 && limit!=ceiling){
            ceiling=limit;
            setSpeed(requestedRpm,true);
        }
        int accepted=fresh?link.rpm():0;
        int state=fresh?link.liftStatus():0;
        boolean calibrated=Wire.validLift(down,up);
        boolean usable=state>=Wire.FREE && state<=Wire.AT_UP;
        String liftText=LIFT_STATES[state];
        if(usable && !calibrated)liftText=state==Wire.FREE?"待标定":"带力待标定";
        else if(usable && state!=Wire.MOVING){
            int position=link.position();
            if(Math.abs(Wire.liftTravel(position,down))<=12)liftText="已落下";
            else if(Math.abs(Wire.liftTravel(position,up))<=12)liftText="已抬起";
        }
        String reply=accepted>0?String.valueOf(accepted):"—";
        setText(confirmed,"主板 "+reply+" rpm  ·  前框"+liftText);
        confirmed.setTextColor(state>Wire.AT_UP?ALERT:MUTED);
        boolean ready=armed && usable && calibrated;
        lower.setEnabled(ready);
        raise.setEnabled(ready);
        lower.setAlpha(ready?1f:.48f);
        raise.setAlpha(ready?1f:.48f);
        boolean setup=canSetup();
        if(setup && !calibrated)message="请在「前框设置」使用预设或重新记录位置。";
        if(match!=null){
            message=matchStatus(message,armed,fresh,now);
            map.setClickable(match.started() && canChangeMatch());
        }
        if(raceDialog!=null && (!raceDialog.isShowing() || !canChangeMatch())){
            raceDialog.dismiss();raceDialog=null;
        }
        boolean fault=fresh && link.state()==Wire.FAULT;
        boolean warning=match!=null && !match.warning().isEmpty();
        int tone=fault?ALERT:warning?GOLD:armed?ACCENT:link==null?MUTED:GOLD;
        if(tone!=statusTone){
            statusTone=tone;
            status.setTextColor(tone);
            status.setBackground(new Glass(getResources().getDisplayMetrics().density,19,
                    fault?0xb370353d:0x7a19212d));
        }
        setText(status,message);
        liftSetup.setVisibility(link!=null?View.VISIBLE:View.GONE);
        updates.enabled(foreground && link==null);
        liftSetup.setEnabled(setup);
        liftSetup.setAlpha(setup?1f:.50f);
        updateTeaching();
        movement.available(armed);
        aim.available(armed);
        leftTurn.setEnabled(armed);rightTurn.setEnabled(armed);
        turns.setAlpha(armed?1f:.58f);
        int angle=armed?link.heading():-1;
        aim.heading(angle);
        setText(headingValue,rateMode?(armed?"车头 "+angle+"° · 满推":"按住满推 · 松开锁向"):
                armed?"当前车头  "+angle+"°":"启用时的车头为 0°");
        setText(travel,!armed?"八向移动 · 未启用":sticks.active()?sticks.direction():"已启用 · 松手仍可能回正");
        boolean online=link!=null && link.connected();stop.setEnabled(online);stop.setAlpha(online?1f:.60f);
    }
    private static void setText(TextView v,String value){if(!value.contentEquals(v.getText()))v.setText(value);}
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        // A whole-window cancel must not briefly send a one-handed setpoint.
        if(event.getActionMasked()==MotionEvent.ACTION_CANCEL && command!=Wire.IDLE)releaseCommand();
        return super.dispatchTouchEvent(event);
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(!focus && screen!=null)screen.clearLight();
        if(!focus && link!=null){
            link.cancelLift();
            if(command!=Wire.IDLE)releaseCommand();
        }
    }
    @Override protected void onResume(){super.onResume();foreground=true;main.removeCallbacks(pulse);main.post(pulse);}
    @Override protected void onPause(){
        if(raceDialog!=null){raceDialog.dismiss();raceDialog=null;}
        screen.clearLight();
        foreground=false;picker.dismiss();updates.enabled(false);main.removeCallbacks(pulse);if(link!=null)disconnect("遥控已断开。请重新连接。");
        super.onPause();
    }
}
