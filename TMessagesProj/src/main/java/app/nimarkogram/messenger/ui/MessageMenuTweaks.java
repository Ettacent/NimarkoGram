/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.ui;

import android.view.HapticFeedbackConstants;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import app.nimarkogram.messenger.AppConfig;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;

public final class MessageMenuTweaks {

    private MessageMenuTweaks() {}

    public static final List<Integer> DEFAULT_ORDER = Collections.unmodifiableList(java.util.Arrays.asList(
            ChatActivity.OPTION_REPLY, ChatActivity.OPTION_COPY, ChatActivity.OPTION_FORWARD,
            ChatActivity.OPTION_PIN, ChatActivity.OPTION_DELETE, ChatActivity.OPTION_SAVE_TO_GALLERY,
            ChatActivity.OPTION_SAVE_TO_DOWNLOADS_OR_MUSIC, ChatActivity.OPTION_SHARE,
            ChatActivity.OPTION_TRANSLATE, ChatActivity.OPTION_EDIT));

    public static boolean isEnabled(int option) {
        switch (option) {
            case ChatActivity.OPTION_REPLY: return AppConfig.showReply;
            case ChatActivity.OPTION_SAVE_TO_GALLERY:
            case ChatActivity.OPTION_SAVE_TO_GALLERY2: return AppConfig.showSaveToGallery;
            case ChatActivity.OPTION_SAVE_TO_DOWNLOADS_OR_MUSIC: return AppConfig.showSaveToDownloads;
            case ChatActivity.OPTION_SHARE: return AppConfig.showShare;
            case ChatActivity.OPTION_FORWARD: return AppConfig.showForward;
            default: return true;
        }
    }

    static boolean hasCustomOrder(List<Integer> order, List<Integer> options) {
        if (order == null || order.isEmpty()) return false;
        int available = 0;
        for (Integer id : options) {
            int rank = DEFAULT_ORDER.indexOf(normalizeOption(id));
            if (rank >= 0) available |= 1 << rank;
        }
        for (Integer id : order) {
            int rank = DEFAULT_ORDER.indexOf(normalizeOption(id));
            if (rank < 0 || (available & (1 << rank)) == 0) continue;
            if (Integer.numberOfTrailingZeros(available) != rank) return true;
            available &= ~(1 << rank);
        }
        return false;
    }

    public static void filterMenuItems(ArrayList<CharSequence> items,
                                       ArrayList<Integer> options,
                                       ArrayList<Integer> icons) {
        if (items == null || options == null || icons == null) return;
        for (int i = options.size() - 1; i >= 0; i--) {
            Integer optBoxed = options.get(i);
            if (optBoxed == null) continue;
            if (!isEnabled(optBoxed)) {
                options.remove(i);
                if (i < items.size()) items.remove(i);
                if (i < icons.size()) icons.remove(i);
            }
        }

        swapMenuItems(items, options, icons, ChatActivity.OPTION_EDIT, ChatActivity.OPTION_DELETE);

        reorderMenuItems(items, options, icons);
    }

    public static void filterSecondaryMenu(ArrayList<CharSequence> items, ArrayList<Integer> options,
                                           ArrayList<Integer> icons) {
        for (int i = options.size() - 1; i >= 0; i--) {
            if (options.get(i) == ChatActivity.OPTION_TRANSLATE) {
                options.remove(i);
                items.remove(i);
                icons.remove(i);
            }
        }
        filterMenuItems(items, options, icons);
    }

    private static void swapMenuItems(ArrayList<CharSequence> items,
                                      ArrayList<Integer> options,
                                      ArrayList<Integer> icons,
                                      int firstOption,
                                      int secondOption) {
        if (items.size() != options.size() || options.size() != icons.size()) return;
        int first = options.indexOf(firstOption);
        int second = options.indexOf(secondOption);
        if (first < 0 || second < 0 || first == second) return;
        Collections.swap(items, first, second);
        Collections.swap(options, first, second);
        Collections.swap(icons, first, second);
    }

    public static void reorderMenuItems(ArrayList<CharSequence> items,
                                        ArrayList<Integer> options,
                                        ArrayList<Integer> icons) {
        List<Integer> order = AppConfig.messageMenuOrder;
        if (order == null || order.isEmpty()) return;
        if (items == null || options == null || icons == null) return;
        if (options.size() != items.size() || options.size() != icons.size()) return;
        int n = options.size();
        if (n <= 1 || !hasCustomOrder(order, options)) return;

        boolean[] taken = new boolean[n];
        ArrayList<CharSequence> outItems = new ArrayList<>(n);
        ArrayList<Integer> outOptions = new ArrayList<>(n);
        ArrayList<Integer> outIcons = new ArrayList<>(n);

        for (Integer requestedOpt : order) {
            Integer id = normalizeOption(requestedOpt);
            if (id == null) continue;
            for (int idx = 0; idx < n; idx++) {
                if (taken[idx] || !id.equals(normalizeOption(options.get(idx)))) continue;
                taken[idx] = true;
                outItems.add(items.get(idx));
                outOptions.add(options.get(idx));
                outIcons.add(icons.get(idx));
            }
        }
        for (int i = 0; i < n; i++) {
            if (taken[i]) continue;
            outItems.add(items.get(i));
            outOptions.add(options.get(i));
            outIcons.add(icons.get(i));
        }
        items.clear(); items.addAll(outItems);
        options.clear(); options.addAll(outOptions);
        icons.clear(); icons.addAll(outIcons);
    }

    public static Integer normalizeOption(Integer opt) {
        if (opt != null && opt == ChatActivity.OPTION_SAVE_TO_GALLERY2) {
            return ChatActivity.OPTION_SAVE_TO_GALLERY;
        }
        return opt;
    }

    public static void playHaptic(View view) {
        if (AppConfig.messageMenuHaptic) {
            app.nimarkogram.messenger.utils.VibrateUtils.performHaptic(view, HapticFeedbackConstants.LONG_PRESS);
        }
    }

    public static boolean applyAfterRowsAdded(
            ActionBarPopupWindow.ActionBarPopupWindowLayout layout, long dialogId,
            ActionBarMenuSubItem[] rows, List<Integer> options,
            Theme.ResourcesProvider resourcesProvider, int availableWidth
    ) {
        try {
            return MessageMenuCompactView.install(layout, MessageMenuCompactView.allowCompactStyle(dialogId),
                    rows, options, resourcesProvider, availableWidth);
        } catch (RuntimeException error) {
            org.telegram.messenger.FileLog.e(error);
            return false;
        }
    }

    public static boolean applyAfterRowsAdded(
            ActionBarPopupWindow.ActionBarPopupWindowLayout layout,
            long dialogId,
            ActionBarMenuSubItem[] rows,
            List<Integer> options,
            Theme.ResourcesProvider resourcesProvider
    ) {
        try {
            return MessageMenuCompactView.install(
                    layout,
                    dialogId,
                    rows,
                    options,
                    resourcesProvider
            );
        } catch (Throwable ignored) {
            return false;
        }
    }
}
