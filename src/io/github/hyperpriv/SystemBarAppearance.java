package io.github.hyperpriv;

import static io.github.hyperpriv.Appearance.Value.*;
import static io.github.hyperpriv.AppearanceHooks.dp;
import static io.github.hyperpriv.AppearanceSupport.*;

import android.content.Context;
import android.graphics.Typeface;
import android.os.PowerManager;
import android.view.ViewTreeObserver;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface.Chain;
import java.lang.ref.WeakReference;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.WeakHashMap;

/** Appearance of SystemUI status bars. Each slot registers independently. */
final class SystemBarAppearance {
    private static final String NOTIFICATION_CONTAINER = "notificationIcons";
    private static final String NOTIFICATION_HEADER = "com.android.systemui.qs.MiuiNotificationHeaderView";
    private final AppearanceHooks hooks;
    private final WeakHashMap<TextView, Runnable> clockTicks = new WeakHashMap<>();
    private final WeakHashMap<TextView, ClockResume> clockResumes = new WeakHashMap<>();
    private final WeakHashMap<TextView, Float> originalClockSizes = new WeakHashMap<>();
    private final WeakHashMap<View, Integer> cameraRingEdges = new WeakHashMap<>();
    private NetworkSpeedAppearance networkSpeed;
    private WeakReference<TextView> fontSource = new WeakReference<>(null);
    private Locale clockLocale;
    private boolean clock24;
    private SimpleDateFormat clockFormat;
    private final java.util.HashMap<String, Integer> ids = new java.util.HashMap<>();
    private final Runnable clockHit;

    SystemBarAppearance(AppearanceHooks hooks) {
        this.hooks = hooks;
        clockHit = hooks.firstHit("status_clock");
    }

    void install() {
        if (hooks.supports(Appearance.Value.NOTIFICATIONS)) hooks.register("notification_limit", this::notifications);
        installBattery();
        if (hooks.supports(CLOCK_POSITION)) hooks.register("status_clock", this::clock);
        if (hooks.supports(CLOCK_POSITION) && hooks.value(CLOCK_POSITION) == Appearance.CLOCK_STATUS_END)
            hooks.register("shade_clock_position", this::shadeClock);
        if (hooks.supports(START_MARGIN)) hooks.register("status_padding", this::padding);
        if (hooks.supports(SUCCESSION)) {
            hooks.register("status_speed", () -> {
                NetworkSpeedAppearance speed = new NetworkSpeedAppearance(hooks, this);
                speed.install();
                networkSpeed = speed;
            });
        }
        if (hooks.supports(SIGNAL) || hooks.custom(NETWORK_ORDER) || hooks.supports(ICON_GAP))
            hooks.register("status_signals", () -> new SignalAppearance(hooks, this).install());
    }

    private void installBattery() {
        int style = hooks.value(Appearance.Value.BATTERY);
        boolean standalone = !Appearance.combinedSignal(hooks.value(SIGNAL));
        if (standalone && style < Appearance.BATTERY_RING_STYLE
                && (style != 0 || hooks.custom(CHARGE_MARK)))
            hooks.register("status_battery", this::battery);
        if (standalone && style == Appearance.BATTERY_TOP_STYLE)
            hooks.register("top_battery_bar", this::topBatteryBar);
        boolean ring = standalone && (style == Appearance.BATTERY_RING_STYLE || style == Appearance.BATTERY_CUTOUT_STYLE);
        boolean topBar = hooks.supports(TOP_BAR_PERCENT)
                && (style == Appearance.BATTERY_TOP_STYLE || (style == 0 && hooks.hasNativeBatteryStyles()));
        if (ring || topBar)
            hooks.register("battery_rings", () -> new BatteryRings(hooks, this).install());
    }

    int id(View view, String name) {
        Integer id = ids.get(name);
        if (id == null) {
            id = view.getResources().getIdentifier(name, "id", Appearance.SYSTEM_UI);
            ids.put(name, id);
        }
        return id;
    }
    <T extends View> T child(View view, String name) {
        int id = id(view, name);
        return id == 0 ? null : view.findViewById(id);
    }
    static View phoneBar(View view) {
        return findBar(view, false);
    }

    static View statusBar(View view) {
        return findBar(view, true);
    }

    private static View findBar(View view, boolean includePanels) {
        for (View node = view; node != null; node = node.getParent() instanceof View ? (View) node.getParent() : null) {
            String type = node.getClass().getName();
            if (PHONE_BAR.equals(type) || (includePanels
                    && (KEYGUARD_BAR.equals(type) || controlCenterBar(node)))) return node;
        }
        return null;
    }

    static boolean keyguardBar(View bar) { return KEYGUARD_BAR.equals(bar.getClass().getName()); }
    Object layoutPhoneNetworkSpeed(ViewGroup row, int iconSpacing, Chain chain) throws Throwable {
        return networkSpeed == null ? chain.proceed() : networkSpeed.layoutPhoneRow(row, iconSpacing, chain);
    }

    int cameraRingEdge(View host) {
        return cameraRingEdges.getOrDefault(host, 0);
    }

    void setCameraRingEdge(View host, int edge) {
        if (phoneBar(host) != host || edge == cameraRingEdge(host)) return;
        if (edge == 0) cameraRingEdges.remove(host);
        else cameraRingEdges.put(host, edge);
        host.requestLayout();
    }

    static boolean controlCenterBar(View bar) {
        String type = bar.getClass().getName();
        return CONTROL_CENTER_BAR.equals(type) || CONTROL_CENTER_TRANSITION_BAR.equals(type);
    }

    boolean islandShown(View bar) {
        for (String name : new String[]{"focused_notif_view", "focus_status"}) {
            View view = child(bar, name);
            if (view != null && view.isShown() && view.getAlpha() > 0 && view.getWidth() > 0) return true;
        }
        return false;
    }

    private void notifications() throws Exception {
        Executable measure = hooks.method(AppearanceSupport.NOTIFICATIONS, "onMeasure", "V", "I", "I");
        Executable layout = hooks.method(AppearanceSupport.NOTIFICATIONS, "calculateIconXTranslations", "V");
        Field limit = hooks.field(AppearanceSupport.NOTIFICATIONS, "mMaxIcons", int.class);
        Runnable hit = hooks.firstHit("notification_limit");
        io.github.libxposed.api.XposedInterface.Hooker override = chain -> {
            View view = (View) chain.getThisObject();
            if (view.getId() != id(view, NOTIFICATION_CONTAINER) || phoneBar(view) == null)
                return chain.proceed();
            hooks.watch(view);
            if (!hooks.active() || !hooks.custom(Appearance.Value.NOTIFICATIONS)) return chain.proceed();
            int original = limit.getInt(view);
            if (original == 0) return chain.proceed();
            limit.setInt(view, hooks.value(Appearance.Value.NOTIFICATIONS));
            try {
                hit.run();
                return chain.proceed();
            } finally { limit.setInt(view, original); }
        };
        hooks.hook(measure, override);
        hooks.hook(layout, override);
    }

    private void battery() throws Exception {
        int mode = hooks.value(Appearance.Value.BATTERY);
        Executable update = hooks.method(AppearanceSupport.BATTERY, "updateChargeAndText", "V");
        Executable visibility = hooks.renamed(AppearanceSupport.BATTERY, "updateVisibility$1$1",
                AppearanceSupport.BATTERY_VISIBILITY_OS4);
        Executable attach = hooks.method(AppearanceSupport.BATTERY, "onAttachedToWindow", "V");
        Executable measure = hooks.method(AppearanceSupport.BATTERY, "onMeasure", "V", "I", "I");
        Field style = hooks.field(AppearanceSupport.BATTERY, "mBatteryStyle", int.class);
        Runnable hit = hooks.firstHit("status_battery");
        Runnable controlCenterHit = hooks.firstHit("control_center_battery");
        io.github.libxposed.api.XposedInterface.Hooker adjust = chain -> {
            Object result = chain.proceed();
            View battery = (View) chain.getThisObject();
            View host = statusBar(battery);
            if (!hooks.active() || host == null) return result;
            if (mode == Appearance.BATTERY_HIDDEN_STYLE) battery.setVisibility(View.GONE);
            if (mode == Appearance.BATTERY_PERCENT_STYLE) {
                hide(battery, "battery_icon_container", "battery_image", "hollow_battery_image");
                showBatteryPercent(battery);
            }
            if (hooks.custom(CHARGE_MARK) || mode == Appearance.BATTERY_PERCENT_STYLE) hide(battery, "battery_charge_out_image");
            if (controlCenterBar(host)) controlCenterHit.run(); else hit.run();
            return result;
        };
        hooks.hook(update, adjust);
        hooks.hook(visibility, adjust);
        hooks.hook(attach, adjust);
        if (mode == Appearance.BATTERY_PERCENT_STYLE) hooks.hook(measure, chain -> {
            View battery = (View) chain.getThisObject();
            if (!hooks.active() || statusBar(battery) == null) return chain.proceed();
            int original = style.getInt(battery);
            showBatteryPercent(battery);
            // Xiaomi only measures the separate percentage container in style 3.
            style.setInt(battery, 3);
            try { return chain.proceed(); }
            finally { style.setInt(battery, original); }
        });
    }

    private void topBatteryBar() throws Exception {
        Executable update = hooks.method(BATTERY_INDICATOR, "onBatteryStyleChanged", "V", "I");
        Runnable hit = hooks.firstHit("top_battery_bar");
        hooks.hook(update, chain -> {
            View indicator = (View) chain.getThisObject();
            if (!hooks.active() || indicator.getId() != id(indicator, "battery_indicator")
                    || phoneBar(indicator) == null) return chain.proceed();
            hit.run();
            // Apply the native bar style only to the bar view. The normal battery view keeps its own style.
            return chain.proceed(new Object[]{2});
        });
    }

    private void showBatteryPercent(View battery) {
        View percent = child(battery, "battery_percentage_container");
        if (percent != null) {
            // The vendor's hidden-state animation can leave the container at zero alpha.
            percent.setAlpha(1f);
            percent.setVisibility(View.VISIBLE);
        }
        View mark = child(battery, "battery_percentage_mark_view");
        if (mark != null) mark.setVisibility(View.VISIBLE);
    }

    private void hide(View root, String... names) {
        for (String name : names) {
            View view = child(root, name);
            if (view != null) view.setVisibility(View.GONE);
        }
    }

    private void clock() throws Exception {
        Executable update = hooks.method(CLOCK, "updateTime", "V");
        Executable detach = hooks.method(CLOCK, "onDetachedFromWindow", "V");
        Executable inflate = hooks.method(PHONE_BAR, "onFinishInflate", "V");
        WeakHashMap<TextView, Boolean> clocks = new WeakHashMap<>();
        android.content.IntentFilter powerEvents = new android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_ON);
        powerEvents.addAction(android.content.Intent.ACTION_SCREEN_OFF);
        hooks.context().registerReceiver(new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context context, android.content.Intent event) {
                boolean waking = android.content.Intent.ACTION_SCREEN_ON.equals(event.getAction());
                for (TextView clock : new java.util.ArrayList<>(clockResumes.keySet())) {
                    ClockResume resume = clockResumes.get(clock);
                    if (resume == null) continue;
                    stopTick(clock);
                    resume.unwatch();
                    if (waking && hooks.active() && hooks.custom(CLOCK_SECONDS)) resume.watch(clock);
                }
            }
        }, powerEvents);
        hooks.onRefresh(() -> {
            clockFormat = null;
            for (TextView clock : new java.util.ArrayList<>(clocks.keySet())) {
                hooks.refreshView(clock, () -> {
                    try { ((java.lang.reflect.Method) update).invoke(clock); }
                    catch (ReflectiveOperationException ignored) {}
                });
            }
        });
        hooks.hook(update, chain -> {
            Object result = chain.proceed();
            TextView clock = (TextView) chain.getThisObject();
            if (isClock(clock)) {
                clocks.put(clock, true);
                refreshClock(clock);
            }
            return result;
        });
        hooks.hook(detach, chain -> {
            TextView view = (TextView) chain.getThisObject();
            stopTick(view);
            return chain.proceed();
        });
        hooks.hook(inflate, chain -> {
            Object result = chain.proceed();
            if (!hooks.active()) return result;
            View bar = (View) chain.getThisObject();
            View view = child(bar, "clock");
            if (view instanceof TextView && view.getClass().getName().equals(CLOCK)) {
                TextView clock = (TextView) view;
                positionClock(bar, clock);
                refreshClock(clock);
            }
            return result;
        });
    }

    private boolean isClock(View clock) {
        return clock.getId() == id(clock, "clock") && phoneBar(clock) != null;
    }

    private void shadeClock() throws Exception {
        Executable inflate = hooks.method(NOTIFICATION_HEADER, "onFinishInflate", "V");
        Runnable hit = hooks.firstHit("shade_clock_position");
        hooks.hook(inflate, chain -> {
            Object result = chain.proceed();
            if (!hooks.active()) return result;
            View header = (View) chain.getThisObject();
            View container = child(header, "notification_header_clock_container");
            if (!(container instanceof LinearLayout)) return result;
            LinearLayout row = (LinearLayout) container;
            if (row.getOrientation() != LinearLayout.HORIZONTAL) return result;
            boolean moved = false;
            for (String name : new String[]{"horizontal_time", "big_time"}) {
                View time = child(row, name);
                if (!(time instanceof TextView) || time.getParent() != row) continue;
                ViewGroup.LayoutParams params = time.getLayoutParams();
                row.removeView(time);
                row.addView(time, params);
                moved = true;
            }
            if (moved) {
                row.setHorizontalGravity(Gravity.END);
                hit.run();
            }
            return result;
        });
    }

    Typeface statusClockTypeface() {
        TextView clock = fontSource.get();
        return clock == null ? Typeface.DEFAULT : clock.getTypeface();
    }

    private void refreshClock(TextView clock) {
        if (fontSource.get() != clock) fontSource = new WeakReference<>(clock);
        boolean active = hooks.active();
        if (active && (hooks.custom(CLOCK_SECONDS) || hooks.custom(CLOCK_DATE))) renderTime(clock);
        if (active && hooks.custom(CLOCK_SIZE)) {
            originalClockSizes.putIfAbsent(clock, clock.getTextSize());
            clock.setTextSize(TypedValue.COMPLEX_UNIT_SP, hooks.value(CLOCK_SIZE));
        } else {
            Float original = originalClockSizes.remove(clock);
            if (original != null) clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, original);
        }
        if (active && hooks.custom(CLOCK_SECONDS)) {
            ClockResume resume = clockResumes.get(clock);
            if (resume == null) {
                resume = new ClockResume(clock);
                clockResumes.put(clock, resume);
                clock.addOnAttachStateChangeListener(resume);
            }
            resume.watch(clock);
        } else {
            ClockResume resume = clockResumes.remove(clock);
            if (resume != null) {
                clock.removeOnAttachStateChangeListener(resume);
                resume.unwatch();
            }
            stopTick(clock);
        }
        if (active && (hooks.custom(CLOCK_SIZE) || hooks.custom(CLOCK_SECONDS) || hooks.custom(CLOCK_DATE)
                || hooks.custom(CLOCK_POSITION))) clockHit.run();
    }

    private void renderTime(TextView clock) {
        Locale locale = clock.getResources().getConfiguration().getLocales().get(0);
        boolean use24 = DateFormat.is24HourFormat(clock.getContext());
        if (clockFormat == null || !locale.equals(clockLocale) || clock24 != use24) {
            clockLocale = locale;
            clock24 = use24;
            String skeleton = (use24 ? "Hm" : "hm") + (hooks.custom(CLOCK_SECONDS) ? "s" : "");
            String date = new String[]{"", "Md", "EEE", "MEd"}[hooks.value(CLOCK_DATE)];
            String pattern = DateFormat.getBestDateTimePattern(locale, skeleton);
            if (!date.isEmpty()) pattern += " " + DateFormat.getBestDateTimePattern(locale, date);
            clockFormat = new SimpleDateFormat(pattern, locale);
        }
        clockFormat.setTimeZone(TimeZone.getDefault());
        String value = clockFormat.format(new Date());
        if (!value.contentEquals(clock.getText())) clock.setText(value);
        clock.setContentDescription(value);
    }

    private static boolean canTick(View clock) {
        PowerManager power = (PowerManager) clock.getContext().getSystemService(Context.POWER_SERVICE);
        return clock.isAttachedToWindow() && clock.isShown() && power != null && power.isInteractive();
    }
    // SystemUI can reveal the same clock without calling updateTime again.
    // Watch for a visible frame only while the second timer is stopped.
    private final class ClockResume implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        private final WeakReference<TextView> target;
        private WeakReference<ViewTreeObserver> observer = new WeakReference<>(null);

        ClockResume(TextView clock) { target = new WeakReference<>(clock); }

        void watch(TextView clock) {
            if (!clock.isAttachedToWindow() || clockTicks.containsKey(clock)) return;
            if (canTick(clock)) {
                unwatch();
                renderTime(clock);
                tick(clock);
                return;
            }
            ViewTreeObserver tree = clock.getViewTreeObserver();
            if (tree.isAlive() && observer.get() != tree) {
                unwatch();
                tree.addOnPreDrawListener(this);
                observer = new WeakReference<>(tree);
            }
        }

        void unwatch() {
            ViewTreeObserver tree = observer.get();
            if (tree != null && tree.isAlive()) tree.removeOnPreDrawListener(this);
            observer.clear();
        }

        @Override public boolean onPreDraw() {
            TextView clock = target.get();
            if (clock == null || !hooks.active() || !hooks.custom(CLOCK_SECONDS)) unwatch();
            else if (clock.isShown()) watch(clock);
            return true;
        }

        @Override public void onViewAttachedToWindow(View view) {
            if (hooks.active() && hooks.custom(CLOCK_SECONDS)) watch((TextView) view);
        }
        @Override public void onViewDetachedFromWindow(View view) {
            unwatch();
            stopTick((TextView) view);
        }
    }

    private void stopTick(TextView clock) {
        Runnable pending = clockTicks.remove(clock);
        if (pending != null) clock.removeCallbacks(pending);
    }

    private void tick(TextView clock) {
        Runnable run = () -> {
            clockTicks.remove(clock);
            if (!hooks.active() || !hooks.custom(CLOCK_SECONDS)) return;
            ClockResume resume = clockResumes.get(clock);
            if (resume != null) resume.watch(clock);
        };
        clockTicks.put(clock, run);
        if (!clock.postDelayed(run, 1000 - System.currentTimeMillis() % 1000)) clockTicks.remove(clock);
    }

    private void positionClock(View bar, TextView clock) {
        int where = hooks.value(CLOCK_POSITION);
        if (where == 0 || !(clock.getParent() instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) clock.getParent();
        if (where == Appearance.CLOCK_STATUS_END) {
            View contents = child(bar, "status_bar_contents");
            View icons = child(bar, "system_icon_area");
            if (!(contents instanceof LinearLayout) || icons == null || icons.getParent() != contents
                    || !(icons.getLayoutParams() instanceof LinearLayout.LayoutParams)
                    || !(clock.getLayoutParams() instanceof LinearLayout.LayoutParams)) return;
            LinearLayout row = (LinearLayout) contents;
            if (row.getOrientation() != LinearLayout.HORIZONTAL) return;
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    (LinearLayout.LayoutParams) clock.getLayoutParams());
            parent.removeView(clock);
            row.addView(clock, row.indexOfChild(icons) + 1, params);
            reserveClockSpace(icons);
            // SystemUI can restore MATCH_PARENT when the screen or cutout configuration changes.
            icons.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) ->
                    reserveClockSpace(view));
            return;
        }
        View notifications = child(parent, "notification_icon_area");
        if (notifications == null || notifications.getParent() != parent) return;
        ViewGroup.LayoutParams params = clock.getLayoutParams();
        parent.removeView(clock);
        parent.addView(clock, parent.indexOfChild(notifications) + where - 1, params);
    }

    private static void reserveClockSpace(View icons) {
        if (!(icons.getLayoutParams() instanceof LinearLayout.LayoutParams)) return;
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) icons.getLayoutParams();
        if (params.width == ViewGroup.LayoutParams.MATCH_PARENT) {
            params.width = 0;
            params.weight = 1;
            icons.setLayoutParams(params);
        }
    }

    private void padding() throws Exception {
        Executable method = hooks.method(PHONE_BAR, "updatePaddings", "V");
        Runnable hit = hooks.firstHit("status_padding");
        WeakHashMap<View, int[]> original = new WeakHashMap<>();
        WeakHashMap<View, Boolean> bars = new WeakHashMap<>();
        hooks.onRefresh(() -> {
            for (View bar : new java.util.ArrayList<>(bars.keySet())) {
                hooks.refreshView(bar, () -> {
                    try { ((java.lang.reflect.Method) method).invoke(bar); }
                    catch (ReflectiveOperationException ignored) {}
                });
            }
        });
        hooks.hook(method, chain -> {
            View bar = (View) chain.getThisObject();
            bars.put(bar, true);
            View contents = child(bar, "status_bar_contents");
            int[] padding = original.remove(contents);
            if (padding != null) {
                contents.setPaddingRelative(padding[0], contents.getPaddingTop(), padding[1], contents.getPaddingBottom());
            }
            Object result = chain.proceed();
            if (contents == null || !hooks.active()
                    || !(hooks.custom(START_MARGIN) || hooks.custom(END_MARGIN))) return result;
            original.put(contents, new int[]{contents.getPaddingStart(), contents.getPaddingEnd()});
            contents.setPaddingRelative(contents.getPaddingStart() + Math.round(dp(contents, hooks.value(START_MARGIN))),
                    contents.getPaddingTop(), contents.getPaddingEnd() + Math.round(dp(contents, hooks.value(END_MARGIN))),
                    contents.getPaddingBottom());
            hit.run();
            return result;
        });
    }
}
