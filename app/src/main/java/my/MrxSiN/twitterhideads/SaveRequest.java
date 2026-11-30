package my.MrxSiN.twitterhideads;

/** 一次保存请求：整推全媒体（saveAll）或单媒体直链（长按菜单）。 */
public final class SaveRequest {
    public final String tweetId;
    public final String mediaUrl;   // 可空：长按捕获的 CDN 直链
    public final String type;       // image / video / gif / auto
    public final boolean saveAll;

    public SaveRequest(String tweetId, String mediaUrl, String type, boolean saveAll) {
        this.tweetId = tweetId;
        this.mediaUrl = mediaUrl;
        this.type = type == null ? "auto" : type;
        this.saveAll = saveAll;
    }

    public static SaveRequest fromText(String text) {
        String id = MediaSaver.pickId(text);
        if (id == null) return null;
        return new SaveRequest(id, null, "auto", true);
    }

    public String key() {
        return tweetId + "|" + (saveAll ? "all" : String.valueOf(mediaUrl));
    }
}
