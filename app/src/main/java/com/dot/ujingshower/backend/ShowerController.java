package com.dot.ujingshower.backend;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Synchronous façade; invoke from a worker thread. No background writes, implicit retry,
 * persistence of a water code, logging, clipboard, authenticator or payment capability.
 */
public final class ShowerController {
    private final ShowerGateway service;
    private final boolean demo;
    private final TimeSource clock;
    private final AtomicBoolean working = new AtomicBoolean(false);
    /* Access below is serialized by working; individual callers never observe another user's data
       via "busy". A new login or account switch must create a new controller instance. */
    private Pending pending;
    // Last record delivered as an actionable snapshot. Never write to a changed room/code or
    // cancel a replacement session merely because an operation reread a newer record.
    private ShowerGateway.Record displayed;
    private boolean sameDisplayed(ShowerGateway.Record r) {
        return displayed!=null && displayed.roomId.equals(r.roomId) && displayed.code.equals(r.code)
            && displayed.site.equals(r.site) && displayed.room.equals(r.room)
            && displayed.active==r.active && displayed.balanceFen==r.balanceFen
            // expiresAt is recomputed as now+ttl on every read, so it drifts by
            // seconds between reads; exact equality would block every cancel.
            && Math.abs(displayed.expiresAtMillis-r.expiresAtMillis)<=2_000L;
    }
    // An accepted/uncertain write gets exactly one immediate status read. Until a later explicit
    // read reconciles it, avoid repeating the mutation on timeouts/double taps.
    private Uncertain uncertain;
    private static class Pending {
        final String roomId, code, ticket; final int hours, balanceFen;
        Pending(ShowerGateway.Record r, int h, String t) {
            roomId=r.roomId;code=r.code;hours=h;ticket=t;balanceFen=r.balanceFen;
        }
        boolean matches(ShowerGateway.Record r){return roomId.equals(r.roomId)&&code.equals(r.code)&&balanceFen==r.balanceFen;}
    }
    private static class Uncertain {
        final boolean activate; final String roomId, code;
        Uncertain(ShowerGateway.Record r,boolean a){roomId=r.roomId;code=r.code;activate=a;}
        boolean matches(ShowerGateway.Record r){return roomId.equals(r.roomId)&&code.equals(r.code);}
    }
    public ShowerController(ShowerGateway service, boolean demo, TimeSource clock) {
        if(clock==null) throw new IllegalArgumentException("Missing clock");
        this.service=service;this.demo=demo;this.clock=clock;
    }
    public static ShowerController official() {return new ShowerController(null,false,System::currentTimeMillis);}
    public static ShowerController real(ShowerGateway gateway) {
        return real(gateway,System::currentTimeMillis);
    }
    public static ShowerController real(ShowerGateway gateway,TimeSource clock) {
        return new ShowerController(gateway,false,clock);
    }
    private ShowerSnapshot blank(ShowerSnapshot.Phase phase,String message){
        if(phase==ShowerSnapshot.Phase.UNKNOWN)displayed=null;
        return new ShowerSnapshot(demo,phase,"","","",message,-1,-1,-1,0L);
    }
    private static boolean text(String s){return s!=null&&!s.trim().isEmpty();}
    private static boolean validCode(String s){
        if(s==null||s.length()!=8)return false;
        for(int i=0;i<s.length();i++){char c=s.charAt(i);if(c<'0'||c>'9')return false;}
        return true;
    }
    private ShowerGateway.Record read() throws Exception {
        ShowerGateway.Record r=service.get();
        if(r==null||!text(r.roomId)||!text(r.site)||!text(r.room)||!(validCode(r.code)||!r.active&&"".equals(r.code))
            ||r.expiresAtMillis<0||r.active&&r.expiresAtMillis<=clock.now()
            ||!r.active&&r.expiresAtMillis!=0||r.balanceFen< -1
            ||r.total< -1||r.available< -1||r.total>=0&&r.available>r.total)
            throw new IllegalStateException("Missing or inconsistent state");
        return r;
    }
    private ShowerSnapshot from(ShowerGateway.Record r,ShowerSnapshot.Phase ph,String msg){
        displayed=r;
        return new ShowerSnapshot(demo,ph,r.site,r.room,r.code,msg,r.available,r.total,r.balanceFen,
            r.active?r.expiresAtMillis:0L);
    }
    private ShowerSnapshot view(ShowerGateway.Record r,String msg){
        if(pending!=null&&(r.active||!pending.matches(r)))pending=null;
        if(pending!=null)return from(r,ShowerSnapshot.Phase.LOW_BALANCE,
            "店铺小票余额提醒：可以取消，或明确选择继续。此操作不会自动购票。");
        return from(r,r.active?ShowerSnapshot.Phase.ACTIVE:ShowerSnapshot.Phase.READY,msg);
    }
    private enum Op { READ, ACTIVATE, CONTINUE, DISMISS, CANCEL }
    public ShowerSnapshot refresh(){return run(Op.READ,0);}
    public ShowerSnapshot activate(int hours){return run(Op.ACTIVATE,hours);}
    public ShowerSnapshot continueActivation(){return run(Op.CONTINUE,0);}
    /** Cancels the warning dialog only; this is NOT a cancellation of an active session. */
    public ShowerSnapshot dismissWarning(){return run(Op.DISMISS,0);}
    public ShowerSnapshot cancel(){return run(Op.CANCEL,0);}
    private ShowerSnapshot run(Op op,int hours) {
        if(service==null)return blank(ShowerSnapshot.Phase.OFFICIAL_HANDOFF,"尚未登录。");
        if(!working.compareAndSet(false,true))return blank(ShowerSnapshot.Phase.BUSY,"正在处理，请稍候。");
        try{
            ShowerGateway.Record r=read();
            if(uncertain!=null){
                if(!uncertain.matches(r)||uncertain.activate==r.active)uncertain=null;
                else if(op==Op.READ){
                    // User-requested read sees a definite status. It never resends the last write.
                    uncertain=null;pending=null;
                    return view(r,"已重新查询，以上是当前状态。");
                }else return blank(ShowerSnapshot.Phase.UNKNOWN,"操作结果尚未确认；请刷新状态，不要重复提交。");
            }
            if(op==Op.READ)return view(r,r.active?"已激活":r.code.isEmpty()?"尚未设置用水码":"已设置，待激活");
            if(op==Op.DISMISS){pending=null;return view(r,"未继续激活，未购票。");}
            if(!sameDisplayed(r)){
                pending=null;
                return view(r,"浴室、用水码或激活状态已更新，本次未提交。请核对后再操作。");
            }
            if(op==Op.CANCEL){
                pending=null;
                if(!r.active)return view(r,"没有已激活的洗浴。");
                return mutate(r,false,0,null);
            }
            if(r.active){pending=null;return view(r,"已有有效洗浴，不重复激活。");}
            if(op==Op.ACTIVATE){
                if(pending!=null&&pending.matches(r))return view(r,"请先处理余额提醒。");
                pending=null;
                if(r.code.isEmpty())return view(r,"请先设置用水码。");
                if(hours<1||hours>2)return view(r,"可选择 1 或 2 小时。");
                return mutate(r,true,hours,null);
            }
            if(pending==null||!pending.matches(r)){
                pending=null;return view(r,"没有匹配的余额提醒；未提交。");
            }
            Pending p=pending;pending=null;
            return mutate(r,true,p.hours,p.ticket);
        }catch(Exception bad){
            pending=null;
            String detail=service.lastError();
            if(detail==null||detail.isEmpty())detail=bad.getMessage();
            return blank(ShowerSnapshot.Phase.UNKNOWN,
                detail==null||detail.isEmpty()?"读取失败或状态不完整；请刷新。未自动重试任何操作。":detail);
        }finally{working.set(false);}
    }
    private ShowerSnapshot mutate(ShowerGateway.Record before,boolean act,int hours,String ticket) {
        uncertain=new Uncertain(before,act);
        try{
            ShowerGateway.Receipt receipt=act?service.activate(before.roomId,before.code,hours,ticket):
                service.cancel(before.roomId,before.code);
            if(receipt!=null&&receipt.decision==ShowerGateway.Decision.LOW_BALANCE){
                // A second warning/challenge is not permission to continue again. A warning is
                // usable only after a fresh authoritative read confirms no write happened.
                ShowerGateway.Record now;
                try { now=read(); } catch (Exception invalid) {
                    pending=null;
                    return blank(ShowerSnapshot.Phase.UNKNOWN,"警示后的状态尚未核实；请刷新，不会自动重发。");
                }
                if(!uncertain.matches(now)){pending=null;return blank(ShowerSnapshot.Phase.UNKNOWN,"浴室或用水码已变化，请刷新。");}
                uncertain=null;
                if(now.active)return view(now,"已查询到有效洗浴。");
                if(!act||ticket!=null||!text(receipt.confirmationTicket)){
                    pending=null;return view(now,"未获得有效的确认请求，未继续。");
                }
                pending=new Pending(now,hours,receipt.confirmationTicket);
                return view(now,"");
            }
            boolean rejected=receipt!=null&&receipt.decision==ShowerGateway.Decision.REJECTED;
            String writeError=rejected?service.lastError():"";
            return reconcile(act,receipt!=null&&receipt.decision==ShowerGateway.Decision.ACCEPTED,rejected,writeError,hours);
        }catch(Exception e){
            // A write could have succeeded despite a transport error. Re-read, never resend.
            return reconcile(act,false,false,"",hours);
        }
    }
    private ShowerSnapshot reconcile(boolean act,boolean accepted,boolean rejected,String writeError,int hours) {
        try {
            ShowerGateway.Record now=read();
            if(uncertain!=null&&uncertain.matches(now)){
                if(now.active==act) {
                    pending=null;uncertain=null;
                    if (!accepted) return view(now,act
                        ?"当前状态：已激活；无法确认是否由本次操作完成。"
                        :"当前状态：未激活；无法确认是否由本次操作取消。");
                    return view(now,act?"已按 "+hours+" 小时提交，状态已核对：已激活。":"状态已核对：已取消。");
                }
                if(rejected){pending=null;uncertain=null;
                    return view(now,writeError==null||writeError.isEmpty()
                        ?"操作未获受理，已刷新当前状态。":writeError);}
            }
        }catch(Exception ignored){/* do not expose server content, codes, or credentials */}
        pending=null;
        return blank(ShowerSnapshot.Phase.UNKNOWN,"结果待核实；请刷新，不会自动重发。");
    }
}
