/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.utils;

import android.media.AudioAttributes;
import android.content.Context;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.View;
import android.view.ViewGroup;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;

import app.nimarkogram.messenger.AppConfig;

public final class VibrateUtils {

    private static final java.util.Set<View> mutedViews =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    private static volatile Vibrator vibrator;

    private VibrateUtils() {}

    public static boolean hasVibrator() {
        try {
            if (vibrator == null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    VibratorManager mgr = (VibratorManager)
                            ApplicationLoader.applicationContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                    vibrator = mgr != null ? mgr.getDefaultVibrator() : null;
                } else {
                    vibrator = (Vibrator) ApplicationLoader.applicationContext.getSystemService(Context.VIBRATOR_SERVICE);
                }
            }
            return vibrator != null && vibrator.hasVibrator();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean performHaptic(View target, int effect) {
        if (target == null || AppConfig.disableVibration || !target.isHapticFeedbackEnabled()) return false;
        try {
            return target.performHapticFeedback(effect);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static void applyPreference(View view) {
        if (!AppConfig.disableVibration || view == null || !view.isHapticFeedbackEnabled()) return;
        synchronized (mutedViews) {
            if (!AppConfig.disableVibration) return;
            mutedViews.add(view);
            view.setHapticFeedbackEnabled(false);
        }
    }

    public static void disableHapticFeedback(View view) {
        if (view == null || !AppConfig.disableVibration) return;
        applyPreference(view);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                disableHapticFeedback(group.getChildAt(i));
            }
        }
    }

    public static void refreshHaptics(View source) {
        if (AppConfig.disableVibration) {
            if (source != null) disableHapticFeedback(source.getRootView());
            return;
        }
        synchronized (mutedViews) {
            for (View view : mutedViews) view.setHapticFeedbackEnabled(true);
            mutedViews.clear();
        }
    }

    public static void vibrate() {
        vibrate(200L);
    }

    public static void vibrate(long timeMs) {
        if (AppConfig.disableVibration) {
            return;
        }
        if (vibrator == null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                VibratorManager mgr = (VibratorManager)
                        ApplicationLoader.applicationContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                vibrator = mgr != null ? mgr.getDefaultVibrator() : null;
            } else {
                vibrator = (Vibrator) ApplicationLoader.applicationContext.getSystemService(Context.VIBRATOR_SERVICE);
            }
        }
        if (vibrator == null || !vibrator.hasVibrator()) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(timeMs, VibrationEffect.DEFAULT_AMPLITUDE), (AudioAttributes) null);
            } else {
                vibrator.vibrate(timeMs);
            }
        } catch (Throwable ignored) {}
    }

    public static void makeClickVibration() {
        if (AppConfig.disableVibration) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Vibrator v = AndroidUtilities.getVibrator();
                if (v == null) return;
                v.cancel();
                v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK));
            }
        } catch (Throwable ignored) {}
    }

    public static void vibrateForChatMode(int mode) {
        switch (mode) {
            case AppConfig.VIBRATE_CLICK:
                makeClickVibration();
                break;
            case AppConfig.VIBRATE_WAVE:
                makeWaveVibration();
                break;
            case AppConfig.VIBRATE_KEYBOARD:
                makeClickVibration();
                break;
            case AppConfig.VIBRATE_LONG:
                vibrate();
                break;
            case AppConfig.VIBRATE_DISABLE:
            default:
                break;
        }
    }

    public static void makeWaveVibration() {
        if (AppConfig.disableVibration) {
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Vibrator v = AndroidUtilities.getVibrator();
                if (v == null) return;
                v.cancel();
                v.vibrate(VibrationEffect.createWaveform(
                        new long[]{75, 10, 5, 10},
                        new int[]{5, 20, 90, 20},
                        -1
                ));
            }
        } catch (Throwable ignored) {}
    }
}
