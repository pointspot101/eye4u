package kr.eye4u;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import kr.eye4u.engine.Guide;

/** 다른 앱 위에 떠 있는 작은 창. 영상을 잡고 끌면 옮겨지고, 소리만 모드에서는 버튼만 남는다. */
final class FloatPanel {
    interface Host { void ask(); void stop(); void openApp(); void soundOnly(boolean on); }
    private final Context c; private final WindowManager wm; private final Host host; private final WindowManager.LayoutParams p;
    private LinearLayout root, body; private PictureView pic; private TextView said; private Button fold, ask; private boolean folded;

    FloatPanel(Context ctx, Host h) {
        c = ctx; host = h; wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        p = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START; p.x = dp(12); p.y = dp(120); p.setTitle("eye4u");
    }
    boolean shown() { return root != null; }
    boolean picture() { return shown() && !folded; }
    private int dp(int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }
    private GradientDrawable bg(int color) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(12)); return g; }
    private Button b(String t, int color, int text, View.OnClickListener l) {
        Button x = new Button(c); x.setAllCaps(false); x.setText(t); x.setTextSize(16); x.setTextColor(text); x.setBackground(bg(color)); x.setPadding(dp(6), 0, dp(6), 0); x.setMinWidth(0); x.setMinimumWidth(0); x.setMinHeight(dp(48)); x.setOnClickListener(l); return x;
    }

    void soundOnly(boolean on) { folded = on; if (shown()) apply(); }

    boolean show() {
        if (root != null) return true;
        root = new LinearLayout(c); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(dp(8), dp(8), dp(8), dp(8));
        GradientDrawable g = bg(0xF0101418); g.setStroke(dp(1), 0xFFFFD54A); root.setBackground(g);
        View.OnTouchListener drag = new View.OnTouchListener() { float sx, sy; int ox, oy;
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) { sx = e.getRawX(); sy = e.getRawY(); ox = p.x; oy = p.y; }
                else if (e.getAction() == MotionEvent.ACTION_MOVE && root != null) { p.x = Math.max(0, ox + Math.round(e.getRawX() - sx)); p.y = Math.max(0, oy + Math.round(e.getRawY() - sy)); wm.updateViewLayout(root, p); }
                return true;
            } };
        body = new LinearLayout(c); body.setOrientation(LinearLayout.VERTICAL);
        pic = new PictureView(c); pic.setOnTouchListener(drag); body.addView(pic, new LinearLayout.LayoutParams(dp(218), dp(230)));
        said = new TextView(c); said.setTextSize(16); said.setTextColor(0xFFFFFFFF); said.setMinLines(2); said.setMaxLines(2); said.setPadding(dp(2), dp(6), dp(2), dp(6)); said.setOnTouchListener(drag);
        body.addView(said, new LinearLayout.LayoutParams(dp(218), -2));
        LinearLayout r2 = new LinearLayout(c);
        r2.addView(b("앱 열기", 0xFF26303A, 0xFFE8EDF2, new View.OnClickListener() { public void onClick(View v) { host.openApp(); } }), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(0, -2, 1); m.leftMargin = dp(6);
        r2.addView(b("멈춤", 0xFFB3261E, 0xFFFFFFFF, new View.OnClickListener() { public void onClick(View v) { host.stop(); } }), m);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(dp(218), -2); rl.bottomMargin = dp(6); body.addView(r2, rl); root.addView(body);
        LinearLayout r1 = new LinearLayout(c); TextView grip = new TextView(c); grip.setText("⠿"); grip.setTextSize(20); grip.setTextColor(0xFFA9B6C2); grip.setGravity(Gravity.CENTER); grip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); grip.setOnTouchListener(drag);
        r1.addView(grip, new LinearLayout.LayoutParams(dp(28), -1));
        ask = b("물어보기", 0xFF7FD6FF, 0xFF101418, new View.OnClickListener() { public void onClick(View v) { host.ask(); } }); r1.addView(ask, new LinearLayout.LayoutParams(dp(92), -2));
        fold = b("소리만", 0xFF26303A, 0xFFE8EDF2, new View.OnClickListener() { public void onClick(View v) { folded = !folded; apply(); host.soundOnly(folded); } });
        LinearLayout.LayoutParams f = new LinearLayout.LayoutParams(dp(92), -2); f.leftMargin = dp(6); r1.addView(fold, f); root.addView(r1);
        apply();
        try { wm.addView(root, p); return true; } catch (RuntimeException e) { root = null; return false; }
    }
    private void apply() { body.setVisibility(folded ? View.GONE : View.VISIBLE); fold.setText(folded ? "화면 보기" : "소리만"); }
    void hide() { if (root == null) return; try { wm.removeView(root); } catch (RuntimeException ignored) {} root = null; }
    void picture(Bitmap b, List<Guide.Track> t) { if (picture()) pic.show(b, t); }
    void text(String s) { if (shown()) said.setText(s); }
    void listening(boolean on) { if (shown()) ask.setText(on ? "듣는 중" : "물어보기"); }
}
