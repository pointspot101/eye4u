package kr.eye4u.engine;

import java.util.ArrayList;
import java.util.List;

/** 어느 순간 앞에 보이는 것들. 만든 뒤 바뀌지 않아 다른 스레드에서 읽어도 안전하다. */
public final class Scene {
    public static final class Item {
        public final Labels.Info info; public final double dist, angle; public final boolean approaching, sure; public final String name; public final double area; public Det box;   // dist는 모르면 NaN, area는 화면에서 차지하는 비율(모르면 0)
        public Item(Labels.Info i, double d, double a, boolean ap) { this(i, d, a, ap, true); }
        public Item(Labels.Info i, double d, double a, boolean ap, boolean s) { this(i, d, a, ap, s, i.ko); }
        public Item(Labels.Info i, double d, double a, boolean ap, boolean s, String n) { this(i, d, a, ap, s, n, 0); }
        public Item(Labels.Info i, double d, double a, boolean ap, boolean s, String n, double area) { this.area = area; info = i; dist = n.equals(Labels.MONITOR) ? d * .6 : d; angle = a; approaching = ap; sure = s; name = n; }      // 모니터는 텔레비전보다 작다
    }
    public final List<Item> items = new ArrayList<Item>();
    /** 가장 먼저 알릴 위험(계단)과 장소. 없으면 null */
    public String hazard, place;
    public final long timeMs; public final boolean blind;
    public final double halfView;   // 카메라가 좌우로 볼 수 있는 각도
    public Scene(long timeMs, boolean blind, double halfView) { this.timeMs = timeMs; this.blind = blind; this.halfView = halfView; }
    public static Scene of(List<Guide.Track> t, long timeMs, boolean blind, int imgW, double focalPx) {
        Scene s = new Scene(timeMs, blind, Math.toDegrees(Math.atan(imgW / 2.0 / focalPx)));
        for (Guide.Track x : t) s.items.add(new Item(x.info, x.dist, x.angle, x.approaching, x.sure(), x.name()));
        return s;
    }
    /** 질문을 받고 꼼꼼히 본 사진 한 장 */
    public static Scene of(List<Det> found, boolean[] agree, boolean[] monitor, int W, int H, double focalPx, long timeMs) {
        Scene s = new Scene(timeMs, false, Math.toDegrees(Math.atan(W / 2.0 / focalPx)));
        for (int k = 0; k < found.size(); k++) { Det d = found.get(k); Labels.Info i = Labels.of(d.cls); s.items.add(new Item(i, Geometry.distance(d, i, W, H, focalPx), Geometry.angle(d, W, focalPx), false, d.score >= i.minScore && (agree == null || agree[k] || i.kind != Labels.PERSON), monitor != null && monitor[k] ? Labels.MONITOR : i.ko)); }
        return s;
    }
    public static Scene of(List<Det> found, int W, int H, double focalPx, long timeMs) { return of(found, null, null, W, H, focalPx, timeMs); }
    /** 꼼꼼히 찾고, 두 번째 모델로 사람인지와 모니터인지를 확인한다 */
    public static Scene look(Detector d, Outliner o, org.opencv.core.Mat m, double focalPx, long timeMs) {
        List<Det> f = d.careful(m); if (o == null || f.isEmpty()) return of(f, m.cols(), m.rows(), focalPx, timeMs);
        List<float[][]> s = o.trace(m, f); boolean[] agree = new boolean[f.size()]; for (int i = 0; i < agree.length; i++) agree[i] = s.get(i) != null;
        return of(f, agree, o.monitor, m.cols(), m.rows(), focalPx, timeMs);
    }
    /** 인식은 영상마다 깜빡이므로 직전 1.5초 동안 본 것을 함께 돌려준다. 질문에 답할 때만 쓰고 경고에는 쓰지 않는다 */
    public static final class Memory {
        private final java.util.ArrayDeque<Scene> past = new java.util.ArrayDeque<Scene>();
        public synchronized Scene add(Scene now) {
            past.addFirst(now); while (now.timeMs - past.getLast().timeMs > 1500) past.removeLast();
            Scene r = new Scene(now.timeMs, now.blind, now.halfView);
            for (Scene s : past) for (Item i : s.items) {
                boolean known = false; for (Item o : r.items) if (o.info == i.info && Math.abs(o.angle - i.angle) < 14) { known = true; break; }
                if (!known || s == now) r.items.add(i);
            }
            return r;
        }
        public synchronized void clear() { past.clear(); }
    }
    public void add(List<Guide.Track> t) { for (Guide.Track x : t) items.add(new Item(x.info, x.dist, x.angle, x.approaching, x.sure(), x.name())); }
}
