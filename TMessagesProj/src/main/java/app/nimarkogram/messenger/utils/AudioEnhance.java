
/* Modifications Copyright (C) 2026 Ettacent */


package app.nimarkogram.messenger.utils;

import app.nimarkogram.messenger.AppConfig;

public final class AudioEnhance {

    private AudioEnhance() {}

    public static int getAudioSource() {
        return AppConfig.getMediaRecorderAudioSource();
    }

}
