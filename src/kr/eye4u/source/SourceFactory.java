package kr.eye4u.source;

import android.content.Context;

/** 안경 계열 이름 → 연결 모듈. 새 계열은 여기에 한 줄씩 추가한다. */
public final class SourceFactory {
    private SourceFactory() {}
    public static boolean supports(String family) { return "phone_camera".equals(family); }
    public static VideoSource create(Context c, Profile p) {
        if ("phone_camera".equals(p.family)) return new PhoneCameraSource(c, p);
        // if ("heycyan".equals(p.family)) return new HeyCyanSource(c, p);   ← 다음 단계
        throw new IllegalArgumentException("아직 지원하지 않는 계열: " + p.family);
    }
}
