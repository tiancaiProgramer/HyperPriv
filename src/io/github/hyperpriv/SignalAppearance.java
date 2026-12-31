package io.github.hyperpriv;

import static io.github.hyperpriv.Appearance.Value.*;
import static io.github.hyperpriv.AppearanceHooks.dp;
import static io.github.hyperpriv.AppearanceSupport.MOBILE;
import static io.github.hyperpriv.AppearanceSupport.SLOTS;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Rect;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings.Global;
import android.telephony.AccessNetworkConstants;
import android.telephony.NetworkRegistrationInfo;
import android.telephony.ServiceState;
import android.telephony.SignalStrength;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.DisplayMetrics;
import android.util.SparseIntArray;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

final class SignalAppearance {
    private static final String[] MOBILE_TYPE_IDS = {"mobile_type", "mobile_type_single", "mobile_special_5G"};
    private static final String[] WIFI_ACTIVITY_IDS = {"wifi_activity", "wifi_in", "wifi_out"};
    private static final String WIFI = "com.android.systemui.statusbar.pipeline.wifi.ui.view.ModernStatusBarWifiView";
    private final AppearanceHooks hooks;
    private final SystemBarAppearance bar;
    private final WeakHashMap<ViewGroup, Icons> groups = new WeakHashMap<>();
    private final Map<View, Integer> capsuleLeftInsets = new WeakHashMap<>();
    private int coverWidth, expandedWidth, expandedHeight, expandedDensity, expandedReference;
    private final Map<Integer, Sample> resourceSamples = new ConcurrentHashMap<>();
    private final Map<ImageView, Sample> imageSamples = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<ImageView, String> networkTypes = Collections.synchronizedMap(new WeakHashMap<>());
    private final SparseIntArray measuredGenerations = new SparseIntArray();
    private final SparseIntArray measuredSignalLevels = new SparseIntArray();
    private int[] activeCapsuleSubscriptions;
    private long networkReadAt = -1;
    private final Runnable dualHit, duoHit, visibilityHit, spacingHit, orderHit;
    private final Runnable keyguardGlyphHit, controlCenterGlyphHit, controlCenterTransitionGlyphHit;
    private long wifiReadAt = -1;
    private int measuredWifiLevel = -1;
    private Field batteryTint, batteryQuickCharging;
    private Method statusIconSlot;
    private Method reapplyDuoExpansion;
    private WeakReference<Object> duoExpansionCallback;
    private int duoExpansionDisplay = -1;
    private int batteryLevel = -1;
    private int batteryStatus = BatteryManager.BATTERY_STATUS_UNKNOWN;
    private boolean capsulePowerAllowsFastCharge;
    private boolean airplaneMode;
    private String capsuleClock;
    private long capsuleStamp = -1;
    private final android.os.Handler capsuleHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean secondPending;
    private final Runnable capsuleSecond = () -> {
        secondPending = false;
        for (ViewGroup group : groups.keySet())
            if (group.isShown()) group.postInvalidateOnAnimation();
    };

    SignalAppearance(AppearanceHooks hooks, SystemBarAppearance bar) {
        this.hooks = hooks;
        this.bar = bar;
        dualHit = hooks.firstHit("dual_signal");
        duoHit = hooks.firstHit("duo_network");
        visibilityHit = hooks.firstHit("network_indicators");
        spacingHit = hooks.firstHit("status_icon_spacing");
        orderHit = hooks.firstHit("network_order");
        keyguardGlyphHit = hooks.firstHit("keyguard_signal");
        controlCenterGlyphHit = hooks.firstHit("control_center_signal");
        controlCenterTransitionGlyphHit = hooks.firstHit("control_center_transition_signal");
    }

    void install() {
        if (hooks.custom(NETWORK_ORDER) && !duoSelected()) hooks.register("network_order", this::installOrder);
        if (hooks.supports(ICON_GAP)) hooks.register("status_icon_spacing", this::installSpacing);
        if (hooks.supports(SIGNAL)) hooks.register("network_indicators", this::installIndicators);
    }

    private boolean duoSelected() { return Appearance.combinedSignal(hooks.value(SIGNAL)); }

    private void installOrder() throws Exception {
        Executable constructor;
        try { constructor = hooks.method(SLOTS, "<init>", "V", "[Ljava/lang/String;"); }
        catch (NoSuchMethodException missing) {
            // OS4 inlines the constructor. Only change the freshly created slots, before binding icons.
            Executable factory = hooks.method(AppearanceSupport.SLOT_FACTORY, "provideStatusBarIconList",
                    AppearanceSupport.SLOT_RESULT, "Landroid/content/Context;");
            Field entries = hooks.field(SLOTS, "mSlots", java.util.ArrayList.class);
            Field name = hooks.field(SLOTS + "$Slot", "mName", String.class);
            hooks.hook(factory, chain -> {
                Object result = chain.proceed();
                if (!hooks.active() || result == null) return result;
                java.util.List<?> slots = (java.util.List<?>) entries.get(result);
                int wifi = -1, mobile = -1;
                for (int i = 0; i < slots.size(); i++) {
                    Object key = name.get(slots.get(i));
                    if ("wifi".equals(key)) wifi = i;
                    if ("mobile".equals(key)) mobile = i;
                }
                if (wifi >= 0 && mobile >= 0 && (wifi < mobile) != (hooks.value(NETWORK_ORDER) == 1)) {
                    java.util.Collections.swap(slots, wifi, mobile);
                    orderHit.run();
                }
                return result;
            });
            return;
        }
        hooks.hook(constructor, chain -> {
            if (!hooks.active()) return chain.proceed();
            String[] slots = (String[]) chain.getArg(0);
            int wifi = -1, mobile = -1;
            for (int n = 0; n < slots.length; n++) {
                if ("wifi".equals(slots[n])) wifi = n;
                if ("mobile".equals(slots[n])) mobile = n;
            }
            if (wifi < 0 || mobile < 0 || (wifi < mobile) == (hooks.value(NETWORK_ORDER) == 1)) return chain.proceed();
            String[] order = slots.clone();
            order[wifi] = slots[mobile];
            order[mobile] = slots[wifi];
            orderHit.run();
            return chain.proceed(new Object[]{order});
        });
    }

    private void installSpacing() throws Exception {
        String owner = AppearanceSupport.STATUS_ICONS;
        Field spacing = hooks.field(owner, "iconSpacing", int.class);
        Executable measure = hooks.method(owner, "onMeasure", "V", "I", "I");
        Executable layout = hooks.method(owner, "onLayout", "V", "Z", "I", "I", "I", "I");
        io.github.libxposed.api.XposedInterface.Hooker callback = chain -> {
            View view = (View) chain.getThisObject();
            if (SystemBarAppearance.statusBar(view) == null) return chain.proceed();
            hooks.watch(view);
            if (!hooks.active()) return chain.proceed();
            int original = spacing.getInt(view);
            int effective = Math.max(0, original + Math.round(dp(view, hooks.value(ICON_GAP))));
            boolean customSpacing = hooks.custom(ICON_GAP);
            if (customSpacing) spacing.setInt(view, effective);
            try {
                if (customSpacing) spacingHit.run();
                if (layout.equals(chain.getExecutable()))
                    return bar.layoutPhoneNetworkSpeed((ViewGroup) view, effective, chain);
                return chain.proceed();
            } finally {
                if (customSpacing) spacing.setInt(view, original);
            }
        };
        hooks.hook(measure, callback);
        hooks.hook(layout, callback);
    }

    private void installIndicators() throws Exception {
        Executable measure = hooks.method(AppearanceSupport.STATUS_ICONS, "onMeasure", "V", "I", "I");
        Executable subId = hooks.method(MOBILE, "getSubId", "I");
        Method visible = subId.getDeclaringClass().getMethod("isIconVisible");
        if (visible.getReturnType() != boolean.class) throw new NoSuchMethodException("isIconVisible");
        hooks.register("signal_resource_levels", this::captureSignalLevels);
        hooks.register("duo_battery", this::observeBattery);
        hooks.register("duo_airplane", this::observeAirplaneMode);
        hooks.register("duo_airplane_slot", () -> statusIconSlot = (Method) hooks.method(
                "com.android.systemui.statusbar.StatusIconDisplayable", "getSlot", "Ljava/lang/String;"));
        hooks.register("duo_capsule_measure", this::installCapsuleMeasure);
        try { batteryTint = hooks.field(AppearanceSupport.BATTERY, "mTintColor", int.class); }
        catch (ReflectiveOperationException ignored) { }
        try { batteryQuickCharging = hooks.field(AppearanceSupport.BATTERY, "mQuickCharging", boolean.class); }
        catch (ReflectiveOperationException ignored) { }
        hooks.register("control_center_duo_position", this::installDuoTransition);
        hooks.onRefresh(() -> {
            for (Icons icons : new java.util.ArrayList<>(groups.values()))
                hooks.refreshView(icons.group.get(), icons::restoreHidden);
        });
        hooks.hook(measure, chain -> {
            ViewGroup group = (ViewGroup) chain.getThisObject();
            if (SystemBarAppearance.statusBar(group) != null) {
                hooks.watch(group);
                Icons icons = groups.get(group);
                if (icons == null) {
                    icons = new Icons(group, (Method) subId, visible);
                    groups.put(group, icons);
                    group.addOnAttachStateChangeListener(icons);
                    if (group.isAttachedToWindow()) icons.onViewAttachedToWindow(group);
                }
                if (hooks.active() && hooks.custom(SIGNAL)) icons.reapplyCollapsedWidths();
            }
            return chain.proceed();
        });
    }

    private void installCapsuleMeasure() throws Exception {
        Executable measure = hooks.method(AppearanceSupport.BATTERY, "onMeasure", "V", "I", "I");
        Method setDimensions = View.class.getDeclaredMethod("setMeasuredDimension", int.class, int.class);
        setDimensions.setAccessible(true);
        hooks.hook(measure, chain -> {
            Object result = chain.proceed();
            View meter = (View) chain.getThisObject();
            if (hooks.active() && hooks.value(SIGNAL) == Appearance.DUO_CAPSULE_SIGNAL_STYLE
                    && capsuleLeftInsets.containsKey(meter)) {
                int requested = capsuleSlot(meter, meter.getMeasuredHeight()) + capsuleLeftInsets.get(meter);
                int width = View.resolveSize(requested, (Integer) chain.getArg(0));
                // HyperOS measures the native meter from its icon children and can ignore its layout width.
                if (meter.getMeasuredWidth() != width)
                    setDimensions.invoke(meter, width, meter.getMeasuredHeightAndState());
            }
            return result;
        });
    }

    private int capsuleSlot(View view, int height) {
        DisplayMetrics metrics = view.getResources().getDisplayMetrics();
        int shortEdge = Math.min(metrics.widthPixels, metrics.heightPixels);
        int longEdge = Math.max(metrics.widthPixels, metrics.heightPixels);
        Display display = view.getDisplay();
        int reference = shortEdge;
        if (display != null && display.getDisplayId() == Display.DEFAULT_DISPLAY && shortEdge > 0) {
            if (shortEdge < 600 * metrics.density || longEdge >= shortEdge * 1.8f) {
                coverWidth = shortEdge;
            } else if (coverWidth > 0) {
                reference = Math.min(shortEdge, coverWidth);
            } else {
                // SystemUI may first start while the device is unfolded.
                if (expandedWidth != shortEdge || expandedHeight != longEdge || expandedDensity != metrics.densityDpi) {
                    expandedWidth = shortEdge;
                    expandedHeight = longEdge;
                    expandedDensity = metrics.densityDpi;
                    expandedReference = compactDisplayWidth(view, shortEdge);
                }
                reference = expandedReference;
            }
        }
        return Appearance.capsuleSlotWidth(reference, height, Math.round(dp(view, SignalGlyph.CAPSULE_SLOT_WIDTH_DP)), hooks.value(CAPSULE_SCALE));
    }

    private static int compactDisplayWidth(View view, int currentWidth) {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                WindowManager manager = view.getContext().getSystemService(WindowManager.class);
                Method possible = WindowManager.class.getMethod("getPossibleMaximumWindowMetrics", int.class);
                Object values = possible.invoke(manager, Display.DEFAULT_DISPLAY);
                int shortest = currentWidth;
                for (Object value : (Set<?>) values) {
                    Rect bounds = ((WindowMetrics) value).getBounds();
                    int width = Math.min(bounds.width(), bounds.height());
                    if (width > 0) shortest = Math.min(shortest, width);
                }
                if (shortest < currentWidth) return shortest;
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
        }
        // When the ROM cannot report other postures, use the verified cover or a phone-sized baseline.
        return Math.min(currentWidth, "babylon".equals(Build.DEVICE) ? 1080 : Math.round(dp(view, 393)));
    }

    private Field phoneIconField(String owner) throws ReflectiveOperationException {
        try { return hooks.field(owner, "realStatusIcons", View.class); }
        catch (NoSuchFieldException missing) { return hooks.field(owner, "realSystemIcons", View.class); }
    }

    private View phoneAnchor(View row) {
        View anchor = duoAnchor(row);
        return anchor != null || row == null ? anchor : duoAnchor(bar.child(row, "statusIcons"));
    }

    private void installDuoTransition() throws Exception {
        String owner = "com.android.systemui.controlcenter.shade.ControlCenterHeaderExpandController";
        String callback = owner + "$controlCenterCallback$1";
        Executable expansion = hooks.method(callback, "onExpansionChanged", "V", "F");
        Class<?> controller = hooks.method(owner, "updateLocation", "V").getDeclaringClass();
        Class<?> header = Class.forName("com.android.systemui.controlcenter.shade.CombinedHeaderController",
                false, controller.getClassLoader());
        Field outer = hooks.field(callback, "this$0", controller);
        Field phoneIcons = phoneIconField(owner);
        Field state = hooks.field(owner, "oldState", int.class);
        Field travel = hooks.field(owner, "normalControlStatusIconsTranslationX", int.class);
        Field extra = hooks.field(owner, "batteryWidthDiff", int.class);
        Field lazyHeader = Reflect.field(controller, "headerController");
        Method getHeader = lazyHeader.getType().getMethod("get");
        Field panel = Reflect.field(header, "controlCenterStatusBar");
        Field transition = Reflect.field(header, "controlCenterFakeStatusBar");
        try { reapplyDuoExpansion = (Method) hooks.method(callback, "updateProgress", "V"); }
        catch (ReflectiveOperationException ignored) { }
        Runnable hit = hooks.firstHit("control_center_duo_position");
        int[] location = new int[2];

        hooks.hook(expansion, chain -> {
            if (!hooks.active() || !duoSelected()) return chain.proceed();
            Object callbackInstance = chain.getThisObject();
            Object receiver = outer.get(callbackInstance);
            int status = state.getInt(receiver);
            if (status != 0 && status != 1) return chain.proceed();
            Object headerController = getHeader.invoke(lazyHeader.get(receiver));
            View expandedBar = (View) panel.get(headerController);
            View transitionBar = (View) transition.get(headerController);
            if (expandedBar == null || transitionBar == null) return chain.proceed();
            Display display = expandedBar.getDisplay();
            if (display == null) return chain.proceed();
            int displayId = display.getDisplayId();
            if (duoExpansionCallback == null || duoExpansionCallback.get() != callbackInstance)
                duoExpansionCallback = new WeakReference<>(callbackInstance);
            duoExpansionDisplay = displayId;

            View expanded = duoAnchor(bar.child(expandedBar, "statusIcons"));
            View moving = duoAnchor(bar.child(transitionBar, "statusIcons"));
            if (moving != null && !onDisplay(moving, displayId)) moving = null;
            if (expanded == null && moving == null) return chain.proceed();
            View closed = status == 1 ? keyguardDuoAnchor(displayId)
                    : phoneAnchor((View) phoneIcons.get(receiver));
            if (closed == null || !onDisplay(closed, displayId))
                return chain.proceed();

            float progress = (Float) chain.getArg(0);
            if (status == 0 && hooks.value(SIGNAL) == Appearance.DUO_CAPSULE_SIGNAL_STYLE
                    && expanded != null && progress >= 0f && progress < 1f) {
                Object result = chain.proceed();
                // On-screen centers include the ROM's burn-in and landscape offsets. The stock
                // animation adds those to its travel distance, so align the two icon rows after it runs.
                float closedX = centerX(closed, location);
                float closedY = centerY(closed, location);
                float openX = centerX(expanded, location) - expandedBar.getTranslationX();
                float openY = centerY(expanded, location) - expandedBar.getTranslationY();
                float targetX = closedX + (openX - closedX) * progress;
                float targetY = closedY + (openY - closedY) * progress;
                alignDuoRow(expandedBar, expanded, targetX, targetY, location);
                if (moving != null) alignDuoRow(transitionBar, moving, targetX, targetY, location);
                hit.run();
                return result;
            }

            float closedX = centerX(closed, location);
            float movingX = moving == null ? 0 : centerX(moving, location) - transitionBar.getTranslationX();
            float referenceX = expanded == null ? movingX : centerX(expanded, location) - expandedBar.getTranslationX();
            int originalTravel = travel.getInt(receiver);
            int originalExtra = extra.getInt(receiver);
            try {
                // The vendor offsets native battery widths. Duo needs the rendered glyph's anchor on each bar.
                travel.setInt(receiver, Math.round(closedX - referenceX));
                if (moving != null) extra.setInt(receiver, Math.round(referenceX - movingX));
                hit.run();
                return chain.proceed();
            } finally {
                travel.setInt(receiver, originalTravel);
                extra.setInt(receiver, originalExtra);
            }
        });
    }

    private void refreshDuoTransition(View anchor) {
        if (reapplyDuoExpansion == null || duoExpansionCallback == null || !onDisplay(anchor, duoExpansionDisplay))
            return;
        Object callback = duoExpansionCallback.get();
        if (callback == null) return;
        try { reapplyDuoExpansion.invoke(callback); }
        catch (ReflectiveOperationException ignored) { }
    }

    private View keyguardDuoAnchor(int displayId) {
        View target = null;
        for (ViewGroup group : groups.keySet()) {
            if (group == null) continue;
            View host = SystemBarAppearance.statusBar(group);
            if (host == null || !SystemBarAppearance.keyguardBar(host) || !onDisplay(host, displayId)) continue;
            View anchor = duoAnchor(group);
            if (anchor == null) continue;
            if (group.isShown()) return anchor;
            target = anchor;
        }
        return target;
    }

    private View duoAnchor(View group) {
        Icons icons = groups.get(group);
        View anchor = icons == null || icons.duoAnchor == null ? null : icons.duoAnchor.get();
        return anchor != null && anchor.isAttachedToWindow() && anchor.getWidth() >= 8 ? anchor : null;
    }

    private float centerX(View image, int[] location) {
        image.getLocationOnScreen(location);
        return location[0] + (image.getWidth() + capsuleLeftInsets.getOrDefault(image, 0)) / 2f;
    }

    private static float centerY(View view, int[] location) {
        view.getLocationOnScreen(location);
        return location[1] + view.getHeight() / 2f;
    }

    private void alignDuoRow(View row, View anchor, float x, float y, int[] location) {
        float dx = x - centerX(anchor, location);
        float dy = y - centerY(anchor, location);
        if (dx != 0f) row.setTranslationX(row.getTranslationX() + dx);
        if (dy != 0f) row.setTranslationY(row.getTranslationY() + dy);
    }

    private static boolean onDisplay(View view, int displayId) {
        Display display = view.getDisplay();
        return display != null && display.getDisplayId() == displayId;
    }

    private void observeBattery() {
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (updateBattery(intent))
                    for (ViewGroup group : groups.keySet()) group.postInvalidateOnAnimation();
            }
        };
        updateBattery(hooks.context().registerReceiver(receiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
    }

    private void observeAirplaneMode() {
        Context context = hooks.context();
        airplaneMode = Global.getInt(context.getContentResolver(), Global.AIRPLANE_MODE_ON, 0) != 0;
        IntentFilter filter = new IntentFilter(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        if (hooks.value(SIGNAL) == Appearance.DUO_CAPSULE_SIGNAL_STYLE
                && hooks.value(CLOCK_POSITION) == Appearance.CLOCK_STATUS_END) {
            filter.addAction(Intent.ACTION_TIME_TICK);
            filter.addAction(Intent.ACTION_TIME_CHANGED);
            filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            filter.addAction(Intent.ACTION_LOCALE_CHANGED);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
        }
        context.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context receiverContext, Intent intent) {
                if (Intent.ACTION_AIRPLANE_MODE_CHANGED.equals(intent.getAction())) {
                    boolean enabled = Global.getInt(receiverContext.getContentResolver(), Global.AIRPLANE_MODE_ON, 0) != 0;
                    if (airplaneMode == enabled) return;
                    airplaneMode = enabled;
                }
                capsuleClock = null;
                capsuleHandler.removeCallbacks(capsuleSecond);
                secondPending = false;
                if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) return;
                for (ViewGroup group : groups.keySet()) group.postInvalidateOnAnimation();
            }
        }, filter);
    }

    private String capsuleTime() {
        boolean seconds = hooks.custom(CLOCK_SECONDS);
        long now = System.currentTimeMillis();
        long stamp = seconds ? now / 1000 : -1;
        if (seconds && !secondPending && hooks.context().getSystemService(android.os.PowerManager.class).isInteractive())
            secondPending = capsuleHandler.postDelayed(capsuleSecond, 1000 - now % 1000);
        if (capsuleClock == null || capsuleStamp != stamp) {
            capsuleStamp = stamp;
            boolean fullDay = android.text.format.DateFormat.is24HourFormat(hooks.context());
            capsuleClock = android.text.format.DateFormat.format((fullDay ? "HH:mm" : "h:mm") + (seconds ? ":ss" : ""), now).toString();
        }
        return capsuleClock;
    }

    private boolean isAirplaneIcon(View view) {
        if (statusIconSlot == null || !statusIconSlot.getDeclaringClass().isInstance(view)) return false;
        try { return "airplane".equals(statusIconSlot.invoke(view)); }
        catch (ReflectiveOperationException ignored) { return false; }
    }

    private boolean updateBattery(Intent intent) {
        if (intent == null || !Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) return false;
        int rawLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int next = scale > 0 && rawLevel >= 0 && rawLevel <= scale ? Math.round(100f * rawLevel / scale) : -1;
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        int source = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        boolean plugged = source != 0;
        if (!plugged && status == BatteryManager.BATTERY_STATUS_FULL)
            status = BatteryManager.BATTERY_STATUS_DISCHARGING;
        // HyperOS can set mQuickCharging for standard 5 V / 1.5 A USB power.
        int microamps = intent.getIntExtra("max_charging_current", -1);
        int microvolts = intent.getIntExtra("max_charging_voltage", -1);
        boolean fastChargePower = plugged && status == BatteryManager.BATTERY_STATUS_CHARGING
                && allowsFastCharge(source, microamps, microvolts);
        if (next == batteryLevel && status == batteryStatus && capsulePowerAllowsFastCharge == fastChargePower)
            return false;
        batteryLevel = next;
        batteryStatus = status;
        capsulePowerAllowsFastCharge = fastChargePower;
        return true;
    }

    static boolean allowsFastCharge(int source, int microamps, int microvolts) {
        // Some Xiaomi wireless receivers report zero limits even after SystemUI confirms fast charging.
        if (microamps <= 0 || microvolts <= 0) return source == BatteryManager.BATTERY_PLUGGED_WIRELESS;
        boolean wired = (source & (BatteryManager.BATTERY_PLUGGED_AC | BatteryManager.BATTERY_PLUGGED_USB)) != 0;
        return Appearance.aboveChargeFloor(Build.DEVICE, wired, microamps, microvolts);
    }

    private View batteryMeter(View iconGroup) {
        View host = SystemBarAppearance.statusBar(iconGroup);
        if (host == null) return null;
        View battery = bar.child(host, "battery");
        if (battery != null && AppearanceSupport.BATTERY.equals(battery.getClass().getName())) return battery;
        battery = bar.child(host, "battery_meter_view");
        return battery != null && AppearanceSupport.BATTERY.equals(battery.getClass().getName()) ? battery : null;
    }

    private int batteryColor(View battery) {
        if (batteryTint != null) {
            try {
                int tint = batteryTint.getInt(battery);
                if (Color.alpha(tint) > 0) return tint;
            } catch (IllegalAccessException ignored) { }
        }
        return Color.WHITE;
    }

    private boolean quickCharging(View battery) {
        if (batteryStatus != BatteryManager.BATTERY_STATUS_CHARGING || batteryQuickCharging == null) return false;
        try { return batteryQuickCharging.getBoolean(battery); }
        catch (IllegalAccessException ignored) { return false; }
    }

    private void captureSignalLevels() throws Exception {
        int mobileId = hooks.systemUiId("mobile_signal"), wifiId = hooks.systemUiId("wifi_signal");
        int typeId = hooks.systemUiId("mobile_type"), singleTypeId = hooks.systemUiId("mobile_type_single");
        int specialTypeId = hooks.systemUiId("mobile_special_5G");
        if (mobileId == 0) throw new NoSuchFieldException("mobile_signal");
        Method setImageResource = ImageView.class.getDeclaredMethod("setImageResource", int.class);
        hooks.hook(setImageResource, chain -> {
            ImageView image = (ImageView) chain.getThisObject();
            int id = image.getId();
            boolean type = id != 0 && (id == typeId || id == singleTypeId || id == specialTypeId);
            if (!type && id != mobileId && (wifiId == 0 || id != wifiId)) return chain.proceed();
            Object result = chain.proceed();
            int resource = (Integer) chain.getArg(0);
            if (type) {
                String generation = resourceNetworkType(image, resource);
                if (generation == null) networkTypes.remove(image);
                else networkTypes.put(image, generation);
                return result;
            }
            boolean wifi = id == wifiId;
            if (resource == 0) imageSamples.remove(image);
            else imageSamples.put(image, resourceSamples.computeIfAbsent(resource, key -> Sample.read(image, key, wifi)));
            return result;
        });
    }

    private static String resourceNetworkType(ImageView image, int resource) {
        if (resource == 0) return null;
        try {
            String name = image.getResources().getResourceEntryName(resource);
            if ((name.startsWith("ic_5g_") && name.contains("_mobiledata")) || name.startsWith("signal_5g_on"))
                return "5G";
            if ((name.startsWith("ic_4g_") || name.startsWith("ic_lte_"))
                    && name.contains("_mobiledata")) return "4G";
        } catch (Resources.NotFoundException ignored) { }
        return null;
    }

    private String networkType(View mobile) {
        if (mobile == null) return null;
        for (String id : MOBILE_TYPE_IDS) {
            View type = bar.child(mobile, id);
            if (type == null || !type.isShown()) continue;
            if (type instanceof ImageView) {
                ImageView image = (ImageView) type;
                String generation = image.getDrawable() == null ? null : networkTypes.get(image);
                if (generation != null) return generation;
            }
            CharSequence label = type instanceof TextView ? ((TextView) type).getText() : type.getContentDescription();
            if (label == null) continue;
            String text = label.toString().trim().toUpperCase(java.util.Locale.ROOT);
            if (text.startsWith("5G")) return "5G";
            if (text.startsWith("4G") || text.startsWith("LTE")) return "4G";
        }
        return null;
    }

    private int networkGeneration(View mobile, int subId) {
        String nativeType = networkType(mobile);
        if (nativeType != null) return nativeType.charAt(0) - '0';
        if (!SubscriptionManager.isValidSubscriptionId(subId)) return 0;
        refreshNetworkCache();
        int cached = measuredGenerations.get(subId, -1);
        if (cached >= 0) return cached;
        int generation = 0;
        TelephonyManager subscription = subscriptionTelephony(subId);
        if (subscription != null) {
            try { generation = radioGeneration(subscription.getDataNetworkType()); }
            catch (RuntimeException ignored) { }
            if (generation == 0) generation = registeredGeneration(subscription);
            if (generation == 0) {
                try { generation = radioGeneration(subscription.getVoiceNetworkType()); }
                catch (RuntimeException ignored) { }
            }
        }
        measuredGenerations.put(subId, generation);
        return generation;
    }

    private void refreshNetworkCache() {
        long now = SystemClock.elapsedRealtime();
        if (networkReadAt >= 0 && now - networkReadAt < 1_500) return;
        networkReadAt = now;
        measuredGenerations.clear();
        measuredSignalLevels.clear();
        activeCapsuleSubscriptions = null;
    }

    private int[] capsuleSubscriptions() {
        refreshNetworkCache();
        if (activeCapsuleSubscriptions != null) return activeCapsuleSubscriptions;
        List<SubscriptionInfo> subscriptions = Collections.emptyList();
        try {
            SubscriptionManager manager = hooks.context().getSystemService(SubscriptionManager.class);
            if (manager != null) {
                List<SubscriptionInfo> active = manager.getActiveSubscriptionInfoList();
                if (active != null) subscriptions = active;
            }
        } catch (RuntimeException ignored) { }
        activeCapsuleSubscriptions = new int[subscriptions.size()];
        for (int i = 0; i < subscriptions.size(); i++)
            activeCapsuleSubscriptions[i] = subscriptions.get(i).getSubscriptionId();
        return activeCapsuleSubscriptions;
    }

    private TelephonyManager subscriptionTelephony(int subId) {
        try {
            TelephonyManager manager = hooks.context().getSystemService(TelephonyManager.class);
            return manager == null ? null : manager.createForSubscriptionId(subId);
        } catch (RuntimeException ignored) { return null; }
    }

    @SuppressWarnings("deprecation")
    private static int registeredGeneration(TelephonyManager subscription) {
        if (Build.VERSION.SDK_INT < 30) return 0;
        try {
            ServiceState state = subscription.getServiceState();
            if (state == null) return 0;
            int voice = 0;
            for (NetworkRegistrationInfo registration : state.getNetworkRegistrationInfoList()) {
                if (registration.getTransportType() != AccessNetworkConstants.TRANSPORT_TYPE_WWAN
                        || !registration.isRegistered()) continue;
                int generation = radioGeneration(registration.getAccessNetworkTechnology());
                if (generation == 0) continue;
                if ((registration.getDomain() & NetworkRegistrationInfo.DOMAIN_PS) != 0) return generation;
                voice = generation;
            }
            return voice;
        } catch (RuntimeException ignored) { }
        return 0;
    }

    private static int radioGeneration(int type) {
        switch (type) {
            case TelephonyManager.NETWORK_TYPE_NR: return 5;
            case TelephonyManager.NETWORK_TYPE_LTE: return 4;
            case TelephonyManager.NETWORK_TYPE_UMTS:
            case TelephonyManager.NETWORK_TYPE_EVDO_0:
            case TelephonyManager.NETWORK_TYPE_EVDO_A:
            case TelephonyManager.NETWORK_TYPE_EVDO_B:
            case TelephonyManager.NETWORK_TYPE_HSDPA:
            case TelephonyManager.NETWORK_TYPE_HSUPA:
            case TelephonyManager.NETWORK_TYPE_HSPA:
            case TelephonyManager.NETWORK_TYPE_HSPAP:
            case TelephonyManager.NETWORK_TYPE_EHRPD:
            case TelephonyManager.NETWORK_TYPE_TD_SCDMA: return 3;
            case TelephonyManager.NETWORK_TYPE_GPRS:
            case TelephonyManager.NETWORK_TYPE_EDGE:
            case TelephonyManager.NETWORK_TYPE_CDMA:
            case TelephonyManager.NETWORK_TYPE_1xRTT:
            case TelephonyManager.NETWORK_TYPE_GSM:
            case TelephonyManager.NETWORK_TYPE_IDEN: return 2;
            default: return 0;
        }
    }

    private int capsuleSignalLevel(int subId, int iconLevel) {
        if (!SubscriptionManager.isValidSubscriptionId(subId)) return -1;
        if (iconLevel >= 0) return iconLevel;
        refreshNetworkCache();
        int level = measuredSignalLevels.get(subId, -1);
        if (level >= 0) return level;
        level = 0;
        try {
            TelephonyManager subscription = subscriptionTelephony(subId);
            SignalStrength strength = subscription == null ? null : subscription.getSignalStrength();
            if (strength != null) level = strength.getLevel();
        } catch (RuntimeException ignored) { }
        measuredSignalLevels.put(subId, level);
        return level;
    }

    private boolean showsVolte(View mobile) {
        int setting = hooks.value(MOBILE_HD);
        if (mobile == null || setting == 1 || setting == 3) return false;
        for (String id : new String[]{"mobile_volte", "mobile_speech_hd"}) {
            View icon = bar.child(mobile, id);
            if (icon instanceof ImageView && icon.isShown() && ((ImageView) icon).getDrawable() != null) return true;
        }
        return false;
    }

    private static final class Sample {
        static final Sample UNKNOWN = new Sample(-1, 0);
        static final Sample WIFI_UNAVAILABLE = new Sample(-2, 0);
        final int level, color;

        Sample(int level, int color) { this.level = level; this.color = color; }

        static Sample read(ImageView image, int resource, boolean wifi) {
            try {
                String name = image.getResources().getResourceEntryName(resource);
                if (wifi && (name.startsWith("stat_sys_wifi_signal_unavailable_")
                        || name.startsWith("ic_no_internet_wifi_signal_"))) return WIFI_UNAVAILABLE;
                int level = SignalGlyph.resourceLevel(name, wifi);
                if (level < 0) return UNKNOWN;
                return new Sample(level, name.contains("_darkmode") ? 0xbf000000 : 0xffffffff);
            } catch (Resources.NotFoundException ignored) { return UNKNOWN; }
        }
    }

    @SuppressWarnings("deprecation")
    private int connectedWifiLevel() {
        long now = SystemClock.elapsedRealtime();
        if (wifiReadAt >= 0 && now - wifiReadAt < 1_500) return measuredWifiLevel;
        wifiReadAt = now;
        measuredWifiLevel = -1;
        try {
            WifiManager manager = hooks.context().getSystemService(WifiManager.class);
            WifiInfo info = manager == null ? null : manager.getConnectionInfo();
            if (info != null && info.getNetworkId() >= 0 && info.getRssi() > -127)
                measuredWifiLevel = WifiManager.calculateSignalLevel(info.getRssi(), 4);
        } catch (RuntimeException ignored) { }
        return measuredWifiLevel;
    }

    private final class Icons implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        private final WeakReference<ViewGroup> group;
        private final Method subId, visible;
        private final WeakHashMap<View, Integer> hiddenViews = new WeakHashMap<>();
        private final Map<View, SignalGlyph> glyphs = new WeakHashMap<>();
        private final Map<View, Collapsed> collapsed = new WeakHashMap<>();
        private final Set<View> currentGlyphs = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Set<View> currentCollapsed = Collections.newSetFromMap(new IdentityHashMap<>());
        private WeakReference<View> duoAnchor;
        private int duoAnchorWidth;
        private final Rect drawBounds = new Rect();
        private final int[] speedLocation = new int[2], meterLocation = new int[2];

        Icons(ViewGroup group, Method subId, Method visible) {
            this.group = new WeakReference<>(group);
            this.subId = subId;
            this.visible = visible;
        }
        @Override public void onViewAttachedToWindow(View view) {
            view.getViewTreeObserver().addOnPreDrawListener(this);
        }
        @Override public void onViewDetachedFromWindow(View view) {
            if (view.getViewTreeObserver().isAlive()) view.getViewTreeObserver().removeOnPreDrawListener(this);
            duoAnchor = null;
            duoAnchorWidth = 0;
            currentGlyphs.clear();
            currentCollapsed.clear();
            restoreUnused();
            restoreHidden();
        }
        @Override public boolean onPreDraw() {
            ViewGroup view = group.get();
            if (view != null) update(view);
            return true;
        }

        void update(ViewGroup view) {
            currentGlyphs.clear();
            currentCollapsed.clear();
            if (!hooks.active() || !(hooks.custom(SIGNAL) || hooks.custom(MOBILE_TYPE)
                    || hooks.custom(MOBILE_HD) || hooks.custom(MOBILE_ACTIVITY))) {
                duoAnchor = null;
                duoAnchorWidth = 0;
                restoreUnused();
                restoreHidden();
                return;
            }
            boolean duo = duoSelected();
            boolean capsule = hooks.value(SIGNAL) == Appearance.DUO_CAPSULE_SIGNAL_STYLE;
            // Hidden bars can become visible again during the control center handoff.
            // Keep the signal layout until the bar can supply visible icon samples again.
            if (hooks.custom(SIGNAL) && !view.isShown()) return;
            View primary = null, secondary = null, wifi = null;
            int primaryId = -1, secondaryId = -1, count = 0;
            for (int index = 0; index < view.getChildCount(); index++) {
                View icon = view.getChildAt(index);
                String owner = icon.getClass().getName();
                if (WIFI.equals(owner)) {
                    if (!duo && hooks.custom(MOBILE_ACTIVITY)) hide(icon, WIFI_ACTIVITY_IDS);
                    if (icon.isShown()) wifi = icon;
                    continue;
                }
                if (!MOBILE.equals(owner)) continue;
                if (hooks.custom(MOBILE_TYPE)) hide(icon, MOBILE_TYPE_IDS);
                if (!duo) {
                    int hd = hooks.value(MOBILE_HD);
                    if (hd == 1 || hd == 3) hide(icon, "mobile_speech_hd", "mobile_volte", "mobile_volte_no_service");
                    if (hd == 2 || hd == 3) hide(icon, "mobile_vowifi");
                    if (hooks.custom(MOBILE_ACTIVITY)) hide(icon, "mobile_left_mobile_inout", "mobile_in", "mobile_out");
                }
                if (!hooks.custom(SIGNAL)) continue;
                try {
                    if (!Boolean.TRUE.equals(visible.invoke(icon))) continue;
                    int id = (Integer) subId.invoke(icon);
                    if (!SubscriptionManager.isValidSubscriptionId(id)) continue;
                    if (count == 0) { primary = icon; primaryId = id; }
                    else if (id == primaryId || id == secondaryId) continue;
                    else if (count == 1) { secondary = icon; secondaryId = id; }
                    count++;
                } catch (ReflectiveOperationException | RuntimeException ignored) { }
            }
            if (capsule && !airplaneMode) {
                int[] active = capsuleSubscriptions();
                if (active.length > 0) {
                    int mainId = active[0], otherId = active.length > 1 ? active[1] : -1;
                    View main = mainId == primaryId ? primary : mainId == secondaryId ? secondary : null;
                    secondary = otherId < 0 ? null : otherId == primaryId ? primary : otherId == secondaryId ? secondary : null;
                    primary = main;
                    primaryId = mainId;
                    secondaryId = otherId;
                    count = active.length;
                }
            }
            if (count == 2 && secondaryId == SubscriptionManager.getDefaultDataSubscriptionId()) {
                View swap = primary; primary = secondary; secondary = swap;
                int swapId = primaryId; primaryId = secondaryId; secondaryId = swapId;
            }
            ImageView first = image(primary, "mobile_signal");
            int firstLevel = sample(first).level, secondLevel = sample(image(secondary, "mobile_signal")).level;
            View nextDuoAnchor = null;
            if (duo && count <= 2) {
                boolean bold = hooks.custom(SIGNAL_BOLD);
                SignalGlyph.Style style;
                if (capsule)
                    style = bold ? SignalGlyph.Style.CAPSULE_THICK : SignalGlyph.Style.CAPSULE;
                else
                    style = bold ? SignalGlyph.Style.DUO_THICK : SignalGlyph.Style.DUO;
                boolean hideGeneration = hooks.custom(MOBILE_TYPE);
                int main = hideGeneration || (capsule && airplaneMode) ? 0 : networkGeneration(primary, primaryId);
                int other = hideGeneration || (capsule && airplaneMode) ? 0 : networkGeneration(secondary, secondaryId);
                String label = mobileBadge(style, primary, primaryId, main, hideGeneration);
                String secondaryLabel = mobileBadge(style, secondary, secondaryId, other, hideGeneration);
                if (capsule && !airplaneMode) {
                    firstLevel = capsuleSignalLevel(primaryId, firstLevel);
                    secondLevel = capsuleSignalLevel(secondaryId, secondLevel);
                } else if (secondary != null) secondLevel = Math.max(0, secondLevel);
                nextDuoAnchor = applyDuo(view, primary, wifi, first, firstLevel, secondLevel, style, label, secondaryLabel);
            } else if (!duo && count == 2) {
                applyMobileStyle(primary, secondary, first, firstLevel, secondLevel);
            }
            boolean anchorChanged = nextDuoAnchor != null && (duoAnchor == null || duoAnchor.get() != nextDuoAnchor);
            int nextWidth = nextDuoAnchor == null ? 0 : nextDuoAnchor.getWidth();
            boolean anchorWidthChanged = nextWidth != duoAnchorWidth;
            duoAnchorWidth = nextWidth;
            if (nextDuoAnchor == null) duoAnchor = null;
            else if (anchorChanged) duoAnchor = new WeakReference<>(nextDuoAnchor);
            restoreUnused();
            // A new transition bar may have been positioned before its first pre-draw.
            if (nextDuoAnchor != null && (anchorChanged || anchorWidthChanged)) refreshDuoTransition(nextDuoAnchor);
            currentGlyphs.clear();
            currentCollapsed.clear();
        }

        private String mobileBadge(SignalGlyph.Style style, View mobile, int subId, int generation,
                                   boolean hideGeneration) {
            String label = Appearance.signalBadge(generation, showsVolte(mobile));
            return label == null && style.capsule() && SubscriptionManager.isValidSubscriptionId(subId)
                    && !hideGeneration ? "–" : label;
        }

        private View applyDuo(ViewGroup container, View primary, View wifi, ImageView first,
                              int firstLevel, int secondLevel, SignalGlyph.Style style, String label, String secondaryLabel) {
            View battery = batteryMeter(container);
            if (batteryLevel < 0 || !canCollapse(battery)) return null;

            ImageView wifiImage = image(wifi == null ? container : wifi, "wifi_signal");
            int level = sample(wifiImage).level;
            if ((style.capsule() && level < 0) || (wifiImage != null && level == Sample.UNKNOWN.level))
                level = connectedWifiLevel();
            int wifiLevel = Math.max(0, level + 1);
            // The capsule must stay on screen even when airplane mode removes the network views.
            View target = battery;
            boolean keepBattery = style.capsule() || (duoAnchor != null && duoAnchor.get() == battery);
            if (!keepBattery || !canDrawGlyph(battery)) {
                if (canDrawGlyph(wifiImage)) target = wifiImage;
                else if (canDrawGlyph(first)) target = first;
            }
            int color = sample(first).color;
            if (color == 0 || target == battery) color = batteryColor(battery);
            boolean capsuleFlight = style.capsule() && airplaneMode;
            boolean fast = (!style.capsule() || capsulePowerAllowsFastCharge) && quickCharging(battery);
            if (!showGlyph(target, style, firstLevel, secondLevel, wifiLevel,
                    batteryLevel, batteryStatus, color, label, fast,
                    secondaryLabel, capsuleFlight)) return null;
            if (style.capsule() && !capsuleFlight && hooks.value(CLOCK_POSITION) == Appearance.CLOCK_STATUS_END) {
                View phone = SystemBarAppearance.phoneBar(target);
                if (phone != null) collapse(bar.child(phone, "clock"));
            }

            for (int i = 0; i < container.getChildCount(); i++) {
                View icon = container.getChildAt(i);
                String owner = icon.getClass().getName();
                if (MOBILE.equals(owner)) {
                    if (target == first && icon == primary) collapseSiblings(first, primary);
                    else collapse(icon);
                } else if (WIFI.equals(owner) && target != wifiImage) {
                    collapse(icon);
                } else if (capsuleFlight && isAirplaneIcon(icon)) {
                    collapse(icon);
                }
            }
            if (target == battery && battery instanceof ViewGroup) {
                ViewGroup meter = (ViewGroup) battery;
                // Keyguard derives the meter's width from its children when the radio icons disappear.
                for (int i = 0; i < meter.getChildCount(); i++) suppress(meter.getChildAt(i), !style.capsule());
            } else {
                collapse(battery);
            }
            if (target == wifiImage) {
                View wifiRoot = wifi != null ? wifi : (View) wifiImage.getParent();
                collapse(bar.child(wifiRoot, "wifi_standard"));
                for (String id : WIFI_ACTIVITY_IDS) collapse(bar.child(wifiRoot, id));
            }
            duoHit.run();
            return target;
        }

        private void collapseSiblings(View anchor, View root) {
            for (View child = anchor; child != root && child.getParent() instanceof ViewGroup;) {
                ViewGroup parent = (ViewGroup) child.getParent();
                for (int i = 0; i < parent.getChildCount(); i++) {
                    View sibling = parent.getChildAt(i);
                    if (sibling != child) collapse(sibling);
                }
                child = parent;
            }
        }

        private void applyMobileStyle(View primary, View secondary, ImageView first,
                                      int firstLevel, int secondLevel) {
            if (hooks.value(SIGNAL) != Appearance.SPLIT_SIGNAL_STYLE) return;
            if (primary == null || !canCollapse(secondary) || firstLevel < 0 || secondLevel < 0) return;
            SignalGlyph.Style style = hooks.custom(SIGNAL_BOLD) ? SignalGlyph.Style.SPLIT_THICK : SignalGlyph.Style.SPLIT_THIN;
            if (showGlyph(first, style, firstLevel, secondLevel, -1, -1,
                    BatteryManager.BATTERY_STATUS_UNKNOWN, sample(first).color, null, false, null, false)) {
                collapse(secondary);
                dualHit.run();
            }
        }

        private ImageView image(View root, String id) {
            if (root == null) return null;
            View child = bar.child(root, id);
            return child instanceof ImageView && child.isShown() ? (ImageView) child : null;
        }

        private Sample sample(ImageView image) {
            if (image == null || image.getDrawable() == null) return Sample.UNKNOWN;
            Sample sample = imageSamples.get(image);
            return sample == null ? Sample.UNKNOWN : sample;
        }

        private boolean canDrawGlyph(View anchor) {
            return anchor != null && anchor.isShown() && anchor.getWidth() >= 8 && anchor.getHeight() >= 8;
        }

        private int speedClearance(View anchor) {
            View speed = null;
            ViewGroup row = group.get();
            if (row == null) return 0;
            for (int i = 0; i < row.getChildCount(); i++) {
                View child = row.getChildAt(i);
                if (AppearanceSupport.SPEED.equals(child.getClass().getName()) && child.isShown()) {
                    speed = child;
                    break;
                }
            }
            if (speed == null) {
                View host = SystemBarAppearance.statusBar(anchor);
                if (host == null) return 0;
                View number = bar.child(host, "network_speed_number");
                if (number == null || !number.isShown()) return 0;
                speed = number;
            }
            if (speed.getWidth() <= 0 || speed.getAlpha() == 0f) return 0;
            speed.getLocationOnScreen(speedLocation);
            anchor.getLocationOnScreen(meterLocation);
            if (speedLocation[1] >= meterLocation[1] + anchor.getHeight()
                    || speedLocation[1] + speed.getHeight() <= meterLocation[1]) return 0;
            int distance = meterLocation[0] - (speedLocation[0] + speed.getWidth());
            int clearance = Math.round(dp(anchor, 3));
            // Compare with the slot's edge, which moves together with the speed text on relayout.
            return distance >= -clearance && distance < dp(anchor, 6) ? clearance : 0;
        }

        private boolean showGlyph(View anchor, SignalGlyph.Style style, int first, int second,
                                  int wifi, int battery, int batteryStatus, int fallbackColor, String networkType,
                                  boolean quickCharging, String secondaryNetworkType, boolean airplaneMode) {
            if (!canDrawGlyph(anchor)) return false;
            SignalGlyph glyph = glyphs.get(anchor);
            if (glyph == null) {
                glyph = new SignalGlyph();
                glyphs.put(anchor, glyph);
                View host = SystemBarAppearance.statusBar(anchor);
                if (host != null && SystemBarAppearance.keyguardBar(host)) keyguardGlyphHit.run();
                else if (host != null && AppearanceSupport.CONTROL_CENTER_TRANSITION_BAR.equals(host.getClass().getName()))
                    controlCenterTransitionGlyphHit.run();
                else if (host != null && SystemBarAppearance.controlCenterBar(host)) controlCenterGlyphHit.run();
            }
            int color = fallbackColor;
            ColorFilter filter = null;
            if (anchor instanceof ImageView) {
                ImageView image = (ImageView) anchor;
                int alpha = image.getImageAlpha();
                if (alpha != 0) {
                    glyph.originalImageAlpha = alpha;
                    image.setImageAlpha(0);
                }
                int nativeColor = sample(image).color;
                if (nativeColor != 0) color = nativeColor;
                ColorStateList tint = image.getImageTintList();
                if (tint != null) color = tint.getColorForState(image.getDrawableState(), tint.getDefaultColor());
                filter = image.getColorFilter();
            }
            int duoWidth = style.capsule() ? capsuleSlot(anchor, anchor.getHeight()) : Math.round(dp(anchor, 24));
            int leftInset = 0;
            // A zero-width battery slot can move the capsule onto the mobile or Wi-Fi image.
            // Reserve the speed gap on whichever view is actually drawing it.
            if (style.capsule()) {
                leftInset = speedClearance(anchor);
                Integer previous = capsuleLeftInsets.put(anchor, leftInset);
                if (previous == null || previous != leftInset) anchor.requestLayout();
            } else if (capsuleLeftInsets.remove(anchor) != null) {
                anchor.requestLayout();
            }
            int badgeSpace = style.capsule() || (networkType == null && secondaryNetworkType == null)
                    ? 0 : Math.round(dp(anchor, 6));
            if (style.combined()) setGlyphWidth(anchor, glyph, duoWidth + badgeSpace + leftInset);
            int inset = Math.min(leftInset, Math.max(0, anchor.getWidth() - duoWidth));
            drawBounds.set(inset, 0, anchor.getWidth(), anchor.getHeight());
            View overlay = anchor;
            if (style.capsule() && AppearanceSupport.BATTERY.equals(anchor.getClass().getName())
                    && SystemBarAppearance.phoneBar(anchor) != null && anchor.getParent() instanceof ViewGroup) {
                // Keep the native meter for layout; its blur can persist after rotation and affect its own overlay.
                overlay = (ViewGroup) anchor.getParent();
                drawBounds.offset(Math.round(anchor.getX()) - overlay.getScrollX(),
                        Math.round(anchor.getY()) - overlay.getScrollY());
                suppress(anchor, false);
                color = (color & 0x00ffffff) | (Math.round(Color.alpha(color) * anchor.getAlpha()) << 24);
            }
            glyph.moveToOverlay(overlay);
            glyph.update(style, first, second, wifi, battery, batteryStatus, color, filter, drawBounds,
                    style.capsule() ? 100 : hooks.value(SIGNAL_SIZE), dp(anchor, hooks.value(SIGNAL_GAP)),
                    style.capsule() ? 0 : dp(anchor, hooks.value(SIGNAL_Y)), networkType, duoWidth, badgeSpace, quickCharging,
                    secondaryNetworkType, airplaneMode, style.capsule() ? hooks.value(CAPSULE_TEXT_SCALE) : 100,
                    style.capsule() && !airplaneMode && hooks.value(CLOCK_POSITION) == Appearance.CLOCK_STATUS_END
                            ? capsuleTime() : null, style.capsule() ? bar.statusClockTypeface() : null);
            currentGlyphs.add(anchor);
            return true;
        }

        private void setGlyphWidth(View image, SignalGlyph glyph, int desired) {
            ViewGroup.LayoutParams params = image.getLayoutParams();
            if (params == null) return;
            if (desired == 0) {
                if (glyph.originalViewWidth != Integer.MIN_VALUE && params.width == glyph.appliedViewWidth) {
                    params.width = glyph.originalViewWidth;
                    image.setLayoutParams(params);
                }
                glyph.originalViewWidth = Integer.MIN_VALUE;
                return;
            }
            boolean exact = !(image instanceof ImageView);
            int current = params.width > 0 || exact ? params.width : image.getWidth();
            if (glyph.originalViewWidth == Integer.MIN_VALUE || params.width != glyph.appliedViewWidth) {
                if (exact ? current == desired : current >= desired) return;
                glyph.originalViewWidth = params.width;
            } else {
                if (!exact) desired = Math.max(desired, glyph.originalViewWidth);
                if (current == desired) return;
            }
            glyph.appliedViewWidth = desired;
            params.width = desired;
            image.setLayoutParams(params);
        }

        private boolean canCollapse(View view) { return view != null && view.getLayoutParams() != null; }

        private void collapse(View view) { suppress(view, true); }

        private void suppress(View view, boolean shrink) {
            if (!canCollapse(view)) return;
            currentCollapsed.add(view);
            Collapsed state = collapsed.get(view);
            if (state == null) {
                state = new Collapsed(view.getLayoutParams().width, view.getClipBounds());
                collapsed.put(view, state);
                view.setClipBounds(new Rect());
            }
            if (!shrink && state.shrink) restoreCollapsedWidth(view, state);
            state.shrink = shrink;
            if (shrink) applyCollapsedWidth(view, state);
        }

        private void reapplyCollapsedWidths() {
            // A screen change can replace layout params while these icons are still clipped.
            // Remove their restored widths before SystemUI measures the visible row.
            for (Map.Entry<View, Collapsed> entry : collapsed.entrySet()) {
                View view = entry.getKey();
                if (entry.getValue().shrink && view != null && view.isAttachedToWindow())
                    applyCollapsedWidth(view, entry.getValue());
            }
        }

        private void applyCollapsedWidth(View view, Collapsed state) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params == null || params.width == 0) return;
            state.width = params.width;
            params.width = 0;
            view.setLayoutParams(params);
        }

        private void restoreCollapsedWidth(View view, Collapsed state) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params != null && params.width == 0 && state.width != 0) {
                params.width = state.width;
                view.setLayoutParams(params);
            }
        }

        private void restoreUnused() {
            glyphs.entrySet().removeIf(entry -> {
                View image = entry.getKey();
                if (currentGlyphs.contains(image)) return false;
                entry.getValue().moveToOverlay(null);
                if (image != null) {
                    if (capsuleLeftInsets.remove(image) != null) image.requestLayout();
                    setGlyphWidth(image, entry.getValue(), 0);
                    if (image instanceof ImageView && ((ImageView) image).getImageAlpha() == 0)
                        ((ImageView) image).setImageAlpha(entry.getValue().originalImageAlpha);
                }
                return true;
            });
            collapsed.entrySet().removeIf(entry -> {
                View view = entry.getKey();
                if (currentCollapsed.contains(view)) return false;
                if (view != null) {
                    Collapsed state = entry.getValue();
                    view.setClipBounds(state.clip);
                    if (state.shrink) restoreCollapsedWidth(view, state);
                }
                return true;
            });
        }
        private void hide(View root, String... ids) {
            for (String id : ids) {
                View view = bar.child(root, id);
                if (view == null || view.getVisibility() == View.GONE) continue;
                hiddenViews.put(view, view.getVisibility());
                view.setVisibility(View.GONE);
                visibilityHit.run();
            }
        }
        private void restoreHidden() {
            for (java.util.Map.Entry<View, Integer> entry : hiddenViews.entrySet()) {
                View view = entry.getKey();
                if (view != null && view.getVisibility() == View.GONE) view.setVisibility(entry.getValue());
            }
            hiddenViews.clear();
        }
    }

    private static final class Collapsed {
        int width;
        boolean shrink;
        final Rect clip;
        Collapsed(int width, Rect clip) { this.width = width; this.clip = clip; }
    }
}
