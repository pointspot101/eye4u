package kr.eye4u;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import kr.eye4u.engine.*;
import kr.eye4u.source.*;
import org.opencv.android.Utils;
import org.opencv.core.CvType;
import org.opencv.core.Mat;
import org.opencv.imgproc.Imgproc;

/** 영상 → 인식 → 판단 → 음성. 영상이 끊기면 1초 안에 알린다. */
final class Pipeline implements VideoSource.Listener {
    interface Ui {
        void onPicture(Bitmap b, List<Guide.Track> tracks);
        void onSaid(String text);
        void onInfo(String text);
        void onFatal(String text);
        boolean talking();     // 질문을 듣거나 답하는 중
        void onInterrupt();    // 급한 안내가 끼어듦
        /** 글자 읽기 결과(문장 목록) 또는 설명용 사진(base64 JPEG 한 개). 실패하면 fail에 이유 */
        void onLooked(int kind, String question, List<String> result, String fail);
    }
    private static final long STALL_MS = 900, SLOW_MS = 180;
    private final Context ctx; private final Profile profile; private final Voice voice; private final Ui ui;
    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread thread; private Handler worker; private VideoSource source;
    private Detector detector; private final Guide guide = new Guide(); private volatile String model = "정밀";
    private volatile boolean running, ready; private boolean busy; private Frame pending; private final Object lock = new Object();
    private volatile long lastDone; private boolean stalled; private long lastStallSay, lastNear, lastTick, blindSince;
    private final Vision vision = new Vision(); private final Vision.Notice notice = new Vision.Notice(); private final Vision.Torch torch = new Vision.Torch();
    private volatile float lux = -1; private android.hardware.SensorManager sensors; private boolean night; private volatile int poor;
    /** 저시력용 화면 방식 */
    volatile int show = Vision.NORMAL;
    private final android.hardware.SensorEventListener eye = new android.hardware.SensorEventListener() { public void onSensorChanged(android.hardware.SensorEvent e) { lux = e.values[0]; } public void onAccuracyChanged(android.hardware.Sensor s, int a) {} };
    void torchMode(int m) { torch.mode = m; }
    /** 어둡거나 뿌옇거나 눈부셔서 놓칠 수 있는 상태인가 */
    boolean poor() { return poor != Vision.CLEAR; }
    private void watchLight() { sensors = (android.hardware.SensorManager) ctx.getSystemService(Context.SENSOR_SERVICE); android.hardware.Sensor s = sensors.getDefaultSensor(android.hardware.Sensor.TYPE_LIGHT); if (s != null) sensors.registerListener(eye, s, 500000);
        s = sensors.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER); if (s != null && guiding) sensors.registerListener(move, s, 200000); }
    private final List<Long> times = new ArrayList<Long>();
    Records records;
    volatile boolean tickOn = true;
    /** 화면에 영상을 그릴 필요가 있는가. 없으면 처리량을 줄여 배터리를 아낀다 */
    volatile boolean preview = false;
    /** 앱이 화면에서 벗어나 있는가 */
    volatile boolean away;
    // ---------- 배터리 ----------
    private final Pace pace = new Pace(SystemClock.elapsedRealtime()); private final Power power = new Power(); private volatile boolean thrift; private boolean calmed; private int lastPct = -1;
    private final android.hardware.SensorEventListener move = new android.hardware.SensorEventListener() { public void onSensorChanged(android.hardware.SensorEvent e) { pace.shake(e.values[0], e.values[1], e.values[2], SystemClock.elapsedRealtime()); } public void onAccuracyChanged(android.hardware.Sensor s, int a) {} };
    private final Runnable battery = new Runnable() { public void run() {
        if (!running) return; main.postDelayed(this, 20000); if (paused || ui.talking()) return;
        try {
            android.content.Intent i = ctx.registerReceiver(null, new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)); if (i == null) return;
            int level = i.getIntExtra("level", -1), scale = i.getIntExtra("scale", 100); if (level < 0 || scale <= 0) return; lastPct = level * 100 / scale; int heat = 0;
            if (android.os.Build.VERSION.SDK_INT >= 29) heat = ((android.os.PowerManager) ctx.getSystemService(Context.POWER_SERVICE)).getCurrentThermalStatus();
            String s = power.step(lastPct, i.getIntExtra("plugged", 0) != 0, heat, preview, SystemClock.elapsedRealtime()); thrift = power.thrift(); usage(); if (s != null) say(s);
        } catch (RuntimeException ignored) {}      // 배터리를 읽지 못해도 안내는 계속한다
    } };
    private void usage() { String l = power.log(); if (l != null && records != null) records.used("배터리", l); }
    private volatile boolean seenFrame; private volatile long lastTaken;
    private final Scene.Memory memory = new Scene.Memory(); private volatile Scene scene; private volatile boolean renew; private boolean skipped;
    void task(java.util.Collection<String> seek, java.util.Collection<String> only) { guide.task(seek, only); renew = true; }
    void conversation(boolean on) { guide.conversation = on; if (!on) renew = true; }
    void dirMode(int m) { guide.dirMode = m; }
    /** 지금 앞에 보이는 것. 아직 준비 중이면 null */
    Scene scene() { return scene; }

    /** 화면에 네모 대신 윤곽선을 그릴 것인가 */
    volatile boolean outline = true;
    // 윤곽은 안내와 따로 계산한다. 늦거나 실패해도 안내는 그대로 간다
    private HandlerThread drawThread; private Handler drawer; private Outliner outliner; private volatile boolean drawing, drawBad; private volatile long drawMs, drawNext; private long restUntil, restFor = 30000;
    private void trace(Mat bgr, List<Guide.Track> tracks, long now) {
        if (!outline || !preview || thrift || drawing || drawBad || tracks.isEmpty() || now < drawNext || now < restUntil) return;
        final List<Guide.Track> who = new ArrayList<Guide.Track>(tracks); final List<Det> at = new ArrayList<Det>(); for (Guide.Track t : who) at.add(t.box);
        final Mat m = bgr.clone(); drawing = true;
        boolean ok = drawer.post(new Runnable() { public void run() {
            try {
                if (!running) return;
                if (outliner == null) outliner = new Outliner(Profile.asset(ctx, "models/outline.onnx"));
                long t = SystemClock.elapsedRealtime(); List<float[][]> r = outliner.trace(m, at); long e = SystemClock.elapsedRealtime();
                for (int i = 0; i < who.size(); i++) { who.get(i).shape(r.get(i), at.get(i), e); who.get(i).checked(r.get(i) != null, outliner.monitor[i]); }
                drawMs = e - t; drawNext = e + drawMs * (model.equals("정밀") ? 1 : 2);        // 쉬는 시간을 두어 안내가 먼저 처리되게 한다
            } catch (Throwable x) { drawBad = true; }
            finally { m.release(); drawing = false; }
        } });
        if (!ok) { m.release(); drawing = false; }
    }

    // ---------- 몇 초에 한 번 넓게 보기: 계단을 미리 알리고, 화면에 365종 이름을 보여 준다 ----------
    private static Names names; private static boolean noNames; private static final Object HEAVY = new Object();
    private volatile boolean scanning; private volatile long nextScan, nextWide, restScan; private int stairs; private long stairSaid = -100000;
    private volatile List<Guide.Track> extra = new ArrayList<Guide.Track>(); private Mat still;
    private final PersonGate gate = new PersonGate();
    /** 계단을 미리 알릴 것인가 */
    volatile boolean stairOn = true;
    private static void load(Context c, boolean both) throws Exception {
        synchronized (HEAVY) {
            if (names == null && !noNames) try { names = new Names(Profile.asset(c, "models/names.onnx"), Profile.asset(c, "models/names_head.bin"), new String(Profile.asset(c, "models/names.txt"), "UTF-8")); } catch (Throwable e) { noNames = true; }
            if (both && wide == null && !noWide) try { wide = new Wide(Profile.asset(c, "models/wide.onnx")); } catch (Throwable e) { noWide = true; }
        }
    }
    private void scan(Mat bgr, final long now, final double focal, final List<Guide.Track> live) {
        Mat s = new Mat(), g = new Mat(); Imgproc.resize(bgr, s, new org.opencv.core.Size(24, 32), 0, 0, Imgproc.INTER_AREA); Imgproc.cvtColor(s, g, Imgproc.COLOR_BGR2GRAY); s.release();
        byte[] small = new byte[(int) g.total()]; g.get(0, 0, small); pace.view(small, now); if (!preview && !extra.isEmpty()) extra = new ArrayList<Guide.Track>();
        if (still != null && !extra.isEmpty()) { Mat d = new Mat(); org.opencv.core.Core.absdiff(g, still, d); if (org.opencv.core.Core.mean(d).val[0] > 6) { extra = new ArrayList<Guide.Track>(); nextWide = Math.min(nextWide, now + 700); } d.release(); }      // 폰이 움직이면 지운다
        final boolean all = preview && !thrift && now > nextWide; if (scanning || now < nextScan || !all && now < restScan && pace.resting(now) || !all && !stairOn || guide.conversation) { g.release(); return; }
        if (all) { if (still != null) still.release(); still = g; } else g.release();
        final Mat m = bgr.clone(); scanning = true;
        if (!drawer.post(new Runnable() { public void run() {
            try {
                if (!running || paused) return; load(ctx, all); long t = SystemClock.elapsedRealtime();
                synchronized (HEAVY) {
                    if (names != null && stairOn) {
                        float p = names.p(names.look(m), "계단"); stairs = p > .05f ? stairs + 1 : 0;       // 두 번 이어서 보일 때만 말한다
                        if (stairs >= 2 && now - stairSaid > 20000) { stairSaid = now; sayLater("앞에 계단이 있는 것 같습니다. 멈춰서 지팡이로 확인하세요"); }
                    }
                    if (all && wide != null) {
                        Scene r = wide.look(m, null, focal, now, null); List<Guide.Track> x = new ArrayList<Guide.Track>();
                        for (Scene.Item i : r.items) {
                            if (!i.sure || i.box == null || i.info.kind == Labels.PERSON || i.name.equals("벽")) continue; boolean same = false;
                            for (Guide.Track l : live) if (l.box.iou(i.box) > .5f) { same = true; if (l.info.kind == Labels.FIND && !l.info.ko.equals(Labels.SCREEN)) l.rename(i.name); }
                            if (!same) x.add(Guide.Track.still(i));
                        }
                        extra = x; nextWide = SystemClock.elapsedRealtime() + 4000;
                    }
                }
                long e = SystemClock.elapsedRealtime(); nextScan = e + Math.max(1500, (e - t) * 2); restScan = stairs == 0 ? e + 6000 : 0;
            } catch (Throwable x) { nextScan = SystemClock.elapsedRealtime() + 60000; }
            finally { m.release(); scanning = false; }
        } })) { m.release(); scanning = false; }
    }

    Pipeline(Context c, Profile p, Voice v, Ui u) { ctx = c.getApplicationContext(); profile = p; voice = v; ui = u; }

    private TextReader reader; private volatile boolean paused; private boolean guiding = true; private volatile int lookNo; private volatile int lookKind; private String lookAsk = ""; private volatile int lookWas;
    boolean guiding() { return guiding; }
    boolean paused() { return paused; }
    void pause() { paused = true; }
    void resume() { if (source != null) source.light(torch.lit, night); notice.reset(); lastDone = SystemClock.elapsedRealtime() + 1200; stalled = false; blindSince = 0; renew = true; scene = null; memory.clear(); paused = false; }

    /** 앞 안내 없이 한 번만 보고 끝낼 때 */
    void startOnce(final int kind, final String question) {
        guiding = false; paused = true; running = true;
        thread = new HandlerThread("detect"); thread.start(); worker = new Handler(thread.getLooper());
        worker.post(new Runnable() { public void run() {
            try { System.loadLibrary("c++_shared"); System.loadLibrary("opencv_java4"); }
            catch (Throwable t) { fatal("인식 엔진을 시작하지 못했습니다"); return; }
            main.post(new Runnable() { public void run() {
                if (!running) return;
                source = SourceFactory.create(ctx, profile, false); source.start(Pipeline.this); watchLight(); look(kind, question);
            } });
        } });
    }
    void look(int kind, String question) {
        final int more = source.patience(); paused = true; auto = false; lookKind = kind; lookWas = kind; lookAsk = question; final int my = ++lookNo;
        main.postDelayed(new Runnable() { public void run() { if (running && my == lookNo && (torch.mode == Vision.Torch.ON || torch.mode == Vision.Torch.AUTO && !torch.lit && lux >= 0 && lux < 15)) source.light(true, false); } }, 500);
        main.postDelayed(new Runnable() { public void run() { if (running && my == lookNo) source.capture(); } }, kind == Command.SEE && guiding || more > 0 ? 60 : 1300);
        main.postDelayed(new Runnable() { public void run() { if (running && my == lookNo && lookKind != 0) { looked(my, null, "사진을 찍지 못했습니다. 다시 해 보세요"); } } }, (kind == Command.SEE ? 16000 : 9000) + more);
    }
    @Override public void onStill(final Frame f) {
        if (running && auto && lookKind == 0) { auto = false; glance(f); return; }
        final int kind = lookKind, my = lookNo; if (!running || kind == 0) return;
        lookKind = 0; if (f == null) { looked(my, null, "안경이 사진을 보내지 못했습니다. 안경 전원과 배터리를 확인하고 다시 해 보세요"); return; }
        worker.post(new Runnable() { public void run() {
            Mat m = null; List<String> r = null; String fail = null;
            try {
                m = Detector.upright(f); preview(m);
                if (kind == Command.SEE) r = see(m, f, lookAsk);
                else if (Detector.dark(m)) fail = "너무 어둡거나 카메라가 가려졌습니다. 밝은 곳에서 다시 해 보세요";
                else if (kind == Command.READ) {
                    if (reader == null) reader = new TextReader(Profile.asset(ctx, "models/text_det.onnx"), Profile.asset(ctx, "models/text_rec_korean.onnx"), new String(Profile.asset(ctx, "models/text_korean.txt"), "UTF-8"));
                    r = TextReader.speech(reader.read(m));
                } else {
                    double s = Math.min(1, 1280.0 / Math.max(m.cols(), m.rows())); Mat q = new Mat(); org.opencv.core.MatOfByte jpg = new org.opencv.core.MatOfByte();
                    Imgproc.resize(m, q, new org.opencv.core.Size(), s, s, Imgproc.INTER_AREA);
                    org.opencv.imgcodecs.Imgcodecs.imencode(".jpg", q, jpg); r = new ArrayList<String>(); r.add(android.util.Base64.encodeToString(jpg.toArray(), android.util.Base64.NO_WRAP));
                    q.release(); jpg.release();
                }
            } catch (Throwable t) { fail = "사진을 살펴보다 오류가 났습니다: " + t.getClass().getSimpleName(); }
            finally { if (m != null) m.release(); }
            looked(my, r, fail);
        } });
    }
    private static Wide wide; private static Outliner checker; private static boolean noWide, noChecker;      // 읽는 데 시간이 걸려 한 번 읽으면 계속 쓴다
    /** 물어본 것을 꼼꼼히 본다. {답, AI에 넘길 사진}. 답을 못 찾으면 답이 빈 문자열 */
    private List<String> see(Mat m, Frame f, String q) throws Exception {
        List<String> r = new ArrayList<String>(); double[] c = org.opencv.core.Core.mean(m).val; double lum = 0.114 * c[0] + 0.587 * c[1] + 0.299 * c[2];
        if (lum < 14) { r.add("너무 어둡거나 카메라가 가려져 볼 수 없습니다. 불을 켜거나, 손전등 켜줘 라고 말씀한 뒤 다시 물어보세요"); return r; }
        load(ctx, true);
        if (checker == null) try { checker = new Outliner(Profile.asset(ctx, "models/outline.onnx")); } catch (Throwable ignored) {}      // 없어도 답은 한다
        Scene s;
        if (wide != null) synchronized (HEAVY) { s = wide.look(m, checker, f.focalPx, SystemClock.elapsedRealtime(), Answer.asked(q)); if (names != null) wide.detail(m, s, names, f.focalPx); }
        else { if (detector == null) detector = new Detector(Profile.asset(ctx, "models/yolox_tiny.onnx")); s = Scene.look(detector, checker, m, f.focalPx, SystemClock.elapsedRealtime()); }
        String a = Answer.looked(q, s, java.util.Calendar.getInstance(), guide.dirMode);
        if (a != null && lum < 45) a += ". 어두워서 놓친 것이 있을 수 있습니다";
        if (a == null && Detector.blind(m)) a = "무늬 없는 면이 가득 보입니다. 벽이나 문이 가깝거나 카메라가 가려진 것일 수 있습니다. 한 걸음 물러나거나 카메라를 옆으로 돌려 보세요";
        if (a == null) {
            try {
                if (reader == null) reader = new TextReader(Profile.asset(ctx, "models/text_det.onnx"), Profile.asset(ctx, "models/text_rec_korean.onnx"), new String(Profile.asset(ctx, "models/text_korean.txt"), "UTF-8"));
                TextReader.Page p = reader.read(m); StringBuilder t = new StringBuilder(); for (String x : p.lines) if (t.length() < 50) t.append(t.length() == 0 ? "" : ", ").append(x);
                if (t.length() > 1) a = "이름을 아는 물건은 없지만 글자가 보입니다. " + t;
            } catch (Throwable ignored) {}
        }
        r.add(a == null ? "" : a);
        double z = Math.min(1, 1280.0 / Math.max(m.cols(), m.rows())); Mat w = new Mat(); org.opencv.core.MatOfByte jpg = new org.opencv.core.MatOfByte(); Imgproc.resize(m, w, new org.opencv.core.Size(), z, z, Imgproc.INTER_AREA);
        org.opencv.imgcodecs.Imgcodecs.imencode(".jpg", w, jpg); r.add(android.util.Base64.encodeToString(jpg.toArray(), android.util.Base64.NO_WRAP)); w.release(); jpg.release(); return r;
    }
    private void looked(final int my, final List<String> r, final String fail) {
        final int kind = lookWas; final String q = lookAsk;
        main.post(new Runnable() { public void run() { if (running && my == lookNo) { lookNo++; lookKind = 0; ui.onLooked(kind, q, r, fail); } } });
    }
    private void preview(Mat m) {
        if (!preview) return;
        double s = Math.min(1, 960.0 / Math.max(m.cols(), m.rows())); Mat q = new Mat(), a = new Mat();
        Imgproc.resize(m, q, new org.opencv.core.Size(), s, s, Imgproc.INTER_AREA); Imgproc.cvtColor(q, a, Imgproc.COLOR_BGR2RGBA);
        final Bitmap b = Bitmap.createBitmap(a.cols(), a.rows(), Bitmap.Config.ARGB_8888); Utils.matToBitmap(a, b); q.release(); a.release();
        main.post(new Runnable() { public void run() { if (running) ui.onPicture(b, new ArrayList<Guide.Track>()); } });
    }

    void start() {
        running = true;
        thread = new HandlerThread("detect"); thread.start(); worker = new Handler(thread.getLooper());
        drawThread = new HandlerThread("outline", android.os.Process.THREAD_PRIORITY_LESS_FAVORABLE + 4); drawThread.start(); drawer = new Handler(drawThread.getLooper());
        worker.post(new Runnable() { public void run() {
            try {
                System.loadLibrary("c++_shared"); System.loadLibrary("opencv_java4");
                detector = new Detector(Profile.asset(ctx, "models/yolox_tiny.onnx"));
                Mat m = Mat.zeros(480, 360, CvType.CV_8UC3);
                long best = Long.MAX_VALUE;                       // 폰 속도에 맞는 모델을 고른다
                for (int i = 0; i < 4 && running; i++) { long t = SystemClock.elapsedRealtime(); detector.detect(m); if (i > 0) best = Math.min(best, SystemClock.elapsedRealtime() - t); }
                if (best > SLOW_MS) useFast();
                detector.detect(m); m.release();
                try { if (checker == null) checker = new Outliner(Profile.asset(ctx, "models/outline.onnx")); } catch (Throwable e) { noChecker = true; }
            } catch (Throwable t) { fatal("인식 엔진을 시작하지 못했습니다: " + t.getClass().getSimpleName() + " " + t.getMessage()); return; }
            if (!running) return;
            lastDone = SystemClock.elapsedRealtime() + 2500;      // 카메라가 켜지는 시간
            ready = true;
            main.post(new Runnable() { public void run() {
                if (!running) return;
                kr.eye4u.source.HeyCyanSource.fresh(); source = SourceFactory.create(ctx, profile, true); far = source.patience() > 0; begun = !far;
                if (begun && !ui.talking()) say("안내를 시작합니다");
                source.start(Pipeline.this); watchLight();
                main.postDelayed(watch, 300); main.postDelayed(battery, 6000);
            } });
        } });
    }
    private void useFast() throws Exception { detector = new Detector(Profile.asset(ctx, "models/yolox_nano.onnx")); model = "빠름"; }

    void stop() {
        running = false; if (sensors != null) { sensors.unregisterListener(eye); sensors.unregisterListener(move); sensors = null; } ready = false; main.removeCallbacks(watch); main.removeCallbacks(battery); main.removeCallbacks(shots);
        if (lastPct >= 0) { power.finish(lastPct, SystemClock.elapsedRealtime()); usage(); lastPct = -1; }
        if (source != null) source.stop();
        if (thread != null) thread.quitSafely(); if (drawThread != null) drawThread.quitSafely();
    }

    @Override public boolean want() { long now = SystemClock.elapsedRealtime(); return running && ready && !paused && (preview || now - lastTaken >= pace.gap(now)); }
    @Override public void onFrame(Frame f) {
        if (!running || !ready || paused) return;
        seenFrame = true;
        if (!preview && f.timeMs - lastTaken < pace.gap(f.timeMs)) return; lastTaken = f.timeMs;
        synchronized (lock) { pending = f; if (busy) return; busy = true; }   // 밀리면 최신 영상만 남긴다
        worker.post(work);
    }
    /** 안내 중에 다른 앱이 카메라를 가져가면 끝내지 않고 3초마다 다시 연결한다. 그동안 '안내 중단'은 watch가 알린다 */
    @Override public void onError(final String m) {
        if (!seenFrame || !guiding || stops++ > 5 && far) { fatal(m); return; }
        main.post(new Runnable() { public void run() {
            if (!running || retrying) return;
            retrying = true; source.stop();
            main.postDelayed(new Runnable() { public void run() { retrying = false; if (!running) return; slow = auto = false; source = SourceFactory.create(ctx, profile, true); source.start(Pipeline.this); source.light(torch.lit, night); calmed = false; } }, 3000);
        } });
    }
    private boolean retrying; private int stops;

    // ---------- 안경: 연결 안내와, 실시간 영상이 안 될 때의 사진 안내 ----------
    private String slowInfo = ""; private volatile boolean far, begun = true, slow, auto; private volatile long shotAt; private String lastGlance = ""; private long glanceSaid;
    @Override public void onStatus(final String s) { main.post(new Runnable() { public void run() { if (running && !ui.talking()) say(s); else if (running) ui.onSaid(s); } }); }
    @Override public void onInfo(final String s) { main.post(new Runnable() { public void run() { if (running && !slow) ui.onInfo(s); } }); }
    @Override public void onSlow(final String why, final String code) { main.post(new Runnable() { public void run() {
        if (!running || slow) return; slow = seenFrame = begun = true; slowInfo = "사진 방식 · 영상 번호 " + code; ui.onInfo(slowInfo); if (records != null) records.used("안경 실시간 영상", "실패 " + code + " " + why); shotAt = SystemClock.elapsedRealtime();
        say(why.isEmpty() ? "안경 사진으로 앞을 봅니다. 몇 초마다 확인하니 움직이는 것은 놓칠 수 있어, 멈춰 서서 써 주세요" : why + ". 대신 몇 초마다 사진을 찍어 알려 드립니다. 다가오는 것은 알려 드리지 못하니 멈춰 서서 쓰세요"); main.removeCallbacks(shots); main.postDelayed(shots, 6000);
    } }); }
    private final Runnable shots = new Runnable() { public void run() {
        if (!running || !slow) return; long now = SystemClock.elapsedRealtime();
        if (paused || retrying) shotAt = now; else if (!auto && !ui.talking() && !voice.busy() && now - shotAt > 2500) { auto = true; shotAt = now; source.capture(); }
        main.postDelayed(this, 500);
    } };
    private void glance(final Frame f) {
        if (f == null) { sayLater("안경에서 사진이 오지 않습니다"); return; }
        worker.post(new Runnable() { public void run() {
            if (!running || paused) return; Mat m = null; String a;
            try { m = Detector.upright(f); preview(m); a = see(m, f, "앞에 뭐 있어").get(0); } catch (Throwable t) { a = "사진을 살펴보지 못했습니다"; } finally { if (m != null) m.release(); }
            shotAt = lastDone = SystemClock.elapsedRealtime(); if (a.isEmpty()) a = "이름을 아는 것이 없습니다";
            if (!a.equals(lastGlance) || shotAt - glanceSaid > 20000) { lastGlance = a; glanceSaid = shotAt; sayLater(a); } else main.post(new Runnable() { public void run() { if (running && tickOn) voice.tick(); } });
        } });
    }

    private final Runnable work = new Runnable() { public void run() {
        Frame f; synchronized (lock) { f = pending; pending = null; if (f == null || !running || paused) { busy = false; return; } }
        try { process(f); }
        catch (Throwable t) { fatal("인식 중 오류: " + t.getClass().getSimpleName()); }
        synchronized (lock) { if (pending == null || !running || paused) { busy = false; return; } }
        worker.post(this);
    } };

    private void process(Frame f) throws Exception {
        Mat bgr = Detector.upright(f);
        final Guide.Result r; final Bitmap bmp; final int width = bgr.cols(), height = bgr.rows();
        try {
            long now = SystemClock.elapsedRealtime();
            Mat better = vision.improve(bgr, f.timeMs); if (better != bgr) { bgr.release(); bgr = better; }
            poor = vision.state;
            if (vision.state == Vision.BLIND) { if (blindSince == 0) blindSince = now; } else blindSince = 0;
            boolean flip = torch.step(vision.light, lux, now), dim = vision.light < 45 || torch.lit;
            if (flip || dim != night) {
                night = dim; boolean ok = source.light(torch.lit, night);
                if (flip && ok && !guide.conversation && torch.mode == Vision.Torch.AUTO) sayLater(torch.lit ? "어두워서 손전등을 켰습니다" : "밝아져서 손전등을 껐습니다");
            }
            String warn = guide.conversation ? null : notice.step(vision.state, now);
            if (warn != null) { if (notice.alarm) voice.alarm(); sayLater(warn); }
            if (renew) { renew = false; guide.renew(); }
            List<Det> found = detector.detect(bgr); boolean someone = false; for (Det d : found) if (d.cls == 0 && d.score >= Labels.of(0).minScore) someone = true;
            if (someone && checker == null && !noChecker) try { checker = new Outliner(Profile.asset(ctx, "models/outline.onnx")); } catch (Throwable e) { noChecker = true; }
            r = guide.step(gate.filter(bgr, found, f.timeMs, checker), f.timeMs, bgr.cols(), bgr.rows(), f.focalPx);
            if (!r.tracks.isEmpty() || vision.state != Vision.CLEAR) pace.busy(now);
            boolean calm = !preview && !dim && vision.light > (calmed ? 80 : 100); if (calm != calmed) { calmed = calm; source.calm(calm); }      // 밝을 때만. 어두우면 사진이 흐려질 수 있다
            trace(bgr, all(r), now); scan(bgr, now, f.focalPx, all(r));
            if (preview) {
                Mat rgba = Vision.display(bgr, show, vision.light);
                bmp = Bitmap.createBitmap(rgba.cols(), rgba.rows(), Bitmap.Config.ARGB_8888);
                Utils.matToBitmap(rgba, bmp); rgba.release();
            } else bmp = null;
        } finally { bgr.release(); }
        final long done = SystemClock.elapsedRealtime(); final long lag = done - f.timeMs;
        lastDone = done; if (!begun) { begun = true; stops = 0; sayLater("안경 카메라로 안내를 시작합니다"); }
        Scene sc = Scene.of(r.tracks, done, blindSince != 0 && done - blindSince > 600, width, f.focalPx); sc.add(r.found); scene = memory.add(sc);
        if (records != null) { List<Guide.Track> every = new ArrayList<Guide.Track>(r.tracks); every.addAll(r.found); records.seen(every, width, height); }
        times.add(lag); if (times.size() > 15) times.remove(0);
        List<Long> s = new ArrayList<Long>(times); Collections.sort(s); final long mid = s.get(s.size() / 2);
        // 폰이 뜨거워져 느려지면 자동으로 빠른 모델로 바꾼다
        // 느리면 먼저 윤곽을 쉬고, 그래도 느리면 빠른 모델로 바꾼다
        boolean tracing = outline && preview && !drawBad && drawMs > 0 && done >= restUntil;
        if (times.size() == 15 && mid > 300 && tracing) { restUntil = done + restFor; restFor = Math.min(restFor * 2, 600000); times.clear(); }
        else if (model.equals("정밀") && times.size() == 15 && mid > 350) { useFast(); times.clear(); }
        final String info = "인식 " + mid + "ms · 모델 " + model + (!outline || !preview ? "" : drawBad ? " · 윤곽 오류" : done < restUntil ? " · 윤곽 쉼" : drawMs > 0 ? " · 윤곽 " + drawMs + "ms" : "") + (thrift ? " · 절전" : "");
        main.post(new Runnable() { public void run() {
            if (!running || paused) return;
            long t = SystemClock.elapsedRealtime();
            boolean talk = ui.talking();
            if (r.say != null) { if (!talk || r.say.urgent) say(r.say.text); else skipped = true; }
            else if (skipped && !talk) { skipped = false; renew = true; }
            if (r.tooClose && t - lastNear > 900) { lastNear = t; voice.near(); }
            else if (r.tracks.isEmpty() && blindSince == 0 && tickOn && !talk && t - lastTick > 4000) { lastTick = t; voice.tick(); }
            if (bmp != null) { List<Guide.Track> a = new ArrayList<Guide.Track>(extra); a.addAll(all(r)); ui.onPicture(bmp, a); } ui.onInfo(info);
        } });
    }

    /** 조용한 것을 안전하다고 오해하지 않도록, 멈추면 반드시 소리로 알린다 */
    private final Runnable watch = new Runnable() { public void run() {
        if (!running) return;
        long now = SystemClock.elapsedRealtime();
        if (paused || slow || far && !seenFrame && !retrying) { lastDone = now; stalled = false; }
        else if (now - lastDone > STALL_MS) {
            if (!stalled || now - lastStallSay > 5000) { stalled = true; lastStallSay = now; voice.alarm(); say(far ? "안내 중단. 안경 영상이 끊겨 다시 연결합니다" : retrying || away ? "안내 중단. 다른 앱이 카메라를 쓰고 있을 수 있습니다" : "안내 중단. 영상이 끊겼습니다"); }
        } else if (stalled) { stalled = false; say("안내를 다시 시작합니다"); }
        main.postDelayed(this, 150);
    } };

    /** 화면에는 평소 말하지 않는 작은 물건도 보여 준다 */
    private static List<Guide.Track> all(Guide.Result r) { List<Guide.Track> a = new ArrayList<Guide.Track>(r.found); a.addAll(r.tracks); return a; }
    private void sayLater(final String s) { main.post(new Runnable() { public void run() { if (running && !paused) say(s); } }); }
    private void say(String s) { if (ui.talking()) ui.onInterrupt(); voice.say(s); ui.onSaid(s); }
    private void fatal(final String s) { main.post(new Runnable() { public void run() { if (running) { stop(); voice.alarm(); ui.onFatal(s); } } }); }
}
