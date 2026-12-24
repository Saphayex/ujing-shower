package com.dot.ujingshower.backend;

import java.util.Arrays;
/** Independent app's SMS flow, following the SchedR community-client scheme for the user's own account. */
public final class NativeLogin {
    public enum Stage { UNCONFIGURED, IDLE, CHALLENGE_REQUIRED, SMS_SENT, AUTHENTICATED, EXPIRED, UNKNOWN }
    /** Login binding. The production binding implements the reference community scheme. */
    interface Binding{
        boolean registrationVerifiedForThisApplication();
        boolean hasValidInteractiveProof(String mobile);
        ProviderHttp.Request createSmsRequest(String mobile);
        default ProviderHttp.Request createSmsRequest(String mobile,boolean voice){return createSmsRequest(mobile);}
        default String lastError(){return "";}
        default String profileSummary(){return "";}
        default void restoreProfile(String summary){}
        default void clearProfile(){}
        default long subjectId(){return -1;}
        default String loginDataKeys(){return "";}
        default String subjectIdRaw(){return "";}
        default void restoreSubjectId(long sid){}
        /** Check full result, including per-request challenge/delivery receipt. */
        boolean acceptedDelivery(ProviderHttp.Reply reply);
        ProviderHttp.Request redeemSms(String mobile,char[] userCode);
        /** Must validate the response identity, expiry and scope, not merely an HTTP success. */
        Grant validateGrant(ProviderHttp.Reply reply);
        /** Clear ephemeral vendor challenge and receipt state. */
        void clear();
    }
    static final class Grant{
        private byte[] value;final long cutoff;final String subject;
        Grant(byte[] token,long cutoff,String subject){
            if(token==null||token.length==0||token.length>8192||subject==null||subject.trim().isEmpty())
                throw new IllegalArgumentException("Invalid account grant");
            this.value=token.clone();this.cutoff=cutoff;this.subject=subject;
        }
        synchronized void wipe(){Arrays.fill(value,(byte)0);value=new byte[0];}
        synchronized boolean current(long now){return value.length>0&&cutoff>now;}
        // For an SDK-owned mapper in this package only; never exported to users/Intents.
        synchronized byte[] transientCopy(){return value.clone();}
    }
    private final Binding binding;private final ProviderHttp.Exchange http;private final TimeSource clock;
    private Stage stage;private String mobile=null;private Grant grant;private long otpDeadline;
    NativeLogin(Binding bind,ProviderHttp.Exchange http,TimeSource clock){
        if(http==null||clock==null)throw new IllegalArgumentException("Missing dependency");
        binding=bind;this.http=http;this.clock=clock;
        stage=bind==null||!bind.registrationVerifiedForThisApplication()?Stage.UNCONFIGURED:Stage.IDLE;
    }
    public static NativeLogin production(){return production("Android","Android");}
    public static NativeLogin production(String brand,String model){
        TimeSource clock=System::currentTimeMillis;
        return new NativeLogin(new CommunityLoginBinding(brand,model,clock),new ProviderHttp.Https(),clock);
    }
    public synchronized void adoptSubjectId(long sid){if(binding!=null&&sid>0)binding.restoreSubjectId(sid);}
    public synchronized String subjectIdRaw(){return binding==null?"":binding.subjectIdRaw();}
    public synchronized String loginDataKeys(){return binding==null?"":binding.loginDataKeys();}
    public synchronized long subjectId(){return binding==null?-1:binding.subjectId();}
    public synchronized String lastError(){return binding==null?"":binding.lastError();}
    public synchronized String accountSummary(){
        return state()==Stage.AUTHENTICATED&&binding!=null?binding.profileSummary():"";
    }
    /** For encrypted on-device storage by the host. Returns {token, cutoffMillis, subject, summary} or null. */
    public synchronized String[] snapshotForStore(){
        if(state()!=Stage.AUTHENTICATED||grant==null)return null;
        return new String[]{new String(grant.transientCopy(),java.nio.charset.StandardCharsets.UTF_8),
            Long.toString(grant.cutoff),grant.subject,binding==null?"":binding.profileSummary(),
            Long.toString(binding==null?-1:binding.subjectId())};
    }
    public synchronized boolean restore(String token,long cutoff,String subject,String summary){return restore(token,cutoff,subject,summary,-1);}
    public synchronized boolean restore(String token,long cutoff,String subject,String summary,long subjectId){
        if(token==null||token.isEmpty()||cutoff<=clock.now()||binding==null)return false;
        try{
            grant=new Grant(token.getBytes(java.nio.charset.StandardCharsets.UTF_8),cutoff,
                subject==null||subject.trim().isEmpty()?"ujing-account":subject);
        }catch(RuntimeException e){return false;}
        binding.restoreProfile(summary);binding.restoreSubjectId(subjectId);
        stage=Stage.AUTHENTICATED;
        return true;
    }
    public synchronized Stage state(){
        if(stage==Stage.AUTHENTICATED&&(grant==null||!grant.current(clock.now()))||
            stage==Stage.SMS_SENT&&clock.now()>=otpDeadline)invalidate();
        return stage;
    }
    public synchronized Stage requestSms(String phone){return requestSms(phone,false);}
    public synchronized Stage requestSms(String phone,boolean voice){
        Stage s=state();if(s!=Stage.IDLE&&s!=Stage.CHALLENGE_REQUIRED)return s;
        if(phone==null||!phone.matches("1[0-9]{10}"))return s;
        ProviderHttp.Request req=null; ProviderHttp.Reply rep=null;
        try{
            if(!binding.hasValidInteractiveProof(phone)){stage=Stage.CHALLENGE_REQUIRED;return stage;}
            req=binding.createSmsRequest(phone,voice);
            if(req==null||!("POST".equals(req.verb)||"GET".equals(req.verb)))throw new IllegalStateException();
            rep=http.once(req);
            if(rep.status==401||rep.status==403){invalidate();return stage;}
            if(rep.status<200||rep.status>=300)throw new IllegalStateException();
            if(!binding.acceptedDelivery(rep)){stage=Stage.IDLE;return stage;}
            mobile=phone;otpDeadline=clock.now()+300_000L;stage=Stage.SMS_SENT;
        }catch(Exception e){invalidate();stage=Stage.UNKNOWN;}
        finally{if(req!=null)req.destroy();if(rep!=null)rep.destroy();}
        return stage;
    }
    public synchronized Stage submitSms(String otp){
        if(state()!=Stage.SMS_SENT)return stage;
        if(otp==null||!otp.matches("[0-9]{4,8}"))return stage;
        char[] digits=otp.toCharArray();ProviderHttp.Request req=null;ProviderHttp.Reply rep=null;
        try{
            // Every submission consumes the in-memory attempt even when the reply is lost.
            stage=Stage.UNKNOWN;
            req=binding.redeemSms(mobile,digits);
            if(req==null||!"POST".equals(req.verb))throw new IllegalStateException();
            rep=http.once(req);
            if(rep.status==401||rep.status==403){invalidate();return stage;}
            if(rep.status<200||rep.status>=300)throw new IllegalStateException();
            Grant g=binding.validateGrant(rep);
            if(g==null){stage=Stage.IDLE;return stage;}
            if(!g.current(clock.now())){g.wipe();throw new IllegalStateException();}
            grant=g;stage=Stage.AUTHENTICATED;binding.clear();
        }catch(Exception e){invalidate();stage=Stage.UNKNOWN;}
        finally{Arrays.fill(digits,'\0');mobile=null;otpDeadline=0;if(req!=null)req.destroy();if(rep!=null)rep.destroy();}
        return stage;
    }
    synchronized Grant currentGrant(){return state()==Stage.AUTHENTICATED?grant:null;}
    synchronized void invalidate(){if(grant!=null)grant.wipe();grant=null;mobile=null;otpDeadline=0;
        if(binding!=null){binding.clear();binding.clearProfile();}
        stage=binding==null?Stage.UNCONFIGURED:Stage.EXPIRED;}
    /** User explicitly starts fresh after an uncertain/expired result. Does not request another SMS. */
    public synchronized void reset(){invalidate();stage=binding!=null&&binding.registrationVerifiedForThisApplication()?Stage.IDLE:Stage.UNCONFIGURED;}
}
