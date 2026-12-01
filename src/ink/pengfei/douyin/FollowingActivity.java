package ink.pengfei.douyin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import ink.pengfei.douyin.model.Friend;
import ink.pengfei.douyin.model.LiveRoom;
import ink.pengfei.douyin.net.DouyinApi;
import ink.pengfei.douyin.ui.IconView;
import ink.pengfei.douyin.ui.Ui;
import ink.pengfei.douyin.util.Async;
import ink.pengfei.douyin.util.Images;
import ink.pengfei.douyin.util.Theme;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class FollowingActivity extends Activity {
    private static final String SHOW_LIVE = "showLive";
    private static final Pattern LIVE_LINK =
            Pattern.compile("https?://live\\.douyin\\.com/([0-9]{1,22})(?=$|[/?#\\s])", Pattern.CASE_INSENSITIVE);
    private final Page<Friend> authors = new Page<>();
    private final Page<LiveRoom> lives = new Page<>();
    private final List<Row> rows = new ArrayList<>();
    private final Map<String, LiveRoom> liveByAuthor = new LinkedHashMap<>();
    private boolean liveMode;
    private int session;
    private TextView authorsTab;
    private TextView liveTab;
    private EditText search;
    private ListView list;
    private TextView status;
    private TextView more;
    private RowsAdapter adapter;

    public static void open(Context context, boolean showLive) {
        context.startActivity(new Intent(context, FollowingActivity.class).putExtra(SHOW_LIVE, showLive));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        session = App.get().api().loginSessionVersion();
        if (session == 0) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        Theme.applyWindow(this);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        build();
        showMode(state == null ? getIntent().getBooleanExtra(SHOW_LIVE, false) : state.getBoolean(SHOW_LIVE));
        loadLives();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean(SHOW_LIVE, liveMode);
        super.onSaveInstanceState(state);
    }

    private void build() {
        LinearLayout root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        Ui.padding(root, 14, 12, 14, 10);

        LinearLayout header = Ui.row(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = Ui.action(this, "返回", IconView.BACK, false);
        back.setOnClickListener(v -> finish());
        header.addView(back, Ui.lp(-2, -2));
        TextView heading = Ui.bold(this, "我的关注", 20, Ui.TEXT);
        heading.setGravity(Gravity.CENTER);
        header.addView(heading, Ui.lp(0, -2, 1f));
        TextView refresh = Ui.action(this, "刷新", IconView.REFRESH, false);
        refresh.setOnClickListener(v -> refresh());
        header.addView(refresh, Ui.lp(-2, -2));
        root.addView(header, Ui.lp(-1, -2));

        LinearLayout tabs = Ui.row(this);
        authorsTab = Ui.action(this, "关注博主", -1, false);
        Ui.padding(authorsTab, 8, 0, 8, 0);
        authorsTab.setOnClickListener(v -> showMode(false));
        authorsTab.setOnFocusChangeListener((v, focused) -> Ui.buttonState(authorsTab, focused, !liveMode));
        tabs.addView(authorsTab, Ui.lp(0, -2, 1f));
        liveTab = Ui.action(this, "开播中", -1, false);
        Ui.padding(liveTab, 8, 0, 8, 0);
        liveTab.setOnClickListener(v -> showMode(true));
        liveTab.setOnFocusChangeListener((v, focused) -> Ui.buttonState(liveTab, focused, liveMode));
        tabs.addView(liveTab, Ui.lp(0, -2, 1f));
        TextView direct = Ui.action(this, "指定直播间", -1, false);
        Ui.padding(direct, 8, 0, 8, 0);
        direct.setOnClickListener(v -> openRoomDialog());
        tabs.addView(direct, Ui.lp(-2, -2));
        root.addView(tabs, Ui.margin(-1, -2, 0, Ui.dp(this, 8), 0, 0));

        search = new EditText(this);
        search.setSingleLine(true);
        search.setTextSize(16);
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.TEXT_3);
        search.setBackground(Ui.roundStroke(this, Ui.SURFACE, 10, Ui.SEPARATOR, 1));
        Ui.padding(search, 12, 0, 12, 0);
        root.addView(search, Ui.margin(-1, Ui.dp(this, 46), 0, Ui.dp(this, 8), 0, 0));
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { render(); }
            @Override public void afterTextChanged(Editable text) {}
        });

        list = new ListView(this);
        adapter = new RowsAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> rows.get(position).open.run());
        root.addView(list, Ui.lp(-1, 0, 1f));
        status = Ui.text(this, "", 13, Ui.TEXT_3, false);
        status.setGravity(Gravity.CENTER);
        root.addView(status, Ui.margin(-1, -2, 0, Ui.dp(this, 4), 0, Ui.dp(this, 4)));
        more = Ui.action(this, "加载更多", IconView.NEXT, false);
        more.setOnClickListener(v -> { if (liveMode) loadLives(); else loadAuthors(); });
        root.addView(more, Ui.lp(-1, -2));
        setContentView(root);
        back.requestFocus();
    }

    private void showMode(boolean live) {
        liveMode = live;
        authorsTab.setSelected(!live);
        liveTab.setSelected(live);
        Ui.buttonState(authorsTab, authorsTab.hasFocus(), !live);
        Ui.buttonState(liveTab, liveTab.hasFocus(), live);
        search.setHint(live ? "筛选主播或直播标题" : "筛选已加载的博主或抖音号");
        render();
        list.setSelection(0);
        if (live && !lives.loaded && lives.error.isEmpty()) loadLives();
        if (!live && !authors.loaded && authors.error.isEmpty()) loadAuthors();
    }

    private void refresh() {
        if (!liveMode && !authors.loading) {
            authors.reset();
            loadAuthors();
        }
        if (!lives.loading) {
            lives.reset();
            liveByAuthor.clear();
            loadLives();
        }
    }

    private void loadAuthors() {
        if (authors.loading || !authors.hasMore) return;
        authors.loading = true;
        render();
        long cursor = authors.cursor;
        Async.run(() -> App.get().api().followingPage(cursor), (page, error) -> {
            if (!acceptResult()) return;
            authors.loading = false;
            if (page == null) {
                authors.error = "关注博主加载失败";
            } else {
                authors.loaded = true;
                authors.error = "";
                for (Friend author : page.authors) authors.items.put(author.secUid, author);
                authors.cursor = page.nextCursor;
                authors.hasMore = page.hasMore;
            }
            render();
        });
    }

    private void loadLives() {
        if (lives.loading || !lives.hasMore) return;
        lives.loading = true;
        render();
        int cursor = (int) lives.cursor;
        Async.run(() -> App.get().api().followingLivePage(cursor), (page, error) -> {
            if (!acceptResult()) return;
            lives.loading = false;
            if (page == null) {
                lives.error = error instanceof DouyinApi.FollowingLiveException
                        ? error.getMessage() : "关注直播加载失败，请检查网络后重试";
            } else {
                lives.loaded = true;
                lives.error = "";
                int before = lives.items.size();
                for (LiveRoom room : page.rooms) {
                    lives.items.put(room.id.isEmpty() ? "web:" + room.webRid : room.id, room);
                    if (!room.ownerSecUid.isEmpty()) liveByAuthor.put(room.ownerSecUid, room);
                    if (!room.ownerId.isEmpty()) liveByAuthor.put(room.ownerId, room);
                }
                lives.cursor = page.nextOffset;
                lives.hasMore = page.hasMore && (cursor == 0 || lives.items.size() > before);
                if (page.rooms.isEmpty() && page.hadUnrecognizedRooms && lives.items.isEmpty()) {
                    lives.error = "已收到关注直播列表，但暂无可识别的直播间";
                    lives.hasMore = true;
                    lives.cursor = 0;
                }
            }
            render();
        });
    }

    private boolean acceptResult() {
        if (isFinishing() || isDestroyed()) return false;
        if (App.get().api().loginSessionVersion() == session) return true;
        finish();
        return false;
    }

    private void render() {
        String term = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        if (term.startsWith("@")) term = term.substring(1);
        rows.clear();
        if (liveMode) {
            for (LiveRoom room : lives.items.values()) {
                String title = room.nick.isEmpty() ? "直播间" : room.nick;
                if (matches(term, title, room.title, room.webRid)) {
                    rows.add(new Row(title, room.title.isEmpty() ? "正在直播" : room.title,
                            room.avatar.isEmpty() ? room.cover : room.avatar,
                            () -> LiveRoomActivity.open(this, room)));
                }
            }
        } else {
            for (Friend author : authors.items.values()) {
                String name = author.name.isEmpty() ? "抖音作者" : author.name;
                if (!matches(term, name, author.uniqueId)) continue;
                LiveRoom live = liveByAuthor.get(author.secUid);
                if (live == null) live = liveByAuthor.get(author.id);
                final LiveRoom selectedLive = live;
                String subtitle = author.uniqueId.isEmpty() ? "" : "抖音号 " + author.uniqueId;
                if (live != null) subtitle = subtitle.isEmpty() ? "正在直播" : subtitle + " · 正在直播";
                rows.add(new Row(name, subtitle, author.avatar,
                        () -> ProfileActivity.open(this, author.secUid, name, selectedLive)));
            }
        }
        adapter.notifyDataSetChanged();

        Page<?> page = liveMode ? lives : authors;
        String summary = "已加载 " + page.items.size() + (liveMode ? " 个直播间" : " 位博主");
        if (page.loading) summary = "正在加载…";
        else if (!page.error.isEmpty()) summary = page.error;
        else if (rows.isEmpty() && !term.isEmpty()) summary = "已加载的列表中没有匹配结果";
        else if (rows.isEmpty() && !page.hasMore) summary = liveMode ? "关注的博主暂未开播" : "暂无关注的博主";
        status.setText(summary);
        more.setText(page.error.isEmpty() ? "加载更多" : "重试");
        more.setVisibility(page.hasMore && !page.loading ? View.VISIBLE : View.GONE);
    }

    private void openRoomDialog() {
        FrameLayout content = new FrameLayout(this);
        EditText input = new EditText(this);
        input.setSingleLine();
        input.setHint("房间号或 live.douyin.com 链接");
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1, -2);
        params.setMargins(Ui.dp(this, 20), 0, Ui.dp(this, 20), 0);
        content.addView(input, params);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("指定直播间")
                .setView(content)
                .setNegativeButton("取消", null)
                .setPositiveButton("进入直播", null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = input.getText().toString().trim();
            Matcher link = LIVE_LINK.matcher(value);
            String room = value.matches("[0-9]{1,22}") ? value : (link.find() ? link.group(1) : "");
            if (room.isEmpty()) {
                input.setError("请输入数字房间号或直播网页链接");
                return;
            }
            dialog.dismiss();
            LiveRoomActivity.open(this, room);
        }));
        dialog.show();
    }

    private static boolean matches(String term, String... fields) {
        for (String field : fields) {
            if (field.toLowerCase(Locale.ROOT).contains(term)) return true;
        }
        return false;
    }

    private static final class Page<T> {
        final Map<String, T> items = new LinkedHashMap<>();
        long cursor;
        boolean loaded;
        boolean loading;
        boolean hasMore = true;
        String error = "";

        void reset() {
            items.clear();
            cursor = 0;
            loaded = false;
            hasMore = true;
            error = "";
        }
    }

    private static final class Row {
        final String title, subtitle, image;
        final Runnable open;

        Row(String title, String subtitle, String image, Runnable open) {
            this.title = title;
            this.subtitle = subtitle;
            this.image = image;
            this.open = open;
        }
    }

    private final class RowsAdapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Row getItem(int position) { return rows.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public View getView(int position, View convertView, ViewGroup parent) {
            RowView view = convertView == null ? new RowView() : (RowView) convertView;
            Row row = getItem(position);
            view.title.setText(row.title);
            view.subtitle.setText(row.subtitle);
            view.subtitle.setVisibility(row.subtitle.isEmpty() ? View.GONE : View.VISIBLE);
            view.image.setTag(null);
            view.image.animate().cancel();
            view.image.setAlpha(1f);
            view.image.setImageDrawable(null);
            Images.load(row.image, view.image, Ui.dp(FollowingActivity.this, 48), 0);
            return view;
        }
    }

    private final class RowView extends LinearLayout {
        final ImageView image;
        final TextView title;
        final TextView subtitle;

        RowView() {
            super(FollowingActivity.this);
            setGravity(Gravity.CENTER_VERTICAL);
            Ui.padding(this, 10, 8, 10, 8);
            image = new ImageView(getContext());
            image.setBackground(Ui.round(getContext(), Ui.SURFACE_2, 8));
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            addView(image, Ui.lp(Ui.dp(this, 48), Ui.dp(this, 48)));
            LinearLayout text = Ui.column(getContext());
            title = Ui.ellipsis(getContext(), "", 16, Ui.TEXT, 1);
            subtitle = Ui.ellipsis(getContext(), "", 13, Ui.TEXT_3, 1);
            text.addView(title);
            text.addView(subtitle);
            addView(text, Ui.margin(-1, -2, Ui.dp(this, 12), 0, 0, 0));
        }
    }
}
