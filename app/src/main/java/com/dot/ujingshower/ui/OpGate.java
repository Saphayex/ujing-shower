package com.dot.ujingshower.ui;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.concurrent.atomic.AtomicBoolean;

/** Shared operation lock + session generation for main UI and widget. */
public final class OpGate {
    private static final AtomicBoolean BUSY = new AtomicBoolean(false);
    private OpGate() {}

    public static boolean tryAcquire() { return BUSY.compareAndSet(false, true); }
    public static void release() { BUSY.set(false); }
    public static boolean busy() { return BUSY.get(); }

    public static long generation(Context ctx) {
        return prefs(ctx).getLong("sessionGen", 0);
    }

    /** Bump generation and clear widget cache; in-flight results become stale. */
    public static long invalidate(Context ctx) {
        SharedPreferences p = prefs(ctx);
        long gen = p.getLong("sessionGen", 0) + 1;
        boolean always = p.getBoolean("alwaysShowCode", false);
        p.edit().clear().putLong("sessionGen", gen)
                .putBoolean("alwaysShowCode", always).apply();
        new WidgetCodeStore(ctx).clear();
        return gen;
    }

    public static boolean alwaysShowCode(Context ctx) {
        return prefs(ctx).getBoolean("alwaysShowCode", false);
    }

    public static void setAlwaysShowCode(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("alwaysShowCode", on).apply();
        if (!on) new WidgetCodeStore(ctx).clear();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("widget_state", Context.MODE_PRIVATE);
    }
}
