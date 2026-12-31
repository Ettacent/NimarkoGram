/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.messenger;

import static org.telegram.messenger.NotificationsController.TYPE_PRIVATE;
import static org.telegram.messenger.NotificationsController.TYPE_REACTIONS_MESSAGES;
import static org.telegram.messenger.NotificationsController.TYPE_REACTIONS_STORIES;

import android.content.SharedPreferences;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tlgen.*;
import org.telegram.ui.NotificationsSoundActivity;

public class NotificationsSettingsFacade {

    public final static String PROPERTY_NOTIFY = "notify2_";
    public final static String PROPERTY_CUSTOM = "custom_";
    public final static String PROPERTY_NOTIFY_UNTIL = "notifyuntil_";
    public final static String PROPERTY_CONTENT_PREVIEW = "content_preview_";
    public final static String PROPERTY_SILENT  = "silent_";
    public final static String PROPERTY_STORIES_NOTIFY = "stories_";

    private final int currentAccount;
    private final java.util.concurrent.ConcurrentHashMap<String, Object> pending = new java.util.concurrent.ConcurrentHashMap<>();

    public NotificationsSettingsFacade(int currentAccount) {
        this.currentAccount = currentAccount;
    }


    public boolean isDefault(long dialogId, long topicId) {
        String key = NotificationsController.getSharedPrefKey(dialogId, topicId, true);
        return false;
    }

    void discardPending(long dialogId, long topicId) {
        pending.remove(NotificationsController.getSharedPrefKey(dialogId, topicId));
    }

    public void clearPreference(long dialogId, long topicId) {
        String key = NotificationsController.getSharedPrefKey(dialogId, topicId, true);
        pending.remove(key);
        getPreferences().edit()
                .remove(PROPERTY_NOTIFY + key)
                .remove(PROPERTY_CUSTOM + key)
                .remove(PROPERTY_NOTIFY_UNTIL + key)
                .remove(PROPERTY_CONTENT_PREVIEW + key)
                .remove(PROPERTY_SILENT + key)
                .remove(PROPERTY_STORIES_NOTIFY + key)
                .apply();

    }


    public int getProperty(String property, long dialogId, long topicId, int defaultValue) {
        String key = NotificationsController.getSharedPrefKey(dialogId, topicId, true);
        if (getPreferences().contains(property + key)) {
            return getPreferences().getInt(property + key, defaultValue);
        }
        key = NotificationsController.getSharedPrefKey(dialogId, 0, true);
        return getPreferences().getInt(property + key, defaultValue);
    }

    public long getProperty(String property, long dialogId, long topicId, long defaultValue) {
        String key = NotificationsController.getSharedPrefKey(dialogId, topicId, true);
        if (getPreferences().contains(property + key)) {
            return getPreferences().getLong(property + key, defaultValue);
        }
        key = NotificationsController.getSharedPrefKey(dialogId, 0, true);
        return getPreferences().getLong(property + key, defaultValue);
    }

    public boolean getProperty(String property, long dialogId, long topicId, boolean defaultValue) {
        String key = NotificationsController.getSharedPrefKey(dialogId, topicId);
        if (getPreferences().contains(property + key)) {
            return getPreferences().getBoolean(property + key, defaultValue);
        }
        key = NotificationsController.getSharedPrefKey(dialogId, 0);
        return getPreferences().getBoolean(property + key, defaultValue);
    }

    public String getPropertyString(String property, long dialogId, long topicId, String defaultValue) {
        String key = NotificationsController.getSharedPrefKey(dialogId, topicId);
        if (getPreferences().contains(property + key)) {
            return getPreferences().getString(property + key, defaultValue);
        }
        key = NotificationsController.getSharedPrefKey(dialogId, 0);
        return getPreferences().getString(property + key, defaultValue);
    }


    public void removeProperty(String property, long dialogId, long topicId) {
        String key = NotificationsController.getSharedPrefKey(dialogId, topicId);
        pending.remove(key);
        getPreferences().edit().remove(property + key).apply();
    }

    private SharedPreferences getPreferences() {
        return MessagesController.getNotificationsSettings(currentAccount);
    }

    public void applyDialogNotificationsSettings(long dialogId, long topicId, TLGen_PeerNotifySettings settings) {
        if (settings == null) return;
        FileLoader.TransferOwner owner = FileLoader.captureTransferOwner(currentAccount);
        if (!owner.isCurrent()) return;
        String key = NotificationsController.getSharedPrefKey(dialogId, topicId);
        Object request = new Object();
        pending.put(key, request);
        if (!Utilities.globalQueue.postRunnable(() -> {
            if (pending.get(key) != request || !owner.isCurrent()) {
                pending.remove(key, request);
                return;
            }
            SharedPreferences.Editor editor = getPreferences().edit();
            try {
                applySoundSettings(settings.android_sound, editor, dialogId, topicId, 0, false);
            } catch (RuntimeException e) {
                FileLog.e(e);
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (!pending.remove(key, request) || !owner.isCurrent()) return;
                commitDialogSettings(dialogId, topicId, key, settings, editor);
            });
        })) pending.remove(key, request);
    }

    private void commitDialogSettings(long dialogId, long topicId, String key, TLGen_PeerNotifySettings settings,
                                      SharedPreferences.Editor editor) {
        SharedPreferences preferences = getPreferences();
        int oldMode = preferences.getInt(PROPERTY_NOTIFY + key, -1);
        int oldUntil = preferences.getInt(PROPERTY_NOTIFY_UNTIL + key, 0);
        if ((settings.flags & 2) != 0) {
            editor.putBoolean(PROPERTY_SILENT + key, settings.silent);
        } else {
            editor.remove(PROPERTY_SILENT + key);
        }
        if ((settings.flags & 64) != 0) {
            editor.putBoolean(PROPERTY_STORIES_NOTIFY + key, !settings.stories_muted);
        } else {
            editor.remove(PROPERTY_STORIES_NOTIFY + key);
        }

        int mode = -1;
        int until = 0;
        if ((settings.flags & 4) != 0) {
            int now = ConnectionsManager.getInstance(currentAccount).getCurrentTime();
            if (settings.mute_until <= now) {
                mode = 0;
            } else if (settings.mute_until == Integer.MAX_VALUE || settings.mute_until > now + 365L * 24 * 3600) {
                mode = 2;
            } else {
                mode = 3;
                until = settings.mute_until;
            }
        }
        if (mode == -1) editor.remove(PROPERTY_NOTIFY + key);
        else editor.putInt(PROPERTY_NOTIFY + key, mode);
        if (mode == 3) editor.putInt(PROPERTY_NOTIFY_UNTIL + key, until);
        else editor.remove(PROPERTY_NOTIFY_UNTIL + key);
        editor.apply();

        if (topicId == 0) {
            TLGen_Dialog dialog = MessagesController.getInstance(currentAccount).dialogs_dict.get(dialogId);
            if (dialog != null) dialog.notify_settings = settings;
            MessagesStorage.getInstance(currentAccount).setDialogFlags(dialogId, mode >= 2 ? ((long) until << 32) | 1 : 0);
            if (mode >= 2) NotificationsController.getInstance(currentAccount).removeNotificationsForDialog(dialogId);
        }
        if (mode != oldMode || until != oldUntil) {
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.notificationsSettingsUpdated);
        }
    }

    public void applySoundSettings(TLGen_NotificationSound settings, SharedPreferences.Editor editor, long dialogId, long topicId, int globalType, boolean serverUpdate) {
        if (settings == null) {
            return;
        }
        String soundPref;
        String soundPathPref;
        String soundDocPref;
        if (dialogId != 0) {
            String key = NotificationsController.getSharedPrefKey(dialogId, topicId, true);
            soundPref = "sound_" + key;
            soundPathPref = "sound_path_" + key;
            soundDocPref = "sound_document_id_" + key;
        } else {
            if (globalType == NotificationsController.TYPE_GROUP) {
                soundPref = "GroupSound";
                soundDocPref = "GroupSoundDocId";
                soundPathPref = "GroupSoundPath";
            } else if (globalType == NotificationsController.TYPE_STORIES) {
                soundPref = "StoriesSound";
                soundDocPref = "StoriesSoundDocId";
                soundPathPref = "StoriesSoundPath";
            } else if (globalType == TYPE_PRIVATE) {
                soundPref = "GlobalSound";
                soundDocPref = "GlobalSoundDocId";
                soundPathPref = "GlobalSoundPath";
            } else if (globalType == TYPE_REACTIONS_MESSAGES || globalType == TYPE_REACTIONS_STORIES) {
                soundPref = "ReactionSound";
                soundDocPref = "ReactionSoundDocId";
                soundPathPref = "ReactionSoundPath";
            } else {
                soundPref = "ChannelSound";
                soundDocPref = "ChannelSoundDocId";
                soundPathPref = "ChannelSoundPath";
            }
        }

        if (settings instanceof TLGen_NotificationSound_notificationSoundLocal) {
            TLGen_NotificationSound_notificationSoundLocal localSound = (TLGen_NotificationSound_notificationSoundLocal) settings;
            if ("Default".equalsIgnoreCase(localSound.data)) {
                settings = new TLGen_NotificationSound_notificationSoundDefault();
            } else if ("NoSound".equalsIgnoreCase(localSound.data)) {
                settings = new TLGen_NotificationSound_notificationSoundNone();
            } else {
                String path = NotificationsSoundActivity.findRingtonePathByName(localSound.title);
                if (path == null) {
                    return;
                } else {
                    localSound.data = path;
                }
            }
        }

        if (settings instanceof TLGen_NotificationSound_notificationSoundDefault) {
            editor.putString(soundPref, "Default");
            editor.putString(soundPathPref, "Default");
            editor.remove(soundDocPref);
        } else if (settings instanceof TLGen_NotificationSound_notificationSoundNone) {
            editor.putString(soundPref, "NoSound");
            editor.putString(soundPathPref, "NoSound");
            editor.remove(soundDocPref);
        } else if (settings instanceof TLGen_NotificationSound_notificationSoundLocal) {
            TLGen_NotificationSound_notificationSoundLocal localSound = (TLGen_NotificationSound_notificationSoundLocal) settings;
            editor.putString(soundPref, localSound.title);
            editor.putString(soundPathPref, localSound.data);
            editor.remove(soundDocPref);
        } else if (settings instanceof TLGen_NotificationSound_notificationSoundRingtone) {
            TLGen_NotificationSound_notificationSoundRingtone soundRingtone = (TLGen_NotificationSound_notificationSoundRingtone) settings;
            editor.putLong(soundDocPref, soundRingtone.id);
            MediaDataController.getInstance(currentAccount).checkRingtones(true);
            MediaDataController.getInstance(currentAccount).ringtoneDataStore.getDocument(soundRingtone.id);
        }
        if (dialogId != 0 && (settings instanceof TLGen_NotificationSound_notificationSoundRingtone
                || settings instanceof TLGen_NotificationSound_notificationSoundLocal
                || settings instanceof TLGen_NotificationSound_notificationSoundNone)) {
            editor.putBoolean("custom_" + NotificationsController.getSharedPrefKey(dialogId, topicId, true), true);
        }
    }

    public void setSettingsForDialog(SharedPreferences.Editor editor, TLGen_Dialog dialog, TLGen_PeerNotifySettings notify_settings) {
        long dialogId = MessageObject.getPeerId(dialog.peer);
        discardPending(dialogId, 0);

        if ((dialog.notify_settings.flags & 2) != 0) {
            editor.putBoolean(PROPERTY_SILENT + dialogId, dialog.notify_settings.silent);
        } else {
            editor.remove(PROPERTY_SILENT + dialogId);
        }
        ConnectionsManager connectionsManager = ConnectionsManager.getInstance(currentAccount);
        if ((dialog.notify_settings.flags & 4) != 0) {
            if (dialog.notify_settings.mute_until > connectionsManager.getCurrentTime()) {
                if (dialog.notify_settings.mute_until > connectionsManager.getCurrentTime() + 60 * 60 * 24 * 365) {
                    editor.putInt(PROPERTY_NOTIFY + dialogId, 2);
                    dialog.notify_settings.mute_until = Integer.MAX_VALUE;
                } else {
                    editor.putInt(PROPERTY_NOTIFY + dialogId, 3);
                    editor.putInt(PROPERTY_NOTIFY_UNTIL + dialogId, dialog.notify_settings.mute_until);
                }
            } else {
                editor.putInt(PROPERTY_NOTIFY + dialogId, 0);
            }
        } else {
            editor.remove(PROPERTY_NOTIFY + dialogId);
        }
    }
}
