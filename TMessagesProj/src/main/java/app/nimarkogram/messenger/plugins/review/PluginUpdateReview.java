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
        COMPARED, INCOMPLETE, FIRST_INSTALL, FIRST_INCOMPLETE, UNAVAILABLE, BUSY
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
                "hook_all_methods", "hook_all_constructors", "hook_call_site", "hook_field_read",
                "hook_field_write", "hook_string_constant", "hook_return_value", "unhook_partial");

        add(SDK_APIS, Category.TELEGRAM, "client_utils.send_request", "client_utils.send_message",
                "client_utils.send_text", "client_utils.send_photo", "client_utils.send_video",
                "client_utils.send_audio", "client_utils.send_document", "client_utils.edit_message",
                "client_utils.get_messages_controller", "client_utils.get_contacts_controller",
                "client_utils.get_messages_storage", "client_utils.get_account_instance",
                "client_utils.get_user_config", "client_utils.get_connections_manager",
                "client_utils.get_send_messages_helper", "client_utils.get_secret_chat_helper");
        add(SDK_APIS, Category.HANDLERS, "client_utils.observe_notifications");
        add(SDK_APIS, Category.STORAGE, "client_utils.get_file_loader",
                "client_utils.get_download_controller", "file_utils.read_file",
                "file_utils.read_file_bytes", "file_utils.write_file", "file_utils.write_file_bytes",
                "file_utils.delete_file");
        add(SDK_APIS, Category.INTERFACE, "android_utils.run_on_ui_thread",
                "android_utils.copy_to_clipboard", "client_utils.get_last_fragment",
                "plugin_ui.show_bulletin", "plugin_ui.post_owned_ui",
                "ui.settings.Switch", "ui.settings.Input", "ui.settings.Selector",
                "ui.settings.Text", "ui.settings.Header", "ui.settings.Divider",
                "ui.settings.EditText", "ui.settings.Custom",
                "ui.alert.AlertDialogBuilder", "ui.bulletin.BulletinHelper",
                "ui.bulletin.BulletinHelper.show_info", "ui.bulletin.BulletinHelper.show_error",
                "ui.bulletin.BulletinHelper.show_success", "ui.bulletin.BulletinHelper.show_simple",
                "ui.bulletin.BulletinHelper.show_two_line", "ui.bulletin.BulletinHelper.show_with_button",
                "ui.bulletin.BulletinHelper.show_undo", "ui.bulletin.BulletinHelper.show_copied_to_clipboard",
                "ui.bulletin.BulletinHelper.show_link_copied", "ui.bulletin.BulletinHelper.show_file_saved_to_gallery",
                "ui.bulletin.BulletinHelper.show_file_saved_to_downloads");
        add(SDK_APIS, Category.JAVA_BRIDGE, "java.jclass", "hook_utils.java_class", "hook_utils.find_class",
                "hook_utils.get_method", "hook_utils.get_constructor", "hook_utils.get_field",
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

    public static Report busy() {
        return new Report(Status.BUSY, Collections.emptyMap());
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
        final int column;
        int closingIndex;

        Token(Kind kind, String text, int column) {
            this.kind = kind;
            this.text = text;
            this.column = column;
        }
    }

    private static final Token END = new Token(Kind.END, "", -1);
    private static final class UnsupportedSource extends Exception {}

    private static List<Token> tokenize(String text, Facts facts) throws UnsupportedSource {
        List<Token> tokens = new ArrayList<>();
        ArrayDeque<Integer> brackets = new ArrayDeque<>();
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
            int column = start - lineStart;
            String prefix = "";
            if (ch == '_' || Character.isUnicodeIdentifierStart(ch)) {
                while (index < text.length() && Character.isUnicodeIdentifierPart(text.charAt(index))) index++;
                String name = text.substring(start, index);
                if (name.length() <= 2 && index < text.length() && quote(text.charAt(index))
                        && STRING_PREFIX.matcher(name).matches()) {
                    prefix = name.toLowerCase(Locale.ROOT);
                    ch = text.charAt(index++);
                } else {
                    tokens.add(new Token(Kind.NAME, name, column));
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
                                opaque ? "" : text.substring(content, index - 1), column));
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
                tokens.add(new Token(Kind.VALUE, text.substring(start, index), column));
            } else if (ch == '\0') {
                throw new UnsupportedSource();
            } else {
                if (ch == '(' || ch == '[' || ch == '{') {
                    brackets.push(tokens.size());
                    if (brackets.size() > 128) throw new UnsupportedSource();
                } else if (ch == ')' || ch == ']' || ch == '}') {
                    char opening = ch == ')' ? '(' : ch == ']' ? '[' : '{';
                    if (brackets.isEmpty()) throw new UnsupportedSource();
                    Token startBracket = tokens.get(brackets.pop());
                    if (startBracket.text.charAt(0) != opening) throw new UnsupportedSource();
                    startBracket.closingIndex = tokens.size();
                }
                tokens.add(ch == ';' && brackets.isEmpty() ? END
                        : new Token(Kind.SYMBOL, String.valueOf(ch), column));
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

    static boolean isCallback(String name) {
        return CALLBACKS.containsKey(name);
    }

    private static final class CallScope {
        final int headerColumn;
        final Map<String, String> imports;
        final Map<String, String> clients;
        boolean localOpen;

        CallScope(int column, CallScope outer) {
            headerColumn = column;
            imports = outer == null ? new HashMap<>() : new HashMap<>(outer.imports);
            clients = outer == null ? new HashMap<>() : new HashMap<>(outer.clients);
            localOpen = outer != null && outer.localOpen;
        }

        void shadow(String name) {
            imports.remove(name);
            clients.remove(name);
            if ("open".equals(name)) localOpen = true;
        }

        void parameters(List<Token> tokens, int paren) {
            if (!symbol(tokens, paren, "(")) return;
            boolean parameter = true;
            for (int i = paren + 1; i < tokens.get(paren).closingIndex; i++) {
                Token t = tokens.get(i);
                if (t.closingIndex > i) i = t.closingIndex;
                else if (symbol(tokens, i, ",")) parameter = true;
                else if (parameter && t.kind == Kind.NAME) {
                    shadow(t.text);
                    parameter = false;
                }
            }
        }
    }

    private static Facts collect(String text) throws UnsupportedSource {
        Facts facts = new Facts();
        List<Token> tokens = tokenize(text, facts);
        Set<String> declarations = new HashSet<>();
        ArrayDeque<CallScope> scopes = new ArrayDeque<>();
        CallScope module = new CallScope(-1, null);
        scopes.push(module);
        for (int start = 0, end = 0; end < tokens.size(); end++) {
            if (tokens.get(end).kind != Kind.END) continue;
            if (start < end) {
                if (tokens.get(start).column == 0) readImports(tokens, start, end, facts, module);
                readDeclaration(tokens, start, end, facts, declarations);
            }
            start = end + 1;
        }
        for (int start = 0, end = 0; end < tokens.size(); end++) {
            if (tokens.get(end).kind != Kind.END) continue;
            if (start < end) {
                Token first = tokens.get(start);
                while (scopes.peek().headerColumn >= first.column) scopes.pop();
                int def = name(tokens, start, "async") ? start + 1 : start;
                CallScope scope = scopes.peek();
                if (name(tokens, def, "def") || name(tokens, def, "class")) {
                    if (scopes.size() > 64) throw new UnsupportedSource();
                    scope.shadow(token(tokens, def + 1).text);
                    scope = new CallScope(first.column, scope);
                    scopes.push(scope);
                    if (name(tokens, def, "def")) scope.parameters(tokens, def + 2);
                }
                if (first.column != 0 || !scope.clients.isEmpty()) {
                    readImports(tokens, start, end, facts, scope);
                }
                readCalls(tokens, start, end, facts, scope);
                int rhs = assignmentValue(tokens, start, end);
                if (rhs >= 0) {
                    String factory = clientFactory(tokens, rhs, scope.imports);
                    scope.shadow(first.text);
                    if (factory != null) {
                        if (scope.clients.size() < 64) scope.clients.put(first.text, factory);
                        else facts.usedOpaqueSyntax = true;
                    }
                } else if (name(tokens, start, "del")) {
                    scope.shadow(token(tokens, start + 1).text);
                }
            }
            start = end + 1;
        }
        return facts;
    }

    private static void readCalls(List<Token> tokens, int start, int end, Facts facts, CallScope scope) {
        for (int i = start; i < end; i++) {
            Token current = tokens.get(i);
            if (current.kind != Kind.NAME || !symbol(tokens, i + 1, "(")) continue;
            String name = tokens.get(i).text;
            if (name(tokens, i - 1, "def")) {
                record(facts, CALLBACKS, name);
                continue;
            }
            if (symbol(tokens, i - 1, ".")) {
                if (name(tokens, i - 2, "self") && !symbol(tokens, i - 3, ".")) {
                    if ("client".equals(name)) recordClientCall(facts, tokens, i, "self.client");
                    else record(facts, SELF_APIS, "self.", name);
                } else {
                    int root = i - 2;
                    while (symbol(tokens, root - 1, ".") && token(tokens, root - 2).kind == Kind.NAME
                            && i - root < 8) root -= 2;
                    Token receiver = token(tokens, root);
                    if (receiver.kind != Kind.NAME || symbol(tokens, root - 1, ".")) continue;
                    String client = scope.clients.get(receiver.text);
                    if (client != null && root == i - 2) {
                        recordClientMethod(facts, client, name);
                        continue;
                    }
                    String module = scope.imports.get(receiver.text);
                    if (module != null) {
                        StringBuilder path = new StringBuilder(module);
                        for (int part = root + 2; part <= i; part += 2) {
                            path.append('.').append(tokens.get(part).text);
                        }
                        recordSdkCall(facts, tokens, i, path.toString());
                    }
                }
            } else {
                String imported = scope.imports.get(name);
                if (imported != null) recordSdkCall(facts, tokens, i, imported);
                else if (!scope.localOpen && "open".equals(name)) facts.add(Category.STORAGE, "open");
            }
        }
    }

    private static int assignmentValue(List<Token> tokens, int start, int end) {
        if (tokens.get(start).kind != Kind.NAME) return -1;
        int op = start + 1;
        if (symbol(tokens, op, ":")) {
            int limit = Math.min(end, op + 64);
            while (op < limit && !symbol(tokens, op, "=")) {
                op = Math.max(op, tokens.get(op).closingIndex) + 1;
            }
        }
        return op < end && symbol(tokens, op, "=") && !symbol(tokens, op + 1, "=") ? op + 1 : -1;
    }

    private static String clientFactory(List<Token> tokens, int index, Map<String, String> imports) {
        Token receiver = token(tokens, index);
        if (receiver.kind != Kind.NAME) return null;
        String path = imports.get(receiver.text);
        int paren = index + 1;
        if (symbol(tokens, paren, ".")) {
            if (name(tokens, index, "self") && name(tokens, index + 2, "client")) path = "self.client";
            else if ("client_utils".equals(path) && token(tokens, index + 2).kind == Kind.NAME) {
                path += "." + token(tokens, index + 2).text;
            } else return null;
            paren += 2;
        }
        if (!"self.client".equals(path) && !"client_utils.get_client".equals(path)
                && !"client_utils.AccountClient".equals(path)) return null;
        if (!symbol(tokens, paren, "(") || token(tokens, tokens.get(paren).closingIndex + 1).kind != Kind.END) return null;
        return path;
    }

    private static void recordSdkCall(Facts facts, List<Token> tokens, int index, String path) {
        if ("client_utils.get_client".equals(path) || "client_utils.AccountClient".equals(path)) {
            recordClientCall(facts, tokens, index, path);
        } else if ("builtins.open".equals(path) || "io.open".equals(path)) {
            facts.add(Category.STORAGE, "open");
        } else {
            record(facts, SDK_APIS, path);
        }
    }

    private static void recordClientCall(Facts facts, List<Token> tokens, int index, String path) {
        int end = tokens.get(index + 1).closingIndex;
        Token method = token(tokens, end + 2);
        if (!symbol(tokens, end + 1, ".") || method.kind != Kind.NAME || !symbol(tokens, end + 3, "(")) return;
        recordClientMethod(facts, path, method.text);
    }

    private static void recordClientMethod(Facts facts, String path, String method) {
        Category category = SDK_APIS.get("client_utils." + method);
        if (category == Category.TELEGRAM || category == Category.STORAGE) {
            facts.add(category, path + "()." + method);
        }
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
            CallScope scope) {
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
                bindImport(scope.imports, facts, base, path);
            } else {
                bindImport(scope.imports, facts, base, from ? path : base);
            }
            scope.clients.remove(base);
            recordModule(facts, path);
            if (!symbol(tokens, i, ",")) break;
            i++;
        }
    }

    private static void bindImport(Map<String, String> imports, Facts facts, String name, String path) {
        String prior = imports.get(name);
        if (prior != null && !prior.equals(path)) {
            facts.usedOpaqueSyntax = true;
            omitAmbiguousApi(facts, prior);
            omitAmbiguousApi(facts, path);
            imports.put(name, "");
        } else if (imports.size() < 256 || prior != null) {
            imports.put(name, path);
        } else {
            facts.usedOpaqueSyntax = true;
        }
    }

    private static void omitAmbiguousApi(Facts facts, String path) {
        if ("client_utils.get_client".equals(path) || "client_utils.AccountClient".equals(path)) {
            facts.incomplete.add(Category.TELEGRAM);
            facts.incomplete.add(Category.STORAGE);
        }
        for (Map.Entry<String, Category> api : SDK_APIS.entrySet()) {
            if (api.getKey().equals(path) || api.getKey().startsWith(path + ".")) {
                facts.incomplete.add(api.getValue());
            }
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
                facts.pluginId = !facts.pluginIdSeen && i == start && key.column == 0
                        && value + 2 == end && literal.kind == Kind.STRING ? literal.text : null;
                facts.pluginIdSeen = true;
                continue;
            }
            if (i != start || key.column != 0 || !seen.add(key.text)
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
