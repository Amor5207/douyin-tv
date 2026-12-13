package ink.pengfei.douyin.ui.widget;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import ink.pengfei.douyin.ui.IconView;
import ink.pengfei.douyin.ui.Ui;
import ink.pengfei.douyin.util.Store;

import java.util.List;

/** 应用内确认框与列表选择框。 */
public final class TvDialog {
    private TvDialog() {}

    public static Dialog confirm(Activity host, String title, String message,
                                 String action, Runnable accept) {
        Dialog d = new Dialog(host);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = Ui.column(host);
        Ui.padding(panel, 28, 24, 28, 24);
        panel.setBackground(Ui.roundStroke(host, Ui.SURFACE, 20, Ui.SEPARATOR, 1));
        panel.addView(Ui.text(host, title, 22, Ui.TEXT, true), Ui.lp(-1, -2));
        if (message != null && !message.isEmpty()) {
            TextView body = Ui.text(host, message, 15, Ui.TEXT_2, false);
            LinearLayout.LayoutParams lp = Ui.lp(-1, -2);
            lp.topMargin = Ui.dp(host, 14);
            panel.addView(body, lp);
        }
        LinearLayout actions = Ui.row(host);
        actions.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams ap = Ui.lp(-1, -2);
        ap.topMargin = Ui.dp(host, 24);
        panel.addView(actions, ap);
        TextView cancel = Ui.action(host, "取消", -1, false);
        cancel.setOnClickListener(v -> d.dismiss());
        actions.addView(cancel, Ui.lp(-2, Ui.dp(host, 46)));
        TextView ok = Ui.action(host, action, -1, false);
        ok.setOnClickListener(v -> { d.dismiss(); accept.run(); });
        LinearLayout.LayoutParams op = Ui.lp(-2, Ui.dp(host, 46));
        op.leftMargin = Ui.dp(host, 18);
        actions.addView(ok, op);
        d.setContentView(panel);
        Ui.popIn(panel);
        d.setCanceledOnTouchOutside(false);
        Ui.closeOnBack(d);
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(Ui.dp(host, 520),
                    host.getResources().getDisplayMetrics().widthPixels - Ui.dp(host, 40)), -2);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(.55f);
        }
        cancel.requestFocus();
        return d;
    }

    public interface Pick { void pick(int index); }

    public static Dialog choose(Activity host, String title, String hint, String[] options,
                                int selected, View returnFocus, Pick pick) {
        return options(host, title, hint, options, selected, Math.max(0, selected),
                returnFocus, pick, null);
    }

    /**
     * 一级/二级菜单弹窗：
     * 传 "名称\t当前值" 且 selected=-1 表示一级菜单，点击行后再开二级选择窗；
     * 传普通选项且 selected>=0 表示二级单选列表，当前值打勾高亮。
     */
    public static Dialog options(Activity host, String title, String hint, String[] options,
                                 int selected, int focusIndex, View returnFocus,
                                 Pick pick, Runnable onDismissCancel) {
        Dialog d = new Dialog(host);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = Ui.column(host);
        Ui.padding(panel, 24, 22, 24, 18);
        panel.setBackground(Ui.roundStroke(host, Ui.SURFACE, 20, Ui.SEPARATOR, 1));
        panel.addView(Ui.text(host, title, 21, Ui.TEXT, true), Ui.lp(-1, -2));
        if (hint != null && !hint.isEmpty()) {
            TextView h = Ui.text(host, hint, 13, Ui.TEXT_3, false);
            LinearLayout.LayoutParams hl = Ui.lp(-1, -2);
            hl.topMargin = Ui.dp(host, 6);
            panel.addView(h, hl);
        }
        ScrollView scroll = new FocusScrollView(host);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = Ui.column(host);
        Ui.padding(list, 0, 14, 0, 2);
        scroll.addView(list);
        final boolean[] selectedOption = {false};
        View focus = null;
        int wantFocus = Math.max(0, Math.min(options.length - 1, focusIndex));
        for (int n = 0; n < options.length; n++) {
            final int idx = n;
            final boolean on = n == selected;
            LinearLayout row = Ui.row(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setFocusable(true);
            if (android.os.Build.VERSION.SDK_INT >= 26) row.setDefaultFocusHighlightEnabled(false);
            Ui.padding(row, 18, 0, 14, 0);
            String[] parts = options[n].split("\t", 2);
            TextView label = Ui.text(host, parts[0], 17, Ui.TEXT, on);
            row.addView(label, Ui.lp(0, -2, 1));
            final TextView value = parts.length > 1 ? Ui.text(host, parts[1], 15, Ui.TEXT_3, false) : null;
            if (value != null) {
                LinearLayout.LayoutParams vl = Ui.lp(-2, -2);
                vl.rightMargin = Ui.dp(host, 6);
                row.addView(value, vl);
            }
            final boolean isParent = value != null;
            IconView check = new IconView(host, isParent ? IconView.CHEVRON_RIGHT : IconView.CHECK, isParent ? 15 : 18);
            check.setVisibility(isParent || on ? View.VISIBLE : View.INVISIBLE);
            row.addView(check, Ui.lp(Ui.dp(host, isParent ? 15 : 18), Ui.dp(host, isParent ? 15 : 18)));
            Runnable paint = () -> {
                boolean f = row.hasFocus();
                row.setBackground(f ? Ui.round(host, Ui.FOCUS_FILL, 12) : null);
                int fg = f ? Ui.ON_FOCUS : on ? Ui.ACCENT_TEXT : Ui.TEXT;
                label.setTextColor(fg);
                label.setTypeface(android.graphics.Typeface.defaultFromStyle(
                        f || on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL));
                check.setColor(f ? Ui.ON_FOCUS : isParent ? Ui.TEXT_4 : fg);
                if (value != null) value.setTextColor(f ? Ui.ON_FOCUS : Ui.TEXT_3);
            };
            paint.run();
            row.setOnFocusChangeListener((v, f) -> paint.run());
            row.setOnClickListener(v -> {
                selectedOption[0] = true;
                d.dismiss();
                pick.pick(idx);
            });
            LinearLayout.LayoutParams lp = Ui.lp(-1, Ui.dp(host, 50));
            lp.bottomMargin = Ui.dp(host, 4);
            list.addView(row, lp);
            if (n == wantFocus) focus = row;
        }
        int maxH = host.getResources().getDisplayMetrics().heightPixels - Ui.dp(host, 180);
        panel.addView(scroll, Ui.lp(-1, Math.min(maxH, Ui.dp(host, 16 + options.length * 54))));
        TextView keyHint = Ui.text(host, "上下选择 · 确认键执行 · 返回键关闭", 12, Ui.TEXT_4, false);
        keyHint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams khp = Ui.lp(-1, -2);
        khp.topMargin = Ui.dp(host, 10);
        panel.addView(keyHint, khp);
        d.setContentView(panel);
        Ui.popIn(panel);
        d.setCanceledOnTouchOutside(true);
        Ui.closeOnBack(d);
        d.setOnDismissListener(x -> {
            if (!selectedOption[0]) {
                if (returnFocus != null) returnFocus.post(returnFocus::requestFocus);
                if (onDismissCancel != null) onDismissCancel.run();
            }
        });
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(Ui.dp(host, 440),
                    host.getResources().getDisplayMetrics().widthPixels - Ui.dp(host, 48)), -2);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(.55f);
        }
        if (focus != null) focus.requestFocus();
        return d;
    }

    public interface RoomPick {
        void onPick(String rawRoomOrUrl);
    }

    /** 深色大屏风格的指定直播间弹窗：支持粘贴房间号/链接，也可快速点选最近去过的直播间。 */
    public static Dialog liveRoomInput(Activity host, List<Store.LiveShortcut> recents, RoomPick pick) {
        final Dialog d = new Dialog(host);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = Ui.column(host);
        Ui.padding(panel, 26, 22, 26, 22);
        panel.setBackground(Ui.roundStroke(host, Ui.SURFACE, 18, Ui.SEPARATOR, 1));
        panel.addView(Ui.text(host, "进入指定直播间", 20, Ui.TEXT, true), Ui.lp(-1, -2));

        TextView hint = Ui.text(host, "输入抖音直播间号或 live.douyin.com 链接，也可在手机遥控伴侣直接投送。",
                13.5f, Ui.TEXT_3, false);
        LinearLayout.LayoutParams hp = Ui.lp(-1, -2);
        hp.topMargin = Ui.dp(host, 6);
        panel.addView(hint, hp);

        final EditText input = new EditText(host);
        input.setHint("直播间号或 live.douyin.com/xxxx");
        input.setHintTextColor(Ui.TEXT_3);
        input.setTextColor(Ui.TEXT);
        input.setTextSize(15);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        Ui.padding(input, 16, 12, 16, 12);
        input.setBackground(Ui.roundStroke(host, Ui.BG, 12, Ui.SEPARATOR, 1));
        input.setOnFocusChangeListener((v, has) -> input.setBackground(
                Ui.roundStroke(host, Ui.BG, 12, has ? Ui.FOCUS_RING : Ui.SEPARATOR, has ? 2 : 1)));
        LinearLayout.LayoutParams inpLp = Ui.lp(-1, -2);
        inpLp.topMargin = Ui.dp(host, 14);
        panel.addView(input, inpLp);

        input.setOnEditorActionListener((v, actionId, ev) -> {
            String val = input.getText().toString().trim();
            if (!val.isEmpty()) {
                d.dismiss();
                pick.onPick(val);
                return true;
            }
            return false;
        });

        if (recents != null && !recents.isEmpty()) {
            TextView recLabel = Ui.text(host, "最近直播间", 12.5f, Ui.TEXT_3, false);
            LinearLayout.LayoutParams rp = Ui.lp(-1, -2);
            rp.topMargin = Ui.dp(host, 14);
            panel.addView(recLabel, rp);

            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(host);
            hsv.setFocusable(false);
            hsv.setHorizontalScrollBarEnabled(false);
            LinearLayout chips = Ui.row(host);
            int limit = Math.min(recents.size(), 6);
            for (int i = 0; i < limit; i++) {
                final Store.LiveShortcut sc = recents.get(i);
                final TextView chip = Ui.text(host, sc.label, 13, Ui.TEXT_2, false);
                chip.setSingleLine(true);
                chip.setFocusable(true);
                chip.setClickable(true);
                if (android.os.Build.VERSION.SDK_INT >= 26) chip.setDefaultFocusHighlightEnabled(false);
                Ui.padding(chip, 14, 7, 14, 7);
                chip.setBackground(Ui.pill(host, Ui.BG));
                chip.setOnFocusChangeListener((v, has) -> {
                    chip.setBackground(Ui.pill(host, has ? Ui.FOCUS_FILL : Ui.BG));
                    chip.setTextColor(has ? Ui.ON_FOCUS : Ui.TEXT_2);
                });
                chip.setOnClickListener(v -> {
                    d.dismiss();
                    pick.onPick(sc.webRid);
                });
                chips.addView(chip, Ui.margin(-2, -2, 0, 0, Ui.dp(host, 8), 0));
            }
            hsv.addView(chips);
            LinearLayout.LayoutParams hp2 = Ui.lp(-1, -2);
            hp2.topMargin = Ui.dp(host, 8);
            panel.addView(hsv, hp2);
        }

        LinearLayout actions = Ui.row(host);
        actions.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams ap = Ui.lp(-1, -2);
        ap.topMargin = Ui.dp(host, 18);
        panel.addView(actions, ap);

        TextView cancel = Ui.action(host, "取消", -1, false);
        cancel.setOnClickListener(v -> d.dismiss());
        actions.addView(cancel, Ui.lp(-2, Ui.dp(host, 44)));

        TextView enter = Ui.action(host, "进入直播间", IconView.LIVE, true);
        enter.setOnClickListener(v -> {
            String val = input.getText().toString().trim();
            if (val.isEmpty()) {
                android.widget.Toast.makeText(host, "请输入直播间号或链接", android.widget.Toast.LENGTH_SHORT).show();
                input.requestFocus();
                return;
            }
            d.dismiss();
            pick.onPick(val);
        });
        LinearLayout.LayoutParams ep = Ui.lp(-2, Ui.dp(host, 44));
        ep.leftMargin = Ui.dp(host, 14);
        actions.addView(enter, ep);

        d.setContentView(panel);
        Ui.popIn(panel);
        d.setCanceledOnTouchOutside(true);
        Ui.closeOnBack(d);
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(Ui.dp(host, 520),
                    host.getResources().getDisplayMetrics().widthPixels - Ui.dp(host, 48)), -2);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(.55f);
        }
        input.requestFocus();
        return d;
    }
}
