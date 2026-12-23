/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.Components.chat.ChatInputViewsContainer.INPUT_BUBBLE_BOTTOM;
import static org.telegram.ui.Components.chat.ChatInputViewsContainer.SEPARATED_COMPOSER_SIDE_SIZE;

import android.app.Activity;
import android.content.Context;
import android.view.Gravity;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BackDrawable;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.Components.chat.WallpaperBitmapProvider;
import org.telegram.ui.Components.ChatAvatarContainer;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.chat.ChatInputViewsContainer;
import org.telegram.ui.Components.inset.WindowInsetsStateHolder;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.source.GlassSourceWrapped;

import app.nimarkogram.messenger.AppConfig;

public final class ChatAppearancePreview extends SettingsPreview {
    private final GlassSourceWrapped source = new GlassSourceWrapped();
    private final WallpaperBitmapProvider wallpaper = new WallpaperBitmapProvider();
    private final Theme.ResourcesProvider colors;
    private final ChatActionCell date;
    private final Header header;
    private final Composer composer;
    private final int timestamp;
    private boolean seconds;

    public ChatAppearancePreview(Context context, BaseFragment owner) {
        super(context, owner, owner.getParentLayout(), rows(context, owner));
        colors = owner.getResourceProvider();
        onPreviewBackgroundChanged(Theme.getCachedWallpaperNonBlocking());
        setClipChildren(false);
        setClipToPadding(false);
        timestamp = PreviewMessageCell.evening();
        header = new Header(context, owner);
        addView(header, 0, LayoutHelper.createLinear(-1, -2));
        date = new ChatActionCell(context, false, colors, false);
        addView(date, 1, LayoutHelper.createLinear(-1, -2, 0, 5, 0, 2));
        composer = new Composer(context);
        addView(composer, LayoutHelper.createLinear(-1, SEPARATED_COMPOSER_SIDE_SIZE + INPUT_BUBBLE_BOTTOM + 6));
        seconds = AppConfig.showSeconds;
        updateColors();
        refresh(false);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int top = Math.max(dp(2), dp(30) - ActionBar.getCurrentActionBarHeight() / 2);
        if (getPaddingTop() != top) setPadding(0, top, 0, 0);
        super.onMeasure(widthSpec, heightSpec);
    }

    private static ChatMessageCell[] rows(Context context, BaseFragment owner) {
        int account = owner.getCurrentAccount();
        int ts = PreviewMessageCell.evening();
        PreviewMessageCell question = new PreviewMessageCell(context, account, owner.getResourceProvider());
        question.bind(account, PreviewMessageCell.text(1, ts + 43 * 60, false, getString(R.string.NM_CP_Question)), false);
        PreviewMessageCell answer = new PreviewMessageCell(context, account, owner.getResourceProvider());
        answer.bind(account, PreviewMessageCell.text(2, ts + 44 * 60, true, getString(R.string.NM_CP_Answer)), false);
        return new ChatMessageCell[]{question, answer};
    }

    @Override protected void onPreviewBackgroundChanged(android.graphics.drawable.Drawable background) {
        if (source != null && background != null) {
            source.setSource(wallpaper.updateSourceFromBackgroundViewDrawable(background));
        }
    }

    public void refreshIcons() {
        finishTransition();
        header.setBackButtonDrawable(new BackDrawable(false));
        header.options.setIcon(R.drawable.ic_ab_other);
        header.refresh();
        if (composer.field != null) composer.field.refreshSettingsIcons();
        invalidate();
    }

    public void beforeChange() {
        prepareTransition();
    }

    public void refresh(boolean animated) {
        boolean motion = animated && canTransition();
        if (!motion) finishTransition();
        date.setCustomText(LocaleController.formatDateChatWeekday(timestamp));
        header.refresh();
        composer.refresh();
        updateWallpaper(motion);
        if (seconds != AppConfig.showSeconds) {
            seconds = AppConfig.showSeconds;
            for (ChatMessageCell cell : getCells()) ((PreviewMessageCell) cell).refresh();
        }
        if (motion) startTransition();
        requestLayout();
        invalidate();
    }

    @Override public void updateColors() {
        super.updateColors();
        if (header == null) return;
        header.applyPalette();
        composer.updateColors();
    }

    private final class Header extends ActionBar {
        private final ChatAvatarContainer identity;
        private final ActionBarMenuItem options;

        Header(Context context, BaseFragment owner) {
            super(context, owner.getResourceProvider());
            setOccupyStatusBar(false);
            setClipToPadding(false);
            setClipChildren(false);
            setCastShadows(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            setBackButtonDrawable(new BackDrawable(false));
            options = createMenu().addItem(1, R.drawable.ic_ab_other);
            identity = new ChatAvatarContainer(context, owner, false, owner.getResourceProvider()) {
                private final android.graphics.RectF button = new android.graphics.RectF();

                @Override public void syncCenteredAvatarAnchor() {
                    super.syncCenteredAvatarAnchor();
                    if (avatarImageView == null || button == null) return;
                    if (isCenterChatTitleEnabled() && options.getWidth() > 0
                            && Header.this.getMenuItemGlassRect(options, button)) {
                        avatarImageView.setX(button.centerX() - getX() - avatarImageView.getWidth() / 2f);
                        avatarImageView.setY(button.centerY() - getY() - avatarImageView.getHeight() / 2f);
                    } else {
                        avatarImageView.setTranslationY(0);
                    }
                }

                @Override protected boolean resolveCenterChatTitle() {
                    return AppConfig.centerChatTitle;
                }

                @Override protected View centeredAvatarAnchor() {
                    return options;
                }
            };
            identity.setOccupyStatusBar(false);
            identity.setGlassMode();
            identity.setClipChildren(false);
            identity.allowDrawStories = false;
            identity.avatarImageView.setImageResource(R.drawable.nm_preview_miku);
            identity.setTitle(getString(R.string.NM_PV_ChatName));
            addView(identity, 0, LayoutHelper.createFrame(-2, -1, Gravity.TOP | Gravity.LEFT, 52, 0, 52, 0));
            setupGlass(new BlurredBackgroundDrawableViewFactory(source),
                    BlurredBackgroundProviderImpl.topPanelChatActivity(owner.getCurrentAccount(), owner.getResourceProvider()), false);
            identity.setActionBar(this);
        }

        void refresh() {
            options.setAlpha(AppConfig.centerChatTitle ? 0f : 1f);
            backButtonImageView.checkUnreadView(3);
            identity.setSubtitle(getString(R.string.Online), true);
            identity.requestLayout();
            requestLayout();
            invalidate();
        }

        void applyPalette() {
            ThemeBind.actionBarItemsColor(this, Theme.key_actionBarDefaultIcon, colors, false);
            identity.updateColors();
        }
    }

    private final class Composer extends ChatInputViewsContainer {
        private final ChatActivityEnterView field;

        Composer(Context context) {
            super(context);
            setWindowInsetsProvider(new WindowInsetsStateHolder(this::invalidate));
            BlurredBackgroundDrawableViewFactory factory = new BlurredBackgroundDrawableViewFactory(source);
            var panel = ChatActivity.inputPanelColors(fragment.getCurrentAccount(), colors);
            setInputIslandBubbleDrawable(factory.create(this, panel));
            setSeparatedComposerDrawables(factory.create(this, panel), factory.create(this, panel));
            setUnderKeyboardBackgroundDrawable(factory.create(this, panel));

            Activity activity = fragment.getParentActivity();
            if (activity == null) activity = AndroidUtilities.findActivity(context);
            if (activity == null) {
                field = null;
                setVisibility(GONE);
                return;
            }
            field = ChatActivityEnterView.forSettings(activity, colors, this);
            field.setViewParentForEmoji(getInAppKeyboardBubbleContainer());
            getInputIslandBubbleContainer().setClipChildren(false);
            getInputIslandBubbleContainer().addView(field,
                    LayoutHelper.createFrame(-1, -2, Gravity.LEFT | Gravity.BOTTOM, 7, 0, 7, 0));
            refresh();
        }

        void refresh() {
            if (field == null) return;
            field.setSeparatedComposerLayout(AppConfig.iosStyleComposer);
            setSeparatedComposerLeadingAnchor(field.getSeparatedComposerLeadingAnchor());
            setSeparatedComposerTrailingAnchor(field.getSeparatedComposerTrailingAnchor());
            setInputBubbleHeight(Math.max(dp(SEPARATED_COMPOSER_SIDE_SIZE), field.getIslandTotalHeight(false)));
            setSeparatedComposerProgress(field.isSeparatedComposerLayout() ? 1f : 0f);
            requestLayout();
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            super.onMeasure(widthSpec, heightSpec);
            if (field == null) return;
            int content = Math.max(dp(SEPARATED_COMPOSER_SIDE_SIZE), Math.round(field.getIslandTotalHeight(false)));
            int required = content + dp(INPUT_BUBBLE_BOTTOM + 6);
            if (getMeasuredHeight() < required) {
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(required, MeasureSpec.EXACTLY));
            }
        }

        @Override public void updateColors() {
            super.updateColors();
            if (field != null) field.updateColors();
        }
    }
}
