package my.MrxSiN.twitterhideads;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Shared X Pro configuration loaded from the module provider. */
final class ConfigStore {
    static final String AUTHORITY = "me.yg.xadslim.cfg";
    static final Uri URI = Uri.parse("content://" + AUTHORITY + "/all");

    private static volatile Snapshot current = Snapshot.defaults();
    private static volatile boolean watching;

    private ConfigStore() {
    }

    static void load(Context context) {
        if (context == null) {
            return;
        }
        Cursor cursor = null;
        try {
            ContentResolver resolver = context.getContentResolver();
            cursor = resolver.query(URI, null, null, null, null);
            if (cursor == null) {
                return;
            }
            while (cursor.moveToNext()) {
                if ("cfg".equals(cursor.getString(0))) {
                    String raw = cursor.getString(1);
                    if (raw != null && raw.trim().length() > 0) {
                        current = Snapshot.parse(raw);
                    }
                    return;
                }
            }
        } catch (Throwable ignored) {
            // Provider unavailable: keep the safe defaults.
        } finally {
            if (cursor != null) {
                try { cursor.close(); } catch (Throwable ignored) { }
            }
        }
    }

    static void watch(final Context context) {
        if (context == null || watching) {
            return;
        }
        watching = true;
        try {
            context.getContentResolver().registerContentObserver(
                    URI,
                    false,
                    new ContentObserver(new Handler(Looper.getMainLooper())) {
                        @Override public void onChange(boolean selfChange) {
                            load(context);
                        }
                    }
            );
        } catch (Throwable ignored) {
            watching = false;
        }
    }

    static Snapshot get() {
        return current;
    }

    static boolean longPress() {
        return current.longPress;
    }

    static final class Snapshot {
        final boolean accountBlock;
        final boolean postBlock;
        final boolean replyBlock;
        final boolean longPress;
        final List<String> accounts;
        final List<String> postKeywords;
        final List<String> replyKeywords;

        private Snapshot(
                boolean accountBlock,
                boolean postBlock,
                boolean replyBlock,
                boolean longPress,
                List<String> accounts,
                List<String> postKeywords,
                List<String> replyKeywords
        ) {
            this.accountBlock = accountBlock;
            this.postBlock = postBlock;
            this.replyBlock = replyBlock;
            this.longPress = longPress;
            this.accounts = accounts;
            this.postKeywords = postKeywords;
            this.replyKeywords = replyKeywords;
        }

        static Snapshot defaults() {
            return new Snapshot(true, true, false, true,
                    Collections.<String>emptyList(),
                    Collections.<String>emptyList(),
                    Collections.<String>emptyList());
        }

        static Snapshot parse(String raw) {
            boolean accountBlock = true;
            boolean postBlock = true;
            boolean replyBlock = false;
            boolean longPress = true;
            List<String> accounts = new ArrayList<>();
            List<String> post = new ArrayList<>();
            List<String> reply = new ArrayList<>();
            for (String line : raw.split("\n")) {
                int eq = line.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                String key = line.substring(0, eq).trim();
                String value = line.substring(eq + 1).trim();
                if ("account".equals(key)) {
                    accountBlock = !"0".equals(value);
                } else if ("post_block".equals(key) || "post".equals(key)) {
                    postBlock = !"0".equals(value);
                } else if ("reply_block".equals(key) || "reply".equals(key)) {
                    replyBlock = !"0".equals(value);
                } else if ("longpress".equals(key)) {
                    longPress = !"0".equals(value);
                } else if ("accounts".equals(key)) {
                    accounts = tokens(value);
                } else if ("post_kw".equals(key)) {
                    post = tokens(value);
                } else if ("reply_kw".equals(key)) {
                    reply = tokens(value);
                }
            }
            return new Snapshot(accountBlock, postBlock, replyBlock, longPress,
                    Collections.unmodifiableList(accounts),
                    Collections.unmodifiableList(post),
                    Collections.unmodifiableList(reply));
        }

        private static List<String> tokens(String value) {
            List<String> out = new ArrayList<>();
            if (value == null) {
                return out;
            }
            StringBuilder token = new StringBuilder();
            for (int i = 0; i < value.length(); i++) {
                char ch = value.charAt(i);
                boolean separator = Character.isWhitespace(ch) || ch == ',' || ch == '，' || ch == '、';
                if (separator) {
                    if (token.length() > 0) {
                        out.add(token.toString().toLowerCase(Locale.US));
                        token.setLength(0);
                    }
                } else {
                    token.append(ch);
                }
            }
            if (token.length() > 0) {
                out.add(token.toString().toLowerCase(Locale.US));
            }
            return out;
        }
    }
}
