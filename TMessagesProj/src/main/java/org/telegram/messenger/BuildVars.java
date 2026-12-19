/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 7.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2020.
 */

package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import com.android.billingclient.api.ProductDetails;

import java.util.Objects;

public class BuildVars {

    public static boolean DEBUG_VERSION = BuildConfig.DEBUG_VERSION;
    public static volatile boolean LOGS_ENABLED = BuildConfig.DEBUG_VERSION;
    public static boolean DEBUG_PRIVATE_VERSION = BuildConfig.DEBUG_PRIVATE_VERSION;
    public static boolean USE_CLOUD_STRINGS = true;
    public static boolean CHECK_UPDATES = true;
    public static boolean NO_SCOPED_STORAGE = Build.VERSION.SDK_INT <= 29;
    public static String BUILD_VERSION_STRING = BuildConfig.BUILD_VERSION_STRING;

    public static int APP_ID = BuildConfig.TELEGRAM_API_ID;
    public static String APP_HASH = BuildConfig.TELEGRAM_API_HASH;

    public static String SAFETYNET_KEY = BuildConfig.GOOGLE_SAFETYNET_KEY;
    public static String PLAYSTORE_APP_URL = "https://play.google.com/store/apps/details?id=org.telegram.messenger";
    public static String HUAWEI_STORE_URL = "https://appgallery.huawei.com/app/C101184875";
    public static String GOOGLE_AUTH_CLIENT_ID = BuildConfig.GOOGLE_AUTH_CLIENT_ID;

    public static String HUAWEI_APP_ID = BuildConfig.HUAWEI_APP_ID;

    public static boolean IS_BILLING_UNAVAILABLE = false;

    public static boolean SUPPORTS_PASSKEYS = Build.VERSION.SDK_INT >= 28;

    public static boolean SUPPORTS_FPNV = true;
    private static volatile boolean loggingConfigured;

    static void configureLogging(Context context) {
        if (context == null || loggingConfigured) return;
        boolean enabled = DEBUG_VERSION;
        if (!enabled) {
            try {
                SharedPreferences preferences = context.getSharedPreferences("systemConfig", Context.MODE_PRIVATE);
                enabled = preferences.getBoolean("logsEnabled", false);
            } catch (RuntimeException unavailable) {
                return;
            }
        }
        synchronized (BuildVars.class) {
            if (loggingConfigured) return;
            loggingConfigured = true;
            if (LOGS_ENABLED == BuildConfig.DEBUG_VERSION) LOGS_ENABLED = enabled;
            if (LOGS_ENABLED) {
                final Thread.UncaughtExceptionHandler pastHandler = Thread.getDefaultUncaughtExceptionHandler();
                Thread.setDefaultUncaughtExceptionHandler((thread, exception) -> {
                    try {

                        FileLog.e("Uncaught exception on "
                                + (thread != null ? thread.getName() : "(null)"), exception);
                    } catch (Throwable ignored) {
                    } finally {
                        if (pastHandler != null) {
                            pastHandler.uncaughtException(thread, exception);
                        } else {
                            android.os.Process.killProcess(android.os.Process.myPid());
                            System.exit(10);
                        }
                    }
                });
            }
        }
    }

    public static boolean useInvoiceBilling() {
        return BillingController.billingClientEmpty || DEBUG_VERSION && false || ApplicationLoader.isStandaloneBuild() || isBetaApp() && false || isHuaweiStoreApp() || hasDirectCurrency();
    }

    private static boolean hasDirectCurrency() {
        if (!BillingController.getInstance().isReady() || BillingController.PREMIUM_PRODUCT_DETAILS == null) {
            return false;
        }
        for (ProductDetails.SubscriptionOfferDetails offerDetails : BillingController.PREMIUM_PRODUCT_DETAILS.getSubscriptionOfferDetails()) {
            for (ProductDetails.PricingPhase phase : offerDetails.getPricingPhases().getPricingPhaseList()) {
                for (String cur : MessagesController.getInstance(UserConfig.selectedAccount).config.directPaymentsCurrency.get()) {
                    if (Objects.equals(phase.getPriceCurrencyCode(), cur)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static Boolean betaApp;
    public static boolean isBetaApp() {
        if (betaApp == null) {
            betaApp = ApplicationLoader.applicationContext != null && "org.telegram.messenger.beta".equals(ApplicationLoader.applicationContext.getPackageName());
        }
        return betaApp;
    }

    public static boolean isHuaweiStoreApp() {
        return ApplicationLoader.isHuaweiStoreBuild();
    }

    public static String getSmsHash() {
        return ApplicationLoader.isStandaloneBuild() ? "w0lkcmTZkKh" : (DEBUG_VERSION ? "O2P2z+/jBpJ" : "oLeq9AcOZkT");
    }
}
