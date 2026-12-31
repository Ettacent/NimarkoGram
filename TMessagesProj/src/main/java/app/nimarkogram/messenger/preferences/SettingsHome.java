/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Color;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.pm.PackageInfoCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.PathParser;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.ui.MonetHelper;

final class SettingsHome {
    final LinearLayout header;
    final FrameLayout footer;
    private final MainPreferencesActivity owner;
    private final Mark mark;
    private final TextView name;
    private final TextView version;
    private final TextView channel;
    private int buttonFill;
    private int buttonInk;
    private int compactBy;

    SettingsHome(MainPreferencesActivity owner, Context context, Runnable openChannel) {
        this.owner = owner;
        header = new LinearLayout(context) {
            @Override
            public boolean onTouchEvent(MotionEvent event) {
                if (event.getActionMasked() != MotionEvent.ACTION_UP
                        || event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()) {
                    return super.onTouchEvent(event);
                }
                MotionEvent cancel = MotionEvent.obtain(event);
                try {
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    return super.onTouchEvent(cancel);
                } finally {
                    cancel.recycle();
                }
            }
        };
        header.setOrientation(LinearLayout.VERTICAL);
        header.setGravity(Gravity.CENTER_HORIZONTAL);
        header.setPadding(dp(16), dp(4), dp(16), dp(17));
        mark = new Mark(context);
        header.addView(mark, LayoutHelper.createLinear(72, 72));
        name = label(context, 20, AppConfig.APP_NAME);
        name.setTypeface(AndroidUtilities.bold());
        header.addView(name, LayoutHelper.createLinear(-2, -2, Gravity.CENTER_HORIZONTAL, 0, 10, 0, 0));
        String number = BuildVars.BUILD_VERSION_STRING;
        try {
            number += " (" + PackageInfoCompat.getLongVersionCode(context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0)) + ")";
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        version = label(context, 14, number);
        version.setTextDirection(View.TEXT_DIRECTION_LTR);
        header.addView(version, LayoutHelper.createLinear(-2, -2, Gravity.CENTER_HORIZONTAL, 0, 2, 0, 0));
        header.setContentDescription(AppConfig.APP_NAME + ", " + number + ", " + getString(R.string.NM_About));
        header.setOnClickListener(v -> owner.presentFragment(new AboutPreferencesActivity()));
        header.setFocusable(true);
        footer = new FrameLayout(context);
        footer.setPadding(dp(12), dp(5), dp(12), dp(16));
        channel = label(context, 15, "@" + SettingsLinks.CHANNEL);
        channel.setTextDirection(View.TEXT_DIRECTION_LTR);
        channel.setTypeface(AndroidUtilities.bold());
        channel.setMinHeight(dp(48));
        channel.setMinWidth(dp(174));
        channel.setPadding(dp(18), dp(6), dp(18), dp(6));
        channel.setContentDescription(getString(R.string.NM_ProjectChannel) + ", @" + SettingsLinks.CHANNEL);
        channel.setOnClickListener(v -> openChannel.run());
        channel.setOnLongClickListener(v -> {
            owner.showCopyLinkOptions(v, SettingsLinks.CHANNEL_URL);
            return true;
        });
        footer.addView(channel, LayoutHelper.createFrame(-2, -2, Gravity.CENTER_HORIZONTAL));
        updateColors();
    }

    private static TextView label(Context context, int size, String text) {
        TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setGravity(Gravity.CENTER);
        view.setIncludeFontPadding(false);
        view.setText(text);
        return view;
    }

    private static int legible(int ink, int fill, double threshold) {
        fill = ColorUtils.setAlphaComponent(fill, 255);
        int color = ColorUtils.compositeColors(ink, fill);
        if (ColorUtils.calculateContrast(color, fill) >= threshold) return color;
        int target = ColorUtils.calculateLuminance(fill) < 0.18 ? Color.WHITE : Color.BLACK;
        int low = 0, high = 255;
        while (low < high) {
            int mid = (low + high) / 2;
            int candidate = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(color, target, mid / 255f), 255);
            if (ColorUtils.calculateContrast(candidate, fill) < threshold) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return ColorUtils.setAlphaComponent(ColorUtils.blendARGB(color, target, high / 255f), 255);
    }

    void bindScroll(RecyclerView list) {
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(RecyclerView view, int dx, int dy) {
                updateScroll(view);
            }
        });
        list.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateScroll(list));
        header.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateScroll(list));
        ViewTreeObserver.OnPreDrawListener beforeDraw = () -> {
            if (fitToViewport(list)) return false;
            updateScroll(list);
            return true;
        };
        header.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                view.getViewTreeObserver().addOnPreDrawListener(beforeDraw);
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
                view.getViewTreeObserver().removeOnPreDrawListener(beforeDraw);
            }
        });
        if (header.isAttachedToWindow()) header.getViewTreeObserver().addOnPreDrawListener(beforeDraw);
    }

    private boolean fitToViewport(RecyclerView list) {
        if (!list.isShown() || list.isLayoutRequested() || list.isComputingLayout() || list.getHeight() == 0
                || list.getPaddingTop() > 0 && owner.getExistingInAppNotificationPanel() != null
                || !(header.getParent() instanceof View first) || first.getParent() != list
                || list.getAdapter() == null || list.hasPendingAdapterUpdates()) return false;
        int available = list.getHeight() - list.getPaddingTop() - list.getPaddingBottom();
        if (available <= 0) return false;
        RecyclerView.ViewHolder last = list.findViewHolderForAdapterPosition(list.getAdapter().getItemCount() - 1);
        int footerRoom = dp(16) - dp(8);
        int headerRoom = dp(17) - dp(10);
        int logoRoom = dp(72) - dp(52);
        int limit = footerRoom + headerRoom + logoRoom;
        int overflow = last == null ? limit + 1
                : last.itemView.getBottom() - first.getTop() + compactBy - available;
        int shrink = Math.max(0, Math.min(overflow, limit));
        if (shrink == compactBy) return false;
        compactBy = shrink;
        int bottom = Math.min(shrink, footerRoom);
        int gap = Math.min(shrink - bottom, headerRoom);
        int size = dp(72) - (shrink - bottom - gap);
        footer.setPadding(dp(12), dp(5), dp(12), dp(16) - bottom);
        header.setPadding(dp(16), dp(4), dp(16), dp(17) - gap);
        if (mark.getLayoutParams().height != size) {
            mark.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        }
        return true;
    }

    private static float bottomStretchInset(RecyclerView list) {
        float pull = list.getBottomStretchDistance();
        if (!(pull > 0f)) return 0f;
        final double intensity = .016;
        final double falloff = Math.E / .33;
        double stretch = intensity * (pull - Math.expm1(-pull * falloff));
        return (float) (list.getHeight() * stretch / (1.0 + stretch));
    }

    private void updateScroll(RecyclerView list) {
        if (!(header.getParent() instanceof View row) || row.getParent() != list || mark.getHeight() == 0) return;
        float offset = Math.max(0f, list.getPaddingTop() + list.getScrollY() - row.getY() - header.getY()
                - Math.min(0f, list.getTranslationY()) + bottomStretchInset(list));
        float progress = Math.min(1f, offset / mark.getHeight());
        float scale = 1f - progress;
        if (mark.getPivotY() != mark.getHeight() || mark.getPivotX() != mark.getWidth() * .5f) {
            mark.setPivotY(mark.getHeight());
            mark.setPivotX(mark.getWidth() * .5f);
        }
        mark.setScaleX(scale);
        mark.setScaleY(scale);
        mark.setAlpha(1f - fade(progress, .30f, .84f));
        name.setAlpha(1f - fade(offset, name.getTop() - name.getHeight(), name.getTop()));
        version.setAlpha(1f - fade(offset, version.getTop() - version.getHeight(), version.getTop()));
    }

    private static float fade(float value, float start, float end) {
        float t = Math.max(0f, Math.min(1f, (value - start) / Math.max(.0001f, end - start)));
        return t * t * (3f - 2f * t);
    }

    private static int softenLightFold(int wing, int fold) {
        final double maxContrast = 1.65;
        if (ColorUtils.calculateContrast(fold, wing) <= maxContrast) return fold;
        int low = 0, high = 255;
        while (low < high) {
            int mid = (low + high) / 2;
            int color = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(fold, wing, mid / 255f), 255);
            if (ColorUtils.calculateContrast(color, wing) > maxContrast) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return ColorUtils.setAlphaComponent(ColorUtils.blendARGB(fold, wing, high / 255f), 255);
    }

    void updateColors() {
        int page = owner.getThemedColor(Theme.key_windowBackgroundGray);
        int text = owner.getThemedColor(Theme.key_windowBackgroundWhiteBlackText);
        int surface = owner.getThemedColor(Theme.key_windowBackgroundWhite);
        int primary = owner.getThemedColor(Theme.key_windowBackgroundWhiteBlueText);
        boolean monet = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && MonetHelper.isActiveMonetTheme();
        int fill = ColorUtils.setAlphaComponent(monet ? MonetHelper.getSettingsIconBackgroundColor(surface) : surface, 255);
        int ink = monet ? MonetHelper.getSettingsIconForegroundColor(primary) : primary;
        int wing = legible(ink, fill, 3.2);
        int contrast = ColorUtils.calculateLuminance(wing) > ColorUtils.calculateLuminance(fill)
                ? Color.WHITE : Color.BLACK;
        int fold = ColorUtils.setAlphaComponent(ColorUtils.blendARGB(wing, contrast, .55f), 255);
        if (ColorUtils.calculateContrast(fold, wing) < 1.35) {
            fold = legible(ColorUtils.blendARGB(fill, wing, .65f), fill, 3.1);
        } else if (ColorUtils.calculateLuminance(fill) >= 0.5) {
            fold = softenLightFold(wing, fold);
        }
        mark.setColors(fill, fold, wing);
        name.setTextColor(text);
        version.setTextColor(legible(owner.getThemedColor(Theme.key_windowBackgroundWhiteGrayText), page, 4.5));
        int link = legible(monet ? ink : primary, fill, 4.5);
        if (buttonFill != fill || buttonInk != link || channel.getBackground() == null) {
            buttonFill = fill;
            buttonInk = link;
            channel.setTextColor(link);
            channel.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(24), fill,
                    ColorUtils.setAlphaComponent(link, 35)));
        }
    }

    private static final class Mark extends View {
        private final Path shape;
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF bounds = new RectF();
        private int fill, top, bottom;

        Mark(Context context) {
            super(context);
            shape = PathParser.createPathFromPathData(getResources().getString(R.string.nm_brand_plane_body_path));
            shape.computeBounds(bounds, true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setColors(int fill, int top, int bottom) {
            this.fill = fill;
            this.top = top;
            this.bottom = bottom;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float side = Math.min(getWidth(), getHeight());
            float radius = side * .264f;
            brush.setColor(fill);
            canvas.drawRoundRect(0, 0, side, side, radius, radius, brush);
            int save = canvas.save();
            canvas.translate(side * .497f, side * .503f);
            float scale = side * .578f / Math.max(bounds.width(), bounds.height());
            canvas.scale(scale, scale);
            canvas.translate(-bounds.centerX(), -bounds.centerY());
            brush.setColor(bottom);
            canvas.drawPath(shape, brush);
            canvas.rotate(-45, bounds.centerX(), bounds.centerY());
            canvas.clipRect(bounds.centerX() - bounds.width(), bounds.centerY() - bounds.height(),
                    bounds.centerX() + bounds.width(), bounds.centerY());
            canvas.rotate(45, bounds.centerX(), bounds.centerY());
            brush.setColor(top);
            canvas.drawPath(shape, brush);
            canvas.restoreToCount(save);
        }
    }
}
