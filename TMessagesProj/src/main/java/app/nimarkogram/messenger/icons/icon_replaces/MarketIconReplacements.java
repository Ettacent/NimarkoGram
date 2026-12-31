/* Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.icons.icon_replaces;

import org.telegram.messenger.R;

final class MarketIconReplacements {
    private MarketIconReplacements() {}

    static void apply(BaseIconReplace pack) {
        if (pack instanceof SolarIconReplace) {
            pack.replaces.put(R.drawable.ai_model_add, R.drawable.ng_ai_model_add_solar);
            pack.replaces.put(R.drawable.filled_user_transfer, R.drawable.ng_filled_user_transfer_solar);
            pack.replaces.put(R.drawable.filled_wallet, R.drawable.ng_filled_wallet_solar);
            pack.replaces.put(R.drawable.settings_dollar_circle, R.drawable.ng_settings_dollar_circle_solar);
            pack.replaces.put(R.drawable.market_menu_stars, R.drawable.ng_market_menu_stars_solar);
            pack.replaces.put(R.drawable.market_pill_star, R.drawable.ng_market_pill_star_solar);
            pack.replaces.put(R.drawable.market_pill_gram, R.drawable.ng_market_pill_gram_solar);
            pack.replaces.put(R.drawable.mini_gram_14_color, R.drawable.ng_mini_gram_14_color_solar);
            pack.replaces.put(R.drawable.filled_gift_transfer, R.drawable.ng_gift_transfer_solar);
            pack.replaces.put(R.drawable.filled_gift_sell_on, R.drawable.ng_gift_sell_solar);
            pack.replaces.put(R.drawable.mini_gift_sorting_date, R.drawable.ng_sort_date_solar);
            pack.replaces.put(R.drawable.mini_gift_sorting_num, R.drawable.ng_sort_num_solar);
            pack.replaces.put(R.drawable.mini_gift_sorting_price, R.drawable.ng_sort_price_solar);
            pack.replaces.put(R.drawable.gift_unpack, R.drawable.ng_gift_unpack_solar);
            pack.replaces.put(R.drawable.msg_mention, R.drawable.ng_mention_solar);
            pack.replaces.put(R.drawable.floating_check, R.drawable.ng_navigation_done_solar);
            pack.replaces.put(R.drawable.msg_text_check, R.drawable.ng_navigation_done_solar);
            pack.replaces.put(R.drawable.checkbig, R.drawable.ng_agent_check_solar);
            pack.replaces.put(R.drawable.msg_arrowright, R.drawable.ng_arrowright_solar);
            pack.replaces.put(R.drawable.filled_forward, R.drawable.ng_compact_forward_solar);
            pack.replaces.put(R.drawable.stream_flip, R.drawable.ng_stream_flip_solar);
        } else if (pack instanceof LiquidGlassFullReplace) {
            pack.replaces.put(R.drawable.ai_model_add, R.drawable.ng_ai_model_add_liquid);
            pack.replaces.put(R.drawable.filled_user_transfer, R.drawable.ng_filled_user_transfer_liquid);
            pack.replaces.put(R.drawable.filled_wallet, R.drawable.ng_filled_wallet_liquid);
            pack.replaces.put(R.drawable.settings_dollar_circle, R.drawable.ng_settings_dollar_circle_liquid);
            pack.replaces.put(R.drawable.market_menu_stars, R.drawable.ng_market_menu_stars_liquid);
            pack.replaces.put(R.drawable.market_pill_star, R.drawable.ng_market_pill_star_liquid);
            pack.replaces.put(R.drawable.market_pill_gram, R.drawable.ng_market_pill_gram_liquid);
            pack.replaces.put(R.drawable.mini_gram_14_color, R.drawable.ng_mini_gram_14_color_liquid);
        } else if (pack instanceof PlumpyFullReplace) {
            pack.replaces.put(R.drawable.ai_model_add, R.drawable.ng_ai_model_add_plumpy);
            pack.replaces.put(R.drawable.filled_user_transfer, R.drawable.ng_filled_user_transfer_plumpy);
            pack.replaces.put(R.drawable.filled_wallet, R.drawable.ng_filled_wallet_plumpy);
            pack.replaces.put(R.drawable.settings_dollar_circle, R.drawable.ng_settings_dollar_circle_plumpy);
            pack.replaces.put(R.drawable.market_menu_stars, R.drawable.ng_market_menu_stars_plumpy);
            pack.replaces.put(R.drawable.market_pill_star, R.drawable.ng_market_pill_star_plumpy);
            pack.replaces.put(R.drawable.market_pill_gram, R.drawable.ng_market_pill_gram_plumpy);
            pack.replaces.put(R.drawable.mini_gram_14_color, R.drawable.ng_mini_gram_14_color_plumpy);
        }
    }
}
