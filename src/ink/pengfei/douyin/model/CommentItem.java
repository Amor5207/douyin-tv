package ink.pengfei.douyin.model;

/** 一条视频评论：昵称、头像、正文、点赞数（用于播放页评论面板）。 */
public class CommentItem {
    public String id = "";
    public String nick = "";
    public String avatar = "";
    public String text = "";
    public long digg;
    public int replies;

    public CommentItem() {}

    public CommentItem(String nick, String avatar, String text, long digg, int replies) {
        this.nick = nick;
        this.avatar = avatar;
        this.text = text;
        this.digg = digg;
        this.replies = replies;
    }
}
