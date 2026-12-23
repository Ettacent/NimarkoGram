/* Modifications Copyright (C) 2026 Ettacent */

/* Copyright github.com/arsLan4k1390, 2022-2026. Licensed under GNU GPL v2 or later. */

package app.nimarkogram.messenger.preferences;

import java.util.Objects;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BackDrawable;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.SettingsActivity;
import org.telegram.ui.Cells.GraySectionCell;
import org.telegram.ui.Cells.NotificationsCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.OutlineEditText;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.FiltersSetupActivity;
import org.telegram.ui.UsersSelectActivity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;
import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.chats.filters.MessagesFilterHelper;

public class MessageFiltersPreferencesActivity extends BaseFragment {

    private int rowCount;
    private ListAdapter listAdapter;
    private RecyclerListView listView;

    private int pendingSearchTitle;
    private SettingsSearchHighlight searchHighlight;
    private int filtersHeaderRow;
    private int enableFilterRow;
    private int filterWordsRow;
    private int filteredWordsAdviceRow;
    private int detectTranslitRow;
    private int exactWordMatchRow;
    private int exclusionsRow;
    private int filtersEndDivisor;

    private int miscellaneousHeaderRow;
    private int detectEntitiesRow;
    private int hideAllRow;
    private int collapseAutomaticallyRow;
    private int makeTransparentRow;
    private int miscellaneousEndDivisor;

    private int advancedHeaderRow;
    private int useRegexRow;
    private int regexPatternsRow;
    private int regexPatternsAdviceRow;
    private int logicModeRow;
    private int chatWhitelistRow;
    private int chatBlacklistRow;
    private int advancedEndDivisor;

    private String wordsDraft, regexDraft;

    private static final int done_button = 1;
    private ActionBarMenuItem doneButton;

    public MessageFiltersPreferencesActivity openAtSetting(int titleRes) {
        pendingSearchTitle = titleRes;
        return this;
    }

    private int getSearchRow(int titleRes) {
        if (titleRes == R.string.NM_MF_Filter) return enableFilterRow;
        if (titleRes == R.string.NM_MF_Field) return filterWordsRow;
        if (titleRes == R.string.NM_MF_Translit) return detectTranslitRow;
        if (titleRes == R.string.NM_MF_Exact_Words) return exactWordMatchRow;
        if (titleRes == R.string.NM_MF_Exclusions) return exclusionsRow;
        if (titleRes == R.string.NM_MF_Entities) return detectEntitiesRow;
        if (titleRes == R.string.NM_MF_HideAll) return hideAllRow;
        if (titleRes == R.string.NM_Message_Filtering_Collapse) return collapseAutomaticallyRow;
        if (titleRes == R.string.NM_MF_Transparent) return makeTransparentRow;
        if (titleRes == R.string.NM_MF_UseRegex) return useRegexRow;
        if (titleRes == R.string.NM_MF_RegexPatterns) return regexPatternsRow;
        if (titleRes == R.string.NM_MF_LogicMode) return logicModeRow;
        if (titleRes == R.string.NM_MF_ChatWhitelist) return chatWhitelistRow;
        if (titleRes == R.string.NM_MF_ChatBlacklist) return chatBlacklistRow;
        return -1;
    }

    private void clearSearchHighlight() {
        if (searchHighlight != null) {
            searchHighlight.run();
            searchHighlight = null;
        }
    }

    @Override
    public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        super.onTransitionAnimationEnd(isOpen, backward);
        if (!isOpen || isFinished || listView == null || pendingSearchTitle == 0) return;
        final int titleRes = pendingSearchTitle;
        pendingSearchTitle = 0;
        if (getSearchRow(titleRes) < 0) return;
        clearSearchHighlight();
        searchHighlight = new SettingsSearchHighlight(listView, () -> getSearchRow(titleRes));
    }

    @Override
    public void onPause() {
        pendingSearchTitle = 0;
        clearSearchHighlight();
        super.onPause();
    }
    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        updateRowsId(true);
        return true;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }

        org.telegram.ui.Components.Bulletin.addDelegate(this, new org.telegram.ui.Components.Bulletin.Delegate() {
            @Override
            public int getBottomOffset(int tag) { return getBottomInset(); }
            @Override
            public int getTopOffset(int tag) { return AndroidUtilities.statusBarHeight; }
        });
    }

    @Override
    public void onFragmentDestroy() {
        pendingSearchTitle = 0;
        clearSearchHighlight();
        checkDone(true);
        org.telegram.ui.Components.Bulletin.removeDelegate(this);
        super.onFragmentDestroy();
    }

    @Override
    public View createView(Context context) {
        clearSearchHighlight();
        actionBar.setBackButtonDrawable(new BackDrawable(false));

        actionBar.setFitSettingsTitle(true);
        actionBar.setTitle(getString(R.string.NM_MF_Title));
        actionBar.setAllowOverlayTitle(false);

        actionBar.setOccupyStatusBar(!AndroidUtilities.isTablet());
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == done_button) {
                    checkDone(true);
                }
            }
        });
        doneButton = actionBar.createMenu().addItemWithWidth(done_button, R.drawable.ic_ab_done, dp(56), getString(R.string.Done));

        doneButton.setEnabled(hasChanges());
        doneButton.setAlpha(hasChanges() ? 1f : 0f);
        listAdapter = new ListAdapter(context);

        fragmentView = new FrameLayout(context);
        fragmentView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        FrameLayout frameLayout = (FrameLayout) fragmentView;

        listView = new RecyclerListView(context);
        listView.setAccessibleItemClicks(true);
        listView.setVerticalScrollBarEnabled(false);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setFocusableInTouchMode(true);
        listView.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        listView.setAdapter(listAdapter);
        if (listView.getItemAnimator() != null) {
            ((DefaultItemAnimator) listView.getItemAnimator()).setDelayAnimations(false);
        }
        frameLayout.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        listView.setOnItemLongClickListener((view, position) -> {
            if (view instanceof FilterField) return false;
            for (SettingsSearchIndex.Entry entry : SettingsSearchIndex.entries()) {
                if (entry.screen == SettingsSearchIndex.SCREEN_MESSAGE_FILTERS && entry.itemId > 0
                        && getSearchRow(entry.titleRes) == position) {
                    return SettingsLinks.shareSetting(this, view, entry.screen, entry.itemId);
                }
            }
            return false;
        });
        listView.setOnItemClickListener((view, position, x, y) -> {

            boolean requireDonate = false;

            RecyclerView.ViewHolder holder = listView.findViewHolderForAdapterPosition(position);
            if (holder == null || !listAdapter.isEnabled(holder)) {
                return;
            }
            if (requireDonate) {

                return;
            }
            if (position == enableFilterRow) {
                AppConfig.putBoolean("enableMsgFilters", !AppConfig.isEnableMsgFilters());
                if (view instanceof NotificationsCheckCell) {
                    ((NotificationsCheckCell) view).setChecked(AppConfig.isEnableMsgFilters());
                }

                if (!AppConfig.isEnableMsgFilters()) {
                    AndroidUtilities.runOnUIThread(() -> AndroidUtilities.hideKeyboard(listView), 50);
                }

                listView.requestFocus();
                listAdapter.updateEnabledRows();
            } else if (position == detectTranslitRow) {
                AppConfig.putBoolean("msgFiltersDetectTranslit", !AppConfig.isMsgFiltersDetectTranslit());
                if (view instanceof NotificationsCheckCell) {
                    ((NotificationsCheckCell) view).setChecked(AppConfig.isMsgFiltersDetectTranslit());

                    if (AppConfig.isMsgFiltersDetectTranslit() && !AppConfig.isEnableMsgFilters()) {
                        AppConfig.putBoolean("enableMsgFilters", true);
                        notifyRowChanged(enableFilterRow);
                    }
                }
            } else if (position == exactWordMatchRow) {
                AppConfig.putBoolean("msgFiltersMatchExactWord", !AppConfig.isMsgFiltersMatchExactWord());
                if (view instanceof NotificationsCheckCell) {
                    ((NotificationsCheckCell) view).setChecked(AppConfig.isMsgFiltersMatchExactWord());

                    if (AppConfig.isMsgFiltersMatchExactWord() && !AppConfig.isEnableMsgFilters()) {
                        AppConfig.putBoolean("enableMsgFilters", true);
                        notifyRowChanged(enableFilterRow);
                    }
                }
            } else if (position == exclusionsRow) {
                final int account = currentAccount;
                final long ownerUid = UserConfig.getInstance(account).getClientUserId();
                AndroidUtilities.runOnUIThread(() -> {
                    UsersSelectActivity activity = getUsersSelectActivity(account);
                    activity.setDelegate((ids, unused) -> {
                        MessagesFilterHelper messagesFilterHelper = MessagesFilterHelper.INSTANCE;

                        Set<Long> chatIds = new HashSet<>(ids);
                        Set<String> excludedChats = new HashSet<>(messagesFilterHelper.getArrayList(
                                account, messagesFilterHelper.getExcludedList()));

                        excludedChats.clear();

                        if (!chatIds.isEmpty()) {
                            for (Long id : chatIds) {
                                if (DialogObject.isUserDialog(id) || DialogObject.isChatDialog(id)) {
                                    excludedChats.add(String.valueOf(id));
                                }
                            }
                        }

                        messagesFilterHelper.saveArrayList(account, ownerUid,
                                new ArrayList<>(excludedChats), messagesFilterHelper.getExcludedList());

                        notifyRowChanged(exclusionsRow);
                    });
                    presentFragment(activity);
                }, 300);
            } else if (position == detectEntitiesRow) {
                AppConfig.putBoolean("msgFiltersDetectEntities", !AppConfig.isMsgFiltersDetectEntities());
                if (view instanceof NotificationsCheckCell) {
                    ((NotificationsCheckCell) view).setChecked(AppConfig.isMsgFiltersDetectEntities());

                    if (AppConfig.isMsgFiltersDetectEntities() && !AppConfig.isEnableMsgFilters()) {
                        AppConfig.putBoolean("enableMsgFilters", true);
                        notifyRowChanged(enableFilterRow);
                    }
                }
            } else if (position == hideAllRow) {
                AppConfig.putBoolean("msgFiltersHideAll", !AppConfig.isMsgFiltersHideAll());
                if (view instanceof NotificationsCheckCell) {
                    ((NotificationsCheckCell) view).setChecked(AppConfig.isMsgFiltersHideAll());

                    if (AppConfig.isMsgFiltersHideAll() && !AppConfig.isEnableMsgFilters()) {
                        AppConfig.putBoolean("enableMsgFilters", true);
                        notifyRowChanged(enableFilterRow);
                    }
                }
            } else if (position == collapseAutomaticallyRow) {
                AppConfig.toggleMsgFiltersCollapseAutomatically();
                if (view instanceof NotificationsCheckCell) {
                    ((NotificationsCheckCell) view).setChecked(AppConfig.isMsgFiltersCollapseAutomatically());
                }
                if (AppConfig.isMsgFiltersCollapseAutomatically() && !AppConfig.isEnableMsgFilters()) {
                    AppConfig.putBoolean("enableMsgFilters", true);
                    notifyRowChanged(enableFilterRow);
                }
            } else if (position == makeTransparentRow) {
                AppConfig.putBoolean("msgFilterTransparentMsg", !AppConfig.isMsgFilterTransparentMsg());
                if (view instanceof NotificationsCheckCell) {
                    ((NotificationsCheckCell) view).setChecked(AppConfig.isMsgFilterTransparentMsg());

                    if (AppConfig.isMsgFilterTransparentMsg() && !AppConfig.isEnableMsgFilters()) {
                        AppConfig.putBoolean("enableMsgFilters", true);
                        notifyRowChanged(enableFilterRow);
                    }
                }
            } else if (position == useRegexRow) {
                AppConfig.setMsgFiltersUseRegex(!AppConfig.isMsgFiltersUseRegex());
                if (view instanceof NotificationsCheckCell) {
                    ((NotificationsCheckCell) view).setChecked(AppConfig.isMsgFiltersUseRegex());
                    if (AppConfig.isMsgFiltersUseRegex() && !AppConfig.isEnableMsgFilters()) {
                        AppConfig.putBoolean("enableMsgFilters", true);
                        notifyRowChanged(enableFilterRow);
                    }

                    listAdapter.updateEnabledRows();
                }
            } else if (position == logicModeRow) {
                int next = AppConfig.getMsgFiltersLogic() == AppConfig.MSG_FILTERS_LOGIC_OR
                        ? AppConfig.MSG_FILTERS_LOGIC_AND
                        : AppConfig.MSG_FILTERS_LOGIC_OR;
                AppConfig.setMsgFiltersLogic(next);
                notifyRowChanged(logicModeRow);
            } else if (position == chatWhitelistRow) {
                presentChatPicker(true);
            } else if (position == chatBlacklistRow) {
                presentChatPicker(false);
            }
        });

        listView.setSections(
            view -> !(view instanceof ShadowSectionCell
                    || view instanceof FiltersSetupActivity.HintInnerCell
                    || view instanceof GraySectionCell)
                    && !Objects.equals(view.getTag(), RecyclerListView.TAG_NOT_SECTION),
            dp(12),
            dp(16),
            true
        );
        actionBar.setAdaptiveBackground(listView);
        ViewCompat.setOnApplyWindowInsetsListener(frameLayout, this::onInsetsInternal);
        ViewCompat.requestApplyInsets(frameLayout);

        int searchRow = getSearchRow(pendingSearchTitle);
        if (searchRow >= 0 && searchRow < rowCount) {
            ((LinearLayoutManager) listView.getLayoutManager()).scrollToPositionWithOffset(searchRow, dp(80));
        } else {
            pendingSearchTitle = 0;
        }
        return fragmentView;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    public boolean drawEdgeNavigationBar() {
        return false;
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        if (listView != null) {
            listView.setPadding(listView.getPaddingLeft(), listView.getPaddingTop(),
                    listView.getPaddingRight(), bottom);
            listView.setClipToPadding(false);
        }
    }

    private final class FilterField extends FrameLayout {
        final OutlineEditText field;
        private boolean regex;
        private boolean binding;

        FilterField(Context context) {
            super(context);
            field = new OutlineEditText(context);
            field.setCenterEmptyHint(true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            field.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            field.setMinimumHeight(dp(58));
            addView(field, LayoutHelper.createFrame(-1, -2, Gravity.TOP, 16, 6, 16, 0));
            var input = field.getEditText();
            input.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View view, android.view.accessibility.AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(view, info);
                    var node = androidx.core.view.accessibility.AccessibilityNodeInfoCompat.wrap(info);
                    String hint = getString(regex ? R.string.NM_MF_RegexPatterns : R.string.NM_MF_Field);
                    node.setHintText(hint);
                    node.setShowingHintText(input.length() == 0);
                    if (input.length() == 0) node.setText(hint);
                }
            });
            input.setSingleLine(false);
            input.setPadding(dp(15), dp(12), dp(15), dp(12));
            input.setGravity(Gravity.CENTER_VERTICAL | (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT));
            input.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) {
                    if (binding) return;
                    if (regex) regexDraft = s.toString();
                    else wordsDraft = s.toString();
                    checkDone(false);
                }
            });
        }

        void bind(boolean isRegex) {
            if (regex != isRegex) field.getEditText().clearFocus();
            regex = isRegex;
            String value = regex ? (regexDraft == null ? AppConfig.getMsgFiltersRegexPatterns() : regexDraft)
                    : (wordsDraft == null ? AppConfig.getMsgFiltersElements() : wordsDraft);
            String hint = getString(regex ? R.string.NM_MF_RegexPatterns : R.string.NM_MF_Field);
            field.setHint(hint);
            if (!TextUtils.equals(field.getEditText().getText(), value)) {
                binding = true;
                try {
                    field.getEditText().setText(value);
                } finally {
                    binding = false;
                }
            }
        }
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {

        private final Context mContext;

        private static final int VIEW_TYPE_SHADOW = 0;
        private static final int VIEW_TYPE_HEADER = 1;
        private static final int VIEW_TYPE_TEXT_CELL = 2;
        private static final int VIEW_TYPE_TEXT_CHECK = 3;
        private static final int VIEW_TYPE_TEXT_INFO_PRIVACY = 5;
        private static final int VIEW_TYPE_EDIT_TEXT = 7;

        ListAdapter(Context context) {
            mContext = context;
        }

        void updateEnabledRows() {
            for (int i = 0; i < listView.getChildCount(); ++i) {
                View child = listView.getChildAt(i);
                int position = listView.getChildAdapterPosition(child);
                if (position != RecyclerView.NO_POSITION) setRowEnabled(child, position, true);
            }
        }

        @Override public void onViewAttachedToWindow(@NonNull RecyclerView.ViewHolder holder) {
            super.onViewAttachedToWindow(holder);
            int position = holder.getAdapterPosition();
            if (position != RecyclerView.NO_POSITION) setRowEnabled(holder.itemView, position, false);
        }

        private void setRowEnabled(View row, int position, boolean animate) {
            if (!(row instanceof ViewGroup group) || row instanceof TextInfoPrivacyCell) return;
            boolean enabled = position == enableFilterRow || position == filtersHeaderRow
                    || AppConfig.isEnableMsgFilters() && (position != regexPatternsRow || AppConfig.isMsgFiltersUseRegex());
            if (animate && row.isEnabled() == enabled && !(row instanceof HeaderCell)) return;
            row.setEnabled(enabled && !(row instanceof HeaderCell));
            if (row instanceof FilterField editor) {
                if (!enabled) editor.field.getEditText().clearFocus();
                editor.field.setEnabled(enabled);
                editor.field.getEditText().setEnabled(enabled);
            }
            float alpha = enabled ? 1f : .65f;
            boolean motion = animate && row.isLaidOut() && MessageMenuTelegramPlus.shouldAnimate();
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                child.animate().cancel();
                if (motion && child.getAlpha() != alpha) {
                    child.animate().alpha(alpha).setDuration(200).setInterpolator(CubicBezierInterpolator.EASE_OUT).start();
                } else {
                    child.setAlpha(alpha);
                }
            }
        }

        @Override
        public int getItemCount() {
            return rowCount;
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {

            boolean requireDonate = false;
            switch (holder.getItemViewType()) {
                case VIEW_TYPE_SHADOW:
                    holder.itemView.setEnabled(false);

                    break;
                case VIEW_TYPE_HEADER:
                    HeaderCell headerCell = (HeaderCell) holder.itemView;
                    headerCell.setEnabled(false);

                    if (position == filtersHeaderRow) {
                        headerCell.setText(getString(R.string.General));
                    } else if (position == miscellaneousHeaderRow) {
                        headerCell.setText(getString(R.string.NM_MF_Miscellaneous));
                    } else if (position == advancedHeaderRow) {
                        headerCell.setText(getString(R.string.NM_MF_Advanced));
                    }
                    break;
                case VIEW_TYPE_TEXT_CELL: {
                    SettingsActivity.SettingCell cell = (SettingsActivity.SettingCell) holder.itemView;
                    if (position == exclusionsRow) {
                        cell.set(IconBackgroundColors.ORANGE.top, IconBackgroundColors.ORANGE.bottom,
                                R.drawable.msg_notspam, getString(R.string.NM_MF_Exclusions),
                                getString(R.string.NM_PV_Exclusions),
                                String.valueOf(MessagesFilterHelper.INSTANCE.getExcludedChatsCount(currentAccount)), false);
                    } else if (position == logicModeRow) {
                        cell.set(IconBackgroundColors.BLUE.top, IconBackgroundColors.BLUE.bottom,
                                R.drawable.msg_customize, getString(R.string.NM_MF_LogicMode),
                                getString(AppConfig.getMsgFiltersLogic() == AppConfig.MSG_FILTERS_LOGIC_AND
                                        ? R.string.NM_MF_LogicAnd : R.string.NM_MF_LogicOr), null, false);
                    } else if (position == chatWhitelistRow) {
                        cell.set(IconBackgroundColors.GREEN.top, IconBackgroundColors.GREEN.bottom,
                                R.drawable.msg_contacts, getString(R.string.NM_MF_ChatWhitelist),
                                getString(R.string.NM_PV_Only),
                                String.valueOf(countCsvIds(AppConfig.getMsgFiltersChatWhitelist(currentAccount))), false);
                    } else if (position == chatBlacklistRow) {
                        cell.set(IconBackgroundColors.RED.top, IconBackgroundColors.RED.bottom,
                                R.drawable.msg_block, getString(R.string.NM_MF_ChatBlacklist),
                                getString(R.string.NM_PV_Never),
                                String.valueOf(countCsvIds(AppConfig.getMsgFiltersChatBlacklist(currentAccount))), false);
                    }
                    break;
                }
                case VIEW_TYPE_TEXT_CHECK:
                    NotificationsCheckCell textCheckCell = (NotificationsCheckCell) holder.itemView;
                    textCheckCell.setAnimationsEnabled(textCheckCell.itemId == position);
                    textCheckCell.itemId = position;
                    if (position == enableFilterRow) {
                        textCheckCell.setTextAndValueAndCheck(
                                getString(R.string.NM_MF_Filter),
                                getString(R.string.NM_MF_Filter_Desc),
                                AppConfig.isEnableMsgFilters(),
                                0, true, true
                        );
                    } else if (position == detectTranslitRow) {
                        textCheckCell.setTextAndValueAndCheck(
                                getString(R.string.NM_MF_Translit),
                                getString(R.string.NM_MF_Translit_Desc),
                                AppConfig.isMsgFiltersDetectTranslit(),
                                0, true, true
                        );
                    } else if (position == exactWordMatchRow) {
                        textCheckCell.setTextAndValueAndCheck(
                                getString(R.string.NM_MF_Exact_Words),
                                getString(R.string.NM_MF_Exact_Words_Desc),
                                AppConfig.isMsgFiltersMatchExactWord(),
                                0, true, true
                        );
                    } else if (position == detectEntitiesRow) {
                        textCheckCell.setTextAndValueAndCheck(
                                getString(R.string.NM_MF_Entities),
                                getString(R.string.NM_MF_EntitiesDesc),
                                AppConfig.isMsgFiltersDetectEntities(),
                                0, true, true
                        );
                    } else if (position == hideAllRow) {
                        textCheckCell.setTextAndValueAndCheck(
                                getString(R.string.NM_MF_HideAll),
                                getString(R.string.NM_MF_HideAllDesc),
                                AppConfig.isMsgFiltersHideAll(),
                                0, true, true
                        );
                    } else if (position == collapseAutomaticallyRow) {
                        textCheckCell.setTextAndValueAndCheck(
                                getString(R.string.NM_Message_Filtering_Collapse),
                                getString(R.string.NM_Message_Filtering_Collapse_Desc),
                                AppConfig.isMsgFiltersCollapseAutomatically(),
                                0, true, true
                        );
                    } else if (position == makeTransparentRow) {
                        textCheckCell.setTextAndValueAndCheck(
                                getString(R.string.NM_MF_Transparent),
                                getString(R.string.NM_MF_Transparent_Desc),
                                AppConfig.isMsgFilterTransparentMsg(),
                                0, true, true
                        );
                    } else if (position == useRegexRow) {
                        textCheckCell.setTextAndValueAndCheck(
                                getString(R.string.NM_MF_UseRegex),
                                getString(R.string.NM_MF_UseRegex_Desc),
                                AppConfig.isMsgFiltersUseRegex(),
                                0, true, true
                        );
                    }
                    break;
                case VIEW_TYPE_TEXT_INFO_PRIVACY:
                    TextInfoPrivacyCell textInfoPrivacyCell = (TextInfoPrivacyCell) holder.itemView;
                    textInfoPrivacyCell.setTopPadding(6);
                    textInfoPrivacyCell.setBottomPadding(6);
                    int fieldId = position == filteredWordsAdviceRow ? 2 : 11;
                    textInfoPrivacyCell.getTextView().setOnLongClickListener(v ->
                            SettingsLinks.shareSetting(MessageFiltersPreferencesActivity.this, v,
                                    SettingsSearchIndex.SCREEN_MESSAGE_FILTERS, fieldId));
                    if (position == filteredWordsAdviceRow) {
                        textInfoPrivacyCell.setText(getString(R.string.NM_MF_Field_Desc));

                    } else if (position == regexPatternsAdviceRow) {
                        textInfoPrivacyCell.setText(getString(R.string.NM_MF_Regex_Desc));
                    }
                    break;
                case VIEW_TYPE_EDIT_TEXT:
                    ((FilterField) holder.itemView).bind(position == regexPatternsRow);
                    break;
            }
            setRowEnabled(holder.itemView, position, false);
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.itemView.isEnabled();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view;
            switch (viewType) {
                case VIEW_TYPE_SHADOW:
                    view = new ShadowSectionCell(mContext);
                    break;
                case VIEW_TYPE_HEADER:
                    view = new HeaderCell(mContext);

                    break;
                case VIEW_TYPE_TEXT_CELL:
                    view = new SettingsActivity.SettingCell(mContext, getResourceProvider());
                    break;
                case VIEW_TYPE_TEXT_CHECK:
                    view = new NotificationsCheckCell(mContext, 21, 60, false, getResourceProvider());
                    break;
                case VIEW_TYPE_TEXT_INFO_PRIVACY:
                    view = new TextInfoPrivacyCell(mContext);
                    break;
                case VIEW_TYPE_EDIT_TEXT:

                    view = new FilterField(mContext);
                    break;
                default:
                    throw new IllegalStateException("Unexpected value: " + viewType);
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public int getItemViewType(int position) {
            if (position == filtersEndDivisor || position == miscellaneousEndDivisor || position == advancedEndDivisor) {
                return VIEW_TYPE_SHADOW;
            } else if (position == filtersHeaderRow || position == miscellaneousHeaderRow || position == advancedHeaderRow) {
                return VIEW_TYPE_HEADER;
            } else if (position == exclusionsRow || position == logicModeRow || position == chatWhitelistRow || position == chatBlacklistRow) {
                return VIEW_TYPE_TEXT_CELL;
            } else if (position == enableFilterRow || position == detectTranslitRow || position == exactWordMatchRow || position == detectEntitiesRow || position == hideAllRow || position == collapseAutomaticallyRow || position == makeTransparentRow || position == useRegexRow) {
                return VIEW_TYPE_TEXT_CHECK;
            } else if (position == filteredWordsAdviceRow || position == regexPatternsAdviceRow) {
                return VIEW_TYPE_TEXT_INFO_PRIVACY;
            } else if (position == filterWordsRow || position == regexPatternsRow) {
                return VIEW_TYPE_EDIT_TEXT;
            }
            return VIEW_TYPE_SHADOW;
        }
    }

    private void updateRowsId(boolean notify) {
        rowCount = 0;

        filtersHeaderRow = rowCount++;
        enableFilterRow = rowCount++;
        filterWordsRow = rowCount++;
        filteredWordsAdviceRow = rowCount++;
        detectTranslitRow = rowCount++;
        exactWordMatchRow = rowCount++;
        exclusionsRow = rowCount++;
        filtersEndDivisor = rowCount++;

        miscellaneousHeaderRow = rowCount++;
        detectEntitiesRow = rowCount++;
        hideAllRow = rowCount++;
        collapseAutomaticallyRow = rowCount++;
        makeTransparentRow = rowCount++;
        miscellaneousEndDivisor = rowCount++;

        advancedHeaderRow = rowCount++;
        useRegexRow = rowCount++;
        regexPatternsRow = rowCount++;
        regexPatternsAdviceRow = rowCount++;
        logicModeRow = rowCount++;
        chatWhitelistRow = rowCount++;
        chatBlacklistRow = rowCount++;
        advancedEndDivisor = rowCount++;

        if (listAdapter != null && notify) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private boolean hasChanges() {
        return wordsDraft != null && !TextUtils.equals(AppConfig.getMsgFiltersElements(), wordsDraft)
                || regexDraft != null && !TextUtils.equals(AppConfig.getMsgFiltersRegexPatterns(), regexDraft);
    }

    private static int countCsvIds(String csv) {
        if (csv == null || csv.isEmpty()) return 0;
        int n = 0;
        for (String tok : csv.split(",")) {
            if (!tok.trim().isEmpty()) n++;
        }
        return n;
    }

    private void presentChatPicker(boolean whitelist) {
        final int account = currentAccount;
        final long ownerUid = UserConfig.getInstance(account).getClientUserId();
        if (ownerUid <= 0) return;
        String currentCsv = whitelist
                ? AppConfig.getMsgFiltersChatWhitelist(account)
                : AppConfig.getMsgFiltersChatBlacklist(account);
        ArrayList<Long> initial = new ArrayList<>();
        if (currentCsv != null && !currentCsv.isEmpty()) {
            for (String tok : currentCsv.split(",")) {
                String t = tok.trim();
                if (t.isEmpty()) continue;
                try { initial.add(Long.parseLong(t)); } catch (NumberFormatException ignored) {}
            }
        }
        UsersSelectActivity picker = new UsersSelectActivity(true, initial, 0);
        picker.setDelegate((ids, unused) -> {
            StringBuilder sb = new StringBuilder();
            if (ids != null) {
                for (int i = 0; i < ids.size(); i++) {
                    if (i > 0) sb.append(',');
                    sb.append(ids.get(i));
                }
            }
            if (whitelist) {
                if (AppConfig.setMsgFiltersChatWhitelist(account, ownerUid, sb.toString())) {
                    notifyRowChanged(chatWhitelistRow);
                }
            } else {
                if (AppConfig.setMsgFiltersChatBlacklist(account, ownerUid, sb.toString())) {
                    notifyRowChanged(chatBlacklistRow);
                }
            }
        });
        presentFragment(picker);
    }

    private void checkDone(boolean finish) {
        if (doneButton == null) return;

        if (finish && hasChanges()) {
            doOnDone(this);
        }

        boolean changed = hasChanges();

        if (doneButton.isEnabled() == changed) return;
        doneButton.setEnabled(changed);

        doneButton.animate()
                .alpha(changed ? 1.0f : 0.0f)
                .scaleX(changed ? 1.0f : 0.0f)
                .scaleY(changed ? 1.0f : 0.0f)
                .setDuration(MessageMenuTelegramPlus.shouldAnimate() ? 180 : 0)
                .start();
    }

    private void notifyRowsChanged(int... rows) {
        if (listAdapter == null) return;
        int count = listAdapter.getItemCount();
        for (int row : rows) {
            if (row >= 0 && row < count) {
                listAdapter.notifyItemChanged(row, false);
            }
        }
    }

    private void notifyRowChanged(int row) {
        notifyRowsChanged(row);
    }

    private void doOnDone(BaseFragment fragment) {
        if (fragment == null || fragment.getParentActivity() == null) {
            return;
        }

        if (wordsDraft != null && !TextUtils.equals(wordsDraft, AppConfig.getMsgFiltersElements())) {
            AppConfig.putString("msgFiltersElements", wordsDraft);
        }
        if (regexDraft != null && !TextUtils.equals(regexDraft, AppConfig.getMsgFiltersRegexPatterns())) {
            AppConfig.setMsgFiltersRegexPatterns(regexDraft);
        }
        wordsDraft = regexDraft = null;
        listView.clearFocus();

        AndroidUtilities.runOnUIThread(() -> AndroidUtilities.hideKeyboard(listView), 50);

        if (AppConfig.isMsgFiltersHideFromBlocked()) {
            getMessagesController().getBlockedPeers(false);
        }
    }

    private UsersSelectActivity getUsersSelectActivity(int account) {
        MessagesFilterHelper messagesFilterHelper = MessagesFilterHelper.INSTANCE;

        ArrayList<Long> chatsList = new ArrayList<>();
        ArrayList<String> savedChats = messagesFilterHelper.getArrayList(
                account, messagesFilterHelper.getExcludedList());

        for (String chatIdStr : savedChats) {
            long chatId;
            try {
                chatId = Long.parseLong(chatIdStr);
            } catch (NumberFormatException e) {
                continue;
            }

            TLRPC.User user = getMessagesController().getUser(chatId);
            TLRPC.Chat chat = getMessagesController().getChat(-chatId);

            if (user != null) {
                chatsList.add(user.id);
            } else if (chat != null) {
                chatsList.add(-chat.id);
            }
        }

        UsersSelectActivity activity = new UsersSelectActivity(true, chatsList, 0);

        return activity;
    }

}
