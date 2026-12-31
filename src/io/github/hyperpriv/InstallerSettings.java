package io.github.hyperpriv;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/** On-demand snapshot of the matched installer's settings, not module preferences. */
final class InstallerSettings {
    enum Action { READ, VERIFY }
    static final class Failure extends IOException {
        Failure(String message){super(message);}
    }
    final boolean verify;
    final Boolean guard;

    private InstallerSettings(boolean verify,Boolean guard){
        this.verify=verify;
        this.guard=guard;
    }

    /** Record both switches: changing one in the system UI may also affect the other. */
    static final class Visit implements java.io.Serializable {
        private static final long serialVersionUID=1L;
        final boolean verification;
        private final boolean verify;
        private final Boolean guard;

        Visit(boolean verification,InstallerSettings before){
            this.verification=verification;
            verify=before.verify;
            guard=before.guard;
        }

        private static String change(Boolean before,Boolean after){
            if(before==null||after==null)return "状态未知，无法比较";
            if(before.equals(after))return after?"仍为开启":"仍为关闭";
            return after?"关闭 → 开启":"开启 → 关闭";
        }

        String report(InstallerSettings after){
            String v="应用安全验证："+change(verify,after.verify);
            String g="安全守护："+change(guard,after.guard);
            return verification?v+"\n"+g:g+"\n"+v;
        }
    }

    static InstallerSettings parse(String line) throws Failure {
        if(line==null||!line.matches("HP (true|false) (0|1|null)"))
            throw new Failure("未能读取安装器状态");
        String[] values=line.split(" ");
        return new InstallerSettings(Boolean.parseBoolean(values[1]),
                "null".equals(values[2])?null:Boolean.valueOf("1".equals(values[2])));
    }

    static synchronized InstallerSettings run(Context context,Action action) throws IOException,InterruptedException {
        try{
            PackageInfo info=context.getPackageManager().getPackageInfo(InstallerUi.PACKAGE,0);
            if(!InstallerUi.matches(info.getLongVersionCode(),EuEnvironment.hash(info.applicationInfo.sourceDir)))
                throw new Failure("安装器版本已变化，请重新打开 HyperPriv");
        }catch(PackageManager.NameNotFoundException missing){
            throw new Failure("未找到安装器");
        }
        StringBuilder command=new StringBuilder("set -- ").append(android.os.Process.myUid()/100000)
                .append(' ').append(action.name()).append('\n');
        try(BufferedReader in=new BufferedReader(new InputStreamReader(context.getAssets().open("installer54502.sh"),"UTF-8"))){
            for(String line;(line=in.readLine())!=null;)command.append(line).append('\n');
        }catch(IOException e){
            throw new Failure("无法加载安装器脚本 · "+e.getClass().getSimpleName());
        }
        Process child;
        try{
            // KernelSU otherwise inherits the app's isolated /data/user mount on Y700.
            child=new ProcessBuilder("su","-M","-c",command.toString()).redirectErrorStream(true).start();
        }catch(IOException e){
            throw new Failure("无法启动 su，请检查 HyperPriv 的 Root 授权");
        }
        try{
            if(!child.waitFor(15,TimeUnit.SECONDS))throw new Failure("操作超时，请检查 Root 授权");
            if(child.exitValue()==3)throw new Failure("安装器配置异常或正在保存，请稍后重试");
            String result=null,stage="Root";
            try(BufferedReader in=new BufferedReader(new InputStreamReader(child.getInputStream()))){
                for(String line;(line=in.readLine())!=null;){
                    if(line.startsWith("Error:"))throw new Failure("无法打开应用安全验证");
                    if(line.equals("HP_ACCESS"))stage="访问安装器目录";
                    if(line.equals("HP_PREFS"))stage="读取安装器配置";
                    if(line.startsWith("HP "))result=line;
                }
            }
            if(child.exitValue()!=0)throw new Failure(stage+"失败 · "+child.exitValue());
            return parse(result);
        }finally{
            if(child.isAlive())child.destroyForcibly();
        }
    }
}
