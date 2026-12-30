package kr.eye4u.engine;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 기록 파일(CSV)의 형식. 엑셀에서 바로 열린다. */
public final class LogFormat {
    private LogFormat() {}
    public static final String SEEN = "시각,객체,수량,번호,시계 방향,좌우,거리(m·어림값),화면 가로(%),화면 세로(%),확신도(%),상태,위도,경도,GPS 오차(m)\r\n";
    public static final String USED = "시각,구분,내용\r\n";

    public static String time(long ms) { return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(ms)); }
    public static String day(long ms) { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(ms)); }

    /** 한 순간에 보인 물체를 한 줄에 하나씩. where는 {위도, 경도, 오차} 또는 null */
    public static String seen(long ms, List<Guide.Track> in, int W, int H, double[] where) {
        List<Guide.Track> t = new ArrayList<Guide.Track>(in);
        Collections.sort(t, new Comparator<Guide.Track>() { public int compare(Guide.Track a, Guide.Track b) { int c = a.info.ko.compareTo(b.info.ko); return c != 0 ? c : Double.compare(a.dist, b.dist); } });
        Map<String, Integer> n = new HashMap<String, Integer>(), k = new HashMap<String, Integer>();
        for (Guide.Track x : t) n.put(x.info.ko, (n.containsKey(x.info.ko) ? n.get(x.info.ko) : 0) + 1);
        StringBuilder o = new StringBuilder(); String at = time(ms);
        String gps = where == null ? ",," : String.format(Locale.US, "%.6f,%.6f,%.0f", where[0], where[1], where[2]);
        for (Guide.Track x : t) {
            int i = (k.containsKey(x.info.ko) ? k.get(x.info.ko) : 0) + 1; k.put(x.info.ko, i);
            String state = x.approaching ? "다가옴" : x.inPath && x.dist < 1.2 ? "바로 앞" : x.inPath ? "가는 방향" : "옆쪽";
            o.append(at).append(',').append(x.info.ko).append(',').append(n.get(x.info.ko)).append(',').append(i).append(',')
             .append(Guide.clock(x.angle)).append("시,").append(Guide.direction(x.angle, Guide.SIDE)).append(',')
             .append(String.format(Locale.US, "%.1f,%.0f,%.0f,%.0f", x.dist, 100 * x.box.cx() / W, 50 * (x.box.y1 + x.box.y2) / H, 100 * x.box.score))
             .append(',').append(state).append(',').append(gps).append("\r\n");
        }
        return o.toString();
    }
    public static String used(long ms, String kind, String text) { return time(ms) + "," + cell(kind) + "," + cell(text) + "\r\n"; }

    /** 쉼표·줄바꿈을 안전하게 담고, 엑셀이 수식으로 실행하지 않게 한다 */
    static String cell(String s) {
        s = s == null ? "" : s.replaceAll("[\\r\\n]+", " ").trim();
        if (!s.isEmpty() && "=+-@\t".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return s.indexOf(',') >= 0 || s.indexOf('"') >= 0 ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }
}
