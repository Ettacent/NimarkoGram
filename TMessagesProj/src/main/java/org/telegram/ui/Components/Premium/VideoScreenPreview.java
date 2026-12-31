/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.Components.Premium;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.view.TextureView;
import android.widget.FrameLayout;

import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;

import androidx.media3.exoplayer.ExoPlayer;
import org.telegram.ui.AspectRatioFrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.SvgHelper;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.video.VideoPlayerHolderBase;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CombinedDrawable;
import org.telegram.ui.Components.voip.CellFlickerDrawable;
import org.telegram.ui.PremiumPreviewFragment;

import java.io.File;
import java.net.URLEncoder;

public class VideoScreenPreview extends FrameLayout implements PagerHeaderView, NotificationCenter.NotificationCenterDelegate {

    private static final float BEZEL_SCREEN_WIDTH = 780f;
    private static final float BEZEL_SCREEN_RADIUS = 110f;
    private static final float BEZEL_SCREEN_SMOOTHING = 0.6f;
    private static final float BEZEL_INNER_BORDER = 18f;
    private static final float BEZEL_INNER_SMOOTHING = 0.56f;
    private static final float BEZEL_OUTER_BORDER = 14f;
    private static final float BEZEL_OUTER_SMOOTHING = 0.54f;
    private static final float SCREEN_ASPECT_RATIO = 780f / 1170f;

    private final SvgHelper.SvgDrawable svgIcon;
    private final PremiumPreviewPoster poster;
    private final Paint bezelInnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bezelOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bezelInnerPath = new Path();
    private final Path bezelOuterPath = new Path();
    private final Path screenPath = new Path();
    private final RectF screenRect = new RectF();

    boolean fromTop = false;
    File file;
    float aspectRatio = SCREEN_ASPECT_RATIO;
    int videoRotation;
    String attachFileName;
    ImageReceiver imageReceiver = new ImageReceiver(this);

    Runnable nextCheck;

    private void cancelNextCheck() {
        if (nextCheck != null) {
            AndroidUtilities.cancelRunOnUIThread(nextCheck);
            nextCheck = null;
        }
    }

    private static float getDocumentAspectRatio(TLRPC.Document document) {
        if (document != null) {
            for (TLRPC.DocumentAttribute attribute : document.attributes) {
                if (attribute instanceof TLRPC.TL_documentAttributeVideo && attribute.w > 0 && attribute.h > 0) {
                    return attribute.w / (float) attribute.h;
                }
            }
        }
        return SCREEN_ASPECT_RATIO;
    }

    private void updateVideoSize(VideoPlayerHolderBase owner, int width, int height, int rotation, float pixelRatio) {
        AndroidUtilities.runOnUIThread(() -> {
            if (!attached || videoPlayerBase != owner || owner.released || width <= 0 || height <= 0) return;
            float pixels = pixelRatio > 0 && !Float.isInfinite(pixelRatio) && !Float.isNaN(pixelRatio) ? pixelRatio : 1f;
            double ratio = width * (double) pixels / height;
            if (rotation == 90 || rotation == 270) ratio = 1d / ratio;
            float decodedRatio = (float) ratio;
            if (!(decodedRatio > 0) || Float.isInfinite(decodedRatio)) return;
            aspectRatio = decodedRatio;
            videoRotation = rotation;
            aspectRatioFrameLayout.setAspectRatio(aspectRatio, rotation);
        });
    }

    private void checkVideo() {
        cancelNextCheck();
        if (!attached) return;
        boolean localFile = file != null && file.exists();
        if (!localFile && !SharedConfig.streamMedia) return;
        if (localFile && (NotificationCenter.getGlobalInstance().getCurrentHeavyOperationFlags() & 512) != 0) {
            AndroidUtilities.runOnUIThread(nextCheck = this::checkVideo, 300);
            return;
        }
        if (videoPlayerBase == null) {
            aspectRatio = getDocumentAspectRatio(document);
            videoRotation = 0;
        }
        if (allowPlay) runVideoPlayer();
    }

    int currentAccount;
    int type;
    boolean visible;
    boolean attached;
    boolean play;
    boolean allowPlay;
    boolean firstFrameRendered;

    float progress;
//    VideoPlayer videoPlayer;
    VideoPlayerHolderBase videoPlayerBase;
    AspectRatioFrameLayout aspectRatioFrameLayout;
    TextureView textureView;

    RoundedBitmapDrawable roundedBitmapDrawable;
    CellFlickerDrawable.DrawableInterface cellFlickerDrawable;
    private float roundRadius;
    StarParticlesView.Drawable starDrawable;
    SpeedLineParticles.Drawable speedLinesDrawable;
    HelloParticles.Drawable helloParticlesDrawable;
    private final static float[] speedScaleVideoTimestamps = new float[]{0.02f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, 0.02f};
    private MatrixParticlesDrawable matrixParticlesDrawable;

    private TLRPC.Document document;

    public VideoScreenPreview(Context context, SvgHelper.SvgDrawable svgDrawable, int currentAccount,
                              PremiumPreviewFragment.PremiumFeatureData feature, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.currentAccount = currentAccount;
        final int type = this.type = feature.type;
        this.svgIcon = svgDrawable;
        poster = new PremiumPreviewPoster(context, feature, resourcesProvider);

        bezelInnerPaint.setColor(Color.BLACK);
        bezelOuterPaint.setColor(0x80000000);
        imageReceiver.setCurrentAccount(currentAccount);
        imageReceiver.setLayerNum(Integer.MAX_VALUE);

        if (type == PremiumPreviewFragment.PREMIUM_FEATURE_UPLOAD_LIMIT) {
            matrixParticlesDrawable = new MatrixParticlesDrawable();
            matrixParticlesDrawable.init();
        } else if (type == PremiumPreviewFragment.PREMIUM_FEATURE_PROFILE_BADGE ||
                type == PremiumPreviewFragment.PREMIUM_FEATURE_ADVANCED_CHAT_MANAGEMENT ||
                type == PremiumPreviewFragment.PREMIUM_FEATURE_ADS ||
                type == PremiumPreviewFragment.PREMIUM_FEATURE_ANIMATED_AVATARS ||
                type == PremiumPreviewFragment.PREMIUM_FEATURE_ANIMATED_EMOJI ||
                type == PremiumPreviewFragment.PREMIUM_FEATURE_REACTIONS ||
                type == PremiumPreviewFragment.PREMIUM_FEATURE_SAVED_TAGS ||
                type == PremiumPreviewFragment.PREMIUM_FEATURE_RICH_EDITOR
        ) {
            starDrawable = new StarParticlesView.Drawable(40);
            starDrawable.speedScale = 3;
            starDrawable.type = type;

            if (type == PremiumPreviewFragment.PREMIUM_FEATURE_ADS || type == PremiumPreviewFragment.PREMIUM_FEATURE_SAVED_TAGS || type == PremiumPreviewFragment.PREMIUM_FEATURE_RICH_EDITOR) {
                starDrawable.size1 = 14;
                starDrawable.size2 = 18;
                starDrawable.size3 = 18;
            } else {
                starDrawable.size1 = 14;
                starDrawable.size2 = 16;
                starDrawable.size3 = 15;
            }
            if (type == PremiumPreviewFragment.PREMIUM_FEATURE_RICH_EDITOR) {
                starDrawable.useRotate = true;
            }
            starDrawable.k1 = starDrawable.k2 = starDrawable.k3 = 0.98f;
            starDrawable.speedScale = 4;
            starDrawable.resourcesProvider = resourcesProvider;
            starDrawable.colorKey = Theme.key_premiumStartSmallStarsColor2;
            starDrawable.init();
        } else if (type == PremiumPreviewFragment.PREMIUM_FEATURE_DOWNLOAD_SPEED) {
            speedLinesDrawable = new SpeedLineParticles.Drawable(200);
            speedLinesDrawable.init();
        } else if (type == PremiumPreviewFragment.PREMIUM_FEATURE_TRANSLATIONS) {
            helloParticlesDrawable = new HelloParticles.Drawable(25);
            helloParticlesDrawable.init();
        } else {
            int particlesCount = 100;
            if (SharedConfig.getDevicePerformanceClass() == SharedConfig.PERFORMANCE_CLASS_HIGH) {
                particlesCount = 800;
            } else if (SharedConfig.getDevicePerformanceClass() == SharedConfig.PERFORMANCE_CLASS_AVERAGE) {
                particlesCount = 400;
            }
            starDrawable = new StarParticlesView.Drawable(particlesCount);
            starDrawable.resourcesProvider = resourcesProvider;
            starDrawable.colorKey = Theme.key_premiumStartSmallStarsColor2;
            starDrawable.size1 = 8;
            starDrawable.size1 = 6;
            starDrawable.size1 = 4;
            starDrawable.k1 = starDrawable.k2 = starDrawable.k3 = 0.98f;
            starDrawable.useRotate = true;
            starDrawable.speedScale = 4;
            starDrawable.checkBounds = true;
            starDrawable.checkTime = true;
            starDrawable.useBlur = true;
            starDrawable.roundEffect = false;
            starDrawable.init();
        }

        if (type == PremiumPreviewFragment.PREMIUM_FEATURE_UPLOAD_LIMIT || type == PremiumPreviewFragment.PREMIUM_FEATURE_ADS || type == PremiumPreviewFragment.PREMIUM_FEATURE_ANIMATED_EMOJI) {
            fromTop = true;
        }


        aspectRatioFrameLayout = new AspectRatioFrameLayout(context) {

            private final Path clipPath = new Path();

            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                AndroidUtilities.rectTmp.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
                buildOutline(clipPath, AndroidUtilities.rectTmp, roundRadius, BEZEL_SCREEN_SMOOTHING, fromTop);
            }

            @Override
            protected void dispatchDraw(Canvas canvas) {
                canvas.save();
                canvas.clipPath(clipPath);
                super.dispatchDraw(canvas);
                canvas.restore();
            }
        };

        aspectRatioFrameLayout.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
        textureView = new TextureView(context);
        textureView.setAlpha(0f);
        aspectRatioFrameLayout.addView(textureView);
        setWillNotDraw(false);
        addView(aspectRatioFrameLayout);
    }

    private static TLRPC.Document findVideo(TLRPC.TL_help_premiumPromo promo, String section) {
        if (promo == null || section == null) return null;
        for (int i = 0, count = Math.min(promo.video_sections.size(), promo.videos.size()); i < count; i++) {
            if (!section.equals(promo.video_sections.get(i))) continue;
            TLRPC.Document video = promo.videos.get(i);
            if (video != null && !(video instanceof TLRPC.TL_documentEmpty) && video.id != 0
                    && video.dc_id > 0 && video.size > 0 && video.mime_type != null && video.mime_type.startsWith("video/")) {
                return video;
            }
        }
        return null;
    }

    private void setVideo() {
        final TLRPC.TL_help_premiumPromo premiumPromo = MediaDataController.getInstance(currentAccount).getPremiumPromo();
        final TLRPC.Document video = findVideo(premiumPromo, PremiumPreviewFragment.featureTypeToServerString(type));
        if (document == video) return;
        stopVideoPlayer();
        cancelNextCheck();
        document = video;
        file = null;
        lastFrameTime = 0;
        aspectRatio = getDocumentAspectRatio(video);
        videoRotation = 0;
        attachFileName = null;
        imageReceiver.setImageBitmap((Drawable) null);
        roundedBitmapDrawable = null;
        cellFlickerDrawable = null;
        invalidate();
        if (video == null) return;

        for (TLRPC.PhotoSize thumb : video.thumbs) {
            if (!(thumb instanceof TLRPC.TL_photoStrippedSize)) continue;
            android.graphics.Bitmap bitmap = ImageLoader.getStrippedPhotoBitmap(thumb.bytes, "b");
            if (bitmap == null) continue;
            roundedBitmapDrawable = RoundedBitmapDrawableFactory.create(getResources(), bitmap);
            CellFlickerDrawable flicker = new CellFlickerDrawable();
            flicker.repeatProgress = 4f;
            flicker.progress = 3.5f;
            flicker.frameInside = true;
            cellFlickerDrawable = flicker.getDrawableInterface(this, svgIcon);
            CombinedDrawable thumbDrawable = new CombinedDrawable(roundedBitmapDrawable, cellFlickerDrawable) {
                @Override
                public void setBounds(int left, int top, int right, int bottom) {
                    if (fromTop) super.setBounds(left, (int) (top - roundRadius), right, bottom);
                    else super.setBounds(left, top, right, (int) (bottom + roundRadius));
                }
            };
            thumbDrawable.setFullsize(true);
            imageReceiver.setImageBitmap(thumbDrawable);
            break;
        }
        attachFileName = FileLoader.getAttachFileName(video);
        FileLoader.getInstance(currentAccount).loadFile(video, premiumPromo, FileLoader.PRIORITY_HIGH, 0);
        Utilities.globalQueue.postRunnable(() -> {
            File localFile = FileLoader.getInstance(currentAccount).getPathToAttach(video);
            AndroidUtilities.runOnUIThread(() -> {
                if (document != video) return;
                if (file == null || localFile.exists()) file = localFile;
                checkVideo();
            });
        });
    }

    private void updateBezel(int width, int height) {
        final int screenHeight = (int) (Math.min(width, height) * 0.9f);
        final int screenWidth = Math.round(screenHeight * SCREEN_ASPECT_RATIO);
        final int left = (width - screenWidth) / 2;
        final int top = fromTop ? 0 : height - screenHeight;
        screenRect.set(left, top, left + screenWidth, top + screenHeight);

        final float scale = screenWidth / BEZEL_SCREEN_WIDTH;
        roundRadius = BEZEL_SCREEN_RADIUS * scale;
        buildOutline(screenPath, screenRect, roundRadius, BEZEL_SCREEN_SMOOTHING, fromTop);

        final float inner = BEZEL_INNER_BORDER * scale;
        AndroidUtilities.rectTmp.set(screenRect);
        AndroidUtilities.rectTmp.inset(-inner, -inner);
        buildOutline(bezelInnerPath, AndroidUtilities.rectTmp, roundRadius + inner, BEZEL_INNER_SMOOTHING, fromTop);

        final float outer = inner + BEZEL_OUTER_BORDER * scale;
        AndroidUtilities.rectTmp.set(screenRect);
        AndroidUtilities.rectTmp.inset(-outer, -outer);
        buildOutline(bezelOuterPath, AndroidUtilities.rectTmp, roundRadius + outer, BEZEL_OUTER_SMOOTHING, fromTop);
    }

    private static void buildOutline(Path path, RectF rect, float radius, float smoothing, boolean roundBottom) {
        final float beta = 45f * smoothing;
        final float sweep = 90f * (1f - smoothing);
        final double betaRad = Math.toRadians(beta);
        final float length = radius * (1f + smoothing);
        final float arc = (float) (Math.sin(Math.toRadians(sweep / 2f)) * radius * Math.sqrt(2));
        final float c = (float) (radius * Math.tan(betaRad / 2) * Math.cos(betaRad));
        final float d = (float) (c * Math.tan(betaRad));
        final float b = (length - arc - c - d) / 3f;
        final float p1 = length - 2f * b;
        final float p2 = p1 - b;
        final float p3 = p2 - c;

        final float l = rect.left, r = rect.right, t = rect.top;
        path.rewind();
        path.moveTo(l, rect.bottom);
        path.lineTo(l, t + length);
        path.cubicTo(l, t + p1, l, t + p2, l + d, t + p3);
        path.arcTo(new RectF(l, t, l + 2f * radius, t + 2f * radius), 180f + beta, sweep);
        path.cubicTo(l + p2, t, l + p1, t, l + length, t);
        path.lineTo(r - length, t);
        path.cubicTo(r - p1, t, r - p2, t, r - p3, t + d);
        path.arcTo(new RectF(r - 2f * radius, t, r, t + 2f * radius), 270f + beta, sweep);
        path.cubicTo(r, t + p2, r, t + p1, r, t + length);
        path.lineTo(r, rect.bottom);
        path.close();
        if (roundBottom) {
            final Matrix matrix = new Matrix();
            matrix.setScale(1f, -1f, 0f, rect.centerY());
            path.transform(matrix);
        }
    }

    int size;

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int measuredWidth = MeasureSpec.getSize(widthMeasureSpec);
        int measuredHeight = MeasureSpec.getSize(heightMeasureSpec);
        updateBezel(measuredWidth, measuredHeight);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            aspectRatioFrameLayout.invalidateOutline();
        }
        aspectRatioFrameLayout.getLayoutParams().width = (int) screenRect.width();
        aspectRatioFrameLayout.getLayoutParams().height = (int) screenRect.height();
        ((MarginLayoutParams) aspectRatioFrameLayout.getLayoutParams()).leftMargin = (int) screenRect.left;
        ((MarginLayoutParams) aspectRatioFrameLayout.getLayoutParams()).topMargin = (int) screenRect.top;

        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
//        super.onMeasure(
//            MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY),
//            MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY)
//        );
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int sizeInternal = getMeasuredWidth() << 16 + getMeasuredHeight();

        AndroidUtilities.rectTmp.set(screenRect);
        if (fromTop) {
            AndroidUtilities.rectTmp.top -= roundRadius;
        } else {
            AndroidUtilities.rectTmp.bottom += roundRadius;
        }

        if (this.size != sizeInternal) {
            this.size = sizeInternal;
            if (matrixParticlesDrawable != null) {
                matrixParticlesDrawable.drawingRect.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
                matrixParticlesDrawable.excludeRect.set(AndroidUtilities.rectTmp);
                matrixParticlesDrawable.excludeRect.inset(AndroidUtilities.dp(16), AndroidUtilities.dp(16));
            }
            if (starDrawable != null) {
                if (type == PremiumPreviewFragment.PREMIUM_FEATURE_PROFILE_BADGE ||
                        type == PremiumPreviewFragment.PREMIUM_FEATURE_ADVANCED_CHAT_MANAGEMENT ||
                        type == PremiumPreviewFragment.PREMIUM_FEATURE_ADS ||
                        type == PremiumPreviewFragment.PREMIUM_FEATURE_ANIMATED_AVATARS ||
                        type == PremiumPreviewFragment.PREMIUM_FEATURE_SAVED_TAGS ||
                        type == PremiumPreviewFragment.PREMIUM_FEATURE_RICH_EDITOR ||
                        type == PremiumPreviewFragment.PREMIUM_FEATURE_ANIMATED_EMOJI ||
                        type == PremiumPreviewFragment.PREMIUM_FEATURE_REACTIONS) {
                    starDrawable.rect.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
                    starDrawable.rect.inset(AndroidUtilities.dp(30), AndroidUtilities.dp(30));
                } else {
                    int getParticlesWidth = (int) (AndroidUtilities.rectTmp.width() * 0.4f);
                    starDrawable.rect.set(
                            AndroidUtilities.rectTmp.centerX() - getParticlesWidth,
                            AndroidUtilities.rectTmp.centerY() - getParticlesWidth,
                            AndroidUtilities.rectTmp.centerX() + getParticlesWidth,
                            AndroidUtilities.rectTmp.centerY() + getParticlesWidth);
                    starDrawable.rect2.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
                }
                starDrawable.resetPositions();
                starDrawable.excludeRect.set(AndroidUtilities.rectTmp);
                starDrawable.excludeRect.inset(AndroidUtilities.dp(10), AndroidUtilities.dp(10));
            }
            if (speedLinesDrawable != null) {
                speedLinesDrawable.rect.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
                speedLinesDrawable.screenRect.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
                speedLinesDrawable.rect.inset(AndroidUtilities.dp(100), AndroidUtilities.dp(100));
                speedLinesDrawable.rect.offset(0, getMeasuredHeight() * 0.1f);
                speedLinesDrawable.resetPositions();
            }
            if (helloParticlesDrawable != null) {
                helloParticlesDrawable.rect.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
                helloParticlesDrawable.screenRect.set(0, 0, getMeasuredWidth(), getMeasuredHeight());
                helloParticlesDrawable.rect.inset(AndroidUtilities.dp(0), getMeasuredHeight() * 0.1f);
                helloParticlesDrawable.resetPositions();
            }
        }
    }


    @Override
    protected void dispatchDraw(Canvas canvas) {
        if ((starDrawable != null || speedLinesDrawable != null || helloParticlesDrawable != null || matrixParticlesDrawable != null) && progress < 0.5f) {
            float s = (float) Math.pow(1f - progress, 2f);
            canvas.save();
            canvas.scale(s, s, getMeasuredWidth() / 2f, getMeasuredHeight() / 2f);
            if (matrixParticlesDrawable != null) {
                matrixParticlesDrawable.onDraw(canvas);
            } else if (starDrawable != null) {
                starDrawable.onDraw(canvas);
            } else if (speedLinesDrawable != null) {
                float videoSpeedScale = 0.2f;

                if (videoPlayerBase != null) {
                    float p = videoPlayerBase.getCurrentPosition() / (float) videoPlayerBase.getDuration();
                    p = Utilities.clamp(p, 1f, 0);
                    float step = 1f / (speedScaleVideoTimestamps.length - 1);
                    int fromIndex = (int) (p / step);
                    int toIndex = fromIndex + 1;
                    float localProgress = (p - fromIndex * step) / step;
                    if (toIndex < speedScaleVideoTimestamps.length) {
                        videoSpeedScale = speedScaleVideoTimestamps[fromIndex] * (1f - localProgress) + speedScaleVideoTimestamps[toIndex] * localProgress;
                    } else {
                        videoSpeedScale = speedScaleVideoTimestamps[fromIndex];
                    }
                }
                float progressSpeedScale = 0.1f + 0.9f * (1f - Utilities.clamp(progress / 0.1f, 1f, 0));
                speedLinesDrawable.speedScale = 150 * progressSpeedScale * videoSpeedScale;
                speedLinesDrawable.onDraw(canvas);
            } else if (helloParticlesDrawable != null) {
                helloParticlesDrawable.onDraw(canvas);
            }
            canvas.restore();
            invalidate();
        }
        canvas.drawPath(bezelOuterPath, bezelOuterPaint);
        canvas.drawPath(bezelInnerPath, bezelInnerPaint);

        if (roundedBitmapDrawable != null) {
            roundedBitmapDrawable.setCornerRadius(roundRadius);
        }
        if (cellFlickerDrawable != null) {
            cellFlickerDrawable.radius = roundRadius;
        }
        if (fromTop) {
            imageReceiver.setRoundRadius(0, 0, (int) roundRadius, (int) roundRadius);
        } else {
            imageReceiver.setRoundRadius((int) roundRadius, (int) roundRadius, 0, 0);
        }
        if (!firstFrameRendered) {
            canvas.save();
            canvas.clipPath(screenPath);
            imageReceiver.setImageCoords(screenRect.left, screenRect.top, screenRect.width(), screenRect.height());
            poster.draw(canvas, screenRect, roundRadius, fromTop);
            imageReceiver.draw(canvas);
            canvas.restore();
        }
        super.dispatchDraw(canvas);
    }

    @Override
    public void setOffset(float translationX) {
        boolean localVisible;
        boolean localAllowPlay;
        if (translationX < 0) {
            float p = (-translationX / (float) getMeasuredWidth());
            setAlpha(0.5f + Utilities.clamp(1f - p, 1f, 0) * 0.5f);
            setRotationY(50 * p);
            invalidate();
            if (fromTop) {
                setTranslationY(-getMeasuredHeight() * 0.3f * p);
            } else {
                setTranslationY(getMeasuredHeight() * 0.3f * p);
            }
            progress = Math.abs(p);
            localVisible = p < 1f;
            localAllowPlay = p < 0.1f;
        } else {
            float p = (-translationX / (float) getMeasuredWidth());
            invalidate();
            setRotationY(50 * p);
            if (fromTop) {
                setTranslationY(getMeasuredHeight() * 0.3f * p);
            } else {
                setTranslationY(-getMeasuredHeight() * 0.3f * p);
            }
            localVisible = p > -1f;
            localAllowPlay = p > -0.1f;
            progress = Math.abs(p);
        }
        if (localVisible != visible) {
            visible = localVisible;
            updateAttachState();
        }
        if (localAllowPlay != allowPlay) {
            allowPlay = localAllowPlay;
            imageReceiver.setAllowStartAnimation(allowPlay);
            if (allowPlay) {
                imageReceiver.startAnimation();
                runVideoPlayer();
            } else {
                stopVideoPlayer();
                imageReceiver.stopAnimation();
            }
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        NotificationCenter.getInstance(currentAccount).addWeakObserver(this, NotificationCenter.premiumPromoUpdated);
        NotificationCenter.getInstance(currentAccount).addWeakObserver(this, NotificationCenter.fileLoaded);
        setVideo();
        updateAttachState();
        checkVideo();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        attached = false;
        cancelNextCheck();
        updateAttachState();
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.fileLoaded);
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.premiumPromoUpdated);
        if (helloParticlesDrawable != null) {
            helloParticlesDrawable.recycle();
            helloParticlesDrawable = null;
        }
        stopVideoPlayer();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (!attached || account != currentAccount) return;
        if (id == NotificationCenter.fileLoaded) {
            final String path = (String) args[0];
            if (attachFileName != null && attachFileName.equals(path)) {
                file = (File) args[1];
                checkVideo();
            }
        } else if (id == NotificationCenter.premiumPromoUpdated) {
            setVideo();
        }
    }

    private void updateAttachState() {
        boolean localPlay = visible && attached;
        if (play != localPlay) {
            play = localPlay;
            if (play) {
                imageReceiver.onAttachedToWindow();
            } else {
                imageReceiver.onDetachedFromWindow();
            }
        }
    }

    private void runVideoPlayer() {
        if (!attached || !allowPlay) return;
        boolean localFile = file != null && file.exists();
        if (localFile || SharedConfig.streamMedia && document != null) {
            if (videoPlayerBase != null) {
                return;
            }
            Uri uri;
            if (localFile) {
                uri = Uri.fromFile(file);
            } else {
                try {
                    String params = "?account=" + currentAccount +
                            "&id=" + document.id +
                            "&hash=" + document.access_hash +
                            "&dc=" + document.dc_id +
                            "&size=" + document.size +
                            "&mime=" + URLEncoder.encode(document.mime_type, "UTF-8") +
                            "&rid=" + FileLoader.getInstance(currentAccount).getFileReference(MediaDataController.getInstance(currentAccount).getPremiumPromo()) +
                            "&name=" + URLEncoder.encode(FileLoader.getDocumentFileName(document), "UTF-8") +
                            "&reference=" + Utilities.bytesToHex(document.file_reference != null ? document.file_reference : new byte[0]);
                    uri = Uri.parse("tg://" + attachFileName + params);
                } catch (Exception exception) {
                    return;
                }
            }
            aspectRatioFrameLayout.setAspectRatio(aspectRatio, videoRotation);
            videoPlayerBase = new VideoPlayerHolderBase(currentAccount) {
                @Override
                public void onStateChanged(boolean playWhenReady, int playbackState) {
                    if (videoPlayerBase != this || released) return;
                    if (playbackState == ExoPlayer.STATE_ENDED) {
                        seekTo(0);
                        play();
                    } else if (playbackState == ExoPlayer.STATE_IDLE) {
                        play();
                    }
                }

                @Override
                protected void onVideoSizeChanged(int width, int height, int rotation, float pixelRatio) {
                    updateVideoSize(this, width, height, rotation, pixelRatio);
                }

                @Override
                public void onRenderedFirstFrame() {
                    if (videoPlayerBase != this || released || !attached || textureView == null) return;
                    final VideoPlayerHolderBase owner = this;
                    if (!VideoScreenPreview.this.firstFrameRendered) {
                        textureView.setAlpha(0);
                        textureView.animate().alpha(1f).setListener(new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                if (videoPlayerBase != owner || owner.released || !attached) return;
                                VideoScreenPreview.this.firstFrameRendered = true;
                                invalidate();
                            }
                        }).setDuration(200);
                    }
                }
            };
            final VideoPlayerHolderBase owner = videoPlayerBase;
            owner.setOnErrorListener(() -> {
                if (videoPlayerBase == owner) stopVideoPlayer();
            });
            videoPlayerBase.with(textureView);

            videoPlayerBase.preparePlayer(uri, false, 1f);
            if (!firstFrameRendered) {
                imageReceiver.stopAnimation();
                textureView.setAlpha(0);
            }
            videoPlayerBase.seekTo(lastFrameTime + 60);
            videoPlayerBase.play();
        }
    }

    long lastFrameTime;

    private void stopVideoPlayer() {
        if (textureView != null) {
            textureView.animate().setListener(null);
            textureView.animate().cancel();
            textureView.setAlpha(0f);
        }
        firstFrameRendered = false;
        invalidate();
        if (videoPlayerBase != null) {
            lastFrameTime = videoPlayerBase.getCurrentPosition();
            videoPlayerBase.release(() -> {

            });
            videoPlayerBase = null;
        }
    }
}
