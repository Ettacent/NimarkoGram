/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.widget.ScrollView;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.NotificationsCheckCell;
import org.telegram.ui.Components.MessagePreviewCrossfade;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.WrappedResourceProvider;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.ui.MonetHelper;

public final class MessageSizeControls extends LinearLayout {
    private final Theme.ResourcesProvider colors;

    public static Theme.ResourcesProvider mediaColors(Theme.ResourcesProvider base) {
        return new WrappedResourceProvider(base) {
            @Override
            public boolean isCompactMode() {
                return Theme.isCompactMode(base);
            }

            @Override
            public boolean isDark() {
                return base == null ? Theme.isCurrentThemeDark() : base.isDark();
            }

            @Override
            public int getColor(int key) {
                if (MonetHelper.isActiveMonetTheme() && Theme.getActiveTheme().isDark() && (base == null || base.isDark())) {
                    if (key == Theme.key_dialogBackground) {
                        return super.getColor(Theme.key_windowBackgroundGray);
                    }
                    if (key == Theme.key_dialogBackgroundGray) {
                        int surface = super.getColor(Theme.key_windowBackgroundWhite);
                        if (surface == super.getColor(Theme.key_windowBackgroundGray)) {
                            return ColorUtils.blendARGB(surface, super.getColor(Theme.key_dialogTextBlack), .08f);
                        }
                        return surface;
                    }
                    if (key == Theme.key_player_progress) {
                        return super.getColor(Theme.key_windowBackgroundWhiteBlueHeader);
                    }
                    if (key == Theme.key_player_progressBackground) {
                        return ColorUtils.blendARGB(super.getColor(key), super.getColor(Theme.key_switchTrack), .5f);
                    }
                    if (key == Theme.key_dialogTextGray2) {
                        return super.getColor(Theme.key_windowBackgroundWhiteGrayText);
                    }
                }
                return super.getColor(key);
            }
        };
    }

    public MessageSizeControls(Context context, BaseFragment owner) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(dp(12), dp(2), dp(12), dp(14));
        colors = mediaColors(owner.getResourceProvider());
        LinearLayout voice = new LinearLayout(context);
        voice.setOrientation(VERTICAL);
        NotificationsCheckCell toggle = new NotificationsCheckCell(context, 21, 60, false, colors);
        toggle.setTextAndValueAndCheck(getString(R.string.NM_MZ_LargerVoiceMessages), getString(R.string.NM_PV_Voice),
                AppConfig.largerVoiceMessagesLayout, 0, true, false);
        voice.addView(toggle, LayoutHelper.createLinear(-1, -2));
        SizePreview sample = new SizePreview(context, owner, MessageObject.TYPE_VOICE);
        voice.addView(sample, LayoutHelper.createLinear(-1, -2));
        toggle.setOnClickListener(v -> {
            sample.cell.stopReactionChange();
            AppConfig.toggleLargerVoiceMessagesLayout();
            toggle.setChecked(AppConfig.largerVoiceMessagesLayout);
            sample.cell.refresh();
            if (sample.canTransition()) sample.cell.animateBubbleChange(owner);
        });
        addCard(voice);
        addCard(new SizeSlider(context, owner, false, colors));
        addCard(new SizeSlider(context, owner, true, colors));
    }

    private void addCard(LinearLayout card) {
        ThemeBind.fillBackground(card, Theme.createRoundRectDrawable(dp(16),
                Theme.getColor(Theme.key_dialogBackgroundGray, colors)),
                ThemeBind.of(Theme.key_dialogBackgroundGray), colors);
        card.setClipToOutline(true);
        addView(card, LayoutHelper.createLinear(-1, -2, 0, getChildCount() == 0 ? 0 : 12, 0, 0));
    }

    public static final class Viewport extends ScrollView {
        private int viewportHeight, visibleBottom, anchorWidth;
        private boolean tracking;
        private final MessagePreviewCrossfade release = new MessagePreviewCrossfade(this, () -> {
            if (getChildCount() != 0) getChildAt(0).requestLayout();
        });

        public Viewport(Context context) {
            super(context);
        }

        private void beginDrag() {
            if (getHeight() == 0) return;
            release.finish();
            tracking = true;
            anchorWidth = getWidth();
            viewportHeight = getHeight();
            visibleBottom = getScrollY() == 0 ? 0 : getScrollY() + viewportHeight;
        }

        private void endDrag() {
            if (!tracking) return;
            tracking = false;
            if (isAttachedToWindow() && isShown() && MessageMenuTelegramPlus.shouldAnimate()) {
                release.startLive();
            } else {
                release.finish();
            }
        }

        private int anchoredHeight(int natural, int held) {
            return tracking ? held : Math.round(natural + (held - natural) * (1f - release.getProgress()));
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            if (anchorWidth != MeasureSpec.getSize(widthSpec)) {
                tracking = false;
                viewportHeight = visibleBottom = 0;
            }
            super.onMeasure(widthSpec, heightSpec);
            if (viewportHeight != 0 && (tracking || release.isRunning())) {
                int height = anchoredHeight(getMeasuredHeight(), viewportHeight);
                setMeasuredDimension(getMeasuredWidth(), resolveSize(height, heightSpec));
            }
        }

        @Override protected void onDetachedFromWindow() {
            tracking = false;
            viewportHeight = visibleBottom = 0;
            release.finish();
            super.onDetachedFromWindow();
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        if (getParent() instanceof Viewport viewport && viewport.visibleBottom > getMeasuredHeight()) {
            int height = viewport.anchoredHeight(getMeasuredHeight(), viewport.visibleBottom);
            setMeasuredDimension(getMeasuredWidth(), resolveSize(height, heightSpec));
        }
    }

    private static final class SizeSlider extends PreviewSliderCell {
        private final boolean gif;
        private final SizePreview sample;
        SizeSlider(Context context, BaseFragment owner, boolean gif, Theme.ResourcesProvider colors) {
            super(context, gif ? R.string.AccDescrGIFs : R.string.NM_MZ_MediaAmplifier,
                    0, 0, 50, 100, gif ? AppConfig.slider_gifsAmplifier : AppConfig.slider_mediaAmplifier, colors);
            this.gif = gif;
            TextView detail = new TextView(context);
            detail.setText(getString(gif ? R.string.NM_PV_Gifs : R.string.NM_PV_Photos));
            detail.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            detail.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            ThemeBind.textColor(detail, Theme.key_dialogTextGray2, colors);
            addView(detail, 1, LayoutHelper.createLinear(-1, -2, 21, 1, 21, 0));
            sample = new SizePreview(context, owner, gif ? MessageObject.TYPE_GIF : MessageObject.TYPE_PHOTO);
            addView(sample, LayoutHelper.createLinear(-1, -2));
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            boolean handled = super.dispatchTouchEvent(event);
            if (getParent() instanceof MessageSizeControls controls && controls.getParent() instanceof Viewport viewport) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (handled) viewport.beginDrag();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        viewport.endDrag();
                        break;
                }
            }
            return handled;
        }

        @Override float storedValue() { return gif ? AppConfig.slider_gifsAmplifier : AppConfig.slider_mediaAmplifier; }
        @Override void storeValue(float value) {
            if (gif) AppConfig.setSlider_gifsAmplifier(Math.round(value));
            else AppConfig.setSlider_mediaAmplifier(Math.round(value));
        }
        @Override void applyPreview(float value) {
            if (sample.cell.percent != value) {
                sample.cell.percent = value;
                sample.cell.refresh();
            }
        }
    }

    private static final class SizePreview extends SettingsPreview {
        final MediaCell cell;

        SizePreview(Context context, BaseFragment owner, int type) {
            super(context, owner, owner.getParentLayout(), new MediaCell(context, owner, type));
            cell = (MediaCell) getCells()[0];
            setPadding(dp(6), dp(8), dp(6), dp(8));
        }
    }

    static final class MediaCell extends PreviewMessageCell {
        private float percent;
        private Drawable still;
        MediaCell(Context context, BaseFragment owner, int type) {
            super(context, owner.getCurrentAccount(), owner.getResourceProvider());
            int date = evening() + 42 * 60;
            TLRPC.TL_message message = text(1, date, true, "");
            percent = type == MessageObject.TYPE_GIF ? AppConfig.slider_gifsAmplifier : AppConfig.slider_mediaAmplifier;
            if (type == MessageObject.TYPE_PHOTO) {
                message.media = new TLRPC.TL_messageMediaPhoto();
                message.media.flags = 3;
                TLRPC.TL_photo photo = new TLRPC.TL_photo();
                photo.id = 1;
                photo.date = date;
                photo.file_reference = new byte[0];
                photo.sizes.add(size(1536, 922));
                message.media.photo = photo;
                still = ContextCompat.getDrawable(context, R.drawable.nm_preview_photo);
            } else {
                message.media = new TLRPC.TL_messageMediaDocument();
                message.media.flags = 3;
                TLRPC.TL_document doc = new TLRPC.TL_document();
                message.media.document = doc;
                doc.file_reference = new byte[0];
                doc.date = date;
                if (type == MessageObject.TYPE_GIF) {
                    doc.mime_type = "video/mp4";
                    TLRPC.TL_documentAttributeVideo video = new TLRPC.TL_documentAttributeVideo();
                    video.w = video.h = 1024;
                    video.duration = 4;
                    doc.attributes.add(video);
                    doc.attributes.add(new TLRPC.TL_documentAttributeAnimated());
                    doc.thumbs.add(size(1024, 1024));
                    still = ContextCompat.getDrawable(context, R.drawable.nm_preview_gif);
                } else {
                    doc.mime_type = "audio/ogg";
                    TLRPC.TL_documentAttributeAudio audio = new TLRPC.TL_documentAttributeAudio();
                    audio.flags = 1028;
                    audio.duration = 120;
                    audio.voice = true;
                    audio.waveform = new byte[]{0, 4, 17, -50, -93, 86, -103, -45, -12, -26, 63, -25, -3, 109, -114, -54, -4, -1,
                            -1, -1, -1, -29, -1, -1, -25, -1, -1, -97, -43, 57, -57, -108, 1, -91, -4, -47, 21, 99, 10, 97, 43,
                            45, 115, -112, -77, 51, -63, 66, 40, 34, -122, -116, 48, -124, 16, 66, -120, 16, 68, 16, 33, 4, 1};
                    doc.attributes.add(audio);
                }
            }
            MessageObject obj = sample(owner.getCurrentAccount(), message);
            obj.useCustomPhoto = true;
            setStaticQuotePresentation(true);
            setMessageObject(obj, null, false, false, false);
        }

        private static TLRPC.TL_photoSize size(int w, int h) {
            TLRPC.TL_photoSize result = new TLRPC.TL_photoSize();
            result.w = w;
            result.h = h;
            result.type = "x";
            result.location = new TLRPC.TL_fileLocationUnavailable();
            return result;
        }

        @Override protected float mediaScale(MessageObject message) { return percent / 100f; }
        @Override protected Drawable localMediaThumbnail() { return still; }
    }
}
