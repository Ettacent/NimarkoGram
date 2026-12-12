/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.messenger.voip;

import static android.content.Context.AUDIO_SERVICE;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;


import android.os.Build;
import java.util.concurrent.atomic.AtomicInteger;


import androidx.annotation.RequiresApi;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

public class VoipAudioManager {

    private record SpeakerState(Object owner, boolean on) {}
    private volatile SpeakerState speakerState;
    private final AtomicInteger speakerGeneration = new AtomicInteger();
    private final AtomicInteger bluetoothGeneration = new AtomicInteger();

    private VoipAudioManager() {

    }

    private static final class InstanceHolder {
        static final VoipAudioManager instance = new VoipAudioManager();
    }

    public static VoipAudioManager get() {
        return InstanceHolder.instance;
    }

    /**
     * Sets the speakerphone on or off asynchronously.
     * On Samsung devices {@link AudioManager#setSpeakerphoneOn} and {@link AudioManager#isSpeakerphoneOn} take too much time.
     */
    public void setSpeakerphoneOn(boolean on) {
        final Object owner = VoIPService.currentAudioOwner();
        final int request = speakerGeneration.incrementAndGet();
        speakerState = new SpeakerState(owner, on);
        final AudioManager audioManager = getAudioManager();
        Utilities.globalQueue.postRunnable(() -> {
            if (request != speakerGeneration.get() || owner != VoIPService.currentAudioOwner()) return;
            audioManager.setSpeakerphoneOn(on);
        });
    }

    /**
     * Checks whether the speakerphone is on or off.
     * {@link AudioManager#isSpeakerphoneOn} is fast if {@link AudioManager#setSpeakerphoneOn} has not been called before.
     */
    public boolean isSpeakerphoneOn() {
        final SpeakerState state = speakerState;
        if (state != null && state.owner == VoIPService.currentAudioOwner()) return state.on;
        return getAudioManager().isSpeakerphoneOn();
    }

    @RequiresApi(api = Build.VERSION_CODES.M)
    public static boolean isBluetoothDevice(AudioDeviceInfo device) {
        if (device == null) {
            return false;
        }
        int type = device.getType();
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
            return true;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && type == AudioDeviceInfo.TYPE_HEARING_AID) {
            return true;
        }
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER);
    }

    public AudioDeviceInfo findBluetoothDevice() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return null;
        }
        for (AudioDeviceInfo device : getAudioManager().getAvailableCommunicationDevices()) {
            if (isBluetoothDevice(device)) {
                return device;
            }
        }
        return null;
    }

    public boolean isBluetoothOn() {
        AudioManager audioManager = getAudioManager();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return isBluetoothDevice(audioManager.getCommunicationDevice());
        }
        return audioManager.isBluetoothScoOn();
    }

    private boolean currentBluetoothRequest(Object owner, int request) {
        return request == bluetoothGeneration.get() && owner == VoIPService.currentAudioOwner();
    }

    private void rejectBluetooth(Object owner, int request, SpeakerState pending) {
        AndroidUtilities.runOnUIThread(() -> {
            if (!currentBluetoothRequest(owner, request)) return;
            if (speakerState == pending) speakerState = null;
            VoIPService.onBluetoothRouteRejected(owner);
        });
    }

    public void startBluetooth() {
        final AudioManager audioManager = getAudioManager();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            audioManager.startBluetoothSco();
            return;
        }
        final Object owner = VoIPService.currentAudioOwner();
        final int request = bluetoothGeneration.incrementAndGet();
        final SpeakerState pending = new SpeakerState(owner, false);
        final AudioDeviceInfo device;
        try {
            device = findBluetoothDevice();
        } catch (RuntimeException error) {
            FileLog.e(error);
            rejectBluetooth(owner, request, pending);
            return;
        }
        if (device == null) {
            rejectBluetooth(owner, request, pending);
            return;
        }
        final int deviceId = device.getId();
        speakerState = pending;
        if (!Utilities.globalQueue.postRunnable(() -> {
            if (!currentBluetoothRequest(owner, request)) return;
            try {
                AudioDeviceInfo current = findBluetoothDevice();
                if (!currentBluetoothRequest(owner, request)) return;
                if (current != null && current.getId() == deviceId && audioManager.setCommunicationDevice(current)) return;
            } catch (RuntimeException error) {
                FileLog.e(error);
            }
            rejectBluetooth(owner, request, pending);
        })) rejectBluetooth(owner, request, pending);
    }

    public void stopBluetooth() {
        final AudioManager audioManager = getAudioManager();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            audioManager.stopBluetoothSco();
            return;
        }
        final Object owner = VoIPService.currentAudioOwner();
        final int request = bluetoothGeneration.incrementAndGet();
        Utilities.globalQueue.postRunnable(() -> {
            if (!currentBluetoothRequest(owner, request)) return;
            try {
                if (isBluetoothDevice(audioManager.getCommunicationDevice()) && currentBluetoothRequest(owner, request)) {
                    audioManager.clearCommunicationDevice();
                }
            } catch (RuntimeException error) {
                FileLog.e(error);
            }
        });
    }

    public void setBluetoothOn(boolean on) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (on) {
                startBluetooth();
            } else {
                stopBluetooth();
            }
        } else {
            getAudioManager().setBluetoothScoOn(on);
        }
    }
    public void isBluetoothAndSpeakerOnAsync(Utilities.Callback2<Boolean, Boolean> onDone) {
        Utilities.globalQueue.postRunnable(() -> {
            AudioManager audioManager = getAudioManager();
            boolean isBluetoothOn = isBluetoothOn();
            boolean isSpeakerphoneOn = audioManager.isSpeakerphoneOn();
            AndroidUtilities.runOnUIThread(() -> onDone.run(isBluetoothOn, isSpeakerphoneOn));
        });
    }

    private AudioManager getAudioManager() {
        return (AudioManager) ApplicationLoader.applicationContext.getSystemService(AUDIO_SERVICE);
    }
}
