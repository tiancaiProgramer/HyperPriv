package io.github.hyperpriv;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.BatteryManager;
import android.view.View;
import java.lang.ref.WeakReference;

final class SignalGlyph extends Drawable {
    static final int CAPSULE_SLOT_WIDTH_DP = 38;
    private static final int CAPSULE_DEFAULT_WIDTH_DP = 37;
    private static final float CAPSULE_BASE_SPAN_PER_WIDTH = .466f;
    // The installed MIX Fold 3 outer-screen design measures about 2.5:1 including the dots.
    private static final float CAPSULE_RADIUS_PER_WIDTH = .177f;

    enum Style {
        SPLIT_THIN, SPLIT_THICK, DUO, DUO_THICK, CAPSULE, CAPSULE_THICK;

        boolean combined() { return this == DUO || this == DUO_THICK || capsule(); }
        boolean capsule() { return this == CAPSULE || this == CAPSULE_THICK; }
    }

    private static final Typeface PERCENT_FONT = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private static final Path CAPSULE_PLANE = capsulePlane();

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint percentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint typePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics percentMetrics = new Paint.FontMetrics();
    private final RectF arc = new RectF();
    private final Rect clockInk = new Rect();
    private final Path bolt = new Path();
    private final Path capsuleSide = new Path(), capsuleProgress = new Path();
    private final PathMeasure capsuleMeasure = new PathMeasure();
    private Style style;
    private boolean quickCharging;
    private String percentage, percentageWithUnit, networkType, secondaryNetworkType;
    private boolean airplaneMode;
    private int first, second, wifi, battery, batteryStatus, color, size, duoWidth, badgeSpace, textScale;
    private float gap, offset;
    private ColorFilter filter;
    int originalImageAlpha;
    int originalViewWidth = Integer.MIN_VALUE;
    int appliedViewWidth;

    private WeakReference<View> overlayHost;

    void moveToOverlay(View host) {
        View previous = overlayHost == null ? null : overlayHost.get();
        if (previous == host) return;
        if (previous != null) previous.getOverlay().remove(this);
        overlayHost = host == null ? null : new WeakReference<>(host);
        if (host != null) host.getOverlay().add(this);
    }

    SignalGlyph() {
        percentPaint.setTypeface(PERCENT_FONT);
        percentPaint.setTextAlign(Paint.Align.CENTER);
        typePaint.setTypeface(PERCENT_FONT);
        typePaint.setTextAlign(Paint.Align.CENTER);
    }

    private String clockText;

    void update(Style style, int first, int second, int wifi, int battery, int batteryStatus, int color, ColorFilter filter,
                Rect bounds, int size, float gap, float offset, String networkType, int duoWidth, int badgeSpace,
                boolean quickCharging, String secondaryNetworkType, boolean airplaneMode, int textScale, String clockText,
                Typeface clockTypeface) {
        Typeface font = style.capsule() ? clockTypeface : PERCENT_FONT;
        if (typePaint.getTypeface() == font && this.style == style && this.first == first && this.second == second && this.wifi == wifi
                && this.battery == battery && this.batteryStatus == batteryStatus
                && this.quickCharging == quickCharging && this.color == color
                && this.filter == filter && this.size == size
                && this.gap == gap && this.offset == offset
                && java.util.Objects.equals(this.networkType, networkType)
                && java.util.Objects.equals(this.secondaryNetworkType, secondaryNetworkType)
                && this.airplaneMode == airplaneMode && this.textScale == textScale
                && java.util.Objects.equals(this.clockText, clockText)
                && this.duoWidth == duoWidth && this.badgeSpace == badgeSpace
                && getBounds().equals(bounds)) return;
        if (typePaint.getTypeface() != font) {
            typePaint.setTypeface(font);
            percentPaint.setTypeface(font);
        }
        this.style = style;
        this.first = first;
        this.second = second;
        this.wifi = wifi;
        if (style.combined() && (percentage == null || this.battery != battery)) {
            percentage = Integer.toString(battery);
            percentageWithUnit = percentage + "%";
        }
        this.battery = battery;
        this.batteryStatus = batteryStatus;
        this.quickCharging = quickCharging;
        this.color = color;
        this.filter = filter;
        this.size = size;
        this.gap = gap;
        this.offset = offset;
        this.networkType = networkType;
        this.secondaryNetworkType = secondaryNetworkType;
        this.airplaneMode = airplaneMode;
        this.textScale = textScale;
        this.clockText = clockText;
        this.duoWidth = duoWidth;
        this.badgeSpace = badgeSpace;
        setBounds(bounds);
        invalidateSelf();
    }

    static int resourceLevel(String name, boolean wifi) {
        String prefix = wifi ? "stat_sys_wifi_signal_" : "stat_sys_signal_";
        if (!name.startsWith(prefix) || name.length() <= prefix.length()) return -1;
        int value = name.charAt(prefix.length()) - '0';
        if (value < 0 || value > (wifi ? 3 : 4)) return -1;
        return name.length() == prefix.length() + 1 || name.charAt(prefix.length() + 1) == '_' ? value : -1;
    }

    @Override public void draw(Canvas canvas) {
        if (style == null) return;
        int width = getBounds().width(), height = getBounds().height();
        float x = getBounds().exactCenterX(), y = getBounds().exactCenterY();
        int signalWidth = width >= duoWidth + badgeSpace ? width - badgeSpace : width;
        // The vendor's battery and signal views can have different widths on each device.
        float defaultWidth = style.capsule()
                ? Math.min(signalWidth, (float) duoWidth * CAPSULE_DEFAULT_WIDTH_DP / CAPSULE_SLOT_WIDTH_DP)
                : signalWidth;
        float w = Math.min(signalWidth * .96f, defaultWidth * size / 100f);
        float heightShare = style.combined() ? .90f : .66f;
        float h = Math.min(height * .90f, height * heightShare * size / 100f);
        // A shorter status bar constrains the whole glyph instead of flattening the arcs.
        if (style.capsule()) w = Math.min(w, h * .355f / CAPSULE_RADIUS_PER_WIDTH);
        if (w < 4 || h < 4) return;
        y += Math.max(-(height - h) / 2, Math.min((height - h) / 2, offset));
        paint.setColorFilter(filter);
        if (style.capsule()) {
            drawCapsule(canvas, x, y, w);
        } else if (style.combined()) {
            drawDuo(canvas, x, y, w, h);
        } else {
            drawSplit(canvas, x, y, w, h);
        }
    }

    private void drawNetworkLabel(Canvas canvas, String label, float x, float y, float textSize, float available) {
        fitNetworkLabel(label, textSize, available);
        canvas.drawText(label, x, y - (typePaint.ascent() + typePaint.descent()) / 2, typePaint);
    }

    private void fitNetworkLabel(String label, float textSize, float available) {
        boolean boldCapsule = style == Style.CAPSULE_THICK;
        typePaint.setColor(color);
        typePaint.setColorFilter(filter);
        typePaint.setStyle(style == Style.DUO_THICK || boldCapsule ? Paint.Style.FILL_AND_STROKE : Paint.Style.FILL);
        typePaint.setStrokeWidth(textSize * (boldCapsule ? .052f : .035f));
        if (boldCapsule) available = Math.max(1, available - typePaint.getStrokeWidth());
        typePaint.setTextSize(textSize);
        float textWidth = typePaint.measureText(label);
        if (textWidth > available) typePaint.setTextSize(textSize * available / textWidth);
    }

    private void drawSplit(Canvas canvas, float x, float y, float width, float height) {
        paint.setStyle(Paint.Style.FILL);
        float step = width / 4;
        float barWidth = step * (style == Style.SPLIT_THICK ? .66f : .46f);
        float radius = Math.min(barWidth / 3, height / 12);
        float bottom = y + height / 2;
        float split = bottom - height * .30f;
        float halfGap = Math.max(.35f, Math.min(gap / 2, height * .087f));
        for (int i = 0; i < 4; i++) {
            float left = x - width / 2 + (i + .5f) * step - barWidth / 2;
            float top = bottom - height * (.52f + i * .16f);
            ink(i < first);
            canvas.drawRoundRect(left, top, left + barWidth, split - halfGap, radius, radius, paint);
            ink(i < second);
            canvas.drawRoundRect(left, split + halfGap, left + barWidth, bottom, radius, radius, paint);
        }
    }

    private void drawDuo(Canvas canvas, float x, float y, float width, float height) {
        float diameter = Math.min(width, height);
        float ringY = y + diameter * .009f;
        float radius = diameter * .407f;
        boolean thick = style == Style.DUO_THICK;
        boolean charging = batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING;
        float halfGap = charging ? 19 : second >= 0 ? (thick ? 12 : 9) : 0;
        int ringColor = ringColor(charging);
        arc.set(x - radius, ringY - radius, x + radius, ringY + radius);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(diameter * (thick ? .126f : .078f));
        paint.setStrokeCap(Paint.Cap.BUTT);
        ink(ringColor, false);
        drawDuoArc(canvas, 150, 390, halfGap);
        paint.setStyle(Paint.Style.FILL);
        drawDuoCap(canvas, x, ringY, radius, 150);
        drawDuoCap(canvas, x, ringY, radius, 390);

        int firstLevel = Math.max(0, first);
        boolean dualSim = second >= 0;
        ink(ringColor, true);
        paint.setStyle(Paint.Style.STROKE);
        if (dualSim) {
            drawDuoArc(canvas, 150, 150 + firstLevel * 30, halfGap);
            drawDuoArc(canvas, 390 - second * 30, 390, halfGap);
        } else {
            drawDuoArc(canvas, 150, 150 + firstLevel * 60, halfGap);
        }
        paint.setStyle(Paint.Style.FILL);
        if (firstLevel > 0) drawDuoCap(canvas, x, ringY, radius, 150);
        if (dualSim ? second > 0 : firstLevel == 4) drawDuoCap(canvas, x, ringY, radius, 390);
        if (charging) {
            drawDuoBolt(canvas, x, ringY - radius, diameter * (thick ? 1.12f : 1));
        } else if (second >= 0) {
            drawDuoSeparator(canvas, x, ringY - radius, diameter * (thick ? .05f : .038f));
        }

        paint.setColorFilter(filter);
        if (battery == 100) {
            ink(true);
            canvas.drawCircle(x, ringY, diameter * (thick ? .218f : .188f), paint);
        } else {
            drawDuoPercent(canvas, x, ringY + diameter * .018f, diameter);
        }

        float bottom = ringY + diameter * .370f;
        float dotRadius = diameter * (thick ? .064f : .049f);
        for (int i = 0; i < 4; i++) {
            ink(i < wifi);
            canvas.drawCircle(x + (i - 1.5f) * diameter * .152f, bottom, dotRadius, paint);
        }
        drawDuoBadges(canvas, x, bottom, diameter, dotRadius);
    }

    private void drawDuoBadges(Canvas canvas, float x, float y, float diameter, float dotRadius) {
        if (networkType == null && secondaryNetworkType == null) return;
        float inner = diameter * .282f + dotRadius;
        float outer = Math.min(diameter * .64f, getBounds().width() / 2f - diameter * .035f);
        float available = outer - inner;
        if (available < diameter * .19f) return;
        float badgeOffset = (inner + outer) / 2;
        float textSize = diameter * .26f;
        if (networkType != null) drawNetworkLabel(canvas, networkType, x - badgeOffset, y, textSize, available);
        if (secondaryNetworkType != null)
            drawNetworkLabel(canvas, secondaryNetworkType, x + badgeOffset, y, textSize, available);
    }

    private int ringColor(boolean charging) {
        if (!charging) return color;
        paint.setColorFilter(null);
        int luminance = Color.red(color) + 2 * Color.green(color) + Color.blue(color);
        int tint = quickCharging ? (luminance < 510 ? 0xb94d00 : 0xffa329)
                : (luminance < 510 ? 0x168842 : 0x34c759);
        return (color & 0xff000000) | tint;
    }

    private int capsuleBatteryColor() {
        boolean darkInk = Color.red(color) + 2 * Color.green(color) + Color.blue(color) < 510;
        int tint;
        if (batteryStatus == BatteryManager.BATTERY_STATUS_CHARGING) {
            tint = quickCharging ? (darkInk ? 0xb94d00 : 0xffa329)
                    : (darkInk ? 0x005bc1 : 0x4daaff);
        } else if (battery < 25) {
            tint = darkInk ? 0xbd2929 : 0xff5e58;
        } else {
            return color;
        }
        return (color & 0xff000000) | tint;
    }

    private void drawCapsule(Canvas canvas, float x, float y, float width) {
        boolean bold = style == Style.CAPSULE_THICK;
        float baseSpan = width * CAPSULE_BASE_SPAN_PER_WIDTH;
        float span = baseSpan * 1.045f;
        float radius = width * CAPSULE_RADIUS_PER_WIDTH;
        // With no mobile indicators, join the two arcs where the SIM dots would be.
        float arcEnd = !airplaneMode && first < 0 && second < 0 ? 0f : span * .43f;
        float top = y - radius, bottom = y + radius;
        int batteryColor = capsuleBatteryColor();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(radius * (bold ? .235f : .185f));
        paint.setStrokeCap(Paint.Cap.BUTT);

        paint.setColorFilter(filter);
        // The path runs top to bottom on both sides. Wi-Fi fills the end; battery fills the start.
        drawCapsuleArc(canvas, x, y, span, radius, arcEnd, -1, wifi / 4f, color);
        paint.setColorFilter(null);
        int batterySteps = (battery + 24) / 25;
        drawCapsuleArc(canvas, x, y, span, radius, arcEnd, 1, batterySteps / 4f, batteryColor);

        paint.setColorFilter(filter);
        paint.setStyle(Paint.Style.FILL);
        String main = !airplaneMode ? networkType : null;
        String other = !airplaneMode && second >= 0 ? secondaryNetworkType : null;
        boolean batteryOnly = !airplaneMode && main == null && other == null;
        float typeX = x - span * .40f;
        float spacing = span * .195f;
        float dotRadius = radius * (bold ? .151f : .135f);
        if (airplaneMode || first >= 0 || second >= 0)
            drawCapsuleDots(canvas, x, top, spacing, dotRadius, airplaneMode ? 0 : first);
        if (airplaneMode || second >= 0) {
            drawCapsuleDots(canvas, x, bottom, spacing, dotRadius, airplaneMode ? 0 : second);
        } else if (first >= 0) {
            ink(true);
            canvas.drawLine(x - arcEnd, bottom, x + arcEnd, bottom, paint);
        }

        float factor = textScale / 100f;
        if (clockText != null && !airplaneMode) {
            float size = radius * 1.45f * factor;
            // Keep a fixed gutter across the midpoint, even at 23:59 and 100% battery.
            float outerHalfWidth = span + paint.getStrokeWidth() / 2;
            boolean seconds = clockText.length() > 5;
            float shift = seconds ? outerHalfWidth * .25f : 0f;
            float columnCenter = (outerHalfWidth + shift) / 2;
            float arcInset = paint.getStrokeWidth() + radius * .134f;
            float clockStart = x - outerHalfWidth + arcInset + radius * .09f;
            float clockEnd = x + shift - radius * .07f;
            fitNetworkLabel(clockText, size, clockEnd - clockStart);
            fitNetworkLabel(percentage, typePaint.getTextSize(), span * .69f - shift);
            float baseline = y - (typePaint.ascent() + typePaint.descent()) / 2;
            float fittedSize = typePaint.getTextSize();
            int save = canvas.save();
            if (factor > 1f && fittedSize > 0f && fittedSize < size) {
                // When the columns fill first, use the space above and below both labels.
                float extent = Math.max(clockInkExtent(clockText, baseline - y),
                        clockInkExtent(percentage, baseline - y));
                float clearance = radius - dotRadius - 1f;
                if (extent > 0f && clearance > extent) {
                    float gain = Math.min(factor, Math.min(size / fittedSize, clearance / extent));
                    canvas.scale(1f, gain, x, y);
                }
            }
            canvas.drawText(clockText, (clockStart + clockEnd) / 2, baseline, typePaint);
            canvas.drawText(percentage, x + columnCenter, baseline, typePaint);
            canvas.restoreToCount(save);
            return;
        }
        if (second >= 0 && !airplaneMode && !batteryOnly) {
            // The original two-SIM capsule reserves the left column for two small badges.
            float labelX = x - span * .39f;
            float labelSize = radius * Math.min(1.08f, .90f * factor);
            float row = radius * (.40f + Math.max(0f, factor - 1f) * .16f);
            if (main != null) drawNetworkLabel(canvas, main, labelX, y - row, labelSize, baseSpan * .55f);
            if (other != null) drawNetworkLabel(canvas, other, labelX, y + row, labelSize, baseSpan * .55f);
            drawDuoPercent(canvas, x + span * .38f, y, Math.min(radius * 4f, baseSpan * 1.56f));
            return;
        }

        String power = batteryOnly ? percentageWithUnit : percentage;
        float powerX = batteryOnly ? x : x + span * .40f;
        float powerSpace = span * (batteryOnly ? 1.65f : .74f);
        fitNetworkLabel(power, radius * 1.45f * factor, powerSpace);
        float size = typePaint.getTextSize();
        float typeSpace = span * .73f;
        if (airplaneMode) drawCapsulePlane(canvas, typeX, y, Math.min(radius * .60f, baseSpan * .29f));
        else if (main != null) {
            fitNetworkLabel(main, size, typeSpace);
            size = typePaint.getTextSize();
            drawNetworkLabel(canvas, main, typeX, y, size, typeSpace);
        }
        drawNetworkLabel(canvas, power, powerX, y, size, powerSpace);
    }

    private float clockInkExtent(String text, float baselineOffset) {
        typePaint.getTextBounds(text, 0, text.length(), clockInk);
        float extent = Math.max(Math.abs(baselineOffset + clockInk.top),
                Math.abs(baselineOffset + clockInk.bottom));
        return style == Style.CAPSULE_THICK ? extent + typePaint.getStrokeWidth() / 2 : extent;
    }

    private void drawCapsulePlane(Canvas canvas, float x, float y, float scale) {
        ink(true);
        int save = canvas.save();
        canvas.translate(x, y);
        canvas.scale(scale, scale);
        canvas.drawPath(CAPSULE_PLANE, paint);
        canvas.restoreToCount(save);
    }

    private static Path capsulePlane() {
        Path path = new Path();
        path.moveTo(-1, 0);
        path.quadTo(-1, -.16f, -.67f, -.16f);
        path.lineTo(-.26f, -.16f);
        path.lineTo(.20f, -.91f);
        path.lineTo(.43f, -.91f);
        path.lineTo(.16f, -.16f);
        path.lineTo(.65f, -.16f);
        path.lineTo(.84f, -.46f);
        path.lineTo(1, -.46f);
        path.lineTo(.90f, 0);
        path.lineTo(1, .46f);
        path.lineTo(.84f, .46f);
        path.lineTo(.65f, .16f);
        path.lineTo(.16f, .16f);
        path.lineTo(.43f, .91f);
        path.lineTo(.20f, .91f);
        path.lineTo(-.26f, .16f);
        path.lineTo(-.67f, .16f);
        path.quadTo(-1, .16f, -1, 0);
        path.close();
        return path;
    }

    private void drawCapsuleDots(Canvas canvas, float x, float y, float spacing, float radius, int level) {
        for (int i = 0; i < 4; i++) {
            ink(i < level);
            canvas.drawCircle(x + (i - 1.5f) * spacing, y, radius, paint);
        }
    }

    private void drawCapsuleArc(Canvas canvas, float x, float y, float span, float radius, float arcEnd,
                                int side, float fraction, int tone) {
        float center = x + side * (span - radius);
        float end = x + side * arcEnd;
        capsuleSide.rewind();
        capsuleSide.moveTo(end, y - radius);
        capsuleSide.lineTo(center, y - radius);
        arc.set(center - radius, y - radius, center + radius, y + radius);
        capsuleSide.arcTo(arc, -90, side * 180, false);
        capsuleSide.lineTo(end, y + radius);
        if (fraction >= 1) {
            ink(tone, true);
            canvas.drawPath(capsuleSide, paint);
            return;
        }
        ink(tone, false);
        canvas.drawPath(capsuleSide, paint);
        if (fraction <= 0) return;
        capsuleMeasure.setPath(capsuleSide, false);
        float length = capsuleMeasure.getLength();
        float lit = length * fraction;
        capsuleProgress.rewind();
        if (capsuleMeasure.getSegment(side < 0 ? length - lit : 0, side < 0 ? length : lit,
                capsuleProgress, true)) {
            ink(tone, true);
            canvas.drawPath(capsuleProgress, paint);
        }
    }

    private void drawDuoArc(Canvas canvas, float start, float end, float halfGap) {
        if (start >= end) return;
        if (halfGap == 0) {
            canvas.drawArc(arc, start, end - start, false, paint);
            return;
        }
        float leftEnd = Math.min(end, 270 - halfGap);
        float rightStart = Math.max(start, 270 + halfGap);
        if (start < leftEnd) canvas.drawArc(arc, start, leftEnd - start, false, paint);
        if (rightStart < end) canvas.drawArc(arc, rightStart, end - rightStart, false, paint);
    }

    private void drawDuoCap(Canvas canvas, float x, float y, float radius, float angle) {
        double radians = Math.toRadians(angle);
        canvas.drawCircle(x + radius * (float) Math.cos(radians),
                y + radius * (float) Math.sin(radians), paint.getStrokeWidth() / 2, paint);
    }

    private void drawDuoSeparator(Canvas canvas, float x, float y, float radius) {
        ink(first > 0 || second > 0);
        canvas.drawCircle(x, y, radius, paint);
    }

    private void drawDuoBolt(Canvas canvas, float x, float y, float diameter) {
        bolt.reset();
        bolt.moveTo(x + diameter * .047f, y - diameter * .099f);
        bolt.lineTo(x - diameter * .090f, y + diameter * .012f);
        bolt.lineTo(x - diameter * .012f, y + diameter * .012f);
        bolt.lineTo(x - diameter * .046f, y + diameter * .119f);
        bolt.lineTo(x + diameter * .095f, y - diameter * .021f);
        bolt.lineTo(x + diameter * .016f, y - diameter * .021f);
        bolt.close();
        canvas.drawPath(bolt, paint);
    }

    private void drawDuoPercent(Canvas canvas, float x, float y, float diameter) {
        boolean boldCapsule = style == Style.CAPSULE_THICK;
        percentPaint.setColor(color);
        percentPaint.setColorFilter(filter);
        percentPaint.setStyle(style == Style.DUO_THICK || boldCapsule ? Paint.Style.FILL_AND_STROKE : Paint.Style.FILL);
        percentPaint.setStrokeWidth(diameter * (boldCapsule ? .024f : .018f));
        float size = diameter * .44f;
        percentPaint.setTextSize(size);
        float maxTextWidth = Math.max(percentPaint.measureText("88"), percentPaint.measureText(percentage));
        float available = diameter * .58f;
        if (boldCapsule) available -= percentPaint.getStrokeWidth();
        if (maxTextWidth > available) percentPaint.setTextSize(size * available / maxTextWidth);
        if (style.capsule() && textScale != 100) {
            float scaled = percentPaint.getTextSize() * textScale / 100f;
            float limit = (diameter * .69f - (boldCapsule ? percentPaint.getStrokeWidth() : 0))
                    * size / maxTextWidth;
            percentPaint.setTextSize(Math.min(scaled, limit));
        }
        percentPaint.getFontMetrics(percentMetrics);
        canvas.drawText(percentage, x, y - (percentMetrics.ascent + percentMetrics.descent) / 2, percentPaint);
    }

    private void ink(boolean active) { ink(color, active); }

    private void ink(int tone, boolean active) {
        int opacity = Color.alpha(tone);
        paint.setColor(tone);
        paint.setAlpha(active ? opacity : Math.round(opacity * .30f));
    }

    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter colorFilter) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
