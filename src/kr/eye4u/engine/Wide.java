package kr.eye4u.engine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.opencv.core.*;
import org.opencv.dnn.Dnn;
import org.opencv.dnn.Net;
import org.opencv.imgproc.Imgproc;

/** 질문을 받았을 때 한 번 돌리는 넓은 인식(D-FINE-S, Objects365 365종, Apache-2.0). 느려서 실시간 안내에는 쓰지 않는다. */
public final class Wide {
    /** 이름[:높이m:너비m[:종류]]. 순서는 Objects365 번호 1~365. 크기가 없으면 거리를 말하지 않는다. W: 몸에 걸친 것(물을 때만 말함) */
    private static final String T =
        "사람:1.65:.5:P,신발,의자:.9:.5:O,신발,모자:::W,자동차:1.5:1.8:V,조명,안경:::W,병:.22:.07,책상:.75:1.2:O,컵:.1:.08,가로등:::O,수납장:::O,손가방:.3:.35,팔찌:::W,접시:.03:.22,액자,헬멧,책:.23:.16,장갑:::W,상자:::O,"
      + "배:::V,구두,꽃,벤치:.85:1.5:O,화분:.8:.45:O,그릇:.07:.15,깃발,베개:.4:.6,장화,꽃병:.25:.14,마이크,목걸이:::W,반지:::W,자동차:1.7:1.9:V,유리잔:.18:.08,허리띠:::W,모니터나 텔레비전:.6:1,배낭:.45:.3,우산:.8:.9,신호등:.8:.3:O,스피커,손목시계:::W,"
      + "넥타이:::W,쓰레기통:::O,슬리퍼,자전거:1.05:.6:V,스툴 의자:.5:.4:O,통이나 양동이:::O,승합차:2:1.9:V,소파:.85:1.8:O,샌들,바구니,북,펜,버스:3:2.5:V,새,구두,오토바이:1.15:.8:V,기타,카펫,휴대폰:.15:.075,빵,카메라,캔이나 통조림,트럭:2.6:2.2:V,"
      + "교통콘:.7:.35:O,심벌즈,구명 튜브,수건,인형:.3:.2,양초,돛단배:::V,노트북:.24:.34,차양막:::O,침대:.6:1.6:O,수도꼭지,텐트:::O,말:1.6:1:O,거울,콘센트,세면대:.2:.5,사과:.08:.08,에어컨,칼:.03:.2,하키채,노,픽업트럭:1.8:1.9:V,"
      + "포크:.03:.18,교통 표지판:.6:.6:O,풍선,삼각대,개:.5:.5:O,숟가락:.03:.18,시계:.3:.3,냄비,소:1.4:1:O,케이크:.12:.2,식탁:.75:1.2:O,양:::O,옷걸이,칠판,냅킨,물고기,귤이나 오렌지:.08:.08,세면용품,키보드:.15:.45,토마토,등불,"
      + "중장비 차량:::V,선풍기,채소,바나나:.12:.18,야구 글러브,비행기:::V,마우스:.04:.07,기차:3.5:3:V,호박,축구공:.22:.22,스키,여행가방:.6:.4:O,침대 옆 탁자:::O,찻주전자,전화기,손수레:::O,헤드폰:::W,자동차:1.3:1.8:V,정지 표지판:.6:.6:O,디저트,"
      + "킥보드:1.1:.5:V,유모차:1:.5:O,크레인:::V,리모컨:.18:.05,냉장고:1.7:.8:O,오븐:.8:.6,레몬,오리,야구 방망이,감시 카메라,고양이:.3:.4,주전자,브로콜리,피아노:::O,피자,코끼리:::O,스케이트보드:.15:.7,서핑보드,총 모양 물건,스케이트화,가스레인지,"
      + "도넛,나비넥타이:::W,당근,변기:.7:.4:O,연,딸기,공,삽,고추,컴퓨터 본체:.45:.2:O,화장지,세제,젓가락,전자레인지:.28:.48,비둘기,야구공,도마,낮은 탁자:.45:1:O,보조 탁자:::O,가위:.05:.18,"
      + "마커펜,파이,사다리:::O,스노보드,쿠키,라디에이터:::O,소화전:.75:.35:O,농구공:.24:.24,얼룩말:::O,포도,기린:::O,감자,소시지,세발자전거:::V,바이올린,달걀,"
      + "소화기:.5:.18:O,사탕,소방차:3:2.5:V,당구공,어댑터,욕조:::O,휠체어:.95:.65:V,골프채,서류가방,오이,담배,붓,"
      + "배 과일,대형 트럭:3.2:2.5:V,햄버거,환풍기,멀티탭,집게,테니스 라켓,서류철,미식축구공,이어폰:::W,마스크:::W,전기 주전자,"
      + "테니스공,큰 배:::V,그네:::O,커피 머신,미끄럼틀:::O,마차:::V,양파,콩,프로젝터,원반,세탁기:.85:.6:O,닭,"
      + "프린터,수박,색소폰,티슈,칫솔,아이스크림,열기구,첼로,감자튀김,저울,트로피,양배추,핫도그,"
      + "믹서기,복숭아,밥,지갑,배구공,사슴:::O,거위,테이프,태블릿:.24:.17,화장품,트럼펫,파인애플,골프공,구급차:2.5:2:V,주차 요금기:::O,"
      + "망고,열쇠,허들:::O,낚싯대,메달:::W,플루트,솔,펭귄,확성기,옥수수,상추,마늘,백조,헬리콥터:::V,대파,"
      + "샌드위치,견과류,속도 제한 표지판:.6:.6:O,인덕션,빗자루,트롬본,자두,인력거:::V,금붕어,키위,공유기,카드,토스터,"
      + "새우,초밥,치즈,메모지,체리,펜치,시디,파스타,망치,당구채,아보카도,멜론,보온병이나 플라스크,버섯,드라이버,비누,리코더,"
      + "곰:::O,가지,칠판지우개,코코넛,자,돼지:::O,샤워기,지구본,감자칩,스테이크,횡단보도 표지판:.6:.6:O,스테이플러,낙타:::O,"
      + "경주용 차:::V,석류,식기세척기:::O,게,전동 보드,미트볼,밥솥,튜바,계산기,파파야,영양:::O,앵무새,물개,"
      + "나비,아령,당나귀:::O,사자:::O,소변기:::O,돌고래,전동 드릴,헤어드라이기,에그타르트,해파리,러닝머신:::O,라이터,자몽,"
      + "게임판,대걸레,무,찐빵,과녁,바게트,춘권,원숭이,토끼,필통,야크:::O,적양배추,쌍안경,아스파라거스,역기,"
      + "가리비,국수,빗,만두,굴,탁구채,화장 붓,전기톱,지우개,바닷가재,두리안,오크라,립스틱,손거울,컬링 스톤,탁구공";
    static final Labels.Info[] INFO; private static final boolean[] WORN;
    private static final Map<String, Labels.Info> BY = new HashMap<String, Labels.Info>();
    static {
        String[] a = T.split(","); INFO = new Labels.Info[a.length + 1]; WORN = new boolean[a.length + 1];
        for (int i = 0; i < a.length; i++) {
            String[] p = a[i].split(":"); char k = p.length > 3 ? p[3].charAt(0) : 'F'; WORN[i + 1] = k == 'W';
            INFO[i + 1] = new Labels.Info(p[0], k == 'P' ? Labels.PERSON : k == 'V' ? Labels.VEHICLE : k == 'O' ? Labels.OBJECT : Labels.FIND, num(p, 1), num(p, 2), .5f);
            if (!BY.containsKey(p[0])) BY.put(p[0], INFO[i + 1]);
        }
    }
    private static double num(String[] p, int i) { return p.length > i && !p[i].isEmpty() ? Double.parseDouble(p[i]) : 0; }
    public static final float SURE = .5f, FAINT = .38f;
    /** 알아보는 이름. 긴 것이 먼저 */
    public static final List<String> NAMES = new ArrayList<String>(BY.keySet());
    static { Collections.sort(NAMES, new Comparator<String>() { public int compare(String a, String b) { return a.length() != b.length() ? b.length() - a.length() : a.compareTo(b); } }); }

    private final Net net;
    public Wide(byte[] onnx) {
        MatOfByte m = new MatOfByte(onnx); net = Dnn.readNetFromONNX(m); m.release();
        net.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV); net.setPreferableTarget(Dnn.DNN_TARGET_CPU);
    }

    /** 사진 한 장을 보고 장면을 만든다. o가 있으면 사람과 모니터를 한 번 더 확인한다. asked는 물은 물건 이름(없으면 null) */
    public Scene look(Mat bgr, Outliner o, double focalPx, long timeMs, String asked) {
        Mat s = new Mat(); Imgproc.resize(bgr, s, new Size(640, 640), 0, 0, Imgproc.INTER_AREA);
        Mat blob = Dnn.blobFromImage(s, 1 / 255.0, new Size(640, 640), new Scalar(0), true, false); net.setInput(blob);
        List<String> names = new ArrayList<String>(); names.add("logits"); names.add("boxes"); names.add("place"); List<Mat> out = new ArrayList<Mat>(); net.forward(out, names);
        Mat l = out.get(0).reshape(1, 1), b = out.get(1).reshape(1, 1); int C = 366, Q = (int) (l.total() / C); float[] z = new float[Q * C], x = new float[Q * 4]; l.get(0, 0, z); b.get(0, 0, x); Mat pm = out.get(2).reshape(1, 1); float[] place = new float[(int) pm.total()]; pm.get(0, 0, place); pm.release();
        l.release(); b.release(); s.release(); blob.release(); for (Mat q : out) q.release();
        int W = bgr.cols(), H = bgr.rows(); List<Det> all = new ArrayList<Det>(), keys = new ArrayList<Det>();
        for (int i = 0; i < Q; i++) {
            int c = 0; float top = -99; for (int k = 1; k < C; k++) if (z[i * C + k] > top) { top = z[i * C + k]; c = k; }
            float p = (float) (1 / (1 + Math.exp(-top))); boolean input = c == KEYBOARD || c == MOUSE || c == LAPTOP; boolean want = asked != null && Answer.match(asked, INFO[c].ko); if (p < (input || want ? .25f : FAINT)) continue;      // 콕 집어 물은 것은 희미해도 "같은 것"이라고 알린다
            Det d = new Det(c, p, Math.max(0, x[4 * i] - x[4 * i + 2] / 2) * W, Math.max(0, x[4 * i + 1] - x[4 * i + 3] / 2) * H, Math.min(1, x[4 * i] + x[4 * i + 2] / 2) * W, Math.min(1, x[4 * i + 1] + x[4 * i + 3] / 2) * H);
            if (d.w() < 2 || d.h() < 2) continue; if (input) keys.add(d); if (p >= FAINT || want) all.add(d);
        }
        Collections.sort(all, new Comparator<Det>() { public int compare(Det a, Det c) { return Float.compare(c.score, a.score); } });
        List<Det> keep = new ArrayList<Det>();
        for (Det d : all) {
            boolean ok = !WORN[d.cls] || asked != null && Answer.match(asked, INFO[d.cls].ko);
            for (Det k : keep) {
                boolean same = INFO[k.cls].ko.equals(INFO[d.cls].ko) || INFO[k.cls].kind == Labels.VEHICLE && INFO[d.cls].kind == Labels.VEHICLE;
                if (same && over(d, k) > .6f || k.iou(d) > .6f) { ok = false; break; }
            }
            if (ok) keep.add(d);
        }
        // 신고 있는 신발은 사람의 일부로 본다
        for (int i = keep.size() - 1; i >= 0; i--) { String n = INFO[keep.get(i).cls].ko; if (n.equals(asked) || !(n.equals("신발") || n.equals("구두") || n.equals("샌들") || n.equals("장화") || n.equals("슬리퍼"))) continue; for (Det p : keep) if (p.cls == 1 && over(keep.get(i), p) > .5f) { keep.remove(i); break; } }

        boolean[] agree = null, monitor = new boolean[keep.size()];
        if (o != null) {      // 두 번째 모델(COCO 번호)로 사람과 화면만 확인한다
            List<Det> ask = new ArrayList<Det>(); List<Integer> who = new ArrayList<Integer>(); agree = new boolean[keep.size()];
            for (int i = 0; i < agree.length; i++) { Det d = keep.get(i); agree[i] = true; if (d.cls == 1 || d.cls == SCREEN) { ask.add(new Det(d.cls == 1 ? 0 : 62, d.score, d.x1, d.y1, d.x2, d.y2)); who.add(i); } }
            if (!ask.isEmpty()) { List<float[][]> t = o.trace(bgr, ask); for (int j = 0; j < who.size(); j++) { int i = who.get(j); if (keep.get(i).cls == 1) agree[i] = o.person(ask.get(j)) > PersonGate.AGREE; monitor[i] = o.monitor[j]; } }
        }
        Scene r = new Scene(timeMs, false, Math.toDegrees(Math.atan(W / 2.0 / focalPx)));
        for (int i = 0; i < keep.size(); i++) {
            Det d = keep.get(i); Labels.Info n = INFO[d.cls]; String ko = n.ko;
            if (d.cls == SCREEN) { boolean m = monitor[i]; for (Det k : keys) if (k.cx() > d.x1 - d.w() * .6 && k.cx() < d.x2 + d.w() * .6 && (k.y1 + k.y2) / 2 > d.y1 + d.h() * .7 && (k.y1 + k.y2) / 2 < d.y2 + d.h() * 1.2) m = true; if (m) ko = Labels.MONITOR; }
            double dist = n.h > 0 ? Geometry.distance(d, n, W, H, focalPx) : Double.NaN;
            Scene.Item it = new Scene.Item(n, dist, Geometry.angle(d, W, focalPx), false, d.score >= SURE && (agree == null || agree[i]), ko, d.w() * d.h() / (W * (double) H)); it.box = d; r.items.add(it);
        }
        places(place, r, W, H, focalPx);
        return r;
    }
    // ---------- 벽·문·계단처럼 물건이 아닌 것: 직접 학습시킨 작은 모델(train_place.py) ----------
    private static final int GRID = 80, PK = 17;
    /** 마지막 look에서 문·계단이 차지한 비율과 위치. Names의 판단과 합쳐서 말한다 */
    public double doorArea, stairArea; public Det doorBox, stairBox;
    private void places(float[] z, Scene r, int W, int H, double f) {
        int n = GRID * GRID; byte[] c = new byte[n]; int[] cnt = new int[PK];
        for (int i = 0; i < n; i++) { int b = 0; for (int k = 1; k < PK; k++) if (z[k * n + i] > z[b * n + i]) b = k; c[i] = (byte) b; cnt[b]++; }
        double[] a = new double[1]; doorBox = blob(c, 4, W, H, a); doorArea = a[0]; stairBox = blob(c, 5, W, H, a); stairArea = a[0];
        add(r, "벽", blob(c, 0, W, H, a), a[0], .30, .25, W, f); add(r, "창문", blob(c, 3, W, H, a), a[0], .08, 1, W, f); add(r, "커튼이나 블라인드", blob(c, 9, W, H, a), a[0], .06, 1, W, f);
    }
    private static void add(Scene r, String ko, Det d, double area, double min, double weight, int W, double f) {
        if (d == null || area < min) return;
        Scene.Item i = new Scene.Item(new Labels.Info(ko, Labels.OBJECT, 0, 0, .5f), Double.NaN, Geometry.angle(d, W, f), false, true, ko, area * weight); i.box = d; r.items.add(i);
    }
    /** 가장 큰 덩어리의 상자. a[0]에 화면에서 차지하는 비율 */
    private static Det blob(byte[] c, int k, int W, int H, double[] a) {
        Mat m = new Mat(GRID, GRID, CvType.CV_8U), l = new Mat(), s = new Mat(), q = new Mat(); byte[] v = new byte[c.length]; for (int i = 0; i < v.length; i++) v[i] = (byte) (c[i] == k ? 255 : 0); m.put(0, 0, v);
        int n = Imgproc.connectedComponentsWithStats(m, l, s, q), b = 0, t = 0; int[] x = new int[5]; Det d = null;
        for (int i = 1; i < n; i++) { s.get(i, 0, x); if (x[4] > t) { t = x[4]; b = i; } }
        if (b > 0) { s.get(b, 0, x); float sx = W / (float) GRID, sy = H / (float) GRID; d = new Det(0, 1, x[0] * sx, x[1] * sy, (x[0] + x[2]) * sx, (x[1] + x[3]) * sy); }
        m.release(); l.release(); s.release(); q.release(); a[0] = t / (double) c.length; return d;
    }

    // ---------- 더 자세한 이름 ----------
    private static final String LIVING = ",개,고양이,새,비둘기,오리,닭,거위,백조,앵무새,펭귄,물고기,금붕어,꽃,화분,말,소,양,돼지,원숭이,곰,사슴,토끼,영양,당나귀,나비,게,새우,채소,버섯,빵,디저트,";
    private static String root(String n) {
        if (n.equals("화분") || n.equals("꽃")) return "식물"; if (n.equals("금붕어")) return "물고기"; if (n.equals("디저트")) return "먹을거리";
        return "비둘기,오리,닭,거위,백조,앵무새,펭귄".contains(n) && n.length() > 0 && !n.equals("새") ? "새" : "말,소,양,돼지,원숭이,곰,사슴,토끼,영양,당나귀".contains(n) ? "포유동물" : n;
    }
    /** 생물과 음식은 종류까지, 사진 전체로는 계단·문·장소를 판단해 장면에 덧붙인다 */
    public void detail(Mat bgr, Scene s, Names names, double focalPx) {
        int W = bgr.cols(), H = bgr.rows(), left = 4; float[] all = names.look(bgr);
        List<Scene.Item> it = new ArrayList<Scene.Item>(s.items); Collections.sort(it, new Comparator<Scene.Item>() { public int compare(Scene.Item a, Scene.Item b) { return Double.compare(b.area, a.area); } });
        boolean alive = false;
        for (Scene.Item i : it) {
            if (i.box == null || !LIVING.contains("," + i.info.ko + ",")) continue; if (i.sure) alive = true; if (left-- <= 0) break;
            Det d = i.box; int m = (int) (Math.max(d.w(), d.h()) * .08), x = Math.max(0, (int) d.x1 - m), y = Math.max(0, (int) d.y1 - m), x2 = Math.min(W, (int) d.x2 + m), y2 = Math.min(H, (int) d.y2 + m); if (x2 - x < 24 || y2 - y < 24) continue;
            Mat c = bgr.submat(y, y2, x, x2); float[] p = names.look(c); c.release(); String root = root(i.info.ko), n = names.finer(p, root);
            if (n == null || n.equals(i.info.ko)) { if (!i.sure && names.p(p, root) > .5f) { alive = true; replace(s, i, i.info.ko, true); } continue; }
            alive = true;
            replace(s, i, n.endsWith(i.info.ko) ? n : i.info.kind == Labels.OBJECT && root.equals("포유동물") && !i.sure ? n : n + " 같은 " + i.info.ko, true);
        }
        if (!alive) for (String root : new String[]{"동물", "식물", "먹을거리"}) {       // 위치는 못 찾았어도 사진 가득 보이는 생물이나 음식
            float p = names.p(all, root); if (p < .5f) continue; String n = names.finer(all, root); if (n == null) continue;
            for (int i = s.items.size() - 1; i >= 0; i--) if (LIVING.contains("," + s.items.get(i).info.ko + ",")) s.items.remove(i);      // 확실하지 않던 다른 생물 이름은 버린다
            Scene.Item i = new Scene.Item(new Labels.Info(n, Labels.OBJECT, 0, 0, .5f), Double.NaN, 0, false, false, n, .3); s.items.add(i); break;
        }
        float st = names.p(all, "계단"); boolean see = st > .03f || st > .01f && stairArea > .03;
        if (see) { boolean where = stairBox != null && stairArea > .02; s.hazard = (where ? Guide.direction(Geometry.angle(stairBox, W, focalPx), Guide.BOTH) + ", " : "") + (st > .08f ? "계단" : "계단 같은 것") + "이 있습니다. 올라가는지 내려가는지는 알 수 없습니다"; Scene.Item i = new Scene.Item(new Labels.Info("계단", Labels.OBJECT, 0, 0, .5f), Double.NaN, where ? Geometry.angle(stairBox, W, focalPx) : 0, false, st > .08f, "계단", 0); s.items.add(i); }
        if (doorBox != null && door(doorArea, names.p(all, "문"))) {
            Det d = doorBox; int x = Math.max(0, (int) d.x1), y = Math.max(0, (int) d.y1); Mat c = bgr.submat(y, Math.min(H, (int) d.y2), x, Math.min(W, (int) d.x2)); String n = d.w() > 40 && d.h() > 40 ? names.finer(names.look(c), "문") : null; c.release();
            Labels.Info info = new Labels.Info("문", Labels.OBJECT, 2.0, .85, .5f); boolean full = d.y1 > H * .02 && d.y2 < H * .98;
            Scene.Item i = new Scene.Item(info, full ? Geometry.distance(d, info, W, H, focalPx) : Double.NaN, Geometry.angle(d, W, focalPx), false, doorArea > .10 && names.p(all, "문") > .01f, n == null ? "문" : n, doorArea); i.box = d; s.items.add(i);
        }
        s.place = names.best(all, Names.PLACES, .12f);
    }
    /** 두 모델을 합친 문 판단. 수치는 학습에 쓰지 않은 사진 150장으로 정했다 */
    public static boolean door(double area, float p) { return area > .10 || area > .02 && p > .01f; }
    private static void replace(Scene s, Scene.Item i, String name, boolean sure) { Scene.Item n = new Scene.Item(i.info, i.dist, i.angle, i.approaching, sure, name, i.area); n.box = i.box; s.items.set(s.items.indexOf(i), n); }

    private static final int SCREEN = 38, LAPTOP = 74, KEYBOARD = 107, MOUSE = 116;
    private static float over(Det a, Det b) { float w = Math.min(a.x2, b.x2) - Math.max(a.x1, b.x1), h = Math.min(a.y2, b.y2) - Math.max(a.y1, b.y1); return w > 0 && h > 0 ? w * h / Math.min(a.w() * a.h(), b.w() * b.h()) : 0; }
}
