package ua.dot.forma;

import android.app.Activity;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Date;
import static ua.dot.forma.PanelUi.*;

public final class SystemPanelActivity extends Activity {
    private LinearLayout list;
    private TextView overlayState, notificationState;
    private final Runnable observer = this::showNotifications;
    private boolean visible;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        ScrollView scroller = new ScrollView(this);
        scroller.setFillViewport(true);
        scroller.setBackgroundColor(BG);
        LinearLayout page = column(this);
        page.setPadding(dp(this, 18), dp(this, 12), dp(this, 18), dp(this, 26));
        scroller.addView(page, new ScrollView.LayoutParams(-1, -2));
        setContentView(scroller);
        if (Build.VERSION.SDK_INT >= 35) inset(scroller);

        Button back = button(this, "‹  На главный экран");
        back.setOnClickListener(v -> finish());
        row(page, back, 0);
        row(page, heading(this, "Панель управления", 28), 14);
        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) {
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level >= 0 && scale > 0) row(page, label(this, "Заряд: " + Math.round(100f * level / scale) + "%", 15, MUTED), 6);
        }
        LinearLayout actions = new LinearLayout(this);
        Button net = button(this, "Интернет");
        net.setOnClickListener(v -> launchPanel(Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_INTERNET_CONNECTIVITY : null, Settings.ACTION_WIRELESS_SETTINGS));
        Button sound = button(this, "Звук");
        sound.setOnClickListener(v -> launchPanel(Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_VOLUME : null, Settings.ACTION_SOUND_SETTINGS));
        Button settings = button(this, "Система");
        settings.setOnClickListener(v -> open(new Intent(Settings.ACTION_SETTINGS)));
        for (Button action : new Button[]{net, sound, settings}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMarginEnd(dp(this, 5)); actions.addView(action, lp);
        }
        row(page, actions, 12);

        overlayState = label(this, "", 14, MUTED);
        row(page, heading(this, "Плавающая панель", 21), 22);
        row(page, overlayState, 5);
        Button overlayGrant = button(this, "Разрешение показа поверх окон");
        overlayGrant.setOnClickListener(v -> {
            if (!tryOpen(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())))) {
                open(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            }
        });
        row(page, overlayGrant, 8);
        LinearLayout overlayActions = new LinearLayout(this);
        Button overlayStart = button(this, "Показать");
        overlayStart.setOnClickListener(v -> {
            if (!Settings.canDrawOverlays(this)) {
                toast("Сначала разрешите показ поверх окон в настройках.");
                return;
            }
            try { startForegroundService(new Intent(this, FormaOverlayService.class)); }
            catch (RuntimeException e) { toast("Система не разрешила запустить плавающую панель."); }
        });
        Button overlayStop = button(this, "Скрыть");
        overlayStop.setOnClickListener(v -> stopService(new Intent(this, FormaOverlayService.class)));
        overlayActions.addView(overlayStart, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams stopParams = new LinearLayout.LayoutParams(0, -2, 1);
        stopParams.setMarginStart(dp(this, 8)); overlayActions.addView(overlayStop, stopParams);
        row(page, overlayActions, 8);

        row(page, heading(this, "Уведомления", 21), 22);
        notificationState = label(this, "", 14, MUTED);
        row(page, notificationState, 5);
        Button grant = button(this, "Настройки доступа к уведомлениям");
        grant.setOnClickListener(v -> open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        row(page, grant, 8);
        Button refresh = button(this, "Обновить");
        refresh.setOnClickListener(v -> {
            if (hasListenerPermission() && !FormaNotificationListener.ready()) FormaNotificationListener.rebind(this);
            showNotifications();
        });
        row(page, refresh, 8);
        list = column(this);
        row(page, list, 5);
        row(page, label(this, "Системная шторка не заменяется. Эта панель видит только данные, которые Android разрешил показать.", 13, MUTED), 14);
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        FormaNotificationListener.watch(observer);
        overlayState.setText(Settings.canDrawOverlays(this) ?
                "Доступ разрешён. Панель запускается только по кнопке." : "Для запуска нужно разрешение «Поверх других приложений».");
        if (hasListenerPermission() && !FormaNotificationListener.ready()) FormaNotificationListener.rebind(this);
        showNotifications();
    }
    @Override protected void onPause() {
        visible = false;
        FormaNotificationListener.unwatch(observer);
        if (list != null) list.removeAllViews();
        super.onPause();
    }

    private boolean hasListenerPermission() {
        try {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (Build.VERSION.SDK_INT >= 27) {
                return manager.isNotificationListenerAccessGranted(new ComponentName(this, FormaNotificationListener.class));
            }
            String enabled = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            if (enabled == null) return false;
            ComponentName ours = new ComponentName(this, FormaNotificationListener.class);
            for (String component : enabled.split(":")) if (ours.equals(ComponentName.unflattenFromString(component))) return true;
        } catch (RuntimeException ignored) {}
        return false;
    }
    private void showNotifications() {
        if (!visible || list == null) return;
        list.removeAllViews();
        if (!hasListenerPermission()) {
            notificationState.setText("Доступ выключен. Включите его для Forma, чтобы видеть уведомления здесь.");
            return;
        }
        if (!FormaNotificationListener.ready()) {
            notificationState.setText("Ожидаем подключения службы Android. Если список не появился, нажмите «Обновить».");
            return;
        }
        var rows = FormaNotificationListener.snapshot();
        notificationState.setText(rows.isEmpty() ? "Нет активных уведомлений." :
                "Показано: " + rows.size() + ". Содержимое не сохраняется.");
        for (FormaNotificationListener.Row item : rows) {
            LinearLayout block = column(this);
            block.setPadding(dp(this, 14), dp(this, 12), dp(this, 14), dp(this, 12));
            block.setBackground(plate(this, CARD, 16));
            String when = DateFormat.getTimeFormat(this).format(new Date(item.time));
            row(block, label(this, item.app + " · " + when, 13, ACCENT), 0);
            if (!item.title.isEmpty()) row(block, heading(this, item.title, 17), 5);
            if (!item.body.isEmpty()) row(block, label(this, item.body, 14, TEXT), 4);
            LinearLayout buttons = new LinearLayout(this);
            if (item.open != null) {
                Button jump = button(this, "Открыть");
                jump.setOnClickListener(v -> {
                    if (!hasListenerPermission()) { showNotifications(); return; }
                    try { item.open.send(); }
                    catch (PendingIntent.CanceledException | RuntimeException ex) { toast("Уведомление больше нельзя открыть."); }
                });
                buttons.addView(jump);
            }
            if (item.dismissible) {
                Button dismiss = button(this, "Убрать");
                dismiss.setOnClickListener(v -> {
                    if (!hasListenerPermission()) { showNotifications(); return; }
                    if (FormaNotificationListener.dismiss(item.key)) list.removeView(block);
                    else toast("Android не разрешил убрать уведомление.");
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
                if (buttons.getChildCount() > 0) params.setMarginStart(dp(this, 8));
                buttons.addView(dismiss, params);
            }
            if (buttons.getChildCount() != 0) row(block, buttons, 6);
            row(list, block, 8);
        }
    }
    private void row(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(this, margin);
        parent.addView(child, params);
    }
    private boolean tryOpen(Intent intent) {
        try { startActivity(intent); return true; }
        catch (RuntimeException e) { return false; }
    }
    private void open(Intent intent) {
        if (!tryOpen(intent)) toast("Этот экран недоступен в вашей системе.");
    }
    private void launchPanel(String panel, String fallback) {
        if (panel == null || !tryOpen(new Intent(panel))) open(new Intent(fallback));
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }
}
