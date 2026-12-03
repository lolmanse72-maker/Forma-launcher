package ua.dot.forma;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;
import java.io.InputStream;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** HOME activity and visual editor. No device-wide privileges are required. */
public final class MainActivity extends Activity {
    private static final int PICK_ICON=101, BIND_WIDGET=102, CONFIG_WIDGET=103, HOST_ID=1073;
    private final ArrayList<HomeApp> apps=new ArrayList<>();
    private final HashMap<String,HomeApp> byKey=new HashMap<>();
    private final ArrayList<HomeApp> filtered=new ArrayList<>();
    private final HashMap<String,Drawable> icons=new HashMap<>();
    private Profile profile;
    private HomeCanvas canvas;
    private LinearLayout root,content,nav;
    private EditText search;
    private TextView appCount;
    private GridView grid;
    private DrawerAdapter drawerAdapter;
    private LauncherApps launcher;
    private AppWidgetHost widgetHost;
    private AppWidgetManager widgets;
    private boolean edit, drawer, syncing, appsDirty=true;
    private boolean selectingApp;
    private String pendingIconId;
    private int pendingWidgetId=-1;
    private long lastTap;
    private final Runnable holdEmpty = () -> { if(canvas!=null&&!drawer&&!edit){lastTap=0;edit=true;render();} };
    private float downX,downY;
    private int touchSlop;
    private final LauncherApps.Callback appsCallback=new LauncherApps.Callback() {
        @Override public void onPackageRemoved(String a,android.os.UserHandle u){markApps();}
        @Override public void onPackageAdded(String a,android.os.UserHandle u){markApps();}
        @Override public void onPackageChanged(String a,android.os.UserHandle u){markApps();}
        @Override public void onPackagesAvailable(String[] p,android.os.UserHandle u,boolean r){markApps();}
        @Override public void onPackagesUnavailable(String[] p,android.os.UserHandle u,boolean r){markApps();}
    };

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        touchSlop=ViewConfiguration.get(this).getScaledTouchSlop();
        launcher=(LauncherApps)getSystemService(LAUNCHER_APPS_SERVICE);
        widgets=AppWidgetManager.getInstance(this);
        widgetHost=new AppWidgetHost(this,HOST_ID);
        if(state!=null){
            edit=state.getBoolean("edit"); drawer=state.getBoolean("drawer");
            selectingApp=state.getBoolean("selecting"); pendingIconId=state.getString("icon");
            pendingWidgetId=state.getInt("widget",-1); syncing=state.getBoolean("syncing"); pendingRebindId=state.getString("rebind");
        }
        profile=Profile.load(this);
        render();
    }
    @Override protected void onStart(){
        super.onStart();
        try{widgetHost.startListening();}catch(RuntimeException ignored){}
        if(launcher!=null)try{launcher.registerCallback(appsCallback);}catch(RuntimeException ignored){}
        appsDirty=true;
    }
    @Override protected void onResume(){
        super.onResume();
        if(!syncing){
            profile=Profile.load(this);
            reconcileWidgetIds();
            render();
        }
    }
    @Override protected void onStop(){
        if(launcher!=null)try{launcher.unregisterCallback(appsCallback);}catch(RuntimeException ignored){}
        try{widgetHost.stopListening();}catch(RuntimeException ignored){}
        super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putBoolean("edit",edit);out.putBoolean("drawer",drawer);
        out.putBoolean("selecting",selectingApp);out.putString("icon",pendingIconId);
        out.putInt("widget",pendingWidgetId);out.putBoolean("syncing",syncing);out.putString("rebind",pendingRebindId);
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);
        if(Intent.ACTION_MAIN.equals(intent.getAction())&&(drawer||edit)){drawer=false;edit=false;selectingApp=false;render();}
    }
    @Override public void onBackPressed(){
        if(drawer){dismissKeyboard();drawer=false;selectingApp=false;render();}
        else if(edit){edit=false;render();}
        // Let Android handle Back outside launcher sub-screens; do not trap HOME.
        else super.onBackPressed();
    }

    private void markApps(){
        appsDirty=true; icons.clear();
        if(drawer&&search!=null) applyFilter(search.getText().toString());
        else if(canvas!=null) renderCards();
    }
    private void loadApps(){
        if(!appsDirty)return;
        apps.clear();byKey.clear();
        if(launcher!=null)try{
            List<LauncherActivityInfo> infos=launcher.getActivityList(null,Process.myUserHandle());
            for(LauncherActivityInfo li:infos){
                ComponentName c=li.getComponentName();
                if(!getPackageName().equals(c.getPackageName())){
                    HomeApp a=new HomeApp(c,li.getLabel().toString(),li,null);
                    if(!byKey.containsKey(a.key)){apps.add(a);byKey.put(a.key,a);}
                }
            }
        }catch(RuntimeException ignored){}
        Intent intent=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for(ResolveInfo ri:getPackageManager().queryIntentActivities(intent,0)){
            if(ri.activityInfo==null||getPackageName().equals(ri.activityInfo.packageName)) continue;
            ComponentName c=new ComponentName(ri.activityInfo.packageName,ri.activityInfo.name);
            if(!byKey.containsKey(c.flattenToString())){
                HomeApp a=new HomeApp(c,ri.loadLabel(getPackageManager()).toString(),null,ri);
                apps.add(a);byKey.put(a.key,a);
            }
        }
        Collator collator=Collator.getInstance(new Locale("ru"));
        apps.sort((a,b)->collator.compare(a.label,b.label));
        appsDirty=false;
    }
    private void launch(HomeApp app){
        if(app==null){toast("Это приложение больше недоступно");return;}
        dismissKeyboard();
        try{
            if(launcher!=null&&app.info!=null) launcher.startMainActivity(app.component,Process.myUserHandle(),null,null);
            else startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(app.component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        }catch(RuntimeException e){toast("Не удалось открыть приложение");}
    }
    private static final class HomeApp {
        final ComponentName component;final String label;final String key;final LauncherActivityInfo info;final ResolveInfo resolve;
        HomeApp(ComponentName c,String label,LauncherActivityInfo info,ResolveInfo resolve){this.component=c;this.label=label;key=c.flattenToString();this.info=info;this.resolve=resolve;}
    }

    private int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private int withAlpha(int c,int a){return (c&0xffffff)|(Math.max(0,Math.min(255,a))<<24);}
    private int tone(int c,float white){
        int target=white<0?0:255;float f=Math.abs(white);
        return Color.rgb(Math.round(Color.red(c)*(1-f)+target*f),Math.round(Color.green(c)*(1-f)+target*f),Math.round(Color.blue(c)*(1-f)+target*f));
    }
    private int contrast(int color){return (Color.red(color)*299+Color.green(color)*587+Color.blue(color)*114)>151000?Color.rgb(18,22,28):Color.WHITE;}
    private GradientDrawable solid(int c,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(radius));return d;
    }
    private GradientDrawable cardBg(boolean editing){
        int alpha=Math.round(255f*Math.max(0,Math.min(100,profile.opacity))/100f);
        int fill=tone(profile.background,contrast(profile.background)==Color.WHITE?.14f:-.06f);
        GradientDrawable d=solid(withAlpha(fill,alpha),profile.corner);
        if(editing)d.setStroke(dp(1),withAlpha(profile.accent,180));
        return d;
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(Math.max(10,size));
        t.setTextColor(color);t.setTypeface(Typeface.create(profile.fontFamily,bold?Typeface.BOLD:Typeface.NORMAL));
        t.setGravity(Gravity.CENTER_VERTICAL);t.setIncludeFontPadding(false);return t;
    }
    private TextView button(String label,String description,int fg,int bg,View.OnClickListener action){
        TextView v=text(label,14,fg,true);v.setGravity(Gravity.CENTER);v.setContentDescription(description);
        v.setMinHeight(dp(48));v.setPadding(dp(6),dp(7),dp(6),dp(7));v.setBackground(solid(bg,Math.min(20,profile.corner)));
        v.setClickable(true);v.setFocusable(true);v.setOnClickListener(action);return v;
    }
    private LinearLayout linear(boolean vertical){
        LinearLayout line=new LinearLayout(this);line.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);return line;
    }
    private void action(String value){
        if(value==null)return;
        if("drawer".equals(value)){drawer=true;selectingApp=false;render();}
        else if("panel".equals(value))startActivity(new Intent(this,SystemPanelActivity.class));
        else if("settings".equals(value))startActivity(new Intent(this,SettingsActivity.class));
        else if("terminal".equals(value))startActivity(new Intent(this,TerminalActivity.class));
        else if("edit".equals(value)){edit=!edit;drawer=false;render();}
    }
    private void render(){
        if(profile==null)return;
        if(canvas!=null)canvas.removeCallbacks(holdEmpty);
        canvas=null;search=null;
        final boolean shown=profile.showStatusBar;
        if(Build.VERSION.SDK_INT>=30 && getWindow().getInsetsController()!=null){
            WindowInsetsController ctl=getWindow().getInsetsController();
            if(shown)ctl.show(WindowInsets.Type.statusBars());else {ctl.hide(WindowInsets.Type.statusBars());ctl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);}
            int flags=contrast(profile.background)==Color.WHITE?0:WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            ctl.setSystemBarsAppearance(flags,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }else if(shown)getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        else getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        else getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        getWindow().setStatusBarColor(profile.background);getWindow().setNavigationBarColor(profile.background);
        // Resize contents with the IME; the decor still positions the app inside visible system bars.
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        FrameLayout surface=new FrameLayout(this);surface.setBackgroundColor(profile.background);
        View paint=new View(this);
        GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{profile.background,profile.background,tone(profile.accent,-.77f)});
        paint.setBackground(gradient);
        if(Build.VERSION.SDK_INT>=31 && profile.blur>0){
            float radius=dp(Math.min(profile.blur,48));if(radius>0)paint.setRenderEffect(RenderEffect.createBlurEffect(radius,radius,Shader.TileMode.CLAMP));
        }
        surface.addView(paint,new FrameLayout.LayoutParams(-1,-1));
        root=linear(true);root.setPadding(dp(16),dp(10),dp(16),dp(12));
        surface.addView(root,new FrameLayout.LayoutParams(-1,-1));
        setContentView(surface);
        applyInsets(surface);
        buildHeader();
        content=linear(true);
        root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        nav=linear(false);nav.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.topMargin=dp(9);
        root.addView(nav,np);
        if(drawer)buildDrawer();else buildHome();
        buildNavigation();
        if(profile.animations && (drawer||edit)){ content.setAlpha(.85f);content.animate().alpha(1).setDuration(150).start(); }
    }
    private void applyInsets(View surface){
        surface.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                android.graphics.Insets ime=insets.getInsets(WindowInsets.Type.ime());
                v.setPadding(bars.left,bars.top,bars.right,Math.max(bars.bottom,ime.bottom));
            }else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        surface.requestApplyInsets();
    }
    private void buildHeader(){
        LinearLayout header=linear(false);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(dp(1),0,dp(1),dp(9));
        TextView word=text("FORMA",18,profile.foreground,true);word.setLetterSpacing(.18f);
        header.addView(word,new LinearLayout.LayoutParams(0,dp(48),1));
        if(edit&&!drawer){
            TextView badge=text("РЕДАКТОР",11,profile.accent,true);badge.setLetterSpacing(.09f);
            header.addView(badge,new LinearLayout.LayoutParams(-2,dp(44)));
        }
        root.addView(header,new LinearLayout.LayoutParams(-1,-2));
    }
    private void addNav(String name,String description,boolean main,View.OnClickListener action){
        int bg=main?profile.accent:withAlpha(profile.foreground,24);
        int fg=main?contrast(bg):profile.foreground;
        TextView v=button(name,description,fg,bg,action);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(49),1);
        if(nav.getChildCount()>0)p.leftMargin=dp(7);nav.addView(v,p);
    }
    private void buildNavigation(){
        if(drawer){
            addNav("Домой","На домашний экран",false,v->{dismissKeyboard();drawer=false;selectingApp=false;render();});
            if(!selectingApp)addNav("Настройки","Настройки лаунчера",true,v->{dismissKeyboard();action("settings");});
            return;
        }
        if(edit){
            addNav("+ Добавить","Добавить элемент",true,v->showAdd());
            addNav("Готово","Завершить редактирование",false,v->action("edit"));
        }else{
            addNav("Панель","Центр управления",false,v->action("panel"));
            addNav("Приложения","Все приложения",true,v->action("drawer"));
            addNav("Настр.","Настройки лаунчера",false,v->action("settings"));
            addNav("Правка","Редактор рабочего стола",false,v->action("edit"));
        }
    }
    private void buildHome(){
        canvas=new HomeCanvas(this);
        content.addView(canvas,new LinearLayout.LayoutParams(-1,0,1));
        canvas.setOnTouchListener((v,e)->{
            if(edit||v!=canvas)return false;
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
                downX=e.getX();downY=e.getY();v.postDelayed(holdEmpty,ViewConfiguration.getLongPressTimeout());return true;
            }
            if(e.getActionMasked()==MotionEvent.ACTION_MOVE &&
                    (Math.abs(e.getX()-downX)>touchSlop||Math.abs(e.getY()-downY)>touchSlop))v.removeCallbacks(holdEmpty);
            if(e.getActionMasked()==MotionEvent.ACTION_CANCEL)v.removeCallbacks(holdEmpty);
            if(e.getActionMasked()==MotionEvent.ACTION_UP){
                v.removeCallbacks(holdEmpty);
                float dx=e.getX()-downX,dy=e.getY()-downY;
                if(Math.abs(dy)>dp(54)&&Math.abs(dy)>Math.abs(dx)*1.4f){
                    action(dy<0?profile.swipeUp:profile.swipeDown);lastTap=0;
                }else if(Math.abs(dx)<touchSlop&&Math.abs(dy)<touchSlop){
                    long now=android.os.SystemClock.uptimeMillis();
                    if(lastTap!=0&&now-lastTap<ViewConfiguration.getDoubleTapTimeout()){action(profile.doubleTap);lastTap=0;}else lastTap=now;
                    v.performClick();
                }
                return true;
            }
            return true;
        });
        if(edit){
            TextView info=text("Тяни карточку или угол ↘. Нажми ⋯ для параметров.",12,withAlpha(profile.foreground,190),false);
            info.setGravity(Gravity.CENTER);info.setPadding(0,dp(5),0,0);
            content.addView(info,new LinearLayout.LayoutParams(-1,dp(26)));
        }
        renderCards();
    }
    private void renderCards(){
        if(canvas==null||drawer)return;
        loadApps();
        canvas.removeAllViews();
        for(Profile.Item item:profile.items){
            View card=renderCard(item);
            HomeCanvas.Layout layout=new HomeCanvas.Layout(item);
            canvas.addView(card,layout);
        }
        if(profile.items.isEmpty()){
            TextView empty=text("Твой рабочий стол\nДобавь часы, ярлыки или виджеты в редакторе.",15,withAlpha(profile.foreground,170),false);
            empty.setGravity(Gravity.CENTER);empty.setPadding(dp(12),0,dp(12),0);
            Profile.Item blank=new Profile.Item();blank.x=.08f;blank.y=.32f;blank.w=.84f;blank.h=.21f;
            canvas.addView(empty,new HomeCanvas.Layout(blank));
        }
    }
    private View renderCard(Profile.Item item){
        FrameLayout holder=new FrameLayout(this);holder.setBackground(cardBg(edit));
        holder.setClipToOutline(true);
        FrameLayout inside=new FrameLayout(this);holder.addView(inside,new FrameLayout.LayoutParams(-1,-1));
        String kind=item.kind;
        if("widget".equals(kind)) renderWidget(item,inside);
        else if("clock".equals(kind)) renderClock(inside);
        else if("note".equals(kind)) renderNote(item,inside);
        else renderShortcut(item,inside);
        if(edit){
            // Higher than the embedded widgets/app click handlers so editor gestures stay local.
            View drag=new View(this);drag.setContentDescription("Переместить "+label(item));
            holder.addView(drag,new FrameLayout.LayoutParams(-1,-1));
            installEditorTouch(drag,holder,item,false);
            TextView options=editBubble("⋯","Параметры: "+label(item));
            FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(dp(46),dp(46),Gravity.TOP|Gravity.END);
            holder.addView(options,p);options.setOnClickListener(v->itemOptions(item));
            TextView resize=editBubble("↘","Изменить размер: "+label(item));
            FrameLayout.LayoutParams r=new FrameLayout.LayoutParams(dp(46),dp(46),Gravity.BOTTOM|Gravity.END);
            holder.addView(resize,r);installEditorTouch(resize,holder,item,true);
        }else if(!"widget".equals(kind)&&!"clock".equals(kind)&&!"note".equals(kind)){
            holder.setClickable(true);holder.setFocusable(true);holder.setContentDescription(label(item));
            holder.setOnClickListener(v->{
                if("app".equals(item.kind))launch(byKey.get(item.target));else action(item.kind);
            });
            holder.setOnLongClickListener(v->{edit=true;render();return true;});
        }
        return holder;
    }
    private TextView editBubble(String label,String desc){
        TextView v=text(label,18,contrast(profile.accent),true);v.setGravity(Gravity.CENTER);
        v.setContentDescription(desc);v.setBackground(solid(profile.accent,13));
        v.setClickable(true);v.setFocusable(true);return v;
    }
    private void renderClock(FrameLayout inside){
        LinearLayout stack=linear(true);stack.setGravity(Gravity.CENTER);stack.setPadding(dp(6),0,dp(6),0);
        TextClock time=new TextClock(this);time.setFormat12Hour("h:mm");time.setFormat24Hour("HH:mm");
        time.setGravity(Gravity.CENTER);time.setTextColor(profile.foreground);time.setTextSize(Math.max(26,profile.fontSize*3.25f));
        time.setTypeface(Typeface.create(profile.fontFamily,Typeface.BOLD));time.setIncludeFontPadding(false);
        TextClock date=new TextClock(this);date.setFormat12Hour("EEE, d MMM");date.setFormat24Hour("EEE, d MMM");
        date.setGravity(Gravity.CENTER);date.setTextColor(profile.accent);date.setTextSize(Math.max(12,profile.fontSize));
        stack.addView(time,new LinearLayout.LayoutParams(-1,-2));stack.addView(date,new LinearLayout.LayoutParams(-1,-2));
        inside.addView(stack,new FrameLayout.LayoutParams(-1,-1));
    }
    private void renderNote(Profile.Item item,FrameLayout inside){
        LinearLayout stack=linear(true);stack.setGravity(Gravity.CENTER_VERTICAL);stack.setPadding(dp(13),dp(5),dp(13),dp(5));
        TextView subtitle=text(label(item),Math.max(12,profile.fontSize),profile.accent,true);
        subtitle.setSingleLine();stack.addView(subtitle,new LinearLayout.LayoutParams(-1,-2));
        TextView note=text(item.target==null?"":item.target,Math.max(12,profile.fontSize),profile.foreground,false);
        note.setMaxLines(4);note.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(5);stack.addView(note,p);
        inside.addView(stack,new FrameLayout.LayoutParams(-1,-1));
    }
    private void renderShortcut(Profile.Item item,FrameLayout inside){
        LinearLayout stack=linear(true);stack.setGravity(Gravity.CENTER);stack.setPadding(dp(4),dp(3),dp(4),dp(3));
        Drawable image=customDrawable(item.iconUri);
        HomeApp app="app".equals(item.kind)?byKey.get(item.target):null;
        if(image==null && app!=null)image=appDrawable(app);
        if(image!=null){
            ImageView icon=new ImageView(this);icon.setScaleType(ImageView.ScaleType.FIT_CENTER);icon.setImageDrawable(image);
            stack.addView(icon,new LinearLayout.LayoutParams(dp(37),dp(37)));
        }else{
            TextView glyph=text(glyph(item.kind),27,profile.accent,true);glyph.setGravity(Gravity.CENTER);
            stack.addView(glyph,new LinearLayout.LayoutParams(-1,dp(37)));
        }
        if(profile.showLabels||!"app".equals(item.kind)){
            TextView name=text(label(item),Math.max(11,profile.fontSize-1),profile.foreground,true);
            name.setSingleLine();name.setEllipsize(android.text.TextUtils.TruncateAt.END);name.setGravity(Gravity.CENTER);
            stack.addView(name,new LinearLayout.LayoutParams(-1,dp(24)));
        }
        inside.addView(stack,new FrameLayout.LayoutParams(-1,-1));
    }
    private String label(Profile.Item i){
        if(i.label!=null&&!i.label.trim().isEmpty())return i.label;
        if(i.kind==null)return "Карточка";
        switch(i.kind){
            case "clock":return "Часы";case "note":return "Заметка";case "panel":return "Панель";
            case "settings":return "Настройки";case "drawer":return "Приложения";case "terminal":return "Терминал";
            case "widget":return "Виджет";default: HomeApp a=byKey.get(i.target);return a==null?"Приложение":a.label;
        }
    }
    private String glyph(String kind){
        if(kind==null)return "•";
        switch(kind){case "terminal":return ">_";case "panel":return "≡";case "drawer":return "⊞";case "settings":return "⚙";default:return "◉";}
    }
    private Drawable appDrawable(HomeApp app){
        // Keep a finite cache; package changes invalidate it.
        if(!icons.containsKey(app.key)){
            try{Drawable d=app.info!=null?app.info.getIcon(0):app.resolve.loadIcon(getPackageManager());
                if(icons.size()>180)icons.clear();
                icons.put(app.key,d);
            }catch(RuntimeException ignored){icons.put(app.key,null);}
        }
        return icons.get(app.key);
    }
    private Drawable customDrawable(String raw){
        if(raw==null||raw.isEmpty())return null;
        String key="custom:"+raw;
        if(icons.containsKey(key))return icons.get(key);
        try{
            Uri uri=Uri.parse(raw);if(!"content".equals(uri.getScheme()))return null;
            BitmapFactory.Options guess=new BitmapFactory.Options();guess.inJustDecodeBounds=true;
            try(InputStream in=getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,guess);}
            int step=1;while(Math.max(guess.outWidth,guess.outHeight)/step>192 && step < 16384)step*=2;
            BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=step;
            Bitmap b;try(InputStream in=getContentResolver().openInputStream(uri)){b=BitmapFactory.decodeStream(in,null,opts);}
            Drawable result=b==null?null:new android.graphics.drawable.BitmapDrawable(getResources(),b);
            if(icons.size()>180)icons.clear();
            icons.put(key,result);return result;
        }catch(Exception|OutOfMemoryError e){icons.put(key,null);return null;}
    }

    private void installEditorTouch(View target,View card,Profile.Item item,boolean resize){
        final float[] gesture=new float[6];final boolean[] moved={false};
        target.setOnTouchListener((v,event)->{
            HomeCanvas box=canvas;
            if(box==null||box.getWidth()==0||box.getHeight()==0)return false;
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    gesture[0]=event.getRawX();gesture[1]=event.getRawY();gesture[2]=item.x;gesture[3]=item.y;
                    gesture[4]=item.w;gesture[5]=item.h;moved[0]=false;v.getParent().requestDisallowInterceptTouchEvent(true);return true;
                case MotionEvent.ACTION_MOVE:
                    float dx=event.getRawX()-gesture[0],dy=event.getRawY()-gesture[1];
                    if(Math.abs(dx)>touchSlop||Math.abs(dy)>touchSlop)moved[0]=true;
                    if(!moved[0])return true;
                    if(resize){
                        item.w=clamp(gesture[4]+dx/box.getWidth(),Math.min(.18f,1-item.x),1-item.x);
                        item.h=clamp(gesture[5]+dy/box.getHeight(),Math.min(.12f,1-item.y),1-item.y);
                    }else{
                        item.x=clamp(gesture[2]+dx/box.getWidth(),0,1-item.w);
                        item.y=clamp(gesture[3]+dy/box.getHeight(),0,1-item.h);
                    }
                    box.placeDuringGesture(card,item,resize);return true;
                case MotionEvent.ACTION_UP:
                    if(!moved[0]){v.performClick();itemOptions(item);}
                    else{save();if(resize&&"widget".equals(item.kind))updateWidgetSize(card,item);}
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    item.x=gesture[2];item.y=gesture[3];item.w=gesture[4];item.h=gesture[5];
                    box.placeDuringGesture(card,item,resize);return true;
                default:return true;
            }
        });
    }
    private static float clamp(float n,float lo,float hi){return Math.max(lo,Math.min(hi,n));}
    private void save(){profile.save(this);}
    private void showAdd(){
        if(profile.items.size()>=40){toast("На рабочем столе уже 40 элементов");return;}
        final String[] names={"Ярлык приложения","Системный виджет","Часы","Заметка","Центр управления","Терминал","Настройки","Меню приложений"};
        final String[] kinds={"app","widget","clock","note","panel","terminal","settings","drawer"};
        new AlertDialog.Builder(this).setTitle("Добавить на рабочий стол").setItems(names,(d,n)->{
            String kind=kinds[n];
            if("app".equals(kind)){drawer=true;selectingApp=true;render();}
            else if("widget".equals(kind))chooseWidget();
            else if("note".equals(kind)){Profile.Item item=newItem(kind);item.target="";editTextItem(item,true);}
            else addItem(newItem(kind));
        }).setNegativeButton("Отмена",null).show();
    }
    private Profile.Item newItem(String kind){
        Profile.Item i=new Profile.Item();i.id=UUID.randomUUID().toString();i.kind=kind;i.label="";i.target="";i.iconUri="";
        if("clock".equals(kind)||"note".equals(kind)){i.w=.92f;i.h=.24f;}
        else if("widget".equals(kind)){i.w=.92f;i.h=.28f;}
        else{i.w=.295f;i.h=.19f;}
        i.x=.03f;i.y=.03f;
        boolean placed=false;
        for(float y=.015f;y+i.h<=1.001&&!placed;y+=.065f)for(float x=.015f;x+i.w<=1.001;x+=.078f){
            boolean overlap=false;for(Profile.Item existing:profile.items)
                if(x<existing.x+existing.w+.016f&&x+i.w+.016f>existing.x&&y<existing.y+existing.h+.016f&&y+i.h+.016f>existing.y){overlap=true;break;}
            if(!overlap){i.x=x;i.y=y;placed=true;break;}
        }
        if(!placed){i.x=.06f+(profile.items.size()%4)*.025f;i.y=.06f+(profile.items.size()%6)*.055f;}
        return i;
    }
    private void addItem(Profile.Item i){profile.items.add(i);save();drawer=false;selectingApp=false;edit=true;render();}
    private void addApp(HomeApp app){
        if(profile.items.size()>=40){toast("На рабочем столе уже 40 элементов");return;}
        Profile.Item i=newItem("app");i.target=app.key;i.label=app.label;dismissKeyboard();addItem(i);
    }
    private void itemOptions(Profile.Item item){
        ArrayList<String> labels=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
        labels.add("Положение и размер");actions.add(()->editGeometry(item));
        if(!"widget".equals(item.kind)&&!"clock".equals(item.kind)){
            labels.add("note".equals(item.kind)?"Изменить заметку":"Название");actions.add(()->editTextItem(item,false));
        }
        if("app".equals(item.kind)){
            labels.add("Выбрать значок");actions.add(()->pickIcon(item));
            if(item.iconUri!=null&&!item.iconUri.isEmpty()){labels.add("Восстановить значок");actions.add(()->{item.iconUri="";save();renderCards();});}
        }
        labels.add("На передний план");actions.add(()->{profile.items.remove(item);profile.items.add(item);save();renderCards();});
        labels.add("Удалить");actions.add(()->new AlertDialog.Builder(this).setMessage("Убрать этот элемент с рабочего стола?")
                .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->removeItem(item)).show());
        new AlertDialog.Builder(this).setTitle(label(item)).setItems(labels.toArray(new String[0]),(d,w)->actions.get(w).run())
            .setNegativeButton("Закрыть",null).show();
    }
    private void editTextItem(Profile.Item item,boolean add){
        LinearLayout layout=linear(true);layout.setPadding(dp(20),0,dp(20),0);
        EditText title=new EditText(this);title.setHint("Название");title.setSingleLine(true);title.setText(label(item));
        title.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
        layout.addView(title,new LinearLayout.LayoutParams(-1,-2));
        EditText body=new EditText(this);
        if("note".equals(item.kind)){
            body.setHint("Текст заметки");body.setMinLines(2);body.setText(item.target);
            body.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2000)});
            layout.addView(body,new LinearLayout.LayoutParams(-1,-2));
        }
        new AlertDialog.Builder(this).setTitle("Параметры элемента").setView(layout).setNegativeButton("Отмена",null)
            .setPositiveButton("Сохранить",(d,w)->{item.label=title.getText().toString().trim();if("note".equals(item.kind))item.target=body.getText().toString();
                if(add)addItem(item);else{save();renderCards();}}).show();
    }
    private void editGeometry(Profile.Item item){
        LinearLayout layout=linear(true);layout.setPadding(dp(20),0,dp(20),0);
        final String[] ids={"Слева (%)","Сверху (%)","Ширина (%)","Высота (%)"};
        final float[] values={item.x,item.y,item.w,item.h}; final EditText[] fields=new EditText[4];
        for(int a=0;a<4;a++){
            TextView name=new TextView(this);name.setText(ids[a]);layout.addView(name);
            EditText f=new EditText(this);f.setSingleLine(true);f.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);f.setText(Integer.toString(Math.round(values[a]*100)));
            f.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(3)});fields[a]=f;layout.addView(f,new LinearLayout.LayoutParams(-1,-2));
        }
        new AlertDialog.Builder(this).setTitle("Положение и размер").setView(layout).setNegativeButton("Отмена",null)
            .setPositiveButton("Применить",(d,w)->{
                for(int a=0;a<4;a++)try{values[a]=Float.parseFloat(fields[a].getText().toString())/100;}catch(NumberFormatException ignored){}
                item.w=clamp(values[2],.18f,1);item.h=clamp(values[3],.12f,1);
                item.x=clamp(values[0],0,1-item.w);item.y=clamp(values[1],0,1-item.h);
                save();renderCards();
            }).show();
    }
    private void removeItem(Profile.Item item){
        if("widget".equals(item.kind)&&item.widgetId>0)try{widgetHost.deleteAppWidgetId(item.widgetId);}catch(RuntimeException ignored){}
        profile.items.remove(item);save();renderCards();
    }
    private void pickIcon(Profile.Item item){
        pendingIconId=item.id;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try{startActivityForResult(i,PICK_ICON);}catch(ActivityNotFoundException e){toast("Нет приложения для выбора изображения");}
    }

    private void buildDrawer(){
        loadApps();
        search=new EditText(this);search.setSingleLine(true);search.setHint(selectingApp?"Какое приложение добавить?":"Поиск приложения");
        search.setContentDescription("Поиск приложений");search.setTextColor(profile.foreground);search.setHintTextColor(withAlpha(profile.foreground,145));
        search.setTextSize(profile.fontSize);search.setPadding(dp(14),0,dp(14),0);
        search.setTypeface(Typeface.create(profile.fontFamily,Typeface.NORMAL));search.setBackground(cardBg(false));content.addView(search,new LinearLayout.LayoutParams(-1,dp(52)));
        appCount=text("",12,withAlpha(profile.foreground,180),false);appCount.setPadding(dp(4),0,0,0);
        content.addView(appCount,new LinearLayout.LayoutParams(-1,dp(32)));
        grid=new GridView(this);grid.setNumColumns(Math.max(1,Math.min(profile.drawerColumns,6)));
        grid.setVerticalSpacing(dp(7));grid.setHorizontalSpacing(dp(7));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);grid.setClipToPadding(false);grid.setPadding(0,0,0,dp(4));
        grid.setSelector(new android.graphics.drawable.ColorDrawable(withAlpha(profile.accent,65)));
        content.addView(grid,new LinearLayout.LayoutParams(-1,0,1));drawerAdapter=new DrawerAdapter();grid.setAdapter(drawerAdapter);
        grid.setOnItemClickListener((a,b,p,id)->{HomeApp app=filtered.get(p);if(selectingApp)addApp(app);else launch(app);});
        grid.setOnItemLongClickListener((a,b,p,id)->{final HomeApp app=filtered.get(p);
            new AlertDialog.Builder(this).setTitle(app.label).setItems(new String[]{"Добавить на рабочий стол","О приложении"},(d,n)->{
                if(n==0)addApp(app);else try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+app.component.getPackageName())));}
                catch(ActivityNotFoundException ex){toast("Настройки приложения недоступны");}
            }).setNegativeButton("Отмена",null).show();return true;});
        search.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int st,int c,int a){}
            @Override public void onTextChanged(CharSequence s,int st,int b,int c){applyFilter(s.toString());}
            @Override public void afterTextChanged(Editable e){}
        });
        // Keep the keyboard closed on open so the whole catalog is usable.
        root.setFocusableInTouchMode(true);root.requestFocus();
        applyFilter("");
    }
    private void applyFilter(String raw){
        loadApps();
        String query=raw.toLowerCase(Locale.ROOT).trim();filtered.clear();
        for(HomeApp a:apps)if(query.isEmpty()||a.label.toLowerCase(Locale.ROOT).contains(query)||a.component.getPackageName().toLowerCase(Locale.ROOT).contains(query))filtered.add(a);
        if(appCount!=null)appCount.setText(filtered.isEmpty()?"Ничего не найдено":"Приложения · "+filtered.size());
        if(drawerAdapter!=null)drawerAdapter.notifyDataSetChanged();
    }
    private final class DrawerAdapter extends BaseAdapter{
        @Override public int getCount(){return filtered.size();}
        @Override public HomeApp getItem(int p){return filtered.get(p);}
        @Override public long getItemId(int p){return p;}
        @Override public View getView(int p,View old, ViewGroup parent){
            HomeApp a=getItem(p);
            final boolean list=profile.drawerColumns<=1;
            LinearLayout cell=old instanceof LinearLayout?(LinearLayout)old:linear(!list);cell.removeAllViews();cell.setOrientation(list?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
            cell.setGravity(list?Gravity.CENTER_VERTICAL:Gravity.CENTER);cell.setPadding(dp(list?13:4),dp(4),dp(4),dp(4));
            cell.setLayoutParams(new AbsListView.LayoutParams(-1,dp(list?65:94)));
            cell.setContentDescription(a.label);cell.setBackground(cardBg(false));
            ImageView icon=new ImageView(MainActivity.this);icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Drawable drawable=null;
            for(Profile.Item item:profile.items)if("app".equals(item.kind)&&a.key.equals(item.target)&&item.iconUri!=null&&!item.iconUri.isEmpty()){drawable=customDrawable(item.iconUri);if(drawable!=null)break;}
            icon.setImageDrawable(drawable==null?appDrawable(a):drawable);
            cell.addView(icon,new LinearLayout.LayoutParams(dp(38),dp(38)));
            if(list||profile.showLabels){
                TextView label=text(a.label,Math.max(11,profile.fontSize-(list?0:2)),profile.foreground,true);
                label.setSingleLine();label.setEllipsize(android.text.TextUtils.TruncateAt.END);if(!list)label.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(list?0:-1,dp(24),list?1:0);
                if(list)q.leftMargin=dp(12);else q.topMargin=dp(5);cell.addView(label,q);
            }
            return cell;
        }
    }
    private void dismissKeyboard(){
        View v=getCurrentFocus();
        if(v!=null){InputMethodManager imm=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
            if(imm!=null)imm.hideSoftInputFromWindow(v.getWindowToken(),0);}
    }
    private void toast(String message){Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
    private String pendingRebindId;
    private void reconcileWidgetIds(){
        try {
            java.util.HashSet<Integer> keep=new java.util.HashSet<>();
            for(Profile.Item item:profile.items)if("widget".equals(item.kind) && item.widgetId>0)keep.add(item.widgetId);
            if(pendingWidgetId>0)keep.add(pendingWidgetId);
            for(int id:widgetHost.getAppWidgetIds())if(!keep.contains(id))widgetHost.deleteAppWidgetId(id);
        }catch(RuntimeException ignored){}
    }
    private void chooseWidget(){
        ArrayList<AppWidgetProviderInfo> providers=new ArrayList<>(widgets.getInstalledProviders());
        Collator names=Collator.getInstance(new Locale("ru"));
        providers.sort((a,b)->names.compare(widgetLabel(a),widgetLabel(b)));
        if(providers.isEmpty()){toast("Доступных виджетов нет");return;}
        String[] titles=new String[providers.size()];
        for(int i=0;i<titles.length;i++)titles[i]=widgetLabel(providers.get(i))+" · "+providers.get(i).provider.getPackageName();
        new AlertDialog.Builder(this).setTitle("Системные виджеты").setItems(titles,(d,n)->beginWidget(providers.get(n),null))
                .setNegativeButton("Отмена",null).show();
    }
    private String widgetLabel(AppWidgetProviderInfo info){
        try{String label=info.loadLabel(getPackageManager());return label==null?"Виджет":label;}
        catch(RuntimeException ignored){return "Виджет";}
    }
    private void beginWidget(AppWidgetProviderInfo info,Profile.Item rebind){
        if(pendingWidgetId!=-1)return;
        pendingRebindId=rebind==null?null:rebind.id;
        try{
            pendingWidgetId=widgetHost.allocateAppWidgetId();syncing=true;
            if(widgets.bindAppWidgetIdIfAllowed(pendingWidgetId,info.getProfile(),info.provider,null)){
                configureOrAttach();
            }else{
                Intent intent=new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,pendingWidgetId)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER,info.provider)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE,info.getProfile());
                startActivityForResult(intent,BIND_WIDGET);
            }
        }catch(RuntimeException e){abortWidget();toast("Android не разрешил привязать этот виджет");}
    }
    private void configureOrAttach(){
        AppWidgetProviderInfo info=widgets.getAppWidgetInfo(pendingWidgetId);
        if(info==null){abortWidget();toast("Виджет не привязан");return;}
        boolean optional=Build.VERSION.SDK_INT>=31&&(info.widgetFeatures&AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL)!=0;
        if(info.configure!=null&&!optional){
            try{widgetHost.startAppWidgetConfigureActivityForResult(this,pendingWidgetId,0,CONFIG_WIDGET,null);}
            catch(RuntimeException e){abortWidget();toast("Настройка виджета недоступна");}
        }else attachWidget();
    }
    private void attachWidget(){
        AppWidgetProviderInfo info=widgets.getAppWidgetInfo(pendingWidgetId);
        if(info==null){abortWidget();toast("Нет данных о виджете");return;}
        Profile.Item current=null;
        for(Profile.Item i:profile.items)if(i.id!=null&&i.id.equals(pendingRebindId)){current=i;break;}
        Profile.Item item=current==null?newItem("widget"):current;
        item.widgetId=pendingWidgetId;item.target=info.provider.flattenToString();item.label=widgetLabel(info);
        pendingRebindId=null;pendingWidgetId=-1;syncing=false;
        if(current==null)addItem(item);else{save();render();}
    }
    private void abortWidget(){
        if(pendingWidgetId!=-1)try{widgetHost.deleteAppWidgetId(pendingWidgetId);}catch(RuntimeException ignored){}
        pendingRebindId=null;pendingWidgetId=-1;syncing=false;
    }
    private void renderWidget(Profile.Item item,FrameLayout inside){
        AppWidgetProviderInfo info=item.widgetId>0?widgets.getAppWidgetInfo(item.widgetId):null;
        if(info!=null&&info.provider.flattenToString().equals(item.target))try{
            AppWidgetHostView view=widgetHost.createView(this,item.widgetId,info);
            view.setAppWidget(item.widgetId,info);
            inside.addView(view,new FrameLayout.LayoutParams(-1,-1));
            view.post(()->updateWidgetViewSize(view));
            return;
        }catch(RuntimeException ignored){}
        TextView missing=button("Подключить виджет","Подключить виджет "+label(item),profile.foreground,Color.TRANSPARENT,v->{
            for(AppWidgetProviderInfo p:widgets.getInstalledProviders())if(p.provider.flattenToString().equals(item.target)){
                beginWidget(p,item);return;
            }
            toast("Поставщик виджета не найден");
        });
        inside.addView(missing,new FrameLayout.LayoutParams(-1,-1));
    }
    private void updateWidgetSize(View root,Profile.Item item){
        if(!(root instanceof ViewGroup))return;
        ViewGroup group=(ViewGroup)root;
        for(int i=0;i<group.getChildCount();i++){
            View child=group.getChildAt(i);
            if(child instanceof AppWidgetHostView)updateWidgetViewSize((AppWidgetHostView)child);
            else updateWidgetSize(child,item);
        }
    }
    private void updateWidgetViewSize(AppWidgetHostView view){
        if(view.getWidth()<1||view.getHeight()<1)return;
        float density=getResources().getDisplayMetrics().density;
        int w=Math.round(view.getWidth()/density),h=Math.round(view.getHeight()/density);
        try{view.updateAppWidgetSize(null,w,h,w,h);}catch(RuntimeException ignored){}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==PICK_ICON){
            String selected=pendingIconId;pendingIconId=null;
            if(result!=RESULT_OK||data==null||data.getData()==null||selected==null)return;
            Uri uri=data.getData();
            if(!"content".equals(uri.getScheme())){toast("Файл недоступен");return;}
            try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
            catch(SecurityException e){toast("Источник не разрешает сохранить доступ к файлу");return;}
            if(customDrawable(uri.toString())==null){toast("Не удалось прочитать изображение");return;}
            for(Profile.Item i:profile.items)if(selected.equals(i.id)){i.iconUri=uri.toString();save();renderCards();return;}
        }else if(request==BIND_WIDGET){
            if(result==RESULT_OK)configureOrAttach();else{abortWidget();render();}
        }else if(request==CONFIG_WIDGET){
            if(result==RESULT_OK)attachWidget();else{abortWidget();render();}
        }
    }
}
