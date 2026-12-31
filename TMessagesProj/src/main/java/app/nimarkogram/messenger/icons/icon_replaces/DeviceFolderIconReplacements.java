/* Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.icons.icon_replaces;

import org.telegram.messenger.R;

final class DeviceFolderIconReplacements {
    private DeviceFolderIconReplacements() {}

    static void apply(BaseIconReplace pack) {
        if (pack instanceof SolarIconReplace) {
            pack.replaces.put(R.drawable.device_desktop_osx, R.drawable.ng_device_desktop_osx_solar);
            pack.replaces.put(R.drawable.device_desktop_other, R.drawable.ng_device_desktop_other_solar);
            pack.replaces.put(R.drawable.device_desktop_win, R.drawable.ng_device_desktop_win_solar);
            pack.replaces.put(R.drawable.device_phone_android, R.drawable.ng_device_phone_android_solar);
            pack.replaces.put(R.drawable.device_phone_ios, R.drawable.ng_device_phone_ios_solar);
            pack.replaces.put(R.drawable.device_tablet_android, R.drawable.ng_device_tablet_android_solar);
            pack.replaces.put(R.drawable.device_tablet_ios, R.drawable.ng_device_tablet_ios_solar);
            pack.replaces.put(R.drawable.device_web_chrome, R.drawable.ng_device_web_chrome_solar);
            pack.replaces.put(R.drawable.device_web_edge, R.drawable.ng_device_web_edge_solar);
            pack.replaces.put(R.drawable.device_web_firefox, R.drawable.ng_device_web_firefox_solar);
            pack.replaces.put(R.drawable.device_web_opera, R.drawable.ng_device_web_opera_solar);
            pack.replaces.put(R.drawable.device_web_other, R.drawable.ng_device_web_other_solar);
            pack.replaces.put(R.drawable.device_web_safari, R.drawable.ng_device_web_safari_solar);
            return;
        }
        if (pack instanceof PlumpyFullReplace) {
            pack.replaces.put(R.drawable.device_tablet_ios, R.drawable.ng_device_tablet_ios_plumpy);
            return;
        }
        if (!(pack instanceof LiquidGlassFullReplace)) {
            return;
        }
        pack.replaces.put(R.drawable.device_phone_ios, R.drawable.ng_device_phone_ios_liquid);
        pack.replaces.put(R.drawable.device_web_firefox, R.drawable.ng_device_web_firefox_liquid);
        pack.replaces.put(R.drawable.device_web_opera, R.drawable.ng_device_web_opera_liquid);
        pack.replaces.put(R.drawable.device_web_edge, R.drawable.ng_device_web_edge_liquid);
        pack.replaces.put(R.drawable.device_web_other, R.drawable.ng_device_web_other_liquid);
        pack.replaces.put(R.drawable.files_folder, R.drawable.msg2_folder_liquid);
        pack.replaces.put(R.drawable.files_folder_solar, R.drawable.msg2_folder_liquid);
        pack.replaces.put(R.drawable.device_tablet_ios, R.drawable.ng_polish_device_tablet_ios_liquid);
        pack.replaces.put(R.drawable.device_tablet_android, R.drawable.ng_polish_device_tablet_android_liquid);
    }
}
