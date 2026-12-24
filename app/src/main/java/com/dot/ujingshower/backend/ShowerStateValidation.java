package com.dot.ujingshower.backend;

import java.io.IOException;
import java.util.Map;

/** Pure interpretation of business data already obtained; never opens a connection. */
final class ShowerStateValidation {
    private ShowerStateValidation() {}
    static final class Status {
        final boolean active;
        final long expiresAtMillis;
        Status(boolean active, long expiresAtMillis) {
            this.active = active; this.expiresAtMillis = expiresAtMillis;
        }
    }

    // Do not silently truncate a fraction, wrap an oversized integer, treat null as zero,
    // or reinterpret booleans/objects as values. Some data fields are decimal strings.
    private static Long natural(Object value) {
        if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) {
            long n = ((Number) value).longValue();
            return n < 0 ? null : Long.valueOf(n);
        }
        if (!(value instanceof String)) return null;
        String s = (String)value;
        if (s.length() < 1 || s.length() > 19) return null;
        for (int i=0; i<s.length(); ++i) if (s.charAt(i)<'0' || s.charAt(i)>'9') return null;
        try { return Long.valueOf(s); } catch (NumberFormatException outOfRange) { return null; }
    }

    static int resultCode(Object value) throws IOException {
        if (!(value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long))
            throw new IOException("服务结果未明确，请刷新核对。");
        long n = ((Number)value).longValue();
        if (n < Integer.MIN_VALUE || n > Integer.MAX_VALUE) throw new IOException("服务结果超出范围，请刷新核对。");
        return (int)n;
    }

    static Status status(Map<String,Object> data, long sampledAt) throws IOException {
        Long st = data == null ? null : natural(data.get("status"));
        if (st == null) throw new IOException("没有读到明确的用水状态，请刷新。");
        Long ttl = natural(data.get("ttl"));
        if (st == 0L || st == 3L) {
            if (data.containsKey("ttl") && (ttl == null || ttl != 0L))
                throw new IOException("用水状态与剩余时间不一致，请刷新。");
            return new Status(false, 0L);
        }
        // 1 is the active value evidenced in this release's state fixtures.
        // Until additional statuses are documented, refuse to interpret them as active.
        if (st != 1L || ttl == null || ttl <= 0L || sampledAt < 0
                || ttl > (Long.MAX_VALUE - sampledAt) / 1000L)
            throw new IOException("用水状态或有效期无法确认，请刷新。");
        return new Status(true, sampledAt + ttl * 1000L);
    }

    static String code(Map<String,Object> data) throws IOException {
        Object raw = data == null ? null : data.get("code");
        if (!(raw instanceof String) || !((String)raw).matches("[0-9]{8}"))
            throw new IOException("未读到完整的八位用水码，请刷新。");
        // Never convert to a number: leading zeroes are part of the code.
        return (String)raw;
    }

    static int balance(Map<String,Object> data) {
        if (data == null) return -1;
        Long recharge = natural(data.get("rechargeBalance")), gift = natural(data.get("giftBalance"));
        if (recharge == null || gift == null || recharge > Integer.MAX_VALUE
                || gift > Integer.MAX_VALUE - recharge) return -1;
        return (int)(recharge + gift);
    }
}
