package io.github.hyperpriv;

import static io.github.hyperpriv.Appearance.Value.*;
import static io.github.hyperpriv.AppearanceHooks.dp;

import android.content.Context;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.LinearLayout;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.WeakHashMap;

final class BatteryRings {
    private final AppearanceHooks hooks;
    private final SystemBarAppearance statusBar;
    private final Runnable meterHit, keyguardMeterHit, controlCenterMeterHit, cutoutHit, topPercentHit;
    private final Runnable controlCenterCutoutHit, controlCenterTransitionCutoutHit;
    private final Runnable controlCenterTopHit, chargingHit, quickChargingHit;
    private final Map<View, Boolean> bars = new WeakHashMap<>();
    private boolean nativeTopSelected;
    private Field levelField, tintField, chargingField, quickChargingField;

    BatteryRings(AppearanceHooks hooks, SystemBarAppearance statusBar) {
        this.hooks = hooks;
        this.statusBar = statusBar;
        meterHit = hooks.firstHit("battery_circle");
        keyguardMeterHit = hooks.firstHit("keyguard_battery_circle");
        controlCenterMeterHit = hooks.firstHit("control_center_battery_circle");
        cutoutHit = hooks.firstHit("battery_cutout_ring");
        controlCenterCutoutHit = hooks.firstHit("control_center_cutout_battery");
        controlCenterTransitionCutoutHit = hooks.firstHit("control_center_transition_cutout_battery");
        topPercentHit = hooks.firstHit("top_battery_percent");
        controlCenterTopHit = hooks.firstHit("control_center_top_battery");
        chargingHit = hooks.firstHit("cutout_charging_mark");
        quickChargingHit = hooks.firstHit("cutout_quick_charging_mark");
    }

    void install() throws Exception {
        String owner = AppearanceSupport.BATTERY;
        levelField = hooks.field(owner, "mLevel", int.class);
        tintField = hooks.field(owner, "mTintColor", int.class);
        chargingField = hooks.field(owner, "mCharging", boolean.class);
        try { quickChargingField = hooks.field(owner, "mQuickCharging", boolean.class); }
        catch (ReflectiveOperationException ignored) { }
        installSurface(AppearanceSupport.PHONE_BAR);
        int style = hooks.value(BATTERY);
        boolean observesNativeStyle = style == 0 && hooks.hasNativeBatteryStyles();
        if (style == Appearance.BATTERY_RING_STYLE || style == Appearance.BATTERY_CUTOUT_STYLE
                || style == Appearance.BATTERY_TOP_STYLE || observesNativeStyle) {
            hooks.register("keyguard_battery_ring", () -> installSurface(AppearanceSupport.KEYGUARD_BAR));
            hooks.register("control_center_battery_ring", () -> installSurface(AppearanceSupport.CONTROL_CENTER_BAR));
            hooks.register("control_center_transition_battery_ring",
                    () -> installSurface(AppearanceSupport.CONTROL_CENTER_TRANSITION_BAR));
        }
        if (observesNativeStyle) observeNativeStyle();
    }

    private void observeNativeStyle() {
        Context context = hooks.context();
        nativeTopSelected = NativeBatteryStyle.current(context) == NativeBatteryStyle.TOP_BAR.systemValue;
        context.getContentResolver().registerContentObserver(NativeBatteryStyle.settingUri(), false,
                new ContentObserver(new Handler(Looper.getMainLooper())) {
                    @Override public void onChange(boolean selfChange) {
                        nativeTopSelected = NativeBatteryStyle.current(context) == NativeBatteryStyle.TOP_BAR.systemValue;
                        for (View bar : new java.util.ArrayList<>(bars.keySet()))
                            hooks.refreshView(bar, bar::invalidate);
                    }
                });
    }

    private void installSurface(String owner) throws Exception {
        Executable inflate = hooks.method(owner, "onFinishInflate", "V");
        hooks.hook(inflate, chain -> {
            Object result = chain.proceed();
            View bar = (View) chain.getThisObject();
            Drawings drawings = new Drawings(bar, owner);
            bar.addOnAttachStateChangeListener(drawings);
            if (bar.isAttachedToWindow()) drawings.onViewAttachedToWindow(bar);
            return result;
        });
    }

    private final class Drawings implements View.OnAttachStateChangeListener, ViewTreeObserver.OnPreDrawListener {
        final View bar;
        final String owner;
        final Ring meterRing = new Ring(), cutoutRing = new Ring();
        final ColorDrawable topStrip = new ColorDrawable();
        final Map<View, Float> replaced = new WeakHashMap<>();
        final int[] origin = new int[2];
        final RectF holeBounds = new RectF();
        ViewGroup meter;
        View meterWithChangedVisibility;
        int originalVisibility;
        int originalMeterWidth, appliedMeterWidth;
        boolean compactMeter;

        Drawings(View bar, String owner) { this.bar = bar; this.owner = owner; }

        @Override public void onViewAttachedToWindow(View view) {
            hooks.watch(view);
            bars.put(view, true);
            view.getViewTreeObserver().addOnPreDrawListener(this);
        }

        @Override public void onViewDetachedFromWindow(View view) {
            if (view.getViewTreeObserver().isAlive()) view.getViewTreeObserver().removeOnPreDrawListener(this);
            bars.remove(view);
            restoreDrawings();
        }

        @Override public boolean onPreDraw() {
            int style = hooks.value(BATTERY);
            boolean controlCenter = SystemBarAppearance.controlCenterBar(bar);
            boolean top = style == Appearance.BATTERY_TOP_STYLE || (style == 0 && nativeTopSelected);
            if (!hooks.active() || Appearance.combinedSignal(hooks.value(SIGNAL))
                    || (!top && style != Appearance.BATTERY_RING_STYLE && style != Appearance.BATTERY_CUTOUT_STYLE)) {
                restoreDrawings();
                return true;
            }
            View candidate = statusBar.child(bar, "battery");
            if (!levelField.getDeclaringClass().isInstance(candidate)) candidate = statusBar.child(bar, "battery_meter_view");
            if (!(candidate instanceof LinearLayout) || !levelField.getDeclaringClass().isInstance(candidate)) {
                restoreDrawings();
                return true;
            }
            try {
                int level = levelField.getInt(candidate);
                int tint = tintField.getInt(candidate);
                boolean charging = chargingField.getBoolean(candidate);
                if (level < 0 || level > 100) {
                    restoreDrawings();
                    return true;
                }
                int textColor = Color.alpha(tint) > 0 ? tint : Color.WHITE;
                int color = charging ? 0xff43c322 : level <= 15 ? 0xffeb3b35 : textColor;
                if (top) {
                    if (controlCenter) {
                        updatePercentageMeter((ViewGroup) candidate, level, textColor, hooks.custom(TOP_BAR_PERCENT), 0);
                        controlCenterTopHit.run();
                    } else {
                        updateTopBar((ViewGroup) candidate, level, color, textColor);
                    }
                } else if (style == Appearance.BATTERY_RING_STYLE)
                    updateMeter((ViewGroup) candidate, level, color, textColor);
                else {
                    int bolts = charging ? (quickChargingField != null && quickChargingField.getBoolean(candidate) ? 2 : 1) : 0;
                    if (controlCenter) {
                        updateCutoutMeter((ViewGroup) candidate, level, textColor, bolts);
                        if (AppearanceSupport.CONTROL_CENTER_TRANSITION_BAR.equals(owner))
                            controlCenterTransitionCutoutHit.run();
                        else controlCenterCutoutHit.run();
                    } else {
                        updateCutout((ViewGroup) candidate, level, color, textColor, bolts);
                    }
                }
            } catch (IllegalAccessException | RuntimeException error) {
                restoreDrawings();
            }
            return true;
        }

        private void updateTopBar(ViewGroup candidate, int level, int color, int textColor) {
            View nativeIndicator = statusBar.child(bar, "battery_indicator");
            if (nativeIndicator == null || !nativeIndicator.isShown() || nativeIndicator.getHeight() == 0) {
                if (topStrip.getCallback() == null) bar.getOverlay().add(topStrip);
                topStrip.setColor(color);
                topStrip.setBounds(0, 0, Math.round(bar.getWidth() * level / 100f), Math.round(dp(bar, 2)));
            } else if (topStrip.getCallback() != null) {
                bar.getOverlay().remove(topStrip);
            }
            if (statusBar.islandShown(bar)) {
                restoreMeter();
                restoreVisibility();
            } else if (hooks.custom(TOP_BAR_PERCENT)) {
                showMeterPercentage(candidate, level, textColor, 0);
                topPercentHit.run();
            } else {
                restoreMeter();
                setMeterVisibility(candidate, View.GONE);
            }
        }

        private void updateMeter(ViewGroup candidate, int level, int color, int textColor) {
            int width = candidate.getWidth(), height = candidate.getHeight();
            float stroke = dp(candidate, 1.5f);
            float radius = Math.min(dp(candidate, 8f), Math.min(width, height) / 2f - stroke);
            if (hooks.value(BATTERY) != Appearance.BATTERY_RING_STYLE || !candidate.isShown() || radius < stroke * 2) {
                restoreMeter();
                return;
            }
            boolean installed = meter != candidate;
            showMeter(candidate);
            if (installed) {
                if (AppearanceSupport.KEYGUARD_BAR.equals(owner)) keyguardMeterHit.run();
                else if (AppearanceSupport.CONTROL_CENTER_BAR.equals(owner)) controlCenterMeterHit.run();
                else meterHit.run();
            }
            float labelSize = hooks.custom(RING_HIDE_PERCENT) ? 0 : radius;
            if (labelSize > 0) labelSize = meterRing.fitLabelSize(level, labelSize, radius * 1.64f);
            meterRing.update(width, height, width / 2f, height / 2f, radius, stroke,
                    level, color, textColor, width / 2f, labelSize, 0);
        }

        private void showMeter(ViewGroup candidate) {
            if (meter != candidate) {
                restoreMeter();
                meter = candidate;
                candidate.getOverlay().add(meterRing);
            }
            for (int i = 0; i < candidate.getChildCount(); i++) {
                View view = candidate.getChildAt(i);
                float alpha = view.getAlpha();
                if (alpha == 0) continue;
                replaced.put(view, alpha);
                view.setAlpha(0);
            }
        }

        private void restoreMeter() {
            if (meter == null) return;
            meter.getOverlay().remove(meterRing);
            ViewGroup.LayoutParams params = meter.getLayoutParams();
            if (compactMeter && params != null && params.width == appliedMeterWidth) {
                params.width = originalMeterWidth;
                meter.setLayoutParams(params);
            }
            compactMeter = false;
            for (Map.Entry<View, Float> entry : replaced.entrySet()) {
                View child = entry.getKey();
                if (child != null && child.getAlpha() == 0) child.setAlpha(entry.getValue());
            }
            replaced.clear();
            meter = null;
        }

        private void updateCutout(ViewGroup candidate, int level, int color, int textColor, int bolts) {
            Display display = bar.getDisplay();
            DisplayCutout cutout = display == null ? null : display.getCutout();
            if (cutout == null || statusBar.islandShown(bar)
                    || cutout.getBoundingRects().size() != 1
                    || bar.getResources().getConfiguration().orientation != Configuration.ORIENTATION_PORTRAIT) {
                restoreCutout();
                return;
            }
            Rect hole = cutout.getBoundingRectTop();
            if (hole.isEmpty()) {
                restoreCutout();
                return;
            }
            holeBounds.set(hole);
            if (Build.VERSION.SDK_INT >= 31) {
                Path shape = cutout.getCutoutPath();
                if (shape != null && !shape.isEmpty()) shape.computeBounds(holeBounds, true);
            }
            bar.getLocationOnScreen(origin);
            float x = holeBounds.centerX() - origin[0], y = holeBounds.centerY() - origin[1];
            float holeRadius = Math.max(holeBounds.width(), holeBounds.height()) / 2f;
            boolean foldCover = "babylon".equals(Build.DEVICE);
            // These displays report a reservation strip. Use the photographed geometry of each camera.
            if ((foldCover || "dada".equals(Build.DEVICE)) && holeBounds.top == 0
                    && holeBounds.height() > holeBounds.width()
                    && holeBounds.width() <= dp(bar, 32)
                    && Math.abs(x - bar.getWidth() / 2f) <= dp(bar, 2)) {
                if (foldCover) {
                    holeRadius = holeBounds.width() * .48f;
                    y += holeBounds.height() * .02f;
                } else {
                    // Xiaomi 15: offsets are measured from the center of the 68 px reservation strip.
                    float scale = holeBounds.width() / 68f;
                    holeRadius = 39f * scale;
                    x -= .25f * scale;
                    y += 1.75f * scale;
                }
            } else if (holeBounds.width() > holeBounds.height() * 1.5f
                    || holeBounds.height() > holeBounds.width() * 1.5f || holeBounds.width() > dp(bar, 45)) {
                restoreCutout();
                return;
            }
            float stroke = dp(bar, hooks.value(CUTOUT_RING_STROKE));
            float gap = dp(bar, hooks.value(CUTOUT_RING_GAP));
            float available = Math.min(Math.min(x, bar.getWidth() - x), Math.min(y, bar.getHeight() - y));
            float radius = Math.min(holeRadius + gap + stroke / 2f, available - stroke / 2f);
            if (radius < holeRadius + stroke / 2f) {
                restoreCutout();
                return;
            }
            if (meterWithChangedVisibility != null && meterWithChangedVisibility != candidate) restoreCutout();
            if (cutoutRing.getCallback() == null) bar.getOverlay().add(cutoutRing);
            cutoutRing.update(bar.getWidth(), bar.getHeight(), x, y, radius, stroke, level, color, textColor, x, 0, 0);
            statusBar.setCameraRingEdge(bar, (int) Math.ceil(origin[0] + x + radius + stroke / 2f));
            updateCutoutMeter(candidate, level, textColor, bolts);
            cutoutHit.run();
        }

        private void updateCutoutMeter(ViewGroup candidate, int level, int textColor, int bolts) {
            boolean show = hooks.custom(CUTOUT_RING_PERCENT);
            updatePercentageMeter(candidate, level, textColor, show, bolts);
            if (show && bolts == 1) chargingHit.run();
            if (show && bolts == 2) quickChargingHit.run();
        }

        private void updatePercentageMeter(ViewGroup candidate, int level, int textColor, boolean show, int bolts) {
            if (show) showMeterPercentage(candidate, level, textColor, bolts);
            else {
                restoreMeter();
                setMeterVisibility(candidate, View.GONE);
            }
        }

        private void showMeterPercentage(ViewGroup candidate, int level, int textColor, int bolts) {
            setMeterVisibility(candidate, View.VISIBLE);
            float size = dp(candidate, 11);
            ViewGroup.LayoutParams params = candidate.getLayoutParams();
            if (params == null) return;
            showMeter(candidate);
            int desired = (int) Math.ceil(meterRing.labelWidth(100, size) + Ring.boltSpace(size, bolts) + dp(candidate, 2));
            if (!compactMeter || params.width != appliedMeterWidth) originalMeterWidth = params.width;
            appliedMeterWidth = desired;
            compactMeter = true;
            if (params.width != desired) {
                params.width = desired;
                candidate.setLayoutParams(params);
            }

            int width = candidate.getWidth(), height = candidate.getHeight();
            float available = width - dp(candidate, 2);
            float labelSize = available > 0 ? meterRing.fitLabelSize(level, size, available, bolts) : 0;
            meterRing.update(width, height, width / 2f, height / 2f, 0, 0,
                    level, textColor, textColor, width / 2f, labelSize, bolts);
        }

        private void setMeterVisibility(View candidate, int visibility) {
            if (meterWithChangedVisibility != candidate) restoreVisibility();
            if (candidate.getVisibility() == visibility) return;
            if (meterWithChangedVisibility == null) {
                meterWithChangedVisibility = candidate;
                originalVisibility = candidate.getVisibility();
            }
            candidate.setVisibility(visibility);
        }

        private void restoreCutout() {
            if (cutoutRing.getCallback() != null) {
                bar.getOverlay().remove(cutoutRing);
                statusBar.setCameraRingEdge(bar, 0);
            }
            if (compactMeter) restoreMeter();
            restoreVisibility();
        }

        private void restoreVisibility() {
            if (meterWithChangedVisibility != null) meterWithChangedVisibility.setVisibility(originalVisibility);
            meterWithChangedVisibility = null;
        }

        private void restoreDrawings() {
            if (topStrip.getCallback() != null) bar.getOverlay().remove(topStrip);
            restoreMeter();
            restoreCutout();
        }
    }

    private static final class Ring extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arc = new RectF();
        private final Path bolt = new Path();
        private final Paint.FontMetrics font = new Paint.FontMetrics();
        private float x, y, radius, stroke, labelX, labelSize;
        private int level = -1, color, textColor, bolts;
        private String label = "";

        Ring() {
            paint.setTypeface(Typeface.create("sans-serif-condensed", Typeface.BOLD));
        }

        float labelWidth(int level, float size) {
            paint.setTextSize(size);
            return paint.measureText(this.level == level && !label.isEmpty() ? label : level + "%");
        }

        float fitLabelSize(int level, float size, float width) {
            return fitLabelSize(level, size, width, 0);
        }

        float fitLabelSize(int level, float size, float width, int bolts) {
            float measured = labelWidth(level, size) + boltSpace(size, bolts);
            return measured > width ? size * width / measured : size;
        }

        static float boltSpace(float size, int bolts) {
            return bolts == 0 ? 0 : size * .61f;
        }

        void update(int width, int height, float x, float y, float radius, float stroke,
                int level, int color, int textColor, float labelX, float labelSize, int bolts) {
            if (this.x == x && this.y == y && this.radius == radius && this.stroke == stroke && this.level == level
                    && this.color == color && this.textColor == textColor && this.labelX == labelX
                    && this.labelSize == labelSize && this.bolts == bolts
                    && getBounds().width() == width && getBounds().height() == height) return;
            this.x = x; this.y = y; this.radius = radius; this.stroke = stroke;
            this.level = level;
            this.color = color;
            this.textColor = textColor;
            this.labelX = labelX;
            this.labelSize = labelSize;
            this.bolts = bolts;
            label = labelSize > 0 ? level + "%" : "";
            arc.set(x - radius, y - radius, x + radius, y + radius);
            setBounds(0, 0, width, height);
            invalidateSelf();
        }

        @Override public void draw(Canvas canvas) {
            if (radius > 0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(stroke);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setColor((color & 0x00ffffff) | 0x40000000);
                canvas.drawOval(arc, paint);
                paint.setColor(color);
                if (level > 0) canvas.drawArc(arc, -90, level * 3.6f, false, paint);
            }
            if (label.isEmpty()) return;
            paint.setColor(textColor);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(labelSize);
            paint.getFontMetrics(font);
            float textX = labelX - boltSpace(labelSize, bolts) / 2f;
            canvas.drawText(label, textX, y - (font.ascent + font.descent) / 2f, paint);
            if (bolts == 0) return;
            float left = textX + paint.measureText(label) / 2f + labelSize * .18f;
            if (bolts == 2) {
                ChargeGlyph.drawQuick(canvas, bolt, paint, left + labelSize * .215f, y, labelSize * .66f);
                return;
            }
            float x = left + labelSize * .215f;
            bolt.reset();
            bolt.moveTo(x + labelSize * .10f, y - labelSize * .36f);
            bolt.lineTo(x - labelSize * .20f, y + labelSize * .04f);
            bolt.lineTo(x - labelSize * .03f, y + labelSize * .04f);
            bolt.lineTo(x - labelSize * .10f, y + labelSize * .36f);
            bolt.lineTo(x + labelSize * .20f, y - labelSize * .07f);
            bolt.lineTo(x + labelSize * .03f, y - labelSize * .07f);
            bolt.close();
            canvas.drawPath(bolt, paint);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
