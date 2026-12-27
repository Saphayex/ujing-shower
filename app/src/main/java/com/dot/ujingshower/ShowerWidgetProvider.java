package com.dot.ujingshower;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;

import com.dot.ujingshower.backend.CommunityShowerGateway;
import com.dot.ujingshower.backend.NativeLogin;
import com.dot.ujingshower.backend.ShowerController;
import com.dot.ujingshower.backend.ShowerSnapshot;
import com.dot.ujingshower.ui.SessionStore;
import com.dot.ujingshower.ui.WidgetCodeStore;
import com.dot.ujingshower.ui.OpGate;

import java.util.Locale;

/**
 * Ticket-style home widget. State is published by the app; actions run the same
 * controller as the app. Activation and cancellation are two-step confirms.
 * The water code is never persisted long-term: revealing fetches it, auto-masks.
 */
public final class ShowerWidgetProvider extends AppWidgetProvider {
    static final String ACTION = "com.dot.ujingshower.WIDGET_ACTION";
    private static final String PREFS = "widget_state";

    /** Invalidate in-flight widget work (logout / session change). */
    public static void invalidateSession(Context context) {
        OpGate.invalidate(context);
        refreshAll(context);
    }

    public static void refreshAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, ShowerWidgetProvider.class));
        for (int id : ids) update(context, manager, id);
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) update(context, manager, id);
    }

    // Resize (incl. API 29/30 hosts without responsive RemoteViews): re-render
    // from trusted published state; options bundle is never trusted for sizing.
    @Override public void onAppWidgetOptionsChanged(Context context,
            AppWidgetManager manager, int id, android.os.Bundle options) {
        update(context, manager, id);
    }

    @Override public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (!ACTION.equals(intent.getAction())) return;
        final String op = intent.getStringExtra("op");
        final SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if ("hours1".equals(op) || "hours2".equals(op)) {
            prefs.edit().putInt("hours", "hours1".equals(op) ? 1 : 2).remove("confirm").apply();
            refreshAll(context);
            return;
        }
        if ("mask".equals(op)) {
            new WidgetCodeStore(context).clear();
            refreshAll(context);
            return;
        }
        if ("back".equals(op)) {
            prefs.edit().remove("confirm").apply();
            refreshAll(context);
            return;
        }
        if ("activate".equals(op) || "cancel".equals(op)) {
            if (!op.equals(prefs.getString("confirm", ""))) {
                prefs.edit().putString("confirm", op)
                        .putInt("confirmHours", prefs.getInt("hours", 1))
                        .putString("confirmRoom", prefs.getString("room", ""))
                        .putLong("confirmGen", OpGate.generation(context)).apply();
                refreshAll(context);
                return;
            }
            if (prefs.getLong("confirmGen", -1) != OpGate.generation(context)
                    || !java.util.Objects.equals(prefs.getString("confirmRoom", ""),
                            prefs.getString("room", ""))) {
                prefs.edit().remove("confirm").apply();
                refreshAll(context);
                return;
            }
            prefs.edit().remove("confirm").apply();
            refreshAll(context);
            runAsync(context, op);
            return;
        }
        if ("refresh".equals(op) || "reveal".equals(op)) {
            if ("reveal".equals(op)
                    && prefs.getLong("revealedUntil", 0) > System.currentTimeMillis()) {
                new WidgetCodeStore(context).clear();
                refreshAll(context);
                return;
            }
            runAsync(context, op);
        }
    }

    private void runAsync(final Context context, final String op) {
        if (!OpGate.tryAcquire()) return; // shared lock; no busy state left on failure
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean("busy", true).apply();
        refreshAll(context);
        final PendingResult result = goAsync();
        new Thread(() -> {
            SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            final long genAtStart = prefs.getLong("sessionGen", 0);
            try {
                NativeLogin login = NativeLogin.production(Build.BRAND, Build.MODEL);
                String[] saved = new SessionStore(context).load();
                boolean restored = false;
                if (saved != null) {
                    long cutoff = 0, sid = -1;
                    try { cutoff = Long.parseLong(saved[1]); } catch (NumberFormatException ignored) {}
                    if (saved.length > 4) {
                        try { sid = Long.parseLong(saved[4]); } catch (NumberFormatException ignored) {}
                    }
                    restored = login.restore(saved[0], cutoff, saved[2], saved[3], sid);
                }
                if (!restored) {
                    if (prefs.getLong("sessionGen", 0) == genAtStart) {
                        prefs.edit().putString("phase", "SESSION_INVALID").apply();
                    }
                    return;
                }
                CommunityShowerGateway gateway =
                        CommunityShowerGateway.production(login, Build.BRAND, Build.MODEL);
                String remembered = context.getSharedPreferences("view_preferences",
                        Context.MODE_PRIVATE).getString("shower_store_id", "");
                if (remembered != null && !remembered.isEmpty()) gateway.selectStore(remembered);
                ShowerController controller = ShowerController.real(gateway);
                ShowerSnapshot snap;
                // Controller write-guard requires a prior read in this instance.
                snap = controller.refresh();
                if ("activate".equals(op)) snap = controller.activate(prefs.getInt("confirmHours", prefs.getInt("hours", 1)));
                else if ("cancel".equals(op)) snap = controller.cancel();
                SharedPreferences.Editor edit = prefs.edit()
                        .putString("room", snap.room == null ? "" : snap.room)
                        .putInt("free", snap.available)
                        .putInt("balanceFen", snap.balanceFen)
                        .putString("phase", snap.phase.name())
                        .putLong("expiresAt", snap.expiresAtMillis)
                        .putLong("updatedAt", System.currentTimeMillis());
                if (("reveal".equals(op) || OpGate.alwaysShowCode(context))
                        && snap.code != null && snap.code.length() == 8) {
                    // No forced auto-mask: stays until tapped hidden, logout,
                    // session invalidation, or room switch. Encrypted at rest.
                    new WidgetCodeStore(context).save(snap.code, Long.MAX_VALUE);
                }
                if (prefs.getLong("sessionGen", 0) != genAtStart) {
                    // Logged out / session changed while in flight: drop stale result.
                    new WidgetCodeStore(context).clear();
                    return;
                }
                edit.apply();
                String sidNow = gateway.selectedStoreId();
                if (sidNow != null && !sidNow.isEmpty()) {
                    context.getSharedPreferences("view_preferences", Context.MODE_PRIVATE)
                            .edit().putString("shower_store_id", sidNow).apply();
                }
            } catch (RuntimeException ignored) {
                // Keep last published state with its timestamp.
            } finally {
                OpGate.release();
                prefs.edit().putBoolean("busy", false).apply();
                refreshAll(context);
                result.finish();
            }
        }).start();
    }

    private static PendingIntent actionIntent(Context context, String op, int requestCode) {
        Intent intent = new Intent(context, ShowerWidgetProvider.class)
                .setAction(ACTION).putExtra("op", op);
        return PendingIntent.getBroadcast(context, requestCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent openAppIntent(Context context, int id) {
        Intent open = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(context, 100 + id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void update(Context context, AppWidgetManager manager, int id) {
        try { updateInner(context, manager, id); }
        catch (RuntimeException e) {
            RemoteViews fallback = new RemoteViews(context.getPackageName(),
                    R.layout.widget_shower);
            fallback.setOnClickPendingIntent(R.id.w_primary, openAppIntent(context, id));
            manager.updateAppWidget(id, fallback);
        }
    }
    private static void updateInner(Context context, AppWidgetManager manager, int id) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        // Natural session expiry: never keep showing a cached code.
        String[] saved = new SessionStore(context).load();
        long cutoff = 0;
        if (saved != null && saved.length > 1) {
            try { cutoff = Long.parseLong(saved[1]); } catch (NumberFormatException ignored) {}
        }
        if (saved == null || (cutoff > 0 && cutoff <= System.currentTimeMillis())) {
            if (prefs.getString("phase", "").length() > 0
                    || prefs.getLong("revealedUntil", 0) > 0) {
                OpGate.invalidate(context);
                prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            }
        }
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_shower);
        boolean darkMode = (context.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        int onAccent = darkMode ? 0xff06372a : 0xffffffff;
        int textColor = darkMode ? 0xffe4f2ec : 0xff123b32;
        String room = prefs.getString("room", "");
        String phase = prefs.getString("phase", "");
        String confirm = prefs.getString("confirm", "");
        boolean busy = prefs.getBoolean("busy", false);
        boolean active = "ACTIVE".equals(phase);
        long expiresAt = prefs.getLong("expiresAt", 0);
        boolean expired = active && expiresAt > 0 && expiresAt <= System.currentTimeMillis();
        int hours = prefs.getInt("hours", 1);
        int free = prefs.getInt("free", -1);
        int balanceFen = prefs.getInt("balanceFen", -1);

        views.setTextViewText(R.id.w_name, room.isEmpty() ? "洗浴快捷" : room);
        views.setTextViewText(R.id.w_sub,
                "空闲 " + (free >= 0 ? String.valueOf(free) : "—")
                        + "  余额 " + (balanceFen >= 0
                        ? String.format(Locale.ROOT, "¥%.2f", balanceFen / 100.0) : "—"));
        String status = busy ? "处理中" : expired ? "已到期" : active ? "已激活"
                : "READY".equals(phase) ? "待激活"
                : "LOW_BALANCE".equals(phase) ? "小票不足"
                : "SESSION_INVALID".equals(phase) ? "登录失效" : "状态未知";
        if ("activate".equals(confirm)) status = "确认激活？";
        if ("cancel".equals(confirm)) status = "取消本次激活？";
        views.setTextViewText(R.id.w_state, status);
        String big;
        if (busy) big = "请稍候";
        else if (active && !expired && expiresAt > 0) {
            long sec = Math.max(0, (expiresAt - System.currentTimeMillis() + 999) / 1000);
            big = sec >= 3600
                    ? String.format(Locale.ROOT, "%d:%02d:%02d", sec / 3600, (sec / 60) % 60, sec % 60)
                    : String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60);
        } else if (expired) big = "00:00";
        else if ("READY".equals(phase)) big = hours + " 小时";
        else big = "—";
        views.setTextViewText(R.id.w_time, big);
        if (active && !expired && !busy && expiresAt > 0) {
            views.setViewVisibility(R.id.w_time, View.GONE);
            views.setViewVisibility(R.id.w_timer, View.VISIBLE);
            views.setChronometerCountDown(R.id.w_timer, true);
            views.setChronometer(R.id.w_timer,
                    android.os.SystemClock.elapsedRealtime()
                            + Math.max(0, expiresAt - System.currentTimeMillis()),
                    null, true);
        } else {
            views.setViewVisibility(R.id.w_time, View.VISIBLE);
            views.setViewVisibility(R.id.w_timer, View.GONE);
        }

        boolean revealed = prefs.getLong("revealedUntil", 0) > System.currentTimeMillis();
        String code = revealed ? new WidgetCodeStore(context).load() : "";
        if (code.length() != 8) revealed = false;
        WidgetCodePresentation.bind(views, code);
        views.setOnClickPendingIntent(R.id.w_code, actionIntent(context, "reveal", 1));
        views.setOnClickPendingIntent(R.id.w_code_hint, actionIntent(context, "reveal", 1));
        views.setOnClickPendingIntent(R.id.w_code_area, actionIntent(context, "reveal", 1));
        views.setTextViewText(R.id.w_code_hint, revealed ? "用水码　点按隐藏" : "用水码　点按显示");
        views.setOnClickPendingIntent(R.id.w_refresh, actionIntent(context, "refresh", 2));
        views.setOnClickPendingIntent(R.id.w_name, openAppIntent(context, id));

        if (!confirm.isEmpty()) {
            views.setViewVisibility(R.id.w_durations, View.GONE);
            views.setViewVisibility(R.id.w_confirm, View.VISIBLE);
            views.setViewVisibility(R.id.w_info, View.GONE);
            views.setTextViewText(R.id.w_confirm,
                    "activate".equals(confirm) ? "确认激活" : "确认取消");
            views.setOnClickPendingIntent(R.id.w_confirm, actionIntent(context, confirm, 3));
            views.setTextViewText(R.id.w_primary, "返回");
            views.setOnClickPendingIntent(R.id.w_primary, actionIntent(context, "back", 4));
        } else {
            views.setViewVisibility(R.id.w_durations, View.VISIBLE);
            views.setViewVisibility(R.id.w_confirm, View.GONE);
            views.setViewVisibility(R.id.w_info, View.GONE);
            views.setTextViewText(R.id.w_dur1, "1 小时");
            views.setTextViewText(R.id.w_dur2, "2 小时");
            views.setInt(R.id.w_dur1, "setBackgroundResource",
                    hours == 1 ? R.drawable.u_btn_primary : R.drawable.u_btn_ghost);
            views.setInt(R.id.w_dur2, "setBackgroundResource",
                    hours == 2 ? R.drawable.u_btn_primary : R.drawable.u_btn_ghost);
            views.setTextColor(R.id.w_dur1, hours == 1 ? onAccent : textColor);
            views.setTextColor(R.id.w_dur2, hours == 2 ? onAccent : textColor);
            views.setOnClickPendingIntent(R.id.w_dur1, actionIntent(context, "hours1", 5));
            views.setOnClickPendingIntent(R.id.w_dur2, actionIntent(context, "hours2", 6));
            if (busy) {
                views.setTextViewText(R.id.w_primary, "处理中");
                views.setOnClickPendingIntent(R.id.w_primary, actionIntent(context, "back", 4));
            } else if (active && !expired) {
                views.setTextViewText(R.id.w_primary, "取消激活");
                views.setOnClickPendingIntent(R.id.w_primary, actionIntent(context, "cancel", 7));
            } else if ("READY".equals(phase)) {
                views.setTextViewText(R.id.w_primary, "激活");
                views.setOnClickPendingIntent(R.id.w_primary, actionIntent(context, "activate", 8));
            } else if ("SESSION_INVALID".equals(phase)) {
                views.setTextViewText(R.id.w_primary, "去登录");
                views.setOnClickPendingIntent(R.id.w_primary, openAppIntent(context, id));
            } else {
                views.setTextViewText(R.id.w_primary, "查询状态");
                views.setOnClickPendingIntent(R.id.w_primary, actionIntent(context, "refresh", 2));
            }
        }
        // Presentation only. The ticket and its perforation scale in the launcher, not here.
        // No bitmap in the binder payload. Preserve the provider's existing PendingIntents.
        if (confirm.isEmpty()) {
            boolean chooseDuration = !busy && "READY".equals(phase);
            views.setViewVisibility(R.id.w_durations, chooseDuration ? View.VISIBLE : View.GONE);
            views.setViewVisibility(R.id.w_info, chooseDuration ? View.GONE : View.VISIBLE);
            if (!chooseDuration) {
                String note = busy ? "正在处理，请稍候"
                        : expired ? "已到期，可查询状态"
                        : active && expiresAt > 0
                            ? new java.text.SimpleDateFormat("HH:mm", Locale.ROOT)
                                .format(new java.util.Date(expiresAt)) + " 到期"
                        : active ? "到期时间待同步"
                        : "SESSION_INVALID".equals(phase) ? "请在应用中登录"
                        : "LOW_BALANCE".equals(phase) ? "请在应用中查看小票"
                        : "请刷新查看状态";
                views.setTextViewText(R.id.w_info, note);
            }
        }
        RemoteViews compact = new RemoteViews(views);
        compact.setTextViewText(R.id.w_code_hint, revealed ? "点按隐藏" : "点按显示");
        manager.updateAppWidget(id, WidgetCodePresentation.responsive(views, compact));
    }
}
