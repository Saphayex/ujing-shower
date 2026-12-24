package com.dot.ujingshower.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Thin view helpers only. A future frontend can replace this class without changing state logic. */
public final class SimpleUi {
    private final Context context;
    // C "ticket" scheme palette, light/dark per system night mode.
    public final boolean dark;
    public final int bg, paper, ink, subtle, teal, tealPale, blue, bluePale, yellow, yellowPale, outline, onAccent;
    public SimpleUi(Context c) {
        context=c;
        dark=(c.getResources().getConfiguration().uiMode
            & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
            ==android.content.res.Configuration.UI_MODE_NIGHT_YES;
        bg=dark?0xff0d1513:0xffd9e8e1;
        paper=dark?0xff1d2b27:0xffffffff;
        ink=dark?0xffe4f2ec:0xff123b32;
        subtle=dark?0xffa9c4ba:0xff48665d;
        teal=dark?0xff8fd5bc:0xff146b54;
        tealPale=dark?0xff24423a:0xffd9e8e1;
        blue=teal; bluePale=tealPale;
        yellow=dark?0xffe8c87a:0xff714c04;
        yellowPale=dark?0xff3a3220:0xfffff1cf;
        outline=dark?0xff4c665e:0xff9dbbb0;
        onAccent=dark?0xff06372a:0xffffffff;
    }
    public int dp(int x) { return Math.round(x*context.getResources().getDisplayMetrics().density); }
    public GradientDrawable shape(int fill,int radius) {
        GradientDrawable g=new GradientDrawable(); g.setColor(fill); g.setCornerRadius(dp(radius)); return g;
    }
    public TextView text(CharSequence s,int sp,int color,boolean bold) {
        TextView v=new TextView(context); v.setText(s); v.setTextSize(sp);
        v.setTextColor(color); v.setIncludeFontPadding(true);
        v.setTypeface(bold?Typeface.create(Typeface.SERIF,Typeface.BOLD):Typeface.SERIF);
        return v;
    }
    public LinearLayout vertical() {
        LinearLayout v=new LinearLayout(context); v.setOrientation(LinearLayout.VERTICAL); return v;
    }
    public LinearLayout row() {
        LinearLayout v=new LinearLayout(context); v.setOrientation(LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL); return v;
    }
    public void add(LinearLayout parent,View child,int top) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.topMargin=dp(top); parent.addView(child,p);
    }
    public void flex(LinearLayout parent,View child,int left) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1f);
        p.leftMargin=dp(left); parent.addView(child,p);
    }
    public GradientDrawable gradient(int from,int to,int radius) {
        GradientDrawable g=new GradientDrawable(
            GradientDrawable.Orientation.TL_BR,new int[]{from,to});
        g.setCornerRadius(dp(radius)); return g;
    }
    public LinearLayout card(LinearLayout root) {
        LinearLayout card=vertical(); card.setPadding(dp(20),dp(16),dp(20),dp(17));
        GradientDrawable bgShape=shape(paper,24);
        bgShape.setStroke(dp(1),outline);
        card.setBackground(bgShape);
        add(root,card,12); return card;
    }
    public Button button(String s,boolean primary,View.OnClickListener action) {
        Button b=new Button(context); b.setAllCaps(false); b.setText(s); b.setTextSize(15);
        b.setMinHeight(dp(52)); b.setMinimumHeight(dp(52)); b.setGravity(Gravity.CENTER);
        b.setPadding(dp(9),dp(7),dp(9),dp(7));
        b.setTextColor(primary?onAccent:ink); b.setTypeface(Typeface.create(Typeface.SERIF,Typeface.BOLD)); b.setTextSize(17); b.setBackgroundTintList(null);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(primary?0x33ffffff:0x220d675f),
            primary?shape(teal,14):outlineShape(),null));
        b.setOnClickListener(action); return b;
    }
    public GradientDrawable outlineShape() {
        GradientDrawable g=shape(0x00000000,14); g.setStroke(dp(1)+1,outline); return g;
    }
    public TextView pill(String s,int fill,int color) {
        TextView v=text(s,13,color,true); v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(dp(12),dp(5),dp(12),dp(5)); v.setBackground(shape(fill,999));
        return v;
    }
}
