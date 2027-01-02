package kr.eye4u;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.*;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import kr.eye4u.engine.Answer;
import kr.eye4u.engine.Command;
import kr.eye4u.engine.Emergency;
import kr.eye4u.engine.Task;
import kr.eye4u.engine.Guide;
import kr.eye4u.source.Profile;

public final class MainActivity extends Activity implements Pipeline.Ui {
    /** 알림의 버튼이 찾아오는 곳. 화면이 없어지면 비운다 */
    static MainActivity live;
    private static final int KEEP_NONE = 0, KEEP_FLOAT = 1, KEEP_SOUND = 2;
    private static final String[] KEEPS = {"안내 멈추기", "플로팅 창으로 계속", "소리만 계속 (백그라운드)"};
    private int keep; private boolean visible; private FloatPanel panel; private Records records;
    private static final String[] TORCH = {"어두우면 자동", "항상 켜기", "항상 끄기"}, SHOWS = {"일반", "고대비 흑백 (저시력)", "경계선 강조 (저시력)"}, MARKS = {"윤곽선", "네모"};
    private LinearLayout topRow, midRow; private boolean wide, calling; private android.app.AlertDialog alert;
    private static final String[] LOGS = {"저장 안 함", "저장 (GPS 위치 빼고)", "저장 (GPS 위치 포함)"};

    private Voice voice; private Pipeline pipe; private List<Profile> profiles = new ArrayList<Profile>(); private int chosen;
    private Button go, ask, device, set, view, read, draw, inter; private Interpreter talk; private Ears ears; private BtAudio bt; private String lastSaid; private int dirMode;
    private static final String[] DIRS = {"시계 + 좌우 (11시 왼쪽)", "시계만 (11시 방향)", "좌우만 (왼쪽)"}; private TextView said, info; private PictureView pic; private boolean tickOn = true;
    private boolean looking, reading; private List<String> page = new ArrayList<String>(); private int at; private int pendKind; private String pendAsk = "";
    private final Handler main = new Handler(Looper.getMainLooper()); private SharedPreferences sp;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        sp = getSharedPreferences("s", MODE_PRIVATE); sp.edit().remove("key").apply();      // 예전에 넣은 Gemini 키는 더 쓰지 않으므로 지운다
        if (sp.getInt("ver", 0) < 26) { if ("heycyan".equals(sp.getString("device", ""))) sp.edit().remove("device").apply(); sp.edit().putInt("ver", 26).apply(); }      // 안경은 선택 기능 — 기본은 휴대폰 카메라로 연다(안경 등록은 그대로 둔다)
        try { profiles = Profile.loadAll(this); } catch (Exception e) { Toast.makeText(this, "기종 목록을 읽지 못했습니다", Toast.LENGTH_LONG).show(); }
        for (int i = 0; i < profiles.size(); i++) if (profiles.get(i).ready() && profiles.get(i).family.equals(sp.getString("device", ""))) chosen = i;
        records = new Records(this, sp); records.used("앱", "열림");
        live = this; keep = sp.getInt("keep", KEEP_SOUND);      // 음성이 기본이므로 화면을 꺼도 이어진다
        ears = new Ears(this); bt = new BtAudio(this);
        panel = new FloatPanel(getApplicationContext(), new FloatPanel.Host() {
            public void ask() { question(); }
            public void stop() { stopAll(); }
            public void soundOnly(boolean on) {
                sp.edit().putBoolean("floatSound", on).apply(); if (pipe != null) pipe.preview = !on; records.used("플로팅 창", on ? "소리만" : "화면 보기");
                if (!talking()) voice.say(on ? "소리만 안내합니다" : "화면을 다시 켰습니다");
            }
            public void openApp() { startActivity(new Intent(MainActivity.this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP)); }
        });
        build();
        voice = new Voice(this, new Voice.Ready() { public void onReady(boolean ok) {
            if (ok && sp.getBoolean("setup", false) && sp.getBoolean("interFirst", false) && (ai() || sp.getInt("freeTalk", 0) == 1) && sp.getBoolean("warned", false)) interpret(-1);
            if (!ok) onSaid("한국어 음성이 없습니다. 휴대폰 설정에서 '글자 읽어주기'를 찾아 한국어 음성을 설치해 주세요");
        } });
        talk = new Interpreter(this, voice, ears, new Interpreter.Host() {
            public String server() { return MainActivity.this.server(); }
            public String id() { return MainActivity.this.id(); }
            public void closed() { if (pipe != null) pipe.conversation(false); if (pipe == null || !pipe.guiding()) bt.stop(); voice.say("통역을 닫았습니다" + (pipe != null ? ". 앞 안내를 계속합니다" : "")); refresh(); }
        });
        if (!sp.getBoolean("warned", false)) warn(); else if (!sp.getBoolean("setup", false)) setup();
    }

    private void warn() {
        new android.app.AlertDialog.Builder(this).setTitle("먼저 확인해 주세요").setCancelable(false)
            .setMessage("시험판입니다. 이 앱만 믿고 걷지 마세요. 흰지팡이나 안내견을 반드시 함께 쓰세요.\n\n"
                + "계단, 턱, 기둥, 볼라드, 유리문, 벽, 공사 구덩이는 알려주지 못합니다. 밤에는 더 많이 놓치고, 짙은 연기 속은 볼 수 없습니다. 거리는 어림값입니다.\n\n"
                + "아무 말이 없어도 안전하다는 뜻이 아닙니다. 길을 건널지 판단하는 데 쓰지 마세요.")
            .setPositiveButton("확인했습니다", new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface d, int w) { sp.edit().putBoolean("warned", true).apply(); if (!sp.getBoolean("setup", false)) setup(); } })
            .show();
    }

    // ---------- 권한: 처음 켤 때 한 번에 묻는다 ----------
    private boolean manual, overlayTrip;       // 설정에서 직접 눌렀는가, '다른 앱 위에 표시' 화면에 다녀오는 중인가
    private boolean has(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }
    /** 아직 허용하지 않은 것의 이름 */
    private List<String> missing() {
        List<String> m = new ArrayList<String>();
        if (!has(Manifest.permission.CAMERA)) m.add("카메라"); if (!has(Manifest.permission.RECORD_AUDIO)) m.add("마이크"); if (!Records.allowed(this)) m.add("위치");
        if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS)) m.add("알림"); if (!near().isEmpty()) m.add("근처 기기"); if (!Settings.canDrawOverlays(this)) m.add("다른 앱 위에 표시");
        return m;
    }
    private static String join(List<String> l) { StringBuilder b = new StringBuilder(); for (String x : l) b.append(b.length() == 0 ? "" : ", ").append(x); return b.toString(); }
    private void setup() {
        manual = false; if (missing().isEmpty()) { sp.edit().putBoolean("setup", true).apply(); return; }
        new android.app.AlertDialog.Builder(this).setTitle("권한을 한 번에 받겠습니다").setCancelable(false)
            .setMessage("카메라: 앞에 있는 사람과 물체를 봅니다. 꼭 필요합니다.\n마이크: 음성 질문과 통역에 씁니다.\n위치: 감지 기록에 GPS 위치를 남기도록 고른 때에만 씁니다.\n알림: 다른 앱을 쓰는 동안 안내 중임을 보여 줍니다.\n근처 기기: 스마트 글라스를 블루투스와 Wi-Fi로 연결합니다.\n다른 앱 위에 표시: 플로팅 창에 씁니다.\n\n다음을 누르면 차례로 묻습니다. 거부해도 앱은 열리고, 그 기능만 쓸 수 없습니다.")
            .setPositiveButton("다음", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) { askAll(); } }).show();
    }
    private void askAll() {
        List<String> p = new ArrayList<String>();
        if (!has(Manifest.permission.CAMERA)) p.add(Manifest.permission.CAMERA); if (!has(Manifest.permission.RECORD_AUDIO)) p.add(Manifest.permission.RECORD_AUDIO);
        if (!Records.allowed(this)) { p.add(Manifest.permission.ACCESS_FINE_LOCATION); p.add(Manifest.permission.ACCESS_COARSE_LOCATION); }
        if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS)) p.add(Manifest.permission.POST_NOTIFICATIONS);
        for (String x : near()) if (!p.contains(x)) p.add(x);
        if (p.isEmpty()) askedAll(); else requestPermissions(p.toArray(new String[0]), 7);
    }
    private void askedAll() {
        sp.edit().putBoolean("setup", true).apply();
        if (Settings.canDrawOverlays(this)) { permitted(); return; }
        new android.app.AlertDialog.Builder(this).setTitle("마지막 권한입니다").setCancelable(false)
            .setMessage("플로팅 창을 쓰려면 다음 화면에서 'eye4u'를 찾아 '다른 앱 위에 표시'를 켜고 뒤로 돌아오세요." + (Build.VERSION.SDK_INT >= 35 ? "\n\n스위치가 흐리거나 '제한된 설정'이라고 나오면 휴대폰 설정, 애플리케이션, eye4u로 가서 오른쪽 위 점 세 개를 누르고 '제한된 설정 허용'을 고른 뒤 다시 켜 주세요." : ""))
            .setPositiveButton("설정 열기", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) {
                try { overlayTrip = true; startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); } catch (RuntimeException e) { overlayTrip = false; permitted(); } } })
            .setNegativeButton("나중에", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) { permitted(); } }).show();
    }
    /** 결과를 말로 알린다 */
    private void permitted() {
        final List<String> m = missing(); records.used("권한", m.isEmpty() ? "모두 허용" : "꺼짐: " + join(m));
        if (m.isEmpty()) { reply("", "권한을 모두 허용했습니다. " + (pipe == null ? "시작을 누르면 앞을 안내합니다" : "")); return; }
        reply("", (has(Manifest.permission.CAMERA) ? "" : "카메라 권한이 없어 앞을 볼 수 없습니다. ") + "아직 꺼진 권한은 " + join(m) + "입니다. 설정의 권한 확인에서 다시 켤 수 있습니다");
        if (manual && !(m.size() == 1 && m.get(0).equals("다른 앱 위에 표시")))
            new android.app.AlertDialog.Builder(this).setTitle("꺼진 권한: " + join(m)).setMessage("묻는 창이 더 나오지 않으면 다음 화면에서 '권한'을 눌러 직접 허용해 주세요.")
                .setPositiveButton("설정 열기", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } })
                .setNegativeButton("닫기", null).show();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private static GradientDrawable round(int color, float r) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(r); return g; }

    private Button small() { Button b = new Button(this); b.setAllCaps(false); b.setTextSize(18); b.setTextColor(0xFFE8EDF2); b.setBackground(round(0xFF26303A, dp(12))); b.setMinHeight(dp(56)); return b; }

    private void build() {
        final LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(0xFF101418);
        root.setPadding(dp(16), dp(16), dp(16), dp(16));
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View v, WindowInsets i) {
                v.setPadding(dp(16), dp(16) + i.getSystemWindowInsetTop(), dp(16), dp(16) + i.getSystemWindowInsetBottom()); return i; } });

        dirMode = Math.max(0, Math.min(2, sp.getInt("dir", 0))); tickOn = sp.getBoolean("tick", true);
        device = small(); device.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { choose(); } });
        set = small(); set.setText("설정"); set.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { settings(); } }); set.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) { askServer(); return true; } });
        LinearLayout top = new LinearLayout(this);
        LinearLayout.LayoutParams t1 = new LinearLayout.LayoutParams(0, -1, 2), t2 = new LinearLayout.LayoutParams(0, -1, 1); t2.leftMargin = dp(8);
        topRow = top;
        view = small(); view.setPadding(0, 0, 0, 0); view.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { screen(!screen); } });
        LinearLayout.LayoutParams t3 = new LinearLayout.LayoutParams(0, -1, 1.4f); t3.leftMargin = dp(8);
        top.addView(device, t1); top.addView(view, t3); top.addView(set, t2); root.addView(top, new LinearLayout.LayoutParams(-1, -2));

        pic = new PictureView(this);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, 0, 1); pl.setMargins(0, dp(12), 0, dp(12));
        root.addView(pic, pl); seeing();
        pic.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { wide = !wide; topRow.setVisibility(wide ? View.GONE : View.VISIBLE); midRow.setVisibility(wide ? View.GONE : View.VISIBLE); info.setVisibility(wide ? View.GONE : View.VISIBLE); } });

        said = new TextView(this); said.setTextSize(26); said.setTypeface(Typeface.DEFAULT_BOLD); said.setTextColor(0xFFFFFFFF);
        said.setMinLines(2); said.setMaxLines(6); said.setMovementMethod(new android.text.method.ScrollingMovementMethod()); said.setGravity(Gravity.CENTER_VERTICAL); said.setText("시작을 누르면 앞을 안내합니다");
        root.addView(said, new LinearLayout.LayoutParams(-1, -2));

        info = new TextView(this); info.setTextSize(15); info.setTextColor(0xFFA9B6C2); info.setText(" ");
        info.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(info, new LinearLayout.LayoutParams(-1, -2));

        read = small(); read.setTextSize(19); read.setPadding(0, 0, 0, 0); read.setMinHeight(dp(76)); read.setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
            if (reading || looking) stopReading("읽기를 멈췄습니다"); else look(Command.READ, ""); } });
        draw = small(); draw.setTextSize(19); draw.setPadding(0, 0, 0, 0); draw.setText("그림 설명"); draw.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { look(Command.DESCRIBE, ""); } });
        inter = small(); inter.setTextSize(19); inter.setPadding(0, 0, 0, 0); inter.setText("통역"); inter.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { interpret(-1); } });
        LinearLayout mid = new LinearLayout(this);
        LinearLayout.LayoutParams m1 = new LinearLayout.LayoutParams(0, -1, 1), m2 = new LinearLayout.LayoutParams(0, -1, 1); m2.leftMargin = dp(8);
        LinearLayout.LayoutParams m3 = new LinearLayout.LayoutParams(0, -1, 1); m3.leftMargin = dp(8);
        mid.addView(read, m1); mid.addView(draw, m2); mid.addView(inter, m3);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-1, -2); ml.topMargin = dp(8); root.addView(mid, ml); midRow = mid;

        go = new Button(this); go.setAllCaps(false); go.setTextSize(30); go.setTypeface(Typeface.DEFAULT_BOLD); go.setMinHeight(dp(112));
        go.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (pipe == null || !pipe.guiding()) begin(); else { seek.clear(); only.clear(); end("안내를 멈췄습니다"); } } });
        ask = new Button(this); ask.setAllCaps(false); ask.setTextSize(26); ask.setTypeface(Typeface.DEFAULT_BOLD); ask.setMinHeight(dp(112));
        ask.setTextColor(0xFF101418); ask.setBackground(round(0xFF7FD6FF, dp(16)));
        ask.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { question(); } });
        LinearLayout row = new LinearLayout(this);
        LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(0, -1, 1), g = new LinearLayout.LayoutParams(0, -1, 1); a.leftMargin = dp(12);
        row.addView(go, g); row.addView(ask, a);
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(-1, -2); gl.topMargin = dp(12);
        root.addView(row, gl);
        base = root; setContentView(root); layout(); refresh();
    }

    // ---------- 음성 모드(기본)와 화면 모드 ----------
    /** 카메라 화면을 보여 줄 것인가. 앱을 열면 언제나 음성 모드로 시작한다 */
    private boolean screen; private LinearLayout base; private boolean dark, swallow, darkTold;
    private void layout() {
        pic.setVisibility(screen ? View.VISIBLE : View.GONE); if (!screen) { pic.clear(); wide = false; topRow.setVisibility(View.VISIBLE); midRow.setVisibility(View.VISIBLE); }
        info.setVisibility(screen ? View.VISIBLE : View.GONE); view.setText(screen ? "화면 끄기" : "화면 켜기"); said.setMaxLines(screen ? 6 : 12);
        said.setLayoutParams(screen ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(-1, 0, 1));
    }
    private void screen(boolean on) {
        screen = on; layout(); if (pipe != null && visible) pipe.preview = on; records.used("화면 모드", on ? "화면" : "음성"); wake();
        reply("", on ? "카메라 화면을 켰습니다. 배터리를 더 씁니다" : "음성으로만 안내합니다");
    }
    private final Runnable dim = new Runnable() { public void run() {
        if (screen || !visible || pipe == null || !pipe.guiding() || looking || reading || ears.on() || asking != 0 || talk.open() || !hasWindowFocus()) { if (visible && !screen && pipe != null) main.postDelayed(this, DIM_MS); return; }
        dark = true; bright(0.01f); base.setForeground(new android.graphics.drawable.ColorDrawable(0xFF000000));
        if (!darkTold && !voice.answering()) { darkTold = true; voice.say("배터리를 아끼려고 화면을 검게 했습니다. 안내는 계속합니다. 화면을 한 번 누르면 버튼이 나옵니다"); }
    } };
    private static final long DIM_MS = 20000;
    /** 검은 화면에서 창이 뜨면 화면을 되돌린다 */
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (!f && dark) wake(); }
    private void bright(float b) { WindowManager.LayoutParams p = getWindow().getAttributes(); p.screenBrightness = b; getWindow().setAttributes(p); }
    /** 검은 화면을 걷고, 만지지 않는 시간을 다시 센다 */
    private void wake() {
        main.removeCallbacks(dim); if (dark) { dark = false; bright(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE); base.setForeground(null); }
        if (!screen && visible && pipe != null && pipe.guiding()) main.postDelayed(dim, DIM_MS);
    }
    /** 검은 화면에서 첫 손길은 화면만 깨운다. 주머니나 손바닥에 스쳐 안내가 멈추지 않게 한다 */
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) {
        if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) { swallow = dark; wake(); }
        return swallow || super.dispatchTouchEvent(e);
    }

    private void refresh() {
        boolean on = pipe != null && pipe.guiding();
        read.setText(looking ? "취소" : reading ? "읽기 멈춤" : "글자 읽기"); draw.setEnabled(!looking && !reading); draw.setAlpha(looking || reading ? 0.45f : 1f);
        ask.setText(ears.on() ? "듣는 중" : "물어보기"); panel.listening(ears.on());
        go.setText(on ? "멈춤" : "시작"); go.setTextColor(on ? 0xFFFFFFFF : 0xFF101418);
        go.setBackground(round(on ? 0xFFB3261E : 0xFFFFD54A, dp(16)));
        device.setText(deviceLabel()); device.setEnabled(!on && !looking);
        if (on || looking || reading) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        main.removeCallbacks(statusTick); if (glasses() && (pipe != null || kr.eye4u.source.HeyCyanSource.connected(this))) main.postDelayed(statusTick, 2500);
    }
    /** 기기 버튼에 안경 연결 상태와 배터리를 보여 준다 */
    private String deviceLabel() {
        if (profiles.isEmpty()) return "기종 없음";
        if (!glasses()) return "기기: " + profiles.get(chosen).name;
        String nm = sp.getString("glassesName", "안경"); if (nm.length() > 14) nm = nm.substring(0, 14);
        if (kr.eye4u.source.HeyCyanSource.connected(this)) { int b = kr.eye4u.source.HeyCyanSource.batteryPct(this); return "기기: " + nm + " · 연결됨" + (b >= 0 ? " · 배터리 " + b + "%" : ""); }
        return "기기: " + nm + (pipe != null ? " · 연결 중" : "");
    }
    private final Runnable statusTick = new Runnable() { public void run() { if (!visible) return; device.setText(deviceLabel()); if (glasses() && (pipe != null || kr.eye4u.source.HeyCyanSource.connected(MainActivity.this))) main.postDelayed(this, 2500); } };

    private void choose() {
        String[] n = new String[profiles.size()];
        for (int i = 0; i < n.length; i++) n[i] = profiles.get(i).name + (profiles.get(i).ready() ? "" : " (준비 중)");
        new android.app.AlertDialog.Builder(this).setTitle("사용 기기").setItems(n, new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int w) {
                Profile p = profiles.get(w);
                if (p.ready()) { chosen = w; sp.edit().putString("device", p.family).apply(); refresh(); if (glasses()) find(null); else reply("", "휴대폰 카메라를 씁니다"); } else { onSaid(p.name + "는 아직 준비 중입니다. " + p.note); voice.say(said.getText().toString()); }
            } }).show();
    }

    // ---------- 스마트 글라스 고르기 ----------
    private boolean glasses() { return !profiles.isEmpty() && profiles.get(chosen).family.equals("heycyan"); }
    /** 안경 연결에 필요하지만 아직 허용하지 않은 권한 */
    private List<String> near() {
        List<String> p = new ArrayList<String>(), a = new ArrayList<String>();
        if (Build.VERSION.SDK_INT >= 31) { a.add(Manifest.permission.BLUETOOTH_SCAN); a.add(Manifest.permission.BLUETOOTH_CONNECT); }
        if (Build.VERSION.SDK_INT >= 33) a.add(Manifest.permission.NEARBY_WIFI_DEVICES); else a.add(Manifest.permission.ACCESS_FINE_LOCATION);
        for (String x : a) if (!has(x)) p.add(x); return p;
    }
    private Runnable afterNear;
    /** 쓸 카메라의 준비가 끝났는가. 아니면 필요한 것을 묻고, 되면 next를 이어서 한다 */
    private boolean cameraReady(Runnable next) {
        if (!glasses()) return true;
        if (!near().isEmpty()) { afterNear = next; requestPermissions(near().toArray(new String[0]), 8); return false; }
        if (kr.eye4u.source.HeyCyanSource.saved(this).isEmpty()) { if (visible) find(next); else reply("", "앱을 열어 안경을 먼저 골라 주세요"); return false; }
        return true;
    }
    private void find(final Runnable next) {
        if (!near().isEmpty()) { afterNear = new Runnable() { public void run() { find(next); } }; requestPermissions(near().toArray(new String[0]), 8); return; }
        android.bluetooth.BluetoothManager bm = (android.bluetooth.BluetoothManager) getSystemService(BLUETOOTH_SERVICE); final android.bluetooth.BluetoothAdapter a = bm == null ? null : bm.getAdapter();
        if (a == null) { reply("", "이 휴대폰은 블루투스를 쓸 수 없습니다"); return; }
        if (!a.isEnabled()) { reply("", "블루투스를 켠 뒤 다시 골라 주세요"); try { startActivity(new Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE)); } catch (RuntimeException ignored) { } return; }
        final List<String> macs = new ArrayList<String>(), sure = new ArrayList<String>(); final android.widget.ArrayAdapter<String> names = new android.widget.ArrayAdapter<String>(this, android.R.layout.simple_list_item_1);
        try { for (android.bluetooth.BluetoothDevice d : a.getBondedDevices()) if (d.getName() != null) { macs.add(d.getAddress()); names.add(d.getName() + " (등록된 기기)"); } } catch (RuntimeException ignored) { }
        final android.bluetooth.le.BluetoothLeScanner sc = a.getBluetoothLeScanner(); final boolean[] done = {false};
        final android.bluetooth.le.ScanCallback cb = new android.bluetooth.le.ScanCallback() { @Override public void onScanResult(int t, android.bluetooth.le.ScanResult r) {
            android.bluetooth.le.ScanRecord q = r.getScanRecord(); String n = q == null ? null : q.getDeviceName(); try { if (n == null) n = r.getDevice().getName(); } catch (RuntimeException ignored) { } String m = r.getDevice().getAddress();
            boolean yes = q != null && q.getServiceUuids() != null && q.getServiceUuids().contains(android.os.ParcelUuid.fromString(kr.eye4u.source.Cyan.SERVICE)); if (yes && !sure.contains(m)) sure.add(m);
            if (done[0] || macs.contains(m) || n == null && !yes) return; macs.add(m); names.add((n == null ? "이름 없는 안경" : n) + (yes ? " (안경)" : ""));
        } };
        final android.app.AlertDialog[] box = {null};
        final Runnable close = new Runnable() { public void run() { if (done[0]) return; done[0] = true; try { if (sc != null) sc.stopScan(cb); } catch (RuntimeException ignored) { } if (box[0] != null) box[0].dismiss(); } };
        final Runnable[] take = {null}; final String[] pickMac = {null};
        take[0] = new Runnable() { public void run() {
            if (done[0]) return; close.run(); int i = macs.indexOf(pickMac[0]); String n = i < 0 ? "안경" : names.getItem(i).replaceAll(" \\(.*\\)$", ""); sp.edit().putString("glasses", pickMac[0]).putString("glassesName", n).apply(); records.used("안경", "선택: " + n);
            if (next != null) next.run(); else reply("", n + "을 골랐습니다. 시작이나 물어보기를 누르면 안경 카메라를 씁니다"); } };
        box[0] = new android.app.AlertDialog.Builder(this).setTitle("내 안경을 고르세요").setAdapter(names, new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) { pickMac[0] = macs.get(w); take[0].run(); } })
            .setNegativeButton("닫기", null).setOnDismissListener(new android.content.DialogInterface.OnDismissListener() { public void onDismiss(android.content.DialogInterface d) { close.run(); } }).show();
        reply("", "안경을 찾는 중입니다. 안경을 켜고, HeyCyan 앱은 완전히 닫아 주세요. 목록에서 안경 이름을 누르세요");
        try { if (sc != null) sc.startScan(null, new android.bluetooth.le.ScanSettings.Builder().setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb); } catch (RuntimeException ignored) { }
        // 안경이라고 스스로 알리는 기기가 하나뿐이면 목록을 읽지 않아도 되게 고른다
        main.postDelayed(new Runnable() { public void run() { if (!done[0] && sure.size() == 1) { pickMac[0] = sure.get(0); take[0].run(); } } }, 9000); main.postDelayed(new Runnable() { public void run() { try { if (!done[0] && sc != null) sc.stopScan(cb); } catch (RuntimeException ignored) { } } }, 30000);
    }

    /** 물어보기 버튼 또는 음량 버튼 길게 누르기 */
    void question() {
        if (!visible && !(pipe != null && GuideService.running())) return;
        if (ears.on()) { ears.cancel(); onSaid("듣기를 취소했습니다"); back(); refresh(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { if (!visible) { reply("", "마이크를 쓰려면 앱을 열어 물어보기를 한 번 눌러 허용해 주세요"); return; } requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2); return; }
        if (looking) stopReading(null);
        main.removeCallbacks(readGuard); voice.hush(); reading = false;
        ears.listen(new Ears.Heard() {
            public void onReady() { said.setText("말씀하세요"); voice.ready(); }
            public void onText(String s) { command(s); }
            public void onFail(String why) { back(); if (asking == CONSENT) consented(-1); else if (asking != 0) answered(-1); else reply("", why); }
        });
        if (ears.on()) said.setText("듣는 중입니다");
        refresh();
    }
    private void command(final String s) {
        if (asking == CONSENT) {      // 동의를 묻는 중이라도 긴급한 말이 먼저다
            int u = Command.of(s); if (u == Command.FIRE || u == Command.HELP) { asking = 0; then = otherwise = null; records.used("말한 명령", s); emergency(u == Command.FIRE); return; }
            consented(Command.yes(s)); return; }
        if (asking != 0) { answered(Command.yes(s)); return; }
        records.used("말한 명령", s);
        int k = Command.of(s);
        if (k == Command.FIRE || k == Command.HELP) { emergency(k == Command.FIRE); return; }
        if (k == Command.LIGHT_ON || k == Command.LIGHT_OFF) { sp.edit().putInt("torch", k == Command.LIGHT_ON ? 1 : 2).apply(); seeing(); back(); reply("", k == Command.LIGHT_ON ? (pipe == null ? "안내를 시작하면 손전등을 켭니다" : "손전등을 켭니다") : "손전등을 끕니다. 자동으로 되돌리려면 설정에서 바꿔 주세요"); return; }
        if (k == Command.SCREEN_ON || k == Command.SCREEN_OFF) { back(); screen(k == Command.SCREEN_ON); return; }
        if (k == Command.READ || k == Command.DESCRIBE) { look(k, k == Command.DESCRIBE ? s : ""); return; }
        if (k == Command.INTERPRET) { back(); interpret(Command.language(s)); return; }
        if (k == Command.CONTINUE) { if (page.isEmpty()) { back(); reply("", "이어서 읽을 글이 없습니다"); } else readFrom(at); return; }
        if (k == Command.STOP) { boolean had = !seek.isEmpty(); if (had) applyTask(new ArrayList<String>(), only); back(); reply("", had ? "찾기를 멈췄습니다" : "멈췄습니다"); return; }
        Task t = Task.of(s);
        if (t != null && t.unknown == null) { back(); doTask(t, ""); return; }
        if (t != null && kr.eye4u.engine.Wide.NAMES.contains(t.unknown)) { asked = null; backup = true; look(Command.SEE, s); return; }
        if (t != null && !canAsk()) { back(); reply("", "그것은 아직 실시간으로 찾지 못합니다. 의자, 컵, 휴대폰, 가방 같은 물건을 찾을 수 있습니다"); return; }
        if (canAsk() && (t != null || !Answer.simple(s))) { backup = false; asked = pipe == null ? null : pipe.scene(); look(Command.FREE, s); return; }
        // 실시간 인식(58종)은 빠르지만 거칠다. 물으면 언제나 사진을 찍어 365종 모델로 본다. 안내가 꺼져 있어도 한 번 본다
        if (Answer.eyes(s)) { asked = null; backup = true; look(Command.SEE, s); return; }
        boolean was = pipe != null && pipe.paused(); back();
        // 쉬던 안내를 막 다시 켰으면 새 영상이 들어온 뒤에 답한다
        if (was) main.postDelayed(new Runnable() { public void run() { tell(s); } }, 1300); else tell(s);
    }
    private void tell(String s) {
        if (pipe != null && pipe.scene() == null) { reply("", "아직 준비 중입니다. 잠시 뒤 다시 물어보세요"); return; }
        String a = Answer.to(s, pipe == null ? null : pipe.scene(), SystemClock.elapsedRealtime(), Calendar.getInstance(), dirMode, lastSaid);
        if (pipe != null && pipe.poor() && pipe.scene() != null && !a.startsWith("지금은") && !a.startsWith("오늘은")) a += ". 지금은 잘 안 보여서 놓친 것이 있을 수 있습니다";
        reply("질문: " + s + "\n", a);
    }

    // ---------- 글자 읽기 · 그림 설명 ----------
    /** 중계 서버 주소. 배포판은 assets/ai.json에 넣고, 시험할 때는 설정 버튼을 길게 눌러 넣는다 */
    private String server() {
        String t = sp.getString("server", ""); if (!t.isEmpty()) return t;
        try { return new org.json.JSONObject(new String(Profile.asset(this, "ai.json"), "UTF-8")).optString("server"); } catch (Exception e) { return ""; }
    }
    /** 하루 횟수를 세는 데만 쓰는 임의 번호. 이름, 전화번호, 기기 정보와 관계없다 */
    private String id() { String i = sp.getString("id", ""); if (i.isEmpty()) { i = java.util.UUID.randomUUID().toString(); sp.edit().putString("id", i).apply(); } return i; }
    private boolean ai() { return !server().isEmpty() && sp.getInt("ai", 0) == 1; }
    /** AI에 물을 수 있거나, 써도 되는지 아직 묻지 않았다 */
    private boolean canAsk() { return !server().isEmpty() && sp.getInt("ai", 0) != 2; }

    // ---------- 인터넷 AI 사용 동의: 처음 한 번만 묻는다 ----------
    private static final int CONSENT = 100; private Runnable then, otherwise;
    private static final String AGREE = "인터넷 AI는 사진 한 장과 질문을, 통역은 말한 내용을 글로 eye4u 서버의 Cloudflare AI로 보냅니다. 사진과 질문은 저장하지 않고, AI 학습에도 쓰지 않습니다. 얼굴, 신분증, 통장, 처방전은 찍지 말아 주세요. 미성년자는 보호자의 동의가 필요합니다.";
    /** 동의했으면 바로 go, 아니면 묻고 나서 go 또는 no */
    private void withAi(Runnable go, Runnable no) {
        wake();
        if (ai()) { go.run(); return; }
        if (server().isEmpty()) { back(); reply("", "이 기능은 AI 서버가 있어야 합니다. 설정 버튼을 길게 눌러 서버 주소를 넣어 주세요. 앞에 뭐 있어, 글자 읽기, 그림 설명은 지금 휴대폰 안에서 됩니다"); return; }
        if (asking != 0) return; then = go; otherwise = no; asking = CONSENT; back();
        if (visible) {
            if (alert != null) alert.dismiss();
            alert = new android.app.AlertDialog.Builder(this).setTitle("인터넷 AI를 쓸까요?").setMessage(AGREE + "\n\n설정에서 언제든 끌 수 있습니다.").setCancelable(false)
                .setPositiveButton("동의하고 쓰기", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) { ears.cancel(); consented(1); } })
                .setNegativeButton("쓰지 않기", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) { ears.cancel(); consented(0); } }).create(); alert.show();
        }
        reply("", AGREE + " 동의하시면 네, 아니면 아니요라고 말씀하세요");
        main.postDelayed(new Runnable() { int n; public void run() {
            if (asking != CONSENT) return; if (voice.answering() && n++ < 250) { main.postDelayed(this, 200); return; } if (!ears.on()) question(); } }, 800);
    }
    /** 대답을 못 들었으면 동의로 치지 않고, 다음에 다시 묻는다 */
    private void consented(int yes) {
        if (asking != CONSENT) return; asking = 0; if (alert != null) alert.dismiss(); voice.hush();
        if (yes >= 0) sp.edit().putInt("ai", yes == 1 ? 1 : 2).apply(); records.used("인터넷 AI", yes == 1 ? "동의" : yes == 0 ? "동의하지 않음" : "대답을 듣지 못함");
        Runnable r = yes == 1 ? then : otherwise; then = otherwise = null; if (r != null) r.run(); else back(); refresh();
    }
    private void look(int kind, String question) {
        if (looking) return;
        if (!voice.ok()) { onSaid("음성이 준비되지 않았습니다"); voice.alarm(); return; }
        if (kind == Command.DESCRIBE && server().isEmpty() && !question.contains("번역")) { asked = null; backup = true; look(Command.SEE, "앞에 뭐 있어"); return; }      // 서버가 없으면 폰 안에서 본 것을 말한다
        if ((kind == Command.DESCRIBE || kind == Command.FREE) && !ai()) {
            final int k = kind; final String q = question;
            withAi(new Runnable() { public void run() { look(k, q); } }, new Runnable() { public void run() {
                if (k == Command.FREE && Answer.eyes(q)) { asked = null; backup = true; look(Command.SEE, q); } else { back(); reply("", "인터넷 AI 없이는 답할 수 없습니다. 앞에 뭐 있어, 글자 읽어줘는 쓸 수 있습니다. AI는 설정에서 켤 수 있습니다"); } } }); return; }
        final int again = kind; final String same = question; if (!cameraReady(new Runnable() { public void run() { look(again, same); } })) return;
        if (!glasses() && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { pendKind = kind; pendAsk = question; requestPermissions(new String[]{Manifest.permission.CAMERA}, 3); return; }
        if (profiles.isEmpty()) return;
        main.removeCallbacks(readGuard); voice.hush(); reading = false; looking = true;
        String what = kind == Command.READ ? "글자를 읽겠습니다. " : "살펴보겠습니다. ";
        String s = kind == Command.SEE ? "자세히 보겠습니다. 잠시 멈춰 서 주세요" : what + (pipe != null ? "앞 안내를 잠시 쉽니다. 멈춰 서 주세요" : "움직이지 말고 들어 주세요");
        voice.say(s); said.setText(s);
        if (pipe == null) { pipe = new Pipeline(this, profiles.get(chosen), voice, this); pipe.preview = screen; seeing(); pipe.dirMode(dirMode); pipe.startOnce(kind, question); } else pipe.look(kind, question);
        main.removeCallbacks(waiting); main.postDelayed(waiting, 5000); refresh();
    }
    private final Runnable waiting = new Runnable() { public void run() { if (looking) { voice.tick(); main.postDelayed(this, 1500); } } };

    @Override public void onLooked(int kind, final String question, List<String> r, String fail) {
        if (!looking) return;
        if (pipe != null && !pipe.guiding()) { pipe.stop(); pipe = null; }      // 한 번 보기는 카메라를 바로 끈다
        if (fail != null) { looking = noAi = false; back(); reply("", fail); return; }
        if (kind == Command.READ) { records.used("글자 읽기", r.size() + "문장 (내용은 저장하지 않음)"); looking = false; page = r; readFrom(0); return; }
        if (kind == Command.SEE) {
            String a = r.get(0); if (a.isEmpty() && ai() && !noAi) { freeAnswer(r.get(1), question); return; }      // 폰만으로 모르면 AI에 묻는다
            looking = false; noAi = false; back();
            reply("질문: " + question + "\n", a.isEmpty() ? NOTHING : a); return;
        }
        if (kind == Command.FREE) { freeAnswer(r.get(0), question); return; }
        final String jpg = r.get(0), k = server(), me = id(); final int my = ++askNo;
        new Thread(new Runnable() { public void run() {
            String t = null, bad = null;
            try { t = PictureAi.describe(k, me, jpg, question); }
            catch (PictureAi.Problem p) { bad = p.getMessage(); } catch (Exception e) { bad = "그림을 설명하지 못했습니다"; }
            final String text = t, why = bad;
            main.post(new Runnable() { public void run() {
                if (my != askNo || !looking) return;
                looking = false;
                if (why != null) { back(); reply("", why); return; }
                page = new ArrayList<String>(); for (String x : text.split("(?<=[.?!])\\s+")) if (!x.trim().isEmpty()) page.add(x.trim());
                page.add("AI 설명이라 틀릴 수 있습니다"); readFrom(0);
            } });
        } }).start();
    }
    private int askNo;

    // ---------- 자유 질문 ----------
    private List<String> seek = new ArrayList<String>(), only = new ArrayList<String>();
    private final List<String> history = new ArrayList<String>(); private long historyAt; private boolean warnedAi;
    private void applyTask(List<String> s, List<String> o) { seek = new ArrayList<String>(s); only = new ArrayList<String>(o); if (pipe != null && pipe.guiding()) pipe.task(seek, only); }

    private void freeAnswer(final String jpg, final String q) {
        final String k = server(), me = id(), seen = Answer.brief(asked, SystemClock.elapsedRealtime()); final int my = ++askNo;
        if (SystemClock.elapsedRealtime() - historyAt > 180000) history.clear();
        final StringBuilder h = new StringBuilder(); for (String x : history) h.append(x).append('\n');
        final String names = android.text.TextUtils.join(", ", kr.eye4u.engine.Labels.names()), now = new java.text.SimpleDateFormat("yyyy년 M월 d일 EEEE a h시 m분", java.util.Locale.KOREAN).format(new java.util.Date());
        new Thread(new Runnable() { public void run() {
            PictureAi.Reply a = null; String bad = null;
            try { a = PictureAi.ask(k, me, jpg, q, names, seen, h.toString(), now); }
            catch (PictureAi.Problem p) { bad = p.getMessage(); } catch (Exception e) { bad = "답을 받지 못했습니다"; }
            final PictureAi.Reply r = a; final String why = bad;
            main.post(new Runnable() { public void run() {
                if (my != askNo || !looking) return;
                looking = false;
                if (why != null && !backup && Answer.eyes(q)) {      // 인터넷이 안 되거나 한도가 찼으면 폰 안의 인식으로 답한다
                    records.used("AI 실패", why); back(); asked = null; noAi = backup = true; look(Command.SEE, q); String s = why + ". 휴대폰으로 살펴보겠습니다. 잠시 멈춰 서 주세요"; voice.say(s); said.setText(s); return; }
                if (why != null) { back(); reply("", backup ? NOTHING + ". 인터넷 AI에도 물었지만 실패했습니다. " + why : why + ". 앞에 뭐 있어 같은 간단한 질문은 인터넷 없이도 됩니다"); return; }
                List<String> s = Task.known(r.seek), o = Task.known(r.only); Task t = null;
                if (r.normal || !s.isEmpty() || !o.isEmpty()) { t = new Task(); if (!s.isEmpty()) t.seek.addAll(s.size() > 1 && !s.contains("자동차") ? s.subList(0, 1) : s); else if (!o.isEmpty()) t.only.addAll(o); else t.normal = true; }
                if (!r.say.isEmpty()) { records.used("AI 답변", r.say); history.add("사용자: " + q); history.add("비서: " + r.say); while (history.size() > 6) history.remove(0); historyAt = SystemClock.elapsedRealtime(); }
                if (t != null) { back(); doTask(t, r.say); return; }
                page = new ArrayList<String>(); for (String x : r.say.split("(?<=[.?!])\\s+")) if (!x.trim().isEmpty()) page.add(x.trim());
                if (page.isEmpty()) { back(); reply("", "AI의 답을 이해하지 못했습니다. 다시 물어보세요"); return; }
                if (!warnedAi) { warnedAi = true; page.add("AI의 답은 틀릴 수 있습니다"); }
                readFrom(0);
            } });
        } }).start();
    }
    /** 실시간 인식이 할 일을 바꾼다. 꺼져 있으면 안내를 켠다 */
    private void doTask(Task t, String first) {
        applyTask(t.seek, t.only); String s = (first.isEmpty() ? "" : first + " ") + t.speech();
        if (pipe == null && !t.normal) { begin(); if (pipe != null) { said.setText(s); voice.answer(s); } } else reply("", s);
    }
    private static final String NOTHING = "자세히 봤지만 이름을 아는 것이 없습니다. 카메라를 천천히 옆이나 아래로 돌려 다시 물어보세요";
    private boolean noAi;         // 방금 AI에 실패해 이번에는 폰으로만 답한다
    private boolean backup;       // 폰이 못 알아봐서 AI에 대신 물은 경우
    private kr.eye4u.engine.Scene asked;

    private void readFrom(int from) {
        if (pipe != null) pipe.pause();
        reading = true; at = from; refresh(); guard(page.get(from)); said.setText(page.get(from)); said.scrollTo(0, 0);
        voice.read(page, from, new Voice.Reading() {
            public void onSentence(int i) { at = i; said.setText(page.get(i)); said.scrollTo(0, 0); guard(page.get(i)); }
            public void onEnd() { main.removeCallbacks(readGuard); reading = false; at = 0; boolean g = pipe != null; back(); if (g) voice.say("다 읽었습니다. 앞 안내를 다시 시작합니다"); else voice.say("다 읽었습니다"); refresh(); }
        });
    }
    /** 음성 엔진이 멈춰도 앞 안내가 계속 쉬는 일이 없게 한다 */
    private final Runnable readGuard = new Runnable() { public void run() { if (reading) stopReading("읽기가 멈췄습니다"); } };
    private void guard(String s) { main.removeCallbacks(readGuard); main.postDelayed(readGuard, 8000 + s.length() * 350L); }

    private void stopReading(String msg) {
        main.removeCallbacks(readGuard); askNo++; looking = false; reading = false; voice.hush();
        if (pipe != null && !pipe.guiding()) { pipe.stop(); pipe = null; }
        boolean g = pipe != null; if (msg != null) { back(); String s = msg + (g ? ". 앞 안내를 다시 시작합니다" : ""); voice.say(s); said.setText(s); }
        refresh();
    }
    /** 쉬고 있던 앞 안내를 다시 켠다 */
    private void back() { if (pipe != null && pipe.guiding() && pipe.paused()) pipe.resume(); }

    /** 안경 종류와 관계없이 쓰는 대화 통역. language가 음수면 지난번 언어 */
    private void interpret(int language) {
        if (!visible) { reply("", "통역은 앱을 열어서 써 주세요"); return; }
        final int lang0 = language;
        if (!server().isEmpty()) {
            if (!ai()) { withAi(new Runnable() { public void run() { interpret(lang0); } }, new Runnable() { public void run() { back(); reply("", "통역은 인터넷 AI가 있어야 합니다. 설정에서 켤 수 있습니다"); } }); return; }
        } else if (sp.getInt("freeTalk", 0) != 1) { freeTalkConsent(new Runnable() { public void run() { interpret(lang0); } }); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { pendKind = language; requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 4); return; }
        if (looking || reading) { stopReading(null); back(); }
        ears.cancel(); if (language < 0) language = sp.getInt("lang", 0); sp.edit().putInt("lang", language).apply();
        if (pipe != null) pipe.conversation(true);
        records.used("통역", Command.LANG[language][0] + (server().isEmpty() ? " (무료 번역, 대화 내용은 저장 안 함)" : " (대화 내용은 저장하지 않음)"));
        if (glasses()) bt.start(new BtAudio.Mode() { public void comms(boolean on) { voice.comms(on); } });      // 통역도 안경 스피커·마이크로
        talk.show(language, pipe != null && pipe.guiding()); refresh();
    }
    /** 서버 없이 쓰는 무료 번역에 대한 한 번만 묻는 동의 */
    private void freeTalkConsent(final Runnable then) {
        new android.app.AlertDialog.Builder(this).setTitle("통역 안내")
            .setMessage("통역은 말한 내용을 글자로 바꿔 무료 번역 서비스(MyMemory, 해외 서버)로 보냅니다. 가입·저장은 없지만 글자는 외부로 나갑니다.\n\n하루 사용량에 한도가 있고, 더 정확한 번역을 원하면 설정에서 AI 서버 주소를 넣을 수 있습니다. 얼굴·신분증·통장 같은 민감한 내용은 말하지 말아 주세요.")
            .setPositiveButton("동의하고 쓰기", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) { sp.edit().putInt("freeTalk", 1).apply(); then.run(); } })
            .setNegativeButton("취소", null).show();
    }

    private void pick(String title, final String[] n, final String name) {
        new android.app.AlertDialog.Builder(this).setTitle(title).setItems(n, new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) {
            sp.edit().putInt(name, w).apply(); seeing(); reply("", title(name) + n[w]); } }).show();
    }
    private static String title(String name) { return name.equals("torch") ? "손전등, " : name.equals("mark") ? "물체 표시, " : "화면 표시, "; }
    /** 손전등과 저시력 화면 설정을 적용한다 */
    private void seeing() { int s = sp.getInt("show", 0); pic.big(s != 0); PictureView.outline = sp.getInt("mark", 0) == 0; pic.invalidate(); if (pipe != null) { pipe.outline = PictureView.outline; pipe.torchMode(sp.getInt("torch", 0)); pipe.show = s; } }

    private int asking;      // 0 아님, Command.FIRE 또는 HELP: 119 화면을 열지 되묻는 중
    /** 긴급: 먼저 119 화면을 열지 되묻는다. 전화는 사용자가 통화 버튼을 눌러야만 걸린다 */
    private void emergency(boolean fire) {
        wake();
        records.used("긴급", fire ? "화재: 확인 질문" : "도움 요청: 확인 질문"); back(); talk.close(); then = otherwise = null; asking = fire ? Command.FIRE : Command.HELP;
        if (visible) {
            LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL); box.setPadding(dp(20), dp(20), dp(20), dp(12));
            Button call = small(); call.setText("119 전화 화면 열기"); call.setTextSize(28); call.setTypeface(Typeface.DEFAULT_BOLD); call.setTextColor(0xFFFFFFFF); call.setBackground(round(0xFFB3261E, dp(16))); call.setMinHeight(dp(150));
            call.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { asking = 0; ears.cancel(); dial(); } }); box.addView(call, new LinearLayout.LayoutParams(-1, -2));
            TextView t = new TextView(this); t.setText(fire ? Emergency.FIRE : Emergency.HELP); t.setTextSize(20); t.setTextColor(0xFFFFFFFF); t.setPadding(0, dp(16), 0, 0); ScrollView sc = new ScrollView(this); sc.addView(t); box.addView(sc);
            if (alert != null) alert.dismiss(); alert = new android.app.AlertDialog.Builder(this).setView(box).setNegativeButton("닫기", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) { asking = 0; ears.cancel(); voice.hush(); refresh(); } }).create(); alert.show();
        }
        reply("", "119 전화 화면을 열까요? 네 또는 아니요로 말씀하세요");
        main.postDelayed(new Runnable() { int n; public void run() {      // 질문을 다 읽은 뒤에 듣는다
            if (asking == 0) return; if (voice.answering() && n++ < 40) { main.postDelayed(this, 200); return; } if (!ears.on()) question(); } }, 800);
    }
    /** 대답이 없거나 '아니요'면 전화 화면을 열지 않는다. 화재라면 요령은 읽어 준다 */
    private void answered(int yes) {
        boolean fire = asking == Command.FIRE; asking = 0; records.used("긴급", yes == 1 ? "119 화면 열기" : yes == 0 ? "열지 않음" : "대답을 듣지 못함");
        if (yes == 1) { if (alert != null) alert.dismiss(); dial(); return; }
        if (yes == 0 && alert != null) alert.dismiss();
        reply("", (yes == 0 ? "119 화면을 열지 않습니다. " : "대답을 듣지 못해 119 화면을 열지 않았습니다. ") + (fire ? Emergency.FIRE : yes == 0 ? "" : "필요하면 다시 말씀해 주세요"));
    }
    private void dial() {
        voice.answer("119 전화 화면입니다. 통화 버튼을 눌러 주세요"); calling = true;
        try { startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:119"))); } catch (RuntimeException e) { calling = false; voice.answer("전화 화면을 열지 못했습니다. 전화 앱에서 119를 눌러 주세요"); }
    }

    private void settings() {
        final String[] n = {"방향 안내: " + DIRS[dirMode], "작동 중 확인음: " + (tickOn ? "켜짐" : "꺼짐"), "다른 앱을 쓰면: " + KEEPS[keep], "앱을 열면: " + (sp.getBoolean("interFirst", false) ? "통역" : "보행 안내"), "기록 저장: " + (records.broken() ? "저장 실패, 저장 공간 확인" : LOGS[Math.max(0, records.mode())]), "손전등: " + TORCH[sp.getInt("torch", 0)], "화면 표시: " + SHOWS[sp.getInt("show", 0)], "물체 표시: " + MARKS[sp.getInt("mark", 0)], "권한 확인: " + (missing().isEmpty() ? "모두 허용됨" : missing().size() + "개 꺼짐"), "인터넷 AI: " + (server().isEmpty() ? "준비 중" : ai() ? "켜짐" : "꺼짐"), "안경 바로 보기: " + (sp.getBoolean("photoFirst", false) ? "사진(빠름·영상 생략)" : "영상")};
        new android.app.AlertDialog.Builder(this).setTitle("설정").setItems(n, new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int w) {
                if (w == 0) chooseDir();
                else if (w == 1) { tickOn = !tickOn; sp.edit().putBoolean("tick", tickOn).apply(); if (pipe != null) pipe.tickOn = tickOn; reply("", "작동 중 확인음을 " + (tickOn ? "켰습니다" : "껐습니다")); }
                else if (w == 2) chooseKeep();
                else if (w == 3) { boolean f = !sp.getBoolean("interFirst", false); sp.edit().putBoolean("interFirst", f).apply(); reply("", "앱을 열면 " + (f ? "통역이 먼저 나옵니다" : "보행 안내가 먼저 나옵니다")); }
                else if (w == 4) chooseLog(false);
                else if (w == 5) pick("손전등", TORCH, "torch"); else if (w == 6) pick("화면 표시", SHOWS, "show"); else if (w == 7) pick("물체 표시", MARKS, "mark");
                else if (w == 8) { manual = true; askAll(); }
                else if (w == 9) { if (ai()) { sp.edit().putInt("ai", 2).apply(); reply("", "인터넷 AI를 껐습니다. 이제 사진과 말이 밖으로 나가지 않습니다"); } else withAi(null, new Runnable() { public void run() { reply("", "인터넷 AI를 켜지 않았습니다"); } }); }
                else { boolean f = !sp.getBoolean("photoFirst", false); sp.edit().putBoolean("photoFirst", f).apply(); kr.eye4u.source.HeyCyanSource.fresh(); reply("", f ? "안경을 사진 방식으로 바로 봅니다. 안내 음성과 물어보기가 안경에서 잘 됩니다. 몇 초마다 사진이라 움직이는 것은 놓칠 수 있습니다" : "안경을 실시간 영상으로 봅니다. 주의: 이 안경은 영상 송출 중에는 블루투스 소리·마이크가 끊겨, 안내 음성과 물어보기가 안 들릴 수 있습니다"); }
            } }).show();
    }
    /** 시험용: 중계 서버 주소. 서버가 살아 있는지 확인한 뒤에만 저장한다 */
    private void askServer() {
        final EditText e = new EditText(this); e.setHint("https://이름.workers.dev"); e.setSingleLine(true); e.setText(server()); e.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        FrameLayout f = new FrameLayout(this); f.setPadding(dp(20), 0, dp(20), 0); f.addView(e);
        new android.app.AlertDialog.Builder(this).setTitle("AI 서버 주소 (제작자용)").setMessage("Cloudflare에 올린 eye4u 서버의 주소를 넣습니다. AI 키는 필요 없습니다.").setView(f)
            .setPositiveButton("확인하고 저장", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) {
                final String u = e.getText().toString().trim().replaceAll("/+$", "");
                if (u.isEmpty()) { sp.edit().remove("server").apply(); reply("", "서버 주소를 지웠습니다"); return; }
                if (!u.matches("https://[A-Za-z0-9.-]+")) { reply("", "주소가 맞지 않습니다. https로 시작하는 주소를 그대로 붙여 넣어 주세요"); return; }
                new Thread(new Runnable() { public void run() {
                    final int r = PictureAi.check(u); main.post(new Runnable() { public void run() {
                        if (r == 0) { reply("", "그 주소에 연결할 수 없습니다. 주소와 인터넷을 확인해 주세요"); return; }
                        if (r == 1) { reply("", "서버는 있지만 준비가 끝나지 않았습니다. Cloudflare에서 AI와 데이터베이스 연결을 확인해 주세요"); return; }
                        sp.edit().putString("server", u).apply(); reply("", "AI 서버를 연결했습니다"); } }); } }).start();
            } }).setNegativeButton("취소", null).show();
    }

    private void reply(String q, String a) { records.used("답변", a); voice.answer(a); said.setText(q + a); panel.text(a); refresh(); }
    /** 통화 중에는 급한 경고만 한다 */
    private boolean inCall() { int x = ((AudioManager) getSystemService(AUDIO_SERVICE)).getMode(); return x == AudioManager.MODE_IN_CALL || x == AudioManager.MODE_IN_COMMUNICATION; }
    @Override public boolean talking() { return inCall() || ears.on() || voice.answering() || looking || reading || talk.open(); }
    @Override public void onInterrupt() { if (talk.open()) talk.interrupted(); else ears.cancel(); refresh(); }

    private boolean volume(int k) { return k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN; }
    @Override public boolean onKeyDown(int k, KeyEvent e) { if (!volume(k)) return super.onKeyDown(k, e); e.startTracking(); return true; }
    @Override public boolean onKeyLongPress(int k, KeyEvent e) { if (!volume(k)) return super.onKeyLongPress(k, e); question(); return true; }
    @Override public boolean onKeyUp(int k, KeyEvent e) {
        if (!volume(k)) return super.onKeyUp(k, e);
        if (e.isTracking() && !e.isCanceled()) ((AudioManager) getSystemService(AUDIO_SERVICE)).adjustStreamVolume(AudioManager.STREAM_MUSIC,
            k == KeyEvent.KEYCODE_VOLUME_UP ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
        return true;
    }

    private void chooseDir() {
        new android.app.AlertDialog.Builder(this).setTitle("방향 안내").setItems(DIRS, new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int w) {
                dirMode = w; sp.edit().putInt("dir", w).apply(); reply("", "방향 안내를 바꿨습니다");
                if (pipe != null) pipe.dirMode(w);
            } }).show();
    }

    private void begin() {
        if (records.mode() == Records.UNSET && visible) { chooseLog(true); return; }
        if (profiles.isEmpty()) return;
        if (looking || reading) stopReading(null);
        if (!cameraReady(new Runnable() { public void run() { begin(); } })) return; GuideService.glasses = glasses();
        if (!glasses() && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { requestPermissions(new String[]{Manifest.permission.CAMERA}, 1); return; }
        if (!voice.ok()) { onSaid("음성이 준비되지 않아 시작할 수 없습니다. 휴대폰 설정에서 '글자 읽어주기'의 한국어 음성을 확인해 주세요"); voice.alarm(); return; }
        pipe = new Pipeline(this, profiles.get(chosen), voice, this); pipe.preview = screen; pipe.tickOn = tickOn; seeing(); pipe.records = records; records.gps(true); records.used("안내", "시작: " + profiles.get(chosen).name); pipe.dirMode(dirMode); pipe.task(seek, only);
        if (glasses()) bt.start(new BtAudio.Mode() { public void comms(boolean on) { voice.comms(on); } }); else bt.stop();      // 안경이면 소리·마이크를 안경 블루투스로(끊기면 자동 복구)
        onSaid("준비 중입니다"); voice.say("준비 중입니다"); pipe.start(); if (keep != KEEP_NONE) GuideService.start(this); refresh(); wake();
    }
    private void end(String msg) {
        boolean busy = looking || reading; if (busy) stopReading(null);
        if (pipe == null) { if (busy) { onSaid(msg); voice.say(msg); } refresh(); return; }
        if (pipe.guiding()) records.used("안내", "끝: " + msg); records.gps(false); records.flush();
        pipe.stop(); pipe = null; GuideService.stop(this); wake(); panel.hide(); pic.clear(); info.setText(" "); onSaid(msg); voice.say(msg); bt.stop(); refresh();
    }

    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) {
        if (c == 8) { Runnable n = afterNear; afterNear = null; if (near().isEmpty()) { if (n != null) n.run(); } else if (r.length > 0) reply("", "근처 기기 권한이 있어야 안경에 연결할 수 있습니다. 설정의 권한 확인에서 켤 수 있습니다"); return; }
        if (c == 7) { if (r.length > 0) askedAll(); return; }      // 도중에 끊겼으면 다음에 켤 때 다시 묻는다
        if (c == 6) { boolean y = Records.allowed(this); if (!y) { records.mode(Records.ON); reply("", "위치 권한이 없어 GPS 위치는 빼고 저장합니다"); } if (afterLog) { afterLog = false; begin(); } else if (y && pipe != null) records.gps(true); return; }
        if (c == 5) return;      // 알림 권한은 없어도 동작한다
        if (c == 4) { if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) interpret(pendKind); else if (r.length > 0) reply("", "마이크 권한이 있어야 통역할 수 있습니다"); return; }
        if (c == 2) {
            if (r.length == 0) return;
            if (r[0] == PackageManager.PERMISSION_GRANTED) question();
            else reply("", "마이크 권한이 있어야 질문을 들을 수 있습니다. 휴대폰 설정, 애플리케이션, eye4u, 권한에서 마이크를 허용해 주세요");
            return;
        }
        if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) { if (c == 3) look(pendKind, pendAsk); else begin(); return; }
        if (r.length == 0) return;
        onSaid("카메라 권한이 있어야 앞을 볼 수 있습니다"); voice.say(said.getText().toString());
        if (!shouldShowRequestPermissionRationale(Manifest.permission.CAMERA))
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }
    @Override protected void onStart() {
        super.onStart(); visible = true; calling = false; if (panel.shown()) records.used("화면", "앱으로 돌아옴"); panel.hide(); if (pipe != null) { pipe.away = false; pipe.preview = screen; } wake();
        if (overlayTrip) { overlayTrip = false; main.postDelayed(new Runnable() { public void run() { if (!isFinishing()) permitted(); } }, 400); }
    }
    /** 설정에 따라 계속하거나 멈춘다 */
    @Override protected void onStop() {
        super.onStop(); visible = false; wake(); talk.close(); asking = 0; then = otherwise = null; if (alert != null) alert.dismiss();
        if (keep != KEEP_NONE && pipe != null && pipe.guiding() && GuideService.running() && !isFinishing()) {
            boolean f = keep == KEEP_FLOAT && Settings.canDrawOverlays(this) && panel.show();
            boolean quiet = sp.getBoolean("floatSound", true); pipe.away = true; if (f) panel.soundOnly(quiet);
            pipe.preview = f && !quiet; records.used("화면", f ? "플로팅 창으로 전환" : "백그라운드로 전환"); records.flush(); if (f) panel.text(said.getText().toString());
            if (!talking()) voice.say(f ? "플로팅 창으로 안내를 계속합니다" : "소리로 안내를 계속합니다");
            return;
        }
        ears.cancel(); refresh();
        if (calling && pipe != null) { pipe.stop(); pipe = null; records.gps(false); records.flush(); GuideService.stop(this); refresh(); return; }   // 119 안내를 끊지 않는다
        if (!calling) end("안내 중단. 앱이 화면에서 사라졌습니다");
    }
    void stopAll() { seek.clear(); only.clear(); ears.cancel(); end("안내를 멈췄습니다"); }
    /** 뒤로 가기로 앱이 닫혀 안내가 끊기지 않게 한다 */
    @Override public void onBackPressed() { if (keep != KEEP_NONE && pipe != null) moveTaskToBack(true); else super.onBackPressed(); }

    private boolean afterLog;
    /** 처음 시작할 때 한 번 묻고, 이후에는 설정에서 바꾼다 */
    private void chooseLog(final boolean first) {
        LinearLayout box = new LinearLayout(this); box.setPadding(dp(24), dp(20), dp(24), 0); TextView t = new TextView(this); t.setTextSize(16); t.setTextColor(0xFFE8EDF2);
        t.setText("기록을 저장할까요?\n\n사용 기록과 감지 기록을 이 휴대폰의 다운로드 폴더에 날짜별로 저장합니다. 사진, 읽은 글, 통역 내용은 저장하지 않습니다. GPS를 포함하면 다닌 곳이 남으니 파일을 공유할 때 주의하세요."); box.addView(t);
        new android.app.AlertDialog.Builder(this).setCustomTitle(box).setCancelable(!first).setItems(LOGS, new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int w) {
                if (w == Records.OFF) records.flush();
                records.mode(w); afterLog = first;
                if (w == Records.WITH_GPS && !Records.allowed(MainActivity.this)) { requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 6); return; }
                afterLog = false; if (first) begin(); else { if (pipe != null) records.gps(true); reply("", w == 0 ? "기록을 저장하지 않습니다" : w == 1 ? "GPS 위치를 빼고 기록합니다" : "GPS 위치까지 기록합니다"); }
            } }).show();
    }

    private void chooseKeep() {
        new android.app.AlertDialog.Builder(this).setTitle("다른 앱을 쓰거나 화면이 꺼지면").setItems(KEEPS, new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int w) {
                keep = w; sp.edit().putInt("keep", w).apply();
                if (w == KEEP_NONE) { GuideService.stop(MainActivity.this); reply("", "앱을 벗어나면 안내를 멈춥니다"); return; }
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 5);
                if (pipe != null && pipe.guiding()) GuideService.start(MainActivity.this);
                if (w == KEEP_FLOAT && !Settings.canDrawOverlays(MainActivity.this)) askOverlay(); else reply("", KEEPS[w] + "로 바꿨습니다. 배터리를 더 씁니다");
            } }).show();
    }
    private void askOverlay() {
        new android.app.AlertDialog.Builder(this).setTitle("권한이 하나 필요합니다").setMessage("다음 화면의 목록에서 'eye4u'를 찾아 '다른 앱 위에 표시'를 켜고 뒤로 돌아오세요. 켜지 않으면 플로팅 창 없이 소리로만 안내합니다.")
            .setPositiveButton("설정 열기", new android.content.DialogInterface.OnClickListener() { public void onClick(android.content.DialogInterface d, int w) {
                try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))); } catch (RuntimeException e) { reply("", "설정 화면을 열지 못했습니다"); } } })
            .setNegativeButton("나중에", null).show();
    }
    @Override protected void onDestroy() { super.onDestroy(); if (pipe != null) { pipe.stop(); pipe = null; } records.used("앱", "닫힘"); records.close(); if (live == this) live = null; GuideService.stop(this); panel.hide(); ears.cancel(); bt.stop(); voice.close(); }

    @Override public void onPicture(Bitmap b, List<Guide.Track> t) { if (pipe != null) { if (visible) pic.show(b, t); else panel.picture(b, t); } }
    private int saidNo;
    @Override public void onSaid(final String s) { if (pipe != null && pipe.guiding()) records.used("음성 안내", s); said.setText(s);
        final int my = ++saidNo; main.postDelayed(new Runnable() { public void run() { if (my == saidNo && pipe != null && pipe.guiding() && said.getText().toString().equals(s)) said.setText(""); } }, 5000);      // 지나간 안내가 지금 일처럼 남아 있지 않게
        panel.text(s); if (pipe != null) lastSaid = s; }
    @Override public void onInfo(String s) { info.setText(s); if (s.startsWith("사진 방식") || s.contains("(진단)")) info.setVisibility(View.VISIBLE); }
    @Override public void onFatal(String s) { records.used("오류", s); end("안내 중단. " + s); }
}
