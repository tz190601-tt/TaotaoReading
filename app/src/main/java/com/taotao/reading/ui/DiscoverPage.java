package com.taotao.reading.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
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
import com.taotao.reading.data.SourceStatsStore;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.ExploreAggregate;
import com.taotao.reading.source.ExploreCategories;
import com.taotao.reading.source.LoginUrlResolver;
import com.taotao.reading.source.SearchBook;
import com.taotao.reading.source.SearchRanker;
import com.taotao.reading.source.SearchRelevance;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.source.SourceHealth;
import com.taotao.reading.source.SourceStats;
import com.taotao.reading.util.App;
import com.taotao.reading.util.SourceCookies;
import com.taotao.reading.util.Dimen;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 发现页：多书源并发搜索（结果实时回填）+ 书源发现分类浏览（ruleExplore 分页加载）。
 *
 * 状态行（statusText）状态机 ——「事件 → 文案」表（改文案时同步更新本表）：
 * 模式：BROWSE（空闲/统一分类+按源入口）/ LOADING_KINDS（读某书源的分类中）/ EXPLORE（单源分类浏览中）/
 * AGGREGATE（统一分类多源聚合浏览中，v2.3.17）/ SEARCH（搜索中及完成）。
 * 任何模式切换都自增 searchToken 作废在途异步回调；回调写文案前必须校验 token 与 mode，
 * 晚到的旧回调直接丢弃，不得把已退出模式的文案写回来。
 * ┌ 事件                                   → 文案
 * ├ 初始 / 点「← 分类」回浏览态             → ""（同时隐藏进度圈、复位 exploreLoading）
 * ├ 点击书源读分类                         → 正在读取「源名」的分类…
 * ├ 读分类返回：无可用分类                 → ""（回 BROWSE）+ toast 提示
 * ├ 读分类返回：多个分类，弹窗打开         → ""（读取已完成，等用户选；取消弹窗回 BROWSE 仍为 ""）
 * ├ 读分类返回：单个分类 / 弹窗选中分类    → 进入 EXPLORE，随即被「加载第 1 页」文案覆盖
 * ├ 分类加载第 N 页                        → 正在加载「分类名」第 N 页…
 * ├ 分类某页成功                           → 源名 · 分类名 — 已加载 X 本，滑动到底加载更多（X 为去重后数）
 * ├ 分类某页为空                           → 首页：「分类名」暂无数据；后续页：已加载全部 X 本
 * ├ 分类某页失败                           → 加载失败：<错误信息>
 * ├ 发起搜索                               → 正在从 N 个书源搜索…（v1.9.0：有体检失效源被跳过时后缀「（已跳过 M 个失效源）」；全部启用源被跳过 → 提示先去书源页重新体检）
 * ├ 搜索部分书源返回                       → 已找到 X 本，继续搜索中…（X 为去重后数）
 * ├ 搜索全部完成且有结果                   → 共找到 X 本（F 个书源失败）
 * ├ 搜索全部完成且无结果                   → 全部失败：所有书源都搜索失败，检查网络或书源可用性；
 * │                                          否则：没有搜到相关书籍，换个关键词试试
 * ├ 搜索超过总预算（45 秒）强制收尾        → 共找到 X 本（N 个书源超时未响应）；无结果时同上但带超时说明
 * ├ 点统一分类                             → 正在聚合「分类名」· N 个源…
 * ├ 聚合某源返回                           → 分类名 · 已聚合 X/Y 源 · Z 本
 * ├ 聚合一轮完成                           → 分类名 · M 个源 · Z 本，下滑加载更多（失败源数后缀；全部源退出轮换则「已加载全部」）
 * ├ 聚合一轮超时（20 秒看门狗）            → 同上，未返回源按失败退出轮换
 * └ 搜索时无启用书源                       → 还没有启用的书源，先去「书源」页导入（不切模式）
 */
public class DiscoverPage extends PageView {

    /** 页面模式：状态文案与异步回调校验的依据（与 exploreMode 互补，后者只表示 EXPLORE）。 */
    private enum Mode { BROWSE, LOADING_KINDS, EXPLORE, AGGREGATE, SEARCH }

    private Mode mode = Mode.BROWSE;

    private final SourceDao sourceDao;
    private EditText searchInput;
    private TextView statusText;
    private ProgressBar progress;
    private ListView resultList;
    private LinearLayout exploreBox;
    private ScrollView exploreScroll;
    private TextView backToBrowseBtn;
    private LinearLayout header;

    // 分类聚合缓存（静态，跨页面实例复用，v2.3.17）：书源集合指纹未变时
    // 直接复用预解析好的统一分类与按源列表，不重跑几十个源的分类 JS。
    // 0 表示尚无缓存（真实指纹经混合后几乎不可能为 0，见 computeExploreFingerprint）。
    private static volatile long sCachedExploreFingerprint;
    private static volatile List<ExploreCategories.Category> sCachedCategories;
    private static volatile List<BookSource> sCachedExploreSources;
    /** 两阶段预解析是否都完成（含网络 JS 的源串行解析完才算完成）。 */
    private static volatile boolean sCachedCategoriesComplete;
    /** 正在预解析的指纹，防同一集合被多个页面实例重复解析。 */
    private static volatile long sParsingFingerprint;
    /** 「按源浏览」折叠状态（实例级，预解析分阶段刷新时保持）。 */
    private boolean bySourceExpanded;
    /** 分类分区展开状态（v2.3.18，实例级，预解析分阶段刷新时保持）。 */
    private boolean novelExpanded;
    private boolean comicExpanded;
    private boolean sortExpanded;
    /** 每次 refreshExplore 自增；后台结果回主线程填充前比对，过期结果直接丢弃。 */
    private int exploreRefreshSeq;
    private final List<SearchBook> results = new ArrayList<>();
    /**
     * 列表实际渲染行（v2.2.3）：元素为 SearchBook 或 GroupHeader。搜索
     * 模式下按 SearchRelevance 分组（书本组在前、漫画组紧随）并插入
     * 分组标题行；其余模式与 results 一一对应。results 仍是唯一事实
     * 源（计数/汇总/去重都以它为准），本表只在每次 notify 前由
     * rebuildDisplayRows() 从 results 重建，两者计数口径天然一致。
     */
    private final List<Object> displayRows = new ArrayList<>();
    /** 搜索结果分段筛选（v2.2.3）：0=全部 1=只看书本 2=只看漫画。 */
    private int groupFilter = 0;
    private LinearLayout groupFilterRow;
    private TextView groupAllChip;
    private TextView groupTextChip;
    private TextView groupComicChip;

    /** 分组标题行数据（书本/漫画 + 本组计数）。 */
    private static final class GroupHeader {
        final boolean comic;
        final int count;

        GroupHeader(boolean comic, int count) {
            this.comic = comic;
            this.count = count;
        }
    }
    /** 已收录结果的去重 key 集合，与 results 同步增清（搜索汇聚与分类分页共用）。 */
    private final Set<String> resultKeys = new HashSet<>();
    private ResultAdapter adapter;
    /** 当前搜索关键词（搜索收尾时按相关性重排用；分类浏览不设值）。 */
    private String searchKeyword = "";
    /** 搜索/浏览代次：主线程递增，搜索池后台任务也会读它做「过期免跑」判断，故 volatile。 */
    private volatile int searchToken;
    /** 本轮搜索的登录层级查询（v1.1.3）：按 sourceUrl 给出免登录/需登录层级，
     *  流式排序与收尾排序共用；新一轮搜索时重建。 */
    private volatile SearchRanker.LoginTierLookup searchTierLookup;
    /** v2.3.16：本轮搜索的真机四环统计快照（备源阶段后台加载），供健康折叠。 */
    private volatile Map<String, SourceStats.Record> searchStats;

    /** 搜索总预算（毫秒）：到点以已汇聚结果强制收尾，未返回的源记「超时未响应」。 */
    private static final long SEARCH_TOTAL_TIMEOUT_MS = 25_000L;

    // 发现分类浏览状态（与搜索共用结果列表与详情跳转；searchToken 同时作废两类在途回调，
    // exploreLoading 只由主线程在发起/匹配回调里复位，过期回调不碰它，防竞态卡死）
    private boolean exploreMode;
    private BookSource exploreSource;
    private SourceEngine.ExploreKind exploreKind;
    private int explorePage;
    private boolean exploreLoading;
    private boolean exploreEnded;

    // 统一分类聚合状态（v2.3.17）：与单源浏览互斥，共用结果列表与
    // searchToken 竞态纪律；aggRound 区分同一分类的 successive 加载轮次，
    // 看门狗关闭一轮后晚到回调凭 round 不符被丢弃。
    private ExploreCategories.Category aggCategory;
    private ExploreAggregate.Pager aggPager;
    private boolean aggLoading;
    private boolean aggEnded;
    private int aggRound;
    private boolean aggRoundClosed;
    private int aggRoundDone;
    private int aggRoundTotal;
    private List<Integer> aggRoundIndices;
    private boolean[] aggRoundDoneFlags;
    /** 聚合去重索引（同名同作者 → results 下标），与 results 同步清。 */
    private final Map<String, Integer> aggIndex = ExploreAggregate.newIndex();
    /** 本轮聚合的真机健康统计快照（打开分类时后台加载）。 */
    private volatile Map<String, SourceStats.Record> aggStats;
    /** 聚合抓取并发上限：分类可覆盖 20+ 源，限流防请求风暴与池饥饿。 */
    private static final int AGG_CONCURRENCY = 6;
    /** 聚合一轮总预算：到点未返回的源按失败退出轮换（慢源不拖死整轮）。 */
    private static final long AGG_ROUND_TIMEOUT_MS = 20_000L;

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
        header.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH, Dimen.dp(ctx, Design.HEADER_BOTTOM));
        header.addView(Widgets.pageTitle(ctx, "发现"));
        root.addView(header);

        // 搜索栏（圆角卡片式）
        LinearLayout searchBar = new LinearLayout(ctx);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackground(Widgets.cardBg(ctx, Design.surface));
        searchBar.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, Design.SPACE_XS), Dimen.dp(ctx, Design.HEADER_BOTTOM), Dimen.dp(ctx, Design.SPACE_XS));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sbLp.setMargins(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH, Dimen.dp(ctx, Design.SPACE_XS));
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

        // 状态区（v1.0.2 改上下两行）：第一行 = 进度圈 + 状态文案（整行宽，
        // 长文案自由换行）；第二行右对齐放「← 分类」chip。
        // 旧布局把文案与 chip 挤在同一横向行：长错误文案多行换行后与垂直居中
        // 的 chip 视觉重叠（真机实测整段 SSL 报错糊在 chip 上）。拆行后两者
        // 各占其位，永不重叠。
        LinearLayout statusRow = new LinearLayout(ctx);
        statusRow.setOrientation(LinearLayout.VERTICAL);
        statusRow.setPadding(padH, Dimen.dp(ctx, Design.HEADER_BOTTOM), padH, 0);
        LinearLayout statusLine = new LinearLayout(ctx);
        statusLine.setOrientation(LinearLayout.HORIZONTAL);
        statusLine.setGravity(Gravity.CENTER_VERTICAL);
        progress = new ProgressBar(ctx, null, android.R.attr.progressBarStyleSmall);
        progress.setVisibility(GONE);
        statusLine.addView(progress, new LinearLayout.LayoutParams(
                Dimen.dp(ctx, 18), Dimen.dp(ctx, 18)));
        statusText = Widgets.text(ctx, "", Design.TEXT_META, Design.textSecondary, false); // v2.0.1：状态行迁 TEXT_META
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        stLp.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
        statusLine.addView(statusText, stLp);
        statusRow.addView(statusLine, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        // 返回浏览态入口：仅结果态可见，点击切回分类入口（不清空已有结果）
        backToBrowseBtn = Widgets.text(ctx, "← 分类", Design.TEXT_SUB, Design.accent, true);
        backToBrowseBtn.setGravity(Gravity.CENTER);
        backToBrowseBtn.setBackground(Widgets.pressBg(ctx, Design.surfaceAlt, Design.RADIUS_PILL));
        backToBrowseBtn.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, Design.HEADER_BOTTOM), Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, Design.HEADER_BOTTOM));
        backToBrowseBtn.setClickable(true);
        backToBrowseBtn.setVisibility(GONE);
        backToBrowseBtn.setOnClickListener(v -> showBrowseMode());
        LinearLayout.LayoutParams bbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bbLp.gravity = Gravity.END;
        bbLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
        statusRow.addView(backToBrowseBtn, bbLp);
        root.addView(statusRow);

        // 搜索分组分段筛选（v2.2.3）：全部 / 书本 N / 漫画 N，仅搜索模式
        // 且两类结果都有时显示（refreshGroupFilterRow 控制）。默认「全
        // 部」视图里漫画组紧跟书本组、带分组标题，不再被埋在几百条文字
        // 结果后面；点「漫画 N」可一步只看漫画。计数与分组标题、汇总行
        // 同源（都数 results），不会对不上。
        groupFilterRow = new LinearLayout(ctx);
        groupFilterRow.setOrientation(LinearLayout.HORIZONTAL);
        groupFilterRow.setPadding(padH, Dimen.dp(ctx, Design.SPACE_SM), padH, 0);
        groupFilterRow.setVisibility(GONE);
        groupAllChip = groupFilterChip(ctx, 0);
        groupTextChip = groupFilterChip(ctx, 1);
        groupComicChip = groupFilterChip(ctx, 2);
        groupFilterRow.addView(groupAllChip);
        LinearLayout.LayoutParams g2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        g2.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
        groupFilterRow.addView(groupTextChip, g2);
        LinearLayout.LayoutParams g3 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        g3.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
        groupFilterRow.addView(groupComicChip, g3);
        root.addView(groupFilterRow);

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
        exploreBox.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH, 0);
        exploreScroll = new ScrollView(ctx);
        exploreScroll.setClipToPadding(false);
        // insets 到达前的兜底底部避让（底栏 60 + 边距），onInsetsChanged 后以实测值为准
        exploreScroll.setPadding(0, 0, 0, Dimen.dp(ctx, 120));
        exploreScroll.addView(exploreBox, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        contentArea.addView(exploreScroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        resultList = new ListView(ctx);
        resultList.setDivider(new android.graphics.drawable.ColorDrawable(
                android.graphics.Color.TRANSPARENT));
        resultList.setDividerHeight(Dimen.dp(ctx, Design.SPACE_ITEM));
        resultList.setPadding(padH, Dimen.dp(ctx, Design.HEADER_BOTTOM), padH, Dimen.dp(ctx, 120));
        resultList.setClipToPadding(false);
        adapter = new ResultAdapter(ctx);
        resultList.setAdapter(adapter);
        resultList.setOnItemClickListener((p, v, pos, id) -> {
            // v2.2.3：列表渲染的是 displayRows（可能含分组标题行），
            // 点击按行类型分发，标题行 isEnabled=false 本就不会触发
            if (pos < 0 || pos >= displayRows.size()) return;
            Object item = displayRows.get(pos);
            if (item instanceof SearchBook) openDetail((SearchBook) item);
        });
        resultList.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(android.widget.AbsListView view, int state) {
            }

            @Override
            public void onScroll(android.widget.AbsListView view, int firstVisible,
                                 int visibleCount, int totalCount) {
                if (totalCount <= 0 || firstVisible + visibleCount < totalCount - 2) {
                    return;
                }
                if (exploreMode && !exploreLoading && !exploreEnded) {
                    loadExplorePage(explorePage + 1);
                } else if (mode == Mode.AGGREGATE && !aggLoading && !aggEnded) {
                    loadAggregatePage();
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

    /**
     * 浏览态：恢复分类入口滚动区、隐藏结果列表与「← 分类」（已有搜索/浏览结果保留不清空）。
     * 这是「退出分类浏览/搜索」的统一出口：切回 BROWSE 模式、自增 searchToken 作废一切
     * 在途回调（搜索 / 分类分页 / 读分类），并清空状态文案与进度圈——否则退出后状态行
     * 会残留「正在读取『X』的分类…」「…已加载 N 本」等已退出模式的文案，晚到的回调
     * 还会把它们再写回来。
     */
    private void showBrowseMode() {
        mode = Mode.BROWSE;
        exploreMode = false;
        exploreLoading = false;
        aggLoading = false;
        aggRound++; // 作废聚合在途回调与看门狗
        searchToken++;
        if (progress != null) progress.setVisibility(GONE);
        if (statusText != null) statusText.setText("");
        if (resultList != null) resultList.setVisibility(GONE);
        if (exploreScroll != null) exploreScroll.setVisibility(VISIBLE);
        if (backToBrowseBtn != null) backToBrowseBtn.setVisibility(GONE);
        refreshGroupFilterRow();
    }

    // ---------- 搜索结果分组（v2.2.3） ----------

    /** 分段筛选 chip：样式与书源页筛选 chip 同款（选中 = accent 实底白字）。 */
    private TextView groupFilterChip(Context ctx, final int filter) {
        TextView t = Widgets.text(ctx, "", Design.TEXT_SUB, Design.textSecondary, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Dimen.dp(ctx, 14), Dimen.dp(ctx, 5), Dimen.dp(ctx, 14), Dimen.dp(ctx, 5));
        t.setClickable(true);
        t.setOnClickListener(v -> {
            if (groupFilter == filter) return;
            groupFilter = filter;
            notifyResultsChanged();
            if (resultList != null) resultList.setSelection(0);
        });
        return t;
    }

    private int countByType(boolean comic) {
        int n = 0;
        for (SearchBook b : results) {
            if (SearchRelevance.isComic(b) == comic) n++;
        }
        return n;
    }

    /**
     * 分段筛选行显隐与计数：仅「搜索模式 + 两类结果都有」时显示。计数
     * 直接数 results，与分组标题、finishSearch 汇总行同源。
     */
    private void refreshGroupFilterRow() {
        if (groupFilterRow == null) return;
        boolean show = mode == Mode.SEARCH && !results.isEmpty()
                && countByType(false) > 0 && countByType(true) > 0;
        groupFilterRow.setVisibility(show ? VISIBLE : GONE);
        if (!show) return;
        groupAllChip.setText("全部 " + results.size());
        groupTextChip.setText("书本 " + countByType(false));
        groupComicChip.setText("漫画 " + countByType(true));
        TextView[] chips = {groupAllChip, groupTextChip, groupComicChip};
        for (int i = 0; i < chips.length; i++) {
            boolean selected = groupFilter == i;
            chips[i].setBackground(Widgets.roundedBg(
                    selected ? Design.accent : Design.surfaceAlt, Design.RADIUS_PILL, getContext()));
            chips[i].setTextColor(selected ? 0xFFFFFFFF : Design.textSecondary);
        }
    }

    /**
     * 从 results 重建渲染行。非搜索模式：与 results 一一对应（分类浏览
     * 不分组、不加标题）。搜索模式：results 已由 applySearchGrouping
     * 排成「书本组（相关性序）+ 漫画组（相关性序）」；「全部」视图在两
     * 组之间插分组标题行，单组时不插（无对照组、标题是噪声）；分段筛
     * 选时只留所选组、不插标题（chip 已标明在看哪组）。
     */
    private void rebuildDisplayRows() {
        displayRows.clear();
        if (mode != Mode.SEARCH || groupFilter != 0) {
            boolean wantComic = groupFilter == 2;
            for (SearchBook b : results) {
                if (mode == Mode.SEARCH && groupFilter != 0
                        && SearchRelevance.isComic(b) != wantComic) continue;
                displayRows.add(b);
            }
        } else {
            int textCount = countByType(false);
            int comicCount = countByType(true);
            boolean grouped = textCount > 0 && comicCount > 0;
            boolean textHeaderDone = false;
            boolean comicHeaderDone = false;
            for (SearchBook b : results) {
                boolean comic = SearchRelevance.isComic(b);
                if (grouped && !comic && !textHeaderDone) {
                    displayRows.add(new GroupHeader(false, textCount));
                    textHeaderDone = true;
                }
                if (grouped && comic && !comicHeaderDone) {
                    displayRows.add(new GroupHeader(true, comicCount));
                    comicHeaderDone = true;
                }
                displayRows.add(b);
            }
        }
        refreshGroupFilterRow();
    }

    /** 统一刷新出口：先重建渲染行再通知适配器（所有结果变更都走这里）。 */
    private void notifyResultsChanged() {
        rebuildDisplayRows();
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    /**
     * 搜索结果分组重排（v2.2.3，取代 v2.1.0 的 partitionComicsLast）：
     * 按 SearchRelevance 拆书本/漫画两组、组内按相关性五级稳定排序后
     * 写回 results（书本组在前、漫画组紧随）。组内同级保持 SearchRanker
     * 已排好的登录层级/源优先级次序。
     */
    private void applySearchGrouping() {
        if (results.size() < 2) return;
        List<SearchRelevance.Group> groups = SearchRelevance.groupByType(results, searchKeyword);
        results.clear();
        for (SearchRelevance.Group g : groups) {
            results.addAll(g.items);
        }
    }

    // ---------- 结果去重 ----------

    /**
     * 去重 key：(书名 trim, 作者 trim, 来源标识 trim)。
     * SearchBook 没有 origin 字段：来源标识取 sourceUrl（书源唯一 URL），为空时回退
     * sourceName。用 \u0001 分隔防字段拼接歧义（如 书名「ab」+作者「c」 撞 书名「a」+作者「bc」）。
     */
    private static String dedupKey(SearchBook b) {
        String origin = b.sourceUrl != null && !b.sourceUrl.trim().isEmpty()
                ? b.sourceUrl : b.sourceName;
        return trim(b.name) + "\u0001" + trim(b.author) + "\u0001" + trim(origin);
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    /**
     * 把一批结果去重后追加进 results，保留先到的一条；返回实际新增条数。
     * 搜索多源汇聚、单源内重复、分类分页（加载更多）追加都走这里，防同一本书
     * 同一来源重复出现（实测 QQ 阅读《小王子》曾在结果里重复六七条）。
     */
    private int addUniqueResults(List<SearchBook> found) {
        if (found == null) return 0;
        int added = 0;
        for (SearchBook b : found) {
            if (b == null) continue;
            if (resultKeys.add(dedupKey(b))) {
                results.add(b);
                added++;
            }
        }
        return added;
    }

    /** 清空结果时同步清去重集合（新搜索 / 进入新分类时调用）。 */
    private void clearResults() {
        results.clear();
        resultKeys.clear();
        aggIndex.clear();
    }

    @Override
    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        super.onInsetsChanged(topInsetPx, bottomSpacePx);
        if (header != null) {
            header.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    topInsetPx + Dimen.dp(getContext(), Design.HEADER_TOP),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), Design.HEADER_BOTTOM));
        }
        if (resultList != null) {
            // 底部避让 = 底栏预留 + 一档呼吸距，滚到底最后一行完整露在底栏上方
            resultList.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), Design.HEADER_BOTTOM),
                    Dimen.dp(getContext(), Design.SPACE_PAGE),
                    bottomSpacePx + Dimen.dp(getContext(), Design.SPACE_ITEM));
        }
        if (exploreScroll != null) {
            // 与 resultList 同理：底部 padding 留出玻璃底栏空间再加一档区块距
            // （clipToPadding=false，内容可滚入该区域但滚到底时最后一组完整可见，
            // 不被悬浮底栏压住——v2.3.17 真机截图「其他」chip 半截压栏即此）
            exploreScroll.setPadding(0, 0, 0,
                    bottomSpacePx + Dimen.dp(getContext(), Design.SPACE_SECTION));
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
     * 浏览态刷新（v2.3.17 分类聚合）：后台预解析全部启用源的发现分类，
     * 归并成统一分类后填充浏览区；「按源浏览」列表先行渲染，不等分类。
     *
     * <p>两阶段预解析：静态分类与纯本地 JS 并发 4 线程先行（v12 包
     * 实测 43 源约 1 秒）；分类 JS 里含 java.ajax 等网络调用的源
     * （{@link ExploreCategories#kindsJsMayUseNetwork}）延迟串行解析，
     * 避免进发现页就对源站发请求风暴，解析完再刷新 chip 覆盖数。
     * 单源解析有超时与异常隔离，一个源的 JS 卡住/报错只丢它自己的
     * 分类，不拖死整页。结果按书源集合指纹静态缓存，源集合没变
     * 不重解析。</p>
     */
    private void refreshExplore() {
        final int seq = ++exploreRefreshSeq;
        App.io().execute(() -> {
            List<SourceDao.SourceRow> rows = sourceDao.listAll();
            final long fingerprint = computeExploreFingerprint(rows);
            if (fingerprint == sCachedExploreFingerprint && sCachedExploreSources != null) {
                // 缓存命中：直接填充（预解析可能还在第二阶段，完成后会再刷新）
                final List<ExploreCategories.Category> cats = sCachedCategories;
                final List<BookSource> srcs = sCachedExploreSources;
                final boolean complete = sCachedCategoriesComplete;
                App.onMain(() -> {
                    if (seq != exploreRefreshSeq) return;
                    populateBrowse(cats, srcs, !complete);
                });
                return;
            }
            if (fingerprint == sParsingFingerprint) {
                return; // 同一集合已在预解析，完成时会填充
            }
            sParsingFingerprint = fingerprint;
            try {
                List<BookSource> withExplore = new ArrayList<>();
                for (SourceDao.SourceRow row : rows) {
                    if (!row.enabled) continue;
                    try {
                        BookSource src = BookSource.parse(row.rawJson);
                        if (src.exploreUrl != null && !src.exploreUrl.trim().isEmpty()) {
                            withExplore.add(src);
                        }
                    } catch (Exception ignored) {
                    }
                }
                // 先占缓存并渲染按源入口，分类 chip 随预解析分阶段补齐
                sCachedExploreFingerprint = fingerprint;
                sCachedExploreSources = withExplore;
                sCachedCategories = null;
                sCachedCategoriesComplete = false;
                App.onMain(() -> {
                    if (seq != exploreRefreshSeq) return;
                    populateBrowse(null, withExplore, true);
                });

                List<BookSource> fast = new ArrayList<>();
                List<BookSource> netJs = new ArrayList<>();
                for (BookSource src : withExplore) {
                    if (ExploreCategories.kindsJsMayUseNetwork(src)) {
                        netJs.add(src);
                    } else {
                        fast.add(src);
                    }
                }
                Map<String, List<SourceEngine.ExploreKind>> kindsByUrl = new HashMap<>();
                ExecutorService pool = Executors.newFixedThreadPool(4);
                try {
                    List<Future<?>> futs = new ArrayList<>();
                    for (BookSource src : fast) {
                        futs.add(pool.submit((Callable<Void>) () -> {
                            List<SourceEngine.ExploreKind> kinds = parseKindsQuietly(src);
                            synchronized (kindsByUrl) {
                                kindsByUrl.put(src.bookSourceUrl, kinds);
                            }
                            return null;
                        }));
                    }
                    for (Future<?> f : futs) {
                        try {
                            f.get(20, TimeUnit.SECONDS);
                        } catch (Exception ignored) {
                            // 单源超时/异常隔离：该源本轮无分类，其余照常
                        }
                    }
                } finally {
                    pool.shutdownNow();
                }
                publishCategories(fingerprint, withExplore, kindsByUrl, netJs.isEmpty());
                // 第二阶段：含网络 JS 的源串行解析（通常只有个位数）
                for (BookSource src : netJs) {
                    if (fingerprint != sCachedExploreFingerprint) return; // 源集合已变，作废
                    kindsByUrl.put(src.bookSourceUrl, parseKindsQuietly(src));
                }
                if (!netJs.isEmpty()) {
                    publishCategories(fingerprint, withExplore, kindsByUrl, true);
                }
            } finally {
                if (sParsingFingerprint == fingerprint) {
                    sParsingFingerprint = 0;
                }
            }
        });
    }

    /** 单源分类预解析：异常一律吞成空列表（隔离，不拖死整页）。 */
    private static List<SourceEngine.ExploreKind> parseKindsQuietly(BookSource src) {
        try {
            List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(src);
            return kinds == null ? new ArrayList<>() : kinds;
        } catch (Throwable t) {
            return new ArrayList<>();
        }
    }

    /** 由已解析分类构建统一分类、写缓存并回主线程刷新浏览区。 */
    private void publishCategories(long fingerprint, List<BookSource> withExplore,
                                   Map<String, List<SourceEngine.ExploreKind>> kindsByUrl,
                                   boolean complete) {
        if (fingerprint != sCachedExploreFingerprint) return; // 源集合已变，旧结果作废
        List<ExploreCategories.SourceKinds> sks = new ArrayList<>();
        synchronized (kindsByUrl) {
            for (BookSource src : withExplore) {
                List<SourceEngine.ExploreKind> kinds = kindsByUrl.get(src.bookSourceUrl);
                sks.add(new ExploreCategories.SourceKinds(src, kinds));
            }
        }
        final List<ExploreCategories.Category> cats = ExploreCategories.build(sks);
        sCachedCategories = cats;
        sCachedCategoriesComplete = complete;
        App.onMain(() -> {
            // 只刷新浏览区内容，不碰状态文案；用户已进聚合/搜索时
            // 浏览区在后台更新，返回时即是最新覆盖数
            if (fingerprint == sCachedExploreFingerprint) {
                populateBrowse(cats, withExplore, !complete);
            }
        });
    }

    /**
     * 填充浏览区（只在主线程调用）：统一分类 chip 区（小说/漫画/榜单）
     * + 底部可折叠的「按源浏览」。categories 为 null 表示预解析未完成，
     * 先展示整理中提示与按源入口。
     */
    private void populateBrowse(List<ExploreCategories.Category> categories,
                                List<BookSource> withExplore, boolean parsing) {
        Context ctx = getContext();
        exploreBox.removeAllViews();
        if (withExplore == null || withExplore.isEmpty()) {
            exploreBox.addView(Widgets.sectionTitle(ctx, "分类"));
            TextView hint = Widgets.text(ctx, "还没有带发现分类的书源，先去「书源」页导入",
                    Design.TEXT_SUB, Design.textSecondary, false);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            hlp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
            exploreBox.addView(hint, hlp);
            return;
        }
        if (categories == null || categories.isEmpty()) {
            exploreBox.addView(Widgets.sectionTitle(ctx, "分类"));
            TextView hint = Widgets.text(ctx,
                    parsing ? "正在整理各书源的分类…" : "书源没有可用的发现分类，可从下方按源浏览",
                    Design.TEXT_SUB, Design.textSecondary, false);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            hlp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
            exploreBox.addView(hint, hlp);
        } else {
            boolean first = true;
            first = addSection(ctx, SEC_NOVEL, "小说分类",
                    filterCategories(categories, false, false), first);
            first = addSection(ctx, SEC_COMIC, "漫画分类",
                    filterCategories(categories, true, false), first);
            addSection(ctx, SEC_SORT, "榜单与更新",
                    filterCategories(categories, null, true), first);
            if (parsing) {
                TextView hint = Widgets.text(ctx, "部分书源分类整理中，覆盖数稍后更新",
                        Design.TEXT_CAPTION, Design.textTertiary, false);
                LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                hlp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
                exploreBox.addView(hint, hlp);
            }
        }
        // 按源浏览：底部次级入口，默认折叠，点标题展开源列表（行为与旧版一致）
        TextView bySourceTitle = Widgets.sectionTitle(ctx,
                "按源浏览（" + withExplore.size() + "）" + (bySourceExpanded ? " ▾" : " ▸"));
        bySourceTitle.setClickable(true);
        bySourceTitle.setBackground(Widgets.pressBg(ctx, 0x00000000, Design.RADIUS_BUTTON));
        bySourceTitle.setPadding(0, Dimen.dp(ctx, Design.SPACE_SM),
                0, Dimen.dp(ctx, Design.SPACE_SM));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Dimen.dp(ctx, Design.SPACE_SECTION);
        bySourceTitle.setLayoutParams(tlp);
        bySourceTitle.setOnClickListener(v -> {
            bySourceExpanded = !bySourceExpanded;
            populateBrowse(sCachedCategories, sCachedExploreSources,
                    !sCachedCategoriesComplete);
        });
        exploreBox.addView(bySourceTitle);
        if (bySourceExpanded) {
            for (BookSource src : withExplore) {
                LinearLayout row = Widgets.settingRow(ctx, src.bookSourceName, "");
                row.setBackground(Widgets.cardBg(ctx, Design.surface));
                Widgets.rowValue(ctx, row, src.isComic() ? "漫画" : "");
                row.setOnClickListener(v -> onExploreSourceClicked(src));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
                exploreBox.addView(row, rlp);
            }
        }
        // 底部留白，避免最后一行贴玻璃底栏
        View spacer = new View(ctx);
        exploreBox.addView(spacer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Dimen.dp(ctx, Design.SPACE_SECTION)));
    }

    // ---------- 分类分区展示（v2.3.18 展示优化，聚合逻辑不动） ----------
    // 旧版 66 个同款浅灰胶囊平铺成墙、源数与分类名同权重，真机反馈「太草率」。
    // 新版：题材区等宽网格卡片（4 列，分类名为主、源数降为弱化副行，
    // 小说/漫画以低饱和 tint 区分），默认只展示高频前 N 个、其余折叠；
    // 榜单区 2 列大卡（surface 卡面 + 类型标签 + 大标题），与题材区拉开形态。

    private static final int SEC_NOVEL = 0;
    private static final int SEC_COMIC = 1;
    private static final int SEC_SORT = 2;

    private static List<ExploreCategories.Category> filterCategories(
            List<ExploreCategories.Category> categories, Boolean comic, boolean sort) {
        List<ExploreCategories.Category> mine = new ArrayList<>();
        for (ExploreCategories.Category c : categories) {
            if (c.sort != sort) continue;
            if (comic != null && c.comic != comic) continue;
            mine.add(c);
        }
        return mine;
    }

    private boolean sectionExpanded(int sec) {
        return sec == SEC_NOVEL ? novelExpanded
                : sec == SEC_COMIC ? comicExpanded : sortExpanded;
    }

    private void setSectionExpanded(int sec, boolean expanded) {
        if (sec == SEC_NOVEL) novelExpanded = expanded;
        else if (sec == SEC_COMIC) comicExpanded = expanded;
        else sortExpanded = expanded;
    }

    private static int sectionLimit(int sec) {
        return sec == SEC_NOVEL ? DiscoverSections.NOVEL_LIMIT
                : sec == SEC_COMIC ? DiscoverSections.COMIC_LIMIT
                : DiscoverSections.SORT_LIMIT;
    }

    /** 分区强调色：小说品牌蓝、漫画低饱和红、榜单主文字色。 */
    private static int sectionAccent(int sec) {
        return sec == SEC_NOVEL ? Design.accent
                : sec == SEC_COMIC ? Design.danger : Design.textPrimary;
    }

    /**
     * 题材卡片底色 tint：小说用主题 accentSoft（品牌蓝浅底），漫画用
     * danger 低透明度（低饱和暖色），均由语义 token 派生、明暗自适应；
     * 文字仍 textPrimary，对比度与旧 surfaceAlt 胶囊同级。
     */
    private static int genreCardTint(int sec) {
        if (sec == SEC_NOVEL) return Design.accentSoft;
        return Color.argb(Design.dark ? 0x2E : 0x14,
                Color.red(Design.danger), Color.green(Design.danger),
                Color.blue(Design.danger));
    }

    /**
     * 建一个分类分区并挂到浏览区：标题行（强调色竖条 + 标题 + 右侧
     * 类数副信息）+ 网格卡片 + 展开/收起开关。返回 first 是否仍成立
     * （本区为空未渲染时下一区仍是第一区，间距不叠加）。
     */
    private boolean addSection(Context ctx, int sec, String title,
                               List<ExploreCategories.Category> mine, boolean first) {
        if (mine.isEmpty()) return first;
        LinearLayout section = new LinearLayout(ctx);
        section.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Dimen.dp(ctx, first ? Design.SPACE_ITEM : Design.SPACE_SECTION);
        section.setLayoutParams(slp);

        LinearLayout headerRow = new LinearLayout(ctx);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        View bar = new View(ctx);
        bar.setBackground(Widgets.roundedBg(sectionAccent(sec), 2, ctx));
        headerRow.addView(bar, new LinearLayout.LayoutParams(
                Dimen.dp(ctx, 3), Dimen.dp(ctx, 16)));
        TextView titleView = Widgets.sectionTitle(ctx, title);
        LinearLayout.LayoutParams tvlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        tvlp.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
        headerRow.addView(titleView, tvlp);
        headerRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        TextView meta = Widgets.text(ctx,
                mine.size() + (sec == SEC_SORT ? " 个入口" : " 类"),
                Design.TEXT_CAPTION, Design.textTertiary, false);
        headerRow.addView(meta);
        section.addView(headerRow);

        renderSectionBody(ctx, section, sec, mine, false);
        exploreBox.addView(section);
        return false;
    }

    /**
     * 渲染/重渲染分区主体（网格 + 展开开关），标题行保留不动。
     * 折叠切换时只重渲染本区并做淡入上浮，不整页重建、滚动位置不跳。
     */
    private void renderSectionBody(Context ctx, LinearLayout section, int sec,
                                   List<ExploreCategories.Category> mine, boolean animate) {
        while (section.getChildCount() > 1) section.removeViewAt(1);
        boolean expanded = sectionExpanded(sec);
        int limit = sectionLimit(sec);
        if (sec == SEC_SORT) {
            renderSortBody(ctx, section, mine, expanded);
            if (animate) animateSectionBody(ctx, section);
            return;
        }
        List<ExploreCategories.Category> visible =
                DiscoverSections.visible(mine, limit, expanded);
        int cols = 4;
        int gap = Dimen.dp(ctx, Design.SPACE_SM);
        for (int i = 0; i < visible.size(); i += cols) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = gap;
            row.setLayoutParams(rlp);
            for (int j = 0; j < cols; j++) {
                int idx = i + j;
                View cell = idx < visible.size()
                        ? genreCard(ctx, sec, visible.get(idx))
                        : new View(ctx);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        0, Dimen.dp(ctx, 62), 1f);
                if (j > 0) clp.leftMargin = gap;
                row.addView(cell, clp);
            }
            section.addView(row);
        }
        if (DiscoverSections.needsToggle(mine.size(), limit)) {
            TextView toggle = Widgets.text(ctx,
                    expanded ? "收起 ▴"
                            : "展开全部 " + mine.size() + " 类 ▾",
                    Design.TEXT_SUB, Design.accent, true);
            toggle.setGravity(Gravity.CENTER);
            toggle.setBackground(Widgets.pressBg(ctx, 0x00000000, Design.RADIUS_BUTTON));
            toggle.setPadding(Dimen.dp(ctx, Design.SPACE_PAGE),
                    Dimen.dp(ctx, 10), Dimen.dp(ctx, Design.SPACE_PAGE),
                    Dimen.dp(ctx, 10));
            toggle.setClickable(true);
            toggle.setOnClickListener(v -> {
                setSectionExpanded(sec, !sectionExpanded(sec));
                renderSectionBody(ctx, section, sec, mine, true);
            });
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            tlp.gravity = Gravity.CENTER_HORIZONTAL;
            tlp.topMargin = Dimen.dp(ctx, Design.SPACE_XS);
            section.addView(toggle, tlp);
        }
        if (animate) animateSectionBody(ctx, section);
    }

    private void animateSectionBody(Context ctx, LinearLayout section) {
        for (int i = 1; i < section.getChildCount(); i++) {
            View child = section.getChildAt(i);
            child.setAlpha(0f);
            child.setTranslationY(Dimen.dp(ctx, 8));
            child.animate().alpha(1f).translationY(0f).setDuration(180).start();
        }
    }

    /** 题材网格卡：分类名为主（粗体正文），源数降为弱化副行。 */
    private View genreCard(Context ctx, int sec, ExploreCategories.Category c) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Widgets.pressBg(ctx, genreCardTint(sec), Design.RADIUS_CARD));
        card.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, 10),
                Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, 10));
        card.setClickable(true);
        card.setOnClickListener(v -> openAggregate(c));
        TextView name = Widgets.text(ctx, c.displayName(),
                Design.TEXT_BODY, Design.textPrimary, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(name);
        TextView sub = Widgets.text(ctx, c.sourceCount() + " 个源",
                Design.TEXT_CAPTION, Design.textTertiary, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Dimen.dp(ctx, 2);
        card.addView(sub, slp);
        return card;
    }

    /**
     * 榜单区主体（v2.3.19）：小说/漫画分成两组整齐排开，各带子标题
     * （小说榜单蓝/漫画榜单红），组内 2 列卡；默认每组前 3
     * （热门/最新/完结），展开全部后每组全显。卡面只留名称，
     * 不再带类型标签与「N 个源聚合」小字。
     */
    private void renderSortBody(Context ctx, LinearLayout section,
                                List<ExploreCategories.Category> mine,
                                boolean expanded) {
        int gap = Dimen.dp(ctx, Design.SPACE_SM);
        for (boolean comic : new boolean[]{false, true}) {
            List<ExploreCategories.Category> group =
                    DiscoverSections.sortGroup(mine, comic);
            if (group.isEmpty()) continue;
            TextView sub = Widgets.text(ctx, comic ? "漫画榜单" : "小说榜单",
                    Design.TEXT_SUB, comic ? Design.danger : Design.accent, true);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
            section.addView(sub, subLp);
            List<ExploreCategories.Category> visible = DiscoverSections.visible(
                    group, DiscoverSections.SORT_GROUP_LIMIT, expanded);
            for (int i = 0; i < visible.size(); i += 2) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = gap;
                row.setLayoutParams(rlp);
                for (int j = 0; j < 2; j++) {
                    int idx = i + j;
                    View cell = idx < visible.size()
                            ? sortCard(ctx, visible.get(idx)) : new View(ctx);
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                            0, Dimen.dp(ctx, 54), 1f);
                    if (j > 0) clp.leftMargin = gap;
                    row.addView(cell, clp);
                }
                section.addView(row);
            }
        }
        if (DiscoverSections.needsToggle(mine.size(), DiscoverSections.SORT_LIMIT)) {
            TextView toggle = Widgets.text(ctx,
                    expanded ? "收起 ▴" : "展开全部 " + mine.size() + " 个入口 ▾",
                    Design.TEXT_SUB, Design.accent, true);
            toggle.setGravity(Gravity.CENTER);
            toggle.setBackground(Widgets.pressBg(ctx, 0x00000000, Design.RADIUS_BUTTON));
            toggle.setPadding(Dimen.dp(ctx, Design.SPACE_PAGE),
                    Dimen.dp(ctx, 10), Dimen.dp(ctx, Design.SPACE_PAGE),
                    Dimen.dp(ctx, 10));
            toggle.setClickable(true);
            toggle.setOnClickListener(v -> {
                setSectionExpanded(SEC_SORT, !sectionExpanded(SEC_SORT));
                renderSectionBody(ctx, section, SEC_SORT, mine, true);
            });
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            tlp.gravity = Gravity.CENTER_HORIZONTAL;
            tlp.topMargin = Dimen.dp(ctx, Design.SPACE_XS);
            section.addView(toggle, tlp);
        }
    }

    /** 榜单卡：surface 卡面（微阴影）+ 名称，无小字。 */
    private View sortCard(Context ctx, ExploreCategories.Category c) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Widgets.cardBg(ctx, Design.surface));
        card.setPadding(Dimen.dp(ctx, 14), Dimen.dp(ctx, Design.SPACE_ITEM),
                Dimen.dp(ctx, 14), Dimen.dp(ctx, Design.SPACE_ITEM));
        card.setClickable(true);
        card.setOnClickListener(v -> openAggregate(c));
        TextView name = Widgets.text(ctx, c.name,
                Design.TEXT_HEADING, Design.textPrimary, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(name);
        return card;
    }

    /** 点击带 explore 的书源：后台解析其分类（可能含 JS 求值），单个直接进入，多个弹窗选择。 */
    private void onExploreSourceClicked(BookSource source) {
        Context ctx = getContext();
        mode = Mode.LOADING_KINDS;
        exploreMode = false;
        // 自增 token：作废在途的搜索 / 上一分类分页回调；本回调返回时校验 token+mode，
        // 用户已回浏览态、已发起搜索或已改点别的书源时，晚到结果不得写文案、不得弹窗。
        final int token = ++searchToken;
        statusText.setText("正在读取「" + source.bookSourceName + "」的分类…");
        App.io().execute(() -> {
            List<SourceEngine.ExploreKind> kinds;
            try {
                kinds = SourceEngine.exploreKinds(source);
            } catch (Throwable t) {
                // v2.3.19 审查 M3：exploreKinds JS 求值可抛，不 catch 界面
                // 永久停在「正在读取分类…」、mode 卡死
                App.onMain(() -> {
                    if (token == searchToken && mode == Mode.LOADING_KINDS) {
                        mode = Mode.BROWSE;
                        statusText.setText("");
                        Widgets.toast(ctx, "读取分类失败");
                    }
                });
                return;
            }
            App.onMain(() -> {
                if (token != searchToken || mode != Mode.LOADING_KINDS) return; // 已切走，丢弃
                if (kinds.isEmpty()) {
                    mode = Mode.BROWSE;
                    statusText.setText("");
                    Widgets.toast(ctx, "该书源没有可用的发现分类");
                    return;
                }
                if (kinds.size() == 1) {
                    openExplore(source, kinds.get(0));
                    return;
                }
                // 读取已完成：先清掉「正在读取…」，弹窗期间/取消后都不残留该文案
                statusText.setText("");
                List<String> titles = new ArrayList<>();
                for (SourceEngine.ExploreKind k : kinds) titles.add(k.title);
                final boolean[] chosen = {false};
                // v2.0.0：分类选择改底部弹出面板（圆角顶 + 上滑），选项与回调不变
                // v2.2.0：漫画源的面板标题明示「漫画分类」，与文字源分类区分
                GlassDialog.Handle dialog = new GlassDialog.Builder(ctx)
                        .title(source.bookSourceName + (source.isComic() ? " · 漫画分类" : " · 分类"))
                        .items(titles.toArray(new String[0]),
                                which -> {
                                    chosen[0] = true;
                                    openExplore(source, kinds.get(which));
                                })
                        .bottomSheet(true)
                        .show();
                if (dialog != null) {
                    dialog.setOnDismissListener(d -> {
                        // 未选任何分类就关掉弹窗：回浏览态，状态行保持为空
                        if (!chosen[0] && token == searchToken && mode == Mode.LOADING_KINDS) {
                            mode = Mode.BROWSE;
                            statusText.setText("");
                        }
                    });
                }
            });
        });
    }

    /** 进入分类浏览：重置结果列表并加载第一页。 */
    private void openExplore(BookSource source, SourceEngine.ExploreKind kind) {
        showResultMode();
        mode = Mode.EXPLORE;
        exploreMode = true;
        aggLoading = false;
        aggRound++;
        exploreSource = source;
        exploreKind = kind;
        explorePage = 0;
        exploreEnded = false;
        exploreLoading = false;
        searchToken++; // 作废在途的搜索 / 上一分类回调
        clearResults();
        notifyResultsChanged();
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
                e.printStackTrace(); // 原始异常只进日志，界面用 FriendlyError 人话
                error = com.taotao.reading.util.FriendlyError.of(e);
            }
            final List<SearchBook> f = found;
            final String err = error;
            App.onMain(() -> {
                if (token != searchToken || mode != Mode.EXPLORE) return; // 已切走（新搜索 / 新分类 / 回浏览态），不碰状态位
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
                int added = addUniqueResults(f); // 分页追加同样去重，整页都是重复项时不算结束
                if (added > 0) notifyResultsChanged();
                explorePage = page;
                statusText.setText(src.bookSourceName + " · " + kind.title
                        + " — 已加载 " + results.size() + " 本，滑动到底加载更多");
            });
        });
    }

    // ---------- 统一分类聚合（v2.3.17） ----------

    /**
     * 进入统一分类聚合浏览：并发抓所有支撑源的同一页，合并去重实时回填。
     * 先后台加载真机健康统计快照（去重保留健康源 + 不健康沉底都要用），
     * 再发起第一轮抓取；token 校验防备源期间用户切走。
     */
    private void openAggregate(ExploreCategories.Category category) {
        Context ctx = getContext();
        showResultMode();
        mode = Mode.AGGREGATE;
        exploreMode = false;
        exploreLoading = false;
        aggCategory = category;
        aggPager = new ExploreAggregate.Pager(category.entries);
        aggEnded = false;
        aggLoading = false;
        aggStats = null;
        final int token = ++searchToken;
        aggRound++;
        clearResults();
        notifyResultsChanged();
        if (resultList != null) resultList.setSelection(0);
        progress.setVisibility(VISIBLE);
        statusText.setText("正在聚合「" + category.displayName() + "」· "
                + category.sourceCount() + " 个源…");
        List<String> urls = new ArrayList<>();
        for (ExploreCategories.Entry e : category.entries) {
            urls.add(e.source.bookSourceUrl);
        }
        App.io().execute(() -> {
            Map<String, SourceStats.Record> stats = SourceStatsStore.loadAll(ctx, urls);
            App.onMain(() -> {
                if (token != searchToken || mode != Mode.AGGREGATE) return;
                aggStats = stats;
                loadAggregatePage();
            });
        });
    }

    /**
     * 聚合一轮抓取：存活源各抓自己的下一页（限并发 6，单源失败静默
     * 跳过但计数，空页/失败源退出轮换）。结果回主线程合并去重并按
     * 健康度沉底，状态文案实时更新已聚合源数。20 秒看门狗强制收尾，
     * 未返回源按失败退出，晚到回调凭 round 关闭被丢弃。
     */
    private void loadAggregatePage() {
        if (aggLoading || aggPager == null || aggCategory == null || aggEnded) return;
        final List<Integer> indices = aggPager.roundIndices();
        if (indices.isEmpty()) {
            aggEnded = true;
            progress.setVisibility(GONE);
            statusText.setText(aggStatusText(true));
            return;
        }
        aggLoading = true;
        aggRoundClosed = false;
        aggRoundDone = 0;
        aggRoundTotal = indices.size();
        aggRoundIndices = indices;
        aggRoundDoneFlags = new boolean[aggPager.total()];
        final int round = ++aggRound;
        final int token = searchToken;
        final ExploreCategories.Category category = aggCategory;
        progress.setVisibility(VISIBLE);
        statusText.setText("正在聚合「" + category.displayName() + "」· 0/"
                + aggRoundTotal + " 源…");
        final Semaphore gate = new Semaphore(AGG_CONCURRENCY);
        for (int idx : indices) {
            final int entryIndex = idx;
            final ExploreCategories.Entry entry = aggPager.entryAt(idx);
            final int page = aggPager.pageAt(idx);
            App.searchIo().execute(() -> {
                List<SearchBook> found = null;
                boolean error = false;
                try {
                    gate.acquire();
                    try {
                        // 过期免跑：已被新一轮/新模式顶替的排队任务直接放弃
                        if (token == searchToken && round == aggRound) {
                            found = SourceEngine.explore(entry.source, entry.kind, page);
                        } else {
                            error = true;
                        }
                    } finally {
                        gate.release();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    error = true;
                } catch (Exception e) {
                    error = true; // 单源失败静默跳过，计数在状态文案里
                }
                final List<SearchBook> f = found;
                final boolean err = error;
                App.onMain(() -> {
                    if (token != searchToken || mode != Mode.AGGREGATE
                            || round != aggRound || aggRoundClosed) {
                        return; // 已切走或看门狗已收尾，晚到结果丢弃
                    }
                    if (aggRoundDoneFlags[entryIndex]) return;
                    aggRoundDoneFlags[entryIndex] = true;
                    aggRoundDone++;
                    aggPager.mark(entryIndex, f == null ? 0 : f.size(), err);
                    if (f != null && !f.isEmpty()) {
                        ExploreAggregate.merge(results, aggIndex, f, aggStats);
                        // 健康折叠：不健康源结果沉底并标注（与搜索同口径）
                        SourceStats.demoteUnhealthy(results, aggStats);
                        // demote 重排后索引下标失效，按新顺序重建
                        rebuildAggIndex();
                        notifyResultsChanged();
                    }
                    if (aggRoundDone >= aggRoundTotal) {
                        finishAggregateRound();
                    } else {
                        statusText.setText(category.displayName() + " · 已聚合 "
                                + aggRoundDone + "/" + aggRoundTotal + " 源 · "
                                + results.size() + " 本");
                    }
                });
            });
        }
        // 一轮看门狗：慢源（如单源 30 秒超时）不拖死整轮
        App.mainHandler().postDelayed(() -> {
            if (token != searchToken || mode != Mode.AGGREGATE
                    || round != aggRound || aggRoundClosed || !aggLoading) {
                return;
            }
            for (int idx : aggRoundIndices) {
                if (!aggRoundDoneFlags[idx]) {
                    aggRoundDoneFlags[idx] = true;
                    aggPager.mark(idx, 0, true); // 未返回按失败退出轮换
                }
            }
            finishAggregateRound();
        }, AGG_ROUND_TIMEOUT_MS);
    }

    /** 聚合一轮收尾（主线程）：关进度圈、判定是否到底、写最终文案。 */
    private void finishAggregateRound() {
        aggRoundClosed = true;
        aggLoading = false;
        progress.setVisibility(GONE);
        if (aggPager != null && aggPager.allDone()) {
            aggEnded = true;
        }
        statusText.setText(aggStatusText(aggEnded));
    }

    /** 聚合状态文案：分类 · 源数 · 本数（+ 失败计数 / 加载提示）。 */
    private String aggStatusText(boolean ended) {
        String name = aggCategory == null ? "" : aggCategory.displayName();
        if (results.isEmpty()) {
            int failed = aggPager == null ? 0 : aggPager.failedCount();
            return "「" + name + "」暂无数据"
                    + (failed > 0 ? "（" + failed + " 个源失败）" : "");
        }
        StringBuilder sb = new StringBuilder(name)
                .append(" · ").append(aggPager == null ? 0 : aggPager.total())
                .append(" 个源 · ").append(results.size()).append(" 本");
        int failed = aggPager == null ? 0 : aggPager.failedCount();
        if (failed > 0) {
            sb.append("（").append(failed).append(" 个源失败）");
        }
        sb.append(ended ? "，已加载全部" : "，下滑加载更多");
        return sb.toString();
    }

    /** demoteUnhealthy 重排 results 后重建聚合去重索引。 */
    private void rebuildAggIndex() {
        aggIndex.clear();
        for (int i = 0; i < results.size(); i++) {
            aggIndex.put(ExploreAggregate.dedupKey(results.get(i)), i);
        }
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

        // 1.0 审查修复：listAll + 逐份 parse 在 1735 源规模下是几百 ms 级的
        // 同步开销，原实现跑在主线程，点击搜索必然冻屏。移到后台线程，
        // 备好书源后回主线程走原有搜索流程；token 先行递增，备源期间的
        // 新搜索会让本次备源结果作废
        final int token = ++searchToken;
        progress.setVisibility(VISIBLE);
        statusText.setText("正在准备书源…");
        App.io().execute(() -> {
            List<BookSource> parsed = new ArrayList<>();
            int skippedDead = 0;
            for (SourceDao.SourceRow row : sourceDao.listAll()) {
                if (!row.enabled) continue;
                // v1.9.0：跳过上次体检标记「失效」的源（慢源与未体检源不跳，
                // 口径在纯类 SourceHealth）；跳过只影响本次搜索扇出，
                // 不改书源启用状态，重新体检即可刷新标记
                if (SourceHealth.shouldSkipForSearch(
                        SourceHealth.statusFromCode(row.healthStatus))) {
                    skippedDead++;
                    continue;
                }
                try {
                    parsed.add(BookSource.parse(row.rawJson));
                } catch (Exception ignored) {
                }
            }
            final List<BookSource> sources = parsed;
            final int skipped = skippedDead;
            // v2.3.16：顺带加载真机四环统计快照，供结果健康折叠（D 包第 4 件）
            List<String> statUrls = new ArrayList<>();
            for (BookSource s : parsed) {
                statUrls.add(s.bookSourceUrl);
            }
            final Map<String, SourceStats.Record> stats =
                    SourceStatsStore.loadAll(ctx, statUrls);
            App.onMain(() -> {
                if (token != searchToken || !isAttachedToWindow()) return;
                searchStats = stats;
                startSearchWithSources(keyword, sources, skipped);
            });
        });
    }

    /** 书源备好后在主线程正式发起搜索（原 doSearch 后半段，语义不变）。 */
    private void startSearchWithSources(String keyword, List<BookSource> sources,
                                        int skippedDead) {
        Context ctx = getContext();
        if (sources.isEmpty()) {
            progress.setVisibility(GONE);
            if (skippedDead > 0) {
                // 全部启用源都被体检标失效而跳过：说清原因，别误导成没导入
                statusText.setText("已启用的书源都被上次体检标记为失效，先去「书源」页重新体检");
                Widgets.toast(ctx, "书源都被标记为失效，先重新体检");
                return;
            }
            statusText.setText("还没有启用的书源，先去「书源」页导入");
            Widgets.toast(ctx, "还没有启用的书源");
            return;
        }

        showResultMode(); // 进入结果态：结果列表占满内容区（状态文案语义不变）
        mode = Mode.SEARCH;
        searchKeyword = keyword;
        exploreMode = false; // 搜索与分类浏览互斥，进入搜索即退出浏览态
        exploreLoading = false;
        aggLoading = false;
        aggRound++;
        final int token = searchToken; // doSearch 已递增并捕获校验，此处沿用同一 token
        groupFilter = 0; // v2.2.3：新一轮搜索回到「全部」分段
        clearResults();
        notifyResultsChanged();
        progress.setVisibility(VISIBLE);
        statusText.setText("正在从 " + sources.size() + " 个书源搜索…"
                + (skippedDead > 0 ? "（已跳过 " + skippedDead + " 个失效源）" : ""));
        final AtomicInteger done = new AtomicInteger(0);
        final AtomicInteger failed = new AtomicInteger(0);
        final AtomicBoolean searchDone = new AtomicBoolean(false);
        final long deadlineMs = System.currentTimeMillis() + SEARCH_TOTAL_TIMEOUT_MS;
        // v1.1.3（B/C 组）：登录层级表——需登录（loginUrl 可解析为网页登录）
        // 且本地无该源 Cookie 的源为 TIER_LOGIN，已登录视为免登录同级。
        final Map<String, Integer> tierBySource = new HashMap<>();
        for (BookSource src : sources) {
            boolean loginTier = LoginUrlResolver.requiresLogin(src)
                    && !SourceCookies.hasAny(src.bookSourceUrl);
            tierBySource.put(src.bookSourceUrl,
                    loginTier ? SearchRanker.TIER_LOGIN : SearchRanker.TIER_FREE);
        }
        final SearchRanker.LoginTierLookup tierLookup =
                url -> tierBySource.getOrDefault(url, SearchRanker.TIER_FREE);
        searchTierLookup = tierLookup;
        // v1.1.3（C 组）：扇出分波——先按登录层级稳定排序源列表再扇出，
        // 免登录源先进 24 线程池执行、需登录源排后，快源/优先源先返回。
        final List<BookSource> fanout = new ArrayList<>(sources);
        fanout.sort((a, b) -> Integer.compare(
                tierBySource.getOrDefault(a.bookSourceUrl, SearchRanker.TIER_FREE),
                tierBySource.getOrDefault(b.bookSourceUrl, SearchRanker.TIER_FREE)));
        int freeCount = 0;
        for (Integer t : tierBySource.values()) {
            if (t == SearchRanker.TIER_FREE) freeCount++;
        }
        final int freeTotal = freeCount;
        final AtomicInteger freeDone = new AtomicInteger(0);
        // 1.0.1：扇出改走搜索专用池（24 线程），不再灌满交互池饿死详情/阅读/换源
        for (BookSource src : fanout) {
            final boolean freeSource = tierBySource.getOrDefault(
                    src.bookSourceUrl, SearchRanker.TIER_FREE) == SearchRanker.TIER_FREE;
            App.searchIo().execute(() -> {
                // 过期免跑：已被新搜索顶替、或已过总预算的排队任务直接空转计完——
                // 收尾后搜索池能在秒级排空，死站源不再逐个耗连接超时
                boolean skip = token != searchToken
                        || System.currentTimeMillis() > deadlineMs;
                List<SearchBook> found = null;
                if (!skip) {
                    try {
                        found = SourceEngine.search(src, keyword);
                    } catch (Exception e) {
                        failed.incrementAndGet();
                    }
                }
                List<SearchBook> finalFound = found;
                App.onMain(() -> {
                    if (token != searchToken || mode != Mode.SEARCH) return; // 已有新搜索 / 已切走
                    int finished = done.incrementAndGet();
                    if (freeSource) freeDone.incrementAndGet();
                    if (!searchDone.get() && finalFound != null && !finalFound.isEmpty()
                            && addUniqueResults(finalFound) > 0) { // 同源重复、跨批重复都在此过滤
                        // v1.1.3（C 组）：流式排序——每批并入立即按相关性+
                        // 登录层级重排再刷新，精确匹配到达即置顶，不等收尾
                        SearchRanker.sortForSearch(results, keyword, tierLookup);
                        // v2.3.16：健康折叠——真机连续失败源的结果沉底（只排序不删）
                        SourceStats.demoteUnhealthy(results, searchStats);
                        applySearchGrouping();
                        notifyResultsChanged();
                    }
                    if (finished >= sources.size()) {
                        if (searchDone.compareAndSet(false, true)) {
                            finishSearch(token, sources.size(), failed.get(), 0);
                        }
                    } else if (!searchDone.get()
                            && freeTotal > 0 && freeDone.get() >= freeTotal
                            && hasExactMatch(keyword)) {
                        // v1.1.3（C 组）：提前收尾——免登录源已全部返回且
                        // 已有精确匹配，不再等需登录慢源；未返回源按未响应
                        // 计入收尾文案（与看门狗同一路径，CAS 防重复收尾）
                        if (searchDone.compareAndSet(false, true)) {
                            finishSearch(token, sources.size(), failed.get(),
                                    Math.max(0, sources.size() - finished));
                        }
                    } else if (!searchDone.get()) {
                        statusText.setText("已找到 " + results.size() + " 本，继续搜索中…");
                    }
                });
            });
        }
        // 总超时看门狗：25 秒到点以已汇聚结果强制收尾（原实现等全部源回调，
        // 个别源永不返回时进度圈永不消失——1.0.1 修复，v1.1.3 由 45 秒收紧）
        App.mainHandler().postDelayed(() -> {
            if (token != searchToken || mode != Mode.SEARCH) return;
            if (searchDone.compareAndSet(false, true)) {
                int pending = Math.max(0, sources.size() - done.get());
                finishSearch(token, sources.size(), failed.get(), pending);
            }
        }, SEARCH_TOTAL_TIMEOUT_MS);
    }

    /** 当前汇聚结果里是否已有书名精确匹配（提前收尾条件之一，主线程调用）。 */
    private boolean hasExactMatch(String keyword) {
        for (SearchBook b : results) {
            if (SearchRanker.rankOf(b, keyword) == SearchRanker.RANK_NAME_EXACT) {
                return true;
            }
        }
        return false;
    }

    /** 搜索收尾（主线程）：关进度圈并按结果/失败/超时未响应写最终文案。 */
    private void finishSearch(int token, int total, int failedCount, int pendingCount) {
        if (token != searchToken || mode != Mode.SEARCH) return;
        progress.setVisibility(GONE);
        if (!results.isEmpty()) {
            // v1.0.7：汇聚顺序是「哪个源先返回」，与相关性无关（搜《活着》
            // 时正版被不相干的书压到第 5 位）。收尾统一按相关性稳定重排：
            // 书名精确匹配 > 书名包含 > 作者匹配 > 其余（保持原顺序）。
            // v1.1.3：改走 sortForSearch 全量键（相关性 → 登录层级 →
            // 精确档频次 / 包含档名长），与流式排序口径一致。
            SearchRanker.sortForSearch(results, searchKeyword, searchTierLookup);
            // v2.3.16：收尾同口径健康折叠
            SourceStats.demoteUnhealthy(results, searchStats);
            applySearchGrouping();
            notifyResultsChanged();
        }
        if (results.isEmpty()) {
            if (failedCount >= total) {
                statusText.setText("所有书源都搜索失败，检查网络或书源可用性");
            } else if (pendingCount > 0) {
                statusText.setText("搜索超时，没有搜到相关书籍，换个关键词试试");
            } else {
                statusText.setText("没有搜到相关书籍，换个关键词试试");
            }
        } else {
            StringBuilder sb = new StringBuilder("共找到 ").append(results.size()).append(" 本");
            if (pendingCount > 0) {
                sb.append("（").append(pendingCount).append(" 个书源超时未响应）");
            } else if (failedCount > 0) {
                sb.append("（").append(failedCount).append(" 个书源失败）");
            }
            statusText.setText(sb.toString());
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
        // v2.2.0：把类型带进详情页，漫画详情按话数语义展示
        i.putExtra("sourceType", b.sourceType);
        getContext().startActivity(i);
    }

    // ---------- 结果列表 ----------

    private class ResultAdapter extends BaseAdapter {
        private final Context ctx;

        ResultAdapter(Context ctx) { this.ctx = ctx; }

        // v2.2.3：渲染行 = displayRows（搜索分组时含标题行），两种行型
        @Override public int getCount() { return displayRows.size(); }
        @Override public Object getItem(int position) { return displayRows.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int position) {
            return displayRows.get(position) instanceof GroupHeader ? 1 : 0;
        }
        @Override public boolean isEnabled(int position) {
            return displayRows.get(position) instanceof SearchBook;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (getItemViewType(position) == 1) {
                // 分组标题行：纯文字段落头（不套卡片底，与书卡区分），
                // 文案「书本 268」「漫画 12」，计数与汇总行同源
                GroupHeader h = (GroupHeader) displayRows.get(position);
                TextView t;
                if (convertView == null) {
                    t = Widgets.text(ctx, "", Design.TEXT_SUB, Design.textPrimary, true);
                    t.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                    int pv = Dimen.dp(ctx, Design.SPACE_XS);
                    t.setPadding(0, pv, 0, pv);
                } else {
                    t = (TextView) convertView;
                }
                t.setText((h.comic ? "漫画 " : "书本 ") + h.count);
                return t;
            }
            LinearLayout row;
            TextView name, meta, last;
            if (convertView == null) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Widgets.cardBg(ctx, Design.surface));
                int p = Dimen.dp(ctx, Design.SPACE_ITEM);
                row.setPadding(p, p, p, p);
                AbsListViewMargin.wrap(row);

                CoverView cover = new CoverView(ctx);
                cover.setTag("cover");
                row.addView(cover, new LinearLayout.LayoutParams(Dimen.dp(ctx, 45), Dimen.dp(ctx, 60)));

                LinearLayout texts = new LinearLayout(ctx);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), 0, 0, 0);
                // v2.2.0：书名行 = 书名 + 「漫画」胶囊徽标（同行右置），
                // 不再像 v2.1.0 那样独占一行把卡片撑高；徽标造型走 Widgets
                // 全 App 统一款，搜索与分类浏览共用本适配器、两处同步生效
                LinearLayout nameRow = new LinearLayout(ctx);
                nameRow.setOrientation(LinearLayout.HORIZONTAL);
                nameRow.setGravity(Gravity.CENTER_VERTICAL);
                name = Widgets.text(ctx, "", Design.TEXT_BODY, Design.textPrimary, true);
                name.setMaxLines(1);
                name.setEllipsize(TextUtils.TruncateAt.END);
                name.setTag("name");
                nameRow.addView(name, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                TextView tag = Widgets.comicBadge(ctx);
                tag.setTag("tag");
                tag.setVisibility(View.GONE);
                LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                tagLp.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
                nameRow.addView(tag, tagLp);
                texts.addView(nameRow);
                meta = Widgets.text(ctx, "", Design.TEXT_SUB, Design.textSecondary, false);
                meta.setMaxLines(1);
                meta.setEllipsize(TextUtils.TruncateAt.END);
                meta.setTag("meta");
                last = Widgets.text(ctx, "", Design.TEXT_CAPTION, Design.textTertiary, false);
                last.setMaxLines(1);
                last.setEllipsize(TextUtils.TruncateAt.END);
                last.setTag("last");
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
            SearchBook b = (SearchBook) displayRows.get(position);
            boolean comic = ComicLabels.isComicType(b.sourceType);
            CoverView cover = (CoverView) row.findViewWithTag("cover");
            TextView tag = (TextView) row.findViewWithTag("tag");
            if (tag != null) {
                tag.setVisibility(comic ? View.VISIBLE : View.GONE);
            }
            // v2.2.0：漫画封面放大一档（54x72 vs 文字 45x60）——漫画靠
            // 封面认书，且竖版封面比例更接近原图，文字卡保持旧尺寸不抖动
            android.view.ViewGroup.LayoutParams clp = cover.getLayoutParams();
            int cw = Dimen.dp(ctx, comic ? 54 : 45);
            int ch = Dimen.dp(ctx, comic ? 72 : 60);
            if (clp.width != cw || clp.height != ch) {
                clp.width = cw;
                clp.height = ch;
                cover.setLayoutParams(clp);
            }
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
            // v2.3.16：健康折叠标注——被沉底的结果点名状态，用户仍可点开
            if (b.healthDemoted) {
                if (m.length() > 0) m.append(" · ");
                m.append("近期多次失败");
            }
            meta.setText(m.toString());
            // 最新行：漫画叫「最新话」；拿不到最新话时用分类/标签兜底，
            // 让漫画卡始终有话数侧的信息而不是空行
            String lastText = ComicLabels.latestLine(comic, b.lastChapter);
            if (lastText.isEmpty() && comic && b.kind != null && !b.kind.trim().isEmpty()) {
                lastText = b.kind.trim();
            }
            last.setText(lastText);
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
