package kr.eye4u.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** "의자 찾아줘", "사람만 알려줘"처럼 실시간 인식이 할 일을 바꾸는 말. 인터넷 없이 이해한다. */
public final class Task {
    public final List<String> seek = new ArrayList<String>(), only = new ArrayList<String>();
    public boolean normal; public String unknown;      // unknown: 찾아 달라고 했지만 폰 안에서는 모르는 것
    private static final String[] CARS = {"자동차", "버스", "트럭", "오토바이"};

    /** 해당하는 말이 아니면 null */
    public static Task of(String heard) {
        String q = heard == null ? "" : heard.replaceAll("[\\s?.,!]", ""); Task t = new Task();
        if (has(q, "원래대로", "평소대로", "전부알려", "모두알려", "다알려", "찾기그만", "그만찾", "찾지마")) { t.normal = true; return t; }
        boolean find = has(q, "찾아", "찾고", "찾을", "찾는"), just = q.matches(".*[가-힣]만(알려|말해|안내|얘기|이야기).*");
        if (!find && !just) return null;
        String o = Answer.object(q);
        if (o == null && q.contains("차만")) o = "차";
        if (o != null && !o.equals("차") && !Labels.names().contains(o)) { if (just) return null; t.unknown = o; return t; }      // 사진으로는 알아보지만 실시간으로는 못 찾는 것
        if (o == null) { if (just) return null; t.unknown = q.replaceAll("(좀|을|를)?(찾아|찾고|찾을|찾는).*", ""); return t; }
        List<String> to = find ? t.seek : t.only;
        if (o.equals("차")) to.addAll(Arrays.asList(CARS)); else to.add(o);
        return t;
    }
    /** AI가 돌려준 이름 가운데 폰이 실제로 알아보는 것만 받는다 */
    public static List<String> known(List<String> in) { List<String> r = new ArrayList<String>(); for (String s : in) { if (s.equals("차")) r.addAll(Arrays.asList(CARS)); else if (s.equals("텔레비전") || s.equals("모니터")) r.add(Labels.SCREEN); else if (Labels.names().contains(s)) r.add(s); } return r; }
    public String speech() {
        if (normal) return "평소처럼 모두 알려 드립니다";
        if (!seek.isEmpty()) return (seek.size() > 1 ? "차를" : Answer.object2(seek.get(0))) + " 찾겠습니다. 천천히 비춰 주세요. 그만하려면 그만이라고 말씀하세요";
        return (only.size() > 1 ? "차" : only.get(0)) + "만 알려 드립니다. 바로 앞 장애물과 다가오는 차는 계속 알립니다";
    }
    private static boolean has(String q, String... k) { for (String s : k) if (q.contains(s)) return true; return false; }
}
