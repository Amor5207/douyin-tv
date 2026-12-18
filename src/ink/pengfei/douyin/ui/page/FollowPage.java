package ink.pengfei.douyin.ui.page;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import ink.pengfei.douyin.App;
import ink.pengfei.douyin.LiveRoomActivity;
import ink.pengfei.douyin.PlayerActivity;
import ink.pengfei.douyin.ProfileActivity;
import ink.pengfei.douyin.model.Aweme;
import ink.pengfei.douyin.model.Friend;
import ink.pengfei.douyin.model.LiveRoom;
import ink.pengfei.douyin.net.DouyinApi;
import ink.pengfei.douyin.ui.IconView;
import ink.pengfei.douyin.ui.Ui;
import ink.pengfei.douyin.ui.VideoPage;
import ink.pengfei.douyin.ui.widget.CardGrid;
import ink.pengfei.douyin.ui.widget.FocusScrollView;
import ink.pengfei.douyin.ui.widget.RoundFrame;
import ink.pengfei.douyin.util.Async;
import ink.pengfei.douyin.util.Images;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 关注页：顶部横向展示「正在直播 / 关注博主」，下方展示「关注视频动态」。 */
public class FollowPage extends ShellPage {
    private static final int INITIAL_TARGET_VIDEOS = 18;
    private static final int MAX_FOLLOW_FEED_BATCHES = 3;

    private final ShellHost host;
    private final FocusScrollView scroll;
    private final LinearLayout col;

    private LinearLayout liveHeaderRow;
    private TextView liveEmptyHint;
    private HorizontalScrollView liveScroll;
    private LinearLayout liveRow;

    private TextView authorsSummary;
    private HorizontalScrollView authorsScroll;
    private LinearLayout authorsRow;

    private TextView feedSummary;
    private ProgressBar feedSpinner;
    private CardGrid videoGrid;

    private final List<LiveRoom> liveRooms = new ArrayList<>();
    private final Map<String, LiveRoom> liveByAuthor = new LinkedHashMap<>();
    private final List<Friend> authors = new ArrayList<>();
    private final List<Aweme> videos = new ArrayList<>();
    private final Set<String> seenVideoIds = new HashSet<>();

    private boolean loadedOnce;
    private int loadedSession = -1;
    private long loadedFollowRevision = -1;

    private boolean liveLoading;
    private long authorsCursor;
    private boolean authorsMore;
    private boolean authorsLoading;

    private long feedCursor;
    private boolean feedMore;
    private int feedBatches;
    private int authorFallbackIdx;
    private boolean feedLoading;
    private TextView loginBtn;
    private TextView refreshBtn;

    public FollowPage(Context c, ShellHost host) {
        super(c);
        this.host = host;
        setBackgroundColor(Ui.BG);

        scroll = new FocusScrollView(c);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);

        col = Ui.column(c);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        Ui.padding(col, 56, 26, 56, 48);
        scroll.addView(col, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(scroll, new LayoutParams(-1, -1));

        rebuildStructure();
    }

    private void rebuildStructure() {
        col.removeAllViews();
        liveRow = null;
        authorsRow = null;
        videoGrid = null;
        loginBtn = null;
        refreshBtn = null;

        Context c = getContext();
        if (!App.get().api().loggedIn()) {
            LinearLayout card = Ui.column(c);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setBackground(Ui.roundStroke(c, Ui.SURFACE, 20, Ui.SEPARATOR, 1));
            Ui.padding(card, 36, 36, 36, 36);
            card.addView(Ui.bold(c, "登录后查看关注直播与动态", 20, Ui.TEXT));
            TextView sub = Ui.text(c, "扫码登录抖音账号即可同步关注的开播主播与最新视频。", 13.5f, Ui.TEXT_3, false);
            card.addView(sub, Ui.margin(-2, -2, 0, Ui.dp(c, 8), 0, Ui.dp(c, 22)));
            loginBtn = Ui.action(c, "扫码登录", IconView.USER, true);
            loginBtn.setOnClickListener(v -> host.openLogin());
            card.addView(loginBtn, Ui.lp(-2, -2));

            FrameLayout wrap = new FrameLayout(c);
            wrap.addView(card, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
            col.addView(wrap, new LinearLayout.LayoutParams(-1, Ui.dp(c, 420)));
            return;
        }

        // 1. 正在直播（横向）
        liveHeaderRow = Ui.row(c);
        liveHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView liveTitle = Ui.bold(c, "正在直播", 18, Ui.TEXT);
        liveHeaderRow.addView(liveTitle);
        liveEmptyHint = Ui.text(c, "检测中…", 13, Ui.TEXT_3, false);
        LinearLayout.LayoutParams hintLp = Ui.margin(0, -2, Ui.dp(c, 12), 0, 0, 0);
        hintLp.weight = 1f;
        liveHeaderRow.addView(liveEmptyHint, hintLp);
        refreshBtn = Ui.action(c, "刷新", IconView.REFRESH, false);
        refreshBtn.setOnClickListener(v -> {
            reloadAll();
            if (refreshBtn != null) refreshBtn.requestFocus();
        });
        liveHeaderRow.addView(refreshBtn);
        col.addView(liveHeaderRow, Ui.margin(-1, -2, 0, 0, 0, Ui.dp(c, 12)));

        liveScroll = new HorizontalScrollView(c);
        liveScroll.setFocusable(false);
        liveScroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        liveScroll.setHorizontalScrollBarEnabled(false);
        liveScroll.setClipChildren(false);
        liveScroll.setClipToPadding(false);
        liveRow = Ui.row(c);
        liveRow.setClipChildren(false);
        liveRow.setClipToPadding(false);
        liveScroll.addView(liveRow, new FrameLayout.LayoutParams(-2, -2));
        col.addView(liveScroll, Ui.margin(-1, -2, 0, 0, 0, Ui.dp(c, 22)));

        // 2. 已关注博主（横向）
        LinearLayout ah = Ui.row(c);
        ah.setGravity(Gravity.CENTER_VERTICAL);
        ah.addView(Ui.bold(c, "已关注博主", 16, Ui.TEXT));
        authorsSummary = Ui.text(c, "", 12.5f, Ui.TEXT_3, false);
        ah.addView(authorsSummary, Ui.margin(-2, -2, Ui.dp(c, 12), 0, 0, 0));
        col.addView(ah, Ui.margin(-1, -2, 0, 0, 0, Ui.dp(c, 10)));

        authorsScroll = new HorizontalScrollView(c);
        authorsScroll.setFocusable(false);
        authorsScroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        authorsScroll.setHorizontalScrollBarEnabled(false);
        authorsScroll.setClipChildren(false);
        authorsScroll.setClipToPadding(false);
        authorsRow = Ui.row(c);
        authorsRow.setClipChildren(false);
        authorsRow.setClipToPadding(false);
        authorsScroll.addView(authorsRow, new FrameLayout.LayoutParams(-2, -2));
        col.addView(authorsScroll, Ui.margin(-1, -2, 0, 0, 0, Ui.dp(c, 26)));

        // 3. 关注视频动态（5列海报网格）
        LinearLayout fh = Ui.row(c);
        fh.setGravity(Gravity.CENTER_VERTICAL);
        fh.addView(Ui.bold(c, "关注视频", 18, Ui.TEXT));
        feedSummary = Ui.text(c, "", 13, Ui.TEXT_3, false);
        LinearLayout.LayoutParams sumLp = Ui.margin(0, -2, Ui.dp(c, 12), 0, 0, 0);
        sumLp.weight = 1f;
        fh.addView(feedSummary, sumLp);
        feedSpinner = new ProgressBar(c);
        feedSpinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.PRIMARY));
        feedSpinner.setVisibility(GONE);
        fh.addView(feedSpinner, Ui.lp(Ui.dp(c, 20), Ui.dp(c, 20)));
        col.addView(fh, Ui.margin(-1, -2, 0, 0, 0, Ui.dp(c, 14)));

        videoGrid = new CardGrid(c);
        videoGrid.setOnPick(card -> {
            int pos = (Integer) card.payload;
            if (pos >= 0 && pos < videos.size()) {
                PlayerActivity.openList(c, new ArrayList<>(videos), pos);
            }
        });
        videoGrid.setOnNearEnd(this::loadMoreFeed);
        col.addView(videoGrid, Ui.lp(-1, -2));
    }

    @Override
    public void preload() {
        DouyinApi api = App.get().api();
        if (api.loggedIn() && !loadedOnce) reloadAll();
    }

    @Override
    public void onShow() {
        DouyinApi api = App.get().api();
        int sess = api.loginSessionVersion();
        long rev = api.followRevision();
        if (sess != loadedSession || rev != loadedFollowRevision || !loadedOnce) {
            reloadAll();
        }
    }

    public void reloadAll() {
        DouyinApi api = App.get().api();
        int sess = api.loginSessionVersion();
        loadedSession = sess;
        loadedFollowRevision = api.followRevision();
        loadedOnce = true;

        rebuildStructure();
        if (!api.loggedIn()) return;

        liveRooms.clear();
        liveByAuthor.clear();
        authors.clear();
        videos.clear();
        seenVideoIds.clear();
        authorsCursor = 0L;
        authorsMore = true;
        feedCursor = 0L;
        feedMore = true;
        feedBatches = 0;
        authorFallbackIdx = 0;

        loadLiveFollowing(sess);
        loadMoreAuthors(sess);
        loadMoreFeed();
    }

    private void loadLiveFollowing(final int sess) {
        if (liveLoading) return;
        liveLoading = true;
        liveEmptyHint.setText("正在检查开播状态…");
        Async.run(() -> {
            List<LiveRoom> out = new ArrayList<>();
            int offset = 0;
            for (int page = 0; page < 4; page++) {
                DouyinApi.FollowingLivePage res = App.get().api().followingLivePage(offset);
                out.addAll(res.rooms);
                if (!res.hasMore || res.nextOffset <= offset) break;
                offset = res.nextOffset;
            }
            return out;
        }, (rooms, err) -> {
            liveLoading = false;
            if (sess != loadedSession || liveRow == null) return;
            liveRooms.clear();
            liveByAuthor.clear();
            if (rooms != null) {
                for (LiveRoom r : rooms) {
                    if (r == null) continue;
                    liveRooms.add(r);
                    if (!r.ownerSecUid.isEmpty()) liveByAuthor.put(r.ownerSecUid, r);
                    if (!r.ownerId.isEmpty()) liveByAuthor.put("id:" + r.ownerId, r);
                }
            }
            renderLiveRow();
            updateAuthorLiveBadges();
            if (err != null) liveEmptyHint.setText("开播状态获取失败");
            else liveEmptyHint.setText(liveRooms.isEmpty() ? "当前暂无关注主播开播" : (liveRooms.size() + " 位主播正在直播"));
            liveScroll.setVisibility(liveRooms.isEmpty() ? GONE : VISIBLE);
        });
    }

    private void loadMoreAuthors(final int sess) {
        if (authorsLoading || !authorsMore || sess != loadedSession) return;
        authorsLoading = true;
        final long cur = authorsCursor;
        Async.run(() -> App.get().api().followingPage(cur), (res, err) -> {
            authorsLoading = false;
            if (sess != loadedSession || authorsRow == null) return;
            if (res == null) {
                authorsMore = false;
                if (authorsSummary != null && authors.isEmpty()) {
                    authorsSummary.setText(err == null ? "加载失败" : err.getMessage());
                }
                return;
            }
            int from = authors.size();
            authorsCursor = res.nextCursor;
            authorsMore = res.hasMore;
            authors.addAll(res.authors);
            appendAuthorsRow(from);
            // 如果主关注流条目很少且作者刚就位，触发补足一轮作品动态
            if (videos.size() < INITIAL_TARGET_VIDEOS && !feedLoading) {
                loadMoreFeed();
            }
        });
    }

    private boolean canLoadMoreFeed() {
        return feedMore || authorFallbackIdx < authors.size();
    }

    private void loadMoreFeed() {
        DouyinApi api = App.get().api();
        if (feedLoading || !api.loggedIn() || !canLoadMoreFeed()) return;
        final int sess = loadedSession;
        final long cur = feedCursor;
        final boolean tryPrimary = feedMore;
        feedLoading = true;
        if (feedSpinner != null) feedSpinner.setVisibility(VISIBLE);
        if (videos.isEmpty() && feedSummary != null) feedSummary.setText("正在加载关注视频…");

        Async.run(() -> {
            List<Aweme> batch = new ArrayList<>();
            long nextCursor = cur;
            boolean nextMore = tryPrimary;
            int nextAuthorIdx = authorFallbackIdx;

            if (tryPrimary) {
                try {
                    DouyinApi.FamiliarPage res = api.followFeedPage(cur);
                    if (res != null) {
                        batch.addAll(res.items);
                        nextCursor = res.nextCursor;
                        nextMore = res.hasMore;
                    } else {
                        nextMore = false;
                    }
                } catch (Exception ignored) {
                    nextMore = false;
                }
            }

            // 当主关注流条目偏少或已翻完时，顺次拉取已关注博主的最新作品补齐并持续支持加载更多
            if ((!nextMore || batch.size() < 8) && !authors.isEmpty() && nextAuthorIdx < authors.size()) {
                int pulled = 0;
                List<Aweme> extra = new ArrayList<>();
                while (nextAuthorIdx < authors.size() && pulled < 4) {
                    Friend f = authors.get(nextAuthorIdx++);
                    if (f == null || f.secUid == null || f.secUid.isEmpty()) continue;
                    pulled++;
                    try {
                        List<Aweme> posts = api.posts(f.secUid, 0L);
                        int take = 0;
                        for (Aweme a : posts) {
                            if (a != null && !a.id.isEmpty() && !a.images) {
                                a.authorFollowStatus = 1;
                                extra.add(a);
                                if (++take >= 5) break;
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
                Collections.sort(extra, (a, b) -> Long.compare(b.createTime, a.createTime));
                batch.addAll(extra);
            }

            return new FeedBatchResult(batch, nextCursor, nextMore, nextAuthorIdx);
        }, (res, err) -> {
            feedLoading = false;
            if (sess != loadedSession || videoGrid == null) return;
            if (feedSpinner != null) feedSpinner.setVisibility(GONE);
            if (res == null) {
                if (videos.isEmpty() && feedSummary != null) {
                    feedSummary.setText("动态加载失败，可点击刷新重试");
                }
                return;
            }
            feedCursor = res.nextCursor;
            feedMore = res.nextMore;
            authorFallbackIdx = res.nextAuthorIdx;

            int before = videos.size();
            for (Aweme item : res.items) {
                if (item != null && !item.id.isEmpty() && seenVideoIds.add(item.id)) {
                    videos.add(item);
                }
            }
            if (videos.size() > before) {
                if (before == 0) {
                    videoGrid.setData(toVideoCards(videos, 0));
                } else {
                    videoGrid.append(toVideoCards(videos, before));
                }
            }
            if (feedSummary != null) {
                if (videos.isEmpty()) {
                    feedSummary.setText(authors.isEmpty() && authorsLoading ? "正在同步关注列表…" : "暂无关注视频动态");
                } else {
                    feedSummary.setText("已加载 " + videos.size() + " 条动态"
                            + (canLoadMoreFeed() ? "（继续下滑加载更多）" : ""));
                }
            }

            // 首屏未填满时自动补齐到多行（最多 3 轮）
            if (videos.size() < INITIAL_TARGET_VIDEOS && canLoadMoreFeed() && feedBatches < MAX_FOLLOW_FEED_BATCHES) {
                feedBatches++;
                loadMoreFeed();
            }
            // 如果作者列表还能继续拉取以支撑后续加载更多，提前预拉一页作者
            if (authorFallbackIdx >= authors.size() - 2 && authorsMore) {
                loadMoreAuthors(sess);
            }
        });
    }

    private static final class FeedBatchResult {
        final List<Aweme> items;
        final long nextCursor;
        final boolean nextMore;
        final int nextAuthorIdx;

        FeedBatchResult(List<Aweme> items, long nextCursor, boolean nextMore, int nextAuthorIdx) {
            this.items = items;
            this.nextCursor = nextCursor;
            this.nextMore = nextMore;
            this.nextAuthorIdx = nextAuthorIdx;
        }
    }

    private List<CardGrid.Card> toVideoCards(List<Aweme> list, int from) {
        List<CardGrid.Card> cards = new ArrayList<>();
        for (int i = from; i < list.size(); i++) {
            Aweme item = list.get(i);
            String badge = item.durationMs > 0 ? VideoPage.fmt(item.durationMs) : "";
            CardGrid.Card card = new CardGrid.Card(item.id, item.cover, item.desc, badge);
            String author = item.authorName == null ? "" : item.authorName.trim();
            card.subtitle = author.isEmpty() ? "" : (author.startsWith("@") ? author : "@" + author);
            card.payload = i;
            cards.add(card);
        }
        return cards;
    }

    private void renderLiveRow() {
        if (liveRow == null) return;
        liveRow.removeAllViews();
        Context c = getContext();
        for (int i = 0; i < liveRooms.size(); i++) {
            final LiveRoom room = liveRooms.get(i);
            LinearLayout card = buildLiveCard(c, room);
            card.setOnClickListener(v -> LiveRoomActivity.open(c, room));
            liveRow.addView(card, Ui.margin(Ui.dp(c, 220), -2, 0, 0, Ui.dp(c, 14), 0));
        }
    }

    private LinearLayout buildLiveCard(Context c, final LiveRoom room) {
        final LinearLayout box = Ui.row(c);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setFocusable(true);
        box.setClickable(true);
        if (android.os.Build.VERSION.SDK_INT >= 26) box.setDefaultFocusHighlightEnabled(false);
        Ui.padding(box, 14, 12, 14, 12);
        box.setBackground(Ui.roundStroke(c, Ui.SURFACE, 14, Ui.SEPARATOR, 1));

        RoundFrame av = RoundFrame.circle(c);
        av.setBackgroundColor(0xFFFE2C55);
        av.setPadding(Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2), Ui.dp(c, 2));
        ImageView img = new ImageView(c);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        av.addView(img, new FrameLayout.LayoutParams(-1, -1));
        if (!room.avatar.isEmpty()) Images.load(room.avatar, img, Ui.dp(c, 46), 0);
        else if (!room.cover.isEmpty()) Images.load(room.cover, img, Ui.dp(c, 46), 0);
        box.addView(av, Ui.lp(Ui.dp(c, 46), Ui.dp(c, 46)));

        LinearLayout meta = Ui.column(c);
        Ui.padding(meta, 12, 0, 0, 0);
        LinearLayout top = Ui.row(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = Ui.bold(c, "LIVE", 10, Color.WHITE);
        Ui.padding(badge, 5, 1, 5, 1);
        badge.setBackground(Ui.pill(c, 0xFFFE2C55));
        top.addView(badge, Ui.margin(-2, -2, 0, 0, Ui.dp(c, 6), 0));
        final TextView nick = Ui.ellipsis(c, room.nick.isEmpty() ? "直播中" : room.nick, 14, Ui.TEXT, 1);
        nick.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        top.addView(nick, Ui.lp(0, -2, 1f));
        meta.addView(top);

        String titleStr = room.title.isEmpty()
                ? (room.viewers > 0 ? Ui.count(room.viewers) + " 在线" : "点击进入直播间")
                : room.title;
        final TextView sub = Ui.ellipsis(c, titleStr, 12, Ui.TEXT_3, 1);
        meta.addView(sub, Ui.margin(-1, -2, 0, Ui.dp(c, 3), 0, 0));
        box.addView(meta, Ui.lp(0, -2, 1f));

        box.setOnFocusChangeListener((v, has) -> {
            box.setBackground(Ui.roundStroke(c,
                    has ? Ui.FOCUS_FILL : Ui.SURFACE,
                    14,
                    has ? Ui.FOCUS_FILL : Ui.SEPARATOR,
                    has ? 0 : 1));
            nick.setTextColor(has ? Ui.ON_FOCUS : Ui.TEXT);
            sub.setTextColor(has ? Ui.ON_FOCUS : Ui.TEXT_3);
            if (has) box.animate().scaleX(1.03f).scaleY(1.03f).setDuration(120).start();
            else box.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
        });
        return box;
    }

    private void appendAuthorsRow(int from) {
        if (authorsRow == null) return;
        Context c = getContext();
        if (authorsSummary != null) {
            authorsSummary.setText(authors.isEmpty() ? "" : (authors.size() + " 位"));
        }
        for (int i = from; i < authors.size(); i++) {
            final int idx = i;
            final Friend f = authors.get(i);
            final LiveRoom live = findLive(f);
            LinearLayout chip = buildAuthorChip(c, f, idx, live);
            authorsRow.addView(chip, Ui.margin(Ui.dp(c, 118), -2, 0, 0, Ui.dp(c, 10), 0));
        }
    }

    private void updateAuthorLiveBadges() {
        if (authorsRow == null) return;
        for (int i = 0; i < authorsRow.getChildCount() && i < authors.size(); i++) {
            View child = authorsRow.getChildAt(i);
            Friend f = authors.get(i);
            LiveRoom live = findLive(f);
            child.setTag(live);
            View avWrap = (child instanceof LinearLayout && ((LinearLayout) child).getChildCount() > 0)
                    ? ((LinearLayout) child).getChildAt(0) : null;
            if (avWrap instanceof FrameLayout && ((FrameLayout) avWrap).getChildCount() >= 2) {
                View ring = ((FrameLayout) avWrap).getChildAt(0);
                View pill = ((FrameLayout) avWrap).getChildAt(1);
                ring.setBackgroundColor(live != null ? 0xFFFE2C55 : Ui.SURFACE);
                pill.setVisibility(live != null ? VISIBLE : GONE);
            }
        }
    }

    private LiveRoom findLive(Friend f) {
        if (f == null) return null;
        LiveRoom r = !f.secUid.isEmpty() ? liveByAuthor.get(f.secUid) : null;
        if (r == null && !f.id.isEmpty()) r = liveByAuthor.get("id:" + f.id);
        return r;
    }

    private LinearLayout buildAuthorChip(Context c, final Friend f, final int idx, LiveRoom initialLive) {
        final LinearLayout box = Ui.column(c);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setFocusable(true);
        box.setClickable(true);
        box.setTag(initialLive);
        if (android.os.Build.VERSION.SDK_INT >= 26) box.setDefaultFocusHighlightEnabled(false);
        Ui.padding(box, 10, 10, 10, 10);
        box.setBackground(Ui.roundStroke(c, Ui.SURFACE, 14, Ui.SEPARATOR, 1));

        FrameLayout avWrap = new FrameLayout(c);
        RoundFrame av = RoundFrame.circle(c);
        av.setBackgroundColor(initialLive != null ? 0xFFFE2C55 : Ui.SURFACE);
        Ui.padding(av, 2, 2, 2, 2);
        ImageView img = new ImageView(c);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        av.addView(img, new FrameLayout.LayoutParams(-1, -1));
        if (f.avatar != null && !f.avatar.isEmpty()) Images.load(f.avatar, img, Ui.dp(c, 48), 0);
        avWrap.addView(av, new FrameLayout.LayoutParams(Ui.dp(c, 48), Ui.dp(c, 48), Gravity.CENTER));

        TextView pill = Ui.bold(c, "LIVE", 9, Color.WHITE);
        Ui.padding(pill, 4, 1, 4, 1);
        pill.setBackground(Ui.pill(c, 0xFFFE2C55));
        pill.setVisibility(initialLive != null ? VISIBLE : GONE);
        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        avWrap.addView(pill, pp);
        box.addView(avWrap, Ui.lp(Ui.dp(c, 54), Ui.dp(c, 54)));

        final TextView name = Ui.text(c, f.name == null || f.name.isEmpty() ? "抖音博主" : f.name, 12.5f, Ui.TEXT, false);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        box.addView(name, Ui.margin(-1, -2, 0, Ui.dp(c, 7), 0, 0));

        box.setOnClickListener(v -> {
            Object tag = box.getTag();
            LiveRoom live = (tag instanceof LiveRoom) ? (LiveRoom) tag : null;
            ProfileActivity.open(c, f.secUid, f.name, live);
        });
        box.setOnFocusChangeListener((v, has) -> {
            box.setBackground(Ui.roundStroke(c,
                    has ? Ui.FOCUS_FILL : Ui.SURFACE,
                    14,
                    has ? Ui.FOCUS_FILL : Ui.SEPARATOR,
                    has ? 0 : 1));
            name.setTextColor(has ? Ui.ON_FOCUS : Ui.TEXT);
            if (has) {
                box.animate().scaleX(1.04f).scaleY(1.04f).setDuration(110).start();
                if (idx >= authors.size() - 4 && authorsMore) loadMoreAuthors(loadedSession);
            } else {
                box.animate().scaleX(1f).scaleY(1f).setDuration(110).start();
            }
        });
        return box;
    }

    @Override
    public void focusFirst() {
        if (loginBtn != null && loginBtn.isShown()) {
            loginBtn.requestFocus();
            return;
        }
        if (liveRow != null && liveRow.getChildCount() > 0 && liveScroll.getVisibility() == VISIBLE) {
            liveRow.getChildAt(0).requestFocus();
            return;
        }
        if (authorsRow != null && authorsRow.getChildCount() > 0) {
            authorsRow.getChildAt(0).requestFocus();
            return;
        }
        if (videoGrid != null && videoGrid.getChildCount() > 0) {
            videoGrid.focusFirst();
            return;
        }
        if (refreshBtn != null && refreshBtn.isShown()) refreshBtn.requestFocus();
    }

    @Override
    public boolean onBack() {
        if (scroll.getScrollY() > Ui.dp(getContext(), 20)) {
            scroll.smoothScrollTo(0, 0);
            focusFirst();
            return true;
        }
        return false;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            int code = event.getKeyCode();
            View cur = findFocus();
            if (cur != null && code == KeyEvent.KEYCODE_DPAD_UP) {
                boolean hasLive = liveScroll != null && liveScroll.getVisibility() == VISIBLE && liveRow != null && liveRow.getChildCount() > 0;
                boolean hasAuthors = authorsRow != null && authorsRow.getChildCount() > 0;
                boolean hasRefresh = refreshBtn != null && refreshBtn.isShown();
                if (cur == refreshBtn) {
                    host.onTabStep(-1);
                    return true;
                }
                if (liveRow != null && isChildOf(liveRow, cur)) {
                    if (hasRefresh) {
                        scroll.smoothScrollTo(0, 0);
                        refreshBtn.requestFocus();
                    } else {
                        host.onTabStep(-1);
                    }
                    return true;
                }
                if (authorsRow != null && isChildOf(authorsRow, cur)) {
                    if (hasLive) {
                        liveRow.getChildAt(0).requestFocus();
                    } else if (hasRefresh) {
                        scroll.smoothScrollTo(0, 0);
                        refreshBtn.requestFocus();
                    } else {
                        host.onTabStep(-1);
                    }
                    return true;
                }
                if (videoGrid != null && isChildOf(videoGrid, cur)) {
                    View up = cur.focusSearch(View.FOCUS_UP);
                    if (up == null || !isChildOf(videoGrid, up)) {
                        if (hasAuthors) {
                            authorsRow.getChildAt(0).requestFocus();
                            return true;
                        }
                        if (hasLive) {
                            liveRow.getChildAt(0).requestFocus();
                            return true;
                        }
                        if (hasRefresh) {
                            scroll.smoothScrollTo(0, 0);
                            refreshBtn.requestFocus();
                            return true;
                        }
                        host.onTabStep(-1);
                        return true;
                    }
                }
            } else if (cur != null && cur == refreshBtn && code == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (liveRow != null && liveRow.getChildCount() > 0 && liveScroll.getVisibility() == VISIBLE) {
                    liveRow.getChildAt(0).requestFocus();
                    return true;
                }
                if (authorsRow != null && authorsRow.getChildCount() > 0) {
                    authorsRow.getChildAt(0).requestFocus();
                    return true;
                }
                if (videoGrid != null && videoGrid.getChildCount() > 0) {
                    videoGrid.focusFirst();
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private static boolean isChildOf(ViewGroup parent, View child) {
        View v = child;
        while (v != null) {
            if (v == parent) return true;
            if (!(v.getParent() instanceof View)) return false;
            v = (View) v.getParent();
        }
        return false;
    }
}
