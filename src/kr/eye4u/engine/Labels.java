package kr.eye4u.engine;

/** COCO 번호 → 한국어 이름, 평균 실제 크기(m), 종류. 목록에 없는 물체는 안내하지 않는다. */
public final class Labels {
    public static final int PERSON = 0, VEHICLE = 1, OBJECT = 2, FIND = 3;   // FIND: 평소에는 말하지 않고, 찾아 달라거나 물었을 때만 쓴다

    public static final class Info {
        public final String ko; public final int kind; public final double h, w; public final float minScore;
        Info(String ko, int kind, double h, double w, float s) { this.ko = ko; this.kind = kind; this.h = h; this.w = w; this.minScore = s; }
    }
    /** 인식 모델은 둘을 같은 종류로 배웠다. 주변을 보고 가른다(Outliner.monitor) */
    public static final String SCREEN = "모니터나 텔레비전", MONITOR = "모니터";
    private static final Info[] T = new Info[80];
    static {
        T[0]  = new Info("사람", PERSON, 1.65, 0.50, 0.40f);
        T[1]  = new Info("자전거", VEHICLE, 1.05, 0.60, 0.45f);
        T[2]  = new Info("자동차", VEHICLE, 1.50, 1.80, 0.45f);
        T[3]  = new Info("오토바이", VEHICLE, 1.15, 0.80, 0.45f);
        T[5]  = new Info("버스", VEHICLE, 3.00, 2.50, 0.45f);
        T[7]  = new Info("트럭", VEHICLE, 2.60, 2.20, 0.45f);
        T[10] = new Info("소화전", OBJECT, 0.75, 0.35, 0.50f);
        T[13] = new Info("벤치", OBJECT, 0.85, 1.50, 0.45f);
        T[16] = new Info("개", OBJECT, 0.50, 0.50, 0.50f);
        T[28] = new Info("여행가방", OBJECT, 0.60, 0.40, 0.50f);
        T[56] = new Info("의자", OBJECT, 0.90, 0.50, 0.45f);
        T[57] = new Info("소파", OBJECT, 0.85, 1.80, 0.50f);
        T[58] = new Info("화분", OBJECT, 0.80, 0.45, 0.50f);
        T[15] = new Info("고양이", FIND, 0.30, 0.40, 0.45f);
        T[24] = new Info("배낭", FIND, 0.45, 0.30, 0.40f);
        T[25] = new Info("우산", FIND, 0.80, 0.90, 0.45f);
        T[26] = new Info("손가방", FIND, 0.30, 0.35, 0.40f);
        T[39] = new Info("병", FIND, 0.22, 0.07, 0.40f);
        T[41] = new Info("컵", FIND, 0.10, 0.08, 0.40f);
        T[45] = new Info("그릇", FIND, 0.07, 0.15, 0.45f);
        T[59] = new Info("침대", FIND, 0.60, 1.60, 0.45f);
        T[61] = new Info("변기", FIND, 0.70, 0.40, 0.45f);
        T[62] = new Info(SCREEN, FIND, 0.60, 1.00, 0.45f);
        T[63] = new Info("노트북", FIND, 0.24, 0.34, 0.45f);
        T[65] = new Info("리모컨", FIND, 0.18, 0.05, 0.40f);
        T[66] = new Info("키보드", FIND, 0.15, 0.45, 0.45f);
        T[67] = new Info("휴대폰", FIND, 0.15, 0.075, 0.55f);   // 벽걸이 기기(온도조절기·인터폰 등)를 휴대폰으로 오인하지 않게 기준을 높임
        T[71] = new Info("세면대", FIND, 0.20, 0.50, 0.45f);
        T[72] = new Info("냉장고", FIND, 1.70, 0.80, 0.45f);
        T[73] = new Info("책", FIND, 0.23, 0.16, 0.45f);
        T[74] = new Info("시계", FIND, 0.30, 0.30, 0.45f);
        T[6] = new Info("기차", FIND, 3.5, 3.0, 0.45f);
        T[9] = new Info("신호등", FIND, 0.8, 0.3, 0.45f);
        T[11] = new Info("정지 표지판", FIND, 0.6, 0.6, 0.45f);
        T[14] = new Info("새", FIND, 0.15, 0.2, 0.45f);
        T[32] = new Info("공", FIND, 0.22, 0.22, 0.45f);
        T[36] = new Info("스케이트보드", FIND, 0.15, 0.7, 0.45f);
        T[40] = new Info("유리잔", FIND, 0.18, 0.08, 0.45f);
        T[42] = new Info("포크", FIND, 0.03, 0.18, 0.45f);
        T[43] = new Info("칼", FIND, 0.03, 0.2, 0.45f);
        T[44] = new Info("숟가락", FIND, 0.03, 0.18, 0.45f);
        T[46] = new Info("바나나", FIND, 0.12, 0.18, 0.45f);
        T[47] = new Info("사과", FIND, 0.08, 0.08, 0.45f);
        T[48] = new Info("샌드위치", FIND, 0.08, 0.14, 0.45f);
        T[49] = new Info("오렌지", FIND, 0.08, 0.08, 0.45f);
        T[53] = new Info("피자", FIND, 0.05, 0.3, 0.45f);
        T[54] = new Info("도넛", FIND, 0.05, 0.09, 0.45f);
        T[55] = new Info("케이크", FIND, 0.12, 0.2, 0.45f);
        T[64] = new Info("마우스", FIND, 0.04, 0.07, 0.45f);
        T[68] = new Info("전자레인지", FIND, 0.28, 0.48, 0.45f);
        T[69] = new Info("오븐", FIND, 0.8, 0.6, 0.45f);
        T[70] = new Info("토스터", FIND, 0.2, 0.3, 0.45f);
        T[75] = new Info("꽃병", FIND, 0.25, 0.14, 0.45f);
        T[76] = new Info("가위", FIND, 0.05, 0.18, 0.45f);
        T[77] = new Info("인형", FIND, 0.3, 0.2, 0.45f);
        T[78] = new Info("드라이기", FIND, 0.2, 0.2, 0.45f);
        T[79] = new Info("칫솔", FIND, 0.03, 0.18, 0.45f);
        T[60] = new Info("탁자", OBJECT, 0.75, 1.20, 0.50f);
    }
    public static Info of(int cls) { return cls >= 0 && cls < T.length ? T[cls] : null; }
    /** 폰 안에서 실시간으로 알아볼 수 있는 이름 전부 */
    public static java.util.List<String> names() { java.util.List<String> r = new java.util.ArrayList<String>(); for (Info i : T) if (i != null) r.add(i.ko); return r; }
    /** 같은 물체로 이어 볼 수 있는가 (컵과 병을 섞지 않는다) */
    static boolean same(Info a, Info b) { return a.kind == b.kind && (a.kind != FIND || a == b); }
    private Labels() {}
}
