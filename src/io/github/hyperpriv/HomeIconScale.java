package io.github.hyperpriv;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The OS4 provider expresses sizes as fractions of a cell, not percentages of the default. */
final class HomeIconScale {
    private static final Pattern NUMBER = Pattern.compile(
            "(?:^|[,{])\\s*(iconMinScale|iconMaxScale|iconDefaultScale|iconCurrentScale|cellWidth)=([0-9]+(?:\\.[0-9]+)?)(?=[,}])");
    final float min, max, base, current;
    final int cellWidth;

    private HomeIconScale(float min, float max, float base, float current, int width) {
        this.min=min; this.max=max; this.base=base; this.current=current; this.cellWidth=width;
    }

    static HomeIconScale parse(String response) {
        if (response == null || !response.startsWith("Result: Bundle[{")) return null;
        java.util.Map<String, Float> fields = new java.util.HashMap<>();
        Matcher m = NUMBER.matcher(response);
        while (m.find()) {
            float v = Float.parseFloat(m.group(2));
            if (!Float.isFinite(v) || fields.put(m.group(1), v) != null) return null;
        }
        if (fields.size() != 5) return null;
        float min=fields.get("iconMinScale"), max=fields.get("iconMaxScale");
        float base=fields.get("iconDefaultScale"), current=fields.get("iconCurrentScale");
        float width=fields.get("cellWidth");
        if (min < .1f || min >= max || max > 1f || base < min || base > max
                || current < min || current > max || width < 1 || width > 8192 || width != (int)width) return null;
        return new HomeIconScale(min,max,base,current,(int)width);
    }

    int percent(float value) { return Math.round(100f * value / base); }

    float value(int percent) {
        if (percent == 100) return base;
        if (percent <= percent(min)) return min;
        if (percent >= percent(max)) return max;
        return Math.max(min, Math.min(max, base * percent / 100f));
    }

    boolean sameGrid(HomeIconScale other) {
        return other != null && min == other.min && max == other.max && base == other.base
                && cellWidth == other.cellWidth;
    }
}
