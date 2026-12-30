package kr.eye4u.engine;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** 인식 결과를 시간에 따라 추적하고, 지금 말할 한 문장을 고른다. 모든 안경이 이 코드를 함께 쓴다. */
public final class Guide {
    public static final class Say {
        public final String text; public final boolean urgent;
        Say(String t, boolean u) { text = t; urgent = u; }
    }
    public static final class Result {
        public Say say;           // null이면 말할 것 없음
        public boolean tooClose;  // 정면 바로 앞에 물체 있음 → 경고음·진동
        public final List<Track> tracks = new ArrayList<Track>();
        public final List<Track> found = new ArrayList<Track>();   // 물었을 때만 쓰는 물건
    }
    public static final class Track {
        public Det box; public Labels.Info info; public double dist, angle; public boolean inPath, approaching;
        public int hits; long lastSeen, lastSaid = -1; int saidBand = 99;
        final List<double[]> hist = new ArrayList<double[]>();
        public boolean confirmed() { return hits >= 2; }
        double saidAngle;
        /** 넓은 인식이 찾은, 화면에만 잠시 보여 줄 물건 */
        public static Track still(Scene.Item i) { Track t = new Track(); t.info = i.info; t.box = i.box; t.dist = i.dist; t.angle = i.angle; t.name = i.name; return t; }
        public void rename(String n) { name = n; }
        private volatile String name; private volatile int seen, denied;
        /** 말할 이름. 모니터처럼 주변을 봐야 아는 것은 나중에 정해진다 */
        public String name() { return name == null ? info.ko : name; }
        /** 두 번째 모델의 확인 결과. 안내와 경고는 이것과 관계없이 그대로 하고, 질문에 답할 때만 쓴다 */
        public void checked(boolean agree, boolean monitor) { if (agree) seen++; else denied++; if (monitor && info.ko.equals(Labels.SCREEN)) name = Labels.MONITOR; }
        public boolean sure() { return denied < 2 || seen > denied; }
        /** 화면 표시용 윤곽(상자 기준 비율). 안내 판단에는 쓰지 않는다 */
        private volatile float[][] shape; private volatile long shapeAt; private volatile float shapeRatio;
        public void shape(float[][] s, Det on, long now) { if (s == null) return; shapeRatio = on.w() / on.h(); shapeAt = now; shape = s; }
        /** 오래됐거나 물체 모양이 크게 달라졌으면 null */
        public float[][] shape(long now) { float q = box.w() / box.h() / shapeRatio; return shape != null && now - shapeAt < 1500 && q > .65f && q < 1.55f ? shape : null; }
        public int band() { return Guide.band(dist); }
    }

    static final long LOST_MS = 700, REPEAT_MS = 5000;
    private final List<Track> tracks = new ArrayList<Track>();
    private final List<Object[]> recent = new ArrayList<Object[]>(); // {key, 시각}
    private long speakingUntil = 0; private boolean speakingUrgent = false;

    public static int band(double d) { return d < 1.2 ? 0 : d < 2.5 ? 1 : d < 4.5 ? 2 : d < 8 ? 3 : 4; }
    public static final int BOTH = 0, CLOCK = 1, SIDE = 2;
    /** 방향을 말하는 방식: 시계+좌우 / 시계만 / 좌우만 */
    public volatile int dirMode = BOTH;

    /** 카메라가 향한 쪽이 12시. 한 시간은 30도이고 오른쪽이 1시, 왼쪽이 11시. */
    public static int clock(double a) { int h = (int) Math.round(a / 30) % 12; if (h <= 0) h += 12; return h; }
    public static String direction(double a, int mode) {
        String side = a < -9 ? "왼쪽" : a > 9 ? "오른쪽" : "정면";
        if (mode == SIDE) return side;
        int h = clock(a);
        if (mode == CLOCK) return h + "시 방향";
        return h + "시 " + (h == 12 && !side.equals("정면") ? "약간 " : "") + side;
    }
    private String dir(Track t) { return direction(t.angle, dirMode); }

    public void reset() { tracks.clear(); recent.clear(); speakingUntil = 0; speakingUrgent = false; }

    /** 찾는 물건. 비어 있으면 찾지 않는다 */
    private volatile java.util.Set<String> seek = java.util.Collections.emptySet();
    /** 이것만 알린다. 비어 있으면 평소대로. 급한 경고는 항상 알린다 */
    private volatile java.util.Set<String> only = java.util.Collections.emptySet();
    private volatile long seekFrom = -1;
    public void task(java.util.Collection<String> seek, java.util.Collection<String> only) {
        this.seek = new java.util.HashSet<String>(seek); this.only = new java.util.HashSet<String>(only); seekFrom = -1;
    }

    /** 통역 중: 마주 선 상대를 장애물로 경고하지 않도록 다가오는 차만 알린다 */
    public volatile boolean conversation;

    /** 질문에 답하느라 건너뛴 안내를 다시 말할 수 있게 한다 */
    public void renew() { recent.clear(); speakingUntil = 0; speakingUrgent = false; for (Track t : tracks) t.lastSaid = -1; }

    public Result step(List<Det> dets, long now, int imgW, int imgH, double focalPx) {
        update(dets, now, imgW, imgH, focalPx);
        Result r = new Result();
        Track best = null; int bestScore = Integer.MIN_VALUE;
        for (Track t : tracks) {
            if (!t.confirmed() || t.lastSeen != now) continue;
            boolean want = seek.contains(t.info.ko);
            if (t.info.kind == Labels.FIND && !want) { r.found.add(t); continue; }
            r.tracks.add(t); if (want) seekFrom = now;
            if (conversation && !t.approaching) continue;
            if (t.band() == 0 && t.inPath && !want) r.tooClose = true;
            if (!worthSaying(t, now)) continue;
            int s = score(t) + (want ? 500 : 0);
            if (s > bestScore) { bestScore = s; best = t; }
        }
        if (best == null) {
            if (!seek.isEmpty() && !conversation) {              // 찾는 물건이 안 보이면 가끔 알려 준다
                if (seekFrom < 0) seekFrom = now;
                else if (now - seekFrom > 9000 && now >= speakingUntil) { seekFrom = now; r.say = new Say("아직 안 보입니다. 천천히 옆으로 돌려 보세요", false); speakingUntil = now + 3500; speakingUrgent = false; }
            }
            return r;
        }
        boolean urgent = isUrgent(best);
        if (now < speakingUntil && !(urgent && !speakingUrgent)) return r; // 말하는 중: 더 급한 것만 끼어든다
        r.say = new Say(sentence(best, r.tracks, now), urgent);
        speakingUntil = now + 500 + r.say.text.length() * 110L; speakingUrgent = urgent;
        return r;
    }

    private boolean isUrgent(Track t) { if (seek.contains(t.info.ko) && t.info.kind != Labels.VEHICLE) return false; return (t.band() == 0 && t.inPath) || t.approaching; }

    private static int score(Track t) {
        int s = (int) (-t.dist * 10 - Math.abs(t.angle) * 2);
        if (t.approaching) s += 1000;
        if (t.band() == 0 && t.inPath) s += 800;
        if (t.inPath) s += 200;
        if (t.info.kind == Labels.VEHICLE) s += 60;
        if (t.info.kind == Labels.PERSON) s += 30;
        return s;
    }

    private boolean worthSaying(Track t, long now) {
        int b = t.band();
        if (seek.contains(t.info.ko) && !isUrgent(t)) return t.lastSaid < 0 || now - t.lastSaid > 3000;     // 찾는 동안 계속 방향을 알려 준다
        if (!only.isEmpty() && !only.contains(t.info.ko) && !isUrgent(t)) return false;
        boolean range;
        if (t.info.kind == Labels.VEHICLE) range = b <= 3 || t.approaching;
        else if (t.info.kind == Labels.PERSON) range = b <= 2 || (b == 3 && t.inPath);
        else range = b <= 2 && t.inPath;
        if (!range) return false;
        if (t.lastSaid < 0) {
            if (isUrgent(t)) return true;
            String k = key(t);                      // 추적이 잠깐 끊겼다 이어진 물체를 또 말하지 않는다
            for (Object[] o : recent) if (o[0].equals(k) && now - (Long) o[1] < (b >= 2 ? 8000 : 3000)) return false;
            return true;
        }
        if (b < t.saidBand && now - t.lastSaid > 700) return true;                       // 더 가까워짐
        if (b <= 1 && Math.abs(t.angle - t.saidAngle) > 12 && now - t.lastSaid > 2500) return true; // 가까이서 방향 바뀜
        return b <= 1 && t.inPath && now - t.lastSaid > REPEAT_MS;                       // 정면에 계속 있음
    }
    private static String key(Track t) { return t.info.ko + direction(t.angle, SIDE) + t.band(); }

    private String sentence(Track best, List<Track> all, long now) {
        int n = 0;
        for (Track t : all) {
            if (t != best && !(t.info == best.info && dir(t).equals(dir(best)) && Math.abs(t.dist - best.dist) < 1.2)) continue;
            n++; t.lastSaid = now; t.saidBand = t.band(); t.saidAngle = t.angle;
        }
        for (Iterator<Object[]> it = recent.iterator(); it.hasNext(); ) if (now - (Long) it.next()[1] > 8000) it.remove();
        recent.add(new Object[]{key(best), now});
        String what = best.name();
        if (n > 1) what += best.info.kind == Labels.PERSON ? " " + n + "명" : " " + n + "개";
        String where = best.dist < 1.2 ? "바로 앞" : Math.round(best.dist) + "미터";
        if (best.approaching) return dir(best) + ", " + what + " 다가옴, " + where;
        return dir(best) + ", " + what + ", " + where;
    }

    private void update(List<Det> dets, long now, int imgW, int imgH, double f) {
        for (Iterator<Track> it = tracks.iterator(); it.hasNext(); ) if (now - it.next().lastSeen > LOST_MS) it.remove();
        List<Track> free = new ArrayList<Track>(tracks);
        List<Det> left = new ArrayList<Det>();
        for (Det d : dets) { Labels.Info i = Labels.of(d.cls); if (i != null && d.score >= i.minScore) left.add(d); }
        while (!free.isEmpty() && !left.isEmpty()) {   // 가장 잘 맞는 짝부터 연결
            double bs = 0.25; Track bt = null; Det bd = null;
            for (Track t : free) for (Det d : left) {
                if (!Labels.same(Labels.of(d.cls), t.info)) continue;
                double s = match(t.box, d);
                if (s > bs) { bs = s; bt = t; bd = d; }
            }
            if (bt == null) break;
            free.remove(bt); left.remove(bd); put(bt, bd, now, imgW, imgH, f);
        }
        for (Det d : left) { Track t = new Track(); t.dist = -1; tracks.add(t); put(t, d, now, imgW, imgH, f); }
    }
    private static double match(Det a, Det b) {
        double iou = a.iou(b);
        double dx = Math.abs(a.cx() - b.cx()) / Math.max(a.w(), b.w());
        double dy = Math.abs((a.y1 + a.y2) - (b.y1 + b.y2)) / 2 / Math.max(a.h(), b.h());
        double size = Math.min(a.h(), b.h()) / Math.max(a.h(), b.h());
        double near = (dx < 0.8 && dy < 0.5 && size > 0.6) ? 0.45 - 0.2 * dx : 0; // 빨리 움직여 겹치지 않을 때
        return Math.max(iou, near);
    }
    private static void put(Track t, Det d, long now, int W, int H, double f) {
        t.box = d; t.info = Labels.of(d.cls); t.hits++; t.lastSeen = now;
        double raw = Geometry.distance(d, t.info, W, H, f);
        t.dist = t.dist < 0 ? raw : t.dist * 0.45 + raw * 0.55;
        double a = Geometry.angle(d, W, f); t.angle = t.hits == 1 ? a : t.angle * 0.4 + a * 0.6;
        t.inPath = Geometry.inPath(d, t.dist, W, f);
        t.hist.add(new double[]{now, t.dist});
        while (now - t.hist.get(0)[0] > 1500) t.hist.remove(0);
        t.approaching = false;
        double[] o = t.hist.get(0); double dt = (now - o[0]) / 1000;
        // 내가 걷는 속도(약 1.2m/s)보다 분명히 빨리 줄어들 때만 '다가옴'
        if (t.info.kind == Labels.VEHICLE && t.hits >= 5 && dt >= 0.7 && t.dist < 20)
            t.approaching = (o[1] - t.dist) / dt > 2.2;
    }
}
