package com.taotao.wanxiang.video;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.taotao.wanxiang.MainActivity;
import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.GlassDialog;
import com.taotao.wanxiang.ui.Icons;
import com.taotao.wanxiang.ui.PageView;
import com.taotao.wanxiang.ui.PaneLayout;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.AdaptiveLayout;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.Prefs;

import com.taotao.wanxiang.util.UiCopy;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class VideoHomePage extends PageView {

    private static final String PREF_CURRENT_SITE = "video_current_site";
    private static final int MODE_CATEGORY = 1;
    private static final int MODE_SEARCH = 2;

    private final VideoRepository repository;
    private final List<VideoSite> sites = new ArrayList<>();
    private final List<VodItem> items = new ArrayList<>();
    private final List<CmsCategory> roots = new ArrayList<>();
    private final Set<String> blockedCategoryIds = new HashSet<>();

    private VideoSite currentSite;
    private int mode = MODE_CATEGORY;
    private String currentLeafId = "";
    private String searchKeyword = "";
    private int page = 1;
    private int pageCount = 1;
    private boolean loading;
    private boolean homeLoadedOnce;
    private int loadGeneration;
    private boolean categoriesLoaded;
    private boolean sitesLoaded;
    private String loadedSiteSignature = "";
    private int selectedRoot = -1;
    private String selectedLeafId = "";

    private TextView siteChip;
    private LinearLayout searchBar;
    private EditText searchInput;
    private LinearLayout favoriteSection;
    private LinearLayout favoriteRow;
    private LinearLayout favoriteGroupRow;
    private final List<WatchEntry> allFavorites = new ArrayList<>();
    private java.util.Map<String, String> favoriteGroups =
            new java.util.LinkedHashMap<>();
    private String selectedFavoriteGroup = FavoriteGroups.ALL;
    private LinearLayout parentRow;
    private LinearLayout leafRow;
    private GridView grid;
    private PosterAdapter adapter;
    private FrameLayout stateView;
    private LinearLayout contentRoot;
    private int imeBottomPx;
    private PaneLayout paneLayout;
    private LinearLayout paneRoot;
    private VideoPosterView panePoster;
    private TextView paneEmpty;
    private TextView paneTitle;
    private TextView paneMeta;
    private TextView paneContent;
    private TextView panePlayBtn;
    private TextView paneDetailBtn;
    private String paneSiteKey = "";
    private VodItem paneItem;
    private boolean paneDetailLoaded;
    private int paneGeneration;

    public VideoHomePage(Context context) {
        super(context);
        repository = new VideoRepository(context);
        buildUi(context);
    }

    private void buildUi(Context ctx) {
        contentRoot = new LinearLayout(ctx);
        contentRoot.setOrientation(LinearLayout.VERTICAL);

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);
        header.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH,
                Dimen.dp(ctx, Design.HEADER_BOTTOM));
        header.addView(Widgets.pageTitle(ctx, "影视"));
        siteChip = Widgets.chip(ctx, "选择站点", false);
        siteChip.setMaxWidth(Dimen.dp(ctx, 140));
        siteChip.setContentDescription("选择站点");
        siteChip.setClickable(true);
        siteChip.setFocusable(true);
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chipLp.leftMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        siteChip.setLayoutParams(chipLp);
        siteChip.setOnClickListener(v -> showSitePicker());
        header.addView(siteChip);
        View spacer = new View(ctx);
        header.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        ImageView searchButton = Widgets.headerAction(ctx, Icons.SEARCH, "搜索");
        searchButton.setOnClickListener(v -> toggleSearch(true));
        header.addView(searchButton);
        contentRoot.addView(header);

        searchBar = new LinearLayout(ctx);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setPadding(padH, Dimen.dp(ctx, Design.SPACE_SM), padH,
                Dimen.dp(ctx, Design.SPACE_SM));
        searchBar.setVisibility(GONE);
        searchInput = new EditText(ctx);
        searchInput.setHint("搜索影片");
        searchInput.setSingleLine(true);
        searchInput.setTextSize(Design.TEXT_BODY);
        searchInput.setTextColor(Design.textPrimary);
        searchInput.setHintTextColor(Design.textTertiary);
        searchInput.setBackground(Widgets.roundedBg(Design.surfaceAlt, Design.RADIUS_PILL, ctx));
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                runSearch();
                return true;
            }
            return false;
        });
        int inputPad = Dimen.dp(ctx, Design.SPACE_PAGE);
        searchInput.setPadding(inputPad, Dimen.dp(ctx, Design.SPACE_SM), inputPad,
                Dimen.dp(ctx, Design.SPACE_SM));
        searchBar.addView(searchInput, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView searchBtn = Widgets.primaryButton(ctx, "搜索");
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btnLp.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
        searchBtn.setLayoutParams(btnLp);
        searchBtn.setOnClickListener(v -> runSearch());
        searchBar.addView(searchBtn);
        TextView cancelBtn = Widgets.ghostButton(ctx, "取消");
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cancelLp.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
        cancelBtn.setLayoutParams(cancelLp);
        cancelBtn.setOnClickListener(v -> toggleSearch(false));
        searchBar.addView(cancelBtn);
        contentRoot.addView(searchBar);

        favoriteSection = buildStripSection(ctx, "我的收藏");
        favoriteRow = stripRowOf(favoriteSection);
        favoriteGroupRow = chipRow(ctx);
        favoriteSection.addView(wrapScroll(ctx, favoriteGroupRow), 1);
        contentRoot.addView(favoriteSection);

        parentRow = chipRow(ctx);
        contentRoot.addView(wrapScroll(ctx, parentRow));
        leafRow = chipRow(ctx);
        contentRoot.addView(wrapScroll(ctx, leafRow));

        FrameLayout body = new FrameLayout(ctx);
        contentRoot.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        grid = new GridView(ctx);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(Dimen.dp(ctx, AdaptiveLayout.COVER_CELL_DP));
        grid.setHorizontalSpacing(Dimen.dp(ctx, Design.SPACE_ITEM));
        grid.setVerticalSpacing(Dimen.dp(ctx, Design.SPACE_SECTION));
        grid.setPadding(padH, Dimen.dp(ctx, Design.SPACE_ITEM), padH,
                Dimen.dp(ctx, Design.SPACE_SECTION));
        grid.setClipToPadding(false);
        grid.setSelector(android.R.color.transparent);
        adapter = new PosterAdapter(ctx);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= items.size() || currentSite == null) {
                return;
            }
            VodItem item = items.get(position);
            VideoItemCache.put(currentSite.siteKey(), item);
            if (paneLayout != null && paneLayout.isTwoPane()) {
                selectVideo(currentSite.siteKey(), item);
            } else {
                openDetail(currentSite.siteKey(), item);
            }
        });
        grid.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
            }

            @Override
            public void onScroll(AbsListView view, int firstVisibleItem,
                                 int visibleItemCount, int totalItemCount) {
                if (loading) {
                    return;
                }
                if (page >= pageCount) {
                    return;
                }
                if (firstVisibleItem + visibleItemCount >= totalItemCount - 6
                        && totalItemCount > 0) {
                    loadNextPage();
                }
            }
        });
        body.addView(grid, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        stateView = new FrameLayout(ctx);
        stateView.setClickable(true);
        stateView.setVisibility(GONE);
        body.addView(stateView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setOnApplyWindowInsetsListener((v, insets) -> {
            int ime = 0;
            if (Build.VERSION.SDK_INT >= 30) {
                ime = insets.getInsets(WindowInsets.Type.ime()).bottom;
            }
            if (ime != imeBottomPx) {
                imeBottomPx = ime;
                applyContentPadding();
            }
            return insets;
        });
        paneLayout = new PaneLayout(ctx, contentRoot, buildDetailPane(ctx));
        paneLayout.setOnTwoPaneChanged(() -> {
            if (paneLayout.isTwoPane() && paneItem != null
                    && !paneDetailLoaded) {
                loadPaneDetail();
            }
        });
        addView(paneLayout, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
        restorePaneSelection();
    }

    private View buildDetailPane(Context ctx) {
        ScrollView scroll = new ScrollView(ctx);
        scroll.setClipToPadding(false);
        paneRoot = new LinearLayout(ctx);
        paneRoot.setOrientation(LinearLayout.VERTICAL);
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);
        paneRoot.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH,
                Dimen.dp(ctx, Design.SPACE_SECTION));
        scroll.addView(paneRoot, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        paneEmpty = Widgets.text(ctx, "选择一部影片", Design.TEXT_BODY,
                Design.textSecondary, false);
        paneEmpty.setGravity(Gravity.CENTER);
        paneRoot.addView(paneEmpty);
        panePoster = new VideoPosterView(ctx);
        LinearLayout.LayoutParams posterLp = new LinearLayout.LayoutParams(
                Dimen.dp(ctx, 180), Dimen.dp(ctx, 240));
        posterLp.gravity = Gravity.CENTER_HORIZONTAL;
        paneRoot.addView(panePoster, posterLp);
        paneTitle = Widgets.text(ctx, "", Design.TEXT_HEADING,
                Design.textPrimary, true);
        paneTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        paneRoot.addView(paneTitle, titleLp);
        paneMeta = Widgets.text(ctx, "", Design.TEXT_SUB,
                Design.textSecondary, false);
        paneMeta.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        metaLp.topMargin = Dimen.dp(ctx, Design.SPACE_XS);
        paneRoot.addView(paneMeta, metaLp);
        paneContent = Widgets.text(ctx, "", Design.TEXT_BODY,
                Design.textSecondary, false);
        LinearLayout.LayoutParams contentLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        contentLp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        paneRoot.addView(paneContent, contentLp);
        panePlayBtn = Widgets.primaryButton(ctx, "播放");
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        playLp.topMargin = Dimen.dp(ctx, Design.SPACE_SECTION);
        panePlayBtn.setLayoutParams(playLp);
        panePlayBtn.setOnClickListener(v -> {
            if (paneItem != null) openPlayer(paneSiteKey, paneItem.id);
        });
        paneRoot.addView(panePlayBtn);
        paneDetailBtn = Widgets.ghostButton(ctx, "详情");
        LinearLayout.LayoutParams detailLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        detailLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
        paneDetailBtn.setLayoutParams(detailLp);
        paneDetailBtn.setOnClickListener(v -> {
            if (paneItem != null) openDetail(paneSiteKey, paneItem);
        });
        paneRoot.addView(paneDetailBtn);
        refreshDetailPane();
        return scroll;
    }

    private void selectVideo(String siteKey, VodItem item) {
        if (siteKey == null || item == null) return;
        paneSiteKey = siteKey;
        paneItem = item;
        paneDetailLoaded = false;
        Prefs.putString(getContext(), "video_pane_site", siteKey);
        Prefs.putString(getContext(), "video_pane_id", item.id);
        Prefs.putString(getContext(), "video_pane_name", item.name);
        Prefs.putString(getContext(), "video_pane_pic", item.pic);
        refreshDetailPane();
        loadPaneDetail();
    }

    private void restorePaneSelection() {
        String siteKey = Prefs.getString(getContext(), "video_pane_site", "");
        String vodId = Prefs.getString(getContext(), "video_pane_id", "");
        if (siteKey == null || siteKey.isEmpty()
                || vodId == null || vodId.isEmpty()) {
            return;
        }
        VodItem item = new VodItem();
        item.id = vodId;
        item.name = Prefs.getString(getContext(), "video_pane_name", "");
        item.pic = Prefs.getString(getContext(), "video_pane_pic", "");
        paneSiteKey = siteKey;
        paneItem = item;
        paneDetailLoaded = false;
        refreshDetailPane();
    }

    private void refreshDetailPane() {
        if (paneRoot == null) return;
        boolean has = paneItem != null;
        paneEmpty.setVisibility(has ? GONE : VISIBLE);
        panePoster.setVisibility(has ? VISIBLE : GONE);
        paneTitle.setVisibility(has ? VISIBLE : GONE);
        paneMeta.setVisibility(has ? VISIBLE : GONE);
        paneContent.setVisibility(has ? VISIBLE : GONE);
        panePlayBtn.setVisibility(has ? VISIBLE : GONE);
        paneDetailBtn.setVisibility(has ? VISIBLE : GONE);
        if (!has) return;
        panePoster.setPoster(paneItem.pic, paneItem.name);
        paneTitle.setText(paneItem.name == null ? "" : paneItem.name);
        String meta = paneItem.metaLine();
        if (paneItem.remarks != null && !paneItem.remarks.isEmpty()) {
            meta = meta.isEmpty() ? paneItem.remarks
                    : meta + " · " + paneItem.remarks;
        }
        paneMeta.setText(meta);
        paneMeta.setVisibility(meta.isEmpty() ? GONE : VISIBLE);
        StringBuilder body = new StringBuilder();
        if (paneItem.actor != null && !paneItem.actor.trim().isEmpty()) {
            body.append(paneItem.actor.trim());
        }
        if (paneItem.content != null && !paneItem.content.trim().isEmpty()) {
            if (body.length() > 0) body.append("\n\n");
            body.append(paneItem.content.trim());
        }
        paneContent.setText(body.toString());
        paneContent.setVisibility(body.length() == 0 ? GONE : VISIBLE);
    }

    private void loadPaneDetail() {
        if (paneItem == null || paneSiteKey.isEmpty()) return;
        final int generation = ++paneGeneration;
        final String siteKey = paneSiteKey;
        final String vodId = paneItem.id;
        App.io().execute(() -> {
            VideoSite site = repository.dao().getSite(siteKey);
            if (site == null) return;
            try {
                VodItem detail = repository.client().detail(site, vodId);
                App.onMain(() -> {
                    if (generation != paneGeneration || paneItem == null
                            || !vodId.equals(paneItem.id)) {
                        return;
                    }
                    paneItem = detail;
                    paneDetailLoaded = true;
                    VideoItemCache.put(siteKey, detail);
                    refreshDetailPane();
                });
            } catch (Exception ignored) {
            }
        });
    }

    private LinearLayout buildStripSection(Context ctx, String title) {
        LinearLayout section = new LinearLayout(ctx);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setVisibility(GONE);
        TextView titleView = Widgets.sectionTitle(ctx, title);
        titleView.setPadding(Dimen.dp(ctx, Design.SPACE_PAGE), Dimen.dp(ctx, Design.SPACE_SM),
                Dimen.dp(ctx, Design.SPACE_PAGE), 0);
        section.addView(titleView);
        HorizontalScrollView scroll = new HorizontalScrollView(ctx);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Dimen.dp(ctx, Design.SPACE_PAGE), Dimen.dp(ctx, Design.SPACE_SM),
                Dimen.dp(ctx, Design.SPACE_PAGE), Dimen.dp(ctx, Design.SPACE_SM));
        scroll.addView(row, new HorizontalScrollView.LayoutParams(
                HorizontalScrollView.LayoutParams.WRAP_CONTENT,
                HorizontalScrollView.LayoutParams.WRAP_CONTENT));
        section.addView(scroll);
        section.setTag(row);
        return section;
    }

    private LinearLayout stripRowOf(LinearLayout section) {
        return (LinearLayout) section.getTag();
    }

    private LinearLayout chipRow(Context ctx) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(Dimen.dp(ctx, Design.SPACE_PAGE), Dimen.dp(ctx, Design.SPACE_SM),
                Dimen.dp(ctx, Design.SPACE_PAGE), Dimen.dp(ctx, Design.SPACE_SM));
        return row;
    }

    private HorizontalScrollView wrapScroll(Context ctx, LinearLayout row) {
        HorizontalScrollView scroll = new HorizontalScrollView(ctx);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row, new HorizontalScrollView.LayoutParams(
                HorizontalScrollView.LayoutParams.WRAP_CONTENT,
                HorizontalScrollView.LayoutParams.WRAP_CONTENT));
        return scroll;
    }


    @Override
    public void onShown() {
        super.onShown();
        if (!sitesLoaded) {
            sitesLoaded = true;
            showLoading();
            App.io().execute(() -> {
                repository.removeBuiltinOnce();
                List<VideoSite> fresh = repository.sites();
                App.onMain(() -> {
                    refreshStrips();
                    reloadSites(fresh);
                });
            });
            return;
        }
        refreshStrips();
        App.io().execute(() -> {
            repository.removeBuiltinOnce();
            List<VideoSite> fresh = repository.sites();
            App.onMain(() -> {
                if (BuiltinRemovalLogic.shouldReloadSites(loadedSiteSignature, fresh,
                        currentSite == null)) {
                    reloadSites(fresh);
                } else if (currentSite != null && items.isEmpty() && !loading
                        && mode != MODE_SEARCH && !homeLoadedOnce) {
                    loadHome();
                }
            });
        });
    }

    @Override
    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        super.onInsetsChanged(topInsetPx, bottomSpacePx);
        applyContentPadding();
    }

    private void applyContentPadding() {
        contentRoot.setPadding(0, topInset, 0, bottomSpace + imeBottomPx
                + Dimen.dp(getContext(), Design.BOTTOM_CLEARANCE));
        if (paneRoot != null) {
            paneRoot.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    topInset + Dimen.dp(getContext(), Design.HEADER_TOP),
                    Dimen.dp(getContext(), Design.SPACE_PAGE),
                    bottomSpace + imeBottomPx);
        }
    }

    private void reloadSites(List<VideoSite> fresh) {
        VideoItemCache.clear();
        sites.clear();
        sites.addAll(fresh);
        loadedSiteSignature = BuiltinRemovalLogic.siteSignature(sites);
        currentSite = pickCurrentSite();
        updateSiteChip();
        if (currentSite == null) {
            items.clear();
            adapter.notifyDataSetChanged();
            showNoSites();
            return;
        }
        loadHome();
    }

    private VideoSite pickCurrentSite() {
        String savedKey = Prefs.getString(getContext(), PREF_CURRENT_SITE, "");
        VideoSite firstEnabled = null;
        for (VideoSite site : sites) {
            if (!site.enabled || !site.isCms()) {
                continue;
            }
            if (site.siteKey().equals(savedKey)
                    && site.httpsState != VideoSite.HTTPS_DROPPED) {
                return site;
            }
            if (firstEnabled == null && site.httpsState != VideoSite.HTTPS_DROPPED) {
                firstEnabled = site;
            }
        }
        if (firstEnabled != null) {
            return firstEnabled;
        }
        for (VideoSite site : sites) {
            if (site.enabled && site.isCms()) {
                return site;
            }
        }
        return null;
    }

    private void updateSiteChip() {
        siteChip.setText(currentSite == null ? "选择站点" : currentSite.displayName());
    }

    private void loadHome() {
        if (currentSite == null) {
            return;
        }
        homeLoadedOnce = true;
        mode = MODE_CATEGORY;
        currentLeafId = "";
        page = 1;
        pageCount = 1;
        selectedRoot = -1;
        selectedLeafId = "";
        categoriesLoaded = false;
        loading = true;
        showLoading();
        final VideoSite site = currentSite;
        final int gen = ++loadGeneration;
        App.io().execute(() -> {
            try {
                CmsResult home = repository.client().home(site);
                CmsResult list = null;
                try {
                    list = repository.client().listByCategory(site, "", 1);
                } catch (VideoException listError) {
                    if (home.items.isEmpty()) {
                        throw listError;
                    }
                }
                final CmsResult listResult = list;
                App.onMain(() -> {
                    if (gen != loadGeneration || site != currentSite) {
                        return;
                    }
                    loading = false;
                    List<CmsCategory> tree = CmsCategory.buildTree(home.categories);
                    blockedCategoryIds.clear();
                    blockedCategoryIds.addAll(CmsCategory.blockedIds(tree));
                    roots.clear();
                    roots.addAll(CmsCategory.filterBlocked(
                            CmsCategory.filterByWhitelist(tree, site.categories)));
                    categoriesLoaded = true;
                    rebuildCategoryChips();
                    items.clear();
                    if (listResult != null) {
                        items.addAll(CmsCategory.filterBlockedItems(
                                listResult.items, blockedCategoryIds));
                        page = listResult.page;
                        pageCount = listResult.pageCount;
                    } else {
                        items.addAll(CmsCategory.filterBlockedItems(
                                home.items, blockedCategoryIds));
                        page = 1;
                        pageCount = 1;
                    }
                    adapter.notifyDataSetChanged();
                    hideState();
                    if (items.isEmpty()) {
                        showEmpty("暂无内容", null);
                    }
                });
            } catch (VideoException e) {
                App.onMain(() -> {
                    if (gen != loadGeneration || site != currentSite) {
                        return;
                    }
                    loading = false;
                    showError(e);
                });
            } catch (Exception e) {
                App.onMain(() -> {
                    if (gen == loadGeneration && site == currentSite) {
                        loading = false;
                        showError(new VideoException(VideoException.Kind.NETWORK,
                                UiCopy.fail("加载", e)));
                    }
                });
            }
        });
    }

    private void loadCategory(String leafId, int targetPage, boolean append) {
        if (currentSite == null) {
            return;
        }
        mode = MODE_CATEGORY;
        currentLeafId = leafId;
        loading = true;
        if (!append) {
            showLoading();
        }
        final VideoSite site = currentSite;
        final int gen = ++loadGeneration;
        App.io().execute(() -> {
            try {
                CmsResult result = repository.client().listByCategory(site, leafId, targetPage);
                App.onMain(() -> {
                    if (gen != loadGeneration || site != currentSite
                            || mode != MODE_CATEGORY
                            || !leafId.equals(currentLeafId)) {
                        return;
                    }
                    loading = false;
                    page = result.page;
                    pageCount = result.pageCount;
                    List<VodItem> visible = CmsCategory.filterBlockedItems(
                            result.items, blockedCategoryIds);
                    if (append) {
                        items.addAll(visible);
                    } else {
                        items.clear();
                        items.addAll(visible);
                    }
                    adapter.notifyDataSetChanged();
                    hideState();
                    if (items.isEmpty()) {
                        showEmpty("暂无内容", null);
                    }
                });
            } catch (VideoException e) {
                App.onMain(() -> {
                    if (gen != loadGeneration || site != currentSite) {
                        return;
                    }
                    loading = false;
                    if (append && !items.isEmpty()) {
                        Widgets.toast(getContext(),
                                UiCopy.fail("加载", e));
                    } else {
                        showError(e);
                    }
                });
            }
        });
    }

    private void loadNextPage() {
        if (mode == MODE_CATEGORY) {
            loadCategory(currentLeafId, page + 1, true);
        } else if (mode == MODE_SEARCH) {
            runSearchPage(page + 1, true);
        }
    }

    private void rebuildCategoryChips() {
        Context ctx = getContext();
        parentRow.removeAllViews();
        leafRow.removeAllViews();
        addChip(parentRow, "全部", selectedRoot == -1, v -> {
            selectedRoot = -1;
            selectedLeafId = "";
            rebuildCategoryChips();
            loadCategory("", 1, false);
        });
        for (int i = 0; i < roots.size(); i++) {
            CmsCategory root = roots.get(i);
            final int index = i;
            addChip(parentRow, root.name, selectedRoot == i, v -> selectRoot(index));
        }
        if (selectedRoot >= 0 && selectedRoot < roots.size()) {
            CmsCategory root = roots.get(selectedRoot);
            if (!root.children.isEmpty()) {
                for (CmsCategory leaf : root.children) {
                    addChip(leafRow, leaf.name, leaf.id.equals(selectedLeafId),
                            v -> selectLeaf(leaf.id));
                }
            }
        }
        leafRow.setVisibility(leafRow.getChildCount() > 0 ? VISIBLE : GONE);
    }

    private void addChip(LinearLayout row, String text, boolean selected,
                         View.OnClickListener listener) {
        Context ctx = getContext();
        TextView chip = Widgets.chip(ctx, text, selected);
        chip.setClickable(true);
        chip.setFocusable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Dimen.dp(ctx, Design.SPACE_SM);
        chip.setLayoutParams(lp);
        chip.setOnClickListener(listener);
        row.addView(chip);
    }

    private void selectRoot(int index) {
        selectedRoot = index;
        CmsCategory root = roots.get(index);
        if (root.children.isEmpty()) {
            selectLeaf(root.id);
            return;
        }
        selectLeaf(root.children.get(0).id);
    }

    private void selectLeaf(String leafId) {
        selectedLeafId = leafId;
        rebuildCategoryChips();
        loadCategory(leafId, 1, false);
    }

    private void toggleSearch(boolean show) {
        searchBar.setVisibility(show ? VISIBLE : GONE);
        if (show) {
            searchInput.requestFocus();
            searchInput.post(() -> {
                InputMethodManager imm = (InputMethodManager) getContext()
                        .getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
                }
            });
        } else if (mode == MODE_SEARCH) {
            loadCategory(currentLeafId, 1, false);
        }
    }

    private void runSearch() {
        String keyword = searchInput.getText() == null
                ? "" : searchInput.getText().toString().trim();
        if (keyword.isEmpty()) {
            return;
        }
        if (currentSite == null) {
            Widgets.toast(getContext(), "暂无可用影视站点");
            return;
        }
        if (!currentSite.searchable || currentSite.searchSupported == 0) {
            Widgets.toast(getContext(), "该站不支持搜索");
            return;
        }
        searchKeyword = keyword;
        runSearchPage(1, false);
    }

    private void runSearchPage(int targetPage, boolean append) {
        mode = MODE_SEARCH;
        loading = true;
        if (!append) {
            showLoading();
        }
        final VideoSite site = currentSite;
        final String keyword = searchKeyword;
        final int gen = ++loadGeneration;
        App.io().execute(() -> {
            try {
                CmsResult result = repository.client().search(site, keyword, targetPage);
                if (site.searchSupported != 1) {
                    site.searchSupported = 1;
                    repository.dao().updateSearchSupported(site);
                }
                App.onMain(() -> {
                    if (gen != loadGeneration || site != currentSite
                            || mode != MODE_SEARCH
                            || !keyword.equals(searchKeyword)) {
                        return;
                    }
                    loading = false;
                    page = result.page;
                    pageCount = result.pageCount;
                    Set<String> blocked = new HashSet<>(blockedCategoryIds);
                    blocked.addAll(CmsCategory.blockedIds(
                            CmsCategory.buildTree(result.categories)));
                    List<VodItem> visible = CmsCategory.filterBlockedItems(
                            result.items, blocked);
                    if (append) {
                        items.addAll(visible);
                    } else {
                        items.clear();
                        items.addAll(visible);
                    }
                    adapter.notifyDataSetChanged();
                    hideState();
                    if (items.isEmpty()) {
                        showEmpty("没有找到相关影片", "换个关键词试试");
                    }
                });
            } catch (VideoException e) {
                if (e.kind == VideoException.Kind.UNSUPPORTED) {
                    site.searchSupported = 0;
                    repository.dao().updateSearchSupported(site);
                }
                App.onMain(() -> {
                    if (gen != loadGeneration || site != currentSite) {
                        return;
                    }
                    loading = false;
                    if (e.kind == VideoException.Kind.UNSUPPORTED) {
                        Widgets.toast(getContext(), "该站不支持搜索");
                        toggleSearch(false);
                    } else if (append && !items.isEmpty()) {
                        Widgets.toast(getContext(),
                                UiCopy.fail("加载", e));
                    } else {
                        showError(e);
                    }
                });
            }
        });
    }

    private void refreshStrips() {
        App.io().execute(() -> {
            List<WatchEntry> favorites = repository.dao().listFavorites();
            java.util.Map<String, String> groups = FavoriteGroups.parse(
                    Prefs.getString(getContext(), FavoriteGroups.PREF_KEY, ""));
            java.util.Set<String> liveKeys = new java.util.HashSet<>();
            for (WatchEntry e : favorites) {
                liveKeys.add(FavoriteGroups.keyOf(e.siteKey, e.vodId));
            }
            java.util.Map<String, String> pruned =
                    FavoriteGroups.prune(groups, liveKeys);
            if (pruned.size() != groups.size()) {
                Prefs.putString(getContext(), FavoriteGroups.PREF_KEY,
                        FavoriteGroups.encode(pruned));
            }
            final java.util.Map<String, String> finalGroups = pruned;
            App.onMain(() -> {
                allFavorites.clear();
                allFavorites.addAll(favorites);
                favoriteGroups = finalGroups;
                renderFavorites();
            });
        });
    }

    private void renderFavorites() {
        List<String> names = FavoriteGroups.groupNames(favoriteGroups);
        if (!FavoriteGroups.ALL.equals(selectedFavoriteGroup)
                && !FavoriteGroups.UNGROUPED.equals(selectedFavoriteGroup)
                && !names.contains(selectedFavoriteGroup)) {
            selectedFavoriteGroup = FavoriteGroups.ALL;
        }
        favoriteGroupRow.removeAllViews();
        boolean showGroups = !names.isEmpty() && !allFavorites.isEmpty();
        favoriteGroupRow.setVisibility(showGroups ? VISIBLE : GONE);
        if (showGroups) {
            addChip(favoriteGroupRow, FavoriteGroups.ALL,
                    FavoriteGroups.ALL.equals(selectedFavoriteGroup), v -> {
                        selectedFavoriteGroup = FavoriteGroups.ALL;
                        renderFavorites();
                    });
            for (String name : names) {
                addChip(favoriteGroupRow, name, name.equals(selectedFavoriteGroup), v -> {
                    selectedFavoriteGroup = name;
                    renderFavorites();
                });
            }
            boolean hasUngrouped = false;
            for (WatchEntry e : allFavorites) {
                if (FavoriteGroups.groupOf(favoriteGroups, e.siteKey, e.vodId).isEmpty()) {
                    hasUngrouped = true;
                    break;
                }
            }
            if (hasUngrouped) {
                addChip(favoriteGroupRow, FavoriteGroups.UNGROUPED,
                        FavoriteGroups.UNGROUPED.equals(selectedFavoriteGroup), v -> {
                            selectedFavoriteGroup = FavoriteGroups.UNGROUPED;
                            renderFavorites();
                        });
            }
        }
        List<WatchEntry> shown = new ArrayList<>();
        for (WatchEntry e : allFavorites) {
            if (FavoriteGroups.matches(selectedFavoriteGroup,
                    FavoriteGroups.groupOf(favoriteGroups, e.siteKey, e.vodId))) {
                shown.add(e);
            }
        }
        fillStrip(favoriteSection, favoriteRow, shown, false);
        if (!shown.isEmpty()) {
            favoriteSection.setVisibility(VISIBLE);
        }
    }

    private void showFavoriteGroupDialog(WatchEntry entry) {
        Context ctx = getContext();
        List<String> names = FavoriteGroups.groupNames(favoriteGroups);
        List<String> items = new ArrayList<>();
        items.add(FavoriteGroups.UNGROUPED);
        items.addAll(names);
        items.add("新建分组");
        new GlassDialog.Builder(ctx)
                .title("移入分组")
                .items(items.toArray(new String[0]), which -> {
                    if (which == items.size() - 1) {
                        showNewFavoriteGroupDialog(entry);
                    } else {
                        assignFavoriteGroup(entry,
                                which == 0 ? "" : names.get(which - 1));
                    }
                })
                .show();
    }

    private void showNewFavoriteGroupDialog(WatchEntry entry) {
        Context ctx = getContext();
        EditText input = new EditText(ctx);
        input.setHint("分组名");
        input.setSingleLine(true);
        input.setTextSize(Design.TEXT_BODY);
        input.setTextColor(Design.textPrimary);
        input.setHintTextColor(Design.textTertiary);
        input.setBackground(Widgets.roundedBg(Design.surfaceAlt,
                Design.RADIUS_BUTTON, ctx));
        int pad = Dimen.dp(ctx, Design.SPACE_ITEM);
        input.setPadding(pad, pad, pad, pad);
        new GlassDialog.Builder(ctx)
                .title("新建分组")
                .content(input)
                .negative("取消", null)
                .positive("保存", () -> {
                    String name = FavoriteGroups.cleanName(
                            input.getText() == null ? "" : input.getText().toString());
                    if (name.isEmpty()) {
                        Widgets.toast(ctx, "分组名无效");
                        return;
                    }
                    if (!FavoriteGroups.canAddGroup(favoriteGroups, name)) {
                        Widgets.toast(ctx, "分组已达上限");
                        return;
                    }
                    assignFavoriteGroup(entry, name);
                })
                .show();
    }

    private void assignFavoriteGroup(WatchEntry entry, String group) {
        String key = FavoriteGroups.keyOf(entry.siteKey, entry.vodId);
        if (group == null || group.isEmpty()) {
            favoriteGroups.remove(key);
        } else {
            favoriteGroups.put(key, group);
        }
        Prefs.putString(getContext(), FavoriteGroups.PREF_KEY,
                FavoriteGroups.encode(favoriteGroups));
        renderFavorites();
    }

    private void fillStrip(LinearLayout section, LinearLayout row,
                           List<WatchEntry> entries, boolean history) {
        Context ctx = getContext();
        row.removeAllViews();
        section.setVisibility(entries.isEmpty() ? GONE : VISIBLE);
        for (WatchEntry entry : entries) {
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            int cardW = Dimen.dp(ctx, 92);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    cardW, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
            card.setLayoutParams(lp);
            VideoPosterView poster = new VideoPosterView(ctx);
            poster.setPoster(entry.pic, entry.name);
            card.addView(poster, new LinearLayout.LayoutParams(cardW, Dimen.dp(ctx, 138)));
            TextView name = Widgets.text(ctx, entry.name, Design.TEXT_META,
                    Design.textPrimary, false);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            nameLp.topMargin = Dimen.dp(ctx, Design.SPACE_XS);
            card.addView(name, nameLp);
            if (history && entry.durationMs > 0) {
                FrameLayout bar = new FrameLayout(ctx);
                bar.setBackground(Widgets.roundedBg(Design.surfaceAlt, 100, ctx));
                LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, Dimen.dp(ctx, 4));
                barLp.topMargin = Dimen.dp(ctx, 3);
                card.addView(bar, barLp);
                View fill = new View(ctx);
                fill.setBackground(Widgets.roundedBg(Design.accent, 100, ctx));
                int fillW = cardW * entry.progressPercent() / 100;
                bar.addView(fill, new FrameLayout.LayoutParams(
                        Math.max(fillW, Dimen.dp(ctx, 6)), FrameLayout.LayoutParams.MATCH_PARENT));
                if (!entry.episodeName.isEmpty()) {
                    TextView ep = Widgets.text(ctx, entry.episodeName, Design.TEXT_CAPTION,
                            Design.textTertiary, false);
                    ep.setSingleLine(true);
                    ep.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    card.addView(ep);
                }
            }
            card.setClickable(true);
            card.setFocusable(true);
            if (!history) {
                card.setOnLongClickListener(v -> {
                    showFavoriteGroupDialog(entry);
                    return true;
                });
            }
            card.setOnClickListener(v -> {
                VodItem item = new VodItem();
                item.id = entry.vodId;
                item.name = entry.name;
                item.pic = entry.pic;
                if (paneLayout != null && paneLayout.isTwoPane()) {
                    selectVideo(entry.siteKey, item);
                } else if (history) {
                    openPlayer(entry.siteKey, entry.vodId);
                } else {
                    openDetail(entry.siteKey, item);
                }
            });
            row.addView(card);
        }
    }

    private void openDetail(String siteKey, VodItem item) {
        Context ctx = getContext();
        if (!(ctx instanceof Activity)) {
            return;
        }
        Intent intent = new Intent(ctx, VideoDetailActivity.class);
        intent.putExtra(VideoDetailActivity.EXTRA_SITE_KEY, siteKey);
        intent.putExtra(VideoDetailActivity.EXTRA_VOD_ID, item.id);
        intent.putExtra(VideoDetailActivity.EXTRA_NAME, item.name);
        intent.putExtra(VideoDetailActivity.EXTRA_PIC, item.pic);
        ctx.startActivity(intent);
    }

    private void openPlayer(String siteKey, String vodId) {
        Context ctx = getContext();
        if (!(ctx instanceof Activity)) {
            return;
        }
        Intent intent = new Intent(ctx, VideoPlayerActivity.class);
        intent.putExtra(VideoPlayerActivity.EXTRA_SITE_KEY, siteKey);
        intent.putExtra(VideoPlayerActivity.EXTRA_VOD_ID, vodId);
        ctx.startActivity(intent);
    }

    private void showSitePicker() {
        Context ctx = getContext();
        if (sites.isEmpty()) {
            openVideoSources();
            return;
        }
        String[] labels = new String[sites.size()];
        int checked = -1;
        for (int i = 0; i < sites.size(); i++) {
            VideoSite site = sites.get(i);
            labels[i] = siteLabel(site);
            if (currentSite != null && site.siteKey().equals(currentSite.siteKey())) {
                checked = i;
            }
        }
        new GlassDialog.Builder(ctx)
                .title("选择站点")
                .singleChoice(labels, checked, index -> {
                    VideoSite site = sites.get(index);
                    if (!site.enabled) {
                        Widgets.toast(ctx, "该站已停用");
                        return;
                    }
                    if (site.httpsState == VideoSite.HTTPS_DROPPED) {
                        site.httpsState = VideoSite.HTTPS_UNKNOWN;
                        site.effectiveApi = "";
                        App.io().execute(() -> repository.dao().updateHttpsState(site));
                    }
                    currentSite = site;
                    Prefs.putString(ctx, PREF_CURRENT_SITE, site.siteKey());
                    updateSiteChip();
                    mode = MODE_CATEGORY;
                    toggleSearch(false);
                    loadHome();
                })
                .show();
    }

    private String siteLabel(VideoSite site) {
        StringBuilder sb = new StringBuilder(site.displayName());
        if (!site.enabled) {
            sb.append(" · 已停用");
        } else if (site.httpsState == VideoSite.HTTPS_DROPPED) {
            sb.append(" · 已丢弃（http）");
        } else if (site.healthStatus == 1 && site.healthMs >= 0) {
            sb.append(" · ").append(site.healthMs).append("ms");
        } else if (site.healthStatus == 2) {
            sb.append(" · 失效");
        }
        if (site.searchSupported == 0 || !site.searchable) {
            sb.append(" · 不支持搜索");
        }
        return sb.toString();
    }

    private void showLoading() {
        stateView.removeAllViews();
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.addView(new ProgressBar(getContext()));
        TextView t = Widgets.text(getContext(), "加载中", Design.TEXT_SUB,
                Design.textSecondary, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
        box.addView(t, lp);
        stateView.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        stateView.setVisibility(VISIBLE);
    }

    private void showEmpty(String main, String sub) {
        stateView.removeAllViews();
        stateView.addView(Widgets.emptyState(getContext(), Icons.TAB_VIDEO, main, sub),
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
        stateView.setVisibility(VISIBLE);
    }

    private void showNoSites() {
        stateView.removeAllViews();
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.addView(Widgets.emptyState(getContext(), Icons.TAB_VIDEO, "暂无可用影视站点",
                "导入影视源后即可浏览与播放", "导入影视源", v -> openVideoSources()),
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
        stateView.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        stateView.setVisibility(VISIBLE);
    }

    private void openVideoSources() {
        getContext().startActivity(new Intent(getContext(), VideoSourcesActivity.class));
    }

    private void showError(VideoException e) {
        stateView.removeAllViews();
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.addView(Widgets.emptyState(getContext(), Icons.INFO, "加载失败",
                com.taotao.wanxiang.util.FriendlyError.of(e), "重试", v -> {
            if (mode == MODE_SEARCH) {
                runSearchPage(1, false);
            } else if (!categoriesLoaded) {
                loadHome();
            } else {
                loadCategory(currentLeafId, 1, false);
            }
        }), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        stateView.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        stateView.setVisibility(VISIBLE);
    }

    private void hideState() {
        stateView.setVisibility(GONE);
    }

    private class PosterAdapter extends BaseAdapter {

        private final Context ctx;

        PosterAdapter(Context ctx) {
            this.ctx = ctx;
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            VodItem item = items.get(position);
            LinearLayout cell;
            VideoPosterView poster;
            TextView name;
            TextView meta;
            if (convertView instanceof LinearLayout) {
                cell = (LinearLayout) convertView;
                poster = (VideoPosterView) cell.getChildAt(0);
                name = (TextView) cell.getChildAt(1);
                meta = (TextView) cell.getChildAt(2);
            } else {
                cell = new LinearLayout(ctx);
                cell.setOrientation(LinearLayout.VERTICAL);
                poster = new VideoPosterView(ctx);
                cell.addView(poster, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
                name = Widgets.text(ctx, "", Design.TEXT_SUB, Design.textPrimary, true);
                name.setIncludeFontPadding(false);
                name.setLineSpacing(0f, 1.15f);
                name.setMinLines(2);
                name.setMaxLines(2);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                nameLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
                cell.addView(name, nameLp);
                meta = Widgets.text(ctx, "", Design.TEXT_CAPTION, Design.textTertiary, false);
                meta.setIncludeFontPadding(false);
                meta.setMinLines(1);
                meta.setSingleLine(true);
                meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams metaLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                metaLp.topMargin = Dimen.dp(ctx, 3);
                cell.addView(meta, metaLp);
            }
            poster.setPoster(item.pic, item.name);
            name.setText(item.name);
            String metaText = item.remarks.isEmpty() ? item.metaLine() : item.remarks;
            meta.setText(metaText);
            return cell;
        }
    }
}
