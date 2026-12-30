package kr.eye4u;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import kr.eye4u.engine.Command;

/**
 * 두 사람 대화 통역. 카메라를 쓰지 않아 안경 종류와 관계없다.
 * 열려 있는 동안 앞 안내는 다가오는 차만 말하고, 그때는 통역이 멈춘다.
 */
final class Interpreter {
    interface Host { String server(); String id(); void closed(); }
    private final Activity act; private final Voice voice; private final Ears ears; private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Dialog dialog; private TextView from, to; private Button lang, mine, yours; private int l; private int turn; private boolean working; private String lastText = ""; private Locale lastLocale = Locale.KOREAN;

    Interpreter(Activity a, Voice v, Ears e, Host h) { act = a; voice = v; ears = e; host = h; }
    boolean open() { return dialog != null; }

    void show(int language, boolean guiding) {
        l = Math.max(0, Math.min(Command.LANG.length - 1, language));
        if (dialog == null) build();
        labels(); String s = Command.LANG[l][0] + " 통역입니다. " + (guiding ? "멈춰 서서 쓰세요. 통역하는 동안은 다가오는 차만 알립니다" : "위쪽 버튼은 내 말, 아래쪽 버튼은 상대 말입니다");
        from.setText(""); to.setText(s); voice.answer(s);
    }
    void close() { if (dialog != null) dialog.dismiss(); }

    /** 급한 장애물 안내가 끼어들었을 때 */
    void interrupted() { turn++; working = false; ears.cancel(); if (dialog != null) { to.setText("급한 안내로 멈췄습니다. 버튼을 다시 눌러 말해 주세요"); labels(); } }

    private int dp(int v) { return Math.round(v * act.getResources().getDisplayMetrics().density); }
    private Button button(int color, int text, int size, int height) {
        Button b = new Button(act); b.setAllCaps(false); b.setTextSize(size); b.setTextColor(text); b.setMinHeight(dp(height));
        GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(16)); b.setBackground(g); return b;
    }
    private void build() {
        final LinearLayout r = new LinearLayout(act); r.setOrientation(LinearLayout.VERTICAL); r.setBackgroundColor(0xFF101418);
        r.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() { public WindowInsets onApplyWindowInsets(View v, WindowInsets i) {
            v.setPadding(dp(16), dp(16) + i.getSystemWindowInsetTop(), dp(16), dp(16) + i.getSystemWindowInsetBottom()); return i; } });
        r.setPadding(dp(16), dp(16), dp(16), dp(16));
        lang = button(0xFF26303A, 0xFFE8EDF2, 18, 56); lang.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { choose(); } });
        Button x = button(0xFF26303A, 0xFFE8EDF2, 18, 56); x.setText("닫기"); x.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { close(); } });
        LinearLayout top = new LinearLayout(act); LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(0, -1, 2), b = new LinearLayout.LayoutParams(0, -1, 1); b.leftMargin = dp(8);
        top.addView(lang, a); top.addView(x, b); r.addView(top, new LinearLayout.LayoutParams(-1, -2));
        from = new TextView(act); from.setTextSize(20); from.setTextColor(0xFFA9B6C2); from.setMaxLines(4); from.setPadding(0, dp(16), 0, dp(8)); r.addView(from, new LinearLayout.LayoutParams(-1, -2));
        to = new TextView(act); to.setTextSize(30); to.setTypeface(Typeface.DEFAULT_BOLD); to.setTextColor(0xFFFFFFFF); to.setGravity(Gravity.TOP);
        to.setMovementMethod(new android.text.method.ScrollingMovementMethod()); r.addView(to, new LinearLayout.LayoutParams(-1, 0, 1));
        Button again = button(0xFF26303A, 0xFFE8EDF2, 18, 56); again.setText("다시 듣기"); again.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (!lastText.isEmpty() && !ears.on() && !working) voice.speakIn(lastLocale, lastText); } });
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(-1, -2); m.topMargin = dp(8); r.addView(again, m);
        mine = button(0xFFFFD54A, 0xFF101418, 26, 104); mine.setTypeface(Typeface.DEFAULT_BOLD); mine.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { listen(true); } });
        yours = button(0xFF7FD6FF, 0xFF101418, 26, 104); yours.setTypeface(Typeface.DEFAULT_BOLD); yours.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { listen(false); } });
        LinearLayout.LayoutParams m1 = new LinearLayout.LayoutParams(-1, -2), m2 = new LinearLayout.LayoutParams(-1, -2); m1.topMargin = dp(12); m2.topMargin = dp(12);
        r.addView(mine, m1); r.addView(yours, m2);
        dialog = new Dialog(act, android.R.style.Theme_Material_NoActionBar); dialog.setContentView(r); dialog.setTitle("통역");
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() { public void onDismiss(DialogInterface d) { turn++; working = false; ears.cancel(); voice.hush(); dialog = null; host.closed(); } });
        dialog.show();
    }
    private void labels() {
        String n = Command.LANG[l][0]; lang.setText("언어: " + n);
        mine.setText(ears.on() ? "듣는 중 (누르면 취소)" : working ? "통역하는 중" : "내 말 (한국어)"); yours.setText(ears.on() ? "듣는 중 (누르면 취소)" : working ? "통역하는 중" : "상대 말 (" + n + ")");
        mine.setEnabled(!working); yours.setEnabled(!working); lang.setEnabled(!working && !ears.on());
    }
    private void choose() {
        String[] n = new String[Command.LANG.length]; for (int i = 0; i < n.length; i++) n[i] = Command.LANG[i][0];
        new AlertDialog.Builder(act).setTitle("상대방 언어").setItems(n, new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { l = w; if (dialog != null) { labels(); voice.answer(Command.LANG[l][0] + "로 바꿨습니다"); } } }).show();
    }
    private void tell(String s) { working = false; if (dialog == null) return; to.setText(s); labels(); voice.answer(s); }

    private void listen(final boolean my) {
        if (ears.on()) { ears.cancel(); labels(); to.setText("취소했습니다"); return; }
        if (working) return;
        voice.hush(); final int t = ++turn; from.setText(""); to.setText("잠시만요");
        ears.listen(my ? "ko-KR" : Command.LANG[l][1], new Ears.Heard() {
            public void onReady() { if (t == turn && dialog != null) { to.setText(my ? "말씀하세요" : Command.LANG[l][0] + "로 말하면 됩니다"); voice.ready(); } }
            public void onText(String s) { if (t == turn && dialog != null) translate(my, s, t); }
            public void onFail(String why) { if (t == turn) tell(why); }
        });
        if (dialog != null) labels();
    }
    private void translate(final boolean my, final String s, final int t) {
        working = true; from.setText(s); to.setText("통역하는 중"); labels();
        final String server = host.server(), id = host.id(), other = Command.LANG[l][2]; final Locale target = my ? Locale.forLanguageTag(Command.LANG[l][1]) : Locale.KOREAN; final String name = Command.LANG[l][0];
        new Thread(new Runnable() { public void run() {
            String r = null, bad = null;
            try {
                if (server == null || server.isEmpty()) { String code = Command.LANG[l][1].split("-")[0]; r = PictureAi.translateFree(my ? "ko" : code, my ? code : "ko", s); }
                else r = PictureAi.translate(server, id, my ? "Korean" : other, my ? other : "Korean", s);
            }
            catch (PictureAi.Problem p) { bad = p.getMessage(); } catch (Exception e) { bad = "통역하지 못했습니다"; }
            final String text = r, why = bad;
            main.post(new Runnable() { public void run() {
                if (t != turn || dialog == null) return;
                if (why != null) { tell(why); return; }
                working = false; to.setText(text); to.scrollTo(0, 0); labels(); lastText = text; lastLocale = target;
                if (!voice.speakIn(target, text)) voice.answer("휴대폰에 " + name + " 음성이 없습니다. 화면의 글을 상대에게 보여 주세요");
            } });
        } }).start();
    }
}
