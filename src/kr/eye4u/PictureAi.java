package kr.eye4u;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.JSONArray;
import org.json.JSONObject;

/** 사진 설명, 자유 질문, 통역을 eye4u 중계 서버에 맡긴다. AI 키와 지시문은 서버에만 있다(server/worker.js). */
final class PictureAi {
    static final class Problem extends Exception { Problem(String m) { super(m); } }
    private PictureAi() {}

    static String describe(String server, String id, String jpegBase64, String question) throws Problem {
        try { return clean(send(server, id, new JSONObject().put("kind", "describe").put("image", jpegBase64).put("question", question)).optString("say")); }
        catch (org.json.JSONException e) { throw new Problem("요청을 만들지 못했습니다"); }
    }

    /** 자유 질문의 답과, 실시간 인식에 시킬 일 */
    static final class Reply { String say = ""; final java.util.List<String> seek = new java.util.ArrayList<String>(), only = new java.util.ArrayList<String>(); boolean normal; }

    static Reply ask(String server, String id, String jpegBase64, String question, String names, String seen, String history, String now) throws Problem {
        try {
            JSONObject o = send(server, id, new JSONObject().put("kind", "free").put("image", jpegBase64).put("question", question).put("names", names).put("seen", seen).put("history", history).put("now", now));
            Reply r = new Reply(); r.say = clean(o.optString("say")); fill(o.optJSONArray("seek"), r.seek); fill(o.optJSONArray("only"), r.only); r.normal = o.optBoolean("normal"); return r;
        } catch (org.json.JSONException e) { throw new Problem("요청을 만들지 못했습니다"); }
    }
    private static void fill(JSONArray a, java.util.List<String> to) { for (int i = 0; a != null && i < a.length(); i++) to.add(a.optString(i).trim()); }
    private static String clean(String s) { return s.replaceAll("[*#`_]", "").trim(); }

    static String translate(String server, String id, String from, String to, String words) throws Problem {
        try { return send(server, id, new JSONObject().put("kind", "translate").put("from", from).put("to", to).put("words", words)).optString("say").trim(); }
        catch (org.json.JSONException e) { throw new Problem("요청을 만들지 못했습니다"); }
    }

    /** 서버가 없을 때 쓰는 무료 번역(MyMemory, 키·가입 없음). code는 "ko","en","ja" 같은 두 글자 */
    static String translateFree(String fromCode, String toCode, String words) throws Problem {
        HttpURLConnection c = null;
        try {
            String url = "https://api.mymemory.translated.net/get?q=" + java.net.URLEncoder.encode(words, "UTF-8") + "&langpair=" + fromCode + "%7C" + toCode;
            c = (HttpURLConnection) new URL(url).openConnection(); c.setConnectTimeout(8000); c.setReadTimeout(20000);
            int code = c.getResponseCode(); String body = all(code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream());
            JSONObject o = new JSONObject(body); JSONObject d = o.optJSONObject("responseData");
            String t = d == null ? "" : d.optString("translatedText", "");
            if (o.optBoolean("quotaFinished") || t.toUpperCase(java.util.Locale.ROOT).contains("MYMEMORY WARNING")) throw new Problem("오늘 무료 번역 한도를 다 썼습니다. 내일 다시 쓰거나, 설정에서 AI 서버 주소를 넣어 주세요");
            if (t.trim().isEmpty()) throw new Problem("번역 결과를 받지 못했습니다");
            return unescape(t.trim());
        } catch (Problem p) { throw p; } catch (Exception e) { throw new Problem("무료 번역 서버에 연결하지 못했습니다"); } finally { if (c != null) c.disconnect(); }
    }
    private static String unescape(String s) { return s.replace("&#39;", "'").replace("&quot;", "\"").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">"); }

    /** 0 연결 안 됨, 1 준비 안 됨, 2 준비됨 */
    static int check(String server) {
        HttpURLConnection c = null;
        try { c = (HttpURLConnection) new URL(server + "/").openConnection(); c.setConnectTimeout(8000); c.setReadTimeout(8000); if (c.getResponseCode() != 200) return 0;
            JSONObject o = new JSONObject(all(c.getInputStream())); return !"eye4u".equals(o.optString("name")) ? 0 : o.optBoolean("ready") ? 2 : 1;
        } catch (Exception e) { return 0; } finally { if (c != null) c.disconnect(); }
    }

    private static JSONObject send(String server, String id, JSONObject o) throws Problem {
        HttpURLConnection c = null;
        try {
            byte[] body = o.toString().getBytes("UTF-8");
            c = (HttpURLConnection) new URL(server + "/v1/ask").openConnection(); c.setInstanceFollowRedirects(false);
            c.setRequestMethod("POST"); c.setConnectTimeout(8000); c.setReadTimeout(30000); c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json"); c.setRequestProperty("x-eye4u-id", id);
            c.setFixedLengthStreamingMode(body.length); c.getOutputStream().write(body);
            int code = c.getResponseCode(); InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream(); String t = in == null ? "" : all(in);
            if (code != 200) {      // 서버가 이유를 한국어로 알려 주면 그대로 읽는다
                String why = ""; try { why = new JSONObject(t).optString("error"); } catch (org.json.JSONException e) { }
                throw new Problem(why.isEmpty() || why.length() > 80 ? "AI 서버 오류 " + code + "입니다. 잠시 뒤 다시 해 보세요" : why);
            }
            JSONObject r = new JSONObject(t); if (r.optString("say").trim().isEmpty() && r.optJSONArray("seek") == null) throw new Problem("AI가 답을 주지 못했습니다"); return r;
        } catch (Problem p) { throw p; }
        catch (java.net.SocketTimeoutException e) { throw new Problem("AI의 답이 너무 늦습니다. 다시 해 보세요"); }
        catch (java.io.IOException e) { throw new Problem("인터넷에 연결할 수 없습니다"); }
        catch (org.json.JSONException e) { throw new Problem("AI의 답을 이해하지 못했습니다"); }
        finally { if (c != null) c.disconnect(); }
    }
    private static String all(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n); in.close(); return o.toString("UTF-8");
    }
}
