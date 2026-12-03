package ua.dot.forma;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import rikka.shizuku.Shizuku;

public final class ShizukuActivity extends Activity {
    private static final int REQUEST = 804;
    private TextView status;
    private Button grant;
    private final Shizuku.OnBinderReceivedListener received = this::refresh;
    private final Shizuku.OnBinderDeadListener dead = this::refresh;
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) -> {
        if (code == REQUEST) refresh();
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = FormaUi.column(this);
        FormaUi.insets(root);
        root.addView(FormaUi.text(this,"Интеграция Shizuku",24));
        root.addView(FormaUi.text(this,"Не нужна для лаунчера. Доступ запрашивается только по кнопке. Forma читает сведения о службе, но не меняет системные настройки.",15));
        status=FormaUi.text(this,"Проверка…",16);
        root.addView(status);
        grant=new Button(this);
        grant.setText("Разрешить Forma");
        grant.setAllCaps(false);
        grant.setOnClickListener(v -> ask());
        root.addView(grant);
        Button launch=new Button(this);
        launch.setText("Открыть Shizuku");
        launch.setAllCaps(false);
        launch.setOnClickListener(v -> {
            try {
                Intent i=getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
                if (i==null) throw new IllegalStateException();
                startActivity(i);
            } catch(RuntimeException e) {
                Toast.makeText(this,"Приложение Shizuku не найдено.",Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(launch);
        setContentView(root);
        Shizuku.addBinderReceivedListenerSticky(received);
        Shizuku.addBinderDeadListener(dead);
        Shizuku.addRequestPermissionResultListener(permission);
        refresh();
    }
    @Override protected void onResume() { super.onResume(); if (status!=null) refresh(); }

    private void refresh() {
        if (status==null || isDestroyed()) return;
        grant.setEnabled(false);
        try {
            if(!Shizuku.pingBinder()) {
                status.setText("Служба недоступна. Запусти Shizuku и вернись сюда.");
            } else if(Shizuku.isPreV11()) {
                status.setText("Нужна более новая версия Shizuku.");
            } else if(Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED) {
                boolean denied=Shizuku.shouldShowRequestPermissionRationale();
                status.setText(denied ? "Доступ не выдан. Если запрос не появляется, проверь список приложений в Shizuku." : "Служба работает. Forma пока не авторизована.");
                grant.setEnabled(true);
            } else {
                status.setText("Подключено\nВерсия API: " + Shizuku.getVersion() + "\nUID службы: " + Shizuku.getUid());
            }
        } catch(RuntimeException e) { status.setText("Соединение со службой недоступно."); }
    }
    private void ask() {
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED)
                Shizuku.requestPermission(REQUEST);
        } catch(RuntimeException e) { refresh(); }
    }
    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(received);
        Shizuku.removeBinderDeadListener(dead);
        Shizuku.removeRequestPermissionResultListener(permission);
        super.onDestroy();
    }
}
