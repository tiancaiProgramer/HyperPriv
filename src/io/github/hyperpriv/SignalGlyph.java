package io.github.hyperpriv;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

final class SignalGlyph extends Drawable {
    enum Style {
        SPLIT_THIN, SPLIT_THICK, DUO, DUO_THICK, CAPSULE, CAPSULE_THICK;

        boolean combined() { return this == DUO || this == DUO_THICK || capsule(); }
        boolean capsule() { return this == CAPSULE || this == CAPSULE_THICK; }
    }

    private static final Typeface PERCENT_FONT = Typeface.create("sans-serif-condensed", Typeface.BOLD);

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint percentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint typePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint.FontMetrics percentMetrics = new Paint.FontMetrics();
    private final RectF arc = new RectF();
    private final Path bolt = new Path();
    private final Path capsuleSide = new Path(), capsuleProgress = new Path();
    private final PathMeasure capsuleMeasure = new PathMeasure();
    private Style style;
    private boolean charging, quickCharging;
    private String percentage, networkType, secondaryNetworkType;
    private CapsuleSpeed capsuleSpeed;
    private int first, second, wifi, battery, color, size, duoWidth, badgeSpace;
    private float gap, offset;
    private ColorFilter filter;
    int originalImageAlpha;
    int originalViewWidth = Integer.MIN_VALUE;
    int appliedViewWidth;

    SignalGlyph() {
        percentPaint.setTypeface(PERCENT_FONT);
        percentPaint.setTextAlign(Paint.Align.CENTER);
        typePaint.setTypeface(PERCENT_FONT);
        typePaint.setTextAlign(Paint.Align.CENTER);
    }

    void update(Style style, int first, int second, int wifi, int battery, boolean charging, int color, ColorFilter filter,
                int width, int height, int size, float gap, float offset, String networkType, int duoWidth, int badgeSpace,
                boolean quickCharging, String secondaryNetworkType, CapsuleSpeed capsuleSpeed) {
        if (this.style == style && this.first == first && this.second == second && this.wifi == wifi
                && this.battery == battery && this.charging == charging && this.quickCharging == quickCharging && this.color == color
                && this.filter == filter && this.size == size
                && this.gap == gap && this.offset == offset
                && java.util.Objects.equals(this.networkType, networkType)
                && java.util.Objects.equals(this.secondaryNetworkType, secondaryNetworkType)
                && java.util.Objects.equals(this.capsuleSpeed, capsuleSpeed)
                && this.duoWidth == duoWidth && this.badgeSpace == badgeSpace
                && getBounds().width() == width && getBounds().height() == height) return;
        this.style = style;
        this.first = first;
        this.second = second;
        this.wifi = wifi;
        if (style.combined() && (percentage == null || this.battery != battery)) percentage = Integer.toString(battery);
        this.battery = battery;
        this.charging = charging;
        this.quickCharging = quickCharging;
        this.color = color;
        this.filter = filter;
        this.size = size;
        this.gap = gap;
        this.offset = offset;
        this.networkType = networkType;
        this.secondaryNetworkType = secondaryNetworkType;
        this.capsuleSpeed = capsuleSpeed;
        this.duoWidth = duoWidth;
        this.badgeSpace = badgeSpace;
        setBounds(0, 0, width, height);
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
        float x = width / 2f, y = height / 2f;
        int signalWidth = width >= duoWidth + badgeSpace ? width - badgeSpace : width;
        float w = Math.min(signalWidth * .96f, signalWidth * size / 100f);
        float heightShare = style.combined() ? .90f : .66f;
        float h = Math.min(height * .90f, height * heightShare * size / 100f);
        if (w < 4 || h < 4) return;
        y += Math.max(-(height - h) / 2, Math.min((height - h) / 2, offset));
        paint.setColorFilter(filter);
        if (style.capsule()) {
            drawCapsule(canvas, x, y, w, h);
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
        float halfGap = charging ? 19 : second >= 0 ? (thick ? 12 : 9) : 0;
        int ringColor = ringColor();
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

    private int ringColor() {
        if (!charging) return color;
        paint.setColorFilter(null);
        int luminance = Color.red(color) + 2 * Color.green(color) + Color.blue(color);
        int tint = quickCharging ? (luminance < 510 ? 0xb94d00 : 0xffa329)
                : (luminance < 510 ? 0x168842 : 0x34c759);
        return (color & 0xff000000) | tint;
    }

    private void drawCapsule(Canvas canvas, float x, float y, float width, float height) {
        boolean bold = style == Style.CAPSULE_THICK;
        float span = width * .46f, radius = Math.min(height * .36f, span * .67f);
        if (bold) span -= radius * .035f;
        float gap = charging ? radius * .48f : radius * .29f;
        if (bold) gap += radius * .065f;
        float left = x - span + radius, right = x + span - radius;
        int outline = ringColor();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(radius * (bold ? .26f : .19f));
        paint.setStrokeCap(Paint.Cap.ROUND);
        if (second >= 0) {
            drawCapsuleSide(canvas, x - gap, y, left, radius, -1, first, outline);
            drawCapsuleSide(canvas, x + gap, y, right, radius, 1, second, outline);
        } else {
            capsuleSide.rewind();
            arc.set(left - radius, y - radius, left + radius, y + radius);
            capsuleSide.arcTo(arc, 140, 130, true);
            arc.set(right - radius, y - radius, right + radius, y + radius);
            capsuleSide.arcTo(arc, -90, 130, false);
            int save = canvas.save();
            if (charging) canvas.clipOutRect(x - gap, y - radius * 1.2f, x + gap, y - radius * .8f);
            drawCapsuleTrack(canvas, first, outline, true);
            canvas.restoreToCount(save);
        }
        paint.setStyle(Paint.Style.FILL);
        if (charging) {
            ink(outline, true);
            if (bold) {
                paint.setStyle(Paint.Style.FILL_AND_STROKE);
                paint.setStrokeWidth(radius * .045f);
                paint.setStrokeJoin(Paint.Join.ROUND);
            }
            drawDuoBolt(canvas, x, y - radius, radius * 2.5f);
            paint.setStyle(Paint.Style.FILL);
        } else if (second >= 0) {
            drawDuoSeparator(canvas, x, y - radius, radius * (bold ? .125f : .105f));
        }
        paint.setColorFilter(filter);
        drawDuoPercent(canvas, x + span * .46f, y, radius * 2.45f);
        if (capsuleSpeed != null) {
            if (capsuleSpeed.upload != null) {
                drawCapsuleDirections(canvas, x, y, span, radius);
            } else {
                float speedX = x - span * .37f;
                drawNetworkLabel(canvas, capsuleSpeed.number, speedX, y - radius * .23f, radius * 1.04f, span * .72f);
                drawNetworkLabel(canvas, capsuleSpeed.unit, speedX, y + radius * .44f, radius * .65f, span * .72f);
            }
        }
        boolean twoRows = capsuleSpeed != null && capsuleSpeed.upload != null;
        float bottom = y + radius * (twoRows ? .93f : .84f);
        if (networkType != null)
            drawNetworkLabel(canvas, networkType, x - span * .65f, bottom, radius * .48f, span * .42f);
        if (secondaryNetworkType != null)
            drawNetworkLabel(canvas, secondaryNetworkType, x + span * .65f, bottom, radius * .48f, span * .42f);
        for (int i = 0; i < 4; i++) {
            ink(i < wifi);
            canvas.drawCircle(x + (i - 1.5f) * span * .18f, bottom, radius * (bold ? .125f : .105f), paint);
        }
    }

    private void drawCapsuleDirections(Canvas canvas, float x, float y, float span, float radius) {
        float upY = y - radius * .22f, downY = y + radius * .48f;
        if (style == Style.CAPSULE_THICK) {
            // The left arc curves inward near the upload row. Reserve space based on its radius.
            drawCapsuleLabelInSlot(canvas, capsuleSpeed.upload, x - span + radius * .62f, x - span * .30f,
                    upY, radius * .79f);
            drawCapsuleLabelInSlot(canvas, capsuleSpeed.unit, x - span + radius * .34f, x - span * .55f,
                    downY, radius * .47f);
        } else {
            drawCapsuleLabel(canvas, capsuleSpeed.upload, x - span * .58f, upY, radius * .79f, span * .49f);
            drawCapsuleLabel(canvas, capsuleSpeed.unit, x - span * .70f, downY, radius * .47f, span * .23f);
        }
        if (capsuleSpeed.uploadPrefix != null)
            drawCapsuleLabel(canvas, capsuleSpeed.uploadPrefix, x - span * .20f, upY, radius * .43f, span * .13f);
        drawCapsuleLabel(canvas, capsuleSpeed.number, x - span * .29f, downY, radius * .79f, span * .48f);
        drawCapsuleLabel(canvas, "↑", x + span * .02f, upY, radius * .51f, span * .15f);
        drawCapsuleLabel(canvas, "↓", x + span * .02f, downY, radius * .51f, span * .15f);
    }

    private void drawCapsuleLabelInSlot(Canvas canvas, String label, float left, float right,
                                       float baseline, float size) {
        drawCapsuleLabel(canvas, label, (left + right) / 2, baseline, size, right - left);
    }

    private void drawCapsuleLabel(Canvas canvas, String label, float x, float baseline, float size, float available) {
        fitNetworkLabel(label, size, available);
        canvas.drawText(label, x, baseline, typePaint);
    }

    private void drawCapsuleSide(Canvas canvas, float start, float y, float center, float radius,
                                 int direction, int strength, int outline) {
        capsuleSide.rewind();
        capsuleSide.moveTo(start, y - radius);
        capsuleSide.lineTo(center, y - radius);
        arc.set(center - radius, y - radius, center + radius, y + radius);
        capsuleSide.arcTo(arc, -90, direction * 130, false);
        drawCapsuleTrack(canvas, strength, outline, false);
    }

    private void drawCapsuleTrack(Canvas canvas, int strength, int outline, boolean fromStart) {
        if (strength >= 4) {
            ink(outline, true);
            canvas.drawPath(capsuleSide, paint);
            return;
        }
        ink(outline, false);
        canvas.drawPath(capsuleSide, paint);
        if (strength <= 0) return;
        capsuleMeasure.setPath(capsuleSide, false);
        float length = capsuleMeasure.getLength();
        capsuleProgress.rewind();
        float lit = length * strength / 4f;
        if (capsuleMeasure.getSegment(fromStart ? 0 : length - lit, fromStart ? lit : length,
                capsuleProgress, true)) {
            ink(outline, true);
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
