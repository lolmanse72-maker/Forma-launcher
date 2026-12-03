package ua.dot.forma;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/** Owns no notification data. UI reads a short, ephemeral snapshot only while visible. */
public final class FormaNotificationListener extends NotificationListenerService {
    private static volatile FormaNotificationListener connected;
    private static final CopyOnWriteArrayList<Runnable> observers = new CopyOnWriteArrayList<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean updateQueued = new AtomicBoolean();

    public static final class Row {
        public final String key, app, title, body;
        public final long time;
        public final boolean dismissible;
        public final PendingIntent open;
        Row(String key, String app, String title, String body, long time, boolean dismissible, PendingIntent open) {
            this.key = key; this.app = app; this.title = title; this.body = body;
            this.time = time; this.dismissible = dismissible; this.open = open;
        }
    }

    static void watch(Runnable observer) { observers.addIfAbsent(observer); }
    static void unwatch(Runnable observer) { observers.remove(observer); }
    static boolean ready() { return connected != null; }
    static void rebind(Context context) {
        try { requestRebind(new ComponentName(context, FormaNotificationListener.class)); }
        catch (RuntimeException ignored) {}
    }
    private static void changed() {
        if (observers.isEmpty() || !updateQueued.compareAndSet(false, true)) return;
        main.post(() -> {
            updateQueued.set(false);
            for (Runnable watcher : observers) watcher.run();
        });
    }
    @Override public void onListenerConnected() { connected = this; changed(); }
    @Override public void onListenerDisconnected() { if (connected == this) connected = null; changed(); }
    @Override public void onDestroy() { if (connected == this) connected = null; changed(); super.onDestroy(); }
    @Override public void onNotificationPosted(StatusBarNotification item) { changed(); }
    @Override public void onNotificationRemoved(StatusBarNotification item) { changed(); }

    private static String safeText(CharSequence text, int limit) {
        if (text == null) return "";
        String value = text.toString().trim();
        return value.length() > limit ? value.substring(0, limit) + "…" : value;
    }
    static List<Row> snapshot() {
        ArrayList<Row> rows = new ArrayList<>();
        FormaNotificationListener listener = connected;
        if (listener == null) return rows;
        try {
            StatusBarNotification[] active = listener.getActiveNotifications();
            if (active == null) return rows;
            for (StatusBarNotification item : active) {
                try {
                    if (listener.getPackageName().equals(item.getPackageName())) continue;
                    Notification note = item.getNotification();
                    if ((note.flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
                    Bundle extra = note.extras;
                    String title = extra == null ? "" : safeText(extra.getCharSequence(Notification.EXTRA_TITLE), 240);
                    String body = extra == null ? "" : safeText(extra.getCharSequence(Notification.EXTRA_BIG_TEXT), 600);
                    if (body.isEmpty() && extra != null) body = safeText(extra.getCharSequence(Notification.EXTRA_TEXT), 600);
                    String app = item.getPackageName();
                    try {
                        var pm = listener.getPackageManager();
                        app = safeText(pm.getApplicationLabel(pm.getApplicationInfo(app, 0)), 160);
                    } catch (android.content.pm.PackageManager.NameNotFoundException | SecurityException ignored) {}
                    rows.add(new Row(item.getKey(), app, title, body, item.getPostTime(), item.isClearable(), note.contentIntent));
                } catch (RuntimeException ignored) { /* Skip a malformed notification; never report its contents. */ }
            }
        } catch (RuntimeException ignored) { return rows; }
        rows.sort(Comparator.comparingLong((Row row) -> row.time).reversed());
        if (rows.size() > 60) rows.subList(60, rows.size()).clear();
        return rows;
    }
    static boolean dismiss(String key) {
        FormaNotificationListener listener = connected;
        if (listener == null) return false;
        try { listener.cancelNotification(key); return true; }
        catch (RuntimeException ignored) { return false; }
    }
}
