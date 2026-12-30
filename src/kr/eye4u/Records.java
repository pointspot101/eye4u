package kr.eye4u;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.eye4u.engine.Guide;
import kr.eye4u.engine.LogFormat;

/**
 * 기록을 휴대폰의 '다운로드/eye4u' 아래 두 폴더에 날짜별 CSV로 저장한다. 사진은 저장하지 않고 밖으로 보내지도 않는다.
 * 사용기록: 무엇을 눌렀고 말했는지 · 감지기록: 언제 무엇이 어디에 몇 개 보였는지
 */
final class Records {
    static final int UNSET = -1, OFF = 0, ON = 1, WITH_GPS = 2;
    private static final String ROOT = "Download/eye4u/";
    private final Context c; private final SharedPreferences sp; private final Handler h;
    private final Map<String, StringBuilder> wait = new LinkedHashMap<String, StringBuilder>(); private final Map<String, Uri> uris = new HashMap<String, Uri>();
    private volatile int mode; private volatile boolean broken; private volatile Location here; private long lastSeen; private boolean tracking;

    Records(Context ctx, SharedPreferences s) {
        c = ctx.getApplicationContext(); sp = s; mode = s.getInt("log", UNSET);
        HandlerThread t = new HandlerThread("log"); t.start(); h = new Handler(t.getLooper());
    }
    int mode() { return mode; }
    void mode(int m) { mode = m; sp.edit().putInt("log", m).apply(); if (m != WITH_GPS) gps(false); }
    boolean broken() { return broken; }

    void used(String kind, String text) { if (mode > OFF) add("사용기록", LogFormat.used(System.currentTimeMillis(), kind, text)); }
    /** 1초에 한 번 */
    void seen(List<Guide.Track> t, int W, int H) {
        long now = SystemClock.elapsedRealtime(); if (mode <= OFF || t.isEmpty() || now - lastSeen < 1000) return;
        lastSeen = now; Location l = mode == WITH_GPS ? here : null;
        if (l != null && now - l.getElapsedRealtimeNanos() / 1000000 > 30000) l = null;      // 오래된 위치는 쓰지 않는다
        add("감지기록", LogFormat.seen(System.currentTimeMillis(), t, W, H, l == null ? null : new double[]{l.getLatitude(), l.getLongitude(), l.getAccuracy()}));
    }

    private final LocationListener listen = new LocationListener() {
        public void onLocationChanged(Location l) { Location o = here; if (o == null || l.getAccuracy() <= o.getAccuracy() * 1.5 || l.getElapsedRealtimeNanos() - o.getElapsedRealtimeNanos() > 8000000000L) here = l; }
        public void onStatusChanged(String p, int s, Bundle b) {} public void onProviderEnabled(String p) {} public void onProviderDisabled(String p) {}
    };
    static boolean allowed(Context c) { return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED; }
    /** 안내하는 동안만 위치를 받는다 */
    void gps(boolean on) {
        LocationManager m = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        if (!on) { if (tracking) m.removeUpdates(listen); tracking = false; here = null; return; }
        if (tracking || mode != WITH_GPS || !allowed(c)) return;
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER})
            try { if (m.getAllProviders().contains(p)) { m.requestLocationUpdates(p, 2000, 0, listen, Looper.getMainLooper()); tracking = true; } } catch (RuntimeException ignored) {}   // '대략적 위치'만 허용한 경우 등
    }

    // ---------- 파일 쓰기: 모아서 4초마다 ----------
    private void add(final String folder, final String line) {
        final String key = folder + "/" + LogFormat.day(System.currentTimeMillis());
        h.post(new Runnable() { public void run() {
            StringBuilder b = wait.get(key); if (b == null) { b = new StringBuilder(); wait.put(key, b); } b.append(line);
            if (!planned) { planned = true; h.postDelayed(write, 4000); }
        } });
    }
    private boolean planned;
    void flush() { h.post(write); }
    private final Runnable write = new Runnable() { public void run() {
        planned = false; h.removeCallbacks(this); boolean bad = false;
        for (Map.Entry<String, StringBuilder> e : wait.entrySet()) {
            int i = e.getKey().indexOf('/'); String folder = e.getKey().substring(0, i), name = folder + "_" + e.getKey().substring(i + 1) + ".csv";
            byte[] d; try { d = e.getValue().toString().getBytes("UTF-8"); } catch (java.io.UnsupportedEncodingException x) { continue; }
            if (!save(folder, name, d)) { uris.remove(name); if (!save(folder, name, d)) bad = true; }   // 사용자가 파일을 지웠으면 새로 만든다
        }
        wait.clear(); broken = bad;
    } };
    private boolean save(String folder, String name, byte[] d) {
        String head = "\uFEFF" + (folder.equals("감지기록") ? LogFormat.SEEN : LogFormat.USED);
        OutputStream o = null;
        try {
            boolean fresh = false;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentResolver r = c.getContentResolver(); Uri u = uris.get(name), all = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
                if (u == null) {
                    Cursor q = r.query(all, new String[]{MediaStore.MediaColumns._ID}, MediaStore.MediaColumns.RELATIVE_PATH + "=? AND " + MediaStore.MediaColumns.DISPLAY_NAME + "=?", new String[]{ROOT + folder + "/", name}, null);
                    if (q != null) { if (q.moveToFirst()) u = Uri.withAppendedPath(all, q.getString(0)); q.close(); }
                }
                if (u == null) {
                    ContentValues v = new ContentValues(); v.put(MediaStore.MediaColumns.DISPLAY_NAME, name); v.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv"); v.put(MediaStore.MediaColumns.RELATIVE_PATH, ROOT + folder + "/");
                    u = r.insert(all, v); fresh = true; if (u == null) return false;
                }
                uris.put(name, u); o = r.openOutputStream(u, "wa");
            } else {
                File f = new File(c.getExternalFilesDir(null), folder); if (!f.isDirectory() && !f.mkdirs()) return false;
                f = new File(f, name); fresh = !f.exists(); o = new FileOutputStream(f, true);
            }
            if (o == null) return false;
            if (fresh) o.write(head.getBytes("UTF-8"));
            o.write(d); return true;
        } catch (Exception e) { return false; }
        finally { if (o != null) try { o.close(); } catch (java.io.IOException ignored) {} }
    }
    void close() { gps(false); h.post(write); ((HandlerThread) h.getLooper().getThread()).quitSafely(); }
}
