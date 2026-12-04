/* Modifications Copyright (C) 2026 Ettacent */
/*
 * Portions from Telegram for Android, UsersSelectActivity.
 * GNU GPL v. 2 or later.
 * Copyright Nikolai Kudashov, 2013-2018.
 */
package org.telegram.messenger;

public final class LocalPeerSearch {
    public record Match(String query, boolean byUsername) {}

    private final String[] terms;

    public LocalPeerSearch(String query) {
        String primary = query.trim().toLowerCase();
        if (primary.isEmpty()) {
            terms = new String[0];
        } else {
            String transliterated = transliteration(primary);
            terms = transliterated == null ? new String[]{primary} : new String[]{primary, transliterated};
        }
    }

    public boolean isEmpty() {
        return terms.length == 0;
    }

    public Match match(String name, String alternateName, String username) {
        if (isEmpty()) return null;
        String title = name == null ? null : name.toLowerCase();
        String transliterated = title == null ? null : transliteration(title);
        String alternate = alternateName == null ? null : alternateName.toLowerCase();
        String handle = username == null ? null : username.toLowerCase();
        for (String term : terms) {
            if (startsWord(title, term) || startsWord(transliterated, term) || startsWord(alternate, term)) {
                return new Match(term, false);
            }
            if (handle != null && handle.startsWith(term)) {
                return new Match(term, true);
            }
        }
        return null;
    }

    private static boolean startsWord(String name, String term) {
        return name != null && (name.startsWith(term) || name.contains(" " + term));
    }

    private static String transliteration(String text) {
        String value = LocaleController.getInstance().getTranslitString(text);
        return value.isEmpty() || value.equals(text) ? null : value;
    }
}
