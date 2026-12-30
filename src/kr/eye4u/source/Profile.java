package kr.eye4u.source;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** assets/profiles 폴더의 JSON 한 개 = 안경 모델 한 개 */
public final class Profile {
    public final String name, family, status, note; public final JSONObject json;
    private Profile(JSONObject j) throws Exception {
        json = j; name = j.getString("model"); family = j.getString("family");
        status = j.getString("status"); note = j.optString("note", "");
    }
    public boolean ready() { return "ready".equals(status) && SourceFactory.supports(family); }

    public static List<Profile> loadAll(Context c) throws Exception {
        List<Profile> r = new ArrayList<Profile>();
        String[] files = c.getAssets().list("profiles");
        java.util.Arrays.sort(files);
        for (String f : files) if (f.endsWith(".json"))
            r.add(new Profile(new JSONObject(new String(asset(c, "profiles/" + f), "UTF-8"))));
        return r;
    }
    public static byte[] asset(Context c, String path) throws Exception {
        InputStream in = c.getAssets().open(path);
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[65536]; int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return o.toByteArray();
        } finally { in.close(); }
    }
}
