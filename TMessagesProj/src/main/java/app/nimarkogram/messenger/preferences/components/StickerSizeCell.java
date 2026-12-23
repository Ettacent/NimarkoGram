/* Modifications Copyright (C) 2026 Ettacent */


package app.nimarkogram.messenger.preferences.components;

import android.content.Context;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.LayoutHelper;

import app.nimarkogram.messenger.AppConfig;

public class StickerSizeCell extends PreviewSliderCell {
    private final StickerSizePreviewCell preview;

    public StickerSizeCell(Context context, BaseFragment fragment) {
        super(context, R.string.NM_StickerSize, R.string.NM_StickerSizeSmall, R.string.NM_StickerSizeBig,
                AppConfig.STICKER_SIZE_MIN, AppConfig.STICKER_SIZE_MAX, AppConfig.stickerSize);
        preview = new StickerSizePreviewCell(context, fragment, fragment == null ? null : fragment.getParentLayout());
        addView(preview, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
    }

    @Override float storedValue() { return AppConfig.stickerSize; }
    @Override void storeValue(float value) { AppConfig.setStickerSize(value); }
    @Override void applyPreview(float value) { preview.setSize(value); }

    public void prepareTimeChange() { preview.prepareTransition(); }
    public void refreshPreview() { preview.update(); }
}
