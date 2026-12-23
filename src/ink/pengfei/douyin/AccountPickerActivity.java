package ink.pengfei.douyin;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import ink.pengfei.douyin.ui.IconView;
import ink.pengfei.douyin.ui.Ui;
import ink.pengfei.douyin.ui.widget.RoundFrame;
import ink.pengfei.douyin.ui.widget.TvDialog;
import ink.pengfei.douyin.util.AccountVault;
import ink.pengfei.douyin.util.Images;
import ink.pengfei.douyin.util.Theme;

import java.util.ArrayList;
import java.util.List;

/**
 * YouTube TV 风格「谁在观看？」大屏账号选择页：
 * - 每次冷启动 App 时弹出，默认聚焦上次使用的账号，按一次 OK 即 0 秒免扫码无密码直连；
 * - 支持多家庭成员/多账号一键免密切换、扫码添加新账号、向下键移除账号。
 */
public class AccountPickerActivity extends Activity {
    public static final String EXTRA_COLD_START = "cold_start";
    private static final int REQ_ADD_ACCOUNT = 201;
    private static final int[] AVATAR_PALETTE = {
            0xFF2B6F56, 0xFF3E5C8A, 0xFF7A4B78, 0xFF8A5D3B, 0xFF356E78, 0xFF6B5B95
    };

    private boolean coldStart;
    private boolean backDown;
    private FrameLayout root;
    private TextView backTopBtn;
    private TextView removeBtn;
    private AccountVault.AccountRecord selectedForManage;
    private View selectedTileView;
    private final List<View> accountTiles = new ArrayList<>();
    private View addTileView;

    public static void openForSwitch(Activity caller, int requestCode) {
        Intent i = new Intent(caller, AccountPickerActivity.class)
                .putExtra(EXTRA_COLD_START, false);
        caller.startActivityForResult(i, requestCode);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        coldStart = getIntent().getBooleanExtra(EXTRA_COLD_START, true);
        Theme.applyWindow(this);
        App.get().accounts().syncCurrentSessionToVault();
        if (App.get().accounts().count() == 0) {
            openFirstTimeQrLogin();
            return;
        }
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        renderPicker(-1);
    }

    @Override
    protected void onResume() {
        super.onResume();
        backDown = false;
    }

    private void openFirstTimeQrLogin() {
        startActivity(new Intent(this, LoginActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    private void renderPicker(int explicitFocusIndex) {
        root.removeAllViews();
        accountTiles.clear();
        selectedForManage = null;
        selectedTileView = null;
        addTileView = null;

        final List<AccountVault.AccountRecord> accounts = App.get().accounts().list();
        if (accounts.isEmpty()) {
            openFirstTimeQrLogin();
            return;
        }
        final String activeId = App.get().accounts().activeAccountId();
        final boolean canReturnToActive = !coldStart && App.get().api().loggedIn();

        // 顶部栏：品牌标识 +（应用内切号模式下的）返回按钮
        LinearLayout topBar = Ui.row(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        Ui.padding(topBar, 44, 24, 44, 12);
        topBar.addView(Ui.brandIcon(this, 34), Ui.lp(Ui.dp(this, 34), Ui.dp(this, 34)));
        topBar.addView(Ui.wordmark(this, 19), Ui.margin(-2, -2, Ui.dp(this, 11), 0, 0, 0));
        topBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));

        if (canReturnToActive) {
            backTopBtn = Ui.action(this, "返回", IconView.BACK, false);
            backTopBtn.setId(View.generateViewId());
            backTopBtn.setOnClickListener(v -> finish());
            topBar.addView(backTopBtn, Ui.lp(-2, Ui.dp(this, 42)));
        } else {
            backTopBtn = null;
        }
        root.addView(topBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        // 中央主舞台
        LinearLayout stage = Ui.column(this);
        stage.setGravity(Gravity.CENTER);
        stage.setClipChildren(false);
        stage.setClipToPadding(false);
        Ui.padding(stage, 36, 52, 36, 28);

        TextView title = Ui.bold(this, "谁在观看？", 30, Ui.TEXT);
        title.setGravity(Gravity.CENTER);
        stage.addView(title, Ui.lp(-2, -2));

        TextView sub = Ui.text(this, "选择已保存的抖音账号即可免密直接进入，推荐流与观看记录按账号独立", 13.5f, Ui.TEXT_3, false);
        sub.setGravity(Gravity.CENTER);
        stage.addView(sub, Ui.margin(-2, -2, 0, Ui.dp(this, 10), 0, Ui.dp(this, 34)));

        // 横向可滚动头像卡片组
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipChildren(false);
        hsv.setClipToPadding(false);
        hsv.setPadding(Ui.dp(this, 18), Ui.dp(this, 10), Ui.dp(this, 18), Ui.dp(this, 14));

        LinearLayout tileRow = Ui.row(this);
        tileRow.setGravity(Gravity.CENTER);
        tileRow.setClipChildren(false);
        tileRow.setClipToPadding(false);

        // 底部「移除账号」胶囊按钮（焦点在具体账号卡片时按 ↓ 可进入）
        removeBtn = buildRemovePill();
        removeBtn.setId(View.generateViewId());

        for (int i = 0; i < accounts.size(); i++) {
            final AccountVault.AccountRecord rec = accounts.get(i);
            boolean isCurrent = rec.id.equals(activeId);
            View tile = buildAccountTile(rec, isCurrent, canReturnToActive);
            tile.setId(View.generateViewId());
            tile.setNextFocusDownId(removeBtn.getId());
            if (backTopBtn != null) tile.setNextFocusUpId(backTopBtn.getId());
            accountTiles.add(tile);
            tileRow.addView(tile, Ui.margin(Ui.dp(this, 164), Ui.dp(this, 210),
                    i == 0 ? 0 : Ui.dp(this, 18), 0, 0, 0));
        }

        addTileView = buildAddAccountTile();
        addTileView.setId(View.generateViewId());
        if (backTopBtn != null) addTileView.setNextFocusUpId(backTopBtn.getId());
        addTileView.setNextFocusDownId(addTileView.getId());
        tileRow.addView(addTileView, Ui.margin(Ui.dp(this, 164), Ui.dp(this, 210),
                Ui.dp(this, 18), 0, 0, 0));

        // 串联左右焦点链，禁止在左右两端越界跑丢
        List<View> allTiles = new ArrayList<>(accountTiles);
        allTiles.add(addTileView);
        for (int i = 0; i < allTiles.size(); i++) {
            View cur = allTiles.get(i);
            cur.setNextFocusLeftId(allTiles.get(Math.max(0, i - 1)).getId());
            cur.setNextFocusRightId(allTiles.get(Math.min(allTiles.size() - 1, i + 1)).getId());
        }

        hsv.addView(tileRow, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        stage.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 底部管理栏（固定高度占位，显隐不抖动布局）
        FrameLayout manageHost = new FrameLayout(this);
        manageHost.setClipChildren(false);
        manageHost.addView(removeBtn, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 38), Gravity.CENTER));
        stage.addView(manageHost, Ui.margin(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44), 0, Ui.dp(this, 18), 0, 0));

        root.addView(stage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        Ui.enter(stage, 0, 12, 200);

        int defaultIdx = explicitFocusIndex >= 0 && explicitFocusIndex < accountTiles.size()
                ? explicitFocusIndex
                : Math.max(0, Math.min(accountTiles.size() - 1, App.get().accounts().preferredFocusIndex()));
        final View initialFocus = accountTiles.get(defaultIdx);
        if (backTopBtn != null) backTopBtn.setNextFocusDownId(initialFocus.getId());
        initialFocus.post(initialFocus::requestFocus);
    }

    private View buildAccountTile(final AccountVault.AccountRecord rec,
                                  final boolean isActiveId,
                                  final boolean inAppActive) {
        final Context c = this;
        final LinearLayout card = Ui.column(c);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (android.os.Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
        Ui.padding(card, 14, 22, 14, 16);

        final RoundFrame avatarFrame = RoundFrame.circle(c);
        int bgColor = AVATAR_PALETTE[Math.abs(rec.id.hashCode()) % AVATAR_PALETTE.length];
        avatarFrame.setBackgroundColor(bgColor);

        String display = rec.displayName();
        String firstChar = display.substring(0, display.offsetByCodePoints(0, 1));
        TextView initTv = Ui.bold(c, firstChar, 32, Color.WHITE);
        initTv.setGravity(Gravity.CENTER);
        avatarFrame.addView(initTv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ImageView avatarIv = new ImageView(c);
        avatarIv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatarFrame.addView(avatarIv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (rec.avatar != null && !rec.avatar.isEmpty()) {
            Images.load(rec.avatar, avatarIv, Ui.dp(c, 96), 0);
        }
        card.addView(avatarFrame, Ui.lp(Ui.dp(c, 88), Ui.dp(c, 88)));

        final TextView nameTv = Ui.text(c, display, 16.5f, Ui.TEXT, true);
        nameTv.setSingleLine(true);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        nameTv.setGravity(Gravity.CENTER);
        card.addView(nameTv, Ui.margin(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, Ui.dp(c, 16), 0, Ui.dp(c, 6)));

        final boolean valid = rec.hasValidSession();
        String statusStr;
        final int baseStatusColor;
        if (!valid) {
            statusStr = "登录已过期 · 点此重登";
            baseStatusColor = Ui.GOLD;
        } else if (isActiveId && inAppActive) {
            statusStr = "● 当前观看";
            baseStatusColor = Ui.ACCENT_TEXT;
        } else if (isActiveId) {
            statusStr = "上次观看 · 免密进入";
            baseStatusColor = Ui.ACCENT_TEXT;
        } else {
            statusStr = "免密直连";
            baseStatusColor = Ui.TEXT_3;
        }
        final TextView statusTv = Ui.text(c, statusStr, 11.5f, baseStatusColor, isActiveId || !valid);
        statusTv.setSingleLine(true);
        statusTv.setEllipsize(TextUtils.TruncateAt.END);
        statusTv.setGravity(Gravity.CENTER);
        card.addView(statusTv, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final Runnable paint = () -> {
            boolean f = card.hasFocus();
            card.animate().cancel();
            float scale = f ? 1.05f : 1f;
            card.animate().scaleX(scale).scaleY(scale).setDuration(140).setInterpolator(Ui.ease()).start();
            if (f) {
                card.setBackground(Ui.roundStroke(c, 0x1CF6F4EF, 22, Ui.FOCUS_RING, 2.2f));
                avatarFrame.setRing(true, Ui.FOCUS_RING, 2.5f);
                nameTv.setTextColor(Ui.ACCENT_TEXT);
                statusTv.setTextColor(valid ? Ui.ACCENT_TEXT : Ui.GOLD);
            } else {
                card.setBackground(Ui.roundStroke(c, Ui.SURFACE, 22,
                        isActiveId ? 0x55F6F4EF : Ui.SEPARATOR, 1f));
                avatarFrame.setRing(false, 0, 0f);
                nameTv.setTextColor(Ui.TEXT);
                statusTv.setTextColor(baseStatusColor);
            }
        };
        paint.run();
        card.setOnFocusChangeListener((v, has) -> {
            paint.run();
            if (has) {
                selectedForManage = rec;
                selectedTileView = card;
                updateRemoveButton();
                if (backTopBtn != null) backTopBtn.setNextFocusDownId(card.getId());
            }
        });
        card.setOnClickListener(v -> onPickAccount(rec));
        return card;
    }

    private View buildAddAccountTile() {
        final Context c = this;
        final LinearLayout card = Ui.column(c);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (android.os.Build.VERSION.SDK_INT >= 26) card.setDefaultFocusHighlightEnabled(false);
        Ui.padding(card, 14, 22, 14, 16);

        final FrameLayout circle = new FrameLayout(c);
        final IconView plus = new IconView(c, IconView.PLUS, 32);
        circle.addView(plus, new FrameLayout.LayoutParams(Ui.dp(c, 32), Ui.dp(c, 32), Gravity.CENTER));
        card.addView(circle, Ui.lp(Ui.dp(c, 88), Ui.dp(c, 88)));

        final TextView nameTv = Ui.text(c, "添加账号", 16.5f, Ui.TEXT, true);
        nameTv.setGravity(Gravity.CENTER);
        card.addView(nameTv, Ui.margin(-1, -2, 0, Ui.dp(c, 16), 0, Ui.dp(c, 6)));

        final TextView subTv = Ui.text(c, "手机抖音扫码", 11.5f, Ui.TEXT_3, false);
        subTv.setGravity(Gravity.CENTER);
        card.addView(subTv, Ui.lp(-1, -2));

        final Runnable paint = () -> {
            boolean f = card.hasFocus();
            card.animate().cancel();
            float scale = f ? 1.05f : 1f;
            card.animate().scaleX(scale).scaleY(scale).setDuration(140).setInterpolator(Ui.ease()).start();
            if (f) {
                card.setBackground(Ui.roundStroke(c, 0x1CF6F4EF, 22, Ui.FOCUS_RING, 2.2f));
                circle.setBackground(Ui.pill(c, Ui.FOCUS_FILL));
                plus.setColor(Ui.ON_FOCUS);
                nameTv.setTextColor(Ui.ACCENT_TEXT);
                subTv.setTextColor(Ui.TEXT_2);
            } else {
                card.setBackground(Ui.roundStroke(c, Ui.SURFACE, 22, Ui.SEPARATOR, 1f));
                circle.setBackground(Ui.roundStroke(c, Ui.FILL_2, 44, Ui.SEPARATOR, 1f));
                plus.setColor(Ui.TEXT_2);
                nameTv.setTextColor(Ui.TEXT);
                subTv.setTextColor(Ui.TEXT_3);
            }
        };
        paint.run();
        card.setOnFocusChangeListener((v, has) -> {
            paint.run();
            if (has) {
                selectedForManage = null;
                selectedTileView = null;
                updateRemoveButton();
                if (backTopBtn != null) backTopBtn.setNextFocusDownId(card.getId());
            }
        });
        card.setOnClickListener(v -> startAddAccountFlow());
        return card;
    }

    private TextView buildRemovePill() {
        final Context c = this;
        final TextView btn = Ui.action(c, "移除账号", IconView.TRASH, false);
        Ui.setSize(btn, 12.5f);
        Ui.padding(btn, 16, 0, 16, 0);
        btn.setOnFocusChangeListener((v, has) -> {
            if (has) {
                btn.setBackground(Ui.pill(c, 0xFFFF4D4F));
                btn.setTextColor(Color.WHITE);
                Ui.tintIcons(btn, Color.WHITE);
                btn.setTypeface(Typeface.defaultFromStyle(Typeface.BOLD));
            } else {
                btn.setBackground(Ui.pill(c, Ui.FILL_2));
                btn.setTextColor(Ui.TEXT_3);
                Ui.tintIcons(btn, Ui.TEXT_3);
                btn.setTypeface(Typeface.defaultFromStyle(Typeface.NORMAL));
            }
        });
        btn.getOnFocusChangeListener().onFocusChange(btn, false);
        btn.setOnClickListener(v -> confirmRemoveSelected());
        return btn;
    }

    private void updateRemoveButton() {
        if (removeBtn == null) return;
        if (selectedForManage == null) {
            if (!removeBtn.hasFocus()) {
                removeBtn.setVisibility(View.INVISIBLE);
                removeBtn.setFocusable(false);
            }
            return;
        }
        removeBtn.setVisibility(View.VISIBLE);
        removeBtn.setFocusable(true);
        removeBtn.setText("按 ↓ 可移除「" + selectedForManage.displayName() + "」");
        if (selectedTileView != null) {
            removeBtn.setNextFocusUpId(selectedTileView.getId());
        }
        removeBtn.setNextFocusLeftId(removeBtn.getId());
        removeBtn.setNextFocusRightId(removeBtn.getId());
        removeBtn.setNextFocusDownId(removeBtn.getId());
    }

    private void confirmRemoveSelected() {
        final AccountVault.AccountRecord target = selectedForManage;
        if (target == null) return;
        final int prevIndex = selectedTileView == null ? 0 : Math.max(0, accountTiles.indexOf(selectedTileView));
        TvDialog.confirm(this,
                "从此电视移除「" + target.displayName() + "」？",
                "移除后将清除该账号在本机保存的免密登录凭证与观看记录，下次使用需重新扫码。",
                "移除",
                () -> {
                    App.get().accounts().removeAccount(target.id);
                    if (App.get().accounts().count() == 0) {
                        App.resetColdStartAccountGate();
                        openFirstTimeQrLogin();
                    } else {
                        renderPicker(Math.max(0, prevIndex - 1));
                    }
                });
    }

    private void onPickAccount(AccountVault.AccountRecord rec) {
        if (rec == null) return;
        if (!rec.hasValidSession()) {
            startAddAccountFlow();
            return;
        }
        boolean alreadyActive = !coldStart
                && rec.id.equals(App.get().accounts().activeAccountId())
                && App.get().api().loggedIn();
        if (alreadyActive) {
            App.setGuestMode(false);
            App.markColdStartAccountPicked();
            setResult(RESULT_OK);
            finish();
            return;
        }
        if (App.get().accounts().activateAccount(rec.id)) {
            App.setGuestMode(false);
            App.markColdStartAccountPicked();
            enterMainApp();
        } else {
            // 会话凭证异常，引导重新扫码刷新该账号
            startAddAccountFlow();
        }
    }

    private void startAddAccountFlow() {
        App.get().accounts().beginAddAccount();
        Intent i = new Intent(this, LoginActivity.class)
                .putExtra(LoginActivity.EXTRA_ADD_ACCOUNT, true);
        startActivityForResult(i, REQ_ADD_ACCOUNT);
    }

    private void enterMainApp() {
        if (!coldStart && getCallingActivity() != null) {
            setResult(RESULT_OK);
            finish();
            return;
        }
        startActivity(new Intent(this, MainActivity.class)
                .putExtra(MainActivity.EXTRA_SKIP_ACCOUNT_PICKER, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
        finish();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ADD_ACCOUNT) {
            if (resultCode == RESULT_OK && App.get().api().loggedIn()) {
                App.markColdStartAccountPicked();
                enterMainApp();
            } else {
                App.get().accounts().cancelAddAccount();
                renderPicker(-1);
            }
        }
    }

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
                if (fire) handleBackAction();
                return true;
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private void handleBackAction() {
        if (removeBtn != null && removeBtn.hasFocus() && selectedTileView != null) {
            selectedTileView.requestFocus();
            return;
        }
        if (!coldStart && App.get().api().loggedIn()) {
            finish();
            return;
        }
        finishAffinity();
    }
}
