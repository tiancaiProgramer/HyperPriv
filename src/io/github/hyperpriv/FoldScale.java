package io.github.hyperpriv;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

/** Only the verified native Fold 3 launcher. All privileged work runs in the app, off the UI thread. */
final class FoldScale {
    static final Appearance.Value OPTION = Appearance.Value.FOLD_ICON_120;
    private static final String APK = "/product/priv-app/MiuiHome/MiuiHome.apk";
    private static final String SHA = "d5f8b62571d22e641720c3c28778346de88d0427986ad57a5dd3923ec8288542";

    private static File tool(Context c) {
        return new File(c.getApplicationInfo().nativeLibraryDir, "libfoldscale.so");
    }
    static boolean supported(Context c) {
        if (!"babylon".equals(Build.DEVICE) || Build.VERSION.SDK_INT != 37 || !tool(c).canExecute()
                || android.os.Process.myUid()/100000 != 0) return false;
        try {
            android.content.pm.PackageInfo home=c.getPackageManager().getPackageInfo(Appearance.HOME,0);
            return "RELEASE-8.01.03.339-261102-12021927-R".equals(home.versionName)
                    && APK.equals(home.applicationInfo.sourceDir);
        } catch (Exception e) { return false; }
    }
    static boolean enabled(Context c) {
        return Settings.local(c).getInt(OPTION.key,0)==1;
    }

    static synchronized boolean change(Context c,boolean enable,boolean automatic) {
        if (!supported(c) || (enable && !Settings.local(c).getBoolean("master",true))
                || (automatic && !enabled(c))) return false;
        try {
            HomeIconScale grid=Os4Home.read();
            if (grid==null || !grid.verifiedFoldGrid()) return false;
            String file=tool(c).getAbsolutePath();
            if (!file.matches("/data/app/[a-zA-Z0-9_./=~+-]+/lib/arm64/libfoldscale[.]so")) return false;
            String command="test \"$(/system/bin/sha256sum "+APK+" | /system/bin/cut -d ' ' -f 1)\" = "+SHA+
                    " && exec '"+file+"' "+(enable?"enable":"disable");
            Process child=new ProcessBuilder("su","-c",command).start();
            try {
                int status=child.waitFor(8,TimeUnit.SECONDS)?child.exitValue():-1;
                if (status==20 && automatic && grid.current==grid.foldTarget()) return true;
                if (status!=0 && status!=20) {
                    Log.w("HyperPriv","Fold scale check failed "+status);
                    return false;
                }
            } finally { if (child.isAlive()) child.destroyForcibly(); }
            // A stale provider cache can report 120% while the frame still shows the stock size.
            // Force a real transition; writes within 0.01 are ignored by this launcher.
            float target=enable?grid.foldTarget():grid.base;
            float intermediate=enable?grid.base:grid.min;
            if (Math.abs(grid.current-intermediate)>.01f) {
                if (!Os4Home.write(intermediate)) return false;
                Thread.sleep(450);
            }
            HomeIconScale ready=Os4Home.read();
            if (ready==null || !ready.verifiedFoldGrid() || ready.cellWidth!=grid.cellWidth) return false;
            if (enable && ready.max+.0001f<target) {
                if (!Os4Home.write(grid.min)) return false;
                Thread.sleep(450);
            }
            if (!Os4Home.write(target)) return false;
            HomeIconScale after=Os4Home.read();
            boolean ok=after!=null && after.cellWidth==grid.cellWidth && Math.abs(after.current-target)<.0001f;
            Log.i("HyperPriv","Fold scale "+(automatic?"restore":"manual")+" target="+target+" verified="+ok);
            return ok;
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        catch (IOException|RuntimeException e) { Log.w("HyperPriv","Fold scale unavailable",e); }
        return false;
    }
    private FoldScale() {}
}
