package cn.h723.remote;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.widget.Button;
import android.widget.TextView;

final class ConsoleStyle {
    static final int INK=0xfffcfdff, MUTED=0xffe0e4eb, ACCENT=0xffebf5fa, SKY=0xffe7edfa,
            BASE=0xff232a34, PANEL=0x82323a47, LINE=0x58e3ebf6, GOLD=0xfff6e7cd, ALERT=0xffffc7c4,
            STOP=0xd890444c, PLATE=0x691c232f;

    static void buttonFace(Button button,int fill){
        float d=button.getResources().getDisplayMetrics().density;
        Glass face=new Glass(d,19,fill);
        GradientDrawable mask=new GradientDrawable();
        mask.setCornerRadius(19*d);
        mask.setColor(0xffffffff);
        button.setStateListAnimator(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40ffffff),face,mask));
    }
    static void fit(TextView view,int lines,int size){
        view.setIncludeFontPadding(false);
        view.setMaxLines(lines);
        view.setTextSize(size);
        if(Build.VERSION.SDK_INT>=26)
            view.setAutoSizeTextTypeUniformWithConfiguration(10,Math.max(11,
                    Math.round(size*view.getResources().getConfiguration().fontScale)),1,TypedValue.COMPLEX_UNIT_DIP);
    }
}
