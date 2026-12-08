package my.MrxSiN.twitterhideads;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 长按原生手势触发：钩 X 的长按媒体事件类与动作面板状态，捕获媒体直链（及推文 id），
 * 弹出模块菜单「X Pro 保存当前媒体」（覆盖在原生面板之上，取消即露出原生面板）。
 *
 * 锚点（X 12.39.0 / 12.41.0 静态取证，混淆名跨版本稳定）：
 *   com.x.urt.items.post.g4 = DidLongPressMediaSource(postIdentifier=i6)  → id（时间线长按未必构造）
 *   com.x.urt.items.post.f4 = DidLongPressMediaContent(clickedMedia=c5)   → 被点媒体直链（主）
 *   com.x.urt.items.post.media.w = ContentActionSheetState               → 动作面板（可靠触发，媒体兜底）
 *
 * 12.41 实测：时间线长按 f4/w 必构造，g4(id) 未必；故有直链即可弹「保存此媒体」，
 * id 仅用于「保存全部媒体」。TOP 用 Activity.onResume 钩取（Application 早期为 null，生命周期回调不可靠）。
 */
final class LongPressHook {

    private static volatile Activity TOP;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static volatile boolean INSTALLED;
    private static volatile long LAST_SHOW;
    private static final AtomicBoolean SHOW_PENDING = new AtomicBoolean(false);

    private LongPressHook() {
    }

    static void install(ClassLoader cl) {
        if (INSTALLED) {
            return;
        }
        INSTALLED = true;
        hookTop();
        hookClass(cl, "com.x.urt.items.post.g4", 0);
        hookClass(cl, "com.x.urt.items.post.f4", 1);
        hookClass(cl, "com.x.urt.items.post.media.w", 2);
        ModuleRuntime.log("LongPress media menu installed");
    }

    /** 直接钩 Activity 生命周期取栈顶 Activity，避免 Application 上下文早期为 null。 */
    private static void hookTop() {
        try {
            Method onResume = Activity.class.getDeclaredMethod("onResume");
            ModuleRuntime.hook(onResume, chain -> {
                Object result = chain.proceed();
                Object self = chain.getThisObject();
                if (self instanceof Activity) {
                    TOP = (Activity) self;
                }
                return result;
            });

            Method onPause = Activity.class.getDeclaredMethod("onPause");
            ModuleRuntime.hook(onPause, chain -> {
                Object result = chain.proceed();
                Object self = chain.getThisObject();
                if (self != null && self == TOP) {
                    TOP = null;
                }
                return result;
            });
        } catch (Throwable throwable) {
            ModuleRuntime.log("LongPress top activity hook failed", throwable);
        }
    }

    private static void hookClass(ClassLoader cl, String className, final int kind) {
        Class<?> clazz;
        try {
            clazz = Class.forName(className, false, cl);
        } catch (Throwable throwable) {
            ModuleRuntime.log("LongPress anchor missing: " + className);
            return;
        }
        int count = 0;
        for (Constructor<?> constructor : clazz.getDeclaredConstructors()) {
            try {
                ModuleRuntime.hook(constructor, chain -> {
                    Object result = chain.proceed();
                    try {
                        onEvent(chain.getThisObject(), kind);
                    } catch (Throwable ignored) {
                    }
                    return result;
                });
                count++;
            } catch (Throwable ignored) {
            }
        }
        ModuleRuntime.log("LongPress hook " + className + " ctors=" + count);
    }

    private static void onEvent(Object event, int kind) {
        if (!ConfigStore.longPress()) {
            return;
        }
        if (event == null) {
            return;
        }
        if (kind == 0) {
            String id = extractId(event);
            if (id != null) {
                MediaContext.setId(id);
            }
            ModuleRuntime.log("LongPress g4 id=" + id);
        } else if (kind == 1) {
            Object media = readField(event, "a");
            String[] url = MediaSaver.findMediaUrl(media);
            if (url != null) {
                MediaContext.setMedia(url[0], url[1]);
            }
            ModuleRuntime.log("LongPress f4 type=" + (url != null ? url[1] : "null"));
            scheduleShow();
        } else {
            // w 为兜底：f4 已给出新鲜直链则不覆盖（避免海报图盖掉视频直链）。
            if (MediaContext.lastUrl == null || !MediaContext.fresh(2000L)) {
                String[] url = MediaSaver.findMediaUrl(event);
                if (url != null) {
                    MediaContext.setMedia(url[0], url[1]);
                }
                ModuleRuntime.log("LongPress w type=" + (url != null ? url[1] : "null"));
            }
            scheduleShow();
        }
    }

    /** g4.a = i6；i6.toString()/i6.b 即推文 id 字符串。 */
    private static String extractId(Object event) {
        Object idObject = readField(event, "a");
        if (idObject == null) {
            return null;
        }
        String value = String.valueOf(idObject);
        if (value != null && value.matches("[0-9]{5,25}")) {
            return value;
        }
        Object fieldB = readField(idObject, "b");
        if (fieldB instanceof String && ((String) fieldB).matches("[0-9]{5,25}")) {
            return (String) fieldB;
        }
        return null;
    }

    private static void scheduleShow() {
        if (SHOW_PENDING.compareAndSet(false, true)) {
            H.postDelayed(new Runnable() {
                @Override
                public void run() {
                    show(0);
                }
            }, 150L);
        }
    }

    private static void show(final int attempt) {
        SHOW_PENDING.set(false);
        try {
            final String id = MediaContext.idFresh(4000L) ? MediaContext.lastId : null;
            final String url = MediaContext.fresh(4000L) ? MediaContext.lastUrl : null;
            final String type = MediaContext.lastType;
            boolean fresh = url != null || id != null;
            final Activity activity = TOP;
            ModuleRuntime.log("LongPress show try=" + attempt
                    + " id=" + id
                    + " type=" + (url != null ? type : "null")
                    + " fresh=" + fresh
                    + " top=" + (activity != null));
            if (!fresh) {
                return;
            }
            if (url == null && id == null) {
                return;
            }
            // 直链未到位但 id 已有 → 短重试等 f4/w 媒体；两者皆无才放弃。
            if (url == null && attempt < 3) {
                SHOW_PENDING.set(true);
                H.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        show(attempt + 1);
                    }
                }, 300L);
                return;
            }
            long now = System.currentTimeMillis();
            if (now - LAST_SHOW < 1000L) {
                return;
            }
            if (activity == null || activity.isFinishing()) {
                return;
            }
            LAST_SHOW = now;
            final boolean hasUrl = url != null;
            final boolean hasId = id != null;
            String[] items;
            if (hasUrl && hasId) {
                items = new String[]{"保存此媒体", "保存这条推文的全部媒体", "取消"};
            } else if (hasUrl) {
                items = new String[]{"保存此媒体", "取消"};
            } else {
                items = new String[]{"保存这条推文的全部媒体", "取消"};
            }
            new AlertDialog.Builder(activity)
                    .setTitle("X Pro · 保存媒体")
                    .setItems(items, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            try {
                                if (hasUrl && which == 0) {
                                    MediaDownloadManager.enqueue(
                                            activity,
                                            new SaveRequest(id, url, type, false)
                                    );
                                } else if ((hasUrl && hasId && which == 1)
                                        || (!hasUrl && which == 0)) {
                                    MediaDownloadManager.enqueue(
                                            activity,
                                            new SaveRequest(id, null, null, true)
                                    );
                                }
                            } catch (Throwable throwable) {
                                Toast.makeText(
                                        activity,
                                        "保存启动失败：" + throwable.getClass().getSimpleName(),
                                        Toast.LENGTH_SHORT
                                ).show();
                            }
                        }
                    })
                    .setCancelable(true)
                    .show();
        } catch (Throwable throwable) {
            ModuleRuntime.log("LongPress show failed", throwable);
        }
    }

    private static Object readField(Object object, String name) {
        if (object == null) {
            return null;
        }
        for (Class<?> clazz = object.getClass();
                clazz != null && clazz != Object.class;
                clazz = clazz.getSuperclass()) {
            try {
                Field field = clazz.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(object);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }
}
