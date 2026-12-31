package io.github.hyperpriv;
import java.util.*;
public final class FeaturePresenceCheck {
 static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
 static Rule rule(String pkg,String method){return new Rule(pkg,1,"fixture.Target",method,"V","core_system_update","null",new String[0]);}
 public static void main(String[] args){
  List<Rule> ui=InstallerUi.select(54502,InstallerUi.HASH,false);
  require(ui.size()==4&&ui.stream().allMatch(InstallerUi::exact),"only remaining strict entries");
  for(long version:new long[]{53601,55500}){
    List<Rule> legacy=InstallerUi.select(version,"legacy",false);
    for(String group:new String[]{"ads","completed_tip"})
      require(legacy.stream().anyMatch(r->group.equals(r.group)),"legacy group removed: "+version+" "+group);
  }
  require(InstallerUi.select(54502,"different",false).isEmpty(),"version alone must not grant an exact match");
  require(InstallerUi.select(54502,"different",true).stream().noneMatch(InstallerUi::exact),"wrong build UI override");
  require(InstallerUi.select(55500,InstallerUi.HASH,true).stream().noneMatch(InstallerUi::exact),"wrong version UI override");
  List<Rule> mixed=InstallerUi.select(54502,InstallerUi.HASH,true);
  require(mixed.stream().filter(r->InstallerUi.handles(r.group)).count()==4,"do not stack fallback installer UI rules");
  for(List<Rule> selected:Arrays.asList(ui,mixed))
      require(selected.stream().noneMatch(r->InstallerUi.migrated(r.group)),"migrated rule restored");
  Set<String> found=new HashSet<>();
  found.add(DexEntrances.signature(ui.get(0)));
  Map<String,FeaturePresence.Coverage> partial=FeaturePresence.coverage(ui,new DexEntrances.Result(true,found));
  require(partial.get("safe_hints").found==1&&partial.get("safe_hints").total==4&&partial.get("safe_hints").label().contains("部分"),"mixed entry coverage");
  require(!partial.containsKey("completed_tip")&&!partial.containsKey("ads"),"no retired coverage");
  require(!FeaturePresence.coverage(ui,new DexEntrances.Result(false,found)).get("safe_hints").complete,"incomplete dex");
  for(Rule r:ui)found.add(DexEntrances.signature(r));
  require(FeaturePresence.coverage(ui,new DexEntrances.Result(true,found)).get("safe_hints").found==4,"remaining entries");
  Rule app=rule("com.miui.packageinstaller","app"),system=rule("android","system");
  Map<String,List<Rule>> rules=new HashMap<>();rules.put("com.miui.packageinstaller",Arrays.asList(app));rules.put("android",Arrays.asList(system));
  Map<String,DexEntrances.Result> scans=new HashMap<>();scans.put("com.miui.packageinstaller",new DexEntrances.Result(true,Collections.emptySet()));scans.put("android",new DexEntrances.Result(true,Collections.singleton(DexEntrances.signature(system))));
  require(!FeaturePresence.absent(rules,scans).containsKey("core_system_update"),"one real cross-component entrance must keep the option");
  scans.put("android",new DexEntrances.Result(true,Collections.emptySet()));
  Map<String,String> absent=FeaturePresence.absent(rules,scans);require(absent.containsKey("core_system_update"),"confirmed absent entrance visible");
  for(boolean eu:new boolean[]{false,true})require(new RomPolicy.State(eu,false,Collections.emptyMap(),Collections.emptySet(),absent).hidden("core_system_update"),"presence filtering must apply to both ROM types");
  scans.put("android",new DexEntrances.Result(false,Collections.emptySet()));require(!FeaturePresence.absent(rules,scans).containsKey("core_system_update"),"read error treated as missing method");
  scans.remove("android");require(!FeaturePresence.absent(rules,scans).containsKey("core_system_update"),"uninspected component treated as absent");
  RomPolicy.State standard=new RomPolicy.State(false,false,Collections.emptyMap(),Collections.singleton("com.mobiletools.systemhelper"));
  require(standard.hidden("systemhelper_report"),"missing standard component visible");
  require(!standard.hidden("cloud"),"unrelated component hidden");
  rules.put("com.mobiletools.systemhelper",Collections.emptyList());scans.put("com.mobiletools.systemhelper",new DexEntrances.Result(true,Collections.emptySet()));
  require(FeaturePresence.absent(rules,scans).containsKey("systemhelper_report"),"profile with no selected implementation visible");
  System.out.println("Feature presence: standard/EU absence, cross-component union and unknown-read preservation passed");
 }
}
