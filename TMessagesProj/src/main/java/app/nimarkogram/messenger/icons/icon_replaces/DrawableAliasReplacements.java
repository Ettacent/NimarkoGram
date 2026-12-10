/* Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.icons.icon_replaces;

import org.telegram.messenger.R;

final class DrawableAliasReplacements {
    private DrawableAliasReplacements() {}

    static void solar(BaseIconReplace pack) {
        pack.addAlias(R.drawable.msg_qr_scan, R.drawable.profile_qr_scan_24);
        pack.addAlias(R.drawable.filled_widget_captions, R.drawable.speech_row_captions);
        pack.addAlias(R.drawable.outline_shield_plain_24, R.drawable.pill_proxy_off);
        pack.addAlias(R.drawable.outline_shield_check, R.drawable.pill_proxy);
        pack.addAlias(R.drawable.msg_stories_link, R.drawable.msg2_link2);
        pack.addAlias(R.drawable.msg_stories_stealth, R.drawable.msg_archive_hide);
        pack.addAlias(R.drawable.msg_stories_stealth2, R.drawable.msg_archive_hide);
        pack.addAlias(R.drawable.msg_actions, R.drawable.ic_ab_other);
        pack.addAlias(R.drawable.media_more, R.drawable.ic_ab_other);
        pack.addAlias(R.drawable.msg_call_earpiece, R.drawable.calls_menu_phone);
        pack.addAlias(R.drawable.msg_call_bluetooth, R.drawable.calls_bluetooth);
        pack.addAlias(R.drawable.msg_call_speaker, R.drawable.msg_unmute);
        pack.addAlias(R.drawable.filled_calls_bluetooth_s, R.drawable.calls_bluetooth);
        pack.addAlias(R.drawable.menu_videocall, R.drawable.msg_videocall);
        pack.addAlias(R.drawable.msg_limit_accounts, R.drawable.msg_folders_private);
        pack.addAlias(R.drawable.msg_media_gallery, R.drawable.msg_filled_data_photos);
        pack.addAlias(R.drawable.media_photo_flash_auto2, R.drawable.flash_auto);
        pack.addAlias(R.drawable.media_photo_flash_on2, R.drawable.flash_on);
        pack.addAlias(R.drawable.media_photo_flash_off2, R.drawable.flash_off);
        pack.addAlias(R.drawable.photo_undo2, R.drawable.photo_undo);
        pack.addAlias(R.drawable.iv_undo, R.drawable.photo_undo);
        pack.addAlias(R.drawable.media_flip, R.drawable.msg_photo_flip);
        pack.addAlias(R.drawable.media_settings, R.drawable.msg_photo_settings);
        pack.addAlias(R.drawable.iv_location, R.drawable.msg_location);
        pack.addAlias(R.drawable.msg_photo_sticker, R.drawable.msg_sticker);
        pack.addAlias(R.drawable.msg_reorder, R.drawable.list_reorder);
        pack.addAlias(R.drawable.msg_photo_back, R.drawable.ic_ab_back);
        pack.addAlias(R.drawable.msg_arrow_back, R.drawable.ic_ab_back);
        pack.addAlias(R.drawable.ic_ab_close, R.drawable.ic_close_white);
        pack.addAlias(R.drawable.msg_close, R.drawable.ic_close_white);
        pack.addAlias(R.drawable.msg_customize_s, R.drawable.msg_customize);
        pack.addAlias(R.drawable.menu_clear_recent, R.drawable.msg_clear_recent);
        pack.addAlias(R.drawable.menu_clear_cache, R.drawable.msg_clear);
        pack.addAlias(R.drawable.outline_search_1_24, R.drawable.outline_header_search);
        pack.addAlias(R.drawable.outline_saved_24, R.drawable.msg_saved);
        pack.addAlias(R.drawable.outline_groups_24, R.drawable.msg_groups);
        pack.addAlias(R.drawable.outline_poll_attach_24, R.drawable.input_attach);
        pack.addAlias(R.drawable.media_link_24, R.drawable.msg_link);
        pack.addAlias(R.drawable.tabs_link_24, R.drawable.msg_link);
        pack.addAlias(R.drawable.story_link, R.drawable.msg_link);
        pack.addAlias(R.drawable.outline_header_lock_24, R.drawable.msg_secret);
        pack.addAlias(R.drawable.menu_privacy, R.drawable.msg_secret);
        pack.addAlias(R.drawable.wallet_lock, R.drawable.msg_secret);
        pack.addAlias(R.drawable.wallet_globe, R.drawable.location_country);
        pack.addAlias(R.drawable.wallet_copy, R.drawable.msg_copy);
        pack.addAlias(R.drawable.wallet_help, R.drawable.msg_help);
        pack.addAlias(R.drawable.wallet_key, R.drawable.msg2_permissions);
        pack.addAlias(R.drawable.menu_feature_wallpaper, R.drawable.msg_background);
        pack.addAlias(R.drawable.premium_wallpaper, R.drawable.msg_background);
        pack.addAlias(R.drawable.filled_premium_bots, R.drawable.msg_bot);
        pack.addAlias(R.drawable.filled_premium_business, R.drawable.menu_shop);
        pack.addAlias(R.drawable.msg_premium_stickers, R.drawable.msg_sticker);
        pack.addAlias(R.drawable.msg_premium_translate, R.drawable.msg_translate);
        pack.addAlias(R.drawable.msg_premium_uploads, R.drawable.msg_filled_data_files);
        pack.addAlias(R.drawable.msg_premium_voice, R.drawable.input_mic);
        pack.addAlias(R.drawable.msg_premium_reactions, R.drawable.msg_reactions_filled);
        pack.addAlias(R.drawable.menu_views_reactions, R.drawable.msg_reactions);
        pack.addAlias(R.drawable.menu_views_reactions2, R.drawable.msg_reactions_filled);
        pack.addAlias(R.drawable.menu_views_reactions3, R.drawable.msg_reactions);
        pack.replaces.put(R.drawable.filled_info, R.drawable.msg_info_filled_solar);
        pack.noTint.remove(R.drawable.filled_info);
        pack.addAlias(R.drawable.ic_ab_reply, R.drawable.menu_reply);
        pack.addAlias(R.drawable.filter_channel, R.drawable.msg_channel);
        pack.addAlias(R.drawable.filter_groups, R.drawable.msg_groups);
        pack.addAlias(R.drawable.filled_location, R.drawable.bot_location);
        pack.addAlias(R.drawable.outline_attach_camera_24, R.drawable.msg_camera);
        pack.addAlias(R.drawable.filled_share, R.drawable.msg_share_filled);
        pack.addAlias(R.drawable.media_share, R.drawable.msg_share);
        pack.addAlias(R.drawable.media_download, R.drawable.msg_download);
        pack.addAlias(R.drawable.chats_undo, R.drawable.photo_undo);
        pack.addAlias(R.drawable.msg_delete_filled, R.drawable.msg_delete);
        pack.addAlias(R.drawable.menu_phone, R.drawable.profile_phone);
    }

    static void liquid(BaseIconReplace pack) {
        pack.addAlias(R.drawable.msg_qr_scan, R.drawable.scan_qr);
        pack.addAlias(R.drawable.filled_widget_captions, R.drawable.speech_row_captions);
    }

    static void plumpy(BaseIconReplace pack) {
        pack.addAlias(R.drawable.msg_qr_scan, R.drawable.profile_qr_scan_24);
        pack.addAlias(R.drawable.filled_widget_captions, R.drawable.speech_row_captions);
    }
}
