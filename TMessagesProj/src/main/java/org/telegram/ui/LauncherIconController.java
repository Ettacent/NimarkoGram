/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.RequiresApi;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;

import java.util.ArrayList;
import java.util.EnumSet;

public class LauncherIconController {
    public static void scheduleLauncherIconRepair(Context context) {
        new Thread(() -> repairLauncherIconIfNeeded(context), "launcher-icon-repair").start();
    }

    private static synchronized void repairLauncherIconIfNeeded(Context context) {
        try {
            PackageManager pm = context.getPackageManager();
            Intent launcher = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setPackage(context.getPackageName());
            int flags = PackageManager.MATCH_DIRECT_BOOT_AWARE | PackageManager.MATCH_DIRECT_BOOT_UNAWARE;
            if (pm.queryIntentActivities(launcher, flags).isEmpty()) {
                pm.setComponentEnabledSetting(LauncherIcon.DEFAULT.getComponentName(context),
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
            }
        } catch (RuntimeException e) {
            FileLog.e(e);
        }
    }

    public static boolean isEnabled(LauncherIcon icon) {
        Context ctx = ApplicationLoader.applicationContext;
        int i = ctx.getPackageManager().getComponentEnabledSetting(icon.getComponentName(ctx));
        return i == PackageManager.COMPONENT_ENABLED_STATE_ENABLED || i == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && icon == LauncherIcon.DEFAULT;
    }

    public static void setIcon(LauncherIcon icon) {
        trySetIcon(icon);
    }

    public static synchronized boolean trySetIcon(LauncherIcon icon) {
        if (icon == null) return false;
        try {
            Context ctx = ApplicationLoader.applicationContext;
            PackageManager pm = ctx.getPackageManager();
            EnumSet<LauncherIcon> previous = EnumSet.noneOf(LauncherIcon.class);
            for (LauncherIcon candidate : LauncherIcon.values()) {
                if (isEnabled(candidate)) previous.add(candidate);
            }
            boolean enableTarget = !previous.remove(icon);
            if (!enableTarget && previous.isEmpty()) return true;
            if (Build.VERSION.SDK_INT >= 33) {
                Api33.apply(pm, ctx, icon, enableTarget, previous);
            } else {
                if (enableTarget) pm.setComponentEnabledSetting(icon.getComponentName(ctx),
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
                try {
                    for (LauncherIcon old : previous) pm.setComponentEnabledSetting(old.getComponentName(ctx),
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
                } catch (RuntimeException failure) {
                    if (enableTarget) {
                        try {
                            for (LauncherIcon old : previous) {
                                if (!isEnabled(old)) continue;
                                pm.setComponentEnabledSetting(icon.getComponentName(ctx),
                                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
                                break;
                            }
                        } catch (RuntimeException rollbackFailure) {
                            FileLog.e(rollbackFailure);
                        }
                    }
                    throw failure;
                }
            }
            return true;
        } catch (RuntimeException failure) {
            FileLog.e(failure);
            return false;
        }
    }

    @RequiresApi(33)
    private static final class Api33 {
        static void apply(PackageManager pm, Context ctx, LauncherIcon icon, boolean enableTarget, EnumSet<LauncherIcon> previous) {
            ArrayList<PackageManager.ComponentEnabledSetting> changes = new ArrayList<>(previous.size() + 1);
            if (enableTarget) changes.add(new PackageManager.ComponentEnabledSetting(icon.getComponentName(ctx),
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP));
            for (LauncherIcon old : previous) changes.add(new PackageManager.ComponentEnabledSetting(old.getComponentName(ctx),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP));
            pm.setComponentEnabledSettings(changes);
        }
    }

    public enum LauncherIcon {
        DEFAULT("DefaultIcon", R.drawable.icon_background_sa, R.mipmap.icon_foreground_sa, R.string.AppIconDefault),
        VINTAGE("VintageIcon", R.drawable.icon_6_background_sa, R.mipmap.icon_6_foreground_sa, R.string.AppIconVintage),
        
        AQUA("AquaIcon", R.drawable.icon_4_background_sa, R.mipmap.icon_4_foreground_sa, R.string.AppIconAqua),
        PREMIUM("PremiumIcon", R.drawable.icon_3_background_sa, R.mipmap.icon_3_foreground_sa, R.string.AppIconPremium, true),
        TURBO("TurboIcon", R.drawable.icon_5_background_sa, R.mipmap.icon_5_foreground_sa, R.string.AppIconTurbo, true),
        NOX("NoxIcon", R.mipmap.icon_2_background_sa, R.mipmap.icon_2_foreground_sa, R.string.AppIconNox, true);

        public final String key;
        public final int background;
        public final int foreground;
        public final int title;
        public final boolean premium;

        public ComponentName getComponentName(Context ctx) {
            return new ComponentName(ctx.getPackageName(), "org.telegram.messenger." + key);
        }

        LauncherIcon(String key, int background, int foreground, int title) {
            this(key, background, foreground, title, false);
        }

        LauncherIcon(String key, int background, int foreground, int title, boolean premium) {
            this.key = key;
            this.background = background;
            this.foreground = foreground;
            this.title = title;
            this.premium = premium;
        }
    }
}
