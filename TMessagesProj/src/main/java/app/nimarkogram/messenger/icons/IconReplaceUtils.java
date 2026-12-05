/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.icons;

import java.util.HashMap;

public final class IconReplaceUtils {
    private IconReplaceUtils() {}

    public static HashMap<Integer, Integer> put(HashMap<Integer, Integer> map, int from, int to) {
        map.put(from, to);
        return map;
    }
}
