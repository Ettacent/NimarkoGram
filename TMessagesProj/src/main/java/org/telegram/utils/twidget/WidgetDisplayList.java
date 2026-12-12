/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.utils.twidget;

import android.graphics.RectF;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

final class WidgetDisplayList {
    static final int MAGIC = 0x4C445754;
    static final int VERSION = 1;
    static final int HAS_RECT = 1, HAS_RADII = 2, HAS_CLIP = 4;
    static final int MAX_STOPS = 4096, MAX_FILTERS = 64, MAX_PATH_OPS = 1 << 20, MAX_DASHES = 1024;
    private static final int HEADER = 20;

    private final ByteBuffer data;
    final int count;
    final boolean hasBackdrop;
    private final int end;
    private final int[] stringOffsets, stringLengths;
    private final String[] strings;

    private WidgetDisplayList(ByteBuffer data, int count, boolean hasBackdrop, int end, int[] offsets, int[] lengths) {
        this.data = data;
        this.count = count;
        this.hasBackdrop = hasBackdrop;
        this.end = end;
        this.stringOffsets = offsets;
        this.stringLengths = lengths;
        this.strings = new String[offsets.length];
    }

    static WidgetDisplayList parse(byte[] bytes, int maxCommands) {
        if (bytes == null || bytes.length < HEADER + 4 || (bytes.length & 3) != 0) throw invalid();
        ByteBuffer data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (data.getInt(0) != MAGIC || data.getInt(4) != VERSION) throw invalid();
        int count = data.getInt(8);
        int flags = data.getInt(12);
        long table = data.getInt(16) * 4L;
        if (count < 0 || count > maxCommands || table < HEADER || table + 4 > bytes.length) throw invalid();
        int at = (int) table;
        int strings = data.getInt(at);
        at += 4;
        if (strings < 0 || strings > count || strings > (bytes.length - at) / 4) throw invalid();
        int[] offsets = new int[strings], lengths = new int[strings];
        for (int i = 0; i < strings; i++) {
            if (at + 4 > bytes.length) throw invalid();
            int length = data.getInt(at);
            if (length < 0 || length > bytes.length - at - 4) throw invalid();
            offsets[i] = at + 4;
            lengths[i] = length;
            at += 4 + ((length + 3) & ~3);
        }
        if (at > bytes.length) throw invalid();
        return new WidgetDisplayList(data, count, (flags & 1) != 0, (int) table, offsets, lengths);
    }

    static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Display list");
    }

    String string(int index) {
        if (index < 0 || index >= strings.length) throw invalid();
        String text = strings[index];
        if (text == null) {
            text = new String(data.array(), stringOffsets[index], stringLengths[index], StandardCharsets.UTF_8);
            strings[index] = text;
        }
        return text;
    }

    int stringBytes(int index) {
        if (index < 0 || index >= strings.length) throw invalid();
        return stringLengths[index];
    }

    Cursor cursor() {
        return new Cursor();
    }

    final class Cursor {
        private int at = HEADER;

        int i() {
            if (at + 4 > end) throw invalid();
            int value = data.getInt(at);
            at += 4;
            return value;
        }

        float f() {
            float value = Float.intBitsToFloat(i());
            return Float.isNaN(value) || Float.isInfinite(value) ? 0 : value;
        }

        int count(int max, int words) {
            int n = i();
            if (n < 0 || n > max || (long) n * words * 4 > end - at) throw invalid();
            return n;
        }

        RectF rect(RectF out) {
            float x = f(), y = f(), w = f(), h = f();
            out.set(x, y, x + w, y + h);
            return out;
        }

        void floats(float[] out, int n) {
            for (int k = 0; k < n; k++) out[k] = f();
        }

        int ops(int n) {
            int start = at;
            long words = (n + 3L) / 4;
            if (words * 4 > end - at) throw invalid();
            at += (int) words * 4;
            return start;
        }

        int op(int start, int k) {
            return data.get(start + k) & 0xff;
        }

        void skip(int words) {
            if (words < 0 || (long) words * 4 > end - at) throw invalid();
            at += words * 4;
        }
    }
}
