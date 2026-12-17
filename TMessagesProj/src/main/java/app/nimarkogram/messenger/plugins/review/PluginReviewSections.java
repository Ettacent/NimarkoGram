/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.plugins.review;

import org.telegram.messenger.R;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.nimarkogram.messenger.plugins.review.PluginUpdateReview.Category;
import app.nimarkogram.messenger.plugins.review.PluginUpdateReview.Changes;
import app.nimarkogram.messenger.plugins.review.PluginUpdateReview.Status;

final class PluginReviewSections {
    enum Group {
        FOUND, ADDED, CHANGED, REMOVED, UNCHANGED
    }

    static final class Row {
        final Category category;
        final List<String> facts;
        final List<String> previous;

        Row(Category category, List<String> facts, List<String> previous) {
            this.category = category;
            this.facts = facts;
            this.previous = previous;
        }
    }

    private static final Pattern PACKAGE = Pattern.compile("^[a-zA-Z0-9._-]+");
    final Map<Group, List<Row>> groups = new EnumMap<>(Group.class);
    final List<Category> omitted = new ArrayList<>();
    final boolean first;
    final boolean incomplete;

    PluginReviewSections(PluginUpdateReview.Report report) {
        first = report.status == Status.FIRST_INSTALL || report.status == Status.FIRST_INCOMPLETE;
        incomplete = report.status == Status.INCOMPLETE || report.status == Status.FIRST_INCOMPLETE;
        for (Category category : Category.values()) {
            Changes changes = report.changes.get(category);
            if (changes == null) continue;
            if (changes.incomplete) {
                omitted.add(category);
                continue;
            }
            if (first) {
                add(Group.FOUND, category, changes.added, null);
                continue;
            }
            if (changes.added.isEmpty() || changes.removed.isEmpty()) {
                add(Group.ADDED, category, changes.added, null);
                add(Group.REMOVED, category, changes.removed, null);
            } else if (category == Category.HOST_REQUIREMENTS || category == Category.DEPENDENCIES) {
                compareRequirements(category, changes);
            } else {
                compareReferences(category, changes);
            }
            add(Group.UNCHANGED, category, changes.unchanged, null);
        }
    }

    private void add(Group group, Category category, List<String> facts, List<String> previous) {
        if (facts.isEmpty()) return;
        groups.computeIfAbsent(group, ignored -> new ArrayList<>()).add(new Row(category, facts, previous));
    }

    private static Set<Integer> descriptions(Category category, List<String> facts) {
        Set<Integer> result = new HashSet<>();
        for (String value : facts) result.add(description(category, value));
        return result;
    }

    private void compareReferences(Category category, Changes changes) {
        Set<Integer> common = descriptions(category, changes.added);
        common.retainAll(descriptions(category, changes.removed));
        List<String> added = new ArrayList<>(), removed = new ArrayList<>();
        List<String> before = new ArrayList<>(), after = new ArrayList<>();
        for (String value : changes.added) {
            (common.contains(description(category, value)) ? after : added).add(value);
        }
        for (String value : changes.removed) {
            (common.contains(description(category, value)) ? before : removed).add(value);
        }
        add(Group.ADDED, category, added, null);
        add(Group.CHANGED, category, after, before);
        add(Group.REMOVED, category, removed, null);
    }

    private static String key(Category category, String fact) {
        if (category == Category.HOST_REQUIREMENTS) return fact.substring(0, fact.indexOf(' '));
        Matcher name = PACKAGE.matcher(fact);
        return name.find() ? name.group().toLowerCase(Locale.ROOT).replaceAll("[-_.]+", "-") : fact;
    }

    private static Map<String, String> unique(Category category, List<String> facts, List<String> unchanged) {
        Map<String, String> result = new HashMap<>();
        for (String value : facts) {
            String name = key(category, value);
            result.put(name, result.containsKey(name) ? null : value);
        }
        for (String value : unchanged) result.remove(key(category, value));
        return result;
    }

    private void compareRequirements(Category category, Changes changes) {
        Map<String, String> before = unique(category, changes.removed, changes.unchanged);
        Map<String, String> after = unique(category, changes.added, changes.unchanged);
        List<String> added = new ArrayList<>();
        List<String> removed = new ArrayList<>(changes.removed);
        List<String> current = new ArrayList<>(), previous = new ArrayList<>();
        for (String value : changes.added) {
            String name = key(category, value);
            String old = before.get(name);
            if (old == null || after.get(name) == null) {
                added.add(value);
            } else {
                current.add(value);
                previous.add(old);
                removed.remove(old);
            }
        }
        add(Group.ADDED, category, added, null);
        add(Group.CHANGED, category, current, previous);
        add(Group.REMOVED, category, removed, null);
    }

    static int title(Category category) {
        switch (category) {
            case HOST_REQUIREMENTS: return R.string.NM_PluginReviewHost;
            case DEPENDENCIES: return R.string.NM_PluginReviewDependencies;
            case DECLARED_APIS: return R.string.NM_PluginReviewDeclaredApis;
            case TELEGRAM: return R.string.NM_PluginReviewTelegram;
            case HANDLERS: return R.string.NM_PluginReviewHandlers;
            case INTERFACE: return R.string.NM_PluginReviewInterface;
            case STORAGE: return R.string.NM_PluginReviewStorage;
            case NETWORK: return R.string.NM_PluginReviewNetwork;
            case JAVA_BRIDGE: return R.string.NM_PluginReviewJavaBridge;
        }
        throw new AssertionError(category);
    }

    static int icon(Category category) {
        switch (category) {
            case HOST_REQUIREMENTS: return R.drawable.msg2_devices;
            case DEPENDENCIES: return R.drawable.msg_plugins;
            case DECLARED_APIS: return R.drawable.msg2_permissions;
            case TELEGRAM: return R.drawable.msg_discussion;
            case HANDLERS: return R.drawable.msg_notifications;
            case INTERFACE: return R.drawable.msg_customize;
            case STORAGE: return R.drawable.msg2_folder;
            case NETWORK: return R.drawable.msg_language;
            case JAVA_BRIDGE: return R.drawable.msg_settings;
        }
        throw new AssertionError(category);
    }

    static int description(Category category, String fact) {
        if (category == Category.DEPENDENCIES) return R.string.NM_PluginReviewUsesLibraries;
        if (category == Category.DECLARED_APIS && !PluginUpdateReview.isCallback(fact)) fact = "self." + fact;
        if (category == Category.NETWORK) return R.string.NM_PluginReviewNetworking;
        if (category == Category.HOST_REQUIREMENTS) {
            switch (key(category, fact)) {
                case "__host__": return R.string.NM_PluginReviewHostName;
                case "__min_version__": return R.string.NM_PluginReviewMinimum;
                case "__app_version__": return R.string.NM_PluginReviewAppVersion;
                case "__sdk_version__": return R.string.NM_PluginReviewSdkVersion;
            }
        }
        int client = fact.indexOf("().");
        if (client >= 0) fact = "client_utils." + fact.substring(client + 3);
        switch (fact) {
            case "client_utils.send_message":
            case "client_utils.send_text": return R.string.NM_PluginReviewSendText;
            case "client_utils.send_photo": return R.string.NM_PluginReviewSendPhoto;
            case "client_utils.send_video": return R.string.NM_PluginReviewSendVideo;
            case "client_utils.send_audio": return R.string.NM_PluginReviewSendAudio;
            case "client_utils.send_document": return R.string.NM_PluginReviewSendDocument;
            case "client_utils.edit_message": return R.string.NM_PluginReviewEditMessage;
            case "client_utils.send_request":
            case "client_utils.get_connections_manager": return R.string.NM_PluginReviewRequest;
            case "client_utils.get_messages_controller":
            case "client_utils.get_send_messages_helper": return R.string.NM_PluginReviewMessages;
            case "client_utils.get_contacts_controller": return R.string.NM_PluginReviewContacts;
            case "client_utils.get_messages_storage": return R.string.NM_PluginReviewHistory;
            case "client_utils.get_account_instance":
            case "client_utils.get_user_config": return R.string.NM_PluginReviewAccount;
            case "client_utils.get_secret_chat_helper": return R.string.NM_PluginReviewSecret;
            case "on_plugin_load":
            case "on_plugin_unload": return R.string.NM_PluginReviewLifecycle;
            case "self.add_on_send_message_hook":
            case "on_send_message_hook": return R.string.NM_PluginReviewOnSend;
            case "pre_request_hook":
            case "post_request_hook": return R.string.NM_PluginReviewOnRequest;
            case "self.add_hook":
            case "self.remove_hook":
            case "client_utils.observe_notifications":
            case "on_app_event":
            case "on_update_hook":
            case "on_updates_hook": return R.string.NM_PluginReviewOnEvent;
            case "intents":
            case "self.add_intent_hook":
            case "self.remove_intent_hook": return R.string.NM_PluginReviewExternal;
            case "self.add_menu_item":
            case "self.remove_menu_item": return R.string.NM_PluginReviewMenu;
            case "self.get_setting":
            case "self.set_setting":
            case "self.export_settings":
            case "self.import_settings":
            case "self.reload_settings":
            case "create_settings": return R.string.NM_PluginReviewSettings;
            case "android_utils.run_on_ui_thread":
            case "plugin_ui.post_owned_ui":
            case "client_utils.get_last_fragment": return R.string.NM_PluginReviewScreen;
            case "android_utils.copy_to_clipboard": return R.string.NM_PluginReviewClipboard;
            case "open": return R.string.NM_PluginReviewFiles;
            case "self.add_file_hook":
            case "self.remove_file_hook": return R.string.NM_PluginReviewFileActions;
            case "file_utils.read_file":
            case "file_utils.read_file_bytes": return R.string.NM_PluginReviewReadFiles;
            case "file_utils.write_file":
            case "file_utils.write_file_bytes": return R.string.NM_PluginReviewWriteFiles;
            case "file_utils.delete_file": return R.string.NM_PluginReviewDeleteFiles;
            case "file_utils":
            case "pathlib":
            case "shutil": return R.string.NM_PluginReviewFileTools;
            case "sqlite3": return R.string.NM_PluginReviewDatabase;
            case "client_utils.get_file_loader":
            case "client_utils.get_download_controller": return R.string.NM_PluginReviewDownloads;
            case "java":
            case "hook_utils": return R.string.NM_PluginReviewJavaTools;
            case "java.jclass":
            case "hook_utils.java_class":
            case "hook_utils.get_method":
            case "hook_utils.get_constructor":
            case "hook_utils.get_field":
            case "hook_utils.find_class": return R.string.NM_PluginReviewFind;
            case "hook_utils.get_private_field":
            case "hook_utils.get_static_private_field": return R.string.NM_PluginReviewReadField;
            case "hook_utils.set_private_field":
            case "hook_utils.set_static_private_field": return R.string.NM_PluginReviewWriteField;
            case "self.hook_all_methods":
            case "self.hook_all_constructors": return R.string.NM_PluginReviewInterceptMany;
            case "self.hook_method":
            case "self.hook_call_site":
            case "self.hook_field_read":
            case "self.hook_field_write":
            case "self.hook_string_constant":
            case "before_hooked_method":
            case "after_hooked_method": return R.string.NM_PluginReviewIntercept;
            case "self.unhook_partial":
            case "self.unhook_method": return R.string.NM_PluginReviewStopHook;
            case "self.hook_return_value":
            case "replace_hooked_method": return R.string.NM_PluginReviewReplace;
        }
        if (fact.startsWith("ui.settings")) return R.string.NM_PluginReviewSettings;
        if (fact.startsWith("ui.alert") || fact.startsWith("ui.bulletin") || fact.equals("plugin_ui.show_bulletin")) {
            return R.string.NM_PluginReviewDisplay;
        }
        return category == Category.DECLARED_APIS ? R.string.NM_PluginReviewUsesApis : title(category);
    }
}
