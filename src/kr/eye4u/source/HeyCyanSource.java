package kr.eye4u.source;

import android.content.Context;
import android.graphics.Rect;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.SystemClock;
import java.nio.ByteBuffer;
import kr.eye4u.engine.Frame;

/**
 * HeyCyan 앱을 쓰는 안경(SKY AG-A1 등). HeyCyan 앱 없이 블루투스로 직접 연결한다.
 * 사진: 블루투스만으로 받는다. 실시간 영상: 블루투스로 켠 안경의 Wi-Fi Direct로 받는다.
 * 실시간 영상이 안 되는 안경이면 onSlow로 알리고 사진만 찍는다.
 */
public final class HeyCyanSource implements VideoSource, GlassesLink.Owner {
    /** 실시간 영상이 안 됐으면 10분 동안은 바로 사진 방식으로 간다 */
    private static volatile long noLive = -1000000;
    /** 사용자가 직접 시작을 눌렀으면 실시간 영상부터 다시 해 본다 */
    public static void fresh() { noLive = -1000000; }
    private final Context ctx; private final Profile profile; private final boolean live; private final GlassesLink link; private final Handler h; private Listener l; private volatile boolean running;
    private boolean linked, slow, asked; private int retry; private volatile WifiLink wifi; private volatile String ip; private volatile Rtsp rtsp; private volatile boolean flowing; private volatile boolean wantStill;
    HeyCyanSource(Context c, Profile p, boolean guiding) { ctx = c.getApplicationContext(); profile = p; live = guiding; link = GlassesLink.get(ctx); h = link.h; }

    public static String saved(Context c) { return c.getSharedPreferences("s", Context.MODE_PRIVATE).getString("glasses", ""); }
    /** 안경이 지금 블루투스로 연결돼 있는가(화면 표시용) */
    public static boolean connected(Context c) { return GlassesLink.get(c).ready(); }
    /** 안경 배터리 퍼센트, 모르면 -1(화면 표시용) */
    public static int batteryPct(Context c) { return GlassesLink.get(c).battery(); }
    public int patience() { return 30000; }
    public void calm(boolean on) { }
    public boolean light(boolean t, boolean n) { return !t; }
    public void start(Listener x) {
        l = x; running = true; String mac = saved(ctx); if (mac.isEmpty()) { x.onError("안경을 먼저 골라 주세요. 위쪽의 기기 버튼을 누르면 됩니다"); return; } link.attach(this, mac);
    }
    public void stop() {
        running = false; final Rtsp r = rtsp; if (r != null) r.stop();
        h.post(new Runnable() { public void run() { end(); link.detach(HeyCyanSource.this); } });
    }
    /** 실시간 영상을 끝낸다 */
    private void end() { h.removeCallbacks(beat); h.removeCallbacks(late); h.removeCallbacks(tick); if (rtsp != null) { rtsp.stop(); rtsp = null; } flowing = false; h.removeCallbacks(where); h.removeCallbacks(noAnswer); if (wifi != null) { link.live = false; link.send(Cyan.CONTROL, Cyan.LIVE_OFF); wifi.stop(); wifi = null; } }

    // ---------- 블루투스 ----------
    public void status(String s) { if (running) l.onStatus(s); }
    public void up() {
        if (!running) return; l.onStatus("안경과 보안 연결을 맞추는 중입니다"); link.secure(new Runnable() { public void run() { proceed(); } });
    }
    /** 암호화가 맞춰진(또는 포기된) 뒤 실제 일을 시작한다 */
    private void proceed() {
        if (!running) return; linked = true; link.send(Cyan.BATTERY, Cyan.ASK_BATTERY);
        boolean photoFirst = ctx.getSharedPreferences("s", Context.MODE_PRIVATE).getBoolean("photoFirst", false);
        if (live) { if (photoFirst) goSlow(null, "사진 먼저"); else if (SystemClock.elapsedRealtime() - noLive < 600000) goSlow(null, "이전 실패"); else goLive(); } if (asked) shoot();
    }
    public void down(String why) { linked = false; if (!running) return; end(); if (shooting) still(null); running = false; link.detach(this); l.onError(why); }
    private int last;
    public void packet(Cyan.Packet p) {
        if (!running) return;
        if (p.cmd == Cyan.CONTROL) {
            if (p.data.length == 1 && p.at(0) == 3) { locked(); return; }
            if (p.at(0) != 2 || p.at(1) != 1) return; boolean no = p.at(3) == 0;
            if (p.at(2) == 0x8A && wifi != null && !flowing) { goSlow("안경 배터리가 부족해 실시간 영상을 켤 수 없습니다", "B1"); return; }
            if (p.at(2) == 0x14 && wifi != null) {
                String w = Cyan.wifiName(p); if (w != null) { if (hot) wifi.hotspot(w, Cyan.wifiPass(p)); else wifi.wifiName(w); } if (!no || w != null) { h.removeCallbacks(noAnswer); if (!lit) { lit = true; h.post(where); } }
                else if (retry++ < 4) h.postDelayed(new Runnable() { public void run() { if (running && wifi != null && !flowing) link.send(Cyan.CONTROL, on()); } }, 2000); else goSlow("안경이 다른 일을 하는 중이라 실시간 영상을 켜지 못했습니다", "B2-" + p.at(4));
            }
            if (p.at(2) == 6 && no && shooting) h.postDelayed(reshoot, 1200);
        } else if (p.cmd == Cyan.EVENT) {
            if (p.at(0) == 8 && p.data.length >= 5) ip = p.at(1) + "." + p.at(2) + "." + p.at(3) + "." + p.at(4);
            else if (p.at(0) == 9 && wifi != null) wifiError = p.at(1) + "." + p.at(2);
            else if (p.at(0) == 2 && shooting) {
                int n = p.data.length >= 3 ? p.at(1) << 8 | p.at(2) : 1; if (n == 0) { h.removeCallbacks(reshoot); h.postDelayed(reshoot, 1200); return; }       // 셔터는 눌렸지만 사진이 없다
                photo.reset(); taking = true; fast = p.at(5) == 1; link.send(Cyan.PHOTO, fast ? Cyan.PHOTO_FAST : Cyan.piece(0)); h.removeCallbacks(nudge); h.postDelayed(nudge, 1500);
            } else if (p.at(0) == 5) battery(p.at(1));
        } else if (p.cmd == Cyan.BATTERY) battery(p.at(0));
        else if (p.cmd == Cyan.PHOTO && taking) {
            int before = photo.count(); byte[] j = photo.add(p); if (j != null) { taking = false; h.removeCallbacks(nudge); if (Cyan.jpeg(j)) still(new Frame(Frame.JPEG, 0, 0, j, turn(), 0, SystemClock.elapsedRealtime())); else h.postDelayed(reshoot, 300); return; }
            if (photo.count() > before) { h.removeCallbacks(nudge); h.postDelayed(nudge, 1200); int i = photo.missing(); if (!fast && i >= 0) link.send(Cyan.PHOTO, Cyan.piece(i)); }
        }
    }
    private boolean fast;      // 안경이 조각을 이어서 다 보내는 방식
    private void battery(int n) { if (n >= 0 && n <= 100 && n <= 20 && (last == 0 || n <= last - 10)) { last = n; l.onStatus("안경 배터리가 " + n + "퍼센트 남았습니다"); } }
    /**
     * 안경이 카메라 명령을 받지 않는다(0x03). 이 시점엔 이미 보안 연결(암호화)을 맞추려 애쓴 뒤다.
     * 암호화가 됐는데도 거절하면 제조사 인증이 필요한 것(번호 1), 암호화 자체가 안 됐으면 블루투스 문제(번호 2).
     */
    private void locked() {
        if (!running || link.securing()) return;      // 보안 연결을 맞추는 중이면 기다린다
        end(); if (shooting) still(null); running = false; link.drop();      // HeyCyan 앱이 바로 붙을 수 있게 놓아준다
        if (link.crypt == 1) l.onError("안경이 제조사 인증을 요구합니다. 제조사가 발급한 인증이 있어야 카메라를 열 수 있습니다. 확인 번호 1");
        else l.onError("안경과 블루투스 보안 연결이 되지 않았습니다. 안경을 충전하고 폰 가까이 둔 뒤, 설정 → 블루투스에서 안경을 삭제하고 다시 시작해 주세요. 페어링 창이 뜨면 허용하세요. 확인 번호 2");
    }

    // ---------- 사진 (블루투스) ----------
    private final Cyan.Photo photo = new Cyan.Photo(); private boolean shooting, taking; private int shots;
    public void capture() { h.post(new Runnable() { public void run() {
        if (!running) return; if (live && !slow) { wantStill = true; return; }       // 영상을 받는 동안 안경은 사진을 찍지 못하므로 영상 한 장을 쓴다
        shots = 0; asked = true; if (linked) shoot();
    } }); }
    private void shoot() {
        asked = false; shooting = true; taking = false; photo.reset(); h.removeCallbacks(tooLate); h.postDelayed(tooLate, 14000); link.send(Cyan.CONTROL, Cyan.shoot(live ? 4 : 5));      // 4: 640x480, 5: 960x720
    }
    private final Runnable reshoot = new Runnable() { public void run() { if (!running || !shooting) return; if (++shots > 3) { still(null); return; } photo.reset(); taking = false; link.send(Cyan.CONTROL, Cyan.shoot(live ? 4 : 5)); } };
    private final Runnable nudge = new Runnable() { public void run() { if (!running || !taking) return; int i = photo.missing(); if (i >= 0) link.send(Cyan.PHOTO, Cyan.piece(i)); h.postDelayed(this, 1200); } };
    private final Runnable tooLate = new Runnable() { public void run() { if (shooting) still(null); } };
    private void still(Frame f) {
        shooting = taking = false; h.removeCallbacks(tooLate); h.removeCallbacks(nudge); h.removeCallbacks(reshoot); if (!running) return;
        if (f != null) { android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options(); o.inJustDecodeBounds = true; android.graphics.BitmapFactory.decodeByteArray(f.data, 0, f.data.length, o); f = o.outWidth <= 0 ? null : new Frame(Frame.JPEG, o.outWidth, o.outHeight, f.data, f.rotation, focal(o.outWidth), f.timeMs); }
        l.onStill(f);
    }
    /** 렌즈 화각을 아직 재지 못해 어림값을 쓴다. 거리 안내의 오차가 휴대폰보다 크다 */
    private double focal(int w) { return w / 2.0 / Math.tan(Math.toRadians(profile.json.optDouble("hfov", 75) / 2)); }
    private int turn() { return profile.json.optInt("rotate", 0); }

    // ---------- 실시간 영상 (Wi-Fi Direct) ----------
    private boolean lit, again2; private String wifiError = ""; private volatile String lastBad = "";
    private void goLive() {
        WifiManager w = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE); if (w != null && !w.isWifiEnabled()) { slow = true; l.onSlow("휴대폰의 와이파이가 꺼져 있어 실시간 영상을 받을 수 없습니다. 와이파이를 켜고 다시 시작해 주세요", "A1"); return; }
        liveStart = SystemClock.elapsedRealtime(); h.removeCallbacks(tick); h.post(tick);
        triedHot = triedP2p = false; first = "";
        // 기본은 핫스팟부터(이 안경은 Wi-Fi Direct가 안 됨). 지난번 Wi-Fi Direct로 됐던 폰만 그걸 먼저 쓴다
        boolean canHot = android.os.Build.VERSION.SDK_INT >= 29;
        if (canHot && ctx.getSharedPreferences("s", Context.MODE_PRIVATE).getBoolean("liveHot", true)) {
            l.onStatus("안경 영상을 켜는 중입니다. 휴대폰에 안경 와이파이 연결 창이 나오면 연결을 눌러 주세요"); startHot(); return;
        }
        l.onStatus("안경 영상을 켜는 중입니다. 잠시 걸릴 수 있습니다. 휴대폰에 연결 창이 나오면 연결을 눌러 주세요"); startP2p();
    }
    private boolean triedHot, triedP2p;
    private void startHot() { hot = true; triedHot = true; turnOn(); }
    private void startP2p() { hot = false; triedP2p = true; turnOn(); wifi.start(); }
    /** 한 방식이 실패하면 다른 방식으로 한 번 넘어간다. 진단 줄은 계속 돈다 */
    private void switchTo(boolean toHot, String code) { first = code; end(); h.removeCallbacks(tick); h.post(tick); if (toHot) startHot(); else startP2p(); }
    /** 어느 방식(핫스팟/Wi-Fi Direct)으로 영상이 됐는지 기억해 다음엔 그 방식부터 쓴다 */
    private void won() { try { ctx.getSharedPreferences("s", Context.MODE_PRIVATE).edit().putBoolean("liveHot", hot).apply(); } catch (Throwable ignored) { } }
    /** 영상이 안 뜨는 동안 화면 아래에 지금 어디까지 됐는지 숫자로 보여 준다(진단) */
    private long liveStart;
    private final Runnable tick = new Runnable() { public void run() {
        if (!running || slow) return;
        if (flowing) { l.onInfo(""); return; }
        long sec = (SystemClock.elapsedRealtime() - liveStart) / 1000;
        int g = wifi == null ? -1 : wifi.stage; String st;
        if (wifi == null) st = again2 ? "안경 응답 없음, 다시 켜는 중" : "안경에 영상 켜라고 보냄";
        else if (g == 0) st = "안경 와이파이 찾는 중(" + wifi.seen + "개 보임)";
        else if (g == 1) st = "안경 와이파이에 연결 중";
        else st = (ip == null ? "연결됨, 안경 주소 기다림" : "연결됨, 영상 기다림");
        if (hot) st = "핫스팟 · " + st;
        String enc = link.crypt == 1 ? "보안O" : "보안X";
        String bad = lastBad.isEmpty() ? "" : ", " + lastBad;
        l.onInfo("영상 준비 " + sec + "초 · " + st + " · " + enc + bad + " (진단)");
        h.postDelayed(this, 1500);
    } };
    private boolean hot; private String first = "";
    private byte[] on() { return hot ? Cyan.LIVE_HOT : Cyan.LIVE_ON; }
    private void turnOn() {
        ip = null; retry = 0; lit = again2 = false; wifiError = lastBad = ""; link.live = true; link.send(Cyan.CONTROL, on());
        wifi = new WifiLink(ctx, link.name(), link.mac(), new WifiLink.Done() {
            public void joined(final boolean host, final String hostIp) { h.post(new Runnable() { public void run() { if (wifi == null) return; h.removeCallbacks(late); h.postDelayed(late, 30000); beat.run(); open(host, hostIp, 0); } }); }
            public void gone() { h.post(new Runnable() { public void run() { if (running && flowing) broken(); } }); }
        }); h.postDelayed(late, hot ? 60000 : 15000); h.postDelayed(noAnswer, 8000);
    }
    /** 안경은 켜는 데 4초쯤 걸린다. 두 배를 기다려도 답이 없으면 껐다가 한 번만 다시 켠다 */
    private final Runnable noAnswer = new Runnable() { public void run() {
        if (!running || wifi == null || lit || flowing) return; if (again2) { goSlow("안경 카메라가 응답하지 않습니다. 안경을 껐다 켜 주세요", "C1"); return; } again2 = true; link.send(Cyan.CONTROL, Cyan.LIVE_OFF);
        h.postDelayed(new Runnable() { public void run() { if (running && wifi != null && !lit) { link.send(Cyan.CONTROL, on()); h.postDelayed(noAnswer, 8000); } } }, 2500);
    } };
    /** 안경이 스스로 주소를 알리지 않으면 물어본다 */
    private final Runnable where = new Runnable() { public void run() { if (!running || wifi == null || ip != null || flowing) return; link.send(Cyan.CONTROL, Cyan.ASK_IP); h.postDelayed(this, 2000); } };
    private final Runnable late = new Runnable() { public void run() {
        if (!running || flowing || slow || wifi == null) return; int g = wifi.stage; String e = (wifi.bad >= 0 ? "-" + wifi.bad : "") + (wifiError.isEmpty() ? "" : "-" + wifiError);
        if (hot) {
            if (!triedP2p) { switchTo(false, first + "H" + g + e + " "); return; }
            goSlow(g == 2 ? "안경에 연결했지만 영상이 오지 않습니다" : "안경의 와이파이에 연결하지 못했습니다", first + "H" + g + e + " " + lastBad); return;
        }
        if (!triedHot && android.os.Build.VERSION.SDK_INT >= 29) { switchTo(true, first + (g == 0 ? "D" + wifi.seen : g == 1 ? "E" : "F") + e + " "); return; }
        if (g == 0) goSlow("휴대폰이 안경의 와이파이를 찾지 못했습니다", first + "D" + wifi.seen + e); else if (g == 1) goSlow("안경의 와이파이에 연결하지 못했습니다", first + "E" + e); else goSlow("안경에 연결했지만 영상이 오지 않습니다", first + "F" + (ip == null ? "0" : "1") + " " + lastBad);
    } };
    private final Runnable beat = new Runnable() { public void run() { if (!running || wifi == null) return; link.send(Cyan.BEAT, Cyan.LIVE_BEAT); h.postDelayed(this, 5000); } };
    private void goSlow(final String why, final String code) { if (slow || !running) return; if (why != null) noLive = SystemClock.elapsedRealtime(); boolean was = wifi != null; end(); slow = true; h.postDelayed(new Runnable() { public void run() { if (running) l.onSlow(why == null ? "" : why, code); } }, was ? 2500 : 0); }      // 영상을 끈 직후에는 사진을 거절한다
    private void broken() { flowing = false; running = false; end(); link.detach(this); l.onError("안경 영상이 끊겼습니다"); }

    /** 안경이 주소를 알려 줄 때까지 잠깐 기다렸다가 연다 */
    private void open(final boolean host, final String hostIp, final int waited) {
        if (!running || slow || wifi == null) return; if (ip == null && waited < (host ? 16 : 4)) { h.postDelayed(new Runnable() { public void run() { open(host, hostIp, waited + 1); } }, 400); return; }
        final String to = ip != null ? ip : !host && hostIp != null ? hostIp : "192.168.49.49"; final WifiLink mine = wifi;
        new Thread("glasses-video") { @Override public void run() {
            // 길(안경 Wi-Fi로 나가는 방법)과 주소를 바꿔 가며, late가 끝낼 때까지 해 본다
            for (int i = 0; running && wifi == mine && !flowing; i++) {
                final int way = i; boolean old = i % 4 == 3; String at = ip != null ? ip : to; final String go = at;
                Rtsp r = new Rtsp(new Decoder(), new Rtsp.Dial() { public java.net.Socket socket() throws java.io.IOException { return mine.socket(ctx, go, way); } }); rtsp = r;
                try { Thread.sleep(700); if (!running || wifi != mine) { return; } r.run(at, old ? 554 : 8554, old ? "/testH264VideoStreamer" : "/ch0"); } catch (Exception e) { String m = String.valueOf(e.getMessage()); lastBad = m.length() > 40 ? m.substring(0, 40) : m; }
                decoderOff();
            }
            h.post(new Runnable() { public void run() { if (running && wifi == mine && flowing) broken(); } });
        } }.start();
    }
    private MediaCodec codec; private long pts;
    private void decoderOff() { MediaCodec c = codec; codec = null; if (c != null) { try { c.stop(); } catch (RuntimeException ignored) { } c.release(); } }
    /** 영상 스레드에서만 움직인다 */
    private final class Decoder implements Rtsp.Sink {
        private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        public void setup(boolean hevc, byte[] v, byte[] s, byte[] p) {
            decoderOff(); String mime = hevc ? "video/hevc" : "video/avc";
            try {
                MediaFormat f = MediaFormat.createVideoFormat(mime, 1280, 960); f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible); f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 << 20);
                if (android.os.Build.VERSION.SDK_INT >= 30) f.setInteger("low-latency", 1);
                f.setByteBuffer("csd-0", ByteBuffer.wrap(hevc ? join(v, s, p) : join(s))); if (!hevc) f.setByteBuffer("csd-1", ByteBuffer.wrap(join(p)));
                codec = MediaCodec.createDecoderByType(mime); codec.configure(f, null, null, 0); codec.start();
            } catch (Exception e) { decoderOff(); throw new IllegalStateException("영상을 풀 수 없습니다"); }
        }
        private byte[] join(byte[]... a) { java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); for (byte[] b : a) { o.write(0); o.write(0); o.write(0); o.write(1); o.write(b, 0, b.length); } return o.toByteArray(); }
        public void picture(byte[] u, boolean key) {
            MediaCodec c = codec; if (c == null || !running) return; if (!flowing) lastBad = "장면은 옴"; int i = c.dequeueInputBuffer(100000);
            if (i >= 0) { ByteBuffer b = c.getInputBuffer(i); b.clear(); boolean fit = u.length <= b.remaining(); if (fit) b.put(u); c.queueInputBuffer(i, 0, fit ? u.length : 0, pts += 33333, 0); }
            int o; while (running && (o = c.dequeueOutputBuffer(info, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (o < 0) continue; if (!flowing) { flowing = true; won(); } boolean w = wantStill;
                if (w || l.want()) { Image im = c.getOutputImage(o); if (im != null) try { Frame f = frame(im); if (w) { wantStill = false; l.onStill(f); } l.onFrame(f); } finally { im.close(); } }
                c.releaseOutputBuffer(o, false);
            }
        }
        private Frame frame(Image im) {
            Rect r = im.getCropRect(); int w = r.width() & ~1, t = r.height() & ~1, x = r.left & ~1, y = r.top & ~1, k = w * t; byte[] o = new byte[k * 3 / 2]; Image.Plane[] p = im.getPlanes();
            ByteBuffer a = p[0].getBuffer(); int s = p[0].getRowStride(); for (int i = 0; i < t; i++) { a.position((y + i) * s + x); a.get(o, i * w, w); }
            ByteBuffer u = p[1].getBuffer(), v = p[2].getBuffer(); int us = p[1].getRowStride(), up = p[1].getPixelStride(), vs = p[2].getRowStride(), vp = p[2].getPixelStride();
            for (int i = 0; i < t / 2; i++) for (int j = 0; j < w / 2; j++) { o[k++] = v.get((y / 2 + i) * vs + (x / 2 + j) * vp); o[k++] = u.get((y / 2 + i) * us + (x / 2 + j) * up); }
            return new Frame(Frame.NV21, w, t, o, turn(), focal(w), SystemClock.elapsedRealtime());
        }
    }
}
