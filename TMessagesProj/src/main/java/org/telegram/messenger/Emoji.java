/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.Spannable;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.DynamicDrawableSpan;
import android.text.style.ImageSpan;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AnimatedEmojiSpan;
import org.telegram.ui.Components.ColoredImageSpan;

import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Objects;

public class Emoji {

    private final static HashMap<CharSequence, DrawableInfo> rects = new HashMap<>();
    public static int drawImgSize;
    public static int bigImgSize;
    private static boolean inited = false;
    public static Paint placeholderPaint;
    private final static int[] emojiCounts = new int[]{
        EmojiData.data[0].length,
        EmojiData.data[1].length,
        EmojiData.data[2].length,
        EmojiData.data[3].length,
        EmojiData.data[4].length,
        EmojiData.data[5].length,
        EmojiData.data[6].length,
        EmojiData.data[7].length
    };
    private static Bitmap[][] emojiBmp = new Bitmap[8][];
    private static boolean[][] loadingEmoji = new boolean[8][];

    public static final Object RECENT_CHANGED = new Object();
    public final static HashMap<String, Integer> emojiUseHistory = new java.util.LinkedHashMap<>();
    public final static ArrayList<String> recentEmoji = new ArrayList<>();
    public final static HashMap<String, String> emojiColor = new HashMap<>();
    private static boolean recentEmojiLoaded;
    public final static Runnable invalidateUiRunnable = () -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.emojiLoaded);
    public static float emojiDrawingYOffset;
    public static boolean emojiDrawingUseAlpha = true;
    private static final ThreadLocal<View> drawingView = new ThreadLocal<>();
    public static View setDrawingView(View view) {
        View previous = drawingView.get();
        if (view == null) drawingView.remove(); else drawingView.set(view);
        return previous;
    }

    private final static String[] DEFAULT_RECENT = new String[]{
        "\uD83D\uDE02", "\uD83D\uDE18", "\u2764", "\uD83D\uDE0D", "\uD83D\uDE0A", "\uD83D\uDE01",
        "\uD83D\uDC4D", "\u263A", "\uD83D\uDE14", "\uD83D\uDE04", "\uD83D\uDE2D", "\uD83D\uDC8B",
        "\uD83D\uDE12", "\uD83D\uDE33", "\uD83D\uDE1C", "\uD83D\uDE48", "\uD83D\uDE09", "\uD83D\uDE03",
        "\uD83D\uDE22", "\uD83D\uDE1D", "\uD83D\uDE31", "\uD83D\uDE21", "\uD83D\uDE0F", "\uD83D\uDE1E",
        "\uD83D\uDE05", "\uD83D\uDE1A", "\uD83D\uDE4A", "\uD83D\uDE0C", "\uD83D\uDE00", "\uD83D\uDE0B",
        "\uD83D\uDE06", "\uD83D\uDC4C", "\uD83D\uDE10", "\uD83D\uDE15"
    };

    private final static int MAX_RECENT_EMOJI_COUNT = 48;

    static {
        drawImgSize = AndroidUtilities.dp(20);
        bigImgSize = AndroidUtilities.dp(AndroidUtilities.isTablet() ? 40 : 34);
        for (int a = 0; a < emojiBmp.length; a++) {
            emojiBmp[a] = new Bitmap[emojiCounts[a]];
            loadingEmoji[a] = new boolean[emojiCounts[a]];
        }

        for (int j = 0; j < EmojiData.data.length; j++) {
            int position;
            for (int i = 0; i < EmojiData.data[j].length; i++) {
                rects.put(EmojiData.data[j][i], new DrawableInfo((byte) j, (short) i, i));
            }
        }
        placeholderPaint = new Paint();
        placeholderPaint.setColor(0x00000000);
    }

    public static void preloadEmoji(CharSequence code) {
        final DrawableInfo info = getDrawableInfo(code);
        if (info != null) {
            loadEmoji(info.page, info.page2);
        }
    }

    public static Bitmap renderEmojiToBitmapSync(CharSequence code, int sizePx) {
        try {
            DrawableInfo info = getDrawableInfo(code);
            if (info == null) {
                return null;
            }
            final byte page = info.page;
            final short page2 = info.page2;
            if (emojiBmp[page][page2] == null) {
                Bitmap bitmap = loadEmojiBitmap(page, page2);
                if (bitmap == null) {
                    return null;
                }
                emojiBmp[page][page2] = bitmap;
            }
            EmojiDrawable ed = getEmojiDrawable(code);
            if (ed == null) {
                return null;
            }
            ed.setBounds(0, 0, sizePx, sizePx);
            Bitmap out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            ed.draw(new Canvas(out));
            return out;
        } catch (Throwable t) {
            return null;
        }
    }
    private static Bitmap loadEmojiBitmap(byte page, short page2) {
        return EmojiPack.getInstance().getEmoji(page, page2);
    }

    private static void loadEmoji(final byte page, final short page2) {
        if (emojiBmp[page][page2] == null) {
            if (loadingEmoji[page][page2]) {
                return;
            }
            loadingEmoji[page][page2] = true;
            Utilities.globalQueue.postRunnable(() -> {
                Bitmap bitmap = null;
                try {
                    bitmap = loadEmojiBitmap(page, page2);
                } catch (Exception e) {
                    FileLog.e(e);
                }
                if (bitmap != null) {
                    emojiBmp[page][page2] = bitmap;
                    AndroidUtilities.cancelRunOnUIThread(invalidateUiRunnable);
                    AndroidUtilities.runOnUIThread(invalidateUiRunnable);
                }
                loadingEmoji[page][page2] = false;
            });
        }
    }


    public static Bitmap loadBitmap(String path) {
        try {
            int imageResize;
            if (AndroidUtilities.density <= 1.0f) {
                imageResize = 2;
            } else {
                imageResize = 1;
            }

            Bitmap bitmap = null;
            try {
                InputStream is = ApplicationLoader.applicationContext.getAssets().open(path);
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inJustDecodeBounds = false;
                opts.inSampleSize = imageResize;
                bitmap = BitmapFactory.decodeStream(is, null, opts);
                is.close();
            } catch (Throwable e) {
                FileLog.e(e);
            }
            return bitmap;
        } catch (Throwable x) {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.e("Error loading emoji", x);
            }
        }
        return null;
    }

    public static void invalidateAll(View view) {
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            for (int i = 0; i < g.getChildCount(); i++) {
                invalidateAll(g.getChildAt(i));
            }
        } else if (view instanceof TextView) {
            view.invalidate();
        }
    }

    public static String fixEmoji(String emoji) {
        char ch;
        int length = emoji.length();
        for (int a = 0; a < length; a++) {
            ch = emoji.charAt(a);
            if (ch >= 0xD83C && ch <= 0xD83E) {
                if (ch == 0xD83C && a < length - 1) {
                    ch = emoji.charAt(a + 1);
                    if (ch == 0xDE2F || ch == 0xDC04 || ch == 0xDE1A || ch == 0xDD7F) {
                        emoji = emoji.substring(0, a + 2) + "\uFE0F" + emoji.substring(a + 2);
                        length++;
                        a += 2;
                    } else {
                        a++;
                    }
                } else {
                    a++;
                }
            } else if (ch == 0x20E3) {
                return emoji;
            } else if (ch >= 0x203C && ch <= 0x3299) {
                if (EmojiData.emojiToFE0FMap.containsKey(ch)) {
                    emoji = emoji.substring(0, a + 1) + "\uFE0F" + emoji.substring(a + 1);
                    length++;
                    a++;
                }
            }
        }
        return emoji;
    }

    public static EmojiDrawable getEmojiDrawable(CharSequence code) {
        DrawableInfo info = getDrawableInfo(code);
        if (info == null) {
            if (code != null) {
                CompoundEmoji.CompoundEmojiDrawable compoundEmojiDrawable = CompoundEmoji.getCompoundEmojiDrawable(code.toString());
                if (compoundEmojiDrawable != null) {
                    compoundEmojiDrawable.setBounds(0, 0, drawImgSize, drawImgSize);
                    return compoundEmojiDrawable;
                }
            }
            return null;
        }
        EmojiDrawable ed = new SimpleEmojiDrawable(info, endsWithRightArrow(code));
        ed.setBounds(0, 0, drawImgSize, drawImgSize);
        return ed;
    }

    public static boolean endsWithRightArrow(CharSequence code) {
        return code != null && code.length() > 2 &&
            code.charAt(code.length() - 2) == '‍' &&
            code.charAt(code.length() - 1) == '➡';
    }

    private static DrawableInfo getDrawableInfo(CharSequence code) {
        if (endsWithRightArrow(code)) {
            code = code.subSequence(0, code.length() - 2);
        }
        DrawableInfo info = rects.get(code);
        if (info == null) {
            CharSequence newCode = EmojiData.emojiAliasMap.get(code);
            if (newCode != null) {
                info = Emoji.rects.get(newCode);
            }
        }
        return info;
    }

    public static boolean isValidEmoji(CharSequence code) {
        if (TextUtils.isEmpty(code)) {
            return false;
        }
        DrawableInfo info = rects.get(code);
        if (info == null) {
            CharSequence newCode = EmojiData.emojiAliasMap.get(code);
            if (newCode != null) {
                info = Emoji.rects.get(newCode);
            }
        }
        return info != null;
    }

    public static Drawable getEmojiBigDrawable(String code) {
        EmojiDrawable ed = null;
        CompoundEmoji.CompoundEmojiDrawable compoundEmojiDrawable = CompoundEmoji.getCompoundEmojiDrawable(code);
        if (compoundEmojiDrawable != null) {
            compoundEmojiDrawable.setBounds(0, 0, drawImgSize, drawImgSize);
            ed = compoundEmojiDrawable;
        }
        if (ed == null) {
            ed = getEmojiDrawable(code);
        }
        if (ed == null) {
            CharSequence newCode = EmojiData.emojiAliasMap.get(code);
            if (newCode != null) {
                ed = Emoji.getEmojiDrawable(newCode);
            }
        }
        if (ed == null) {
            return null;
        }
        ed.setBounds(0, 0, bigImgSize, bigImgSize);
        ed.fullSize = true;
        return ed;
    }

    public static abstract class EmojiDrawable extends Drawable {
        public boolean fullSize = false;
        int placeholderColor = 0x10000000;

        public boolean isLoaded() {
            return false;
        }
        public void preload() {}
    }

    public static class SimpleEmojiDrawable extends EmojiDrawable {
        private DrawableInfo info;
        private static Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private static Paint textPaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
        private static Rect rect = new Rect();
        private boolean invert;
        private boolean drewLoadingPlaceholder;
        private long loadedFadeStart = -1;

        private WeakReference<View> systemEmojiOwner;
        private final Runnable systemEmojiReady = () -> {
            invalidateSelf();
            View owner = systemEmojiOwner == null ? null : systemEmojiOwner.get();
            systemEmojiOwner = null;
            if (owner != null) {
                owner.invalidate();
            }
        };
        public SimpleEmojiDrawable(DrawableInfo i, boolean invert) {
            info = i;
            this.invert = invert;
        }

        public DrawableInfo getDrawableInfo() {
            return info;
        }

        public Rect getDrawRect() {
            Rect original = getBounds();
            int cX = original.centerX(), cY = original.centerY();
            rect.left = cX - (fullSize ? bigImgSize : drawImgSize) / 2;
            rect.right = cX + (fullSize ? bigImgSize : drawImgSize) / 2;
            rect.top = cY - (fullSize ? bigImgSize : drawImgSize) / 2;
            rect.bottom = cY + (fullSize ? bigImgSize : drawImgSize) / 2;
            return rect;
        }

        @Override
        public void draw(Canvas canvas) {
            if (!isLoaded()) {
                if (drawingView.get() != null) drewLoadingPlaceholder = true;
                loadEmoji(info.page, info.page2);
                placeholderPaint.setColor(placeholderColor);
                Rect bounds = getBounds();
                canvas.drawCircle(bounds.centerX(), bounds.centerY(), bounds.width() * .4f, placeholderPaint);
                return;
            }
            View fadeOwner = drawingView.get();
            float loadAlpha = 1f;
            if (drewLoadingPlaceholder && fadeOwner != null) {
                long now = android.os.SystemClock.uptimeMillis();
                if (loadedFadeStart < 0) loadedFadeStart = now;
                float progress = Math.min(1f, Math.max(0f, (now - loadedFadeStart) / 180f));
                loadAlpha = progress * progress * (3f - 2f * progress);
                if (progress < 1f) {
                    placeholderPaint.setColor(placeholderColor);
                    placeholderPaint.setAlpha(Math.round(android.graphics.Color.alpha(placeholderColor) * (1f - loadAlpha)));
                    Rect placeholder = getBounds();
                    canvas.drawCircle(placeholder.centerX(), placeholder.centerY(), placeholder.width() * .4f, placeholderPaint);
                    fadeOwner.postInvalidateOnAnimation();
                } else {
                    drewLoadingPlaceholder = false;
                }
            }

            Rect b;
            if (fullSize) {
                b = getDrawRect();
            } else {
                b = getBounds();
            }

            if (app.nimarkogram.messenger.AppConfig.systemEmoji) {
                String emoji = fixEmoji(EmojiData.data[info.page][info.emojiIndex]);
                if (fadeOwner != null && (systemEmojiOwner == null || systemEmojiOwner.get() != fadeOwner)) {
                    systemEmojiOwner = new WeakReference<>(fadeOwner);
                }
                textPaint.setTypeface(app.nimarkogram.messenger.utils.ui.FontHelper.getSystemEmojiTypeface(systemEmojiReady));
                textPaint.setTextSize(b.height() * 0.8f);
                int previousAlpha = textPaint.getAlpha();
                textPaint.setAlpha(Math.round(previousAlpha * loadAlpha));
                canvas.drawText(emoji, 0, emoji.length(), b.left, b.bottom - b.height() * 0.225f, textPaint);
                textPaint.setAlpha(previousAlpha);
                return;
            }

            if (!canvas.quickReject(b.left, b.top, b.right, b.bottom, Canvas.EdgeType.AA)) {
                if (invert) {
                    canvas.save();
                    canvas.scale(-1, 1, b.centerX(), b.centerY());
                }
                int previousAlpha = paint.getAlpha();
                paint.setAlpha(Math.round(previousAlpha * loadAlpha));
                canvas.drawBitmap(emojiBmp[info.page][info.page2], null, b, paint);
                paint.setAlpha(previousAlpha);
                if (invert) {
                    canvas.restore();
                }
            }
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSPARENT;
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {

        }

        @Override
        public boolean isLoaded() {
            return emojiBmp[info.page][info.page2] != null;
        }

        @Override
        public void preload() {
            if (!isLoaded()) {
                loadEmoji(info.page, info.page2);
            }
        }
    }

    private static class DrawableInfo {
        public byte page;
        public short page2;
        public int emojiIndex;

        public DrawableInfo(byte p, short p2, int index) {
            page = p;
            page2 = p2;
            emojiIndex = index;
        }
    }

    public static int textBoundary(CharSequence text, android.icu.text.BreakIterator boundaries, int end) {
        if (end <= 0) return 0;
        if (end >= text.length()) return text.length();
        int at = boundaries.isBoundary(end) ? end : boundaries.preceding(end);
        while (at > 0) {
            int after = Character.codePointAt(text, at);
            int before = Character.codePointBefore(text, at);
            if (before != 0x200D && after != 0x200D && after != 0xFE0F && after != 0xFE0E
                    && after != 0x20E3 && (after < 0x1F3FB || after > 0x1F3FF)
                    && (after < 0xE0020 || after > 0xE007F)) break;
            at = boundaries.preceding(at);
        }
        return Math.max(0, at);
    }

    public static int textChunkEnd(CharSequence text, android.icu.text.BreakIterator boundaries, int start, int end) {
        int at = textBoundary(text, boundaries, end);
        if (at > start) return at;
        if (end > start && end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))
                && Character.isLowSurrogate(text.charAt(end))) {
            return end == start + 1 ? end + 1 : end - 1;
        }
        return end;
    }

    public static class EmojiSpanRange {
        public EmojiSpanRange(int start, int end, CharSequence code) {
            this.start = start;
            this.end = end;
            this.code = code;
        }
        public int start;
        public int end;
        public CharSequence code;
    }

    public static boolean fullyConsistsOfEmojis(CharSequence cs) {
        int[] emojiOnly = new int[1];
        parseEmojis(cs, emojiOnly);
        return emojiOnly[0] > 0;
    }

    public static ArrayList<EmojiSpanRange> parseEmojis(CharSequence cs) {
        return parseEmojis(cs, null);
    }

    public static ArrayList<EmojiSpanRange> parseEmojis(CharSequence cs, int[] emojiOnly) {
        ArrayList<EmojiSpanRange> emojis = new ArrayList<>();
        if (cs == null || cs.length() <= 0) {
            return emojis;
        }
        long buf = 0;
        char c;
        int startIndex = -1;
        int startLength = 0;
        int previousGoodIndex = 0;
        StringBuilder emojiCode = new StringBuilder(16);
        final int length = cs.length();
        boolean doneEmoji = false;
        boolean notOnlyEmoji;
        boolean resetStartIndex = false;

        try {
            for (int i = 0; i < length; i++) {
                c = cs.charAt(i);
                notOnlyEmoji = false;
                if (c >= 0xD83C && c <= 0xD83E || (buf != 0 && (buf & 0xFFFFFFFF00000000L) == 0 && (buf & 0xFFFF) == 0xD83C && (c >= 0xDDE6 && c <= 0xDDFF))) {
                    if (startIndex == -1) {
                        startIndex = i;
                    } else if (resetStartIndex) {
                        startIndex = i;
                        startLength = 0;
                        resetStartIndex = false;
                    }
                    emojiCode.append(c);
                    startLength++;
                    buf <<= 16;
                    buf |= c;
                } else if (emojiCode.length() > 0 && (c == 0x2640 || c == 0x2642 || c == 0x2695) || buf > 0 && (c & 0xF000) == 0xD000) {
                    emojiCode.append(c);
                    startLength++;
                    buf = 0;
                    doneEmoji = true;
                } else if (c == 0x20E3) {
                    if (i > 0) {
                        char c2 = cs.charAt(previousGoodIndex);
                        if ((c2 >= '0' && c2 <= '9') || c2 == '#' || c2 == '*') {
                            startIndex = previousGoodIndex;
                            startLength = i - previousGoodIndex + 1;
                            emojiCode.append(c2);
                            emojiCode.append(c);
                            doneEmoji = true;
                            resetStartIndex = false;
                        }
                    }
                } else if ((c == 0x00A9 || c == 0x00AE || c >= 0x203C && c <= 0x3299) && EmojiData.dataCharsMap.containsKey(c)) {
                    if (startIndex == -1) {
                        startIndex = i;
                    } else if (resetStartIndex) {
                        startIndex = i;
                        startLength = 0;
                        resetStartIndex = false;
                    }
                    startLength++;
                    emojiCode.append(c);
                    doneEmoji = true;
                } else if (startIndex != -1) {
                    emojiCode.setLength(0);
                    startIndex = -1;
                    startLength = 0;
                    doneEmoji = false;
                    resetStartIndex = false;
                } else if (c != 0xfe0f && c != '\n' && c != ' ' && c != '\t') {
                    notOnlyEmoji = true;
                }
                if (doneEmoji && i + 2 < length) {
                    char next = cs.charAt(i + 1);
                    if (next == 0xD83C) {
                        next = cs.charAt(i + 2);
                        if (next >= 0xDFFB && next <= 0xDFFF) {
                            emojiCode.append(cs.subSequence(i + 1, i + 3));
                            startLength += 2;
                            i += 2;
                        }
                    } else if (emojiCode.length() >= 2 && emojiCode.charAt(0) == 0xD83C && emojiCode.charAt(1) == 0xDFF4 && next == 0xDB40) {
                        i++;
                        while (true) {
                            if (i < cs.length()) {
                                emojiCode.append(cs.charAt(i));
                            }
                            if (i + 1 < cs.length()) {
                                emojiCode.append(cs.charAt(i + 1));
                            }
                            startLength += 2;
                            i += 2;
                            if (i >= cs.length() || cs.charAt(i) != 0xDB40) {
                                i--;
                                break;
                            }
                        }
                    }
                }
                previousGoodIndex = i;
                char prevCh = c;
                for (int a = 0; a < 3; a++) {
                    if (i + 1 < length) {
                        c = cs.charAt(i + 1);
                        if (a == 1) {
                            if (c == 0x200D && emojiCode.length() > 0) {
                                notOnlyEmoji = false;
                                emojiCode.append(c);
                                i++;
                                startLength++;
                                doneEmoji = false;
                            }
                        } else if (prevCh == '*' || prevCh == '#' || prevCh >= '0' && prevCh <= '9') {
                            if (c >= 0xFE00 && c <= 0xFE0F) {
                                startIndex = previousGoodIndex;
                                resetStartIndex = true;
                                i++;
                                startLength++;
                                if (!doneEmoji) {
                                    doneEmoji = i + 1 >= length;
                                }
                            }
                        } else if (startIndex != -1) {
                            if (c >= 0xFE00 && c <= 0xFE0F) {
                                i++;
                                startLength++;
                                if (!doneEmoji) {
                                    doneEmoji = i + 1 >= length;
                                }
                            }
                        }
                    }
                }
                if (notOnlyEmoji && emojiOnly != null) {
                    emojiOnly[0] = 0;
                    emojiOnly = null;
                }
                if (doneEmoji && i + 2 < length && cs.charAt(i + 1) == 0xD83C) {
                    char next = cs.charAt(i + 2);
                    if (next >= 0xDFFB && next <= 0xDFFF) {
                        emojiCode.append(cs.subSequence(i + 1, i + 3));
                        startLength += 2;
                        i += 2;
                    }
                }
                if (doneEmoji) {
                    if (emojiOnly != null) {
                        emojiOnly[0]++;
                    }
                    if (startIndex >= 0 && startIndex + startLength <= length) {
                        emojis.add(new EmojiSpanRange(startIndex, startIndex + startLength, emojiCode.subSequence(0, emojiCode.length())));
                    }
                    startLength = 0;
                    startIndex = -1;
                    emojiCode.setLength(0);
                    doneEmoji = false;
                    resetStartIndex = false;
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        if (emojiOnly != null && emojiCode.length() != 0) {
            emojiOnly[0] = 0;
        }
        return emojis;
    }

    public static CharSequence replaceEmoji(CharSequence cs, Paint.FontMetricsInt fontMetrics, boolean createNew) {
        return replaceEmoji(cs, fontMetrics, createNew, null);
    }

    public static CharSequence replaceEmoji(CharSequence cs, Paint.FontMetricsInt fontMetrics, boolean createNew, float scale) {
        return replaceEmoji(cs, fontMetrics, createNew, null, DynamicDrawableSpan.ALIGN_BOTTOM, scale, 0);
    }

    public static CharSequence replaceEmoji(CharSequence cs, Paint.FontMetricsInt fontMetrics, boolean createNew, int[] emojiOnly) {
        return replaceEmoji(cs, fontMetrics, createNew, emojiOnly, DynamicDrawableSpan.ALIGN_BOTTOM);
    }

    public static CharSequence replaceEmoji(CharSequence cs, Paint.FontMetricsInt fontMetrics, boolean createNew, int[] emojiOnly, int alignment) {
        return replaceEmoji(cs, fontMetrics, createNew, emojiOnly, alignment, 1.0f, 0);
    }

    public static void updateInputEmoji(Spannable text, Paint.FontMetricsInt fontMetrics) {
        ImageSpan[] existing = text.getSpans(0, text.length(), ImageSpan.class);
        if (existing.length == 0) {
            replaceEmoji(text, fontMetrics, false);
            return;
        }
        SparseArray<EmojiSpan> remaining = new SparseArray<>(existing.length);
        boolean hasImages = false;
        for (ImageSpan image : existing) {
            if (!(image instanceof EmojiSpan span)) {
                hasImages = true;
                continue;
            }
            int start = text.getSpanStart(span);
            if (start < 0) continue;
            if (remaining.get(start) != null) text.removeSpan(span);
            else remaining.put(start, span);
        }
        replaceEmoji(text, fontMetrics, false, null, DynamicDrawableSpan.ALIGN_BOTTOM, 1f, 0, remaining, hasImages);
        for (int i = 0; i < remaining.size(); i++) {
            text.removeSpan(remaining.valueAt(i));
        }
    }

    private static boolean sameMetrics(Paint.FontMetricsInt a, Paint.FontMetricsInt b) {
        return a == b || a != null && b != null && a.top == b.top && a.ascent == b.ascent
                && a.descent == b.descent && a.bottom == b.bottom && a.leading == b.leading;
    }

    public static CharSequence replaceEmoji(CharSequence cs, Paint.FontMetricsInt fontMetrics, boolean createNew, int[] emojiOnly, int alignment, float scale, int minusLimit) {
        return replaceEmoji(cs, fontMetrics, createNew, emojiOnly, alignment, scale, minusLimit, null, false);
    }

    private static CharSequence replaceEmoji(CharSequence cs, Paint.FontMetricsInt fontMetrics, boolean createNew,
                                             int[] emojiOnly, int alignment, float scale, int minusLimit,
                                             SparseArray<EmojiSpan> remaining, boolean hasImages) {
        if (SharedConfig.useSystemEmoji || cs == null || cs.length() == 0) {
            return cs;
        }
        Spannable s;
        if (!createNew && cs instanceof Spannable) {
            s = (Spannable) cs;
        } else {
            s = Spannable.Factory.getInstance().newSpannable(cs);
        }
        ArrayList<EmojiSpanRange> emojis = parseEmojis(remaining == null ? s : s.toString(), emojiOnly);
        if (emojis.isEmpty()) {
            return cs;
        }

        AnimatedEmojiSpan[] animatedEmojiSpans = s.getSpans(0, s.length(), AnimatedEmojiSpan.class);
        ColoredImageSpan[] imageSpans = s.getSpans(0, s.length(), ColoredImageSpan.class);
        EmojiSpan span;
        Drawable drawable;
        int limitCount = (SharedConfig.getDevicePerformanceClass() >= SharedConfig.PERFORMANCE_CLASS_HIGH ? 100 : 50) - minusLimit;
        for (int i = 0; i < emojis.size(); ++i) {
            try {
                EmojiSpanRange emojiRange = emojis.get(i);
                if (animatedEmojiSpans != null && animatedEmojiSpans.length > 0) {
                    boolean hasAnimated = false;
                    for (int j = 0; j < animatedEmojiSpans.length; ++j) {
                        AnimatedEmojiSpan animatedSpan = animatedEmojiSpans[j];
                        if (animatedSpan != null && s.getSpanStart(animatedSpan) == emojiRange.start && s.getSpanEnd(animatedSpan) == emojiRange.end) {
                            hasAnimated = true;
                            break;
                        }
                    }
                    if (hasAnimated) {
                        continue;
                    }
                }
                if (imageSpans != null && imageSpans.length > 0) {
                    boolean hasImage = false;
                    for (int j = 0; j < imageSpans.length; ++j) {
                        ColoredImageSpan imageSpan = imageSpans[j];
                        if (imageSpan != null && s.getSpanStart(imageSpan) == emojiRange.start && s.getSpanEnd(imageSpan) == emojiRange.end) {
                            hasImage = true;
                            break;
                        }
                    }
                    if (hasImage) {
                        continue;
                    }
                }
                if (hasImages) {
                    boolean occupied = false;
                    for (ImageSpan image : s.getSpans(emojiRange.start, emojiRange.end, ImageSpan.class)) {
                        if (!(image instanceof EmojiSpan)) {
                            occupied = true;
                            break;
                        }
                    }
                    if (occupied) continue;
                }
                EmojiSpan old = remaining == null ? null : remaining.get(emojiRange.start);
                if (old != null && s.getSpanFlags(old) == Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        && s.getSpanEnd(old) == emojiRange.end && TextUtils.equals(old.emoji, emojiRange.code)
                        && old.scale == scale && old.getVerticalAlignment() == alignment && sameMetrics(old.fontMetrics, fontMetrics)) {
                    remaining.remove(emojiRange.start);
                } else {
                    drawable = Emoji.getEmojiDrawable(emojiRange.code);
                    if (drawable != null) {
                        span = new EmojiSpan(drawable, alignment, fontMetrics);
                        span.emoji = emojiRange.code == null ? null : emojiRange.code.toString();
                        span.scale = scale;
                        s.setSpan(span, emojiRange.start, emojiRange.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            if ((Build.VERSION.SDK_INT < 23 || Build.VERSION.SDK_INT >= 29)/* && !BuildVars.DEBUG_PRIVATE_VERSION*/ && (i + 1) >= limitCount) {
                break;
            }
        }
        return s;
    }

    public static CharSequence replaceWithRestrictedEmoji(CharSequence cs, TextView textView, Runnable update) {
        return replaceWithRestrictedEmoji(cs, textView.getPaint().getFontMetricsInt(), update);
    }

    public static CharSequence replaceWithRestrictedEmoji(CharSequence cs, Paint.FontMetricsInt fontMetrics, Runnable update) {
        return replaceWithRestrictedEmoji(cs, fontMetrics, AnimatedEmojiDrawable.CACHE_TYPE_STANDARD_EMOJI, update);
    }

    public static CharSequence replaceWithRestrictedEmoji(CharSequence cs, Paint.FontMetricsInt fontMetrics, int cacheType, Runnable update) {
        if (SharedConfig.useSystemEmoji || cs == null || cs.length() == 0) {
            return cs;
        }

        final int currentAccount = UserConfig.selectedAccount;
        TLGen_InputStickerSet inputStickerSet = new TLGen_InputStickerSet_inputStickerSetShortName();
        inputStickerSet.short_name = "RestrictedEmoji";
        TLRPC.TL_messages_stickerSet set = MediaDataController.getInstance(currentAccount).getStickerSet(inputStickerSet, 0, false, true, update == null ? null : s -> update.run());

        Spannable s;
        if (cs instanceof Spannable) {
            s = (Spannable) cs;
        } else {
            s = Spannable.Factory.getInstance().newSpannable(cs.toString());
        }
        ArrayList<EmojiSpanRange> emojis = parseEmojis(s, null);
        if (emojis.isEmpty()) {
            return cs;
        }

        AnimatedEmojiSpan[] animatedEmojiSpans = s.getSpans(0, s.length(), AnimatedEmojiSpan.class);
        EmojiSpan span;
        Drawable drawable;
        int limitCount = SharedConfig.getDevicePerformanceClass() >= SharedConfig.PERFORMANCE_CLASS_HIGH ? 100 : 50;
        for (int i = 0; i < emojis.size(); ++i) {
            try {
                EmojiSpanRange emojiRange = emojis.get(i);
                if (animatedEmojiSpans != null) {
                    boolean hasAnimated = false;
                    for (int j = 0; j < animatedEmojiSpans.length; ++j) {
                        AnimatedEmojiSpan animatedSpan = animatedEmojiSpans[j];
                        if (animatedSpan != null && s.getSpanStart(animatedSpan) == emojiRange.start && s.getSpanEnd(animatedSpan) == emojiRange.end) {
                            hasAnimated = true;
                            break;
                        }
                    }
                    if (hasAnimated) {
                        continue;
                    }
                }
                TLRPC.Document document = null;
                if (set != null) {
                    for (TLRPC.Document d : set.documents) {
                        if (MessageObject.findAnimatedEmojiEmoticon(d, null).contains(emojiRange.code)) {
                            document = d;
                            break;
                        }
                    }
                }
                AnimatedEmojiSpan animatedSpan;
                if (document != null) {
                    animatedSpan = new AnimatedEmojiSpan(document, fontMetrics);
                } else {
                    animatedSpan = new AnimatedEmojiSpan(0, fontMetrics);
                }
                animatedSpan.emoji = (emojiRange.code).toString();
                animatedSpan.cacheType = cacheType;
                s.setSpan(animatedSpan, emojiRange.start, emojiRange.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } catch (Exception e) {
                FileLog.e(e);
            }
            if ((Build.VERSION.SDK_INT < 23 || Build.VERSION.SDK_INT >= 29)/* && !BuildVars.DEBUG_PRIVATE_VERSION*/ && (i + 1) >= limitCount) {
                break;
            }
        }
        return s;
    }

    public static void usePreviewGlyphs(CharSequence text) {
        if (text instanceof android.text.Spanned) {
            android.text.Spanned spanned = (android.text.Spanned) text;
            for (EmojiSpan span : spanned.getSpans(0, spanned.length(), EmojiSpan.class)) {
                span.usePreviewGlyph(spanned, spanned.getSpanStart(span), spanned.getSpanEnd(span));
            }
        }
    }

    public static final class PreviewGlyph {
        private final String source;
        private EmojiDrawable asset;
        private static final Paint systemPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private Rect ink;
        private boolean measured;

        private PreviewGlyph(String source, EmojiDrawable asset) {
            this.source = source;
            this.asset = asset;
        }

        public static PreviewGlyph fromRange(CharSequence text, int start, int end) {
            if (start < 0 || start >= end || end > text.length()) return null;
            String source = text.subSequence(start, end).toString();
            String lookup = source.replace("\ufe0f", "");
            if (getDrawableInfo(lookup) == null && CompoundEmoji.isHandshake(lookup) == null
                    && !(Build.VERSION.SDK_INT >= 34 && android.icu.lang.UCharacter.hasBinaryProperty(source, android.icu.lang.UProperty.RGI_EMOJI))) {
                return null;
            }
            return new PreviewGlyph(source, null);
        }

        public boolean draw(Canvas canvas, float left, float top, int size, int color) {
            if (size <= 0) return false;
            if (!measured) {
                measured = true;
                systemPaint.setTextSize(64f);
                if (androidx.core.graphics.PaintCompat.hasGlyph(systemPaint, source)) {
                    ink = new Rect();
                    systemPaint.getTextBounds(source, 0, source.length(), ink);
                }
            }
            if (ink != null && !ink.isEmpty()) {
                systemPaint.setColor(color);
                float scale = (float) size / Math.max(ink.width(), ink.height());
                int save = canvas.save();
                canvas.translate(left + size * .5f, top + size * .5f);
                canvas.scale(scale, scale);
                canvas.drawText(source, -ink.exactCenterX(), -ink.exactCenterY(), systemPaint);
                canvas.restoreToCount(save);
                return true;
            }
            if (asset == null) {
                asset = getEmojiDrawable(source.replace("\ufe0f", ""));
                if (asset == null) return false;
            }
            if (!asset.isLoaded()) {
                asset.preload();
                return false;
            }
            int save = canvas.save();
            canvas.translate(left, top);
            asset.setBounds(0, 0, size, size);
            asset.setAlpha(android.graphics.Color.alpha(color));
            asset.draw(canvas);
            asset.setAlpha(255);
            canvas.restoreToCount(save);
            return true;
        }
    }

    public static class EmojiSpan extends ImageSpan {
        public Paint.FontMetricsInt fontMetrics;
        public float scale = 1f;
        public int size = AndroidUtilities.dp(20);
        public String emoji;
        private boolean preserveFontMetrics;
        private int minimumLineHeight;

        private PreviewGlyph loadingGlyph;

        public void usePreviewGlyph(CharSequence text, int start, int end) {
            if (getDrawable() instanceof EmojiDrawable && start >= 0 && end > start && end <= text.length()) {
                loadingGlyph = new PreviewGlyph(text.subSequence(start, end).toString(), (EmojiDrawable) getDrawable());
            }
        }

        public EmojiSpan(Drawable d, int verticalAlignment, Paint.FontMetricsInt original) {
            super(d, verticalAlignment);
            fontMetrics = original;
            if (original != null) {
                size = Math.abs(fontMetrics.descent) + Math.abs(fontMetrics.ascent);
                if (size == 0) {
                    size = AndroidUtilities.dp(20);
                }
            }
        }

        public void replaceFontMetrics(Paint.FontMetricsInt newMetrics, int newSize) {
            fontMetrics = newMetrics;
            size = newSize;
        }

        public void replaceFontMetrics(Paint.FontMetricsInt newMetrics) {
            fontMetrics = newMetrics;
            if (fontMetrics != null) {
                size = Math.abs(fontMetrics.descent) + Math.abs(fontMetrics.ascent);
                if (size == 0) {
                    size = AndroidUtilities.dp(20);
                }
            }
        }

        public EmojiSpan setPreserveFontMetrics(boolean preserveFontMetrics) {
            this.preserveFontMetrics = preserveFontMetrics;
            return this;
        }

        public EmojiSpan setMinimumLineHeight(int minimumLineHeight) {
            this.minimumLineHeight = minimumLineHeight;
            return this;
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            final boolean preserveMetrics = preserveFontMetrics && fm != null;
            final int originalTop = preserveMetrics ? fm.top : 0;
            final int originalAscent = preserveMetrics ? fm.ascent : 0;
            final int originalDescent = preserveMetrics ? fm.descent : 0;
            final int originalBottom = preserveMetrics ? fm.bottom : 0;
            final int originalLeading = preserveMetrics ? fm.leading : 0;
            if (fm == null) {
                fm = new Paint.FontMetricsInt();
            }

            int scaledSize = (int) (scale * size);
            if (fontMetrics == null) {
                int sz = super.getSize(paint, text, start, end, fm);

                int offset = AndroidUtilities.dp(8);
                int w = AndroidUtilities.dp(10);
                fm.top = -w - offset;
                fm.bottom = w - offset;
                fm.ascent = -w - offset;
                fm.leading = 0;
                fm.descent = w - offset;

                if (preserveMetrics) {
                    fm.top = originalTop;
                    fm.ascent = originalAscent;
                    fm.descent = originalDescent;
                    fm.bottom = originalBottom;
                    fm.leading = originalLeading;
                    expandFontMetrics(fm, minimumLineHeight);
                }
                return sz;
            } else {
                if (fm != null) {
                    fm.ascent = fontMetrics.ascent;
                    fm.descent = fontMetrics.descent;

                    fm.top = fontMetrics.top;
                    fm.bottom = fontMetrics.bottom;
                }
                if (getDrawable() != null) {
                    getDrawable().setBounds(0, 0, scaledSize, scaledSize);
                }
                if (preserveMetrics) {
                    fm.top = originalTop;
                    fm.ascent = originalAscent;
                    fm.descent = originalDescent;
                    fm.bottom = originalBottom;
                    fm.leading = originalLeading;
                    expandFontMetrics(fm, minimumLineHeight);
                }
                return scaledSize;
            }
        }

        private static void expandFontMetrics(Paint.FontMetricsInt fm, int minimumHeight) {
            final int currentHeight = fm.descent - fm.ascent;
            if (minimumHeight <= currentHeight) {
                return;
            }
            final int extra = minimumHeight - currentHeight;
            final int above = (extra + 1) / 2;
            final int below = extra - above;
            fm.ascent -= above;
            fm.descent += below;
            fm.top = Math.min(fm.top, fm.ascent);
            fm.bottom = Math.max(fm.bottom, fm.descent);
        }

        public boolean drawn;
        public float lastDrawX, lastDrawY;

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint paint) {
            lastDrawX = x + scale * size / 2f;
            lastDrawY = top + (bottom - top) / 2f;
            drawn = true;

            boolean restoreAlpha = false;
            if (paint.getAlpha() != 255 && emojiDrawingUseAlpha) {
                restoreAlpha = true;
                getDrawable().setAlpha(paint.getAlpha());
            }
            boolean needRestore = false;
            float ty = emojiDrawingYOffset - (size - scale * size) / 2;
            if (ty != 0) {
                needRestore = true;
                canvas.save();
                canvas.translate(0, ty);
            }
            boolean drewGlyph = false;
            if (loadingGlyph != null && !loadingGlyph.asset.isLoaded()) {
                loadingGlyph.asset.preload();
                int side = getDrawable().getBounds().height();
                drewGlyph = loadingGlyph.draw(canvas, x, bottom - side, side, paint.getColor());
            }
            if (!drewGlyph) {
                super.draw(canvas, text, start, end, x, top, y, bottom, paint);
            }
            if (needRestore) {
                canvas.restore();
            }
            if (restoreAlpha) {
                getDrawable().setAlpha(255);
            }
        }

        @Override
        public void updateDrawState(TextPaint ds) {
            if (getDrawable() instanceof EmojiDrawable) {
                ((EmojiDrawable) getDrawable()).placeholderColor = 0x10ffffff & ds.getColor();
            }
            super.updateDrawState(ds);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            EmojiSpan emojiSpan = (EmojiSpan) o;
            return Float.compare(scale, emojiSpan.scale) == 0 && size == emojiSpan.size && Objects.equals(emoji, emojiSpan.emoji);
        }
    }

    private static int recentLimit() {
        return Math.max(1, Math.min(80, app.nimarkogram.messenger.AppConfig.recentEmojisAmplifier));
    }

    public static void addRecentEmoji(String code) {
        if (TextUtils.isEmpty(code)) return;
        Integer count = emojiUseHistory.remove(code);
        if (count == null && emojiUseHistory.size() >= recentLimit()) {
            String oldest = null;
            int least = Integer.MAX_VALUE;
            for (HashMap.Entry<String, Integer> entry : emojiUseHistory.entrySet()) {
                if (oldest == null || entry.getValue() < least) {
                    least = entry.getValue();
                    oldest = entry.getKey();
                }
            }
            emojiUseHistory.remove(oldest);
            int index = recentEmoji.indexOf(oldest);
            if (index >= 0) recentEmoji.set(index, code);
        }
        emojiUseHistory.put(code, count == null ? 1 : count == Integer.MAX_VALUE ? count : count + 1);
    }

    public static void removeRecentEmoji(String code) {
        emojiUseHistory.remove(code);
        recentEmoji.remove(code);
        if (emojiUseHistory.isEmpty() || recentEmoji.isEmpty()) {
            addRecentEmoji(DEFAULT_RECENT[0]);
        }
    }

    public static void sortEmoji() {
        recentEmoji.clear();
        for (HashMap.Entry<String, Integer> entry : emojiUseHistory.entrySet()) {
            recentEmoji.add(entry.getKey());
        }
        Collections.reverse(recentEmoji);
        Collections.sort(recentEmoji, (lhs, rhs) -> {
            Integer count1 = emojiUseHistory.get(lhs);
            Integer count2 = emojiUseHistory.get(rhs);
            if (count1 == null) {
                count1 = 0;
            }
            if (count2 == null) {
                count2 = 0;
            }
            if (count1 > count2) {
                return -1;
            } else if (count1 < count2) {
                return 1;
            }
            return 0;
        });
        int sortCap = recentLimit();
        while (recentEmoji.size() > sortCap) {
            recentEmoji.remove(recentEmoji.size() - 1);
        }
    }

    public static void saveRecentEmoji() {
        SharedPreferences preferences = MessagesController.getGlobalEmojiSettings();
        StringBuilder stringBuilder = new StringBuilder();
        for (HashMap.Entry<String, Integer> entry : emojiUseHistory.entrySet()) {
            if (stringBuilder.length() != 0) {
                stringBuilder.append(",");
            }
            stringBuilder.append(entry.getKey());
            stringBuilder.append("=");
            stringBuilder.append(entry.getValue());
        }
        preferences.edit().putString("emojis2", stringBuilder.toString()).commit();
    }

    public static void clearRecentEmoji() {
        SharedPreferences preferences = MessagesController.getGlobalEmojiSettings();
        preferences.edit().putBoolean("filled_default", true).commit();
        emojiUseHistory.clear();
        recentEmoji.clear();
        saveRecentEmoji();
    }

    public static void loadRecentEmoji() {
        if (recentEmojiLoaded) {
            return;
        }
        recentEmojiLoaded = true;
        SharedPreferences preferences = MessagesController.getGlobalEmojiSettings();

        String str;
        try {
            emojiUseHistory.clear();
            if (preferences.contains("emojis")) {
                str = preferences.getString("emojis", "");
                if (str != null && str.length() > 0) {
                    String[] args = str.split(",");
                    for (String arg : args) {
                        String[] args2 = arg.split("=");
                        long value = Utilities.parseLong(args2[0]);
                        StringBuilder string = new StringBuilder();
                        for (int a = 0; a < 4; a++) {
                            char ch = (char) value;
                            string.insert(0, ch);
                            value >>= 16;
                            if (value == 0) {
                                break;
                            }
                        }
                        if (string.length() > 0) {
                            emojiUseHistory.put(string.toString(), Utilities.parseInt(args2[1]));
                        }
                    }
                }
                preferences.edit().remove("emojis").commit();
                saveRecentEmoji();
            } else {
                str = preferences.getString("emojis2", "");
                if (str != null && str.length() > 0) {
                    String[] args = str.split(",");
                    for (String arg : args) {
                        String[] args2 = arg.split("=");
                        emojiUseHistory.put(args2[0], Utilities.parseInt(args2[1]));
                    }
                }
            }
            if (emojiUseHistory.isEmpty()) {
                if (!preferences.getBoolean("filled_default", false)) {
                    for (int i = 0; i < DEFAULT_RECENT.length; i++) {
                        emojiUseHistory.put(DEFAULT_RECENT[i], DEFAULT_RECENT.length - i);
                    }
                    preferences.edit().putBoolean("filled_default", true).commit();
                    saveRecentEmoji();
                }
            }
            sortEmoji();
        } catch (Exception e) {
            FileLog.e(e);
        }

        try {
            str = preferences.getString("color", "");
            if (str != null && str.length() > 0) {
                String[] args = str.split(",");
                for (int a = 0; a < args.length; a++) {
                    String arg = args[a];
                    String[] args2 = arg.split("=");
                    emojiColor.put(args2[0], args2[1]);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static void saveEmojiColors() {
        SharedPreferences preferences = MessagesController.getGlobalEmojiSettings();
        StringBuilder stringBuilder = new StringBuilder();
        for (HashMap.Entry<String, String> entry : emojiColor.entrySet()) {
            if (stringBuilder.length() != 0) {
                stringBuilder.append(",");
            }
            stringBuilder.append(entry.getKey());
            stringBuilder.append("=");
            stringBuilder.append(entry.getValue());
        }
        preferences.edit().putString("color", stringBuilder.toString()).commit();
    }
}
