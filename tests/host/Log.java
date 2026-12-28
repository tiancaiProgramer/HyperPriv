package android.util;
/** Host-only logging stand-in for callbacks that also write to Android logcat. */
public final class Log {
    public static final int INFO=4, WARN=5;
    public static int i(String tag,String message){return 0;}
    public static int w(String tag,String message){return 0;}
    public static int w(String tag,String message,Throwable error){return 0;}
}
