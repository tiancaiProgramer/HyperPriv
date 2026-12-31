package io.github.hyperpriv;

import static io.github.hyperpriv.Appearance.Value.*;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.view.SurfaceControl;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import io.github.libxposed.api.XposedModule;
import java.lang.ref.WeakReference;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

final class AppearanceHooks {
    private final XposedModule module;
    private final ClassLoader loader;
    private final SharedPreferences prefs;
    private final Context context;
    private final String key;
    private final boolean experimental;
    private final AppearanceSupport.StatusMatch status;
    private volatile int[] config;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener;
    private final WeakHashMap<View, Boolean> views = new WeakHashMap<>();
    private final List<Runnable> refreshActions = new ArrayList<>();
    private int appliedRequest;
    private boolean gestureActive;
    private boolean taskHandleInstalled;

    AppearanceHooks(XposedModule module, ClassLoader loader, SharedPreferences prefs, Context context,
            String key, AppearanceSupport.Match match, AppearanceSupport.StatusMatch status) {
        this.module = module;
        this.loader = loader;
        this.prefs = prefs;
        this.context = context;
        this.key = key;
        experimental = match == AppearanceSupport.Match.COMPATIBLE;
        this.status = status;
        config = readConfig();
        appliedRequest = prefs.getInt(Appearance.REFRESH_REQUEST, 0);
        gestureActive = Appearance.GESTURE.equals(key) && active();
        preferenceListener = (store, changed) -> {
            boolean gateChanged = Appearance.GESTURE.equals(key) && (key.equals(changed)
                    || "master".equals(changed) || Compatibility.KEY.equals(changed));
            if (changed == null || Appearance.REFRESH_REQUEST.equals(changed) || gateChanged)
                context.getMainExecutor().execute(this::refresh);
        };
    }

    private int[] readConfig() {
        int[] values = new int[Appearance.Value.ALL.length];
        for (Appearance.Value value : Appearance.Value.ALL)
            values[value.ordinal()] = supports(value) ? Settings.appearance(prefs, value, context) : value.initial;
        if (status != null && !status.supportsBatteryStyle(values[BATTERY.ordinal()]))
            values[BATTERY.ordinal()] = BATTERY.initial;
        return values;
    }

    private void refresh() {
        int request = prefs.getInt(Appearance.REFRESH_REQUEST, 0);
        boolean enabled = Appearance.GESTURE.equals(key) && active();
        if (appliedRequest == request && gestureActive == enabled) return;
        gestureActive = enabled;
        appliedRequest = request;
        int[] next = readConfig();
        boolean needsRestart = false;
        boolean batteryOverride = custom(BATTERY) || custom(CHARGE_MARK);
        boolean changesDuo = Appearance.combinedSignal(next[SIGNAL.ordinal()]) != Appearance.combinedSignal(value(SIGNAL));
        for (Appearance.Value value : Appearance.Value.ALL) {
            int index = value.ordinal();
            if (next[index] == config[index] || value == HOME_SCALE
                    || Appearance.GESTURE.equals(key) != value.name().startsWith("PILL_")) continue;
            boolean resetGesture = value.name().startsWith("PILL_") && next[index] == value.initial;
            if (Appearance.requiresUiRestart(value) && !resetGesture
                    || (value == SIGNAL && changesDuo && batteryOverride)) {
                next[index] = config[index];
                needsRestart = true;
            }
        }
        config = next;
        for (Runnable action : refreshActions) runRefresh(action);
        List<View> attached;
        synchronized (views) {
            attached = new ArrayList<>(views.keySet());
        }
        for (View view : attached) {
            refreshView(view, () -> {
                view.requestLayout();
                view.invalidate();
            });
        }
        log("reloaded " + key + " request=" + request + (needsRestart ? " · restart pending" : ""));
    }

    boolean supports(Appearance.Value value) { return status == null || status.supports(value); }
    boolean hasNativeBatteryStyles() { return status != null && NativeBatteryStyle.available(context); }
    void watch(View view) {
        synchronized (views) {
            views.put(view, Boolean.TRUE);
        }
    }
    void onRefresh(Runnable action) { refreshActions.add(action); }

    void refreshView(View view, Runnable action) {
        Handler handler = view == null ? null : view.getHandler();
        if (handler != null) handler.post(() -> {
            if (view.isAttachedToWindow() && view.getHandler() == handler) runRefresh(action);
        });
    }

    private void runRefresh(Runnable action) {
        try {
            action.run();
        } catch (RuntimeException | LinkageError error) {
            log("refresh failed " + key + " " + error.getClass().getSimpleName());
        }
    }

    void install(CameraCompatibility.Profile camera) {
        boolean live = Appearance.SYSTEM_UI.equals(Appearance.target(key));
        if (!live && !active()) return;
        switch (key) {
            case Appearance.STATUS: new SystemBarAppearance(this).install(); break;
            case Appearance.GESTURE: installHandle(); break;
            case Appearance.ICONS: installHome(); break;
            case Appearance.RECENTS_MEMORY: installRecentsMemory(); break;
            case Appearance.WATERMARK: new CameraWatermarks(this, context).install(camera); break;
        }
        if (live) prefs.registerOnSharedPreferenceChangeListener(preferenceListener);
    }

    interface Installer { void install() throws Exception; }
    void register(String feature, Installer installer) {
        try {
            installer.install();
            log("ready " + feature + (experimental ? " · compatible" : ""));
        } catch (Exception | LinkageError error) {
            log("unmatched " + feature + " " + error.getClass().getSimpleName());
        }
    }

    boolean active() {
        try {
            return prefs.getBoolean("master", true) && prefs.getBoolean(key, false)
                    && (!experimental || prefs.getBoolean(Compatibility.KEY, Options.defaultValue(Compatibility.KEY)));
        } catch (RuntimeException error) { return false; }
    }
    int value(Appearance.Value value) { return config[value.ordinal()]; }
    boolean custom(Appearance.Value value) { return value(value) != value.initial; }
    Context context() { return context; }
    int systemUiId(String id) { return context.getResources().getIdentifier(id, "id", Appearance.SYSTEM_UI); }
    Executable method(String name, String method, String result, String... args) throws Exception {
        return Reflect.executable(AppearanceSupport.method(key, name, method, result, args), loader);
    }
    Executable renamed(String owner, String original, String alternate, String... args) throws Exception {
        try { return method(owner, original, "V", args); }
        catch (NoSuchMethodException missing) { return method(owner, alternate, "V", args); }
    }
    private Method pillGeometry(String owner) throws Exception {
        try { return (Method) method(owner, "getPillRect", "Landroid/graphics/RectF;"); }
        catch (NoSuchMethodException missing) { return null; }
    }
    private Field optionalField(String owner, String name, Class<?> type) throws ReflectiveOperationException {
        try { return field(owner, name, type); }
        catch (NoSuchFieldException missing) { return null; }
    }
    Field field(String owner, String name, Class<?> type) throws ReflectiveOperationException {
        Field field = Reflect.field(Class.forName(owner, false, loader), name);
        if (field.getType() != type) throw new NoSuchFieldException(name);
        return field;
    }
    void hook(Executable method, io.github.libxposed.api.XposedInterface.Hooker hooker) {
        module.hook(method).intercept(hooker);
    }
    Runnable firstHit(String feature) {
        AtomicBoolean first = new AtomicBoolean(true);
        return () -> { if (first.getAndSet(false)) log("hit " + feature); };
    }
    private void log(String message) {
        android.util.Log.i("HyperPriv", "appearance " + message);
    }
    static float dp(View view, float value) { return value * view.getResources().getDisplayMetrics().density; }

    private void installRecentsMemory() {
        android.app.ActivityManager manager = context.getSystemService(android.app.ActivityManager.class);
        int availableText = context.getResources().getIdentifier("status_bar_recent_memory_info1", "string", Appearance.HOME);
        int totalText = context.getResources().getIdentifier("status_bar_recent_memory_info2", "string", Appearance.HOME);
        if (manager == null || availableText == 0 || totalText == 0) return;
        for (String owner : AppearanceSupport.RECENTS_VIEWS) register("recents_memory_" + owner.substring(owner.lastIndexOf('.') + 1), () -> {
            Executable refresh = method(owner, "refreshMemoryInfo", "V");
            Field first = field(owner, "mTxtMemoryInfo1", android.widget.TextView.class);
            Field second = field(owner, "mTxtMemoryInfo2", android.widget.TextView.class);
            boolean tabletLayout = "com.miui.home.recents.views.RecentsDecorations".equals(owner)
                    && android.content.res.Resources.getSystem().getConfiguration().smallestScreenWidthDp >= 600;
            Field separator = tabletLayout ? optionalField(owner, "mSeparatorForMemoryInfo", View.class) : null;
            Runnable hit = firstHit("recents_memory");
            hook(refresh, chain -> {
                if (!active() || android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) return chain.proceed();
                android.widget.TextView free = (android.widget.TextView) first.get(chain.getThisObject());
                android.widget.TextView total = (android.widget.TextView) second.get(chain.getThisObject());
                if (free == null || total == null) return chain.proceed();
                android.app.ActivityManager.MemoryInfo info = new android.app.ActivityManager.MemoryInfo();
                try {
                    manager.getMemoryInfo(info);
                } catch (RuntimeException error) {
                    return chain.proceed();
                }
                if (info.totalMem <= 0 || info.availMem < 0 || info.availMem > info.totalMem) return chain.proceed();
                try {
                    java.util.Locale locale = context.getResources().getConfiguration().getLocales().get(0);
                    String available = String.format(locale, "%.2f GiB", info.availMem / 1073741824.0);
                    String capacity = String.format(locale, "%.2f GiB", info.totalMem / 1073741824.0);
                    String left = context.getString(availableText, available, capacity);
                    String right = context.getString(totalText, available, capacity);
                    // Some EU translations leave the second template empty.
                    if (right.trim().isEmpty() && !left.contains(capacity)) right = capacity;
                    free.setText(left);
                    total.setText(right);
                    // The launcher's async completion would normally undo hideTxtMemoryInfoView().
                    // We replace that callback, so reveal the children only after writing valid values.
                    if (separator != null) {
                        View divider = (View) separator.get(chain.getThisObject());
                        free.setVisibility(View.VISIBLE);
                        total.setVisibility(View.VISIBLE);
                        if (divider != null) divider.setVisibility(View.VISIBLE);
                    }
                } catch (RuntimeException error) {
                    return chain.proceed();
                }
                hit.run();
                return null;
            });
            if (tabletLayout)
                register("recents_tablet_visibility", () -> installTabletMemoryVisibility(owner));
        });
    }

    private void installTabletMemoryVisibility(String owner) throws Exception {
        // Pad launchers ignore the native memory preference. Let setupVisible keep
        // its own split-screen checks, without changing the saved system setting.
        Method isPad = (Method) method("com.miui.home.launcher.common.Utilities", "isPadDevice", "Z");
        isPad.setAccessible(true);
        if (!Boolean.TRUE.equals(isPad.invoke(null))) return;
        Field show = field(owner, "mIsShowMemInfo", boolean.class);
        Executable setup = method(owner, "setupVisible", "V");
        Runnable hit = firstHit("recents_tablet_visibility");
        hook(setup, chain -> {
            Object decorations = chain.getThisObject();
            if (!active() || android.os.Looper.myLooper() != android.os.Looper.getMainLooper()
                    || show.getBoolean(decorations)) return chain.proceed();
            show.setBoolean(decorations, true);
            try {
                hit.run();
                return chain.proceed();
            } finally {
                show.setBoolean(decorations, false);
            }
        });
    }

    private void installHome() {
        register("home_icons", () -> {
            for (AppearanceSupport.HomeGrid grid : AppearanceSupport.HomeGrid.values()) {
                Executable iconSize;
                Field cellWidth;
                try {
                    iconSize = method(grid.owner, "getIconSize", "I");
                    cellWidth = field(grid.owner, grid.cell, int.class);
                } catch (ReflectiveOperationException missing) { continue; }
                Field dockHeight = grid == AppearanceSupport.HomeGrid.TABLET
                        ? optionalField(grid.owner, "dockBarHeight", int.class) : null;
                installHomeScale(iconSize, cellWidth, dockHeight);
                return;
            }
            throw new NoSuchMethodException("No compatible launcher grid");
        });
    }

    private void installHomeScale(Executable iconSize, Field cellWidth, Field dockHeight) {
        Runnable hit = firstHit("home_icons");
        Map<Long, String> screens = new ConcurrentHashMap<>();
        Map<String, Integer> measuredLimits = new ConcurrentHashMap<>();
        java.util.concurrent.Executor reports = Executors.newSingleThreadExecutor();
        hook(iconSize, chain -> {
            int original = (Integer) chain.proceed();
            if (!active() || original <= 0) return original;
            int cell = cellWidth.getInt(chain.getThisObject());
            if (cell <= 0) return original;
            int cap = dockHeight == null ? Appearance.homeScaleLimit(original, cell)
                    : Appearance.tabletHomeScaleLimit(original, cell, dockHeight.getInt(chain.getThisObject()));
            Configuration configuration = context.getResources().getConfiguration();
            long profile = ((long) configuration.densityDpi << 32)
                    | ((long) configuration.screenWidthDp << 16) | configuration.screenHeightDp;
            String screen = screens.computeIfAbsent(profile, ignored -> HomeScaleProvider.profile(context));
            Integer earlier = screen == null ? null : measuredLimits.get(screen);
            if (screen != null && (earlier == null || cap < earlier)) {
                measuredLimits.merge(screen, cap, Math::min);
                reports.execute(() -> {
                    if (!Integer.valueOf(cap).equals(measuredLimits.get(screen))) return;
                    try { HomeScaleProvider.report(context, screen, cap); }
                    catch (RuntimeException error) { log("home grid report unavailable " + error.getClass().getSimpleName()); }
                });
            }
            hit.run();
            return Math.max(1, Math.round(original * Math.min(value(HOME_SCALE), cap) / 100f));
        });
    }

    private boolean customHandle() {
        return active() && (customHandleGeometry() || custom(PILL_COLOR) || custom(PILL_OPACITY));
    }

    private boolean customHandleGeometry() {
        return custom(PILL_WIDTH) || custom(PILL_HEIGHT) || custom(PILL_RADIUS) || custom(PILL_Y);
    }

    private void installHandle() {
        register("gesture_navigation_region", this::installNavigationHeight);
        register("gesture_task_handle", this::installTaskHandle);
        register("gesture_handle", () -> {
            String owner = AppearanceSupport.GESTURE;
            Executable draw = method(owner, "onDraw", "V", "Landroid/graphics/Canvas;");
            Field radius = field(owner, "mRadius", float.class);
            Field bottom = field(owner, "mBottom", float.class);
            Field paintField = field(owner, "mPaint", Paint.class);
            Field pulse = field(owner, "mPulseAnimationProgress", float.class);
            Field extraHeight = field(owner, "mAdditionalHeightForAnimation", float.class);
            Field extraWidth = field(owner, "mAdditionalWidthForAnimation", float.class);
            Method geometry = pillGeometry(owner);
            Field shrink = optionalField(owner, "mShrink", boolean.class);
            Field shrinkWidth = optionalField(owner, "mShrinkWidthForAnimation", float.class);
            int handleId = context.getResources().getIdentifier("home_handle", "id", Appearance.SYSTEM_UI);
            Map<View, NavigationEdgePill> edgePills = new java.util.IdentityHashMap<>();
            onRefresh(() -> {
                if (!active() || value(PILL_Y) != PILL_Y.min) {
                    for (NavigationEdgePill edge : new ArrayList<>(edgePills.values())) edge.remove();
                }
            });
            Runnable hit = firstHit("gesture_handle");
            hook(draw, chain -> {
                View handle = (View) chain.getThisObject();
                if (handleId == 0 || handle.getId() != handleId || !handle.getClass().getName().equals(owner))
                    return chain.proceed();
                watch(handle);
                if (!customHandle() || handle.getWidth() == 0 || handle.getHeight() == 0) return chain.proceed();
                Canvas canvas = (Canvas) chain.getArg(0);
                Paint paint = (Paint) paintField.get(handle);
                if (taskHandleInstalled && paint.getAlpha() == 0) {
                    NavigationEdgePill edge = edgePills.get(handle);
                    if (edge != null) edge.remove();
                    return chain.proceed();
                }
                int color = paint.getColor();
                int alpha = paint.getAlpha();
                if (!customHandleGeometry()) {
                    paint.setColor(pillColor(color));
                    paint.setAlpha(pillAlpha(alpha));
                    try { return chain.proceed(); }
                    finally { paint.setColor(color); }
                }
                float x = handle.getWidth() / 2f;
                float thickness, halfWidth, baseline;
                if (geometry != null) {
                    // OS4 expands the touch target. Scale the animated pill, not the containing view.
                    RectF pill = (RectF) geometry.invoke(handle);
                    if (pill == null || pill.isEmpty()) return chain.proceed();
                    thickness = custom(PILL_HEIGHT)
                            ? Math.min(handle.getHeight(), dp(handle, value(PILL_HEIGHT))) : pill.height();
                    halfWidth = Math.max(1, pill.width() * value(PILL_WIDTH) / 200f);
                    baseline = Math.max(0, pill.bottom - thickness);
                } else {
                    float progress = pulse.getFloat(handle);
                    boolean contracting = shrink != null && shrinkWidth != null && shrink.getBoolean(handle);
                    float h = contracting ? 0 : extraHeight.getFloat(handle) * progress;
                    float w = (contracting ? -shrinkWidth.getFloat(handle) : extraWidth.getFloat(handle)) * progress;
                    thickness = Math.min(handle.getHeight(), Math.max(1,
                            (custom(PILL_HEIGHT) ? dp(handle, value(PILL_HEIGHT)) : radius.getFloat(handle) * 2) + h));
                    halfWidth = Math.max(1, x * value(PILL_WIDTH) / 100f + w);
                    baseline = handle.getHeight() - bottom.getFloat(handle) - thickness + h / 2;
                }
                float y = custom(PILL_Y)
                        ? Appearance.pillTop(baseline, thickness, handle.getHeight(), value(PILL_Y), dp(handle, 1))
                        : baseline;
                float r = custom(PILL_RADIUS) ? Math.min(thickness / 2, dp(handle, value(PILL_RADIUS))) : thickness / 2;
                paint.setColor(pillColor(color));
                paint.setAlpha(pillAlpha(alpha));
                try {
                    // Xiaomi periodically translates the entire button container. At the edge its
                    // local canvas can be clipped even when the bar window reaches the last pixel.
                    if (value(PILL_Y) == PILL_Y.min && NavigationEdgePill.canDraw(handle)) {
                        NavigationEdgePill edge = edgePills.get(handle);
                        if (edge == null) {
                            edge = new NavigationEdgePill(handle, () -> edgePills.remove(handle));
                            edgePills.put(handle, edge);
                        }
                        edge.update(halfWidth, thickness, r, paint.getColor());
                    } else {
                        NavigationEdgePill edge = edgePills.get(handle);
                        if (edge != null) edge.remove();
                        canvas.drawRoundRect(x - halfWidth, y, x + halfWidth, y + thickness, r, r, paint);
                    }
                }
                finally { paint.setColor(color); }
                hit.run();
                return null;
            });
        });
    }

    private void installNavigationHeight() throws Exception {
        String owner = AppearanceSupport.NAVIGATION_BAR;
        Executable layout = method(owner, "getBarLayoutParamsForRotation", "Landroid/view/WindowManager$LayoutParams;", "I");
        Field mode = field(owner, "mNavBarMode", int.class);
        Field navContext = field(owner, "mContext", Context.class);
        Field sources = Reflect.field(WindowManager.LayoutParams.class, "providedInsets");
        Class<?> provider = sources.getType().getComponentType();
        Method type = provider.getMethod("getType");
        Method getSize = provider.getMethod("getInsetsSize");
        Method setSize = provider.getMethod("setInsetsSize", Insets.class);
        WeakHashMap<Object, Boolean> bars = new WeakHashMap<>();
        register("gesture_navigation_refresh", () -> {
            Method reposition = (Method) method(owner, "repositionNavigationBar", "V", "I");
            onRefresh(() -> {
                for (Object bar : new ArrayList<>(bars.keySet())) {
                    try {
                        Context displayContext = (Context) navContext.get(bar);
                        android.view.Display display = displayContext.getDisplay();
                        if (display != null) reposition.invoke(bar, display.getRotation());
                    } catch (ReflectiveOperationException | RuntimeException error) {
                        log("navigation region refresh unavailable: " + error.getClass().getSimpleName());
                    }
                }
            });
        });
        Runnable hit = firstHit("gesture_navigation_region");
        hook(layout, chain -> {
            WindowManager.LayoutParams params = (WindowManager.LayoutParams) chain.proceed();
            Object bar = chain.getThisObject();
            bars.put(bar, Boolean.TRUE);
            if (!active() || !custom(PILL_Y) || mode.getInt(bar) != 2 || params == null || params.height <= 0
                    || (params.gravity & Gravity.VERTICAL_GRAVITY_MASK) != Gravity.BOTTOM) return params;
            Object[] insets = (Object[]) sources.get(params);
            if (insets == null) return params;
            for (Object source : insets) {
                if (source == null || (Integer) type.invoke(source) != WindowInsets.Type.navigationBars()) continue;
                Insets size = (Insets) getSize.invoke(source);
                if (size != null && (size.bottom <= 0 || size.top != 0 || size.left != 0 || size.right != 0)) return params;
                Context displayContext = (Context) navContext.get(bar);
                android.content.res.Resources res = displayContext.getResources();
                float density = res.getDisplayMetrics().density;
                int nativeInset = size == null ? params.height : size.bottom;
                int bottomId = res.getIdentifier("navigation_handle_bottom", "dimen", Appearance.SYSTEM_UI);
                int radiusId = res.getIdentifier("navigation_handle_radius", "dimen", Appearance.SYSTEM_UI);
                float thickness = custom(PILL_HEIGHT) ? value(PILL_HEIGHT) * density
                        : radiusId != 0 ? res.getDimension(radiusId) * 2 : 4 * density;
                float bottomGap = bottomId != 0 ? res.getDimension(bottomId) : (nativeInset - thickness) / 2f;
                int height = Appearance.pillNavigationInset(nativeInset, bottomGap, thickness, value(PILL_Y), density);
                setSize.invoke(source, Insets.of(0, 0, 0, height));
                params.height = Math.max(params.height, height);
                hit.run();
                break;
            }
            return params;
        });
    }

    private int pillColor(int current) {
        switch (value(PILL_COLOR)) {
            case 1: return Color.WHITE;
            case 2: return Color.BLACK;
            case 3: return 0xff5c91ff;
            case 4: return 0xffff8c45;
            default: return current;
        }
    }

    private int pillAlpha(int original) {
        return Math.round(Math.max(0, Math.min(255, original)) * value(PILL_OPACITY) / 100f);
    }

    private void installTaskHandle() throws Exception {
        String prefix = AppearanceSupport.MIUI_DECORATION;
        String owner = prefix + "MiuiDecorationBottomView";
        Executable draw = method(owner, "onDraw", "V", "Landroid/graphics/Canvas;");
        Field paintField = field(owner, "mPaint", Paint.class);
        Field radiusX = field(owner, "mRadiusX", float.class);
        Field radiusY = field(owner, "mRadiusY", float.class);
        Class<?> folmeType = Class.forName(prefix + "MiuiDecorationFolmeControl", false, loader);
        Field folme = field(owner, "mFolmeControl", folmeType);
        Method focusAlpha = (Method) method(folmeType.getName(), "getAlphaFocus", "F");
        Runnable hit = firstHit("gesture_task_handle");
        hook(draw, chain -> {
            View view = (View) chain.getThisObject();
            watch(view);
            if (!customHandle() || view.getWidth() == 0 || view.getHeight() == 0) return chain.proceed();
            Canvas canvas = (Canvas) chain.getArg(0);
            float width = view.getWidth() * value(PILL_WIDTH) / 100f;
            float height = view.getHeight();
            float x = (view.getWidth() - width) / 2;
            float rx = custom(PILL_RADIUS) ? dp(view, value(PILL_RADIUS)) : radiusX.getFloat(view);
            float ry = custom(PILL_RADIUS) ? dp(view, value(PILL_RADIUS)) : radiusY.getFloat(view);
            Paint paint = (Paint) paintField.get(view);
            int original = paint.getColor();
            int alpha = Math.round((Float) focusAlpha.invoke(folme.get(view)));
            paint.setColor(pillColor(original));
            paint.setAlpha(pillAlpha(alpha));
            try { canvas.drawRoundRect(x, 0, x + width, height, rx, ry, paint); }
            finally { paint.setColor(original); }
            hit.run();
            return null;
        });
        taskHandleInstalled = true;
        if (custom(PILL_HEIGHT)) register("gesture_task_thickness", () -> {
            Executable measure = method(prefix + "MiuiDecorationBottomViewHost", "getSurfaceHeight", "F");
            Field hostContext = field(prefix + "MiuiDecorationBottomViewHost", "mContext", Context.class);
            hook(measure, chain -> {
                if (!active() || !custom(PILL_HEIGHT)) return chain.proceed();
                Context viewContext = (Context) hostContext.get(chain.getThisObject());
                return viewContext.getResources().getDisplayMetrics().density * value(PILL_HEIGHT);
            });
        });
        register("gesture_task_offset", () -> {
            try {
                installTaskPillOffset(prefix);
                module.log(android.util.Log.INFO, "HyperPriv", "gesture task position ready, offset=" + value(PILL_Y));
            } catch (ReflectiveOperationException error) {
                module.log(android.util.Log.WARN, "HyperPriv", "gesture task position entry unavailable", error);
                throw error;
            }
        });
    }

    @SuppressWarnings("deprecation")
    private boolean movableCaption(int mode, Rect bounds) {
        if (mode == 1) return true;
        if (mode != 6 || bounds == null) return false;
        // Only full-height split panes own a bottom handle on each side.
        // An upper pane, freeform window or transient resize must not be moved.
        android.hardware.display.DisplayManager displays = context.getSystemService(android.hardware.display.DisplayManager.class);
        android.view.Display display = displays == null ? null : displays.getDisplay(android.view.Display.DEFAULT_DISPLAY);
        if (display == null) return false;
        android.graphics.Point size = new android.graphics.Point();
        display.getRealSize(size);
        return Appearance.sideBySideCaption(mode, bounds.left, bounds.top, bounds.right, bounds.bottom, size.x, size.y);
    }

    private void installTaskPillOffset(String prefix) throws Exception {
        String decor = prefix + "MiuiDecorationBottom";
        String resultClass = prefix + "MiuiDecorationBase$RelayoutResult";
        Executable layout = renamed(decor, "updateViews", "updateCaptionContainerSurface",
                "L" + resultClass.replace('.', '/') + ";", "Landroid/view/SurfaceControl$Transaction;");
        Field surface = field(decor, "mCaptionContainerSurface", SurfaceControl.class);
        Field mode = field(decor, "mWindowingMode", int.class);
        Field x = field(resultClass, "mCaptionX", int.class);
        Field y = field(resultClass, "mCaptionY", int.class);
        Field root = Reflect.field(Class.forName(resultClass, false, loader), "mRoot");
        Field taskBounds = field(decor, "mTaskBounds", Rect.class);
        Field scale = field(decor, "mScale", float.class);
        Field viewContext = field(decor, "mContext", Context.class);
        String hostClass = prefix + "MiuiDecorationRootViewHost";
        Field viewHost = field(decor, "mMiuiDecorationRootViewHost", Class.forName(hostClass, false, loader));
        Method surfaceHeight = (Method) method(hostClass, "getSurfaceHeight", "F");
        // Xiaomi owns the caption surface on the shell thread. Invalidating its View
        // redraws the pixels but does not move the SurfaceControl hosting those pixels.
        class Caption {
            final WeakReference<Object> owner;
            final SurfaceControl layer;
            final Handler handler;
            final Rect bounds;
            final float left, top, height, density;
            Caption(Object decoration, SurfaceControl layer, Rect bounds, float left, float top,
                    float height, Context displayContext) {
                owner = new WeakReference<>(decoration);
                this.layer = layer;
                this.bounds = new Rect(bounds);
                this.left = left;
                this.top = top;
                this.height = height;
                density = displayContext.getResources().getDisplayMetrics().density;
                handler = new Handler(android.os.Looper.myLooper());
            }
            void position(SurfaceControl.Transaction transaction) {
                float target = active() && custom(PILL_Y)
                        ? Appearance.pillTop(top, height, bounds.height(), value(PILL_Y), density) : top;
                transaction.setPosition(layer, left, target);
            }
        }
        Map<Object, Caption> captions = java.util.Collections.synchronizedMap(new WeakHashMap<>());
        class CaptionLayout {
            Caption remember(Object owner, SurfaceControl layer, Rect bounds, float x, float y, float h,
                    Context displayContext) {
                if (layer == null || !layer.isValid() || bounds == null || !(h > 0 && h <= bounds.height())
                        || displayContext == null || android.os.Looper.myLooper() == null) return null;
                Caption caption = new Caption(owner, layer, bounds, x, y, h, displayContext);
                captions.put(owner, caption);
                return caption;
            }
        }
        CaptionLayout tracking = new CaptionLayout();
        int[] lastOffset = {active() ? value(PILL_Y) : 0};
        onRefresh(() -> {
            int offset = active() ? value(PILL_Y) : 0;
            if (offset == lastOffset[0]) return;
            lastOffset[0] = offset;
            List<Caption> snapshot;
            synchronized (captions) { snapshot = new ArrayList<>(captions.values()); }
            for (Caption caption : snapshot) caption.handler.post(() -> {
                Object owner = caption.owner.get();
                if (owner == null || captions.get(owner) != caption || !caption.layer.isValid()) return;
                try {
                    if (surface.get(owner) != caption.layer || !movableCaption(mode.getInt(owner), caption.bounds)
                            || !caption.bounds.equals(taskBounds.get(owner))) return;
                    try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
                        caption.position(transaction);
                        transaction.apply();
                        log("caption position offset=" + offset + " nativeY=" + caption.top
                                + " frame=" + caption.bounds.height() + " thickness=" + caption.height);
                    }
                } catch (ReflectiveOperationException | RuntimeException e) {
                    log("caption refresh unavailable " + e.getClass().getSimpleName());
                }
            });
        });
        Runnable layoutHit = firstHit("gesture_task_offset");
        hook(layout, chain -> {
            Object result = chain.proceed();
            Object decoration = chain.getThisObject(), layoutResult = chain.getArg(0);
            Rect bounds = (Rect) taskBounds.get(decoration);
            if (!movableCaption(mode.getInt(decoration), bounds) || root.get(layoutResult) == null) return result;
            Object host = viewHost.get(decoration);
            float surfaceScale = scale.getFloat(decoration);
            if (host == null || !(surfaceScale > 0) || !Float.isFinite(surfaceScale)) return result;
            float height = ((Float) surfaceHeight.invoke(host)).intValue() / surfaceScale;
            Caption caption = tracking.remember(decoration,
                    (SurfaceControl) surface.get(decoration), bounds,
                    x.getInt(layoutResult), y.getInt(layoutResult), height, (Context) viewContext.get(decoration));
            if (caption != null && active() && custom(PILL_Y)) {
                caption.position((SurfaceControl.Transaction) chain.getArg(1));
                layoutHit.run();
            }
            return result;
        });
        register("gesture_task_resize_offset", () -> {
            String transaction = "Landroid/view/SurfaceControl$Transaction;", rect = "Landroid/graphics/Rect;";
            Executable resize;
            try { resize = method(decor, "updateBottomCaptionSurface", "V", transaction, rect, "F", "F"); }
            catch (NoSuchMethodException missing) {
                resize = method(decor, "updateBottomCaptionSurface", "V", transaction, rect, "F", "F", "Z");
            }
            Method captionHeight = (Method) method(decor, "getBottomCaptionHeight", "I");
            Method surfaceWidth = (Method) method(hostClass, "getSurfaceWidth", "F");
            Field currentLayout = field(decor, "mResult", Class.forName(resultClass, false, loader));
            Runnable resizeHit = firstHit("gesture_task_resize_offset");
            hook(resize, chain -> {
                Object decoration = chain.getThisObject();
                float previousScale = scale.getFloat(decoration);
                Object result = chain.proceed();
                float requestedScale = (Float) chain.getArg(2);
                float surfaceScale = (Float) chain.getArg(3);
                if (Math.abs(previousScale - requestedScale) < 1e-6f
                        || !(surfaceScale > 0) || !Float.isFinite(surfaceScale)) return result;
                Object host = viewHost.get(decoration), layoutResult = currentLayout.get(decoration);
                Rect bounds = (Rect) chain.getArg(1);
                if (host == null || layoutResult == null || root.get(layoutResult) == null || bounds == null
                        || !movableCaption(mode.getInt(decoration), bounds)) return result;
                float rawHeight = (Float) surfaceHeight.invoke(host);
                float originalX = (bounds.width() - (Float) surfaceWidth.invoke(host)) / 2;
                float originalY = bounds.height() - ((Integer) captionHeight.invoke(decoration) + rawHeight / surfaceScale) / 2;
                Caption caption = tracking.remember(decoration,
                        (SurfaceControl) surface.get(decoration), bounds, originalX, originalY,
                        (int) rawHeight / surfaceScale, (Context) viewContext.get(decoration));
                if (caption != null && active() && custom(PILL_Y)) {
                    caption.position((SurfaceControl.Transaction) chain.getArg(0));
                    resizeHit.run();
                }
                return result;
            });
        });
        register("gesture_home_offset", () -> {
            String home = prefix + "MiuiDecorationHomeBottom";
            Executable homeLayout = renamed(home, "updateViews", "updateCaptionContainerSurface",
                    "L" + resultClass.replace('.', '/') + ";", "Landroid/view/SurfaceControl$Transaction;");
            Executable homeAnimation = method(prefix + "MiuiDecorationHomeBottomAnim", "startHomeBottomBarAnim",
                    "V", "Landroid/view/SurfaceControl;", "F", "F", "F", "F", "Z");
            ThreadLocal<Object> homeDecoration = new ThreadLocal<>();
            Runnable homeHit = firstHit("gesture_home_offset");
            hook(homeAnimation, chain -> {
                Object decoration = homeDecoration.get();
                if (decoration == null) return chain.proceed();
                Rect bounds = (Rect) taskBounds.get(decoration);
                Context context = (Context) viewContext.get(decoration);
                float height = ((Float) chain.getArg(4)).intValue();
                if (bounds == null || context == null || !(height > 0 && height <= bounds.height()))
                    return chain.proceed();
                tracking.remember(decoration, (SurfaceControl) chain.getArg(0), bounds,
                        (Float) chain.getArg(1), (Float) chain.getArg(2), height, context);
                if (!active() || !custom(PILL_Y)) return chain.proceed();
                float density = context.getResources().getDisplayMetrics().density;
                float targetY = Appearance.pillTop((Float) chain.getArg(2), height, bounds.height(), value(PILL_Y), density);
                homeHit.run();
                return chain.proceed(new Object[]{chain.getArg(0), chain.getArg(1), targetY,
                        chain.getArg(3), chain.getArg(4), chain.getArg(5)});
            });
            hook(homeLayout, chain -> {
                Object previous = homeDecoration.get();
                homeDecoration.set(chain.getThisObject());
                try {
                    return chain.proceed();
                } finally {
                    if (previous == null) homeDecoration.remove(); else homeDecoration.set(previous);
                }
            });
        });
    }
}
