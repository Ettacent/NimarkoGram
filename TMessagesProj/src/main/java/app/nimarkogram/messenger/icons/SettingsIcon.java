/* Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.icons;

import android.content.res.Resources;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.VectorDrawable;
import android.widget.ImageView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;

import app.nimarkogram.messenger.AppConfig;

public final class SettingsIcon {
    private static final ThreadLocal<Matrix> matrices = new ThreadLocal<Matrix>() {
        @Override
        protected Matrix initialValue() {
            return new Matrix();
        }
    };

    private SettingsIcon() {}

    public static int appliedPack(Resources resources) {
        return resources instanceof IconResources icons ? icons.getAppliedSelection() : AppConfig.ICON_REPLACE_NONE;
    }

    public static boolean hasProfile(int sourceId) {
        return SettingsIconMetrics.get(sourceId) != null;
    }

    public static int resolve(int sourceId, int pack) {
        if (pack == AppConfig.ICON_REPLACE_SOLAR
                && (sourceId == R.drawable.settings_data || sourceId == R.drawable.msg_filled_datausage)) {
            return R.drawable.ng_settings_data_solar;
        }
        if (pack == AppConfig.ICON_REPLACE_PLUMPY) {
            if (sourceId == R.drawable.msg_archive_stories) return R.drawable.msg_archive;
            if (sourceId == R.drawable.msg_premium_avatar) return R.drawable.settings_account;
        }
        return sourceId;
    }

    public static void set(ImageView view, int sourceId, int slotDp) {
        int pack = appliedPack(view.getContext().getResources());
        view.setImageResource(resolve(sourceId, pack));
        fit(view, sourceId, pack, slotDp);
    }

    public static void reset(ImageView view, ImageView.ScaleType scaleType) {
        if (view.getScaleType() == ImageView.ScaleType.MATRIX) {
            view.setImageMatrix(null);
            view.setScaleType(scaleType);
        }
    }

    public static void fitInTile(ImageView view, int sourceId, int pack) {
        float offset = ((AndroidUtilities.dp(28) - AndroidUtilities.dp(24)) & 1) * .5f;
        fit(view, sourceId, pack, 24, offset);
    }

    public static void fit(ImageView view, int sourceId, int pack, int slotDp) {
        fit(view, sourceId, pack, slotDp, 0f);
    }

    private static void fit(ImageView view, int sourceId, int pack, int slotDp, float offset) {
        Drawable drawable = view.getDrawable();
        float[] profile = SettingsIconMetrics.get(sourceId);
        if (profile == null || drawable == null || drawable.getIntrinsicWidth() <= 0 || drawable.getIntrinsicHeight() <= 0) {
            reset(view, slotDp == 24 ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER);
            return;
        }

        int slot = AndroidUtilities.dp(slotDp);
        int width = slot - view.getPaddingLeft() - view.getPaddingRight();
        int height = slot - view.getPaddingTop() - view.getPaddingBottom();
        float base = Math.min(AndroidUtilities.dp(24), Math.min(width, height));
        if (base <= 0) {
            reset(view, ImageView.ScaleType.FIT_CENTER);
            return;
        }
        int index = SettingsIconMetrics.offset(pack);
        int iw = drawable.getIntrinsicWidth();
        int ih = drawable.getIntrinsicHeight();
        boolean snap = drawable instanceof VectorDrawable;
        float side = base * profile[index];
        float scale = (snap ? Math.round(side) : side) / Math.max(iw, ih);
        float dx = offset + (width - iw * scale) * .5f + profile[index + 1] * base / 24f;
        float dy = offset + (height - ih * scale) * .5f + profile[index + 2] * base / 24f;
        Matrix matrix = matrices.get();
        matrix.setScale(scale, scale);
        matrix.postTranslate(snap ? Math.round(dx) : dx, snap ? Math.round(dy) : dy);
        view.setScaleType(ImageView.ScaleType.MATRIX);
        view.setImageMatrix(matrix);
    }
}
