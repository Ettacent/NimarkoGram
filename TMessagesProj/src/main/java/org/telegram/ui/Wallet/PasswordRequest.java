/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Wallet;

import android.app.Activity;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLMethod;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.PhotoViewer;
import org.telegram.ui.TwoStepVerificationActivity;
import org.telegram.ui.TwoStepVerificationSetupActivity;

public class PasswordRequest {

    public interface Navigation {
        boolean isCurrent();
        boolean present(BaseFragment child, boolean sheet);
        void finish(BaseFragment child, Runnable whenClosed);
        default void cancel() {}
    }

    public static <Result extends TLObject> void open(
        int currentAccount,
        Utilities.CallbackReturn<TLGen_InputCheckPasswordSRP, TLMethod<Result>> makeRequest,
        Utilities.Callback3<Result, TLRPC.TL_error, TLGen_InputCheckPasswordSRP> done
    ) {
        open(currentAccount, makeRequest, done, false, true);
    }

    public static <Result extends TLObject> void open(
        int currentAccount,
        Utilities.CallbackReturn<TLGen_InputCheckPasswordSRP, TLMethod<Result>> makeRequestReturn,
        Utilities.Callback3<Result, TLRPC.TL_error, TLGen_InputCheckPasswordSRP> done,
        boolean sheet,
        boolean progress
    ) {
        openWithNavigation(currentAccount, makeRequestReturn, done, sheet, progress, null);
    }

    public static <Result extends TLObject> void openWithNavigation(
        int currentAccount,
        Utilities.CallbackReturn<TLGen_InputCheckPasswordSRP, TLMethod<Result>> makeRequestReturn,
        Utilities.Callback3<Result, TLRPC.TL_error, TLGen_InputCheckPasswordSRP> done,
        boolean sheet, boolean progress, Navigation navigation
    ) {
        openWithNavigation(currentAccount, makeRequestReturn, done, sheet, progress, navigation, null);
    }

    static <Result extends TLObject> void openWithNavigation(
        int currentAccount,
        Utilities.CallbackReturn<TLGen_InputCheckPasswordSRP, TLMethod<Result>> makeRequestReturn,
        Utilities.Callback3<Result, TLRPC.TL_error, TLGen_InputCheckPasswordSRP> done,
        boolean sheet, boolean progress, Navigation navigation, Runnable cancelled
    ) {
        init(currentAccount, makeRequestReturn, null, null, null, done, sheet, progress,
                new RequestScope(currentAccount, null, navigation, cancelled));
    }

    public static <Result extends TLObject> void open(
        int currentAccount,
        Utilities.Callback2<TLGen_InputCheckPasswordSRP, Utilities.Callback<TLMethod<Result>>> makeRequestCallback,
        Utilities.Callback3<Result, TLRPC.TL_error, TLGen_InputCheckPasswordSRP> done,
        boolean sheet,
        boolean progress
    ) {
        init(currentAccount, null, makeRequestCallback, null, null, done, sheet, progress, new RequestScope(currentAccount, null, null));
    }

    public static <Result extends TLObject> void open(
        int currentAccount,
        Utilities.CallbackReturn<TLGen_InputCheckPasswordSRP, TLMethod<Result>> makeRequest,
        Utilities.Callback3<Result, TLRPC.TL_error, TLGen_InputCheckPasswordSRP> done,
        boolean sheet, boolean progress, Runnable cleanup
    ) {
        init(currentAccount, makeRequest, null, null, null, done, sheet, progress, new RequestScope(currentAccount, cleanup, null));
    }

    public static <Result extends TLObject> void open(
        int currentAccount,
        Utilities.Callback2<TLGen_InputCheckPasswordSRP, Utilities.Callback<TLMethod<Result>>> makeRequest,
        Utilities.Callback3<Result, TLRPC.TL_error, TLGen_InputCheckPasswordSRP> done,
        boolean sheet, boolean progress, Runnable cleanup
    ) {
        init(currentAccount, null, makeRequest, null, null, done, sheet, progress, new RequestScope(currentAccount, cleanup, null));
    }

    public static <Result extends TLObject> void open(
        int currentAccount,
        Utilities.CallbackReturn<TLGen_InputCheckPasswordSRP, TLMethod<Result>> makeRequest,
        Utilities.Callback3<Result, TLRPC.TL_error, TLGen_InputCheckPasswordSRP> done,
        boolean sheet, boolean progress, Runnable cleanup, Runnable cancelled
    ) {
        init(currentAccount, makeRequest, null, null, null, done, sheet, progress,
                new RequestScope(currentAccount, cleanup, null, cancelled));
    }

    private static final class RequestScope {
        final Runnable cleanup;
        final Runnable cancelled;
        final Navigation navigation;
        final int currentAccount;
        final int selectedAccount = UserConfig.selectedAccount;
        final long generation;
        BaseFragment child;

        boolean finished;
        boolean delivering;
        boolean completed;

        RequestScope(int currentAccount, Runnable cleanup, Navigation navigation) {
            this(currentAccount, cleanup, navigation, null);
        }

        RequestScope(int currentAccount, Runnable cleanup, Navigation navigation, Runnable cancelled) {
            this.currentAccount = currentAccount;
            this.cleanup = cleanup;
            this.navigation = navigation;
            this.cancelled = cancelled;
            generation = GramWallet.getLifecycleGeneration(currentAccount);
        }

        boolean current() {
            if (finished) return false;
            if (UserConfig.selectedAccount != selectedAccount
                    || !GramWallet.isLifecycleGenerationCurrent(currentAccount, generation)
                    || navigation != null && !navigation.isCurrent()) {
                close();
                return false;
            }
            return true;
        }

        void close() {
            if (finished) return;
            finished = true;
            try {
                if (cleanup != null) cleanup.run();
            } finally {
                if (!completed) {
                    try {
                        if (navigation != null) navigation.cancel();
                    } finally {
                        if (cancelled != null) cancelled.run();
                    }
                }
            }
        }

        boolean present(BaseFragment parent, TwoStepVerificationActivity fragment, boolean sheet) {
            if (!current()) return false;
            if (parent.getCurrentAccount() != currentAccount) { close(); return false; }
            if (navigation != null) {
                if (child != null || !navigation.present(fragment, sheet)) { close(); return false; }
            } else if (sheet) {
                BaseFragment.BottomSheetParams params = new BaseFragment.BottomSheetParams();
                params.transitionFromLeft = true;
                params.allowNestedScroll = false;
                if (parent.showAsSheet(fragment, params) == null) { close(); return false; }
            } else if (!parent.presentFragment(fragment)) {
                close();
                return false;
            }
            child = fragment;
            return true;
        }

        void complete(TwoStepVerificationActivity fragment, Runnable done) {
            if (delivering || !current()) return;
            delivering = true;
            try {
                if (fragment != null) fragment.needHideProgress();
                if (navigation != null && fragment != null) {
                    if (child != fragment) return;
                    navigation.finish(fragment, () -> {
                        if (completed || !current()) return;
                        completed = true;
                        done.run();
                    });
                } else {
                    if (fragment != null) fragment.finishFragment();
                    completed = true;
                    done.run();
                }
            } finally { close(); }
        }
        TwoStepVerificationActivity passwordFragment() {
            return new TwoStepVerificationActivity() {
                private boolean wasPaused;
                private final Runnable cancelAfterPause = () -> {
                    if (wasPaused && navigation != null && !delivering) RequestScope.this.close();
                };

                @Override public void onPause() {
                    super.onPause();
                    wasPaused = true;
                }

                @Override public void onResume() {
                    super.onResume();
                    if (wasPaused) AndroidUtilities.runOnUIThread(cancelAfterPause);
                }

                @Override public void onBecomeFullyVisible() {
                    super.onBecomeFullyVisible();
                    if (wasPaused) AndroidUtilities.runOnUIThread(cancelAfterPause);
                }

                @Override public void prepareFragmentToSlide(boolean topFragment, boolean beginSlide) {
                    super.prepareFragmentToSlide(topFragment, beginSlide);
                    if (topFragment && !beginSlide) AndroidUtilities.runOnUIThread(cancelAfterPause);
                }

                @Override public void onFragmentDestroy() {
                    super.onFragmentDestroy();
                    AndroidUtilities.cancelRunOnUIThread(cancelAfterPause);
                    if (!delivering) RequestScope.this.close();
                }
            };
        }
        void setDelegate(TwoStepVerificationActivity fragment, Utilities.Callback<TLGen_InputCheckPasswordSRP> delegate) {
            final boolean[] submitted = { false };
            fragment.setDelegate(1, password -> {
                if (submitted[0] || !current()) return;
                submitted[0] = true;
                delegate.run(password);
            });
        }
    }

    private static <Result extends TLObject> void init(
        int currentAccount,
        Utilities.CallbackReturn<TLGen_InputCheckPasswordSRP, TLMethod<Result>> makeRequestReturn,
        Utilities.Callback2<TLGen_InputCheckPasswordSRP, Utilities.Callback<TLMethod<Result>>> makeRequestCallback,
        TLGen_InputCheckPasswordSRP password,
        TwoStepVerificationActivity passwordFragment,
        Utilities.Callback3<Result, TLRPC.TL_error, TLGen_InputCheckPasswordSRP> done,
        boolean sheet,
        boolean progress,
        RequestScope scope
    ) {
        if (!scope.current()) return;
        final BaseFragment lastFragment = LaunchActivity.getSafeLastFragment();
        if (lastFragment == null || lastFragment.getCurrentAccount() != currentAccount || lastFragment.getContext() == null) {
            scope.close();
            return;
        }
        final Activity parentActivity = lastFragment.getParentActivity();
        final TLGen_User currentUser = UserConfig.getInstance(currentAccount).getCurrentUser();
        if (parentActivity == null || currentUser == null) { scope.close(); return; }

        final AlertDialog progressDialog = new AlertDialog(lastFragment.getContext(), AlertDialog.ALERT_TYPE_SPINNER);
        if (progress) progressDialog.showDelayed(250);

        final Utilities.Callback<TLMethod<Result>> send = request -> {
            if (!scope.current() || request == null) {
                progressDialog.dismiss();
                scope.close();
                return;
            }
            ConnectionsManager.getInstance(currentAccount).sendRequestTyped(request, AndroidUtilities::runOnUIThread, (response, error) -> {
                progressDialog.dismiss();
                if (!scope.current()) return;
                if (error != null) {
                    if ("PASSWORD_MISSING".equals(error.text)
                            || error.text != null && (error.text.startsWith("PASSWORD_TOO_FRESH_") || error.text.startsWith("SESSION_TOO_FRESH_"))) {
                        if (passwordFragment != null) {
                            passwordFragment.needHideProgress();
                        }
                        ConnectionsManager.getInstance(currentAccount).sendRequestTyped(new TLMethod_account_getPassword(), AndroidUtilities::runOnUIThread, (response2, error2) -> {
                            if (!scope.current()) return;
                            if (error2 == null) {
                                TwoStepVerificationActivity passwordFragment2 = scope.passwordFragment();
                                passwordFragment2.setCurrentAccount(currentAccount);
                                scope.setDelegate(passwordFragment2, enteredPassword -> init(currentAccount, makeRequestReturn, makeRequestCallback, enteredPassword, passwordFragment2, done, sheet, progress, scope));
                                passwordFragment2.setPassword(response2);
                                final BaseFragment lastFragment2 = LaunchActivity.getSafeLastFragment();
                                if (lastFragment2 == null || lastFragment2.getContext() == null) { scope.close(); return; }
                                scope.present(lastFragment2, passwordFragment2, sheet);
                            } else {
                                scope.close();
                                AlertDialog.Builder builder = new AlertDialog.Builder(parentActivity);
                                builder.setTitle(LocaleController.getString(R.string.EditAdminTransferAlertTitle));

                                LinearLayout linearLayout = new LinearLayout(parentActivity);
                                linearLayout.setPadding(AndroidUtilities.dp(24), AndroidUtilities.dp(2), AndroidUtilities.dp(24), 0);
                                linearLayout.setOrientation(LinearLayout.VERTICAL);
                                builder.setView(linearLayout);

                                TextView messageTextView = new TextView(parentActivity);
                                ThemeBind.textColor(messageTextView, Theme.key_dialogTextBlack);
                                messageTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
                                messageTextView.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP);
                                messageTextView.setText(AndroidUtilities.replaceTags(LocaleController.getString(R.string.WithdrawChannelAlertText)));
                                linearLayout.addView(messageTextView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

                                LinearLayout linearLayout2 = new LinearLayout(parentActivity);
                                linearLayout2.setOrientation(LinearLayout.HORIZONTAL);
                                linearLayout.addView(linearLayout2, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 11, 0, 0));

                                ImageView dotImageView = new ImageView(parentActivity);
                                dotImageView.setImageResource(R.drawable.list_circle);
                                dotImageView.setPadding(LocaleController.isRTL ? AndroidUtilities.dp(11) : 0, AndroidUtilities.dp(9), LocaleController.isRTL ? 0 : AndroidUtilities.dp(11), 0);
                                ThemeBind.colorFilter(dotImageView, Theme.key_dialogTextBlack, PorterDuff.Mode.MULTIPLY);

                                messageTextView = new TextView(parentActivity);
                                ThemeBind.textColor(messageTextView, Theme.key_dialogTextBlack);
                                messageTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
                                messageTextView.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP);
                                messageTextView.setText(AndroidUtilities.replaceTags(LocaleController.getString(R.string.EditAdminTransferAlertText1)));
                                if (LocaleController.isRTL) {
                                    linearLayout2.addView(messageTextView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
                                    linearLayout2.addView(dotImageView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.RIGHT));
                                } else {
                                    linearLayout2.addView(dotImageView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
                                    linearLayout2.addView(messageTextView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
                                }

                                linearLayout2 = new LinearLayout(parentActivity);
                                linearLayout2.setOrientation(LinearLayout.HORIZONTAL);
                                linearLayout.addView(linearLayout2, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 11, 0, 0));

                                dotImageView = new ImageView(parentActivity);
                                dotImageView.setImageResource(R.drawable.list_circle);
                                dotImageView.setPadding(LocaleController.isRTL ? AndroidUtilities.dp(11) : 0, AndroidUtilities.dp(9), LocaleController.isRTL ? 0 : AndroidUtilities.dp(11), 0);
                                ThemeBind.colorFilter(dotImageView, Theme.key_dialogTextBlack, PorterDuff.Mode.MULTIPLY);

                                messageTextView = new TextView(parentActivity);
                                ThemeBind.textColor(messageTextView, Theme.key_dialogTextBlack);
                                messageTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
                                messageTextView.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP);
                                messageTextView.setText(AndroidUtilities.replaceTags(LocaleController.getString(R.string.EditAdminTransferAlertText2)));
                                if (LocaleController.isRTL) {
                                    linearLayout2.addView(messageTextView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
                                    linearLayout2.addView(dotImageView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.RIGHT));
                                } else {
                                    linearLayout2.addView(dotImageView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));
                                    linearLayout2.addView(messageTextView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
                                }

                                if ("PASSWORD_MISSING".equals(error.text)) {
                                    builder.setPositiveButton(LocaleController.getString(R.string.EditAdminTransferSetPassword), (dialogInterface, i) -> {
                                        if (GramWallet.isLifecycleGenerationCurrent(currentAccount, scope.generation)
                                                && LaunchActivity.getSafeLastFragment() == lastFragment) {
                                            lastFragment.presentFragment(new TwoStepVerificationSetupActivity(currentAccount, TwoStepVerificationSetupActivity.TYPE_INTRO, null));
                                        }
                                    });
                                    builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
                                } else {
                                    messageTextView = new TextView(parentActivity);
                                    ThemeBind.textColor(messageTextView, Theme.key_dialogTextBlack);
                                    messageTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
                                    messageTextView.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP);
                                    messageTextView.setText(LocaleController.getString(R.string.EditAdminTransferAlertText3));
                                    linearLayout.addView(messageTextView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 11, 0, 0));

                                    builder.setNegativeButton(LocaleController.getString(R.string.OK), null);
                                }
                                if (passwordFragment != null) {
                                    passwordFragment.showDialog(builder.create());
                                } else {
                                    lastFragment.showDialog(builder.create());
                                }
                            }
                        }, ConnectionsManager.RequestFlagWithoutLogin);
                    } else if ("SRP_ID_INVALID".equals(error.text)) {
                        ConnectionsManager.getInstance(currentAccount).sendRequestTyped(new TLMethod_account_getPassword(), AndroidUtilities::runOnUIThread, (response2, error2) -> {
                            if (!scope.current()) return;
                            if (error2 == null) {
                                TwoStepVerificationActivity fragment = passwordFragment;
                                if (fragment == null) {
                                    fragment = scope.passwordFragment();
                                    final TwoStepVerificationActivity newFragment = fragment;
                                    fragment.setCurrentAccount(currentAccount);
                                    scope.setDelegate(fragment, password2 -> init(currentAccount, makeRequestReturn, makeRequestCallback, password2, newFragment, done, sheet, progress, scope));
                                    fragment.setPassword(response2);
                                    fragment.preload(() -> {
                                        final BaseFragment lastFragment2 = LaunchActivity.getSafeLastFragment();
                                        if (!scope.current()) return;
                                        if (lastFragment2 == null) { scope.close(); return; }
                                        scope.present(lastFragment2, newFragment, sheet);
                                    });
                                }
                                TLGen_account_Password currentPassword = (TLGen_account_Password) response2;
                                fragment.setCurrentPasswordInfo(null, currentPassword);
                                TwoStepVerificationActivity.initPasswordNewAlgo(currentPassword);
                                if (passwordFragment == null) return;
                                init(currentAccount, makeRequestReturn, makeRequestCallback, fragment.getNewSrpPassword(), fragment, done, sheet, progress, scope);
                            } else {
                                scope.close();
                            }
                        }, ConnectionsManager.RequestFlagWithoutLogin);
                    } else {
                        scope.complete(passwordFragment, () -> done.run(response, error, password));
                    }
                } else {
                    scope.complete(passwordFragment, () -> done.run(response, error, password));
                }
            });
        };
        if (makeRequestReturn != null) {
            send.run(makeRequestReturn.run(password));
        } else if (makeRequestCallback != null) {
            makeRequestCallback.run(password, send);
        }
    }

}
