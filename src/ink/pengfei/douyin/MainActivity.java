package ink.pengfei.douyin;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.FocusFinder;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import ink.pengfei.douyin.model.Aweme;
import ink.pengfei.douyin.model.Friend;
import ink.pengfei.douyin.net.DouyinApi;
import ink.pengfei.douyin.ui.FeedView;
import ink.pengfei.douyin.ui.IconView;
import ink.pengfei.douyin.ui.Ui;
import ink.pengfei.douyin.ui.page.LivePage;
import ink.pengfei.douyin.ui.page.MePage;
import ink.pengfei.douyin.ui.page.SearchPage;
import ink.pengfei.douyin.ui.page.ShellHost;
import ink.pengfei.douyin.ui.page.ShellPage;
import ink.pengfei.douyin.ui.widget.TvDialog;
import ink.pengfei.douyin.ui.widget.FocusScrollView;
import ink.pengfei.douyin.util.Async;
import ink.pengfei.douyin.util.Diag;
import ink.pengfei.douyin.util.Store;
import ink.pengfei.douyin.util.Theme;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity implements FeedView.Host {
    private static final int REQ_LOGIN = 100;
    private static final int REQ_SWITCH_ACCOUNT = 101;
    private static final int TOP_BAR_H = 56;
    private static final String[] TAB_NAMES = {"直播", "推荐", "搜索", "我的"};
    private static final int TAB_LIVE = 0, TAB_FEED = 1, TAB_SEARCH = 2, TAB_ME = 3;

    private FrameLayout root;
    private FrameLayout pageHost;
    private FrameLayout loadingLayer;
    private LinearLayout refreshPill;
    private TextView refreshPillLabel;
    private TextView loadingText;
    private TextView retryBtn;
    private FeedView feed;
    private FrameLayout dockHost;
    private View dockDivider;
    private LinearLayout dockPillGroup;
    private boolean dockOpen;
    private boolean streamChromeVisible;
    private final FrameLayout[] tabViews = new FrameLayout[TAB_NAMES.length];
    private final TextView[] tabLabels = new TextView[TAB_NAMES.length];
    private final View[] tabLines = new View[TAB_NAMES.length];
    private final ShellPage[] pages = new ShellPage[TAB_NAMES.length];
    private final View[] contentFocus = new View[TAB_NAMES.length];
    private int selected = TAB_FEED;
    private boolean switchingTab;
    private boolean tabConfirmDown;
    private boolean backDown;
    private boolean otherTabsPreloaded;
    private boolean feedLoading;
    private boolean feedReplacing;
    private boolean feedReplacingAccount;
    private int feedAccountSession;
    private String feedAccountId = "";
    private int feedRequestVersion;
    private int feedNoGrowthRetries;
    private static int feedHistorySyncedSession;
    private static long lastHistorySyncAt;
    private static volatile boolean historySyncInFlight;
    private ProgressBar loadingSpinner;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable startupDockAutoHide = new Runnable() {
        @Override public void run() {
            if (isFinishing() || isDestroyed()) return;
            if (!dockOpen || (selected != TAB_FEED && selected != TAB_LIVE)) return;
            dockOpen = false;
            if (selected == TAB_FEED && feed != null) {
                feed.dismissChromeIfOpen(false);
            } else if (selected == TAB_LIVE && pages[TAB_LIVE] instanceof LivePage) {
                ((LivePage) pages[TAB_LIVE]).dismissInfoIfOpen(false);
            }
            streamChromeVisible = false;
            updateDockAppearance(true);
            paintTabs();
            if (selected == TAB_FEED) {
                if (retryBtn != null && retryBtn.isShown()) retryBtn.requestFocus();
                else if (feed != null) feed.requestFocus();
            } else if (pages[TAB_LIVE] != null) {
                pages[TAB_LIVE].requestFocus();
            }
        }
    };

    private void scheduleDockAutoHide() {
        handler.removeCallbacks(startupDockAutoHide);
        if (!dockOpen) return;
        if (selected == TAB_FEED) {
            if (feed != null && !feed.items().isEmpty()) {
                handler.postDelayed(startupDockAutoHide, 6000L);
            }
        } else if (selected == TAB_LIVE) {
            handler.postDelayed(startupDockAutoHide, 6000L);
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        App.get().accounts().syncCurrentSessionToVault();
        if (savedInstanceState == null && !App.isColdStartAccountPicked()) {
            if (App.get().accounts().count() > 0) {
                startActivity(new Intent(this, AccountPickerActivity.class)
                        .putExtra(AccountPickerActivity.EXTRA_COLD_START, true));
                overridePendingTransition(0, 0);
                finish();
                return;
            }
            if (!App.get().api().loggedIn()) {
                startActivity(new Intent(this, LoginActivity.class));
                overridePendingTransition(0, 0);
                finish();
                return;
            }
            App.markColdStartAccountPicked();
        }
        if (toLoginIfNeeded()) return;
        Theme.applyWindow(this);
        buildRoot();
        feedAccountSession = App.get().api().loginSessionVersion();
        feedAccountId = App.get().accounts().activeAccountId();
        App.get().api().seedRecentGids(App.get().store().recentSeenTail(20));
        if (savedInstanceState != null) {
            selectTab(savedInstanceState.getInt("tab", TAB_FEED), true);
        } else {
            dockOpen = true;
            updateDockAppearance(false);
            focusNavTab(TAB_FEED, false);
        }
        ink.pengfei.douyin.update.UpdateManager.cleanup(this);
        preloadOtherTabs();
        loadFeed();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("tab", selected);
        super.onSaveInstanceState(state);
    }

    // ---------------------------------------------------------------- layout

    private void buildRoot() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);

        feed = new FeedView(this);
        feed.setFilterSeenFromStore(true);
        feed.setHost(this);
        feed.setFullscreen(true);
        root.addView(feed, match());

        pageHost = new FrameLayout(this);
        pageHost.setBackgroundColor(Ui.BG);
        pageHost.setVisibility(View.GONE);
        root.addView(pageHost, match());

        buildLoadingLayer();
        buildTopDock();
        updateDockAppearance();
        root.getViewTreeObserver().addOnGlobalFocusChangeListener((previous, next) -> {
            if (isUnder(pageHost, next)) contentFocus[selected] = next;
        });

        setContentView(root);
    }

    private void buildTopDock() {
        dockHost = new FrameLayout(this);
        dockHost.setClipChildren(false);
        root.addView(dockHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, TOP_BAR_H), Gravity.TOP));

        dockPillGroup = Ui.row(this);
        dockPillGroup.setGravity(Gravity.CENTER_VERTICAL);
        dockPillGroup.setClipChildren(false);
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int index = i;
            FrameLayout tab = new FrameLayout(this);
            tab.setFocusable(true);
            tab.setClickable(true);
            tab.setId(View.generateViewId());
            tab.setContentDescription(TAB_NAMES[i]);
            tab.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            if (android.os.Build.VERSION.SDK_INT >= 26) tab.setDefaultFocusHighlightEnabled(false);
            Ui.padding(tab, 18, 0, 18, 0);

            TextView label = Ui.text(this, TAB_NAMES[i], 15, Ui.TEXT_2, false);
            label.setSingleLine(true);
            label.setGravity(Gravity.CENTER);
            label.setShadowLayer(Ui.dp(this, 3), 0, Ui.dp(this, 1), 0x77000000);
            FrameLayout.LayoutParams lpLabel = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            tab.addView(label, lpLabel);

            View underline = new View(this);
            FrameLayout.LayoutParams lpLine = new FrameLayout.LayoutParams(
                    Ui.dp(this, 22), Ui.dp(this, 3), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            lpLine.bottomMargin = Ui.dp(this, 2);
            tab.addView(underline, lpLine);

            tabViews[i] = tab;
            tabLabels[i] = label;
            tabLines[i] = underline;
            tab.setOnFocusChangeListener((v, has) -> {
                if (has && !dockOpen && !switchingTab) {
                    dockOpen = true;
                    updateDockAppearance(true);
                    scheduleDockAutoHide();
                }
                paintTabs();
            });
            tab.setOnClickListener(v -> onNavTabConfirm(index));
            dockPillGroup.addView(tab, Ui.margin(-2, Ui.dp(this, 36),
                    i == 0 ? 0 : Ui.dp(this, 10), 0, 0, 0));
        }
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        dockHost.addView(dockPillGroup, pillLp);

        dockDivider = new View(this);
        dockDivider.setBackgroundColor(Ui.SEPARATOR);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1)), Gravity.BOTTOM);
        dockHost.addView(dockDivider, dlp);

        for (int i = 0; i < tabViews.length; i++) {
            final int index = i;
            View tab = tabViews[i];
            tab.setNextFocusLeftId(tabViews[Math.max(0, i - 1)].getId());
            tab.setNextFocusRightId(tabViews[Math.min(tabViews.length - 1, i + 1)].getId());
            tab.setNextFocusUpId(tab.getId());
            tab.setOnKeyListener((v, key, event) -> {
                if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                        || key == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN) {
                        if (event.getRepeatCount() == 0) tabConfirmDown = true;
                        return true;
                    }
                    if (event.getAction() == KeyEvent.ACTION_UP) {
                        boolean fire = tabConfirmDown && !event.isCanceled();
                        tabConfirmDown = false;
                        if (fire) onNavTabConfirm(index);
                        return true;
                    }
                    return true;
                }
                if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
                    handler.removeCallbacks(startupDockAutoHide);
                    enterCurrentTab();
                    return true;
                }
                if (key == KeyEvent.KEYCODE_DPAD_LEFT) {
                    handler.removeCallbacks(startupDockAutoHide);
                    if (index > 0) focusNavTab(index - 1, true);
                    else scheduleDockAutoHide();
                    return true;
                }
                if (key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    handler.removeCallbacks(startupDockAutoHide);
                    if (index < tabViews.length - 1) focusNavTab(index + 1, true);
                    else scheduleDockAutoHide();
                    return true;
                }
                return false;
            });
        }
        dockHost.setVisibility(View.VISIBLE);
    }

    private void focusNavTab(int index, boolean switchContent) {
        if (index < 0 || index >= tabViews.length) return;
        dockOpen = true;
        dockPillGroup.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        if (!switchContent) {
            updateDockAppearance(true);
        }
        FrameLayout tab = tabViews[index];
        if (!tab.requestFocus()) {
            tab.setFocusableInTouchMode(true);
            tab.requestFocus();
            tab.setFocusableInTouchMode(false);
        }
        if (switchContent) {
            selectTab(index, false);
        } else {
            paintTabs();
        }
        scheduleDockAutoHide();
    }

    private void updateDockAppearance() {
        updateDockAppearance(false);
    }

    private void updateDockAppearance(boolean animateVisibility) {
        if (dockHost == null) return;
        boolean streamTab = selected == TAB_FEED || selected == TAB_LIVE;
        if (root != null && root.getChildCount() > 0 && root.getChildAt(root.getChildCount() - 1) != dockHost) {
            dockHost.bringToFront();
        }
        if (streamTab) {
            dockHost.setBackground(Ui.scrimTop(this));
            dockPillGroup.setBackground(null);
            dockDivider.setVisibility(View.GONE);
        } else {
            dockHost.setBackgroundColor(Ui.BG);
            dockPillGroup.setBackground(null);
            dockDivider.setVisibility(View.VISIBLE);
        }
        dockPillGroup.setDescendantFocusability((dockOpen || streamChromeVisible)
                ? ViewGroup.FOCUS_AFTER_DESCENDANTS : ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        FrameLayout.LayoutParams pp = (FrameLayout.LayoutParams) pageHost.getLayoutParams();
        int wantTop = streamTab ? 0 : Ui.dp(this, TOP_BAR_H);
        if (pp.topMargin != wantTop) {
            pp.topMargin = wantTop;
            pageHost.setLayoutParams(pp);
        }
        setStreamFocusBlocked(streamTab && dockOpen);
        updateDockVisibility(animateVisibility);
    }

    private void updateDockVisibility(boolean animate) {
        if (dockHost == null) return;
        boolean streamTab = selected == TAB_FEED || selected == TAB_LIVE;
        final boolean show = !streamTab || dockOpen || streamChromeVisible;
        if (feed != null) feed.setTopBarVisible(show, animate);
        if (pages[TAB_LIVE] instanceof LivePage) {
            ((LivePage) pages[TAB_LIVE]).setTopBarVisible(show, animate);
        }
        dockHost.animate().withEndAction(null).cancel();
        if (!animate) {
            dockHost.setAlpha(show ? 1f : 0f);
            dockHost.setVisibility(show ? View.VISIBLE : View.INVISIBLE);
            return;
        }
        if (show) {
            if (dockHost.getVisibility() != View.VISIBLE) {
                dockHost.setAlpha(0f);
                dockHost.setVisibility(View.VISIBLE);
            }
            dockHost.animate().alpha(1f).setDuration(160).setInterpolator(Ui.ease())
                    .withEndAction(() -> {
                        if (!isFinishing() && !isDestroyed() && (dockOpen || streamChromeVisible
                                || (selected != TAB_FEED && selected != TAB_LIVE))) {
                            dockHost.setVisibility(View.VISIBLE);
                            dockHost.setAlpha(1f);
                        }
                    }).start();
        } else {
            if (dockHost.getVisibility() == View.VISIBLE) {
                dockHost.animate().alpha(0f).setDuration(180).setInterpolator(Ui.ease())
                        .withEndAction(() -> {
                            boolean stillHidden = (selected == TAB_FEED || selected == TAB_LIVE)
                                    && !dockOpen && !streamChromeVisible;
                            if (stillHidden) {
                                dockHost.setVisibility(View.INVISIBLE);
                            } else {
                                dockHost.setVisibility(View.VISIBLE);
                                dockHost.setAlpha(1f);
                            }
                        }).start();
            } else {
                dockHost.setAlpha(0f);
                dockHost.setVisibility(View.INVISIBLE);
            }
        }
    }

    private void setStreamFocusBlocked(boolean blocked) {
        if (feed != null) {
            feed.setFocusable(!blocked);
            feed.setFocusableInTouchMode(!blocked);
            feed.setDescendantFocusability(blocked
                    ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        }
        if (pageHost != null) {
            pageHost.setDescendantFocusability(blocked && selected == TAB_LIVE
                    ? ViewGroup.FOCUS_BLOCK_DESCENDANTS : ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }
    }

    private void buildLoadingLayer() {
        loadingLayer = new FrameLayout(this);
        loadingLayer.setBackgroundColor(Ui.BG);
        LinearLayout center = Ui.column(this);
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        center.addView(Ui.brandIcon(this, 56), Ui.lp(Ui.dp(this, 56), Ui.dp(this, 56)));
        TextView name = Ui.wordmark(this, 22);
        center.addView(name, Ui.margin(-2, -2, 0, Ui.dp(this, 14), 0, Ui.dp(this, 24)));
        loadingSpinner = new ProgressBar(this);
        loadingSpinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.PRIMARY));
        center.addView(loadingSpinner, Ui.lp(Ui.dp(this, 32), Ui.dp(this, 32)));
        loadingText = Ui.text(this, "", 13, Ui.TEXT_3, false);
        loadingText.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 12));
        loadingText.setVisibility(View.GONE);
        center.addView(loadingText, Ui.lp(-2, -2));
        retryBtn = Ui.action(this, "重新加载", IconView.REFRESH, false);
        retryBtn.setVisibility(View.GONE);
        retryBtn.setOnClickListener(v -> loadFeed());
        center.addView(retryBtn, Ui.lp(-2, Ui.dp(this, 44)));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.gravity = Gravity.CENTER;
        loadingLayer.addView(center, cp);
        root.addView(loadingLayer, match());

        refreshPill = Ui.row(this);
        refreshPill.setGravity(Gravity.CENTER_VERTICAL);
        refreshPill.setBackground(Ui.roundStroke(this, 0xD9151B18, 22, 0x38FFFFFF, 1f));
        Ui.padding(refreshPill, 18, 9, 20, 9);
        ProgressBar pillSpin = new ProgressBar(this);
        pillSpin.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Ui.PRIMARY));
        refreshPill.addView(pillSpin, Ui.lp(Ui.dp(this, 18), Ui.dp(this, 18)));
        TextView pillLabel = Ui.text(this, "正在刷新推荐…", 13.5f, 0xFFF5F7F6, true);
        refreshPillLabel = pillLabel;
        refreshPill.addView(pillLabel, Ui.margin(-2, -2, Ui.dp(this, 10), 0, 0, 0));
        refreshPill.setVisibility(View.GONE);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        rlp.topMargin = Ui.dp(this, 58);
        root.addView(refreshPill, rlp);
    }

    private void setRefreshPillVisible(boolean visible) {
        setRefreshPillVisible(visible, "正在刷新推荐…");
    }

    private void setRefreshPillVisible(boolean visible, String label) {
        if (refreshPill == null) return;
        if (visible) {
            if (refreshPillLabel != null && label != null) refreshPillLabel.setText(label);
            refreshPill.bringToFront();
            if (dockHost != null && dockOpen) dockHost.bringToFront();
            Ui.fadeIn(refreshPill, 150);
        } else {
            Ui.fadeOut(refreshPill, 160);
        }
    }

    private FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    // ---------------------------------------------------------------- tab state

    private void enterCurrentTab() {
        selectTab(selected, true);
    }

    private void onNavTabConfirm(int index) {
        if (index == TAB_FEED && selected == TAB_FEED && feed != null
                && (!feed.items().isEmpty() || (retryBtn != null && retryBtn.isShown()))) {
            refreshFeed();
            return;
        }
        if (index == TAB_LIVE && selected == TAB_LIVE && pages[TAB_LIVE] instanceof LivePage) {
            LivePage lp = (LivePage) pages[TAB_LIVE];
            selectTab(TAB_LIVE, true);
            lp.refreshRooms();
            return;
        }
        selectTab(index, true);
    }

    private void selectTab(int index, boolean enterContent) {
        if (index < 0 || index >= TAB_NAMES.length) return;
        if (switchingTab) return;
        handler.removeCallbacks(startupDockAutoHide);
        switchingTab = true;
        try {
            if (index != selected || (index != TAB_FEED && pages[index] == null)) {
                selected = index;
                streamChromeVisible = false;
                if (index == TAB_FEED) showFeed(); else showPage(index);
            }
            dockOpen = !enterContent;
            if (index == TAB_FEED && !feed.items().isEmpty()) {
                if (enterContent) feed.dismissChromeIfOpen(false);
                feed.showInfoPreview();
            } else if (index == TAB_LIVE && pages[TAB_LIVE] instanceof LivePage) {
                ((LivePage) pages[TAB_LIVE]).showInfo(enterContent);
            }
            updateDockAppearance(enterContent);
            paintTabs();
            if (enterContent) {
                if (index == TAB_FEED) {
                    if (retryBtn.isShown()) retryBtn.requestFocus();
                    else feed.requestFocus();
                } else {
                    final ShellPage page = pages[index];
                    if (page != null) page.post(() -> {
                        if (selected != index) return;
                        if (index == TAB_LIVE) {
                            page.focusFirst();
                            return;
                        }
                        View previous = contentFocus[index];
                        if (previous == null || !previous.isShown() || !isUnder(page, previous)
                                || !previous.requestFocus(View.FOCUS_DOWN))
                            page.focusFirst();
                    });
                }
            }
        } finally {
            switchingTab = false;
        }
    }

    private void showFeed() {
        streamChromeVisible = false;
        refreshFeedAccount();
        syncFeedHistory(App.get().api(), App.get().store(), feedAccountSession, true);
        pageHost.setVisibility(View.GONE);
        for (int i = 0; i < pages.length; i++) {
            if (i != TAB_FEED && pages[i] != null) {
                pages[i].onHide();
                pages[i].setVisibility(View.GONE);
            }
        }
        feed.setVisibility(View.VISIBLE);
        loadingLayer.setVisibility(feed.items().isEmpty() ? View.VISIBLE : View.GONE);
        if (!feed.items().isEmpty()) feed.play();
    }

    private void showPage(int index) {
        streamChromeVisible = false;
        feed.stop();
        feed.setVisibility(View.GONE);
        loadingLayer.setVisibility(View.GONE);
        pageHost.setVisibility(View.VISIBLE);
        ShellPage page = pageFor(index);
        for (int i = 0; i < pages.length; i++) {
            if (i != TAB_FEED && pages[i] != null) {
                if (i != index) pages[i].onHide();
                pages[i].setVisibility(i == index ? View.VISIBLE : View.GONE);
            }
        }
        if (index != TAB_LIVE) Ui.enter(page, 0, 12, 200);
        page.onShow();
    }

    /** 原地平滑切换主题色板并保持设置页焦点，避免 Activity recreate 黑屏闪烁。 */
    public void applyThemeInPlace(final String focusKey) {
        if (root == null) {
            recreate();
            return;
        }
        final View oldRoot = root;
        final List<Aweme> savedFeed = new java.util.ArrayList<>(feed.items());
        oldRoot.animate().alpha(0f).setDuration(140).setInterpolator(Ui.ease()).withEndAction(() -> {
            Theme.applyWindow(this);
            for (int i = 0; i < pages.length; i++) {
                if (pages[i] != null) {
                    pages[i].onHide();
                    pages[i].onDestroy();
                }
                pages[i] = null;
                contentFocus[i] = null;
            }
            if (feed != null) feed.destroy();
            selected = TAB_FEED;
            buildRoot();
            if (!savedFeed.isEmpty()) {
                feed.showItems(savedFeed, 0);
                feed.stop();
                loadingLayer.setVisibility(View.GONE);
            }
            root.setAlpha(0f);
            selectTab(TAB_ME, true);
            if (pages[TAB_ME] instanceof MePage && focusKey != null) {
                ((MePage) pages[TAB_ME]).openSettingsTab(focusKey);
            }
            root.animate().alpha(1f).setDuration(200).setInterpolator(Ui.ease()).start();
        }).start();
    }

    private ShellPage pageFor(int index) {
        if (pages[index] != null) return pages[index];
        ShellHost host = shellHost();
        switch (index) {
            case TAB_LIVE: {
                LivePage lp = new LivePage(this, host);
                boolean streamTab = selected == TAB_FEED || selected == TAB_LIVE;
                lp.setTopBarVisible(!streamTab || dockOpen || streamChromeVisible, false);
                pages[index] = lp;
                break;
            }
            case TAB_SEARCH: pages[index] = new SearchPage(this, host); break;
            case TAB_ME: pages[index] = new MePage(this, host); break;
            default: return null;
        }
        pages[index].setVisibility(View.GONE);
        pageHost.addView(pages[index], match());
        return pages[index];
    }

    private void preloadOtherTabs() {
        if (otherTabsPreloaded) return;
        otherTabsPreloaded = true;
        int[] targets = {TAB_LIVE, TAB_ME};
        long[] delays = {150L, 2000L};
        for (int i = 0; i < targets.length; i++) {
            final int tab = targets[i];
            handler.postDelayed(() -> {
                if (isFinishing() || isDestroyed()) return;
                ShellPage p = pageFor(tab);
                if (p != null) p.preload();
            }, delays[i]);
        }
    }

    private void paintTabs() {
        boolean overVideo = selected == TAB_FEED || selected == TAB_LIVE;
        int accent = overVideo ? 0xFFC6ED92 : Ui.ACCENT_TEXT;
        int pillFill = overVideo ? 0xFFC6ED92 : Ui.FOCUS_FILL;
        int onPill = overVideo ? 0xFF121F09 : Ui.ON_FOCUS;
        for (int i = 0; i < tabViews.length; i++) {
            FrameLayout tab = tabViews[i];
            boolean focused = (dockOpen || streamChromeVisible) && tab.hasFocus();
            boolean active = selected == i;
            tab.setScaleX(1f);
            tab.setScaleY(1f);
            if (focused) {
                tab.setBackground(Ui.pill(this, pillFill));
                tabLabels[i].setTextColor(onPill);
                tabLabels[i].setTypeface(Typeface.defaultFromStyle(Typeface.BOLD));
                tabLabels[i].setShadowLayer(0f, 0f, 0f, 0);
                tabLines[i].setVisibility(View.INVISIBLE);
            } else {
                tab.setBackground(null);
                int fg = active ? accent : (overVideo ? 0xCCF5F7F6 : Ui.TEXT_3);
                tabLabels[i].setTextColor(fg);
                tabLabels[i].setTypeface(Typeface.defaultFromStyle(
                        active ? Typeface.BOLD : Typeface.NORMAL));
                if (overVideo) tabLabels[i].setShadowLayer(Ui.dp(this, 3), 0, Ui.dp(this, 1), 0x77000000);
                else tabLabels[i].setShadowLayer(0f, 0f, 0f, 0);
                tabLines[i].setBackground(Ui.round(this, accent, 2));
                tabLines[i].setVisibility(active ? View.VISIBLE : View.INVISIBLE);
            }
        }
    }

    // ---------------------------------------------------------------- feed loading

    private final Runnable feedTopUp = this::loadFeed;
    private final Runnable feedWatchdog = new Runnable() {
        @Override public void run() {
            if (!feedLoading) return;
            feedLoading = false;
            boolean wasReplacing = feedReplacing;
            feedReplacing = false;
            setRefreshPillVisible(false);
            Diag.w("feed", "watchdog fired size=" + feed.items().size() + " replacing=" + wasReplacing);
            if (feed.items().isEmpty()) showFeedLoadError();
            else if (wasReplacing) toast("刷新超时，继续当前播放");
        }
    };

    private void refreshFeed() {
        handler.removeCallbacks(startupDockAutoHide);
        handler.removeCallbacks(feedTopUp);
        handler.removeCallbacks(feedWatchdog);
        Set<String> previousBatch = feed != null ? feed.sessionItemIds() : java.util.Collections.emptySet();
        Aweme cur = feed != null ? feed.current() : null;
        if (cur != null && cur.id != null && !cur.id.isEmpty()) {
            App.get().store().markFeedSeen(cur.id);
        }
        dockOpen = false;
        streamChromeVisible = false;
        boolean hasPlayingFeed = feed != null && !feed.items().isEmpty();
        if (feed != null) {
            feed.dismissChromeIfOpen(false);
        }
        feedLoading = false;
        feedReplacing = false;
        feedNoGrowthRetries = 0;
        updateDockAppearance(true);
        paintTabs();
        if (feed != null) {
            feed.requestFocus();
            if (hasPlayingFeed) feed.play();
        }
        syncFeedHistory(App.get().api(), App.get().store(), feedAccountSession, true);
        loadFeed(previousBatch, hasPlayingFeed, false);
    }

    private void loadFeed() {
        loadFeed(null, false, false);
    }

    private void loadFeed(Set<String> extraExclude, boolean replaceExisting, boolean accountSwitch) {
        if (feedLoading || isFinishing() || isDestroyed()) return;
        handler.removeCallbacks(feedTopUp);
        feedLoading = true;
        final boolean seamlessReplace = replaceExisting && !feed.items().isEmpty();
        feedReplacing = seamlessReplace;
        feedReplacingAccount = seamlessReplace && accountSwitch;
        final int request = ++feedRequestVersion;
        final int session = feedAccountSession;
        final boolean firstPage = seamlessReplace || feed.items().isEmpty();
        Store store = App.get().store();
        DouyinApi api = App.get().api();
        Set<String> excludeIds = store.seenFeedIds();
        if (!accountSwitch) excludeIds.addAll(feed.sessionItemIds());
        if (extraExclude != null) excludeIds.addAll(extraExclude);
        Diag.i("feed", "load start signedIn=" + (session != 0) + " first=" + firstPage
                + " replace=" + seamlessReplace + " size=" + feed.items().size());
        if (seamlessReplace) {
            setRefreshPillVisible(true, accountSwitch ? "正在切换推荐流…" : "正在刷新推荐…");
        } else if (feed.items().isEmpty() && selected == TAB_FEED) {
            loadingLayer.setVisibility(View.VISIBLE);
            loadingText.setText("");
            loadingText.setVisibility(View.GONE);
            retryBtn.setVisibility(View.GONE);
            loadingSpinner.setVisibility(View.VISIBLE);
        }
        // 兜底：请求挂起超过 35 秒时解除加载态，避免一直转圈。
        handler.removeCallbacks(feedWatchdog);
        handler.postDelayed(feedWatchdog, 35000);
        Async.run(() -> api.feed(10, excludeIds, firstPage, store::nextFeedRefreshIndex), (list, error) -> {
            if (request != feedRequestVersion) return;
            handler.removeCallbacks(feedWatchdog);
            boolean wasReplacing = feedReplacing;
            boolean wasAcctSwitch = feedReplacingAccount;
            feedReplacing = false;
            feedReplacingAccount = false;
            if (wasReplacing) setRefreshPillVisible(false);
            Diag.i("feed", "load done count=" + (list == null ? -1 : list.size())
                    + " replace=" + wasReplacing
                    + " error=" + (error == null ? "none" : error.getClass().getSimpleName()));
            if (isFinishing() || isDestroyed()) return;
            if (session != api.loginSessionVersion()) {
                feedLoading = false;
                refreshFeedAccount();
                syncFeedHistory(App.get().api(), App.get().store(), feedAccountSession, true);
                return;
            }
            if (wasReplacing) {
                feedLoading = false;
                if (list != null && !list.isEmpty() && feed.replaceItemsSmoothly(list, !wasAcctSwitch)) {
                    feedNoGrowthRetries = 0;
                    syncFeedHistory(api, store, session, false);
                    if (selected == TAB_FEED && !dockOpen && !isUnder(dockHost, getCurrentFocus())) {
                        feed.requestFocus();
                    }
                    if (feed.items().size() <= 5) {
                        handler.postDelayed(feedTopUp, 300);
                    }
                } else if (wasAcctSwitch) {
                    feed.clearItems();
                    showFeedLoadError();
                } else {
                    toast("推荐刷新失败，继续当前播放");
                }
                return;
            }
            int previousSize = feed.items().size();
            feedLoading = true;
            try {
                feed.addItems(list);
            } finally {
                feedLoading = false;
            }
            syncFeedHistory(api, store, session, false);
            int size = feed.items().size();
            boolean grew = size > previousSize;
            if (grew) feedNoGrowthRetries = 0;
            if (grew && firstPage) {
                Ui.fadeOut(loadingLayer, 220);
                preloadOtherTabs();
                if (selected == TAB_FEED) {
                    feed.play();
                    feed.showInfoPreview();
                    if (dockOpen) {
                        focusNavTab(TAB_FEED, false);
                    } else {
                        if (!isUnder(dockHost, getCurrentFocus())) feed.requestFocus();
                    }
                }
            } else if (size == 0) {
                showFeedLoadError();
            } else if (firstPage) {
                loadingLayer.setVisibility(View.GONE);
            }
            if (size <= 5 && list != null && !list.isEmpty() && (grew || feedNoGrowthRetries < 2)) {
                if (!grew) feedNoGrowthRetries++;
                handler.postDelayed(feedTopUp, 300);
            }
        });
    }

    private void showFeedLoadError() {
        loadingText.setText("推荐暂时无法加载");
        loadingText.setVisibility(View.VISIBLE);
        retryBtn.setVisibility(View.VISIBLE);
        loadingSpinner.setVisibility(View.GONE);
        if (selected == TAB_FEED && !tabViews[TAB_FEED].hasFocus()) retryBtn.requestFocus();
    }

    private void syncFeedHistory(DouyinApi api, Store store, int session, boolean incremental) {
        if (!store.pullCloudHistory() || session == 0 || historySyncInFlight) return;
        long now = android.os.SystemClock.elapsedRealtime();
        boolean firstForSession = feedHistorySyncedSession != session;
        if (!firstForSession) {
            if (!incremental || now - lastHistorySyncAt < 90_000L) return;
        }
        historySyncInFlight = true;
        final int pages = firstForSession ? 15 : 3;
        final FeedView targetFeed = this.feed;
        Async.runBg(() -> {
            try {
                if (api.loginSessionVersion() != session) return null;
                java.util.LinkedHashSet<String> ids = api.historyIds(pages);
                if (!ids.isEmpty() && api.loginSessionVersion() == session) {
                    store.markFeedSeen(ids);
                    feedHistorySyncedSession = session;
                    lastHistorySyncAt = android.os.SystemClock.elapsedRealtime();
                    Diag.i("feed", "synced cloud history ids=" + ids.size() + " pages=" + pages);
                }
                return ids;
            } finally {
                historySyncInFlight = false;
            }
        }, (ids, err) -> {
            if (ids != null && !ids.isEmpty() && targetFeed != null
                    && !isFinishing() && !isDestroyed() && api.loginSessionVersion() == session) {
                targetFeed.pruneQueuedSeenAndOld();
            }
        });
    }

    // ---------------------------------------------------------------- host

    private ShellHost shellHost() {
        return new ShellHost() {
            @Override public void toast(String msg) { MainActivity.this.toast(msg); }

            @Override public void openLogin() {
                MainActivity.this.openLogin();
            }

            @Override public void openAccountSwitcher() {
                AccountPickerActivity.openForSwitch(MainActivity.this, REQ_SWITCH_ACCOUNT);
            }

            @Override public void openRelay() {
                startActivity(new Intent(MainActivity.this, ShareActivity.class));
            }

            @Override public void openShareEntry(Store.ShareEntry e) {
                PlayerActivity.openShared(MainActivity.this, e);
            }

            @Override public void playRecent(int index) {
                PlayerActivity.openRecent(MainActivity.this, index);
            }

            @Override public void refreshDanmakuSettings() {
                feed.refreshDanmakuSettings();
                if (pages[TAB_LIVE] instanceof LivePage) {
                    ((LivePage) pages[TAB_LIVE]).refreshDanmakuSettings();
                }
            }

            @Override public void refreshPlaybackSettings() {
                feed.refreshPlaybackSettings();
                feed.pruneQueuedSeenAndOld();
            }

            @Override public void onTabStep(int dir) {
                MainActivity.this.onTabStep(dir);
            }

            @Override public boolean isFullscreen() {
                return true;
            }

            @Override public void onToggleFullscreen() {
            }

            @Override public void onChromeVisibilityChanged(boolean visible) {
                MainActivity.this.onChromeVisibilityChanged(visible);
            }
        };
    }

    @Override
    public void onOpenProfile(Aweme a) {
        if (a == null || a.authorSecUid == null || a.authorSecUid.isEmpty()) {
            toast("作者信息缺失");
            return;
        }
        Intent i = new Intent(this, ProfileActivity.class);
        i.putExtra("secUid", a.authorSecUid);
        i.putExtra("name", a.authorName);
        startActivity(i);
    }

    @Override
    public void onShare(Aweme a) {
        if (a == null) return;
        ink.pengfei.douyin.ui.widget.ShareDialog.show(this, a);
    }

    @Override
    public void onLoginRequired() {
        toast("点赞需要先扫码登录");
        openLogin();
    }

    @Override
    public void onNearEnd() {
        loadFeed();
    }

    @Override
    public void onProgressSave(Aweme a, long positionMs) {
        if (a != null) App.get().store().addRecent(a);
    }

    @Override
    public void onTabStep(int dir) {
        if (dir < 0) openNavigation();
    }

    @Override
    public boolean supportsFullscreen() {
        return false;
    }

    @Override
    public boolean isFullscreen() {
        return true;
    }

    @Override
    public void onToggleFullscreen() {
    }

    @Override
    public void onPlaybackError(Aweme a) {
    }

    @Override
    public void onChromeVisibilityChanged(boolean visible) {
        if (streamChromeVisible == visible) return;
        streamChromeVisible = visible;
        if (!switchingTab) {
            updateDockVisibility(true);
        }
    }

    @Override
    public boolean dispatchGenericMotionEvent(android.view.MotionEvent ev) {
        return super.dispatchGenericMotionEvent(ev);
    }

    private void openNavigation() {
        handler.removeCallbacks(startupDockAutoHide);
        switchingTab = true;
        try {
            dockOpen = true;
            streamChromeVisible = false;
            if (selected == TAB_FEED && feed != null && !feed.items().isEmpty()) {
                feed.dismissChromeIfOpen(false);
                feed.showInfoPreview();
            } else if (selected == TAB_LIVE && pages[TAB_LIVE] instanceof LivePage) {
                ((LivePage) pages[TAB_LIVE]).showInfo(false);
            }
            updateDockAppearance(true);
        } finally {
            switchingTab = false;
        }
        focusNavTab(selected, false);
    }

    // ---------------------------------------------------------------- back

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_ESCAPE
                || key == KeyEvent.KEYCODE_BUTTON_B) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) backDown = true;
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                boolean fire = backDown && !event.isCanceled();
                backDown = false;
                if (fire) handleBack();
                return true;
            }
            return true;
        }
        View focus = getCurrentFocus();
        if (dockOpen && (focus == null || !isUnder(dockHost, focus))) {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                    || key == KeyEvent.KEYCODE_NUMPAD_ENTER || key == KeyEvent.KEYCODE_DPAD_DOWN)) {
                if (event.getRepeatCount() == 0) selectTab(selected, true);
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                focusNavTab(selected, false);
                return true;
            }
        }
        if (key == KeyEvent.KEYCODE_DPAD_UP && focus != null && isUnder(pageHost, focus)
                && selected != TAB_LIVE) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (pages[selected] != null && pages[selected].dispatchKeyEvent(event)) return true;
                View next = FocusFinder.getInstance().findNextFocus(pageHost, focus, View.FOCUS_UP);
                if (next != null && isUnder(pageHost, next)) {
                    next.requestFocus(View.FOCUS_UP);
                } else {
                    openNavigation();
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void handleBack() {
        if (selected == TAB_FEED && feed != null && feed.menuOpen()) {
            feed.dismissUiMenu();
            return;
        }
        View focus = getCurrentFocus();
        boolean inBar = dockOpen || (focus != null && isUnder(dockHost, focus));
        if (!inBar) {
            if (selected == TAB_FEED && feed != null && feed.dismissUiMenu()) {
                return;
            }
            if (selected == TAB_LIVE && pages[TAB_LIVE] instanceof LivePage
                    && ((LivePage) pages[TAB_LIVE]).dismissUiMenu()) {
                return;
            }
            if (selected != TAB_FEED && selected != TAB_LIVE && pages[selected] != null) {
                pages[selected].onBack();
            }
            openNavigation();
            return;
        }
        TvDialog.confirm(this, "退出抖音TV？", "再次确认后将退出应用。", "退出", () -> {
            App.resetColdStartAccountGate();
            finish();
        });
    }

    private static boolean isUnder(ViewGroup parent, View child) {
        View v = child;
        while (v != null) {
            if (v == parent) return true;
            if (!(v.getParent() instanceof View)) return false;
            v = (View) v.getParent();
        }
        return false;
    }

    @Override
    public void onBackPressed() {
        handleBack();
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if ((requestCode == REQ_LOGIN || requestCode == REQ_SWITCH_ACCOUNT)
                && resultCode == RESULT_OK && App.get().api().loggedIn()) {
            boolean changed = refreshFeedAccount();
            if (requestCode == REQ_LOGIN) {
                toast("登录成功");
            } else if (changed) {
                ink.pengfei.douyin.util.AccountVault.AccountRecord rec = App.get().accounts().activeRecord();
                toast("已切换至 " + (rec != null ? rec.displayName() : "新账号"));
            }
            syncFeedHistory(App.get().api(), App.get().store(), feedAccountSession, true);
            if (feed.items().isEmpty()) {
                loadFeed();
            }
            if (selected == TAB_FEED) {
                feed.requestFocus();
            } else if (pages[selected] != null) {
                pages[selected].onShow();
                pages[selected].focusFirst();
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        backDown = false;
        if (isFinishing()) return;
        if (toLoginIfNeeded()) return;
        try {
            getWindow().getDecorView().post(() -> {
                try {
                    if (!isFinishing() && !isDestroyed()) {
                        ink.pengfei.douyin.update.UpdateManager.onHomeResume(this);
                    }
                } catch (Throwable ignored) {}
            });
        } catch (Throwable ignored) {}
        refreshFeedAccount();
        syncFeedHistory(App.get().api(), App.get().store(), feedAccountSession, true);
        if (selected == TAB_FEED) {
            feed.refreshDanmakuSettings();
            if (!feed.items().isEmpty() && loadingLayer.getVisibility() != View.VISIBLE) feed.play();
            if (!dockOpen && !isUnder(dockHost, getCurrentFocus())) feed.requestFocus();
        } else if (pages[selected] != null) {
            pages[selected].onShow();
        }
    }

    private boolean toLoginIfNeeded() {
        if (App.get().api().loggedIn()) return false;
        if (App.get().accounts().count() > 0) {
            startActivity(new Intent(this, AccountPickerActivity.class)
                    .putExtra(AccountPickerActivity.EXTRA_COLD_START, true)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } else {
            startActivity(new Intent(this, LoginActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        }
        finish();
        return true;
    }

    private boolean refreshFeedAccount() {
        int session = App.get().api().loginSessionVersion();
        String acctId = App.get().accounts().activeAccountId();
        if (session == feedAccountSession && acctId.equals(feedAccountId)) return false;
        feedAccountSession = session;
        feedAccountId = acctId;
        feedHistorySyncedSession = 0;
        lastHistorySyncAt = 0L;
        handler.removeCallbacks(feedTopUp);
        handler.removeCallbacks(feedWatchdog);
        feedLoading = false;
        feedReplacing = false;
        setRefreshPillVisible(false);
        feedRequestVersion++;
        feedNoGrowthRetries = 0;
        App.get().api().seedRecentGids(App.get().store().recentSeenTail(20));
        boolean seamlessOnFeed = selected == TAB_FEED && !feed.items().isEmpty();
        if (!seamlessOnFeed) {
            feed.clearItems();
        }
        if (pages[TAB_LIVE] instanceof LivePage) {
            ((LivePage) pages[TAB_LIVE]).onAccountChanged();
        }
        if (pages[TAB_SEARCH] instanceof SearchPage) {
            ((SearchPage) pages[TAB_SEARCH]).onAccountChanged();
        }
        if (pages[TAB_ME] instanceof MePage) {
            pages[TAB_ME].onShow();
        }
        loadFeed(null, seamlessOnFeed, true);
        return true;
    }

    @Override
    protected void onPause() {
        super.onPause();
        backDown = false;
        if (selected == TAB_FEED && feed != null) feed.stop();
        if (selected != TAB_FEED && pages[selected] != null) pages[selected].onHide();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacksAndMessages(null);
        for (int i = 0; i < pages.length; i++) {
            if (pages[i] != null) {
                pages[i].onDestroy();
                pages[i] = null;
            }
        }
        if (feed != null) feed.destroy();
    }

    private void openLogin() {
        startActivityForResult(new Intent(this, LoginActivity.class), REQ_LOGIN);
    }

    private void toast(String msg) {
        if (root != null) Ui.notice(root, msg);
        else Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }
}
