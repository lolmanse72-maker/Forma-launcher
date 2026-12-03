package ua.dot.forma;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.Context;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;
import static ua.dot.forma.PanelUi.*;

/** A user-initiated, visible, movable quick toolbar, not an automatic overlay. */
public final class FormaOverlayService extends Service {
    private static final String CHANNEL = "forma-float";
    private static final String STOP = "ua.dot.forma.STOP_OVERLAY";
    private static final int NOTICE = 5710;
    private WindowManager window;
    private LinearLayout panel;
    private WindowManager.LayoutParams params;
    private AppOpsManager ops;

    private final AppOpsManager.OnOpChangedListener listener = (op, name) -> {
        if (getPackageName().equals(name)) {
            android.os.Handler main = new android.os.Handler(getMainLooper());
            main.post(() -> { if (!Settings.canDrawOverlays(this)) stopSelf(); });
        }
    };

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction()) || !Settings.canDrawOverlays(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTICE, foregroundNotice(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(NOTICE, foregroundNotice());
            if (panel == null) createOverlay();
        } catch (RuntimeException ex) {
            Toast.makeText(this, "Не удалось показать плавающую панель.", Toast.LENGTH_SHORT).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private Notification foregroundNotice() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Плавающая панель Forma", NotificationManager.IMPORTANCE_LOW));
        Intent openIntent = new Intent(this, SystemPanelActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent open = PendingIntent.getActivity(this, 711, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stopIntent = new Intent(this, FormaOverlayService.class).setAction(STOP);
        PendingIntent stop = PendingIntent.getService(this, 712, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentTitle("Плавающая панель Forma")
                .setContentText("Нажмите, чтобы открыть управление")
                .setContentIntent(open).setOngoing(true).setVisibility(Notification.VISIBILITY_PRIVATE)
                .addAction(new Notification.Action.Builder(null, "Скрыть", stop).build())
                .build();
    }

    private void createOverlay() {
        Context visual = this;
        if (Build.VERSION.SDK_INT >= 30) {
            Display display = getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            if (display != null) visual = createDisplayContext(display)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        }
        window = visual.getSystemService(WindowManager.class);
        int padding = dp(visual, 4);
        panel = new LinearLayout(visual);
        panel.setPadding(padding, padding, padding, padding);
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.setBackground(plate(this, CARD, 18));
        Button move = button(visual, "⋮⋮");
        move.setContentDescription("Переместить плавающую панель");
        Button quick = button(visual, "Панель");
        quick.setOnClickListener(v -> {
            try {
                startActivity(new Intent(this, SystemPanelActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            } catch (RuntimeException e) {
                Toast.makeText(this, "Система запретила открыть панель из окна.", Toast.LENGTH_SHORT).show();
            }
        });
        Button close = button(visual, "×");
        close.setContentDescription("Закрыть плавающую панель");
        close.setOnClickListener(v -> stopSelf());
        for (View item : new View[]{move, quick, close}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(this, 50));
            lp.setMarginEnd(dp(this, 3));
            panel.addView(item, lp);
        }
        params = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.x = dp(this, 14);
        params.y = dp(this, 100);
        params.setTitle("Forma quick panel");

        move.setOnTouchListener(new View.OnTouchListener() {
            final int slop = ViewConfiguration.get(FormaOverlayService.this).getScaledTouchSlop();
            float downX, downY;
            int fromX, fromY;
            boolean dragging;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = e.getRawX(); downY = e.getRawY();
                    fromX = params.x; fromY = params.y; dragging = false;
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                    if (dragging || Math.abs(dx) > slop || Math.abs(dy) > slop) {
                        dragging = true;
                        params.x = fromX + Math.round(dx);
                        params.y = fromY + Math.round(dy);
                        moveWithinScreen();
                    }
                    return true;
                }
                if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                    if (!dragging) v.performClick();
                    return true;
                }
                return e.getActionMasked() == MotionEvent.ACTION_CANCEL;
            }
        });
        move.setOnClickListener(v -> Toast.makeText(this, "Удерживайте и переместите панель", Toast.LENGTH_SHORT).show());
        window.addView(panel, params);
        panel.post(this::moveWithinScreen);
        ops = getSystemService(AppOpsManager.class);
        if (ops != null) ops.startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, getPackageName(), listener);
    }

    @SuppressWarnings("deprecation")
    private void moveWithinScreen() {
        if (panel == null || params == null || window == null || !panel.isAttachedToWindow()) return;
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return; }
        int width, height;
        if (Build.VERSION.SDK_INT >= 30) {
            WindowMetrics metrics = window.getCurrentWindowMetrics();
            Rect bounds = metrics.getBounds();
            var bars = metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            width = bounds.width() - bars.left - bars.right;
            height = bounds.height() - bars.top - bars.bottom;
        } else {
            DisplayMetrics metrics = new DisplayMetrics();
            window.getDefaultDisplay().getMetrics(metrics);
            width = metrics.widthPixels; height = metrics.heightPixels;
        }
        params.x = Math.max(0, Math.min(params.x, width - panel.getWidth()));
        params.y = Math.max(0, Math.min(params.y, height - panel.getHeight()));
        try { window.updateViewLayout(panel, params); }
        catch (RuntimeException notAttached) { stopSelf(); }
    }

    @Override public void onConfigurationChanged(Configuration next) {
        super.onConfigurationChanged(next);
        if (panel != null) panel.post(this::moveWithinScreen);
    }
    @Override public void onTaskRemoved(Intent rootIntent) {
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }
    @Override public void onDestroy() {
        if (ops != null) ops.stopWatchingMode(listener);
        if (panel != null && window != null && panel.isAttachedToWindow()) {
            try { window.removeViewImmediate(panel); } catch (RuntimeException ignored) {}
        }
        panel = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
