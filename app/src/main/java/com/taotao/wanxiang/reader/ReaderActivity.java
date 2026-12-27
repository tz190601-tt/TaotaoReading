package com.taotao.wanxiang.reader;

import com.taotao.wanxiang.ui.SystemBars;
import com.taotao.wanxiang.R;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.taotao.wanxiang.data.Book;
import com.taotao.wanxiang.data.Bookmark;
import com.taotao.wanxiang.data.BookmarkDao;
import com.taotao.wanxiang.data.BookmarkLogic;
import com.taotao.wanxiang.data.BookDao;
import com.taotao.wanxiang.data.Chapter;
import com.taotao.wanxiang.data.ContentCache;
import com.taotao.wanxiang.data.DownloadLogic;
import com.taotao.wanxiang.data.DownloadedStore;
import com.taotao.wanxiang.data.OnlineFallbackFetcher;
import com.taotao.wanxiang.data.ReadingStats;
import com.taotao.wanxiang.data.ReadingTimeTracker;
import com.taotao.wanxiang.data.ReplaceDao;
import com.taotao.wanxiang.data.SourceDao;
import com.taotao.wanxiang.glass.GlassBar;
import com.taotao.wanxiang.glass.GlassHelper;
import com.taotao.wanxiang.glass.blur.BlurTarget;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.source.OnlineChapterFallback;
import com.taotao.wanxiang.source.SearchBook;
import com.taotao.wanxiang.source.SourceChanger;
import com.taotao.wanxiang.source.SourceEngine;
import com.taotao.wanxiang.source.SourceSwitchHelper;
import com.taotao.wanxiang.source.TocItem;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.DownloadUi;
import com.taotao.wanxiang.ui.GlassDialog;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Prefs;
import com.taotao.wanxiang.util.ReplaceRules;
import com.taotao.wanxiang.util.GuardedFetch;

import fi.harism.curl.CurlPage;
import fi.harism.curl.CurlView;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class ReaderActivity extends Activity {

    private long bookId;
    private Book book;

    private String myThemeStamp = "";

    private volatile int chapterLoadSeq = 0;
    private final ReplaceRules chapterRules = ReplaceRules.forReader();
    private GuardedFetch.RequestScope chapterRequest;
    private boolean chapterReady;

    private volatile int changeSourceSeq = 0;

    private final ProgressCoalescer progressSaver =
            new ProgressCoalescer(App::persist);

    private final java.util.Set<GlassDialog.Handle> openDialogs =
            java.util.Collections.newSetFromMap(
                    new java.util.WeakHashMap<GlassDialog.Handle, Boolean>());

    GlassDialog.Handle trackDialog(GlassDialog.Handle d) {
        if (d != null) openDialogs.add(d);
        return d;
    }
    private BookDao bookDao;
    private ContentCache contentCache;
    private DownloadedStore downloadedStore;
    ReaderSettings settings;
    private List<Chapter> chapters = new ArrayList<Chapter>();
    private int chapterIndex = 0;
    private LocalTextStore localText;
    private String currentChapterText = "";
    private String pendingResumeAnchor;
    private int pendingResumeChapter = -1;
    private double pendingResumeFraction = -1;
    private boolean asyncPaginatePending;

    BlurTarget blurTarget;
    ReaderView readerView;
    private FrameLayout rootView;

    private GlCurlView glView;
    private CurlView.PageProvider glProvider;
    private final GlPageSync glSync = new GlPageSync();
    private final Handler glHandler = new Handler(Looper.getMainLooper());
    private boolean glActive = false;
    private boolean glFailedSession = false;
    private int glLastW = 0;
    private int glLastH = 0;
    private boolean glPolling = false;
    private final GlPollPolicy glPollPolicy = new GlPollPolicy();
    private final Runnable glTick = new Runnable() {
        @Override public void run() {
            if (!alive() || settings == null
                    || settings.pageAnim != ReaderSettings.PAGE_ANIM_CURL) {
                glPolling = false;
                return;
            }
            refreshGlMode();

            if (!GlPollPolicy.shouldPoll(glActive, menuVisible, alive())) {
                glPolling = false;
                return;
            }
            boolean changed = syncGlNow();
            glHandler.postDelayed(this, glPollPolicy.onPoll(changed));
        }
    };

    private void ensureGlPolling() {
        if (glPolling) return;
        if (!GlPollPolicy.shouldPoll(glActive, menuVisible, alive())) return;
        glPolling = true;
        glHandler.postDelayed(glTick, glPollPolicy.currentIntervalMs());
    }

    private void wakeGlPolling() {
        glPollPolicy.onInteraction();
        ensureGlPolling();
    }

    private void stopGlPolling() {
        glPolling = false;
        glHandler.removeCallbacks(glTick);
    }
    GlassBar topBar, bottomBar;
    private TextView titleTv;
    TextView chapterTv;
    TextView progressChapterTv, progressPercentTv;
    private SeekBar progressSeek;
    private ProgressBar loadingBar;
    private LinearLayout errorBox;
    private TextView errorTv;
    private boolean menuVisible = false;
    private boolean loading = false;

    GlassBar ttsBar;
    TextView ttsTitleTv;
    private TextView ttsPauseBtn, ttsRateBtn;
    private TtsPlayer ttsPlayer;
    private List<TtsSegmenter.Segment> ttsSegments;
    private boolean ttsActive = false;
    private ReadingTimeTracker readingTracker;
    private ReadingTimeTracker ttsTracker;
    private boolean activityResumed = false;
    private boolean pendingTts = false;
    private static final float[] TTS_RATES = {0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
    private int ttsRateIdx = 1;

    private final Handler autoReadHandler = new Handler(Looper.getMainLooper());
    boolean autoReadOn = false;
    boolean autoReadPaused = false;
    private final Runnable autoReadTick = new Runnable() {
        @Override public void run() {
            if (!autoReadOn || autoReadPaused || menuVisible || !alive()) return;
            if (loading) {
                scheduleAutoRead();
                return;
            }
            if (!readerView.nextPage()) {
                if (chapterIndex + 1 < chapters.size()) {
                    loadChapter(chapterIndex + 1, 0);
                } else {
                    setAutoRead(false);
                    Widgets.toast(ReaderActivity.this, "已读到最后一页");
                    return;
                }
            }
            scheduleAutoRead();
        }
    };

    GlassDialog.Handle settingsDialog;
    final ReaderSettingsPanel settingsPanel = new ReaderSettingsPanel(this);

    private void showSettings() { settingsPanel.showSettings(); }

    private void refreshAutoReadBtn() { settingsPanel.refreshAutoReadBtn(); }

    int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private boolean alive() { return !isFinishing() && !isDestroyed(); }

    int primaryColor() { return settings.fgColor(); }

    int secondaryColor() {
        int c = primaryColor();
        return Color.argb(170, Color.red(c), Color.green(c), Color.blue(c));
    }

    RippleDrawable pressFeedback() {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(8));
        int ripple = settings.isDark() ? 0x33FFFFFF : 0x1A000000;
        return new RippleDrawable(ColorStateList.valueOf(ripple), null, mask);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        com.taotao.wanxiang.source.JsEngine.installIntoReplaceRules();

        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        SystemBars.fullscreen(w, false);
        Design.apply(this);
        myThemeStamp = Design.currentStamp(this);
        bookId = getIntent() != null ? getIntent().getLongExtra("bookId", -1) : -1;
        if (bookId < 0) { Widgets.toast(this, "书籍无效"); finish(); return; }
        bookDao = new BookDao(this);
        contentCache = new ContentCache(this);
        downloadedStore = new DownloadedStore(this);
        settings = ReaderSettings.load(this);
        ttsRateIdx = Math.max(0, Math.min(TTS_RATES.length - 1,
                Prefs.getInt(this, "tts_rate_idx", 1)));
        book = bookDao.get(bookId);
        if (book == null) { Widgets.toast(this, "书籍不存在"); finish(); return; }
        readingTracker = new ReadingTimeTracker(this, bookId, book.name, ReadingStats.TYPE_TEXT);
        ttsTracker = new ReadingTimeTracker(this, bookId, book.name, ReadingStats.TYPE_TTS);

        buildUi();
        applyBrightness();
        hideSystemBars();
        loadBook();
    }

    TextView btn(String text) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(14); t.setGravity(Gravity.CENTER);

        t.setSingleLine(true);
        t.setMaxLines(1);
        t.setPadding(dp(Design.SPACE_XS), dp(10), dp(Design.SPACE_XS), dp(10));
        t.setTextColor(settings.isDark() ? 0xFFEDEDED : 0xFF222222);

        GlassHelper.applyGlassTextShadow(t, settings.isDark());
        t.setClickable(true);
        t.setBackground(pressFeedback());
        return t;
    }
    TextView label(String text, float sp) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(sp);
        t.setTextColor(settings.isDark() ? 0xFFEDEDED : 0xFF222222);

        GlassHelper.applyGlassTextShadow(t, settings.isDark());
        return t;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        rootView = root;

        blurTarget = new BlurTarget(this);
        readerView = new ReaderView(this);
        blurTarget.addView(readerView, new FrameLayout.LayoutParams(-1, -1));
        root.addView(blurTarget, new FrameLayout.LayoutParams(-1, -1));
        readerView.setListener(new ReaderView.Listener() {
            @Override public void onTapZone(int zone) {
                if (zone == 1) toggleMenu();
                else if (zone == 2) nextChapter();
                else if (zone == 0) prevChapter(true);
            }
            @Override public void onLongPress() { showBookmarkMenu(); }
            @Override public void onPageChanged(int pageIndex, int pageCount) {
                if (readingTracker != null) readingTracker.onInteraction();
                updateProgressUi();
                saveProgress();
                scheduleAutoRead();
                if (asyncPaginatePending && !readerView.isPaginating()) {
                    asyncPaginatePending = false;
                    refreshGlContent();
                }
            }
        });

        try {
            glView = new GlCurlView(this);
        } catch (Throwable t) {
            glView = null;
            glFailedSession = true;
            System.out.println("[TaotaoReader] GL 视图创建失败，回落 Canvas: " + t);
        }
        if (glView != null) {
        glView.setVisibility(View.GONE);
        wireGlView(glView);
        root.addView(glView, new FrameLayout.LayoutParams(-1, -1));
        }

        topBar = GlassBar.createReaderBar(this, blurTarget, settings.isDark());
        LinearLayout topIn = new LinearLayout(this);
        topIn.setOrientation(LinearLayout.HORIZONTAL);
        topIn.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = btn("←");
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        topIn.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titleTv = label(book.name == null ? "" : book.name, 17);
        titleTv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        chapterTv = label("", 12);
        chapterTv.setTextColor(secondaryColor());
        chapterTv.setSingleLine(true);
        chapterTv.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(titleTv); titles.addView(chapterTv);
        topIn.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView bookmarkB = btn("书签");
        bookmarkB.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showBookmarks(); }
        });
        topIn.addView(bookmarkB);
        topBar.addView(topIn, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        tp.setMargins(dp(Design.SPACE_ITEM), dp(Design.SPACE_SM), dp(Design.SPACE_ITEM), 0);
        root.addView(topBar, tp);

        bottomBar = GlassBar.createReaderBar(this, blurTarget, settings.isDark());
        LinearLayout botIn = new LinearLayout(this);
        botIn.setOrientation(LinearLayout.VERTICAL);

        LinearLayout progInfo = new LinearLayout(this);
        progInfo.setOrientation(LinearLayout.HORIZONTAL);
        progInfo.setGravity(Gravity.CENTER_VERTICAL);
        progInfo.setPadding(dp(Design.SPACE_XS), dp(Design.SPACE_XS), dp(Design.SPACE_XS), 0);
        progressChapterTv = label("", 12);
        progressChapterTv.setTextColor(secondaryColor());
        progressChapterTv.setSingleLine(true);
        progressChapterTv.setEllipsize(TextUtils.TruncateAt.END);
        progInfo.addView(progressChapterTv, new LinearLayout.LayoutParams(0, -2, 1f));
        progressPercentTv = label("", 12);
        progressPercentTv.setTextColor(secondaryColor());
        progressPercentTv.setGravity(Gravity.END);
        progInfo.addView(progressPercentTv, new LinearLayout.LayoutParams(-2, -2));
        botIn.addView(progInfo, new LinearLayout.LayoutParams(-1, -2));
        progressSeek = new SeekBar(this);
        progressSeek.setMax(1000);
        progressSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {}
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                if (chapters.isEmpty()) return;
                double frac = s.getProgress() / 1000.0 * chapters.size();
                int target = Math.min(chapters.size() - 1, (int) frac);
                if (target != chapterIndex) loadChapter(target, 0);
            }
        });
        botIn.addView(progressSeek, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView prevB = btn("上一章"), tocB = btn("目录"), overviewB = btn("速览"), setB = btn("设置"), nextB = btn("下一章"), changeB = btn("换源"), dlB = btn("下载"), ttsB = btn("朗读");
        overviewB.setVisibility(book != null && book.isEpubLocal()
                ? View.VISIBLE : View.GONE);
        prevB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { prevChapter(false); } });
        nextB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { nextChapter(); } });
        tocB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showToc(); } });
        overviewB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openOverview(); } });
        setB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showSettings(); } });
        changeB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { onChangeSourceClicked(); } });
        dlB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { onDownloadClicked(); } });
        ttsB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { startReading(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        row.addView(prevB, lp); row.addView(tocB, lp); row.addView(overviewB, lp); row.addView(setB, lp); row.addView(nextB, lp); row.addView(changeB, lp); row.addView(dlB, lp); row.addView(ttsB, lp);
        botIn.addView(row);
        bottomBar.addView(botIn, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        bp.setMargins(dp(Design.SPACE_ITEM), 0, dp(Design.SPACE_ITEM), dp(Design.SPACE_SECTION));
        root.addView(bottomBar, bp);

        loadingBar = new ProgressBar(this);
        loadingBar.setVisibility(View.GONE);
        root.addView(loadingBar, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        errorBox = new LinearLayout(this);
        errorBox.setOrientation(LinearLayout.VERTICAL);
        errorBox.setGravity(Gravity.CENTER);

        errorBox.setBackgroundColor(settings.bgColor());
        errorBox.setPadding(dp(32), dp(16), dp(32), dp(16));
        errorTv = label("加载失败", 15);
        errorTv.setGravity(Gravity.CENTER);
        errorTv.setLineSpacing(dp(4), 1.15f);
        errorBox.addView(errorTv, new LinearLayout.LayoutParams(-1, -2));

        Button retry = new Button(this);
        retry.setText("重试");
        retry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (chapters.isEmpty()) loadBook(); else loadChapter(chapterIndex, 0);
            }
        });
        LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(-2, -2);
        retryLp.topMargin = dp(14);
        errorBox.addView(retry, retryLp);
        errorBox.setVisibility(View.GONE);
        errorBox.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (chapters.isEmpty()) loadBook(); else loadChapter(chapterIndex, 0);
            }
        });
        root.addView(errorBox, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        topBar.setVisibility(View.GONE);
        bottomBar.setVisibility(View.GONE);
        setContentView(root);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int top = Build.VERSION.SDK_INT >= 30
                    ? insets.getInsets(WindowInsets.Type.statusBars()).top
                    : SystemBars.top(insets);
            readerView.setTopInset(top);
            FrameLayout.LayoutParams params =
                    (FrameLayout.LayoutParams) topBar.getLayoutParams();
            params.topMargin = top + dp(Design.SPACE_SM);
            topBar.setLayoutParams(params);
            return insets;
        });
        root.requestApplyInsets();
    }

    private void ensureTtsBar() {
        if (ttsBar != null || rootView == null) return;
        ttsBar = GlassBar.createReaderBar(this, blurTarget, settings.isDark());
        LinearLayout ttsIn = new LinearLayout(this);
        ttsIn.setOrientation(LinearLayout.VERTICAL);
        ttsIn.setPadding(dp(Design.SPACE_XS), dp(Design.SPACE_XS), dp(Design.SPACE_XS), 0);
        ttsTitleTv = label("", 12);
        ttsTitleTv.setTextColor(secondaryColor());
        ttsTitleTv.setSingleLine(true);
        ttsTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        ttsIn.addView(ttsTitleTv, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout ttsRow = new LinearLayout(this);
        ttsRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView ttsPrevB = btn("上一段");
        ttsPauseBtn = btn("暂停");
        TextView ttsNextB = btn("下一段");
        ttsRateBtn = btn(rateLabel(TTS_RATES[ttsRateIdx]));
        TextView ttsCloseB = btn("关闭");
        ttsPrevB.setOnClickListener(v -> { if (ttsPlayer != null) ttsPlayer.prev(); });
        ttsNextB.setOnClickListener(v -> { if (ttsPlayer != null) ttsPlayer.next(); });
        ttsPauseBtn.setOnClickListener(v -> toggleTtsPause());
        ttsRateBtn.setOnClickListener(v -> cycleTtsRate());
        ttsCloseB.setOnClickListener(v -> stopReading());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        ttsRow.addView(ttsPrevB, tlp);
        ttsRow.addView(ttsPauseBtn, tlp);
        ttsRow.addView(ttsNextB, tlp);
        ttsRow.addView(ttsRateBtn, tlp);
        ttsRow.addView(ttsCloseB, tlp);
        ttsIn.addView(ttsRow);
        ttsBar.addView(ttsIn, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams tbp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        tbp.setMargins(dp(Design.SPACE_ITEM), 0, dp(Design.SPACE_ITEM), dp(Design.SPACE_SECTION));
        rootView.addView(ttsBar, tbp);
    }

    private void hideSystemBars() {
        SystemBars.fullscreen(getWindow(), true);
    }

    private void showSystemBars() {
        SystemBars.fullscreen(getWindow(), false);
    }
    private void toggleMenu() { setMenuVisible(!menuVisible); }
    private void setMenuVisible(boolean vis) {
        menuVisible = vis;
        if (vis) {
            showSystemBars();
            pauseAutoReadForOverlay();
        } else {
            hideSystemBars();
            resumeAutoReadAfterOverlay();
        }
        animateBar(topBar, vis, true);
        animateBar(bottomBar, vis, false);
        if (!vis) {
            syncGlNow();
            wakeGlPolling();
        }
    }
    private void animateBar(final View bar, boolean vis, boolean isTop) {
        if (vis) {
            bar.setVisibility(View.VISIBLE);
            bar.setAlpha(0f);
            bar.setTranslationY(isTop ? -dp(16) : dp(16));
            bar.animate().alpha(1f).translationY(0f).setDuration(200).start();
        } else {
            bar.animate().alpha(0f).translationY(isTop ? -dp(16) : dp(16)).setDuration(200)
                    .withEndAction(new Runnable() { @Override public void run() { if (alive()) bar.setVisibility(View.GONE); } }).start();
        }
    }

    private void setLoading(boolean on) {
        loading = on;
        if (loadingBar != null) loadingBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) errorBox.setVisibility(View.GONE);
    }
    private void showError(String msg) {
        if (!alive()) return;
        setAutoRead(false);
        if (pendingTts || ttsActive) stopReading();
        setLoading(false);

        errorTv.setText(msg);
        errorBox.setVisibility(View.VISIBLE);
    }

    private void loadBook() {
        chapterReady = false;
        final int seq = ++chapterLoadSeq;
        final GuardedFetch.RequestScope request = beginRequest();
        chapterIndex = Math.max(0, book.lastChapterIndex);
        final int resumeChapter = chapterIndex;
        final int resumeOffset = Math.max(0, book.lastReadOffset);
        pendingResumeAnchor = book.lastReadAnchor;
        pendingResumeChapter = resumeChapter;
        setLoading(true);
        App.interactive(this::showBusy).execute(() -> request.run(new Runnable() {
            @Override public void run() {
                try {
                    List<Chapter> list = bookDao.chapters(bookId);
                    if (seq != chapterLoadSeq) return;
                    LocalTextStore store = null;
                    if (book.type == 0) {

                        if (list == null || list.isEmpty()) {
                            String fullText = readLocalText(book.localPath);
                            list = new ArrayList<Chapter>();
                            List<ChapterSplitter.Part> parts = ChapterSplitter.split(fullText);
                            for (int i = 0; i < parts.size(); i++) {
                                Chapter c = new Chapter();
                                c.bookId = bookId; c.index = i; c.title = parts.get(i).title;
                                c.startOffset = parts.get(i).start; c.endOffset = parts.get(i).end;
                                list.add(c);
                            }
                            if (seq != chapterLoadSeq) return;
                            if (!list.isEmpty()) bookDao.saveChapters(bookId, list);
                        }
                        store = indexLocalText(book.localPath, list);
                    } else {
                        if (list == null || list.isEmpty()) {
                            list = fetchOnlineToc();
                            if (seq != chapterLoadSeq) return;
                            if (!list.isEmpty()) {
                                bookDao.saveChaptersIfSource(bookId, list, book.sourceUrl, book.bookUrl);
                            }
                        }
                    }
                    final LocalTextStore currentStore = store;
                    final List<Chapter> fl = list == null ? new ArrayList<Chapter>() : list;
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            if (!alive() || seq != chapterLoadSeq) return;
                            localText = currentStore;
                            chapters = fl;
                            if (chapters.isEmpty()) { showError("没有可读章节"); return; }
                            chapterIndex = Math.min(resumeChapter, chapters.size() - 1);
                            if (chapterIndex != pendingResumeChapter) {
                                pendingResumeAnchor = null;
                                pendingResumeChapter = -1;
                                pendingResumeFraction = -1;
                            }
                            loadChapter(chapterIndex, resumeOffset);
                        }
                    });
                } catch (final Exception e) {
                    App.onMain(() -> {
                        if (alive() && seq == chapterLoadSeq) showError("加载失败：" + errMsg(e));
                    });
                }
            }
        }));
    }

    private List<Chapter> fetchOnlineToc() throws Exception {
        SourceDao dao = new SourceDao(ReaderActivity.this);
        SourceDao.SourceRow row = book.sourceUrl == null ? null : dao.getByUrl(book.sourceUrl);
        if (row == null || row.rawJson == null) throw new Exception("书源不存在");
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
        List<Chapter> out = new ArrayList<Chapter>();
        if (items != null) for (int i = 0; i < items.size(); i++) {
            Chapter c = new Chapter();
            c.bookId = bookId; c.index = i; c.title = items.get(i).title; c.url = items.get(i).url;
            out.add(c);
        }
        return out;
    }

    private static LocalTextStore indexLocalText(String path, List<Chapter> list) throws Exception {
        if (path == null) throw new Exception("本地文件路径为空");
        File f = new File(path);
        if (!f.isFile()) throw new Exception("本地书籍文件不存在");
        int[] boundaries = new int[list == null ? 0 : list.size() * 2];
        if (list != null) {
            for (int i = 0; i < list.size(); i++) {
                boundaries[i * 2] = list.get(i).startOffset;
                boundaries[i * 2 + 1] = list.get(i).endOffset;
            }
        }
        return LocalTextStore.index(f, boundaries);
    }

    private static String readLocalText(String path) throws Exception {
        if (path == null) throw new Exception("本地文件路径为空");
        File f = new File(path);
        if (!f.isFile()) {
            throw new Exception("本地书籍文件不存在");
        }
        long size = f.length();
        long maxHeap = Runtime.getRuntime().maxMemory();
        if (size > 80L * 1024 * 1024 || size * 3L > maxHeap * 3L / 5L) {
            throw new Exception("本地书籍过大，当前设备内存不足以保证稳定打开");
        }
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private void showBusy() {
        showError("任务繁忙，请稍后重试");
    }

    private GuardedFetch.RequestScope beginRequest() {
        if (chapterRequest != null) chapterRequest.cancel(App::disconnect);
        chapterRequest = new GuardedFetch.RequestScope();
        return chapterRequest;
    }

    private void loadChapter(final int idx, final int startOffset) {
        if (chapters.isEmpty() || idx < 0 || idx >= chapters.size()) return;

        if (!pendingTts && ttsActive && ttsPlayer != null) {
            try { ttsPlayer.stop(); } catch (Exception ignored) {}
            pendingTts = true;
        }
        chapterReady = false;
        chapterIndex = idx;
        final int seq = ++chapterLoadSeq;
        final GuardedFetch.RequestScope request = beginRequest();
        final Chapter ch = chapters.get(idx);
        if (chapterTv != null) chapterTv.setText(ch.title == null ? "" : ch.title);
        if (book.type == 0) {
            if (localText == null) { loadBook(); return; }
            setLoading(true);
            final LocalTextStore store = localText;
            App.interactive(this::showBusy).execute(new Runnable() {
                @Override public void run() {
                    try {

                        if (seq != chapterLoadSeq) return;
                        final String txt = purify(store.readSlice(ch.startOffset, ch.endOffset), seq);
                        if (seq != chapterLoadSeq) return;
                        App.onMain(new Runnable() {
                            @Override public void run() {
                                if (alive() && seq == chapterLoadSeq) {
                                    showChapter(txt, ch, startOffset);
                                }
                            }
                        });
                    } catch (final Exception error) {
                        App.onMain(new Runnable() {
                            @Override public void run() {
                                if (alive() && seq == chapterLoadSeq) {
                                    showError("正文加载失败：" + errMsg(error));
                                }
                            }
                        });
                    }
                }
            });
            return;
        }
        setLoading(true);
        final String cacheKey = ch.url == null ? null : ContentCache.key(
                ContentCache.scope("text", bookId, book.sourceUrl), ch.url);
        final Book bookSnap = book;
        final List<Chapter> chapterList = chapters;
        App.interactive(this::showBusy).execute(() -> request.run(new Runnable() {
            @Override public void run() {
                try {

                    if (seq != chapterLoadSeq) return;
                    String dl = downloadedStore.get(bookId, idx);
                    String cc = null;
                    if ((dl == null || dl.isEmpty()) && cacheKey != null) {
                        cc = contentCache.get(cacheKey);
                    }
                    String txt;
                    DownloadLogic.Source srcKind = DownloadLogic.chooseSource(
                            dl != null && !dl.isEmpty(), cc != null && !cc.isEmpty());
                    switch (srcKind) {
                        case DOWNLOADED:
                            txt = dl;
                            break;
                        case CACHE:
                            txt = cc;
                            break;
                        default:
                            SourceDao dao = new SourceDao(ReaderActivity.this);
                            SourceDao.SourceRow row = bookSnap.sourceUrl == null ? null : dao.getByUrl(bookSnap.sourceUrl);
                            if (row == null || row.rawJson == null) throw new Exception("书源不存在");
                            BookSource src = BookSource.parse(row.rawJson);
                            if (seq != chapterLoadSeq) return;
                            txt = SourceEngine.fetchContent(src, bookSnap.bookUrl, ch.url);

                            if (txt != null && !txt.trim().isEmpty() && cacheKey != null
                                    && seq == chapterLoadSeq && book == bookSnap) {
                                contentCache.put(cacheKey, txt);
                            }
                            break;
                    }

                    if (seq != chapterLoadSeq) return;
                    if (srcKind != DownloadLogic.Source.DOWNLOADED
                            && txt != null && !txt.isEmpty()) {
                        boolean fbOn = Prefs.getBool(ReaderActivity.this,
                                OnlineFallbackFetcher.PREF_KEY_ONLINE_FALLBACK, true);
                        if (OnlineChapterFallback.shouldAttempt(fbOn, txt)) {
                            String backupTxt = null;
                            try {
                                backupTxt = OnlineFallbackFetcher.fetchBackupText(
                                        ReaderActivity.this, bookSnap, chapterList, idx);
                            } catch (Throwable ignored) {
                                backupTxt = null;
                            }
                            if (OnlineChapterFallback.decide(fbOn, txt, backupTxt)
                                    == OnlineChapterFallback.Outcome.USE_BACKUP) {
                                txt = backupTxt;

                                if (cacheKey != null && seq == chapterLoadSeq
                                        && book == bookSnap) {
                                    contentCache.put(cacheKey, txt);
                                }
                            }
                        }
                    }

                    if (txt == null || txt.trim().isEmpty()) {
                        throw new Exception("正文为空（源站未返回内容）");
                    }

                    final String ft = purify(txt, seq);
                    if (seq != chapterLoadSeq) return;
                    App.onMain(new Runnable() {
                        @Override public void run() {

                            if (alive() && seq == chapterLoadSeq) {
                                setLoading(false);
                                showChapter(ft, ch, startOffset);
                            }
                        }
                    });
                } catch (final Exception e) {
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            if (alive() && seq == chapterLoadSeq) {
                                showError("正文加载失败：" + errMsg(e));
                            }
                        }
                    });
                }
            }
        }));
    }

    private void showChapter(String txt, Chapter ch, int startOffset) {
        errorBox.setVisibility(View.GONE);
        currentChapterText = txt;
        if (pendingResumeAnchor != null && ch.index == pendingResumeChapter) {
            startOffset = pendingResumeFraction >= 0
                    ? PositionAnchor.resolveWithFraction(txt,
                            pendingResumeAnchor, pendingResumeFraction)
                    : PositionAnchor.resolve(txt, startOffset,
                            pendingResumeAnchor);
            pendingResumeAnchor = null;
            pendingResumeChapter = -1;
            pendingResumeFraction = -1;
        }
        readerView.setChapterTitle(ch.title == null ? "" : ch.title);
        readerView.setContent(txt, settings, Math.max(0, startOffset));
        asyncPaginatePending = readerView.isPaginating();
        chapterReady = true;
        setLoading(false);
        updateProgressUi();
        saveProgress();
        scheduleAutoRead();
        refreshGlContent();
        if (pendingTts) {
            pendingTts = false;
            beginTts(0);
        }
    }

    private void wireGlView(final GlCurlView view) {
        view.setHost(new GlCurlView.Host() {
            @Override public void onTapZone(int zone) {
                if (zone == 1) toggleMenu();
                else if (zone == 2) nextChapter();
                else if (zone == 0) prevChapter(true);
            }
            @Override public int pageCount() { return readerView.getPageCount(); }
            @Override public void onLongPress() { showBookmarkMenu(); }
            @Override public void onInteraction() { if (readingTracker != null) readingTracker.onInteraction(); wakeGlPolling(); }
        });
        if (glProvider == null) {
            glProvider = new CurlView.PageProvider() {
                @Override public int getPageCount() { return readerView.getPageCount(); }
                @Override public void updatePage(CurlPage page, int width, int height, int index) {
                    ReaderView.GlPageBitmap rendered =
                            readerView.renderPageBitmap(index, chapterIndex, page);
                    Bitmap bmp = rendered == null ? null : rendered.bitmap;
                    boolean cached = rendered != null && rendered.cached;
                    if (bmp == null) {
                        try {
                            bmp = Bitmap.createBitmap(Math.max(1, width), Math.max(1, height),
                                    Bitmap.Config.ARGB_8888);
                            bmp.eraseColor(settings.bgColor());
                        } catch (OutOfMemoryError e) {
                            bmp = null;
                        }
                        cached = false;
                    }
                    if (cached) {
                        page.setTextureBorrowed(bmp, CurlPage.SIDE_BOTH);
                    } else {
                        page.setTexture(bmp, CurlPage.SIDE_BOTH);
                    }
                    page.setColor(android.graphics.Color.argb(110, 230, 230, 230), CurlPage.SIDE_BACK);
                }
            };
        }
        view.setPageProvider(glProvider);
        view.setSizeChangedObserver(new CurlView.SizeChangedObserver() {
            @Override public void onSizeChanged(int w, int h) {
                view.setViewMode(CurlView.SHOW_ONE_PAGE);
                view.setMargins(0f, 0f, 0f, 0f);
                glLastW = w;
                glLastH = h;
                if (glActive && view == glView) {
                    glSync.reset();
                    view.requestRender();
                }
            }
        });
        view.setBackgroundColor(settings.bgColor());
        view.setGlErrorListener(new CurlView.GlErrorListener() {
            @Override public void onGlError(final Throwable t) {
                glHandler.post(new Runnable() {
                    @Override public void run() { onGlFailure(t); }
                });
            }
        });
    }

    private boolean glShouldBeActive() {
        return !glFailedSession && glView != null
                && settings != null && settings.pageAnim == ReaderSettings.PAGE_ANIM_CURL
                && readerView != null && readerView.getPageCount() > 0
                && readerView.getWidth() > 0;
    }

    private void onGlFailure(Throwable t) {
        System.out.println("[TaotaoReader] GL 卷页失败，回落 Canvas: " + t);
        glFailedSession = true;
        glActive = false;
        if (readerView != null) readerView.setGlDriven(false);
        if (glView != null) {
            try { glView.setVisibility(View.GONE); } catch (Throwable ignored) {}
            try { glView.onPause(); } catch (Throwable ignored) {}
        }
        stopGlPolling();
        if (readerView != null) readerView.invalidate();
    }

    private void refreshGlMode() {
        if (glView == null || glFailedSession) return;
        try {
            boolean want = glShouldBeActive();
            if (want && !glActive) {
                glActive = true;
                readerView.setGlDriven(true);
                glSync.reset();
                glView.setBackgroundColor(settings.bgColor());
                glView.setVisibility(View.VISIBLE);
                glView.onResume();
                glView.setPageProvider(glProvider);
                syncGlNow();
                ensureGlPolling();
            } else if (!want && glActive) {
                syncGlNow();
                glActive = false;
                readerView.setGlDriven(false);
                glView.setVisibility(View.GONE);
                glView.onPause();
            } else if (want) {
                ensureGlPolling();
            }
        } catch (Throwable t) {
            onGlFailure(t);
        }
    }

    void refreshGlContent() {
        if (glView == null || glFailedSession) return;
        try {
            refreshGlMode();
            if (!glActive) return;
            glSync.reset();
            glView.setBackgroundColor(settings.bgColor());
            glView.setPageProvider(glProvider);
            syncGlNow();
        } catch (Throwable t) {
            onGlFailure(t);
        }
    }

    private boolean syncGlNow() {
        if (!glActive || glView == null || glFailedSession) return false;
        try {
            GlPageSync.Action a = glSync.decide(glView.getCurrentIndex(),
                    readerView.getCurrentPageIndex(), readerView.getPageCount());
            if (a == GlPageSync.Action.PUSH_TO_GL) {
                glView.setCurrentIndex(glSync.targetIndex());
                return true;
            } else if (a == GlPageSync.Action.PULL_FROM_GL) {
                readerView.setCurrentPageIndex(glSync.targetIndex());
                return true;
            }
            return false;
        } catch (Throwable t) {
            onGlFailure(t);
            return false;
        }
    }

    private String purify(String txt, int seq) {
        if (txt == null || txt.isEmpty()) return txt == null ? "" : txt;
        if (seq != chapterLoadSeq) return txt;
        try {
            List<ReplaceRules.Rule> rules = new ReplaceDao(this).enabledRules();
            if (rules == null || rules.isEmpty()) return txt;
            String out = chapterRules.applyChapter(txt, rules, () -> seq != chapterLoadSeq);
            return out == null ? txt : out;
        } catch (Throwable e) {
            return txt;
        }
    }

    private void nextChapter() {
        if (chapterIndex + 1 < chapters.size()) loadChapter(chapterIndex + 1, 0);
        else Widgets.toast(this, "已经是最后一章");
    }
    private void prevChapter(boolean toEnd) {
        if (chapterIndex - 1 >= 0) {

            loadChapter(chapterIndex - 1, toEnd ? Integer.MAX_VALUE / 2 : 0);
        } else Widgets.toast(this, "已经是第一章");
    }

    void updateProgressUi() {
        if (progressSeek == null || chapters.isEmpty()) return;
        int pc = Math.max(1, readerView.getPageCount());
        double frac = (chapterIndex + (readerView.getCurrentPageIndex() + 1.0) / pc) / chapters.size();
        progressSeek.setProgress((int) Math.round(frac * 1000));
        if (progressChapterTv != null) {
            String t = chapters.get(chapterIndex).title;
            progressChapterTv.setText(t == null ? "" : t);
        }
        if (progressPercentTv != null) {
            progressPercentTv.setText(String.format(Locale.getDefault(), "%.1f%%", frac * 100));
        }
    }

    private void saveProgress() {
        if (!chapterReady || book == null || chapters.isEmpty()) return;

        if (loading) return;

        if (readerView != null && readerView.isPaginating()) return;
        final int ci = chapterIndex;
        final int off = readerView.getCurrentPageStartOffset();
        final String anchor = PositionAnchor.extract(currentChapterText, off);
        final int page = readerView.getCurrentPageIndex();
        final int pages = readerView.getPageCount();
        book.lastChapterIndex = ci;
        book.lastReadOffset = off;
        book.lastReadAnchor = anchor;

        progressSaver.submit(new Runnable() {
            @Override public void run() {
                try {
                    bookDao.updateProgress(bookId, ci, off, anchor);
                    com.taotao.wanxiang.data.ResumeState.save(ReaderActivity.this, bookId,
                            ci, off, page, pages, page == pages - 1);
                } catch (Exception ignored) {}
            }
        });
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        if (readingTracker != null) readingTracker.onInteraction();
        return super.dispatchTouchEvent(ev);
    }

    private void startReadingTimerIfNeeded() {
        if (activityResumed && readingTracker != null
                && (!ttsActive || (ttsPlayer != null && ttsPlayer.isPaused()))) {
            readingTracker.onForeground();
        }
    }

    private void switchToTtsTimer() {
        if (readingTracker != null) readingTracker.onBackground();
        if (ttsTracker != null) ttsTracker.onForeground();
    }

    private void switchToReadingTimer() {
        if (ttsTracker != null) ttsTracker.onBackground();
        startReadingTimerIfNeeded();
    }


    @Override protected void onResume() {
        super.onResume();
        activityResumed = true;
        startReadingTimerIfNeeded();

        if (!myThemeStamp.isEmpty()
                && !myThemeStamp.equals(Design.currentStamp(this))) {
            recreate();
            return;
        }
        if (glView != null && glActive && !glFailedSession) {
            try { glView.onResume(); } catch (Throwable t) { onGlFailure(t); }
        }
        refreshGlMode();
    }

    @Override protected void onPause() {
        super.onPause();
        activityResumed = false;
        if (readingTracker != null) readingTracker.onBackground();

        syncGlNow();
        if (glView != null && glActive) {
            try { glView.onPause(); } catch (Throwable ignored) {}
        }
        stopGlPolling();

        if (autoReadOn) setAutoRead(false);
        saveProgress();
        progressSaver.flush();
    }

    @Override protected void onDestroy() {
        chapterLoadSeq++;
        if (chapterRequest != null) chapterRequest.cancel(App::disconnect);
        if (readingTracker != null) readingTracker.onBackground();
        if (ttsTracker != null) ttsTracker.onBackground();
        stopGlPolling();
        saveProgress();
        progressSaver.flush();
        changeSourceSeq++;

        for (GlassDialog.Handle d : new ArrayList<GlassDialog.Handle>(openDialogs)) {
            try { d.dismiss(); } catch (Exception ignored) {}
        }
        openDialogs.clear();

        if (settingsDialog != null) {
            try { settingsDialog.dismiss(); } catch (Exception ignored) {}
            settingsDialog = null;
        }
        if (glView != null) { try { glView.onPause(); } catch (Exception ignored) {} }
        autoReadHandler.removeCallbacks(autoReadTick);
        settingsPanel.dispose();
        autoReadOn = false;

        if (ttsPlayer != null) { try { ttsPlayer.shutdown(); } catch (Exception ignored) {} ttsPlayer = null; }
        super.onDestroy();
    }

    private static String rateLabel(float r) {
        if (r == 1.0f) return "1.0x";
        if (r == 2.0f) return "2.0x";
        return String.valueOf(r) + "x";
    }

    private String currentChapterTitle() {
        if (chapters.isEmpty() || chapterIndex < 0 || chapterIndex >= chapters.size()) return "";
        String t = chapters.get(chapterIndex).title;
        return t == null ? "" : t;
    }

    private void startReading() {
        if (ttsActive) return;
        if (autoReadOn) setAutoRead(false);
        if (!chapterReady || currentChapterText == null || currentChapterText.trim().isEmpty()) {
            Widgets.toast(this, "本章暂无内容可朗读");
            return;
        }
        List<TtsSegmenter.Segment> segs = TtsSegmenter.segment(currentChapterText);
        if (segs.isEmpty()) { Widgets.toast(this, "本章暂无内容可朗读"); return; }
        int pageOff = readerView.getCurrentPageStartOffset();
        int from = 0;
        for (int i = 0; i < segs.size(); i++) {
            if (segs.get(i).startOffset <= pageOff) from = i; else break;
        }
        beginTts(from);
    }

    private void beginTts(int fromIndex) {
        if (currentChapterText == null || currentChapterText.trim().isEmpty()) {

            pendingTts = false;
            ttsActive = false;
            ttsSegments = null;
            if (ttsBar != null) ttsBar.setVisibility(View.GONE);
            switchToReadingTimer();
            return;
        }
        ttsSegments = TtsSegmenter.segment(currentChapterText);
        if (ttsSegments.isEmpty()) {
            pendingTts = false;
            ttsActive = false;
            ttsSegments = null;
            if (ttsBar != null) ttsBar.setVisibility(View.GONE);
            switchToReadingTimer();
            return;
        }
        int from = Math.max(0, Math.min(fromIndex, ttsSegments.size() - 1));
        ttsActive = true;
        ensureTtsBar();

        if (menuVisible) setMenuVisible(false);
        if (topBar != null) topBar.setVisibility(View.GONE);
        if (bottomBar != null) bottomBar.setVisibility(View.GONE);
        if (ttsTitleTv != null) ttsTitleTv.setText(ttsTitleTv.getContext().getString(R.string.reading_aloud,
                currentChapterTitle()));
        if (ttsPauseBtn != null) ttsPauseBtn.setText("暂停");
        if (ttsRateBtn != null) ttsRateBtn.setText(rateLabel(TTS_RATES[ttsRateIdx]));
        if (ttsBar != null) ttsBar.setVisibility(View.VISIBLE);
        switchToTtsTimer();
        ensureTtsPlayer();

        com.taotao.wanxiang.music.MusicPlayer.pauseForExternal(this,
                com.taotao.wanxiang.music.AudioOwnership.OWNER_TTS);
        if (ttsPlayer != null) ttsPlayer.start(ttsSegments, from, TTS_RATES[ttsRateIdx]);
    }

    private void openTtsSettings() {
        try {

            startActivity(new Intent("android.settings.TTS_SETTINGS"));
        } catch (Exception e) {
            try {
                startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));
            } catch (Exception ignored) {}
            Widgets.toast(this, "无法打开系统设置，请手动到设置中查找「文字转语音」");
        }
    }

    private void ensureTtsPlayer() {
        if (ttsPlayer != null) return;
        ttsPlayer = new TtsPlayer(this, new TtsPlayer.Listener() {
            @Override public void onReady() {

            }
            @Override public void onUnavailable(String reason) {

                boolean langIssue = ttsPlayer != null && ttsPlayer.isNoChineseEngine();

                if (ttsPlayer != null) {
                    try { ttsPlayer.shutdown(); } catch (Exception ignored) {}
                    ttsPlayer = null;
                }
                if (!alive()) return;
                Widgets.toast(ReaderActivity.this, reason == null ? "朗读不可用" : reason);
                try {
                    if (langIssue) {
                        trackDialog(new GlassDialog.Builder(ReaderActivity.this)
                                .title("朗读不可用")
                                .message(reason == null
                                        ? "设备上的语音引擎均不支持中文" : reason)
                                .negative("去设置", () -> openTtsSettings())
                                .positive("知道了", null)
                                .show());
                    } else {
                        trackDialog(GlassDialog.info(ReaderActivity.this, "朗读不可用",
                                "设备未安装中文语音引擎或缺少语音数据，可到系统设置→语言与输入法→文字转语音中安装后重试"));
                    }
                } catch (Exception ignored) {}
                ttsActive = false;
                pendingTts = false;
                if (ttsBar != null) ttsBar.setVisibility(View.GONE);
                switchToReadingTimer();
            }
            @Override public void onSegmentStart(int index) {
                if (!alive()) return;

                if (ttsPauseBtn != null) {
                    ttsPauseBtn.setText(ttsPlayer != null && ttsPlayer.isPaused() ? "继续" : "暂停");
                }
                if (ttsSegments == null || index < 0 || index >= ttsSegments.size()) return;
                int off = ttsSegments.get(index).startOffset;

                if (readerView.pageIndexForOffset(off) != readerView.getCurrentPageIndex()) {
                    readerView.jumpToOffset(off);
                }
            }
            @Override public void onFinished() {
                if (!alive()) return;
                if (chapterIndex + 1 < chapters.size()) {
                    pendingTts = true;
                    loadChapter(chapterIndex + 1, 0);
                } else {
                    stopReading();
                    Widgets.toast(ReaderActivity.this, "朗读完毕");
                }
            }
            @Override public void onStopped() {

            }
            @Override public void onPlaybackFailed(String reason) {

                if (!alive()) return;
                stopReading();
                Widgets.toast(ReaderActivity.this,
                        reason == null ? "朗读失败" : reason);
            }
        });
    }

    private void toggleTtsPause() {
        if (ttsPlayer == null) return;
        if (ttsPlayer.isSpeaking()) {
            ttsPlayer.pause();
            if (ttsTracker != null) ttsTracker.onBackground();
            if (activityResumed && readingTracker != null) readingTracker.onForeground();
            if (ttsPauseBtn != null) ttsPauseBtn.setText("继续");
        } else if (ttsPlayer.isPaused()) {
            if (readingTracker != null) readingTracker.onBackground();
            if (ttsTracker != null) ttsTracker.onForeground();
            ttsPlayer.resume();
            if (ttsPauseBtn != null) ttsPauseBtn.setText("暂停");
        }
    }

    private void cycleTtsRate() {
        ttsRateIdx = (ttsRateIdx + 1) % TTS_RATES.length;
        Prefs.putInt(this, "tts_rate_idx", ttsRateIdx);
        if (ttsRateBtn != null) ttsRateBtn.setText(rateLabel(TTS_RATES[ttsRateIdx]));
        if (ttsPlayer != null) ttsPlayer.setRate(TTS_RATES[ttsRateIdx]);
    }

    private void stopReading() {
        pendingTts = false;
        ttsActive = false;
        if (ttsPlayer != null) { try { ttsPlayer.stop(); } catch (Exception ignored) {} }
        if (ttsBar != null) ttsBar.setVisibility(View.GONE);
        switchToReadingTimer();
    }

    private static String errMsg(Exception e) {
        if (e != null) {
            e.printStackTrace();
        }
        return com.taotao.wanxiang.util.FriendlyError.of(e);
    }

    private static final int REQUEST_OVERVIEW = 4101;
    private static final int REQUEST_EXPORT_TXT = 4102;
    private static final int REQUEST_EXPORT_MD = 4103;

    private void openOverview() {
        if (book == null || !book.isEpubLocal()) return;
        saveProgress();
        android.content.Intent intent = new android.content.Intent(
                this, ChapterOverviewActivity.class);
        intent.putExtra(ChapterOverviewActivity.EXTRA_BOOK_ID, bookId);
        intent.putExtra(ChapterOverviewActivity.EXTRA_CURRENT_CHAPTER, chapterIndex);
        startActivityForResult(intent, REQUEST_OVERVIEW);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
                                    android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if ((requestCode == REQUEST_EXPORT_TXT || requestCode == REQUEST_EXPORT_MD)
                && resultCode == RESULT_OK && data != null
                && data.getData() != null) {
            writeBookmarkExport(data.getData(),
                    requestCode == REQUEST_EXPORT_MD);
            return;
        }
        if (requestCode == REQUEST_OVERVIEW && resultCode == RESULT_OK && data != null) {
            int target = data.getIntExtra(
                    ChapterOverviewActivity.EXTRA_CHAPTER_INDEX, -1);
            if (target >= 0 && target < chapters.size()) {
                if (menuVisible) setMenuVisible(false);
                pendingResumeAnchor = null;
                pendingResumeChapter = -1;
                pendingResumeFraction = -1;
                loadChapter(target, 0);
            }
        }
    }

    private BookmarkDao bookmarkDao() {
        return new BookmarkDao(this);
    }

    private void showBookmarkMenu() {
        if (!alive() || chapters.isEmpty()) return;
        trackDialog(new GlassDialog.Builder(this)
                .title("书签笔记")
                .items(new String[]{"添加书签", "划线笔记", "书签列表"},
                        new GlassDialog.ItemListener() {
                            @Override public void onItem(int index) {
                                if (index == 0) addBookmarkHere();
                                else if (index == 1) showHighlightPicker();
                                else showBookmarks();
                            }
                        })
                .colors(settings.bgColor(), primaryColor(), secondaryColor(),
                        Design.accent)
                .show());
    }

    private void addBookmarkHere() {
        if (!chapterReady || chapters.isEmpty() || currentChapterText.isEmpty()) {
            Widgets.toast(this, "正文未加载");
            return;
        }
        final Bookmark b = new Bookmark();
        b.bookId = bookId;
        b.chapterIndex = chapterIndex;
        b.charOffset = readerView.getCurrentPageStartOffset();
        b.endOffset = readerView.getCurrentPageEndOffset();
        b.kind = Bookmark.KIND_BOOKMARK;
        b.chapterTitle = currentChapterTitle();
        b.excerpt = BookmarkLogic.excerptOf(currentChapterText, b.charOffset);
        b.note = "";
        b.anchor = PositionAnchor.extract(currentChapterText, b.charOffset);
        App.interactive(() -> Widgets.toast(this, "任务繁忙，请稍后重试")).execute(new Runnable() {
            @Override public void run() {
                BookmarkDao dao = bookmarkDao();
                final boolean dup = dao.exists(b.bookId, b.kind,
                        b.chapterIndex, b.charOffset);
                final long id = dup ? -1 : dao.insert(b);
                App.onMain(new Runnable() {
                    @Override public void run() {
                        if (!alive()) return;
                        Widgets.toast(ReaderActivity.this,
                                dup ? "此处已有书签"
                                        : (id > 0 ? "已添加书签" : "添加失败"));
                    }
                });
            }
        });
    }

    private void showHighlightPicker() {
        if (!chapterReady || chapters.isEmpty() || currentChapterText.isEmpty()) {
            Widgets.toast(this, "正文未加载");
            return;
        }
        final List<BookmarkLogic.Segment> segs = BookmarkLogic.paragraphsOf(
                currentChapterText, readerView.getCurrentPageStartOffset(),
                readerView.getCurrentPageEndOffset());
        if (segs.isEmpty()) {
            Widgets.toast(this, "本页无可选段落");
            return;
        }
        ListView lv = new ListView(this);
        final List<String> lines = new ArrayList<String>();
        for (BookmarkLogic.Segment seg : segs) {
            lines.add(BookmarkLogic.collapse(seg.text));
        }
        lv.setAdapter(bookmarkListAdapter(lines));
        final GlassDialog.Handle[] dlg = new GlassDialog.Handle[1];
        final int selectionSeq = chapterLoadSeq;
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v,
                                              int pos, long id) {
                if (dlg[0] != null) dlg[0].dismiss();
                if (selectionSeq == chapterLoadSeq) showNoteEditor(segs.get(pos), null);
            }
        });
        dlg[0] = trackDialog(new GlassDialog.Builder(this)
                .title("划线笔记")
                .content(lv)
                .colors(settings.bgColor(), primaryColor(), secondaryColor(),
                        Design.accent)
                .build());
        dlg[0].show();
    }

    private ArrayAdapter<String> bookmarkListAdapter(final List<String> lines) {
        return new ArrayAdapter<String>(this,
                android.R.layout.simple_list_item_1, lines) {
            @Override public View getView(int pos, View cv, ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, cv, parent);
                t.setTextSize(15);
                t.setMinHeight(dp(48));
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setPadding(dp(Design.SPACE_PAGE), dp(Design.SPACE_SM),
                        dp(Design.SPACE_PAGE), dp(Design.SPACE_SM));
                t.setMaxLines(3);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setTextColor(primaryColor());
                return t;
            }
        };
    }

    private void showNoteEditor(final BookmarkLogic.Segment seg,
                                final Bookmark existing) {
        final int editorSeq = chapterLoadSeq;
        final EditText input = new EditText(this);
        input.setHint("备注");
        input.setText(existing == null || existing.note == null
                ? "" : existing.note);
        input.setSelection(input.getText().length());
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setTextSize(15);
        input.setTextColor(primaryColor());
        input.setHintTextColor(secondaryColor());
        input.setPadding(dp(Design.SPACE_ITEM), dp(Design.SPACE_SM),
                dp(Design.SPACE_ITEM), dp(Design.SPACE_SM));
        trackDialog(new GlassDialog.Builder(this)
                .title(existing == null ? "划线笔记" : "编辑备注")
                .content(input)
                .negative("取消", null)
                .positive("保存", new GlassDialog.ButtonListener() {
                    @Override public void onClick() {
                        String note = input.getText() == null ? ""
                                : input.getText().toString();
                        if (existing != null) {
                            saveNote(existing, note);
                        } else if (editorSeq == chapterLoadSeq) {
                            saveHighlight(seg, note);
                        }
                    }
                })
                .colors(settings.bgColor(), primaryColor(), secondaryColor(),
                        Design.accent)
                .show());
    }

    private void saveHighlight(BookmarkLogic.Segment seg, String note) {
        if (!chapterReady || seg.start < 0 || seg.end > currentChapterText.length()) return;
        final Bookmark b = new Bookmark();
        b.bookId = bookId;
        b.chapterIndex = chapterIndex;
        b.charOffset = seg.start;
        b.endOffset = seg.end;
        b.kind = Bookmark.KIND_HIGHLIGHT;
        b.chapterTitle = currentChapterTitle();
        b.excerpt = seg.text;
        b.note = note;
        b.anchor = PositionAnchor.extract(currentChapterText, seg.start);
        App.interactive(() -> Widgets.toast(this, "任务繁忙，请稍后重试")).execute(new Runnable() {
            @Override public void run() {
                BookmarkDao dao = bookmarkDao();
                final boolean dup = dao.exists(b.bookId, b.kind,
                        b.chapterIndex, b.charOffset);
                final long id = dup ? -1 : dao.insert(b);
                App.onMain(new Runnable() {
                    @Override public void run() {
                        if (alive()) {
                            Widgets.toast(ReaderActivity.this,
                                    dup ? "此处已有划线"
                                            : (id > 0 ? "已保存划线"
                                                    : "保存失败"));
                        }
                    }
                });
            }
        });
    }

    private void saveNote(final Bookmark existing, final String note) {
        App.interactive(() -> Widgets.toast(this, "任务繁忙，请稍后重试")).execute(new Runnable() {
            @Override public void run() {
                final boolean ok = bookmarkDao().updateNote(existing.id, note);
                App.onMain(new Runnable() {
                    @Override public void run() {
                        if (alive()) {
                            Widgets.toast(ReaderActivity.this,
                                    ok ? "备注已保存" : "保存失败");
                        }
                    }
                });
            }
        });
    }

    private void showBookmarks() {
        App.interactive(() -> Widgets.toast(this, "任务繁忙，请稍后重试")).execute(new Runnable() {
            @Override public void run() {
                final List<Bookmark> items = bookmarkDao().listByBook(bookId);
                App.onMain(new Runnable() {
                    @Override public void run() {
                        if (alive()) showBookmarkList(items);
                    }
                });
            }
        });
    }

    private void showBookmarkList(final List<Bookmark> items) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        final GlassDialog.Handle[] dlg = new GlassDialog.Handle[1];
        TextView addB = btn("添加书签");
        TextView hlB = btn("划线笔记");
        TextView exportB = btn("导出");
        addB.setTextColor(primaryColor());
        hlB.setTextColor(primaryColor());
        exportB.setTextColor(primaryColor());
        addB.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (dlg[0] != null) dlg[0].dismiss();
                addBookmarkHere();
            }
        });
        hlB.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (dlg[0] != null) dlg[0].dismiss();
                showHighlightPicker();
            }
        });
        exportB.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (dlg[0] != null) dlg[0].dismiss();
                showExportPicker(items);
            }
        });
        LinearLayout.LayoutParams alp =
                new LinearLayout.LayoutParams(0, -2, 1f);
        actions.addView(addB, alp);
        actions.addView(hlB, alp);
        actions.addView(exportB, alp);
        box.addView(actions);
        if (items.isEmpty()) {
            TextView empty = label("暂无书签", 15);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(Design.SPACE_PAGE), dp(Design.SPACE_SECTION),
                    dp(Design.SPACE_PAGE), dp(Design.SPACE_SECTION));
            box.addView(empty);
        } else {
            ListView lv = new ListView(this);
            final List<String> lines = new ArrayList<String>();
            for (Bookmark b : items) lines.add(BookmarkLogic.listLine(b));
            lv.setAdapter(bookmarkListAdapter(lines));
            lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
                @Override public void onItemClick(AdapterView<?> p, View v,
                                                  int pos, long id) {
                    if (dlg[0] != null) dlg[0].dismiss();
                    jumpToBookmark(items.get(pos));
                }
            });
            lv.setOnItemLongClickListener(
                    new AdapterView.OnItemLongClickListener() {
                        @Override public boolean onItemLongClick(
                                AdapterView<?> p, View v, int pos, long id) {
                            showBookmarkItemMenu(items.get(pos), dlg[0]);
                            return true;
                        }
                    });
            box.addView(lv, new LinearLayout.LayoutParams(-1, dp(420)));
        }
        dlg[0] = trackDialog(new GlassDialog.Builder(this)
                .title("书签笔记")
                .content(box)
                .colors(settings.bgColor(), primaryColor(), secondaryColor(),
                        Design.accent)
                .build());
        dlg[0].show();
    }

    private void showBookmarkItemMenu(final Bookmark b,
                                      final GlassDialog.Handle listDlg) {
        final String[] menu = b.isHighlight()
                ? new String[]{"跳转", "编辑备注", "删除"}
                : new String[]{"跳转", "删除"};
        trackDialog(new GlassDialog.Builder(this)
                .title(BookmarkLogic.kindLabel(b))
                .items(menu, new GlassDialog.ItemListener() {
                    @Override public void onItem(int index) {
                        String pick = menu[index];
                        if ("跳转".equals(pick)) {
                            if (listDlg != null) listDlg.dismiss();
                            jumpToBookmark(b);
                        } else if ("编辑备注".equals(pick)) {
                            if (listDlg != null) listDlg.dismiss();
                            showNoteEditor(null, b);
                        } else {
                            deleteBookmark(b, listDlg);
                        }
                    }
                })
                .dangerItem(menu.length - 1)
                .colors(settings.bgColor(), primaryColor(), secondaryColor(),
                        Design.accent)
                .show());
    }

    private void deleteBookmark(final Bookmark b,
                                final GlassDialog.Handle listDlg) {
        App.interactive(() -> Widgets.toast(this, "任务繁忙，请稍后重试")).execute(new Runnable() {
            @Override public void run() {
                final boolean ok = bookmarkDao().delete(b.id);
                App.onMain(new Runnable() {
                    @Override public void run() {
                        if (!alive()) return;
                        Widgets.toast(ReaderActivity.this,
                                ok ? "已删除" : "删除失败");
                        if (ok && listDlg != null) {
                            listDlg.dismiss();
                            showBookmarks();
                        }
                    }
                });
            }
        });
    }

    private void jumpToBookmark(Bookmark b) {
        if (b == null || chapters.isEmpty()) return;
        int target = Math.max(0, Math.min(b.chapterIndex, chapters.size() - 1));
        if (menuVisible) setMenuVisible(false);
        if (target == chapterIndex && !currentChapterText.isEmpty()) {
            int off = PositionAnchor.resolve(currentChapterText,
                    b.charOffset, b.anchor);
            readerView.jumpToOffset(off);
            updateProgressUi();
            saveProgress();
        } else {
            pendingResumeAnchor = b.anchor;
            pendingResumeChapter = target;
            pendingResumeFraction = -1;
            loadChapter(target, b.charOffset);
        }
    }

    private void showExportPicker(final List<Bookmark> items) {
        if (items.isEmpty()) {
            Widgets.toast(this, "暂无书签");
            return;
        }
        trackDialog(new GlassDialog.Builder(this)
                .title("导出书签笔记")
                .items(new String[]{"TXT", "Markdown"},
                        new GlassDialog.ItemListener() {
                            @Override public void onItem(int index) {
                                startBookmarkExport(index == 1);
                            }
                        })
                .colors(settings.bgColor(), primaryColor(), secondaryColor(),
                        Design.accent)
                .show());
    }

    private void startBookmarkExport(boolean markdown) {
        android.content.Intent intent = new android.content.Intent(
                android.content.Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        intent.setType(markdown ? "text/markdown" : "text/plain");
        intent.putExtra(android.content.Intent.EXTRA_TITLE,
                BookmarkLogic.exportFileName(
                        book == null ? "" : book.name, markdown));
        try {
            startActivityForResult(intent,
                    markdown ? REQUEST_EXPORT_MD : REQUEST_EXPORT_TXT);
        } catch (android.content.ActivityNotFoundException e) {
            Widgets.toastLong(this, "这台设备没有文件选择器，无法导出");
        }
    }

    private void writeBookmarkExport(final android.net.Uri uri,
                                     final boolean markdown) {
        App.interactive(() -> Widgets.toast(this, "任务繁忙，请稍后重试")).execute(new Runnable() {
            @Override public void run() {
                try {
                    List<Bookmark> items = bookmarkDao().listByBook(bookId);
                    String name = book == null ? "" : book.name;
                    String body = markdown
                            ? BookmarkLogic.exportMarkdown(name, items)
                            : BookmarkLogic.exportTxt(name, items);
                    try (java.io.OutputStream out = getContentResolver()
                            .openOutputStream(uri, "wt")) {
                        if (out == null) throw new Exception("无法写入所选文件");
                        out.write(body.getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    }
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            if (alive()) {
                                Widgets.toast(ReaderActivity.this, "已导出");
                            }
                        }
                    });
                } catch (final Exception e) {
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            if (alive()) {
                                Widgets.toastLong(ReaderActivity.this,
                                        "导出失败：" + errMsg(e));
                            }
                        }
                    });
                }
            }
        });
    }

    private void showToc() {
        if (chapters.isEmpty()) return;
        ListView lv = new ListView(this);
        final List<String> titles = new ArrayList<String>();
        for (Chapter c : chapters) titles.add(c.title == null ? "" : c.title);
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, titles) {
            @Override public View getView(int pos, View cv, ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, cv, parent);
                boolean cur = pos == chapterIndex;
                t.setTextSize(15);
                t.setMinHeight(dp(48));
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setPadding(dp(Design.SPACE_PAGE), dp(Design.SPACE_SM), dp(Design.SPACE_PAGE), dp(Design.SPACE_SM));
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setTextColor(cur ? Design.accent : primaryColor());
                if (cur) t.setText(t.getContext().getString(R.string.chapter_current,
                        titles.get(pos)));
                return t;
            }
        };
        lv.setAdapter(ad);
        lv.setSelection(chapterIndex);

        final GlassDialog.Handle[] dlg = new GlassDialog.Handle[1];
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (dlg[0] != null) dlg[0].dismiss();
                loadChapter(pos, 0);
            }
        });
        dlg[0] = trackDialog(new GlassDialog.Builder(this)
                .title("目录")
                .content(lv)
                .colors(settings.bgColor(), primaryColor(), secondaryColor(), Design.accent)
                .build());
        dlg[0].show();
    }

    private void onDownloadClicked() {
        if (book == null) return;
        DownloadUi.show(this, book, null,
                new int[]{settings.bgColor(), primaryColor(), secondaryColor(), Design.accent});
    }

    private void onChangeSourceClicked() {
        if (book == null) return;
        if (book.type != 1) { Widgets.toast(this, "本地书籍无需换源"); return; }
        showChangeSource();
    }

    private GlassDialog.Handle loadingDialog(String title, String msg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(Design.SPACE_XS), dp(Design.SPACE_SM), dp(Design.SPACE_XS), dp(Design.SPACE_SM));
        box.addView(new ProgressBar(this));
        TextView t = label(msg, 14);
        t.setTextColor(secondaryColor());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(Design.SPACE_ITEM);
        box.addView(t, lp);
        GlassDialog.Handle d = trackDialog(new GlassDialog.Builder(this)
                .title(title)
                .content(box)
                .cancelable(false)
                .colors(settings.bgColor(), primaryColor(), secondaryColor(), Design.accent)
                .build());
        d.show();
        return d;
    }

    private java.util.concurrent.Executor sourceTask(GlassDialog.Handle dialog) {
        return App.interactive(() -> {
            dialog.dismiss();
            if (alive()) Widgets.toast(this, "任务繁忙，请稍后重试");
        });
    }

    private void showChangeSource() {
        final int token = ++changeSourceSeq;
        final GlassDialog.Handle loading = loadingDialog("换源", "正在搜索其他书源…");
        final String name = book.name == null ? "" : book.name;
        final String author = book.author == null ? "" : book.author;
        final String exclude = book.sourceUrl;
        sourceTask(loading).execute(new Runnable() {
            @Override public void run() {
                final List<SourceChanger.Scored> ranked;
                try {
                    ranked = SourceSwitchHelper.searchCandidates(ReaderActivity.this, name, author, exclude);
                } catch (Exception e) {
                    App.onMain(() -> {
                        loading.dismiss();
                        if (alive() && token == changeSourceSeq) {
                            Widgets.toast(ReaderActivity.this, "换源失败：" + errMsg(e));
                        }
                    });
                    return;
                }
                App.onMain(new Runnable() {
                    @Override public void run() {
                        loading.dismiss();

                        if (!alive() || token != changeSourceSeq) return;
                        if (ranked == null || ranked.isEmpty()) {
                            Widgets.toast(ReaderActivity.this, "未找到可换的书源");
                            return;
                        }
                        showSourceCandidates(ranked);
                    }
                });
            }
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
                t.setTextSize(15);
                t.setMinHeight(dp(48));
                t.setGravity(Gravity.CENTER_VERTICAL);
                t.setPadding(dp(Design.SPACE_PAGE), dp(Design.SPACE_SM), dp(Design.SPACE_PAGE), dp(Design.SPACE_SM));
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setTextColor(primaryColor());
                return t;
            }
        };
        lv.setAdapter(ad);
        final GlassDialog.Handle[] dlg = new GlassDialog.Handle[1];
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (dlg[0] != null) dlg[0].dismiss();
                doSwitchSource(ranked.get(pos));
            }
        });
        dlg[0] = trackDialog(new GlassDialog.Builder(this)
                .title("选择新书源")
                .content(lv)
                .colors(settings.bgColor(), primaryColor(), secondaryColor(), Design.accent)
                .build());
        dlg[0].show();
    }

    private void doSwitchSource(final SourceChanger.Scored target) {
        final int token = ++changeSourceSeq;
        final GlassDialog.Handle loading = loadingDialog("换源", "正在切换书源…");
        final Book curBook = book;
        final List<Chapter> curChapters = chapters;
        final int curIndex = chapterIndex;
        final int switchOffset = readerView == null ? 0
                : readerView.getCurrentPageStartOffset();
        final String switchAnchor = PositionAnchor.extract(currentChapterText,
                switchOffset);
        final double switchFraction = PositionAnchor.fractionOf(
                currentChapterText, switchOffset);
        sourceTask(loading).execute(new Runnable() {
            @Override public void run() {
                try {
                    final SourceSwitchHelper.Result r = SourceSwitchHelper.switchBook(
                            ReaderActivity.this, curBook, curChapters, curIndex,
                            target.book, switchAnchor);
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            loading.dismiss();
                            if (!alive() || token != changeSourceSeq) return;
                            book = r.book;
                            chapters = r.chapters;
                            if (menuVisible) setMenuVisible(false);
                            pendingResumeAnchor = switchAnchor;
                            pendingResumeChapter = r.map.index;
                            pendingResumeFraction = switchFraction;
                            loadChapter(r.map.index, 0);
                            String tip = "已换源到 " + r.sourceName;
                            if (r.map.exact) tip += "，已定位到相同章节";
                            else if (r.map.index > 0) tip += "，未能精确匹配章节，已按进度定位";
                            else tip += "，未能精确匹配章节，从第一章开始";
                            Widgets.toast(ReaderActivity.this, tip);
                        }
                    });
                } catch (final Exception e) {
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            loading.dismiss();
                            if (alive() && token == changeSourceSeq) {
                                Widgets.toast(ReaderActivity.this, "换源失败：" + errMsg(e));
                            }
                        }
                    });
                }
            }
        });
    }

    void applyBrightness() {
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = settings.brightness < 0f
                    ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    : settings.brightness;
            getWindow().setAttributes(lp);
        } catch (Exception ignored) {}
    }

    void setAutoRead(boolean on) {
        if (on && ttsActive) {
            Widgets.toast(this, "朗读中，不能同时自动阅读");
            refreshAutoReadBtn();
            return;
        }
        autoReadOn = on;
        autoReadPaused = on && menuVisible;
        scheduleAutoRead();
        refreshAutoReadBtn();
    }

    void scheduleAutoRead() {
        autoReadHandler.removeCallbacks(autoReadTick);
        if (autoReadOn && !autoReadPaused && !menuVisible && alive()) {
            autoReadHandler.postDelayed(
                    autoReadTick, AutoReadPolicy.intervalMs(settings.autoReadSpeedIdx));
        }
    }

    private void pauseAutoReadForOverlay() {
        if (!autoReadOn) return;
        autoReadPaused = true;
        autoReadHandler.removeCallbacks(autoReadTick);
        refreshAutoReadBtn();
    }

    private void resumeAutoReadAfterOverlay() {
        if (!autoReadOn) return;
        autoReadPaused = false;
        scheduleAutoRead();
        refreshAutoReadBtn();
    }

}
