/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences.components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.EditTextCaption;
import org.telegram.ui.Components.LayoutHelper;

public final class TypingPreview extends FrameLayout implements Theme.Colorable {
    private final EditTextCaption input;
    private final Theme.ResourcesProvider colors;

    public TypingPreview(Context context, Theme.ResourcesProvider colors) {
        super(context);
        this.colors = colors;
        setFocusableInTouchMode(true);
        setDescendantFocusability(FOCUS_BEFORE_DESCENDANTS);
        input = new EditTextCaption(context, colors);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_DONE);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        input.setMaxLines(3);
        input.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) input.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        input.setMinHeight(dp(48));
        input.setGravity(Gravity.CENTER_VERTICAL | (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT));
        input.setPadding(dp(15), dp(10), dp(15), dp(10));
        input.setHint(LocaleController.getString(R.string.NM_PV_TryTyping));
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            endEditing();
            return true;
        });
        addView(input, LayoutHelper.createFrame(-1, -2, Gravity.CENTER_VERTICAL, 12, 12, 12, 12));
        updateColors();
    }

    public void endEditing() {
        if (input.hasFocus()) {
            requestFocus();
            AndroidUtilities.hideKeyboard(input);
        }
    }

    @Override public void updateColors() {
        input.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, colors));
        input.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText, colors));
        input.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueHeader, colors));
        input.setBackground(Theme.createRoundRectDrawable(dp(22), Theme.getColor(Theme.key_windowBackgroundGray, colors)));
    }
}
