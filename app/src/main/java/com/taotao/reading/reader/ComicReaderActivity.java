package com.taotao.reading.reader;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.taotao.reading.data.Book;
import com.taotao.reading.data.BookDao;
import com.taotao.reading.data.Chapter;
import com.taotao.reading.data.ComicImageLoader;
import com.taotao.reading.data.ContentCache;
import com.taotao.reading.data.DownloadedStore;
import com.taotao.reading.data.ReadingStats;
import com.taotao.reading.data.ReadingTimeTracker;
import com.taotao.reading.data.SourceDao;
import com.taotao.reading.glass.GlassBar;
import com.taotao.reading.glass.GlassHelper;
import com.taotao.reading.glass.blur.BlurTarget;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.ComicHealPolicy;
import com.taotao.reading.source.ComicPages;
import com.taotao.reading.source.ComicSourceHealer;
import com.taotao.reading.source.SearchBook;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.source.TocItem;
import com.taotao.reading.ui.Design;
import com.taotao.reading.ui.GlassDialog;
import com.taotao.reading.ui.Widgets;
import com.taotao.reading.util.App;
import com.taotao.reading.util.FriendlyError;
import com.taotao.reading.util.Prefs;

import java.util.ArrayList;
import java.util.List;

public class ComicReaderActivity extends Activity {

    private static final int MODE_SCROLL = 0;

    private static final int MODE_PAGE = 1;
    private static final String PREF_MODE = "comic_reader_mode";

    private long bookId;
    private Book book;
    private ReadingTimeTracker readingTracker;
    private BookDao bookDao;
    private ContentCache contentCache;
    private DownloadedStore downloadedStore;

    private List<Chapter> chapters = new ArrayList<>();
    private int chapterIndex;
    private List<String> pageUrls = new ArrayList<>();
    private volatile int loadSeq;

    private Object imageOwner = new Object();

    private final ProgressCoalescer progressSaver =
            new ProgressCoalescer(r -> App.io().execute(r));
    private GlassDialog.Handle tocDialog;

    private boolean chapterFromDownload;
    private volatile boolean healTriedForChapter;
    private final java.util.Set<Integer> pagedFailedPages = new java.util.HashSet<>();

    private int mode = MODE_SCROLL;
    private int currentPage;
    private boolean menuVisible;
    private boolean destroyed;
    private boolean userScrolled;
    private boolean restorePending;
    private ComicProgress.Pos restorePos;

    private BlurTarget blurTarget;
    private ScrollView scrollView;
    private LinearLayout pageList;
    private FrameLayout pageBox;
    private ImageView pageImage;
    private TextView pageIndicator;
    private GlassBar topBar;
    private GlassBar bottomBar;
    private TextView chapterTv;
    private TextView modeBtn;
    private ProgressBar loadingBar;
    private LinearLayout errorBox;
    private TextView errorTv;

    private final List<PageSlot> slots = new ArrayList<>();

    private static class PageSlot {
        FrameLayout box;
        ImageView image;
        TextView label;
        String url;
        int width;
        int height;
        int rawWidth;
        int rawHeight;
        boolean sizeKnown;
        boolean loaded;
        boolean loadRequested;

        boolean failed;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        Design.apply(this);
        bookId = getIntent() != null ? getIntent().getLongExtra("bookId", -1) : -1;
        if (bookId < 0) {
            Widgets.toast(this, "书籍无效");
            finish();
            return;
        }
        bookDao = new BookDao(this);
        contentCache = new ContentCache(this);
        downloadedStore = new DownloadedStore(this);
        book = bookDao.get(bookId);
        if (book == null) {
            Widgets.toast(this, "书籍不存在");
            finish();
            return;
        }
        readingTracker = new ReadingTimeTracker(this, bookId, book.name, ReadingStats.TYPE_COMIC);
        mode = Prefs.getInt(this, PREF_MODE, MODE_SCROLL);
        buildUi();
        hideSystemBars();
        loadBook();
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private boolean alive() {
        return !destroyed && !isFinishing();
    }

    private TextView btn(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);

        t.setSingleLine(true);
        t.setMaxLines(1);
        t.setPadding(dp(Design.SPACE_XS), dp(Design.SPACE_SM),
                dp(Design.SPACE_XS), dp(Design.SPACE_SM));
        t.setTextColor(0xFFEDEDED);

        GlassHelper.applyGlassTextShadow(t, true);
        t.setClickable(true);
        return t;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        blurTarget = new BlurTarget(this);
        root.addView(blurTarget, new FrameLayout.LayoutParams(-1, -1));

        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        pageList = new LinearLayout(this);
        pageList.setOrientation(LinearLayout.VERTICAL);
        pageList.setBackgroundColor(Color.BLACK);
        scrollView.addView(pageList, new FrameLayout.LayoutParams(-1, -2));
        scrollView.setOnScrollChangeListener((v, sx, sy, osx, osy) -> {
            if (readingTracker != null) readingTracker.onInteraction();
            if (mode == MODE_SCROLL) {
                onScrollSettled(sy, true);
            }
        });

        final android.view.GestureDetector tapDetector = new android.view.GestureDetector(this,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onSingleTapUp(MotionEvent e) {
                        float x = e.getX();
                        int width = scrollView.getWidth();
                        if (x > width / 3f && x < width * 2f / 3f) {
                            toggleMenu();
                        }
                        return false;
                    }
                });
        scrollView.setOnTouchListener((v, e) -> {
            tapDetector.onTouchEvent(e);
            if (e.getAction() == MotionEvent.ACTION_MOVE) {
                userScrolled = true;
            }
            return false;
        });
        blurTarget.addView(scrollView, new FrameLayout.LayoutParams(-1, -1));

        pageBox = new FrameLayout(this);
        pageBox.setBackgroundColor(Color.BLACK);
        pageImage = new ImageView(this);
        pageImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pageBox.addView(pageImage, new FrameLayout.LayoutParams(-1, -1));
        final android.view.GestureDetector pageGesture = new android.view.GestureDetector(this,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(MotionEvent e) {

                        return true;
                    }

                    @Override
                    public boolean onSingleTapUp(MotionEvent e) {
                        float x = e.getX();
                        int width = pageBox.getWidth();
                        if (x < width / 3f) {
                            turnPage(-1);
                        } else if (x > width * 2f / 3f) {
                            turnPage(1);
                        } else {
                            toggleMenu();
                        }
                        return true;
                    }

                    @Override
                    public boolean onFling(MotionEvent e1, MotionEvent e2,
                                           float vx, float vy) {
                        if (e1 == null || e2 == null) {
                            return false;
                        }
                        float dx = e2.getX() - e1.getX();
                        if (Math.abs(dx) > dp(48) && Math.abs(vx) > 200) {
                            turnPage(dx < 0 ? 1 : -1);
                            return true;
                        }
                        return false;
                    }
                });
        pageBox.setOnTouchListener((v, e) -> pageGesture.onTouchEvent(e));
        pageBox.setVisibility(View.GONE);
        blurTarget.addView(pageBox, new FrameLayout.LayoutParams(-1, -1));

        topBar = GlassBar.createReaderBar(this, blurTarget, true);
        LinearLayout topIn = new LinearLayout(this);
        topIn.setOrientation(LinearLayout.HORIZONTAL);
        topIn.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = btn("←");
        back.setOnClickListener(v -> finish());
        topIn.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView titleTv = new TextView(this);
        titleTv.setText(book.name == null ? "" : book.name);
        titleTv.setTextSize(16);
        titleTv.setTextColor(0xFFEDEDED);
        GlassHelper.applyGlassTextShadow(titleTv, true);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        chapterTv = new TextView(this);
        chapterTv.setTextSize(12);
        chapterTv.setTextColor(0xFFBDBDBD);
        GlassHelper.applyGlassTextShadow(chapterTv, true);
        chapterTv.setSingleLine(true);
        chapterTv.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(titleTv);
        titles.addView(chapterTv);
        topIn.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        pageIndicator = new TextView(this);
        pageIndicator.setTextSize(12);
        pageIndicator.setTextColor(0xFFBDBDBD);
        GlassHelper.applyGlassTextShadow(pageIndicator, true);
        topIn.addView(pageIndicator);
        topBar.addView(topIn, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        tp.setMargins(dp(Design.SPACE_ITEM), dp(Design.SPACE_SM), dp(Design.SPACE_ITEM), 0);
        root.addView(topBar, tp);

        bottomBar = GlassBar.createReaderBar(this, blurTarget, true);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView prevB = btn("上一话");
        TextView tocB = btn("目录");
        modeBtn = btn(mode == MODE_SCROLL ? "竖读" : "分页");
        TextView nextB = btn("下一话");
        prevB.setOnClickListener(v -> prevChapter());
        nextB.setOnClickListener(v -> nextChapter());
        tocB.setOnClickListener(v -> showToc());
        modeBtn.setOnClickListener(v -> toggleMode());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        row.addView(prevB, lp);
        row.addView(tocB, lp);
        row.addView(modeBtn, lp);
        row.addView(nextB, lp);
        bottomBar.addView(row, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        bp.setMargins(dp(Design.SPACE_ITEM), 0, dp(Design.SPACE_ITEM), dp(Design.SPACE_SECTION));
        root.addView(bottomBar, bp);

        loadingBar = new ProgressBar(this);
        loadingBar.setVisibility(View.GONE);
        root.addView(loadingBar, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        errorBox = new LinearLayout(this);
        errorBox.setOrientation(LinearLayout.VERTICAL);
        errorBox.setGravity(Gravity.CENTER);
        errorBox.setBackgroundColor(0xFF111111);
        errorBox.setPadding(dp(32), dp(16), dp(32), dp(16));
        errorTv = new TextView(this);
        errorTv.setText("加载失败");
        errorTv.setTextSize(15);
        errorTv.setTextColor(0xFFEDEDED);
        errorTv.setGravity(Gravity.CENTER);
        errorBox.addView(errorTv, new LinearLayout.LayoutParams(-1, -2));
        TextView retry = btn("点击重试");
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
        rlp.topMargin = dp(18);
        errorBox.addView(retry, rlp);
        errorBox.setVisibility(View.GONE);
        errorBox.setOnClickListener(v -> {
            if (chapters.isEmpty()) loadBook(); else loadChapter(chapterIndex);
        });
        root.addView(errorBox, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        topBar.setVisibility(View.GONE);
        bottomBar.setVisibility(View.GONE);
        setContentView(root);

        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int top = Build.VERSION.SDK_INT >= 30
                    ? insets.getInsets(WindowInsets.Type.statusBars()).top
                    : insets.getSystemWindowInsetTop();
            FrameLayout.LayoutParams params =
                    (FrameLayout.LayoutParams) topBar.getLayoutParams();
            params.topMargin = top + dp(Design.SPACE_SM);
            topBar.setLayoutParams(params);
            return insets;
        });
        root.requestApplyInsets();
    }

    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                getWindow().getInsetsController().hide(android.view.WindowInsets.Type.systemBars());
                getWindow().setDecorFitsSystemWindows(false);
            } catch (Exception ignored) {
            }
        }
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void showSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                getWindow().getInsetsController().show(android.view.WindowInsets.Type.systemBars());
            } catch (Exception ignored) {
            }
        }
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private void toggleMenu() {
        menuVisible = !menuVisible;
        if (menuVisible) {
            showSystemBars();
        } else {
            hideSystemBars();
        }
        topBar.setVisibility(menuVisible ? View.VISIBLE : View.GONE);
        bottomBar.setVisibility(menuVisible ? View.VISIBLE : View.GONE);
    }

    private void setLoading(boolean on) {
        if (loadingBar != null) {
            loadingBar.setVisibility(on ? View.VISIBLE : View.GONE);
        }
        if (on) {
            errorBox.setVisibility(View.GONE);
        }
    }

    private void showError(String msg) {
        if (!alive()) {
            return;
        }
        setLoading(false);
        errorTv.setText(msg);
        errorBox.setVisibility(View.VISIBLE);
    }

    private void loadBook() {
        chapterIndex = Math.max(0, book.lastChapterIndex);
        final int resumeChapter = chapterIndex;
        setLoading(true);
        App.io().execute(() -> {
            try {
                List<Chapter> list = bookDao.chapters(bookId);
                if (list == null || list.isEmpty()) {
                    list = fetchOnlineToc();
                    if (!list.isEmpty()) {
                        bookDao.saveChapters(bookId, list);
                    }
                }
                final List<Chapter> fl = list == null ? new ArrayList<>() : list;
                App.onMain(() -> {
                    if (!alive()) {
                        return;
                    }
                    chapters = fl;
                    if (chapters.isEmpty()) {
                        showError("没有可读章节");
                        return;
                    }
                    chapterIndex = Math.min(resumeChapter, chapters.size() - 1);
                    loadChapter(chapterIndex);
                });
            } catch (final Exception e) {
                App.onMain(() -> {
                    if (alive()) {
                        showError("加载失败：" + FriendlyError.of(e));
                    }
                });
            }
        });
    }

    private List<Chapter> fetchOnlineToc() throws Exception {
        SourceDao.SourceRow row = book.sourceUrl == null
                ? null : new SourceDao(this).getByUrl(book.sourceUrl);
        if (row == null || row.rawJson == null) {
            throw new Exception("书源不存在");
        }
        BookSource src = BookSource.parse(row.rawJson);
        String tocUrl = book.tocUrl != null ? book.tocUrl : book.bookUrl;

        SearchBook sb = new SearchBook();
        sb.name = book.name;
        sb.author = book.author;
        sb.bookUrl = book.bookUrl;
        sb.tocUrl = tocUrl;
        sb.sourceUrl = book.sourceUrl;
        tocUrl = SourceEngine.resolveTocUrl(src, sb, tocUrl);
        List<TocItem> items = SourceEngine.fetchToc(src, book.bookUrl, tocUrl);
        List<Chapter> out = new ArrayList<>();
        if (items != null) {
            for (int i = 0; i < items.size(); i++) {
                Chapter c = new Chapter();
                c.bookId = bookId;
                c.index = i;
                c.title = items.get(i).title;
                c.url = items.get(i).url;
                out.add(c);
            }
        }
        return out;
    }

    private void loadChapter(final int idx) {
        loadChapter(idx, null);
    }

    private void loadChapter(final int idx, final ComicProgress.Pos startPos) {
        if (chapters.isEmpty() || idx < 0 || idx >= chapters.size()) {
            return;
        }
        chapterIndex = idx;
        final int seq = ++loadSeq;
        ComicImageLoader.cancelOwner(imageOwner);
        imageOwner = new Object();
        final Chapter ch = chapters.get(idx);
        final String cacheKey = ch.url == null ? null : ContentCache.key(
                ContentCache.scope("comic", bookId, book.sourceUrl), ch.url);
        if (chapterTv != null) {
            chapterTv.setText(ch.title == null ? "" : ch.title);
        }

        restorePos = startPos != null ? startPos : ComicProgress.decode(
                Prefs.getString(this, posKey(idx), ""));
        restorePending = true;
        userScrolled = false;
        healTriedForChapter = false;
        setLoading(true);
        App.io().execute(() -> {
            try {

                String dlText = downloadedStore.get(bookId, idx);
                final boolean fromDownload = dlText != null && !dlText.isEmpty();
                String listText = fromDownload ? dlText
                        : (cacheKey == null ? null : contentCache.get(cacheKey));
                List<String> urls = ComicPages.splitImages(listText);
                if (urls.isEmpty()) {
                    SourceDao.SourceRow row = book.sourceUrl == null
                            ? null : new SourceDao(ComicReaderActivity.this)
                            .getByUrl(book.sourceUrl);
                    if (row == null || row.rawJson == null) {
                        throw new Exception("书源不存在");
                    }
                    BookSource src = BookSource.parse(row.rawJson);
                    urls = SourceEngine.fetchComicImages(src, book.bookUrl, ch.url);

                    if (cacheKey != null && seq == loadSeq) {
                        contentCache.put(cacheKey, ComicPages.joinImages(urls));
                    }
                }
                final List<String> fUrls = urls;
                App.onMain(() -> {
                    if (alive() && seq == loadSeq) {
                        chapterFromDownload = fromDownload;
                        setLoading(false);
                        showChapter(fUrls);
                    }
                });
            } catch (final Exception e) {

                final ComicSourceHealer.Result healed = tryHeal(idx, seq);
                App.onMain(() -> {
                    if (!alive() || seq != loadSeq) {
                        return;
                    }
                    if (healed != null) {
                        applyHealResult(healed);
                    } else {
                        showError("本话加载失败：" + FriendlyError.of(e));
                    }
                });
            }
        });
    }

    private ComicSourceHealer.Result tryHeal(int idx, int seq) {

        if (seq != loadSeq || healTriedForChapter) {
            return null;
        }
        healTriedForChapter = true;
        try {
            return ComicSourceHealer.heal(this, book, chapters, idx);
        } catch (Exception healErr) {
            return null;
        }
    }

    private void applyHealResult(ComicSourceHealer.Result r) {
        book = r.book;
        chapters = r.chapters;
        chapterIndex = r.chapterIndex;
        healTriedForChapter = true;
        chapterFromDownload = false;
        if (chapterTv != null && chapterIndex >= 0 && chapterIndex < chapters.size()) {
            Chapter c = chapters.get(chapterIndex);
            chapterTv.setText(c.title == null ? "" : c.title);
        }
        restorePos = new ComicProgress.Pos(0, 0f);
        restorePending = true;
        userScrolled = false;
        ComicImageLoader.cancelOwner(imageOwner);
        imageOwner = new Object();
        setLoading(false);
        Widgets.toast(this, "原书源读取失败，已自动换到「" + r.sourceName + "」续读");
        showChapter(r.imageUrls);
    }

    private void triggerImageHeal() {
        if (healTriedForChapter || chapterFromDownload) {
            return;
        }
        healTriedForChapter = true;
        final int idx = chapterIndex;
        final int seq = loadSeq;
        final com.taotao.reading.data.Book bookSnap = book;
        final java.util.List<com.taotao.reading.data.Chapter> chaptersSnap = chapters;
        setLoading(true);
        App.io().execute(() -> {
            ComicSourceHealer.Result healed = null;
            try {
                healed = ComicSourceHealer.heal(this, bookSnap, chaptersSnap, idx);
            } catch (Exception ignored) {

            }
            final ComicSourceHealer.Result fr = healed;
            App.onMain(() -> {

                if (!alive() || seq != loadSeq) {
                    if (alive()) setLoading(false);
                    return;
                }
                setLoading(false);
                if (fr != null) {
                    applyHealResult(fr);
                } else {
                    Widgets.toast(this, "本话多张图片加载失败，自动换源也没找到可用的源");
                }
            });
        });
    }

    private void evaluateChapterImageHealth() {
        if (healTriedForChapter || chapterFromDownload || slots.isEmpty()) {
            return;
        }
        int resolved = 0;
        int failed = 0;
        for (PageSlot s : slots) {
            if (s.loaded) {
                resolved++;
            } else if (s.failed) {
                resolved++;
                failed++;
            }
        }

        if (resolved >= slots.size()) {
            if (ComicHealPolicy.shouldHealChapter(slots.size(), failed)) {
                triggerImageHeal();
            }
        } else if (resolved >= 6 && failed >= 3
                && ComicHealPolicy.shouldHealChapter(resolved, failed)) {
            triggerImageHeal();
        }
    }

    private String posKey(int chapterIdx) {
        return "comic_pos_" + bookId + "_" + chapterIdx;
    }

    private void showChapter(List<String> urls) {
        if (urls == null || urls.isEmpty()) {

            setLoading(false);
            showError("本话没有可读的图片（源站未返回内容）");
            return;
        }
        errorBox.setVisibility(View.GONE);
        pagedFailedPages.clear();
        pageUrls = urls == null ? new ArrayList<>() : urls;
        currentPage = restorePos != null ? Math.min(restorePos.page,
                Math.max(0, pageUrls.size() - 1)) : 0;
        buildPageViews();
        applyModeVisibility();
        if (mode == MODE_PAGE) {
            restorePending = false;
            showPagedImage(currentPage);
        } else {

            if (currentPage > 0 && currentPage < pageUrls.size()) {
                final int seq = loadSeq;
                ComicImageLoader.loadSize(this, pageUrls.get(currentPage), imageOwner,
                        (url, wdt, hgt) -> {
                            if (alive() && seq == loadSeq && restorePending && !userScrolled) {
                                scrollToRestorePos();
                            }
                        });
            }
            scrollView.post(() -> {
                if (alive() && restorePending && !userScrolled) {
                    scrollToRestorePos();
                }
            });

            scrollView.getViewTreeObserver().addOnGlobalLayoutListener(
                    new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override
                        public void onGlobalLayout() {
                            scrollView.getViewTreeObserver()
                                    .removeOnGlobalLayoutListener(this);
                            if (alive() && restorePending && !userScrolled) {
                                scrollToRestorePos();
                            }
                        }
                    });
        }
        prefetchAround(currentPage);
        updateIndicator();
        saveProgress();
    }

    private void buildPageViews() {
        pageList.removeAllViews();
        slots.clear();
        int width = contentWidth();
        for (int i = 0; i < pageUrls.size(); i++) {
            final int pageIdx = i;
            final String url = pageUrls.get(i);
            PageSlot slot = new PageSlot();
            slot.url = url;
            slot.width = width;
            slot.height = width * 4 / 3;
            slot.box = new FrameLayout(this);
            slot.box.setBackgroundColor(0xFF1A1A1A);
            slot.image = new ImageView(this);
            slot.image.setScaleType(ImageView.ScaleType.FIT_XY);
            slot.box.addView(slot.image, new FrameLayout.LayoutParams(-1, -1));
            slot.label = new TextView(this);
            slot.label.setText(String.valueOf(i + 1));
            slot.label.setTextSize(12);
            slot.label.setTextColor(0xFF888888);
            slot.label.setGravity(Gravity.CENTER);
            slot.box.addView(slot.label, new FrameLayout.LayoutParams(-1, -1));

            int[] known = ComicImageLoader.peekSize(url);
            if (known != null && known[0] > 0 && known[1] > 0) {
                slot.sizeKnown = true;
                slot.rawWidth = known[0];
                slot.rawHeight = known[1];
                slot.height = clampSlotHeight((long) width * known[1] / known[0]);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, slot.height);
            pageList.addView(slot.box, lp);
            slots.add(slot);
        }

        ensureSlotWindow(currentPage);

        if (chapterIndex + 1 < chapters.size()) {
            TextView footer = btn("下一话 →");
            footer.setTextColor(0xFFBDBDBD);
            footer.setOnClickListener(v -> nextChapter());
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, dp(64));
            pageList.addView(footer, flp);
        }
    }

    private void ensureSlotWindow(int center) {
        if (mode != MODE_SCROLL) return;
        int from = Math.max(0, center - 2);
        int to = Math.min(slots.size() - 1, center + 6);
        for (int i = from; i <= to; i++) {
            ensureSlot(slots.get(i));
        }
    }

    private void ensureSlot(final PageSlot slot) {
        if (slot.loaded || slot.loadRequested) return;
        slot.loadRequested = true;
        final int seq = loadSeq;
        if (slot.sizeKnown) {
            loadSlotBitmap(slot, seq);
            return;
        }
        ComicImageLoader.loadSize(this, slot.url, imageOwner, (u, wdt, hgt) -> {
            if (!alive() || seq != loadSeq) return;
            if (wdt > 0 && hgt > 0) {
                slot.sizeKnown = true;
                slot.rawWidth = wdt;
                slot.rawHeight = hgt;
                int h = clampSlotHeight((long) slot.width * hgt / wdt);
                if (h != slot.height) {
                    slot.height = h;
                    LinearLayout.LayoutParams p =
                            (LinearLayout.LayoutParams) slot.box.getLayoutParams();
                    if (p != null) {
                        p.height = h;
                        slot.box.setLayoutParams(p);
                    }
                }
            }
            loadSlotBitmap(slot, seq);
        });
    }

    private void loadSlotBitmap(final PageSlot slot, final int seq) {
        ComicImageLoader.load(this, slot.url, slot.width, imageOwner, new ComicImageLoader.Callback() {
            @Override
            public void onLoaded(String url, Bitmap bitmap) {
                if (!alive() || bitmap == null || seq != loadSeq) {
                    return;
                }
                slot.rawWidth = bitmap.getWidth();
                slot.rawHeight = bitmap.getHeight();
                slot.loaded = true;
                slot.failed = false;

                evaluateChapterImageHealth();
                slot.image.setImageBitmap(bitmap);
                slot.label.setVisibility(View.GONE);

                int h = clampSlotHeight((long) slot.width * bitmap.getHeight()
                        / Math.max(1, bitmap.getWidth()));
                if (Math.abs(h - slot.height) > 2) {
                    slot.height = h;
                    LinearLayout.LayoutParams p =
                            (LinearLayout.LayoutParams) slot.box.getLayoutParams();
                    if (p != null) {
                        p.height = h;
                        slot.box.setLayoutParams(p);
                    }
                }
            }

            @Override
            public void onFailed(String url) {
                if (!alive() || seq != loadSeq) {
                    return;
                }
                slot.failed = true;
                slot.loadRequested = false;
                slot.label.setText("加载失败，点击重试");
                slot.box.setOnClickListener(v -> {
                    slot.label.setText("…");
                    ensureSlot(slot);
                });

                evaluateChapterImageHealth();
            }
        });
    }

    private int clampSlotHeight(long h) {
        long max = (long) getResources().getDisplayMetrics().heightPixels * 20;
        return (int) Math.max(1, Math.min(h, Math.max(1, max)));
    }

    private int contentWidth() {
        int w = getResources().getDisplayMetrics().widthPixels;
        return Math.max(1, w);
    }

    private void applyModeVisibility() {
        scrollView.setVisibility(mode == MODE_SCROLL ? View.VISIBLE : View.GONE);
        pageBox.setVisibility(mode == MODE_PAGE ? View.VISIBLE : View.GONE);
        if (modeBtn != null) {
            modeBtn.setText(mode == MODE_SCROLL ? "竖读" : "分页");
        }
    }

    private void toggleMode() {

        if (mode == MODE_SCROLL) {
            currentPage = computeCurrentPage(scrollView.getScrollY());
        }
        mode = mode == MODE_SCROLL ? MODE_PAGE : MODE_SCROLL;
        Prefs.putInt(this, PREF_MODE, mode);
        restorePending = false;
        applyModeVisibility();
        if (mode == MODE_PAGE) {
            showPagedImage(currentPage);
        } else {
            ensureSlotWindow(currentPage);
            scrollView.post(() -> scrollToPage(currentPage, 0f));
        }
        updateIndicator();
        saveProgress();
    }

    private void turnPage(int delta) {
        int target = currentPage + delta;
        if (target < 0) {
            if (chapterIndex > 0) {
                Widgets.toast(this, "已是本话第一页");
            }
            return;
        }
        if (target >= pageUrls.size()) {
            if (chapterIndex + 1 < chapters.size()) {
                nextChapter();
            } else {
                Widgets.toast(this, "已是最后一页");
            }
            return;
        }
        currentPage = target;
        showPagedImage(currentPage);
        prefetchAround(currentPage);
        updateIndicator();
        saveProgress();
    }

    private void showPagedImage(final int page) {
        if (page < 0 || page >= pageUrls.size()) {
            return;
        }
        final String url = pageUrls.get(page);
        final int seq = loadSeq;
        pageImage.setImageBitmap(null);
        ComicImageLoader.load(this, url, contentWidth(), imageOwner, new ComicImageLoader.Callback() {

            private boolean stale() {
                return seq != loadSeq || page >= pageUrls.size()
                        || !url.equals(pageUrls.get(page));
            }

            @Override
            public void onLoaded(String u, Bitmap bitmap) {
                if (!alive() || stale()) {
                    return;
                }
                pagedFailedPages.remove(page);
                if (page == currentPage && mode == MODE_PAGE) {
                    pageImage.setImageBitmap(bitmap);
                }
            }

            @Override
            public void onFailed(String u) {
                if (!alive() || stale()) {
                    return;
                }

                pagedFailedPages.add(page);
                if (ComicHealPolicy.shouldHealPaged(pagedFailedPages.size())
                        && !healTriedForChapter && !chapterFromDownload) {
                    triggerImageHeal();
                    return;
                }
                if (page == currentPage && mode == MODE_PAGE) {
                    Widgets.toast(ComicReaderActivity.this, "本页加载失败");
                }
            }
        });
    }

    private int computeCurrentPage(int scrollY) {
        if (slots.isEmpty()) {
            return 0;
        }
        int mid = scrollY + scrollView.getHeight() / 2;
        int acc = 0;
        for (int i = 0; i < slots.size(); i++) {
            acc += slots.get(i).height;
            if (mid < acc) {
                return i;
            }
        }
        return slots.size() - 1;
    }

    private void onScrollSettled(int scrollY, boolean fromUser) {
        int p = computeCurrentPage(scrollY);
        if (p != currentPage) {
            currentPage = p;
            prefetchAround(p);
            updateIndicator();
        }
        ensureSlotWindow(p);
        saveProgress();
    }

    private void scrollToPage(int page, float ratio) {
        if (page < 0 || page >= slots.size()) {
            return;
        }
        int acc = 0;
        for (int i = 0; i < page; i++) {
            acc += slots.get(i).height;
        }
        acc += (int) (slots.get(page).height * ratio);
        scrollView.scrollTo(0, acc);
    }

    private void scrollToRestorePos() {
        if (restorePos == null) {
            restorePending = false;
            return;
        }
        scrollToPage(Math.min(restorePos.page, Math.max(0, slots.size() - 1)),
                restorePos.ratio);

        if (restorePos.page > 0 && scrollView.getScrollY() == 0) {
            int total = 0;
            for (PageSlot s : slots) {
                total += s.height;
            }
            if (total > scrollView.getHeight()) {
                return;
            }
        }
        restorePending = false;
    }

    private void prefetchAround(int page) {
        for (int i = page + 1; i <= page + 3 && i < pageUrls.size(); i++) {
            ComicImageLoader.prefetch(this, pageUrls.get(i), imageOwner);
        }
        if (page - 1 >= 0) {
            ComicImageLoader.prefetch(this, pageUrls.get(page - 1), imageOwner);
        }
    }

    private void updateIndicator() {
        if (pageIndicator != null) {
            pageIndicator.setText(pageUrls.isEmpty()
                    ? "" : (currentPage + 1) + " / " + pageUrls.size());
        }
    }

    private void saveProgress() {
        if (chapters.isEmpty() || restorePending) {

            return;
        }
        float ratio = 0f;
        if (mode == MODE_SCROLL && currentPage >= 0 && currentPage < slots.size()) {
            int acc = 0;
            for (int i = 0; i < currentPage; i++) {
                acc += slots.get(i).height;
            }
            int h = slots.get(currentPage).height;
            if (h > 0) {
                ratio = Math.max(0f, Math.min(1f,
                        (scrollView.getScrollY() - acc) / (float) h));
            }
        }
        final int ci = chapterIndex;
        final int pg = currentPage;
        final float r = ratio;

        progressSaver.submit(() -> {
            bookDao.updateProgress(bookId, ci, 0);
            Prefs.putString(ComicReaderActivity.this, posKey(ci),
                    ComicProgress.encode(pg, r));
        });
    }

    private void prevChapter() {
        if (chapterIndex <= 0) {
            Widgets.toast(this, "已是第一话");
            return;
        }
        saveProgress();

        loadChapter(chapterIndex - 1, new ComicProgress.Pos(0, 0f));
    }

    private void nextChapter() {
        if (chapterIndex + 1 >= chapters.size()) {
            Widgets.toast(this, "已是最后一话");
            return;
        }
        saveProgress();
        loadChapter(chapterIndex + 1, new ComicProgress.Pos(0, 0f));
    }

    private void showToc() {
        if (chapters.isEmpty()) {
            return;
        }
        String[] items = new String[chapters.size()];
        for (int i = 0; i < chapters.size(); i++) {
            String t = chapters.get(i).title;
            items[i] = (t == null || t.isEmpty()) ? ("第 " + (i + 1) + " 话") : t;
        }
        tocDialog = new GlassDialog.Builder(this)
                .title("目录（共 " + chapters.size() + " 话）")
                .items(items, which -> {
                    if (which != chapterIndex) {
                        saveProgress();
                        loadChapter(which, new ComicProgress.Pos(0, 0f));
                    }
                })
                .show();
        tocDialog.setOnDismissListener(dialog -> {

            if (!menuVisible) {
                hideSystemBars();
            }
        });
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (slots.isEmpty()) return;
        loadSeq++;
        ComicImageLoader.cancelOwner(imageOwner);
        imageOwner = new Object();
        final int page = currentPage;
        float ratio = 0f;
        if (mode == MODE_SCROLL && page >= 0 && page < slots.size()) {
            int acc = 0;
            for (int i = 0; i < page; i++) acc += slots.get(i).height;
            int h = slots.get(page).height;
            if (h > 0) {
                ratio = Math.max(0f, Math.min(1f,
                        (scrollView.getScrollY() - acc) / (float) h));
            }
        }
        final float keepRatio = ratio;
        int width = contentWidth();
        for (PageSlot slot : slots) {
            slot.width = width;
            if (slot.rawWidth > 0 && slot.rawHeight > 0) {
                slot.height = clampSlotHeight((long) width * slot.rawHeight / slot.rawWidth);
            } else if (!slot.sizeKnown) {
                slot.height = width * 4 / 3;
            }
            LinearLayout.LayoutParams p =
                    (LinearLayout.LayoutParams) slot.box.getLayoutParams();
            if (p != null) {
                p.width = width;
                p.height = slot.height;
                slot.box.setLayoutParams(p);
            }
            if (slot.loaded) {
                slot.loaded = false;
                slot.loadRequested = false;
            }
        }
        if (mode == MODE_PAGE) {
            showPagedImage(page);
        } else {
            ensureSlotWindow(page);
            scrollView.post(() -> scrollToPage(page, keepRatio));
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (readingTracker != null) readingTracker.onInteraction();
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (readingTracker != null) readingTracker.onForeground();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (readingTracker != null) readingTracker.onBackground();
        saveProgress();
        progressSaver.flush();
    }

    @Override
    protected void onDestroy() {
        if (readingTracker != null) readingTracker.onBackground();
        destroyed = true;
        saveProgress();
        progressSaver.flush();
        ComicImageLoader.cancelOwner(imageOwner);

        if (tocDialog != null) {
            try { tocDialog.dismiss(); } catch (Exception ignored) {}
            tocDialog = null;
        }
        super.onDestroy();
    }
}
