/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Resources;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.VectorDrawable;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import app.nimarkogram.messenger.icons.AnimatedCallIcons;
import app.nimarkogram.messenger.icons.AnimatedIconSpec;
import app.nimarkogram.messenger.icons.IconResources;
import app.nimarkogram.messenger.utils.ProfileAppearanceMotion;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.SessionCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RLottieImageView;
import org.telegram.ui.Components.Switch;

public class SessionBottomSheet extends BottomSheet {

    TLGen_Authorization session;
    BaseFragment parentFragment;
    RLottieImageView imageView;

    public SessionBottomSheet(BaseFragment fragment, TLGen_Authorization session, boolean isCurrentSession, Callback callback) {
        super(fragment.getParentActivity(), false);
        setOpenNoDelay(true);
        Context context = fragment.getParentActivity();
        this.session = session;
        this.parentFragment = fragment;
        fixNavigationBar();

        LinearLayout linearLayout = new LinearLayout(context);
        linearLayout.setOrientation(LinearLayout.VERTICAL);
        linearLayout.setPadding(dp(4), 0, dp(4), 0);

        imageView = new SessionIconView(context, SessionCell.deviceIcon(session));
        imageView.setScaleType(ImageView.ScaleType.CENTER);
        linearLayout.addView(imageView, LayoutHelper.createLinear(70, 70, Gravity.CENTER_HORIZONTAL, 0, 16, 0, 0));

        TextView nameView = new TextView(context);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        nameView.setTypeface(AndroidUtilities.bold());
        ThemeBind.textColor(nameView, Theme.key_windowBackgroundWhiteBlackText);
        nameView.setGravity(Gravity.CENTER);
        linearLayout.addView(nameView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 21, 12, 21, 0));

        TextView timeView = new TextView(context);
        ThemeBind.textColor(timeView, Theme.key_windowBackgroundWhiteGrayText);
        timeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        timeView.setGravity(Gravity.CENTER);
        linearLayout.addView(timeView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 21, 4, 21, 21));


        String timeText;
        if ((session.flags & 1) != 0) {
            timeText = LocaleController.getString(R.string.Online);
        } else {
            timeText = LocaleController.formatDateTime(session.date_active, true);
        }
        timeView.setText(timeText);

        StringBuilder stringBuilder = new StringBuilder();
        if (session.device_model.length() != 0) {
            stringBuilder.append(session.device_model);
        }
        if (stringBuilder.length() == 0) {
            if (session.platform.length() != 0) {
                stringBuilder.append(session.platform);
            }
            if (session.system_version.length() != 0) {
                if (session.platform.length() != 0) {
                    stringBuilder.append(" ");
                }
                stringBuilder.append(session.system_version);
            }
        }
        nameView.setText(stringBuilder);

        ItemView applicationItemView = new ItemView(context, false);
        stringBuilder = new StringBuilder();
        stringBuilder.append(session.app_name);
        stringBuilder.append(" ").append(session.app_version);
        applicationItemView.valueText.setText(stringBuilder);
        Drawable drawable = ContextCompat.getDrawable(context, R.drawable.menu_devices).mutate();
        ThemeBind.drawableColorFilter(applicationItemView.iconView, drawable, Theme.key_windowBackgroundWhiteGrayIcon, PorterDuff.Mode.SRC_IN);
        applicationItemView.iconView.setImageDrawable(drawable);
        applicationItemView.descriptionText.setText(LocaleController.getString(R.string.Application));

        linearLayout.addView(applicationItemView);

        ItemView prevItem = applicationItemView;
        if (session.sim_bind_primary) {
            ItemView simItemView = new ItemView(context, false);
            simItemView.valueText.setText(LocaleController.getString(R.string.SimBindSessionPrimary));
            drawable = ContextCompat.getDrawable(context, R.drawable.msg_policy).mutate();
            ThemeBind.drawableColorFilter(simItemView.iconView, drawable, Theme.key_windowBackgroundWhiteGrayIcon, PorterDuff.Mode.SRC_IN);
            simItemView.iconView.setImageDrawable(drawable);
            simItemView.descriptionText.setText(LocaleController.getString(R.string.SimBindSessionPrimaryInfo));
            linearLayout.addView(simItemView);
            prevItem.needDivider = true;
            prevItem = simItemView;
        }
        if (session.country.length() != 0) {
            ItemView locationItemView = new ItemView(context, false);
            locationItemView.valueText.setText(session.country);
            drawable = ContextCompat.getDrawable(context, R.drawable.msg_location).mutate();
            ThemeBind.drawableColorFilter(locationItemView.iconView, drawable, Theme.key_windowBackgroundWhiteGrayIcon, PorterDuff.Mode.SRC_IN);
            locationItemView.iconView.setImageDrawable(drawable);
            locationItemView.descriptionText.setText(LocaleController.getString(R.string.Location));

            locationItemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    copyText(session.country);
                }
            });
            locationItemView.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View view) {
                    copyText(session.country);
                    return true;
                }
            });
            ThemeBind.selectorBackground(locationItemView, Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2), null, ThemeBind.of(Theme.key_listSelector));

            linearLayout.addView(locationItemView);
            if (prevItem != null) {
                prevItem.needDivider = true;
            }
            prevItem = locationItemView;
        }

        if (session.ip.length() != 0) {
            ItemView locationItemView = new ItemView(context, false);
            locationItemView.valueText.setText(session.ip);
            drawable = ContextCompat.getDrawable(context, R.drawable.msg_language).mutate();
            ThemeBind.drawableColorFilter(locationItemView.iconView, drawable, Theme.key_windowBackgroundWhiteGrayIcon, PorterDuff.Mode.SRC_IN);
            locationItemView.iconView.setImageDrawable(drawable);
            locationItemView.descriptionText.setText(LocaleController.getString(R.string.IpAddress));


            locationItemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    copyText(session.ip);
                }
            });
            locationItemView.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View view) {
                    copyText(session.ip);
                    return true;
                }
            });

            ThemeBind.selectorBackground(locationItemView, Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 2), null, ThemeBind.of(Theme.key_listSelector));

            linearLayout.addView(locationItemView);

            if (prevItem != null) {
                prevItem.needDivider = true;
            }
            prevItem = locationItemView;
        }

        if (secretChatsEnabled(session)) {
            ItemView acceptSecretChats = new ItemView(context, true);
            acceptSecretChats.valueText.setText(LocaleController.getString(R.string.AcceptSecretChats));
            drawable = ContextCompat.getDrawable(context, R.drawable.msg_secret).mutate();
            ThemeBind.drawableColorFilter(acceptSecretChats.iconView, drawable, Theme.key_windowBackgroundWhiteGrayIcon, PorterDuff.Mode.SRC_IN);
            acceptSecretChats.iconView.setImageDrawable(drawable);
            acceptSecretChats.switchView.setChecked(!session.encrypted_requests_disabled, false);
            ThemeBind.selectorBackground(acceptSecretChats, Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 7), null, ThemeBind.of(Theme.key_listSelector));
            acceptSecretChats.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    acceptSecretChats.switchView.setChecked(!acceptSecretChats.switchView.isChecked(), true);
                    session.encrypted_requests_disabled = !acceptSecretChats.switchView.isChecked();
                    uploadSessionSettings();
                }
            });

            if (prevItem != null) {
                prevItem.needDivider = true;
            }
            acceptSecretChats.descriptionText.setText(LocaleController.getString(R.string.AcceptSecretChatsDescription));
            linearLayout.addView(acceptSecretChats);
            prevItem = acceptSecretChats;
        }

        if (acceptCallsEnabled(session)) {
            ItemView acceptCalls = new ItemView(context, true);
            acceptCalls.valueText.setText(LocaleController.getString(R.string.AcceptCalls));
            drawable = ContextCompat.getDrawable(context, R.drawable.msg_calls).mutate();
            ThemeBind.drawableColorFilter(acceptCalls.iconView, drawable, Theme.key_windowBackgroundWhiteGrayIcon, PorterDuff.Mode.SRC_IN);
            acceptCalls.iconView.setImageDrawable(drawable);
            acceptCalls.switchView.setChecked(!session.call_requests_disabled, false);
            ThemeBind.selectorBackground(acceptCalls, Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), 7), null, ThemeBind.of(Theme.key_listSelector));
            acceptCalls.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    acceptCalls.switchView.setChecked(!acceptCalls.switchView.isChecked(), true);
                    session.call_requests_disabled = !acceptCalls.switchView.isChecked();
                    uploadSessionSettings();
                }
            });
            if (prevItem != null) {
                prevItem.needDivider = true;
            }

            acceptCalls.descriptionText.setText(LocaleController.getString(R.string.AcceptCallsChatsDescription));
            linearLayout.addView(acceptCalls);
        }

        if (!isCurrentSession) {
            TextView buttonTextView = new TextView(context);
            buttonTextView.setPadding(dp(34), 0, dp(34), 0);
            buttonTextView.setGravity(Gravity.CENTER);
            buttonTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            buttonTextView.setTypeface(AndroidUtilities.bold());
            buttonTextView.setText(LocaleController.getString(R.string.TerminateSession));

            ThemeBind.textColor(buttonTextView, Theme.key_featuredStickers_buttonText);
            ThemeBind.selectorBackground(buttonTextView, Theme.createSimpleSelectorRoundRectDrawable(dp(24), Theme.getColor(Theme.key_chat_attachAudioBackground), ColorUtils.setAlphaComponent(Theme.getColor(Theme.key_windowBackgroundWhite), 120)), ThemeBind.of(Theme.key_chat_attachAudioBackground), ThemeBind.alpha(Theme.key_windowBackgroundWhite, 120));

            linearLayout.addView(buttonTextView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48, 0, 16, 15, 16, 16));

            buttonTextView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    AlertDialog.Builder builder = new AlertDialog.Builder(parentFragment.getParentActivity());
                    final boolean[] param = new boolean[1];
                    String buttonText;
                    builder.setMessage(LocaleController.getString(R.string.TerminateSessionText));
                    builder.setTitle(LocaleController.getString(R.string.AreYouSureSessionTitle));
                    buttonText = LocaleController.getString(R.string.Terminate);

                    builder.setPositiveButton(buttonText, (dialogInterface, option) -> {
                        callback.onSessionTerminated(session);
                        dismiss();
                    });
                    builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
                    AlertDialog alertDialog = builder.create();
                    fragment.showDialog(alertDialog);
                    TextView button = (TextView) alertDialog.getButton(DialogInterface.BUTTON_POSITIVE);
                    if (button != null) {
                        ThemeBind.textColor(button, Theme.key_text_RedBold);
                    }
                }
            });
        }

        ScrollView scrollView = new ScrollView(context);
        scrollView.addView(linearLayout);
        setCustomView(scrollView);
    }

    private boolean acceptCallsEnabled(TLGen_Authorization session) {
        return session.api_id != 22;
    }

    private boolean secretChatsEnabled(TLGen_Authorization session) {
        return session.api_id != 2040 && session.api_id != 2496;
    }

    private void uploadSessionSettings() {
        TLMethod_account_changeAuthorizationSettings req = new TLMethod_account_changeAuthorizationSettings();
        req.encrypted_requests_disabled = session.encrypted_requests_disabled;
        req.call_requests_disabled = session.call_requests_disabled;
        req.flags = 1 | 2;
        req.hash = session.hash;
        ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {

        });
    }

    private void copyText(String text) {
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext());
        builder.setItems(new CharSequence[]{LocaleController.getString(R.string.Copy)}, (dialogInterface, i) -> {
            android.content.ClipboardManager clipboard = (android.content.ClipboardManager) ApplicationLoader.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE);
            android.content.ClipData clip = android.content.ClipData.newPlainText("label", text);
            clipboard.setPrimaryClip(clip);
            BulletinFactory.of(getContainer(), null).createCopyBulletin(LocaleController.getString(R.string.TextCopied)).show();
        });
        builder.show();

    }

    private static final class SessionIconView extends RLottieImageView {
        private final SessionCell.DeviceIcon device;
        private Resources boundResources;
        private long boundGeneration;
        private boolean boundMotion;
        private int boundTheme;
        private AnimatedIconSpec motion;
        private final float[] pose = new float[6];
        private ValueAnimator animator;
        private boolean playOnAttach;

        SessionIconView(Context context, SessionCell.DeviceIcon device) {
            super(context);
            int color = device.color == -1 ? Theme.key_avatar_backgroundPink : device.color;
            ThemeBind.fillBackground(this, Theme.createCircleDrawable(dp(42), Theme.getColor(color)), ThemeBind.of(color));
            this.device = device;
            refreshIcon();
            setOnClickListener(v -> {
                refreshIcon();
                if (isPlaying() || !boundMotion) return;
                if (getAnimatedDrawable() != null) getAnimatedDrawable().setCurrentFrame(40);
                playAnimation();
            });
            setClickable(animator != null || getAnimatedDrawable() != null);
        }

        private void refreshIcon() {
            Resources resources = ApplicationLoader.applicationContext.getResources();
            long generation = resources instanceof IconResources
                    ? ((IconResources) resources).getReplacementGeneration() : -1;
            boolean enabled = ProfileAppearanceMotion.isEnabled();
            int theme = ThemeBind.generation();
            if (boundResources == resources && boundGeneration == generation && boundMotion == enabled && boundTheme == theme) return;
            boundTheme = theme;
            boundResources = resources;
            boundGeneration = generation;
            boundMotion = enabled;
            stopAnimation();
            clearAnimationDrawable();
            if (device.hasReplacement()) {
                Drawable glyph = device.glyph();
                if (glyph instanceof VectorDrawable) {
                    int size = Math.max(1, Math.min(256, dp(24) * 2));
                    Bitmap frame = Bitmap.createBitmap(resources.getDisplayMetrics(), size, size, Bitmap.Config.ARGB_8888);
                    glyph.setBounds(0, 0, size, size);
                    glyph.draw(new Canvas(frame));
                    BitmapDrawable raster = new BitmapDrawable(resources, frame);
                    raster.setFilterBitmap(true);
                    glyph = raster;
                }
                setImageDrawable(glyph);
                motion = AnimatedCallIcons.device(device.drawable);
                animator = ValueAnimator.ofFloat(0, AnimatedCallIcons.DEVICE_END_FRAME);
                animator.setDuration(540);
                animator.setInterpolator(new android.view.animation.LinearInterpolator());
                animator.addUpdateListener(a -> invalidate());
            } else {
                animator = null;
                motion = null;
                if (device.animation != 0 && enabled) {
                    int color = device.color == -1 ? Theme.key_avatar_backgroundPink : device.color;
                    setAnimation(device.animation, 50, 50, new int[]{0, Theme.getColor(color)});
                } else {
                    setImageDrawable(device.glyph());
                }
            }
            setClickable(animator != null || getAnimatedDrawable() != null);
        }

        @Override public boolean isPlaying() {
            return animator == null ? super.isPlaying() : animator.isStarted();
        }

        @Override public void playAnimation() {
            refreshIcon();
            if (!boundMotion) return;
            if (animator == null) {
                super.playAnimation();
            } else if (!isAttachedToWindow()) {
                playOnAttach = true;
            } else if (!animator.isStarted()) {
                animator.start();
            }
        }

        @Override public void stopAnimation() {
            playOnAttach = false;
            if (animator != null) {
                animator.cancel();
                invalidate();
            } else {
                super.stopAnimation();
            }
        }

        @Override protected void onAttachedToWindow() {
            refreshIcon();
            super.onAttachedToWindow();
            if (playOnAttach) {
                playOnAttach = false;
                playAnimation();
            }
        }

        @Override protected void onDetachedFromWindow() {
            stopAnimation();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            refreshIcon();
            Drawable glyph = getDrawable();
            if (motion == null || glyph == null) {
                super.onDraw(canvas);
                return;
            }
            float side = Math.max(1, Math.max(glyph.getIntrinsicWidth(), glyph.getIntrinsicHeight()));
            float scale = Math.min(1f, dp(24) / side);
            motion.sampleMotion((animator.isStarted() ? animator.getAnimatedFraction() : 0f) * AnimatedCallIcons.DEVICE_END_FRAME, pose);
            float cx = getWidth() * .5f, cy = getHeight() * .5f;
            int checkpoint = canvas.save();
            canvas.translate(0, dp(50) * pose[1]);
            canvas.rotate(pose[4], cx, cy);
            canvas.scale(scale * pose[2], scale * pose[3], cx, cy);
            super.onDraw(canvas);
            canvas.restoreToCount(checkpoint);
        }
    }

    private static class ItemView extends FrameLayout {

        ImageView iconView;
        TextView valueText;
        TextView descriptionText;
        Switch switchView;
        boolean needDivider = false;

        public ItemView(Context context, boolean needSwitch) {
            super(context);
            iconView = new ImageView(context);
            iconView.setScaleType(ImageView.ScaleType.CENTER);
            addView(iconView, LayoutHelper.createFrame(32, 32, 0, 12, 4, 0, 0));

            LinearLayout linearLayout = new LinearLayout(context);
            linearLayout.setOrientation(LinearLayout.VERTICAL);
            addView(linearLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 64, 4, 0, 4));

            valueText = new TextView(context);
            valueText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            valueText.setGravity(Gravity.LEFT);
            ThemeBind.textColor(valueText, Theme.key_windowBackgroundWhiteBlackText);
            linearLayout.addView(valueText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, needSwitch ? 64 : 0, 0));

            descriptionText = new TextView(context);
            descriptionText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            descriptionText.setGravity(Gravity.LEFT);
            ThemeBind.textColor(descriptionText, Theme.key_windowBackgroundWhiteGrayText);
            linearLayout.addView(descriptionText, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 4, needSwitch ? 64 : 0, 0));
            setPadding(0, dp(4), 0, dp(4));

            if (needSwitch) {
                switchView = new Switch(context);
                switchView.setDrawIconType(1);
                addView(switchView, LayoutHelper.createFrame(37, 40, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 21, 0, 21, 0));
            }
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (needDivider) {
                canvas.drawRect(dp(64), getMeasuredHeight() - 1, getMeasuredWidth(), getMeasuredHeight(), Theme.dividerPaint);
            }
        }

        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            if (switchView != null) {
                info.setClassName("android.widget.Switch");
                info.setCheckable(true);
                info.setChecked(switchView.isChecked());
                info.setText(valueText.getText() + "\n" + descriptionText.getText() + "\n" + (switchView.isChecked() ? LocaleController.getString(R.string.NotificationsOn) : LocaleController.getString(R.string.NotificationsOff)));
            }
        }
    }

    public interface Callback {
        void onSessionTerminated(TLGen_Authorization session);
    }

    @Override
    public void show() {
        super.show();
        imageView.playAnimation();
    }
}
