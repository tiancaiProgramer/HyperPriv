package io.github.hyperpriv;

import static io.github.hyperpriv.Appearance.Value.*;

import android.graphics.Paint;
import android.graphics.Rect;
import android.net.TrafficStats;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import io.github.libxposed.api.XposedInterface.Chain;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.text.NumberFormat;
import java.text.ParsePosition;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;

final class NetworkSpeedAppearance {
    private final AppearanceHooks hooks;
    private final SystemBarAppearance bar;
    private final WeakHashMap<View, Original> originals = new WeakHashMap<>();
    private final WeakHashMap<View, Boolean> views = new WeakHashMap<>();
    private final WeakHashMap<View, NativeReading> nativeReadings = new WeakHashMap<>();
    private long time, tx, rx;
    private double up, down;
    private boolean sampled, hidden;
    private final Paint.FontMetrics topMetrics = new Paint.FontMetrics(), bottomMetrics = new Paint.FontMetrics();
    private final int[] rowLocation = new int[2];
    private Field measuredIcons;
    private Field nativeNumber, nativeUnit, nativeVisible;
    private View hiddenDuringLayout;
    private long capsuleSampleTime = -1;
    private boolean capsuleSampleBits;
    private Locale capsuleSampleLocale;
    private CapsuleSpeed capsuleDirections;

    NetworkSpeedAppearance(AppearanceHooks hooks, SystemBarAppearance bar) {
        this.hooks = hooks;
        this.bar = bar;
    }

    void install() throws Exception {
        String owner = AppearanceSupport.SPEED;
        Executable update = hooks.method(owner, "updateNetworkSpeed", "V");
        Executable set = hooks.method(owner, "setNetworkSpeed", "V", "Ljava/lang/String;", "Ljava/lang/String;");
        Executable visible = hooks.method(owner, "isIconVisible", "Z");
        hooks.register("capsule_native_speed", () -> {
            Field number = hooks.field(owner, "mNetworkSpeedNumber", CharSequence.class);
            Field unit = hooks.field(owner, "mNetworkSpeedUnit", CharSequence.class);
            nativeVisible = hooks.field(owner, "mVisibleByController", boolean.class);
            nativeNumber = number;
            nativeUnit = unit;
        });
        Runnable hit = hooks.firstHit("status_speed");
        Runnable keyguardHit = hooks.firstHit("keyguard_speed");
        Runnable controlCenterHit = hooks.firstHit("control_center_speed");
        BiConsumer<View, View> render = (view, host) -> {
            views.put(view, true);
            boolean capsule = hooks.active() && capsuleSelected();
            if (capsule) {
                captureNativeReading(view, host);
                if (hooks.value(SUCCESSION) == Appearance.SPEED_TWO_ROWS && hasNativeReading(view, host)) {
                    sample();
                    host.invalidate();
                }
            }
            if (hooks.active() && custom() && !(capsule && nativeVisible != null)) {
                apply(view);
                if (SystemBarAppearance.keyguardBar(host)) keyguardHit.run();
                else if (SystemBarAppearance.controlCenterBar(host)) controlCenterHit.run();
                else hit.run();
            } else {
                restore(view);
            }
        };
        io.github.libxposed.api.XposedInterface.Hooker renderSpeed = chain -> {
            Object result = chain.proceed();
            View view = (View) chain.getThisObject();
            View host = SystemBarAppearance.statusBar(view);
            if (host != null) render.accept(view, host);
            return result;
        };
        hooks.hook(update, renderSpeed);
        hooks.hook(set, renderSpeed);
        hooks.register("status_speed_clearance", () ->
                measuredIcons = hooks.field(AppearanceSupport.STATUS_ICONS, "measureViews", List.class));
        hooks.register("control_center_speed_layout", () -> {
            Executable measure = hooks.method(AppearanceSupport.STATUS_ICONS, "onMeasure", "V", "I", "I");
            hooks.hook(measure, chain -> {
                View container = (View) chain.getThisObject();
                View host = SystemBarAppearance.statusBar(container);
                if (host != null && SystemBarAppearance.controlCenterBar(host) && hooks.active() && custom()) {
                    View view = bar.child(container, "fullscreen_network_speed_view");
                    if (view != null && update.getDeclaringClass().isInstance(view)) render.accept(view, host);
                }
                return chain.proceed();
            });
        });
        hooks.onRefresh(() -> {
            hidden = false;
            for (View view : new ArrayList<>(views.keySet())) {
                hooks.refreshView(view, () -> {
                    restore(view);
                    try { ((Method) update).invoke(view); }
                    catch (ReflectiveOperationException ignored) {}
                });
            }
        });
        hooks.hook(visible, chain -> {
            if (hiddenDuringLayout != null && chain.getThisObject() == hiddenDuringLayout) return false;
            Object result = chain.proceed();
            if (hidden && hooks.active() && hooks.custom(SPEED_THRESHOLD) && SystemBarAppearance.statusBar((View) chain.getThisObject()) != null)
                return false;
            return result;
        });
    }

    private boolean capsuleSelected() {
        return hooks.value(SIGNAL) == Appearance.DUO_CAPSULE_SIGNAL_STYLE;
    }

    private void captureNativeReading(View view, View host) {
        if (nativeVisible == null) return;
        try {
            CharSequence number = (CharSequence) nativeNumber.get(view);
            CharSequence unit = (CharSequence) nativeUnit.get(view);
            NativeReading previous = nativeReadings.get(view);
            if (previous != null && previous.matches(number, unit)) return;
            NativeReading reading = NativeReading.parse(number, unit);
            if (reading == null) nativeReadings.remove(view);
            else nativeReadings.put(view, reading);
            if (reading != null || previous != null) host.invalidate();
        } catch (IllegalAccessException ignored) { }
    }

    View capsuleSource(ViewGroup row) {
        if (nativeVisible == null) return null;
        View host = SystemBarAppearance.statusBar(row);
        if (host == null) return null;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (hasNativeReading(child, host)) return child;
        }
        View fullscreen = bar.child(host, "fullscreen_network_speed_view");
        if (hasNativeReading(fullscreen, host)) return fullscreen;
        for (View view : nativeReadings.keySet()) {
            if (hasNativeReading(view, host)) return view;
        }
        return null;
    }

    private boolean hasNativeReading(View view, View host) {
        if (view == null || !view.isAttachedToWindow() || !nativeReadings.containsKey(view)
                || SystemBarAppearance.statusBar(view) != host) return false;
        try { return nativeVisible.getBoolean(view); }
        catch (IllegalAccessException ignored) { return false; }
    }

    CapsuleSpeed capsuleSpeed(View source) {
        NativeReading reading = nativeReadings.get(source);
        if (reading == null) return null;
        double threshold = hooks.value(SPEED_THRESHOLD) * 1024d;
        boolean bits = hooks.value(SPEED_UNIT) == 2;
        if (hooks.value(SUCCESSION) == Appearance.SPEED_TWO_ROWS && sampled
                && SystemClock.elapsedRealtime() - time < 20_000) {
            if (up + down < threshold) return null;
            Locale locale = Locale.getDefault();
            if (capsuleSampleTime != time || capsuleSampleBits != bits || !locale.equals(capsuleSampleLocale)) {
                capsuleDirections = CapsuleSpeed.directions(up, down, bits, locale);
                capsuleSampleTime = time;
                capsuleSampleBits = bits;
                capsuleSampleLocale = locale;
            }
            return capsuleDirections;
        }
        return reading.bytes < threshold ? null : reading.total(bits);
    }

    private static final class NativeReading {
        final String number, unit;
        final double bytes;
        final CapsuleSpeed display;
        private CapsuleSpeed bitDisplay;

        NativeReading(String number, String unit, double bytes, String[] display) {
            this.number = number;
            this.unit = unit;
            this.bytes = bytes;
            this.display = CapsuleSpeed.total(display);
        }

        boolean matches(CharSequence number, CharSequence unit) {
            return number != null && unit != null && this.number.contentEquals(number) && this.unit.contentEquals(unit);
        }

        CapsuleSpeed total(boolean bits) {
            if (!bits) return display;
            if (bitDisplay == null) bitDisplay = CapsuleSpeed.total(format(bytes, true));
            return bitDisplay;
        }

        static NativeReading parse(CharSequence numberText, CharSequence unitText) {
            if (numberText == null || unitText == null) return null;
            String number = numberText.toString(), unit = unitText.toString();
            double scale;
            switch (unit.trim().toUpperCase(Locale.ROOT)) {
                case "B/S": scale = 1; break;
                case "KB/S": scale = 1024; break;
                case "MB/S": scale = 1024 * 1024; break;
                case "GB/S": scale = 1024d * 1024 * 1024; break;
                default: return null;
            }
            NumberFormat formatter = NumberFormat.getNumberInstance();
            String digits = number.trim();
            ParsePosition end = new ParsePosition(0);
            Number value = formatter.parse(digits, end);
            if (value == null || end.getIndex() != digits.length()) return null;
            double amount = value.doubleValue();
            if (!Double.isFinite(amount) || amount < 0) return null;
            formatter.setGroupingUsed(false);
            formatter.setMaximumFractionDigits(1);
            return new NativeReading(number, unit, amount * scale, new String[]{formatter.format(amount), unit.trim()});
        }
    }

    Object layoutPhoneRow(ViewGroup row, int iconSpacing, Chain chain) throws Throwable {
        if (measuredIcons == null || hooks.value(CLOCK_POSITION) != Appearance.CLOCK_STATUS_END
                || hooks.value(SUCCESSION) != 2 || row.getLayoutDirection() != View.LAYOUT_DIRECTION_LTR)
            return chain.proceed();
        View host = SystemBarAppearance.phoneBar(row);
        if (host == null) return chain.proceed();
        View previous = hiddenDuringLayout;
        hiddenDuringLayout = overflowingSpeed(row, host, iconSpacing);
        try {
            return chain.proceed();
        } finally {
            hiddenDuringLayout = previous;
        }
    }

    private View overflowingSpeed(ViewGroup row, View host, int iconSpacing) throws IllegalAccessException {
        List<?> icons = (List<?>) measuredIcons.get(row);
        if (icons == null || icons.isEmpty() || row.getWidth() <= 0) return null;
        int screenBoundary = bar.cameraRingEdge(host);
        Display display = host.getDisplay();
        DisplayCutout cutout = display == null ? null : display.getCutout();
        if (cutout != null) {
            Rect hole = cutout.getBoundingRectTop();
            if (!hole.isEmpty()) screenBoundary = Math.max(screenBoundary, hole.right);
        }
        row.getLocationOnScreen(rowLocation);
        int left = row.getPaddingStart();
        if (screenBoundary > rowLocation[0])
            left = Math.max(left, screenBoundary - rowLocation[0] + Math.round(AppearanceHooks.dp(row, 2)));
        int right = row.getWidth() - row.getPaddingEnd();
        // Follow the vendor's right-to-left icon packing, including spacing after clipped slots.
        for (int index = icons.size() - 1; index >= 0; index--) {
            if (!(icons.get(index) instanceof View)) continue;
            View icon = (View) icons.get(index);
            int width = icon.getMeasuredWidth();
            if (AppearanceSupport.SPEED.equals(icon.getClass().getName())) {
                if (width > 0 && right - width < left) return icon;
                return null;
            }
            right -= width + icon.getPaddingStart() + icon.getPaddingEnd() + iconSpacing;
        }
        return null;
    }

    private boolean custom() {
        return hooks.custom(SUCCESSION) || hooks.custom(SPEED_UNIT) || hooks.custom(SPEED_THRESHOLD)
                || hooks.custom(SPEED_SIZE) || hooks.custom(SPEED_GAP);
    }

    private void apply(View view) {
        TextView number = bar.child(view, "network_speed_number");
        TextView unit = bar.child(view, "network_speed_unit");
        if (number == null || unit == null) return;
        Original original = originals.get(view);
        if (original == null) {
            original = new Original(view, number, unit);
            originals.put(view, original);
        }
        if (hooks.custom(SPEED_SIZE)) {
            number.setTextSize(TypedValue.COMPLEX_UNIT_SP, hooks.value(SPEED_SIZE));
            unit.setTextSize(TypedValue.COMPLEX_UNIT_SP, hooks.value(SPEED_SIZE));
        }
        if (hooks.custom(SPEED_GAP)) {
            int delta = Math.round(AppearanceHooks.dp(view, hooks.value(SPEED_GAP)));
            int start = Math.max(0, original.start + delta);
            int end = Math.max(0, original.end + delta);
            if (view.getPaddingStart() != start || view.getPaddingEnd() != end)
                view.setPaddingRelative(start, view.getPaddingTop(), end, view.getPaddingBottom());
        }
        if (!hooks.custom(SUCCESSION) && !hooks.custom(SPEED_UNIT) && !hooks.custom(SPEED_THRESHOLD)) return;
        sample();
        if (!sampled) return;
        boolean below = hooks.custom(SPEED_THRESHOLD) && up + down < hooks.value(SPEED_THRESHOLD) * 1024d;
        if (below != hidden) {
            hidden = below;
            view.requestLayout();
        }
        if (hooks.custom(SPEED_THRESHOLD)) {
            number.setVisibility(hidden ? View.INVISIBLE : View.VISIBLE);
            unit.setVisibility(hidden ? View.INVISIBLE : View.VISIBLE);
        }
        int layout = hooks.value(SUCCESSION);
        int preferredUnit = hooks.value(SPEED_UNIT);
        if (layout == 0 && preferredUnit == 0) return;
        boolean bits = preferredUnit == 2;
        if (layout == 0) {
            String[] combined = format(up + down, bits);
            write(number, combined[0]);
            write(unit, combined[1]);
            view.setContentDescription(combined[0] + " " + combined[1]);
        } else {
            String[] transmit = format(up, bits);
            String[] receive = format(down, bits);
            String tx = "↑" + transmit[0] + transmit[1];
            String rx = "↓" + receive[0] + receive[1];
            if (layout == 1) {
                write(number, tx);
                write(unit, rx);
                number.getPaint().getFontMetrics(topMetrics);
                unit.getPaint().getFontMetrics(bottomMetrics);
                float topHeight = topMetrics.descent - topMetrics.ascent;
                float bottomHeight = bottomMetrics.descent - bottomMetrics.ascent;
                number.setTranslationY(-bottomHeight / 2);
                unit.setTranslationY(topHeight / 2);
            } else {
                write(number, tx + "  " + rx);
                number.setTranslationY(0);
                unit.setVisibility(View.GONE);
            }
            view.setContentDescription(tx + "  " + rx);
        }
    }

    private void restore(View view) {
        Original value = originals.remove(view);
        if (value == null) return;
        view.setPaddingRelative(value.start, view.getPaddingTop(), value.end, view.getPaddingBottom());
        TextView number = bar.child(view, "network_speed_number");
        TextView unit = bar.child(view, "network_speed_unit");
        if (number != null) {
            number.setTextSize(TypedValue.COMPLEX_UNIT_PX, value.numberSize);
            number.setTranslationY(value.numberY);
            number.setVisibility(value.numberVisibility);
        }
        if (unit != null) {
            unit.setTextSize(TypedValue.COMPLEX_UNIT_PX, value.unitSize);
            unit.setTranslationY(value.unitY);
            unit.setVisibility(value.unitVisibility);
        }
        view.requestLayout();
    }

    private static final class Original {
        final int start, end, numberVisibility, unitVisibility;
        final float numberSize, unitSize, numberY, unitY;

        Original(View view, TextView number, TextView unit) {
            start = view.getPaddingStart();
            end = view.getPaddingEnd();
            numberSize = number.getTextSize();
            unitSize = unit.getTextSize();
            numberY = number.getTranslationY();
            unitY = unit.getTranslationY();
            numberVisibility = number.getVisibility();
            unitVisibility = unit.getVisibility();
        }
    }

    private void sample() {
        long now = SystemClock.elapsedRealtime();
        if (time != 0 && now - time < 500) return;
        long nextTx = TrafficStats.getTotalTxBytes();
        long nextRx = TrafficStats.getTotalRxBytes();
        if (nextTx < 0 || nextRx < 0) {
            sampled = false;
            time = 0;
            return;
        }
        if (time != 0 && nextTx >= tx && nextRx >= rx && now - time < 20_000) {
            double seconds = (now - time) / 1000d;
            up = (nextTx - tx) / seconds;
            down = (nextRx - rx) / seconds;
            sampled = true;
        } else sampled = false;
        time = now;
        tx = nextTx;
        rx = nextRx;
    }

    private static String[] format(double bytes, boolean bits) {
        double count = bits ? bytes * 8 : bytes;
        int base = bits ? 1000 : 1024;
        int index = 0;
        String[] labels = bits ? new String[]{"b/s", "Kb/s", "Mb/s", "Gb/s"}
                : new String[]{"B/s", "KB/s", "MB/s", "GB/s"};
        while (count >= base && index + 1 < labels.length) {
            count /= base;
            index++;
        }
        return new String[]{String.format(Locale.getDefault(), index == 0 || count >= 10 ? "%.0f" : "%.1f", count),
                labels[index]};
    }

    private static void write(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
    }
}
