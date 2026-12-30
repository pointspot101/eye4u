package kr.eye4u.engine;

import java.util.ArrayDeque;
import java.util.Iterator;
import org.opencv.core.*;
import org.opencv.imgproc.CLAHE;
import org.opencv.imgproc.Imgproc;

/**
 * 어두운 곳과 뿌연 곳에서 인식을 돕는다. 모의 시험에서 효과가 확인된 두 가지만 쓴다.
 * 어두울 때: 직전 영상 두 장을 흔들림에 맞춰 겹쳐 잡음을 줄인다. 뿌열 때: 대비를 편다.
 */
public final class Vision {
    public static final int CLEAR = 0, DIM = 1, HAZE = 2, GLARE = 3, BLIND = 4;
    public int state = CLEAR; public double light, spread;
    private static final Size S = new Size(160, 120);
    private static final class Past { Mat full, small; long at; }
    private final ArrayDeque<Past> past = new ArrayDeque<Past>(); private Mat window;

    /** 인식에 쓸 영상을 돌려준다. 원본과 다른 Mat이면 호출한 쪽이 release 한다 */
    public Mat improve(Mat bgr, long now) {
        Mat s = new Mat(), g = new Mat(); Imgproc.resize(bgr, s, new Size(64, 64), 0, 0, Imgproc.INTER_AREA); Imgproc.cvtColor(s, g, Imgproc.COLOR_BGR2GRAY);
        MatOfDouble m = new MatOfDouble(), d = new MatOfDouble(); Core.meanStdDev(g, m, d); light = m.toArray()[0]; spread = d.toArray()[0];
        Mat hot = new Mat(); Core.compare(g, new Scalar(248), hot, Core.CMP_GT); double glare = Core.countNonZero(hot) / 4096.0;
        s.release(); g.release(); m.release(); d.release(); hot.release();
        state = light < 11 || spread < 2.5 ? BLIND : light < 32 ? DIM : spread < 9 && light > 60 ? HAZE : glare > 0.22 ? GLARE : CLEAR;
        if (state == HAZE) { clear(); return stretch(bgr); }
        if (light >= 40) { clear(); return bgr; }
        return stack(bgr, now);
    }
    public void clear() { for (Past p : past) { p.full.release(); p.small.release(); } past.clear(); }

    private Mat stack(Mat bgr, long now) {
        if (window == null) { window = new Mat(); Imgproc.createHanningWindow(window, S, CvType.CV_32F); }
        for (Iterator<Past> i = past.iterator(); i.hasNext(); ) { Past p = i.next(); if (now - p.at > 700 || p.full.cols() != bgr.cols() || p.full.rows() != bgr.rows()) { p.full.release(); p.small.release(); i.remove(); } }
        Past me = new Past(); me.full = bgr.clone(); me.at = now; Mat g = new Mat(), t = new Mat(); Imgproc.cvtColor(bgr, g, Imgproc.COLOR_BGR2GRAY); Imgproc.resize(g, t, S, 0, 0, Imgproc.INTER_AREA); Imgproc.GaussianBlur(t, t, new Size(5, 5), 0); me.small = new Mat(); t.convertTo(me.small, CvType.CV_32F); g.release(); t.release();
        Mat sum = new Mat(); bgr.convertTo(sum, CvType.CV_32FC3); int n = 1;
        for (Past p : past) {
            double[] sure = new double[1]; Point k = Imgproc.phaseCorrelate(p.small, me.small, window, sure);
            if (sure[0] < 0.05 || Math.abs(k.x) > 20 || Math.abs(k.y) > 15) continue;      // 너무 많이 움직였으면 겹치지 않는다
            Mat a = new Mat(2, 3, CvType.CV_64F); a.put(0, 0, 1, 0, k.x * bgr.cols() / S.width, 0, 1, k.y * bgr.rows() / S.height);
            Mat w = new Mat(); Imgproc.warpAffine(p.full, w, a, bgr.size(), Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE); Core.add(sum, w, sum, new Mat(), CvType.CV_32FC3); w.release(); a.release(); n++;
        }
        past.addLast(me); while (past.size() > 2) { Past p = past.removeFirst(); p.full.release(); p.small.release(); }
        Mat avg = new Mat(), out = new Mat(); sum.convertTo(avg, CvType.CV_8UC3, 1.0 / n); sum.release();
        Imgproc.bilateralFilter(avg, out, 5, 30, 3); avg.release(); return out;
    }
    private static Mat stretch(Mat bgr) {
        Mat s = new Mat(); Imgproc.resize(bgr, s, S, 0, 0, Imgproc.INTER_AREA); Mat g = new Mat(); Imgproc.cvtColor(s, g, Imgproc.COLOR_BGR2GRAY);
        byte[] v = new byte[(int) g.total()]; g.get(0, 0, v); s.release(); g.release(); int[] h = new int[256]; for (byte b : v) h[b & 255]++;
        int lo = 0, hi = 255, c = 0; for (int i = 0; i < 256; i++) { c += h[i]; if (c > v.length * 0.01) { lo = i; break; } } c = 0; for (int i = 255; i >= 0; i--) { c += h[i]; if (c > v.length * 0.01) { hi = i; break; } }
        double k = 255.0 / Math.max(hi - lo, 8); Mat out = new Mat(); bgr.convertTo(out, -1, k, -lo * k); return out;
    }

    // ---------- 저시력용 화면 ----------
    public static final int NORMAL = 0, CONTRAST = 1, EDGES = 2;
    /** 사람 눈으로 보기 좋게 바꾼 RGBA 영상 */
    public static Mat display(Mat bgr, int mode, double light) {
        Mat out = new Mat();
        if (mode == NORMAL && light >= 60) { Imgproc.cvtColor(bgr, out, Imgproc.COLOR_BGR2RGBA); return out; }
        if (mode == NORMAL) { Mat b = brighten(bgr, light); Imgproc.cvtColor(b, out, Imgproc.COLOR_BGR2RGBA); b.release(); return out; }
        Mat g = new Mat(), b = light < 60 ? brighten(bgr, light) : bgr; Imgproc.cvtColor(b, g, Imgproc.COLOR_BGR2GRAY); if (b != bgr) b.release();
        if (mode == CONTRAST) { CLAHE c = Imgproc.createCLAHE(4, new Size(6, 6)); Mat q = new Mat(); c.apply(g, q); c.collectGarbage(); Core.addWeighted(q, 1.35, q, 0, -40, q); Imgproc.cvtColor(q, out, Imgproc.COLOR_GRAY2RGBA); q.release(); }
        else {      // 검은 바탕에 노란 윤곽선
            Imgproc.GaussianBlur(g, g, new Size(5, 5), 0); double m = Core.mean(g).val[0]; Mat e = new Mat(); Imgproc.Canny(g, e, m * 0.45, m * 1.1);
            Mat k = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(3, 3)); Imgproc.dilate(e, e, k); k.release();
            out.create(g.size(), CvType.CV_8UC4); out.setTo(new Scalar(0, 0, 0, 255)); out.setTo(new Scalar(255, 221, 60, 255), e); e.release();
        }
        g.release(); return out;
    }
    private static Mat brighten(Mat bgr, double light) {
        double g = Math.max(0.3, Math.min(1, Math.log(0.4) / Math.log(Math.max(light, 3) / 255))); byte[] t = new byte[256]; for (int i = 0; i < 256; i++) t[i] = (byte) Math.round(Math.pow(i / 255.0, g) * 255);
        Mat l = new Mat(1, 256, CvType.CV_8U), o = new Mat(); l.put(0, 0, t); Core.LUT(bgr, l, o); l.release(); return o;
    }

    // ---------- 언제 말하고 언제 불을 켤지 ----------
    /** 잘 안 보이는 상태가 이어질 때만 말하고, 나아지면 한 번 알린다 */
    public static final class Notice {
        private int cur = CLEAR, told = CLEAR; private long since, last = -100000; public boolean alarm;
        public String step(int state, long now) {
            alarm = false; if (state != cur) { cur = state; since = now; }
            if (now - since < (cur == CLEAR ? 3000 : cur == BLIND ? 1200 : 1800)) return null;
            if (cur == CLEAR) { if (told == CLEAR) return null; told = CLEAR; last = -100000; return "다시 잘 보입니다"; }
            if (cur == told && now - last < (cur == BLIND ? 6000 : 30000)) return null;
            told = cur; last = now; alarm = cur == BLIND;
            return cur == BLIND ? "카메라가 가려졌거나 너무 어둡습니다. 안내할 수 없습니다"
                 : cur == DIM ? "어두워서 놓치는 것이 많을 수 있습니다. 지팡이로 확인하세요"
                 : cur == HAZE ? "앞이 뿌옇거나 벽이 가깝습니다. 안내를 믿지 마세요"
                 : "빛이 너무 강해 놓칠 수 있습니다";
        }
        public void reset() { cur = told = CLEAR; since = 0; last = -100000; }
    }
    /** 손전등 자동 켜기. lux는 휴대폰 앞면 조도 센서 값이고 없으면 음수 */
    public static final class Torch {
        public static final int AUTO = 0, ON = 1, OFF = 2;
        public int mode = AUTO; public boolean lit; private long dark = -1, bright = -1, offAt = -100000;
        /** 켜고 끈 것이 바뀌면 true */
        public boolean step(double light, double lux, long now) {
            boolean want = lit;
            if (mode == ON) want = true; else if (mode == OFF) want = false;
            else if (!lit) {
                boolean d = light < 32 && (lux < 0 || lux < 40);       // 낮에 손으로 렌즈를 가린 경우는 켜지 않는다
                if (!d) dark = -1; else if (dark < 0) dark = now; else if (now - dark > 1200 && now - offAt > 20000) want = true;
            } else {
                boolean b = lux > 120 || light > 130;
                if (!b) bright = -1; else if (bright < 0) bright = now; else if (now - bright > 5000) want = false;
            }
            if (want == lit) return false;
            lit = want; dark = bright = -1; if (!lit) offAt = now; return true;
        }
    }
}
