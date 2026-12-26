/* Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;

final class CallPlayerPanels {
    static int gap() {
        return dp(BaseFragmentSimpleGlass.PILLS_GAP_DP);
    }

    private static final class Surface {
        final RectF rect = new RectF();
        final Path path = new Path();
        float radius;
        float appliedRadius = -1;
        BlurredBackgroundDrawable glass;

        void clear() {
            if (glass != null) glass.setAlpha(0);
            glass = null;
            appliedRadius = -1;
        }

        void set(float left, float top, float right, float bottom, int maxRadius, float alpha) {
            path.rewind();
            rect.set(left, top, right, bottom);
            if (rect.isEmpty() || alpha <= 0f) {
                rect.setEmpty();
                if (glass != null) glass.setAlpha(0);
                return;
            }
            radius = Math.min(maxRadius, Math.min(rect.width(), rect.height()) * .5f);
            path.addRoundRect(rect, radius, radius, Path.Direction.CW);
            if (glass == null) return;
            final int p = dp(7);
            glass.setBounds(Math.round(left) - p, Math.round(top) - p, Math.round(right) + p, Math.round(bottom) + p);
            if (radius != appliedRadius) {
                glass.setRadius(radius);
                appliedRadius = radius;
            }
            glass.setAlpha(Math.round(alpha * 255f));
        }

        boolean contains(float x, float y) {
            if (!rect.contains(x, y)) return false;
            float dx = Math.max(0, Math.abs(x - rect.centerX()) - (rect.width() * .5f - radius));
            float dy = Math.max(0, Math.abs(y - rect.centerY()) - (rect.height() * .5f - radius));
            return dx * dx + dy * dy <= radius * radius;
        }
    }

    private final AnimatedLinearLayout panel;
    private BlurredBackgroundDrawableViewFactory factory;
    private final Surface above = new Surface();
    private final Surface player = new Surface();
    private final Surface below = new Surface();
    private View next;
    private FragmentContextView call;
    private boolean split;
    private float sharedTop;
    private float callBottom;
    private float playerHeight;

    CallPlayerPanels(AnimatedLinearLayout panel) {
        this.panel = panel;
    }

    void attach(FragmentContextView view) {
        call = view;
        view.attachCallPlayer(panel, this);
    }

    void setBackground(BlurredBackgroundDrawable source, BlurredBackgroundDrawableViewFactory factory) {
        if (above.glass == source && this.factory == factory) return;
        if (above.glass != source) above.clear();
        player.clear();
        below.clear();
        this.factory = factory;
        above.glass = source;
    }

    private void prepare(Surface surface) {
        if (surface.glass == null && above.glass != null) {
            surface.glass = (factory == null
                    ? BlurredBackgroundDrawableViewFactory.createDrawable(above.glass.getSource())
                    : factory.create(panel)).setColorProvider(above.glass.getColorProvider()).setPadding(dp(7));
        }
    }

    boolean layout(Path sharedClip, int maxRadius) {
        final var slot = panel.getSeparatedEntry();
        final float offset = panel.getSharedBackgroundOffset();
        split = slot != null && slot.getVisibility() > 0 && offset >= 0;
        if (!split) {
            above.appliedRadius = -1;
            setPlayerHeight(0f);
            if (player.glass != null) player.glass.setAlpha(0);
            if (below.glass != null) below.glass.setAlpha(0);
            return false;
        }
        final int top = panel.getPaddingTop();
        sharedTop = top + offset;
        final float height = panel.getMetadata().getTotalHeight();
        final float end = top + height;
        final float left = panel.getPaddingLeft();
        final float right = panel.getMeasuredWidth() - panel.getPaddingRight();
        final float visibility = slot.getVisibility();
        final float cut = Math.min(end, top + slot.getRectF().top);
        final float start = cut + slot.getSpacingStart() * visibility;
        float after = end;
        next = null;
        float beforeAlpha = 0, afterAlpha = 0;
        for (int i = 0; i < panel.getEntriesCount(); i++) {
            final var other = panel.getEntry(i);
            final View child = other.item.view;
            if (other == slot || other.getVisibility() <= 0 || child instanceof AnimatedLinearLayout.IndependentPanel) continue;
            if (panel.isAfterSeparated(other.item)) {
                afterAlpha = Math.max(afterAlpha, other.getVisibility());
                final float y = top + other.getRectF().top;
                if (y <= after) {
                    after = y;
                    next = child;
                }
            } else {
                beforeAlpha = Math.max(beforeAlpha, other.getVisibility());
            }
        }
        final float h = slot.item.getHeight();
        final float trailing = Math.max(0f, slot.getRectF().height() - slot.getSpacingStart() - h) * visibility;
        final float bottom = Math.min(start + h, after - trailing);
        prepare(player);
        if (next != null) prepare(below);
        syncOffsets();
        final int topRadius = call != null && call.isCallStyle() ? dp(18) : maxRadius;
        callBottom = Math.min(cut, after);
        above.set(left, sharedTop, right, callBottom, topRadius, beforeAlpha);
        player.set(left, start, right, bottom, dp(18), visibility);
        below.set(left, after, right, end, maxRadius, afterAlpha);
        setPlayerHeight(player.rect.height());
        sharedClip.rewind();
        sharedClip.addPath(above.path);
        sharedClip.addPath(below.path);
        return true;
    }

    void updateColors() {
        if (player.glass != null) player.glass.updateColors();
        if (below.glass != null) below.glass.updateColors();
    }

    void syncOffsets() {
        if (above.glass == null) return;
        final float x = above.glass.getSourceOffsetX();
        final float y = above.glass.getSourceOffsetY();
        if (player.glass != null) player.glass.setSourceOffset(x, y);
        if (below.glass != null) below.glass.setSourceOffset(x, y);
    }

    void draw(Canvas canvas) {
        if (!split) return;
        syncOffsets();
        if (player.glass != null) player.glass.draw(canvas);
        if (below.glass != null) below.glass.draw(canvas);
    }

    boolean skipDivider(View child) {
        return split && (panel.isSeparated(child) || child == next);
    }

    Path clipFor(View child, Path shared) {
        return split && panel.isSeparated(child) ? player.path : shared;
    }

    static int contentAlpha(float height) {
        return Math.max(0, Math.min(255, Math.round(255f * (height - dp(18)) / dp(12))));
    }

    private void setPlayerHeight(float height) {
        if (playerHeight == height) return;
        final boolean wasVisible = controlsVisible();
        playerHeight = height;
        if (call != null) call.onPlayerHeightChanged(wasVisible != controlsVisible());
    }

    boolean controlsVisible() {
        return contentAlpha(playerHeight) > 0;
    }

    float callBottom(float fallback) {
        return split ? Math.min(fallback, callBottom) : fallback;
    }

    float playerHeight() {
        return playerHeight;
    }

    boolean containsPlayer(float x, float y) {
        return split && player.contains(x, y);
    }

    boolean backgroundHit(MotionEvent event) {
        if (event.getActionMasked() != MotionEvent.ACTION_DOWN || above.glass == null) return false;
        final float x = event.getX();
        final float y = event.getY();
        if (split) return contains(x, y);
        return panel.getSharedBackgroundOffset() >= 0 && above.glass.getBounds().contains((int) x, (int) y);
    }

    private boolean contains(float x, float y) {
        return above.contains(x, y) || player.contains(x, y) || below.contains(x, y);
    }

    boolean outside(MotionEvent event) {
        if (!split) return false;
        int action = event.getActionMasked();
        if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_POINTER_DOWN) return false;
        float x = event.getX(event.getActionIndex());
        float y = event.getY(event.getActionIndex());
        if (sharedTop > panel.getPaddingTop() && y < sharedTop) return false;
        if (above.contains(x, y) && call != null && call.isCallStyle() && call.getParent() instanceof View holder) {
            float top = holder.getY();
            if (y >= top) {
                float radius = Math.min(dp(18), (above.rect.bottom - top) / 2f);
                float dx = Math.max(0, Math.abs(x - above.rect.centerX()) - (above.rect.width() * .5f - radius));
                float dy = Math.max(0, top + radius - y);
                return dx * dx + dy * dy > radius * radius;
            }
        }
        return !contains(x, y);
    }
}
