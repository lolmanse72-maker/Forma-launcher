package ua.dot.forma;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Versioned local home layout and appearance. Never treats imported data as executable. */
public final class Profile {
    private static final String PREFS = "forma_profile";
    private static final String KEY = "profile_v1";
    public static final int VERSION = 1;
    public static final int MAX_ITEMS = 64;
    public static final int MAX_BYTES = 512 * 1024;

    public int accent = 0xffd8f68a;
    public int background = 0xff101411;
    public int foreground = 0xffeef4ee;
    public int corner = 24;
    public int fontSize = 16;
    public int opacity = 92;
    public int blur = 0;
    public int drawerColumns = 4;
    public boolean animations = true;
    public boolean showLabels = true;
    public boolean showStatusBar = true;
    public String fontFamily = "sans-serif";
    public String swipeUp = "drawer";
    public String swipeDown = "panel";
    public String doubleTap = "none";
    public final ArrayList<Item> items = new ArrayList<>();

    public static final class Item {
        public String id = UUID.randomUUID().toString();
        public String label = "";
        public String kind = "note";
        public String target = "";
        public String iconUri = "";
        public float x = .03f, y = .04f, w = .44f, h = .18f;
        public int widgetId = -1;

        public Item() {}
    }

    public Profile() {}

    public static Profile defaults() {
        Profile p = new Profile();
        p.items.add(card("clock", "Часы", "", .03f, .04f, .94f, .28f));
        p.items.add(card("note", "Домашний экран", "Удерживай свободное место, чтобы настроить рабочий стол.", .03f, .36f, .94f, .18f));
        p.items.add(card("panel", "Управление", "", .03f, .60f, .45f, .18f));
        p.items.add(card("terminal", "Терминал", "", .52f, .60f, .45f, .18f));
        return p;
    }

    private static Item card(String kind, String label, String target, float x, float y, float w, float h) {
        Item i = new Item();
        i.id = "default-" + kind;
        i.kind = kind;
        i.label = label;
        i.target = target;
        i.x = x; i.y = y; i.w = w; i.h = h;
        return i;
    }

    public static Profile load(Context context) {
        String raw = prefs(context).getString(KEY, null);
        if (raw == null) return defaults();
        try {
            return fromJson(raw, false);
        } catch (JSONException | IllegalArgumentException e) {
            return defaults();
        }
    }

    public void save(Context context) {
        try {
            prefs(context).edit().putString(KEY, toJson(false).toString()).apply();
        } catch (JSONException e) {
            throw new IllegalStateException("Unable to save profile", e);
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public JSONObject toJson(boolean portable) throws JSONException {
        JSONObject root = new JSONObject();
        root.put("schema", VERSION);
        JSONObject look = new JSONObject();
        look.put("accent", accent).put("background", background).put("foreground", foreground)
            .put("corner", corner).put("fontSize", fontSize).put("opacity", opacity)
            .put("blur", blur).put("drawerColumns", drawerColumns).put("animations", animations)
            .put("showLabels", showLabels).put("showStatusBar", showStatusBar)
            .put("fontFamily", fontFamily).put("swipeUp", swipeUp).put("swipeDown", swipeDown)
            .put("doubleTap", doubleTap);
        root.put("appearance", look);
        JSONArray list = new JSONArray();
        for (Item item : items) {
            if (list.length() == MAX_ITEMS) break;
            JSONObject row = new JSONObject();
            row.put("id", item.id).put("kind", item.kind).put("label", item.label)
               .put("target", item.target).put("iconUri", portable ? "" : item.iconUri)
               .put("x", item.x).put("y", item.y).put("w", item.w).put("h", item.h)
               .put("widgetId", portable ? -1 : item.widgetId);
            list.put(row);
        }
        root.put("items", list);
        return root;
    }

    public static Profile fromJson(String raw, boolean portable) throws JSONException {
        if (raw == null || raw.length() > MAX_BYTES) throw new JSONException("Profile is missing or too large");
        if (raw.startsWith("\ufeff")) raw = raw.substring(1);
        limitNesting(raw);
        org.json.JSONTokener tokenizer = new org.json.JSONTokener(raw);
        Object result = tokenizer.nextValue();
        if (!(result instanceof JSONObject) || tokenizer.nextClean() != 0)
            throw new JSONException("Expected one profile object");
        JSONObject root = (JSONObject) result;
        Object version = root.opt("schema");
        if (!(version instanceof Number) || ((Number) version).doubleValue() != VERSION)
            throw new JSONException("Unsupported schema");
        JSONObject look = root.getJSONObject("appearance");
        JSONArray rows = root.getJSONArray("items");
        if (rows.length() > MAX_ITEMS) throw new JSONException("Too many items");

        Profile p = new Profile();
        p.accent = readColor(look, "accent", p.accent);
        p.background = readColor(look, "background", p.background);
        p.foreground = readColor(look, "foreground", p.foreground);
        p.corner = bounded(look, "corner", p.corner, 0, 48);
        p.fontSize = bounded(look, "fontSize", p.fontSize, 12, 24);
        p.opacity = bounded(look, "opacity", p.opacity, 25, 100);
        p.blur = bounded(look, "blur", p.blur, 0, 28);
        p.drawerColumns = bounded(look, "drawerColumns", p.drawerColumns, 1, 6);
        p.animations = readBool(look, "animations", p.animations);
        p.showLabels = readBool(look, "showLabels", p.showLabels);
        p.showStatusBar = readBool(look, "showStatusBar", p.showStatusBar);
        p.fontFamily = allowed(look, "fontFamily", p.fontFamily, "sans-serif", "serif", "monospace");
        p.swipeUp = gesture(look, "swipeUp", p.swipeUp);
        p.swipeDown = gesture(look, "swipeDown", p.swipeDown);
        p.doubleTap = gesture(look, "doubleTap", p.doubleTap);

        Set<String> ids = new HashSet<>();
        for (int n = 0; n < rows.length(); n++) {
            JSONObject row = rows.getJSONObject(n);
            Item item = new Item();
            item.kind = allowed(row, "kind", "", "app", "clock", "note", "widget", "panel", "terminal", "settings", "drawer");
            if (item.kind.isEmpty()) throw new JSONException("Unsupported item kind");
            item.id = str(row, "id", item.id, 100);
            if (item.id.isEmpty() || !ids.add(item.id)) throw new JSONException("Missing or duplicate item id");
            item.label = str(row, "label", "", 160);
            item.target = str(row, "target", "", 2048);
            if ("app".equals(item.kind) && ComponentName.unflattenFromString(item.target) == null)
                throw new JSONException("Invalid app component");
            if (!portable) {
                String icon = str(row, "iconUri", "", 4096);
                if (!icon.isEmpty() && "content".equals(Uri.parse(icon).getScheme())) item.iconUri = icon;
            }
            item.widgetId = portable || !"widget".equals(item.kind) ? -1
                : bounded(row, "widgetId", -1, -1, Integer.MAX_VALUE);
            item.w = number(row, "w", item.w, .04f, 1f);
            item.h = number(row, "h", item.h, .04f, 1f);
            item.x = number(row, "x", item.x, 0f, Math.max(0f, 1f - item.w));
            item.y = number(row, "y", item.y, 0f, Math.max(0f, 1f - item.h));
            p.items.add(item);
        }
        return p;
    }

    // Android's JSON parser is recursive. Limit nesting before it sees an imported file.
    private static void limitNesting(String raw) throws JSONException {
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (quoted) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') quoted = false;
            } else {
                if (c == '"') quoted = true;
                else if (c == '\'' || c == '/' || c == '#')
                    throw new JSONException("JSON requires double quotes and does not allow comments");
                else if (c == '{' || c == '[') {
                    if (++depth > 16) throw new JSONException("Profile nesting is too deep");
                } else if (c == '}' || c == ']') {
                    if (--depth < 0) throw new JSONException("Invalid JSON structure");
                }
            }
        }
        if (quoted || depth != 0) throw new JSONException("Invalid JSON structure");
    }

    private static int readColor(JSONObject value, String key, int fallback) throws JSONException {
        if (!value.has(key)) return fallback;
        Object parsed = value.get(key);
        if (!(parsed instanceof Number)) throw new JSONException("Invalid color: " + key);
        double d = ((Number) parsed).doubleValue();
        if (!Double.isFinite(d) || Math.rint(d) != d || d < Integer.MIN_VALUE || d > 0xffffffffL)
            throw new JSONException("Invalid color: " + key);
        return ((int) (long) d) | 0xff000000;
    }

    public static String hex(int color) {
        return String.format(Locale.ROOT, "#%06X", color & 0xffffff);
    }

    private static int bounded(JSONObject object, String key, int fallback, int min, int max) throws JSONException {
        if (!object.has(key)) return fallback;
        Object raw = object.get(key);
        if (!(raw instanceof Number)) throw new JSONException("Invalid number: " + key);
        double value = ((Number) raw).doubleValue();
        if (!Double.isFinite(value) || Math.rint(value) != value) throw new JSONException("Invalid number: " + key);
        return (int) Math.max(min, Math.min(max, value));
    }

    private static float number(JSONObject object, String key, float fallback, float min, float max) throws JSONException {
        if (!object.has(key)) return Math.max(min, Math.min(max, fallback));
        Object raw = object.get(key);
        if (!(raw instanceof Number)) throw new JSONException("Invalid coordinate: " + key);
        double value = ((Number) raw).doubleValue();
        if (!Double.isFinite(value)) throw new JSONException("Invalid coordinate: " + key);
        return (float) Math.max(min, Math.min(max, value));
    }

    private static boolean readBool(JSONObject value, String key, boolean fallback) throws JSONException {
        if (!value.has(key)) return fallback;
        Object raw = value.get(key);
        if (!(raw instanceof Boolean)) throw new JSONException("Invalid flag: " + key);
        return (Boolean) raw;
    }

    private static String str(JSONObject o, String key, String fallback, int max) throws JSONException {
        if (!o.has(key)) return fallback;
        Object v = o.get(key);
        if (!(v instanceof String) || ((String) v).length() > max)
            throw new JSONException("Invalid text: " + key);
        return (String) v;
    }

    private static String allowed(JSONObject o, String key, String fallback, String... values) throws JSONException {
        String current = str(o, key, fallback, 32);
        for (String value : values) if (value.equals(current)) return current;
        return fallback;
    }

    private static String gesture(JSONObject o, String key, String fallback) throws JSONException {
        return allowed(o, key, fallback, "none", "drawer", "panel", "terminal", "settings");
    }
}
