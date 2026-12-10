/* Modifications Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.icons.icon_replaces;

import org.telegram.messenger.R;

final class ProfileGiftIconReplacements {
    private ProfileGiftIconReplacements() {}

    static void applySolar(BaseIconReplace pack) {
        replace(pack, R.drawable.filled_profile_member_24, R.drawable.ng_join_filled_solar);
        replace(pack, R.drawable.outline_profile_member_24, R.drawable.ng_join_outline_solar);
        replace(pack, R.drawable.gift, R.drawable.ng_gift_filled_solar);
        replace(pack, R.drawable.input_gift_s, R.drawable.ng_gift_outline_solar);
        replace(pack, R.drawable.report, R.drawable.ng_report_filled_solar);
        replace(pack, R.drawable.live_stream, R.drawable.ng_profile_stream_solar);
        replace(pack, R.drawable.menu_wear, R.drawable.ng_wear_crown_solar);
        replace(pack, R.drawable.menu_takeoff, R.drawable.ng_remove_crown_solar);
        replace(pack, R.drawable.menu_folder_add, R.drawable.ng_collection_plus_solar);
        replace(pack, R.drawable.menu_gift_add, R.drawable.ng_gift_plus_solar);
        replace(pack, R.drawable.menu_transfer, R.drawable.ng_gift_transfer_ring_solar);
    }

    static void applyLiquid(BaseIconReplace pack) {
        replace(pack, R.drawable.outline_profile_member_24, R.drawable.ng_core_outline_profile_member_24_liquid);
        replace(pack, R.drawable.input_gift_s, R.drawable.ng_gift_outline_liquid);
        replace(pack, R.drawable.msg_report, R.drawable.ng_report_outline_liquid);
        replace(pack, R.drawable.menu_folder_add, R.drawable.ng_collection_plus_liquid);
        replace(pack, R.drawable.menu_gift_add, R.drawable.ng_gift_plus_liquid);
        replace(pack, R.drawable.menu_transfer, R.drawable.ng_gift_transfer_ring_liquid);
    }

    static void applyPlumpy(BaseIconReplace pack) {
        replace(pack, R.drawable.outline_profile_member_24, R.drawable.ng_join_outline_plumpy);
        replace(pack, R.drawable.input_gift_s, R.drawable.ng_gift_outline_plumpy);
        replace(pack, R.drawable.msg_report, R.drawable.ng_report_outline_plumpy);
        replace(pack, R.drawable.menu_gift_add, R.drawable.ng_gift_plus_plumpy);
    }

    private static void replace(BaseIconReplace pack, int source, int target) {
        pack.replaces.put(source, target);
        pack.noTint.remove(source);
    }
}
