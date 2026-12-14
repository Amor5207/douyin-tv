package com.android.douyin.tv.ui.page;

import com.android.douyin.tv.util.Store;

/** 页面与主框架之间的桥。 */
public interface ShellHost {
    void toast(String msg);

    void openLogin();

    void openRelay();

    void openShareEntry(Store.ShareEntry e);

    void playRecent(int index);

    void refreshDanmakuSettings();

    void refreshPlaybackSettings();

    /** 播放流的取数规则变了（例如是否收图文）：把已拉的列表作废，下次重新拉。 */
    default void refreshFeedSources() {}

    void onTabStep(int dir);

    boolean isFullscreen();

    void onToggleFullscreen();

    default void onChromeVisibilityChanged(boolean visible) {}

    /** 触屏版右侧面板开合：主框架把顶部菜单收进左侧。 */
    default void onSidePanelChanged(boolean open) {}
}
