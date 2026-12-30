package kr.eye4u.engine;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.opencv.core.Mat;

/** 새로 나타난 "사람"을 말하기 전에 두 번째 모델로 확인한다. 한 번 확인된 사람은 계속 믿어 안내가 늦어지지 않는다. */
public final class PersonGate {
    private static final class Seen { Det box; long at, checked = -100000; boolean ok; int no; }
    private final List<Seen> seen = new ArrayList<Seen>();
    /** 시험: 진짜 사람의 최저점 0.41, 사람 없는 책상의 최고점 0.09 */
    static final float AGREE = .2f;
    public int refused;                   // 막은 횟수(시험·기록용)
    public void clear() { seen.clear(); }

    public List<Det> filter(Mat bgr, List<Det> in, long now, Outliner second) {
        if (second == null) return in;
        for (Iterator<Seen> i = seen.iterator(); i.hasNext(); ) if (now - i.next().at > 1500) i.remove();
        List<Det> out = new ArrayList<Det>(), ask = new ArrayList<Det>(); List<Seen> who = new ArrayList<Seen>(), all = new ArrayList<Seen>();
        for (Det d : in) {
            if (d.cls != 0) { out.add(d); all.add(null); continue; }
            Seen s = null; float best = .3f; for (Seen x : seen) { float v = near(x.box, d); if (v > best && !all.contains(x)) { best = v; s = x; } }
            if (s == null) { s = new Seen(); seen.add(s); }
            s.box = d; s.at = now; all.add(s);
            if (!s.ok && now - s.checked > 350) { ask.add(d); who.add(s); }
        }
        if (!ask.isEmpty()) {
            second.trace(bgr, ask);
            for (int i = 0; i < who.size(); i++) { Seen s = who.get(i); s.checked = now; if (second.person(s.box) > AGREE) s.ok = true; else if (++s.no >= 5 && s.box.score >= .6f) s.ok = true; }      // 계속 뚜렷하게 보이면 안전을 위해 알린다
        }
        int k = 0; for (Det d : in) {
            Seen s = all.get(k++); if (s == null) continue;
            if (s.ok) out.add(d); else refused++;
        }
        return out;
    }
    private static float near(Det a, Det b) { float v = a.iou(b); return v > 0 ? v : Math.abs(a.cx() - b.cx()) < .5f * Math.max(a.w(), b.w()) && Math.abs(a.y1 + a.y2 - b.y1 - b.y2) < Math.max(a.h(), b.h()) ? .31f : 0; }
}
