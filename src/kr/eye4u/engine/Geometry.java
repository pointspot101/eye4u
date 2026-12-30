package kr.eye4u.engine;

/** 카메라 한 대로 거리와 방향을 추정한다(물체의 평균 크기를 이용한 근사값). */
public final class Geometry {
    private Geometry() {}

    public static double distance(Det d, Labels.Info info, int imgW, int imgH, double focalPx) {
        float mx = imgW * 0.015f, my = imgH * 0.015f;
        boolean cutV = d.y1 <= my || d.y2 >= imgH - my;
        boolean cutH = d.x1 <= mx || d.x2 >= imgW - mx;
        double byH = focalPx * info.h / Math.max(1, d.h());
        double byW = focalPx * info.w / Math.max(1, d.w());
        if (!cutV) return byH;                       // 위아래가 다 보이면 높이가 가장 정확
        if (!cutH) return Math.min(byH, byW);        // 잘렸으면 더 가까운 쪽으로 판단
        return Math.min(byH, byW);
    }
    /** 정면 기준 각도(도). 왼쪽이 음수. */
    public static double angle(Det d, int imgW, double focalPx) {
        return Math.toDegrees(Math.atan((d.cx() - imgW / 2.0) / focalPx));
    }
    /** 내 진행 통로(폭 약 1.2m)에 물체가 걸치는가 */
    public static boolean inPath(Det d, double dist, int imgW, double focalPx) {
        double l = (d.x1 - imgW / 2.0) / focalPx * dist, r = (d.x2 - imgW / 2.0) / focalPx * dist;
        return l < 0.6 && r > -0.6;
    }
}
