/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

public final class UserCard {
    public final int id, palette, matchPalette;
    public final String title, url, path, suffix, match;

    final UserCard original;

    public UserCard(int id, String title, String url, String path, String suffix,
                    int palette, String match, int matchPalette) {
        this(id, title, url, path, suffix, palette, match, matchPalette, UserCards.current(id));
    }

    UserCard(int id, String title, String url, String path, String suffix,
             int palette, String match, int matchPalette, UserCard original) {
        this.id = id;
        this.title = title;
        this.url = url;
        this.path = path;
        this.suffix = suffix;
        this.palette = palette;
        this.match = match;
        this.matchPalette = matchPalette;
        this.original = original;
    }

    public UserCard withChanges(String title, String url, String path, String suffix,
                                int palette, String match, int matchPalette) {
        UserCard source = original == null ? this : original;
        return new UserCard(id, title, url, path, suffix, palette, match, matchPalette, id == 0 ? null : source);
    }

    public int paletteFor(String value) {
        return match != null && !match.isEmpty() && match.equals(value) ? matchPalette : palette;
    }

    boolean sameDefinition(UserCard other) {
        return palette == other.palette && matchPalette == other.matchPalette
                && title.equals(other.title) && url.equals(other.url) && path.equals(other.path)
                && suffix.equals(other.suffix) && match.equals(other.match);
    }
}
