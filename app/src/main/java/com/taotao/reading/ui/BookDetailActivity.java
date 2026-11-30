package com.taotao.reading.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.taotao.reading.R;
import com.taotao.reading.data.Book;
import com.taotao.reading.data.BookDao;
import com.taotao.reading.data.SourceDao;
import com.taotao.reading.reader.ReaderActivity;
import com.taotao.reading.source.BookDetail;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.SearchBook;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;

/** 搜索结果书籍详情：封面/作者/简介/最新章节 + 加入书架 / 开始阅读。 */
public class BookDetailActivity extends Activity {

    private String sourceUrl, bookUrl, name, author, coverUrl, intro, lastChapter;
    private String tocUrl;
    private TextView introText;
    private TextView addBtn;
    private TextView readBtn;
    private BookDao bookDao;
    private long shelfBookId = -1;
    private boolean detailLoaded;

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
            // 同 MainActivity：先强制安装 DecorView，避免 getInsetsController() 在
            // setContentView 前因 PhoneWindow.mDecor==null 抛 NPE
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
        content.setPadding(padH, Dimen.dp(this, 12), padH, Dimen.dp(this, 110));
        scroll.addView(content);
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 顶部栏：返回 + 标题
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(padH, Dimen.dp(this, 8), padH, Dimen.dp(this, 8));
        ImageView back = new ImageView(this);
        back.setImageDrawable(Icons.of(this, Icons.BACK, Design.textPrimary, 22));
        back.setBackground(Widgets.pressBg(this, Design.surfaceAlt, 20));
        int bp = Dimen.dp(this, 9);
        back.setPadding(bp, bp, bp, bp);
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(Dimen.dp(this, 40), Dimen.dp(this, 40)));
        TextView title = Widgets.text(this, "书籍详情", Design.TEXT_HEADING, Design.textPrimary, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        topBar.addView(title, tlp);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        root.addView(topBar, topLp);

        // 头部：封面 + 基本信息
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
        if (!lastChapter.isEmpty()) info.addView(infoLine("最新章节：" + lastChapter));
        info.addView(infoLine("来源：在线书源"));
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
        inlp.topMargin = Dimen.dp(this, 8);
        content.addView(introText, inlp);

        // 底部操作条
        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(Design.surface);
        bottomBar.setPadding(padH, Dimen.dp(this, Design.SPACE_ITEM), padH, Dimen.dp(this, Design.SPACE_ITEM));
        addBtn = Widgets.ghostButton(this, "加入书架");
        addBtn.setOnClickListener(v -> addToShelf(false));
        readBtn = Widgets.primaryButton(this, "开始阅读");
        readBtn.setOnClickListener(v -> addToShelf(true));
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        b2.leftMargin = Dimen.dp(this, 10);
        bottomBar.addView(addBtn, b1);
        bottomBar.addView(readBtn, b2);
        FrameLayout.LayoutParams botLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        botLp.gravity = Gravity.BOTTOM;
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
            topBar.setPadding(padH, top + Dimen.dp(this, 8), padH, Dimen.dp(this, 8));
            content.setPadding(padH, top + Dimen.dp(this, 64), padH, Dimen.dp(this, 110));
            bottomBar.setPadding(padH, Dimen.dp(this, Design.SPACE_ITEM), padH, Dimen.dp(this, Design.SPACE_ITEM) + bottom);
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
            App.onMain(() -> {
                if (isFinishing()) return;
                shelfBookId = f;
                if (f > 0) {
                    addBtn.setText("已在书架");
                    addBtn.setEnabled(false);
                    addBtn.setAlpha(0.55f);
                }
            });
        });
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
            if (src == null) return;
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
                App.onMain(() -> {
                    if (isFinishing()) return;
                    detailLoaded = true;
                    if (d.tocUrl != null && !d.tocUrl.isEmpty()) tocUrl = d.tocUrl;
                    if (d.intro != null && !d.intro.isEmpty()) {
                        intro = d.intro;
                        introText.setText(d.intro);
                    } else if (intro.isEmpty()) {
                        introText.setText("暂无简介");
                    }
                });
            } catch (Exception e) {
                App.onMain(() -> {
                    if (!isFinishing() && intro.isEmpty()) introText.setText("详情加载失败，仍可加入书架后阅读");
                });
            }
        });
    }

    private void addToShelf(boolean thenRead) {
        if (shelfBookId > 0) {
            if (thenRead) openReader(shelfBookId);
            return;
        }
        addBtn.setEnabled(false);
        readBtn.setEnabled(false);
        App.io().execute(() -> {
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
            long id = bookDao.insert(b);
            App.onMain(() -> {
                if (isFinishing()) return;
                shelfBookId = id;
                addBtn.setText("已在书架");
                addBtn.setAlpha(0.55f);
                readBtn.setEnabled(true);
                Widgets.toast(this, "已加入书架");
                if (thenRead) openReader(id);
            });
        });
    }

    private void openReader(long bookId) {
        Intent i = new Intent(this, ReaderActivity.class);
        i.putExtra("bookId", bookId);
        startActivity(i);
    }
}
