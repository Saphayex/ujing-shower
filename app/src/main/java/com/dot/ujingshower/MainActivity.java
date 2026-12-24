package com.dot.ujingshower;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Typeface;
import android.view.View;
import android.view.WindowManager;
import android.os.SystemClock;
import com.dot.ujingshower.ui.ShowerViewPolicy;
import android.widget.*;
import com.dot.ujingshower.backend.NativeLogin;
import com.dot.ujingshower.backend.CommunityShowerGateway;
import com.dot.ujingshower.backend.ShowerController;
import com.dot.ujingshower.ui.SignInPanel;
import com.dot.ujingshower.ui.SessionStore;
import com.dot.ujingshower.ui.OpGate;
import com.dot.ujingshower.ui.LoginPresentation;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.dot.ujingshower.backend.ShowerSnapshot;
import com.dot.ujingshower.ui.SimpleUi;
import java.util.Date;
import java.util.Locale;

/**
 * Native Android shell. Real sign-in follows the SchedR community-client scheme
 */
public final class MainActivity extends Activity {
    private final Handler clock=new Handler(Looper.getMainLooper());
    private Sessions sessions;
    private NativeLogin login;
    private NativeLogin.Stage loginStage;
    private final ExecutorService signInWorker=Executors.newSingleThreadExecutor();
    private boolean loginBusy=false, verifying=false, resultUnknown=false, disposed=false;
    private int loginEpoch=0;
    private ShowerSnapshot realState;
    private boolean realBusy=false, realRevealed=false, expiredUi=false, expiryUnverified=false;
    private android.app.Dialog realDialog;
    private TextView realNumber;
    private long lastRealReadElapsed=-1L;
    private int realHours=1;
    private SimpleUi ui;
    private ScrollView scroll;
    private LinearLayout content;
    private TextView countdown;
    private boolean resumed=false;
    private String notice="";
    private static final class Sessions {
        final NativeLogin login;
        int confirmedHours=1;
        final ShowerViewPolicy.ExpiryGate expiryGate=new ShowerViewPolicy.ExpiryGate();
        final CommunityShowerGateway gateway;
        final ShowerController real;
        Sessions(android.content.Context ctx){
            login=NativeLogin.production(Build.BRAND,Build.MODEL);
            SessionStore store=new SessionStore(ctx);
            String[] saved=store.load();
            if(saved!=null){
                long cutoff=0,sid=-1;
                try{cutoff=Long.parseLong(saved[1]);}catch(NumberFormatException ignored){}
                if(saved.length>4)try{sid=Long.parseLong(saved[4]);}catch(NumberFormatException ignored){}
                if(!login.restore(saved[0],cutoff,saved[2],saved[3],sid))store.clear();
            }
            gateway=CommunityShowerGateway.production(login,Build.BRAND,Build.MODEL);
            String remembered=ctx.getSharedPreferences("view_preferences",MODE_PRIVATE)
                .getString("shower_store_id","");
            if(remembered!=null&&!remembered.isEmpty())gateway.selectStore(remembered);
            real=ShowerController.real(gateway);
        }
    }

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        // Account, verification and shower screens must not appear in screenshots or recents.
        if(Build.VERSION.SDK_INT>=33)setRecentsScreenshotEnabled(false);
        Object retained=getLastNonConfigurationInstance();
        sessions=retained instanceof Sessions?(Sessions)retained:new Sessions(this);
        ui=new SimpleUi(this);
        login=sessions.login;loginStage=login.state();
        getWindow().setStatusBarColor(ui.bg);
        getWindow().setNavigationBarColor(ui.bg);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                |View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        render(true);
    }

    @Override public Object onRetainNonConfigurationInstance() { return sessions; }
    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
    }
    @Override protected void onResume() {
        super.onResume(); resumed=true;
        if(!loginBusy){
            NativeLogin.Stage latest=login.state();
            if(loginStage==NativeLogin.Stage.AUTHENTICATED&&latest!=loginStage){
                maskRealCode();expiryUnverified=false;realState=null;sessions.expiryGate.reset();lastRealReadElapsed=-1L;
            }
            loginStage=latest;
        }
        readOnForegroundIfNeeded();
        restartClock();
    }
    @Override protected void onPause() {
        resumed=false; maskRealCode();
        if(realDialog!=null){realDialog.dismiss();realDialog=null;}
        clock.removeCallbacks(tick); super.onPause();
    }
    @Override protected void onDestroy() {
        resumed=false; disposed=true; loginEpoch++;
        if(!loginBusy && login!=null && !isChangingConfigurations())login.reset();
        signInWorker.shutdownNow(); clock.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
    private void render(boolean resetScroll) {
        int y=(!resetScroll&&scroll!=null)?scroll.getScrollY():0;
        countdown=null;
        realNumber=null; expiredUi=false;
        scroll=new ScrollView(this); scroll.setBackgroundColor(ui.bg); scroll.setFillViewport(true);
        if(Build.VERSION.SDK_INT>=35) {
            scroll.setOnApplyWindowInsetsListener((v,w)->{
                android.graphics.Insets bars=w.getInsets(android.view.WindowInsets.Type.systemBars()
                    |android.view.WindowInsets.Type.displayCutout());
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom);
                return w;
            });
        }
        content=ui.vertical(); content.setPadding(ui.dp(20),ui.dp(14),ui.dp(20),ui.dp(16));
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        LinearLayout root=ui.vertical(); root.setBackgroundColor(ui.bg);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        bottomBar=ui.vertical();
        bottomBar.setPadding(ui.dp(20),ui.dp(8),ui.dp(20),ui.dp(20));
        bottomBar.setBackgroundColor(ui.bg);
        root.addView(bottomBar,new LinearLayout.LayoutParams(-1,-2));
        setContentView(root);
        if(Build.VERSION.SDK_INT>=35) scroll.requestApplyInsets();

        boolean showerPage=loginStage==NativeLogin.Stage.AUTHENTICATED&&!loginBusy;
        bottomBar.setVisibility(showerPage?View.VISIBLE:View.GONE);
        if(!showerPage){
        LinearLayout banner=ui.vertical();
        banner.setPadding(ui.dp(22),ui.dp(20),ui.dp(22),ui.dp(20));
        banner.setBackground(ui.gradient(0xff0b5563,0xff12907e,26));
        banner.setElevation(ui.dp(3));
        ui.add(content,banner,0);
        ui.add(banner,ui.text("西北农林科技大学 · 南校区",13,0xffbfe6da,true),0);
        ui.add(banner,ui.text("洗浴快捷",34,0xffffffff,true),6);
        ui.add(banner,ui.text("查空闲 · 一键激活 · 洗完取消",14,0xffdcf2ea,false),6);
        }
        renderOfficial();
        if(!notice.isEmpty()) {
            TextView n=ui.text(notice,14,ui.subtle,false);
            n.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); ui.add(content,n,10);
        }
        if(y>0) { final ScrollView current=scroll; current.post(()->current.scrollTo(0,y)); }
    }

    private void renderOfficial() {
        if(loginStage==NativeLogin.Stage.AUTHENTICATED&&!loginBusy){renderShower();return;}
        LoginPresentation page=LoginPresentation.of(loginStage,loginBusy,verifying,resultUnknown);
        new SignInPanel(this,ui).show(content,page.screen,page.reason,new SignInPanel.Actions(){
            public void requestSms(String number,boolean voice){submitAuth(false,number,voice);}
            public void verifyCode(String otp){submitAuth(true,otp);}
            public void forgetSession(){if(!loginBusy){new SessionStore(MainActivity.this).clear();ShowerWidgetProvider.invalidateSession(MainActivity.this);clearAuth();notice="";render(false);}}
        });
        LinearLayout guide=ui.card(content);
        ui.add(guide,ui.text("使用流程",18,ui.ink,true),0);
        ui.add(guide,ui.text("首次：登录自己的 U净 账号，选择常用浴室。",15,ui.ink,false),8);
        ui.add(guide,ui.text("日常：查看当前状态 → 主动点激活 → 查看用水码与失效时间。已经有效的码直接显示，不重复激活。",15,ui.ink,false),8);
    }
    private void clearAuth() {
        loginEpoch++; resultUnknown=false;maskRealCode();expiryUnverified=false;sessions.expiryGate.reset();
        realState=null;lastRealReadElapsed=-1L;
        login.reset(); loginStage=login.state();
    }
    private void submitAuth(boolean verify,String userInput){submitAuth(verify,userInput,false);}
    private void submitAuth(boolean verify,String userInput,boolean voice){
        if(disposed||loginBusy||resultUnknown||userInput==null)return;
        if((verify && loginStage!=NativeLogin.Stage.SMS_SENT)||(!verify && loginStage!=NativeLogin.Stage.IDLE))return;
        NativeLogin gateway=login;final int epoch=++loginEpoch;
        loginBusy=true;verifying=verify;render(false);
        signInWorker.execute(()->{
            NativeLogin.Stage result=null;
            try{result=verify?gateway.submitSms(userInput):gateway.requestSms(userInput,voice);}
            catch(RuntimeException ignored){/* no logging of SMS, phone or server response */}
            final NativeLogin.Stage next=result;
            runOnUiThread(()->{
                if(disposed||epoch!=loginEpoch){gateway.reset();return;}
                loginBusy=false;resultUnknown=(next==null);
                if(next!=null)loginStage=next;
                String err=gateway.lastError();
                if(next==NativeLogin.Stage.AUTHENTICATED){
                    new SessionStore(MainActivity.this).save(gateway.snapshotForStore());
                    notice="已登录"+(gateway.accountSummary().isEmpty()?"":"："+gateway.accountSummary());
                }else if(err!=null&&!err.isEmpty()){
                    notice=err;
                }else if(next==NativeLogin.Stage.SMS_SENT){
                    notice="验证码已发送，请查看短信。";
                }
                if(resumed){render(false);restartClock();}
                if(resumed&&next==NativeLogin.Stage.AUTHENTICATED)loadReal();
            });
        });
    }


    private void maskRealCode(){
        realRevealed=false;
        if(realNumber!=null)realNumber.setText(ShowerViewPolicy.MASK);
    }
    private void readOnForegroundIfNeeded(){
        if(!resumed||realBusy||loginStage!=NativeLogin.Stage.AUTHENTICATED)return;
        if(realState!=null && expired(realState)){
            if(sessions.expiryGate.take(realState.expiresAtMillis,System.currentTimeMillis()))loadReal();
            return;
        }
        if(lastRealReadElapsed<0 || SystemClock.elapsedRealtime()-lastRealReadElapsed
                >=ShowerViewPolicy.FOREGROUND_STALE_MS)loadReal();
    }
    private boolean expired(ShowerSnapshot r){
        return r!=null && r.phase==ShowerSnapshot.Phase.ACTIVE &&
                ShowerViewPolicy.due(r.expiresAtMillis,System.currentTimeMillis());
    }
    private boolean activePage(){
        return resumed&&!disposed&&!loginBusy&&!realBusy&&loginStage==NativeLogin.Stage.AUTHENTICATED;
    }
    private boolean stillDisplayed(ShowerSnapshot r,String store,int epoch){
        return activePage()&&r!=null&&realState==r&&epoch==loginEpoch
                &&java.util.Objects.equals(store,sessions.gateway.selectedStoreId());
    }

    // Bottom sheet matching the ticket style (serif, paper, accent buttons).
    private android.app.Dialog sheet(String title,String body){
        android.app.Dialog d=new android.app.Dialog(this,android.R.style.Theme_Translucent_NoTitleBar);
        LinearLayout root=ui.vertical();
        root.setBackgroundColor(0x99000000);
        root.setGravity(android.view.Gravity.BOTTOM);
        LinearLayout panel=ui.vertical();
        android.graphics.drawable.GradientDrawable bg=ui.shape(ui.paper,14);
        panel.setBackground(bg);
        panel.setPadding(ui.dp(24),ui.dp(24),ui.dp(24),ui.dp(28));
        ui.add(panel,ui.text(title,20,ui.ink,true),0);
        if(body!=null&&!body.isEmpty())ui.add(panel,ui.text(body,15,ui.subtle,false),12);
        root.addView(panel,new LinearLayout.LayoutParams(-1,-2));
        root.setOnClickListener(v->d.dismiss());
        panel.setOnClickListener(v->{}); panel.setTag("sheetPanel"); root.setTag(panel);
        d.setContentView(root);
        if(d.getWindow()!=null){
            d.getWindow().setLayout(-1,-1);
            d.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
        }
        d.setOnDismissListener(x->{if(realDialog==d)realDialog=null;});
        return d;
    }
    private LinearLayout sheetPanel(android.app.Dialog d){
        return (LinearLayout)d.getWindow().getDecorView().findViewWithTag("sheetPanel");
    }
    private void sheetButtons(android.app.Dialog d,String negative,String positive,Runnable onPositive){
        LinearLayout panel=sheetPanel(d);
        LinearLayout row=ui.row(); ui.add(panel,row,20);
        Button neg=ui.button(negative,false,v->d.dismiss()); neg.setMinHeight(ui.dp(52));
        ui.flex(row,neg,0);
        Button pos=ui.button(positive,true,v->{d.dismiss();onPositive.run();});
        pos.setMinHeight(ui.dp(52)); ui.flex(row,pos,10);
    }
    private void confirmReal(final ShowerSnapshot r,final boolean warning){
        if(!activePage()||realState!=r||r.phase!=(warning?ShowerSnapshot.Phase.LOW_BALANCE:ShowerSnapshot.Phase.READY))return;
        final int hours=warning?sessions.confirmedHours:realHours, epoch=loginEpoch;
        final String store=sessions.gateway.selectedStoreId();
        if(realDialog!=null&&realDialog.isShowing())return;
        android.app.Dialog d=sheet(warning?"小票不足，仍要继续？":"确认激活用水码？",
                ShowerViewPolicy.confirmation(r.room,hours,r.balanceFen,warning));
        sheetButtons(d,"返回，不提交",warning?"仍然继续":"确认激活",()->{
            if(!stillDisplayed(r,store,epoch)||hours!=(warning?sessions.confirmedHours:realHours))return;
            if(!warning)sessions.confirmedHours=hours;
            actReal(warning?CONTINUE:ACTIVATE,hours);
        });
        realDialog=d; d.show();
    }

    private void loadReal(){actReal(REFRESH);}
    private void actReal(int action){ actReal(action, realHours); }
    private void actReal(int action, final int boundHours){
        if(!activePage())return;
        if(!OpGate.tryAcquire())return;
        final long genAtStart=OpGate.generation(this);
        final String storeAtStart=sessions.gateway.selectedStoreId();
        if(action==REFRESH&&expired(realState))expiryUnverified=true;
        realBusy=true;lastRealReadElapsed=SystemClock.elapsedRealtime();render(false);
        final int hours=boundHours;
        signInWorker.execute(()->{
            ShowerSnapshot next;
            try{
                switch(action){
                    case ACTIVATE:next=sessions.real.activate(hours);break;
                    case CONTINUE:next=sessions.real.continueActivation();break;
                    case DISMISS:next=sessions.real.dismissWarning();break;
                    case CANCEL:next=sessions.real.cancel();break;
                    default:next=sessions.real.refresh();
                }
            }catch(RuntimeException e){
                next=null;
            }
            final ShowerSnapshot result=next;
            runOnUiThread(()->{
                OpGate.release();
                if(disposed)return;
                String storeNow=sessions.gateway.selectedStoreId();
                boolean storeChanged=storeAtStart!=null&&!storeAtStart.isEmpty()
                        &&!java.util.Objects.equals(storeAtStart,storeNow);
                if(genAtStart!=OpGate.generation(this)||storeChanged){
                    realBusy=false; return; // stale: logout / room switch during flight
                }
                realBusy=false;
                if(result==null || realState==null || !java.util.Objects.equals(realState.code,result.code)
                        || !java.util.Objects.equals(realState.site,result.site)
                        || !java.util.Objects.equals(realState.room,result.room))maskRealCode();
                realState=result;
                if(result!=null)lastRefreshText=android.text.format.DateFormat
                    .getTimeFormat(MainActivity.this).format(new Date());
                if(result!=null&&(result.phase==ShowerSnapshot.Phase.READY
                        ||result.phase==ShowerSnapshot.Phase.LOW_BALANCE
                        ||result.phase==ShowerSnapshot.Phase.ACTIVE&&!expired(result)))expiryUnverified=false;
                if(result==null)notice="状态未核实。请手动刷新，不会自动重复提交。";
                if(result!=null&&result.phase==ShowerSnapshot.Phase.UNKNOWN
                        &&login.state()!=NativeLogin.Stage.AUTHENTICATED){
                    loginStage=login.state();new SessionStore(this).clear();ShowerWidgetProvider.invalidateSession(this);realState=null;
                }
                if(login.state()==NativeLogin.Stage.AUTHENTICATED)
                    new SessionStore(this).save(login.snapshotForStore());
                String sid=sessions.gateway.selectedStoreId();
                if(sid!=null&&!sid.isEmpty())
                    getSharedPreferences("view_preferences",MODE_PRIVATE).edit()
                        .putString("shower_store_id",sid).apply();
                if(!disposed&&resumed){render(false);restartClock();}
            });
        });
    }
    private LinearLayout bottomBar;
    private void renderShower(){
        ShowerSnapshot r=realState;
        // Top bar: room selector + settings (logout lives there for now).
        LinearLayout top=ui.row(); ui.add(content,top,4);
        String roomName=r!=null&&!safe(r.room,"").isEmpty()?r.room:"选择浴室";
        TextView title=ui.text(roomName+" ▾",20,ui.ink,true);
        title.setOnClickListener(v->showRoomPicker());
        top.addView(title,new LinearLayout.LayoutParams(0,-2,1f));
        TextView settings=ui.text("设置",17,ui.teal,true);
        settings.setPadding(ui.dp(12),ui.dp(8),0,ui.dp(8));
        settings.setOnClickListener(v->{
            if(realBusy)return;
            boolean always=OpGate.alwaysShowCode(this);
            android.app.Dialog d=sheet("设置",
                    "账号："+login.accountSummary()+"\n版本：1.0.0\n\n始终显示用水码："+(always?"已开启":"已关闭")
                    +"\n开启后小组件用水码不再自动隐藏，任何能看到桌面的人都能看到用水码，请注意隐私风险。");
            LinearLayout panel=sheetPanel(d);
            Button toggle=ui.button(always?"关闭始终显示用水码":"开启始终显示用水码",false,tv->{
                OpGate.setAlwaysShowCode(this,!always);
                ShowerWidgetProvider.refreshAll(this);
                d.dismiss(); notice=always?"已关闭始终显示用水码。":"已开启始终显示用水码，请注意隐私风险。"; render(false);
            });
            toggle.setMinHeight(ui.dp(52)); ui.add(panel,toggle,16);
            sheetButtons(d,"关闭","退出登录",()->{
                new SessionStore(this).clear();ShowerWidgetProvider.invalidateSession(this);clearAuth();realState=null;notice="";render(false);
            });
            d.show();
        });
        top.addView(settings);
        String avail=r!=null&&r.available>=0?String.valueOf(r.available):"—";
        String bal=r!=null?money(r.balanceFen):"—";
        ui.add(content,ui.text("空闲浴位 "+avail+"    余额 "+bal,15,ui.subtle,false),2);

        // Ticket card.
        LinearLayout ticket=ui.vertical();
        ticket.setPadding(ui.dp(24),ui.dp(30),ui.dp(24),ui.dp(26));
        ticket.setBackground(new com.dot.ujingshower.ui.TicketDrawable(
            ui.paper,ui.bg,ui.outline,ui.dp(14),ui.dp(12),0.62f));
        ui.add(content,ticket,18);
        boolean active=r!=null&&r.phase==ShowerSnapshot.Phase.ACTIVE;
        boolean warning=r!=null&&r.phase==ShowerSnapshot.Phase.LOW_BALANCE;
        expiredUi=r!=null&&expired(r);
        if(expiredUi)maskRealCode();
        String status=realBusy?"处理中":r==null?"状态未知":expiredUi?"已到期":
            active?"已激活":warning?"小票不足":
            r.phase==ShowerSnapshot.Phase.READY?"待激活":"状态未知";
        TextView st=ui.text(status,20,ui.ink,true); st.setGravity(android.view.Gravity.CENTER);
        ui.add(ticket,st,0);
        String big;
        if(active&&!expiredUi){
            long sec=Math.max(0,(r.expiresAtMillis-System.currentTimeMillis()+999)/1000);
            big=sec>=3600?String.format(Locale.ROOT,"%d:%02d:%02d",sec/3600,(sec/60)%60,sec%60)
                :String.format(Locale.ROOT,"%d:%02d",sec/60,sec%60);
        }else if(expiredUi)big="00:00";
        else if(realBusy)big="请稍候";
        else if(r!=null&&r.phase==ShowerSnapshot.Phase.READY)big=realHours+" 小时";
        else big="—";
        countdown=ui.text(big,68,ui.ink,true);
        countdown.setGravity(android.view.Gravity.CENTER);
        ui.add(ticket,countdown,10);
        String sub=active&&!expiredUi?
            android.text.format.DateFormat.getTimeFormat(this).format(new Date(r.expiresAtMillis))
                +" 到期，不代表已出水或扣费":
            expiredUi?"本次时间已结束":
            r!=null&&r.phase==ShowerSnapshot.Phase.READY?"本次用水时长":
            r!=null?safe(r.message,"请刷新核实状态"):"请刷新核实状态";
        TextView subT=ui.text(sub,15,ui.subtle,false); subT.setGravity(android.view.Gravity.CENTER);
        ui.add(ticket,subT,8);
        // Perforation spacer (dashed line drawn by TicketDrawable at 62%).
        View spacer=new View(this); ui.add(ticket,spacer,54);
        if(r!=null&&ShowerViewPolicy.hasCode(r.code)){
            TextView label=ui.text("八位用水码",15,ui.subtle,false);
            label.setGravity(android.view.Gravity.CENTER); ui.add(ticket,label,0);
            TextView num=ui.text(ShowerViewPolicy.code(r.code,realRevealed&&!expiredUi),34,ui.ink,true);
            realNumber=num;num.setSaveEnabled(false);
            num.setGravity(android.view.Gravity.CENTER);num.setLetterSpacing(.08f);
            ui.add(ticket,num,8);
            if(!expiredUi){
                TextView toggle=ui.text(realRevealed?"隐藏用水码":"显示用水码",17,ui.teal,true);
                toggle.setGravity(android.view.Gravity.CENTER);
                toggle.setPadding(0,ui.dp(10),0,ui.dp(4));
                toggle.setOnClickListener(v->{
                    if(!activePage()||realState!=r||expired(r))return;
                    realRevealed=!realRevealed;render(false);
                });
                ui.add(ticket,toggle,4);
            }
        }else if(r!=null&&r.phase==ShowerSnapshot.Phase.READY){
            ui.add(ticket,ui.text("尚未设置用水码，设置 6 位数字后服务端补齐为 8 位。",15,ui.yellow,true),0);
            final EditText code6=new EditText(this);
            code6.setHint("6 位用水码");code6.setSingleLine(true);code6.setSaveEnabled(false);
            code6.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                    |android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
            code6.setFilters(new android.text.InputFilter[]{
                new android.text.InputFilter.LengthFilter(6)});
            ui.add(ticket,code6,8);
            ui.add(ticket,ui.button("设置用水码",true,v->{
                String c=code6.getText().toString().trim();
                if(!c.matches("[0-9]{6}")){code6.setError("请输入 6 位数字");return;}
                setRealCode(c,false);
            }),10);
        }
        // Refresh row.
        LinearLayout refreshRow=ui.row(); ui.add(content,refreshRow,16);
        String refreshed=lastRefreshText.isEmpty()?"尚未刷新":lastRefreshText+" 已刷新";
        TextView rt=ui.text(refreshed,15,ui.subtle,false);
        refreshRow.addView(rt,new LinearLayout.LayoutParams(0,-2,1f));
        TextView refresh=ui.text(realBusy?"查询中…":"刷新",17,ui.teal,true);
        refresh.setPadding(ui.dp(12),ui.dp(6),0,ui.dp(6));
        refresh.setOnClickListener(v->{if(!realBusy)actReal(REFRESH);});
        refreshRow.addView(refresh);
        if(r!=null&&!safe(r.message,"").isEmpty()
                &&r.phase!=ShowerSnapshot.Phase.READY&&!active)
            ui.add(content,ui.text(r.message,13,ui.subtle,false),8);

        // Bottom bar: duration + primary action.
        if(bottomBar!=null){
            bottomBar.removeAllViews();
            if(r!=null&&r.phase==ShowerSnapshot.Phase.READY&&ShowerViewPolicy.hasCode(r.code)&&!realBusy){
                LinearLayout durations=ui.row(); ui.add(bottomBar,durations,0);
                for(int i=1;i<=2;i++){
                    final int h=i;
                    Button b=ui.button(i+" 小时",realHours==i,v->{realHours=h;render(false);});
                    b.setMinHeight(ui.dp(48));
                    ui.flex(durations,b,i==1?0:8);
                }
                Button act=ui.button("激活 "+realHours+" 小时",true,v->confirmReal(r,false));
                act.setMinHeight(ui.dp(56)); ui.add(bottomBar,act,10);
            }else if(active&&!expiredUi){
                Button cancel=ui.button("取消激活",false,v->{
                    if(!activePage()||realState!=r||expired(r))return;
                    final String store=sessions.gateway.selectedStoreId(); final int epoch=loginEpoch;
                    android.app.Dialog d=sheet("取消这次激活？","取消后，须重新激活才能使用。");
                    sheetButtons(d,"保留","取消激活",()->{
                        if(stillDisplayed(r,store,epoch)&&!expired(r))actReal(CANCEL);
                    });
                    realDialog=d; d.show();
                });
                cancel.setMinHeight(ui.dp(56)); ui.add(bottomBar,cancel,0);
            }else if(warning){
                Button cont=ui.button("查看提醒并确认",true,v->confirmReal(r,true));
                cont.setMinHeight(ui.dp(56)); ui.add(bottomBar,cont,0);
                ui.add(bottomBar,ui.button("放弃本次激活",false,
                    v->{if(activePage()&&realState==r)actReal(DISMISS);}),8);
            }else{
                Button query=ui.button(realBusy?"处理中…":"查询状态",true,
                    v->{if(!realBusy)actReal(REFRESH);});
                query.setEnabled(!realBusy); query.setMinHeight(ui.dp(56));
                ui.add(bottomBar,query,0);
            }
        }
        publishWidgetState(r);
    }
    private String lastRefreshText="";
    private void showRoomPicker(){
        java.util.List<CommunityShowerGateway.Place> places=sessions.gateway.places();
        if(places.size()<=1||realBusy)return;
        String[] names=new String[places.size()];
        int checked=0;
        for(int i=0;i<places.size();i++){
            CommunityShowerGateway.Place pl=places.get(i);
            names[i]=pl.name+(pl.free>=0?"（空闲 "+pl.free+"）":"");
            if(pl.id.equals(sessions.gateway.selectedStoreId()))checked=i;
        }
        android.app.Dialog d=sheet("选择浴室",null);
        LinearLayout panel=sheetPanel(d);
        for(int i=0;i<places.size();i++){
            final CommunityShowerGateway.Place pl=places.get(i);
            boolean selected=pl.id.equals(sessions.gateway.selectedStoreId());
            Button b=ui.button((selected?"● ":"○ ")+names[i],selected,v->{
                d.dismiss();
                if(pl.id.equals(sessions.gateway.selectedStoreId()))return;
                maskRealCode();expiryUnverified=false;sessions.expiryGate.reset();realState=null;
                ShowerWidgetProvider.invalidateSession(this);
                sessions.gateway.selectStore(pl.id);loadReal();
            });
            b.setGravity(android.view.Gravity.CENTER_VERTICAL);
            b.setMinHeight(ui.dp(56));
            ui.add(panel,b,i==0?16:10);
        }
        d.show();
    }
    private void publishWidgetState(ShowerSnapshot r){
        if(r==null)return;
        getSharedPreferences("widget_state",MODE_PRIVATE).edit()
            .putString("room",safe(r.room,""))
            .putInt("free",r.available).putInt("balanceFen",r.balanceFen)
            .putString("phase",r.phase.name())
            .putLong("expiresAt",r.expiresAtMillis)
            .putLong("updatedAt",System.currentTimeMillis()).apply();
        ShowerWidgetProvider.refreshAll(this);
    }
    private void setRealCode(String code6,boolean hasExisting){
        if(!activePage())return;
        if(!OpGate.tryAcquire())return;
        final long genAtStart=OpGate.generation(this);
        maskRealCode();realBusy=true;render(false);
        signInWorker.execute(()->{
            boolean ok=false;String err="";
            try{ok=sessions.gateway.setCode(code6,hasExisting);err=sessions.gateway.lastError();}
            catch(Exception e){err=e.getMessage()==null?"设置失败":e.getMessage();}
            final boolean done=ok;final String message=err;
            runOnUiThread(()->{
                OpGate.release();
                if(disposed)return;
                realBusy=false;
                if(genAtStart!=OpGate.generation(this))return;
                if(done){realState=null;lastRealReadElapsed=-1L;}
                notice=done?"用水码已设置。":message;
                if(!disposed&&resumed){render(false);if(done)loadReal();}
            });
        });
    }
    private void updateRealTime(){
        if(countdown==null||realState==null)return;
        if(expired(realState)){countdown.setText("00:00");return;}
        if(realState.expiresAtMillis<=0){countdown.setText("—");return;}
        long seconds=Math.max(0,(realState.expiresAtMillis-System.currentTimeMillis()+999)/1000);
        String end=android.text.format.DateFormat.getTimeFormat(this)
            .format(new Date(realState.expiresAtMillis));
        countdown.setText(seconds>=3600?String.format(Locale.ROOT,"%d:%02d:%02d",
            seconds/3600,(seconds/60)%60,seconds%60)
            :String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60));
    }
    private void addChip(LinearLayout p,String text,int back,int front) {
        TextView v=ui.pill(text,back,front); p.addView(v,new LinearLayout.LayoutParams(-2,-2));
    }
    private String safe(String s,String fallback){return s==null||s.trim().isEmpty()?fallback:s;}
    private String money(int f){return f<0?"未知":String.format(Locale.ROOT,"¥%.2f",f/100d);}

    private static final int REFRESH=0, ACTIVATE=1,CONTINUE=2,DISMISS=3,CANCEL=4;
    private final Runnable tick=new Runnable(){
        @Override public void run() {
            if(!resumed)return;
            {
                if(loginBusy || loginStage!=NativeLogin.Stage.SMS_SENT && loginStage!=NativeLogin.Stage.AUTHENTICATED) return;
                // Local expiry check; state() does not send requests or retry a challenge.
                NativeLogin.Stage latest=login.state();
                if(latest!=loginStage){
                    if(latest!=NativeLogin.Stage.AUTHENTICATED){
                        maskRealCode();expiryUnverified=false;realState=null;sessions.expiryGate.reset();lastRealReadElapsed=-1L;
                    }
                    loginStage=latest;render(false);
                }
                if(loginStage==NativeLogin.Stage.AUTHENTICATED&&realState!=null
                        &&realState.phase==ShowerSnapshot.Phase.ACTIVE&&!realBusy){
                    if(expired(realState)){
                        if(!expiredUi)render(false);
                        if(sessions.expiryGate.take(realState.expiresAtMillis,System.currentTimeMillis()))loadReal();
                    }else updateRealTime();
                }
                if(loginStage==NativeLogin.Stage.SMS_SENT||loginStage==NativeLogin.Stage.AUTHENTICATED)
                    clock.postDelayed(this,1000);
                return;
            }
        }
    };
    private void restartClock() {clock.removeCallbacks(tick);if(resumed)clock.post(tick);}
}
