package com.taotao.reading.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.taotao.reading.R;
import com.taotao.reading.glass.GlassBar;
import com.taotao.reading.glass.GlassHelper;
import com.taotao.reading.glass.blur.BlurTarget;
import com.taotao.reading.data.Book;
import com.taotao.reading.data.BookDao;
import com.taotao.reading.data.Chapter;
import com.taotao.reading.data.DownloadedStore;
import com.taotao.reading.data.ReadingStats;
import com.taotao.reading.data.ReadingStatsDao;
import com.taotao.reading.data.SourceDao;
import com.taotao.reading.reader.ReaderActivity;
import com.taotao.reading.source.BookDetail;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.SearchBook;
import com.taotao.reading.source.SourceChanger;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.source.SourceSwitchHelper;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;

import java.util.ArrayList;
import java.util.List;

public class BookDetailActivity extends Activity {

    private String sourceUrl, bookUrl, name, author, coverUrl, intro, lastChapter;
    private String tocUrl;

    private boolean comicBook;
    private TextView typeLine;
    private TextView lastChapterLine;
    private TextView comicMetaLine;
    private TextView introText;
    private TextView addBtn;
    private TextView changeBtn;
    private TextView dlBtn;
    private TextView readBtn;
    private TextView dlStatus;
    private TextView readTimeLine;
    private BookDao bookDao;
    private long shelfBookId = -1;

    private boolean pendingDownload = false;
    private boolean adding = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        setTheme(Design.dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        super.onCreate(savedInstanceState);
        setupEdgeToEdge();

        Intent i = getIntent();
        sourceUrl = i.getStringExtra("sourceUrl");
        bookUrl = i.getStringExtra("bookUrl");
        name = nn(i.getStringExtra("name"));
        author = nn(i.getStringExtra("author"));
        coverUrl = nn(i.getStringExtra("coverUrl"));
        intro = nn(i.getStringExtra("intro"));
        lastChapter = nn(i.getStringExtra("lastChapter"));
        comicBook = ComicLabels.isComicType(i.getIntExtra("sourceType", 0));
        tocUrl = bookUrl;
        bookDao = new BookDao(this);

        buildUi();
        checkShelf();
        fetchDetail();
    }

    private static String nn(String s) { return s == null ? "" : s; }

    private void setupEdgeToEdge() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);

            w.getDecorView();
            if (w.getInsetsController() != null) {
                int light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                w.getInsetsController().setSystemBarsAppearance(Design.dark ? 0 : light, light);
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
        root.setBackgroundColor(Design.bg);

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padH = Dimen.dp(this, Design.SPACE_PAGE);
        content.setPadding(padH, Dimen.dp(this, Design.SPACE_ITEM), padH, Dimen.dp(this, 110));
        scroll.addView(content);

        BlurTarget blurTarget = new BlurTarget(this);
        blurTarget.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(blurTarget, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        final GlassBar topBar = GlassBar.createReaderBar(this, blurTarget, Design.dark);
        LinearLayout topIn = new LinearLayout(this);
        topIn.setOrientation(LinearLayout.HORIZONTAL);
        topIn.setGravity(Gravity.CENTER_VERTICAL);
        topIn.setPadding(Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SM),
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SM));
        ImageView back = new ImageView(this);
        back.setImageDrawable(Icons.of(this, Icons.BACK, Design.textPrimary, 22));
        back.setBackground(Widgets.pressBg(this, Design.surfaceAlt, Design.RADIUS_PILL));
        int bp = Dimen.dp(this, 9);
        back.setPadding(bp, bp, bp, bp);
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        topIn.addView(back, new LinearLayout.LayoutParams(Dimen.dp(this, 40), Dimen.dp(this, 40)));
        TextView title = Widgets.text(this, "书籍详情", Design.TEXT_HEADING, Design.textPrimary, true);
        GlassHelper.applyGlassTextShadow(title, Design.dark);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        topIn.addView(title, tlp);
        topBar.addView(topIn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        final FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        topLp.setMargins(Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SM),
                Dimen.dp(this, Design.SPACE_ITEM), 0);
        root.addView(topBar, topLp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        Book coverBook = new Book();
        coverBook.name = name;
        coverBook.author = author;
        coverBook.coverUrl = coverUrl;
        CoverView cover = new CoverView(this);
        cover.setBook(coverBook);
        head.addView(cover, new LinearLayout.LayoutParams(Dimen.dp(this, 96), Dimen.dp(this, 128)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, 2), 0, 0);
        TextView nameTv = Widgets.text(this, name, Design.TEXT_TITLE, Design.textPrimary, true);
        nameTv.setMaxLines(2);
        nameTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(nameTv);
        info.addView(infoLine("作者：" + (author.isEmpty() ? "佚名" : author)));

        typeLine = infoLine("类型：漫画");
        typeLine.setVisibility(comicBook ? View.VISIBLE : View.GONE);
        info.addView(typeLine);
        String latest = ComicLabels.latestLine(comicBook, lastChapter);
        if (!latest.isEmpty()) {
            lastChapterLine = infoLine(latest);
            info.addView(lastChapterLine);
        }
        comicMetaLine = infoLine("");
        comicMetaLine.setVisibility(View.GONE);
        info.addView(comicMetaLine);
        info.addView(infoLine("来源：在线书源"));
        readTimeLine = infoLine("");
        readTimeLine.setVisibility(View.GONE);
        info.addView(readTimeLine);
        dlStatus = infoLine("");
        dlStatus.setVisibility(View.GONE);
        info.addView(dlStatus);
        head.addView(info, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(head);

        TextView introTitle = Widgets.sectionTitle(this, "简介");
        LinearLayout.LayoutParams itlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        itlp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(introTitle, itlp);
        introText = Widgets.text(this, intro.isEmpty() ? "正在加载详情…" : intro,
                Design.TEXT_BODY, Design.textSecondary, false);
        introText.setLineSpacing(Dimen.dp(this, 3), 1.25f);
        LinearLayout.LayoutParams inlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        inlp.topMargin = Dimen.dp(this, Design.SPACE_SM);
        content.addView(introText, inlp);

        final GlassBar bottomBar = GlassBar.createReaderBar(this, blurTarget, Design.dark);
        LinearLayout bottomIn = new LinearLayout(this);
        bottomIn.setOrientation(LinearLayout.HORIZONTAL);
        bottomIn.setPadding(Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_ITEM),
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_ITEM));
        addBtn = Widgets.ghostButton(this, "加入书架");
        addBtn.setOnClickListener(v -> addToShelf(false));
        changeBtn = Widgets.ghostButton(this, "换源");
        changeBtn.setOnClickListener(v -> onChangeSourceClicked());
        dlBtn = Widgets.ghostButton(this, "下载整本");
        dlBtn.setOnClickListener(v -> onDownloadClicked());
        readBtn = Widgets.primaryButton(this, "开始阅读");
        readBtn.setOnClickListener(v -> addToShelf(true));

        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        b2.leftMargin = Dimen.dp(this, Design.HEADER_TOP);
        LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        b3.leftMargin = Dimen.dp(this, Design.HEADER_TOP);
        LinearLayout.LayoutParams b4 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        b4.leftMargin = Dimen.dp(this, Design.HEADER_TOP);
        bottomIn.addView(addBtn, b1);
        bottomIn.addView(changeBtn, b2);
        bottomIn.addView(dlBtn, b3);
        bottomIn.addView(readBtn, b4);
        bottomBar.addView(bottomIn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        final FrameLayout.LayoutParams botLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        botLp.gravity = Gravity.BOTTOM;
        botLp.setMargins(Dimen.dp(this, Design.SPACE_ITEM), 0,
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SECTION));
        root.addView(bottomBar, botLp);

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
            topLp.topMargin = top + Dimen.dp(this, Design.SPACE_SM);
            topBar.setLayoutParams(topLp);
            content.setPadding(padH, top + Dimen.dp(this, 64), padH, Dimen.dp(this, 110));
            botLp.bottomMargin = bottom + Dimen.dp(this, Design.SPACE_SECTION);
            bottomBar.setLayoutParams(botLp);
            return insets;
        });
        root.requestApplyInsets();
    }

    private TextView infoLine(String s) {
        TextView t = Widgets.text(this, s, Design.TEXT_SUB, Design.textSecondary, false);
        t.setMaxLines(1);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Dimen.dp(this, 5);
        t.setLayoutParams(lp);
        return t;
    }

    private void checkShelf() {
        App.io().execute(() -> {
            long found = -1;
            for (Book b : bookDao.listAll()) {
                if (b.type == 1 && bookUrl != null && bookUrl.equals(b.bookUrl)
                        && (sourceUrl == null ? b.sourceUrl == null : sourceUrl.equals(b.sourceUrl))) {
                    found = b.id;
                    break;
                }
            }
            final long f = found;
            final long readSeconds = f > 0
                    ? ReadingStats.bookSeconds(new ReadingStatsDao(this).loadAll(),
                            ReadingStats.bookKeyOf(f))
                    : 0;
            App.onMain(() -> {
                if (isFinishing() || isDestroyed()) return;
                shelfBookId = f;
                if (f > 0) {
                    addBtn.setText("已在书架");
                    addBtn.setEnabled(false);
                    addBtn.setAlpha(0.55f);
                }
                refreshDownloadStatus();
                renderReadTime(readSeconds);
            });
        });
    }

    private void renderReadTime(long seconds) {
        if (readTimeLine == null) {
            return;
        }
        if (seconds > 0) {
            readTimeLine.setText("已读 " + ReadingStats.formatDuration(seconds));
            readTimeLine.setVisibility(View.VISIBLE);
        } else {
            readTimeLine.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshDownloadStatus();
        if (shelfBookId > 0) {
            final long id = shelfBookId;
            App.io().execute(() -> {
                long seconds = ReadingStats.bookSeconds(
                        new ReadingStatsDao(this).loadAll(), ReadingStats.bookKeyOf(id));
                App.onMain(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        renderReadTime(seconds);
                    }
                });
            });
        }
    }

    private BookSource loadSource() {
        try {
            SourceDao.SourceRow row = new SourceDao(this).getByUrl(sourceUrl);
            if (row == null) return null;
            return BookSource.parse(row.rawJson);
        } catch (Exception e) {
            return null;
        }
    }

    private void fetchDetail() {
        App.io().execute(() -> {
            BookSource src = loadSource();
            if (src == null) {

                App.onMain(() -> {
                    if (!isFinishing() && !isDestroyed() && intro.isEmpty()) {
                        introText.setText("书源不可用，暂无简介");
                    }
                });
                return;
            }
            SearchBook sb = new SearchBook();
            sb.name = name;
            sb.author = author;
            sb.coverUrl = coverUrl;
            sb.bookUrl = bookUrl;
            sb.intro = intro;
            sb.lastChapter = lastChapter;
            sb.sourceUrl = sourceUrl;
            try {
                BookDetail d = SourceEngine.fetchDetail(src, sb);

                final boolean comic = src.isComic();
                int tocCount = -1;
                if (comic) {
                    try {
                        String t = (d.tocUrl != null && !d.tocUrl.isEmpty()) ? d.tocUrl : tocUrl;
                        java.util.List<com.taotao.reading.source.TocItem> toc =
                                SourceEngine.fetchToc(src, d.bookUrl, t);
                        tocCount = toc == null ? -1 : toc.size();
                    } catch (Exception ignored) {
                        tocCount = -1;
                    }
                }
                final int fTocCount = tocCount;
                final String fKind = d.kind == null ? "" : d.kind.trim();
                App.onMain(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (d.tocUrl != null && !d.tocUrl.isEmpty()) tocUrl = d.tocUrl;
                    if (d.intro != null && !d.intro.isEmpty()) {
                        intro = d.intro;
                        introText.setText(d.intro);
                    } else if (intro.isEmpty()) {
                        introText.setText("暂无简介");
                    }
                    if (comic && !comicBook) {

                        comicBook = true;
                        typeLine.setVisibility(View.VISIBLE);
                        if (lastChapterLine != null) {
                            lastChapterLine.setText(ComicLabels.latestLine(true, lastChapter));
                        }
                    }
                    if (comic) {
                        StringBuilder meta = new StringBuilder();
                        if (fTocCount > 0) {
                            meta.append("共 ").append(fTocCount).append(" 话");
                        }
                        if (!fKind.isEmpty()) {
                            if (meta.length() > 0) meta.append(" · ");
                            meta.append(fKind);
                        }
                        if (meta.length() > 0) {
                            comicMetaLine.setText(meta.toString());
                            comicMetaLine.setVisibility(View.VISIBLE);
                        }
                    }
                });
            } catch (Exception e) {
                App.onMain(() -> {
                    if (!isFinishing() && !isDestroyed() && intro.isEmpty()) introText.setText("详情加载失败，仍可加入书架后阅读");
                });
            }
        });
    }

    private void addToShelf(boolean thenRead) {
        if (shelfBookId > 0) {
            if (thenRead) openReader(shelfBookId);
            return;
        }
        if (adding) {
            return;
        }
        adding = true;
        addBtn.setEnabled(false);
        readBtn.setEnabled(false);
        dlBtn.setEnabled(false);
        changeBtn.setEnabled(false);
        App.io().execute(() -> {
            try {

                for (Book exist : bookDao.listAll()) {
                    if (exist.type == 1 && bookUrl != null
                            && bookUrl.equals(exist.bookUrl)
                            && (sourceUrl == null ? exist.sourceUrl == null
                                    : sourceUrl.equals(exist.sourceUrl))) {
                        final long existId = exist.id;
                        App.onMain(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            adding = false;
                            shelfBookId = existId;
                            addBtn.setText("已在书架");
                            addBtn.setAlpha(0.55f);
                            readBtn.setEnabled(true);
                            dlBtn.setEnabled(true);
                            changeBtn.setEnabled(true);
                            refreshDownloadStatus();
                            if (thenRead) openReader(existId);
                        });
                        return;
                    }
                }
                Book b = new Book();
                b.name = name;
                b.author = author;
                b.intro = intro;
                b.coverUrl = coverUrl;
                b.sourceUrl = sourceUrl;
                b.bookUrl = bookUrl;
                b.tocUrl = tocUrl == null ? bookUrl : tocUrl;
                b.lastChapterTitle = lastChapter;
                b.type = 1;
                b.addTime = System.currentTimeMillis();
                b.lastReadTime = 0;
                final long id = bookDao.insert(b);
                App.onMain(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    adding = false;
                    if (id <= 0) {

                        addBtn.setEnabled(true);
                        readBtn.setEnabled(true);
                        dlBtn.setEnabled(true);
                        changeBtn.setEnabled(true);
                        pendingDownload = false;
                        Widgets.toast(this, "加入书架失败，请重试");
                        return;
                    }
                    shelfBookId = id;
                    addBtn.setText("已在书架");
                    addBtn.setAlpha(0.55f);
                    readBtn.setEnabled(true);
                    dlBtn.setEnabled(true);
                    changeBtn.setEnabled(true);
                    Widgets.toast(this, "已加入书架");
                    refreshDownloadStatus();
                    if (pendingDownload) {
                        pendingDownload = false;

                        App.io().execute(() -> {
                            final Book shelf = bookDao.get(id);
                            App.onMain(() -> {
                                if (!isFinishing() && !isDestroyed() && shelf != null) {
                                    DownloadUi.show(this, shelf,
                                            this::refreshDownloadStatus, null);
                                }
                            });
                        });
                    }
                    if (thenRead) openReader(id);
                });
            } catch (Exception e) {

                App.onMain(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    adding = false;
                    pendingDownload = false;
                    addBtn.setEnabled(true);
                    readBtn.setEnabled(true);
                    dlBtn.setEnabled(true);
                    changeBtn.setEnabled(true);
                    Widgets.toast(this, "加入书架失败，请重试");
                });
            }
        });
    }

    private GlassDialog.Handle loadingDialog(String msg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(Dimen.dp(this, Design.SPACE_XS), Dimen.dp(this, Design.HEADER_BOTTOM), Dimen.dp(this, Design.SPACE_XS), Dimen.dp(this, Design.HEADER_BOTTOM));
        box.addView(new ProgressBar(this));
        TextView t = Widgets.text(this, msg, Design.TEXT_BODY, Design.textSecondary, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        box.addView(t, lp);
        GlassDialog.Handle d = new GlassDialog.Builder(this).title("换源").content(box).cancelable(false).build();
        d.show();
        return d;
    }

    private void onChangeSourceClicked() {
        final GlassDialog.Handle loading = loadingDialog("正在搜索其他书源…");
        final String bookName = name;
        final String bookAuthor = author;
        final String exclude = sourceUrl;
        App.io().execute(() -> {
            final List<SourceChanger.Scored> ranked =
                    SourceSwitchHelper.searchCandidates(this, bookName, bookAuthor, exclude);
            App.onMain(() -> {
                loading.dismiss();
                if (isFinishing() || isDestroyed()) return;
                if (ranked == null || ranked.isEmpty()) {
                    Widgets.toast(this, "未找到可换的书源");
                    return;
                }
                showSourceCandidates(ranked);
            });
        });
    }

    private void showSourceCandidates(final List<SourceChanger.Scored> ranked) {
        ListView lv = new ListView(this);
        final List<String> labels = new ArrayList<String>();
        for (SourceChanger.Scored s : ranked) {
            SearchBook b = s.book;
            String src = b.sourceName == null || b.sourceName.isEmpty() ? b.sourceUrl : b.sourceName;
            String last = b.lastChapter == null || b.lastChapter.isEmpty() ? "未知" : b.lastChapter;
            labels.add(src + " · 最新：" + last + " · 匹配 " + (int) Math.round(s.score) + "%");
        }
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            @Override public View getView(int pos, View cv, ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, cv, parent);
                t.setTextSize(Design.TEXT_BODY);
                t.setMinHeight(Dimen.dp(BookDetailActivity.this, 48));
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setPadding(Dimen.dp(BookDetailActivity.this, Design.SPACE_PAGE), Dimen.dp(BookDetailActivity.this, Design.SPACE_SM),
                        Dimen.dp(BookDetailActivity.this, Design.SPACE_PAGE), Dimen.dp(BookDetailActivity.this, Design.SPACE_SM));
                t.setSingleLine(true);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                t.setTextColor(Design.textPrimary);
                return t;
            }
        };
        lv.setAdapter(ad);
        final GlassDialog.Handle[] dlg = new GlassDialog.Handle[1];
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (dlg[0] != null) dlg[0].dismiss();
                onCandidateChosen(ranked.get(pos).book);
            }
        });
        dlg[0] = new GlassDialog.Builder(this).title("选择新书源").content(lv).build();
        dlg[0].show();
    }

    private void onCandidateChosen(final SearchBook target) {
        if (shelfBookId <= 0) {

            Intent i = new Intent(this, BookDetailActivity.class);
            i.putExtra("sourceUrl", target.sourceUrl);
            i.putExtra("bookUrl", target.bookUrl);
            i.putExtra("name", nn(target.name));
            i.putExtra("author", nn(target.author));
            i.putExtra("coverUrl", nn(target.coverUrl));
            i.putExtra("intro", nn(target.intro));
            i.putExtra("lastChapter", nn(target.lastChapter));
            i.putExtra("sourceType", target.sourceType);
            startActivity(i);
            finish();
            return;
        }

        final GlassDialog.Handle loading = loadingDialog("正在切换书源…");
        App.io().execute(() -> {
            try {
                Book shelf = bookDao.get(shelfBookId);
                if (shelf == null) throw new Exception("书籍不存在");
                List<Chapter> oldChapters = bookDao.chapters(shelfBookId);
                final SourceSwitchHelper.Result r = SourceSwitchHelper.switchBook(
                        this, shelf, oldChapters, shelf.lastChapterIndex, target);
                App.onMain(() -> {
                    loading.dismiss();
                    if (isFinishing() || isDestroyed()) return;
                    sourceUrl = r.book.sourceUrl;
                    bookUrl = r.book.bookUrl;
                    tocUrl = r.book.tocUrl;
                    lastChapter = nn(r.book.lastChapterTitle);
                    String tip = "已换源到 " + r.sourceName;
                    if (r.map.exact) tip += "，已定位到相同章节";
                    else if (r.map.index > 0) tip += "，未能精确匹配章节，已按进度定位";
                    else tip += "，未能精确匹配章节，从第一章开始";
                    Widgets.toast(this, tip);
                });
            } catch (final Exception e) {
                App.onMain(() -> {
                    loading.dismiss();
                    if (!isFinishing()) {
                        e.printStackTrace();
                        Widgets.toast(this, "换源失败：" + com.taotao.reading.util.FriendlyError.of(e));
                    }
                });
            }
        });
    }

    private void openReader(long bookId) {

        ReaderRouter.open(this, bookId);
    }

    private void onDownloadClicked() {
        if (adding) {
            pendingDownload = true;
            return;
        }
        if (shelfBookId <= 0) {
            pendingDownload = true;
            addToShelf(false);
            return;
        }

        final long id = shelfBookId;
        App.io().execute(() -> {
            final Book shelf = bookDao.get(id);
            App.onMain(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (shelf == null) {
                    Widgets.toast(this, "书籍不存在");
                    return;
                }
                DownloadUi.show(this, shelf, this::refreshDownloadStatus, null);
            });
        });
    }

    private void refreshDownloadStatus() {
        if (dlStatus == null) return;
        if (shelfBookId <= 0) {
            dlStatus.setVisibility(View.GONE);
            return;
        }
        App.io().execute(() -> {
            DownloadedStore.Meta m = new DownloadedStore(this).meta(shelfBookId);
            App.onMain(() -> {
                if (isFinishing() || dlStatus == null) return;
                if (m == null || (m.done <= 0 && m.status == 0)) {
                    dlStatus.setVisibility(View.GONE);
                    return;
                }
                dlStatus.setVisibility(View.VISIBLE);

                String unit = comicBook ? "话" : "章";
                if (m.status == DownloadedStore.STATUS_COMPLETE) {
                    dlStatus.setText("下载：已全部下载（共 " + m.total + " " + unit + "）");
                } else if (m.status == DownloadedStore.STATUS_DOWNLOADING) {
                    dlStatus.setText("下载：下载中 " + m.done + " / " + m.total + " " + unit);
                } else {
                    dlStatus.setText("下载：已下载 " + m.done + " / " + m.total + " " + unit);
                }
            });
        });
    }

    }
