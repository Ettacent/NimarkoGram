package org.telegram.ui.Components;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.RectF;
import android.os.Build;
import android.os.SystemClock;

import org.telegram.messenger.AndroidUtilities;

import java.util.Random;

public class VideoMessageDust {

    private static final float DURATION = 1.15f;
    private static final float RELEASE_SPAN = 0.5f;
    private static final float FLIGHT = 0.62f;
    private static final int GRID = 240;
    private static final int GRID_FALLBACK = 96;

    private final Bitmap picture;
    private final RectF circle = new RectF();
    private final float tx, ty;
    private final long startMs;
    private final float speed;
    private final int count;
    private final float cell;
    private final float[] u0, v0, angle0, radius0, delay, spin, wobble;
    private final int[] color;
    private final Paint grain = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint meshPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private float[] verts, texs;
    private int[] colors;
    private final float[] gx, gy, gs, ga;
    private final boolean[] gback;

    public VideoMessageDust(Bitmap picture, RectF circle, float trashX, float trashY, Runnable onArrived) {
        this(picture, circle, trashX, trashY, onArrived, 1f);
    }

    public VideoMessageDust(Bitmap picture, RectF circle, float trashX, float trashY, Runnable onArrived, float speed) {
        this.speed = speed;
        this.picture = picture;
        this.circle.set(circle);
        this.tx = trashX;
        this.ty = trashY;
        startMs = SystemClock.uptimeMillis();
        final int grid = GRID;
        cell = 2f / grid;
        final Random rnd = new Random(7);
        final int max = grid * grid;
        final float[] tu = new float[max], tv = new float[max];
        int n = 0;
        for (int j = 0; j < grid; j++) {
            for (int i = 0; i < grid; i++) {
                final float u = (i + 0.5f) / grid * 2f - 1f, v = (j + 0.5f) / grid * 2f - 1f;
                if (u * u + v * v > 1f) continue;
                tu[n] = u;
                tv[n] = v;
                n++;
            }
        }
        count = n;
        u0 = new float[n]; v0 = new float[n]; angle0 = new float[n]; radius0 = new float[n];
        delay = new float[n]; spin = new float[n]; wobble = new float[n]; color = Build.VERSION.SDK_INT >= 29 ? null : new int[n];
        gx = new float[n]; gy = new float[n]; gs = new float[n]; ga = new float[n]; gback = new boolean[n];
        final int bw = picture.getWidth(), bh = picture.getHeight();
        for (int k = 0; k < n; k++) {
            final float u = tu[k], v = tv[k];
            u0[k] = u;
            v0[k] = v;
            angle0[k] = (float) Math.atan2(v, u);
            radius0[k] = (float) Math.min(1.0, Math.hypot(u, v));
            final float patch = (float) (Math.sin(u * 7.3 + v * 3.1) * 0.5 + Math.sin(u * 2.2 - v * 5.7) * 0.5) * 0.5f + 0.5f;
            delay[k] = RELEASE_SPAN * Math.max(0f, Math.min(1f,
                (1f - (v + 1f) / 2f) * 0.62f + (1f - radius0[k]) * 0.2f + patch * 0.14f + rnd.nextFloat() * 0.04f));
            spin[k] = 0.25f + rnd.nextFloat() * 0.35f;
            wobble[k] = rnd.nextFloat() * 6.283f;
            final int px = Math.max(0, Math.min(bw - 1, (int) ((u + 1f) / 2f * bw)));
            final int py = Math.max(0, Math.min(bh - 1, (int) ((v + 1f) / 2f * bh)));
            if (color != null) color[k] = picture.getPixel(px, py) | 0xFF000000;
        }
        meshPaint.setShader(new BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
    }

    private static float clamp01(float x) {
        return x < 0 ? 0 : x > 1 ? 1 : x;
    }

    public boolean draw(Canvas canvas) {
        final float t = (SystemClock.uptimeMillis() - startMs) / 1000f * speed;
        simulate(t);
        if (!canvas.isHardwareAccelerated() || color == null) {
            drawMesh(canvas);
        } else {
            drawRects(canvas);
        }
        return t < DURATION + 0.05f;
    }

    private void simulate(float t) {
        final float cx = circle.centerX(), cy = circle.centerY(), R = circle.width() / 2f;
        final float tip = AndroidUtilities.dp(2);
        final float side = cell * R * 1.12f;
        final float kx = tx + (cx - tx) * 0.22f, ky = cy + (ty - cy) * 0.5f;
        for (int k = 0; k < count; k++) {
            final float local = t - delay[k];
            if (local < 0f) {
                gx[k] = cx + u0[k] * R;
                gy[k] = cy + v0[k] * R;
                gs[k] = side;
                ga[k] = 1f;
                gback[k] = false;
                continue;
            }
            final float q0 = clamp01(local / FLIGHT);
            if (q0 >= 1f) {
                ga[k] = 0f;
                continue;
            }
            final float q = q0 * q0 * (1.6f - 0.6f * q0);
            final float ax = (1 - q) * (1 - q) * cx + 2 * (1 - q) * q * kx + q * q * tx;
            final float ay = (1 - q) * (1 - q) * cy + 2 * (1 - q) * q * ky + q * q * ty;
            final float funnel = R * (float) Math.pow(1f - q, 1.25f) + tip;
            final float rr = funnel * (radius0[k] + (1f - radius0[k]) * clamp01(q * 0.6f)) * (1f + 0.04f * (float) Math.sin(wobble[k] + t * 9f));
            final float theta = angle0[k] + spin[k] * 6.283f * q * q;
            final float depth = (float) Math.sin(theta);
            gx[k] = ax + (float) Math.cos(theta) * rr;
            gy[k] = ay + depth * rr * 0.86f;
            gs[k] = side * (1f - 0.45f * q);
            ga[k] = 1f - q0 * q0;
            gback[k] = q > 0.05f && depth < 0f && Math.sin(angle0[k]) >= 0f;
        }
    }

    private void drawMesh(Canvas canvas) {
        if (verts == null) {
            verts = new float[count * 12];
            texs = new float[count * 12];
            colors = new int[count * 6];
        }
        final float bw = picture.getWidth(), bh = picture.getHeight();
        int vi = 0, ci = 0;
        for (int pass = 0; pass < 2; pass++) {
            final boolean back = pass == 0;
            for (int k = 0; k < count; k++) {
                if (ga[k] <= 0.004f || gback[k] != back) continue;
                final float h = gs[k] / 2f, x = gx[k], y = gy[k];
                final float tl = (u0[k] - cell / 2f + 1f) / 2f * bw, tr = (u0[k] + cell / 2f + 1f) / 2f * bw;
                final float tt = (v0[k] - cell / 2f + 1f) / 2f * bh, tb = (v0[k] + cell / 2f + 1f) / 2f * bh;
                final int c;
                if (back) {
                    c = Color.argb((int) (255 * ga[k] * 0.85f), 158, 158, 158);
                } else {
                    c = Color.argb((int) (255 * ga[k]), 255, 255, 255);
                }
                verts[vi] = x - h; verts[vi + 1] = y - h; texs[vi] = tl; texs[vi + 1] = tt;
                verts[vi + 2] = x + h; verts[vi + 3] = y - h; texs[vi + 2] = tr; texs[vi + 3] = tt;
                verts[vi + 4] = x + h; verts[vi + 5] = y + h; texs[vi + 4] = tr; texs[vi + 5] = tb;
                verts[vi + 6] = x - h; verts[vi + 7] = y - h; texs[vi + 6] = tl; texs[vi + 7] = tt;
                verts[vi + 8] = x + h; verts[vi + 9] = y + h; texs[vi + 8] = tr; texs[vi + 9] = tb;
                verts[vi + 10] = x - h; verts[vi + 11] = y + h; texs[vi + 10] = tl; texs[vi + 11] = tb;
                vi += 12;
                for (int z = 0; z < 6; z++) colors[ci++] = c;
            }
        }
        if (vi == 0) return;
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, vi, verts, 0, texs, 0, colors, 0, null, 0, 0, meshPaint);
    }

    private void drawRects(Canvas canvas) {
        final int step = Math.max(1, GRID / GRID_FALLBACK);
        for (int pass = 0; pass < 2; pass++) {
            final boolean back = pass == 0;
            for (int k = 0; k < count; k += step) {
                if (ga[k] <= 0.004f || gback[k] != back) continue;
                final float h = gs[k] * step / 2f;
                int c = color[k];
                if (back) c = Color.rgb((int) (Color.red(c) * 0.62f), (int) (Color.green(c) * 0.62f), (int) (Color.blue(c) * 0.62f));
                grain.setColor(c);
                grain.setAlpha((int) (255 * ga[k]));
                canvas.drawRect(gx[k] - h, gy[k] - h, gx[k] + h, gy[k] + h, grain);
            }
        }
    }
}
