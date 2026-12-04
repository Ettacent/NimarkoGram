/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

final class CardData {
    static final int VERSION = 1;
    static final int MAX_TEMPLATE = 4096;
    static final int MAX_SCALAR = 256;
    private static final int MAX_DEPTH = 24;
    private static final int MAX_PATH = 160;
    private static final int MAX_STEPS = 12;
    private static final Pattern KEY = Pattern.compile("[\\p{L}\\p{M}\\p{N}_$-]+");
    private static final Pattern INDEX = Pattern.compile("[0-9]{1,9}");

    static UserCard normalize(UserCard card, int id) {
        if (card == null || card.id < 0 || card.id > 0 && card.id < UserCards.FIRST_ID) {
            throw UserCards.invalid(UserCards.Problem.CARD);
        }
        String title = text(card.title, 64, UserCards.Problem.TITLE).trim();
        if (title.isEmpty()) throw UserCards.invalid(UserCards.Problem.TITLE);
        String url = CardEndpoint.normalize(card.url);
        String path = path(card.path);
        String suffix = text(card.suffix, 24, UserCards.Problem.SUFFIX);
        String match = text(card.match, MAX_SCALAR, UserCards.Problem.MATCH);
        if (card.palette < 0 || card.palette > 4 || card.matchPalette < 0 || card.matchPalette > 4) {
            throw UserCards.invalid(UserCards.Problem.PALETTE);
        }
        return new UserCard(id, title, url, path, suffix, card.palette, match, card.matchPalette, null);
    }

    static String path(String input) {
        String path = text(input, MAX_PATH, UserCards.Problem.PATH).trim();
        if (path.isEmpty() || "$status".equals(path)) return path;
        String[] steps = path.split("\\.", -1);
        if (steps.length > MAX_STEPS) throw UserCards.invalid(UserCards.Problem.PATH);
        for (String step : steps) {
            if (!KEY.matcher(step).matches()) throw UserCards.invalid(UserCards.Problem.PATH);
        }
        return path;
    }

    private static String text(String value, int max, UserCards.Problem problem) {
        if (!isText(value, max)) throw UserCards.invalid(problem);
        return value;
    }

    private static boolean isText(String value, int max) {
        if (value == null || value.length() > max) return false;
        for (int i = 0; i < value.length();) {
            int code = value.codePointAt(i);
            int type = Character.getType(code);
            if (Character.isISOControl(code) || type == Character.SURROGATE
                    || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR
                    || type == Character.FORMAT && code != 0x200c && code != 0x200d) {
                return false;
            }
            i += Character.charCount(code);
        }
        return true;
    }

    static JsonReader reader(String raw) {
        JsonReader in = new JsonReader(new StringReader(raw));
        in.setStrictness(Strictness.STRICT);
        return in;
    }

    static void end(JsonReader in) throws IOException {
        if (in.peek() != JsonToken.END_DOCUMENT) throw malformed();
    }

    static String readString(JsonReader in) throws IOException {
        if (in.peek() != JsonToken.STRING) throw malformed();
        return in.nextString();
    }

    static long readInteger(JsonReader in) throws IOException {
        if (in.peek() != JsonToken.NUMBER) throw malformed();
        try {
            return Long.parseLong(in.nextString());
        } catch (NumberFormatException e) {
            throw malformed();
        }
    }

    private static int readInt(JsonReader in) throws IOException {
        long value = readInteger(in);
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) throw malformed();
        return (int) value;
    }

    static UserCard importDraft(String raw) {
        if (raw == null || raw.length() > MAX_TEMPLATE) throw UserCards.invalid(UserCards.Problem.TEMPLATE);
        try (JsonReader in = reader(raw)) {
            UserCard card = readCard(in, false);
            end(in);
            return card;
        } catch (IOException | IllegalStateException e) {
            throw UserCards.invalid(UserCards.Problem.TEMPLATE);
        }
    }

    static String share(UserCard card) {
        UserCard normalized = normalize(card, 0);
        StringWriter out = new StringWriter();
        try (JsonWriter writer = new JsonWriter(out)) {
            writer.setHtmlSafe(true);
            writeCard(writer, normalized, false);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return out.toString();
    }

    static void writeCard(JsonWriter out, UserCard card, boolean saved) throws IOException {
        out.beginObject();
        if (saved) {
            out.name("id").value(card.id);
        } else {
            out.name("version").value(VERSION);
        }
        out.name("title").value(card.title);
        out.name("url").value(card.url);
        out.name("path").value(card.path);
        out.name("suffix").value(card.suffix);
        out.name("palette").value(card.palette);
        out.name("match").value(card.match);
        out.name("matchPalette").value(card.matchPalette);
        out.endObject();
    }

    static UserCard readCard(JsonReader in, boolean saved) throws IOException {
        int id = 0;
        int palette = -1;
        int matchPalette = -1;
        String title = null, url = null, path = null, suffix = null, match = null;
        Set<String> fields = new HashSet<>();
        in.beginObject();
        while (in.hasNext()) {
            String name = in.nextName();
            if (!fields.add(name)) throw malformed();
            switch (name) {
                case "version":
                    if (saved || readInteger(in) != VERSION) throw malformed();
                    break;
                case "id":
                    if (!saved || (id = readInt(in)) < UserCards.FIRST_ID) throw malformed();
                    break;
                case "title": title = readString(in); break;
                case "url": url = readString(in); break;
                case "path": path = readString(in); break;
                case "suffix": suffix = readString(in); break;
                case "palette": palette = readInt(in); break;
                case "match": match = readString(in); break;
                case "matchPalette": matchPalette = readInt(in); break;
                default: throw malformed();
            }
        }
        in.endObject();
        if (fields.size() != 8) throw malformed();
        return normalize(new UserCard(id, title, url, path, suffix, palette, match, matchPalette, null), id);
    }

    static String scalar(String raw, String path) throws IOException {
        String[] steps = path.isEmpty() ? new String[0] : path.split("\\.");
        try (JsonReader in = reader(raw)) {
            String result = find(in, steps, 0, 0);
            end(in);
            if (!isText(result, MAX_SCALAR)) throw malformed();
            return result;
        } catch (IllegalStateException e) {
            throw malformed();
        }
    }

    private static String find(JsonReader in, String[] steps, int step, int depth) throws IOException {
        boolean selected = step == steps.length;
        String result = null;
        switch (in.peek()) {
            case BEGIN_OBJECT:
                if (depth >= MAX_DEPTH) throw malformed();
                in.beginObject();
                boolean foundKey = false;
                while (in.hasNext()) {
                    String key = in.nextName();
                    boolean matches = step >= 0 && !selected && key.equals(steps[step]);
                    if (matches && foundKey) throw malformed();
                    String value = find(in, steps, matches ? step + 1 : -1, depth + 1);
                    if (matches) {
                        foundKey = true;
                        result = value;
                    }
                }
                in.endObject();
                return result;
            case BEGIN_ARRAY:
                if (depth >= MAX_DEPTH) throw malformed();
                int index = -1;
                if (step >= 0 && !selected && INDEX.matcher(steps[step]).matches()) {
                    index = Integer.parseInt(steps[step]);
                }
                in.beginArray();
                for (int i = 0; in.hasNext(); i++) {
                    String value = find(in, steps, i == index ? step + 1 : -1, depth + 1);
                    if (i == index) result = value;
                }
                in.endArray();
                return result;
            case STRING:
            case NUMBER:
                if (selected) return in.nextString();
                in.skipValue();
                return null;
            case BOOLEAN:
                boolean value = in.nextBoolean();
                return selected ? Boolean.toString(value) : null;
            case NULL:
                in.nextNull();
                return selected ? "null" : null;
            default:
                throw malformed();
        }
    }

    private static IOException malformed() {
        return new IOException("Invalid card JSON");
    }

    private CardData() {}
}
