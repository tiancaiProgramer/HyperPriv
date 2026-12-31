package io.github.hyperpriv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.EditText;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/** NoAdMi-style cards: group, inline submenu, then individual options. */
public final class MainActivity extends Activity {
    private static final int BG=0xfff7f6f1, INK=0xff242c28, MUTED=0xff66706a, ACCENT=0xffca581b;
    private final List<Runnable> refreshers=new ArrayList<>();
    private SharedPreferences ui;
    private LinearLayout content;
    private ScrollView scroll;
    private boolean updating;
    private String[] pendingKeyShortcut;
    private static final int KEY_SHORTCUT_REQUEST=704;
    private static final int INSTALLER_AUTH_DEFAULT=705,INSTALLER_AUTH_ACCOUNT=706;
    private InstallerSettings.Visit pendingVisit,returningVisit;
    private String verifyReport,guardReport;
    private int pendingAuth;
    private long authStarted;
    private String defaultReport,accountReport;
    private long lastSaveNotice=-3000;
    private int restoredScroll;
    private final Runnable settingsChanged=()->runOnUiThread(this::refresh);

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        ui=getSharedPreferences("hyperpriv_ui",MODE_PRIVATE);
        restoredScroll=state==null?0:state.getInt("scroll_y",0);
        pendingKeyShortcut=state==null?null:state.getStringArray("pending_key_shortcut");
        if(state!=null){
            pendingAuth=state.getInt("pending_auth");
            authStarted=state.getLong("auth_started");
            defaultReport=state.getString("default_report");
            accountReport=state.getString("account_report");
            pendingVisit=(InstallerSettings.Visit)state.getSerializable("installer_visit");
            verifyReport=state.getString("verify_report");
            guardReport=state.getString("guard_report");
        }
        Settings.changed=settingsChanged;
        render();
    }
    @Override public void onResume(){
        super.onResume();
        if(pendingVisit!=null){
            returningVisit=pendingVisit;
            pendingVisit=null;
        }
        Settings.changed=settingsChanged;RuntimeProfile.initializeUi(this);Settings.refreshScopes();render();
    }
    @Override public void onPause(){restoredScroll=scroll==null?0:scroll.getScrollY();super.onPause();}
    @Override public void onSaveInstanceState(Bundle out){
        out.putStringArray("pending_key_shortcut",pendingKeyShortcut);
        out.putInt("pending_auth",pendingAuth);
        out.putLong("auth_started",authStarted);
        out.putString("default_report",defaultReport);
        out.putString("account_report",accountReport);
        out.putSerializable("installer_visit",pendingVisit!=null?pendingVisit:returningVisit);
        out.putString("verify_report",verifyReport);
        out.putString("guard_report",guardReport);
        out.putInt("scroll_y",scroll==null?0:scroll.getScrollY());super.onSaveInstanceState(out);
    }
    @Override public void onDestroy(){if(Settings.changed==settingsChanged)Settings.changed=null;super.onDestroy();}
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private int gap(int value){return Math.round(value*0.75f*getResources().getDisplayMetrics().density);}
    private LinearLayout vertical(){LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);return box;}
    private TextView label(LinearLayout parent,String value,int size,int color,boolean bold){
        TextView text=new TextView(this);text.setText(value);text.setTextSize(size);text.setTextColor(color);
        text.setLineSpacing(gap(4),1);text.setPadding(0,gap(5),0,gap(5));
        if(bold)text.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        parent.addView(text,new LinearLayout.LayoutParams(-1,-2));return text;
    }
    private GradientDrawable background(int color,int radius){
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;
    }
    private LinearLayout card(){
        LinearLayout box=vertical();box.setPadding(dp(20),gap(14),dp(20),gap(14));box.setBackground(background(Color.WHITE,18));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=gap(16);content.addView(box,lp);return box;
    }
    private void clickable(TextView text){
        text.setMinHeight(dp(48));text.setGravity(Gravity.CENTER_VERTICAL);text.setFocusable(true);
        android.util.TypedValue value=new android.util.TypedValue();
        if(getTheme().resolveAttribute(android.R.attr.selectableItemBackground,value,true))text.setBackgroundResource(value.resourceId);
    }
    private boolean selected(String key){return Settings.local(this).getBoolean(key,RuntimeProfile.defaultValue(key));}
    private void refresh(){
        if(isFinishing()||isDestroyed())return;
        updating=true;
        try{for(Runnable r:refreshers)r.run();}finally{updating=false;}
    }
    @SuppressWarnings("deprecation") private void render(){
        refreshers.clear();
        getWindow().setStatusBarColor(Color.TRANSPARENT);getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                |View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);scroll.setClipToPadding(true);
        content=vertical();content.setPadding(dp(24),gap(24),dp(24),gap(28));scroll.addView(content);setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            int left,top,right,bottom;
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets system=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                left=system.left;top=system.top;right=system.right;bottom=system.bottom;
            }else{left=insets.getSystemWindowInsetLeft();top=insets.getSystemWindowInsetTop();right=insets.getSystemWindowInsetRight();bottom=insets.getSystemWindowInsetBottom();}
            scroll.setPadding(left,top,right,bottom);return insets;
        });
        scroll.requestApplyInsets();
        String version="";try{version=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}catch(Exception ignored){}
        label(content,"HYPERPRIV  /  "+version,12,ACCENT,true);
        label(content,RuntimeProfile.eu()?"HyperPriv · EU":"HyperPriv",30,INK,true);label(content,"按需调整，少些打扰。",14,MUTED,false);
        statusCard();
        for(UiCatalog.Group group:UiCatalog.GROUPS)featureCard(group);
        aboutCard();
        refresh();
        if(restoredScroll>0)scroll.post(()->scroll.scrollTo(0,restoredScroll));
    }
    private void statusCard(){
        LinearLayout box=card();
        TextView title=label(box,"",17,INK,true);
        TextView message=label(box,"",13,MUTED,false);
        TextView service=label(box,"",12,ACCENT,false);
        toggle(box,"启用 HyperPriv","master",null,true);
        refreshers.add(()->{
            title.setText(Settings.remote!=null?"框架服务已连接":"等待框架服务连接");
            message.setText(Settings.remote==null?"请在 LSPosed 启用模块并勾选推荐作用域；未连接时可先保存设置。"
                    :selected("master")?"展开分类与小菜单设置；保存后重启对应应用；系统框架选项改动后需重启手机。":"总开关已关闭，下面的独立设置仍会保留。");
            service.setText(Settings.status+"\n"+Settings.scopeStatus());
        });
    }
    private void fold(TextView header,LinearLayout body,String id,String title){
        Runnable update=()->{
            boolean expanded=ui.getBoolean(id,false);

            header.setText((expanded?"▾  ":"▸  ")+title);
            header.setContentDescription(title+(expanded?"，点击收起":"，点击展开"));
            body.setVisibility(expanded?View.VISIBLE:View.GONE);
        };
        header.setOnClickListener(v->{ui.edit().putBoolean(id,!ui.getBoolean(id,false)).apply();update.run();});
        refreshers.add(update);
    }
    private static final class AppState {
        final boolean supported;final String text;final long version;
        AppState(boolean supported,String text){this(supported,text,-1);}
        AppState(boolean supported,String text,long version){this.supported=supported;this.text=text;this.version=version;}
    }
    private AppState appState(String pkg){
        boolean compatibility=selected(Compatibility.KEY);
        if(pkg.equals("android")){
            boolean strict=RuntimeProfile.knownSystem();
            return new AppState(strict||compatibility,strict?"Android 16 · 已匹配本机构建，系统选项改动后需重启":compatibility?"实验兼容 · 当前系统构建未经验证":"系统构建未适配",Build.VERSION.SDK_INT);
        }
        try{
            PackageInfo info=getPackageManager().getPackageInfo(pkg,TelemetryBackups.PACKAGE_FLAGS);long version=info.getLongVersionCode();boolean supported=false;
            if(pkg.equals(Appearance.HOME)&&RuntimeProfile.usesNativeHome())
                return new AppState(true,"原生桌面 · 图标大小受当前网格限制",version);
            if(pkg.equals(Appearance.CAMERA)||pkg.equals(Appearance.HOME)){
                String key=pkg.equals(Appearance.CAMERA)?Appearance.WATERMARK:Appearance.ICONS;
                AppearanceSupport.Match match=RuntimeProfile.appearanceMatch(key);
                if(pkg.equals(Appearance.HOME)){
                    AppearanceSupport.Match memory=RuntimeProfile.appearanceMatch(Appearance.RECENTS_MEMORY);
                    if(memory==AppearanceSupport.Match.EXACT||match==AppearanceSupport.Match.NONE)match=memory;
                }
                String status=match==AppearanceSupport.Match.EXACT?"已核对入口":
                        match==AppearanceSupport.Match.COMPATIBLE?(compatibility?"实验兼容 · 已匹配入口":"需开启实验兼容模式"):
                        "当前构建未匹配";
                return new AppState(match==AppearanceSupport.Match.EXACT
                        ||(match==AppearanceSupport.Match.COMPATIBLE&&compatibility),"已安装 "+info.versionName+" · "+status,version);
            }
            if(pkg.equals(HdmiCompatibility.PACKAGE)){
                HdmiCompatibility.Match match=RuntimeProfile.hdmiMatch();
                String status=match==HdmiCompatibility.Match.EXACT?"HDMI 确认入口已核对":
                        match==HdmiCompatibility.Match.EXPERIMENTAL?(compatibility?"实验兼容 · HDMI 确认入口已匹配":"需开启实验兼容模式"):
                        compatibility?"未匹配到 HDMI 确认入口":"需开启实验兼容模式尝试匹配";
                return new AppState(match.allowed(compatibility),"已安装 "+info.versionName+" · "+status,version);
            }
            for(Rule rule:Profiles.ALL)if(rule.pkg.equals(pkg)&&rule.version==version){supported=true;break;}
            for(Rule rule:ExtraTargets.ALL)if(rule.pkg.equals(pkg)&&rule.version==version){supported=true;break;}
            if(pkg.equals(HelperCompatibility.PACKAGE)){
                HelperCompatibility.Match match=HelperCompatibility.resolve(version,EuEnvironment.hash(info.applicationInfo.sourceDir),info.applicationInfo.sourceDir,compatibility);
                return new AppState(match!=null,"已安装 "+info.versionName+" · "+(match==null?"代码未适配":match.experimental?"实验兼容 · "+match.label:"已核对 "+match.label)+(info.applicationInfo.enabled?"":" · 组件已停用"),version);
            }
            boolean trial=compatibility&&(!Compatibility.select(Profiles.ALL,pkg,version,true).isEmpty()||!Compatibility.select(ExtraTargets.ALL,pkg,version,true).isEmpty());
            String status=!supported?(trial?"实验兼容 · 版本未经验证":"未适配"):Profiles.apkHash(pkg,version)!=null?(compatibility?"实验兼容 · 放宽构建校验":"启用时核对构建"):"版本已适配";
            if(RuntimeProfile.eu()&&EuBuild.expectedHash(pkg,version)!=null&&!EuBuild.matches(pkg,version,EuEnvironment.hash(info.applicationInfo.sourceDir))){supported=false;trial=compatibility;status=compatibility?"实验兼容 · EU 构建未经验证":"EU 构建未核对";}
            if(InstallerUi.PACKAGE.equals(pkg)){
                status=RuntimeProfile.installerSummary();
                if(!supported)status+=trial?" · 含实验兼容入口":" · 实验兼容已关闭";
            }
            return new AppState(supported||trial,"已安装 "+info.versionName+" · "+status,version);
        }catch(Exception e){return new AppState(false,"未安装");}
    }
    private LinearLayout appGroup(String id,String title){
        LinearLayout box=card();TextView header=label(box,"",21,INK,true);clickable(header);
        header.setPadding(0,gap(12),0,gap(12));
        LinearLayout body=vertical();box.addView(body,new LinearLayout.LayoutParams(-1,-2));
        fold(header,body,"group_"+id,title);return body;
    }
    private void coreSettings(LinearLayout box){
        boolean strict=RuntimeProfile.knownSystem();
        boolean supported=strict||selected(Compatibility.KEY);
        label(box,strict?"已适配当前系统构建。勾选系统框架，修改系统选项后重启手机。":supported?"实验兼容：当前构建未经验证，逐项尝试现有方法；系统层需重启后检查加载日志。":"当前系统构建尚未适配，可在关于中按需开启实验兼容模式。",12,ACCENT,false);
        label(box,"新选项默认关闭，请按需开启。",12,MUTED,false);
        for(String key:UiCatalog.CORE_PRIMARY)coreOption(box,key,supported);
        LinearLayout more=information(box,"core_more","更多选项");
        for(String key:UiCatalog.CORE_MORE)coreOption(more,key,supported);
    }
    private void coreOption(LinearLayout box,String key,boolean supported){
        boolean available=supported&&(ExtraFeatures.get(key)==null||Compatibility.supports(ExtraTargets.ALL,key,"android",Build.VERSION.SDK_INT,selected(Compatibility.KEY)));
        toggle(box,UiCatalog.label(key),key,UiCatalog.note(key),available);
    }
    private void launcherIconControl(LinearLayout box){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,gap(12),0,gap(12));
        LinearLayout copy=vertical();label(copy,"显示桌面图标",15,INK,true);
        label(copy,"隐藏后仍可从 LSPosed 的模块设置打开。",12,MUTED,false);
        LinearLayout.LayoutParams textParams=new LinearLayout.LayoutParams(0,-2,1);textParams.rightMargin=dp(12);row.addView(copy,textParams);
        Switch control=new Switch(this);control.setShowText(false);control.setMinWidth(dp(48));control.setMinHeight(dp(48));control.setContentDescription("显示桌面图标");row.addView(control);box.addView(row);
        ComponentName alias=new ComponentName(this,getPackageName()+".LauncherAlias");
        row.setOnClickListener(v->control.toggle());
        control.setOnCheckedChangeListener((button,checked)->{
            if(updating)return;
            try{
                getPackageManager().setComponentEnabledSetting(alias,checked?PackageManager.COMPONENT_ENABLED_STATE_ENABLED:PackageManager.COMPONENT_ENABLED_STATE_DISABLED,PackageManager.DONT_KILL_APP);
                Toast.makeText(this,checked?"桌面图标已显示":"桌面图标已隐藏，可从 LSPosed 打开",Toast.LENGTH_SHORT).show();
            }catch(RuntimeException e){Toast.makeText(this,"图标设置未能保存",Toast.LENGTH_SHORT).show();}
            refresh();
        });
        refreshers.add(()->{
            int state=getPackageManager().getComponentEnabledSetting(alias);
            control.setChecked(state!=PackageManager.COMPONENT_ENABLED_STATE_DISABLED&&state!=PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER&&state!=PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED);
        });
    }
    private boolean showSection(UiCatalog.Section section){
        // A removed package can still have a restorable backup.
        if(section.id.equals("reports"))return true;
        if(section.id.equals("sim")&&wifiOnlyTablet())return false;
        if(section.id.equals("keys")&&!KeyCompatibility.matched())return false;
        for(String key:section.keys)if(showOption(key))return true;
        return false;
    }
    private boolean showOption(String key){
        return !RuntimeProfile.state().hidden(key)
                &&(!key.equals(HdmiCompatibility.KEY)||RuntimeProfile.hdmiMatch()!=HdmiCompatibility.Match.NONE);
    }
    private void featureCard(UiCatalog.Group spec){
        if(spec.id.equals("appearance")){
            appearanceCard(spec);
            return;
        }
        LinearLayout box=appGroup(spec.id,spec.title);label(box,spec.detail,12,MUTED,false);
        for(UiCatalog.Section section:spec.sections){
            if(!showSection(section))continue;
            LinearLayout options=information(box,"section_"+spec.id+"_"+section.id,section.title);
            if(section.id.equals("core")){coreSettings(options);continue;}
            if(section.id.equals("keys")){keySettings(options);continue;}
            boolean matchedInstaller=section.id.equals("installer")&&RuntimeProfile.exactInstallerUi(appState(InstallerUi.PACKAGE).version);
            if(section.detail!=null)label(options,matchedInstaller?"安装器设置、安装检测与安装限制。":section.detail,12,ACCENT,false);
            if(matchedInstaller){
                options.addView(new InstallerPanel());
                installerAuthTest(information(options,"installer_auth_compare","原生认证对照测试"));
                label(options,"模块选项",14,INK,true);
                label(options,"此版本保留安装解析、来源授权和账号验证。下方数字表示已匹配的入口数，不代表已实际触发。",12,MUTED,false);
            }
            if (section.id.equals("reports")) telemetryPackageSettings(options);
            for(String key:section.keys){
                if (!showOption(key)||TelemetryPackages.managesHook(key)) continue;
                AppState state=appState(UiCatalog.target(key));String note=UiCatalog.note(key);boolean available=state.supported;
                if(ExtraFeatures.get(key)!=null&&!key.equals(HdmiCompatibility.KEY)){String hookKey=key.equals("clipboard_close_once")?"clipboard_toast":key;available=available&&(key.equals("guard_environment")||(Compatibility.supports(ExtraTargets.ALL,hookKey,UiCatalog.target(key),state.version,selected(Compatibility.KEY))||Compatibility.supports(Profiles.ALL,hookKey,UiCatalog.target(key),state.version,selected(Compatibility.KEY))));}
                String target=UiCatalog.target(key);
                FeaturePresence.Coverage match=RuntimeProfile.coverage(target,key);
                boolean exactUi=InstallerUi.PACKAGE.equals(target)&&InstallerUi.handles(key)&&RuntimeProfile.exactInstallerUi(state.version);
                if(exactUi)available=true;
                if(key.equals("guards")&&match!=null&&match.found<match.total)note="部分入口不匹配，系统仍可能要求验证。";
                if(match!=null&&match.complete&&match.found==0&&!key.equals("core_system_update"))continue;
                if(available&&match!=null){
                    String prefix=exactUi?"本机构建 · ":state.text.contains("实验兼容")?"实验兼容 · ":"";
                    note=(note==null?"":note+"\n")+prefix+match.label();
                }else if(available&&state.text.contains("实验兼容"))note=(note==null?"":note+"\n")+"实验兼容，可尝试开启，是否生效以加载与命中日志为准。";
                if(!available)note=(note==null?"":note+"\n")+(key.equals(HdmiCompatibility.KEY)?state.text+"。":"对应入口尚未适配或组件未安装，原有设置已保留。");
                toggle(options,UiCatalog.label(key),key,note,available);
            }
            if(section.id.equals("privacy_tools")){
                textOption(options,"后台剪贴板包名白名单","clipboard_packages","每行一个完整包名；保存不会自动开启后台读取。",true);
                opacityOption(options);
                textOption(options,"剪贴板提示关闭按钮文字","clipboard_close_text","留空沿用原文字，最多 20 个字。",false);
            }
        }
    }

    private void installerAuthTest(LinearLayout options){
        label(options,"由系统安装器处理，仅显示返回码和耗时，不修改设置。未弹窗时，返回 OK 不代表已核验身份。",12,MUTED,false);
        LinearLayout row=new LinearLayout(this);
        options.addView(row,new LinearLayout.LayoutParams(-1,-2));
        for(int request:new int[]{INSTALLER_AUTH_DEFAULT,INSTALLER_AUTH_ACCOUNT}){
            boolean account=request==INSTALLER_AUTH_ACCOUNT;
            TextView button=label(row,account?"测试账号优先":"测试默认认证",14,ACCENT,true);
            button.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            clickable(button);
            button.setOnClickListener(v->launchInstallerAuth(request));
            TextView report=label(options,"",12,INK,false);
            refreshers.add(()->{
                String text=account?accountReport:defaultReport;
                report.setVisibility(text==null?View.GONE:View.VISIBLE);
                report.setText((account?"账号优先：":"默认认证：")+text);
            });
        }
    }

    private void launchInstallerAuth(int request){
        if(!hasWindowFocus()||pendingAuth!=0||pendingVisit!=null)return;
        Intent intent=new Intent("com.miui.security.security_mode.AUTHORIZE")
                .setClassName(InstallerUi.PACKAGE,"com.miui.packageInstaller.ui.secure.SecurityAuthorizeActivity")
                .putExtra("app_name","HyperPriv")
                .putExtra("title","HyperPriv · 原生认证测试")
                .putExtra("msg","仅测试系统认证结果回传，不修改安装器设置。");
        if(request!=INSTALLER_AUTH_DEFAULT)intent.putExtra("auth_type",3);
        try{
            PackageInfo info=getPackageManager().getPackageInfo(InstallerUi.PACKAGE,0);
            if(!InstallerUi.matches(info.getLongVersionCode(),EuEnvironment.hash(info.applicationInfo.sourceDir))){
                authReport(request,"安装器构建已变化，未发起测试");
                return;
            }
            pendingAuth=request;
            authStarted=SystemClock.elapsedRealtime();
            authReport(request,"已请求，尚未收到回调");
            startActivityForResult(intent,request);
        }catch(PackageManager.NameNotFoundException|ActivityNotFoundException|SecurityException error){
            pendingAuth=0;
            authReport(request,"未能启动 · "+error.getClass().getSimpleName());
        }
    }

    private void authReport(int request,String text){
        if(request==INSTALLER_AUTH_ACCOUNT)accountReport=text;
        else defaultReport=text;
        refresh();
    }

    private final class InstallerPanel extends LinearLayout {
        private final TextView verify,guard,notice;
        private InstallerSettings state;
        private boolean busy;

        InstallerPanel(){
            super(MainActivity.this);
            setOrientation(VERTICAL);
            label(this,"安装器设置 · Root",14,INK,true);
            label(this,"点击下方任一项进入系统设置。由你确认修改，返回后自动核对两项状态。",12,MUTED,false);
            verify=settingRow("应用安全验证",true);
            guard=settingRow("安全守护",false);
            notice=label(this,"",12,MUTED,false);
            clickable(notice);
            notice.setOnClickListener(v->request(InstallerSettings.Action.READ));
        }

        @Override public void onVisibilityAggregated(boolean visible){
            super.onVisibilityAggregated(visible);
            if(visible&&!busy)request(InstallerSettings.Action.READ);
        }

        private TextView settingRow(String title,boolean verification){
            LinearLayout row=new LinearLayout(getContext());
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(48));
            label(row,title,14,INK,false).setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            TextView view=label(row,"读取中",13,MUTED,false);
            view.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            TextView settings=label(row,"设置 ↗",13,ACCENT,false);
            settings.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            settings.setPadding(dp(16),0,0,0);
            addView(row);
            TextView report=label(this,"",12,INK,false);
            refreshers.add(()->{
                String text=verification?verifyReport:guardReport;
                report.setVisibility(text==null?GONE:VISIBLE);
                report.setText(text==null?"":"上次返回时核对\n"+text);
            });
            row.setFocusable(true);
            row.setContentDescription("打开"+title+"系统设置");
            row.setOnClickListener(v->{
                if(busy||pendingAuth!=0||pendingVisit!=null)return;
                if(state==null||returningVisit!=null){request(InstallerSettings.Action.READ);return;}
                pendingVisit=new InstallerSettings.Visit(verification,state);
                if(verification)request(InstallerSettings.Action.VERIFY);
                else try{
                    startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("miui_packageinstaller://com.miui.packageinstaller/"
                            +(Boolean.TRUE.equals(state.guard)?"safe_mode_settings":"safe_mode")))
                            .setPackage(InstallerUi.PACKAGE));
                }catch(ActivityNotFoundException|SecurityException error){
                    pendingVisit=null;
                    Toast.makeText(getContext(),"无法打开安全守护",Toast.LENGTH_SHORT).show();
                }
            });
            return view;
        }

        private String status(Boolean value){
            return value==null?"状态未知":value?"已开启":"已关闭";
        }

        private void request(InstallerSettings.Action action){
            if(busy)return;
            busy=true;
            // A launch command may finish before the settings page is dismissed.
            // Only an explicit READ after resume can complete the comparison.
            InstallerSettings.Visit visit=action==InstallerSettings.Action.READ?returningVisit:null;
            notice.setEnabled(false);
            notice.setText(action==InstallerSettings.Action.READ?"正在读取安装器设置…":"正在处理…");
            new Thread(()->{
                try{
                    InstallerSettings result=InstallerSettings.run(getApplicationContext(),action);
                    runOnUiThread(()->{
                        if(isAttachedToWindow()&&visit!=null&&visit==returningVisit){
                            if(visit.verification)verifyReport=visit.report(result);
                            else guardReport=visit.report(result);
                            returningVisit=null;
                            refresh();
                        }
                        showState(result,null);
                    });
                }catch(InterruptedException interrupted){
                    Thread.currentThread().interrupt();
                    runOnUiThread(()->showState(null,"操作已中断"));
                }catch(InstallerSettings.Failure error){
                    runOnUiThread(()->showState(null,error.getMessage()));
                }catch(java.io.IOException|RuntimeException error){
                    runOnUiThread(()->showState(null,"读取异常 · "+error.getClass().getSimpleName()));
                }
            },"HyperPriv-installer").start();
        }

        private void showState(InstallerSettings result,String error){
            busy=false;
            if(!isAttachedToWindow())return;
            if(error!=null)pendingVisit=null;
            state=result;
            String verified=status(state==null?null:state.verify);
            String guarded=status(state==null?null:state.guard);
            verify.setText(verified);
            guard.setText(guarded);
            notice.setEnabled(true);
            notice.setTextColor(error==null?MUTED:ACCENT);
            notice.setText(error==null?"刷新状态":"读取失败："+error+" · 点击重试");
        }
    }

    private void appearanceCard(UiCatalog.Group spec){
        List<UiCatalog.Section> sections=new ArrayList<>();
        List<String> titles=new ArrayList<>();
        for(UiCatalog.Section section:spec.sections){
            boolean show=section.id.equals("home")&&RuntimeProfile.usesNativeHome();
            for(String key:section.keys)if(RuntimeProfile.hasAppearance(key))show=true;
            if(show){sections.add(section);titles.add(section.title);}
        }
        if(sections.isEmpty())return;
        LinearLayout box=appGroup(spec.id,spec.title);
        label(box,String.join("、",titles)+"。",12,MUTED,false);
        if(RuntimeProfile.hasAppearance(Appearance.STATUS)||RuntimeProfile.hasAppearance(Appearance.GESTURE))
            appearanceReloadButton(box,AppearanceReload.Target.SYSTEM_UI);
        for(UiCatalog.Section section:sections){
            LinearLayout options=information(box,"section_"+spec.id+"_"+section.id,section.title);
            if(section.id.equals("home")&&nativeHomeSettings(options))continue;
            for(String key:section.keys)if(RuntimeProfile.hasAppearance(key))appearanceSettings(options,key);
            if(section.id.equals("home"))appearanceReloadButton(options,AppearanceReload.Target.HOME);
        }
    }

    private boolean nativeHomeSettings(LinearLayout box){
        if(!RuntimeProfile.usesNativeHome())return false;
        boolean experimental=selected(Compatibility.KEY);
        if(FoldScale.supported(this)) {
            TextView action=label(box,"",15,ACCENT,true);
            action.setMinHeight(dp(48));
            action.setGravity(Gravity.CENTER_VERTICAL);
            clickable(action);
            Runnable title=()->action.setText(FoldScale.enabled(this)?"关闭 120% 并恢复默认  ›":"启用 120% 并自动恢复  ›");
            title.run();
            label(box,"MIX Fold 3 实验功能 · 通过 Root 调整内外屏图标上限。需勾选系统界面作用域，桌面重启后自动重新应用。",12,MUTED,false);
            action.setOnClickListener(view->{
                boolean enable=!FoldScale.enabled(this);
                action.setEnabled(false);
                action.setText("正在调整桌面图标…");
                new Thread(()->{
                    boolean ok=FoldScale.change(getApplicationContext(),enable,false);
                    if(ok)Settings.setAppearance(getApplicationContext(),FoldScale.OPTION,enable?1:0);
                    runOnUiThread(()->{
                        if(isFinishing()||isDestroyed())return;
                        action.setEnabled(true);
                        title.run();
                        Toast.makeText(this,ok?(enable?"已启用 120%":"已恢复系统默认"):"应用失败，请检查 Root 授权、桌面版本和网格",Toast.LENGTH_LONG).show();
                        if(ok){restoredScroll=scroll.getScrollY();render();}
                    });
                },"HyperPriv-FoldScale").start();
            });
        }
        if(!FoldScale.enabled(this)||!FoldScale.supported(this)){
            TextView load=label(box,"读取并调整桌面图标大小  ›",15,ACCENT,true);
            load.setMinHeight(dp(44));
            load.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout panel=vertical();
            box.addView(panel);
            label(panel,"通过 Root 读取当前屏幕的图标范围，拖动后保存到桌面。最大值由桌面网格决定。",12,MUTED,false);
            load.setOnClickListener(v->loadNativeScale(panel,load,null,0));
        }
        Intent icons=new Intent("com.miui.home.action.ICON_CUSTOMIZE").setPackage(Appearance.HOME);
        if(icons.resolveActivity(getPackageManager())!=null){
            TextView action=label(box,"打开系统图标设置  ›",14,ACCENT,false);
            action.setPadding(0,gap(12),0,gap(12));
            action.setOnClickListener(v->{
                try{startActivity(icons);}
                catch(ActivityNotFoundException|SecurityException e){
                    Toast.makeText(this,"无法打开桌面图标设置",Toast.LENGTH_SHORT).show();
                }
            });
        }
        Intent recents=new Intent("com.miui.home.recents.task_stack_view_layout_style").setPackage(Appearance.HOME);
        if(recents.resolveActivity(getPackageManager())!=null)
            systemSetting(box,"最近任务样式与内存信息",recents);
        toggle(box,UiCatalog.label(Appearance.RECENTS_MEMORY),Appearance.RECENTS_MEMORY,
                experimental?"在最近任务右上角显示可用内存和物理总量。请关闭桌面自带的「显示内存信息」，避免重复。"
                        :"开启实验兼容模式后可用。需勾选系统界面作用域。",experimental);
        return true;
    }

    private void loadNativeScale(LinearLayout panel,TextView load,HomeIconScale previous,int percent){
        if(!load.isEnabled())return;
        panel.removeAllViews();
        load.setEnabled(false);
        load.setText(previous==null?"正在读取桌面网格…":"正在应用图标大小…");
        new Thread(()->{
            HomeIconScale value=null;
            try{value=previous==null?Os4Home.read():Os4Home.apply(previous,percent);}
            catch(InterruptedException e){Thread.currentThread().interrupt();}
            catch(java.io.IOException|RuntimeException ignored){}
            HomeIconScale state=value;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||!load.isAttachedToWindow())return;
                load.setEnabled(true);
                load.setText(state==null?"重新读取桌面图标大小  ›":"桌面图标大小");
                if(state==null){
                    label(panel,"无法读取桌面参数，请检查 Root 授权，或打开系统图标设置。",12,MUTED,false);
                    return;
                }
                if(previous!=null){
                    boolean ok=previous.sameGrid(state)&&Math.abs(state.current-previous.value(percent))<0.0001f;
                    Toast.makeText(this,ok?"已应用到系统桌面":"桌面未采用目标大小，已按当前网格刷新",Toast.LENGTH_SHORT).show();
                }
                int min=state.percent(state.min),max=state.percent(state.max);
                TextView hint=label(panel,"",12,MUTED,false);
                SeekBar slider=new SeekBar(this);
                slider.setMax(max-min);
                slider.setContentDescription("OS4 桌面图标大小");
                slider.setProgressTintList(ColorStateList.valueOf(ACCENT));
                slider.setThumbTintList(ColorStateList.valueOf(ACCENT));
                panel.addView(slider,new LinearLayout.LayoutParams(-1,dp(48)));
                slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                    public void onProgressChanged(SeekBar bar,int index,boolean fromUser){
                        hint.setText((min+index)+"%  ·  系统默认 100%  ·  当前范围 "+min+"%–"+max+"%");
                    }
                    public void onStartTrackingTouch(SeekBar bar){}
                    public void onStopTrackingTouch(SeekBar bar){
                        int target=min+bar.getProgress();
                        if(target!=state.percent(state.current))loadNativeScale(panel,load,state,target);
                    }
                });
                slider.setProgress(state.percent(state.current)-min);
                if(slider.getProgress()==0)hint.setText(min+"%  ·  系统默认 100%  ·  当前范围 "+min+"%–"+max+"%");
                TextView reset=label(panel,"恢复系统默认",12,ACCENT,false);
                reset.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);reset.setMinHeight(dp(36));
                reset.setOnClickListener(v->loadNativeScale(panel,load,state,100));
            });
        },"HyperPriv-HomeScale").start();
    }
    private void appearanceSettings(LinearLayout box,String key){
        AppearanceSupport.Match match=RuntimeProfile.appearanceMatch(key);
        boolean available=match==AppearanceSupport.Match.EXACT
                ||(match==AppearanceSupport.Match.COMPATIBLE&&selected(Compatibility.KEY));
        String note=available?"实验兼容 · 已匹配入口":"开启实验兼容模式后可用";
        if(key.equals(Appearance.WATERMARK)&&match==AppearanceSupport.Match.COMPATIBLE&&available)
            note="实验兼容 · 在相机中正常下载，HyperPriv 自动保留已下载完整的限定水印。设置后重新打开相机。";
        if(key.equals(Appearance.STATUS)&&match==AppearanceSupport.Match.COMPATIBLE&&available)
            note="实验兼容 · 按选项匹配入口。保存后点「重载系统界面」。";
        if(match==AppearanceSupport.Match.EXACT){
            switch(key){
                case Appearance.WATERMARK: note="在相机中正常下载，HyperPriv 自动保留已下载完整的限定水印。设置后重新打开相机。";break;
                case Appearance.ICONS: note="保存后重启系统桌面，按当前屏幕的桌面网格限制实际大小。";break;
                case Appearance.GESTURE: note="需在系统设置中显示手势提示线。位置调整随保存生效；若未刷新，可点「重载系统界面」。";break;
                default: note="勾选系统界面作用域，保存后点「重载系统界面」。";
            }
        }
        if(key.equals(Appearance.RECENTS_MEMORY)&&available)
            note=(match==AppearanceSupport.Match.COMPATIBLE?"实验兼容 · ":"")
                    +(wifiOnlyTablet()?"开启后重启系统桌面。":"在桌面设置开启「显示内存信息」，再重启系统桌面。")
                    +"最近任务按 GiB 显示可用内存和物理内存总量，排除内存扩展。";
        toggle(box,UiCatalog.label(key),key,note,available);
        if(!available)return;
        if(key.equals(Appearance.RECENTS_MEMORY))return;
        LinearLayout values=vertical();box.addView(values);
        refreshers.add(()->values.setVisibility(selected(key)?View.VISIBLE:View.GONE));
        switch(key){
            case Appearance.STATUS:
                if(RuntimeProfile.appearanceOptionAvailable(Appearance.Value.NOTIFICATIONS)){
                    LinearLayout notifications=information(values,"appearance_notification_options","通知图标");
                    systemSetting(notifications,"通知图标显示个数",nativeStatusIcons("show_notification_icon_count"));
                    label(notifications,"自定义上限设为「跟随系统」时，使用系统设置的个数。",12,MUTED,false);
                    appearanceOptions(notifications,Appearance.Value.NOTIFICATIONS);
                }
                statusNetworkAndBattery(values);
                if(RuntimeProfile.appearanceOptionAvailable(Appearance.Value.CLOCK_POSITION)){
                    LinearLayout clock=information(values,"appearance_clock_options","时钟");
                    systemSetting(clock,"12／24 小时制",new Intent(android.provider.Settings.ACTION_DATE_SETTINGS));
                    appearanceOptions(clock,Appearance.Value.CLOCK_POSITION,Appearance.Value.CLOCK_SECONDS,
                            Appearance.Value.CLOCK_DATE,Appearance.Value.CLOCK_SIZE);
                }
                if(RuntimeProfile.appearanceOptionAvailable(Appearance.Value.SUCCESSION)){
                    LinearLayout speed=information(values,"appearance_speed_options","实时网速");
                    if(!systemSetting(speed,"显示实时网速",nativeStatusIcons("setting_network_speed")))
                        label(speed,"需先在系统的状态栏设置中开启实时网速。",12,MUTED,false);
                    appearanceOptions(speed,Appearance.Value.SUCCESSION,Appearance.Value.SPEED_UNIT,
                            Appearance.Value.SPEED_THRESHOLD,Appearance.Value.SPEED_SIZE,Appearance.Value.SPEED_GAP);
                }
                if(RuntimeProfile.hasAnyAppearanceOption(Appearance.Value.START_MARGIN,Appearance.Value.ICON_GAP)){
                    LinearLayout spacing=information(values,"appearance_layout_options","布局微调");
                    appearanceOptions(spacing,
                            Appearance.Value.START_MARGIN,Appearance.Value.END_MARGIN,Appearance.Value.ICON_GAP);
                }
                break;
            case Appearance.ICONS: appearanceOptions(values,Appearance.Value.HOME_SCALE);break;
            case Appearance.GESTURE:
                label(values,RuntimeProfile.navigationRegionAvailable()
                        ?"小白条上移时底部留白增加，下移时减少。"
                        :"当前系统仅支持调整小白条位置。",12,MUTED,false);
                appearanceOptions(values,Appearance.Value.PILL_WIDTH,Appearance.Value.PILL_HEIGHT,
                        Appearance.Value.PILL_RADIUS,Appearance.Value.PILL_Y,Appearance.Value.PILL_COLOR);
                label(values,"不透明度 100% 保留系统原有透明效果，0% 隐藏提示线。",12,MUTED,false);
                appearanceOptions(values,Appearance.Value.PILL_OPACITY);
                break;
        }
    }

    private Intent nativeStatusIcons(String key){
        if(!NativeBatteryStyle.available(this))return null;
        return new Intent().setClassName("com.android.settings","com.android.settings.SubSettings")
                .putExtra(":settings:show_fragment","com.android.settings.IconDisplayCustomizationSettings")
                .putExtra(":settings:fragment_args_key",key);
    }

    private boolean systemSetting(LinearLayout parent,String title,Intent intent){
        if(intent==null)return false;
        android.content.pm.ActivityInfo target=intent.resolveActivityInfo(getPackageManager(),0);
        if(target==null||!target.exported)return false;
        String name=title+"（系统）";
        TextView action=label(parent,name+"  ›",14,INK,false);
        action.setMinHeight(dp(44));
        action.setGravity(Gravity.CENTER_VERTICAL);
        clickable(action);
        action.setOnClickListener(view->{
            try{
                startActivity(intent);
            }catch(ActivityNotFoundException|SecurityException error){
                Toast.makeText(this,"当前系统无法打开「"+name+"」",Toast.LENGTH_SHORT).show();
            }
        });
        return true;
    }

    private boolean wifiOnlyTablet(){
        PackageManager pm=getPackageManager();
        // In freeform HyperOS can report the narrow window as the smallest screen.
        boolean tablet=android.content.res.Resources.getSystem().getConfiguration().smallestScreenWidthDp>=600;
        if(!tablet&&Build.VERSION.SDK_INT>=30){
            android.graphics.Rect screen=getWindowManager().getMaximumWindowMetrics().getBounds();
            tablet=Math.min(screen.width(),screen.height())>=dp(600);
        }
        return tablet
                &&!pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)
                &&!pm.hasSystemFeature("android.hardware.telephony.data")
                &&!pm.hasSystemFeature("android.hardware.telephony.radio.access");
    }
    private boolean hasCutoutOption(){
        // A foldable can switch to another panel. Do not infer its cover from the inner display.
        if(!wifiOnlyTablet()||Build.VERSION.SDK_INT<30)return true;
        android.view.Display display=getDisplay();
        if(display==null)return true;
        android.view.DisplayCutout cutout=display.getCutout();
        return cutout!=null&&cutout.getBoundingRects().size()==1;
    }
    private void statusNetworkAndBattery(LinearLayout parent){
        boolean wifiOnly=wifiOnlyTablet();
        boolean signals=RuntimeProfile.appearanceOptionAvailable(Appearance.Value.SIGNAL);
        boolean indicatorsAvailable=!wifiOnly&&(signals||RuntimeProfile.appearanceOptionAvailable(Appearance.Value.NETWORK_ORDER));
        if(!signals&&!indicatorsAvailable&&!RuntimeProfile.appearanceOptionAvailable(Appearance.Value.BATTERY))return;
        LinearLayout group=information(parent,"appearance_network_options","信号与电量");
        appearanceOptions(group,Appearance.Value.SIGNAL);
        LinearLayout signalTuning=vertical();
        group.addView(signalTuning);
        appearanceOptions(signalTuning,Appearance.Value.SIGNAL_BOLD);
        LinearLayout regularTuning=vertical(),capsuleTuning=vertical();
        signalTuning.addView(regularTuning);
        signalTuning.addView(capsuleTuning);
        appearanceOptions(regularTuning,Appearance.Value.SIGNAL_SIZE,Appearance.Value.SIGNAL_Y);
        appearanceOptions(capsuleTuning,Appearance.Value.CAPSULE_SCALE,Appearance.Value.CAPSULE_TEXT_SCALE);
        LinearLayout signalGap=vertical();
        signalTuning.addView(signalGap);
        appearanceOptions(signalGap,Appearance.Value.SIGNAL_GAP);

        LinearLayout separate=vertical();
        group.addView(separate);
        appearanceOptions(separate,Appearance.Value.BATTERY);
        LinearLayout topBar=vertical();
        separate.addView(topBar);
        if(RuntimeProfile.appearanceOptionAvailable(Appearance.Value.TOP_BAR_PERCENT))
            appearanceOptions(topBar,Appearance.Value.TOP_BAR_PERCENT);
        LinearLayout charging=vertical();
        separate.addView(charging);
        appearanceOptions(charging,Appearance.Value.CHARGE_MARK);
        LinearLayout ring=vertical();
        separate.addView(ring);
        if(RuntimeProfile.appearanceOptionAvailable(Appearance.Value.RING_HIDE_PERCENT))
            appearanceSwitch(ring,Appearance.Value.RING_HIDE_PERCENT,Appearance.Value.RING_HIDE_PERCENT.label,1,true);
        LinearLayout cutout=vertical();
        separate.addView(cutout);
        label(cutout,"竖屏且系统能识别挖孔时显示。百分比显示在右上角原电池位。",12,MUTED,false);
        appearanceOptions(cutout,Appearance.Value.CUTOUT_RING_PERCENT,
                Appearance.Value.CUTOUT_RING_GAP,Appearance.Value.CUTOUT_RING_STROKE);

        LinearLayout indicators=indicatorsAvailable?information(group,"appearance_network_indicators","信号标记与排序"):group;
        LinearLayout duoIndicators=vertical(),standaloneIndicators=vertical();
        if(indicatorsAvailable){
            appearanceOptions(indicators,Appearance.Value.MOBILE_TYPE);
            indicators.addView(duoIndicators);
            if(RuntimeProfile.appearanceOptionAvailable(Appearance.Value.MOBILE_HD))
                appearanceSwitch(duoIndicators,Appearance.Value.MOBILE_HD,"隐藏 VoLTE 标记",1);
            if(signals)systemSetting(indicators,"VoLTE／VoWiFi 通话",new Intent(android.provider.Settings.ACTION_NETWORK_OPERATOR_SETTINGS)
                    .setPackage("com.android.settings"));
            appearanceOptions(standaloneIndicators,Appearance.Value.NETWORK_ORDER,Appearance.Value.MOBILE_HD);
        }
        indicators.addView(standaloneIndicators);
        appearanceOptions(standaloneIndicators,Appearance.Value.MOBILE_ACTIVITY);
        refreshers.add(()->{
            boolean duo=isDuoSelected();
            int signal=appearanceValue(Appearance.Value.SIGNAL);
            signalTuning.setVisibility(RuntimeProfile.appearanceOptionAvailable(Appearance.Value.SIGNAL)
                    &&signal!=0?View.VISIBLE:View.GONE);
            boolean capsule=signal==Appearance.DUO_CAPSULE_SIGNAL_STYLE;
            regularTuning.setVisibility(capsule?View.GONE:View.VISIBLE);
            capsuleTuning.setVisibility(capsule?View.VISIBLE:View.GONE);
            signalGap.setVisibility(duo?View.GONE:View.VISIBLE);
            separate.setVisibility(duo?View.GONE:View.VISIBLE);
            duoIndicators.setVisibility(duo?View.VISIBLE:View.GONE);
            standaloneIndicators.setVisibility(duo?View.GONE:View.VISIBLE);

            int battery=appearanceValue(Appearance.Value.BATTERY);
            if(!RuntimeProfile.batteryStyleAvailable(battery)||(battery==Appearance.BATTERY_CUTOUT_STYLE&&!hasCutoutOption()))battery=Appearance.Value.BATTERY.initial;
            boolean topBarSelected=battery==Appearance.BATTERY_TOP_STYLE||(battery==0&&NativeBatteryStyle.available(this)
                    &&NativeBatteryStyle.current(this)==NativeBatteryStyle.TOP_BAR.systemValue);
            topBar.setVisibility(topBarSelected&&RuntimeProfile.appearanceOptionAvailable(Appearance.Value.TOP_BAR_PERCENT)
                    ?View.VISIBLE:View.GONE);
            charging.setVisibility(battery==0&&!topBarSelected&&RuntimeProfile.appearanceOptionAvailable(Appearance.Value.CHARGE_MARK)
                    ?View.VISIBLE:View.GONE);
            ring.setVisibility(battery==Appearance.BATTERY_RING_STYLE?View.VISIBLE:View.GONE);
            cutout.setVisibility(battery==Appearance.BATTERY_CUTOUT_STYLE?View.VISIBLE:View.GONE);
        });
    }

    private void appearanceReloadButton(LinearLayout box,AppearanceReload.Target target){
        TextView action=label(box,target.title,14,ACCENT,true);
        clickable(action);
        action.setOnClickListener(v->new android.app.AlertDialog.Builder(this)
                .setTitle(target.title)
                .setMessage(target.description)
                .setNegativeButton("取消",null)
                .setPositiveButton("重启",(dialog,which)->{
                    action.setEnabled(false);
                    new Thread(()->{
                        String result=AppearanceReload.run(getApplicationContext(),target);
                        runOnUiThread(()->{
                            if(isFinishing()||isDestroyed())return;
                            action.setEnabled(true);
                            Toast.makeText(this,result,Toast.LENGTH_LONG).show();
                        });
                    },"HyperPriv-appearance-reload").start();
                }).show());
    }
    private void appearanceOptions(LinearLayout box,Appearance.Value... fields){
        for(Appearance.Value value:fields){
            if(!RuntimeProfile.appearanceOptionAvailable(value))continue;
            if(value.choices==null){
                appearanceSlider(box,value);
            }else if(value.choices.length==2){
                appearanceSwitch(box,value,value.label,1);
            }else{
                appearanceChoice(box,value);
            }
        }
    }
    private int appearanceValue(Appearance.Value value){
        return Settings.appearance(Settings.local(this),value,this);
    }
    private boolean isDuoSelected(){
        return RuntimeProfile.appearanceOptionAvailable(Appearance.Value.SIGNAL)
                &&Appearance.combinedSignal(appearanceValue(Appearance.Value.SIGNAL));
    }
    private void appearanceChoice(LinearLayout parent,Appearance.Value value){
        boolean battery=value==Appearance.Value.BATTERY;
        boolean nativeBattery=battery&&NativeBatteryStyle.available(this);
        String[] choices=appearanceChoices(value,nativeBattery);
        List<String> titles=new ArrayList<>();
        List<Integer> indices=new ArrayList<>();
        NativeBatteryStyle[] systemStyles=nativeBattery?NativeBatteryStyle.values():null;
        for(int i=0;i<choices.length;i++)if(choices[i]!=null){
            if(battery&&i==0)continue;
            titles.add(choices[i]);
            indices.add(i);
        }
        if(nativeBattery)for(NativeBatteryStyle style:systemStyles){
            titles.add(style.title);
            indices.add(-1-style.ordinal());
        }
        if(battery&&!nativeBattery){
            titles.add(choices[0]);
            indices.add(0);
        }
        LinearLayout row=vertical();
        row.setMinimumHeight(dp(56));row.setFocusable(true);row.setPadding(0,gap(6),0,gap(6));
        parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
        String titleLabel=value==Appearance.Value.SIGNAL&&wifiOnlyTablet()?"Wi-Fi 与电量样式":value.label;
        label(row,titleLabel,14,INK,false);
        TextView current=label(row,"",12,MUTED,false);
        refreshers.add(()->{
            int stored=appearanceValue(value);
            String title=choices[stored];
            if(value==Appearance.Value.CLOCK_POSITION && stored==Appearance.CLOCK_STATUS_END)
                title=rightClockTitle();
            if(nativeBattery&&stored==0){
                int systemValue=NativeBatteryStyle.current(this);
                for(NativeBatteryStyle style:systemStyles)
                    if(style.systemValue==systemValue){title=style.title;break;}
            }
            if(battery&&title==null){
                current.setText((stored==Appearance.BATTERY_TOP_STYLE&&nativeBattery?"顶部电量条":
                        "当前电池样式（系统）")+"  ›");
                return;
            }
            current.setText((title==null?value.display(stored)+"（与系统当前相同）":title)+"  ›");
        });
        row.setOnClickListener(v->{
            int selected=appearanceValue(value);
            if(nativeBattery&&selected==0){
                int systemValue=NativeBatteryStyle.current(this);
                for(NativeBatteryStyle style:systemStyles)
                    if(style.systemValue==systemValue){selected=-1-style.ordinal();break;}
            }
            List<String> visibleTitles=titles;
            if(value==Appearance.Value.CLOCK_POSITION){
                visibleTitles=new ArrayList<>(titles);
                visibleTitles.set(indices.indexOf(Appearance.CLOCK_STATUS_END),rightClockTitle());
            }
            new android.app.AlertDialog.Builder(this)
                .setTitle(titleLabel)
                .setSingleChoiceItems(visibleTitles.toArray(new String[0]),indices.indexOf(selected),(dialog,index)->{
                    int choice=indices.get(index);
                    if(nativeBattery&&choice<0)
                        applyNativeBatteryStyle(systemStyles[-1-choice]);
                    else
                        saveAppearance(value,choice);
                    dialog.dismiss();
                })
                .setNegativeButton("取消",null).show();
        });
    }
    private String rightClockTitle(){
        return RuntimeProfile.appearanceOptionAvailable(Appearance.Value.SIGNAL)
                &&appearanceValue(Appearance.Value.SIGNAL)==Appearance.DUO_CAPSULE_SIGNAL_STYLE
                ?"胶囊／靠右":Appearance.Value.CLOCK_POSITION.choices[Appearance.CLOCK_STATUS_END];
    }
    private String[] appearanceChoices(Appearance.Value value,boolean nativeBattery){
        String[] options=value.choices.clone();
        if(value==Appearance.Value.SIGNAL&&wifiOnlyTablet()){
            options[Appearance.SPLIT_SIGNAL_STYLE]=null;
            options[Appearance.DUO_SIGNAL_STYLE]=null;
        }
        if(value==Appearance.Value.BATTERY){
            if(!hasCutoutOption())options[Appearance.BATTERY_CUTOUT_STYLE]=null;
            if(!nativeBattery)options[0]="当前电池样式（系统）";
            for(int mode=1;mode<options.length;mode++)
                if(!RuntimeProfile.batteryStyleAvailable(mode))options[mode]=null;
            if(nativeBattery){
                options[0]=null;
                options[Appearance.BATTERY_TOP_STYLE]=null;
            }
        }
        if(value==Appearance.Value.NETWORK_ORDER){
            try{
                android.content.res.Resources resources=getPackageManager().getResourcesForApplication(Appearance.SYSTEM_UI);
                int id=resources.getIdentifier("config_statusBarIcons","array",Appearance.SYSTEM_UI);
                List<String> slots=java.util.Arrays.asList(resources.getStringArray(id));
                int wifi=slots.indexOf("wifi"),mobile=slots.indexOf("mobile");
                if(wifi>=0&&mobile>=0){
                    int original=wifi<mobile?1:2;
                    options[0]="跟随系统（"+options[original]+"）";
                    options[original]=null;
                }
            }catch(PackageManager.NameNotFoundException|android.content.res.Resources.NotFoundException ignored){}
        }
        if(RuntimeProfile.appearanceMatch(Appearance.STATUS)==AppearanceSupport.Match.EXACT){
            if(value==Appearance.Value.CLOCK_POSITION){
                options[0]="跟随系统（在通知图标左侧）";
                options[1]=null;
            }else if(value==Appearance.Value.SPEED_UNIT){
                options[0]="跟随系统（字节/秒）";
                options[1]=null;
            }
        }
        return options;
    }
    private void applyNativeBatteryStyle(NativeBatteryStyle style){
        new Thread(()->{
            boolean applied=style.apply(getApplicationContext());
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                if(!applied){
                    openNativeBatteryStyle();
                    return;
                }
                boolean hadOverride=appearanceValue(Appearance.Value.BATTERY)!=0;
                Settings.setAppearance(this,Appearance.Value.BATTERY,0);
                refresh();
                Toast.makeText(this,hadOverride?"已写入系统设置，重启后清除旧样式":"已应用系统电池样式",
                        Toast.LENGTH_SHORT).show();
            });
        },"HyperPriv-system-battery").start();
    }

    private void openNativeBatteryStyle(){
        try{
            startActivity(NativeBatteryStyle.picker());
            if(appearanceValue(Appearance.Value.BATTERY)!=0)saveAppearance(Appearance.Value.BATTERY,0);
        }catch(ActivityNotFoundException|SecurityException error){
            Toast.makeText(this,"当前系统无法打开电量样式",Toast.LENGTH_SHORT).show();
        }
    }

    private void appearanceSwitch(LinearLayout parent,Appearance.Value value,String title,int mask){
        appearanceSwitch(parent,value,title,mask,false);
    }

    private void appearanceSwitch(LinearLayout parent,Appearance.Value value,String title,int mask,boolean inverted){
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(48));
        parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
        TextView name=new TextView(this);name.setText(title);name.setTextColor(INK);name.setTextSize(14);
        row.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        Switch control=new Switch(this);control.setShowText(false);
        control.setContentDescription(title);control.setMinHeight(dp(48));control.setMinWidth(dp(48));
        row.addView(control,new LinearLayout.LayoutParams(-2,-2));
        row.setOnClickListener(v->control.toggle());
        control.setOnCheckedChangeListener((v,checked)->{
            if(!updating){
                int current=appearanceValue(value);
                saveAppearance(value,checked!=inverted?current|mask:current&~mask);
            }
        });
        refreshers.add(()->control.setChecked(((appearanceValue(value)&mask)!=0)!=inverted));
    }
    private void appearanceSlider(LinearLayout parent,Appearance.Value value){
        LinearLayout row=vertical();row.setPadding(0,gap(10),0,gap(6));
        parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout heading=new LinearLayout(this);heading.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        TextView name=new TextView(this);name.setText(value.label);name.setTextSize(14);name.setTextColor(INK);
        heading.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        TextView current=new TextView(this);current.setTextSize(13);current.setTextColor(ACCENT);
        heading.addView(current,new LinearLayout.LayoutParams(-2,-2));
        List<Integer> allowed=new ArrayList<>();
        for(int n=value.min;n<=value.max;n++)if(value.normalize(n)==n)allowed.add(n);
        SeekBar slider=new SeekBar(this);
        slider.setMax(allowed.size()-1);slider.setContentDescription(value.label);
        slider.setProgressTintList(ColorStateList.valueOf(ACCENT));
        slider.setThumbTintList(ColorStateList.valueOf(ACCENT));
        row.addView(slider,new LinearLayout.LayoutParams(-1,dp(48)));
        TextView scaleLimit=value==Appearance.Value.HOME_SCALE?label(row,"",12,MUTED,false):null;
        TextView reset=label(row,"恢复默认",12,ACCENT,false);
        reset.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);reset.setMinHeight(dp(32));
        reset.setFocusable(true);
        reset.setContentDescription("恢复"+value.label+"默认值");
        reset.setOnClickListener(v->saveAppearance(value,value.initial));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            private boolean dragging;
            public void onProgressChanged(SeekBar bar,int index,boolean fromUser){
                current.setText(value.display(allowed.get(index)));
                if(fromUser&&!dragging)saveAppearance(value,allowed.get(index));
            }
            public void onStartTrackingTouch(SeekBar bar){dragging=true;}
            public void onStopTrackingTouch(SeekBar bar){dragging=false;saveAppearance(value,allowed.get(bar.getProgress()));}
        });
        refreshers.add(()->{
            int stored=appearanceValue(value);
            if(!slider.isPressed()){
                int displayed=stored;
                if(value==Appearance.Value.HOME_SCALE){
                    int measured=HomeScaleProvider.current(this);
                    int cap=measured>0?measured:value.max;
                    scaleLimit.setText(measured>0?"当前桌面网格上限 "+cap+"%"
                            :"等待桌面上报网格，可先预设至 "+cap+"%。");
                    slider.setMax(cap-value.min);
                    displayed=Math.min(stored,cap);
                }
                slider.setProgress(allowed.indexOf(displayed));
                current.setText(value.display(displayed));
            }
            reset.setVisibility(stored==value.initial?View.GONE:View.VISIBLE);
        });
    }
    private void saveAppearance(Appearance.Value value,int selected){
        if(appearanceValue(value)==selected)return;
        Settings.setAppearance(this,value,selected);
        boolean live=value==Appearance.Value.TOP_BAR_PERCENT||value==Appearance.Value.SIGNAL_BOLD
                ||((value==Appearance.Value.MOBILE_TYPE||value==Appearance.Value.CAPSULE_SCALE
                    ||value==Appearance.Value.CAPSULE_TEXT_SCALE)
                    &&appearanceValue(Appearance.Value.SIGNAL)==Appearance.DUO_CAPSULE_SIGNAL_STYLE)
                ||(value==Appearance.Value.MOBILE_HD&&isDuoSelected())
                ||value.name().startsWith("PILL_");
        boolean requested=live&&Settings.requestAppearanceRefresh(this);
        refresh();
        long now=SystemClock.elapsedRealtime();
        if(now-lastSaveNotice>=2500){
            lastSaveNotice=now;
            String applied=value==Appearance.Value.HOME_SCALE?"已保存，重启系统桌面后生效"
                    :Appearance.requiresUiRestart(value)&&selected!=value.initial?"已保存，点「重载系统界面」应用"
                    :requested?"已发送外观刷新请求":"已保存，点「重载系统界面」应用";
            Toast.makeText(this,Settings.remote==null?"已保存在本机，连接框架后同步":applied,Toast.LENGTH_SHORT).show();
        }
    }

    private void telemetryPackageSettings(LinearLayout parent) {
        TextView hint = label(parent, "备份并卸载只保存 APK，恢复或卸载需 Root 授权。",
                12, MUTED, false);
        List<View> rows = new ArrayList<>();
        for (TelemetryPackages.Component component : TelemetryPackages.Component.values()) {
            LinearLayout row = vertical();
            row.setPadding(0, gap(9), 0, gap(9));
            parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
            rows.add(row);
            label(row, component.title, 14, INK, true);
            TextView status = label(row, "", 12, MUTED, false);
            LinearLayout segments = new LinearLayout(this);
            row.addView(segments, new LinearLayout.LayoutParams(-1, -2));
            java.util.EnumMap<TelemetryPackages.Mode, TextView> controls =
                    new java.util.EnumMap<>(TelemetryPackages.Mode.class);
            for (TelemetryPackages.Mode mode : TelemetryPackages.Mode.values()) {
                if (mode == TelemetryPackages.Mode.HOOK && !component.hasHook()) continue;
                controls.put(mode, segmentButton(segments, mode.label, () -> {
                    if (mode == TelemetryPackages.Mode.UNINSTALL) {
                        new android.app.AlertDialog.Builder(this)
                                .setTitle("备份并卸载 " + component.title)
                                .setMessage(component.uninstallImpact
                                        + "\n\n将备份 APK 及分包，卸载当前 Android 用户下的组件，并清除该组件的应用数据。可从备份重新安装。")
                                .setPositiveButton("备份并卸载", (dialog, button) -> {
                                    TelemetryPackages.change(this, component, mode);
                                    refresh();
                                })
                                .setNegativeButton("取消", null).show();
                    } else {
                        TelemetryPackages.change(this, component, mode);
                        refresh();
                    }
                }));
            }
            refreshers.add(() -> {
                TelemetryPackages.State state = TelemetryPackages.state(getPackageManager(), component);
                boolean hasBackup = TelemetryBackups.exists(this, component.packageName);
                boolean visible = TelemetryPackages.visible(state, hasBackup);
                row.setVisibility(visible ? View.VISIBLE : View.GONE);
                if (!visible) return;
                boolean compatibility = selected(Compatibility.KEY);
                TelemetryPackages.HookSupport support =
                        TelemetryPackages.hookSupport(this, component, state, compatibility);
                boolean hookSupported = support != TelemetryPackages.HookSupport.UNAVAILABLE;
                boolean hookConfigured = component.hasHook() && selected(component.hookKey);
                boolean canRestore = state == TelemetryPackages.State.NOT_INSTALLED && hasBackup;
                TelemetryPackages.Mode current = TelemetryPackages.selectedMode(state, hookConfigured, hasBackup);
                for (java.util.Map.Entry<TelemetryPackages.Mode, TextView> entry : controls.entrySet()) {
                    TelemetryPackages.Mode mode = entry.getKey();
                    TextView button = entry.getValue();
                    boolean show = mode != TelemetryPackages.Mode.HOOK || hookSupported;
                    button.setVisibility(show ? View.VISIBLE : View.GONE);
                    styleSegment(button, mode == current);
                    button.setEnabled((state.canChange || canRestore) && !TelemetryPackages.busy()
                            && mode != current && show);
                    button.setContentDescription(component.title + "，" + mode.label
                            + (mode == current ? "，当前选择" : ""));
                }
                String message = canRestore ? "已卸载 · 有 APK 备份" : state.label;
                if (TelemetryPackages.changing(component)) message = "正在修改…";
                else if (state == TelemetryPackages.State.ENABLED && hookConfigured) {
                    if (!hookSupported) message = compatibility ? "未匹配到拦截入口" : "此版本的拦截未适配";
                    else if (Settings.remote == null) message = "拦截待 LSPosed 连接";
                    else if (!selected("master")) message = "拦截待开启总开关";
                    else if (Settings.scopes != null && !Settings.scopes.contains(component.packageName))
                        message = "拦截待勾选 LSPosed 作用域";
                    else message = "已配置 Hook 拦截";
                } else if (state.canChange && component.hasHook() && !hookSupported) {
                    message += compatibility ? " · 未匹配到拦截入口" : " · 此版本的拦截未适配";
                }
                if (support == TelemetryPackages.HookSupport.EXPERIMENTAL) {
                    message += " · 实验兼容，已匹配拦截入口";
                }
                status.setText(message);
            });
        }
        refreshers.add(() -> hint.setVisibility(rows.stream().anyMatch(row -> row.getVisibility() == View.VISIBLE)
                ? View.VISIBLE : View.GONE));
    }

    private void keySettings(LinearLayout parent) {
        boolean matched=KeyCompatibility.matched();
        boolean allowed=matched&&(KeyCompatibility.verifiedSystem()||selected(Compatibility.KEY));
        label(parent,matched
                ? "系统按键入口已匹配，首次加载需重启手机。"
                : "当前系统按键入口未匹配。",12,ACCENT,false);
        toggle(parent,"启用自定义按键","key_actions",
                "需要系统框架作用域。音量多击判定会增加等待时间。",allowed);
        LinearLayout controls=vertical();
        parent.addView(controls);
        keyControls(controls,allowed);
    }

    private void keyControls(LinearLayout parent,boolean allowed) {
        parent.removeAllViews();
        int savedCode=ui.getInt("key_action_code",26);
        final int code=savedCode==24||savedCode==25?savedCode:26;
        String savedState=ui.getString("key_action_state","unlocked");
        final String state=java.util.Arrays.asList(KeyBindings.STATES).contains(savedState)?savedState:"unlocked";
        LinearLayout keys=new LinearLayout(this);
        parent.addView(keys,new LinearLayout.LayoutParams(-1,-2));
        for(int i=0;i<KeyBindings.CODES.length;i++) {
            int value=KeyBindings.CODES[i];
            keySegment(keys,KeyBindings.KEYS[i],code==value,()->{
                ui.edit().putInt("key_action_code",value).apply();
                keyControls(parent,allowed);
            });
        }
        LinearLayout states=new LinearLayout(this);
        LinearLayout.LayoutParams stateParams=new LinearLayout.LayoutParams(-1,-2);
        stateParams.topMargin=gap(8);stateParams.bottomMargin=gap(10);
        parent.addView(states,stateParams);
        String[] labels={"亮屏解锁","亮屏锁屏","息屏"};
        for(int i=0;i<KeyBindings.STATES.length;i++) {
            String value=KeyBindings.STATES[i];
            keySegment(states,labels[i],state.equals(value),()->{
                ui.edit().putString("key_action_state",value).apply();
                keyControls(parent,allowed);
            });
        }
        KeyBindings bindings=KeyBindings.read(Settings.local(this));
        for(int i=0;i<KeyBindings.GESTURES.length;i++) {
            String gesture=KeyBindings.GESTURES[i];
            org.json.JSONObject action=bindings.action(code,state,gesture);
            LinearLayout row=vertical();
            row.setPadding(0,gap(10),0,gap(10));
            LinearLayout heading=new LinearLayout(this);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            TextView name=new TextView(this);
            name.setText(KeyBindings.GESTURE_LABELS[i]);name.setTextSize(15);name.setTextColor(INK);
            heading.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            TextView current=new TextView(this);
            current.setText((action==null?"跟随系统":action.optString("title","未命名动作"))+"  ›");
            current.setTextSize(13);current.setTextColor(allowed?ACCENT:MUTED);
            current.setMaxWidth(dp(210));current.setMaxLines(2);
            heading.addView(current,new LinearLayout.LayoutParams(-2,-2));
            row.addView(heading);
            label(row,"系统绑定 · "+KeyBindings.original(this,code,state,gesture),12,MUTED,false);
            row.setMinimumHeight(dp(58));row.setFocusable(true);row.setEnabled(allowed);
            row.setContentDescription(KeyBindings.GESTURE_LABELS[i]+"，"+current.getText());
            row.setOnClickListener(v->chooseKeyAction(code,state,gesture));
            parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
        }
    }

    private void keySegment(LinearLayout parent,String title,boolean selected,Runnable action) {
        TextView option = segmentButton(parent, title, action);
        styleSegment(option, selected);
        option.setContentDescription(title + (selected ? "，当前选择" : "，点击切换"));
    }

    private TextView segmentButton(LinearLayout parent, String title, Runnable action) {
        TextView option = new TextView(this);
        option.setText(title);
        option.setTextSize(13);
        option.setGravity(Gravity.CENTER);
        option.setMinHeight(dp(44));
        option.setFocusable(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(dp(2), gap(3), dp(2), gap(3));
        parent.addView(option, params);
        option.setOnClickListener(v -> action.run());
        return option;
    }

    private void styleSegment(TextView option, boolean selected) {
        option.setTextColor(selected ? Color.WHITE : INK);
        option.setBackground(background(selected ? ACCENT : 0xfff1f2ec, 10));
        option.setSelected(selected);
    }

    private void chooseKeyAction(int code,String state,String gesture) {
        chooseKeyApp(code,state,gesture);
    }

    private void saveKeyAction(int code,String state,String gesture,org.json.JSONObject action) {
        KeyBindings bindings=KeyBindings.read(Settings.local(this));
        bindings.put(code,state,gesture,action);
        Settings.setText(this,"key_bindings",bindings.encode());
        restoredScroll=scroll.getScrollY();
        render();
        Toast.makeText(this,selected("key_actions")?"动作已保存":"动作已保存，开启自定义按键后生效",Toast.LENGTH_SHORT).show();
    }

    private void chooseKeyApp(int code,String state,String gesture) {
        PackageManager pm=getPackageManager();
        Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<android.content.pm.ResolveInfo> available=pm.queryIntentActivities(query,PackageManager.GET_META_DATA);
        available.sort(new android.content.pm.ResolveInfo.DisplayNameComparator(pm));
        java.util.LinkedHashMap<String,android.content.pm.ResolveInfo> apps=new java.util.LinkedHashMap<>();
        java.util.HashSet<String> seen=new java.util.HashSet<>();
        for(android.content.pm.ResolveInfo app:available) {
            if(!app.activityInfo.exported||!seen.add(app.activityInfo.packageName))continue;
            String title=app.loadLabel(pm)+"\n"+app.activityInfo.packageName;
            apps.put(title,app);
        }
        LinearLayout panel=vertical();
        panel.setPadding(dp(20),dp(4),dp(20),0);
        EditText search=new EditText(this);
        search.setSingleLine(true);search.setHint("搜索应用名称或包名");
        search.setContentDescription("搜索应用");
        panel.addView(search);
        LinearLayout defaults=new LinearLayout(this);
        panel.addView(defaults,new LinearLayout.LayoutParams(-1,-2));
        TextView system=new TextView(this);
        system.setText("跟随系统");system.setTextSize(14);system.setTextColor(ACCENT);
        clickable(system);
        defaults.addView(system,new LinearLayout.LayoutParams(0,-2,1));
        TextView none=new TextView(this);
        none.setText("不执行动作");none.setTextSize(14);none.setTextColor(ACCENT);
        clickable(none);
        defaults.addView(none,new LinearLayout.LayoutParams(0,-2,1));
        android.widget.ListView list=new android.widget.ListView(this);
        android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1,new ArrayList<>(apps.keySet()));
        list.setAdapter(adapter);
        panel.addView(list,new LinearLayout.LayoutParams(-1,dp(330)));
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("选择应用或动作")
                .setView(panel).setNegativeButton("取消",null).create();
        system.setOnClickListener(v->{dialog.dismiss();saveKeyAction(code,state,gesture,null);});
        none.setOnClickListener(v->{dialog.dismiss();saveKeyAction(code,state,gesture,KeyBindings.make("none","不执行动作",null));});
        search.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence value,int start,int count,int after){}
            public void onTextChanged(CharSequence value,int start,int before,int count){adapter.getFilter().filter(value);}
            public void afterTextChanged(android.text.Editable value){}
        });
        list.setOnItemClickListener((view,row,position,id)->{
            android.content.pm.ResolveInfo app=apps.get(adapter.getItem(position));
            dialog.dismiss();
            if(app!=null)chooseAppFunction(code,state,gesture,app);
        });
        dialog.show();
    }

    private void chooseAppFunction(int code,String state,String gesture,android.content.pm.ResolveInfo app) {
        String pkg=app.activityInfo.packageName;
        String appName=app.loadLabel(getPackageManager()).toString();
        List<String> titles=new ArrayList<>();
        List<org.json.JSONObject> actions=new ArrayList<>();
        Intent launch=getPackageManager().getLaunchIntentForPackage(pkg);
        try {
            if(launch!=null) {
                launch=KeyBindings.checkedIntent(this,launch,pkg);
                titles.add("打开应用");
                actions.add(KeyBindings.make("intent",appName+" · 打开应用",launch));
            }
            readStaticShortcuts(app,appName,titles,actions);
            if(pkg.equals("com.android.soundrecorder")) {
                titles.add("直接开始录音（系统快捷入口）");
                actions.add(KeyBindings.make("recorder",appName+" · 直接开始录音",null));
            }
        }catch(RuntimeException error) {
            Toast.makeText(this,error.getMessage(),Toast.LENGTH_SHORT).show();
        }
        List<android.content.pm.ResolveInfo> creators=getPackageManager().queryIntentActivities(
                new Intent(Intent.ACTION_CREATE_SHORTCUT).setPackage(pkg),0);
        creators.removeIf(item->!item.activityInfo.exported);
        if(!creators.isEmpty()) {
            titles.add("创建应用快捷方式…");
            actions.add(null);
        }
        if(titles.isEmpty()) {
            Toast.makeText(this,"未找到可用的应用入口或快捷方式",Toast.LENGTH_LONG).show();
            return;
        }
        new android.app.AlertDialog.Builder(this).setTitle(appName)
                .setItems(titles.toArray(new String[0]),(dialog,index)->{
                    org.json.JSONObject action=actions.get(index);
                    if(action!=null)saveKeyAction(code,state,gesture,action);
                    else chooseShortcutCreator(code,state,gesture,pkg,creators);
                }).setNegativeButton("取消",null).show();
    }

    private void readStaticShortcuts(android.content.pm.ResolveInfo app,String appName,
                                     List<String> titles,List<org.json.JSONObject> actions) {
        android.content.res.XmlResourceParser parser=null;
        try {
            PackageManager pm=getPackageManager();
            android.content.pm.ActivityInfo activity=pm.getActivityInfo(
                    new ComponentName(app.activityInfo.packageName,app.activityInfo.name),PackageManager.GET_META_DATA);
            parser=activity.loadXmlMetaData(pm,"android.app.shortcuts");
            if(parser==null)return;
            android.content.res.Resources resources=pm.getResourcesForApplication(activity.applicationInfo);
            String ns="http://schemas.android.com/apk/res/android";
            String title=null;
            Intent shortcut=null;
            boolean enabled=false;
            int intents=0;
            while(parser.next()!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                if(parser.getEventType()==org.xmlpull.v1.XmlPullParser.START_TAG) {
                    if(parser.getName().equals("shortcut")) {
                        int label=parser.getAttributeResourceValue(ns,"shortcutShortLabel",0);
                        title=label==0?parser.getAttributeValue(ns,"shortcutId"):resources.getString(label);
                        enabled=parser.getAttributeBooleanValue(ns,"enabled",true);
                        shortcut=null;intents=0;
                    }else if(parser.getName().equals("intent")) {
                        shortcut=Intent.parseIntent(resources,parser,android.util.Xml.asAttributeSet(parser));
                        intents++;
                    }
                }else if(parser.getEventType()==org.xmlpull.v1.XmlPullParser.END_TAG
                        &&parser.getName().equals("shortcut")&&enabled&&intents==1&&shortcut!=null) {
                    try {
                        Intent checked=KeyBindings.checkedIntent(this,shortcut,activity.packageName);
                        titles.add(title==null?"应用快捷方式":title);
                        actions.add(KeyBindings.make("intent",appName+" · "+title,checked));
                    }catch(IllegalArgumentException ignored) {
                        // A shortcut with no exported destination cannot be launched by this app.
                    }
                }
            }
        }catch(Exception error) {
            android.util.Log.i("HyperPriv","App shortcut metadata unavailable: "+error.getClass().getSimpleName());
        }finally {
            if(parser!=null)parser.close();
        }
    }

    private void chooseShortcutCreator(int code,String state,String gesture,String pkg,
                                       List<android.content.pm.ResolveInfo> creators) {
        String[] names=new String[creators.size()];
        for(int i=0;i<names.length;i++)names[i]=creators.get(i).loadLabel(getPackageManager()).toString();
        new android.app.AlertDialog.Builder(this).setTitle("选择快捷方式提供方")
                .setItems(names,(dialog,index)->{
                    android.content.pm.ActivityInfo provider=creators.get(index).activityInfo;
                    pendingKeyShortcut=new String[]{String.valueOf(code),state,gesture,pkg};
                    Intent intent=new Intent(Intent.ACTION_CREATE_SHORTCUT)
                            .setComponent(new ComponentName(provider.packageName,provider.name));
                    try{startActivityForResult(intent,KEY_SHORTCUT_REQUEST);}
                    catch(ActivityNotFoundException|SecurityException error){
                        pendingKeyShortcut=null;
                        Toast.makeText(this,"此应用无法创建快捷方式",Toast.LENGTH_LONG).show();
                    }
                }).setNegativeButton("取消",null).show();
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==INSTALLER_AUTH_DEFAULT||request==INSTALLER_AUTH_ACCOUNT){
            if(pendingAuth!=request)return;
            pendingAuth=0;
            long elapsed=SystemClock.elapsedRealtime()-authStarted;
            String code=result==RESULT_OK?"RESULT_OK":result==RESULT_CANCELED?"RESULT_CANCELED":"其他返回码";
            // Diagnostics only. Do not inspect returned extras or use the result as authorization.
            authReport(request,code+" ("+result+") · "+elapsed+" ms");
            return;
        }
        if(request!=KEY_SHORTCUT_REQUEST)return;
        String[] target=pendingKeyShortcut;
        pendingKeyShortcut=null;
        if(result!=RESULT_OK||data==null||target==null)return;
        try {
            Intent shortcut=data.getParcelableExtra(Intent.EXTRA_SHORTCUT_INTENT);
            if(shortcut==null)throw new IllegalArgumentException("应用未返回可调用的快捷方式");
            shortcut=KeyBindings.checkedIntent(this,shortcut,target[3]);
            String title=data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME);
            if(title==null||title.trim().isEmpty())title="应用快捷方式";
            saveKeyAction(Integer.parseInt(target[0]),target[1],target[2],KeyBindings.make("intent",title,shortcut));
        }catch(RuntimeException error) {
            Toast.makeText(this,"快捷方式无法保存："+error.getMessage(),Toast.LENGTH_LONG).show();
        }
    }

    private void toggle(LinearLayout parent,String title,String key,String note,boolean available){
        if(RuntimeProfile.state().hidden(key))return;
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0,gap(12),0,gap(12));row.setMinimumHeight(dp(48));
        LinearLayout copy=vertical();LinearLayout.LayoutParams copyParams=new LinearLayout.LayoutParams(0,-2,1);copyParams.rightMargin=dp(12);row.addView(copy,copyParams);
        TextView name=label(copy,title,14,INK,false);name.setPadding(0,0,0,0);
        if(note!=null)label(copy,note,12,MUTED,false);
        Switch control=new Switch(this);control.setShowText(false);control.setContentDescription(title);control.setMinHeight(dp(48));control.setMinWidth(dp(48));
        row.addView(control,new LinearLayout.LayoutParams(-2,-2));parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
        row.setOnClickListener(v->{if(control.isEnabled())control.toggle();});
        control.setOnCheckedChangeListener((button,checked)->{
            if(updating)return;
            Settings.set(this,key,checked);
            if(key.equals(Compatibility.KEY)){restoredScroll=scroll==null?0:scroll.getScrollY();render();}else refresh();
            long now=SystemClock.elapsedRealtime();
            if(now-lastSaveNotice>=2500){
                lastSaveNotice=now;
                ExtraFeatures.Feature feature=ExtraFeatures.get(key);
                boolean systemOption=key.equals("master")||key.startsWith("core_")||(feature!=null&&feature.pkg.equals("android"));
                Toast.makeText(this,Settings.remote==null?"已保存到本机，连接框架后同步":
                        key.equals(Appearance.RECENTS_MEMORY)&&RuntimeProfile.usesNativeHome()?"已保存，下一次进入最近任务时生效":key.equals(Compatibility.KEY)?"已保存，请重启目标应用；系统层兼容模式变化需重启手机":systemOption?"已保存；请重启手机使系统框架设置生效":"已保存，请重新启动对应应用进程",Toast.LENGTH_SHORT).show();
            }
        });
        refreshers.add(()->{control.setChecked(selected(key));control.setEnabled(available);name.setTextColor(available?INK:MUTED);});
    }
    private void textOption(LinearLayout parent,String title,String key,String note,boolean multiline){
        label(parent,title,14,INK,true);label(parent,note,12,MUTED,false);
        EditText input=new EditText(this);input.setTextSize(14);input.setTextColor(INK);input.setText(Settings.local(this).getString(key,""));input.setContentDescription(title);input.setSingleLine(!multiline);input.setMinLines(multiline?2:1);parent.addView(input,new LinearLayout.LayoutParams(-1,-2));
        TextView save=label(parent,multiline?"保存白名单":"保存按钮文字",14,ACCENT,true);clickable(save);
        save.setOnClickListener(v->{try{Settings.setText(this,key,input.getText().toString().trim());input.setText(Settings.local(this).getString(key,""));Toast.makeText(this,"已保存",Toast.LENGTH_SHORT).show();}catch(IllegalArgumentException e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}});
    }
    private void opacityOption(LinearLayout parent){
        int initial=Math.max(0,Math.min(100,Settings.local(this).getInt("clipboard_opacity",100)));
        TextView title=label(parent,"剪贴板提示不透明度："+initial+"%",14,INK,true);
        SeekBar slider=new SeekBar(this);slider.setMax(100);slider.setProgress(initial);slider.setContentDescription("剪贴板提示不透明度");parent.addView(slider,new LinearLayout.LayoutParams(-1,dp(48)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean fromUser){title.setText("剪贴板提示不透明度："+value+"%");}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){Settings.setOpacity(MainActivity.this,bar.getProgress());Toast.makeText(MainActivity.this,"已保存",Toast.LENGTH_SHORT).show();}
        });
    }
    private LinearLayout information(LinearLayout parent,String id,String title){
        TextView header=label(parent,"",16,INK,true);clickable(header);header.setPadding(0,gap(12),0,gap(12));
        LinearLayout branch=new LinearLayout(this);branch.setOrientation(LinearLayout.HORIZONTAL);branch.setPadding(dp(8),0,0,0);
        LinearLayout.LayoutParams branchParams=new LinearLayout.LayoutParams(-1,-2);branchParams.topMargin=gap(2);branchParams.bottomMargin=gap(6);parent.addView(branch,branchParams);
        View guide=new View(this);guide.setBackground(background(0xffd6e2cc,1));guide.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        branch.addView(guide,new LinearLayout.LayoutParams(dp(2),-1));
        LinearLayout body=vertical();body.setPadding(dp(12),0,0,0);branch.addView(body,new LinearLayout.LayoutParams(0,-2,1));
        fold(header,branch,"info_"+id,title);return body;
    }
    private void link(LinearLayout parent,String label,String url){
        TextView target=label(parent,label+"  ↗",15,ACCENT,true);clickable(target);target.setContentDescription(label+"，在浏览器打开");
        target.setOnClickListener(v->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
            catch(ActivityNotFoundException e){Toast.makeText(this,"未找到浏览器",Toast.LENGTH_SHORT).show();}});
    }
    private void aboutCard(){
        LinearLayout box=appGroup("about","关于");
        {
            LinearLayout eu=information(box,"eu_profile","本机已隐藏的项目");
            label(eu,"标准版与 EU 都自动检查组件和功能入口；确认不存在的选项隐藏，保留原设置。EU 另隐藏已确认由 ROM 处理的功能。读取失败时保留选项。",12,MUTED,false);
            for(String key:Options.KEYS)if(RuntimeProfile.state().hidden(key))label(eu,UiCatalog.label(key)+"："+RuntimeProfile.state().reason(key),12,MUTED,false);
        }
        launcherIconControl(box);
        toggle(box,"实验兼容模式",Compatibility.KEY,"默认开启，可手动关闭。开启后放宽机型、版本及设置构建校验，尝试现有规则，沿用各功能当前开关。方法匹配不代表行为正确；缺失方法跳过，不会补齐尚未实现的功能。切换后重启目标进程，系统层需重启手机。",true);
        link(box,"检查更新","https://github.com/tiancaiProgramer/HyperPriv/releases");
        label(box,"tiancaiProgramer/HyperPriv · 安装包与更新说明",12,MUTED,false);
        link(box,"问题反馈","https://github.com/tiancaiProgramer/HyperPriv/issues/new/choose");
        label(box,"在 GitHub 反馈问题、报告兼容性或提出建议。内容公开，提交前请遮挡个人信息。",12,MUTED,false);
        LinearLayout usage=information(box,"usage","使用与恢复");
        label(usage,"开关开启表示执行对应调整；关闭单项后恢复原方法。关闭总开关不会清除独立设置。",12,MUTED,false);
        label(usage,"应用功能需勾选对应作用域；自启动与剪贴板提示需要权限管理作用域。系统层功能还需勾选系统框架，修改选项后重启手机。",12,MUTED,false);
        label(usage,"停用或卸载本模块后重启目标进程，也可恢复原方法。手动开启的 USB 设置或选择的锁屏时间需自行恢复。",12,MUTED,false);
        TextView disable=label(usage,"关闭模块总开关",14,ACCENT,true);clickable(disable);
        disable.setOnClickListener(v->{Settings.set(this,"master",false);refresh();Toast.makeText(this,"总开关已关闭，独立设置已保留",Toast.LENGTH_SHORT).show();});
        LinearLayout versions=information(box,"versions","组件适配说明");
        for(UiCatalog.Component app:UiCatalog.COMPONENTS){
            if(!RuntimeProfile.state().needsScope(app.pkg))continue;
            label(versions,app.title,14,INK,true);label(versions,appState(app.pkg).text,12,MUTED,false);
            label(versions,"已核对版本 "+UiCatalog.versions(app.pkg),12,MUTED,false);
        }
        label(versions,"默认模式另核对设置安装包构建；实验兼容模式放宽此校验。这里的版本信息不代表规则已实际命中。",12,MUTED,false);
        LinearLayout limits=information(box,"limits","验证进度与功能边界");
        label(limits,"本次 EU 适配已核对方法定义与隔离回调，实际业务仍需测试；此前普通版的安装、读秒、导航和截图记录保留原验证范围。",12,MUTED,false);
        label(limits,"方法匹配、入口命中与实际业务对照分别记录；实验兼容不保证未知机型生效。完整状态见功能说明。",12,MUTED,false);
        label(limits,"新增系统层功能默认关闭。没有已适配业务入口的安全守护 Root 选项已隐藏，原设置仍保留。",12,MUTED,false);
        link(limits,"查看逐项功能说明","https://github.com/tiancaiProgramer/HyperPriv/blob/main/FEATURES.md");
        LinearLayout source=information(box,"source","项目与许可");
        link(source,"HyperPriv 源码","https://github.com/tiancaiProgramer/HyperPriv");
        link(source,"参考项目 HyperCeiler","https://github.com/ReChronoRain/HyperCeiler");
        label(source,"AGPL-3.0 · 模块无网络权限。界面参考 NoAdMi；核心破解入口参考 HyperCeiler 与 CorePatch 的设计。",12,MUTED,false);
    }
}

