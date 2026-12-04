/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

final class QuoteExportSize {
    static final int TARGET_WIDTH = 2160;
    private static final int BITMAP_SIDE = 8_192;
    private static final int STREAM_HEIGHT = 32_768;
    private static final long STREAM_PIXELS = 24_000_000L;
    static final int STRIP_ROWS = 192;

    final int width;
    final int height;
    final float scale;
    final boolean streamed;

    private QuoteExportSize(int width, int height, double scale, boolean streamed) {
        this.width = width;
        this.height = height;
        this.scale = (float) scale;
        this.streamed = streamed;
    }

    static QuoteExportSize forView(int width, int height, long bitmapPixels) {
        long pixels = (long) width * height;
        double scale = Math.max(1.0, TARGET_WIDTH / (double) width);
        scale = Math.min(scale, Math.sqrt(STREAM_PIXELS / (double) pixels));
        scale = Math.min(scale, BITMAP_SIDE / (double) width);
        scale = Math.min(scale, STREAM_HEIGHT / (double) height);
        int outputWidth = Math.max(1, (int) (width * scale));
        int outputHeight = Math.max(1, (int) (height * scale));
        boolean streamed = (long) outputWidth * outputHeight > bitmapPixels || outputHeight > BITMAP_SIDE;
        return new QuoteExportSize(outputWidth, outputHeight, scale, streamed);
    }
}
