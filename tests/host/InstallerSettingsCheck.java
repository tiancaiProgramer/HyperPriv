package io.github.hyperpriv;

public final class InstallerSettingsCheck {
    public static void main(String[] args)throws Exception{
        for(boolean verify:new boolean[]{false,true})
            for(String guard:new String[]{"1","0","null"}){
                InstallerSettings s=InstallerSettings.parse("HP "+verify+" "+guard);
                Boolean expected="null".equals(guard)?null:Boolean.valueOf("1".equals(guard));
                if(s.verify!=verify||!java.util.Objects.equals(s.guard,expected))
                    throw new AssertionError("incorrect installer state");
            }
        for(String line:new String[]{null,"","HP false","HP false 2","HP true 0 extra","HP unknown 1","HP false unknown 0","HP false false 0 extra"}){
            try{InstallerSettings.parse(line);throw new AssertionError("accepted: "+line);}
            catch(InstallerSettings.Failure expected){}
        }
        InstallerSettings on=InstallerSettings.parse("HP true 1");
        InstallerSettings one=InstallerSettings.parse("HP false 1");
        InstallerSettings off=InstallerSettings.parse("HP false 0");
        InstallerSettings unknown=InstallerSettings.parse("HP false null");
        check(new InstallerSettings.Visit(true,on).report(one),"应用安全验证：开启 → 关闭\n安全守护：仍为开启");
        check(new InstallerSettings.Visit(false,one).report(off),"安全守护：开启 → 关闭\n应用安全验证：仍为关闭");
        check(new InstallerSettings.Visit(false,on).report(off),"安全守护：开启 → 关闭\n应用安全验证：开启 → 关闭");
        check(new InstallerSettings.Visit(true,off).report(on),"应用安全验证：关闭 → 开启\n安全守护：关闭 → 开启");
        check(new InstallerSettings.Visit(false,on).report(on),"安全守护：仍为开启\n应用安全验证：仍为开启");
        check(new InstallerSettings.Visit(false,unknown).report(off),"安全守护：状态未知，无法比较\n应用安全验证：仍为关闭");
        check(new InstallerSettings.Visit(false,one).report(unknown),"安全守护：状态未知，无法比较\n应用安全验证：仍为关闭");
        System.out.println("Installer settings: 6 snapshots, invalid responses and 7 visit comparisons passed");
    }
    private static void check(String actual,String expected){
        if(!expected.equals(actual))throw new AssertionError(actual);
    }
}
