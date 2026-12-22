package com.tj.fastwifi;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** After a restart (or an update of the app) whatever was on is on again: the phone's relay, or the tablet's VPN. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        String role = Prefs.role(c);
        if ("tablet".equals(role) && Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) {
            TabletNet.restarted(c);
        }
        if ("phone".equals(role) && Prefs.phoneOn(c)) {
            PhoneService.start(c);
        } else if ("tablet".equals(role) && Prefs.tabletOn(c) && TabletVpn.consent(c)) {
            TabletVpn.start(c);
        }
    }
}
