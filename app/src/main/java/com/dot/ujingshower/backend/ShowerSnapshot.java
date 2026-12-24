package com.dot.ujingshower.backend;

/** Immutable, intentionally has no toString() containing a user's code. Epoch dates are milliseconds. */
public final class ShowerSnapshot {
    public enum Phase { OFFICIAL_HANDOFF, READY, LOW_BALANCE, ACTIVE, UNKNOWN, BUSY }
    public final boolean demo;
    public final Phase phase;
    public final String site, room, code, message;
    public final int available, total, balanceFen;
    public final long expiresAtMillis;
    ShowerSnapshot(boolean demo, Phase phase, String site, String room, String code, String message,
                   int available, int total, int balanceFen, long expiresAtMillis) {
        this.demo = demo; this.phase = phase; this.site = site; this.room = room;
        this.code = code; this.message = message; this.available = available; this.total = total;
        this.balanceFen = balanceFen; this.expiresAtMillis = expiresAtMillis;
    }
}
