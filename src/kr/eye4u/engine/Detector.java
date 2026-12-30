package kr.eye4u.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.opencv.core.*;
import org.opencv.dnn.Dnn;
import org.opencv.dnn.Net;
import org.opencv.imgcodecs.Imgcodecs;
import org.opencv.imgproc.Imgproc;

/** YOLOX(Apache-2.0)를 폰 안에서 실행한다. 인터넷을 쓰지 않는다. */
public final class Detector {
    private static final int SIZE = 416;
    private final Net net;

    public Detector(byte[] onnx) {
        MatOfByte m = new MatOfByte(onnx);
        net = Dnn.readNetFromONNX(m);
        m.release();
        net.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV);
        net.setPreferableTarget(Dnn.DNN_TARGET_CPU);
    }

    /** 바로 세운 BGR 영상. 다 쓰면 release() 해야 한다. */
    public static Mat upright(Frame f) {
        Mat bgr = new Mat();
        if (f.format == Frame.JPEG) {
            MatOfByte b = new MatOfByte(f.data);
            Mat t = Imgcodecs.imdecode(b, Imgcodecs.IMREAD_COLOR | Imgcodecs.IMREAD_IGNORE_ORIENTATION);
            b.release(); bgr.release(); bgr = t;
            if (bgr.empty()) throw new IllegalArgumentException("손상된 영상");
        } else {
            Mat yuv = new Mat(f.height * 3 / 2, f.width, CvType.CV_8UC1);
            yuv.put(0, 0, f.data);
            Imgproc.cvtColor(yuv, bgr, Imgproc.COLOR_YUV2BGR_NV21);
            yuv.release();
        }
        int code = f.rotation == 90 ? Core.ROTATE_90_CLOCKWISE : f.rotation == 180 ? Core.ROTATE_180
                 : f.rotation == 270 ? Core.ROTATE_90_COUNTERCLOCKWISE : -1;
        if (code >= 0) { Mat r = new Mat(); Core.rotate(bgr, r, code); bgr.release(); bgr = r; }
        return bgr;
    }

    /** 너무 어둡거나 렌즈가 가려져 아무것도 볼 수 없는 영상인가 */
    public static boolean blind(Mat bgr) {
        Mat s = new Mat(); Imgproc.resize(bgr, s, new Size(64, 64), 0, 0, Imgproc.INTER_AREA);
        MatOfDouble mean = new MatOfDouble(), std = new MatOfDouble();
        Core.meanStdDev(s, mean, std);
        double[] a = mean.toArray(), d = std.toArray();
        double lum = 0.114 * a[0] + 0.587 * a[1] + 0.299 * a[2], dev = Math.max(d[0], Math.max(d[1], d[2]));
        s.release(); mean.release(); std.release();
        return lum < 18 || dev < 6;
    }

    /** 글자를 읽기에 너무 어두운가 (흰 종이는 단조로워도 정상이다) */
    public static boolean dark(Mat bgr) { double[] a = Core.mean(bgr).val; return 0.114 * a[0] + 0.587 * a[1] + 0.299 * a[2] < 22; }

    /**
     * 질문을 받았을 때 한 번 꼼꼼히 본다. 전체와 여섯 조각을 따로 보고, 덜 확실한 것도 점수와 함께 돌려준다.
     * 여러 번 돌리므로 실시간 안내에는 쓰지 않는다.
     */
    public List<Det> careful(Mat bgr) {
        double k = Math.min(1, 1600.0 / Math.max(bgr.cols(), bgr.rows())); Mat m = bgr;
        if (k < 1) { m = new Mat(); Imgproc.resize(bgr, m, new Size(), k, k, Imgproc.INTER_AREA); }
        int W = m.cols(), H = m.rows(), nx = W > H ? 3 : 2, ny = W > H ? 2 : 3; float back = (float) (1 / k);
        List<Det> whole = detect(m, FAINT), parts = new ArrayList<Det>();
        double tw = W / (nx - (nx - 1) * .25), th = H / (ny - (ny - 1) * .25);          // 조각끼리 25% 겹친다
        for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) {
            int x = (int) (i * tw * .75), y = (int) (j * th * .75), w = Math.min((int) tw, W - x), h = Math.min((int) th, H - y);
            Mat part = m.submat(y, y + h, x, x + w);
            for (Det d : detect(part, FAINT)) {
                boolean cut = d.x1 <= 3 && x > 0 || d.y1 <= 3 && y > 0 || d.x2 >= w - 3 && x + w < W - 3 || d.y2 >= h - 3 && y + h < H - 3;
                if (!cut) parts.add(new Det(d.cls, d.score, d.x1 + x, d.y1 + y, d.x2 + x, d.y2 + y));       // 조각 경계에서 잘린 것은 크기를 알 수 없어 버린다
            }
            part.release();
        }
        if (m != bgr) m.release();
        List<Det> all = new ArrayList<Det>(whole); all.addAll(parts);
        // 전체 사진에서 확실한 것이 먼저다. 조각만 보면 개를 고양이로 부르는 식으로 이름을 틀리기 쉽다
        final java.util.Set<Det> firm = new java.util.HashSet<Det>(); for (Det d : whole) if (d.score >= Labels.of(d.cls).minScore) firm.add(d);
        Collections.sort(all, new Comparator<Det>() { public int compare(Det a, Det b) { boolean x = firm.contains(a), y = firm.contains(b); return x != y ? (x ? -1 : 1) : Float.compare(b.score, a.score); } });
        List<Det> keep = new ArrayList<Det>();
        for (Det d : all) {
            boolean ok = true;
            for (Det o : keep) {      // 같은 물체의 일부이거나, 같은 자리를 다른 이름으로 부른 것
                float iw = Math.min(d.x2, o.x2) - Math.max(d.x1, o.x1), ih = Math.min(d.y2, o.y2) - Math.max(d.y1, o.y1), in = iw > 0 && ih > 0 ? iw * ih : 0;
                boolean same = Labels.same(Labels.of(o.cls), Labels.of(d.cls)) || o.cls == d.cls;
                if (same && in > .6f * Math.min(d.w() * d.h(), o.w() * o.h()) || o.iou(d) > .45f) { ok = false; break; }
            }
            if (ok) keep.add(d);
        }
        List<Det> res = new ArrayList<Det>(); for (Det d : keep) res.add(new Det(d.cls, d.score, d.x1 * back, d.y1 * back, d.x2 * back, d.y2 * back));
        return res;
    }
    /** 꼼꼼히 볼 때 받아들이는 가장 낮은 점수 */
    static final float FAINT = 0.30f;

    public List<Det> detect(Mat bgr) { return detect(bgr, 0.3f); }
    private List<Det> detect(Mat bgr, float floor) {
        double r = Math.min(SIZE / (double) bgr.cols(), SIZE / (double) bgr.rows());
        int nw = (int) Math.round(bgr.cols() * r), nh = (int) Math.round(bgr.rows() * r);
        Mat small = new Mat(), pad = new Mat();
        Imgproc.resize(bgr, small, new Size(nw, nh), 0, 0, r < 0.6 ? Imgproc.INTER_AREA : Imgproc.INTER_LINEAR);
        Core.copyMakeBorder(small, pad, 0, SIZE - nh, 0, SIZE - nw, Core.BORDER_CONSTANT, new Scalar(114, 114, 114));
        Mat blob = Dnn.blobFromImage(pad, 1.0, new Size(SIZE, SIZE), new Scalar(0, 0, 0), false, false);
        net.setInput(blob);
        Mat out = net.forward();
        float[] v = new float[(int) out.total()];
        Mat flat = out.reshape(1, 1);
        flat.get(0, 0, v);
        small.release(); pad.release(); blob.release(); flat.release(); out.release();
        return nms(decode(v, r, bgr.cols(), bgr.rows(), floor), 0.45f);
    }

    static List<Det> decode(float[] v, double r, int W, int H, float floor) {
        List<Det> res = new ArrayList<Det>();
        int k = 0;
        for (int stride = 8; stride <= 32; stride *= 2) {
            int g = SIZE / stride;
            for (int y = 0; y < g; y++) for (int x = 0; x < g; x++, k += 85) {
                float obj = v[k + 4];
                if (obj < floor) continue;
                int c = 0; float best = 0;
                for (int j = 0; j < 80; j++) if (v[k + 5 + j] > best) { best = v[k + 5 + j]; c = j; }
                float s = obj * best;
                if (s < floor || Labels.of(c) == null) continue;
                double cx = (v[k] + x) * stride / r, cy = (v[k + 1] + y) * stride / r;
                double w = Math.exp(v[k + 2]) * stride / r, h = Math.exp(v[k + 3]) * stride / r;
                res.add(new Det(c, s, (float) Math.max(0, cx - w / 2), (float) Math.max(0, cy - h / 2),
                        (float) Math.min(W, cx + w / 2), (float) Math.min(H, cy + h / 2)));
            }
        }
        return res;
    }
    static List<Det> nms(List<Det> in, float thr) {
        Collections.sort(in, new Comparator<Det>() { public int compare(Det a, Det b) { return Float.compare(b.score, a.score); } });
        List<Det> keep = new ArrayList<Det>();
        for (Det d : in) {
            boolean ok = d.w() > 2 && d.h() > 2;
            for (Det o : keep) if (Labels.same(Labels.of(o.cls), Labels.of(d.cls)) && o.iou(d) > thr) { ok = false; break; }
            if (ok) keep.add(d);
        }
        return keep;
    }
}
