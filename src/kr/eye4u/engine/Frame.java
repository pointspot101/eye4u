package kr.eye4u.engine;

/** 어떤 안경이든 이 형식으로 영상을 넘기면 된다. */
public final class Frame {
    public static final int NV21 = 0, JPEG = 1;
    public final int format, width, height;
    public final byte[] data;
    public final int rotation;       // 바로 세우려면 시계방향으로 돌릴 각도(0·90·180·270)
    public final double focalPx;     // 영상 픽셀 기준 초점거리
    public final long timeMs;        // 폰에 도착한 시각(SystemClock.elapsedRealtime)
    public Frame(int format, int w, int h, byte[] data, int rotation, double focalPx, long timeMs) {
        this.format = format; this.width = w; this.height = h; this.data = data;
        this.rotation = rotation; this.focalPx = focalPx; this.timeMs = timeMs;
    }
}
