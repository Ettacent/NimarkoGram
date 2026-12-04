/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.utils.twidget;

import android.content.Context;

import java.nio.charset.StandardCharsets;

abstract class WidgetEngine {
    static volatile boolean conformance;
    static volatile byte[] limits;

    static WidgetEngine current() {
        return WidgetRemoteEngine.INSTANCE;
    }

    static void conformance(boolean enabled) {
        conformance = enabled;
    }

    static void limits(byte[] json) {
        limits = json;
    }

    abstract long create(Context context, String html, String theme, float width, float density, int cpuMultiplier,
            String locale, String storage, String sdk, String stoppedLabel, boolean visible, WidgetSandboxBackend backend)
            throws Exception;

    abstract void destroy(long session);

    abstract void visible(long session, boolean visible);

    abstract void theme(long session, byte[] theme);

    abstract void width(long session, float width);

    abstract void data(long session, byte[] data);

    abstract void safeArea(long session, byte[] area);

    abstract void answerRequest(long session, long request, int failure, byte[] result);

    abstract void repaint(long session);

    abstract void tick(long session, float timeMs, boolean frame, boolean animate, boolean paint);

    abstract void touch(long session, int action, float x, float y, int pointer, boolean primary, boolean mouse,
            int modifiers, int button);

    abstract void hover(long session, int action, float x, float y, int modifiers);

    void hung(long session) {}

    static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
