/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

import org.telegram.messenger.ApplicationLoader;

final class CardNetworkPolicy {
    static boolean allowed() {
        return ApplicationLoader.applicationContext != null;
    }

    private CardNetworkPolicy() {}
}
