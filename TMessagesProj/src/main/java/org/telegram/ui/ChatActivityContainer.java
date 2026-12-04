/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;



import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.DrawerLayoutContainer;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BackButtonMenu;
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.Components.ChatReplyContainer;
import org.telegram.ui.Components.MentionsContainerView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.chat.ChatInputViewsContainer;
import org.telegram.ui.Components.chat.layouts.ChatActivityActionsButtonsLayout;

import java.util.List;

public class ChatActivityContainer extends FrameLayout {

    public final ChatActivity chatActivity;
    private final INavigationLayout parentLayout;
    private View fragmentView;
    private boolean attachedOnce;
    private boolean creationAttempted;
    private boolean chatActivityCreated;
    private boolean destroyed;
    private boolean isActive = true;

    public ChatActivityContainer(
        Context context,
        INavigationLayout parentLayout,
        Bundle args
    ) {
        super(context);
        this.parentLayout = parentLayout;

        chatActivity = new ChatActivity(args) {
            @Override
            public void setNavigationBarColor(int color) {}

            @Override
            protected void onSearchLoadingUpdate(boolean loading) {
                ChatActivityContainer.this.onSearchLoadingUpdate(loading);
            }
        };
        chatActivity.isInsideContainer = true;
    }

    static void prepareFeedReaderClasses() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
        prepareClass(ChatActivity.class);
        prepareClass(ChatActivity.ChatActivityFragmentView.class);
        prepareClass(ChatActivityEnterView.class);
        prepareClass(ChatMessageCell.class);
        prepareClass(ChatActionCell.class);
        prepareClass(MentionsContainerView.class);
        prepareClass(ChatReplyContainer.class);
        prepareClass(ChatInputViewsContainer.class);
        prepareClass(ChatActivityActionsButtonsLayout.class);
    }

    private static void prepareClass(Class<?> type) {
        try {
            Class.forName(type.getName(), true, type.getClassLoader());
        } catch (ClassNotFoundException | LinkageError failure) {
            FileLog.e(failure);
        }
    }

    private int topPadding;
    public void setTopPadding(int topPadding) {
        this.topPadding = topPadding;
    }

    protected void onSearchLoadingUpdate(boolean loading) {

    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attachedOnce = true;
        if (!destroyed) {
            initChatActivity();
            updateChatActivityPaused();
        }
    }

    public final boolean hasBeenAttached() { return attachedOnce; }

    public final void prepareDetachedFeedReader() {
        Bundle args = chatActivity.getArguments();
        if (destroyed || isActive || isAttachedToWindow() || args == null
                || args.getInt("chatMode") != ChatActivity.MODE_SEARCH
                || args.getInt("searchType") != ChatActivity.SEARCH_FEED) return;
        initChatActivity();
        updateChatActivityPaused();
    }

    protected void initChatActivity() {
        if (creationAttempted || destroyed) {
            return;
        }
        creationAttempted = true;
        chatActivityCreated = chatActivity.onFragmentCreate();
        if (!chatActivityCreated) {
            return;
        }

        chatActivity.setParentLayout(parentLayout);
        fragmentView = chatActivity.fragmentView;
        if (fragmentView == null) {
            fragmentView = chatActivity.isFeedSearch()
                    ? chatActivity.performCreateView(getContext())
                    : chatActivity.createView(getContext());
        } else {
            ViewGroup parent = (ViewGroup) fragmentView.getParent();
            if (parent != null) {
                chatActivity.onRemoveFromParent();
                parent.removeView(fragmentView);
            }
        }
        if (chatActivity.getChatListView() != null && topPadding != 0) {
            chatActivity.getChatListView().setPadding(0, topPadding, 0, 0);
        }
        chatActivity.openedInstantly();
        addView(fragmentView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    public void onPause() {
        isActive = false;
        updateChatActivityPaused();
    }

    public void onResume() {
        isActive = true;
        updateChatActivityPaused();
    }

    private void updateChatActivityPaused() {
        if (!destroyed && fragmentView != null) {
            chatActivity.setPaused(!isActive || !isAttachedToWindow());
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (!destroyed && fragmentView != null) {
            chatActivity.setPaused(true);
        }
        super.onDetachedFromWindow();
    }

    public void onDestroy() {
        if (destroyed) {
            return;
        }
        destroyed = true;
        if (chatActivityCreated) {
            if (fragmentView != null) {
                chatActivity.setPaused(true);
            }
            chatActivity.onFragmentDestroy();
            if (fragmentView != null) {
                removeView(fragmentView);
                fragmentView = null;
            }
            chatActivity.clearViews();
            chatActivity.setParentLayout(null);
        }
    }
}
