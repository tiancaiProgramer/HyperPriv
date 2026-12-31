package io.github.hyperpriv;

/** Installer settings and ad ownership are scoped to this one verified APK. */
final class InstallerUi {
    static final String PACKAGE = "com.miui.packageinstaller";
    static final String HASH = "9df4851c315ddc87a9e14889bc7f38a36a6bedce7b4f8a6451374cada7d8df5c";
    static boolean matches(long version,String hash){return version==54502L && HASH.equals(hash);}
    static boolean migrated(String key){return "ads".equals(key)||"completed_tip".equals(key);}
    private InstallerUi(){}
}
