/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.messenger;

import android.text.TextUtils;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicLong;

public final class ProfileUpdates {
    private final MessagesController controller;
    private final AtomicLong sequence = new AtomicLong();
    private final Field firstName = new Field(), lastName = new Field(), bio = new Field();
    private final Field birthday = new Field(), channel = new Field(), music = new Field();
    private long lastFullRequest;
    private boolean waitingForFullMusic;
    private TLRPC.Document pendingFirstMusic;

    ProfileUpdates(MessagesController controller) {
        this.controller = controller;
    }

    private final class Field {
        long acceptedRequest;
        long changedAt;

        boolean accept(long request) {
            if (request <= acceptedRequest) return false;
            acceptedRequest = request;
            changedAt = sequence.incrementAndGet();
            return true;
        }
    }

    public Change begin() {
        return new Change();
    }

    public final class Change {
        private final long order = sequence.incrementAndGet();
        private final long self = controller.getUserConfig().getClientUserId();
        private final int login = controller.getUserConfig().loginTime;

        private Change() {}

        public boolean isCurrent() {
            return self != 0 && controller.profileUpdates() == ProfileUpdates.this
                    && self == controller.getUserConfig().getClientUserId()
                    && login == controller.getUserConfig().loginTime;
        }

        public boolean apply(TLObject request, TLObject response) {
            if (!isCurrent()) return false;
            TLRPC.UserFull full = controller.getUserFull(self);
            boolean changed = false;
            boolean renamed = false;
            if (request instanceof TL_account.updateProfile) {
                if (!(response instanceof TLRPC.User) || ((TLRPC.User) response).id != self) return false;
                TL_account.updateProfile edit = (TL_account.updateProfile) request;
                TLRPC.User server = (TLRPC.User) response;
                TLRPC.User user = controller.getUserConfig().getCurrentUser();
                if (user == null || user.id != self) return false;
                TLRPC.User cached = controller.getUser(self);
                if ((edit.flags & 1) != 0 && firstName.accept(order)) {
                    String value = server.first_name != null ? server.first_name : edit.first_name;
                    setFirstName(user, value);
                    if (cached != null) setFirstName(cached, value);
                    renamed = true;
                }
                if ((edit.flags & 2) != 0 && lastName.accept(order)) {
                    String value = server.last_name != null ? server.last_name : edit.last_name;
                    setLastName(user, value);
                    if (cached != null) setLastName(cached, value);
                    renamed = true;
                }
                if ((edit.flags & 4) != 0 && bio.accept(order)) {
                    if (full != null) setBio(full, edit.about);
                    changed = true;
                }
                if (renamed) {
                    if (full != null) full.user = user;
                    ArrayList<TLRPC.User> users = new ArrayList<>(1);
                    users.add(user);
                    controller.getMessagesStorage().putUsersAndChats(users, null, false, true);
                    controller.getUserConfig().saveConfig(true);
                }
            } else if (request instanceof TL_account.updateBirthday) {
                if (!(response instanceof TLRPC.TL_boolTrue)) return false;
                if (birthday.accept(order)) {
                    if (full != null) setBirthday(full, ((TL_account.updateBirthday) request).birthday);
                    controller.invalidateContentSettings();
                    controller.getNotificationCenter().postNotificationName(NotificationCenter.premiumPromoUpdated);
                    changed = true;
                }
            } else if (request instanceof TL_account.updatePersonalChannel) {
                if (!(response instanceof TLRPC.TL_boolTrue)) return false;
                if (channel.accept(order)) {
                    long id = ((TL_account.updatePersonalChannel) request).channel.channel_id;
                    if (full != null) setChannel(full, id, id == full.personal_channel_id ? full.personal_channel_message : 0);
                    changed = true;
                }
            } else {
                return false;
            }
            if (changed && full != null) {
                controller.getMessagesStorage().updateUserInfo(full, false);
                controller.getNotificationCenter().postNotificationName(NotificationCenter.userInfoDidLoad, self, full);
            } else if (changed) {
                controller.loadFullUser(controller.getUserConfig().getCurrentUser(), 0, true);
            }
            if (changed || renamed) {
                controller.getNotificationCenter().postNotificationName(NotificationCenter.mainUserInfoChanged);
                if (renamed) controller.getNotificationCenter().postNotificationName(
                        NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_NAME);
            }
            return true;
        }

        public boolean confirmSong(TLRPC.Document document, boolean saved, MessagesController.SavedMusicList source) {
            if (!isCurrent() || document == null) return false;
            if (!music.accept(order)) return false;
            controller.getSavedMusicIds().update(document.id, saved);
            MessagesController.SavedMusicList playing = MediaController.getInstance().currentSavedMusicList;
            if (!isMyList(source)) source = null;
            if (!isMyList(playing)) playing = null;
            if (source != null) source.applySong(document, saved);
            if (playing != null && playing != source) playing.applySong(document, saved);
            final MessagesController.SavedMusicList list = source != null ? source : playing;
            final TLRPC.UserFull full = controller.getUserFull(self);
            if (saved) {
                publishMusic(document);
            } else if (full == null || full.saved_music == null || full.saved_music.id == document.id) {
                if (list != null && (!list.list.isEmpty() || list.endReached)) {
                    publishMusic(list.getFirstDocument());
                } else {
                    final TLRPC.TL_getSavedMusic first = new TLRPC.TL_getSavedMusic();
                    first.id = controller.getInputUser(self);
                    first.limit = 1;
                    controller.getConnectionsManager().sendRequest(first, (result, error) -> AndroidUtilities.runOnUIThread(() -> {
                        if (!isCurrent() || music.acceptedRequest != order) return;
                        if (result instanceof TLRPC.TL_savedMusic) {
                            TLRPC.TL_savedMusic page = (TLRPC.TL_savedMusic) result;
                            TLRPC.Document next = page.documents.isEmpty() ? null : page.documents.get(0);
                            if (next != null && next.id == document.id) next = null;
                            publishMusic(next);
                        } else {
                            publishMusic(null);
                            controller.loadFullUser(controller.getUserConfig().getCurrentUser(), 0, true);
                        }
                    }));
                }
            }
            if (playing != null) controller.getNotificationCenter().postNotificationName(NotificationCenter.musicListLoaded, playing);
            return true;
        }

        private boolean isMyList(MessagesController.SavedMusicList list) {
            return list != null && list.currentAccount == controller.currentAccount && list.dialogId == self && list.session.isCurrent();
        }

        boolean canApplyMusicPage() {
            return isCurrent() && music.changedAt <= order;
        }

        void receivedMusicPage(TLRPC.Document document) {
            if (canApplyMusicPage() && order >= lastFullRequest) publishMusic(document);
        }

        boolean confirmFirstMusic(TLRPC.Document document) {
            if (!isCurrent() || !music.accept(order)) return false;
            publishMusic(document);
            return true;
        }

        private void publishMusic(TLRPC.Document document) {
            TLRPC.UserFull full = controller.getUserFull(self);
            if (full == null) {
                pendingFirstMusic = document;
                waitingForFullMusic = true;
                controller.loadFullUser(controller.getUserConfig().getCurrentUser(), 0, true);
                return;
            }
            pendingFirstMusic = null;
            waitingForFullMusic = false;
            if (full.saved_music == document || full.saved_music != null && document != null
                    && full.saved_music.id == document.id) return;
            setMusic(full, document);
            music.changedAt = sequence.incrementAndGet();
            controller.getMessagesStorage().updateUserInfo(full, false);
            controller.getNotificationCenter().postNotificationName(NotificationCenter.profileMusicUpdated, self);
        }

        boolean merge(TLRPC.TL_users_userFull reply) {
            if (!isCurrent() || reply.full_user == null || reply.full_user.id != self) return false;
            if (order < lastFullRequest) return false;
            lastFullRequest = order;
            TLRPC.User user = controller.getUserConfig().getCurrentUser();
            if (user != null && user.id == self) {
                for (TLRPC.User incoming : reply.users) {
                    if (incoming == null || incoming.id != self) continue;
                    if (firstName.changedAt > order) setFirstName(incoming, user.first_name);
                    if (lastName.changedAt > order) setLastName(incoming, user.last_name);
                }
            }
            TLRPC.UserFull current = controller.getUserFull(self);
            TLRPC.UserFull incoming = reply.full_user;
            if (waitingForFullMusic) {
                setMusic(incoming, pendingFirstMusic);
                pendingFirstMusic = null;
                waitingForFullMusic = false;
            } else if (current != null && music.changedAt > order) {
                setMusic(incoming, current.saved_music);
            }
            if (current != null) {
                if (bio.changedAt > order) setBio(incoming, current.about);
                if (birthday.changedAt > order) setBirthday(incoming, current.birthday);
                if (channel.changedAt > order) setChannel(incoming, current.personal_channel_id, current.personal_channel_message);
            }
            return true;
        }
    }

    private static void setFirstName(TLRPC.User user, String value) {
        user.first_name = value;
        user.flags = TextUtils.isEmpty(value) ? user.flags & ~2 : user.flags | 2;
    }

    private static void setLastName(TLRPC.User user, String value) {
        user.last_name = value;
        user.flags = TextUtils.isEmpty(value) ? user.flags & ~4 : user.flags | 4;
    }

    private static void setBio(TLRPC.UserFull full, String value) {
        full.about = value;
        full.flags = TextUtils.isEmpty(value) ? full.flags & ~2 : full.flags | 2;
    }

    private static void setBirthday(TLRPC.UserFull full, TL_account.TL_birthday value) {
        full.birthday = value;
        full.flags2 = value == null ? full.flags2 & ~32 : full.flags2 | 32;
    }

    private static void setChannel(TLRPC.UserFull full, long id, int message) {
        full.personal_channel_id = id;
        full.personal_channel_message = id == 0 ? 0 : message;
        full.flags2 = id == 0 ? full.flags2 & ~64 : full.flags2 | 64;
    }

    private static void setMusic(TLRPC.UserFull full, TLRPC.Document value) {
        full.saved_music = value;
        full.flags2 = value == null ? full.flags2 & ~TLObject.FLAG_21 : full.flags2 | TLObject.FLAG_21;
    }
}
