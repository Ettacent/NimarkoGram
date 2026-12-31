/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components.chat.layouts;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

import androidx.annotation.NonNull;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.FilterTabsView;
import org.telegram.ui.Components.NewsHeaderGradient;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.BlurredBackgroundWithFadeDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.utils.glass.source.GlassSourceColor;
import java.util.HashSet;

public class ChatActivityFadeView extends View implements Theme.Colorable {
    private BlurredBackgroundWithFadeDrawable fadeDrawableTop;
    private BlurredBackgroundWithFadeDrawable fadeDrawableBottom;
    private int fadeZoneTop, fadeZoneBottom;

    public ChatActivityFadeView(Context context) {
        super(context);
    }

    private GlassSourceColor sourceColor;
    private BlurredBackgroundDrawableViewFactory factory;
    private int colorKey;

    public void setupColorKey(int colorKey) {
        this.colorKey = colorKey;
        if (sourceColor == null) {
            sourceColor = new GlassSourceColor();
            sourceColor.setColor(Theme.getColor(colorKey, resourcesProvider));
            factory = new BlurredBackgroundDrawableViewFactory(sourceColor);
            setup(factory);
        }
    }

    public void setup(BlurredBackgroundDrawableViewFactory factory) {
        setup(factory, null);
    }

    public void setup(BlurredBackgroundDrawableViewFactory factory, BlurredBackgroundColorProvider colorProvider) {
        fadeDrawableTop = new BlurredBackgroundWithFadeDrawable(factory.create(this).setColorProvider(colorProvider));
        fadeDrawableTop.setFadeHeight(-dp(30), true);

        fadeDrawableBottom = new BlurredBackgroundWithFadeDrawable(factory.create(this).setColorProvider(colorProvider));
        fadeDrawableBottom.setFadeHeight(dp(30), true);
    }

    public void setFadeHeightTop(int height, boolean opacity) {
        fadeDrawableTop.setFadeHeight(-height, opacity);
    }

    public void setFadeHeightTop(int height) {
        fadeDrawableTop.setFadeHeight(-height, true);
    }

    public void setFadeHeightBottom(int height) {
        setFadeHeightBottom(height, true);
    }

    public void setFadeHeightBottom(int height, boolean opacity) {
        fadeDrawableBottom.setFadeHeight(height, opacity);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateFeedPhotoFloor();
        checkBounds();
    }

    private static final int FEED_EDGE_ALPHA = Color.alpha(NewsHeaderGradient.topColor(Color.BLACK));
    private static final float[] STATUS_ICON_COLUMNS = {1f / 12, 0.25f, 0.75f, 11f / 12};
    private NewsHeaderGradient feedEdgeGradient;
    private int feedEdgeColor;
    private int feedEdgeRampHeight;
    private boolean feedNewsStatusEdge;

    private Bitmap feedEdgePhoto;
    private int feedEdgePhotoGeneration, feedEdgePhotoFloor;

    public void setFeedStatusEdge(boolean enabled, int paper, Bitmap photo, boolean newsStyle) {
        if (!enabled) {
            if (feedEdgeGradient != null) {
                feedEdgeGradient = null;
                feedEdgePhoto = null;
                feedEdgePhotoFloor = 0;
                feedNewsStatusEdge = false;
                invalidate();
            }
            return;
        }
        int generation = photo == null || photo.isRecycled() ? 0 : photo.getGenerationId();
        if (feedEdgeGradient != null && feedEdgeColor == paper && feedEdgePhoto == photo
                && feedEdgePhotoGeneration == generation && feedNewsStatusEdge == newsStyle) return;
        if (feedEdgeGradient == null || feedNewsStatusEdge != newsStyle) {
            feedEdgeGradient = new NewsHeaderGradient(newsStyle);
        }
        feedNewsStatusEdge = newsStyle;
        feedEdgeColor = paper;
        feedEdgePhoto = photo;
        feedEdgePhotoGeneration = generation;
        updateFeedPhotoFloor();
        invalidate();
    }

    private void updateFeedPhotoFloor() {
        feedEdgePhotoFloor = 0;
        Bitmap photo = feedEdgePhoto;
        int inset = fadeZoneTop - feedEdgeRampHeight;
        if (photo == null || photo.isRecycled() || inset <= 0 || getWidth() <= 0 || getHeight() <= 0) return;

        int w = photo.getWidth(), h = photo.getHeight();
        float scale = Math.max(getWidth() / (float) w, getHeight() / (float) h);
        float left = (w - getWidth() / scale) / 2f, top = (h - getHeight() / scale) / 2f;
        int[] samples = new int[8];
        for (int i = 0; i < samples.length; i++) {
            float column = STATUS_ICON_COLUMNS[i % STATUS_ICON_COLUMNS.length];
            int x = Math.min(w - 1, Math.max(0, (int) (left + getWidth() * column / scale)));
            int y = Math.min(h - 1, Math.max(0, (int) (top + inset * ((1 + i / 4) / 3f) / scale)));
            samples[i] = ColorUtils.compositeColors(photo.getPixel(x, y), feedEdgeColor);
        }
        int icon = useDarkFeedStatusIcons(feedEdgeColor) ? Color.BLACK : Color.WHITE;
        int tint = 0;
        while (tint < FEED_EDGE_ALPHA && !keepsFeedIconContrast(icon, feedEdgeColor, tint, samples)) {
            tint++;
        }
        if (tint > 0) tint = Math.min(FEED_EDGE_ALPHA, tint + 16);
        feedEdgePhotoFloor = (tint * 255 + FEED_EDGE_ALPHA - 1) / FEED_EDGE_ALPHA;
    }

    private static boolean keepsFeedIconContrast(int icon, int tintColor, int tint, int[] samples) {
        final boolean lightIcons = icon == Color.WHITE;
        for (int sample : samples) {
            int protectedColor = feedPhotoBackdrop(tintColor, tint, sample, lightIcons);
            if (ColorUtils.calculateContrast(icon, protectedColor) < 3.0) return false;
        }
        return true;
    }

    private static int feedPhotoBackdrop(int paper, int alpha, int sample, boolean lightIcons) {
        int rounding = lightIcons ? 254 : 0;
        int remaining = 255 - alpha;
        return Color.rgb((Color.red(paper) * alpha + Color.red(sample) * remaining + rounding) / 255,
                (Color.green(paper) * alpha + Color.green(sample) * remaining + rounding) / 255,
                (Color.blue(paper) * alpha + Color.blue(sample) * remaining + rounding) / 255);
    }

    public static boolean useDarkFeedStatusIcons(int paper) {
        return ColorUtils.calculateContrast(Color.BLACK, paper) >= ColorUtils.calculateContrast(Color.WHITE, paper);
    }

    public static int feedEdgeHeight(int inset, boolean newsStyle) {
        return inset <= 0 ? 0 : inset + (newsStyle ? feedContentTailHeight() : feedEdgeRamp());
    }

    private static int feedContentTailHeight() {
        return ActionBar.getCurrentActionBarHeight() + dp(16);
    }

    private static int feedEdgeRamp() {
        final int tabHeight = dp(FilterTabsView.TABS_HEIGHT_DP) + 2 * dp(7);
        return (ActionBar.getCurrentActionBarHeight() - tabHeight) / 2 + dp(6.666f);
    }

    private void drawTop(Canvas canvas) {
        if (feedEdgeGradient == null) {
            fadeDrawableTop.draw(canvas);
            return;
        }
        int opacity = fadeDrawableTop.getAlpha();
        if (!feedNewsStatusEdge) opacity = feedEdgePhotoFloor * opacity / 255;
        feedEdgeGradient.draw(canvas, getWidth(), fadeZoneTop, feedEdgeColor, opacity, feedEdgeRampHeight);
    }

    public void setFadeZoneTop(int height) {
        final int ramp = feedEdgeGradient == null ? 0 : feedNewsStatusEdge ? feedContentTailHeight() + dp(6) : feedEdgeRamp();
        if (fadeZoneTop != height || feedEdgeRampHeight != ramp) {
            fadeZoneTop = height;
            feedEdgeRampHeight = ramp;
            updateFeedPhotoFloor();
            checkBounds();
            invalidate();
        }
    }

    public void setFadeZoneBottom(int height) {
        if (fadeZoneBottom != height) {
            fadeZoneBottom = height;
            checkBounds();
            invalidate();
        }
    }

    public void setFadeTopAlpha(int alpha) {
        if (fadeDrawableTop.getAlpha() != alpha) {
            fadeDrawableTop.setAlpha(alpha);
            invalidate();
        }
    }

    public void drawForHandoff(@NonNull Canvas canvas, float alpha) {
        alpha = Math.max(0f, Math.min(1f, alpha));
        if (alpha <= 0f || fadeDrawableTop == null || fadeDrawableBottom == null) {
            return;
        }
        final int topAlpha = fadeDrawableTop.getAlpha();
        final int bottomAlpha = fadeDrawableBottom.getAlpha();
        try {
            fadeDrawableTop.setAlpha(Math.round(topAlpha * alpha));
            fadeDrawableBottom.setAlpha(Math.round(bottomAlpha * alpha));
            drawTop(canvas);
            fadeDrawableBottom.draw(canvas);
        } finally {
            fadeDrawableTop.setAlpha(topAlpha);
            fadeDrawableBottom.setAlpha(bottomAlpha);
        }
    }

    private void checkBounds() {
        fadeDrawableTop.setBounds(0, 0, getMeasuredWidth(), fadeZoneTop);
        fadeDrawableBottom.setBounds(0, getMeasuredHeight() - fadeZoneBottom, getMeasuredWidth(), getMeasuredHeight());
        overlayShaderTop = overlayShaderBottom = null;
    }

    private int overlayColor;
    private final Paint overlayPaint = new Paint();
    private Shader overlayShaderTop, overlayShaderBottom;

    private Theme.ResourcesProvider resourcesProvider;

    public void setResourcesProvider(Theme.ResourcesProvider resourcesProvider) {
        this.resourcesProvider = resourcesProvider;
        invalidate();
    }

    public void setOverlayColor(int color) {
        if (overlayColor != color) {
            overlayColor = color;
            overlayShaderTop = overlayShaderBottom = null;
            invalidate();
        }
    }

    private Shader createOverlayShader(boolean top) {
        final int edge = overlayColor;
        final int middle = ColorUtils.setAlphaComponent(overlayColor, Color.alpha(overlayColor) * 2 / 3);
        final int none = ColorUtils.setAlphaComponent(overlayColor, 0);
        if (top) {
            return new LinearGradient(0, 0, 0, fadeZoneTop, new int[]{edge, middle, none}, new float[]{0, 0.82f, 1}, Shader.TileMode.CLAMP);
        }
        final int y = getMeasuredHeight() - fadeZoneBottom;
        return new LinearGradient(0, y, 0, getMeasuredHeight(), new int[]{none, middle, edge}, new float[]{0, 0.18f, 1}, Shader.TileMode.CLAMP);
    }

    private void drawOverlay(Canvas canvas) {
        if (Color.alpha(overlayColor) == 0) {
            return;
        }
        if (feedEdgeGradient == null && fadeZoneTop > 0 && fadeDrawableTop.getAlpha() > 0) {
            if (overlayShaderTop == null) {
                overlayShaderTop = createOverlayShader(true);
            }
            overlayPaint.setShader(overlayShaderTop);
            overlayPaint.setAlpha(fadeDrawableTop.getAlpha());
            canvas.drawRect(0, 0, getMeasuredWidth(), fadeZoneTop, overlayPaint);
        }
        if (fadeZoneBottom > 0) {
            if (overlayShaderBottom == null) {
                overlayShaderBottom = createOverlayShader(false);
            }
            overlayPaint.setShader(overlayShaderBottom);
            overlayPaint.setAlpha(0xFF);
            canvas.drawRect(0, getMeasuredHeight() - fadeZoneBottom, getMeasuredWidth(), getMeasuredHeight(), overlayPaint);
        }
    }

    public void setIgnoreFastWay(boolean ignoreFastWay) {
        fadeDrawableTop.setIgnoreFastWay(ignoreFastWay);
        fadeDrawableBottom.setIgnoreFastWay(ignoreFastWay);
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (Theme.isCompactMode(resourcesProvider)) {
            if (feedEdgeGradient != null) drawTop(canvas);
            drawCompactFades(canvas);
        } else {
            drawTop(canvas);
            fadeDrawableBottom.draw(canvas);
        }
        drawOverlay(canvas);
    }

    private final Paint compactFadePaint = new Paint();
    private Shader compactShaderTop, compactShaderBottom;
    private int compactShaderMiddle;
    private int compactShaderColor, compactShaderTopHeight, compactShaderBottomHeight, compactShaderHeight;

    private static final float COMPACT_FADE_SHADE_DAY = .04f, COMPACT_FADE_SHADE_NIGHT = .04f, COMPACT_FADE_MIDDLE = .56f;

    private static int shaded(int color, float black) {
        final int a = Color.alpha(color);
        final int opaque = ColorUtils.setAlphaComponent(color, 0xFF);
        return ColorUtils.setAlphaComponent(ColorUtils.blendARGB(opaque, Color.BLACK, black), a);
    }

    private void drawCompactFades(Canvas canvas) {
        final int color = Theme.getColor(Theme.key_chat_compact_fadeEdge, resourcesProvider);
        final int middle = Theme.getColor(Theme.key_chat_compact_fadeMiddle, resourcesProvider);
        final int h = getMeasuredHeight();
        if (compactShaderTop == null || compactShaderColor != color || compactShaderMiddle != middle || compactShaderTopHeight != fadeZoneTop || compactShaderBottomHeight != fadeZoneBottom || compactShaderHeight != h) {
            compactShaderColor = color;
            compactShaderMiddle = middle;
            compactShaderTopHeight = fadeZoneTop;
            compactShaderBottomHeight = fadeZoneBottom;
            compactShaderHeight = h;
            final boolean dark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
            final float shade = dark ? COMPACT_FADE_SHADE_NIGHT : COMPACT_FADE_SHADE_DAY;
            final int[] colors = new int[] {
                shaded(color, shade),
                shaded(middle, shade * COMPACT_FADE_MIDDLE),
                ColorUtils.setAlphaComponent(middle, 0)
            };
            compactShaderTop = new LinearGradient(0, 0, 0, Math.max(1, fadeZoneTop), colors, new float[] { 0, .557f, 1 }, Shader.TileMode.CLAMP);
            compactShaderBottom = new LinearGradient(0, h, 0, h - Math.max(1, fadeZoneBottom), colors, new float[] { 0, .557f, 1 }, Shader.TileMode.CLAMP);
        }
        if (feedEdgeGradient == null && fadeZoneTop > 0 && fadeDrawableTop.getAlpha() > 0) {
            compactFadePaint.setShader(compactShaderTop);
            compactFadePaint.setAlpha(fadeDrawableTop.getAlpha());
            canvas.drawRect(0, 0, getMeasuredWidth(), fadeZoneTop, compactFadePaint);
        }
        if (fadeZoneBottom > 0) {
            compactFadePaint.setShader(compactShaderBottom);
            compactFadePaint.setAlpha(0xFF);
            canvas.drawRect(0, h - fadeZoneBottom, getMeasuredWidth(), h, compactFadePaint);
        }
    }

    @Override
    public void updateColors() {
        if (sourceColor != null && colorKey != -1) {
            sourceColor.setColor(Theme.getColor(colorKey, resourcesProvider));
        }
        invalidate();
    }
    @Override
    public void addColorKeys(HashSet<Integer> colors) {
        colors.add(colorKey);
        colors.add(Theme.key_chat_compact_fadeEdge);
        colors.add(Theme.key_chat_compact_fadeMiddle);
    }
}
