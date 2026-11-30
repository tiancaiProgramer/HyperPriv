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
        SPLIT_THIN, SPLIT_THICK, DUO, DUO_THICK, CAPSULE;

        boolean combined() { return this == DUO || this == DUO_THICK || this == CAPSULE; }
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
    private String percentage, networkType;
    private int first, second, wifi, battery, color, size, duoWidth, typeWidth;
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
                int width, int height, int size, float gap, float offset, String networkType, int duoWidth, int typeWidth,
                boolean quickCharging) {
        if (this.style == style && this.first == first && this.second == second && this.wifi == wifi
                && this.battery == battery && this.charging == charging && this.quickCharging == quickCharging && this.color == color
                && this.filter == filter && this.size == size
                && this.gap == gap && this.offset == offset
                && java.util.Objects.equals(this.networkType, networkType)
                && this.duoWidth == duoWidth && this.typeWidth == typeWidth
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
        this.duoWidth = duoWidth;
        this.typeWidth = typeWidth;
        setBounds(0, 0, width, height);
        invalidateSelf();
    }

    int visibleTypeWidth(int width) {
        return width >= duoWidth + typeWidth ? typeWidth : 0;
    }

    float duoCenter(int width) { return (width + visibleTypeWidth(width)) / 2f; }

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
        int badgeWidth = visibleTypeWidth(width);
        float x = duoCenter(width), y = height / 2f;
        int signalWidth = width - badgeWidth;
        float w = Math.min(signalWidth * .96f, signalWidth * size / 100f);
        float heightShare = style.combined() ? .90f : .66f;
        float h = Math.min(height * .90f, height * heightShare * size / 100f);
        if (w < 4 || h < 4) return;
        y += Math.max(-(height - h) / 2, Math.min((height - h) / 2, offset));
        paint.setColorFilter(filter);
        if (style == Style.CAPSULE) {
            drawCapsule(canvas, x, y, w, h);
        } else if (style.combined()) {
            drawDuo(canvas, x, y, w, h);
            if (badgeWidth != 0) drawNetworkType(canvas, badgeWidth, y);
        } else {
            drawSplit(canvas, x, y, w, h);
        }
    }

    private void drawNetworkType(Canvas canvas, int width, float y) {
        drawStackedNetworkType(canvas, width, y, getBounds().height() * .28f);
    }

    private void drawStackedNetworkType(Canvas canvas, int width, float y, float maxSize) {
        int slash = networkType.indexOf('/');
        if (slash < 0) {
            drawNetworkLabel(canvas, networkType, width / 2f, y, width * .78f, width * .88f);
            return;
        }
        float size = Math.min(width * .69f, maxSize);
        drawNetworkLabel(canvas, networkType.substring(0, slash), width * .40f, y - size * .63f, size, width * .76f);
        drawNetworkLabel(canvas, networkType.substring(slash + 1), width * .60f, y + size * .63f, size, width * .76f);
        typePaint.setStyle(Paint.Style.STROKE);
        typePaint.setStrokeWidth(Math.max(1, size * (style == Style.DUO_THICK ? .17f : .11f)));
        typePaint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(width * .41f, y + size * .22f, width * .59f, y - size * .22f, typePaint);
    }

    private void drawNetworkType(Canvas canvas, float x, float y, float textSize, float available) {
        if (networkType.indexOf('/') >= 0) {
            canvas.save();
            canvas.translate(x - available / 2, 0);
            drawStackedNetworkType(canvas, Math.round(available), y, textSize * .85f);
            canvas.restore();
            return;
        }
        drawNetworkLabel(canvas, networkType, x, y, textSize, available);
    }

    private void drawNetworkLabel(Canvas canvas, String label, float x, float y, float textSize, float available) {
        typePaint.setColor(color);
        typePaint.setColorFilter(filter);
        typePaint.setStyle(style == Style.DUO_THICK ? Paint.Style.FILL_AND_STROKE : Paint.Style.FILL);
        typePaint.setStrokeWidth(textSize * .035f);
        typePaint.setTextSize(textSize);
        float textWidth = typePaint.measureText(label);
        if (textWidth > available) typePaint.setTextSize(textSize * available / textWidth);
        canvas.drawText(label, x, y - (typePaint.ascent() + typePaint.descent()) / 2, typePaint);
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
        float halfGap = charging ? 19 : second >= 0 ? 4.5f : 0;
        int ringColor = ringColor();
        arc.set(x - radius, ringY - radius, x + radius, ringY + radius);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(diameter * (style == Style.DUO_THICK ? .126f : .078f));
        paint.setStrokeCap(Paint.Cap.BUTT);
        ink(ringColor, false);
        drawDuoArc(canvas, 150, 390, halfGap);
        paint.setStyle(Paint.Style.FILL);
        drawDuoCap(canvas, x, ringY, radius, 150);
        drawDuoCap(canvas, x, ringY, radius, 390);

        int firstLevel = Math.max(0, first);
        float start = second < 0 ? 150 : 270 - firstLevel * 30;
        float end = second < 0 ? 150 + firstLevel * 60 : 270 + second * 30;
        ink(ringColor, true);
        paint.setStyle(Paint.Style.STROKE);
        drawDuoArc(canvas, start, end, halfGap);
        paint.setStyle(Paint.Style.FILL);
        if (start == 150 && end > start) drawDuoCap(canvas, x, ringY, radius, 150);
        if (end == 390) drawDuoCap(canvas, x, ringY, radius, 390);
        if (charging) drawDuoBolt(canvas, x, ringY - radius, diameter * (style == Style.DUO_THICK ? 1.12f : 1));

        paint.setColorFilter(filter);
        if (battery == 100) {
            ink(true);
            canvas.drawCircle(x, ringY, diameter * (style == Style.DUO_THICK ? .218f : .188f), paint);
        } else {
            drawDuoPercent(canvas, x, ringY + diameter * .018f, diameter);
        }

        for (int i = 0; i < 4; i++) {
            ink(i < wifi);
            canvas.drawCircle(x + (i - 1.5f) * diameter * .152f,
                    ringY + diameter * .370f, diameter * (style == Style.DUO_THICK ? .064f : .049f), paint);
        }
    }

    private int ringColor() {
        if (!charging) return color;
        int luminance = Color.red(color) + 2 * Color.green(color) + Color.blue(color);
        paint.setColorFilter(null);
        return (color & 0xff000000) | (luminance < 510 ? 0x168842 : 0x34c759);
    }

    private void drawCapsule(Canvas canvas, float x, float y, float width, float height) {
        float span = width * .46f, radius = Math.min(height * .34f, span * .67f);
        float chargeGap = charging ? radius * .39f : 0;
        float left = x - span + radius, right = x + span - radius;
        float dotsEdge = Math.min(radius * .92f, left < x ? x - left : 0);
        int outline = ringColor();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(radius * .19f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        drawCapsuleSide(canvas, x - chargeGap, y, left, radius, x - dotsEdge, -1, first, outline);
        drawCapsuleSide(canvas, x + chargeGap, y, right, radius, x + dotsEdge, 1, second < 0 ? first : second, outline);
        paint.setStyle(Paint.Style.FILL);
        if (charging) {
            ink(outline, true);
            drawDuoBolt(canvas, x, y - radius, radius * 2);
        }
        paint.setColorFilter(filter);
        if (networkType != null) drawNetworkType(canvas, x - span * .45f, y, radius * .88f, span * .79f);
        drawDuoPercent(canvas, networkType == null ? x : x + span * .46f, y, radius * 2.45f);
        for (int i = 0; i < 4; i++) {
            ink(i < wifi);
            canvas.drawCircle(x + (i - 1.5f) * dotsEdge * .48f, y + radius, radius * .13f, paint);
        }
    }

    private void drawCapsuleSide(Canvas canvas, float start, float y, float center, float radius,
                                 float end, int direction, int strength, int outline) {
        capsuleSide.rewind();
        capsuleSide.moveTo(start, y - radius);
        capsuleSide.lineTo(center, y - radius);
        arc.set(center - radius, y - radius, center + radius, y + radius);
        capsuleSide.arcTo(arc, -90, direction * 180, false);
        capsuleSide.lineTo(end, y + radius);
        ink(outline, false);
        canvas.drawPath(capsuleSide, paint);
        if (strength <= 0) return;
        capsuleMeasure.setPath(capsuleSide, false);
        float length = capsuleMeasure.getLength();
        capsuleProgress.rewind();
        if (capsuleMeasure.getSegment(length * (1 - strength / 4f), length, capsuleProgress, true)) {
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

    private void drawDuoBolt(Canvas canvas, float x, float y, float diameter) {
        if (quickCharging) {
            ChargeGlyph.drawQuick(canvas, bolt, paint, x, y, diameter * .25f);
            return;
        }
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
        percentPaint.setColor(color);
        percentPaint.setColorFilter(filter);
        percentPaint.setStyle(style == Style.DUO_THICK ? Paint.Style.FILL_AND_STROKE : Paint.Style.FILL);
        percentPaint.setStrokeWidth(diameter * .018f);
        float size = diameter * .44f;
        percentPaint.setTextSize(size);
        float maxTextWidth = Math.max(percentPaint.measureText("88"), percentPaint.measureText(percentage));
        float available = diameter * .58f;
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
