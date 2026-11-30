package com.taotao.reading.reader;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.taotao.reading.data.Book;
import com.taotao.reading.data.BookDao;
import com.taotao.reading.data.Chapter;
import com.taotao.reading.data.ContentCache;
import com.taotao.reading.data.SourceDao;
import com.taotao.reading.glass.GlassBar;
import com.taotao.reading.glass.blur.BlurTarget;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.source.TocItem;
import com.taotao.reading.util.App;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 阅读页：沉浸全屏 + 玻璃顶/底栏 + 目录抽屉(Dialog) + 设置面板(Dialog)。
 * 本地书按章节字符偏移截取全文；在线书走 ContentCache / SourceEngine。
 * 进度口径：lastChapterIndex=章 index，lastReadOffset=章内偏移（ReaderView 页首偏移）。
 */
public class ReaderActivity extends Activity {

    private long bookId;
    private Book book;
    private BookDao bookDao;
    private ContentCache contentCache;
    private ReaderSettings settings;
    private List<Chapter> chapters = new ArrayList<Chapter>();
    private int chapterIndex = 0;
    private String fullText; // 本地书全文缓存
    private String currentChapterText = "";

    private BlurTarget blurTarget;
    private ReaderView readerView;
    private GlassBar topBar, bottomBar;
    private TextView titleTv, chapterTv;
    private SeekBar progressSeek;
    private ProgressBar loadingBar;
    private LinearLayout errorBox;
    private TextView errorTv;
    private boolean menuVisible = false;
    private boolean loading = false;

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
    private boolean alive() { return !isFinishing() && (Build.VERSION.SDK_INT < 17 || !isDestroyed()); }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 沉浸：edge-to-edge、系统栏透明
        Window w = getWindow();
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 21) {
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
        bookId = getIntent() != null ? getIntent().getLongExtra("bookId", -1) : -1;
        if (bookId < 0) { Toast.makeText(this, "书籍无效", Toast.LENGTH_SHORT).show(); finish(); return; }
        bookDao = new BookDao(this);
        contentCache = new ContentCache(this);
        settings = ReaderSettings.load(this);
        book = bookDao.get(bookId);
        if (book == null) { Toast.makeText(this, "书籍不存在", Toast.LENGTH_SHORT).show(); finish(); return; }

        buildUi();
        hideSystemBars();
        loadBook();
    }

    // ---------- UI 构建 ----------
    private TextView btn(String text) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(15); t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), dp(8), dp(10), dp(8));
        t.setTextColor(settings.isDark() ? 0xFFEDEDED : 0xFF222222);
        return t;
    }
    private TextView label(String text, float sp) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(sp);
        t.setTextColor(settings.isDark() ? 0xFFEDEDED : 0xFF222222);
        return t;
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);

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
            }
        });

        // 顶栏
        topBar = new GlassBar(this);
        try { topBar.setup(blurTarget, settings.isDark(), true); } catch (Exception ignored) {}
        LinearLayout topIn = new LinearLayout(this);
        topIn.setOrientation(LinearLayout.HORIZONTAL);
        topIn.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = btn("←");
        back.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finish(); } });
        topIn.addView(back);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titleTv = label(book.name == null ? "" : book.name, 16);
        chapterTv = label("", 12);
        titles.addView(titleTv); titles.addView(chapterTv);
        topIn.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));
        topBar.addView(topIn, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        tp.setMargins(dp(12), dp(28), dp(12), 0);
        root.addView(topBar, tp);

        // 底栏
        bottomBar = new GlassBar(this);
        try { bottomBar.setup(blurTarget, settings.isDark(), true); } catch (Exception ignored) {}
        LinearLayout botIn = new LinearLayout(this);
        botIn.setOrientation(LinearLayout.VERTICAL);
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
        TextView prevB = btn("上一章"), tocB = btn("目录"), setB = btn("设置"), nextB = btn("下一章");
        prevB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { prevChapter(false); } });
        nextB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { nextChapter(); } });
        tocB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showToc(); } });
        setB.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { showSettings(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        row.addView(prevB, lp); row.addView(tocB, lp); row.addView(setB, lp); row.addView(nextB, lp);
        botIn.addView(row);
        bottomBar.addView(botIn, new FrameLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        bp.setMargins(dp(12), 0, dp(12), dp(24));
        root.addView(bottomBar, bp);

        // 加载/错误层
        loadingBar = new ProgressBar(this);
        loadingBar.setVisibility(View.GONE);
        root.addView(loadingBar, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        errorBox = new LinearLayout(this);
        errorBox.setOrientation(LinearLayout.VERTICAL);
        errorBox.setGravity(Gravity.CENTER);
        errorTv = label("加载失败，点击重试", 15);
        errorTv.setGravity(Gravity.CENTER);
        errorBox.addView(errorTv);
        Button retry = new Button(this);
        retry.setText("重试");
        retry.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { loadChapter(chapterIndex, 0); } });
        errorBox.addView(retry);
        errorBox.setVisibility(View.GONE);
        errorBox.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { loadChapter(chapterIndex, 0); } });
        root.addView(errorBox, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        topBar.setVisibility(View.GONE);
        bottomBar.setVisibility(View.GONE);
        setContentView(root);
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
        if (vis) showSystemBars(); else hideSystemBars();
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
        setLoading(false);
        errorTv.setText(msg + "\n点击重试");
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
                        fullText = readLocalText(book.localPath, book.charset);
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
        List<TocItem> items = SourceEngine.fetchToc(src, tocUrl);
        List<Chapter> out = new ArrayList<Chapter>();
        if (items != null) for (int i = 0; i < items.size(); i++) {
            Chapter c = new Chapter();
            c.bookId = bookId; c.index = i; c.title = items.get(i).title; c.url = items.get(i).url;
            out.add(c);
        }
        return out;
    }

    private static String readLocalText(String path, String charset) throws Exception {
        if (path == null) throw new Exception("本地文件路径为空");
        InputStream in = new FileInputStream(path);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int r;
            while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
            byte[] bytes = bos.toByteArray();
            String cs = (charset == null || charset.isEmpty()) ? "UTF-8" : charset;
            try { return new String(bytes, cs); }
            catch (Exception e) { return new String(bytes, "UTF-8"); }
        } finally { in.close(); }
    }

    private void loadChapter(final int idx, final int startOffset) {
        if (chapters.isEmpty() || idx < 0 || idx >= chapters.size()) return;
        chapterIndex = idx;
        final Chapter ch = chapters.get(idx);
        if (chapterTv != null) chapterTv.setText(ch.title == null ? "" : ch.title);
        if (book.type == 0) {
            // 本地：全文已缓存，直接截取
            if (fullText == null) { loadBook(); return; }
            int s = Math.max(0, Math.min(ch.startOffset, fullText.length()));
            int e = Math.max(s, Math.min(ch.endOffset, fullText.length()));
            if (ch.endOffset <= 0) e = fullText.length();
            String txt = fullText.substring(s, e);
            showChapter(txt, ch, startOffset);
            return;
        }
        setLoading(true);
        App.io().execute(new Runnable() {
            @Override public void run() {
                try {
                    String txt = ch.url == null ? null : contentCache.get(ch.url);
                    if (txt == null || txt.isEmpty()) {
                        SourceDao dao = new SourceDao(ReaderActivity.this);
                        SourceDao.SourceRow row = book.sourceUrl == null ? null : dao.getByUrl(book.sourceUrl);
                        if (row == null || row.rawJson == null) throw new Exception("书源不存在");
                        BookSource src = BookSource.parse(row.rawJson);
                        txt = SourceEngine.fetchContent(src, ch.url);
                        if (txt != null && ch.url != null) contentCache.put(ch.url, txt);
                    }
                    final String ft = txt == null ? "" : txt;
                    App.onMain(new Runnable() {
                        @Override public void run() { if (alive()) { setLoading(false); showChapter(ft, ch, startOffset); } }
                    });
                } catch (final Exception e) {
                    App.onMain(new Runnable() { @Override public void run() { if (alive()) showError("正文加载失败：" + errMsg(e)); } });
                }
            }
        });
    }

    private void showChapter(String txt, Chapter ch, int startOffset) {
        currentChapterText = txt;
        readerView.setChapterTitle(ch.title == null ? "" : ch.title);
        readerView.setContent(txt, settings, Math.max(0, startOffset));
        setLoading(false);
        updateProgressUi();
        saveProgress();
    }

    private void nextChapter() {
        if (chapterIndex + 1 < chapters.size()) loadChapter(chapterIndex + 1, 0);
        else Toast.makeText(this, "已经是最后一章", Toast.LENGTH_SHORT).show();
    }
    private void prevChapter(boolean toEnd) {
        if (chapterIndex - 1 >= 0) {
            // toEnd 时用大偏移定位末页（ReaderView 分页会钳到最后一页）
            loadChapter(chapterIndex - 1, toEnd ? Integer.MAX_VALUE / 2 : 0);
        } else Toast.makeText(this, "已经是第一章", Toast.LENGTH_SHORT).show();
    }

    private void updateProgressUi() {
        if (progressSeek == null || chapters.isEmpty()) return;
        int pc = Math.max(1, readerView.getPageCount());
        double frac = (chapterIndex + (readerView.getCurrentPageIndex() + 1.0) / pc) / chapters.size();
        progressSeek.setProgress((int) Math.round(frac * 1000));
    }

    private void saveProgress() {
        if (book == null || chapters.isEmpty()) return;
        try { bookDao.updateProgress(bookId, chapterIndex, readerView.getCurrentPageStartOffset()); } catch (Exception ignored) {}
    }

    @Override protected void onPause() { super.onPause(); saveProgress(); }

    private static String errMsg(Exception e) {
        String m = e == null ? null : e.getMessage();
        return m == null || m.isEmpty() ? "未知错误" : m;
    }

    // ---------- 目录 ----------
    private void showToc() {
        if (chapters.isEmpty()) return;
        final Dialog d = new Dialog(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(settings.bgColor());
        TextView head = label("目录（共" + chapters.size() + "章）", 16);
        head.setPadding(dp(16), dp(12), dp(16), dp(8));
        box.addView(head);
        ListView lv = new ListView(this);
        final List<String> titles = new ArrayList<String>();
        for (Chapter c : chapters) titles.add(c.title == null ? "" : c.title);
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, titles) {
            @Override public View getView(int pos, View cv, ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, cv, parent);
                boolean cur = pos == chapterIndex;
                t.setTextColor(cur ? 0xFF2E7D32 : (settings.isDark() ? 0xFFEDEDED : 0xFF222222));
                t.setBackgroundColor(settings.bgColor());
                if (cur) t.setText("▶ " + titles.get(pos));
                return t;
            }
        };
        lv.setAdapter(ad);
        lv.setSelection(chapterIndex);
        lv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { d.dismiss(); loadChapter(pos, 0); }
        });
        box.addView(lv, new LinearLayout.LayoutParams(-1, 0, 1f));
        d.setContentView(box);
        Window win = d.getWindow();
        if (win != null) win.setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.85), -1);
        d.show();
    }

    // ---------- 设置面板 ----------
    private void showSettings() {
        final Dialog d = new Dialog(this);
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(16));
        box.setBackgroundColor(settings.bgColor());

        box.addView(label("字号 " + (int) settings.fontSizeSp + "sp", 14));
        SeekBar fontSeek = new SeekBar(this);
        fontSeek.setMax(26 - 14); fontSeek.setProgress((int) settings.fontSizeSp - 14);
        box.addView(fontSeek);
        box.addView(label("行距 " + String.format("%.1f", settings.lineSpacing), 14));
        SeekBar lineSeek = new SeekBar(this);
        lineSeek.setMax(10); lineSeek.setProgress(Math.round((settings.lineSpacing - 1.2f) / 0.1f));
        box.addView(lineSeek);
        box.addView(label("边距 " + settings.marginDp + "dp", 14));
        SeekBar marginSeek = new SeekBar(this);
        marginSeek.setMax(40 - 8); marginSeek.setProgress(settings.marginDp - 8);
        box.addView(marginSeek);
        box.addView(label("主题", 14));
        final LinearLayout themeRow = new LinearLayout(this);
        themeRow.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(themeRow);

        buildThemeRow(themeRow);
        // 每条 SeekBar 独立监听，变更即时生效+保存
        fontSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { if (u) { settings.fontSizeSp = 14 + p; applySettingsChanged(); } }
            @Override public void onStartTrackingTouch(SeekBar s) {} @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        lineSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { if (u) { settings.lineSpacing = 1.2f + p * 0.1f; applySettingsChanged(); } }
            @Override public void onStartTrackingTouch(SeekBar s) {} @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        marginSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean u) { if (u) { settings.marginDp = 8 + p; applySettingsChanged(); } }
            @Override public void onStartTrackingTouch(SeekBar s) {} @Override public void onStopTrackingTouch(SeekBar s) {}
        });

        d.setContentView(box);
        Window win = d.getWindow();
        if (win != null) {
            win.setGravity(Gravity.BOTTOM);
            win.setLayout(-1, (int) (getResources().getDisplayMetrics().heightPixels * 0.45));
        }
        d.show();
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
            g.setCornerRadius(dp(8));
            if (i == settings.theme) g.setStroke(dp(2), 0xFF2E7D32);
            sw.setBackground(g);
            sw.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    settings.theme = ti; applySettingsChanged(); buildThemeRow(themeRow);
                }
            });
            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, dp(44), 1f);
            lp2.setMargins(dp(3), dp(4), dp(3), dp(4));
            themeRow.addView(sw, lp2);
        }
    }

    /** 设置变更：保存 + ReaderView 重新分页保持偏移 + 玻璃栏深浅重设。 */
    private void applySettingsChanged() {
        settings.save(this);
        readerView.applySettings(settings);
        try {
            topBar.setup(blurTarget, settings.isDark(), true);
            bottomBar.setup(blurTarget, settings.isDark(), true);
        } catch (Exception ignored) {}
        updateProgressUi();
    }
}
