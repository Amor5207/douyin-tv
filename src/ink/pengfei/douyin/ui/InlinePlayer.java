package ink.pengfei.douyin.ui;

import android.content.Context;
import android.widget.FrameLayout;

import ink.pengfei.douyin.model.Aweme;
import ink.pengfei.douyin.ui.widget.TopBack;

import java.util.List;

/**
 * 页内播放层：盖在当前页面之上播一串作品，左上角返回，不新建 Activity。
 * 「我的」和作者主页共用这一份，避免两套逻辑。
 */
public class InlinePlayer extends FrameLayout {
    public interface Listener {
        void onInlineClosed();
    }

    private final FeedView feed;
    private Listener listener;

    public InlinePlayer(Context c, FeedView.Host host) {
        super(c);
        setBackgroundColor(0xFF000000);
        setVisibility(GONE);

        feed = new FeedView(c);
        feed.setHost(host);
        feed.setFullscreen(true);
        addView(feed, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 左上角返回：样式与「创作者作品」子列表共用 TopBack，不再各写一套
        FrameLayout back = TopBack.create(c, this::close);
        addView(back, TopBack.place(c, 14, 12));
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public FeedView feed() {
        return feed;
    }

    public boolean isPlaying() {
        return getVisibility() == VISIBLE;
    }

    public void play(List<Aweme> items, int index) {
        if (items == null || items.isEmpty()) return;
        feed.showItems(items, Math.max(0, Math.min(index, items.size() - 1)));
        setVisibility(VISIBLE);
        bringToFront();
        feed.play();
        feed.requestFocus();
    }

    public void close() {
        if (!isPlaying()) return;
        feed.stop();
        setVisibility(GONE);
        if (listener != null) listener.onInlineClosed();
    }

    public void resume() {
        if (isPlaying()) feed.play();
    }

    public void pause() {
        if (isPlaying()) feed.stop();
    }

    public void release() {
        feed.destroy();
    }
}
