package com.dot.ujingshower.backend;
import java.util.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
public final class NativeFlowTest{
    static int n;static long now=100L;
    static void ok(boolean yes,String m){if(!yes)throw new AssertionError(m);n++;System.out.println("PASS "+m);}
    static void rejects(Action a,String m){try{a.run();}catch(Exception expected){ok(true,m);return;}throw new AssertionError(m);}
    interface Action{void run()throws Exception;}
    static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    static class Wire implements ProviderHttp.Exchange{
        int calls;int status=200;String body="fixture";boolean down;
        public ProviderHttp.Reply once(ProviderHttp.Request req)throws IOException{calls++;if(down)throw new IOException();return new ProviderHttp.Reply(status,bytes(body));}
    }
    static ProviderHttp.Request req(String method,String path){return new ProviderHttp.Request(method,path,new byte[0],Collections.emptyMap());}
    static class Auth implements NativeLogin.Binding{
        boolean approved=true,challenge,verified=true;
        public boolean registrationVerifiedForThisApplication(){return approved;}
        public boolean hasValidInteractiveProof(String ignored){return challenge;}
        public ProviderHttp.Request createSmsRequest(String ignored){return req("POST","/fixture/send");}
        public boolean acceptedDelivery(ProviderHttp.Reply r){return verified;}
        public ProviderHttp.Request redeemSms(String m,char[] o){return req("POST","/fixture/redeem");}
        public NativeLogin.Grant validateGrant(ProviderHttp.Reply r){return verified?new NativeLogin.Grant(bytes("fixture"),now+60000,"fixture-account"):null;}
        public void clear(){challenge=false;}
    }
    static class Mapping implements BoundShowerGateway.Mapping{
        boolean approved=true;boolean valid=true;
        public boolean verifiedForThisApplication(){return approved;}
        public ProviderHttp.Request build(BoundShowerGateway.Op o,NativeLogin.Grant g,String r,String c,int h,String w){
            return req(o==BoundShowerGateway.Op.READ?"GET":"POST","/fixture/account");
        }
        public ShowerGateway.Record validateStatus(NativeLogin.Grant a,ProviderHttp.Reply r){
            return valid?new ShowerGateway.Record("fixture-id","测试地区","测试场所","00000000",false,0,1,2,3):null;
        }
        public ShowerGateway.Receipt validateMutation(BoundShowerGateway.Op o,NativeLogin.Grant a,ProviderHttp.Reply r){
            return valid?ShowerGateway.Receipt.accepted():null;
        }
    }
    public static void main(String[] unused)throws Exception{
        ok(ProviderHttp.endpoint("/fixture/demo").getHost().equals(ProviderHttp.HOST)&&ProviderHttp.endpoint("/fixture/demo").getProtocol().equals("https"),"provider HTTPS host fixed");
        for(String s:new String[]{"https://else.invalid/s","//evil.invalid","/x/../s","/x%2fs","/q?mobile=0","/x#code","/x\\y"})
           rejects(()->req("GET",s),"reject unsafe route: "+s.replace("mobile=0","query"));
        rejects(()->new ProviderHttp.Request("POST","/x",new byte[0],Collections.singletonMap("Host","x")),"deny host override");
        rejects(()->new ProviderHttp.Request("POST","/x",new byte[0],Collections.singletonMap("Authorization","a\rb")),"reject header injection");
        rejects(()->new ProviderHttp.Request("GET","/x",bytes("x"),Collections.emptyMap()),"reject query payload on GET");
        Wire wire=new Wire(); NativeLogin login=new NativeLogin(null,wire,()->now);
        ok(login.requestSms("10000000000")==NativeLogin.Stage.UNCONFIGURED&&wire.calls==0,"unconfigured never sends");
        Auth auth=new Auth();login=new NativeLogin(auth,wire,()->now);
        ok(login.requestSms("x")==NativeLogin.Stage.IDLE&&wire.calls==0,"invalid phone never sends");
        ok(login.requestSms("10000000000")==NativeLogin.Stage.CHALLENGE_REQUIRED&&wire.calls==0,"genuine challenge required before wire request");
        auth.challenge=true;ok(login.requestSms("10000000000")==NativeLogin.Stage.SMS_SENT&&wire.calls==1,"only verified SMS delivery enables OTP");
        login.requestSms("10000000000");ok(wire.calls==1,"no duplicate SMS send");
        ok(login.submitSms("bad")==NativeLogin.Stage.SMS_SENT&&wire.calls==1,"bad OTP format does not contact provider");
        ok(login.submitSms("000000")==NativeLogin.Stage.AUTHENTICATED&&wire.calls==2,"validate grant and expiry under fixture");
        login.submitSms("000000");ok(wire.calls==2,"no repeated OTP redemption");
        Mapping map=new Mapping(); BoundShowerGateway g=new BoundShowerGateway(login,map,wire);
        ok(g.get().roomId.equals("fixture-id"),"business read passes verified account context");
        ok(g.activate("fixture-id","00000000",1,null).decision==ShowerGateway.Decision.ACCEPTED,"adapter surfaces single validated mutation receipt");
        ok(g.cancel("fixture-id","00000000").decision==ShowerGateway.Decision.ACCEPTED,"adapter leaves cancellation interpretation to validated receipt");
        map.valid=false;rejects(()->g.get(),"2xx with malformed state is a failure");map.valid=true;
        int before=wire.calls;wire.down=true;rejects(()->g.activate("fixture-id","00000000",1,null),"indeterminate operation throws");
        ok(wire.calls==before+1,"write never retried by adapter");wire.down=false;
        wire.status=302;rejects(()->g.get(),"redirect not accepted");wire.status=401;rejects(()->g.get(),"401 invalidates session");
        ok(login.state()==NativeLogin.Stage.EXPIRED,"unauthorized clears previous grant");
        wire.status=200;before=wire.calls;rejects(()->g.get(),"invalid session cannot query");ok(wire.calls==before,"invalid session never contacted");
        login.reset();auth.challenge=true;login.requestSms("10000000000");now+=300_000;
        before=wire.calls;ok(login.submitSms("000000")==NativeLogin.Stage.EXPIRED&&wire.calls==before,"expired local OTP not submitted");
        login.reset();auth.challenge=true;auth.verified=false;
        ok(login.requestSms("10000000000")==NativeLogin.Stage.IDLE,"HTTP 200 without delivery evidence not success, definite rejection returns to phone entry");
        before=wire.calls;ok(wire.calls==before,"no automatic SMS retry without user action");
        login.reset();auth.challenge=true;auth.verified=true;login.requestSms("10000000000");auth.verified=false;
        ok(login.submitSms("000000")==NativeLogin.Stage.IDLE,"HTTP 200 without grant cannot authenticate, definite rejection returns to phone entry");
        ok(NativeLogin.production().state()==NativeLogin.Stage.IDLE,"production entry wires community login scheme");
        System.out.println(n+" native auth/transport assertions passed.");
    }
}
