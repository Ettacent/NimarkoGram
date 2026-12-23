/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ColorDrawable;
import org.telegram.utils.glass.source.GlassSourceWrapped;
import org.telegram.utils.glass.source.GlassSourceBitmap;
import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;
import android.view.View;
import android.view.Gravity;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow.ActionBarPopupWindowLayout;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ChatScrimPopupContainerLayout;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.TranslateController;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.RestrictedLanguagesSelectActivity;
import org.telegram.ui.Components.TranslateAlert2;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.source.GlassSourceColor;

import java.util.Objects;
import java.util.ArrayList;
import java.util.List;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.MessageMenuInjector;
import app.nimarkogram.messenger.ui.MessageMenuCompactView;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;
import app.nimarkogram.messenger.ui.MessageMenuTweaks;

public final class MessageMenuPreview extends SettingsPreview {

    private final MenuRowMotion rowMotion = new MenuRowMotion(this);
    private float fromStyle;
    private boolean hold;
    private boolean pendingReturn;
    private boolean pendingMotion;
    private final Theme.ResourcesProvider colors;
    private final int account;
    private boolean translate;
    private ActionBarPopupWindowLayout popupContent;
    private final GlassSourceWrapped backdrop = new GlassSourceWrapped();
    private Drawable previewWallpaper;
    private boolean blurEnabled;
    private GlassSourceBitmap menuWallpaper;
    private ChatScrimPopupContainerLayout menu;
    private boolean modern;
    private boolean compact;
    private boolean reply;
    private boolean forward;
    private boolean anonymous;
    private boolean seconds;
    private boolean pencil;
    private boolean saved;
    private boolean details;
    private boolean json;
    private boolean pendingRefresh;
    private int palette;
    private List<Integer> order;

    public MessageMenuPreview(Context context, BaseFragment owner) {
        this(context, owner, false);
    }

    public MessageMenuPreview(Context context, BaseFragment owner, boolean editor) {
        super(context, owner, owner.getParentLayout(), editor ? new PreviewMessageCell[0] : new PreviewMessageCell[]{
                new PreviewMessageCell(context, owner.getCurrentAccount(), owner.getResourceProvider()),
                new PreviewMessageCell(context, owner.getCurrentAccount(), owner.getResourceProvider())});
        colors = owner.getResourceProvider();
        account = owner.getCurrentAccount();
        setClipToPadding(false);
        setPadding(dp(6), dp(6), dp(6), dp(4));
        if (editor) {
            setPadding(dp(6), dp(3), dp(6), dp(3));
            return;
        }
        int hour = PreviewMessageCell.evening();
        bind(0, PreviewMessageCell.text(3, hour + 44 * 60 + 12, false, getString(R.string.NM_CP_Answer)));
        bind(1, PreviewMessageCell.text(4, hour + 45 * 60 + 26, true, getString(R.string.NM_CP_Early)));
        refresh(false);
    }

    private void bind(int index, TLRPC.TL_message message) {
        message.unread = true;
        ((PreviewMessageCell) getCells()[index]).bind(account, message, false);
    }

    public static final class Actions {
        private final ArrayList<CharSequence> labels = new ArrayList<>();
        private final ArrayList<Integer> options = new ArrayList<>();
        private final ArrayList<Integer> icons = new ArrayList<>();

        public void add(int option, int text, int icon) {
            labels.add(getString(text));
            options.add(option);
            icons.add(icon);
        }

        public void prepend(int option, int text, int icon) {
            labels.add(0, getString(text));
            options.add(0, option);
            icons.add(0, icon);
        }

        public void addCopyPhoto() {
            MessageMenuInjector.injectCopyPhoto(labels, options, icons);
        }

        public void addDetailsAndApplyPreferences() {
            MessageMenuInjector.injectJSON(labels, options, icons);
            MessageMenuInjector.injectDetails(labels, options, icons);
            MessageMenuTweaks.filterMenuItems(labels, options, icons);
        }

        private boolean same(Actions other) {
            return other != null && options.equals(other.options) && labels.equals(other.labels) && icons.equals(other.icons);
        }

    }

    private Actions editing;
    private boolean reordering;
    private int requestedOption = -1;
    private int focusedIndex;
    private boolean actionsChanged;
    private List<Integer> draftOrder;
    private int dragHeight;
    private int editorHeight;
    private int windowRows;
    private boolean windowPanel;

    public void showActions(Actions all, int focus, boolean animate) {
        showActions(all, focus, animate, AppConfig.messageMenuOrder);
    }

    public void showActions(Actions all, int focus, boolean animate, List<Integer> order) {
        int position = all.options.indexOf(focus);
        if (position < 0 && editing != null) position = editing.options.indexOf(focus);
        int nextIndex = Math.max(0, Math.min(position, all.options.size() - 1));
        boolean orderChanged = reordering ? (draftOrder == null) != (order == null) : !Objects.equals(draftOrder, order);
        actionsChanged = actionsChanged || !all.same(editing) || focusedIndex != nextIndex || orderChanged;
        requestedOption = focus;
        focusedIndex = nextIndex;
        draftOrder = order == null ? null : new ArrayList<>(order);
        editing = all;
        refresh(animate);
    }

    private final Runnable finishReorder = () -> reordering = false;

    void setReordering(boolean value) {
        removeCallbacks(finishReorder);
        if (value) {
            reordering = true;
        } else if (reordering) {
            postOnAnimation(finishReorder);
        }
    }

    void setDragViewport(int height) {
        if (dragHeight == height) return;
        dragHeight = height;
        requestLayout();
        if (height == 0 && editing != null && isAttachedToWindow() && windowRows != rowLimit(windowPanel)) {
            actionsChanged = true;
            pendingMotion = true;
            scheduleRefresh();
        }
    }

    void setEditorHeight(int height) {
        if (editing == null || height == editorHeight) return;
        boolean initial = editorHeight == 0;
        editorHeight = height;
        if (menu == null || windowRows == rowLimit(windowPanel)) return;
        if (initial) {
            actionsChanged = true;
            refresh(false);
        } else {
            scheduleRefresh();
        }
    }

    private int rowLimit(boolean hasPanel) {
        int height = editorHeight > 0 ? editorHeight : dp(240);
        int limit = Math.max(1, Math.min(hasPanel ? 3 : 4, (height - dp(22) - (hasPanel ? dp(76) : 0)) / dp(modern ? 50 : 48)));
        if (dragHeight > 0) {
            int fixed = dp(22) + (hasPanel ? dp(76) : 0) - (modern ? dp(6) : 0);
            limit = Math.min(limit, Math.max(1, (dragHeight - fixed) / dp(modern ? 50 : 48)));
        }
        return limit;
    }

    private void showWindow(ActionBarMenuSubItem[] rows, MessageMenuCompactView panel) {
        windowPanel = panel != null && panel.getVisibility() == VISIBLE;
        int limit = rowLimit(windowPanel);
        windowRows = limit;
        int position = 0, count = 0;
        int copy = -1;
        int focus = focusedIndex < editing.options.size() ? editing.options.get(focusedIndex) : 0;
        boolean photo = focus == MessageMenuInjector.OPTION_COPY_PHOTO || focus == MessageMenuInjector.OPTION_COPY_PHOTO_AS_STICKER;
        for (int i = 0; i < rows.length; i++) {
            if (windowPanel && panel.containsSource(rows[i])) continue;
            if (photo && editing.options.get(i) == ChatActivity.OPTION_COPY) copy = count;
            if (i < focusedIndex) position++;
            count++;
        }
        int start = Math.max(0, Math.min(count - limit, position - (limit - 1) / 2));
        int extra = -1;
        if (copy >= 0 && limit > 1 && (copy < start || copy >= start + limit)) {
            if (Math.abs(copy - position) < limit) {
                start = copy < start ? copy : copy - limit + 1;
            } else {
                extra = copy;
                --limit;
                start = Math.max(0, Math.min(count - limit, position - (limit - 1) / 2));
            }
        }
        int index = 0;
        for (ActionBarMenuSubItem row : rows) {
            if (windowPanel && panel.containsSource(row)) continue;
            row.setVisibility(index == extra || index >= start && index < start + limit ? VISIBLE : GONE);
            index++;
        }
    }

    private boolean canTranslateSample() {
        if (getCells().length == 0) return false;
        LocaleController locales = LocaleController.getInstance();
        if (locales.getCurrentLocale() == null || locales.getCurrentLocaleInfo() == null) return false;
        String source = TranslateController.currentLanguage();
        if (android.text.TextUtils.isEmpty(source)
                || source.equals(locales.getCurrentLocale().getLanguage()) && source.equals(TranslateAlert2.getToLanguage())) return false;
        TranslateController controller = fragment.getMessagesController().getTranslateController();
        return controller != null && controller.isContextTranslateEnabled()
                && !RestrictedLanguagesSelectActivity.getRestrictedLanguages().contains(source)
                && !android.text.TextUtils.isEmpty(getCells()[1].getMessageObject().getMessageTextToTranslate(null, null));
    }

    private Actions messageActions() {
        Actions actions = new Actions();
        actions.add(ChatActivity.OPTION_REPLY, R.string.Reply, R.drawable.menu_reply);
        actions.add(ChatActivity.OPTION_COPY, R.string.Copy, R.drawable.msg_copy);
        actions.add(ChatActivity.OPTION_FORWARD, R.string.Forward, R.drawable.msg_forward);
        if (anonymous) {
            actions.add(MessageMenuInjector.OPTION_FORWARD_WO_AUTHOR, R.string.NM_MI_ForwardWoAuthorship, R.drawable.msg_forward);
        }
        MessageMenuInjector.injectSaveMessage(getCells()[1].getMessageObject(), ChatActivity.MODE_DEFAULT,
                false, null, actions.labels, actions.options, actions.icons);
        actions.add(ChatActivity.OPTION_PIN, R.string.PinMessage, R.drawable.msg_pin);
        if (translate) actions.add(ChatActivity.OPTION_TRANSLATE, R.string.TranslateMessage, R.drawable.msg_translate);
        actions.add(ChatActivity.OPTION_EDIT, R.string.Edit, R.drawable.msg_edit);
        actions.add(ChatActivity.OPTION_DELETE, R.string.Delete, R.drawable.msg_delete);
        actions.add(MessageMenuInjector.OPTION_CREATE_QUOTE, R.string.NM_QC_Create, R.drawable.ng_create_quote);
        actions.addDetailsAndApplyPreferences();
        return actions;
    }

    @Override protected void onPreviewBackgroundChanged(Drawable wallpaper) {
        previewWallpaper = wallpaper;
        updateBackdrop(wallpaper);
        if (popupContent != null) popupContent.invalidate();
    }

    private void updateBackdrop(Drawable wallpaper) {
        menuWallpaper = null;
        if (blurEnabled && wallpaper instanceof MotionBackgroundDrawable motion && motion.getBitmap() != null
                && !motion.getBitmap().isRecycled()) {
            menuWallpaper = new GlassSourceBitmap();
            menuWallpaper.setBitmap(motion.getBitmap());
            if (getWidth() > 0 && getHeight() > 0) menuWallpaper.setParentSize(getWidth(), getHeight(), 0);
            backdrop.setSource(menuWallpaper);
        } else {
            GlassSourceColor color = new GlassSourceColor();
            color.setColor(wallpaper instanceof ColorDrawable solid ? solid.getColor()
                    : Theme.getColor(Theme.key_chat_wallpaper, colors));
            backdrop.setSource(color);
        }
    }

    private ChatScrimPopupContainerLayout createMenu() {
        Context context = getContext();
        Actions actions = editing != null ? editing : messageActions();
        ActionBarPopupWindowLayout popup = new ActionBarPopupWindowLayout(context, R.drawable.popup_fixed_alert4, colors, 0);
        popup.setMinimumWidth(dp(200));
        popup.setFitItems(true);
        boolean blur = modern && SharedConfig.getDevicePerformanceClass() != SharedConfig.PERFORMANCE_CLASS_LOW
                && BlurredBackgroundProviderImpl.checkBlurEnabled(account, colors);
        blurEnabled = blur;
        updateBackdrop(previewWallpaper != null ? previewWallpaper
                : SharedConfig.compactMode ? null : Theme.getCachedWallpaperNonBlocking());
        BlurredBackgroundDrawable background = new BlurredBackgroundDrawable(backdrop)
                .setColorProvider(modern ? BlurredBackgroundProviderImpl.modernMessageMenuBackground(colors, blur)
                        : BlurredBackgroundProviderImpl.opaqueMessageMenuBackground(colors))
                .setRadius(dp(modern ? MessageMenuTelegramPlus.CORNER_RADIUS_DP : 12))
                .setPadding(dp(MessageMenuTelegramPlus.BACKGROUND_PADDING_DP)).setHasPadding(true);
        if (modern) {
            background.setThickness(dp(6));
            background.setIntensity(.86f);
        }
        popup.setPopupBackgroundDrawable(background);
        rowMotion.setFocusedOption(requestedOption);
        int count = actions.options.size();
        ActionBarMenuSubItem[] rows = new ActionBarMenuSubItem[count];
        for (int i = 0; i < count; i++) {
            ActionBarMenuSubItem row = new ActionBarMenuSubItem(context, i == 0, i == count - 1, colors);
            row.setMinimumWidth(dp(200));
            row.setTextAndIcon(actions.labels.get(i), actions.icons.get(i));
            rowMotion.register(actions.options.get(i), row);
            popup.addView(row);
            rows[i] = row;
        }
        MessageMenuCompactView.install(popup, compact, rows, actions.options, colors, availableWidth(),
                editing == null ? AppConfig.messageMenuOrder : draftOrder);
        if (editing != null) {
            MessageMenuCompactView panel = null;
            for (int i = 0; i < popup.getItemsCount(); i++) {
                if (popup.getItemAt(i) instanceof MessageMenuCompactView candidate) {
                    panel = candidate;
                    break;
                }
            }
            showWindow(rows, panel);
            if (panel != null) {
                final MessageMenuCompactView quickPanel = panel;
                panel.setPreviewRowsChanged(() -> showWindow(rows, quickPanel));
            }
        }
        if (modern) MessageMenuTelegramPlus.apply(popup, rows, actions.options, colors);
        if (editing != null) {
            int width = Math.min(dp(304), availableWidth() - dp(16));
            if (width > 0) {
                popup.setMinimumWidth(width);
                for (ActionBarMenuSubItem row : rows) row.setMinimumWidth(width);
            }
        }
        popupContent = popup;
        rowMotion.setPopup(popup, modern);
        ChatScrimPopupContainerLayout box = new ChatScrimPopupContainerLayout(context);
        box.addView(popup, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT));
        box.setPopupWindowLayout(popup);
        box.setDynamicHeight(true);
        return box;
    }

    private int availableWidth() {
        int hostWidth = getWidth() == 0 ? AndroidUtilities.displaySize.x - dp(24) : getWidth();
        return Math.max(0, hostWidth - getPaddingLeft() - getPaddingRight());
    }

    private int currentPalette() {
        int key = Theme.getColor(Theme.key_actionBarDefaultSubmenuBackground, colors);
        key = 31 * key + Theme.getColor(Theme.key_actionBarDefaultSubmenuItem, colors);
        key = 31 * key + Theme.getColor(Theme.key_actionBarDefaultSubmenuItemIcon, colors);
        key = 31 * key + Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, colors);
        key = 31 * key + Theme.getColor(Theme.key_text_RedRegular, colors);
        return 31 * key + Theme.getColor(Theme.key_chat_wallpaper, colors);
    }

    private boolean hasMenuBounds() {
        return menu != null && menu.getWidth() > 0 && menu.getHeight() > 0;
    }

    public void refresh(boolean animated) {
        if (animated && menu != null && !hasMenuBounds() && transitioning()) {
            pendingMotion = true;
            scheduleRefresh();
            return;
        }
        boolean nextTranslate = canTranslateSample();
        int nextPalette = currentPalette();
        boolean timeChanged = seconds != AppConfig.showSeconds || pencil != AppConfig.showPencilIcon;
        if (!actionsChanged && menu != null && !timeChanged && modern == AppConfig.telegramPlusMessageMenu
                && compact == AppConfig.msgMenuItemsCompactView && reply == AppConfig.showReply
                && forward == AppConfig.showForward && anonymous == AppConfig.showForwardWoAuthorship
                && saved == AppConfig.showSaveMessage && json == AppConfig.showJSON && details == AppConfig.showDetails
                && translate == nextTranslate
                && palette == nextPalette
                && (editing != null || Objects.equals(order, AppConfig.messageMenuOrder))) return;
        translate = nextTranslate;
        actionsChanged = false;
        fromStyle = styleProgress();
        boolean animate = animated && hasMenuBounds() && canTransition();
        if (animate) {
            rowMotion.capture(popupContent, reordering);
        } else {
            finishTransition();
            rowMotion.finish();
        }
        rowMotion.resetItems();
        modern = AppConfig.telegramPlusMessageMenu;
        compact = AppConfig.msgMenuItemsCompactView;
        reply = AppConfig.showReply;
        forward = AppConfig.showForward;
        anonymous = AppConfig.showForwardWoAuthorship;
        saved = AppConfig.showSaveMessage;
        json = AppConfig.showJSON;
        details = AppConfig.showDetails;
        palette = nextPalette;
        order = AppConfig.messageMenuOrder == null ? null : new ArrayList<>(AppConfig.messageMenuOrder);
        seconds = AppConfig.showSeconds;
        pencil = AppConfig.showPencilIcon;
        if (editing == null && menu != null && timeChanged) {
            ((PreviewMessageCell) getCells()[0]).refresh();
            ((PreviewMessageCell) getCells()[1]).refresh();
        }
        if (menu != null) removeView(menu);
        menu = createMenu();
        LayoutParams params = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT,
                editing != null ? Gravity.CENTER_HORIZONTAL : Gravity.RIGHT);
        if (!compact && editing == null) params.rightMargin = dp(11);
        addView(menu, params);
        if (animate) startLiveTransition();
        if (!transitioning()) rowMotion.finish();
    }

    public void holdForNavigation(boolean value) {
        hold = value;
        pendingMotion = false;
        pendingReturn = false;
        removeCallbacks(reconcile);
        pendingRefresh = false;
    }

    public boolean hasPendingReturn() { return pendingReturn; }

    public void animateReturn() {
        hold = false;
        pendingReturn = true;
        scheduleRefresh();
    }

    private final Runnable reconcile = () -> {
        pendingRefresh = false;
        if (!isAttachedToWindow() || hold) return;
        if (pendingReturn && (fragment.isPaused() || !fragment.isLastFragment())) return;
        if (Theme.isAnimatingColor()) {
            scheduleRefresh();
            return;
        }
        if (editing != null && windowRows != rowLimit(windowPanel)) actionsChanged = true;
        if (pendingReturn && menu != null && (!hasMenuBounds() || getWidth() == 0 || getHeight() == 0)) {
            requestLayout();
            return;
        }
        boolean animate = (pendingMotion || pendingReturn) && palette == currentPalette() && hasMenuBounds();
        pendingMotion = false;
        pendingReturn = false;
        refresh(animate);
    };

    private void scheduleRefresh() {
        if (hold || pendingRefresh || !isAttachedToWindow()) return;
        pendingRefresh = true;
        postOnAnimation(reconcile);
    }

    @Override public void updateColors() {
        super.updateColors();
        if (pendingReturn || palette != currentPalette() || Theme.isAnimatingColor()) scheduleRefresh();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!hold) scheduleRefresh();
    }

    @Override protected void onDetachedFromWindow() {
        if (dragHeight != 0) {
            dragHeight = 0;
            actionsChanged = true;
        }
        removeCallbacks(reconcile);
        removeCallbacks(finishReorder);
        reordering = false;
        pendingRefresh = false;
        rowMotion.finish();
        super.onDetachedFromWindow();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, heightSpec);
        if (dragHeight > 0) setMeasuredDimension(getMeasuredWidth(), resolveSize(dragHeight, heightSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (editing == null && compact && menu != null && getWidth() - menu.getWidth() < dp(36)) {
            int offset = (getWidth() - menu.getWidth()) / 2 - menu.getLeft();
            if (offset != 0) menu.offsetLeftAndRight(offset);
        }
        if (menuWallpaper != null) menuWallpaper.setParentSize(getWidth(), getHeight(), 0);
        if (popupContent != null && popupContent.getBackgroundDrawable() instanceof BlurredBackgroundDrawable material) {
            material.setSourceOffset(menu.getLeft() + popupContent.getLeft(), menu.getTop() + popupContent.getTop());
        }
        if (pendingReturn && hasMenuBounds()) scheduleRefresh();
        if (transitioning()) rowMotion.layout(popupContent);
        else rowMotion.finish();
    }

    private float styleProgress() {
        float target = modern ? 1f : 0f;
        return transitioning() ? AndroidUtilities.lerp(fromStyle, target, fade.getProgress()) : target;
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        if (!transitioning()) rowMotion.finish();
        long time = getDrawingTime();
        float style = styleProgress();
        if (editing == null) super.drawChild(canvas, getCells()[0], time);
        canvas.drawColor(Math.round(51f * (1f - style)) << 24);
        if (editing == null) super.drawChild(canvas, getCells()[1], time);
        canvas.drawColor(Math.round(36f * style) << 24);
        super.dispatchDraw(canvas);
    }

    @Override
    protected void drawContents(Canvas canvas) {
        if (transitioning()) {
            rowMotion.draw(canvas, fade.getProgress(), styleProgress());
        } else if (menu != null) {
            super.drawChild(canvas, menu, getDrawingTime());
        }
    }
}
