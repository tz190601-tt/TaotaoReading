package com.taotao.wanxiang.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.taotao.wanxiang.R;
import com.taotao.wanxiang.data.Book;
import com.taotao.wanxiang.data.BookDao;
import com.taotao.wanxiang.data.SourceDao;
import com.taotao.wanxiang.data.VideoDao;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.video.VideoPlayerActivity;
import com.taotao.wanxiang.video.VideoPosterView;
import com.taotao.wanxiang.video.WatchEntry;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class RecordsActivity extends Activity {

    public static final String EXTRA_KIND = "kind";
    public static final int KIND_READ = 0;
    public static final int KIND_WATCH = 1;

    private int kind = KIND_READ;
    private ListView listView;
    private LinearLayout emptyView;
    private RecordAdapter adapter;
    private final List<Book> readItems = new ArrayList<>();
    private final List<WatchEntry> watchItems = new ArrayList<>();
    private final Set<String> comicSourceUrls = new HashSet<>();
    private LinearLayout header;
    private TextView clearAllBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        setTheme(Design.dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        super.onCreate(savedInstanceState);
        kind = getIntent().getIntExtra(EXTRA_KIND, KIND_READ);
        buildUi();
        setupEdgeToEdge();
        reload();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    private void setupEdgeToEdge() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
            w.getDecorView();
            if (w.getInsetsController() != null) {
                int light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                w.getInsetsController().setSystemBarsAppearance(
                        Design.dark ? 0 : light, light);
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            if (!Design.dark) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            w.getDecorView().setSystemUiVisibility(flags);
        }
        w.setStatusBarColor(android.graphics.Color.TRANSPARENT);
        w.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackground(Widgets.fogBackground(this, kind == KIND_WATCH ? "播放记录" : "阅读记录"));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int padH = Dimen.dp(this, Design.SPACE_PAGE);
        header.setPadding(padH, Dimen.dp(this, Design.HEADER_TOP), padH,
                Dimen.dp(this, Design.HEADER_BOTTOM));
        ImageView back = new ImageView(this);
        back.setImageDrawable(Icons.of(this, Icons.BACK, Design.textPrimary, 24));
        back.setContentDescription("返回");
        int backSize = Dimen.dp(this, 40);
        back.setLayoutParams(new LinearLayout.LayoutParams(backSize, backSize));
        back.setPadding(Dimen.dp(this, 8), Dimen.dp(this, 8), Dimen.dp(this, 8), Dimen.dp(this, 8));
        back.setBackground(Widgets.glassPillBg(this));
        back.setClickable(true);
        back.setFocusable(true);
        back.setOnClickListener(v -> finish());
        header.addView(back);
        TextView title = Widgets.text(this, kind == KIND_WATCH ? "播放记录" : "阅读记录",
                Design.TEXT_HEADING, Design.textPrimary, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        header.addView(title, titleLp);
        View headerSpacer = new View(this);
        header.addView(headerSpacer, new LinearLayout.LayoutParams(0, 1, 1f));
        clearAllBtn = Widgets.ghostButton(this, "清空");
        clearAllBtn.setVisibility(kind == KIND_WATCH ? View.VISIBLE : View.GONE);
        clearAllBtn.setOnClickListener(v -> GlassDialog.confirmDanger(this, "清空播放记录",
                "确定要清空全部播放记录吗？收藏不受影响。", "清空", () -> {
                    App.io().execute(() -> {
                        new VideoDao(this).clearHistory();
                        App.onMain(() -> {
                            Widgets.toast(this, "已清空播放记录");
                            reload();
                        });
                    });
                }));
        header.addView(clearAllBtn);
        content.addView(header);

        FrameLayout body = new FrameLayout(this);
        content.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        listView = new ListView(this);
        listView.setDivider(new android.graphics.drawable.ColorDrawable(
                android.graphics.Color.TRANSPARENT));
        listView.setDividerHeight(Dimen.dp(this, Design.SPACE_ITEM));
        listView.setPadding(padH, Dimen.dp(this, Design.SPACE_SM), padH,
                Dimen.dp(this, Design.SPACE_SECTION));
        listView.setClipToPadding(false);
        listView.setSelector(android.R.color.transparent);
        adapter = new RecordAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> openRecord(position));
        listView.setOnItemLongClickListener((parent, view, position, id) -> {
            if (kind == KIND_WATCH) {
                confirmDeleteWatch(position);
                return true;
            }
            return false;
        });
        body.addView(listView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        emptyView = Widgets.emptyState(this,
                kind == KIND_WATCH ? Icons.TAB_VIDEO : Icons.BOOK_OPEN,
                kind == KIND_WATCH ? "还没有播放记录" : "还没有阅读记录", null);
        emptyView.setVisibility(View.GONE);
        body.addView(emptyView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.statusBars()).top;
                bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            header.setPadding(padH, top + Dimen.dp(this, Design.HEADER_TOP), padH,
                    Dimen.dp(this, Design.HEADER_BOTTOM));
            listView.setPadding(padH, Dimen.dp(this, Design.SPACE_SM), padH,
                    bottom + Dimen.dp(this, Design.SPACE_SECTION));
            return insets;
        });
        root.requestApplyInsets();
    }

    private void reload() {
        App.io().execute(() -> {
            if (kind == KIND_WATCH) {
                List<WatchEntry> list = new VideoDao(this).listHistory(200);
                App.onMain(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    watchItems.clear();
                    watchItems.addAll(list);
                    adapter.notifyDataSetChanged();
                    if (clearAllBtn != null) {
                        clearAllBtn.setVisibility(list.isEmpty() ? View.GONE : View.VISIBLE);
                    }
                    emptyView.setVisibility(list.isEmpty() ? View.VISIBLE : View.GONE);
                    listView.setVisibility(list.isEmpty() ? View.GONE : View.VISIBLE);
                });
                return;
            }
            List<Book> all = new BookDao(this).listAll();
            List<Book> records = RecordsLogic.readRecords(all);
            Set<String> comics = new HashSet<>();
            try {
                SourceDao sdao = new SourceDao(this);
                Set<String> seen = new HashSet<>();
                for (Book b : records) {
                    if (b.type != 1 || b.sourceUrl == null || !seen.add(b.sourceUrl)) continue;
                    try {
                        SourceDao.SourceRow row = sdao.getByUrl(b.sourceUrl);
                        if (row != null && row.rawJson != null
                                && BookSource.isComicCached(row.url, row.rawJson)) {
                            comics.add(b.sourceUrl);
                        }
                    } catch (Exception ignored) {

                    }
                }
            } catch (Exception ignored) {

            }
            App.onMain(() -> {
                if (isFinishing() || isDestroyed()) return;
                comicSourceUrls.clear();
                comicSourceUrls.addAll(comics);
                readItems.clear();
                readItems.addAll(records);
                adapter.notifyDataSetChanged();
                emptyView.setVisibility(records.isEmpty() ? View.VISIBLE : View.GONE);
                listView.setVisibility(records.isEmpty() ? View.GONE : View.VISIBLE);
            });
        });
    }

    private boolean isComic(Book b) {
        return b != null && b.type == 1 && b.sourceUrl != null
                && comicSourceUrls.contains(b.sourceUrl);
    }

    private void openRecord(int position) {
        if (kind == KIND_WATCH) {
            if (position < 0 || position >= watchItems.size()) return;
            WatchEntry entry = watchItems.get(position);
            Intent intent = new Intent(this, VideoPlayerActivity.class);
            intent.putExtra(VideoPlayerActivity.EXTRA_SITE_KEY, entry.siteKey);
            intent.putExtra(VideoPlayerActivity.EXTRA_VOD_ID, entry.vodId);
            intent.putExtra(VideoPlayerActivity.EXTRA_LINE_INDEX, -1);
            intent.putExtra(VideoPlayerActivity.EXTRA_EPISODE_INDEX, -1);
            startActivity(intent);
            return;
        }
        if (position < 0 || position >= readItems.size()) return;
        ReaderRouter.open(this, readItems.get(position));
    }

    private void confirmDeleteWatch(int position) {
        if (position < 0 || position >= watchItems.size()) return;
        WatchEntry entry = watchItems.get(position);
        GlassDialog.confirmDanger(this, "删除记录",
                "删除《" + entry.name + "》的播放记录？", "删除", () -> {
                    App.io().execute(() -> {
                        new VideoDao(this).deleteHistory(entry.siteKey, entry.vodId);
                        App.onMain(() -> {
                            Widgets.toast(this, "已删除");
                            reload();
                        });
                    });
                });
    }

    private class RecordAdapter extends BaseAdapter {

        @Override
        public int getCount() {
            return kind == KIND_WATCH ? watchItems.size() : readItems.size();
        }

        @Override
        public Object getItem(int position) {
            return kind == KIND_WATCH ? watchItems.get(position) : readItems.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            CoverView cover;
            VideoPosterView poster;
            TextView name, sub;
            FrameLayout bar;
            View barFill;
            if (convertView == null) {
                row = new LinearLayout(RecordsActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Widgets.cardBg(RecordsActivity.this, Design.surface));
                int pad = Dimen.dp(RecordsActivity.this, Design.SPACE_ITEM);
                row.setPadding(pad, pad, pad, pad);
                FrameLayout thumbBox = new FrameLayout(RecordsActivity.this);
                cover = new CoverView(RecordsActivity.this);
                cover.setTag("cover");
                thumbBox.addView(cover, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
                poster = new VideoPosterView(RecordsActivity.this);
                poster.setTag("poster");
                thumbBox.addView(poster, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
                row.addView(thumbBox, new LinearLayout.LayoutParams(
                        Dimen.dp(RecordsActivity.this, 48), Dimen.dp(RecordsActivity.this, 64)));
                LinearLayout texts = new LinearLayout(RecordsActivity.this);
                texts.setOrientation(LinearLayout.VERTICAL);
                name = Widgets.text(RecordsActivity.this, "", Design.TEXT_BODY,
                        Design.textPrimary, true);
                name.setSingleLine(true);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                name.setTag("name");
                texts.addView(name);
                sub = Widgets.text(RecordsActivity.this, "", Design.TEXT_CAPTION,
                        Design.textTertiary, false);
                sub.setSingleLine(true);
                sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                sub.setTag("sub");
                LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                subLp.topMargin = Dimen.dp(RecordsActivity.this, Design.SPACE_XS);
                texts.addView(sub, subLp);
                bar = new FrameLayout(RecordsActivity.this);
                bar.setTag("bar");
                bar.setBackground(Widgets.roundedBg(Design.surfaceAlt, 100, RecordsActivity.this));
                barFill = new View(RecordsActivity.this);
                barFill.setTag("barFill");
                barFill.setBackground(Widgets.roundedBg(Design.accent, 100, RecordsActivity.this));
                bar.addView(barFill, new FrameLayout.LayoutParams(0,
                        FrameLayout.LayoutParams.MATCH_PARENT));
                LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, Dimen.dp(RecordsActivity.this, 4));
                barLp.topMargin = Dimen.dp(RecordsActivity.this, Design.SPACE_SM);
                texts.addView(bar, barLp);
                LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                textsLp.leftMargin = Dimen.dp(RecordsActivity.this, Design.SPACE_ITEM);
                row.addView(texts, textsLp);
            } else {
                row = (LinearLayout) convertView;
                cover = (CoverView) row.findViewWithTag("cover");
                poster = (VideoPosterView) row.findViewWithTag("poster");
                name = (TextView) row.findViewWithTag("name");
                sub = (TextView) row.findViewWithTag("sub");
                bar = (FrameLayout) row.findViewWithTag("bar");
                barFill = row.findViewWithTag("barFill");
            }
            long now = System.currentTimeMillis();
            if (kind == KIND_WATCH) {
                WatchEntry entry = watchItems.get(position);
                cover.setVisibility(View.GONE);
                poster.setVisibility(View.VISIBLE);
                poster.setPoster(entry.pic, entry.name);
                name.setText(entry.name);
                sub.setText(RecordsLogic.watchStatusLine(entry.episodeName,
                        entry.progressPercent(), entry.updateTime, now));
                setBar(bar, barFill, entry.progressPercent());
            } else {
                Book b = readItems.get(position);
                poster.setVisibility(View.GONE);
                cover.setVisibility(View.VISIBLE);
                cover.setBook(b);
                name.setText(b.name == null ? "" : b.name);
                sub.setText(RecordsLogic.readStatusLine(isComic(b), b.lastChapterIndex,
                        b.totalChapters, b.lastReadTime, now));
                int pct = b.totalChapters > 0
                        ? (int) Math.min(100, (b.lastChapterIndex + 1) * 100f / b.totalChapters)
                        : 0;
                setBar(bar, barFill, pct);
            }
            return row;
        }

        private void setBar(FrameLayout bar, View fill, int percent) {
            if (percent <= 0) {
                bar.setVisibility(View.GONE);
                return;
            }
            bar.setVisibility(View.VISIBLE);
            bar.post(() -> {
                int w = bar.getWidth() * Math.min(100, percent) / 100;
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) fill.getLayoutParams();
                lp.width = Math.max(w, Dimen.dp(RecordsActivity.this, 6));
                fill.setLayoutParams(lp);
            });
        }
    }
}
