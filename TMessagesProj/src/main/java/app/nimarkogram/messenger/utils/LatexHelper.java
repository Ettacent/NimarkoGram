/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.utils;

import java.util.Locale;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.util.LruCache;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.utils.code.highlight.CodeHighlighting;
import org.telegram.messenger.FileLog;
import org.telegram.ui.Components.TextStyleSpan;
import org.telegram.ui.Components.URLSpanMono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.nimarkogram.messenger.AppConfig;
import ru.noties.jlatexmath.JLatexMathAndroid;
import ru.noties.jlatexmath.JLatexMathDrawable;

public class LatexHelper {

    private static final Pattern PURE_NUMBER = Pattern.compile("^[\\d,.\\s]+$");
    private static final Pattern LATEX_COMMAND = Pattern.compile("\\\\(?:[a-zA-Z]+|[^a-zA-Z\\s])");
    private static final Pattern WORD = Pattern.compile("\\p{L}+");
    private static final Pattern KNOWN_MATH_WORD = Pattern.compile(
            "(?i)^(?:sin|cos|tan|cot|sec|csc|sinh|cosh|tanh|log|ln|exp|lim|max|min|mod|gcd|lcm|det|dim|ker|arg)$");
    private static final Pattern MATH_OPERATOR = Pattern.compile("[=+\\-*/^_<>|&]");
    private static final Pattern MATH_SYMBOL = Pattern.compile("[±×÷·⋅√∞∑∏∫∂∇∀∃∈∉⊂⊃∪∩≤≥≠≈≡∼∝→←⇒⇐⇔]");
    private static final Pattern COMPACT_NUMBER_VARIABLE = Pattern.compile("(?:\\d[A-Za-z]|[A-Za-z]\\d)");

    private static final int MAX_FORMULAS = 20;
    private static final int MAX_FORMULA_LENGTH = 2000;
    private static final int MAX_TEXT_LENGTH = 65536;
    private static final int MAX_CANDIDATES = 128;
    private static final float MIN_TEXT_SIZE_RATIO = 0.7f;
    private static final int MAX_BITMAP_DIMENSION = 4096;
    private static final long MAX_BITMAP_PIXELS = 512_000L;
    private static final long MAX_MESSAGE_PIXELS = 2_000_000L;

    private static final Object RENDER_LOCK = new Object();
    private static final LruCache<String, Bitmap> RENDER_CACHE = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap bitmap) {
            return bitmap.getAllocationByteCount();
        }
    };
    private static volatile boolean latexInitialized;
    private static volatile boolean latexUnavailable;

    private static final LruCache<String, Boolean> INVALID_FORMULAS = new LruCache<String, Boolean>(65536) {
        @Override
        protected int sizeOf(String key, Boolean value) {
            return Math.max(1, key.length() * 2);
        }
    };
    public static CharSequence processLatex(CharSequence text, float textSize, int maxTextWidth, boolean preview) {
        if (text == null) return null;
        if (!AppConfig.latexRenderingEnabled || text.length() < 3 || text.length() > MAX_TEXT_LENGTH) {
            return removeLatexSpans(text);
        }
        String raw = text.toString();
        if (raw.indexOf('$') < 0) return removeLatexSpans(text);

        List<int[]> codeRanges = text instanceof Spanned ? getCodeRanges((Spanned) text) : Collections.emptyList();
        List<LatexMatch> matches = findMatches(raw, codeRanges);
        if (matches.isEmpty()) return removeLatexSpans(text);
        int maxW = maxTextWidth > 0 ? maxTextWidth : getFallbackWidth();
        if (text instanceof Spanned) {
            Spanned spanned = (Spanned) text;
            LatexSpan[] spans = spanned.getSpans(0, text.length(), LatexSpan.class);
            boolean reusable = spans.length == matches.size();
            for (int i = 0; reusable && i < spans.length; i++) {
                LatexSpan span = spans[i];
                LatexMatch match = matches.get(i);
                reusable = spanned.getSpanStart(span) == match.start && spanned.getSpanEnd(span) == match.end
                        && span.matches(textSize, maxW, preview) && span.display == match.display
                        && match.formula.equals(span.formula);
            }
            if (reusable) return text;
        }

        SpannableStringBuilder ssb = text instanceof SpannableStringBuilder
                ? (SpannableStringBuilder) text : new SpannableStringBuilder(text);
        removeLatexSpans(ssb);
        long messagePixels = 0;
        for (LatexMatch m : matches) {
            try {
                float size = m.display ? textSize * 1.2f : textSize;
                Drawable drawable = renderFormula(m.formula, size, maxW);
                if (drawable == null) continue;

                messagePixels += (long) drawable.getBounds().width() * drawable.getBounds().height();
                if (messagePixels > MAX_MESSAGE_PIXELS) break;
                LatexSpan span = new LatexSpan(drawable, m.display, preview, textSize, maxW, m.formula);
                ssb.setSpan(span, m.start, m.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            } catch (OutOfMemoryError oom) {
                synchronized (RENDER_CACHE) { RENDER_CACHE.evictAll(); }
                break;
            } catch (Exception e) {
                FileLog.e("NimarkoLatex: span creation failed");
            }
        }

        return ssb;
    }

    public static String cleanForPreview(String text) {
        if (!AppConfig.latexRenderingEnabled || text == null || !text.contains("$")) return text;

        List<LatexMatch> matches = findMatches(text, Collections.emptyList());
        if (matches.isEmpty()) return text;

        StringBuilder result = new StringBuilder(text);
        for (int i = matches.size() - 1; i >= 0; i--) {
            LatexMatch match = matches.get(i);
            result.replace(match.start, match.end, latexToUnicode(match.formula));
        }
        return result.toString();
    }

    private static CharSequence removeLatexSpans(CharSequence text) {
        if (!(text instanceof Spanned)) return text;
        LatexSpan[] spans = ((Spanned) text).getSpans(0, text.length(), LatexSpan.class);
        if (spans.length == 0) return text;
        if (!(text instanceof Spannable)) {
            return removeLatexSpans(new SpannableStringBuilder(text));
        }
        for (LatexSpan span : spans) ((Spannable) text).removeSpan(span);
        return text;
    }

    static void protectFormulas(String text, boolean[] mask) {
        findMatches(text, Collections.emptyList(), mask);
    }

    private static final Pattern FRAC_PATTERN = Pattern.compile("\\\\frac\\{([^}]*)\\}\\{([^}]*)\\}");
    private static final Pattern SQRT_PATTERN = Pattern.compile("\\\\sqrt\\{([^}]*)\\}");
    private static final Pattern TEXT_PATTERN = Pattern.compile("\\\\(?:text|mathrm|mathit|mathbf|operatorname)\\{([^}]*)\\}");
    private static final Pattern LEFT_RIGHT = Pattern.compile("\\\\(?:left|right|big|Big|bigg|Bigg)\\s*");
    private static final Pattern COMMAND_PATTERN = Pattern.compile("\\\\[a-zA-Z]+");

    private static String latexToUnicode(String s) {
        if (s == null || !s.contains("\\")) return s;
        s = FRAC_PATTERN.matcher(s).replaceAll("($1/$2)");
        s = SQRT_PATTERN.matcher(s).replaceAll("√($1)");
        s = TEXT_PATTERN.matcher(s).replaceAll("$1");
        s = LEFT_RIGHT.matcher(s).replaceAll("");
        String[][] greekMap = {
            {"\\alpha","α"},{"\\beta","β"},{"\\gamma","γ"},{"\\delta","δ"},
            {"\\epsilon","ε"},{"\\zeta","ζ"},{"\\eta","η"},{"\\theta","θ"},
            {"\\iota","ι"},{"\\kappa","κ"},{"\\lambda","λ"},{"\\mu","μ"},
            {"\\nu","ν"},{"\\xi","ξ"},{"\\pi","π"},{"\\rho","ρ"},
            {"\\sigma","σ"},{"\\tau","τ"},{"\\phi","φ"},{"\\chi","χ"},
            {"\\psi","ψ"},{"\\omega","ω"},
            {"\\Gamma","Γ"},{"\\Delta","Δ"},{"\\Theta","Θ"},{"\\Lambda","Λ"},
            {"\\Xi","Ξ"},{"\\Pi","Π"},{"\\Sigma","Σ"},{"\\Phi","Φ"},
            {"\\Psi","Ψ"},{"\\Omega","Ω"},
            {"\\infty","∞"},{"\\sum","Σ"},{"\\prod","Π"},{"\\int","∫"},
            {"\\partial","∂"},{"\\nabla","∇"},{"\\forall","∀"},{"\\exists","∃"},
            {"\\in","∈"},{"\\notin","∉"},{"\\subset","⊂"},{"\\supset","⊃"},
            {"\\cup","∪"},{"\\cap","∩"},{"\\pm","±"},{"\\mp","∓"},
            {"\\times","×"},{"\\div","÷"},{"\\cdot","·"},{"\\circ","∘"},
            {"\\leq","≤"},{"\\geq","≥"},{"\\neq","≠"},{"\\approx","≈"},
            {"\\equiv","≡"},{"\\sim","∼"},{"\\propto","∝"},
            {"\\to","→"},{"\\rightarrow","→"},{"\\leftarrow","←"},
            {"\\Rightarrow","⇒"},{"\\Leftarrow","⇐"},{"\\iff","⇔"},
            {"\\ldots","…"},{"\\cdots","⋯"},{"\\dots","…"},
            {"\\langle","⟨"},{"\\rangle","⟩"},
        };
        for (String[] pair : greekMap) {
            if (s.contains(pair[0])) {
                s = s.replace(pair[0], pair[1]);
            }
        }
        s = COMMAND_PATTERN.matcher(s).replaceAll("");
        s = s.replace("{", "").replace("}", "");
        s = s.replace("  ", " ").trim();
        return s;
    }

    private static Drawable renderFormula(String formula, float baseSize, int maxWidth) {
        synchronized (RENDER_LOCK) {
            return renderFormulaLocked(formula, baseSize, maxWidth);
        }
    }

    private static Drawable renderFormulaLocked(String formula, float baseSize, int maxWidth) {
        String cacheKey = formula + '|' + Float.floatToIntBits(baseSize) + '|' + maxWidth;
        synchronized (RENDER_CACHE) {
            Bitmap cached = RENDER_CACHE.get(cacheKey);
            if (cached != null && !cached.isRecycled()) {
                BitmapDrawable result = new BitmapDrawable(ApplicationLoader.applicationContext.getResources(), cached);
                result.setBounds(0, 0, cached.getWidth(), cached.getHeight());
                return result;
            }
        }
        float minSize = baseSize * MIN_TEXT_SIZE_RATIO;

        JLatexMathDrawable rendered = buildDrawable(formula, baseSize);
        if (rendered == null) return null;

        int w = rendered.getIntrinsicWidth();
        int h = rendered.getIntrinsicHeight();
        if (w <= 0 || h <= 0) return null;

        if (w > maxWidth && maxWidth > 0) {
            float needed = baseSize * ((float) maxWidth / w);
            float adjusted = Math.max(needed, minSize);
            rendered = buildDrawable(formula, adjusted);
            if (rendered == null) return null;
            w = rendered.getIntrinsicWidth();
            h = rendered.getIntrinsicHeight();
            if (w <= 0 || h <= 0) return null;
        }

        float scale = 1f;
        if (maxWidth > 0 && w > maxWidth) scale = Math.min(scale, (float) maxWidth / w);
        if (w > MAX_BITMAP_DIMENSION) scale = Math.min(scale, (float) MAX_BITMAP_DIMENSION / w);
        if (h > MAX_BITMAP_DIMENSION) scale = Math.min(scale, (float) MAX_BITMAP_DIMENSION / h);
        long pixels = (long) w * (long) h;
        if (pixels > MAX_BITMAP_PIXELS) {
            scale = Math.min(scale, (float) Math.sqrt((double) MAX_BITMAP_PIXELS / pixels));
        }
        int fitW = Math.max(1, Math.round(w * scale));
        int fitH = Math.max(1, Math.round(h * scale));
        Bitmap bmp = Bitmap.createBitmap(fitW, fitH, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        if (scale != 1f) c.scale(scale, scale);
        rendered.setBounds(0, 0, w, h);
        rendered.draw(c);

        synchronized (RENDER_CACHE) { RENDER_CACHE.put(cacheKey, bmp); }

        BitmapDrawable drawable = new BitmapDrawable(ApplicationLoader.applicationContext.getResources(), bmp);
        drawable.setBounds(0, 0, bmp.getWidth(), bmp.getHeight());
        return drawable;
    }

    private static JLatexMathDrawable buildDrawable(String formula, float size) {
        if (INVALID_FORMULAS.get(formula) != null) return null;
        if (!ensureLatexInitialized()) return null;
        try {
            synchronized (RENDER_LOCK) {
                return JLatexMathDrawable.builder(formula)
                        .textSize(size)
                        .color(0xFF000000)
                        .padding(2)
                        .build();
            }
        } catch (LinkageError e) {
            latexUnavailable = true;
            FileLog.e("NimarkoLatex: renderer unavailable", e);
            return null;
        } catch (RuntimeException e) {
            INVALID_FORMULAS.put(formula, true);
            return null;
        }
    }

    private static boolean ensureLatexInitialized() {
        if (latexInitialized) return true;
        if (latexUnavailable) return false;
        synchronized (RENDER_LOCK) {
            if (latexInitialized) return true;
            if (latexUnavailable) return false;
            try {
                if (ApplicationLoader.applicationContext == null) return false;
                JLatexMathAndroid.init(ApplicationLoader.applicationContext);
                latexInitialized = true;
                return true;
            } catch (LinkageError e) {
                latexUnavailable = true;
                FileLog.e("NimarkoLatex: initialization failed", e);
                return false;
            } catch (RuntimeException e) {
                FileLog.e("NimarkoLatex: initialization deferred", e);
                return false;
            }
        }
    }

    private static int getFallbackWidth() {
        try {
            int screenWidth = AndroidUtilities.isTablet()
                    ? AndroidUtilities.getMinTabletSide()
                    : AndroidUtilities.displaySize.x;
            return Math.max(screenWidth - AndroidUtilities.dp(140), 200);
        } catch (Exception e) {
            return 600;
        }
    }

    private static List<int[]> getCodeRanges(Spanned spanned) {
        List<int[]> ranges = new ArrayList<>();
        try {
            CodeHighlighting.Span[] codeSpans = spanned.getSpans(0, spanned.length(), CodeHighlighting.Span.class);
            if (codeSpans != null) {
                for (CodeHighlighting.Span s : codeSpans) {
                    ranges.add(new int[]{spanned.getSpanStart(s), spanned.getSpanEnd(s)});
                }
            }
        } catch (Exception ignored) {}
        try {
            URLSpanMono[] monoSpans = spanned.getSpans(0, spanned.length(), URLSpanMono.class);
            if (monoSpans != null) {
                for (URLSpanMono s : monoSpans) {
                    ranges.add(new int[]{spanned.getSpanStart(s), spanned.getSpanEnd(s)});
                }
            }
        } catch (Exception ignored) {}
        try {
            TextStyleSpan[] styleSpans = spanned.getSpans(0, spanned.length(), TextStyleSpan.class);
            if (styleSpans != null) {
                for (TextStyleSpan s : styleSpans) {
                    if (s.getTextStyleRun() != null && (s.getTextStyleRun().flags & TextStyleSpan.FLAG_STYLE_MONO) != 0) {
                        ranges.add(new int[]{spanned.getSpanStart(s), spanned.getSpanEnd(s)});
                    }
                }
            }
        } catch (Exception ignored) {}
        return ranges;
    }

    private static boolean overlapsCode(int start, int end, List<int[]> codeRanges) {
        for (int[] r : codeRanges) {
            if (start < r[1] && end > r[0]) return true;
        }
        return false;
    }

    private static List<LatexMatch> findMatches(String text, List<int[]> codeRanges) {
        return findMatches(text, codeRanges, null);
    }

    private static List<LatexMatch> findMatches(String text, List<int[]> codeRanges, boolean[] mask) {
        if (text.length() > MAX_TEXT_LENGTH) {
            if (mask != null) java.util.Arrays.fill(mask, true);
            return Collections.emptyList();
        }
        List<LatexMatch> matches = new ArrayList<>();
        int candidates = 0;
        for (int i = 0; i < text.length() && (mask != null || matches.size() < MAX_FORMULAS);) {
            char c = text.charAt(i);
            if (c == '`' && !isEscaped(text, i)) {
                int runEnd = i + 1;
                while (runEnd < text.length() && text.charAt(runEnd) == '`') runEnd++;
                int close = text.indexOf(text.substring(i, runEnd), runEnd);
                i = close < 0 ? (runEnd - i >= 3 ? text.length() : runEnd) : close + runEnd - i;
                continue;
            }
            if (c != '$' || isEscaped(text, i)
                    || i > 0 && (isIdentifierPart(text.charAt(i - 1)) || text.charAt(i - 1) == '.')) {
                i++;
                continue;
            }
            if (++candidates > MAX_CANDIDATES) {
                if (mask != null) java.util.Arrays.fill(mask, i, text.length(), true);
                break;
            }
            boolean display = i + 1 < text.length() && text.charAt(i + 1) == '$';
            int delimiter = display ? 2 : 1;
            int start = i;
            int content = i + delimiter;
            int end = content;
            int limit = Math.min(text.length(), content + MAX_FORMULA_LENGTH + 1);
            while (end < limit) {
                char next = text.charAt(end);
                if (!display && (next == '\n' || next == '\r')) break;
                if (next == '$' && !isEscaped(text, end)) break;
                end++;
            }
            boolean closed = end < text.length() && end < limit && text.charAt(end) == '$'
                    && (!display || end + 1 < text.length() && text.charAt(end + 1) == '$');
            if (!closed) {
                i = Math.max(content, end);
                continue;
            }
            i = end + delimiter;
            if (i < text.length() && (isIdentifierPart(text.charAt(i)) || text.charAt(i) == '$')) continue;
            if (overlapsCode(start, i, codeRanges) || end == content) continue;
            String formula = text.substring(content, end);
            if (!display && (Character.isWhitespace(formula.charAt(0))
                    || Character.isWhitespace(formula.charAt(formula.length() - 1)))) continue;
            String trimmed = formula.trim();
            if (!trimmed.isEmpty() && isLikelyMath(trimmed, display)) {
                if (mask != null) java.util.Arrays.fill(mask, start, i, true);
                else matches.add(new LatexMatch(start, i, trimmed, display));
            }
        }
        return matches;
    }

    private static boolean isIdentifierPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    private static boolean isEscaped(String text, int index) {
        int slashes = 0;
        while (index > 0 && text.charAt(--index) == '\\') slashes++;
        return (slashes & 1) != 0;
    }

    private static boolean isLikelyMath(String formula, boolean display) {
        if (!hasBalancedBraces(formula)) return false;
        if (display) return true;
        if (PURE_NUMBER.matcher(formula).matches()) return false;

        String lower = formula.toLowerCase(Locale.ROOT);
        if (lower.contains("://") || lower.contains("www.")) return false;
        if (LATEX_COMMAND.matcher(formula).find()) return true;

        Matcher words = WORD.matcher(formula);
        int wordCount = 0;
        int singleLetterCount = 0;
        boolean hasKnownMathWord = false;
        while (words.find()) {
            String word = words.group();
            int length = word.codePointCount(0, word.length());
            wordCount++;
            if (length == 1) {
                singleLetterCount++;
            } else if (KNOWN_MATH_WORD.matcher(word).matches()) {
                hasKnownMathWord = true;
            } else {

                if (length > 2 || !isAsciiLetters(word)) return false;
            }
        }

        boolean hasOperator = MATH_OPERATOR.matcher(formula).find();
        boolean hasMathSymbol = MATH_SYMBOL.matcher(formula).find();
        boolean hasDigit = false;
        for (int i = 0; i < formula.length(); i++) {
            if (Character.isDigit(formula.charAt(i))) {
                hasDigit = true;
                break;
            }
        }
        boolean allSingleLetterVariables = wordCount > 0 && wordCount == singleLetterCount;
        boolean hasCompactNumberVariable = COMPACT_NUMBER_VARIABLE.matcher(formula).find();
        if (!hasMathSymbol && wordCount == 0 && !hasDigit) return false;
        return hasOperator || hasMathSymbol || hasKnownMathWord
                || allSingleLetterVariables || hasCompactNumberVariable;
    }

    private static boolean isAsciiLetters(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c > 0x7f || !Character.isLetter(c)) return false;
        }
        return true;
    }

    private static boolean hasBalancedBraces(String formula) {
        int depth = 0;
        boolean escaped = false;
        for (int i = 0; i < formula.length(); i++) {
            char c = formula.charAt(i);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (c == '\\') {
                escaped = true;
            } else if (c == '{') {
                if (++depth > 64) return false;
            } else if (c == '}' && --depth < 0) {
                return false;
            }
        }
        return depth == 0;
    }

    private static class LatexMatch {
        final int start, end;
        final String formula;
        final boolean display;

        LatexMatch(int start, int end, String formula, boolean display) {
            this.start = start;
            this.end = end;
            this.formula = formula;
            this.display = display;
        }
    }

    public static class LatexSpan extends ReplacementSpan {
        private final Drawable drawable;
        private int lastColor = 0;
        private final boolean display;
        private final boolean preview;
        private final float sourceTextSize;
        private final int sourceMaxWidth;
        private final String formula;

        public LatexSpan(Drawable drawable, boolean display, boolean preview, float sourceTextSize, int sourceMaxWidth) {
            this(drawable, display, preview, sourceTextSize, sourceMaxWidth, null);
        }

        private LatexSpan(Drawable drawable, boolean display, boolean preview, float sourceTextSize,
                          int sourceMaxWidth, String formula) {
            this.formula = formula;
            this.drawable = drawable;
            this.display = display;
            this.preview = preview;
            this.sourceTextSize = sourceTextSize;
            this.sourceMaxWidth = sourceMaxWidth;
        }

        boolean matches(float textSize, int maxWidth, boolean previewMode) {
            return Math.abs(sourceTextSize - textSize) < 0.5f
                    && sourceMaxWidth == maxWidth && preview == previewMode;
        }

        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            if (drawable == null) return (int) paint.measureText(text, start, end);
            Rect bounds = drawable.getBounds();
            if (fm != null) {
                int imgHeight = bounds.height();
                int txtHeight = fm.descent - fm.ascent;
                if (!preview && (display || imgHeight > txtHeight)) {
                    int half = (imgHeight - txtHeight) / 2;
                    fm.ascent -= half;
                    fm.top -= half;
                    fm.descent += half;
                    fm.bottom += half;
                }
            }
            if (preview) {
                int imgH = bounds.height();
                int txtH = paint.getFontMetricsInt().descent - paint.getFontMetricsInt().ascent;
                if (imgH > txtH && imgH > 0) {
                    return (int) (bounds.width() * ((float) txtH / imgH));
                }
            }
            return bounds.width();
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end,
                         float x, int top, int y, int bottom, Paint paint) {
            if (drawable == null) {
                canvas.drawText(text, start, end, x, y, paint);
                return;
            }
            int color = paint.getColor();
            if (color != lastColor) {
                lastColor = color;
                drawable.setColorFilter(color, PorterDuff.Mode.SRC_IN);
            }
            canvas.save();
            int imgHeight = drawable.getBounds().height();
            int lineHeight = bottom - top;
            if (preview && imgHeight > lineHeight && lineHeight > 0) {
                float scale = (float) lineHeight / imgHeight;
                canvas.translate(x, top);
                canvas.scale(scale, scale);
            } else {
                int transY = top + (lineHeight - imgHeight) / 2;
                canvas.translate(x, transY);
            }
            drawable.draw(canvas);
            canvas.restore();
        }
    }
}
