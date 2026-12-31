/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import androidx.annotation.NonNull;
import androidx.core.view.WindowInsetsCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BotWebViewVibrationEffect;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.ProfileUpdates;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleActionBarDoneButton;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Cells.EditTextCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.SectionsScrollView;

import java.util.ArrayList;
import java.util.HashSet;

public class ChangeNameActivity extends BaseFragment {

    private EditTextCell firstNameField;
    private EditTextCell lastNameField;
    private SimpleActionBarDoneButton doneButton;
    private boolean savingName;
    private SectionsScrollView scrollView;

    private Theme.ResourcesProvider resourcesProvider;

    private final static int done_button = 1;

    private int shiftDp = -4;

    private static final int NAME_INPUT_TYPE = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT;

    public ChangeNameActivity(Theme.ResourcesProvider resourcesProvider) {
        this.resourcesProvider = resourcesProvider;
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    protected SectionsScrollView getScrollViewForSimpleGlass() {
        return scrollView;
    }

    @Override
    public WindowInsetsCompat onInsetsInternal(@NonNull View view, @NonNull WindowInsetsCompat windowInsets) {
        final WindowInsetsCompat result = super.onInsetsInternal(view, windowInsets);
        final int imeInset = windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
        if (scrollView != null && imeInset > mSystemInsets.bottom) {
            scrollView.setPadding(scrollView.getPaddingLeft(), scrollView.getPaddingTop(), scrollView.getPaddingRight(), scrollView.getPaddingBottom() + imeInset - mSystemInsets.bottom);
        }
        return result;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(LocaleController.getString(R.string.EditName));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == done_button) {
                    processDone();
                }
            }
        });
        doneButton = simpleActionBar.createDoneButton(done_button, LocaleController.getString(R.string.Done));

        TLGen_User user = MessagesController.getInstance(currentAccount).getUser(UserConfig.getInstance(currentAccount).getClientUserId());
        if (user == null) {
            user = UserConfig.getInstance(currentAccount).getCurrentUser();
        }

        final FrameLayout frameLayout = new FrameLayout(context);
        fragmentView = frameLayout;

        final SectionsScrollView.SectionsLinearLayout contentLayout = new SectionsScrollView.SectionsLinearLayout(context);
        contentLayout.setOrientation(LinearLayout.VERTICAL);
        scrollView = new SectionsScrollView(context, contentLayout, resourcesProvider, false);
        scrollView.setFillViewport(true);
        scrollView.setVerticalScrollBarEnabled(false);
        ThemeBind.backgroundColor(scrollView, Theme.key_windowBackgroundGray, resourcesProvider);
        scrollView.addView(contentLayout, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        frameLayout.addView(scrollView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        firstNameField = new EditTextCell(context, LocaleController.getString(R.string.FirstName), false, false, -1, resourcesProvider) {
            @Override
            protected void onTextChanged(CharSequence newText) {
                super.onTextChanged(newText);
                checkDone(true);
            }
        };
        ThemeBind.backgroundColor(firstNameField, Theme.key_windowBackgroundWhite, resourcesProvider);
        firstNameField.setDivider(true);
        firstNameField.editText.setInputType(NAME_INPUT_TYPE);
        firstNameField.editText.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        firstNameField.editText.setOnEditorActionListener((textView, i, keyEvent) -> {
            if (i == EditorInfo.IME_ACTION_NEXT) {
                lastNameField.editText.requestFocus();
                lastNameField.editText.setSelection(lastNameField.editText.length());
                return true;
            }
            return false;
        });
        contentLayout.addView(firstNameField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        lastNameField = new EditTextCell(context, LocaleController.getString(R.string.LastName), false, false, -1, resourcesProvider);
        ThemeBind.backgroundColor(lastNameField, Theme.key_windowBackgroundWhite, resourcesProvider);
        lastNameField.editText.setInputType(NAME_INPUT_TYPE);
        lastNameField.whenHitEnter(this::processDone);
        contentLayout.addView(lastNameField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        if (user != null) {
            firstNameField.setText(user.first_name);
            firstNameField.editText.setSelection(firstNameField.editText.length());
            lastNameField.setText(user.last_name);
        }
        checkDone(false);
        doneButton.setLoading(savingName, false);

        return fragmentView;
    }

    private void checkDone(boolean animated) {
        if (doneButton == null || firstNameField == null) return;
        doneButton.setActive(!TextUtils.isEmpty(firstNameField.getText()), animated);
    }

    private void processDone() {
        if (savingName || isFinished || currentAccount != UserConfig.selectedAccount) return;
        if (TextUtils.isEmpty(firstNameField.getText())) {
            if (!app.nimarkogram.messenger.AppConfig.disableVibration) BotWebViewVibrationEffect.APP_ERROR.vibrate();
            AndroidUtilities.shakeViewSpring(firstNameField, shiftDp = -shiftDp);
            return;
        }
        saveName();
    }

    @Override
    public void onResume() {
        super.onResume();
        SharedPreferences preferences = MessagesController.getGlobalMainSettings();
        boolean animations = preferences.getBoolean("view_animations", true);
        if (!animations) {
            firstNameField.editText.requestFocus();
            AndroidUtilities.showKeyboard(firstNameField.editText);
        }
    }

    private void saveName() {
        final TLGen_User currentUser = getUserConfig().getCurrentUser();
        if (currentUser == null || lastNameField.getText() == null || firstNameField.getText() == null) return;
        final String newFirst = firstNameField.getText().toString();
        final String newLast = lastNameField.getText().toString();
        if (newFirst.equals(currentUser.first_name) && newLast.equals(currentUser.last_name == null ? "" : currentUser.last_name)) {
            finishFragment();
            return;
        }
        savingName = true;
        doneButton.setLoading(true, true);
        final TLMethod_account_updateProfile req = new TLMethod_account_updateProfile();
        req.first_name = newFirst;
        req.last_name = newLast;
        final ProfileUpdates.Change edit = getMessagesController().profileUpdates().begin();
        getConnectionsManager().sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!edit.isCurrent()) return;
            final boolean saved = error == null && edit.apply(req, response);
            savingName = false;
            if (isFinished || currentAccount != UserConfig.selectedAccount || doneButton == null) return;
            doneButton.setLoading(false, true);
            if (saved) {
                if (TextUtils.equals(newFirst, firstNameField.getText()) && TextUtils.equals(newLast, lastNameField.getText())) {
                    finishFragment();
                }
            } else if (error != null) {
                BulletinFactory.showError(error);
            } else {
                BulletinFactory.showError(LocaleController.getString(R.string.UnknownError));
            }
        }));
    }

    @Override
    public Theme.ResourcesProvider getResourceProvider() {
        return resourcesProvider;
    }

    @Override
    public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        if (isOpen) {
            AndroidUtilities.runOnUIThread(() -> {
                if (firstNameField != null) {
                    firstNameField.editText.requestFocus();
                    AndroidUtilities.showKeyboard(firstNameField.editText);
                }
            }, 100);
        }
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        return new ArrayList<>();
    }

    @Override
    public void addThemeColorKeys(HashSet<Integer> keys) {
        super.addThemeColorKeys(keys);
        keys.add(Theme.key_windowBackgroundGray);
        keys.add(Theme.key_windowBackgroundWhite);
        keys.add(Theme.key_windowBackgroundWhiteBlackText);
        keys.add(Theme.key_windowBackgroundWhiteHintText);
    }
}
