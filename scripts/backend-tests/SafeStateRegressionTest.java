package com.dot.ujingshower.backend;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/** JVM-only, synthetic observations, no HTTP, login classes, Android, billing, or persisted data. */
public final class SafeStateRegressionTest {
    private static int passed;
    static void check(boolean yes, String label) {
        if (!yes) throw new AssertionError(label); ++passed;
    }
    interface Throws { void run() throws IOException; }
    static void invalid(Throws f,String label) {
        try {f.run();} catch(IOException expected) {check(true,label);return;}
        throw new AssertionError(label);
    }
    static Map<String,Object> map(Object... kv) {
        Map<String,Object> m=new HashMap<>();
        for(int i=0;i<kv.length;i+=2)m.put((String)kv[i],kv[i+1]);return m;
    }
    static Map<String,Object> fields(int value,int ttl){return map("status",value,"ttl",ttl);}
    static final class Clock implements TimeSource { long t=100_000;public long now(){return t;} }
    static final class Memory implements ShowerGateway {
        Clock clock;
        Map<String,Object> state=fields(0,0), code=map("code","00000017"), balance=map("giftBalance",0,"rechargeBalance",5);
        int writes, reads; boolean badReadAfter, warn, nullReceipt;
        Memory(Clock c){ clock=c; }
        public Record get() throws IOException {
            ++reads;
            ShowerStateValidation.Status s=ShowerStateValidation.status(state,clock.now());
            return new Record("fixture-room","虚构校区","虚构浴室",ShowerStateValidation.code(code),
                    s.active,s.expiresAtMillis,1,2,ShowerStateValidation.balance(balance));
        }
        private Receipt simulate(boolean active,boolean first){
            ++writes;
            if(badReadAfter)state=Collections.emptyMap();
            else if(!warn || !first)state=fields(active?1:0,active?120:0);
            if(nullReceipt)return null;
            return warn&&first?Receipt.warning("fixture-confirm"):Receipt.accepted();
        }
        public Receipt activate(String id,String key,int hours,String consent){return simulate(true,consent==null);}
        public Receipt cancel(String id,String key){return simulate(false,false);}
    }
    static void parse() throws Exception {
        long t=100_000;
        for(Object bad:new Object[]{null,"",false,1.9,"01.0",-1,2L,4,4294967296L}) {
            invalid(()->ShowerStateValidation.status(map("status",bad,"ttl",10),t),"unknown or malformed status");
        }
        invalid(()->ShowerStateValidation.status(null,t),"missing status envelope");
        invalid(()->ShowerStateValidation.status(map("ttl",10),t),"missing status key");
        for(Object bad:new Object[]{null,false,"bad","-1","1.0",0L,-1,Long.MAX_VALUE}) {
            invalid(()->ShowerStateValidation.status(map("status",1,"ttl",bad),t),"invalid active TTL");
        }
        invalid(()->ShowerStateValidation.status(map("status",1),t),"active missing TTL");
        invalid(()->ShowerStateValidation.status(fields(0,3),t),"contradictory inactive TTL");
        invalid(()->ShowerStateValidation.status(fields(1,1),Long.MAX_VALUE-999),"deadline overflow");
        for(long sec:new long[]{1,4,59,60,180}) {
            ShowerStateValidation.Status v=ShowerStateValidation.status(map("status",1,"ttl",sec),t);
            check(v.active && v.expiresAtMillis==t+sec*1000,"exact floorless TTL "+sec);
        }
        for(int raw:new int[]{0,3})check(!ShowerStateValidation.status(fields(raw,0),t).active,"explicit inactive");
        check(ShowerStateValidation.status(map("status","1","ttl","2"),t).expiresAtMillis==t+2000,"decimal-string state fields");
        for(Object bad:new Object[]{null,12345678,"","1234567","１２３４５６７８","0000 017","000000170"}) {
            invalid(()->ShowerStateValidation.code(map("code",bad)),"invalid code never absent");
        }
        invalid(()->ShowerStateValidation.code(null),"missing code envelope");
        invalid(()->ShowerStateValidation.code(map("other","00000017")),"missing code key");
        check("00000017".equals(ShowerStateValidation.code(map("code","00000017"))),"leading zero preserved");
        check(ShowerStateValidation.balance(null)==-1,"unknown balance");
        check(ShowerStateValidation.balance(map())==-1,"empty object is not zero");
        check(ShowerStateValidation.balance(map("giftBalance",3))==-1,"partial gift");
        check(ShowerStateValidation.balance(map("rechargeBalance",3))==-1,"partial cash");
        check(ShowerStateValidation.balance(map("giftBalance","0","rechargeBalance",0))==0,"real zero");
        check(ShowerStateValidation.balance(map("giftBalance",11,"rechargeBalance","9"))==20,"exact integer sum");
        for(Object bad:new Object[]{null,-3,1.5," 2","2.0",false,Long.MAX_VALUE}) {
            check(ShowerStateValidation.balance(map("giftBalance",3,"rechargeBalance",bad))==-1,"invalid balance");
        }
        check(ShowerStateValidation.balance(map("giftBalance",Integer.MAX_VALUE,"rechargeBalance",1))==-1,"sum overflow");
        for(Object bad:new Object[]{null,"0",false,0.1,0.0,Long.MIN_VALUE,4294967296L})
            invalid(()->ShowerStateValidation.resultCode(bad),"invalid envelope cannot become accepted");
        check(ShowerStateValidation.resultCode(0L)==0 && ShowerStateValidation.resultCode(-2L)==-2,"explicit success and error");
    }
    static void integration() {
        Clock c=new Clock(); Memory g=new Memory(c);
        ShowerController ctl=ShowerController.real(g,c);
        check(ctl.refresh().phase==ShowerSnapshot.Phase.READY,"initial state");
        g.code=null;
        check(ctl.activate(1).phase==ShowerSnapshot.Phase.UNKNOWN && g.writes==0,"no write on incomplete read");
        g.code=map("code","00000017"); g.state=fields(1,5);
        check(ctl.refresh().phase==ShowerSnapshot.Phase.ACTIVE,"active with five seconds");
        g.state=fields(1,90);
        check(ctl.cancel().phase==ShowerSnapshot.Phase.ACTIVE && g.writes==0,"no cancellation on replaced session");
        g.state=fields(1,89); g.badReadAfter=true;
        check(ctl.cancel().phase==ShowerSnapshot.Phase.UNKNOWN && g.writes==1,"malformed read does not confirm cancel");
        check(ctl.cancel().phase==ShowerSnapshot.Phase.UNKNOWN && g.writes==1,"no resend when unresolved");
        g.badReadAfter=false;g.state=fields(0,0);ctl.refresh();
        g.warn=true;
        check(ctl.activate(1).phase==ShowerSnapshot.Phase.LOW_BALANCE && g.writes==2,"warning remains explicit");
        g.balance=map("rechargeBalance",9,"giftBalance",1);
        check(ctl.continueActivation().phase==ShowerSnapshot.Phase.READY && g.writes==2,"changed balance voids consent");
        check(ctl.activate(1).phase==ShowerSnapshot.Phase.LOW_BALANCE && g.writes==3,"fresh warning requires second decision");
        check(ctl.continueActivation().phase==ShowerSnapshot.Phase.ACTIVE && g.writes==4,"explicit unchanged balance consent");
        g.warn=false;g.nullReceipt=true;
        ShowerSnapshot after=ctl.cancel();
        check(after.phase==ShowerSnapshot.Phase.READY && after.message.contains("无法确认")
                && !after.message.contains("状态已核对：已取消。"),"current state separated from unconfirmed write");
        g.nullReceipt=false;g.warn=true;g.badReadAfter=true;
        int reads=g.reads;
        check(ctl.activate(1).phase==ShowerSnapshot.Phase.UNKNOWN && g.reads==reads+2,
                "warning plus malformed read performs exactly one readback");
    }
    public static void main(String[] args) throws Exception {
        parse();integration();
        System.out.println("PASS " + passed + " deterministic offline state checks");
    }
}
