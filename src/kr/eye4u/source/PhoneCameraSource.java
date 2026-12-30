package kr.eye4u.source;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Size;
import android.util.SizeF;
import android.view.Surface;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import kr.eye4u.engine.Frame;

/** 폰 뒤쪽 카메라. 안경 없이 엔진을 시험하는 첫 번째 '호환 기종'이다. */
public final class PhoneCameraSource implements VideoSource {
    private final Context ctx; private final int wantW, wantH;
    private HandlerThread thread; private Handler h;
    private CameraDevice cam; private CameraCaptureSession session; private ImageReader reader, still; private volatile int af; private volatile boolean wantStill, torch, night; private boolean hasFlash; private android.util.Range<Integer> slow, few; private volatile boolean calm;
    private volatile boolean running; private volatile Listener listener;
    private int rotation, videoW; private double focalPx;

    PhoneCameraSource(Context c, Profile p) {
        ctx = c.getApplicationContext();
        wantW = p.json.optInt("width", 640); wantH = p.json.optInt("height", 480);
    }

    @SuppressLint("MissingPermission")
    public void start(Listener l) {
        listener = l; running = true;
        thread = new HandlerThread("camera"); thread.start(); h = new Handler(thread.getLooper());
        try {
            CameraManager m = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            String id = null;
            for (String s : m.getCameraIdList()) {
                Integer f = m.getCameraCharacteristics(s).get(CameraCharacteristics.LENS_FACING);
                if (f != null && f == CameraCharacteristics.LENS_FACING_BACK) { id = s; break; }
            }
            if (id == null) { fail("뒤쪽 카메라를 찾지 못했습니다"); return; }
            CameraCharacteristics cc = m.getCameraCharacteristics(id);
            Integer so = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
            rotation = so == null ? 90 : so;
            Size size = pick(cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP));
            focalPx = focal(cc, size); videoW = size.getWidth();
            Boolean fl = cc.get(CameraCharacteristics.FLASH_INFO_AVAILABLE); hasFlash = fl != null && fl;
            slow = slowRange(cc.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)); few = fewRange(cc.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES));
            reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.YUV_420_888, 3);
            reader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                public void onImageAvailable(ImageReader r) { read(r); }
            }, h);
            Size js = pickStill(cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP));
            if (js != null) {
                still = ImageReader.newInstance(js.getWidth(), js.getHeight(), ImageFormat.JPEG, 2);
                still.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() { public void onImageAvailable(ImageReader r) { readStill(r); } }, h);
            }
            m.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) {
                    if (!running) { d.close(); return; }
                    cam = d; openSession(still != null);
                }
                @Override public void onDisconnected(CameraDevice d) { d.close(); fail("카메라 연결이 끊겼습니다"); }
                @Override public void onError(CameraDevice d, int e) { d.close(); fail("카메라 오류 " + e); }
            }, h);
        } catch (Exception e) { fail("카메라를 열지 못했습니다"); }
    }

    private void openSession(final boolean both) {
        try {
            cam.createCaptureSession(both ? Arrays.asList(reader.getSurface(), still.getSurface()) : Collections.singletonList(reader.getSurface()), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) {
                    if (!running) return;
                    session = s;
                    try { repeat(); } catch (Exception e) { if (running) fail("카메라를 시작하지 못했습니다"); }
                }
                @Override public void onConfigureFailed(CameraCaptureSession s) { if (both && running) { still = null; openSession(false); } else fail("카메라 설정에 실패했습니다"); }
            }, h);
        } catch (Exception e) { if (running) fail("카메라를 시작하지 못했습니다"); }
    }

    private void repeat() throws CameraAccessException {
        CaptureRequest.Builder b = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
        b.addTarget(reader.getSurface());
        b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        if (torch && hasFlash) b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH);
        if (night && slow != null) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, slow); else if (calm && few != null) b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, few);
        session.setRepeatingRequest(b.build(), new CameraCaptureSession.CaptureCallback() {
            @Override public void onCaptureCompleted(CameraCaptureSession x, CaptureRequest q, TotalCaptureResult t) { Integer v = t.get(CaptureResult.CONTROL_AF_STATE); af = v == null ? 0 : v; }
        }, h);
    }
    /** 어두울 때 노출을 늘릴 수 있는 범위. 걸을 때 너무 흐려지지 않게 1/12초보다 길게는 하지 않는다 */
    private static android.util.Range<Integer> slowRange(android.util.Range<Integer>[] all) {
        android.util.Range<Integer> best = null; if (all == null) return null;
        for (android.util.Range<Integer> r : all) if (r.getLower() >= 12 && r.getUpper() <= 30 && (best == null || r.getLower() < best.getLower() || r.getLower().equals(best.getLower()) && r.getUpper() > best.getUpper())) best = r;
        return best;
    }
    /** 초당 15장 안팎. 없으면 null이고 원래 속도로 찍는다 */
    private static android.util.Range<Integer> fewRange(android.util.Range<Integer>[] all) {
        android.util.Range<Integer> best = null; if (all == null) return null;
        for (android.util.Range<Integer> r : all) if (r.getUpper() >= 12 && r.getUpper() <= 20 && (best == null || r.getUpper() < best.getUpper() || r.getUpper().equals(best.getUpper()) && r.getLower() > best.getLower())) best = r;
        return best;
    }
    public int patience() { return 0; }
    public void calm(boolean on) {
        final Handler q = h; if (q == null || calm == on) return; calm = on; if (few == null) return;
        q.post(new Runnable() { public void run() { if (running && session != null) try { repeat(); } catch (Exception ignored) {} } });
    }
    public boolean light(boolean t, boolean n) {
        final Handler q = h; if (q == null) return false;
        torch = t; night = n;
        q.post(new Runnable() { public void run() { if (running && session != null) try { repeat(); } catch (Exception ignored) {} } });   // 실패하면 영상 감시가 알린다
        return hasFlash || !t;
    }

    private void read(ImageReader r) {
        Image im = null;
        try {
            im = r.acquireLatestImage();
            Listener l = listener;
            if (im == null || !running || l == null || !wantStill && !l.want()) return;
            int w = im.getWidth(), hh = im.getHeight();
            Frame f = new Frame(Frame.NV21, w, hh, nv21(im), rotation, focalPx, SystemClock.elapsedRealtime());
            if (wantStill) { wantStill = false; l.onStill(f); }
            l.onFrame(f);
        } catch (IllegalStateException e) {
            // 닫히는 중이거나 영상 한 장을 놓침: 다음 영상에서 이어간다. 계속 멈추면 '안내 중단' 감시가 알린다.
        } finally { if (im != null) im.close(); }
    }

    /** 초점이 맞을 때까지 최대 1.8초 기다렸다가 찍는다 */
    public void capture() { final Handler q = h; if (q != null) q.post(new Runnable() { int tries = 0; public void run() {
        if (!running) return;
        boolean sharp = af == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED || af == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED;
        if ((session == null || !sharp) && tries++ < 18) { q.postDelayed(this, 100); return; }
        if (still == null || session == null) { wantStill = true; return; }
        try {
            CaptureRequest.Builder b = cam.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(still.getSurface());
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            if (torch && hasFlash) b.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH);
            b.set(CaptureRequest.JPEG_ORIENTATION, 0); b.set(CaptureRequest.JPEG_QUALITY, (byte) 92);
            session.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureFailed(CameraCaptureSession s, CaptureRequest r, CaptureFailure f) { wantStill = true; }
            }, q);
        } catch (Exception e) { wantStill = true; }      // 고화질이 안 되면 영상 한 장으로 대신한다
    } }); }
    private void readStill(ImageReader r) {
        Image im = null;
        try {
            im = r.acquireLatestImage(); Listener l = listener; if (im == null || l == null) return;
            ByteBuffer b = im.getPlanes()[0].getBuffer(); byte[] d = new byte[b.remaining()]; b.get(d);
            l.onStill(new Frame(Frame.JPEG, im.getWidth(), im.getHeight(), d, rotation, focalPx * im.getWidth() / videoW, SystemClock.elapsedRealtime()));
        } catch (IllegalStateException e) { wantStill = true; } finally { if (im != null) im.close(); }
    }
    private static Size pickStill(StreamConfigurationMap map) {
        Size best = null; long bs = Long.MAX_VALUE; Size[] all = map.getOutputSizes(ImageFormat.JPEG); if (all == null) return null;
        for (Size s : all) { long d = Math.abs((long) s.getWidth() * s.getHeight() - 5000000L) + (Math.abs(s.getWidth() * 3 - s.getHeight() * 4) > 40 ? 10000000L : 0); if (d < bs) { bs = d; best = s; } }
        return best;
    }

    private static byte[] nv21(Image im) {
        int w = im.getWidth(), h = im.getHeight(); byte[] out = new byte[w * h * 3 / 2];
        Image.Plane[] p = im.getPlanes();
        ByteBuffer y = p[0].getBuffer(); int ys = p[0].getRowStride();
        for (int i = 0; i < h; i++) { y.position(i * ys); y.get(out, i * w, w); }
        ByteBuffer u = p[1].getBuffer(), v = p[2].getBuffer();
        int us = p[1].getRowStride(), up = p[1].getPixelStride(), vs = p[2].getRowStride(), vp = p[2].getPixelStride(), k = w * h;
        for (int i = 0; i < h / 2; i++) for (int j = 0; j < w / 2; j++) {
            out[k++] = v.get(i * vs + j * vp); out[k++] = u.get(i * us + j * up);
        }
        return out;
    }

    private Size pick(StreamConfigurationMap map) {
        Size best = null; long bs = Long.MAX_VALUE;
        for (Size s : map.getOutputSizes(ImageFormat.YUV_420_888)) {
            if ((s.getWidth() & 1) != 0 || (s.getHeight() & 1) != 0) continue;
            long d = Math.abs((long) s.getWidth() * s.getHeight() - (long) wantW * wantH)
                   + (Math.abs(s.getWidth() * 3 - s.getHeight() * 4) > 8 ? 10000000L : 0);
            if (d < bs) { bs = d; best = s; }
        }
        return best;
    }
    private static double focal(CameraCharacteristics cc, Size s) {
        float[] f = cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF mm = cc.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        Size px = cc.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
        Rect act = cc.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (f == null || f.length == 0 || mm == null || px == null || act == null || mm.getWidth() <= 0) return s.getWidth() * 0.78;
        double fActive = f[0] / mm.getWidth() * px.getWidth();             // 센서 픽셀 기준
        double crop = Math.min(act.width() / (double) s.getWidth(), act.height() / (double) s.getHeight());
        double r = fActive / crop;
        return r > s.getWidth() * 0.4 && r < s.getWidth() * 3 ? r : s.getWidth() * 0.78;
    }

    private void fail(String m) { Listener l = listener; if (running && l != null) l.onError(m); }

    public void stop() {
        running = false; listener = null;
        if (thread == null) return;
        final HandlerThread t = thread; thread = null; final Handler q = h; h = null;
        q.post(new Runnable() { public void run() {
            try { if (session != null) session.close(); } catch (Exception ignored) {}
            try { if (cam != null) cam.close(); } catch (Exception ignored) {}
            if (reader != null) reader.close(); if (still != null) still.close();
            t.quitSafely();
        } });
    }
}
