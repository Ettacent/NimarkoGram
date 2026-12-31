/* Modifications Copyright (C) 2026 Ettacent */


package app.nimarkogram.messenger.chats.filters;

import org.telegram.tlgen.*;
import java.util.Map;
import android.text.TextUtils;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import app.nimarkogram.messenger.AppConfig;

public class MessagesFilterHelper {

    public static final MessagesFilterHelper INSTANCE = new MessagesFilterHelper();

    private static final String EXCLUDED_LIST_KEY = "msgFiltersExcludedChats";

    private static final char[] OBFUSCATE_GLYPHS = {
            (char) 10252, (char) 10338, (char) 10385,
            (char) 10280, (char) 10277, (char) 10286, (char) 10321
    };

    private static final char[] TRANSLIT_KEYS;
    private static final char[] TRANSLIT_VALUES;
    static {

        char[][] pairs = {
                {'a', 1072}, {'@', 1072}, {'b', 1073}, {'c', 1089}, {231,  1089},
                {'d', 1076}, {'e', 1077}, {1105, 1077}, {233,  1077},
                {'f', 1092}, {'g', 1075}, {'h', 1093}, {'i', 1080}, {'1', 1080}, {'!', 1080},
                {'j', 1078}, {'k', 1082}, {'l', 1083}, {'m', 1084}, {'n', 1085},
                {'o', 1086}, {'0', 1086}, {'p', 1088}, {'q', 1082}, {'r', 1088},
                {'s', 1089}, {'$', 1089}, {'t', 1090}, {'7', 1090},
                {'u', 1091}, {'v', 1074}, {'w', 1074}, {'x', 1093}, {'y', 1091},
                {'z', 1079}, {'3', 1079},

                {1072,1072},{1073,1073},{1074,1074},{1075,1075},{1076,1076},
                {1077,1077},{1078,1078},{1079,1079},{1080,1080},{1081,1081},
                {1082,1082},{1083,1083},{1084,1084},{1085,1085},{1086,1086},
                {1087,1087},{1088,1088},{1089,1089},{1090,1090},{1091,1091},
                {1092,1092},{1093,1093},{1094,1094},{1095,1095},{1096,1096},
                {1097,1097},{1098,1098},{1099,1099},{1100,1100},{1101,1101},
                {1102,1102},{1103,1103}
        };
        TRANSLIT_KEYS = new char[pairs.length];
        TRANSLIT_VALUES = new char[pairs.length];
        for (int i = 0; i < pairs.length; i++) {
            TRANSLIT_KEYS[i] = pairs[i][0];
            TRANSLIT_VALUES[i] = pairs[i][1];
        }
    }

    private static int translitLookup(int c) {
        for (int i = 0; i < TRANSLIT_KEYS.length; i++) {
            if (TRANSLIT_KEYS[i] == c) return TRANSLIT_VALUES[i];
        }
        return c;
    }

    private static final class FoldedText {
        final String text;
        final int[] originalUtf16Offsets;

        FoldedText(String text, int[] originalUtf16Offsets) {
            this.text = text;
            this.originalUtf16Offsets = originalUtf16Offsets;
        }

        int originalOffset(int foldedUtf16Offset) {
            int index = Math.max(0, Math.min(foldedUtf16Offset, originalUtf16Offsets.length - 1));
            return originalUtf16Offsets[index];
        }
    }

    private static FoldedText foldForSearch(String source, boolean translit) {
        if (source == null || source.isEmpty()) return new FoldedText(source == null ? "" : source, new int[]{0});
        StringBuilder out = new StringBuilder(source.length());
        int[] offsets = new int[Math.max(4, source.length() * 2 + 1)];
        offsets[0] = 0;
        for (int originalStart = 0; originalStart < source.length();) {
            int codePoint = Character.codePointAt(source, originalStart);
            int originalEnd = originalStart + Character.charCount(codePoint);
            int foldedCodePoint = Character.toLowerCase(codePoint);
            if (translit) foldedCodePoint = translitLookup(foldedCodePoint);
            int foldedStart = out.length();
            out.appendCodePoint(foldedCodePoint);
            int foldedEnd = out.length();
            if (foldedEnd >= offsets.length) offsets = Arrays.copyOf(offsets, offsets.length * 2);
            offsets[foldedStart] = originalStart;
            for (int i = foldedStart + 1; i < foldedEnd; i++) offsets[i] = originalStart;
            offsets[foldedEnd] = originalEnd;
            originalStart = originalEnd;
        }
        return new FoldedText(out.toString(), Arrays.copyOf(offsets, out.length() + 1));
    }

    private static boolean isCodePointBoundary(String value, int offset) {
        return offset >= 0 && offset <= value.length()
                && !(offset > 0 && offset < value.length()
                && Character.isHighSurrogate(value.charAt(offset - 1))
                && Character.isLowSurrogate(value.charAt(offset)));
    }

    private static int indexOfCodePointSafe(String haystack, String needle, int from) {
        int searchFrom = Math.max(0, from);
        while (searchFrom <= haystack.length()) {
            int index = haystack.indexOf(needle, searchFrom);
            if (index < 0) return -1;
            int end = index + needle.length();
            if (isCodePointBoundary(haystack, index) && isCodePointBoundary(haystack, end)) return index;
            searchFrom = index + 1;
        }
        return -1;
    }

    public static String translitFold(String s) {
        if (s == null || s.isEmpty()) return s;
        return foldForSearch(s, true).text;
    }

    public CharSequence obfuscatePreview(CharSequence text) {
        if (TextUtils.isEmpty(text)) return text;
        ArrayList<TLRPC.MessageEntity> matches = new ArrayList<>();
        addSpoilerRunsFor(text, matches);
        if (matches.isEmpty()) return text;
        StringBuilder sb = new StringBuilder(text);
        for (TLRPC.MessageEntity match : matches) {
            for (int p = match.offset; p < match.offset + match.length; p++) {
                sb.setCharAt(p, OBFUSCATE_GLYPHS[p % OBFUSCATE_GLYPHS.length]);
            }
        }
        return sb.toString();
    }

    private static boolean isWordPart(int codePoint) {
        int type = Character.getType(codePoint);
        return Character.isLetterOrDigit(codePoint) || type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK;
    }

    public static int[] expandWordBoundary(CharSequence text, int start, int end) {
        if (text == null) return new int[] {start, end};
        int len = text.length();
        int s = Math.max(0, Math.min(start, len));
        int e = Math.max(s, Math.min(end, len));
        while (s > 0) {
            int codePoint = Character.codePointBefore(text, s);
            if (!isWordPart(codePoint)) break;
            s -= Character.charCount(codePoint);
        }
        while (e < len) {
            int codePoint = Character.codePointAt(text, e);
            if (!isWordPart(codePoint)) break;
            e += Character.charCount(codePoint);
        }
        return new int[] {s, e};
    }

    private static boolean isWordBoundary(CharSequence text, int start, int len) {
        if (text == null) return false;
        int after = start + len;
        boolean beforeIsWord = start > 0 && isWordPart(Character.codePointBefore(text, start));
        boolean afterIsWord = after < text.length() && isWordPart(Character.codePointAt(text, after));
        return !beforeIsWord && !afterIsWord;
    }

    private final Object lock = new Object();
    private List<String> cachedKeywords = Collections.emptyList();
    private String cachedKeywordSource;
    private boolean cachedExactWord = false;
    private boolean cachedTranslit = false;

    private List<Pattern> cachedRegex = Collections.emptyList();
    private String cachedRegexSource;
    private boolean cachedRegexEnabled = false;

    private final ChatSelection[] cachedSelections = new ChatSelection[3];
    private volatile List<Object> cachedConfigurationToken;

    private static final int MAX_REVEALED_MESSAGES = 4096;
    private final LinkedHashMap<String, Boolean> revealedMessages = new LinkedHashMap<String, Boolean>(64, .75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MAX_REVEALED_MESSAGES;
        }
    };

    private MessagesFilterHelper() {
    }

    public String getExcludedList() {
        return EXCLUDED_LIST_KEY;
    }

    public ArrayList<String> getArrayList(String key) {
        return getArrayList(UserConfig.selectedAccount, key);
    }

    public ArrayList<String> getArrayList(int account, String key) {
        String raw = EXCLUDED_LIST_KEY.equals(key)
                ? AppConfig.getMsgFiltersExcludedChats(account)
                : AppConfig.prefs().getString(key, "");
        ArrayList<String> out = new ArrayList<>();
        if (TextUtils.isEmpty(raw)) {
            return out;
        }
        for (String token : raw.split(",")) {
            String t = token.trim();
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return out;
    }

    public void saveArrayList(ArrayList<String> values, String key) {
        saveArrayList(UserConfig.selectedAccount, values, key);
    }

    public void saveArrayList(int account, ArrayList<String> values, String key) {
        long ownerUid = account >= 0 && account < UserConfig.MAX_ACCOUNT_COUNT
                ? UserConfig.getInstance(account).getClientUserId() : 0L;
        saveArrayList(account, ownerUid, values, key);
    }

    public boolean saveArrayList(int account, long ownerUid, ArrayList<String> values, String key) {
        StringBuilder sb = new StringBuilder();
        if (values != null) {
            for (int i = 0; i < values.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(values.get(i));
            }
        }
        if (EXCLUDED_LIST_KEY.equals(key)) {
            return AppConfig.setMsgFiltersExcludedChats(account, ownerUid, sb.toString());
        } else {
            AppConfig.editor().putString(key, sb.toString()).apply();
            return true;
        }
    }

    public int getExcludedChatsCount() {
        return getExcludedChatsCount(UserConfig.selectedAccount);
    }

    public int getExcludedChatsCount(int account) {
        return selection(2, AppConfig.getMsgFiltersExcludedChats(account)).size();
    }

    private List<String> getKeywords() {
        String raw = AppConfig.getMsgFiltersElements();
        if (raw == null) raw = "";
        boolean exact = AppConfig.isMsgFiltersMatchExactWord();
        boolean translit = AppConfig.isMsgFiltersDetectTranslit();
        synchronized (lock) {
            if (raw.equals(cachedKeywordSource) && exact == cachedExactWord && translit == cachedTranslit) {
                return cachedKeywords;
            }
            List<String> compiled = new ArrayList<>();
            if (!raw.isEmpty()) {

                ArrayList<String> tokens = new ArrayList<>();
                try {
                    Matcher pm = Pattern.compile("\\(([^)]+)\\)").matcher(raw);
                    while (pm.find()) {
                        String inner = pm.group(1);
                        if (inner != null) {
                            String t = inner.trim();
                            if (!t.isEmpty()) tokens.add(t);
                        }
                    }
                } catch (PatternSyntaxException ignored) {

                }
                String remainder = raw.replaceAll("\\([^)]+\\)", "");
                for (String token : remainder.split("[,;\\s]+")) {
                    String t = token.trim();
                    if (!t.isEmpty()) tokens.add(t);
                }
                for (String trimmed : tokens) {
                    String folded = foldForSearch(trimmed, translit).text;
                    if (!folded.isEmpty() && !compiled.contains(folded)) compiled.add(folded);
                }
            }
            cachedKeywords = compiled;
            cachedKeywordSource = raw;
            cachedExactWord = exact;
            cachedTranslit = translit;
            return compiled;
        }
    }

    private List<Pattern> getRegexPatterns() {
        boolean enabled = AppConfig.isMsgFiltersUseRegex();
        String raw = AppConfig.getMsgFiltersRegexPatterns();
        if (raw == null) raw = "";
        synchronized (lock) {
            if (enabled == cachedRegexEnabled && raw.equals(cachedRegexSource)) {
                return cachedRegex;
            }
            List<Pattern> compiled = new ArrayList<>();
            if (enabled && !raw.isEmpty()) {

                String[] tokens = raw.split("\\n");
                for (String token : tokens) {
                    String trimmed = token.trim();
                    if (trimmed.isEmpty() || !isSafeRegex(trimmed)) continue;
                    try {
                        compiled.add(Pattern.compile(trimmed, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
                    } catch (PatternSyntaxException ignored) {

                    }
                }
            }
            cachedRegex = compiled;
            cachedRegexSource = raw;
            cachedRegexEnabled = enabled;
            return compiled;
        }
    }

    public static final class ChatSelection {
        private static final String[] types = {"contacts", "non_contacts", "groups", "channels", "bots"};
        private static final int[] masks = {
                MessagesController.DIALOG_FILTER_FLAG_CONTACTS, MessagesController.DIALOG_FILTER_FLAG_NON_CONTACTS,
                MessagesController.DIALOG_FILTER_FLAG_GROUPS, MessagesController.DIALOG_FILTER_FLAG_CHANNELS,
                MessagesController.DIALOG_FILTER_FLAG_BOTS
        };
        private final HashSet<Long> ids = new HashSet<>();
        public final int flags;
        private final String raw;

        public ChatSelection(String value) {
            raw = value;
            int bits = 0;
            if (!TextUtils.isEmpty(value)) {
                for (String token : value.split(",")) {
                    String part = token.trim();
                    if (part.isEmpty()) continue;
                    if (Character.isLetter(part.charAt(0))) {
                        for (int i = 0; i < types.length; i++) {
                            if (types[i].equals(part)) bits |= masks[i];
                        }
                        continue;
                    }
                    try {
                        long id = Long.parseLong(part);
                        if (DialogObject.isUserDialog(id) || DialogObject.isChatDialog(id)) ids.add(id);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            flags = bits;
        }

        public ArrayList<Long> chats() {
            ArrayList<Long> result = new ArrayList<>(ids);
            Collections.sort(result);
            return result;
        }

        public int size() {
            return ids.size() + Integer.bitCount(flags);
        }

        public static String encode(ArrayList<Long> ids, int flags) {
            ArrayList<String> selection = new ArrayList<>();
            for (Long id : ids) {
                if (id != null && (DialogObject.isUserDialog(id) || DialogObject.isChatDialog(id))) {
                    selection.add(String.valueOf(id));
                }
            }
            for (int i = 0; i < types.length; i++) {
                if ((flags & masks[i]) != 0) selection.add(types[i]);
            }
            return TextUtils.join(",", selection);
        }

        private boolean contains(long id, int type) {
            return ids.contains(id) || (flags & type) != 0;
        }
    }

    private static String filterIdentity(int account) {
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) return "";
        return account + ":" + UserConfig.getInstance(account).getClientUserId();
    }

    private static int chatType(long dialogId, int account) {
        if (DialogObject.isUserDialog(dialogId)) {
            TLGen_User user = MessagesController.getInstance(account).getUser(dialogId);
            if (user == null) return 0;
            if (user.bot) return MessagesController.DIALOG_FILTER_FLAG_BOTS;
            return user.contact || ContactsController.getInstance(account).isContact(dialogId)
                    ? MessagesController.DIALOG_FILTER_FLAG_CONTACTS : MessagesController.DIALOG_FILTER_FLAG_NON_CONTACTS;
        }
        if (DialogObject.isChatDialog(dialogId)) {
            TLGen_Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
            if (chat == null) return 0;
            return ChatObject.isChannel(chat) && !chat.megagroup
                    ? MessagesController.DIALOG_FILTER_FLAG_CHANNELS : MessagesController.DIALOG_FILTER_FLAG_GROUPS;
        }
        return 0;
    }

    private ChatSelection selection(int index, String raw) {
        synchronized (lock) {
            ChatSelection selection = cachedSelections[index];
            if (selection == null || !TextUtils.equals(selection.raw, raw)) {
                cachedSelections[index] = selection = new ChatSelection(raw);
            }
            return selection;
        }
    }

    public boolean isChatFiltered(long chatId) {
        return isChatFiltered(chatId, UserConfig.selectedAccount);
    }

    public boolean isChatFiltered(long chatId, int account) {
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT || chatId == UserConfig.getInstance(account).getClientUserId()) return false;
        ChatSelection allowed = selection(0, AppConfig.getMsgFiltersChatWhitelist(account));
        ChatSelection denied = selection(1, AppConfig.getMsgFiltersChatBlacklist(account));
        ChatSelection excluded = selection(2, AppConfig.getMsgFiltersExcludedChats(account));
        int type = (allowed.flags | denied.flags | excluded.flags) == 0 ? 0 : chatType(chatId, account);
        return (allowed.size() == 0 || allowed.contains(chatId, type))
                && !denied.contains(chatId, type) && !excluded.contains(chatId, type);
    }

    public boolean matchesAnyRule(CharSequence text, long chatId) {
        return matchesAnyRule(text, chatId, UserConfig.selectedAccount);
    }

    public boolean matchesAnyRule(CharSequence text, long chatId, int account) {
        if (!AppConfig.isEnableMsgFilters()) return false;
        if (!isChatFiltered(chatId, account)) return false;
        return matchesRules(text);
    }

    private static final int KEYWORD = 1;
    private static final int REGEX = 2;

    private static boolean satisfies(int kinds, boolean requireBoth) {
        return requireBoth ? kinds == (KEYWORD | REGEX) : kinds != 0;
    }

    private boolean requireBoth() {
        return AppConfig.getMsgFiltersLogic() == AppConfig.MSG_FILTERS_LOGIC_AND
                && !getKeywords().isEmpty() && !getRegexPatterns().isEmpty();
    }

    private static final class Ranges {
        private final ArrayList<TLRPC.MessageEntity> found = new ArrayList<>();
        private final String text;
        private android.icu.text.BreakIterator characters;

        Ranges(String text) {
            this.text = text;
        }

        void add(int start, int end) {
            if (start >= end) return;
            if (start > 0 && text.charAt(start) >= 128 || end < text.length() && text.charAt(end) >= 128) {
                if (characters == null) {
                    characters = android.icu.text.BreakIterator.getCharacterInstance(java.util.Locale.ROOT);
                    characters.setText(text);
                }
                if (!characters.isBoundary(start)) start = characters.preceding(start);
                if (!characters.isBoundary(end)) end = characters.following(end);
                if (start < 0 || end <= start) return;
            }
            TLRPC.TL_messageEntitySpoiler spoiler = new TLRPC.TL_messageEntitySpoiler();
            spoiler.offset = start;
            spoiler.length = end - start;
            found.add(spoiler);
        }

        void appendTo(ArrayList<TLRPC.MessageEntity> out) {
            if (found.isEmpty()) return;
            for (int i = 0; i < out.size(); i++) {
                TLRPC.MessageEntity entity = out.get(i);
                if (entity instanceof TLRPC.TL_messageEntitySpoiler && entity.offset >= 0
                        && entity.length > 0 && entity.offset <= text.length() - entity.length) {
                    TLRPC.TL_messageEntitySpoiler copy = new TLRPC.TL_messageEntitySpoiler();
                    copy.offset = entity.offset;
                    copy.length = entity.length;
                    found.add(copy);
                    out.remove(i--);
                }
            }
            found.sort((a, b) -> Integer.compare(a.offset, b.offset));
            TLRPC.MessageEntity last = null;
            for (TLRPC.MessageEntity next : found) {
                if (last == null || next.offset >= last.offset + last.length) {
                    out.add(next);
                    last = next;
                } else {
                    last.length = Math.max(last.length, next.offset + next.length - last.offset);
                }
            }
        }
    }

    private int matchKinds(String text, Ranges ranges, boolean requireBoth) {
        if (TextUtils.isEmpty(text)) return 0;
        List<String> keywords = getKeywords();
        int kinds = 0;
        if (!keywords.isEmpty()) {
            boolean exact = AppConfig.isMsgFiltersMatchExactWord();
            FoldedText hay = foldForSearch(text, AppConfig.isMsgFiltersDetectTranslit());
            words:
            for (String keyword : keywords) {
                int from = 0;
                while (true) {
                    int index = indexOfCodePointSafe(hay.text, keyword, from);
                    if (index < 0) break;
                    int start = hay.originalOffset(index);
                    int end = hay.originalOffset(index + keyword.length());
                    from = index + 1;
                    if (exact && !isWordBoundary(text, start, end - start)) continue;
                    kinds |= KEYWORD;
                    if (ranges == null) break words;
                    if (exact) {
                        ranges.add(start, end);
                    } else {
                        int[] expanded = expandWordBoundary(text, start, end);
                        ranges.add(expanded[0], expanded[1]);
                    }
                    from = index + keyword.length();
                }
            }
        }
        if (ranges == null && satisfies(kinds, requireBoth)) return kinds;
        List<Pattern> patterns = getRegexPatterns();
        if (patterns.isEmpty()) return kinds;
        int limit = Math.min(8192, text.length());
        if (!isCodePointBoundary(text, limit)) limit--;
        String input = text.substring(0, limit);
        for (Pattern pattern : patterns) {
            try {
                Matcher matcher = pattern.matcher(input);
                while (matcher.find()) {
                    int start = matcher.start(), end = matcher.end();
                    if (end <= start || !isCodePointBoundary(input, start) || !isCodePointBoundary(input, end)) continue;
                    kinds |= REGEX;
                    if (ranges == null) return kinds;
                    ranges.add(start, end);
                }
            } catch (RuntimeException | StackOverflowError ignored) {
            }
        }
        return kinds;
    }

    private boolean matchesRules(CharSequence text) {
        if (TextUtils.isEmpty(text)) return false;
        boolean both = requireBoth();
        return satisfies(matchKinds(text.toString(), null, both), both);
    }

    private void addSpoilerRunsFor(CharSequence text, ArrayList<TLRPC.MessageEntity> out) {
        if (TextUtils.isEmpty(text)) return;
        String original = text.toString();
        Ranges ranges = new Ranges(original);
        boolean both = requireBoth();
        if (satisfies(matchKinds(original, ranges, both), both)) ranges.appendTo(out);
    }

    public boolean shouldBlockMessage(MessageObject msg) {
        if (msg == null) return false;
        if (!AppConfig.isEnableMsgFilters()) return false;

        long dialogId;
        try {
            dialogId = msg.getDialogId();
        } catch (Throwable t) {
            dialogId = 0L;
        }

        if (!isChatFiltered(dialogId, msg.currentAccount)) return false;

        if (AppConfig.isMsgFiltersHideFromBlocked() && msg.messageOwner != null && msg.messageOwner.from_id != null) {
            try {
                long fromId = senderPeerId(msg);
                MessagesController controller = MessagesController.getInstance(msg.currentAccount);
                if (controller != null && controller.blockePeers != null && controller.blockePeers.indexOfKey(fromId) >= 0) {
                    return true;
                }
            } catch (Throwable ignored) {

            }
        }

        CharSequence text = msg.messageText;
        if (text == null && msg.messageOwner != null) {
            text = msg.messageOwner.message;
        }
        if (matchesRules(text)) {
            return true;
        }
        if (msg.caption != null && matchesRules(msg.caption)) {
            return true;
        }
        return msg.messageOwner != null && matchesLink(msg.messageOwner.message, msg.messageOwner.entities);
    }

    private boolean matchesLink(CharSequence text, List<TLRPC.MessageEntity> entities) {
        if (!AppConfig.isMsgFiltersDetectEntities() || entities == null || TextUtils.isEmpty(text)) return false;
        boolean both = requireBoth();
        int linked = 0;
        for (TLRPC.MessageEntity entity : entities) {
            if (!(entity instanceof TLRPC.TL_messageEntityUrl || entity instanceof TLRPC.TL_messageEntityTextUrl
                    || entity instanceof TLRPC.TL_messageEntityEmail || entity instanceof TLRPC.TL_messageEntityMention
                    || entity instanceof TLRPC.TL_messageEntityMentionName || entity instanceof TLRPC.TL_messageEntityHashtag)) continue;
            if (entity.offset < 0 || entity.length <= 0 || entity.offset > text.length() - entity.length) continue;
            if (entity instanceof TLRPC.TL_messageEntityTextUrl) {
                linked |= matchKinds(entity.url, null, both);
            }
            linked |= matchKinds(text.subSequence(entity.offset, entity.offset + entity.length).toString(), null, both);
            if (satisfies(linked, both)) return true;
        }
        return linked != 0 && satisfies(linked | matchKinds(text.toString(), null, both), both);
    }

    private static long senderPeerId(MessageObject msg) {
        if (msg == null || msg.messageOwner == null || msg.messageOwner.from_id == null) return 0L;
        return msg.messageOwner.from_id.user_id != 0 ? msg.messageOwner.from_id.user_id
                : (msg.messageOwner.from_id.chat_id != 0 ? -msg.messageOwner.from_id.chat_id
                : -msg.messageOwner.from_id.channel_id);
    }

    private static boolean isSenderBlockedNow(MessageObject msg) {
        long fromId = senderPeerId(msg);
        if (fromId == 0L || msg == null) return false;
        try {
            MessagesController controller = MessagesController.getInstance(msg.currentAccount);
            return controller != null && controller.blockePeers != null
                    && controller.blockePeers.indexOfKey(fromId) >= 0;
        } catch (Throwable ignore) {
            return false;
        }
    }

    public boolean shouldCollapseMessage(MessageObject msg) {
        if (msg == null || !AppConfig.isMsgFiltersCollapseAutomatically()) return false;
        return shouldCollapseMessage(msg, shouldBlockMessage(msg));
    }

    public boolean shouldCollapseMessage(MessageObject msg, boolean blocked) {
        if (msg == null || !AppConfig.isMsgFiltersCollapseAutomatically() || !blocked) return false;
        String key = messageKey(msg);
        if (key == null) return false;
        synchronized (revealedMessages) {
            return !revealedMessages.containsKey(key);
        }
    }

    public void revealMessage(MessageObject msg) {
        String key = messageKey(msg);
        if (key == null) return;
        synchronized (revealedMessages) {
            revealedMessages.put(key, Boolean.TRUE);
        }
    }

    public void clearRevealedMessages() {
        synchronized (revealedMessages) {
            revealedMessages.clear();
        }
    }

    private static String messageKey(MessageObject msg) {
        if (msg == null || msg.messageOwner == null
                || msg.getId() == 0 && msg.messageOwner.random_id == 0) return null;
        String identity = filterIdentity(msg.currentAccount);
        if (identity.isEmpty()) return null;
        long randomId = msg.messageOwner.random_id;
        return identity + ":" + msg.getDialogId() + ":"
                + (randomId != 0 ? "r" + randomId : "m" + msg.getId());
    }

    public ArrayList<TLRPC.MessageEntity> addSpoilerEntities(MessageObject msg,
                                                             ArrayList<TLRPC.MessageEntity> orig) {
        CharSequence target = msg != null ? msg.messageText : null;
        if (target == null && msg != null && msg.messageOwner != null) target = msg.messageOwner.message;
        return addSpoilerEntities(msg, target, orig);
    }

    public ArrayList<TLRPC.MessageEntity> addSpoilerEntities(MessageObject msg,
                                                             CharSequence target,
                                                             ArrayList<TLRPC.MessageEntity> orig) {
        ArrayList<TLRPC.MessageEntity> out = orig != null ? new ArrayList<>(orig) : new ArrayList<>();
        if (!AppConfig.isEnableMsgFilters()) return out;
        if (msg == null) return out;
        long dialogId;
        try { dialogId = msg.getDialogId(); } catch (Throwable t) { dialogId = 0L; }

        if (!isChatFiltered(dialogId, msg.currentAccount)) return out;
        if ((AppConfig.isMsgFiltersHideAll() && shouldBlockMessage(msg)) || matchesLink(target, orig)) {
            if (target != null && target.length() > 0) {
                boolean covered = false;
                for (int i = 0; i < out.size(); i++) {
                    TLRPC.MessageEntity entity = out.get(i);
                    if (entity instanceof TLRPC.TL_messageEntitySpoiler
                            && entity.offset <= 0 && entity.offset + entity.length >= target.length()) {
                        covered = true;
                        break;
                    }
                }
                if (!covered) {
                    TLRPC.TL_messageEntitySpoiler spoiler = new TLRPC.TL_messageEntitySpoiler();
                    spoiler.offset = 0;
                    spoiler.length = target.length();
                    out.add(spoiler);
                }
            }
            return out;
        }
        addSpoilerRunsFor(target, out);
        return out;
    }

    public ArrayList<TLRPC.MessageEntity> addSpoilerEntities(MessageObject msg) {
        ArrayList<TLRPC.MessageEntity> base = (msg != null && msg.messageOwner != null) ? msg.messageOwner.entities : null;
        return addSpoilerEntities(msg, base);
    }

    public CharSequence addSpoilerEntities(CharSequence text) {
        if (text == null || text.length() == 0) return text;
        if (!AppConfig.isEnableMsgFilters()) return text;
        return obfuscatePreview(text);
    }

    public Object configurationToken() {
        return configurationToken(UserConfig.selectedAccount, 0);
    }

    private Object configurationToken(int account, long id) {
        boolean enabled = AppConfig.isEnableMsgFilters();
        String whitelist = AppConfig.getMsgFiltersChatWhitelist(account);
        String blacklist = AppConfig.getMsgFiltersChatBlacklist(account);
        String excluded = AppConfig.getMsgFiltersExcludedChats(account);
        int type = 0;
        if (enabled && id != 0 && (selection(0, whitelist).flags | selection(1, blacklist).flags
                | selection(2, excluded).flags) != 0) {
            type = chatType(id, account);
        }
        List<Object> next = Arrays.asList(enabled, AppConfig.getMsgFiltersElements(),
                AppConfig.isMsgFiltersDetectTranslit(), AppConfig.isMsgFiltersMatchExactWord(),
                AppConfig.isMsgFiltersDetectEntities(), AppConfig.isMsgFiltersHideFromBlocked(),
                AppConfig.isMsgFiltersHideAll(), filterIdentity(account),
                excluded, AppConfig.isMsgFiltersUseRegex(), AppConfig.getMsgFiltersRegexPatterns(),
                whitelist, blacklist, type, AppConfig.getMsgFiltersLogic());
        List<Object> current = cachedConfigurationToken;
        if (next.equals(current)) return current;
        synchronized (lock) {
            current = cachedConfigurationToken;
            if (next.equals(current)) return current;
            cachedConfigurationToken = next;
            return next;
        }
    }

    private static List<Object> entityRevision(List<TLRPC.MessageEntity> entities) {
        if (entities == null || entities.isEmpty()) return Collections.emptyList();
        ArrayList<Object> revision = new ArrayList<>(entities.size());
        for (TLRPC.MessageEntity entity : entities) {
            if (entity == null) {
                revision.add(null);
                continue;
            }
            revision.add(Arrays.asList(entity.getClass().getName(), entity.flags, entity.collapsed,
                    entity.offset, entity.length, entity.url, entity.language));
        }
        return revision;
    }

    private static String textSnapshot(CharSequence text) {
        return text == null ? null : text.toString();
    }

    public Object messageVerdictToken(MessageObject message) {
        boolean blocked = AppConfig.isMsgFiltersHideFromBlocked() && isSenderBlockedNow(message);
        if (message == null) {
            return Arrays.asList(configurationToken(), -1, 0L, blocked, null, null, null,
                    Collections.emptyList());
        }
        TLRPC.Message owner = message.messageOwner;
        long dialogId = owner == null || !AppConfig.isEnableMsgFilters() ? 0 : message.getDialogId();
        return Arrays.asList(configurationToken(message.currentAccount, dialogId), message.currentAccount, dialogId,
                senderPeerId(message), blocked,
                textSnapshot(message.messageText), owner == null ? null : owner.message,
                textSnapshot(message.caption), entityRevision(owner == null ? null : owner.entities));
    }

    private static boolean isSafeRegex(String regex) {
        if (regex.length() > 256) return false;
        if (regex.contains("(?") || regex.matches(".*\\\\[1-9].*")) return false;
        int groupDepth = 0;
        boolean groupHasQuantifier = false;
        boolean escaped = false;
        for (int i = 0; i < regex.length(); i++) {
            char c = regex.charAt(i);
            if (escaped) { escaped = false; continue; }
            if (c == '\\') { escaped = true; continue; }
            if (c == '(') { groupDepth++; groupHasQuantifier = false; }
            else if (c == ')') {
                if (i + 1 < regex.length() && (regex.charAt(i + 1) == '+' || regex.charAt(i + 1) == '*'
                        || regex.charAt(i + 1) == '{') && groupHasQuantifier) return false;
                groupDepth = Math.max(0, groupDepth - 1);
            } else if (groupDepth > 0 && (c == '+' || c == '*' || c == '{')) {
                groupHasQuantifier = true;
            }
        }
        return true;
    }
}
