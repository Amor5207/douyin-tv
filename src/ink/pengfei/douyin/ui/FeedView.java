package ink.pengfei.douyin.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import ink.pengfei.douyin.App;
import ink.pengfei.douyin.model.Aweme;
import ink.pengfei.douyin.net.DouyinApi;
import ink.pengfei.douyin.ui.widget.FocusScrollView;
import ink.pengfei.douyin.util.Async;
import ink.pengfei.douyin.util.PlaybackMemory;
import ink.pengfei.douyin.util.VideoCache;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 全屏推荐流。未呼出控制层时短按/长按左右方向键快退或快进，控制层显示时左右移动焦点，上下切换视频。
 * 单击 OK 播放/暂停，双击 OK 点赞，长按 OK 打开操作面板。鼠标点击全部可用。
 */
public class FeedView extends FrameLayout {
    public interface Host {
        void onOpenProfile(Aweme a);
        void onShare(Aweme a);
        void onLoginRequired();
        void onNearEnd();
        void onProgressSave(Aweme a, long positionMs);
        void onTabStep(int dir);
        boolean supportsFullscreen();
        boolean isFullscreen();
        void onToggleFullscreen();
        void onPlaybackError(Aweme a);
        default void onChromeVisibilityChanged(boolean visible) {}
        default void onItemChanged(Aweme a) {}
    }

    private final List<Aweme> items = new ArrayList<>();
    private final Set<String> sessionIds = new HashSet<>();
    private boolean dedupWithStore;
    private String lastWatchedId;
    private boolean lastWatchedFinished;
    private final VideoPage[] pages = new VideoPage[2];
    private final int[] slotIndex = {-1, -1};
    private final Set<String> pendingLikes = new HashSet<>();
    private final Set<String> pendingFollows = new HashSet<>();
    private final Set<String> pendingCollects = new HashSet<>();
    private android.animation.ValueAnimator slideAnimator;
    private int switchToken;
    private int curSlot = 0;
    private int index = -1;
    private boolean transitioning;
    private boolean playbackEnabled = true;
    private int waitingForNext = -1;
    private boolean pendingManualAdvance;
    private String lastAppliedQuality = "";
    private Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingPreload;

    private boolean longMenuOpened;
    private long lastTapAt;
    private float downX, downY;
    private boolean tapCandidate;

    private FrameLayout menu;
    private Aweme menuAweme;
    private boolean resumeAfterPanel;
    private boolean menuBackDown;
    private CommentDrawerView commentDrawer;

    private static final long LONG_PRESS_SEEK_MS = 360L;
    /** 首帧稳定后立刻预热下一条视频首帧与下下条首段缓存，保证快滑 0ms 无感切换。 */
    private static final long PRELOAD_DELAY_MS = 120L;

    private int arrowDir;
    private boolean arrowTracking;
    private boolean arrowLongPressed;
    private boolean arrowHeld;
    private int seekSteps;
    private TextView seekHud;
    private int consecutiveErrors;
    private Runnable pendingErrorSkip;
    private final Runnable longPressSeek = this::beginLongSeek;
    private final Runnable dismissSeek = this::hideSeekHud;
    private final Runnable seekTick = new Runnable() {
        @Override public void run() {
            if (arrowHeld) {
                stepSeek();
                handler.postDelayed(this, 240);
            }
        }
    };

    private final Runnable togglePlayPause = new Runnable() {
        @Override public void run() {
            if (overlayOpen()) return;
            VideoPage p = pages[curSlot];
            if (p == null) return;
            if (p.wantsPlayback() && waitingForNext < 0) {
                p.pause();
            } else {
                p.play();
            }
        }
    };

    private final Runnable tapToggle = new Runnable() {
        @Override public void run() {
            if (overlayOpen()) return;
            VideoPage p = pages[curSlot];
            if (p == null) return;
            if (p.isChromeVisible()) p.hideChrome();
            else p.revealControls();
        }
    };

    public FeedView(Context c) {
        super(c);
        setClipChildren(true);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setBackgroundColor(Color.BLACK);
        for (int i = 0; i < 2; i++) {
            pages[i] = new VideoPage(c);
            pages[i].setVisibility(GONE);
            final VideoPage page = pages[i];
            page.setActions(new VideoPage.Actions() {
                @Override public void onLike() { toggleLike(); }
                @Override public void onFollow() { toggleFollow(); }
                @Override public void onCollect() { toggleCollect(); }
                @Override public void onComments() { openComments(); }
                @Override public void onShare() { shareCurrent(); }
                @Override public void onControls() { openMenu(); }
                @Override public void onPlaybackSettings() {
                    if (current() == null || overlayOpen()) return;
                    openPlaybackSettings(0);
                }
                @Override public void onDanmakuSettings() {
                    if (current() == null || overlayOpen()) return;
                    PlayerOverlays.openDanmakuSettings((android.app.Activity) getContext(),
                            null, FeedView.this::refreshDanmakuSettings, FeedView.this::requestFocus);
                }
                @Override public void onSeek(int seconds) {
                    long target = page.seekBy(seconds * 1000L);
                    page.showChrome();
                    if (target >= 0) {
                        handler.removeCallbacks(dismissSeek);
                        showSeekHud(seconds < 0 ? -1 : 1, target, page.duration());
                        handler.postDelayed(dismissSeek, 900);
                    }
                }
                @Override public void onPlayPause() { togglePlayPause.run(); }
                @Override public void onRotate() {
                    VideoPage cur = pages[curSlot];
                    if (cur == null) return;
                    int deg = cur.rotateNext();
                    cur.showChrome();
                    flash(deg == 0 ? "画面已恢复默认方向" : "画面已旋转 " + deg + "°");
                }
                @Override public void onProfile() {
                    Aweme a = current();
                    if (a != null && host != null) host.onOpenProfile(a);
                }
                @Override public void onToggleFullscreen() {
                    if (host != null) host.onToggleFullscreen();
                }
                @Override public void onExitToNavigation() {
                    if (host != null) host.onTabStep(-1);
                }
                @Override public void onPlaybackError(Aweme a) {
                    handlePlaybackError(a);
                }
                @Override public void onVideoPlaying() {
                    if (pages[curSlot] != page || !playbackEnabled) return;
                    Aweme cur = current();
                    if (cur != null) App.get().store().markFeedSeen(cur.id);
                    consecutiveErrors = 0;
                    cancelErrorSkip();
                    schedulePreloadAround(index);
                }
                @Override public void onQueuedNextAutoAdvanced(String mediaId, long oldPosMs) {
                    if (pages[curSlot] != page || !playbackEnabled || transitioning) return;
                    int nextIdx = index + 1;
                    if (nextIdx >= items.size()) return;
                    Aweme next = items.get(nextIdx);
                    if (next == null || mediaId == null || !mediaId.equals(next.id)) return;
                    Aweme old = current();
                    if (old != null) {
                        App.get().store().markFeedSeen(old.id);
                        App.get().api().rememberRecentGid(old.id);
                        PlaybackMemory.clear(old.id);
                        saveWatched(old, Math.max(oldPosMs, 2000L));
                        reportWatchAsync(old, Math.max(oldPosMs, 1000L), true);
                    }
                    index = nextIdx;
                    slotIndex[curSlot] = index;
                    lastAppliedQuality = App.get().store().quality();
                    App.get().store().markFeedSeen(next.id);
                    App.get().api().rememberRecentGid(next.id);
                    page.advanceToQueuedNext(next, true);
                    if (host != null) host.onItemChanged(next);
                    preloadUpcomingCovers(index);
                    schedulePreloadAround(index);
                    if (items.size() - 1 - index <= 5 && host != null) host.onNearEnd();
                }
                @Override public void onChromeHidden() {
                    if (!overlayOpen()) requestFocus();
                }
                @Override public void onChromeVisibilityChanged(boolean visible) {
                    if (host != null) host.onChromeVisibilityChanged(visible);
                }
            });
            page.setOnEnded(() -> {
                if (pages[curSlot] != page || !playbackEnabled) return;
                waitingForNext = index;
                if (!advanceWhenReady() && host != null) host.onNearEnd();
            });
            addView(pages[i], new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }
        pages[0].setVisibility(VISIBLE);

        setOnTouchListener(new OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                return handleTouch(e);
            }
        });
    }

    private void cancelPendingPreload() {
        if (pendingPreload != null) {
            handler.removeCallbacks(pendingPreload);
            pendingPreload = null;
        }
    }

    private void schedulePreloadAround(final int at) {
        cancelPendingPreload();
        if (at < 0 || items.isEmpty() || !playbackEnabled) return;
        pendingPreload = () -> {
            pendingPreload = null;
            if (!isAttachedToWindow() || !playbackEnabled || transitioning || index != at) return;
            VideoPage cur = pages[curSlot];
            if (cur == null || !cur.hasRenderedFrame()) return;
            preloadAround(at);
        };
        long delay = App.isLowRamDevice() ? 1500L : PRELOAD_DELAY_MS;
        handler.postDelayed(pendingPreload, delay);
    }

    private void preloadUpcomingCovers(int at) {
        if (items.isEmpty()) return;
        boolean lowRam = App.isLowRamDevice();
        int[] targets = lowRam ? new int[]{at + 1} : new int[]{at, at + 1, at + 2};
        int width = lowRam ? 540 : 1280;
        for (int k : targets) {
            if (k >= 0 && k < items.size()) {
                Aweme a = items.get(k);
                if (a != null && a.cover != null && !a.cover.isEmpty()) {
                    ink.pengfei.douyin.util.Images.preload(a.cover, width);
                }
            }
        }
    }

    private void preloadAround(int at) {
        if (at < 0 || items.isEmpty() || !playbackEnabled) return;
        VideoPage cur = pages[curSlot];
        if (cur == null || !cur.hasRenderedFrame()) return;
        boolean lowRam = App.isLowRamDevice();
        int[] targets = lowRam ? new int[]{at + 1} : new int[]{at - 1, at + 1, at + 2};
        int width = lowRam ? 540 : 1280;
        for (int k : targets) {
            if (k >= 0 && k < items.size()) {
                Aweme a = items.get(k);
                if (a != null && a.cover != null && !a.cover.isEmpty()) {
                    ink.pengfei.douyin.util.Images.preload(a.cover, width);
                }
            }
        }
        if (lowRam) return;
        // 单解码器无感队列预载：先把 next1 首段预取到本地磁盘缓存，同时追加进当前 ExoPlayer 播放队列
        if (!VideoPage.canUseStandbyDecoder() && at + 1 < items.size()) {
            Aweme next1 = items.get(at + 1);
            cur.queueNext(next1);
            if (App.get().store().preload()) {
                Aweme next2 = at + 2 < items.size() ? items.get(at + 2) : null;
                VideoCache.preloadUpcoming(getContext(), next1, next2);
            }
            return;
        }
        if (App.get().store().preload() && at + 1 < items.size()) {
            preload(1 - curSlot, at + 1);
            Aweme next2 = at + 2 < items.size() ? items.get(at + 2) : null;
            Aweme next3 = at + 3 < items.size() ? items.get(at + 3) : null;
            VideoCache.preloadUpcoming(getContext(), next2, next3);
        }
    }

    public void setHost(Host h) {
        host = h;
        boolean canFull = h != null && h.supportsFullscreen();
        boolean full = canFull && h.isFullscreen();
        for (VideoPage p : pages) {
            p.setFullscreenSupported(canFull);
            p.setFullscreen(full);
        }
    }

    public void setFullscreen(boolean full) {
        for (VideoPage p : pages) p.setFullscreen(full);
        if (full && pages[curSlot] != null) pages[curSlot].hideChromeImmediately(false);
    }

    public void setTopBarVisible(boolean visible, boolean animate) {
        for (VideoPage p : pages) {
            if (p != null) p.setTopBarVisible(visible, animate);
        }
    }

    public List<Aweme> items() {
        return items;
    }

    public void setFilterSeenFromStore(boolean enabled) {
        dedupWithStore = enabled;
    }

    public Set<String> sessionItemIds() {
        return new HashSet<>(sessionIds);
    }

    public Aweme current() {
        return index >= 0 && index < items.size() ? items.get(index) : null;
    }

    public boolean menuOpen() {
        return menu != null || commentDrawer != null;
    }

    public boolean hasVisibleUiMenu() {
        if (menu != null || commentDrawer != null) return true;
        VideoPage curPage = pages[curSlot];
        if (curPage != null && (curPage.isChromeVisible() || curPage.isInfoPreviewVisible())) return true;
        return seekHud != null && seekHud.getVisibility() == VISIBLE;
    }

    /** 短按返回键时平滑隐藏已出现的 UI 菜单（评论抽屉、操作面板、播放控制层、信息预览、快进浮层）。 */
    public boolean dismissUiMenu() {
        if (commentDrawer != null) {
            commentDrawer.dismiss();
            return true;
        }
        if (menu != null) {
            closeMenu(true);
            return true;
        }
        boolean dismissed = false;
        if (seekHud != null && seekHud.getVisibility() == VISIBLE) {
            stopSeeking();
            hideSeekHud();
            dismissed = true;
        }
        VideoPage curPage = pages[curSlot];
        if (curPage != null && curPage.isChromeVisible()) {
            curPage.hideChrome();
            requestFocus();
            dismissed = true;
        } else if (curPage != null && curPage.isInfoPreviewVisible()) {
            curPage.hideInfoPreview();
            requestFocus();
            dismissed = true;
        }
        return dismissed;
    }

    public boolean dismissChromeIfOpen() {
        return dismissChromeIfOpen(true);
    }

    public boolean dismissChromeIfOpen(boolean restoreFocus) {
        if (commentDrawer != null) {
            commentDrawer.dismissImmediately();
            if (restoreFocus) requestFocus();
            return true;
        }
        if (menu != null) {
            closeMenu(true);
            return true;
        }
        boolean dismissed = false;
        if (seekHud != null && seekHud.getVisibility() == VISIBLE) {
            stopSeeking();
            hideSeekHud();
            dismissed = true;
        }
        VideoPage curPage = pages[curSlot];
        if (curPage != null && curPage.isChromeVisible()) {
            curPage.hideChromeImmediately(restoreFocus);
            if (restoreFocus) requestFocus();
            dismissed = true;
        } else if (curPage != null && curPage.isInfoPreviewVisible()) {
            curPage.hideInfoPreviewImmediately();
            if (restoreFocus) requestFocus();
            dismissed = true;
        }
        return dismissed;
    }

    public void showChrome(boolean autoHide) {
        if (commentDrawer != null) return;
        VideoPage curPage = pages[curSlot];
        if (curPage != null && current() != null) {
            curPage.showChrome(autoHide);
        }
    }

    public void showInfoPreview() {
        if (commentDrawer != null || menu != null) return;
        VideoPage curPage = pages[curSlot];
        if (curPage != null && current() != null) {
            curPage.showInfoPreview();
        }
    }

    private boolean overlayOpen() {
        return menu != null || commentDrawer != null;
    }

    // ------------------------------------------------------------ keys

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (commentDrawer != null) {
            return commentDrawer.dispatchKeyEvent(event);
        }
        if (menu != null) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_BACK
                    || event.getKeyCode() == KeyEvent.KEYCODE_ESCAPE
                    || event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_B) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (event.getRepeatCount() == 0) menuBackDown = true;
                    return true;
                }
                if (event.getAction() == KeyEvent.ACTION_UP) {
                    boolean fire = menuBackDown && !event.isCanceled();
                    menuBackDown = false;
                    if (fire) closeMenu(true);
                    return true;
                }
                return true;
            }
            return super.dispatchKeyEvent(event);
        }
        VideoPage curPage = pages[curSlot];
        int key = event.getKeyCode();
        if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
            return handleHorizontalKey(event, curPage, key == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
        }
        if (key == KeyEvent.KEYCODE_MEDIA_REWIND || key == KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD) {
            return handleMediaSeekKey(event, curPage, -1);
        }
        if (key == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD || key == KeyEvent.KEYCODE_MEDIA_STEP_FORWARD) {
            return handleMediaSeekKey(event, curPage, 1);
        }
        if (curPage != null && curPage.isChromeVisible()) {
            cancelPendingControls();
            if (curPage.handleChromeKey(event)) return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            switch (key) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (event.getRepeatCount() == 0) {
                        if (index <= 0 && host != null) host.onTabStep(-1);
                        else navigate(index - 1, -1);
                    }
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (event.getRepeatCount() == 0) navigate(index + 1, 1);
                    return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_NUMPAD_ENTER:
                    if (event.getRepeatCount() >= 1 && !longMenuOpened) {
                        longMenuOpened = true;
                        openMenu();
                    }
                    return true;
                case KeyEvent.KEYCODE_MENU:
                    if (event.getRepeatCount() == 0 && curPage != null) {
                        curPage.revealControls();
                    }
                    return true;
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                    togglePlayPause.run();
                    return true;
            }
        } else if (event.getAction() == KeyEvent.ACTION_UP) {
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                    || key == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (!event.isCanceled() && !longMenuOpened && curPage != null) {
                    curPage.revealControls();
                }
                longMenuOpened = false;
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleMediaSeekKey(KeyEvent event, VideoPage curPage, int dir) {
        if (curPage == null || current() == null || transitioning) return true;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            handler.removeCallbacks(dismissSeek);
            long step = event.getRepeatCount() >= 6 && curPage.duration() >= 90000L ? 10000L : 5000L;
            long target = curPage.seekBy(dir * step);
            if (target >= 0) showSeekHud(dir, target, curPage.duration());
            if (curPage.isChromeVisible()) curPage.resetChromeTimeout();
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_UP) {
            handler.removeCallbacks(dismissSeek);
            handler.postDelayed(dismissSeek, 900);
            return true;
        }
        return true;
    }

    private boolean handleHorizontalKey(KeyEvent event, VideoPage curPage, int dir) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0) {
                stopSeeking();
                arrowDir = dir;
                arrowTracking = true;
                arrowLongPressed = false;
                seekSteps = 0;
                if (current() != null && !transitioning) {
                    handler.postDelayed(longPressSeek, LONG_PRESS_SEEK_MS);
                }
            } else if (arrowTracking && arrowDir == dir && !arrowLongPressed) {
                beginLongSeek();
            }
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_UP) {
            if (arrowTracking && arrowDir == dir) {
                boolean wasLong = arrowLongPressed;
                stopSeeking();
                if (wasLong) {
                    handler.postDelayed(dismissSeek, 900);
                    if (curPage != null && curPage.isChromeVisible()) curPage.resetChromeTimeout();
                } else if (!event.isCanceled() && curPage != null) {
                    if (!curPage.isChromeVisible()) {
                        long target = curPage.seekBy(dir * 5000L);
                        if (target >= 0) {
                            showSeekHud(dir, target, curPage.duration());
                            handler.postDelayed(dismissSeek, 900);
                        }
                    } else {
                        curPage.moveChromeHorizontalFocus(dir);
                    }
                }
            }
            return true;
        }
        return false;
    }

    private void beginLongSeek() {
        if (!arrowTracking || arrowLongPressed || current() == null || transitioning) return;
        handler.removeCallbacks(longPressSeek);
        arrowLongPressed = true;
        arrowHeld = true;
        seekSteps = 0;
        stepSeek();
        handler.postDelayed(seekTick, 240);
    }

    private void stopSeeking() {
        handler.removeCallbacks(longPressSeek);
        handler.removeCallbacks(seekTick);
        handler.removeCallbacks(dismissSeek);
        arrowTracking = false;
        arrowLongPressed = false;
        arrowHeld = false;
        seekSteps = 0;
    }

    private void stepSeek() {
        VideoPage p = pages[curSlot];
        if (p == null) return;
        seekSteps++;
        long dur = p.duration();
        long step = (seekSteps > 6 && dur >= 90000L) ? 10000L : 5000L;
        long target = p.seekBy(arrowDir * step);
        if (target < 0) return;
        showSeekHud(arrowDir, target, dur);
        if (p.isChromeVisible()) p.resetChromeTimeout();
    }

    // ------------------------------------------------------------ touch

    private boolean handleTouch(MotionEvent e) {
        if (overlayOpen()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX();
                downY = e.getY();
                tapCandidate = true;
                if (!hasFocus()) requestFocus();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(e.getY() - downY) > Ui.dp(this, 60)
                        || Math.abs(e.getX() - downX) > Ui.dp(this, 100)) {
                    tapCandidate = false;
                }
                return true;
            case MotionEvent.ACTION_UP:
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (Math.abs(dy) > Ui.dp(this, 90) && Math.abs(dy) > Math.abs(dx)) {
                    navigate(index + (dy < 0 ? 1 : -1), dy < 0 ? 1 : -1);
                    tapCandidate = false;
                    return true;
                }
                if (Math.abs(dx) > Ui.dp(this, 110) && Math.abs(dx) > Math.abs(dy)) {
                    if (host != null) host.onTabStep(dx < 0 ? 1 : -1);
                    tapCandidate = false;
                    return true;
                }
                if (tapCandidate) handleTap();
                tapCandidate = false;
                return true;
        }
        return false;
    }

    @Override public boolean dispatchHoverEvent(MotionEvent event) {
        return super.dispatchHoverEvent(event);
    }

    private void handleTap() {
        long now = System.currentTimeMillis();
        if (now - lastTapAt < 300 && lastTapAt > 0) {
            lastTapAt = 0;
            removeCallbacks(tapToggle);
            toggleLike();
        } else {
            lastTapAt = now;
            postDelayed(tapToggle, 260);
        }
    }

    // ------------------------------------------------------------ navigation

    private void navigate(int target, int dir) {
        if (transitioning || items.isEmpty()) return;
        if (target < 0) {
            pendingManualAdvance = false;
            flash("已经是第一个视频");
            return;
        }
        if (target >= items.size()) {
            pendingManualAdvance = true;
            if (host != null) host.onNearEnd();
            flash("正在加载下一条视频…");
            return;
        }
        pendingManualAdvance = false;
        consecutiveErrors = 0;
        cancelErrorSkip();
        transitionTo(target, dir);
    }

    private void cancelSlideTransition() {
        if (slideAnimator != null) {
            slideAnimator.cancel();
            slideAnimator = null;
        }
        for (VideoPage p : pages) p.setTranslationY(0f);
    }

    private void transitionTo(int target, int dir) {
        final boolean ended = waitingForNext == index;
        waitingForNext = -1;
        transitioning = true;
        cancelPendingPreload();
        cancelPendingControls();
        cancelSlideTransition();
        final int token = ++switchToken;
        final int oldSlot = curSlot;
        final int newSlot = 1 - curSlot;
        final VideoPage oldPage = pages[oldSlot];
        final Aweme old = current();
        if (old != null) {
            // 无论是否播满 2 秒或是否出帧，只要曾经展示过并被用户划走，一律永久记入已看去重，杜绝秒划跳过后反复重现！
            App.get().store().markFeedSeen(old.id);
            App.get().api().rememberRecentGid(old.id);
            long pos = oldPage.position();
            boolean finished = ended || reachedEnd(old, oldPage, pos);
            if (finished) {
                PlaybackMemory.clear(old.id);
            } else if (oldPage.isPrepared()) {
                long dur = oldPage.duration();
                if (dur <= 0) dur = old.durationMs;
                PlaybackMemory.save(old.id, pos, dur);
            }
            if (pos >= 2000L || oldPage.hasRenderedFrame()) {
                saveWatched(old, pos);
            }
            // 秒划跳过也作为已曝光/未读完上报给抖音历史接口（pre_item_id/pre_item_seen），帮助推荐引擎收敛去重
            reportWatchAsync(old, Math.max(pos, oldPage.hasRenderedFrame() ? 1000L : 300L), finished);
        }
        oldPage.animate().withEndAction(null).cancel();
        oldPage.hideChromeImmediately(false);
        oldPage.hideInfoPreviewImmediately();

        // 无感切换快速路径（参考 lvguo-core）：单解码器模式下复用同一个 ExoPlayer + SurfaceView，
        // 同时配合轻量滑动过渡动画与预载封面，既有即时的滑屏跟手反馈，又避免销毁/重建硬解导致的卡顿与黑屏。
        Aweme targetAweme = items.get(target);
        if (!VideoPage.canUseStandbyDecoder() && targetAweme != null) {
            boolean seamlessOk = false;
            if (dir > 0 && target == index + 1 && oldPage.hasQueuedNext(targetAweme.id)) {
                seamlessOk = oldPage.advanceToQueuedNext(targetAweme, false);
            } else if (oldPage.hasLivePlayer()) {
                seamlessOk = oldPage.replaceAwemeInPlace(targetAweme);
            }
            if (seamlessOk) {
                index = target;
                slotIndex[oldSlot] = target;
                lastAppliedQuality = App.get().store().quality();
                App.get().store().markFeedSeen(targetAweme.id);
                App.get().api().rememberRecentGid(targetAweme.id);
                if (host != null) host.onItemChanged(targetAweme);
                preloadUpcomingCovers(index);
                if (dir != 0) {
                    oldPage.playSlideInEffect(dir);
                }
                transitioning = false;
                schedulePreloadAround(index);
                if (items.size() - 1 - index <= 5 && host != null) host.onNearEnd();
                return;
            }
        }

        oldPage.pauseSilently();

        final VideoPage targetPage = pages[newSlot];
        targetPage.animate().withEndAction(null).cancel();
        boolean prewarmed = slotIndex[newSlot] == target;
        // Release the previous hardware decoder BEFORE starting the next video whenever
        // standby dual-decoder mode is off; otherwise single-slot TV decoders (e.g. MTK OMX)
        // fail with ENOMEM and fall back to laggy/buggy software decoding.
        if (!VideoPage.canUseStandbyDecoder()) {
            oldPage.releasePlayer();
            if (!prewarmed) oldPage.setVisibility(GONE);
        }
        if (!prewarmed) {
            targetPage.releasePlayer();
            targetPage.setAweme(items.get(target), false);
            slotIndex[newSlot] = target;
        }
        index = target;
        curSlot = newSlot;
        lastAppliedQuality = App.get().store().quality();
        Aweme nowCur = current();
        if (nowCur != null) {
            App.get().store().markFeedSeen(nowCur.id);
            App.get().api().rememberRecentGid(nowCur.id);
        }
        if (host != null) host.onItemChanged(nowCur);
        preloadUpcomingCovers(index);

        // 立刻开播目标视频（若已预热首帧则 0ms 无感起播），并默认展示几秒抖音信息与互动计数层
        targetPage.play();
        targetPage.showInfoPreview();

        final float h = getHeight() > 0 ? getHeight() : Ui.dp(this, 720);
        final float offset = dir == 0 ? 0f : (dir > 0 ? h : -h);
        targetPage.setTranslationY(offset);
        targetPage.setAlpha(1f);
        targetPage.setVisibility(VISIBLE);
        bringChildToFront(targetPage);
        if (commentDrawer != null) bringChildToFront(commentDrawer);
        if (menu != null) bringChildToFront(menu);

        if (dir == 0) {
            oldPage.releasePlayer();
            oldPage.setVisibility(GONE);
            oldPage.setTranslationY(0f);
            slotIndex[oldSlot] = -1;
            targetPage.setTranslationY(0f);
            transitioning = false;
            schedulePreloadAround(index);
            if (items.size() - 1 - index <= 5 && host != null) host.onNearEnd();
            return;
        }

        final boolean animateOld = oldPage.getVisibility() == VISIBLE;
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(200);
        anim.setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
        anim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            float inY = offset * (1f - f);
            targetPage.setTranslationY(inY);
            if (animateOld) oldPage.setTranslationY(inY - offset);
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (slideAnimator == animation) slideAnimator = null;
                targetPage.setTranslationY(0f);
                oldPage.releasePlayer();
                oldPage.setVisibility(GONE);
                oldPage.setTranslationY(0f);
                slotIndex[oldSlot] = -1;
                transitioning = false;
                if (advanceWhenReady()) return;
                if (token == switchToken && App.get().store().preload() && index + 1 < items.size()) {
                    schedulePreloadAround(index);
                }
            }
            @Override public void onAnimationCancel(android.animation.Animator animation) {
                if (slideAnimator == animation) slideAnimator = null;
                transitioning = false;
            }
        });
        slideAnimator = anim;
        anim.start();
        if (items.size() - 1 - index <= 5 && host != null) host.onNearEnd();
    }

    public void addItems(List<Aweme> more) {
        if (more == null || more.isEmpty()) return;
        int previousSize = items.size();
        Set<String> seen = dedupWithStore ? App.get().store().seenFeedIds() : Collections.emptySet();
        List<Aweme> fallback = new ArrayList<>();
        for (Aweme a : more) {
            if (a == null || a.id == null || a.id.isEmpty() || sessionIds.contains(a.id)) continue;
            if (seen.contains(a.id)) {
                if (items.isEmpty()) fallback.add(a);
            } else {
                items.add(a);
                sessionIds.add(a.id);
            }
        }
        if (items.isEmpty()) {
            for (Aweme a : fallback) if (sessionIds.add(a.id)) items.add(a);
        }
        if (items.size() == previousSize) return;
        preloadUpcomingCovers(Math.max(0, index));
        if (index < 0 && !items.isEmpty()) {
            pendingManualAdvance = false;
            showAt(0);
        } else if (pendingManualAdvance && !transitioning && !overlayOpen()
                && playbackEnabled && index >= 0 && index + 1 < items.size()) {
            pendingManualAdvance = false;
            transitionTo(index + 1, 1);
        } else if (!advanceWhenReady() && index >= 0 && App.get().store().preload()
                && index + 1 < items.size()) {
            schedulePreloadAround(index);
        }
        if (index >= 0 && items.size() - 1 - index <= 5 && host != null) host.onNearEnd();
    }

    /**
     * 无黑屏平滑替换推荐流：
     * 网络请求期间保持当前视频继续播放，新列表到达后直接从当前画面向上滑入新推荐流第 1 条视频。
     */
    public boolean replaceItemsSmoothly(List<Aweme> fresh) {
        return replaceItemsSmoothly(fresh, true);
    }

    public boolean replaceItemsSmoothly(List<Aweme> fresh, boolean saveOldToCurrentAccount) {
        if (fresh == null || fresh.isEmpty()) return false;
        final Aweme old = current();
        final String oldId = old == null ? "" : old.id;
        Set<String> seen = dedupWithStore ? App.get().store().seenFeedIds() : Collections.emptySet();
        List<Aweme> nextItems = new ArrayList<>();
        List<Aweme> fallback = new ArrayList<>();
        Set<String> addedIds = new HashSet<>();
        for (Aweme a : fresh) {
            if (a == null || a.id == null || a.id.isEmpty() || a.id.equals(oldId)) continue;
            if (!addedIds.add(a.id)) continue;
            if (seen.contains(a.id)) fallback.add(a);
            else nextItems.add(a);
        }
        if (nextItems.isEmpty()) nextItems.addAll(fallback);
        if (nextItems.isEmpty()) {
            for (Aweme a : fresh) {
                if (a != null && a.id != null && !a.id.isEmpty() && addedIds.add(a.id)) {
                    nextItems.add(a);
                }
            }
        }
        if (nextItems.isEmpty()) return false;

        if (items.isEmpty() || index < 0 || pages[curSlot] == null) {
            showItems(nextItems, 0);
            return true;
        }

        if (commentDrawer != null) commentDrawer.dismissImmediately();
        if (menu != null) closeMenu(false);
        final boolean ended = waitingForNext == index;
        waitingForNext = -1;
        pendingManualAdvance = false;
        transitioning = true;
        consecutiveErrors = 0;
        cancelErrorSkip();
        cancelPendingPreload();
        cancelPendingControls();
        cancelSlideTransition();

        final int token = ++switchToken;
        final int oldSlot = curSlot;
        final int newSlot = 1 - curSlot;
        final VideoPage oldPage = pages[oldSlot];
        if (old != null && saveOldToCurrentAccount) {
            App.get().store().markFeedSeen(old.id);
            App.get().api().rememberRecentGid(old.id);
            long pos = oldPage.position();
            boolean finished = ended || reachedEnd(old, oldPage, pos);
            if (finished) {
                PlaybackMemory.clear(old.id);
            } else if (oldPage.isPrepared()) {
                long dur = oldPage.duration();
                if (dur <= 0) dur = old.durationMs;
                PlaybackMemory.save(old.id, pos, dur);
            }
            if (pos >= 2000L || oldPage.hasRenderedFrame()) {
                saveWatched(old, pos);
            }
            reportWatchAsync(old, Math.max(pos, oldPage.hasRenderedFrame() ? 1000L : 300L), finished);
        }

        oldPage.animate().withEndAction(null).cancel();
        oldPage.hideChromeImmediately(false);
        oldPage.hideInfoPreviewImmediately();
        oldPage.pauseSilently();
        if (!VideoPage.canUseStandbyDecoder()) {
            oldPage.releasePlayer();
        }

        items.clear();
        sessionIds.clear();
        for (Aweme a : nextItems) {
            items.add(a);
            sessionIds.add(a.id);
        }
        preloadUpcomingCovers(0);

        final VideoPage targetPage = pages[newSlot];
        targetPage.animate().withEndAction(null).cancel();
        targetPage.releasePlayer();
        targetPage.setAweme(items.get(0), false);
        slotIndex[newSlot] = 0;
        slotIndex[oldSlot] = -1;
        index = 0;
        curSlot = newSlot;
        playbackEnabled = true;
        lastAppliedQuality = App.get().store().quality();

        Aweme nowCur = current();
        if (nowCur != null) {
            App.get().store().markFeedSeen(nowCur.id);
            App.get().api().rememberRecentGid(nowCur.id);
        }
        if (host != null) host.onItemChanged(nowCur);

        targetPage.play();
        targetPage.showInfoPreview();

        final float h = getHeight() > 0 ? getHeight() : Ui.dp(this, 720);
        targetPage.setTranslationY(h);
        targetPage.setAlpha(1f);
        targetPage.setVisibility(VISIBLE);
        bringChildToFront(targetPage);

        final boolean animateOld = oldPage.getVisibility() == VISIBLE;
        android.animation.ValueAnimator anim = android.animation.ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(220);
        anim.setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f));
        anim.addUpdateListener(a -> {
            float f = (Float) a.getAnimatedValue();
            float inY = h * (1f - f);
            targetPage.setTranslationY(inY);
            if (animateOld) oldPage.setTranslationY(inY - h);
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animation) {
                if (slideAnimator == animation) slideAnimator = null;
                targetPage.setTranslationY(0f);
                oldPage.releasePlayer();
                oldPage.setVisibility(GONE);
                oldPage.setTranslationY(0f);
                slotIndex[oldSlot] = -1;
                transitioning = false;
                if (advanceWhenReady()) return;
                if (token == switchToken && App.get().store().preload() && index + 1 < items.size()) {
                    schedulePreloadAround(index);
                }
            }

            @Override public void onAnimationCancel(android.animation.Animator animation) {
                if (slideAnimator == animation) slideAnimator = null;
                transitioning = false;
            }
        });
        slideAnimator = anim;
        anim.start();
        if (items.size() - 1 - index <= 5 && host != null) host.onNearEnd();
        return true;
    }

    /**
     * 当后台云端历史同步完成、或用户修改了「推荐视频时效」后，
     * 实时清理当前播放位置之后尚未播放的已看视频与超期旧视频，确保下一条直接是新鲜未看内容。
     */
    public void pruneQueuedSeenAndOld() {
        if (!dedupWithStore || items.isEmpty() || index < 0 || transitioning) return;
        ink.pengfei.douyin.util.Store store = App.get().store();
        Set<String> seen = store.seenFeedIds();
        int maxAgeDays = store.feedMaxAgeDays();
        long minCreateMs = maxAgeDays > 0 ? (System.currentTimeMillis() - maxAgeDays * 86_400_000L) : 0L;
        int removed = 0;
        for (int i = items.size() - 1; i > index; i--) {
            Aweme a = items.get(i);
            if (a == null) continue;
            long createMs = a.createTime <= 0L ? 0L
                    : (a.createTime < 10_000_000_000L ? a.createTime * 1000L : a.createTime);
            boolean tooOld = minCreateMs > 0L && createMs > 0L && createMs < minCreateMs;
            if (seen.contains(a.id) || tooOld) {
                items.remove(i);
                removed++;
            }
        }
        if (removed > 0) {
            int standby = 1 - curSlot;
            slotIndex[standby] = -1;
            pages[standby].setStandby(true);
            pages[standby].setVisibility(GONE);
            if (playbackEnabled && App.get().store().preload() && index + 1 < items.size()) {
                schedulePreloadAround(index);
            }
            if (items.size() - 1 - index <= 4 && host != null) {
                host.onNearEnd();
            }
        }
    }

    public void showItems(List<Aweme> initial, int start) {
        clearItems();
        playbackEnabled = true;
        consecutiveErrors = 0;
        cancelErrorSkip();
        if (initial == null || initial.isEmpty()) return;
        for (Aweme a : initial) {
            if (a != null && a.id != null) {
                items.add(a);
                sessionIds.add(a.id);
            }
        }
        if (!items.isEmpty()) showAt(Math.max(0, Math.min(start, items.size() - 1)));
    }

    public void clearItems() {
        if (commentDrawer != null) commentDrawer.dismissImmediately();
        boolean keepPlayback = playbackEnabled;
        stop();
        playbackEnabled = keepPlayback;
        cancelSlideTransition();
        cancelErrorSkip();
        waitingForNext = -1;
        for (VideoPage page : pages) {
            page.animate().withEndAction(null).cancel();
            page.releasePlayer();
            page.setVisibility(GONE);
        }
        items.clear();
        sessionIds.clear();
        lastWatchedId = null;
        lastWatchedFinished = false;
        slotIndex[0] = slotIndex[1] = -1;
        index = -1;
        curSlot = 0;
        transitioning = false;
    }

    private boolean advanceWhenReady() {
        if (waitingForNext < 0 || waitingForNext != index || transitioning || overlayOpen()
                || !playbackEnabled || !App.get().store().autoNext()
                || index + 1 >= items.size()) return false;
        transitionTo(index + 1, 1);
        return true;
    }

    public void showAt(int i) {
        if (items.isEmpty()) return;
        if (commentDrawer != null) commentDrawer.dismissImmediately();
        cancelPendingPreload();
        cancelPendingControls();
        cancelSlideTransition();
        switchToken++;
        i = Math.max(0, Math.min(items.size() - 1, i));
        index = i;
        waitingForNext = -1;
        transitioning = false;
        curSlot = 0;
        slotIndex[0] = i;
        slotIndex[1] = -1;
        pages[1].releasePlayer();
        pages[1].setVisibility(GONE);
        pages[1].setTranslationY(0);
        pages[1].setAlpha(1f);

        pages[0].releasePlayer();
        pages[0].setVisibility(VISIBLE);
        bringChildToFront(pages[0]);
        pages[0].setTranslationY(0);
        pages[0].setAlpha(1f);
        lastAppliedQuality = App.get().store().quality();
        Aweme shown = items.get(i);
        if (shown != null && playbackEnabled) {
            App.get().store().markFeedSeen(shown.id);
            App.get().api().rememberRecentGid(shown.id);
        }
        pages[0].setAweme(shown, playbackEnabled);
        preloadUpcomingCovers(i);
        if (host != null) host.onItemChanged(current());
        schedulePreloadAround(i);
    }

    private void preload(int slot, int at) {
        VideoPage p = pages[slot];
        if (at >= 0 && at < items.size()) {
            boolean fresh = slotIndex[slot] != at;
            if (fresh) {
                p.setAweme(items.get(at), false);
                slotIndex[slot] = at;
            }
            if (VideoPage.canUseStandbyDecoder()) {
                // 保持在视口内 (translationY=0) 且位于当前播放页下方被完全遮挡，
                // 让 TextureView 立刻分配 SurfaceTexture 并完成首帧解码，切入时 0ms 直出真画面。
                p.setTranslationY(0f);
                p.setAlpha(1f);
                p.setVisibility(VISIBLE);
                p.prepareStandby();
            } else {
                p.setVisibility(INVISIBLE);
            }
        } else {
            slotIndex[slot] = -1;
            p.setVisibility(GONE);
            p.releasePlayer();
        }
    }

    // ------------------------------------------------------------ like

    // ------------------------------------------------------------ remote companion bridge

    public void remoteLike() { toggleLike(); }
    public void remoteCollect() { toggleCollect(); }
    public void remoteFollow() { toggleFollow(); }
    public void remoteComments() { openComments(); }
    public void remoteMenu() { openMenu(); }
    public void remoteDanmakuToggle() {
        boolean next = !App.get().store().danmakuOn();
        App.get().store().setDanmakuOn(next);
        refreshDanmakuSettings();
        flash(next ? "弹幕已开启" : "弹幕已关闭");
    }
    public void remoteSeek(int seconds) {
        VideoPage cur = pages[curSlot];
        if (cur == null) return;
        long target = cur.seekBy(seconds * 1000L);
        cur.showChrome();
        if (target >= 0) {
            handler.removeCallbacks(dismissSeek);
            showSeekHud(seconds < 0 ? -1 : 1, target, cur.duration());
            handler.postDelayed(dismissSeek, 900);
        }
    }
    public boolean isCurrentPlaying() {
        VideoPage cur = pages[curSlot];
        return cur != null && cur.isPlaying();
    }
    public long currentPositionMs() {
        VideoPage cur = pages[curSlot];
        return cur == null ? 0L : cur.position();
    }
    public long currentDurationMs() {
        VideoPage cur = pages[curSlot];
        return cur == null ? 0L : cur.duration();
    }

    private void toggleFollow() {
        final Aweme a = current();
        if (a == null || a.authorSecUid == null || a.authorSecUid.isEmpty()) return;
        if (!App.get().api().loggedIn()) {
            if (host != null) host.onLoginRequired();
            return;
        }
        final String key = a.authorSecUid;
        if (!pendingFollows.add(key)) return;
        final boolean cur = App.get().api().isFollowed(
                a.authorSecUid, a.authorFollowStatus == 1 || a.authorFollowStatus == 2);
        final boolean target = !cur;
        a.authorFollowStatus = target ? 1 : 0;
        pages[curSlot].setFollowed(target);
        Async.run(() -> App.get().api().follow(a.authorSecUid, a.authorUid, target), (ok, err) -> {
            pendingFollows.remove(key);
            if (!Boolean.TRUE.equals(ok)) {
                a.authorFollowStatus = cur ? 1 : 0;
                if (isAttachedToWindow() && current() == a) {
                    pages[curSlot].setFollowed(cur);
                    String reason = App.get().api().lastFollowError();
                    flash(reason.isEmpty() ? (target ? "关注失败" : "取消关注失败") : reason);
                }
            } else if (isAttachedToWindow() && current() == a) {
                flash(target ? "已关注 @" + a.authorName : "已取消关注");
            }
        });
    }

    private void toggleLike() {
        final Aweme a = current();
        if (a == null) return;
        android.util.Log.d("dytv-actions", "toggleLike " + a.id + " digged=" + a.userDigged);
        if (!App.get().api().loggedIn()) {
            if (host != null) host.onLoginRequired();
            return;
        }
        if (!pendingLikes.add(a.id)) return;
        final boolean target = a.userDigged != 1;
        if (target) heartBurst();
        final long oldCount = a.diggCount;
        a.userDigged = target ? 1 : 0;
        a.diggCount = Math.max(0, a.diggCount + (target ? 1 : -1));
        pages[curSlot].setDigg(a.diggCount, target, true);
        Async.run(new Async.Fn<Boolean>() {
            @Override public Boolean run() {
                return App.get().api().like(a.id, target);
            }
        }, new Async.Cb<Boolean>() {
            @Override public void done(Boolean value, Exception error) {
                pendingLikes.remove(a.id);
                if (!Boolean.TRUE.equals(value)) {
                    a.userDigged = target ? 0 : 1;
                    a.diggCount = oldCount;
                    if (isAttachedToWindow() && current() == a) {
                        pages[curSlot].setDigg(a.diggCount, a.userDigged == 1);
                        String reason = App.get().api().lastLikeError();
                        if (App.get().api().lastLikeAuthError()) {
                            flash(reason.isEmpty() ? "登录状态已失效，请重新扫码登录" : reason);
                        } else if (!reason.isEmpty()) {
                            flash((target ? "点赞失败：" : "取消点赞失败：") + reason);
                        } else {
                            flash(target ? "点赞失败，请稍后重试" : "取消点赞失败，请稍后重试");
                        }
                    }
                } else if (isAttachedToWindow() && current() == a) {
                    if (pages[curSlot].isChromeVisible()) pages[curSlot].resetChromeTimeout();
                    flash(target ? "已点赞" : "已取消点赞");
                }
            }
        });
    }

    private void toggleCollect() {
        final Aweme a = current();
        if (a == null) return;
        if (!App.get().api().loggedIn()) {
            if (host != null) host.onLoginRequired();
            return;
        }
        if (!pendingCollects.add(a.id)) return;
        final boolean target = a.userCollected != 1;
        final long oldCount = a.collectCount;
        a.userCollected = target ? 1 : 0;
        a.collectCount = Math.max(0L, a.collectCount + (target ? 1L : -1L));
        pages[curSlot].setCollect(a.collectCount, target, true);
        Async.run(new Async.Fn<Boolean>() {
            @Override public Boolean run() {
                return App.get().api().collect(a.id, target);
            }
        }, new Async.Cb<Boolean>() {
            @Override public void done(Boolean value, Exception error) {
                pendingCollects.remove(a.id);
                if (!Boolean.TRUE.equals(value)) {
                    a.userCollected = target ? 0 : 1;
                    a.collectCount = oldCount;
                    if (isAttachedToWindow() && current() == a) {
                        pages[curSlot].setCollect(a.collectCount, a.userCollected == 1, false);
                        String reason = App.get().api().lastCollectError();
                        if (App.get().api().lastCollectAuthError()) {
                            flash(reason.isEmpty() ? "登录状态已失效，请重新扫码登录" : reason);
                        } else if (!reason.isEmpty()) {
                            flash((target ? "收藏失败：" : "取消收藏失败：") + reason);
                        } else {
                            flash(target ? "收藏失败，请稍后重试" : "取消收藏失败，请稍后重试");
                        }
                    }
                } else if (isAttachedToWindow() && current() == a) {
                    if (pages[curSlot].isChromeVisible()) pages[curSlot].resetChromeTimeout();
                    flash(target ? "已加入收藏" : "已取消收藏");
                }
            }
        });
    }

    private void heartBurst() {
        ink.pengfei.douyin.ui.widget.LikeBurstView.playIn(this);
    }

    private void cancelErrorSkip() {
        if (pendingErrorSkip != null) {
            handler.removeCallbacks(pendingErrorSkip);
            pendingErrorSkip = null;
        }
    }

    private void handlePlaybackError(final Aweme a) {
        if (a == null) return;
        if (host != null) host.onPlaybackError(a);
        final int errIdx = items.indexOf(a);
        if (errIdx < 0) return;
        if (errIdx != index) {
            items.remove(errIdx);
            if (errIdx < index) index--;
            slotIndex[curSlot] = index;
            if (items.size() - 1 - Math.max(0, index) <= 4 && host != null) host.onNearEnd();
            return;
        }
        if (consecutiveErrors >= 2 || items.size() <= 1) {
            flash("当前视频暂时无法播放，请按 ↑ ↓ 切换视频");
            if (items.size() <= 1 && host != null) host.onNearEnd();
            return;
        }
        consecutiveErrors++;
        flash("该视频无法播放，即将跳过");
        cancelErrorSkip();
        pendingErrorSkip = () -> {
            pendingErrorSkip = null;
            if (!isAttachedToWindow()) return;
            int idx = items.indexOf(a);
            if (idx < 0 || idx != index) return;
            items.remove(idx);
            slotIndex[0] = slotIndex[1] = -1;
            if (!items.isEmpty()) {
                showAt(Math.min(idx, items.size() - 1));
            } else {
                index = -1;
                if (host != null) host.onNearEnd();
            }
            if (items.size() - 1 - Math.max(0, index) <= 4 && host != null) host.onNearEnd();
        };
        handler.postDelayed(pendingErrorSkip, 450);
    }

    public void flash(String msg) {
        Ui.notice(this, msg);
    }

    private void showSeekHud(int dir, long pos, long dur) {
        if (seekHud == null) {
            seekHud = Ui.bold(getContext(), "", 15, 0xFFFFFFFF);
            seekHud.setGravity(Gravity.CENTER);
            seekHud.setBackground(Ui.round(getContext(), 0xEB1C1C1F, 24));
            seekHud.setPadding(Ui.dp(getContext(), 22), Ui.dp(getContext(), 11),
                    Ui.dp(getContext(), 22), Ui.dp(getContext(), 11));
            LayoutParams p = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            p.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            p.bottomMargin = Ui.dp(getContext(), 48);
            addView(seekHud, p);
        }
        Aweme cur = current();
        long total = dur > 0 ? dur : (cur == null ? 0 : cur.durationMs);
        String timeText = total > 0
                ? (VideoPage.fmt(pos) + " / " + VideoPage.fmt(total))
                : VideoPage.fmt(pos);
        seekHud.setText((dir < 0 ? "« 后退   " : "快进 »   ") + timeText);
        seekHud.setVisibility(VISIBLE);
        if (menu != null) bringChildToFront(menu);
    }

    private void hideSeekHud() {
        if (seekHud != null) seekHud.setVisibility(GONE);
    }

    // ------------------------------------------------------------ menu

    private void openMenu() {
        final Aweme a = current();
        if (a == null || overlayOpen()) return;
        menuAweme = a;
        menuBackDown = false;
        resumeAfterPanel = pages[curSlot].wantsPlayback();
        pages[curSlot].pause();
        pages[curSlot].setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);

        menu = new FrameLayout(getContext());
        menu.setBackgroundColor(0x99000000);
        menu.setClickable(true);
        menu.setOnClickListener(v -> closeMenu(true));

        LinearLayout panel = Ui.column(getContext());
        panel.setBackground(Ui.roundStroke(getContext(), Ui.SURFACE, 20, Ui.SEPARATOR, 1));
        Ui.padding(panel, 26, 22, 26, 20);
        panel.setClickable(true);

        LinearLayout titleRow = Ui.row(getContext());
        TextView title = Ui.bold(getContext(), "视频操作", 21, Ui.TEXT);
        titleRow.addView(title);
        panel.addView(titleRow);

        String text = a.desc == null || a.desc.isEmpty() ? "抖音视频" : a.desc;
        TextView sub = Ui.ellipsis(getContext(), text, 12, Ui.TEXT_3, 1);
        sub.setPadding(0, Ui.dp(getContext(), 6), 0, Ui.dp(getContext(), 18));
        panel.addView(sub);

        boolean liked = a.userDigged == 1;
        boolean collected = a.userCollected == 1;
        int curRot = pages[curSlot] == null ? 0 : pages[curSlot].getRotationDegrees();
        String rotText = curRot == 0 ? "画面旋转" : ("旋转 (" + curRot + "°)");
        String[] entries = new String[]{
                "播放与弹幕设置", rotText, "从头播放",
                liked ? "取消点赞" : "点赞",
                collected ? "取消收藏" : "收藏",
                "作者主页"
        };
        int[] icons = new int[]{
                IconView.SLIDERS, IconView.REFRESH, IconView.PLAY_CIRCLE,
                IconView.HEART, IconView.STAR, IconView.USER
        };

        LinearLayout row = null;
        List<TextView> options = new ArrayList<>();
        for (int i = 0; i < entries.length; i++) {
            final int which = i;
            if (i % 3 == 0) {
                row = Ui.row(getContext());
                row.setClipChildren(false);
                panel.addView(row, Ui.margin(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 0, i == 0 ? 0 : 10, 0, 0));
            }
            boolean marked = (i == 1 && curRot != 0) || (i == 3 && liked) || (i == 4 && collected);
            final TextView b = menuOption(entries[i], icons[i], marked);
            b.setId(View.generateViewId());
            b.setOnClickListener(v -> activateMenu(which));
            options.add(b);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(getContext(), 52), 1f);
            lp.leftMargin = i % 3 == 0 ? 0 : Ui.dp(getContext(), 10);
            row.addView(b, lp);
        }
        int cols = 3;
        int total = options.size();
        for (int i = 0; i < total; i++) {
            TextView b = options.get(i);
            int r = i / cols;
            int c = i % cols;
            b.setNextFocusLeftId(c > 0 ? options.get(i - 1).getId() : b.getId());
            b.setNextFocusRightId(c < cols - 1 && i + 1 < total ? options.get(i + 1).getId() : b.getId());
            b.setNextFocusUpId(r > 0 ? options.get(i - cols).getId() : b.getId());
            b.setNextFocusDownId(i + cols < total ? options.get(i + cols).getId() : b.getId());
        }

        FrameLayout.LayoutParams pp = new FrameLayout.LayoutParams(
                Math.min(Ui.dp(getContext(), 760), getResources().getDisplayMetrics().widthPixels - Ui.dp(getContext(), 120)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        pp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        pp.bottomMargin = Ui.dp(getContext(), 48);
        menu.addView(panel, pp);
        addView(menu, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        Ui.enter(panel, 0, 24, 200);
        final TextView firstOpt = options.get(0);
        firstOpt.requestFocus();
        firstOpt.post(() -> {
            if (menu != null && !firstOpt.hasFocus()) {
                firstOpt.setFocusableInTouchMode(true);
                firstOpt.requestFocus();
                firstOpt.setFocusableInTouchMode(false);
            }
        });
        seekHudVisibility(false);
    }

    private TextView menuOption(String label, int iconType, boolean marked) {
        final TextView b = Ui.action(getContext(), label, iconType, false);
        b.setOnFocusChangeListener(null);
        final Runnable paint = new Runnable() {
            @Override public void run() {
                Ui.tile(b, b.hasFocus(), marked, 14);
            }
        };
        b.setOnFocusChangeListener((v, has) -> paint.run());
        paint.run();
        return b;
    }

    private void activateMenu(int which) {
        Aweme a = menuAweme;
        switch (which) {
            case 0:
                closeMenu(true);
                openPlaybackSettings(0);
                break;
            case 1: {
                closeMenu(true);
                VideoPage cur = pages[curSlot];
                if (cur != null) {
                    int deg = cur.rotateNext();
                    flash(deg == 0 ? "画面已恢复默认方向" : "画面已旋转 " + deg + "°");
                }
                break;
            }
            case 2: {
                closeMenu(false);
                waitingForNext = -1;
                if (a != null) PlaybackMemory.clear(a.id);
                VideoPage page = pages[curSlot];
                if (page.seekBy(-page.position()) < 0) page.setAweme(a, true);
                else {
                    page.play();
                    page.showInfoPreview();
                }
                break;
            }
            case 3:
                closeMenu(true);
                toggleLike();
                break;
            case 4:
                closeMenu(true);
                toggleCollect();
                break;
            case 5:
                closeMenu(false);
                if (a != null && host != null) host.onOpenProfile(a);
                break;
            default:
                closeMenu(true);
        }
    }

    private void openComments() {
        final Aweme a = current();
        if (a == null || commentDrawer != null) return;
        if (menu != null) closeMenu(true);
        stopSeeking();
        hideSeekHud();
        VideoPage curPage = pages[curSlot];
        if (curPage != null && curPage.isChromeVisible()) {
            curPage.hideChromeImmediately(false);
        } else if (curPage != null && curPage.isInfoPreviewVisible()) {
            curPage.hideInfoPreviewImmediately();
        }
        CommentDrawerView drawer = new CommentDrawerView(getContext(), a, new CommentDrawerView.Listener() {
            @Override public void onDismissed() {
                commentDrawer = null;
                if (!overlayOpen()) requestFocus();
                advanceWhenReady();
            }

            @Override public void onOpenUser(String secUid, String nickname) {
                if (secUid == null || secUid.isEmpty() || host == null) return;
                Aweme stub = new Aweme();
                stub.authorSecUid = secUid;
                stub.authorName = nickname == null ? "" : nickname;
                host.onOpenProfile(stub);
            }

            @Override public void onTotalUpdated(long total) {
                a.commentCount = total;
                if (current() == a && pages[curSlot] != null) {
                    pages[curSlot].setDigg(a.diggCount, a.userDigged == 1);
                }
            }

            @Override public void onTogglePlayPause() {
                VideoPage p = pages[curSlot];
                if (p == null) return;
                if (p.wantsPlayback()) p.pauseSilently();
                else p.play();
            }
        });
        commentDrawer = drawer;
        addView(drawer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        drawer.focusInitial();
    }

    private void closeMenu(boolean resume) {
        if (menu == null) return;
        removeView(menu);
        menu = null;
        menuBackDown = false;
        longMenuOpened = false;
        if (pages[curSlot] != null) {
            pages[curSlot].setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        }
        seekHudVisibility(true);
        requestFocus();
        if (resume && resumeAfterPanel && !advanceWhenReady()) pages[curSlot].play();
    }

    /** 合并后的播放与弹幕设置弹窗：一级菜单展示当前值，进入某项后在二级菜单里单选。 */
    private void openPlaybackSettings(int focusIndex) {
        final android.app.Activity act = (android.app.Activity) getContext();
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        final boolean auto = App.get().store().autoNext();
        final String[] qualities = {"auto", "4k", "1080p", "720p", "540p"};
        final String[] qLabels = {"自动（最高画质）", "原画 / 4K", "1080p", "720p", "540p"};
        final int curQ = Math.max(0, java.util.Arrays.asList(qualities).indexOf(App.get().store().quality()));
        final int curRot = pages[curSlot] == null ? 0 : pages[curSlot].getRotationDegrees();
        int rotIdx = 0;
        for (int i = 0; i < VideoPage.ROTATIONS.length; i++) {
            if (VideoPage.ROTATIONS[i] == curRot) { rotIdx = i; break; }
        }
        final int curRotIdx = rotIdx;
        final boolean dmOn = DanmakuView.enabled();
        final String[] dmAlphas = new String[DanmakuView.ALPHAS.length];
        for (int i = 0; i < DanmakuView.ALPHAS.length; i++) dmAlphas[i] = DanmakuView.ALPHAS[i] + "%";
        final ink.pengfei.douyin.util.Store st = App.get().store();
        final int curAgeIdx = st.feedMaxAgeIndex();
        String[] rows = {
                "推荐视频时效\t" + st.feedMaxAgeLabel(),
                "自动连播\t" + (auto ? "开启" : "关闭"),
                "播放倍速\t" + VideoPage.speedLabel(),
                "清晰度\t" + qLabels[curQ],
                "画面旋转\t" + VideoPage.rotationLabel(curRot),
                "弹幕显示\t" + (dmOn ? "开启" : "关闭"),
                "弹幕速度\t" + DanmakuView.SPEED_LABELS[DanmakuView.speedIndex()],
                "弹幕字号\t" + DanmakuView.SIZE_LABELS[DanmakuView.sizeIndex()],
                "界面字号\t" + Ui.uiFontScaleLabel(),
                "弹幕不透明度\t" + dmAlphas[DanmakuView.alphaIndex()]
        };
        ink.pengfei.douyin.ui.widget.TvDialog.options(act, "播放与弹幕设置", null, rows, -1, focusIndex,
                null, idx -> {
                    if (idx == 0) {
                        ink.pengfei.douyin.ui.widget.TvDialog.options(act, "推荐视频时效",
                                "自动过滤抖音网页端夹带的早期考古旧视频",
                                ink.pengfei.douyin.util.Store.FEED_MAX_AGE_LABELS, curAgeIdx, curAgeIdx, null, k -> {
                                    st.setFeedMaxAgeDays(ink.pengfei.douyin.util.Store.FEED_MAX_AGE_DAYS[k]);
                                    pruneQueuedSeenAndOld();
                                    openPlaybackSettings(0);
                                }, () -> openPlaybackSettings(0));
                    } else if (idx == 1) {
                        ink.pengfei.douyin.ui.widget.TvDialog.options(act, "自动连播", null,
                                new String[]{"开启", "关闭"}, auto ? 0 : 1, auto ? 0 : 1, null, k -> {
                                    boolean nextAuto = k == 0;
                                    App.get().store().setAutoNext(nextAuto);
                                    if (!nextAuto) waitingForNext = -1;
                                    for (VideoPage p : pages) p.applyRepeatSetting();
                                    openPlaybackSettings(1);
                                }, () -> openPlaybackSettings(1));
                    } else if (idx == 2) {
                        int cur = VideoPage.speedIndex();
                        ink.pengfei.douyin.ui.widget.TvDialog.options(act, "播放倍速", null,
                                VideoPage.SPEED_LABELS, cur, cur, null, k -> {
                                    App.get().store().setSpeedIndex(k);
                                    refreshPlaybackSettings();
                                    openPlaybackSettings(2);
                                }, () -> openPlaybackSettings(2));
                    } else if (idx == 3) {
                        ink.pengfei.douyin.ui.widget.TvDialog.options(act, "清晰度", null,
                                qLabels, curQ, curQ, null, k -> {
                                    if (k != curQ) {
                                        Aweme.resetAuto4kCap();
                                        App.get().store().setQuality(qualities[k]);
                                        lastAppliedQuality = qualities[k];
                                        pages[curSlot].reloadQuality();
                                        pages[1 - curSlot].releasePlayer();
                                        slotIndex[1 - curSlot] = -1;
                                    }
                                    openPlaybackSettings(3);
                                }, () -> openPlaybackSettings(3));
                    } else if (idx == 4) {
                        ink.pengfei.douyin.ui.widget.TvDialog.options(act, "画面旋转", null,
                                VideoPage.ROTATION_LABELS, curRotIdx, curRotIdx, null, k -> {
                                    if (pages[curSlot] != null) {
                                        pages[curSlot].setRotationDegrees(VideoPage.ROTATIONS[k]);
                                    }
                                    openPlaybackSettings(4);
                                }, () -> openPlaybackSettings(4));
                    } else if (idx == 5) {
                        ink.pengfei.douyin.ui.widget.TvDialog.options(act, "弹幕开关", null,
                                new String[]{"开启", "关闭"}, dmOn ? 0 : 1, dmOn ? 0 : 1, null, k -> {
                                    App.get().store().setDanmakuOn(k == 0);
                                    refreshDanmakuSettings();
                                    openPlaybackSettings(5);
                                }, () -> openPlaybackSettings(5));
                    } else if (idx == 6) {
                        int cur = DanmakuView.speedIndex();
                        ink.pengfei.douyin.ui.widget.TvDialog.options(act, "弹幕速度", null,
                                DanmakuView.SPEED_LABELS, cur, cur, null, k -> {
                                    App.get().store().setDanmakuSpeed(k);
                                    refreshDanmakuSettings();
                                    openPlaybackSettings(6);
                                }, () -> openPlaybackSettings(6));
                    } else if (idx == 7) {
                        int cur = DanmakuView.sizeIndex();
                        ink.pengfei.douyin.ui.widget.TvDialog.options(act, "弹幕字号", null,
                                DanmakuView.SIZE_LABELS, cur, cur, null, k -> {
                                    App.get().store().setDanmakuSize(k);
                                    refreshDanmakuSettings();
                                    openPlaybackSettings(7);
                                }, () -> openPlaybackSettings(7));
                    } else if (idx == 8) {
                        PlayerOverlays.openUiFontSizeSettings(act, () -> openPlaybackSettings(8));
                    } else {
                        int cur = DanmakuView.alphaIndex();
                        ink.pengfei.douyin.ui.widget.TvDialog.options(act, "弹幕不透明度", null,
                                dmAlphas, cur, cur, null, k -> {
                                    App.get().store().setDanmakuAlpha(k);
                                    refreshDanmakuSettings();
                                    openPlaybackSettings(9);
                                }, () -> openPlaybackSettings(9));
                    }
                }, this::requestFocus);
    }

    private void seekHudVisibility(boolean visible) {
        if (seekHud != null && !visible) seekHud.setVisibility(GONE);
    }

    // ------------------------------------------------------------ share

    private void shareCurrent() {
        Aweme a = current();
        if (a == null || overlayOpen()) return;
        if (menu != null) closeMenu(false);
        if (host != null) host.onShare(a);
    }

    // ------------------------------------------------------------ lifecycle

    private void saveWatched(Aweme a, long pos) {
        App.get().store().markFeedSeen(a.id);
        if (host != null) host.onProgressSave(a, pos);
        else App.get().store().addRecent(a);
    }

    private boolean reachedEnd(Aweme a, VideoPage page, long pos) {
        long duration = page.duration();
        if (duration <= 0) duration = a.durationMs;
        return duration > 0 && pos >= duration;
    }

    private void reportWatchAsync(Aweme a, long posMs, boolean finished) {
        if (!App.get().store().syncWatchHistory()) return;
        boolean sameVideo = a.id.equals(lastWatchedId);
        String prevId = sameVideo ? null : lastWatchedId;
        boolean prevSeen = prevId != null && lastWatchedFinished;
        lastWatchedId = a.id;
        lastWatchedFinished = finished || (sameVideo && lastWatchedFinished);

        DouyinApi api = App.get().api();
        int session = api.loginSessionVersion();
        if (session == 0) return;
        Async.runBg(() -> {
            if (api.loginSessionVersion() == session) api.reportWatch(a, posMs, prevId, prevSeen);
            return null;
        }, null);
    }

    public void stop() {
        boolean wasEnabled = playbackEnabled;
        playbackEnabled = false;
        cancelPendingPreload();
        cancelPendingControls();
        cancelSlideTransition();
        VideoCache.cancelPreload();
        Aweme a = current();
        VideoPage page = pages[curSlot];
        if (wasEnabled && a != null && page != null) {
            long pos = page.position();
            if (pos >= 2000L || page.hasRenderedFrame()) saveWatched(a, pos);
            if (pos >= 2000L) reportWatchAsync(a, pos, waitingForNext == index || reachedEnd(a, page, pos));
        }
        if (page != null) page.saveAndReleasePlayer();
        int standbySlot = 1 - curSlot;
        pages[standbySlot].setStandby(true);
        pages[standbySlot].setVisibility(GONE);
        pages[standbySlot].setTranslationY(0f);
        slotIndex[standbySlot] = -1;
    }

    public void play() {
        playbackEnabled = true;
        if (advanceWhenReady()) return;
        if (waitingForNext == index && index >= 0 && App.get().store().autoNext()) {
            if (host != null) host.onNearEnd();
        } else if (index >= 0 && index < items.size()) {
            pages[curSlot].play();
        }
        if (App.get().store().preload() && index >= 0 && index + 1 < items.size()) {
            schedulePreloadAround(index);
        } else {
            preload(1 - curSlot, -1);
        }
    }

    public void pause() {
        if (index >= 0 && index < items.size()) pages[curSlot].pause();
    }

    public void refreshDanmakuSettings() {
        for (VideoPage p : pages) p.refreshDanmakuSettings();
    }

    public void refreshCurrentMeta(Aweme updated) {
        if (updated == null) return;
        Aweme cur = current();
        if (cur != null && cur.id.equals(updated.id) && pages[curSlot] != null) {
            cur.userDigged = updated.userDigged;
            cur.userCollected = updated.userCollected;
            cur.diggCount = updated.diggCount;
            cur.collectCount = updated.collectCount;
            cur.commentCount = updated.commentCount;
            cur.shareCount = updated.shareCount;
            pages[curSlot].setDigg(cur.diggCount, cur.userDigged == 1);
            pages[curSlot].setCollect(cur.collectCount, cur.userCollected == 1, false);
        }
    }

    public void refreshPlaybackSettings() {
        for (VideoPage p : pages) {
            p.applySpeedSetting();
            p.applyRepeatSetting();
        }
        String q = App.get().store().quality();
        if (!lastAppliedQuality.isEmpty() && !lastAppliedQuality.equals(q) && index >= 0 && index < items.size()) {
            lastAppliedQuality = q;
            pages[curSlot].reloadQuality();
            pages[1 - curSlot].releasePlayer();
            slotIndex[1 - curSlot] = -1;
        }
    }

    public void destroy() {
        cancelPendingPreload();
        cancelPendingControls();
        cancelSlideTransition();
        VideoCache.cancelPreload();
        handler.removeCallbacksAndMessages(null);
        for (VideoPage p : pages) p.animate().withEndAction(null).cancel();
        for (VideoPage p : pages) p.releaseAll();
    }

    private void cancelPendingControls() {
        stopSeeking();
        hideSeekHud();
        removeCallbacks(tapToggle);
        lastTapAt = 0;
    }
}
