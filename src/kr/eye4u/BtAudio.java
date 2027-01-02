package kr.eye4u;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;

/**
 * 안내 음성과 마이크를 안경(블루투스 헤드셋/HFP)으로 보낸다.
 * 안경이 A2DP(음악) 기기로만 붙어 있으면 미디어 소리가 이미 그쪽으로 가므로 아무 것도 하지 않는다.
 * 안경이 HFP(통화) 기기로 붙어 있으면 SCO로 돌려 스피커 출력 + 마이크 입력을 안경으로 가져온다.
 * 무엇이든 실패하면 조용히 휴대폰으로 되돌린다(절대 무음이 되지 않게).
 */
final class BtAudio {
    private final AudioManager am; private boolean on, legacy;
    BtAudio(Context c) { am = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE); }

    /** 안경 블루투스(HFP/SCO)로 소리·마이크를 돌린다. 성공(SCO 사용)하면 true, 안경이 SCO가 아니거나 실패면 false */
    boolean engage() {
        if (on) return true;
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                AudioDeviceInfo sco = null;
                for (AudioDeviceInfo d : am.getAvailableCommunicationDevices()) if (d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) { sco = d; break; }
                if (sco == null) return false;
                am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                if (am.setCommunicationDevice(sco)) { on = true; return true; }
                am.setMode(AudioManager.MODE_NORMAL); return false;
            }
            if (!am.isBluetoothScoAvailableOffCall()) return false;
            am.setMode(AudioManager.MODE_IN_COMMUNICATION); am.startBluetoothSco(); am.setBluetoothScoOn(true); legacy = on = true; return true;
        } catch (Throwable t) { try { am.setMode(AudioManager.MODE_NORMAL); } catch (Throwable ignored) { } return false; }
    }

    /** 휴대폰 소리로 되돌린다 */
    void release() {
        if (!on) return; on = false;
        try {
            if (Build.VERSION.SDK_INT >= 31) am.clearCommunicationDevice();
            else if (legacy) { am.setBluetoothScoOn(false); am.stopBluetoothSco(); }
            am.setMode(AudioManager.MODE_NORMAL);
        } catch (Throwable ignored) { }
        legacy = false;
    }

    boolean active() { return on; }
}
