package ua.dot.forma;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputFilter;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Appearance, launcher role and SAF-based portable profile controls. */
public final class SettingsActivity extends Activity {
    private static final int CREATE = 301;
    private static final int OPEN = 302;
    private static final int HOME = 303;
    private static final int BG = 0xff101411;
    private static final int PANEL = 0xff1b231c;
    private static final int PAPER = 0xffeef4ee;
    private static final int MUTED = 0xffbcc9bc;
    private static final int LIME = 0xffd8f68a;
    private static final String[] GESTURES = {"none", "drawer", "panel", "terminal", "settings"};
    private static final String[] GESTURE_LABELS = {"Ничего", "Меню приложений", "Центр управления", "Терминал", "Настройки Forma"};
    private static final String[] FONTS = {"sans-serif", "serif", "monospace"};
    private final ExecutorService documents = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean pendingSave;
    private Profile profile;
    private final Runnable deferredSave = this::flushProfile;
    private LinearLayout page;
    private TextView preview;
    private TextView homeState;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        profile = Profile.load(this);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        updateHomeState();
    }

    @Override protected void onPause() {
        flushProfile();
        super.onPause();
    }

    @Override protected void onDestroy() {
        documents.shutdownNow();
        super.onDestroy();
    }

    private void render() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(20), dp(18), dp(20), dp(24));
        scroll.addView(page);
        if (Build.VERSION.SDK_INT >= 30) {
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(i.left, i.top, i.right, i.bottom);
                return insets;
            });
        }
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        setContentView(scroll);

        button(page, "← На главный экран", v -> finish());
        TextView title = text("Настройки Forma", 32, PAPER);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        page.addView(title);
        TextView subtitle = text("Оформление, жесты и резервные копии", 15, MUTED);
        subtitle.setPadding(0, dp(4), 0, dp(14));
        page.addView(subtitle);

        LinearLayout appearance = section("Оформление");
        preview = text("Aa  Предпросмотр карточки", 18, PAPER);
        preview.setMinHeight(dp(52));
        preview.setGravity(android.view.Gravity.CENTER_VERTICAL);
        appearance.addView(preview, new LinearLayout.LayoutParams(-1, -2));
        updatePreview();
        color(appearance, "Цвет фона", profile.background, value -> profile.background = value);
        color(appearance, "Цвет текста", profile.foreground, value -> profile.foreground = value);
        color(appearance, "Акцент", profile.accent, value -> profile.accent = value);
        options(appearance, "Шрифт", FONTS, new String[]{"Системный", "С засечками", "Моноширинный"},
                profile.fontFamily, value -> profile.fontFamily = value);
        slider(appearance, "Размер текста", 12, 24, profile.fontSize, " sp", value -> profile.fontSize = value);
        slider(appearance, "Скругление", 0, 48, profile.corner, " dp", value -> profile.corner = value);
        slider(appearance, "Непрозрачность карточек", 25, 100, profile.opacity, "%", value -> profile.opacity = value);
        if (Build.VERSION.SDK_INT >= 31) {
            slider(appearance, "Размытие фона лаунчера", 0, 28, profile.blur, " dp", value -> profile.blur = value);
        }
        toggle(appearance, "Анимации интерфейса", profile.animations, v -> profile.animations = v);
        toggle(appearance, "Системная строка состояния на домашнем экране", profile.showStatusBar, v -> profile.showStatusBar = v);

        LinearLayout apps = section("Меню приложений");
        slider(apps, "Столбцы (1 — список)", 1, 6, profile.drawerColumns, "", value -> profile.drawerColumns = value);
        toggle(apps, "Подписи под иконками", profile.showLabels, v -> profile.showLabels = v);

        LinearLayout gestures = section("Жесты на домашнем экране");
        options(gestures, "Свайп вверх", GESTURES, GESTURE_LABELS, profile.swipeUp, v -> profile.swipeUp = v);
        options(gestures, "Свайп вниз", GESTURES, GESTURE_LABELS, profile.swipeDown, v -> profile.swipeDown = v);
        options(gestures, "Двойное касание", GESTURES, GESTURE_LABELS, profile.doubleTap, v -> profile.doubleTap = v);

        LinearLayout backups = section("Профиль и резервная копия");
        backups.addView(text("JSON сохраняет тему, жесты и расположение элементов. Виджеты нужно привязать заново, изображения иконок не входят в копию.", 14, MUTED));
        button(backups, "Экспортировать профиль", v -> exportProfile());
        button(backups, "Импортировать профиль", v -> importProfile());
        button(backups, "Сбросить профиль Forma", v -> new AlertDialog.Builder(this)
            .setTitle("Сбросить профиль?")
            .setMessage("Текущие настройки и расположение элементов Forma будут заменены стартовым профилем. Другие приложения не затрагиваются.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Сбросить", (d, w) -> {
                profile = Profile.defaults();
                commit();
                render();
            }).show());

        LinearLayout integr = section("Интеграции");
        integr.addView(text("Опциональное подключение Shizuku. Обычные функции Forma работают без него.", 14, MUTED));
        button(integr, "Открыть настройки Shizuku", v -> startActivity(new Intent(this, ShizukuActivity.class)));

        LinearLayout launcher = section("Лаунчер по умолчанию");
        homeState = text("", 14, MUTED);
        launcher.addView(homeState);
        updateHomeState();
        button(launcher, "Сделать Forma домашним экраном", v -> requestHomeRole());
        button(launcher, "Выбрать другой лаунчер / вернуть HyperOS", v -> launchHomeSettings());
    }

    private void updateHomeState() {
        if (homeState == null) return;
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager roles = getSystemService(RoleManager.class);
            if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                homeState.setText(roles.isRoleHeld(RoleManager.ROLE_HOME)
                    ? "Сейчас Forma установлен как домашний экран."
                    : "Сейчас Forma не установлен как домашний экран.");
                return;
            }
        }
        homeState.setText("Текущий лаунчер можно посмотреть в системных настройках.");
    }

    private void requestHomeRole() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager roles = getSystemService(RoleManager.class);
                if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
                    startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), HOME);
                    return;
                }
            }
            launchHomeSettings();
        } catch (RuntimeException e) {
            launchHomeSettings();
        }
    }

    private void launchHomeSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        } catch (ActivityNotFoundException | SecurityException first) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
            } catch (ActivityNotFoundException | SecurityException second) {
                toast("Открой «Настройки → Приложения → Приложения по умолчанию → Рабочий стол».");
            }
        }
    }

    private void importProfile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*");
        try {
            startActivityForResult(intent, OPEN);
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("На устройстве нет доступного системного выбора файла.");
        }
    }

    private void exportProfile() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json")
            .putExtra(Intent.EXTRA_TITLE, "forma-profile.json");
        try {
            startActivityForResult(intent, CREATE);
        } catch (ActivityNotFoundException | SecurityException e) {
            toast("На устройстве нет доступного системного выбора файла.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == HOME) {
            updateHomeState();
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == CREATE) {
            final byte[] exported;
            try {
                exported = profile.toJson(true).toString(2).getBytes(StandardCharsets.UTF_8);
                if (exported.length > Profile.MAX_BYTES) throw new IOException("Profile too large");
            } catch (Exception e) {
                toast("Не удалось подготовить профиль.");
                return;
            }
            documents.execute(() -> {
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException("Missing output");
                    out.write(exported);
                } catch (Exception e) {
                    whileOpen(() -> toast("Не удалось записать профиль."));
                    return;
                }
                whileOpen(() -> toast("Профиль экспортирован."));
            });
        } else if (request == OPEN) {
            documents.execute(() -> {
                final Profile incoming;
                try {
                    incoming = Profile.fromJson(readDocument(uri), true);
                } catch (Exception e) {
                    whileOpen(() -> toast("Не удалось импортировать: нужен корректный JSON-профиль Forma размером до 512 КБ."));
                    return;
                }
                whileOpen(() -> confirmImport(incoming));
            });
        }
    }

    private void whileOpen(Runnable action) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) action.run();
        });
    }

    private void confirmImport(Profile incoming) {
        new AlertDialog.Builder(this)
            .setTitle("Заменить профиль Forma?")
            .setMessage("Из файла будет восстановлено элементов: " + incoming.items.size() + ". Текущая настройка Forma будет заменена.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Импортировать", (dialog, which) -> {
                profile = incoming;
                commit();
                render();
                toast("Профиль восстановлен.");
            }).show();
    }

    private String readDocument(Uri uri) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri);
             ByteArrayOutputStream out = new ByteArrayOutputStream(8192)) {
            if (in == null) throw new IOException("Missing input");
            byte[] chunk = new byte[8192];
            for (int n; (n = in.read(chunk)) != -1;) {
                if (n == 0) {
                    int one = in.read();
                    if (one < 0) break;
                    chunk[0] = (byte) one;
                    n = 1;
                }
                if (out.size() + n > Profile.MAX_BYTES) throw new IOException("Too large");
                out.write(chunk, 0, n);
            }
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(out.toByteArray())).toString();
        }
    }

    private void color(LinearLayout section, String label, int value, IntConsumer change) {
        Button button = button(section, label + " · " + Profile.hex(value), null);
        button.setOnClickListener(v -> {
            LinearLayout content = new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(dp(20), dp(2), dp(20), 0);
            EditText hex = new EditText(this);
            hex.setSingleLine(true);
            hex.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
            hex.setText(button.getText().toString().substring(button.length() - 7));
            hex.setHint("#RRGGBB");
            hex.setContentDescription("Цвет в формате #RRGGBB");
            content.addView(hex);
            LinearLayout swatches = new LinearLayout(this);
            swatches.setOrientation(LinearLayout.HORIZONTAL);
            content.addView(swatches);
            for (int option : new int[]{0xff101411, 0xffeef4ee, 0xffd8f68a, 0xff9bc8ff, 0xffe8acec, 0xfff6ba9e}) {
                TextView sample = new TextView(this);
                sample.setMinHeight(dp(40));
                sample.setContentDescription(Profile.hex(option));
                sample.setBackground(shape(option, 6));
                LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(0, dp(40), 1f);
                placement.setMargins(dp(2), dp(4), dp(2), dp(2));
                swatches.addView(sample, placement);
                sample.setOnClickListener(w -> hex.setText(Profile.hex(option)));
            }
            AlertDialog d = new AlertDialog.Builder(this).setTitle(label).setView(content)
                .setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null).create();
            d.setOnShowListener(ignored -> d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w -> {
                String raw = hex.getText().toString().trim();
                if (!raw.matches("#[0-9a-fA-F]{6}")) {
                    hex.setError("Введи цвет вида #AABBCC");
                    return;
                }
                int color = Color.parseColor(raw);
                change.accept(color);
                commit();
                button.setText(label + " · " + Profile.hex(color));
                d.dismiss();
            }));
            d.show();
        });
    }

    private void slider(LinearLayout parent, String title, int min, int max, int value, String unit, IntConsumer change) {
        TextView label = text(title + ": " + value + unit, 15, PAPER);
        label.setPadding(0, dp(8), 0, 0);
        parent.addView(label);
        SeekBar seek = new SeekBar(this);
        seek.setMax(max - min);
        seek.setProgress(value - min);
        seek.setContentDescription(title);
        parent.addView(seek, new LinearLayout.LayoutParams(-1, dp(42)));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                int next = min + progress;
                label.setText(title + ": " + next + unit);
                change.accept(next);
                pendingSave = true;
                mainHandler.removeCallbacks(deferredSave);
                mainHandler.postDelayed(deferredSave, 180);
                updatePreview();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) { flushProfile(); }
        });
    }

    private void toggle(LinearLayout parent, String title, boolean value, Consumer<Boolean> change) {
        Switch control = new Switch(this);
        control.setText(title);
        control.setTextColor(PAPER);
        control.setTextSize(15);
        control.setMinHeight(dp(48));
        control.setChecked(value);
        parent.addView(control, new LinearLayout.LayoutParams(-1, -2));
        control.setOnCheckedChangeListener((button, checked) -> {
            change.accept(checked);
            commit();
        });
    }

    private void options(LinearLayout parent, String title, String[] values, String[] display, String current, Consumer<String> change) {
        TextView label = text(title, 15, PAPER);
        label.setPadding(0, dp(9), 0, 0);
        parent.addView(label);
        Spinner spinner = new Spinner(this, Spinner.MODE_DIALOG);
        spinner.setPrompt(title);
        spinner.setContentDescription(title);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, display) {
            @Override public View getView(int position, View item, android.view.ViewGroup list) {
                TextView view = (TextView) super.getView(position, item, list);
                view.setTextColor(PAPER);
                view.setPadding(dp(3), dp(7), dp(6), dp(7));
                return view;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        for (int x = 0; x < values.length; x++) if (values[x].equals(current)) spinner.setSelection(x, false);
        parent.addView(spinner, new LinearLayout.LayoutParams(-1, dp(46)));
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            private String last = current;
            @Override public void onItemSelected(android.widget.AdapterView<?> list, View row, int position, long id) {
                if (values[position].equals(last)) return;
                last = values[position];
                change.accept(last);
                commit();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> list) {}
        });
    }

    private void commit() {
        pendingSave = true;
        flushProfile();
        updatePreview();
    }

    private void flushProfile() {
        mainHandler.removeCallbacks(deferredSave);
        if (!pendingSave) return;
        pendingSave = false;
        profile.save(this);
    }

    private void updatePreview() {
        if (preview == null) return;
        preview.setTextColor(profile.foreground);
        preview.setTextSize(profile.fontSize);
        preview.setTypeface(Typeface.create(profile.fontFamily, Typeface.NORMAL));
        GradientDrawable surface = shape((profile.background & 0xffffff) | ((profile.opacity * 255 / 100) << 24), profile.corner);
        surface.setStroke(dp(1), profile.accent);
        preview.setBackground(surface);
        preview.setPadding(dp(12), dp(6), dp(12), dp(6));
    }

    private LinearLayout section(String heading) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(shape(PANEL, 21));
        panel.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView label = text(heading, 18, LIME);
        label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        label.setPadding(0, 0, 0, dp(7));
        panel.addView(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        page.addView(panel, lp);
        return panel;
    }

    private Button button(LinearLayout parent, String title, View.OnClickListener click) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(title);
        button.setTextColor(PAPER);
        button.setMinHeight(dp(48));
        button.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.START);
        button.setPadding(dp(12), dp(8), dp(12), dp(8));
        button.setBackground(shape(0xff2d3a2d, 13));
        LinearLayout.LayoutParams margins = new LinearLayout.LayoutParams(-1, -2);
        margins.setMargins(0, dp(4), 0, dp(4));
        parent.addView(button, margins);
        if (click != null) button.setOnClickListener(click);
        return button;
    }

    private GradientDrawable shape(int rgb, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(rgb);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private TextView text(String value, float size, int color) {
        TextView result = new TextView(this);
        result.setText(value);
        result.setTextSize(size);
        result.setTextColor(color);
        return result;
    }

    private int dp(float n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
