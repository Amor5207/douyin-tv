package ink.pengfei.douyin.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.DisplayMetrics;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import ink.pengfei.douyin.App;
import ink.pengfei.douyin.model.Aweme;
import ink.pengfei.douyin.model.CommentItem;
import ink.pengfei.douyin.net.DouyinApi;
import ink.pengfei.douyin.ui.widget.FocusScrollView;
import ink.pengfei.douyin.ui.widget.RoundFrame;
import ink.pengfei.douyin.util.Async;
import ink.pengfei.douyin.util.Images;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 大屏右侧半透明评论抽屉：
 * - 视频在左侧/背景继续正常播放，不打断观看；
 * - 支持一级热门评论遥控器上下滚动与触底自动翻页；
 * - 支持按确认键展开/收起二级回复、继续加载更多回复；
 * - 支持短按返回键或左方向键平滑收起。
 */
public class CommentDrawerView extends FrameLayout {
    public interface Listener {
        void onDismissed();
        void onOpenUser(String secUid, String nickname);
        void onTotalUpdated(long total);
        void onTogglePlayPause();
    }

    private final Aweme aweme;
    private final Listener listener;
    private final LinearLayout panel;
    private final TextView titleView;
    private final FocusScrollView scroll;
    private final LinearLayout threadsBox;
    private final LinearLayout footerBox;
    private final int panelWidthPx;

    private final Set<String> seenCids = new HashSet<>();
    private final List<ThreadHolder> threads = new ArrayList<>();
    private long nextCursor = 0L;
    private boolean hasMore = true;
    private boolean loading = false;
    private boolean closing = false;
    private boolean backDown = false;
    private int requestGen = 0;

    private static final class ThreadHolder {
        final CommentItem root;
        LinearLayout box;
        LinearLayout primaryCard;
        TextView replyHintView;
        LinearLayout repliesSection;
        LinearLayout replyItemsCol;
        LinearLayout replyActionsRow;
        TextView moreRepliesBtn;
        TextView collapseRepliesBtn;

        final List<CommentItem> replies = new ArrayList<>();
        final Set<String> replyCids = new HashSet<>();
        boolean expanded = false;
        boolean replyLoading = false;
        boolean initialReplyFetched = false;
        boolean hasMoreReplies = false;
        long replyCursor = 0L;

        ThreadHolder(CommentItem root) {
            this.root = root;
        }

        long displayReplyTotal() {
            return Math.max(root.replyTotal, replies.size());
        }
    }

    public CommentDrawerView(Context c, Aweme aweme, Listener listener) {
        super(c);
        this.aweme = aweme;
        this.listener = listener;
        setClickable(true);
        setFocusable(false);
        setClipChildren(false);

        GradientDrawable scrim = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x12000000, 0x38000000, 0x80000000});
        setBackground(scrim);
        setOnClickListener(v -> dismiss());

        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        panelWidthPx = Math.max(Ui.dp(c, 340),
                Math.min(Ui.dp(c, 424), Math.round(dm.widthPixels * 0.44f)));

        panel = Ui.column(c);
        panel.setClickable(true);
        panel.setFocusable(true);
        panel.setFocusableInTouchMode(true);
        if (android.os.Build.VERSION.SDK_INT >= 26) panel.setDefaultFocusHighlightEnabled(false);
        panel.setBackground(Ui.roundStroke(c, 0xEE141A18, 20, Ui.SEPARATOR, 1));
        panel.setElevation(Ui.dp(c, 16));

        // 顶部标题栏
        LinearLayout header = Ui.row(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Ui.padding(header, 18, 15, 18, 13);
        long initCount = aweme == null ? 0L : aweme.commentCount;
        titleView = Ui.bold(c, initCount > 0 ? ("评论 · " + Ui.count(initCount)) : "评论", 17, Ui.VIDEO_TEXT);
        header.addView(titleView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView hint = Ui.text(c, "← / 返回 收起", 11.5f, Ui.TEXT_3, false);
        header.addView(hint, Ui.lp(-2, -2));
        panel.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View divider = new View(c);
        divider.setBackgroundColor(Ui.SEPARATOR);
        panel.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(c, 1))));

        // 滚动列表区
        scroll = new FocusScrollView(c);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setOnNearBottom(this::loadMore);

        LinearLayout contentCol = Ui.column(c);
        contentCol.setClipChildren(false);
        contentCol.setClipToPadding(false);
        Ui.padding(contentCol, 14, 10, 14, 18);

        threadsBox = Ui.column(c);
        threadsBox.setClipChildren(false);
        threadsBox.setClipToPadding(false);
        contentCol.addView(threadsBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        footerBox = Ui.column(c);
        footerBox.setGravity(Gravity.CENTER_HORIZONTAL);
        contentCol.addView(footerBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll.addView(contentCol, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LayoutParams pp = new LayoutParams(panelWidthPx, LayoutParams.MATCH_PARENT, Gravity.END);
        pp.topMargin = Ui.dp(c, 10);
        pp.bottomMargin = Ui.dp(c, 10);
        pp.rightMargin = Ui.dp(c, 12);
        addView(panel, pp);

        setAlpha(0f);
        panel.setTranslationX(panelWidthPx * 0.45f);
        animate().alpha(1f).setDuration(180).setInterpolator(Ui.ease()).start();
        panel.animate().translationX(0f).setDuration(210).setInterpolator(Ui.ease()).start();

        panel.requestFocus();
        loadFirstPage();
    }

    public void focusInitial() {
        if (!threads.isEmpty() && threads.get(0).primaryCard != null) {
            threads.get(0).primaryCard.requestFocus();
        } else {
            View f = firstFocusable(footerBox);
            if (f != null) f.requestFocus();
            else panel.requestFocus();
        }
    }

    public void dismiss() {
        if (closing) return;
        closing = true;
        requestGen++;
        animate().cancel();
        panel.animate().cancel();
        animate().alpha(0f).setDuration(160).setInterpolator(Ui.ease()).start();
        panel.animate().translationX(panelWidthPx * 0.45f).setDuration(160)
                .setInterpolator(Ui.ease())
                .withEndAction(this::detachSelf)
                .start();
    }

    public void dismissImmediately() {
        if (closing) return;
        closing = true;
        requestGen++;
        animate().cancel();
        panel.animate().cancel();
        detachSelf();
    }

    private void detachSelf() {
        if (getParent() instanceof ViewGroup) {
            ((ViewGroup) getParent()).removeView(this);
        }
        if (listener != null) listener.onDismissed();
    }

    private void loadFirstPage() {
        if (aweme == null || aweme.id == null || aweme.id.isEmpty()) {
            renderEmpty("暂无可展示的评论");
            return;
        }
        loading = false;
        nextCursor = 0L;
        hasMore = true;
        seenCids.clear();
        threads.clear();
        threadsBox.removeAllViews();
        panel.setFocusable(true);
        panel.requestFocus();
        renderFooterLoading("正在加载热门评论…", true);
        fetchPage(true);
    }

    private void loadMore() {
        if (loading || !hasMore || closing || threads.isEmpty()) return;
        renderFooterLoading("正在加载更多评论…", false);
        fetchPage(false);
    }

    private void fetchPage(final boolean first) {
        if (loading || closing || aweme == null) return;
        loading = true;
        final int gen = ++requestGen;
        final long cursor = first ? 0L : nextCursor;
        Async.run(() -> App.get().api().commentPage(
                aweme.id, aweme.authorUid, aweme.authorSecUid, cursor, 20), (page, error) -> {
            if (closing || gen != requestGen || !isAttachedToWindow()) return;
            loading = false;
            if (error != null || page == null) {
                if (threads.isEmpty()) {
                    renderRetry("评论加载失败，请重试");
                } else {
                    renderFooterRetry();
                }
                return;
            }
            if (page.total > 0) {
                long bestTotal = Math.max(page.total, aweme.commentCount);
                titleView.setText("评论 · " + Ui.count(bestTotal));
                if (listener != null && bestTotal != aweme.commentCount) {
                    listener.onTotalUpdated(bestTotal);
                }
            }
            nextCursor = page.nextCursor;
            hasMore = page.hasMore;

            int beforeCount = threads.size();
            for (CommentItem item : page.items) {
                String key = item.cid.isEmpty() ? (item.userName + "|" + item.text) : item.cid;
                if (!seenCids.add(key)) continue;
                ThreadHolder holder = buildThread(item);
                threads.add(holder);
                threadsBox.addView(holder.box, Ui.margin(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, Ui.dp(getContext(), 8)));
            }

            if (threads.isEmpty()) {
                hasMore = false;
                renderEmpty("还没有人发表评论");
                return;
            }

            panel.setFocusable(false);
            panel.setFocusableInTouchMode(false);
            if (first && beforeCount == 0) {
                threads.get(0).primaryCard.requestFocus();
            }
            if (hasMore) {
                renderFooterHint("继续向下滚动加载更多");
            } else {
                renderFooterHint("— 已显示全部热门评论 —");
            }
        });
    }

    private ThreadHolder buildThread(final CommentItem item) {
        final Context c = getContext();
        final ThreadHolder h = new ThreadHolder(item);
        h.box = Ui.column(c);
        h.box.setClipChildren(false);
        h.box.setClipToPadding(false);

        h.primaryCard = buildCommentCard(item, false, h);
        h.primaryCard.setOnClickListener(v -> onPrimaryCommentClick(h));
        h.box.addView(h.primaryCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        h.repliesSection = Ui.row(c);
        h.repliesSection.setVisibility(GONE);
        h.repliesSection.setClipChildren(false);
        h.repliesSection.setClipToPadding(false);

        View guideLine = new View(c);
        guideLine.setBackground(Ui.round(c, 0x36C6ED92, 2));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(Ui.dp(c, 2), ViewGroup.LayoutParams.MATCH_PARENT);
        glp.leftMargin = Ui.dp(c, 16);
        glp.rightMargin = Ui.dp(c, 10);
        glp.topMargin = Ui.dp(c, 4);
        glp.bottomMargin = Ui.dp(c, 4);
        h.repliesSection.addView(guideLine, glp);

        LinearLayout repliesRight = Ui.column(c);
        repliesRight.setClipChildren(false);
        repliesRight.setClipToPadding(false);

        h.replyItemsCol = Ui.column(c);
        h.replyItemsCol.setClipChildren(false);
        repliesRight.addView(h.replyItemsCol, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        h.replyActionsRow = Ui.row(c);
        h.replyActionsRow.setGravity(Gravity.CENTER_VERTICAL);
        h.replyActionsRow.setClipChildren(false);

        h.moreRepliesBtn = makeReplyActionPill(c, "展开更多回复 ▾", true);
        h.moreRepliesBtn.setId(View.generateViewId());
        h.moreRepliesBtn.setOnClickListener(v -> fetchMoreReplies(h, true));
        h.replyActionsRow.addView(h.moreRepliesBtn, Ui.margin(-2, Ui.dp(c, 32), 0, 0, Ui.dp(c, 8), 0));

        h.collapseRepliesBtn = makeReplyActionPill(c, "收起 ▴", false);
        h.collapseRepliesBtn.setId(View.generateViewId());
        h.collapseRepliesBtn.setOnClickListener(v -> collapseReplies(h, true));
        h.replyActionsRow.addView(h.collapseRepliesBtn, Ui.lp(-2, Ui.dp(c, 32)));

        h.moreRepliesBtn.setNextFocusRightId(h.collapseRepliesBtn.getId());
        h.collapseRepliesBtn.setNextFocusLeftId(h.moreRepliesBtn.getId());

        repliesRight.addView(h.replyActionsRow, Ui.margin(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, Ui.dp(c, 4), 0, Ui.dp(c, 2)));

        h.repliesSection.addView(repliesRight, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        h.box.addView(h.repliesSection, Ui.margin(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, Ui.dp(c, 6), 0, 0));

        // 预装内联回复缓存
        for (CommentItem sub : item.inlineReplies) {
            String key = sub.cid.isEmpty() ? (sub.userName + "|" + sub.text) : sub.cid;
            if (h.replyCids.add(key)) {
                h.replies.add(sub);
            }
        }
        updateReplyControls(h);
        return h;
    }

    private LinearLayout buildCommentCard(final CommentItem item, final boolean isReply,
                                          final ThreadHolder holderIfRoot) {
        final Context c = getContext();
        final LinearLayout card = Ui.row(c);
        card.setFocusable(true);
        card.setClickable(true);
        card.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        if (android.os.Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
        int padH = isReply ? 10 : 12;
        int padV = isReply ? 8 : 10;
        Ui.padding(card, padH, padV, padH, padV);

        final Runnable paint = () -> {
            boolean f = card.hasFocus();
            if (f) {
                card.setBackground(Ui.roundStroke(c, 0x2EC6ED92, isReply ? 11 : 14, Ui.FOCUS_RING, 1.6f));
            } else {
                card.setBackground(Ui.round(c, isReply ? 0x10FFFFFF : 0x16FFFFFF, isReply ? 11 : 14));
            }
        };
        paint.run();
        card.setOnFocusChangeListener((v, has) -> paint.run());

        // 头像
        int avatarDp = isReply ? 22 : 30;
        RoundFrame avatarBox = RoundFrame.circle(c);
        avatarBox.setBackgroundColor(0xFF2B3531);
        String nick = item.userName == null || item.userName.isEmpty() ? "抖" : item.userName;
        String initial = nick.substring(0, nick.offsetByCodePoints(0, 1));
        TextView initTv = Ui.bold(c, initial, isReply ? 10 : 12, 0xFFC6ED92);
        initTv.setGravity(Gravity.CENTER);
        avatarBox.addView(initTv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        ImageView avatarIv = new ImageView(c);
        avatarIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatarBox.addView(avatarIv, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (item.userAvatar != null && !item.userAvatar.isEmpty()) {
            Images.load(item.userAvatar, avatarIv, Ui.dp(c, avatarDp + 4), 0);
        }
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(c, avatarDp), Ui.dp(c, avatarDp));
        alp.topMargin = Ui.dp(c, 2);
        alp.rightMargin = Ui.dp(c, isReply ? 8 : 10);
        card.addView(avatarBox, alp);

        // 右侧正文列
        LinearLayout bodyCol = Ui.column(c);

        // 第一行：昵称 + 作者/置顶标签 + 点赞数
        LinearLayout nameRow = Ui.row(c);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView nameTv = Ui.text(c, item.userName, isReply ? 12f : 12.5f, 0xC8FFFFFF, true);
        nameTv.setSingleLine(true);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        nameTv.setMaxWidth(Ui.dp(c, isReply ? 150 : 185));
        nameRow.addView(nameTv, Ui.lp(-2, -2));

        if (item.isAuthor) {
            nameRow.addView(makeTagBadge(c, "作者", Ui.VIDEO_ACCENT, Color.WHITE),
                    Ui.margin(-2, -2, Ui.dp(c, 6), 0, 0, 0));
        }
        if (item.pinned && !isReply) {
            nameRow.addView(makeTagBadge(c, "置顶", 0x2EC6ED92, 0xFFC6ED92),
                    Ui.margin(-2, -2, Ui.dp(c, 5), 0, 0, 0));
        }

        nameRow.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
        if (item.diggCount > 0) {
            int likeColor = item.diggCount >= 1000 ? 0xFFFF7A90 : 0x8CFFFFFF;
            TextView diggTv = Ui.text(c, "♥ " + Ui.count(item.diggCount), 11f, likeColor, false);
            nameRow.addView(diggTv, Ui.margin(-2, -2, Ui.dp(c, 6), 0, 0, 0));
        }
        bodyCol.addView(nameRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 第二行：评论内容
        TextView contentTv = Ui.text(c, "", isReply ? 13f : 14f, 0xF5FFFFFF, false);
        contentTv.setLineSpacing(Ui.dp(c, 3.5f), 1f);
        contentTv.setMaxLines(12);
        contentTv.setEllipsize(TextUtils.TruncateAt.END);
        if (isReply && item.replyToUserName != null && !item.replyToUserName.isEmpty()) {
            String prefix = "回复 @" + item.replyToUserName + "：";
            SpannableString sp = new SpannableString(prefix + item.text);
            sp.setSpan(new ForegroundColorSpan(0xFFC6ED92), 2, prefix.length() - 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            contentTv.setText(sp);
        } else {
            contentTv.setText(item.text);
        }
        bodyCol.addView(contentTv, Ui.margin(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                0, Ui.dp(c, 4), 0, Ui.dp(c, 5)));

        // 第三行：时间 · IP属地 + 作者赞过 + 展开回复提示
        LinearLayout metaRow = Ui.row(c);
        metaRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView metaTv = Ui.text(c, formatMeta(item), 11f, 0x85FFFFFF, false);
        metaTv.setSingleLine(true);
        metaRow.addView(metaTv, Ui.lp(-2, -2));

        if (item.authorDigged) {
            metaRow.addView(makeTagBadge(c, "作者赞过", 0x26FF4D6D, 0xFFFF859D),
                    Ui.margin(-2, -2, Ui.dp(c, 6), 0, 0, 0));
        }

        metaRow.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
        if (!isReply && holderIfRoot != null) {
            TextView replyHint = Ui.text(c, "", 11.5f, 0xFFC6ED92, true);
            replyHint.setSingleLine(true);
            holderIfRoot.replyHintView = replyHint;
            metaRow.addView(replyHint, Ui.margin(-2, -2, Ui.dp(c, 8), 0, 0, 0));
        }
        bodyCol.addView(metaRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        card.addView(bodyCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return card;
    }

    private void onPrimaryCommentClick(final ThreadHolder h) {
        if (h.displayReplyTotal() > 0) {
            if (h.expanded) {
                collapseReplies(h, false);
            } else {
                expandReplies(h);
            }
            return;
        }
        openCommentUser(h.root);
    }

    private void openCommentUser(CommentItem item) {
        if (item == null || item.userSecUid == null || item.userSecUid.isEmpty()) return;
        String secUid = item.userSecUid;
        String name = item.userName;
        dismissImmediately();
        if (listener != null) listener.onOpenUser(secUid, name);
    }

    private void expandReplies(final ThreadHolder h) {
        h.expanded = true;
        h.repliesSection.setVisibility(VISIBLE);
        rebuildReplyViews(h, 0);
        updateReplyControls(h);
        if (!h.initialReplyFetched && (h.replies.size() < h.root.replyTotal || h.replies.isEmpty())) {
            fetchMoreReplies(h, false);
        }
    }

    private void collapseReplies(final ThreadHolder h, boolean focusParent) {
        boolean focusInsideReplies = h.repliesSection.hasFocus();
        h.expanded = false;
        h.repliesSection.setVisibility(GONE);
        updateReplyControls(h);
        if (focusParent || focusInsideReplies) {
            h.primaryCard.requestFocus();
        }
    }

    private void rebuildReplyViews(final ThreadHolder h, int startIndex) {
        Context c = getContext();
        if (startIndex == 0) h.replyItemsCol.removeAllViews();
        for (int i = Math.max(0, startIndex); i < h.replies.size(); i++) {
            final CommentItem sub = h.replies.get(i);
            LinearLayout subCard = buildCommentCard(sub, true, null);
            subCard.setOnClickListener(v -> openCommentUser(sub));
            h.replyItemsCol.addView(subCard, Ui.margin(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    0, 0, 0, Ui.dp(c, 5)));
        }
    }

    private void fetchMoreReplies(final ThreadHolder h, final boolean fromMoreButton) {
        if (h.replyLoading || closing || aweme == null || h.root.cid.isEmpty()) return;
        h.replyLoading = true;
        updateReplyControls(h);
        final long cursor = h.initialReplyFetched ? h.replyCursor : 0L;
        final int gen = requestGen;
        Async.run(() -> App.get().api().commentReplies(
                aweme.id, h.root.cid, aweme.authorUid, aweme.authorSecUid, cursor, 10), (page, err) -> {
            if (closing || gen != requestGen || !isAttachedToWindow()) return;
            h.replyLoading = false;
            if (err != null || page == null) {
                updateReplyControls(h);
                Ui.notice(CommentDrawerView.this, "回复加载失败，请重试");
                return;
            }
            h.initialReplyFetched = true;
            h.replyCursor = page.nextCursor;
            h.hasMoreReplies = page.hasMore;
            if (page.total > h.root.replyTotal) h.root.replyTotal = page.total;

            int oldSize = h.replies.size();
            for (CommentItem sub : page.items) {
                String key = sub.cid.isEmpty() ? (sub.userName + "|" + sub.text) : sub.cid;
                if (h.replyCids.add(key)) {
                    h.replies.add(sub);
                }
            }
            if (h.replies.size() > oldSize && h.expanded) {
                rebuildReplyViews(h, oldSize);
            }
            boolean moreWasFocused = h.moreRepliesBtn != null && h.moreRepliesBtn.hasFocus();
            updateReplyControls(h);
            if (fromMoreButton && moreWasFocused) {
                if (oldSize < h.replyItemsCol.getChildCount()) {
                    h.replyItemsCol.getChildAt(oldSize).requestFocus();
                } else if (h.moreRepliesBtn.getVisibility() == VISIBLE) {
                    h.moreRepliesBtn.requestFocus();
                } else {
                    h.collapseRepliesBtn.requestFocus();
                }
            }
        });
    }

    private void updateReplyControls(final ThreadHolder h) {
        long total = h.displayReplyTotal();
        if (h.replyHintView != null) {
            if (total <= 0) {
                h.replyHintView.setVisibility(GONE);
            } else {
                h.replyHintView.setVisibility(VISIBLE);
                if (h.replyLoading && !h.expanded) {
                    h.replyHintView.setText("加载中…");
                } else if (h.expanded) {
                    h.replyHintView.setText("收起回复 ▴");
                } else {
                    h.replyHintView.setText("展开 " + Ui.count(total) + " 条回复 ▾");
                }
            }
        }
        if (h.moreRepliesBtn != null) {
            boolean canFetchMore = h.hasMoreReplies
                    || (!h.initialReplyFetched && h.replies.size() < total);
            if (h.replyLoading) {
                h.moreRepliesBtn.setVisibility(VISIBLE);
                h.moreRepliesBtn.setText("正在加载回复…");
            } else if (canFetchMore) {
                long remain = Math.max(0L, total - h.replies.size());
                h.moreRepliesBtn.setVisibility(VISIBLE);
                h.moreRepliesBtn.setText(remain > 0
                        ? ("展开更多回复（" + Ui.count(remain) + "）▾")
                        : "展开更多回复 ▾");
            } else {
                h.moreRepliesBtn.setVisibility(GONE);
            }
        }
    }

    private static TextView makeTagBadge(Context c, String text, int bgColor, int fgColor) {
        TextView tv = Ui.text(c, text, 9.5f, fgColor, true);
        tv.setBackground(Ui.round(c, bgColor, 4));
        tv.setPadding(Ui.dp(c, 5), Ui.dp(c, 1.5f), Ui.dp(c, 5), Ui.dp(c, 1.5f));
        tv.setSingleLine(true);
        return tv;
    }

    private static TextView makeReplyActionPill(Context c, String label, boolean accentText) {
        final TextView tv = Ui.text(c, label, 11.5f, accentText ? 0xFFC6ED92 : Ui.TEXT_2, true);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setFocusable(true);
        tv.setClickable(true);
        if (android.os.Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);
        Ui.padding(tv, 12, 0, 12, 0);
        final Runnable paint = () -> {
            boolean f = tv.hasFocus();
            tv.setBackground(Ui.pill(c, f ? 0xFFC6ED92 : 0x1AFFFFFF));
            tv.setTextColor(f ? 0xFF121F09 : (accentText ? 0xFFC6ED92 : 0xCCFFFFFF));
            tv.setTypeface(Typeface.defaultFromStyle(f || accentText ? Typeface.BOLD : Typeface.NORMAL));
        };
        paint.run();
        tv.setOnFocusChangeListener((v, has) -> paint.run());
        return tv;
    }

    private void renderFooterLoading(String text, boolean large) {
        Context c = getContext();
        footerBox.removeAllViews();
        LinearLayout box = Ui.row(c);
        box.setGravity(Gravity.CENTER);
        Ui.padding(box, 12, large ? 48 : 14, 12, large ? 48 : 14);
        ProgressBar bar = new ProgressBar(c);
        bar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.PRIMARY));
        box.addView(bar, Ui.margin(Ui.dp(c, 20), Ui.dp(c, 20), 0, 0, Ui.dp(c, 10), 0));
        box.addView(Ui.text(c, text, 12.5f, Ui.TEXT_3, false), Ui.lp(-2, -2));
        footerBox.addView(box, Ui.lp(-1, -2));
    }

    private void renderFooterHint(String text) {
        Context c = getContext();
        footerBox.removeAllViews();
        TextView tv = Ui.text(c, text, 11.5f, Ui.TEXT_3, false);
        tv.setGravity(Gravity.CENTER);
        Ui.padding(tv, 12, 12, 12, 8);
        footerBox.addView(tv, Ui.lp(-1, -2));
    }

    private void renderFooterRetry() {
        Context c = getContext();
        footerBox.removeAllViews();
        TextView btn = makeReplyActionPill(c, "加载更多失败，点击重试", true);
        btn.setOnClickListener(v -> loadMore());
        footerBox.addView(btn, Ui.margin(-2, Ui.dp(c, 36), 0, Ui.dp(c, 8), 0, Ui.dp(c, 8)));
    }

    private void renderRetry(String msg) {
        Context c = getContext();
        footerBox.removeAllViews();
        LinearLayout box = Ui.column(c);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        Ui.padding(box, 16, 56, 16, 36);
        box.addView(Ui.text(c, msg, 13.5f, Ui.TEXT_2, false));
        TextView retry = Ui.action(c, "重试", IconView.REFRESH, false);
        retry.setOnClickListener(v -> loadFirstPage());
        box.addView(retry, Ui.margin(Ui.dp(c, 132), Ui.dp(c, 40), 0, Ui.dp(c, 14), 0, 0));
        footerBox.addView(box, Ui.lp(-1, -2));
        panel.setFocusable(false);
        retry.requestFocus();
    }

    private void renderEmpty(String msg) {
        Context c = getContext();
        footerBox.removeAllViews();
        LinearLayout box = Ui.column(c);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        Ui.padding(box, 16, 64, 16, 36);
        box.addView(Ui.text(c, msg, 13.5f, Ui.TEXT_3, false));
        TextView closeBtn = makeReplyActionPill(c, "收起评论区", false);
        closeBtn.setOnClickListener(v -> dismiss());
        box.addView(closeBtn, Ui.margin(-2, Ui.dp(c, 36), 0, Ui.dp(c, 16), 0, 0));
        footerBox.addView(box, Ui.lp(-1, -2));
        panel.setFocusable(false);
        closeBtn.requestFocus();
    }

    private static String formatMeta(CommentItem item) {
        String timeStr = formatRelativeTime(item.createTimeMs);
        if (item.ipLabel != null && !item.ipLabel.isEmpty()) {
            return timeStr.isEmpty() ? item.ipLabel : (timeStr + " · " + item.ipLabel);
        }
        return timeStr;
    }

    private static String formatRelativeTime(long tsMs) {
        if (tsMs <= 0L) return "";
        long diff = Math.max(0L, System.currentTimeMillis() - tsMs);
        long min = diff / 60000L;
        if (min < 1L) return "刚刚";
        if (min < 60L) return min + "分钟前";
        long hr = min / 60L;
        if (hr < 24L) return hr + "小时前";
        long day = hr / 24L;
        if (day == 1L) return "昨天";
        if (day < 30L) return day + "天前";
        try {
            Date d = new Date(tsMs);
            Date now = new Date();
            if (d.getYear() == now.getYear()) {
                return new SimpleDateFormat("MM-dd", Locale.US).format(d);
            }
            return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(d);
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static View firstFocusable(View root) {
        if (root == null || root.getVisibility() != VISIBLE) return null;
        if (root.isFocusable()) return root;
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                View f = firstFocusable(g.getChildAt(i));
                if (f != null) return f;
            }
        }
        return null;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        int act = event.getAction();
        if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_ESCAPE
                || key == KeyEvent.KEYCODE_BUTTON_B) {
            if (act == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) backDown = true;
                return true;
            }
            if (act == KeyEvent.ACTION_UP) {
                boolean fire = backDown && !event.isCanceled();
                backDown = false;
                if (fire) dismiss();
                return true;
            }
            return true;
        }
        if (act == KeyEvent.ACTION_DOWN) {
            if (key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && event.getRepeatCount() == 0) {
                if (listener != null) listener.onTogglePlayPause();
                return true;
            }
            View focused = findFocus();
            if (key == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (focused != null && focused.getNextFocusLeftId() != View.NO_ID) {
                    View left = panel.findViewById(focused.getNextFocusLeftId());
                    if (left != null && left.isShown()) {
                        left.requestFocus();
                        return true;
                    }
                }
                if (event.getRepeatCount() == 0) dismiss();
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (focused != null && focused.getNextFocusRightId() != View.NO_ID) {
                    View right = panel.findViewById(focused.getNextFocusRightId());
                    if (right != null && right.isShown()) {
                        right.requestFocus();
                    }
                }
                return true;
            }
            if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN) {
                int dir = key == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : View.FOCUS_DOWN;
                if (focused != null && focused != panel) {
                    View next = FocusFinder.getInstance().findNextFocus(panel, focused, dir);
                    if (next != null) {
                        next.requestFocus(dir);
                        if (dir == View.FOCUS_DOWN) scroll.checkNearBottom();
                    }
                    return true;
                }
                focusInitial();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }
}
