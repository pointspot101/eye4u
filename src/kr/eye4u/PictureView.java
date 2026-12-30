package kr.eye4u;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.ArrayList;
import java.util.List;
import kr.eye4u.engine.Guide;

/** 함께 시험하는 사람이 보는 화면: 앱이 실제로 분석한 영상과 인식한 물체의 윤곽 */
final class PictureView extends View {
    private Bitmap bmp; private List<Guide.Track> tracks = new ArrayList<Guide.Track>();
    private final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG), bg = new Paint();
    private final float dp;
    private boolean big; private final Path path = new Path(); private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 네모 대신 윤곽선 */
    static boolean outline = true;
    /** 저시력용 큰 글씨와 굵은 상자 */
    void big(boolean on) { big = on; txt.setTextSize((on ? 30 : 16) * dp); box.setStrokeWidth((on ? 7 : 3) * dp); invalidate(); }
    PictureView(Context c) {
        super(c); dp = getResources().getDisplayMetrics().density;
        halo.setStyle(Paint.Style.STROKE); halo.setColor(0xB0000000); halo.setStrokeJoin(Paint.Join.ROUND); box.setStrokeJoin(Paint.Join.ROUND);
        box.setStyle(Paint.Style.STROKE); box.setStrokeWidth(3 * dp);
        txt.setColor(Color.BLACK); txt.setTextSize(16 * dp); txt.setTypeface(Typeface.DEFAULT_BOLD);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void show(Bitmap b, List<Guide.Track> t) { bmp = b; tracks = t; invalidate(); }
    void clear() { bmp = null; tracks = new ArrayList<Guide.Track>(); invalidate(); }
    @Override protected void onDraw(Canvas c) {
        c.drawColor(0xFF101418);
        if (bmp == null) return;
        float s = Math.min(getWidth() / (float) bmp.getWidth(), getHeight() / (float) bmp.getHeight());
        float ox = (getWidth() - bmp.getWidth() * s) / 2, oy = (getHeight() - bmp.getHeight() * s) / 2;
        c.drawBitmap(bmp, null, new RectF(ox, oy, ox + bmp.getWidth() * s, oy + bmp.getHeight() * s), null);
        java.util.List<RectF> used = new java.util.ArrayList<RectF>();
        for (Guide.Track t : tracks) {
            int col = t.approaching || (t.inPath && t.dist < 1.2) ? 0xFFFF6B5E : t.info.kind == kr.eye4u.engine.Labels.FIND ? 0xFFE8EDF2 : t.inPath ? 0xFFFFD54A : 0xFF7FD6FF;
            box.setColor(col); bg.setColor(col);
            float l = ox + t.box.x1 * s, top = oy + t.box.y1 * s;
            float r = ox + t.box.x2 * s, b = oy + t.box.y2 * s; float[][] shape = outline ? t.shape(android.os.SystemClock.elapsedRealtime()) : null;
            if (!outline) c.drawRect(l, top, r, b, box);
            else {
                path.rewind();
                if (shape != null) for (float[] p : shape) { for (int i = 0; i < p.length; i += 2) { float x = l + p[i] * (r - l), y = top + p[i + 1] * (b - top); if (i == 0) path.moveTo(x, y); else path.lineTo(x, y); } path.close(); }
                else {                                            // 아직 윤곽을 못 땄으면 네 모서리만 표시
                    float q = Math.min(r - l, b - top) * .22f;
                    path.moveTo(l, top + q); path.lineTo(l, top); path.lineTo(l + q, top); path.moveTo(r - q, top); path.lineTo(r, top); path.lineTo(r, top + q);
                    path.moveTo(r, b - q); path.lineTo(r, b); path.lineTo(r - q, b); path.moveTo(l + q, b); path.lineTo(l, b); path.lineTo(l, b - q);
                }
                if (shape != null) { fill.setColor(col & 0xFFFFFF | 0x33000000); c.drawPath(path, fill); }
                halo.setStrokeWidth(box.getStrokeWidth() + 2.5f * dp); c.drawPath(path, halo); c.drawPath(path, box);
            }
            String k = Guide.clock(t.angle) + "시 " + t.name() + " " + (Double.isNaN(t.dist) ? "" : String.format(java.util.Locale.US, "%.1f", t.dist) + "m");
            float y = Math.max(top, oy + (big ? 38 : 22) * dp), tall = (big ? 38 : 22) * dp, wide = txt.measureText(k) + 10 * dp;
            if (l + wide > getWidth()) l = getWidth() - wide;
            for (int again = 0; again < 12; again++) { boolean hit = false; for (RectF u : used) if (l < u.right && l + wide > u.left && y - tall < u.bottom && y > u.top) { y = u.bottom + tall; hit = true; break; } if (!hit) break; }      // 이름표끼리 겹쳐 가리지 않게
            used.add(new RectF(l, y - tall, l + wide, y));
            c.drawRect(l, y - (big ? 37 : 21) * dp, l + txt.measureText(k) + 10 * dp, y, bg);
            c.drawText(k, l + 5 * dp, y - (big ? 8 : 5) * dp, txt);
        }
    }
}
