package my.MrxSiN.twitterhideads;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.widget.Toast;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 进程内媒体下载队列。
 *
 * <p>模块代码运行在 X 的进程里，不要把模块 manifest 中的 Service 当作独立组件启动：
 * {@code new Intent(app, DownloadService.class)} 会按宿主的 package 解析而找不到组件。
 * 因此这里不继承 Service，直接使用宿主的 Application Context 和固定线程池执行
 * {@link SaveEngine}，并用宿主的 NotificationManager 发布每个任务各自的进度/取消通知。</p>
 *
 * <p>与原 DownloadService 的差异：每个任务持有独立 SaveEngine 和独立通知 id，
 * 取消动作按通知 id 精确停止对应任务，不会出现“只能取消最后一个任务”的问题。</p>
 */
final class MediaDownloadManager {

    private static final String CHANNEL_ID = "xpro_media_dl";
    private static final String ACTION_CANCEL = "my.MrxSiN.twitterhideads.CANCEL_DL";
    private static final String EXTRA_NOTIFICATION_ID = "notification_id";
    private static final int BASE_NOTIFICATION_ID = 1200;

    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final ConcurrentHashMap<String, Task> TASKS =
            new ConcurrentHashMap<String, Task>();
    private static final AtomicInteger NEXT_ID = new AtomicInteger(BASE_NOTIFICATION_ID);
    private static final AtomicInteger ACTIVE = new AtomicInteger(0);

    private static volatile Context appContext;
    private static volatile boolean receiverReady;
    private static volatile BroadcastReceiver cancelReceiver;

    private MediaDownloadManager() {
    }

    /** 在 Application.attach 之后调用；重复调用无副作用。 */
    static void init(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        if (app == null) {
            app = context;
        }
        appContext = app;
        ensureChannel();
        registerCancelReceiver();
    }

    /**
     * 提交一次保存请求。request.key() 相同的任务在完成前不会重复提交。
     */
    static void enqueue(Context context, SaveRequest request) {
        Context resolved = context != null ? context.getApplicationContext() : appContext;
        if (resolved == null && context != null) {
            resolved = context;
        }
        final Context app = resolved;
        if (app == null) {
            ModuleRuntime.log("MediaDownloadManager not initialized; drop request");
            return;
        }
        if (appContext == null) {
            init(app);
        }
        if (request == null || (request.tweetId == null && request.mediaUrl == null)) {
            return;
        }

        final String key = request.key();
        final Task task = new Task(NEXT_ID.getAndIncrement(), request);
        if (TASKS.putIfAbsent(key, task) != null) {
            toast(app, "这条已在下载中");
            return;
        }

        task.engine = new SaveEngine(app);
        ACTIVE.incrementAndGet();
        ensureChannel();
        registerCancelReceiver();
        post(task, build(task, "准备下载…", 0, 0, true));

        POOL.submit(new Runnable() {
            @Override
            public void run() {
                runTask(app, task);
            }
        });
        toast(app, "已开始保存");
    }

    private static void runTask(final Context app, final Task task) {
        try {
            task.engine.run(task.request, new SaveEngine.Progress() {
                @Override
                public void onProgress(String line, int done, int total) {
                    if (!task.cancelled) {
                        post(task, build(task, line, done, total, true));
                    }
                }

                @Override
                public void onDone(String summary, boolean ok) {
                    post(task, build(task, summary, 0, 0, false));
                }
            });
        } catch (Throwable throwable) {
            ModuleRuntime.log("Media download failed: " + task.request.key(), throwable);
            post(task, build(task, "下载出错：" + throwable, 0, 0, false));
        } finally {
            TASKS.remove(task.request.key());
            if (ACTIVE.decrementAndGet() <= 0) {
                ACTIVE.set(0);
            }
        }
    }

    private static void cancel(int notificationId) {
        for (Task task : TASKS.values()) {
            if (task.notificationId == notificationId) {
                task.cancelled = true;
                SaveEngine engine = task.engine;
                if (engine != null) {
                    engine.cancelled = true;
                }
                post(task, build(task, "正在取消…", 0, 0, true));
                ModuleRuntime.log("Media download cancel requested: " + task.request.key());
                return;
            }
        }
    }

    private static void ensureChannel() {
        Context app = appContext;
        if (app == null || Build.VERSION.SDK_INT < 26) {
            return;
        }
        try {
            NotificationManager manager =
                    (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) {
                return;
            }
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "X Pro 媒体下载",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("保存 X 图片和视频");
            manager.createNotificationChannel(channel);
        } catch (Throwable throwable) {
            ModuleRuntime.log("Unable to create media notification channel", throwable);
        }
    }

    private static void registerCancelReceiver() {
        final Context app = appContext;
        if (app == null || receiverReady) {
            return;
        }
        receiverReady = true;
        cancelReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) {
                    return;
                }
                int id = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1);
                if (id >= 0) {
                    cancel(id);
                }
            }
        };
        IntentFilter filter = new IntentFilter(ACTION_CANCEL);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(cancelReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                app.registerReceiver(cancelReceiver, filter);
            }
        } catch (Throwable throwable) {
            ModuleRuntime.log("Unable to register download cancel receiver", throwable);
        }
    }

    private static Notification build(Task task, String text, int done, int total, boolean ongoing) {
        Context app = appContext;
        Notification.Builder builder = new Notification.Builder(app, CHANNEL_ID);
        int icon = ongoing
                ? android.R.drawable.stat_sys_download
                : android.R.drawable.stat_sys_download_done;
        builder.setSmallIcon(icon)
                .setContentTitle("X Pro 媒体保存")
                .setContentText(text)
                .setOnlyAlertOnce(true)
                .setOngoing(ongoing)
                .setAutoCancel(!ongoing);
        if (total > 0) {
            builder.setProgress(total, done, false);
        } else if (total == -1) {
            builder.setProgress(0, 0, true);
        }
        if (ongoing) {
            Intent cancel = new Intent(ACTION_CANCEL);
            cancel.setPackage(app.getPackageName());
            cancel.putExtra(EXTRA_NOTIFICATION_ID, task.notificationId);
            PendingIntent pending = PendingIntent.getBroadcast(
                    app,
                    task.notificationId,
                    cancel,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "取消", pending);
        }
        return builder.build();
    }

    private static void post(Task task, Notification notification) {
        Context app = appContext;
        if (app == null) {
            return;
        }
        try {
            NotificationManager manager =
                    (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null) {
                manager.notify(task.notificationId, notification);
            }
        } catch (Throwable throwable) {
            ModuleRuntime.log("Unable to post media notification", throwable);
        }
    }

    private static void toast(Context context, String text) {
        try {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }

    private static final class Task {
        final int notificationId;
        final SaveRequest request;
        volatile SaveEngine engine;
        volatile boolean cancelled;

        Task(int notificationId, SaveRequest request) {
            this.notificationId = notificationId;
            this.request = request;
        }
    }
}
