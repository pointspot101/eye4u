package kr.eye4u.source;

import android.annotation.SuppressLint;
import android.bluetooth.*;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import java.util.ArrayDeque;
import java.util.UUID;

/**
 * HeyCyan 계열 안경과의 블루투스(BLE) 연결. 질문할 때마다 다시 붙지 않도록 쓰고 난 뒤 2분 동안 유지한다.
 * 모든 상태는 한 스레드에서만 바꾼다.
 */
@SuppressLint("MissingPermission")
final class GlassesLink {
    interface Owner { void up(); void down(String why); void packet(Cyan.Packet p); void status(String s); }
    private static GlassesLink one;
    static synchronized GlassesLink get(Context c) { if (one == null) one = new GlassesLink(c.getApplicationContext()); return one; }

    private static final UUID SVC = UUID.fromString(Cyan.SERVICE), IN = UUID.fromString(Cyan.NOTIFY), OUT = UUID.fromString(Cyan.WRITE), CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final int TRIES = 6;
    final Handler h; private final Context ctx; private Owner owner; private String mac; private BluetoothGatt gatt; private BluetoothGattCharacteristic out; private boolean ready, mtuDone; private int gen, tries; private boolean bonded;
    /** 암호화된 연결인가. 안경이 알려 준다. -1 모름, 0 아님, 1 맞음 */
    int crypt = -1;
    /** 안경 배터리 퍼센트. -1 모름 */
    volatile int battery = -1;
    int battery() { return battery; }
    /** 실시간 영상을 원하는가. 안경은 켜지는 중(4초쯤)에 받은 끄기 명령을 잃어버려 카메라가 켜진 채 남으므로, 늦게 켜졌다고 답하면 다시 끈다 */
    boolean live;
    private final Cyan.Joiner joiner = new Cyan.Joiner(); private final ArrayDeque<byte[]> line = new ArrayDeque<byte[]>(); private boolean sending;
    private GlassesLink(Context c) { ctx = c; HandlerThread t = new HandlerThread("glasses"); t.start(); h = new Handler(t.getLooper()); }

    void attach(final Owner o, final String to) { h.post(new Runnable() { public void run() {
        h.removeCallbacks(rest); owner = o; if (ready && to.equals(mac)) { o.up(); return; }
        if (gatt != null && to.equals(mac)) return;      // 연결하는 중
        shut(); mac = to; tries = 0; open();
    } }); }
    void detach(final Owner o) { h.post(new Runnable() { public void run() { if (owner != o) return; owner = null; h.removeCallbacks(rest); h.postDelayed(rest, 120000); } }); }
    private final Runnable rest = new Runnable() { public void run() { if (owner == null) shut(); } };
    /** 연결돼 있는 동안 1분마다 배터리를 물어본다 */
    private final Runnable askBatt = new Runnable() { public void run() { if (!ready) return; send(Cyan.BATTERY, Cyan.ASK_BATTERY); h.postDelayed(this, 60000); } };
    boolean ready() { return ready; }
    String mac() { return mac; }
    String name() { try { return gatt == null ? "" : String.valueOf(gatt.getDevice().getName()); } catch (RuntimeException e) { return ""; } }

    /** 안경 스레드에서만 부른다 */
    void send(int cmd, byte... p) { if (!ready) return; line.add(Cyan.pack(cmd, p)); pump(); }
    private void pump() {
        if (sending || line.isEmpty() || !ready) return; byte[] b = line.poll(); sending = true; boolean ok;
        if (Build.VERSION.SDK_INT >= 33) ok = gatt.writeCharacteristic(out, b, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) == BluetoothStatusCodes.SUCCESS;
        else { out.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE); out.setValue(b); ok = gatt.writeCharacteristic(out); }
        if (!ok) line.addFirst(b); h.removeCallbacks(sent); h.postDelayed(sent, ok ? 1500 : 60);
    }
    private final Runnable sent = new Runnable() { public void run() { sending = false; pump(); } };

    private void open() {
        BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE); BluetoothAdapter a = bm == null ? null : bm.getAdapter();
        if (a == null || !a.isEnabled()) { lost("블루투스가 꺼져 있습니다. 블루투스를 켜고 다시 시작해 주세요"); return; }
        final int my = ++gen; tries++; ready = mtuDone = false; crypt = -1; joiner.reset(); line.clear(); sending = false; if (tries == 1 && owner != null) owner.status("안경에 연결하는 중입니다. HeyCyan이 켜져 있으면 강제 종료해 주세요");
        final boolean auto = tries >= 4;      // 몇 번 실패하면 느긋하게(autoConnect) 기다리는 방식으로 바꾼다
        try { BluetoothDevice d = a.getRemoteDevice(mac); gatt = d.connectGatt(ctx, auto, new Back(my), BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, h); } catch (RuntimeException e) { gatt = null; }
        if (gatt == null) { again(my); return; }
        h.postDelayed(new Runnable() { public void run() { if (my == gen && !ready) again(my); } }, auto ? 25000 : 12000);
    }
    private void again(int my) {
        if (my != gen) return; boolean wasBonded = registered(); close(); gen++;
        if (tries >= TRIES || owner == null) { lost("안경에 연결하지 못했습니다. 안경은 한 번에 한 앱만 연결됩니다. HeyCyan이 잡고 있으면 설정 → 앱 → HeyCyan → 강제 종료로 완전히 끈 뒤 다시 시작을 눌러 주세요. 안경 전원은 끄지 마세요"); return; }
        if (tries == 3 && wasBonded) { unpair(); if (owner != null) owner.status("묵은 블루투스 등록을 지우고 다시 연결합니다"); }      // 시스템에 남은 등록이 BLE 연결을 막을 수 있다
        final int g = gen; h.postDelayed(new Runnable() { public void run() { if (g == gen) open(); } }, (tries == 3 && wasBonded ? 2500L : 700L * tries));
    }
    /** gatt 없이 MAC으로 등록을 지운다(연결 실패 복구용) */
    private void unpair() {
        try { BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE); BluetoothDevice.class.getMethod("removeBond").invoke(bm.getAdapter().getRemoteDevice(mac)); } catch (Exception ignored) { }
    }
    private void refresh(BluetoothGatt g) { try { BluetoothGatt.class.getMethod("refresh").invoke(g); } catch (Exception ignored) { } }
    private void lost(String why) { Owner o = owner; shut(); if (o != null) o.down(why); }
    private void close() { ready = false; out = null; BluetoothGatt g = gatt; gatt = null; if (g != null) try { g.disconnect(); g.close(); } catch (RuntimeException ignored) { } }
    /** 다른 앱이 안경에 붙을 수 있게 바로 놓아준다 */
    void drop() { owner = null; h.removeCallbacks(rest); shut(); }
    /** 휴대폰에 이미 등록된 안경인가 */
    boolean registered() { try { return gatt != null && gatt.getDevice().getBondState() == BluetoothDevice.BOND_BONDED; } catch (RuntimeException e) { return false; } }
    private void shut() { bonded = false; gen++; close(); line.clear(); h.removeCallbacks(askBatt); battery = -1; }

    // ---------- 블루투스 보안 연결(암호화) 맞추기 ----------
    // 안경은 링크가 암호화돼야 카메라를 연다. 암호화 상태를 먼저 확인하고, 안 돼 있으면 페어링·암호화를 청하고,
    // 그래도 안 되면 묵은 등록을 지우고 다시 맺는다. 다 되거나 포기하면 then을 부른다. crypt==1이면 암호화된 것.
    private boolean securing; private int secStep; private Runnable afterSec;
    boolean securing() { return securing; }
    /** 암호화를 맞춘 뒤 then을 부른다. 이미 돼 있으면 바로 */
    void secure(Runnable then) {
        afterSec = then; if (securing) return; securing = true; secStep = 0; bonded = false; h.removeCallbacks(secTick); h.postDelayed(secTick, 600);
    }
    private final Runnable secTick = new Runnable() { public void run() {
        if (!ready) { securing = false; return; }
        if (crypt == 1) { secDone(); return; }
        secStep++;
        if (secStep == 1) { send(Cyan.SECURE, Cyan.ASK_SEC); h.postDelayed(this, 3000); return; }       // 상태만 물어 crypt를 알아낸다
        if (secStep == 2) { if (!registered()) bondLe(); else send(Cyan.SECURE, Cyan.ENCRYPT); h.postDelayed(this, 9000); return; }
        if (secStep == 3) { send(Cyan.SECURE, Cyan.ENCRYPT); if (!registered()) bondLe(); h.postDelayed(this, 7000); return; }
        if (secStep == 4) {      // 묵은 등록을 지우고 다시 맺는다
            final boolean had = registered(); if (had) removeBond(); bonded = false;
            h.postDelayed(new Runnable() { public void run() { if (ready) bondLe(); } }, had ? 2000 : 0); h.postDelayed(this, 9000); return;
        }
        secDone();      // 암호화를 못 맞췄다. 그래도 카메라를 해 본다(게이트가 없는 안경일 수 있다)
    } };
    private void secDone() { securing = false; h.removeCallbacks(secTick); Runnable r = afterSec; afterSec = null; if (r != null) r.run(); }

    private boolean bondLe() {
        if (gatt == null) return false; BluetoothDevice d = gatt.getDevice();
        try { return Boolean.TRUE.equals(BluetoothDevice.class.getMethod("createBond", int.class).invoke(d, BluetoothDevice.TRANSPORT_LE)); } catch (Exception e) { try { return d.createBond(); } catch (RuntimeException x) { return false; } }
    }
    private boolean removeBond() {
        if (gatt == null) return false; try { return Boolean.TRUE.equals(BluetoothDevice.class.getMethod("removeBond").invoke(gatt.getDevice())); } catch (Exception e) { return false; }
    }

    private final class Back extends BluetoothGattCallback {
        private final int my; Back(int m) { my = m; }
        @Override public void onConnectionStateChange(final BluetoothGatt g, int status, int state) {
            if (my != gen) { if (state == BluetoothProfile.STATE_DISCONNECTED) g.close(); return; }
            if (state == BluetoothProfile.STATE_CONNECTED && status == 0) {
                try { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH); } catch (RuntimeException ignored) { }
                h.postDelayed(new Runnable() { public void run() { if (my != gen || ready) return; if (tries > 1) refresh(g); if (!g.discoverServices()) again(my); } }, tries > 1 ? 700 : 300);      // 재시도 때는 묵은 서비스 목록을 지운다
            } else if (ready) lost("안경과의 블루투스 연결이 끊겼습니다");      // status 133 등 연결 오류와 끊김을 모두 재시도로 돌린다
            else again(my);
        }
        @Override public void onServicesDiscovered(final BluetoothGatt g, int status) {
            if (my != gen) return; BluetoothGattService s = status == 0 ? g.getService(SVC) : null; final BluetoothGattCharacteristic in = s == null ? null : s.getCharacteristic(IN); BluetoothGattCharacteristic w = s == null ? null : s.getCharacteristic(OUT);
            if (in == null || w == null) {
                if (status == 0 && tries >= 2) { lost("이 기기는 HeyCyan 계열 안경이 아니거나 지원하지 않는 기종입니다. 사용 기기에서 다시 골라 주세요"); return; }
                try { BluetoothGatt.class.getMethod("refresh").invoke(g); } catch (Exception ignored) { } again(my); return;       // 오래된 목록이 남아 있을 수 있다
            }
            out = w; g.setCharacteristicNotification(in, true); if (!g.requestMtu(517)) { listen(g); return; }
            h.postDelayed(new Runnable() { public void run() { if (my == gen) listen(g); } }, 1500);      // 답이 안 오는 폰이 있다
        }
        @Override public void onMtuChanged(BluetoothGatt g, int mtu, int status) { if (my == gen) listen(g); }
        private void listen(BluetoothGatt g) {
            if (mtuDone || out == null) return; mtuDone = true; BluetoothGattDescriptor d = out.getService().getCharacteristic(IN).getDescriptor(CCCD); if (d == null) { up(); return; }
            if (Build.VERSION.SDK_INT >= 33) g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); else { d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); g.writeDescriptor(d); }
        }
        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) { if (my != gen) return; if (status == 0) up(); else again(my); }
        private void up() { if (ready) return; ready = true; tries = 0; h.removeCallbacks(askBatt); h.post(askBatt); if (owner != null) owner.up(); }
        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) { if (my == gen) { h.removeCallbacks(sent); sent.run(); } }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] v) { got(v); }
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) { if (Build.VERSION.SDK_INT < 33) got(c.getValue()); }
        private void got(byte[] v) { if (my != gen || v == null) return; for (Cyan.Packet p : joiner.feed(v.clone())) { if (p.cmd == Cyan.EVENT && p.at(0) == 0x26) { crypt = p.at(1); if (securing && crypt == 1) { h.removeCallbacks(secTick); h.post(secTick); } }
                if (p.cmd == Cyan.BATTERY && p.at(0) >= 0 && p.at(0) <= 100) battery = p.at(0); else if (p.cmd == Cyan.CONTROL && p.at(0) == 5 && p.at(1) >= 0 && p.at(1) <= 100) battery = p.at(1); if (!live && p.cmd == Cyan.CONTROL && p.at(0) == 2 && p.at(1) == 1 && p.at(2) == 0x14 && p.at(3) != 0) send(Cyan.CONTROL, Cyan.LIVE_OFF); if (owner != null) owner.packet(p); } }
    }
}
