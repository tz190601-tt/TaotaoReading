package com.taotao.reading.ui;

import android.app.Activity;
import android.app.Dialog;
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
import com.taotao.reading.data.Book;
import com.taotao.reading.data.BookDao;
import com.taotao.reading.data.Chapter;
import com.taotao.reading.data.DownloadedStore;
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

/** 搜索结果书籍详情：封面/作者/简介/最新章节 + 加入书架 / 开始阅读。 */
public class BookDetailActivity extends Activity {

    private String sourceUrl, bookUrl, name, author, coverUrl, intro, lastChapter;
    private String tocUrl;
    private TextView introText;
    private TextView addBtn;
    private TextView changeBtn;
    private TextView dlBtn;
    private TextView readBtn;
    private TextView dlStatus;
    private BookDao bookDao;
    private long shelfBookId = -1;
    /** 点了「下载整本」但书还没入架：入架成功后自动接着打开下载。 */
    private boolean pendingDownload = false;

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
        content.setPadding(padH, Dimen.dp(this, Design.SPACE_ITEM), padH, Dimen.dp(this, 110));
        scroll.addView(content);
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // 顶部栏：返回 + 标题
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(padH, Dimen.dp(this, Design.SPACE_SM), padH, Dimen.dp(this, Design.SPACE_SM));
        ImageView back = new ImageView(this);
        back.setImageDrawable(Icons.of(this, Icons.BACK, Design.textPrimary, 22));
        back.setBackground(Widgets.pressBg(this, Design.surfaceAlt, Design.RADIUS_PILL));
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

        // 底部操作条
        LinearLayout bottomBar = new LinearLayout(this);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setBackgroundColor(Design.surface);
        bottomBar.setPadding(padH, Dimen.dp(this, Design.SPACE_ITEM), padH, Dimen.dp(this, Design.SPACE_ITEM));
        addBtn = Widgets.ghostButton(this, "加入书架");
        addBtn.setOnClickListener(v -> addToShelf(false));
        changeBtn = Widgets.ghostButton(this, "换源");
        changeBtn.setOnClickListener(v -> onChangeSourceClicked());
        dlBtn = Widgets.ghostButton(this, "下载整本");
        dlBtn.setOnClickListener(v -> onDownloadClicked());
        readBtn = Widgets.primaryButton(this, "开始阅读");
        readBtn.setOnClickListener(v -> addToShelf(true));
        // v1.0.7：四钮统一 MATCH_PARENT 高度——原 WRAP_CONTENT 时各钮按自身
        // 文字行数定高，两行字的「加入书架/下载整本/开始阅读」高、单行字的
        // 「换源」明显矮一截（真机截图实证）。等高后由最高者决定行高，
        // 文字已在 Widgets 按钮里 Gravity.CENTER 居中。
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        b2.leftMargin = Dimen.dp(this, Design.HEADER_TOP);
        LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        b3.leftMargin = Dimen.dp(this, Design.HEADER_TOP);
        LinearLayout.LayoutParams b4 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        b4.leftMargin = Dimen.dp(this, Design.HEADER_TOP);
        bottomBar.addView(addBtn, b1);
        bottomBar.addView(changeBtn, b2);
        bottomBar.addView(dlBtn, b3);
        bottomBar.addView(readBtn, b4);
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
            topBar.setPadding(padH, top + Dimen.dp(this, Design.SPACE_SM), padH, Dimen.dp(this, Design.SPACE_SM));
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
                refreshDownloadStatus();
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
            if (src == null) {
                // 书源已被删除/损坏：给出明确文案，别让界面永远停在「正在加载详情…」
                App.onMain(() -> {
                    if (!isFinishing() && intro.isEmpty()) {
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
                App.onMain(() -> {
                    if (isFinishing()) return;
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
            try {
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
                    if (isFinishing()) return;
                    shelfBookId = id;
                    addBtn.setText("已在书架");
                    addBtn.setAlpha(0.55f);
                    readBtn.setEnabled(true);
                    Widgets.toast(this, "已加入书架");
                    refreshDownloadStatus();
                    if (pendingDownload) {
                        pendingDownload = false;
                        // v1.5.1：取书记录挪 IO 线程（原在主线程回调里同步读库）
                        App.io().execute(() -> {
                            final Book shelf = bookDao.get(id);
                            App.onMain(() -> {
                                if (!isFinishing() && shelf != null) {
                                    DownloadUi.show(this, shelf,
                                            this::refreshDownloadStatus, null);
                                }
                            });
                        });
                    }
                    if (thenRead) openReader(id);
                });
            } catch (Exception e) {
                // 1.0 审查修复：原实现无 try/catch，入库失败时异常被线程池吞掉，
                // 两个按钮已置灰、界面永久卡死。失败必须恢复按钮并提示
                App.onMain(() -> {
                    if (isFinishing()) return;
                    pendingDownload = false;
                    addBtn.setEnabled(true);
                    readBtn.setEnabled(true);
                    Widgets.toast(this, "加入书架失败，请重试");
                });
            }
        });
    }

    // ---------- 换源 ----------
    /** 不可取消的加载弹窗（ProgressBar + 文案）。 */
    private Dialog loadingDialog(String msg) {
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
        Dialog d = new GlassDialog.Builder(this).title("换源").content(box).cancelable(false).build();
        d.show();
        return d;
    }

    private void onChangeSourceClicked() {
        final Dialog loading = loadingDialog("正在搜索其他书源…");
        final String bookName = name;
        final String bookAuthor = author;
        final String exclude = sourceUrl;
        App.io().execute(() -> {
            final List<SourceChanger.Scored> ranked =
                    SourceSwitchHelper.searchCandidates(this, bookName, bookAuthor, exclude);
            App.onMain(() -> {
                loading.dismiss();
                if (isFinishing()) return;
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
        final Dialog[] dlg = new Dialog[1];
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
            // 未在书架：直接以新源候选打开新的详情页
            Intent i = new Intent(this, BookDetailActivity.class);
            i.putExtra("sourceUrl", target.sourceUrl);
            i.putExtra("bookUrl", target.bookUrl);
            i.putExtra("name", nn(target.name));
            i.putExtra("author", nn(target.author));
            i.putExtra("coverUrl", nn(target.coverUrl));
            i.putExtra("intro", nn(target.intro));
            i.putExtra("lastChapter", nn(target.lastChapter));
            startActivity(i);
            finish();
            return;
        }
        // 已在书架：走与阅读页相同的切换落库逻辑
        final Dialog loading = loadingDialog("正在切换书源…");
        App.io().execute(() -> {
            try {
                Book shelf = bookDao.get(shelfBookId);
                if (shelf == null) throw new Exception("书籍不存在");
                List<Chapter> oldChapters = bookDao.chapters(shelfBookId);
                final SourceSwitchHelper.Result r = SourceSwitchHelper.switchBook(
                        this, shelf, oldChapters, shelf.lastChapterIndex, target);
                App.onMain(() -> {
                    loading.dismiss();
                    if (isFinishing()) return;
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
                        e.printStackTrace(); // 原始异常只进日志
                        Widgets.toast(this, "换源失败：" + com.taotao.reading.util.FriendlyError.of(e));
                    }
                });
            }
        });
    }

    private void openReader(long bookId) {
        Intent i = new Intent(this, ReaderActivity.class);
        i.putExtra("bookId", bookId);
        startActivity(i);
    }

    // ---------- 整本下载 ----------
    /** 「下载整本」：未入架先入架（下载按书架记录落盘），再走统一下载入口。 */
    private void onDownloadClicked() {
        if (shelfBookId <= 0) {
            pendingDownload = true;
            addToShelf(false);
            return;
        }
        // v1.5.1：取书记录挪 IO 线程（原在点击主线程同步读库），回主线程再弹下载窗
        final long id = shelfBookId;
        App.io().execute(() -> {
            final Book shelf = bookDao.get(id);
            App.onMain(() -> {
                if (isFinishing()) return;
                if (shelf == null) {
                    Widgets.toast(this, "书籍不存在");
                    return;
                }
                DownloadUi.show(this, shelf, this::refreshDownloadStatus, null);
            });
        });
    }

    /** 刷新头部「下载：…」状态行（无下载记录时隐藏）。 */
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
                if (m.status == DownloadedStore.STATUS_COMPLETE) {
                    dlStatus.setText("下载：已全部下载（共 " + m.total + " 章）");
                } else if (m.status == DownloadedStore.STATUS_DOWNLOADING) {
                    dlStatus.setText("下载：下载中 " + m.done + " / " + m.total + " 章");
                } else {
                    dlStatus.setText("下载：已下载 " + m.done + " / " + m.total + " 章");
                }
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从阅读器删/下完回来时同步状态行
        refreshDownloadStatus();
    }
}
