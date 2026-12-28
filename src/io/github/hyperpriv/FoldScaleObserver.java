package io.github.hyperpriv;

import android.app.ActivityManager;
import android.content.*;
import android.os.*;
import android.util.Log;

/** Task changes are only hints. Run the restore once per launcher process. */
final class FoldScaleObserver extends BroadcastReceiver implements SharedPreferences.OnSharedPreferenceChangeListener {
    private final Context context;
    private final SharedPreferences prefs;
    private final Handler main=new Handler(Looper.getMainLooper());
    private RecentsTaskObserver tasks;
    private boolean listening,busy;
    private int restored,attempts,lastPid;
    private final Runnable check=this::check;
    FoldScaleObserver(Context c, SharedPreferences p) {
        context=c; prefs=p;
        prefs.registerOnSharedPreferenceChangeListener(this);
        main.post(this::sync);
    }
    private boolean enabled() {
        return prefs.getBoolean("master",true) && prefs.getInt(Appearance.Value.FOLD_ICON_120.key,0)==1;
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences p,String k) {
        if (k==null || k.equals("master") || k.equals(Appearance.Value.FOLD_ICON_120.key)) main.post(this::sync);
    }
    private void sync() {
        try {
            if (enabled()==listening) return;
            if (!listening) {
                IntentFilter f=new IntentFilter(Intent.ACTION_USER_PRESENT);
                f.addAction(Intent.ACTION_USER_UNLOCKED);
                f.addAction(Intent.ACTION_SCREEN_ON);
                f.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
                context.registerReceiver(this,f,Context.RECEIVER_NOT_EXPORTED);
                listening=true;
                schedule();
                tasks=new RecentsTaskObserver(context.getClassLoader(),this::schedule);
                tasks.setSubscribed(true);
            } else {
                listening=false;
                main.removeCallbacks(check);
                context.unregisterReceiver(this);
                if (tasks!=null) tasks.setSubscribed(false);
                restored=lastPid=attempts=0;
            }
        } catch (Exception|LinkageError e) { Log.w("HyperPriv","Fold scale observer",e); }
    }
    @Override public void onReceive(Context context,Intent intent) { schedule(); }
    private void schedule() {
        if (!main.hasCallbacks(check)) main.postDelayed(check,1200);
    }
    private void check() {
        if (!listening || busy || !enabled()) return;
        try {
            if (!context.getSystemService(UserManager.class).isUserUnlocked()) return;
            ActivityManager am=context.getSystemService(ActivityManager.class);
            for (ActivityManager.RunningAppProcessInfo info:am.getRunningAppProcesses()) {
                if (!Appearance.HOME.equals(info.processName) || info.pid<=0) continue;
                int pid=info.pid;
                if (pid==restored) return;
                if (pid!=lastPid) { lastPid=pid; attempts=0; }
                if (attempts>=3) return;
                attempts++;
                busy=true;
                new Thread(()->restore(pid),"HyperPriv-FoldRestore").start();
                return;
            }
        } catch (RuntimeException e) { Log.w("HyperPriv","Fold scale process check",e); }
    }
    private void restore(int pid) {
        boolean ok=false;
        try {
            Bundle answer=context.getContentResolver().call(android.net.Uri.parse("content://io.github.hyperpriv.homeScale"),
                    "restoreFoldScale",null,null);
            ok=answer!=null && answer.getBoolean("ok");
        } catch (RuntimeException e) { Log.w("HyperPriv","Fold scale request",e); }
        final boolean done=ok;
        main.post(()->{
            busy=false;
            if (!listening) return;
            if (done) restored=pid;
            Log.i("HyperPriv","Fold scale pid="+pid+" restored="+done);
            if (!done && attempts<3) main.postDelayed(check,4000);
        });
    }
}
