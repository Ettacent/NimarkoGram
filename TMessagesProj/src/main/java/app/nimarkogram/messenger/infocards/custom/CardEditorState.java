/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Objects;

final class CardEditorState {
    enum TestStatus { IDLE, RUNNING, VALUE, ERROR }

    private int testGeneration;
    TestStatus testStatus = TestStatus.IDLE;
    String result;

    int beginTest() {
        testStatus = TestStatus.RUNNING;
        result = null;
        return ++testGeneration;
    }

    boolean finishTest(int generation, String value, boolean failed) {
        if (generation != testGeneration || testStatus != TestStatus.RUNNING) {
            return false;
        }
        testStatus = failed ? TestStatus.ERROR : TestStatus.VALUE;
        result = value;
        return true;
    }

    void clearTest() {
        ++testGeneration;
        testStatus = TestStatus.IDLE;
        result = null;
    }

    static boolean sameDefinition(UserCard first, UserCard second) {
        return first != null && second != null
                && first.id == second.id && first.palette == second.palette
                && first.matchPalette == second.matchPalette
                && Objects.equals(first.title, second.title) && Objects.equals(first.url, second.url)
                && Objects.equals(first.path, second.path) && Objects.equals(first.suffix, second.suffix)
                && Objects.equals(first.match, second.match);
    }

    static boolean matches(String match, String value) {
        return match != null && !match.isEmpty() && match.equals(value);
    }

    static String sourceHost(String url) {
        try {
            URI uri = new URI(url.trim());
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null || host.indexOf('.') < 0
                    || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                    || uri.getRawQuery() != null || (uri.getPort() != -1 && uri.getPort() != 443)) {
                return null;
            }
            return host.toLowerCase(Locale.ROOT);
        } catch (URISyntaxException ignored) {
            return null;
        }
    }
}
