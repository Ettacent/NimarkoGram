/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins.review;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Pattern;

public final class PluginUpdateReview {
    static final int MAX_BYTES = 256 * 1024;
    private static final int MAX_TOKENS = 32_768;
    private static final int MAX_FACTS_PER_CATEGORY = 24;
    private static final int MAX_LITERAL = 128;
    private static final Pattern STRING_PREFIX = Pattern.compile("r|u|b|br|rb|f|fr|rf", Pattern.CASE_INSENSITIVE);
    private static final Pattern API_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,79}");
    private static final Pattern HOST = Pattern.compile("[A-Za-z][A-Za-z0-9_.-]{0,39}");
    private static final Pattern VERSION = Pattern.compile("(?:>=|<=|==|!=|>|<)?\\s*[0-9]+(?:\\.[0-9]+)*");
    private static final String VERSION_SPEC = "(?:===|==|!=|<=|>=|~=|<|>)\\s*[A-Za-z0-9*+!._-]+";
    private static final Pattern DEPENDENCY = Pattern.compile(
            "[A-Za-z0-9][A-Za-z0-9._-]*(?:\\[[A-Za-z0-9._,-]+\\])?"
                    + "(?:\\s*" + VERSION_SPEC + "(?:\\s*,\\s*" + VERSION_SPEC + ")*)?");
    private static final Pattern DEPENDENCY_SEPARATOR =
            Pattern.compile("[\\r\\n]+|,(?![^\\[\\]]*\\])(?!\\s*[<>=!~])");

    public enum Category {
        HOST_REQUIREMENTS, DEPENDENCIES, DECLARED_APIS,
        TELEGRAM, HANDLERS, INTERFACE, STORAGE, NETWORK, JAVA_BRIDGE
    }

    public enum Status {
        COMPARED, INCOMPLETE, FIRST_INSTALL, FIRST_INCOMPLETE, UNAVAILABLE
    }

    public static final class Changes {
        public final List<String> added;
        public final List<String> removed;
        public final List<String> unchanged;
        public final boolean incomplete;

        private Changes(SortedSet<String> oldFacts, SortedSet<String> newFacts, boolean incomplete) {
            this.incomplete = incomplete;
            if (incomplete) {
                added = removed = unchanged = Collections.emptyList();
                return;
            }
            added = select(newFacts, oldFacts, false);
            removed = select(oldFacts, newFacts, false);
            unchanged = select(newFacts, oldFacts, true);
        }

        private static List<String> select(Set<String> facts, Set<String> other, boolean contained) {
            List<String> result = new ArrayList<>();
            for (String fact : facts) {
                if (other.contains(fact) == contained) result.add(fact);
            }
            return Collections.unmodifiableList(result);
        }
    }

    public static final class Report {
        public final Status status;
        public final Map<Category, Changes> changes;
        public final int added;
        public final int removed;
        public final int unchanged;

        private Report(Status status, Map<Category, Changes> changes) {
            this.status = status;
            this.changes = Collections.unmodifiableMap(changes);
            int added = 0;
            int removed = 0;
            int unchanged = 0;
            for (Changes category : changes.values()) {
                added += category.added.size();
                removed += category.removed.size();
                unchanged += category.unchanged.size();
            }
            this.added = added;
            this.removed = removed;
            this.unchanged = unchanged;
        }
    }

    private static final Map<String, Category> SELF_APIS = new HashMap<>();
    private static final Map<String, Category> SDK_APIS = new HashMap<>();
    private static final Map<String, Category> MODULES = new HashMap<>();
    private static final Map<String, Category> CALLBACKS = new HashMap<>();
    private static final Map<String, Category> DECLARATIONS = new HashMap<>();

    static {
        add(SELF_APIS, Category.HANDLERS, "add_hook", "remove_hook", "add_on_send_message_hook",
                "add_intent_hook", "remove_intent_hook");
        add(SELF_APIS, Category.STORAGE, "add_file_hook", "remove_file_hook");
        add(SELF_APIS, Category.INTERFACE, "add_menu_item", "remove_menu_item", "get_setting",
                "set_setting", "export_settings", "import_settings", "reload_settings");
        add(SELF_APIS, Category.JAVA_BRIDGE, "hook_method", "unhook_method",
                "hook_all_methods", "hook_all_constructors");

        add(SDK_APIS, Category.TELEGRAM, "client_utils.send_request", "client_utils.send_message",
                "client_utils.send_text", "client_utils.send_photo", "client_utils.send_video",
                "client_utils.send_audio", "client_utils.send_document", "client_utils.edit_message",
                "client_utils.get_messages_controller", "client_utils.get_contacts_controller",
                "client_utils.get_messages_storage", "client_utils.get_account_instance",
                "client_utils.get_user_config", "client_utils.get_connections_manager",
                "client_utils.get_send_messages_helper", "client_utils.get_secret_chat_helper");
        add(SDK_APIS, Category.HANDLERS, "client_utils.observe_notifications");
        add(SDK_APIS, Category.STORAGE, "client_utils.get_file_loader",
                "client_utils.get_download_controller");
        add(SDK_APIS, Category.INTERFACE, "android_utils.run_on_ui_thread",
                "android_utils.copy_to_clipboard", "client_utils.get_last_fragment",
                "plugin_ui.show_bulletin", "plugin_ui.post_owned_ui",
                "ui.settings.Switch", "ui.settings.Input", "ui.settings.Selector",
                "ui.settings.Text", "ui.settings.Header", "ui.settings.Divider",
                "ui.alert.AlertDialogBuilder", "ui.bulletin.BulletinHelper");
        add(SDK_APIS, Category.JAVA_BRIDGE, "java.jclass", "hook_utils.find_class",
                "hook_utils.get_private_field", "hook_utils.set_private_field",
                "hook_utils.get_static_private_field", "hook_utils.set_static_private_field");

        add(MODULES, Category.NETWORK, "requests", "urllib", "http", "socket", "httpx", "aiohttp",
                "websocket", "websockets");
        add(MODULES, Category.STORAGE, "pathlib", "shutil", "sqlite3", "file_utils");
        add(MODULES, Category.INTERFACE, "ui.settings", "ui.alert", "ui.bulletin");
        add(MODULES, Category.HANDLERS, "intents");
        add(MODULES, Category.JAVA_BRIDGE, "java", "hook_utils");

        add(CALLBACKS, Category.HANDLERS, "on_app_event", "pre_request_hook", "post_request_hook",
                "on_update_hook", "on_updates_hook", "on_send_message_hook", "on_plugin_load",
                "on_plugin_unload");
        add(CALLBACKS, Category.INTERFACE, "create_settings");
        add(CALLBACKS, Category.JAVA_BRIDGE, "before_hooked_method", "after_hooked_method",
                "replace_hooked_method");

        add(DECLARATIONS, Category.HOST_REQUIREMENTS, "__host__", "__min_version__",
                "__app_version__", "__sdk_version__");
        add(DECLARATIONS, Category.DEPENDENCIES, "__requirements__");
        add(DECLARATIONS, Category.DECLARED_APIS, "__required_apis__");
    }

    private PluginUpdateReview() {}

    private static void add(Map<String, Category> map, Category category, String... names) {
        for (String name : names) map.put(name, category);
    }

    static Report inspect(byte[] candidate, String expectedId) {
        return compare(null, candidate, expectedId, true);
    }

    public static Report unavailable() {
        return new Report(Status.UNAVAILABLE, Collections.emptyMap());
    }

    static Report compare(byte[] installed, byte[] candidate, String expectedId) {
        return compare(installed, candidate, expectedId, false);
    }

    private static Report compare(byte[] installed, byte[] candidate, String expectedId, boolean first) {
        try {
            Facts oldFacts = first ? new Facts() : collect(decode(installed));
            Facts newFacts = collect(decode(candidate));
            if (expectedId != null && ((!first && !expectedId.equals(oldFacts.pluginId))
                    || !expectedId.equals(newFacts.pluginId))) return unavailable();
            Map<Category, Changes> diff = new EnumMap<>(Category.class);
            boolean partial = oldFacts.usedOpaqueSyntax || newFacts.usedOpaqueSyntax;
            for (Category category : Category.values()) {
                boolean incomplete = oldFacts.incomplete.contains(category)
                        || newFacts.incomplete.contains(category);
                diff.put(category, new Changes(oldFacts.values.get(category), newFacts.values.get(category),
                        incomplete));
                partial |= incomplete;
            }
            Status status = first ? (partial ? Status.FIRST_INCOMPLETE : Status.FIRST_INSTALL)
                    : (partial ? Status.INCOMPLETE : Status.COMPARED);
            return new Report(status, diff);
        } catch (CharacterCodingException | UnsupportedSource ignored) {
            return unavailable();
        }
    }

    private static String decode(byte[] bytes) throws CharacterCodingException, UnsupportedSource {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_BYTES) throw new UnsupportedSource();
        return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
    }

    private static final class Facts {
        final Map<Category, SortedSet<String>> values = new EnumMap<>(Category.class);
        final Set<Category> incomplete = new HashSet<>();
        String pluginId;
        boolean pluginIdSeen;
        boolean usedOpaqueSyntax;

        Facts() {
            for (Category category : Category.values()) values.put(category, new TreeSet<>());
        }

        void add(Category category, String value) {
            SortedSet<String> set = values.get(category);
            if (set.size() < MAX_FACTS_PER_CATEGORY || set.contains(value)) {
                set.add(value);
            } else {
                incomplete.add(category);
            }
        }
    }

    private enum Kind {
        NAME, VALUE, STRING, OPAQUE, SYMBOL, END
    }

    private static final class Token {
        final Kind kind;
        final String text;
        final boolean atMargin;

        Token(Kind kind, String text, boolean atMargin) {
            this.kind = kind;
            this.text = text;
            this.atMargin = atMargin;
        }
    }

    private static final Token END = new Token(Kind.END, "", false);
    private static final class UnsupportedSource extends Exception {}

    private static List<Token> tokenize(String text, Facts facts) throws UnsupportedSource {
        List<Token> tokens = new ArrayList<>();
        ArrayDeque<Character> brackets = new ArrayDeque<>();
        int lineStart = 0;
        for (int index = 0; index < text.length();) {
            if (tokens.size() >= MAX_TOKENS) throw new UnsupportedSource();
            int start = index;
            char ch = text.charAt(index++);
            if (ch == ' ' || ch == '\t' || ch == '\f') continue;
            if (ch == '#') {
                while (index < text.length() && !newline(text.charAt(index))) index++;
                continue;
            }
            if (newline(ch) || (ch == '\\' && index < text.length() && newline(text.charAt(index)))) {
                boolean continued = ch == '\\';
                if (continued) ch = text.charAt(index++);
                if (ch == '\r' && index < text.length() && text.charAt(index) == '\n') index++;
                if (brackets.isEmpty() && !continued) tokens.add(END);
                lineStart = index;
                continue;
            }
            boolean atMargin = start == lineStart;
            String prefix = "";
            if (ch == '_' || Character.isUnicodeIdentifierStart(ch)) {
                while (index < text.length() && Character.isUnicodeIdentifierPart(text.charAt(index))) index++;
                String name = text.substring(start, index);
                if (name.length() <= 2 && index < text.length() && quote(text.charAt(index))
                        && STRING_PREFIX.matcher(name).matches()) {
                    prefix = name.toLowerCase(Locale.ROOT);
                    ch = text.charAt(index++);
                } else {
                    tokens.add(new Token(Kind.NAME, name, atMargin));
                    continue;
                }
            }
            if (quote(ch)) {
                boolean triple = index + 1 < text.length() && text.charAt(index) == ch
                        && text.charAt(index + 1) == ch;
                if (triple) index += 2;
                int content = index;
                boolean opaque = prefix.contains("f") || prefix.contains("b");
                facts.usedOpaqueSyntax |= prefix.contains("f");
                boolean closed = false;
                while (index < text.length()) {
                    char next = text.charAt(index++);
                    if (next == '\\') {
                        opaque = true;
                        if (index < text.length()) {
                            char escaped = text.charAt(index++);
                            if (escaped == '\r' && index < text.length() && text.charAt(index) == '\n') index++;
                        }
                    } else if (next == ch && (!triple || index + 1 < text.length()
                            && text.charAt(index) == ch && text.charAt(index + 1) == ch)) {
                        int length = index - 1 - content;
                        opaque |= length > MAX_LITERAL;
                        tokens.add(new Token(opaque ? Kind.OPAQUE : Kind.STRING,
                                opaque ? "" : text.substring(content, index - 1), atMargin));
                        if (triple) index += 2;
                        closed = true;
                        break;
                    } else if (!triple && newline(next)) {
                        break;
                    }
                }
                if (!closed) throw new UnsupportedSource();
            } else if (ch >= '0' && ch <= '9') {
                while (index < text.length() && (Character.isLetterOrDigit(text.charAt(index))
                        || text.charAt(index) == '.' || text.charAt(index) == '_')) index++;
                tokens.add(new Token(Kind.VALUE, text.substring(start, index), atMargin));
            } else if (ch == '\0') {
                throw new UnsupportedSource();
            } else {
                if (ch == '(' || ch == '[' || ch == '{') {
                    brackets.push(ch);
                    if (brackets.size() > 128) throw new UnsupportedSource();
                } else if (ch == ')' || ch == ']' || ch == '}') {
                    char opening = ch == ')' ? '(' : ch == ']' ? '[' : '{';
                    if (brackets.isEmpty() || brackets.pop() != opening) throw new UnsupportedSource();
                }
                tokens.add(ch == ';' && brackets.isEmpty() ? END
                        : new Token(Kind.SYMBOL, String.valueOf(ch), atMargin));
            }
        }
        if (!brackets.isEmpty()) throw new UnsupportedSource();
        tokens.add(END);
        return tokens;
    }

    private static boolean newline(char ch) {
        return ch == '\n' || ch == '\r';
    }

    private static boolean quote(char ch) {
        return ch == '\'' || ch == '"';
    }

    private static Facts collect(String text) throws UnsupportedSource {
        Facts facts = new Facts();
        List<Token> tokens = tokenize(text, facts);
        Map<String, String> imports = new HashMap<>();
        Set<String> declarations = new HashSet<>();
        for (int start = 0, end = 0; end < tokens.size(); end++) {
            if (tokens.get(end).kind != Kind.END) continue;
            if (start < end) {
                readImports(tokens, start, end, facts, imports);
                readDeclaration(tokens, start, end, facts, declarations);
            }
            start = end + 1;
        }
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).kind != Kind.NAME || !symbol(tokens, i + 1, "(")) continue;
            String name = tokens.get(i).text;
            if (name(tokens, i - 1, "def")) {
                record(facts, CALLBACKS, name);
                continue;
            }
            if (symbol(tokens, i - 1, ".")) {
                if (name(tokens, i - 2, "self") && !symbol(tokens, i - 3, ".")) {
                    record(facts, SELF_APIS, "self.", name);
                } else {
                    int root = i - 2;
                    while (symbol(tokens, root - 1, ".") && token(tokens, root - 2).kind == Kind.NAME
                            && i - root < 8) root -= 2;
                    String module = imports.get(token(tokens, root).text);
                    if (module != null && token(tokens, root).kind == Kind.NAME && !symbol(tokens, root - 1, ".")) {
                        StringBuilder path = new StringBuilder(module);
                        for (int part = root + 2; part <= i; part += 2) {
                            path.append('.').append(tokens.get(part).text);
                        }
                        record(facts, SDK_APIS, path.toString());
                    }
                }
            } else {
                String imported = imports.get(name);
                if (imported != null) record(facts, SDK_APIS, imported);
                else if ("open".equals(name)) facts.add(Category.STORAGE, "open");
            }
        }
        return facts;
    }

    private static void record(Facts facts, Map<String, Category> dictionary, String key) {
        record(facts, dictionary, "", key);
    }

    private static void record(Facts facts, Map<String, Category> dictionary, String prefix, String key) {
        Category category = dictionary.get(key);
        if (category != null) facts.add(category, prefix + key);
    }

    private static Token token(List<Token> tokens, int index) {
        return index >= 0 && index < tokens.size() ? tokens.get(index) : END;
    }

    private static boolean name(List<Token> tokens, int index, String name) {
        Token token = token(tokens, index);
        return token.kind == Kind.NAME && name.equals(token.text);
    }

    private static boolean symbol(List<Token> tokens, int index, String symbol) {
        Token token = token(tokens, index);
        return token.kind == Kind.SYMBOL && symbol.equals(token.text);
    }

    private static void readImports(List<Token> tokens, int start, int end, Facts facts,
            Map<String, String> imports) {
        boolean from = name(tokens, start, "from");
        if (!from && !name(tokens, start, "import")) return;
        int i = start + 1;
        String module = "";
        if (from) {
            int first = i;
            while (i + 2 < end && symbol(tokens, i + 1, ".") && tokens.get(i + 2).kind == Kind.NAME) i += 2;
            if (tokens.get(first).kind != Kind.NAME || !name(tokens, i + 1, "import")) return;
            module = dotted(tokens, first, i);
            if (module.isEmpty()) {
                facts.usedOpaqueSyntax = true;
                return;
            }
            recordModule(facts, module);
            i += 2;
            if (symbol(tokens, i, "*")) facts.usedOpaqueSyntax = true;
            if (symbol(tokens, i, "(")) i++;
        }
        while (i < end && tokens.get(i).kind == Kind.NAME) {
            int first = i;
            while (!from && i + 2 < end && symbol(tokens, i + 1, ".")
                    && tokens.get(i + 2).kind == Kind.NAME) i += 2;
            String path = dotted(tokens, first, i);
            if (path.isEmpty()) {
                facts.usedOpaqueSyntax = true;
                return;
            }
            String base = tokens.get(first).text;
            if (from) path = module + "." + path;
            i++;
            if (name(tokens, i, "as") && token(tokens, i + 1).kind == Kind.NAME) {
                base = tokens.get(i + 1).text;
                i += 2;
                bindImport(imports, facts, base, path);
            } else {
                bindImport(imports, facts, base, from ? path : base);
            }
            recordModule(facts, path);
            if (!symbol(tokens, i, ",")) break;
            i++;
        }
    }

    private static void bindImport(Map<String, String> imports, Facts facts, String name, String path) {
        if (imports.size() < 256 || imports.containsKey(name)) {
            imports.put(name, path);
        } else {
            facts.usedOpaqueSyntax = true;
        }
    }

    private static String dotted(List<Token> tokens, int first, int last) {
        StringBuilder path = new StringBuilder();
        for (int part = first; part <= last; part++) {
            String token = tokens.get(part).text;
            if (path.length() + token.length() > MAX_LITERAL) return "";
            path.append(token);
        }
        return path.toString();
    }

    private static void recordModule(Facts facts, String path) {
        for (Map.Entry<String, Category> module : MODULES.entrySet()) {
            if (path.equals(module.getKey()) || path.startsWith(module.getKey() + ".")) {
                facts.add(module.getValue(), module.getKey());
            }
        }
    }

    private static void readDeclaration(List<Token> tokens, int start, int end, Facts facts,
            Set<String> seen) {
        for (int i = start; i + 1 < end; i++) {
            Token key = tokens.get(i);
            if (key.kind != Kind.NAME || symbol(tokens, i - 1, ".")) continue;
            boolean identity = "__id__".equals(key.text);
            Category category = DECLARATIONS.get(key.text);
            if (category == null && !identity) continue;
            int value = i + 1;
            Token operator = tokens.get(value);
            boolean nonLiteralAssignment = operator.kind == Kind.SYMBOL
                    && ("+-*/%@&|^".contains(operator.text) && symbol(tokens, value + 1, "=")
                    || "*/<>".contains(operator.text) && symbol(tokens, value + 1, operator.text)
                            && symbol(tokens, value + 2, "="));
            if (nonLiteralAssignment) {
                if (identity) {
                    facts.pluginIdSeen = true;
                    facts.pluginId = null;
                } else {
                    facts.incomplete.add(category);
                }
                continue;
            }
            if (symbol(tokens, value, ":")) {
                int annotationLimit = Math.min(end, value + 64);
                while (value < annotationLimit && !symbol(tokens, value, "=")) value++;
                if (value == annotationLimit && annotationLimit < end) {
                    if (identity) {
                        facts.pluginIdSeen = true;
                        facts.pluginId = null;
                    } else {
                        facts.incomplete.add(category);
                    }
                    continue;
                }
            }
            if (value == end || !symbol(tokens, value, "=") || symbol(tokens, value + 1, "=")) continue;
            if (identity) {
                Token literal = token(tokens, value + 1);
                facts.pluginId = !facts.pluginIdSeen && i == start && key.atMargin
                        && value + 2 == end && literal.kind == Kind.STRING ? literal.text : null;
                facts.pluginIdSeen = true;
                continue;
            }
            if (i != start || !key.atMargin || !seen.add(key.text)
                    || !collectValues(tokens, value + 1, end, facts, key.text, category)) {
                facts.incomplete.add(category);
            }
        }
    }

    private static boolean collectValues(List<Token> tokens, int start, int end, Facts facts,
            String field, Category category) {
        if (start >= end) return false;
        Token first = tokens.get(start);
        if (category == Category.HOST_REQUIREMENTS) {
            if (start + 1 != end || (first.kind != Kind.STRING
                    && !(field.equals("__min_version__") && first.kind == Kind.VALUE))) return false;
            String value = first.text.trim();
            if (value.length() > MAX_LITERAL || !(field.equals("__host__") ? HOST : VERSION).matcher(value).matches()) {
                return false;
            }
            facts.add(category, field + " " + value.replaceAll("\\s+", ""));
            return true;
        }
        if (category == Category.DEPENDENCIES && start + 1 == end && first.kind == Kind.STRING) {
            for (String dependency : DEPENDENCY_SEPARATOR.split(first.text)) {
                if (!dependency.trim().isEmpty() && !addListValue(facts, category, dependency)) return false;
            }
            return true;
        }
        String closing = symbol(tokens, start, "[") ? "]" : symbol(tokens, start, "(") ? ")" : "";
        if (closing.isEmpty() || !symbol(tokens, end - 1, closing)) return false;
        if (closing.equals(")") && start + 3 == end) return false;
        for (int i = start + 1; i < end - 1; i += 2) {
            Token item = tokens.get(i);
            if (item.kind != Kind.STRING || !addListValue(facts, category, item.text)
                    || i + 1 < end - 1 && !symbol(tokens, i + 1, ",")) return false;
        }
        return true;
    }

    private static boolean addListValue(Facts facts, Category category, String value) {
        value = value.trim();
        Pattern pattern = category == Category.DECLARED_APIS ? API_NAME : DEPENDENCY;
        if (!pattern.matcher(value).matches()) return false;
        facts.add(category, value.replaceAll("\\s+", ""));
        return true;
    }
}
