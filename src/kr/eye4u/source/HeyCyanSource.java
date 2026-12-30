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
    private final Context ctx; private final Profile profile; private final boolean live; private final GlassesLink link; private final Handler h; private Listener l; private volatile boolean running;
    private boolean linked, slow, asked; private int retry; private WifiLink wifi; private volatile String ip; private Rtsp rtsp; private volatile boolean flowing; private volatile boolean wantStill;
    HeyCyanSource(Context c, Profile p, boolean guiding) { ctx = c.getApplicationContext(); profile = p; live = guiding; link = GlassesLink.get(ctx); h = link.h; }

    public static String saved(Context c) { return c.getSharedPreferences("s", Context.MODE_PRIVATE).getString("glasses", ""); }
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
    private void end() { h.removeCallbacks(beat); h.removeCallbacks(late); if (rtsp != null) { rtsp.stop(); rtsp = null; } flowing = false; if (wifi != null) { link.send(Cyan.CONTROL, Cyan.LIVE_OFF); wifi.stop(); wifi = null; } }

    // ---------- 블루투스 ----------
    public void status(String s) { if (running) l.onStatus(s); }
    public void up() {
        if (!running) return; linked = true; link.send(Cyan.BATTERY, Cyan.ASK_BATTERY);
        if (live) { if (SystemClock.elapsedRealtime() - noLive < 600000) goSlow(null); else goLive(); } if (asked) shoot();
    }
    public void down(String why) { linked = false; if (!running) return; end(); if (shooting) still(null); running = false; link.detach(this); l.onError(why); }
    private int last; private boolean gate;
    public void packet(Cyan.Packet p) {
        if (!running) return;
        if (p.cmd == Cyan.CONTROL) {
            if (p.data.length == 1 && p.at(0) == 3) { locked(); return; }
            if (p.at(0) != 2 || p.at(1) != 1) return; boolean no = p.at(3) == 0;
            if (p.at(2) == 0x14 && wifi != null) { String w = Cyan.wifiName(p); if (w != null) wifi.wifiName(w); else if (no) { if (retry++ < 3) h.postDelayed(new Runnable() { public void run() { if (running && wifi != null && !flowing) link.send(Cyan.CONTROL, Cyan.LIVE_ON); } }, 2000); else goSlow("안경이 실시간 영상을 켜지 않았습니다"); } }
            if (p.at(2) == 6 && no && shooting) h.postDelayed(reshoot, 1200);
        } else if (p.cmd == Cyan.EVENT) {
            if (p.at(0) == 0x26 && p.at(1) == 1 && gate) { h.removeCallbacks(again); h.postDelayed(again, 500); }
            else if (p.at(0) == 8 && p.data.length >= 5) ip = p.at(1) + "." + p.at(2) + "." + p.at(3) + "." + p.at(4);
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
     * 안경이 카메라 명령을 받지 않는다(0x03). 이유는 둘이다.
     * 1) 블루투스가 암호화되지 않음: 여기서 등록이나 암호화를 청하고 다시 해 본다.
     * 2) 전원을 켠 뒤 제조사 앱이 아직 잠금을 풀지 않음: 사용자가 HeyCyan 앱을 한 번 열어야 한다. 인증을 흉내 내지 않는다.
     */
    private void locked() {
        if (gate) return; if (secured || link.crypt == 1) { refuse(); return; }
        gate = secured = true; boolean asked = !link.registered() && link.bond();
        if (asked) l.onStatus("휴대폰에 블루투스 등록 창이 나오면 허용을 눌러 주세요"); else link.send(Cyan.SECURE, Cyan.ENCRYPT);
        h.postDelayed(again, asked ? 12000 : 5000);
    }
    private boolean secured;
    private final Runnable again = new Runnable() { public void run() { h.removeCallbacks(this); if (!running || !gate) return; gate = false; if (live && !slow && !flowing) link.send(Cyan.CONTROL, Cyan.LIVE_ON); if (shooting) shoot(); } };
    private void refuse() {
        boolean plain = link.crypt == 0; end(); if (shooting) still(null); running = false; link.drop();      // HeyCyan 앱이 바로 붙을 수 있게 놓아준다
        l.onError("안경이 잠겨 있습니다. HeyCyan 앱을 열어 안경이 연결되면, 그 앱을 완전히 닫고 여기서 다시 눌러 주세요. 안경을 껐다 켤 때마다 한 번 해야 합니다" + (plain ? ". 확인 번호 2" : ". 확인 번호 1"));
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
    private void goLive() {
        WifiManager w = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE); if (w != null && !w.isWifiEnabled()) { slow = true; l.onSlow("휴대폰의 와이파이가 꺼져 있어 실시간 영상을 받을 수 없습니다"); return; }
        l.onStatus("안경 카메라를 켜는 중입니다. 휴대폰에 연결 창이 나오면 수락을 눌러 주세요"); ip = null; retry = 0; link.send(Cyan.CONTROL, Cyan.LIVE_ON);
        wifi = new WifiLink(ctx, link.name(), link.mac(), new WifiLink.Done() {
            public void joined(final boolean host, final String hostIp) { h.post(new Runnable() { public void run() { h.removeCallbacks(late); h.postDelayed(late, 20000); beat.run(); open(host, hostIp, 0); } }); }
            public void gone() { h.post(new Runnable() { public void run() { if (running && flowing) broken(); } }); }
        }); wifi.start(); h.postDelayed(late, 28000);
    }
    private final Runnable late = new Runnable() { public void run() { if (running && !flowing && !slow) goSlow("안경의 실시간 영상에 연결하지 못했습니다"); } };
    private final Runnable beat = new Runnable() { public void run() { if (!running || wifi == null) return; link.send(Cyan.BEAT, Cyan.LIVE_BEAT); h.postDelayed(this, 5000); } };
    private void goSlow(String why) { if (slow || !running) return; if (why != null) noLive = SystemClock.elapsedRealtime(); boolean was = wifi != null; end(); slow = true; final String s = why == null ? "" : why; h.postDelayed(new Runnable() { public void run() { if (running) l.onSlow(s); } }, was ? 2500 : 0); }      // 영상을 끈 직후에는 사진을 거절한다
    private void broken() { flowing = false; running = false; end(); link.detach(this); l.onError("안경 영상이 끊겼습니다"); }

    /** 안경이 주소를 알려 줄 때까지 잠깐 기다렸다가 연다 */
    private void open(final boolean host, final String hostIp, final int waited) {
        if (!running || slow || wifi == null) return; if (ip == null && waited < (host ? 16 : 4)) { h.postDelayed(new Runnable() { public void run() { open(host, hostIp, waited + 1); } }, 400); return; }
        final String to = ip != null ? ip : !host && hostIp != null ? hostIp : "192.168.49.49"; final Rtsp r = rtsp = new Rtsp(new Decoder());
        new Thread("glasses-video") { @Override public void run() {
            Exception bad = null; for (int i = 0; i < 4 && running && rtsp == r && !flowing; i++) { try { Thread.sleep(500); r.run(to, 8554, "/ch0"); } catch (Exception e) { bad = e; } }
            decoderOff(); h.post(new Runnable() { public void run() { if (!running || rtsp != r) return; if (flowing) broken(); else goSlow("안경의 실시간 영상을 열지 못했습니다"); } });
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
            MediaCodec c = codec; if (c == null || !running) return; int i = c.dequeueInputBuffer(100000);
            if (i >= 0) { ByteBuffer b = c.getInputBuffer(i); b.clear(); boolean fit = u.length <= b.remaining(); if (fit) b.put(u); c.queueInputBuffer(i, 0, fit ? u.length : 0, pts += 33333, 0); }
            int o; while (running && (o = c.dequeueOutputBuffer(info, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (o < 0) continue; flowing = true; boolean w = wantStill;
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
