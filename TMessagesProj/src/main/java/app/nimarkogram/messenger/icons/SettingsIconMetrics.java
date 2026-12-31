/* Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.icons;

import android.util.SparseArray;

import org.telegram.messenger.R;

import app.nimarkogram.messenger.AppConfig;

final class SettingsIconMetrics {
    private static final SparseArray<float[]> profiles = new SparseArray<>(213);

    private SettingsIconMetrics() {}

    static float[] get(int sourceId) {
        return profiles.get(sourceId == R.drawable.settings_wallet_dark ? R.drawable.settings_wallet : sourceId);
    }

    static int offset(int pack) {
        switch (pack) {
            case AppConfig.ICON_REPLACE_SOLAR: return 3;
            case AppConfig.ICON_REPLACE_LIQUID_GLASS: return 6;
            case AppConfig.ICON_REPLACE_PLUMPY: return 9;
            default: return 0;
        }
    }

    private static void add(int sourceId,
            float stockScale, float stockX, float stockY,
            float solarScale, float solarX, float solarY,
            float liquidScale, float liquidX, float liquidY,
            float plumpyScale, float plumpyX, float plumpyY) {
        profiles.put(sourceId, new float[]{
                stockScale, stockX, stockY, solarScale, solarX, solarY,
                liquidScale, liquidX, liquidY, plumpyScale, plumpyX, plumpyY
        });
    }

    static {
        add(R.drawable.settings_gram_24, 1.05f, 0.061f, 0.129f,  1.079f, -0.109f, 0.135f,  1.142f, 0.049f, 0.106f,  1.113f, -0.032f, -0.034f);
        add(R.drawable.msg_settings_solar, 0.877f, 0, 0,  0.932f, 0, 0,  0.952f, 0.12f, 0.12f,  0.972f, -0.001f, 0);
        add(R.drawable.settings_account, 1.073f, 0, 0.16f,  0.997f, 0, -0.27f,  1.059f, 0.115f, 0.226f,  1.023f, -0.001f, 0.091f);
        add(R.drawable.settings_chat, 1.033f, -0.244f, -0.12f,  0.939f, 0.19f, -0.17f,  0.937f, 0.161f, 0.042f,  0.94f, 0.039f, -0.029f);
        add(R.drawable.settings_privacy, 1.156f, -0.771f, 0.215f,  0.9f, 0, -0.37f,  0.969f, 0.12f, 0.799f,  0.937f, 0.14f, -0.16f);
        add(R.drawable.settings_sounds, 1.061f, -0.35f, -0.029f,  0.913f, 0, -0.39f,  0.957f, 0.078f, -0.468f,  0.957f, -0.495f, 0);
        add(R.drawable.settings_data, 1.067f, 0.078f, -0.001f,  1f, -0.1f, -0.42f,  0.996f, -0.006f, -0.327f,  0.942f, -0.09f, 0.09f);
        add(R.drawable.settings_folders, 1.107f, -0.185f, 0.419f,  0.898f, -0.04f, 0.19f,  0.942f, 0.26f, 0.942f,  0.962f, 0.12f, 0.581f);
        add(R.drawable.settings_devices, 1.051f, 0.019f, 0.026f,  0.9f, -0.18f, -0.13f,  0.889f, -0.14f, -0.799f,  0.898f, 0, -0.639f);
        add(R.drawable.settings_power, 1.042f, -0.275f, 0,  0.948f, 0.38f, 0,  0.884f, -0.025f, 0,  0.973f, -0.127f, 0);
        add(R.drawable.settings_language, 1.096f, 0.003f, 0.001f,  0.907f, 0.001f, 0,  0.935f, 0.033f, 0.032f,  0.963f, 0, 0);
        add(R.drawable.settings_premium, 1.131f, -0.065f, 0.361f,  1.075f, 0.003f, -0.204f,  0.95f, 0.086f, -0.073f,  0.952f, -0.001f, -0.104f);
        add(R.drawable.filled_earn_stars, 0.971f, -0.162f, 0.203f,  0.946f, -0.158f, 0.198f,  0.95f, 0.086f, -0.073f,  0.908f, -0.199f, 0.042f);
        add(R.drawable.filled_gram_earnings, 1.079f, -0.503f, -0.206f,  0.889f, -0.114f, 0.184f,  1.125f, -0.567f, -0.152f,  1.109f, -0.581f, -0.101f);
        add(R.drawable.settings_wallet, 0.809f, 0, 0.143f,  1.079f, -0.109f, 0.135f,  1.142f, 0.049f, 0.106f,  1.113f, -0.032f, -0.034f);
        add(R.drawable.settings_dollar_circle, 1f, 0, 0,  0.899f, 0, 0,  0.911f, 0, 0,  0.932f, 0, 0);
        add(R.drawable.settings_business, 1.073f, -0.071f, 0.191f,  0.858f, 0, -0.146f,  1.035f, 0.094f, -0.029f,  0.927f, -0.012f, 0.139f);
        add(R.drawable.settings_gift, 1.116f, 0.002f, 0.587f,  0.9f, 0, 0.046f,  0.942f, 0.05f, 0.929f,  0.964f, -0.001f, 1.008f);
        add(R.drawable.settings_ask, 1.028f, -0.299f, -0.146f,  0.93f, 0.106f, -0.109f,  0.934f, 0.156f, 0.041f,  0.937f, 0.034f, -0.035f);
        add(R.drawable.settings_faq, 1.067f, 0.022f, -0.038f,  0.918f, -0.023f, 0.117f,  0.942f, 0.096f, 0.108f,  0.969f, -0.006f, 0.024f);
        add(R.drawable.settings_features, 0.992f, 0, 0.586f,  1.233f, 0.001f, 0.42f,  0.954f, 0.063f, 0.642f,  0.964f, -0.001f, 0.407f);
        add(R.drawable.settings_policy, 0.974f, 0.007f, -0.048f,  0.937f, -0.012f, 0.087f,  0.942f, 0.1f, 0.189f,  0.972f, -0.037f, 0.04f);
        add(R.drawable.settings_calls, 1.194f, 0.291f, -0.29f,  1.045f, 0.223f, -0.227f,  1.088f, 0.381f, -0.026f,  1.097f, 0.03f, -0.031f);
        add(R.drawable.filled_chatlist_mention, 1f, 0.034f, 0.048f,  1.067f, 0.036f, 0.051f,  1.043f, 0.039f, 0.063f,  1.004f, 0.015f, 0.02f);
        add(R.drawable.filled_birthday, 1.04f, -0.001f, 0.534f,  1.109f, -0.001f, 0.597f,  1.094f, -0.03f, 0.583f,  0.912f, 0, 0.175f);
        add(R.drawable.msg_filled_menu_channels, 1.163f, 0.135f, -0.507f,  1.23f, -0.052f, 0.113f,  0.903f, -0.349f, -0.053f,  0.921f, -0.282f, -0.079f);
        add(R.drawable.filled_premium_hours, 0.963f, 0.02f, -0.005f,  1.032f, 0.021f, -0.005f,  0.925f, 0.093f, 0.108f,  0.96f, -0.009f, 0.022f);
        add(R.drawable.filled_location, 1.005f, 0, -0.05f,  0.989f, 0.003f, 0.067f,  0.971f, 0.07f, 0.29f,  0.996f, -0.001f, 0.135f);
        add(R.drawable.premium_ai_editor, 1.142f, 0.356f, 0.103f,  1.171f, 0.355f, 0.116f,  1.159f, 0.396f, 0.197f,  1.126f, 0.452f, 0.32f);
        add(R.drawable.msg_theme_solar, 0.887f, 0.037f, 0.249f,  0.942f, 0.039f, 0.264f,  0.944f, -0.023f, 0.313f,  0.974f, -0.075f, 0.172f);
        add(R.drawable.msg_msgbubble3_solar, 0.89f, 0.112f, -0.118f,  0.935f, 0.117f, -0.123f,  0.923f, 0.157f, 0.041f,  0.938f, 0.038f, -0.039f);
        add(R.drawable.msg_secret_solar, 0.885f, 0.001f, -0.287f,  0.9f, 0, -0.37f,  0.969f, 0.12f, 0.799f,  0.971f, -0.001f, 0.92f);
        add(R.drawable.msg_satellite_solar, 0.909f, 0.028f, -0.343f,  0.967f, 0.03f, -0.365f,  0.824f, 0.035f, 0.022f,  0.926f, 0.028f, -0.412f);
        add(R.drawable.msg_plugins, 0.904f, -0.409f, -0.044f,  0.973f, -0.43f, -0.379f,  0.915f, -0.217f, 0.069f,  0.974f, -0.001f, 0.483f);
        add(R.drawable.wallet_apps, 1.066f, 0.181f, 0.18f,  1.112f, 0.188f, 0.188f,  1.118f, 0.261f, 0.312f,  1.073f, 0.217f, 0.217f);
        add(R.drawable.msg_info_solar, 0.89f, 0, -0.022f,  0.935f, 0, -0.023f,  0.925f, 0.099f, 0.097f,  0.961f, -0.001f, -0.001f);
        add(R.drawable.msg_speed, 0.891f, -0.269f, 0.114f,  0.948f, -0.261f, 0.001f,  0.864f, 0.088f, -0.05f,  0.891f, -0.017f, -0.069f);
        add(R.drawable.msg_notifications, 0.835f, -0.002f, -0.348f,  0.913f, 0, -0.39f,  0.957f, 0.078f, -0.468f,  0.936f, 0, -0.581f);
        add(R.drawable.msg_satellite, 0.851f, -0.312f, -1.221f,  0.967f, 0.03f, -0.365f,  0.824f, 0.035f, 0.022f,  0.926f, 0.028f, -0.412f);
        add(R.drawable.files_storage, 1.109f, -0.127f, 0.008f,  0.953f, -0.019f, 0,  0.918f, -0.007f, 0.175f,  1.033f, 0.024f, -0.001f);
        add(R.drawable.msg_screencast_off, 0.818f, -0.056f, 0.164f,  0.852f, 0.009f, -0.045f,  0.906f, 0.027f, 0.012f,  0.886f, -0.001f, -0.411f);
        add(R.drawable.msg_played, 1f, -0.011f, -0.011f,  0.944f, 0.02f, -0.004f,  0.922f, 0.092f, 0.092f,  0.954f, 0, -0.001f);
        add(R.drawable.msg_archive_stories, 0.919f, 0.251f, -0.004f,  0.979f, 0.267f, -0.004f,  1.007f, 0.084f, 0.095f,  0.95f, 0, 0.187f);
        add(R.drawable.msg_filled_data_received, 1.221f, 0, -0.827f,  1.182f, 0.002f, 0.036f,  0.933f, 0.079f, 0.752f,  0.963f, -0.001f, 0.775f);
        add(R.drawable.msg_share, 0.964f, -0.014f, 0.379f,  0.927f, 0.105f, -0.53f,  1.007f, 0.086f, 0.114f,  1.078f, 0.151f, -0.02f);
        add(R.drawable.msg_download, 1.005f, 0.168f, -0.252f,  0.935f, 0.001f, -0.087f,  0.933f, 0.079f, 0.752f,  0.963f, -0.001f, 0.775f);
        add(R.drawable.msg_folders, 0.977f, 0.09f, -0.292f,  0.898f, -0.04f, 0.19f,  0.942f, 0.26f, 0.942f,  0.965f, 0.131f, 0.993f);
        add(R.drawable.msg_colors, 0.834f, 0.243f, -0.06f,  0.915f, 0.022f, 0.42f,  0.94f, 0.097f, 0.003f,  0.983f, -1.191f, -0.23f);
        add(R.drawable.msg_msgbubble3, 0.897f, -0.154f, 0.111f,  0.935f, 0.117f, -0.123f,  0.923f, 0.157f, 0.041f,  0.938f, 0.038f, -0.039f);
        add(R.drawable.input_smile, 0.969f, 0.123f, 0.047f,  0.937f, 0, -0.208f,  0.924f, 0.095f, 0.068f,  0.959f, -0.001f, -0.048f);
        add(R.drawable.msg_photos_solar, 0.873f, -0.1f, 0.003f,  0.932f, -0.106f, 0.003f,  0.931f, 0.097f, 0.026f,  1.007f, 0.003f, -0.031f);
        add(R.drawable.msg_edit_solar, 0.875f, -0.057f, 0.059f,  0.873f, -0.061f, 0.063f,  1.027f, 0.022f, 0.055f,  1.022f, -0.045f, 0.044f);
        add(R.drawable.tabs_reorder, 0.816f, -0.077f, -0.294f,  0.932f, -0.29f, -0.363f,  0.918f, 0.739f, 0.312f,  0.985f, 0.32f, -0.073f);
        add(R.drawable.msg_hybrid, 0.896f, 0.063f, 0.059f,  0.838f, 0.033f, 0.329f,  0.93f, 0.081f, 0.828f,  0.812f, -0.011f, -0.045f);
        add(R.drawable.msg_jobtitle, 0.928f, 0, 0.313f,  0.936f, 0, -0.187f,  0.91f, 0.069f, 0.229f,  0.927f, -0.001f, 0.186f);
        add(R.drawable.msg_zoomin, 0.999f, 0.605f, -0.121f,  0.852f, 0.001f, -0.003f,  0.935f, 0.159f, 0.159f,  0.952f, -0.039f, -0.039f);
        add(R.drawable.msg_reset, 0.907f, 0.092f, 0.06f,  0.997f, -0.034f, 0.584f,  0.969f, 0.273f, 0.168f,  0.978f, -0.089f, 0.426f);
        add(R.drawable.msg_customize, 0.993f, 0, 0,  0.961f, 0, 0.004f,  0.972f, 0.157f, -0.004f,  0.992f, 0.052f, 0);
        add(R.drawable.msg_info, 0.845f, 0, -0.015f,  0.935f, 0, -0.023f,  0.925f, 0.099f, 0.097f,  0.961f, -0.001f, -0.001f);
        add(R.drawable.msg_edit, 1.037f, -0.395f, 0.05f,  0.873f, -0.061f, 0.063f,  1.027f, 0.022f, 0.055f,  1.022f, -0.045f, 0.044f);
        add(R.drawable.msg_gallery, 0.851f, 0.308f, -0.136f,  0.939f, 0.089f, -0.219f,  0.933f, 0.079f, 0.752f,  0.963f, -0.001f, 0.775f);
        add(R.drawable.msg_delete, 0.915f, -0.154f, 0.571f,  0.874f, 0.143f, -0.119f,  0.94f, 0.039f, 0.316f,  0.962f, -0.001f, 0.316f);
        add(R.drawable.msg_list, 1.115f, 0, 0,  1.204f, 0, 0,  0.965f, 0.106f, 0.115f,  1.085f, -0.001f, 0.35f);
        add(R.drawable.msg_actions, 1.148f, 0, 0,  1.136f, 0, 0.002f,  1.018f, 0.027f, 0.055f,  1.032f, 0, -0.001f);
        add(R.drawable.msg_reactions, 1.03f, -0.002f, 0.506f,  0.957f, -0.001f, 0.418f,  0.889f, 0.128f, -0.48f,  0.912f, -0.001f, -0.584f);
        add(R.drawable.camera_solar, 0.903f, -0.037f, -0.162f,  0.961f, -0.039f, -0.173f,  0.919f, 0.085f, -0.039f,  0.949f, -0.01f, -0.076f);
        add(R.drawable.msg_download_solar, 0.877f, 0.001f, -0.082f,  0.935f, 0.001f, -0.087f,  0.933f, 0.079f, 0.752f,  0.963f, -0.001f, 0.775f);
        add(R.drawable.msg_video, 0.91f, 0, 0,  1.024f, -0.076f, 0.022f,  1.007f, 0.084f, 0.095f,  1.027f, 0.005f, -0.006f);
        add(R.drawable.msg_settings, 0.819f, -0.002f, 0.001f,  0.932f, 0, 0,  0.952f, 0.12f, 0.12f,  0.972f, -0.001f, 0);
        add(R.drawable.msg_recent, 0.978f, -0.043f, 0.013f,  0.934f, -0.026f, -0.01f,  0.925f, 0.093f, 0.108f,  0.96f, -0.009f, 0.022f);
        add(R.drawable.msg_forward, 1.162f, -0.203f, -0.134f,  0.927f, 0.105f, -0.53f,  1.04f, 0.049f, -0.257f,  1.078f, 0.151f, -0.02f);
        add(R.drawable.msg_replace, 0.959f, 0, 0,  0.919f, 0.001f, -0.002f,  0.911f, 0.137f, 0.1f,  0.988f, 0.033f, -0.37f);
        add(R.drawable.msg_noise_on, 0.813f, 0.04f, -0.229f,  0.926f, 0.013f, -0.03f,  0.871f, -0.492f, 0.079f,  0.871f, -0.484f, -0.001f);
        add(R.drawable.msg_work, 0.881f, -0.216f, -0.207f,  0.858f, 0, -0.146f,  1.035f, 0.094f, -0.029f,  0.859f, 0.503f, 0.092f);
        add(R.drawable.msg_search, 0.962f, 0.161f, 0.35f,  0.853f, 0.017f, 0.016f,  0.933f, 0.156f, 0.156f,  0.956f, -0.071f, -0.071f);
        add(R.drawable.msg_reorder, 1.053f, 0, 0.176f,  1.204f, 0, 0,  0.965f, 0.106f, 0.115f,  0.955f, -0.001f, -0.001f);
        add(R.drawable.menu_reply, 1.142f, 0.124f, 0.256f,  0.927f, -0.104f, -0.53f,  1.04f, 0.287f, -0.129f,  1.078f, -0.151f, -0.02f);
        add(R.drawable.msg_copy, 0.929f, 0.106f, 0.1f,  0.912f, 0.547f, 0.578f,  1.007f, 0.001f, 0.001f,  0.97f, 0.114f, -0.106f);
        add(R.drawable.msg_pin, 1.036f, -0.293f, 0.489f,  0.868f, -0.28f, 0.272f,  0.931f, 0.175f, -0.04f,  0.987f, 0.498f, -0.499f);
        add(R.drawable.msg_shareout, 0.969f, 0.44f, -0.143f,  0.954f, -0.397f, 0,  0.919f, 0.158f, 0.023f,  0.944f, 0.331f, -0.001f);
        add(R.drawable.msg_translate, 0.914f, -0.021f, 0.36f,  0.918f, -0.053f, 0.007f,  0.918f, 0.113f, 0.112f,  0.922f, -0.146f, -0.135f);
        add(R.drawable.msg_notspam, 0.812f, 0.128f, 0.138f,  0.954f, 0, 0.123f,  0.942f, 0.1f, 0.189f,  0.993f, -0.001f, -0.342f);
        add(R.drawable.msg_contacts, 1.021f, -0.011f, -0.006f,  0.997f, 0, -0.27f,  1.059f, 0.115f, 0.226f,  1.021f, -0.001f, 0.091f);
        add(R.drawable.msg_block, 0.972f, -0.009f, -0.009f,  0.948f, 0.002f, -0.002f,  0.952f, 0.126f, 0.126f,  0.949f, -0.001f, -0.001f);
        add(R.drawable.msg_pin_code, 0.854f, 0, -0.043f,  0.945f, 0.001f, -0.291f,  0.965f, 0.093f, 0.405f,  0.862f, -0.086f, -0.001f);
        add(R.drawable.msg_saved, 0.927f, -0.155f, 0.277f,  0.954f, 0.001f, 0.043f,  0.971f, 0.057f, -0.179f,  1.002f, -0.001f, -0.2f);
        add(R.drawable.msg_archive, 0.9f, 0.15f, 0.047f,  0.934f, 0, 0.253f,  0.954f, 0.035f, 0.089f,  0.95f, 0, 0.187f);
        add(R.drawable.msg2_policy, 0.824f, 0.111f, 0.129f,  0.937f, -0.012f, 0.087f,  0.942f, 0.1f, 0.189f,  0.969f, -0.037f, 0.04f);
        add(R.drawable.msg_user_remove, 0.813f, -0.165f, -0.21f,  0.874f, 0.011f, -0.317f,  0.952f, 0.126f, 0.126f,  0.893f, -0.769f, -1.196f);
        add(R.drawable.msg_contact_add, 0.85f, -0.108f, 0.3f,  0.856f, 0.011f, -0.31f,  0.917f, -1.328f, -1.133f,  0.917f, -1.26f, -1.218f);
        add(R.drawable.msg_link_2_solar, 1.109f, 0.183f, 0.466f,  1.182f, 0.195f, 0.496f,  0.976f, 0.066f, 0.066f,  0.988f, -0.001f, 0);
        add(R.drawable.msg_log_solar, 0.878f, 0.002f, -0.032f,  0.936f, 0.002f, -0.034f,  0.925f, 0.093f, 0.108f,  0.939f, -0.001f, 0.559f);
        add(R.drawable.msg_retry_solar, 0.896f, 0.004f, -0.002f,  0.954f, 0.004f, -0.002f,  0.977f, 0.165f, 0.079f,  0.84f, -0.002f, -0.001f);
        add(R.drawable.msg_voice_unmuted, 0.896f, -0.116f, -0.189f,  0.954f, -0.124f, -0.201f,  0.999f, 0.077f, 0.03f,  0.998f, -0.001f, 0.218f);
        add(R.drawable.msg_permissions, 0.899f, -0.018f, 0.064f,  0.913f, -0.164f, 0.059f,  0.915f, 0, 0.13f,  0.94f, 0.175f, -0.169f);
        add(R.drawable.msg_link_2, 1.213f, -0.145f, -0.341f,  1.182f, 0.195f, 0.496f,  0.976f, 0.066f, 0.066f,  0.988f, -0.001f, 0);
        add(R.drawable.msg_payment_card_solar, 0.885f, -0.041f, -0.075f,  0.943f, -0.044f, -0.08f,  0.935f, 0.098f, 0.099f,  0.963f, 0.021f, 0.061f);
        add(R.drawable.msg_add, 1.071f, 0, 0,  1.129f, 0, 0,  0.963f, 0.092f, 0.083f,  0.963f, -0.001f, -0.178f);
        add(R.drawable.msg_search_solar, 0.85f, 0.016f, 0.015f,  0.853f, 0.017f, 0.016f,  0.933f, 0.156f, 0.156f,  0.956f, -0.071f, -0.071f);
        add(R.drawable.msg_channel, 0.895f, 0.139f, -0.282f,  0.953f, -0.116f, 0.061f,  0.903f, -0.349f, -0.053f,  0.921f, -0.282f, -0.079f);
        add(R.drawable.input_dictation, 0.891f, -0.01f, -0.142f,  0.949f, 0.126f, 0.199f,  0.906f, 0.119f, 0.427f,  0.886f, 0.016f, -0.003f);
        add(R.drawable.msg_sendfile, 0.978f, -0.051f, 0.257f,  0.947f, 0.012f, 0.002f,  0.947f, 0.109f, 0.077f,  0.981f, 0.031f, 0.027f);
        add(R.drawable.news_chats, 0.829f, 0.035f, 0.32f,  0.939f, 0.19f, -0.17f,  0.937f, 0.161f, 0.042f,  0.936f, 0.039f, -0.029f);
        add(R.drawable.msg_reactions2, 0.876f, 0.003f, 0.052f,  0.957f, -0.001f, 0.418f,  0.889f, 0.128f, -0.48f,  0.912f, -0.001f, -0.584f);
        add(R.drawable.msg_filled_storageusage, 1.034f, 0.11f, -0.012f,  1.076f, 0.452f, 0.038f,  0.918f, -0.007f, 0.175f,  0.949f, 0.206f, -0.088f);
        add(R.drawable.msg_filled_datausage, 1.203f, -0.212f, -0.019f,  1f, -0.1f, -0.42f,  0.996f, -0.006f, -0.327f,  0.97f, 0.034f, -1.276f);
        add(R.drawable.msg_filled_sdcard, 1.106f, -0.067f, -0.127f,  1.182f, 0.11f, -0.201f,  0.94f, 0.106f, -0.004f,  0.977f, -0.028f, 0.062f);
        add(R.drawable.msg_filled_menu_users, 1.254f, 0, -0.629f,  1.276f, 0, -0.393f,  1.024f, 0.111f, 0.219f,  1.021f, -0.001f, 0.091f);
        add(R.drawable.msg_filled_menu_groups, 0.996f, -0.217f, -0.014f,  1.145f, 0.001f, -0.212f,  1.046f, 0.012f, -0.315f,  0.982f, 0.188f, -0.361f);
        add(R.drawable.msg_filled_stories, 0.903f, 0.375f, 0.011f,  0.962f, 0.4f, 0.012f,  0.922f, 0.092f, 0.092f,  0.954f, 0, -0.001f);
        add(R.drawable.msg_filled_data_videos, 1.102f, -0.172f, 0.175f,  1.078f, 0.305f, -0.247f,  0.882f, 0.247f, 0.061f,  0.899f, -0.179f, -0.001f);
        add(R.drawable.msg_filled_data_files, 1.19f, -0.266f, 0.228f,  1.182f, 0.233f, -0.25f,  0.947f, 0.109f, 0.077f,  0.981f, 0.031f, 0.027f);
        add(R.drawable.msg_filled_data_photos, 1.081f, 0.02f, 0.146f,  1.182f, 0.025f, 0.048f,  1.007f, 0.013f, -0.015f,  1.007f, 0.003f, -0.031f);
        add(R.drawable.msg_filled_data_messages, 0.968f, -0.284f, -0.139f,  1.182f, 0.061f, -0.057f,  0.934f, 0.156f, 0.041f,  0.936f, 0.039f, -0.029f);
        add(R.drawable.msg_filled_data_music, 0.966f, 0.011f, 0.005f,  1.051f, -0.006f, 0,  0.922f, 0.092f, 0.092f,  0.954f, 0, -0.001f);
        add(R.drawable.msg_filled_data_voice, 1.049f, 0, -0.161f,  1.13f, 0.353f, -0.84f,  0.999f, 0.077f, 0.03f,  0.998f, -0.001f, 0.218f);
        add(R.drawable.msg_filled_data_calls, 1.222f, 0.285f, -0.691f,  1.249f, 0.276f, -0.277f,  1.088f, 0.381f, -0.026f,  1.097f, 0.03f, -0.031f);
        add(R.drawable.msg_filled_data_sent, 1.164f, 0, -0.262f,  1.182f, 0.002f, 0.007f,  0.933f, 0.079f, -0.754f,  0.96f, -0.001f, -0.81f);
        add(R.drawable.msg_download_settings, 1.049f, -0.094f, -0.183f,  1.119f, -0.1f, -0.195f,  0.975f, 0.251f, -0.004f,  0.992f, 0.052f, 0);
        add(R.drawable.pill_proxy, 0.834f, -0.016f, 0.221f,  0.932f, -0.003f, -0.07f,  0.938f, 0.094f, 0.18f,  0.972f, -0.037f, 0.04f);
        add(R.drawable.wallet_protect, 0.74f, 0.002f, -0.006f,  0.74f, 0.002f, -0.006f,  0.753f, 0.073f, 0.108f,  0.74f, -0.001f, -0.003f);
        add(R.drawable.msg_stats, 1.057f, 0.069f, -0.404f,  0.847f, 0.271f, -0.42f,  0.981f, -0.065f, 0.307f,  0.971f, -0.171f, 0.47f);
        add(R.drawable.pill_ton_rate, 1.112f, 0.071f, -0.012f,  0.956f, -0.065f, -0.032f,  1.112f, 0.054f, 0.138f,  1.089f, -0.106f, 0.1f);
        add(R.drawable.pill_usd, 0.977f, 0.002f, 0,  0.977f, 0.007f, -0.014f,  0.977f, 0.163f, 0.264f,  1.016f, 0.003f, -0.005f);
        add(R.drawable.pill_weather, 1.075f, 0.06f, 0.127f,  0.915f, -0.42f, 0.113f,  1.075f, 0.215f, 0.339f,  1.066f, -0.356f, 0.233f);
        add(R.drawable.pill_cache, 1.194f, 0.502f, 0.042f,  1.032f, 0, -0.045f,  1.194f, 0.603f, 0.313f,  1.152f, 0, 0.204f);
        add(R.drawable.msg_calls, 1.013f, 0.102f, -0.47f,  1.073f, 0.229f, -0.233f,  1.101f, 0.395f, -0.027f,  1.121f, 0.031f, -0.032f);
        add(R.drawable.msg_groups, 0.85f, 0.01f, -0.136f,  1.021f, 0.577f, 0.376f,  1.048f, 0.013f, -0.324f,  1.017f, 0.195f, -0.374f);
        add(R.drawable.msg2_block2, 0.943f, -0.423f, 0.565f,  0.974f, 0, -0.001f,  0.986f, 0.131f, 0.131f,  0.984f, -0.001f, -0.001f);
        add(R.drawable.msg2_autodelete, 0.952f, 0.299f, -0.274f,  0.974f, 0.304f, 0.016f,  0.96f, 0.097f, 0.112f,  1.003f, -0.034f, -0.108f);
        add(R.drawable.msg2_email, 0.974f, -0.001f, 0.127f,  0.974f, 0, 0.094f,  0.956f, 0.043f, -0.091f,  0.998f, -0.001f, 0.064f);
        add(R.drawable.msg_background, 0.932f, -0.108f, -0.28f,  0.884f, -0.053f, 0.022f,  0.966f, 0.101f, 0.027f,  0.985f, -0.097f, -0.117f);
        add(R.drawable.msg2_archived_stickers, 0.851f, -0.442f, -0.311f,  0.931f, -0.001f, 0.262f,  0.932f, -0.096f, -0.075f,  0.989f, 0.019f, 1.001f);
        add(R.drawable.msg2_help, 0.895f, -0.024f, 0.088f,  0.951f, -0.023f, 0.122f,  0.977f, 0.099f, 0.112f,  0.997f, 0.096f, -0.081f);
        add(R.drawable.msg_leave, 0.939f, 0.676f, 0.153f,  0.949f, -0.57f, -0.001f,  0.957f, -0.976f, 0.102f,  0.988f, -1.207f, -0.001f);
        add(R.drawable.filled_premium_camera, 0.966f, 0, 0.164f,  0.961f, -0.039f, -0.173f,  0.919f, 0.085f, -0.039f,  0.949f, -0.01f, -0.076f);
        add(R.drawable.msg_premium_limits, 1.17f, -0.344f, -0.099f,  1.244f, -0.366f, -0.105f,  1.192f, -0.353f, -0.086f,  0.975f, -0.002f, -0.002f);
        add(R.drawable.msg_premium_uploads, 1.134f, -0.625f, -0.166f,  1.182f, 0.233f, -0.25f,  0.947f, 0.109f, 0.077f,  0.981f, 0.031f, 0.027f);
        add(R.drawable.msg_premium_speed, 0.998f, -0.603f, 1.031f,  1.061f, -0.641f, 1.097f,  0.864f, 0.088f, -0.05f,  0.891f, -0.017f, -0.069f);
        add(R.drawable.msg_premium_voice, 1.043f, 0, 0.016f,  0.853f, 0.015f, 0.33f,  0.999f, 0.077f, 0.03f,  0.998f, -0.001f, 0.218f);
        add(R.drawable.msg_premium_ads, 1.101f, 0.354f, 0.232f,  1.175f, 0.378f, 0.247f,  0.912f, -0.02f, -0.001f,  0.847f, 0.011f, -0.034f);
        add(R.drawable.msg_premium_reactions, 1.072f, -0.001f, -0.243f,  0.965f, 0.001f, 0.368f,  0.889f, 0.128f, -0.479f,  0.912f, -0.001f, -0.584f);
        add(R.drawable.msg_premium_stickers, 1.081f, 0.104f, 0.141f,  0.982f, -0.045f, -0.111f,  0.929f, 0.055f, 0.084f,  0.983f, -0.024f, -0.045f);
        add(R.drawable.msg_premium_emoji, 1.18f, -0.042f, 0.103f,  1.264f, -0.045f, 0.111f,  1.015f, 0.011f, -0.149f,  0.959f, -0.001f, -0.048f);
        add(R.drawable.menu_premium_tools, 1.008f, -0.098f, -0.006f,  1.011f, 0.135f, -0.092f,  0.981f, 0.113f, 0.002f,  1.061f, 0.062f, -0.015f);
        add(R.drawable.msg_premium_badge, 0.999f, -0.062f, 0.426f,  1.066f, -0.066f, 0.454f,  1.023f, -0.043f, 0.525f,  0.951f, -0.001f, -0.103f);
        add(R.drawable.filled_messages_paid, 0.964f, -0.271f, -0.143f,  1.031f, -0.29f, -0.153f,  1.024f, -0.292f, -0.139f,  0.936f, 0.033f, -0.034f);
        add(R.drawable.msg_premium_avatar, 1.006f, 0.014f, 0,  1.077f, 0.015f, 0,  0.991f, 0.041f, 0.014f,  1.023f, -0.001f, 0.091f);
        add(R.drawable.premium_tags, 0.965f, 0.02f, -0.134f,  1.03f, 0.021f, -0.143f,  0.933f, -0.115f, 0.064f,  0.957f, -0.198f, -0.075f);
        add(R.drawable.msg_premium_icons, 0.977f, -0.003f, -0.134f,  1.044f, -0.003f, -0.144f,  0.954f, -0.478f, 0.768f,  0.963f, -0.002f, 0.001f);
        add(R.drawable.premium_status, 1.047f, -0.69f, -0.203f,  1.119f, -0.737f, -0.217f,  0.942f, 0.374f, 0.477f,  0.871f, 0.822f, 0.311f);
        add(R.drawable.msg_premium_translate, 1.019f, -0.096f, -0.024f,  0.918f, -0.053f, 0.007f,  0.918f, 0.113f, 0.112f,  0.922f, -0.146f, -0.135f);
        add(R.drawable.premium_wallpaper, 1.043f, 0.571f, 0.13f,  0.854f, -0.051f, 0.021f,  0.931f, 0.097f, 0.026f,  1.007f, 0.003f, -0.031f);
        add(R.drawable.premium_colors, 1.002f, -0.728f, 0.574f,  1.048f, -0.762f, 0.598f,  0.882f, 0.054f, 0.408f,  0.888f, 0.008f, 0.197f);
        add(R.drawable.menu_premium_seen, 0.988f, -0.069f, 0.225f,  1.053f, -0.074f, 0.24f,  1.003f, 0.676f, -0.072f,  1.008f, 0.707f, 0.219f);
        add(R.drawable.filled_premium_business, 1.002f, -0.064f, 0.035f,  0.871f, 0, -0.222f,  0.914f, 0.027f, 0.139f,  0.922f, -0.012f, 0.138f);
        add(R.drawable.menu_premium_effects, 0.949f, -0.012f, -0.135f,  0.985f, -0.151f, 0.319f,  0.92f, 0.148f, 0.039f,  1.012f, -0.219f, 0.341f);
        add(R.drawable.filled_sharing_off2_24, 0.936f, -0.03f, 0.023f,  0.999f, -0.032f, 0.025f,  0.984f, -0.031f, 0,  0.92f, -0.001f, -0.088f);
        add(R.drawable.premium_rich_editor, 1.026f, -0.171f, -0.019f,  1.099f, -0.184f, -0.02f,  1.081f, -0.177f, 0.007f,  1.043f, -0.174f, -0.006f);
        add(R.drawable.filled_open_message, 0.913f, -0.225f, -0.134f,  0.977f, -0.24f, -0.143f,  0.978f, 0.042f, 0.432f,  0.938f, 0.02f, -0.029f);
        add(R.drawable.filled_premium_away, 0.915f, 0.055f, 0.29f,  0.979f, 0.059f, 0.31f,  0.973f, 0.082f, 0.445f,  0.938f, 0.035f, -0.046f);
        add(R.drawable.filled_premium_bots, 0.894f, -0.102f, 0.325f,  0.866f, 0, 0.46f,  0.805f, 0.105f, 0.903f,  0.822f, 0, 1.014f);
        add(R.drawable.filled_premium_chatlink, 0.928f, 0.066f, 0.298f,  0.993f, 0.07f, 0.319f,  0.975f, 0.079f, 0.454f,  0.939f, 0.031f, -0.033f);
        add(R.drawable.filled_premium_intro, 0.934f, 0.053f, 0.305f,  1f, 0.057f, 0.327f,  0.925f, 0.099f, 0.097f,  0.938f, 0.034f, -0.036f);
        add(R.drawable.filled_premium_status2, 0.982f, 0.002f, 0.442f,  1.05f, 0.002f, 0.473f,  0.957f, 0.001f, 0.134f,  0.927f, -0.001f, 0.186f);
        add(R.drawable.msg_secret, 0.882f, 0, 0.042f,  0.932f, 0, -0.37f,  1.004f, 0.12f, 0.834f,  1.006f, -0.001f, 0.953f);
        add(R.drawable.msg2_secret, 0.885f, 0, 0.018f,  0.932f, 0, -0.37f,  1.004f, 0.12f, 0.834f,  1.006f, -0.001f, 0.953f);
        add(R.drawable.msg2_devices, 0.898f, 0.047f, -0.36f,  0.917f, -0.18f, -0.13f,  0.92f, -0.14f, -0.83f,  0.899f, -0.161f, -0.967f);
        add(R.drawable.msg2_data, 0.93f, -0.124f, 0.115f,  0.974f, -0.02f, 0.021f,  0.953f, -0.007f, 0.181f,  0.982f, -0.16f, 0.159f);
        add(R.drawable.msg2_discussion, 0.952f, -0.163f, 0.117f,  0.952f, 0.19f, -0.17f,  0.937f, 0.167f, 0.043f,  0.938f, 0.04f, -0.041f);
        add(R.drawable.msg2_speech, 1.009f, 0, 0.203f,  0.879f, 0.015f, 0.341f,  1.034f, 0.08f, 0.031f,  1.032f, -0.001f, 0.226f);
        add(R.drawable.msg2_sticker, 0.975f, -0.059f, -0.116f,  1.013f, -0.047f, -0.115f,  0.964f, 0.057f, 0.087f,  1.02f, -0.025f, -0.046f);
        add(R.drawable.msg2_battery, 0.882f, -0.201f, -0.004f,  0.974f, 0.38f, 0,  0.914f, -0.039f, 0,  0.997f, -0.397f, 0.001f);
        add(R.drawable.msg2_folder, 0.977f, -0.074f, 0.206f,  0.93f, -0.04f, 0.19f,  0.977f, 0.26f, 0.977f,  1f, 0.136f, 1.028f);
        add(R.drawable.msg_settings_premium, 0.808f, -0.065f, -0.419f,  0.861f, -0.069f, -0.447f,  0.983f, 0.089f, -0.076f,  0.984f, -0.001f, -0.107f);
        add(R.drawable.msg2_language, 0.906f, 0, 0.005f,  0.939f, 0.001f, 0,  0.969f, 0.034f, 0.034f,  0.997f, 0, 0);
        add(R.drawable.outline_add_account, 0.852f, -0.271f, -0.287f,  0.892f, 0.012f, -0.323f,  1.04f, -0.28f, 0.103f,  0.93f, -1.277f, -1.235f);
        add(R.drawable.menu_night_mode_24, 1.052f, 0.864f, -0.684f,  1.022f, 0.42f, -0.42f,  1.059f, -0.023f, -0.033f,  0.984f, 0.496f, 0.4f);
        add(R.drawable.msg_theme, 0.964f, -0.09f, 0.023f,  0.979f, 0.041f, 0.274f,  0.979f, -0.023f, 0.324f,  1.008f, -0.078f, 0.178f);
        add(R.drawable.msg2_animations, 0.895f, -0.011f, -0.011f,  0.974f, 0.021f, -0.004f,  0.901f, 0.096f, 0.056f,  0.989f, 0, -0.001f);
        add(R.drawable.menu_2sv, 0.876f, -0.002f, 0.374f,  0.917f, -0.002f, 0.392f,  0.967f, 0.095f, 0.177f,  0.991f, -0.001f, 0.051f);
        add(R.drawable.menu_2sv_on, 0.876f, -0.022f, 0.363f,  0.917f, -0.023f, 0.38f,  0.973f, 0.099f, 0.178f,  1.003f, -0.038f, 0.042f);
        add(R.drawable.msg2_permissions, 0.913f, -0.033f, 0.021f,  0.914f, -0.169f, 0.061f,  0.914f, 0, 0.135f,  0.939f, 0.181f, -0.175f);
        add(R.drawable.msg_openprofile, 0.859f, -0.001f, -0.076f,  0.97f, 0.002f, -0.085f,  0.942f, 0.021f, 0.05f,  0.983f, -0.001f, -0.052f);
        add(R.drawable.msg_menu_stories, 0.872f, 0.187f, 0.018f,  0.921f, 0.198f, 0.019f,  1.046f, 0.087f, 0.098f,  0.989f, 0, -0.001f);
        add(R.drawable.msg_markunread, 0.915f, -0.455f, 0.333f,  0.924f, -0.098f, 0.097f,  0.935f, 0.156f, 0.038f,  0.86f, -0.947f, 1.017f);
        add(R.drawable.msg_stories_saved, 0.928f, 0.231f, 0.023f,  0.974f, 0.316f, 0.061f,  0.953f, 0.088f, 0.088f,  0.982f, -0.001f, -0.004f);
        add(R.drawable.msg_block2, 0.918f, -0.388f, 0.58f,  0.974f, 0, -0.001f,  0.986f, 0.131f, 0.131f,  0.984f, -0.001f, -0.001f);
        add(R.drawable.msg_qrcode, 0.922f, 0.151f, 0.151f,  0.918f, 0.08f, 0.079f,  1.003f, 0.208f, 0.208f,  1.022f, 0.026f, 0.026f);
        add(R.drawable.msg2_smile_status, 0.923f, 0, -0.086f,  0.969f, 0.001f, -0.215f,  0.949f, 0.13f, 0.102f,  0.994f, -0.001f, -0.049f);
        add(R.drawable.msg2_ask_question, 0.877f, -0.002f, -0.017f,  0.947f, 0.11f, -0.113f,  0.939f, 0.162f, 0.043f,  0.936f, 0.041f, -0.031f);
        add(R.drawable.msg2_call_earpiece, 0.978f, 0.017f, 0.149f,  1.073f, 0.229f, -0.233f,  1.056f, -0.382f, 0.681f,  1.121f, 0.031f, -0.032f);
        add(R.drawable.msg2_videocall, 0.915f, -0.432f, 0,  0.974f, 0.005f, -0.003f,  0.914f, 0.256f, 0.063f,  0.93f, -0.186f, -0.001f);
        add(R.drawable.msg2_gif, 0.878f, 0.026f, -0.292f,  0.892f, 0.031f, 0.001f,  0.972f, 0.103f, 0.065f,  1.007f, -0.004f, -0.034f);
        add(R.drawable.photo_star, 0.946f, 0.001f, 0.267f,  0.997f, 0.001f, 0.281f,  0.976f, 0.097f, 0.433f,  0.93f, -0.001f, -0.101f);
        add(R.drawable.speech_row_lock, 1.136f, 0, -0.501f,  0.948f, 0, -0.37f,  1.036f, 0.12f, 0.866f,  1.041f, -0.001f, 0.986f);
        add(R.drawable.speech_row_mic, 1.136f, 0, 0.056f,  0.892f, 0.016f, 0.345f,  1.061f, 0.082f, 0.032f,  1.061f, -0.001f, 0.232f);
        add(R.drawable.speech_row_captions, 1.2f, 0, -0.029f,  1.088f, 0.042f, 0.01f,  1.146f, 0.09f, 0.06f,  1.189f, 0.021f, 0.006f);
        add(R.drawable.msg_stories_order, 0.897f, 0.053f, -0.091f,  0.927f, 0.055f, -0.094f,  0.903f, -0.271f, -0.011f,  0.995f, -0.001f, 0.014f);
        add(R.drawable.msg_stories_stealth, 0.88f, 0, 0,  0.944f, 0.004f, 0.007f,  0.889f, 0.059f, 0.047f,  0.903f, 0.003f, -0.005f);
        add(R.drawable.menu_quality_hd, 0.905f, 0.292f, -0.009f,  0.959f, 0.309f, -0.009f,  0.915f, -0.014f, 0.059f,  0.939f, -0.008f, -0.005f);
        add(R.drawable.msg_stories_views, 0.884f, 0, 0,  0.917f, 0, 0,  0.901f, 0.096f, 0.056f,  0.919f, 0.005f, -0.006f);
        add(R.drawable.msg_stories_timer, 0.889f, -0.037f, 0.06f,  0.934f, -0.039f, 0.063f,  0.945f, 0.048f, 0.453f,  0.979f, -0.007f, 0.192f);
        add(R.drawable.msg_stories_save, 0.905f, 0.331f, -0.154f,  0.945f, 0.346f, -0.161f,  0.943f, -0.356f, 0.108f,  0.998f, -0.001f, 0.804f);
        add(R.drawable.msg_stories_caption, 1.065f, 0.156f, -0.093f,  1.079f, 0.166f, -0.318f,  0.984f, 0.109f, 0.119f,  0.956f, 0.264f, -0.359f);
        add(R.drawable.msg_stories_link, 0.991f, 0, 0,  0.892f, 0, 0,  0.992f, 0.056f, 0.056f,  1.014f, -0.001f, -0.001f);
        add(R.drawable.menu_premium_location, 0.887f, -0.657f, -0.546f,  0.934f, -0.69f, -0.574f,  0.907f, -1.292f, 1.468f,  0.907f, -1.339f, 1.413f);
        add(R.drawable.menu_premium_clock, 0.909f, -0.029f, 0.004f,  0.959f, -0.03f, 0.005f,  0.96f, 0.097f, 0.112f,  0.995f, -0.009f, 0.023f);
        add(R.drawable.menu_quickreply, 0.895f, -0.08f, 0.001f,  0.895f, -0.076f, 0.001f,  0.939f, -0.149f, 0.035f,  0.938f, 0.021f, -0.03f);
        add(R.drawable.menu_feature_status, 0.989f, 0.189f, 0.469f,  1.046f, 0.2f, 0.496f,  0.988f, 0.417f, 0.541f,  0.901f, 0.85f, 0.322f);
        add(R.drawable.menu_premium_away, 0.88f, 0.457f, 0.27f,  0.879f, 0.457f, 0.268f,  0.94f, -0.018f, -0.43f,  1.029f, 0.032f, -0.074f);
        add(R.drawable.menu_premium_chatbot, 0.838f, 0.164f, 0.343f,  0.838f, 0.167f, 0.342f,  0.834f, 0.109f, 0.936f,  0.851f, 0, 1.05f);
        add(R.drawable.menu_feature_intro, 0.843f, -0.031f, 0.089f,  0.873f, -0.031f, 0.091f,  0.981f, 0.193f, 0.013f,  0.938f, 0.035f, -0.037f);
        add(R.drawable.menu_premium_chatlink, 0.891f, -0.039f, 0.015f,  0.9f, -0.034f, 0.016f,  0.938f, 0.163f, 0.042f,  0.939f, 0.033f, -0.034f);
    }
}
