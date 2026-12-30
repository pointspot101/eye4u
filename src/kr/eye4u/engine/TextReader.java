package kr.eye4u.engine;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;
import org.opencv.core.*;
import org.opencv.dnn.Dnn;
import org.opencv.dnn.Net;
import org.opencv.imgproc.Imgproc;

/** 사진 속 한글·영문·숫자를 폰 안에서 읽는다. PP-OCRv5(Apache-2.0) 모델 사용. */
public final class TextReader {
    public static final class Page {
        public final List<String> lines = new ArrayList<String>();
        public int dropped;               // 흐려서 읽지 못하고 뺀 줄
        public String cut = "";           // 글자가 잘린 쪽(왼쪽·오른쪽·위쪽·아래쪽)
        public double confidence;
        public boolean empty() { return lines.isEmpty(); }
    }
    static final class Box {
        double cx, cy, w, h, ang; String text = ""; double conf;   // w = 글줄 방향 길이
        double l, r, t, b;                                          // 기울기를 바로잡은 뒤의 범위
    }
    private static final int RW = 480, RH = 48, DET = 1280;
    private static final Pattern MEDICINE = Pattern.compile("mg|㎎|밀리그램|복용|용법|용량|1일\\s*\\d|처방|의약품");
    private final Net det, rec; private final String[] dict;

    public TextReader(byte[] detModel, byte[] recModel, String dictText) {
        det = load(detModel); rec = load(recModel); dict = dictText.split("\n", -1);
    }
    private static Net load(byte[] b) {
        MatOfByte m = new MatOfByte(b); Net n = Dnn.readNetFromONNX(m); m.release();
        n.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV); n.setPreferableTarget(Dnn.DNN_TARGET_CPU); return n;
    }

    public Page read(Mat img) {
        List<Box> boxes = find(img);
        int tall = 0; for (Box b : boxes) if (Math.abs(b.ang) > 45) tall++;
        boolean side = boxes.size() > 0 && tall * 2 > boxes.size();       // 책을 옆으로 비춘 경우
        Page best = page(img, side ? 90 : 0);
        if (best.confidence < 0.80 && !boxes.isEmpty()) {                 // 거꾸로 비춘 경우까지 확인
            Page other = page(img, side ? 270 : 180);
            if (other.confidence > best.confidence + 0.05) best = other;
        }
        return best;
    }

    private Page page(Mat src, int turn) {
        Mat img = src; boolean own = false;
        if (turn != 0) { img = new Mat(); own = true; Core.rotate(src, img, turn == 90 ? Core.ROTATE_90_CLOCKWISE : turn == 180 ? Core.ROTATE_180 : Core.ROTATE_90_COUNTERCLOCKWISE); }
        Page p = new Page();
        List<Box> all = find(img), ok = new ArrayList<Box>();
        double sum = 0; int n = 0, cutL = 0, cutR = 0, cutT = 0, cutB = 0;
        for (Box b : all) {
            recognize(img, b);
            if (b.text.isEmpty()) continue;
            int len = b.text.length(); sum += b.conf * len; n += len;
            if (b.conf < 0.80) { if (len > 1) p.dropped++; continue; }   // 확신이 낮으면 지어내지 않고 뺀다
            ok.add(b);
            double c = Math.abs(Math.cos(Math.toRadians(b.ang))), s = Math.abs(Math.sin(Math.toRadians(b.ang)));
            double hw = (b.w * c + b.h * s) / 2, hh = (b.w * s + b.h * c) / 2, m = 0.008;
            if (b.cx - hw < img.cols() * m) cutL++; if (b.cx + hw > img.cols() * (1 - m)) cutR++;
            if (b.cy - hh < img.rows() * m) cutT++; if (b.cy + hh > img.rows() * (1 - m)) cutB++;
        }
        p.confidence = n == 0 ? 0 : sum / n;
        int need = Math.max(2, ok.size() / 4);
        if (turn == 0) p.cut = cutL >= need ? "왼쪽" : cutR >= need ? "오른쪽" : cutT > 0 && ok.size() > 2 ? "위쪽" : cutB > 0 && ok.size() > 2 ? "아래쪽" : "";
        order(ok, p.lines);
        if (own) img.release();
        return p;
    }

    /** 글자가 있는 자리를 찾는다 */
    private List<Box> find(Mat img) {
        double s = Math.min(1.5, DET / (double) Math.max(img.cols(), img.rows()));
        int w = Math.max(32, (int) Math.round(img.cols() * s / 32) * 32), h = Math.max(32, (int) Math.round(img.rows() * s / 32) * 32);
        double sx = img.cols() / (double) w, sy = img.rows() / (double) h;
        Mat small = new Mat(), f = new Mat();
        Imgproc.resize(img, small, new Size(w, h), 0, 0, s < 1 ? Imgproc.INTER_AREA : Imgproc.INTER_LINEAR);
        small.convertTo(f, CvType.CV_32FC3, 1 / 255.0);
        Core.subtract(f, new Scalar(0.485, 0.456, 0.406), f); Core.divide(f, new Scalar(0.229, 0.224, 0.225), f);
        Mat blob = Dnn.blobFromImage(f); det.setInput(blob); Mat out = det.forward();
        Mat prob = out.reshape(1, h), bin = new Mat();
        Core.compare(prob, new Scalar(0.3), bin, Core.CMP_GT);
        List<MatOfPoint> cs = new ArrayList<MatOfPoint>(); Mat hier = new Mat();
        Imgproc.findContours(bin, cs, hier, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE);
        List<Box> res = new ArrayList<Box>();
        for (MatOfPoint c : cs) {
            if (res.size() < 300) {
                MatOfPoint2f c2 = new MatOfPoint2f(c.toArray()); RotatedRect r = Imgproc.minAreaRect(c2); c2.release();
                Rect br = Imgproc.boundingRect(c);
                if (Math.min(r.size.width, r.size.height) >= 3 && br.width > 1 && br.height > 1) {
                    Mat roi = prob.submat(br), mask = Mat.zeros(br.size(), CvType.CV_8UC1);
                    Point[] pts = c.toArray(); for (Point q : pts) { q.x -= br.x; q.y -= br.y; }
                    MatOfPoint mp = new MatOfPoint(pts); Imgproc.fillPoly(mask, Collections.singletonList(mp), new Scalar(255));
                    double score = Core.mean(roi, mask).val[0]; roi.release(); mask.release(); mp.release();
                    if (score >= 0.55) res.add(box(r, sx, sy));
                }
            }
            c.release();
        }
        small.release(); f.release(); blob.release(); prob.release(); out.release(); bin.release(); hier.release();
        return res;
    }
    private static Box box(RotatedRect r, double sx, double sy) {
        double w = r.size.width, h = r.size.height, a = r.angle;
        double grow = w * h * 1.6 / (2 * (w + h)) * 2; w += grow; h += grow;
        while (a > 45) { a -= 90; double t = w; w = h; h = t; }
        while (a <= -45) { a += 90; double t = w; w = h; h = t; }
        Box b = new Box(); b.cx = r.center.x * sx; b.cy = r.center.y * sy;
        if (h > w * 1.8) { double t = w; w = h; h = t; a = a > 0 ? a - 90 : a + 90; if (a == 90) a = -90; b.w = w * sy; b.h = h * sx; }   // 세로로 누운 글줄
        else { b.w = w * sx; b.h = h * sy; }
        b.ang = a; return b;
    }

    private void recognize(Mat img, Box b) {
        int lw = (int) Math.ceil(RH * b.w / Math.max(1, b.h)); if (lw < 4) return;
        double a = Math.toRadians(b.ang), c = Math.cos(a), s = Math.sin(a), hw = b.w / 2, hh = b.h / 2;
        MatOfPoint2f from = new MatOfPoint2f(new Point(b.cx - hw * c + hh * s, b.cy - hw * s - hh * c), new Point(b.cx + hw * c + hh * s, b.cy + hw * s - hh * c), new Point(b.cx - hw * c - hh * s, b.cy - hw * s + hh * c));
        MatOfPoint2f to = new MatOfPoint2f(new Point(0, 0), new Point(lw, 0), new Point(0, RH));
        Mat m = Imgproc.getAffineTransform(from, to), line = new Mat();
        Imgproc.warpAffine(img, line, m, new Size(lw, RH), Imgproc.INTER_AREA, Core.BORDER_REPLICATE);
        StringBuilder sb = new StringBuilder(); double conf = 0; int n = 0;
        for (int x = 0; x < lw; ) {
            int end = lw - x <= RW ? lw : gap(line, x + RW * 6 / 10, x + RW);   // 긴 줄은 글자 사이 빈 곳에서 나눈다
            Mat part = line.submat(0, RH, x, end), pad = new Mat();
            Core.copyMakeBorder(part, pad, 0, 0, 0, RW - (end - x), Core.BORDER_CONSTANT | Core.BORDER_ISOLATED, new Scalar(127.5, 127.5, 127.5));
            Mat blob = Dnn.blobFromImage(pad, 1 / 127.5, new Size(RW, RH), new Scalar(127.5, 127.5, 127.5), false, false);
            rec.setInput(blob); Mat out = rec.forward(); int steps = out.size(1), k = out.size(2);
            float[] v = new float[steps * k]; Mat flat = out.reshape(1, 1); flat.get(0, 0, v);
            int prev = 0;
            for (int t = 0; t < steps; t++) {
                int bi = 0; float bv = -1; for (int j = 0, o = t * k; j < k; j++) if (v[o + j] > bv) { bv = v[o + j]; bi = j; }
                if (bi != 0 && bi != prev) { sb.append(bi == k - 1 ? " " : bi <= dict.length ? dict[bi - 1] : ""); conf += bv; n++; }
                prev = bi;
            }
            part.release(); pad.release(); blob.release(); flat.release(); out.release();
            if (end < lw && wordGap) sb.append(' ');
            x = end;
        }
        b.text = Normalizer.normalize(sb.toString(), Normalizer.Form.NFC).replaceAll("([가-힣][.?!,])(?=[가-힣])", "$1 ").trim().replaceAll("\\s+", " "); b.conf = n == 0 ? 0 : conf / n;
        from.release(); to.release(); m.release(); line.release();
    }
    private boolean wordGap;
    private int gap(Mat line, int a, int b) {
        Mat g = new Mat(), sub = line.submat(0, RH, a, b); Imgproc.cvtColor(sub, g, Imgproc.COLOR_BGR2GRAY);
        byte[] v = new byte[(int) g.total()]; g.get(0, 0, v); int w = b - a; double[] var = new double[w];
        for (int x = 0; x < w; x++) { int mn = 255, mx = 0; for (int y = 4; y < RH - 4; y++) { int q = v[y * w + x] & 255; mn = Math.min(mn, q); mx = Math.max(mx, q); } var[x] = mx - mn; }
        g.release(); sub.release();
        double best = Double.MAX_VALUE; int at = b;
        for (int x = 4; x < w - 4; x++) { double s = 0; for (int d = -4; d <= 4; d++) s += var[x + d]; if (s <= best) { best = s; at = a + x; } }
        wordGap = best < 9 * 28; return at;
    }

    /** 단이 나뉜 책도 왼쪽 단부터 차례로 읽는다 */
    static void order(List<Box> in, List<String> out) {
        if (in.isEmpty()) return;
        double[] an = new double[in.size()]; double[] hs = new double[in.size()];
        for (int i = 0; i < an.length; i++) { an[i] = in.get(i).ang; hs[i] = in.get(i).h; }
        java.util.Arrays.sort(an); java.util.Arrays.sort(hs); double t = -Math.toRadians(an[an.length / 2]), mh = hs[hs.length / 2];
        for (Box b : in) { double x = b.cx * Math.cos(t) - b.cy * Math.sin(t), y = b.cx * Math.sin(t) + b.cy * Math.cos(t);
            b.l = x - b.w / 2; b.r = x + b.w / 2; b.t = y - b.h * 0.35; b.b = y + b.h * 0.35; }
        cut(new ArrayList<Box>(in), mh, out, 0);
    }
    private static void cut(List<Box> v, final double mh, List<String> out, int depth) {
        List<List<Box>> g = depth > 12 || v.size() < 4 ? null : split(v, true, mh * 1.0);   // 세로로 긴 빈 틈 = 단 구분
        if (g != null && g.size() > 1) { boolean real = true; for (List<Box> c : g) if (rows(c).size() < 2) real = false;
            if (real) { for (List<Box> c : g) cut(c, mh, out, depth + 1); return; } }
        g = depth > 12 || v.size() < 6 ? null : split(v, false, mh * 0.9);
        if (g != null && g.size() > 1) { for (List<Box> c : g) cut(c, mh, out, depth + 1); return; }
        for (List<Box> r : rows(v)) { StringBuilder s = new StringBuilder(); for (Box b : r) { if (s.length() > 0) s.append(' '); s.append(b.text); } out.add(s.toString()); }
    }
    private static List<List<Box>> split(List<Box> v, final boolean x, double gap) {
        List<Box> s = new ArrayList<Box>(v);
        Collections.sort(s, new Comparator<Box>() { public int compare(Box a, Box b) { return x ? Double.compare(a.l, b.l) : Double.compare(a.t, b.t); } });
        List<List<Box>> g = new ArrayList<List<Box>>(); List<Box> cur = new ArrayList<Box>(); double end = -1e9;
        for (Box b : s) { if (!cur.isEmpty() && (x ? b.l : b.t) - end > gap) { g.add(cur); cur = new ArrayList<Box>(); } cur.add(b); end = Math.max(end, x ? b.r : b.b); }
        g.add(cur); return g;
    }
    private static List<List<Box>> rows(List<Box> v) {
        List<Box> s = new ArrayList<Box>(v);
        Collections.sort(s, new Comparator<Box>() { public int compare(Box a, Box b) { return Double.compare(a.t + a.b, b.t + b.b); } });
        List<List<Box>> rows = new ArrayList<List<Box>>();
        for (Box b : s) { List<Box> last = rows.isEmpty() ? null : rows.get(rows.size() - 1); double y = (b.t + b.b) / 2;
            if (last != null && y < last.get(0).b && y > last.get(0).t) last.add(b); else { List<Box> n = new ArrayList<Box>(); n.add(b); rows.add(n); } }
        for (List<Box> r : rows) Collections.sort(r, new Comparator<Box>() { public int compare(Box a, Box b) { return Double.compare(a.l, b.l); } });
        return rows;
    }

    /** 소리 내어 읽을 문장 목록. 줄이 바뀌어 끊긴 문장은 이어 붙인다. */
    public static List<String> speech(Page p) {
        List<String> r = new ArrayList<String>();
        if (p.empty() && p.dropped == 0) { r.add("글자를 찾지 못했습니다. 책에서 한 뼘 정도 떨어져, 밝은 곳에서 다시 해 보세요"); return r; }
        if (p.dropped > p.lines.size()) { r.add("글자가 흐려서 믿고 읽을 수 없습니다. 조금 더 떨어져 잠깐 멈춘 채로 다시 해 보세요"); return r; }
        if (!p.cut.isEmpty()) r.add(p.cut + " 글자가 잘렸습니다. 카메라를 조금 멀리 하거나 " + p.cut + "으로 옮기면 더 잘 읽습니다");
        StringBuilder s = new StringBuilder(), all = new StringBuilder();
        for (String l : p.lines) {
            all.append(l).append('\n'); if (s.length() > 0) s.append(' '); s.append(l);
            char e = l.charAt(l.length() - 1);
            if (".?!。:”\"".indexOf(e) >= 0 || s.length() > 110 || l.length() < 9) { r.add(s.toString()); s.setLength(0); }
        }
        if (s.length() > 0) r.add(s.toString());
        if (p.dropped > 0) r.add("흐려서 읽지 못한 부분이 " + p.dropped + "곳 있습니다");
        if (MEDICINE.matcher(all).find()) r.add("약 정보는 잘못 읽었을 수 있습니다. 복용 전에 약사에게 꼭 확인하세요");
        return r;
    }
}
