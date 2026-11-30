package my.MrxSiN.twitterhideads;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 下载 I/O 与编排：MediaStore 写入（图片 Pictures/X、视频 Movies/X）、重试、去重、进度回调。 */
public final class SaveEngine {

    public interface Progress {
        void onProgress(String line, int done, int total);
        void onDone(String summary, boolean ok);
    }

    private static final String UA = "Mozilla/5.0 (Linux; Android 16)";
    private final Context ctx;
    public volatile boolean cancelled = false;

    public SaveEngine(Context c) {
        this.ctx = c.getApplicationContext();
    }

    public void run(SaveRequest req, Progress cb) {
        try {
            List<String> urls = new ArrayList<String>();
            List<String> types = new ArrayList<String>();
            boolean direct = req.mediaUrl != null && req.mediaUrl.startsWith("http") && !req.saveAll;
            android.util.Log.i("XProMedia", "run id=" + req.tweetId + " direct=" + direct + " all=" + req.saveAll + " url=" + req.mediaUrl);
            if (direct) {
                // 长按直链：图片升级 orig，视频/GIF 直下（无需 API，避免 null id 调 API 403）
                if ("image".equals(req.type)) {
                    urls.add(MediaSaver.upgradeOrig(req.mediaUrl));
                    types.add("image");
                } else {
                    urls.add(req.mediaUrl);
                    types.add(MediaSaver.isVideo(req.mediaUrl, req.type) ? "video" : "image");
                }
            } else {
                cb.onProgress("解析推文 " + req.tweetId + " …", 0, 0);
                String json = http("https://api.vxtwitter.com/Twitter/status/" + req.tweetId);
                if (json == null) json = http("https://api.fxtwitter.com/status/" + req.tweetId);
                if (json == null) json = http("https://cdn.syndication.twimg.com/tweet-result?id=" + req.tweetId
                        + "&lang=en&token=" + MediaSaver.syndicationToken(req.tweetId));
                if (json != null) {
                    MediaSaver.mediaUrls(json, urls, types);
                    if (urls.isEmpty()) MediaSaver.collect(json, urls, types);
                }
                if (urls.isEmpty() && direct) {
                    // API 全挂：长按直链兜底（视频可能是低码率，但能存）
                    urls.add(req.mediaUrl);
                    types.add(MediaSaver.isVideo(req.mediaUrl, req.type) ? "video" : "image");
                }
            }
            if (urls.isEmpty()) {
                cb.onDone("这条推文里没有可保存的图片/视频（或接口不可达）。", false);
                return;
            }
            int ok = 0, skipped = 0, failed = 0;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < urls.size(); i++) {
                if (cancelled) { sb.append("已取消\n"); break; }
                String u = urls.get(i);
                boolean video = MediaSaver.isVideo(u, types.get(i));
                String mime = MediaSaver.mimeFor(u, video);
                String name = MediaSaver.stableName(req.tweetId, u, mime);
                cb.onProgress("下载 " + (i + 1) + "/" + urls.size() + "  " + name, i, urls.size());
                long have = existingSize(name, video);
                if (have > 0) {
                    skipped++;
                    sb.append("SKIP ").append(name).append('\n');
                    continue;
                }
                boolean done = false;
                for (int attempt = 0; attempt < 2 && !done && !cancelled; attempt++) {
                    try {
                        done = save(u, name, mime, video, cb, "下载 " + (i + 1) + "/" + urls.size() + "  " + name);
                    } catch (Throwable e) {
                        android.util.Log.w("XProMedia", "save fail " + name + " attempt=" + attempt + " :: " + e);
                    }
                }
                if (done) { ok++; sb.append("OK ").append(name).append('\n'); }
                else { failed++; sb.append("X ").append(name).append('\n'); }
            }
            cb.onProgress("完成 " + ok + "/" + urls.size(), urls.size(), urls.size());
            String dir = "图片→Pictures/X，视频→Movies/X";
            cb.onDone("完成 " + ok + "/" + urls.size() + "（跳过 " + skipped + "，失败 " + failed + "）\n" + sb + dir,
                    failed == 0);
        } catch (Throwable e) {
            cb.onDone("出错：" + e, false);
        }
    }

    /** 带重试的 GET（文本）。 */
    public String http(String u) {
        for (int attempt = 0; attempt < 2; attempt++) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(u).openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(20000);
                c.setRequestProperty("User-Agent", UA);
                c.setRequestProperty("Accept-Encoding", "gzip");
                int code = c.getResponseCode();
                if (code / 100 != 2) {
                    android.util.Log.w("XProMedia", "http " + code + " " + u);
                    try { c.disconnect(); } catch (Throwable ignored) { }
                    continue;
                }
                InputStream in = c.getInputStream();
                if ("gzip".equalsIgnoreCase(c.getContentEncoding())) {
                    in = new java.util.zip.GZIPInputStream(in);
                }
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                return bo.toString("UTF-8");
            } catch (Throwable t) {
                android.util.Log.w("XProMedia", "http fail " + u + " :: " + t);
            } finally {
                if (c != null) c.disconnect();
            }
        }
        return null;
    }

    /** 已存在则返回大小（去重）：查新目录 + 旧 Download/X 兼容。 */
    public long existingSize(String name, boolean video) {
        String[][] places = video
                ? new String[][]{{"content://media/external/video/media", Environment.DIRECTORY_MOVIES + "/X"},
                                 {"content://media/external/downloads", "Download/X"}}
                : new String[][]{{"content://media/external/images/media", Environment.DIRECTORY_PICTURES + "/X"},
                                 {"content://media/external/downloads", "Download/X"}};
        for (String[] p : places) {
            android.database.Cursor c = null;
            try {
                c = ctx.getContentResolver().query(Uri.parse(p[0]), new String[]{"_size"},
                        "_display_name=? AND relative_path=?", new String[]{name, p[1]}, null);
                if (c != null && c.moveToFirst()) return c.getLong(0);
            } catch (Throwable ignored) {
            } finally {
                if (c != null) try { c.close(); } catch (Throwable ignored) { }
            }
        }
        return -1;
    }

    /** 下载到 MediaStore（is_pending 发布/回滚），带字节级进度与停滞看门狗。 */
    public boolean save(String url, String name, String mime, boolean video, Progress cb, String label) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", UA);
        c.setInstanceFollowRedirects(true);
        c.connect();
        try {
            int code = c.getResponseCode();
            if (code / 100 != 2) throw new java.io.IOException("HTTP " + code);
            String ct = c.getContentType();
            if (ct != null) {
                String lc = ct.toLowerCase(Locale.US);
                boolean okType = (video && lc.startsWith("video/"))
                        || (!video && lc.startsWith("image/"))
                        || lc.startsWith("application/octet-stream");
                if (!okType) throw new java.io.IOException("content-type " + ct);
            }
            long total = contentLength(c);
            android.util.Log.i("XProMedia", "save start " + name + " bytes=" + total + " ct=" + ct);
            InputStream in = new BufferedInputStream(c.getInputStream());
            try {
                String collection = video ? "content://media/external/video/media" : "content://media/external/images/media";
                String rel = (video ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES) + "/X";
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put("relative_path", rel);
                v.put("is_pending", Integer.valueOf(1));
                Uri uri = ctx.getContentResolver().insert(Uri.parse(collection), v);
                if (uri == null) return false;
                boolean done = false;
                try {
                    OutputStream out = ctx.getContentResolver().openOutputStream(uri);
                    try { copy(in, out, cb, label, total); } finally { if (out != null) out.close(); }
                    ContentValues dv = new ContentValues();
                    dv.put("is_pending", Integer.valueOf(0));
                    if (ctx.getContentResolver().update(uri, dv, null, null) <= 0) {
                        throw new java.io.IOException("publish failed");
                    }
                    done = true;
                    return true;
                } finally {
                    if (!done) try { ctx.getContentResolver().delete(uri, null, null); } catch (Throwable ignored) { }
                }
            } finally {
                in.close();
            }
        } finally {
            c.disconnect();
        }
    }

    private static long contentLength(HttpURLConnection c) {
        try {
            Method m = HttpURLConnection.class.getMethod("getContentLengthLong");
            Object r = m.invoke(c);
            if (r instanceof Long) return ((Long) r).longValue();
        } catch (Throwable ignored) { }
        return c.getContentLength();
    }

    /** 字节级进度（节流 400ms）+ 30s 无字节停滞看门狗；total<=0 走不定量进度。 */
    private void copy(InputStream in, OutputStream out, Progress cb, String label, long total) throws Exception {
        byte[] buf = new byte[65536];
        long got = 0;
        long start = System.currentTimeMillis(), lastTick = start, lastByte = start;
        int n;
        while ((n = in.read(buf)) > 0) {
            if (cancelled) throw new java.io.IOException("cancelled");
            out.write(buf, 0, n);
            got += n;
            long now = System.currentTimeMillis();
            lastByte = now;
            if (now - lastTick >= 400) {
                lastTick = now;
                double sec = Math.max(0.001, (now - start) / 1000.0);
                String speed = mb(got / sec) + "/s";
                if (total > 0) {
                    int pct = (int) Math.min(99, got * 100 / total);
                    cb.onProgress(label + "  " + pct + "%  " + mb(got) + "/" + mb(total) + "  " + speed, pct, 100);
                } else {
                    cb.onProgress(label + "  " + mb(got) + "  " + speed, 0, -1);
                }
            }
        }
        if (System.currentTimeMillis() - lastByte > 30000) throw new java.io.IOException("stalled 30s");
        out.flush();
        android.util.Log.i("XProMedia", "save bytes done got=" + got + " total=" + total);
    }

    private static String mb(double bytes) {
        return String.format(Locale.US, "%.1fMB", bytes / 1048576.0);
    }
}
