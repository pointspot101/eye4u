package kr.eye4u;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import java.util.Locale;

/** 음성·경고음·진동. 블루투스로 연결된 안경이 있으면 소리는 휴대폰 설정에 따라 그쪽으로 나간다. */
final class Voice {
    interface Ready { void onReady(boolean ok); }
    private TextToSpeech tts; private volatile boolean ok, answering; private int answerNo; private long answerLimit; private ToneGenerator tone; private final Vibrator vib;

    Voice(Context c, final Ready cb) {
        vib = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        try { tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 80); } catch (RuntimeException e) { tone = null; }
        tts = new TextToSpeech(c.getApplicationContext(), new TextToSpeech.OnInitListener() {
            public void onInit(int status) {
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    int r = tts.setLanguage(Locale.KOREAN);
                    ok = r >= TextToSpeech.LANG_AVAILABLE;
                    tts.setSpeechRate(1.35f);
                    tts.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                }
                if (tts != null) tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                    public void onStart(String id) { page(id, false); }
                    public void onDone(String id) { over(id); page(id, true); }
                    public void onError(String id) { over(id); page(id, true); }
                    @Override public void onStop(String id, boolean i) { over(id); }
                });
                cb.onReady(ok);
            }
        });
    }
    boolean ok() { return ok; }
    /** 안경 통화 오디오(SCO)로 보낼 때는 음성 통신 용도로, 아니면 길안내 용도로 소리 속성을 바꾼다 */
    void comms(boolean on) {
        if (!ok || tts == null) return;
        try { tts.setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(on ? AudioAttributes.USAGE_VOICE_COMMUNICATION : AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()); } catch (RuntimeException ignored) { }
    }
    /** 무엇이든 말하는 중인가 */
    boolean busy() { try { return ok && tts.isSpeaking(); } catch (RuntimeException e) { return false; } }
    private void over(String id) { if (id != null && id.equals("a" + answerNo)) answering = false; }
    /** 질문에 대한 답을 읽는 중인가 (이때는 급하지 않은 안내를 미룬다) */
    boolean answering() { return answering && ok && android.os.SystemClock.elapsedRealtime() < answerLimit; }
    void answer(String s) { answerNo++; answerLimit = android.os.SystemClock.elapsedRealtime() + 2500 + s.length() * 220L; answering = ok && tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "a" + answerNo) == TextToSpeech.SUCCESS; }
    /** 다른 언어로 말한다. 그 언어의 음성이 없으면 false */
    boolean speakIn(Locale l, String s) {
        if (!ok) return false;
        int r = tts.setLanguage(l); boolean can = r >= TextToSpeech.LANG_AVAILABLE;
        if (can) { answerNo++; answerLimit = android.os.SystemClock.elapsedRealtime() + 2500 + s.length() * 220L; tts.setSpeechRate(1f);
            answering = tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "a" + answerNo) == TextToSpeech.SUCCESS; tts.setSpeechRate(1.35f); }
        tts.setLanguage(Locale.KOREAN);
        return can && answering;
    }

    /** 긴 글을 문장 단위로 이어 읽는다 */
    interface Reading { void onSentence(int i); void onEnd(); }
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private Reading reading; private volatile int readNo; private int last;
    void read(java.util.List<String> s, int from, Reading r) {
        final int my = ++readNo; reading = r; last = s.size() - 1; tts.setSpeechRate(1.1f);
        for (int i = from; i < s.size(); i++) tts.speak(s.get(i), i == from ? TextToSpeech.QUEUE_FLUSH : TextToSpeech.QUEUE_ADD, null, "r" + my + ":" + i);
        tts.setSpeechRate(1.35f);
    }
    private void page(final String id, final boolean end) {
        if (id == null || id.charAt(0) != 'r') return;
        main.post(new Runnable() { public void run() {
            int c = id.indexOf(':'), i = Integer.parseInt(id.substring(c + 1)); Reading r = reading;
            if (r == null || Integer.parseInt(id.substring(1, c)) != readNo) return;
            if (!end) r.onSentence(i); else if (i == last) { reading = null; r.onEnd(); }
        } });
    }
    void hush() { readNo++; reading = null; answering = false; if (ok) tts.stop(); }
    boolean say(String s) { return ok && tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "g") == TextToSpeech.SUCCESS; }
    void near() { beep(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 180); buzz(150); }
    void alarm() { beep(ToneGenerator.TONE_CDMA_ABBR_ALERT, 400); buzz(500); }
    void ready() { buzz(60); }
    void tick() { beep(ToneGenerator.TONE_PROP_BEEP, 35); }
    private void beep(int t, int ms) { if (tone != null) tone.startTone(t, ms); }
    private void buzz(int ms) { if (vib != null && vib.hasVibrator()) vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)); }
    void close() { ok = false; if (tts != null) { tts.stop(); tts.shutdown(); tts = null; } if (tone != null) { tone.release(); tone = null; } }
}
