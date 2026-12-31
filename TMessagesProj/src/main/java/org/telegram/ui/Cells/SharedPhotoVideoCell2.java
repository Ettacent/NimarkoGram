/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import app.nimarkogram.messenger.utils.ui.SystemTextPaint;
import app.nimarkogram.messenger.icons.IconResources;
import app.nimarkogram.messenger.notifications.InAppNotifications;
import android.text.TextUtils;
import android.util.Pair;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.math.MathUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DownloadController;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.AvatarSpan;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.CanvasButton;
import org.telegram.ui.Components.CheckBoxBase;
import org.telegram.ui.Components.ColoredImageSpan;
import org.telegram.ui.Components.CombinedDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.FlickerLoadingView;
import org.telegram.ui.Components.Shaker;
import org.telegram.ui.Components.Text;
import org.telegram.ui.Components.VideoPlayer;
import org.telegram.ui.Components.spoilers.SpoilerEffect;
import org.telegram.ui.Components.spoilers.SpoilerEffect2;
import org.telegram.ui.PhotoViewer;
import org.telegram.ui.Stories.StoryWidgetsImageDecorator;
import org.telegram.ui.Stories.recorder.DominantColors;
import org.telegram.ui.Stories.recorder.StoryPrivacyBottomSheet;
import org.telegram.utils.grid.GridZoomCell;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;

public class SharedPhotoVideoCell2 extends FrameLayout implements GridZoomCell {

    public int imageReceiverColor = 0;
    public ImageReceiver imageReceiverFullSize = new ImageReceiver();
    public ImageReceiver imageReceiver = new ImageReceiver();
    public ImageReceiver blurImageReceiver = new ImageReceiver();
    private Shaker shaker;
    public int storyId;
    int currentAccount;
    public boolean isSearchingHashtag;
    MessageObject currentMessageObject;
    int currentParentColumnsCount;
    FlickerLoadingView globalGradientView;
    float imageAlpha = 1f;

    private boolean spaced;
    private float zoomScale = 1f, markScale = 1f;
    private final RectF markBounds = new RectF();

    boolean showVideoLayout;
    boolean showLivePhoto;
    StaticLayout videoInfoLayot;
    String videoText;
    boolean drawVideoIcon = true;

    private int privacyType;
    private Bitmap privacyBitmap;
    private Paint privacyPaint;

    boolean drawViews;
    AnimatedFloat viewsAlpha = new AnimatedFloat(this, 0, 350, CubicBezierInterpolator.EASE_OUT_QUINT);
    AnimatedTextView.AnimatedTextDrawable viewsText = new AnimatedTextView.AnimatedTextDrawable(false, true, true);

    private Text authorText;

    CheckBoxBase checkBoxBase;
    SharedResources sharedResources;
    private boolean attached;
    float highlightProgress;
    public boolean isFirst, isLast;
    public boolean isTop;

    private Drawable gradientDrawable;
    private boolean gradientDrawableLoading;

    private int gradientGeneration;
    private String boundStoryImageKey;
    private String boundStoryMediaKey;
    private Drawable boundStoryStrippedThumb, staleStoryStrippedThumb;
    public boolean isStory;
    public boolean isStoryUploading;
    public boolean isStoryPinned;

    static long lastUpdateDownloadSettingsTime;
    static boolean lastAutoDownload;

    private Path path = new Path();
    private SpoilerEffect mediaSpoilerEffect;
    private float spoilerRevealProgress;
    private ValueAnimator spoilerRevealAnimator;
    private float spoilerRevealX;
    private float spoilerRevealY;
    private float spoilerMaxRadius;
    private SpoilerEffect2 mediaSpoilerEffect2;
    private int mediaSpoilerAttachIndex = -1;
    private String spoilerBlurKey;
    private final Path rectPath = new Path();
    private Text sensitiveText, sensitiveTextShort, sensitiveTextShort2;

    public final static int STYLE_SHARED_MEDIA = 0;
    public final static int STYLE_CACHE = 1;
    private int style = STYLE_SHARED_MEDIA;

    private final Paint scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final AnimatedFloat animatedProgress = new AnimatedFloat(this, 0, 200, CubicBezierInterpolator.EASE_OUT_QUINT);

    CanvasButton canvasButton;

    private boolean check2, reorder;
    public void setCheck2() {
        this.check2 = true;
    }
    public void setReorder(boolean value) {
        this.reorder = value;
        invalidate();
    }

    public SharedPhotoVideoCell2(Context context, SharedResources sharedResources, int currentAccount) {
        super(context);
        this.sharedResources = sharedResources;
        this.currentAccount = currentAccount;

        setChecked(false, false);
        imageReceiver.setParentView(this);
        imageReceiverFullSize.setParentView(this);
        imageReceiver.setCrossfadeOnReady(false);
        imageReceiverFullSize.setCrossfadeOnReady(false);
        blurImageReceiver.setParentView(this);

        imageReceiver.setDelegate((imageReceiver1, set, thumb, memCache) -> {
            if (set) updateSpoilerBlur();
            if (set && !thumb && check2 && imageReceiver.getBitmap() != null) {
                imageReceiverColor = AndroidUtilities.getDominantColor(imageReceiver.getBitmap());
                if (checkBoxBase != null) {
                    checkBoxBase.setBackgroundColor(Theme.blendOver(imageReceiverColor, Theme.multAlpha(Color.WHITE, .25f)));
                }
            }
        });
        viewsText.setCallback(this);
        viewsText.setTextSize(dp(12));
        viewsText.setTextColor(Color.WHITE);
        viewsText.setTypeface(AndroidUtilities.bold());
        viewsText.setOverrideFullWidth(AndroidUtilities.displaySize.x);

        setWillNotDraw(false);
    }

    public void setStyle(int style) {
        if (this.style == style) {
            return;
        }
        this.style = style;
        if (style == STYLE_CACHE) {
            checkBoxBase = new CheckBoxBase(this, 21, null);
            checkBoxBase.setColor(-1, Theme.key_sharedMedia_photoPlaceholder, Theme.key_checkboxCheck);
            checkBoxBase.setDrawUnchecked(true);
            checkBoxBase.setBackgroundType(0);
            checkBoxBase.setBounds(0, 0, dp(24), dp(24));
            if (attached) {
                checkBoxBase.onAttachedToWindow();
            }
            canvasButton = new CanvasButton(this);
            canvasButton.setDelegate(() -> {
                onCheckBoxPressed();
            });
        }
    }

    public void onCheckBoxPressed() {

    }

    private TLRPC.MessageMedia getStoryMedia(MessageObject messageObject) {
        if (messageObject == null || messageObject.storyItem == null) return null;
        return messageObject.storyItem.media;
    }

    private boolean mediaEqual(TLRPC.MessageMedia a, TLRPC.MessageMedia b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        if (a.document != null) {
            return b.document != null && b.document.id == a.document.id;
        }
        if (a.photo != null) {
            return b.photo != null && b.photo.id == a.photo.id;
        }
        return false;
    }

    private TLRPC.Photo getStoryPhoto(MessageObject messageObject) {
        if (messageObject == null || messageObject.storyItem == null) return null;
        TLRPC.MessageMedia media = messageObject.storyItem.media;
        return media == null ? null : media.video_cover != null ? media.video_cover : media.photo;
    }

    private String getStoryMediaKey(MessageObject messageObject) {
        if (messageObject == null || !messageObject.isStory()) return null;
        TLRPC.MessageMedia media = getStoryMedia(messageObject);
        return messageObject.currentAccount + ":" + messageObject.getDialogId() + ":" + messageObject.getId()
                + ":" + (media == null || media.document == null ? 0 : media.document.id)
                + ":" + (media == null || media.photo == null ? 0 : media.photo.id)
                + ":" + (media == null || media.video_cover == null ? 0 : media.video_cover.id);
    }

    private volatile StoryPreviewRequest storyPreviewRequest;
    private boolean storyFullSizeRequested;
    private StoryPreviewRequest retainedPosterOwner;

    private static final class StoryPreviewRequest {
        final int account;
        final long accountSession, accountUser;
        final MessageObject owner;
        final TL_stories.StoryItem story;
        TLRPC.Document initialPoster;
        final TLRPC.MessageMedia media;
        final TLRPC.Document original;
        final ArrayList<TLRPC.Document> alternatives;
        TLRPC.Document document;
        Object lookup = new Object();
        boolean resolving;
        boolean needsRebind;
        String retainedFullSizeKey;

        StoryPreviewRequest(MessageObject message, TLRPC.MessageMedia media, TLRPC.Document preview) {
            account = message.currentAccount;
            accountSession = InAppNotifications.session(account);
            accountUser = UserConfig.getInstance(account).getClientUserId();
            owner = message;
            story = message.storyItem;
            initialPoster = MessageObject.isVideoDocument(preview) && canShowStoryPoster(message) ? preview : null;
            this.media = media;
            original = media.document;
            alternatives = new ArrayList<>(media.alt_documents);
            document = preview;
        }

        boolean matches(MessageObject message) {
            return message == owner && message.storyItem == story && message.storyItem.media == media
                    && original == media.document
                    && alternatives.equals(media.alt_documents);
        }
    }

    private static boolean canShowStoryPoster(MessageObject message) {
        return !message.hasMediaSpoilers() && TextUtils.isEmpty(MessagesController.getInstance(message.currentAccount)
                .getRestrictionReason(message.messageOwner.restriction_reason));
    }

    private static TLRPC.Document currentRendition(TLRPC.MessageMedia media, TLRPC.Document selected) {
        if (selected == null) return null;
        if (selected == media.document || media.alt_documents.contains(selected)) return selected;
        if (selected.id == 0) return null;
        if (media.document.id == selected.id) return media.document;
        for (TLRPC.Document alt : media.alt_documents) {
            if (alt != null && alt.id == selected.id) return alt;
        }
        return null;
    }

    private static boolean sameRendition(TLRPC.Document a, TLRPC.Document b) {
        if (a == null || b == null || a.id == 0 || a.id != b.id || a.dc_id != b.dc_id
                || a.size != b.size || !TextUtils.equals(a.mime_type, b.mime_type) || a.thumbs.size() != b.thumbs.size()) return false;
        for (int i = 0; i < a.thumbs.size(); i++) {
            TLRPC.PhotoSize x = a.thumbs.get(i), y = b.thumbs.get(i);
            if (x == y) continue;
            if (x == null || y == null || x.getClass() != y.getClass() || x.w != y.w || x.h != y.h
                    || !TextUtils.equals(x.type, y.type) || !Arrays.equals(x.bytes, y.bytes)) return false;
            if (x.location != y.location && (x.location == null || y.location == null
                    || x.location.volume_id != y.location.volume_id || x.location.local_id != y.location.local_id)) return false;
        }
        return true;
    }

    private boolean canReuseStoryLookup(StoryPreviewRequest old, StoryPreviewRequest fresh) {
        if (old == null || old.initialPoster == null || fresh.initialPoster == null
                || old.account != fresh.account || old.accountUser != fresh.accountUser
                || old.accountSession != fresh.accountSession
                || !InAppNotifications.isCurrent(fresh.account, fresh.accountUser, fresh.accountSession)
                || old.story.id <= 0 || old.story.id != fresh.story.id
                || old.story.dialogId == 0 || old.story.dialogId != fresh.story.dialogId
                || fresh.owner.uploadingStory != null || getStoryPhoto(fresh.owner) != null
                || !TextUtils.equals(boundStoryMediaKey, getStoryMediaKey(fresh.owner))
                || old.alternatives.size() != fresh.alternatives.size()
                || !sameRendition(old.original, fresh.original)) return false;
        for (int i = 0; i < old.alternatives.size(); i++) {
            if (!sameRendition(old.alternatives.get(i), fresh.alternatives.get(i))) return false;
        }
        return true;
    }

    private static boolean hasPreviewThumb(TLRPC.Document doc) {
        if (doc == null) return false;
        for (TLRPC.PhotoSize size : doc.thumbs) {
            if (size instanceof TLRPC.TL_photoStrippedSize) {
                if (size.bytes != null && size.bytes.length > 0) return true;
            } else if (size != null && size.location != null && !(size instanceof TLRPC.TL_photoSizeEmpty) && !(size instanceof TLRPC.TL_photoPathSize)) {
                return true;
            }
        }
        return false;
    }

    private TLRPC.Document getStoryPreviewDocument(MessageObject message) {
        TLRPC.MessageMedia media = getStoryMedia(message);
        if (media == null || media.document == null || media.video_cover != null
                || message.mediaThumb != null || (message.uploadingStory != null && message.uploadingStory.firstFramePath != null)
                || media.alt_documents == null || media.alt_documents.isEmpty()
                || MessagesController.getInstance(message.currentAccount).config.videoIgnoreAltDocuments.get()) {
            storyPreviewRequest = null;
            return media == null ? null : media.document;
        }
        TLRPC.Document original = media.document;
        if (message.messageOwner.media == media && message.videoQualities != null && message.videoQualities.size() > 1
                && message.highestQuality != null) {
            TLRPC.Document known = currentRendition(media, message.highestQuality.document);
            if (hasPreviewThumb(known)) {
                if (storyPreviewRequest == null || !storyPreviewRequest.matches(message) || storyPreviewRequest.document != known) {
                    storyPreviewRequest = new StoryPreviewRequest(message, media, known);
                }
                return known;
            }
        }
        if (storyPreviewRequest == null || !storyPreviewRequest.matches(message)) {
            StoryPreviewRequest previous = storyPreviewRequest;
            boolean originalHasThumb = hasPreviewThumb(original);
            for (TLRPC.Document alt : media.alt_documents) {
                if (MessageObject.isVideoDocument(alt) && hasPreviewThumb(alt)) {
                    StoryPreviewRequest request = new StoryPreviewRequest(message, media, originalHasThumb ? original : alt);
                    boolean startLookup = true;
                    if (canReuseStoryLookup(previous, request)) {
                        TLRPC.Document selected = currentRendition(media, previous.document);
                        if (hasPreviewThumb(selected)) {
                            request.lookup = previous.lookup;
                            request.initialPoster = request.document = selected;
                            startLookup = !previous.resolving;
                        }
                    }
                    request.resolving = true;
                    storyPreviewRequest = request;
                    if (startLookup) {
                        FileLoader.getInstance(request.account).getFileDatabase().getQueue().postRunnable(() -> resolveStoryPreview(request));
                    }
                    return request.document;
                }
            }
            storyPreviewRequest = null;
            return original;
        }
        return storyPreviewRequest.document;
    }

    private void resolveStoryPreview(StoryPreviewRequest request) {
        StoryPreviewRequest active = storyPreviewRequest;
        if (active == null || active.lookup != request.lookup) return;
        TLRPC.Document selected = request.original;
        try {
            FileLoader.getInstance(request.account).getFileDatabase().ensureDatabaseCreated();
            ArrayList<VideoPlayer.Quality> qualities = VideoPlayer.getQualities(request.account, request.original, request.alternatives, 0, false);
            if (qualities.size() > 1) {
                VideoPlayer.VideoUri best = VideoPlayer.getQualityForPlayer(qualities);
                if (best != null) selected = best.document;
            }
        } catch (Exception e) {
            FileLog.e(e);
            selected = null;
        }
        TLRPC.Document resolved = selected;
        AndroidUtilities.runOnUIThread(() -> {
            StoryPreviewRequest current = storyPreviewRequest;
            if (current == null || current.lookup != request.lookup) return;
            current.resolving = false;
            if (!current.matches(currentMessageObject)) return;
            TLRPC.Document document = currentRendition(current.media, resolved);
            if (!hasPreviewThumb(document) || current.document == document) return;
            current.document = document;
            current.needsRebind = true;
            applyResolvedStoryPreview();
        });
    }

    private void applyResolvedStoryPreview() {
        StoryPreviewRequest request = storyPreviewRequest;
        if (!attached || request == null || !request.needsRebind || !request.matches(currentMessageObject)) return;
        request.needsRebind = false;
        setMessageObject(currentMessageObject, currentParentColumnsCount);
    }

    private String getStoryImageKey(MessageObject messageObject, int columns, TLRPC.Document document) {
        if (messageObject == null || !messageObject.isStory()) return null;
        Object parent = messageObject.storyItem;
        TLRPC.Photo photo = getStoryPhoto(messageObject);
        ImageLocation image = null, thumb = null;
        if (messageObject.uploadingStory != null && messageObject.uploadingStory.firstFramePath != null) {
            image = ImageLocation.getForPath(messageObject.uploadingStory.firstFramePath);
        } else if (messageObject.mediaThumb != null) {
            image = messageObject.mediaThumb;
            thumb = messageObject.mediaSmallThumb;
        } else {
            int stride = columns <= 2 ? AndroidUtilities.getPhotoSize() : 320;
            if (photo != null) {
                TLRPC.PhotoSize small = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, 50);
                TLRPC.PhotoSize large = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, stride, false, small, true);
                image = ImageLocation.getForPhoto(large, photo);
                thumb = ImageLocation.getForPhoto(small == large ? null : small, photo);
            } else if (document != null) {
                TLRPC.PhotoSize small = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 50);
                TLRPC.PhotoSize large = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, stride, false, null, true);
                image = ImageLocation.getForDocument(large, document);
                thumb = ImageLocation.getForDocument(small, document);
            }
        }
        return messageObject.currentAccount + ":" + messageObject.getDialogId() + ":" + messageObject.getId()
                + ":" + (document == null ? 0 : document.id) + ":" + (photo == null ? 0 : photo.id)
                + ":" + (image == null ? null : image.getKey(parent, null, false))
                + ":" + (thumb == null ? null : thumb.getKey(parent, image, false));
    }

    private void updateStoryGradient(ImageReceiver imageReceiver) {
        if (gradientDrawable == null && !gradientDrawableLoading && imageReceiver.getBitmap() != null) {
            gradientDrawableLoading = true;
            final int generation = gradientGeneration;
            final String owner = boundStoryImageKey;
            DominantColors.getColors(false, imageReceiver.getBitmap(), Theme.isCurrentThemeDark(), colors -> {
                if (!gradientDrawableLoading || generation != gradientGeneration || !TextUtils.equals(owner, boundStoryImageKey)) {
                    return;
                }
                gradientDrawable = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);
                invalidate();
                gradientDrawableLoading = false;
            });
        }
    }
    private int getPrivacyType(MessageObject messageObject) {
        if (isStoryPinned) {
            return 100;
        } else if (isStory && messageObject != null && messageObject.storyItem != null) {
            if (messageObject.storyItem.parsedPrivacy == null) {
                messageObject.storyItem.parsedPrivacy = new StoryPrivacyBottomSheet.StoryPrivacy(currentAccount, messageObject.storyItem.privacy);
            }
            if (
                messageObject.storyItem.parsedPrivacy.type == StoryPrivacyBottomSheet.TYPE_CONTACTS ||
                messageObject.storyItem.parsedPrivacy.type == StoryPrivacyBottomSheet.TYPE_CLOSE_FRIENDS ||
                messageObject.storyItem.parsedPrivacy.type == StoryPrivacyBottomSheet.TYPE_SELECTED_CONTACTS
            ) {
                return messageObject.storyItem.parsedPrivacy.type;
            } else {
                return -1;
            }
        } else {
            return -1;
        }
    }

    private static void setPosterHandoff(ImageReceiver receiver, boolean keep) {
        receiver.setCrossfadeWithOldImage(keep);
        receiver.setCrossfadeAlpha((byte) (keep ? 2 : 1));
        receiver.setForceCrossfade(keep);
    }

    private static boolean retainPoster(ImageReceiver receiver, StoryPreviewRequest request, TLRPC.Document target, int stride) {
        if (receiver.getParentObject() != request.story || receiver.getCurrentAccount() != request.account
                || !receiver.getVisible() || receiver.isForcePreview() || !receiver.hasFullyVisibleImage()) return false;
        String oldKey = posterKey(request.initialPoster, stride, receiver);
        String newKey = posterKey(target, stride, receiver);
        if (newKey == null || oldKey == null || oldKey.equals(newKey) || !oldKey.equals(receiver.getImageKey())) return false;
        setPosterHandoff(receiver, true);
        return true;
    }

    private static String posterKey(TLRPC.Document doc, int stride, ImageReceiver receiver) {
        TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(doc.thumbs, stride, false, null, true);
        ImageLocation loc = ImageLocation.getForDocument(size, doc);
        return loc == null ? null : loc.getKey(receiver.getParentObject(), null, false) + "@" + receiver.getImageFilter();
    }

    private void endPosterHandoff() {
        for (ImageReceiver receiver : new ImageReceiver[]{imageReceiver, imageReceiverFullSize}) {
            if (receiver.isCrossfadingWithOldImage()) receiver.clearImage();
            setPosterHandoff(receiver, false);
        }
        retainedPosterOwner.retainedFullSizeKey = null;
        retainedPosterOwner = null;
    }

    private boolean updatePosterHandoff(MessageObject message, int columns, StoryPreviewRequest pending, TLRPC.Document target, String imageKey) {
        StoryPreviewRequest fresh = storyPreviewRequest;
        if (retainedPosterOwner != null && fresh != null && retainedPosterOwner != fresh
                && retainedPosterOwner.lookup == fresh.lookup) {
            for (ImageReceiver receiver : new ImageReceiver[]{imageReceiver, imageReceiverFullSize}) {
                if (!receiver.isCrossfadingWithOldImage() || !receiver.hasReadyImage()) {
                    if (receiver.isCrossfadingWithOldImage()) receiver.clearImage();
                    setPosterHandoff(receiver, false);
                }
            }
            fresh.retainedFullSizeKey = imageReceiverFullSize.isCrossfadingWithOldImage() ? retainedPosterOwner.retainedFullSizeKey : null;
            retainedPosterOwner = imageReceiver.isCrossfadingWithOldImage() || imageReceiverFullSize.isCrossfadingWithOldImage() ? fresh : null;
        }
        StoryPreviewRequest owner = retainedPosterOwner != null ? retainedPosterOwner : pending;
        if (owner == null) return false;
        boolean eligible = attached && owner.matches(message) && owner.initialPoster != null
                && InAppNotifications.isCurrent(owner.account, owner.accountUser, owner.accountSession)
                && currentParentColumnsCount == columns && TextUtils.equals(boundStoryMediaKey, getStoryMediaKey(message))
                && message.uploadingStory == null && message.mediaThumb == null && getStoryPhoto(message) == null
                && canShowStoryPoster(message);
        if (retainedPosterOwner != null) {
            if (eligible && TextUtils.equals(boundStoryImageKey, imageKey)
                    && (owner.retainedFullSizeKey == null || owner.retainedFullSizeKey.equals(getStoryImageKey(message, 1, target)))) return false;
            endPosterHandoff();
            return true;
        }
        if (eligible && target != owner.initialPoster && MessageObject.isVideoDocument(target)
                && (target == owner.original || owner.alternatives.contains(target))
                && TextUtils.equals(boundStoryImageKey, getStoryImageKey(message, columns, owner.initialPoster))) {
            boolean grid = retainPoster(imageReceiver, owner, target, columns <= 2 ? AndroidUtilities.getPhotoSize() : 320);
            boolean full = storyFullSizeRequested && retainPoster(imageReceiverFullSize, owner, target, AndroidUtilities.getPhotoSize());
            if (full) owner.retainedFullSizeKey = getStoryImageKey(message, 1, target);
            if (grid || full) retainedPosterOwner = owner;
        }
        return false;
    }

    public void setMessageObject(MessageObject messageObject, int parentColumnsCount) {
        if (messageObject != null && messageObject.isStory()) {
            imageReceiver.setCurrentAccount(messageObject.currentAccount);
            imageReceiverFullSize.setCurrentAccount(messageObject.currentAccount);
            blurImageReceiver.setCurrentAccount(messageObject.currentAccount);
        }
        MessageObject previous = currentMessageObject;
        boolean sameStory = previous != null && previous.isStory() && messageObject != null && messageObject.isStory()
                && previous.currentAccount == messageObject.currentAccount && previous.getDialogId() == messageObject.getDialogId()
                && previous.getId() == messageObject.getId();
        if (!sameStory) storyFullSizeRequested = false;
        String oldKey = boundStoryImageKey;
        int oldColumns = currentParentColumnsCount;
        StoryPreviewRequest pending = storyPreviewRequest;
        TLRPC.Document document = getStoryPreviewDocument(messageObject);
        String imageKey = getStoryImageKey(messageObject, Math.max(1, parentColumnsCount), document);
        boolean revoke = updatePosterHandoff(messageObject, parentColumnsCount, pending, document, imageKey);
        boolean rebind = revoke || pending != storyPreviewRequest;
        setMessageObject(messageObject, parentColumnsCount, false, document, imageKey, rebind);
        if (storyFullSizeRequested && (rebind || previous.storyItem != messageObject.storyItem
                || oldColumns != currentParentColumnsCount || !TextUtils.equals(oldKey, boundStoryImageKey))) {
            setMessageObject(messageObject, currentParentColumnsCount, true, document, imageKey, false);
        }
    }

    public void initFullSizeReceiver() {
        if (currentMessageObject != null && currentMessageObject.isStory()) {
            setMessageObject(currentMessageObject, currentParentColumnsCount);
            storyFullSizeRequested = true;
        }
        setMessageObject(currentMessageObject, currentParentColumnsCount, true, getStoryPreviewDocument(currentMessageObject), boundStoryImageKey, false);
    }

    private void setMessageObject(MessageObject messageObject, int parentColumnsCount, boolean fullSize,
                                  TLRPC.Document storyDocument, String storyImageKey, boolean forceRebind) {
        if (parentColumnsCount < 1) {
            parentColumnsCount = 1;
        }

        int oldParentColumnsCount = currentParentColumnsCount;
        currentParentColumnsCount = parentColumnsCount;
        if (currentMessageObject == null && messageObject == null) {
            return;
        }
        final String storyMediaKey = getStoryMediaKey(messageObject);
        final boolean storyMediaChanged = !TextUtils.equals(boundStoryMediaKey, storyMediaKey);
        final boolean storyImageChanged = storyMediaChanged || !TextUtils.equals(boundStoryImageKey, storyImageKey);
        if (currentMessageObject != null &&
            messageObject != null &&
            currentMessageObject.getId() == messageObject.getId() &&
            currentMessageObject.getDialogId() == messageObject.getDialogId() &&
            ((currentMessageObject != null ? currentMessageObject.uploadingStory : null) == (messageObject != null ? messageObject.uploadingStory : null)) &&
            ((currentMessageObject != null ? currentMessageObject.parentStoriesList : null) == (messageObject != null ? messageObject.parentStoriesList : null)) &&
            currentMessageObject.storyItem == messageObject.storyItem &&
            (messageObject.storyItem == null || (currentMessageObject.hasMediaSpoilers() == messageObject.hasMediaSpoilers()
                    && currentMessageObject.isMediaSpoilersRevealedInSharedMedia == messageObject.isMediaSpoilersRevealedInSharedMedia)) &&
            mediaEqual(getStoryMedia(currentMessageObject), getStoryMedia(messageObject)) &&
            !storyImageChanged &&
            oldParentColumnsCount == parentColumnsCount &&
            (privacyType == 100) == isStoryPinned &&
            privacyType == getPrivacyType(messageObject) &&
            !fullSize && !forceRebind
        ) {
            if (messageObject.isStory() && currentMessageObject != messageObject) {
                resetSpoilerReveal();
                currentMessageObject = messageObject;
            }
            return;
        }
        if (storyImageChanged) {
            if (storyMediaChanged || oldParentColumnsCount == parentColumnsCount) {
                staleStoryStrippedThumb = boundStoryStrippedThumb;
            }
            boundStoryStrippedThumb = messageObject != null ? messageObject.strippedThumb : null;
            boundStoryImageKey = storyImageKey;
            boundStoryMediaKey = storyMediaKey;
            gradientGeneration++;
            gradientDrawableLoading = false;
            gradientDrawable = null;
        }
        if (storyImageChanged || currentMessageObject != messageObject) {
            resetSpoilerReveal();
        }
        final boolean resized = !fullSize && !storyMediaChanged && oldParentColumnsCount != parentColumnsCount && currentMessageObject != null && messageObject != null
            && currentMessageObject.getId() == messageObject.getId() && currentMessageObject.getDialogId() == messageObject.getDialogId();
        currentMessageObject = messageObject;
        isStory = currentMessageObject != null && currentMessageObject.isStory();
        isStoryUploading = currentMessageObject != null && currentMessageObject.uploadingStory != null;
        updateSpoilers2();
        if (messageObject == null) {
            boundStoryStrippedThumb = staleStoryStrippedThumb = null;
            updateSpoilerBlur();
            imageReceiver.onDetachedFromWindow();
            imageReceiverFullSize.onDetachedFromWindow();
            blurImageReceiver.onDetachedFromWindow();
            videoText = null;
            drawViews = false;
            viewsAlpha.set(0f, true);
            viewsText.setText("", false);
            videoInfoLayot = null;
            showVideoLayout = false;
            showLivePhoto = false;
            gradientDrawableLoading = false;
            gradientDrawable = null;
            privacyType = -1;
            privacyBitmap = null;
            authorText = null;
            updateAccessibilityDescription();
            return;
        } else {
            if (attached) {
                imageReceiver.onAttachedToWindow();
                imageReceiverFullSize.onAttachedToWindow();
                blurImageReceiver.onAttachedToWindow();
            }
        }

        final ImageReceiver imageReceiver = fullSize ? imageReceiverFullSize : this.imageReceiver;
        imageReceiver.setCrossfadeWithOldImage(resized);
        imageReceiver.setCrossfadeAlpha(resized ? (byte) 2 : (byte) 1);

        String restrictionReason = MessagesController.getInstance(currentAccount).getRestrictionReason(messageObject.messageOwner.restriction_reason);
        String imageFilter;
        int stride;
        int width = (int) (AndroidUtilities.displaySize.x / parentColumnsCount / AndroidUtilities.density);
        if (fullSize) {
            width = (int) (AndroidUtilities.displaySize.x / AndroidUtilities.density) * 3 / 5;
        }
        imageFilter = sharedResources.getFilterString(width);
        boolean showImageStub = false;
        if (parentColumnsCount <= 2 || fullSize) {
            stride = AndroidUtilities.getPhotoSize();
        } else if (parentColumnsCount == 3) {
            stride = 320;
        } else if (parentColumnsCount == 5) {
            stride = 320;
        } else {
            stride = 320;
        }
        videoText = null;
        videoInfoLayot = null;
        showVideoLayout = false;
        showLivePhoto = false;
        this.imageReceiver.clearDecorators();
        this.imageReceiverFullSize.clearDecorators();
        if (isStory && messageObject.storyItem.views != null) {
            drawViews = messageObject.storyItem.views.views_count > 0;
            viewsText.setText(AndroidUtilities.formatWholeNumber(messageObject.storyItem.views.views_count, 0), false);
        } else {
            drawViews = false;
            viewsAlpha.set(0f, true);
            viewsText.setText("", false);
        }
        viewsAlpha.set(drawViews ? 1f : 0f, true);
        final Drawable strippedThumb = isStory && messageObject.strippedThumb == staleStoryStrippedThumb ? null : messageObject.strippedThumb;
        Object parentObject = messageObject.isStory() ? messageObject.storyItem : messageObject;
        if (!TextUtils.isEmpty(restrictionReason)) {
            showImageStub = true;
        } else if (messageObject.storyItem != null && messageObject.storyItem.media instanceof TLRPC.TL_messageMediaUnsupported) {
            messageObject.storyItem.dialogId = messageObject.getDialogId();
            Drawable icon = getContext().getResources().getDrawable(R.drawable.msg_emoji_recent).mutate();
            icon.setColorFilter(new PorterDuffColorFilter(0x40FFFFFF, PorterDuff.Mode.SRC_IN));
            imageReceiver.setImageBitmap(new CombinedDrawable(new ColorDrawable(0xFF333333), icon));
        } else if (messageObject.uploadingStory != null && messageObject.uploadingStory.firstFramePath != null) {
            imageReceiver.setImage(ImageLocation.getForPath(messageObject.uploadingStory.firstFramePath), imageFilter, null, null, parentObject, 0);
        } else {
            final TLRPC.Document video = isStory ? storyDocument : messageObject.getDocument();
            final TLRPC.MessageMedia storyMedia = getStoryMedia(messageObject);
            final TLRPC.Photo photo = isStory ? storyMedia != null ? storyMedia.photo : null : messageObject.getPhoto();
            final TLRPC.Photo storyPhoto = getStoryPhoto(messageObject);
            final ArrayList<TLRPC.PhotoSize> photoThumbs = storyPhoto != null ? storyPhoto.sizes : messageObject.photoThumbs;
            final TLObject photoThumbsObject = storyPhoto != null ? storyPhoto : messageObject.photoThumbsObject;
            if (MessageObject.isVideoDocument(video)) {
                showVideoLayout = !messageObject.isLivePhoto();
                showLivePhoto = messageObject.isLivePhoto();
                if (parentColumnsCount != 9 && !messageObject.isLivePhoto()) {
                    videoText = AndroidUtilities.formatShortDuration((int) messageObject.getDuration());
                }
                if (messageObject.mediaThumb != null) {
                    if (strippedThumb != null) {
                        imageReceiver.setImage(messageObject.mediaThumb, imageFilter, strippedThumb, null, parentObject, 0);
                    } else {
                        imageReceiver.setImage(messageObject.mediaThumb, imageFilter, messageObject.mediaSmallThumb, imageFilter + "_b", null, 0, null, parentObject, 0);
                    }
                } else if (isStory ? storyMedia != null && storyMedia.video_cover != null : messageObject.hasVideoCover()) {
                    TLRPC.PhotoSize currentPhotoObjectThumb = FileLoader.getClosestPhotoSizeWithSize(photoThumbs, 50);
                    TLRPC.PhotoSize currentPhotoObject = FileLoader.getClosestPhotoSizeWithSize(photoThumbs, stride, false, currentPhotoObjectThumb, isStory);
                    if (currentPhotoObject == currentPhotoObjectThumb) {
                        currentPhotoObjectThumb = null;
                    }
                    if (strippedThumb != null) {
                        imageReceiver.setImage(ImageLocation.getForObject(currentPhotoObject, photoThumbsObject), imageFilter, null, null, strippedThumb, currentPhotoObject != null ? currentPhotoObject.size : 0, null, parentObject, messageObject.shouldEncryptPhotoOrVideo() ? 2 : 1);
                    } else {
                        imageReceiver.setImage(ImageLocation.getForObject(currentPhotoObject, photoThumbsObject), imageFilter, ImageLocation.getForObject(currentPhotoObjectThumb, photoThumbsObject), imageFilter + "_b", currentPhotoObject != null ? currentPhotoObject.size : 0, null, parentObject, messageObject.shouldEncryptPhotoOrVideo() ? 2 : 1);
                    }
                } else {
                    TLRPC.Document document = video;
                    TLRPC.PhotoSize thumb = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 50);
                    TLRPC.PhotoSize qualityThumb = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, stride, false, null, isStory);
                    if (thumb == qualityThumb && !isStory) {
                        qualityThumb = null;
                    }
                    if (thumb != null) {
                        if (strippedThumb != null) {
                            imageReceiver.setImage(ImageLocation.getForDocument(qualityThumb, document), imageFilter, strippedThumb, null, parentObject, 0);
                        } else {
                            imageReceiver.setImage(ImageLocation.getForDocument(qualityThumb, document), imageFilter, ImageLocation.getForDocument(thumb, document), imageFilter + "_b", null, 0, null, parentObject, 0);
                        }
                    } else {
                        showImageStub = true;
                    }
                }
            } else if (photo != null && !photoThumbs.isEmpty()) {
                if (isStory || messageObject.mediaExists || canAutoDownload(messageObject)) {
                    if (messageObject.mediaThumb != null) {
                        if (strippedThumb != null) {
                            imageReceiver.setImage(messageObject.mediaThumb, imageFilter, strippedThumb, null, parentObject, 0);
                        } else {
                            imageReceiver.setImage(messageObject.mediaThumb, imageFilter, messageObject.mediaSmallThumb, imageFilter + "_b", null, 0, null, parentObject, 0);
                        }
                    } else {
                        TLRPC.PhotoSize currentPhotoObjectThumb = FileLoader.getClosestPhotoSizeWithSize(photoThumbs, 50);
                        TLRPC.PhotoSize currentPhotoObject = FileLoader.getClosestPhotoSizeWithSize(photoThumbs, stride, false, currentPhotoObjectThumb, isStory);
                        if (currentPhotoObject == currentPhotoObjectThumb) {
                            currentPhotoObjectThumb = null;
                        }
                        if (strippedThumb != null) {
                            imageReceiver.setImage(ImageLocation.getForObject(currentPhotoObject, photoThumbsObject), imageFilter, null, null, strippedThumb, currentPhotoObject != null ? currentPhotoObject.size : 0, null, parentObject, messageObject.shouldEncryptPhotoOrVideo() ? 2 : 1);
                        } else {
                            imageReceiver.setImage(ImageLocation.getForObject(currentPhotoObject, photoThumbsObject), imageFilter, fullSize ? null : ImageLocation.getForObject(currentPhotoObjectThumb, photoThumbsObject), imageFilter + "_b", currentPhotoObject != null ? currentPhotoObject.size : 0, null, parentObject, messageObject.shouldEncryptPhotoOrVideo() ? 2 : 1);
                        }
                    }
                } else {
                    if (strippedThumb != null) {
                        imageReceiver.setImage(null, null, null, null, strippedThumb, 0, null, parentObject, 0);
                    } else {
                        TLRPC.PhotoSize currentPhotoObjectThumb = FileLoader.getClosestPhotoSizeWithSize(photoThumbs, 50);
                        imageReceiver.setImage(null, null, ImageLocation.getForObject(currentPhotoObjectThumb, photoThumbsObject), "b", null, 0, null, parentObject, 0);
                    }
                }
            } else {
                showImageStub = true;
            }
        }

        if (showImageStub) {
            imageReceiver.setImageBitmap(ContextCompat.getDrawable(getContext(), R.drawable.photo_placeholder_in));
        }
        imageReceiver.setCrossfadeWithOldImage(false);
        if (resized) {
            imageReceiver.releaseOldImageIfReplaced();
        }

        updateSpoilerBlur();
        if (messageObject != null && messageObject.storyItem != null) {
            imageReceiver.addDecorator(new StoryWidgetsImageDecorator(messageObject.storyItem));
        }

        setPrivacyType(getPrivacyType(messageObject));

        if (isSearchingHashtag) {
            final long did = messageObject.getDialogId();
            SpannableStringBuilder sb = new SpannableStringBuilder("x ");
            sb.append(MessagesController.getInstance(currentAccount).getPeerName(did));
            AvatarSpan avatar = new AvatarSpan(this, currentAccount, parentColumnsCount == 2 ? 16f : 13.66f);
            avatar.setDialogId(did);
            sb.setSpan(avatar, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            authorText = Text.ui(sb, parentColumnsCount == 2 ? 14f : 10.1666f,  AndroidUtilities.bold());
        }

        updateAccessibilityDescription();
        invalidate();
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        try {
            if (currentMessageObject != null) {
                info.setEnabled(true);
                info.setClickable(true);
                info.addAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private void updateAccessibilityDescription() {
        try {
            final MessageObject m = currentMessageObject;
            if (m == null) {
                setContentDescription(null);
                return;
            }
            final boolean isStoryItem = m.isStory();
            final StringBuilder sb = new StringBuilder();
            if (isStoryItem && isStoryPinned) {
                sb.append(getString(R.string.AccDescrStoryPinned));
            }
            String typeText;
            int durationSec = 0;
            if (m.isLivePhoto()) {
                typeText = getString(R.string.AccDescrLivePhoto);
            } else if (m.isRoundVideo()) {
                typeText = getString(R.string.AccDescrRoundVideo);
                durationSec = (int) m.getDuration();
            } else if (m.isVideo() || m.isVideoStory()) {
                typeText = getString(R.string.AttachVideo);
                durationSec = (int) m.getDuration();
            } else {
                typeText = getString(R.string.AttachPhoto);
            }
            if (sb.length() > 0) sb.append(", ");
            sb.append(typeText);
            if (durationSec > 0) {
                sb.append(", ").append(LocaleController.formatDuration(durationSec));
            }
            if (isStoryItem && m.storyItem != null) {
                if (m.storyItem.views != null && m.storyItem.views.views_count > 0) {
                    sb.append(", ").append(LocaleController.formatPluralString("Views", m.storyItem.views.views_count));
                }
                if (m.storyItem.date > 0) {
                    sb.append(", ").append(LocaleController.formatString(R.string.AccDescrPostedDate, LocaleController.formatDateAudio(m.storyItem.date, false)));
                }
            }
            setContentDescription(sb.toString());
        } catch (Exception e) {
            FileLog.e(e);
            try {
                setContentDescription(null);
            } catch (Exception ignored) {}
        }
    }

    private void setPrivacyType(int type) {
        final boolean changed = privacyType != type;
        privacyType = type;
        privacyBitmap = null;
        int resId;
        switch (type) {
            case 100: resId = R.drawable.msg_pin_mini; break;
            case StoryPrivacyBottomSheet.TYPE_CONTACTS: resId = R.drawable.msg_folders_private; break;
            case StoryPrivacyBottomSheet.TYPE_CLOSE_FRIENDS: resId = R.drawable.msg_stories_closefriends; break;
            case StoryPrivacyBottomSheet.TYPE_SELECTED_CONTACTS: resId = R.drawable.msg_folders_groups; break;
            default: resId = 0;
        }
        if (resId != 0) {
            privacyBitmap = sharedResources.getPrivacyBitmap(getContext(), resId);
        }
        if (changed) {
        invalidate();
        }
    }

    private boolean canAutoDownload(MessageObject messageObject) {
        if (System.currentTimeMillis() - lastUpdateDownloadSettingsTime > 5000) {
            lastUpdateDownloadSettingsTime = System.currentTimeMillis();
            lastAutoDownload = DownloadController.getInstance(currentAccount).canDownloadMedia(messageObject);
        }
        return lastAutoDownload;
    }

    public void setVideoText(String videoText, boolean drawVideoIcon) {
        this.videoText = videoText;
        showVideoLayout = videoText != null;
        showLivePhoto = false;
        if (showVideoLayout && videoInfoLayot != null && !videoInfoLayot.getText().toString().equals(videoText)) {
            videoInfoLayot = null;
        }
        this.drawVideoIcon = drawVideoIcon;
    }

    private float getPadding() {
        if (spaced) {
            return 0;
        }
        return currentParentColumnsCount == 9 ? dpf2(1) : dpf2(2);
    }

    public void setSpaced(boolean spaced) {
        if (this.spaced != spaced) {
            this.spaced = spaced;
            invalidate();
        }
    }

    @Override
    public void setZoomScale(float scale, float markScale) {
        if (scale > 0f && (zoomScale != scale || this.markScale != markScale)) {
            zoomScale = scale;
            this.markScale = markScale;
            invalidate();
        }
    }

    private final RectF bounds = new RectF();
    private final Path imageOutline = new Path();
    private final float[] imageRadii = new float[8];
    private boolean loadingPlaceholderDrawn;

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        drawImpl(canvas, false, 1f, 1f, 1f);
    }

    private void drawImpl(Canvas canvas, boolean useFullSize, float sizeProgress, float receiverAlpha, float customsAlpha) {
        final float padding = getPadding() * sizeProgress;
        final float leftpadding = isFirst ? padding : 0;
        final float rightpadding = padding;
        final float toppadding = 0;
        final float bottompadding = padding;
        final float reorderingF = animatedReordering.set(reordering);

        final float imageWidth = getMeasuredWidth() - leftpadding - rightpadding;
        final float imageHeight = getMeasuredHeight() - toppadding - bottompadding;

        final ImageReceiver imageReceiver = useFullSize ? imageReceiverFullSize : this.imageReceiver;
        imageReceiver.setAlpha(receiverAlpha);

        if (imageAlpha != 1f) {
            canvas.saveLayerAlpha(0, 0, leftpadding + rightpadding + imageWidth, toppadding + bottompadding + imageHeight, (int) (255 * imageAlpha), Canvas.ALL_SAVE_FLAG);
        } else {
            canvas.save();
        }

        if (((checkBoxBase != null && checkBoxBase.isChecked()) || PhotoViewer.isShowingImage(currentMessageObject)) && !check2) {
            canvas.drawRect(leftpadding, toppadding, leftpadding + imageWidth - rightpadding, toppadding + imageHeight - bottompadding, sharedResources.backgroundPaint);
        }

        if (isStory && currentParentColumnsCount == 1) {
            final float w = getHeight() * .72f;
            if (gradientDrawable == null) {
                updateStoryGradient(imageReceiver);
            } else {
                gradientDrawable.setBounds(0, 0, getWidth(), getHeight());
                gradientDrawable.draw(canvas);
            }
            imageReceiver.setImageCoords((imageWidth - w) / 2, 0, w, getHeight());
        } else if (checkBoxProgress > 0) {
            float offset = dp(check2 ? 7 : 10) * checkBoxProgress;
            imageReceiver.setImageCoords(leftpadding + offset, padding + offset, imageWidth - offset * 2, imageHeight - offset * 2);
        } else {
            imageReceiver.setImageCoords(leftpadding, padding, imageWidth, imageHeight);
        }
        blurImageReceiver.setImageCoords(imageReceiver.getImageX(), imageReceiver.getImageY(), imageReceiver.getImageWidth(), imageReceiver.getImageHeight());
        final float corner = dp(18) / zoomScale, small = dp(1) / zoomScale, checked = dp(8) / zoomScale;
        imageRadii[0] = imageRadii[1] = lerp(isFirst && isTop ? corner : small, checked, checkBoxProgress);
        imageRadii[2] = imageRadii[3] = lerp(isLast && isTop ? corner : small, checked, checkBoxProgress);
        imageRadii[4] = imageRadii[5] = imageRadii[6] = imageRadii[7] = lerp(small, checked, checkBoxProgress);
        imageReceiver.setRoundRadius((int) imageRadii[0], (int) imageRadii[2], (int) imageRadii[4], (int) imageRadii[6]);
        bounds.set(imageReceiver.getImageX(), imageReceiver.getImageY(), imageReceiver.getImageX2(), imageReceiver.getImageY2());
        imageOutline.rewind();
        imageOutline.addRoundRect(bounds, imageRadii, Path.Direction.CW);
        final boolean waitingForImage = (currentMessageObject == null && style != STYLE_CACHE) || !imageReceiver.hasBitmapImage();
        if (waitingForImage || loadingPlaceholderDrawn && imageReceiver.getCurrentAlpha() < 1f) {
            canvas.drawPath(imageOutline, sharedResources.backgroundPaint);
            loadingPlaceholderDrawn = true;
            if (!waitingForImage) invalidate();
        } else {
            loadingPlaceholderDrawn = false;
        }
        if (check2) {
            canvas.save();
            if (reorder || reordering) {
                canvas.translate(imageReceiver.getCenterX(), imageReceiver.getCenterY());
                if (shaker == null) shaker = new Shaker(this);
                shaker.concat(canvas, Math.max(checkBoxProgress, reorderingF));
                canvas.scale(1f - reorderingF * 0.075f, 1f - reorderingF * 0.075f);
                canvas.translate(-imageReceiver.getCenterX(), -imageReceiver.getCenterY());
            }
        }
        if (!PhotoViewer.isShowingImage(currentMessageObject)) {
            imageReceiver.draw(canvas);
            if (currentMessageObject != null && currentMessageObject.hasMediaSpoilers() && !currentMessageObject.isMediaSpoilersRevealedInSharedMedia) {
                canvas.save();
                canvas.clipPath(imageOutline);

                if (spoilerRevealProgress != 0f) {
                    path.rewind();
                    path.addCircle(spoilerRevealX, spoilerRevealY, spoilerMaxRadius * spoilerRevealProgress, Path.Direction.CW);

                    canvas.clipPath(path, Region.Op.DIFFERENCE);
                }

                blurImageReceiver.draw(canvas);

                if (mediaSpoilerEffect2 != null) {
                    canvas.save();
                    canvas.translate(imageReceiver.getImageX(), imageReceiver.getImageY());
                    mediaSpoilerEffect2.draw(canvas, this, (int) Math.ceil(imageReceiver.getImageWidth()), (int) Math.ceil(imageReceiver.getImageHeight()));
                    canvas.restore();
                } else {
                    if (mediaSpoilerEffect == null) {
                        mediaSpoilerEffect = new SpoilerEffect();
                        mediaSpoilerEffect.setParentView(this);
                    }
                    int sColor = Color.WHITE;
                    mediaSpoilerEffect.setColor(ColorUtils.setAlphaComponent(sColor, (int) (Color.alpha(sColor) * 0.325f)));
                    mediaSpoilerEffect.setBounds((int) imageReceiver.getImageX(), (int) imageReceiver.getImageY(), (int) imageReceiver.getImageX2(), (int) imageReceiver.getImageY2());
                    mediaSpoilerEffect.draw(canvas);
                }
                canvas.restore();

                if (currentMessageObject.isSensitive()) {
                    if (sensitiveText == null) {
                        SpannableStringBuilder sensitiveTextString = new SpannableStringBuilder("x " + getString(R.string.MessageSensitiveContent));
                        ColoredImageSpan span = new ColoredImageSpan(R.drawable.filled_sensitive);
                        sensitiveTextString.setSpan(span, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        sensitiveText = Text.ui(sensitiveTextString, 14, AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
                    }
                    int textPadding = 13, textHeight = 32;
                    Text text = sensitiveText;
                    if (imageWidth < 2 * dp(textPadding) + text.getCurrentWidth()) {
                        if (sensitiveTextShort == null) {
                            SpannableStringBuilder sensitiveTextString = new SpannableStringBuilder("x " + getString(R.string.MessageSensitiveContentShort));
                            ColoredImageSpan span = new ColoredImageSpan(R.drawable.filled_sensitive);
                            sensitiveTextString.setSpan(span, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                            sensitiveTextShort = Text.ui(sensitiveTextString, 14, AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
                        }
                        text = sensitiveTextShort;
                    }
                    if (imageWidth < 2 * dp(textPadding + textPadding) + text.getCurrentWidth()) {
                        if (sensitiveTextShort2 == null) {
                            SpannableStringBuilder sensitiveTextString = new SpannableStringBuilder(getString(R.string.MessageSensitiveContentShort));
                            sensitiveTextShort2 = Text.ui(sensitiveTextString, 13, AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM));
                        }
                        text = sensitiveTextShort2;
                        textPadding = 10;
                        textHeight = 28;
                    }

                    final float cx = imageReceiver.getImageX() + imageReceiver.getImageWidth() / 2f;
                    final float cy = imageReceiver.getImageY() + imageReceiver.getImageHeight() / 2f;
                    final float w = text.getCurrentWidth() + dp(textPadding + textPadding);
                    final float h = dp(textHeight), r = h / 2f;
                    float s = lerp(.8f, 1f, 1f - spoilerRevealProgress);
                    AndroidUtilities.rectTmp.set(cx - w / 2f * s, cy - h / 2f * s, cx + w / 2f * s, cy + h / 2f * s);

                    rectPath.reset();
                    rectPath.addRoundRect(AndroidUtilities.rectTmp, r, r, Path.Direction.CW);
                    canvas.save();
                    canvas.clipPath(rectPath);
                    float wasAlpha = blurImageReceiver.getAlpha();
                    blurImageReceiver.setAlpha((1f - spoilerRevealProgress) * wasAlpha);
                    blurImageReceiver.draw(canvas);
                    blurImageReceiver.setAlpha(wasAlpha);
                    canvas.restore();

                    final Paint timeBackgroundPaint = Theme.getThemePaint(Theme.key_paint_chatTimeBackground);
                    int oldAlpha = timeBackgroundPaint.getAlpha();
                    timeBackgroundPaint.setAlpha((int) (oldAlpha * (1f - spoilerRevealProgress) * .35f));
                    canvas.drawRoundRect(AndroidUtilities.rectTmp, r, r, timeBackgroundPaint);
                    timeBackgroundPaint.setAlpha(oldAlpha);

                    canvas.save();
                    canvas.scale(s, s, cx, cy);
                    text.draw(canvas, cx - w / 2f + dp(textPadding), cy, 0xFFFFFFFF, 1f - spoilerRevealProgress);
                    canvas.restore();
                }

                invalidate();
            }
            if (!isSearchingHashtag && highlightProgress > 0) {
                sharedResources.highlightPaint.setColor(ColorUtils.setAlphaComponent(Color.BLACK, (int) (0.5f * highlightProgress * 255)));
                canvas.drawRect(imageReceiver.getDrawRegion(), sharedResources.highlightPaint);
            }
        }
        if (isStoryUploading) {
            scrimPaint.setColor(0x30000000);
            canvas.drawRect(imageReceiver.getDrawRegion(), scrimPaint);
            progressPaint.setStyle(Paint.Style.STROKE);
            progressPaint.setColor(Color.WHITE);
            progressPaint.setStrokeWidth(dp(3));
            progressPaint.setStrokeJoin(Paint.Join.ROUND);
            progressPaint.setStrokeCap(Paint.Cap.ROUND);
            final float r = dp(18);
            AndroidUtilities.rectTmp.set(
                    imageReceiver.getCenterX() - r, imageReceiver.getCenterY() - r,
                    imageReceiver.getCenterX() + r, imageReceiver.getCenterY() + r
            );
            final float a = (System.currentTimeMillis() % 1500L) / 1500f * 360f;
            canvas.drawArc(AndroidUtilities.rectTmp, a, animatedProgress.set(lerp(0.15f, 0.95f, currentMessageObject != null ? currentMessageObject.getProgress() : 0f)) * 360, false, progressPaint);
            invalidate();
        }

        bounds.set(imageReceiver.getImageX(), imageReceiver.getImageY(), imageReceiver.getImageX2(), imageReceiver.getImageY2());
        final RectF marks = scaleMarks(canvas, bounds);
        if (showLivePhoto && Theme.chat_livePhoto != null) {
            Theme.chat_livePhoto.setBounds(
                (int) (marks.left + dp(8)),
                (int) (marks.top  + dp(8)),
                (int) (marks.left + dp(8) + Theme.chat_livePhoto.getIntrinsicWidth() * 0.75f),
                (int) (marks.top  + dp(8) + Theme.chat_livePhoto.getIntrinsicHeight() * 0.75f)
            );
            Theme.chat_livePhoto.draw(canvas);
        }
        drawDuration(canvas, marks, customsAlpha);
        drawViews(canvas, marks, customsAlpha);
        if (!isSearchingHashtag) {
            drawPrivacy(canvas, marks, customsAlpha);
        } else {
            drawAuthor(canvas, marks, customsAlpha);
        }
        if (marks != bounds) {
            canvas.restore();
        }
        if (check2) {
            canvas.restore();
        }

        if (checkBoxBase != null && (style == STYLE_CACHE || checkBoxBase.getProgress() != 0)) {
            canvas.save();
            if (check2 && (reorder || reordering)) {
                canvas.translate(imageReceiver.getCenterX(), imageReceiver.getCenterY());
                if (shaker == null) shaker = new Shaker(this);
                shaker.concat(canvas, .5f * Math.max(checkBoxProgress, reorderingF));
                canvas.scale(1f - reorderingF * 0.075f, 1f - reorderingF * 0.075f);
                canvas.translate(-imageReceiver.getCenterX(), -imageReceiver.getCenterY());
            }
            final float width = imageWidth * zoomScale;
            if (zoomScale != 1f) {
                canvas.scale(1f / zoomScale, 1f / zoomScale);
            }
            float x, y;
            if (style == STYLE_CACHE) {
                x = width + dp(2) - dp(25) - dp(4);
                y = dp(4);
            } else if (check2) {
                x = width + dp(2) - dp(22 + 5 * checkBoxProgress);
                y = dp(-2) + dp(5) * checkBoxProgress;
            } else {
                x = width + dp(2) - dp(25);
                y = 0;
            }
            if (markScale != 1f) {
                canvas.scale(markScale, markScale, x + checkBoxBase.bounds.width(), y);
            }
            canvas.translate(x, y);
            checkBoxBase.draw(canvas);
            if (canvasButton != null) {
                AndroidUtilities.rectTmp.set(x, y, x + checkBoxBase.bounds.width(), y + checkBoxBase.bounds.height());
                canvasButton.setRect(AndroidUtilities.rectTmp);
            }
            canvas.restore();
        }

        canvas.restore();
    }

    private RectF scaleMarks(Canvas canvas, RectF bounds) {
        if (zoomScale == 1f) {
            return bounds;
        }
        canvas.save();
        canvas.scale(1f / zoomScale, 1f / zoomScale, bounds.left, bounds.top);
        markBounds.set(bounds.left, bounds.top, bounds.left + bounds.width() * zoomScale, bounds.top + bounds.height() * zoomScale);
        return markBounds;
    }

    private Path clipPath;

    public void customDraw(View view, Canvas canvas, float width, float height, float progress) {
        canvas.save();

        if (clipPath == null) {
            clipPath = new Path();
        }
        clipPath.rewind();

        AndroidUtilities.rectTmp.set(0, 0, width, height);
        float r = dp(12) * progress;
        clipPath.addRoundRect(AndroidUtilities.rectTmp, r, r, Path.Direction.CW);
        clipPath.close();

        canvas.clipPath(clipPath);
        canvas.scale(width / getWidth(), height / getHeight());

        boolean fullSizeReady = imageReceiverFullSize.hasImageLoaded() || imageReceiverFullSize.isCrossfadingWithOldImage();

        if (!fullSizeReady || progress < 1) {
            drawImpl(canvas, false, 1f - progress, 1f, 1f - progress);
        }
        if (fullSizeReady && progress > 0) {
            drawImpl(canvas, true, 1f - progress, progress, 0f);
        }

        canvas.restore();
    }

    public void drawDuration(Canvas canvas, RectF bounds, float alpha) {
        if (!showVideoLayout || imageReceiver != null && !imageReceiver.getVisible()) {
            return;
        }

        final float fwidth = bounds.width() + dp(20) * checkBoxProgress;
        final float scale = bounds.width() / fwidth;

        if (alpha < 1) {
            alpha = (float) Math.pow(alpha, 8);
        }

        canvas.save();
        canvas.translate(bounds.left, bounds.top);
        canvas.scale(scale, scale, 0, bounds.height());
        canvas.clipRect(0, 0, bounds.width(), bounds.height());
        if (currentParentColumnsCount != 9 && videoInfoLayot == null && videoText != null) {
            int textWidth = (int) Math.ceil(sharedResources.textPaint.measureText(videoText));
            videoInfoLayot = new StaticLayout(videoText, sharedResources.textPaint, textWidth, Layout.Alignment.ALIGN_NORMAL, 1.0f, 0.0f, false);
        } else if ((currentParentColumnsCount >= 9 || videoText == null) && videoInfoLayot != null) {
            videoInfoLayot = null;
        }
        final boolean up = viewsOnLeft(fwidth);
        int width = dp(8) + (videoInfoLayot != null ? videoInfoLayot.getWidth() : 0) + (drawVideoIcon ? dp(10) : 0);
        canvas.translate(dp(5), dp(1) + bounds.height() - dp(17) - dp(4) - (up ? dp(17 + 5) : 0));
        AndroidUtilities.rectTmp.set(0, 0, width, dp(17));
        int oldAlpha = Theme.chat_timeBackgroundPaint.getAlpha();
        Theme.chat_timeBackgroundPaint.setAlpha((int) (oldAlpha * alpha));
        canvas.drawRoundRect(AndroidUtilities.rectTmp, dp(4), dp(4), Theme.chat_timeBackgroundPaint);
        Theme.chat_timeBackgroundPaint.setAlpha(oldAlpha);
        if (drawVideoIcon) {
            canvas.save();
            canvas.translate(videoInfoLayot == null ? dp(5) : dp(4), (dp(17) - sharedResources.playDrawable.getIntrinsicHeight()) / 2f);
            sharedResources.playDrawable.setAlpha((int) (255 * imageAlpha * alpha));
            sharedResources.playDrawable.draw(canvas);
            canvas.restore();
        }
        if (videoInfoLayot != null) {
            canvas.translate(dp(4 + (drawVideoIcon ? 10 : 0)), (dp(17) - videoInfoLayot.getHeight()) / 2f);
            oldAlpha = sharedResources.textPaint.getAlpha();
            sharedResources.textPaint.setAlpha((int) (oldAlpha * alpha));
            videoInfoLayot.draw(canvas);
            sharedResources.textPaint.setAlpha(oldAlpha);
        }
        canvas.restore();
    }

    public void updateViews() {
        if (isStory && currentMessageObject != null && currentMessageObject.storyItem != null && currentMessageObject.storyItem.views != null) {
            drawViews = currentMessageObject.storyItem.views.views_count > 0;
            viewsText.setText(AndroidUtilities.formatWholeNumber(currentMessageObject.storyItem.views.views_count, 0), true);
        } else {
            drawViews = false;
            viewsText.setText("", false);
        }
    }

    public boolean viewsOnLeft(float width) {
        if (!isStory || currentParentColumnsCount >= 5) {
            return false;
        }
        final int viewsWidth = dp(18 + 8) + (int) viewsText.getCurrentWidth();
        final int durationWidth = showVideoLayout ? dp(8) + (videoInfoLayot != null ? videoInfoLayot.getWidth() : 0) + (drawVideoIcon ? dp(10) : 0) : 0;
        final int padding = viewsWidth > 0 && durationWidth > 0 ? dp(8) : 0;
        final int totalWidth = viewsWidth + padding + durationWidth;
        return totalWidth > width;
    }

    public void drawPrivacy(Canvas canvas, RectF bounds, float alpha) {
        if (isStory) {
            setPrivacyType(privacyType);
        }
        if (!isStory || privacyBitmap == null || privacyBitmap.isRecycled()) {
            return;
        }

        final float fwidth = bounds.width() + dp(20) * checkBoxProgress;
        final float scale = bounds.width() / fwidth;

        final int sz = dp(17.33f * scale);
        canvas.save();
        canvas.translate(bounds.right - sz - dp(5.66f), bounds.top + dp(5.66f));
        if (privacyPaint == null) {
            privacyPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        }
        privacyPaint.setAlpha((int) (0xFF * alpha));
        AndroidUtilities.rectTmp.set(0, 0, sz, sz);
        canvas.drawBitmap(privacyBitmap, null, AndroidUtilities.rectTmp, privacyPaint);
        canvas.restore();
    }

    public void drawAuthor(Canvas canvas, RectF bounds, float alpha) {
        if (!isStory || imageReceiver != null && !imageReceiver.getVisible() || !isSearchingHashtag || authorText == null) return;

        final float p = dp(5.33f);
        authorText
            .ellipsize((int) (bounds.width() - p * 2))
            .setVerticalClipPadding(dp(14))
            .setShadow(.4f * alpha)
            .draw(canvas, bounds.left + p, bounds.top + dp(currentParentColumnsCount <= 2 ? 15 : 11.33f), Theme.multAlpha(0xFFFFFFFF, alpha), 1f);
    }

    public void drawViews(Canvas canvas, RectF bounds, float alpha) {
        if (!isStory || imageReceiver != null && !imageReceiver.getVisible() || currentParentColumnsCount >= 5) {
            return;
        }

        final float fwidth = bounds.width() + dp(20) * checkBoxProgress;
        final float scale = bounds.width() / fwidth;
        final boolean left = viewsOnLeft(fwidth);

        float a = viewsAlpha.set(drawViews);
        alpha *= a;

        if (alpha < 1) {
            alpha = (float) Math.pow(alpha, 8);
        }

        if (a <= 0) {
            return;
        }

        canvas.save();
        canvas.translate(bounds.left, bounds.top);
        canvas.scale(scale, scale, left ? 0 : bounds.width(), bounds.height());
        canvas.clipRect(0, 0, bounds.width(), bounds.height());

        float width = dp(18 + 8) + viewsText.getCurrentWidth();

        canvas.translate(left ? dp(5) : bounds.width() - dp(5) - width, dp(1) + bounds.height() - dp(17) - dp(4));
        AndroidUtilities.rectTmp.set(0, 0, width, dp(17));
        int oldAlpha = Theme.chat_timeBackgroundPaint.getAlpha();
        Theme.chat_timeBackgroundPaint.setAlpha((int) (oldAlpha * alpha));
        canvas.drawRoundRect(AndroidUtilities.rectTmp, dp(4), dp(4), Theme.chat_timeBackgroundPaint);
        Theme.chat_timeBackgroundPaint.setAlpha(oldAlpha);

        canvas.save();
        canvas.translate(dp(3), (dp(17) - sharedResources.viewDrawable.getBounds().height()) / 2f);
        sharedResources.viewDrawable.setAlpha((int) (255 * imageAlpha * alpha));
        sharedResources.viewDrawable.draw(canvas);
        canvas.restore();

        canvas.translate(dp(4 + 18), 0);
        viewsText.setBounds(0, 0, (int) width, dp(17));
        viewsText.setAlpha((int) (0xFF * alpha));
        viewsText.draw(canvas);

        canvas.restore();
    }

    public boolean canRevealSpoiler() {
        return currentMessageObject != null && currentMessageObject.hasMediaSpoilers() && spoilerRevealProgress == 0f && !currentMessageObject.isMediaSpoilersRevealedInSharedMedia;
    }

    public void startRevealMedia(float x, float y) {
        if (!canRevealSpoiler() || spoilerRevealAnimator != null) {
            return;
        }
        final MessageObject messageObject = currentMessageObject;
        spoilerRevealX = x;
        spoilerRevealY = y;

        spoilerMaxRadius = (float) Math.sqrt(Math.pow(getWidth(), 2) + Math.pow(getHeight(), 2));
        ValueAnimator animator = ValueAnimator.ofFloat(0, 1).setDuration((long) MathUtils.clamp(spoilerMaxRadius * 0.3f, 250, 550));
        spoilerRevealAnimator = animator;
        animator.setInterpolator(CubicBezierInterpolator.EASE_BOTH);
        animator.addUpdateListener(animation -> {
            spoilerRevealProgress = (float) animation.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (spoilerRevealAnimator != animation || currentMessageObject != messageObject) {
                    return;
                }
                spoilerRevealAnimator = null;
                messageObject.isMediaSpoilersRevealedInSharedMedia = true;
                invalidate();
            }
        });
        animator.start();
    }

    private void resetSpoilerReveal() {
        if (spoilerRevealAnimator != null) {
            spoilerRevealAnimator.removeAllUpdateListeners();
            spoilerRevealAnimator.removeAllListeners();
            spoilerRevealAnimator.cancel();
            spoilerRevealAnimator = null;
        }
        spoilerRevealProgress = 0f;
    }
    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (checkBoxBase != null) {
            checkBoxBase.onAttachedToWindow();
        }
        if (currentMessageObject != null) {
            imageReceiver.onAttachedToWindow();
            imageReceiverFullSize.onAttachedToWindow();
            blurImageReceiver.onAttachedToWindow();
        }
        updateSpoilers2();
        applyResolvedStoryPreview();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        attached = false;
        if (retainedPosterOwner != null) endPosterHandoff();
        resetSpoilerReveal();
        if (checkBoxBase != null) {
            checkBoxBase.onDetachedFromWindow();
        }
        if (currentMessageObject != null) {
            imageReceiver.onDetachedFromWindow();
            imageReceiverFullSize.onDetachedFromWindow();
            blurImageReceiver.onDetachedFromWindow();
        }
        if (mediaSpoilerEffect2 != null) {
            mediaSpoilerEffect2.detach(this);
        }
    }

    public void setGradientView(FlickerLoadingView globalGradientView) {
        this.globalGradientView = globalGradientView;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = isStory ? (int) (1.25f * width) : width;
        if (isStory && currentParentColumnsCount == 1) {
            height /= 2;
        }
        setMeasuredDimension(width, height);
        updateSpoilers2();
    }

    private void updateSpoilers2() {
        if (getMeasuredHeight() <= 0 || getMeasuredWidth() <= 0) {
            return;
        }
        if (attached && currentMessageObject != null && currentMessageObject.hasMediaSpoilers() && SpoilerEffect2.supports()) {
            if (mediaSpoilerEffect2 == null || mediaSpoilerEffect2.destroyed) {
                mediaSpoilerEffect2 = SpoilerEffect2.getInstance(this);
            } else {
                mediaSpoilerEffect2.attach(this);
            }
            if (mediaSpoilerEffect2 != null) {
                mediaSpoilerAttachIndex = (currentAccount ^ Long.hashCode(currentMessageObject.getDialogId())
                        ^ currentMessageObject.getId()) & 3;
                mediaSpoilerEffect2.reassignAttach(this, mediaSpoilerAttachIndex);
            }
        } else {
            if (mediaSpoilerEffect2 != null) {
                mediaSpoilerEffect2.detach(this);
                mediaSpoilerEffect2 = null;
            }
        }
    }
    private void updateSpoilerBlur() {
        Bitmap source = currentMessageObject != null && currentMessageObject.hasMediaSpoilers()
                && !currentMessageObject.isMediaSpoilersRevealedInSharedMedia ? imageReceiver.getBitmap() : null;
        if (source != null && source.isRecycled()) source = null;
        Bitmap previous = blurImageReceiver.getBitmap();
        String key = null;
        if (currentMessageObject != null && currentMessageObject.hasMediaSpoilers()
                && !currentMessageObject.isMediaSpoilersRevealedInSharedMedia) {
            TLRPC.MessageMedia media = currentMessageObject.messageOwner == null ? null : currentMessageObject.messageOwner.media;
            TLRPC.Document document = currentMessageObject.isStory() ? null : currentMessageObject.getDocument();
            key = currentAccount + ":" + currentMessageObject.getDialogId() + ":" + currentMessageObject.getId()
                    + ":" + (media != null && media.photo != null ? media.photo.id : 0)
                    + ":" + (currentMessageObject.isStory() ? boundStoryImageKey : (document == null ? 0 : document.id));
        }
        if (key != null && key.equals(spoilerBlurKey)
                && previous != null && !previous.isRecycled()) return;
        if (source == null && previous == null) {
            spoilerBlurKey = null;
            return;
        }
        Bitmap replacement = source == null ? null : Utilities.stackBlurBitmapMax(source);
        blurImageReceiver.setImageBitmap(replacement);
        spoilerBlurKey = replacement == null ? null : key;
        if (previous != null && previous != replacement && !previous.isRecycled()) previous.recycle();
    }

    public int getMessageId() {
        return currentMessageObject != null ? currentMessageObject.getId() : 0;
    }

    public MessageObject getMessageObject() {
        return currentMessageObject;
    }

    public void setImageAlpha(float alpha, boolean invalidate) {
        if (this.imageAlpha != alpha) {
            this.imageAlpha = alpha;
            if (invalidate) {
                invalidate();
            }
        }
    }

    ValueAnimator animator;
    float checkBoxProgress;

    public void setChecked(final boolean checked, boolean animated) {
        boolean currentIsChecked = checkBoxBase != null && checkBoxBase.isChecked();
        if (currentIsChecked == checked) {
            return;
        }
        if (checkBoxBase == null) {
            checkBoxBase = new CheckBoxBase(this, 21, null);
            checkBoxBase.setColor(-1, Theme.key_sharedMedia_photoPlaceholder, Theme.key_checkboxCheck);
            if (check2 && imageReceiverColor != 0) {
                checkBoxBase.setBackgroundColor(Theme.blendOver(imageReceiverColor, Theme.multAlpha(Color.WHITE, .25f)));
            }
            checkBoxBase.setDrawUnchecked(false);
            checkBoxBase.setBackgroundType(1);
            checkBoxBase.setBounds(0, 0, dp(24), dp(24));
            if (attached) {
                checkBoxBase.onAttachedToWindow();
            }
        }
        checkBoxBase.setChecked(checked, animated);
        if (animator != null) {
            ValueAnimator animatorFinal = animator;
            animator = null;
            animatorFinal.cancel();
        }
        if (animated) {
            animator = ValueAnimator.ofFloat(checkBoxProgress, checked ? 1f : 0);
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator valueAnimator) {
                    checkBoxProgress = (float) valueAnimator.getAnimatedValue();
                    invalidate();
                }
            });
            animator.setDuration(200);
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (animator != null && animator.equals(animation)) {
                        checkBoxProgress = checked ? 1f : 0;
                        animator = null;
                    }
                }
            });
            animator.start();
        } else {
            checkBoxProgress = checked ? 1f : 0;
        }
        invalidate();
    }

    public void startHighlight() {

    }

    public void setHighlightProgress(float p) {
        if (highlightProgress != p) {
            highlightProgress = p;
            invalidate();
        }
    }

    public void moveImageToFront() {
        imageReceiver.moveImageToFront();
    }

    public int getStyle() {
        return style;
    }

    public static class SharedResources {
        TextPaint textPaint = new SystemTextPaint(Paint.ANTI_ALIAS_FLAG);
        private Paint backgroundPaint = new Paint();
        Drawable playDrawable;
        Drawable viewDrawable;
        Paint highlightPaint = new Paint();
        SparseArray<String> imageFilters = new SparseArray<>();
        private final HashMap<Integer, Bitmap> privacyBitmaps = new HashMap<>();

        private Resources privacyResources;
        private long privacyGeneration;
        private int privacyDensity;
        private boolean privacyDark;
        public SharedResources(Context context, Theme.ResourcesProvider resourcesProvider) {
            textPaint.setTextSize(dp(12));
            textPaint.setColor(Color.WHITE);
            textPaint.setTypeface(AndroidUtilities.bold());
            playDrawable = ContextCompat.getDrawable(context, R.drawable.play_mini_video).mutate();
            playDrawable.setBounds(0, 0, playDrawable.getIntrinsicWidth(), playDrawable.getIntrinsicHeight());
            viewDrawable = ContextCompat.getDrawable(context, R.drawable.filled_views).mutate();
            viewDrawable.setBounds(0, 0, (int) (viewDrawable.getIntrinsicWidth() * .7f), (int) (viewDrawable.getIntrinsicHeight() * .7f));
            backgroundPaint.setColor(Theme.getColor(Theme.key_sharedMedia_photoPlaceholder, resourcesProvider));
        }

        public String getFilterString(int width) {
            String str = imageFilters.get(width);
            if (str == null) {
                str = width + "_" + width + "_isc";
                imageFilters.put(width, str);
            }
            return str;
        }

        public void recycleAll() {
            for (Bitmap bitmap : privacyBitmaps.values()) {
                AndroidUtilities.recycleBitmap(bitmap);
            }
            privacyBitmaps.clear();
        }

        public Bitmap getPrivacyBitmap(Context context, int resId) {
            final Resources resources = context.getResources();
            final long generation = resources instanceof IconResources
                    ? ((IconResources) resources).getReplacementGeneration() : -1L;
            final int density = resources.getDisplayMetrics().densityDpi;
            final boolean dark = Theme.isCurrentThemeDark();
            if (privacyResources != resources || privacyGeneration != generation || privacyDensity != density || privacyDark != dark) {
                privacyBitmaps.clear();
                privacyResources = resources;
                privacyGeneration = generation;
                privacyDensity = density;
                privacyDark = dark;
            }
            Bitmap bitmap = privacyBitmaps.get(resId);
            if (bitmap != null && !bitmap.isRecycled()) {
                return bitmap;
            }
            Drawable icon = resources.getDrawable(resId).mutate();
            int width = Math.max(1, icon.getIntrinsicWidth());
            int height = Math.max(1, icon.getIntrinsicHeight());
            if (resId == R.drawable.msg_pin_mini && resources instanceof IconResources
                    && ((IconResources) resources).hasReplacement(resId)) {
                final int size = Math.max(1, (int) Math.ceil(17.33f * resources.getDisplayMetrics().density));
                width = Math.max(width, size);
                height = Math.max(height, size);
            }
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            icon.setBounds(0, 0, bitmap.getWidth(), bitmap.getHeight());
            icon.draw(new Canvas(bitmap));
            Bitmap shadowBitmap = Bitmap.createBitmap(bitmap.getWidth(), bitmap.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(shadowBitmap);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            paint.setColorFilter(new PorterDuffColorFilter(0xFF606060, PorterDuff.Mode.SRC_IN));
            canvas.drawBitmap(bitmap, 0, 0, paint);
            Utilities.stackBlurBitmap(shadowBitmap, dp(1));
            Bitmap resultBitmap = Bitmap.createBitmap(bitmap.getWidth(), bitmap.getHeight(), Bitmap.Config.ARGB_8888);
            canvas = new Canvas(resultBitmap);
            canvas.drawBitmap(shadowBitmap, 0, 0, paint);
            canvas.drawBitmap(shadowBitmap, 0, 0, paint);
            canvas.drawBitmap(shadowBitmap, 0, 0, paint);
            icon.setColorFilter(new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN));
            icon.draw(canvas);
            shadowBitmap.recycle();
            bitmap.recycle();
            bitmap = resultBitmap;
            privacyBitmaps.put(resId, bitmap);
            return bitmap;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (canvasButton != null) {
            if (canvasButton.checkTouchEvent(event)) {
                return true;
            }
        }
        return super.onTouchEvent(event);
    }

    @Override
    protected boolean verifyDrawable(@NonNull Drawable who) {
        return viewsText == who || super.verifyDrawable(who);
    }

    private boolean reordering;
    private final AnimatedFloat animatedReordering = new AnimatedFloat(this, 0, 320, CubicBezierInterpolator.EASE_OUT_QUINT);
    public void setReordering(boolean reordering, boolean animated) {
        if (this.reordering == reordering) return;
        this.reordering = reordering;
        if (!animated) {
            animatedReordering.force(reordering);
        }
        invalidate();
    }
}
