package com.taotao.reading.video;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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

import com.taotao.reading.MainActivity;
import com.taotao.reading.ui.Design;
import com.taotao.reading.ui.GlassDialog;
import com.taotao.reading.ui.Icons;
import com.taotao.reading.ui.PageView;
import com.taotao.reading.ui.Widgets;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;
import com.taotao.reading.util.Prefs;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class VideoHomePage extends PageView {

    private static final String PREF_CURRENT_SITE = "video_current_site";
    private static final int MODE_CATEGORY = 1;
    private static final int MODE_SEARCH = 2;

    private final VideoRepository repository;
    private final List<VideoSite> sites = new ArrayList<>();
    private final List<VodItem> items = new ArrayList<>();
    private final List<CmsCategory> roots = new ArrayList<>();

    private VideoSite currentSite;
    private int mode = MODE_CATEGORY;
    private String currentLeafId = "";
    private String searchKeyword = "";
    private int page = 1;
    private int pageCount = 1;
    private boolean loading;
    private int loadGeneration;
    private boolean categoriesLoaded;
    private boolean seeded;
    private int selectedRoot = -1;
    private String selectedLeafId = "";

    private TextView siteChip;
    private LinearLayout searchBar;
    private EditText searchInput;
    private LinearLayout continueSection;
    private LinearLayout continueRow;
    private LinearLayout favoriteSection;
    private LinearLayout favoriteRow;
    private LinearLayout parentRow;
    private LinearLayout leafRow;
    private GridView grid;
    private PosterAdapter adapter;
    private FrameLayout stateView;
    private LinearLayout contentRoot;

    public VideoHomePage(Context context) {
        super(context);
        repository = new VideoRepository(context);
        buildUi(context);
    }

    private void buildUi(Context ctx) {
        contentRoot = new LinearLayout(ctx);
        contentRoot.setOrientation(LinearLayout.VERTICAL);
        addView(contentRoot, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);
        header.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH,
                Dimen.dp(ctx, Design.HEADER_BOTTOM));
        header.addView(Widgets.pageTitle(ctx, "影视"));
        siteChip = Widgets.chip(ctx, "选择站点", false);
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
        header.addView(iconButton(ctx, Icons.SEARCH, v -> toggleSearch(true)));
        header.addView(iconButton(ctx, Icons.PLUS, v -> showImportMenu()));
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
        searchInput.setBackground(Widgets.roundedBg(Design.surfaceAlt, Design.RADIUS_BUTTON, ctx));
        int inputPad = Dimen.dp(ctx, Design.SPACE_ITEM);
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

        continueSection = buildStripSection(ctx, "继续观看");
        continueRow = stripRowOf(continueSection);
        contentRoot.addView(continueSection);
        favoriteSection = buildStripSection(ctx, "我的收藏");
        favoriteRow = stripRowOf(favoriteSection);
        contentRoot.addView(favoriteSection);

        parentRow = chipRow(ctx);
        contentRoot.addView(wrapScroll(ctx, parentRow));
        leafRow = chipRow(ctx);
        contentRoot.addView(wrapScroll(ctx, leafRow));

        FrameLayout body = new FrameLayout(ctx);
        contentRoot.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        grid = new GridView(ctx);
        grid.setNumColumns(3);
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
            openDetail(currentSite.siteKey(), item);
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

    private View iconButton(Context ctx, int icon, View.OnClickListener listener) {
        ImageView iv = new ImageView(ctx);
        iv.setImageDrawable(Icons.of(ctx, icon, Design.textPrimary, 24));
        int size = Dimen.dp(ctx, 40);
        iv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        iv.setPadding(Dimen.dp(ctx, 8), Dimen.dp(ctx, 8), Dimen.dp(ctx, 8), Dimen.dp(ctx, 8));
        iv.setBackground(Widgets.glassPillBg(ctx));
        iv.setClickable(true);
        iv.setFocusable(true);
        iv.setOnClickListener(listener);
        return iv;
    }

    @Override
    public void onShown() {
        super.onShown();
        refreshStrips();
        if (!seeded) {
            seeded = true;
            showLoading();
            App.io().execute(() -> {
                repository.ensureSeeded();
                App.onMain(this::reloadSites);
            });
        } else if (currentSite != null && items.isEmpty() && !loading) {
            loadHome();
        }
    }

    @Override
    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        super.onInsetsChanged(topInsetPx, bottomSpacePx);
        contentRoot.setPadding(0, topInsetPx, 0, bottomSpacePx);
    }

    private void reloadSites() {
        VideoItemCache.clear();
        sites.clear();
        sites.addAll(repository.sites());
        currentSite = pickCurrentSite();
        updateSiteChip();
        if (currentSite == null) {
            showEmpty("暂无可用站点", "导入 TVBox 配置后开始");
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
                    roots.clear();
                    roots.addAll(CmsCategory.filterByWhitelist(
                            CmsCategory.buildTree(home.categories), site.categories));
                    categoriesLoaded = true;
                    rebuildCategoryChips();
                    items.clear();
                    if (listResult != null) {
                        items.addAll(listResult.items);
                        page = listResult.page;
                        pageCount = listResult.pageCount;
                    } else {
                        items.addAll(home.items);
                        page = 1;
                        pageCount = 1;
                    }
                    adapter.notifyDataSetChanged();
                    hideState();
                    if (items.isEmpty()) {
                        showEmpty("暂无内容", "");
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
                                e.getMessage() == null ? "加载失败" : e.getMessage()));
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
                    if (append) {
                        items.addAll(result.items);
                    } else {
                        items.clear();
                        items.addAll(result.items);
                    }
                    adapter.notifyDataSetChanged();
                    hideState();
                    if (items.isEmpty()) {
                        showEmpty("暂无内容", "");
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
                                e.getMessage() == null ? "加载失败" : e.getMessage());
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
            Widgets.toast(getContext(), "暂无可用站点");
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
                    if (append) {
                        items.addAll(result.items);
                    } else {
                        items.clear();
                        items.addAll(result.items);
                    }
                    adapter.notifyDataSetChanged();
                    hideState();
                    if (items.isEmpty()) {
                        showEmpty("没有找到相关影片", "");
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
                                e.getMessage() == null ? "加载失败" : e.getMessage());
                    } else {
                        showError(e);
                    }
                });
            }
        });
    }

    private void refreshStrips() {
        App.io().execute(() -> {
            List<WatchEntry> history = repository.dao().listHistory(12);
            List<WatchEntry> favorites = repository.dao().listFavorites();
            App.onMain(() -> {
                fillStrip(continueSection, continueRow, history, true);
                fillStrip(favoriteSection, favoriteRow, favorites, false);
            });
        });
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
                        LinearLayout.LayoutParams.MATCH_PARENT, Dimen.dp(ctx, 3));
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
            card.setOnClickListener(v -> {
                if (history) {
                    openPlayer(entry.siteKey, entry.vodId);
                } else {
                    VodItem item = new VodItem();
                    item.id = entry.vodId;
                    item.name = entry.name;
                    item.pic = entry.pic;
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
            Widgets.toast(ctx, "暂无站点，先导入配置");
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

    private void showImportMenu() {
        Context ctx = getContext();
        new GlassDialog.Builder(ctx)
                .title("影视源")
                .items(new String[]{"导入配置（文件）", "导入配置（链接）", "粘贴导入", "管理站点", "重新检测"},
                        index -> {
                            switch (index) {
                                case 0:
                                    startFileImport();
                                    break;
                                case 1:
                                    showUrlImportDialog();
                                    break;
                                case 2:
                                    showPasteImportDialog();
                                    break;
                                case 3:
                                    showManageDialog();
                                    break;
                                case 4:
                                    recheckSites();
                                    break;
                                default:
                                    break;
                            }
                        })
                .show();
    }

    private void startFileImport() {
        Context ctx = getContext();
        if (!(ctx instanceof Activity)) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/json", "text/plain", "text/*"});
        try {
            ((Activity) ctx).startActivityForResult(intent, MainActivity.REQ_IMPORT_VIDEO);
        } catch (ActivityNotFoundException e) {
            Widgets.toastLong(ctx, "这台设备没有文件选择器，无法打开导入");
        }
    }

    public void handleImportResult(Uri uri) {
        Context ctx = getContext();
        App.io().execute(() -> {
            try {
                String text;
                try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
                    if (in == null) {
                        throw new Exception("无法打开文件");
                    }
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    long total = 0;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > 20 * 1024 * 1024) {
                            throw new Exception("文件过大");
                        }
                        bos.write(buf, 0, n);
                    }
                    text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                }
                VideoRepository.ImportReport report =
                        repository.importFromText("导入配置", "file", text);
                App.onMain(() -> {
                    showImportReport(report);
                    reloadSites();
                });
            } catch (VideoException e) {
                App.onMain(() -> Widgets.toastLong(ctx, "导入失败：" + e.getMessage()));
            } catch (Exception e) {
                App.onMain(() -> Widgets.toastLong(ctx,
                        "导入失败：" + (e.getMessage() == null ? "未知错误" : e.getMessage())));
            }
        });
    }

    private void showUrlImportDialog() {
        Context ctx = getContext();
        EditText input = dialogInput(ctx, "https 配置地址");
        input.setSingleLine(true);
        new GlassDialog.Builder(ctx)
                .title("链接导入")
                .content(input)
                .negative("取消", null)
                .positive("导入", () -> {
                    String url = input.getText() == null ? "" : input.getText().toString();
                    showLoading();
                    App.io().execute(() -> {
                        try {
                            VideoRepository.ImportReport report =
                                    repository.importFromUrl(url);
                            App.onMain(() -> {
                                showImportReport(report);
                                reloadSites();
                            });
                        } catch (VideoException e) {
                            App.onMain(() -> {
                                hideState();
                                Widgets.toastLong(ctx, "导入失败：" + e.getMessage());
                            });
                        }
                    });
                })
                .show();
    }

    private void showPasteImportDialog() {
        Context ctx = getContext();
        EditText input = dialogInput(ctx, "粘贴 TVBox 配置 JSON");
        input.setMinLines(6);
        input.setGravity(Gravity.TOP | Gravity.START);
        new GlassDialog.Builder(ctx)
                .title("粘贴导入")
                .content(input)
                .negative("取消", null)
                .positive("导入", () -> {
                    String text = input.getText() == null ? "" : input.getText().toString();
                    App.io().execute(() -> {
                        try {
                            VideoRepository.ImportReport report =
                                    repository.importFromText("导入配置", "paste", text);
                            App.onMain(() -> {
                                showImportReport(report);
                                reloadSites();
                            });
                        } catch (VideoException e) {
                            App.onMain(() -> Widgets.toastLong(ctx,
                                    "导入失败：" + e.getMessage()));
                        }
                    });
                })
                .show();
    }

    private EditText dialogInput(Context ctx, String hint) {
        EditText input = new EditText(ctx);
        input.setHint(hint);
        input.setTextSize(Design.TEXT_SUB);
        input.setTextColor(Design.textPrimary);
        input.setHintTextColor(Design.textTertiary);
        input.setBackground(Widgets.roundedBg(Design.surfaceAlt, Design.RADIUS_BUTTON, ctx));
        int pad = Dimen.dp(ctx, Design.SPACE_ITEM);
        input.setPadding(pad, pad, pad, pad);
        return input;
    }

    private void showImportReport(VideoRepository.ImportReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append("导入 ").append(report.accepted).append(" 个 CMS 站点");
        if (report.skippedSpider > 0) {
            sb.append("\n跳过蜘蛛源 ").append(report.skippedSpider).append(" 个（不支持）");
        }
        if (report.skippedUnknown > 0) {
            sb.append("\n跳过未知站点 ").append(report.skippedUnknown).append(" 个");
        }
        if (report.skippedInvalid > 0) {
            sb.append("\n跳过无效站点 ").append(report.skippedInvalid).append(" 个");
        }
        if (report.duplicateKeys > 0) {
            sb.append("\n重复站点 ").append(report.duplicateKeys).append(" 个（已忽略）");
        }
        if (report.httpSites > 0) {
            sb.append("\n其中 http 站 ").append(report.httpSites)
                    .append(" 个，首次使用时探活 https");
        }
        GlassDialog.info(getContext(), "导入完成", sb.toString());
    }

    private void showManageDialog() {
        Context ctx = getContext();
        App.io().execute(() -> {
            List<VideoConfig> configs = repository.dao().listConfigs();
            List<VideoSite> all = repository.sites();
            App.onMain(() -> {
                ScrollView scroll = new ScrollView(ctx);
                LinearLayout list = new LinearLayout(ctx);
                list.setOrientation(LinearLayout.VERTICAL);
                for (VideoConfig config : configs) {
                    LinearLayout configRow = new LinearLayout(ctx);
                    configRow.setOrientation(LinearLayout.HORIZONTAL);
                    configRow.setGravity(Gravity.CENTER_VERTICAL);
                    configRow.setPadding(0, Dimen.dp(ctx, Design.SPACE_ITEM), 0,
                            Dimen.dp(ctx, Design.SPACE_SM));
                    TextView configName = Widgets.text(ctx, config.name, Design.TEXT_BODY,
                            Design.textPrimary, true);
                    configRow.addView(configName, new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                    TextView deleteBtn = Widgets.ghostButton(ctx, "删除");
                    deleteBtn.setOnClickListener(v -> {
                        GlassDialog.confirmDanger(ctx, "删除配置",
                                "删除「" + config.name + "」及其站点？", "删除", () -> {
                                    App.io().execute(() -> {
                                        repository.dao().deleteConfig(config.id);
                                        App.onMain(() -> {
                                            reloadSites();
                                            Widgets.toast(ctx, "已删除");
                                        });
                                    });
                                });
                    });
                    configRow.addView(deleteBtn);
                    list.addView(configRow);
                    for (VideoSite site : all) {
                        if (site.configId != config.id) {
                            continue;
                        }
                        LinearLayout row = new LinearLayout(ctx);
                        row.setOrientation(LinearLayout.HORIZONTAL);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(Dimen.dp(ctx, Design.SPACE_SM),
                                Dimen.dp(ctx, Design.SPACE_SM),
                                Dimen.dp(ctx, Design.SPACE_SM),
                                Dimen.dp(ctx, Design.SPACE_SM));
                        LinearLayout texts = new LinearLayout(ctx);
                        texts.setOrientation(LinearLayout.VERTICAL);
                        texts.addView(Widgets.text(ctx, site.displayName(), Design.TEXT_BODY,
                                Design.textPrimary, false));
                        texts.addView(Widgets.text(ctx, siteStatusText(site), Design.TEXT_CAPTION,
                                Design.textTertiary, false));
                        row.addView(texts, new LinearLayout.LayoutParams(0,
                                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                        android.widget.Switch toggle = Widgets.modernSwitch(ctx);
                        toggle.setChecked(site.enabled);
                        toggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
                            App.io().execute(() -> repository.dao().setSiteEnabled(site, isChecked));
                        });
                        row.addView(toggle);
                        list.addView(row);
                    }
                }
                scroll.addView(list, new ScrollView.LayoutParams(
                        ScrollView.LayoutParams.MATCH_PARENT,
                        ScrollView.LayoutParams.WRAP_CONTENT));
                new GlassDialog.Builder(ctx)
                        .title("管理站点")
                        .content(scroll)
                        .positive("完成", () -> reloadSites())
                        .show();
            });
        });
    }

    private String siteStatusText(VideoSite site) {
        if (site.httpsState == VideoSite.HTTPS_DROPPED) {
            return "已丢弃（仅 http，https 探活失败）";
        }
        if (site.healthStatus == 1 && site.healthMs >= 0) {
            return "正常 · " + site.healthMs + "ms";
        }
        if (site.healthStatus == 2) {
            return "失效";
        }
        return "未检测";
    }

    private void recheckSites() {
        Context ctx = getContext();
        Widgets.toast(ctx, "检测中");
        App.io().execute(() -> {
            List<VideoSite> all = repository.sites();
            for (VideoSite site : all) {
                if (site.enabled && site.isCms()) {
                    repository.probeSite(site);
                }
            }
            App.onMain(() -> {
                reloadSites();
                Widgets.toast(ctx, "检测完成");
            });
        });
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

    private void showError(VideoException e) {
        stateView.removeAllViews();
        LinearLayout box = new LinearLayout(getContext());
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.addView(Widgets.emptyState(getContext(), Icons.INFO, "加载失败", e.getMessage()));
        TextView retry = Widgets.primaryButton(getContext(), "重试");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Dimen.dp(getContext(), Design.SPACE_ITEM);
        retry.setLayoutParams(lp);
        retry.setOnClickListener(v -> {
            if (mode == MODE_SEARCH) {
                runSearchPage(1, false);
            } else if (!categoriesLoaded) {
                loadHome();
            } else {
                loadCategory(currentLeafId, 1, false);
            }
        });
        box.addView(retry);
        stateView.addView(box, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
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
                name = Widgets.text(ctx, "", Design.TEXT_SUB, Design.textPrimary, false);
                name.setMinLines(2);
                name.setMaxLines(2);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams nameLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                nameLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
                cell.addView(name, nameLp);
                meta = Widgets.text(ctx, "", Design.TEXT_CAPTION, Design.textTertiary, false);
                meta.setSingleLine(true);
                meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
                cell.addView(meta);
            }
            poster.setPoster(item.pic, item.name);
            name.setText(item.name);
            String metaText = item.remarks.isEmpty() ? item.metaLine() : item.remarks;
            meta.setText(metaText);
            meta.setVisibility(metaText.isEmpty() ? GONE : VISIBLE);
            return cell;
        }
    }
}
