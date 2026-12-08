package me.yg.xadslim;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

/** 配置与统计的跨进程通道。 */
public class CfgProvider extends ContentProvider {

    public static final String AUTH = "me.yg.xadslim.cfg";
    public static final Uri URI = Uri.parse("content://" + AUTH + "/all");
    static final String PREF = "xadslim";
    static final String BAK = "cfg.bak";

    static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    static java.io.File bakFile(Context c) {
        return new java.io.File(c.getFilesDir(), BAK);
    }

    static String readBackup(Context c) {
        try {
            java.io.File f = bakFile(c);
            if (!f.isFile() || f.length() <= 0) return null;
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            try {
                byte[] b = new byte[(int) f.length()];
                int off = 0;
                while (off < b.length) {
                    int n = in.read(b, off, b.length - off);
                    if (n <= 0) break;
                    off += n;
                }
                return new String(b, 0, off, "UTF-8");
            } finally {
                try { in.close(); } catch (Throwable ignored) { }
            }
        } catch (Throwable t) {
            return null;
        }
    }

    static void writeBackup(Context c, String raw) {
        try {
            java.io.FileOutputStream out = new java.io.FileOutputStream(bakFile(c));
            try {
                out.write(raw.getBytes("UTF-8"));
                out.flush();
            } finally {
                try { out.close(); } catch (Throwable ignored) { }
            }
        } catch (Throwable ignored) { }
    }

    static void save(Context c, String raw) {
        if (raw == null) return;
        try { sp(c).edit().putString("cfg", raw).commit(); } catch (Throwable ignored) { }
        writeBackup(c, raw);
    }

    static String defaults() {
        StringBuilder sb = new StringBuilder();
        sb.append("account=1").append((char) 10);
        sb.append("post_block=1").append((char) 10);
        sb.append("reply_block=0").append((char) 10);
        sb.append("longpress=1").append((char) 10);
        sb.append("accounts=").append((char) 10);
        sb.append("post_kw=").append((char) 10);
        sb.append("reply_kw=").append((char) 10);
        return sb.toString();
    }

    static String dump(Context c) {
        String raw = sp(c).getString("cfg", null);
        if (raw != null && raw.trim().length() > 0) return raw;
        raw = readBackup(c);
        if (raw != null && raw.trim().length() > 0) {
            try { sp(c).edit().putString("cfg", raw).commit(); } catch (Throwable ignored) { }
            return raw;
        }
        return defaults();
    }

    static String[] tokens(String v) {
        if (v == null) return new String[0];
        java.util.List<String> out = new java.util.ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char ch = v.charAt(i);
            boolean sep = Character.isWhitespace(ch) || ch == ',' || ch == '，' || ch == '、';
            if (sep) {
                if (cur.length() > 0) { out.add(cur.toString()); cur.setLength(0); }
            } else {
                cur.append(ch);
            }
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out.toArray(new String[0]);
    }

    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri uri, String[] proj, String sel, String[] args, String sort) {
        MatrixCursor c = new MatrixCursor(new String[]{"k", "v"});
        c.addRow(new Object[]{"cfg", dump(getContext())});
        c.addRow(new Object[]{"stat", sp(getContext()).getString("stat", "")});
        return c;
    }

    @Override public String getType(Uri uri) { return "text/plain"; }

    @Override public Uri insert(Uri uri, ContentValues v) { apply(v); return uri; }

    @Override public int delete(Uri uri, String s, String[] a) { return 0; }

    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { apply(v); return 1; }

    private void apply(ContentValues v) {
        if (v == null) return;
        Context c = getContext();
        boolean changed = false;
        if (v.containsKey("cfg")) { save(c, v.getAsString("cfg")); changed = true; }
        if (v.containsKey("stat")) {
            try { sp(c).edit().putString("stat", v.getAsString("stat")).apply(); } catch (Throwable ignored) { }
        }
        if (changed) {
            try { c.getContentResolver().notifyChange(URI, null); } catch (Throwable ignored) { }
        }
    }
}
