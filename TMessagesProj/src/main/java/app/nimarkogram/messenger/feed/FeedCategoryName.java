// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import android.icu.lang.UCharacter;
import android.icu.lang.UProperty;
import android.icu.text.BreakIterator;
import android.text.InputFilter;
import android.text.Spanned;

import java.util.Locale;
import java.util.function.IntConsumer;

import org.telegram.messenger.R;

final class FeedCategoryName implements InputFilter {
    static final int MAX_UTF16 = 512;

    private final String original;
    private final IntConsumer onLimit;

    FeedCategoryName(String original, IntConsumer onLimit) {
        this.original = original;
        this.onLimit = onLimit;
    }

    private static BreakIterator characters(String name) {
        BreakIterator chars = BreakIterator.getCharacterInstance(Locale.ROOT);
        chars.setText(name);
        return chars;
    }

    static int length(String name) {
        BreakIterator chars = characters(name);
        int count = 0;
        while (chars.next() != BreakIterator.DONE) count++;
        return count;
    }

    static String trimmed(String text) {
        int begin = 0, end = text.length();
        while (begin < end && space(text.charAt(begin))) begin++;
        while (end > begin && space(text.charAt(end - 1))) end--;
        String name = text.substring(begin, end);
        for (int i = 0; i < name.length();) {
            int cp = name.codePointAt(i);
            if (!space(cp) && !UCharacter.hasBinaryProperty(cp, UProperty.DEFAULT_IGNORABLE_CODE_POINT)) return name;
            i += Character.charCount(cp);
        }
        return "";
    }

    private static boolean space(int cp) {
        return cp <= 0x20 || Character.isWhitespace(cp) || Character.isSpaceChar(cp);
    }

    @Override
    public CharSequence filter(CharSequence source, int start, int end, Spanned dest, int dstart, int dend) {
        if (start == end) return null;
        String old = dest.toString();
        String tail = old.substring(dend);
        String combined = old.substring(0, dstart) + source.subSequence(start, end) + tail;
        if (combined.equals(original)) return null;
        int limit = original == null ? FeedGroups.MAX_NAME_LENGTH : Math.max(FeedGroups.MAX_NAME_LENGTH, length(old));
        BreakIterator chars = characters(combined);
        int boundary = chars.next(limit);
        if (boundary == BreakIterator.DONE) boundary = combined.length();
        boolean storageLimit = boundary > MAX_UTF16;
        boundary = Math.min(boundary, MAX_UTF16);
        if (boundary == combined.length()) return null;

        int cut = Math.min(dstart + end - start, boundary);
        if (!chars.isBoundary(cut)) cut = chars.preceding(cut);
        while (cut > dstart && (cut + tail.length() > MAX_UTF16 || length(combined.substring(0, cut) + tail) > limit)) {
            cut = chars.preceding(cut);
        }
        onLimit.accept(storageLimit ? R.string.TooLongError : R.string.NM_Feed_NameTooLong);
        if (cut <= dstart) return dest.subSequence(dstart, dend);
        return source.subSequence(start, start + cut - dstart);
    }
}
