package com.dot.ujingshower.backend;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class ShowerControllerTest {
    static int count;
    static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);count++;System.out.println("PASS "+label);}
    static class Clock implements TimeSource {long now=1_700_000_000_000L; public long now(){return now;}}
    static class Fake implements ShowerGateway {
        final Clock c; boolean active=false, bad=false, commitThenThrow=false, ackNoCommit=false, warn=false, definitiveNo=false;
        String id="demo-site",code="00000001";int activations=0,cancels=0,reads=0;long end=0;
        Fake(Clock c){this.c=c;}
        public Record get() throws Exception{reads++;if(bad)throw new Exception();return new Record(id,"测试校区","虚构浴室",code,active,end,5,60,200);}
        public Receipt activate(String rid,String s,int h,String ticket)throws Exception {
            activations++;if(definitiveNo)return Receipt.rejected();
            if(warn&&ticket==null)return Receipt.warning("test-only");
            if(!ackNoCommit){active=true;end=c.now+h*3600000L;}
            if(commitThenThrow)throw new Exception("test transport failure");
            return Receipt.accepted();
        }
        public Receipt cancel(String rid,String s){cancels++;active=false;end=0;return Receipt.accepted();}
    }
    static void phase(ShowerSnapshot s,ShowerSnapshot.Phase expected,String label){check(s.phase==expected,label);}
    public static void main(String[] args) throws Exception{
        Clock c=new Clock(); ShowerController off=ShowerController.official();
        phase(off.refresh(),ShowerSnapshot.Phase.OFFICIAL_HANDOFF,"real account status never simulated");
        check(!off.activate(1).demo&&off.activate(1).code.isEmpty()&&off.activate(1).expiresAtMillis==0,"no real code or time when auth unavailable");
        ShowerController d=new ShowerController(new DemoShowerGateway(c),true,c);
        ShowerSnapshot s=d.refresh(); phase(s,ShowerSnapshot.Phase.READY,"demo opens inactive");
        check(s.demo&&"00000000".equals(s.code),"demo-only sample");
        s=d.activate(1);phase(s,ShowerSnapshot.Phase.LOW_BALANCE,"first tap explicitly warns");
        phase(d.refresh(),ShowerSnapshot.Phase.LOW_BALANCE,"read does not consume consent");
        phase(d.dismissWarning(),ShowerSnapshot.Phase.READY,"dismiss never commits");
        phase(d.continueActivation(),ShowerSnapshot.Phase.READY,"stale continue does not commit");
        phase(d.activate(2),ShowerSnapshot.Phase.LOW_BALANCE,"restart warning for 2h");
        phase(d.continueActivation(),ShowerSnapshot.Phase.ACTIVE,"continue activates after readback");
        check(d.refresh().expiresAtMillis==c.now+7200000L,"exact simulated expiry");
        check(d.refresh().balanceFen==250,"simulation does not recharge");
        check(d.activate(1).expiresAtMillis==c.now+7200000L,"second click does not extend");
        phase(d.cancel(),ShowerSnapshot.Phase.READY,"explicit cancel clears expiry");
        d.activate(1); d.continueActivation(); c.now+=3600000L;
        phase(d.refresh(),ShowerSnapshot.Phase.READY,"expired code no longer active");
        Fake f=new Fake(c);ShowerController a=new ShowerController(f,true,c);
        a.activate(0);a.activate(3);check(f.activations==0,"invalid hours do not mutate");
        f.commitThenThrow=true;
        phase(a.activate(1),ShowerSnapshot.Phase.ACTIVE,"lost write response reconciles committed state");
        a.activate(1);check(f.activations==1,"confirmed active never submitted twice");
        a.cancel();f.commitThenThrow=false;f.ackNoCommit=true;
        phase(a.activate(1),ShowerSnapshot.Phase.UNKNOWN,"accepted alone is not activation");
        int writes=f.activations;
        phase(a.activate(1),ShowerSnapshot.Phase.UNKNOWN,"uncertain write requires refresh");
        check(f.activations==writes,"no unsafe write retry");
        phase(a.refresh(),ShowerSnapshot.Phase.READY,"explicit refresh reconciles stable current state");
        f.ackNoCommit=false;f.warn=true;a.activate(1);f.id="other-room";writes=f.activations;
        phase(a.continueActivation(),ShowerSnapshot.Phase.READY,"warning bound to originally selected room");
        check(f.activations==writes,"cannot replay warning against changed room");
        a.activate(1);f.code="00000002";writes=f.activations;
        a.continueActivation();check(f.activations==writes,"cannot replay warning after code changes");
        f.warn=false;f.definitiveNo=true;phase(a.activate(1),ShowerSnapshot.Phase.READY,"definitive rejection not success");
        f.code="bad";s=a.refresh();phase(s,ShowerSnapshot.Phase.UNKNOWN,"malformed service code rejected");
        check(s.code.isEmpty()&&s.balanceFen==-1,"no stale sensitive data on failure");
        f.bad=true;phase(a.refresh(),ShowerSnapshot.Phase.UNKNOWN,"failed read shows unknown");
        CountDownLatch start=new CountDownLatch(1),release=new CountDownLatch(1);
        AtomicInteger n=new AtomicInteger();
        Fake blocking=new Fake(c){
            public Receipt activate(String id,String code,int hours,String ticket)throws Exception{
                n.incrementAndGet();start.countDown();if(!release.await(5,TimeUnit.SECONDS))throw new Exception();
                return super.activate(id,code,hours,ticket);
            }
        };
        ShowerController parallel=new ShowerController(blocking,true,c);
        parallel.refresh();
        Thread first=new Thread(()->parallel.activate(1));first.start();
        check(start.await(5,TimeUnit.SECONDS),"first write dispatched");
        phase(parallel.activate(1),ShowerSnapshot.Phase.BUSY,"concurrent activation locked");
        check(n.get()==1,"only one provider write during double tap");release.countDown();first.join(6000);
        check(!first.isAlive()&&parallel.refresh().phase==ShowerSnapshot.Phase.ACTIVE,"first write completes after lock");
        System.out.println(count+" assertions passed.");
    }
}
