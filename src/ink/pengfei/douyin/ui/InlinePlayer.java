package ink.pengfei.douyin.ui;

import android.content.Context;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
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

    /** 可续页的列表（搜索结果这类）：快到头时由宿主补下一页，其它入口不传就行。 */
    public interface Pager {
        boolean hasMore();

        List<Aweme> loadMore() throws Exception;
    }

    private final FeedView feed;
    private Listener listener;
    private Pager pager;
    private boolean loadingMore;
    /** 已经摆好卡片的起始位置，等 play() 之后那一帧开始放大。 */
    private boolean expandPending;
    /** 卡片展开到全屏的时长，和右侧面板让位一致。 */
    private static final int EXPAND_MS = 150;

    public InlinePlayer(Context c, FeedView.Host host) {
        super(c);
        setBackgroundColor(0xFF000000);
        setVisibility(GONE);

        feed = new FeedView(c);
        feed.setHost(host);
        feed.setFullscreen(true);
        feed.setNearEndListener(this::fillMore);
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

    /** 续页：有 Pager 就补下一页，没有就什么都不做（和原来一样到末尾就停）。 */
    public void setPager(Pager p) {
        pager = p;
        loadingMore = false;
    }

    private void fillMore() {
        final Pager p = pager;
        if (p == null || loadingMore || !p.hasMore() || !isPlaying()) return;
        loadingMore = true;
        ink.pengfei.douyin.util.Async.run(p::loadMore, (list, error) -> {
            loadingMore = false;
            if (list == null || list.isEmpty() || !isPlaying()) return;
            feed.addItems(list);
        });
    }

    public boolean isPlaying() {
        return getVisibility() == VISIBLE;
    }

    /**
     * 触摸版：从被点的卡片展开到全屏。只在这里摆好起始位置/缩放，
     * 真正放大由 play() 之后的第一帧来做，避免先闪一下全屏再跳回卡片。
     */
    public void expandFrom(View src) {
        if (src == null || !Ui.hasTouch(getContext())) return;
        View parent = getParent() instanceof View ? (View) getParent() : null;
        int pw = parent != null ? parent.getWidth() : getWidth();
        int ph = parent != null ? parent.getHeight() : getHeight();
        int sw = src.getWidth();
        int sh = src.getHeight();
        if (pw <= 0 || ph <= 0 || sw <= 0 || sh <= 0) return;
        int[] sl = new int[2];
        int[] pl = new int[2];
        src.getLocationOnScreen(sl);
        if (parent != null) parent.getLocationOnScreen(pl);
        animate().cancel();
        setPivotX(0f);
        setPivotY(0f);
        setScaleX(sw / (float) pw);
        setScaleY(sh / (float) ph);
        setTranslationX(sl[0] - pl[0]);
        setTranslationY(sl[1] - pl[1]);
        setAlpha(0.4f);
        expandPending = true;
    }

    private void runExpand() {
        animate().alpha(1f).scaleX(1f).scaleY(1f)
                .translationX(0f).translationY(0f)
                .setDuration(EXPAND_MS)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /** 复位成铺满、无缩放（没有展开动画时，或收起之后）。 */
    private void resetExpand() {
        expandPending = false;
        animate().cancel();
        setScaleX(1f);
        setScaleY(1f);
        setTranslationX(0f);
        setTranslationY(0f);
        setAlpha(1f);
    }

    public void play(List<Aweme> items, int index) {
        if (items == null || items.isEmpty()) return;
        feed.showItems(items, Math.max(0, Math.min(index, items.size() - 1)));
        setVisibility(VISIBLE);
        bringToFront();
        if (expandPending) {
            expandPending = false;
            post(this::runExpand);
        }
        feed.play();
        feed.requestFocus();
    }

    public void close() {
        if (!isPlaying()) return;
        feed.stop();
        // 收起就断掉续页来源：下次可能是别的页面借这一层播，别把上一处的列表续进来
        pager = null;
        loadingMore = false;
        resetExpand();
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
