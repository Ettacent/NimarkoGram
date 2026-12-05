/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.icons.icon_replaces;

import java.util.HashMap;
import java.util.HashSet;

public abstract class BaseIconReplace {

    protected final HashMap<Integer, Integer> replaces = new HashMap<>();

    protected final HashSet<Integer> noTint = new HashSet<>();

    protected final void addAlias(int stock, int existing) {
        Integer replacement = replaces.get(existing);
        if (replacement != null && replaces.putIfAbsent(stock, replacement) == null) {
            if (noTint.contains(existing)) {
                noTint.add(stock);
            }
        }
    }
    public final int wrap(int id) {
        Integer mapped = replaces.get(id);
        return mapped != null ? mapped : id;
    }

    public final boolean isNoTint(int id) {
        return noTint.contains(id);
    }

    public final HashMap<Integer, Integer> getReplaces() {
        return replaces;
    }
}
