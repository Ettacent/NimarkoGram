/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins.ui.components;


import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.style.StrikethroughSpan;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.view.OneShotPreDrawListener;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CheckBox2;
import org.telegram.ui.Components.EffectsTextView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RLottieImageView;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;
import org.telegram.ui.Stories.recorder.HintView2;

import java.io.File;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import app.nimarkogram.messenger.plugins.Plugin;
import app.nimarkogram.messenger.plugins.PluginsController;
import app.nimarkogram.messenger.plugins.review.PluginReviewSource;
import app.nimarkogram.messenger.plugins.review.PluginUpdateReview;
import app.nimarkogram.messenger.plugins.review.PluginUpdateReviewView;
import app.nimarkogram.messenger.plugins.ui.PluginUiDiskExecutor;
import app.nimarkogram.messenger.plugins.ui.PluginUiRegistry;
import app.nimarkogram.messenger.plugins.ui.PluginsActivity;
import app.nimarkogram.messenger.plugins.ui.components.VerticalImageSpan;
import app.nimarkogram.messenger.utils.chats.ChatUtils;
import app.nimarkogram.messenger.utils.text.LocaleUtils;

public class InstallPluginBottomSheet extends BottomSheet {

    public interface HostInstallAuthority {
        boolean transfer(Utilities.Callback<String> callback);
        void revoke();
    }

    private enum InstallTransferState {
        UNBOUND,
        BOUND,
        TRANSFERRING,
        QUEUED,
        REVOKED
    }

    private static final long EXTERNAL_VIEW_SOURCE_GRACE_MS = 60_000L;
    private HintView2 currentHint;
    private boolean enableAfterInstallation = false;
    private FrameLayout container;
    private ButtonWithCounterView installBtn;
    private volatile boolean installing = false;
    private final BaseFragment hostFragment;
    private final View hostFragmentView;
    private final String pickerImportSourcePath;
    private volatile HostInstallAuthority hostInstallAuthority;
    private final AtomicReference<InstallTransferState> installTransferState =
            new AtomicReference<>(InstallTransferState.UNBOUND);
    private volatile long lifecycleEpoch = 1;
    private volatile long installOperationEpoch;
    private volatile long sourceViewOperationEpoch;
    private boolean pickerImportSourceClaimed;
    private final ReviewActionView reviewButton;
    private volatile long reviewEpoch;
    private PluginUpdateReviewView reviewSheet;

    @Override
    public void setLastVisible(boolean z) {
        super.setLastVisible(z);
    }

    public InstallPluginBottomSheet(final BaseFragment baseFragment, final PluginsController.PluginValidationResult result, final PluginInstallParams params) {
        super(baseFragment.getParentActivity(), false, baseFragment.getResourceProvider());
        hostFragment = baseFragment;
        hostFragmentView = baseFragment.getFragmentView();
        pickerImportSourcePath = params != null ? params.filePath : null;

        Activity context = baseFragment.getParentActivity();
        fixNavigationBar();

        boolean isUpdate = PluginsController.getInstance().plugins.containsKey(result.plugin.getId());

        container = new FrameLayout(context);
        container.setClipChildren(false);
        container.setClipToPadding(false);

        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(LinearLayout.VERTICAL);
        linearLayout.setClipChildren(false);
        linearLayout.setClipToPadding(false);
        container.addView(linearLayout);

        if (result.plugin.getPack() != null && result.plugin.getIndex() >= 0) {
            BackupImageView iconView = new BackupImageView(context) {
                private final Paint paintStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final Paint paintFill = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final Drawable badgeDrawable;
                private final Path clip = new Path();
                private final int radius = AndroidUtilities.dp(12);
                private final int inset = AndroidUtilities.dp(10);
                private int badgeColor;
                {
                    paintStroke.setStyle(Paint.Style.STROKE);
                    paintStroke.setStrokeWidth(AndroidUtilities.dp(4.0f));
                    paintFill.setStyle(Paint.Style.FILL);
                    Drawable d = ContextCompat.getDrawable(getContext(), R.drawable.plugin_large);
                    if (d != null) {
                        badgeDrawable = d.mutate();
                    } else {
                        badgeDrawable = null;
                    }
                }

                @Override
                protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                    super.onSizeChanged(w, h, oldw, oldh);
                    clip.rewind();
                    clip.addRoundRect(0, 0, w, h, radius, radius, Path.Direction.CW);
                    if (badgeDrawable != null) {
                        int half = AndroidUtilities.dp(16) / 2;
                        int x = w - inset, y = h - inset;
                        badgeDrawable.setBounds(x - half, y - half, x + half, y + half);
                        updateBadgeColor();
                    }
                }

                private void updateBadgeColor() {
                    badgeColor = getThemedColor(Theme.key_featuredStickers_buttonText);
                    badgeDrawable.setColorFilter(new PorterDuffColorFilter(badgeColor, PorterDuff.Mode.SRC_IN));
                }

                @Override
                protected void onDraw(Canvas canvas) {
                    int save = canvas.save();
                    canvas.clipPath(clip);
                    super.onDraw(canvas);
                    canvas.restoreToCount(save);

                    paintStroke.setColor(getThemedColor(Theme.key_dialogBackground));
                    paintFill.setColor(getThemedColor(Theme.key_featuredStickers_addButton));
                    int x = getWidth() - inset, y = getHeight() - inset;
                    canvas.drawCircle(x, y, radius, paintStroke);
                    canvas.drawCircle(x, y, radius, paintFill);
                    if (badgeDrawable != null) {
                        if (badgeColor != getThemedColor(Theme.key_featuredStickers_buttonText)) {
                            updateBadgeColor();
                        }
                        badgeDrawable.draw(canvas);
                    }
                }
            };
            iconView.setRoundRadius(AndroidUtilities.dp(12.0f));
            iconView.getImageReceiver().setAutoRepeat(1);
            iconView.getImageReceiver().setAutoRepeatCount(0);
            iconView.setBackground(Theme.createRoundRectDrawable(AndroidUtilities.dp(12.0f), getThemedColor(Theme.key_windowBackgroundGray)));
            linearLayout.addView(iconView, LayoutHelper.createLinear(78, 78, Gravity.CENTER_HORIZONTAL, 0, 28, 0, 0));
            MediaDataController.getInstance(UserConfig.selectedAccount).setPlaceholderImageByIndex(iconView, result.plugin.getPack(), result.plugin.getIndex(), "150_150");
        } else {
            RLottieImageView lottieView = new RLottieImageView(context);
            lottieView.setScaleType(ImageView.ScaleType.CENTER);
            lottieView.setImageResource(R.drawable.plugin_large);
            lottieView.setColorFilter(new PorterDuffColorFilter(getThemedColor(Theme.key_featuredStickers_buttonText), PorterDuff.Mode.SRC_IN));
            lottieView.setBackground(Theme.createCircleDrawable(AndroidUtilities.dp(78.0f), getThemedColor(Theme.key_featuredStickers_addButton)));
            linearLayout.addView(lottieView, LayoutHelper.createLinear(78, 78, Gravity.CENTER_HORIZONTAL, 0, 28, 0, 0));
        }

        TextView titleView = new TextView(context);
        titleView.setGravity(Gravity.CENTER);
        titleView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        titleView.setTextSize(1, 18.0f);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setText(result.plugin.getName());
        linearLayout.addView(titleView, LayoutHelper.createLinear(-1, -2, 0, 40, 16, 40, 0));

        EffectsTextView subtitleView = new EffectsTextView(context);
        subtitleView.setGravity(Gravity.CENTER);
        subtitleView.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_REGULAR));
        subtitleView.setMovementMethod(new AndroidUtilities.LinkMovementMethodMy());
        subtitleView.setLinkTextColor(getThemedColor(Theme.key_dialogTextLink));
        subtitleView.setTextSize(1, 14.0f);
        int grayColor = Theme.key_windowBackgroundWhiteGrayText;
        subtitleView.setTextColor(getThemedColor(grayColor));

        SpannableStringBuilder ssb = new SpannableStringBuilder(LocaleController.getString(R.string.PluginVersion)).append(" ");
        if (isUpdate) {
            Plugin oldPlugin = PluginsController.getInstance().plugins.get(result.plugin.getId());
            if (oldPlugin != null) {
                int start = ssb.length();
                ssb.append(oldPlugin.getVersion()).append(" -> ").append(result.plugin.getVersion());
                ssb = VerticalImageSpan.createSpan(getContext(), R.drawable.msg_mini_arrow_mediathin, ssb.toString(), "->", grayColor, this.resourcesProvider);
                ssb.setSpan(new StrikethroughSpan(), start, start + oldPlugin.getVersion().length(), 33);
            } else {
                ssb.append(result.plugin.getVersion());
            }
        } else {
            ssb.append(result.plugin.getVersion());
        }
        ssb.append(" • ").append(LocaleUtils.formatWithUsernames(result.plugin.getAuthor(), baseFragment, this::dismiss));
        subtitleView.setText(ssb);
        linearLayout.addView(subtitleView, LayoutHelper.createLinear(-1, -2, 0, 21, 4, 21, 0));

        if (params.incompatible) {
            int badgeIcon = R.drawable.msg_warning;
            int badgeColor = getThemedColor(Theme.key_color_yellow);

            LinearLayout badgeLayout = new LinearLayout(context);
            ScaleStateListAnimator.apply(badgeLayout, 0.05f, 1.5f);
            badgeLayout.setOrientation(LinearLayout.HORIZONTAL);
            badgeLayout.setBackground(Theme.createRoundRectDrawable(AndroidUtilities.dp(20.0f), AndroidUtilities.dp(20.0f), AndroidUtilities.multiplyAlphaComponent(badgeColor, 0.1f)));
            badgeLayout.setPadding(AndroidUtilities.dp(12.0f), AndroidUtilities.dp(6.0f), AndroidUtilities.dp(16.0f), AndroidUtilities.dp(6.0f));
            badgeLayout.setGravity(Gravity.CENTER);

            ImageView badgeImg = new ImageView(context);
            badgeImg.setImageResource(badgeIcon);
            badgeImg.setColorFilter(new PorterDuffColorFilter(badgeColor, PorterDuff.Mode.SRC_IN));
            badgeLayout.addView(badgeImg, LayoutHelper.createLinear(14, 14, Gravity.CENTER_VERTICAL, 0, 0, 6, 0));

            TextView badgeTxt = new TextView(context);
            badgeTxt.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_REGULAR));
            badgeTxt.setTextColor(badgeColor);
            badgeTxt.setTextSize(1, 13.0f);
            badgeTxt.setText(LocaleController.formatString(R.string.PluginIncompatible));
            badgeLayout.addView(badgeTxt);

            linearLayout.addView(badgeLayout, LayoutHelper.createLinear(-2, -2, Gravity.CENTER, 0, 12, 0, 0));

            badgeLayout.setOnClickListener(v -> showIncompatibleHint(badgeLayout, params));
            AndroidUtilities.runOnUIThread(() -> {
                if (!isDismissed() && badgeLayout.isAttachedToWindow()) {
                    showIncompatibleHint(badgeLayout, params);
                }
            }, 600L);
        }

        EffectsTextView descView = new EffectsTextView(context);
        descView.setGravity(Gravity.CENTER_HORIZONTAL);
        descView.setTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_REGULAR));
        descView.setMovementMethod(new AndroidUtilities.LinkMovementMethodMy());
        descView.setLinkTextColor(getThemedColor(Theme.key_dialogTextLink));
        descView.setTextSize(1, 15.0f);
        descView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        descView.setText(LocaleUtils.fullyFormatText(result.plugin.getDescription(), baseFragment, this::dismiss));
        linearLayout.addView(descView, LayoutHelper.createLinear(-1, -2, 0, 21, 28, 21, 0));

        reviewButton = new ReviewActionView(context, this.resourcesProvider);
        reviewButton.setVisibility(View.GONE);
        linearLayout.addView(reviewButton, LayoutHelper.createLinear(-1, -2, 0, 16, 16, 16, 0));

        installBtn = new ButtonWithCounterView(context, true, this.resourcesProvider);
        installBtn.setText(LocaleController.getString((int) (isUpdate ? R.string.UpdatePlugin : R.string.InstallPlugin)), false);
        installBtn.setSubText(null, false);
        installBtn.setOnClickListener(v -> installPlugin(params, result, baseFragment, isUpdate));

        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setPaddingRelative(AndroidUtilities.dp(16), AndroidUtilities.dp(8),
                AndroidUtilities.dp(16), AndroidUtilities.dp(16));
        footer.setBackgroundColor(getThemedColor(Theme.key_dialogBackground));

        if (!result.plugin.isEnabled()) {
            CheckBox2 checkBox = new CheckBox2(context, 21, this.resourcesProvider);
            checkBox.setColor(Theme.key_radioBackgroundChecked, Theme.key_checkboxDisabled, Theme.key_checkboxCheck);
            checkBox.setDrawUnchecked(true);
            checkBox.setChecked(this.enableAfterInstallation, false);
            checkBox.setDrawBackgroundAsArc(10);

            TextView checkText = new TextView(context);
            checkText.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
            checkText.setTextSize(1, 14.0f);
            checkText.setText(LocaleController.getString(R.string.EnableAfterInstallation));

            FrameLayout checkFrame = new FrameLayout(context);
            checkFrame.addView(checkBox, LayoutHelper.createFrame(21, 21.0f, Gravity.CENTER, 0.0f, 0.0f, 0.0f, 0.0f));

            LinearLayout checkLayout = new LinearLayout(context);
            checkLayout.setOrientation(LinearLayout.HORIZONTAL);
            checkLayout.setPaddingRelative(AndroidUtilities.dp(8), AndroidUtilities.dp(6),
                    AndroidUtilities.dp(8), AndroidUtilities.dp(6));
            checkLayout.setMinimumHeight(AndroidUtilities.dp(48));
            checkLayout.setGravity(Gravity.CENTER_VERTICAL);
            checkLayout.setFocusable(true);
            checkLayout.setContentDescription(checkText.getText());
            checkLayout.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setClassName("android.widget.CheckBox");
                    info.setCheckable(true);
                    info.setChecked(checkBox.isChecked());
                    info.setClickable(true);
                }
            });

            LinearLayout.LayoutParams checkIcon = LayoutHelper.createLinear(24, 24, Gravity.CENTER_VERTICAL);
            checkIcon.setMarginEnd(AndroidUtilities.dp(6));
            checkLayout.addView(checkFrame, checkIcon);
            checkLayout.addView(checkText, LayoutHelper.createLinear(0, -2, 1f, Gravity.CENTER_VERTICAL));

            checkLayout.setOnClickListener(v -> {
                checkBox.setChecked(!checkBox.isChecked(), true);
                this.enableAfterInstallation = checkBox.isChecked();
                checkLayout.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
            });

            ScaleStateListAnimator.apply(checkLayout, 0.05f, 1.2f);
            footer.addView(checkLayout, LayoutHelper.createLinear(-1, -2, 0, 0, 0, 0, 8));
        }
        footer.addView(installBtn, LayoutHelper.createLinear(-1, 48));

        ImageView openBtn = new ImageView(context);
        ScaleStateListAnimator.apply(openBtn, 0.15f, 1.5f);
        openBtn.setImageDrawable(ContextCompat.getDrawable(context, R.drawable.msg_openin).mutate());
        openBtn.setColorFilter(new PorterDuffColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.MULTIPLY));
        openBtn.setScaleType(ImageView.ScaleType.CENTER);
        openBtn.setContentDescription(LocaleController.getString(R.string.Open));
        openBtn.setOnClickListener(v -> openSourceFile(params, baseFragment));
        openBtn.setBackground(Theme.createSelectorDrawable(getThemedColor(Theme.key_dialogButtonSelector),
                1, AndroidUtilities.dp(24)));
        FrameLayout.LayoutParams openParams = LayoutHelper.createFrame(48, 48, Gravity.TOP | Gravity.END);
        openParams.topMargin = AndroidUtilities.dp(16);
        openParams.setMarginEnd(AndroidUtilities.dp(16));
        container.addView(openBtn, openParams);

        ScrollView scrollView = new ScrollView(context);
        scrollView.setClipChildren(false);
        scrollView.setClipToPadding(false);
        scrollView.setPadding(0, 0, 0, AndroidUtilities.dp(8));
        scrollView.addView(container, new ScrollView.LayoutParams(-1, -2));
        LinearLayout sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(LocaleController.isRTL ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        sheet.addView(scrollView, LayoutHelper.createLinear(-1, -2, 1f));
        sheet.addView(footer, LayoutHelper.createLinear(-1, -2));
        setCustomView(sheet);
    }

    public final synchronized boolean bindHostInstallAuthority(
            HostInstallAuthority authority) {
        if (authority == null
                || installTransferState.get()
                        != InstallTransferState.UNBOUND
                || isDismissed()
                || !isHostFragmentActive()) {
            return false;
        }
        hostInstallAuthority = authority;
        if (installTransferState.compareAndSet(
                InstallTransferState.UNBOUND,
                InstallTransferState.BOUND)) {
            return true;
        }
        hostInstallAuthority = null;
        return false;
    }

    public final void onHostFragmentTeardown() {

        if (Looper.myLooper() != Looper.getMainLooper()) {
            AndroidUtilities.runOnUIThread(this::onHostFragmentTeardown);
            return;
        }
        cancelPluginUpdateReview();
        revokeUnqueuedAuthority();
        releasePickerImportSource();
    }

    public final void bindPluginUpdateReview(PluginReviewSource source, int account, long user,
            BooleanSupplier authorized) {
        if (installTransferState.get() != InstallTransferState.BOUND || account < 0
                || account >= UserConfig.MAX_ACCOUNT_COUNT || authorized == null) return;
        reviewButton.setOnClickListener(view -> requestPluginUpdateReview(source, account, user, authorized));
        reviewButton.setVisibility(View.VISIBLE);
    }

    private void requestPluginUpdateReview(PluginReviewSource source, int account, long user,
            BooleanSupplier authorized) {
        if (reviewSheet != null) return;
        final long epoch = ++reviewEpoch;
        if (!isReviewUiCurrent(epoch, account, user)) return;
        final PluginUpdateReviewView sheet;
        try {
            sheet = new PluginUpdateReviewView(getContext(), resourcesProvider);
            reviewSheet = sheet;
            sheet.setOnHideListener(ignored -> retirePluginUpdateReview(sheet));
            sheet.setOnDismissListener(ignored -> retirePluginUpdateReview(sheet));
            sheet.show();
        } catch (RuntimeException ignored) {
            cancelPluginUpdateReview();
            return;
        }
        if (!sheet.isShowing()) {
            retirePluginUpdateReview(sheet);
            return;
        }
        if (source == null || !authorized.getAsBoolean()) {
            sheet.setReport(PluginUpdateReview.unavailable());
            return;
        }
        reviewButton.setEnabled(false);
        boolean queued = PluginReviewSource.execute(() -> {
            PluginUpdateReview.Report report = source.compare(() -> isReviewRequestCurrent(epoch)
                    && authorized.getAsBoolean());
            AndroidUtilities.runOnUIThread(() -> {
                if (reviewEpoch != epoch) return;
                if (!isReviewUiCurrent(epoch, account, user) || !sheet.isShowing()) {
                    cancelPluginUpdateReview();
                    return;
                }
                reviewButton.setEnabled(true);
                sheet.setReport(source.isCurrent() && authorized.getAsBoolean()
                        ? report : PluginUpdateReview.unavailable());
            });
        });
        if (!queued) {
            reviewButton.setEnabled(true);
            sheet.setReport(PluginUpdateReview.busy());
        }
    }

    private boolean isReviewRequestCurrent(long epoch) {
        return reviewEpoch == epoch && !installing && installTransferState.get() == InstallTransferState.BOUND;
    }

    private boolean isReviewUiCurrent(long epoch, int account, long user) {
        return isReviewRequestCurrent(epoch) && !isDismissed() && reviewButton.isAttachedToWindow()
                && isHostFragmentActive() && hostFragment.getCurrentAccount() == account
                && UserConfig.selectedAccount == account && UserConfig.getInstance(account).getClientUserId() == user;
    }

    private void cancelPluginUpdateReview() {
        PluginUpdateReviewView sheet = reviewSheet;
        if (sheet != null) {
            retirePluginUpdateReview(sheet);
            try {
                sheet.dismiss();
            } catch (RuntimeException ignored) {
            }
        }
    }

    private void retirePluginUpdateReview(PluginUpdateReviewView sheet) {
        if (reviewSheet != sheet) return;
        reviewEpoch++;
        reviewSheet = null;
        reviewButton.setEnabled(true);
    }

    private static final class ReviewActionView extends LinearLayout {
        ReviewActionView(Activity context, Theme.ResourcesProvider resources) {
            super(context);
            boolean rtl = LocaleController.isRTL;
            setLayoutDirection(LAYOUT_DIRECTION_LTR);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(AndroidUtilities.dp(48));
            int side = AndroidUtilities.dp(12);
            setPadding(side, AndroidUtilities.dp(10), side, AndroidUtilities.dp(10));
            setFocusable(true);
            PluginUpdateReviewView.bindButton(this, resources);

            ImageView icon = new ImageView(context);
            icon.setImageResource(R.drawable.msg_search);
            icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            ThemeBind.colorFilter(icon, Theme.key_dialogTextBlue2, resources, PorterDuff.Mode.SRC_IN);
            addView(icon, LayoutHelper.createLinear(24, 24));

            TextView label = new TextView(context);
            label.setText(LocaleController.getString(R.string.NM_PluginReviewAction));
            label.setTextSize(16);
            label.setTypeface(AndroidUtilities.bold());
            ThemeBind.textColor(label, Theme.key_dialogTextBlack, resources);
            label.setGravity((rtl ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
            label.setTextDirection(rtl ? TEXT_DIRECTION_RTL : TEXT_DIRECTION_LTR);
            label.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(label, rtl ? 0 : 1, LayoutHelper.createLinear(0, -2, 1f, 10, 0, 10, 0));
            setContentDescription(label.getText());

            ImageView arrow = new ImageView(context);
            arrow.setImageResource(R.drawable.arrow_more);
            arrow.setScaleType(ImageView.ScaleType.FIT_CENTER);
            arrow.setRotation(rtl ? 90 : -90);
            arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            ThemeBind.colorFilter(arrow, ThemeBind.blend(Theme.key_dialogBackground, Theme.key_dialogTextBlack, .76f),
                    resources, PorterDuff.Mode.SRC_IN);
            addView(arrow, rtl ? 0 : 2, LayoutHelper.createLinear(18, 18));
        }

        @Override
        public CharSequence getAccessibilityClassName() {
            return Button.class.getName();
        }
    }

    private void showIncompatibleHint(View anchor, PluginInstallParams params) {
        if (isDismissed() || !anchor.isAttachedToWindow()) {
            return;
        }
        if (currentHint != null) {
            currentHint.hide();
            currentHint = null;
        }

        HintView2 hint = new HintView2(getContext(), 3);
        hint.setMultilineText(true);
        hint.setBgColor(getThemedColor(Theme.key_undo_background));
        hint.setTextColor(getThemedColor(Theme.key_undo_infoColor));

        hint.setText(AndroidUtilities.replaceTags(LocaleController.formatString(R.string.PluginIncompatibleInfo)));

        hint.setTextAlign(Layout.Alignment.ALIGN_CENTER);
        hint.allowBlur(true);
        hint.setRounding(12.0f);
        hint.setMaxWidthPx(HintView2.cutInFancyHalf(hint.getText(), hint.getTextPaint()));

        this.container.addView(hint, LayoutHelper.createFrame(-1, 100.0f, Gravity.TOP | Gravity.LEFT, 32.0f, 0.0f, 32.0f, 0.0f));
        this.currentHint = hint;

        this.container.post(() -> {
            if (isDismissed() || currentHint != hint
                    || hint.getParent() != container
                    || !anchor.isAttachedToWindow()
                    || !container.isAttachedToWindow()) {
                return;
            }
            int[] anchorPos = new int[2];
            anchor.getLocationInWindow(anchorPos);
            int[] containerPos = new int[2];
            this.container.getLocationInWindow(containerPos);

            int relativeY = anchorPos[1] - containerPos[1];
            int relativeX = anchorPos[0] - containerPos[0];

            hint.setTranslationY(relativeY - AndroidUtilities.dp(100.0f) - AndroidUtilities.dp(6.0f));

            float jointX = -AndroidUtilities.dp(32.0f) + relativeX + (anchor.getMeasuredWidth() / 2.0f);
            hint.setJointPx(0.0f, jointX);

            hint.setDuration(5500L);
            hint.show();
        });
    }

    private void installPlugin(PluginInstallParams params, PluginsController.PluginValidationResult result, BaseFragment fragment, boolean update) {
        final HostInstallAuthority authority;
        final long callbackLifecycleEpoch;
        final long operationEpoch;
        synchronized (this) {
            if (installing
                    || installTransferState.get()
                            != InstallTransferState.BOUND
                    || hostInstallAuthority == null
                    || !isHostFragmentActive()) {
                showInstallTransferError(fragment, result);
                return;
            }
            callbackLifecycleEpoch = lifecycleEpoch;
            operationEpoch = ++installOperationEpoch;
            if (!installTransferState.compareAndSet(
                    InstallTransferState.BOUND,
                    InstallTransferState.TRANSFERRING)) {
                showInstallTransferError(fragment, result);
                return;
            }
            installing = true;
            authority = hostInstallAuthority;
        }

        final boolean shouldEnableAfterInstallation = enableAfterInstallation;
        installBtn.setClickable(false);

        if (!isTransferAttemptCurrent(
                authority, callbackLifecycleEpoch, operationEpoch)) {
            failInstallTransfer(
                    operationEpoch, fragment, result);
            return;
        }

        final boolean queued;
        try {
            queued = authority.transfer(error ->
                    onInstallCompleted(
                            error, result, fragment, update,
                            shouldEnableAfterInstallation,
                            callbackLifecycleEpoch,
                            operationEpoch));
        } catch (Throwable transferFailure) {
            failInstallTransfer(
                    operationEpoch, fragment, result);
            return;
        }
        if (!queued) {
            failInstallTransfer(
                    operationEpoch, fragment, result);
            return;
        }

        boolean queueConfirmed;
        synchronized (this) {
            queueConfirmed =
                    lifecycleEpoch == callbackLifecycleEpoch
                    && installOperationEpoch == operationEpoch
                    && hostInstallAuthority == authority
                    && installTransferState.compareAndSet(
                            InstallTransferState.TRANSFERRING,
                            InstallTransferState.QUEUED);
            if (queueConfirmed) {
                hostInstallAuthority = null;
            }
        }
        if (!queueConfirmed) {

            try {
                authority.revoke();
            } catch (Throwable revokeFailure) {
            }
            finishInstallOperation(operationEpoch);
            return;
        }

        try {
            dismiss();
        } catch (Throwable dismissFailure) {

        }
    }

    private void onInstallCompleted(
            String error,
            PluginsController.PluginValidationResult result,
            BaseFragment fragment,
            boolean update,
            boolean shouldEnableAfterInstallation,
            long callbackLifecycleEpoch,
            long operationEpoch) {
        AndroidUtilities.runOnUIThread(() -> {
            if (error != null) {
                boolean canShow = isInstallUiCurrent(
                        fragment, callbackLifecycleEpoch, operationEpoch);
                if (!finishInstallOperation(operationEpoch) || !canShow) {
                    return;
                }
                BulletinFactory.of(fragment).createSimpleBulletin(
                        R.raw.error,
                        LocaleUtils.pluginInstallFailureText(result.plugin.getName()),
                        LocaleUtils.createCopySpan(fragment),
                        () -> {
                            if (PluginUiRegistry.isFragmentUiActive(fragment)) {
                                AndroidUtilities.addToClipboard(error);
                            }
                        }
                ).show();
            } else if (shouldEnableAfterInstallation) {
                PluginsController.getInstance().setPluginEnabled(result.plugin.getId(), true, err -> {
                    AndroidUtilities.runOnUIThread(() -> {
                        if (err == null) {
                            showSuccessBulletin(
                                    fragment,
                                    result.plugin,
                                    update,
                                    callbackLifecycleEpoch,
                                    operationEpoch);
                            return;
                        }
                        boolean canShow = isInstallUiCurrent(
                                fragment, callbackLifecycleEpoch, operationEpoch);
                        if (!finishInstallOperation(operationEpoch) || !canShow) {
                            return;
                        }
                        BulletinFactory.of(fragment).createSimpleBulletin(
                                R.raw.error,
                                LocaleUtils.pluginEnableFailureAfterInstallText(result.plugin.getName()),
                                LocaleUtils.createCopySpan(fragment),
                                () -> {
                                    if (PluginUiRegistry.isFragmentUiActive(fragment)) {
                                        AndroidUtilities.addToClipboard(err);
                                    }
                                }
                        ).show();
                    });
                });
            } else {
                showSuccessBulletin(
                        fragment,
                        result.plugin,
                        update,
                        callbackLifecycleEpoch,
                        operationEpoch);
            }
        });
    }

    private void failInstallTransfer(
            long operationEpoch,
            BaseFragment fragment,
            PluginsController.PluginValidationResult result) {
        boolean canShow = isHostFragmentActive();
        revokeUnqueuedAuthority();
        finishInstallOperation(operationEpoch);
        try {
            dismiss();
        } catch (Throwable dismissFailure) {
        }
        if (canShow && PluginUiRegistry.isFragmentUiActive(fragment)) {
            showInstallTransferError(fragment, result);
        }
    }

    private void showInstallTransferError(
            BaseFragment fragment,
            PluginsController.PluginValidationResult result) {
        if (!PluginUiRegistry.isFragmentUiActive(fragment)) {
            return;
        }
        BulletinFactory.of(fragment).createSimpleBulletin(
                R.raw.error,
                LocaleUtils.pluginInstallFailureText(
                        result != null && result.plugin != null ? result.plugin.getName() : null)).show();
    }

    private boolean isHostFragmentActive() {
        return hostFragment != null
                && hostFragment.getFragmentView() == hostFragmentView
                && hostFragmentView != null
                && hostFragmentView.isAttachedToWindow()
                && PluginUiRegistry.isFragmentUiActive(hostFragment);
    }

    private boolean isTransferAttemptCurrent(
            HostInstallAuthority authority,
            long expectedLifecycleEpoch,
            long expectedOperationEpoch) {
        synchronized (this) {
            return authority != null
                    && authority == hostInstallAuthority
                    && lifecycleEpoch == expectedLifecycleEpoch
                    && installOperationEpoch == expectedOperationEpoch
                    && installTransferState.get()
                            == InstallTransferState.TRANSFERRING
                    && isHostFragmentActive();
        }
    }

    private void revokeUnqueuedAuthority() {
        final HostInstallAuthority authority;
        synchronized (this) {
            while (true) {
                InstallTransferState state = installTransferState.get();
                if (state == InstallTransferState.QUEUED
                        || state == InstallTransferState.REVOKED) {
                    return;
                }
                if (installTransferState.compareAndSet(
                        state, InstallTransferState.REVOKED)) {
                    break;
                }
            }
            lifecycleEpoch++;
            authority = hostInstallAuthority;
            hostInstallAuthority = null;
        }
        if (authority != null) {
            try {
                authority.revoke();
            } catch (Throwable revokeFailure) {
            }
        }
    }

    private boolean isInstallOperationEpochCurrent(long expectedOperationEpoch) {
        return installOperationEpoch == expectedOperationEpoch;
    }

    private boolean isInstallUiCurrent(
            BaseFragment fragment,
            long expectedLifecycleEpoch,
            long expectedOperationEpoch) {
        return isInstallOperationEpochCurrent(expectedOperationEpoch)
                && lifecycleEpoch == expectedLifecycleEpoch
                && fragment == hostFragment
                && isHostFragmentActive();
    }

    private boolean finishInstallOperation(long expectedOperationEpoch) {
        synchronized (this) {
            if (!isInstallOperationEpochCurrent(expectedOperationEpoch)) {
                return false;
            }
            installOperationEpoch++;
            installing = false;
            return true;
        }
    }

    private void openSourceFile(PluginInstallParams params, BaseFragment fragment) {
        final long callbackLifecycleEpoch = lifecycleEpoch;
        final long operationEpoch = ++sourceViewOperationEpoch;
        if (!isSourceViewUiCurrent(
                fragment, callbackLifecycleEpoch, operationEpoch)) {
            return;
        }
        final File file = new File(params.filePath);
        boolean accepted = PluginUiDiskExecutor.execute(
                "inspect plugin source",
                () -> {
                    if (!isSourceViewIoCurrent(
                            callbackLifecycleEpoch, operationEpoch)) {
                        return;
                    }
                    final boolean exists = file.exists();
                    if (!isSourceViewIoCurrent(
                            callbackLifecycleEpoch, operationEpoch)) {
                        return;
                    }
                    AndroidUtilities.runOnUIThread(() ->
                            publishOpenSourceResult(
                                    file,
                                    exists,
                                    fragment,
                                    callbackLifecycleEpoch,
                                    operationEpoch));
                });
        if (!accepted
                && isSourceViewUiCurrent(
                        fragment,
                        callbackLifecycleEpoch,
                        operationEpoch)) {
            publishOpenSourceResult(
                    file,
                    false,
                    fragment,
                    callbackLifecycleEpoch,
                    operationEpoch);
        }
    }

    private void publishOpenSourceResult(
            File file,
            boolean exists,
            BaseFragment fragment,
            long callbackLifecycleEpoch,
            long operationEpoch) {
        if (!isSourceViewUiCurrent(
                fragment, callbackLifecycleEpoch, operationEpoch)) {
            return;
        }
        if (exists) {
            boolean opened = AndroidUtilities.openForView(
                    file, file.getName(), "text/plain",
                    fragment.getParentActivity(),
                    fragment.getResourceProvider(), false);
            if (opened) deferPickerImportRelease();
        }
        dismiss();
    }

    private boolean isSourceViewIoCurrent(
            long expectedLifecycleEpoch,
            long expectedOperationEpoch) {
        return lifecycleEpoch == expectedLifecycleEpoch
                && sourceViewOperationEpoch == expectedOperationEpoch;
    }

    private boolean isSourceViewUiCurrent(
            BaseFragment fragment,
            long expectedLifecycleEpoch,
            long expectedOperationEpoch) {
        return isSourceViewIoCurrent(
                expectedLifecycleEpoch, expectedOperationEpoch)
                && fragment == hostFragment
                && !isDismissed()
                && isHostFragmentActive();
    }

    private void showSuccessBulletin(
            BaseFragment fragment,
            Plugin plugin,
            boolean update,
            long callbackLifecycleEpoch,
            long operationEpoch) {
        if (!isInstallUiCurrent(
                fragment, callbackLifecycleEpoch, operationEpoch)) {
            finishInstallOperation(operationEpoch);
            return;
        }
        String name = plugin.getName();
        String text = LocaleController.formatString(update ? R.string.PluginUpdated : R.string.PluginInstalled, name);

        if (finishInstallOperation(operationEpoch)) {
            BulletinFactory.of(fragment).createSimpleBulletin(
                    R.raw.contact_check, AndroidUtilities.replaceTags(text)).show();
        }
    }

    @Override
    public void show() {
        boolean claimed = claimPickerImportSource();
        try {
            super.show();
            if (!isShowing() || isDismissed()) {
                releasePickerImportSource();
                return;
            }
            final Runnable pending = startAnimationRunnable;
            if (pending != null && !waitingKeyboard) {
                OneShotPreDrawListener.add(getContainer(), () -> {
                    if (pending != startAnimationRunnable || waitingKeyboard || isDismissed()
                            || !isShowing() || containerView == null || containerView.getHeight() == 0) return;
                    AndroidUtilities.cancelRunOnUIThread(pending);
                    pending.run();
                });
            }
        } catch (RuntimeException | Error failure) {
            if (claimed) {
                releasePickerImportSource();
            }
            throw failure;
        }
    }

    private synchronized boolean claimPickerImportSource() {
        if (pickerImportSourceClaimed) {
            return true;
        }
        pickerImportSourceClaimed =
                PluginsActivity.claimPickerImportSource(
                        pickerImportSourcePath);
        return pickerImportSourceClaimed;
    }

    private synchronized String takePickerImportSource() {
        if (!pickerImportSourceClaimed) return null;
        pickerImportSourceClaimed = false;
        return pickerImportSourcePath;
    }

    private void deferPickerImportRelease() {
        String path = takePickerImportSource();
        if (path == null) return;
        AndroidUtilities.runOnUIThread(() -> PluginsActivity.releasePickerImportSource(path),
                EXTERNAL_VIEW_SOURCE_GRACE_MS);
    }

    private void releasePickerImportSource() {
        String path = takePickerImportSource();
        if (path != null) PluginsActivity.releasePickerImportSource(path);
    }

    @Override
    public void dismiss() {
        try {
            cancelPluginUpdateReview();
            sourceViewOperationEpoch++;
            if (currentHint != null) {
                currentHint.hide();
                currentHint = null;
            }
            super.dismiss();
        } finally {

            revokeUnqueuedAuthority();
            releasePickerImportSource();
        }
    }

    @Override
    protected void onSwipeStarts() {
        if (currentHint != null) {
            currentHint.hide();
            currentHint = null;
        }
    }

    public static class PluginInstallParams {
        public String filePath;
        public boolean incompatible;
        private int messageAccount = -1;

        public PluginInstallParams(String path, boolean incompatible) {
            this.filePath = path;
            this.incompatible = incompatible;
        }

        public final boolean matchesReviewAccount(int account) {
            return messageAccount == -1 || messageAccount == account;
        }

        public static PluginInstallParams of(MessageObject message) {
            String path = ChatUtils.getInstance().getPathToMessage(message);
            boolean incompatible = pluginCompatibilityCheck(path);
            PluginInstallParams params = new PluginInstallParams(path, incompatible);
            if (message != null) params.messageAccount = message.currentAccount;
            return params;
        }

        private static boolean pluginCompatibilityCheck(String path) {

            return false;
        }
    }
}
