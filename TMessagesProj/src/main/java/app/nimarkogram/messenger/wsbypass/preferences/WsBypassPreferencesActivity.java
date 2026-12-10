/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.wsbypass.preferences;

import app.nimarkogram.messenger.wsbypass.WsRelayAuth;
import app.nimarkogram.messenger.wsbypass.voip.VoipRelayAuth;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.UserConfig;
import android.view.View;

import java.util.ArrayList;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ProxyListActivity;

import app.nimarkogram.messenger.preferences.BasePreferencesActivity;
import app.nimarkogram.messenger.wsbypass.WsBypassConfig;
import app.nimarkogram.messenger.wsbypass.WsBypassController;
import app.nimarkogram.messenger.wsbypass.voip.VoipBypassConfig;

public class WsBypassPreferencesActivity extends BasePreferencesActivity
        implements NotificationCenter.NotificationCenterDelegate {

    private static final int ID_ENABLED         = 200;
    private static final int ID_STATUS          = 201;
    private static final int ID_OPEN_PROXY      = 202;
    private static final int ID_VOIP_BYPASS     = 204;
    private static final int ID_SUSPEND_VPN     = 205;
    private static final int ID_WL              = 206;

    private final WsBypassController ctrl = WsBypassController.getInstance();

    private boolean resumed;
    private boolean statusPollScheduled;
    private final Runnable statusPoll = () -> {
        statusPollScheduled = false;
        if (resumed && WsBypassConfig.enabled) reload();
    };
    private void scheduleStatusPoll() {
        if (!resumed || statusPollScheduled) return;
        statusPollScheduled = true;
        AndroidUtilities.runOnUIThread(statusPoll, 1000);
    }

    @Override
    public String getTitle() {
        return LocaleController.getString(R.string.NM_WSB_Title);
    }

    @Override
    public boolean onFragmentCreate() {
        ctrl.setSettingsReloader(this::reload);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.proxySettingsChanged);
        return super.onFragmentCreate();
    }

    @Override
    public void onResume() {
        super.onResume();
        resumed = true;
        ctrl.setSettingsReloader(this::reload);
        if (WsBypassConfig.enabled) {
            WsRelayAuth.prefetchAsync(
                    UserConfig.selectedAccount);
            if (VoipBypassConfig.isVoipBypassEnabled()) {
                VoipRelayAuth.prefetchAsync(
                        UserConfig.selectedAccount);
            }
        }
        reload();
    }

    @Override
    public void onPause() {
        resumed = false;
        AndroidUtilities.cancelRunOnUIThread(statusPoll);
        statusPollScheduled = false;
        super.onPause();
    }

    @Override
    public void onFragmentDestroy() {
        resumed = false;
        ctrl.setSettingsReloader(null);
        AndroidUtilities.cancelRunOnUIThread(statusPoll);
        statusPollScheduled = false;
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.proxySettingsChanged);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.proxySettingsChanged) {
            reload();
        }
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final boolean enabled = WsBypassConfig.enabled;

        items.add(UItem.asHeader(LocaleController.getString(R.string.NM_SettingsSectionConnection)));
        items.add(UItem.asCheck(ID_ENABLED, LocaleController.getString(R.string.NM_WSB_Enable))
                .setChecked(enabled));

        String state = enabled ? ctrl.getConnectionState() : WsBypassController.STATE_OFF;
        String dot;
        String label;
        switch (state) {
            case WsBypassController.STATE_RUNNING:
                dot = "🟢";
                label = LocaleController.getString(R.string.NM_WSB_Status_Connected);
                break;
            case WsBypassController.STATE_STARTING:
                dot = "🟡";
                label = LocaleController.getString(R.string.NM_WSB_Status_Starting);
                break;
            case WsBypassController.STATE_FAILED:
                dot = "🔴";
                label = LocaleController.getString(R.string.NM_WSB_Status_Failed);
                break;
            case WsBypassController.STATE_VPN:
                dot = "🔵";
                label = LocaleController.getString(R.string.NM_WSB_Status_VpnSuspended);
                break;
            case WsBypassController.STATE_OFF:
            default:
                dot = "⚪";
                label = LocaleController.getString(R.string.NM_WSB_Status_Off);
                break;
        }
        CharSequence statusDetails = dot + "  " + label;
        items.add(asSettingsLink(ID_STATUS, IconBackgroundColors.BLUE,
                R.drawable.msg_info,
                LocaleController.getString(R.string.NM_WSB_StatusTitle), statusDetails));
        items.add(asSettingsLink(ID_WL, IconBackgroundColors.PURPLE, R.drawable.msg_permissions,
                LocaleController.getString(R.string.NM_WL_Title), LocaleController.getString(R.string.NM_WL_MaintenanceTitle)));
        if (enabled) {
            boolean terminal = WsBypassController.STATE_RUNNING.equals(state)
                    || WsBypassController.STATE_FAILED.equals(state)
                    || WsBypassController.STATE_VPN.equals(state);
            if (!terminal) scheduleStatusPoll();
        }
        items.add(asSettingsLink(ID_OPEN_PROXY, IconBackgroundColors.PURPLE,
                R.drawable.msg_link_2,
                LocaleController.getString(R.string.NM_WSB_OpenProxySettings)));
        items.add(UItem.asShadow(LocaleController.getString(R.string.NM_WSB_About)));

        items.add(UItem.asHeader(LocaleController.getString(R.string.NM_WSB_MiscHeader)));
        items.add(UItem.asCheck(ID_VOIP_BYPASS, LocaleController.getString(R.string.NM_WSB_VoIP_Enable))
                .setChecked(VoipBypassConfig.isVoipBypassEnabled()));
        items.add(UItem.asCheck(ID_SUSPEND_VPN,
                LocaleController.getString(R.string.NM_WSB_SuspendOnVpn))
                .setChecked(WsBypassConfig.suspendOnVpn));

        items.add(UItem.asShadow(""));
    }

    @Override
    public void onClick(UItem item, View view, int position, float x, float y) {
        if (item == null) return;
        switch (item.id) {
            case ID_WL:
                presentFragment(new WlPreferencesActivity());
                break;
            case ID_ENABLED:
                WsBypassConfig.setEnabled(!WsBypassConfig.enabled);
                updateCheckState(view, WsBypassConfig.enabled);
                if (WsBypassConfig.enabled) {
                    ctrl.ensureStarted();
                } else {
                    ctrl.stop();
                }
                reload();
                break;
            case ID_OPEN_PROXY:
                presentFragment(new ProxyListActivity());
                break;
            case ID_SUSPEND_VPN:
                WsBypassConfig.setSuspendOnVpn(!WsBypassConfig.suspendOnVpn);
                updateCheckState(view, WsBypassConfig.suspendOnVpn);
                ctrl.reevaluateForVpnToggle();
                reload();
                break;
            case ID_STATUS:
                if (WsBypassConfig.enabled) {
                    ctrl.ensureStarted();
                    reload();
                }
                break;
            case ID_VOIP_BYPASS:
                boolean newVal = !VoipBypassConfig.isVoipBypassEnabled();
                VoipBypassConfig.setVoipBypassEnabled(newVal);
                updateCheckState(view, newVal);
                if (newVal) {
                    VoipRelayAuth.prefetchAsync(
                            UserConfig.selectedAccount);
                }
                break;
        }
    }

    private void reload() {
        if (resumed && listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }
}
