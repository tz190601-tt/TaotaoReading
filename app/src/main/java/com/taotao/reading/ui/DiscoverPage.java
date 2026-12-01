package com.taotao.reading.ui;

import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.taotao.reading.data.SourceDao;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.SearchBook;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** 发现页：多书源并发搜索（结果实时回填）+ 书源发现分类浏览（ruleExplore 分页加载）。 */
public class DiscoverPage extends PageView {

    private final SourceDao sourceDao;
    private EditText searchInput;
    private TextView statusText;
    private ProgressBar progress;
    private ListView resultList;
    private LinearLayout exploreBox;
    private ScrollView exploreScroll;
    private TextView backToBrowseBtn;
    private LinearLayout header;

    // explore 入口缓存指纹（静态，跨页面实例复用）：指纹未变且 exploreBox 已有内容时跳过重算。
    // 0 表示尚无缓存（真实指纹经混合后几乎不可能为 0，见 computeExploreFingerprint）。
    private static volatile long sCachedExploreFingerprint;
    /** 每次 refreshExplore 自增；后台结果回主线程填充前比对，过期结果直接丢弃。 */
    private int exploreRefreshSeq;
    private final List<SearchBook> results = new ArrayList<>();
    private ResultAdapter adapter;
    private int searchToken;

    // 发现分类浏览状态（与搜索共用结果列表与详情跳转；searchToken 同时作废两类在途回调，
    // exploreLoading 只由主线程在发起/匹配回调里复位，过期回调不碰它，防竞态卡死）
    private boolean exploreMode;
    private BookSource exploreSource;
    private SourceEngine.ExploreKind exploreKind;
    private int explorePage;
    private boolean exploreLoading;
    private boolean exploreEnded;

    public DiscoverPage(Context context) {
        super(context);
        sourceDao = new SourceDao(context);
        buildUi(context);
    }

    private void buildUi(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);

        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(padH, Dimen.dp(ctx, 10), padH, Dimen.dp(ctx, 4));
        header.addView(Widgets.pageTitle(ctx, "发现"));
        header.addView(Widgets.text(ctx, "从你导入的书源里搜书", Design.TEXT_SUB, Design.textSecondary, false));
        root.addView(header);

        // 搜索栏（圆角卡片式）
        LinearLayout searchBar = new LinearLayout(ctx);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackground(Widgets.pressBg(ctx, Design.surface, Design.RADIUS_CARD));
        searchBar.setPadding(Dimen.dp(ctx, 14), Dimen.dp(ctx, 4), Dimen.dp(ctx, 6), Dimen.dp(ctx, 4));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sbLp.setMargins(padH, Dimen.dp(ctx, 10), padH, Dimen.dp(ctx, 4));
        searchInput = new EditText(ctx);
        searchInput.setHint("输入书名或作者");
        searchInput.setTextSize(Design.TEXT_BODY);
        searchInput.setTextColor(Design.textPrimary);
        searchInput.setHintTextColor(Design.textTertiary);
        searchInput.setBackground(null);
        searchInput.setSingleLine(true);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setOnEditorActionListener((v, actionId, e) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch();
                return true;
            }
            return false;
        });
        searchBar.addView(searchInput, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView searchBtn = Widgets.primaryButton(ctx, "搜索");
        searchBtn.setOnClickListener(v -> doSearch());
        searchBar.addView(searchBtn);
        root.addView(searchBar, sbLp);

        // 状态行
        LinearLayout statusRow = new LinearLayout(ctx);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setPadding(padH, Dimen.dp(ctx, 6), padH, 0);
        progress = new ProgressBar(ctx, null, android.R.attr.progressBarStyleSmall);
        progress.setVisibility(GONE);
        statusRow.addView(progress, new LinearLayout.LayoutParams(
                Dimen.dp(ctx, 18), Dimen.dp(ctx, 18)));
        statusText = Widgets.text(ctx, "", Design.TEXT_SUB, Design.textSecondary, false);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        stLp.leftMargin = Dimen.dp(ctx, 8);
        statusRow.addView(statusText, stLp);
        // 返回浏览态入口：仅结果态可见，点击切回分类入口（不清空已有结果）
        backToBrowseBtn = Widgets.text(ctx, "← 分类", Design.TEXT_SUB, Design.accent, true);
        backToBrowseBtn.setGravity(Gravity.CENTER_VERTICAL);
        backToBrowseBtn.setBackground(Widgets.pressBg(ctx, Design.surfaceAlt, Design.RADIUS_BUTTON));
        backToBrowseBtn.setPadding(Dimen.dp(ctx, 12), Dimen.dp(ctx, 6), Dimen.dp(ctx, 12), Dimen.dp(ctx, 6));
        backToBrowseBtn.setClickable(true);
        backToBrowseBtn.setVisibility(GONE);
        backToBrowseBtn.setOnClickListener(v -> showBrowseMode());
        LinearLayout.LayoutParams bbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bbLp.leftMargin = Dimen.dp(ctx, 8);
        statusRow.addView(backToBrowseBtn, bbLp);
        root.addView(statusRow);

        // 内容切换区：占满 statusRow 以下的剩余空间，浏览态与结果态二选一显示。
        // 旧布局把 wrap_content 的 exploreBox 与 weight=1 的 resultList 直接并列在纵向
        // LinearLayout 里，入口多时 exploreBox 先量到巨大高度、把 resultList 压到 0 高，
        // 且超出部分无滚动容器。现在两态都放进 weight=1 的 FrameLayout，各自占满。
        FrameLayout contentArea = new FrameLayout(ctx);
        root.addView(contentArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 浏览态：ScrollView 包 exploreBox，入口再多也可上下滚动
        exploreBox = new LinearLayout(ctx);
        exploreBox.setOrientation(LinearLayout.VERTICAL);
        exploreBox.setPadding(padH, Dimen.dp(ctx, 10), padH, 0);
        exploreScroll = new ScrollView(ctx);
        exploreScroll.setClipToPadding(false);
        exploreScroll.addView(exploreBox, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        contentArea.addView(exploreScroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        resultList = new ListView(ctx);
        resultList.setDivider(new android.graphics.drawable.ColorDrawable(
                android.graphics.Color.TRANSPARENT));
        resultList.setDividerHeight(Dimen.dp(ctx, 10));
        resultList.setPadding(padH, Dimen.dp(ctx, 6), padH, Dimen.dp(ctx, Design.SPACE_SECTION));
        resultList.setClipToPadding(false);
        adapter = new ResultAdapter(ctx);
        resultList.setAdapter(adapter);
        resultList.setOnItemClickListener((p, v, pos, id) -> openDetail(results.get(pos)));
        resultList.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(android.widget.AbsListView view, int state) {
            }

            @Override
            public void onScroll(android.widget.AbsListView view, int firstVisible,
                                 int visibleCount, int totalCount) {
                if (exploreMode && !exploreLoading && !exploreEnded
                        && totalCount > 0 && firstVisible + visibleCount >= totalCount - 2) {
                    loadExplorePage(explorePage + 1);
                }
            }
        });
        resultList.setVisibility(GONE); // 初始为浏览态，结果态时才显示
        contentArea.addView(resultList, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    /** 结果态：显示结果列表、隐藏分类入口滚动区，并露出状态行右端的「← 分类」。 */
    private void showResultMode() {
        if (exploreScroll != null) exploreScroll.setVisibility(GONE);
        if (resultList != null) resultList.setVisibility(VISIBLE);
        if (backToBrowseBtn != null) backToBrowseBtn.setVisibility(VISIBLE);
    }

    /** 浏览态：恢复分类入口滚动区、隐藏结果列表与「← 分类」（已有搜索/浏览结果保留不清空）。 */
    private void showBrowseMode() {
        if (resultList != null) resultList.setVisibility(GONE);
        if (exploreScroll != null) exploreScroll.setVisibility(VISIBLE);
        if (backToBrowseBtn != null) backToBrowseBtn.setVisibility(GONE);
    }

    @Override
    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        super.onInsetsChanged(topInsetPx, bottomSpacePx);
        if (header != null) {
            header.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    topInsetPx + Dimen.dp(getContext(), 10),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), 4));
        }
        if (resultList != null) {
            resultList.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), 6),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), bottomSpacePx);
        }
        if (exploreScroll != null) {
            // 与 resultList 同理：底部 padding 留出玻璃底栏空间（clipToPadding=false，
            // 内容可滚入该区域但静止时最后一行不被底栏遮挡）
            exploreScroll.setPadding(0, 0, 0, bottomSpacePx);
        }
    }

    @Override
    public void onShown() {
        refreshExplore();
    }

    /**
     * 书源集合指纹（廉价计算，不解析 JSON）：行数 + 启用数 + 所有 rawJson 长度和
     * + 首/尾行 url 的 hashCode，经 31 进制混合成一个 long。任一书源的增删、启停、
     * 内容长度变化或首尾顺序变化都会改变指纹；长度与首尾都不变的中间行内容替换是
     * 已知的理论盲区（概率极低，且下次导入/启停任一书源即自愈），以此换取 onShown
     * 只做一次 listAll + O(n) 长度求和、不再逐份 parse 的轻量检查。
     */
    private static long computeExploreFingerprint(List<SourceDao.SourceRow> rows) {
        long fp = 0x2545F4914F6CDD1DL; // 非零种子，保证空集合指纹也不为 0（0 是「无缓存」哨兵）
        int enabled = 0;
        long rawLenSum = 0;
        for (SourceDao.SourceRow row : rows) {
            if (row.enabled) enabled++;
            if (row.rawJson != null) rawLenSum += row.rawJson.length();
        }
        fp = fp * 31 + rows.size();
        fp = fp * 31 + enabled;
        fp = fp * 31 + rawLenSum;
        fp = fp * 31 + (rows.isEmpty() || rows.get(0).url == null ? 0 : rows.get(0).url.hashCode());
        fp = fp * 31 + (rows.isEmpty() || rows.get(rows.size() - 1).url == null
                ? 0 : rows.get(rows.size() - 1).url.hashCode());
        return fp == 0 ? 1 : fp;
    }

    /**
     * explore 入口刷新：onShown 只触发本方法，真正的 listAll + 逐份 parse 全部移到
     * App.io() 后台线程（1735 个书源时主线程同步 parse 是进页卡顿的根源）。
     * 指纹未变且 exploreBox 已有内容时直接跳过；后台算完回主线程填充，填充前校验
     * 刷新序号与指纹仍是最新，防止用户刚导入新源时旧结果覆盖新状态。
     */
    private void refreshExplore() {
        final int seq = ++exploreRefreshSeq;
        final boolean hasContent = exploreBox.getChildCount() > 0;
        App.io().execute(() -> {
            List<SourceDao.SourceRow> rows = sourceDao.listAll();
            final long fingerprint = computeExploreFingerprint(rows);
            if (hasContent && fingerprint == sCachedExploreFingerprint) {
                return; // 书源集合没变，入口列表已是最新，跳过 1735 份 JSON 的重解析
            }
            List<BookSource> withExplore = new ArrayList<>();
            for (SourceDao.SourceRow row : rows) {
                if (!row.enabled) continue;
                try {
                    BookSource s = BookSource.parse(row.rawJson);
                    if (s.exploreUrl != null && !s.exploreUrl.trim().isEmpty()) withExplore.add(s);
                } catch (Exception ignored) {
                }
            }
            // 填充前再校验指纹仍是最新：解析期间若书源集合又变了（如刚导入新源），丢弃本次结果
            long latest = computeExploreFingerprint(sourceDao.listAll());
            if (latest != fingerprint) return;
            final List<BookSource> result = withExplore;
            App.onMain(() -> {
                if (seq != exploreRefreshSeq) return; // 已有更新的刷新在途/完成，旧结果不覆盖
                sCachedExploreFingerprint = fingerprint;
                populateExplore(result);
            });
        });
    }

    /** 把已解析好的带 exploreUrl 的书源填进 exploreBox（只在主线程调用）。 */
    private void populateExplore(List<BookSource> withExplore) {
        Context ctx = getContext();
        exploreBox.removeAllViews();
        if (withExplore.isEmpty()) return;
        exploreBox.addView(Widgets.sectionTitle(ctx, "分类入口"));
        for (BookSource s : withExplore) {
            LinearLayout row = Widgets.settingRow(ctx, s.bookSourceName, "来自书源的分类浏览");
            Widgets.rowValue(ctx, row, "");
            row.setOnClickListener(v -> onExploreSourceClicked(s));
            exploreBox.addView(row);
            exploreBox.addView(Widgets.divider(ctx));
        }
    }

    /** 点击带 explore 的书源：后台解析其分类（可能含 JS 求值），单个直接进入，多个弹窗选择。 */
    private void onExploreSourceClicked(BookSource source) {
        Context ctx = getContext();
        statusText.setText("正在读取「" + source.bookSourceName + "」的分类…");
        App.io().execute(() -> {
            List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(source);
            App.onMain(() -> {
                if (kinds.isEmpty()) {
                    statusText.setText("");
                    Widgets.toast(ctx, "该书源没有可用的发现分类");
                    return;
                }
                if (kinds.size() == 1) {
                    openExplore(source, kinds.get(0));
                    return;
                }
                List<String> titles = new ArrayList<>();
                for (SourceEngine.ExploreKind k : kinds) titles.add(k.title);
                GlassDialog.menu(ctx, source.bookSourceName + " · 分类",
                        titles.toArray(new String[0]),
                        which -> openExplore(source, kinds.get(which)));
            });
        });
    }

    /** 进入分类浏览：重置结果列表并加载第一页。 */
    private void openExplore(BookSource source, SourceEngine.ExploreKind kind) {
        showResultMode();
        exploreMode = true;
        exploreSource = source;
        exploreKind = kind;
        explorePage = 0;
        exploreEnded = false;
        exploreLoading = false;
        searchToken++; // 作废在途的搜索 / 上一分类回调
        results.clear();
        adapter.notifyDataSetChanged();
        loadExplorePage(1);
    }

    /** 加载分类的某一页并追加到结果列表（复用搜索结果的渲染与详情跳转链路）。 */
    private void loadExplorePage(final int page) {
        if (exploreLoading || exploreSource == null || exploreKind == null) return;
        exploreLoading = true;
        final int token = searchToken;
        final BookSource src = exploreSource;
        final SourceEngine.ExploreKind kind = exploreKind;
        progress.setVisibility(VISIBLE);
        statusText.setText("正在加载「" + kind.title + "」第 " + page + " 页…");
        App.io().execute(() -> {
            List<SearchBook> found = null;
            String error = null;
            try {
                found = SourceEngine.explore(src, kind, page);
            } catch (Exception e) {
                error = e.getMessage();
            }
            final List<SearchBook> f = found;
            final String err = error;
            App.onMain(() -> {
                if (token != searchToken) return; // 已切走（新搜索 / 新分类），不碰状态位
                exploreLoading = false;
                progress.setVisibility(GONE);
                if (err != null) {
                    statusText.setText("加载失败：" + err);
                    return;
                }
                if (f == null || f.isEmpty()) {
                    exploreEnded = true;
                    statusText.setText(results.isEmpty()
                            ? "「" + kind.title + "」暂无数据"
                            : "已加载全部 " + results.size() + " 本");
                    return;
                }
                results.addAll(f);
                adapter.notifyDataSetChanged();
                explorePage = page;
                statusText.setText(src.bookSourceName + " · " + kind.title
                        + " — 已加载 " + results.size() + " 本，滑动到底加载更多");
            });
        });
    }

    // ---------- 搜索 ----------

    private void doSearch() {
        Context ctx = getContext();
        String keyword = searchInput.getText() == null ? "" : searchInput.getText().toString().trim();
        if (keyword.isEmpty()) {
            Widgets.toast(ctx, "先输入书名或作者");
            return;
        }
        InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);

        List<BookSource> sources = new ArrayList<>();
        for (SourceDao.SourceRow row : sourceDao.listAll()) {
            if (!row.enabled) continue;
            try {
                sources.add(BookSource.parse(row.rawJson));
            } catch (Exception ignored) {
            }
        }
        if (sources.isEmpty()) {
            statusText.setText("还没有启用的书源，先去「书源」页导入");
            Widgets.toast(ctx, "还没有启用的书源");
            return;
        }

        showResultMode(); // 进入结果态：结果列表占满内容区（状态文案语义不变）
        exploreMode = false; // 搜索与分类浏览互斥，进入搜索即退出浏览态
        exploreLoading = false;
        final int token = ++searchToken;
        results.clear();
        adapter.notifyDataSetChanged();
        progress.setVisibility(VISIBLE);
        statusText.setText("正在从 " + sources.size() + " 个书源搜索…");
        AtomicInteger done = new AtomicInteger(0);
        AtomicInteger failed = new AtomicInteger(0);
        for (BookSource src : sources) {
            App.io().execute(() -> {
                List<SearchBook> found = null;
                try {
                    found = SourceEngine.search(src, keyword);
                } catch (Exception e) {
                    failed.incrementAndGet();
                }
                List<SearchBook> finalFound = found;
                App.onMain(() -> {
                    if (token != searchToken) return; // 已有新搜索
                    int finished = done.incrementAndGet();
                    if (finalFound != null && !finalFound.isEmpty()) {
                        results.addAll(finalFound);
                        adapter.notifyDataSetChanged();
                    }
                    if (finished >= sources.size()) {
                        progress.setVisibility(GONE);
                        if (results.isEmpty()) {
                            statusText.setText(failed.get() >= sources.size()
                                    ? "所有书源都搜索失败，检查网络或书源可用性"
                                    : "没有搜到相关书籍，换个关键词试试");
                        } else {
                            statusText.setText("共找到 " + results.size() + " 本"
                                    + (failed.get() > 0 ? "（" + failed.get() + " 个书源失败）" : ""));
                        }
                    } else {
                        statusText.setText("已找到 " + results.size() + " 本，继续搜索中…");
                    }
                });
            });
        }
    }

    private void openDetail(SearchBook b) {
        Intent i = new Intent(getContext(), BookDetailActivity.class);
        i.putExtra("sourceUrl", b.sourceUrl);
        i.putExtra("bookUrl", b.bookUrl);
        i.putExtra("name", b.name);
        i.putExtra("author", b.author);
        i.putExtra("coverUrl", b.coverUrl);
        i.putExtra("intro", b.intro);
        i.putExtra("lastChapter", b.lastChapter);
        getContext().startActivity(i);
    }

    // ---------- 结果列表 ----------

    private class ResultAdapter extends BaseAdapter {
        private final Context ctx;

        ResultAdapter(Context ctx) { this.ctx = ctx; }

        @Override public int getCount() { return results.size(); }
        @Override public Object getItem(int position) { return results.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView name, meta, last;
            if (convertView == null) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Widgets.pressBg(ctx, Design.surface, Design.RADIUS_CARD));
                int p = Dimen.dp(ctx, Design.SPACE_ITEM);
                row.setPadding(p, p, p, p);
                AbsListViewMargin.wrap(row);

                CoverView cover = new CoverView(ctx);
                cover.setTag("cover");
                row.addView(cover, new LinearLayout.LayoutParams(Dimen.dp(ctx, 45), Dimen.dp(ctx, 60)));

                LinearLayout texts = new LinearLayout(ctx);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), 0, 0, 0);
                name = Widgets.text(ctx, "", Design.TEXT_BODY, Design.textPrimary, true);
                name.setMaxLines(1);
                name.setEllipsize(TextUtils.TruncateAt.END);
                name.setTag("name");
                meta = Widgets.text(ctx, "", Design.TEXT_SUB, Design.textSecondary, false);
                meta.setMaxLines(1);
                meta.setEllipsize(TextUtils.TruncateAt.END);
                meta.setTag("meta");
                last = Widgets.text(ctx, "", Design.TEXT_CAPTION, Design.textTertiary, false);
                last.setMaxLines(1);
                last.setEllipsize(TextUtils.TruncateAt.END);
                last.setTag("last");
                texts.addView(name);
                LinearLayout.LayoutParams mlp2 = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                mlp2.topMargin = Dimen.dp(ctx, 2);
                texts.addView(meta, mlp2);
                LinearLayout.LayoutParams llp2 = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                llp2.topMargin = Dimen.dp(ctx, 2);
                texts.addView(last, llp2);
                row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                row = (LinearLayout) convertView;
                name = (TextView) row.findViewWithTag("name");
                meta = (TextView) row.findViewWithTag("meta");
                last = (TextView) row.findViewWithTag("last");
            }
            SearchBook b = results.get(position);
            CoverView cover = (CoverView) row.findViewWithTag("cover");
            com.taotao.reading.data.Book tmp = new com.taotao.reading.data.Book();
            tmp.name = b.name;
            tmp.author = b.author;
            tmp.coverUrl = b.coverUrl;
            cover.setBook(tmp);
            name.setText(b.name == null ? "" : b.name);
            StringBuilder m = new StringBuilder();
            if (b.author != null && !b.author.isEmpty()) m.append(b.author);
            if (b.sourceName != null && !b.sourceName.isEmpty()) {
                if (m.length() > 0) m.append(" · ");
                m.append(b.sourceName);
            }
            meta.setText(m.toString());
            last.setText(b.lastChapter == null || b.lastChapter.isEmpty() ? "" : "最新章节：" + b.lastChapter);
            return row;
        }
    }

    /** 给列表行加上下间距（ListView 行间留白）。 */
    private static class AbsListViewMargin {
        static void wrap(LinearLayout row) {
            row.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }
}
