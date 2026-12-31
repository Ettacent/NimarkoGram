/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import android.content.SharedPreferences;
import android.util.Pair;
import android.util.SparseArray;

import androidx.collection.LongSparseArray;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteException;
import org.telegram.SQLite.SQLitePreparedStatement;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.tlgen.*;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.LaunchActivity;

import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.function.Consumer;

public class DownloadController extends BaseController implements NotificationCenter.NotificationCenterDelegate {

    public interface FileDownloadProgressListener {
        void onFailedDownload(String fileName, boolean canceled);
        void onSuccessDownload(String fileName);
        void onProgressDownload(String fileName, long downloadSize, long totalSize);
        void onProgressUpload(String fileName, long downloadSize, long totalSize, boolean isEncrypted);
        int getObserverTag();
    }

    public static final int AUTODOWNLOAD_TYPE_PHOTO = 1;
    public static final int AUTODOWNLOAD_TYPE_AUDIO = 2;
    public static final int AUTODOWNLOAD_TYPE_VIDEO = 4;
    public static final int AUTODOWNLOAD_TYPE_DOCUMENT = 8;

    public static final int PRESET_NUM_CONTACT = 0;
    public static final int PRESET_NUM_PM = 1;
    public static final int PRESET_NUM_GROUP = 2;
    public static final int PRESET_NUM_CHANNEL = 3;

    public static final int PRESET_SIZE_NUM_PHOTO = 0;
    public static final int PRESET_SIZE_NUM_VIDEO = 1;
    public static final int PRESET_SIZE_NUM_DOCUMENT = 2;
    public static final int PRESET_SIZE_NUM_AUDIO = 3;

    private int lastCheckMask = 0;
    private int deferredDownloadMask;
    private ArrayList<DownloadObject> photoDownloadQueue = new ArrayList<>();
    private ArrayList<DownloadObject> audioDownloadQueue = new ArrayList<>();
    private ArrayList<DownloadObject> documentDownloadQueue = new ArrayList<>();
    private ArrayList<DownloadObject> videoDownloadQueue = new ArrayList<>();
    private HashMap<String, DownloadObject> downloadQueueKeys = new HashMap<>();
    private HashMap<Pair<Long, Integer>, DownloadObject> downloadQueuePairs = new HashMap<>();

    private HashMap<String, ArrayList<WeakReference<FileDownloadProgressListener>>> loadingFileObservers = new HashMap<>();
    private final HashMap<String, ArrayList<LoadingMessageReference>> loadingFileMessagesObservers = new HashMap<>();
    private final ReferenceQueue<MessageObject> collectedLoadingMessages = new ReferenceQueue<>();
    private SparseArray<String> observersByTag = new SparseArray<>();
    private int listenerDispatchDepth;
    private final ArrayList<Runnable> deferredObserverChanges = new ArrayList<>();
    private final java.util.concurrent.atomic.AtomicInteger lastTag = new java.util.concurrent.atomic.AtomicInteger();

    private boolean loadingAutoDownloadConfig;

    private LongSparseArray<Long> typingTimes = new LongSparseArray<>();

    public final ArrayList<MessageObject> downloadingFiles = new ArrayList<>();
    public final ArrayList<MessageObject> recentDownloadingFiles = new ArrayList<>();
    public final SparseArray<MessageObject> unviewedDownloads = new SparseArray<>();
    private final HashMap<Pair<Integer, Long>, DownloadAttempt> downloadAttempts = new HashMap<>();
    private FileLoader.TransferOwner downloadsOwner;
    private DownloadRestore downloadRestore;
    private boolean downloadsLoaded;

    static final class DownloadAttempt {
        final FileLoader.TransferOwner owner;
        final Pair<Integer, Long> key;
        final MessageObject row;
        final MessageObject requester;
        final boolean scopedRoundVideo;
        volatile boolean active = true;
        volatile boolean cancelled;
        volatile FileLoadOperation operation;

        DownloadAttempt(FileLoader.TransferOwner owner, Pair<Integer, Long> key, MessageObject row, MessageObject requester, boolean scopedRoundVideo) {
            this.owner = owner;
            this.key = key;
            this.row = row;
            this.requester = requester;
            this.scopedRoundVideo = scopedRoundVideo;
        }
    }

    private static final class DownloadRestore {
        final HashSet<Pair<Integer, Long>> changed = new HashSet<>();
        boolean clearedRecent;
    }

    public static class Preset {
        public int[] mask = new int[4];
        public long[] sizes = new long[4];
        public boolean preloadVideo;
        public boolean preloadMusic;
        public boolean preloadStories;
        public boolean lessCallData;
        public boolean enabled;
        public int maxVideoBitrate;

        public Preset(int[] m, long p, long v, long f, boolean pv, boolean pm, boolean e, boolean l, int bitrate, boolean preloadStories) {
            System.arraycopy(m, 0, mask, 0, Math.max(m.length, mask.length));
            sizes[PRESET_SIZE_NUM_PHOTO] = p;
            sizes[PRESET_SIZE_NUM_VIDEO] = v;
            sizes[PRESET_SIZE_NUM_DOCUMENT] = f;
            sizes[PRESET_SIZE_NUM_AUDIO] = 512 * 1024;
            preloadVideo = pv;
            preloadMusic = pm;
            lessCallData = l;
            maxVideoBitrate = bitrate;
            enabled = e;
            this.preloadStories = preloadStories;
        }

        public Preset(String str, String deafultValue) {
            String[] args = str.split("_");
            String[] defaultArgs = null;
            if (args.length >= 11) {
                mask[0] = Utilities.parseInt(args[0]);
                mask[1] = Utilities.parseInt(args[1]);
                mask[2] = Utilities.parseInt(args[2]);
                mask[3] = Utilities.parseInt(args[3]);
                sizes[PRESET_SIZE_NUM_PHOTO] = Utilities.parseInt(args[4]);
                sizes[PRESET_SIZE_NUM_VIDEO] = Utilities.parseInt(args[5]);
                sizes[PRESET_SIZE_NUM_DOCUMENT] = Utilities.parseInt(args[6]);
                sizes[PRESET_SIZE_NUM_AUDIO] = Utilities.parseInt(args[7]);
                preloadVideo = Utilities.parseInt(args[8]) == 1;
                preloadMusic = Utilities.parseInt(args[9]) == 1;
                enabled = Utilities.parseInt(args[10]) == 1;
                if (args.length >= 12) {
                    lessCallData = Utilities.parseInt(args[11]) == 1;
                } else {
                    defaultArgs = deafultValue.split("_");
                    lessCallData = Utilities.parseInt(defaultArgs[11]) == 1;
                }

                if (args.length >= 13) {
                    maxVideoBitrate = Utilities.parseInt(args[12]);
                } else {
                    if (defaultArgs == null) {
                        defaultArgs = deafultValue.split("_");
                    }
                    maxVideoBitrate = Utilities.parseInt(defaultArgs[12]);
                }

                if (args.length >= 14) {
                    preloadStories = Utilities.parseInt(args[13]) == 1;
                } else {
                    if (defaultArgs == null) {
                        defaultArgs = deafultValue.split("_");
                    }
                    preloadStories = Utilities.parseInt(defaultArgs[13]) == 1;
                }
            }
        }

        public void set(Preset preset) {
            System.arraycopy(preset.mask, 0, mask, 0, mask.length);
            System.arraycopy(preset.sizes, 0, sizes, 0, sizes.length);
            preloadVideo = preset.preloadVideo;
            preloadMusic = preset.preloadMusic;
            lessCallData = preset.lessCallData;
            maxVideoBitrate = preset.maxVideoBitrate;
            preloadStories = preset.preloadStories;
        }

        public void set(TLGen_AutoDownloadSettings settings) {
            preloadMusic = settings.audio_preload_next;
            preloadVideo = settings.video_preload_large;
            lessCallData = settings.phonecalls_less_data;
            maxVideoBitrate = settings.video_upload_maxbitrate;
            sizes[PRESET_SIZE_NUM_PHOTO] = Math.max(500 * 1024, settings.photo_size_max);
            sizes[PRESET_SIZE_NUM_VIDEO] = Math.max(500 * 1024, settings.video_size_max);
            sizes[PRESET_SIZE_NUM_DOCUMENT] = Math.max(500 * 1024, settings.file_size_max);
            for (int a = 0; a < mask.length; a++) {
                if (settings.photo_size_max != 0 && !settings.disabled) {
                    mask[a] |= AUTODOWNLOAD_TYPE_PHOTO;
                } else {
                    mask[a] &=~ AUTODOWNLOAD_TYPE_PHOTO;
                }
                if (settings.video_size_max != 0 && !settings.disabled) {
                    mask[a] |= AUTODOWNLOAD_TYPE_VIDEO;
                } else {
                    mask[a] &=~ AUTODOWNLOAD_TYPE_VIDEO;
                }
                if (settings.file_size_max != 0 && !settings.disabled) {
                    mask[a] |= AUTODOWNLOAD_TYPE_DOCUMENT;
                } else {
                    mask[a] &=~ AUTODOWNLOAD_TYPE_DOCUMENT;
                }
            }
            preloadStories = true;
        }

        @Override
        public String toString() {
            return mask[0] + "_" + mask[1] + "_" + mask[2] + "_" + mask[3] +
                    "_" + sizes[PRESET_SIZE_NUM_PHOTO] +
                    "_" + sizes[PRESET_SIZE_NUM_VIDEO] +
                    "_" + sizes[PRESET_SIZE_NUM_DOCUMENT] +
                    "_" + sizes[PRESET_SIZE_NUM_AUDIO] +
                    "_" + (preloadVideo ? 1 : 0) +
                    "_" + (preloadMusic ? 1 : 0) +
                    "_" + (enabled ? 1 : 0) +
                    "_" + (lessCallData ? 1 : 0) +
                    "_" + maxVideoBitrate +
                    "_" + (preloadStories ? 1 : 0);
        }

        public boolean equals(Preset obj) {
            return mask[0] == obj.mask[0] &&
                    mask[1] == obj.mask[1] &&
                    mask[2] == obj.mask[2] &&
                    mask[3] == obj.mask[3] &&
                    sizes[0] == obj.sizes[0] &&
                    sizes[1] == obj.sizes[1] &&
                    sizes[2] == obj.sizes[2] &&
                    sizes[3] == obj.sizes[3] &&
                    preloadVideo == obj.preloadVideo &&
                    preloadMusic == obj.preloadMusic &&
                    maxVideoBitrate == obj.maxVideoBitrate &&
                    preloadStories == obj.preloadStories;
        }

        public boolean isEnabled() {
            for (int a = 0; a < mask.length; a++) {
                if (mask[a] != 0) {
                    return true;
                }
            }
            return false;
        }
    }

    public Preset lowPreset;
    public Preset mediumPreset;
    public Preset highPreset;
    public Preset mobilePreset;
    public Preset wifiPreset;
    public Preset roamingPreset;
    public int currentMobilePreset;
    public int currentWifiPreset;
    public int currentRoamingPreset;

    private static volatile DownloadController[] Instance = new DownloadController[UserConfig.MAX_ACCOUNT_COUNT];

    public static DownloadController getInstance(int num) {
        DownloadController localInstance = Instance[num];
        if (localInstance == null) {
            synchronized (DownloadController.class) {
                localInstance = Instance[num];
                if (localInstance == null) {
                    Instance[num] = localInstance = new DownloadController(num);
                }
            }
        }
        return localInstance;
    }

    public DownloadController(int instance) {
        super(instance);
        SharedPreferences preferences = MessagesController.getMainSettings(currentAccount);
        String defaultLow = "1_1_1_1_1048576_512000_512000_524288_0_0_1_1_50_0";
        String defaultMedium = "13_13_13_13_1048576_10485760_1048576_524288_1_1_1_0_100_1";
        String defaultHigh = "13_13_13_13_1048576_15728640_3145728_524288_1_1_1_0_100_1";
        lowPreset = new Preset(preferences.getString("preset0", defaultLow), defaultLow);
        lowPreset.preloadStories = false;
        mediumPreset = new Preset(preferences.getString("preset1", defaultMedium), defaultMedium);
        highPreset = new Preset(preferences.getString("preset2", defaultHigh), defaultHigh);
        boolean newConfig;
        if ((newConfig = preferences.contains("newConfig")) || !getUserConfig().isClientActivated()) {
            mobilePreset = new Preset(preferences.getString("mobilePreset", defaultMedium), defaultMedium);
            wifiPreset = new Preset(preferences.getString("wifiPreset", defaultHigh), defaultHigh);
            roamingPreset = new Preset(preferences.getString("roamingPreset", defaultLow), defaultLow);
            currentMobilePreset = preferences.getInt("currentMobilePreset", 3);
            currentWifiPreset = preferences.getInt("currentWifiPreset", 3);
            currentRoamingPreset = preferences.getInt("currentRoamingPreset", 3);
            if (!newConfig) {
                preferences.edit().putBoolean("newConfig", true).commit();
            }
        } else {
            int[] mobileDataDownloadMask = new int[4];
            int[] wifiDownloadMask = new int[4];
            int[] roamingDownloadMask = new int[4];
            long[] mobileMaxFileSize = new long[7];
            long[] wifiMaxFileSize = new long[7];
            long[] roamingMaxFileSize = new long[7];

            for (int a = 0; a < 4; a++) {
                String key = "mobileDataDownloadMask" + (a == 0 ? "" : a);
                if (a == 0 || preferences.contains(key)) {
                    mobileDataDownloadMask[a] = preferences.getInt(key, AUTODOWNLOAD_TYPE_PHOTO | AUTODOWNLOAD_TYPE_VIDEO | AUTODOWNLOAD_TYPE_DOCUMENT);
                    wifiDownloadMask[a] = preferences.getInt("wifiDownloadMask" + (a == 0 ? "" : a), AUTODOWNLOAD_TYPE_PHOTO | AUTODOWNLOAD_TYPE_VIDEO | AUTODOWNLOAD_TYPE_DOCUMENT);
                    roamingDownloadMask[a] = preferences.getInt("roamingDownloadMask" + (a == 0 ? "" : a), AUTODOWNLOAD_TYPE_PHOTO);
                } else {
                    mobileDataDownloadMask[a] = mobileDataDownloadMask[0];
                    wifiDownloadMask[a] = wifiDownloadMask[0];
                    roamingDownloadMask[a] = roamingDownloadMask[0];
                }
            }

            mobileMaxFileSize[2] = preferences.getLong("mobileMaxDownloadSize" + 2, mediumPreset.sizes[PRESET_SIZE_NUM_VIDEO]);
            mobileMaxFileSize[3] = preferences.getLong("mobileMaxDownloadSize" + 3, mediumPreset.sizes[PRESET_SIZE_NUM_DOCUMENT]);
            wifiMaxFileSize[2] = preferences.getLong("wifiMaxDownloadSize" + 2, highPreset.sizes[PRESET_SIZE_NUM_VIDEO]);
            wifiMaxFileSize[3] = preferences.getLong("wifiMaxDownloadSize" + 3, highPreset.sizes[PRESET_SIZE_NUM_DOCUMENT]);
            roamingMaxFileSize[2] = preferences.getLong("roamingMaxDownloadSize" + 2, lowPreset.sizes[PRESET_SIZE_NUM_VIDEO]);
            roamingMaxFileSize[3] = preferences.getLong("roamingMaxDownloadSize" + 3, lowPreset.sizes[PRESET_SIZE_NUM_DOCUMENT]);

            boolean globalAutodownloadEnabled = preferences.getBoolean("globalAutodownloadEnabled", true);
            mobilePreset = new Preset(mobileDataDownloadMask, mediumPreset.sizes[PRESET_SIZE_NUM_PHOTO], mobileMaxFileSize[2], mobileMaxFileSize[3], true, true, globalAutodownloadEnabled, false, 100, false);
            wifiPreset = new Preset(wifiDownloadMask, highPreset.sizes[PRESET_SIZE_NUM_PHOTO], wifiMaxFileSize[2], wifiMaxFileSize[3], true, true, globalAutodownloadEnabled, false, 100, true);
            roamingPreset = new Preset(roamingDownloadMask, lowPreset.sizes[PRESET_SIZE_NUM_PHOTO], roamingMaxFileSize[2], roamingMaxFileSize[3], false, false, globalAutodownloadEnabled, true, 50, true);

            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean("newConfig", true);
            editor.putString("mobilePreset", mobilePreset.toString());
            editor.putString("wifiPreset", wifiPreset.toString());
            editor.putString("roamingPreset", roamingPreset.toString());
            editor.putInt("currentMobilePreset", currentMobilePreset = 3);
            editor.putInt("currentWifiPreset", currentWifiPreset = 3);
            editor.putInt("currentRoamingPreset", currentRoamingPreset = 3);
            editor.commit();
        }

        AndroidUtilities.runOnUIThread(() -> {
            getNotificationCenter().addObserver(DownloadController.this, NotificationCenter.fileLoadFailed);
            getNotificationCenter().addObserver(DownloadController.this, NotificationCenter.fileLoaded);
            getNotificationCenter().addObserver(DownloadController.this, NotificationCenter.fileLoadProgressChanged);
            getNotificationCenter().addObserver(DownloadController.this, NotificationCenter.fileUploadProgressChanged);
            getNotificationCenter().addObserver(DownloadController.this, NotificationCenter.httpFileDidLoad);
            getNotificationCenter().addObserver(DownloadController.this, NotificationCenter.httpFileDidFailedLoad);
            loadAutoDownloadConfig(false);
        });

        if (getUserConfig().isClientActivated()) {
            ApplicationLoader.requestNetworkRefresh(true);
        }
    }

    static void applyNetworkType(int networkType) {
        for (int account = 0; account < Instance.length; account++) {
            DownloadController controller = Instance[account];
            if (controller != null && UserConfig.isValidAccount(account)) {
                int mask = controller.downloadMaskForNetwork(networkType);
                int pending = controller.deferredDownloadMask;
                controller.deferredDownloadMask = 0;
                if (pending != 0 && mask == controller.lastCheckMask) {
                    controller.newDownloadObjectsAvailable(pending, mask);
                } else {
                    controller.applyDownloadMask(mask);
                }
            }
        }
    }

    public void loadAutoDownloadConfig(boolean force) {
        if (loadingAutoDownloadConfig || !force && Math.abs(System.currentTimeMillis() - getUserConfig().autoDownloadConfigLoadTime) < 24 * 60 * 60 * 1000) {
            return;
        }
        loadingAutoDownloadConfig = true;
        TLMethod_account_getAutoDownloadSettings req = new TLMethod_account_getAutoDownloadSettings();
        getConnectionsManager().sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            loadingAutoDownloadConfig = false;
            getUserConfig().autoDownloadConfigLoadTime = System.currentTimeMillis();
            getUserConfig().saveConfig(false);
            if (response != null) {
                TLGen_account_AutoDownloadSettings res = (TLGen_account_AutoDownloadSettings) response;
                lowPreset.set(res.low);
                lowPreset.preloadStories = false;
                mediumPreset.set(res.medium);
                highPreset.set(res.high);
                for (int a = 0; a < 3; a++) {
                    Preset preset;
                    if (a == 0) {
                        preset = mobilePreset;
                    } else if (a == 1) {
                        preset = wifiPreset;
                    } else {
                        preset = roamingPreset;
                    }
                    if (preset.equals(lowPreset)) {
                        preset.set(res.low);
                        preset.preloadStories = false;
                    } else if (preset.equals(mediumPreset)) {
                        preset.set(res.medium);
                    } else if (preset.equals(highPreset)) {
                        preset.set(res.high);
                    }
                }

                SharedPreferences.Editor editor = MessagesController.getMainSettings(currentAccount).edit();
                editor.putString("mobilePreset", mobilePreset.toString());
                editor.putString("wifiPreset", wifiPreset.toString());
                editor.putString("roamingPreset", roamingPreset.toString());
                editor.putString("preset0", lowPreset.toString());
                editor.putString("preset1", mediumPreset.toString());
                editor.putString("preset2", highPreset.toString());
                editor.commit();
                String str1 = lowPreset.toString();
                String str2 = mediumPreset.toString();
                String str3 = highPreset.toString();
                checkAutodownloadSettings();
            }
        }));
    }

    public Preset getCurrentMobilePreset() {
        if (currentMobilePreset == 0) {
            return lowPreset;
        } else if (currentMobilePreset == 1) {
            return mediumPreset;
        } else if (currentMobilePreset == 2) {
            return highPreset;
        } else {
            return mobilePreset;
        }
    }

    public Preset getCurrentWiFiPreset() {
        if (currentWifiPreset == 0) {
            return lowPreset;
        } else if (currentWifiPreset == 1) {
            return mediumPreset;
        } else if (currentWifiPreset == 2) {
            return highPreset;
        } else {
            return wifiPreset;
        }
    }

    public Preset getCurrentRoamingPreset() {
        if (currentRoamingPreset == 0) {
            return lowPreset;
        } else if (currentRoamingPreset == 1) {
            return mediumPreset;
        } else if (currentRoamingPreset == 2) {
            return highPreset;
        } else {
            return roamingPreset;
        }
    }

    public static int typeToIndex(int type) {
        if (type == AUTODOWNLOAD_TYPE_PHOTO) {
            return PRESET_SIZE_NUM_PHOTO;
        } else if (type == AUTODOWNLOAD_TYPE_AUDIO) {
            return PRESET_SIZE_NUM_DOCUMENT;
        } else if (type == AUTODOWNLOAD_TYPE_VIDEO) {
            return PRESET_SIZE_NUM_VIDEO;
        } else if (type == AUTODOWNLOAD_TYPE_DOCUMENT) {
            return PRESET_SIZE_NUM_DOCUMENT;
        }
        return PRESET_SIZE_NUM_PHOTO;
    }

    public void cleanup() {
        photoDownloadQueue.clear();
        audioDownloadQueue.clear();
        documentDownloadQueue.clear();
        videoDownloadQueue.clear();
        downloadQueueKeys.clear();
        downloadQueuePairs.clear();
        typingTimes.clear();
        AndroidUtilities.executeOnUIThread(() -> {
            if (downloadsOwner != null && !downloadsOwner.isCurrent()) {
                resetDownloads();
            }
        });
    }

    public int getMaxVideoBitrate() {
        int networkType = ApplicationLoader.getAutodownloadNetworkType();
        if (networkType == StatsController.TYPE_WIFI) {
            return getCurrentWiFiPreset().maxVideoBitrate;
        } else if (networkType == StatsController.TYPE_ROAMING) {
            return getCurrentRoamingPreset().maxVideoBitrate;
        } else {
            return getCurrentMobilePreset().maxVideoBitrate;
        }
    }

    public int getAutodownloadMask() {
        int result = 0;
        int[] masksArray;
        int networkType = ApplicationLoader.getAutodownloadNetworkType();
        if (networkType == StatsController.TYPE_WIFI) {
            if (!wifiPreset.enabled) {
                return 0;
            }
            masksArray = getCurrentWiFiPreset().mask;
        } else if (networkType == StatsController.TYPE_ROAMING) {
            if (!roamingPreset.enabled) {
                return 0;
            }
            masksArray = getCurrentRoamingPreset().mask;
        } else {
            if (!mobilePreset.enabled) {
                return 0;
            }
            masksArray = getCurrentMobilePreset().mask;
        }
        for (int a = 0; a < masksArray.length; a++) {
            int mask = 0;
            if ((masksArray[a] & AUTODOWNLOAD_TYPE_PHOTO) != 0) {
                mask |= AUTODOWNLOAD_TYPE_PHOTO;
            }
            if ((masksArray[a] & AUTODOWNLOAD_TYPE_AUDIO) != 0) {
                mask |= AUTODOWNLOAD_TYPE_AUDIO;
            }
            if ((masksArray[a] & AUTODOWNLOAD_TYPE_VIDEO) != 0) {
                mask |= AUTODOWNLOAD_TYPE_VIDEO;
            }
            if ((masksArray[a] & AUTODOWNLOAD_TYPE_DOCUMENT) != 0) {
                mask |= AUTODOWNLOAD_TYPE_DOCUMENT;
            }
            result |= mask << (a * 8);
        }
        return result;
    }

    protected int getAutodownloadMaskAll() {
        if (!mobilePreset.enabled && !roamingPreset.enabled && !wifiPreset.enabled) {
            return 0;
        }
        int mask = 0;
        for (int a = 0; a < 4; a++) {
            if ((getCurrentMobilePreset().mask[a] & AUTODOWNLOAD_TYPE_PHOTO) != 0 || (getCurrentWiFiPreset().mask[a] & AUTODOWNLOAD_TYPE_PHOTO) != 0 || (getCurrentRoamingPreset().mask[a] & AUTODOWNLOAD_TYPE_PHOTO) != 0) {
                mask |= AUTODOWNLOAD_TYPE_PHOTO;
            }
            if ((getCurrentMobilePreset().mask[a] & AUTODOWNLOAD_TYPE_AUDIO) != 0 || (getCurrentWiFiPreset().mask[a] & AUTODOWNLOAD_TYPE_AUDIO) != 0 || (getCurrentRoamingPreset().mask[a] & AUTODOWNLOAD_TYPE_AUDIO) != 0) {
                mask |= AUTODOWNLOAD_TYPE_AUDIO;
            }
            if ((getCurrentMobilePreset().mask[a] & AUTODOWNLOAD_TYPE_VIDEO) != 0 || (getCurrentWiFiPreset().mask[a] & AUTODOWNLOAD_TYPE_VIDEO) != 0 || (getCurrentRoamingPreset().mask[a] & AUTODOWNLOAD_TYPE_VIDEO) != 0) {
                mask |= AUTODOWNLOAD_TYPE_VIDEO;
            }
            if ((getCurrentMobilePreset().mask[a] & AUTODOWNLOAD_TYPE_DOCUMENT) != 0 || (getCurrentWiFiPreset().mask[a] & AUTODOWNLOAD_TYPE_DOCUMENT) != 0 || (getCurrentRoamingPreset().mask[a] & AUTODOWNLOAD_TYPE_DOCUMENT) != 0) {
                mask |= AUTODOWNLOAD_TYPE_DOCUMENT;
            }
        }
        return mask;
    }

    public void checkAutodownloadSettings() {
        if (ApplicationLoader.deferAutomaticDownload()) return;
        applyDownloadMask(getCurrentDownloadMask());
    }

    private void applyDownloadMask(int currentMask) {
        if (currentMask == lastCheckMask) {
            return;
        }
        lastCheckMask = currentMask;
        if ((currentMask & AUTODOWNLOAD_TYPE_PHOTO) != 0) {
            if (photoDownloadQueue.isEmpty()) {
                newDownloadObjectsAvailable(AUTODOWNLOAD_TYPE_PHOTO, currentMask);
            }
        } else {
            for (int a = 0; a < photoDownloadQueue.size(); a++) {
                DownloadObject downloadObject = photoDownloadQueue.get(a);
                if (downloadObject.object instanceof TLRPC.Photo) {
                    TLRPC.Photo photo = (TLRPC.Photo) downloadObject.object;
                    TLRPC.PhotoSize photoSize = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, AndroidUtilities.getPhotoSize());
                    getFileLoader().cancelLoadFile(photoSize);
                } else if (downloadObject.object instanceof TLRPC.Document) {
                    getFileLoader().cancelLoadFile((TLRPC.Document) downloadObject.object);
                }
            }
            photoDownloadQueue.clear();
        }
        if ((currentMask & AUTODOWNLOAD_TYPE_AUDIO) != 0) {
            if (audioDownloadQueue.isEmpty()) {
                newDownloadObjectsAvailable(AUTODOWNLOAD_TYPE_AUDIO, currentMask);
            }
        } else {
            for (int a = 0; a < audioDownloadQueue.size(); a++) {
                DownloadObject downloadObject = audioDownloadQueue.get(a);
                getFileLoader().cancelLoadFile((TLRPC.Document) downloadObject.object);
            }
            audioDownloadQueue.clear();
        }
        if ((currentMask & AUTODOWNLOAD_TYPE_DOCUMENT) != 0) {
            if (documentDownloadQueue.isEmpty()) {
                newDownloadObjectsAvailable(AUTODOWNLOAD_TYPE_DOCUMENT, currentMask);
            }
        } else {
            for (int a = 0; a < documentDownloadQueue.size(); a++) {
                DownloadObject downloadObject = documentDownloadQueue.get(a);
                TLRPC.Document document = (TLRPC.Document) downloadObject.object;
                getFileLoader().cancelLoadFile(document);
            }
            documentDownloadQueue.clear();
        }
        if ((currentMask & AUTODOWNLOAD_TYPE_VIDEO) != 0) {
            if (videoDownloadQueue.isEmpty()) {
                newDownloadObjectsAvailable(AUTODOWNLOAD_TYPE_VIDEO, currentMask);
            }
        } else {
            for (int a = 0; a < videoDownloadQueue.size(); a++) {
                DownloadObject downloadObject = videoDownloadQueue.get(a);
                getFileLoader().cancelLoadFile((TLRPC.Document) downloadObject.object);
            }
            videoDownloadQueue.clear();
        }
        int mask = getAutodownloadMaskAll();
        if (mask == 0) {
            getMessagesStorage().clearDownloadQueue(0);
        } else {
            if ((mask & AUTODOWNLOAD_TYPE_PHOTO) == 0) {
                getMessagesStorage().clearDownloadQueue(AUTODOWNLOAD_TYPE_PHOTO);
            }
            if ((mask & AUTODOWNLOAD_TYPE_AUDIO) == 0) {
                getMessagesStorage().clearDownloadQueue(AUTODOWNLOAD_TYPE_AUDIO);
            }
            if ((mask & AUTODOWNLOAD_TYPE_VIDEO) == 0) {
                getMessagesStorage().clearDownloadQueue(AUTODOWNLOAD_TYPE_VIDEO);
            }
            if ((mask & AUTODOWNLOAD_TYPE_DOCUMENT) == 0) {
                getMessagesStorage().clearDownloadQueue(AUTODOWNLOAD_TYPE_DOCUMENT);
            }
        }
    }

    public boolean canDownloadMedia(MessageObject messageObject) {
        if (!nimarkoCanDownload(null, messageObject)) return false;
        if (messageObject.type == MessageObject.TYPE_STORY) {
            if (!SharedConfig.isAutoplayVideo()) return false;
            TLRPC.TL_messageMediaStory mediaStory = (TLRPC.TL_messageMediaStory) MessageObject.getMedia(messageObject);
            TL_stories.StoryItem storyItem = mediaStory.storyItem;
            if (storyItem == null || storyItem.media == null || storyItem.media.document == null || !storyItem.isPublic) {
                return false;
            }
            return true;
        }
        if (messageObject.sponsoredMedia != null) {
            return true;
        }
        if (messageObject.isHiddenSensitive())
            return false;
        return canDownloadMediaInternal(messageObject) == 1;
    }

    public boolean canDownloadMedia(int type, long size) {
        Preset preset;
        int networkType = ApplicationLoader.getAutodownloadNetworkType();
        if (networkType == StatsController.TYPE_WIFI) {
            if (!wifiPreset.enabled) {
                return false;
            }
            preset = getCurrentWiFiPreset();

        } else if (networkType == StatsController.TYPE_ROAMING) {
            if (!roamingPreset.enabled) {
                return false;
            }
            preset = getCurrentRoamingPreset();
        } else {
            if (!mobilePreset.enabled) {
                return false;
            }
            preset = getCurrentMobilePreset();
        }
        int mask = preset.mask[1];
        long maxSize = preset.sizes[typeToIndex(type)];
        return (type == AUTODOWNLOAD_TYPE_PHOTO || size != 0 && size <= maxSize) && (type == AUTODOWNLOAD_TYPE_AUDIO || (mask & type) != 0);
    }

    public int canDownloadMediaType(MessageObject messageObject) {
        if (!nimarkoCanDownload(null, messageObject)) return 0;
        if (messageObject.type == MessageObject.TYPE_STORY) {
            if (!SharedConfig.isAutoplayVideo()) return 0;
            TLRPC.TL_messageMediaStory mediaStory = (TLRPC.TL_messageMediaStory) MessageObject.getMedia(messageObject);
            TL_stories.StoryItem storyItem = mediaStory.storyItem;
            if (storyItem == null || storyItem.media == null || storyItem.media.document == null || !storyItem.isPublic) {
                return 0;
            }
            return 2;
        }
        if (messageObject.sponsoredMedia != null) {
            return 2;
        }
        if (messageObject.isHiddenSensitive())
            return 0;
        return canDownloadMediaInternal(messageObject);
    }

    public int canDownloadMediaType(MessageObject messageObject, long overrideSize) {
        if (!nimarkoCanDownload(null, messageObject)) return 0;
        if (messageObject.type == MessageObject.TYPE_STORY) {
            if (!SharedConfig.isAutoplayVideo()) return 0;
            TLRPC.TL_messageMediaStory mediaStory = (TLRPC.TL_messageMediaStory) MessageObject.getMedia(messageObject);
            TL_stories.StoryItem storyItem = mediaStory.storyItem;
            if (storyItem == null || storyItem.media == null || storyItem.media.document == null || !storyItem.isPublic) {
                return 0;
            }
            return 2;
        }
        if (messageObject.sponsoredMedia != null) {
            return 2;
        }
        if (messageObject.isHiddenSensitive())
            return 0;
        return canDownloadMediaInternal(messageObject, overrideSize);
    }

    private int canDownloadMediaInternal(MessageObject message) {
        if (message == null || message.messageOwner == null) return 0;
        if (message.messageOwner.media instanceof TLRPC.TL_messageMediaStory) {
            return canPreloadStories() ? 2 : 0;
        }
        TLRPC.Message msg = message.messageOwner;
        int type;
        boolean isVideo;
        if ((isVideo = MessageObject.isVideoMessage(msg)) || MessageObject.isGifMessage(msg) || MessageObject.isRoundVideoMessage(msg) || MessageObject.isGameMessage(msg)) {
            type = AUTODOWNLOAD_TYPE_VIDEO;
        } else if (MessageObject.isVoiceMessage(msg)) {
            type = AUTODOWNLOAD_TYPE_AUDIO;
        } else if (MessageObject.isPhoto(msg) || MessageObject.isStickerMessage(msg) || MessageObject.isAnimatedStickerMessage(msg)) {
            type = AUTODOWNLOAD_TYPE_PHOTO;
        } else if (MessageObject.getDocument(msg) != null) {
            type = AUTODOWNLOAD_TYPE_DOCUMENT;
        } else {
            return 0;
        }
        int index;
        TLGen_Peer peer = msg.peer_id;
        if (peer != null) {
            if (peer.user_id != 0) {
                if (getContactsController().contactsDict.containsKey(peer.user_id)) {
                    index = 0;
                } else {
                    index = 1;
                }
            } else if (peer.chat_id != 0) {
                if (msg.from_id instanceof TLGen_Peer_peerUser && getContactsController().contactsDict.containsKey(msg.from_id.user_id)) {
                    index = 0;
                } else {
                    index = 2;
                }
            } else {
                TLGen_Chat chat = msg.peer_id.channel_id != 0 ? getMessagesController().getChat(msg.peer_id.channel_id) : null;
                if (ChatObject.isChannel(chat) && chat.megagroup) {
                    if (msg.from_id instanceof TLGen_Peer_peerUser && getContactsController().contactsDict.containsKey(msg.from_id.user_id)) {
                        index = 0;
                    } else {
                        index = 2;
                    }
                } else {
                    index = 3;
                }
            }
        } else {
            index = 1;
        }
        Preset preset;
        int networkType = ApplicationLoader.getAutodownloadNetworkType();
        if (networkType == StatsController.TYPE_WIFI) {
            if (!wifiPreset.enabled) {
                return 0;
            }
            preset = getCurrentWiFiPreset();

        } else if (networkType == StatsController.TYPE_ROAMING) {
            if (!roamingPreset.enabled) {
                return 0;
            }
            preset = getCurrentRoamingPreset();
        } else {
            if (!mobilePreset.enabled) {
                return 0;
            }
            preset = getCurrentMobilePreset();
        }
        int mask = preset.mask[index];
        long maxSize;
        if (type == AUTODOWNLOAD_TYPE_AUDIO) {
            maxSize = Math.max(512 * 1024, preset.sizes[typeToIndex(type)]);
        } else {
            maxSize = preset.sizes[typeToIndex(type)];
        }
        long size;
        if (message.highestQuality != null) {
            size = message.highestQuality.document.size;
        } else if (message.thumbQuality != null) {
            size = message.thumbQuality.document.size;
        } else {
            size = MessageObject.getMessageSize(msg);
        }
        if (isVideo && preset.preloadVideo && size > maxSize && maxSize > 2 * 1024 * 1024) {
            return (mask & type) != 0 ? 2 : 0;
        } else {
            return (type == AUTODOWNLOAD_TYPE_PHOTO || size != 0 && size <= maxSize) && (type == AUTODOWNLOAD_TYPE_AUDIO || (mask & type) != 0) ? 1 : 0;
        }
    }

    private int canDownloadMediaInternal(MessageObject message, long overrideSize) {
        if (message == null || message.messageOwner == null) return 0;
        if (message.messageOwner.media instanceof TLRPC.TL_messageMediaStory) {
            return canPreloadStories() ? 2 : 0;
        }
        if (!nimarkoCanDownload(null, message)) return 0;
        TLRPC.Message msg = message.messageOwner;
        int type;
        boolean isVideo;
        if ((isVideo = MessageObject.isVideoMessage(msg)) || MessageObject.isGifMessage(msg) || MessageObject.isRoundVideoMessage(msg) || MessageObject.isGameMessage(msg)) {
            type = AUTODOWNLOAD_TYPE_VIDEO;
        } else if (MessageObject.isVoiceMessage(msg)) {
            type = AUTODOWNLOAD_TYPE_AUDIO;
        } else if (MessageObject.isPhoto(msg) || MessageObject.isStickerMessage(msg) || MessageObject.isAnimatedStickerMessage(msg)) {
            type = AUTODOWNLOAD_TYPE_PHOTO;
        } else if (MessageObject.getDocument(msg) != null) {
            type = AUTODOWNLOAD_TYPE_DOCUMENT;
        } else {
            return 0;
        }
        int index;
        TLGen_Peer peer = msg.peer_id;
        if (peer != null) {
            if (peer.user_id != 0) {
                if (getContactsController().contactsDict.containsKey(peer.user_id)) {
                    index = 0;
                } else {
                    index = 1;
                }
            } else if (peer.chat_id != 0) {
                if (msg.from_id instanceof TLGen_Peer_peerUser && getContactsController().contactsDict.containsKey(msg.from_id.user_id)) {
                    index = 0;
                } else {
                    index = 2;
                }
            } else {
                TLGen_Chat chat = msg.peer_id.channel_id != 0 ? getMessagesController().getChat(msg.peer_id.channel_id) : null;
                if (ChatObject.isChannel(chat) && chat.megagroup) {
                    if (msg.from_id instanceof TLGen_Peer_peerUser && getContactsController().contactsDict.containsKey(msg.from_id.user_id)) {
                        index = 0;
                    } else {
                        index = 2;
                    }
                } else {
                    index = 3;
                }
            }
        } else {
            index = 1;
        }
        Preset preset;
        int networkType = ApplicationLoader.getAutodownloadNetworkType();
        if (networkType == StatsController.TYPE_WIFI) {
            if (!wifiPreset.enabled) {
                return 0;
            }
            preset = getCurrentWiFiPreset();

        } else if (networkType == StatsController.TYPE_ROAMING) {
            if (!roamingPreset.enabled) {
                return 0;
            }
            preset = getCurrentRoamingPreset();
        } else {
            if (!mobilePreset.enabled) {
                return 0;
            }
            preset = getCurrentMobilePreset();
        }
        final int mask = preset.mask[index];
        final long maxSize;
        if (type == AUTODOWNLOAD_TYPE_AUDIO) {
            maxSize = Math.max(512 * 1024, preset.sizes[typeToIndex(type)]);
        } else {
            maxSize = preset.sizes[typeToIndex(type)];
        }
        final long size = overrideSize;
        if (isVideo && preset.preloadVideo && size > maxSize && maxSize > 2 * 1024 * 1024) {
            return (mask & type) != 0 ? 2 : 0;
        } else {
            return (type == AUTODOWNLOAD_TYPE_PHOTO || size != 0 && size <= maxSize) && (type == AUTODOWNLOAD_TYPE_AUDIO || (mask & type) != 0) ? 1 : 0;
        }
    }

    public int canDownloadMedia(TLRPC.Message message) {
        if (message == null || message.media instanceof TLRPC.TL_messageMediaStory) {
            return canPreloadStories() ? 2 : 0;
        }
        if (!nimarkoCanDownload(message, null)) return 0;
        int type;
        boolean isVideo;
        if ((isVideo = MessageObject.isVideoMessage(message)) || MessageObject.isGifMessage(message) || MessageObject.isRoundVideoMessage(message) || MessageObject.isGameMessage(message)) {
            type = AUTODOWNLOAD_TYPE_VIDEO;
        } else if (MessageObject.isVoiceMessage(message)) {
            type = AUTODOWNLOAD_TYPE_AUDIO;
        } else if (MessageObject.isPhoto(message) || MessageObject.isStickerMessage(message) || MessageObject.isAnimatedStickerMessage(message)) {
            type = AUTODOWNLOAD_TYPE_PHOTO;
        } else if (MessageObject.getDocument(message) != null) {
            type = AUTODOWNLOAD_TYPE_DOCUMENT;
        } else {
            return 0;
        }
        int index;
        TLGen_Peer peer = message.peer_id;
        if (peer != null) {
            if (peer.user_id != 0) {
                if (getContactsController().contactsDict.containsKey(peer.user_id)) {
                    index = 0;
                } else {
                    index = 1;
                }
            } else if (peer.chat_id != 0) {
                if (message.from_id instanceof TLGen_Peer_peerUser && getContactsController().contactsDict.containsKey(message.from_id.user_id)) {
                    index = 0;
                } else {
                    index = 2;
                }
            } else {
                TLGen_Chat chat = message.peer_id.channel_id != 0 ? getMessagesController().getChat(message.peer_id.channel_id) : null;
                if (ChatObject.isChannel(chat) && chat.megagroup) {
                    if (message.from_id instanceof TLGen_Peer_peerUser && getContactsController().contactsDict.containsKey(message.from_id.user_id)) {
                        index = 0;
                    } else {
                        index = 2;
                    }
                } else {
                    index = 3;
                }
            }
        } else {
            index = 1;
        }
        Preset preset;
        int networkType = ApplicationLoader.getAutodownloadNetworkType();
        if (networkType == StatsController.TYPE_WIFI) {
            if (!wifiPreset.enabled) {
                return 0;
            }
            preset = getCurrentWiFiPreset();

        } else if (networkType == StatsController.TYPE_ROAMING) {
            if (!roamingPreset.enabled) {
                return 0;
            }
            preset = getCurrentRoamingPreset();
        } else {
            if (!mobilePreset.enabled) {
                return 0;
            }
            preset = getCurrentMobilePreset();
        }
        int mask = preset.mask[index];
        long maxSize;
        if (type == AUTODOWNLOAD_TYPE_AUDIO) {
            maxSize = Math.max(512 * 1024, preset.sizes[typeToIndex(type)]);
        } else {
            maxSize = preset.sizes[typeToIndex(type)];
        }
        long size = MessageObject.getMessageSize(message);
        if (isVideo && preset.preloadVideo && size > maxSize && maxSize > 2 * 1024 * 1024) {
            return (mask & type) != 0 ? 2 : 0;
        } else {
            return (type == AUTODOWNLOAD_TYPE_PHOTO || size != 0 && size <= maxSize) && (type == AUTODOWNLOAD_TYPE_AUDIO || (mask & type) != 0) ? 1 : 0;
        }
    }

    public int canDownloadMedia(TLRPC.Message message, TLRPC.MessageMedia media) {
        if (message == null || media instanceof TLRPC.TL_messageMediaStory) {
            return canPreloadStories() ? 2 : 0;
        }
        if (!nimarkoCanDownload(message, null)) return 0;
        int type;
        boolean isVideo = false;
        if (MessageObject.isVideoDocument(media.document)) {
            isVideo = true;
            type = AUTODOWNLOAD_TYPE_VIDEO;
        } else if (MessageObject.isVoiceDocument(media.document)) {
            type = AUTODOWNLOAD_TYPE_AUDIO;
        } else if (media instanceof TLRPC.TL_messageMediaPhoto) {
            type = AUTODOWNLOAD_TYPE_PHOTO;
        } else if (media.document != null) {
            type = AUTODOWNLOAD_TYPE_DOCUMENT;
        } else {
            return 0;
        }
        int index;
        TLGen_Peer peer = message.peer_id;
        if (peer != null) {
            if (peer.user_id != 0) {
                if (getContactsController().contactsDict.containsKey(peer.user_id)) {
                    index = 0;
                } else {
                    index = 1;
                }
            } else if (peer.chat_id != 0) {
                if (message.from_id instanceof TLGen_Peer_peerUser && getContactsController().contactsDict.containsKey(message.from_id.user_id)) {
                    index = 0;
                } else {
                    index = 2;
                }
            } else {
                TLGen_Chat chat = message.peer_id.channel_id != 0 ? getMessagesController().getChat(message.peer_id.channel_id) : null;
                if (ChatObject.isChannel(chat) && chat.megagroup) {
                    if (message.from_id instanceof TLGen_Peer_peerUser && getContactsController().contactsDict.containsKey(message.from_id.user_id)) {
                        index = 0;
                    } else {
                        index = 2;
                    }
                } else {
                    index = 3;
                }
            }
        } else {
            index = 1;
        }
        Preset preset;
        int networkType = ApplicationLoader.getAutodownloadNetworkType();
        if (networkType == StatsController.TYPE_WIFI) {
            if (!wifiPreset.enabled) {
                return 0;
            }
            preset = getCurrentWiFiPreset();

        } else if (networkType == StatsController.TYPE_ROAMING) {
            if (!roamingPreset.enabled) {
                return 0;
            }
            preset = getCurrentRoamingPreset();
        } else {
            if (!mobilePreset.enabled) {
                return 0;
            }
            preset = getCurrentMobilePreset();
        }
        int mask = preset.mask[index];
        long maxSize;
        if (type == AUTODOWNLOAD_TYPE_AUDIO) {
            maxSize = Math.max(512 * 1024, preset.sizes[typeToIndex(type)]);
        } else {
            maxSize = preset.sizes[typeToIndex(type)];
        }
        long size = MessageObject.getMediaSize(media);
        if (isVideo && preset.preloadVideo && size > maxSize && maxSize > 2 * 1024 * 1024) {
            return (mask & type) != 0 ? 2 : 0;
        } else {
            return (type == AUTODOWNLOAD_TYPE_PHOTO || size != 0 && size <= maxSize) && (type == AUTODOWNLOAD_TYPE_AUDIO || (mask & type) != 0) ? 1 : 0;
        }
    }

    protected boolean canDownloadNextTrack() {
        int networkType = ApplicationLoader.getAutodownloadNetworkType();
        if (networkType == StatsController.TYPE_WIFI) {
            return wifiPreset.enabled && getCurrentWiFiPreset().preloadMusic;
        } else if (networkType == StatsController.TYPE_ROAMING) {
            return roamingPreset.enabled && getCurrentRoamingPreset().preloadMusic;
        } else {
            return mobilePreset.enabled && getCurrentMobilePreset().preloadMusic;
        }
    }

    public int getCurrentDownloadMask() {
        return downloadMaskForNetwork(ApplicationLoader.getAutodownloadNetworkType());
    }

    private int downloadMaskForNetwork(int networkType) {
        if (networkType == StatsController.TYPE_WIFI) {
            if (!wifiPreset.enabled) {
                return 0;
            }
            int mask = 0;
            for (int a = 0; a < 4; a++) {
                mask |= getCurrentWiFiPreset().mask[a];
            }
            return mask;
        } else if (networkType == StatsController.TYPE_ROAMING) {
            if (!roamingPreset.enabled) {
                return 0;
            }
            int mask = 0;
            for (int a = 0; a < 4; a++) {
                mask |= getCurrentRoamingPreset().mask[a];
            }
            return mask;
        } else {
            if (!mobilePreset.enabled) {
                return 0;
            }
            int mask = 0;
            for (int a = 0; a < 4; a++) {
                mask |= getCurrentMobilePreset().mask[a];
            }
            return mask;
        }
    }

    public void savePresetToServer(int type) {
        TLMethod_account_saveAutoDownloadSettings req = new TLMethod_account_saveAutoDownloadSettings();
        Preset preset;
        boolean enabled;
        if (type == 0) {
            preset = getCurrentMobilePreset();
            enabled = mobilePreset.enabled;
        } else if (type == 1) {
            preset = getCurrentWiFiPreset();
            enabled = wifiPreset.enabled;
        } else {
            preset = getCurrentRoamingPreset();
            enabled = roamingPreset.enabled;
        }
        req.settings = new TLGen_AutoDownloadSettings();
        req.settings.audio_preload_next = preset.preloadMusic;
        req.settings.video_preload_large = preset.preloadVideo;
        req.settings.phonecalls_less_data = preset.lessCallData;
        req.settings.video_upload_maxbitrate = preset.maxVideoBitrate;
        req.settings.disabled = !enabled;
        boolean photo = false;
        boolean video = false;
        boolean document = false;
        for (int a = 0; a < preset.mask.length; a++) {
            if ((preset.mask[a] & AUTODOWNLOAD_TYPE_PHOTO) != 0) {
                photo = true;
            }
            if ((preset.mask[a] & AUTODOWNLOAD_TYPE_VIDEO) != 0) {
                video = true;
            }
            if ((preset.mask[a] & AUTODOWNLOAD_TYPE_DOCUMENT) != 0) {
                document = true;
            }
            if (photo && video && document) {
                break;
            }
        }
        req.settings.photo_size_max = photo ? (int) preset.sizes[PRESET_SIZE_NUM_PHOTO] : 0;
        req.settings.video_size_max = video ? preset.sizes[PRESET_SIZE_NUM_VIDEO] : 0;
        req.settings.file_size_max = document ? preset.sizes[PRESET_SIZE_NUM_DOCUMENT] : 0;
        getConnectionsManager().sendRequest(req, (response, error) -> {

        });
    }

    protected void cancelDownloading(ArrayList<Pair<Long, Integer>> arrayList) {
        for (int a = 0, N = arrayList.size(); a < N; a++) {
            Pair<Long, Integer> pair = arrayList.get(a);
            DownloadObject downloadObject = downloadQueuePairs.get(pair);
            if (downloadObject == null) {
                continue;
            }
            if (downloadObject.object instanceof TLRPC.Document) {
                TLRPC.Document document = (TLRPC.Document) downloadObject.object;
                getFileLoader().cancelLoadFile(document, true);
            } else if (downloadObject.object instanceof TLRPC.Photo) {
                TLRPC.Photo photo = (TLRPC.Photo) downloadObject.object;
                TLRPC.PhotoSize photoSize = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, AndroidUtilities.getPhotoSize());
                if (photoSize != null) {
                    getFileLoader().cancelLoadFile(photoSize, true);
                }
            }
        }
    }

    protected void processDownloadObjects(int type, ArrayList<DownloadObject> objects) {
        if (objects.isEmpty()) return;
        if (ApplicationLoader.deferAutomaticDownload()) {
            deferredDownloadMask |= type;
            return;
        }
        if ((getCurrentDownloadMask() & type) == 0) {
            return;
        }
        ArrayList<DownloadObject> queue;
        if (type == AUTODOWNLOAD_TYPE_PHOTO) {
            queue = photoDownloadQueue;
        } else if (type == AUTODOWNLOAD_TYPE_AUDIO) {
            queue = audioDownloadQueue;
        } else if (type == AUTODOWNLOAD_TYPE_VIDEO) {
            queue = videoDownloadQueue;
        } else {
            queue = documentDownloadQueue;
        }
        for (int a = 0; a < objects.size(); a++) {
            DownloadObject downloadObject = objects.get(a);
            String path;
            TLRPC.PhotoSize photoSize = null;
            if (downloadObject.object instanceof TLRPC.Document) {
                TLRPC.Document document = (TLRPC.Document) downloadObject.object;
                path = FileLoader.getAttachFileName(document);
            } else if (downloadObject.object instanceof TLRPC.Photo) {
                TLRPC.Photo photo = (TLRPC.Photo) downloadObject.object;
                photoSize = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, AndroidUtilities.getPhotoSize());
                path = FileLoader.getAttachFileName(photoSize);
            } else {
                path = null;
            }
            if (path == null || downloadQueueKeys.containsKey(path)) {
                continue;
            }
            boolean added = true;
            if (photoSize != null) {
                TLRPC.Photo photo = (TLRPC.Photo) downloadObject.object;
                int cacheType;
                if (downloadObject.secret) {
                    cacheType = 2;
                } else if (downloadObject.forceCache) {
                    cacheType = 1;
                } else {
                    cacheType = 0;
                }
                getFileLoader().loadFile(ImageLocation.getForPhoto(photoSize, photo), downloadObject.parent, null, FileLoader.PRIORITY_LOW, cacheType);
            } else if (downloadObject.object instanceof TLRPC.Document) {
                TLRPC.Document document = (TLRPC.Document) downloadObject.object;
                getFileLoader().loadFile(document, downloadObject.parent, FileLoader.PRIORITY_LOW, downloadObject.secret ? 2 : 0);
            } else {
                added = false;
            }
            if (added) {
                queue.add(downloadObject);
                downloadQueueKeys.put(path, downloadObject);
                downloadQueuePairs.put(new Pair<>(downloadObject.id, downloadObject.type), downloadObject);
            }
        }
    }

    protected void newDownloadObjectsAvailable(int downloadMask) {
        if (ApplicationLoader.deferAutomaticDownload()) {
            deferredDownloadMask |= downloadMask;
            return;
        }
        newDownloadObjectsAvailable(downloadMask, getCurrentDownloadMask());
    }

    private void newDownloadObjectsAvailable(int downloadMask, int mask) {
        if ((mask & AUTODOWNLOAD_TYPE_PHOTO) != 0 && (downloadMask & AUTODOWNLOAD_TYPE_PHOTO) != 0 && photoDownloadQueue.isEmpty()) {
            getMessagesStorage().getDownloadQueue(AUTODOWNLOAD_TYPE_PHOTO);
        }
        if ((mask & AUTODOWNLOAD_TYPE_AUDIO) != 0 && (downloadMask & AUTODOWNLOAD_TYPE_AUDIO) != 0 && audioDownloadQueue.isEmpty()) {
            getMessagesStorage().getDownloadQueue(AUTODOWNLOAD_TYPE_AUDIO);
        }
        if ((mask & AUTODOWNLOAD_TYPE_VIDEO) != 0 && (downloadMask & AUTODOWNLOAD_TYPE_VIDEO) != 0 && videoDownloadQueue.isEmpty()) {
            getMessagesStorage().getDownloadQueue(AUTODOWNLOAD_TYPE_VIDEO);
        }
        if ((mask & AUTODOWNLOAD_TYPE_DOCUMENT) != 0 && (downloadMask & AUTODOWNLOAD_TYPE_DOCUMENT) != 0 && documentDownloadQueue.isEmpty()) {
            getMessagesStorage().getDownloadQueue(AUTODOWNLOAD_TYPE_DOCUMENT);
        }
    }

    private void checkDownloadFinished(String fileName, int state) {
        DownloadObject downloadObject = downloadQueueKeys.get(fileName);
        if (downloadObject != null) {
            downloadQueueKeys.remove(fileName);
            downloadQueuePairs.remove(new Pair<>(downloadObject.id, downloadObject.type));
            if (state == 0 || state == 2) {
                getMessagesStorage().removeFromDownloadQueue(downloadObject.id, downloadObject.type, false );
            }
            if (downloadObject.type == AUTODOWNLOAD_TYPE_PHOTO) {
                photoDownloadQueue.remove(downloadObject);
                if (photoDownloadQueue.isEmpty()) {
                    newDownloadObjectsAvailable(AUTODOWNLOAD_TYPE_PHOTO);
                }
            } else if (downloadObject.type == AUTODOWNLOAD_TYPE_AUDIO) {
                audioDownloadQueue.remove(downloadObject);
                if (audioDownloadQueue.isEmpty()) {
                    newDownloadObjectsAvailable(AUTODOWNLOAD_TYPE_AUDIO);
                }
            } else if (downloadObject.type == AUTODOWNLOAD_TYPE_VIDEO) {
                videoDownloadQueue.remove(downloadObject);
                if (videoDownloadQueue.isEmpty()) {
                    newDownloadObjectsAvailable(AUTODOWNLOAD_TYPE_VIDEO);
                }
            } else if (downloadObject.type == AUTODOWNLOAD_TYPE_DOCUMENT) {
                documentDownloadQueue.remove(downloadObject);
                if (documentDownloadQueue.isEmpty()) {
                    newDownloadObjectsAvailable(AUTODOWNLOAD_TYPE_DOCUMENT);
                }
            }
        }
    }

    public int generateObserverTag() {
        return lastTag.getAndIncrement();
    }

    public void addLoadingFileObserver(String fileName, FileDownloadProgressListener observer) {
        addLoadingFileObserver(fileName, null, observer);
    }

    public void addLoadingFileObserver(String fileName, MessageObject messageObject, FileDownloadProgressListener observer) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            AndroidUtilities.runOnUIThread(() -> addLoadingFileObserver(fileName, messageObject, observer));
            return;
        }
        if (listenerDispatchDepth != 0) {
            deferredObserverChanges.add(() -> addLoadingFileObserver(fileName, messageObject, observer));
            return;
        }
        removeLoadingFileObserver(observer);

        ArrayList<WeakReference<FileDownloadProgressListener>> arrayList = loadingFileObservers.get(fileName);
        if (arrayList == null) {
            arrayList = new ArrayList<>();
            loadingFileObservers.put(fileName, arrayList);
        }
        arrayList.add(new WeakReference<>(observer));
        if (messageObject != null) watchLoadingMessage(fileName, messageObject);

        observersByTag.put(observer.getObserverTag(), fileName);
    }

    public void removeLoadingFileObserver(FileDownloadProgressListener observer) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            AndroidUtilities.runOnUIThread(() -> removeLoadingFileObserver(observer));
            return;
        }
        if (listenerDispatchDepth != 0) {
            deferredObserverChanges.add(() -> removeLoadingFileObserver(observer));
            return;
        }
        pruneLoadingMessages();
        String fileName = observersByTag.get(observer.getObserverTag());
        if (fileName != null) {
            ArrayList<WeakReference<FileDownloadProgressListener>> arrayList = loadingFileObservers.get(fileName);
            if (arrayList != null) {
                for (int a = 0; a < arrayList.size(); a++) {
                    WeakReference<FileDownloadProgressListener> reference = arrayList.get(a);
                    if (reference.get() == null || reference.get() == observer) {
                        arrayList.remove(a);
                        a--;
                    }
                }
                if (arrayList.isEmpty()) {
                    loadingFileObservers.remove(fileName);
                }
            }
            observersByTag.remove(observer.getObserverTag());
        }
    }

    private static final class LoadingMessageReference extends WeakReference<MessageObject> {
        final String fileName;

        LoadingMessageReference(String fileName, MessageObject message, ReferenceQueue<MessageObject> collected) {
            super(message, collected);
            this.fileName = fileName;
        }
    }

    private void pruneLoadingMessages() {
        LoadingMessageReference reference;
        while ((reference = (LoadingMessageReference) collectedLoadingMessages.poll()) != null) {
            ArrayList<LoadingMessageReference> messages = loadingFileMessagesObservers.get(reference.fileName);
            if (messages != null && messages.remove(reference) && messages.isEmpty()) {
                loadingFileMessagesObservers.remove(reference.fileName);
            }
        }
    }

    private void watchLoadingMessage(String fileName, MessageObject message) {
        ArrayList<LoadingMessageReference> messages = loadingFileMessagesObservers.get(fileName);
        if (messages == null) {
            messages = new ArrayList<>();
            loadingFileMessagesObservers.put(fileName, messages);
        } else {
            for (int i = 0; i < messages.size(); ++i) {
                MessageObject watched = messages.get(i).get();
                if (watched == message) return;
                if (watched == null) messages.remove(i--);
            }
        }
        messages.add(new LoadingMessageReference(fileName, message, collectedLoadingMessages));
    }

    private void markLoadingMessagesComplete(String fileName) {
        pruneLoadingMessages();
        ArrayList<LoadingMessageReference> messages = loadingFileMessagesObservers.remove(fileName);
        if (messages == null) return;
        for (LoadingMessageReference reference : messages) {
            MessageObject message = reference.get();
            if (message != null) message.mediaExists = true;
        }
    }

    private void dispatchFileObservers(String fileName, boolean terminal, Consumer<FileDownloadProgressListener> callback) {
        ArrayList<WeakReference<FileDownloadProgressListener>> listeners = terminal
                ? loadingFileObservers.remove(fileName) : loadingFileObservers.get(fileName);
        if (listeners == null) return;
        if (terminal) {
            for (WeakReference<FileDownloadProgressListener> reference : listeners) {
                FileDownloadProgressListener listener = reference.get();
                if (listener != null) observersByTag.remove(listener.getObserverTag());
            }
        }
        listenerDispatchDepth++;
        try {
            for (WeakReference<FileDownloadProgressListener> reference : listeners) {
                if (!terminal && loadingFileObservers.get(fileName) != listeners) break;
                FileDownloadProgressListener listener = reference.get();
                if (listener != null) callback.accept(listener);
            }
        } finally {
            if (--listenerDispatchDepth == 0) {
                try {
                    for (int i = 0; i < deferredObserverChanges.size(); ++i) deferredObserverChanges.get(i).run();
                } finally {
                    deferredObserverChanges.clear();
                }
            }
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.fileLoadFailed || id == NotificationCenter.httpFileDidFailedLoad) {
            String fileName = (String) args[0];
            Integer canceled = (Integer) args[1];
            dispatchFileObservers(fileName, canceled != 1, listener -> listener.onFailedDownload(fileName, canceled == 1));
            checkDownloadFinished(fileName, canceled);
        } else if (id == NotificationCenter.fileLoaded || id == NotificationCenter.httpFileDidLoad) {
            String fileName = (String) args[0];
            markLoadingMessagesComplete(fileName);
            dispatchFileObservers(fileName, true, listener -> listener.onSuccessDownload(fileName));
            checkDownloadFinished(fileName, 0);
        } else if (id == NotificationCenter.fileLoadProgressChanged) {
            String fileName = (String) args[0];
            long loadedSize = (Long) args[1];
            long totalSize = (Long) args[2];
            dispatchFileObservers(fileName, false, listener -> listener.onProgressDownload(fileName, loadedSize, totalSize));
        } else if (id == NotificationCenter.fileUploadProgressChanged) {
            String fileName = (String) args[0];
            long loadedSize = (Long) args[1];
            long totalSize = (Long) args[2];
            boolean enc = (Boolean) args[3];
            dispatchFileObservers(fileName, false, listener -> listener.onProgressUpload(fileName, loadedSize, totalSize, enc));
            try {
                ArrayList<SendMessagesHelper.DelayedMessage> delayedMessages = getSendMessagesHelper().getDelayedMessages(fileName);
                if (delayedMessages != null) {
                    for (int a = 0; a < delayedMessages.size(); a++) {
                        SendMessagesHelper.DelayedMessage delayedMessage = delayedMessages.get(a);
                        if (delayedMessage.encryptedChat == null) {
                            long dialogId = delayedMessage.peer;
                            int topMessageId = delayedMessage.topMessageId;
                            Long lastTime = typingTimes.get(dialogId);
                            if (delayedMessage.type == 4) {
                                if (lastTime == null || lastTime + 4000 < System.currentTimeMillis()) {
                                    MessageObject messageObject = (MessageObject) delayedMessage.extraHashMap.get(fileName + "_i");
                                    if (messageObject != null && messageObject.isVideo()) {
                                        getMessagesController().sendTyping(dialogId, topMessageId, 5, 0);
                                    } else if (messageObject != null && messageObject.getDocument() != null) {
                                        getMessagesController().sendTyping(dialogId, topMessageId, 3, 0);
                                    } else {
                                        getMessagesController().sendTyping(dialogId, topMessageId, 4, 0);
                                    }
                                    typingTimes.put(dialogId, System.currentTimeMillis());
                                }
                            } else {
                                TLRPC.Document document = delayedMessage.obj.getDocument();
                                if (lastTime == null || lastTime + 4000 < System.currentTimeMillis()) {
                                    if (delayedMessage.obj.isRoundVideo()) {
                                        getMessagesController().sendTyping(dialogId, topMessageId, 8, 0);
                                    } else if (delayedMessage.obj.isVideo()) {
                                        getMessagesController().sendTyping(dialogId, topMessageId, 5, 0);
                                    } else if (delayedMessage.obj.isVoice()) {
                                        getMessagesController().sendTyping(dialogId, topMessageId, 9, 0);
                                    } else if (delayedMessage.obj.getDocument() != null) {
                                        getMessagesController().sendTyping(dialogId, topMessageId, 3, 0);
                                    } else if (delayedMessage.photoSize != null) {
                                        getMessagesController().sendTyping(dialogId, topMessageId, 4, 0);
                                    }
                                    typingTimes.put(dialogId, System.currentTimeMillis());
                                }
                            }
                        }
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    public static int uploadPercent(long loaded, long total) {
        if (total <= 0) return -1;
        if (loaded >= total) return 100;
        return Math.max(0, Math.min(99, (int) (loaded * 100.0 / total)));
    }

    public static float getProgress(long[] progressSizes) {
        if (progressSizes == null || progressSizes.length < 2 || progressSizes[1] == 0) {
            return 0f;
        }
        return Math.min(1f, progressSizes[0] / (float) progressSizes[1]);
    }


    private static Pair<Integer, Long> downloadKey(TLRPC.Document document) {
        return document == null ? null : Pair.create(document.dc_id, document.id);
    }

    static boolean matchesDownload(TLRPC.Document document, int dcId, long id) {
        return document != null && document.dc_id == dcId && document.id == id;
    }

    static TLRPC.Document findDownloadDocument(TLRPC.Message message, int dcId, long id) {
        TLRPC.Document document = MessageObject.getDocument(message);
        if (matchesDownload(document, dcId, id)) {
            return document;
        }
        TLRPC.MessageMedia media = MessageObject.getMedia(message);
        if (media != null) {
            for (TLRPC.Document alternate : media.alt_documents) {
                if (matchesDownload(alternate, dcId, id)) {
                    return alternate;
                }
            }
        }
        return null;
    }

    private static MessageObject findDownloadRow(ArrayList<MessageObject> rows, Pair<Integer, Long> key) {
        for (MessageObject row : rows) {
            if (matchesDownload(row.getDocument(), key.first, key.second)) {
                return row;
            }
        }
        return null;
    }

    private void resetDownloads() {
        for (DownloadAttempt attempt : downloadAttempts.values()) {
            attempt.active = false;
        }
        downloadAttempts.clear();
        downloadingFiles.clear();
        recentDownloadingFiles.clear();
        clearUnviewedDownloads();
        AndroidUtilities.cancelRunOnUIThread(clearUnviewedDownloadsRunnale);
        downloadRestore = null;
        downloadsLoaded = false;
        downloadsOwner = null;
    }

    private boolean useDownloadsOwner(FileLoader.TransferOwner owner) {
        if (!owner.isCurrent()) {
            return false;
        }
        if (!owner.matches(downloadsOwner)) {
            resetDownloads();
            downloadsOwner = owner;
        }
        return true;
    }

    private void markDownloadChanged(Pair<Integer, Long> key) {
        if (downloadRestore != null) {
            downloadRestore.changed.add(key);
        }
    }

    DownloadAttempt prepareDownload(TLRPC.Document document, MessageObject parent, int cacheType, FileLoader.TransferOwner owner) {
        if (parent == null || parent.currentAccount != currentAccount || !useDownloadsOwner(owner)) {
            return null;
        }
        restoreDownloadingFiles(owner);
        Pair<Integer, Long> key = downloadKey(document);
        if (findDownloadRow(recentDownloadingFiles, key) != null) {
            return null;
        }
        MessageObject row = findDownloadRow(downloadingFiles, key);
        if (row == null) {
            TLRPC.Message source = parent.messageOwner;
            if (parent.getFeedRealId() != parent.getId()) {
                source = app.nimarkogram.messenger.feed.TimelinePosts.copyMessage(source);
                source.id = parent.getFeedRealId();
                source.realId = 0;
            }
            row = new MessageObject(currentAccount, source, false, false);
            row.setDownloadsDocument(document, cacheType);
            downloadingFiles.add(0, row);
            markDownloadChanged(key);
            persistDownload(row, key, owner);
        }
        DownloadAttempt attempt = new DownloadAttempt(owner, key, row, parent,
                MessageObject.isRoundVideoDocument(document) && !parent.isSecretMedia());
        DownloadAttempt previous = downloadAttempts.put(key, attempt);
        if (previous != null) {
            previous.active = false;
        }
        return attempt;
    }

    public boolean isActiveDownloadForMessage(MessageObject message, String fileName) {
        if (message == null || message.currentAccount != currentAccount || fileName == null
                || message.isRoundVideo()) return false;
        DownloadAttempt attempt = downloadAttempts.get(downloadKey(message.getDocument()));
        return attempt != null && attempt.active && !attempt.cancelled && attempt.owner.isCurrent()
                && attempt.requester.getDialogId() == message.getDialogId()
                && attempt.requester.getFeedRealId() == message.getFeedRealId()
                && fileName.equals(attempt.row.getFileName()) && getFileLoader().isLoadingFile(fileName);
    }

    private DownloadAttempt getRoundVideoDownloadAttempt(TLRPC.Document document) {
        DownloadAttempt attempt = downloadAttempts.get(downloadKey(document));
        return attempt != null && attempt.scopedRoundVideo && attempt.active && !attempt.cancelled
                && attempt.owner.isCurrent() ? attempt : null;
    }

    DownloadAttempt getRoundVideoDownloadAttempt(TLRPC.Document document, MessageObject requester) {
        DownloadAttempt attempt = getRoundVideoDownloadAttempt(document);
        if (attempt == null || requester.currentAccount != currentAccount
                || attempt.requester.getDialogId() != requester.getDialogId()
                || attempt.requester.getFeedRealId() != requester.getFeedRealId()) {
            return null;
        }
        return attempt;
    }

    public boolean isRoundVideoDownloadSelected(TLRPC.Document document, MessageObject requester) {
        return getRoundVideoDownloadAttempt(document, requester) != null;
    }

    public boolean isRoundVideoDownloadSelected(TLRPC.Document document) {
        return getRoundVideoDownloadAttempt(document) != null;
    }

    private void persistDownload(MessageObject row, Pair<Integer, Long> key, FileLoader.TransferOwner owner) {
        getMessagesStorage().getStorageQueue().postRunnable(() -> {
            if (!owner.isCurrent()) {
                return;
            }
            NativeByteBuffer data = null;
            SQLitePreparedStatement statement = null;
            try {
                data = new NativeByteBuffer(row.messageOwner.getObjectSize());
                row.messageOwner.serializeToStream(data);
                statement = getMessagesStorage().getDatabase().executeFast("REPLACE INTO downloading_documents VALUES(?, ?, ?, ?, ?)");
                statement.bindByteBuffer(1, data);
                statement.bindInteger(2, key.first);
                statement.bindLong(3, key.second);
                statement.bindInteger(4, 0);
                statement.bindLong(5, System.currentTimeMillis());
                statement.step();
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                if (statement != null) statement.dispose();
                if (data != null) data.reuse();
            }
        });
    }

    void finishDownloadAttempt(DownloadAttempt attempt, FileLoadOperation operation, boolean success, int reason) {
        if (attempt == null) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (!attempt.owner.isCurrent() || !attempt.active || downloadAttempts.get(attempt.key) != attempt
                    || operation != null && attempt.operation != operation) {
                return;
            }
            downloadAttempts.remove(attempt.key);
            attempt.active = false;
            if (attempt.cancelled) {
                return;
            }
            if (success) {
                completeDownloadRow(attempt.row, attempt.key, attempt.owner);
            } else if (reason == 0 && downloadingFiles.remove(attempt.row)) {
                markDownloadChanged(attempt.key);
                deleteDownloadRow(attempt.key, attempt.owner);
                getNotificationCenter().postNotificationName(NotificationCenter.onDownloadingFilesChanged);
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.showBulletin, Bulletin.TYPE_ERROR,
                        LocaleController.formatString("MessageNotFound", R.string.MessageNotFound));
            }
        });
    }

    private void completeDownloadRow(MessageObject row, Pair<Integer, Long> key, FileLoader.TransferOwner owner) {
        if (!downloadingFiles.remove(row)) {
            return;
        }
        row.mediaExists = true;
        recentDownloadingFiles.add(0, row);
        putToUnviewedDownloads(row);
        markDownloadChanged(key);
        getMessagesStorage().getStorageQueue().postRunnable(() -> {
            if (!owner.isCurrent()) {
                return;
            }
            try {
                String req = String.format(Locale.ENGLISH, "UPDATE downloading_documents SET state = 1, date = %d WHERE hash = %d AND id = %d", System.currentTimeMillis(), key.first, key.second);
                getMessagesStorage().getDatabase().executeFast(req).stepThis().dispose();
                trimCompletedDownloads();
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
        getNotificationCenter().postNotificationName(NotificationCenter.onDownloadingFilesChanged);
    }

    private void trimCompletedDownloads() throws SQLiteException {
        getMessagesStorage().getDatabase().executeFast("DELETE FROM downloading_documents WHERE state = 1 AND rowid NOT IN (SELECT rowid FROM downloading_documents WHERE state = 1 ORDER BY date DESC LIMIT 100)").stepThis().dispose();
    }

    private void deleteDownloadRow(Pair<Integer, Long> key, FileLoader.TransferOwner owner) {
        getMessagesStorage().getStorageQueue().postRunnable(() -> {
            if (!owner.isCurrent()) {
                return;
            }
            SQLitePreparedStatement statement = null;
            try {
                statement = getMessagesStorage().getDatabase().executeFast("DELETE FROM downloading_documents WHERE hash = ? AND id = ?");
                statement.bindInteger(1, key.first);
                statement.bindLong(2, key.second);
                statement.step();
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                if (statement != null) statement.dispose();
            }
        });
    }

    public void resumeDownload(MessageObject message) {
        if (message.currentAccount != currentAccount || downloadsOwner == null || !downloadsOwner.isCurrent()) {
            return;
        }
        Pair<Integer, Long> key = downloadKey(message.getDocument());
        if (key == null) {
            return;
        }
        MessageObject row = findDownloadRow(downloadingFiles, key);
        if (row == null) {
            row = findDownloadRow(recentDownloadingFiles, key);
        }
        if (row != null && row.messageOwner == message.messageOwner) {
            getFileLoader().loadFileForDownload(row.getDocument(), row, FileLoader.PRIORITY_LOW, row.downloadsCacheType);
        }
    }

    public void reconcileDownloadFiles(ArrayList<MessageObject> completed, ArrayList<MessageObject> missing) {
        FileLoader.TransferOwner owner = downloadsOwner;
        if (owner == null || !owner.isCurrent()) {
            return;
        }
        for (MessageObject row : completed) {
            Pair<Integer, Long> key = downloadKey(row.getDocument());
            if (key != null && !downloadAttempts.containsKey(key) && !getFileLoader().isLoadingFile(row.getFileName())) {
                completeDownloadRow(row, key, owner);
            }
        }
        boolean changed = false;
        for (MessageObject row : missing) {
            if (recentDownloadingFiles.remove(row)) {
                Pair<Integer, Long> key = downloadKey(row.getDocument());
                if (key != null) {
                    markDownloadChanged(key);
                    deleteDownloadRow(key, owner);
                }
                removeUnviewedDownload(row);
                changed = true;
            }
        }
        if (changed) {
            getNotificationCenter().postNotificationName(NotificationCenter.onDownloadingFilesChanged);
        }
    }

    private void removeUnviewedDownload(MessageObject row) {
        if (unviewedDownloads.get(row.getId()) == row) {
            unviewedDownloads.remove(row.getId());
        }
    }

    Runnable clearUnviewedDownloadsRunnale = new Runnable() {
        @Override
        public void run() {
            clearUnviewedDownloads();
            getNotificationCenter().postNotificationName(NotificationCenter.onDownloadingFilesChanged);
        }
    };
    private void putToUnviewedDownloads(MessageObject parentObject) {
        unviewedDownloads.put(parentObject.getId(), parentObject);
        AndroidUtilities.cancelRunOnUIThread(clearUnviewedDownloadsRunnale);
        AndroidUtilities.runOnUIThread(clearUnviewedDownloadsRunnale, 60000);
    }

    public void clearUnviewedDownloads() {
        unviewedDownloads.clear();
    }

    public void checkUnviewedDownloads(int messageId, long dialogId) {
        MessageObject messageObject = unviewedDownloads.get(messageId);
        if (messageObject != null && messageObject.getDialogId() == dialogId) {
            unviewedDownloads.remove(messageId);
            if (unviewedDownloads.size() == 0) {
                getNotificationCenter().postNotificationName(NotificationCenter.onDownloadingFilesChanged);
            }
        }
    }

    public boolean hasUnviewedDownloads() {
        return unviewedDownloads.size() > 0;
    }

    public void loadDownloadingFiles() {
        FileLoader.TransferOwner owner = FileLoader.captureTransferOwner(currentAccount);
        AndroidUtilities.executeOnUIThread(() -> {
            if (useDownloadsOwner(owner)) {
                restoreDownloadingFiles(owner);
            }
        });
    }

    private void restoreDownloadingFiles(FileLoader.TransferOwner owner) {
        if (downloadsLoaded || downloadRestore != null) {
            return;
        }
        DownloadRestore restore = new DownloadRestore();
        downloadRestore = restore;
        getMessagesStorage().getStorageQueue().postRunnable(() -> {
            if (!owner.isCurrent()) {
                return;
            }
            ArrayList<MessageObject> pending = new ArrayList<>();
            ArrayList<MessageObject> recent = new ArrayList<>();
            SQLiteCursor cursor = null;
            boolean loaded = false;
            try {
                trimCompletedDownloads();
                cursor = getMessagesStorage().getDatabase().queryFinalized("SELECT data, state, hash, id FROM downloading_documents ORDER BY date DESC");
                while (cursor.next()) {
                    NativeByteBuffer data = cursor.byteBufferValue(0);
                    if (data == null) {
                        continue;
                    }
                    try {
                        TLRPC.Message message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                        if (message == null) {
                            continue;
                        }
                        message.readAttachPath(data, owner.userId);
                        TLRPC.Document document = findDownloadDocument(message, cursor.intValue(2), cursor.longValue(3));
                        if (!FileLoader.isDownloadsDocument(document)) {
                            continue;
                        }
                        MessageObject row = new MessageObject(currentAccount, message, false, false);
                        int cacheType = row.shouldEncryptPhotoOrVideo() ? ImageLoader.CACHE_TYPE_ENCRYPTED
                                : document.key != null || row.isRoundVideo() ? 1 : 0;
                        row.setDownloadsDocument(document, cacheType);
                        (cursor.intValue(1) == 0 ? pending : recent).add(row);
                    } finally {
                        data.reuse();
                    }
                }
                loaded = true;
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                if (cursor != null) cursor.dispose();
            }
            if (loaded && owner.isCurrent()) {
                getFileLoader().checkMediaExistance(pending);
                getFileLoader().checkMediaExistance(recent);
            }
            final boolean success = loaded;
            AndroidUtilities.runOnUIThread(() -> {
                if (downloadRestore != restore || !owner.isCurrent()) {
                    return;
                }
                downloadRestore = null;
                if (!success) {
                    return;
                }
                downloadsLoaded = true;
                mergeRestoredDownloads(pending, downloadingFiles, restore);
                if (!restore.clearedRecent) {
                    mergeRestoredDownloads(recent, recentDownloadingFiles, restore);
                }
                getNotificationCenter().postNotificationName(NotificationCenter.onDownloadingFilesChanged);
            });
        });
    }

    private void mergeRestoredDownloads(ArrayList<MessageObject> restored, ArrayList<MessageObject> rows, DownloadRestore restore) {
        for (MessageObject row : restored) {
            Pair<Integer, Long> key = downloadKey(row.getDocument());
            if (!restore.changed.contains(key) && findDownloadRow(downloadingFiles, key) == null
                    && findDownloadRow(recentDownloadingFiles, key) == null) {
                rows.add(row);
            }
        }
    }

    public void swapLoadingPriority(MessageObject o1, MessageObject o2) {
        Pair<Integer, Long> first = downloadKey(o1.getDocument());
        Pair<Integer, Long> second = downloadKey(o2.getDocument());
        int index1 = first == null ? -1 : downloadingFiles.indexOf(findDownloadRow(downloadingFiles, first));
        int index2 = second == null ? -1 : downloadingFiles.indexOf(findDownloadRow(downloadingFiles, second));
        if (index1 >= 0 && index2 >= 0) {
            Collections.swap(downloadingFiles, index1, index2);
        }
        updateFilesLoadingPriority();
    }

    public void updateFilesLoadingPriority() {
        for (int i = downloadingFiles.size() - 1; i >= 0; i--) {
            MessageObject row = downloadingFiles.get(i);
            if (getFileLoader().isLoadingFile(row.getFileName())) {
                TLRPC.Document document = row.getDocument();
                DownloadAttempt attempt = getRoundVideoDownloadAttempt(document);
                if (attempt != null) {
                    getFileLoader().updateRoundVideoDownloadPriority(attempt, FileLoader.PRIORITY_NORMAL_UP);
                } else if (!MessageObject.isRoundVideoDocument(document) || row.isSecretMedia()) {
                    getFileLoader().loadFile(document, row, FileLoader.PRIORITY_NORMAL_UP, row.downloadsCacheType, false);
                }
            }
        }
    }

    public void clearRecentDownloadedFiles() {
        FileLoader.TransferOwner owner = FileLoader.captureTransferOwner(currentAccount);
        if (!useDownloadsOwner(owner)) {
            return;
        }
        restoreDownloadingFiles(owner);
        if (downloadRestore != null) {
            downloadRestore.clearedRecent = true;
        }
        recentDownloadingFiles.clear();
        clearUnviewedDownloads();
        getMessagesStorage().getStorageQueue().postRunnable(() -> {
            if (!owner.isCurrent()) {
                return;
            }
            try {
                getMessagesStorage().getDatabase().executeFast("DELETE FROM downloading_documents WHERE state = 1").stepThis().dispose();
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
        getNotificationCenter().postNotificationName(NotificationCenter.onDownloadingFilesChanged);
    }

    public void deleteRecentFiles(ArrayList<MessageObject> messageObjects) {
        FileLoader.TransferOwner owner = FileLoader.captureTransferOwner(currentAccount);
        if (!useDownloadsOwner(owner)) {
            return;
        }
        restoreDownloadingFiles(owner);
        for (MessageObject selected : messageObjects) {
            TLRPC.Document document = selected.getDocument();
            Pair<Integer, Long> key = downloadKey(document);
            if (key == null || selected.currentAccount != currentAccount) {
                continue;
            }
            MessageObject row = findDownloadRow(downloadingFiles, key);
            if (row != null) {
                downloadingFiles.remove(row);
            } else {
                row = findDownloadRow(recentDownloadingFiles, key);
                if (row != null) {
                    recentDownloadingFiles.remove(row);
                    removeUnviewedDownload(row);
                }
            }
            DownloadAttempt attempt = downloadAttempts.remove(key);
            if (attempt != null) {
                attempt.active = false;
            }
            markDownloadChanged(key);
            selected.putInDownloadsStore = false;
            getFileLoader().cancelLoadFile(document, true);
            getFileLoader().deleteDownloadedFile(row != null ? row : selected, owner);
            deleteDownloadRow(key, owner);
        }
        getNotificationCenter().postNotificationName(NotificationCenter.onDownloadingFilesChanged);
    }

    public boolean isDownloading(MessageObject requester) {
        if (requester.currentAccount != currentAccount) return false;
        for (MessageObject row : downloadingFiles) {
            if (row.getDialogId() == requester.getDialogId() && row.getFeedRealId() == requester.getFeedRealId()) return true;
        }
        return false;
    }

    public boolean isDownloading(int messageId) {
        for (int i = 0; i < downloadingFiles.size(); i++) {
            if (downloadingFiles.get(i).messageOwner.id == messageId) {
                return true;
            }
        }
        return false;
    }

    public boolean canPreloadStories() {
        Preset preset;
        int networkType = ApplicationLoader.getAutodownloadNetworkType();
        if (networkType == StatsController.TYPE_WIFI) {
            if (!wifiPreset.enabled) {
                return false;
            }
            preset = getCurrentWiFiPreset();

        } else if (networkType == StatsController.TYPE_ROAMING) {
            if (!roamingPreset.enabled) {
                return false;
            }
            preset = getCurrentRoamingPreset();
        } else {
            if (!mobilePreset.enabled) {
                return false;
            }
            preset = getCurrentMobilePreset();
        }
        return preset.preloadStories;
    }

    private boolean nimarkoCanDownload(TLRPC.Message message, MessageObject messageObject) {
        if (app.nimarkogram.messenger.AppConfig.enableMsgFilters) {
            if (messageObject == null) {
                if (message == null) return true;
                messageObject = new MessageObject(currentAccount, message, false, false);
            }
            return !messageObject.shouldBlockMessage();
        }
        return true;
    }
}
