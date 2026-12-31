package io.github.hyperpriv;
import java.util.*;
/** These existing standard features gained new EU component mappings; absent declarations hide their controls. */
final class FeaturePresence {
    static final Set<String> CHECKED=Collections.unmodifiableSet(new HashSet<>(Arrays.asList("ads","scan","rate","upload","cloud","guards","completed_tip","safe_hints","root_detection","permission_tips","safepay_scan","systemhelper_report","core_system_update","accessibility_keep","usb_intercept","risk_notice")));
    static final class Coverage {
        final int found,total;
        final boolean complete;
        Coverage(int found,int total,boolean complete){this.found=found;this.total=total;this.complete=complete;}
        String label(){
            if(!complete)return "入口检查未完成";
            if(found==0)return "未匹配到入口";
            return (found==total?"入口已匹配 ":"仅部分入口匹配 ")+found+"/"+total;
        }
    }
    static Map<String,Coverage> coverage(List<Rule> rules,DexEntrances.Result scan){
        Map<String,Set<String>> groups=new LinkedHashMap<>();
        for(Rule rule:rules)if(CHECKED.contains(rule.group))
            groups.computeIfAbsent(rule.group,k->new HashSet<>()).add(DexEntrances.signature(rule));
        Map<String,Coverage> result=new LinkedHashMap<>();
        for(Map.Entry<String,Set<String>> group:groups.entrySet()){
            int count=0;
            if(scan!=null)for(String signature:group.getValue())if(scan.found.contains(signature))count++;
            result.put(group.getKey(),new Coverage(count,group.getValue().size(),scan!=null&&scan.complete));
        }
        return Collections.unmodifiableMap(result);
    }
    static Map<String,String> absent(Map<String,List<Rule>> candidates,Map<String,DexEntrances.Result> scans){
        Set<String> considered=new HashSet<>(CHECKED),present=new HashSet<>(),unknown=new HashSet<>();
        for(Rule[] table:new Rule[][]{Profiles.ALL,ExtraTargets.ALL})for(Rule rule:table)if(CHECKED.contains(rule.group)&&!candidates.containsKey(rule.pkg))unknown.add(rule.group);
        for(Map.Entry<String,List<Rule>> entry:candidates.entrySet()){
            DexEntrances.Result scan=scans.get(entry.getKey());
            for(Rule rule:entry.getValue())if(CHECKED.contains(rule.group)){
                considered.add(rule.group);
                if(scan==null||!scan.complete)unknown.add(rule.group);
                if(scan!=null&&scan.found.contains(DexEntrances.signature(rule)))present.add(rule.group);
            }
        }
        Map<String,String> absent=new HashMap<>();
        for(String key:considered)if(!present.contains(key)&&!unknown.contains(key))absent.put(key,"当前组件没有匹配的功能入口");
        return absent;
    }
    private FeaturePresence(){}
}
