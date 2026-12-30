package kr.eye4u;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import java.util.ArrayList;

/** 휴대폰의 음성 인식으로 질문 한 번을 듣는다. 폰 안에서 되는 인식을 먼저 쓰고, 안 되면 휴대폰 기본 인식을 쓴다. */
final class Ears {
    interface Heard { void onReady(); void onText(String s); void onFail(String why); }
    private final Context ctx; private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer sr; private Heard cb; private final java.util.Set<String> noLocal = new java.util.HashSet<String>(); private String lang = "ko-KR"; private int turn;
    Ears(Context c) { ctx = c; }
    boolean on() { return cb != null; }

    void listen(Heard h) { listen("ko-KR", h); }
    void listen(String language, Heard h) { cancel(); lang = language; cb = h; begin(); }

    private void begin() {
        final int my = ++turn; final boolean local = !noLocal.contains(lang) && Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx);
        if (!local && !SpeechRecognizer.isRecognitionAvailable(ctx)) { done(null, "이 휴대폰에서 음성 인식을 쓸 수 없습니다. 구글 앱이 켜져 있는지 확인해 주세요"); return; }
        try {
            sr = local ? SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) : SpeechRecognizer.createSpeechRecognizer(ctx);
            sr.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle b) { if (my == turn && cb != null) cb.onReady(); }
                public void onResults(Bundle b) {
                    if (my != turn) return;
                    ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    if (r == null || r.isEmpty()) done(null, "못 들었습니다. 다시 눌러 말씀해 주세요"); else done(r.get(0), null);
                }
                public void onError(int e) {
                    if (my != turn) return;
                    if (local && e != SpeechRecognizer.ERROR_NO_MATCH && e != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {   // 한국어 파일이 없는 경우 등
                        noLocal.add(lang); release(); begin(); return;
                    }
                    if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) done(null, "못 들었습니다. 다시 눌러 말씀해 주세요");
                    else if (e == SpeechRecognizer.ERROR_NETWORK || e == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || e == SpeechRecognizer.ERROR_SERVER) done(null, "음성 인식에 인터넷 연결이 필요합니다");
                    else if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) done(null, "마이크 권한이 필요합니다");
                    else done(null, "음성 인식 오류 " + e + "번입니다. 다시 눌러 주세요");
                }
                public void onBeginningOfSpeech() {} public void onRmsChanged(float v) {} public void onBufferReceived(byte[] b) {}
                public void onEndOfSpeech() {} public void onPartialResults(Bundle b) {} public void onEvent(int t, Bundle b) {}
            });
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang); i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.getPackageName());
            sr.startListening(i);
            main.postDelayed(new Runnable() { public void run() { if (my == turn && cb != null) done(null, "못 들었습니다. 다시 눌러 말씀해 주세요"); } }, 9000);
        } catch (RuntimeException e) { if (local) { noLocal.add(lang); release(); begin(); } else done(null, "음성 인식을 시작하지 못했습니다"); }
    }
    private void done(String text, String fail) {
        Heard h = cb; cb = null; turn++; release();
        if (h == null) return;
        if (text != null) h.onText(text); else h.onFail(fail);
    }
    void cancel() { cb = null; turn++; release(); }
    private void release() { if (sr != null) { try { sr.cancel(); sr.destroy(); } catch (RuntimeException ignored) {} sr = null; } }
}
