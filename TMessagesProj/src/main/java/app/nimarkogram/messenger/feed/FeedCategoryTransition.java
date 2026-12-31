// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.tlgen.*;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.feed.TimelineController;
import app.nimarkogram.messenger.feed.TimelinePosts;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.CubicBezierInterpolator;

final class FeedCategoryTransition implements NotificationCenter.NotificationCenterDelegate {
    private record PostKey(int account, long dialog, int id) {}
    private record VisiblePost(PostKey key, int top, int left) {}
    private record CapturedPost(long dialog, int id, long revision, NativeFeedSources.AccessStamp access,
            MessageObject message) {}
    private static final int[] FRAME_INVALIDATIONS = {
            NotificationCenter.messagesDeleted, NotificationCenter.historyCleared,
            NotificationCenter.removeAllMessagesFromDialog, NotificationCenter.replaceMessagesObjects,
            NotificationCenter.updateMessageMedia, NotificationCenter.chatInfoCantLoad,
            NotificationCenter.channelRightsUpdated, NotificationCenter.blockedUsersDidLoad,
            NotificationCenter.feedRowsChanged, NotificationCenter.updateInterfaces,
            NotificationCenter.appDidLogout
    };
    private static final int[] GLOBAL_FRAME_INVALIDATIONS = {
            NotificationCenter.nimarkoChatProtectionChanged, NotificationCenter.activeAccountChanged,
            NotificationCenter.didSetPasscode
    };
    private static final int MAX_FRAME_PIXELS = 3_000_000;
    private final View list;
    private final ChatActivity chat;
    private final ArrayList<VisiblePost> previous = new ArrayList<>();
    private boolean awaitingPage;
    private boolean awaitingReloadLayout;
    private boolean verticalPull;
    private boolean returningPull;
    private float pullOffset;
    private int direction, revision, verticalTravel;
    private ValueAnimator enter;
    private View movingPage;
    private OutgoingFrame outgoing;
    private boolean listCovered;
    private float uncoveredAlpha;
    private BooleanSupplier menuIncomingAllowed;
    private float menuPageAlpha;
    private final View.OnAttachStateChangeListener attachment = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View v) { }
        @Override public void onViewDetachedFromWindow(View v) { finish(); }
    };

    FeedCategoryTransition(View list, ChatActivity chat) {
        this.list = list;
        this.chat = chat;
    }

    private boolean canAnimate() {
        return list.isAttachedToWindow() && list.isLaidOut() && SharedConfig.animationsEnabled()
                && (Build.VERSION.SDK_INT >= 26 ? ValueAnimator.areAnimatorsEnabled()
                : AndroidUtilities.getAnimatorDurationScale() > 0)
                && !AndroidUtilities.isAccessibilityTouchExplorationEnabled();
    }

    boolean select(int direction, boolean visible, BooleanSupplier commit) {
        return select(direction, visible, beforeReload -> {
            if (beforeReload != null) beforeReload.run();
            return commit.getAsBoolean();
        });
    }

    interface Commit {
        boolean apply(Runnable beforeReload);
    }

    boolean select(int direction, boolean visible, Commit commit) {
        return select(direction, false, 0f, visible, commit);
    }

    boolean selectFromPull(float offset, boolean visible, BooleanSupplier commit) {
        return selectFromPull(offset, visible, beforeReload -> {
            if (beforeReload != null) beforeReload.run();
            return commit.getAsBoolean();
        });
    }

    boolean selectFromPull(float offset, boolean visible, Commit commit) {
        return select(0, true, offset, visible, commit);
    }

    private boolean select(int direction, boolean vertical, float offset, boolean visible, Commit commit) {
        boolean reuse = awaitingPage && outgoing != null && outgoing.canDisplay() && visible && canAnimate();
        if (reuse) {
            ++revision;
        } else {
            finish();
        }
        if (!visible || !canAnimate()) return commit.apply(null);
        this.direction = direction;
        this.verticalPull = vertical;
        this.pullOffset = offset;
        if (!reuse) list.addOnAttachStateChangeListener(attachment);
        awaitingPage = true;
        int mine = revision;
        boolean accepted = false;
        try {
            accepted = commit.apply(() -> {
                if (revision != mine || !awaitingPage) return;
                awaitingReloadLayout = true;
                if (reuse) return;
                ArrayList<MessageObject> replies = new ArrayList<>();
                previous.addAll(visiblePosts(replies));
                captureOutgoing(vertical ? offset : 0f, replies);
            });
            return accepted;
        } finally {
            if (revision == mine && !accepted) finish();
        }
    }

    private ArrayList<VisiblePost> visiblePosts(ArrayList<MessageObject> replies) {
        return visiblePosts(replies, null, list.getPaddingTop(), list.getHeight() - list.getPaddingBottom());
    }

    private ArrayList<VisiblePost> visiblePosts(ArrayList<MessageObject> replies,
            ArrayList<MessageObject> rows, float top, float bottom) {
        ArrayList<VisiblePost> result = new ArrayList<>();
        if (!(list instanceof ViewGroup group)) return result;
        for (int i = 0; i < group.getChildCount(); i++) {
            View v = group.getChildAt(i);
            final float rowTop = rows == null ? v.getTop() : v.getY();
            if (!(v instanceof ChatMessageCell cell) || v.getVisibility() != View.VISIBLE
                    || rowTop + v.getHeight() <= top || rowTop >= bottom) continue;
            MessageObject post = cell.getMessageObject();
            if (post == null || post.messageOwner == null) continue;
            if (rows != null) rows.add(post);
            PostKey key = new PostKey(post.currentAccount, post.getDialogId(), post.getRealId());
            result.add(new VisiblePost(key, v.getTop(), v.getLeft()));
            MessageObject reply = post.replyMessageObject;
            if (replies != null && reply != null && reply.messageOwner != null && post.hasValidReplyMessageObject()) {
                replies.add(reply);
            }
        }
        result.sort(Comparator.comparingInt(VisiblePost::top).thenComparingInt(VisiblePost::left));
        return result;
    }

    private boolean sameViewport() {
        return !previous.isEmpty() && previous.equals(visiblePosts(null));
    }

    private void captureOutgoing(float y, ArrayList<MessageObject> replies) {
        if (chat == null) return;
        final View terminal = chat.getFeedTerminalHistoryView();
        final boolean empty = terminal != null;
        if (!verticalPull && !empty && previous.isEmpty()) return;
        final View source = empty ? terminal : list;
        final int width = source.getWidth();
        final int height = source.getHeight();
        if (!source.isShown() || width <= 0 || height <= 0) return;
        final RectF clip = verticalPull ? chat.captureFeedPullClip(source, list, y) : null;
        if (clip != null && clip.isEmpty()) return;
        int account = chat.getCurrentAccount();
        TimelineController controller = TimelineController.peekInstance(account);
        if (controller == null) return;
        BooleanSupplier allowed = empty ? chat.captureFeedFrameGuard(true) : chat.captureFeedFrameGuard();
        ArrayList<CapturedPost> posts = new ArrayList<>(previous.size() + replies.size());
        if (clip != null && !empty) {
            ArrayList<MessageObject> rows = new ArrayList<>();
            replies.clear();
            if (visiblePosts(replies, rows, clip.top, clip.bottom).isEmpty()) return;
            for (MessageObject row : rows) {
                if (!TimelinePosts.isCurrentPost(account, row) || row.getDialogId() >= 0 || row.getRealId() <= 0) return;
                posts.add(capturePost(controller, row.getDialogId(), row.getRealId(), row));
            }
        } else if (!empty) {
            for (VisiblePost row : previous) {
                PostKey key = row.key();
                if (key.account() != account || key.dialog() >= 0 || key.id() <= 0) return;
                posts.add(capturePost(controller, key.dialog(), key.id(), null));
            }
        } else {
            replies.clear();
        }
        for (MessageObject reply : replies) {
            posts.add(capturePost(controller, reply.getDialogId(), reply.getRealId(), reply));
        }
        FrameScope scope = new FrameScope(account, controller, List.copyOf(posts), allowed);
        if (!scope.isCurrent()) return;
        final Bitmap bitmap;
        try {
            final long pixels = (long) width * height;
            if (pixels > MAX_FRAME_PIXELS) {
                final double scale = Math.sqrt(MAX_FRAME_PIXELS / (double) pixels);
                final int bitmapWidth = Math.max(1, Math.min(MAX_FRAME_PIXELS, (int) (width * scale)));
                final int bitmapHeight = Math.max(1, Math.min(MAX_FRAME_PIXELS / bitmapWidth, (int) (height * scale)));
                bitmap = AndroidUtilities.snapshotView(source, bitmapWidth, bitmapHeight);
            } else {
                bitmap = AndroidUtilities.snapshotView(source);
            }
        } catch (RuntimeException | OutOfMemoryError unavailable) {
            return;
        }
        if (bitmap == null || !scope.isCurrent()) return;
        final View parent = empty && source.getParent() instanceof View v ? v : null;
        outgoing = new OutgoingFrame(bitmap, scope,
                source.getX() + (parent == null ? 0 : parent.getX()),
                source.getY() + (parent == null ? 0 : parent.getY()), width, height, clip,
                clip == null ? 0f : chat.getFeedPullSafeBottom(list));
        outgoing.dy = y;
        observeFrame(account, true);
        chat.setFeedTransitionFrame(outgoing);
        uncoveredAlpha = list.getAlpha();
        listCovered = true;
        list.setAlpha(0f);
    }

    private static CapturedPost capturePost(TimelineController controller, long dialog, int id, MessageObject message) {
        return new CapturedPost(dialog, id, controller.postVersion(dialog, id, false).post(),
                NativeFeedSources.accessStamp(controller.currentAccount, dialog), message);
    }

    private void uncoverList() {
        if (listCovered) {
            listCovered = false;
            list.setAlpha(uncoveredAlpha);
            if (chat != null && uncoveredAlpha > 0f) chat.invalidateMessagesVisiblePart();
        }
    }

    private void discardFrame() {
        OutgoingFrame frame = outgoing;
        if (frame != null) {
            frame.revoked = true;
            outgoing = null;
            chat.setFeedTransitionFrame(null);
            frame.setCallback(null);
            observeFrame(frame.scope.account(), false);
        }
        uncoverList();
    }

    private void observeFrame(int account, boolean observe) {
        NotificationCenter center = NotificationCenter.getInstance(account);
        for (int event : FRAME_INVALIDATIONS) {
            if (observe) center.addObserver(this, event);
            else center.removeObserver(this, event);
        }
        NotificationCenter global = NotificationCenter.getGlobalInstance();
        for (int event : GLOBAL_FRAME_INVALIDATIONS) {
            if (observe) global.addObserver(this, event);
            else global.removeObserver(this, event);
        }
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        OutgoingFrame frame = outgoing;
        if (frame != null && frame.scope.invalidatedBy(id, account, args)) invalidateFrame();
    }

    private void invalidateFrame() {
        if (enter != null) finish();
        else discardFrame();
    }

    private record FrameScope(int account, TimelineController controller, List<CapturedPost> posts, BooleanSupplier allowed) {
        boolean isCurrent() {
            if (UserConfig.selectedAccount != account || SharedConfig.appLocked || SharedConfig.isWaitingForPasscodeEnter
                    || TimelineController.peekInstance(account) != controller || !allowed.getAsBoolean()) return false;
            MessagesController messages = MessagesController.getInstance(account);
            for (CapturedPost post : posts) {
                if (controller.postVersion(post.dialog(), post.id(), false).post() > post.revision()
                        || !NativeFeedSources.accessStamp(account, post.dialog()).equals(post.access())
                        || messages.blockePeers.indexOfKey(post.dialog()) >= 0
                        || post.message() != null && !TimelinePosts.canRetainTransitionPost(account, post.message())) return false;
            }
            return true;
        }

        boolean invalidatedBy(int event, int sourceAccount, Object[] args) {
            if (sourceAccount == -1) {
                if (event == NotificationCenter.activeAccountChanged || event == NotificationCenter.didSetPasscode) return true;
                return event == NotificationCenter.nimarkoChatProtectionChanged
                        && (args.length == 0 || !(args[0] instanceof Integer target) || target < 0 || target == account);
            }
            if (sourceAccount != account) return false;
            if (event == NotificationCenter.appDidLogout || event == NotificationCenter.blockedUsersDidLoad) return true;
            if (event == NotificationCenter.updateInterfaces) {
                return args.length > 0 && args[0] instanceof Integer mask
                        && (mask & MessagesController.UPDATE_MASK_MESSAGE_FILTERS) != 0;
            }
            if (event == NotificationCenter.messagesDeleted) {
                if (args.length < 3 || !(args[0] instanceof List<?> ids) || !(args[1] instanceof Long channel)
                        || channel == 0 || !Boolean.FALSE.equals(args[2])) return false;
                long dialog = channel > 0 ? -channel : channel;
                return posts.stream().anyMatch(post -> post.dialog() == dialog && ids.contains(post.id()));
            }
            if (event == NotificationCenter.historyCleared) {
                return args.length >= 2 && args[0] instanceof Long dialog && args[1] instanceof Integer through
                        && posts.stream().anyMatch(post -> post.dialog() == dialog && post.id() <= through);
            }
            if (event == NotificationCenter.removeAllMessagesFromDialog) {
                return args.length > 0 && args[0] instanceof Long dialog && hasPeer(dialog);
            }
            if (event == NotificationCenter.replaceMessagesObjects) {
                if (args.length < 2 || !(args[0] instanceof Long dialog) || !(args[1] instanceof List<?> replacements)
                        || args.length > 2 && Boolean.TRUE.equals(args[2]) || !hasPeer(dialog)) return false;
                for (Object replacement : replacements) {
                    if (replacement instanceof MessageObject row && row.currentAccount == account
                            && row.messageOwner != null && !row.scheduled && row.getDialogId() == dialog
                            && hasPost(dialog, row.getRealId())) return true;
                }
                return false;
            }
            if (event == NotificationCenter.updateMessageMedia) {
                return args.length > 0 && args[0] instanceof TLRPC.Message raw
                        && hasPost(MessageObject.getDialogId(raw), raw.realId == 0 ? raw.id : raw.realId);
            }
            if (event == NotificationCenter.channelRightsUpdated) {
                return args.length > 0 && args[0] instanceof TLGen_Chat peer && peer.id > 0 && hasPeer(-peer.id);
            }
            if (event == NotificationCenter.chatInfoCantLoad) {
                if (args.length < 2 || !(args[0] instanceof Long channel) || channel <= 0 || !hasPeer(-channel)
                        || !(args[1] instanceof Integer reason) || reason < 0 || reason > 2) return false;
                return args.length < 3 || !(args[2] instanceof NativeFeedSources.AccessStamp access)
                        || NativeFeedSources.accessStamp(account, -channel).equals(access)
                        || NativeFeedSources.isServerDenied(account, -channel);
            }
            if (event == NotificationCenter.feedRowsChanged && args.length > 0 && args[0] instanceof TimelineController.RowsChange change) {
                if (change.kind() == TimelineController.ChangeKind.DELETE) {
                    return posts.stream().anyMatch(post -> post.dialog() == change.dialog()
                            && (post.id() <= change.through() || change.deletedIds().contains(post.id())));
                }
                if (change.kind() == TimelineController.ChangeKind.EDIT || change.kind() == TimelineController.ChangeKind.REPLIES) {
                    return posts.stream().anyMatch(post -> change.keys().contains(new TimelineController.PostKey(post.dialog(), post.id())));
                }
            }
            return false;
        }

        private boolean hasPeer(long dialog) {
            return posts.stream().anyMatch(post -> post.dialog() == dialog);
        }

        private boolean hasPost(long dialog, int id) {
            return posts.stream().anyMatch(post -> post.dialog() == dialog && post.id() == id);
        }
    }

    void pageReady(boolean hasPosts) {
        if (!awaitingPage) return;
        if (hasPosts && sameViewport()) {
            finishRetainedViewport();
            return;
        }
        awaitingPage = false;
        final boolean vertical = verticalPull;
        final View page = hasPosts ? list : chat != null ? chat.getFeedTerminalHistoryView() : null;
        if (page == null || !page.isShown() || !canAnimate() || !vertical && direction == 0) {
            finish();
            return;
        }
        previous.clear();
        movingPage = page;
        if (outgoing != null && !outgoing.canDisplay()) discardFrame();
        if (vertical && hasPosts && chat != null) chat.prepareFeedPullPageForDraw();
        if (!vertical && outgoing != null) {
            menuPageAlpha = page == list && listCovered ? uncoveredAlpha : page.getAlpha();
            menuIncomingAllowed = chat.captureFeedFrameGuard(!hasPosts);
            if (!menuIncomingAllowed.getAsBoolean()) {
                finish();
                return;
            }
            uncoverList();
            applyMenuAlpha(0f);
        }
        verticalTravel = Math.max(list.getHeight(), (int) Math.ceil(Math.abs(pullOffset)));
        final float offset = vertical
                ? -Math.copySign(outgoing != null
                        ? ChatActivity.getPullToNextRemainingHeight(verticalTravel, Math.abs(pullOffset))
                        : Math.min(list.getHeight(), AndroidUtilities.dp(44)), pullOffset)
                : direction * AndroidUtilities.dp(10);
        final ValueAnimator a = vertical ? ChatActivity.createPullToNextTransition(offset, 0f) : ValueAnimator.ofFloat(offset, 0f);
        enter = a;
        if (!vertical && AppConfig.isSpringAnimationEnabled()) AndroidUtilities.applySpring(a, 72f, 16.9f, 1f, 200L);
        else if (!vertical) {
            a.setDuration(180);
            a.setInterpolator(AppConfig.isMaterialAnimationEnabled()
                    ? CubicBezierInterpolator.EmphasizedDecelerate : CubicBezierInterpolator.EASE_OUT_QUINT);
        }
        a.addUpdateListener(v -> {
            if (enter != a) return;
            if (menuIncomingAllowed != null) {
                if (!canAnimate() || !outgoing.canDisplay()) {
                    finish();
                    return;
                }
                applyMenuAlpha(Math.max(0f, Math.min(1f, v.getAnimatedFraction())));
            }
            applyFrame(vertical, (float) v.getAnimatedValue());
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator ignored) {
                if (enter == a) { enter = null; applyFrame(vertical, 0f); finish(); }
            }
        });
        a.start();
        if (enter == a) applyFrame(vertical, offset);
        uncoverList();
    }

    void retainedViewportReady() {
        if (awaitingReloadLayout) return;
        finishRetainedViewport();
    }

    private void finishRetainedViewport() {
        if (!awaitingPage) return;
        awaitingPage = false;
        awaitingReloadLayout = false;
        discardFrame();
        if (!verticalPull || pullOffset == 0f || !canAnimate()) {
            finish();
            return;
        }
        final ValueAnimator a = ChatActivity.createPullToNextTransition(pullOffset, 0f);
        movingPage = list;
        returningPull = true;
        enter = a;
        a.addUpdateListener(value -> { if (enter == a) applyFrame(true, (float) value.getAnimatedValue()); });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator ignored) {
                if (enter == a) { enter = null; applyFrame(true, 0f); finish(); }
            }
        });
        a.start();
        if (enter == a) applyFrame(true, pullOffset);
    }

    private void applyFrame(boolean vertical, float translation) {
        final View page = movingPage == null ? list : movingPage;
        if (vertical) {
            if (chat == null) page.setTranslationY(translation);
            else chat.setFeedVerticalPageOffset(page, translation, returningPull ? pullOffset : 0f);
            if (outgoing != null) {
                outgoing.dy = Math.copySign(verticalTravel, pullOffset) + translation;
                if (chat.getFragmentView() != null) chat.getFragmentView().invalidate();
            }
        } else {
            page.setTranslationX(translation);
        }
    }

    boolean isSwitching() { return awaitingPage || enter != null; }

    private void applyMenuAlpha(float progress) {
        movingPage.setAlpha(menuPageAlpha * progress);
        outgoing.setAlpha(Math.round(255f * (1f - progress)));
        if (chat.getFragmentView() != null) chat.getFragmentView().invalidate();
    }

    void finish() {
        ++revision;
        list.removeOnAttachStateChangeListener(attachment);
        awaitingPage = false;
        awaitingReloadLayout = false;
        previous.clear();
        final ValueAnimator a = enter;
        enter = null;
        if (menuIncomingAllowed != null) {
            menuIncomingAllowed = null;
            movingPage.setAlpha(menuPageAlpha);
            if (chat != null && movingPage == list && menuPageAlpha > 0f) chat.invalidateMessagesVisiblePart();
        }
        if (a != null) {
            a.cancel();
            applyFrame(verticalPull, 0f);
        }
        movingPage = null;
        discardFrame();
        verticalPull = false;
        returningPull = false;
        verticalTravel = 0;
        pullOffset = 0;
    }

    private final class OutgoingFrame extends Drawable {
        final Bitmap bitmap;
        final FrameScope scope;
        final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        final float x, y;
        final int width, height;
        final RectF bitmapBounds = new RectF();
        final RectF clip;
        final float windowBottom;
        float dy;
        boolean revoked;

        OutgoingFrame(Bitmap bitmap, FrameScope scope, float x, float y, int width, int height,
                      RectF clip, float windowBottom) {
            this.bitmap = bitmap;
            this.scope = scope;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.clip = clip;
            this.windowBottom = windowBottom;
        }

        boolean canDisplay() {
            return !revoked && outgoing == this && scope.isCurrent()
                    && (menuIncomingAllowed == null || menuIncomingAllowed.getAsBoolean());
        }

        @Override public void draw(Canvas canvas) {
            if (revoked) return;
            if (!canDisplay()) {
                revoked = true;
                list.post(() -> { if (outgoing == this) invalidateFrame(); });
                return;
            }
            canvas.save();
            if (clip != null) {
                canvas.clipRect(x, 0f, x + width, Math.min(windowBottom, chat.getFeedPullSafeBottom(list)));
                canvas.clipRect(x + clip.left, y + dy + clip.top, x + clip.right, y + dy + clip.bottom);
            } else {
                canvas.clipRect(list.getLeft(), list.getTop() + list.getPaddingTop(),
                        list.getRight(), list.getBottom() - list.getPaddingBottom());
            }
            if (bitmap.getWidth() == width && bitmap.getHeight() == height) {
                canvas.drawBitmap(bitmap, x, y + dy, paint);
            } else {
                bitmapBounds.set(x, y + dy, x + width, y + dy + height);
                canvas.drawBitmap(bitmap, null, bitmapBounds, paint);
            }
            canvas.restore();
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter colorFilter) { paint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
