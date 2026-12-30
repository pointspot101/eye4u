package kr.eye4u.engine;

/**
 * 얼마나 자주 볼지 정한다. 폰이 가만히 있고, 영상도 그대로이고, 알릴 물체도 없을 때만 천천히 본다.
 * 하나라도 아니거나 움직임 센서를 믿을 수 없으면 원래 속도로 본다. 휠체어·에스컬레이터처럼 흔들림이 적은 이동은 영상 변화로 안다.
 */
public final class Pace {
    /** 쉬는 간격은 추적이 끊기는 시간(Guide.LOST_MS)과 '안내 중단' 감시보다 충분히 짧아야 한다 */
    public static final int ACTIVE = 180, REST = 400;
    static final long CALM_MS = 3000;
    private volatile long busyAt, shakeAt = -1; private double gravity = -1; private byte[] ref; private long refAt;
    public Pace(long now) { busyAt = now; }
    /** 가속도 센서 값(m/s²) */
    public void shake(double x, double y, double z, long now) {
        double m = Math.sqrt(x * x + y * y + z * z); shakeAt = now;
        if (gravity < 0) gravity = m; if (Math.abs(m - gravity) > 0.5) busyAt = now; gravity += (m - gravity) * 0.1;
    }
    /** 아주 작게 줄인 흑백 영상. 1초쯤 전과 달라졌으면 움직이는 중이다 */
    public void view(byte[] g, long now) {
        if (ref == null || ref.length != g.length) { ref = g; refAt = now; busyAt = now; return; }
        long d = 0; for (int i = 0; i < g.length; i++) d += Math.abs((g[i] & 255) - (ref[i] & 255));
        if (d > 4L * g.length) { busyAt = now; ref = g; refAt = now; } else if (now - refAt > 1000) { ref = g; refAt = now; }
    }
    /** 알릴 물체가 보이거나 잘 안 보이는 상태 */
    public void busy(long now) { busyAt = now; }
    public boolean resting(long now) { return shakeAt >= 0 && now - shakeAt < 2000 && now - busyAt > CALM_MS; }
    public int gap(long now) { return resting(now) ? REST : ACTIVE; }
}
