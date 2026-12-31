/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.icons.ControlIconStyle;
import app.nimarkogram.messenger.icons.SettingsIcon;
import app.nimarkogram.messenger.utils.VibrateUtils;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.View;

import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.accessibility.AccessibilityNodeProviderCompat;
import androidx.customview.widget.ExploreByTouchHelper;

import java.util.List;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.utils.roundvideo.RoundVideoShapes;

public class VideoMessageShapeIsland extends View {

    public interface Listener {
        void onShapeSelected(int shape);

        default void onOpenChanged(float openWidthPx, boolean open) {}

        default void onWidthChanged(float widthPx) {}
    }

    public static final int CLOSED_DP = 44, OPEN_DP = 160;

    private final ControlIconStyle style = new ControlIconStyle();
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path[] outlines = new Path[RoundVideoShapes.COUNT];
    private float outlineDensity;
    private BlurredBackgroundDrawable glass;
    private Listener listener;
    private int selected;
    private boolean open;
    private float openK, openV;
    private long lastMs;
    private final Runnable widthFrame = this::stepWidth;
    private int idle = 0xFF404040, accent = 0xFF2C9BF0;
    private static final int PICKER = RoundVideoShapes.COUNT;
    private static final int[] LABELS = {
            R.string.NM_RoundShapeCircle, R.string.NM_RoundShapeHeart,
            R.string.NM_RoundShapeHexagon, R.string.NM_RoundShapeSquircle
    };
    private final AccessibilityManager accessibility;
    private final ShapeHelper shapeHelper;
    private final Paint focusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Runnable closeRunnable = () -> setOpen(false);
    private boolean trackingTouch, keyboardInput;

    public VideoMessageShapeIsland(Context context) {
        super(context);
        accessibility = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shapeHelper = new ShapeHelper(this);
        ViewCompat.setAccessibilityDelegate(this, shapeHelper);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) setDefaultFocusHighlightEnabled(false);
        focusPaint.setStyle(Paint.Style.STROKE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(AndroidUtilities.dpf2(1.6f));
        stroke.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setGlass(BlurredBackgroundDrawable glass) {
        this.glass = glass;
        invalidate();
    }

    public void setColors(int idle, int accent) {
        this.idle = idle;
        this.accent = accent;
        invalidate();
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setSelected(int shape) {
        int value = shape >= 0 && shape < RoundVideoShapes.COUNT ? shape : RoundVideoShapes.CIRCLE;
        if (selected == value) return;
        selected = value;
        shapeHelper.invalidateRoot();
        invalidate();
    }

    public int getSelectedShape() {
        return selected;
    }

    public boolean isOpen() {
        return open;
    }

    public void setOpen(boolean open) {
        if (this.open == open) return;
        trackingTouch = false;
        this.open = open;
        removeCallbacks(widthFrame);
        if (!ControlIconStyle.animationsEnabled() || !isShown() || exploring() || keyboardFocus()) {
            openK = open ? 1f : 0f;
            openV = 0;
        } else {
            postOnAnimation(widthFrame);
        }
        lastMs = 0;
        shapeHelper.invalidateRoot();
        int target = open ? selected : PICKER;
        if (keyboardFocus()) shapeHelper.requestKeyboardFocusForVirtualView(target);
        int focused = shapeHelper.getAccessibilityFocusedVirtualViewId();
        if (focused != ExploreByTouchHelper.INVALID_ID && !valid(focused)) {
            AccessibilityNodeProviderCompat provider = shapeHelper.getAccessibilityNodeProvider(this);
            provider.performAction(focused, AccessibilityNodeInfoCompat.ACTION_CLEAR_ACCESSIBILITY_FOCUS, null);
            if (available() && isShown()) provider.performAction(target, AccessibilityNodeInfoCompat.ACTION_ACCESSIBILITY_FOCUS, null);
        }
        scheduleClose(4000);
        invalidate();
        if (listener != null) {
            listener.onOpenChanged(openWidth(), open);
            listener.onWidthChanged(currentWidth());
        }
    }

    public float currentWidth() {
        return AndroidUtilities.dp(CLOSED_DP) + (openWidth() - AndroidUtilities.dp(CLOSED_DP)) * openK;
    }

    private float openWidth() {
        int available = getWidth() - 2 * AndroidUtilities.dp(3);
        return available > 0 ? Math.min(AndroidUtilities.dp(OPEN_DP), available) : AndroidUtilities.dp(OPEN_DP);
    }

    private boolean keyboardFocus() {
        return isFocused() && keyboardInput;
    }

    private boolean exploring() {
        return accessibility != null && accessibility.isTouchExplorationEnabled();
    }

    private void scheduleClose(long delay) {
        removeCallbacks(closeRunnable);
        if (open && !exploring() && !keyboardFocus()) postDelayed(closeRunnable, delay);
    }

    @Override
    protected void onDetachedFromWindow() {
        trackingTouch = false;
        finishWidthAnimation();
        removeCallbacks(closeRunnable);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (open) scheduleClose(4000);
    }

    private float shapeCenter(int i, float width) {
        final float right = getWidth() - AndroidUtilities.dp(3);
        final float closed = right - AndroidUtilities.dp(CLOSED_DP) / 2f;
        final float inset = Math.min(AndroidUtilities.dp(5) + AndroidUtilities.dp(34) / 2f,
                Math.max(0, (openWidth() - AndroidUtilities.dp(72)) / 2f));
        final float opened = right - width + inset + (width - 2 * inset) * ((float) i / (RoundVideoShapes.COUNT - 1));
        return closed + (opened - closed) * openK;
    }

    private Path outline(int shape) {
        if (outlineDensity != AndroidUtilities.density) {
            outlineDensity = AndroidUtilities.density;
            java.util.Arrays.fill(outlines, null);
        }
        if (outlines[shape] == null) {
            float radius = switch (shape) {
                case RoundVideoShapes.HEART -> 9.65f;
                case RoundVideoShapes.HEXAGON -> 9.1f;
                case RoundVideoShapes.SQUIRCLE -> 9.45f;
                default -> 8.65f;
            };
            Path icon = outlines[shape] = new Path();
            RoundVideoShapes.outline(icon, RoundVideoShapes.profile(shape), 0, 0, AndroidUtilities.dpf2(radius));
        }
        return outlines[shape];
    }

    void freezeForSend() {
        trackingTouch = false;
        removeCallbacks(closeRunnable);
        removeCallbacks(widthFrame);
        openV = 0f;
    }

    void finishWidthAnimation() {
        removeCallbacks(widthFrame);
        openK = open ? 1f : 0f;
        openV = 0f;
    }

    private void stepWidth() {
        final long now = SystemClock.uptimeMillis();
        final float dt = lastMs == 0 ? 1f / 60f : Math.min(0.033f, (now - lastMs) / 1000f);
        lastMs = now;
        final float w0 = (float) (2 * Math.PI / 0.38f), target = open ? 1f : 0f;
        openV += (w0 * w0 * (target - openK) - 2f * 0.8f * w0 * openV) * dt;
        openK += openV * dt;
        final boolean moving = Math.abs(openK - target) > 0.001f || Math.abs(openV) > 0.01f;
        if (!moving) {
            openK = target;
            openV = 0;
        }
        if (moving) postOnAnimation(widthFrame);
        if (listener != null) listener.onWidthChanged(currentWidth());
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float h = AndroidUtilities.dp(CLOSED_DP), inset = AndroidUtilities.dp(3);
        final float width = currentWidth();
        final float right = getWidth() - inset;
        final float top = (getHeight() - h) / 2f;
        if (glass != null) {
            glass.setRadius(h / 2f);
            glass.setBounds((int) (right - width), (int) top, (int) right, (int) (top + h));
            glass.draw(canvas);
        }
        final float cy = top + h / 2f;
        final int pack = SettingsIcon.appliedPack(getResources());
        final boolean liquid = pack == AppConfig.ICON_REPLACE_LIQUID_GLASS;
        final boolean plumpy = pack == AppConfig.ICON_REPLACE_PLUMPY;
        final boolean custom = liquid || plumpy || pack == AppConfig.ICON_REPLACE_SOLAR;
        final float k = Math.max(0f, Math.min(1f, openK));
        stroke.setStrokeWidth(AndroidUtilities.dpf2(plumpy ? 2f : liquid ? 1.8f : custom ? 1.7f : 1.6f));
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < RoundVideoShapes.COUNT; i++) {
                final boolean isSel = i == selected;
                if ((pass == 1) != isSel) continue;
                final float x = shapeCenter(i, width);
                final float alpha = isSel ? 1f : Math.max(0f, Math.min(1f, openK * 1.4f - 0.2f));
                if (alpha <= 0) continue;
                final Path icon;
                if (custom) {
                    icon = outline(i);
                    canvas.save();
                    canvas.translate(x, cy);
                } else {
                    final float r = AndroidUtilities.dpf2(8.7f);
                    RoundVideoShapes.outline(path, RoundVideoShapes.profile(i), x, cy, i == RoundVideoShapes.HEXAGON ? r * 0.9f : r);
                    icon = path;
                }
                float chosen = isSel ? k : 0f;
                if ((liquid || plumpy) && chosen < 1f) {
                    fill.setColor(idle);
                    fill.setAlpha((int) ((liquid ? 52 : 86) * alpha * (1f - chosen)));
                    canvas.drawPath(icon, fill);
                }
                if (chosen > 0.02f) {
                    fill.setColor(accent);
                    fill.setAlpha((int) (255 * chosen));
                    canvas.drawPath(icon, fill);
                }
                stroke.setColor(isSel ? ColorUtils.blendARGB(idle, accent, chosen) : idle);
                stroke.setAlpha((int) (255 * alpha));
                if (liquid && chosen == 0) {
                    float r = AndroidUtilities.dpf2(9f);
                    style.glass(stroke, pack, -r, r);
                } else {
                    stroke.setShader(null);
                }
                canvas.drawPath(icon, stroke);
                if (custom) canvas.restore();
            }
        }
        if (keyboardFocus() && !exploring()) {
            int id = shapeHelper.getKeyboardFocusedVirtualViewId();
            if (valid(id)) {
                focusPaint.setColor(accent);
                focusPaint.setStrokeWidth(AndroidUtilities.dpf2(1.5f));
                float x = id == PICKER ? right - h / 2f : shapeCenter(id, width);
                float r = id == PICKER ? h / 2f - AndroidUtilities.dp(3) : AndroidUtilities.dpf2(14);
                canvas.drawCircle(x, cy, r, focusPaint);
            }
        }
    }

    @Override
    public void setEnabled(boolean enabled) {
        if (enabled == isEnabled()) return;
        super.setEnabled(enabled);
        if (!enabled) trackingTouch = false;
        if (shapeHelper != null) shapeHelper.invalidateRoot();
    }

    private boolean available() {
        return isEnabled() && getVisibility() == VISIBLE && getAlpha() > .01f;
    }

    private boolean valid(int id) {
        return open ? id >= 0 && id < RoundVideoShapes.COUNT : id == PICKER;
    }

    private int edge(int i) {
        float width = currentWidth();
        if (i == 0) return Math.max(0, getWidth() - AndroidUtilities.dp(3) - Math.round(width) - AndroidUtilities.dp(4));
        if (i == RoundVideoShapes.COUNT) return getWidth();
        return Math.round((shapeCenter(i - 1, width) + shapeCenter(i, width)) * .5f);
    }

    private int hit(float x, float y) {
        if (!available() || y < 0 || y >= getHeight() || x < edge(0) || x >= getWidth()) {
            return ExploreByTouchHelper.INVALID_ID;
        }
        if (!open) return PICKER;
        int i = 0;
        while (i + 1 < RoundVideoShapes.COUNT && x >= edge(i + 1)) i++;
        return i;
    }

    private boolean activate(int id) {
        if (!valid(id) || !available()) return false;
        trackingTouch = false;
        if (id == PICKER || id == selected) {
            setOpen(id == PICKER);
        } else {
            selected = id;
            if (listener != null) listener.onShapeSelected(id);
            if (selected != id) return false;
            VibrateUtils.performHaptic(this, HapticFeedbackConstants.KEYBOARD_TAP);
            scheduleClose(2800);
            invalidate();
            shapeHelper.invalidateRoot();
            shapeHelper.sendEventForVirtualView(id, AccessibilityEvent.TYPE_VIEW_SELECTED);
        }
        return true;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            keyboardInput = false;
            trackingTouch = hit(event.getX(), event.getY()) != ExploreByTouchHelper.INVALID_ID;
            return trackingTouch;
        }
        if (!trackingTouch) return false;
        if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1) {
            trackingTouch = false;
        } else if (action == MotionEvent.ACTION_UP) {
            trackingTouch = false;
            int id = hit(event.getX(), event.getY());
            if (id != ExploreByTouchHelper.INVALID_ID) {
                if (open && openK * 1.4f <= .2f) setOpen(false);
                else activate(id);
            }
        }
        return true;
    }

    @Override
    protected boolean dispatchHoverEvent(MotionEvent event) {
        return shapeHelper.dispatchHoverEvent(event) || super.dispatchHoverEvent(event);
    }

    @Override
    protected void onFocusChanged(boolean gain, int direction, Rect previous) {
        super.onFocusChanged(gain, direction, previous);
        if (shapeHelper == null) return;
        keyboardInput = gain && !isInTouchMode();
        if (gain) shapeHelper.requestKeyboardFocusForVirtualView(open ? selected : PICKER);
        else shapeHelper.onFocusChanged(false, direction, previous);
        scheduleClose(4000);
        invalidate();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (!available()) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            keyboardInput = true;
            removeCallbacks(closeRunnable);
        }
        int key = event.getKeyCode();
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.hasNoModifiers()) {
            if (key == KeyEvent.KEYCODE_ESCAPE && open) {
                setOpen(false);
                return true;
            }
            if (key == KeyEvent.KEYCODE_SPACE || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_DPAD_CENTER) {
                int id = shapeHelper.getKeyboardFocusedVirtualViewId();
                if (valid(id)) return event.getRepeatCount() != 0 || activate(id);
            }
        }
        return shapeHelper.dispatchKeyEvent(event) || super.dispatchKeyEvent(event);
    }

    private final class ShapeHelper extends ExploreByTouchHelper {
        ShapeHelper(View host) {
            super(host);
        }

        @Override
        protected int getVirtualViewAt(float x, float y) {
            return hit(x, y);
        }

        @Override
        protected void getVisibleVirtualViews(List<Integer> out) {
            if (!available()) return;
            if (open) {
                for (int i = 0; i < RoundVideoShapes.COUNT; i++) out.add(i);
            } else {
                out.add(PICKER);
            }
        }

        @Override
        protected void onPopulateNodeForVirtualView(int id, AccessibilityNodeInfoCompat node) {
            boolean picker = id == PICKER;
            boolean enabled = available() && valid(id);
            int index = id >= 0 && id < RoundVideoShapes.COUNT ? id : selected;
            String shape = LocaleController.getString(LABELS[index]);
            node.setClassName(picker ? "android.widget.Button" : "android.widget.RadioButton");
            node.setContentDescription(picker ? LocaleController.getString(R.string.NM_RoundShapePicker) + ", " + shape : shape);
            node.setBoundsInParent(new Rect(edge(picker ? 0 : index), 0,
                    edge(picker ? RoundVideoShapes.COUNT : index + 1), getHeight()));
            node.setEnabled(enabled);
            node.setClickable(enabled);
            node.setCheckable(!picker);
            node.setChecked(!picker && id == selected);
            if (enabled) node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK);
        }

        @Override
        protected boolean onPerformActionForVirtualView(int id, int action, Bundle args) {
            return action == AccessibilityNodeInfoCompat.ACTION_CLICK && isShown() && activate(id);
        }

        @Override
        protected void onVirtualViewKeyboardFocusChanged(int id, boolean focused) {
            invalidate();
        }
    }
}
