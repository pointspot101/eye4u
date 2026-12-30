package kr.eye4u.engine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.opencv.core.*;
import org.opencv.dnn.Dnn;
import org.opencv.dnn.Net;
import org.opencv.imgproc.Imgproc;

/**
 * 사진(또는 사진 속 물건 하나)이 무엇인지 이름을 댄다. EfficientNetV2-S, ImageNet-21k(Apache-2.0)의 12,000여 항목을 WordNet 갈래로 묶은 한국어 이름.
 * 어디 있는지는 모르므로 위치는 Wide가 찾고, 여기서는 더 자세한 이름과 계단·장소만 판단한다.
 */
public final class Names {
    private final Net net; private final int[] group; private final float[] scale, bias; private final byte[] w; private static final int D = 1280;
    public final String[] name; private final int[] parent; private final Map<String, Integer> id = new HashMap<String, Integer>();
    public Names(byte[] onnx, byte[] head, String table) {
        MatOfByte m = new MatOfByte(onnx); net = Dnn.readNetFromONNX(m); m.release(); net.setPreferableBackend(Dnn.DNN_BACKEND_OPENCV); net.setPreferableTarget(Dnn.DNN_TARGET_CPU);
        String[] l = table.split("\n"); String[] g = l[0].split(","), pa = l[1].split(","), of = l[2].split(",");
        name = g; parent = new int[g.length]; for (int i = 0; i < g.length; i++) { parent[i] = Integer.parseInt(pa[i]); id.put(g[i], i); }
        int n = of.length; group = new int[n]; scale = new float[n]; bias = new float[n]; ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < n; i++) { group[i] = Integer.parseInt(of[i]); scale[i] = b.getFloat(); bias[i] = b.getFloat(); }
        w = new byte[n * D]; b.get(w);
    }
    /** 이름마다의 확률(아래 갈래까지 더한 값) */
    public float[] look(Mat bgr) {
        Mat s = new Mat(); Imgproc.resize(bgr, s, new Size(300, 300), 0, 0, bgr.cols() > 300 ? Imgproc.INTER_AREA : Imgproc.INTER_LINEAR);
        Mat blob = Dnn.blobFromImage(s, 1 / 127.5, new Size(300, 300), new Scalar(127.5, 127.5, 127.5), true, false); net.setInput(blob); Mat o = net.forward(), q = o.reshape(1, 1); float[] f = new float[D]; q.get(0, 0, f);
        s.release(); blob.release(); o.release(); q.release();
        int n = group.length; float[] z = new float[n]; float top = -1e9f;
        for (int i = 0, k = 0; i < n; i++) { float t = 0; for (int j = 0; j < D; j++) t += w[k++] * f[j]; z[i] = t * scale[i] + bias[i]; top = Math.max(top, z[i]); }
        double sum = 0; double[] p = new double[name.length]; for (int i = 0; i < n; i++) { double e = Math.exp(z[i] - top); sum += e; p[group[i]] += e; }
        float[] r = new float[p.length];
        for (int i = 0; i < p.length; i++) { float v = (float) (p[i] / sum); int k = i, guard = 0; while (k >= 0 && guard++ < 20) { r[k] += v; k = parent[k]; } }
        return r;
    }
    public float p(float[] r, String n) { Integer i = id.get(n); return i == null ? 0 : r[i]; }
    public boolean under(int k, int root) { int guard = 0; while (k >= 0 && guard++ < 20) { if (k == root) return true; k = parent[k]; } return false; }
    /** root 갈래 안에서 절반 넘게 확실한 가장 자세한 이름. 없으면 null */
    public String finer(float[] r, String root) {
        Integer a = id.get(root); if (a == null || r[a] < .12f) return null; int best = a; boolean go = true;
        while (go) {       // 갈래마다 아래 이름들끼리 견주어 절반 가까이 차지하는 쪽으로 내려간다
            go = false; float sum = 0; int top = -1; for (int i = 0; i < name.length; i++) if (parent[i] == best) { sum += r[i]; if (top < 0 || r[i] > r[top]) top = i; }
            if (top >= 0 && r[top] > .1f && r[top] > .45f * sum) { best = top; go = true; }
        }
        return best == a || VAGUE.contains("," + name[best] + ",") ? null : name[best];
    }
    /** 여러 이름 가운데 가장 그럴듯한 것. min보다 낮으면 null */
    public String best(float[] r, String[] in, float min) { String b = null; for (String s : in) { float v = p(r, s); if (v > min) { min = v; b = s; } } return b; }
    private static final String VAGUE = ",꽃,풀,나무,떨기나무,식물,잔디나 풀,덩굴식물,포유동물,동물,파충류,연체동물,갑각류,거미류,벌레,요리,음식,먹을거리,음료,과일,채소,화분 식물,과자,";
    public static final String[] PLACES = "사무실,침실,주방,욕실,화장실,거실,식당 방,교실,도서관,식당,가게,마트,병원,차고,지하실,다락방,교회,학교,역,공항,공원,정원,발코니,로비,극장,빵집,이발소,약국,창고,해변,산,숲,절벽,들판,골짜기,동굴,터널".split(",");
}
