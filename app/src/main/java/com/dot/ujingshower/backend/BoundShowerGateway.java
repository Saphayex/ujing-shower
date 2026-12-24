package com.dot.ujingshower.backend;

import java.io.IOException;

/**
 * Network implementation for an authenticated provider-defined binding. It has no user-facing
 * token constructor. Supplier route/receipt/status mappings must be verified for the registered
 * client before installation; there is deliberately no anonymous or alternate request profile.
 * Wrap in ShowerController so every write is bound to a visible target and read back.
 */
final class BoundShowerGateway implements ShowerGateway {
    enum Op{ READ, ACTIVATE, CANCEL }
    interface Mapping{
        boolean verifiedForThisApplication();
        ProviderHttp.Request build(Op op,NativeLogin.Grant grant,String room,String code,int hours,String warningTicket);
        Record validateStatus(NativeLogin.Grant account,ProviderHttp.Reply reply);
        Receipt validateMutation(Op op,NativeLogin.Grant account,ProviderHttp.Reply reply);
    }
    private final NativeLogin login; private final NativeLogin.Grant account;
    private final Mapping mapping;private final ProviderHttp.Exchange exchange;
    BoundShowerGateway(NativeLogin login,Mapping mapping,ProviderHttp.Exchange exchange){
        if(login==null||mapping==null||exchange==null||!mapping.verifiedForThisApplication())
            throw new IllegalArgumentException("Missing approved business integration");
        this.login=login;this.mapping=mapping;this.exchange=exchange;
        account=login.currentGrant();if(account==null)throw new IllegalStateException("Sign-in required");
    }
    private void check()throws IOException{
        if(account!=login.currentGrant())throw new IOException("Provider session changed or expired");
    }
    private Object call(Op op,String room,String code,int hours,String ticket)throws Exception{
        // Serialize logout/account changes with the request and response validation. Call on worker.
        synchronized(login){
            check();ProviderHttp.Request req=null;ProviderHttp.Reply rep=null;
            try{
                req=mapping.build(op,account,room,code,hours,ticket);
                if(req==null||op!=Op.READ&&!"POST".equals(req.verb))throw new IOException();
                rep=exchange.once(req);
                if(rep.status==401||rep.status==403){login.invalidate();throw new IOException();}
                if(rep.status<200||rep.status>=300)throw new IOException();
                check();
                Object val=op==Op.READ?mapping.validateStatus(account,rep):mapping.validateMutation(op,account,rep);
                if(val==null)throw new IOException();
                return val;
            }catch(Exception ignored){throw new IOException("Provider action failed or needs reconciliation");}
            finally{if(req!=null)req.destroy();if(rep!=null)rep.destroy();}
        }
    }
    public Record get()throws Exception{return (Record)call(Op.READ,null,null,0,null);}
    public Receipt activate(String roomId,String code,int hours,String ticket)throws Exception{
        if(roomId==null||roomId.trim().isEmpty()||code==null||!code.matches("[0-9]{8}")||hours<1||hours>2)
            throw new IOException("Invalid activation target");
        return(Receipt)call(Op.ACTIVATE,roomId,code,hours,ticket);
    }
    public Receipt cancel(String roomId,String code)throws Exception{
        if(roomId==null||roomId.trim().isEmpty()||code==null||!code.matches("[0-9]{8}"))
            throw new IOException("Invalid cancellation target");
        return(Receipt)call(Op.CANCEL,roomId,code,0,null);
    }
}
