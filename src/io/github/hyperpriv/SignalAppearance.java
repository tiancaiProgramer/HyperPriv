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
import android.os.SystemClock;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.util.SparseIntArray;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.IdentityHashMap;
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
    private final Map<Integer, Sample> resourceSamples = new ConcurrentHashMap<>();
    private final Map<ImageView, Sample> imageSamples = Collections.synchronizedMap(new WeakHashMap<>());
    private final Map<ImageView, String> networkTypes = Collections.synchronizedMap(new WeakHashMap<>());
    private final SparseIntArray measuredGenerations = new SparseIntArray();
    private long networkReadAt = -1;
    private final Runnable dualHit, duoHit, visibilityHit, spacingHit, orderHit;
    private final Runnable keyguardGlyphHit, controlCenterGlyphHit, controlCenterTransitionGlyphHit;
    private long wifiReadAt = -1;
    private int measuredWifiLevel = -1;
    private Field batteryTint, batteryQuickCharging;
    private Method reapplyDuoExpansion;
    private WeakReference<Object> duoExpansionCallback;
    private int duoExpansionDisplay = -1;
    private int batteryLevel = -1;
    private boolean batteryCharging;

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
        Executable constructor = hooks.method(SLOTS, "<init>", "V", "[Ljava/lang/String;");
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

    private void installDuoTransition() throws Exception {
        String owner = "com.android.systemui.controlcenter.shade.ControlCenterHeaderExpandController";
        String callback = owner + "$controlCenterCallback$1";
        Executable expansion = hooks.method(callback, "onExpansionChanged", "V", "F");
        Class<?> controller = hooks.method(owner, "updateLocation", "V").getDeclaringClass();
        Class<?> header = Class.forName("com.android.systemui.controlcenter.shade.CombinedHeaderController",
                false, controller.getClassLoader());
        Field outer = hooks.field(callback, "this$0", controller);
        Field phoneIcons = hooks.field(owner, "realStatusIcons", View.class);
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
                    : duoAnchor((View) phoneIcons.get(receiver));
            if (closed == null || !onDisplay(closed, displayId))
                return chain.proceed();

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

    private static float centerX(View image, int[] location) {
        image.getLocationOnScreen(location);
        return location[0] + image.getWidth() / 2f;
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

    private boolean updateBattery(Intent intent) {
        if (intent == null || !Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) return false;
        int rawLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int next = scale > 0 && rawLevel >= 0 && rawLevel <= scale ? Math.round(100f * rawLevel / scale) : -1;
        boolean charging = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
                == BatteryManager.BATTERY_STATUS_CHARGING;
        if (next == batteryLevel && charging == batteryCharging) return false;
        batteryLevel = next;
        batteryCharging = charging;
        return true;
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
        if (!batteryCharging || batteryQuickCharging == null) return false;
        try { return batteryQuickCharging.getBoolean(battery); }
        catch (IllegalAccessException ignored) { return false; }
    }

    private void captureSignalLevels() throws Exception {
        int mobileId = hooks.systemUiId("mobile_signal"), wifiId = hooks.systemUiId("wifi_signal");
        int typeId = hooks.systemUiId("mobile_type"), specialTypeId = hooks.systemUiId("mobile_special_5G");
        if (mobileId == 0) throw new NoSuchFieldException("mobile_signal");
        Method setImageResource = ImageView.class.getDeclaredMethod("setImageResource", int.class);
        hooks.hook(setImageResource, chain -> {
            ImageView image = (ImageView) chain.getThisObject();
            int id = image.getId();
            boolean type = id != 0 && (id == typeId || id == specialTypeId);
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
        long now = SystemClock.elapsedRealtime();
        if (networkReadAt < 0 || now - networkReadAt >= 1_500) {
            measuredGenerations.clear();
            networkReadAt = now;
        }
        int cached = measuredGenerations.get(subId, -1);
        if (cached >= 0) return cached;
        int generation = 0;
        try {
            TelephonyManager manager = hooks.context().getSystemService(TelephonyManager.class);
            if (manager != null) {
                TelephonyManager subscription = manager.createForSubscriptionId(subId);
                int type = subscription.getDataNetworkType();
                if (type == TelephonyManager.NETWORK_TYPE_UNKNOWN) type = subscription.getVoiceNetworkType();
                if (type == TelephonyManager.NETWORK_TYPE_NR) generation = 5;
                else if (type == TelephonyManager.NETWORK_TYPE_LTE) generation = 4;
            }
        } catch (RuntimeException ignored) { }
        measuredGenerations.put(subId, generation);
        return generation;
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
            if (count == 2 && secondaryId == SubscriptionManager.getDefaultDataSubscriptionId()) {
                View swap = primary; primary = secondary; secondary = swap;
                int swapId = primaryId; primaryId = secondaryId; secondaryId = swapId;
            }
            ImageView first = image(primary, "mobile_signal");
            int firstLevel = sample(first).level, secondLevel = sample(image(secondary, "mobile_signal")).level;
            View nextDuoAnchor = null;
            if (duo && count <= 2) {
                int mode = hooks.value(SIGNAL);
                boolean bold = hooks.custom(SIGNAL_BOLD);
                SignalGlyph.Style style;
                if (mode == Appearance.DUO_CAPSULE_SIGNAL_STYLE)
                    style = bold ? SignalGlyph.Style.CAPSULE_THICK : SignalGlyph.Style.CAPSULE;
                else
                    style = bold ? SignalGlyph.Style.DUO_THICK : SignalGlyph.Style.DUO;
                boolean hideGeneration = hooks.custom(MOBILE_TYPE);
                int main = hideGeneration ? 0 : networkGeneration(primary, primaryId);
                int other = hideGeneration ? 0 : networkGeneration(secondary, secondaryId);
                String label = Appearance.signalBadge(main, showsVolte(primary));
                String secondaryLabel = Appearance.signalBadge(other, showsVolte(secondary));
                if (secondary != null) secondLevel = Math.max(0, secondLevel);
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

        private View applyDuo(ViewGroup container, View primary, View wifi, ImageView first,
                              int firstLevel, int secondLevel, SignalGlyph.Style style, String label, String secondaryLabel) {
            View battery = batteryMeter(container);
            if (batteryLevel < 0 || !canCollapse(battery)) return null;

            ImageView wifiImage = image(wifi == null ? container : wifi, "wifi_signal");
            int wifiLevel = 0;
            if (wifiImage != null) {
                int level = sample(wifiImage).level;
                if (level == Sample.UNKNOWN.level) level = connectedWifiLevel();
                wifiLevel = Math.max(0, level + 1);
            }
            // Keep a battery anchor selected during startup until it leaves this surface.
            View target = battery;
            if (duoAnchor == null || duoAnchor.get() != battery || !canDrawGlyph(battery)) {
                if (canDrawGlyph(wifiImage)) target = wifiImage;
                else if (canDrawGlyph(first)) target = first;
            }
            int color = sample(first).color;
            if (color == 0 || target == battery) color = batteryColor(battery);
            View speed = style.capsule() ? bar.capsuleSpeedSource(container) : null;
            if (!canCollapse(speed)) speed = null;
            if (!showGlyph(target, style, firstLevel, secondLevel, wifiLevel,
                    batteryLevel, batteryCharging, color, label, quickCharging(battery),
                    secondaryLabel, bar.capsuleSpeed(speed))) return null;
            collapse(speed);

            for (int i = 0; i < container.getChildCount(); i++) {
                View icon = container.getChildAt(i);
                String owner = icon.getClass().getName();
                if (MOBILE.equals(owner)) {
                    if (target == first && icon == primary) collapseSiblings(first, primary);
                    else collapse(icon);
                } else if (WIFI.equals(owner) && target != wifiImage) {
                    collapse(icon);
                }
            }
            if (target == battery && battery instanceof ViewGroup) {
                ViewGroup meter = (ViewGroup) battery;
                for (int i = 0; i < meter.getChildCount(); i++) collapse(meter.getChildAt(i));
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
                    false, sample(first).color, null, false, null, null)) {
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

        private boolean showGlyph(View anchor, SignalGlyph.Style style, int first, int second,
                                  int wifi, int battery, boolean charging, int fallbackColor, String networkType,
                                  boolean quickCharging, String secondaryNetworkType, CapsuleSpeed capsuleSpeed) {
            if (!canDrawGlyph(anchor)) return false;
            SignalGlyph glyph = glyphs.get(anchor);
            if (glyph == null) {
                glyph = new SignalGlyph();
                glyphs.put(anchor, glyph);
                anchor.getOverlay().add(glyph);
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
            int duoWidth = Math.round(dp(anchor, style.capsule() ? 38 : 24));
            int badgeSpace = style.capsule() || (networkType == null && secondaryNetworkType == null)
                    ? 0 : Math.round(dp(anchor, 6));
            if (style.combined()) setGlyphWidth(anchor, glyph, duoWidth + badgeSpace);
            glyph.update(style, first, second, wifi, battery, charging, color, filter, anchor.getWidth(),
                    anchor.getHeight(), hooks.value(SIGNAL_SIZE), dp(anchor, hooks.value(SIGNAL_GAP)),
                    dp(anchor, hooks.value(SIGNAL_Y)), networkType, duoWidth, badgeSpace, quickCharging,
                    secondaryNetworkType, capsuleSpeed);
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

        private void collapse(View view) {
            if (!canCollapse(view)) return;
            currentCollapsed.add(view);
            Collapsed state = collapsed.get(view);
            if (state == null) {
                state = new Collapsed(view.getLayoutParams().width, view.getClipBounds());
                collapsed.put(view, state);
                view.setClipBounds(new Rect());
            }
            applyCollapsedWidth(view, state);
        }

        private void reapplyCollapsedWidths() {
            // A screen change can replace layout params while these icons are still clipped.
            // Remove their restored widths before SystemUI measures the visible row.
            for (Map.Entry<View, Collapsed> entry : collapsed.entrySet()) {
                View view = entry.getKey();
                if (view != null && view.isAttachedToWindow()) applyCollapsedWidth(view, entry.getValue());
            }
        }

        private void applyCollapsedWidth(View view, Collapsed state) {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params == null || params.width == 0) return;
            state.width = params.width;
            params.width = 0;
            view.setLayoutParams(params);
        }

        private void restoreUnused() {
            glyphs.entrySet().removeIf(entry -> {
                View image = entry.getKey();
                if (currentGlyphs.contains(image)) return false;
                if (image != null) {
                    setGlyphWidth(image, entry.getValue(), 0);
                    image.getOverlay().remove(entry.getValue());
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
                    ViewGroup.LayoutParams params = view.getLayoutParams();
                    if (params != null && params.width == 0) {
                        params.width = state.width;
                        view.setLayoutParams(params);
                    }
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
        final Rect clip;
        Collapsed(int width, Rect clip) { this.width = width; this.clip = clip; }
    }
}
