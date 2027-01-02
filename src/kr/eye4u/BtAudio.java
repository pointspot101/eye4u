package kr.eye4u;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/**
 * 안내·통역 음성을 안경(블루투스 헤드셋)으로 보내고, 마이크도 안경에서 받는다.
 * 핵심: 한 번 잡고 끝이 아니라, 2.5초마다 경로를 다시 확인해 끊기면 자동으로 다시 잡는다.
 * - 안경이 통화(HFP/SCO·LE 오디오) 기기면 그 경로로 돌린다(스피커+마이크).
 * - 안경이 음악(A2DP) 기기로만 붙어 있으면 미디어 소리가 이미 그쪽으로 가므로 통신 모드를 끈다.
 * - 무엇이든 실패하면 조용히 휴대폰으로 되돌린다(절대 무음이 되지 않게).
 */
final class BtAudio {
    interface Mode { void comms(boolean on); }

    private final Context ctx; private final AudioManager am; private final Handler h = new Handler(Looper.getMainLooper());
    private Mode mode; private volatile boolean want, scoOn, legacyAsked; private BroadcastReceiver rx;

    BtAudio(Context c) { ctx = c.getApplicationContext(); am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE); }

    boolean active() { return scoOn; }

    /** 안경 오디오 경로를 잡기 시작하고, 끊기면 자동으로 다시 잡는다 */
    void start(Mode m) {
        mode = m; if (want) return; want = true; legacyAsked = false;
        if (Build.VERSION.SDK_INT < 31) watchLegacy();
        h.removeCallbacks(tick); h.post(tick);
    }

    /** 휴대폰 소리로 되돌리고 감시를 멈춘다 */
    void stop() {
        if (!want && !scoOn) { if (mode != null) mode.comms(false); return; }
        want = false; h.removeCallbacks(tick); unwatch();
        try {
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice();
            else { am.setBluetoothScoOn(false); am.stopBluetoothSco(); }
            am.setMode(AudioManager.MODE_NORMAL);
        } catch (Throwable ignored) { }
        scoOn = false; legacyAsked = false; if (mode != null) mode.comms(false);
    }

    // 2.5초마다 경로를 다시 확인한다. 이미 맞게 돼 있으면 건드리지 않는다(잡음 방지)
    private final Runnable tick = new Runnable() { public void run() {
        if (!want) return;
        try { assertRoute(); } catch (Throwable t) { scoOn = false; if (mode != null) mode.comms(false); }
        h.postDelayed(this, 2500);
    } };

    private void assertRoute() {
        if (Build.VERSION.SDK_INT >= 31) {
            AudioDeviceInfo want2 = findComm();
            if (want2 != null) {
                AudioDeviceInfo cur = am.getCommunicationDevice();
                if (cur == null || cur.getId() != want2.getId()) { am.setMode(AudioManager.MODE_IN_COMMUNICATION); scoOn = am.setCommunicationDevice(want2); }
                else scoOn = true;
                if (mode != null) mode.comms(scoOn);
            } else {                                   // 통화형 안경이 없으면 음악(A2DP) 경로에 맡긴다
                if (scoOn) { try { am.clearCommunicationDevice(); am.setMode(AudioManager.MODE_NORMAL); } catch (Throwable ignored) { } scoOn = false; }
                if (mode != null) mode.comms(false);
            }
            return;
        }
        // 구형(안드 11 이하): SCO를 켜 두고, 끊기면 브로드캐스트가 다시 부른다
        if (hasScoDevice()) {
            if (!scoOn) { am.setMode(AudioManager.MODE_IN_COMMUNICATION); am.startBluetoothSco(); am.setBluetoothScoOn(true); legacyAsked = true; }
            if (mode != null) mode.comms(scoOn);
        } else { if (mode != null) mode.comms(false); }
    }

    // 통화/LE 오디오로 연결된 안경 기기를 찾는다
    private AudioDeviceInfo findComm() {
        try { for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) { int t = d.getType(); if (t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || t == AudioDeviceInfo.TYPE_BLE_HEADSET) return d; } } catch (Throwable ignored) { }
        return null;
    }
    private boolean hasScoDevice() {
        try { for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) return true; } catch (Throwable ignored) { }
        return am.isBluetoothScoAvailableOffCall();
    }

    // 구형에서 SCO 상태가 끊기면 바로 다시 잡도록 감시
    private void watchLegacy() {
        if (rx != null) return;
        rx = new BroadcastReceiver() { public void onReceive(Context c, Intent i) {
            int s = i.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, -1);
            scoOn = s == AudioManager.SCO_AUDIO_STATE_CONNECTED;
            if (want && !scoOn && legacyAsked) { h.removeCallbacks(tick); h.postDelayed(tick, 800); }   // 끊기면 잠깐 뒤 다시 시도
            if (mode != null) mode.comms(scoOn);
        } };
        try { ctx.registerReceiver(rx, new IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)); } catch (Throwable ignored) { rx = null; }
    }
    private void unwatch() { if (rx != null) { try { ctx.unregisterReceiver(rx); } catch (Throwable ignored) { } rx = null; } }
}
