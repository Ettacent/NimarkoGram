// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

final class FeedGroups {
    static final int MAX_GROUPS = 24;
    static final int MAX_SOURCES = 16;
    static final int MAX_NAME_LENGTH = 12;
    private static final int LEGACY_NAME_UTF16_LIMIT = 48;

    static final class Group {
        final String id;
        final String name;
        final List<Long> peers;

        Group(String id, String name, Collection<Long> peers) {
            this.id = id;
            this.name = name.trim();
            LinkedHashSet<Long> uniquePeers = new LinkedHashSet<>(peers);
            if (id.isEmpty() || this.name.isEmpty() || this.name.length() > FeedCategoryName.MAX_UTF16
                    || (this.name.length() > LEGACY_NAME_UTF16_LIMIT && FeedCategoryName.length(this.name) > MAX_NAME_LENGTH)
                    || uniquePeers.size() > MAX_SOURCES
                    || uniquePeers.stream().anyMatch(peer -> peer == null || peer <= 0)) {
                throw new IllegalArgumentException();
            }
            this.peers = Collections.unmodifiableList(new ArrayList<>(uniquePeers));
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Group)) {
                return false;
            }
            Group group = (Group) other;
            return id.equals(group.id) && name.equals(group.name) && peers.equals(group.peers);
        }

        @Override
        public int hashCode() {
            return Objects.hash(id, name, peers);
        }
    }

    final List<Group> groups;
    final String selected;

    FeedGroups(List<Group> groups, String selected) {
        this.groups = Collections.unmodifiableList(new ArrayList<>(groups));
        this.selected = find(selected) != null ? selected : groups.isEmpty() ? "" : groups.get(0).id;
    }

    Group find(String id) {
        for (Group group : groups) {
            if (group.id.equals(id)) {
                return group;
            }
        }
        return null;
    }

    boolean canName(String id, String name) {
        String candidate = comparisonName(name);
        for (Group group : groups) {
            if (!group.id.equals(id) && comparisonName(group.name).equalsIgnoreCase(candidate)) {
                return false;
            }
        }
        return true;
    }

    private static String comparisonName(String name) {
        return Normalizer.normalize(FeedCategoryName.trimmed(name), Normalizer.Form.NFC);
    }

    FeedGroups select(String id) {
        return new FeedGroups(groups, id);
    }

    Group nextGroup() {
        final int count = groups.size();
        if (count < 2) return null;
        for (int i = 0; i < count; i++) {
            if (selected.equals(groups.get(i).id)) return groups.get((i + 1) % count);
        }
        return null;
    }

    FeedGroups save(Group expected, Group updated) {
        List<Group> next = new ArrayList<>(groups);
        Group current = find(updated.id);
        boolean renamed = current == null || !current.name.equals(updated.name);
        if (!Objects.equals(current, expected)) {
            throw new IllegalArgumentException();
        }
        if (renamed && (FeedCategoryName.trimmed(updated.name).isEmpty() || FeedCategoryName.length(updated.name) > MAX_NAME_LENGTH
                || !canName(updated.id, updated.name))) {
            throw new IllegalArgumentException();
        }
        if (current == null) {
            if (updated.peers.isEmpty() || next.size() >= MAX_GROUPS) {
                throw new IllegalArgumentException();
            }
            next.add(updated);
        } else {
            next.set(next.indexOf(current), updated);
        }
        return new FeedGroups(next, updated.id);
    }

    FeedGroups withoutChannel(long peer) {
        List<Group> next = new ArrayList<>(groups);
        boolean removed = false;
        for (int i = 0; i < next.size(); i++) {
            Group group = next.get(i);
            if (!group.peers.contains(peer)) continue;
            List<Long> peers = new ArrayList<>(group.peers);
            peers.remove(Long.valueOf(peer));
            next.set(i, new Group(group.id, group.name, peers));
            removed = true;
        }
        return removed ? new FeedGroups(next, selected) : this;
    }

    FeedGroups delete(Group expected) {
        List<Group> next = new ArrayList<>(groups);
        if (!next.remove(expected)) {
            throw new IllegalArgumentException();
        }
        return new FeedGroups(next, selected);
    }
}
