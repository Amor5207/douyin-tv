package ink.pengfei.douyin;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import ink.pengfei.douyin.ui.IconView;
import ink.pengfei.douyin.ui.Ui;
import ink.pengfei.douyin.util.Images;
import ink.pengfei.douyin.util.ShareHub;
import ink.pengfei.douyin.util.Theme;

/** Standalone phone relay screen. */
public class ShareActivity extends Activity {
    private static volatile ShareActivity activeInstance;
    private TextView doneButton;

    public static void dismissIfOpen() {
        final ShareActivity inst = activeInstance;
        if (inst == null) return;
        inst.runOnUiThread(() -> {
            if (!inst.isFinishing() && !inst.isDestroyed()) {
                inst.finish();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        activeInstance = this;
    }

    @Override
    protected void onPause() {
        if (activeInstance == this) activeInstance = null;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (activeInstance == this) activeInstance = null;
        super.onDestroy();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!App.get().api().loggedIn() && !App.isGuestMode()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        Theme.applyWindow(this);
        setContentView(build());
        doneButton.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            doneButton.setFocusableInTouchMode(true);
            doneButton.requestFocus();
            doneButton.setFocusableInTouchMode(false);
        });
    }

    private View build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);

        String relay = ShareHub.get() == null ? "中转服务启动中…" : ShareHub.get().lanUrl();
        Bitmap qr = Images.qr(relay, Ui.dp(this, 260));

        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 48), Ui.dp(this, 64), Ui.dp(this, 48), Ui.dp(this, 20));

        LinearLayout left = Ui.column(this);
        left.setPadding(0, 0, Ui.dp(this, 24), 0);
        TextView title = Ui.bold(this, "手机遥控与投屏", 28, Ui.TEXT);
        left.addView(title);

        TextView d = Ui.text(this, "手机与电视连接同一 Wi-Fi，扫码即可遥控电视切换频道，或直接投送抖音视频分享链接、直播链接 / 房间号及搜片关键词。",
                14, Ui.TEXT_3, false);
        d.setLineSpacing(Ui.dp(this, 4), 1f);
        d.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 20));
        left.addView(d);
        TextView url = Ui.bold(this, relay, 20, Ui.ACCENT_TEXT);
        left.addView(url);

        TextView autoTip = Ui.text(this, "扫码后在手机端点击任意遥控、投屏或搜片按钮，电视将自动返回播放页",
                12.5f, Ui.TEXT_3, false);
        autoTip.setPadding(0, Ui.dp(this, 10), 0, 0);
        left.addView(autoTip);

        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout card = Ui.column(this);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setBackground(Ui.round(this, 0xFFFFFFFF, 22));
        card.setPadding(Ui.dp(this, 22), Ui.dp(this, 22), Ui.dp(this, 22), Ui.dp(this, 18));
        card.setElevation(Ui.dp(this, 14));
        ImageView qrView = new ImageView(this);
        qrView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (qr != null) qrView.setImageBitmap(qr);
        card.addView(qrView, Ui.lp(Ui.dp(this, 220), Ui.dp(this, 220)));
        TextView tip = Ui.text(this, "扫码打开手机遥控伴侣", 12, Ui.TEXT_3, false);
        tip.setGravity(Gravity.CENTER);
        tip.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        card.addView(tip);
        TextView done = Ui.action(this, "完成", IconView.CHECK, false);
        done.setId(View.generateViewId());
        done.setOnClickListener(v -> finish());
        doneButton = done;
        LinearLayout side = Ui.column(this);
        side.setGravity(Gravity.CENTER_HORIZONTAL);
        side.addView(card, Ui.lp(Ui.dp(this, 266), ViewGroup.LayoutParams.WRAP_CONTENT));
        side.addView(done, Ui.margin(Ui.dp(this, 168), Ui.dp(this, 46), 0, 16, 0, 0));
        row.addView(side);

        root.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView backTop = Ui.action(this, "返回", IconView.BACK, false);
        backTop.setId(View.generateViewId());
        backTop.setOnClickListener(v -> finish());
        done.setNextFocusLeftId(backTop.getId());
        done.setNextFocusUpId(backTop.getId());
        done.setNextFocusRightId(done.getId());
        done.setNextFocusDownId(done.getId());
        backTop.setNextFocusRightId(done.getId());
        backTop.setNextFocusDownId(done.getId());
        backTop.setNextFocusLeftId(backTop.getId());
        backTop.setNextFocusUpId(backTop.getId());
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 44));
        bp.leftMargin = Ui.dp(this, 40);
        bp.topMargin = Ui.dp(this, 26);
        root.addView(backTop, bp);
        return root;
    }
}
