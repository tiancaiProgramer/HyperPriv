package io.github.hyperpriv;

import java.util.*;

/** Exact installer profile. The matched build delegates all advertising options to NoAdMi. */
final class InstallerUi {
    static final String PACKAGE = "com.miui.packageinstaller";
    static final String HASH = "9df4851c315ddc87a9e14889bc7f38a36a6bedce7b4f8a6451374cada7d8df5c";
    private static final List<Rule> RULES = Collections.unmodifiableList(Arrays.asList(
        // The 54502 virus-scan switch, its loading fragment and its scan request.
        new Rule(PACKAGE,54502L,"i2.n","r","Z","safe_hints","false",new String[]{"Landroid/content/Context;"}),
        new Rule(PACKAGE,54502L,"com.miui.packageInstaller.b0","b","Ljava/lang/Object;","safe_hints","null",
                new String[]{"Ljava/lang/String;","Lcom/miui/packageInstaller/model/ApkInfo;","Lz3/d;"}),
        new Rule(PACKAGE,54502L,"com.miui.packageInstaller.NewInstallerPrepareActivity","D1","V","safe_hints","null",new String[0]),
        // r() picks the FullSafeInstallHint cards, including the unverified-app 安全提醒.
        new Rule(PACKAGE,54502L,"w2.b","r","LK2/b;","safe_hints","null",
                new String[]{"Lcom/miui/packageInstaller/model/CloudParams;","Lcom/miui/packageInstaller/model/ApkInfo;"})
    ));
    static boolean matches(long version,String hash){return version==54502L && HASH.equals(hash);}
    static boolean migrated(String key){return "ads".equals(key)||"completed_tip".equals(key);}
    static boolean handles(String key){return "safe_hints".equals(key);}
    static boolean exact(Rule rule){return RULES.contains(rule);}
    static List<Rule> select(long version,String hash,boolean compatibility){
        List<Rule> rules=Compatibility.select(Profiles.ALL,PACKAGE,version,compatibility);
        if(!matches(version,hash))return rules;
        // Do not let compatibility fallback profiles reintroduce either migrated group.
        rules.removeIf(r->migrated(r.group)||handles(r.group));
        rules.addAll(RULES);
        return rules;
    }
    private InstallerUi(){}
}
