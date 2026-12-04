/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

import java.util.Arrays;

final class QuotePrivacy {
    static final int AVATARS = 1;
    static final int DATES = 2;
    static final int REPLIES = 4;
    private static final int[] NO_RANGES = new int[0];
    private static final int[] WHOLE_MESSAGE = new int[0];

    private final int[][] masks;
    private final int hidden;
    private final int maskedMessages;

    QuotePrivacy(int count) {
        this(new int[count][], 0, 0);
    }

    private QuotePrivacy(int[][] masks, int hidden, int maskedMessages) {
        this.masks = masks;
        this.hidden = hidden;
        this.maskedMessages = maskedMessages;
    }

    boolean hides(int field) {
        return (hidden & field) != 0;
    }

    int hiddenFields() {
        return hidden;
    }

    boolean isEdited() {
        return hidden != 0 || maskedMessages != 0;
    }

    boolean covers(QuotePrivacy next) {
        if ((next.hidden & ~hidden) != 0 || masks.length != next.masks.length) return false;
        for (int i = 0; i < masks.length; i++) {
            int[] need = next.masks[i], have = masks[i];
            if (need == null || need == have || have == WHOLE_MESSAGE) continue;
            if (have == null || need == WHOLE_MESSAGE) return false;
            for (int n = 0, h = 0; n < need.length; n += 2) {
                while (h < have.length && have[h + 1] <= need[n]) h += 2;
                if (h >= have.length || have[h] > need[n] || have[h + 1] < need[n + 1]) return false;
            }
        }
        return true;
    }

    boolean isMasked(int index) {
        return masks[index] != null;
    }

    interface RangeVisitor { void visit(int start, int end); }

    void forEachPartialRange(int index, RangeVisitor visitor) {
        int[] ranges = masks[index];
        if (ranges == null || ranges == WHOLE_MESSAGE) return;
        for (int i = 0; i < ranges.length; i += 2) visitor.visit(ranges[i], ranges[i + 1]);
    }

    boolean isWholeMessageMasked(int index) {
        return masks[index] == WHOLE_MESSAGE;
    }

    QuotePrivacy toggle(int field) {
        return withHiddenFields(hidden ^ field);
    }

    QuotePrivacy withHiddenFields(int fields) {
        return fields == hidden ? this : new QuotePrivacy(masks, fields, maskedMessages);
    }

    QuotePrivacy maskMessage(int index) {
        return isWholeMessageMasked(index) ? this : withMask(index, WHOLE_MESSAGE);
    }

    boolean canMaskRange(int index, String text, int start, int end) {
        if (isWholeMessageMasked(index) || start < 0 || end < 0) return false;
        int left = Math.min(start, end);
        int right = Math.min(text.length(), Math.max(start, end));
        int[] ranges = masks[index];
        int range = 0;
        for (int i = left; i < right; i++) {
            if (ranges != null) {
                while (range < ranges.length && ranges[range + 1] <= i) range += 2;
                if (range < ranges.length && ranges[range] <= i) {
                    i = ranges[range + 1] - 1;
                    continue;
                }
            }
            char c = text.charAt(i);
            if (c != '\n' && c != '\r' && c != '\u2588') return true;
        }
        return false;
    }

    QuotePrivacy maskRange(int index, String text, int start, int end) {
        if (!canMaskRange(index, text, start, end)) return this;
        int left = Math.min(text.length(), Math.min(start, end));
        int right = Math.min(text.length(), Math.max(start, end));
        if (left == right) return this;
        if (left > 0 && Character.isLowSurrogate(text.charAt(left))) left--;
        if (right < text.length() && Character.isLowSurrogate(text.charAt(right))) right++;
        int[] current = isMasked(index) ? masks[index] : NO_RANGES;
        int[] merged = new int[current.length + 2];
        int read = 0;
        int write = 0;
        while (read < current.length && current[read + 1] < left) {
            merged[write++] = current[read++];
            merged[write++] = current[read++];
        }
        while (read < current.length && current[read] <= right) {
            left = Math.min(left, current[read++]);
            right = Math.max(right, current[read++]);
        }
        merged[write++] = left;
        merged[write++] = right;
        System.arraycopy(current, read, merged, write, current.length - read);
        int[] result = Arrays.copyOf(merged, write + current.length - read);
        return Arrays.equals(current, result) ? this : withMask(index, result);
    }

    String displayText(int index, String text, String wholeMessageLabel) {
        int[] ranges = masks[index];
        if (ranges == null) return text;
        if (ranges == WHOLE_MESSAGE) return wholeMessageLabel;
        char[] result = text.toCharArray();
        for (int i = 0; i < ranges.length; i += 2) {
            redact(result, ranges[i], ranges[i + 1]);
        }
        return new String(result);
    }

    static void redact(char[] text, int start, int end) {
        for (int i = start; i < end; i++) {
            if (text[i] != '\n' && text[i] != '\r') text[i] = '\u2588';
        }
    }

    private QuotePrivacy withMask(int index, int[] replacement) {
        int[][] next = masks.clone();
        next[index] = replacement;
        return new QuotePrivacy(next, hidden, maskedMessages + (isMasked(index) ? 0 : 1));
    }
}
