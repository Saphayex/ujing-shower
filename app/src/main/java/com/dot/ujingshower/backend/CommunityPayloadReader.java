package com.dot.ujingshower.backend;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read-only normalizer for data shapes observed in a public community client. Not a login,
 * credential, authorization or network implementation. Never make a write decision from a parsed
 * offline record. Safe to call after a future authorized SDK separately authenticates the user and
 * validates the provider envelope. Failure messages intentionally omit all values.
 */
public final class CommunityPayloadReader {
    private CommunityPayloadReader(){}
    private static IllegalArgumentException bad(){return new IllegalArgumentException("资料字段不完整或不一致");}
    private static Object first(Map<?,?> m,String... names) {
        if(m==null)throw bad();
        for(String k:names)if(m.containsKey(k))return m.get(k);
        return null;
    }
    private static String label(Object o) {
        if(!(o instanceof String)||((String)o).trim().isEmpty())throw bad();
        return ((String)o).trim();
    }
    private static String id(Object o) {
        if(o instanceof Integer||o instanceof Long||o instanceof Short){
            long v=((Number)o).longValue();if(v<0)throw bad();return Long.toString(v);
        }
        return label(o);
    }
    private static int n(Object o) {
        if(o==null)return -1;
        if(!(o instanceof Integer||o instanceof Short||o instanceof Long||o instanceof String))throw bad();
        String t=o.toString();
        if(t.isEmpty()||t.length()>10)throw bad();
        long x=0;
        for(int i=0;i<t.length();i++){char c=t.charAt(i);if(c<'0'||c>'9')throw bad();x=x*10+(c-'0');}
        if(x>Integer.MAX_VALUE)throw bad();return(int)x;
    }
    private static int optional(Map<?,?> m,String... names){return n(first(m,names));}
    private static int sum(int x,int y){long z=(long)x+y;if(z>Integer.MAX_VALUE)throw bad();return(int)z;}
    /** An unknown fixed code is not zero, and leading zeroes are significant. */
    public static String fixedCode(Map<?,?> data){
        Object raw=first(data,"code");if(!(raw instanceof String))throw bad();
        String s=(String)raw;if(s.length()!=8)throw bad();
        for(int i=0;i<8;i++)if(s.charAt(i)<'0'||s.charAt(i)>'9')throw bad();return s;
    }

    public static final class Room{
        public final String id,name; public final int available,total;
        private Room(String id,String name,int a,int t){this.id=id;this.name=name;available=a;total=t;}
    }
    /** IDs are application data, not addresses; this method never implicitly selects a room. */
    public static List<Room> rooms(Map<?,?> data){
        Object o=first(data,"stores","storeList","list","data");
        if(!(o instanceof List))throw bad();
        List<Room> out=new ArrayList<>();Set<String> ids=new HashSet<>();
        for(Object raw:(List<?>)o){
            if(!(raw instanceof Map))throw bad();Map<?,?> row=(Map<?,?>)raw;
            String rid=id(first(row,"id","storeId")),name=label(first(row,"name","storeName"));
            if(!ids.add(rid))throw bad();
            int free=optional(row,"free","idle"),total=optional(row,"total","num");
            int busy=optional(row,"busy"),fault=optional(row,"fault");
            if(total<0&&free>=0&&busy>=0&&fault>=0)total=sum(sum(free,busy),fault);
            if(total>=0&&free>total)throw bad();
            out.add(new Room(rid,name,free,total));
        }
        return Collections.unmodifiableList(out);
    }
    public static final class Wallet {
        /** Components and total are in fen, unknown = -1. Not necessarily store-redeemable tickets. */
        public final int rechargeFen,giftFen,channelFen,reportedFen;
        private Wallet(int r,int g,int c,int x){rechargeFen=r;giftFen=g;channelFen=c;reportedFen=x;}
        /** Only report a component sum if both components were explicitly supplied. */
        public int knownComponentSumFen(){return rechargeFen<0||giftFen<0?-1:sum(rechargeFen,giftFen);}
    }
    public static Wallet wallet(Map<?,?> data){
        return new Wallet(optional(data,"rechargeBalance"),optional(data,"giftBalance"),
            optional(data,"channelBalance"),optional(data,"balance","availableBalance","totalBalance"));
    }
    public static final class StatusObservation{
        /** Original status number; this is NOT an authoritative ACTIVE/INACTIVE flag. */
        public final int rawStatus,remainingSeconds,minHours,defaultHours,maxHours;
        private StatusObservation(int s,int t,int min,int def,int max){
            rawStatus=s;remainingSeconds=t;minHours=min;defaultHours=def;maxHours=max;
        }
    }
    public static StatusObservation observation(Map<?,?> data){
        int s=optional(data,"status"),ttl=optional(data,"ttl"),min=optional(data,"codeMinHours"),
            def=optional(data,"codeDefaultHours"),max=optional(data,"codeMaxHours");
        if(s<0||min==0||def==0||max==0||min>=0&&max>=0&&min>max||
            def>=0&&(min>=0&&min>def||max>=0&&def>max))throw bad();
        return new StatusObservation(s,ttl,min,def,max);
    }
}
