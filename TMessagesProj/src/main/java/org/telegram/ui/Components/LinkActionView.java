/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.graphics.PorterDuff;
import android.content.DialogInterface;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.collection.LongSparseArray;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.DialogCell;

import java.util.ArrayList;

public class LinkActionView extends LinearLayout {

    TextView linkView;
    private final TextView incomingLinkView;
    String link;
    BaseFragment fragment;
    ImageView optionsView;
    private final TextView copyView;
    private final TextView shareView;
    private final TextView removeView;
    private final FrameLayout frameLayout;
    private final LinearLayout buttonsLayout;
    public void setButtonsBottomPadding(int padding) {
        buttonsLayout.setPadding(buttonsLayout.getPaddingLeft(), buttonsLayout.getPaddingTop(),
                buttonsLayout.getPaddingRight(), Math.max(0, padding));
    }

    private Delegate delegate;

    private ActionBarPopupWindow actionBarPopupWindow;
    private final AvatarsContainer avatarsContainer;
    private int usersCount;

    private boolean revoked;
    private boolean permanent;
    boolean loadingImporters;
    private QRCodeBottomSheet qrCodeBottomSheet;
    private boolean hideRevokeOption;
    private boolean canEdit = true;
    private final boolean isChannel;
    private final float[] point = new float[2];
    private String displayedLinkText;
    private int linkTextAnimationGeneration;
    private boolean linkTextInitialized;
    private final int initialAccount;
    private int usersAccount = -1;
    private long usersChatId;
    private String usersLink;
    private int usersUsage;
    private TLGen_ExportedChatInvite usersInvite;
    private ArrayList<TLGen_User> loadedImporters;
    private ArrayList<TLGen_User> displayedImporters;
    private int importersGeneration;
    private int importersRequestId;
    private boolean usersDetached;

    public LinkActionView(Context context, BaseFragment fragment, BottomSheet bottomSheet, long chatId, boolean permanent, boolean isChannel) {
        super(context);
        this.fragment = fragment;
        initialAccount = fragment != null ? fragment.getCurrentAccount() : UserConfig.selectedAccount;
        this.permanent = permanent;
        this.isChannel = isChannel;

        setOrientation(VERTICAL);
        frameLayout = new FrameLayout(context);
        linkView = new TextView(context);
        configureLinkTextView(linkView);

        incomingLinkView = new TextView(context);
        configureLinkTextView(incomingLinkView);
        incomingLinkView.setAlpha(0f);

        int containerPadding = 4;
        frameLayout.addView(linkView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48));
        frameLayout.addView(incomingLinkView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48));
        optionsView = new ImageView(context);
        optionsView.setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_ab_other));
        optionsView.setContentDescription(LocaleController.getString(R.string.AccDescrMoreOptions));
        optionsView.setScaleType(ImageView.ScaleType.CENTER);
        optionsView.setPadding(AndroidUtilities.dp(16), 0, 0, 0);
        frameLayout.addView(optionsView, LayoutHelper.createFrame(56, LayoutHelper.MATCH_PARENT, Gravity.RIGHT | Gravity.CENTER_VERTICAL));
        addView(frameLayout, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, containerPadding, 0, containerPadding, 0));

        LinearLayout linearLayout = new LinearLayout(context);
        buttonsLayout = linearLayout;
        linearLayout.setOrientation(HORIZONTAL);

        copyView = new TextView(context);
        ScaleStateListAnimator.apply(copyView, .025f, 1.2f);
        copyView.setGravity(Gravity.CENTER);
        SpannableStringBuilder spannableStringBuilder = new SpannableStringBuilder();
        spannableStringBuilder.append("..").setSpan(new ColoredImageSpan(ContextCompat.getDrawable(context, R.drawable.msg_copy_filled)), 0, 1, 0);
        spannableStringBuilder.setSpan(new DialogCell.FixedWidthSpan(AndroidUtilities.dp(6)), 1, 2, 0);
        spannableStringBuilder.append(LocaleController.getString(R.string.LinkActionCopy));
        copyView.setText(spannableStringBuilder);
        copyView.setContentDescription(LocaleController.getString(R.string.LinkActionCopy));
        copyView.setPadding(AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8), 0);
        copyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        copyView.setTypeface(AndroidUtilities.bold());
        copyView.setSingleLine(true);
        linearLayout.addView(copyView, LayoutHelper.createLinear(0, 42, 1f, 0, containerPadding, 0, 4, 0));

        shareView = new TextView(context);
        ScaleStateListAnimator.apply(shareView, .025f, 1.2f);
        shareView.setGravity(Gravity.CENTER);
        spannableStringBuilder = new SpannableStringBuilder();
        spannableStringBuilder.append("..").setSpan(new ColoredImageSpan(ContextCompat.getDrawable(context, R.drawable.msg_share_filled)), 0, 1, 0);
        spannableStringBuilder.setSpan(new DialogCell.FixedWidthSpan(AndroidUtilities.dp(6)), 1, 2, 0);
        spannableStringBuilder.append(LocaleController.getString(R.string.LinkActionShare));
        shareView.setText(spannableStringBuilder);
        shareView.setContentDescription(LocaleController.getString(R.string.LinkActionShare));
        shareView.setPadding(AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8), 0);
        shareView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        shareView.setTypeface(AndroidUtilities.bold());
        shareView.setSingleLine(true);
        linearLayout.addView(shareView, LayoutHelper.createLinear(0, 42, 1f, 4, 0, containerPadding, 0));


        removeView = new TextView(context);
        ScaleStateListAnimator.apply(removeView, .025f, 1.2f);
        removeView.setGravity(Gravity.CENTER);
        spannableStringBuilder = new SpannableStringBuilder();
        spannableStringBuilder.append("..").setSpan(new ColoredImageSpan(ContextCompat.getDrawable(context, R.drawable.msg_delete_filled)), 0, 1, 0);
        spannableStringBuilder.setSpan(new DialogCell.FixedWidthSpan(AndroidUtilities.dp(8)), 1, 2, 0);
        spannableStringBuilder.append(LocaleController.getString(R.string.DeleteLink));
        spannableStringBuilder.append(".").setSpan(new DialogCell.FixedWidthSpan(AndroidUtilities.dp(5)), spannableStringBuilder.length() - 1, spannableStringBuilder.length(), 0);
        removeView.setText(spannableStringBuilder);
        removeView.setPadding(AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8), 0);
        removeView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        removeView.setTypeface(AndroidUtilities.bold());
        removeView.setSingleLine(true);
        linearLayout.addView(removeView, LayoutHelper.createLinear(0, 42, 1f, containerPadding, 0, containerPadding, 0));
        linearLayout.setClickable(true);
        removeView.setVisibility(View.GONE);

        addView(linearLayout, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));

        avatarsContainer = new AvatarsContainer(context);
        avatarsContainer.avatarsImageView.setAvatarsTextSize(AndroidUtilities.dp(18));
        addView(avatarsContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 28 + 16, 0, 12, 0, 0));
        copyView.setOnClickListener(view -> {
            try {
                if (link == null) {
                    return;
                }
                android.content.ClipboardManager clipboard = (android.content.ClipboardManager) ApplicationLoader.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE);
                android.content.ClipData clip = android.content.ClipData.newPlainText("label", link);
                clipboard.setPrimaryClip(clip);
                if (bottomSheet != null && bottomSheet.getContainer() != null) {
                    BulletinFactory.createCopyLinkBulletin(bottomSheet.getContainer()).show();
                } else {
                    BulletinFactory.createCopyLinkBulletin(fragment).show();
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        });

        if (permanent) {
            avatarsContainer.setOnClickListener(view -> {
                delegate.showUsersForPermanentLink();
            });
        }

        shareView.setOnClickListener(view -> {
            try {
                if (link == null) {
                    return;
                }
                fragment.showDialog(new ShareAlert(getContext(), null, link, false, link, false, fragment.getResourceProvider()) {
                    @Override
                    protected void onSend(LongSparseArray<TLGen_Dialog> dids, int count, TLRPC.TL_forumTopic topic, boolean showToast) {
                        if (!showToast) return;
                        final String str;
                        if (dids != null && dids.size() == 1) {
                            long did = dids.valueAt(0).id;
                            if (did == 0 || did == UserConfig.getInstance(currentAccount).getClientUserId()) {
                                str = getString(R.string.InvLinkToSavedMessages);
                            } else {
                                str = formatString(R.string.InvLinkToUser, MessagesController.getInstance(currentAccount).getPeerName(did, true));
                            }
                        } else {
                            str = formatString(R.string.InvLinkToChats, LocaleController.formatPluralString("Chats", count));
                        }
                        showBulletin(R.raw.forward, AndroidUtilities.replaceTags(str));
                    }
                });
            } catch (Exception e) {
                FileLog.e(e);
            }
        });

        removeView.setOnClickListener(view -> {
            AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity());
            builder.setTitle(LocaleController.getString(R.string.DeleteLink));
            builder.setMessage(LocaleController.getString(R.string.DeleteLinkHelp));
            builder.setPositiveButton(LocaleController.getString(R.string.Delete), (dialogInterface2, i2) -> {
                if (delegate != null) {
                    delegate.removeLink();
                }
            });
            builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
            fragment.showDialog(builder.create());
        });

        optionsView.setOnClickListener(view -> {
            if (actionBarPopupWindow != null) {
                return;
            }
            if (bottomSheet == null && fragment != null && fragment.getSimpleActionBar() != null) {
                final ItemOptions options = ItemOptions.makeOptions(fragment, optionsView)
                    .addIf(!this.permanent && canEdit, R.drawable.msg_edit, LocaleController.getString(R.string.Edit), () -> delegate.editLink())
                    .add(R.drawable.msg_qrcode, LocaleController.getString(R.string.GetQRCode), this::showQrCode)
                    .addIf(!hideRevokeOption, R.drawable.msg_delete, LocaleController.getString(R.string.RevokeLink), true, this::revokeLink)
                    .setGravity(Gravity.RIGHT);
                fragment.showSimpleMenu(optionsView, options, true, -AndroidUtilities.dp(8), AndroidUtilities.dp(8));
                return;
            }
            ActionBarPopupWindow.ActionBarPopupWindowLayout layout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context);

            ActionBarMenuSubItem subItem;
            if (!this.permanent && canEdit) {
                subItem = new ActionBarMenuSubItem(context, true, false);
                subItem.setTextAndIcon(LocaleController.getString(R.string.Edit), R.drawable.msg_edit);
                layout.addView(subItem, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
                subItem.setOnClickListener(view12 -> {
                    if (actionBarPopupWindow != null) {
                        actionBarPopupWindow.dismiss();
                    }
                    delegate.editLink();
                });
            }

            subItem = new ActionBarMenuSubItem(context, true, false);
            subItem.setTextAndIcon(LocaleController.getString(R.string.GetQRCode), R.drawable.msg_qrcode);
            layout.addView(subItem, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
            subItem.setOnClickListener(view12 -> {
                showQrCode();
            });

            if (!hideRevokeOption) {
                subItem = new ActionBarMenuSubItem(context, false, true);
                subItem.setTextAndIcon(LocaleController.getString(R.string.RevokeLink), R.drawable.msg_delete);
                subItem.setColors(Theme.getColor(Theme.key_text_RedRegular), Theme.getColor(Theme.key_text_RedRegular));
                subItem.setOnClickListener(view1 -> {
                    if (actionBarPopupWindow != null) {
                        actionBarPopupWindow.dismiss();
                    }
                    revokeLink();
                });
                layout.addView(subItem, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
            }

            FrameLayout container;
            if (bottomSheet == null) {
                container = (FrameLayout) fragment.getParentLayout().getOverlayContainerView();
            } else {
                container = bottomSheet.getContainer();
            }


            if (container != null) {
                float x = 0;
                float y;
                getPointOnScreen(frameLayout, container, point);
                y = point[1];

                final FrameLayout finalContainer = container;
                View dimView = new View(context) {

                    @Override
                    protected void onDraw(Canvas canvas) {
                        canvas.drawColor(0x33000000);
                        getPointOnScreen(frameLayout, finalContainer, point);
                        canvas.save();
                        float clipTop = ((View) frameLayout.getParent()).getY() + frameLayout.getY();
                        if (clipTop < 1) {
                            canvas.clipRect(0, point[1] - clipTop + 1, getMeasuredWidth(), getMeasuredHeight());
                        }
                        canvas.translate(point[0], point[1]);

                        frameLayout.draw(canvas);
                        canvas.restore();
                    }
                };

                ViewTreeObserver.OnPreDrawListener preDrawListener = new ViewTreeObserver.OnPreDrawListener() {
                    @Override
                    public boolean onPreDraw() {
                        dimView.invalidate();
                        return true;
                    }
                };
                finalContainer.getViewTreeObserver().addOnPreDrawListener(preDrawListener);
                container.addView(dimView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
                dimView.setAlpha(0);
                dimView.animate().alpha(1f).setDuration(150);
                layout.measure(MeasureSpec.makeMeasureSpec(container.getMeasuredWidth(), MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(container.getMeasuredHeight(), MeasureSpec.UNSPECIFIED));


                actionBarPopupWindow = new ActionBarPopupWindow(layout, LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT);
                actionBarPopupWindow.setOnDismissListener(new PopupWindow.OnDismissListener() {
                    @Override
                    public void onDismiss() {
                        actionBarPopupWindow = null;
                        dimView.animate().cancel();
                        dimView.animate().alpha(0).setDuration(150).setListener(new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                if (dimView.getParent() != null) {
                                    finalContainer.removeView(dimView);
                                }
                                finalContainer.getViewTreeObserver().removeOnPreDrawListener(preDrawListener);
                            }
                        });
                    }
                });
                actionBarPopupWindow.setOutsideTouchable(true);
                actionBarPopupWindow.setFocusable(true);
                actionBarPopupWindow.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                actionBarPopupWindow.setAnimationStyle(R.style.PopupContextAnimation);
                actionBarPopupWindow.setInputMethodMode(ActionBarPopupWindow.INPUT_METHOD_NOT_NEEDED);
                actionBarPopupWindow.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED);

                layout.setDispatchKeyEventListener(keyEvent -> {
                    if (keyEvent.getKeyCode() == KeyEvent.KEYCODE_BACK && keyEvent.getRepeatCount() == 0 && actionBarPopupWindow.isShowing()) {
                        actionBarPopupWindow.dismiss(true);
                    }
                });

                if (AndroidUtilities.isTablet()) {
                    y += container.getPaddingTop();
                    x -= container.getPaddingLeft();
                }
                actionBarPopupWindow.showAtLocation(container, 0, (int) (container.getMeasuredWidth() - layout.getMeasuredWidth() - AndroidUtilities.dp(16) + container.getX() + x), (int) (y + frameLayout.getMeasuredHeight() + container.getY()));
            }

        });

        frameLayout.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                copyView.callOnClick();
            }
        });
        updateColors();
    }

    private static void configureLinkTextView(TextView textView) {
        textView.setPadding(AndroidUtilities.dp(18), 0, AndroidUtilities.dp(40), 0);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        textView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        textView.setSingleLine(true);
        textView.setGravity(Gravity.CENTER_VERTICAL | (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT));
    }

    public void showBulletin(int resId, CharSequence str) {
        Bulletin b = BulletinFactory.of(fragment).createSimpleBulletin(resId, str);
        b.hideAfterBottomSheet = false;
        b.show(true);
    }

    private void getPointOnScreen(FrameLayout frameLayout, FrameLayout finalContainer, float[] point) {
        float x = 0;
        float y = 0;
        View v = frameLayout;
        while (v != finalContainer) {
            y += v.getY();
            x += v.getX();
            if (v instanceof ScrollView) {
                y -= v.getScrollY();
            }
            if (!(v.getParent() instanceof View)) {
                break;
            }
            v = (View) v.getParent();
            if (!(v instanceof ViewGroup)) {
                return;
            }
        }
        x -= finalContainer.getPaddingLeft();
        y -= finalContainer.getPaddingTop();
        point[0] = x;
        point[1] = y;
    }

    private String qrText;
    public void setQrText(String text) {
        qrText = text;
    }

    private void showQrCode() {
        final boolean direct = link != null && link.endsWith("?direct");
        qrCodeBottomSheet = new QRCodeBottomSheet(getContext(), LocaleController.getString(R.string.InviteByQRCode), link, qrText == null ? (isChannel ? LocaleController.getString(direct ? R.string.QRCodeLinkHelpChannelDirect : R.string.QRCodeLinkHelpChannel) : LocaleController.getString(R.string.QRCodeLinkHelpGroup)) : qrText, false) {
            @Override
            public void dismiss() {
                super.dismiss();
                qrCodeBottomSheet = null;
            }
        };
        qrCodeBottomSheet.setCenterAnimation(R.raw.qr_code_logo);
        qrCodeBottomSheet.show();
        if (actionBarPopupWindow != null) {
            actionBarPopupWindow.dismiss();
        }
    }

    private boolean colorsBound;
    public void updateColors() {
        if (colorsBound) {
            ThemeBind.update(copyView);
            ThemeBind.update(shareView);
            ThemeBind.update(removeView);
            ThemeBind.update(frameLayout);
            ThemeBind.update(linkView);
            ThemeBind.update(incomingLinkView);
            ThemeBind.update(optionsView);
            ThemeBind.update(avatarsContainer.countTextView);
            ThemeBind.update(avatarsContainer);
            if (qrCodeBottomSheet != null) {
                qrCodeBottomSheet.updateColors();
            }
            return;
        }
        colorsBound = true;
        ThemeBind.textColor(copyView, Theme.key_featuredStickers_buttonText);
        ThemeBind.textColor(shareView, Theme.key_featuredStickers_buttonText);
        ThemeBind.textColor(removeView, Theme.key_featuredStickers_buttonText);
        ThemeBind.selectorBackground(copyView, Theme.createSimpleSelectorRoundRectDrawable(AndroidUtilities.dp(21), Theme.getColor(Theme.key_featuredStickers_addButton), Theme.getColor(Theme.key_featuredStickers_addButtonPressed)), ThemeBind.of(Theme.key_featuredStickers_addButton), ThemeBind.of(Theme.key_featuredStickers_addButtonPressed));
        ThemeBind.selectorBackground(shareView, Theme.createSimpleSelectorRoundRectDrawable(AndroidUtilities.dp(21), Theme.getColor(Theme.key_featuredStickers_addButton), Theme.getColor(Theme.key_featuredStickers_addButtonPressed)), ThemeBind.of(Theme.key_featuredStickers_addButton), ThemeBind.of(Theme.key_featuredStickers_addButtonPressed));
        ThemeBind.selectorBackground(removeView, Theme.createSimpleSelectorRoundRectDrawable(AndroidUtilities.dp(21), Theme.getColor(Theme.key_chat_attachAudioBackground), ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundWhite), 120)), ThemeBind.of(Theme.key_chat_attachAudioBackground), ThemeBind.alpha(Theme.key_windowBackgroundWhite, 120));
        ThemeBind.selectorBackground(frameLayout, Theme.createSimpleSelectorRoundRectDrawable(AndroidUtilities.dp(21), Theme.getColor(Theme.key_graySection), ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_listSelector), (int) (255 * 0.3f))), ThemeBind.of(Theme.key_graySection), ThemeBind.alpha(Theme.key_listSelector, (int) (255 * 0.3f)));
        ThemeBind.textColor(linkView, Theme.key_windowBackgroundWhiteBlackText);
        ThemeBind.textColor(incomingLinkView, Theme.key_windowBackgroundWhiteBlackText);
        ThemeBind.colorFilter(optionsView, Theme.key_dialogTextGray3, PorterDuff.Mode.SRC_ATOP);
        ThemeBind.textColor(avatarsContainer.countTextView, Theme.key_windowBackgroundWhiteBlueText);
        ThemeBind.selectorBackground(avatarsContainer, Theme.createSimpleSelectorRoundRectDrawable(AndroidUtilities.dp(6), 0, ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText), (int) (255 * 0.3f))), null, ThemeBind.alpha(Theme.key_windowBackgroundWhiteBlueText, (int) (255 * 0.3f)));

        if (qrCodeBottomSheet != null) {
            qrCodeBottomSheet.updateColors();
        }
    }


    public void setLink(String link) {
        if (!TextUtils.equals(this.link, link)) {
            clearUsersBinding();
        }
        this.link = link;
        final String text;
        if (link == null) {
            text = LocaleController.getString(R.string.Loading);
        } else if (link.startsWith("https://")) {
            text = link.substring("https://".length());
        } else {
            text = link;
        }

        if (TextUtils.equals(displayedLinkText, text)) {
            return;
        }
        displayedLinkText = text;

        final int generation = ++linkTextAnimationGeneration;
        linkView.animate().cancel();
        incomingLinkView.animate().cancel();

        final boolean animated = linkTextInitialized
                && link != null
                && isAttachedToWindow()
                && isShown()
                && SharedConfig.animationsEnabled();
        linkTextInitialized = true;
        if (!animated) {
            linkView.setText(text);
            linkView.setAlpha(1f);
            incomingLinkView.setText(null);
            incomingLinkView.setAlpha(0f);
            return;
        }

        incomingLinkView.setText(text);
        incomingLinkView.setAlpha(0f);
        linkView.animate()
                .alpha(0f)
                .setDuration(160)
                .setInterpolator(CubicBezierInterpolator.DEFAULT)
                .start();
        incomingLinkView.animate()
                .alpha(1f)
                .setDuration(180)
                .setInterpolator(CubicBezierInterpolator.DEFAULT)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        if (generation != linkTextAnimationGeneration) {
                            return;
                        }
                        linkView.setText(text);
                        linkView.setAlpha(1f);
                        incomingLinkView.setText(null);
                        incomingLinkView.setAlpha(0f);
                        incomingLinkView.animate().setListener(null);
                    }
                })
                .start();
    }

    public void setRevoke(boolean revoked) {
        this.revoked = revoked;
        if (revoked) {
            optionsView.setVisibility(View.GONE);
            shareView.setVisibility(View.GONE);
            copyView.setVisibility(View.GONE);
            removeView.setVisibility(View.VISIBLE);
        } else {
            optionsView.setVisibility(View.VISIBLE);
            shareView.setVisibility(View.VISIBLE);
            copyView.setVisibility(View.VISIBLE);
            removeView.setVisibility(View.GONE);
        }
    }

    public void showOptions(boolean b) {
        optionsView.setVisibility(b ? View.VISIBLE : View.GONE);
    }

    public void hideRevokeOption(boolean b) {
        if (hideRevokeOption != b) {
            hideRevokeOption = b;
            optionsView.setVisibility(View.VISIBLE);
            optionsView.setImageDrawable(ContextCompat.getDrawable(optionsView.getContext(), R.drawable.ic_ab_other));
        }
    }

    public void hideOptions() {
        optionsView.setVisibility(View.GONE);
        linkView.setGravity(Gravity.CENTER);
        incomingLinkView.setGravity(Gravity.CENTER);
        removeView.setVisibility(View.GONE);
        avatarsContainer.setVisibility(View.GONE);
    }

    @Override
    protected void onDetachedFromWindow() {
        usersDetached = true;
        cancelImportersRequest();
        ++linkTextAnimationGeneration;
        linkView.animate().cancel();
        incomingLinkView.animate().cancel();
        if (displayedLinkText != null) {
            linkView.setText(displayedLinkText);
        }
        linkView.setAlpha(1f);
        incomingLinkView.setText(null);
        incomingLinkView.setAlpha(0f);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        usersDetached = false;
        if (usersInvite != null) loadUsers(usersInvite, usersChatId);
    }
    private class AvatarsContainer extends FrameLayout {

        TextView countTextView;
        AvatarsImageView avatarsImageView;

        public AvatarsContainer(@NonNull Context context) {
            super(context);
            avatarsImageView = new AvatarsImageView(context, false) {
                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    int N = Math.min(3, usersCount);
                    int x = N == 0 ? 0 : (20 * (N - 1) + 24 + 8);
                    super.onMeasure(MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(x), MeasureSpec.EXACTLY), heightMeasureSpec);
                }
            };

            LinearLayout linearLayout = new LinearLayout(context);
            linearLayout.setOrientation(HORIZONTAL);

            addView(linearLayout, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER_HORIZONTAL));

            countTextView = new TextView(context);
            countTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            countTextView.setTypeface(AndroidUtilities.bold());

            linearLayout.addView(avatarsImageView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT));
            linearLayout.addView(countTextView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL));

            setPadding(0, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8));
            avatarsImageView.commitTransition(false);
        }
    }

    private void revokeLink() {
        if (fragment.getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getParentActivity());
        builder.setTitle(LocaleController.getString(R.string.RevokeLink));
        builder.setMessage(LocaleController.getString(R.string.RevokeAlert));
        builder.setPositiveButton(LocaleController.getString(R.string.RevokeButton), (dialogInterface, i) -> {
            if (delegate != null) {
                delegate.revokeLink();
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        AlertDialog dialog = builder.create();
        TextView button = (TextView) dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        if (button != null) {
            ThemeBind.textColor(button, Theme.key_text_RedBold);
        }
        builder.show();
    }

    public void setDelegate(Delegate delegate) {
        this.delegate = delegate;
    }

    public void setUsers(int usersCount, ArrayList<TLGen_User> importers) {
        setUsers(usersCount, importers, false);
    }

    public void setUsers(int usersCount, ArrayList<TLGen_User> importers, boolean animated) {
        this.usersCount = usersCount;
        displayedImporters = importers;
        if (usersCount == 0) {
            avatarsContainer.setVisibility(View.GONE);
            setPadding(AndroidUtilities.dp(19), AndroidUtilities.dp(18), AndroidUtilities.dp(19), AndroidUtilities.dp(18));
        } else {
            avatarsContainer.setVisibility(View.VISIBLE);
            setPadding(AndroidUtilities.dp(19), AndroidUtilities.dp(18), AndroidUtilities.dp(19), AndroidUtilities.dp(10));
            avatarsContainer.countTextView.setText(LocaleController.formatPluralString("PeopleJoined", usersCount));
            avatarsContainer.requestLayout();
        }
        if (importers != null) {
            for (int i = 0; i < importers.size(); ++i) {
                MessagesController.getInstance(getUsersAccount()).putUser(importers.get(i), false);
            }

            final int count = Math.min(3, Math.min(usersCount, importers.size()));
            avatarsContainer.avatarsImageView.setCount(count);
            for (int i = 0; i < count; ++i) {
                avatarsContainer.avatarsImageView.setObject(i, getUsersAccount(), importers.get(i));
            }
        } else {
            avatarsContainer.avatarsImageView.setCount(0);
        }
        avatarsContainer.avatarsImageView.commitTransition(animated);
    }

    private int getUsersAccount() {
        return fragment != null ? fragment.getCurrentAccount() : initialAccount;
    }
    private void cancelImportersRequest() {
        ++importersGeneration;
        if (importersRequestId != 0) {
            ConnectionsManager.getInstance(usersAccount).cancelRequest(importersRequestId, true);
            importersRequestId = 0;
        }
        loadingImporters = false;
    }
    private void clearUsersBinding() {
        cancelImportersRequest();
        usersInvite = null;
        usersLink = null;
        usersAccount = -1;
        usersChatId = 0;
        loadedImporters = null;
        if (usersCount != 0 || displayedImporters != null) setUsers(0, null, false);
    }
    private void showBoundUsers(ArrayList<TLGen_User> importers, boolean animated) {
        if (usersCount != usersUsage || displayedImporters != importers) {
            setUsers(usersUsage, importers, animated);
        }
    }

    public void loadUsers(TLGen_ExportedChatInvite invite, long chatId) {
        if (invite == null || TextUtils.isEmpty(invite.link) || fragment != null && fragment.isFinished) {
            clearUsersBinding();
            return;
        }
        if (!TextUtils.equals(link, invite.link)) return;
        final int account = getUsersAccount();
        if (usersAccount != account || usersChatId != chatId || !TextUtils.equals(usersLink, invite.link)
                || usersUsage != invite.usage) {
            clearUsersBinding();
        }
        usersAccount = account;
        usersChatId = chatId;
        usersLink = invite.link;
        usersUsage = invite.usage;
        usersInvite = invite;
        if (invite.importers != null) {
            if (loadingImporters) cancelImportersRequest();
            loadedImporters = invite.importers;
        }
        showBoundUsers(loadedImporters, false);
        if (usersUsage <= 0 || loadedImporters != null || loadingImporters || usersDetached) return;
        final String requestLink = usersLink;
        final int generation = ++importersGeneration;
        TLMethod_messages_getChatInviteImporters req = new TLMethod_messages_getChatInviteImporters();
        req.link = requestLink;
        req.peer = MessagesController.getInstance(account).getInputPeer(-chatId);
        req.offset_user = new TLGen_InputUser_inputUserEmpty();
        req.limit = Math.min(usersUsage, 3);
        loadingImporters = true;
        importersRequestId = ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (generation != importersGeneration || usersDetached || usersInvite == null
                    || account != getUsersAccount() || account != usersAccount || chatId != usersChatId
                    || !TextUtils.equals(requestLink, usersLink) || !TextUtils.equals(requestLink, link)
                    || fragment != null && fragment.isFinished) return;
            importersRequestId = 0;
            loadingImporters = false;
            if (error == null && response instanceof TLGen_messages_ChatInviteImporters) {
                loadedImporters = new ArrayList<>(((TLGen_messages_ChatInviteImporters) response).users);
                usersInvite.importers = loadedImporters;
                showBoundUsers(loadedImporters, true);
            }
        }));
    }

    public interface Delegate {
        void revokeLink();

        default void editLink() {
        }

        default void removeLink() {
        }

        default void showUsersForPermanentLink() {
        }
    }

    public void setPermanent(boolean permanent) {
        this.permanent = permanent;
    }

    public void setCanEdit(boolean canEdit) {
        this.canEdit = canEdit;
    }
}
