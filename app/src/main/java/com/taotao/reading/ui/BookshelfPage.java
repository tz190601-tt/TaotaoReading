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
import com.taotao.reading.reader.ReaderActivity;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 书架页：3 列封面网格、进度显示、长按管理、TXT 导入、空状态。 */
public class BookshelfPage extends PageView {

    private final BookDao bookDao;
    private final List<Book> books = new ArrayList<>();
    /** 整本下载状态快照（reload 时与书单一起刷新）：book_id → 下载元数据。 */
    private Map<Long, DownloadedStore.Meta> dlMeta = new HashMap<>();
    /**
     * 漫画源 URL 集合（v2.2.0）：reload 后台线程按书架书的 sourceUrl
     * 查源并 parse 类型算好，单元格绑定只读集合判漫画（不在 getView
     * 里查库/解析，避免滚动时主线程开销）。源被删后集合自然不含该 URL，
     * 对应书回退文字展示，与 ReaderRouter 判定失败回退同口径。
     */
    private java.util.Set<String> comicSourceUrls = new java.util.HashSet<>();
    private GridView grid;
    private ShelfAdapter adapter;
    private LinearLayout emptyView;
    private TextView countText;
    private LinearLayout header;
    private boolean loading;
    /** 在途 reload 期间又被要求刷新时置位：原实现直接吞掉，完成後界面可能停在旧数据。 */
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
        countText = Widgets.text(ctx, "", Design.TEXT_META, Design.textSecondary, false); // v2.0.1：计数行迁 TEXT_META（令牌定位即状态行）
        titles.addView(countText);
        header.addView(titles, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        header.addView(iconButton(ctx, Icons.SEARCH, v -> {
            if (ctx instanceof MainActivity) ((MainActivity) ctx).gotoDiscover();
        }));
        header.addView(iconButton(ctx, Icons.IMPORT_FILE, v -> startImport()));
        root.addView(header);

        grid = new GridView(ctx);
        grid.setNumColumns(3);
        // v2.0.0：卡片化后拉开卡间距，书架留白更舒展
        grid.setHorizontalSpacing(Dimen.dp(ctx, Design.SPACE_PAGE));
        grid.setVerticalSpacing(Dimen.dp(ctx, Design.SPACE_SECTION));
        grid.setPadding(padH, Dimen.dp(ctx, Design.SPACE_SM), padH, Dimen.dp(ctx, Design.SPACE_SECTION));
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
        root.addView(grid, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        emptyView = Widgets.emptyState(ctx, Icons.BOOK_OPEN, "书架还是空的",
                "导入一本本地 TXT，或者去「发现」用书源搜书");
        TextView importBtn = Widgets.primaryButton(ctx, "导入本地书籍");
        importBtn.setOnClickListener(v -> startImport());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Dimen.dp(ctx, Design.SPACE_SECTION);
        blp.gravity = Gravity.CENTER_HORIZONTAL;
        emptyView.addView(importBtn, blp);
        emptyView.setVisibility(GONE);
        // 与书源页统一：空状态进 root 纵向流占网格的剩余空间，不整页覆盖头部
        root.addView(emptyView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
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
            grid.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), Design.SPACE_SM),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), bottomSpacePx);
        }
    }

    @Override
    public void onShown() {
        reload();
    }

    public void reload() {
        if (loading) {
            pendingReload = true; // 在途期间的刷新请求排队，完成后补跑一次
            return;
        }
        loading = true;
        App.io().execute(() -> {
            List<Book> list = bookDao.listAll();
            Map<Long, DownloadedStore.Meta> meta = new DownloadedStore(getContext()).allMeta();
            // v2.2.0：顺带算漫画源集合（只查书架书实际引用的源，逐个 parse）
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
                        // 单个源解析失败不影响整架刷新，该书按文字展示
                    }
                }
            } catch (Exception ignored) {
                // 书源表不可用时漫画集合为空，书架照常展示
            }
            final java.util.Set<String> comicSet = comics;
            App.onMain(() -> {
                loading = false;
                if (isAttachedToWindow()) {
                    dlMeta = meta;
                    comicSourceUrls = comicSet;
                    books.clear();
                    books.addAll(list);
                    adapter.notifyDataSetChanged();
                    countText.setText(list.isEmpty() ? "还没有书" : "共 " + list.size() + " 本");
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
        // v2.1.0：统一走 ReaderRouter 分流（漫画书进漫画阅读器）
        ReaderRouter.open(getContext(), b);
    }

    private void showBookMenu(Book b) {
        Context ctx = getContext();
        String[] items = {"开始阅读", "书籍信息", "删除书籍"};
        // v2.0.0：长按菜单改底部弹出面板（圆角顶 + 上滑），条目与回调不变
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

    /** 是否漫画书（按 reload 算好的源类型集合判定）。 */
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
        // v2.2.0：漫画按话数报，文字按章数报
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

    // ---------- 本地导入（TXT / EPUB） ----------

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
            // 无 DocumentsUI 的设备上没有文件选择器可调起，提示即可，绝不闪退
            Widgets.toastLong(ctx, "这台设备没有文件选择器，无法打开导入");
        }
    }

    public void handleImportResult(Uri uri) {
        Context ctx = getContext();
        String name = queryDisplayName(ctx, uri);
        Widgets.toast(ctx, "正在导入…");
        App.io().execute(() -> {
            try {
                boolean isEpub = name != null
                        && name.toLowerCase(Locale.ROOT).endsWith(".epub");
                Book b = isEpub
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

    // ---------- 网格适配器 ----------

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
                // v2.0.0：书目卡片化——卡面 + 微阴影 + 内边距，封面圆角走 RADIUS_COVER 令牌
                cell.setBackground(Widgets.cardBg(ctx, Design.surface));
                int cp = Dimen.dp(ctx, Design.SPACE_SM);
                cell.setPadding(cp, cp, cp, cp);
                // v2.2.0：封面外包一层 FrameLayout，左上角叠「漫画」角标
                // （仅漫画书显示），不改变封面本身的尺寸与圆角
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
                name = Widgets.text(ctx, "", Design.TEXT_SUB, Design.textPrimary, false);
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
            // v2.2.0：进度文案走 ComicLabels 双语义——漫画报话数
            // （读到第 X 话 · 共 Y 话 / 共 Y 话），文字沿用百分比口径；
            // 进度为空时回退作者、再回退本地导入（与旧口径一致）
            String subText = ComicLabels.shelfProgress(comic, b.lastChapterIndex, b.totalChapters);
            if (subText.isEmpty() && b.author != null && !b.author.isEmpty()) {
                subText = b.author;
            } else if (subText.isEmpty()) {
                subText = b.type == 0 ? "本地导入" : "";
            }
            // 整本下载状态角标：整本下完标「已下载」，部分下载标已缓存数（单位随类型）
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
