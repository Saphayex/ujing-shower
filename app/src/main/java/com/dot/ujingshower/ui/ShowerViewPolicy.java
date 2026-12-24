package com.dot.ujingshower.ui;

import java.util.Locale;

/** Local display policy. Has no service, account access, storage, or Android dependencies. */
public final class ShowerViewPolicy {
    private ShowerViewPolicy() {}
    public static final String MASK="•••• ••••";
    public static final long FOREGROUND_STALE_MS=60000L;
    public static boolean hasCode(String s){return s!=null && s.matches("[0-9]{8}");}
    public static String code(String s,boolean revealed){
        if(!hasCode(s))return "—";
        return revealed?s.substring(0,4)+" "+s.substring(4):MASK;
    }
    public static boolean due(long until,long now){return until>0 && now>=until;}
    public static String balance(int fen){
        if(fen<0)return "未知";
        return String.format(Locale.ROOT,"¥%d.%02d",fen/100,fen%100);
    }
    public static String confirmation(String room,int hours,int fen,boolean warned){
        String name=room==null||room.trim().isEmpty()?"所选浴室":room;
        String amount=fen<0?"余额未知，无法判断是否足够。":"当前显示余额："+balance(fen)+"。";
        return name+" · 激活 "+hours+" 小时\n"+(warned?"服务端提示店铺小票不足。\n":"")
                +amount+"\n实际用水可能产生费用，以运营方结算为准。本操作不购票、不充值。";
    }
    /** Grant a single automatic read for this displayed deadline, never an activation.
     * Retained across pause/resume and configuration changes on the same target. */
    public static final class ExpiryGate {
        private long checked=Long.MIN_VALUE;
        public boolean take(long until,long now){
            if(!due(until,now)||checked==until)return false;
            checked=until;return true;
        }
        public void reset(){checked=Long.MIN_VALUE;}
    }
}
