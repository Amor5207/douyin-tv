package ink.pengfei.douyin.ui.page;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import ink.pengfei.douyin.App;
import ink.pengfei.douyin.PlayerActivity;
import ink.pengfei.douyin.model.Aweme;
import ink.pengfei.douyin.net.DouyinApi;
import ink.pengfei.douyin.ui.IconView;
import ink.pengfei.douyin.ui.Ui;
import ink.pengfei.douyin.ui.VideoPage;
import ink.pengfei.douyin.ui.widget.CardGrid;
import ink.pengfei.douyin.ui.widget.FocusScrollView;
import ink.pengfei.douyin.util.Async;
import ink.pengfei.douyin.util.Images;
import ink.pengfei.douyin.util.ShareHub;

import java.util.ArrayList;
import java.util.List;

/** 大屏搜索页：支持遥控器输入、历史搜索、手机扫码局域网输中文关键词、结果网格与全屏连播。 */
public class SearchPage extends ShellPage {
    private final ShellHost host;
    private final FocusScrollView scroll;
    private final LinearLayout col;
    private EditText input;
    private TextView searchBtn;
    private TextView qrToggleBtn;
    private LinearLayout historyRow;
    private LinearLayout qrPanel;
    private TextView statusText;
    private ProgressBar spinner;
    private CardGrid grid;

    private final List<Aweme> results = new ArrayList<>();
    private String activeKeyword = "";
    private String activeSearchId = "";
    private String activeBacktrace = "";
    private int nextOffset = 0;
    private boolean hasMore = false;
    private boolean loading = false;
    private int searchGeneration = 0;
    private long lastPage1LoadedAt = 0L;
    private boolean qrExpanded = true;

    public SearchPage(Context c, ShellHost host) {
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

        buildUi(c);
    }

    private void buildUi(Context c) {
        // 顶部搜索输入行
        LinearLayout bar = Ui.row(c);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setClipChildren(false);

        input = new EditText(c);
        input.setHint("输入关键词（确认键唤起键盘，或手机扫码输入）");
        input.setHintTextColor(Ui.TEXT_3);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(16);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setPadding(Ui.dp(c, 18), Ui.dp(c, 10), Ui.dp(c, 18), Ui.dp(c, 10));
        input.setBackground(Ui.round(c, Ui.SURFACE, 14));
        input.setOnFocusChangeListener((v, has) -> {
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(has ? Ui.SURFACE_2 : Ui.SURFACE);
            bg.setCornerRadius(Ui.dp(c, 14));
            if (has) bg.setStroke(Ui.dp(c, 2), Ui.FOCUS_RING);
            input.setBackground(bg);
        });
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                hideIme();
                performSearch(input.getText().toString());
                return true;
            }
            return false;
        });
        input.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    hideIme();
                    performSearch(input.getText().toString());
                    return true;
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP && event.getRepeatCount() == 0) {
                    hideIme();
                    if (host != null) host.onTabStep(-1);
                    return true;
                }
            }
            return false;
        });
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(0, Ui.dp(c, 48), 1f);
        bar.addView(input, ip);

        searchBtn = Ui.action(c, "搜索", IconView.SEARCH, true);
        searchBtn.setOnClickListener(v -> {
            hideIme();
            performSearch(input.getText().toString());
        });
        bar.addView(searchBtn, Ui.margin(-2, Ui.dp(c, 48), Ui.dp(c, 12), 0, 0, 0));

        qrToggleBtn = Ui.action(c, "手机扫码输入", IconView.SHARE, false);
        qrToggleBtn.setOnClickListener(v -> {
            qrExpanded = !qrExpanded;
            updateQrPanel();
        });
        bar.addView(qrToggleBtn, Ui.margin(-2, Ui.dp(c, 48), Ui.dp(c, 10), 0, 0, 0));

        col.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        // 历史搜索行
        historyRow = Ui.row(c);
        historyRow.setGravity(Gravity.CENTER_VERTICAL);
        historyRow.setClipChildren(false);
        col.addView(historyRow, Ui.margin(-1, -2, 0, Ui.dp(c, 14), 0, 0));
        refreshHistoryChips();

        // 手机扫码输入卡片（同一 Wi-Fi 下手机扫一扫直接输入中文关键词）
        qrPanel = Ui.row(c);
        qrPanel.setGravity(Gravity.CENTER_VERTICAL);
        qrPanel.setBackground(Ui.round(c, Ui.SURFACE, 18));
        Ui.padding(qrPanel, 24, 18, 24, 18);
        col.addView(qrPanel, Ui.margin(-1, -2, 0, Ui.dp(c, 18), 0, 0));
        rebuildQrPanel();

        // 状态栏（加载中 / 结果数）
        LinearLayout statusRow = Ui.row(c);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        spinner = new ProgressBar(c);
        spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.PRIMARY));
        spinner.setVisibility(GONE);
        statusRow.addView(spinner, Ui.margin(Ui.dp(c, 22), Ui.dp(c, 22), 0, 0, Ui.dp(c, 10), 0));
        statusText = Ui.text(c, "", 14, Ui.TEXT_2, false);
        statusRow.addView(statusText, new LinearLayout.LayoutParams(-2, -2));
        col.addView(statusRow, Ui.margin(-1, -2, 0, Ui.dp(c, 12), 0, Ui.dp(c, 12)));

        // 视频结果网格
        grid = new CardGrid(c);
        grid.setOnPick(card -> {
            if (!(card.payload instanceof Integer)) return;
            int idx = (Integer) card.payload;
            if (idx < 0 || idx >= results.size()) return;
            openResultPlayer(idx);
        });
        grid.setOnNearEnd(() -> {
            // 刚渲染完第 1 页时不立即自动翻页（避免初始落焦首卡瞬间连打第 2 页触发风控），
            // 且自动翻页最多到 48 条。
            if (android.os.SystemClock.elapsedRealtime() - lastPage1LoadedAt < 2500L) return;
            if (!loading && hasMore && !activeKeyword.isEmpty() && results.size() < 48) {
                loadMore();
            }
        });
        col.addView(grid, new LinearLayout.LayoutParams(-1, -2));
    }

    private void rebuildQrPanel() {
        Context c = getContext();
        qrPanel.removeAllViews();
        String url = ShareHub.get() != null ? ShareHub.get().searchUrl() : "http://" + ShareHub.lanIp() + ":8899/search";
        Bitmap qr = Images.qr(url, Ui.dp(c, 148));

        FrameLayout qrWrap = new FrameLayout(c);
        qrWrap.setBackground(Ui.round(c, Color.WHITE, 12));
        Ui.padding(qrWrap, 8, 8, 8, 8);
        ImageView iv = new ImageView(c);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (qr != null) iv.setImageBitmap(qr);
        qrWrap.addView(iv, new FrameLayout.LayoutParams(Ui.dp(c, 128), Ui.dp(c, 128)));
        qrPanel.addView(qrWrap, Ui.margin(Ui.dp(c, 144), Ui.dp(c, 144), 0, 0, Ui.dp(c, 22), 0));

        LinearLayout info = Ui.column(c);
        info.addView(Ui.bold(c, "手机扫码快速搜索", 18, Ui.TEXT));
        TextView desc = Ui.text(c, "手机与设备连接同一 Wi-Fi，扫码即可直接用手机键盘输入中文关键词，提交后大屏立刻出结果。",
                13, Ui.TEXT_3, false);
        desc.setPadding(0, Ui.dp(c, 6), 0, Ui.dp(c, 8));
        info.addView(desc);
        info.addView(Ui.bold(c, url, 15, Ui.ACCENT_TEXT));
        qrPanel.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));
        updateQrPanel();
    }

    private void updateQrPanel() {
        qrPanel.setVisibility(qrExpanded ? VISIBLE : GONE);
        qrToggleBtn.setText(qrExpanded ? "收起扫码" : "手机扫码输入");
    }

    private static final String[] QUICK_TOPICS = {"4K风景", "音乐现场", "美食教程", "科技数码", "旅行vlog"};
    private final List<String> hotTopics = new ArrayList<>();
    private boolean hotLoading;

    private void loadHotTopicsIfNeeded() {
        if (hotLoading || !hotTopics.isEmpty()) return;
        hotLoading = true;
        Async.run(() -> App.get().api().hotSearchWords(6), (list, err) -> {
            hotLoading = false;
            if (list != null && !list.isEmpty()) {
                hotTopics.clear();
                hotTopics.addAll(list);
                if (App.get().store().searchHistory().isEmpty()) {
                    refreshHistoryChips();
                }
            }
        });
    }

    private void refreshHistoryChips() {
        Context c = getContext();
        boolean hadHistoryFocus = historyRow != null && historyRow.hasFocus();
        historyRow.removeAllViews();
        List<String> hist = App.get().store().searchHistory();
        historyRow.setVisibility(VISIBLE);
        if (hist.isEmpty()) {
            loadHotTopicsIfNeeded();
            TextView label = Ui.text(c, hotTopics.isEmpty() ? "推荐词：" : "热搜：", 13, Ui.TEXT_3, false);
            historyRow.addView(label, Ui.margin(-2, -2, 0, 0, Ui.dp(c, 8), 0));
            TextView firstChip = null;
            List<String> topics = hotTopics.isEmpty() ? java.util.Arrays.asList(QUICK_TOPICS) : hotTopics;
            for (String kw : topics) {
                TextView chip = makeChip(c, kw, false);
                if (firstChip == null) firstChip = chip;
                chip.setOnClickListener(v -> {
                    input.setText(kw);
                    input.setSelection(kw.length());
                    performSearch(kw);
                });
                historyRow.addView(chip, Ui.margin(-2, Ui.dp(c, 34), 0, 0, Ui.dp(c, 8), 0));
            }
            if (hadHistoryFocus && firstChip != null) firstChip.requestFocus();
            return;
        }
        TextView label = Ui.text(c, "最近：", 13, Ui.TEXT_3, false);
        historyRow.addView(label, Ui.margin(-2, -2, 0, 0, Ui.dp(c, 8), 0));
        int limit = Math.min(hist.size(), 7);
        TextView firstChip = null;
        for (int i = 0; i < limit; i++) {
            final String kw = hist.get(i);
            TextView chip = makeChip(c, kw, false);
            if (firstChip == null) firstChip = chip;
            chip.setOnClickListener(v -> {
                input.setText(kw);
                input.setSelection(kw.length());
                performSearch(kw);
            });
            historyRow.addView(chip, Ui.margin(-2, Ui.dp(c, 34), 0, 0, Ui.dp(c, 8), 0));
        }
        TextView clearBtn = makeChip(c, "清空", true);
        clearBtn.setOnClickListener(v -> {
            App.get().store().clearSearchHistory();
            refreshHistoryChips();
        });
        historyRow.addView(clearBtn, Ui.margin(-2, Ui.dp(c, 34), Ui.dp(c, 4), 0, 0, 0));
        if (hadHistoryFocus && firstChip != null) firstChip.requestFocus();
    }

    private TextView makeChip(Context c, String text, boolean subtle) {
        TextView tv = Ui.text(c, text, 13, subtle ? Ui.TEXT_3 : Ui.TEXT_2, false);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setFocusable(true);
        tv.setClickable(true);
        if (android.os.Build.VERSION.SDK_INT >= 26) tv.setDefaultFocusHighlightEnabled(false);
        Ui.padding(tv, 14, 0, 14, 0);
        tv.setBackground(Ui.pill(c, Ui.SURFACE));
        tv.setOnFocusChangeListener((v, has) -> {
            tv.setBackground(Ui.pill(c, has ? Ui.FOCUS_FILL : Ui.SURFACE));
            tv.setTextColor(has ? Ui.ON_FOCUS : (subtle ? Ui.TEXT_3 : Ui.TEXT_2));
        });
        return tv;
    }

    public void searchFromRemote(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) return;
        String kw = keyword.trim();
        if (input != null) {
            input.setText(kw);
            input.setSelection(kw.length());
        }
        performSearch(kw, true);
    }

    public void performSearch(String rawKeyword) {
        performSearch(rawKeyword, false);
    }

    private void performSearch(String rawKeyword, boolean fromRemote) {
        final String kw = rawKeyword == null ? "" : rawKeyword.trim();
        if (kw.isEmpty()) {
            if (host != null) host.toast("请输入搜索关键词");
            return;
        }
        if (loading && kw.equals(activeKeyword)) return;
        activeKeyword = kw;
        activeSearchId = "";
        activeBacktrace = "";
        nextOffset = 0;
        hasMore = false;
        loading = true;
        final int gen = ++searchGeneration;
        results.clear();
        grid.clear();
        qrExpanded = false;
        updateQrPanel();
        App.get().store().addSearchHistory(kw);
        refreshHistoryChips();

        spinner.setVisibility(VISIBLE);
        statusText.setText("正在搜索「" + kw + "」…");

        Async.run(() -> App.get().api().searchVideos(kw, 0, "", ""), (res, err) -> {
            if (gen != searchGeneration) return;
            loading = false;
            spinner.setVisibility(GONE);
            if (err != null || res == null) {
                statusText.setText("搜索失败：" + (err == null ? "网络异常" : err.getMessage()));
                return;
            }
            activeSearchId = res.searchId;
            activeBacktrace = res.backtrace;
            nextOffset = res.nextOffset;
            hasMore = res.hasMore;
            if (res.items.isEmpty()) {
                if (res.verificationRequired) {
                    long rem = App.get().api().searchCooldownRemainingSec();
                    statusText.setText("搜索触发频控保护，已冷却 " + (rem > 0 ? rem : 60)
                            + " 秒；建议直接用下方手机扫码粘贴抖音分享链接一键投屏（不受搜索频控影响）");
                    qrExpanded = true;
                    updateQrPanel();
                } else {
                    statusText.setText("未找到「" + kw + "」相关视频（可换词重试）");
                }
                return;
            }
            results.addAll(res.items);
            lastPage1LoadedAt = android.os.SystemClock.elapsedRealtime();
            grid.setData(toCards(results, 0));
            statusText.setText("「" + kw + "」已加载 " + results.size() + " 条视频（选中即可全屏连播）");
            if (isShown() && (fromRemote || hasFocus() || getRootView().findFocus() == null)) {
                grid.focusFirst();
            }
        });
    }

    private void loadMore() {
        if (loading || !hasMore || activeKeyword.isEmpty()) return;
        loading = true;
        final int gen = searchGeneration;
        final String kw = activeKeyword;
        final int offset = nextOffset;
        final String sid = activeSearchId;
        final String bt = activeBacktrace;
        spinner.setVisibility(VISIBLE);
        Async.run(() -> App.get().api().searchVideos(kw, offset, sid, bt), (res, err) -> {
            if (gen != searchGeneration) return;
            loading = false;
            spinner.setVisibility(GONE);
            if (err != null || res == null || res.items.isEmpty()) {
                hasMore = false;
                if (res != null && res.verificationRequired) {
                    statusText.setText("搜索被风控限制，已停止加载，稍后再试");
                }
                return;
            }
            if (res.searchId != null && !res.searchId.isEmpty()) activeSearchId = res.searchId;
            if (res.backtrace != null && !res.backtrace.isEmpty()) activeBacktrace = res.backtrace;
            nextOffset = res.nextOffset;
            hasMore = res.hasMore;
            int from = results.size();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (Aweme old : results) seen.add(old.id);
            for (Aweme a : res.items) {
                if (seen.add(a.id)) results.add(a);
            }
            if (results.size() > from) {
                grid.append(toCards(results, from));
                statusText.setText("「" + kw + "」已加载 " + results.size() + " 条视频");
            }
        });
    }

    private List<CardGrid.Card> toCards(List<Aweme> list, int from) {
        List<CardGrid.Card> out = new ArrayList<>();
        for (int i = from; i < list.size(); i++) {
            Aweme a = list.get(i);
            String dur = a.durationMs > 0 ? VideoPage.fmt(a.durationMs) : "";
            CardGrid.Card card = new CardGrid.Card(a.id, a.cover, a.desc, dur);
            if (a.diggCount > 0) card.topBadge = "♥ " + Ui.count(a.diggCount);
            card.subtitle = (a.authorName != null && !a.authorName.isEmpty()) ? ("@" + a.authorName) : "";
            card.payload = i;
            out.add(card);
        }
        return out;
    }

    private void openResultPlayer(int index) {
        PlayerActivity.Pager pager = new PlayerActivity.Pager() {
            @Override public boolean hasMore() {
                return hasMore && !activeKeyword.isEmpty();
            }

            @Override public List<Aweme> loadMore() throws Exception {
                DouyinApi.SearchPageResult r = App.get().api().searchVideos(activeKeyword, nextOffset, activeSearchId, activeBacktrace);
                if (r == null) {
                    hasMore = false;
                    return new ArrayList<>();
                }
                if (r.searchId != null && !r.searchId.isEmpty()) activeSearchId = r.searchId;
                if (r.backtrace != null && !r.backtrace.isEmpty()) activeBacktrace = r.backtrace;
                nextOffset = r.nextOffset;
                hasMore = r.hasMore && !r.items.isEmpty();
                return r.items;
            }
        };
        PlayerActivity.openFeed(getContext(), results, index, false, pager);
    }

    private void hideIme() {
        try {
            InputMethodManager imm = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
        } catch (Throwable ignored) {}
    }

    private View firstFocusable(ViewGroup vg) {
        for (int i = 0; i < vg.getChildCount(); i++) {
            View ch = vg.getChildAt(i);
            if (ch.getVisibility() != VISIBLE) continue;
            if (ch.isFocusable()) return ch;
            if (ch instanceof ViewGroup) {
                View found = firstFocusable((ViewGroup) ch);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Override
    public void onShow() {
        rebuildQrPanel();
        refreshHistoryChips();
        if (ShareHub.get() != null) {
            ShareHub.get().setSearchListener(keyword -> post(() -> {
                input.setText(keyword);
                input.setSelection(keyword.length());
                performSearch(keyword);
            }));
        }
    }

    @Override
    public void onHide() {
        hideIme();
    }

    @Override
    public void onDestroy() {
        if (ShareHub.get() != null) ShareHub.get().setSearchListener(null);
    }

    @Override
    public boolean onBack() {
        hideIme();
        if (scroll.getScrollY() > Ui.dp(getContext(), 20)) {
            scroll.smoothScrollTo(0, 0);
        }
        return false;
    }

    @Override
    public void focusFirst() {
        if (input != null) input.requestFocus();
    }

    public void onAccountChanged() {
        searchGeneration++;
        loading = false;
        hasMore = false;
        nextOffset = 0;
        activeKeyword = "";
        activeSearchId = "";
        activeBacktrace = "";
        results.clear();
        if (input != null) input.setText("");
        if (spinner != null) spinner.setVisibility(GONE);
        if (statusText != null) statusText.setText("");
        if (grid != null) grid.clear();
        qrExpanded = true;
        updateQrPanel();
        refreshHistoryChips();
    }
}
