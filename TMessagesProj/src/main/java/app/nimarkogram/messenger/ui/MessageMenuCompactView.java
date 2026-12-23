/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.MessageMenuInjector;
import app.nimarkogram.messenger.icons.IconResources;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ScaleStateListAnimator;

@SuppressLint("ViewConstructor")
public class MessageMenuCompactView extends LinearLayout {

    private static final int MAX_ACTIONS = 4;
    private static final int MIN_PANEL_WIDTH_DP = 224;
    private static final int TARGET_PANEL_WIDTH_DP = 296;
    private static final int ACTION_HEIGHT_DP = 60;

    private final ActionBarMenuSubItem[] promoted = new ActionBarMenuSubItem[MAX_ACTIONS];
    private ActionBarMenuSubItem[] rows;
    private final boolean rtl = LocaleController.isRTL;
    private Runnable rowsChanged;
    private Runnable previewRowsChanged;
    private int widthBudget = -1;
    private int activeMask = -1;
    private int requestedWidth;

    private final int[] buttonWidths = new int[MAX_ACTIONS];

    public LinearLayout linearLayout;

    private final Theme.ResourcesProvider resourcesProvider;
    private View initialFocusView;

    public MessageMenuCompactView(
            ChatActivity chatActivity, MessageObject messageObject, int optionsSize,
            boolean allowReply, boolean allowEdit, boolean allowForward,
            boolean allowCopy, boolean allowCopyPhoto, boolean allowCopyLink,
            boolean allowDelete
    ) {
        this(chatActivity.getContext(), null);
    }

    private MessageMenuCompactView(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        linearLayout = this;

        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER);
        setPadding(
                AndroidUtilities.dp(4),
                AndroidUtilities.dp(4),
                AndroidUtilities.dp(4),
                AndroidUtilities.dp(4)
        );
        setMinimumWidth(AndroidUtilities.dp(MIN_PANEL_WIDTH_DP));
        setMinimumHeight(AndroidUtilities.dp(ACTION_HEIGHT_DP + 8));

        int foreground = Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, resourcesProvider);
        float blend = Theme.isCurrentThemeDark() ? 0.10f : 0.055f;
        setBackground(Theme.createRoundRectDrawable(
                AndroidUtilities.dp(12),
                Theme.multAlpha(foreground, blend)
        ));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public static boolean allowCompactStyle() {
        return AppConfig.msgMenuItemsCompactView;
    }

    public static boolean allowCompactStyle(long dialogId) {
        return AppConfig.isCompactForChat(dialogId);
    }

    public static boolean install(
            ActionBarPopupWindow.ActionBarPopupWindowLayout popupLayout,
            long dialogId,
            ActionBarMenuSubItem[] rows,
            List<Integer> options,
            Theme.ResourcesProvider resourcesProvider
    ) {
        return install(popupLayout, allowCompactStyle(dialogId), rows, options, resourcesProvider,
                AndroidUtilities.displaySize.x - AndroidUtilities.dp(12));
    }

    public static boolean install(
            ActionBarPopupWindow.ActionBarPopupWindowLayout popupLayout,
            boolean compact,
            ActionBarMenuSubItem[] rows,
            List<Integer> options,
            Theme.ResourcesProvider resourcesProvider, int availableWidth
    ) {
        return install(popupLayout, compact, rows, options, resourcesProvider, availableWidth, AppConfig.messageMenuOrder);
    }

    public static boolean install(
            ActionBarPopupWindow.ActionBarPopupWindowLayout popupLayout,
            boolean compact, ActionBarMenuSubItem[] rows, List<Integer> options,
            Theme.ResourcesProvider resourcesProvider, int availableWidth, List<Integer> order
    ) {
        if (popupLayout == null || rows == null || options == null || !compact) {
            return false;
        }
        for (int i = 0; i < popupLayout.getItemsCount(); i++) {
            if (popupLayout.getItemAt(i) instanceof MessageMenuCompactView) {
                return true;
            }
        }

        ArrayList<Action> available = new ArrayList<>();
        int count = Math.min(rows.length, options.size());
        for (int i = 0; i < count; i++) {
            ActionBarMenuSubItem row = rows[i];
            Integer option = options.get(i);
            if (row == null || option == null || !isUsable(row)) {
                continue;
            }
            available.add(new Action(option, row));
        }

        ArrayList<Action> selected = new ArrayList<>(MAX_ACTIONS);

        addFirst(selected, available, ChatActivity.OPTION_REPLY);
        addFirst(
                selected,
                available,
                ChatActivity.OPTION_COPY,
                ChatActivity.OPTION_COPY_LINK,
                MessageMenuInjector.OPTION_COPY_PHOTO,
                MessageMenuInjector.OPTION_COPY_PHOTO_AS_STICKER,
                ChatActivity.OPTION_SAVE_TO_GALLERY,
                ChatActivity.OPTION_SAVE_TO_GALLERY2,
                ChatActivity.OPTION_SAVE_TO_DOWNLOADS_OR_MUSIC
        );
        addFirst(
                selected,
                available,
                ChatActivity.OPTION_FORWARD,
                MessageMenuInjector.OPTION_FORWARD_WO_AUTHOR,
                ChatActivity.OPTION_SHARE
        );
        addFirst(selected, available, ChatActivity.OPTION_EDIT);

        addFirst(selected, available, ChatActivity.OPTION_DELETE);
        addFirst(selected, available, ChatActivity.OPTION_SHARE);
        addFirst(selected, available, ChatActivity.OPTION_SAVE_TO_GALLERY, ChatActivity.OPTION_SAVE_TO_GALLERY2);

        applyOrder(selected, available, order);
        if (selected.size() < 2) return false;
        MessageMenuCompactView panel = new MessageMenuCompactView(popupLayout.getContext(), resourcesProvider);
        for (Action action : selected) panel.addAction(action);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LayoutHelper.MATCH_PARENT,
                LayoutHelper.WRAP_CONTENT
        );
        int margin = AndroidUtilities.dp(4);
        params.setMargins(margin, margin, margin, margin);
        popupLayout.addView(panel, params);
        panel.rows = rows;
        for (int i = 0; i < selected.size(); i++) panel.promoted[i] = selected.get(i).source;
        panel.fitToWidth(availableWidth);
        popupLayout.requestLayout();
        return true;
    }

    private static int buttonRoom(int popupWidth) {
        return popupWidth - 2 * AndroidUtilities.dp(8) - 4 * AndroidUtilities.dp(4);
    }

    private View buttonAt(int index) {
        return getChildAt(rtl ? getChildCount() - 1 - index : index);
    }

    void setOnRowsChanged(Runnable listener) {
        rowsChanged = listener;
    }

    public void fitToWidth(int popupWidth) {
        if (rows == null) return;
        widthBudget = popupWidth;
        fitActions(buttonRoom(popupWidth));
    }

    private void fitActions(int room) {
        int mask = 0, used = 0;
        for (int i = 0; i < getChildCount(); i++) {
            if (used + buttonWidths[i] <= room) {
                mask |= 1 << i;
                used += buttonWidths[i];
            }
        }
        if (Integer.bitCount(mask) < 2) mask = 0;
        if (activeMask == mask) return;
        activeMask = mask;
        requestedWidth = used + getPaddingLeft() + getPaddingRight();
        initialFocusView = null;
        for (int i = 0; i < getChildCount(); i++) {
            boolean compact = (mask & (1 << i)) != 0;
            View button = buttonAt(i);
            button.setVisibility(compact ? VISIBLE : GONE);
            promoted[i].setVisibility(compact ? GONE : VISIBLE);
            if (compact && initialFocusView == null) initialFocusView = button;
        }
        setVisibility(mask == 0 ? GONE : VISIBLE);
        if (previewRowsChanged != null) previewRowsChanged.run();
        if (rowsChanged != null) rowsChanged.run();
        else updateRemainingRowCorners(rows);
    }

    public boolean fitMeasuredPanel() {
        if (activeMask <= 0 || getMeasuredWidth() <= 0 || getMeasuredWidth() >= requestedWidth || widthBudget < 0) return false;
        int before = activeMask;
        fitActions(getMeasuredWidth() - getPaddingLeft() - getPaddingRight());
        return activeMask != before;
    }

    public int getButtonContentWidth(View button) {
        for (int i = 0; i < getChildCount(); i++) {
            if (buttonAt(i) == button) return buttonWidths[i] - AndroidUtilities.dp(10);
        }
        return button.getWidth();
    }

    public boolean containsSource(View row) {
        return buttonForSource(row) != null;
    }

    public View buttonForSource(View row) {
        for (int i = 0; i < promoted.length; i++) {
            if (promoted[i] == row && (activeMask & 1 << i) != 0) return buttonAt(i);
        }
        return null;
    }

    public void setPreviewRowsChanged(Runnable callback) {
        previewRowsChanged = callback;
    }

    public static View findInitialFocusTarget(
            ActionBarPopupWindow.ActionBarPopupWindowLayout popupLayout,
            ActionBarMenuSubItem[] fallbackRows
    ) {
        MessageMenuCompactView compactView = null;
        if (popupLayout != null) {
            for (int i = 0; i < popupLayout.getItemsCount(); i++) {
                View child = popupLayout.getItemAt(i);
                if (child.getVisibility() != VISIBLE) {
                    continue;
                }
                if (child instanceof ActionBarMenuSubItem && child.isFocusable()) {
                    return child;
                }
                if (child instanceof MessageMenuCompactView) {
                    compactView = (MessageMenuCompactView) child;
                }
            }
        }
        if (compactView != null && compactView.initialFocusView != null) {
            return compactView.initialFocusView;
        }
        if (fallbackRows != null) {
            for (ActionBarMenuSubItem row : fallbackRows) {
                if (row != null && row.getParent() != null && row.getVisibility() == VISIBLE) {
                    return row;
                }
            }
        }
        return null;
    }

    private static boolean isUsable(ActionBarMenuSubItem row) {
        if (row.getParent() == null || row.getVisibility() != VISIBLE || !row.isEnabled()) {
            return false;
        }
        if (row.getTextView() == null || TextUtils.isEmpty(row.getTextView().getText())) {
            return false;
        }
        return row.subtextView == null
                || row.subtextView.getVisibility() != VISIBLE
                || TextUtils.isEmpty(row.subtextView.getText());
    }

    private static void updateRemainingRowCorners(ActionBarMenuSubItem[] rows) {
        ActionBarMenuSubItem first = null;
        ActionBarMenuSubItem last = null;
        for (ActionBarMenuSubItem row : rows) {
            if (row == null || row.getParent() == null || row.getVisibility() != VISIBLE) {
                continue;
            }
            if (first == null) {
                first = row;
            }
            last = row;
        }
        if (first == null) {
            return;
        }
        for (ActionBarMenuSubItem row : rows) {
            if (row != null && row.getParent() != null && row.getVisibility() == VISIBLE) {
                row.updateSelectorBackground(row == first, row == last);
            }
        }
    }

    private static void applyOrder(ArrayList<Action> selected, ArrayList<Action> available, List<Integer> order) {
        if (order == null || order.isEmpty()) return;
        if (!MessageMenuTweaks.hasCustomOrder(order, MessageMenuTweaks.DEFAULT_ORDER)) return;

        ArrayList<Action> ranked = new ArrayList<>(MAX_ACTIONS);
        for (Integer key : order) {
            if (ranked.size() == MAX_ACTIONS) break;
            Integer id = MessageMenuTweaks.normalizeOption(key);
            if (id == null || !canPromote(id) || contains(ranked, id)) continue;
            boolean include = contains(selected, id);
            if (!include) {
                int slot = MessageMenuTweaks.DEFAULT_ORDER.indexOf(id);
                for (Action member : selected) {
                    int prior = MessageMenuTweaks.DEFAULT_ORDER.indexOf(MessageMenuTweaks.normalizeOption(member.option));
                    if (prior >= 0 && prior < slot && !contains(ranked, member.option)) {
                        include = true;
                        break;
                    }
                }
            }
            if (!include) continue;
            if (id == ChatActivity.OPTION_SAVE_TO_GALLERY) {
                addFirst(ranked, available, id, ChatActivity.OPTION_SAVE_TO_GALLERY2);
            } else {
                addFirst(ranked, available, id);
            }
        }
        for (Action fallback : selected) {
            if (ranked.size() == MAX_ACTIONS) break;
            if (!canPromote(fallback.option) && !contains(ranked, fallback.option)) {
                ranked.add(Math.min(selected.indexOf(fallback), ranked.size()), fallback);
            }
        }
        for (Action action : selected) {
            if (ranked.size() == MAX_ACTIONS) break;
            if (!contains(ranked, action.option)) ranked.add(action);
        }
        selected.clear();
        selected.addAll(ranked);
    }

    private static boolean canPromote(int id) {
        return id == ChatActivity.OPTION_REPLY || id == ChatActivity.OPTION_COPY || id == ChatActivity.OPTION_FORWARD
                || id == ChatActivity.OPTION_EDIT || id == ChatActivity.OPTION_PIN || id == ChatActivity.OPTION_DELETE
                || id == ChatActivity.OPTION_SAVE_TO_GALLERY || id == ChatActivity.OPTION_SAVE_TO_GALLERY2
                || id == ChatActivity.OPTION_SAVE_TO_DOWNLOADS_OR_MUSIC || id == ChatActivity.OPTION_SHARE;
    }

    private static boolean contains(ArrayList<Action> selected, int id) {
        for (Action chosen : selected) {
            if (chosen.option == id || (id == ChatActivity.OPTION_SAVE_TO_GALLERY || id == ChatActivity.OPTION_SAVE_TO_GALLERY2)
                    && (chosen.option == ChatActivity.OPTION_SAVE_TO_GALLERY || chosen.option == ChatActivity.OPTION_SAVE_TO_GALLERY2)) {
                return true;
            }
        }
        return false;
    }

    private static boolean addFirst(
            ArrayList<Action> selected,
            ArrayList<Action> available,
            int... optionIds
    ) {
        if (selected.size() >= MAX_ACTIONS) {
            return false;
        }
        for (int optionId : optionIds) {
            if (contains(selected, optionId)) continue;
            for (Action action : available) {
                if (action.option == optionId) {
                    selected.add(action);
                    return true;
                }
            }
        }
        return false;
    }

    private void addAction(Action action) {
        ActionBarMenuSubItem source = action.source;
        CharSequence title = source.getTextView().getText();
        TextView label = new TextView(getContext());
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        int width = Math.max(AndroidUtilities.dp(48),
                (int) Math.ceil(label.getPaint().measureText(title.toString())) + AndroidUtilities.dp(10));
        int normalText = source.getTextView().getCurrentTextColor();
        int normalIcon = Theme.getColor(
                Theme.key_actionBarDefaultSubmenuItemIcon,
                resourcesProvider
        );
        int textColor = normalText;
        int iconColor = normalIcon;
        if (action.option == ChatActivity.OPTION_DELETE) {
            textColor = iconColor = Theme.getColor(Theme.key_text_RedRegular, resourcesProvider);
        }

        LinearLayout tile = new LinearLayout(getContext()) {
            @Override
            public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                info.setClassName("android.widget.Button");
            }
        };
        tile.setOrientation(VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(
                AndroidUtilities.dp(2),
                AndroidUtilities.dp(4),
                AndroidUtilities.dp(2),
                AndroidUtilities.dp(3)
        );
        tile.setMinimumWidth(AndroidUtilities.dp(48));
        tile.setMinimumHeight(AndroidUtilities.dp(ACTION_HEIGHT_DP));
        tile.setClickable(true);
        tile.setFocusable(true);
        tile.setEnabled(source.isEnabled());
        tile.setContentDescription(title);
        tile.setBackground(Theme.createRadSelectorDrawable(
                Theme.getColor(Theme.key_dialogButtonSelector, resourcesProvider),
                10,
                10
        ));
        ScaleStateListAnimator.apply(tile, 0.035f, 1.5f);

        FrameLayout iconContainer = new FrameLayout(getContext());
        ImageView iconView = new ImageView(getContext());
        iconView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iconView.setImageDrawable(copyIcon(source));
        iconView.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.MULTIPLY));
        iconView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        iconContainer.addView(iconView, LayoutHelper.createFrame(24, 24, Gravity.CENTER));

        if (source.isLongClickable()) {
            View dot = new View(getContext());
            dot.setBackground(Theme.createRoundRectDrawable(
                    AndroidUtilities.dp(2),
                    textColor
            ));
            iconContainer.addView(
                    dot,
                    LayoutHelper.createFrame(
                            4,
                            4,
                            (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT) | Gravity.TOP,
                            LocaleController.isRTL ? 3 : 0,
                            1,
                            LocaleController.isRTL ? 0 : 3,
                            0
                    )
            );
            tile.setLongClickable(true);
            tile.setOnLongClickListener(v -> source.performLongClick());
        }

        label.setText(title);
        label.setTextColor(textColor);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setIncludeFontPadding(false);
        label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        tile.addView(iconContainer, LayoutHelper.createLinear(32, 28, Gravity.CENTER_HORIZONTAL));
        tile.addView(label, LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT,
                17,
                Gravity.CENTER_HORIZONTAL,
                2,
                1,
                2,
                0
        ));
        tile.setOnClickListener(v -> {
            if (source.isEnabled()) {
                source.performClick();
            }
        });

        buttonWidths[getChildCount()] = width;
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, AndroidUtilities.dp(ACTION_HEIGHT_DP), 1f);
        addView(tile, rtl ? 0 : -1, params);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        if (activeMask > 0) {
            int preferred = Math.max(AndroidUtilities.dp(TARGET_PANEL_WIDTH_DP), requestedWidth);
            widthSpec = MeasureSpec.makeMeasureSpec(resolveSize(preferred, widthSpec), MeasureSpec.EXACTLY);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    private Drawable copyIcon(ActionBarMenuSubItem source) {
        int iconRes = source.getIconResId();
        if (iconRes != 0) {
            Drawable drawable = ContextCompat.getDrawable(getContext(), iconRes);
            return drawable == null ? null : drawable.mutate();
        }
        Drawable sourceDrawable = source.getImageView() == null
                ? null
                : source.getImageView().getDrawable();
        if (sourceDrawable == null) {
            return null;
        }
        Drawable copy = IconResources.copyDrawable(sourceDrawable, getResources());
        return copy == null ? sourceDrawable : copy;
    }

    private static final class Action {
        final int option;
        final ActionBarMenuSubItem source;

        Action(int option, ActionBarMenuSubItem source) {
            this.option = option;
            this.source = source;
        }
    }

}
