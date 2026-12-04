/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import org.telegram.messenger.ApplicationLoader;

import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class UserCards {
    public static final int FIRST_ID = 10000;

    private static final int MAX_CARDS = 24;
    private static final int MAX_STORE = (MAX_CARDS + 1) * CardData.MAX_TEMPLATE;
    private static final String PREFS = "nm_custom_info_cards";
    private static final String STATE = "definitions";
    private static volatile Snapshot snapshot;
    private static SharedPreferences preferences;

    public enum Problem {
        CARD, TITLE, URL, PATH, SUFFIX, MATCH, PALETTE, TEMPLATE, DUPLICATE, LIMIT, STALE
    }

    public static final class ValidationException extends IllegalArgumentException {
        public final Problem problem;

        private ValidationException(Problem problem) {
            super(problem.name());
            this.problem = problem;
        }
    }

    public static final class StorageException extends IllegalStateException {
        private StorageException() {
            super("Custom card storage is unavailable");
        }
    }

    public static List<UserCard> all() {
        return Collections.unmodifiableList(new ArrayList<>(readSnapshot().cards.values()));
    }

    public static UserCard get(int id) {
        return readSnapshot().cards.get(id);
    }

    public static boolean isLoaded() {
        return snapshot != null;
    }

    public static boolean isAtCapacity() {
        return isAtCapacity(readSnapshot());
    }

    private static boolean isAtCapacity(Snapshot state) {
        return state.cards.size() >= MAX_CARDS || state.nextId > Integer.MAX_VALUE;
    }

    public static synchronized UserCard save(UserCard draft) {
        UserCard normalized = CardData.normalize(draft, draft == null ? 0 : draft.id);
        Snapshot old = state();
        int id = normalized.id;
        long nextId = old.nextId;
        if (id == 0) {
            if (isAtCapacity(old)) throw invalid(Problem.LIMIT);
            id = (int) nextId++;
        } else {
            UserCard previous = old.cards.get(id);
            if (previous == null || draft != previous && draft.original != previous) throw invalid(Problem.STALE);
            if (previous.sameDefinition(normalized)) return previous;
        }
        for (UserCard other : old.cards.values()) {
            if (other.id != id && other.sameDefinition(normalized)) throw invalid(Problem.DUPLICATE);
        }
        UserCard saved = new UserCard(id, normalized.title, normalized.url, normalized.path,
                normalized.suffix, normalized.palette, normalized.match, normalized.matchPalette, null);
        Map<Integer, UserCard> cards = new LinkedHashMap<>(old.cards);
        cards.put(id, saved);
        commit(old, cards, nextId);
        return saved;
    }

    public static synchronized void delete(int id) {
        Snapshot old = state();
        if (!old.cards.containsKey(id)) return;
        Map<Integer, UserCard> cards = new LinkedHashMap<>(old.cards);
        cards.remove(id);
        commit(old, cards, old.nextId);
    }

    public static UserCard importDraft(String json) {
        return CardData.importDraft(json);
    }

    public static String share(UserCard card) {
        return CardData.share(card);
    }

    public static long revision() {
        return readSnapshot().revision;
    }

    private static Snapshot readSnapshot() {
        Snapshot current = snapshot;
        if (current != null) return current;
        synchronized (UserCards.class) { return state(); }
    }

    static UserCard current(int id) {
        Snapshot current = snapshot;
        return id < FIRST_ID || current == null ? null : current.cards.get(id);
    }

    static ValidationException invalid(Problem problem) {
        return new ValidationException(problem);
    }

    private static Snapshot state() {
        if (snapshot != null) return snapshot;
        Context context = ApplicationLoader.applicationContext;
        if (context == null) throw new StorageException();
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String raw = prefs.getString(STATE, null);
            Snapshot loaded = raw == null ? new Snapshot(new LinkedHashMap<>(), FIRST_ID, 0, null) : decode(raw);
            preferences = prefs;
            snapshot = loaded;
            return loaded;
        } catch (IOException | RuntimeException e) {
            throw new StorageException();
        }
    }

    private static void commit(Snapshot old, Map<Integer, UserCard> cards, long nextId) {
        if (old.revision == Long.MAX_VALUE) throw new StorageException();
        long revision = old.revision + 1;
        String raw = encode(cards, nextId, revision);
        boolean committed = false;
        try {
            committed = preferences.edit().putString(STATE, raw).commit();
        } catch (RuntimeException ignored) {
        }
        if (!committed) {
            try {
                SharedPreferences.Editor restore = preferences.edit();
                if (old.raw == null) restore.remove(STATE);
                else restore.putString(STATE, old.raw);
                restore.commit();
            } catch (RuntimeException ignored) {
            }
            throw new StorageException();
        }
        snapshot = new Snapshot(cards, nextId, revision, raw);
    }

    private static String encode(Map<Integer, UserCard> cards, long nextId, long revision) {
        StringWriter out = new StringWriter();
        try (JsonWriter writer = new JsonWriter(out)) {
            writer.beginObject();
            writer.name("version").value(CardData.VERSION);
            writer.name("nextId").value(nextId);
            writer.name("revision").value(revision);
            writer.name("cards").beginArray();
            for (UserCard card : cards.values()) CardData.writeCard(writer, card, true);
            writer.endArray();
            writer.endObject();
        } catch (IOException e) {
            throw new StorageException();
        }
        return out.toString();
    }

    private static Snapshot decode(String raw) throws IOException {
        if (raw.length() > MAX_STORE) throw new IOException();
        try (JsonReader in = CardData.reader(raw)) {
            in.beginObject();
            expect(in, "version");
            if (CardData.readInteger(in) != CardData.VERSION) throw new IOException();
            expect(in, "nextId");
            long nextId = CardData.readInteger(in);
            expect(in, "revision");
            long revision = CardData.readInteger(in);
            if (nextId < FIRST_ID || nextId > (long) Integer.MAX_VALUE + 1 || revision < 0) {
                throw new IOException();
            }
            expect(in, "cards");
            Map<Integer, UserCard> cards = new LinkedHashMap<>();
            in.beginArray();
            while (in.hasNext()) {
                if (cards.size() >= MAX_CARDS) throw new IOException();
                UserCard card = CardData.readCard(in, true);
                if (card.id >= nextId || cards.put(card.id, card) != null) throw new IOException();
            }
            in.endArray();
            in.endObject();
            CardData.end(in);
            return new Snapshot(cards, nextId, revision, raw);
        }
    }

    private static void expect(JsonReader in, String name) throws IOException {
        if (!name.equals(in.nextName())) throw new IOException();
    }

    private static final class Snapshot {
        final Map<Integer, UserCard> cards;
        final long nextId, revision;
        final String raw;

        Snapshot(Map<Integer, UserCard> cards, long nextId, long revision, String raw) {
            this.cards = cards;
            this.nextId = nextId;
            this.revision = revision;
            this.raw = raw;
        }
    }

    private UserCards() {}
}
