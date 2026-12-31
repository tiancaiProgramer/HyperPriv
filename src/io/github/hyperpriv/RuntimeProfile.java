package io.github.hyperpriv;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.*;
/** Same binary on standard and EU ROMs; only audited facts suppress a feature. */
final class RuntimeProfile {
    private static volatile RomPolicy.State current=RomPolicy.normal();
    private static volatile HelperCompatibility.Match helper;
    private static HdmiCompatibility.Match hdmiMatch=HdmiCompatibility.Match.NONE;
    private static Map<String,AppearanceSupport.Match> appearanceMatches=Collections.emptyMap();
    private static AppearanceSupport.StatusMatch statusMatch=AppearanceSupport.StatusMatch.NONE;
    private static boolean navHeightAvailable;
    private static Map<String,Map<String,FeaturePresence.Coverage>> coverage=Collections.emptyMap();
    static FeaturePresence.Coverage coverage(String pkg,String key){
        return coverage.getOrDefault(pkg,Collections.emptyMap()).get(key);
    }
    static boolean exactInstallerUi(long version){
        return InstallerUi.matches(version,current.hashes.get(InstallerUi.PACKAGE));
    }
    static String installerSummary(){
        int full=0,partial=0,missing=0;
        for(Map.Entry<String,FeaturePresence.Coverage> entry:coverage.getOrDefault(InstallerUi.PACKAGE,Collections.emptyMap()).entrySet()){
            if(!InstallerUi.PACKAGE.equals(UiCatalog.target(entry.getKey())))continue;
            FeaturePresence.Coverage feature=entry.getValue();
            if(!feature.complete)return "入口检查未完成";
            if(feature.found==0)missing++;
            else if(feature.found==feature.total)full++;
            else partial++;
        }
        if(full+partial+missing==0)return "入口检查未完成";
        return "按功能核对入口 · 完整 "+full+" · 部分 "+partial+" · 缺失 "+missing;
    }
    static HdmiCompatibility.Match hdmiMatch(){return hdmiMatch;}
    static AppearanceSupport.Match appearanceMatch(String key){
        if(Appearance.STATUS.equals(key))return statusMatch.match;
        return appearanceMatches.getOrDefault(key,AppearanceSupport.Match.NONE);
    }
    static boolean appearanceOptionAvailable(Appearance.Value value){
        return statusMatch.supports(value);
    }
    static boolean hasAppearance(String key){
        return AppearanceSupport.showEntry(appearanceMatch(key),current.hidden(key));
    }
    static boolean hasAnyAppearanceOption(Appearance.Value... values){
        return statusMatch.supportsAny(values);
    }
    private static boolean nativeHome;
    static boolean usesNativeHome(){return nativeHome;}
    static boolean navigationRegionAvailable(){return navHeightAvailable;}
    static boolean batteryStyleAvailable(int mode){return statusMatch.supportsBatteryStyle(mode);}
    static void helper(HelperCompatibility.Match match){helper=match;}
    static RomPolicy.State state(){return current;}
    static void apply(RomPolicy.State state){helper=null;current=state;}
    static boolean eu(){return current.eu;}
    static boolean allowed(String key){return Options.accepts(key)&&!current.hidden(key);}
    static boolean defaultValue(String key){return current.defaultValue(key);}
    static boolean register(Rule rule){return !current.skip(rule);}
    static List<Rule> select(Rule[] rules,String pkg,long version,boolean compatibility){
        if(pkg.equals(HelperCompatibility.PACKAGE)&&rules==Profiles.ALL&&helper!=null){List<Rule> out=new ArrayList<>();for(Rule r:helper.rules)if(register(r))out.add(r);return out;}
        List<Rule> candidates=rules==Profiles.ALL&&InstallerUi.PACKAGE.equals(pkg)
                ?InstallerUi.select(version,current.hashes.get(pkg),compatibility)
                :Compatibility.select(rules,pkg,version,compatibility);
        List<Rule> out=new ArrayList<>();for(Rule r:candidates)if(register(r))out.add(r);return out;
    }
    static void initializeSystem(){helper=null;current=new RomPolicy.State(EuEnvironment.isEuRom(),EuEnvironment.international(),Collections.emptyMap(),Collections.emptySet());}
    static void initializePackage(String pkg,String hash){helper=null;Map<String,String> hashes=new HashMap<>();hashes.put(pkg,hash);current=new RomPolicy.State(EuEnvironment.isEuRom(),EuEnvironment.international(),hashes,Collections.emptySet());}
    static void initializeUi(Context context){
        boolean eu=EuEnvironment.isEuRom();Map<String,String> hashes=new HashMap<>();Set<String> missing=new HashSet<>();
        helper=null;
        hdmiMatch=HdmiCompatibility.Match.NONE;
        statusMatch=AppearanceSupport.StatusMatch.NONE;
        navHeightAvailable=false;
        nativeHome=Os4Home.nativeLauncher(context);
        Map<String,AppearanceSupport.Match> appearance=new HashMap<>();
        Map<String,List<Rule>> candidates=new HashMap<>();Map<String,DexEntrances.Result> scans=new HashMap<>();
        for(String pkg:Options.TARGETS)try{
            PackageInfo info=context.getPackageManager().getPackageInfo(pkg,0);
            String appearanceHash=null;
            for(String key:Appearance.KEYS)if(pkg.equals(Appearance.target(key))){
                if(appearanceHash==null)appearanceHash=EuEnvironment.hash(info.applicationInfo.sourceDir);
                if(Appearance.STATUS.equals(key))
                    statusMatch=AppearanceSupport.matchStatus(Build.VERSION.SDK_INT,info.getLongVersionCode(),
                            appearanceHash,info.applicationInfo.sourceDir,info.applicationInfo.splitSourceDirs,true);
                else appearance.put(key,AppearanceSupport.match(key,Build.VERSION.SDK_INT,info.getLongVersionCode(),
                            appearanceHash,info.applicationInfo.sourceDir,info.applicationInfo.splitSourceDirs,true));
            }
            if(pkg.equals(HdmiCompatibility.PACKAGE)){
                hdmiMatch=HdmiCompatibility.resolve(Build.VERSION.SDK_INT,info.getLongVersionCode(),
                        appearanceHash,info.applicationInfo.sourceDir,
                        info.applicationInfo.splitSourceDirs,true);
            }
            if(pkg.equals(Appearance.SYSTEM_UI))navHeightAvailable=AppearanceSupport.supportsNavHeight(
                    info.applicationInfo.sourceDir,info.applicationInfo.splitSourceDirs);
            if(pkg.equals(HelperCompatibility.PACKAGE))helper=HelperCompatibility.resolve(info.getLongVersionCode(),EuEnvironment.hash(info.applicationInfo.sourceDir),info.applicationInfo.sourceDir,Settings.local(context).getBoolean(Compatibility.KEY,Options.defaultValue(Compatibility.KEY)));
            if(InstallerUi.PACKAGE.equals(pkg)||eu&&(pkg.equals("com.miui.securitycenter")||pkg.equals("com.android.settings")||pkg.equals("com.miui.guardprovider")))hashes.put(pkg,EuEnvironment.hash(info.applicationInfo.sourceDir));
            List<Rule> rules=presenceRules(pkg,info.getLongVersionCode(),hashes.get(pkg));
            candidates.put(pkg,rules);
            if(!rules.isEmpty()){
                List<String> paths=new ArrayList<>();paths.add(info.applicationInfo.sourceDir);
                if(info.applicationInfo.splitSourceDirs!=null)Collections.addAll(paths,info.applicationInfo.splitSourceDirs);
                scans.put(pkg,DexEntrances.inspect(paths.toArray(new String[0]),rules));
            }else scans.put(pkg,new DexEntrances.Result(true,Collections.emptySet()));
        }catch(PackageManager.NameNotFoundException error){missing.add(pkg);}catch(Exception error){/* Unknown, not proof of absence. */}
        List<Rule> system=presenceRules("android",Build.VERSION.SDK_INT,null);candidates.put("android",system);
        scans.put("android",DexEntrances.inspect(new String[]{"/system/framework/services.jar","/system_ext/framework/miui-services.jar","/system/framework/framework.jar"},system));
        appearanceMatches=appearance;
        current=new RomPolicy.State(eu,EuEnvironment.international(),hashes,missing,FeaturePresence.absent(candidates,scans));
        Map<String,Map<String,FeaturePresence.Coverage>> results=new HashMap<>();
        for(Map.Entry<String,List<Rule>> entry:candidates.entrySet()){
            List<Rule> active=new ArrayList<>(entry.getValue());
            active.removeIf(r->!current.hidden(r.group)&&current.skip(r));
            results.put(entry.getKey(),FeaturePresence.coverage(active,scans.get(entry.getKey())));
        }
        coverage=results;
    }
    static List<Rule> presenceRules(String pkg,long version,String hash){
        List<Rule> out=new ArrayList<>();
        for(Rule[] table:new Rule[][]{Profiles.ALL,ExtraTargets.ALL}){
            Iterable<Rule> selected;
            if(table==Profiles.ALL&&InstallerUi.PACKAGE.equals(pkg))selected=InstallerUi.select(version,hash,true);
            else if(pkg.equals(HelperCompatibility.PACKAGE)&&table==Profiles.ALL&&helper!=null)selected=Arrays.asList(helper.rules);
            else selected=Compatibility.select(table,pkg,version,true);
            for(Rule r:selected)if(FeaturePresence.CHECKED.contains(r.group))out.add(r);
        }
        return out;
    }
    static boolean knownSystem(){return Compatibility.strictSystem(Build.VERSION.SDK_INT,Build.FINGERPRINT)||EuEnvironment.systemVerified();}
    static boolean hashMatches(String pkg,long version,String hash){
        if(pkg.equals(HelperCompatibility.PACKAGE))return HelperCompatibility.exact(version,hash);
        if(pkg.equals("com.android.settings")&&version==36L&&EuBuild.matches(pkg,version,hash))return true;
        String expected=Profiles.apkHash(pkg,version);return expected==null||expected.equals(hash);
    }
    private RuntimeProfile(){}
}
