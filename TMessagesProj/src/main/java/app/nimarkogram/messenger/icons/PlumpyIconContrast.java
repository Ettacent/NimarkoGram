/* Copyright (C) 2026 Ettacent */
package app.nimarkogram.messenger.icons;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;

import org.telegram.messenger.R;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public final class PlumpyIconContrast {
    private static final Set<Integer> SINGLE_LAYER_ICONS = new HashSet<>(Arrays.asList(
            R.drawable.emoji_love_plumpy,
            R.drawable.emoji_tabs_faves_plumpy,
            R.drawable.filled_boost_plus_plumpy,
            R.drawable.filled_giveaway_premium_plumpy,
            R.drawable.filled_limit_boost_plumpy,
            R.drawable.filled_profile_message_24_plumpy,
            R.drawable.filled_star_plus_plumpy,
            R.drawable.filter_favorite_solar_plumpy,
            R.drawable.filter_love_solar_plumpy,
            R.drawable.flash_on_plumpy,
            R.drawable.heart_confetti_plumpy,
            R.drawable.ic_ab_back_plumpy,
            R.drawable.input_message_plumpy,
            R.drawable.large_boosts_plumpy,
            R.drawable.media_like_active_plumpy,
            R.drawable.media_photo_flash_on2_plumpy,
            R.drawable.menu_comments_plumpy,
            R.drawable.menu_premium_main_plumpy,
            R.drawable.menu_stream_comments_24_plumpy,
            R.drawable.menu_views_reactions_plumpy,
            R.drawable.mini_boost_badge_plumpy,
            R.drawable.mini_boost_button_plumpy,
            R.drawable.mini_boost_profile_badge2_plumpy,
            R.drawable.mini_boost_profile_badge_plumpy,
            R.drawable.mini_views_likes_plumpy,
            R.drawable.msg2_discussion_plumpy,
            R.drawable.msg_arrow_back_plumpy,
            R.drawable.msg_arrow_forward_plumpy,
            R.drawable.msg_discussion_plumpy,
            R.drawable.msg_fave_plumpy,
            R.drawable.msg_limit_chats_plumpy,
            R.drawable.msg_mini_arrow_mediabold_plumpy,
            R.drawable.msg_mini_arrow_mediathin_plumpy,
            R.drawable.msg_mini_closefriends_plumpy,
            R.drawable.msg_mini_stickerstar_plumpy,
            R.drawable.msg_msgbubble2_plumpy,
            R.drawable.msg_msgbubble3_plumpy,
            R.drawable.msg_msgbubble_plumpy,
            R.drawable.msg_photo_back_plumpy,
            R.drawable.msg_reactions2_plumpy,
            R.drawable.msg_round_load_m_plumpy,
            R.drawable.msg_settings_premium_plumpy,
            R.drawable.photo_star_fill_plumpy,
            R.drawable.search_arrow_plumpy,
            R.drawable.settings_premium_plumpy,
            R.drawable.star_plumpy,
            R.drawable.stickers_favorites_plumpy
    ));
    private static final ColorMatrixColorFilter FOREGROUND = new ColorMatrixColorFilter(new float[]{
            1, 0, 0, 0, 0,
            0, 1, 0, 0, 0,
            0, 0, 1, 0, 0,
            0, 0, 0, 255f / 89f, 0
    });

    private PlumpyIconContrast() {}

    public static Drawable prepare(Resources resources, int drawableId, Drawable drawable) {
        if (!(drawable instanceof BitmapDrawable) || !SINGLE_LAYER_ICONS.contains(drawableId)) {
            return drawable;
        }
        Bitmap source = ((BitmapDrawable) drawable).getBitmap();
        if (source == null) {
            return drawable;
        }
        if (Build.VERSION.SDK_INT >= 26 && source.getConfig() == Bitmap.Config.HARDWARE) {
            source = source.copy(Bitmap.Config.ARGB_8888, false);
            if (source == null) {
                return drawable;
            }
        }
        Bitmap result = Bitmap.createBitmap(source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
        result.setDensity(source.getDensity());
        Paint paint = new Paint();
        paint.setColorFilter(FOREGROUND);
        new Canvas(result).drawBitmap(source, 0, 0, paint);
        return new BitmapDrawable(resources, result);
    }
}
