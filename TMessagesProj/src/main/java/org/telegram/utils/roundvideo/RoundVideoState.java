package org.telegram.utils.roundvideo;

public final class RoundVideoState {

    public static final int PRIMARY = 0;
    public static final int SECONDARY = 1;
    public static final int MAX_DRAWS = 3;

    public final float[] shape = new float[RoundVideoShapes.COUNT];

    public final Layer[] layers = {new Layer(), new Layer()};
    public final int[] drawLayer = new int[MAX_DRAWS];
    public final float[] drawAlpha = new float[MAX_DRAWS];
    public int drawCount;

    final float[] scratchPrimary = new float[4];
    final float[] scratchSecondary = new float[4];
    final float[] scratchScalar = new float[1];
    final float[] scratchPip = new float[2];
    final float[] scratchWindow = new float[3];
    final float[] scratchGrower = new float[3];
    final float[] scratchShrinker = new float[3];

    public static final class Layer {
        public float srcLeft, srcTop, srcRight, srcBottom;
        public float cx, cy, size;
        public final float[] shape = new float[RoundVideoShapes.COUNT];
        public float window;

        public void cropSquare(float width, float height, float seamInset, float[] out) {
            float l = srcLeft * width, t = srcTop * height, r = srcRight * width, b = srcBottom * height;
            if (srcLeft > 0) l += seamInset;
            if (srcTop > 0) t += seamInset;
            if (srcRight < 1) r -= seamInset;
            if (srcBottom < 1) b -= seamInset;
            final float side = Math.max(1e-3f, Math.min(r - l, b - t));
            out[0] = (l + r - side) / 2;
            out[1] = (t + b - side) / 2;
            out[2] = side;
        }

        public boolean hasSource() {
            return size > 0 && srcRight > srcLeft && srcBottom > srcTop;
        }

        void set(Layer o) {
            srcLeft = o.srcLeft;
            srcTop = o.srcTop;
            srcRight = o.srcRight;
            srcBottom = o.srcBottom;
            cx = o.cx;
            cy = o.cy;
            size = o.size;
            System.arraycopy(o.shape, 0, shape, 0, shape.length);
            window = o.window;
        }

        boolean same(Layer o) {
            if (srcLeft != o.srcLeft || srcTop != o.srcTop || srcRight != o.srcRight || srcBottom != o.srcBottom
                    || cx != o.cx || cy != o.cy || size != o.size || window != o.window) {
                return false;
            }
            for (int i = 0; i < shape.length; i++) {
                if (shape[i] != o.shape[i]) {
                    return false;
                }
            }
            return true;
        }

        void setShape(float[] weights, float amount) {
            for (int i = 0; i < RoundVideoShapes.COUNT; i++) {
                shape[i] = (i == RoundVideoShapes.CIRCLE ? 1 - amount : 0) + weights[i] * amount;
            }
        }
    }

    void clearDraws() {
        drawCount = 0;
    }

    void addDraw(int layer, float alpha) {
        if (alpha > 0 && layers[layer].hasSource() && drawCount < MAX_DRAWS) {
            drawLayer[drawCount] = layer;
            drawAlpha[drawCount] = Math.min(1, alpha);
            drawCount++;
        }
    }

    public boolean isDrawn(int layer) {
        for (int k = 0; k < drawCount; k++) {
            if (drawLayer[k] == layer) {
                return true;
            }
        }
        return false;
    }

    public void set(RoundVideoState o) {
        System.arraycopy(o.shape, 0, shape, 0, shape.length);
        layers[0].set(o.layers[0]);
        layers[1].set(o.layers[1]);
        System.arraycopy(o.drawLayer, 0, drawLayer, 0, MAX_DRAWS);
        System.arraycopy(o.drawAlpha, 0, drawAlpha, 0, MAX_DRAWS);
        drawCount = o.drawCount;
    }

    public boolean same(RoundVideoState o) {
        for (int i = 0; i < shape.length; i++) {
            if (shape[i] != o.shape[i]) {
                return false;
            }
        }
        if (drawCount != o.drawCount) {
            return false;
        }
        for (int k = 0; k < drawCount; k++) {
            if (drawLayer[k] != o.drawLayer[k] || drawAlpha[k] != o.drawAlpha[k]) {
                return false;
            }
        }
        return layers[0].same(o.layers[0]) && layers[1].same(o.layers[1]);
    }

    public void setDefault(int frameWidth, int frameHeight) {
        for (int i = 0; i < shape.length; i++) {
            shape[i] = i == RoundVideoShapes.CIRCLE ? 1 : 0;
        }
        final Layer main = layers[PRIMARY];
        RoundVideoTimeline.centredSquare(frameWidth, frameHeight, main);
        main.cx = main.cy = 0.5f;
        main.size = 1;
        main.window = 0;
        System.arraycopy(shape, 0, main.shape, 0, shape.length);
        final Layer pip = layers[SECONDARY];
        pip.srcLeft = pip.srcTop = pip.srcRight = pip.srcBottom = 0;
        pip.size = 0;
        pip.window = 0;
        clearDraws();
        addDraw(PRIMARY, 1);
    }
}
