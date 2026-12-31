/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LanguageDetector;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.TranslateController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class NewsTranslator {
    public static final int STATE_NONE = 0, STATE_TRANSLATING = 1, STATE_TRANSLATED = 2, STATE_ORIGINAL = 3;
    public static final String UNKNOWN = "?";

    private static final int BATCH = 20, BATCH_CHARS = 32000;
    private static final int GROUPING_DELAY = 80;

    private final int account;
    private Utilities.Callback<TLRPC.Message> onChanged;
    private final HashMap<String, String> languages = new HashMap<>();
    private final java.util.HashMap<String, ArrayList<Runnable>> detecting = new java.util.HashMap<>();
    private final HashSet<String> translating = new HashSet<>();
    private final HashSet<String> untranslatable = new HashSet<>();
    private final ArrayList<Batch> sending = new ArrayList<>();

    private static class Batch {
        final ArrayList<TLRPC.Message> posts;
        final String[] keys;
        final HashSet<String> live = new HashSet<>();
        int requestId;
        Runnable timeout;

        Batch(ArrayList<TLRPC.Message> posts, String to) {
            this.posts = posts;
            keys = new String[posts.size()];
            for (int i = 0; i < posts.size(); i++) live.add(keys[i] = cacheKey(posts.get(i), to));
        }
    }
    private final HashSet<String> shownOriginal = new HashSet<>();
    private record QueuedPost(TLRPC.Message message, String cacheKey, int length) {}
    private final ArrayList<QueuedPost> queue = new ArrayList<>();
    private Runnable flush;
    private int queuedChars;
    private boolean stopped;

    private final Cache cache;

    private java.util.function.BooleanSupplier visible;

    public NewsTranslator(int account, Utilities.Callback<TLRPC.Message> onChanged) {
        this(account, onChanged, () -> true);
    }

    NewsTranslator(int account, Utilities.Callback<TLRPC.Message> onChanged, java.util.function.BooleanSupplier visible) {
        this.visible = visible;
        cache = Cache.get(account);
        this.account = account;
        this.onChanged = onChanged;
        cache.load(this, null, null);
    }

    public static boolean isActive(int account) {
        return NewsSettings.isTranslateEnabled(account) && MessagesController.getInstance(account).newsTranslationAllowed();
    }

    public static String target(int account) {
        String picked = NewsSettings.getTranslateTarget(account);
        if (!TextUtils.isEmpty(picked)) return normalize(picked);
        String lang = TranslateController.currentLanguage();
        return lang == null ? "en" : normalize(lang);
    }

    static String key(TLRPC.Message m) {
        return MessageObject.getDialogId(m) + "_" + m.id + "_" + m.edit_date;
    }

    private static String cacheKey(TLRPC.Message m, String to) {
        return key(m) + ">" + to;
    }

    static String normalize(String lang) {
        if (lang == null) return "";
        lang = lang.toLowerCase();
        int cut = lang.indexOf('-');
        if (cut < 0) cut = lang.indexOf('_');
        return cut > 0 ? lang.substring(0, cut) : lang;
    }

    private static boolean hasText(TLRPC.Message m) {
        return m != null && m.id > 0 && !TextUtils.isEmpty(m.message);
    }


    public int state(TLRPC.Message m) {
        if (!cache.owner.current(account) || !hasText(m) || !isActive(account)) return STATE_NONE;
        final String to = target(account), k = key(m);
        final boolean translated = hasTranslation(m, to);
        if (isSkipped(languages.get(k))) return STATE_NONE;
        if (translated) return shownOriginal.contains(k) ? STATE_ORIGINAL : STATE_TRANSLATED;
        String lang = languages.get(k);
        if (lang == null) return STATE_NONE;
        if (!wanted(lang, to) || untranslatable.contains(cacheKey(m, to)) || stopped) return STATE_NONE;
        return STATE_TRANSLATING;
    }

    public String sourceLanguage(TLRPC.Message m) {
        if (m == null) return null;
        String lang = languages.get(key(m));
        if (TextUtils.isEmpty(lang) && m.originalLanguage != null) lang = normalize(m.originalLanguage);
        return TextUtils.isEmpty(lang) ? null : lang;
    }

    public void toggleOriginal(TLRPC.Message m) {
        if (onChanged == null) return;
        final String k = key(m);
        if (!shownOriginal.remove(k)) shownOriginal.add(k);
        onChanged.run(m);
    }

    private boolean hasTranslation(TLRPC.Message m, String to) {
        if (m.translatedText != null && to.equals(m.translatedToLanguage) && !TextUtils.isEmpty(m.translatedText.text)) return true;
        Translation cached = cache.get(cacheKey(m, to));
        if (cached == null) return false;
        m.translatedText = cached.text;
        m.translatedToLanguage = to;
        if (!TextUtils.isEmpty(cached.from) && languages.get(key(m)) == null) languages.put(key(m), cached.from);
        return true;
    }

    private boolean isSkipped(String lang) {
        if (TextUtils.isEmpty(lang)) return false;
        java.util.HashSet<String> skip = NewsSettings.getSkippedLanguages(account);
        return skip != null && skip.contains(lang);
    }

    private boolean wanted(String lang, String to) {
        if (lang == null || lang.isEmpty() || "und".equals(lang) || lang.equals(to)) return false;
        java.util.HashSet<String> skip = NewsSettings.getSkippedLanguages(account);
        return skip == null || !skip.contains(lang);
    }


    public void check(TLRPC.Message m) {
        if (!hasText(m) || !isActive(account) || stopped) return;
        final String revision = key(m);
        cache.load(this, revision, () -> detect(m, () -> {
            if (!revision.equals(key(m)) || !isActive(account) || stopped) return;
            final String to = target(account);
            if (hasTranslation(m, to)) {
                onChanged.run(m);
                return;
            }
            final String ck = cacheKey(m, to);
            if (!wanted(languages.get(key(m)), to) || untranslatable.contains(ck) || translating.contains(ck)) return;
            translating.add(ck);
            queue.add(new QueuedPost(m, ck, m.message.length()));
            onChanged.run(m);
            queuedChars += m.message.length();
            if (queue.size() >= BATCH || queuedChars >= BATCH_CHARS) {
                if (flush != null) AndroidUtilities.cancelRunOnUIThread(flush);
                flush();
            } else if (flush == null) {
                AndroidUtilities.runOnUIThread(flush = this::flush, GROUPING_DELAY);
            }
        }));
    }

    public void detectAhead(TLRPC.Message m) {
        if (!hasText(m) || !isActive(account) || stopped) return;
        final String k = key(m);
        if (languages.containsKey(k) || detecting.containsKey(k)) return;
        cache.load(this, k, () -> {
            if (hasTranslation(m, target(account))) {
                onChanged.run(m);
                return;
            }
            detect(m, () -> onChanged.run(m));
        });
    }

    private void detect(TLRPC.Message m, Runnable then) {
        final String k = key(m);
        if (languages.containsKey(k)) {
            then.run();
            return;
        }
        ArrayList<Runnable> waiting = detecting.get(k);
        if (waiting != null) {
            waiting.add(then);
            return;
        }
        if (m.originalLanguage != null) {
            languages.put(k, normalize(m.originalLanguage));
            then.run();
            return;
        }
        final String to = target(account);
        final ArrayList<Runnable> all = new ArrayList<>();
        final Utilities.Callback<String> done = result -> {
            if (detecting.get(k) != all || !cache.owner.current(account)) return;
            if (!k.equals(key(m))) {
                detecting.remove(k);
                return;
            }
            String lang = normalize(result);
            if ((lang.isEmpty() || "und".equals(lang)) && mostlyOtherScript(m.message, to)) {
                lang = scriptLanguage(m.message);
            }
            languages.put(k, lang);
            detecting.remove(k);
            for (Runnable r : all) {
                if (onChanged == null) break;
                r.run();
            }
        };
        all.add(then);
        detecting.put(k, all);
        try {
            LanguageDetector.detectLanguage(m.message,
                result -> AndroidUtilities.runOnUIThread(() -> done.run(result)),
                error -> AndroidUtilities.runOnUIThread(() -> done.run("")));
        } catch (Exception e) {
            done.run("");
        }
    }

    private static String scriptLanguage(String text) {
        int cyrillic = 0, arabic = 0, han = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isLetter(c)) continue;
            Character.UnicodeScript script = Character.UnicodeScript.of(c);
            if (script == Character.UnicodeScript.CYRILLIC) cyrillic++;
            else if (script == Character.UnicodeScript.ARABIC) arabic++;
            else if (script == Character.UnicodeScript.HAN) han++;
        }
        int top = Math.max(cyrillic, Math.max(arabic, han));
        if (top == 0) return UNKNOWN;
        return top == cyrillic ? "ru" : top == arabic ? "ar" : "zh";
    }

    private static boolean mostlyOtherScript(String text, String to) {
        int latin = 0, other = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isLetter(c)) continue;
            if (Character.UnicodeScript.of(c) == Character.UnicodeScript.LATIN) latin++; else other++;
        }
        boolean latinTarget = !"ru".equals(to) && !"uk".equals(to) && !"ar".equals(to) && !"fa".equals(to) && !"zh".equals(to) && !"ja".equals(to) && !"ko".equals(to);
        int total = latin + other;
        return total >= 8 && (latinTarget ? other > total * .5f : latin > total * .5f);
    }

    private void flush() {
        flush = null;
        if (!cache.owner.current(account)) return;
        queuedChars = 0;
        final String to = target(account);
        ArrayList<TLRPC.Message> posts = new ArrayList<>(queue.size());
        boolean active = !stopped && visible.getAsBoolean() && isActive(account);
        for (QueuedPost queued : queue) {
            TLRPC.Message m = queued.message;
            if (active && queued.cacheKey.equals(cacheKey(m, to))
                    && wanted(languages.get(key(m)), to)
                    && app.nimarkogram.messenger.feed.NativeFeedSources.allowsNews(account, MessageObject.getDialogId(m), false)) {
                posts.add(m);
            } else {
                translating.remove(queued.cacheKey);
            }
        }
        queue.clear();
        for (ArrayList<TLRPC.Message> batch : batches(posts)) send(batch, to);
    }

    private static ArrayList<ArrayList<TLRPC.Message>> batches(List<TLRPC.Message> posts) {
        ArrayList<ArrayList<TLRPC.Message>> result = new ArrayList<>();
        ArrayList<TLRPC.Message> batch = new ArrayList<>();
        int chars = 0;
        for (TLRPC.Message m : posts) {
            int length = m.message == null ? 0 : m.message.length();
            if (!batch.isEmpty() && (batch.size() >= BATCH || chars + length > BATCH_CHARS)) {
                result.add(batch);
                batch = new ArrayList<>();
                chars = 0;
            }
            batch.add(m);
            chars += length;
        }
        if (!batch.isEmpty()) result.add(batch);
        return result;
    }

    private void send(ArrayList<TLRPC.Message> posts, String to) {
        final Batch batch = new Batch(posts, to);
        TLMethod_feed_translatePosts req = new TLMethod_feed_translatePosts();
        for (TLRPC.Message m : posts) {
            translating.add(cacheKey(m, to));
            TLGen_InputFeedPost_inputFeedPost post = new TLGen_InputFeedPost_inputFeedPost();
            post.peer = MessagesController.getInstance(account).getInputPeer(MessageObject.getDialogId(m));
            post.msg_id = m.id;
            req.posts.add(post);
        }
        req.to_lang = to;
        sending.add(batch);
        batch.timeout = () -> {
            if (!sending.contains(batch)) return;
            if (batch.requestId > 0) ConnectionsManager.getInstance(account).cancelRequest(batch.requestId, true);
            finishBatch(batch, to, null, null);
        };
        AndroidUtilities.runOnUIThread(batch.timeout, 30_000L);
        batch.requestId = ConnectionsManager.getInstance(account).sendRequest(req, new ConnectionsManager.RequestDelegateWithCancellation() {
            @Override public void run(TLObject response, TLRPC.TL_error error) {
                AndroidUtilities.runOnUIThread(() -> finishBatch(batch, to, response, error));
            }

            @Override public void onCancelled() {
                run(null, null);
            }
        });
    }

    private void finishBatch(Batch batch, String to, TLObject response, TLRPC.TL_error error) {
        if (!sending.remove(batch)) return;
        AndroidUtilities.cancelRunOnUIThread(batch.timeout);
        if (!cache.owner.current(account) || !isActive(account) || !to.equals(target(account))) {
            translating.removeAll(batch.live);
            return;
        }
        ArrayList<TLRPC.Message> posts = batch.posts;
        ArrayList<TLRPC.TL_textWithEntities> result = response instanceof TLGen_messages_TranslatedText ? ((TLGen_messages_TranslatedText) response).result : null;
        if (error != null) {
            FileLog.d("news translate: " + error.text);
            if (error.text != null && (error.text.contains("QUOTA") || error.text.contains("PREMIUM") || error.text.contains("FLOOD"))) stopped = true;
        }
        for (int i = 0; i < posts.size(); i++) {
            final String ck = batch.keys[i];
            if (!batch.live.contains(ck)) continue;
            TLRPC.Message m = posts.get(i);
            translating.remove(ck);
            if (!ck.equals(cacheKey(m, to)) || isSkipped(languages.get(key(m)))) continue;
            if (!app.nimarkogram.messenger.feed.NativeFeedSources.allowsNews(account, MessageObject.getDialogId(m), false)) continue;
            TLRPC.TL_textWithEntities text = result != null && i < result.size() ? result.get(i) : null;
            if (text == null || TextUtils.isEmpty(text.text) || TextUtils.equals(text.text, m.message)) {
                untranslatable.add(ck);
            } else {
                m.translatedText = text;
                m.translatedToLanguage = to;
                cache.put(ck, languages.get(key(m)), text);
            }
            onChanged.run(m);
        }
    }

    public void retain(java.util.Set<String> present) {
        cache.waiting.removeIf(w -> w.reader == this && !present.contains(w.key));
        detecting.entrySet().removeIf(entry -> {
            if (present.contains(entry.getKey())) return false;
            entry.getValue().clear();
            return true;
        });
        final String to = target(account);
        for (int i = queue.size() - 1; i >= 0; i--) {
            QueuedPost queued = queue.get(i);
            if (present.contains(key(queued.message)) && queued.cacheKey.equals(cacheKey(queued.message, to))) continue;
            queue.remove(i);
            translating.remove(queued.cacheKey);
            queuedChars -= queued.length;
        }
        if (queue.isEmpty()) {
            queuedChars = 0;
            if (flush != null) {
                AndroidUtilities.cancelRunOnUIThread(flush);
                flush = null;
            }
        }
        for (int b = sending.size() - 1; b >= 0; b--) {
            Batch batch = sending.get(b);
            for (int i = 0; i < batch.posts.size(); i++) {
                final String ck = batch.keys[i];
                if (!batch.live.contains(ck) || present.contains(key(batch.posts.get(i)))) continue;
                batch.live.remove(ck);
                translating.remove(ck);
            }
            if (batch.live.isEmpty()) {
                AndroidUtilities.cancelRunOnUIThread(batch.timeout);
                sending.remove(b);
                ConnectionsManager.getInstance(account).cancelRequest(batch.requestId, true);
            }
        }
    }

    void close() {
        if (onChanged == null) return;
        onChanged = null;
        visible = null;
        stopped = true;
        retain(java.util.Collections.emptySet());
        languages.clear();
        shownOriginal.clear();
        translating.clear();
        untranslatable.clear();
    }


    private static class Translation {
        String from;
        TLRPC.TL_textWithEntities text;
    }

    private static class Cache {
        private static final int MAX = 600;
        private static final Cache[] instances = new Cache[UserConfig.MAX_ACCOUNT_COUNT];

        static Cache get(int account) {
            if (instances[account] == null || !instances[account].owner.current(account)) instances[account] = new Cache(account);
            return instances[account];
        }

        private final int account;
        private final LinkedHashMap<String, Translation> entries = new LinkedHashMap<String, Translation>(64, .75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Translation> eldest) {
                return size() > MAX;
            }
        };
        private boolean loaded, loading;
        private record Waiter(NewsTranslator reader, String key, Runnable action) {}
        private final ArrayList<Waiter> waiting = new ArrayList<>();
        private Runnable save;

        private final NewsSettings.Owner owner;

        private Cache(int account) {
            owner = NewsSettings.Owner.capture(account);
            this.account = account;
        }

        private File file() {
            return new File(ApplicationLoader.getFilesDirFixed(), owner.key("news_translations_" + account) + ".dat");
        }

        void load(NewsTranslator reader, String postKey, Runnable then) {
            if (!owner.current(account)) return;
            if (loaded) {
                if (then != null) then.run();
                return;
            }
            if (then != null) waiting.add(new Waiter(reader, postKey, then));
            if (loading) return;
            loading = true;
            Utilities.globalQueue.postRunnable(() -> {
                final LinkedHashMap<String, Translation> read = new LinkedHashMap<>();
                try {
                    File f = file();
                    if (f.exists()) {
                        SerializedData data = new SerializedData(f);
                        int version = data.readInt32(false);
                        int count = version == 1 ? data.readInt32(false) : 0;
                        for (int i = 0; i < count; i++) {
                            String key = data.readString(false);
                            Translation e = new Translation();
                            e.from = data.readString(false);
                            e.text = TLRPC.TL_textWithEntities.TLdeserialize(data, data.readInt32(false), false);
                            if (key != null && e.text != null) read.put(key, e);
                        }
                        data.cleanup();
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
                AndroidUtilities.runOnUIThread(() -> {
                    if (!owner.current(account)) {
                        waiting.clear();
                        return;
                    }
                    for (Map.Entry<String, Translation> e : read.entrySet()) if (!entries.containsKey(e.getKey())) entries.put(e.getKey(), e.getValue());
                    loaded = true;
                    loading = false;
                    ArrayList<Waiter> run = new ArrayList<>(waiting);
                    waiting.clear();
                    for (Waiter w : run) if (w.reader.onChanged != null) w.action.run();
                });
            });
        }

        Translation get(String key) {
            return entries.get(key);
        }

        void put(String key, String from, TLRPC.TL_textWithEntities text) {
            Translation e = new Translation();
            e.from = from == null ? "" : from;
            e.text = text;
            entries.put(key, e);
            if (save != null) AndroidUtilities.cancelRunOnUIThread(save);
            AndroidUtilities.runOnUIThread(save = this::save, 2000);
        }

        private void save() {
            save = null;
            if (!owner.current(account)) return;
            final ArrayList<Map.Entry<String, Translation>> copy = new ArrayList<>(entries.entrySet());
            Utilities.globalQueue.postRunnable(() -> {
                try {
                    SerializedData data = new SerializedData();
                    data.writeInt32(1);
                    data.writeInt32(copy.size());
                    for (Map.Entry<String, Translation> e : copy) {
                        data.writeString(e.getKey());
                        data.writeString(e.getValue().from);
                        e.getValue().text.serializeToStream(data);
                    }
                    File tmp = new File(file().getPath() + ".tmp");
                    try (FileOutputStream out = new FileOutputStream(tmp)) {
                        out.write(data.toByteArray());
                    }
                    data.cleanup();
                    if (!tmp.renameTo(file())) FileLog.d("news translations: can't save");
                } catch (Exception e) {
                    FileLog.e(e);
                }
            });
        }
    }
}
