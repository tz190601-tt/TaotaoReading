package com.taotao.reading.reader;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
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

/**
 * 漫画阅读器（v2.1.0）：只服务 bookSourceType=2 的在线漫画书，入口由
 * ui.ReaderRouter 分流，文字书绝不进这里。
 *
 * <p>形态：默认竖读滚动（图片纵向拼接、按宽高比先占位后加载），可切
 * 分页模式（一页一图、点按左右/滑动翻页）。点按中央呼出玻璃菜单栏
 * （与文字阅读器同风格）：目录、竖读/分页切换、上一话/下一话。</p>
 *
 * <p>数据：章节图片清单复用文字书的正文缓存通道——DownloadedStore /
 * ContentCache 里漫画章节存的是「每行一个图片 URL」的清单文本
 * （语义借用，见 {@link ComicPages} 类注释），打开章节时拆行成页；
 * 清单未命中才走 {@link SourceEngine#fetchComicImages} 在线抓取。
 * 图片本体走 {@link ComicImageLoader}（内存+磁盘两级缓存、带防盗链
 * 请求头）。进度：章序走 BookDao.updateProgress，页位置编码串
 * （{@link ComicProgress}）存 Prefs，零改表。</p>
 */
public class ComicReaderActivity extends Activity {

    /** 阅读模式：竖读滚动。 */
    private static final int MODE_SCROLL = 0;
    /** 阅读模式：分页。 */
    private static final int MODE_PAGE = 1;
    private static final String PREF_MODE = "comic_reader_mode";

    private long bookId;
    private Book book;
    private BookDao bookDao;
    private ContentCache contentCache;
    private DownloadedStore downloadedStore;

    private List<Chapter> chapters = new ArrayList<>();
    private int chapterIndex;
    private List<String> pageUrls = new ArrayList<>();
    private int loadSeq;

    // v2.3.16 自愈（D 包）：本章内容是否来自整本下载（本地书不触发换源）、
    // 本章是否已试过自动换源（防失败循环）、分页模式下失败过的页集合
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

    // UI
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

    /** 竖读模式下单页的视图槽：占位高度先行，尺寸/位图到位后校正。 */
    private static class PageSlot {
        FrameLayout box;
        ImageView image;
        TextView label;
        String url;
        int width;
        int height;
        boolean sizeKnown;
        boolean loaded;
        boolean loadRequested;
        /** v2.3.16：终局失败标记（加载器内部重试后仍失败），供整章失败率统计。 */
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

    // ------------------------------------------------------------------
    // UI 构建
    // ------------------------------------------------------------------

    private TextView btn(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        // v2.2.1：与文字阅读器同口径——强制单行不折行，横向 padding 收到
        // SPACE_XS，防「上一话」等三字标签被均分窄钮挤折行
        t.setSingleLine(true);
        t.setMaxLines(1);
        t.setPadding(dp(Design.SPACE_XS), dp(Design.SPACE_SM),
                dp(Design.SPACE_XS), dp(Design.SPACE_SM));
        t.setTextColor(0xFFEDEDED);
        // v2.3.10：同文字阅读器——菜单栏衬底降到弹窗同级 0x08 后，
        // 栏内文字（纸面恒黑、恒浅字）统一带黑影兜底对比
        GlassHelper.applyGlassTextShadow(t, true);
        t.setClickable(true);
        return t;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        blurTarget = new BlurTarget(this);
        root.addView(blurTarget, new FrameLayout.LayoutParams(-1, -1));

        // 竖读层
        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        pageList = new LinearLayout(this);
        pageList.setOrientation(LinearLayout.VERTICAL);
        pageList.setBackgroundColor(Color.BLACK);
        scrollView.addView(pageList, new FrameLayout.LayoutParams(-1, -2));
        scrollView.setOnScrollChangeListener((v, sx, sy, osx, osy) -> {
            if (mode == MODE_SCROLL) {
                onScrollSettled(sy, true);
            }
        });
        // 点按中央呼出菜单：手势监听只观察不拦截，滚动照常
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

        // 分页层
        pageBox = new FrameLayout(this);
        pageBox.setBackgroundColor(Color.BLACK);
        pageImage = new ImageView(this);
        pageImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pageBox.addView(pageImage, new FrameLayout.LayoutParams(-1, -1));
        final android.view.GestureDetector pageGesture = new android.view.GestureDetector(this,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(MotionEvent e) {
                        // 必须消费 DOWN：pageBox 是普通 FrameLayout，不消费 DOWN
                        // 就收不到后续 UP，onSingleTapUp/onFling 永不触发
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

        // 顶栏：v2.3.1 起与文字阅读器共用 GlassBar.createReaderBar 统一装配（漫画纸面恒黑传 dark=true）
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
        GlassHelper.applyGlassTextShadow(titleTv, true); // v2.3.10 同 btn()
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        chapterTv = new TextView(this);
        chapterTv.setTextSize(12);
        chapterTv.setTextColor(0xFFBDBDBD);
        GlassHelper.applyGlassTextShadow(chapterTv, true); // v2.3.10 同 btn()
        chapterTv.setSingleLine(true);
        chapterTv.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(titleTv);
        titles.addView(chapterTv);
        topIn.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        pageIndicator = new TextView(this);
        pageIndicator.setTextSize(12);
        pageIndicator.setTextColor(0xFFBDBDBD);
        GlassHelper.applyGlassTextShadow(pageIndicator, true); // v2.3.10 同 btn()
        topIn.addView(pageIndicator);
        topBar.addView(topIn, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        tp.setMargins(dp(Design.SPACE_ITEM), dp(Design.SPACE_SM), dp(Design.SPACE_ITEM), 0);
        root.addView(topBar, tp);

        // 底栏
        bottomBar = GlassBar.createReaderBar(this, blurTarget, true); // v2.3.1 同顶栏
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

        // 加载/错误层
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
        errorBox.setOnClickListener(v -> loadChapter(chapterIndex));
        root.addView(errorBox, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        topBar.setVisibility(View.GONE);
        bottomBar.setVisibility(View.GONE);
        setContentView(root);
        // v2.2.2：顶栏状态栏避让（与文字阅读器同口径，此前漫画阅读器缺
        // 这一段）：菜单展开会 showSystemBars，顶栏固定 SPACE_SM 顶边距
        // 会直接顶到状态栏/挖孔区下方甚至重叠。insets 到达时把顶边距
        // 改为 状态栏高 + SPACE_SM，标题行留出安全间距；操作行（上一话/
        // 目录/分页/下一话）本就在底部栏，不受影响。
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

    // ------------------------------------------------------------------
    // 沉浸/菜单
    // ------------------------------------------------------------------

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

    // ------------------------------------------------------------------
    // 数据加载
    // ------------------------------------------------------------------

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
        // 存量 tocUrl 若其实是详情页地址（源把 tocUrl 藏在详情页规则里），
        // 重新推导，避免拿详情页当目录页解析出空目录且永不自愈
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
        if (chapters.isEmpty() || idx < 0 || idx >= chapters.size()) {
            return;
        }
        chapterIndex = idx;
        final int seq = ++loadSeq;
        final Chapter ch = chapters.get(idx);
        if (chapterTv != null) {
            chapterTv.setText(ch.title == null ? "" : ch.title);
        }
        // 恢复位置：本章的页位置编码串（与章序分开存，见 ComicProgress）
        restorePos = ComicProgress.decode(
                Prefs.getString(this, posKey(idx), ""));
        restorePending = true;
        userScrolled = false;
        healTriedForChapter = false; // v2.3.16：每章给一次自动换源机会
        setLoading(true);
        App.io().execute(() -> {
            try {
                // 与文字阅读器同优先级：整本下载 > 正文缓存 > 在线抓取；
                // 三处存的都是图片清单文本（语义借用，见 ComicPages 注释）
                String dlText = downloadedStore.get(bookId, idx);
                final boolean fromDownload = dlText != null && !dlText.isEmpty();
                String listText = fromDownload ? dlText
                        : (ch.url == null ? null : contentCache.get(ch.url));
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
                    if (ch.url != null) {
                        contentCache.put(ch.url, ComicPages.joinImages(urls));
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
                // v2.3.16 自愈（D 包第 1 件）：在线抓取失败先自动换源，
                // 换到健康源读出本章才算过；全败才把原始错误给用户，
                // 不让自愈通道吞掉任何错误信息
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

    /**
     * 尝试自动换源（后台线程调用）：成功返回已落库的结果，失败返回
     * null（汇总原因不外抛，调用方回落原始错误）。每章只试一次。
     */
    private ComicSourceHealer.Result tryHeal(int idx, int seq) {
        // v2.3.19 审查 H3：用户已切章时旧章换源不再启动、不吃新章机会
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

    /** 自动换源成功后的界面落点（主线程）：切章节表与标题、提示、直接呈现已验证的本章图片。 */
    private void applyHealResult(ComicSourceHealer.Result r) {
        book = r.book;
        chapters = r.chapters;
        chapterIndex = r.chapterIndex;
        healTriedForChapter = true; // 新源本章若再坏，不循环换源
        chapterFromDownload = false;
        if (chapterTv != null && chapterIndex >= 0 && chapterIndex < chapters.size()) {
            Chapter c = chapters.get(chapterIndex);
            chapterTv.setText(c.title == null ? "" : c.title);
        }
        restorePos = new ComicProgress.Pos(0, 0f);
        restorePending = true;
        userScrolled = false;
        setLoading(false);
        Widgets.toast(this, "原书源读取失败，已自动换到「" + r.sourceName + "」续读");
        showChapter(r.imageUrls);
    }

    /**
     * 图片大面积失败触发的自动换源（主线程调用，竖读/分页共用）：
     * 后台换源，成功走 applyHealResult，失败只提示、不动当前页
     * （已加载出来的图还能看，失败页保留点击重试）。
     */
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
                // 全败：回主线程只提示，原始失败页保留
            }
            final ComicSourceHealer.Result fr = healed;
            App.onMain(() -> {
                // v2.3.19 审查 H3：换源期间已切章，旧结果不得劫持界面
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

    /** 竖读：每页终局后评估整章失败率，达门槛触发换源（主线程调用）。 */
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
        // 必须全部页终局落定才评估：阅读中途的暂时失败不抢跑换源
        if (resolved < slots.size()) {
            return;
        }
        if (ComicHealPolicy.shouldHealChapter(slots.size(), failed)) {
            triggerImageHeal();
        }
    }

    private String posKey(int chapterIdx) {
        return "comic_pos_" + bookId + "_" + chapterIdx;
    }

    // ------------------------------------------------------------------
    // 章节呈现
    // ------------------------------------------------------------------

    private void showChapter(List<String> urls) {
        if (urls == null || urls.isEmpty()) {
            // v2.3.19 审查 M7：图片清单为空判失败，不展示空白章
            setLoading(false);
            showError("本话没有可读的图片（源站未返回内容）");
            return;
        }
        errorBox.setVisibility(View.GONE);
        pagedFailedPages.clear(); // v2.3.16：分页失败计数按章重置
        pageUrls = urls == null ? new ArrayList<>() : urls;
        currentPage = restorePos != null ? Math.min(restorePos.page,
                Math.max(0, pageUrls.size() - 1)) : 0;
        buildPageViews();
        applyModeVisibility();
        if (mode == MODE_PAGE) {
            restorePending = false; // 分页模式按页号直接定位，无滚动恢复过程
            showPagedImage(currentPage);
        } else {
            // 竖读：先让目标页尺寸探明再定位，避免占位高度估算带偏恢复位置
            if (currentPage > 0 && currentPage < pageUrls.size()) {
                ComicImageLoader.loadSize(this, pageUrls.get(currentPage),
                        (url, wdt, hgt) -> {
                            if (alive() && restorePending && !userScrolled) {
                                scrollToRestorePos();
                            }
                        });
            }
            scrollView.post(() -> {
                if (alive() && restorePending && !userScrolled) {
                    scrollToRestorePos();
                }
            });
            // 首帧布局完成后再补一次恢复尝试（post 时机可能早于布局，
            // 那次 scrollTo 会被钳到 0 且已由 scrollToRestorePos 保留 pending）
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
            slot.height = width * 4 / 3; // 尺寸未知前的默认占位（3:4）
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
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(width, slot.height);
            pageList.addView(slot.box, lp);
            slots.add(slot);
            ComicImageLoader.loadSize(this, url, (u, wdt, hgt) -> {
                if (!alive() || wdt <= 0 || hgt <= 0) {
                    return;
                }
                slot.sizeKnown = true;
                int h = clampSlotHeight((long) slot.width * hgt / wdt);
                if (h != slot.height) {
                    slot.height = h;
                    LinearLayout.LayoutParams p =
                            (LinearLayout.LayoutParams) slot.box.getLayoutParams();
                    p.height = h;
                    slot.box.setLayoutParams(p);
                }
                loadSlotBitmap(slot);
            });
            // 尺寸探不到也要尝试直接加载（load 内部会自行量尺寸解码）
            loadSlotBitmap(slot);
        }
        // 章末：下一话入口
        if (chapterIndex + 1 < chapters.size()) {
            TextView footer = btn("下一话 →");
            footer.setTextColor(0xFFBDBDBD);
            footer.setOnClickListener(v -> nextChapter());
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, dp(64));
            pageList.addView(footer, flp);
        }
    }

    private void loadSlotBitmap(final PageSlot slot) {
        if (slot.loadRequested) {
            return; // 同一页只发一次加载，避免尺寸回调与首发并发写同一缓存文件
        }
        slot.loadRequested = true;
        ComicImageLoader.load(this, slot.url, slot.width, new ComicImageLoader.Callback() {
            @Override
            public void onLoaded(String url, Bitmap bitmap) {
                if (!alive() || bitmap == null) {
                    return;
                }
                slot.loaded = true;
                slot.failed = false;
                // v2.3.19 审查 M1：成功收尾也要评估整章失败率
                evaluateChapterImageHealth();
                slot.image.setImageBitmap(bitmap);
                slot.label.setVisibility(View.GONE);
                // 位图实际比例与占位不符时以位图为准校正高度，减少滚动跳动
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
                if (!alive()) {
                    return;
                }
                slot.failed = true;
                slot.loadRequested = false; // 允许点击重试重新发起
                slot.label.setText("加载失败，点击重试");
                slot.box.setOnClickListener(v -> {
                    slot.label.setText("…");
                    loadSlotBitmap(slot);
                });
                // v2.3.16：终局失败计入整章失败率，全页落定后评估是否换源
                evaluateChapterImageHealth();
            }
        });
    }

    /** slot 高度钳制（审查 L1：极端宽高比防 int 溢出为负布局高）。 */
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
        // 切换模式时保持当前页：竖读取当前页，分页直接定位到该页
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
            scrollView.post(() -> scrollToPage(currentPage, 0f));
        }
        updateIndicator();
        saveProgress();
    }

    // ------------------------------------------------------------------
    // 分页模式
    // ------------------------------------------------------------------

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
        ComicImageLoader.load(this, url, contentWidth(), new ComicImageLoader.Callback() {
            // v2.3.19 审查 H2：回调校验代次+URL，旧章迟到图不串到新章同页号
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
                // v2.3.16：分页模式按不同页失败数触发换源（逐页看，
                // 不能用整章比例）；未达门槛仍走原单页提示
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

    // ------------------------------------------------------------------
    // 竖读滚动跟踪
    // ------------------------------------------------------------------

    /** 按滚动偏移算当前页：视口中线落在哪一页即哪一页。 */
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
        // 布局未完成时 scrollTo 会被钳回 0：目标页非 0 却纹丝没动说明
        // 这次恢复没生效——保持 restorePending，等首帧布局/尺寸回调再试，
        // 否则 toggleMode 等按 scrollY 反推当前页的逻辑会误判回第 1 页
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

    // ------------------------------------------------------------------
    // 预加载 / 指示 / 进度
    // ------------------------------------------------------------------

    /** 以当前页为中心预加载：后 3 页（阅读方向）+ 前 1 页落盘备读。 */
    private void prefetchAround(int page) {
        for (int i = page + 1; i <= page + 3 && i < pageUrls.size(); i++) {
            ComicImageLoader.prefetch(this, pageUrls.get(i));
        }
        if (page - 1 >= 0) {
            ComicImageLoader.prefetch(this, pageUrls.get(page - 1));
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
            // 恢复定位未完成前不落盘：此刻 scrollY 还是 0，按它算出的
            // 页内比例是假的，会把已存的恢复点冲掉（页号本身不受影响）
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
        App.io().execute(() -> {
            bookDao.updateProgress(bookId, ci, 0);
            Prefs.putString(ComicReaderActivity.this, posKey(ci),
                    ComicProgress.encode(pg, r));
        });
    }

    // ------------------------------------------------------------------
    // 章节切换 / 目录
    // ------------------------------------------------------------------

    private void prevChapter() {
        if (chapterIndex <= 0) {
            Widgets.toast(this, "已是第一话");
            return;
        }
        saveProgress();
        restorePos = new ComicProgress.Pos(0, 0f);
        loadChapter(chapterIndex - 1);
    }

    private void nextChapter() {
        if (chapterIndex + 1 >= chapters.size()) {
            Widgets.toast(this, "已是最后一话");
            return;
        }
        saveProgress();
        restorePos = new ComicProgress.Pos(0, 0f);
        loadChapter(chapterIndex + 1);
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
        GlassDialog.Handle d = new GlassDialog.Builder(this)
                .title("目录（共 " + chapters.size() + " 话）")
                .items(items, which -> {
                    if (which != chapterIndex) {
                        saveProgress();
                        restorePos = new ComicProgress.Pos(0, 0f);
                        loadChapter(which);
                    }
                })
                .show();
        d.setOnDismissListener(dialog -> {
            // 目录是覆盖层，关掉后恢复沉浸（菜单栏仍开着时不重复处理）
            if (!menuVisible) {
                hideSystemBars();
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveProgress();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }
}
