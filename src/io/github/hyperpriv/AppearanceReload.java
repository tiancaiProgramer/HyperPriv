package io.github.hyperpriv;

import android.content.Context;
import android.os.Process;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class AppearanceReload {
    enum Target {
        SYSTEM_UI(Appearance.SYSTEM_UI, "重载系统界面",
                "需要 Root 授权。系统界面会短暂消失，恢复后应用已保存的外观设置。"),
        HOME(Appearance.HOME, "重启系统桌面", "小米桌面会重新打开并加载桌面设置。需要 Root 授权。");

        final String pkg, title, description;

        Target(String pkg, String title, String description) {
            this.pkg = pkg;
            this.title = title;
            this.description = description;
        }

        String command(int user) {
            if (this == SYSTEM_UI) {
                String currentPid = "/system/bin/pidof -s " + pkg;
                return "old=$(" + currentPid + ") && test -n \"$old\" || exit 3\n"
                        + "kill -TERM \"$old\" || exit 1\n"
                        + "for attempt in 1 2 3 4 5 6 7 8 9 10; do\n"
                        + "    /system/bin/sleep 1\n"
                        + "    new=$(" + currentPid + ") || continue\n"
                        + "    if test -n \"$new\" && test \"$new\" != \"$old\"; then exit 0; fi\n"
                        + "done\n"
                        + "exit 4";
            }
            return "/system/bin/am force-stop --user " + user + " " + pkg
                    + " && /system/bin/am start --user " + user
                    + " -a android.intent.action.MAIN -c android.intent.category.HOME -p " + pkg;
        }
    }

    private static final AtomicBoolean BUSY = new AtomicBoolean();

    static String run(Context context, Target target) {
        if (!BUSY.compareAndSet(false, true)) return "正在重启，请稍候";
        java.lang.Process process = null;
        try {
            Settings.refreshScopes();
            if (Settings.scopes != null && !Settings.scopes.contains(target.pkg))
                return "请先在 LSPosed 中勾选对应作用域";
            if (!Settings.sync(context)) return "设置尚未同步，请检查 LSPosed 连接";
            process = new ProcessBuilder("su", "-c", target.command(Process.myUid() / 100_000))
                    .redirectErrorStream(true).redirectOutput(new File("/dev/null")).start();
            if (!process.waitFor(20, TimeUnit.SECONDS)) return "重启超时，请检查 Root 授权";
            int result = process.exitValue();
            if (target == Target.SYSTEM_UI) {
                if (result == 0) return "系统界面已重新启动";
                if (result == 3) return "未找到正在运行的系统界面";
                if (result == 4) return "暂未检测到系统界面重新启动";
            } else if (result == 0) {
                return "已发送重启请求";
            }
            return "重启失败，请检查 Root 授权或目标进程状态";
        } catch (IOException | SecurityException error) {
            return "无法执行重启，请检查 Root 授权";
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return "重启操作已中断";
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            BUSY.set(false);
        }
    }

    private AppearanceReload() {}
}
