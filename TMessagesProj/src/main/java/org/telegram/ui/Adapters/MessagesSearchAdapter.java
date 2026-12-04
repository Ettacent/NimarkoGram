/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Adapters;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import app.nimarkogram.messenger.search.MessageSearchCursor;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.HashtagSearchController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.ForegroundColorSpanThemable;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.DialogCell;
import org.telegram.ui.Components.AvatarsDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.FlickerLoadingView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.Stories.StoriesController;
import org.telegram.ui.Stories.StoriesListPlaceProvider;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public class MessagesSearchAdapter extends RecyclerListView.SelectionAdapter implements NotificationCenter.NotificationCenterDelegate {

    private final Context mContext;
    private List<MessageObject> searchResultMessages = Collections.emptyList();
    private MessageSearchCursor displayedCursor;
    private final ArrayList<Integer> searchResultPositions = new ArrayList<>();
    private final BaseFragment fragment;

    public boolean containsStories;

    public int loadedCount;
    public int flickerCount;
    private int dateAction;
    private static final int VIEW_DATE_ACTION = 3;

    private final int currentAccount;
    private final Theme.ResourcesProvider resourcesProvider;
    private int searchType;

    private boolean isSavedMessages;

    public MessagesSearchAdapter(Context context, BaseFragment fragment, Theme.ResourcesProvider resourcesProvider, int searchType, boolean isSavedMessages) {
        this.resourcesProvider = resourcesProvider;
        mContext = context;
        this.fragment = fragment;
        currentAccount = fragment == null ? UserConfig.selectedAccount : fragment.getCurrentAccount();
        this.searchType = searchType;
        this.isSavedMessages = isSavedMessages;
    }

    public String storiesListQuery;
    public StoriesController.SearchStoriesList storiesList;
    public void setStoriesList(StoriesController.SearchStoriesList storiesList) {
        this.storiesList = storiesList;
        if (storiesList != null) {
            storiesList.load(true, 3);
        }
    }

    private Runnable loadStories = () -> {
        if (storiesList != null) {
            storiesList.load(true, 3);
        }
    };

    public void searchStories(String query, boolean instant) {
        String tquery = query == null ? "" : query.trim();
        String key = tquery.startsWith("#") || tquery.startsWith("$") ? tquery : null;
        if (TextUtils.equals(storiesListQuery, key)) return;
        String hashtag = null, username = null;
        if (key != null) {
            int atIndex = tquery.indexOf('@');
            if (atIndex >= 0) {
                hashtag = tquery.substring(0, atIndex);
                username = tquery.substring(atIndex + 1);
            } else {
                hashtag = tquery;
            }
        }

        final boolean wereContainingStories = containsStories;

        AndroidUtilities.cancelRunOnUIThread(loadStories);
        if (storiesList != null) {
            storiesList.cancel();
            storiesList = null;
        }

        storiesListQuery = key;
        if (!TextUtils.isEmpty(hashtag)) {
            storiesList = new StoriesController.SearchStoriesList(currentAccount, username, hashtag);
            if (instant) {
                loadStories.run();
            } else {
                AndroidUtilities.runOnUIThread(loadStories, 1000);
            }
        }

        final boolean nowContainingStories = storiesList != null && storiesList.getCount() > 0;
        if (nowContainingStories != wereContainingStories) {
            notifyDataSetChanged();
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.storiesListUpdated) {
            if (args[0] == storiesList) {
                notifyDataSetChanged();
            }
        }
    }

    @Override
    public void notifyDataSetChanged() {
        final int oldItemsCount = getItemCount();

        containsStories = false;//storiesList != null && storiesList.getCount() > 0;

        List<MessageObject> previous = searchResultMessages;
        MessageSearchCursor cursor = displayedCursor = currentCursor();
        List<MessageObject> rows = currentResults(cursor);
        searchResultPositions.clear();
        if (searchType == 0 || searchType == ChatActivity.SEARCH_FEED) {
            searchResultMessages = searchType == ChatActivity.SEARCH_FEED ? rows : new ArrayList<>(rows);
        } else {
            ArrayList<MessageObject> displayed = new ArrayList<>();
            HashSet<MessageSearchCursor.Key> messages = new HashSet<>();
            for (int i = 0; i < rows.size(); i++) {
                MessageObject row = rows.get(i);
                if (row.currentAccount == currentAccount && (!row.hasValidGroupId() || row.isPrimaryGroupMessage)
                        && messages.add(new MessageSearchCursor.Key(row))) {
                    displayed.add(row);
                    searchResultPositions.add(i);
                }
            }
            searchResultMessages = displayed;
        }

        final int oldFlickerCount = flickerCount;
        final int oldDateAction = dateAction;

        loadedCount = searchResultMessages.size();
        dateAction = cursor != null && loadedCount > 0 ? cursor.action() : 0;
        if (cursor != null) {
            int remaining = cursor.count().value() - loadedCount;
            flickerCount = loadedCount > 0 && cursor.hasMore() && dateAction == 0
                    ? Utilities.clamp(Math.max(cursor.loading() ? 1 : 0, remaining), 3, 0) : 0;
        } else if (searchType != 0 && searchType != ChatActivity.SEARCH_FEED) {
            boolean hasMore = !HashtagSearchController.getInstance(currentAccount).isEndReached(searchType);
            flickerCount = hasMore && loadedCount != 0 ? Utilities.clamp(HashtagSearchController.getInstance(currentAccount).getCount(searchType) - loadedCount, 3, 0) : 0;
        } else {
            flickerCount = 0;
        }

        final int newItemsCount = getItemCount();

        if (searchType != ChatActivity.SEARCH_FEED && oldDateAction == 0 && dateAction == 0 && oldItemsCount < newItemsCount
                && previous.size() <= loadedCount && previous.equals(searchResultMessages.subList(0, previous.size()))) {
            if (oldFlickerCount > 0) notifyItemRangeChanged(oldItemsCount - oldFlickerCount, oldFlickerCount);
            notifyItemRangeInserted(oldItemsCount, newItemsCount - oldItemsCount);
        } else {
            super.notifyDataSetChanged();
        }
    }

    @Override
    public int getItemCount() {
        return (containsStories ? 1 : 0) + searchResultMessages.size() + flickerCount + (dateAction == 0 ? 0 : 1);
    }

    public boolean isDateActionRow(int position) {
        return dateAction != 0 && position == getItemCount() - 1;
    }

    public Object getItem(int i) {
        if (containsStories) {
            i--;
        }
        if (i < 0 || i >= searchResultMessages.size()) {
            return null;
        }
        return searchResultMessages.get(i);
    }

    public int getControllerPosition(int position) {
        if (containsStories) position--;
        if (position < 0 || position >= searchResultMessages.size()) return -1;
        MessageSearchCursor cursor = currentCursor();
        if (cursor != displayedCursor) return -1;
        final int index = searchResultPositions.isEmpty() ? position : searchResultPositions.get(position);
        final List<MessageObject> current = currentResults(cursor);
        if (index < 0 || index >= current.size()) return -1;
        final MessageObject displayed = searchResultMessages.get(position), target = current.get(index);
        return new MessageSearchCursor.Key(displayed).matches(target) ? index : -1;
    }

    private MessageSearchCursor currentCursor() {
        if (searchType != 0 && searchType != ChatActivity.SEARCH_FEED) return null;
        return fragment instanceof ChatActivity chat ? chat.getMessageSearchCursor() : null;
    }

    private List<MessageObject> currentResults(MessageSearchCursor cursor) {
        if (cursor != null) return cursor.rows();
        if (searchType == 0 || searchType == ChatActivity.SEARCH_FEED) return Collections.emptyList();
        return HashtagSearchController.getInstance(currentAccount).getMessages(searchType);
    }

    @Override
    public boolean isEnabled(RecyclerView.ViewHolder holder) {
        return holder.getItemViewType() == 0 || holder.getItemViewType() == 2 || holder.getItemViewType() == VIEW_DATE_ACTION;
    }

    private int getAccessibleResultPosition(DialogCell cell) {
        if (!cell.isAttachedToWindow() || !cell.isShown() || !cell.isEnabled()
                || !(cell.getParent() instanceof RecyclerListView list)
                || list.getAdapter() != this || list.getOnItemClickListener() == null) {
            return RecyclerView.NO_POSITION;
        }
        final int position = list.getChildAdapterPosition(cell);
        final MessageObject bound = cell.getMessage();
        return position != RecyclerView.NO_POSITION && bound != null && bound == getItem(position)
                && getControllerPosition(position) >= 0 ? position : RecyclerView.NO_POSITION;
    }

    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
        View view = null;
        switch (viewType) {
            case 0:
                view = new DialogCell(null, mContext, false, true, currentAccount, resourcesProvider) {
                    private MessageSearchCursor.Key lastAccessibilityFocus;

                    private boolean matchesAccessibilityFocus() {
                        return lastAccessibilityFocus == null || lastAccessibilityFocus.matches(getMessage());
                    }

                    @Override
                    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                        super.onInitializeAccessibilityNodeInfo(info);
                        final boolean canActivate = getAccessibleResultPosition(this) != RecyclerView.NO_POSITION
                                && matchesAccessibilityFocus();
                        info.setClickable(canActivate);
                        if (!canActivate) {
                            info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
                        }
                    }

                    @Override
                    public boolean performAccessibilityAction(int action, Bundle arguments) {
                        if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) {
                            final MessageObject result = getMessage();
                            final MessageSearchCursor.Key key = result == null ? null : new MessageSearchCursor.Key(result);
                            final boolean focused = super.performAccessibilityAction(action, arguments);
                            if (focused && key != null) {
                                lastAccessibilityFocus = key;
                            }
                            return focused;
                        }
                        if (action != AccessibilityNodeInfo.ACTION_CLICK) {
                            return super.performAccessibilityAction(action, arguments);
                        }
                        final int position = getAccessibleResultPosition(this);
                        if (position == RecyclerView.NO_POSITION || !matchesAccessibilityFocus()) {
                            return false;
                        }
                        ((RecyclerListView) getParent()).clickItem(this, position);
                        return true;
                    }
                };
                break;
            case 1:
                FlickerLoadingView flickerLoadingView = new FlickerLoadingView(mContext, resourcesProvider);
                flickerLoadingView.setIsSingleCell(true);
                flickerLoadingView.setViewType(FlickerLoadingView.DIALOG_CELL_TYPE);
                view = flickerLoadingView;
                break;
            case 2:
                view = new StoriesView(mContext, resourcesProvider);
                break;
            case VIEW_DATE_ACTION:
                TextView action = new TextView(mContext);
                action.setGravity(Gravity.CENTER);
                action.setMinHeight(dp(48));
                action.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
                ThemeBind.textColor(action, Theme.key_windowBackgroundWhiteBlueText, resourcesProvider);
                view = action;
                break;
        }
        view.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
        return new RecyclerListView.Holder(view);
    }

    @Override
    public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
        if (holder.getItemViewType() == 0) {
            DialogCell cell = (DialogCell) holder.itemView;
            cell.useSeparator = true;
            MessageObject messageObject = (MessageObject) getItem(position);
            int date;
            long did;
            boolean useMe = false;
            did = messageObject.getDialogId();
            date = messageObject.messageOwner.date;
            if (isSavedMessages) {
                cell.isSavedDialog = true;
                did = messageObject.getSavedDialogId();
                if (messageObject.messageOwner.fwd_from != null && (messageObject.messageOwner.fwd_from.date != 0 || messageObject.messageOwner.fwd_from.saved_date != 0)) {
                    date = messageObject.messageOwner.fwd_from.date;
                    if (date == 0) {
                        date = messageObject.messageOwner.fwd_from.saved_date;
                    }
                } else {
                    date = messageObject.messageOwner.date;
                }
            } else {
                if (searchType != ChatActivity.SEARCH_FEED && (messageObject.isOutOwner() || ChatObject.isMonoForum(currentAccount, did))) {
                    did = messageObject.getFromChatId();
                }
                useMe = true;
            }
            cell.setDialog(did, messageObject, date, useMe, false);
            cell.setDialogCellDelegate(new DialogCell.DialogCellDelegate() {
                @Override
                public void onButtonClicked(DialogCell dialogCell) {

                }

                @Override
                public void onButtonLongPress(DialogCell dialogCell) {

                }

                @Override
                public boolean canClickButtonInside() {
                    return false;
                }

                @Override
                public void openStory(DialogCell dialogCell, Runnable onDone) {
                    if (MessagesController.getInstance(currentAccount).getStoriesController().hasStories(dialogCell.getDialogId())) {
                        fragment.getOrCreateStoryViewer().doOnAnimationReady(onDone);
                        fragment.getOrCreateStoryViewer().open(mContext, dialogCell.getDialogId(), StoriesListPlaceProvider.of((RecyclerListView) dialogCell.getParent()));
                        return;
                    }
                }

                @Override
                public void showChatPreview(DialogCell dialogCell) {

                }

                @Override
                public void openHiddenStories() {

                }
            });
        } else if (holder.getItemViewType() == 2) {
            ((StoriesView) holder.itemView).set(storiesList);
        } else if (holder.getItemViewType() == VIEW_DATE_ACTION) {
            ((TextView) holder.itemView).setText(LocaleController.getString(dateAction));
        }
    }

    @Override
    public int getItemViewType(int i) {
        if (isDateActionRow(i)) return VIEW_DATE_ACTION;
        if (containsStories) {
            i--;
            if (i == -1)
                return 2;
        }
        if (i < searchResultMessages.size()) {
            return 0;
        }
        return 1;
    }

    public void attach() {
        NotificationCenter.getInstance(currentAccount).addWeakObserver(this, NotificationCenter.storiesListUpdated);
    }

    public void detach() {
        AndroidUtilities.cancelRunOnUIThread(loadStories);
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.storiesListUpdated);
    }

    public static class StoriesView extends FrameLayout {

        private final Theme.ResourcesProvider resourcesProvider;
        private final AvatarsDrawable avatarsDrawable;
        private final TextView[] titleTextView = new TextView[2];
        private final TextView[] subtitleTextView = new TextView[2];
        private final ImageView arrowView;

        public StoriesView(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            setWillNotDraw(false);

            avatarsDrawable = new AvatarsDrawable(this, false);
            avatarsDrawable.setCentered(true);
            avatarsDrawable.width = dp(75);
            avatarsDrawable.height = dp(48);
            avatarsDrawable.drawStoriesCircle = true;
            avatarsDrawable.setSize(dp(22));

            for (int i = 0; i < 2; ++i) {
                titleTextView[i] = new TextView(context);
                ThemeBind.textColor(titleTextView[i], Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
                titleTextView[i].setTypeface(AndroidUtilities.bold());
                titleTextView[i].setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                titleTextView[i].setVisibility(i == 0 ? View.VISIBLE : View.GONE);
                addView(titleTextView[i], LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 76, 7, 40, 0));

                subtitleTextView[i] = new TextView(context);
                ThemeBind.textColor(subtitleTextView[i], Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
                subtitleTextView[i].setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
                subtitleTextView[i].setVisibility(i == 0 ? View.VISIBLE : View.GONE);
                addView(subtitleTextView[i], LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 76, 26.33f, 40, 0));
            }

            arrowView = new ImageView(context);
            arrowView.setImageResource(R.drawable.msg_arrowright);
            ThemeBind.colorFilter(arrowView, Theme.key_dialogSearchHint, resourcesProvider, PorterDuff.Mode.SRC_IN);
            addView(arrowView, LayoutHelper.createFrame(24, 24, Gravity.CENTER_VERTICAL | Gravity.RIGHT, 0, 0, 8.66f, 0));
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(dp(48), MeasureSpec.EXACTLY));
        }

        public boolean set(StoriesController.SearchStoriesList list) {
            int actualCount = 0;
            for (int i = 0; i < list.messageObjects.size() && actualCount < 3; ++i) {
                MessageObject msg = list.messageObjects.get(i);
                final long dialogId = msg.storyItem.dialogId;
                if (!TextUtils.isEmpty(list.username) || true) {
                    avatarsDrawable.setObject(actualCount, list.currentAccount, msg.storyItem);
                    actualCount++;
                } else if (dialogId >= 0) {
                    TLRPC.User user = MessagesController.getInstance(list.currentAccount).getUser(dialogId);
                    if (user != null) {
                        avatarsDrawable.setObject(actualCount, list.currentAccount, user);
                        actualCount++;
                    }
                } else {
                    TLRPC.Chat chat = MessagesController.getInstance(list.currentAccount).getChat(-dialogId);
                    if (chat != null) {
                        avatarsDrawable.setObject(actualCount, list.currentAccount, chat);
                        actualCount++;
                    }
                }
            }
            avatarsDrawable.setCount(actualCount);
            avatarsDrawable.commitTransition(false);

            if (!TextUtils.isEmpty(list.username)) {
                titleTextView[0].setText(themedSingleLink(LocaleController.formatPluralStringSpaced("HashtagStoriesFoundChannel", list.getCount(), "@" + list.username)));
            } else {
                titleTextView[0].setText(LocaleController.formatPluralStringSpaced("HashtagStoriesFound", list.getCount()));
            }
            subtitleTextView[0].setText(LocaleController.formatString(R.string.HashtagStoriesFoundSubtitle, list.query));

            return actualCount > 0;
        }

        private CharSequence themedSingleLink(String str) {
            final android.text.SpannableStringBuilder ssb = AndroidUtilities.replaceSingleLinkKey(str, Theme.key_featuredStickers_addButton, resourcesProvider, null);
            try {
                final android.text.style.CharacterStyle[] spans = ssb.getSpans(0, ssb.length(), android.text.style.CharacterStyle.class);
                for (int i = 0; i < spans.length; ++i) {
                    final int start = ssb.getSpanStart(spans[i]), end = ssb.getSpanEnd(spans[i]);
                    ssb.removeSpan(spans[i]);
                    ssb.setSpan(new ForegroundColorSpanThemable(Theme.key_featuredStickers_addButton, resourcesProvider), start, end, 0);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            return ssb;
        }

        public void setMessages(int messagesCount, String hashtag, String username) {
            if (!TextUtils.isEmpty(username)) {
                titleTextView[1].setText(themedSingleLink(LocaleController.formatPluralStringSpaced("HashtagMessagesFoundChannel", messagesCount, "@" + username)));
            } else {
                titleTextView[1].setText(LocaleController.formatPluralStringSpaced("HashtagMessagesFound", messagesCount));
            }
            subtitleTextView[1].setText(LocaleController.formatString(R.string.HashtagMessagesFoundSubtitle, hashtag));
        }

        private float transitValue;
        private ValueAnimator transitionAnimator;
        public void transition(boolean stories) {
            if (transitionAnimator != null) {
                transitionAnimator.cancel();
            }
            transitionAnimator = ValueAnimator.ofFloat(transitValue, stories ? 1.0f : 0.0f);
            transitionAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(@NonNull ValueAnimator animation) {
                    transitValue = (float) animation.getAnimatedValue();
                    invalidate();
                    for (int i = 0; i < 2; ++i) {
                        titleTextView[i].setTranslationX(AndroidUtilities.lerp(0, -dp(62), transitValue));
                        titleTextView[i].setVisibility(View.VISIBLE);
                        titleTextView[i].setAlpha(AndroidUtilities.lerp(i == 0 ? 1.0f : 0.0f, i == 1 ? 1.0f : 0.0f, transitValue));
                        subtitleTextView[i].setTranslationX(AndroidUtilities.lerp(0, -dp(62), transitValue));
                        subtitleTextView[i].setVisibility(View.VISIBLE);
                        subtitleTextView[i].setAlpha(AndroidUtilities.lerp(i == 0 ? 1.0f : 0.0f, i == 1 ? 1.0f : 0.0f, transitValue));
                    }
                }
            });
            transitionAnimator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    transitValue = stories ? 1.0f : 0.0f;
                    invalidate();
                    for (int i = 0; i < 2; ++i) {
                        titleTextView[i].setTranslationX(AndroidUtilities.lerp(0, -dp(62), transitValue));
                        titleTextView[i].setVisibility((i == 1) == stories ? View.VISIBLE : View.GONE);
                        titleTextView[i].setAlpha(AndroidUtilities.lerp(i == 0 ? 1.0f : 0.0f, i == 1 ? 1.0f : 0.0f, transitValue));
                        subtitleTextView[i].setTranslationX(AndroidUtilities.lerp(0, -dp(62), transitValue));
                        subtitleTextView[i].setVisibility((i == 1) == stories ? View.VISIBLE : View.GONE);
                        subtitleTextView[i].setAlpha(AndroidUtilities.lerp(i == 0 ? 1.0f : 0.0f, i == 1 ? 1.0f : 0.0f, transitValue));
                    }
                }
            });
            transitionAnimator.setDuration(320);
            transitionAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            transitionAnimator.start();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (transitValue > 0) {
                canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (0xFF * (1.0f - transitValue)), Canvas.ALL_SAVE_FLAG);
            } else {
                canvas.save();
            }
            canvas.translate(AndroidUtilities.lerp(0, -dp(62), transitValue), 0);
            avatarsDrawable.onDraw(canvas);
            canvas.restore();

            super.onDraw(canvas);
            Paint dividerPaint = Theme.getThemePaint(Theme.key_paint_divider, resourcesProvider);
            if (dividerPaint == null) dividerPaint = Theme.dividerPaint;
            canvas.drawRect(0, getHeight() - 1, getWidth(), getHeight(), dividerPaint);
        }

        public static class Factory extends UItem.UItemFactory<StoriesView> {
            static { setup(new Factory()); }

            @Override
            public StoriesView createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                return new StoriesView(context, resourcesProvider);
            }

            @Override
            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
                ((StoriesView) view).set((StoriesController.SearchStoriesList) item.object);
            }

            public static UItem asStoriesList(StoriesController.SearchStoriesList list) {
                final UItem item = UItem.ofFactory(Factory.class);
                item.object = list;
                return item;
            }
        }
    }
}
