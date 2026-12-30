package kr.eye4u.source;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeMap;

/**
 * HeyCyan 계열 안경의 블루투스 규격. 안드로이드에 의존하지 않는다.
 * 규격 출처: github.com/hyeok-yoo/openlens-glasses 의 docs/protocol.md (Apache-2.0). 다른 공개 구현 두 곳과 대조했다.
 * 한 묶음 = 0xBC, 명령, 길이(LE 2), CRC-16/MODBUS(LE 2), 내용
 */
public final class Cyan {
    public static final String SERVICE = "de5bf728-d711-4e47-af26-65e3012a5dc7", NOTIFY = "de5bf729-d711-4e47-af26-65e3012a5dc7", WRITE = "de5bf72a-d711-4e47-af26-65e3012a5dc7";
    public static final int CONTROL = 0x41, BATTERY = 0x42, BEAT = 0x45, SECURE = 0x69, EVENT = 0x73, PHOTO = 0xFD;
    private Cyan() {}

    public static byte[] shoot(int quality) { return new byte[]{2, 1, 6, (byte) quality, (byte) quality}; }
    public static final byte[] LIVE_ON = {2, 1, 0x14, 1}, LIVE_HOT = {2, 1, 0x14, 2}, LIVE_OFF = {2, 1, 0x15, 1}, LIVE_BEAT = {4, 1}, ASK_BATTERY = {0, 0}, ASK_IP = {2, 3}, ENCRYPT = {2, 2, 0}, ASK_SEC = {1, 1, 0}, PHOTO_FAST = {1, -1, -1, 1, 0};
    public static byte[] piece(int i) { return new byte[]{1, (byte) i, (byte) (i >> 8)}; }

    static int crc(byte[] b, int from, int to) {
        int c = 0xFFFF; for (int i = from; i < to; i++) { c ^= b[i] & 255; for (int k = 0; k < 8; k++) c = (c & 1) != 0 ? c >> 1 ^ 0xA001 : c >> 1; } return c;
    }
    public static byte[] pack(int cmd, byte... p) {
        byte[] o = new byte[6 + p.length]; int c = crc(p, 0, p.length);
        o[0] = (byte) 0xBC; o[1] = (byte) cmd; o[2] = (byte) p.length; o[3] = (byte) (p.length >> 8); o[4] = (byte) c; o[5] = (byte) (c >> 8);
        System.arraycopy(p, 0, o, 6, p.length); return o;
    }

    public static final class Packet { public final int cmd; public final byte[] data; Packet(int c, byte[] d) { cmd = c; data = d; } public int at(int i) { return i < data.length ? data[i] & 255 : -1; } }

    /** 잘려 오는 조각을 이어 붙인다. 깨진 묶음은 버리고 다음 0xBC부터 다시 맞춘다 */
    public static final class Joiner {
        private byte[] buf = new byte[2048]; private int n;
        public void reset() { n = 0; }
        public List<Packet> feed(byte[] c) {
            if (n + c.length > buf.length) buf = Arrays.copyOf(buf, Math.max(buf.length * 2, n + c.length));
            System.arraycopy(c, 0, buf, n, c.length); n += c.length; List<Packet> out = new ArrayList<Packet>(); int p = 0;
            while (true) {
                while (p < n && (buf[p] & 255) != 0xBC) p++;
                if (n - p < 6) break; int len = buf[p + 2] & 255 | (buf[p + 3] & 255) << 8;
                if (len > 8192) { p++; continue; }              // 이 안경이 보내는 가장 큰 묶음은 1KB 남짓이다
                if (n - p < 6 + len) break;
                int want = buf[p + 4] & 255 | (buf[p + 5] & 255) << 8;
                if (crc(buf, p + 6, p + 6 + len) == want || len == 0 && want == 0) { out.add(new Packet(buf[p + 1] & 255, Arrays.copyOfRange(buf, p + 6, p + 6 + len))); p += 6 + len; } else p++;
            }
            System.arraycopy(buf, p, buf, 0, n - p); n -= p; return out;
        }
    }

    /** 사진 조각 모으기. 내용 = 상태, 전체 수(LE), 번호(LE), JPEG 조각 */
    public static final class Photo {
        private final TreeMap<Integer, byte[]> got = new TreeMap<Integer, byte[]>(); private int total;
        public void reset() { got.clear(); total = 0; }
        public int count() { return got.size(); }
        /** 다 모였으면 JPEG, 아니면 null */
        public byte[] add(Packet k) {
            if (k.data.length < 6) return null; int t = k.at(1) | k.at(2) << 8, i = k.at(3) | k.at(4) << 8; if (t == 0 || i > t) return null;
            if (t != total) { got.clear(); total = t; } got.put(i, Arrays.copyOfRange(k.data, 5, k.data.length)); if (got.size() < total) return null;
            ByteArrayOutputStream o = new ByteArrayOutputStream(); for (byte[] b : got.values()) o.write(b, 0, b.length); return o.toByteArray();
        }
        /** 아직 안 온 첫 번호. 없으면 -1 */
        public int missing() { if (total == 0) return 0; int base = !got.containsKey(0) && got.containsKey(total) ? 1 : 0; for (int i = base; i < base + total; i++) if (!got.containsKey(i)) return i; return -1; }
    }
    public static boolean jpeg(byte[] b) { return b != null && b.length > 200 && (b[0] & 255) == 0xFF && (b[1] & 255) == 0xD8; }

    /** LIVE_ON의 답에 들어 있는 Wi-Fi 이름. 없으면 null */
    public static String wifiName(Packet k) {
        if (k.data.length < 9 || k.at(0) != 2 || k.at(1) != 1 || k.at(2) != 0x14) return null; int n = k.at(4) | k.at(5) << 8;
        return n == 0 || 8 + n > k.data.length ? null : new String(k.data, 8, n, java.nio.charset.Charset.forName("UTF-8"));
    }
    /** 안경 핫스팟의 비밀번호. 없으면 빈 글자 */
    public static String wifiPass(Packet k) { String s = wifiName(k); if (s == null) return ""; int n = k.at(4) | k.at(5) << 8, m = k.at(6) | k.at(7) << 8; return 8 + n + m > k.data.length ? "" : new String(k.data, 8 + n, m, java.nio.charset.Charset.forName("UTF-8")); }
    /** Wi-Fi Direct로 보이는 기기가 내 안경인가. 남의 기기에 연결하지 않도록 이름이나 주소가 맞아야 한다 */
    public static boolean mine(String peer, String peerMac, String name, String mac, String wifi) {
        if (peer == null) peer = ""; String p = peer.toUpperCase(java.util.Locale.ROOT), m = mac == null ? "" : mac.replace(":", "").toUpperCase(java.util.Locale.ROOT);
        if (m.length() == 12 && (p.endsWith("_" + m.substring(8)) || p.replaceAll("[:_\\- ]", "").contains(m.substring(6)) || peerMac != null && peerMac.replace(":", "").toUpperCase(java.util.Locale.ROOT).endsWith(m.substring(2)))) return true;
        if (wifi != null && wifi.length() >= 4 && (p.equals(wifi.toUpperCase(java.util.Locale.ROOT)) || peer.length() >= 4 && wifi.toUpperCase(java.util.Locale.ROOT).endsWith(p))) return true;
        return name != null && name.length() >= 4 && p.contains(name.toUpperCase(java.util.Locale.ROOT));
    }
}
