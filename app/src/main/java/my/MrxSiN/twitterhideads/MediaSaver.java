package my.MrxSiN.twitterhideads;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 媒体解析纯逻辑（无 Android 依赖，JVM 可单测）。
 * v2.9.0 修复：图文混合不再丢图片；JSON 字符串正确反转义；syndication token 计算；稳定命名。
 */
public final class MediaSaver {

    public static final Pattern P_ID = Pattern.compile("(?:status|statuses)/([0-9]{1,25})");
    private static final Pattern P_SIZE = Pattern.compile("([0-9]{2,4})x([0-9]{2,4})");
    private static final Pattern P_URL = Pattern.compile(
            "(?:twitter|x)[.]com/(?:[A-Za-z0-9_]{1,20}/)?(?:i/(?:web/)?)?(?:status|statuses)/([0-9]{5,25})");
    private static final Pattern P_PLAIN = Pattern.compile("^[0-9]{5,25}$");
    private static final char[] DIGITS = "0123456789abcdefghijklmnopqrstuvwxyz".toCharArray();

    private MediaSaver() { }

    /** 从分享文本/链接里抽推文 id；纯数字 id 也接受。 */
    public static String pickId(String text) {
        if (text == null) return null;
        Matcher m = P_URL.matcher(text);
        if (m.find()) return m.group(1);
        Matcher m2 = P_ID.matcher(text);
        if (m2.find()) return m2.group(1);
        String s = text.trim();
        if (P_PLAIN.matcher(s).matches()) return s;
        return null;
    }

    /** 从长按捕获的媒体对象(c5 具体子类 s4照片/v4视频/y4动图)通用反射抽取最佳直链。返回 {url,type} 或 null。 */
    public static String[] findMediaUrl(Object media) {
        if (media == null) return null;
        List<String> urls = new ArrayList<String>();
        walkMedia(media, 0, urls, new IdentityHashMap<Object, Boolean>());
        String bestVid = null; int bv = -1;
        String bestImg = null; int bi = -1;
        for (String u : urls) {
            if (isVideoUrl(u)) { int s = videoScore(u); if (s > bv) { bv = s; bestVid = u; } }
            else if (isImageUrl(u)) { int s = imgScore(u); if (s > bi) { bi = s; bestImg = u; } }
        }
        if (bestVid != null) return new String[]{bestVid, "video"};
        if (bestImg != null) return new String[]{upgradeOrig(bestImg), "image"};
        return null;
    }

    private static boolean isVideoUrl(String u) {
        return u.contains("video.twimg.com") || u.contains(".mp4") || u.contains("/ext_tw_video/")
                || u.contains("/amplify_video/") || u.contains("/tweet_video/");
    }

    private static boolean isImageUrl(String u) {
        if (u.contains("video.twimg.com")) return false;
        return u.contains("twimg.com") && (u.contains("/media/") || u.contains(".jpg") || u.contains(".png") || u.contains(".webp"));
    }

    private static boolean looksMedia(String s) {
        return s.startsWith("http") && s.contains("twimg.com")
                && (s.contains("/media/") || s.contains(".mp4") || s.contains(".jpg") || s.contains(".png")
                    || s.contains(".webp") || s.contains("video.twimg.com"));
    }

    private static void walkMedia(Object o, int depth, List<String> out, IdentityHashMap<Object, Boolean> seen) {
        if (o == null || depth > 3 || out.size() > 40) return;
        if (o instanceof String) { String s = (String) o; if (looksMedia(s)) out.add(s); return; }
        if (seen.put(o, Boolean.TRUE) != null) return;
        if (o instanceof List) {
            List<?> l = (List<?>) o; int n = Math.min(l.size(), 12);
            for (int i = 0; i < n; i++) walkMedia(l.get(i), depth + 1, out, seen);
            return;
        }
        if (o instanceof Map) {
            for (Object v : ((Map<?, ?>) o).values()) { walkMedia(v, depth + 1, out, seen); if (out.size() > 40) break; }
            return;
        }
        Class<?> k = o.getClass();
        String cn = k.getName();
        if (cn.startsWith("java.") || cn.startsWith("kotlin.") || cn.startsWith("android.") || k.isEnum()) return;
        int budget = 0;
        for (Class<?> c = k; c != null && c != Object.class; c = c.getSuperclass()) {
            Field[] fs; try { fs = c.getDeclaredFields(); } catch (Throwable t) { continue; }
            for (Field f : fs) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                try { f.setAccessible(true); walkMedia(f.get(o), depth + 1, out, seen); } catch (Throwable ignored) { }
                if (++budget > 48 || out.size() > 40) return;
            }
        }
    }

    /** syndication token = ((id/1e15)*PI).toString(36) 去掉 0 和小数点（与前端算法一致）。 */
    public static String syndicationToken(String id) {
        try {
            double v = (Double.parseDouble(id) / 1e15) * Math.PI;
            String s = toBase36(v);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c != '0' && c != '.') sb.append(c);
            }
            return sb.length() == 0 ? "0" : sb.toString();
        } catch (Throwable t) {
            return "0";
        }
    }

    private static String toBase36(double v) {
        if (v < 0) return "-" + toBase36(-v);
        long ip = (long) v;
        double fp = v - ip;
        StringBuilder sb = new StringBuilder();
        if (ip == 0) {
            sb.append('0');
        } else {
            StringBuilder t = new StringBuilder();
            while (ip > 0) { t.append(DIGITS[(int) (ip % 36)]); ip /= 36; }
            sb.append(t.reverse());
        }
        if (fp > 0) {
            sb.append('.');
            for (int i = 0; i < 12 && fp > 0; i++) {
                fp *= 36;
                int d = (int) fp;
                if (d < 0) d = 0;
                if (d > 35) d = 35;
                sb.append(DIGITS[d]);
                fp -= d;
            }
        }
        return sb.toString();
    }

    /** 正确的 JSON 字符串扫描：处理 \\/ \" \\uXXXX 等转义（旧版朴素引号切分会被 \\/ 打断）。 */
    public static List<String> jsonStrings(String s) {
        List<String> out = new ArrayList<String>();
        if (s == null) return out;
        int i = 0, n = s.length();
        while (i < n) {
            int a = s.indexOf('"', i);
            if (a < 0) break;
            StringBuilder sb = new StringBuilder();
            int j = a + 1;
            boolean closed = false;
            while (j < n) {
                char c = s.charAt(j);
                if (c == '\\') {
                    if (j + 1 >= n) break;
                    char e = s.charAt(j + 1);
                    if (e == 'u') {
                        if (j + 5 < n) {
                            try { sb.append((char) Integer.parseInt(s.substring(j + 2, j + 6), 16)); j += 6; }
                            catch (Throwable t) { sb.append(e); j += 2; }
                        } else { j += 2; }
                    } else {
                        if (e == 'n') sb.append('\n');
                        else if (e == 't') sb.append('\t');
                        else if (e == 'r') sb.append('\r');
                        else if (e == 'b') sb.append('\b');
                        else if (e == 'f') sb.append('\f');
                        else sb.append(e);   // " \\ / 都原样
                        j += 2;
                    }
                } else if (c == '"') {
                    closed = true; j++; break;
                } else {
                    sb.append(c); j++;
                }
            }
            if (closed) out.add(sb.toString());
            i = j;
        }
        return out;
    }

    /** vxtwitter mediaURLs 数组：图片+视频都要（旧版有视频就丢图片）。 */
    public static void mediaUrls(String json, List<String> urls, List<String> types) {
        int k = json.indexOf("mediaURLs");
        if (k < 0) return;
        int b1 = json.indexOf('[', k);
        int b2 = json.indexOf(']', b1);
        if (b1 < 0 || b2 <= b1) return;
        String arr = json.substring(b1 + 1, b2);
        LinkedHashMap<String, String> vids = new LinkedHashMap<String, String>();
        LinkedHashMap<String, Integer> vpx = new LinkedHashMap<String, Integer>();
        LinkedHashMap<String, String> imgBest = new LinkedHashMap<String, String>();
        LinkedHashMap<String, Integer> imgScoreMap = new LinkedHashMap<String, Integer>();
        for (String u : jsonStrings(arr)) {
            if (!u.startsWith("http")) continue;
            if (u.indexOf(".mp4") >= 0) {
                String key = mediaKey(u);
                int px = videoScore(u);
                Integer cur = vpx.get(key);
                if (cur == null || px > cur.intValue()) { vids.put(key, u); vpx.put(key, Integer.valueOf(px)); }
            } else if (u.indexOf("pbs.twimg.com/media/") >= 0) {
                putImg(imgBest, imgScoreMap, u);
            }
        }
        for (String u : imgBest.values()) { urls.add(u); types.add("image"); }
        for (String u : vids.values()) { urls.add(u); types.add("video"); }
    }

    /** 兜底：全 JSON 串里挑媒体 URL（fxtwitter/syndication），图片+视频都要。 */
    public static void collect(String json, List<String> urls, List<String> types) {
        LinkedHashMap<String, String> vidBest = new LinkedHashMap<String, String>();
        LinkedHashMap<String, Integer> vidScoreMap = new LinkedHashMap<String, Integer>();
        LinkedHashMap<String, String> imgBest = new LinkedHashMap<String, String>();
        LinkedHashMap<String, Integer> imgScoreMap = new LinkedHashMap<String, Integer>();
        for (String u : jsonStrings(json)) {
            if (!u.startsWith("http")) continue;
            if (u.indexOf(' ') >= 0) continue;
            if (u.indexOf(".mp4") >= 0) {
                String key = mediaKey(u);
                int sc = videoScore(u);
                Integer cur = vidScoreMap.get(key);
                if (cur == null || sc > cur.intValue()) { vidBest.put(key, u); vidScoreMap.put(key, Integer.valueOf(sc)); }
            } else if (u.indexOf("pbs.twimg.com/media/") >= 0) {
                putImg(imgBest, imgScoreMap, u);
            }
        }
        for (String u : imgBest.values()) { urls.add(u); types.add("image"); }
        for (String u : vidBest.values()) { urls.add(u); types.add("video"); }
    }

    public static String imgKey(String u) {
        int a = u.indexOf("/media/");
        if (a > 0) {
            String rest = u.substring(a + 7);
            int q = rest.indexOf('?');
            if (q > 0) rest = rest.substring(0, q);
            int d = rest.indexOf('.');
            if (d > 0) rest = rest.substring(0, d);
            return "img:" + rest;
        }
        int b = u.indexOf('?');
        return b > 0 ? u.substring(0, b) : u;
    }

    public static int imgScore(String u) {
        String l = u.toLowerCase(Locale.US);
        if (l.indexOf("name=orig") >= 0) return 50;
        if (l.indexOf("name=4096x4096") >= 0) return 45;
        if (l.indexOf("name=large") >= 0) return 40;
        if (l.indexOf("name=medium") >= 0) return 30;
        if (l.indexOf("name=small") >= 0) return 20;
        if (l.indexOf("name=360x360") >= 0) return 10;
        return 15;
    }

    private static void putImg(LinkedHashMap<String, String> best, LinkedHashMap<String, Integer> score, String u) {
        String k = imgKey(u);
        int sc = imgScore(u);
        Integer cur = score.get(k);
        if (cur == null || sc > cur.intValue()) { best.put(k, u); score.put(k, Integer.valueOf(sc)); }
    }

    public static String mediaKey(String u) {
        String[] seg = {"/amplify_video/", "/ext_tw_video/", "/tweet_video/"};
        for (int i = 0; i < seg.length; i++) {
            int a = u.indexOf(seg[i]);
            if (a < 0) continue;
            int b = u.indexOf('/', a + seg[i].length());
            return b > 0 ? u.substring(a, b) : u.substring(a);
        }
        int v = u.indexOf("/vid/");
        if (v > 0) return u.substring(0, v);
        int q = u.indexOf('?');
        return q > 0 ? u.substring(0, q) : u;
    }

    public static int videoScore(String u) {
        int px = 0;
        Matcher sm = P_SIZE.matcher(u);
        while (sm.find()) {
            try {
                int w = Integer.parseInt(sm.group(1));
                int h = Integer.parseInt(sm.group(2));
                if (w * h > px) px = w * h;
            } catch (Throwable ignored) { }
        }
        return px;
    }

    /** 图片直链升级到原图（name=orig），保留其它 query。 */
    public static String upgradeOrig(String u) {
        if (u == null) return null;
        if (u.indexOf("pbs.twimg.com/media/") < 0) return u;
        if (u.indexOf("name=orig") >= 0) return u;
        int q = u.indexOf('?');
        String base = q > 0 ? u.substring(0, q) : u;
        String query = q > 0 ? u.substring(q + 1) : "";
        StringBuilder qs = new StringBuilder();
        if (query.length() > 0) {
            String[] kvs = query.split("&");
            for (int i = 0; i < kvs.length; i++) {
                if (kvs[i].startsWith("name=")) continue;
                if (qs.length() > 0) qs.append('&');
                qs.append(kvs[i]);
            }
        }
        if (qs.length() > 0) qs.append('&');
        qs.append("name=orig");
        return base + "?" + qs;
    }

    public static boolean isVideo(String url, String type) {
        if ("video".equals(type) || "gif".equals(type)) return true;
        return url != null && url.indexOf(".mp4") >= 0;
    }

    public static String mimeFor(String url, boolean video) {
        String l = url == null ? "" : url.toLowerCase(Locale.US);
        if (video) return "video/mp4";
        if (l.indexOf("format=png") >= 0 || l.indexOf(".png") >= 0) return "image/png";
        if (l.indexOf("format=gif") >= 0 || l.indexOf(".gif") >= 0) return "image/gif";
        if (l.indexOf("format=webp") >= 0 || l.indexOf(".webp") >= 0) return "image/webp";
        return "image/jpeg";
    }

    public static String extFor(String mime) {
        if ("image/png".equals(mime)) return ".png";
        if ("image/gif".equals(mime)) return ".gif";
        if ("image/webp".equals(mime)) return ".webp";
        if ("video/mp4".equals(mime)) return ".mp4";
        return ".jpg";
    }

    /** 稳定命名：X_<推文id>_<媒体key尾段><ext>。同一媒体多次下载同名 → 去重正确（旧版用序号会错位）。 */
    public static String stableName(String id, String url, String mime) {
        String key = mime != null && mime.startsWith("video/") ? mediaKey(url) : imgKey(url);
        String tail = key;
        int slash = key.lastIndexOf('/');
        if (slash >= 0 && slash + 1 < key.length()) tail = key.substring(slash + 1);
        if (tail.startsWith("img:")) tail = tail.substring(4);
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < tail.length() && clean.length() < 24; i++) {
            char c = tail.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_' || c == '-') clean.append(c);
        }
        if (clean.length() == 0) clean.append(Integer.toHexString(url.hashCode()));
        String idp = (id == null || id.length() == 0) ? "m" : id;
        return "X_" + idp + "_" + clean + extFor(mime);
    }
}
