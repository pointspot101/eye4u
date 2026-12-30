package kr.eye4u.source;

import kr.eye4u.engine.Frame;

/**
 * 안경 호환 모듈. 새 안경 계열을 추가할 때는 이것만 구현하고 SourceFactory에 등록한다.
 * 규칙: start() 뒤에 영상이 올 때마다 onFrame을 부른다. 인식이 밀리면 앱이 알아서 오래된 영상을 버린다.
 */
public interface VideoSource {
    interface Listener {
        /** 지금 영상을 쓸 것인가. false면 영상을 변환하지 말고 버린다 */
        boolean want();
        void onFrame(Frame f);
        void onError(String message);
        /** 연결 과정처럼 말로 알릴 것 */
        void onStatus(String message);
        /** 실시간 영상이 안 되어 사진만 찍을 수 있다. 이후 영상은 오지 않고 capture()만 된다 */
        void onSlow(String why, String code);
        /** capture()의 결과. 실패하면 null */
        void onStill(Frame f);
        /** 연결 진행 상태를 말없이 화면 아래 줄에 보여 준다(진단용) */
        void onInfo(String text);
    }
    void start(Listener l);
    void stop();
    /** 글자 읽기·그림 설명용 선명한 사진 한 장. 고화질 촬영이 안 되는 안경은 영상 한 장을 그대로 넘겨도 된다. */
    void capture();
    /** 손전등과 야간 노출. 조절할 수 없는 안경은 false를 돌려준다 */
    boolean light(boolean torch, boolean night);
    /** 밝은 곳에서 초당 장수를 낮춰 배터리를 아낀다. 조절할 수 없으면 아무것도 하지 않는다 */
    void calm(boolean on);
    /** 연결에 더 걸릴 수 있는 시간(ms). 폰 카메라는 0 */
    int patience();
}
