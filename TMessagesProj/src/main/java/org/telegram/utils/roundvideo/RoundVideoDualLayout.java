package org.telegram.utils.roundvideo;

public final class RoundVideoDualLayout {

    public static final float PIP_RADIUS = 0.18f;
    public static final float PIP_DISTANCE = 0.44f;
    public static final float PIP_HIDDEN_RADIUS = 0.02f;
    public static final float PIP_HIDDEN_DISTANCE = 0.30f;

    public static final int TOP_RIGHT = 0;
    public static final int BOTTOM_RIGHT = 1;
    public static final int BOTTOM_LEFT = 2;
    public static final int TOP_LEFT = 3;

    public static final long SWAP_DURATION_MS = 460;

    public static final float SHADOW_SCALE = 1.10f;
    public static final float SHADOW_DROP = 0.06f;
    public static final float SHADOW_ALPHA = 0.24f;
    public static final float RIM_ALPHA = 0.17f;

    private static final float ARC_SWING_MAX = 0.18f;
    private static final float ARC_SIZE_POWER = 2.5f;
    private static final float LAYER_FADE_FROM = 0.36f;
    private static final float LAYER_FADE_TO = 0.64f;

    private RoundVideoDualLayout() {
    }

    public static float cornerX(int corner, float distance) {
        final float s = corner == TOP_RIGHT || corner == BOTTOM_RIGHT ? 1f : -1f;
        return 0.5f + s * distance * 0.70710677f;
    }

    public static float cornerY(int corner, float distance) {
        final float s = corner == BOTTOM_RIGHT || corner == BOTTOM_LEFT ? 1f : -1f;
        return 0.5f + s * distance * 0.70710677f;
    }

    public static int corner(boolean left, boolean bottom) {
        return left ? (bottom ? BOTTOM_LEFT : TOP_LEFT) : (bottom ? BOTTOM_RIGHT : TOP_RIGHT);
    }

    public static boolean isLeft(int corner) {
        return corner == BOTTOM_LEFT || corner == TOP_LEFT;
    }

    public static boolean isBottom(int corner) {
        return corner == BOTTOM_RIGHT || corner == BOTTOM_LEFT;
    }

    public static void window(float x, float y, float out, float[] result) {
        final float hidden = PIP_HIDDEN_DISTANCE / PIP_DISTANCE;
        final float hx = 0.5f + (x - 0.5f) * hidden, hy = 0.5f + (y - 0.5f) * hidden;
        result[0] = hx + (x - hx) * out;
        result[1] = hy + (y - hy) * out;
        result[2] = PIP_HIDDEN_RADIUS + (PIP_RADIUS - PIP_HIDDEN_RADIUS) * out;
    }

    public static float swapEase(float s) {
        return RoundVideoTimeline.cubicBezier(s, 0.3f, 0f, 0.2f, 1f);
    }

    public static void swap(float k, float pipX, float pipY, float pipRadius, float[] grower, float[] shrinker) {
        final float ux0 = pipX - 0.5f, uy0 = pipY - 0.5f, dist = (float) Math.hypot(ux0, uy0);
        final float ux = dist > 1e-4f ? ux0 / dist : 0.70710677f, uy = dist > 1e-4f ? uy0 / dist : -0.70710677f;
        final float sx = pipX >= 0.5f ? 1f : -1f, sy = pipY < 0.5f ? 1f : -1f;
        final float flip = -uy * sx + ux * sy >= 0f ? 1f : -1f;
        final float nx = -uy * flip, ny = ux * flip;
        final float pipScale = pipRadius / 0.5f;
        final float swing = Math.max(0.04f, Math.min(ARC_SWING_MAX, 0.42f * dist));
        final float n = (float) Math.pow(k, ARC_SIZE_POWER), m = (float) Math.pow(1f - k, ARC_SIZE_POWER);
        final float wall = (float) Math.pow(Math.sin(Math.PI * k), 2);
        final float side = (pipY - 0.5f) * nx - (pipX - 0.5f) * ny >= 0f ? 1f : -1f;
        arc(pipX, pipY, 0.5f, 0.5f, swing * side, k, (pipScale + (1f - pipScale) * n) / 2f, wall, grower);
        arc(0.5f, 0.5f, pipX, pipY, swing * side, k, (1f - (1f - pipScale) * (1f - m)) / 2f, wall, shrinker);
    }

    public static float swapLayerFade(float k) {
        final float c = Math.max(0f, Math.min(1f, (k - LAYER_FADE_FROM) / (LAYER_FADE_TO - LAYER_FADE_FROM)));
        return c * c * (3f - 2f * c);
    }

    private static void arc(float fx, float fy, float tx, float ty, float sagitta, float p, float r, float wall, float[] out) {
        final float dx = tx - fx, dy = ty - fy, chord = (float) Math.hypot(dx, dy), h = Math.abs(sagitta);
        float x = fx + dx * p, y = fy + dy * p;
        if (chord > 1e-4f && h > 1e-4f) {
            final float radius = (chord * chord / 4f + h * h) / (2f * h);
            final float sg = sagitta > 0f ? 1f : -1f, lx = -dy / chord * sg, ly = dx / chord * sg;
            final float ox = (fx + tx) / 2f - lx * (radius - h), oy = (fy + ty) / 2f - ly * (radius - h);
            final float a0 = (float) Math.atan2(fy - oy, fx - ox);
            float d = (float) Math.atan2(ty - oy, tx - ox) - a0;
            if (d > Math.PI) {
                d -= 2f * (float) Math.PI;
            }
            if (d < -Math.PI) {
                d += 2f * (float) Math.PI;
            }
            final float a = a0 + d * p;
            x = ox + radius * (float) Math.cos(a);
            y = oy + radius * (float) Math.sin(a);
        }
        out[0] = x + (softClamp(x, r * SHADOW_SCALE, 1f - r * SHADOW_SCALE) - x) * wall;
        out[1] = y + (softClamp(y, r * 1.04f, 1f - r * 1.16f) - y) * wall;
        out[2] = r;
    }

    private static float softClamp(float v, float lo, float hi) {
        if (hi < lo) {
            return (lo + hi) / 2f;
        }
        final float m = 0.06f;
        if (hi - lo < 2f * m) {
            return Math.max(lo, Math.min(hi, v));
        }
        if (v > hi - m) {
            return hi - m + m * (float) Math.tanh((v - (hi - m)) / m);
        }
        if (v < lo + m) {
            return lo + m - m * (float) Math.tanh(((lo + m) - v) / m);
        }
        return v;
    }
}
