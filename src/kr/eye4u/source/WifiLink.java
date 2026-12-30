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
    private WifiP2pManager m; private WifiP2pManager.Channel ch; private BroadcastReceiver rx; private boolean on, joining, joined; private int tries;
    /** 어디까지 갔는지: 0 찾는 중, 1 연결하는 중, 2 연결됨. seen은 보인 기기 수, bad는 안드로이드가 알려 준 실패 번호 */
    volatile int stage, seen, bad = -1;
    WifiLink(Context c, String n, String mc, Done d) { ctx = c.getApplicationContext(); name = n; mac = mc; done = d; }
    void wifiName(String w) { wifi = w; }

    // ---------- 두 번째 방법: 안경이 연 핫스팟에 붙는다 ----------
    private volatile android.net.Network net; private android.net.ConnectivityManager.NetworkCallback hot;
    /** 안경이 알려 준 이름과 비밀번호로 이 앱만 붙는다. 안드로이드가 연결 창을 띄운다(10 이상) */
    void hotspot(final String ssid, final String pass) { main.post(new Runnable() { public void run() {
        if (hot != null || Build.VERSION.SDK_INT < 29) return; final android.net.ConnectivityManager cm = (android.net.ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE); stage = 1;
        try {
            android.net.wifi.WifiNetworkSpecifier.Builder b = new android.net.wifi.WifiNetworkSpecifier.Builder().setSsid(ssid); if (pass.length() >= 8) b.setWpa2Passphrase(pass);
            android.net.NetworkRequest q = new android.net.NetworkRequest.Builder().addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI).removeCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(b.build()).build();
            hot = new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onLinkPropertiesChanged(android.net.Network n, android.net.LinkProperties p) {
                    if (hot != this || net != null) return; net = n; stage = 2; String at = null; for (android.net.RouteInfo r : p.getRoutes()) if (r.getGateway() instanceof java.net.Inet4Address && !r.getGateway().isAnyLocalAddress()) at = r.getGateway().getHostAddress();
                    if (at == null) for (android.net.LinkAddress a : p.getLinkAddresses()) if (a.getAddress() instanceof java.net.Inet4Address) { String s = a.getAddress().getHostAddress(); at = s.substring(0, s.lastIndexOf('.') + 1) + "1"; }
                    done.joined(false, at);
                }
                @Override public void onLost(android.net.Network n) { if (hot == this && n.equals(net)) { net = null; stage = 1; done.gone(); } }
                @Override public void onUnavailable() { if (hot == this) bad = 90; }
            };
            cm.requestNetwork(q, hot, main, 40000);
        } catch (RuntimeException e) { bad = 91; hot = null; }
    } }); }
    private void leave() { android.net.ConnectivityManager.NetworkCallback c = hot; hot = null; net = null; if (c != null) try { ((android.net.ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE)).unregisterNetworkCallback(c); } catch (RuntimeException ignored) { } }

    void start() { main.post(new Runnable() { public void run() {
        m = (WifiP2pManager) ctx.getSystemService(Context.WIFI_P2P_SERVICE); if (m == null) return; ch = m.initialize(ctx, Looper.getMainLooper(), null); if (ch == null) return; on = true;
        rx = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) {
            if (!on) return;
            if (WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(i.getAction())) peers(); else info();
        } };
        IntentFilter f = new IntentFilter(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION); f.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(rx, f, Context.RECEIVER_EXPORTED); else ctx.registerReceiver(rx, f);
        // HeyCyan 앱이 만든 연결이 남아 있으면 그대로 쓴다. 다른 기기와의 연결은 건드리지 않는다
        try { m.requestGroupInfo(ch, new WifiP2pManager.GroupInfoListener() { public void onGroupInfoAvailable(WifiP2pGroup g) {
            if (!on || g == null || joined) return; boolean ours = g.getOwner() != null && Cyan.mine(g.getOwner().deviceName, g.getOwner().deviceAddress, name, mac, wifi);
            for (WifiP2pDevice d : g.getClientList()) ours |= Cyan.mine(d.deviceName, d.deviceAddress, name, mac, wifi); if (ours) { joining = true; stage = 1; info(); }
        } }); } catch (RuntimeException ignored) { }
        look.run();
    } }); }
    private final Runnable look = new Runnable() { public void run() {
        if (!on || joined) return; if (!joining) try { m.discoverPeers(ch, new WifiP2pManager.ActionListener() { public void onSuccess() { } public void onFailure(int r) { bad = r; } }); peers(); } catch (RuntimeException ignored) { } main.postDelayed(this, 4000);
    } };
    private void peers() {
        if (joining || joined) return;
        try { m.requestPeers(ch, new WifiP2pManager.PeerListListener() { public void onPeersAvailable(WifiP2pDeviceList l) {
            if (!on || joining || joined) return; seen = Math.max(seen, l.getDeviceList().size()); for (WifiP2pDevice d : l.getDeviceList()) if (Cyan.mine(d.deviceName, d.deviceAddress, name, mac, wifi)) { join(d); return; }
        } }); } catch (RuntimeException ignored) { }
    }
    private void join(WifiP2pDevice d) {
        joining = true; stage = 1; WifiP2pConfig c = new WifiP2pConfig(); if (++tries == 2) c.groupOwnerIntent = 0; else if (tries > 2) c.groupOwnerIntent = 15;      // 누가 주인이 될지 바꿔 가며 c.deviceAddress = d.deviceAddress; c.wps.setup = WpsInfo.PBC;
        final Runnable retry = new Runnable() { public void run() { if (on && !joined) { try { m.cancelConnect(ch, null); } catch (RuntimeException ignored) { } joining = false; stage = 0; main.removeCallbacks(look); look.run(); } } };
        try { m.connect(ch, c, new WifiP2pManager.ActionListener() { public void onSuccess() { main.postDelayed(retry, 14000); } public void onFailure(int r) { bad = r; main.postDelayed(retry, 1000); } }); } catch (RuntimeException e) { joining = false; }
    }
    private void info() {
        try { m.requestConnectionInfo(ch, new WifiP2pManager.ConnectionInfoListener() { public void onConnectionInfoAvailable(WifiP2pInfo i) {
            if (!on) return;
            if (i != null && i.groupFormed) { if (joining && !joined) { joined = true; stage = 2; done.joined(i.isGroupOwner, i.groupOwnerAddress == null ? null : i.groupOwnerAddress.getHostAddress()); } }
            else if (joined) { joined = joining = false; done.gone(); }
        } }); } catch (RuntimeException ignored) { }
    }
    /** 안경 Wi-Fi로만 나가는 소켓. way를 바꿔 가며 부르면 다른 방법을 쓴다 */
    java.net.Socket socket(Context c, String host, int way) throws java.io.IOException {
        android.net.Network w = this.net; if (w != null) return w.getSocketFactory().createSocket();
        String net = host.substring(0, host.lastIndexOf('.') + 1); android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (way % 3 == 0 && cm != null) for (android.net.Network n : cm.getAllNetworks()) {
            android.net.LinkProperties p = cm.getLinkProperties(n); if (p == null) continue; boolean ok = p.getInterfaceName() != null && p.getInterfaceName().startsWith("p2p");
            for (android.net.LinkAddress a : p.getLinkAddresses()) ok |= String.valueOf(a.getAddress().getHostAddress()).startsWith(net); if (ok) return n.getSocketFactory().createSocket();
        }
        java.net.Socket s = new java.net.Socket();
        if (way % 3 != 2) for (java.net.NetworkInterface i : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) for (java.net.InetAddress a : java.util.Collections.list(i.getInetAddresses()))
            if (String.valueOf(a.getHostAddress()).startsWith(net)) { s.bind(new java.net.InetSocketAddress(a, 0)); return s; }
        return s;
    }
    void stop() { main.post(new Runnable() { public void run() {
        leave(); if (!on) return; on = false; main.removeCallbacks(look); try { ctx.unregisterReceiver(rx); } catch (RuntimeException ignored) { }
        try { m.stopPeerDiscovery(ch, null); if (joined) m.removeGroup(ch, null); else if (joining) m.cancelConnect(ch, null); } catch (RuntimeException ignored) { }
        final WifiP2pManager.Channel c = ch; main.postDelayed(new Runnable() { public void run() { if (Build.VERSION.SDK_INT >= 27) c.close(); } }, 1500);
    } }); }
}
