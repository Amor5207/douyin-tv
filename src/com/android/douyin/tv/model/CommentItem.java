package com.android.douyin.tv.model;

import java.util.ArrayList;
import java.util.List;

/** 一条视频评论：昵称、头像、正文、点赞数（用于播放页评论面板）。 */
public class CommentItem {
    public String id = "";
    public String nick = "";
    public String avatar = "";
    public String text = "";
    public long digg;
    public int replies;
    /** 评论时间（秒）。 */
    public long createTime;
    /** 归属地，抖音大屏在时间后面显示的那个城市。 */
    public String ipLabel = "";
    /** 接口随一级评论一起返回的前几条回复，二级列表取不到时用它兜底。 */
    public final List<CommentItem> preview = new ArrayList<>();

    public CommentItem() {}

    public CommentItem(String nick, String avatar, String text, long digg, int replies) {
        this.nick = nick;
        this.avatar = avatar;
        this.text = text;
        this.digg = digg;
        this.replies = replies;
    }
}
