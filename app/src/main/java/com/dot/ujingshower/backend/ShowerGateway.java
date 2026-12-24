package com.dot.ujingshower.backend;

/**
 * Contract for an authorized provider adapter, NOT a vendor transport/API specification.
 * The project includes only an in-memory, offline demonstration implementation.
 * Never provide user-supplied endpoints, token-import or arbitrary web credentials.
 */
public interface ShowerGateway {
    /** Read-only, authoritative status for the current authenticated user and selected bathroom. */
    Record get() throws Exception;
    /**
     * One user action. Target is the room + code pair that the user reviewed. If the provider
     * returns a warning, it supplies a separately bound ticket, not purchase authorization.
     * Adapters must not transport-retry writes and must validate all vendor response fields.
     */
    Receipt activate(String roomId, String code, int hours, String confirmationTicket) throws Exception;
    Receipt cancel(String roomId, String code) throws Exception;
    default String lastError(){return "";}

    final class Record {
        public final String roomId, site, room, code;
        public final boolean active;
        public final int available, total, balanceFen;
        public final long expiresAtMillis;
        public Record(String roomId, String site, String room, String code, boolean active,
                      long expiresAtMillis, int available, int total, int balanceFen) {
            this.roomId=roomId; this.site=site; this.room=room; this.code=code;
            this.active=active; this.expiresAtMillis=expiresAtMillis; this.available=available;
            this.total=total; this.balanceFen=balanceFen;
        }
    }
    enum Decision { ACCEPTED, LOW_BALANCE, REJECTED }
    final class Receipt {
        public final Decision decision;
        public final String confirmationTicket;
        private Receipt(Decision decision, String ticket) {
            this.decision=decision; this.confirmationTicket=ticket;
        }
        public static Receipt accepted() { return new Receipt(Decision.ACCEPTED, ""); }
        public static Receipt warning(String ticket) { return new Receipt(Decision.LOW_BALANCE,ticket); }
        public static Receipt rejected() { return new Receipt(Decision.REJECTED,""); }
    }
}
