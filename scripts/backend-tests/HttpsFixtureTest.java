package com.dot.ujingshower.backend;
import java.io.*;
import java.net.*;
import java.security.cert.Certificate;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
public final class HttpsFixtureTest{
    static int passed;
    static void ok(boolean b,String m){if(!b)throw new AssertionError(m);passed++;System.out.println("PASS "+m);}
    interface Trial{void run()throws IOException;}
    static void fails(Trial t,String m){try{t.run();}catch(IOException e){ok(true,m);return;}throw new AssertionError(m);}
    static final class Conn extends HttpsURLConnection{
        boolean closed=false; byte[] response;int status=200;ByteArrayOutputStream out=new ByteArrayOutputStream();
        int reads;boolean unknownLength;
        Conn(URL u,byte[] b){super(u);response=b;}
        public void disconnect(){closed=true;}
        public boolean usingProxy(){return false;}
        public void connect(){}
        public String getCipherSuite(){return "fixture";}
        public Certificate[] getLocalCertificates(){return new Certificate[0];}
        public Certificate[] getServerCertificates(){return new Certificate[0];}
        public OutputStream getOutputStream(){return out;}
        public InputStream getInputStream(){reads++;return new ByteArrayInputStream(response);}
        public long getContentLengthLong(){return unknownLength?-1:response.length;}
        public int getResponseCode(){return status;}
        public int fixedLength(){return fixedContentLength;}
    }
    public static void main(String[] ignored)throws Exception{
        final URL origin=ProviderHttp.endpoint("/fixture/transport");final Conn[] next={new Conn(origin,new byte[]{7})};final int[] count={0};
        ProviderHttp.Https x=new ProviderHttp.Https(u->{if(!u.toExternalForm().equals(origin.toExternalForm()))throw new AssertionError("Unexpected endpoint");count[0]++;return next[0];});
        ProviderHttp.Request r=new ProviderHttp.Request("POST","/fixture/transport",new byte[]{1,2},Collections.singletonMap("X-Client-Id","test-no-credential"));
        ProviderHttp.Reply reply=x.once(r);Conn c=next[0];ok(reply.status==200&&reply.data.length==1&&reply.data[0]==7,"HTTPS transport returned observed bytes");
        ok(!c.getInstanceFollowRedirects()&&!c.getUseCaches()&&!c.getAllowUserInteraction(),"redirects cache and interactive authentication disabled");
        ok("POST".equals(c.getRequestMethod())&&c.getDoOutput()&&c.fixedLength()==2&&Arrays.equals(c.out.toByteArray(),r.json),"single fixed-length POST payload");
        ok(c.getConnectTimeout()>0&&c.getReadTimeout()>0&&c.closed,"bounded operation closes connection");
        ok("no-store".equals(c.getRequestProperty("Cache-Control"))&&"identity".equals(c.getRequestProperty("Accept-Encoding")),"no response caching or decompression");
        next[0]=new Conn(origin,new byte[]{65});next[0].status=302;fails(()->x.once(r),"redirect rejected at actual transport");
        ok(next[0].reads==0&&next[0].closed&&count[0]==2,"redirect body not read, second request not followed");
        next[0]=new Conn(origin,new byte[]{42});next[0].status=401;reply=x.once(r);
        ok(reply.data.length==0&&reply.status==401&&next[0].reads==0,"error body never returned or logged");
        next[0]=new Conn(origin,new byte[ProviderHttp.MAX+1]);fails(()->x.once(r),"oversize declared length declined");
        next[0]=new Conn(origin,new byte[ProviderHttp.MAX+1]);next[0].unknownLength=true;fails(()->x.once(r),"oversize streaming reply declined");
        ok(next[0].closed&&count[0]==5,"one connection opened per call; all closed");
        r.destroy();ok(r.json[0]==0&&r.json[1]==0,"request byte buffers can be erased");
        System.out.println(passed+" HTTP boundary assertions passed.");
    }
}
