package com.taotao.reading.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.taotao.reading.MainActivity;
import com.taotao.reading.data.Book;
import com.taotao.reading.data.BookDao;
import com.taotao.reading.data.BookDownloader;
import com.taotao.reading.data.DownloadedStore;
import com.taotao.reading.data.EpubImporter;
import com.taotao.reading.data.TxtImporter;
import com.taotao.reading.data.ReadingStats;
import com.taotao.reading.data.ReadingStatsDao;
import com.taotao.reading.glass.GlassBar;
import com.taotao.reading.glass.blur.BlurTarget;
import com.taotao.reading.reader.ReaderActivity;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;
import com.taotao.reading.util.Prefs;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class BookshelfPage extends PageView {

    private final BookDao bookDao;
    private final List<Book> books = new ArrayList<>();

    private Map<Long, DownloadedStore.Meta> dlMeta = new HashMap<>();

    private java.util.Set<String> comicSourceUrls = new java.util.HashSet<>();
    private GridView grid;
    private ShelfAdapter adapter;
    private LinearLayout emptyView;
    private TextView countText;
    private LinearLayout header;
    private ProgressRingView stripRing;
    private TextView stripToday;
    private TextView stripStreak;
    private boolean loading;

    private boolean pendingReload;

    public BookshelfPage(Context context) {
        super(context);
        bookDao = new BookDao(context);
        buildUi(context);
        reload();
    }

    private void buildUi(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);
        header.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH, Dimen.dp(ctx, Design.HEADER_BOTTOM));

        LinearLayout titles = new LinearLayout(ctx);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Widgets.pageTitle(ctx, "书架"));
        titles.addView(titleRow);
        countText = Widgets.text(ctx, "", Design.TEXT_META, Design.textSecondary, false);
        countText.setVisibility(GONE);
        titles.addView(countText);
        header.addView(titles, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        header.addView(iconButton(ctx, Icons.SEARCH, v -> {
            if (ctx instanceof MainActivity) ((MainActivity) ctx).gotoDiscover();
        }));
        header.addView(iconButton(ctx, Icons.IMPORT_FILE, v -> startImport()));
        root.addView(header);

        FrameLayout body = new FrameLayout(ctx);
        root.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        BlurTarget gridTarget = new BlurTarget(ctx);
        body.addView(gridTarget, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        int stripClearance = Dimen.dp(ctx, 96);
        grid = new GridView(ctx);
        grid.setNumColumns(3);

        grid.setHorizontalSpacing(Dimen.dp(ctx, Design.SPACE_PAGE));
        grid.setVerticalSpacing(Dimen.dp(ctx, Design.SPACE_SECTION));
        grid.setPadding(padH, stripClearance, padH, Dimen.dp(ctx, Design.SPACE_SECTION));
        grid.setClipToPadding(false);
        grid.setSelector(android.R.color.transparent);
        adapter = new ShelfAdapter(ctx);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            Book b = books.get(position);
            openReader(b);
        });
        grid.setOnItemLongClickListener((parent, view, position, id) -> {
            showBookMenu(books.get(position));
            return true;
        });
        gridTarget.addView(grid, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        emptyView = Widgets.emptyState(ctx, Icons.BOOK_OPEN, "书架还是空的", null);
        emptyView.setPadding(0, stripClearance, 0, 0);
        TextView importBtn = Widgets.primaryButton(ctx, "导入本地书籍");
        importBtn.setOnClickListener(v -> startImport());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Dimen.dp(ctx, Design.SPACE_SECTION);
        blp.gravity = Gravity.CENTER_HORIZONTAL;
        emptyView.addView(importBtn, blp);
        emptyView.setVisibility(GONE);

        gridTarget.addView(emptyView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        GlassBar strip = GlassBar.createReaderBar(ctx, gridTarget, Design.dark);
        LinearLayout stripIn = new LinearLayout(ctx);
        stripIn.setOrientation(LinearLayout.HORIZONTAL);
        stripIn.setGravity(Gravity.CENTER_VERTICAL);
        stripIn.setPadding(padH, 0, padH, 0);
        stripRing = new ProgressRingView(ctx, 5);
        int ringSize = Dimen.dp(ctx, 48);
        stripIn.addView(stripRing, new LinearLayout.LayoutParams(ringSize, ringSize));
        LinearLayout stripTexts = new LinearLayout(ctx);
        stripTexts.setOrientation(LinearLayout.VERTICAL);
        stripTexts.setGravity(Gravity.CENTER_VERTICAL);
        stripToday = Widgets.text(ctx, "今日 0/" + ReadingStats.DEFAULT_GOAL_MINUTES + " 分钟",
                Design.TEXT_BODY, Design.textPrimary, true);
        stripToday.setSingleLine(true);
        stripTexts.addView(stripToday);
        stripStreak = Widgets.text(ctx, "连续 0 天",
                Design.TEXT_SUB, Design.textSecondary, false);
        stripStreak.setSingleLine(true);
        LinearLayout.LayoutParams streakLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        streakLp.topMargin = Dimen.dp(ctx, 2);
        stripTexts.addView(stripStreak, streakLp);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = Dimen.dp(ctx, Design.SPACE_PAGE);
        stripIn.addView(stripTexts, textsLp);
        ImageView chevron = new ImageView(ctx);
        chevron.setImageDrawable(Icons.of(ctx, Icons.CHEVRON_RIGHT, Design.textTertiary, 20));
        stripIn.addView(chevron, new LinearLayout.LayoutParams(
                Dimen.dp(ctx, 20), Dimen.dp(ctx, 20)));
        strip.addView(stripIn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        strip.setClickable(true);
        strip.setOnClickListener(v -> ctx.startActivity(
                new Intent(ctx, ReadingStatsActivity.class)));
        FrameLayout.LayoutParams stripLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, Dimen.dp(ctx, 76));
        stripLp.leftMargin = padH;
        stripLp.rightMargin = padH;
        stripLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
        body.addView(strip, stripLp);
    }

    private ImageView iconButton(Context ctx, int icon, OnClickListener l) {
        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(Icons.of(ctx, icon, Design.textPrimary, 22));
        iv.setBackground(Widgets.pressBg(ctx, Design.surfaceAlt, Design.RADIUS_PILL));
        int p = Dimen.dp(ctx, 9);
        iv.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Dimen.dp(ctx, 40), Dimen.dp(ctx, 40));
        lp.leftMargin = Dimen.dp(ctx, Design.HEADER_TOP);
        iv.setLayoutParams(lp);
        iv.setOnClickListener(l);
        return iv;
    }

    @Override
    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        super.onInsetsChanged(topInsetPx, bottomSpacePx);
        if (header != null) {
            header.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    topInsetPx + Dimen.dp(getContext(), Design.HEADER_TOP),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), Design.HEADER_BOTTOM));
        }
        if (grid != null) {
            grid.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), 96),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), bottomSpacePx);
        }
    }

    @Override
    public void onShown() {
        reload();
    }

    public void reload() {
        if (loading) {
            pendingReload = true;
            return;
        }
        loading = true;
        App.io().execute(() -> {
            List<Book> list = bookDao.listAll();
            Map<Long, DownloadedStore.Meta> meta = new DownloadedStore(getContext()).allMeta();

            java.util.Set<String> comics = new java.util.HashSet<>();
            try {
                com.taotao.reading.data.SourceDao sdao =
                        new com.taotao.reading.data.SourceDao(getContext());
                java.util.Set<String> seen = new java.util.HashSet<>();
                for (Book b : list) {
                    if (b.type != 1 || b.sourceUrl == null || !seen.add(b.sourceUrl)) {
                        continue;
                    }
                    try {
                        com.taotao.reading.data.SourceDao.SourceRow row = sdao.getByUrl(b.sourceUrl);
                        if (row != null && row.rawJson != null
                                && com.taotao.reading.source.BookSource.parse(row.rawJson).isComic()) {
                            comics.add(b.sourceUrl);
                        }
                    } catch (Exception ignored) {

                    }
                }
            } catch (Exception ignored) {

            }
            final java.util.Set<String> comicSet = comics;
            List<ReadingStats.Segment> segments = new ReadingStatsDao(getContext()).loadAll();
            long today = ReadingStats.epochDayOfMillis(
                    System.currentTimeMillis(), java.util.TimeZone.getDefault());
            final long todaySec = ReadingStats.todaySeconds(segments, today);
            final int streak = ReadingStats.streakDays(segments, today);
            final int goal = Prefs.getInt(getContext(), ReadingStats.PREF_GOAL_MINUTES,
                    ReadingStats.DEFAULT_GOAL_MINUTES);
            App.onMain(() -> {
                loading = false;
                if (isAttachedToWindow()) {
                    stripToday.setText("今日 " + ReadingStats.todayMinutes(todaySec)
                            + "/" + goal + " 分钟");
                    stripStreak.setText("连续 " + streak + " 天");
                    stripRing.setRatio(ReadingStats.goalRatio(todaySec, goal));
                    dlMeta = meta;
                    comicSourceUrls = comicSet;
                    books.clear();
                    books.addAll(list);
                    adapter.notifyDataSetChanged();
                    countText.setText("还没有书");
                    countText.setVisibility(list.isEmpty() ? VISIBLE : GONE);
                    if (!list.isEmpty() && getContext() instanceof MainActivity) {
                        ((MainActivity) getContext()).setPageFog(0, list.get(0).name);
                    }
                    emptyView.setVisibility(list.isEmpty() ? VISIBLE : GONE);
                    grid.setVisibility(list.isEmpty() ? GONE : VISIBLE);
                }
                if (pendingReload) {
                    pendingReload = false;
                    reload();
                }
            });
        });
    }

    private void openReader(Book b) {
        if (b == null) return;

        ReaderRouter.open(getContext(), b);
    }

    private void showBookMenu(Book b) {
        Context ctx = getContext();
        String[] items = {"开始阅读", "书籍信息", "删除书籍"};

        new GlassDialog.Builder(ctx)
                .title(b.name)
                .items(items, which -> {
                    if (which == 0) openReader(b);
                    else if (which == 1) showBookInfo(b);
                    else if (which == 2) confirmDelete(b);
                })
                .dangerItem(2)
                .bottomSheet(true)
                .show();
    }

    private boolean isComicBook(Book b) {
        return b != null && b.type == 1 && b.sourceUrl != null
                && comicSourceUrls.contains(b.sourceUrl);
    }

    private void showBookInfo(Book b) {
        Context ctx = getContext();
        boolean comic = isComicBook(b);
        StringBuilder sb = new StringBuilder();
        sb.append("书名：").append(safe(b.name)).append('\n');
        sb.append("作者：").append(safe(b.author)).append('\n');
        if (comic) {
            sb.append("类型：漫画\n");
        }
        sb.append("来源：").append(b.type == 0 ? "本地导入" : "在线书源").append('\n');

        if (comic) {
            sb.append("话数：").append(b.totalChapters).append(" 话\n");
        } else {
            sb.append("章节：").append(b.totalChapters).append(" 章\n");
        }
        if (b.lastReadTime > 0) {
            sb.append("上次阅读：")
              .append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                      .format(new Date(b.lastReadTime)));
        } else {
            sb.append("尚未开始阅读");
        }
        if (b.intro != null && !b.intro.isEmpty()) {
            sb.append("\n\n简介：").append(b.intro);
        }
        GlassDialog.info(ctx, "书籍信息", sb.toString());
    }

    private void confirmDelete(Book b) {
        Context ctx = getContext();
        GlassDialog.confirmDanger(ctx, "删除书籍",
                "确定要删除《" + safe(b.name) + "》吗？本地文件、阅读进度与离线下载会一并删除。",
                "删除", () -> {
                    Runnable remove = () -> {
                        final boolean removed = bookDao.delete(b.id);
                        App.onMain(() -> {
                            Widgets.toast(ctx, removed ? "已删除" : "删除失败，请稍后重试");
                            if (removed) {
                                reload();
                            }
                        });
                    };
                    if (BookDownloader.get().isDownloading(b.id)) {
                        BookDownloader.get().cancelAndThen(remove);
                    } else {
                        App.io().execute(remove);
                    }
                });
    }

    private void startImport() {
        Context ctx = getContext();
        if (!(ctx instanceof Activity)) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"text/plain", "text/*", "application/epub+zip"});
        try {
            ((Activity) ctx).startActivityForResult(intent, MainActivity.REQ_IMPORT_TXT);
        } catch (ActivityNotFoundException e) {

            Widgets.toastLong(ctx, "这台设备没有文件选择器，无法打开导入");
        }
    }

    public void handleImportResult(Uri uri) {
        Context ctx = getContext();
        String name = queryDisplayName(ctx, uri);
        Widgets.toast(ctx, "正在导入…");
        App.io().execute(() -> {
            try {

                int kind = TxtImporter.sniffKind(readHead(ctx, uri), name,
                        ctx.getContentResolver().getType(uri));
                if (kind == TxtImporter.KIND_UNKNOWN) {
                    throw new Exception("不支持的文件类型（仅支持 TXT / EPUB）");
                }
                Book b = kind == TxtImporter.KIND_EPUB
                        ? EpubImporter.importUri(ctx, uri, name)
                        : TxtImporter.importUri(ctx, uri, name);
                App.onMain(() -> {
                    Widgets.toast(ctx, "已导入《" + safe(b.name) + "》，共 " + b.totalChapters + " 章");
                    reload();
                });
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
                App.onMain(() -> Widgets.toastLong(ctx, "导入失败：" + msg));
            }
        });
    }

    private static byte[] readHead(Context ctx, Uri uri) {
        try (java.io.InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) return new byte[0];
            byte[] buf = new byte[8192];
            int off = 0;
            int n;
            while (off < buf.length && (n = in.read(buf, off, buf.length - off)) > 0) {
                off += n;
            }
            return java.util.Arrays.copyOf(buf, off);
        } catch (Exception e) {
            return new byte[0];
        }
    }

    private String queryDisplayName(Context ctx, Uri uri) {
        try (Cursor c = ctx.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String n = c.getString(idx);
                    if (n != null && !n.isEmpty()) return n;
                }
            }
        } catch (Exception ignored) {
        }
        String seg = uri.getLastPathSegment();
        return seg == null ? "未命名.txt" : seg;
    }

    private static String safe(String s) {
        return s == null || s.isEmpty() ? "—" : s;
    }

    private class ShelfAdapter extends BaseAdapter {
        private final Context ctx;

        ShelfAdapter(Context ctx) { this.ctx = ctx; }

        @Override public int getCount() { return books.size(); }
        @Override public Object getItem(int position) { return books.get(position); }
        @Override public long getItemId(int position) { return books.get(position).id; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout cell;
            CoverView cover;
            TextView name, sub, badge;
            if (convertView == null) {
                cell = new LinearLayout(ctx);
                cell.setOrientation(LinearLayout.VERTICAL);

                cell.setBackground(Widgets.cardBg(ctx, Design.surface));
                int cp = Dimen.dp(ctx, 10);
                cell.setPadding(cp, cp, cp, cp);

                android.widget.FrameLayout coverBox = new android.widget.FrameLayout(ctx);
                cover = new CoverView(ctx);
                cover.setTag("cover");
                coverBox.addView(cover, new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT));
                badge = Widgets.comicBadge(ctx);
                badge.setTag("badge");
                badge.setVisibility(GONE);
                android.widget.FrameLayout.LayoutParams badgeLp =
                        new android.widget.FrameLayout.LayoutParams(
                                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                                Gravity.TOP | Gravity.START);
                badgeLp.leftMargin = Dimen.dp(ctx, Design.SPACE_XS);
                badgeLp.topMargin = Dimen.dp(ctx, Design.SPACE_XS);
                coverBox.addView(badge, badgeLp);
                cell.addView(coverBox, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                name = Widgets.text(ctx, "", Design.TEXT_BODY - 1f, Design.textPrimary, false);
                name.setMaxLines(1);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                name.setTag("name");
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                nlp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
                cell.addView(name, nlp);
                sub = Widgets.text(ctx, "", Design.TEXT_CAPTION, Design.textTertiary, false);
                sub.setMaxLines(1);
                sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                sub.setTag("sub");
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                slp.topMargin = Dimen.dp(ctx, Design.SPACE_XS);
                cell.addView(sub, slp);
            } else {
                cell = (LinearLayout) convertView;
                cover = (CoverView) cell.findViewWithTag("cover");
                name = (TextView) cell.findViewWithTag("name");
                sub = (TextView) cell.findViewWithTag("sub");
                badge = (TextView) cell.findViewWithTag("badge");
            }
            Book b = books.get(position);
            boolean comic = isComicBook(b);
            cover.setBook(b);
            badge.setVisibility(comic ? VISIBLE : GONE);
            name.setText(b.name == null ? "" : b.name);

            String subText = ComicLabels.shelfProgress(comic, b.lastChapterIndex, b.totalChapters);
            if (subText.isEmpty() && b.author != null && !b.author.isEmpty()) {
                subText = b.author;
            } else if (subText.isEmpty()) {
                subText = b.type == 0 ? "本地导入" : "";
            }

            if (b.type == 1) {
                DownloadedStore.Meta m = dlMeta.get(b.id);
                if (m != null && m.done > 0) {
                    String dlBadge = ComicLabels.downloadBadge(comic,
                            m.status == DownloadedStore.STATUS_COMPLETE, m.done);
                    subText = subText.isEmpty() ? dlBadge : subText + " · " + dlBadge;
                }
            }
            sub.setText(subText);
            return cell;
        }
    }
}
