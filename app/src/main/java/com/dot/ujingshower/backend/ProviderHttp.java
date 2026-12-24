package com.dot.ujingshower.backend;

import java.io.*;
import java.net.*;

import java.util.*;
import javax.net.ssl.HttpsURLConnection;

/** Internal, deliberately not constructible from UI/Intent configuration. */
final class ProviderHttp {
    static final String HOST="phoenix.ujing.online";
    static final int MAX=128*1024;
    private static final java.util.Set<String> HEADER_ALLOW=new java.util.HashSet<>(java.util.Arrays.asList(
        "Authorization","X-Client-Id","x-app-code","x-app-version","x-mobile-brand","x-mobile-model",
        "x-mobile-id","weex-version","User-Agent"));
    interface Exchange { Reply once(Request request) throws IOException; }
    static final class Request {
        final String verb,path; final byte[] json; final Map<String,String> headers;
        Request(String verb,String path,byte[] json,Map<String,String> headers){
            if(!("GET".equals(verb)||"POST".equals(verb)))throw bad();
            validate(path);
            if(json==null||json.length>MAX||"GET".equals(verb)&&json.length!=0||headers==null)throw bad();
            Map<String,String> h=new HashMap<>();
            for(Map.Entry<String,String> e:headers.entrySet()){
                String k=e.getKey(),v=e.getValue();
                if(!HEADER_ALLOW.contains(k)||v==null||v.length()>8192||(v.isEmpty()&&!"x-mobile-id".equals(k)))throw bad();
                for(char c:v.toCharArray())if(c<32||c>126)throw bad();
                h.put(k,v);
            }
            this.verb=verb;this.path=path;this.json=json.clone();this.headers=Collections.unmodifiableMap(h);
        }
        void destroy(){Arrays.fill(json,(byte)0);}
    }
    static final class Reply{
        final int status;final byte[] data;
        Reply(int status,byte[] data){
            if(status<100||status>599||data==null||data.length>MAX)throw bad();
            this.status=status;this.data=data;
        }
        void destroy(){Arrays.fill(data,(byte)0);}
    }
    private static IllegalArgumentException bad(){return new IllegalArgumentException("Invalid provider request or response");}
    private static void validate(String path){
        if(path==null||path.length()>1024)throw bad();
        // Generic routes carry no query/fragment. The single exception is the SMS
        // captcha route from the reference scheme, whose parameters are fixed-shape:
        // an 11-digit mobile, type 1|3 and the documented AFS_SWITCH_OFF placeholders.
        // OTPs and session tokens must never appear in URLs.
        if(path.matches("/api/v1/v1/captcha\\?mobile=1[0-9]{10}&type=[13]"
                +"&sessionId=AFS_SWITCH_OFF&token=AFS_SWITCH_OFF&sig=AFS_SWITCH_OFF"))return;
        // Read-only shower/balance routes from the reference scheme, fixed-shape parameters only.
        if(path.matches("/api/v1/(shower/(serviceSubject/store|user/status|showerCode)"
                +"|bill/user/balance)\\?serviceSubjectId=[0-9]{1,12}"))return;
        if(path.matches("/api/v1/shower/store/realtime\\?storeId=[A-Za-z0-9_-]{1,64}"))return;
        if(path.matches("/api/v1/stores/near\\?lat=[0-9.]+&lont=[0-9.]+&page=[0-9]+&size=[0-9]+&scope=[0-9]+&mode=(DA|BA)"))return;
        if(!path.matches("/[A-Za-z0-9_-]+(?:/[A-Za-z0-9_-]+)*/?"))throw bad();
    }
    static URL endpoint(String path)throws MalformedURLException{
        validate(path);return new URL("https",HOST,-1,path);
    }
    interface Open { HttpsURLConnection url(URL url) throws IOException; }
    static final class Https implements Exchange {
        private final Open open;
        Https(){this(url->(HttpsURLConnection)url.openConnection());}
        Https(Open open){if(open==null)throw bad();this.open=open;}
        public Reply once(Request r)throws IOException{
            if(CookieHandler.getDefault()!=null)
                throw new IOException("Shared authentication context not allowed");
            HttpsURLConnection c=open.url(endpoint(r.path));
            try{
                c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setAllowUserInteraction(false);
                c.setConnectTimeout(8000);c.setReadTimeout(12000);c.setRequestMethod(r.verb);
                c.setRequestProperty("Accept","application/json");c.setRequestProperty("Cache-Control","no-store");
                c.setRequestProperty("Accept-Encoding","identity");
                for(Map.Entry<String,String> h:r.headers.entrySet())c.setRequestProperty(h.getKey(),h.getValue());
                if("POST".equals(r.verb)){
                    c.setDoOutput(true);c.setFixedLengthStreamingMode(r.json.length);
                    c.setRequestProperty("Content-Type","application/json; charset=utf-8");
                    try(OutputStream o=c.getOutputStream()){o.write(r.json);}
                }
                int status=c.getResponseCode();
                if(status>=300&&status<400)throw new IOException("Provider redirect declined");
                // Do not persist or expose raw error bodies; callers distinguish 401/403 etc by status.
                if(status<200||status>=300)return new Reply(status,new byte[0]);
                if(c.getContentLengthLong()>MAX)throw new IOException("Provider response too large");
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()){byte[] buf=new byte[4096];int n;
                    while((n=in.read(buf))!=-1){if(n>MAX-out.size())throw new IOException("Provider response too large");out.write(buf,0,n);}
                    Arrays.fill(buf,(byte)0);
                }
                return new Reply(status,out.toByteArray());
            }finally{c.disconnect();}
        }
    }
    private ProviderHttp(){}
}
