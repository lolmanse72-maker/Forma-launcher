package ua.dot.forma;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Button;

final class PanelUi {
    static final int BG = 0xff101318, CARD = 0xff1b222d, TEXT = 0xffeff5fa, MUTED = 0xffb7c2d0, ACCENT = 0xffa9e9cc;
    private PanelUi() {}
    static int dp(Context c, float value) { return Math.round(value * c.getResources().getDisplayMetrics().density); }
    static GradientDrawable plate(Context c, int color, float radius) {
        GradientDrawable result = new GradientDrawable();
        result.setColor(color);
        result.setCornerRadius(dp(c, radius));
        return result;
    }
    static LinearLayout column(Context context) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }
    static TextView label(Context c, String value, float sp, int color) {
        TextView out = new TextView(c);
        out.setText(value); out.setTextSize(sp); out.setTextColor(color);
        return out;
    }
    static TextView heading(Context c, String value, float sp) {
        TextView out = label(c, value, sp, TEXT);
        out.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return out;
    }
    static Button button(Context c, String text) {
        Button out = new Button(c);
        out.setText(text); out.setAllCaps(false); out.setTextSize(14);
        out.setTextColor(ACCENT);
        out.setPadding(dp(c, 12), 0, dp(c, 12), 0);
        out.setMinWidth(dp(c, 48)); out.setMinHeight(dp(c, 48));
        out.setBackground(new RippleDrawable(ColorStateList.valueOf(0x32ffffff), plate(c, 0xff293543, 14), null));
        return out;
    }
    static void inset(View view) {
        view.setOnApplyWindowInsetsListener((v, inset) -> {
            int left, top, right, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                var bars = inset.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                left = bars.left; top = bars.top; right = bars.right; bottom = bars.bottom;
            } else {
                left = inset.getSystemWindowInsetLeft(); top = inset.getSystemWindowInsetTop();
                right = inset.getSystemWindowInsetRight(); bottom = inset.getSystemWindowInsetBottom();
            }
            v.setPadding(left, top, right, bottom);
            return inset;
        });
        view.requestApplyInsets();
    }
}
