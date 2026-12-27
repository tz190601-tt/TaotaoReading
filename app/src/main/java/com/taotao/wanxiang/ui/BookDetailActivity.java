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
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.taotao.wanxiang.R;
import com.taotao.wanxiang.glass.GlassBar;
import com.taotao.wanxiang.glass.GlassHelper;
import com.taotao.wanxiang.glass.blur.BlurTarget;
import com.taotao.wanxiang.data.Book;
import com.taotao.wanxiang.data.BookDao;
import com.taotao.wanxiang.data.Chapter;
import com.taotao.wanxiang.data.DownloadedStore;
import com.taotao.wanxiang.data.ReadingStats;
import com.taotao.wanxiang.data.ReadingStatsDao;
import com.taotao.wanxiang.data.SourceDao;
import com.taotao.wanxiang.reader.ReaderActivity;
import com.taotao.wanxiang.source.BookDetail;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.source.SearchBook;
import com.taotao.wanxiang.source.SourceChanger;
import com.taotao.wanxiang.source.SourceEngine;
import com.taotao.wanxiang.source.SourceSwitchHelper;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;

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
    private Book shelfBook;
    private TextView sourceChip;
    private LinearLayout tagRow;
    private View progressFill;
    private FrameLayout progressBar;
    private TextView progressLine;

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
        root.setBackground(Widgets.fogBackground(this, name.isEmpty() ? "书籍" : name));

        ScrollView scroll = new ScrollView(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padH = Dimen.dp(this, Design.SPACE_PAGE);
        content.setPadding(padH, Dimen.dp(this, Design.SPACE_ITEM), padH, Dimen.dp(this, 160));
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
        back.setContentDescription("返回");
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
        head.addView(cover, new LinearLayout.LayoutParams(Dimen.dp(this, 104), Dimen.dp(this, 139)));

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
        readTimeLine = infoLine("");
        readTimeLine.setVisibility(View.GONE);
        info.addView(readTimeLine);
        dlStatus = infoLine("");
        dlStatus.setVisibility(View.GONE);
        info.addView(dlStatus);
        head.addView(info, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        content.addView(head);

        sourceChip = Widgets.chip(this, "在线书源", true);
        sourceChip.setClickable(true);
        sourceChip.setFocusable(true);
        sourceChip.setOnClickListener(v -> onChangeSourceClicked());
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chipLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        content.addView(sourceChip, chipLp);

        LinearLayout infoCard = Widgets.groupCard(this);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        content.addView(infoCard, cardLp);
        LinearLayout cardIn = new LinearLayout(this);
        cardIn.setOrientation(LinearLayout.VERTICAL);
        cardIn.setPadding(Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_ITEM),
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_ITEM));
        infoCard.addView(cardIn);
        progressLine = Widgets.text(this, "尚未开始阅读", Design.TEXT_SUB,
                Design.textSecondary, false);
        progressLine.setSingleLine(true);
        progressLine.setEllipsize(android.text.TextUtils.TruncateAt.END);
        cardIn.addView(progressLine);
        progressBar = new FrameLayout(this);
        progressBar.setBackground(Widgets.roundedBg(Design.surfaceAlt, 100, this));
        progressFill = new View(this);
        progressFill.setBackground(Widgets.roundedBg(Design.accent, 100, this));
        progressBar.addView(progressFill, new FrameLayout.LayoutParams(0,
                FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Dimen.dp(this, 4));
        progressLp.topMargin = Dimen.dp(this, Design.SPACE_SM);
        cardIn.addView(progressBar, progressLp);
        progressBar.setVisibility(View.GONE);

        tagRow = new LinearLayout(this);
        tagRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tagLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        tagRow.setVisibility(View.GONE);
        content.addView(tagRow, tagLp);

        TextView introTitle = Widgets.sectionTitle(this, "简介");
        LinearLayout.LayoutParams itlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        itlp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(introTitle, itlp);
        introText = Widgets.text(this, intro.isEmpty() ? "正在加载详情…" : intro,
                Design.TEXT_BODY, Design.textPrimary, false);
        introText.setLineSpacing(0, 1.45f);
        LinearLayout.LayoutParams inlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        inlp.topMargin = Dimen.dp(this, Design.SPACE_SM);
        content.addView(introText, inlp);

        final GlassBar bottomBar = GlassBar.createReaderBar(this, blurTarget, Design.dark);
        LinearLayout bottomIn = new LinearLayout(this);
        bottomIn.setOrientation(LinearLayout.VERTICAL);
        bottomIn.setPadding(Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_ITEM),
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_ITEM));
        readBtn = Widgets.primaryButton(this, "开始阅读");
        readBtn.setOnClickListener(v -> addToShelf(true));
        bottomIn.addView(readBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout capsuleRow = new LinearLayout(this);
        capsuleRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams capsuleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        capsuleLp.topMargin = Dimen.dp(this, Design.SPACE_SM);
        bottomIn.addView(capsuleRow, capsuleLp);
        addBtn = Widgets.ghostButton(this, "加入书架");
        addBtn.setOnClickListener(v -> addToShelf(false));
        changeBtn = Widgets.ghostButton(this, "换源");
        changeBtn.setOnClickListener(v -> onChangeSourceClicked());
        dlBtn = Widgets.ghostButton(this, "下载整本");
        dlBtn.setOnClickListener(v -> onDownloadClicked());

        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        b2.leftMargin = Dimen.dp(this, 8);
        LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        b3.leftMargin = Dimen.dp(this, 8);
        capsuleRow.addView(addBtn, b1);
        capsuleRow.addView(changeBtn, b2);
        capsuleRow.addView(dlBtn, b3);
        bottomBar.addView(bottomIn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        final FrameLayout.LayoutParams botLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        botLp.gravity = Gravity.BOTTOM;
        botLp.setMargins(Dimen.dp(this, Design.SPACE_ITEM), 0,
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, Design.SPACE_SECTION));
        root.addView(bottomBar, botLp);

        WideContent.setContentView(this, root, 720);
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
            content.setPadding(padH, top + Dimen.dp(this, 72), padH,
                    bottom + Dimen.dp(this, 160));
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

    private void renderProgress() {
        if (progressLine == null) return;
        if (shelfBook == null || shelfBook.lastChapterIndex <= 0
                || shelfBook.totalChapters <= 0) {
            progressLine.setText("尚未开始阅读");
            progressBar.setVisibility(View.GONE);
            readBtn.setText("开始阅读");
            return;
        }
        int cur = Math.min(shelfBook.lastChapterIndex + 1, shelfBook.totalChapters);
        progressLine.setText(comicBook
                ? "读到第 " + cur + " 话"
                : "读到第 " + cur + " 章");
        progressBar.setVisibility(View.VISIBLE);
        final int pct = (int) Math.min(100, cur * 100f / shelfBook.totalChapters);
        progressBar.post(() -> {
            int w = progressBar.getWidth() * pct / 100;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) progressFill.getLayoutParams();
            lp.width = Math.max(w, Dimen.dp(this, 6));
            progressFill.setLayoutParams(lp);
        });
        readBtn.setText("继续阅读");
    }

    private void renderTags(String kind) {
        if (tagRow == null) return;
        tagRow.removeAllViews();
        java.util.List<String> tags = new java.util.ArrayList<>();
        if (comicBook) tags.add("漫画");
        if (kind != null) {
            for (String part : kind.split("[,，、/\\s]+")) {
                String t = part.trim();
                if (!t.isEmpty() && !tags.contains(t) && tags.size() < 5) {
                    tags.add(t);
                }
            }
        }
        if (tags.isEmpty()) {
            tagRow.setVisibility(View.GONE);
            return;
        }
        for (int i = 0; i < tags.size(); i++) {
            TextView chip = Widgets.chip(this, tags.get(i), false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = Dimen.dp(this, Design.SPACE_SM);
            tagRow.addView(chip, lp);
        }
        tagRow.setVisibility(View.VISIBLE);
    }

    private void checkShelf() {
        App.io().execute(() -> {
            long found = -1;
            Book foundBook = null;
            for (Book b : bookDao.listAll()) {
                if (b.type == 1 && bookUrl != null && bookUrl.equals(b.bookUrl)
                        && (sourceUrl == null ? b.sourceUrl == null : sourceUrl.equals(b.sourceUrl))) {
                    found = b.id;
                    foundBook = b;
                    break;
                }
            }
            final long f = found;
            final Book fb = foundBook;
            java.util.List<ReadingStats.Segment> segments =
                    f > 0 ? new ReadingStatsDao(this).loadAll() : null;
            final long readSeconds = f > 0
                    ? ReadingStats.bookSeconds(segments, ReadingStats.bookKeyOf(f))
                    : 0;
            final long dailyAvg = segments == null ? 0
                    : ReadingStats.dailyAverageSeconds(segments,
                            ReadingStats.epochDayOfMillis(System.currentTimeMillis(),
                                    java.util.TimeZone.getDefault()), 14);
            App.onMain(() -> {
                if (isFinishing() || isDestroyed()) return;
                shelfBookId = f;
                shelfBook = fb;
                if (f > 0) {
                    addBtn.setText("已在书架");
                    addBtn.setEnabled(false);
                    addBtn.setAlpha(0.55f);
                }
                renderProgress();
                refreshDownloadStatus();
                renderReadTime(readSeconds, dailyAvg);
            });
        });
    }

    private void renderReadTime(long seconds, long dailyAvgSeconds) {
        if (readTimeLine == null) {
            return;
        }
        if (seconds > 0) {
            String text = "已读 " + ReadingStats.formatDuration(seconds);
            if (shelfBook != null) {
                long eta = ReadingStats.etaSeconds(seconds,
                        shelfBook.lastChapterIndex + 1, shelfBook.totalChapters);
                if (eta > 0) {
                    text += " · 预计还需 " + ReadingStats.formatDuration(eta);
                    int days = ReadingStats.etaDays(eta, dailyAvgSeconds);
                    if (days > 0) {
                        text += "，约 " + days + " 天读完";
                    }
                }
            }
            readTimeLine.setText(text);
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
                java.util.List<ReadingStats.Segment> segments =
                        new ReadingStatsDao(this).loadAll();
                long seconds = ReadingStats.bookSeconds(segments,
                        ReadingStats.bookKeyOf(id));
                long dailyAvg = ReadingStats.dailyAverageSeconds(segments,
                        ReadingStats.epochDayOfMillis(System.currentTimeMillis(),
                                java.util.TimeZone.getDefault()), 14);
                App.onMain(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        renderReadTime(seconds, dailyAvg);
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
                        java.util.List<com.taotao.wanxiang.source.TocItem> toc =
                                SourceEngine.fetchToc(src, d.bookUrl, t);
                        tocCount = toc == null ? -1 : toc.size();
                    } catch (Exception ignored) {
                        tocCount = -1;
                    }
                }
                final int fTocCount = tocCount;
                final String fKind = d.kind == null ? "" : d.kind.trim();
                final String fSourceName = src.bookSourceName == null
                        ? "" : src.bookSourceName.trim();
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
                    if (!fSourceName.isEmpty()) {
                        sourceChip.setText(fSourceName);
                    }
                    renderTags(fKind);
                    renderProgress();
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
        addBtn.setAlpha(0.55f);
        readBtn.setAlpha(0.55f);
        dlBtn.setAlpha(0.55f);
        changeBtn.setAlpha(0.55f);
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
                            addBtn.setEnabled(false);
                            addBtn.setAlpha(0.55f);
                            readBtn.setEnabled(true);
                            readBtn.setAlpha(1f);
                            dlBtn.setEnabled(true);
                            dlBtn.setAlpha(1f);
                            changeBtn.setEnabled(true);
                            changeBtn.setAlpha(1f);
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
                        addBtn.setAlpha(1f);
                        readBtn.setEnabled(true);
                        readBtn.setAlpha(1f);
                        dlBtn.setEnabled(true);
                        dlBtn.setAlpha(1f);
                        changeBtn.setEnabled(true);
                        changeBtn.setAlpha(1f);
                        pendingDownload = false;
                        Widgets.toast(this, "加入书架失败，请重试");
                        return;
                    }
                    shelfBookId = id;
                    shelfBook = b;
                    renderProgress();
                    addBtn.setText("已在书架");
                    addBtn.setEnabled(false);
                    addBtn.setAlpha(0.55f);
                    readBtn.setEnabled(true);
                    readBtn.setAlpha(1f);
                    dlBtn.setEnabled(true);
                    dlBtn.setAlpha(1f);
                    changeBtn.setEnabled(true);
                    changeBtn.setAlpha(1f);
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
                    addBtn.setAlpha(1f);
                    readBtn.setEnabled(true);
                    readBtn.setAlpha(1f);
                    dlBtn.setEnabled(true);
                    dlBtn.setAlpha(1f);
                    changeBtn.setEnabled(true);
                    changeBtn.setAlpha(1f);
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
                    shelfBook = r.book;
                    sourceChip.setText(r.sourceName);
                    renderProgress();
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
                        Widgets.toast(this, "换源失败：" + com.taotao.wanxiang.util.FriendlyError.of(e));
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
                    dlStatus.setText(dlStatus.getContext().getString(R.string.download_complete,
                            m.total, unit));
                } else if (m.status == DownloadedStore.STATUS_DOWNLOADING) {
                    dlStatus.setText(dlStatus.getContext().getString(R.string.download_active,
                            m.done, m.total, unit));
                } else {
                    dlStatus.setText(dlStatus.getContext().getString(R.string.download_done,
                            m.done, m.total, unit));
                }
            });
        });
    }

    }
