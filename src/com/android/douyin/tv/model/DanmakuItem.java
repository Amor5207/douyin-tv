package com.android.douyin.tv.model;

/**
 * 一条视频弹幕：抖音创作者开启弹幕后观众发的滚动评论，带在视频中出现的时间点。
 * 注意与"评论"是两套数据：评论在评论区，弹幕按 offsetMs 贴着画面滚。
 */
public final class DanmakuItem implements Comparable<DanmakuItem> {
    public final String text;
    /** 这条弹幕在视频中出现的时间（毫秒）。 */
    public final long offsetMs;
    /** 点赞数，仅用于排序/加权，可能为 0。 */
    public final long diggCount;

    public DanmakuItem(String text, long offsetMs, long diggCount) {
        this.text = text;
        this.offsetMs = Math.max(0L, offsetMs);
        this.diggCount = diggCount;
    }

    @Override public int compareTo(DanmakuItem o) {
        return Long.compare(offsetMs, o.offsetMs);
    }

    @Override public String toString() {
        return offsetMs + "ms " + text;
    }
}
