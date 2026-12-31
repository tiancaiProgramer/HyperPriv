package io.github.hyperpriv;

final class Appearance {
    private static final int PILL_EDGE = 13;
    static boolean aboveChargeFloor(String device, boolean wired, int microamps, int microvolts) {
        // The piano port reports quick charging even on 5 V / 2 A and 5 V / 3 A.
        long floor = wired && "piano".equals(device) ? 15_000_000_000_000L : 7_500_000_000_000L;
        return microamps > 0 && microvolts > 0 && (long) microamps * microvolts > floor;
    }
    static final int LEGACY_BATTERY_FRAME_STYLE = 1;
    static final int BATTERY_PERCENT_STYLE = 2;
    static final int BATTERY_HIDDEN_STYLE = 3;
    static final int BATTERY_RING_STYLE = 4;
    static final int BATTERY_TOP_STYLE = 5;
    static final int BATTERY_CUTOUT_STYLE = 6;
    static final int SPLIT_SIGNAL_STYLE = 1;
    static final int DUO_SIGNAL_STYLE = 5;
    private static final int LEGACY_DUO_THICK_SIGNAL_STYLE = 6;
    static final int DUO_CAPSULE_SIGNAL_STYLE = 7;
    static final int CLOCK_STATUS_END = 4;
    static final int LEGACY_CLOCK_CAPSULE = 5;
    static final int PREVIEW_CLOCK_INSIDE_CAPSULE = 6;

    static boolean legacyCapsuleClock(int position) {
        return position == LEGACY_CLOCK_CAPSULE || position == PREVIEW_CLOCK_INSIDE_CAPSULE;
    }

    static final String SYSTEM_UI = "com.android.systemui";
    static final String HOME = "com.miui.home";
    static final String CAMERA = "com.android.camera";
    static final String STATUS = "appearance_status";
    static final String REFRESH_REQUEST = "appearance_refresh_request";
    static final String GESTURE = "appearance_gesture";
    static final String ICONS = "appearance_home";
    static final String RECENTS_MEMORY = "appearance_recents_memory";
    static final String WATERMARK = "appearance_camera";
    static final String[] KEYS = {STATUS, GESTURE, ICONS, RECENTS_MEMORY, WATERMARK};

    enum Value {
        NOTIFICATIONS("自定义通知图标上限", 0, 9, 0, " 个"),
        SIGNAL("移动信号样式", "跟随系统", "切分双排", null, null, null, "类 Duo 三合一", null, "Duo 胶囊"),
        SIGNAL_SIZE("信号图标大小", 75, 125, 100, "%"),
        SIGNAL_GAP("双排信号行距", 0, 4, 1, " dp"),
        SIGNAL_Y("信号图标上下微调", -3, 3, 0, " dp"),
        MOBILE_TYPE("隐藏 4G／5G 标记", "跟随系统", "隐藏"),
        MOBILE_HD("VoLTE／VoWiFi 标记", "跟随系统", "隐藏 VoLTE", "隐藏 VoWiFi", "全部隐藏"),
        MOBILE_ACTIVITY("隐藏网络上／下行箭头", "跟随系统", "隐藏"),
        NETWORK_ORDER("信号图标排序", "跟随系统", "Wi-Fi 在移动信号前", "移动信号在 Wi-Fi 前"),
        BATTERY("电池样式", "跟随系统", null, "仅显示百分比", "隐藏电量",
                "状态栏圆环", "顶部电量条", "前摄挖孔电量环"),
        TOP_BAR_PERCENT("显示电量百分比", "关闭", "开启"),
        CHARGE_MARK("隐藏充电标记", "跟随系统", "隐藏"),
        CLOCK_POSITION("时钟位置", "跟随系统", "在通知图标左侧", "在通知图标右侧",
                null, "状态栏最右侧"),
        CLOCK_SECONDS("显示秒数", "跟随系统", "显示"),
        CLOCK_DATE("时钟旁显示日期／星期", "关闭", "月日", "星期", "月日和星期"),
        CLOCK_SIZE("时钟字号", 0, 18, 0, " sp"),
        SUCCESSION("网速显示样式", "跟随系统", "上传和下载分两行", "上传和下载在同一行"),
        SPEED_UNIT("网速单位", "跟随系统", "字节／秒（B/s）", "比特／秒（b/s）", "精简字节／秒（K/s）"),
        SPEED_THRESHOLD("低速隐藏阈值", 0, 128, 0, " KB/s"),
        SPEED_SIZE("网速字号", 0, 14, 0, " sp"),
        SPEED_GAP("网速左右间距", -3, 8, 0, " dp"),
        START_MARGIN("左侧留白", 0, 12, 0, " dp"),
        END_MARGIN("右侧留白", 0, 12, 0, " dp"),
        ICON_GAP("系统图标间距", -3, 6, 0, " dp"),
        FOLD_ICON_120("桌面图标 120%（实验）","关闭","开启"),
        HOME_SCALE("桌面图标大小", 70, 150, 100, "%"),
        PILL_WIDTH("小白条宽度", 40, 100, 100, "%"),
        PILL_HEIGHT("小白条粗细", 0, 7, 0, " dp"),
        PILL_RADIUS("小白条圆角", -1, 4, -1, " dp"),
        PILL_Y("小白条上下位置", -PILL_EDGE, PILL_EDGE, 0, " dp"),
        PILL_COLOR("小白条颜色", "跟随系统", "白色", "黑色", "蓝色", "橙色"),
        PILL_OPACITY("小白条不透明度", 0, 100, 100, "%"),
        RING_HIDE_PERCENT("显示电量百分比", "显示", "隐藏"),
        CUTOUT_RING_PERCENT("显示电量百分比", "关闭", "开启"),
        CUTOUT_RING_GAP("圆环离挖孔的距离", 0, 5, 0, " dp"),
        CUTOUT_RING_STROKE("圆环粗细", 1, 4, 2, " dp"),
        SIGNAL_BOLD("加粗信号样式", "关闭", "开启"),
        CAPSULE_SCALE("胶囊整体缩放", 75, 125, 100, "%"),
        CAPSULE_TEXT_SCALE("胶囊内文字大小", 75, 125, 100, "%");

        static final Value[] ALL = values();
        final String key, label, unit;
        final String[] choices;
        final int min, max, initial;

        Value(String label, String... choices) {
            this(label, 0, choices.length - 1, 0, "", choices);
        }
        Value(String label, int min, int max, int initial, String unit) {
            this(label, min, max, initial, unit, null);
        }
        Value(String label, int min, int max, int initial, String unit, String[] choices) {
            this.key = "appearance_" + name().toLowerCase(java.util.Locale.ROOT);
            this.label = label;
            this.min = min;
            this.max = max;
            this.initial = initial;
            this.unit = unit;
            this.choices = choices;
        }
        int normalize(int value) {
            // The appearance preview allowed 10–15; preserve those selections at the new cap.
            if (this == NOTIFICATIONS && value > max && value <= 15) return max;
            if (this == SIGNAL && legacySignalBold(value))
                return value == LEGACY_DUO_THICK_SIGNAL_STYLE ? DUO_SIGNAL_STYLE : SPLIT_SIGNAL_STYLE;
            if (this == BATTERY && value == LEGACY_BATTERY_FRAME_STYLE) return BATTERY_PERCENT_STYLE;
            // Keep the former centered position mapped to the system default.
            if (this == CLOCK_POSITION && value == 3) return initial;
            if (this == CLOCK_POSITION && legacyCapsuleClock(value)) return CLOCK_STATUS_END;
            return value < min || value > max || (this == NOTIFICATIONS && value > 0 && value < 4)
                    || ((this == CLOCK_SIZE || this == SPEED_SIZE) && value > 0 && value < 7)
                    ? initial : value;
        }
        String display(int value) {
            if (choices != null) return choices[value];
            if (this == SPEED_THRESHOLD && value == 0) return "关闭";
            if (this == PILL_Y) {
                if (value == -PILL_EDGE) return "贴底";
                if (value == PILL_EDGE) return "上移至上限";
                return value == 0 ? "跟随系统" : (value > 0 ? "上移 " : "下移 ") + Math.abs(value) + unit;
            }
            if ((this == START_MARGIN || this == END_MARGIN || this == ICON_GAP)
                    && value == 0) return "系统默认";
            if ((this == NOTIFICATIONS || this == CLOCK_SIZE || this == SPEED_SIZE || this == PILL_HEIGHT)
                    && value == 0) return "跟随系统";
            return this == PILL_RADIUS && value == -1 ? "跟随系统" : value + unit;
        }
    }

    static boolean requiresUiRestart(Value value) {
        switch (value) {
            case BATTERY: case CHARGE_MARK:
            case CLOCK_POSITION: case NETWORK_ORDER:
            case PILL_HEIGHT:
                return true;
            default:
                return false;
        }
    }

    static boolean combinedSignal(int mode) {
        return mode == DUO_SIGNAL_STYLE || mode == LEGACY_DUO_THICK_SIGNAL_STYLE || mode == DUO_CAPSULE_SIGNAL_STYLE;
    }

    static int capsuleSlotWidth(int portraitWidth, int iconHeight, int fallbackWidth, int scale) {
        // A 105 px slot on the 1080 px Fold cover produces a 103 × 41 px visible capsule.
        int preferred = portraitWidth > 0 ? Math.round(portraitWidth * (105f / 1080f)) : fallbackWidth;
        // Match the drawable's vertical fit. Reserve space for the dots and stroke at both edges.
        int limit = iconHeight > 0 ? Math.round(iconHeight * 1.88f) : Integer.MAX_VALUE;
        int baseline = Math.min(preferred, limit);
        return Math.max(1, Math.min(limit, Math.round(baseline * scale / 100f)));
    }

    static boolean legacySignalBold(int mode) {
        return (mode >= 2 && mode <= 4) || mode == LEGACY_DUO_THICK_SIGNAL_STYLE;
    }

    static String signalBadge(int generation, boolean volte) {
        if (generation == 0) return volte ? "v" : null;
        return generation + (volte ? "v" : "G");
    }

    static int homeScaleLimit(int original, int cellWidth) {
        if (original <= 0 || cellWidth <= 0) return Value.HOME_SCALE.initial;
        int cappedPixels = cellWidth * 9 / 10;
        return Math.max(Value.HOME_SCALE.initial, Math.min(Value.HOME_SCALE.max, cappedPixels * 100 / original));
    }

    static int tabletHomeScaleLimit(int original, int cellWidth, int dockHeight) {
        // Tablet GridConfig.getDockIconWidth() uses the unscaled icon size.
        // The same icon must fit the desktop cell and the narrower dock slot.
        if (dockHeight > 0 && original > 0) {
            int dockWidth = original + (dockHeight - original) / 2;
            cellWidth = Math.min(cellWidth, Math.min(dockWidth, dockHeight));
        }
        return homeScaleLimit(original, cellWidth);
    }

    static boolean sideBySideCaption(int mode, int left, int top, int right, int bottom, int width, int height) {
        return mode == 6 && height > 0 && top == 0 && bottom == height
                && left >= 0 && right > left && right <= width && right - left < width
                && (left == 0 || right == width);
    }

    static float pillTop(float baseline, float height, float frameHeight, int offset, float density) {
        float lastTop = Math.max(0f, frameHeight - height);
        float top = Math.max(0f, Math.min(lastTop, baseline));
        if (offset == -PILL_EDGE) return lastTop;
        float limit = Math.min(top, lastTop - top);
        float requested = offset == PILL_EDGE ? limit : offset * density;
        return top - Math.max(-limit, Math.min(limit, requested));
    }

    static int pillNavigationInset(int nativeInset, float bottomGap, float thickness, int offset, float density) {
        if (offset == 0 || nativeInset <= 0) return nativeInset;
        float gap = Math.max(0, Math.min(bottomGap, nativeInset - thickness));
        float shift = Math.abs(offset) == PILL_EDGE ? Math.signum(offset) * gap
                : Math.max(-gap, Math.min(gap, offset * density));
        return Math.max(1, nativeInset + Math.round(shift));
    }

    static int migrateBatteryFrameStyle(int systemStyle) {
        return systemStyle == 0 || systemStyle == 2 ? BATTERY_HIDDEN_STYLE : BATTERY_PERCENT_STYLE;
    }

    static String target(String key) {
        switch (key) {
            case STATUS: case GESTURE: return SYSTEM_UI;
            case ICONS: case RECENTS_MEMORY: return HOME;
            case WATERMARK: return CAMERA;
            default: return null;
        }
    }
    static boolean isParameter(String key) {
        for (Value value : Value.ALL) if (value.key.equals(key)) return true;
        return false;
    }
    private Appearance() {}
}
