// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import app.nimarkogram.messenger.feed.NativeFeedSources;
import org.telegram.messenger.UserConfig;

import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

public final class TimelineSourceConfig {
    private static final TimelineSourceConfig[] instances = new TimelineSourceConfig[UserConfig.MAX_ACCOUNT_COUNT];

    public static synchronized TimelineSourceConfig getInstance(int account) {
        if (instances[account] == null) instances[account] = new TimelineSourceConfig(account);
        return instances[account];
    }

    public static final class Category {
        private final int id;
        private final String title;
        private final Set<Long> channels;

        Category(int id, String title, Set<Long> channels) {
            this.id = id;
            this.title = title;
            this.channels = Collections.unmodifiableSet(channels);
        }

        public int getId() { return id; }
        public String getTitle() { return title; }
        public Set<Long> getChannels() { return channels; }
        public boolean isHidden() { return false; }
    }

    public static final class Snapshot {
        private final Category category;
        private final int generation;

        Snapshot(Category category, int generation) {
            this.category = category;
            this.generation = generation;
        }

        public Set<Long> getCategoryChannels() { return category.channels; }
        public int getGeneration() { return generation; }
        public int getBaseGeneration() { return generation; }
        public boolean getIncludeArchived() { return true; }
        public boolean isIncluded(long dialogId) { return category.channels.contains(dialogId); }
        public boolean hasSameFilter(Snapshot other) {
            return other != null && category.id == other.category.id && category.channels.equals(other.category.channels);
        }
    }

    private final int account;
    private volatile Snapshot selected;
    private long sourceGeneration;
    private String sourceId;
    private volatile long owner, session;
    private volatile int loginTime;

    boolean currentSession() {
        UserConfig user = UserConfig.getInstance(account);
        return UserConfig.selectedAccount == account && user.loginTime == loginTime
                && app.nimarkogram.messenger.notifications.InAppNotifications.isCurrent(account, owner, session);
    }

    boolean adoptEquivalentSelection(java.util.function.BooleanSupplier rowsAreCurrent) {
        if (!currentSession()) return false;
        NativeFeedSources.Snapshot target = NativeFeedSources.snapshot(account);
        Snapshot old = selected;
        if (Objects.equals(sourceId, target.id()) || target.id().isEmpty()
                || target.dialogs().isEmpty() || !old.category.channels.equals(target.dialogs())
                || !rowsAreCurrent.getAsBoolean()) return false;
        sourceId = target.id();
        sourceGeneration = target.generation();
        selected = new Snapshot(new Category(old.category.id, target.name(), old.category.channels), old.generation);
        return true;
    }

    boolean adoptRename(NativeFeedSources.Snapshot target) {
        Snapshot old = selected;
        if (old == null || !currentSession() || !Objects.equals(sourceId, target.id())
                || target.generation() != sourceGeneration || Objects.equals(old.category.title, target.name())
                || !old.category.channels.equals(target.dialogs())) return false;
        selected = new Snapshot(new Category(old.category.id, target.name(), old.category.channels), old.generation);
        return true;
    }

    boolean adoptEditedExpansion(NativeFeedSources.Snapshot target, java.util.function.BooleanSupplier rowsAreCurrent) {
        Snapshot old = selected;
        Set<Long> channels = old.getCategoryChannels();
        if (!currentSession() || !Objects.equals(sourceId, target.id()) || channels.isEmpty()
                || target.dialogs().size() <= channels.size() || !target.dialogs().containsAll(channels)
                || !rowsAreCurrent.getAsBoolean()) return false;
        sourceGeneration = target.generation();
        selected = new Snapshot(new Category(old.category.id, target.name(), target.dialogs()), old.generation + 1);
        return true;
    }

    boolean adoptNarrowedSelection(NativeFeedSources.Snapshot target) {
        if (!currentSession()) return false;
        Snapshot old = selected;
        if (Objects.equals(sourceId, target.id()) || target.id().isEmpty() || target.dialogs().isEmpty()
                || old.category.channels.equals(target.dialogs()) || !old.category.channels.containsAll(target.dialogs())) return false;
        sourceId = target.id();
        sourceGeneration = target.generation();
        selected = new Snapshot(new Category(old.category.id, target.name(), target.dialogs()), old.generation + 1);
        return true;
    }

    private TimelineSourceConfig(int account) {
        this.account = account;
        refresh();
    }

    boolean refresh() {
        NativeFeedSources.Snapshot sources = NativeFeedSources.snapshot(account);
        if (adoptRename(sources)) return false;
        UserConfig user = UserConfig.getInstance(account);
        owner = user.getClientUserId();
        session = app.nimarkogram.messenger.notifications.InAppNotifications.session(account);
        loginTime = user.loginTime;
        String id = sources.id();
        String title = sources.name();
        long generation = sources.generation();
        HashSet<Long> dialogs = new HashSet<>();
        if (id != null && !id.isEmpty()) {
            for (Long did : sources.dialogs()) {
                if (did != null && did < 0 && did != Long.MIN_VALUE) dialogs.add(did);
            }
        }
        Snapshot old = selected;
        boolean sameId = Objects.equals(sourceId, id);
        if (old != null && sameId && generation == sourceGeneration
                && Objects.equals(old.category.title, title) && dialogs.equals(old.category.channels)) return false;
        int categoryId = old == null ? 1 : old.category.id + (sameId ? 0 : 1);
        sourceId = id;
        sourceGeneration = generation;
        selected = new Snapshot(new Category(categoryId, title, dialogs), old == null ? 1 : old.generation + 1);
        return true;
    }

    String getSelectedSourceId() { return sourceId; }

    public Snapshot snapshot() { return selected; }
    public int getGeneration() { return selected.generation; }
    public int getSelectedCategoryId() { return selected.category.id; }
    public Category getSelectedCategory() { return selected.category; }
    public Category getCategory(int id) { return selected.category.id == id ? selected.category : null; }
    public boolean isIncludeArchived() { return true; }
    public boolean isShownInFeed(long did) { return currentSession() && selected.isIncluded(did); }
}
