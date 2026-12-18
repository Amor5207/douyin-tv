package ink.pengfei.douyin;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import ink.pengfei.douyin.model.LiveRoom;
import ink.pengfei.douyin.ui.IconView;
import ink.pengfei.douyin.ui.LiveFeedView;
import ink.pengfei.douyin.ui.Ui;
import ink.pengfei.douyin.util.Async;
import ink.pengfei.douyin.util.Theme;

import java.util.Collections;

/** Plays the selected room and returns to its entry point on Back. */
public class LiveRoomActivity extends Activity implements LiveFeedView.Host {
    private static final String ROOM = "room";
    private static final String WEB_RID = "webRid";
    private LiveFeedView player;
    private LinearLayout message;
    private TextView status;
    private TextView retry;
    private boolean resumed;

    public static void open(Context context, LiveRoom room) {
        context.startActivity(new Intent(context, LiveRoomActivity.class).putExtra(ROOM, room));
    }

    public static void open(Context context, String webRid) {
        context.startActivity(new Intent(context, LiveRoomActivity.class).putExtra(WEB_RID, webRid));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Theme.applyWindow(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(android.graphics.Color.BLACK);
        player = new LiveFeedView(this);
        player.setHost(this);
        root.addView(player, new FrameLayout.LayoutParams(-1, -1));

        message = Ui.column(this);
        message.setGravity(Gravity.CENTER);
        Ui.padding(message, 18, 12, 18, 12);
        status = Ui.text(this, "正在打开直播间…", 16, Ui.TEXT, false);
        status.setGravity(Gravity.CENTER);
        message.addView(status);
        LinearLayout actions = Ui.row(this);
        actions.setGravity(Gravity.CENTER);
        TextView back = Ui.action(this, "返回", IconView.BACK, false);
        back.setOnClickListener(v -> finish());
        actions.addView(back);
        retry = Ui.action(this, "重试", IconView.REFRESH, false);
        retry.setVisibility(View.GONE);
        actions.addView(retry);
        message.addView(actions, Ui.margin(-2, -2, 0, Ui.dp(this, 12), 0, 0));
        root.addView(message, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        setContentView(root);
        back.requestFocus();

        LiveRoom selected = (LiveRoom) getIntent().getSerializableExtra(ROOM);
        if (selected != null && !selected.id.isEmpty() && selected.playable()) {
            play(selected);
        } else {
            String webRid = selected == null ? getIntent().getStringExtra(WEB_RID) : selected.webRid;
            retry.setOnClickListener(v -> load(webRid));
            load(webRid);
        }
    }

    private void load(String webRid) {
        retry.setVisibility(View.GONE);
        status.setText("正在打开直播间…");
        Async.run(() -> App.get().api().liveRoom(webRid), (room, error) -> {
            if (isFinishing() || isDestroyed()) return;
            if (room != null) {
                play(room);
            } else {
                status.setText(error == null ? "直播未开播、已结束或暂无可播放线路" : "直播间加载失败");
                retry.setVisibility(View.VISIBLE);
                retry.requestFocus();
            }
        });
    }

    private void play(LiveRoom room) {
        message.setVisibility(View.GONE);
        player.setRooms(Collections.singletonList(room), resumed);
        player.requestFocus();
        player.showInfo(true);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (player != null) player.play();
    }

    @Override protected void onPause() {
        resumed = false;
        if (player != null) player.stop();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (player != null) player.release();
        super.onDestroy();
    }

    public boolean handleRemoteAction(String key) {
        return player != null && player.handleRemoteAction(key);
    }

    @Override public boolean isSingleRoom() { return true; }
    @Override public boolean isFullscreen() { return true; }
    @Override public void onNearEnd() {}
    @Override public void onTabStep(int direction) { finish(); }
    @Override public void onToggleFullscreen() {}
}
