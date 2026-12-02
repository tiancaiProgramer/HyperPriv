package io.github.hyperpriv;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.WindowManager;

/** Draw the explicitly bottom-aligned handle inside the bottom navigation window's overlay. */
final class NavigationEdgePill extends Drawable implements View.OnAttachStateChangeListener,
        ViewTreeObserver.OnPreDrawListener {
    private final View handle, root;
    private final Runnable onRemove;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] handleLocation = new int[2], rootLocation = new int[2];
    private float halfWidth, thickness, radius, center;
    private int color;

    static boolean canDraw(View handle) {
        View root = handle.getRootView();
        if (!handle.isAttachedToWindow() || root.getHeight() <= 0
                || !(root.getLayoutParams() instanceof WindowManager.LayoutParams)) return false;
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) root.getLayoutParams();
        return (lp.gravity & Gravity.VERTICAL_GRAVITY_MASK) == Gravity.BOTTOM && lp.height > 0;
    }

    NavigationEdgePill(View handle, Runnable onRemove) {
        this.handle = handle;
        root = handle.getRootView();
        this.onRemove = onRemove;
        root.getOverlay().add(this);
        handle.addOnAttachStateChangeListener(this);
        root.getViewTreeObserver().addOnPreDrawListener(this);
    }

    void update(float halfWidth, float thickness, float radius, int color) {
        if (this.halfWidth == halfWidth && this.thickness == thickness && this.radius == radius
                && this.color == color) return;
        this.halfWidth = halfWidth;
        this.thickness = thickness;
        this.radius = radius;
        this.color = color;
        updateBounds();
        invalidateSelf();
    }

    @Override public boolean onPreDraw() {
        updateBounds();
        return true;
    }

    private void updateBounds() {
        handle.getLocationInWindow(handleLocation);
        root.getLocationInWindow(rootLocation);
        float x = handleLocation[0] - rootLocation[0] + handle.getWidth() / 2f;
        int bottom = root.getHeight();
        int left = (int)Math.floor(x - halfWidth), right = (int)Math.ceil(x + halfWidth);
        int top = (int)Math.floor(bottom - thickness);
        float alpha = handle.isShown() ? 1f : 0f;
        for (View v = handle; v != root && v != null && alpha > 0;
                v = v.getParent() instanceof View ? (View)v.getParent() : null) alpha *= v.getAlpha();
        int tinted = (color & 0x00ffffff) | (Math.round(Color.alpha(color) * alpha) << 24);
        Rect bounds = getBounds();
        boolean moved = bounds.left != left || bounds.top != top || bounds.right != right || bounds.bottom != bottom;
        if (moved) invalidateSelf();
        if (moved || x != center || tinted != paint.getColor()) {
            center = x;
            paint.setColor(tinted);
            setBounds(left, top, right, bottom);
            invalidateSelf();
        }
    }

    @Override public void draw(Canvas canvas) {
        float bottom = getBounds().bottom;
        canvas.drawRoundRect(center - halfWidth, bottom - thickness, center + halfWidth, bottom, radius, radius, paint);
    }

    void remove() {
        if (root.getViewTreeObserver().isAlive()) root.getViewTreeObserver().removeOnPreDrawListener(this);
        handle.removeOnAttachStateChangeListener(this);
        root.getOverlay().remove(this);
        onRemove.run();
    }

    @Override public void onViewAttachedToWindow(View view) {}
    @Override public void onViewDetachedFromWindow(View view) { remove(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    @Override public void setAlpha(int alpha) {}
    @Override public void setColorFilter(ColorFilter filter) {}
}
