package my.MrxSiN.twitterhideads;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * X Pro's optional account and keyword block rules. These are host facts layered
 * before the Brainfuck policy: the policy still decides promoted posts, while a
 * user-configured account or keyword can suppress an otherwise organic post.
 * With no rules configured this method exits after two field reads.
 */
final class UserFilter {
    private static final ConcurrentHashMap<Class<?>, Field[]> FIELD_CACHE = new ConcurrentHashMap<>();
    private static final ThreadLocal<StringBuilder> BUFFER = new ThreadLocal<>();

    private UserFilter() {
    }

    static boolean shouldBlock(Object model) {
        if (model == null) {
            return false;
        }
        ConfigStore.Snapshot config = ConfigStore.get();
        boolean hasAccounts = config.accountBlock && !config.accounts.isEmpty();
        boolean hasPost = config.postBlock && !config.postKeywords.isEmpty();
        boolean hasReply = config.replyBlock && !config.replyKeywords.isEmpty();
        if (!hasAccounts && !hasPost && !hasReply) {
            return false;
        }

        String blob = blob(model);
        if (blob.length() == 0) {
            return false;
        }
        String lower = blob.toLowerCase(Locale.US);
        if (hasAccounts && matches(lower, config.accounts)) {
            return true;
        }
        boolean reply = lower.contains("in_reply_to") || lower.contains("reply-");
        if (reply) {
            return hasReply && matches(lower, config.replyKeywords);
        }
        return hasPost && matches(lower, config.postKeywords);
    }

    private static boolean matches(String haystack, List<String> needles) {
        for (int i = 0; i < needles.size(); i++) {
            String needle = needles.get(i);
            if (needle.length() > 0 && haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static String blob(Object model) {
        StringBuilder buffer = BUFFER.get();
        if (buffer == null) {
            buffer = new StringBuilder(256);
            BUFFER.set(buffer);
        }
        buffer.setLength(0);
        try {
            collect(model, 0, buffer);
        } catch (Throwable ignored) {
        }
        return buffer.toString();
    }

    private static void collect(Object object, int depth, StringBuilder out) {
        if (object == null || depth > 3 || out.length() > 512) {
            return;
        }
        if (object instanceof CharSequence) {
            String value = object.toString();
            if (value.length() > 0) {
                int room = 512 - out.length();
                out.append(value, 0, Math.min(value.length(), Math.min(room, 400))).append('|');
            }
            return;
        }
        if (object instanceof Number || object instanceof Boolean || object instanceof Enum) {
            return;
        }
        Class<?> type = object.getClass();
        String name = type.getName();
        if (name.startsWith("java.") || name.startsWith("kotlin.") || name.startsWith("android.")) {
            return;
        }
        Field[] fields = fields(type);
        for (int i = 0; i < fields.length && out.length() <= 512; i++) {
            Field field = fields[i];
            if (Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            try {
                Object value = field.get(object);
                if (value instanceof CharSequence) {
                    collect(value, depth, out);
                } else if (depth < 3 && value != null) {
                    String valueName = value.getClass().getName();
                    if (!valueName.startsWith("java.")
                            && !valueName.startsWith("kotlin.")
                            && !valueName.startsWith("android.")
                            && !value.getClass().isArray()) {
                        collect(value, depth + 1, out);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static Field[] fields(Class<?> type) {
        Field[] cached = FIELD_CACHE.get(type);
        if (cached != null) {
            return cached;
        }
        java.util.ArrayList<Field> fields = new java.util.ArrayList<>();
        for (Class<?> cursor = type; cursor != null && cursor != Object.class; cursor = cursor.getSuperclass()) {
            Field[] declared;
            try {
                declared = cursor.getDeclaredFields();
            } catch (Throwable ignored) {
                continue;
            }
            for (Field field : declared) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    fields.add(field);
                } catch (Throwable ignored) {
                }
            }
        }
        Field[] result = fields.toArray(new Field[0]);
        FIELD_CACHE.put(type, result);
        return result;
    }
}
