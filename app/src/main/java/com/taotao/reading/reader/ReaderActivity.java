package com.taotao.reading.reader;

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
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import com.taotao.reading.data.Book;
import com.taotao.reading.data.BookDao;
import com.taotao.reading.data.Chapter;
import com.taotao.reading.data.ContentCache;
import com.taotao.reading.data.DownloadLogic;
import com.taotao.reading.data.DownloadedStore;
import com.taotao.reading.data.OnlineFallbackFetcher;
import com.taotao.reading.data.ReplaceDao;
import com.taotao.reading.data.SourceDao;
import com.taotao.reading.glass.GlassBar;
import com.taotao.reading.glass.GlassHelper;
import com.taotao.reading.glass.blur.BlurTarget;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.OnlineChapterFallback;
import com.taotao.reading.source.SearchBook;
import com.taotao.reading.source.SourceChanger;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.source.SourceSwitchHelper;
import com.taotao.reading.source.TocItem;
import com.taotao.reading.ui.Design;
import com.taotao.reading.ui.DownloadUi;
import com.taotao.reading.ui.GlassDialog;
import com.taotao.reading.ui.Widgets;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Prefs;
import com.taotao.reading.util.ReplaceRules;

import fi.harism.curl.CurlPage;
import fi.harism.curl.CurlView;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 阅读页：沉浸全屏 + 玻璃顶/底栏 + 目录抽屉(Dialog) + 设置面板(Dialog)。
 * 本地书按章节字符偏移截取全文；在线书走 ContentCache / SourceEngine。
 * 进度口径：lastChapterIndex=章 index，lastReadOffset=章内偏移（ReaderView 页首偏移）。
 */
public class ReaderActivity extends Activity {

    private long bookId;
    private Book book;
    /** 本实例 onCreate 时的主题指纹（实例级，防被其他 Activity 的 apply 污染）。 */
    private String myThemeStamp = "";
    /** 章节加载请求序号：快速连切时旧请求回调按序号丢弃，防乱序回填写错进度。 */
    private int chapterLoadSeq = 0;
    private BookDao bookDao;
    private ContentCache contentCache;
    private DownloadedStore downloadedStore;
    private ReaderSettings settings;
    private List<Chapter> chapters = new ArrayList<Chapter>();
    private int chapterIndex = 0;
    private String fullText; // 本地书全文缓存
    private String currentChapterText = "";

    private BlurTarget blurTarget;
    private ReaderView readerView;
    private FrameLayout rootView;

    // ---- GL 卷页（v1.5.0，harism/android-pagecurl）：仿真模式专用 ----
    // ReaderView 仍是分页/进度状态源；GlCurlView 只承担绘制与手势，
    // 两侧索引经 GlPageSync + 120ms 轮询/关键点显式同步保持一致。
    private GlCurlView glView;
    private CurlView.PageProvider glProvider;
    private final GlPageSync glSync = new GlPageSync();
    private final Handler glHandler = new Handler(Looper.getMainLooper());
    private boolean glActive = false;
    private boolean glPolling = false;
    private final Runnable glTick = new Runnable() {
        @Override public void run() {
            if (!alive() || settings == null
                    || settings.pageAnim != ReaderSettings.PAGE_ANIM_CURL) {
                glPolling = false;
                return;
            }
            refreshGlMode();
            syncGlNow();
            glHandler.postDelayed(this, 120);
        }
    };

    private void ensureGlPolling() {
        if (glPolling) return;
        glPolling = true;
        glHandler.postDelayed(glTick, 120);
    }

    private void stopGlPolling() {
        glPolling = false;
        glHandler.removeCallbacks(glTick);
    }
    private GlassBar topBar, bottomBar;
    private TextView titleTv, chapterTv;
    private TextView progressChapterTv, progressPercentTv;
    private SeekBar progressSeek;
    private ProgressBar loadingBar;
    private LinearLayout errorBox;
    private TextView errorTv;
    private boolean menuVisible = false;
    private boolean loading = false;

    // ---- 听书（TTS）状态 ----
    // 设计取舍：TTS 由本 Activity 持有，onPause 不停朗读——切后台/锁屏可继续听；
    // 退出阅读页（onDestroy）才 shutdown 释放。跟随翻页复用 ReaderView 的
    // onPageChanged -> saveProgress 链路，不另写存进度逻辑。
    private GlassBar ttsBar;
    private TextView ttsTitleTv, ttsPauseBtn, ttsRateBtn;
    private TtsPlayer ttsPlayer;
    private List<TtsSegmenter.Segment> ttsSegments;
    private boolean ttsActive = false;   // 朗读会话进行中（含暂停、含等待引擎就绪）
    private boolean pendingTts = false;  // 章节加载完成后需（从第 0 片）开始朗读
    private static final float[] TTS_RATES = {0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
    private int ttsRateIdx = 1;          // 默认 1.0x，Prefs "tts_rate_idx" 持久化

    // ---- 自动阅读（v1.0.8）：定速自动翻页，与 TTS 互斥；会话级状态不持久化 ----
    private final Handler autoReadHandler = new Handler(Looper.getMainLooper());
    private boolean autoReadOn = false;
    private boolean autoReadPaused = false;
    private final Runnable autoReadTick = new Runnable() {
        @Override public void run() {
            if (!autoReadOn || autoReadPaused || menuVisible || !alive()) return;
            if (loading) {
                scheduleAutoRead();
                return;
            }
            if (!readerView.nextPage()) {
                if (chapterIndex + 1 < chapters.size()) {
                    loadChapter(chapterIndex + 1, 0); // 章末自动切章
                } else {
                    setAutoRead(false);
                    Widgets.toast(ReaderActivity.this, "已读到最后一页");
                    return;
                }
            }
            scheduleAutoRead();
        }
    };

    private final Handler settingsChangeHandler = new Handler(Looper.getMainLooper());
    private static final long SETTINGS_APPLY_DELAY_MS = 100L;
    private final Runnable settingsApplyRunnable = new Runnable() {
        @Override public void run() {
            applySettingsChanged();
        }
    };

    // ---- 设置面板（v1.0.8 QQ 阅读式布局）控件引用：供面板内互相刷新 ----
    private GlassDialog.Handle settingsDialog;
    private SeekBar brightSeek;
    private CheckBox followBrightCheck;
    private TextView fontValueTv, fontEntryTv, eyeCareBtn, autoReadBtn, autoSpeedBtn;
    private LinearLayout paperRow;

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private boolean alive() { return !isFinishing() && !isDestroyed(); }

    /** 阅读主题主文字色：ReaderSettings 无 textColor 方法，用其主题文字色 fgColor()。 */
    private int primaryColor() { return settings.fgColor(); }

    /** 阅读主题次级文字色：主色降低透明度（约 67%）。 */
    private int secondaryColor() {
        int c = primaryColor();
        return Color.argb(170, Color.red(c), Color.green(c), Color.blue(c));
    }

    /** 透明底圆角波纹按压反馈（不遮挡玻璃栏的模糊层，仅作 mask 限定波纹范围）。 */
    private RippleDrawable pressFeedback() {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(8));
        int ripple = settings.isDark() ? 0x33FFFFFF : 0x1A000000;
        return new RippleDrawable(ColorStateList.valueOf(ripple), null, mask);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 净化规则的 @js: 替换接线（本地书不经 SourceEngine 也要保证求值器就位）
        com.taotao.reading.source.JsEngine.installIntoReplaceRules();
        // 沉浸：edge-to-edge、系统栏透明
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        Design.apply(this); // 保证 Design 静态色板已初始化（进程被系统重启直达阅读页时亦然）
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

        buildUi();
        applyBrightness();
        hideSystemBars();
        loadBook();
    }

    // ---------- UI 构建 ----------
    private TextView btn(String text) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(14); t.setGravity(Gravity.CENTER);
        // v2.2.1：强制单行不折行 + 横向 padding 收到 SPACE_XS——原 12dp×2
        // 横向 padding 下，底栏 7 个按钮均分后单钮净宽放不下「上一章」等
        // 三字标签（14sp 三字约 42dp），真机上被挤折行/错位
        t.setSingleLine(true);
        t.setMaxLines(1);
        t.setPadding(dp(Design.SPACE_XS), dp(Design.SPACE_SM), dp(Design.SPACE_XS), dp(Design.SPACE_SM));
        t.setTextColor(settings.isDark() ? 0xFFEDEDED : 0xFF222222);
        // v2.3.10：栏内文字阴影兜底（菜单栏衬底降到弹窗同级 0x08 后，
        // 花底上靠反色柔影保对比，不回填衬底色）
        GlassHelper.applyGlassTextShadow(t, settings.isDark());
        t.setClickable(true);
        t.setBackground(pressFeedback());
        return t;
    }
    private TextView label(String text, float sp) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(sp);
        t.setTextColor(settings.isDark() ? 0xFFEDEDED : 0xFF222222);
        // v2.3.10：同 btn()，玻璃面上的标签文字统一带阴影兜底
        GlassHelper.applyGlassTextShadow(t, settings.isDark());
        return t;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        rootView = root;

        // 内容层：BlurTarget 包住 ReaderView，供玻璃栏采样
        blurTarget = new BlurTarget(this);
        readerView = new ReaderView(this);
        blurTarget.addView(readerView, new FrameLayout.LayoutParams(-1, -1));
        root.addView(blurTarget, new FrameLayout.LayoutParams(-1, -1));
        readerView.setListener(new ReaderView.Listener() {
            @Override public void onTapZone(int zone) {
                if (zone == 1) toggleMenu();
                else if (zone == 2) nextChapter();   // 末页再向后 -> 下一章
                else if (zone == 0) prevChapter(true); // 首页再向前 -> 上一章末页
            }
            @Override public void onPageChanged(int pageIndex, int pageCount) {
                updateProgressUi();
                saveProgress();
                scheduleAutoRead();
            }
        });

        // GL 卷页层（v1.5.0）：盖在 ReaderView 之上，仅仿真模式可见。
        // ReaderView 保持可见垫底（静态当前页，供玻璃栏采样与模式切换衔接），
        // 触摸由 GL 层全量消费不穿透。页图由 readerView 的分页体系渲染。
        glView = new GlCurlView(this);
        glView.setVisibility(View.GONE);
        glView.setHost(new GlCurlView.Host() {
            @Override public void onTapZone(int zone) {
                // 与 ReaderView 的点击分区同语义同去向
                if (zone == 1) toggleMenu();
                else if (zone == 2) nextChapter();
                else if (zone == 0) prevChapter(true);
            }
            @Override public int pageCount() { return readerView.getPageCount(); }
        });
        glProvider = new CurlView.PageProvider() {
            @Override public int getPageCount() { return readerView.getPageCount(); }
            @Override public void updatePage(CurlPage page, int width, int height, int index) {
                Bitmap bmp = readerView.renderPageBitmap(index);
                if (bmp == null) {
                    // 兜底纯色页（纸色）：尺寸对齐 GL 要求，避免纹理为空
                    bmp = Bitmap.createBitmap(Math.max(1, width), Math.max(1, height),
                            Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(settings.bgColor());
                }
                page.setTexture(bmp, CurlPage.SIDE_BOTH);
                // 纸背压灰：v1.5.2 按 tao 真机反馈调浅——顶点色与纹理相乘，
                // 185/255≈0.73 倍压得太深，改 230/255≈0.90 倍只轻压；
                // alpha 110 不动，保住原版明暗渐变性格
                page.setColor(android.graphics.Color.argb(110, 230, 230, 230), CurlPage.SIDE_BACK);
            }
        };
        glView.setPageProvider(glProvider);
        glView.setSizeChangedObserver(new CurlView.SizeChangedObserver() {
            @Override public void onSizeChanged(int w, int h) {
                glView.setViewMode(CurlView.SHOW_ONE_PAGE);
                // 边距 0：页图即整屏（页眉页脚已画进页图），与 Canvas 阅读形态一致；
                // 原型的 5%/4% 是独立演示的留白，正式阅读不用
                glView.setMargins(0f, 0f, 0f, 0f);
            }
        });
        glView.setBackgroundColor(settings.bgColor());
        blurTarget.addView(glView, new FrameLayout.LayoutParams(-1, -1));

        // 顶栏
        topBar = GlassBar.createReaderBar(this, blurTarget, settings.isDark()); // v2.3.1 统一装配 // v2.2.1 菜单栏最低可读衬底
        LinearLayout topIn = new LinearLayout(this);
        topIn.setOrientation(LinearLayout.HORIZONTAL);
        topIn.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = btn("←");
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        topIn.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titleTv = label(book.name == null ? "" : book.name, 16);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        chapterTv = label("", 12);
        chapterTv.setTextColor(secondaryColor());
        chapterTv.setSingleLine(true);
        chapterTv.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(titleTv); titles.addView(chapterTv);
        topIn.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        topBar.addView(topIn, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        tp.setMargins(dp(Design.SPACE_ITEM), dp(Design.SPACE_SM), dp(Design.SPACE_ITEM), 0);
        root.addView(topBar, tp);

        // 底栏
        bottomBar = GlassBar.createReaderBar(this, blurTarget, settings.isDark()); // v2.3.1 统一装配 // v2.2.1 同上
        LinearLayout botIn = new LinearLayout(this);
        botIn.setOrientation(LinearLayout.VERTICAL);
        // 进度信息行：章节名左对齐、百分比右对齐，统一 12sp 次级色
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
        TextView prevB = btn("上一章"), tocB = btn("目录"), setB = btn("设置"), nextB = btn("下一章"), changeB = btn("换源"), dlB = btn("下载"), ttsB = btn("朗读");
        prevB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { prevChapter(false); } });
        nextB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { nextChapter(); } });
        tocB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showToc(); } });
        setB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showSettings(); } });
        changeB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { onChangeSourceClicked(); } });
        dlB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { onDownloadClicked(); } });
        ttsB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { startReading(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        row.addView(prevB, lp); row.addView(tocB, lp); row.addView(setB, lp); row.addView(nextB, lp); row.addView(changeB, lp); row.addView(dlB, lp); row.addView(ttsB, lp);
        botIn.addView(row);
        bottomBar.addView(botIn, new FrameLayout.LayoutParams(-1, -2));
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
        // v1.0.2：错误层铺满且不透明（纸面底色）。旧实现透明无背景，底层
        // ReaderView 的残留绘制会透出来与错误文案叠在一起；且消息与
        // 「点击重试」挤在同一个 TextView 里以 \n 拼接，长文案换行后视觉重叠。
        // 现在拆成三个独立子视图并留足间距。
        errorBox.setBackgroundColor(settings.bgColor());
        errorBox.setPadding(dp(32), dp(16), dp(32), dp(16));
        errorTv = label("加载失败", 15);
        errorTv.setGravity(Gravity.CENTER);
        errorTv.setLineSpacing(dp(4), 1.15f);
        errorBox.addView(errorTv, new LinearLayout.LayoutParams(-1, -2));
        TextView errorHint = label("点击重试", 13);
        errorHint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(-1, -2);
        hintLp.topMargin = dp(10);
        errorBox.addView(errorHint, hintLp);
        Button retry = new Button(this);
        retry.setText("重试");
        retry.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { loadChapter(chapterIndex, 0); } });
        LinearLayout.LayoutParams retryLp = new LinearLayout.LayoutParams(-2, -2);
        retryLp.topMargin = dp(18);
        errorBox.addView(retry, retryLp);
        errorBox.setVisibility(View.GONE);
        errorBox.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { loadChapter(chapterIndex, 0); } });
        root.addView(errorBox, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        topBar.setVisibility(View.GONE);
        bottomBar.setVisibility(View.GONE);
        setContentView(root);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int top = Build.VERSION.SDK_INT >= 30
                    ? insets.getInsets(WindowInsets.Type.statusBars()).top
                    : insets.getSystemWindowInsetTop();
            readerView.setTopInset(top);
            FrameLayout.LayoutParams params =
                    (FrameLayout.LayoutParams) topBar.getLayoutParams();
            params.topMargin = top + dp(Design.SPACE_SM);
            topBar.setLayoutParams(params);
            return insets;
        });
        root.requestApplyInsets();
    }

    /** 朗读控制条按需创建：不朗读的阅读会话不承担额外 GlassBar 与模糊层开销。 */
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

    // ---------- 沉浸/菜单 ----------
    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                getWindow().getInsetsController().hide(android.view.WindowInsets.Type.systemBars());
                getWindow().setDecorFitsSystemWindows(false);
            } catch (Exception ignored) {}
        }
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }
    private void showSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            try { getWindow().getInsetsController().show(android.view.WindowInsets.Type.systemBars()); } catch (Exception ignored) {}
        }
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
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

    // ---------- 数据加载 ----------
    private void setLoading(boolean on) {
        loading = on;
        if (loadingBar != null) loadingBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) errorBox.setVisibility(View.GONE);
    }
    private void showError(String msg) {
        if (!alive()) return;
        setAutoRead(false);
        setLoading(false);
        // 「点击重试」已拆为独立子视图，这里只放消息本体
        errorTv.setText(msg);
        errorBox.setVisibility(View.VISIBLE);
    }

    private void loadBook() {
        chapterIndex = Math.max(0, book.lastChapterIndex);
        final int resumeChapter = chapterIndex;
        final int resumeOffset = Math.max(0, book.lastReadOffset);
        setLoading(true);
        App.io().execute(new Runnable() {
            @Override public void run() {
                try {
                    List<Chapter> list = bookDao.chapters(bookId);
                    if (book.type == 0) {
                        fullText = readLocalText(book.localPath);
                        if (list == null || list.isEmpty()) {
                            list = new ArrayList<Chapter>();
                            List<ChapterSplitter.Part> parts = ChapterSplitter.split(fullText);
                            for (int i = 0; i < parts.size(); i++) {
                                Chapter c = new Chapter();
                                c.bookId = bookId; c.index = i; c.title = parts.get(i).title;
                                c.startOffset = parts.get(i).start; c.endOffset = parts.get(i).end;
                                list.add(c);
                            }
                            if (!list.isEmpty()) bookDao.saveChapters(bookId, list);
                        }
                    } else {
                        if (list == null || list.isEmpty()) {
                            list = fetchOnlineToc();
                            if (!list.isEmpty()) bookDao.saveChapters(bookId, list);
                        }
                    }
                    final List<Chapter> fl = list == null ? new ArrayList<Chapter>() : list;
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            if (!alive()) return;
                            chapters = fl;
                            if (chapters.isEmpty()) { showError("没有可读章节"); return; }
                            chapterIndex = Math.min(resumeChapter, chapters.size() - 1);
                            loadChapter(chapterIndex, resumeOffset);
                        }
                    });
                } catch (final Exception e) {
                    App.onMain(new Runnable() { @Override public void run() { if (alive()) showError("加载失败：" + errMsg(e)); } });
                }
            }
        });
    }

    private List<Chapter> fetchOnlineToc() throws Exception {
        SourceDao dao = new SourceDao(ReaderActivity.this);
        SourceDao.SourceRow row = book.sourceUrl == null ? null : dao.getByUrl(book.sourceUrl);
        if (row == null || row.rawJson == null) throw new Exception("书源不存在");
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
        List<Chapter> out = new ArrayList<Chapter>();
        if (items != null) for (int i = 0; i < items.size(); i++) {
            Chapter c = new Chapter();
            c.bookId = bookId; c.index = i; c.title = items.get(i).title; c.url = items.get(i).url;
            out.add(c);
        }
        return out;
    }

    /**
     * 读本地书全文。落盘文件一律是 UTF-8（TxtImporter/EpubImporter 导入时统一
     * 转码落盘），故这里恒按 UTF-8 解码。全文驻留内存；直接读取原始字节，
     * 并在分配前依据应用堆预算拒绝明显无法安全承载的文件。
     */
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

    private void loadChapter(final int idx, final int startOffset) {
        if (chapters.isEmpty() || idx < 0 || idx >= chapters.size()) return;
        // 听书切章自洽逻辑（用 pendingTts 区分两条路径）：
        // 1) 自动续读：onFinished 里调用本方法前已置 pendingTts=true，播放器已自然
        //    读完（IDLE），不要再 stop（空播 stop 本也无害，但语义上不该打断），
        //    保留 pendingTts，showChapter 末尾会对新章从第 0 片续读。
        // 2) 手动切章：朗读进行中（ttsActive 且 pendingTts 未置）用户切章，先 stop
        //    当前朗读并置 pendingTts，新章加载完成后从第 0 片续读。
        if (!pendingTts && ttsActive && ttsPlayer != null) {
            try { ttsPlayer.stop(); } catch (Exception ignored) {}
            pendingTts = true;
        }
        chapterIndex = idx;
        final int seq = ++chapterLoadSeq;
        final Chapter ch = chapters.get(idx);
        if (chapterTv != null) chapterTv.setText(ch.title == null ? "" : ch.title);
        if (book.type == 0) {
            if (fullText == null) { loadBook(); return; }
            setLoading(true);
            App.io().execute(new Runnable() {
                @Override public void run() {
                    try {
                        int s = Math.max(0, Math.min(ch.startOffset, fullText.length()));
                        int e = Math.max(s, Math.min(ch.endOffset, fullText.length()));
                        if (ch.endOffset <= 0) e = fullText.length();
                        final String txt = purify(fullText.substring(s, e));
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
        App.io().execute(new Runnable() {
            @Override public void run() {
                try {
                    // 1.0.5 本地优先：整本下载的正文（永久）> 临时缓存 > 在线抓取，
                    // 优先级判定走 DownloadLogic.chooseSource（有自测覆盖）；
                    // 已下载书无网络可读，本地缺章自动回退在线抓取
                    String dl = downloadedStore.get(bookId, idx);
                    String cc = null;
                    if ((dl == null || dl.isEmpty()) && ch.url != null) {
                        cc = contentCache.get(ch.url);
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
                            SourceDao.SourceRow row = book.sourceUrl == null ? null : dao.getByUrl(book.sourceUrl);
                            if (row == null || row.rawJson == null) throw new Exception("书源不存在");
                            BookSource src = BookSource.parse(row.rawJson);
                            txt = SourceEngine.fetchContent(src, book.bookUrl, ch.url);
                            if (txt != null && !txt.trim().isEmpty() && ch.url != null) {
                                contentCache.put(ch.url, txt);
                            }
                            break;
                    }
                    // v1.8.0 在线章节质量兜底：未下载章节（缓存/在线抓取）的原文
                    // 命中重污染（🅰/🅱 标记或汤面签名）时，跨 1 个备用源抓同章
                    // 比对，备用原文严格更干净才替换。必须在净化之前做：打分与
                    // 触发口径都针对原文（净化后标记已被删/还原、分数失真），
                    // 胜出原文再走下面同一条净化管线。已下载章节在下载时已做
                    // 多源交叉校验，不在此重复兜底、更不改下载库数据。任何失败
                    // 静默保留原文，不弹错、不阻塞（决策见 OnlineChapterFallback，
                    // 抓取见 OnlineFallbackFetcher，12 秒预算）。
                    if (srcKind != DownloadLogic.Source.DOWNLOADED
                            && txt != null && !txt.isEmpty()) {
                        boolean fbOn = Prefs.getBool(ReaderActivity.this,
                                OnlineFallbackFetcher.PREF_KEY_ONLINE_FALLBACK, true);
                        if (OnlineChapterFallback.shouldAttempt(fbOn, txt)) {
                            String backupTxt = null;
                            try {
                                backupTxt = OnlineFallbackFetcher.fetchBackupText(
                                        ReaderActivity.this, book, chapters, idx);
                            } catch (Throwable ignored) {
                                backupTxt = null; // 兜底链异常一律降级为「无备用」
                            }
                            if (OnlineChapterFallback.decide(fbOn, txt, backupTxt)
                                    == OnlineChapterFallback.Outcome.USE_BACKUP) {
                                txt = backupTxt;
                                // 替换结果落在线缓存（以主源章节 URL 为键，与在线
                                // 抓取落盘同口径）：重开本章直接读干净原文，不再
                                // 重复跨源抓取。缓存表无来源字段，来源仅以本注释
                                // 与代码路径区分，不改已下载书籍数据。
                                if (ch.url != null) contentCache.put(ch.url, txt);
                            }
                        }
                    }
                    // v2.3.19 审查 M7：空正文判失败走错误页（含重试），
                    // 不再展示空白页并存进度
                    if (txt == null || txt.trim().isEmpty()) {
                        throw new Exception("正文为空（源站未返回内容）");
                    }
                    // 缓存里存的是原文，展示前才净化（每次加载同一确定性结果）
                    final String ft = purify(txt);
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            // 序号校验：快速连切时旧请求后到，直接丢弃，
                            // 否则会显示旧章内容却按新章号存进度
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
        });
    }

    private void showChapter(String txt, Chapter ch, int startOffset) {
        errorBox.setVisibility(View.GONE); // 章节已成功加载：错误遮罩必须撤下，否则全屏拦截翻页触摸
        currentChapterText = txt;
        readerView.setChapterTitle(ch.title == null ? "" : ch.title);
        readerView.setContent(txt, settings, Math.max(0, startOffset));
        setLoading(false);
        updateProgressUi();
        saveProgress();
        scheduleAutoRead();
        refreshGlContent();
        if (pendingTts) {
            pendingTts = false;
            beginTts(0); // 自动续读 / 手动切章续读：新章一律从第 0 片开始
        }
    }

    // ---------- GL 卷页管理（v1.5.0） ----------

    /** 仿真模式且已有分页内容、ReaderView 已有尺寸时，GL 层应激活。 */
    private boolean glShouldBeActive() {
        return settings != null && settings.pageAnim == ReaderSettings.PAGE_ANIM_CURL
                && readerView != null && readerView.getPageCount() > 0
                && readerView.getWidth() > 0;
    }

    /**
     * 按当前模式/内容刷新 GL 层激活状态（幂等）：进入时 PUSH 阅读器当前页
     * 给 GL；退出前先 PULL 回写索引再隐藏暂停，进度不丢。轮询与各变更点共用。
     */
    private void refreshGlMode() {
        if (glView == null) return;
        boolean want = glShouldBeActive();
        if (want && !glActive) {
            glActive = true;
            readerView.setGlDriven(true);
            glSync.reset();
            glView.setBackgroundColor(settings.bgColor());
            glView.setVisibility(View.VISIBLE);
            glView.onResume();
            glView.setPageProvider(glProvider); // 重置 GL 索引并重取纹理，随后同步 PUSH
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
    }

    /** 内容或版式已变（切章/设置生效）：GL 激活时重取全部纹理并重新对齐索引。 */
    private void refreshGlContent() {
        if (glView == null) return;
        refreshGlMode();
        if (!glActive) return;
        glSync.reset();
        glView.setBackgroundColor(settings.bgColor());
        glView.setPageProvider(glProvider);
        syncGlNow();
    }

    /**
     * 一轮索引同步（决策见 GlPageSync）：PUSH = 阅读器页索引设给 GL
     * （setCurrentIndex 跳切，原版无程序化动画 API）；PULL = GL 索引回写
     * 阅读器，走 setCurrentPageIndex 的正常回调链（进度落盘/页码刷新）。
     */
    private void syncGlNow() {
        if (!glActive || glView == null) return;
        GlPageSync.Action a = glSync.decide(glView.getCurrentIndex(),
                readerView.getCurrentPageIndex(), readerView.getPageCount());
        if (a == GlPageSync.Action.PUSH_TO_GL) {
            glView.setCurrentIndex(glSync.targetIndex());
        } else if (a == GlPageSync.Action.PULL_FROM_GL) {
            readerView.setCurrentPageIndex(glSync.targetIndex());
        }
    }

    /**
     * 正文净化：应用全局启用的净化规则（ReplaceDao + ReplaceRules）。
     * 规则为空时零开销直通；任何异常兜底返回原文，绝不影响阅读。
     * 在线正文的缓存始终存原文、本地切片每次加载都过同一净化，保证进度偏移自洽。
     */
    private String purify(String txt) {
        if (txt == null || txt.isEmpty()) return txt == null ? "" : txt;
        try {
            List<ReplaceRules.Rule> rules = new ReplaceDao(this).enabledRules();
            if (rules == null || rules.isEmpty()) return txt;
            String out = ReplaceRules.apply(txt, rules);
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
            // toEnd 时用大偏移定位末页（ReaderView 分页会钳到最后一页）
            loadChapter(chapterIndex - 1, toEnd ? Integer.MAX_VALUE / 2 : 0);
        } else Widgets.toast(this, "已经是第一章");
    }

    private void updateProgressUi() {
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
        if (book == null || chapters.isEmpty()) return;
        // v2.0.1：加载中不落盘——loadChapter 在异步加载开始前就把 chapterIndex
        // 推进到新章，而 readerView 还显示旧章，此时拼出的「新章号 + 旧章偏移」
        // 是错位进度（onPause 切后台时最易触发）；加载完成由 showChapter 以
        // 一致状态再存一次，不会丢进度
        if (loading) return;
        try { bookDao.updateProgress(bookId, chapterIndex, readerView.getCurrentPageStartOffset()); } catch (Exception ignored) {}
    }

    @Override protected void onResume() {
        super.onResume();
        // 全局主题/明暗在别处被改动后，回到阅读页自动重建让玻璃栏与弹窗配色立即
        // 生效（与 MainActivity 同款逻辑）。比对用本实例保存的指纹：
        // 全局静态会被其他 Activity 的 apply() 刷新而误判「已是最新」。
        if (!myThemeStamp.isEmpty()
                && !myThemeStamp.equals(Design.currentStamp(this))) {
            recreate();
            return;
        }
        if (glView != null && glActive) glView.onResume();
        refreshGlMode();
    }

    @Override protected void onPause() {
        super.onPause();
        // 先把 GL 索引回写阅读器再落盘，避免 GL 里翻的页进度丢失
        syncGlNow();
        if (glView != null && glActive) glView.onPause();
        stopGlPolling();
        // 自动阅读是前台行为：切后台即停（TTS 按既有设计继续，不受影响）
        if (autoReadOn) setAutoRead(false);
        saveProgress();
    }

    @Override protected void onDestroy() {
        stopGlPolling();
        // v2.0.1：关掉持有的设置弹窗再销毁——主题变化 recreate 时弹窗未关
        // 会 WindowLeaked（其余临时弹窗无字段持有，关不掉的不在此列）
        if (settingsDialog != null) {
            try { settingsDialog.dismiss(); } catch (Exception ignored) {}
            settingsDialog = null;
        }
        if (glView != null) { try { glView.onPause(); } catch (Exception ignored) {} }
        autoReadHandler.removeCallbacks(autoReadTick);
        settingsChangeHandler.removeCallbacks(settingsApplyRunnable);
        autoReadOn = false;
        // 退出阅读页才释放 TTS；onPause 不停（见字段处设计取舍注释）
        if (ttsPlayer != null) { try { ttsPlayer.shutdown(); } catch (Exception ignored) {} ttsPlayer = null; }
        super.onDestroy();
    }

    // ---------- 听书（TTS） ----------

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

    /** 底栏「朗读」入口：从当前页首所在片段开始；多次点击防重入。 */
    private void startReading() {
        if (ttsActive) return; // 已在朗读（含等待引擎就绪），忽略重复点击
        if (autoReadOn) setAutoRead(false); // 与自动阅读互斥
        if (currentChapterText == null || currentChapterText.trim().isEmpty()) {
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

    /** 真正起播：切分当前章、显示控制条、隐藏菜单栏、确保播放器存在后 start。 */
    private void beginTts(int fromIndex) {
        if (currentChapterText == null || currentChapterText.trim().isEmpty()) {
            // 续读到的新章无正文：结束会话并收起控制条，避免留下假朗读状态
            pendingTts = false;
            ttsActive = false;
            if (ttsBar != null) ttsBar.setVisibility(View.GONE);
            return;
        }
        ttsSegments = TtsSegmenter.segment(currentChapterText);
        if (ttsSegments.isEmpty()) {
            pendingTts = false;
            ttsActive = false;
            if (ttsBar != null) ttsBar.setVisibility(View.GONE);
            return;
        }
        int from = Math.max(0, Math.min(fromIndex, ttsSegments.size() - 1));
        ttsActive = true;
        ensureTtsBar();
        // 隐藏菜单栏，显示朗读控制条
        if (menuVisible) setMenuVisible(false);
        if (topBar != null) topBar.setVisibility(View.GONE);
        if (bottomBar != null) bottomBar.setVisibility(View.GONE);
        if (ttsTitleTv != null) ttsTitleTv.setText("朗读中 · " + currentChapterTitle());
        if (ttsPauseBtn != null) ttsPauseBtn.setText("暂停");
        if (ttsRateBtn != null) ttsRateBtn.setText(rateLabel(TTS_RATES[ttsRateIdx]));
        if (ttsBar != null) ttsBar.setVisibility(View.VISIBLE);
        ensureTtsPlayer();
        // 播放器未就绪时 TtsPlayer 内部暂存本次 start，onReady 后自动开始（防重入靠 ttsActive）
        if (ttsPlayer != null) ttsPlayer.start(ttsSegments, from, TTS_RATES[ttsRateIdx]);
    }

    /** 直达系统文字转语音设置页（切换默认引擎 / 下载中文语音数据）；个别 ROM 无此页时退回系统设置主页。 */
    private void openTtsSettings() {
        try {
            // android.settings.TTS_SETTINGS（Settings.ACTION_TTS_SETTINGS 常量在当前 SDK jar 不可见，用字面量）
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
                // 起播已由 TtsPlayer 的暂存机制在就绪后自动执行，这里无需重复 start
            }
            @Override public void onUnavailable(String reason) {
                // v2.2.1：「全部引擎都不支持中文」时先把标志读出来（释放后就没了），
                // 弹窗给现状文案 + 「去设置」直达系统文字转语音设置页
                boolean langIssue = ttsPlayer != null && ttsPlayer.isNoChineseEngine();
                // 先释放并置空播放器：否则旧 player 永久处于 unavailable 态，
                // 用户装好语音数据再点朗读也会被静默吞掉、本页朗读永久卡死
                if (ttsPlayer != null) {
                    try { ttsPlayer.shutdown(); } catch (Exception ignored) {}
                    ttsPlayer = null;
                }
                if (!alive()) return;
                Widgets.toast(ReaderActivity.this, reason == null ? "朗读不可用" : reason);
                try {
                    if (langIssue) {
                        new GlassDialog.Builder(ReaderActivity.this)
                                .title("朗读不可用")
                                .message(reason == null
                                        ? "设备上的语音引擎均不支持中文" : reason)
                                .negative("去设置", () -> openTtsSettings())
                                .positive("知道了", null)
                                .show();
                    } else {
                        GlassDialog.info(ReaderActivity.this, "朗读不可用",
                                "设备未安装中文语音引擎或缺少语音数据，可到系统设置→语言与输入法→文字转语音中安装后重试");
                    }
                } catch (Exception ignored) {}
                ttsActive = false;
                pendingTts = false;
                if (ttsBar != null) ttsBar.setVisibility(View.GONE);
            }
            @Override public void onSegmentStart(int index) {
                if (!alive()) return;
                // v2.0.1：暂停态切段时播放器仍是 PAUSED，按钮文案须跟真实状态，
                // 原先无条件写「暂停」会让用户误以为正在播放
                if (ttsPauseBtn != null) {
                    ttsPauseBtn.setText(ttsPlayer != null && ttsPlayer.isPaused() ? "继续" : "暂停");
                }
                if (ttsSegments == null || index < 0 || index >= ttsSegments.size()) return;
                int off = ttsSegments.get(index).startOffset;
                // 跟随翻页：目标页不同才跳；跳页触发 onPageChanged 后既有链路会 saveProgress
                if (readerView.pageIndexForOffset(off) != readerView.getCurrentPageIndex()) {
                    readerView.jumpToOffset(off);
                }
            }
            @Override public void onFinished() {
                if (!alive()) return;
                if (chapterIndex + 1 < chapters.size()) {
                    pendingTts = true; // 先置标志再 loadChapter，见 loadChapter 内路径说明
                    loadChapter(chapterIndex + 1, 0);
                } else {
                    stopReading();
                    Widgets.toast(ReaderActivity.this, "朗读完毕");
                }
            }
            @Override public void onStopped() {
                // 单片出错跳过/收尾等内部停止：不主动改 UI，会话仍由用户关闭或读完结束
            }
        });
    }

    private void toggleTtsPause() {
        if (ttsPlayer == null) return;
        if (ttsPlayer.isSpeaking()) {
            ttsPlayer.pause();
            if (ttsPauseBtn != null) ttsPauseBtn.setText("继续");
        } else if (ttsPlayer.isPaused()) {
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
    }

    /** 界面错误文案统一走 FriendlyError：原始异常（SSL 堆栈、类名）只进日志。 */
    private static String errMsg(Exception e) {
        if (e != null) {
            e.printStackTrace();
        }
        return com.taotao.reading.util.FriendlyError.of(e);
    }

    // ---------- 目录 ----------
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
                if (cur) t.setText("▶ " + titles.get(pos));
                return t;
            }
        };
        lv.setAdapter(ad);
        lv.setSelection(chapterIndex);
        // 组件 content 点击不自动关闭弹窗，用数组持有弹窗句柄手动 dismiss
        final GlassDialog.Handle[] dlg = new GlassDialog.Handle[1];
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                if (dlg[0] != null) dlg[0].dismiss();
                loadChapter(pos, 0);
            }
        });
        dlg[0] = new GlassDialog.Builder(this)
                .title("目录（共 " + chapters.size() + " 章）")
                .content(lv)
                .colors(settings.bgColor(), primaryColor(), secondaryColor(), Design.accent)
                .build();
        dlg[0].show();
    }

    // ---------- 整本下载 ----------
    /** 底栏「下载」入口：整本离线缓存（详情见 DownloadUi 的状态分流）。 */
    private void onDownloadClicked() {
        if (book == null) return;
        DownloadUi.show(this, book, null,
                new int[]{settings.bgColor(), primaryColor(), secondaryColor(), Design.accent});
    }

    // ---------- 换源 ----------
    private void onChangeSourceClicked() {
        if (book == null) return;
        if (book.type != 1) { Widgets.toast(this, "本地书籍无需换源"); return; }
        showChangeSource();
    }

    /** 不可取消的加载弹窗（ProgressBar + 文案），返回 Dialog 供完成后 dismiss。 */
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
        GlassDialog.Handle d = new GlassDialog.Builder(this)
                .title(title)
                .content(box)
                .cancelable(false)
                .colors(settings.bgColor(), primaryColor(), secondaryColor(), Design.accent)
                .build();
        d.show();
        return d;
    }

    private void showChangeSource() {
        final GlassDialog.Handle loading = loadingDialog("换源", "正在搜索其他书源…");
        final String name = book.name == null ? "" : book.name;
        final String author = book.author == null ? "" : book.author;
        final String exclude = book.sourceUrl;
        App.io().execute(new Runnable() {
            @Override public void run() {
                final List<SourceChanger.Scored> ranked =
                        SourceSwitchHelper.searchCandidates(ReaderActivity.this, name, author, exclude);
                App.onMain(new Runnable() {
                    @Override public void run() {
                        if (!alive()) { loading.dismiss(); return; }
                        loading.dismiss();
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
        dlg[0] = new GlassDialog.Builder(this)
                .title("选择新书源")
                .content(lv)
                .colors(settings.bgColor(), primaryColor(), secondaryColor(), Design.accent)
                .build();
        dlg[0].show();
    }

    private void doSwitchSource(final SourceChanger.Scored target) {
        final GlassDialog.Handle loading = loadingDialog("换源", "正在切换书源…");
        final Book curBook = book;
        final List<Chapter> curChapters = chapters;
        final int curIndex = chapterIndex;
        App.io().execute(new Runnable() {
            @Override public void run() {
                try {
                    final SourceSwitchHelper.Result r = SourceSwitchHelper.switchBook(
                            ReaderActivity.this, curBook, curChapters, curIndex, target.book);
                    App.onMain(new Runnable() {
                        @Override public void run() {
                            loading.dismiss();
                            if (!alive()) return;
                            book = r.book;
                            chapters = r.chapters;
                            if (menuVisible) setMenuVisible(false);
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
                            if (alive()) Widgets.toast(ReaderActivity.this, "换源失败：" + errMsg(e));
                        }
                    });
                }
            }
        });
    }

    // ---------- 设置面板 ----------
    /** 设置组标题行：左标签（主色）+ 右当前值（次级色），value 为 null 时只有标签。 */
    private LinearLayout settingHeader(String name, TextView value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(label(name, 14), new LinearLayout.LayoutParams(0, -2, 1f));
        if (value != null) row.addView(value);
        return row;
    }

    private TextView settingValue(String text) {
        TextView t = label(text, 13);
        t.setTextColor(secondaryColor());
        t.setGravity(Gravity.END);
        return t;
    }

    private LinearLayout.LayoutParams headerParams(boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        if (!first) lp.topMargin = dp(Design.SPACE_PAGE);
        return lp;
    }

    // ---------- 亮度（v1.0.8） ----------

    /** 把 settings.brightness 应用到窗口：-1 = 不覆盖（跟随系统）。 */
    private void applyBrightness() {
        try {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.screenBrightness = settings.brightness < 0f
                    ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    : settings.brightness;
            getWindow().setAttributes(lp);
        } catch (Exception ignored) {}
    }

    // ---------- 自动阅读（v1.0.8） ----------

    private void setAutoRead(boolean on) {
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

    private void scheduleAutoRead() {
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

    private void refreshAutoReadBtn() {
        if (autoReadBtn != null) {
            autoReadBtn.setText(!autoReadOn ? "关" : (autoReadPaused ? "暂停" : "开"));
        }
        if (autoSpeedBtn != null) {
            autoSpeedBtn.setText(AutoReadPolicy.label(settings.autoReadSpeedIdx));
        }
    }

    // ---------- 设置面板（v1.0.8 QQ 阅读式布局） ----------

    private void showSettings() {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(Design.SPACE_PAGE), dp(Design.SPACE_PAGE), dp(Design.SPACE_PAGE), dp(Design.SPACE_PAGE));

        // 第一行：亮度滑杆 + 跟随系统
        LinearLayout brightRow = new LinearLayout(this);
        brightRow.setOrientation(LinearLayout.HORIZONTAL);
        brightRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView brightLabel = label("亮度", 14);
        brightRow.addView(brightLabel, new LinearLayout.LayoutParams(dp(44), -2));
        brightSeek = new SeekBar(this);
        brightSeek.setMax(100);
        boolean follow = settings.brightness < 0f;
        brightSeek.setProgress(follow ? 70 : Math.round(settings.brightness * 100f));
        brightSeek.setEnabled(!follow);
        brightRow.addView(brightSeek, new LinearLayout.LayoutParams(0, -2, 1f));
        followBrightCheck = new CheckBox(this);
        followBrightCheck.setText("跟随系统");
        followBrightCheck.setTextSize(13);
        followBrightCheck.setTextColor(primaryColor());
        followBrightCheck.setChecked(follow);
        brightRow.addView(followBrightCheck, new LinearLayout.LayoutParams(-2, -2));
        box.addView(brightRow);

        brightSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                if (!u) return;
                settings.brightness = 0.05f + 0.95f * (p / 100f);
                if (followBrightCheck != null && followBrightCheck.isChecked()) {
                    followBrightCheck.setChecked(false);
                }
                applyBrightness();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {
                settings.save(ReaderActivity.this);
            }
        });
        followBrightCheck.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean checked = followBrightCheck.isChecked();
                if (checked) {
                    settings.brightness = -1f;
                    brightSeek.setEnabled(false);
                } else {
                    settings.brightness = 0.7f;
                    brightSeek.setEnabled(true);
                    brightSeek.setProgress(Math.round(settings.brightness * 100f));
                }
                applyBrightness();
                settings.save(ReaderActivity.this);
            }
        });

        // 第二行：字号 A- / 数值 / A+ + 字体入口
        LinearLayout fontRow = new LinearLayout(this);
        fontRow.setOrientation(LinearLayout.HORIZONTAL);
        fontRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fontRowLp = new LinearLayout.LayoutParams(-1, -2);
        fontRowLp.topMargin = dp(Design.SPACE_PAGE);
        fontRow.addView(label("字号", 14), new LinearLayout.LayoutParams(dp(44), -2));
        TextView minusBtn = btn("A−");
        minusBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stepFontSize(-1f); }
        });
        fontRow.addView(minusBtn, new LinearLayout.LayoutParams(dp(52), -2));
        fontValueTv = label(String.valueOf((int) settings.fontSizeSp), 15);
        fontValueTv.setGravity(Gravity.CENTER);
        fontRow.addView(fontValueTv, new LinearLayout.LayoutParams(dp(40), -2));
        TextView plusBtn = btn("A+");
        plusBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { stepFontSize(1f); }
        });
        fontRow.addView(plusBtn, new LinearLayout.LayoutParams(dp(52), -2));
        fontEntryTv = btn(ReaderSettings.FONT_NAMES[settings.fontFamily] + " ›");
        fontEntryTv.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        fontEntryTv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showFontPicker(); }
        });
        fontRow.addView(fontEntryTv, new LinearLayout.LayoutParams(0, -2, 1f));
        box.addView(fontRow, fontRowLp);

        // 第三行：纸色圆点横排
        box.addView(settingHeader("纸色", null), headerParams(false));
        paperRow = new LinearLayout(this);
        paperRow.setOrientation(LinearLayout.HORIZONTAL);
        paperRow.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(paperRow);
        buildPaperRow();

        // 第四行：护眼 / 自动阅读 / 速度 / 更多设置
        // v1.0.9（问题 B）：四格等宽两行结构——上行功能名、下行状态值，
        // 各自单行不折行；旧版单个 TextView 拼「功能：状态」在窄屏被挤到
        // 词中折行（「自动阅/读：关」）。字段 eyeCareBtn 等指向值 TextView。
        LinearLayout funcRow = new LinearLayout(this);
        funcRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams funcLp = new LinearLayout.LayoutParams(-1, -2);
        funcLp.topMargin = dp(Design.SPACE_PAGE);
        LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -2, 1f);
        eyeCareBtn = funcValueText();
        funcRow.addView(funcCell("护眼", eyeCareBtn, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleEyeCare(); }
        }), cell);
        autoReadBtn = funcValueText();
        funcRow.addView(funcCell("自动阅读", autoReadBtn, new View.OnClickListener() {
            @Override public void onClick(View v) { setAutoRead(!autoReadOn); }
        }), cell);
        autoSpeedBtn = funcValueText();
        funcRow.addView(funcCell("速度", autoSpeedBtn, new View.OnClickListener() {
            @Override public void onClick(View v) {
                settings.autoReadSpeedIdx =
                        AutoReadPolicy.nextSpeed(settings.autoReadSpeedIdx);
                settings.save(ReaderActivity.this);
                refreshAutoReadBtn();
                scheduleAutoRead();
            }
        }), cell);
        TextView moreValue = funcValueText();
        moreValue.setText("›");
        funcRow.addView(funcCell("更多设置", moreValue, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (settingsDialog != null) settingsDialog.dismiss();
                showMoreSettings();
            }
        }), cell);
        box.addView(funcRow, funcLp);
        refreshAutoReadBtn();
        if (eyeCareBtn != null) eyeCareBtn.setText(eyeCareValue());

        settingsDialog = new GlassDialog.Builder(this)
                .bottomSheet(true)
                .colors(settings.bgColor(), primaryColor(), secondaryColor(), Design.accent)
                .content(boundedSettingsScroll(box))
                .build();
        settingsDialog.show();
    }

    private String eyeCareValue() { return settings.eyeCare ? "开" : "关"; }

    private ScrollView boundedSettingsScroll(View content) {
        int maxHeight = Math.round(getResources().getDisplayMetrics().heightPixels * 0.82f);
        BoundedScrollView scroll = new BoundedScrollView(this, maxHeight);
        scroll.addView(content, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    /** 底行格的值 TextView：次级色 12sp、单行居中（字段 eyeCareBtn 等指向它）。 */
    private TextView funcValueText() {
        TextView t = label("", 12);
        t.setTextColor(secondaryColor());
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** 设置面板底行格：等宽两行——上行功能名（主色 13sp）、下行状态值，两行均单行不折行。 */
    private LinearLayout funcCell(String name, TextView value, View.OnClickListener click) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(2), dp(6), dp(2), dp(6));
        c.setClickable(true);
        c.setBackground(pressFeedback());
        TextView n = label(name, 13);
        n.setSingleLine(true);
        n.setGravity(Gravity.CENTER);
        c.addView(n, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-1, -2);
        vlp.topMargin = dp(2);
        c.addView(value, vlp);
        if (click != null) c.setOnClickListener(click);
        return c;
    }

    /** 字号步进（A-/A+）：14..26 钳制，即时生效+保存，数值同步。 */
    private void stepFontSize(float delta) {
        float v = settings.fontSizeSp + delta;
        if (v < 14f) v = 14f;
        if (v > 26f) v = 26f;
        if (v == settings.fontSizeSp) return;
        settings.fontSizeSp = v;
        applySettingsChanged();
        if (fontValueTv != null) fontValueTv.setText(String.valueOf((int) settings.fontSizeSp));
    }

    /** 字体入口：系统默认 / 宋体 / 等宽三选一（真实生效于正文 Paint 与分页测宽）。 */
    private void showFontPicker() {
        new GlassDialog.Builder(this)
                .title("字体")
                .singleChoice(ReaderSettings.FONT_NAMES, settings.fontFamily,
                        new GlassDialog.ItemListener() {
                            @Override public void onItem(int index) {
                                settings.fontFamily = index;
                                applySettingsChanged();
                                if (fontEntryTv != null) {
                                    fontEntryTv.setText(ReaderSettings.FONT_NAMES[index] + " ›");
                                }
                            }
                        })
                .colors(settings.bgColor(), primaryColor(), secondaryColor(), Design.accent)
                .show();
    }

    /** 纸色圆点行：填充纸色、选中 accent 描边；点选即切主题并关护眼联动状态。 */
    private void buildPaperRow() {
        if (paperRow == null) return;
        paperRow.removeAllViews();
        for (int i = 0; i < ReaderSettings.THEME_COLORS.length; i++) {
            final int ti = i;
            View circle = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(ReaderSettings.THEME_COLORS[i][0]);
            if (i == settings.theme) g.setStroke(dp(2), Design.accent);
            else g.setStroke(dp(1), 0x33000000);
            circle.setBackground(g);
            circle.setContentDescription(ReaderSettings.THEME_NAMES[i]);
            circle.setClickable(true);
            circle.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    selectPaperTheme(ti);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
            lp.setMargins(dp(Design.SPACE_XS), dp(Design.SPACE_XS), dp(Design.SPACE_XS), dp(Design.SPACE_XS));
            paperRow.addView(circle, lp);
        }
    }

    /** 护眼开关：开 = 切到护眼绿预设并记住原纸色；关 = 恢复原纸色。状态持久化。 */
    private void toggleEyeCare() {
        if (settings.eyeCare) {
            settings.theme = settings.themeBeforeEyeCare;
            settings.eyeCare = false;
        } else {
            settings.themeBeforeEyeCare = settings.theme;
            settings.theme = ReaderSettings.EYE_CARE_THEME;
            settings.eyeCare = true;
        }
        applySettingsChanged();
        buildPaperRow();
        if (eyeCareBtn != null) eyeCareBtn.setText(eyeCareValue());
    }

    /** 所有用户纸色入口共用：手动选纸色统一退出护眼联动，避免状态分裂。 */
    private void selectPaperTheme(int index) {
        if (index < 0 || index >= ReaderSettings.THEME_COLORS.length) return;
        settings.theme = index;
        settings.eyeCare = false;
        applySettingsChanged();
        buildPaperRow();
        if (eyeCareBtn != null) eyeCareBtn.setText(eyeCareValue());
    }

    /** 更多设置：承接原设置面板的行距 / 边距 / 段落间距 / 翻页 / 主题（持久化 key 不变）。 */
    private void showMoreSettings() {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(Design.SPACE_PAGE), dp(Design.SPACE_PAGE), dp(Design.SPACE_PAGE), dp(Design.SPACE_PAGE));

        final TextView lineValue = settingValue(
                String.format(Locale.getDefault(), "%.1f", settings.lineSpacing));
        box.addView(settingHeader("行距", lineValue), headerParams(true));
        SeekBar lineSeek = new SeekBar(this);
        lineSeek.setMax(10); lineSeek.setProgress(Math.round((settings.lineSpacing - 1.2f) / 0.1f));
        box.addView(lineSeek);
        final TextView marginValue = settingValue(settings.marginDp + "dp");
        box.addView(settingHeader("边距", marginValue), headerParams(false));
        SeekBar marginSeek = new SeekBar(this);
        marginSeek.setMax(40 - 8); marginSeek.setProgress(settings.marginDp - 8);
        box.addView(marginSeek);

        final TextView paraBtn = btn(paragraphLabel());
        LinearLayout paraRow = new LinearLayout(this);
        paraRow.setOrientation(LinearLayout.HORIZONTAL);
        paraRow.setGravity(Gravity.CENTER_VERTICAL);
        paraRow.addView(label("段落间距", 14), new LinearLayout.LayoutParams(0, -2, 1f));
        paraRow.addView(paraBtn, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams paraLp = new LinearLayout.LayoutParams(-1, -2);
        paraLp.topMargin = dp(Design.SPACE_PAGE);
        box.addView(paraRow, paraLp);
        paraBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                settings.paragraphSpacing = !settings.paragraphSpacing;
                applySettingsChanged();
                paraBtn.setText(paragraphLabel());
            }
        });

        box.addView(settingHeader("翻页", null), headerParams(false));
        final LinearLayout animRow = new LinearLayout(this);
        animRow.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(animRow);
        buildAnimRow(animRow);
        box.addView(settingHeader("主题", null), headerParams(false));
        final LinearLayout themeRow = new LinearLayout(this);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(themeRow);
        buildThemeRow(themeRow);

        lineSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                if (!u) return;
                settings.lineSpacing = 1.2f + p * 0.1f;
                lineValue.setText(String.format(Locale.getDefault(), "%.1f", settings.lineSpacing));
                scheduleSettingsApply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { flushSettingsApply(); }
        });
        marginSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) {
                if (!u) return;
                settings.marginDp = 8 + p;
                marginValue.setText(settings.marginDp + "dp");
                scheduleSettingsApply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) { flushSettingsApply(); }
        });

        new GlassDialog.Builder(this)
                .bottomSheet(true)
                .colors(settings.bgColor(), primaryColor(), secondaryColor(), Design.accent)
                .content(boundedSettingsScroll(box))
                .show();
    }

    private String paragraphLabel() { return settings.paragraphSpacing ? "开" : "关"; }

    private void scheduleSettingsApply() {
        settingsChangeHandler.removeCallbacks(settingsApplyRunnable);
        settingsChangeHandler.postDelayed(settingsApplyRunnable, SETTINGS_APPLY_DELAY_MS);
    }

    private void flushSettingsApply() {
        settingsChangeHandler.removeCallbacks(settingsApplyRunnable);
        applySettingsChanged();
    }

    /** 翻页方式行：滑动 / 仿真 两个并排选项，样式仿主题色块（普通底色 + 选中 accent 描边）。 */
    private void buildAnimRow(final LinearLayout animRow) {
        animRow.removeAllViews();
        final String[] names = {"滑动", "仿真"};
        int fg = primaryColor();
        for (int i = 0; i < names.length; i++) {
            final int ai = i;
            TextView sw = new TextView(this);
            sw.setText(names[i]);
            sw.setTextSize(13); sw.setGravity(Gravity.CENTER);
            sw.setTextColor(fg);
            GradientDrawable g = new GradientDrawable();
            g.setColor(Color.argb(0x1A, Color.red(fg), Color.green(fg), Color.blue(fg)));
            g.setCornerRadius(dp(10));
            if (i == settings.pageAnim) g.setStroke(dp(2), Design.accent);
            sw.setBackground(g);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    settings.pageAnim = ai; applySettingsChanged(); buildAnimRow(animRow);
                }
            });
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, dp(44), 1f);
            lp2.setMargins(dp(Design.SPACE_XS), dp(Design.SPACE_XS), dp(Design.SPACE_XS), dp(Design.SPACE_XS));
            animRow.addView(sw, lp2);
        }
    }

    /** 主题色块行：点击切换主题、选中描边，切换后重建以刷新描边。 */
    private void buildThemeRow(final LinearLayout themeRow) {
        themeRow.removeAllViews();
        for (int i = 0; i < ReaderSettings.THEME_COLORS.length; i++) {
            final int ti = i;
            TextView sw = new TextView(this);
            sw.setText(ReaderSettings.THEME_NAMES[i]);
            sw.setTextSize(11); sw.setGravity(Gravity.CENTER);
            sw.setTextColor(ReaderSettings.THEME_COLORS[i][1]);
            GradientDrawable g = new GradientDrawable();
            g.setColor(ReaderSettings.THEME_COLORS[i][0]);
            g.setCornerRadius(dp(10));
            if (i == settings.theme) g.setStroke(dp(2), Design.accent);
            sw.setBackground(g);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    selectPaperTheme(ti);
                    buildThemeRow(themeRow);
                }
            });
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, dp(44), 1f);
            lp2.setMargins(dp(Design.SPACE_XS), dp(Design.SPACE_XS), dp(Design.SPACE_XS), dp(Design.SPACE_XS));
            themeRow.addView(sw, lp2);
        }
    }

    /** 设置变更：保存 + ReaderView 重新分页保持偏移 + 玻璃栏深浅重设。 */
    private void applySettingsChanged() {
        settings.save(this);
        readerView.applySettings(settings);
        // 次级色文字随新主题刷新，避免换主题后仍是旧主题色
        if (chapterTv != null) chapterTv.setTextColor(secondaryColor());
        if (progressChapterTv != null) progressChapterTv.setTextColor(secondaryColor());
        if (progressPercentTv != null) progressPercentTv.setTextColor(secondaryColor());
        if (ttsTitleTv != null) ttsTitleTv.setTextColor(secondaryColor());
        try {
            topBar.setup(blurTarget, settings.isDark(), true);
            bottomBar.setup(blurTarget, settings.isDark(), true);
            if (ttsBar != null) ttsBar.setup(blurTarget, settings.isDark(), true);
        } catch (Exception ignored) {}
        updateProgressUi();
        refreshGlContent();
    }
}
