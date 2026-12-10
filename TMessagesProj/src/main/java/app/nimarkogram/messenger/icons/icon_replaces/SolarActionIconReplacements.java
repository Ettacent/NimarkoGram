/* Copyright (C) 2026 Ettacent */

/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.icons.icon_replaces;

import org.telegram.messenger.R;

final class SolarActionIconReplacements {
    private SolarActionIconReplacements() {}

    static void apply(BaseIconReplace pack) {
        ProfileGiftIconReplacements.applySolar(pack);
        replace(pack, R.drawable.ng_media_cancel, R.drawable.ng_media_cancel_solar);
        replace(pack, R.drawable.ng_media_stop, R.drawable.ng_media_stop_solar);
        replace(pack, R.drawable.msg_select_between_solar, R.drawable.ng_action_select_between_solar);
        replace(pack, R.drawable.filled_profile_photo, R.drawable.ng_action_profile_photo_solar);
        replace(pack, R.drawable.outline_profile_photo, R.drawable.ng_action_profile_photo_solar);
        replace(pack, R.drawable.filled_profile_photo_20, R.drawable.ng_action_profile_photo_20_solar);
        replace(pack, R.drawable.profile_qr_scan_24, R.drawable.ng_action_qr_scan_solar);
        replace(pack, R.drawable.scan_qr, R.drawable.ng_action_qr_scan_solar);
        replace(pack, R.drawable.outline_header_qr_24, R.drawable.msg_qrcode_solar);
        replace(pack, R.drawable.wallet_card_qr, R.drawable.msg_qrcode_solar);
        replace(pack, R.drawable.filled_profile_story, R.drawable.ng_action_story_add_solar);
        replace(pack, R.drawable.menu_add_stories, R.drawable.ng_action_story_add_solar);
        replace(pack, R.drawable.outline_profile_story, R.drawable.ng_action_story_add_72_solar);
        replace(pack, R.drawable.menu_premium_effects, R.drawable.ng_action_message_effects_solar);
        replace(pack, R.drawable.menu_premium_tools, R.drawable.ng_action_chat_tools_solar);
        replace(pack, R.drawable.msg_plugins, R.drawable.ng_action_plugins_solar);

        replace(pack, R.drawable.header_qr_24, R.drawable.msg_qrcode_solar);
        replace(pack, R.drawable.call, R.drawable.profile_phone_solar);
        replace(pack, R.drawable.msg_input_gift, R.drawable.msg_gift_premium_solar);
        replace(pack, R.drawable.filled_gift_simple, R.drawable.msg_gift_premium_solar);
        replace(pack, R.drawable.menu_hide_gift, R.drawable.ng_animated_msg_archive_hide_solar);

        replace(pack, R.drawable.filled_profile_message_24, R.drawable.ng_profile_message_filled_solar);
        replace(pack, R.drawable.outline_profile_message_24, R.drawable.msg_discussion_solar);
        replace(pack, R.drawable.filled_profile_call_24, R.drawable.profile_phone_solar);
        replace(pack, R.drawable.outline_profile_call_24, R.drawable.msg_calls_solar);
        replace(pack, R.drawable.filled_profile_video_24, R.drawable.profile_video_solar);
        replace(pack, R.drawable.outline_profile_video_24, R.drawable.msg_videocall_solar);
        replace(pack, R.drawable.filled_profile_edit_24, R.drawable.ng_profile_edit_filled_solar);
        replace(pack, R.drawable.outline_profile_edit_24, R.drawable.msg_edit_solar);
        replace(pack, R.drawable.filled_profile_mute_24, R.drawable.ng_profile_bell_filled_solar);
        replace(pack, R.drawable.outline_profile_mute_24, R.drawable.msg_notifications_solar);
        replace(pack, R.drawable.filled_profile_unmute_24, R.drawable.msg_folders_muted_solar);
        replace(pack, R.drawable.outline_profile_unmute_24, R.drawable.msg_bell_mute_solar);
        replace(pack, R.drawable.filled_profile_stop_24, R.drawable.msg_filled_blocked_solar);
        replace(pack, R.drawable.outline_profile_stop_24, R.drawable.msg_remove_solar);
        replace(pack, R.drawable.action_share, R.drawable.msg_share_filled_solar);
        replace(pack, R.drawable.leave, R.drawable.msg_leave_solar);

        replace(pack, R.drawable.filled_bot_approve_24, R.drawable.msg_select_solar);
        replace(pack, R.drawable.filled_bot_decline_24, R.drawable.msg_cancel_solar);
        replace(pack, R.drawable.filled_bot_suggest_24, R.drawable.msg_edit_solar);
        replace(pack, R.drawable.menu_copy_s, R.drawable.msg_copy_solar);
        replace(pack, R.drawable.msg_inputarrow, R.drawable.ng_input_chevron_solar);
        replace(pack, R.drawable.bot_card, R.drawable.ng_bot_payment_card_solar);
        replace(pack, R.drawable.bot_invite, R.drawable.ng_bot_invite_solar);
        replace(pack, R.drawable.bot_lines, R.drawable.ng_bot_inline_solar);
        replace(pack, R.drawable.bot_link, R.drawable.ng_bot_external_link_solar);
        replace(pack, R.drawable.permission_locked, R.drawable.ng_permission_lock_solar);
    }

    private static void replace(BaseIconReplace pack, int source, int target) {
        pack.replaces.put(source, target);
        pack.noTint.remove(source);
    }
}
