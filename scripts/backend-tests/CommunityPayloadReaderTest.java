package com.dot.ujingshower.backend;
import java.util.*;
public final class CommunityPayloadReaderTest{
    static int passed;
    static Map<String,Object> m(Object... a){Map<String,Object> r=new LinkedHashMap<>();for(int i=0;i<a.length;i+=2)r.put((String)a[i],a[i+1]);return r;}
    static void check(boolean b,String label){if(!b)throw new AssertionError(label);passed++;System.out.println("PASS "+label);}
    static void reject(Runnable r,String label){try{r.run();}catch(IllegalArgumentException expected){check(true,label);return;}throw new AssertionError(label);}
    public static void main(String[] a) {
        check(CommunityPayloadReader.fixedCode(m("code","00000000")).equals("00000000"),"fixed mock code preserves leading zeros");
        reject(()->CommunityPayloadReader.fixedCode(m("code",12345678)),"numeric values cannot erase code prefix");
        reject(()->CommunityPayloadReader.fixedCode(m("code","无效的用水码")),"non-numeric code rejected");
        CommunityPayloadReader.Room r=CommunityPayloadReader.rooms(m("stores",Arrays.asList(m("id",123,"name","测试浴室","free","2","busy",3,"fault",1)))).get(0);
        check(r.available==2&&r.total==6&&r.id.equals("123"),"derive capacity from complete explicit breakdown");
        r=CommunityPayloadReader.rooms(m("storeList",Arrays.asList(m("storeId","x","storeName","备用","idle",1)))).get(0);
        check(r.total==-1&&r.available==1,"missing busy and fault are not zero");
        check(CommunityPayloadReader.rooms(m("list",Collections.emptyList())).isEmpty(),"confirmed empty list not missing");
        reject(()->CommunityPayloadReader.rooms(m()),"missing room list is not an empty list");
        Map<String,Object> rr=m("id","dup","name","demo");
        reject(()->CommunityPayloadReader.rooms(m("stores",Arrays.asList(rr,rr))),"ambiguous duplicate room rejected");
        reject(()->CommunityPayloadReader.rooms(m("stores",Arrays.asList(m("name","X","id","1","free",9,"total",2)))),"incorrect occupancy rejected");
        CommunityPayloadReader.Wallet w=CommunityPayloadReader.wallet(m("rechargeBalance",150,"giftBalance",20,"channelBalance",80));
        check(w.knownComponentSumFen()==170&&w.channelFen==80&&w.reportedFen==-1,"wallet components separated from tickets");
        check(CommunityPayloadReader.wallet(m("rechargeBalance",0)).knownComponentSumFen()==-1,"missing gift amount remains unknown");
        reject(()->CommunityPayloadReader.wallet(m("rechargeBalance",12.9)),"fractional fen not silently rounded");
        reject(()->CommunityPayloadReader.wallet(m("balance","9999999999")),"out of range fen rejected");
        CommunityPayloadReader.StatusObservation s=CommunityPayloadReader.observation(m("status",27,"ttl",880,"codeMinHours",1,"codeDefaultHours",2,"codeMaxHours",4));
        check(s.rawStatus==27&&s.remainingSeconds==880&&s.defaultHours==2,"unfamiliar numeric state retained, never turned into successful activation");
        check(CommunityPayloadReader.observation(m("status",0)).remainingSeconds==-1,"missing TTL remains unknown");
        reject(()->CommunityPayloadReader.observation(m("ttl",60)),"missing state not assumed inactive");
        reject(()->CommunityPayloadReader.observation(m("status",1,"codeMinHours",3,"codeMaxHours",2)),"inconsistent duration policy rejected");
        System.out.println(passed+" parsing assertions passed.");
    }
}
