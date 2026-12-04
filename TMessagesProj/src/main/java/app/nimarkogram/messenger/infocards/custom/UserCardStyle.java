/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

public final class UserCardStyle {
    private static final int[] TOP = {0xff28639b, 0xff126971, 0xff366b45, 0xff845116, 0xff72519b};
    private static final int[] BOTTOM = {0xff1a436f, 0xff104953, 0xff214f32, 0xff60390d, 0xff53366f};
    private UserCardStyle() {}
    public static int top(int palette) { return TOP[palette < 0 || palette >= TOP.length ? 0 : palette]; }
    public static int bottom(int palette) { return BOTTOM[palette < 0 || palette >= BOTTOM.length ? 0 : palette]; }
}
