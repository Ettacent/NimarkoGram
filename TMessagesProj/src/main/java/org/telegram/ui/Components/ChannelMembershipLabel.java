/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui.Components;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;

import androidx.core.content.ContextCompat;

import app.nimarkogram.messenger.icons.IconResources;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;

import static org.telegram.messenger.AndroidUtilities.dp;

final class ChannelMembershipLabel {
    private final Context context;
    private final int leadingId, trailingId;
    private final CharSequence text, compactText;
    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private Drawable leading, trailing;
    private long iconGeneration = Long.MIN_VALUE;
    private int width = -1, height = -1, leadingSize, trailingSize, gap, groupWidth;
    private boolean rtl;
    private float textSize;
    private StaticLayout layout;

    ChannelMembershipLabel(Context context, CharSequence text, CharSequence compactText, int leading, int trailing) {
        this.context = context;
        this.text = TextUtils.stringOrSpannedString(text);
        this.compactText = TextUtils.stringOrSpannedString(compactText);
        leadingId = leading;
        trailingId = trailing;
        paint.setTypeface(AndroidUtilities.bold());
    }

    boolean matches(CharSequence text, CharSequence compactText, int lead, int trail) {
        return leadingId == lead && trailingId == trail && TextUtils.equals(this.text, text)
                && TextUtils.equals(this.compactText, compactText);
    }

    void draw(Canvas canvas, int width, int height, int color, float topOffset) {
        if (width <= 0 || height <= 0) return;
        long generation = context.getResources() instanceof IconResources pack
                ? pack.getReplacementGeneration() : 0L;
        if (generation != iconGeneration) {
            iconGeneration = generation;
            leading = load(leadingId);
            trailing = load(trailingId);
            this.width = -1;
        }
        final boolean rtl = LocaleController.isRTL;
        final float textSize = sp(15f);
        if (width != this.width || height != this.height || rtl != this.rtl || textSize != this.textSize) {
            this.width = width;
            this.height = height;
            this.rtl = rtl;
            this.textSize = textSize;
            fit(width, height);
        }
        if (layout == null) return;
        paint.setColor(color);
        int start = (width - groupWidth) / 2;
        float centerY = height / 2f + topOffset;
        if (rtl) {
            drawIcon(canvas, trailing, trailingSize, start, centerY, color);
            start += trailingSize + (trailingSize > 0 ? gap : 0);
        } else {
            drawIcon(canvas, leading, leadingSize, start, centerY, color);
            start += leadingSize + (leadingSize > 0 ? gap : 0);
        }
        canvas.save();
        canvas.translate(start, centerY - layout.getHeight() / 2f);
        layout.draw(canvas);
        canvas.restore();
        start += layout.getWidth();
        if (rtl) drawIcon(canvas, leading, leadingSize, start + gap, centerY, color);
        else drawIcon(canvas, trailing, trailingSize, start + gap, centerY, color);
    }

    private void fit(int width, int height) {
        int inner = Math.max(1, width - 2 * Math.min(dp(8), width / 8));
        gap = Math.min(dp(5), inner / 12);
        trailingSize = trailing == null ? 0 : Math.min(dp(18), inner / 4);
        int budget = Math.max(1, inner - trailingSize - (trailingSize > 0 ? gap : 0));
        paint.setTextSize(textSize);
        int desired = desiredWidth(text);
        int preferredLeading = trailing == null ? dp(24) : dp(20);
        leadingSize = leading != null && budget >= desired + preferredLeading + gap ? preferredLeading : 0;
        if (leadingSize > 0) budget -= leadingSize + gap;

        layout = makeLayout(text, budget, height);
        if (isEllipsized()) {
            inner = Math.max(1, width - 2 * Math.min(dp(6), width / 8));
            gap = Math.min(dp(3), inner / 12);
            leadingSize = 0;
            trailingSize = trailing == null ? 0 : Math.min(dp(16), inner / 4);
            budget = Math.max(1, inner - trailingSize - (trailingSize > 0 ? gap : 0));
            paint.setTextSize(sp(14f));
            layout = makeLayout(text, budget, height);
            if (isEllipsized()) {
                paint.setTextSize(sp(13f));
                layout = makeLayout(text, budget, height);
            }
            if (isEllipsized() && !TextUtils.isEmpty(compactText)) {
                paint.setTextSize(sp(14f));
                layout = makeLayout(compactText, budget, height);
                if (isEllipsized()) {
                    paint.setTextSize(sp(13f));
                    layout = makeLayout(compactText, budget, height);
                }
            }
        }
        groupWidth = layout.getWidth()
                + (leadingSize > 0 ? leadingSize + gap : 0)
                + (trailingSize > 0 ? trailingSize + gap : 0);
    }

    private boolean isEllipsized() {
        return layout.getEllipsisCount(layout.getLineCount() - 1) != 0;
    }

    private StaticLayout makeLayout(CharSequence text, int budget, int height) {
        Paint.FontMetricsInt metrics = paint.getFontMetricsInt();
        int maxLines = Math.max(1, Math.min(2,
                (height - dp(4)) / Math.max(1, metrics.descent - metrics.ascent)));
        int layoutWidth = Math.max(1, Math.min(budget, desiredWidth(text)));
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, layoutWidth)
                .setTextDirection(rtl ? TextDirectionHeuristics.FIRSTSTRONG_RTL : TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build();
    }

    private int desiredWidth(CharSequence text) {
        return (int) Math.ceil(Layout.getDesiredWidth(text, paint));
    }

    private float sp(float size) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, context.getResources().getDisplayMetrics());
    }

    private Drawable load(int id) {
        Drawable drawable = id == 0 ? null : ContextCompat.getDrawable(context, id);
        return drawable == null ? null : drawable.mutate();
    }

    private static void drawIcon(Canvas canvas, Drawable icon, int size, int x, float centerY, int color) {
        if (icon == null || size == 0) return;
        int y = Math.round(centerY - size / 2f);
        icon.setBounds(x, y, x + size, y + size);
        icon.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        icon.draw(canvas);
    }
}
