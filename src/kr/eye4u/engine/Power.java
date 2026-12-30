package kr.eye4u.engine;

import java.util.Locale;

/** 배터리와 발열. 줄이는 것은 화면 표시용 계산뿐이고 앞 안내는 줄이지 않는다. */
public final class Power {
    private static final int[] AT = {30, 15, 5};
    private int told = 100; private boolean low, hot; private long hotAt; private int toldHeat;
    private String mode; private int from; private long since; private String log;

    /** 화면 표시용 계산(윤곽, 물체 이름)을 쉴 것인가 */
    public boolean thrift() { return low || hot; }

    /** heat: 안드로이드 발열 단계(0 정상 ~ 6). 말할 것이 있으면 돌려준다 */
    public String step(int pct, boolean charging, int heat, boolean screen, long now) {
        segment(pct, charging, screen ? "화면" : "음성", now);
        if (heat >= 2) { hot = true; hotAt = now; } else if (hot && now - hotAt > 60000) hot = false;
        if (heat < 2) toldHeat = Math.min(toldHeat, hot ? toldHeat : 0);
        low = !charging && pct <= 15;
        if (charging) told = 100;
        else for (int i = AT.length - 1; i >= 0; i--) if (pct <= AT[i]) {
            if (told <= AT[i]) break; told = AT[i];
            return "배터리가 " + pct + "퍼센트 남았습니다" + (AT[i] == 5 ? ". 휴대폰이 꺼지면 안내도 끊깁니다. 안전한 곳에서 충전하세요" : AT[i] == 15 ? ". " + (screen ? "화면 표시를 줄이고 " : "") + "앞 안내는 그대로 합니다" : "");
        }
        if (heat >= 4 && toldHeat < 4) { toldHeat = 4; return "휴대폰이 너무 뜨겁습니다. 안내가 끊길 수 있으니 안전한 곳에서 식혀 주세요"; }
        if (heat == 3 && toldHeat < 3) { toldHeat = 3; return "휴대폰이 뜨거워 안내가 느려질 수 있습니다"; }
        return null;
    }
    /** 방식(음성·화면)별 소모량. 10분 넘게 이어진 구간만 계산한다 */
    private void segment(int pct, boolean charging, String m, long now) {
        if (mode != null && (charging || !m.equals(mode) || now - since >= 1800000)) close(pct, now);
        if (charging) { mode = null; return; }
        if (mode == null) { mode = m; from = pct; since = now; }
    }
    private void close(int pct, long now) {
        double min = (now - since) / 60000.0; if (mode != null && min >= 10 && pct <= from) log = String.format(Locale.KOREAN, "%s 모드 %.0f분 · %d%% → %d%% · 시간당 약 %.0f%%", mode, min, from, pct, (from - pct) * 60 / min); mode = null;
    }
    public void finish(int pct, long now) { close(pct, now); }
    /** 새로 계산된 소모량 기록. 없으면 null */
    public String log() { String s = log; log = null; return s; }
}
