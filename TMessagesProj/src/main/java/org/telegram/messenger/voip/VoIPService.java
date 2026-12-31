/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Grishka, 2013-2016.
 */

package org.telegram.messenger.voip;

import org.telegram.messenger.broadcast.BroadcastController;
import org.telegram.messenger.broadcast.RtmpStreamPlayer;
import org.telegram.messenger.voip.broadcast.BroadcastListenerSession;
import org.telegram.messenger.voip.broadcast.RtmpStreamVideoSinks;

import static org.telegram.messenger.MessagesController.findUpdates;
import static org.telegram.messenger.MessagesController.findUpdatesAndRemove;

import android.Manifest;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Icon;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.media.MediaRouter;
import android.media.RingtoneManager;
import android.media.SoundPool;
import android.media.audiofx.AcousticEchoCanceler;
import android.media.audiofx.NoiseSuppressor;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.Vibrator;
import android.provider.Settings;
import android.telecom.CallAudioState;
import android.telecom.Connection;
import android.telecom.DisconnectCause;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.telephony.TelephonyManager;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.LruCache;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.RemoteViews;
import android.widget.Toast;

import androidx.annotation.Nullable;

import org.json.JSONObject;
import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.StatsController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.XiaomiUtilities;
import org.telegram.messenger.utils.tlutils.TlUtils;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.Vector;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.JoinCallAlert;
import org.telegram.ui.Components.PermissionRequest;
import org.telegram.ui.Components.Premium.LimitReachedBottomSheet;
import org.telegram.ui.Components.voip.VoIPHelper;
import org.telegram.ui.DarkBlueThemeResourcesProvider;
import org.telegram.ui.GroupCallActivity;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.VoIPFeedbackActivity;
import org.telegram.ui.VoIPFragment;
import org.telegram.ui.VoIPPermissionActivity;
import org.telegram.messenger.voip.render.TextureViewRenderer;
import org.webrtc.VideoFrame;
import org.webrtc.VideoSink;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

import app.nimarkogram.messenger.distribution.ClientRelays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

@SuppressLint("NewApi")
public class VoIPService extends Service implements SensorEventListener, AudioManager.OnAudioFocusChangeListener, NotificationCenter.NotificationCenterDelegate, VoIPServiceState {

	public static final int CALL_MIN_LAYER = 65;

	public static final int STATE_HANGING_UP = 10;
	public static final int STATE_EXCHANGING_KEYS = 12;
	public static final int STATE_WAITING = 13;
	public static final int STATE_REQUESTING = 14;
	public static final int STATE_WAITING_INCOMING = 15;
	public static final int STATE_RINGING = 16;
	public static final int STATE_BUSY = 17;

	public static final int STATE_WAIT_INIT = Instance.STATE_WAIT_INIT;
	public static final int STATE_WAIT_INIT_ACK = Instance.STATE_WAIT_INIT_ACK;
	public static final int STATE_ESTABLISHED = Instance.STATE_ESTABLISHED;
	public static final int STATE_FAILED = Instance.STATE_FAILED;
	public static final int STATE_RECONNECTING = Instance.STATE_RECONNECTING;
	public static final int STATE_CREATING = 6;
	public static final int STATE_ENDED = 11;
	public static final String ACTION_HEADSET_PLUG = "android.intent.action.HEADSET_PLUG";

	private static final int ID_ONGOING_CALL_NOTIFICATION = 201;
	private static final int ID_INCOMING_CALL_NOTIFICATION = 202;
	public static final int ID_INCOMING_CALL_PRENOTIFICATION = 203;

	public static final int QUALITY_SMALL = 0;
	public static final int QUALITY_MEDIUM = 1;
	public static final int QUALITY_FULL = 2;

	public static final int CAPTURE_DEVICE_CAMERA = 0;
	public static final int CAPTURE_DEVICE_SCREEN = 1;

	public static final int DISCARD_REASON_HANGUP = 1;
	public static final int DISCARD_REASON_DISCONNECT = 2;
	public static final int DISCARD_REASON_MISSED = 3;
	public static final int DISCARD_REASON_LINE_BUSY = 4;
	public static final int DISCARD_REASON_CONVERT = 5;

	public static final int AUDIO_ROUTE_EARPIECE = 0;
	public static final int AUDIO_ROUTE_SPEAKER = 1;
	public static final int AUDIO_ROUTE_BLUETOOTH = 2;

	public static final boolean USE_CONNECTION_SERVICE = isDeviceCompatibleWithConnectionServiceAPI();

	private int currentAccount = -1;
	private static final int PROXIMITY_SCREEN_OFF_WAKE_LOCK = 32;
	private static final long PROXIMITY_NEAR_DEBOUNCE_MS = 160L;
	private static volatile VoIPService sharedInstance;
	private final Object audioOwner = new Object();

	static Object currentAudioOwner() {
		final VoIPService service = sharedInstance;
		return service == null || service.serviceDestroyed || service.isCallEnded ? null : service.audioOwner;
	}
	private static Runnable setModeRunnable;
	private static final Object sync = new Object();
	private static long soundServiceGeneration;
	private long soundGeneration = soundServiceGeneration;
	private volatile boolean serviceDestroyed;
	private boolean serviceInitialized, serviceReceiverRegistered;
	private volatile boolean soundPoolReleased;
	private boolean terminalStateHandled;
	private NetworkInfo lastNetInfo;
	private int currentState = 0;
	private boolean wasConnected;

	private boolean reconnectScreenCapture;

	private TLGen_Chat chat;

	private boolean isVideoAvailable;
	private boolean notificationsDisabled;
	private boolean instantAccept;
	private boolean switchingCamera;
	private boolean isFrontFaceCamera = true;
	private boolean isPrivateScreencast;
	private String lastError;
	private PowerManager.WakeLock proximityWakelock;
	private PowerManager.WakeLock cpuWakelock;
	private boolean isProximityNear;
	private boolean lastProximitySensorNear;
	private boolean hasValidProximitySample;
	private Runnable proximityNearRunnable;
	private int proximityNearGeneration;
	private boolean isHeadsetPlugged;
	private int previousAudioOutput = -1;
	private int audioRouteGeneration;
	private boolean wiredPlugHandled;
	private ArrayList<StateListener> stateListeners = new ArrayList<>();
	private MediaPlayer ringtonePlayer;
	private Vibrator vibrator;
	private SoundPool soundPool;
	private int spRingbackID;
	private int spFailedID;
	private int spEndId;
	private int spVoiceChatEndId;
	private int spVoiceChatStartId;
	private int spVoiceChatConnecting;
	private int spBusyId;
	private int spConnectingId;
	private volatile int spPlayId;
	private int spStartRecordId;
	private int spAllowTalkId;
	private boolean needPlayEndSound;
	private boolean hasAudioFocus;
	private boolean micMute;
	private boolean unmutedByHold;
	private BluetoothAdapter btAdapter;
	private Instance.TrafficStats prevTrafficStats;
	private boolean isBtHeadsetConnected;
	private volatile boolean isCallEnded;

	private Runnable updateNotificationRunnable;

	private Runnable onDestroyRunnable;

	private Runnable switchingStreamTimeoutRunnable;

	private boolean playedConnectedSound;
	private boolean switchingStream;
	private boolean switchingAccount;

	public TLGen_PhoneCall privateCall;
	public ChatObject.Call groupCall;

    public TLGen_PhoneCall getPrivateCall() {
        return privateCall;
    }

	public boolean currentGroupModeStreaming;

	private boolean createGroupCall;
	private int scheduleDate;
	private TLGen_InputPeer groupCallPeer;
	public boolean hasFewPeers;
	public boolean isRtmpStream;
	private String joinHash;
	private TLGen_InputGroupCall joinConference;
	private TLGen_GroupCall joinConferenceCall;
	private long[] inviteUsers;
	private Boolean muteOnStart;

	private int remoteVideoState = Instance.VIDEO_STATE_INACTIVE;
	private volatile TLGen_DataJSON myParams;
	private volatile NmPreparedGroupParamsBatch nmCameraParamsBatch;
	private final AtomicInteger nmGroupJoinGeneration = new AtomicInteger();
	private final AtomicInteger nmPresentationJoinGeneration = new AtomicInteger();
	private final AtomicInteger nmPrivateCallGeneration = new AtomicInteger();
	private static final int NM_MAX_PENDING_SIGNALING_PACKETS = 128;
	private static final int NM_MAX_PENDING_SIGNALING_BYTES = 1024 * 1024;
	private NmPendingPrivateCall nmPendingPrivateCall;

	private static final class NmPendingPrivateCall {
		final long callId;
		final int generation;
		final ArrayDeque<byte[]> signaling = new ArrayDeque<>();
		int signalingPackets;
		int signalingBytes;

		NmPendingPrivateCall(long callId, int generation) {
			this.callId = callId;
			this.generation = generation;
		}
	}

	private int[] mySource = new int[2];
	private NativeInstance convertingVoip;
	private NativeInstance[] tgVoip = new NativeInstance[2];

	private final Object signalingLock = new Object();
	private NativeInstance signalingTarget;
	private long signalingTargetCallId;
	private final ArrayList<TLGen_Update_updatePhoneCallSignalingData> pendingSignalingData = new ArrayList<>();
	private int pendingSignalingBytes;
	private boolean signalingClosed;
	private long[] captureDevice = new long[2];
	private int[] videoState = {Instance.VIDEO_STATE_INACTIVE, Instance.VIDEO_STATE_INACTIVE};
	public boolean isConverting() {
		return convertingVoip != null;
	}

	public ConferenceCall conference;
	@Override
	public boolean isConference() {
		return joinConference != null || conference != null;
	}

	@Override
	public boolean isCallingVideo() {
		if (privateCall != null) {
			return privateCall.video;
		}
		return false;
	}

	@Override
	public TLGen_GroupCall getGroupCall() {
		return groupCall != null ? groupCall.call : null;
	}

	@Override
	public ArrayList<TLGen_GroupCallParticipant> getGroupParticipants() {
		return groupCall != null ? groupCall.sortedParticipants : null;
	}

	private long callStartTime;
	private volatile boolean playingSound;
	private boolean isOutgoing;
	public boolean videoCall;
	private Runnable timeoutRunnable;

	private Boolean mHasEarpiece;
	private boolean wasEstablished;
	private int signalBarCount;
	private int remoteAudioState = Instance.AUDIO_STATE_ACTIVE;
	private boolean audioConfigured;
	private boolean applyingOutgoingRoute;
	private int audioRouteToSet = AUDIO_ROUTE_BLUETOOTH;
	private boolean speakerphoneStateToSet;
	private CallConnection systemCallConnection;
	private int callDiscardReason;
	private boolean bluetoothScoActive;
	private boolean bluetoothScoConnecting;
	private boolean needSwitchToBluetoothAfterScoActivates;
	private boolean didDeleteConnectionServiceContact;
	private volatile Runnable connectingSoundRunnable;

	public String currentBluetoothDeviceName;

	public final SharedUIParams sharedUIParams = new SharedUIParams();

	private TLGen_User user;
	private int callReqId;

	private byte[] g_a;
	private byte[] a_or_b;
	private byte[] g_a_hash;
	private byte[] authKey;
	private long keyFingerprint;
	private boolean forceRating;

	public static TLGen_PhoneCall callIShouldHavePutIntoIntent;

	public static NativeInstance.AudioLevelsCallback audioLevelsCallback;

	private boolean needSendDebugLog;
	private boolean needRateCall;
	private String lastLogFilePath;
	private long lastTypingTimeSend;

	private boolean endCallAfterRequest;
	private ArrayList<TLGen_PhoneCall> pendingUpdates = new ArrayList<>();
	private Runnable delayedStartOutgoingCall;

	private boolean startedRinging;

	private int classGuid;
	public boolean micSwitching;

	private Runnable afterSoundRunnable = new Runnable() {
		@Override
		public void run() {
			if (!playingSound) {
				return;
			}
			playingSound = false;

			AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
			try {
				VoipAudioManager vam = VoipAudioManager.get();
				am.abandonAudioFocus(VoIPService.this);
				if (ownsSoundAudioCleanup()) {
					am.unregisterMediaButtonEventReceiver(new ComponentName(VoIPService.this, VoIPMediaButtonReceiver.class));
				}
				if (audioDeviceCallback != null) {
					am.unregisterAudioDeviceCallback(audioDeviceCallback);
					audioDeviceCallback = null;
				}
				if (communicationDeviceListener != null) {
					am.removeOnCommunicationDeviceChangedListener(communicationDeviceListener);
					communicationDeviceListener = null;
				}
				if (!USE_CONNECTION_SERVICE && sharedInstance == null && ownsSoundAudioCleanup()) {
					if (isBtHeadsetConnected || bluetoothScoActive || bluetoothScoConnecting) {
						VoipAudioManager.get().stopBluetooth();
						VoipAudioManager.get().setBluetoothOn(false);
						bluetoothScoActive = false;
						bluetoothScoConnecting = false;
					}
					vam.setSpeakerphoneOn(false);
				}
			} catch (Exception e) {
				FileLog.e(e);
			} finally {
				releaseSoundPool();
				resetAudioMode(am);
			}
		}
	};

	private boolean ownsSoundAudioCleanup() {
		synchronized (sync) {
			return soundGeneration == soundServiceGeneration
					&& (sharedInstance == null || sharedInstance == this);
		}
	}

	private boolean canPlaySound(boolean terminal) {
		return !soundPoolReleased && soundPool != null
				&& soundGeneration == soundServiceGeneration
				&& (terminal ? playingSound && (sharedInstance == null || sharedInstance == this)
						: !serviceDestroyed && !isCallEnded && sharedInstance == this);
	}

	private void postSound(Runnable sound) {
		Utilities.globalQueue.postRunnable(() -> {
			synchronized (sync) {
				if (canPlaySound(false)) {
					sound.run();
				}
			}
		});
	}

	private void stopSoundPoolStream() {
		if (soundPool != null && spPlayId != 0) {
			soundPool.stop(spPlayId);
		}
		spPlayId = 0;
	}

	private void releaseSoundPool() {
		soundPoolReleased = true;
		Utilities.globalQueue.postRunnable(() -> {
			SoundPool pool = soundPool;
			soundPool = null;
			spPlayId = 0;
			if (pool != null) {
				pool.release();
			}
		});
	}

	private void playTerminalSound(Runnable sound, int delay, int duration, boolean disconnect) {
		playingSound = true;
		Utilities.globalQueue.postRunnable(() -> {
			boolean attempted = false;
			try {
				synchronized (sync) {
					if (canPlaySound(true)) {
						stopSoundPoolStream();
						sound.run();
						attempted = true;
					}
				}
			} finally {
				final long cleanupAt = SystemClock.uptimeMillis() + (attempted ? duration : 0);
				AndroidUtilities.runOnUIThread(() -> {
					if (playingSound) {
						final long cleanupDelay = Math.max(0, cleanupAt - SystemClock.uptimeMillis());
						AndroidUtilities.runOnUIThread(afterSoundRunnable, cleanupDelay);
						if (disconnect) {
							endConnectionServiceCall(cleanupDelay);
						}
					}
				});
			}
		}, delay);
	}

	private boolean beginCallTermination() {
		if (terminalStateHandled || serviceDestroyed || sharedInstance != null && sharedInstance != this
				|| soundGeneration != 0 && soundGeneration != soundServiceGeneration) {
			return false;
		}
		terminalStateHandled = true;
		isCallEnded = true;
		return true;
	}

	private void resetAudioMode(AudioManager am) {
		synchronized (sync) {
			if (!ownsSoundAudioCleanup()) {
				return;
			}
			Utilities.globalQueue.postRunnable(setModeRunnable = new Runnable() {
				@Override
				public void run() {
					synchronized (sync) {
						if (setModeRunnable != this) {
							return;
						}
						setModeRunnable = null;
						if (sharedInstance != null || soundGeneration != soundServiceGeneration) {
							return;
						}
						try {
							am.setMode(AudioManager.MODE_NORMAL);
						} catch (SecurityException x) {
							FileLog.e("Error setting audio mode to normal", x);
						}
					}
				}
			});
		}
	}

	boolean fetchingBluetoothDeviceName;
	private BluetoothProfile.ServiceListener serviceListener = new BluetoothProfile.ServiceListener() {
		@Override
		public void onServiceDisconnected(int profile) {
			fetchingBluetoothDeviceName = false;
		}

		@Override
		public void onServiceConnected(int profile, BluetoothProfile proxy) {
			try {
				if (!serviceDestroyed && !isCallEnded && isBtHeadsetConnected && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
					for (BluetoothDevice device : proxy.getConnectedDevices()) {
						if (proxy.getConnectionState(device) != BluetoothProfile.STATE_CONNECTED) {
							continue;
						}
						currentBluetoothDeviceName = device.getName();
						break;
					}
				}
			} catch (Throwable e) {
				FileLog.e(e);
			} finally {
				fetchingBluetoothDeviceName = false;
				try {
					BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
					if (adapter != null) adapter.closeProfileProxy(profile, proxy);
				} catch (Exception e) {
					FileLog.e(e);
				}
			}
		}
	};

	private AudioDeviceCallback audioDeviceCallback;
	private AudioManager.OnCommunicationDeviceChangedListener communicationDeviceListener;

	private BroadcastReceiver receiver = new BroadcastReceiver() {

		@Override
		public void onReceive(Context context, Intent intent) {
			if (serviceDestroyed || isCallEnded || sharedInstance != null && sharedInstance != VoIPService.this) return;
			if (ACTION_HEADSET_PLUG.equals(intent.getAction())) {
				final boolean plugged = intent.getIntExtra("state", 0) == 1;
				if (plugged && wiredPlugHandled) return;
				boolean wiredChanged = plugged != isHeadsetPlugged;
				if (wiredChanged) MediaController.onCallAudioRouteChanging(VoIPService.this);
				wiredPlugHandled = plugged;
				isHeadsetPlugged = plugged;
				if (plugged) {
					previousAudioOutput = VoipAudioManager.get().isSpeakerphoneOn() ? 0 : isBluetoothOn() ? 2 : 1;
					applyAudioOutput(1);
				} else if (previousAudioOutput >= 0) {
					int restore = previousAudioOutput;
					previousAudioOutput = -1;
					applyAudioOutput(restore == 2 && !isBluetoothHeadsetConnected() ? 1 : restore);
				} else if (wiredChanged) {
					notifyAudioRouteChanged();
				}
				checkIsNear();
				updateOutputGainControlState();
			} else if (ConnectivityManager.CONNECTIVITY_ACTION.equals(intent.getAction())) {
				updateNetworkType();
			} else if (BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(intent.getAction())) {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.e("bt headset state = " + intent.getIntExtra(BluetoothProfile.EXTRA_STATE, 0));
				}
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
					checkUpdateBluetoothHeadset();
				} else {
					updateBluetoothHeadsetState(intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED) == BluetoothProfile.STATE_CONNECTED);
				}
			} else if (AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED.equals(intent.getAction())) {
				int state = intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, AudioManager.SCO_AUDIO_STATE_DISCONNECTED);
				if (BuildVars.LOGS_ENABLED) {
					FileLog.e("Bluetooth SCO state updated: " + state);
				}
				if (state == AudioManager.SCO_AUDIO_STATE_DISCONNECTED && isBtHeadsetConnected) {
					if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? VoipAudioManager.get().findBluetoothDevice() == null : (!btAdapter.isEnabled() || !PermissionRequest.hasPermission(Manifest.permission.BLUETOOTH_CONNECT) || btAdapter.getProfileConnectionState(BluetoothProfile.HEADSET) != BluetoothProfile.STATE_CONNECTED)) {
						updateBluetoothHeadsetState(false);
						return;
					}
				}
				if (!isBtHeadsetConnected && (state == AudioManager.SCO_AUDIO_STATE_CONNECTING
						|| state == AudioManager.SCO_AUDIO_STATE_CONNECTED)) return;
				bluetoothScoConnecting = state == AudioManager.SCO_AUDIO_STATE_CONNECTING;
				bluetoothScoActive = state == AudioManager.SCO_AUDIO_STATE_CONNECTED;
				if (bluetoothScoActive) {
					fetchBluetoothDeviceName();
					if (needSwitchToBluetoothAfterScoActivates) {
						needSwitchToBluetoothAfterScoActivates = false;
						AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
						VoipAudioManager vam = VoipAudioManager.get();
						vam.setSpeakerphoneOn(false);
						VoipAudioManager.get().setBluetoothOn(true);
					}
				}
				checkIsNear();
				for (VoIPService.StateListener l : stateListeners) {
					l.onAudioSettingsChanged();
				}
			} else if (TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(intent.getAction())) {
				String state = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
				if (TelephonyManager.EXTRA_STATE_OFFHOOK.equals(state)) {
					hangUp();
				}
			} else if (AudioManager.RINGER_MODE_CHANGED_ACTION.equals(intent.getAction())) {
				if (currentState == STATE_WAITING_INCOMING && user != null) {
					AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
					if (am.getRingerMode() == AudioManager.RINGER_MODE_SILENT) {
						stopRinging();
					} else if (ringtonePlayer == null) {
						startRingtoneAndVibration(user.id);
					}
				}
			} else if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
				for (int i = 0; i< stateListeners.size(); i++) {
					stateListeners.get(i).onScreenOnChange(true);
				}
			} else if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
				for (int i = 0; i< stateListeners.size(); i++) {
					stateListeners.get(i).onScreenOnChange(false);
				}
			}
		}
	};

	public boolean isFrontFaceCamera() {
		return isFrontFaceCamera;
	}

	public boolean isScreencast() {
		return isPrivateScreencast;
	}

	public void setMicMute(boolean mute, boolean hold, boolean send) {
		if (micMute == mute || micSwitching) {
			return;
		}
		micMute = mute;
		if (groupCall != null) {
			if (!send) {
				TLGen_GroupCallParticipant self = groupCall.participants.get(getSelfId());
				if (self != null && self.muted && !self.can_self_unmute) {
					send = true;
				}
			}
			if (send) {
				editCallMember(UserConfig.getInstance(currentAccount).getCurrentUser(), mute, null, null, null, null);
				Utilities.globalQueue.postRunnable(updateNotificationRunnable = () -> {
					if (updateNotificationRunnable == null) {
						return;
					}
					updateNotificationRunnable = null;
					showNotification(getTitle(), getRoundAvatarBitmap(this, currentAccount, chat));
				});
			}
		}
		unmutedByHold = !micMute && hold;
		checkIsNear();
		if (convertingVoip != null) {
			convertingVoip.setMuteMicrophone(mute);
		} else if (tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
			tgVoip[CAPTURE_DEVICE_CAMERA].setMuteMicrophone(mute);
		}
		for (StateListener l : stateListeners) {
			l.onAudioSettingsChanged();
		}
	}

	public String getTitle() {
		if (user != null) return ContactsController.formatName(user.first_name, user.last_name);
		if (chat != null) return chat.title;
		return ""; // TODO
	}

	public boolean mutedByAdmin() {
		ChatObject.Call call = groupCall;
		if (call != null) {
			long selfId = getSelfId();
			TLGen_GroupCallParticipant participant = call.participants.get(selfId);
			if (participant != null && !participant.can_self_unmute && participant.muted && !ChatObject.canManageCalls(chat)) {
				return true;
			}
		}
		return false;
	}

	private final HashMap<String, TLGen_GroupCallParticipant> waitingFrameParticipant = new HashMap<>();
	private final LruCache<String, ProxyVideoSink> proxyVideoSinkLruCache = new LruCache<String, ProxyVideoSink>(6) {
		@Override
		protected void entryRemoved(boolean evicted, String key, ProxyVideoSink oldValue, ProxyVideoSink newValue) {
			super.entryRemoved(evicted, key, oldValue, newValue);
			removeIncomingVideoOutput(oldValue);
		}
	};

	public boolean hasVideoCapturer() {
		return captureDevice[CAPTURE_DEVICE_CAMERA] != 0;
	}

	public void checkVideoFrame(TLGen_GroupCallParticipant participant, boolean screencast) {
		String endpointId = screencast ? participant.presentationEndpoint : participant.videoEndpoint;
		if (endpointId == null) {
			return;
		}
		if ((screencast && participant.hasPresentationFrame != ChatObject.VIDEO_FRAME_NO_FRAME) || (!screencast && participant.hasCameraFrame != ChatObject.VIDEO_FRAME_NO_FRAME)) {
			return;
		}

		if (proxyVideoSinkLruCache.get(endpointId) != null || (remoteSinks.get(endpointId) != null && waitingFrameParticipant.get(endpointId) == null)) {
			if (screencast) {
				participant.hasPresentationFrame = ChatObject.VIDEO_FRAME_HAS_FRAME;
			} else {
				participant.hasCameraFrame = ChatObject.VIDEO_FRAME_HAS_FRAME;
			}
			return;
		}
		if (waitingFrameParticipant.containsKey(endpointId)) {
			waitingFrameParticipant.put(endpointId, participant);
			if (screencast) {
				participant.hasPresentationFrame = ChatObject.VIDEO_FRAME_REQUESTING;
			} else {
				participant.hasCameraFrame = ChatObject.VIDEO_FRAME_REQUESTING;
			}
			return;
		}
		if (screencast) {
			participant.hasPresentationFrame = ChatObject.VIDEO_FRAME_REQUESTING;
		} else {
			participant.hasCameraFrame = ChatObject.VIDEO_FRAME_REQUESTING;
		}
		waitingFrameParticipant.put(endpointId, participant);
		addRemoteSink(participant, screencast, new VideoSink() {
			@Override
			public void onFrame(VideoFrame frame) {
				VideoSink thisSink = this;
				if (frame != null && frame.getBuffer().getHeight() != 0 && frame.getBuffer().getWidth() != 0) {
					AndroidUtilities.runOnUIThread(() -> {
						final TLGen_GroupCallParticipant currentParticipant = waitingFrameParticipant.remove(endpointId);
						final ProxyVideoSink proxyVideoSink = remoteSinks.get(endpointId);
						if (proxyVideoSink != null && proxyVideoSink.target == thisSink && proxyVideoSink.hasExtras()) {
							proxyVideoSink.setTarget(null);
						} else if (proxyVideoSink != null && proxyVideoSink.target == thisSink) {
							proxyVideoSinkLruCache.put(endpointId, proxyVideoSink);
							remoteSinks.remove(endpointId);
							proxyVideoSink.setTarget(null);
						}
						if (currentParticipant != null) {
							if (screencast) {
								currentParticipant.hasPresentationFrame = ChatObject.VIDEO_FRAME_HAS_FRAME;
							} else {
								currentParticipant.hasCameraFrame = ChatObject.VIDEO_FRAME_HAS_FRAME;
							}
						}
						if (groupCall != null) {
							groupCall.updateVisibleParticipants();
						}
					});
				}
			}
		}, null);
	}

	public void clearRemoteSinks() {
		proxyVideoSinkLruCache.evictAll();
	}

	public void setAudioRoute(int route) {
		if (route == AUDIO_ROUTE_SPEAKER) {
			setAudioOutput(0);
		} else if (route == AUDIO_ROUTE_EARPIECE) {
			setAudioOutput(1);
		} else if (route == AUDIO_ROUTE_BLUETOOTH) {
			setAudioOutput(2);
		}
	}

	public static class ProxyVideoSink implements VideoSink {
		private VideoSink target;
		private VideoSink background;
		private final ArrayList<VideoSink> extras = new ArrayList<>(1);

		private long nativeInstance;

		@Override
		synchronized public void onFrame(VideoFrame frame) {
			if (target != null) {
				target.onFrame(frame);
			}
			if (background != null) {
				background.onFrame(frame);
			}
			for (int i = 0; i < extras.size(); i++) {
				extras.get(i).onFrame(frame);
			}
		}

		synchronized void addExtra(VideoSink sink) {
			if (!extras.contains(sink)) {
				extras.add(sink);
			}
		}

		synchronized void removeExtra(VideoSink sink) {
			extras.remove(sink);
		}

		synchronized boolean hasExtras() {
			return !extras.isEmpty();
		}

		synchronized public boolean isUnused() {
			return target == null && background == null && extras.isEmpty();
		}

		private static void setParentSink(VideoSink sink, VideoSink parent) {
			if (sink instanceof TextureViewRenderer) {
				((TextureViewRenderer) sink).setParentSink(parent);
			}
		}

		synchronized public void setTarget(VideoSink newTarget) {
			if (target != newTarget) {
				if (target != null) {
					setParentSink(target, null);
				}
				target = newTarget;
				if (target != null) {
					setParentSink(target, this);
				}
			}
		}

		synchronized public void setBackground(VideoSink newBackground) {
			if (background != null) {
				setParentSink(background, null);
			}
			background = newBackground;
			if (background != null) {
				setParentSink(background, this);
			}
		}

		synchronized public void removeTarget(VideoSink target) {
			if (this.target == target) {
				this.target = null;
			}
		}

		synchronized public void removeBackground(VideoSink background) {
			if (this.background == background) {
				this.background = null;
			}
		}

		synchronized public void swap() {
			if (target != null && background != null) {
				target = background;
				background = null;
			}
		}
	}

	private ProxyVideoSink[] localSink = new ProxyVideoSink[2];
	private ProxyVideoSink[] remoteSink = new ProxyVideoSink[2];
	private ProxyVideoSink[] currentBackgroundSink = new ProxyVideoSink[2];
	private String[] currentBackgroundEndpointId = new String[2];

	private HashMap<String, ProxyVideoSink> remoteSinks = new HashMap<>();

	@Nullable
	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}

	@SuppressLint({"MissingPermission", "InlinedApi"})
	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		if (sharedInstance != null || serviceInitialized) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.e("Tried to start the VoIP service when it's already started");
			}
			VoIPPreNotificationService.cancelIncomingCall(intent);
			return START_NOT_STICKY;
		}

		if (!foregroundStarted && VoIPPreNotificationService.requiresForegroundStart(intent)
				&& !startInitialForeground(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)) {
			return rejectStart(intent, startId);
		}

		final int account = intent == null ? -1 : intent.getIntExtra("account", -1);
		if (!UserConfig.isValidAccount(account)) return rejectStart(intent, startId);
		final long userID = intent.getLongExtra("user_id", 0), chatID = intent.getLongExtra("chat_id", 0);
		final boolean incomingPrivate = VoIPPreNotificationService.hasIncomingCallOwner(intent)
				|| !intent.getBooleanExtra("is_outgoing", false) && userID != 0 && chatID == 0
				&& intent.getByteArrayExtra("joinConference") == null;
		VoIPPreNotificationService.IncomingCall incoming = incomingPrivate ? VoIPPreNotificationService.getIncomingCall(intent) : null;
		if (incomingPrivate && incoming == null) return rejectStart(intent, startId);
		if (incoming != null && intent.getBooleanExtra("accept", false)
				&& Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
				&& (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
				|| incoming.call.video && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)) {
			return rejectStart(intent, startId);
		}
		final long ownerId = incoming == null ? UserConfig.getInstance(account).getClientUserId() : incoming.ownerId;
		final long ownerSession = incoming == null
				? app.nimarkogram.messenger.notifications.InAppNotifications.session(account) : incoming.ownerSession;
		if (!app.nimarkogram.messenger.notifications.InAppNotifications.isCurrent(account, ownerId, ownerSession)) return rejectStart(intent, startId);
		final TLGen_User startUser = userID == 0 ? null : MessagesController.getInstance(account).getUser(userID);
		final TLGen_Chat startChat = chatID == 0 ? null : MessagesController.getInstance(account).getChat(chatID);
		if (startUser == null && startChat == null && intent.getByteArrayExtra("joinConference") == null) return rejectStart(intent, startId);
		if (startChat != null && !intent.getBooleanExtra("createGroupCall", false)
				&& MessagesController.getInstance(account).getGroupCall(startChat.id, false) == null) return rejectStart(intent, startId);
		if (incomingPrivate) {
			incoming = VoIPPreNotificationService.consumeIncomingCall(intent, this);
			if (incoming == null) return rejectStart(intent, startId);
		} else if (!VoIPPreNotificationService.admitServiceOwner(this, intent, account, ownerId, ownerSession, null)) {
			return rejectStart(intent, startId);
		}
		currentAccount = account;
		privateCall = incoming == null ? null : incoming.call;
		final boolean promoted = foregroundStarted ? ensureForegroundType() : startInitialForeground(getCurrentForegroundType());
		if (!promoted) {
			VoIPPreNotificationService.abandonServiceOwner(this);
			VoIPPreNotificationService.rejectIncomingCall(incoming);
			return rejectStart(intent, startId);
		}
		synchronized (sync) {
			soundGeneration = ++soundServiceGeneration;
		}
		initializeService();
		if (isCallEnded) return START_NOT_STICKY;
		ClientRelays.prefetchCall(currentAccount);
		classGuid = ConnectionsManager.generateClassGuid();
		OpusDred.prefetch(currentAccount);
		createGroupCall = intent.getBooleanExtra("createGroupCall", false);
		byte[] joinConferenceBytes = intent.getByteArrayExtra("joinConference");
		if (joinConferenceBytes != null) {
			SerializedData buffer = new SerializedData(joinConferenceBytes);
			joinConference = TLGen_InputGroupCall.TLdeserialize(buffer, buffer.readInt32(true), true);
		}
		if (intent.hasExtra("mute_on_start")) {
			muteOnStart = intent.getBooleanExtra("mute_on_start", false);
		}
		byte[]
			joinConferenceCallBytes = intent.getByteArrayExtra("joinConferenceCall");
		if (joinConferenceCallBytes != null) {
			SerializedData buffer = new SerializedData(joinConferenceCallBytes);
			joinConferenceCall = TLGen_GroupCall.TLdeserialize(buffer, buffer.readInt32(true), true);
		}
		inviteUsers = intent.getLongArrayExtra("inviteUsers");
		hasFewPeers = intent.getBooleanExtra("hasFewPeers", false);
		isRtmpStream = intent.getBooleanExtra("isRtmpStream", false);
		joinHash = intent.getStringExtra("hash");
		long peerChannelId = intent.getLongExtra("peerChannelId", 0);
		long peerChatId = intent.getLongExtra("peerChatId", 0);
		long peerUserId = intent.getLongExtra("peerUserId", 0);
		if (peerChatId != 0) {
			groupCallPeer = new TLGen_InputPeer_inputPeerChat();
			groupCallPeer.chat_id = peerChatId;
			groupCallPeer.access_hash = intent.getLongExtra("peerAccessHash", 0);
		} else if (peerChannelId != 0) {
			groupCallPeer = new TLGen_InputPeer_inputPeerChannel();
			groupCallPeer.channel_id = peerChannelId;
			groupCallPeer.access_hash = intent.getLongExtra("peerAccessHash", 0);
		} else if (peerUserId != 0) {
			groupCallPeer = new TLGen_InputPeer_inputPeerUser();
			groupCallPeer.user_id = peerUserId;
			groupCallPeer.access_hash = intent.getLongExtra("peerAccessHash", 0);
		}
		scheduleDate = intent.getIntExtra("scheduleDate", 0);

		isOutgoing = intent.getBooleanExtra("is_outgoing", false);
		videoCall = intent.getBooleanExtra("video_call", false);
		isVideoAvailable = intent.getBooleanExtra("can_video_call", false);
		notificationsDisabled = intent.getBooleanExtra("notifications_disabled", false);
		instantAccept = intent.getBooleanExtra("accept", false);
		final boolean openFragment = intent.getBooleanExtra("openFragment", false);
		if (userID != 0) {
			user = startUser;
		}
		if (chatID != 0) {
			chat = startChat;
			if (ChatObject.isChannel(chat)) {
				MessagesController.getInstance(currentAccount).startShortPoll(chat, classGuid, false);
			}
		}
		loadResources();
		for (int a = 0; a < localSink.length; a++) {
			localSink[a] = new ProxyVideoSink();
			remoteSink[a] = new ProxyVideoSink();
		}
		try {
			AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
			isHeadsetPlugged = am.isWiredHeadsetOn();
		} catch (Exception e) {
			FileLog.e(e);
		}

		if (videoCall) {
			if (Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
				replaceCaptureDevice(CAPTURE_DEVICE_CAMERA, localSink[CAPTURE_DEVICE_CAMERA], isFrontFaceCamera ? 1 : 0);
				if (chatID != 0) {
					videoState[CAPTURE_DEVICE_CAMERA] = Instance.VIDEO_STATE_PAUSED;
				} else {
					videoState[CAPTURE_DEVICE_CAMERA] = Instance.VIDEO_STATE_ACTIVE;
				}
			} else {
				videoState[CAPTURE_DEVICE_CAMERA] = Instance.VIDEO_STATE_PAUSED;
			}
			if (!isBtHeadsetConnected && !isHeadsetPlugged) {
				setAudioOutput(0);
			}
		}

		synchronized (sync) {
			sharedInstance = this;
			FileLog.e("(4) set sharedInstance = this");
			if (setModeRunnable != null) {
				Utilities.globalQueue.cancelRunnable(setModeRunnable);
				setModeRunnable = null;
			}
		}
		VoIPGroupNotification.hide(this);

		if (joinConference != null) {
			final boolean mic = MessagesController.getGlobalMainSettings().getBoolean("callmiconstart", true);
			if (!mic) {
				micMute = true;
			} else {
				if (!PermissionRequest.hasPermission(Manifest.permission.RECORD_AUDIO)) {
					micMute = true;
					final Intent permissionOwner = VoIPPreNotificationService.bindOwner(new Intent(), this);
					PermissionRequest.requestPermission(Manifest.permission.RECORD_AUDIO, granted -> {
						if (!granted || !VoIPPreNotificationService.isCurrentServiceAction(this, permissionOwner)) return;
						setMicMute(false, false, true);
					});
				}
			}
			startConferenceGroupCall(false, 0, null, false);
			if (!isBtHeadsetConnected && !isHeadsetPlugged) {
				setAudioOutput(0);
			}
		} else if (isOutgoing) {
			if (user != null) {
				dispatchStateChanged(STATE_REQUESTING);
				if (USE_CONNECTION_SERVICE) {
					TelecomManager tm = (TelecomManager) getSystemService(TELECOM_SERVICE);
					Bundle extras = new Bundle();
					Bundle myExtras = new Bundle();
					extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, addAccountToTelecomManager());
					myExtras.putInt("call_type", 1);
					extras.putBundle(TelecomManager.EXTRA_OUTGOING_CALL_EXTRAS, myExtras);
					ContactsController.getInstance(currentAccount).createOrUpdateConnectionServiceContact(user.id, user.first_name, user.last_name);
					tm.placeCall(Uri.fromParts("tel", "+99084" + user.id, null), extras);
				} else {
					delayedStartOutgoingCall = () -> {
						delayedStartOutgoingCall = null;
						startOutgoingCall();
					};
					AndroidUtilities.runOnUIThread(delayedStartOutgoingCall, 2000);
				}
			} else {
				micMute = true;
				startGroupCall(0, null, false);
				if (!isBtHeadsetConnected && !isHeadsetPlugged) {
					setAudioOutput(0);
				}
			}
			if (intent.getBooleanExtra("start_incall_activity", false)) {
				Intent intent1 = VoIPPreNotificationService.bindOwner(new Intent(this, LaunchActivity.class).setAction(user != null ? "voip" : "voip_chat").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), this);
				if (intent1 != null) startActivity(intent1);
			}
		} else {
			NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.closeInCallActivity);
			videoCall = privateCall != null && privateCall.video;
			if (videoCall) {
				isVideoAvailable = true;
			}
			if (videoCall && !isBtHeadsetConnected && !isHeadsetPlugged) {
				setAudioOutput(0);
			}
			if (instantAccept) {
				instantAccept = false;
				acceptIncomingCall();
			} else if (USE_CONNECTION_SERVICE) {
				acknowledgeCall(false);
				showNotification();
			} else {
				acknowledgeCall(true);
			}

			if (openFragment) {
				Activity activity = AndroidUtilities.findActivity(this);
				if (activity == null) activity = LaunchActivity.instance;
				if (activity == null) activity = AndroidUtilities.findActivity(ApplicationLoader.applicationContext);
				if (activity != null) {
					VoIPFragment.show(activity, currentAccount);
				}
			}
		}
		initializeAccountRelatedThings();
		AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.voipServiceCreated));
		return START_NOT_STICKY;
	}

	private int rejectStart(Intent intent, int startId) {
		VoIPPreNotificationService.cancelIncomingCall(intent);
		if (!serviceInitialized && sharedInstance == null) {
			if (stopSelfResult(startId) && foregroundStarted) {
				stopForeground(true);
				foregroundStarted = false;
			}
		}
		return START_NOT_STICKY;
	}

	public static boolean hasRtmpStream() {
		return getSharedInstance() != null && getSharedInstance().groupCall != null && getSharedInstance().groupCall.call.rtmp_stream;
	}

    public static VoIPServiceState getSharedState() {
        if (sharedInstance != null) {
            return sharedInstance;
        }
		if (VoIPGroupNotification.currentState != null) {
			return VoIPGroupNotification.currentState;
		}
        if (Build.VERSION.SDK_INT >= 33) {
			return VoIPPreNotificationService.getState();
        }
        return null;
    }

	public static VoIPService getSharedInstance() {
		return sharedInstance;
	}

	public TLGen_User getUser() {
		return user;
	}

	public TLGen_Chat getChat() {
		return chat;
	}

	public void setNoiseSupressionEnabled(boolean enabled) {
		if (tgVoip[CAPTURE_DEVICE_CAMERA] == null) {
			return;
		}
		tgVoip[CAPTURE_DEVICE_CAMERA].setNoiseSuppressionEnabled(enabled);
	}

	public void setGroupCallHash(String hash) {
		if (!currentGroupModeStreaming || TextUtils.isEmpty(hash) || hash.equals(joinHash)) {
			return;
		}
		joinHash = hash;
		createGroupInstance(CAPTURE_DEVICE_CAMERA, false, true);
	}

	public long getCallerId() {
		if (user != null) {
			return user.id;
		} else if (chat != null) {
			return -chat.id;
		} else {
			return 0;
		}
	}

	public void hangUp(int discard, Runnable onDone) {
		declineIncomingCall(currentState == STATE_RINGING || (currentState == STATE_WAITING && isOutgoing) ? DISCARD_REASON_MISSED : DISCARD_REASON_HANGUP, onDone);
		if (groupCall != null) {
			if (discard == 2) {
				return;
			}
			if (discard == 1) {
				if (chat != null) {
					TLGen_ChatFull chatFull = MessagesController.getInstance(currentAccount).getChatFull(chat.id);
					if (chatFull != null) {
						chatFull.flags &= ~2097152;
						chatFull.call = null;
						NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.groupCallUpdated, chat.id, groupCall.call.id, false);
					}
				}
				final TLMethod_phone_discardGroupCall req = new TLMethod_phone_discardGroupCall();
				req.call = groupCall.getInputGroupCall();
				ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
					if (response instanceof TLGen_Updates_updates) {
						TLGen_Updates_updates updates = (TLGen_Updates_updates) response;
						MessagesController.getInstance(currentAccount).processUpdates(updates, false);
					}
				});
			} else {
				final TLMethod_phone_leaveGroupCall req = new TLMethod_phone_leaveGroupCall();
				req.call = groupCall.getInputGroupCall();
				req.source = mySource[CAPTURE_DEVICE_CAMERA];
				ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
					if (response instanceof TLGen_Updates_updates) {
						TLGen_Updates_updates updates = (TLGen_Updates_updates) response;
						MessagesController.getInstance(currentAccount).processUpdates(updates, false);
					}
				});
			}
		}
	}

	private void startOutgoingCall() {
		if (USE_CONNECTION_SERVICE && systemCallConnection != null) {
			systemCallConnection.setDialing();
		}
		configureDeviceForCall();
		showNotification();
		startConnectingSound();
		dispatchStateChanged(STATE_REQUESTING);
		AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.didStartedCall));
		final byte[] salt = new byte[256];
		Utilities.random.nextBytes(salt);

		TLMethod_messages_getDhConfig req = new TLMethod_messages_getDhConfig();
		req.random_length = 256;
		final MessagesStorage messagesStorage = MessagesStorage.getInstance(currentAccount);
		req.version = messagesStorage.getLastSecretVersion();
		callReqId = ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
			callReqId = 0;
			if (endCallAfterRequest) {
				callEnded();
				return;
			}
			if (error == null) {
				TLGen_messages_DhConfig res = (TLGen_messages_DhConfig) response;
				if (response instanceof TLGen_messages_DhConfig_dhConfig) {
					if (!Utilities.isGoodPrime(res.p, res.g)) {
						callFailed();
						return;
					}
					messagesStorage.setSecretPBytes(res.p);
					messagesStorage.setSecretG(res.g);
					messagesStorage.setLastSecretVersion(res.version);
					messagesStorage.saveSecretParams(messagesStorage.getLastSecretVersion(), messagesStorage.getSecretG(), messagesStorage.getSecretPBytes());
				}
				final byte[] salt1 = new byte[256];
				for (int a = 0; a < 256; a++) {
					salt1[a] = (byte) ((byte) (Utilities.random.nextDouble() * 256) ^ res.random[a]);
				}

				BigInteger i_g_a = BigInteger.valueOf(messagesStorage.getSecretG());
				i_g_a = i_g_a.modPow(new BigInteger(1, salt1), new BigInteger(1, messagesStorage.getSecretPBytes()));
				byte[] g_a = i_g_a.toByteArray();
				if (g_a.length > 256) {
					byte[] correctedAuth = new byte[256];
					System.arraycopy(g_a, 1, correctedAuth, 0, 256);
					g_a = correctedAuth;
				}

				TLMethod_phone_requestCall reqCall = new TLMethod_phone_requestCall();
				reqCall.user_id = MessagesController.getInstance(currentAccount).getInputUser(user);
				reqCall.protocol = new TLGen_PhoneCallProtocol_phoneCallProtocol();
				reqCall.video = videoCall;
				reqCall.protocol.udp_p2p = true;
				reqCall.protocol.udp_reflector = true;
				reqCall.protocol.min_layer = CALL_MIN_LAYER;
				reqCall.protocol.max_layer = Instance.getConnectionMaxLayer();
				Collections.addAll(reqCall.protocol.library_versions, NativeInstance.getAllVersions());
				VoIPService.this.g_a = g_a;
				reqCall.g_a_hash = Utilities.computeSHA256(g_a, 0, g_a.length);
				reqCall.random_id = Utilities.random.nextInt();

				ConnectionsManager.getInstance(currentAccount).sendRequest(reqCall, (response12, error12) -> AndroidUtilities.runOnUIThread(() -> {
					if (error12 == null) {
						privateCall = ((TLGen_phone_PhoneCall) response12).phone_call;
						a_or_b = salt1;
						dispatchStateChanged(STATE_WAITING);
						if (endCallAfterRequest) {
							hangUp();
							return;
						}
						if (pendingUpdates.size() > 0 && privateCall != null) {
							for (TLGen_PhoneCall call : pendingUpdates) {
								onCallUpdated(call);
							}
							pendingUpdates.clear();
						}
						timeoutRunnable = () -> {
							timeoutRunnable = null;
							TLMethod_phone_discardCall req1 = new TLMethod_phone_discardCall();
							req1.peer = new TLGen_InputPhoneCall();
							req1.peer.access_hash = privateCall.access_hash;
							req1.peer.id = privateCall.id;
							req1.reason = new TLGen_PhoneCallDiscardReason_phoneCallDiscardReasonMissed();
							FileLog.e("discardCall " + req1.reason);
							ConnectionsManager.getInstance(currentAccount).sendRequest(req1, (response1, error1) -> {
								if (BuildVars.LOGS_ENABLED) {
									if (error1 != null) {
										FileLog.e("error on phone.discardCall: " + error1);
									} else {
										FileLog.d("phone.discardCall " + response1);
									}
								}
								AndroidUtilities.runOnUIThread(VoIPService.this::callFailed);
							}, ConnectionsManager.RequestFlagFailOnServerErrorsExceptFloodWait);
						};
						AndroidUtilities.runOnUIThread(timeoutRunnable, MessagesController.getInstance(currentAccount).callReceiveTimeout);
					} else {
						if (error12.code == 400 && "PARTICIPANT_VERSION_OUTDATED".equals(error12.text)) {
							callFailed(Instance.ERROR_PEER_OUTDATED);
						} else if (error12.code == 403) {
							callFailed(Instance.ERROR_PRIVACY);
						} else if (error12.code == 406) {
							callFailed(Instance.ERROR_LOCALIZED);
						} else {
							if (BuildVars.LOGS_ENABLED) {
								FileLog.e("Error on phone.requestCall: " + error12);
							}
							callFailed();
						}
					}
				}), ConnectionsManager.RequestFlagFailOnServerErrorsExceptFloodWait);
			} else {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.e("Error on getDhConfig " + error);
				}
				callFailed();
			}
		}, ConnectionsManager.RequestFlagFailOnServerErrorsExceptFloodWait);
	}

	private void acknowledgeCall(final boolean startRinging) {
		if (privateCall == null) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.w("Call is null, wtf");
			}
			stopSelf();
			return;
		}
		if (privateCall instanceof TLGen_PhoneCall_phoneCallDiscarded) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.w("Call " + privateCall.id + " was discarded before the service started, stopping");
			}
			stopSelf();
			return;
		}
		if (Build.VERSION.SDK_INT >= 19 && XiaomiUtilities.isMIUI() && !XiaomiUtilities.isCustomPermissionGranted(XiaomiUtilities.OP_SHOW_WHEN_LOCKED)) {
			if (((KeyguardManager) getSystemService(KEYGUARD_SERVICE)).inKeyguardRestrictedInputMode()) {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.e("MIUI: no permission to show when locked but the screen is locked. ¯\\_(ツ)_/¯");
				}
				stopSelf();
				return;
			}
		}
		final Intent owner = VoIPPreNotificationService.bindOwner(new Intent(), this);
		if (!VoIPPreNotificationService.isCurrentServiceAction(this, owner)) return;
		TLMethod_phone_receivedCall req = new TLMethod_phone_receivedCall();
		req.peer = new TLGen_InputPhoneCall();
		req.peer.id = privateCall.id;
		req.peer.access_hash = privateCall.access_hash;
		ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
			if (currentState != 0 || !VoIPPreNotificationService.isCurrentServiceAction(this, owner)) {
				return;
			}
			if (BuildVars.LOGS_ENABLED) {
				FileLog.w("receivedCall response = " + response);
			}
			if (error != null) {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.e("error on receivedCall: " + error);
				}
				stopSelf();
			} else {
				if (USE_CONNECTION_SERVICE) {
					ContactsController.getInstance(currentAccount).createOrUpdateConnectionServiceContact(user.id, user.first_name, user.last_name);
					TelecomManager tm = (TelecomManager) getSystemService(TELECOM_SERVICE);
					Bundle extras = new Bundle();
					extras.putInt("call_type", 1);
					tm.addNewIncomingCall(addAccountToTelecomManager(), extras);
				}
				if (startRinging) {
					startRinging();
				}
			}
		}), ConnectionsManager.RequestFlagFailOnServerErrorsExceptFloodWait);
	}

	private boolean isRinging() {
		return currentState == STATE_WAITING_INCOMING;
	}

	public boolean isJoined() {
		return currentState != STATE_WAIT_INIT && currentState != STATE_CREATING;
	}

	private void releaseCaptureDevice(int index) {
		long capturer = captureDevice[index];
		captureDevice[index] = 0;
		if (capturer != 0) {
			NativeInstance.destroyVideoCapturer(capturer);
		}
	}

	private void replaceCaptureDevice(int index, VideoSink sink, int type) {
		releaseCaptureDevice(index);
		captureDevice[index] = VideoCapturerDevice.createWithServiceOwner(this, sink, type);
	}

	public void requestVideoCall(boolean screencast) {
		if (tgVoip[CAPTURE_DEVICE_CAMERA] == null) {
			return;
		}
		if (!screencast && captureDevice[CAPTURE_DEVICE_CAMERA] != 0) {
			tgVoip[CAPTURE_DEVICE_CAMERA].setupOutgoingVideoCreated(captureDevice[CAPTURE_DEVICE_CAMERA]);
		} else {
			VideoCapturerDevice.setupWithServiceOwner(this, tgVoip[CAPTURE_DEVICE_CAMERA], localSink[CAPTURE_DEVICE_CAMERA],
					screencast ? 2 : (isFrontFaceCamera ? 1 : 0));
		}
		isPrivateScreencast = screencast;
	}

	public void switchCamera() {
		if (tgVoip[CAPTURE_DEVICE_CAMERA] == null || !tgVoip[CAPTURE_DEVICE_CAMERA].hasVideoCapturer() || switchingCamera) {
			if (captureDevice[CAPTURE_DEVICE_CAMERA] != 0 && !switchingCamera) {
				NativeInstance.switchCameraCapturer(captureDevice[CAPTURE_DEVICE_CAMERA], !isFrontFaceCamera);
			}
			return;
		}
		switchingCamera = true;
		tgVoip[CAPTURE_DEVICE_CAMERA].switchCamera(!isFrontFaceCamera);
	}

	public boolean isSwitchingCamera() {
		return switchingCamera;
	}

	public void createCaptureDevice(boolean screencast) {
		if (screencast) {
			gotMediaProjection = true;
			if (!ensureForegroundType()) {
				gotMediaProjection = false;
				return;
			}
		}

		int index = screencast ? CAPTURE_DEVICE_SCREEN : CAPTURE_DEVICE_CAMERA;
		int deviceType;
		if (screencast) {
			deviceType = 2;
		} else {
			deviceType = isFrontFaceCamera ? 1 : 0;
		}
		if (groupCall == null) {
			if (!isPrivateScreencast && screencast) {
				setVideoState(false, Instance.VIDEO_STATE_INACTIVE);
			}
			isPrivateScreencast = screencast;
			if (tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
				tgVoip[CAPTURE_DEVICE_CAMERA].clearVideoCapturer();
			}
			releaseCaptureDevice(CAPTURE_DEVICE_CAMERA);
		}
		if (index == CAPTURE_DEVICE_SCREEN) {
			if (groupCall != null) {
				if (captureDevice[index] != 0) {
					return;
				}
				replaceCaptureDevice(index, localSink[index], deviceType);
				createGroupInstance(CAPTURE_DEVICE_SCREEN, false, true);
				setVideoState(true, Instance.VIDEO_STATE_ACTIVE);
				AccountInstance.getInstance(currentAccount).getNotificationCenter().postNotificationName(NotificationCenter.groupCallScreencastStateChanged);
			} else {
				requestVideoCall(true);
				setVideoState(true, Instance.VIDEO_STATE_ACTIVE);
				if (VoIPFragment.getInstance() != null) {
					VoIPFragment.getInstance().onScreenCastStart();
				}
			}
		} else {
			if (captureDevice[index] != 0 || tgVoip[index] == null) {
				if (tgVoip[index] != null && captureDevice[index] != 0) {
					tgVoip[index].activateVideoCapturer(captureDevice[index]);
				}
				if (captureDevice[index] != 0) {
					return;
				}
			}
			replaceCaptureDevice(index, localSink[index], deviceType);
		}
	}

	public void setupCaptureDevice(boolean screencast, boolean micEnabled) {
		if (!screencast) {
			int index = screencast ? CAPTURE_DEVICE_SCREEN : CAPTURE_DEVICE_CAMERA;
			if (captureDevice[index] == 0 || tgVoip[index] == null) {
				checkIsNear();
				return;
			}
			tgVoip[index].setupOutgoingVideoCreated(captureDevice[index]);
			videoState[index] = Instance.VIDEO_STATE_ACTIVE;
		}
		if (micMute == micEnabled) {
			setMicMute(!micEnabled, false, false);
			micSwitching = true;
		}
		if (groupCall != null) {
			editCallMember(UserConfig.getInstance(currentAccount).getCurrentUser(), !micEnabled, videoState[CAPTURE_DEVICE_CAMERA] != Instance.VIDEO_STATE_ACTIVE, null, null, () -> micSwitching = false);
		}
		checkIsNear();
	}

	public void clearCamera() {
		if (tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
			tgVoip[CAPTURE_DEVICE_CAMERA].clearVideoCapturer();
		}
		releaseCaptureDevice(CAPTURE_DEVICE_CAMERA);
	}

	public void setVideoState(boolean screencast, int state) {
		int index = screencast ? CAPTURE_DEVICE_SCREEN : CAPTURE_DEVICE_CAMERA;
		int trueIndex = groupCall != null ? index : CAPTURE_DEVICE_CAMERA;
		if (tgVoip[trueIndex] == null) {
			if (captureDevice[index] != 0) {
				videoState[trueIndex] = state;
				NativeInstance.setVideoStateCapturer(captureDevice[index], videoState[trueIndex]);
			} else if (state == Instance.VIDEO_STATE_ACTIVE && currentState != STATE_BUSY && currentState != STATE_ENDED) {
				replaceCaptureDevice(index, localSink[trueIndex], screencast ? 2 : isFrontFaceCamera ? 1 : 0);
				videoState[trueIndex] = Instance.VIDEO_STATE_ACTIVE;
			}
			checkIsNear();
			return;
		}
		videoState[trueIndex] = state;
		tgVoip[trueIndex].setVideoState(videoState[trueIndex]);
		if (captureDevice[index] != 0) {
			NativeInstance.setVideoStateCapturer(captureDevice[index], videoState[trueIndex]);
		}
		if (!screencast && groupCall != null) {
			editCallMember(UserConfig.getInstance(currentAccount).getCurrentUser(), null, videoState[CAPTURE_DEVICE_CAMERA] != Instance.VIDEO_STATE_ACTIVE, null, null, null);
		}
		checkIsNear();
	}

	public void stopScreenCapture() {
		nmPresentationJoinGeneration.incrementAndGet();
		if (groupCall == null || videoState[CAPTURE_DEVICE_SCREEN] != Instance.VIDEO_STATE_ACTIVE) {
			return;
		}
		TLMethod_phone_leaveGroupCallPresentation req = new TLMethod_phone_leaveGroupCallPresentation();
		req.call = groupCall.getInputGroupCall();
		ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
			if (response != null) {
				TLGen_Updates updates = (TLGen_Updates) response;
				MessagesController.getInstance(currentAccount).processUpdates(updates, false);
			}
		});
		NativeInstance instance = tgVoip[CAPTURE_DEVICE_SCREEN];
		if (instance != null) {
			Utilities.globalQueue.postRunnable(instance::stopGroup);
		}
		mySource[CAPTURE_DEVICE_SCREEN] = 0;
		tgVoip[CAPTURE_DEVICE_SCREEN] = null;
		releaseCaptureDevice(CAPTURE_DEVICE_SCREEN);
		videoState[CAPTURE_DEVICE_SCREEN] = Instance.VIDEO_STATE_INACTIVE;
		checkIsNear();
		AccountInstance.getInstance(currentAccount).getNotificationCenter().postNotificationName(NotificationCenter.groupCallScreencastStateChanged);
	}

	public int getVideoState(boolean screencast) {
		return videoState[screencast ? CAPTURE_DEVICE_SCREEN : CAPTURE_DEVICE_CAMERA];
	}

	private int getStreamDatacenterId() {
		final ChatObject.Call call = groupCall;
		if (call != null && call.call != null && (call.call.flags & 16) != 0 && call.call.stream_dc_id != 0) {
			return call.call.stream_dc_id;
		}
		return Integer.MAX_VALUE;
	}

	public void setSinks(VideoSink local, VideoSink remote) {
		setSinks(local, false, remote);
	}

	public void setSinks(VideoSink local, boolean screencast, VideoSink remote) {
		ProxyVideoSink localSink = this.localSink[screencast ? CAPTURE_DEVICE_SCREEN : CAPTURE_DEVICE_CAMERA];
		ProxyVideoSink remoteSink = this.remoteSink[screencast ? CAPTURE_DEVICE_SCREEN : CAPTURE_DEVICE_CAMERA];
		if (localSink != null) {
			localSink.setTarget(local);
		}
		if (remoteSink != null) {
			remoteSink.setTarget(remote);
		}
	}

	public void setLocalSink(VideoSink local, boolean screencast) {
		if (screencast) {
		} else {
			localSink[CAPTURE_DEVICE_CAMERA].setTarget(local);
		}
	}

	public void setRemoteSink(VideoSink remote, boolean screencast) {
		remoteSink[screencast ? CAPTURE_DEVICE_SCREEN : CAPTURE_DEVICE_CAMERA].setTarget(remote);
	}

	public ProxyVideoSink addRemoteSink(TLGen_GroupCallParticipant participant, boolean screencast, VideoSink remote, VideoSink background) {
		if (tgVoip[CAPTURE_DEVICE_CAMERA] == null && !isRtmpStreamCall()) {
			return null;
		}
		String endpointId = screencast ? participant.presentationEndpoint : participant.videoEndpoint;
		if (endpointId == null) {
			return null;
		}
		ProxyVideoSink sink = remoteSinks.get(endpointId);
		if (sink != null && sink.target == remote) {
			return sink;
		}
		if (sink != null && sink.hasExtras()) {
			sink.setTarget(remote);
			if (background != null) {
				sink.setBackground(background);
			}
			return sink;
		}
		if (sink == null) {
			sink = proxyVideoSinkLruCache.remove(endpointId);
		}
		if (sink == null) {
			sink = new ProxyVideoSink();
		}
		if (remote != null) {
			sink.setTarget(remote);
		}
		if (background != null) {
			sink.setBackground(background);
		}
		remoteSinks.put(endpointId, sink);
		sink.nativeInstance = addIncomingVideoOutput(endpointId, screencast ? participant.presentation : participant.video, sink, DialogObject.getPeerDialogId(participant.peer));
		return sink;
	}

	private NativeInstance.SsrcGroup[] createSsrcGroups(TLGen_GroupCallParticipantVideo video) {
		if (video.source_groups.isEmpty()) {
			return null;
		}
		NativeInstance.SsrcGroup[] result = new NativeInstance.SsrcGroup[video.source_groups.size()];
		for (int a = 0; a < result.length; a++) {
			result[a] = new NativeInstance.SsrcGroup();
			TLGen_GroupCallParticipantVideoSourceGroup group = video.source_groups.get(a);
			result[a].semantics = group.semantics;
			result[a].ssrcs = new int[group.sources.size()];
			for (int b = 0; b < result[a].ssrcs.length; b++) {
				result[a].ssrcs[b] = group.sources.get(b);
			}
		}
		return result;
	}

	public void requestFullScreen(TLGen_GroupCallParticipant participant, boolean full, boolean screencast) {
		String endpointId = screencast ? participant.presentationEndpoint : participant.videoEndpoint;
		if (endpointId == null) {
			return;
		}
		if ("unified".equals(endpointId) && isRtmpStreamCall()) {
			return;
		}
		broadcastVideoCeilings.put(endpointId, full ? QUALITY_FULL : QUALITY_MEDIUM);
		updateBroadcastVideoRequests();
		if (full) {
			tgVoip[CAPTURE_DEVICE_CAMERA].setVideoEndpointQuality(endpointId, QUALITY_FULL);
		} else {
			tgVoip[CAPTURE_DEVICE_CAMERA].setVideoEndpointQuality(endpointId, QUALITY_MEDIUM);
		}
	}

	public void removeRemoteSink(TLGen_GroupCallParticipant participant, boolean presentation) {
		final String endpointId = presentation ? participant.presentationEndpoint : participant.videoEndpoint;
		final ProxyVideoSink sink = remoteSinks.get(endpointId);
		if (sink == null) {
			return;
		}
		if (sink.hasExtras()) {
			sink.setTarget(null);
			sink.setBackground(null);
			return;
		}
		remoteSinks.remove(endpointId);
		removeIncomingVideoOutput(sink);
	}

	public boolean addExtraRemoteSink(TLGen_GroupCallParticipant participant, boolean presentation, VideoSink sink) {
		final String endpointId = presentation ? participant.presentationEndpoint : participant.videoEndpoint;
		if (endpointId == null || tgVoip[CAPTURE_DEVICE_CAMERA] == null && !isRtmpStreamCall()) {
			return false;
		}
		ProxyVideoSink proxy = remoteSinks.get(endpointId);
		if (proxy == null) {
			proxy = addRemoteSink(participant, presentation, null, null);
		}
		if (proxy == null) {
			return false;
		}
		proxy.addExtra(sink);
		return true;
	}

	public void addExtraLocalSink(VideoSink sink) {
		final ProxyVideoSink proxy = localSink[CAPTURE_DEVICE_CAMERA];
		if (proxy != null) {
			proxy.addExtra(sink);
		}
	}

	public void removeExtraLocalSink(VideoSink sink) {
		final ProxyVideoSink proxy = localSink[CAPTURE_DEVICE_CAMERA];
		if (proxy != null) {
			proxy.removeExtra(sink);
		}
	}

	public void removeExtraRemoteSink(TLGen_GroupCallParticipant participant, boolean presentation, VideoSink sink) {
		final String endpointId = presentation ? participant.presentationEndpoint : participant.videoEndpoint;
		final ProxyVideoSink proxy = remoteSinks.get(endpointId);
		if (proxy == null) {
			return;
		}
		proxy.removeExtra(sink);
		if (proxy.isUnused()) {
			remoteSinks.remove(endpointId);
			removeIncomingVideoOutput(proxy);
		}
	}

	public boolean isFullscreen(TLGen_GroupCallParticipant participant, boolean screencast) {
		return currentBackgroundSink[screencast ? CAPTURE_DEVICE_SCREEN : CAPTURE_DEVICE_CAMERA] != null && TextUtils.equals(currentBackgroundEndpointId[screencast ? CAPTURE_DEVICE_SCREEN : CAPTURE_DEVICE_CAMERA], screencast ? participant.presentationEndpoint : participant.videoEndpoint);
	}

	public void setBackgroundSinks(VideoSink local, VideoSink remote) {
		localSink[CAPTURE_DEVICE_CAMERA].setBackground(local);
		remoteSink[CAPTURE_DEVICE_CAMERA].setBackground(remote);
	}

	public void swapSinks() {
		localSink[CAPTURE_DEVICE_CAMERA].swap();
		remoteSink[CAPTURE_DEVICE_CAMERA].swap();
	}

	public boolean isHangingUp() {
		return currentState == STATE_HANGING_UP;
	}

	public void onSignalingData(TLGen_Update_updatePhoneCallSignalingData data) {
		if (data == null || data.data == null) return;
		synchronized (signalingLock) {
			if (signalingClosed || sharedInstance != this) return;
			if (signalingTarget != null) {
				if (signalingTargetCallId == data.phone_call_id) {
					signalingTarget.onSignalingDataReceive(data.data);
				}
				return;
			}
			if (pendingSignalingData.size() >= NM_MAX_PENDING_SIGNALING_PACKETS
					|| data.data.length > NM_MAX_PENDING_SIGNALING_BYTES - pendingSignalingBytes) {
				final long callId = data.phone_call_id;
				AndroidUtilities.runOnUIThread(() -> {
					if (sharedInstance == this && !isCallEnded && groupCall == null && getCallID() == callId) callFailed();
				});
				return;
			}
			TLGen_Update_updatePhoneCallSignalingData copy = new TLGen_Update_updatePhoneCallSignalingData();
			copy.phone_call_id = data.phone_call_id;
			copy.data = Arrays.copyOf(data.data, data.data.length);
			pendingSignalingData.add(copy);
			pendingSignalingBytes += copy.data.length;
		}
	}

	private void attachSignalingTarget(NativeInstance instance, long callId) {
		synchronized (signalingLock) {
			if (signalingClosed || sharedInstance != this || instance == null) return;
			signalingTarget = instance;
			signalingTargetCallId = callId;
			int delivered = 0;
			for (int a = 0, size = pendingSignalingData.size(); a < size; a++) {
				TLGen_Update_updatePhoneCallSignalingData data = pendingSignalingData.get(a);
				if (data.phone_call_id == callId) {
					instance.onSignalingDataReceive(data.data);
					delivered++;
				}
			}
			if (BuildVars.LOGS_ENABLED && !pendingSignalingData.isEmpty()) {
				FileLog.d("delivered " + delivered + " of " + pendingSignalingData.size() + " signaling packets received before the call instance existed");
			}
			pendingSignalingData.clear();
			pendingSignalingBytes = 0;
		}
	}

	private void detachSignalingTarget() {
		synchronized (signalingLock) {
			signalingClosed = true;
			signalingTarget = null;
			signalingTargetCallId = 0;
			pendingSignalingData.clear();
			pendingSignalingBytes = 0;
		}
	}

	public long getSelfId() {
		if (groupCallPeer == null) {
			return UserConfig.getInstance(currentAccount).clientUserId;
		}
		if (groupCallPeer instanceof TLGen_InputPeer_inputPeerUser) {
			return groupCallPeer.user_id;
		} else if (groupCallPeer instanceof TLGen_InputPeer_inputPeerChannel) {
			return -groupCallPeer.channel_id;
		} else {
			return -groupCallPeer.chat_id;
		}
	}

	public void onGroupCallParticipantsUpdate(TLGen_Update_updateGroupCallParticipants update) {
		if (groupCall == null || groupCall.call.id != update.call.id) {
			return;
		}
		groupCall.shadyLeftParticipants.clear();
		groupCall.shadyJoinParticipants.clear();
		if (conference != null) {
			groupCall.processParticipantsUpdate(update, false);
			conference.updateParticipants(groupCall.sortedParticipants, true);
			for (int a = 0; a < stateListeners.size(); a++) {
				StateListener l = stateListeners.get(a);
				l.onStateChanged(getCallState());
			}
			groupCall.shadyLeftParticipants.addAll(conference.getShadyLeftParticipants(groupCall.sortedParticipants));
			groupCall.shadyJoinParticipants.addAll(conference.getShadyJoiningParticipants(groupCall.sortedParticipants));
			NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.groupCallUpdated, 0L, groupCall.call.id, false);
		}
		final long selfId = getSelfId();
		for (int a = 0, N = update.participants.size(); a < N; a++) {
			TLGen_GroupCallParticipant participant = update.participants.get(a);
			if (participant.left) {
				if (participant.source != 0) {
					if (participant.source == mySource[CAPTURE_DEVICE_CAMERA]) {
						int selfCount = 0;
						for (int b = 0; b < N; b++) {
							TLGen_GroupCallParticipant p = update.participants.get(b);
							if (p.self || p.source == mySource[CAPTURE_DEVICE_CAMERA]) {
								selfCount++;
							}
						}
						if (selfCount > 1) {
							hangUp(2);
							return;
						}
					}
				}
			} else if (MessageObject.getPeerId(participant.peer) == selfId) {
				if (participant.source != mySource[CAPTURE_DEVICE_CAMERA] && mySource[CAPTURE_DEVICE_CAMERA] != 0 && participant.source != 0) {
					if (BuildVars.LOGS_ENABLED) {
						FileLog.d("source mismatch my = " + mySource[CAPTURE_DEVICE_CAMERA] + " psrc = " + participant.source);
					}
					hangUp(2);
					return;
				} else if (ChatObject.isChannel(chat) && currentGroupModeStreaming && participant.can_self_unmute) {
					switchingStream = true;
					createGroupInstance(CAPTURE_DEVICE_CAMERA, false, true);
				}
				if (participant.muted) {
					setMicMute(true, false, false);
				}
			}
		}
	}

	private TLGen_GroupCall lastGroupCallUpdate;
	public void onGroupCallUpdated(TLGen_GroupCall call) {
		if (isCallEnded || sharedInstance != this) return;
		if (groupCall == null || groupCall.call.id != call.id) {
			lastGroupCallUpdate = call;
			return;
		}
		if (groupCall.call instanceof TLGen_GroupCall_groupCallDiscarded) {
			hangUp(2);
			return;
		}
		final NmPreparedGroupParamsBatch paramsBatch = nmCameraParamsBatch;
		final TLGen_DataJSON params = paramsBatch != null ? paramsBatch.lastParams() : null;
		boolean newModeStreaming = false;
		if (params != null) {
			try {
				JSONObject object = new JSONObject(params.data);
				newModeStreaming = object.optBoolean("stream");
			} catch (Exception e) {
				FileLog.e(e);
			}
		}
		if (conference != null) {
			groupCall.processGroupCallUpdate(call);
		}

		if ((currentState == STATE_WAIT_INIT || newModeStreaming != currentGroupModeStreaming) && params != null) {
			final boolean engineless = tgVoip[CAPTURE_DEVICE_CAMERA] == null && isRtmpStreamCall();
			if (tgVoip[CAPTURE_DEVICE_CAMERA] == null && !engineless) {
				lastGroupCallUpdate = call;
				return;
			}
			if (playedConnectedSound && newModeStreaming != currentGroupModeStreaming) {
				switchingStream = true;
			}
			currentGroupModeStreaming = newModeStreaming;
			try {
				if (!nmApplyCameraParams(paramsBatch, newModeStreaming)) return;
				dispatchStateChanged(STATE_WAIT_INIT_ACK);
			} catch (Exception e) {
				FileLog.e(e);
			}
		}
	}

	private RtmpStreamPlayer rtmpStreamPlayer;
	private RtmpStreamVideoSinks rtmpStreamVideoSinks;
	private boolean rtmpStreamPlayerStarted;
	private boolean rtmpStreamRejoining;
	private static final long RTMP_STREAM_OUTPUT = Long.MIN_VALUE;

	private BroadcastListenerSession broadcastListenerSession;
	private boolean broadcastListenerRejoining;

	private void onBroadcastStateChanged(boolean playing, boolean isUnified) {
		if (isUnified || isRtmpStreamCall()) {
			return;
		}
		if (playing) {
			final NativeInstance instance = tgVoip[CAPTURE_DEVICE_CAMERA];
			if (broadcastListenerSession != null || instance == null || groupCall == null) {
				return;
			}
			final ChatObject.Call call = groupCall;
			broadcastListenerSession = new BroadcastListenerSession(currentAccount, call.getInputGroupCall(), getStreamDatacenterId(), instance, () -> AndroidUtilities.runOnUIThread(() -> {
				if (groupCall == call && tgVoip[CAPTURE_DEVICE_CAMERA] == instance) {
					broadcastListenerRejoining = true;
					createGroupInstance(CAPTURE_DEVICE_CAMERA, false, true);
				}
			}));
			broadcastListenerSession.setNetworkClass(ApplicationLoader.isConnectedToWiFi());
			updateBroadcastVideoRequests();
			broadcastListenerSession.start();
		} else {
			stopBroadcastListenerSession();
		}
	}

	private final HashMap<String, Integer> broadcastVideoCeilings = new HashMap<>();

	private void updateBroadcastVideoRequests() {
		if (broadcastListenerSession == null) {
			return;
		}
		final ArrayList<BroadcastController.VideoChannelRequest> requests = new ArrayList<>();
		for (String endpointId : remoteSinks.keySet()) {
			if ("unified".equals(endpointId)) {
				continue;
			}
			final Integer ceiling = broadcastVideoCeilings.get(endpointId);
			requests.add(new BroadcastController.VideoChannelRequest(endpointId, QUALITY_SMALL, ceiling != null ? ceiling : QUALITY_MEDIUM));
		}
		broadcastListenerSession.setRequestedVideoChannels(requests);
	}

	private void stopBroadcastListenerSession() {
		if (broadcastListenerSession != null) {
			broadcastListenerSession.stop();
			broadcastListenerSession = null;
		}
		broadcastListenerRejoining = false;
	}

	private boolean isRtmpStreamCall() {
		return groupCall != null && groupCall.call != null && groupCall.call.rtmp_stream;
	}

	private RtmpStreamPlayer getRtmpStreamPlayer() {
		if (rtmpStreamPlayer == null && isRtmpStreamCall()) {
			final ChatObject.Call call = groupCall;
			rtmpStreamPlayer = new RtmpStreamPlayer(currentAccount, call.getInputGroupCall(), getStreamDatacenterId(), false, new RtmpStreamPlayer.Listener() {
				@Override
				public void onStreamChannels(ArrayList<TLGen_GroupCallStreamChannel> channels) {
					AndroidUtilities.runOnUIThread(() -> {
						if (groupCall == call && !call.loadedRtmpStreamParticipant && !channels.isEmpty()) {
							call.createRtmpStreamParticipant(channels);
							call.loadedRtmpStreamParticipant = true;
						}
					});
				}

				@Override
				public void onRejoinRequested() {
					AndroidUtilities.runOnUIThread(() -> {
						if (groupCall == call) {
							rtmpStreamRejoining = true;
							createGroupInstance(CAPTURE_DEVICE_CAMERA, false, true);
						}
					});
				}
			});
			rtmpStreamPlayer.setNetworkClass(ApplicationLoader.isConnectedToWiFi());
			rtmpStreamVideoSinks = new RtmpStreamVideoSinks();
			rtmpStreamPlayer.setVideoOutput(rtmpStreamVideoSinks, null);
		}
		return rtmpStreamPlayer;
	}

	public void setRtmpStreamVideoOutput(RtmpStreamPlayer.VideoOutput output, Runnable onDetached) {
		final RtmpStreamPlayer player = getRtmpStreamPlayer();
		if (player == null) {
			if (onDetached != null) {
				onDetached.run();
			}
			return;
		}
		player.setVideoOutput(output != null ? output : rtmpStreamVideoSinks, onDetached);
	}

	private void startRtmpStreamPlayer() {
		final RtmpStreamPlayer player = getRtmpStreamPlayer();
		if (player == null) {
			return;
		}
		if (!rtmpStreamPlayerStarted) {
			rtmpStreamPlayerStarted = true;
			player.start();
		} else if (rtmpStreamRejoining) {
			rtmpStreamRejoining = false;
			player.rejoined();
		}
	}

	private void releaseRtmpStreamPlayer() {
		if (rtmpStreamPlayer != null) {
			final RtmpStreamVideoSinks videoSinks = rtmpStreamVideoSinks;
			rtmpStreamPlayer.release(videoSinks != null ? videoSinks::release : null);
			rtmpStreamPlayer = null;
			rtmpStreamVideoSinks = null;
		}
		rtmpStreamPlayerStarted = false;
		rtmpStreamRejoining = false;
	}

	private long addIncomingVideoOutput(String endpointId, TLGen_GroupCallParticipantVideo video, ProxyVideoSink sink, long userId) {
		if ("unified".equals(endpointId) && isRtmpStreamCall()) {
			if (getRtmpStreamPlayer() != null) {
				rtmpStreamVideoSinks.addSink(sink);
				return RTMP_STREAM_OUTPUT;
			}
		}
		if (tgVoip[CAPTURE_DEVICE_CAMERA] == null) {
			return 0;
		}
		final long output = tgVoip[CAPTURE_DEVICE_CAMERA].addIncomingVideoOutput(QUALITY_MEDIUM, endpointId, createSsrcGroups(video), sink, userId);
		AndroidUtilities.runOnUIThread(this::updateBroadcastVideoRequests);
		return output;
	}

	private void removeIncomingVideoOutput(ProxyVideoSink sink) {
		if (sink.nativeInstance == RTMP_STREAM_OUTPUT) {
			if (rtmpStreamVideoSinks != null) {
				rtmpStreamVideoSinks.removeSink(sink);
			}
		} else if (tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
			tgVoip[CAPTURE_DEVICE_CAMERA].removeIncomingVideoOutput(sink.nativeInstance);
		}
		AndroidUtilities.runOnUIThread(this::updateBroadcastVideoRequests);
	}

	public void onCallUpdated(TLGen_PhoneCall phoneCall) {
		if (user == null) {
			return;
		}
		if (privateCall == null) {
			pendingUpdates.add(phoneCall);
			return;
		}
		if (phoneCall == null) {
			return;
		}
		if (phoneCall.id != privateCall.id) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.w("onCallUpdated called with wrong call id (got " + phoneCall.id + ", expected " + this.privateCall.id + ")");
			}
			return;
		}
		if (phoneCall.access_hash == 0) {
			phoneCall.access_hash = this.privateCall.access_hash;
		}
		if (BuildVars.LOGS_ENABLED) {
			FileLog.d("Call updated: " + phoneCall);
		}
		final long key_fingerprint = privateCall.key_fingerprint;
		privateCall = phoneCall;
		if (phoneCall instanceof TLGen_PhoneCall_phoneCallDiscarded) {
			nmCancelPrivateCallPreparation();
			needSendDebugLog = phoneCall.need_debug;
			needRateCall = phoneCall.need_rating;
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("call discarded, stopping service");
			}
			final MessagesController messagesController = MessagesController.getInstance(currentAccount);
			if (messagesController.voipDebug != null) {
				messagesController.voipDebug.done(phoneCall.id, phoneCall.need_debug);
			}
			if (phoneCall.reason instanceof TLGen_PhoneCallDiscardReason_phoneCallDiscardReasonMigrateConferenceCall) {
				final TLGen_PhoneCallDiscardReason_phoneCallDiscardReasonMigrateConferenceCall reason = (TLGen_PhoneCallDiscardReason_phoneCallDiscardReasonMigrateConferenceCall) phoneCall.reason;
				joinConference = new TLGen_InputGroupCall_inputGroupCallSlug();
				joinConference.slug = reason.slug;

				stopRinging();
				detachSignalingTarget();
				if (tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
					prevTrafficStats = null;
					convertingVoip = tgVoip[CAPTURE_DEVICE_CAMERA];
					tgVoip[CAPTURE_DEVICE_CAMERA] = null;
				}

				startConferenceGroupCall(false, 0, null, false);
			} else if (phoneCall.reason instanceof TLGen_PhoneCallDiscardReason_phoneCallDiscardReasonBusy) {
				callBusy();
			} else {
				callEnded();
			}
		} else if (phoneCall instanceof TLGen_PhoneCall_phoneCall && authKey == null) {
			if (phoneCall.g_a_or_b == null) {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.w("stopping VoIP service, Ga == null");
				}
				callFailed();
				return;
			}
			if (!Arrays.equals(g_a_hash, Utilities.computeSHA256(phoneCall.g_a_or_b, 0, phoneCall.g_a_or_b.length))) {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.w("stopping VoIP service, Ga hash doesn't match");
				}
				callFailed();
				return;
			}
			g_a = phoneCall.g_a_or_b;
			BigInteger g_a = new BigInteger(1, phoneCall.g_a_or_b);
			BigInteger p = new BigInteger(1, MessagesStorage.getInstance(currentAccount).getSecretPBytes());

			if (!Utilities.isGoodGaAndGb(g_a, p)) {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.w("stopping VoIP service, bad Ga and Gb (accepting)");
				}
				callFailed();
				return;
			}
			g_a = g_a.modPow(new BigInteger(1, a_or_b), p);

			byte[] authKey = g_a.toByteArray();
			if (authKey.length > 256) {
				byte[] correctedAuth = new byte[256];
				System.arraycopy(authKey, authKey.length - 256, correctedAuth, 0, 256);
				authKey = correctedAuth;
			} else if (authKey.length < 256) {
				byte[] correctedAuth = new byte[256];
				System.arraycopy(authKey, 0, correctedAuth, 256 - authKey.length, authKey.length);
				for (int a = 0; a < 256 - authKey.length; a++) {
					correctedAuth[a] = 0;
				}
				authKey = correctedAuth;
			}
			byte[] authKeyHash = Utilities.computeSHA1(authKey);
			byte[] authKeyId = new byte[8];
			System.arraycopy(authKeyHash, authKeyHash.length - 8, authKeyId, 0, 8);
			VoIPService.this.authKey = authKey;
			keyFingerprint = Utilities.bytesToLong(authKeyId);

			if (keyFingerprint != phoneCall.key_fingerprint) {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.w("key fingerprints don't match");
				}
				callFailed();
				return;
			}

			initiateActualEncryptedCall();
		} else if (phoneCall instanceof TLGen_PhoneCall_phoneCallAccepted && authKey == null) {
			processAcceptedCall();
		} else {
			if (currentState == STATE_WAITING && phoneCall.receive_date != 0) {
				dispatchStateChanged(STATE_RINGING);
				if (BuildVars.LOGS_ENABLED) {
					FileLog.d("!!!!!! CALL RECEIVED");
				}
				if (connectingSoundRunnable != null) {
					AndroidUtilities.cancelRunOnUIThread(connectingSoundRunnable);
					connectingSoundRunnable = null;
				}
				postSound(() -> {
					if (spPlayId != 0) {
						soundPool.stop(spPlayId);
					}
					spPlayId = soundPool.play(spRingbackID, 1, 1, 0, -1, 1);
				});
				if (timeoutRunnable != null) {
					AndroidUtilities.cancelRunOnUIThread(timeoutRunnable);
					timeoutRunnable = null;
				}
				timeoutRunnable = () -> {
					timeoutRunnable = null;
					declineIncomingCall(DISCARD_REASON_MISSED, null);
				};
				AndroidUtilities.runOnUIThread(timeoutRunnable, MessagesController.getInstance(currentAccount).callRingTimeout);
			}
		}
	}

	private void startRatingActivity() {
		try {
			PendingIntent.getActivity(VoIPService.this, 0, VoIPPreNotificationService.bindOwner(new Intent(VoIPService.this, VoIPFeedbackActivity.class)
					.putExtra("call_id", privateCall.id)
					.putExtra("call_access_hash", privateCall.access_hash)
					.putExtra("call_video", privateCall.video)
					.putExtra("account", currentAccount)
					.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), VoIPService.this), PendingIntent.FLAG_MUTABLE).send();
		} catch (Exception x) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.e("Error starting incall activity", x);
			}
		}
	}

	public void sendCallRating(int rating) {
		VoIPHelper.sendCallRating(privateCall.id, privateCall.access_hash, currentAccount, rating);
	}

	public byte[] getEncryptionKey() {
		return authKey;
	}

	private void processAcceptedCall() {
		dispatchStateChanged(STATE_EXCHANGING_KEYS);
		BigInteger p = new BigInteger(1, MessagesStorage.getInstance(currentAccount).getSecretPBytes());
		BigInteger i_authKey = new BigInteger(1, privateCall.g_b);

		if (!Utilities.isGoodGaAndGb(i_authKey, p)) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.w("stopping VoIP service, bad Ga and Gb");
			}
			callFailed();
			return;
		}

		i_authKey = i_authKey.modPow(new BigInteger(1, a_or_b), p);

		byte[] authKey = i_authKey.toByteArray();
		if (authKey.length > 256) {
			byte[] correctedAuth = new byte[256];
			System.arraycopy(authKey, authKey.length - 256, correctedAuth, 0, 256);
			authKey = correctedAuth;
		} else if (authKey.length < 256) {
			byte[] correctedAuth = new byte[256];
			System.arraycopy(authKey, 0, correctedAuth, 256 - authKey.length, authKey.length);
			for (int a = 0; a < 256 - authKey.length; a++) {
				correctedAuth[a] = 0;
			}
			authKey = correctedAuth;
		}
		byte[] authKeyHash = Utilities.computeSHA1(authKey);
		byte[] authKeyId = new byte[8];
		System.arraycopy(authKeyHash, authKeyHash.length - 8, authKeyId, 0, 8);
		long fingerprint = Utilities.bytesToLong(authKeyId);
		this.authKey = authKey;
		keyFingerprint = fingerprint;
		TLMethod_phone_confirmCall req = new TLMethod_phone_confirmCall();
		req.g_a = g_a;
		req.key_fingerprint = fingerprint;
		req.peer = new TLGen_InputPhoneCall();
		req.peer.id = privateCall.id;
		req.peer.access_hash = privateCall.access_hash;
		req.protocol = new TLGen_PhoneCallProtocol_phoneCallProtocol();
		req.protocol.max_layer = Instance.getConnectionMaxLayer();
		req.protocol.min_layer = CALL_MIN_LAYER;
		req.protocol.udp_p2p = req.protocol.udp_reflector = true;
		Collections.addAll(req.protocol.library_versions, NativeInstance.getAllVersions());
		ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
			if (error != null) {
				callFailed();
			} else {
				privateCall = ((TLGen_phone_PhoneCall) response).phone_call;
				initiateActualEncryptedCall();
			}
		}));
	}

	private int convertDataSavingMode(int mode) {
		if (mode != Instance.DATA_SAVING_ROAMING) {
			return mode;
		}
		return ApplicationLoader.isRoaming() ? Instance.DATA_SAVING_MOBILE : Instance.DATA_SAVING_NEVER;
	}

	public void migrateToChat(TLGen_Chat newChat) {
		chat = newChat;
	}

	public void setGroupCallPeer(TLGen_InputPeer peer) {
		if (groupCall == null) {
			return;
		}
		groupCallPeer = peer;
		groupCall.setSelfPeer(groupCallPeer);
		TLGen_ChatFull chatFull = MessagesController.getInstance(currentAccount).getChatFull(groupCall.chatId);
		if (chatFull != null) {
			chatFull.groupcall_default_join_as = groupCall.selfPeer;
			if (chatFull.groupcall_default_join_as != null) {
				if (chatFull instanceof TLGen_ChatFull_chatFull) {
					chatFull.flags |= 32768;
				} else {
					chatFull.flags |= 67108864;
				}
			} else {
				if (chatFull instanceof TLGen_ChatFull_chatFull) {
					chatFull.flags &=~ 32768;
				} else {
					chatFull.flags &=~ 67108864;
				}
			}
		}
		createGroupInstance(CAPTURE_DEVICE_CAMERA, true, true);
		if (videoState[CAPTURE_DEVICE_SCREEN] == Instance.VIDEO_STATE_ACTIVE) {
			createGroupInstance(CAPTURE_DEVICE_SCREEN, true, true);
		}
	}

	private boolean isCurrentGroupCall(Intent owner, ChatObject.Call call, ConferenceCall conference) {
		return call != null && !isCallEnded && !serviceDestroyed && groupCall == call && this.conference == conference
				&& VoIPPreNotificationService.isCurrentServiceAction(this, owner);
	}

	private static TLGen_GroupCall findCreatedGroupCall(TLGen_Updates updates, long chatId) {
		TLGen_GroupCall result = null;
		for (TLGen_Update update : updates.updates) {
			if (!(update instanceof TLGen_Update_updateGroupCall)) continue;
			final TLGen_Update_updateGroupCall group = (TLGen_Update_updateGroupCall) update;
			if (chatId != 0 && group.peer != null && DialogObject.getPeerDialogId(group.peer) != -chatId) continue;
			if (!(group.call instanceof TLGen_GroupCall_groupCall) || group.call.id == 0) continue;
			if (result != null && result.id != group.call.id) return null;
			result = group.call;
		}
		return result;
	}

	private void failGroupCallCreation(TLRPC.TL_error error) {
		if (error != null && !TextUtils.isEmpty(error.text)) {
			NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.needShowAlert, 6, error.text);
		}
		callFailed();
	}

	private void showConferenceCall(Intent owner, ChatObject.Call call, ConferenceCall conference, VoIPFragment sourceFragment) {
		if (!isCurrentGroupCall(owner, call, conference)) return;
		final LaunchActivity activity = LaunchActivity.instance;
		if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
		if (sourceFragment != null && VoIPFragment.getInstance() == sourceFragment) sourceFragment.finish();
		AndroidUtilities.runOnUIThread(() -> {
			if (!isCurrentGroupCall(owner, call, conference) || LaunchActivity.instance != activity
					|| activity.isFinishing() || activity.isDestroyed()) return;
			GroupCallActivity.create(activity, AccountInstance.getInstance(currentAccount), null, null, false, null);
		});
	}

	private void startGroupCall(int ssrc, String json, boolean create) {
		if (sharedInstance != this || isCallEnded || !VoIPPreNotificationService.isServiceOwnerCurrent(this)) {
			return;
		}
		if (createGroupCall) {
			if (chat == null) {
				failGroupCallCreation(null);
				return;
			}
			final int accountId = currentAccount;
			final AccountInstance account = AccountInstance.getInstance(accountId);
			final long ownerId = account.getUserConfig().getClientUserId();
			final long ownerSession = app.nimarkogram.messenger.notifications.InAppNotifications.session(accountId);
			groupCall = new ChatObject.Call();
			groupCall.call = new TLGen_GroupCall_groupCall();
			groupCall.call.participants_count = 0;
			groupCall.call.version = 1;
			groupCall.call.can_start_video = true;
			groupCall.call.can_change_join_muted = true;
			groupCall.call.rtmp_stream = isRtmpStream;
			groupCall.chatId = chat.id;
			groupCall.currentAccount = AccountInstance.getInstance(currentAccount);
			groupCall.setSelfPeer(groupCallPeer);
			groupCall.createNoVideoParticipant();
			final ChatObject.Call createdCall = groupCall;
			final Intent owner = VoIPPreNotificationService.bindOwner(new Intent(), this);

			dispatchStateChanged(STATE_CREATING);
			TLMethod_phone_createGroupCall req = new TLMethod_phone_createGroupCall();
			req.peer = MessagesController.getInputPeer(chat);
			req.random_id = Utilities.random.nextInt();
			if (scheduleDate != 0) {
				req.schedule_date = scheduleDate;
				req.flags |= 2;
			}
			req.rtmp_stream = isRtmpStream;
			createGroupCall = false;
			if (!isCurrentGroupCall(owner, createdCall, null)
					|| !app.nimarkogram.messenger.notifications.InAppNotifications.isCurrent(accountId, ownerId, ownerSession)) return;
			ConnectionsManager.getInstance(accountId).sendRequest(req, (response, error) -> {
				final TLGen_Updates updates = response instanceof TLGen_Updates ? (TLGen_Updates) response : null;
				final TLGen_GroupCall result = updates == null ? null : findCreatedGroupCall(updates, createdCall.chatId);
				AndroidUtilities.runOnUIThread(() -> {
					if (!isCurrentGroupCall(owner, createdCall, null)) return;
					if (error != null || result == null) {
						failGroupCallCreation(error);
						return;
					}
					createdCall.call.access_hash = result.access_hash;
					createdCall.call.id = result.id;
					MessagesController.getInstance(accountId).putGroupCall(createdCall.chatId, createdCall);
					if (isCurrentGroupCall(owner, createdCall, null)) startGroupCall(0, null, false);
				});
				if (updates != null && app.nimarkogram.messenger.notifications.InAppNotifications.isCurrent(accountId, ownerId, ownerSession)) {
					MessagesController.getInstance(accountId).processUpdates(updates, false);
				}
			}, ConnectionsManager.RequestFlagFailOnServerErrorsExceptFloodWait);
			return;
		}

		if (json == null) {
			if (groupCall == null && chat != null) {
				groupCall = MessagesController.getInstance(currentAccount).getGroupCall(chat.id, false);
				if (groupCall != null) {
					groupCall.setSelfPeer(groupCallPeer);
				}
			}
			if (groupCall == null || !(groupCall.call instanceof TLGen_GroupCall_groupCall) || groupCall.call.id == 0) {
				failGroupCallCreation(null);
				return;
			}
			configureDeviceForCall();
			showNotification();
			AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.didStartedCall));
			createFirstGroupInstance();
		} else {
			if (getSharedInstance() == null || groupCall == null) {
				return;
			}
			dispatchStateChanged(STATE_WAIT_INIT);
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("initital source = " + ssrc);
			}
			final TLMethod_phone_joinGroupCall req = new TLMethod_phone_joinGroupCall();
			req.muted = micMute;
			req.video_stopped = videoState[CAPTURE_DEVICE_CAMERA] != Instance.VIDEO_STATE_ACTIVE;
			req.call = groupCall.getInputGroupCall();
			req.params = new TLGen_DataJSON();
			req.params.data = json;
			if (!TextUtils.isEmpty(joinHash)) {
				req.invite_hash = joinHash;
				req.flags |= 2;
			}
			if (groupCallPeer != null) {
				req.join_as = groupCallPeer;
			} else {
				req.join_as = new TLGen_InputPeer_inputPeerUser();
				req.join_as.user_id = AccountInstance.getInstance(currentAccount).getUserConfig().getClientUserId();
			}
			final int nmJoinGeneration = nmBeginGroupJoin();
			ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
				if (!nmIsCurrentGroupJoin(nmJoinGeneration)) return;
				if (response != null) {
					AndroidUtilities.runOnUIThread(() -> {
						if (nmIsCurrentGroupJoin(nmJoinGeneration)) {
							mySource[CAPTURE_DEVICE_CAMERA] = ssrc;
						}
					});
					TLGen_Updates updates = (TLGen_Updates) response;
					NmPreparedGroupParamsBatch nmPreparedParams = nmPrepareGroupParamsBatch(
							updates, false, nmJoinGeneration, false, "camera");
					if (nmPreparedParams == null) return;
					long selfId = getSelfId();
					for (int a = 0, N = updates.updates.size(); a < N; a++) {
						TLGen_Update update = updates.updates.get(a);
						if (update instanceof TLGen_Update_updateGroupCallParticipants) {
							TLGen_Update_updateGroupCallParticipants updateGroupCallParticipants = (TLGen_Update_updateGroupCallParticipants) update;
							for (int b = 0, N2 = updateGroupCallParticipants.participants.size(); b < N2; b++) {
								TLGen_GroupCallParticipant participant = updateGroupCallParticipants.participants.get(b);
								if (MessageObject.getPeerId(participant.peer) == selfId) {
									AndroidUtilities.runOnUIThread(() -> {
										if (nmIsCurrentGroupJoin(nmJoinGeneration)) {
											mySource[CAPTURE_DEVICE_CAMERA] = participant.source;
										}
									});
									if (BuildVars.LOGS_ENABLED) {
										FileLog.d("join source = " + participant.source);
									}
									break;
								}
							}
						}
					}
					if (!nmIsCurrentGroupJoin(nmJoinGeneration)) return;
					if (!nmPublishGroupUpdates(updates, nmPreparedParams,
							nmJoinGeneration, false, "camera")) return;
					AndroidUtilities.runOnUIThread(() -> {
						if (nmIsCurrentGroupJoin(nmJoinGeneration)) groupCall.loadMembers(create);
					});
					startGroupCheckShortpoll();
				} else {
					AndroidUtilities.runOnUIThread(() -> {
						if (!nmIsCurrentGroupJoin(nmJoinGeneration)) return;
						if ("JOIN_AS_PEER_INVALID".equals(error.text)) {
							if (chat != null) {
								TLGen_ChatFull chatFull = MessagesController.getInstance(currentAccount).getChatFull(chat.id);
								if (chatFull != null) {
									if (chatFull instanceof TLGen_ChatFull_chatFull) {
										chatFull.flags &= ~32768;
									} else {
										chatFull.flags &= ~67108864;
									}
									chatFull.groupcall_default_join_as = null;
									JoinCallAlert.resetCache();
								}
							}
							hangUp(2);
						} else if ("GROUPCALL_SSRC_DUPLICATE_MUCH".equals(error.text)) {
							createGroupInstance(CAPTURE_DEVICE_CAMERA, false, false);
						} else {
							if ("GROUPCALL_INVALID".equals(error.text) && chat != null) {
								MessagesController.getInstance(currentAccount).loadFullChat(chat.id, 0, true);
							}
							NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.needShowAlert, 6, error.text);
							hangUp(0);
						}
					});
				}
			});
		}
	}

	public long convertingFromCallWithUserId;
	private boolean inviteUsersToConferenceVideo;
	private HashSet<Long> inviteUsersToConference;
	public void convertToConferenceCall(boolean video, HashSet<Long> inviteUserIds) {
		final Intent owner = VoIPPreNotificationService.bindOwner(new Intent(), this);
		if (!VoIPPreNotificationService.isCurrentServiceAction(this, owner)
				|| privateCall == null || groupCall != null || isConference()) return;
		final HashSet<Long> selectedUsers = inviteUserIds == null ? null : new HashSet<>(inviteUserIds);
		final VoIPFragment sourceFragment = VoIPFragment.getInstance();
		AndroidUtilities.runOnUIThread(() -> {
			if (!VoIPPreNotificationService.isCurrentServiceAction(this, owner)
					|| privateCall == null || groupCall != null || isConference()) return;
			nmCancelPrivateCallPreparation();
			convertingFromCallWithUserId = user != null ? user.id : 0;
			inviteUsersToConferenceVideo = video;
			inviteUsersToConference = selectedUsers;
			stopRinging();
			detachSignalingTarget();
			if (tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
				prevTrafficStats = null;
				convertingVoip = tgVoip[CAPTURE_DEVICE_CAMERA];
				tgVoip[CAPTURE_DEVICE_CAMERA] = null;
			}
			startConferenceGroupCall(true, 0, null, false, sourceFragment);
		});
	}

	private void startConferenceGroupCall(boolean create, int ssrc, String json, boolean reconnect) {
		startConferenceGroupCall(create, ssrc, json, reconnect, VoIPFragment.getInstance());
	}

	private void startConferenceGroupCall(boolean create, int ssrc, String json, boolean reconnect, VoIPFragment sourceFragment) {
		if (sharedInstance != this || isCallEnded || !VoIPPreNotificationService.isServiceOwnerCurrent(this)) {
			return;
		}
		if (groupCallPeer == null) {
			groupCallPeer = MessagesController.getInputPeer(UserConfig.getInstance(currentAccount).getCurrentUser());
		}
		if (create) {
			final AccountInstance account = AccountInstance.getInstance(currentAccount);
			conference = new ConferenceCall(currentAccount, account.getUserConfig().getClientUserId()) {
				@Override
				protected void gotCallId(long call_id) {
					if (sharedInstance != VoIPService.this || VoIPService.this.conference != this || isCallEnded
							|| !VoIPPreNotificationService.isServiceOwnerCurrent(VoIPService.this)) return;
					for (int a = 0; a < 2; ++a) {
						if (tgVoip[a] != null) {
							tgVoip[a].setConferenceCallId(call_id);
						}
					}
				}
			};

			chat = null;
			groupCall = new ChatObject.Call();
			groupCall.isConference = true;
			groupCall.call = new TLGen_GroupCall_groupCall();
			groupCall.call.participants_count = 0;
			groupCall.call.version = 1;
			groupCall.call.can_start_video = true;
			groupCall.call.can_change_join_muted = true;
			groupCall.call.rtmp_stream = isRtmpStream;
			groupCall.chatId = 0;
			groupCall.currentAccount = AccountInstance.getInstance(currentAccount);
			groupCall.setSelfPeer(groupCallPeer);
			groupCall.createNoVideoParticipant();
			final ChatObject.Call createdCall = groupCall;
			final ConferenceCall createdConference = conference;
			final Intent owner = VoIPPreNotificationService.bindOwner(new Intent(), this);

			dispatchStateChanged(STATE_CREATING);

			final TLMethod_phone_createConferenceCall req = new TLMethod_phone_createConferenceCall();
			req.random_id = Utilities.random.nextInt();
			if (!isCurrentGroupCall(owner, createdCall, createdConference)) return;
			ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
				if (!isCurrentGroupCall(owner, createdCall, createdConference)) return;
				final TLGen_Updates updates = response instanceof TLGen_Updates ? (TLGen_Updates) response : null;
				final TLGen_phone_GroupCall full = response instanceof TLGen_phone_GroupCall ? (TLGen_phone_GroupCall) response : null;
				final TLGen_GroupCall result = updates != null ? findCreatedGroupCall(updates, 0) : full == null ? null : full.call;
				if (error != null || !(result instanceof TLGen_GroupCall_groupCall) || result.id == 0) {
					failGroupCallCreation(error);
					return;
				}
				if (updates != null) {
					account.getMessagesController().putUsers(updates.users, false);
					account.getMessagesController().putChats(updates.chats, false);
					createdCall.setCall(account, 0, result);
				} else {
					account.getMessagesController().putUsers(full.users, false);
					account.getMessagesController().putChats(full.chats, false);
					createdCall.setCall(account, 0, full);
				}
				if (!isCurrentGroupCall(owner, createdCall, createdConference)) return;
				createdConference.inputGroupCall = new TLGen_InputGroupCall_inputGroupCall();
				createdConference.inputGroupCall.id = result.id;
				createdConference.inputGroupCall.access_hash = result.access_hash;
				createdConference.groupCall = TlUtils.applyGroupCallUpdate(createdConference.groupCall, result);
				account.getMessagesController().putGroupCall(0, createdCall);
				if (!isCurrentGroupCall(owner, createdCall, createdConference)) return;
				startConferenceGroupCall(false, 0, null, false, sourceFragment);
				if (isCurrentGroupCall(owner, createdCall, createdConference) && inviteUsersToConference != null) {
					for (long userId : inviteUsersToConference) createdCall.addInvitedUser(userId);
				}
			}), ConnectionsManager.RequestFlagFailOnServerErrorsExceptFloodWait);
			return;
		}

		if (conference == null) {
			conference = new ConferenceCall(currentAccount, UserConfig.getInstance(currentAccount).getClientUserId()) {
				@Override
				protected void gotCallId(long call_id) {
					if (sharedInstance != VoIPService.this || VoIPService.this.conference != this || isCallEnded
							|| !VoIPPreNotificationService.isServiceOwnerCurrent(VoIPService.this)) return;
					for (int a = 0; a < 2; ++a) {
						if (tgVoip[a] != null) {
							tgVoip[a].setConferenceCallId(call_id);
						}
					}
				}
			};
			conference.inputGroupCall = joinConference;
		}
		if (groupCall == null) {
			groupCall = new ChatObject.Call();
			groupCall.isConference = true;
			groupCall.call = new TLGen_GroupCall_groupCall();
			groupCall.call.participants_count = 0;
			groupCall.call.version = 1;
			groupCall.call.can_start_video = true;
			groupCall.call.can_change_join_muted = true;
			groupCall.call.rtmp_stream = isRtmpStream;
			if (joinConference instanceof TLGen_InputGroupCall_inputGroupCallSlug) {
				groupCall.call.invite_link = "https://t.me/call/" + joinConference.slug;
			}
			groupCall.chatId = 0;
			groupCall.currentAccount = AccountInstance.getInstance(currentAccount);
			groupCall.setSelfPeer(groupCallPeer);
			groupCall.createNoVideoParticipant();
			if (joinConferenceCall != null) {
				conference.groupCall = joinConferenceCall;
				groupCall.setCall(AccountInstance.getInstance(currentAccount), 0, joinConferenceCall);
				joinConferenceCall = null;
			}
		}
		if (conference.groupCall == null) {
			final AccountInstance account = AccountInstance.getInstance(currentAccount);
			final ChatObject.Call createdCall = groupCall;
			final ConferenceCall createdConference = conference;
			final Intent owner = VoIPPreNotificationService.bindOwner(new Intent(), this);
			final TLGen_InputGroupCall requestedCall = createdConference.inputGroupCall;
			if (!isCurrentGroupCall(owner, createdCall, createdConference)) return;
			if (requestedCall == null) {
				failGroupCallCreation(null);
				return;
			}
			final TLMethod_phone_getGroupCall req = new TLMethod_phone_getGroupCall();
			req.call = requestedCall;
			req.limit = 10;
			ConnectionsManager.getInstance(currentAccount).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
				if (!isCurrentGroupCall(owner, createdCall, createdConference)) return;
				final TLGen_phone_GroupCall result = res instanceof TLGen_phone_GroupCall ? (TLGen_phone_GroupCall) res : null;
				if (err != null || result == null || !(result.call instanceof TLGen_GroupCall_groupCall) || result.call.id == 0
						|| requestedCall.id != 0 && requestedCall.id != result.call.id) {
					failGroupCallCreation(err);
					return;
				}
				account.getMessagesController().putUsers(result.users, false);
				account.getMessagesController().putChats(result.chats, false);
				createdCall.setCall(account, 0, result);
				if (!isCurrentGroupCall(owner, createdCall, createdConference)) return;
				createdConference.groupCall = result.call;
				createdConference.inputGroupCall = requestedCall;
				startConferenceGroupCall(false, ssrc, json, false, sourceFragment);
			}));
			return;
		}

		if (json == null) {
			final ChatObject.Call call = groupCall;
			final ConferenceCall currentConference = conference;
			final Intent owner = VoIPPreNotificationService.bindOwner(new Intent(), this);
			if (!isCurrentGroupCall(owner, call, currentConference)) return;
			if (!(call.call instanceof TLGen_GroupCall_groupCall) || call.call.id == 0) {
				failGroupCallCreation(null);
				return;
			}
			configureDeviceForCall();
			showNotification();
			AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.didStartedCall));
			if (convertingVoip != null && isPrivateScreencast) {
				releaseCaptureDevice(CAPTURE_DEVICE_SCREEN);
				captureDevice[CAPTURE_DEVICE_SCREEN] = captureDevice[CAPTURE_DEVICE_CAMERA];
				captureDevice[CAPTURE_DEVICE_CAMERA] = 0;

				setVideoState(true, videoState[CAPTURE_DEVICE_CAMERA]);
				setVideoState(false, Instance.VIDEO_STATE_INACTIVE);
				videoState[CAPTURE_DEVICE_CAMERA] = Instance.VIDEO_STATE_INACTIVE;
			}
			createFirstGroupInstance();

			if (!isCurrentGroupCall(owner, call, currentConference)) return;
			if (inviteUsers != null) {
				for (long userId : inviteUsers) {
					groupCall.addInvitedUser(userId);
				}
			}
			showConferenceCall(owner, call, currentConference, sourceFragment);
		} else {
			if (getSharedInstance() == null || groupCall == null && conference == null) {
				return;
			}
			dispatchStateChanged(STATE_WAIT_INIT);
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("initital source = " + ssrc);
			}
			final Runnable join = () -> {
				final TLMethod_phone_joinGroupCall req = new TLMethod_phone_joinGroupCall();
				req.muted = micMute;
				req.video_stopped = videoState[CAPTURE_DEVICE_CAMERA] != Instance.VIDEO_STATE_ACTIVE;
				if (conference != null) {
					req.call = conference.inputGroupCall;
					req.flags |= 8;
					req.public_key = conference.getMyPublicKey();
					req.block = conference.getLastBlock();
				} else if (groupCall != null) {
					req.call = groupCall.getInputGroupCall();
				}
				req.params = new TLGen_DataJSON();
				req.params.data = json;
				if (!TextUtils.isEmpty(joinHash)) {
					req.invite_hash = joinHash;
					req.flags |= 2;
				}
				if (groupCallPeer != null) {
					req.join_as = groupCallPeer;
				} else {
					req.join_as = new TLGen_InputPeer_inputPeerUser();
					req.join_as.user_id = AccountInstance.getInstance(currentAccount).getUserConfig().getClientUserId();
				}
				final int nmJoinGeneration = nmBeginGroupJoin();
				ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
					if (!nmIsCurrentGroupJoin(nmJoinGeneration)) return;
					if (response != null) {
						AndroidUtilities.runOnUIThread(() -> {
							if (nmIsCurrentGroupJoin(nmJoinGeneration)) {
								mySource[CAPTURE_DEVICE_CAMERA] = ssrc;
							}
						});
						TLGen_Updates updates = (TLGen_Updates) response;
						long selfId = getSelfId();

						NmPreparedGroupParamsBatch nmPreparedParams = nmPrepareGroupParamsBatch(
								updates, false, nmJoinGeneration, false, "conference");
						if (nmPreparedParams == null) return;
						final ArrayList<TLGen_Update_updateGroupCallChainBlocks> blockUpdates = findUpdatesAndRemove(updates, TLGen_Update_updateGroupCallChainBlocks.class);

						for (TLGen_Update_updateGroupCall upd : findUpdates(updates, TLGen_Update_updateGroupCall.class)) {
							final TLGen_GroupCall groupCall1 = upd.call;
							if (groupCall != null) {
								groupCall.setCall(AccountInstance.getInstance(currentAccount), 0, groupCall1);
							}
							if (conference != null) {
								conference.groupCall = TlUtils.applyGroupCallUpdate(conference.groupCall, groupCall1);
							}
						}

						for (TLGen_Update_updateGroupCallParticipants upd : findUpdates(updates, TLGen_Update_updateGroupCallParticipants.class)) {
							for (int b = 0, N2 = upd.participants.size(); b < N2; b++) {
								TLGen_GroupCallParticipant participant = upd.participants.get(b);
								if (MessageObject.getPeerId(participant.peer) == selfId) {
									AndroidUtilities.runOnUIThread(() -> {
										if (nmIsCurrentGroupJoin(nmJoinGeneration)) {
											mySource[CAPTURE_DEVICE_CAMERA] = participant.source;
										}
									});
									if (BuildVars.LOGS_ENABLED) {
										FileLog.d("join source = " + participant.source);
									}
									break;
								}
							}
						}

						if (!nmIsCurrentGroupJoin(nmJoinGeneration)) return;
						if (!nmPublishGroupUpdates(updates, nmPreparedParams,
								nmJoinGeneration, false, "conference")) return;
						AndroidUtilities.runOnUIThread(() -> {
							if (!nmIsCurrentGroupJoin(nmJoinGeneration) || conference == null) return;
							conference.joined();
							for (TLGen_Update_updateGroupCallChainBlocks upd : blockUpdates) {
								conference.applyUpdate(0, upd, true, null);
							}
							conference.forcePoll();
							groupCall.loadMembers(create);
							startGroupCheckShortpoll();
							if (captureDevice[CAPTURE_DEVICE_SCREEN] != 0) {
								createGroupInstance(CAPTURE_DEVICE_SCREEN, false, true);
							}
							for (int a = 0; a < 2; ++a) {
								if (tgVoip[a] != null) {
									tgVoip[a].setConferenceCallId(conference.getCallId());
								}
							}

							AndroidUtilities.runOnUIThread(destroyConvertingRunnable, 5000);

							if (inviteUsersToConference != null && privateCall != null && groupCall != null) {
								final TLGen_PhoneCall phoneCall = privateCall;
								final TLMethod_phone_exportGroupCallInvite req2 = new TLMethod_phone_exportGroupCallInvite();
								req2.call = new TLGen_InputGroupCall_inputGroupCall();
								req2.call.id = groupCall.call.id;
								req2.call.access_hash = groupCall.call.access_hash;
								ConnectionsManager.getInstance(currentAccount).sendRequest(req2, (res2, err2) -> AndroidUtilities.runOnUIThread(() -> {
									if (res2 instanceof TLGen_phone_ExportedGroupCallInvite) {
										final TLGen_phone_ExportedGroupCallInvite r2 = (TLGen_phone_ExportedGroupCallInvite) res2;
										final Uri uri = Uri.parse(r2.link);
										final String slug = uri.getPathSegments().get(uri.getPathSegments().size() - 1);

										final TLMethod_phone_discardCall dreq = new TLMethod_phone_discardCall();
										dreq.peer = new TLGen_InputPhoneCall();
										dreq.peer.access_hash = phoneCall.access_hash;
										dreq.peer.id = phoneCall.id;
										dreq.reason = new TLGen_PhoneCallDiscardReason_phoneCallDiscardReasonMigrateConferenceCall();
										dreq.reason.slug = slug;
										dreq.duration = (int) (getCallDuration() / 1000);
										dreq.connection_id = 0;
										dreq.video = inviteUsersToConferenceVideo;
										ConnectionsManager.getInstance(currentAccount).sendRequest(dreq, null);

										final String link = r2.link;
										final int totalCount = inviteUsersToConference.size();
										final AtomicInteger invitedCount = new AtomicInteger(0);
										final HashSet<Long> restrictedUsers = new HashSet<>();
										for (long userId : inviteUsersToConference) {
											final TLMethod_phone_inviteConferenceCallParticipant ireq = new TLMethod_phone_inviteConferenceCallParticipant();
											ireq.user_id = MessagesController.getInstance(currentAccount).getInputUser(userId);
											ireq.call = req2.call;
											ConnectionsManager.getInstance(currentAccount).sendRequest(ireq, (ires, ierr) -> {
												if (ires instanceof TLGen_Updates) {
													final TLGen_Updates updates2 = (TLGen_Updates) ires;
													MessagesController.getInstance(currentAccount).processUpdates(updates2, false);
													AndroidUtilities.runOnUIThread(() -> {
														int msg_id = 0;
														if (updates2.update instanceof TLGen_Update_updateNewMessage) {
															final TLGen_Update_updateNewMessage updateNewMessage = (TLGen_Update_updateNewMessage) updates2.update;
															if (updateNewMessage.message != null && updateNewMessage.message.action instanceof TLGen_MessageAction_messageActionConferenceCall) {
																msg_id = updateNewMessage.message.id;
															}
														} else if (updates2.update instanceof TLGen_Update_updateMessageID) {
															final TLGen_Update_updateMessageID u = (TLGen_Update_updateMessageID) updates2.update;
															msg_id = u.id;
														} else if (updates2.updates != null) {
															for (int i = 0; i < updates2.updates.size(); ++i) {
																final TLGen_Update u = updates2.updates.get(i);
																if (u instanceof TLGen_Update_updateNewMessage) {
																	final TLGen_Update_updateNewMessage updateNewMessage = (TLGen_Update_updateNewMessage) u;
																	if (updateNewMessage.message != null && updateNewMessage.message.action instanceof TLGen_MessageAction_messageActionConferenceCall) {
																		msg_id = updateNewMessage.message.id;
																		break;
																	}
																} else if (u instanceof TLGen_Update_updateMessageID) {
																	msg_id = ((TLGen_Update_updateMessageID) u).id;
																	break;
																}
															}
														}
														if (groupCall != null && msg_id != 0) {
															groupCall.invitedUsersMessageIds.put(userId, ChatObject.Call.InvitedUser.make(msg_id));
															NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.groupCallUpdated, 0L, groupCall.call.id, false);
														}
													});
												} else if (ierr != null && "USER_PRIVACY_RESTRICTED".equalsIgnoreCase(ierr.text)) {
													restrictedUsers.add(userId);
												}
												if (invitedCount.incrementAndGet() == totalCount && !restrictedUsers.isEmpty()) {
													AndroidUtilities.runOnUIThread(() -> {
														final TLMethod_users_getRequirementsToContact req3 = new TLMethod_users_getRequirementsToContact();
														ArrayList<TLGen_User> users2 = new ArrayList<>();
														ArrayList<Long> premiumBlockedUsers = new ArrayList<>();
														ArrayList<Long> premiumInviteBlockedUsers = new ArrayList<>();
														for (long userId1 : restrictedUsers) {
															if (groupCall != null) {
																groupCall.removeInvitedUser(userId1);
															}
															users2.add(MessagesController.getInstance(currentAccount).getUser(userId1));
															req3.id.add(MessagesController.getInstance(currentAccount).getInputUser(userId1));
														}
														final Runnable showLimitSheet = () -> {
															BaseFragment fragment = LaunchActivity.getSafeLastFragment();
															if (fragment == null) return;
															final LimitReachedBottomSheet restricterdUsersBottomSheet = new LimitReachedBottomSheet(fragment, fragment.getContext(), LimitReachedBottomSheet.TYPE_CALL_RESTRICTED, currentAccount, new DarkBlueThemeResourcesProvider());
															restricterdUsersBottomSheet.setRestrictedUsers(null, users2, premiumBlockedUsers, premiumInviteBlockedUsers, link);
															restricterdUsersBottomSheet.show();
														};
														if (UserConfig.getInstance(currentAccount).isPremium()) {
															showLimitSheet.run();
														} else {
															ConnectionsManager.getInstance(currentAccount).sendRequest(req3, (res3, err3) -> AndroidUtilities.runOnUIThread(() -> {
																if (res3 instanceof Vector) {
																	Vector<TLGen_RequirementToContact> result = (Vector<TLGen_RequirementToContact>) res3;
																	for (int i = 0; i < Math.min(users2.size(), result.objects.size()); ++i) {
																		if (result.objects.get(i) instanceof TLGen_RequirementToContact_requirementToContactPremium) {
																			premiumBlockedUsers.add(users2.get(i).id);
																		}
																	}
																}
																showLimitSheet.run();
															}));
														}
													});
												}
											});
										}
										privateCall = null;

										NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.groupCallUpdated, 0L, groupCall.call.id, false);
									}
								}));
							}
							if (inviteUsers != null) {
								final String link = groupCall.call.invite_link;
								final int totalCount = inviteUsers.length;
								final AtomicInteger invitedCount = new AtomicInteger(0);
								final HashSet<Long> restrictedUsers = new HashSet<>();
								for (long userId : inviteUsers) {
									groupCall.addInvitedUser(userId);

									final TLMethod_phone_inviteConferenceCallParticipant req2 = new TLMethod_phone_inviteConferenceCallParticipant();
									req2.call = groupCall.getInputGroupCall();
									req2.user_id = MessagesController.getInstance(currentAccount).getInputUser(userId);
									req2.video = videoCall;
									ConnectionsManager.getInstance(currentAccount).sendRequest(req2, (res, err) -> {
										if (res instanceof TLGen_Updates) {
											final TLGen_Updates updates2 = (TLGen_Updates) res;
											MessagesController.getInstance(currentAccount).processUpdates(updates2, false);
											AndroidUtilities.runOnUIThread(() -> {
												int msg_id = 0;
												if (updates2.update instanceof TLGen_Update_updateNewMessage) {
													final TLGen_Update_updateNewMessage updateNewMessage = (TLGen_Update_updateNewMessage) updates2.update;
													if (updateNewMessage.message != null && updateNewMessage.message.action instanceof TLGen_MessageAction_messageActionConferenceCall) {
														msg_id = updateNewMessage.message.id;
													}
												} else if (updates2.update instanceof TLGen_Update_updateMessageID) {
													final TLGen_Update_updateMessageID u = (TLGen_Update_updateMessageID) updates2.update;
													msg_id = u.id;
												} else if (updates2.updates != null) {
													for (int i = 0; i < updates2.updates.size(); ++i) {
														final TLGen_Update u = updates2.updates.get(i);
														if (u instanceof TLGen_Update_updateNewMessage) {
															final TLGen_Update_updateNewMessage updateNewMessage = (TLGen_Update_updateNewMessage) u;
															if (updateNewMessage.message != null && updateNewMessage.message.action instanceof TLGen_MessageAction_messageActionConferenceCall) {
																msg_id = updateNewMessage.message.id;
																break;
															}
														} else if (u instanceof TLGen_Update_updateMessageID) {
															msg_id = ((TLGen_Update_updateMessageID) u).id;
															break;
														}
													}
												}
												if (groupCall != null && msg_id != 0) {
													groupCall.invitedUsersMessageIds.put(userId, ChatObject.Call.InvitedUser.make(msg_id));
													NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.groupCallUpdated, 0L, groupCall.call.id, false);
												}
											});
										} else if (err != null && "USER_PRIVACY_RESTRICTED".equalsIgnoreCase(err.text)) {
											restrictedUsers.add(userId);
										}
										if (invitedCount.incrementAndGet() == totalCount && !restrictedUsers.isEmpty()) {
											AndroidUtilities.runOnUIThread(() -> {
												final TLMethod_users_getRequirementsToContact req3 = new TLMethod_users_getRequirementsToContact();
												ArrayList<TLGen_User> users2 = new ArrayList<>();
												ArrayList<Long> premiumBlockedUsers = new ArrayList<>();
												ArrayList<Long> premiumInviteBlockedUsers = new ArrayList<>();
												for (long userId1 : restrictedUsers) {
													if (groupCall != null) {
														groupCall.removeInvitedUser(userId1);
													}
													users2.add(MessagesController.getInstance(currentAccount).getUser(userId1));
													req3.id.add(MessagesController.getInstance(currentAccount).getInputUser(userId1));
												}
												final Runnable showLimitSheet = () -> {
													BaseFragment fragment = LaunchActivity.getSafeLastFragment();
													if (fragment == null) return;
													final LimitReachedBottomSheet restricterdUsersBottomSheet = new LimitReachedBottomSheet(fragment, fragment.getContext(), LimitReachedBottomSheet.TYPE_CALL_RESTRICTED, currentAccount, new DarkBlueThemeResourcesProvider());
													restricterdUsersBottomSheet.setRestrictedUsers(null, users2, premiumBlockedUsers, premiumInviteBlockedUsers, link);
													restricterdUsersBottomSheet.show();
												};
												if (UserConfig.getInstance(currentAccount).isPremium()) {
													showLimitSheet.run();
												} else {
													ConnectionsManager.getInstance(currentAccount).sendRequest(req3, (res3, err3) -> AndroidUtilities.runOnUIThread(() -> {
														if (res3 instanceof Vector) {
															Vector<TLGen_RequirementToContact> result = (Vector<TLGen_RequirementToContact>) res3;
															for (int i = 0; i < Math.min(users2.size(), result.objects.size()); ++i) {
																if (result.objects.get(i) instanceof TLGen_RequirementToContact_requirementToContactPremium) {
																	premiumBlockedUsers.add(users2.get(i).id);
																}
															}
														}
														showLimitSheet.run();
													}));
												}
											});
										}
									});
								}
								inviteUsers = null;
								NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.groupCallUpdated, 0L, groupCall.call.id, false);
							}
						});
					} else {
						AndroidUtilities.runOnUIThread(() -> {
							if (!nmIsCurrentGroupJoin(nmJoinGeneration)) return;
							if ("JOIN_AS_PEER_INVALID".equals(error.text)) {
								hangUp(2);
							} else if ("GROUPCALL_SSRC_DUPLICATE_MUCH".equals(error.text)) {
								startConferenceGroupCall(false, CAPTURE_DEVICE_CAMERA, json, false);
							} else if (error.text.startsWith("CONF_WRITE_CHAIN_INVALID")) {
								stopSelf();
							} else if ("GROUPCALL_INVALID".equals(error.text)) {
								BaseFragment lastFragment = LaunchActivity.getSafeLastFragment();
								if (lastFragment != null) {
									BulletinFactory.of(lastFragment)
										.createSimpleBulletin(R.raw.linkbroken, LocaleController.getString(R.string.ConferenceClosed))
										.show()
										.hideAfterBottomSheet = false;
								}
								hangUp(0);
							} else {
								NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.needShowAlert, 6, error.text);
								hangUp(0);
							}
						});
					}
				});
			};
			if (reconnect) {
				conference.reset();
			}
			conference.requestLastBlock(() -> {
				if (conference == null) {
					return;
				}
				conference.generateAddSelfBlock();
				join.run();
				for (int a = 0; a < 2; ++a) {
					if (tgVoip[a] != null) {
						tgVoip[a].setConferenceCallId(conference.getCallId());
					}
				}
			});
		}
	}

	private final Runnable destroyConvertingRunnable = this::destroyConverting;
	private void destroyConverting() {
		AndroidUtilities.cancelRunOnUIThread(destroyConvertingRunnable);
		if (convertingVoip == null) return;

		FileLog.e("destroyConverting!!", new Exception());
		callStartTime = 0;
		StatsController.getInstance(currentAccount).incrementTotalCallsTime(getStatsNetworkType(), (int) (getCallDuration() / 1000) % 5);
		onTgVoipPreStop();
		Instance.FinalState state = convertingVoip.stop();
		updateTrafficStats(convertingVoip, state.trafficStats);
		onTgVoipStop(state);
		Instance.destroyInstance();
		convertingVoip = null;
		for (int a = 0; a < stateListeners.size(); a++) {
			StateListener l = stateListeners.get(a);
			l.onStateChanged(getCallState());
		}
		if (tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
			tgVoip[CAPTURE_DEVICE_CAMERA].setMuteMicrophone(micMute);
		}
	}

	private void startScreenCapture(int ssrc, String json) {
		if (getSharedInstance() != this || isCallEnded || groupCall == null) {
			return;
		}
		mySource[CAPTURE_DEVICE_SCREEN] = 0;
		final TLMethod_phone_joinGroupCallPresentation req = new TLMethod_phone_joinGroupCallPresentation();
		req.call = groupCall.getInputGroupCall();
		req.params = new TLGen_DataJSON();
		req.params.data = json;
		final int nmJoinGeneration = nmBeginPresentationJoin();
		ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
			if (!nmIsCurrentGroupJoin(nmJoinGeneration, true)) return;
			if (response != null) {
				TLGen_Updates updates = (TLGen_Updates) response;
				NmPreparedGroupParamsBatch nmPreparedParams = nmPrepareGroupParamsBatch(
						updates, true, nmJoinGeneration, true, "screen");
				if (nmPreparedParams == null) return;
				if (!nmPublishGroupUpdates(updates, nmPreparedParams,
						nmJoinGeneration, true, "screen")) return;
				TLGen_DataJSON nmPublishedScreenParams = nmPreparedParams.lastParams();
				AndroidUtilities.runOnUIThread(() -> {
					if (!nmIsCurrentGroupJoin(nmJoinGeneration, true)) return;
					mySource[CAPTURE_DEVICE_SCREEN] = ssrc;
					if (tgVoip[CAPTURE_DEVICE_SCREEN] != null) {
						long selfId = getSelfId();
						if (nmPublishedScreenParams != null) {
							final boolean[] payloadApplied = {false};
							boolean stateCurrent = ClientRelays.publish(
									nmPreparedParams.relayState, () -> {
										if (!nmIsCurrentGroupJoin(nmJoinGeneration, true)
												|| tgVoip[CAPTURE_DEVICE_SCREEN] == null) return;
										tgVoip[CAPTURE_DEVICE_SCREEN].setJoinResponsePayload(
												nmPublishedScreenParams.data);
										payloadApplied[0] = true;
									});
							if (!stateCurrent || !payloadApplied[0]) {
								nmAbortGroupRelay("screen relay state changed before native publication",
										nmJoinGeneration, true);
								return;
							}
						}
						for (int a = 0, N = updates.updates.size(); a < N; a++) {
							TLGen_Update update = updates.updates.get(a);
							if (update instanceof TLGen_Update_updateGroupCallParticipants) {
								TLGen_Update_updateGroupCallParticipants updateGroupCallParticipants = (TLGen_Update_updateGroupCallParticipants) update;
								for (int b = 0, N2 = updateGroupCallParticipants.participants.size(); b < N2; b++) {
									TLGen_GroupCallParticipant participant = updateGroupCallParticipants.participants.get(b);
									if (MessageObject.getPeerId(participant.peer) == selfId) {
										if (participant.presentation != null) {
											if ((participant.presentation.flags & 2) != 0) {
												mySource[CAPTURE_DEVICE_SCREEN] = participant.presentation.audio_source;
											} else {
												for (int c = 0, N3 = participant.presentation.source_groups.size(); c < N3; c++) {
													TLGen_GroupCallParticipantVideoSourceGroup sourceGroup = participant.presentation.source_groups.get(c);
													if (sourceGroup.sources.size() > 0) {
														mySource[CAPTURE_DEVICE_SCREEN] = sourceGroup.sources.get(0);
													}
												}
											}
										}
										break;
									}
								}
							}
						}
					}
					startGroupCheckShortpoll();
				});
			} else {
				AndroidUtilities.runOnUIThread(() -> {
					if (!nmIsCurrentGroupJoin(nmJoinGeneration, true)) return;
					if ("GROUPCALL_VIDEO_TOO_MUCH".equals(error.text)) {
						groupCall.reloadGroupCall();
					} else if ("JOIN_AS_PEER_INVALID".equals(error.text)) {
						if (chat != null) {
							TLGen_ChatFull chatFull = MessagesController.getInstance(currentAccount).getChatFull(chat.id);
							if (chatFull != null) {
								if (chatFull instanceof TLGen_ChatFull_chatFull) {
									chatFull.flags &= ~32768;
								} else {
									chatFull.flags &= ~67108864;
								}
								chatFull.groupcall_default_join_as = null;
								JoinCallAlert.resetCache();
							}
						}
						hangUp(2);
					} else if ("GROUPCALL_SSRC_DUPLICATE_MUCH".equals(error.text)) {
						createGroupInstance(CAPTURE_DEVICE_SCREEN, false, false);
					} else {
						if ("GROUPCALL_INVALID".equals(error.text) && chat != null) {
							MessagesController.getInstance(currentAccount).loadFullChat(chat.id, 0, true);
						}
					}
				});
			}
		});
	}

	private Runnable shortPollRunnable;
	private int checkRequestId;

	private void startGroupCheckShortpoll() {
		if (shortPollRunnable != null || sharedInstance == null || groupCall == null || (mySource[CAPTURE_DEVICE_CAMERA] == 0 && mySource[CAPTURE_DEVICE_SCREEN] == 0 && !(groupCall.call != null && groupCall.call.rtmp_stream))) {
			return;
		}
		AndroidUtilities.runOnUIThread(shortPollRunnable = () -> {
			if (shortPollRunnable == null || sharedInstance == null || groupCall == null || (mySource[CAPTURE_DEVICE_CAMERA] == 0 && mySource[CAPTURE_DEVICE_SCREEN] == 0 && !(groupCall.call != null && groupCall.call.rtmp_stream))) {
				return;
			}
			TLMethod_phone_checkGroupCall req = new TLMethod_phone_checkGroupCall();
			if (groupCall.getInputGroupCall(true) != null) {
				req.call = groupCall.getInputGroupCall(true);
			} else {
				req.call = groupCall.getInputGroupCall(false);
			}
			for (int a = 0; a < mySource.length; a++) {
				if (mySource[a] != 0) {
					req.sources.add(mySource[a]);
				}
			}
			checkRequestId = ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
				if (shortPollRunnable == null || sharedInstance == null || groupCall == null) {
					return;
				}
				if (conference != null && error != null && "GROUPCALL_INVALID".equalsIgnoreCase(error.text) && groupCall.getInputGroupCall(true) != null && groupCall.getInputGroupCall(false) != null) {
					TLMethod_phone_getGroupCall req2 = new TLMethod_phone_getGroupCall();
					req2.call = groupCall.getInputGroupCall(false);
					ConnectionsManager.getInstance(currentAccount).sendRequest(req2, (response2, error2) -> AndroidUtilities.runOnUIThread(() -> {
						if (shortPollRunnable == null || sharedInstance == null || groupCall == null) {
							return;
						}
						if (response2 instanceof TLGen_phone_GroupCall) {
							final TLGen_phone_GroupCall r = (TLGen_phone_GroupCall) response2;
							MessagesController.getInstance(currentAccount).putUsers(r.users, false);
							MessagesController.getInstance(currentAccount).putChats(r.chats, false);

							groupCall.setCall(AccountInstance.getInstance(currentAccount), 0, r.call);
							groupCall.loadMembers(true);

							shortPollRunnable = null;
							checkRequestId = 0;
							startGroupCheckShortpoll();
						} else if (error2 != null && "GROUPCALL_INVALID".equalsIgnoreCase(error2.text)) {
							stopSelf();
						}
					}));
					return;
				}
				shortPollRunnable = null;
				checkRequestId = 0;
				boolean recreateCamera = false;
				boolean recreateScreenCapture = false;
				if (response instanceof Vector) {
					Vector vector = (Vector) response;
					ArrayList<Integer> res = vector.toIntArray();
					if (mySource[CAPTURE_DEVICE_CAMERA] != 0 && req.sources.contains(mySource[CAPTURE_DEVICE_CAMERA])) {
						if (!res.contains(mySource[CAPTURE_DEVICE_CAMERA])) {
							recreateCamera = true;
						}
					}
					if (mySource[CAPTURE_DEVICE_SCREEN] != 0 && req.sources.contains(mySource[CAPTURE_DEVICE_SCREEN])) {
						if (!res.contains(mySource[CAPTURE_DEVICE_SCREEN])) {
							recreateScreenCapture = true;
						}
					}
				} else if (error != null && error.code == 400) {
					recreateCamera = true;
					if (mySource[CAPTURE_DEVICE_SCREEN] != 0 && req.sources.contains(mySource[CAPTURE_DEVICE_SCREEN])) {
						recreateScreenCapture = true;
					}
				}
				if (recreateCamera) {
					createGroupInstance(CAPTURE_DEVICE_CAMERA, false, false);
				}
				if (recreateScreenCapture) {
					createGroupInstance(CAPTURE_DEVICE_SCREEN, false, false);
				}
				if (mySource[CAPTURE_DEVICE_SCREEN] != 0 || mySource[CAPTURE_DEVICE_CAMERA] != 0 || (groupCall.call != null && groupCall.call.rtmp_stream)) {
					startGroupCheckShortpoll();
				}
			}));
		}, 4000);
	}

	private void cancelGroupCheckShortPoll() {
		if (mySource[CAPTURE_DEVICE_SCREEN] != 0 || mySource[CAPTURE_DEVICE_CAMERA] != 0) {
			return;
		}
		if (checkRequestId != 0) {
			ConnectionsManager.getInstance(currentAccount).cancelRequest(checkRequestId, false);
			checkRequestId = 0;
		}
		if (shortPollRunnable != null) {
			AndroidUtilities.cancelRunOnUIThread(shortPollRunnable);
			shortPollRunnable = null;
		}
	}

	public static class RequestedParticipant {
		public int audioSsrc;
		public long userId;
		public TLGen_GroupCallParticipant participant;

		public RequestedParticipant(TLGen_GroupCallParticipant p, int ssrc) {
			participant = p;
			audioSsrc = ssrc;
			userId = p == null ? 0 : DialogObject.getPeerDialogId(p.peer);
		}
	}

	private void broadcastUnknownParticipants(long taskPtr, int[] unknown) {
		if (groupCall == null || tgVoip[CAPTURE_DEVICE_CAMERA] == null) {
			return;
		}
		long selfId = getSelfId();
		ArrayList<RequestedParticipant> participants = null;
		for (int a = 0, N = unknown.length; a < N; a++) {
			TLGen_GroupCallParticipant p = groupCall.participantsBySources.get(unknown[a]);
			if (p == null) {
				p = groupCall.participantsByVideoSources.get(unknown[a]);
				if (p == null) {
					p = groupCall.participantsByPresentationSources.get(unknown[a]);
				}
			}
			if (p == null || MessageObject.getPeerId(p.peer) == selfId || p.source == 0) {
				continue;
			}
			if (participants == null) {
				participants = new ArrayList<>();
			}
			participants.add(new RequestedParticipant(p, unknown[a]));
		}
		if (participants != null) {
			tgVoip[CAPTURE_DEVICE_CAMERA].onMediaDescriptionAvailable(taskPtr, participants.toArray(new RequestedParticipant[0]));

			for (int a = 0, N = participants.size(); a < N; a++) {
				RequestedParticipant p = participants.get(a);
				if (p.participant.muted_by_you) {
					tgVoip[CAPTURE_DEVICE_CAMERA].setVolume(p.audioSsrc, 0);
				} else {
					tgVoip[CAPTURE_DEVICE_CAMERA].setVolume(p.audioSsrc, ChatObject.getParticipantVolume(p.participant) / 10000.0);
				}
			}
		}
	}

	private void createFirstGroupInstance() {
		if (isRtmpStreamCall()) {
			createGroupInstance(CAPTURE_DEVICE_CAMERA, false, true);
			return;
		}
		OpusDred.whenReadyForGroupCall(currentAccount, () -> {
			if (sharedInstance != this || tgVoip[CAPTURE_DEVICE_CAMERA] != null || currentState == STATE_ENDED || currentState == STATE_HANGING_UP) {
				return;
			}
			createGroupInstance(CAPTURE_DEVICE_CAMERA, false, true);
		});
	}

	private boolean nmGroupRelayRequired() {
		return ClientRelays.capture().required;
	}

	private int nmBeginGroupJoin() {
		int generation = nmGroupJoinGeneration.incrementAndGet();
		nmCameraParamsBatch = null;
		if (nmGroupRelayRequired()) {
			myParams = null;
		}
		return generation;
	}

	private int nmBeginPresentationJoin() {
		return nmPresentationJoinGeneration.incrementAndGet();
	}

	private boolean nmIsCurrentGroupJoin(int generation) {
		return nmIsCurrentGroupJoin(generation, false);
	}

	private boolean nmIsCurrentGroupJoin(int generation, boolean presentation) {
		AtomicInteger current = presentation
				? nmPresentationJoinGeneration : nmGroupJoinGeneration;
		return generation == current.get() && getSharedInstance() == this && !isCallEnded;
	}

	private void nmAbortGroupRelay(String reason, int generation, boolean presentation) {
		if (!nmIsCurrentGroupJoin(generation, presentation)) return;
		myParams = null;
		ClientRelays.log("group relay required; aborting join: " + reason);
		AndroidUtilities.runOnUIThread(() -> {
			if (nmIsCurrentGroupJoin(generation, presentation)) {
				myParams = null;
				nmCameraParamsBatch = null;
				AtomicInteger current = presentation
						? nmPresentationJoinGeneration : nmGroupJoinGeneration;
				current.compareAndSet(generation, generation + 1);
				hangUp(0);
			}
		});
	}

	private static final class NmPreparedGroupParams {
		final TLGen_Update_updateGroupCallConnection update;
		final TLGen_DataJSON params;

		NmPreparedGroupParams(TLGen_Update_updateGroupCallConnection update,
				TLGen_DataJSON params) {
			this.update = update;
			this.params = params;
		}
	}

	private static final class NmPreparedGroupParamsBatch {
		final ArrayList<NmPreparedGroupParams> prepared = new ArrayList<>();
		final ArrayList<TLGen_Update_updateGroupCallConnection> suppressed = new ArrayList<>();
		final ClientRelays.State relayState;
		final boolean presentation;
		final int generation;
		int relevantUpdates;

		NmPreparedGroupParamsBatch(ClientRelays.State relayState,
				boolean presentation, int generation) {
			this.relayState = relayState;
			this.presentation = presentation;
			this.generation = generation;
		}

		TLGen_DataJSON lastParams() {
			return prepared.isEmpty() ? null : prepared.get(prepared.size() - 1).params;
		}
	}

	private NmPreparedGroupParamsBatch nmPrepareGroupParamsBatch(TLGen_Updates updates,
			boolean presentation, int generation, boolean presentationGeneration,
			String path) {
		if (!nmIsCurrentGroupJoin(generation, presentationGeneration)) return null;
		ClientRelays.State relayState = ClientRelays.capture();
		NmPreparedGroupParamsBatch batch = new NmPreparedGroupParamsBatch(
				relayState, presentation, generation);
		long deadline = relayState.required
				? android.os.SystemClock.elapsedRealtime() + 1000 : 0;

		for (TLGen_Update_updateGroupCallConnection update
				: findUpdates(updates, TLGen_Update_updateGroupCallConnection.class)) {
			if (update.presentation != presentation) {
				if (relayState.required) batch.suppressed.add(update);
				continue;
			}
			batch.relevantUpdates++;
			TLGen_DataJSON serverParams = update.params;
			if (serverParams == null) {
				if (relayState.required) {
					nmAbortGroupRelay(path + " join response has no transport params",
							generation, presentationGeneration);
					return null;
				}
				continue;
			}

			String payload = serverParams.data;
			if (relayState.required) {
				payload = nmRelayGroupParams(payload, deadline, presentation);
				if (payload == null) {
					nmAbortGroupRelay(path + " connection update batch could not be relayed",
							generation, presentationGeneration);
					return null;
				}
			}
			if (!nmIsCurrentGroupJoin(generation, presentationGeneration)) return null;
			ClientRelays.State now = ClientRelays.capture();
			if (now.generation != relayState.generation
					|| now.required != relayState.required) {
				nmAbortGroupRelay(path + " relay state changed during batch preparation",
						generation, presentationGeneration);
				return null;
			}
			TLGen_DataJSON published = new TLGen_DataJSON();
			published.data = payload;
			batch.prepared.add(new NmPreparedGroupParams(update, published));
		}

		if (relayState.required && batch.relevantUpdates == 0) {
			nmAbortGroupRelay(path + " join response omitted relay transport",
					generation, presentationGeneration);
			return null;
		}
		return batch;
	}

	private boolean nmPublishGroupUpdates(TLGen_Updates updates,
			NmPreparedGroupParamsBatch batch, int generation,
			boolean presentationGeneration, String path) {
		if (batch == null || !nmIsCurrentGroupJoin(generation, presentationGeneration)) {
			return false;
		}
		final boolean[] applied = {false};
		boolean current = ClientRelays.publish(batch.relayState, () -> {
			if (!nmIsCurrentGroupJoin(generation, presentationGeneration)) return;
			for (NmPreparedGroupParams prepared : batch.prepared) {
				prepared.update.params = prepared.params;
			}
			if (batch.relayState.required && !batch.suppressed.isEmpty()) {
				updates.updates.removeAll(batch.suppressed);
			}
			if (!batch.presentation && batch.lastParams() != null) {
				myParams = batch.lastParams();
				nmCameraParamsBatch = batch;
			}
			MessagesController.getInstance(currentAccount).processUpdates(updates, false);
			applied[0] = true;
		});
		if (current && applied[0]) return true;

		ClientRelays.State now = ClientRelays.capture();
		String reason = !batch.relayState.required && now.required
				? path + " direct transport rejected after relay enable"
				: path + " relay state changed before transport publication";
		nmAbortGroupRelay(reason, generation, presentationGeneration);
		return false;
	}

	private boolean nmApplyCameraParams(NmPreparedGroupParamsBatch batch, boolean streaming) {
		if (batch == null || batch != nmCameraParamsBatch
				|| !nmIsCurrentGroupJoin(batch.generation)) return false;
		final boolean[] applied = {false};
		boolean current = ClientRelays.publish(batch.relayState, () -> {
			if (batch != nmCameraParamsBatch || !nmIsCurrentGroupJoin(batch.generation)) return;
			if (streaming) {
				final boolean isRtmpStream = groupCall.call != null && groupCall.call.rtmp_stream;
				if (tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
					tgVoip[CAPTURE_DEVICE_CAMERA].prepareForStream(isRtmpStream);
				}
				if (isRtmpStream) {
					startRtmpStreamPlayer();
					if (tgVoip[CAPTURE_DEVICE_CAMERA] == null) {
						AndroidUtilities.runOnUIThread(() -> {
							if (batch == nmCameraParamsBatch && nmIsCurrentGroupJoin(batch.generation)
									&& isRtmpStreamCall() && tgVoip[CAPTURE_DEVICE_CAMERA] == null) {
								updateConnectionState(CAPTURE_DEVICE_CAMERA, 1, false);
							}
						});
					}
				} else if (broadcastListenerRejoining && broadcastListenerSession != null) {
					broadcastListenerRejoining = false;
					broadcastListenerSession.rejoined();
				}
			} else if (tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
				tgVoip[CAPTURE_DEVICE_CAMERA].setJoinResponsePayload(batch.lastParams().data);
			} else {
				FileLog.e("engine-free stream answered with rtc");
				return;
			}
			applied[0] = true;
		});
		if (current && applied[0]) return true;
		nmAbortGroupRelay("camera relay state changed before native publication", batch.generation, false);
		return false;
	}

	private String nmRelayGroupParams(String data, long deadline, boolean presentation) {
		if (data == null) return null;
		try {
			org.json.JSONTokener tokener = new org.json.JSONTokener(data);
			org.json.JSONObject o = new org.json.JSONObject(tokener);
			if (Boolean.TRUE.equals(o.opt("stream"))) {
				if (presentation || o.has("transport")
						|| o.has("rtmp") && !(o.opt("rtmp") instanceof Boolean)
						|| tokener.nextClean() != 0) return null;
				return data;
			}
			org.json.JSONObject transport = o.optJSONObject("transport");
			org.json.JSONArray cands = transport != null ? transport.optJSONArray("candidates") : null;
			if (cands == null) return null;
			int rewritten = 0;
			int suppressed = 0;
			for (int i = 0; i < cands.length(); i++) {
				if (android.os.SystemClock.elapsedRealtime() >= deadline) {
					while (cands.length() > i) {
						cands.remove(cands.length() - 1);
						suppressed++;
					}
					break;
				}
				org.json.JSONObject c = cands.optJSONObject(i);
				if (c == null) { cands.remove(i--); suppressed++; continue; }
				String cip = c.optString("ip");
				if (!"udp".equalsIgnoreCase(c.optString("protocol", "udp"))) {
					cands.remove(i--);
					suppressed++;
					continue;
				}
				String relayTarget = ClientRelays.target(cip);
				if (relayTarget == null) {
					cands.remove(i--);
					suppressed++;
					continue;
				}
				int cport;
				try { cport = Integer.parseInt(c.optString("port")); }
				catch (Exception e) { cands.remove(i--); suppressed++; continue; }
				if (cport <= 0 || cport > 65535) { cands.remove(i--); suppressed++; continue; }
				ClientRelays.Endpoint relay = null;
				int remainingMs = (int) (deadline - android.os.SystemClock.elapsedRealtime());
				if (remainingMs > 0) {
					try {
						relay = ClientRelays.allocate(relayTarget, cport,
								currentAccount, remainingMs);
					} catch (Exception e) {
					}
				}
				if (relay == null || TextUtils.isEmpty(relay.host) || relay.port <= 0 || relay.port > 65535
						|| android.os.SystemClock.elapsedRealtime() >= deadline) {
					ClientRelays.log("group relay allocation failed for " + cip + ":" + cport);
					cands.remove(i--);
					suppressed++;
					continue;
				}
				String relayIp = relay.host;
				c.put("ip", relayIp);
				c.put("port", String.valueOf(relay.port));
				rewritten++;
				ClientRelays.log("group RELAY candidate " + cip + ":" + cport + " -> " + relayIp + ":" + relay.port);
			}
			if (rewritten == 0) return null;
			ClientRelays.log("group join-response relayed=" + rewritten
					+ " suppressedDirect=" + suppressed);
			return o.toString();
		} catch (Exception e) {
			ClientRelays.log("group relay rewrite failed; aborting join: " + e);
			return null;
		}
	}

	private void createGroupInstance(int type, boolean switchAccount, boolean isFirst) {
		if (isCallEnded || sharedInstance != this) return;
		if (type == CAPTURE_DEVICE_CAMERA) {
			nmGroupJoinGeneration.incrementAndGet();
			nmCameraParamsBatch = null;
			myParams = null;
		} else {
			nmPresentationJoinGeneration.incrementAndGet();
		}
		if (switchAccount) {
			mySource[type] = 0;
			if (type == CAPTURE_DEVICE_CAMERA) {
				switchingAccount = switchAccount;
			}
		}
		cancelGroupCheckShortPoll();
		if (type == CAPTURE_DEVICE_CAMERA) {
			wasConnected = false;
		} else if (!wasConnected) {
			reconnectScreenCapture = true;
			return;
		}
		if (type == CAPTURE_DEVICE_CAMERA && tgVoip[type] == null && isRtmpStreamCall()) {
			final int ssrc = (Utilities.random.nextInt() & 0x7fffffff) | 1;
			startGroupCall(ssrc, "{\"fingerprints\": [], \"ufrag\": \"\", \"pwd\": \"\", \"ssrc\": " + ssrc + ", \"ssrc-groups\": []}", true);
			return;
		}
		boolean created = false;
		if (tgVoip[type] == null) {
			created = true;
			final String logId;
			if (groupCall != null) {
				logId = "" + groupCall.call.id;
			} else if (joinConference instanceof TLGen_InputGroupCall_inputGroupCallSlug) {
				logId = joinConference.slug;
			} else if (joinConference instanceof TLGen_InputGroupCall_inputGroupCall) {
				logId = "" + joinConference.id;
			} else {
				logId = "0";
			}
			final boolean[] first = new boolean[] { isFirst };
			final String logFilePath = BuildVars.DEBUG_VERSION ? VoIPHelper.getLogFilePath("voip_" + type + "_" + logId) : VoIPHelper.getLogFilePath(logId, false);
			tgVoip[type] = NativeInstance.makeGroup(logFilePath, captureDevice[type], type == CAPTURE_DEVICE_SCREEN, type == CAPTURE_DEVICE_CAMERA && SharedConfig.noiseSupression, (ssrc, json) -> {
				if (type == CAPTURE_DEVICE_CAMERA) {
					if (conference != null) {
						startConferenceGroupCall(false, ssrc, json, !first[0]);
					} else {
						startGroupCall(ssrc, json, true);
					}
					first[0] = false;
				} else {
					startScreenCapture(ssrc, json);
				}
			}, (uids, levels, voice) -> {
				if (sharedInstance == null || groupCall == null || type != CAPTURE_DEVICE_CAMERA) {
					return;
				}
				groupCall.processVoiceLevelsUpdate(uids, levels, voice);
				float maxAmplitude = 0;
				boolean hasOther = false;
				for (int a = 0; a < uids.length; a++) {
					if (uids[a] == 0) {
						if (chat != null && lastTypingTimeSend < SystemClock.uptimeMillis() - 5000 && levels[a] > 0.1f && voice[a]) {
							lastTypingTimeSend = SystemClock.uptimeMillis();
							TLMethod_messages_setTyping req = new TLMethod_messages_setTyping();
							req.action = new TLGen_SendMessageAction_speakingInGroupCallAction();
							req.peer = MessagesController.getInputPeer(chat);
							ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {

							});
						}
						NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.webRtcMicAmplitudeEvent, levels[a]);
						continue;
					}
					hasOther = true;
					maxAmplitude = Math.max(maxAmplitude, levels[a]);
				}
				if (hasOther) {
					NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.webRtcSpeakerAmplitudeEvent, maxAmplitude);
					if (audioLevelsCallback != null) {
						audioLevelsCallback.run(uids, levels, voice);
					}
				}
			}, (taskPtr, unknown) -> {
				if (sharedInstance == null || groupCall == null || type != CAPTURE_DEVICE_CAMERA) {
					return;
				}
				groupCall.processUnknownVideoParticipants(unknown, (ssrcs) -> {
					if (sharedInstance == null || groupCall == null) {
						return;
					}
					broadcastUnknownParticipants(taskPtr, unknown);
				});
			}, conference != null, groupCall != null && groupCall.call != null && groupCall.call.rtmp_stream ? CallAudioDevice.getMediaMode() : CallAudioDevice.getMode(currentAccount), GroupCallEngine.isReference(currentAccount),
				type == CAPTURE_DEVICE_SCREEN ? OpusDred.GroupSettings.NONE : OpusDred.forGroupCall(currentAccount));
			tgVoip[type].setOnStateUpdatedListener((state, inTransition) -> updateConnectionState(type, state, inTransition));
			if (type == CAPTURE_DEVICE_CAMERA) {
				tgVoip[type].setBroadcastStateCallback((playing, isUnified) -> AndroidUtilities.runOnUIThread(() -> onBroadcastStateChanged(playing, isUnified)));
			}
		}
		tgVoip[type].resetGroupInstance(!created, false);
		if (conference != null && conference.getCallId() != -1) {
			tgVoip[type].setConferenceCallId(conference.getCallId());
		}
		if (type == CAPTURE_DEVICE_CAMERA) {
			dispatchStateChanged(STATE_WAIT_INIT);
		}
	}


	private void updateConnectionState(int type, int state, boolean inTransition) {
		if (type != CAPTURE_DEVICE_CAMERA) {
			return;
		}
		dispatchStateChanged(state == 1 || switchingStream ? STATE_ESTABLISHED : STATE_RECONNECTING);
		if (switchingStream && (state == 0 || state == 1 && inTransition)) {
			AndroidUtilities.runOnUIThread(switchingStreamTimeoutRunnable = () -> {
				if (switchingStreamTimeoutRunnable == null) {
					return;
				}
				switchingStream = false;
				updateConnectionState(type, 0, true);
				switchingStreamTimeoutRunnable = null;
			}, 3000);
		}
		if (state == 0) {
			startGroupCheckShortpoll();
			if (playedConnectedSound && spPlayId == 0 && !switchingStream && !switchingAccount) {
				postSound(() -> {
					if (spPlayId != 0) {
						soundPool.stop(spPlayId);
					}
					spPlayId = soundPool.play(spVoiceChatConnecting, 1.0f, 1.0f, 0, -1, 1);
				});
			}
		} else {
			cancelGroupCheckShortPoll();
			if (!inTransition) {
				switchingStream = false;
				switchingAccount = false;
			}
			if (switchingStreamTimeoutRunnable != null) {
				AndroidUtilities.cancelRunOnUIThread(switchingStreamTimeoutRunnable);
				switchingStreamTimeoutRunnable = null;
			}
			if (playedConnectedSound) {
				postSound(() -> {
					if (spPlayId != 0) {
						soundPool.stop(spPlayId);
						spPlayId = 0;
					}
				});
				if (connectingSoundRunnable != null) {
					AndroidUtilities.cancelRunOnUIThread(connectingSoundRunnable);
					connectingSoundRunnable = null;
				}
			} else {
				playConnectedSound();
			}
			if (!wasConnected) {
				wasConnected = true;
				if (reconnectScreenCapture) {
					createGroupInstance(CAPTURE_DEVICE_SCREEN, false, true);
					reconnectScreenCapture = false;
				}
				NativeInstance instance = tgVoip[CAPTURE_DEVICE_CAMERA];
				if (instance != null) {
					if (!micMute) {
						instance.setMuteMicrophone(false);
					}
				}
				setParticipantsVolume();
			}
		}
	}

	public void setParticipantsVolume() {
		NativeInstance instance = tgVoip[CAPTURE_DEVICE_CAMERA];
		if (instance != null) {
			for (int a = 0, N = groupCall.participants.size(); a < N; a++) {
				TLGen_GroupCallParticipant participant = groupCall.participants.valueAt(a);
				if (participant.self || participant.source == 0 || !participant.can_self_unmute && participant.muted) {
					continue;
				}
				if (participant.muted_by_you) {
					setParticipantVolume(participant, 0);
				} else {
					setParticipantVolume(participant, ChatObject.getParticipantVolume(participant));
				}
			}
		}
	}

	public void setParticipantVolume(TLGen_GroupCallParticipant participant, int volume) {
		if (tgVoip[CAPTURE_DEVICE_CAMERA] == null) {
			if (rtmpStreamPlayer != null) {
				rtmpStreamPlayer.setVolume(volume / 10000f);
			}
			return;
		}
		tgVoip[CAPTURE_DEVICE_CAMERA].setVolume(participant.source, volume / 10000.0);
		if (participant.presentation != null && participant.presentation.audio_source != 0) {
			tgVoip[CAPTURE_DEVICE_CAMERA].setVolume(participant.presentation.audio_source, volume / 10000.0);
		}
	}

	public boolean isSwitchingStream() {
		return switchingStream;
	}

	private Instance.Endpoint[] nmBuildPrivateEndpoints(ArrayList<TLGen_PhoneConnection> connections,
			boolean forceTcp, boolean useVoipBypass) {
		final int endpointType = forceTcp ? Instance.ENDPOINT_TYPE_TCP_RELAY : Instance.ENDPOINT_TYPE_UDP_RELAY;
		final Instance.Endpoint[] endpoints = new Instance.Endpoint[connections.size()];
		ArrayList<Long> reflectorIds = new ArrayList<>();
		final long deadline = android.os.SystemClock.elapsedRealtime() + 600;
		for (int i = 0; i < endpoints.length; i++) {
			final TLGen_PhoneConnection connection = connections.get(i);
			String ip = connection.ip;
			String ipv6 = connection.ipv6;
			int port = connection.port;
			if (useVoipBypass) {
				String target = ClientRelays.target(ip);
				if (target == null) target = ClientRelays.target(ipv6);
				ClientRelays.Endpoint relay = null;
				if (!forceTcp && !connection.tcp && target != null) {
					relay = ClientRelays.allocate(target, port,
							currentAccount, (int) (deadline - android.os.SystemClock.elapsedRealtime()));
				}
				if (relay == null) {
					ip = "";
					ipv6 = "";
					port = 0;
				} else {
					ip = relay.host.indexOf(':') >= 0 ? "" : relay.host;
					ipv6 = relay.host.indexOf(':') >= 0 ? relay.host : "";
					port = relay.port;
				}
			}
			endpoints[i] = new Instance.Endpoint(connection instanceof TLGen_PhoneConnection_phoneConnectionWebrtc,
					connection.id, ip, ipv6, port, endpointType, connection.peer_tag,
					connection.turn, connection.stun, connection.username, connection.password, connection.tcp);
			if (connection instanceof TLGen_PhoneConnection_phoneConnection) {
				reflectorIds.add(connection.id);
			}
		}
		if (!reflectorIds.isEmpty()) {
			Collections.sort(reflectorIds);
			HashMap<Long, Integer> reflectorIdMapping = new HashMap<>();
			for (int i = 0; i < reflectorIds.size(); i++) {
				reflectorIdMapping.put(reflectorIds.get(i), i + 1);
			}
			for (Instance.Endpoint endpoint : endpoints) {
				endpoint.reflectorId = reflectorIdMapping.getOrDefault(endpoint.id, 0);
			}
		}
		return endpoints;
	}

	private Instance.Proxy nmCallProxy(SharedPreferences preferences) {
		if (preferences.getBoolean("proxy_enabled", false) && preferences.getBoolean("proxy_enabled_calls", false)) {
			final org.telegram.utils.proxy.ProxySettings settings = org.telegram.utils.proxy.ProxySettings.fromSharedPreferences(preferences);
			if (settings.isValid() && settings.getType() == org.telegram.utils.proxy.ProxySettings.Type.SOCKS5) {
				return new Instance.Proxy(settings.getAddress(), settings.getPort(), settings.getUser(), settings.getPassword());
			}
		}
		return null;
	}

	private boolean nmIsCurrentPrivateCall(long callId, int generation) {
		return sharedInstance == this && !isCallEnded && groupCall == null
				&& currentState != STATE_HANGING_UP && currentState != STATE_ENDED && currentState != STATE_BUSY
				&& privateCall != null && privateCall.id == callId
				&& nmPrivateCallGeneration.get() == generation;
	}

	private void nmCancelPrivateCallPreparation() {
		nmPrivateCallGeneration.incrementAndGet();
		NmPendingPrivateCall pending = nmPendingPrivateCall;
		nmPendingPrivateCall = null;
		if (pending != null) {
			pending.signaling.clear();
			pending.signalingBytes = 0;
			pending.signalingPackets = 0;
		}
	}

	private boolean nmFlushPendingPrivateSignaling(long callId, int generation) {
		NmPendingPrivateCall pending = nmPendingPrivateCall;
		NativeInstance instance = tgVoip[CAPTURE_DEVICE_CAMERA];
		if (pending == null || pending.callId != callId || pending.generation != generation) return false;
		if (!nmIsCurrentPrivateCall(callId, generation)) {
			nmCancelPrivateCallPreparation();
			return false;
		}
		if (instance == null || instance.isGroup()) {
			callFailed();
			return false;
		}
		while (!pending.signaling.isEmpty()) {
			if (nmPendingPrivateCall != pending || !nmIsCurrentPrivateCall(callId, generation)
					|| tgVoip[CAPTURE_DEVICE_CAMERA] != instance) {
				if (nmPendingPrivateCall == pending) nmCancelPrivateCallPreparation();
				return false;
			}
			instance.onSignalingDataReceive(pending.signaling.removeFirst());
		}
		if (nmPendingPrivateCall != pending || !nmIsCurrentPrivateCall(callId, generation)
				|| tgVoip[CAPTURE_DEVICE_CAMERA] != instance) {
			if (nmPendingPrivateCall == pending) nmCancelPrivateCallPreparation();
			return false;
		}
		nmPendingPrivateCall = null;
		pending.signalingBytes = 0;
		pending.signalingPackets = 0;
		return true;
	}

	private void initiateActualEncryptedCall() {
		if (sharedInstance != this || isCallEnded || privateCall == null || groupCall != null) return;
		if (currentState == STATE_HANGING_UP || currentState == STATE_ENDED || currentState == STATE_BUSY) return;
		if (nmPendingPrivateCall != null && nmIsCurrentPrivateCall(nmPendingPrivateCall.callId, nmPendingPrivateCall.generation)) return;
		if (timeoutRunnable != null) {
			AndroidUtilities.cancelRunOnUIThread(timeoutRunnable);
			timeoutRunnable = null;
		}
		final long callId = privateCall.id;
		nmCancelPrivateCallPreparation();
		final int generation = nmPrivateCallGeneration.get();
		nmPendingPrivateCall = new NmPendingPrivateCall(callId, generation);
		final ClientRelays.State relayState = ClientRelays.capture();
		final boolean forceTcp = MessagesController.getGlobalMainSettings().getBoolean("dbg_force_tcp_in_calls", false);
		final ArrayList<TLGen_PhoneConnection> connections = new ArrayList<>(privateCall.connections);
		Runnable prepare = () -> {
			if (!nmIsCurrentPrivateCall(callId, generation)) {
				AndroidUtilities.runOnUIThread(() -> {
					if (nmPendingPrivateCall != null && nmPendingPrivateCall.callId == callId
							&& nmPendingPrivateCall.generation == generation) nmCancelPrivateCallPreparation();
				});
				return;
			}
			try {
				Instance.Endpoint[] endpoints = nmBuildPrivateEndpoints(connections, forceTcp, relayState.required);
				if (relayState.required) {
					AndroidUtilities.runOnUIThread(() -> initiateActualEncryptedCall(callId, generation, relayState, endpoints, forceTcp));
				} else {
					initiateActualEncryptedCall(callId, generation, relayState, endpoints, forceTcp);
				}
			} catch (Exception error) {
				AndroidUtilities.runOnUIThread(() -> {
					if (nmIsCurrentPrivateCall(callId, generation)) callFailed();
				});
			}
		};
		if (relayState.required) {
			Utilities.globalQueue.postRunnable(prepare);
		} else {
			prepare.run();
		}
	}

	private void initiateActualEncryptedCall(long callId, int generation,
			ClientRelays.State relayState, Instance.Endpoint[] endpoints, boolean forceTcp) {
		if (!nmIsCurrentPrivateCall(callId, generation)) {
			if (nmPendingPrivateCall != null && nmPendingPrivateCall.callId == callId
					&& nmPendingPrivateCall.generation == generation) nmCancelPrivateCallPreparation();
			return;
		}
		if (relayState.required) {
			boolean usable = false;
			for (Instance.Endpoint endpoint : endpoints) {
				if (endpoint.port > 0) usable = true;
			}
			if (!usable) {
				callFailed();
				return;
			}
		}
		if (timeoutRunnable != null) {
			AndroidUtilities.cancelRunOnUIThread(timeoutRunnable);
			timeoutRunnable = null;
		}
		try {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("InitCall: keyID=" + keyFingerprint);
			}
			SharedPreferences nprefs = MessagesController.getNotificationsSettings(currentAccount);
			Set<String> set = nprefs.getStringSet("calls_access_hashes", null);
			HashSet<String> hashes;
			if (set != null) {
				hashes = new HashSet<>(set);
			} else {
				hashes = new HashSet<>();
			}
			hashes.add(privateCall.id + " " + privateCall.access_hash + " " + System.currentTimeMillis());
			while (hashes.size() > 20) {
				String oldest = null;
				long oldestTime = Long.MAX_VALUE;
				Iterator<String> itr = hashes.iterator();
				while (itr.hasNext()) {
					String item = itr.next();
					String[] s = item.split(" ");
					if (s.length < 2) {
						itr.remove();
					} else {
						try {
							long t = Long.parseLong(s[2]);
							if (t < oldestTime) {
								oldestTime = t;
								oldest = item;
							}
						} catch (Exception x) {
							itr.remove();
						}
					}
				}
				if (oldest != null) {
					hashes.remove(oldest);
				}
			}
			nprefs.edit().putStringSet("calls_access_hashes", hashes).apply();

			boolean sysAecAvailable = false, sysNsAvailable = false;
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
				try {
					sysAecAvailable = AcousticEchoCanceler.isAvailable();
				} catch (Exception ignored) {
				}
				try {
					sysNsAvailable = NoiseSuppressor.isAvailable();
				} catch (Exception ignored) {
				}
			}

			final SharedPreferences preferences = MessagesController.getGlobalMainSettings();

			final MessagesController messagesController = MessagesController.getInstance(currentAccount);
			final double initializationTimeout = messagesController.callConnectTimeout / 1000.0;
			final double receiveTimeout = messagesController.callPacketTimeout / 1000.0;
			final int voipDataSaving = convertDataSavingMode(preferences.getInt("VoipDataSaving", VoIPHelper.getDataSavingDefault()));
			final boolean useVoipBypass = relayState.required;
			final Instance.ServerConfig serverConfig = Instance.getGlobalServerConfig();
			final boolean enableAec = !(sysAecAvailable && serverConfig.useSystemAec);
			final boolean enableNs = !(sysNsAvailable && serverConfig.useSystemNs);
			final String logFilePath = BuildVars.DEBUG_VERSION ? VoIPHelper.getLogFilePath("voip" + privateCall.id) : VoIPHelper.getLogFilePath("" + privateCall.id, false);
			final String statsLogFilePath = VoIPHelper.getLogFilePath("" + privateCall.id, true);
			final Instance.Config config = new Instance.Config(initializationTimeout, receiveTimeout, voipDataSaving,
					privateCall.p2p_allowed && !useVoipBypass, enableAec, enableNs, true, false,
					serverConfig.enableStunMarking, logFilePath, statsLogFilePath,
					privateCall.protocol.max_layer, privateCall.custom_parameters == null ? "" : privateCall.custom_parameters.data);
			lastLogFilePath = logFilePath;

			final String persistentStateFilePath = new File(ApplicationLoader.applicationContext.getCacheDir(), "voip_persistent_state.json").getAbsolutePath();

			if (forceTcp) {
				AndroidUtilities.runOnUIThread(() -> Toast.makeText(VoIPService.this, "This call uses TCP which will degrade its quality.", Toast.LENGTH_SHORT).show());
			}

			final Instance.Proxy proxy = nmCallProxy(preferences);
			final Instance.EncryptionKey encryptionKey = new Instance.EncryptionKey(authKey, isOutgoing);

			boolean newAvailable = compareLibraryVersions(privateCall.protocol.library_versions.get(0), "2.7.7") >= 0;
			if (captureDevice[CAPTURE_DEVICE_CAMERA] != 0 && !newAvailable) {
				releaseCaptureDevice(CAPTURE_DEVICE_CAMERA);
				videoState[CAPTURE_DEVICE_CAMERA] = Instance.VIDEO_STATE_INACTIVE;
			}
			if (!isOutgoing) {
				if (videoCall && (Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)) {
					replaceCaptureDevice(CAPTURE_DEVICE_CAMERA, localSink[CAPTURE_DEVICE_CAMERA], isFrontFaceCamera ? 1 : 0);
					videoState[CAPTURE_DEVICE_CAMERA] = Instance.VIDEO_STATE_ACTIVE;
				} else {
					videoState[CAPTURE_DEVICE_CAMERA] = Instance.VIDEO_STATE_INACTIVE;
				}
			}
			final boolean[] initialized = {false};
			boolean current = ClientRelays.publish(relayState, () -> {
				if (!nmIsCurrentPrivateCall(callId, generation)) return;
				NativeInstance.setOwnAudioLevelMeter(true);
				tgVoip[CAPTURE_DEVICE_CAMERA] = Instance.makeInstance(privateCall.protocol.library_versions.get(0), config, persistentStateFilePath, endpoints, proxy, getNetworkType(), encryptionKey, remoteSink[CAPTURE_DEVICE_CAMERA], captureDevice[CAPTURE_DEVICE_CAMERA], (uids, levels, voice) -> {
					if (!nmIsCurrentPrivateCall(callId, generation)) {
						return;
					}
					NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.webRtcMicAmplitudeEvent, Math.max(levels[0], NativeInstance.getOwnAudioLevel()));
					NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.webRtcSpeakerAmplitudeEvent, levels[1]);
				}, CallAudioDevice.getMode(currentAccount), OpusDred.weightsForPrivateCall(currentAccount));
				initialized[0] = true;
			});
			if (!current || !initialized[0]) {
				if (nmIsCurrentPrivateCall(callId, generation)) callFailed();
				return;
			}
			tgVoip[CAPTURE_DEVICE_CAMERA].setOnStateUpdatedListener(this::onConnectionStateChanged);
			tgVoip[CAPTURE_DEVICE_CAMERA].setOnSignalBarsUpdatedListener(this::onSignalBarCountChanged);
			tgVoip[CAPTURE_DEVICE_CAMERA].setOnSignalDataListener(this::onSignalingData);
			tgVoip[CAPTURE_DEVICE_CAMERA].setOnRemoteMediaStateUpdatedListener((audioState, videoState) -> AndroidUtilities.runOnUIThread(() -> {
				if (!nmIsCurrentPrivateCall(callId, generation)) return;
				remoteAudioState = audioState;
				remoteVideoState = videoState;
				checkIsNear();

				for (int a = 0; a < stateListeners.size(); a++) {
					StateListener l = stateListeners.get(a);
					l.onMediaStateUpdated(audioState, videoState);
				}
			}));
			tgVoip[CAPTURE_DEVICE_CAMERA].setMuteMicrophone(micMute);
			attachSignalingTarget(tgVoip[CAPTURE_DEVICE_CAMERA], privateCall.id);

			if (newAvailable != isVideoAvailable) {
				isVideoAvailable = newAvailable;
				for (int a = 0; a < stateListeners.size(); a++) {
					StateListener l = stateListeners.get(a);
					l.onVideoAvailableChange(isVideoAvailable);
				}
			}
			if (!nmFlushPendingPrivateSignaling(callId, generation)) return;

			AndroidUtilities.runOnUIThread(new Runnable() {
				@Override
				public void run() {
					if (nmIsCurrentPrivateCall(callId, generation) && tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
						updateTrafficStats(tgVoip[CAPTURE_DEVICE_CAMERA], null);
						AndroidUtilities.runOnUIThread(this, 5000);
					}
				}
			}, 5000);
		} catch (Exception x) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.e("error starting call", x);
			}
			callFailed();
		}
	}

	public void playConnectedSound() {
		postSound(() -> soundPool.play(spVoiceChatStartId, 1.0f, 1.0f, 0, 0, 1));
		playedConnectedSound = true;
	}

	private void startConnectingSound() {
		postSound(() -> {
			if (spPlayId != 0) {
				soundPool.stop(spPlayId);
			}
			spPlayId = soundPool.play(spConnectingId, 1, 1, 0, -1, 1);
			if (spPlayId == 0) {
				AndroidUtilities.runOnUIThread(connectingSoundRunnable = new Runnable() {
					@Override
					public void run() {
						if (connectingSoundRunnable != this || isCallEnded || serviceDestroyed || sharedInstance != VoIPService.this) {
							return;
						}
						postSound(() -> {
							if (connectingSoundRunnable != this) {
								return;
							}
							if (spPlayId == 0) {
								spPlayId = soundPool.play(spConnectingId, 1, 1, 0, -1, 1);
							}
							if (spPlayId == 0) {
								AndroidUtilities.runOnUIThread(this, 100);
							} else {
								connectingSoundRunnable = null;
							}
						});
					}
				}, 100);
			}
		});
	}

	public void onSignalingData(byte[] data) {
		if (privateCall == null) {
			return;
		}
		TLMethod_phone_sendSignalingData req = new TLMethod_phone_sendSignalingData();
		req.peer = new TLGen_InputPhoneCall();
		req.peer.access_hash = privateCall.access_hash;
		req.peer.id = privateCall.id;
		req.data = data;
		ConnectionsManager.getInstance(currentAccount).sendRequest(req, null);
	}

	public boolean isVideoAvailable() {
		return isVideoAvailable;
	}

	void onMediaButtonEvent(KeyEvent ev) {
		if (ev == null) {
			return;
		}
		if (ev.getKeyCode() == KeyEvent.KEYCODE_HEADSETHOOK || ev.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PAUSE || ev.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
			if (ev.getAction() == KeyEvent.ACTION_UP) {
				if (currentState == STATE_WAITING_INCOMING) {
					acceptIncomingCall();
				} else {
					setMicMute(!isMicMute(), false, true);
				}
			}
		}
	}

	public byte[] getGA() {
		return g_a;
	}

	public void forceRating() {
		forceRating = true;
	}

	private String[] getEmoji() {
		ByteArrayOutputStream os = new ByteArrayOutputStream();
		try {
			os.write(authKey);
			os.write(g_a);
		} catch (IOException ignore) {
		}
		return EncryptionKeyEmojifier.emojifyForCall(Utilities.computeSHA256(os.toByteArray(), 0, os.size()));
	}

	public boolean hasEarpiece() {
		if (USE_CONNECTION_SERVICE) {
			if (systemCallConnection != null && systemCallConnection.getCallAudioState() != null) {
				int routeMask = systemCallConnection.getCallAudioState().getSupportedRouteMask();
				return (routeMask & (CallAudioState.ROUTE_EARPIECE | CallAudioState.ROUTE_WIRED_HEADSET)) != 0;
			}
		}
		if (((TelephonyManager) getSystemService(TELEPHONY_SERVICE)).getPhoneType() != TelephonyManager.PHONE_TYPE_NONE) {
			return true;
		}
		if (mHasEarpiece != null) {
			return mHasEarpiece;
		}

		try {
			AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
			Method method = AudioManager.class.getMethod("getDevicesForStream", Integer.TYPE);
			Field field = AudioManager.class.getField("DEVICE_OUT_EARPIECE");
			int earpieceFlag = field.getInt(null);
			int bitmaskResult = (int) method.invoke(am, AudioManager.STREAM_VOICE_CALL);

			if ((bitmaskResult & earpieceFlag) == earpieceFlag) {
				mHasEarpiece = Boolean.TRUE;
			} else {
				mHasEarpiece = Boolean.FALSE;
			}
		} catch (Throwable error) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.e("Error while checking earpiece! ", error);
			}
			mHasEarpiece = Boolean.TRUE;
		}

		return mHasEarpiece;
	}

	private int getStatsNetworkType() {
		int netType = StatsController.TYPE_WIFI;
		if (lastNetInfo != null) {
			if (lastNetInfo.getType() == ConnectivityManager.TYPE_MOBILE) {
				netType = lastNetInfo.isRoaming() ? StatsController.TYPE_ROAMING : StatsController.TYPE_MOBILE;
			}
		}
		return netType;
	}

	protected void setSwitchingCamera(boolean switching, boolean isFrontFace) {
		switchingCamera = switching;
		if (!switching) {
			isFrontFaceCamera = isFrontFace;
			for (int a = 0; a < stateListeners.size(); a++) {
				StateListener l = stateListeners.get(a);
				l.onCameraSwitch(isFrontFaceCamera);
			}
		}
	}

	protected void onCameraFirstFrameAvailable() {
		for (int a = 0; a < stateListeners.size(); a++) {
			StateListener l = stateListeners.get(a);
			l.onCameraFirstFrameAvailable();
		}
	}

	public void registerStateListener(StateListener l) {
		if (stateListeners.contains(l)) {
			return;
		}
		stateListeners.add(l);
		if (currentState != 0) {
			l.onStateChanged(currentState);
		}
		if (signalBarCount != 0) {
			l.onSignalBarsCountChanged(signalBarCount);
		}
	}

	public void unregisterStateListener(StateListener l) {
		stateListeners.remove(l);
	}

	public void editCallMember(TLObject object, Boolean mute, Boolean muteVideo, Integer volume, Boolean raiseHand, Runnable onComplete) {
		if (object == null || groupCall == null) {
			return;
		}
		TLMethod_phone_editGroupCallParticipant req = new TLMethod_phone_editGroupCallParticipant();
		req.call = groupCall.getInputGroupCall();
		if (object instanceof TLGen_User) {
			TLGen_User user = (TLGen_User) object;
			if (UserObject.isUserSelf(user) && groupCallPeer != null) {
				req.participant = groupCallPeer;
			} else {
				req.participant = MessagesController.getInputPeer(user);
				if (BuildVars.LOGS_ENABLED) {
					FileLog.d("edit group call part id = " + req.participant.user_id + " access_hash = " + req.participant.user_id);
				}
			}
		} else if (object instanceof TLGen_Chat) {
			TLGen_Chat chat = (TLGen_Chat) object;
			req.participant = MessagesController.getInputPeer(chat);
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("edit group call part id = " + (req.participant.chat_id != 0 ? req.participant.chat_id : req.participant.channel_id)  + " access_hash = " + req.participant.access_hash);
			}
		}
		if (mute != null) {
			req.muted = mute;
			req.flags |= 1;
		}
		if (volume != null) {
			req.volume = volume;
			req.flags |= 2;
		}
		if (raiseHand != null) {
			req.raise_hand = raiseHand;
			req.flags |= 4;
		}
		if (muteVideo != null) {
			req.video_stopped = muteVideo;
			req.flags |= 8;
		}
		if (BuildVars.LOGS_ENABLED) {
			FileLog.d("edit group call flags = " + req.flags);
		}
		int account = currentAccount;
		AccountInstance.getInstance(account).getConnectionsManager().sendRequest(req, (response, error) -> {
			if (response != null) {
				AccountInstance.getInstance(account).getMessagesController().processUpdates((TLGen_Updates) response, false);
			} else if (error != null) {
				if ("GROUPCALL_VIDEO_TOO_MUCH".equals(error.text)) {
					groupCall.reloadGroupCall();
				}
			}
			if (onComplete != null) {
				AndroidUtilities.runOnUIThread(onComplete);
			}
		});
	}

	public boolean isMicMute() {
		return micMute;
	}

	public void toggleSpeakerphoneOrShowRouteSheet(Context context, boolean fromOverlayWindow) {
		toggleSpeakerphoneOrShowRouteSheet(context, fromOverlayWindow, null);
	}

	public void switchToSpeaker() {
		final int generation = audioRouteGeneration;
		AndroidUtilities.runOnUIThread(() -> {
			if (serviceDestroyed || isCallEnded || sharedInstance != this || generation != audioRouteGeneration) return;
			VoipAudioManager vam = VoipAudioManager.get();
			if ((isBluetoothHeadsetConnected() && hasEarpiece()) || isHeadsetPlugged || isSpeakerphoneOn()) {
				checkIsNear();
				return;
			}
			MediaController.onCallAudioRouteChanging(this);
			vam.setSpeakerphoneOn(true);
			audioRouteToSet = AUDIO_ROUTE_SPEAKER;
			checkIsNear();
			final int route = audioRouteGeneration;
			vam.isBluetoothAndSpeakerOnAsync((isBluetoothOn, isSpeakerOn) -> {
				if (serviceDestroyed || isCallEnded || sharedInstance != this || route != audioRouteGeneration) return;
				checkIsNear();
				updateOutputGainControlState();
				for (StateListener l : stateListeners) {
					l.onAudioSettingsChanged();
				}
			});
		}, 500);
	}

	static void onBluetoothRouteRejected(Object owner) {
		final VoIPService service = sharedInstance;
		if (service == null || service.audioOwner != owner || service.serviceDestroyed || service.isCallEnded
				|| !service.needSwitchToBluetoothAfterScoActivates) return;
		service.needSwitchToBluetoothAfterScoActivates = false;
		service.bluetoothScoConnecting = false;
		service.audioRouteToSet = service.getCurrentAudioRoute();
		service.checkIsNear();
		service.notifyAudioRouteChanged();
	}

	private int availableBluetoothRouteId() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || USE_CONNECTION_SERVICE) return 0;
		try {
			AudioDeviceInfo device = VoipAudioManager.get().findBluetoothDevice();
			return device == null ? -1 : device.getId();
		} catch (RuntimeException error) {
			FileLog.e(error);
			return -1;
		}
	}

	public void toggleSpeakerphoneOrShowRouteSheet(Context context, boolean fromOverlayWindow, Integer selectedPos) {
		if (isBluetoothHeadsetConnected() && hasEarpiece()) {
			final int menuGeneration = audioRouteGeneration;
			final int bluetoothRoute = availableBluetoothRouteId();
			BottomSheet.Builder builder = new BottomSheet.Builder(context)
					.setTitle(LocaleController.getString(R.string.VoipOutputDevices), true)
					.selectedPos(selectedPos)
					.setCellType(selectedPos != null ? BottomSheet.Builder.CELL_TYPE_CALL : 0)
					.setItems(new CharSequence[]{
									LocaleController.getString(R.string.VoipAudioRoutingSpeaker),
									isHeadsetPlugged ? LocaleController.getString(R.string.VoipAudioRoutingHeadset) : LocaleController.getString(R.string.VoipAudioRoutingEarpiece),
									currentBluetoothDeviceName != null ? currentBluetoothDeviceName : LocaleController.getString(R.string.VoipAudioRoutingBluetooth)},
							new int[]{R.drawable.msg_call_speaker,
									isHeadsetPlugged ? R.drawable.calls_menu_headset : R.drawable.msg_call_earpiece,
									R.drawable.msg_call_bluetooth}, (dialog, which) -> {
								if (sharedInstance != this || serviceDestroyed || isCallEnded || menuGeneration != audioRouteGeneration) return;
								if (which == 2 && (!isBluetoothHeadsetConnected() || bluetoothRoute < 0
										|| bluetoothRoute != availableBluetoothRouteId())) return;
								setAudioOutput(which);
							});

			BottomSheet bottomSheet = builder.create();
			bottomSheet.setOnShowListener(dialog -> {
				for (int i = 0; i < bottomSheet.getItemViews().size(); i++) {
					bottomSheet.setItemColor(i, Theme.getColor(Theme.key_dialogTextBlack), Theme.getColor(Theme.key_dialogTextBlack));
				}
				if (selectedPos != null) {
					int selectedColor = Theme.getColor(Theme.key_dialogTextLink);
					bottomSheet.setItemColor(selectedPos, selectedColor, selectedColor);
				}
			});
			if (fromOverlayWindow) {
				if (Build.VERSION.SDK_INT >= 26) {
					bottomSheet.getWindow().setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
				} else {
					bottomSheet.getWindow().setType(WindowManager.LayoutParams.TYPE_SYSTEM_ALERT);
				}
			}
			builder.show();
			return;
		}
		MediaController.onCallAudioRouteChanging(this);
		++audioRouteGeneration;
		previousAudioOutput = -1;
		if (USE_CONNECTION_SERVICE && systemCallConnection != null && systemCallConnection.getCallAudioState() != null) {
			if (hasEarpiece()) {
				boolean speakerOn = systemCallConnection.getCallAudioState().getRoute()
						!= CallAudioState.ROUTE_SPEAKER;
				systemCallConnection.setAudioRoute(speakerOn
						? CallAudioState.ROUTE_SPEAKER : CallAudioState.ROUTE_WIRED_OR_EARPIECE);
				audioRouteToSet = speakerOn ? AUDIO_ROUTE_SPEAKER : AUDIO_ROUTE_EARPIECE;
			} else {
				boolean bluetoothOn = systemCallConnection.getCallAudioState().getRoute()
						!= CallAudioState.ROUTE_BLUETOOTH;
				systemCallConnection.setAudioRoute(bluetoothOn
						? CallAudioState.ROUTE_BLUETOOTH : CallAudioState.ROUTE_WIRED_OR_EARPIECE);
				audioRouteToSet = bluetoothOn ? AUDIO_ROUTE_BLUETOOTH : AUDIO_ROUTE_EARPIECE;
			}
		} else if (audioConfigured && !USE_CONNECTION_SERVICE) {
			AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
			VoipAudioManager vam = VoipAudioManager.get();
			if (hasEarpiece()) {
				boolean speakerOn = !vam.isSpeakerphoneOn();
				vam.setSpeakerphoneOn(speakerOn);
				audioRouteToSet = speakerOn ? AUDIO_ROUTE_SPEAKER : AUDIO_ROUTE_EARPIECE;
			} else {
				boolean bluetoothOn = !VoipAudioManager.get().isBluetoothOn();
				VoipAudioManager.get().setBluetoothOn(bluetoothOn);
				audioRouteToSet = bluetoothOn ? AUDIO_ROUTE_BLUETOOTH : AUDIO_ROUTE_EARPIECE;
			}
			checkIsNear();
			final int route = audioRouteGeneration;
			vam.isBluetoothAndSpeakerOnAsync((isBluetoothOn, isSpeakerOn) -> {
				if (serviceDestroyed || isCallEnded || sharedInstance != this || route != audioRouteGeneration) return;
				checkIsNear();
				updateOutputGainControlState();
				for (StateListener l : stateListeners) {
					l.onAudioSettingsChanged();
				}
			});
			return;
		} else {
			speakerphoneStateToSet = !speakerphoneStateToSet;
			audioRouteToSet = speakerphoneStateToSet
					? AUDIO_ROUTE_SPEAKER : AUDIO_ROUTE_EARPIECE;
		}
		checkIsNear();
		for (StateListener l : stateListeners) {
			l.onAudioSettingsChanged();
		}
	}

	public void setAudioOutput(int which) {
		previousAudioOutput = -1;
		applyAudioOutput(which);
	}

	private void applyAudioOutput(int which) {
		MediaController.onCallAudioRouteChanging(this);
		++audioRouteGeneration;
		if (which == 0 || which == 1) needSwitchToBluetoothAfterScoActivates = false;
		if (BuildVars.LOGS_ENABLED) {
			FileLog.d("setAudioOutput " + which);
		}
		AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
		VoipAudioManager vam = VoipAudioManager.get();
		if (which == 2) {
			audioRouteToSet = AUDIO_ROUTE_BLUETOOTH;
		} else if (which == 1) {
			audioRouteToSet = AUDIO_ROUTE_EARPIECE;
		} else if (which == 0) {
			audioRouteToSet = AUDIO_ROUTE_SPEAKER;
		}
		if (USE_CONNECTION_SERVICE && systemCallConnection != null) {
			switch (which) {
				case 2:
					systemCallConnection.setAudioRoute(CallAudioState.ROUTE_BLUETOOTH);
					break;
				case 1:
					systemCallConnection.setAudioRoute(CallAudioState.ROUTE_WIRED_OR_EARPIECE);
					break;
				case 0:
					systemCallConnection.setAudioRoute(CallAudioState.ROUTE_SPEAKER);
					break;
			}
		} else if (audioConfigured && !USE_CONNECTION_SERVICE) {
			switch (which) {
				case 2:
					if (!bluetoothScoActive) {
						needSwitchToBluetoothAfterScoActivates = true;
						try {
							vam.startBluetooth();
						} catch (Throwable e) {
							FileLog.e(e);
						}
					} else {
						vam.setBluetoothOn(true);
						vam.setSpeakerphoneOn(false);
					}
					audioRouteToSet = AUDIO_ROUTE_BLUETOOTH;
					break;
				case 1:
					if (bluetoothScoActive || bluetoothScoConnecting) {
						vam.stopBluetooth();
						bluetoothScoActive = false;
						bluetoothScoConnecting = false;
					}
					vam.setSpeakerphoneOn(false);
					vam.setBluetoothOn(false);
					audioRouteToSet = AUDIO_ROUTE_EARPIECE;
					break;
				case 0:
					if (bluetoothScoActive || bluetoothScoConnecting) {
						vam.stopBluetooth();
						bluetoothScoActive = false;
						bluetoothScoConnecting = false;
					}
					vam.setBluetoothOn(false);
					vam.setSpeakerphoneOn(true);
					audioRouteToSet = AUDIO_ROUTE_SPEAKER;
					break;
			}
			updateOutputGainControlState();
		} else {
			switch (which) {
				case 2:
					audioRouteToSet = AUDIO_ROUTE_BLUETOOTH;
					speakerphoneStateToSet = false;
					break;
				case 1:
					audioRouteToSet = AUDIO_ROUTE_EARPIECE;
					speakerphoneStateToSet = false;
					break;
				case 0:
					audioRouteToSet = AUDIO_ROUTE_SPEAKER;
					speakerphoneStateToSet = true;
					break;
			}
		}
		checkIsNear();
		for (StateListener l : stateListeners) {
			l.onAudioSettingsChanged();
		}
	}

	public boolean isSpeakerphoneOn() {
		if (USE_CONNECTION_SERVICE && systemCallConnection != null && systemCallConnection.getCallAudioState() != null) {
			int route = systemCallConnection.getCallAudioState().getRoute();
			return hasEarpiece() ? route == CallAudioState.ROUTE_SPEAKER : route == CallAudioState.ROUTE_BLUETOOTH;
		} else if (audioConfigured && !USE_CONNECTION_SERVICE) {
			VoipAudioManager vam = VoipAudioManager.get();
			return hasEarpiece() ? vam.isSpeakerphoneOn() : vam.isBluetoothOn();
		}
		return speakerphoneStateToSet;
	}

	public boolean canPlayVideoInCall() {
		return getSharedInstance() == this && (getCallState() == STATE_ESTABLISHED || canPlaySpokenBeforeAnswer())
				&& (groupCall != null ? groupCall.call != null && !groupCall.call.rtmp_stream : getUser() != null)
				&& !serviceDestroyed && !isCallEnded && !endCallAfterRequest
				&& hasAudioFocus && !isCallAudioPending();
	}

	public boolean canPlaySpokenBeforeAnswer() {
		final int state = getCallState();
		return (state == STATE_REQUESTING || state == STATE_WAITING || state == STATE_RINGING)
				&& isOutgoing() && getUser() != null && groupCall == null && !isConference()
				&& !serviceDestroyed && !isCallEnded && !endCallAfterRequest && (!audioConfigured || hasAudioFocus);
	}

	public boolean isCallAudioPending() {
		return !audioConfigured || applyingOutgoingRoute
				|| (needSwitchToBluetoothAfterScoActivates || bluetoothScoConnecting) && getCurrentAudioRoute() != AUDIO_ROUTE_BLUETOOTH;
	}

	public int getPendingCallAudioRoute() {
		if (needSwitchToBluetoothAfterScoActivates || bluetoothScoConnecting) return AUDIO_ROUTE_BLUETOOTH;
		if (audioConfigured) return getCurrentAudioRoute();
		if (isBluetoothHeadsetConnected()) return audioRouteToSet;
		return speakerphoneStateToSet ? AUDIO_ROUTE_SPEAKER : AUDIO_ROUTE_EARPIECE;
	}

	public int getAudioRouteGeneration() {
		return audioRouteGeneration;
	}

	public int getCurrentAudioRoute() {
		if (USE_CONNECTION_SERVICE) {
			if (systemCallConnection != null && systemCallConnection.getCallAudioState() != null) {
				switch (systemCallConnection.getCallAudioState().getRoute()) {
					case CallAudioState.ROUTE_BLUETOOTH:
						return AUDIO_ROUTE_BLUETOOTH;
					case CallAudioState.ROUTE_EARPIECE:
					case CallAudioState.ROUTE_WIRED_HEADSET:
						return AUDIO_ROUTE_EARPIECE;
					case CallAudioState.ROUTE_SPEAKER:
						return AUDIO_ROUTE_SPEAKER;
				}
			}
			return audioRouteToSet;
		}
		if (audioConfigured) {
			VoipAudioManager vam = VoipAudioManager.get();
			if (isBluetoothOn()) {
				return AUDIO_ROUTE_BLUETOOTH;
			} else if (vam.isSpeakerphoneOn()) {
				return AUDIO_ROUTE_SPEAKER;
			} else {
				return AUDIO_ROUTE_EARPIECE;
			}
		}
		return audioRouteToSet;
	}

	public String getDebugString() {
		return tgVoip[CAPTURE_DEVICE_CAMERA] != null ? tgVoip[CAPTURE_DEVICE_CAMERA].getDebugInfo() : "";
	}

	public long getCallDuration() {
		if (callStartTime == 0) {
			return 0;
		}
		return SystemClock.elapsedRealtime() - callStartTime;
	}

	public void stopRinging() {
		synchronized (sync) {
			if (ringtonePlayer != null) {
				ringtonePlayer.stop();
				ringtonePlayer.release();
				ringtonePlayer = null;
			}
		}
		if (vibrator != null) {
			vibrator.cancel();
			vibrator = null;
		}
	}

	private void showNotification(String name, Bitmap photo) {
		if (Looper.myLooper() != Looper.getMainLooper()) {
			AndroidUtilities.runOnUIThread(() -> showNotification(name, photo));
			return;
		}
		if (!VoIPPreNotificationService.isServiceOwnerCurrent(this)) return;
		Intent intent = VoIPPreNotificationService.bindOwner(new Intent(this, LaunchActivity.class).setAction(groupCall != null ? "voip_chat" : "voip"), this);
		if (intent == null) return;
		if (groupCall != null) {
			intent.putExtra("currentAccount", currentAccount);
		}
		Notification.Builder builder = new Notification.Builder(this)
				.setContentText(name)
				.setContentIntent(VoIPPreNotificationService.notificationActivity(this, 50, intent));
		if (isConference()) {
			builder.setContentTitle(LocaleController.getString(R.string.VoipConference));
			builder.setSmallIcon(isMicMute() ? R.drawable.voicechat_muted : R.drawable.voicechat_active);
		} else if (groupCall != null) {
			builder.setContentTitle(ChatObject.isChannelOrGiga(chat) ? LocaleController.getString(R.string.VoipLiveStream) : LocaleController.getString(R.string.VoipVoiceChat));
			builder.setSmallIcon(isMicMute() ? R.drawable.voicechat_muted : R.drawable.voicechat_active);
		} else {
			builder.setContentTitle(LocaleController.getString(R.string.VoipOutgoingCall));
			builder.setSmallIcon(R.drawable.call);
            builder.setOngoing(true);
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
			Intent endIntent = VoIPPreNotificationService.bindOwner(new Intent(this, VoIPActionsReceiver.class), this);
			if (endIntent == null) return;
			endIntent.setAction(getPackageName() + ".END_CALL");
			final PendingIntent endAction = VoIPPreNotificationService.notificationAction(this, endIntent);
			if (endAction != null) {
				final int label;
				if (isConference()) {
					label = R.string.VoipConferenceLeave;
				} else if (groupCall != null) {
					label = ChatObject.isChannelOrGiga(chat) ? R.string.VoipChannelLeaveAlertTitle : R.string.VoipGroupLeaveAlertTitle;
				} else {
					label = R.string.VoipEndCall;
				}
				builder.addAction(R.drawable.ic_call_end_white_24dp, LocaleController.getString(label), endAction);
			}
			builder.setPriority(Notification.PRIORITY_MAX);
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
			builder.setShowWhen(false);
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			builder.setColor(0xff282e31);
			builder.setColorized(true);
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			builder.setColor(0xff2ca5e0);
		}
		if (Build.VERSION.SDK_INT >= 26) {
			NotificationsController.checkOtherNotificationsChannel();
			builder.setChannelId(NotificationsController.OTHER_NOTIFICATIONS_CHANNEL);
		}
		if (!isConference() && photo != null) {
			builder.setLargeIcon(photo);
		}
		try {
			if (!VoIPPreNotificationService.isServiceOwnerCurrent(this)) return;
			publishForeground(ID_ONGOING_CALL_NOTIFICATION, builder.getNotification(), getCurrentForegroundType());
		} catch (IllegalArgumentException e) {
			if (photo != null) {
				showNotification(name, null);
			} else {
				FileLog.e(e);
			}
		}
	}

	private void startRingtoneAndVibration(long chatID) {
		SharedPreferences prefs = MessagesController.getNotificationsSettings(currentAccount);
		AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
		boolean needRing = am.getRingerMode() != AudioManager.RINGER_MODE_SILENT;
		if (needRing) {
			if (ringtonePlayer != null) {
				return;
			}
			synchronized (sync) {
				if (ringtonePlayer != null) {
					return;
				}
				ringtonePlayer = new MediaPlayer();
				ringtonePlayer.setOnPreparedListener(mediaPlayer -> {
					try {
						ringtonePlayer.start();
					} catch (Throwable e) {
						FileLog.e(e);
					}
				});
				ringtonePlayer.setLooping(true);
				final int ringStream = isHeadsetPlugged ? AudioManager.STREAM_VOICE_CALL : AudioManager.STREAM_RING;
				ringtonePlayer.setAudioStreamType(ringStream);
				if (!USE_CONNECTION_SERVICE) {
					int focusResult = am.requestAudioFocus(this, ringStream, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
					hasAudioFocus = focusResult == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
				}
				try {
					String notificationUri;
					if (prefs.getBoolean("custom_" + chatID, false)) {
						notificationUri = prefs.getString("ringtone_path_" + chatID, null);
					} else {
						notificationUri = prefs.getString("CallsRingtonePath", null);
					}
					Uri ringtoneUri;
					boolean isDafaultUri = false;
					if (notificationUri == null) {
						ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
						isDafaultUri = true;
					} else {
						Uri defaultUri = Settings.System.DEFAULT_RINGTONE_URI;
						if (defaultUri != null && notificationUri.equalsIgnoreCase(defaultUri.getPath())) {
							ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
							isDafaultUri = true;
						} else {
							ringtoneUri = Uri.parse(notificationUri);
						}
					}
					FileLog.d("start ringtone with " + isDafaultUri + " " + ringtoneUri);
					ringtonePlayer.setDataSource(this, ringtoneUri);
					ringtonePlayer.prepareAsync();
				} catch (Exception e) {
					FileLog.e(e);
					if (ringtonePlayer != null) {
						ringtonePlayer.release();
						ringtonePlayer = null;
					}
				}
				int vibrate;
				if (prefs.getBoolean("custom_" + chatID, false)) {
					vibrate = prefs.getInt("calls_vibrate_" + chatID, 0);
				} else {
					vibrate = prefs.getInt("vibrate_calls", 0);
				}
				if ((vibrate != 2 && vibrate != 4 && (am.getRingerMode() == AudioManager.RINGER_MODE_VIBRATE || am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL)) || (vibrate == 4 && am.getRingerMode() == AudioManager.RINGER_MODE_VIBRATE)) {
					vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
					long duration = 700;
					if (vibrate == 1) {
						duration /= 2;
					} else if (vibrate == 3) {
						duration *= 2;
					}
					vibrator.vibrate(new long[]{0, duration, 500}, 0);
				}
			}
		}
	}

	@Override
	public void onDestroy() {
		if (serviceDestroyed) {
			return;
		}
		serviceDestroyed = true;
		isCallEnded = true;
		VoIPPreNotificationService.retireServiceOwner(this);
		if (!serviceInitialized) {
			super.onDestroy();
			return;
		}
		if (connectingSoundRunnable != null) {
			AndroidUtilities.cancelRunOnUIThread(connectingSoundRunnable);
			connectingSoundRunnable = null;
		}
		nmCancelPrivateCallPreparation();
		if (delayedStartOutgoingCall != null) {
			AndroidUtilities.cancelRunOnUIThread(delayedStartOutgoingCall);
			delayedStartOutgoingCall = null;
		}
		nmGroupJoinGeneration.incrementAndGet();
		nmPresentationJoinGeneration.incrementAndGet();
		myParams = null;
		nmCameraParamsBatch = null;
		if (BuildVars.LOGS_ENABLED) {
			FileLog.d("=============== VoIPService STOPPING ===============");
		}
		stopForeground(true);
		stopRinging();
		if (currentAccount >= 0) {
			if (ApplicationLoader.mainInterfacePaused || !ApplicationLoader.isScreenOn) {
				MessagesController.getInstance(currentAccount).ignoreSetOnline = false;
			}
			NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.appDidLogout);
		}
		SensorManager sm = (SensorManager) getSystemService(SENSOR_SERVICE);
		Sensor proximity = sm != null ? sm.getDefaultSensor(Sensor.TYPE_PROXIMITY) : null;
		if (sm != null && proximity != null) {
			sm.unregisterListener(this);
		}
		forceProximityFar();
		if (updateNotificationRunnable != null) {
			Utilities.globalQueue.cancelRunnable(updateNotificationRunnable);
			updateNotificationRunnable = null;
		}
		if (switchingStreamTimeoutRunnable != null) {
			AndroidUtilities.cancelRunOnUIThread(switchingStreamTimeoutRunnable);
			switchingStreamTimeoutRunnable = null;
		}
		if (serviceReceiverRegistered) unregisterReceiver(receiver);
		if (timeoutRunnable != null) {
			AndroidUtilities.cancelRunOnUIThread(timeoutRunnable);
			timeoutRunnable = null;
		}
		if (conference != null) {
			conference.destroy();
		}
		super.onDestroy();
		synchronized (sync) {
			if (sharedInstance == this) {
				sharedInstance = null;
				FileLog.e("(5) set sharedInstance = null");
			}
		}
		Arrays.fill(mySource, 0);
		cancelGroupCheckShortPoll();
		AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.didEndCall));
		detachSignalingTarget();
		if (tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
			StatsController.getInstance(currentAccount).incrementTotalCallsTime(getStatsNetworkType(), (int) (getCallDuration() / 1000) % 5);
			onTgVoipPreStop();
			if (tgVoip[CAPTURE_DEVICE_CAMERA].isGroup()) {
				NativeInstance instance = tgVoip[CAPTURE_DEVICE_CAMERA];
				stopBroadcastListenerSession();
				Utilities.globalQueue.postRunnable(instance::stopGroup);
				releaseRtmpStreamPlayer();
			} else {
				NativeInstance.setOwnAudioLevelMeter(false);
				Instance.FinalState state = tgVoip[CAPTURE_DEVICE_CAMERA].stop();
				updateTrafficStats(tgVoip[CAPTURE_DEVICE_CAMERA], state.trafficStats);
				onTgVoipStop(state);
			}
			prevTrafficStats = null;
			callStartTime = 0;
			tgVoip[CAPTURE_DEVICE_CAMERA] = null;
			Instance.destroyInstance();
		} else {
			releaseRtmpStreamPlayer();
		}
		destroyConverting();
		if (tgVoip[CAPTURE_DEVICE_SCREEN] != null) {
			NativeInstance instance = tgVoip[CAPTURE_DEVICE_SCREEN];
			Utilities.globalQueue.postRunnable(instance::stopGroup);
			tgVoip[CAPTURE_DEVICE_SCREEN] = null;
		}
		for (int a = 0; a < captureDevice.length; a++) {
			releaseCaptureDevice(a);
		}
		if (cpuWakelock != null && cpuWakelock.isHeld()) cpuWakelock.release();
		AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
		if (!playingSound) {
			VoipAudioManager vam = VoipAudioManager.get();
			if (!USE_CONNECTION_SERVICE) {
				if (sharedInstance == null && ownsSoundAudioCleanup() && (isBtHeadsetConnected || bluetoothScoActive || bluetoothScoConnecting)) {
					VoipAudioManager.get().stopBluetooth();
					VoipAudioManager.get().setBluetoothOn(false);
					vam.setSpeakerphoneOn(false);
					bluetoothScoActive = false;
					bluetoothScoConnecting = false;
				}
				resetAudioMode(am);
				am.abandonAudioFocus(this);
			}
			try {
				if (sharedInstance == null && ownsSoundAudioCleanup()) {
					am.unregisterMediaButtonEventReceiver(new ComponentName(this, VoIPMediaButtonReceiver.class));
				}
			} catch (Exception e) {
				FileLog.e(e);
			}
			if (audioDeviceCallback != null) {
				am.unregisterAudioDeviceCallback(audioDeviceCallback);
				audioDeviceCallback = null;
			}
			if (communicationDeviceListener != null) {
				am.removeOnCommunicationDeviceChangedListener(communicationDeviceListener);
				communicationDeviceListener = null;
			}

			releaseSoundPool();
		}
		if (hasAudioFocus) {
			am.abandonAudioFocus(this);
		}

		if (USE_CONNECTION_SERVICE) {
			if (!didDeleteConnectionServiceContact) {
				ContactsController.getInstance(currentAccount).deleteConnectionServiceContact();
			}
			if (systemCallConnection != null && !playingSound) {
				CallConnection connection = systemCallConnection;
				systemCallConnection = null;
				connection.destroy();
			}
		}

		VoIPHelper.lastCallTime = SystemClock.elapsedRealtime();

		setSinks(null, null);
		if (onDestroyRunnable != null) {
			Runnable onDone = onDestroyRunnable;
			onDestroyRunnable = null;
			onDone.run();
		}
		if (currentAccount >= 0) {
			ConnectionsManager.getInstance(currentAccount).setAppPaused(true, false);
			if (ChatObject.isChannel(chat)) {
				MessagesController.getInstance(currentAccount).startShortPoll(chat, classGuid, true);
			}
		}
	}

	public long getCallID() {
		return privateCall != null ? privateCall.id : 0;
	}

	public long getGroupCallID() {
		return groupCall != null && groupCall.call != null ? groupCall.call.id : 0;
	}

	public void hangUp() {
		hangUp(0, null);
	}

	public void hangUp(int discard) {
		hangUp(discard, null);
	}

	public void hangUp(Runnable onDone) {
		hangUp(0, onDone);
	}

	public void acceptIncomingCall() {
		if (!ensureForegroundType()) {
			callFailed();
			return;
		}
		MessagesController.getInstance(currentAccount).ignoreSetOnline = false;
		stopRinging();
		showNotification();
		configureDeviceForCall();
		startConnectingSound();
		dispatchStateChanged(STATE_EXCHANGING_KEYS);
		AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.didStartedCall));
		final MessagesStorage messagesStorage = MessagesStorage.getInstance(currentAccount);
		TLMethod_messages_getDhConfig req = new TLMethod_messages_getDhConfig();
		req.random_length = 256;
		req.version = messagesStorage.getLastSecretVersion();
		ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
			if (error == null) {
				TLGen_messages_DhConfig res = (TLGen_messages_DhConfig) response;
				if (response instanceof TLGen_messages_DhConfig_dhConfig) {
					if (!Utilities.isGoodPrime(res.p, res.g)) {
						if (BuildVars.LOGS_ENABLED) {
							FileLog.e("stopping VoIP service, bad prime");
						}
						callFailed();
						return;
					}

					messagesStorage.setSecretPBytes(res.p);
					messagesStorage.setSecretG(res.g);
					messagesStorage.setLastSecretVersion(res.version);
					MessagesStorage.getInstance(currentAccount).saveSecretParams(messagesStorage.getLastSecretVersion(), messagesStorage.getSecretG(), messagesStorage.getSecretPBytes());
				}
				byte[] salt = new byte[256];
				for (int a = 0; a < 256; a++) {
					salt[a] = (byte) ((byte) (Utilities.random.nextDouble() * 256) ^ res.random[a]);
				}
				if (privateCall == null) {
					if (BuildVars.LOGS_ENABLED) {
						FileLog.e("call is null");
					}
					callFailed();
					return;
				}
				a_or_b = salt;
				BigInteger g_b = BigInteger.valueOf(messagesStorage.getSecretG());
				BigInteger p = new BigInteger(1, messagesStorage.getSecretPBytes());
				g_b = g_b.modPow(new BigInteger(1, salt), p);
				g_a_hash = privateCall.g_a_hash;

				byte[] g_b_bytes = g_b.toByteArray();
				if (g_b_bytes.length > 256) {
					byte[] correctedAuth = new byte[256];
					System.arraycopy(g_b_bytes, 1, correctedAuth, 0, 256);
					g_b_bytes = correctedAuth;
				}

				TLMethod_phone_acceptCall req1 = new TLMethod_phone_acceptCall();
				req1.g_b = g_b_bytes;
				req1.peer = new TLGen_InputPhoneCall();
				req1.peer.id = privateCall.id;
				req1.peer.access_hash = privateCall.access_hash;
				req1.protocol = new TLGen_PhoneCallProtocol_phoneCallProtocol();
				req1.protocol.udp_p2p = req1.protocol.udp_reflector = true;
				req1.protocol.min_layer = CALL_MIN_LAYER;
				req1.protocol.max_layer = Instance.getConnectionMaxLayer();
				Collections.addAll(req1.protocol.library_versions, NativeInstance.getAllVersions());
				ConnectionsManager.getInstance(currentAccount).sendRequest(req1, (response1, error1) -> AndroidUtilities.runOnUIThread(() -> {
					if (error1 == null) {
						if (BuildVars.LOGS_ENABLED) {
							FileLog.w("accept call ok! " + response1);
						}
						privateCall = ((TLGen_phone_PhoneCall) response1).phone_call;
						if (privateCall instanceof TLGen_PhoneCall_phoneCallDiscarded) {
							onCallUpdated(privateCall);
						}
					} else {
						if (BuildVars.LOGS_ENABLED) {
							FileLog.e("Error on phone.acceptCall: " + error1);
						}
						callFailed();
					}
				}), ConnectionsManager.RequestFlagFailOnServerErrorsExceptFloodWait);
			} else {
				callFailed();
			}
		});
	}

	public void declineIncomingCall(int reason, final Runnable onDone) {
		nmCancelPrivateCallPreparation();
		if (groupCall != null) {
			stopScreenCapture();
		}
		stopRinging();
		callDiscardReason = reason;
		if (currentState == STATE_REQUESTING) {
			if (delayedStartOutgoingCall != null) {
				AndroidUtilities.cancelRunOnUIThread(delayedStartOutgoingCall);
				callEnded();
			} else {
				dispatchStateChanged(STATE_HANGING_UP);
				endCallAfterRequest = true;
				AndroidUtilities.runOnUIThread(() -> {
					if (currentState == STATE_HANGING_UP) {
						callEnded();
					}
				}, 5000);
			}
			return;
		}
		if (currentState == STATE_HANGING_UP || currentState == STATE_ENDED) {
			return;
		}
		dispatchStateChanged(STATE_HANGING_UP);
		if (privateCall == null) {
			onDestroyRunnable = onDone;
			callEnded();
			if (callReqId != 0) {
				ConnectionsManager.getInstance(currentAccount).cancelRequest(callReqId, false);
				callReqId = 0;
			}
			return;
		}
		TLMethod_phone_discardCall req = new TLMethod_phone_discardCall();
		req.peer = new TLGen_InputPhoneCall();
		req.peer.access_hash = privateCall.access_hash;
		req.peer.id = privateCall.id;
		req.duration = (int) (getCallDuration() / 1000);
		req.connection_id = tgVoip[CAPTURE_DEVICE_CAMERA] != null ? tgVoip[CAPTURE_DEVICE_CAMERA].getPreferredRelayId() : 0;
		switch (reason) {
			case DISCARD_REASON_DISCONNECT:
				req.reason = new TLGen_PhoneCallDiscardReason_phoneCallDiscardReasonDisconnect();
				break;
			case DISCARD_REASON_MISSED:
				req.reason = new TLGen_PhoneCallDiscardReason_phoneCallDiscardReasonMissed();
				break;
			case DISCARD_REASON_LINE_BUSY:
				req.reason = new TLGen_PhoneCallDiscardReason_phoneCallDiscardReasonBusy();
				break;
			case DISCARD_REASON_CONVERT:
				req.reason = new TLGen_PhoneCallDiscardReason_phoneCallDiscardReasonMigrateConferenceCall();
				req.reason.slug = "";
				break;
			case DISCARD_REASON_HANGUP:
			default:
				req.reason = new TLGen_PhoneCallDiscardReason_phoneCallDiscardReasonHangup();
				break;
		}
		FileLog.e("discardCall " + req.reason);
		ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> {
			if (error != null) {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.e("error on phone.discardCall: " + error);
				}
			} else {
				if (response instanceof TLGen_Updates_updates) {
					TLGen_Updates_updates updates = (TLGen_Updates_updates) response;
					MessagesController.getInstance(currentAccount).processUpdates(updates, false);
				}
				if (BuildVars.LOGS_ENABLED) {
					FileLog.d("phone.discardCall " + response);
				}
			}
		}, ConnectionsManager.RequestFlagFailOnServerErrorsExceptFloodWait);
		onDestroyRunnable = onDone;
		callEnded();
	}

	public void declineIncomingCall() {
		declineIncomingCall(DISCARD_REASON_HANGUP, null);
	}

	private Class<? extends Activity> getUIActivityClass() {
		return LaunchActivity.class;
	}

	@TargetApi(Build.VERSION_CODES.O)
	public CallConnection getConnectionAndStartCall() {
		if (systemCallConnection == null) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("creating call connection");
			}
			systemCallConnection = new CallConnection();
			systemCallConnection.setInitializing();
			if (isOutgoing) {
				delayedStartOutgoingCall = () -> {
					delayedStartOutgoingCall = null;
					startOutgoingCall();
				};
				AndroidUtilities.runOnUIThread(delayedStartOutgoingCall, 2000);
			}
			systemCallConnection.setAddress(Uri.fromParts("tel", "+99084" + user.id, null), TelecomManager.PRESENTATION_ALLOWED);
			systemCallConnection.setCallerDisplayName(ContactsController.formatName(user.first_name, user.last_name), TelecomManager.PRESENTATION_ALLOWED);
		}
		return systemCallConnection;
	}

	private void startRinging() {
		if (currentState != 0 || sharedInstance != this || isCallEnded || serviceDestroyed) {
			return;
		}
		if (USE_CONNECTION_SERVICE && systemCallConnection != null) {
			systemCallConnection.setRinging();
		}
		if (BuildVars.LOGS_ENABLED) {
			FileLog.d("starting ringing for call " + privateCall.id);
		}
		dispatchStateChanged(STATE_WAITING_INCOMING);
		MediaController.onIncomingCall();
		if (!notificationsDisabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			showIncomingNotification(ContactsController.formatName(user.first_name, user.last_name), user, privateCall.video, 0);
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("Showing incoming call notification");
			}
		} else {
			startRingtoneAndVibration(user.id);
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("Starting incall activity for incoming call");
			}
			try {
				PendingIntent.getActivity(VoIPService.this, 12345, VoIPPreNotificationService.bindOwner(new Intent(VoIPService.this, LaunchActivity.class).setAction("voip"), VoIPService.this), PendingIntent.FLAG_MUTABLE).send();
			} catch (Exception x) {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.e("Error starting incall activity", x);
				}
			}
		}
	}

	public void startRingtoneAndVibration() {
		if (!startedRinging) {
			startRingtoneAndVibration(user.id);
			startedRinging = true;
		}
	}

	private void updateServerConfig() {
		final SharedPreferences preferences = MessagesController.getMainSettings(currentAccount);
		Instance.setGlobalServerConfig(preferences.getString("voip_server_config", "{}"));
		ConnectionsManager.getInstance(currentAccount).sendRequest(new TLMethod_phone_getCallConfig(), (response, error) -> {
			if (error == null) {
				String data = ((TLGen_DataJSON) response).data;
				Instance.setGlobalServerConfig(data);
				preferences.edit().putString("voip_server_config", data).commit();
			}
		});
	}

	private void showNotification() {
		if (user != null) {
			showNotification(getTitle(), getRoundAvatarBitmap(this, currentAccount, user));
		} else {
			showNotification(getTitle(), getRoundAvatarBitmap(this, currentAccount, chat));
		}
	}

	private void onTgVoipPreStop() {
	}

	public static String convertStreamToString(InputStream is) throws Exception {
		BufferedReader reader = new BufferedReader(new InputStreamReader(is));
		StringBuilder sb = new StringBuilder();
		String line = null;
		while ((line = reader.readLine()) != null) {
			sb.append(line).append("\n");
		}
		reader.close();
		return sb.toString();
	}

	public static String getStringFromFile(String filePath) throws Exception {
		File fl = new File(filePath);
		FileInputStream fin = new FileInputStream(fl);
		String ret = convertStreamToString(fin);
		fin.close();
		return ret;
	}

	public boolean hasRate() {
		return needRateCall || forceRating;
	}

	private void onTgVoipStop(Instance.FinalState finalState) {
		if (user == null || privateCall == null || finalState == null) {
			return;
		}
		if (TextUtils.isEmpty(finalState.debugLog)) {
			try {
				finalState.debugLog = getStringFromFile(VoIPHelper.getLogFilePath("" + privateCall.id, true));
			} catch (Exception e) {
				e.printStackTrace();
			}
		}
		final MessagesController messagesController = MessagesController.getInstance(currentAccount);
		if (messagesController.voipDebug == null) {
			messagesController.voipDebug = new VoIPDebugToSend(currentAccount);
		}
		messagesController.voipDebug.push(privateCall.id, privateCall.access_hash, finalState, lastLogFilePath);
		lastLogFilePath = null;

		if (needSendDebugLog) {
			messagesController.voipDebug.done(privateCall.id, needSendDebugLog);
			needSendDebugLog = false;
		}
	}

	private void initializeAccountRelatedThings() {
		updateServerConfig();
		NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.appDidLogout);
		ConnectionsManager.getInstance(currentAccount).setAppPaused(false, false);
	}

	@Override
	public void onCreate() {
		super.onCreate();
	}

	@SuppressLint("InvalidWakeLockTag")
	private void initializeService() {
		serviceInitialized = true;
		if (BuildVars.LOGS_ENABLED) {
			FileLog.d("=============== VoIPService STARTING ===============");
		}
		try {
			AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
			if (am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER) != null) {
				int outFramesPerBuffer = Integer.parseInt(am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER));
				Instance.setBufferSize(outFramesPerBuffer);
			} else {
				Instance.setBufferSize(AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT) / 2);
			}

			cpuWakelock = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "telegram-voip");
			cpuWakelock.acquire();

			btAdapter = am.isBluetoothScoAvailableOffCall() ? BluetoothAdapter.getDefaultAdapter() : null;

			IntentFilter filter = new IntentFilter();
			filter.addAction(ConnectivityManager.CONNECTIVITY_ACTION);
			if (!USE_CONNECTION_SERVICE) {
				filter.addAction(ACTION_HEADSET_PLUG);
				if (btAdapter != null) {
					filter.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
					filter.addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED);
				}
				filter.addAction(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
				filter.addAction(Intent.ACTION_SCREEN_ON);
				filter.addAction(Intent.ACTION_SCREEN_OFF);
				filter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
			}
			registerReceiver(receiver, filter);
			serviceReceiverRegistered = true;
			fetchBluetoothDeviceName();

			if (audioDeviceCallback == null) {
				try {
					audioDeviceCallback = new AudioDeviceCallback() {
						@Override
						public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
							checkUpdateBluetoothHeadset();
						}

						@Override
						public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
							checkUpdateBluetoothHeadset();
						}
					};
				} catch (Throwable e) {
					FileLog.e(e);
					audioDeviceCallback = null;
				}
			}
			if (audioDeviceCallback != null) {
				am.registerAudioDeviceCallback(audioDeviceCallback, new Handler(Looper.getMainLooper()));
			}
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && communicationDeviceListener == null) {
				communicationDeviceListener = device -> {
					if (isCallEnded || sharedInstance != this) return;
					bluetoothScoConnecting = false;
					bluetoothScoActive = VoipAudioManager.isBluetoothDevice(device);
					if (bluetoothScoActive) {
						needSwitchToBluetoothAfterScoActivates = false;
						currentBluetoothDeviceName = device.getProductName().toString();
					}
					checkIsNear();
					for (StateListener l : stateListeners) {
						l.onAudioSettingsChanged();
					}
				};
				am.addOnCommunicationDeviceChangedListener(AndroidUtilities::runOnUIThread, communicationDeviceListener);
			}
			am.registerMediaButtonEventReceiver(new ComponentName(this, VoIPMediaButtonReceiver.class));

			checkUpdateBluetoothHeadset();
		} catch (Exception x) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.e("error initializing voip controller", x);
			}
			callFailed();
		}
	}

	private boolean startInitialForeground(int type) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true;
		NotificationsController.checkOtherNotificationsChannel();
		Notification notification = new Notification.Builder(this, NotificationsController.OTHER_NOTIFICATIONS_CHANNEL)
				.setContentTitle(LocaleController.getString(R.string.VoipInCallBranding))
				.setSmallIcon(R.drawable.call)
				.setShowWhen(false)
				.setOnlyAlertOnce(true)
				.build();
		return publishForeground(ID_ONGOING_CALL_NOTIFICATION, notification, type);
	}

	private void checkUpdateBluetoothHeadset() {
		if (USE_CONNECTION_SERVICE || serviceDestroyed || isCallEnded || sharedInstance != null && sharedInstance != this) return;
		try {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				AudioDeviceInfo device = VoipAudioManager.get().findBluetoothDevice();
				if (device != null) {
					currentBluetoothDeviceName = device.getProductName().toString();
				}
				if (!updateBluetoothHeadsetState(device != null)) notifyAudioRouteChanged();
			} else if (btAdapter == null || !btAdapter.isEnabled()) {
				updateBluetoothHeadsetState(false);
			} else if (Build.VERSION.SDK_INT < 24) {
				int headsetState = btAdapter.getProfileConnectionState(BluetoothProfile.HEADSET);
				if (!updateBluetoothHeadsetState(headsetState == BluetoothProfile.STATE_CONNECTED)) notifyAudioRouteChanged();
			} else {
				MediaRouter router = (MediaRouter) getSystemService(Context.MEDIA_ROUTER_SERVICE);
				MediaRouter.RouteInfo route = router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO);
				if (PermissionRequest.hasPermission(Manifest.permission.BLUETOOTH_CONNECT) && route.getDeviceType() == MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH) {
					int headsetState = btAdapter.getProfileConnectionState(BluetoothProfile.HEADSET);
					if (!updateBluetoothHeadsetState(headsetState == BluetoothProfile.STATE_CONNECTED)) notifyAudioRouteChanged();
				} else {
					AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
					updateBluetoothHeadsetState(am.isBluetoothA2dpOn());
				}
			}
		} catch (Throwable e) {
			FileLog.e(e);
		}
	}

	private void loadResources() {
		if (Build.VERSION.SDK_INT >= 21) {
			CallAudioDevice.setPlayoutUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION);
		}
		Utilities.globalQueue.postRunnable(() -> {
			if (soundPoolReleased || serviceDestroyed && !playingSound || soundPool != null) {
				return;
			}
			soundPool = new SoundPool(1, AudioManager.STREAM_VOICE_CALL, 0);
			spConnectingId = soundPool.load(this, R.raw.voip_connecting, 1);
			spRingbackID = soundPool.load(this, R.raw.voip_ringback, 1);
			spFailedID = soundPool.load(this, R.raw.voip_failed, 1);
			spEndId = soundPool.load(this, R.raw.voip_end, 1);
			spBusyId = soundPool.load(this, R.raw.voip_busy, 1);
			spVoiceChatEndId = soundPool.load(this, R.raw.voicechat_leave, 1);
			spVoiceChatStartId = soundPool.load(this, R.raw.voicechat_join, 1);
			spVoiceChatConnecting = soundPool.load(this, R.raw.voicechat_connecting, 1);
			spAllowTalkId = soundPool.load(this, R.raw.voip_onallowtalk, 1);
			spStartRecordId = soundPool.load(this, R.raw.voip_recordstart, 1);
		});
	}

	private void dispatchStateChanged(int state) {
		if (BuildVars.LOGS_ENABLED) {
			FileLog.d("== Call " + getCallID() + " state changed to " + state + " ==");
		}
		if (state != currentState && (currentState == STATE_ESTABLISHED || state == STATE_RECONNECTING)) {
			MediaController.onCallAudioRouteChanging(this);
		}
		currentState = state;
		if (currentState == STATE_ESTABLISHED) {
			destroyConverting();
		}
		if (USE_CONNECTION_SERVICE && state == STATE_ESTABLISHED /*&& !wasEstablished*/ && systemCallConnection != null) {
			systemCallConnection.setActive();
		}
		for (int a = 0; a < stateListeners.size(); a++) {
			StateListener l = stateListeners.get(a);
			l.onStateChanged(state);
		}
	}

	private void updateTrafficStats(NativeInstance instance, Instance.TrafficStats trafficStats) {
		if (instance == null) return;
		if (trafficStats == null) {
			trafficStats = instance.getTrafficStats();
		}
		if (trafficStats == null) return;
		final long wifiSentDiff = trafficStats.bytesSentWifi - (prevTrafficStats != null ? prevTrafficStats.bytesSentWifi : 0);
		final long wifiRecvdDiff = trafficStats.bytesReceivedWifi - (prevTrafficStats != null ? prevTrafficStats.bytesReceivedWifi : 0);
		final long mobileSentDiff = trafficStats.bytesSentMobile - (prevTrafficStats != null ? prevTrafficStats.bytesSentMobile : 0);
		final long mobileRecvdDiff = trafficStats.bytesReceivedMobile - (prevTrafficStats != null ? prevTrafficStats.bytesReceivedMobile : 0);
		prevTrafficStats = trafficStats;
		if (wifiSentDiff > 0) {
			StatsController.getInstance(currentAccount).incrementSentBytesCount(StatsController.TYPE_WIFI, StatsController.TYPE_CALLS, wifiSentDiff);
		}
		if (wifiRecvdDiff > 0) {
			StatsController.getInstance(currentAccount).incrementReceivedBytesCount(StatsController.TYPE_WIFI, StatsController.TYPE_CALLS, wifiRecvdDiff);
		}
		if (mobileSentDiff > 0) {
			StatsController.getInstance(currentAccount).incrementSentBytesCount(lastNetInfo != null && lastNetInfo.isRoaming() ? StatsController.TYPE_ROAMING : StatsController.TYPE_MOBILE, StatsController.TYPE_CALLS, mobileSentDiff);
		}
		if (mobileRecvdDiff > 0) {
			StatsController.getInstance(currentAccount).incrementReceivedBytesCount(lastNetInfo != null && lastNetInfo.isRoaming() ? StatsController.TYPE_ROAMING : StatsController.TYPE_MOBILE, StatsController.TYPE_CALLS, mobileRecvdDiff);
		}
	}

	@SuppressLint("InvalidWakeLockTag")
	private void configureDeviceForCall() {
		if (isCallEnded || sharedInstance != this) {
			return;
		}
		if (BuildVars.LOGS_ENABLED) {
			FileLog.d("configureDeviceForCall, route to set = " + audioRouteToSet);
		}

		if (Build.VERSION.SDK_INT >= 21) {
			CallAudioDevice.setPlayoutUsage(hasRtmpStream() ? AudioAttributes.USAGE_MEDIA : AudioAttributes.USAGE_VOICE_COMMUNICATION);
		}

		needPlayEndSound = true;
		AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
		if (!USE_CONNECTION_SERVICE) {
			Utilities.globalQueue.postRunnable(() -> {
				if (isCallEnded || sharedInstance != this) {
					return;
				}
				try {
					if (hasRtmpStream()) {
						am.setMode(AudioManager.MODE_NORMAL);
						VoipAudioManager.get().setBluetoothOn(false);
						AndroidUtilities.runOnUIThread(() -> {
							if (isCallEnded || sharedInstance != this) {
								return;
							}
							if (!MediaController.getInstance().isMessagePaused()) {
								MediaController.getInstance().pauseMessage(MediaController.getInstance().getPlayingMessageObject());
							}
						});
						return;
					}

					am.setMode(AudioManager.MODE_IN_COMMUNICATION);
				} catch (Exception e) {
					FileLog.e(e);
				}
				AndroidUtilities.runOnUIThread(() -> {
					if (isCallEnded || sharedInstance != this) {
						return;
					}
					int focusResult = am.requestAudioFocus(VoIPService.this, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
					hasAudioFocus = focusResult == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
					final VoipAudioManager vam = VoipAudioManager.get();
					if (isBluetoothHeadsetConnected() && hasEarpiece()) {
						switch (audioRouteToSet) {
							case AUDIO_ROUTE_BLUETOOTH:
								if (!bluetoothScoActive) {
									needSwitchToBluetoothAfterScoActivates = true;
									try {
										VoipAudioManager.get().startBluetooth();
									} catch (Throwable e) {
										FileLog.e(e);
									}
								} else {
									VoipAudioManager.get().setBluetoothOn(true);
									vam.setSpeakerphoneOn(false);
								}
								break;
							case AUDIO_ROUTE_EARPIECE:
								VoipAudioManager.get().setBluetoothOn(false);
								vam.setSpeakerphoneOn(false);
								break;
							case AUDIO_ROUTE_SPEAKER:
								VoipAudioManager.get().setBluetoothOn(false);
								vam.setSpeakerphoneOn(true);
								break;
						}
					} else if (isBluetoothHeadsetConnected()) {
						VoipAudioManager.get().setBluetoothOn(speakerphoneStateToSet);
						} else {
							vam.setSpeakerphoneOn(speakerphoneStateToSet);
							if (speakerphoneStateToSet) {
								audioRouteToSet = AUDIO_ROUTE_SPEAKER;
							} else {
								audioRouteToSet = AUDIO_ROUTE_EARPIECE;
							}
							checkIsNear();
						}
					updateOutputGainControlState();
					audioConfigured = true;
					if (isOutgoing && user != null && groupCall == null) {
						applyingOutgoingRoute = true;
						Utilities.globalQueue.postRunnable(() -> AndroidUtilities.runOnUIThread(() -> {
							applyingOutgoingRoute = false;
							if (!isCallEnded && !serviceDestroyed && sharedInstance == this) {
								MediaController.onCallAudioConfigured(this);
							}
						}));
					}
				});
			});
		}

		SensorManager sm = (SensorManager) getSystemService(SENSOR_SERVICE);
		Sensor proximity = sm != null ? sm.getDefaultSensor(Sensor.TYPE_PROXIMITY) : null;
		try {
			PowerManager powerManager =
					(PowerManager) getSystemService(Context.POWER_SERVICE);
			if (proximity != null && powerManager != null) {
				proximityWakelock = powerManager.newWakeLock(
						PROXIMITY_SCREEN_OFF_WAKE_LOCK, "telegram-voip-prx");
				proximityWakelock.setReferenceCounted(false);
				sm.registerListener(this, proximity, SensorManager.SENSOR_DELAY_NORMAL,
						ApplicationLoader.applicationHandler);
			}
		} catch (Exception x) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.e("Error initializing proximity sensor", x);
			}
		}
	}

	private void fetchBluetoothDeviceName() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S || fetchingBluetoothDeviceName) return;
		try {
			currentBluetoothDeviceName = null;
			BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
			fetchingBluetoothDeviceName = true;
			if (adapter == null || !adapter.getProfileProxy(this, serviceListener, BluetoothProfile.HEADSET)) {
				fetchingBluetoothDeviceName = false;
			}
		} catch (Throwable e) {
			fetchingBluetoothDeviceName = false;
			FileLog.e(e);
		}
	}

	@SuppressLint("NewApi")
	@Override
	public void onSensorChanged(SensorEvent event) {
		if (event == null || event.sensor == null
				|| event.sensor.getType() != Sensor.TYPE_PROXIMITY) {
			return;
		}
		float maximumRange = event.sensor.getMaximumRange();
		if (event.values == null || event.values.length == 0
				|| maximumRange <= 0f || Float.isNaN(maximumRange)
				|| Float.isInfinite(maximumRange)
				|| Float.isNaN(event.values[0]) || Float.isInfinite(event.values[0])
				|| event.values[0] < 0f) {
			hasValidProximitySample = false;
			lastProximitySensorNear = false;
			updateProximityState(false);
			return;
		}

		float distance = event.values[0];
		float nearThreshold = Math.min(maximumRange, 3f);
		float farThreshold = Math.min(maximumRange, nearThreshold + 1f);
		hasValidProximitySample = true;
		if (distance < nearThreshold) {
			lastProximitySensorNear = true;
		} else if (distance >= farThreshold) {
			lastProximitySensorNear = false;
		}
		updateProximityState(lastProximitySensorNear);
	}

	private void checkIsNear() {
		if (Looper.myLooper() != Looper.getMainLooper()) {
			AndroidUtilities.runOnUIThread(this::checkIsNear);
			return;
		}
		updateProximityState(hasValidProximitySample && lastProximitySensorNear);
	}

	private boolean shouldUseProximitySensor() {
		if (sharedInstance != this || isCallEnded
				|| currentState == STATE_ENDED || currentState == STATE_BUSY
				|| unmutedByHold
				|| remoteVideoState == Instance.VIDEO_STATE_ACTIVE
				|| videoState[CAPTURE_DEVICE_CAMERA] == Instance.VIDEO_STATE_ACTIVE
				|| videoState[CAPTURE_DEVICE_SCREEN] == Instance.VIDEO_STATE_ACTIVE
				|| isPrivateScreencast
				|| isHeadsetPlugged
				|| audioRouteToSet != AUDIO_ROUTE_EARPIECE) {
			return false;
		}
		try {
			if (USE_CONNECTION_SERVICE && systemCallConnection != null
					&& systemCallConnection.getCallAudioState() != null) {
				return systemCallConnection.getCallAudioState().getRoute()
						== CallAudioState.ROUTE_EARPIECE;
			}
			if (audioConfigured) {
				AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
				VoipAudioManager vam = VoipAudioManager.get();
				return !vam.isSpeakerphoneOn()
						&& !(isBluetoothHeadsetConnected()
						&& (VoipAudioManager.get().isBluetoothOn() || bluetoothScoActive
						|| bluetoothScoConnecting || needSwitchToBluetoothAfterScoActivates));
			}
		} catch (Throwable error) {
			FileLog.e(error);
			return false;
		}
		return true;
	}

	private void updateProximityState(boolean sensorNear) {
		if (!sensorNear || !shouldUseProximitySensor()) {
			cancelPendingProximityNear();
			applyProximityState(false);
			return;
		}
		if (isProximityNear || proximityNearRunnable != null) {
			return;
		}
		final int generation = ++proximityNearGeneration;
		proximityNearRunnable = () -> {
			if (generation != proximityNearGeneration) {
				return;
			}
			proximityNearRunnable = null;
			if (sharedInstance == this && !isCallEnded
					&& hasValidProximitySample && lastProximitySensorNear
					&& shouldUseProximitySensor()) {
				applyProximityState(true);
			}
		};
		AndroidUtilities.runOnUIThread(
				proximityNearRunnable, PROXIMITY_NEAR_DEBOUNCE_MS);
	}

	private void cancelPendingProximityNear() {
		++proximityNearGeneration;
		if (proximityNearRunnable != null) {
			AndroidUtilities.cancelRunOnUIThread(proximityNearRunnable);
			proximityNearRunnable = null;
		}
	}

	private void forceProximityFar() {
		if (Looper.myLooper() != Looper.getMainLooper()) {
			AndroidUtilities.runOnUIThread(this::forceProximityFar);
			return;
		}
		cancelPendingProximityNear();
		hasValidProximitySample = false;
		lastProximitySensorNear = false;
		applyProximityState(false);
	}

	private void applyProximityState(boolean near) {
		boolean appliedNear = false;
		try {
			if (proximityWakelock != null) {
				if (near) {
					if (!proximityWakelock.isHeld()) {
						proximityWakelock.acquire();
					}
					appliedNear = proximityWakelock.isHeld();
				} else if (proximityWakelock.isHeld()) {
					proximityWakelock.release();
				}
			}
		} catch (Throwable error) {
			FileLog.e(error);
			appliedNear = false;
		}
		if (!near) {
			appliedNear = false;
		}
		if (appliedNear != isProximityNear) {
			isProximityNear = appliedNear;
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("proximity " + isProximityNear);
			}
			NotificationCenter.getGlobalInstance().postNotificationName(
					NotificationCenter.nearEarEvent, isProximityNear);
		}
	}

	@Override
	public void onAccuracyChanged(Sensor sensor, int accuracy) {

	}

	public boolean isBluetoothHeadsetConnected() {
		if (USE_CONNECTION_SERVICE && systemCallConnection != null && systemCallConnection.getCallAudioState() != null) {
			return (systemCallConnection.getCallAudioState().getSupportedRouteMask() & CallAudioState.ROUTE_BLUETOOTH) != 0;
		}
		return isBtHeadsetConnected;
	}

	public void onAudioFocusChange(int focusChange) {
		if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
			hasAudioFocus = true;
		} else {
			hasAudioFocus = false;
			MediaController.onCallAudioFocusLost(this);
		}
	}

	private void notifyAudioRouteChanged() {
		for (StateListener l : stateListeners) {
			l.onAudioSettingsChanged();
		}
	}

	private boolean updateBluetoothHeadsetState(boolean connected) {
		boolean routePending = needSwitchToBluetoothAfterScoActivates || bluetoothScoActive || bluetoothScoConnecting
				|| currentBluetoothDeviceName != null || audioRouteToSet == AUDIO_ROUTE_BLUETOOTH || previousAudioOutput == 2;
		if (connected == isBtHeadsetConnected && (connected || !routePending)) return false;
		if (BuildVars.LOGS_ENABLED) {
			FileLog.d("updateBluetoothHeadsetState: " + connected);
		}
		MediaController.onCallAudioRouteChanging(this);
		final int generation = ++audioRouteGeneration;
		isBtHeadsetConnected = connected;
		if (!connected) {
			needSwitchToBluetoothAfterScoActivates = false;
			currentBluetoothDeviceName = null;
			if (audioRouteToSet == AUDIO_ROUTE_BLUETOOTH) audioRouteToSet = AUDIO_ROUTE_EARPIECE;
			if (previousAudioOutput == 2) previousAudioOutput = 1;
		}
		final AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
		final VoipAudioManager vam = VoipAudioManager.get();
		if (connected && !isRinging() && currentState != 0) {
			if (bluetoothScoActive) {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.d("SCO already active, setting audio routing");
				}
				if (!hasRtmpStream()) {
					am.setSpeakerphoneOn(false);
					vam.setBluetoothOn(true);
				}
			} else {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.d("startBluetoothSco");
				}
				if (!hasRtmpStream()) {
					needSwitchToBluetoothAfterScoActivates = true;
					final int requestedDevice = availableBluetoothRouteId();
					AndroidUtilities.runOnUIThread(() -> {
						if (serviceDestroyed || isCallEnded || sharedInstance != this || generation != audioRouteGeneration
								|| !isBtHeadsetConnected || !needSwitchToBluetoothAfterScoActivates) return;
						if (requestedDevice >= 0 && requestedDevice != availableBluetoothRouteId()) {
							needSwitchToBluetoothAfterScoActivates = false;
							checkUpdateBluetoothHeadset();
							return;
						}
						try {
							vam.startBluetooth();
						} catch (Throwable ignore) {

						}
					}, 500);
				}
			}
		} else {
			bluetoothScoActive = false;
			bluetoothScoConnecting = false;

			VoipAudioManager.get().setBluetoothOn(false);
		}
		checkIsNear();
		notifyAudioRouteChanged();
		return true;
	}

	public String getLastError() {
		return lastError;
	}

	public int getCallState() {
		return currentState;
	}

	public TLGen_InputPeer getGroupCallPeer() {
		return groupCallPeer;
	}

	private void updateNetworkType() {
		if (rtmpStreamPlayer != null) {
			rtmpStreamPlayer.setNetworkClass(ApplicationLoader.isConnectedToWiFi());
		}
		if (broadcastListenerSession != null) {
			broadcastListenerSession.setNetworkClass(ApplicationLoader.isConnectedToWiFi());
		}
		if (tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
			if (!tgVoip[CAPTURE_DEVICE_CAMERA].isGroup()) {
				tgVoip[CAPTURE_DEVICE_CAMERA].setNetworkType(getNetworkType());
			}
		} else {
			lastNetInfo = getActiveNetworkInfo();
		}
	}

	private int getNetworkType() {
		final NetworkInfo info = lastNetInfo = getActiveNetworkInfo();
		int type = Instance.NET_TYPE_UNKNOWN;
		if (info != null) {
			switch (info.getType()) {
				case ConnectivityManager.TYPE_MOBILE:
					switch (info.getSubtype()) {
						case TelephonyManager.NETWORK_TYPE_GPRS:
							type = Instance.NET_TYPE_GPRS;
							break;
						case TelephonyManager.NETWORK_TYPE_EDGE:
						case TelephonyManager.NETWORK_TYPE_1xRTT:
							type = Instance.NET_TYPE_EDGE;
							break;
						case TelephonyManager.NETWORK_TYPE_UMTS:
						case TelephonyManager.NETWORK_TYPE_EVDO_0:
							type = Instance.NET_TYPE_3G;
							break;
						case TelephonyManager.NETWORK_TYPE_HSDPA:
						case TelephonyManager.NETWORK_TYPE_HSPA:
						case TelephonyManager.NETWORK_TYPE_HSPAP:
						case TelephonyManager.NETWORK_TYPE_HSUPA:
						case TelephonyManager.NETWORK_TYPE_EVDO_A:
						case TelephonyManager.NETWORK_TYPE_EVDO_B:
							type = Instance.NET_TYPE_HSPA;
							break;
						case TelephonyManager.NETWORK_TYPE_LTE:
							type = Instance.NET_TYPE_LTE;
							break;
						default:
							type = Instance.NET_TYPE_OTHER_MOBILE;
							break;
					}
					break;
				case ConnectivityManager.TYPE_WIFI:
					type = Instance.NET_TYPE_WIFI;
					break;
				case ConnectivityManager.TYPE_ETHERNET:
					type = Instance.NET_TYPE_ETHERNET;
					break;
			}
		}
		return type;
	}

	private NetworkInfo getActiveNetworkInfo() {
		return ((ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).getActiveNetworkInfo();
	}

	private void callFailed() {
		callFailed(tgVoip[CAPTURE_DEVICE_CAMERA] != null ? tgVoip[CAPTURE_DEVICE_CAMERA].getLastError() : Instance.ERROR_UNKNOWN);
	}

	public static Bitmap getRoundAvatarBitmap(Context context, int currentAccount, TLObject userOrChat) {
		Bitmap bitmap = null;
		try {
			if (userOrChat instanceof TLGen_User) {
				TLGen_User user = (TLGen_User) userOrChat;
				if (user.photo != null && user.photo.photo_small != null) {
					BitmapDrawable img = ImageLoader.getInstance().getImageFromMemory(user.photo.photo_small, null, "50_50");
					if (img != null) {
						bitmap = img.getBitmap().copy(Bitmap.Config.ARGB_8888, true);
					} else {
						try {
							BitmapFactory.Options opts = new BitmapFactory.Options();
							opts.inMutable = true;
							bitmap = BitmapFactory.decodeFile(FileLoader.getInstance(currentAccount).getPathToAttach(user.photo.photo_small, true).toString(), opts);
						} catch (Throwable e) {
							FileLog.e(e);
						}
					}
				}
			} else {
				TLGen_Chat chat = (TLGen_Chat) userOrChat;
				if (chat != null && chat.photo != null && chat.photo.photo_small != null) {
					BitmapDrawable img = ImageLoader.getInstance().getImageFromMemory(chat.photo.photo_small, null, "50_50");
					if (img != null) {
						bitmap = img.getBitmap().copy(Bitmap.Config.ARGB_8888, true);
					} else {
						try {
							BitmapFactory.Options opts = new BitmapFactory.Options();
							opts.inMutable = true;
							bitmap = BitmapFactory.decodeFile(FileLoader.getInstance(currentAccount).getPathToAttach(chat.photo.photo_small, true).toString(), opts);
						} catch (Throwable e) {
							FileLog.e(e);
						}
					}
				}
			}
		} catch (Throwable e) {
			FileLog.e(e);
		}
		if (bitmap == null) {
			Theme.createDialogsResources(context);
			AvatarDrawable placeholder;
			if (userOrChat instanceof TLGen_User) {
				placeholder = new AvatarDrawable((TLGen_User) userOrChat);
			} else {
				placeholder = new AvatarDrawable((TLGen_Chat) userOrChat);
			}
			bitmap = Bitmap.createBitmap(AndroidUtilities.dp(42), AndroidUtilities.dp(42), Bitmap.Config.ARGB_8888);
			placeholder.setBounds(0, 0, bitmap.getWidth(), bitmap.getHeight());
			placeholder.draw(new Canvas(bitmap));
		}

		Canvas canvas = new Canvas(bitmap);
		Path circlePath = new Path();
		circlePath.addCircle(bitmap.getWidth() / 2, bitmap.getHeight() / 2, bitmap.getWidth() / 2, Path.Direction.CW);
		circlePath.toggleInverseFillType();
		Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
		canvas.drawPath(circlePath, paint);
		return bitmap;
	}

	private void showIncomingNotification(String name, TLObject userOrChat, boolean video, int additionalMemberCount) {
		if (!VoIPPreNotificationService.isServiceOwnerCurrent(this)) return;
		Intent intent = VoIPPreNotificationService.bindOwner(new Intent(this, LaunchActivity.class).setAction("voip"), this);
		if (intent == null) return;

		final PendingIntent contentIntent = VoIPPreNotificationService.notificationActivity(this, 0, intent);
		Notification.Builder builder = new Notification.Builder(this)
				.setContentTitle(video ? LocaleController.getString(R.string.VoipInVideoCallBranding) : LocaleController.getString(R.string.VoipInCallBranding))
				.setSmallIcon(R.drawable.call)
				.setContentIntent(contentIntent);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			SharedPreferences nprefs = MessagesController.getGlobalNotificationsSettings();
			int chanIndex = nprefs.getInt("calls_notification_channel", 0);
			NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
			NotificationChannel oldChannel = nm.getNotificationChannel("incoming_calls2" + chanIndex);
			if (oldChannel != null) {
				nm.deleteNotificationChannel(oldChannel.getId());
			}
            oldChannel = nm.getNotificationChannel("incoming_calls3" + chanIndex);
            if (oldChannel != null) {
                nm.deleteNotificationChannel(oldChannel.getId());
            }
			NotificationChannel existingChannel = nm.getNotificationChannel("incoming_calls4" + chanIndex);
			boolean needCreate = true;
			if (existingChannel != null) {
				if (existingChannel.getImportance() < NotificationManager.IMPORTANCE_HIGH || existingChannel.getSound() != null) {
					if (BuildVars.LOGS_ENABLED) {
						FileLog.d("User messed up the notification channel; deleting it and creating a proper one");
					}
					nm.deleteNotificationChannel("incoming_calls4" + chanIndex);
					chanIndex++;
					nprefs.edit().putInt("calls_notification_channel", chanIndex).commit();
				} else {
					needCreate = false;
				}
			}
			if (needCreate) {
				AudioAttributes attrs = new AudioAttributes.Builder()
						.setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
						.setLegacyStreamType(AudioManager.STREAM_RING)
						.setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
						.build();
				NotificationChannel chan = new NotificationChannel("incoming_calls4" + chanIndex, LocaleController.getString(R.string.IncomingCallsSystemSetting), NotificationManager.IMPORTANCE_HIGH);
                try {
                    chan.setSound(null, attrs);
                } catch (Exception e) {
                    FileLog.e(e);
                }
                chan.setDescription(LocaleController.getString(R.string.IncomingCallsSystemSettingDescription));
				chan.enableVibration(false);
				chan.enableLights(false);
				chan.setBypassDnd(true);
				try {
					nm.createNotificationChannel(chan);
				} catch (Exception e) {
					FileLog.e(e);
					this.stopSelf();
					return;
				}
			}
			builder.setChannelId("incoming_calls4" + chanIndex);
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			builder.setSound(null);
		}
		Intent endIntent = VoIPPreNotificationService.bindOwner(new Intent(this, VoIPActionsReceiver.class), this);
		if (endIntent == null) return;
		endIntent.setAction(getPackageName() + ".DECLINE_CALL");
		CharSequence endTitle = LocaleController.getString(R.string.VoipDeclineCall);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
			endTitle = new SpannableString(endTitle);
			((SpannableString) endTitle).setSpan(new ForegroundColorSpan(0xFFF44336), 0, endTitle.length(), 0);
		}
		PendingIntent endPendingIntent = VoIPPreNotificationService.notificationAction(this, endIntent);
		Intent answerIntent = VoIPPreNotificationService.bindOwner(new Intent(this, VoIPActionsReceiver.class), this);
		if (answerIntent == null) return;
		answerIntent.setAction(getPackageName() + ".ANSWER_CALL");
		CharSequence answerTitle = LocaleController.getString(R.string.VoipAnswerCall);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
			answerTitle = new SpannableString(answerTitle);
			((SpannableString) answerTitle).setSpan(new ForegroundColorSpan(0xFF00AA00), 0, answerTitle.length(), 0);
		}
		PendingIntent answerPendingIntent = VoIPPreNotificationService.notificationAction(this, answerIntent);
		builder.setPriority(Notification.PRIORITY_MAX);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR1) {
			builder.setShowWhen(false);
		}
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
			builder.setColor(0xff2ca5e0);
			builder.setVibrate(new long[0]);
			builder.setCategory(Notification.CATEGORY_CALL);
			if (contentIntent != null) builder.setFullScreenIntent(contentIntent, true);
			if (userOrChat instanceof TLGen_User) {
				TLGen_User user = (TLGen_User) userOrChat;
				if (!TextUtils.isEmpty(user.phone)) {
					builder.addPerson("tel:" + user.phone);
				}
			}
		}
		Notification incomingNotification;
		if (endPendingIntent == null || answerPendingIntent == null) {
			if (contentIntent == null) {
				stopSelf();
				return;
			}
			builder.setContentText(name);
			if (endPendingIntent != null) builder.addAction(R.drawable.ic_call_end_white_24dp, endTitle, endPendingIntent);
			if (answerPendingIntent != null) builder.addAction(R.drawable.call, answerTitle, answerPendingIntent);
			incomingNotification = builder.build();
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
			Bitmap avatar = getRoundAvatarBitmap(this, currentAccount, userOrChat);
			String personName = ContactsController.formatName(userOrChat);
			if (TextUtils.isEmpty(personName)) {
				personName = "___";
			}
			Person person = new Person.Builder()
					.setName(personName)
					.setIcon(Icon.createWithAdaptiveBitmap(avatar)).build();
			Notification.CallStyle notificationStyle = Notification.CallStyle.forIncomingCall(person, endPendingIntent, answerPendingIntent);

			builder.setStyle(notificationStyle);
			incomingNotification = builder.build();
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP ) {
			builder.addAction(R.drawable.ic_call_end_white_24dp, endTitle, endPendingIntent);
			builder.addAction(R.drawable.call, answerTitle, answerPendingIntent);
			builder.setContentText(name);

			RemoteViews customView = new RemoteViews(getPackageName(), LocaleController.isRTL ? R.layout.call_notification_rtl : R.layout.call_notification);
			customView.setTextViewText(R.id.name, name);
			customView.setViewVisibility(R.id.subtitle, View.GONE);
			if (UserConfig.getActivatedAccountsCount() > 1) {
				TLGen_User self = UserConfig.getInstance(currentAccount).getCurrentUser();
				customView.setTextViewText(R.id.title, video ? LocaleController.formatString("VoipInVideoCallBrandingWithName", R.string.VoipInVideoCallBrandingWithName, ContactsController.formatName(self.first_name, self.last_name)) : LocaleController.formatString("VoipInCallBrandingWithName", R.string.VoipInCallBrandingWithName, ContactsController.formatName(self.first_name, self.last_name)));
			} else {
				customView.setTextViewText(R.id.title, video ? LocaleController.getString(R.string.VoipInVideoCallBranding) : LocaleController.getString(R.string.VoipInCallBranding));
			}
			Bitmap avatar = getRoundAvatarBitmap(this, currentAccount, userOrChat);
			customView.setTextViewText(R.id.answer_text, LocaleController.getString(R.string.VoipAnswerCall));
			customView.setTextViewText(R.id.decline_text, LocaleController.getString(R.string.VoipDeclineCall));
			customView.setImageViewBitmap(R.id.photo, avatar);
			customView.setOnClickPendingIntent(R.id.answer_btn, answerPendingIntent);
			customView.setOnClickPendingIntent(R.id.decline_btn, endPendingIntent);
			builder.setLargeIcon(avatar);

			incomingNotification = builder.getNotification();
			incomingNotification.headsUpContentView = incomingNotification.bigContentView = customView;
		} else {
			builder.setContentText(name);
			builder.addAction(R.drawable.ic_call_end_white_24dp, endTitle, endPendingIntent);
			builder.addAction(R.drawable.call, answerTitle, answerPendingIntent);
			incomingNotification = builder.getNotification();
		}
		if (!VoIPPreNotificationService.isServiceOwnerCurrent(this)) return;
		if (publishForeground(ID_INCOMING_CALL_NOTIFICATION, incomingNotification, getCurrentForegroundType())) {
			startRingtoneAndVibration();
		} else {
			stopSelf();
		}
	}

	private boolean foregroundStarted;
	private int foregroundId;
	private Notification foregroundNotification;
	private int lastForegroundType;
	private boolean gotMediaProjection;

	private int getCurrentForegroundType() {
		int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK;
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
				type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
			}
			if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
				type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
			}
		}
		if (gotMediaProjection) {
			type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
		}
		return type;
	}

	private boolean publishForeground(int id, Notification notification, int type) {
		try {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
				startForeground(id, notification, type);
			} else {
				startForeground(id, notification);
			}
		} catch (SecurityException | IllegalStateException denied) {
			FileLog.e(denied);
			return false;
		}
		foregroundStarted = true;
		foregroundId = id;
		foregroundNotification = notification;
		lastForegroundType = type;
		return true;
	}

	private boolean ensureForegroundType() {
		if (!foregroundStarted) return Build.VERSION.SDK_INT < Build.VERSION_CODES.O;
		int type = getCurrentForegroundType();
		return type == lastForegroundType || publishForeground(foregroundId, foregroundNotification, type);
	}

	public void updateCurrentForegroundType() {
		ensureForegroundType();
	}

	private void callFailed(String error) {
		if (Looper.myLooper() != Looper.getMainLooper()) {
			AndroidUtilities.runOnUIThread(() -> callFailed(error));
			return;
		}
		if (!beginCallTermination()) {
			return;
		}
		nmCancelPrivateCallPreparation();
		forceProximityFar();
		if (privateCall != null) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("Discarding failed call");
			}
			final TLMethod_phone_discardCall req = new TLMethod_phone_discardCall();
			req.peer = new TLGen_InputPhoneCall();
			req.peer.access_hash = privateCall.access_hash;
			req.peer.id = privateCall.id;
			req.duration = (int) (getCallDuration() / 1000);
			req.connection_id = tgVoip[CAPTURE_DEVICE_CAMERA] != null ? tgVoip[CAPTURE_DEVICE_CAMERA].getPreferredRelayId() : 0;
			req.reason = new TLGen_PhoneCallDiscardReason_phoneCallDiscardReasonDisconnect();
			FileLog.e("discardCall " + req.reason);
			ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error1) -> {
				if (error1 != null) {
					if (BuildVars.LOGS_ENABLED) {
						FileLog.e("error on phone.discardCall: " + error1);
					}
				} else {
					if (BuildVars.LOGS_ENABLED) {
						FileLog.d("phone.discardCall " + response);
					}
				}
			});
		}
		try {
			throw new Exception("Call " + getCallID() + " failed with error: " + error);
		} catch (Exception x) {
			FileLog.e(x);
		}
		lastError = error;
		if (TextUtils.equals(error, Instance.ERROR_LOCALIZED)) {
			playTerminalSound(() -> spPlayId = soundPool.play(spFailedID, 1, 1, 0, 0, 1), 0, 1000, false);
		}
		dispatchStateChanged(STATE_FAILED);
		if (USE_CONNECTION_SERVICE && systemCallConnection != null) {
			CallConnection connection = systemCallConnection;
			systemCallConnection = null;
			connection.setDisconnected(new DisconnectCause(DisconnectCause.ERROR));
			connection.destroy();
		}
		stopSelf();
	}

	void callFailedFromConnectionService() {
		if (isOutgoing) {
			callFailed(Instance.ERROR_CONNECTION_SERVICE);
		} else {
			hangUp();
		}
	}

	public void onConnectionStateChanged(int newState, boolean inTransition) {
		AndroidUtilities.runOnUIThread(() -> {
			if (convertingVoip != null) {
				return;
			}
			if (newState == STATE_ESTABLISHED) {
				if (callStartTime == 0) {
					callStartTime = SystemClock.elapsedRealtime();
				}
			}
			if (newState == STATE_FAILED) {
				callFailed();
				return;
			}
			if (newState == STATE_ESTABLISHED) {
				if (connectingSoundRunnable != null) {
					AndroidUtilities.cancelRunOnUIThread(connectingSoundRunnable);
					connectingSoundRunnable = null;
				}
				postSound(() -> {
					if (spPlayId != 0) {
						soundPool.stop(spPlayId);
						spPlayId = 0;
					}
				});
				if (groupCall == null && !wasEstablished) {
					wasEstablished = true;
					if (!isProximityNear && !privateCall.video) {
						try {
							LaunchActivity.getLastFragment().getFragmentView().performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
						} catch (Exception ignore) {}
					}
					AndroidUtilities.runOnUIThread(new Runnable() {
						@Override
						public void run() {
							if (tgVoip[CAPTURE_DEVICE_CAMERA] != null) {
								StatsController.getInstance(currentAccount).incrementTotalCallsTime(getStatsNetworkType(), 5);
								AndroidUtilities.runOnUIThread(this, 5000);
							}
						}
					}, 5000);
					if (isOutgoing) {
						StatsController.getInstance(currentAccount).incrementSentItemsCount(getStatsNetworkType(), StatsController.TYPE_CALLS, 1);
					} else {
						StatsController.getInstance(currentAccount).incrementReceivedItemsCount(getStatsNetworkType(), StatsController.TYPE_CALLS, 1);
					}
				}
			}
			if (newState == STATE_RECONNECTING && !isCallEnded) {
				postSound(() -> {
					if (spPlayId != 0) {
						soundPool.stop(spPlayId);
					}
					spPlayId = soundPool.play(groupCall != null ? spVoiceChatConnecting : spConnectingId, 1, 1, 0, -1, 1);
				});
			}
			dispatchStateChanged(newState);
		});
	}

	public void playStartRecordSound() {
		postSound(() -> soundPool.play(spStartRecordId, 0.5f, 0.5f, 0, 0, 1));
	}

	public void playAllowTalkSound() {
		postSound(() -> soundPool.play(spAllowTalkId, 0.5f, 0.5f, 0, 0, 1));
	}

	public void onSignalBarCountChanged(int newCount) {
		AndroidUtilities.runOnUIThread(() -> {
			signalBarCount = newCount;
			for (int a = 0; a < stateListeners.size(); a++) {
				StateListener l = stateListeners.get(a);
				l.onSignalBarsCountChanged(newCount);
			}
		});
	}

	public boolean isBluetoothOn() {
		return isBluetoothHeadsetConnected() && VoipAudioManager.get().isBluetoothOn();
	}

	public boolean isBluetoothWillOn() {
		return isBtHeadsetConnected && needSwitchToBluetoothAfterScoActivates;
	}

	public boolean isHeadsetPlugged() {
		return isHeadsetPlugged;
	}

	private void callBusy() {
		if (Looper.myLooper() != Looper.getMainLooper()) {
			AndroidUtilities.runOnUIThread(this::callBusy);
			return;
		}
		if (!beginCallTermination()) {
			return;
		}
		forceProximityFar();
		if (connectingSoundRunnable != null) {
			AndroidUtilities.cancelRunOnUIThread(connectingSoundRunnable);
			connectingSoundRunnable = null;
		}
		playTerminalSound(() -> spPlayId = soundPool.play(spBusyId, 1, 1, 0, -1, 1), 0, 1500, true);
		dispatchStateChanged(STATE_BUSY);
		stopSelf();
	}

	private void callEnded() {
		if (Looper.myLooper() != Looper.getMainLooper()) {
			AndroidUtilities.runOnUIThread(this::callEnded);
			return;
		}
		if (!beginCallTermination()) {
			return;
		}
		if (BuildVars.LOGS_ENABLED) {
			FileLog.d("Call " + getCallID() + " ended");
		}
		nmCancelPrivateCallPreparation();
		forceProximityFar();
		if (groupCall != null && (!playedConnectedSound || onDestroyRunnable != null)) {
			needPlayEndSound = false;
		}
		Utilities.globalQueue.postRunnable(this::stopSoundPoolStream);

		if (connectingSoundRunnable != null) {
			AndroidUtilities.cancelRunOnUIThread(connectingSoundRunnable);
			connectingSoundRunnable = null;
		}
		if (needPlayEndSound) {
			if (groupCall == null) {
				playTerminalSound(() -> spPlayId = soundPool.play(spEndId, 1, 1, 0, 0, 1), 0, 700, true);
			} else {
				playTerminalSound(() -> spPlayId = soundPool.play(spVoiceChatEndId, 1.0f, 1.0f, 0, 0, 1), 100, 400, true);
			}
		}
		if (timeoutRunnable != null) {
			AndroidUtilities.cancelRunOnUIThread(timeoutRunnable);
			timeoutRunnable = null;
		}
		dispatchStateChanged(STATE_ENDED);
		if (!needPlayEndSound) {
			endConnectionServiceCall(0);
		}
		stopSelf();
	}

	private void endConnectionServiceCall(long delay) {
		if (USE_CONNECTION_SERVICE) {
			final CallConnection connection = systemCallConnection;
			Runnable r = () -> {
				if (connection != null && systemCallConnection == connection) {
					systemCallConnection = null;
					switch (callDiscardReason) {
						case DISCARD_REASON_HANGUP:
							connection.setDisconnected(new DisconnectCause(isOutgoing ? DisconnectCause.LOCAL : DisconnectCause.REJECTED));
							break;
						case DISCARD_REASON_DISCONNECT:
							connection.setDisconnected(new DisconnectCause(DisconnectCause.ERROR));
							break;
						case DISCARD_REASON_LINE_BUSY:
							connection.setDisconnected(new DisconnectCause(DisconnectCause.BUSY));
							break;
						case DISCARD_REASON_MISSED:
							connection.setDisconnected(new DisconnectCause(isOutgoing ? DisconnectCause.CANCELED : DisconnectCause.MISSED));
							break;
						default:
							connection.setDisconnected(new DisconnectCause(DisconnectCause.REMOTE));
							break;
					}
					connection.destroy();
				}
			};
			if (delay > 0) {
				AndroidUtilities.runOnUIThread(r, delay);
			} else {
				r.run();
			}
		}
	}

	public boolean isOutgoing() {
		return isOutgoing;
	}

	public void handleNotificationAction(Intent intent) {
		if (!VoIPPreNotificationService.isCurrentServiceAction(this, intent)) return;
		if ((getPackageName() + ".END_CALL").equals(intent.getAction())) {
			stopForeground(true);
			hangUp();
		} else if ((getPackageName() + ".DECLINE_CALL").equals(intent.getAction())) {
			stopForeground(true);
			declineIncomingCall(DISCARD_REASON_LINE_BUSY, null);
		} else if ((getPackageName() + ".ANSWER_CALL").equals(intent.getAction())) {
			acceptIncomingCallFromNotification();
		}
	}

	private void acceptIncomingCallFromNotification() {
		showNotification();
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED || privateCall.video && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)) {
			try {
				PendingIntent.getActivity(VoIPService.this, 0, VoIPPreNotificationService.bindOwner(new Intent(VoIPService.this, VoIPPermissionActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), VoIPService.this), PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_ONE_SHOT).send();
			} catch (Exception x) {
				if (BuildVars.LOGS_ENABLED) {
					FileLog.e("Error starting permission activity", x);
				}
			}
			return;
		}
		acceptIncomingCall();
		try {
			PendingIntent.getActivity(VoIPService.this, 0, VoIPPreNotificationService.bindOwner(new Intent(VoIPService.this, getUIActivityClass()).setAction("voip"), VoIPService.this), PendingIntent.FLAG_MUTABLE).send();
		} catch (Exception x) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.e("Error starting incall activity", x);
			}
		}
	}

	public void updateOutputGainControlState() {
		if (hasRtmpStream()) {
			return;
		}
	}

	public int getAccount() {
		return currentAccount;
	}

	@Override
	public void didReceivedNotification(int id, int account, Object... args) {
		if (id == NotificationCenter.appDidLogout) {
			callEnded();
		}
	}

	public static boolean isAnyKindOfCallActive() {
		VoIPService service = getSharedInstance();
		return service != null && service.getCallState() != STATE_WAITING_INCOMING;
	}

	private boolean isFinished() {
		return currentState == STATE_ENDED || currentState == STATE_FAILED;
	}

	public int getRemoteAudioState() {
		return remoteAudioState;
	}

	public int getRemoteVideoState() {
		return remoteVideoState;
	}

	@TargetApi(Build.VERSION_CODES.O)
	private PhoneAccountHandle addAccountToTelecomManager() {
		TelecomManager tm = (TelecomManager) getSystemService(TELECOM_SERVICE);
		TLGen_User self = UserConfig.getInstance(currentAccount).getCurrentUser();
		PhoneAccountHandle handle = new PhoneAccountHandle(new ComponentName(this, TelegramConnectionService.class), "" + self.id);
		PhoneAccount account = new PhoneAccount.Builder(handle, ContactsController.formatName(self.first_name, self.last_name))
				.setCapabilities(PhoneAccount.CAPABILITY_SELF_MANAGED)
				.setIcon(Icon.createWithResource(this, R.drawable.ic_launcher_dr))
				.setHighlightColor(0xff2ca5e0)
				.addSupportedUriScheme("sip")
				.build();
		tm.registerPhoneAccount(account);
		return handle;
	}

	private static boolean isDeviceCompatibleWithConnectionServiceAPI() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
			return false;
		}
		return false;/*"angler".equals(Build.PRODUCT)            // Nexus 6P
				|| "bullhead".equals(Build.PRODUCT)        // Nexus 5X
				|| "sailfish".equals(Build.PRODUCT)        // Pixel
				|| "marlin".equals(Build.PRODUCT)        // Pixel XL
				|| "walleye".equals(Build.PRODUCT)        // Pixel 2
				|| "taimen".equals(Build.PRODUCT)        // Pixel 2 XL
				|| "blueline".equals(Build.PRODUCT)        // Pixel 3
				|| "crosshatch".equals(Build.PRODUCT)    // Pixel 3 XL
				|| MessagesController.getGlobalMainSettings().getBoolean("dbg_force_connection_service", false);*/
	}

	public interface StateListener {
		default void onStateChanged(int state) {

		}

		default void onSignalBarsCountChanged(int count) {

		}

		default void onAudioSettingsChanged() {

		}

		default void onMediaStateUpdated(int audioState, int videoState) {

		}

		default void onCameraSwitch(boolean isFrontFace) {

		}

		default void onCameraFirstFrameAvailable() {

		}

		default void onVideoAvailableChange(boolean isAvailable) {

		}

		default void onScreenOnChange(boolean screenOn) {

		}
	}

	public class CallConnection extends Connection {
		public CallConnection() {
			setConnectionProperties(PROPERTY_SELF_MANAGED);
			setAudioModeIsVoip(true);
		}

		@Override
		public void onCallAudioStateChanged(CallAudioState state) {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("ConnectionService call audio state changed: " + state);
			}
			checkIsNear();
			for (StateListener l : stateListeners) {
				l.onAudioSettingsChanged();
			}
		}

		@Override
		public void onDisconnect() {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("ConnectionService onDisconnect");
			}
			setDisconnected(new DisconnectCause(DisconnectCause.LOCAL));
			destroy();
			systemCallConnection = null;
			hangUp();
		}

		@Override
		public void onAnswer() {
			acceptIncomingCallFromNotification();
		}

		@Override
		public void onReject() {
			needPlayEndSound = false;
			declineIncomingCall(DISCARD_REASON_HANGUP, null);
		}

		@Override
		public void onShowIncomingCallUi() {
			startRinging();
		}

		@Override
		public void onStateChanged(int state) {
			super.onStateChanged(state);
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("ConnectionService onStateChanged " + stateToString(state));
			}
			if (state == Connection.STATE_ACTIVE) {
				ContactsController.getInstance(currentAccount).deleteConnectionServiceContact();
				didDeleteConnectionServiceContact = true;
			}
		}

		@Override
		public void onCallEvent(String event, Bundle extras) {
			super.onCallEvent(event, extras);
			if (BuildVars.LOGS_ENABLED)
				FileLog.d("ConnectionService onCallEvent " + event);
		}

		public void onSilence() {
			if (BuildVars.LOGS_ENABLED) {
				FileLog.d("onSlience");
			}
			stopRinging();
		}
	}

	public void processMessageUpdate(MessageObject messageObject) {
		if (messageObject == null) return;
		if (messageObject.messageOwner == null) return;
		if (messageObject.messageOwner.action instanceof TLGen_MessageAction_messageActionConferenceCall) {
			final long dialogId = messageObject.getDialogId();
			final int msg_id = messageObject.getId();
			final TLGen_MessageAction_messageActionConferenceCall action = (TLGen_MessageAction_messageActionConferenceCall) messageObject.messageOwner.action;

			if (groupCall != null) {
				final ChatObject.Call.InvitedUser invited = groupCall.invitedUsersMessageIds.get(dialogId);
				if (invited != null && invited.msg_id == msg_id) {
					final boolean calling = !action.missed && !action.active;
					if (invited.isCalling() != calling) {
						invited.calling = calling;
						groupCall.invitedUsersMessageIds.put(dialogId, invited);
						NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.groupCallUpdated, 0L, groupCall.call.id, false);
					}
				}
			}
		}
	}

	public static class SharedUIParams {
		public boolean tapToVideoTooltipWasShowed;
		public boolean cameraAlertWasShowed;
		public boolean wasVideoCall;
	}

	static int compareLibraryVersions(String a, String b) {
		final String[] as = a == null ? new String[0] : a.split("\\.");
		final String[] bs = b == null ? new String[0] : b.split("\\.");
		for (int i = 0, n = Math.max(as.length, bs.length); i < n; i++) {
			final int x = i < as.length ? Utilities.parseInt(as[i]) : 0;
			final int y = i < bs.length ? Utilities.parseInt(bs[i]) : 0;
			if (x != y) {
				return Integer.compare(x, y);
			}
		}
		return 0;
	}
}
