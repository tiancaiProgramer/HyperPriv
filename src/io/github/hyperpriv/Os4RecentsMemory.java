package io.github.hyperpriv;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;

/** Native MiuiHome has no RecentsContainer. Show one passive reading on entry, never a polling service. */
final class Os4RecentsMemory extends BroadcastReceiver implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final String ACTION = "com.miui.powerkeeper.RECENT_TASK";
    private final Context context;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean listening;
    private RecentsTaskObserver observer;
    private boolean observerUnavailable;
    private TextView badge;
    private WindowManager windows;
    private final Runnable display = () -> {
        try {
            if (enabled() && homeInFront()) show();
        } catch (RuntimeException error) {
            hide();
            Log.w("HyperPriv", "OS4 memory display unavailable: " + error.getClass().getSimpleName());
        }
    };
    private final Runnable dismiss = this::hide;
    private final Runnable checkForeground = () -> { if (badge != null && !homeInFront()) hide(); };
    private final Runnable taskChanged = () -> {
        if (badge != null && !homeInFront()) {
            hide();
            Log.i("HyperPriv","OS4 recents memory hidden on task change");
        }
    };

    private void observeTasks(boolean enable) {
        if (observerUnavailable || (!enable && observer == null)) return;
        try {
            // Post back after dispatch. The listener must not modify SystemUI's list mid-iteration.
            if (observer == null) observer = new RecentsTaskObserver(context.getClassLoader(),
                    () -> main.post(taskChanged));
            observer.setSubscribed(enable);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            observerUnavailable=true;
            Log.w("HyperPriv","OS4 task callback unavailable: " + e.getClass().getSimpleName());
        }
    }

    Os4RecentsMemory(Context context, SharedPreferences prefs) {
        this.context=context;
        this.prefs=prefs;
        prefs.registerOnSharedPreferenceChangeListener(this);
        main.post(this::sync);
    }

    private boolean enabled() {
        return prefs.getBoolean("master", true) && prefs.getBoolean(Appearance.RECENTS_MEMORY, false)
                && prefs.getBoolean(Compatibility.KEY, Options.defaultValue(Compatibility.KEY));
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (key == null || "master".equals(key) || Appearance.RECENTS_MEMORY.equals(key)
                || Compatibility.KEY.equals(key)) main.post(this::sync);
    }

    private void sync() {
        try {
            if (enabled() == listening) return;
            if (!listening) {
                context.registerReceiver(this, new IntentFilter(ACTION),
                        "android.permission.MANAGE_ACTIVITY_TASKS", main, Context.RECEIVER_EXPORTED);
                listening=true;
            } else {
                hide();
                context.unregisterReceiver(this);
                listening=false;
            }
            Log.i("HyperPriv", "OS4 recents memory active=" + listening);
        } catch (RuntimeException error) {
            Log.w("HyperPriv", "OS4 recents registration unavailable: " + error.getClass().getSimpleName());
        }
    }

    @Override public void onReceive(Context c, Intent event) {
        if (!ACTION.equals(event.getAction())) return;
        hide();
        if (listening && enabled() && event.getBooleanExtra("isEnter", false)) main.postDelayed(display, 260);
    }

    private boolean homeInFront() {
        try {
            if (context.getSystemService(KeyguardManager.class).isKeyguardLocked()) return false;
            List<ActivityManager.RunningTaskInfo> tasks=context.getSystemService(ActivityManager.class).getRunningTasks(1);
            return !tasks.isEmpty() && tasks.get(0).topActivity != null
                    && Appearance.HOME.equals(tasks.get(0).topActivity.getPackageName());
        } catch (RuntimeException unavailable) { return false; }
    }

    private void show() {
        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
        context.getSystemService(ActivityManager.class).getMemoryInfo(info);
        if (info.totalMem<=0 || info.availMem<0 || info.availMem>info.totalMem) return;
        int type=WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        android.view.Display screen=context.getSystemService(android.hardware.display.DisplayManager.class)
                .getDisplay(android.view.Display.DEFAULT_DISPLAY);
        if (screen==null) return;
        Context ui=context.createWindowContext(screen,type,null);
        windows=ui.getSystemService(WindowManager.class);
        float density=ui.getResources().getDisplayMetrics().density;
        TextView text=new TextView(ui);
        text.setText(String.format(Locale.getDefault(),"可用 %.2f GiB  /  共 %.2f GiB",
                info.availMem/1073741824.0,info.totalMem/1073741824.0));
        text.setTextSize(14);
        text.setTextColor(Color.WHITE);
        text.setGravity(Gravity.CENTER);
        int px=Math.round(6*density);
        text.setPadding(px*2,px,px*2,px);
        GradientDrawable background=new GradientDrawable();
        background.setColor(0xb3212427);
        background.setCornerRadius(24*density);
        text.setBackground(background);
        WindowManager.LayoutParams params=new WindowManager.LayoutParams(-2,-2,type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        params.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;
        params.y=px*2;
        params.setTitle("HyperPrivRecentsMemory");
        windows.addView(text,params);
        badge=text;
        // Some transitions straight to an app omit the exit broadcast. Keep timed fallbacks for
        // builds without the SystemUI listener and for missed task notifications.
        observeTasks(true);
        main.postDelayed(checkForeground, 750);
        main.postDelayed(checkForeground, 1600);
        main.postDelayed(dismiss, 2800);
        Log.i("HyperPriv","appearance hit os4_recents_memory");
    }

    private void hide() {
        observeTasks(false);
        main.removeCallbacks(taskChanged);
        main.removeCallbacks(display);
        main.removeCallbacks(checkForeground);
        main.removeCallbacks(dismiss);
        if (badge!=null) {
            try { windows.removeViewImmediate(badge); }
            catch (RuntimeException ignored) {}
        }
        badge=null;
        windows=null;
    }
}
