package kr.eye4u.engine;

/** 인식 결과 한 개. 좌표는 바로 세운 영상 기준 픽셀. */
public final class Det {
    public final int cls; public final float score, x1, y1, x2, y2;
    public Det(int cls, float score, float x1, float y1, float x2, float y2) {
        this.cls = cls; this.score = score; this.x1 = x1; this.y1 = y1; this.x2 = x2; this.y2 = y2;
    }
    public float w() { return x2 - x1; }
    public float h() { return y2 - y1; }
    public float cx() { return (x1 + x2) / 2; }
    public float iou(Det o) {
        float iw = Math.min(x2, o.x2) - Math.max(x1, o.x1), ih = Math.min(y2, o.y2) - Math.max(y1, o.y1);
        if (iw <= 0 || ih <= 0) return 0;
        float i = iw * ih;
        return i / (w() * h() + o.w() * o.h() - i);
    }
}
