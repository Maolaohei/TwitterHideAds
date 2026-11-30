package my.MrxSiN.twitterhideads;

/** 长按 / presenter 捕获的最近媒体上下文（替代已移除的 Ov.lastId，跨触发路共享）。 */
public final class MediaContext {
    public static volatile String lastId = null;
    public static volatile String lastUrl = null;
    public static volatile String lastType = null;   // image / video / gif
    public static volatile long lastIdTs = 0L;
    public static volatile long lastUrlTs = 0L;

    private MediaContext() { }

    /** 只更新推文 id，不影响当前媒体直链的新鲜度。 */
    public static void setId(String id) {
        lastId = id;
        lastIdTs = id == null ? 0L : System.currentTimeMillis();
    }

    /** 只更新媒体直链，不把上一轮遗留的 id 刷新成"新鲜"。 */
    public static void setMedia(String url, String type) {
        lastUrl = url;
        lastType = type;
        lastUrlTs = url == null ? 0L : System.currentTimeMillis();
    }

    public static void set(String id, String url, String type) {
        setId(id);
        setMedia(url, type);
    }

    public static boolean fresh(long withinMs) {
        return lastUrlTs > 0L && System.currentTimeMillis() - lastUrlTs < withinMs;
    }

    public static boolean idFresh(long withinMs) {
        return lastIdTs > 0L && System.currentTimeMillis() - lastIdTs < withinMs;
    }
}
