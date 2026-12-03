package ua.dot.forma;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.*;

public final class TerminalActivity extends Activity {
    private MiniShell shell;
    private ScrollView scroll;
    private TextView log;
    private EditText input;
    private String lastCommand = "";
    private int historyAt = -1;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        final LinearLayout root = FormaUi.column(this);
        FormaUi.insets(root);
        root.addView(FormaUi.text(this, "Терминал Forma", 25));
        root.addView(FormaUi.text(this, "Локальные файлы Forma · help", 14));
        scroll = new ScrollView(this);
        log = FormaUi.text(this, "Введи help для списка команд.\n", 14);
        log.setTypeface(Typeface.MONOSPACE);
        log.setTextIsSelectable(true);
        scroll.addView(log);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout row = new LinearLayout(this);
        input = new EditText(this);
        input.setSingleLine(true);
        input.setTextSize(16);
        input.setTypeface(Typeface.MONOSPACE);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setImeOptions(EditorInfo.IME_ACTION_GO);
        input.setHint("Команда");
        input.setContentDescription("Команда терминала");
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        button(row, "↑", () -> {
            if (shell == null || shell.history().isEmpty()) return;
            historyAt = historyAt < 0 ? shell.history().size()-1 : Math.max(0,historyAt-1);
            input.setText(shell.history().get(historyAt));
            input.setSelection(input.getText().length());
        });
        button(row, "↵", this::submit);
        root.addView(row);
        LinearLayout links = new LinearLayout(this);
        button(links, "Termux", () -> termux(false));
        button(links, "Копировать в Termux", () -> termux(true));
        root.addView(links);
        input.setOnEditorActionListener((v, action, event) -> {
            if (action == EditorInfo.IME_ACTION_GO || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction()==KeyEvent.ACTION_DOWN)) {
                submit(); return true;
            }
            return false;
        });
        try { shell = new MiniShell(new java.io.File(getFilesDir(), "terminal").toPath()); }
        catch (java.io.IOException e) { log.setText("Не удалось создать локальную папку терминала."); }
        setContentView(root);
    }
    private void button(LinearLayout parent, String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(v -> action.run());
        parent.addView(b);
    }
    private void submit() {
        if (shell == null) return;
        String command = input.getText().toString().trim();
        if (command.isEmpty()) return;
        String cwd = shell.pwd(), result = shell.run(command);
        historyAt=-1;
        lastCommand=command;
        input.setText("");
        if (command.equals("clear")) log.setText("");
        else {
            String text = log.getText() + cwd + " $ " + command + "\n" + (result.isEmpty() ? "" : result + "\n");
            log.setText(text.length()>64000 ? text.substring(text.length()-64000) : text);
        }
        scroll.post(() -> scroll.fullScroll(android.view.View.FOCUS_DOWN));
    }
    private void termux(boolean copy) {
        Intent launch = getPackageManager().getLaunchIntentForPackage("com.termux");
        if (launch == null) { Toast.makeText(this,"Termux не найден.",Toast.LENGTH_SHORT).show(); return; }
        if (copy) {
            String typed = input.getText().toString();
            if (typed.trim().isEmpty()) typed = lastCommand;
            if (!typed.trim().isEmpty()) {
                ClipboardManager cb = getSystemService(ClipboardManager.class);
                cb.setPrimaryClip(ClipData.newPlainText("Команда Forma", typed));
                Toast.makeText(this, "Скопировано. Вставь команду в Termux вручную.", Toast.LENGTH_SHORT).show();
            }
        }
        try { startActivity(launch); }
        catch (RuntimeException e) { Toast.makeText(this,"Не удалось открыть Termux.",Toast.LENGTH_SHORT).show(); }
    }
}
