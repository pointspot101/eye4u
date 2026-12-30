package kr.eye4u.source;

import android.content.Context;

/** 안경 계열 이름 → 연결 모듈. 새 계열은 여기에 한 줄씩 추가한다. */
public final class SourceFactory {
    private SourceFactory() {}
    public static boolean supports(String family) { return "phone_camera".equals(family) || "heycyan".equals(family); }
    /** guiding: 앞 안내용(실시간 영상)인가, 한 번 보기용(사진)인가 */
    public static VideoSource create(Context c, Profile p, boolean guiding) {
        if ("phone_camera".equals(p.family)) return new PhoneCameraSource(c, p);
        if ("heycyan".equals(p.family)) return new HeyCyanSource(c, p, guiding);
        throw new IllegalArgumentException("아직 지원하지 않는 계열: " + p.family);
    }
}
