package kr.eye4u.source;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.WpsInfo;
import android.net.wifi.p2p.*;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/** 안경이 켠 Wi-Fi Direct에 붙는다. 휴대폰이 쓰던 인터넷 Wi-Fi는 그대로 둔다. */
@SuppressLint("MissingPermission")
final class WifiLink {
    interface Done { void joined(boolean phoneIsHost, String hostIp); void gone(); }
    private final Context ctx; private final Handler main = new Handler(Looper.getMainLooper()); private final Done done; private final String name, mac; private volatile String wifi;
    private WifiP2pManager m; private WifiP2pManager.Channel ch; private BroadcastReceiver rx; private boolean on, joining, joined;
    WifiLink(Context c, String n, String mc, Done d) { ctx = c.getApplicationContext(); name = n; mac = mc; done = d; }
    void wifiName(String w) { wifi = w; }

    void start() { main.post(new Runnable() { public void run() {
        m = (WifiP2pManager) ctx.getSystemService(Context.WIFI_P2P_SERVICE); if (m == null) return; ch = m.initialize(ctx, Looper.getMainLooper(), null); if (ch == null) return; on = true;
        rx = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) {
            if (!on) return;
            if (WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(i.getAction())) peers(); else info();
        } };
        IntentFilter f = new IntentFilter(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION); f.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(rx, f, Context.RECEIVER_EXPORTED); else ctx.registerReceiver(rx, f);
        look.run();
    } }); }
    private final Runnable look = new Runnable() { public void run() {
        if (!on || joined) return; if (!joining) try { m.discoverPeers(ch, null); peers(); } catch (RuntimeException ignored) { } main.postDelayed(this, 4000);
    } };
    private void peers() {
        if (joining || joined) return;
        try { m.requestPeers(ch, new WifiP2pManager.PeerListListener() { public void onPeersAvailable(WifiP2pDeviceList l) {
            if (!on || joining || joined) return; for (WifiP2pDevice d : l.getDeviceList()) if (Cyan.mine(d.deviceName, d.deviceAddress, name, mac, wifi)) { join(d); return; }
        } }); } catch (RuntimeException ignored) { }
    }
    private void join(WifiP2pDevice d) {
        joining = true; WifiP2pConfig c = new WifiP2pConfig(); c.deviceAddress = d.deviceAddress; c.wps.setup = WpsInfo.PBC;
        final Runnable retry = new Runnable() { public void run() { if (on && !joined) { try { m.cancelConnect(ch, null); } catch (RuntimeException ignored) { } joining = false; } } };
        try { m.connect(ch, c, new WifiP2pManager.ActionListener() { public void onSuccess() { main.postDelayed(retry, 12000); } public void onFailure(int r) { main.postDelayed(retry, 1000); } }); } catch (RuntimeException e) { joining = false; }
    }
    private void info() {
        try { m.requestConnectionInfo(ch, new WifiP2pManager.ConnectionInfoListener() { public void onConnectionInfoAvailable(WifiP2pInfo i) {
            if (!on) return;
            if (i != null && i.groupFormed) { if (joining && !joined) { joined = true; done.joined(i.isGroupOwner, i.groupOwnerAddress == null ? null : i.groupOwnerAddress.getHostAddress()); } }
            else if (joined) { joined = joining = false; done.gone(); }
        } }); } catch (RuntimeException ignored) { }
    }
    void stop() { main.post(new Runnable() { public void run() {
        if (!on) return; on = false; main.removeCallbacks(look); try { ctx.unregisterReceiver(rx); } catch (RuntimeException ignored) { }
        try { m.stopPeerDiscovery(ch, null); if (joined) m.removeGroup(ch, null); else if (joining) m.cancelConnect(ch, null); } catch (RuntimeException ignored) { }
        final WifiP2pManager.Channel c = ch; main.postDelayed(new Runnable() { public void run() { if (Build.VERSION.SDK_INT >= 27) c.close(); } }, 1500);
    } }); }
}
