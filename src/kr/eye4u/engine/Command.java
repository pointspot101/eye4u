package kr.eye4u.engine;

/** 말한 내용이 어떤 명령인지 가른다. */
public final class Command {
    public static final int ASK = 0, READ = 1, DESCRIBE = 2, CONTINUE = 3, STOP = 4, INTERPRET = 5, FREE = 6, FIRE = 7, HELP = 8, LIGHT_ON = 9, LIGHT_OFF = 10, SEE = 11, SCREEN_ON = 12, SCREEN_OFF = 13;
    private Command() {}
    public static int of(String heard) {
        String q = heard == null ? "" : heard.replaceAll("[\\s?.,!]", "").replace("책상", "").replace("그만큼", "");
        if (has(q, "불이야", "불났", "불이났", "불났어", "화재", "연기가", "연기나", "불에타", "타는냄새")) return FIRE;
        if (has(q, "119", "일일구", "살려", "구해줘", "구조요청", "응급", "긴급", "쓰러졌")) return HELP;
        if (has(q, "손전등", "후레쉬", "플래시", "후래시", "불켜", "불꺼", "불좀켜", "불좀꺼")) return has(q, "꺼", "끄") ? LIGHT_OFF : LIGHT_ON;
        if (has(q, "음성모드", "화면꺼줘", "화면을꺼줘", "화면꺼", "화면을꺼", "화면끄", "화면을끄") && !has(q, "꺼져", "꺼졌")) return SCREEN_OFF;
        if (has(q, "화면모드", "화면켜", "화면을켜", "화면보기", "화면좀켜") && !has(q, "켜져", "켜졌")) return SCREEN_ON;
        if (has(q, "통역")) return INTERPRET;
        if (has(q, "번역")) return DESCRIBE;                 // 간판·메뉴판 번역
        if (has(q, "계속읽", "이어서읽", "이어읽", "마저읽")) return CONTINUE;
        if (has(q, "그만찾", "찾기그만", "찾지마")) return ASK;       // Task가 처리
        if (has(q, "그만", "조용", "읽지마", "멈춰", "됐어")) return STOP;
        if (has(q, "찾아", "찾고", "찾는", "찾을")) return ASK;
        if (has(q, "그림", "사진", "자세히", "묘사", "풍경", "장면", "무늬")) return DESCRIBE;
        if (has(q, "읽어", "글자", "글씨", "책", "문서", "텍스트", "뭐라고써", "뭐라고적", "써있", "쓰여", "적혀", "메뉴판", "영수증", "안내문")) return READ;
        return ASK;
    }
    /** "열까요?"에 대한 대답. 1 예, 0 아니요, -1 알 수 없음 */
    public static int yes(String heard) {
        String q = heard == null ? "" : heard.replaceAll("[\\s?.,!]", "");
        if (has(q, "아니", "취소", "하지마", "열지마", "됐어", "괜찮", "잘못")) return 0;
        if (q.matches("(네|예|응|어|그래|넵|넹)+.*") || has(q, "열어", "맞아", "전화", "걸어", "119", "살려", "빨리")) return 1;
        return -1;
    }
    /** 말에 들어 있는 외국어. 없으면 -1 */
    public static int language(String heard) { for (int i = 0; i < LANG.length; i++) if (heard != null && heard.replace(" ", "").contains(LANG[i][0])) return i; return -1; }
    /** {이름, 음성 코드, 번역 지시에 쓰는 이름} */
    public static final String[][] LANG = {{"영어", "en-US", "English"}, {"일본어", "ja-JP", "Japanese"}, {"중국어", "zh-CN", "Simplified Chinese"}, {"베트남어", "vi-VN", "Vietnamese"}, {"스페인어", "es-ES", "Spanish"}};

    private static boolean has(String q, String... k) { for (String s : k) if (q.contains(s)) return true; return false; }
}
