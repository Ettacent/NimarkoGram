/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.updater;

import java.util.function.BooleanSupplier;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.SpannedString;
import android.text.TextUtils;
import android.text.style.ClickableSpan;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.core.widget.NestedScrollView;

import java.lang.ref.WeakReference;
import java.util.Locale;
import java.util.regex.Matcher;

import io.noties.markwon.AbstractMarkwonPlugin;
import io.noties.markwon.Markwon;
import io.noties.markwon.MarkwonConfiguration;
import io.noties.markwon.core.MarkwonTheme;
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.LinkSpanDrawable;
import org.telegram.ui.Components.RadialProgressView;
import org.telegram.ui.Components.StickerImageView;
import org.telegram.ui.Components.URLSpanNoUnderline;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

public class UpdaterSheet extends BottomSheet implements AppUpdater.DownloadUiOwner {

    private static final String STICKER_PACK = "PixelAnimeGirls";
    private static final int STICKER_NUM = 11;
    private static final LruCache<ChangelogCacheKey, CharSequence> CHANGELOG_CACHE = new LruCache<>(4);

    private BaseFragment fragment;
    private Theme.ResourcesProvider resourcesProvider;
    private boolean downloadButtonClicked = false;
    private boolean downloadFinished = false;
    private boolean bindingDetached;
    private long downloadBindingToken;
    private ButtonWithCounterView downloadButton;
    private int changelogGeneration;
    private LinkSpanDrawable.LinksTextView changelogView;
    private RadialProgressView changelogProgress;

    public UpdaterSheet(Context context, Theme.ResourcesProvider resourcesProvider, boolean available, AppUpdater.Update update) {
        super(context, false, resourcesProvider);
        setOpenNoDelay(true);
        fixNavigationBar();
        setCanDismissWithSwipe(false);
        setCanDismissWithTouchOutside(true);

        LinearLayout rootLayout = new LinearLayout(context);
        rootLayout.setOrientation(LinearLayout.VERTICAL);

        UpdateContentScrollView scrollView = new UpdateContentScrollView(context, available);
        scrollView.setFillViewport(false);
        scrollView.setClipToPadding(false);
        scrollView.setVerticalFadingEdgeEnabled(true);
        scrollView.setFadingEdgeLength(AndroidUtilities.dp(16));

        LinearLayout contentLayout = new LinearLayout(context);
        contentLayout.setOrientation(LinearLayout.VERTICAL);
        scrollView.addView(contentLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        rootLayout.addView(scrollView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        if (available) {
            FrameLayout header = new FrameLayout(context);
            contentLayout.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 80, 21, 10, 0, 0));

            StickerImageView imageView = new StickerImageView(context, currentAccount);
            imageView.setStickerPackName(STICKER_PACK);
            imageView.setStickerNum(STICKER_NUM);
            imageView.getImageReceiver().setAutoRepeat(1);
            imageView.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), AndroidUtilities.dp(16));
                }
            });
            imageView.setClipToOutline(true);
            header.addView(imageView, LayoutHelper.createFrame(60, 60, Gravity.LEFT | Gravity.CENTER_VERTICAL));

            SimpleTextView nameView = new SimpleTextView(context);
            nameView.setTextSize(20);
            nameView.setTypeface(AndroidUtilities.bold());
            nameView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
            nameView.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
            nameView.setText(getString(R.string.UP_UpdateAvailable));
            header.addView(nameView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 30, Gravity.LEFT, 75, 5, 0, 0));

            if (!TextUtils.isEmpty(update.uploadDate)) {
                AnimatedTextView timeView = new AnimatedTextView(context, true, true, false);
                timeView.setAnimationProperties(0.7f, 0, 450, CubicBezierInterpolator.EASE_OUT_QUINT);
                timeView.setIgnoreRTL(!LocaleController.isRTL);
                timeView.adaptWidth = false;
                timeView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
                timeView.setTextSize(AndroidUtilities.dp(13));
                timeView.setTypeface(AndroidUtilities.bold());
                timeView.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
                timeView.setText(update.uploadDate);
                header.addView(timeView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 20, Gravity.LEFT, 75, 35, 0, 0));
            }
        }

        TextCell version = new TextCell(context, resourcesProvider);
        version.setBackground(createRowPressedBackground(resourcesProvider));
        if (available) {
            version.setTextAndValueAndIcon(getString(R.string.UP_Version), update.version.replaceAll("v|-beta|-force", ""), R.drawable.msg_info, true);
        } else {
            version.setTextAndValueAndIcon(getString(R.string.UP_CurrentVersion), AppUpdater.getCurrentVersionName(), R.drawable.msg_info, false);
        }
        version.setOnClickListener(v -> copyText(version.getTextView().getText() + ": " + version.getValueTextView().getText()));
        contentLayout.addView(version);

        String localizedChangelog = available ? update.getLocalizedChangelog() : "";
        if (!TextUtils.isEmpty(localizedChangelog)) {
            HeaderCell changelogHeader = new HeaderCell(context, resourcesProvider);
            changelogHeader.setText(getString(R.string.UP_Changelog));
            contentLayout.addView(changelogHeader);

            FrameLayout changelogContainer = new FrameLayout(context);
            changelogContainer.setMinimumHeight(AndroidUtilities.dp(72));
            contentLayout.addView(changelogContainer,
                    LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            changelogView = new LinkSpanDrawable.LinksTextView(context, resourcesProvider);
            int textColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
            int linkColor = Theme.getColor(Theme.key_windowBackgroundWhiteLinkText, resourcesProvider);
            changelogView.setTextColor(textColor);
            changelogView.setLinkTextColor(linkColor);
            changelogView.setHighlightColor(Theme.multAlpha(linkColor, 0.18f));
            changelogView.setTextSize(15);
            changelogView.setLineSpacing(AndroidUtilities.dp(3), 1.0f);
            changelogView.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP);
            changelogView.setMovementMethod(new AndroidUtilities.LinkMovementMethodMy());
            changelogView.setPadding(AndroidUtilities.dp(21), 0, AndroidUtilities.dp(21), AndroidUtilities.dp(16));
            String markdown = normalizeMarkdown(localizedChangelog);
            ChangelogStyle style = ChangelogStyle.from(resourcesProvider);
            CharSequence formatted = CHANGELOG_CACHE.get(new ChangelogCacheKey(markdown, style));
            if (formatted != null) {
                changelogView.setText(formatted);
            } else {
                changelogView.setVisibility(View.INVISIBLE);
                changelogProgress = new RadialProgressView(context, resourcesProvider);
                changelogProgress.setSize(AndroidUtilities.dp(20));
                changelogProgress.setUseSelfAlpha(true);
                changelogContainer.addView(changelogProgress,
                        LayoutHelper.createFrame(32, 32, Gravity.CENTER));
            }
            changelogContainer.addView(changelogView,
                    LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));
            if (formatted == null) {
                scheduleChangelogFormatting(rootLayout, context, markdown, style);
            }
        }

        LinearLayout footerLayout = new LinearLayout(context);
        footerLayout.setOrientation(LinearLayout.VERTICAL);
        footerLayout.setBackgroundColor(getThemedColor(Theme.key_dialogBackground));

        if (available) {
            downloadButton = new ButtonWithCounterView(context, resourcesProvider).setRound();
            downloadButton.setFilled(true);
            downloadButton.setText(getUpdateSizeString(update), false);
            if (AppUpdater.isUpdateDownloaded()) {
                downloadFinished = true;
                downloadButton.setText(getString(R.string.UP_Install), false);
            }
            downloadBindingToken = AppUpdater.bindDownloadUi(downloadButton, this);
            AppUpdater.DownloadUiState downloadState = AppUpdater.getDownloadUiState();
            if (downloadState.finished) {
                downloadFinished = true;
                downloadButton.setText(getString(R.string.UP_Install), false);
            } else if (downloadState.downloading || downloadState.paused) {
                downloadButtonClicked = true;
                downloadButton.setText(LocaleController.formatString(R.string.AppUpdateDownloading, downloadState.progress), false);
            }
            downloadButton.setOnClickListener(v -> {
                AppUpdater.DownloadUiState currentState = AppUpdater.getDownloadUiState();
                downloadFinished = currentState.finished;
                if (downloadFinished) {
                    if (AppUpdater.apkFile != null) {
                        AppUpdater.installApk(getContext(), AppUpdater.apkFile.getAbsolutePath());
                    }
                    return;
                }
                if (currentState.paused) {
                    downloadButtonClicked = true;
                    AppUpdater.resumeDownload(getContext().getApplicationContext());
                    return;
                }
                downloadButtonClicked = currentState.downloading;
                if (!downloadButtonClicked) {
                    downloadButtonClicked = AppUpdater.downloadApk(getContext(), update, downloadBindingToken);
                }
            });
            footerLayout.addView(downloadButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 14, 16, 0));

            ButtonWithCounterView scheduleButton = new ButtonWithCounterView(context, resourcesProvider).setRound();
            scheduleButton.setText(getString(R.string.AppUpdateRemindMeLater), false);
            scheduleButton.setOnClickListener(v -> {
                UpdateConfig.setUpdateScheduleTimestamp(System.currentTimeMillis());
                dismiss();
            });
            footerLayout.addView(scheduleButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 8, 16, 12));
        } else {
            TextCell checkOnLaunch = new TextCell(context, 23, false, true, resourcesProvider);
            checkOnLaunch.setBackground(createRowPressedBackground(resourcesProvider));
            checkOnLaunch.setTextAndCheckAndIcon(getString(R.string.UP_Auto_OTA), UpdateConfig.getAutoOTA(), R.drawable.msg_retry, false);
            checkOnLaunch.setOnClickListener(v -> {
                UpdateConfig.setAutoOTA(!UpdateConfig.getAutoOTA());
                checkOnLaunch.setChecked(!checkOnLaunch.isChecked());
            });
            contentLayout.addView(checkOnLaunch);

            TextCell clearUpdates = new TextCell(context, resourcesProvider);
            clearUpdates.setBackground(createRowPressedBackground(resourcesProvider));
            clearUpdates.setTextAndIcon(getString(R.string.UP_ClearUpdatesCache), R.drawable.msg_clear, false);
            clearUpdates.setOnClickListener(v -> {
                if (AppUpdater.getOtaDirSize().replaceAll("\\D+", "").equals("0")) {
                    BulletinFactory.of(getContainer(), null).createErrorBulletin(getString(R.string.UP_NothingToClear)).show();
                } else {
                    BulletinFactory.of(getContainer(), null).createErrorBulletin(LocaleController.formatString(R.string.UP_ClearedUpdatesCache, AppUpdater.getOtaDirSize())).show();
                    AppUpdater.cleanOtaDir();
                }
                AppUpdater.cancelDownload(getContext(), AppUpdater.id);
                UpdateConfig.setUpdateAvailable(false);
            });
            contentLayout.addView(clearUpdates);

            ButtonWithCounterView checkUpdatesButton = new ButtonWithCounterView(context, resourcesProvider).setRound();
            checkUpdatesButton.setText(getString(R.string.UP_CheckForUpdates), true);
            checkUpdatesButton.setOnClickListener(v -> AppUpdater.checkFromSheet(fragment, this));
            footerLayout.addView(checkUpdatesButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 16, 16, 16));
        }

        View divider = new View(context);
        divider.setBackgroundColor(Theme.getColor(Theme.key_divider, resourcesProvider));
        rootLayout.addView(divider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1));
        rootLayout.addView(footerLayout, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        setCustomView(rootLayout);
        setOnDismissListener(this::detachBindings);
    }

    private void scheduleChangelogFormatting(View sheetRoot, Context context, String markdown, ChangelogStyle style) {
        int generation = ++changelogGeneration;
        Context appContext = context.getApplicationContext() != null
                ? context.getApplicationContext() : context;
        WeakReference<UpdaterSheet> sheetRef = new WeakReference<>(this);
        sheetRoot.postOnAnimation(() -> sheetRoot.postOnAnimation(() -> {
            UpdaterSheet sheet = sheetRef.get();
            if (sheet == null || sheet.bindingDetached || generation != sheet.changelogGeneration) return;
            Utilities.globalQueue.postRunnable(() -> {
                CharSequence formatted = formatChangelog(appContext, style, markdown);
                AndroidUtilities.runOnUIThread(() -> {
                    UpdaterSheet current = sheetRef.get();
                    if (current == null || current.bindingDetached
                            || generation != current.changelogGeneration) {
                        return;
                    }
                    current.showFormattedChangelog(formatted, generation);
                });
            });
        }));
    }

    private void showFormattedChangelog(CharSequence formatted, int generation) {
        if (changelogView == null || bindingDetached || generation != changelogGeneration) return;
        changelogView.setText(formatted);
        changelogView.setAlpha(0f);
        changelogView.setTranslationY(AndroidUtilities.dp(3));
        changelogView.setVisibility(View.VISIBLE);
        changelogView.postOnAnimation(() -> {
            if (bindingDetached || generation != changelogGeneration || changelogView == null) return;
            if (!SharedConfig.animationsEnabled()) {
                changelogView.setAlpha(1f);
                changelogView.setTranslationY(0f);
                hideChangelogProgress(false);
                return;
            }
            changelogView.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(220)
                    .setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT)
                    .start();
            hideChangelogProgress(true);
        });
    }

    private void hideChangelogProgress(boolean animated) {
        RadialProgressView progress = changelogProgress;
        changelogProgress = null;
        if (progress == null) return;
        progress.animate().cancel();
        if (!animated) {
            progress.setVisibility(View.GONE);
            return;
        }
        progress.animate()
                .alpha(0f)
                .setDuration(140)
                .setInterpolator(CubicBezierInterpolator.DEFAULT)
                .withEndAction(() -> progress.setVisibility(View.GONE))
                .start();
    }

    private static CharSequence formatChangelog(Context context, ChangelogStyle style, String markdown) {
        ChangelogCacheKey key = new ChangelogCacheKey(markdown, style);
        CharSequence cached = CHANGELOG_CACHE.get(key);
        if (cached != null) return cached;
        try {
            Markwon markwon = Markwon.builder(context)
                    .usePlugin(StrikethroughPlugin.create())
                    .usePlugin(new AbstractMarkwonPlugin() {
                        @Override
                        public void configureTheme(@NonNull MarkwonTheme.Builder builder) {
                            builder
                                    .linkColor(style.linkColor)
                                    .isLinkUnderlined(false)
                                    .blockMargin(AndroidUtilities.dp(16))
                                    .blockQuoteWidth(AndroidUtilities.dp(3))
                                    .blockQuoteColor(Theme.multAlpha(style.linkColor, 0.72f))
                                    .listItemColor(style.linkColor)
                                    .bulletListItemStrokeWidth(AndroidUtilities.dp(1))
                                    .bulletWidth(AndroidUtilities.dp(6))
                                    .codeTextColor(style.textColor)
                                    .codeBlockTextColor(style.textColor)
                                    .codeBackgroundColor(Theme.multAlpha(style.textColor, 0.08f))
                                    .codeBlockBackgroundColor(Theme.multAlpha(style.textColor, 0.08f))
                                    .codeBlockMargin(AndroidUtilities.dp(12))
                                    .codeTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MONO))
                                    .codeBlockTypeface(AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MONO))
                                    .codeTextSize(AndroidUtilities.dp(14))
                                    .codeBlockTextSize(AndroidUtilities.dp(14))
                                    .headingTypeface(AndroidUtilities.bold())
                                    .headingTextSizeMultipliers(new float[]{1.30f, 1.24f, 1.18f, 1.12f, 1.06f, 1.0f})
                                    .headingBreakColor(style.dividerColor)
                                    .headingBreakHeight(0)
                                    .thematicBreakColor(style.dividerColor)
                                    .thematicBreakHeight(AndroidUtilities.dp(1));
                        }

                        @Override
                        public void configureConfiguration(@NonNull MarkwonConfiguration.Builder builder) {
                            builder.linkResolver((view, link) -> {
                                String url = normalizeUrl(link);
                                if (url != null) {
                                    Browser.openUrl(view.getContext(), Uri.parse(url));
                                }
                            });
                        }
                    })
                    .build();
            SpannableStringBuilder result = new SpannableStringBuilder(markwon.toMarkdown(markdown));
            addBareLinks(result);
            CharSequence formatted = new SpannedString(result);
            CHANGELOG_CACHE.put(key, formatted);
            return formatted;
        } catch (Throwable e) {
            FileLog.e(e);
            SpannableStringBuilder result = new SpannableStringBuilder(markdown);
            addBareLinks(result);
            CharSequence formatted = new SpannedString(result);
            CHANGELOG_CACHE.put(key, formatted);
            return formatted;
        }
    }

    private static String normalizeMarkdown(String source) {
        return source == null ? "" : source.replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    private static final class ChangelogStyle {
        final int textColor;
        final int linkColor;
        final int dividerColor;

        ChangelogStyle(int textColor, int linkColor, int dividerColor) {
            this.textColor = textColor;
            this.linkColor = linkColor;
            this.dividerColor = dividerColor;
        }

        static ChangelogStyle from(Theme.ResourcesProvider resourcesProvider) {
            return new ChangelogStyle(
                    Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider),
                    Theme.getColor(Theme.key_windowBackgroundWhiteLinkText, resourcesProvider),
                    Theme.getColor(Theme.key_divider, resourcesProvider));
        }

        @Override
        public boolean equals(Object object) {
            if (this == object) return true;
            if (!(object instanceof ChangelogStyle)) return false;
            ChangelogStyle other = (ChangelogStyle) object;
            return textColor == other.textColor
                    && linkColor == other.linkColor
                    && dividerColor == other.dividerColor;
        }

        @Override
        public int hashCode() {
            int result = textColor;
            result = 31 * result + linkColor;
            return 31 * result + dividerColor;
        }
    }

    private static final class ChangelogCacheKey {
        final String markdown;
        final ChangelogStyle style;

        ChangelogCacheKey(String markdown, ChangelogStyle style) {
            this.markdown = markdown;
            this.style = style;
        }

        @Override
        public boolean equals(Object object) {
            if (this == object) return true;
            if (!(object instanceof ChangelogCacheKey)) return false;
            ChangelogCacheKey other = (ChangelogCacheKey) object;
            return markdown.equals(other.markdown) && style.equals(other.style);
        }

        @Override
        public int hashCode() {
            return 31 * markdown.hashCode() + style.hashCode();
        }
    }

    private static void addBareLinks(SpannableStringBuilder text) {
        if (text.length() == 0 || AndroidUtilities.WEB_URL == null) return;
        Matcher matcher = AndroidUtilities.WEB_URL.matcher(text);
        while (matcher.find()) {
            if (text.getSpans(matcher.start(), matcher.end(), ClickableSpan.class).length != 0) continue;
            String url = normalizeUrl(matcher.group());
            if (url != null) {
                text.setSpan(new URLSpanNoUnderline(url, true), matcher.start(), matcher.end(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
    }

    private static String normalizeUrl(String value) {
        if (TextUtils.isEmpty(value)) return null;
        String url = value.trim();
        Uri uri;
        try {
            uri = Uri.parse(url);
            if (TextUtils.isEmpty(uri.getScheme())) {
                if (AndroidUtilities.WEB_URL == null || !AndroidUtilities.WEB_URL.matcher(url).matches()) {
                    return null;
                }
                url = "https://" + url;
                uri = Uri.parse(url);
            }
        } catch (Throwable ignored) {
            return null;
        }
        String scheme = uri.getScheme();
        if (scheme == null) return null;
        scheme = scheme.toLowerCase(Locale.US);
        if ("tg".equals(scheme)) return url;
        if (!"http".equals(scheme) && !"https".equals(scheme)
                && !"ton".equals(scheme) && !"tonsite".equals(scheme)) {
            return null;
        }
        return TextUtils.isEmpty(uri.getHost()) ? null : url;
    }

    private static final class UpdateContentScrollView extends NestedScrollView {
        private final int maxHeight;

        UpdateContentScrollView(Context context, boolean updateAvailable) {
            super(context);
            int reservedHeight = AndroidUtilities.dp(updateAvailable ? 176 : 116);
            maxHeight = Math.min(
                    AndroidUtilities.dp(640),
                    Math.max(AndroidUtilities.dp(120), AndroidUtilities.displaySize.y - reservedHeight));
            setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
            setNestedScrollingEnabled(true);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int limit = maxHeight;
            if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                limit = Math.min(limit, MeasureSpec.getSize(heightMeasureSpec));
            }
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
        }
    }

    private static Drawable createRowPressedBackground(
            Theme.ResourcesProvider resourcesProvider) {
        return Theme.createRadSelectorDrawable(
                Theme.getColor(Theme.key_listSelector, resourcesProvider), 12, 12);
    }

    @Override
    public void onDownloadComplete() {
        if (bindingDetached || downloadButton == null || downloadBindingToken == 0L) return;
        downloadFinished = true;
        downloadButtonClicked = true;
        downloadButton.setText(getString(R.string.UP_Install), true);
    }

    @Override
    public void onDownloadError() {
        if (bindingDetached || downloadBindingToken == 0L) return;
        downloadButtonClicked = false;
    }

    private StringBuilder getUpdateSizeString(AppUpdater.Update update) {
        StringBuilder sb = new StringBuilder();
        sb.append(getString(R.string.AppUpdateDownloadNow));
        if (!TextUtils.isEmpty(update.size)) {
            sb.append(" (").append(update.size).append(")");
        }
        return sb;
    }

    private void copyText(CharSequence text) {
        AndroidUtilities.addToClipboard(text);
        BulletinFactory.of(getContainer(), resourcesProvider).createCopyBulletin(getString(R.string.TextCopied)).show();
    }

    public void setFragmentParams(BaseFragment fragment) {
        this.fragment = fragment;
        this.resourcesProvider = fragment.getResourceProvider();
    }

    public static void showAlert(BaseFragment fragment, boolean available, AppUpdater.Update update) {
        if (fragment == null || fragment.getParentActivity() == null || fragment.getContext() == null) {
            return;
        }
        View host = fragment.getFragmentView();
        if (host == null) host = fragment.getParentActivity().getWindow().getDecorView();
        PendingAlert alert = new PendingAlert(fragment, host, available, update);
        host.addOnAttachStateChangeListener(alert);
        WeakReference<PendingAlert> pending = new WeakReference<>(alert);
        if (!Utilities.globalQueue.postRunnable(() -> prepareAlert(pending))) alert.release();
    }

    private static void prepareAlert(WeakReference<PendingAlert> pending) {
        if (pending.get() == null) return;
        try {
            AppUpdater.getCurrentVersionCode();
            UpdateConfig.getAutoOTA();
            AppUpdater.restoreDownloadedUpdate();
        } finally {
            AndroidUtilities.runOnUIThread(() -> {
                PendingAlert alert = pending.get();
                if (alert != null) alert.present();
            });
        }
    }

    private static final class PendingAlert implements View.OnAttachStateChangeListener {
        private final View host;
        private final BaseFragment fragment;
        private final BooleanSupplier navigation;
        private final WeakReference<android.app.Dialog> initialDialog;
        private final boolean available;
        private final AppUpdater.Update update;
        private boolean released;

        PendingAlert(BaseFragment fragment, View host, boolean available, AppUpdater.Update update) {
            this.host = host;
            this.fragment = fragment;
            this.navigation = fragment.captureNavigationRequest();
            this.initialDialog = new WeakReference<>(fragment.getVisibleDialog());
            this.available = available;
            this.update = update;
        }

        void release() {
            if (released) return;
            released = true;
            host.removeOnAttachStateChangeListener(this);
        }

        void present() {
            if (released) return;
            release();
            android.app.Dialog visible = fragment.getVisibleDialog();
            if (visible != null && visible != initialDialog.get()) return;
            if (navigation.getAsBoolean() && !fragment.isPaused() && fragment.getParentActivity() != null) {
                showAlertWithPreparedConfig(fragment, available, update);
            }
        }

        @Override public void onViewAttachedToWindow(View view) {}
        @Override public void onViewDetachedFromWindow(View view) { release(); }
    }
    private static void showAlertWithPreparedConfig(BaseFragment fragment, boolean available, AppUpdater.Update update) {
        boolean effectiveAvailable = available && update != null && update.isNew();
        AppUpdater.Update effectiveUpdate = update;
        AppUpdater.Update currentUpdate = AppUpdater.getOrRestoreLastUpdate();
        if (effectiveAvailable && currentUpdate != null && !effectiveUpdate.sameRelease(currentUpdate)) {
            effectiveUpdate = currentUpdate;
        }
        if (!effectiveAvailable) {
            AppUpdater.DownloadUiState state = AppUpdater.getDownloadUiState();
            if (state.downloading || state.paused || state.finished) {
                effectiveUpdate = AppUpdater.getOrRestoreLastUpdate();
                effectiveAvailable = effectiveUpdate != null;
            }
        }
        showPreparedAlert(fragment, effectiveAvailable, effectiveUpdate);
    }

    boolean isCheckOwner(BaseFragment expected) {
        return !bindingDetached && !isDismissed() && isShowing() && fragment == expected && !expected.isPaused()
                && (expected.getVisibleDialog() == null || expected.getVisibleDialog() == this);
    }

    void reportCheck(boolean failed) {
        BulletinFactory.of(getContainer(), resourcesProvider).createErrorBulletin(
                getString(failed ? R.string.UP_CheckFailed : R.string.UP_Not_Found)).show();
    }

    void dismissForReplacement() {
        skipDismissAnimation();
        dismiss();
    }

    @Override public void dismissInternal() {
        detachBindings();
        super.dismissInternal();
    }

    private void detachBindings() {
        if (bindingDetached) return;
        bindingDetached = true;
        changelogGeneration++;
        if (changelogView != null) changelogView.animate().cancel();
        if (changelogProgress != null) changelogProgress.animate().cancel();
        long token = downloadBindingToken;
        downloadBindingToken = 0L;
        if (token != 0L) AppUpdater.unbindDownloadUi(token);
    }

    private static void showPreparedAlert(BaseFragment fragment, boolean available, AppUpdater.Update update) {
        UpdaterSheet alert = new UpdaterSheet(fragment.getContext(), fragment.getResourceProvider(), available, update);
        alert.setFragmentParams(fragment);
        if (fragment.showDialog(alert) == null) alert.detachBindings();
        else if (!available) AppUpdater.attachPendingCheck(fragment, alert);
    }
}
