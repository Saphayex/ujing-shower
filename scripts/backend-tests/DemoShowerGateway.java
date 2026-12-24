package com.dot.ujingshower.backend;

/** Offline synthetic fixture. No user data, account, radio, or network access. */
final class DemoShowerGateway implements ShowerGateway {
    static final String ROOM = "demo-only-room";
    static final String SAMPLE = "00000000";
    private final TimeSource time;
    private long end, sequence;
    private String awaiting;
    private int requested;
    DemoShowerGateway(TimeSource time) { this.time=time; }
    public synchronized Record get() {
        boolean active=end>time.now();
        return new Record(ROOM, "西北农林科技大学·南校区", "男生浴室-一楼",
            SAMPLE, active, active?end:0L, 31, 90, 250);
    }
    public synchronized Receipt activate(String id, String code, int hours, String ticket) {
        if(!ROOM.equals(id)||!SAMPLE.equals(code)||hours<1||hours>2||end>time.now())
            return Receipt.rejected();
        if(ticket==null||ticket.isEmpty()) {
            awaiting="demo-warning-"+(++sequence); requested=hours;
            return Receipt.warning(awaiting);
        }
        if(!ticket.equals(awaiting)||hours!=requested) return Receipt.rejected();
        awaiting=null; requested=0; end=time.now()+hours*3600000L;
        return Receipt.accepted();
    }
    public synchronized Receipt cancel(String id,String code) {
        if(!ROOM.equals(id)||!SAMPLE.equals(code)||end<=time.now()) return Receipt.rejected();
        end=0; awaiting=null; requested=0; return Receipt.accepted();
    }
}
