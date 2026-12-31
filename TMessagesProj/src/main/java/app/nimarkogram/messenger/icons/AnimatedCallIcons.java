/* Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.icons;

import org.telegram.messenger.R;

public final class AnimatedCallIcons {
    private AnimatedCallIcons() {}

    private static final float GROUP_MIC = 33.5f / 60f;
    private static final float GROUP_HAND = 41f / 60f;
    private static final float MEMBER_MIC = 22f / 32f;
    private static final float MEMBER_HAND = 23f / 32f;

    static boolean isMicrophone(int id) {
        return id == R.drawable.calls_unmute || id == R.drawable.calls_mute_mini;
    }

    static boolean needsContentBounds(int id) {
        return isMicrophone(id) || id == R.drawable.msg_handdown
                || id == R.drawable.input_notify_on || id == R.drawable.input_notify_off || id == R.drawable.ic_action_play;
    }

    public static final int DEVICE_END_FRAME = 36;

    public static AnimatedIconSpec device(int id) {
        final float tilt;
        final float lift;
        if (id == R.drawable.device_web_chrome || id == R.drawable.device_web_safari) {
            tilt = 22f;
            lift = .008f;
        } else if (id == R.drawable.device_web_firefox || id == R.drawable.device_web_edge) {
            tilt = -14f;
            lift = .018f;
        } else if (id == R.drawable.device_desktop_osx || id == R.drawable.device_desktop_win || id == R.drawable.device_desktop_other) {
            tilt = 0f;
            lift = .045f;
        } else {
            tilt = 8f;
            lift = .025f;
        }
        return AnimatedIconSpec.single(id).withScale(.48f).withMotion(new float[][]{
                {0, 0, 0, 1, 1, 0, 1},
                {3, 0, .18f * lift, .98f, .98f, -.10f * tilt, 1},
                {6, 0, .37f * lift, .95f, .94f, -.22f * tilt, 1},
                {8, 0, .30f * lift, .96f, .96f, -.18f * tilt, 1},
                {11, 0, -.40f * lift, 1.023f, 1.046f, .37f * tilt, 1},
                {14, 0, -.91f * lift, 1.072f, 1.084f, .90f * tilt, 1},
                {16, 0, -lift, 1.08f, 1.08f, tilt, 1},
                {18, 0, -.90f * lift, 1.071f, 1.064f, .89f * tilt, 1},
                {21, 0, -.40f * lift, 1.04f, 1.02f, .44f * tilt, 1},
                {25, 0, .08f * lift, 1.006f, .983f, -.06f * tilt, 1},
                {28, 0, .13f * lift, .994f, .99f, -.105f * tilt, 1},
                {32, 0, .04f * lift, .998f, .999f, -.029f * tilt, 1},
                {DEVICE_END_FRAME, 0, 0, 1, 1, 0, 1}
        });
    }

    public static AnimatedIconSpec get(int rawRes) {
        if (rawRes == R.raw.call_mute) {
            return AnimatedIconSpec.pair(R.drawable.calls_unmute, R.drawable.calls_mute_mini, 3, 17)
                    .withAlignedTransition().withScale(25f / 53.5f).withMotion(CallIconMotion.TOGGLE)
                    .fitContent(1f);
        }
        if (rawRes == R.raw.video_stop) {
            return AnimatedIconSpec.pair(R.drawable.calls_video, R.drawable.calls_camera_mini, 3, 17).withAlignedTransition().withScale(.5f).withMotion(CallIconMotion.TOGGLE);
        }
        if (rawRes == R.raw.camera_flip2) {
            return AnimatedIconSpec.pulse(R.drawable.msg_photo_switch2).withScale(.5f).withMotion(CallIconMotion.CAMERA_BUTTON);
        }
        if (rawRes == R.raw.camera_flip) {
            return AnimatedIconSpec.pulse(R.drawable.camera_revert1).withPulseFrames(0, 17, 18, 38).withMotion(CallIconMotion.CAMERA);
        }
        if (rawRes == R.raw.speaker_to_bt) {
            return AnimatedIconSpec.pair(R.drawable.calls_speaker, R.drawable.calls_bluetooth, 0, 30).withScale(.5f).withMotion(CallIconMotion.TOGGLE);
        }
        if (rawRes == R.raw.bt_to_speaker) {
            return AnimatedIconSpec.pair(R.drawable.calls_bluetooth, R.drawable.calls_speaker, 0, 20).withScale(.5f).withMotion(CallIconMotion.BLUETOOTH_TO_SPEAKER);
        }
        if (rawRes == R.raw.speaker) {
            return AnimatedIconSpec.frames(new int[]{
                    R.drawable.calls_speaker, AnimatedIconSpec.slashed(R.drawable.calls_speaker),
                    AnimatedIconSpec.slashed(R.drawable.calls_speaker), R.drawable.calls_speaker, R.drawable.calls_speaker
            }, new float[]{0, 16, 17, 32, 33});
        }
        if (rawRes == R.raw.voice_outlined) {
            return AnimatedIconSpec.frames(new int[]{
                    R.drawable.calls_unmute, R.drawable.calls_mute_mini, R.drawable.calls_unmute
            }, new float[]{0, 12, 23}).withAlignedTransition();
        }
        if (rawRes == R.raw.voice_muted) {
            return AnimatedIconSpec.frames(new int[]{
                    R.drawable.calls_unmute, R.drawable.calls_mute_mini, R.drawable.calls_unmute
            }, new float[]{0, 14, 28}).withAlignedTransition().fitContent(.9f);
        }
        if (rawRes == R.raw.voice_outlined2) {
            return AnimatedIconSpec.frames(new int[]{
                    R.drawable.msg_handdown, R.drawable.calls_mute_mini, R.drawable.calls_mute_mini,
                    R.drawable.calls_unmute, R.drawable.calls_unmute, R.drawable.calls_mute_mini, R.drawable.msg_handdown
            }, new float[]{0, 20, 21, 41, 43, 63, 83}).withAlignedTransition()
                    .fitContent(MEMBER_MIC, R.drawable.msg_handdown, MEMBER_HAND);
        }
        if (rawRes == R.raw.voice_mini) {
            return AnimatedIconSpec.frames(new int[]{
                    R.drawable.msg_handdown, R.drawable.calls_mute_mini,
                    R.drawable.calls_mute_mini, R.drawable.calls_unmute,
                    R.drawable.calls_unmute, R.drawable.calls_mute_mini,
                    R.drawable.calls_mute_mini, R.drawable.msg_handdown,
                    R.drawable.calls_unmute, R.drawable.msg_handdown
            }, new float[]{0, 35, 36, 68, 69, 98, 99, 135, 136, 171}).withAlignedTransition()
                    .fitContent(GROUP_MIC, R.drawable.msg_handdown, GROUP_HAND);
        }
        if (rawRes == R.raw.voip_filled) {
            return AnimatedIconSpec.frames(new int[]{
                    R.drawable.msg_handdown, R.drawable.calls_mute_mini,
                    R.drawable.calls_mute_mini, R.drawable.calls_unmute,
                    R.drawable.calls_unmute, R.drawable.calls_mute_mini,
                    R.drawable.calls_mute_mini, R.drawable.msg_handdown,
                    R.drawable.calls_unmute, R.drawable.msg_handdown,
                    R.drawable.input_notify_on, R.drawable.input_notify_off,
                    R.drawable.input_notify_on, R.drawable.calls_mute_mini,
                    R.drawable.input_notify_on, R.drawable.msg_handdown,
                    R.drawable.input_notify_off, R.drawable.msg_handdown,
                    R.drawable.input_notify_off, R.drawable.input_notify_on,
                    R.drawable.input_notify_off, R.drawable.calls_mute_mini,
                    R.drawable.ic_action_play, R.drawable.calls_mute_mini
            }, new float[]{0, 35, 36, 68, 69, 98, 99, 135, 136, 172, 173, 201,
                    202, 236, 237, 273, 274, 310, 311, 343, 344, 375, 376, 403}).withAlignedTransition()
                    .fitContent(GROUP_MIC, R.drawable.msg_handdown, GROUP_HAND);
        }
        if (rawRes == R.raw.hand_1) {
            return AnimatedIconSpec.pulse(R.drawable.msg_handdown)
                    .withPulseFrames(0, 119, 120, 239, 240, 419, 420, 539, 540, 719).fitContent(MEMBER_HAND);
        }
        if (rawRes == R.raw.hand_2) {
            return AnimatedIconSpec.pulse(R.drawable.msg_handdown)
                    .withPulseFrames(0, 119, 120, 239, 240, 419, 420, 539).fitContent(GROUP_HAND);
        }
        if (rawRes == R.raw.call_accept) {
            return AnimatedIconSpec.pulse(R.drawable.msg_calls).withPulseFrames(0, 45).withScale(.5f).withMotion(CallIconMotion.ACCEPT);
        }
        if (rawRes == R.raw.star_stroke) {
            return AnimatedIconSpec.single(R.drawable.ic_rating_star);
        }
        if (rawRes == R.raw.star_fill) {
            return AnimatedIconSpec.single(R.drawable.ic_rating_star_filled);
        }
        if (rawRes == R.raw.safari_30) {
            return device(R.drawable.device_web_safari);
        }
        if (rawRes == R.raw.edge_30) {
            return device(R.drawable.device_web_edge);
        }
        if (rawRes == R.raw.chrome_30) {
            return device(R.drawable.device_web_chrome);
        }
        if (rawRes == R.raw.firefox_30) {
            return device(R.drawable.device_web_firefox);
        }
        if (rawRes == R.raw.ubuntu_30) {
            return device(R.drawable.device_desktop_other);
        }
        if (rawRes == R.raw.linux_30) {
            return device(R.drawable.device_desktop_other);
        }
        if (rawRes == R.raw.ipad_30) {
            return device(R.drawable.device_tablet_ios);
        }
        if (rawRes == R.raw.iphone_30) {
            return device(R.drawable.device_phone_ios);
        }
        if (rawRes == R.raw.windows_30) {
            return device(R.drawable.device_desktop_win);
        }
        if (rawRes == R.raw.mac_30) {
            return device(R.drawable.device_desktop_osx);
        }
        if (rawRes == R.raw.android_30) {
            return device(R.drawable.device_phone_android);
        }
        return null;
    }

    public static int[] drawableIds() {
        return new int[]{
                R.drawable.calls_unmute, R.drawable.calls_mute_mini, R.drawable.calls_video,
                R.drawable.calls_camera_mini, R.drawable.camera_revert1, R.drawable.msg_photo_switch2, R.drawable.calls_speaker,
                R.drawable.calls_bluetooth, R.drawable.msg_handdown, R.drawable.input_notify_on,
                R.drawable.input_notify_off, R.drawable.ic_action_play, R.drawable.msg_calls,
                R.drawable.ic_rating_star, R.drawable.ic_rating_star_filled,
                R.drawable.device_web_safari, R.drawable.device_web_edge, R.drawable.device_web_chrome,
                R.drawable.device_web_firefox, R.drawable.device_desktop_other, R.drawable.device_tablet_ios,
                R.drawable.device_phone_ios, R.drawable.device_desktop_win, R.drawable.device_desktop_osx,
                R.drawable.device_phone_android
        };
    }
}
