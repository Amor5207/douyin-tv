package ink.pengfei.douyin.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import ink.pengfei.douyin.model.Aweme;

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

        FrameLayout back = new FrameLayout(c);
        int box = Ui.dp(c, 46);
        back.setClickable(true);
        back.setFocusable(false);
        back.setContentDescription("返回");
        back.setBackground(Ui.roundStroke(c, 0x66000000, 100, 0x40FFFFFF, 1));
        IconView icon = new IconView(c, IconView.BACK, 24);
        icon.setColor(0xFFFFFFFF);
        icon.setFocusable(false);
        icon.setClickable(false);
        back.addView(icon, new FrameLayout.LayoutParams(
                Ui.dp(c, 24), Ui.dp(c, 24), Gravity.CENTER));
        // 触摸直接接管，避免被播放层的手势吞掉点击
        back.setOnTouchListener((v, e) -> {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.setAlpha(0.55f);
            } else if (action == MotionEvent.ACTION_UP) {
                v.setAlpha(1f);
                close();
            } else if (action == MotionEvent.ACTION_CANCEL) {
                v.setAlpha(1f);
            }
            return true;
        });
        back.setOnClickListener(v -> close());
        FrameLayout.LayoutParams blp =
                new FrameLayout.LayoutParams(box, box, Gravity.TOP | Gravity.LEFT);
        blp.leftMargin = Ui.dp(c, 14);
        blp.topMargin = Ui.dp(c, 12);
        addView(back, blp);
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
