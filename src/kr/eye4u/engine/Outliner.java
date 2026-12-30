package kr.eye4u.engine;

import java.util.ArrayList;
import java.util.List;
import org.opencv.core.*;
import org.opencv.dnn.Dnn;
import org.opencv.dnn.Net;
import org.opencv.imgproc.Imgproc;

/** 이미 찾은 물체의 윤곽을 딴다(RTMDet-Ins-tiny, Apache-2.0). 화면 표시용이며 안내 판단에는 쓰지 않는다. */
public final class Outliner {
    private static final int LONG = 416, K = 84;                 // 84번부터 물체마다 다른 윤곽 계산식 169개
    private final Net net;
    /** 마지막 trace에서 그 상자가 컴퓨터 모니터로 보였는가(바로 아래에 키보드·마우스·노트북이 있음) */
    public boolean[] monitor = new boolean[0];
    public Outliner(byte[] onnx) {
        MatOfByte m = new MatOfByte(onnx); net = Dnn.readNetFromONNX(m); m.release();
        net.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV); net.setPreferableTarget(Dnn.DNN_TARGET_CPU);
    }

    /** 물체마다 윤곽선 목록 {x,y,x,y…}. 좌표는 상자 기준 비율(0~1)이라 상자가 움직이면 따라 옮길 수 있다. 못 따면 null */
    public List<float[][]> trace(Mat bgr, List<Det> boxes) {
        double r = LONG / (double) Math.max(bgr.cols(), bgr.rows());
        int nw = (int) Math.round(bgr.cols() * r), nh = (int) Math.round(bgr.rows() * r), W = (nw + 31) / 32 * 32, H = (nh + 31) / 32 * 32;
        Mat small = new Mat(), pad = new Mat(), f = new Mat();
        Imgproc.resize(bgr, small, new Size(nw, nh), 0, 0, Imgproc.INTER_AREA);
        Core.copyMakeBorder(small, pad, 0, H - nh, 0, W - nw, Core.BORDER_CONSTANT, new Scalar(114, 114, 114));
        pad.convertTo(f, CvType.CV_32FC3); Core.subtract(f, new Scalar(103.53, 116.28, 123.675), f); Core.divide(f, new Scalar(57.375, 57.12, 58.395), f);
        Mat blob = Dnn.blobFromImage(f); net.setInput(blob);
        List<String> names = new ArrayList<String>(); names.add("L8"); names.add("L16"); names.add("L32"); names.add("feat");
        List<Mat> out = new ArrayList<Mat>(); net.forward(out, names);
        float[][] v = new float[4][];
        for (int i = 0; i < 4; i++) { Mat q = out.get(i).reshape(1, 1); v[i] = new float[(int) q.total()]; q.get(0, 0, v[i]); q.release(); out.get(i).release(); }
        small.release(); pad.release(); f.release(); blob.release();
        List<float[][]> res = new ArrayList<float[][]>();
        last = v; lastR = r; lastW = W; lastH = H; monitor = new boolean[boxes.size()]; for (int i = 0; i < monitor.length; i++) monitor[i] = boxes.get(i).cls == 62 && desk(v, boxes.get(i), r, W, H);
        for (Det d : boxes) res.add(one(v, d, r, W, H, bgr.cols(), bgr.rows()));
        return res;
    }

    private float[][] last; private double lastR; private int lastW, lastH;
    /** 마지막 trace 영상에서 이 자리에 사람이 있다고 보는 점수(0~1). 상자가 조금 어긋나도 받아들인다 */
    public float person(Det d) {
        float best = 0; if (last == null) return 1;
        for (int l = 0; l < 3; l++) { int s = 8 << l, w = lastW / s, n = w * (lastH / s); float[] o = last[l]; for (int i = 0; i < n; i++) {
            float p = (float) (1 / (1 + Math.exp(-o[i]))); if (p <= best) continue; double x = i % w * s, y = i / w * s;
            Det e = new Det(0, p, (float) ((x - pos(o[80 * n + i]) * s) / lastR), (float) ((y - pos(o[81 * n + i]) * s) / lastR), (float) ((x + pos(o[82 * n + i]) * s) / lastR), (float) ((y + pos(o[83 * n + i]) * s) / lastR));
            float iw = Math.min(d.x2, e.x2) - Math.max(d.x1, e.x1), ih = Math.min(d.y2, e.y2) - Math.max(d.y1, e.y1); if (iw > 0 && ih > 0 && iw * ih > .5f * Math.min(d.w() * d.h(), e.w() * e.h()) && d.iou(e) > .2f) best = p;
        } }
        return best;
    }
    private static boolean desk(float[][] v, Det d, double r, int W, int H) {
        for (int l = 0; l < 3; l++) { int s = 8 << l, w = W / s, n = w * (H / s); for (int c : new int[]{63, 64, 66}) for (int i = 0; i < n; i++) {
            if (v[l][c * n + i] < -1.4f) continue;                             // 점수 0.2: 화면 아래라는 위치가 맞을 때만 쓰므로 낮게 잡는다
            double x = i % w * s / r, y = i / w * s / r; if (x > d.x1 - d.w() * .6 && x < d.x2 + d.w() * .6 && y > d.y1 + d.h() * .7 && y < d.y2 + d.h() * 1.2) return true;
        } }
        return false;
    }
    private static float[][] one(float[][] v, Det d, double r, int W, int H, int cols, int rows) {
        Labels.Info want = Labels.of(d.cls); float best = 0; int bl = 0, bi = 0;
        for (int l = 0; l < 3; l++) {
            int s = 8 << l, w = W / s, h = H / s, n = w * h; float[] o = v[l];
            for (int c = 0; c < 80; c++) {
                Labels.Info in = Labels.of(c); if (in == null || !(c == d.cls || Labels.same(in, want))) continue;
                for (int i = 0; i < n; i++) {
                    float z = o[c * n + i]; if (z < -1.7f) continue;          // 점수 0.15. 물체가 있다는 것은 이미 확인됨
                    double x = i % w * s, y = i / w * s;
                    float a = d.iou(new Det(c, 0, (float) ((x - pos(o[80 * n + i]) * s) / r), (float) ((y - pos(o[81 * n + i]) * s) / r), (float) ((x + pos(o[82 * n + i]) * s) / r), (float) ((y + pos(o[83 * n + i]) * s) / r)));
                    float g = a < .5f ? 0 : a * (float) (1 / (1 + Math.exp(-z)));
                    if (g > best) { best = g; bl = l; bi = i; }
                }
            }
        }
        if (best == 0) return null;
        int s = 8 << bl, w = W / s, n = w * (H / s), fw = W / 8, fh = H / 8, fn = fw * fh; float[] k = new float[169], F = v[3], m = new float[fn];
        for (int i = 0; i < 169; i++) k[i] = v[bl][(K + i) * n + bi];
        float px = bi % w * s, py = bi / w * s; float[] in = new float[10], a = new float[8], b = new float[8];
        for (int i = 0; i < fn; i++) {
            in[0] = (px - i % fw * 8) / (s * 8f); in[1] = (py - i / fw * 8) / (s * 8f);
            for (int j = 0; j < 8; j++) in[2 + j] = F[j * fn + i];
            for (int j = 0; j < 8; j++) { float t = k[152 + j]; for (int q = 0; q < 10; q++) t += k[j * 10 + q] * in[q]; a[j] = Math.max(0, t); }
            float t2 = k[168];
            for (int j = 0; j < 8; j++) { float t = k[160 + j]; for (int q = 0; q < 8; q++) t += k[80 + j * 8 + q] * a[q]; t2 += k[144 + j] * Math.max(0, t); }
            m[i] = t2;
        }
        // 칸 사이를 부드럽게 채운 뒤 물체 둘레만 자른다
        Mat small = new Mat(fh, fw, CvType.CV_32F), big = new Mat(), bin = new Mat(); small.put(0, 0, m);
        Imgproc.resize(small, big, new Size(fw * 8, fh * 8), 0, 0, Imgproc.INTER_LINEAR);
        double gx = d.w() * .06, gy = d.h() * .06; int L = clip((d.x1 - gx) * r, fw * 8), T = clip((d.y1 - gy) * r, fh * 8), R = clip((d.x2 + gx) * r, (int) Math.round(cols * r)), B = clip((d.y2 + gy) * r, (int) Math.round(rows * r));
        if (R - L < 4 || B - T < 4) { small.release(); big.release(); return null; }
        Mat roi = big.submat(T, B, L, R); Core.compare(roi, new Scalar(0), bin, Core.CMP_GT);
        Mat edge = new Mat(); Core.copyMakeBorder(bin, edge, 1, 1, 1, 1, Core.BORDER_CONSTANT, new Scalar(0));
        List<MatOfPoint> cs = new ArrayList<MatOfPoint>(); Mat hier = new Mat(); Imgproc.findContours(edge, cs, hier, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE);
        double top = 0; for (MatOfPoint c : cs) top = Math.max(top, Imgproc.contourArea(c));
        List<float[]> res = new ArrayList<float[]>();
        for (MatOfPoint c : cs) {
            if (top >= .1 * d.w() * d.h() * r * r && Imgproc.contourArea(c) >= top * .08) {   // 부스러기는 버린다
                MatOfPoint2f p = new MatOfPoint2f(c.toArray()), q = new MatOfPoint2f(); Imgproc.approxPolyDP(p, q, .8, true); Point[] pt = q.toArray(); p.release(); q.release();
                if (pt.length >= 3) { float[] o = new float[pt.length * 2]; for (int i = 0; i < pt.length; i++) { o[2 * i] = (float) (((pt[i].x - 1 + L) / r - d.x1) / d.w()); o[2 * i + 1] = (float) (((pt[i].y - 1 + T) / r - d.y1) / d.h()); } res.add(o); }
            }
            c.release();
        }
        small.release(); big.release(); roi.release(); bin.release(); edge.release(); hier.release();
        return res.isEmpty() ? null : res.toArray(new float[0][]);
    }
    private static float pos(float x) { return x > 0 ? x : 0; }
    private static int clip(double x, int hi) { return (int) Math.max(0, Math.min(hi, Math.round(x))); }
}
