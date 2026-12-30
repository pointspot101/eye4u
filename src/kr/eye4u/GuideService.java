package kr.eye4u;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** 다른 앱을 쓰거나 화면이 꺼져도 카메라 안내가 이어지게 한다. 켜져 있는 동안 알림이 항상 보인다. */
public final class GuideService extends Service {
    static final String ASK = "ask", STOP = "stop";
    private static volatile boolean on, pending, cancel;
    /** 안경을 쓰면 휴대폰 카메라가 아니라 연결된 기기를 쓴다 */
    static volatile boolean glasses;
    private PowerManager.WakeLock lock;
    static boolean running() { return on; }

    /** 앱 화면이 보이는 동안 불러야 한다(안드로이드 규칙) */
    static void start(Context c) { cancel = false; if (on || pending) return; try { pending = true; c.startForegroundService(new Intent(c, GuideService.class)); } catch (RuntimeException e) { pending = false; } }
    /** 아직 켜지는 중이면 다 켜진 직후에 끈다(중간에 끄면 안드로이드가 앱을 강제 종료한다) */
    static void stop(Context c) { on = false; if (pending) { cancel = true; return; } c.stopService(new Intent(c, GuideService.class)); }

    @Override public IBinder onBind(Intent i) { return null; }
    @Override public int onStartCommand(Intent i, int f, int id) {
        String a = i == null ? null : i.getAction(); MainActivity m = MainActivity.live;
        if (ASK.equals(a) && m != null) { m.question(); return START_NOT_STICKY; }
        if (STOP.equals(a)) { if (m != null) m.stopAll(); else stopSelf(); return START_NOT_STICKY; }
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel("guide", "앞 안내 실행 중", NotificationManager.IMPORTANCE_LOW));
            Notification n = new Notification.Builder(this, "guide").setSmallIcon(R.drawable.notify).setContentTitle("eye4u가 카메라를 쓰고 있습니다").setContentText("누르면 앱을 엽니다")
                .setOngoing(true).setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE))
                .addAction(action("물어보기", ASK, 1)).addAction(action("멈춤", STOP, 2)).build();
            if (Build.VERSION.SDK_INT >= 30) {
                int base = glasses ? ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE : ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA, t = base;
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) t |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                if (Records.allowed(this) && getSharedPreferences("s", MODE_PRIVATE).getInt("log", 0) == Records.WITH_GPS) t |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
                try { startForeground(7, n, t); } catch (RuntimeException e) { startForeground(7, n, base); }
            } else startForeground(7, n);
            pending = false; if (cancel) { cancel = false; stopSelf(); return START_NOT_STICKY; }
            on = true;
            if (lock == null) { lock = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "eye4u:guide"); lock.setReferenceCounted(false); }
            lock.acquire(6 * 60 * 60 * 1000L);
        } catch (RuntimeException e) { on = false; pending = false; stopSelf(); }
        return START_NOT_STICKY;
    }
    private Notification.Action action(String t, String a, int code) {
        return new Notification.Action.Builder(null, t, PendingIntent.getService(this, code, new Intent(this, GuideService.class).setAction(a), PendingIntent.FLAG_IMMUTABLE)).build();
    }
    /** 최근 앱 목록에서 밀어서 끄면 안내도 끝낸다 */
    @Override public void onTaskRemoved(Intent i) { MainActivity m = MainActivity.live; if (m != null) m.stopAll(); stopSelf(); }
    @Override public void onDestroy() { on = false; if (lock != null && lock.isHeld()) lock.release(); super.onDestroy(); }
}
