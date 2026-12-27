package com.dot.ujingshower.ui;

import android.content.Context;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

/**
 * Native presentation only. The host decides which phase is legitimately available; this view
 * cannot turn on authentication, mint a challenge, construct a token or contact any server.
 */
public final class SignInPanel {
    public interface Actions {
        void requestSms(String number,boolean voice);
        
        void verifyCode(String otp);
        void forgetSession();
    }
    private final Context ctx;
    private final SimpleUi ui;
    public SignInPanel(Context ctx,SimpleUi ui){this.ctx=ctx;this.ui=ui;}

    /** note must be locally authored, suitable for public UI. Never pass server bodies or tokens. */
    public void show(LinearLayout parent,LoginPresentation.Screen phase,String note,Actions actions){
        LinearLayout card=ui.card(parent);
        boolean blocked=phase==LoginPresentation.Screen.BLOCKED, signedIn=phase==LoginPresentation.Screen.SIGNED_IN;
        String badge=blocked?"真实服务 · 未接通":signedIn?"真实服务 · 已登录":"真实服务 · 独立登录";
        card.addView(ui.pill(badge,signedIn?ui.tealPale:ui.yellowPale,signedIn?ui.teal:ui.yellow),
                new LinearLayout.LayoutParams(-2,-2));
        ui.add(card,ui.text(signedIn?"账号已验证":"登录你的 U净 账号",24,ui.ink,true),12);
        if(note!=null&&!note.isEmpty()){
            android.widget.TextView status=ui.text(note,15,ui.subtle,false);
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); ui.add(card,status,9);
        }
        switch(phase){
        case BLOCKED:
            disabled(card,"独立登录暂不可用"); break;
        case PHONE:
            ui.add(card,ui.text("本人手机号",14,ui.ink,true),12);
            final EditText number=field("请输入用于 U净 登录的手机号",11,false);ui.add(card,number,3);
            ui.add(card,ui.button("获取短信验证码",true,v->{
                String n=number.getText().toString().trim();
                if(!n.matches("1[0-9]{10}")){number.setError("请输入有效的 11 位手机号");number.requestFocus();return;}
                actions.requestSms(n,false);
            }),8);
            ui.add(card,ui.button("收不到短信？用语音验证码",false,v->{
                String n=number.getText().toString().trim();
                if(!n.matches("1[0-9]{10}")){number.setError("请输入有效的 11 位手机号");number.requestFocus();return;}
                actions.requestSms(n,true);
            }),6); break;
        case CHALLENGE:
            disabled(card,"等待官方安全验证");break;
        case CODE:
            ui.add(card,ui.text("短信验证码",14,ui.ink,true),12);
            final EditText otp=field("请输入本次登录收到的验证码",8,true);ui.add(card,otp,3);
            ui.add(card,ui.button("验证并登录",true,v->{
                String c=otp.getText().toString();
                if(!c.matches("[0-9]{4,8}")){otp.setError("请输入短信中的 4–8 位数字验证码");otp.requestFocus();return;}
                otp.getText().clear();actions.verifyCode(c);
            }),8);break;
        case SENDING: disabled(card,"正在提交请求…");break;
        case CHECKING: disabled(card,"正在验证…");break;
        case RETRY_LATER: disabled(card,"请稍后再试");break;
        case UNKNOWN_RESULT: disabled(card,"提交结果未知，未自动重试");break;
        case SIGNED_IN: break;
        }
        if(!blocked&&phase!=LoginPresentation.Screen.PHONE&&phase!=LoginPresentation.Screen.SENDING&&phase!=LoginPresentation.Screen.CHECKING)
            ui.add(card,ui.button(signedIn?"退出登录":"结束此次登录",false,v->actions.forgetSession()),8);
    }
    private void disabled(LinearLayout p,String label){
        Button b=ui.button(label,false,v->{});b.setEnabled(false);b.setAlpha(.70f);ui.add(p,b,12);
    }
    private EditText field(String label,int max,boolean code){
        EditText e=new EditText(ctx);e.setSaveEnabled(false);e.setSaveFromParentEnabled(false);
        e.setSingleLine(true);e.setHint(label);e.setTextSize(17);e.setMinHeight(ui.dp(50));
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        // API 30+ only; minSdk 29 hosts skip content-capture opt-out.
        if (android.os.Build.VERSION.SDK_INT >= 30)
            e.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        e.setInputType(code?InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD:InputType.TYPE_CLASS_PHONE);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        e.setTypeface(Typeface.DEFAULT);return e;
    }
}
