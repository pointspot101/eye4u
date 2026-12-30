package kr.eye4u.source;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;

/** 안경이 보내는 영상(RTSP/RTP, TCP)을 받아 한 장면씩 넘긴다. H.264와 H.265. 안드로이드에 의존하지 않는다. */
public final class Rtsp {
    public interface Sink {
        /** 해독기 준비에 필요한 정보. 바뀔 때마다 부른다 */
        void setup(boolean hevc, byte[] vps, byte[] sps, byte[] pps);
        /** 한 장면(시작 표시 포함). 첫 장면은 언제나 혼자서 풀 수 있는 장면이다 */
        void picture(byte[] unit, boolean key);
    }
    /** 안경의 Wi-Fi로 나가는 소켓을 만든다. 폰의 다른 망으로 나가면 닿지 않는다 */
    public interface Dial { Socket socket() throws IOException; }
    private final Dial dial; private volatile boolean on = true; private volatile Socket sock; private final Sink sink;
    private boolean hevc, started, told; private byte[] vps, sps, pps; private final ByteArrayOutputStream unit = new ByteArrayOutputStream(65536), part = new ByteArrayOutputStream(65536);
    private boolean key, joining; private long stamp = -1; private int seq = 1; private String session = "", control = "";
    public Rtsp(Sink s) { this(s, null); }
    public Rtsp(Sink s, Dial d) { sink = s; dial = d; }
    public void stop() { on = false; Socket s = sock; if (s != null) try { s.close(); } catch (IOException ignored) { } }

    /** 끊기거나 stop()을 부를 때까지 돌아오지 않는다 */
    public void run(String host, int port, String path) throws IOException {
        Socket s = dial == null ? new Socket() : dial.socket(); sock = s;
        try {
            if (!on) return; s.setTcpNoDelay(true); s.connect(new InetSocketAddress(host, port), 4000); s.setSoTimeout(6000);
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 65536)); OutputStream out = s.getOutputStream(); String url = "rtsp://" + host + ":" + port + path;
            ask(out, "OPTIONS", url, ""); answer(in);
            ask(out, "DESCRIBE", url, "Accept: application/sdp\r\n"); Map<String, String> d = answer(in); need(d, "DESCRIBE"); String base = d.get("content-base"); sdp(d.get("body"), base == null || base.isEmpty() ? url : base, url);
            ask(out, "SETUP", control, "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n"); d = answer(in); need(d, "SETUP"); if (d.get("session") != null) session = d.get("session").split(";")[0].trim();
            int ch = 0; java.util.regex.Matcher m = java.util.regex.Pattern.compile("interleaved=(\\d+)").matcher(String.valueOf(d.get("transport"))); if (m.find()) ch = Integer.parseInt(m.group(1));
            ask(out, "PLAY", url, "Range: npt=0.000-\r\n"); byte[] b = new byte[65536]; long alive = System.nanoTime();
            // PLAY의 답과 영상이 섞여 올 수 있어 한 곳에서 읽는다
            while (on) {
                int c = in.read(); if (c < 0) throw new IOException("영상이 끝났습니다");
                if (c != '$') { if (c == 'R') { d = answer(in, "R"); if (!d.get("code").equals("200")) throw new IOException("영상을 시작하지 못했습니다 " + d.get("code")); } continue; }
                int k = in.readUnsignedByte(), n = in.readUnsignedShort(); in.readFully(b, 0, n); if (k == ch) rtp(b, n);
                if (System.nanoTime() - alive > 20000000000L) { alive = System.nanoTime(); ask(out, "OPTIONS", url, ""); }
            }
        } finally { try { s.close(); } catch (IOException ignored) { } }
    }
    private void ask(OutputStream o, String what, String url, String more) throws IOException {
        o.write((what + " " + url + " RTSP/1.0\r\nCSeq: " + seq++ + "\r\n" + (session.isEmpty() ? "" : "Session: " + session + "\r\n") + "User-Agent: eye4u\r\n" + more + "\r\n").getBytes("US-ASCII")); o.flush();
    }
    private static void need(Map<String, String> d, String what) throws IOException { if (!"200".equals(d.get("code"))) throw new IOException(what + " " + d.get("code")); }
    private static String line(DataInputStream in) throws IOException { StringBuilder b = new StringBuilder(); int c; while ((c = in.read()) != '\n') { if (c < 0) throw new IOException("연결이 끊겼습니다"); if (c != '\r') b.append((char) c); if (b.length() > 8192) throw new IOException("답이 너무 깁니다"); } return b.toString(); }
    private static Map<String, String> answer(DataInputStream in) throws IOException { return answer(in, ""); }
    private static Map<String, String> answer(DataInputStream in, String head) throws IOException {
        Map<String, String> m = new HashMap<String, String>(); String l = head + line(in); while (l.isEmpty()) l = line(in); String[] w = l.split(" "); m.put("code", w.length > 1 ? w[1] : "?");
        while (!(l = line(in)).isEmpty()) { int i = l.indexOf(':'); if (i > 0) m.put(l.substring(0, i).trim().toLowerCase(java.util.Locale.ROOT), l.substring(i + 1).trim()); }
        int n = 0; try { if (m.get("content-length") != null) n = Integer.parseInt(m.get("content-length")); } catch (NumberFormatException ignored) { } if (n < 0 || n > 65536) throw new IOException("답이 너무 깁니다");
        byte[] b = new byte[n]; in.readFully(b); m.put("body", new String(b, "UTF-8")); return m;
    }
    private void sdp(String t, String base, String url) throws IOException {
        boolean video = false, any = false; String c = "";
        for (String l : t.split("\r?\n")) {
            l = l.trim(); if (l.startsWith("m=")) { video = l.startsWith("m=video") && !any; any |= video; continue; } if (!video) continue;
            if (l.startsWith("a=rtpmap:")) { String u = l.toUpperCase(java.util.Locale.ROOT); hevc = u.contains("H265") || u.contains("HEVC"); if (!hevc && !u.contains("H264")) throw new IOException("모르는 영상 형식 " + l); }
            else if (l.startsWith("a=control:")) c = l.substring(10).trim();
            else if (l.startsWith("a=fmtp:")) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("sprop-(parameter-sets|vps|sps|pps)=([^;\\s]+)").matcher(l);
                while (m.find()) { String k = m.group(1); String[] v = m.group(2).split(","); if (k.equals("parameter-sets")) { sps = b64(v[0]); if (v.length > 1) pps = b64(v[1]); } else if (k.equals("vps")) vps = b64(v[0]); else if (k.equals("sps")) sps = b64(v[0]); else pps = b64(v[0]); }
            }
        }
        if (!any) throw new IOException("영상이 없습니다"); control = c.isEmpty() || c.equals("*") ? url : c.startsWith("rtsp://") ? c : base + (base.endsWith("/") ? "" : "/") + c;
    }
    private static byte[] b64(String s) { try { return java.util.Base64.getDecoder().decode(s); } catch (IllegalArgumentException e) { return null; } }

    private void rtp(byte[] b, int n) {
        if (n < 13) return; int o = 12 + (b[0] & 15) * 4, e = n; if ((b[0] & 16) != 0 && o + 4 <= n) o += 4 + ((b[o + 2] & 255) << 8 | b[o + 3] & 255) * 4; if ((b[0] & 32) != 0) e -= b[n - 1] & 255; if (o >= e) return;
        long ts = (b[4] & 255L) << 24 | (b[5] & 255) << 16 | (b[6] & 255) << 8 | b[7] & 255; if (ts != stamp) { flush(); stamp = ts; }
        int t = hevc ? b[o] >> 1 & 63 : b[o] & 31, h = hevc ? 2 : 1;
        if (t == (hevc ? 48 : 24)) { for (int p = o + h; p + 2 <= e; ) { int z = (b[p] & 255) << 8 | b[p + 1] & 255; p += 2; if (z > 0 && p + z <= e) nal(b, p, z); p += z; } }
        else if (t == (hevc ? 49 : 28)) {
            if (o + h + 1 < e) {
                int f = b[o + h] & 255;
                if ((f & 128) != 0) { part.reset(); joining = true; if (hevc) { part.write(b[o] & 0x81 | (f & 63) << 1); part.write(b[o + 1]); } else part.write(b[o] & 0xE0 | f & 31); }
                if (joining) { part.write(b, o + h + 1, e - o - h - 1); if ((f & 64) != 0) { joining = false; byte[] w = part.toByteArray(); nal(w, 0, w.length); } }
            }
        } else if (hevc ? t < 48 : t > 0 && t < 24) nal(b, o, e - o);
        if ((b[1] & 128) != 0) flush();
    }
    private static final byte[] START = {0, 0, 0, 1};
    private void nal(byte[] b, int o, int n) {
        int t = hevc ? b[o] >> 1 & 63 : b[o] & 31; byte[] copy = null;
        if (hevc ? t >= 32 && t <= 34 : t == 7 || t == 8) {
            copy = java.util.Arrays.copyOfRange(b, o, o + n); byte[] old = hevc ? t == 32 ? vps : t == 33 ? sps : pps : t == 7 ? sps : pps; if (java.util.Arrays.equals(old, copy)) return;
            if (hevc && t == 32) vps = copy; else if (t == (hevc ? 33 : 7)) sps = copy; else pps = copy; told = false; return;
        }
        if (hevc ? t > 31 : t != 1 && t != 5) return;       // 그 밖의 정보는 필요 없다
        if (hevc ? t >= 16 && t <= 21 : t == 5) key = true; unit.write(START, 0, 4); unit.write(b, o, n);
    }
    private void flush() {
        if (unit.size() == 0) return; byte[] u = unit.toByteArray(); boolean k = key; unit.reset(); key = false;
        if (sps == null || pps == null || hevc && vps == null || !started && !k) return;
        if (!told) { if (started && !k) return; told = true; sink.setup(hevc, vps, sps, pps); } started = true; sink.picture(u, k);
    }
}
