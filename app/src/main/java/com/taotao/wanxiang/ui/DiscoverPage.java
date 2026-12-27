package com.taotao.wanxiang.ui;

import com.taotao.wanxiang.R;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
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

import com.taotao.wanxiang.MainActivity;
import com.taotao.wanxiang.data.SourceDao;
import com.taotao.wanxiang.data.SourceStatsStore;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.source.ExploreAggregate;
import com.taotao.wanxiang.source.ExploreCategories;
import com.taotao.wanxiang.source.LoginUrlResolver;
import com.taotao.wanxiang.source.SearchBook;
import com.taotao.wanxiang.source.SearchRanker;
import com.taotao.wanxiang.source.SearchRelevance;
import com.taotao.wanxiang.source.SourceEngine;
import com.taotao.wanxiang.source.SourceHealth;
import com.taotao.wanxiang.source.SourceStats;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.SourceCookies;
import com.taotao.wanxiang.util.Dimen;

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

public class DiscoverPage extends PageView {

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
    private Runnable exitListener;
    private int fogIndex = 1;
    private TextView exitChip;
    private int imeBottomPx;

    private static volatile long sCachedExploreFingerprint;
    private static volatile List<ExploreCategories.Category> sCachedCategories;
    private static volatile List<BookSource> sCachedExploreSources;

    private static volatile boolean sCachedCategoriesComplete;

    private static volatile long sParsingFingerprint;

    private boolean bySourceExpanded;

    private boolean novelExpanded;
    private boolean comicExpanded;
    private boolean sortExpanded;

    private int exploreRefreshSeq;
    private final List<SearchBook> results = new ArrayList<>();

    private final List<Object> displayRows = new ArrayList<>();

    private int groupFilter = 0;
    private LinearLayout groupFilterRow;
    private TextView groupAllChip;
    private TextView groupTextChip;
    private TextView groupComicChip;

    private static final class GroupHeader {
        final boolean comic;
        final int count;

        GroupHeader(boolean comic, int count) {
            this.comic = comic;
            this.count = count;
        }
    }

    private final Set<String> resultKeys = new HashSet<>();
    private ResultAdapter adapter;

    private String searchKeyword = "";

    private volatile int searchToken;

    private volatile SearchRanker.LoginTierLookup searchTierLookup;

    private volatile Map<String, SourceStats.Record> searchStats;

    private static final long SEARCH_TOTAL_TIMEOUT_MS = 25_000L;

    static final long SEARCH_RENDER_THROTTLE_MS = 300L;
    private long lastSearchRenderMs;
    private Runnable pendingSearchRender;

    static boolean shouldRenderNow(long lastRenderMs, long nowMs, long throttleMs) {
        return lastRenderMs <= 0 || nowMs - lastRenderMs >= throttleMs;
    }

    private void renderSearchResults(String keyword,
                                     SearchRanker.LoginTierLookup tierLookup) {
        lastSearchRenderMs = System.currentTimeMillis();
        SearchRanker.sortForSearch(results, keyword, tierLookup);
        SourceStats.demoteUnhealthy(results, searchStats);
        applySearchGrouping();
        notifyResultsChanged();
    }

    private void requestSearchRender(final int token, final String keyword,
                                     final SearchRanker.LoginTierLookup tierLookup) {
        long now = System.currentTimeMillis();
        if (shouldRenderNow(lastSearchRenderMs, now, SEARCH_RENDER_THROTTLE_MS)) {
            renderSearchResults(keyword, tierLookup);
            return;
        }
        if (pendingSearchRender != null) {
            return;
        }
        long delay = SEARCH_RENDER_THROTTLE_MS - (now - lastSearchRenderMs);
        pendingSearchRender = () -> {
            pendingSearchRender = null;
            if (token != searchToken || mode != Mode.SEARCH) return;
            renderSearchResults(keyword, tierLookup);
        };
        App.mainHandler().postDelayed(pendingSearchRender, Math.max(1L, delay));
    }

    private void cancelPendingSearchRender() {
        if (pendingSearchRender != null) {
            App.mainHandler().removeCallbacks(pendingSearchRender);
            pendingSearchRender = null;
        }
    }

    private boolean exploreMode;
    private BookSource exploreSource;
    private SourceEngine.ExploreKind exploreKind;
    private int explorePage;
    private boolean exploreLoading;
    private boolean exploreEnded;
    private String lastExploreFingerprint = "";
    private final java.util.Map<Integer, String> aggFingerprints =
            new java.util.HashMap<>();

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

    private final Map<String, Integer> aggIndex = ExploreAggregate.newIndex();

    private volatile Map<String, SourceStats.Record> aggStats;

    private static final int AGG_CONCURRENCY = 6;

    private static final long AGG_ROUND_TIMEOUT_MS = 20_000L;

    public DiscoverPage(Context context) {
        super(context);
        sourceDao = new SourceDao(context);
        buildUi(context);
    }

    public void setEmbeddedMode(Runnable onExit) {
        exitListener = onExit;
        fogIndex = 1;
        if (exitChip != null) exitChip.setVisibility(onExit == null ? GONE : VISIBLE);
    }

    public void focusSearch() {
        if (searchInput == null) return;
        searchInput.requestFocus();
        searchInput.post(() -> {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getContext()
                            .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(searchInput,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        });
    }

    private void buildUi(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);

        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH, Dimen.dp(ctx, Design.HEADER_BOTTOM));
        header.addView(Widgets.pageTitle(ctx, "发现"));
        View headerSpacer = new View(ctx);
        header.addView(headerSpacer, new LinearLayout.LayoutParams(0, 1, 1f));
        exitChip = Widgets.text(ctx, "← 书架", Design.TEXT_SUB, Design.accent, true);
        exitChip.setGravity(Gravity.CENTER);
        exitChip.setSingleLine(true);
        exitChip.setBackground(Widgets.glassPillBg(ctx));
        exitChip.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, Design.SPACE_SM),
                Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, Design.SPACE_SM));
        exitChip.setClickable(true);
        exitChip.setFocusable(true);
        exitChip.setVisibility(GONE);
        exitChip.setOnClickListener(v -> {
            if (exitListener != null) exitListener.run();
        });
        header.addView(exitChip);
        root.addView(header);

        LinearLayout searchBar = new LinearLayout(ctx);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackground(Widgets.glassPillBg(ctx));
        searchBar.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, 6), Dimen.dp(ctx, 6), Dimen.dp(ctx, 6));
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

        LinearLayout statusRow = new LinearLayout(ctx);
        statusRow.setOrientation(LinearLayout.VERTICAL);
        statusRow.setPadding(padH, Dimen.dp(ctx, Design.HEADER_BOTTOM), padH, 0);
        LinearLayout statusLine = new LinearLayout(ctx);
        statusLine.setOrientation(LinearLayout.HORIZONTAL);
        statusLine.setGravity(Gravity.CENTER_VERTICAL);
        progress = new ProgressBar(ctx, null, android.R.attr.progressBarStyleSmall);
        progress.setVisibility(GONE);
        LinearLayout.LayoutParams progressLp = new LinearLayout.LayoutParams(
                Dimen.dp(ctx, 18), Dimen.dp(ctx, 18));
        progressLp.rightMargin = Dimen.dp(ctx, Design.SPACE_SM);
        statusLine.addView(progress, progressLp);
        statusText = Widgets.text(ctx, "", Design.TEXT_META, Design.textSecondary, false);
        statusText.setSingleLine(true);
        statusText.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        statusLine.addView(statusText, stLp);

        backToBrowseBtn = Widgets.text(ctx, "← 分类", Design.TEXT_SUB, Design.accent, true);
        backToBrowseBtn.setGravity(Gravity.CENTER);
        backToBrowseBtn.setSingleLine(true);
        backToBrowseBtn.setBackground(Widgets.glassPillBg(ctx));
        backToBrowseBtn.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, Design.SPACE_SM), Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, Design.SPACE_SM));
        backToBrowseBtn.setClickable(true);
        backToBrowseBtn.setFocusable(true);
        backToBrowseBtn.setVisibility(GONE);
        backToBrowseBtn.setOnClickListener(v -> showBrowseMode());
        LinearLayout.LayoutParams bbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bbLp.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
        statusLine.addView(backToBrowseBtn, bbLp);
        statusRow.addView(statusLine, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(statusRow);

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

        FrameLayout contentArea = new FrameLayout(ctx);
        root.addView(contentArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        exploreBox = new LinearLayout(ctx);
        exploreBox.setOrientation(LinearLayout.VERTICAL);
        exploreBox.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH, 0);
        exploreScroll = new ScrollView(ctx);
        exploreScroll.setClipToPadding(false);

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
        resultList.setVisibility(GONE);
        contentArea.addView(resultList, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setOnApplyWindowInsetsListener((v, insets) -> {
            int ime = 0;
            if (Build.VERSION.SDK_INT >= 30) {
                ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
            }
            if (ime != imeBottomPx) {
                imeBottomPx = ime;
                applyBottomPaddings();
            }
            return insets;
        });
    }

    private void applyBottomPaddings() {
        int extra = imeBottomPx;
        if (resultList != null) {
            resultList.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), Design.HEADER_BOTTOM),
                    Dimen.dp(getContext(), Design.SPACE_PAGE),
                    bottomSpace + extra + Dimen.dp(getContext(), Design.SPACE_ITEM));
        }
        if (exploreScroll != null) {
            exploreScroll.setPadding(0, 0, 0,
                    bottomSpace + extra + Dimen.dp(getContext(), Design.SPACE_SECTION));
        }
    }

    private void showResultMode() {
        if (exploreScroll != null) exploreScroll.setVisibility(GONE);
        if (resultList != null) resultList.setVisibility(VISIBLE);
        if (backToBrowseBtn != null) backToBrowseBtn.setVisibility(VISIBLE);
    }

    private void showBrowseMode() {
        mode = Mode.BROWSE;
        exploreMode = false;
        exploreLoading = false;
        aggLoading = false;
        aggRound++;
        searchToken++;
        cancelPendingSearchRender();
        if (progress != null) progress.setVisibility(GONE);
        if (statusText != null) statusText.setText("");
        if (resultList != null) resultList.setVisibility(GONE);
        if (exploreScroll != null) exploreScroll.setVisibility(VISIBLE);
        if (backToBrowseBtn != null) backToBrowseBtn.setVisibility(GONE);
        refreshGroupFilterRow();
    }

    private TextView groupFilterChip(Context ctx, final int filter) {
        TextView t = Widgets.text(ctx, "", Design.TEXT_SUB, Design.textSecondary, false);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(Dimen.dp(ctx, 14), Dimen.dp(ctx, 6), Dimen.dp(ctx, 14), Dimen.dp(ctx, 6));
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

    private void refreshGroupFilterRow() {
        if (groupFilterRow == null) return;
        boolean show = mode == Mode.SEARCH && !results.isEmpty()
                && countByType(false) > 0 && countByType(true) > 0;
        groupFilterRow.setVisibility(show ? VISIBLE : GONE);
        if (!show) return;
        groupAllChip.setText("全部");
        groupTextChip.setText("书本");
        groupComicChip.setText("漫画");
        TextView[] chips = {groupAllChip, groupTextChip, groupComicChip};
        for (int i = 0; i < chips.length; i++) {
            Widgets.styleFilterChip(chips[i], groupFilter == i);
        }
    }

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

    private void notifyResultsChanged() {
        rebuildDisplayRows();
        if (adapter != null) adapter.notifyDataSetChanged();
        if (!results.isEmpty() && getContext() instanceof MainActivity) {
            ((MainActivity) getContext()).setPageFog(fogIndex, results.get(0).name);
        }
    }

    private void applySearchGrouping() {
        if (results.size() < 2) return;
        List<SearchRelevance.Group> groups = SearchRelevance.groupByType(results, searchKeyword);
        results.clear();
        for (SearchRelevance.Group g : groups) {
            results.addAll(g.items);
        }
    }

    private static String dedupKey(SearchBook b) {
        String origin = b.sourceUrl != null && !b.sourceUrl.trim().isEmpty()
                ? b.sourceUrl : b.sourceName;
        return trim(b.name) + "\u0001" + trim(b.author) + "\u0001" + trim(origin);
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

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
        applyBottomPaddings();
    }

    @Override
    public void onShown() {
        refreshExplore();
    }

    private static long computeExploreFingerprint(List<SourceDao.SourceRow> rows) {
        long fp = 0xCBF29CE484222325L;
        for (SourceDao.SourceRow row : rows) {
            fp = fnv64(fp, row.enabled ? 1 : 0);
            fp = fnvString(fp, row.url);
            fp = fnvString(fp, row.rawJson);
        }
        return fp == 0 ? 1 : fp;
    }

    private static long fnv64(long h, long v) {
        h ^= v;
        return (h * 0x100000001B3L) & 0xFFFFFFFFFFFFFFFFL;
    }

    private static long fnvString(long h, String s) {
        if (s == null) return fnv64(h, 0x9E3779B97F4A7C15L);
        h = fnv64(h, s.length());
        for (int i = 0; i < s.length(); i++) {
            h = fnv64(h, s.charAt(i));
        }
        return h;
    }

    private void refreshExplore() {
        final int seq = ++exploreRefreshSeq;
        App.io().execute(() -> {
            List<SourceDao.SourceRow> rows = sourceDao.listAll();
            final long fingerprint = computeExploreFingerprint(rows);
            if (fingerprint == sCachedExploreFingerprint && sCachedExploreSources != null) {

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
                return;
            }
            sParsingFingerprint = fingerprint;
            try {
                List<BookSource> withExplore = new ArrayList<>();
                for (SourceDao.SourceRow row : rows) {
                    if (!row.enabled) continue;
                    try {
                        BookSource src = BookSource.parse(row.rawJson);
                        if (src.enabledExplore && src.exploreUrl != null
                                && !src.exploreUrl.trim().isEmpty()) {
                            withExplore.add(src);
                        }
                    } catch (Exception ignored) {
                    }
                }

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
                    long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
                    for (Future<?> f : futs) {
                        long remain = deadlineNanos - System.nanoTime();
                        if (remain <= 0) {
                            f.cancel(true);
                            continue;
                        }
                        try {
                            f.get(remain, TimeUnit.NANOSECONDS);
                        } catch (Exception ignored) {
                            f.cancel(true);
                        }
                    }
                } finally {
                    pool.shutdownNow();
                }
                publishCategories(fingerprint, withExplore, kindsByUrl, netJs.isEmpty());

                for (BookSource src : netJs) {
                    if (fingerprint != sCachedExploreFingerprint) return;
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

    private static List<SourceEngine.ExploreKind> parseKindsQuietly(BookSource src) {
        try {
            List<SourceEngine.ExploreKind> kinds = SourceEngine.exploreKinds(src);
            return kinds == null ? new ArrayList<>() : kinds;
        } catch (Throwable t) {
            return new ArrayList<>();
        }
    }

    private void publishCategories(long fingerprint, List<BookSource> withExplore,
                                   Map<String, List<SourceEngine.ExploreKind>> kindsByUrl,
                                   boolean complete) {
        if (fingerprint != sCachedExploreFingerprint) return;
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

            if (fingerprint == sCachedExploreFingerprint) {
                populateBrowse(cats, withExplore, !complete);
            }
        });
    }

    private void populateBrowse(List<ExploreCategories.Category> categories,
                                List<BookSource> withExplore, boolean parsing) {
        Context ctx = getContext();
        exploreBox.removeAllViews();
        if (withExplore == null || withExplore.isEmpty()) {
            exploreBox.addView(Widgets.sectionTitle(ctx, "分类"));
            TextView hint = Widgets.text(ctx, "暂无发现分类",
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
                    parsing ? "正在整理各书源的分类…" : "暂无可用发现分类",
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
                TextView hint = Widgets.text(ctx, "分类整理中…",
                        Design.TEXT_CAPTION, Design.textTertiary, false);
                LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                hlp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
                exploreBox.addView(hint, hlp);
            }
        }

        TextView bySourceTitle = Widgets.sectionTitle(ctx,
                "按源浏览" + (bySourceExpanded ? " ▾" : " ▸"));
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

        View spacer = new View(ctx);
        exploreBox.addView(spacer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Dimen.dp(ctx, Design.SPACE_SECTION)));
    }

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

    private static int sectionAccent(int sec) {
        return sec == SEC_NOVEL ? Design.accent
                : sec == SEC_COMIC ? Design.danger : Design.textPrimary;
    }

    private static int genreCardTint(int sec) {
        if (sec == SEC_NOVEL) return Design.accentSoft;
        return Color.argb(Design.dark ? 0x2E : 0x14,
                Color.red(Design.danger), Color.green(Design.danger),
                Color.blue(Design.danger));
    }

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
        section.addView(headerRow);

        renderSectionBody(ctx, section, sec, mine, false);
        exploreBox.addView(section);
        return false;
    }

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
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (j > 0) clp.leftMargin = gap;
                row.addView(cell, clp);
            }
            section.addView(row);
        }
        if (DiscoverSections.needsToggle(mine.size(), limit)) {
            TextView toggle = Widgets.text(ctx,
                    expanded ? "收起 ▴" : "展开全部 ▾",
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

    private View genreCard(Context ctx, int sec, ExploreCategories.Category c) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setMinimumHeight(Dimen.dp(ctx, 46));
        card.setBackground(Widgets.pressBg(ctx, genreCardTint(sec), Design.RADIUS_CARD));
        card.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, 12),
                Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, 12));
        card.setClickable(true);
        card.setOnClickListener(v -> openAggregate(c));
        TextView name = Widgets.text(ctx, c.displayName(),
                Design.TEXT_BODY + 1f, Design.textPrimary, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        name.setIncludeFontPadding(false);
        card.addView(name, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return card;
    }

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
                            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                    if (j > 0) clp.leftMargin = gap;
                    row.addView(cell, clp);
                }
                section.addView(row);
            }
        }
        if (DiscoverSections.needsToggle(mine.size(), DiscoverSections.SORT_LIMIT)) {
            TextView toggle = Widgets.text(ctx,
                    expanded ? "收起 ▴" : "展开全部 ▾",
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

    private View sortCard(Context ctx, ExploreCategories.Category c) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setMinimumHeight(Dimen.dp(ctx, 54));
        card.setBackground(Widgets.cardBg(ctx, Design.surface));
        card.setPadding(Dimen.dp(ctx, 14), Dimen.dp(ctx, Design.SPACE_ITEM),
                Dimen.dp(ctx, 14), Dimen.dp(ctx, Design.SPACE_ITEM));
        card.setClickable(true);
        card.setOnClickListener(v -> openAggregate(c));
        TextView name = Widgets.text(ctx, c.name,
                Design.TEXT_HEADING, Design.textPrimary, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        name.setIncludeFontPadding(false);
        card.addView(name, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private void onExploreSourceClicked(BookSource source) {
        Context ctx = getContext();
        mode = Mode.LOADING_KINDS;
        exploreMode = false;

        final int token = ++searchToken;
        statusText.setVisibility(VISIBLE);
        statusText.setText(statusText.getContext().getString(R.string.category_reading,
                source.bookSourceName));
        App.io().execute(() -> {
            List<SourceEngine.ExploreKind> kinds;
            try {
                kinds = SourceEngine.exploreKinds(source);
            } catch (Throwable t) {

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
                if (token != searchToken || mode != Mode.LOADING_KINDS) return;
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

                statusText.setText("");
                List<String> titles = new ArrayList<>();
                for (SourceEngine.ExploreKind k : kinds) titles.add(k.title);
                final boolean[] chosen = {false};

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

                        if (!chosen[0] && token == searchToken && mode == Mode.LOADING_KINDS) {
                            mode = Mode.BROWSE;
                            statusText.setText("");
                        }
                    });
                }
            });
        });
    }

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
        lastExploreFingerprint = "";
        exploreLoading = false;
        searchToken++;
        clearResults();
        notifyResultsChanged();
        loadExplorePage(1);
    }

    private void loadExplorePage(final int page) {
        if (exploreLoading || exploreSource == null || exploreKind == null) return;
        exploreLoading = true;
        final int token = searchToken;
        final BookSource src = exploreSource;
        final SourceEngine.ExploreKind kind = exploreKind;
        progress.setVisibility(VISIBLE);
        statusText.setVisibility(VISIBLE);
        statusText.setText(statusText.getContext().getString(R.string.category_loading,
                kind.title, page));
        App.io().execute(() -> {
            List<SearchBook> found = null;
            String error = null;
            try {
                found = SourceEngine.explore(src, kind, page);
            } catch (Exception e) {
                e.printStackTrace();
                error = com.taotao.wanxiang.util.FriendlyError.of(e);
            }
            final List<SearchBook> f = found;
            final String err = error;
            App.onMain(() -> {
                if (token != searchToken || mode != Mode.EXPLORE) return;
                exploreLoading = false;
                progress.setVisibility(GONE);
                if (err != null) {
                    statusText.setText(statusText.getContext().getString(R.string.category_failure,
                            err));
                    return;
                }
                if (f == null || f.isEmpty()) {
                    exploreEnded = true;
                    statusText.setText(results.isEmpty()
                            ? "「" + kind.title + "」暂无数据"
                            : "已加载全部 " + results.size() + " 本");
                    return;
                }
                String fingerprint =
                        com.taotao.wanxiang.source.ExploreAggregate
                                .pageFingerprint(f);
                if (!fingerprint.isEmpty()
                        && fingerprint.equals(lastExploreFingerprint)) {
                    exploreEnded = true;
                    statusText.setText("已加载全部");
                    return;
                }
                lastExploreFingerprint = fingerprint;
                int added = addUniqueResults(f);
                if (added > 0) notifyResultsChanged();
                explorePage = page;
                statusText.setText(statusText.getContext().getString(R.string.category_loaded,
                        src.bookSourceName, kind.title, results.size()));
            });
        });
    }

    private void openAggregate(ExploreCategories.Category category) {
        Context ctx = getContext();
        showResultMode();
        mode = Mode.AGGREGATE;
        exploreMode = false;
        exploreLoading = false;
        aggCategory = category;
        aggPager = new ExploreAggregate.Pager(category.entries);
        aggFingerprints.clear();
        aggEnded = false;
        aggLoading = false;
        aggStats = null;
        final int token = ++searchToken;
        aggRound++;
        clearResults();
        notifyResultsChanged();
        if (resultList != null) resultList.setSelection(0);
        progress.setVisibility(VISIBLE);
        statusText.setVisibility(VISIBLE);
        statusText.setText(statusText.getContext().getString(R.string.aggregate_loading,
                category.displayName()));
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
        statusText.setText(statusText.getContext().getString(R.string.aggregate_start,
                category.displayName(), aggRoundTotal));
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
                    error = true;
                }
                final List<SearchBook> f = found;
                final boolean err = error;
                App.onMain(() -> {
                    if (token != searchToken || mode != Mode.AGGREGATE
                            || round != aggRound || aggRoundClosed) {
                        return;
                    }
                    if (aggRoundDoneFlags[entryIndex]) return;
                    aggRoundDoneFlags[entryIndex] = true;
                    aggRoundDone++;
                    String fingerprint = ExploreAggregate.pageFingerprint(f);
                    boolean repeated = !fingerprint.isEmpty() && fingerprint
                            .equals(aggFingerprints.get(entryIndex));
                    if (!fingerprint.isEmpty()) {
                        aggFingerprints.put(entryIndex, fingerprint);
                    }
                    aggPager.mark(entryIndex,
                            repeated ? 0 : (f == null ? 0 : f.size()), err);
                    if (f != null && !f.isEmpty()) {
                        ExploreAggregate.merge(results, aggIndex, f, aggStats);

                        SourceStats.demoteUnhealthy(results, aggStats);

                        rebuildAggIndex();
                        notifyResultsChanged();
                    }
                    if (aggRoundDone >= aggRoundTotal) {
                        finishAggregateRound();
                    } else {
                        statusText.setText(statusText.getContext().getString(R.string.aggregate_progress,
                                category.displayName(), aggRoundDone, aggRoundTotal, results.size()));
                    }
                });
            });
        }

        App.mainHandler().postDelayed(() -> {
            if (token != searchToken || mode != Mode.AGGREGATE
                    || round != aggRound || aggRoundClosed || !aggLoading) {
                return;
            }
            for (int idx : aggRoundIndices) {
                if (!aggRoundDoneFlags[idx]) {
                    aggRoundDoneFlags[idx] = true;
                    aggPager.mark(idx, 0, true);
                }
            }
            finishAggregateRound();
        }, AGG_ROUND_TIMEOUT_MS);
    }

    private void finishAggregateRound() {
        aggRoundClosed = true;
        aggLoading = false;
        progress.setVisibility(GONE);
        if (aggPager != null && aggPager.allDone()) {
            aggEnded = true;
        }
        statusText.setText(aggStatusText(aggEnded));
    }

    private String aggStatusText(boolean ended) {
        String name = aggCategory == null ? "" : aggCategory.displayName();
        if (results.isEmpty()) {
            int failed = aggPager == null ? 0 : aggPager.failedCount();
            return "「" + name + "」暂无数据"
                    + (failed > 0 ? "（" + failed + " 个源失败）" : "");
        }
        StringBuilder sb = new StringBuilder(name)
                .append(" · ").append(results.size()).append(" 本");
        int failed = aggPager == null ? 0 : aggPager.failedCount();
        if (failed > 0) {
            sb.append("（").append(failed).append(" 个源失败）");
        }
        if (ended) sb.append("，已加载全部");
        return sb.toString();
    }

    private void rebuildAggIndex() {
        aggIndex.clear();
        for (int i = 0; i < results.size(); i++) {
            aggIndex.put(ExploreAggregate.dedupKey(results.get(i)), i);
        }
    }

    private void doSearch() {
        Context ctx = getContext();
        String keyword = searchInput.getText() == null ? "" : searchInput.getText().toString().trim();
        if (keyword.isEmpty()) {
            Widgets.toast(ctx, "先输入书名或作者");
            return;
        }
        InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);

        final int token = ++searchToken;
        progress.setVisibility(VISIBLE);
        statusText.setVisibility(VISIBLE);
        statusText.setText("正在准备书源…");
        App.io().execute(() -> {
            List<BookSource> parsed = new ArrayList<>();
            int skippedDead = 0;
            for (SourceDao.SourceRow row : sourceDao.listAll()) {
                if (!row.enabled) continue;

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

    private void startSearchWithSources(String keyword, List<BookSource> sources,
                                        int skippedDead) {
        Context ctx = getContext();
        if (sources.isEmpty()) {
            progress.setVisibility(GONE);
            if (skippedDead > 0) {

                statusText.setText("已启用的书源都被上次体检标记为失效，到「我的」重新导入聚合源");
                Widgets.toast(ctx, "书源都被标记为失效，先重新体检");
                return;
            }
            statusText.setText("暂无启用的书源，先到「我的」导入聚合源");
            Widgets.toast(ctx, "暂无启用的书源");
            return;
        }

        showResultMode();
        mode = Mode.SEARCH;
        searchKeyword = keyword;
        exploreMode = false;
        exploreLoading = false;
        aggLoading = false;
        aggRound++;
        final int token = searchToken;
        groupFilter = 0;
        cancelPendingSearchRender();
        lastSearchRenderMs = 0L;
        clearResults();
        notifyResultsChanged();
        progress.setVisibility(VISIBLE);
        statusText.setText(statusText.getContext().getString(R.string.source_search,
                sources.size(),
                skippedDead > 0 ?
                        statusText.getContext().getString(R.string.search_skipped, skippedDead) : ""));
        final AtomicInteger done = new AtomicInteger(0);
        final AtomicInteger failed = new AtomicInteger(0);
        final AtomicBoolean searchDone = new AtomicBoolean(false);
        final long deadlineMs = System.currentTimeMillis() + SEARCH_TOTAL_TIMEOUT_MS;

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

        for (BookSource src : fanout) {
            final boolean freeSource = tierBySource.getOrDefault(
                    src.bookSourceUrl, SearchRanker.TIER_FREE) == SearchRanker.TIER_FREE;
            App.searchIo().execute(() -> {

                boolean skip = token != searchToken
                        || System.currentTimeMillis() > deadlineMs;
                List<SearchBook> found = null;
                if (!skip) {
                    try {
                        found = SourceEngine.search(src, keyword, deadlineMs);
                    } catch (Exception e) {
                        failed.incrementAndGet();
                    }
                }
                List<SearchBook> finalFound = found;
                App.onMain(() -> {
                    if (token != searchToken || mode != Mode.SEARCH) return;
                    int finished = done.incrementAndGet();
                    if (freeSource) freeDone.incrementAndGet();
                    if (!searchDone.get() && finalFound != null && !finalFound.isEmpty()
                            && addUniqueResults(finalFound) > 0) {

                        requestSearchRender(token, keyword, tierLookup);
                    }
                    if (finished >= sources.size()) {
                        if (searchDone.compareAndSet(false, true)) {
                            finishSearch(token, sources.size(), failed.get(), 0);
                        }
                    } else if (!searchDone.get()
                            && freeTotal > 0 && freeDone.get() >= freeTotal
                            && hasExactMatch(keyword)) {

                        if (searchDone.compareAndSet(false, true)) {
                            finishSearch(token, sources.size(), failed.get(),
                                    Math.max(0, sources.size() - finished));
                        }
                    } else if (!searchDone.get()) {
                        statusText.setText(statusText.getContext().getString(R.string.source_found,
                                results.size()));
                    }
                });
            });
        }

        App.mainHandler().postDelayed(() -> {
            if (token != searchToken || mode != Mode.SEARCH) return;
            if (searchDone.compareAndSet(false, true)) {
                int pending = Math.max(0, sources.size() - done.get());
                finishSearch(token, sources.size(), failed.get(), pending);
            }
        }, SEARCH_TOTAL_TIMEOUT_MS);
    }

    private boolean hasExactMatch(String keyword) {
        for (SearchBook b : results) {
            if (SearchRanker.rankOf(b, keyword) == SearchRanker.RANK_NAME_EXACT) {
                return true;
            }
        }
        return false;
    }

    private void finishSearch(int token, int total, int failedCount, int pendingCount) {
        if (token != searchToken || mode != Mode.SEARCH) return;
        cancelPendingSearchRender();
        progress.setVisibility(GONE);
        if (!results.isEmpty()) {

            SearchRanker.sortForSearch(results, searchKeyword, searchTierLookup);

            SourceStats.demoteUnhealthy(results, searchStats);
            applySearchGrouping();
            notifyResultsChanged();
        }
        if (results.isEmpty()) {
            statusText.setVisibility(VISIBLE);
            if (failedCount >= total) {
                statusText.setText("所有书源都搜索失败，检查网络或书源可用性");
            } else if (pendingCount > 0) {
                statusText.setText("搜索超时，没有搜到相关书籍，换个关键词试试");
            } else {
                statusText.setText("没有搜到相关书籍，换个关键词试试");
            }
        } else {
            StringBuilder sb = new StringBuilder();
            if (pendingCount > 0) {
                sb.append(pendingCount).append(" 个书源超时未响应");
            }
            if (failedCount > 0) {
                if (sb.length() > 0) {
                    sb.append(" · ");
                }
                sb.append(failedCount).append(" 个书源失败");
            }
            statusText.setText(sb.toString());
            statusText.setVisibility(sb.length() == 0 ? GONE : VISIBLE);
        }
    }

    private void openDetail(SearchBook b) {
        openResult(getContext(), b);
    }

    public static void openResult(Context ctx, SearchBook b) {
        Intent i = new Intent(ctx, BookDetailActivity.class);
        i.putExtra("sourceUrl", b.sourceUrl);
        i.putExtra("bookUrl", b.bookUrl);
        i.putExtra("name", b.name);
        i.putExtra("author", b.author);
        i.putExtra("coverUrl", b.coverUrl);
        i.putExtra("intro", b.intro);
        i.putExtra("lastChapter", b.lastChapter);

        i.putExtra("sourceType", b.sourceType);
        ctx.startActivity(i);
    }

    private class ResultAdapter extends BaseAdapter {
        private final Context ctx;

        ResultAdapter(Context ctx) { this.ctx = ctx; }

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
                t.setText(h.comic ? "漫画" : "书本");
                return t;
            }
            LinearLayout row;
            TextView name, meta, last;
            if (convertView == null) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Widgets.cardBg(ctx, Design.surface));
                int p = Dimen.dp(ctx, 14);
                row.setPadding(p, p, p, p);
                AbsListViewMargin.wrap(row);

                CoverView cover = new CoverView(ctx);
                cover.setTag("cover");
                row.addView(cover, new LinearLayout.LayoutParams(Dimen.dp(ctx, 48), Dimen.dp(ctx, 64)));

                LinearLayout texts = new LinearLayout(ctx);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), 0, 0, 0);

                LinearLayout nameRow = new LinearLayout(ctx);
                nameRow.setOrientation(LinearLayout.HORIZONTAL);
                nameRow.setGravity(Gravity.CENTER_VERTICAL);
                name = Widgets.text(ctx, "", Design.TEXT_BODY + 1f, Design.textPrimary, true);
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

            android.view.ViewGroup.LayoutParams clp = cover.getLayoutParams();
            int cw = Dimen.dp(ctx, comic ? 54 : 45);
            int ch = Dimen.dp(ctx, comic ? 72 : 60);
            if (clp.width != cw || clp.height != ch) {
                clp.width = cw;
                clp.height = ch;
                cover.setLayoutParams(clp);
            }
            com.taotao.wanxiang.data.Book tmp = new com.taotao.wanxiang.data.Book();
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

            if (b.healthDemoted) {
                if (m.length() > 0) m.append(" · ");
                m.append("近期多次失败");
            }
            meta.setText(m.toString());

            String lastText = ComicLabels.latestLine(comic, b.lastChapter);
            if (lastText.isEmpty() && comic && b.kind != null && !b.kind.trim().isEmpty()) {
                lastText = b.kind.trim();
            }
            last.setText(lastText);
            return row;
        }
    }

    private static class AbsListViewMargin {
        static void wrap(LinearLayout row) {
            row.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }
}
