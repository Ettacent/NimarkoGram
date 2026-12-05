/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.lerp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.Layout;
import android.text.Spannable;
import android.text.TextPaint;
import android.text.style.LineHeightSpan;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.SpannableStringBuilder;
import android.text.style.ClickableSpan;
import android.text.style.ParagraphStyle;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DownloadController;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.R;
import org.telegram.utils.code.highlight.CodeHighlighting;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AnimatedEmojiSpan;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.AnimatedFileDrawable;
import org.telegram.ui.Components.RLottieDrawable;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LinkSpanDrawable;
import org.telegram.ui.Components.QuoteSpan;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.ForegroundColorSpanThemable;
import org.telegram.ui.Components.TextStyleSpan;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.URLSpanMono;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

public class FeedItemCell extends FrameLayout implements ItemOptions.ScrimView {
    private static final int PREVIEW_LINE = 19;
    public static final int HEIGHT = 42 + PREVIEW_LINE * 3;
    public static final int SWIPE_THRESHOLD = 88;
    private static final int MAX_LINES = 10;

    public interface Host {
        float getExpandProgress(MessageObject message);
        float getShowMoreProgress(MessageObject message);
        boolean onLink(MessageObject message, ClickableSpan span);
        void openLink(LinkSpanDrawable.LinksTextView body, MessageObject message, ArrayList<MessageObject> album, ClickableSpan span);
        void onLinkLongPress(LinkSpanDrawable.LinksTextView body, MessageObject message, ArrayList<MessageObject> album, ClickableSpan span);
        void copyMono(MessageObject message, URLSpanMono span);
    }

    private final int currentAccount;
    private final Theme.ResourcesProvider resourcesProvider;
    private final BackupImageView avatar;
    private final BackupImageView[] thumbnails = new BackupImageView[3];
    private final TextView[] durations = new TextView[2];
    private final TextView title, date, views, more;
    private final AnimatedEmojiSpan.CompactPreview preview;
    private final Drawable viewsEye;
    private final FrameLayout bodyClip;
    private final FeedPostTextView body;
    private final HorizontalScrollView gallery;
    private final FrameLayout strip;
    private final ArrayList<BackupImageView> galleryImages = new ArrayList<>();
    private final ArrayList<TextView> galleryDurations = new ArrayList<>();
    private final ArrayList<MessageObject> media = new ArrayList<>();
    private Host host;
    private MessageObject message;
    private ArrayList<MessageObject> album;
    private boolean hasThumbnail, hasBody, galleryLoaded, radiiUniform;
    private int mediaCount;
    private boolean needDivider;
    private int nameColor, labelColorKey;
    private boolean bodyPrepared;
    private float progress, moreProgress, previewAlpha = 1f;

    private int compactHeight, expandedHeight, compactPreviewTop, expandedBodyTop;
    private int bodyFullHeight, bodyCutHeight, galleryHeight;
    private int appliedFontSize;
    private int[] itemX = new int[0], itemW = new int[0];
    private String[] galleryFilters = new String[0];
    private boolean thumbnailsUpgraded;

    private float swipeOffset;
    private boolean swipeExpands;
    private final Paint swipePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint swipeTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private Drawable swipeIcon;
    private boolean swipeIconExpands;

    public FeedItemCell(Context context, int currentAccount, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.currentAccount = currentAccount;
        this.resourcesProvider = resourcesProvider;
        setWillNotDraw(false);
        avatar = new BackupImageView(context);
        avatar.setRoundRadius(dp(8));
        addView(avatar);
        title = text(context, 15, Theme.key_windowBackgroundWhiteBlackText);
        NotificationCenter.listenEmojiLoading(title);
        title.setTypeface(AndroidUtilities.bold());
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        addView(title);
        date = text(context, 13, Theme.key_chats_date);
        date.setSingleLine(true);
        addView(date);
        views = text(context, 13, Theme.key_chats_date);
        views.setSingleLine(true);
        views.setCompoundDrawablePadding(dp(3));
        viewsEye = ContextCompat.getDrawable(context, R.drawable.msg_views).mutate();
        viewsEye.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_chats_date, resourcesProvider), PorterDuff.Mode.SRC_IN));
        viewsEye.setBounds(0, 0, viewsEye.getIntrinsicWidth(), viewsEye.getIntrinsicHeight());
        views.setCompoundDrawables(viewsEye, null, null, null);
        addView(views);
        preview = new AnimatedEmojiSpan.CompactPreview(context, currentAccount);
        setupText(preview, 15, Theme.key_chats_message);
        NotificationCenter.listenEmojiLoading(preview);
        preview.setMaxLines(3);
        preview.setEllipsize(TextUtils.TruncateAt.END);
        preview.setGravity(Gravity.TOP | Gravity.START);
        addView(preview);
        bodyClip = new FrameLayout(context) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec));
            }
            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {}
        };
        final FeedPostTextView links = new FeedPostTextView(context, resourcesProvider);
        body = links;
        links.setMonoCopier(span -> {
            if (host != null && message != null) host.copyMono(message, span);
        });
        links.setOnLinkPressListener(span -> {
            if (host == null || message == null) span.onClick(body);
            else if (!host.onLink(message, span)) host.openLink(links, message, album, span);
        });
        links.setOnLinkLongPressListener(span -> {
            if (host == null || message == null) return;
            links.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            host.onLinkLongPress(links, message, album, span);
        });
        body.setTextSize(TypedValue.COMPLEX_UNIT_DIP, bodyTextSize());
        ThemeBind.textColor(body, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        body.setLinkTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteLinkText, resourcesProvider));
        body.setIncludeFontPadding(false);
        body.setGravity(Gravity.TOP | Gravity.START);
        NotificationCenter.listenEmojiLoading(body);
        bodyClip.addView(body);
        addView(bodyClip);
        more = text(context, 15, Theme.key_windowBackgroundWhiteBlueText);
        more.setText(LocaleController.getString(R.string.ShowMore));
        more.setSingleLine(true);
        addView(more);
        strip = new FrameLayout(context) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int width = galleryStart() + galleryEnd();
                for (int i = 0; i < itemW.length; i++) width += itemW[i] + (i > 0 ? dp(4) : 0);
                for (int i = 0; i < getChildCount(); i++) {
                    View child = getChildAt(i);
                    if (child.getVisibility() == GONE) continue;
                    int index = (int) child.getTag();
                    if (child instanceof BackupImageView) {
                        child.measure(MeasureSpec.makeMeasureSpec(itemW[index], MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(galleryHeight, MeasureSpec.EXACTLY));
                    } else {
                        child.measure(MeasureSpec.makeMeasureSpec(itemW[index], MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(16), MeasureSpec.EXACTLY));
                    }
                }
                setMeasuredDimension(width, galleryHeight);
            }
            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                for (int i = 0; i < getChildCount(); i++) {
                    View child = getChildAt(i);
                    if (child.getVisibility() == GONE) continue;
                    int index = (int) child.getTag(), x = galleryStart() + itemX[index];
                    if (child instanceof BackupImageView) {
                        child.layout(x, 0, x + itemW[index], galleryHeight);
                    } else {
                        int right = x + itemW[index] - dp(6);
                        child.layout(right - child.getMeasuredWidth(), galleryHeight - dp(22), right, galleryHeight - dp(6));
                    }
                }
            }
        };
        gallery = new HorizontalScrollView(context) {
            private boolean scrollable() {
                return canScrollHorizontally(1) || canScrollHorizontally(-1);
            }
            @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
                return scrollable() && super.onInterceptTouchEvent(ev);
            }
            @Override public boolean onTouchEvent(MotionEvent ev) {
                return scrollable() && super.onTouchEvent(ev);
            }
        };
        gallery.setHorizontalScrollBarEnabled(false);
        gallery.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        gallery.addView(strip, new HorizontalScrollView.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        gallery.setVisibility(INVISIBLE);
        gallery.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            if (progress > 0f && progress < 1f || hasLoadingStandIn()) requestLayout();
        });
        addView(gallery);
        for (int i = 0; i < thumbnails.length; i++) {
            BackupImageView thumbnail = thumbnails[i] = new BackupImageView(context);
            thumbnail.setRoundRadius(dp(8));
            thumbnail.getImageReceiver().setCrossfadeOnReady(true);
            thumbnail.getImageReceiver().setCrossfadeOnReadyWithPreview(true);
            addView(thumbnail);
        }
        for (int i = 0; i < durations.length; i++) {
            TextView duration = durations[i] = durationLabel(context);
            addView(duration);
        }
        swipeTextPaint.setTextSize(dp(12));
        swipeTextPaint.setTypeface(AndroidUtilities.bold());
        swipeTextPaint.setColor(0xffffffff);
        applyFontSize();
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    private static class LineSpacingSpan implements LineHeightSpan {
        private final int ascent, top;

        LineSpacingSpan(Paint.FontMetricsInt font, int extra) {
            ascent = font.ascent - extra;
            top = font.top - extra;
        }

        @Override
        public void chooseHeight(CharSequence text, int start, int end, int spanstartv, int lineTop, Paint.FontMetricsInt fm) {
            if (lineTop == spanstartv) return;
            fm.ascent = ascent;
            fm.top = Math.min(top, fm.ascent);
        }
    }

    private static CharSequence withLineSpacing(CharSequence text, TextPaint paint, int extra) {
        if (text == null || extra <= 0) return text;
        Spannable spannable = text instanceof Spannable ? (Spannable) text : new SpannableStringBuilder(text);
        spannable.setSpan(new LineSpacingSpan(paint.getFontMetricsInt(), extra), 0, spannable.length(), Spannable.SPAN_INCLUSIVE_INCLUSIVE);
        return spannable;
    }

    private TextView durationLabel(Context context) {
        TextView duration = setupText(new DurationLabel(context), 12, Theme.key_windowBackgroundWhiteBlackText);
        duration.setTextColor(0xffffffff);
        duration.setGravity(Gravity.CENTER);
        duration.setPadding(dp(4), 0, dp(4), 0);
        duration.setBackground(Theme.createRoundRectDrawable(dp(4), 0x80000000));
        return duration;
    }

    private static int mediaLabelColorKey(MessageObject message, ArrayList<MessageObject> album) {
        TLRPC.MessageMedia media = message.messageOwner.media;
        if (media instanceof TLRPC.TL_messageMediaPoll || media instanceof TLRPC.TL_messageMediaToDo || media instanceof TLRPC.TL_messageMediaGame
                || media instanceof TLRPC.TL_messageMediaInvoice) {
            return Theme.key_chats_attachMessage;
        }
        if (message.type == MessageObject.TYPE_MUSIC && !(media instanceof TLRPC.TL_messageMediaPaidMedia) && (album == null || album.size() <= 1)) {
            return Theme.key_chats_attachMessage;
        }
        return Theme.key_chats_actionMessage;
    }

    private static CharSequence mediaLabel(MessageObject message, ArrayList<MessageObject> album) {
        if (album != null && album.size() > 1) {
            boolean video = false;
            for (MessageObject item : album) video |= item.isVideo() || item.isRoundVideo();
            return LocaleController.formatPluralString(video ? "Media" : "Photos", album.size());
        }
        if (message.type == MessageObject.TYPE_MUSIC) {
            return String.format("\uD83C\uDFA7 \u2068%s - %s\u2069", message.getMusicAuthor(), message.getMusicTitle());
        }
        return message.messageText;
    }

    private static boolean hasAnyPicture(MessageObject message, ArrayList<MessageObject> album) {
        if (album == null || album.isEmpty()) return hasPicture(message);
        for (MessageObject item : album) if (hasPicture(item)) return true;
        return false;
    }

    private static String captionEmoji(MessageObject message) {
        if (message.isVideo()) return "\uD83D\uDCF9 ";
        if (message.isVoice()) return "\uD83C\uDFA4 ";
        if (message.isMusic()) return "\uD83C\uDFA7 ";
        if (message.isPhoto()) return "\uD83D\uDDBC ";
        return "\uD83D\uDCCE ";
    }

    private static TLRPC.Photo postPhoto(MessageObject message) {
        if (message.messageOwner != null && message.messageOwner.rich_message != null) return MessageObject.getPhoto(message.messageOwner);
        TLRPC.MessageMedia media = MessageObject.getMedia(message.messageOwner);
        TLRPC.Photo photo = media != null ? media.photo : null;
        if (photo == null && media != null && media.webpage != null) photo = media.webpage.photo;
        return photo;
    }

    private static boolean hasPicture(MessageObject message) {
        if (message.strippedThumb != null) return true;
        TLRPC.Photo photo = postPhoto(message);
        if (photo != null) return !photo.sizes.isEmpty();
        TLRPC.Document document = message.getDocument();
        return document != null && !document.thumbs.isEmpty();
    }

    public static class Preview {
        public final ImageLocation location;
        public final TLRPC.PhotoSize size;

        Preview(ImageLocation location, TLRPC.PhotoSize size) {
            this.location = location;
            this.size = size;
        }
    }

    public static Preview preview(MessageObject message, boolean expanded) {
        final int side = expanded ? AndroidUtilities.getPhotoSize() : dp(72);
        final boolean byMinSide = !expanded;
        TLRPC.Photo photo = postPhoto(message);
        if (photo != null) {
            TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, side, byMinSide, null, true);
            return size != null && size.location != null ? new Preview(ImageLocation.getForPhoto(size, photo), size) : null;
        }
        TLRPC.Document document = message.getDocument();
        if (document != null) {
            TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, side, byMinSide, null, true);
            return size != null && size.location != null ? new Preview(ImageLocation.getForDocument(size, document), size) : null;
        }
        return null;
    }

    private static String galleryFilter() {
        final int w = (int) (Math.min(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y) / AndroidUtilities.density);
        return w + "_" + (int) (w * 1.34f);
    }

    private static boolean setThumbnail(BackupImageView view, MessageObject message) {
        return setPicture(view, message, dp(72), true, "72_72", false);
    }

    private static boolean setPicture(BackupImageView view, MessageObject message, int side, boolean byMinSide, String filter) {
        return setPicture(view, message, side, byMinSide, filter, false);
    }

    private static boolean setPicture(BackupImageView view, MessageObject message, int side, boolean byMinSide, String filter, boolean overThumbnail) {
        ImageLocation location = null, smallLocation = null;
        boolean sharpSmall = false;
        Drawable placeholder = message.strippedThumb;
        TLRPC.Photo photo = postPhoto(message);
        TLRPC.Document document = message.getDocument();
        if (photo != null) {
            TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, side, byMinSide, null, true);
            if (size != null) location = ImageLocation.getForPhoto(size, photo);
            if (placeholder == null) placeholder = ImageLoader.createStripedBitmap(photo.sizes);
            TLRPC.PhotoSize small = overThumbnail || side > dp(72) ? FileLoader.getClosestPhotoSizeWithSize(photo.sizes, dp(72), true, null, true) : FileLoader.getClosestPhotoSizeWithSize(photo.sizes, 40);
            if (small != null && small != size) smallLocation = ImageLocation.getForPhoto(small, photo);
            sharpSmall = side > dp(72) && small != null && small.w >= 90;
        } else if (document != null) {
            TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, side, byMinSide, null, true);
            if (size != null) location = ImageLocation.getForDocument(size, document);
            if (placeholder == null) placeholder = ImageLoader.createStripedBitmap(document.thumbs);
            TLRPC.PhotoSize small = overThumbnail || side > dp(72) ? FileLoader.getClosestPhotoSizeWithSize(document.thumbs, dp(72), true, null, true) : FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 40);
            if (small != null && small != size) smallLocation = ImageLocation.getForDocument(small, document);
            sharpSmall = side > dp(72) && small != null && small.w >= 90;
        }
        if (location == null && placeholder == null && smallLocation == null) return false;
        view.setImage(location, filter, smallLocation, overThumbnail ? "72_72" : sharpSmall ? filter : filter + "_b", placeholder, null, 0, 1, message);
        return true;
    }

    private static float aspectRatio(MessageObject message) {
        int w = 0, h = 0;
        TLRPC.Document document = message.getDocument();
        if (document != null) {
            for (TLRPC.DocumentAttribute attribute : document.attributes) {
                if (attribute instanceof TLRPC.TL_documentAttributeVideo || attribute instanceof TLRPC.TL_documentAttributeImageSize) {
                    w = attribute.w;
                    h = attribute.h;
                }
            }
        }
        if (w <= 0 || h <= 0) {
            TLRPC.Photo photo = postPhoto(message);
            ArrayList<TLRPC.PhotoSize> sizes = photo != null ? photo.sizes : document != null ? document.thumbs : null;
            TLRPC.PhotoSize size = sizes != null ? FileLoader.getClosestPhotoSizeWithSize(sizes, AndroidUtilities.getPhotoSize()) : null;
            if (size != null) {
                w = size.w;
                h = size.h;
            }
        }
        return w > 0 && h > 0 ? (float) w / h : 1f;
    }

    private static String videoDuration(MessageObject message) {
        TLRPC.Document document = message.getDocument();
        if (!message.isVideo() || document == null) return null;
        for (TLRPC.DocumentAttribute attribute : document.attributes) {
            if (attribute instanceof TLRPC.TL_documentAttributeVideo) {
                return AndroidUtilities.formatShortDuration((int) attribute.duration);
            }
        }
        return null;
    }

    private static final int PAIR_WIDTH = 48;

    private int mediaWidth() {
        return mediaCount == 2 ? dp(PAIR_WIDTH + 4 + PAIR_WIDTH) : dp(72);
    }

    private static int bodyTextSize() {
        return SharedConfig.fontSize;
    }

    private static int previewTextSize() {
        return Math.max(11, SharedConfig.fontSize - 1);
    }

    private static float titleTextSize() {
        return (2f * SharedConfig.fontSize + 13f) / 3f;
    }

    private static float metaTextSize() {
        return titleTextSize() * (13f / 15f);
    }

    private static int compactAvatarDp() {
        return Math.round(16f * titleTextSize() / 15f);
    }

    private static int expandedAvatarDp() {
        return 20 + SharedConfig.fontSize;
    }

    private static int expandedColumn() {
        return dp(14 + expandedAvatarDp() + 10);
    }

    private void applyFontSize() {
        if (appliedFontSize == SharedConfig.fontSize) return;
        appliedFontSize = SharedConfig.fontSize;
        float metaSize = metaTextSize();
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, titleTextSize());
        date.setTextSize(TypedValue.COMPLEX_UNIT_DIP, metaSize);
        views.setTextSize(TypedValue.COMPLEX_UNIT_DIP, metaSize);
        float eyeScale = metaSize / 13f;
        viewsEye.setBounds(0, 0, Math.round(viewsEye.getIntrinsicWidth() * eyeScale), Math.round(viewsEye.getIntrinsicHeight() * eyeScale));
        views.setCompoundDrawables(viewsEye, null, null, null);
        preview.setTextSize(TypedValue.COMPLEX_UNIT_DIP, previewTextSize());
        body.setTextSize(TypedValue.COMPLEX_UNIT_DIP, bodyTextSize());
        more.setTextSize(TypedValue.COMPLEX_UNIT_DIP, previewTextSize());
    }

    public void checkFontSize() {
        if (appliedFontSize == SharedConfig.fontSize) return;
        if (message != null) setMessage(message, album);
        else applyFontSize();
    }

    private TextView text(Context context, int size, int color) {
        return setupText(new TextView(context), size, color);
    }

    private TextView setupText(TextView view, int size, int color) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        ThemeBind.textColor(view, color, resourcesProvider);
        view.setIncludeFontPadding(false);
        view.setElegantTextHeight(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) view.setFallbackLineSpacing(false);
        if (Build.VERSION.SDK_INT >= 35) view.setLocalePreferredLineHeightForMinimumUsed(false);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    public MessageObject getMessage() {
        return message;
    }

    public void setHost(Host host) {
        this.host = host;
    }

    public void syncProgress() {
        if (host != null && message != null) setProgress(host.getExpandProgress(message), host.getShowMoreProgress(message));
    }

    public void setProgress(float progress, float moreProgress) {
        progress = Math.max(0f, Math.min(1f, progress));
        moreProgress = Math.max(0f, Math.min(1f, moreProgress));
        if (this.progress == progress && this.moreProgress == moreProgress) return;
        this.progress = progress;
        if (this.moreProgress != moreProgress) expandedHeight = 0;
        this.moreProgress = moreProgress;
        if (progress > 0f) {
            prepareExpandedBody();
            loadGallery();
        }
        updateVideoPlayback();
        requestLayout();
        invalidate();
    }

    public float getProgress() {
        return progress;
    }

    public int getMorphHeight() {
        return Math.round(getHeightAt(progress));
    }

    public float getHeightAt(float progress) {
        ensureContentMeasured(progress > 0f);
        return lerp(compactHeight, expandedHeight, Math.max(0f, Math.min(1f, progress)));
    }

    public boolean isCut() {
        return progress > .5f && canShowMore() && moreProgress < 1f;
    }

    public boolean canShowMore() {
        ensureContentMeasured(true);
        return expandedHeight > 0 && bodyFullHeight > bodyCutHeight;
    }

    public void setSwipe(float offset, boolean expands) {
        if (swipeOffset == offset && swipeExpands == expands) return;
        swipeOffset = offset;
        swipeExpands = expands;
        invalidate();
    }

    public void setMessage(MessageObject message) {
        setMessage(message, null);
    }

    public void setMessage(MessageObject message, ArrayList<MessageObject> album) {
        bodyPrepared = false;
        compactHeight = expandedHeight = 0;
        applyFontSize();
        this.message = message;
        TLRPC.Message owner = message.messageOwner;
        long dialogId = message.getDialogId();
        TLObject peer = dialogId < 0 ? MessagesController.getInstance(currentAccount).getChat(-dialogId)
                : MessagesController.getInstance(currentAccount).getUser(dialogId);
        AvatarDrawable drawable = new AvatarDrawable();
        String name = "";
        int colorId = 0;
        if (peer instanceof TLRPC.Chat) {
            drawable.setInfo((TLRPC.Chat) peer);
            name = ((TLRPC.Chat) peer).title;
            colorId = ChatObject.getColorId((TLRPC.Chat) peer);
        } else if (peer instanceof TLRPC.User) {
            drawable.setInfo((TLRPC.User) peer);
            name = UserObject.getUserName((TLRPC.User) peer);
            colorId = UserObject.getColorId((TLRPC.User) peer);
        }
        nameColor = nameColor(colorId);
        avatar.setForUserOrChat(peer, drawable);
        ArrayList<String> highlighted = message.highlightedWords;
        CharSequence titleText = name;
        if (highlighted != null && !highlighted.isEmpty()) {
            CharSequence highlightedTitle = AndroidUtilities.highlightText(name, highlighted, resourcesProvider);
            if (highlightedTitle != null) titleText = highlightedTitle;
        }
        titleText = Emoji.replaceEmoji(titleText, title.getPaint().getFontMetricsInt(), false);
        Emoji.usePreviewGlyphs(titleText);
        title.setText(titleText);
        date.setText(formatPostDate(owner.date));
        views.setText(owner.views > 0 ? LocaleController.formatShortNumber(owner.views, null) : null);
        views.setVisibility(owner.views > 0 ? VISIBLE : GONE);
        boolean serviceLabel = TextUtils.isEmpty(owner.message) && owner.rich_message == null;
        labelColorKey = serviceLabel && owner.media != null && !message.isMediaEmpty() ? mediaLabelColorKey(message, album) : -1;
        CharSequence source = TextUtils.isEmpty(owner.message) ? mediaLabel(message, album) : owner.message;
        SpannableStringBuilder previewText = new SpannableStringBuilder(source == null ? "" : source);
        if (!TextUtils.isEmpty(owner.message) && owner.entities != null && !owner.entities.isEmpty() && previewText.length() == owner.message.length()) {
            MessageObject.replaceAnimatedEmoji(previewText, owner.entities, preview.getPaint().getFontMetricsInt());
        }
        if (!serviceLabel && message.caption != null && !hasAnyPicture(message, album)) {
            previewText.insert(0, captionEmoji(message));
        }
        for (Emoji.EmojiSpan emoji : previewText.getSpans(0, previewText.length(), Emoji.EmojiSpan.class)) {
            previewText.removeSpan(emoji);
        }
        for (int i = 0; i < previewText.length(); i++) {
            if (previewText.charAt(i) == '\n') previewText.replace(i, i + 1, " ");
        }
        if (!TextUtils.isEmpty(owner.message)) {
            MessageObject.addEntitiesToText(previewText, owner.entities, false, true, false, false);
        }
        for (Object span : previewText.getSpans(0, previewText.length(), Object.class)) {
            if (span instanceof ClickableSpan || span instanceof URLSpanMono || span instanceof TypefaceSpan || span instanceof CodeHighlighting.Span || span instanceof CodeHighlighting.ColorSpan || span instanceof QuoteSpan.QuoteStyleSpan || span instanceof ParagraphStyle) {
                previewText.removeSpan(span);
            } else if (span instanceof org.telegram.ui.Components.TypefaceSpan || span instanceof StyleSpan && ((StyleSpan) span).getStyle() == Typeface.BOLD) {
                previewText.removeSpan(span);
            } else if (span instanceof TextStyleSpan && ((TextStyleSpan) span).isBold()) {
                final int start = previewText.getSpanStart(span), end = previewText.getSpanEnd(span), flags = previewText.getSpanFlags(span);
                final TextStyleSpan.TextStyleRun run = new TextStyleSpan.TextStyleRun(((TextStyleSpan) span).getTextStyleRun());
                run.flags &= ~TextStyleSpan.FLAG_STYLE_BOLD;
                previewText.removeSpan(span);
                if (run.flags != 0) {
                    previewText.setSpan(new TextStyleSpan(run), start, end, flags);
                }
            }
        }
        if (labelColorKey >= 0) {
            previewText.setSpan(new ForegroundColorSpanThemable(labelColorKey, resourcesProvider), 0, previewText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        CharSequence previewHighlighted = previewText;
        if (highlighted != null && !highlighted.isEmpty()) {
            int index = previewText.toString().toLowerCase().indexOf(highlighted.get(0));
            if (index > 40) {
                int start = index - 20;
                while (start < index && !Character.isWhitespace(previewText.charAt(start))) start++;
                if (start < index) {
                    previewText.delete(0, start + 1);
                    previewText.insert(0, "…");
                }
            }
            CharSequence result = AndroidUtilities.highlightText(previewText, highlighted, resourcesProvider);
            if (result != null) previewHighlighted = result;
        }
        int previewExtra = previewTextSize() == 15 ? Math.max(dp(1), (int) (dp(PREVIEW_LINE) - preview.getPaint().getFontSpacing())) : dp(1);
        CharSequence compactText = Emoji.replaceEmoji(previewHighlighted, preview.getPaint().getFontMetricsInt(), false);
        preview.setPreviewText(withLineSpacing(compactText, preview.getPaint(), previewExtra), message.currentAccount);
        previewAlpha = 1f;
        if (album == null || album.size() <= 1) {
            album = new ArrayList<>(1);
            album.add(message);
        }
        this.album = album;
        media.clear();
        for (MessageObject item : album) if (hasPicture(item)) media.add(item);
        mediaCount = 0;
        for (int i = 0; i < album.size() && mediaCount < thumbnails.length; i++) {
            BackupImageView thumbnail = thumbnails[mediaCount];
            if (setThumbnail(thumbnail, album.get(i))) {
                if (mediaCount < durations.length) durations[mediaCount].setText(videoDuration(album.get(i)));
                mediaCount++;
            }
        }
        hasThumbnail = mediaCount > 0;
        for (int i = 0; i < thumbnails.length; i++) {
            thumbnails[i].setVisibility(i < mediaCount ? VISIBLE : GONE);
            if (i >= mediaCount) thumbnails[i].setImageDrawable(null);
        }
        radiiUniform = mediaCount < 3;
        applyThumbnailRadii(radiiUniform);
        for (int i = 0; i < durations.length; i++) {
            TextView duration = durations[i];
            duration.setVisibility(i < mediaCount && mediaCount <= 2 && !TextUtils.isEmpty(duration.getText()) ? VISIBLE : GONE);
        }
        resetGallery();
        setContentDescription(name + ", " + date.getText() + ", " + preview.getText());
        if (host != null) {
            progress = Math.max(0f, Math.min(1f, host.getExpandProgress(message)));
            moreProgress = Math.max(0f, Math.min(1f, host.getShowMoreProgress(message)));
        }
        if (progress > 0f) {
            prepareExpandedBody();
            loadGallery();
        } else if (hasBody) {
            body.setPostText(null, false);
            hasBody = false;
        }
        requestLayout();
    }

    private void prepareExpandedBody() {
        if (bodyPrepared || message == null) return;
        bodyPrepared = true;
        TLRPC.Message owner = message.messageOwner;
        ArrayList<String> highlighted = message.highlightedWords;
        CharSequence bodyText = null;
        if (!TextUtils.isEmpty(owner.message)) {
            SpannableStringBuilder text = new SpannableStringBuilder(owner.message);
            MessageObject.addEntitiesToText(text, owner.entities, false, true, false, false);
            bodyText = text;
        } else if (owner.rich_message != null || media.isEmpty()) {
            bodyText = message.messageText;
            if (labelColorKey >= 0 && !TextUtils.isEmpty(bodyText)) {
                SpannableStringBuilder label = new SpannableStringBuilder(bodyText);
                label.setSpan(new ForegroundColorSpanThemable(labelColorKey, resourcesProvider), 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                bodyText = label;
            }
        }
        hasBody = !TextUtils.isEmpty(bodyText);
        if (hasBody && highlighted != null && !highlighted.isEmpty()) {
            CharSequence result = AndroidUtilities.highlightText(bodyText, highlighted, resourcesProvider);
            if (result != null) bodyText = result;
        }
        CharSequence bodyEmoji = hasBody ? Emoji.replaceEmoji(bodyText, body.getPaint().getFontMetricsInt(), false) : null;
        if (hasBody && !TextUtils.isEmpty(owner.message) && owner.entities != null && !owner.entities.isEmpty() && bodyEmoji.length() == owner.message.length()) {
            bodyEmoji = MessageObject.replaceAnimatedEmoji(bodyEmoji, owner.entities, body.getPaint().getFontMetricsInt());
        }
        body.setAccentColor(nameColor);
        body.setPostText(hasBody ? withLineSpacing(new SpannableStringBuilder(bodyEmoji), body.getPaint(), dp(1)) : null,
            owner.noforwards || MessagesController.getInstance(currentAccount).isPeerNoForwards(message.getDialogId()));
        body.setAlpha(1f);
    }

    private static String formatPostDate(int date) {
        long age = System.currentTimeMillis() / 1000 - date;
        if (age >= 60 * 60 && age < 24 * 60 * 60) {
            return LocaleController.formatPluralString("ShortHoursAgo", (int) (age / (60 * 60)));
        }
        return LocaleController.formatShortDate(date);
    }

    private int nameColor(int colorId) {
        if (colorId < 7) return Theme.getColor(Theme.keys_avatar_nameInMessage[colorId], resourcesProvider);
        MessagesController.PeerColors colors = MessagesController.getInstance(currentAccount).peerColors;
        MessagesController.PeerColor color = colors != null ? colors.getColor(colorId) : null;
        return color != null ? color.getColor(0, resourcesProvider) : Theme.getColor(Theme.keys_avatar_nameInMessage[0], resourcesProvider);
    }

    private void applyThumbnailRadii(boolean uniform) {
        int r = dp(8);
        if (!uniform) {
            thumbnails[0].getImageReceiver().setRoundRadius(r, 0, 0, r);
            thumbnails[1].getImageReceiver().setRoundRadius(0, r, 0, 0);
            thumbnails[2].getImageReceiver().setRoundRadius(0, 0, r, 0);
        } else {
            for (BackupImageView thumbnail : thumbnails) thumbnail.setRoundRadius(r);
        }
    }

    private void resetGallery() {
        if (galleryLoaded) {
            for (BackupImageView image : galleryImages) image.setImageDrawable(null);
            AndroidUtilities.cancelRunOnUIThread(videoTicker);
        }
        gallery.setVisibility(INVISIBLE);
        galleryLoaded = false;
        thumbnailsUpgraded = false;
        gallery.scrollTo(0, 0);
    }

    private void bindGallery() {
        while (galleryImages.size() < media.size()) {
            BackupImageView image = new GalleryImage(getContext(), galleryImages.size());
            image.setRoundRadius(dp(10));
            image.getImageReceiver().setCrossfadeOnReady(true);
            image.getImageReceiver().setCrossfadeOnReadyWithPreview(true);
            image.setTag(galleryImages.size());
            galleryImages.add(image);
            strip.addView(image);
            TextView duration = durationLabel(getContext());
            duration.setTag(galleryDurations.size());
            galleryDurations.add(duration);
            strip.addView(duration);
        }
        for (int i = 0; i < galleryImages.size(); i++) {
            BackupImageView image = galleryImages.get(i);
            TextView duration = galleryDurations.get(i);
            boolean visible = i < media.size();
            image.setVisibility(visible ? VISIBLE : GONE);
            String text = visible ? videoDuration(media.get(i)) : null;
            ((GalleryImage) image).resetHandoff();
            ((DurationLabel) duration).reset();
            duration.setText(text);
            duration.setVisibility(TextUtils.isEmpty(text) ? GONE : VISIBLE);
            ((GalleryImage) image).setVideo(visible && media.get(i).isVideo() && !canAutoplay(media.get(i)));
        }
        strip.requestLayout();
    }


    private class GalleryImage extends BackupImageView {
        private final int index;
        private boolean video;
        private boolean presentedStandIn, handedOff;
        private final AnimatedFloat standInAlpha = new AnimatedFloat(this, 180, CubicBezierInterpolator.EASE_OUT);

        void resetHandoff() {
            presentedStandIn = handedOff = false;
            standInAlpha.force(1f);
        }
        private final Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final org.telegram.ui.Components.MediaActionDrawable playIcon = new org.telegram.ui.Components.MediaActionDrawable();

        GalleryImage(Context context, int index) {
            super(context);
            this.index = index;
            circlePaint.setColor(0x66000000);
            playIcon.setIcon(org.telegram.ui.Components.MediaActionDrawable.ICON_PLAY, false);
            playIcon.setColor(0xffffffff);
        }

        void setVideo(boolean video) {
            if (this.video != video) {
                this.video = video;
                invalidate();
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (progress >= 1f && index < mediaCount) {
                BackupImageView thumbnail = thumbnails[index];
                boolean ready = isLanded(index);
                if (ready) handedOff = true;
                else if (!handedOff) presentedStandIn = true;
                float alpha = standInAlpha.set(handedOff ? 0f : 1f, !presentedStandIn || !SharedConfig.animationsEnabled());
                if (thumbnail.getAlpha() != alpha) thumbnail.setAlpha(alpha);
            }
            if (!video) return;
            final int cx = getWidth() / 2, cy = getHeight() / 2, r = dp(22);
            canvas.drawCircle(cx, cy, r, circlePaint);
            playIcon.setBounds(cx - r, cy - r, cx + r, cy + r);
            playIcon.draw(canvas);
        }
    }

    private static class DurationLabel extends TextView {
        private boolean live, suppressLayout;

        DurationLabel(Context context) {
            super(context);
        }

        void reset() {
            if (live) {
                live = false;
                setCompoundDrawables(null, null, null, null);
            }
        }

        void setRemaining(String text) {
            if (!live) {
                live = true;
                android.graphics.drawable.Drawable muted = getContext().getResources().getDrawable(R.drawable.video_muted).mutate();
                muted.setBounds(0, 0, dp(14), dp(14));
                setCompoundDrawablePadding(dp(2));
                setCompoundDrawables(muted, null, null, null);
            }
            if (TextUtils.equals(getText(), text)) return;
            final float width = getPaint().measureText(text) + getCompoundPaddingLeft() + getCompoundPaddingRight();
            suppressLayout = getWidth() > 0 && width <= getWidth();
            setText(text);
            suppressLayout = false;
        }

        @Override public void requestLayout() {
            if (suppressLayout) {
                invalidate();
                return;
            }
            super.requestLayout();
        }
    }

    private final Runnable videoTicker = this::tickVideos;

    private void tickVideos() {
        AndroidUtilities.cancelRunOnUIThread(videoTicker);
        if (!isAttachedToWindow() || !galleryLoaded) return;
        boolean any = false;
        for (int i = 0; i < media.size() && i < galleryImages.size(); i++) {
            MessageObject item = media.get(i);
            if (!item.isVideo()) continue;
            any = true;
            org.telegram.ui.Components.AnimatedFileDrawable animation = galleryImages.get(i).getImageReceiver().getAnimation();
            if (animation == null || animation.getDurationMs() <= 0) continue;
            int remaining = Math.max(0, (int) ((animation.getDurationMs() - animation.getCurrentProgressMs()) / 1000));
            ((DurationLabel) galleryDurations.get(i)).setRemaining(AndroidUtilities.formatShortDuration(remaining));
        }
        if (any) AndroidUtilities.runOnUIThread(videoTicker, 250);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (galleryLoaded) tickVideos();
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        AndroidUtilities.cancelRunOnUIThread(videoTicker);
    }

    private void loadGallery() {
        if (galleryLoaded || media.isEmpty()) return;
        bindGallery();
        galleryLoaded = true;
        if (galleryFilters.length != media.size()) galleryFilters = new String[media.size()];
        for (int i = 0; i < media.size(); i++) {
            galleryFilters[i] = galleryFilter();
            MessageObject item = media.get(i);
            if (canAutoplay(item)) {
                setVideo(galleryImages.get(i), item, galleryFilters[i], progress >= 1f);
            } else {
                setPicture(galleryImages.get(i), item, AndroidUtilities.getPhotoSize(), false, galleryFilters[i]);
            }
        }
        for (int i = 0; i < mediaCount && i < media.size(); i++) {
            setPicture(thumbnails[i], media.get(i), AndroidUtilities.getPhotoSize(), false, galleryFilters[i], true);
        }
        thumbnailsUpgraded = true;
        videosPlaying = progress >= 1f;
        tickVideos();
    }

    private boolean videosPlaying;

    private void updateVideoPlayback() {
        boolean play = progress >= 1f;
        if (!galleryLoaded || play == videosPlaying) return;
        videosPlaying = play;
        for (int i = 0; i < media.size() && i < galleryImages.size(); i++) {
            if (!media.get(i).isVideo()) continue;
            ImageReceiver receiver = galleryImages.get(i).getImageReceiver();
            receiver.setAllowStartAnimation(play);
            if (play) receiver.startAnimation();
            else receiver.stopAnimation();
        }
    }

    private boolean canAutoplay(MessageObject message) {
        return message.isVideo() && !message.isRoundVideo() && SharedConfig.isAutoplayVideo() && !message.isHiddenSensitive() && !message.hasMediaSpoilers() && (
            message.mediaExists || message.attachPathExists || message.canStreamVideo() && DownloadController.getInstance(currentAccount).canDownloadMedia(message)
        );
    }

    private static void setVideo(BackupImageView view, MessageObject message, String filter, boolean play) {
        TLRPC.Document document = message.getDocument();
        TLRPC.PhotoSize poster = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, AndroidUtilities.getPhotoSize(), false, null, true);
        TLRPC.PhotoSize small = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 40);
        ImageReceiver receiver = view.getImageReceiver();
        receiver.setAllowDecodeSingleFrame(true);
        receiver.setAllowStartAnimation(play);
        receiver.setAutoRepeat(1);
        receiver.setImage(ImageLocation.getForDocument(document), ImageLoader.AUTOPLAY_FILTER,
            ImageLocation.getForDocument(poster, document), filter,
            small != null && small != poster ? ImageLocation.getForDocument(small, document) : null, filter + "_b",
            message.strippedThumb, document.size, null, message, 0);
        if (play) receiver.startAnimation();
    }

    public int getGalleryIndexAt(float x, float y) {
        if (progress < 1f || gallery.getVisibility() != VISIBLE || y < gallery.getTop() || y > gallery.getBottom()) return -1;
        float position = x + gallery.getScrollX() - galleryStart();
        for (int i = 0; i < itemX.length; i++) {
            if (position >= itemX[i] && position <= itemX[i] + itemW[i]) return i;
        }
        return -1;
    }

    public boolean isInGallery(float x, float y) {
        return progress > 0f && gallery.getVisibility() == VISIBLE && y >= gallery.getTop() && y <= gallery.getBottom();
    }

    public ArrayList<MessageObject> getMedia() {
        return media;
    }

    public BackupImageView getGalleryImage(int index) {
        return galleryLoaded && index >= 0 && index < media.size() ? galleryImages.get(index) : null;
    }

    private int galleryStart() {
        return LocaleController.isRTL ? dp(14) : expandedColumn();
    }

    private int galleryEnd() {
        return LocaleController.isRTL ? expandedColumn() : dp(14);
    }

    private void measureGallery(int columnWidth) {
        int count = media.size();
        if (itemX.length != count) {
            itemX = new int[count];
            itemW = new int[count];
        }
        if (count == 0) {
            galleryHeight = 0;
            return;
        }
        if (count == 1) {
            float aspect = aspectRatio(media.get(0));
            float height = Math.min(columnWidth / aspect, Math.min(dp(420), columnWidth * 1.25f));
            itemW[0] = (int) Math.min(columnWidth, height * aspect);
            galleryHeight = (int) Math.max(height, dp(120));
            return;
        }
        galleryHeight = (int) Math.min(dp(220), columnWidth * .75f);
        int x = 0;
        for (int i = 0; i < count; i++) {
            float aspect = aspectRatio(media.get(i));
            itemX[i] = x;
            itemW[i] = (int) Math.min(columnWidth, Math.max(galleryHeight * .5f, Math.min(galleryHeight * 1.6f, galleryHeight * aspect)));
            x += itemW[i] + dp(4);
        }
    }

    private void ensureContentMeasured(boolean expanded) {
        int width = getMeasuredWidth();
        if (width <= 0 || message == null) return;
        if (compactHeight == 0) measureCompactContent(width);
        if (expanded && expandedHeight == 0) measureExpandedContent(width);
    }

    private void measureCompactContent(int width) {
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        int available = width - (hasThumbnail ? dp(40) + mediaWidth() : dp(25));
        int column = width - expandedColumn() - dp(14);
        int dateWidth = (int) Math.ceil(date.getPaint().measureText(date.getText().toString()));
        views.measure(unspecified, unspecified);
        date.measure(unspecified, unspecified);
        int viewsWidth = views.getVisibility() == GONE ? 0 : views.getMeasuredWidth() + dp(10);
        float scale = titleScale();
        int compactTitle = available - dp(compactAvatarDp() + 12) - dateWidth;
        int expandedTitle = column - dateWidth - viewsWidth - dp(8);
        int titleMax = Math.max(0, (int) (lerp(compactTitle, expandedTitle, progress) / scale));
        title.measure(MeasureSpec.makeMeasureSpec(titleMax, MeasureSpec.AT_MOST), unspecified);

        int compactHeaderH = Math.max(dp(compactAvatarDp()), Math.max(date.getMeasuredHeight(), Math.round(title.getMeasuredHeight() * (13f / 15f))));
        compactPreviewTop = dp(10) + compactHeaderH + dp(5);
        int expandedHeaderH = Math.max(dp(20), Math.max(title.getMeasuredHeight(), Math.max(date.getMeasuredHeight(), views.getMeasuredHeight())));
        expandedBodyTop = dp(12) + expandedHeaderH + dp(4);

        preview.measure(MeasureSpec.makeMeasureSpec(available, MeasureSpec.EXACTLY), unspecified);
        compactHeight = Math.max(compactPreviewTop + preview.getMeasuredHeight() + dp(11), hasThumbnail ? dp(94) : 0);

        expandedHeight = 0;
    }

    private void measureExpandedContent(int width) {
        prepareExpandedBody();
        int column = width - expandedColumn() - dp(14);
        int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        body.measure(MeasureSpec.makeMeasureSpec(column, MeasureSpec.EXACTLY), unspecified);
        bodyFullHeight = hasBody ? body.getMeasuredHeight() : 0;
        Layout layout = body.getLayout();
        bodyCutHeight = layout != null && layout.getLineCount() > MAX_LINES ? layout.getLineBottom(MAX_LINES - 1) : bodyFullHeight;
        boolean cut = bodyCutHeight < bodyFullHeight;
        int bodyVisible = Math.round(lerp(bodyCutHeight, bodyFullHeight, moreProgress));
        bodyClip.measure(MeasureSpec.makeMeasureSpec(column, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(bodyVisible, MeasureSpec.EXACTLY));
        more.measure(unspecified, unspecified);
        int moreRowHeight = Math.max(dp(20), more.getMeasuredHeight()) + dp(4);
        int moreHeight = cut ? Math.round(moreRowHeight * (1f - moreProgress)) : 0;
        measureGallery(column);
        int contentBottom = expandedBodyTop + (hasBody ? bodyVisible + moreHeight : 0);
        if (galleryHeight > 0) contentBottom = galleryTop(bodyVisible + moreHeight) + galleryHeight;
        expandedHeight = Math.max(dp(12 + expandedAvatarDp() + 12), contentBottom + dp(12));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        float p = progress;
        measureCompactContent(width);
        if (p > 0f) {
            measureExpandedContent(width);
            if (!media.isEmpty()) {
                gallery.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(galleryHeight, MeasureSpec.EXACTLY));
            }
        }

        int half = (dp(72) - dp(2)) / 2;
        int avatarSize = dp(expandedAvatarDp());
        avatar.measure(MeasureSpec.makeMeasureSpec(avatarSize, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(avatarSize, MeasureSpec.EXACTLY));
        for (int i = 0; i < thumbnails.length; i++) {
            int w = mediaCount >= 3 ? half : mediaCount == 2 ? dp(PAIR_WIDTH) : dp(72), h = mediaCount >= 3 && i > 0 ? half : dp(72);
            if (i < mediaCount && i < itemW.length && p > 0) {
                w = Math.round(lerp(w, itemW[i], p));
                h = Math.round(lerp(h, galleryHeight, p));
            }
            thumbnails[i].measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
        for (TextView duration : durations) {
            duration.measure(MeasureSpec.makeMeasureSpec(mediaCount == 2 ? dp(PAIR_WIDTH - 8) : dp(64), MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(dp(16), MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(width, Math.round(lerp(compactHeight, expandedHeight, p)));
    }

    private int galleryTop(int textHeight) {
        return hasBody ? expandedBodyTop + textHeight + dp(8) : expandedBodyTop + dp(4);
    }

    private float titleScale() {
        return lerp(13f / 15f, 1f, progress);
    }

    private void place(View view, float x, float y, float scale) {
        int w = view.getMeasuredWidth(), h = view.getMeasuredHeight();
        view.setPivotX(LocaleController.isRTL ? w : 0);
        view.setPivotY(0);
        view.setScaleX(scale);
        view.setScaleY(scale);
        float fx = LocaleController.isRTL ? getMeasuredWidth() - x - w : x;
        int left = (int) Math.floor(fx), top = (int) Math.floor(y);
        view.layout(left, top, left + w, top + h);
        view.setTranslationX(fx - left);
        view.setTranslationY(y - top);
    }

    private static float range(float value, float from, float to) {
        return Math.max(0f, Math.min(1f, (value - from) / (to - from)));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int width = getMeasuredWidth();
        float p = progress;
        boolean rtl = LocaleController.isRTL;

        int compactAvatar = compactAvatarDp(), expandedAvatar = expandedAvatarDp();
        int compactHeaderH = Math.max(dp(compactAvatar), Math.max(date.getMeasuredHeight(), Math.round(title.getMeasuredHeight() * (13f / 15f))));
        float compactHeaderCY = dp(10) + compactHeaderH / 2f;
        float expandedHeaderCY = dp(12) + Math.max(dp(20), Math.max(title.getMeasuredHeight(), Math.max(date.getMeasuredHeight(), views.getMeasuredHeight()))) / 2f;
        float headerCY = lerp(compactHeaderCY, expandedHeaderCY, p);

        avatar.setRoundRadius(dp(expandedAvatar) / 2);
        place(avatar, dp(14), lerp(compactHeaderCY - dp(compactAvatar) / 2f, dp(12), p), lerp((float) compactAvatar, (float) expandedAvatar, p) / expandedAvatar);

        float scale = titleScale();
        float titleWidth = title.getMeasuredWidth() * scale;
        int compactTitleX = dp(14 + compactAvatar + 6);
        int expColumn = expandedColumn();
        title.setTextColor(ColorUtils.blendARGB(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider), nameColor, p));
        place(title, lerp(compactTitleX, expColumn, p), headerCY - title.getMeasuredHeight() * scale / 2f, scale);
        float dateX = lerp(compactTitleX + titleWidth + dp(6), width - dp(14) - date.getMeasuredWidth(), p);
        float dateY = headerCY - date.getMeasuredHeight() / 2f;
        place(date, dateX, dateY, 1f);
        float viewsScale = lerp(.7f, 1f, p);
        place(views, dateX - dp(10) - views.getMeasuredWidth(), dateY + (date.getMeasuredHeight() - views.getMeasuredHeight()) / 2f, 1f);
        views.setPivotX(LocaleController.isRTL ? 0 : views.getMeasuredWidth());
        views.setPivotY(views.getMeasuredHeight() / 2f);
        views.setScaleX(viewsScale);
        views.setScaleY(viewsScale);
        views.setAlpha(p);

        float textX = lerp(dp(14), expColumn, p), textY = lerp(compactPreviewTop, expandedBodyTop, p);
        float previewLeaving = range(p, 0f, .6f), bodyAlpha = range(p, .3f, 1f);
        place(preview, textX, textY, lerp(1f, (float) bodyTextSize() / previewTextSize(), p));
        preview.setVisibility(previewLeaving < 1f ? VISIBLE : INVISIBLE);
        preview.setAlpha(previewAlpha * (1f - previewLeaving));
        if (p > 0f) {
            float bodyScale = lerp((float) previewTextSize() / bodyTextSize(), 1f, p);
            place(bodyClip, textX, textY, bodyScale);
            body.layout(0, 0, body.getMeasuredWidth(), body.getMeasuredHeight());
            place(more, textX, textY + (bodyClip.getMeasuredHeight() + dp(4)) * bodyScale, 1f);
        }
        bodyClip.setAlpha(bodyAlpha);
        bodyClip.setVisibility(hasBody && bodyAlpha > 0 ? VISIBLE : INVISIBLE);
        boolean cut = p > 0f && bodyCutHeight < bodyFullHeight;
        float moreAlpha = cut ? bodyAlpha * (1f - moreProgress) : 0f;
        more.setAlpha(moreAlpha);
        more.setVisibility(moreAlpha > 0 ? VISIBLE : INVISIBLE);

        int moreHeight = cut ? Math.round((Math.max(dp(20), more.getMeasuredHeight()) + dp(4)) * (1f - moreProgress)) : 0;
        boolean galleryVisible = p > 0 && !media.isEmpty();
        int galleryTop = galleryVisible ? galleryTop(bodyClip.getMeasuredHeight() + moreHeight) : 0;
        gallery.setVisibility(galleryVisible ? VISIBLE : INVISIBLE);
        if (galleryVisible) gallery.layout(0, galleryTop, width, galleryTop + gallery.getMeasuredHeight());
        for (int i = 0; galleryVisible && i < media.size(); i++) {
            galleryImages.get(i).setAlpha(i < mediaCount && p < 1f ? 0f : p);
            galleryDurations.get(i).setAlpha(i < mediaCount ? range(p, .6f, 1f) : p);
        }

        boolean uniform = p > 0 || mediaCount < 3;
        if (uniform != radiiUniform) applyThumbnailRadii(radiiUniform = uniform);
        if (p > 0) for (int i = 0; i < mediaCount; i++) thumbnails[i].setRoundRadius(Math.round(lerp(dp(8), dp(10), p)));
        int imageLeft = rtl ? dp(11) : width - dp(11) - mediaWidth();
        int top = dp(10), size = dp(72), halfSize = (dp(72) - dp(2)) / 2;
        for (int i = 0; i < mediaCount; i++) {
            float x, y = top;
            if (mediaCount >= 3) {
                x = i == 0 ? imageLeft : imageLeft + size - halfSize;
                if (i == 2) y = top + size - halfSize;
            } else {
                x = imageLeft + i * dp(PAIR_WIDTH + 4);
            }
            if (p > 0 && i < itemX.length) {
                float galleryX = galleryStart() + itemX[i] - gallery.getScrollX();
                x = lerp(x, galleryX, p);
                y = lerp(y, galleryTop, p);
            }
            BackupImageView thumbnail = thumbnails[i];
            int left = Math.round(x), tt = Math.round(y);
            thumbnail.layout(left, tt, left + thumbnail.getMeasuredWidth(), tt + thumbnail.getMeasuredHeight());
            if (galleryVisible && p >= 1f && i < galleryImages.size()) {
                thumbnail.setAlpha(((GalleryImage) galleryImages.get(i)).standInAlpha.getValue());
            } else {
                thumbnail.setAlpha(1f);
            }
        }
        for (int i = 0; i < durations.length; i++) {
            TextView duration = durations[i];
            BackupImageView thumbnail = thumbnails[i];
            int right = thumbnail.getRight() - dp(4), bottom = thumbnail.getBottom() - dp(4);
            duration.layout(right - duration.getMeasuredWidth(), bottom - dp(16), right, bottom);
            duration.setAlpha(1f - range(p, 0f, .4f));
        }
    }

    private boolean hasLoadingStandIn() {
        if (progress < 1f) return false;
        for (int i = 0; i < mediaCount; i++) if (thumbnails[i].getAlpha() > 0f) return true;
        return false;
    }

    private boolean isLanded(int index) {
        if (progress < 1f || index >= galleryImages.size()) return false;
        ImageReceiver receiver = galleryImages.get(index).getImageReceiver();
        return hasGalleryFrame(receiver.getMediaDrawable()) || hasGalleryFrame(receiver.getImageDrawable());
    }

    private static boolean hasGalleryFrame(Drawable drawable) {
        if (drawable instanceof AnimatedFileDrawable video) return video.hasRenderingBitmap();
        if (drawable instanceof RLottieDrawable animation) return animation.hasRenderingBitmap();
        return drawable != null;
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        float offset = swipeOffset;
        if (offset == 0) {
            super.dispatchDraw(canvas);
            drawDivider(canvas);
            return;
        }
        boolean rtl = LocaleController.isRTL;
        int width = getWidth(), height = getHeight();
        float revealLeft = rtl ? width - offset : 0, revealRight = rtl ? width : offset;
        swipePaint.setColor(Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider));
        canvas.drawRect(revealLeft, 0, revealRight, height, swipePaint);
        if (swipeIcon == null || swipeIconExpands != swipeExpands) {
            swipeIconExpands = swipeExpands;
            swipeIcon = ContextCompat.getDrawable(getContext(), swipeExpands ? R.drawable.news_expanded : R.drawable.news_compact).mutate();
            swipeIcon.setColorFilter(new PorterDuffColorFilter(0xffffffff, PorterDuff.Mode.SRC_IN));
        }
        String label = LocaleController.getString(swipeExpands ? R.string.NewsExpandPost : R.string.NewsCollapsePost);
        float reached = Math.min(1f, offset / dp(SWIPE_THRESHOLD));
        float cx = rtl ? width - dp(SWIPE_THRESHOLD) / 2f : dp(SWIPE_THRESHOLD) / 2f, cy = height / 2f;
        canvas.save();
        canvas.clipRect(revealLeft, 0, revealRight, height);
        float iconScale = lerp(.6f, 1f, reached) * (reached >= 1f ? 1.1f : 1f);
        int iconSize = dp(24);
        canvas.save();
        canvas.scale(iconScale, iconScale, cx, cy - dp(8));
        swipeIcon.setBounds((int) (cx - iconSize / 2f), (int) (cy - dp(8) - iconSize / 2f), (int) (cx + iconSize / 2f), (int) (cy - dp(8) + iconSize / 2f));
        swipeIcon.setAlpha((int) (255 * reached));
        swipeIcon.draw(canvas);
        canvas.restore();
        swipeTextPaint.setAlpha((int) (255 * reached));
        canvas.drawText(label, cx - swipeTextPaint.measureText(label) / 2f, cy + dp(18), swipeTextPaint);
        canvas.restore();
        canvas.save();
        canvas.translate(rtl ? -offset : offset, 0);
        swipePaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider));
        canvas.drawRect(0, 0, width, height, swipePaint);
        super.dispatchDraw(canvas);
        drawDivider(canvas);
        canvas.restore();
    }

    private boolean drawingScrim, scrimHidden;

    @Override
    public void setScrimHidden(boolean hidden) {
        if (scrimHidden == hidden) return;
        scrimHidden = hidden;
        if (getParent() instanceof View) ((View) getParent()).invalidate();
    }

    public boolean isScrimHidden() {
        return scrimHidden;
    }

    @Override
    public void drawScrim(Canvas canvas, float progress) {
        drawingScrim = true;
        draw(canvas);
        drawingScrim = false;
    }

    @Override
    public void getBounds(android.graphics.RectF bounds) {
        bounds.set(0, 0, getWidth(), getHeight());
    }

    private void drawDivider(Canvas canvas) {
        if (!needDivider || drawingScrim) return;
        float start = lerp(dp(14), expandedColumn(), progress);
        if (LocaleController.isRTL) canvas.drawLine(0, getHeight() - 1, getWidth() - start, getHeight() - 1, Theme.dividerPaint);
        else canvas.drawLine(start, getHeight() - 1, getWidth(), getHeight() - 1, Theme.dividerPaint);
    }

    public static class Factory extends UItem.UItemFactory<FeedItemCell> {
        static { setup(new Factory()); }
        @Override
        public FeedItemCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new FeedItemCell(context, currentAccount, resourcesProvider);
        }
        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            FeedItemCell cell = (FeedItemCell) view;
            cell.needDivider = divider;
            cell.setHost(listView instanceof Host ? (Host) listView : null);
            cell.setSwipe(0, false);
            cell.setScrimHidden(false);
            cell.setMessage((MessageObject) item.object, (ArrayList<MessageObject>) item.object2);
            cell.invalidate();
        }
        public static UItem of(MessageObject message) {
            return of(message, null);
        }
        public static UItem of(MessageObject message, ArrayList<MessageObject> album) {
            UItem item = UItem.ofFactory(Factory.class);
            item.object = message;
            item.object2 = album == null ? null : new ArrayList<>(album);
            item.id = message.getId();
            item.longValue = message.getDialogId();
            return item;
        }
        @Override
        public boolean equals(UItem a, UItem b) { return a.id == b.id && a.longValue == b.longValue; }
        @Override
        public boolean contentsEquals(UItem a, UItem b) { return a.object == b.object && java.util.Objects.equals(a.object2, b.object2) && a.hideDivider == b.hideDivider; }
    }
}
