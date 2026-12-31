/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components.Reactions;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.messenger.AndroidUtilities.replaceTags;
import static org.telegram.messenger.LocaleController.formatPluralString;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.Components.Reactions.ReactionsUtils.addReactionToEditText;
import static org.telegram.ui.Components.Reactions.ReactionsUtils.createAnimatedEmojiSpan;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.Editable;
import android.text.Layout;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.math.MathUtils;

import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AdjustPanLayoutHelper;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.SlideIntChooseView;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AnimatedEmojiSpan;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.SelectAnimatedEmojiDialog;

import org.telegram.utils.glass.BaseFragmentSimpleGlass;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;

public class ChatCustomReactionsEditActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    public final static int SELECT_TYPE_NONE = 2,
            SELECT_TYPE_SOME = 1,
            SELECT_TYPE_ALL = 0;

    private boolean paid;

    private SelectAnimatedEmojiDialog selectAnimatedEmojiDialog;
    private FrameLayout bottomDialogLayout;
    private BackSpaceButtonView backSpaceButtonView;
    private TextCheckCell enableReactionsCell;
    private TextInfoPrivacyCell reactionsInfoCell;
    private CustomReactionEditText editText;
    private SlideIntChooseView slideView;
    private TextCheckCell paidCheckCell;
    private UpdateReactionsButton actionButton;
    private FrameLayout actionButtonContainer;
    private ImageView actionButtonContainerGradient;
    private float emojiKeyboardProgress;
    private ValueAnimator keyboardTransitionAnimator;
    private int bottomInset;
    private final Paint bottomInsetPaint = new Paint();
    private UniversalRecyclerView scrollView;
    private final ArrayList<View> reactionSettingsViews = new ArrayList<>();
    private final ArrayList<Boolean> reactionSettingsShadows = new ArrayList<>();

    private final HashMap<Long, AnimatedEmojiSpan> selectedEmojisMap = new LinkedHashMap<>();
    private final List<Long> selectedEmojisIds = new ArrayList<>();
    private final List<Long> initialSelectedEmojis = new ArrayList<>();
    private final android.util.SparseArray<TLRPC.TL_reactionEmoji> missingReactions = new android.util.SparseArray<>();
    private final int editorAccount = currentAccount;
    private final long editorUser = getUserConfig().getClientUserId();
    private final int editorLogin = getUserConfig().loginTime;
    private int saveGeneration;
    private boolean initialized, saving;
    private boolean allBeforeDisable;
    private final List<TLGen_AvailableReaction> allAvailableReactions = new ArrayList<>();
    private boolean initialPaid;

    private int initialSelectedType;
    private final int maxReactionsCount = getMessagesController().config.boostsChannelLevelMax.get();
    private boolean emojiKeyboardVisible = false;
    private boolean allowShowEmojiKeyboard;
    private final TLGen_ChatFull info;
    private final long chatId;
    private int currentReactionsCount, reactionsCount;
    private TLGen_Chat currentChat;
    private TLGen_premium_BoostsStatus boostsStatus;
    private int selectedCustomReactions;
    private int selectedType = -1;
    private boolean isPaused;
    private final Runnable checkAfterFastDeleteRunnable = () -> checkMaxCustomReactions(false);
    private final Runnable restoreEmojiKeyboardFocus = () -> {
        if (!isPaused && emojiKeyboardVisible && editText != null && editText.isAttachedToWindow() && !isFinishing()) {
            editText.requestFocus();
        }
    };

    public ChatCustomReactionsEditActivity(long chatId, TLGen_ChatFull info) {
        super();
        this.chatId = chatId;
        this.info = info;
    }

    private void addReactionSettingsView(View view, boolean shadow) {
        reactionSettingsViews.add(view);
        reactionSettingsShadows.add(shadow);
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (enableReactionsCell == null || reactionsInfoCell == null) return;

        items.add(UItem.asCustom(1, enableReactionsCell));
        items.add(UItem.asCustomShadow(2, reactionsInfoCell));

        if (selectedType != SELECT_TYPE_SOME && selectedType != SELECT_TYPE_ALL && !paid) return;
        for (int i = 0; i < reactionSettingsViews.size(); i++) {
            final View view = reactionSettingsViews.get(i);
            items.add(reactionSettingsShadows.get(i) ?
                    UItem.asCustomShadow(100 + i, view) :
                    UItem.asCustom(100 + i, view));
        }
    }
    private boolean isEditorOwnerCurrent() {
        return currentAccount == editorAccount && editorUser != 0
                && getUserConfig().getClientUserId() == editorUser && getUserConfig().loginTime == editorLogin;
    }

    @Override
    public boolean onFragmentCreate() {
        if (!isEditorOwnerCurrent()) return false;
        currentChat = getMessagesController().getChat(chatId);
        if (currentChat == null) {
            currentChat = MessagesStorage.getInstance(currentAccount).getChatSync(chatId);
            if (currentChat != null) {
                getMessagesController().putChat(currentChat, true);
            } else {
                return false;
            }
        }

        if (info == null) {
            return false;
        }

        getMessagesController().getBoostsController().getBoostsStats(-chatId, boostsStatus -> {
            if (isFinished) return;
            this.boostsStatus = boostsStatus;
            if (actionButton != null && !selectedEmojisIds.equals(initialSelectedEmojis)) updateReactionLimit(false);
        });
        getNotificationCenter().addWeakObserver(this, NotificationCenter.reactionsDidLoad);
        allAvailableReactions.addAll(getMediaDataController().getEnabledReactionsList());
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.stopAllHeavyOperations, 512);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.dialogDeleted);
        return super.onFragmentCreate();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }
    @Override
    public View createView(Context context) {
        AndroidUtilities.cancelRunOnUIThread(restoreEmojiKeyboardFocus);
        AndroidUtilities.cancelRunOnUIThread(checkAfterFastDeleteRunnable);
        final int previousType = selectedType;
        TLGen_ChatReactions available = info.available_reactions;
        if (initialized) {
            TLGen_ChatReactions_chatReactionsSome draft = new TLGen_ChatReactions_chatReactionsSome();
            draft.reactions.addAll(grabReactions(false));
            available = draft;
            finishEmojiKeyboardAnimation();
            if (starAnimator != null) starAnimator.end();
            if (actionButtonContainer != null) actionButtonContainer.animate().setListener(null).cancel();
            selectedType = -1;
            selectedEmojisMap.clear();
            selectedEmojisIds.clear();
            reactionSettingsViews.clear();
            reactionSettingsShadows.clear();
            selectAnimatedEmojiDialog = null;
            backSpaceButtonView = null;
            paidCheckCell = null;
            starSpan = null;
            emojiKeyboardVisible = false;
            emojiKeyboardProgress = 0f;
        }
        setHasOwnBackground(true);
        simpleActionBar.setTitle(LocaleController.getString(R.string.Reactions));
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);

        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    if (!checkChangesBeforeExit(true)) {
                        finishFragment();
                    }
                }
            }
        });

        scrollView = new UniversalRecyclerView(this, this::fillItems, null, null);
        scrollView.setSections(true);
        scrollView.setSectionsDrawBackground(true);

        FrameLayout rootLayout = new FrameLayout(context) {
            final AdjustPanLayoutHelper adjustPanLayoutHelper = new AdjustPanLayoutHelper(this) {

                @Override
                protected void onTransitionStart(boolean keyboardVisible, int contentHeight) {
                    actionButtonContainer.setVisibility(View.VISIBLE);
                    actionButtonContainer.animate().alpha(!keyboardVisible ? 1.0f : 0.0f).withEndAction(() -> {
                        if (keyboardVisible) {
                            actionButtonContainer.setVisibility(View.INVISIBLE);
                        }
                    }).start();
                }

                @Override
                protected void onTransitionEnd() {

                }

                @Override
                protected void onPanTranslationUpdate(float y, float progress, boolean keyboardVisible) {
                    if (getParentLayout() != null && getParentLayout().isPreviewOpenAnimationInProgress()) {
                        return;
                    }
                }

                @Override
                protected boolean applyTranslation() {
                    return false;
                }

                @Override
                protected boolean heightAnimationEnabled() {
                    INavigationLayout actionBarLayout = getParentLayout();
                    if (inPreviewMode || AndroidUtilities.isTablet() || inBubbleMode || AndroidUtilities.isInMultiwindow || actionBarLayout == null) {
                        return false;
                    }
                    return true;
                }
            };

            @Override
            protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                adjustPanLayoutHelper.onAttach();
            }

            @Override
            protected void onDetachedFromWindow() {
                super.onDetachedFromWindow();
                adjustPanLayoutHelper.onDetach();
            }
        };

        rootLayout.setFocusableInTouchMode(true);
        rootLayout.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        rootLayout.requestFocus();

        enableReactionsCell = new TextCheckCell(context);
        enableReactionsCell.setHeight(56);
        ThemeBind.backgroundColor(enableReactionsCell, enableReactionsCell.isChecked() ? Theme.key_windowBackgroundChecked : Theme.key_windowBackgroundUnchecked);
        enableReactionsCell.setTypeface(AndroidUtilities.bold());
        enableReactionsCell.setColors(Theme.key_windowBackgroundCheckText, Theme.key_switchTrackBlue, Theme.key_switchTrackBlueChecked, Theme.key_switchTrackBlueThumb, Theme.key_switchTrackBlueThumbChecked);
        enableReactionsCell.setOnClickListener(v -> {
            if (v != enableReactionsCell) return;
            boolean disable = enableReactionsCell.isChecked();
            if (disable) {
                allBeforeDisable = selectedType == SELECT_TYPE_ALL;
                if (paid) toggleStarsEnabled();
            }
            int enabledType = allBeforeDisable || allAvailableReactions.isEmpty() && selectedEmojisMap.isEmpty() && missingReactions.size() == 0
                    ? SELECT_TYPE_ALL : SELECT_TYPE_SOME;
            setCheckedEnableReactionCell(disable ? SELECT_TYPE_NONE : enabledType, paid, true);
            updateReactionLimit(false);
        });
        reactionsInfoCell = new TextInfoPrivacyCell(context, 12, resourceProvider);
        ThemeBind.textColor(reactionsInfoCell.getTextView(), Theme.key_windowBackgroundWhiteGrayText4);
        reactionsInfoCell.setTopPadding(12);
        reactionsInfoCell.setBottomPadding(16);
        reactionsInfoCell.setText(LocaleController.getString(R.string.ReactionAddEmojiFromAnyPack));

        HeaderCell headerCell = new HeaderCell(context);
        headerCell.setText(LocaleController.getString(R.string.AvailableReactions));
        ThemeBind.backgroundColor(headerCell, Theme.key_windowBackgroundWhite);
        headerCell.setTextSize(15);
        headerCell.setTopMargin(14);

        addReactionSettingsView(headerCell, false);

        editText = new CustomReactionEditText(context, getResourceProvider(), maxReactionsCount) {
            @Override
            protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                if (starSpan != null && getText().getSpanStart(starSpan) >= 0) {
                    starSpan.drawStar(canvas, getCompoundPaddingLeft(), getCompoundPaddingTop() + getTextDrawingOffsetY());
                }
            }

            @Override
            protected void onLineCountChanged(int oldLineCount, int newLineCount) {
                if (emojiKeyboardVisible && hasFocus() && oldLineCount > 0 && newLineCount > oldLineCount) {
                    scrollView.smoothScrollBy(0, dp(30));
                }
            }

            @Override
            public boolean onKeyDown(int keyCode, KeyEvent event) {
                final boolean delete = keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_FORWARD_DEL;
                if (paid && starSpan != null && (delete || !event.isCtrlPressed() && event.isPrintingKey())) {
                    final int star = getText().getSpanStart(starSpan);
                    int start = Math.min(getSelectionStart(), getSelectionEnd());
                    int end = Math.max(getSelectionStart(), getSelectionEnd());
                    if (delete && start == end) {
                        if (event.isCtrlPressed() || event.isAltPressed()) return true;
                        if (keyCode == KeyEvent.KEYCODE_DEL) start--;
                        else end++;
                    }
                    if (star >= 0 && start <= star && star < end) return true;
                }
                return super.onKeyDown(keyCode, event);
            }

            @Override
            public boolean onTextContextMenuItem(int id) {
                if (this != editText || isFinished) return false;
                if (id == R.id.menu_delete || id == android.R.id.cut) {
                    return deleteSelectedEmojis();
                } else if (id == android.R.id.paste || id == android.R.id.copy) {
                    return false;
                }
                return super.onTextContextMenuItem(id);
            }
        };
        editText.setOnFocused(this::showKeyboard);

        addReactionSettingsView(editText, false);

        TextInfoPrivacyCell infoCell2 = new TextInfoPrivacyCell(context, 12, resourceProvider);
        ThemeBind.textColor(infoCell2.getTextView(), Theme.key_windowBackgroundWhiteGrayText4);
        infoCell2.setText(AndroidUtilities.replaceSingleTag(
                getString(R.string.ReactionCreateOwnPack),
                Theme.key_chat_messageLinkIn, 0,
                () -> Browser.openUrl(getContext(), "https://t.me/stickers"),
                getResourceProvider()
        ));
        addReactionSettingsView(infoCell2, true);

        HeaderCell headerCell1 = new HeaderCell(context, resourceProvider);
        headerCell1.setText(getString(R.string.MaximumReactionsHeader));
        addReactionSettingsView(headerCell1, false);

        slideView = new SlideIntChooseView(context, resourceProvider);
        if (!initialized) {
            boolean hasLimit = info instanceof TLGen_ChatFull_chatFull ? (info.flags & 1048576) != 0 : (info.flags2 & 8192) != 0;
            currentReactionsCount = reactionsCount = hasLimit ? info.reactions_limit : getMessagesController().config.reactionsUniqMax.get();
        }
        slideView.set(reactionsCount, SlideIntChooseView.Options.make(0, "MaximumReactionsValue", 1, getMessagesController().config.reactionsUniqMax.get()), value -> {
            reactionsCount = value;
        });
        addReactionSettingsView(slideView, false);
        TextInfoPrivacyCell infoCell3 = new TextInfoPrivacyCell(context, 12, resourceProvider);
        infoCell3.setTopPadding(12);
        infoCell3.setBottomPadding(16);
        infoCell3.setText(LocaleController.getString(R.string.MaximumReactionsInfo));
        addReactionSettingsView(infoCell3, true);

        if (info.paid_media_allowed) {
            paidCheckCell = new TextCheckCell(context);
            paidCheckCell.setTextAndCheck(LocaleController.getString(R.string.ChannelEnablePaidReactions), false, false);
            addReactionSettingsView(paidCheckCell, false);
            paidCheckCell.setOnClickListener(v -> {
                if (v == paidCheckCell) toggleStarsEnabled();
            });

            TextInfoPrivacyCell infoCell = new TextInfoPrivacyCell(context, 12, resourceProvider);
            ThemeBind.textColor(infoCell.getTextView(), Theme.key_windowBackgroundWhiteGrayText4);
            infoCell.setTopPadding(12);
            infoCell.setBottomPadding(16);
            infoCell.setText(AndroidUtilities.withLearnMore(LocaleController.getString(R.string.ChannelEnablePaidReactionsInfo), () -> {
                Browser.openUrl(getContext(), LocaleController.getString(R.string.ChannelEnablePaidReactionsInfoLink));
            }));
            addReactionSettingsView(infoCell, true);
        }

        actionButtonContainer = new FrameLayout(context);

        actionButtonContainerGradient = new ImageView(context);
        actionButtonContainerGradient.setImageResource(R.drawable.gradient_bottom);
        actionButtonContainerGradient.setScaleType(ImageView.ScaleType.FIT_XY);
        ThemeBind.colorFilter(actionButtonContainerGradient, Theme.key_windowBackgroundGray, resourceProvider, PorterDuff.Mode.SRC_ATOP);
        actionButtonContainer.addView(actionButtonContainerGradient, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));

        actionButton = new UpdateReactionsButton(context, getResourceProvider());
        actionButton.setRound();
        actionButton.setDefaultState();
        actionButton.setLoading(saving);
        actionButton.setOnClickListener(v -> {
            if (v != actionButton || saving || isFinished || isFinishing()) return;
            final TLGen_Chat latest = getMessagesController().getChat(chatId);
            if (!isEditorOwnerCurrent() || latest == null || !ChatObject.canChangeChatInfo(latest)) {
                BulletinFactory.of(this).createErrorBulletin(getString(R.string.ErrorOccurred)).show();
                return;
            }
            updateReactionLimit(false);
            if (boostsStatus != null && boostsStatus.level < selectedCustomReactions) {
                ReactionsUtils.showLimitReachedDialogForReactions(-chatId, selectedCustomReactions, boostsStatus);
                return;
            }

            final int request = ++saveGeneration;
            final int type = selectedType;
            final int count = reactionsCount;
            final boolean stars = paid;
            final Boolean allowPaid = paidCheckCell != null && info.paid_media_allowed ? stars : null;
            final ArrayList<Long> selection = new ArrayList<>(selectedEmojisIds);
            saving = true;
            actionButton.setLoading(true);
            getMessagesController().setCustomChatReactions(chatId, type, reactionsForSave(), count, allowPaid, error -> {
                if (request != saveGeneration || !saving || isFinished || isFinishing() || !isEditorOwnerCurrent()) return;
                saving = false;
                actionButton.setLoading(false);
                final String message = error == null || error.text == null || error.text.isEmpty() ? getString(R.string.ErrorOccurred) : error.text;
                AndroidUtilities.runOnUIThread(() -> {
                    if (request != saveGeneration || isFinished || isFinishing() || fragmentView == null || !isEditorOwnerCurrent()) return;
                    if (boostsStatus != null && "BOOSTS_REQUIRED".equals(message)) {
                        ReactionsUtils.showLimitReachedDialogForReactions(-chatId, selectedCustomReactions, boostsStatus);
                    } else {
                        String text = "REACTIONS_TOO_MANY".equals(message) ? formatPluralString("ReactionMaxCountError", maxReactionsCount) : message;
                        BulletinFactory.of(this).createErrorBulletin(text).show();
                    }
                }, boostsStatus == null ? 200 : 0);
            }, () -> {
                if (request != saveGeneration || !saving || isFinished || isFinishing() || !isEditorOwnerCurrent()) return;
                saving = false;
                initialSelectedType = type;
                currentReactionsCount = count;
                initialPaid = stars;
                initialSelectedEmojis.clear();
                initialSelectedEmojis.addAll(selection);
                actionButton.setLoading(false);
                if (!hasChanges()) {
                    finishFragment();
                } else {
                    showSaveButton();
                }
            });
        });
        rootLayout.addView(scrollView);
        rootLayout.addView(actionButtonContainer, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 13 + 48 + 13, Gravity.BOTTOM, 0, 0, 0, 0));
        actionButtonContainer.addView(actionButton, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48, Gravity.BOTTOM, 13, 13, 13, 13));
        updateActionButtonInsets();

        bottomDialogLayout = new FrameLayout(context) {
            {
                setWillNotDraw(false);
            }

            @Override
            protected void onDraw(@NonNull Canvas canvas) {
                super.onDraw(canvas);
                if (bottomInset > 0) {
                    canvas.drawRect(
                            0.0f, getHeight() - bottomInset,
                            getWidth(), getHeight(),
                            bottomInsetPaint
                    );
                }
            }
            @Override
            protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                super.onLayout(changed, left, top, right, bottom);
                if (changed) {
                    updateEmojiKeyboardPosition();
                }
            }
        };
        bottomDialogLayout.setVisibility(View.INVISIBLE);
        rootLayout.addView(bottomDialogLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        updateBottomInsets();
        updateListViewParams();
        paid = info.paid_media_allowed && (initialized ? paid : info.paid_reactions_available);
        int i = 0;
        if (available instanceof TLGen_ChatReactions_chatReactionsAll) {
            SpannableStringBuilder editable = new SpannableStringBuilder();
            for (TLGen_AvailableReaction availableReaction : allAvailableReactions) {
                addReactionToEditText(availableReaction, selectedEmojisMap, selectedEmojisIds, editable, selectAnimatedEmojiDialog, editText.getFontMetricsInt());
                i++;
                if (i >= maxReactionsCount) {
                    break;
                }
            }
            appendSelectedReactions(editable);
            setCheckedEnableReactionCell(SELECT_TYPE_ALL, paid, false);
        } else if (available instanceof TLGen_ChatReactions_chatReactionsSome reactionsSome) {
            SpannableStringBuilder editable = new SpannableStringBuilder();
            for (TLRPC.Reaction reaction : reactionsSome.reactions) {
                if (reaction instanceof TLRPC.TL_reactionEmoji) {
                    TLRPC.TL_reactionEmoji reactionEmoji = ((TLRPC.TL_reactionEmoji) reaction);
                    TLGen_AvailableReaction availableReaction = getMediaDataController().getReactionsMap().get(reactionEmoji.emoticon);
                    if (availableReaction == null || availableReaction.inactive) {
                        missingReactions.put(i + missingReactions.size(), reactionEmoji);
                        continue;
                    }
                    boolean known = false;
                    for (TLGen_AvailableReaction item : allAvailableReactions) {
                        if (item.activate_animation.id == availableReaction.activate_animation.id) {
                            known = true;
                            break;
                        }
                    }
                    if (!known) allAvailableReactions.add(availableReaction);
                    addReactionToEditText(availableReaction, selectedEmojisMap, selectedEmojisIds, editable, selectAnimatedEmojiDialog, editText.getFontMetricsInt());
                    i++;
                } else if (reaction instanceof TLRPC.TL_reactionCustomEmoji) {
                    addReactionToEditText((TLRPC.TL_reactionCustomEmoji) reaction, selectedEmojisMap, selectedEmojisIds, editable, selectAnimatedEmojiDialog, editText.getFontMetricsInt());
                    i++;
                }
                if (i >= maxReactionsCount) {
                    break;
                }
            }
            appendSelectedReactions(editable);
            setCheckedEnableReactionCell(initialized ? previousType : SELECT_TYPE_SOME, paid, false);
        } else if (paid) {
            setCheckedEnableReactionCell(SELECT_TYPE_NONE, true, false);
        } else {
            SpannableStringBuilder editable = new SpannableStringBuilder();
            for (TLGen_AvailableReaction availableReaction : allAvailableReactions) {
                addReactionToEditText(availableReaction, selectedEmojisMap, selectedEmojisIds, editable, selectAnimatedEmojiDialog, editText.getFontMetricsInt());
                i++;
                if (i >= maxReactionsCount) {
                    break;
                }
            }
            appendSelectedReactions(editable);
            setCheckedEnableReactionCell(SELECT_TYPE_NONE, paid, false);
        }

        enableReactionsCell.setTextAndCheck(LocaleController.getString(R.string.EnableReactions), selectedType != SELECT_TYPE_NONE || paid, false);
        if (paid) {
            bindStar(false);
        }
        editText.addReactionsSpan();
        if (!initialized) {
            initialized = true;
            initialSelectedEmojis.addAll(selectedEmojisIds);
            initialPaid = paid;
            initialSelectedType = selectedType;
        } else {
            updateReactionLimit(false);
        }
        fragmentView = rootLayout;
        return rootLayout;
    }

    @Override
    public void onThemeColorsChanged() {
        try {
            super.onThemeColorsChanged();
            if (enableReactionsCell != null && enableReactionsCell.getBackground() instanceof ColorDrawable) {
                enableReactionsCell.setBackgroundColor(Theme.getColor(enableReactionsCell.isChecked() ? Theme.key_windowBackgroundChecked : Theme.key_windowBackgroundUnchecked));
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private void appendSelectedReactions(SpannableStringBuilder text) {
        editText.setMaxLength(Math.max(maxReactionsCount, editText.length() + text.length()));
        editText.append(text);
    }

    private int selectionIndex(int cursor) {
        Editable editable = editText.getText();
        int index = 0;
        for (Long id : selectedEmojisIds) {
            int start = editable.getSpanStart(selectedEmojisMap.get(id));
            if (start >= 0 && start < cursor) index++;
        }
        return index;
    }

    private void initSelectAnimatedEmojiDialog() {
        if (selectAnimatedEmojiDialog != null) {
            return;
        }
        int accentColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        selectAnimatedEmojiDialog = new SelectAnimatedEmojiDialog(this, getContext(), false, null, SelectAnimatedEmojiDialog.TYPE_CHAT_REACTIONS, false, getResourceProvider(), 16, accentColor) {

            private boolean firstLayout = true;

            {
                setDrawBackground(false);
            }

            @Override
            protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                super.onLayout(changed, left, top, right, bottom);
                if (firstLayout && selectAnimatedEmojiDialog == this) {
                    firstLayout = false;
                    onShow(null);
                }
            }

            protected void onEmojiSelected(View view, Long documentId, TLRPC.Document document, TL_stars.TL_starGiftUnique gift, Integer until) {
                if (selectAnimatedEmojiDialog != this || isFinished) return;
                if (documentId != null && documentId == -1L) {
                    if (paidCheckCell != null) toggleStarsEnabled();
                    return;
                }
                finishStarRemoval();
                if (selectedEmojisMap.containsKey(documentId)) {
                    selectedEmojisIds.remove(documentId);
                    AnimatedEmojiSpan removedSpan = selectedEmojisMap.remove(documentId);
                    removedSpan.setRemoved(() -> {
                        SpannableStringBuilder spanned = new SpannableStringBuilder(editText.getText());
                        AnimatedEmojiSpan[] spans = spanned.getSpans(0, spanned.length(), AnimatedEmojiSpan.class);
                        for (AnimatedEmojiSpan span : spans) {
                            if (span == removedSpan) {
                                int selectionEnd = editText.getEditTextSelectionEnd();
                                int spanEnd = spanned.getSpanEnd(span);
                                int spanStart = spanned.getSpanStart(span);
                                editText.getText().delete(spanStart, spanEnd);
                                int spanDiff = spanEnd - spanStart;
                                editText.setSelection(spanEnd <= selectionEnd ? selectionEnd - spanDiff : selectionEnd);
                                break;
                            }
                        }
                    });
                    animateChangesInNextRows(removedSpan);
                    selectAnimatedEmojiDialog.setMultiSelected(documentId, true);
                    checkMaxCustomReactions(false);
                } else {
                    if (selectedEmojisMap.size() + missingReactions.size() - (selectedEmojisMap.containsKey(-1L) ? 1 : 0) >= maxReactionsCount) {
                        BulletinFactory.of(ChatCustomReactionsEditActivity.this).createErrorBulletin(formatPluralString("ReactionMaxCountError", maxReactionsCount)).show();
                        return;
                    }
                    try {
                        int selectionEnd = editText.getEditTextSelectionEnd();
                        SpannableString spannable = new SpannableString("b");
                        AnimatedEmojiSpan span = createAnimatedEmojiSpan(document, documentId, editText.getFontMetricsInt());
                        span.cacheType = AnimatedEmojiDrawable.getCacheTypeForEnterView();
                        span.setAdded();
                        int index = selectionIndex(selectionEnd);
                        spannable.setSpan(span, 0, spannable.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        editText.setMaxLength(Math.max(maxReactionsCount + (paid ? 1 : 0), editText.length() + spannable.length()));
                        editText.getText().insert(selectionEnd, spannable);
                        if (editText.getText().getSpanStart(span) < 0) return;
                        selectedEmojisIds.add(index, documentId);
                        selectedEmojisMap.put(documentId, span);
                        editText.setSelection(selectionEnd + spannable.length());
                        selectAnimatedEmojiDialog.setMultiSelected(documentId, true);
                        checkMaxCustomReactions(true);
                        animateChangesInNextRows(span);
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                }
            }
        };

        selectAnimatedEmojiDialog.setAnimationsEnabled(false);
        selectAnimatedEmojiDialog.setClipChildren(false);
        ThemeBind.backgroundColor(selectAnimatedEmojiDialog, Theme.key_windowBackgroundWhite);
        bottomDialogLayout.addView(selectAnimatedEmojiDialog, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        backSpaceButtonView = new BackSpaceButtonView(getContext(), getResourceProvider());
        final BackSpaceButtonView source = backSpaceButtonView;
        source.setOnBackspace(isFast -> {
            if (source != backSpaceButtonView || isFinished) return;
            if (deleteSelectedEmojis()) {
                return;
            }
            int selectionEnd = editText.getEditTextSelectionEnd();
            SpannableStringBuilder spanned = new SpannableStringBuilder(editText.getText());
            AnimatedEmojiSpan[] spans = spanned.getSpans(0, spanned.length(), AnimatedEmojiSpan.class);
            for (AnimatedEmojiSpan span : spans) {
                int removedSpanEnd = spanned.getSpanEnd(span);
                if (removedSpanEnd == selectionEnd) {
                    if (span == starSpan) {
                        if (paid) removeStar(!isFast);
                        else finishStarRemoval();
                        return;
                    }
                    selectedEmojisMap.remove(span.documentId);
                    selectedEmojisIds.remove(span.documentId);
                    selectAnimatedEmojiDialog.unselect(span.documentId);
                    if (isFast) {
                        editText.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL));
                        AndroidUtilities.cancelRunOnUIThread(checkAfterFastDeleteRunnable);
                        AndroidUtilities.runOnUIThread(checkAfterFastDeleteRunnable, 350);
                    } else {
                        span.setRemoved(() -> {
                            Editable editable = editText.getText();
                            int spanStart = editable.getSpanStart(span);
                            int spanEnd = editable.getSpanEnd(span);
                            int spanDiff = spanEnd - spanStart;
                            if (spanStart == -1 || spanEnd == -1) {
                                return;
                            }
                            editText.getText().delete(spanStart, spanEnd);
                            editText.setSelection(Math.min(selectionEnd - spanDiff, editText.getText().length()));
                        });
                        animateChangesInNextRows(span);
                        checkMaxCustomReactions(false);
                    }
                    break;
                }
            }
        });
        bottomDialogLayout.addView(backSpaceButtonView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM | Gravity.RIGHT, 0, 0, 8, 8));
        for (Long selectedEmojisId : selectedEmojisIds) {
            selectAnimatedEmojiDialog.setMultiSelected(selectedEmojisId, false);
        }
    }

    private void animateChangesInNextRows(AnimatedEmojiSpan actionSpan) {
        Editable editable = editText.getText();
        Layout layout = editText.getLayout();
        int start = editable.getSpanStart(actionSpan);
        if (layout == null || start < 0) return;
        int deleteLine = layout.getLineForOffset(start);
        int nextLine = deleteLine + 1;
        if (nextLine < layout.getLineCount()) {
            int newLineStart = layout.getLineStart(nextLine);
            AnimatedEmojiSpan[] spans = editable.getSpans(newLineStart, editable.length(), AnimatedEmojiSpan.class);
            for (AnimatedEmojiSpan span : spans) {
                span.setAnimateChanges();
            }
        }
    }

    private boolean deleteSelectedEmojis() {
        int selectionEnd = editText.getEditTextSelectionEnd();
        int selectionStart = editText.getEditTextSelectionStart();
        SpannableStringBuilder spanned = new SpannableStringBuilder(editText.getText());
        if (editText.hasSelection()) {
            int from = Math.min(selectionStart, selectionEnd), to = Math.max(selectionStart, selectionEnd);
            AnimatedEmojiSpan[] spans = spanned.getSpans(from, to, AnimatedEmojiSpan.class);
            boolean removePaid = false;
            for (AnimatedEmojiSpan span : spans) {
                if (span == starSpan) {
                    removePaid = true;
                    continue;
                }
                selectedEmojisMap.remove(span.documentId);
                selectedEmojisIds.remove(span.documentId);
                if (selectAnimatedEmojiDialog != null) selectAnimatedEmojiDialog.unselect(span.documentId);
            }
            editText.getText().delete(from, to);
            if (removePaid) removeStar(false);
            if (spans.length > (removePaid ? 1 : 0)) checkMaxCustomReactions(false);
            return true;
        }
        return false;
    }

    @Override
    public boolean canBeginSlide() {
        if (checkChangesBeforeExit(true)) {
            return false;
        }
        return super.canBeginSlide();
    }

    @Override
    public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        super.onTransitionAnimationEnd(isOpen, backward);
        if (isOpen && (selectedType != SELECT_TYPE_NONE || paid)) {
            fragmentView.setFocusableInTouchMode(true);
            fragmentView.requestFocus();
            editText.setFocusableInTouchMode(true);
        }
        if (isOpen) {
            allowShowEmojiKeyboard = true;
        }
        if (isOpen && !backward) {
            initSelectAnimatedEmojiDialog();
            AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.startAllHeavyOperations, 512), 200);
        }
    }

    private void setCheckedEnableReactionCell(int selectType, boolean paid, boolean animated) {
        if (selectedType == selectType && this.paid == paid) {
            return;
        }
        boolean enabling = selectedType == SELECT_TYPE_NONE && !this.paid;
        this.paid = paid;

        boolean checked = selectType == SELECT_TYPE_SOME || selectType == SELECT_TYPE_ALL || paid;
        enableReactionsCell.setChecked(checked);
        int clr = Theme.getColor(checked ? Theme.key_windowBackgroundChecked : Theme.key_windowBackgroundUnchecked);
        if (animated) {
            if (checked) {
                enableReactionsCell.setBackgroundColorAnimated(true, clr);
            } else {
                enableReactionsCell.setBackgroundColorAnimatedReverse(clr);
            }
        } else {
            ThemeBind.backgroundColor(enableReactionsCell, checked ? Theme.key_windowBackgroundChecked : Theme.key_windowBackgroundUnchecked);
        }

        this.selectedType = selectType;

        if (selectType == SELECT_TYPE_SOME || selectType == SELECT_TYPE_ALL || paid) {
            actionButtonContainer.setVisibility(View.VISIBLE);
            scrollView.adapter.update(animated);
            if (animated) {
                actionButtonContainer.animate().setListener(null).cancel();
                actionButtonContainer.animate().alpha(1f).setDuration(350).setInterpolator(CubicBezierInterpolator.DEFAULT).start();
                scrollView.post(() -> editText.setFocusableInTouchMode(true));
                if (enabling && selectedEmojisMap.isEmpty() && missingReactions.size() == 0) {
                    finishStarRemoval();
                    if (selectAnimatedEmojiDialog != null) selectAnimatedEmojiDialog.clearSelectedDocuments();
                    editText.setText("");
                    int i = 0;
                    SpannableStringBuilder editable = new SpannableStringBuilder();
                    for (TLGen_AvailableReaction availableReaction : allAvailableReactions) {
                        addReactionToEditText(availableReaction, selectedEmojisMap, selectedEmojisIds, editable, selectAnimatedEmojiDialog, editText.getFontMetricsInt());
                        i++;
                        if (i >= maxReactionsCount) {
                            break;
                        }
                    }
                    appendSelectedReactions(editable);
                    editText.addReactionsSpan();
                    if (selectAnimatedEmojiDialog != null) selectAnimatedEmojiDialog.notifyDataSetChanged();
                }
            }
        } else {
            if (animated) closeKeyboard();
            editText.setFocusableInTouchMode(false);
            scrollView.adapter.update(animated);
            boolean showSave = initialized && hasChanges();
            actionButtonContainer.animate().setListener(null).cancel();
            if (animated && !showSave) {
                final FrameLayout footer = actionButtonContainer;
                footer.animate().alpha(0f).setDuration(350).setInterpolator(CubicBezierInterpolator.DEFAULT)
                        .withEndAction(() -> footer.setVisibility(View.INVISIBLE)).start();
            } else {
                if (showSave) showSaveButton();
                else actionButtonContainer.setVisibility(View.INVISIBLE);
            }
        }
    }

    @Override
    public void onFragmentDestroy() {
        AndroidUtilities.cancelRunOnUIThread(restoreEmojiKeyboardFocus);
        finishEmojiKeyboardAnimation();
        if (starAnimator != null) starAnimator.end();
        super.onFragmentDestroy();
        AndroidUtilities.cancelRunOnUIThread(checkAfterFastDeleteRunnable);
        getNotificationCenter().removeObserver(this, NotificationCenter.reactionsDidLoad);
        getNotificationCenter().removeObserver(this, NotificationCenter.dialogDeleted);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (saving && !isEditorOwnerCurrent()) {
            ++saveGeneration;
            saving = false;
            if (actionButton != null) actionButton.setLoading(false);
        }
        AndroidUtilities.cancelRunOnUIThread(restoreEmojiKeyboardFocus);
        if (isPaused) {
            isPaused = false;
            editText.setFocusable(true);
            editText.setFocusableInTouchMode(true);
            if (emojiKeyboardVisible) {
                AndroidUtilities.runOnUIThread(restoreEmojiKeyboardFocus, 250);
            }
        }
    }

    @Override
    public void onPause() {
        isPaused = true;
        AndroidUtilities.cancelRunOnUIThread(restoreEmojiKeyboardFocus);
        editText.setFocusable(false);
        finishEmojiKeyboardAnimation();
        super.onPause();
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (emojiKeyboardVisible) {
            if (invoked) closeKeyboard();
            return false;
        }
        if (checkChangesBeforeExit(invoked)) {
            return false;
        }
        return super.onBackPressed(invoked);
    }

    private void showSaveButton() {
        actionButtonContainer.animate().setListener(null).cancel();
        actionButtonContainer.setAlpha(1f);
        actionButtonContainer.setVisibility(View.VISIBLE);
    }

    private boolean hasChanges() {
        return initialPaid != paid || currentReactionsCount != reactionsCount || initialSelectedType != selectedType
                || selectedType != SELECT_TYPE_NONE && !selectedEmojisIds.equals(initialSelectedEmojis);
    }

    private boolean checkChangesBeforeExit(boolean invoked) {
        if (!isEditorOwnerCurrent()) return false;
        if (saving) return true;
        if (!hasChanges()) return false;
        if (invoked) {
            AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), getResourceProvider());
            builder.setTitle(getString("UnsavedChanges", R.string.UnsavedChanges));
            String text = getString("ReactionApplyChangesDialog", R.string.ReactionApplyChangesDialog);
            builder.setMessage(text);
            builder.setPositiveButton(getString("ApplyTheme", R.string.ApplyTheme), (dialogInterface, i) -> {
                actionButton.performClick();
            });
            builder.setNegativeButton(getString(R.string.Discard), (dialogInterface, i) -> finishFragment());
            builder.show();
        }
        return true;
    }

    private void checkMaxCustomReactions(boolean withToast) {
        if (paid && missingReactions.size() == 0 && selectedEmojisMap.size() == 1 && selectedEmojisMap.containsKey(-1L)) {
            selectedType = SELECT_TYPE_NONE;
        } else if (selectedType == SELECT_TYPE_ALL || selectedType == SELECT_TYPE_NONE && paid) {
            selectedType = SELECT_TYPE_SOME;
        }
        updateReactionLimit(withToast);
    }

    private void updateReactionLimit(boolean withToast) {
        if (boostsStatus == null) return;
        selectedCustomReactions = selectedType == SELECT_TYPE_SOME ? grabReactions(true).size() : 0;
        if (boostsStatus.level < selectedCustomReactions) {
            if (withToast) {
                CharSequence text = replaceTags(formatPluralString("ReactionReachLvlForReactionShort", selectedCustomReactions, selectedCustomReactions));
                BulletinFactory.of(this)
                        .createSimpleBulletin(R.raw.chats_infotip, text)
                        .show();
            }
            actionButton.setLvlRequiredState(selectedCustomReactions);
        } else {
            actionButton.removeLvlRequiredState();
        }
    }

    private List<TLRPC.Reaction> reactionsForSave() {
        List<TLRPC.Reaction> reactions = grabReactions(false);
        if (selectedType == SELECT_TYPE_SOME) {
            for (int i = 0; i < missingReactions.size(); i++) {
                reactions.add(Math.min(missingReactions.keyAt(i), reactions.size()), missingReactions.valueAt(i));
            }
        }
        return reactions;
    }

    private List<TLRPC.Reaction> grabReactions(boolean onlyCustom) {
        List<TLRPC.Reaction> reactions = new ArrayList<>();
        List<TLRPC.Reaction> customReactions = new ArrayList<>();
        for (Long documentId : selectedEmojisIds) {
            if (documentId == -1) continue;

            boolean isReactionEmoji = false;
            for (TLGen_AvailableReaction availableReaction : allAvailableReactions) {
                if (documentId == availableReaction.activate_animation.id) {
                    TLRPC.TL_reactionEmoji emojiReaction = new TLRPC.TL_reactionEmoji();
                    emojiReaction.emoticon = availableReaction.reaction;
                    reactions.add(emojiReaction);
                    isReactionEmoji = true;
                    break;
                }
            }

            if (!isReactionEmoji) {
                TLRPC.TL_reactionCustomEmoji customEmoji = new TLRPC.TL_reactionCustomEmoji();
                customEmoji.document_id = documentId;
                reactions.add(customEmoji);
                customReactions.add(customEmoji);
            }
        }
        if (onlyCustom) {
            return customReactions;
        }
        return reactions;
    }

    private void showKeyboard() {
        if (!allowShowEmojiKeyboard) {
            return;
        }
        if (!emojiKeyboardVisible) {
            emojiKeyboardVisible = true;
            initSelectAnimatedEmojiDialog();
            animateEmojiKeyboard(1f);
        }
    }

    private boolean closeKeyboard() {
        if (emojiKeyboardVisible) {
            AndroidUtilities.cancelRunOnUIThread(restoreEmojiKeyboardFocus);
            emojiKeyboardVisible = false;
            if (fragmentView == null || !fragmentView.requestFocus()) {
                if (isClearFocusNotWorking()) {
                    scrollView.setFocusableInTouchMode(true);
                    scrollView.requestFocus();
                } else {
                    editText.clearFocus();
                }
            }
            animateEmojiKeyboard(0f);
            return true;
        }
        return false;
    }

    private void updateEmojiKeyboardPosition() {
        setEmojiKeyboardProgress(emojiKeyboardProgress);
    }
    private void animateEmojiKeyboard(float target) {
        if (keyboardTransitionAnimator != null) {
            keyboardTransitionAnimator.removeAllListeners();
            keyboardTransitionAnimator.cancel();
        }
        bottomDialogLayout.setVisibility(View.VISIBLE);
        bottomDialogLayout.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        updateEmojiKeyboardPosition();
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.stopAllHeavyOperations, 512);
        ValueAnimator animator = ValueAnimator.ofFloat(emojiKeyboardProgress, target);
        keyboardTransitionAnimator = animator;
        animator.setDuration(SharedConfig.animationsEnabled() ? Math.round(350 * Math.abs(target - emojiKeyboardProgress)) : 0);
        animator.setInterpolator(CubicBezierInterpolator.DEFAULT);
        animator.addUpdateListener(animation -> {
            emojiKeyboardProgress = (float) animation.getAnimatedValue();
            updateEmojiKeyboardPosition();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (keyboardTransitionAnimator != animation) return;
                keyboardTransitionAnimator = null;
                bottomDialogLayout.setLayerType(View.LAYER_TYPE_NONE, null);
                emojiKeyboardProgress = target;
                updateEmojiKeyboardPosition();
                if (target == 0f) {
                    bottomDialogLayout.setVisibility(View.INVISIBLE);
                    if (isClearFocusNotWorking()) scrollView.setFocusableInTouchMode(false);
                }
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.startAllHeavyOperations, 512);
            }
        });
        animator.start();
    }
    private void finishEmojiKeyboardAnimation() {
        if (keyboardTransitionAnimator == null) return;
        keyboardTransitionAnimator.removeAllListeners();
        keyboardTransitionAnimator.cancel();
        keyboardTransitionAnimator = null;
        bottomDialogLayout.setLayerType(View.LAYER_TYPE_NONE, null);
        emojiKeyboardProgress = emojiKeyboardVisible ? 1f : 0f;
        updateEmojiKeyboardPosition();
        if (!emojiKeyboardVisible) {
            bottomDialogLayout.setVisibility(View.INVISIBLE);
            if (isClearFocusNotWorking()) scrollView.setFocusableInTouchMode(false);
        }
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.startAllHeavyOperations, 512);
    }
    private boolean isClearFocusNotWorking() {
        return Build.MODEL.toLowerCase().startsWith("zte") && Build.VERSION.SDK_INT <= Build.VERSION_CODES.P;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Nullable
    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return scrollView;
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        bottomInset = bottom;
        updateActionButtonInsets();
        updateBottomInsets();
        updateListViewParams();
    }

    @Override
    protected void onViewCreated(View view) {
        super.onViewCreated(view);
        updateListViewParams();
    }

    private void updateListViewParams() {
        if (scrollView == null || bottomDialogLayout == null) return;
        int overscan = BaseFragmentSimpleGlass.getOverscan(mSystemInsets.top);
        int bottom = dp(13 + 48 + 13) + lerp(bottomInset, bottomDialogLayout.getMeasuredHeight(), emojiKeyboardProgress);
        AndroidUtilities.setViewLayoutMargins(scrollView, 0, -overscan, 0, bottom);
        scrollView.setPadding(0, mSystemInsets.top + ActionBar.getCurrentActionBarHeight() + overscan, 0, 0);
    }

    private void updateActionButtonInsets() {
        if (actionButtonContainer == null || actionButton == null) return;
        final float keyboardProgress = emojiKeyboardProgress;
        final int buttonBottomInset = Math.round(bottomInset * (1.0f - keyboardProgress));

        final ViewGroup.LayoutParams containerLayoutParams = actionButtonContainer.getLayoutParams();
        containerLayoutParams.height = dp(13 + 48 + 13) + buttonBottomInset;
        actionButtonContainer.setLayoutParams(containerLayoutParams);

        final FrameLayout.LayoutParams buttonLayoutParams =
                (FrameLayout.LayoutParams) actionButton.getLayoutParams();
        buttonLayoutParams.bottomMargin = dp(13) + buttonBottomInset;
        actionButton.setLayoutParams(buttonLayoutParams);
    }

    private void setEmojiKeyboardProgress(float progress) {
        final float keyboardProgress = MathUtils.clamp(progress, 0.0f, 1.0f);
        if (bottomDialogLayout != null && actionButtonContainer != null) {
            bottomDialogLayout.setTranslationY((1.0f - keyboardProgress) * bottomDialogLayout.getMeasuredHeight());
            actionButtonContainer.setTranslationY(-keyboardProgress * bottomDialogLayout.getMeasuredHeight());
        }
        updateActionButtonInsets();
        updateListViewParams();
    }

    private void updateBottomInsets() {
        if (bottomDialogLayout != null) {
            bottomInsetPaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourceProvider));
            bottomDialogLayout.setPadding(0, 0, 0, bottomInset);
            bottomDialogLayout.invalidate();
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.dialogDeleted) {
            long dialogId = (long) args[0];
            if (dialogId == -this.chatId) {
                if (parentLayout != null && parentLayout.getLastFragment() == this) {
                    finishFragment();
                } else {
                    removeSelfFromStack();
                }
            }
        }
    }

    private static final class PaidStarSpan extends AnimatedEmojiSpan {
        private final Drawable star;
        private final int radius = dp(12);
        private float left;
        private float centerY = -1f;

        PaidStarSpan(Context context) {
            super(-1, null);
            star = context.getDrawable(R.drawable.star_small_inner).mutate();
            star.setBounds(0, 0, dp(24), dp(24));
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            return super.getSize(paint, text, start, end, fm) + dp(5);
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint paint) {
            left = x;
            centerY = (top + bottom) / 2f;
        }

        void drawStar(Canvas canvas, int paddingLeft, float paddingTop) {
            if (extraScale <= 0f || centerY < 0f) return;
            int save = canvas.save();
            canvas.translate(paddingLeft + left, paddingTop + centerY - radius);
            canvas.scale(extraScale, extraScale, radius, radius);
            star.draw(canvas);
            canvas.restoreToCount(save);
        }
    }

    private PaidStarSpan starSpan;
    private ValueAnimator starAnimator;

    public void toggleStarsEnabled() {
        if (paidCheckCell == null) return;
        if (paid) {
            removeStar(true);
        } else {
            bindStar(true);
            setCheckedEnableReactionCell(selectedType, true, true);
        }
    }

    private void bindStar(boolean animated) {
        editText.setMaxLength(Math.max(maxReactionsCount + 1, editText.length() + 1));
        if (starSpan == null || editText.getText().getSpanStart(starSpan) < 0) {
            starSpan = new PaidStarSpan(editText.getContext());
            starSpan.cacheType = AnimatedEmojiDrawable.getCacheTypeForEnterView();
            starSpan.extraScale = animated ? 0f : 1f;
            SpannableString text = new SpannableString("b");
            text.setSpan(starSpan, 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            editText.getText().insert(0, text);
        }
        paidCheckCell.setChecked(true);
        selectedEmojisIds.add(0, -1L);
        selectedEmojisMap.put(-1L, starSpan);
        if (selectAnimatedEmojiDialog != null) selectAnimatedEmojiDialog.setMultiSelected(-1L, animated);
        if (animated) animateChangesInNextRows(starSpan);
        setStarVisible(true, animated);
        editText.updateAnimatedEmoji(true);
    }

    private void removeStar(boolean animated) {
        selectedEmojisIds.remove(-1L);
        selectedEmojisMap.remove(-1L);
        paidCheckCell.setChecked(false);
        if (selectAnimatedEmojiDialog != null) selectAnimatedEmojiDialog.unselect(-1L);
        if (animated) animateChangesInNextRows(starSpan);
        setStarVisible(false, animated);
        setCheckedEnableReactionCell(selectedType == SELECT_TYPE_NONE ? SELECT_TYPE_SOME : selectedType, false, true);
    }

    private void finishStarRemoval() {
        if (!paid && starAnimator != null) starAnimator.end();
    }

    private void setStarVisible(boolean visible, boolean animated) {
        if (starAnimator != null) {
            starAnimator.removeAllListeners();
            starAnimator.cancel();
            starAnimator = null;
        }
        final AnimatedEmojiSpan span = starSpan;
        final float target = visible ? 1f : 0f;
        if (!animated || span.extraScale == target || !editText.isShown()
                || !app.nimarkogram.messenger.ui.MessageMenuTelegramPlus.shouldAnimate()) {
            span.extraScale = target;
            if (!visible) deleteStarSpan();
            editText.invalidate();
            return;
        }
        starAnimator = ValueAnimator.ofFloat(span.extraScale, target);
        starAnimator.setDuration(130);
        starAnimator.setInterpolator(CubicBezierInterpolator.DEFAULT);
        starAnimator.addUpdateListener(a -> {
            span.extraScale = (float) a.getAnimatedValue();
            editText.invalidate();
        });
        starAnimator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                starAnimator = null;
                if (!visible) deleteStarSpan();
            }
        });
        starAnimator.start();
    }

    private void deleteStarSpan() {
        Editable editable = editText.getText();
        int start = editable.getSpanStart(starSpan), end = editable.getSpanEnd(starSpan);
        if (start >= 0 && end > start) editable.delete(start, end);
        starSpan = null;
        editText.setMaxLength(Math.max(maxReactionsCount, editable.length()));
        editText.updateAnimatedEmoji(true);
    }
}
