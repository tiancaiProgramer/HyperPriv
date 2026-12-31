package io.github.hyperpriv;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
public final class DexEntrancesCheck {
 static void require(boolean value,String message){if(!value)throw new AssertionError(message);}
 static Rule rule(String cls,String method,String returns,String...params){return new Rule("fixture",1,cls,method,returns,"cloud","null",params);}
 public static void main(String[] args)throws Exception{
  Rule present=rule("io.github.hyperpriv.fixture.PresenceFixture","existing","I","Ljava/lang/String;"),ctor=rule("io.github.hyperpriv.fixture.PresenceFixture","<init>","V"),wrongReturn=rule(present.cls,"existing","Z","Ljava/lang/String;"),wrongParam=rule(present.cls,"existing","I","I"),reference=rule("java.lang.Integer","parseInt","I","Ljava/lang/String;");
  List<Rule> rules=Arrays.asList(present,ctor,wrongReturn,wrongParam,reference);
  DexEntrances.Result scan=DexEntrances.inspect(new String[]{args[0]},rules);
  require(scan.complete&&scan.found.size()==2&&scan.found.contains(DexEntrances.signature(present))&&scan.found.contains(DexEntrances.signature(ctor)),"declared method matching failed, references/overloads must not count");
  String field=DexEntrances.fieldSignature(present.cls,"marker","I");
  String wrongField=DexEntrances.fieldSignature(present.cls,"marker","Z");
  String foreignField=DexEntrances.fieldSignature("java.lang.Integer","MAX_VALUE","I");
  scan=DexEntrances.inspect(new String[]{args[0]},rules,Arrays.asList(field,wrongField,foreignField));
  require(scan.complete&&scan.found.size()==3&&scan.found.contains(field),"declared field or field type matching failed");
  Path corrupt=Paths.get(args[1]);try(ZipOutputStream zip=new ZipOutputStream(Files.newOutputStream(corrupt))){zip.putNextEntry(new ZipEntry("classes.dex"));zip.write(new byte[]{100,101,120,10});zip.closeEntry();}
  require(!DexEntrances.inspect(new String[]{corrupt.toString()},rules).complete,"corrupt DEX treated as proof of absence");
  require(!DexEntrances.inspect(new String[]{args[0]+".missing"},rules).complete,"read failure treated as absence");
  scan=DexEntrances.inspect(new String[]{args[0],corrupt.toString()},rules);require(!scan.complete&&scan.found.contains(DexEntrances.signature(present)),"partial read lost known match or asserted complete");
  System.out.println("DEX entrance scan: declared methods only, exact parameters/returns, constructors, corrupt/missing and partial inputs passed");

  require(AppearanceSupport.match(Appearance.ICONS,36,450001181L,"",args[0],null,true)==AppearanceSupport.Match.COMPATIBLE,
      "tablet launcher grid with getIconSize and cellSize must match in compatibility mode");
  require(AppearanceSupport.match(Appearance.ICONS,36,450001181L,"",args[0],null,false)==AppearanceSupport.Match.NONE
      &&AppearanceSupport.match(Appearance.ICONS,36,450001181L,"",args[2],null,true)==AppearanceSupport.Match.NONE,
      "tablet version alone must not enable launcher scaling");

  AppearanceSupport.StatusMatch status=AppearanceSupport.matchStatus(37,1,"",args[0],null,true);
  require(!AppearanceSupport.showEntry(AppearanceSupport.Match.NONE,false)
      &&!AppearanceSupport.showEntry(AppearanceSupport.Match.COMPATIBLE,true)
      &&AppearanceSupport.showEntry(AppearanceSupport.Match.COMPATIBLE,false)
      &&AppearanceSupport.showEntry(AppearanceSupport.Match.EXACT,false),
      "hide absent and unmatched entries while preserving compatible entries");
  require(!status.supportsAny(Appearance.Value.START_MARGIN,Appearance.Value.ICON_GAP)
      &&status.supportsAny(Appearance.Value.BATTERY,Appearance.Value.NOTIFICATIONS)
      &&!status.supports(Appearance.Value.NETWORK_ORDER),"partial profile must not leave empty sections");
  require(status.match==AppearanceSupport.Match.COMPATIBLE
      &&status.parts.equals(EnumSet.of(AppearanceSupport.StatusPart.NOTIFICATION_LIMIT)),
      "notification limit must match without a battery or phone-bar inflation callback");
  require(status.supports(Appearance.Value.NOTIFICATIONS)&&!status.supports(Appearance.Value.BATTERY)
      &&!status.supports(Appearance.Value.TOP_BAR_PERCENT)
      &&status.supports(Appearance.Value.PILL_OPACITY),"unsupported status settings must be excluded independently");
  require(status.supportsBatteryStyle(0)&&!status.supportsBatteryStyle(Appearance.BATTERY_CUTOUT_STYLE)
      &&!status.supportsBatteryStyle(Appearance.BATTERY_TOP_STYLE),"unmatched battery styles must fall back to system");
  require(AppearanceSupport.matchStatus(37,1,"",args[0],null,false).match==AppearanceSupport.Match.NONE,
      "structural match requires experimental compatibility");
  require(AppearanceSupport.matchStatus(37,1,"",corrupt.toString(),null,true).match==AppearanceSupport.Match.NONE,
      "unreadable APK must not enable experimental status hooks");
  status=AppearanceSupport.matchStatus(37,1,"",args[2],null,true);
  require(status.parts.equals(EnumSet.of(AppearanceSupport.StatusPart.NETWORK_ORDER)),
      "renamed methods alone must not match without the phone bar");
  status=AppearanceSupport.matchStatus(37,1,"",args[0],new String[]{args[2]},true);
  require(status.parts.equals(EnumSet.of(AppearanceSupport.StatusPart.NOTIFICATION_LIMIT,
      AppearanceSupport.StatusPart.NETWORK_SPEED,AppearanceSupport.StatusPart.BATTERY_STYLE,
      AppearanceSupport.StatusPart.NETWORK_ORDER)), "OS4 split declarations must match independently");
  require(AppearanceSupport.matchStatus(37,1,"",args[0],new String[]{args[2]},false).parts.isEmpty(),
      "OS4 aliases must respect the compatibility switch");
  CameraCompatibility.Profile camera=CameraCompatibility.FOLD_OS4;
  require(CameraCompatibility.match(camera.version,camera.apkHash,args[0],null,false).profile==camera
      &&CameraCompatibility.match(camera.version,camera.apkHash,args[0],new String[]{args[2]},true).profile==null
      &&CameraCompatibility.match(camera.version,"",args[0],null,true).profile==null,
      "camera profile requires matching APK or complete DEX identity");
  status=AppearanceSupport.matchStatus(36,202501210L,
      "0ac0c967145dd5cda61b682525ed78d6d25c8abc31e8e32789138bfb2813ebac",args[0],null,false);
  require(status.match==AppearanceSupport.Match.EXACT
      &&status.parts.equals(EnumSet.allOf(AppearanceSupport.StatusPart.class)),
      "verified SystemUI must keep all status options when experimental compatibility is off");
  require(status.supportsBatteryStyle(Appearance.BATTERY_TOP_STYLE)
      &&status.supports(Appearance.Value.TOP_BAR_PERCENT)
      &&status.supportsBatteryStyle(Appearance.BATTERY_CUTOUT_STYLE),"verified battery styles must appear in the selector");
  System.out.println("Status bar compatibility: independent options, experimental switch, unreadable APK and exact profile passed");
 }
}
