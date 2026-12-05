/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.BackgroundGradientDrawable;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;
import org.telegram.ui.Components.StickerEmptyView;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.ui.Components.LayoutHelper.MATCH_PARENT;
import static org.telegram.ui.Components.LayoutHelper.WRAP_CONTENT;

final class FeedSetupLayout {
    private final StickerEmptyView owner;
    private final FrameLayout.LayoutParams regularContent;
    private final LinearLayout.LayoutParams regularArt, regularTitle, regularButton;
    private final int regularGravity;
    private final android.graphics.Typeface regularTitleTypeface;

    private SetupViewport viewport;
    private LinearLayout textColumn;
    private FrameLayout actionSlot;
    private TextView actionLabel;
    private final Theme.ResourcesProvider resourcesProvider;
    private boolean shown;
    private int topInset, bottomInset;
    private float regularTranslation;

    FeedSetupLayout(StickerEmptyView owner, Theme.ResourcesProvider resourcesProvider) {
        this.owner = owner;
        this.resourcesProvider = resourcesProvider;
        regularContent = (FrameLayout.LayoutParams) owner.linearLayout.getLayoutParams();
        regularArt = (LinearLayout.LayoutParams) owner.stickerView.getLayoutParams();
        regularTitle = (LinearLayout.LayoutParams) owner.title.getLayoutParams();
        regularButton = (LinearLayout.LayoutParams) owner.button.getLayoutParams();
        regularGravity = owner.linearLayout.getGravity();
        regularTitleTypeface = owner.title.getTypeface();
    }

    void setInsets(int top, int bottom, float translation) {
        regularTranslation = translation;
        if (!shown) owner.linearLayout.setTranslationY(regularTranslation);
        if (topInset == top && bottomInset == bottom) return;
        topInset = top;
        bottomInset = bottom;
        if (shown) {
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) viewport.getLayoutParams();
            params.topMargin = topInset;
            params.bottomMargin = bottomInset;
            viewport.setLayoutParams(params);
        }
    }

    void setShown(boolean value) {
        if (shown == value) return;
        shown = value;
        LinearLayout content = owner.linearLayout;
        if (value) {
            if (viewport == null) createViewport();
            int index = owner.indexOfChild(content);
            owner.removeView(content);
            content.setGravity(Gravity.CENTER);
            content.setPadding(0, dp(8), 0, dp(8));
            content.setTranslationY(0);
            owner.stickerView.setLayoutParams(new LinearLayout.LayoutParams(regularArt));
            content.removeView(owner.title);
            content.removeView(owner.button);
            textColumn.addView(owner.title, 0, LayoutHelper.createLinear(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
            owner.title.setPadding(dp(12), dp(2), dp(12), dp(2));
            owner.title.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_REGULAR));
            owner.title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            owner.button.setText(null);
            actionSlot.addView(owner.button, 0, LayoutHelper.createFrameMatchParent());
            content.addView(textColumn, LayoutHelper.createLinear(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER));
            viewport.addView(content, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            FrameLayout.LayoutParams bounds = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
            bounds.topMargin = topInset;
            bounds.bottomMargin = bottomInset;
            owner.addView(viewport, index, bounds);
            viewport.updateColors();
        } else {
            int index = owner.indexOfChild(viewport);
            viewport.scrollTo(0, 0);
            owner.removeView(viewport);
            viewport.removeView(content);
            content.removeView(textColumn);
            textColumn.removeView(owner.title);
            actionSlot.removeView(owner.button);
            owner.button.setText(owner.button.getContentDescription());
            ThemeBind.textColor(owner.title, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
            owner.title.setShadowLayer(0, 0, 0, Color.TRANSPARENT);
            owner.title.setPadding(0, 0, 0, 0);
            owner.title.setTypeface(regularTitleTypeface);
            owner.title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
            content.addView(owner.title, content.indexOfChild(owner.stickerView) + 1, regularTitle);
            content.addView(owner.button, regularButton);
            owner.stickerView.setLayoutParams(regularArt);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(0, 0, 0, 0);
            content.setGravity(regularGravity);
            content.setTranslationY(regularTranslation);
            owner.addView(content, index, regularContent);
        }
    }

    void setActionText(CharSequence label) {
        if (!TextUtils.equals(actionLabel.getText(), label)) actionLabel.setText(label);
        owner.button.setContentDescription(label);
    }

    private void createViewport() {
        Context context = owner.getContext();
        viewport = new SetupViewport(context);
        viewport.setFillViewport(true);
        viewport.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        viewport.setScrollbarFadingEnabled(false);
        textColumn = new LinearLayout(context);
        textColumn.setOrientation(LinearLayout.VERTICAL);
        textColumn.setGravity(Gravity.CENTER_HORIZONTAL);
        actionSlot = new FrameLayout(context);
        actionSlot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        textColumn.addView(actionSlot, LayoutHelper.createLinear(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 12, 0, 0));
        actionLabel = new TextView(context);
        actionLabel.setGravity(Gravity.CENTER);
        actionLabel.setIncludeFontPadding(false);
        ThemeBind.textColor(actionLabel, Theme.key_featuredStickers_buttonText, resourcesProvider);
        actionLabel.setTypeface(AndroidUtilities.bold());
        actionLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        actionLabel.setPadding(dp(14), dp(6), dp(14), dp(6));
        actionLabel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        actionSlot.addView(actionLabel, LayoutHelper.createFrame(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER));
    }

    private final class SetupViewport extends ScrollView implements Theme.Colorable {
        private final Rect captionBounds = new Rect();
        private Bitmap sampledBitmap, readableBitmap;
        private int sampleX, sampleY, sampledColor;
        private int lastPaper, lastServiceColor, lastInk;

        SetupViewport(Context context) {
            super(context);
        }

        @Override
        public void updateColors() {
            sampleX = -1;
            lastInk = 0;
            invalidate();
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            if (shown) updateCaptionInk();
            super.dispatchDraw(canvas);
        }

        private void updateCaptionInk() {
            Drawable wallpaper = resourcesProvider instanceof ChatActivity.ThemeDelegate chat
                    ? chat.getWallpaperDrawable() : Theme.getCachedWallpaperNonBlocking();
            if (wallpaper instanceof ChatBackgroundDrawable chatBackground) {
                wallpaper = chatBackground.getDrawable(false);
            }
            int paper = ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider), 255);
            if (wallpaper instanceof ColorDrawable solid) {
                paper = ColorUtils.compositeColors(solid.getColor(), paper);
            } else if (wallpaper instanceof MotionBackgroundDrawable motion) {
                paper = averageStops(motion.getColors(), paper);
            } else if (wallpaper instanceof BackgroundGradientDrawable gradient) {
                paper = averageStops(gradient.getColorsList(), paper);
            } else if (wallpaper instanceof BitmapDrawable photo) {
                paper = sampleBehindCaption(photo.getBitmap(), paper);
            }
            int serviceColor = Theme.getColor(Theme.key_chat_serviceText, resourcesProvider);
            if (lastPaper == paper && serviceColor == lastServiceColor && lastInk != 0
                    && lastInk == owner.title.getCurrentTextColor()) return;
            lastPaper = paper;
            lastServiceColor = serviceColor;
            boolean lightInk = ColorUtils.calculateLuminance(paper) < 0.67;
            int ink = serviceColor;
            if (lightInk && ColorUtils.calculateLuminance(ink) < 0.85) ink = Color.WHITE;
            if (!lightInk && ColorUtils.calculateContrast(ink, paper) < 4.5) {
                ink = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
                if (ColorUtils.calculateContrast(ink, paper) < 4.5) ink = 0xff23272b;
            }
            if (lastInk == ink && owner.title.getCurrentTextColor() == ink) return;
            lastInk = ink;
            owner.title.setTextColor(ink);
            owner.title.setShadowLayer(lightInk ? dp(2) : 0, 0, lightInk ? dp(1) : 0,
                    lightInk ? 0xb3000000 : Color.TRANSPARENT);
        }

        @Override
        protected void onDetachedFromWindow() {
            sampledBitmap = readableBitmap = null;
            super.onDetachedFromWindow();
        }

        private int averageStops(int[] colors, int fallback) {
            int average = fallback, count = 0;
            if (colors != null) {
                for (int color : colors) {
                    if (Color.alpha(color) != 0) {
                        average = ColorUtils.blendARGB(average, ColorUtils.compositeColors(color, fallback), 1f / ++count);
                    }
                }
            }
            return average;
        }

        private int sampleBehindCaption(Bitmap bitmap, int fallback) {
            if (bitmap == null || bitmap.isRecycled() || owner.getWidth() == 0 || owner.getHeight() == 0) return fallback;
            if (sampledBitmap != bitmap) {
                sampledBitmap = bitmap;
                sampleX = -1;
                readableBitmap = bitmap;
                if (android.os.Build.VERSION.SDK_INT >= 26 && bitmap.getConfig() == Bitmap.Config.HARDWARE) {
                    Bitmap tiny = Bitmap.createScaledBitmap(bitmap, 16, 16, true);
                    readableBitmap = tiny.copy(Bitmap.Config.ARGB_8888, false);
                }
            }
            if (readableBitmap == null) return fallback;
            owner.title.getDrawingRect(captionBounds);
            owner.offsetDescendantRectToMyCoords(owner.title, captionBounds);
            int w = bitmap.getWidth(), h = bitmap.getHeight();
            float scale = Math.max(owner.getWidth() / (float) w, owner.getHeight() / (float) h);
            int x = Math.max(0, Math.min(w - 1, Math.round((w + (2f * captionBounds.centerX() - owner.getWidth()) / scale) / 2f)));
            int y = Math.max(0, Math.min(h - 1, Math.round((h + (2f * captionBounds.centerY() - owner.getHeight()) / scale) / 2f)));
            if (x != sampleX || y != sampleY) {
                sampleX = x;
                sampleY = y;
                int spread = Math.max(1, Math.round(captionBounds.width() / (4f * scale)));
                int sy = (int) ((long) y * readableBitmap.getHeight() / h);
                int left = samplePixel(Math.max(0, x - spread), sy, w);
                int right = samplePixel(Math.min(w - 1, x + spread), sy, w);
                sampledColor = ColorUtils.blendARGB(ColorUtils.blendARGB(left, right, 0.5f), samplePixel(x, sy, w), 1f / 3);
            }
            return ColorUtils.compositeColors(sampledColor, fallback);
        }

        private int samplePixel(int x, int sampleY, int originalWidth) {
            return readableBitmap.getPixel((int) ((long) x * readableBitmap.getWidth() / originalWidth), sampleY);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int width = Math.max(1, Math.min(dp(520), MeasureSpec.getSize(widthSpec) - dp(32)));
            owner.linearLayout.getLayoutParams().width = width;
            var metrics = getResources().getDisplayMetrics();
            float titleSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17, metrics);
            float actionSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14, metrics);
            if (owner.title.getTextSize() != titleSize) owner.title.setTextSize(TypedValue.COMPLEX_UNIT_PX, titleSize);
            if (actionLabel.getTextSize() != actionSize) actionLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, actionSize);

            LinearLayout content = owner.linearLayout;
            int usableHeight = MeasureSpec.getSize(heightSpec) - content.getPaddingTop() - content.getPaddingBottom();
            int verticalGap = dp(8);
            int textHeight = measureTextColumn(width);
            int artSize = Math.min(dp(117), Math.max(dp(56), usableHeight - textHeight - verticalGap));
            int columnWidth = width;
            boolean horizontal = false;
            if (artSize + verticalGap + textHeight > usableHeight) {
                int sideArt = Math.min(dp(88), Math.max(dp(56), width / 5));
                int besideArt = width - sideArt - dp(12);
                if (besideArt > 0 && sideArt <= usableHeight && measureTextColumn(besideArt) <= usableHeight) {
                    artSize = sideArt;
                    columnWidth = besideArt;
                    horizontal = true;
                } else {
                    measureTextColumn(width);
                }
            }

            content.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            LinearLayout.LayoutParams art = (LinearLayout.LayoutParams) owner.stickerView.getLayoutParams();
            art.width = art.height = Math.min(width, artSize);
            art.gravity = Gravity.CENTER;
            LinearLayout.LayoutParams column = (LinearLayout.LayoutParams) textColumn.getLayoutParams();
            column.width = columnWidth;
            column.topMargin = horizontal ? 0 : verticalGap;
            column.leftMargin = horizontal ? dp(12) : 0;
            textColumn.forceLayout();
            content.forceLayout();
            super.onMeasure(widthSpec, heightSpec);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            LinearLayout content = owner.linearLayout;
            if (content.getOrientation() == LinearLayout.HORIZONTAL) {
                int artLeft = LocaleController.isRTL ? content.getWidth() - owner.stickerView.getWidth() : 0;
                int textLeft = LocaleController.isRTL ? 0 : content.getWidth() - textColumn.getWidth();
                owner.stickerView.offsetLeftAndRight(artLeft - owner.stickerView.getLeft());
                textColumn.offsetLeftAndRight(textLeft - textColumn.getLeft());
            }
        }

        private int measureTextColumn(int width) {
            int freeHeight = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            owner.title.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), freeHeight);
            LinearLayout.LayoutParams action = (LinearLayout.LayoutParams) actionSlot.getLayoutParams();
            int labelWidth = (int) Math.ceil(Layout.getDesiredWidth(actionLabel.getText(), actionLabel.getPaint()));
            action.width = Math.min(width, Math.max(dp(192), labelWidth + actionLabel.getPaddingLeft() + actionLabel.getPaddingRight()));
            actionLabel.measure(MeasureSpec.makeMeasureSpec(action.width, MeasureSpec.EXACTLY), freeHeight);
            action.height = Math.max(dp(48), actionLabel.getMeasuredHeight());
            return owner.title.getMeasuredHeight() + action.topMargin + action.height;
        }
    }
}
