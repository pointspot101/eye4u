package kr.eye4u.engine;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 말로 물은 것에 답할 문장을 만든다. 정해진 질문만 이해하며, 모르는 것은 모른다고 말한다. */
public final class Answer {
    private Answer() {}
    private static final String[][] OBJ = {        // {말, 이름 또는 묶음}
        {"기차", "기차"}, {"사람", "사람"}, {"누구", "사람"}, {"누가", "사람"}, {"자전거", "자전거"}, {"오토바이", "오토바이"}, {"버스", "버스"}, {"트럭", "트럭"},
        {"자동차", "차"}, {"차량", "차"}, {"차가", "차"}, {"차는", "차"}, {"차있", "차"}, {"차와", "차"}, {"차오", "차"}, {"차몇", "차"}, {"차어디", "차"},
        {"소화전", "소화전"}, {"벤치", "벤치"}, {"강아지", "개"}, {"개가", "개"}, {"개있", "개"}, {"가방", "여행가방"}, {"의자", "의자"},
        {"소파", "소파"}, {"화분", "화분"}, {"탁자", "탁자"}, {"테이블", "탁자"}, {"책상", "탁자"}};
    private static final String[] UNKNOWN = {"문턱", "턱", "기둥", "볼라드", "횡단보도", "엘리베이터", "에스컬레이터",
        "점자블록", "구덩이", "공사", "간판"};
    private static final String[] HOURS = {"한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉", "열", "열한", "열두"};
    private static final Pattern HOUR = Pattern.compile("(1[0-2]|[1-9]|열한|열두|열|한|두|세|네|다섯|여섯|일곱|여덟|아홉)시(방향|쪽)");
    public static final String HELP = "앞에 뭐 있어, 사람 몇 시 방향이야, 지금 몇 시야, 책 읽어줘, 그림 설명해줘, 간판 번역해줘, 영어로 통역해줘, 손전등 켜줘, 처럼 말씀하세요";

    /** scene이 null이면 안내가 꺼져 있는 상태 */
    public static String to(String heard, Scene scene, long nowMs, Calendar clock, int dirMode, String lastSaid) {
        String q = heard == null ? "" : heard.replaceAll("[\\s?.,!]", "");
        if (q.isEmpty()) return "못 들었습니다. 다시 말씀해 주세요";
        if (has(q, "도움말", "사용법", "뭐라고물어", "어떻게물어")) return HELP;
        if (has(q, "다시말", "뭐라고했", "한번더")) return lastSaid == null ? "아직 안내한 내용이 없습니다" : lastSaid;

        String obj = object(q);
        String unk = null; for (String u : UNKNOWN) if (q.contains(u)) { unk = u; break; }
        Matcher m = HOUR.matcher(q); int hour = m.find() ? hour(m.group(1)) : 0;
        boolean place = has(q, "방향", "앞", "전방", "쪽", "옆", "주변", "상황");
        if (obj == null && unk == null && hour == 0 && !place) {
            if (has(q, "몇시", "시간", "시각")) return time(clock);
            if (has(q, "며칠", "몇일", "날짜", "요일")) return date(clock);
        }
        String timeToo = has(q, "지금몇시", "몇시야지금", "시간알려", "현재시각", "현재시간") && !has(q, "몇시방향", "몇시쪽") ? time(clock) + ". " : "";
        if (has(q, "뒤에", "뒤쪽", "뒤는", "등뒤")) return timeToo + "뒤쪽은 볼 수 없습니다";

        boolean judge = has(q, "건너", "안전", "가도돼", "가도되", "가도될", "지나가도");
        boolean see = judge || obj != null || unk != null || hour != 0 || place || has(q, "뭐", "무엇", "보여", "보이", "있어", "있나", "어때", "알려");
        if (!see) return "그 질문은 아직 답할 수 없습니다. " + HELP;

        if (scene == null) return timeToo + "안내가 꺼져 있어 앞을 볼 수 없습니다. 시작을 먼저 눌러 주세요";
        if (nowMs - scene.timeMs > 1500) return timeToo + "영상이 끊겨 지금은 앞을 볼 수 없습니다";
        if (scene.blind) return timeToo + "카메라가 가려졌거나 어두워서 볼 수 없습니다";
        if (judge) return "안전한지는 판단해 드릴 수 없습니다. 직접 확인해 주세요. " + list(scene.items, dirMode, "");
        if (unk != null) return timeToo + unk + (batchim(unk) ? "은" : "는") + " 아직 알아보지 못합니다. 지팡이로 확인해 주세요";

        String where = where(q); List<Scene.Item> pick = pick(q, scene);
        if (hour != 0 && pick.isEmpty() && Math.min(hour % 12, 12 - hour % 12) * 30 - 15 >= scene.halfView - 3) return timeToo + where + "은 카메라에 보이지 않는 쪽입니다";
        if (pick.isEmpty()) {
            String w = where.isEmpty() ? "" : where + "에 ";
            return timeToo + w + "알아본 " + (obj == null ? "것이" : particle(obj)) + " 없습니다. 못 본 것이 있을 수 있습니다";
        }
        return timeToo + list(pick, dirMode, where) + ("신호등".equals(obj) ? ". 신호 색은 알아보지 못합니다" : "");
    }
    private static int hourOf(String q) { Matcher m = HOUR.matcher(q); return m.find() ? hour(m.group(1)) : 0; }
    private static String where(String q) {
        int hour = hourOf(q); boolean left = q.contains("왼쪽") || q.contains("왼편"), right = q.contains("오른쪽") || q.contains("오른편");
        return hour != 0 ? hour + "시 방향" : left && !right ? "왼쪽" : right && !left ? "오른쪽" : "";
    }
    /** 질문이 가리키는 것만 고른다 */
    private static List<Scene.Item> pick(String q, Scene scene) {
        String obj = object(q), where = where(q); int hour = hourOf(q); List<Scene.Item> pick = new ArrayList<Scene.Item>();
        for (Scene.Item i : scene.items) {
            if (obj != null && !match(obj, i.info.ko)) continue;
            if (hour != 0 && Guide.clock(i.angle) != hour) continue;
            if (where.equals("왼쪽") && i.angle > -9 || where.equals("오른쪽") && i.angle < 9) continue;
            pick.add(i);
        }
        return pick;
    }
    /** 물은 물건 이름. 없으면 null */
    public static String asked(String heard) { return object(heard.replaceAll("[\\s?.,!]", "")); }
    /** 눈으로 봐야 답할 수 있고, 다시 자세히 보면 나아질 수 있는 질문인가 */
    public static boolean eyes(String heard) {
        String q = heard == null ? "" : heard.replaceAll("[\\s?.,!]", "");
        if (q.isEmpty() || has(q, "도움말", "사용법", "뭐라고물어", "어떻게물어", "다시말", "뭐라고했", "한번더", "뒤에", "뒤쪽", "뒤는", "등뒤", "건너", "안전", "가도돼", "가도되", "가도될", "지나가도")) return false;
        for (String u : UNKNOWN) if (q.contains(u)) return false;
        int h = hourOf(q); if (h != 0) return Math.min(h % 12, 12 - h % 12) <= 1;
        if (object(q) != null || has(q, "방향", "앞", "전방", "쪽", "옆", "주변", "상황")) return true;
        return !has(q, "몇시", "시간", "시각", "며칠", "몇일", "날짜", "요일") && has(q, "뭐", "무엇", "보여", "보이", "있어", "있나", "어때");
    }
    /** 지금 아는 것만으로 답할 거리가 있는가 */
    public static boolean ready(String heard, Scene s) { return s != null && !s.blind && !pick(heard.replaceAll("[\\s?.,!]", ""), s).isEmpty(); }
    /** 모니터인지 텔레비전인지, 정말 사람인지 아직 확인하지 못한 것이 섞여 있는가 */
    public static boolean vague(String heard, Scene s) { for (Scene.Item i : pick(heard.replaceAll("[\\s?.,!]", ""), s)) if (i.name.equals(Labels.SCREEN) || !i.sure && i.info.kind == Labels.PERSON) return true; return false; }
    /** 꼼꼼히 본 뒤의 답. 물은 것이 없으면 대신 보이는 것을 말한다. 아무것도 없으면 null */
    public static String looked(String heard, Scene s, Calendar clock, int dirMode) {
        String q = heard.replaceAll("[\\s?.,!]", ""), o = object(q), w = where(q);
        String first = s.hazard != null && (o == null || o.equals("계단")) ? s.hazard + ". " : "", last = s.place != null && o == null && w.isEmpty() ? ". 장소는 " + s.place + "처럼 보입니다" : "";
        if ("계단".equals(o)) return first.isEmpty() ? "계단은 보이지 않습니다. 못 봤을 수 있으니 지팡이로 확인해 주세요" : first.substring(0, first.length() - 2);
        if (!first.isEmpty()) for (int i = s.items.size() - 1; i >= 0; i--) if (s.items.get(i).info.ko.equals("계단")) s.items.remove(i);       // 앞에서 이미 말함
        if (s.items.isEmpty()) return first.isEmpty() && last.isEmpty() ? null : first + (last.isEmpty() ? "" : last.substring(2));
        if (ready(heard, s)) return first + to(heard, s, s.timeMs, clock, dirMode, null) + last;
        return first + (w.isEmpty() ? "" : w + "에 ") + (o == null ? "알아본 것은" : o + (batchim(o) ? "은" : "는")) + " 없습니다. 대신 보이는 것은, " + list(s.items, dirMode, "");
    }

    /** 말 속에 있는 물건 이름. '차'는 자동차·버스·트럭·오토바이를 모두 뜻한다 */
    static String object(String q) {
        for (String[] o : OBJ) if (q.contains(o[0])) return o[1];
        String[][] more = {{"핸드폰", "휴대폰"}, {"스마트폰", "휴대폰"}, {"티비", Labels.SCREEN}, {"TV", Labels.SCREEN}, {"텔레비전", Labels.SCREEN}, {"텔레비젼", Labels.SCREEN}, {"모니터", Labels.SCREEN}, {"백팩", "배낭"}, {"물병", "병"}, {"리모콘", "리모컨"}, {"화장실변기", "변기"}, {"계단", "계단"}, {"출입문", "문"}, {"자동문", "문"}, {"유리문", "문"}, {"현관", "문"}, {"창문", "창문"}, {"커튼", "커튼이나 블라인드"}, {"블라인드", "커튼이나 블라인드"}, {"벽이", "벽"}, {"벽은", "벽"}, {"벽있", "벽"}, {"벽에", "벽"}, {"휴지통", "쓰레기통"}, {"휴지", "화장지"}, {"전등", "조명"}, {"선반", "수납장"}, {"서랍", "수납장"}, {"옷장", "수납장"}, {"박스", "상자"}, {"유모차", "유모차"}, {"표지판", "교통 표지판"}};
        for (String[] o : more) if (q.contains(o[0])) return o[1];
        for (String n : Labels.names()) if (n.length() > 1 && q.contains(n)) return n;
        for (String n : Wide.NAMES) if (n.length() > 1 && q.contains(n) && !AMBIGUOUS.contains("," + n + ",")) return n;
        if (q.contains("컵")) return "컵";
        for (String n : new String[]{"책", "병", "문"}) if (Pattern.compile("(^|[^가-힣]|내|제|그|저)" + n + "($|[이가을를은는도만좀]|있|어디|찾|몇)").matcher(q).find()) return n;
        return null;
    }
    /** 폰 안에서 바로 답해도 되는 단순한 질문인가. 아니면 인터넷 AI에 묻는 편이 낫다 */
    public static boolean simple(String heard) {
        String q = heard.replaceAll("[\\s?.,!]", "");
        if (has(q, "건너", "안전", "가도돼", "가도되", "가도될", "지나가도", "도움말", "사용법", "다시말", "뭐라고했", "한번더", "몇일", "며칠")) return true;   // 안전 판단은 AI에 맡기지 않는다
        for (String u : UNKNOWN) if (q.contains(u)) return false;
        String o = object(q); for (String[] x : OBJ) if (x[1].equals(o)) q = q.replace(x[0].length() > 1 && x[0].startsWith("차") && !x[0].equals("차량") ? "차" : x[0], "");
        if (o != null) q = q.replace(o, "");
        q = HOUR.matcher(q).replaceAll("");
        for (String w : new String[]{"상황", "전방", "왼쪽", "오른쪽", "왼편", "오른편", "앞쪽", "앞", "뒤쪽", "뒤", "옆", "주변", "방향", "지금", "현재", "오늘", "무슨요일", "요일", "날짜", "시간", "시각", "몇시", "몇명", "몇개", "몇대", "설명", "어디", "어때", "어떤지", "어떻게", "뭐가", "뭐", "무엇이", "무엇", "보여", "보이", "있는지", "있어", "있나", "있니", "알려줘", "말해줘", "해줘", "인지", "이야", "이에요", "예요", "에요", "야", "요", "쪽", "에", "은", "는", "이", "가", "을", "를", "도", "니", "와", "오"}) q = q.replace(w, "");
        return q.length() <= 1;
    }
    /** AI에 함께 넘길 실시간 인식 결과 */
    public static String brief(Scene s, long now) { return s == null || s.blind || now - s.timeMs > 6000 ? "없음" : list(s.items, Guide.BOTH, ""); }

    /** 사람과 차는 작게 보여도 앞당겨 말한다. 그래도 바로 앞의 큰 장애물을 밀어내지는 않는다 */
    private static double weight(Scene.Item i) { return i.info.kind <= Labels.VEHICLE ? 4 : 1; }
    /** 물은 말과 이름이 같은 것을 가리키는가 */
    static boolean match(String o, String k) {
        if (o.equals(k)) return true;
        if (o.equals("차")) return isCar(k);
        if (o.equals("탁자")) return k.endsWith("탁자") || k.equals("책상") || k.equals("식탁");
        if (o.equals("의자")) return k.endsWith("의자");
        if (o.equals("여행가방")) return k.endsWith("가방") || k.equals("배낭");
        if (o.equals("컵")) return k.equals("유리잔");
        if (o.equals("신발")) return k.equals("구두") || k.equals("샌들") || k.equals("장화") || k.equals("슬리퍼");
        return o.equals("화장지") && k.equals("티슈");
    }
    private static final String ANIMAL = ",개,고양이,새,비둘기,오리,닭,거위,백조,앵무새,펭귄,물고기,금붕어,말,소,양,돼지,원숭이,곰,사슴,토끼,영양,당나귀,나비,게,새우,코끼리,기린,얼룩말,사자,낙타,돌고래,물개,야크,";
    private static final String AMBIGUOUS = ",가지,기타,영양,사자,나비,카드,";      // "가지고", "기타 등등"처럼 다른 뜻으로 자주 쓰는 말
    private static boolean isCar(String k) { return k.endsWith("트럭") || k.equals("승합차") || k.equals("소방차") || k.equals("구급차") || k.equals("자동차") || k.equals("버스") || k.equals("트럭") || k.equals("오토바이"); }

    private static String list(List<Scene.Item> in, int mode, String where) {
        if (in.isEmpty()) return "알아본 것이 없습니다. 못 본 것이 있을 수 있습니다";
        List<Scene.Item> s = new ArrayList<Scene.Item>(in);
        Collections.sort(s, new Comparator<Scene.Item>() { public int compare(Scene.Item a, Scene.Item b) {
            if (a.approaching != b.approaching) return a.approaching ? -1 : 1;
            if (a.sure != b.sure) return a.sure ? -1 : 1;                       // 확실한 것부터
            if (a.area > 0 && b.area > 0) return Double.compare(b.area * weight(b), a.area * weight(a));      // 사진으로 본 것은 크게 보이는 순서
            boolean x = a.info.kind == Labels.FIND, y = b.info.kind == Labels.FIND; if (x != y) return x ? 1 : -1;
            if (x && a.info != b.info) { int k = Double.compare(b.info.h * b.info.w, a.info.h * a.info.w); if (k != 0) return k; }      // 작은 물건끼리는 큰 것부터. 모니터가 컵에 밀리지 않게
            return Double.compare(a.dist, b.dist); } });
        StringBuilder o = new StringBuilder(); boolean[] used = new boolean[s.size()]; int groups = 0; java.util.Set<String> rest = new java.util.LinkedHashSet<String>();
        for (int i = 0; i < s.size(); i++) {
            if (used[i]) continue;
            Scene.Item a = s.get(i); String d = Guide.direction(a.angle, mode); int n = 0;
            for (int j = i; j < s.size(); j++) {
                Scene.Item b = s.get(j);
                if (used[j] || !b.info.ko.equals(a.info.ko) || b.sure != a.sure || !b.name.equals(a.name) || b.approaching != a.approaching || Math.abs(b.dist - a.dist) >= 1.2 || Double.isNaN(a.dist) != Double.isNaN(b.dist) || !Guide.direction(b.angle, mode).equals(d)) continue;
                used[j] = true; n++;
            }
            if (groups == 5) { if (rest.size() < 6) rest.add(a.name + (a.sure ? "" : " 같은 것")); continue; }      // 나머지는 이름만
            if (groups++ > 0) o.append(". ");
            o.append(d).append(", ").append(a.name).append(a.sure ? "" : " 같은 것");
            if (n > 1) o.append(' ').append(n).append(a.info.kind == Labels.PERSON ? "명" : a.info.kind == Labels.VEHICLE ? "대" : ANIMAL.contains("," + a.info.ko + ",") ? "마리" : "개");
            if (a.approaching) o.append(" 다가옴");
            if (!Double.isNaN(a.dist)) o.append(", ").append(a.dist < 1.2 ? "바로 앞" : Math.round(a.dist) + "미터");
        }
        if (!rest.isEmpty()) { o.append(". 그 밖에 "); int k = 0; for (String x : rest) o.append(k++ == 0 ? "" : ", ").append(x); }
        return o.toString();
    }

    private static int hour(String s) {
        for (int i = 0; i < HOURS.length; i++) if (HOURS[i].equals(s)) return i + 1;
        return Integer.parseInt(s);
    }
    /** 을/를 */
    public static String object2(String w) { return w + (batchim(w) ? "을" : "를"); }
    private static String particle(String w) { return w + (batchim(w) ? "이" : "가"); }
    static boolean batchim(String w) { char c = w.charAt(w.length() - 1); return c >= 0xAC00 && c <= 0xD7A3 && (c - 0xAC00) % 28 != 0; }
    private static boolean has(String q, String... k) { for (String s : k) if (q.contains(s)) return true; return false; }
    static String time(Calendar c) {
        int h = c.get(Calendar.HOUR_OF_DAY), m = c.get(Calendar.MINUTE);
        return "지금은 " + (h < 12 ? "오전 " : "오후 ") + (h % 12 == 0 ? 12 : h % 12) + "시" + (m == 0 ? "" : " " + m + "분") + "입니다";
    }
    static String date(Calendar c) {
        return "오늘은 " + (c.get(Calendar.MONTH) + 1) + "월 " + c.get(Calendar.DAY_OF_MONTH) + "일 " + "일월화수목금토".charAt(c.get(Calendar.DAY_OF_WEEK) - 1) + "요일입니다";
    }
}
