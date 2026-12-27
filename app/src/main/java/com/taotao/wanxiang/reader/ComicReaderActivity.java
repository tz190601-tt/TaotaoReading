package com.taotao.wanxiang.reader;

import com.taotao.wanxiang.ui.SystemBars;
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

import com.taotao.wanxiang.data.Book;
import com.taotao.wanxiang.data.BookDao;
import com.taotao.wanxiang.data.Chapter;
import com.taotao.wanxiang.data.ComicImageLoader;
import com.taotao.wanxiang.data.ContentCache;
import com.taotao.wanxiang.data.DownloadedStore;
import com.taotao.wanxiang.data.ReadingStats;
import com.taotao.wanxiang.data.ReadingTimeTracker;
import com.taotao.wanxiang.data.SourceDao;
import com.taotao.wanxiang.glass.GlassBar;
import com.taotao.wanxiang.glass.GlassHelper;
import com.taotao.wanxiang.glass.blur.BlurTarget;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.source.ComicHealPolicy;
import com.taotao.wanxiang.source.ComicPages;
import com.taotao.wanxiang.source.ComicSourceHealer;
import com.taotao.wanxiang.source.SearchBook;
import com.taotao.wanxiang.source.SourceEngine;
import com.taotao.wanxiang.source.TocItem;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.GlassDialog;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.FriendlyError;
import com.taotao.wanxiang.util.GuardedFetch;
import com.taotao.wanxiang.util.Prefs;

import java.util.ArrayList;
import java.util.List;

public class ComicReaderActivity extends Activity {

    private static final int MODE_SCROLL = 0;

    private static final int MODE_PAGE = 1;
    private static final int MODE_DUAL = 2;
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
    private GuardedFetch.RequestScope preloadRequest;
    private volatile int preloadedChapter = -1;

    private final ProgressCoalescer progressSaver =
            new ProgressCoalescer(App::persist);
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
    private LinearLayout pageBox;
    private ImageView pageImage;
    private ImageView pageImage2;
    private TextView pageIndicator;
    private GlassBar topBar;
    private GlassBar bottomBar;
    private TextView chapterTv;
    private TextView modeBtn;
    private ProgressBar loadingBar;
    private LinearLayout errorBox;
    private TextView errorTv;

    private final List<PageSlot> slots = new ArrayList<>();
    private ComicPageIndex pageIndex = new ComicPageIndex(0);
    private int windowStart;
    private int windowEnd;
    private int visibleSeq = -1;
    private int resolvedImages;
    private int failedImages;
    private final Runnable delayedProgress = this::saveProgress;
    private GuardedFetch.RequestScope chapterRequest;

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
        int index;
        Object request;

        boolean failed;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        SystemBars.fullscreen(w, false);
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
        mode = ComicPageMode.sanitize(Prefs.getInt(this, PREF_MODE, MODE_SCROLL), dualAllowed());
        buildUi();
        hideSystemBars();
        loadBook();
    }

    private boolean dualAllowed() {
        android.content.res.Configuration cfg = getResources().getConfiguration();
        return cfg.screenWidthDp >= ComicPageMode.DUAL_MIN_WIDTH_DP
                || cfg.smallestScreenWidthDp >= ComicPageMode.DUAL_MIN_WIDTH_DP;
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

        final android.view.GestureDetector tapDetector = new android.view.GestureDetector(this,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onSingleTapUp(MotionEvent e) {
                        float x = e.getX();
                        int width = scrollView.getWidth();
                        if (x > width / 3f && x < width * 2f / 3f) {
                            scrollView.performClick();
                        }
                        return false;
                    }
                });
        scrollView = new ScrollView(this) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                tapDetector.onTouchEvent(event);
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE) userScrolled = true;
                return super.dispatchTouchEvent(event);
            }
        };
        scrollView.setContentDescription(getString(com.taotao.wanxiang.R.string.reader_menu));
        scrollView.setOnClickListener(v -> toggleMenu());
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

        blurTarget.addView(scrollView, new FrameLayout.LayoutParams(-1, -1));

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
                            pageBox.performClick();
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
        pageBox = new LinearLayout(this) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                return pageGesture.onTouchEvent(event);
            }
        };
        pageBox.setContentDescription(getString(com.taotao.wanxiang.R.string.reader_menu));
        pageBox.setOnClickListener(v -> toggleMenu());
        pageBox.setOrientation(LinearLayout.HORIZONTAL);
        pageBox.setBackgroundColor(Color.BLACK);
        pageImage = new ImageView(this);
        pageImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pageBox.addView(pageImage, new LinearLayout.LayoutParams(0, -1, 1f));
        pageImage2 = new ImageView(this);
        pageImage2.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pageImage2.setVisibility(View.GONE);
        pageBox.addView(pageImage2, new LinearLayout.LayoutParams(0, -1, 1f));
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
        modeBtn = btn(ComicPageMode.label(mode));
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
                    : SystemBars.top(insets);
            FrameLayout.LayoutParams params =
                    (FrameLayout.LayoutParams) topBar.getLayoutParams();
            params.topMargin = top + dp(Design.SPACE_SM);
            topBar.setLayoutParams(params);
            return insets;
        });
        root.requestApplyInsets();
    }

    private void hideSystemBars() {
        SystemBars.fullscreen(getWindow(), true);
    }

    private void showSystemBars() {
        SystemBars.fullscreen(getWindow(), false);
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

    private GuardedFetch.RequestScope beginRequest() {
        if (chapterRequest != null) chapterRequest.cancel(App::disconnect);
        stopPreload();
        chapterRequest = new GuardedFetch.RequestScope();
        return chapterRequest;
    }

    private void stopPreload() {
        if (preloadRequest == null) return;
        preloadRequest.cancel(App::disconnect);
        ComicImageLoader.cancelOwner(preloadRequest);
        preloadRequest = null;
        preloadedChapter = -1;
    }

    private void loadBook() {
        final int seq = ++loadSeq;
        final GuardedFetch.RequestScope request = beginRequest();
        chapterIndex = Math.max(0, book.lastChapterIndex);
        final int resumeChapter = chapterIndex;
        setLoading(true);
        App.interactive(() -> showError("任务繁忙，请稍后重试")).execute(() -> request.run(() -> {
            try {
                List<Chapter> list = bookDao.chapters(bookId);
                if (seq != loadSeq) return;
                if (list == null || list.isEmpty()) {
                    list = fetchOnlineToc();
                    if (seq != loadSeq) return;
                    if (!list.isEmpty()) {
                        bookDao.saveChaptersIfSource(bookId, list, book.sourceUrl, book.bookUrl);
                    }
                }
                final List<Chapter> fl = list == null ? new ArrayList<>() : list;
                App.onMain(() -> {
                    if (!alive() || seq != loadSeq) return;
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
                    if (alive() && seq == loadSeq) {
                        showError("加载失败：" + FriendlyError.of(e));
                    }
                });
            }
        }));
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
        if (idx != chapterIndex) saveProgress();
        chapterIndex = idx;
        final int seq = ++loadSeq;
        final GuardedFetch.RequestScope request = beginRequest();
        final Book sourceBook = book;
        scrollView.removeCallbacks(delayedProgress);
        releaseWindow();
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
        App.interactive(() -> showError("任务繁忙，请稍后重试")).execute(() -> request.run(() -> {
            try {
                if (seq != loadSeq) return;
                String dlText = downloadedStore.get(bookId, idx);
                final boolean fromDownload = dlText != null && !dlText.isEmpty();
                String listText = fromDownload ? dlText
                        : (cacheKey == null ? null : contentCache.get(cacheKey));
                List<String> urls = ComicPages.splitImages(listText);
                if (urls.isEmpty()) {
                    SourceDao.SourceRow row = sourceBook.sourceUrl == null
                            ? null : new SourceDao(ComicReaderActivity.this)
                            .getByUrl(sourceBook.sourceUrl);
                    if (row == null || row.rawJson == null) {
                        throw new Exception("书源不存在");
                    }
                    BookSource src = BookSource.parse(row.rawJson);
                    if (seq != loadSeq) return;
                    urls = SourceEngine.fetchComicImages(src, sourceBook.bookUrl, ch.url);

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
        }));
    }

    private ComicSourceHealer.Result tryHeal(int idx, int seq) {

        if (seq != loadSeq || healTriedForChapter) {
            return null;
        }
        healTriedForChapter = true;
        try {
            return ComicSourceHealer.heal(this, book, chapters, idx, () -> seq == loadSeq);
        } catch (Exception healErr) {
            return null;
        }
    }

    private void applyHealResult(ComicSourceHealer.Result r) {
        loadSeq++;
        book = r.book;
        chapters = r.chapters;
        chapterIndex = r.chapterIndex;
        preloadedChapter = -1;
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
        final com.taotao.wanxiang.data.Book bookSnap = book;
        final java.util.List<com.taotao.wanxiang.data.Chapter> chaptersSnap = chapters;
        setLoading(true);
        final GuardedFetch.RequestScope request = beginRequest();
        App.interactive(() -> showError("任务繁忙，请稍后重试")).execute(() -> request.run(() -> {
            ComicSourceHealer.Result healed = null;
            try {
                healed = ComicSourceHealer.heal(this, bookSnap, chaptersSnap, idx, () -> seq == loadSeq);
            } catch (Exception ignored) {

            }
            final ComicSourceHealer.Result fr = healed;
            App.onMain(() -> {

                if (!alive() || seq != loadSeq) {
                    return;
                }
                setLoading(false);
                if (fr != null) {
                    applyHealResult(fr);
                } else {
                    Widgets.toast(this, "本话多张图片加载失败，自动换源也没找到可用的源");
                }
            });
        }));
    }

    private void recordImageResult(PageSlot slot, boolean success) {
        if (!slot.loaded && !slot.failed) resolvedImages++;
        if (slot.failed) failedImages--;
        slot.loaded = success;
        slot.failed = !success;
        if (slot.failed) failedImages++;
        if (healTriedForChapter || chapterFromDownload || slots.isEmpty()) return;
        if ((resolvedImages >= slots.size() || (resolvedImages >= 6 && failedImages >= 3))
                && ComicHealPolicy.shouldHealChapter(resolvedImages, failedImages)) {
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
        visibleSeq = loadSeq;
        pageUrls = urls == null ? new ArrayList<>() : urls;
        currentPage = restorePos != null ? Math.min(restorePos.page,
                Math.max(0, pageUrls.size() - 1)) : 0;
        buildPageViews();
        applyModeVisibility();
        if (mode != MODE_SCROLL) {
            restorePending = false;
            if (mode == MODE_DUAL) {
                currentPage = ComicPageMode.pairStart(currentPage);
            }
            showPagedImage(currentPage);
        } else {

            final int seq = loadSeq;
            if (currentPage > 0 && currentPage < pageUrls.size()) {
                ComicImageLoader.loadSize(this, pageUrls.get(currentPage), imageOwner,
                        (url, wdt, hgt) -> {
                            if (alive() && seq == loadSeq && restorePending && !userScrolled) {
                                scrollToRestorePos();
                            }
                        });
            }
            scrollView.post(() -> {
                if (alive() && seq == loadSeq && restorePending && !userScrolled) {
                    scrollToRestorePos();
                }
            });

            scrollView.getViewTreeObserver().addOnGlobalLayoutListener(
                    new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override
                        public void onGlobalLayout() {
                            scrollView.getViewTreeObserver()
                                    .removeOnGlobalLayoutListener(this);
                            if (alive() && seq == loadSeq && restorePending && !userScrolled) {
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
        releaseWindow();
        pageList.removeAllViews();
        slots.clear();
        resolvedImages = failedImages = 0;
        pageIndex = new ComicPageIndex(pageUrls.size());
        int width = contentWidth();
        for (int i = 0; i < pageUrls.size(); i++) {
            final String url = pageUrls.get(i);
            PageSlot slot = new PageSlot();
            slot.index = i;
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
            pageIndex.changeHeight(i, slot.height);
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
        if (mode != MODE_SCROLL || visibleSeq != loadSeq || slots.isEmpty()) return;
        int from = Math.max(0, center - 2);
        int to = Math.min(slots.size(), center + 7);
        int first = pageIndex.pageAt(scrollView.getScrollY());
        int last = pageIndex.pageAt((long) scrollView.getScrollY() + scrollView.getHeight());
        if (center >= first && center <= last) {
            from = Math.min(first, from);
            to = Math.max(last + 1, to);
        }
        if (from == windowStart && to == windowEnd) return;
        for (int i = windowStart; i < windowEnd; i++) {
            if (i < from || i >= to) releaseSlot(slots.get(i));
        }
        windowStart = from;
        windowEnd = to;
        for (int i = from; i < to; i++) {
            ensureSlot(slots.get(i));
        }
    }

    private void releaseWindow() {
        for (int i = windowStart; i < windowEnd; i++) releaseSlot(slots.get(i));
        windowStart = windowEnd = 0;
    }

    private void releaseSlot(PageSlot slot) {
        if (slot.request != null) ComicImageLoader.cancelOwner(slot.request);
        slot.request = null;
        slot.image.setImageDrawable(null);
        slot.label.setVisibility(View.VISIBLE);
    }

    private void ensureSlot(final PageSlot slot) {
        if (slot.request != null || slot.image.getDrawable() != null
                || slot.index < windowStart || slot.index >= windowEnd) return;
        final Object token = new Object();
        slot.request = token;
        final int seq = loadSeq;
        if (slot.sizeKnown) {
            loadSlotBitmap(slot, seq, token);
            return;
        }
        ComicImageLoader.loadSize(this, slot.url, token, (u, wdt, hgt) -> {
            if (!alive() || seq != loadSeq || token != slot.request) return;
            if (wdt > 0 && hgt > 0) {
                slot.sizeKnown = true;
                slot.rawWidth = wdt;
                slot.rawHeight = hgt;
                int h = clampSlotHeight((long) slot.width * hgt / wdt);
                if (h != slot.height) {
                    pageIndex.changeHeight(slot.index, h - slot.height);
                    slot.height = h;
                    LinearLayout.LayoutParams p =
                            (LinearLayout.LayoutParams) slot.box.getLayoutParams();
                    if (p != null) {
                        p.height = h;
                        slot.box.setLayoutParams(p);
                    }
                }
            }
            loadSlotBitmap(slot, seq, token);
        });
    }

    private void loadSlotBitmap(final PageSlot slot, final int seq, Object token) {
        ComicImageLoader.load(this, slot.url, slot.width, token, new ComicImageLoader.Callback() {
            @Override
            public void onLoaded(String url, Bitmap bitmap) {
                if (!alive() || bitmap == null || seq != loadSeq || token != slot.request) {
                    return;
                }
                slot.request = null;
                slot.rawWidth = bitmap.getWidth();
                slot.rawHeight = bitmap.getHeight();
                recordImageResult(slot, true);
                slot.box.setOnClickListener(null);
                slot.box.setClickable(false);
                slot.image.setImageBitmap(bitmap);
                slot.label.setVisibility(View.GONE);

                int h = clampSlotHeight((long) slot.width * bitmap.getHeight()
                        / Math.max(1, bitmap.getWidth()));
                if (Math.abs(h - slot.height) > 2) {
                    pageIndex.changeHeight(slot.index, h - slot.height);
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
                if (!alive() || seq != loadSeq || token != slot.request) {
                    return;
                }
                slot.request = null;
                slot.label.setText("加载失败，点击重试");
                slot.box.setOnClickListener(v -> {
                    slot.label.setText("…");
                    ensureSlot(slot);
                });

                recordImageResult(slot, false);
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
        if (mode != MODE_SCROLL) releaseWindow();
        else {
            pageImage.setImageDrawable(null);
            if (pageImage2 != null) pageImage2.setImageDrawable(null);
        }
        scrollView.setVisibility(mode == MODE_SCROLL ? View.VISIBLE : View.GONE);
        pageBox.setVisibility(mode == MODE_SCROLL ? View.GONE : View.VISIBLE);
        if (pageImage2 != null) {
            pageImage2.setVisibility(mode == MODE_DUAL ? View.VISIBLE : View.GONE);
        }
        if (modeBtn != null) {
            modeBtn.setText(ComicPageMode.label(mode));
        }
    }

    private void toggleMode() {

        if (mode == MODE_SCROLL) {
            currentPage = computeCurrentPage(scrollView.getScrollY());
        }
        mode = ComicPageMode.next(mode, dualAllowed());
        if (mode == MODE_DUAL) {
            currentPage = ComicPageMode.pairStart(currentPage);
        }
        Prefs.putInt(this, PREF_MODE, mode);
        restorePending = false;
        applyModeVisibility();
        if (mode != MODE_SCROLL) {
            showPagedImage(currentPage);
        } else {
            ensureSlotWindow(currentPage);
            postScroll(currentPage, 0f);
        }
        updateIndicator();
        saveProgress();
    }

    private void turnPage(int delta) {
        int target = currentPage + delta * ComicPageMode.step(mode);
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
        loadPagedInto(pageImage, page);
        if (mode == MODE_DUAL) {
            if (page + 1 < pageUrls.size()) {
                loadPagedInto(pageImage2, page + 1);
            } else {
                pageImage2.setImageBitmap(null);
            }
        }
    }

    private void loadPagedInto(final ImageView target, final int page) {
        final String url = pageUrls.get(page);
        final int seq = loadSeq;
        target.setImageBitmap(null);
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
                if (mode != MODE_SCROLL
                        && (page == currentPage
                        || (mode == MODE_DUAL && page == currentPage + 1))) {
                    target.setImageBitmap(bitmap);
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
                if (page == currentPage && mode != MODE_SCROLL) {
                    Widgets.toast(ComicReaderActivity.this, "本页加载失败");
                }
            }
        });
    }

    private int computeCurrentPage(int scrollY) {
        return pageIndex.pageAt((long) scrollY + scrollView.getHeight() / 2);
    }

    private void onScrollSettled(int scrollY, boolean fromUser) {
        if (visibleSeq != loadSeq || slots.isEmpty()) return;
        int p = computeCurrentPage(scrollY);
        if (p != currentPage) {
            currentPage = p;
            prefetchAround(p);
            updateIndicator();
        }
        ensureSlotWindow(p);
        scrollView.removeCallbacks(delayedProgress);
        scrollView.postDelayed(delayedProgress, 180);
    }

    private void postScroll(int page, float ratio) {
        int seq = loadSeq;
        userScrolled = false;
        scrollView.post(() -> {
            if (alive() && seq == loadSeq && visibleSeq == seq && mode == MODE_SCROLL && !userScrolled) {
                scrollToPage(page, ratio);
            }
        });
    }

    private void scrollToPage(int page, float ratio) {
        if (page < 0 || page >= slots.size()) {
            return;
        }
        int acc = pageIndex.top(page);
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
            int total = pageIndex.top(slots.size());
            if (total > scrollView.getHeight()) {
                return;
            }
        }
        restorePending = false;
    }

    private void maybePreloadNextChapter() {
        if (!ComicPreloadPolicy.shouldPreloadNext(currentPage, pageUrls.size(),
                chapterIndex, chapters.size(), preloadedChapter)) {
            return;
        }
        final int nextIdx = chapterIndex + 1;
        preloadedChapter = nextIdx;
        final Book bookSnap = book;
        final List<Chapter> chaptersSnap = chapters;
        if (bookSnap == null || nextIdx >= chaptersSnap.size()) return;
        final Chapter next = chaptersSnap.get(nextIdx);
        final GuardedFetch.RequestScope request = new GuardedFetch.RequestScope();
        preloadRequest = request;
        App.interactive(this::stopPreload).execute(() -> request.run(() -> {
            try {
                String dlText = downloadedStore.get(bookId, nextIdx);
                String listText = dlText != null && !dlText.isEmpty() ? dlText
                        : (next.url == null ? null : contentCache.get(
                        ContentCache.key(ContentCache.scope(
                                "comic", bookId, bookSnap.sourceUrl), next.url)));
                List<String> urls = ComicPages.splitImages(listText);
                if (urls.isEmpty()) {
                    SourceDao.SourceRow row = bookSnap.sourceUrl == null
                            ? null : new SourceDao(ComicReaderActivity.this)
                            .getByUrl(bookSnap.sourceUrl);
                    if (row == null || row.rawJson == null) return;
                    BookSource src = BookSource.parse(row.rawJson);
                    if (GuardedFetch.cancelled()) return;
                    urls = SourceEngine.fetchComicImages(
                            src, bookSnap.bookUrl, next.url);
                    if (GuardedFetch.cancelled()) return;
                    if (next.url != null && urls != null && !urls.isEmpty()) {
                        contentCache.put(ContentCache.key(ContentCache.scope(
                                "comic", bookId, bookSnap.sourceUrl), next.url),
                                ComicPages.joinImages(urls));
                    }
                }
                String first = ComicPreloadPolicy.firstImageOnly(urls);
                if (first != null && !destroyed && !GuardedFetch.cancelled()) {
                    ComicImageLoader.prefetch(ComicReaderActivity.this, first, request);
                }
            } catch (Exception ignored) {
            }
        }));
    }

    private void prefetchAround(int page) {
        maybePreloadNextChapter();
        for (int i = page + 1; i <= page + 3 && i < pageUrls.size(); i++) {
            ComicImageLoader.prefetch(this, pageUrls.get(i), imageOwner);
        }
        if (page - 1 >= 0) {
            ComicImageLoader.prefetch(this, pageUrls.get(page - 1), imageOwner);
        }
    }

    private void updateIndicator() {
        if (pageIndicator != null) {
            pageIndicator.setText(ComicPageMode.indicator(mode, currentPage,
                    pageUrls.size()));
        }
    }

    private void saveProgress() {
        if (scrollView != null) scrollView.removeCallbacks(delayedProgress);
        if (visibleSeq != loadSeq || chapters.isEmpty() || restorePending) {

            return;
        }
        float ratio = 0f;
        if (mode == MODE_SCROLL && currentPage >= 0 && currentPage < slots.size()) {
            int acc = pageIndex.top(currentPage);
            int h = slots.get(currentPage).height;
            if (h > 0) {
                ratio = Math.max(0f, Math.min(1f,
                        (scrollView.getScrollY() - acc) / (float) h));
            }
        }
        final int ci = chapterIndex;
        final int pg = currentPage;
        final float r = ratio;
        final int pages = pageUrls.size();
        final boolean scrolledToEnd = mode == MODE_SCROLL && pages > 0 && slots.size() == pages
                && slots.get(pages - 1).loaded && scrollView.getHeight() > 0
                && !scrollView.canScrollVertically(1);
        final int lastVisible = scrolledToEnd ? pages - 1
                : mode == MODE_DUAL ? Math.min(pages - 1, pg + 1) : pg;
        final boolean end = scrolledToEnd || (mode != MODE_SCROLL && lastVisible == pages - 1
                && pageImage.getDrawable() != null
                && (lastVisible == pg || pageImage2.getDrawable() != null));

        progressSaver.submit(() -> {
            bookDao.updateProgress(bookId, ci, 0);
            com.taotao.wanxiang.data.ResumeState.save(this, bookId, ci, 0, lastVisible, pages, end);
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
                .title("目录")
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
        if (slots.isEmpty() || visibleSeq != loadSeq) return;
        visibleSeq = ++loadSeq;
        releaseWindow();
        ComicImageLoader.cancelOwner(imageOwner);
        imageOwner = new Object();
        final int page = currentPage;
        float ratio = 0f;
        if (mode == MODE_SCROLL && page >= 0 && page < slots.size()) {
            int acc = pageIndex.top(page);
            int h = slots.get(page).height;
            if (h > 0) {
                ratio = Math.max(0f, Math.min(1f,
                        (scrollView.getScrollY() - acc) / (float) h));
            }
        }
        final float keepRatio = ratio;
        int width = contentWidth();
        pageIndex = new ComicPageIndex(slots.size());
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
            slot.loaded = false;
            pageIndex.changeHeight(slot.index, slot.height);
        }
        if (mode != MODE_SCROLL) {
            showPagedImage(mode == MODE_DUAL ? ComicPageMode.pairStart(page) : page);
        } else {
            ensureSlotWindow(page);
            postScroll(page, keepRatio);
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
        loadSeq++;
        if (chapterRequest != null) chapterRequest.cancel(App::disconnect);
        releaseWindow();
        ComicImageLoader.cancelOwner(imageOwner);
        stopPreload();

        if (tocDialog != null) {
            try { tocDialog.dismiss(); } catch (Exception ignored) {}
            tocDialog = null;
        }
        super.onDestroy();
    }
}
