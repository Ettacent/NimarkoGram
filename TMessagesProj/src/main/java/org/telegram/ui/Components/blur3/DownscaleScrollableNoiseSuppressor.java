/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components.blur3;

import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.utils.RenderNodeEffects;
import org.telegram.messenger.utils.RectFMergeBounding;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.capture.IBlur3Capture;
import org.telegram.utils.glass.positions.GlassPositionsArray;

import java.util.ArrayList;
import java.util.List;

@RequiresApi(api = Build.VERSION_CODES.S)
public class DownscaleScrollableNoiseSuppressor {
    public enum CaptureFilter { NONE, BEFORE_DOWNSCALE }
    public boolean isLiquidGlassEnabled;
    public final boolean allowNoiseSuppress;
    private float scrollPhaseX, scrollPhaseY;
    private final boolean simpleMode;
    private final CaptureFilter captureFilter;
    private static final int CAPTURE_FILTER_PADDING = 16;
    private int k;
    private boolean modeGraphChanged;
    private boolean drawableGraphChanged;
    private boolean enhanced = app.nimarkogram.messenger.AppConfig.enhancedGlassBlur;
    public boolean didDrawableGraphChange() {
        return drawableGraphChanged;
    }

    public DownscaleScrollableNoiseSuppressor() {
        this(true, false);
    }

    public DownscaleScrollableNoiseSuppressor(boolean simple, boolean allowNoiseSuppress) {
        this(simple, allowNoiseSuppress, CaptureFilter.NONE);
    }

    public DownscaleScrollableNoiseSuppressor(boolean simple, boolean allowNoiseSuppress,
                                             CaptureFilter captureFilter) {
        isLiquidGlassEnabled = BlurredBackgroundDrawableViewFactory.isLiquidGlassEnabled();
        simpleMode = simple;
        this.captureFilter = captureFilter;
        k = isLiquidGlassEnabled || allowNoiseSuppress ? 1 : 8;

        this.allowNoiseSuppress = allowNoiseSuppress;
        resultRenderNodes = new RenderNode[3];
        for (int a = 0; a < resultRenderNodes.length; a++) {
            resultRenderNodes[a] = new RenderNode(null);
        }
    }

    private boolean isCaptureFilterEnabled() {
        return captureFilter == CaptureFilter.BEFORE_DOWNSCALE
                && !isLiquidGlassEnabled && !enhanced && k > 1;
    }

    private float captureFilterSigma() {
        return isCaptureFilterEnabled() ? k / 2f : 0f;
    }

    private float compensatedBlurRadius(float radius, int scale) {
        final float existingRadius = downscaleRadius(radius, scale);
        if (!isCaptureFilterEnabled()) return existingRadius;
        final float existingSigma = convertRadiusToSigma(existingRadius);
        final float prefilterSigma = captureFilterSigma() / scale;
        return convertSigmaToRadius((float) Math.sqrt(Math.max(0f,
                existingSigma * existingSigma - prefilterSigma * prefilterSigma)));
    }

    public static final int DRAW_GLASS = -2;
    public static final int DRAW_FROSTED_GLASS = -3;
    public static final int DRAW_FROSTED_GLASS_NO_SATURATION = -4;
    private void updateGlassMode() {
        final boolean enabled = BlurredBackgroundDrawableViewFactory.isLiquidGlassEnabled();
        final boolean nextEnhanced = app.nimarkogram.messenger.AppConfig.enhancedGlassBlur;
        if ((isLiquidGlassEnabled == enabled && enhanced == nextEnhanced) || recordingPos != null) {
            return;
        }
        final boolean wasCaptureFilterEnabled = isCaptureFilterEnabled();
        isLiquidGlassEnabled = enabled;
        enhanced = nextEnhanced;
        modeGraphChanged = true;
        final int nextScale = enabled || allowNoiseSuppress ? 1 : 8;
        final boolean captureScaleChanged = k != nextScale;
        k = nextScale;
        final boolean captureTopologyChanged = captureScaleChanged
                || wasCaptureFilterEnabled != isCaptureFilterEnabled();
        invalidateCapturePositions();
        for (SourcePart part : rectRenderNodes) {
            part.clearCaptureFilter();
            if (captureTopologyChanged) {
                part.renderNode.discardDisplayList();
            }
            part.setupEffects();
            if (part.renderNode.hasDisplayList()) {
                part.invalidate();
            }
        }
        final int width = resultRenderNodes[0].getWidth();
        final int height = resultRenderNodes[0].getHeight();
        for (RenderNode node : resultRenderNodes) {
            node.discardDisplayList();
        }
        if (!captureTopologyChanged && width > 0 && height > 0) {
            invalidateResultRenderNodes(width, height);
        }
    }

    public void draw(Canvas canvas, int index) {
        if (!canvas.isHardwareAccelerated()) {
            throw new IllegalStateException();
        }
        final int a = resolveInlineIndex(index);
        if (isDisplayListReadyAt(a)) {
            canvas.drawRenderNode(resultRenderNodes[a]);
        }
    }

    public void draw(Canvas canvas, RenderNode node) {
        if (!canvas.isHardwareAccelerated()) {
            throw new IllegalStateException();
        }
        if (node != null) {
            canvas.drawRenderNode(node);
        }
    }
    public boolean hasLostDisplayLists;
    private int resolveInlineIndex(int index) {
        updateGlassMode();
        if (!isLiquidGlassEnabled && simpleMode) {
            return 0;
        } else if (index == DRAW_GLASS) {
            return isLiquidGlassEnabled ? 0 : 1;
        } else if (index == DRAW_FROSTED_GLASS_NO_SATURATION) {
            return 2;
        } else if (index == DRAW_FROSTED_GLASS) {
            return 1;
        }
        return -1;
    }
    public boolean isDisplayListReady(int index) {
        return isDisplayListReadyAt(resolveInlineIndex(index));
    }

    public @Nullable RenderNode getReadyRenderNode(int index) {
        final int a = resolveInlineIndex(index);
        return isDisplayListReadyAt(a) ? resultRenderNodes[a] : null;
    }
    private boolean isDisplayListReadyAt(int a) {
        if (a < 0 || a >= resultRenderNodes.length || recordingPos != null || capturedPositionsGeneration != capturePositionsGeneration
                || rectRenderNodesCount == 0) return false;
        RenderNode result = resultRenderNodes[a];
        if (!result.hasDisplayList() || result.getWidth() <= 0 || result.getHeight() <= 0) {
            hasLostDisplayLists = true;
            return false;
        }
        for (int b = 0; b < rectRenderNodesCount; b++) {
            if (!rectRenderNodes.get(b).isReady()) {
                hasLostDisplayLists = true;
                return false;
            }
            RenderNode node = getRenderNode(a, b);
            if (!node.hasDisplayList() || node.getWidth() <= 0 || node.getHeight() <= 0) {
                hasLostDisplayLists = true;
                return false;
            }
        }
        return true;
    }
    public void invalidateCapturePositions() {
        capturePositionsGeneration++;
    }
    public void drawInline(Canvas canvas, int index) {
        final int a = resolveInlineIndex(index);
        if (!isDisplayListReadyAt(a)) return;

        for (int b = 0; b < rectRenderNodesCount; b++) {
            final SourcePart sourcePart = rectRenderNodes.get(b);
            if (canvas.quickReject(sourcePart.position.left, sourcePart.position.top, sourcePart.position.right, sourcePart.position.bottom)) {
                continue;
            }

            canvas.save();
            canvas.translate(sourcePart.position.left, sourcePart.position.top);
            final RenderNode rn = getRenderNode(a, b);
            if (!rn.hasDisplayList()) {
                hasLostDisplayLists = true;
            }
            canvas.drawRenderNode(rn);
            canvas.restore();
        }
    }

    public int getDownsample(int index) {
        if (!isLiquidGlassEnabled || rectRenderNodesCount == 0) {
            return 1;
        }
        final SourcePart sourcePart = rectRenderNodes.get(0);
        final boolean glass = (index == DRAW_GLASS || index == DRAW_FROSTED_GLASS_NO_SATURATION) && sourcePart.renderNodesForGlass != null;
        return glass ? sourcePart.renderNodesForGlass.scaleX : sourcePart.renderNodesForBlur.scaleX;
    }

    public class DownscaledRenderNode {
        private boolean isReady() {
            if (!renderNodeOriginalWithOffset.hasDisplayList()) return false;
            for (RenderNode node : renderNodeDownsampled) {
                if (!node.hasDisplayList()) return false;
            }
            for (RenderNode node : renderNodeRestored) {
                if (!node.hasDisplayList()) return false;
            }
            return true;
        }
        private final RenderNode renderNodeOriginalWithOffset = new RenderNode(null);
        private final RenderNode[] renderNodeDownsampled;
        private final RenderNode[] renderNodeRestored;
        private final boolean simpleMode;

        private int scaleX, scaleY;
        private float scrollX, scrollY;

        public DownscaledRenderNode(String name, int subeffects) {
            this(name, subeffects, false);
        }

        public DownscaledRenderNode(String name, int subeffects, boolean simpleModeNotAllowed) {
            renderNodeDownsampled = new RenderNode[1 + subeffects];
            for (int a = 0; a < (subeffects + 1); a++) {
                renderNodeDownsampled[a] = new RenderNode(name + "_down_" + subeffects);
            }
            if (subeffects > 0 || simpleModeNotAllowed) {
                renderNodeRestored = new RenderNode[1 + subeffects];
                for (int a = 0; a < (subeffects + 1); a++) {
                    renderNodeRestored[a] = new RenderNode(null);
                }
            } else {
                renderNodeRestored = renderNodeDownsampled;
            }
            simpleMode = renderNodeRestored == renderNodeDownsampled;
            scaleX = scaleY = 1;
        }

        public void setPrimaryEffect(RenderEffect renderEffect) {
            renderNodeDownsampled[0].setRenderEffect(renderEffect);
        }

        public void setPrimaryEffectBlur(float radius) {
            setPrimaryEffectBlur(radius, null);
        }

        public void setPrimaryEffectBlur(float radius, RenderEffect secondEffect) {
            if (enhanced) {
                setStableBlur(radius, secondEffect);
            } else {
                RenderEffect blur = RenderEffect.createBlurEffect(
                        compensatedBlurRadius(radius, scaleX), compensatedBlurRadius(radius, scaleY), Shader.TileMode.CLAMP);
                setPrimaryEffect(secondEffect == null ? blur : RenderEffect.createChainEffect(blur, secondEffect));
            }
        }
        private void setStableBlur(float radius, @Nullable RenderEffect input) {
            int optimizedScaleX = scaleX;
            int optimizedScaleY = scaleY;
            while (optimizedScaleX < 16 && Math.pow(convertRadiusToSigma(downscaleRadius(radius, optimizedScaleX)), 2) > 32) {
                optimizedScaleX *= 2;
            }
            while (optimizedScaleY < 16 && Math.pow(convertRadiusToSigma(downscaleRadius(radius, optimizedScaleY)), 2) > 32) {
                optimizedScaleY *= 2;
            }
            setScale(optimizedScaleX, optimizedScaleY);
            final float sigmaX = convertRadiusToSigma(downscaleRadius(radius, scaleX));
            final float sigmaY = convertRadiusToSigma(downscaleRadius(radius, scaleY));
            final float maxSigma = Math.max(sigmaX, sigmaY);
            final int passes = Math.max(1, (int) Math.ceil(maxSigma * maxSigma / 16f));
            final float divisor = (float) Math.sqrt(passes);
            final float passRadiusX = convertSigmaToRadius(sigmaX / divisor);
            final float passRadiusY = convertSigmaToRadius(sigmaY / divisor);
            setPrimaryEffect(OrdinaryBlurEffectCache.get(passRadiusX, passRadiusY, input, passes));
        }

        public void setSecondaryEffect(int index, RenderEffect renderEffect) {
            renderNodeDownsampled[1 + index].setRenderEffect(renderEffect);
        }

        long lastHash;

        private void discardDisplayLists() {
            renderNodeOriginalWithOffset.discardDisplayList();
            for (RenderNode node : renderNodeDownsampled) {
                node.discardDisplayList();
            }
            if (!simpleMode) {
                for (RenderNode node : renderNodeRestored) {
                    node.discardDisplayList();
                }
            }
        }

        public void invalidateRenderNodes(RenderNode renderNode) {
            final int originalWidth = renderNode.getWidth();
            final int originalHeight = renderNode.getHeight();
            final int downsampledWidth = Math.round((float) originalWidth * k / scaleX);
            final int downsampledHeight = Math.round((float) originalHeight * k / scaleY);

            final float scaleX = (float) downsampledWidth / originalWidth;
            final float scaleY = (float) downsampledHeight / originalHeight;

            final float scaleRevX = (float) originalWidth * k / downsampledWidth;
            final float scaleRevY = (float) originalHeight * k / downsampledHeight;

            Canvas canvas;

            long hash = 0;
            hash = MediaDataController.calcHash(hash, renderNode.getUniqueId());
            hash = MediaDataController.calcHash(hash, downsampledWidth);
            hash = MediaDataController.calcHash(hash, downsampledHeight);
            hash = MediaDataController.calcHash(hash, originalWidth);
            hash = MediaDataController.calcHash(hash, originalHeight);

            boolean ignoreHashCheck = !renderNodeOriginalWithOffset.hasDisplayList()
                || !renderNodeDownsampled[0].hasDisplayList();

            for (int a = 0; a < renderNodeDownsampled.length; a++) {
                ignoreHashCheck |= !renderNodeDownsampled[a].hasDisplayList();
                if (!simpleMode) {
                    ignoreHashCheck |= !renderNodeRestored[a].hasDisplayList();
                }
            }

            if (lastHash == hash && !ignoreHashCheck) {
                return;
            }
            lastHash = hash;

            renderNodeOriginalWithOffset.setPosition(0, 0, originalWidth, originalHeight);
            canvas = renderNodeOriginalWithOffset.beginRecording(originalWidth, originalHeight);
            canvas.drawRenderNode(renderNode);
            renderNodeOriginalWithOffset.endRecording();

            for (int a = 0; a < renderNodeDownsampled.length; a++) {
                renderNodeDownsampled[a].setPosition(0, 0, downsampledWidth, downsampledHeight);
                canvas = renderNodeDownsampled[a].beginRecording(downsampledWidth, downsampledHeight);
                if (a > 0) {
                    canvas.drawRenderNode(renderNodeDownsampled[0]);
                } else {
                    canvas.scale(scaleX, scaleY);
                    canvas.drawRenderNode(renderNodeOriginalWithOffset);
                }
                renderNodeDownsampled[a].endRecording();

                if (simpleMode) {
                    renderNodeDownsampled[a].setScaleX(scaleRevX);
                    renderNodeDownsampled[a].setScaleY(scaleRevY);
                    renderNodeDownsampled[a].setPivotX(0);
                    renderNodeDownsampled[a].setPivotY(0);
                } else {
                    renderNodeRestored[a].setPosition(0, 0, originalWidth, originalHeight);
                    canvas = renderNodeRestored[a].beginRecording(originalWidth, originalHeight);
                    canvas.scale(scaleRevX, scaleRevY);
                    canvas.drawRenderNode(renderNodeDownsampled[a]);
                    renderNodeRestored[a].endRecording();
                }
            }
        }

        public void setScale(int scaleX, int scaleY) {
            this.scaleX = scaleX;
            this.scaleY = scaleY;
        }

        private void setScrollPhase(float x, float y) {
            final boolean stabilize = enhanced || allowNoiseSuppress;
            scrollX = stabilize && scaleX >= 2 ? (x % scaleX) : 0;
            scrollY = stabilize && scaleY >= 2 ? (y % scaleY) : 0;
            final float capturePhaseX = stabilize && k > 1 ? x % k : 0;
            final float capturePhaseY = stabilize && k > 1 ? y % k : 0;
            renderNodeOriginalWithOffset.setTranslationX((scrollX - capturePhaseX) / k);
            renderNodeOriginalWithOffset.setTranslationY((scrollY - capturePhaseY) / k);
            for (RenderNode renderNode : renderNodeRestored) {
                renderNode.setTranslationX(-scrollX);
                renderNode.setTranslationY(-scrollY);
            }
        }
    }


    // https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/libs/hwui/jni/RenderEffect.cpp;drc=61197364367c9e404c7da6900658f1b16c42d0da;l=39
    // https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/libs/hwui/utils/Blur.cpp;drc=61197364367c9e404c7da6900658f1b16c42d0da;l=29

    // This constant approximates the scaling done in the software path's
    // "high quality" mode, in SkBlurMask::Blur() (1 / sqrt(3)).
    public static final float BLUR_SIGMA_SCALE = 0.57735f;

    public static float convertRadiusToSigma(float radius) {
        return radius > 0 ? BLUR_SIGMA_SCALE * radius + 0.5f : 0.0f;
    }

    public static float convertSigmaToRadius(float sigma) {
        return sigma > .5f ? (sigma - 0.5f) / BLUR_SIGMA_SCALE : 0.0f;
    }

    public static float downscaleRadius(float radius, float scale) {
        return Math.max(1, convertSigmaToRadius(convertRadiusToSigma(radius) / scale));
    }


    public static final float MAX_RADIUS_FOR_FAST_BLUR = 2.595f; // convertSigmaToRadius(2) - 0.031f;


    public void onScrolled(float dx, float dy) {
        if (!Float.isFinite(dx) || !Float.isFinite(dy)) return;
        if (dx != 0 || dy != 0) {
            invalidateCapturePositions();
        }
        scrollPhaseX = (scrollPhaseX + dx) % 16;
        scrollPhaseY = (scrollPhaseY + dy) % 16;
        updateGlassMode();
        for (int a = 0; a < rectRenderNodesCount; a++) {
            rectRenderNodes.get(a).updateSamplingPhase();
        }
    }



    /**
     * Glass Mode: [0] - weak blur, saturation up.      [1] - strong blur, saturation up
     * Blur Mode:  [0] - strong blur, no color matrix.  [1] - strong blur, saturation up
     * */
    public void resetScrollPhase() {
        if (scrollPhaseX == 0f && scrollPhaseY == 0f) return;
        scrollPhaseX = scrollPhaseY = 0f;
        invalidateCapturePositions();
        updateGlassMode();
        for (int a = 0; a < rectRenderNodesCount; a++) {
            rectRenderNodes.get(a).updateSamplingPhase();
        }
    }
    private final RenderNode[] resultRenderNodes;

    long lastHash;

    private boolean invalidateResultRenderNodes(int width, int height) {
        boolean ignoreHashCheck = false;
        long hash = 0;
        final int resultCount = !isLiquidGlassEnabled && simpleMode ? 1 : resultRenderNodes.length;

        hash = MediaDataController.calcHash(hash, resultCount);
        hash = MediaDataController.calcHash(hash, width);
        hash = MediaDataController.calcHash(hash, height);

        for (int a = 0; a < resultCount; a++) {
            RenderNode renderNode = resultRenderNodes[a];
            hash = MediaDataController.calcHash(hash, renderNode.getUniqueId());
            for (int b = 0; b < rectRenderNodesCount; b++) {
                final SourcePart sourcePart = rectRenderNodes.get(b);
                final RenderNode rn = getRenderNode(a, b);

                hash = MediaDataController.calcHash(hash, sourcePart.position.left);
                hash = MediaDataController.calcHash(hash, sourcePart.position.top);
                hash = MediaDataController.calcHash(hash, sourcePart.position.right);
                hash = MediaDataController.calcHash(hash, sourcePart.position.bottom);
                hash = MediaDataController.calcHash(hash, rn.getUniqueId());
            }
            if (!renderNode.hasDisplayList()) {
                ignoreHashCheck = true;
            }
        }

        if (hash == lastHash && !ignoreHashCheck) {
            return false;
        }

        lastHash = hash;

        for (int a = 0; a < resultCount; a++) {
            RenderNode renderNode = resultRenderNodes[a];
            renderNode.setPosition(0, 0, width, height);
            Canvas canvas = renderNode.beginRecording(width, height);

            for (int b = 0; b < rectRenderNodesCount; b++) {
                final SourcePart sourcePart = rectRenderNodes.get(b);
                canvas.save();
                canvas.translate(sourcePart.position.left, sourcePart.position.top);

                final RenderNode rn = getRenderNode(a, b);
                canvas.drawRenderNode(rn);
                canvas.restore();
            }

            renderNode.endRecording();
        }

        return true;
    }

    private RenderNode getRenderNode(int a, int b) {
        final SourcePart sourcePart = rectRenderNodes.get(b);
        if (isLiquidGlassEnabled && sourcePart.renderNodesForGlass != null) {
            if (a == 2) {
                return (sourcePart.renderNodesForGlass.renderNodeRestored[0]);
            } else if (a == 0) {
                return (sourcePart.renderNodesForGlass.renderNodeRestored[sourcePart.renderNodesForGlass.renderNodeRestored.length - 1]);
            } else {
                return (sourcePart.renderNodesForBlur.renderNodeRestored[0]);
            }
        } else {
            return (sourcePart.renderNodesForBlur.renderNodeRestored[a == 2 ? 0 : Math.min(a, sourcePart.renderNodesForBlur.renderNodeRestored.length - 1)]);
        }
    }

    private final RectF tmpRectF = new RectF();
    private final Blur3HashImpl builder = new Blur3HashImpl();

    public boolean invalidateResultRenderNodes(IBlur3Capture capture, int width, int height) {
        updateGlassMode();
        final long captureGeneration = capturePositionsGeneration;
        final boolean positionsChanged = capturedPositionsGeneration != captureGeneration;
        final boolean materialChanged = modeGraphChanged;
        boolean captureChanged = false;
        for (int a = 0; a < rectRenderNodesCount; a++) {
            final SourcePart sourcePart = rectRenderNodes.get(a);
            final Rect position = sourcePart.position;
            tmpRectF.set(position);

            if (isCaptureFilterEnabled()) {
                tmpRectF.inset(-CAPTURE_FILTER_PADDING, -CAPTURE_FILTER_PADDING);
            }
            builder.start();
            builder.add(position.left);
            builder.add(position.top);
            builder.add(position.right);
            builder.add(position.bottom);
            capture.captureCalculateHash(builder, tmpRectF);
            final long hash = builder.get();

            if (!positionsChanged && !builder.isUnsupported()
                    && sourcePart.lastHash == hash && sourcePart.isReady()) {
                continue;
            }

            sourcePart.lastHash = hash;

            Canvas c = beginRecordingRect(a);
            c.save();
            c.translate(-position.left, -position.top);

            capture.capture(c, tmpRectF);
            c.restore();
            endRecordingRect();
            captureChanged = true;
        }
        final boolean compositionChanged = invalidateResultRenderNodes(width, height);
        drawableGraphChanged = materialChanged;
        capturedPositionsGeneration = captureGeneration;
        modeGraphChanged = false;
        return positionsChanged || materialChanged || captureChanged || compositionChanged;
    }

    private class SourcePart {
        private boolean isReady() {
            return renderNode.hasDisplayList() && renderNodesForBlur.isReady()
                    && (!isCaptureFilterEnabled() || captureFilterNode != null
                            && captureFilterNode.hasDisplayList())
                    && (renderNodesForGlass == null || renderNodesForGlass.isReady());
        }
        final RenderNode renderNode = new RenderNode(null);
        @Nullable RenderNode captureFilterNode;
        DownscaledRenderNode renderNodesForBlur;
        @Nullable DownscaledRenderNode renderNodesForGlass;
        final Rect position = new Rect();
        long lastHash;

        private SourcePart() {
            setupEffects();
        }
        private void discardDisplayLists() {
            if (captureFilterNode != null) {
                clearCaptureFilter();
            } else {
                renderNode.discardDisplayList();
            }
            renderNodesForBlur.discardDisplayLists();
            if (renderNodesForGlass != null) {
                renderNodesForGlass.discardDisplayLists();
            }
        }

        private void clearCaptureFilter() {
            if (captureFilterNode == null) return;
            captureFilterNode.discardDisplayList();
            captureFilterNode.setRenderEffect(null);
            captureFilterNode.setUseCompositingLayer(false, null);
            captureFilterNode = null;
            renderNode.discardDisplayList();
        }
        private void setupEffects() {
            if (isLiquidGlassEnabled) {
                if (simpleMode) {
                renderNodesForGlass = new DownscaledRenderNode("glass", 0, true);
                renderNodesForGlass.setScale(enhanced ? 2 : 4, enhanced ? 2 : 4);
                renderNodesForGlass.setPrimaryEffectBlur(dpf2(enhanced ? 12f : 6f), RenderNodeEffects.getSaturationX3RenderEffect());
                } else {
                    renderNodesForGlass = new DownscaledRenderNode("glass", 1, true);
                    renderNodesForGlass.setScale(enhanced ? 2 : 4, enhanced ? 2 : 4);
                    renderNodesForGlass.setPrimaryEffectBlur(dpf2(enhanced ? 12f : 6f));
                    renderNodesForGlass.setSecondaryEffect(0, RenderNodeEffects.getSaturationX3RenderEffect());
                }
                renderNodesForBlur = new DownscaledRenderNode("blur", 0);
                renderNodesForBlur.setScale(8, 8);
                renderNodesForBlur.setPrimaryEffectBlur(dpf2(40 - 1.66f));
            } else if (simpleMode) {
                renderNodesForBlur = new DownscaledRenderNode("blur", 0);
                renderNodesForBlur.setScale(allowNoiseSuppress ? 16 : 8, allowNoiseSuppress ? 16 : 8);
                renderNodesForBlur.setPrimaryEffectBlur(dpf2(40), RenderNodeEffects.getSaturationX3RenderEffect());
                renderNodesForGlass = null;
            } else {
                renderNodesForBlur = new DownscaledRenderNode("blur", 1);
                renderNodesForBlur.setScale(8, 8);
                renderNodesForBlur.setPrimaryEffectBlur(dpf2(40));
                renderNodesForBlur.setSecondaryEffect(0, RenderNodeEffects.getSaturationX3RenderEffect());
                renderNodesForGlass = null;
            }
            updateSamplingPhase();
        }
        private void updateSamplingPhase() {
            renderNodesForBlur.setScrollPhase(scrollPhaseX, scrollPhaseY);
            if (renderNodesForGlass != null) {
                renderNodesForGlass.setScrollPhase(scrollPhaseX, scrollPhaseY);
            }
        }

        private void setPosition(RectF position) {
            final int left = roundDown(position.left, 16);
            final int top = roundDown(position.top, 16);
            final int right = roundUp(position.right, 16);
            final int bottom = roundUp(position.bottom, 16);
            if (this.position.left != left || this.position.top != top
                    || this.position.right != right || this.position.bottom != bottom) {
                this.position.set(left, top, right, bottom);
                invalidateCapturePositions();
            }
        }

        public void invalidate() {
            updateSamplingPhase();
            if (renderNodesForGlass != null) {
                renderNodesForGlass.invalidateRenderNodes(renderNode);
                renderNodesForBlur.invalidateRenderNodes(renderNodesForGlass.renderNodeRestored[0]);
            } else {
                renderNodesForBlur.invalidateRenderNodes(renderNode);
            }
        }
    }

    private static int roundDown(float value, int N) {
        return (int) (Math.floor(value / N) * N);
    }

    public static int roundUp(float value, int N) {
        return (int) (Math.ceil(value / N) * N);
    }


    private final ArrayList<SourcePart> rectRenderNodes = new ArrayList<>();
    private int rectRenderNodesCount;
    private long capturePositionsGeneration;
    private long capturedPositionsGeneration = -1;
    private final ArrayList<RectF> alignedPositions = new ArrayList<>();
    private final ArrayList<RectF> mergedAlignedPositions = new ArrayList<>();

    public int getRenderNodesCount() {
        return rectRenderNodesCount;
    }
    public void setupRenderNodes(GlassPositionsArray positions) {
        setCaptureCount(positions.size());
        while (rectRenderNodesCount > rectRenderNodes.size()) {
            rectRenderNodes.add(new SourcePart());
        }
        for (int a = 0; a < rectRenderNodesCount; a++) {
            rectRenderNodes.get(a).setPosition(positions.get(a));
        }
    }

    public void setupRenderNodes(List<RectF> positions, int count) {
        int validCount = 0;
        for (int i = 0; i < Math.min(count, positions.size()); i++) {
            RectF r = positions.get(i);
            if (r == null || r.isEmpty() || !Float.isFinite(r.left) || !Float.isFinite(r.top)
                    || !Float.isFinite(r.right) || !Float.isFinite(r.bottom)) continue;
            if (validCount == alignedPositions.size()) alignedPositions.add(new RectF());
            alignedPositions.get(validCount++).set(roundDown(r.left, 16), roundDown(r.top, 16),
                    roundUp(r.right, 16), roundUp(r.bottom, 16));
        }
        setCaptureCount(RectFMergeBounding.mergeOverlapping(
                alignedPositions, validCount, mergedAlignedPositions));

        while (rectRenderNodesCount > rectRenderNodes.size()) {
            rectRenderNodes.add(new SourcePart());
        }

        for (int a = 0; a < rectRenderNodesCount; a++) {
            rectRenderNodes.get(a).setPosition(mergedAlignedPositions.get(a));
        }
    }

    private void setCaptureCount(int count) {
        if (count == rectRenderNodesCount) {
            return;
        }
        for (int a = count; a < rectRenderNodesCount; a++) {
            rectRenderNodes.get(a).discardDisplayLists();
        }
        rectRenderNodesCount = count;
        invalidateCapturePositions();
    }

    private int recordingIndex;
    private Rect recordingPos;

    private RecordingCanvas beginRecordingRect(int index) {
        if (recordingPos != null) {
            throw new IllegalStateException();
        }


        final SourcePart sourcePart = rectRenderNodes.get(index);
        Rect rectF = sourcePart.position;

        recordingPos = rectF;
        recordingIndex = index;

        if (isCaptureFilterEnabled()) {
            if (sourcePart.captureFilterNode == null) {
                sourcePart.captureFilterNode = new RenderNode("capture_prefilter");
                sourcePart.captureFilterNode.setUseCompositingLayer(true, null);
                sourcePart.captureFilterNode.setScaleX(1f);
                sourcePart.captureFilterNode.setScaleY(1f);
                final float radius = convertSigmaToRadius(captureFilterSigma());
                sourcePart.captureFilterNode.setRenderEffect(
                        RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
            }
            final int width = rectF.width() + CAPTURE_FILTER_PADDING * 2;
            final int height = rectF.height() + CAPTURE_FILTER_PADDING * 2;
            sourcePart.captureFilterNode.setPosition(0, 0, width, height);
            RecordingCanvas c = sourcePart.captureFilterNode.beginRecording(width, height);
            c.translate(CAPTURE_FILTER_PADDING, CAPTURE_FILTER_PADDING);
            return c;
        }
        final int width = rectF.width() / k;
        final int height = rectF.height() / k;

        sourcePart.renderNode.setPosition(0, 0, width, height);
        RecordingCanvas c = sourcePart.renderNode.beginRecording(width, height);
        c.scale(1f / k, 1f / k);
        if (k > 1 && (enhanced || allowNoiseSuppress)) {
            c.translate(scrollPhaseX % k, scrollPhaseY % k);
        }
        return c;
    }

    private void endRecordingRect() {
        if (recordingPos == null) {
            throw new IllegalStateException();
        }

        final SourcePart sourcePart = rectRenderNodes.get(recordingIndex);
        if (isCaptureFilterEnabled()) {
            sourcePart.captureFilterNode.endRecording();
            final int width = recordingPos.width() / k;
            final int height = recordingPos.height() / k;
            sourcePart.renderNode.setPosition(0, 0, width, height);
            RecordingCanvas c = sourcePart.renderNode.beginRecording(width, height);
            c.scale(1f / k, 1f / k);
            c.translate(-CAPTURE_FILTER_PADDING, -CAPTURE_FILTER_PADDING);
            c.drawRenderNode(sourcePart.captureFilterNode);
        }
        sourcePart.renderNode.endRecording();
        sourcePart.invalidate();

        recordingPos = null;
    }

    public void drawDebugPositions(Canvas canvas) {
        for (int b = 0; b < rectRenderNodesCount; b++) {
            final SourcePart sourcePart = rectRenderNodes.get(b);
            canvas.drawRect(sourcePart.position, Theme.DEBUG_GREEN_STROKE);
        }
    }
}
