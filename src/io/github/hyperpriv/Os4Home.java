package io.github.hyperpriv;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

final class Os4Home {
    static boolean nativeLauncher(Context context) {
        if (Build.VERSION.SDK_INT < 37) return false;
        try {
            ApplicationInfo app = context.getPackageManager().getApplicationInfo(Appearance.HOME, 0);
            int system = ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP;
            return (app.flags & system) != 0 && (app.flags & ApplicationInfo.FLAG_HAS_CODE) == 0;
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return false;
        }
    }

    static boolean write(float target) throws IOException, InterruptedException {
        String result=call(target);
        return result!=null && result.contains("isIconNewScaleApplied=true");
    }
    private static String call(Float size) throws IOException, InterruptedException {
        int user = android.os.Process.myUid() / 100000;
        String operation = size == null ? "getIconScaleInfo"
                : "setIconScale --extra iconNewScale:f:" + Float.toString(size);
        String command = "/system/bin/content call --user " + user
                + " --uri content://com.miui.home.launcher.settings --method " + operation;
        Process p = new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start();
        try {
            if (!p.waitFor(8, TimeUnit.SECONDS) || p.exitValue() != 0) return null;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                for (String line; (line = reader.readLine()) != null;)
                    if (line.startsWith("Result: Bundle[")) return line;
            }
            return null;
        } finally {
            if (p.isAlive()) p.destroyForcibly();
        }
    }

    static HomeIconScale read() throws IOException, InterruptedException {
        return HomeIconScale.parse(call(null));
    }

    static HomeIconScale apply(HomeIconScale prior, int percent) throws IOException, InterruptedException {
        HomeIconScale actual = read();
        if (!prior.sameGrid(actual) || actual.current != prior.current) return actual;
        float target = actual.value(percent);
        if (actual.current != target) {
            String result = call(target);
            if (result == null || !result.contains("isIconNewScaleApplied=true")) return read();
        }
        return read();
    }

    private Os4Home() {}
}
