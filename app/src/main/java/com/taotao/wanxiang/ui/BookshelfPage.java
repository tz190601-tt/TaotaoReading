package com.taotao.wanxiang.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.text.InputType;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.taotao.wanxiang.MainActivity;
import com.taotao.wanxiang.data.BackupStore;
import com.taotao.wanxiang.data.Book;
import com.taotao.wanxiang.data.BookDao;
import com.taotao.wanxiang.data.BookDownloader;
import com.taotao.wanxiang.data.DownloadedStore;
import com.taotao.wanxiang.data.EpubImporter;
import com.taotao.wanxiang.data.TxtImporter;
import com.taotao.wanxiang.data.ReadingStats;
import com.taotao.wanxiang.data.ReadingStatsDao;
import com.taotao.wanxiang.glass.GlassBar;
import com.taotao.wanxiang.glass.blur.BlurTarget;
import com.taotao.wanxiang.reader.ReaderActivity;
import com.taotao.wanxiang.util.AdaptiveLayout;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.Prefs;

import com.taotao.wanxiang.util.UiCopy;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class BookshelfPage extends PageView {

    private final BookDao bookDao;
    private final List<Book> books = new ArrayList<>();
    private final List<Book> displayBooks = new ArrayList<>();
    private int shelfFilter = 0;
    private int shelfSort = ShelfLogic.SORT_RECENT_READ;
    private String selectedGroup;
    private ShelfLogic.Groups groups = new ShelfLogic.Groups();
    private TextView[] filterChips;
    private TextView sortChip;
    private LinearLayout filterBox;
    private LinearLayout groupRow;
    private final List<TextView> filterChipList = new ArrayList<>();
    private final List<TextView> groupChipList = new ArrayList<>();
    private DiscoverPage searchPage;
    private LinearLayout shelfRoot;
    private TextView filterEmptyText;

    private Map<Long, DownloadedStore.Meta> dlMeta = new HashMap<>();

    private java.util.Set<String> comicSourceUrls = new java.util.HashSet<>();
    private GridView grid;
    private ShelfAdapter adapter;
    private LinearLayout emptyView;
    private LinearLayout header;
    private ProgressRingView stripRing;
    private TextView stripToday;
    private TextView stripStreak;
    private boolean loading;

    private boolean pendingReload;
    private PaneLayout paneLayout;
    private LinearLayout paneRoot;
    private CoverView paneCover;
    private TextView paneEmpty;
    private TextView paneTitle;
    private TextView paneMeta;
    private TextView paneIntro;
    private TextView paneReadBtn;
    private TextView paneInfoBtn;
    private TextView paneMoreBtn;
    private Book selectedBook;
    private String paneSignature;

    public BookshelfPage(Context context) {
        super(context);
        bookDao = new BookDao(context);
        groups = ShelfLogic.Groups.decode(
                Prefs.getString(context, "shelf_groups", ""));
        shelfFilter = Math.max(0, Math.min(4,
                Prefs.getInt(context, "shelf_filter", 0)));
        shelfSort = Math.max(0, Math.min(2,
                Prefs.getInt(context, "shelf_sort", 0)));
        String savedGroup = Prefs.getString(context, "shelf_group", "");
        selectedGroup = savedGroup != null && groups.contains(savedGroup)
                ? savedGroup : null;
        buildUi(context);
        reload();
    }

    private void buildUi(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        shelfRoot = root;

        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);
        header.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH, Dimen.dp(ctx, Design.HEADER_BOTTOM));

        LinearLayout titles = new LinearLayout(ctx);
        titles.setOrientation(LinearLayout.VERTICAL);
        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(Widgets.pageTitle(ctx, "书架"));
        titles.addView(titleRow);
        header.addView(titles, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        ImageView importButton = Widgets.headerAction(ctx, Icons.IMPORT_FILE, "导入本地书籍");
        importButton.setOnClickListener(v -> startImport());
        header.addView(importButton);
        root.addView(header);

        LinearLayout searchCapsule = new LinearLayout(ctx);
        searchCapsule.setOrientation(LinearLayout.HORIZONTAL);
        searchCapsule.setGravity(Gravity.CENTER_VERTICAL);
        searchCapsule.setBackground(Widgets.glassPillBg(ctx));
        searchCapsule.setPadding(Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, Design.SPACE_SM),
                Dimen.dp(ctx, Design.SPACE_ITEM), Dimen.dp(ctx, Design.SPACE_SM));
        searchCapsule.setClickable(true);
        searchCapsule.setFocusable(true);
        searchCapsule.setContentDescription("搜索书 · 漫画");
        ImageView searchIcon = new ImageView(ctx);
        searchIcon.setImageDrawable(Icons.of(ctx, Icons.SEARCH, Design.textTertiary, 18));
        searchCapsule.addView(searchIcon, new LinearLayout.LayoutParams(
                Dimen.dp(ctx, 18), Dimen.dp(ctx, 18)));
        TextView searchHint = Widgets.text(ctx, "搜索书 · 漫画", Design.TEXT_BODY,
                Design.textTertiary, false);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hintLp.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
        searchCapsule.addView(searchHint, hintLp);
        searchCapsule.setOnClickListener(v -> openSearch());
        LinearLayout.LayoutParams capsuleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        capsuleLp.setMargins(padH, 0, padH, Dimen.dp(ctx, Design.SPACE_SM));
        root.addView(searchCapsule, capsuleLp);

        filterBox = new LinearLayout(ctx);
        filterBox.setOrientation(LinearLayout.VERTICAL);
        filterBox.setPadding(padH, 0, padH, Dimen.dp(ctx, Design.SPACE_SM));
        String[] segmentLabels = {"全部", "小说", "漫画", "本地", "未读完"};
        filterChips = new TextView[segmentLabels.length];
        filterChipList.clear();
        for (int i = 0; i < segmentLabels.length; i++) {
            final int filter = i;
            TextView chip = makeChip(ctx, segmentLabels[i],
                    v -> setShelfFilter(filter), null);
            filterChips[i] = chip;
            filterChipList.add(chip);
        }
        sortChip = makeChip(ctx, sortLabel(), v -> showSortMenu(), null);
        sortChip.setContentDescription("排序");
        filterChipList.add(sortChip);
        root.addView(filterBox);
        layoutChips(filterBox, filterChipList);
        refreshFilterChips();

        groupRow = new LinearLayout(ctx);
        groupRow.setOrientation(LinearLayout.VERTICAL);
        groupRow.setPadding(padH, 0, padH, Dimen.dp(ctx, Design.SPACE_SM));
        root.addView(groupRow);
        refreshGroupRow();

        FrameLayout body = new FrameLayout(ctx);
        root.addView(body, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        BlurTarget gridTarget = new BlurTarget(ctx);
        body.addView(gridTarget, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        int stripClearance = Dimen.dp(ctx, 96);
        grid = new GridView(ctx);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(Dimen.dp(ctx, AdaptiveLayout.COVER_CELL_DP));

        grid.setHorizontalSpacing(Dimen.dp(ctx, Design.SPACE_PAGE));
        grid.setVerticalSpacing(Dimen.dp(ctx, Design.SPACE_SECTION));
        grid.setPadding(padH, stripClearance, padH, Dimen.dp(ctx, Design.SPACE_SECTION));
        grid.setClipToPadding(false);
        grid.setSelector(android.R.color.transparent);
        adapter = new ShelfAdapter(ctx);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            Book b = displayBooks.get(position);
            if (paneLayout != null && paneLayout.isTwoPane()) {
                selectBook(b);
            } else {
                openReader(b);
            }
        });
        grid.setOnItemLongClickListener((parent, view, position, id) -> {
            showBookMenu(displayBooks.get(position));
            return true;
        });
        gridTarget.addView(grid, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        emptyView = Widgets.emptyState(ctx, Icons.BOOK_OPEN, "书架暂无书籍", "导入本地书籍，或通过书源搜索添加");
        emptyView.setPadding(Dimen.dp(ctx, 32), stripClearance, Dimen.dp(ctx, 32), Dimen.dp(ctx, 24));
        TextView importBtn = Widgets.primaryButton(ctx, "导入本地书籍");
        importBtn.setOnClickListener(v -> startImport());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Dimen.dp(ctx, Design.SPACE_SECTION);
        blp.gravity = Gravity.CENTER_HORIZONTAL;
        emptyView.addView(importBtn, blp);
        emptyView.setVisibility(GONE);

        gridTarget.addView(emptyView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        filterEmptyText = Widgets.text(ctx, "该分类暂无书籍", Design.TEXT_BODY,
                Design.textSecondary, false);
        filterEmptyText.setGravity(Gravity.CENTER);
        filterEmptyText.setVisibility(GONE);
        FrameLayout.LayoutParams filterEmptyLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        gridTarget.addView(filterEmptyText, filterEmptyLp);

        GlassBar strip = GlassBar.createReaderBar(ctx, gridTarget, Design.dark);
        LinearLayout stripIn = new LinearLayout(ctx);
        stripIn.setOrientation(LinearLayout.HORIZONTAL);
        stripIn.setGravity(Gravity.CENTER_VERTICAL);
        stripIn.setPadding(padH, 0, padH, 0);
        stripRing = new ProgressRingView(ctx, 5);
        int ringSize = Dimen.dp(ctx, 48);
        stripIn.addView(stripRing, new LinearLayout.LayoutParams(ringSize, ringSize));
        LinearLayout stripTexts = new LinearLayout(ctx);
        stripTexts.setOrientation(LinearLayout.VERTICAL);
        stripTexts.setGravity(Gravity.CENTER_VERTICAL);
        stripToday = Widgets.text(ctx, "今日 0/" + ReadingStats.DEFAULT_GOAL_MINUTES + " 分钟",
                Design.TEXT_BODY, Design.textPrimary, true);
        stripToday.setSingleLine(true);
        stripToday.setEllipsize(android.text.TextUtils.TruncateAt.END);
        stripTexts.addView(stripToday);
        stripStreak = Widgets.text(ctx, "连续 0 天",
                Design.TEXT_SUB, Design.textSecondary, false);
        stripStreak.setSingleLine(true);
        stripStreak.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams streakLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        streakLp.topMargin = Dimen.dp(ctx, 2);
        stripTexts.addView(stripStreak, streakLp);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = Dimen.dp(ctx, Design.SPACE_PAGE);
        stripIn.addView(stripTexts, textsLp);
        ImageView chevron = new ImageView(ctx);
        chevron.setImageDrawable(Icons.of(ctx, Icons.CHEVRON_RIGHT, Design.textTertiary, 20));
        stripIn.addView(chevron, new LinearLayout.LayoutParams(
                Dimen.dp(ctx, 20), Dimen.dp(ctx, 20)));
        strip.addView(stripIn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        strip.setClickable(true);
        strip.setOnClickListener(v -> ctx.startActivity(
                new Intent(ctx, ReadingStatsActivity.class)));
        FrameLayout.LayoutParams stripLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, Dimen.dp(ctx, 76));
        stripLp.leftMargin = padH;
        stripLp.rightMargin = padH;
        stripLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
        body.addView(strip, stripLp);
        paneLayout = new PaneLayout(ctx, root, buildDetailPane(ctx));
        addView(paneLayout, new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT));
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
        paneEmpty = Widgets.text(ctx, "选择一本书", Design.TEXT_BODY,
                Design.textSecondary, false);
        paneEmpty.setGravity(Gravity.CENTER);
        paneRoot.addView(paneEmpty);
        paneCover = new CoverView(ctx);
        LinearLayout.LayoutParams coverLp = new LinearLayout.LayoutParams(
                Dimen.dp(ctx, 150), Dimen.dp(ctx, 200));
        coverLp.gravity = Gravity.CENTER_HORIZONTAL;
        paneRoot.addView(paneCover, coverLp);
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
        paneIntro = Widgets.text(ctx, "", Design.TEXT_BODY,
                Design.textSecondary, false);
        LinearLayout.LayoutParams introLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        introLp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        paneRoot.addView(paneIntro, introLp);
        paneReadBtn = Widgets.primaryButton(ctx, "继续阅读");
        LinearLayout.LayoutParams readLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        readLp.topMargin = Dimen.dp(ctx, Design.SPACE_SECTION);
        paneReadBtn.setLayoutParams(readLp);
        paneReadBtn.setOnClickListener(v -> {
            if (selectedBook != null) openReader(selectedBook);
        });
        paneRoot.addView(paneReadBtn);
        paneInfoBtn = Widgets.ghostButton(ctx, "书籍信息");
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        infoLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
        paneInfoBtn.setLayoutParams(infoLp);
        paneInfoBtn.setOnClickListener(v -> {
            if (selectedBook != null) showBookInfo(selectedBook);
        });
        paneRoot.addView(paneInfoBtn);
        paneMoreBtn = Widgets.ghostButton(ctx, "更多");
        LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        moreLp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
        paneMoreBtn.setLayoutParams(moreLp);
        paneMoreBtn.setOnClickListener(v -> {
            if (selectedBook != null) showBookMenu(selectedBook);
        });
        paneRoot.addView(paneMoreBtn);
        refreshDetailPane();
        return scroll;
    }

    private void selectBook(Book b) {
        if (b == null) return;
        selectedBook = b;
        Prefs.putLong(getContext(), "shelf_pane_book", b.id);
        refreshDetailPane();
    }

    private void refreshDetailPane() {
        if (paneRoot == null) return;
        Book b = selectedBook;
        String signature = b == null ? "" : b.id + "|" + b.name + "|"
                + b.author + "|" + b.lastChapterIndex + "|"
                + b.totalChapters + "|" + b.coverUrl;
        if (signature.equals(paneSignature)) return;
        paneSignature = signature;
        boolean has = b != null;
        paneEmpty.setVisibility(has ? GONE : VISIBLE);
        paneCover.setVisibility(has ? VISIBLE : GONE);
        paneTitle.setVisibility(has ? VISIBLE : GONE);
        paneMeta.setVisibility(has ? VISIBLE : GONE);
        paneIntro.setVisibility(has ? VISIBLE : GONE);
        paneReadBtn.setVisibility(has ? VISIBLE : GONE);
        paneInfoBtn.setVisibility(has ? VISIBLE : GONE);
        paneMoreBtn.setVisibility(has ? VISIBLE : GONE);
        if (!has) return;
        paneCover.setBook(b);
        paneTitle.setText(b.name == null ? "" : b.name);
        String progress = ComicLabels.shelfProgress(isComicBook(b),
                b.lastChapterIndex, b.totalChapters);
        String meta = b.author == null ? "" : b.author;
        if (!progress.isEmpty()) {
            meta = meta.isEmpty() ? progress : meta + " · " + progress;
        }
        paneMeta.setText(meta);
        paneMeta.setVisibility(meta.isEmpty() ? GONE : VISIBLE);
        String intro = b.intro != null && !b.intro.trim().isEmpty()
                ? b.intro.trim()
                : (b.lastChapterTitle == null ? "" : b.lastChapterTitle);
        paneIntro.setText(intro);
        paneIntro.setVisibility(intro.isEmpty() ? GONE : VISIBLE);
    }

    private void restorePaneSelection() {
        if (selectedBook != null) {
            boolean alive = false;
            for (Book b : books) {
                if (b.id == selectedBook.id) {
                    selectedBook = b;
                    alive = true;
                    break;
                }
            }
            if (!alive) selectedBook = null;
        }
        if (selectedBook == null && !books.isEmpty()) {
            long saved = Prefs.getLong(getContext(), "shelf_pane_book", 0);
            long[] ids = new long[books.size()];
            for (int i = 0; i < books.size(); i++) ids[i] = books.get(i).id;
            int index = AdaptiveLayout.restoredIndex(saved, ids);
            if (index >= 0) selectedBook = books.get(index);
        }
        refreshDetailPane();
    }


    public boolean isSearchOpen() {
        return searchPage != null && searchPage.getVisibility() == VISIBLE;
    }

    public void openSearch() {
        Context ctx = getContext();
        if (searchPage == null) {
            searchPage = new DiscoverPage(ctx);
            searchPage.setEmbeddedMode(this::closeSearch);
            searchPage.setVisibility(GONE);
            addView(searchPage, new LayoutParams(LayoutParams.MATCH_PARENT,
                    LayoutParams.MATCH_PARENT));
            searchPage.onInsetsChanged(topInset, bottomSpace);
        }
        if (paneLayout != null) paneLayout.setVisibility(GONE);
        searchPage.setVisibility(VISIBLE);
        searchPage.onShown();
        searchPage.focusSearch();
    }

    public void closeSearch() {
        if (searchPage != null) searchPage.setVisibility(GONE);
        if (paneLayout != null) paneLayout.setVisibility(VISIBLE);
        reload();
    }

    @Override
    public boolean handleBack() {
        if (!isSearchOpen()) return false;
        closeSearch();
        return true;
    }

    private TextView makeChip(Context ctx, String label,
                              OnClickListener click,
                              OnLongClickListener longClick) {
        TextView chip = Widgets.text(ctx, label, Design.TEXT_SUB,
                Design.textSecondary, false);
        chip.setGravity(Gravity.CENTER);
        chip.setSingleLine(true);
        chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.setMaxWidth(Dimen.dp(ctx, 160));
        chip.setMinHeight(Dimen.dp(ctx, Design.CHIP_MIN_HEIGHT));
        chip.setPadding(Dimen.dp(ctx, 12), Dimen.dp(ctx, 7),
                Dimen.dp(ctx, 12), Dimen.dp(ctx, 7));
        chip.setClickable(true);
        chip.setFocusable(true);
        if (click != null) chip.setOnClickListener(click);
        if (longClick != null) chip.setOnLongClickListener(longClick);
        return chip;
    }

    private void layoutChips(LinearLayout box, List<TextView> chips) {
        if (box == null) return;
        Context ctx = getContext();
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);
        int masterWidth = shelfRoot != null && shelfRoot.getWidth() > 0
                ? shelfRoot.getWidth()
                : ctx.getResources().getDisplayMetrics().widthPixels;
        int available = Math.max(Dimen.dp(ctx, 160), masterWidth - padH * 2);
        box.removeAllViews();
        LinearLayout row = null;
        int used = 0;
        for (TextView chip : chips) {
            if (chip.getParent() instanceof ViewGroup) {
                ((ViewGroup) chip.getParent()).removeView(chip);
            }
            if (box == filterBox) {
                int inset = Dimen.dp(ctx, 8);
                chip.setPadding(inset, chip.getPaddingTop(), inset, chip.getPaddingBottom());
            }
            chip.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
            int w = chip.getMeasuredWidth();
            int gap = row == null || row.getChildCount() == 0
                    ? 0 : Dimen.dp(ctx, box == filterBox ? 6 : Design.SPACE_SM);
            if (row == null || used + gap + w > available) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
                if (box.getChildCount() > 0) {
                    rowLp.topMargin = Dimen.dp(ctx, 6);
                }
                box.addView(row, rowLp);
                used = 0;
                gap = 0;
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = gap;
            row.addView(chip, lp);
            used += gap + w;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w != oldw && w > 0) {
            post(() -> {
                layoutChips(filterBox, filterChipList);
                layoutChips(groupRow, groupChipList);
            });
        }
    }

    private String sortLabel() {
        if (shelfSort == ShelfLogic.SORT_RECENT_UPDATE) return "最近更新";
        if (shelfSort == ShelfLogic.SORT_TITLE) return "书名";
        return "最近阅读";
    }

    private void showSortMenu() {
        new GlassDialog.Builder(getContext())
                .title("排序")
                .singleChoice(new String[]{"最近阅读", "最近更新", "书名"},
                        shelfSort, which -> {
                            shelfSort = which;
                            Prefs.putInt(getContext(), "shelf_sort", shelfSort);
                            if (sortChip != null) sortChip.setText(sortLabel());
                            layoutChips(filterBox, filterChipList);
                            refreshFilterChips();
                            applyFilter();
                        })
                .bottomSheet(true)
                .show();
    }

    private void setShelfFilter(int filter) {
        if (shelfFilter == filter) return;
        shelfFilter = filter;
        Prefs.putInt(getContext(), "shelf_filter", shelfFilter);
        refreshFilterChips();
        applyFilter();
    }

    private void setSelectedGroup(String group) {
        selectedGroup = group;
        Prefs.putString(getContext(), "shelf_group",
                group == null ? "" : group);
        refreshGroupRow();
        applyFilter();
    }

    private void saveGroups() {
        Prefs.putString(getContext(), "shelf_groups", groups.encode());
    }

    private void refreshGroupRow() {
        if (groupRow == null) return;
        Context ctx = getContext();
        groupChipList.clear();
        TextView all = makeChip(ctx, "全部分组", v -> setSelectedGroup(null), null);
        Widgets.styleFilterChip(all, selectedGroup == null);
        groupChipList.add(all);
        for (String name : groups.names()) {
            final String groupName = name;
            TextView chip = makeChip(ctx, groupName,
                    v -> setSelectedGroup(groupName),
                    v -> {
                        showGroupMenu(groupName);
                        return true;
                    });
            Widgets.styleFilterChip(chip, groupName.equals(selectedGroup));
            groupChipList.add(chip);
        }
        TextView create = makeChip(ctx, "新建分组",
                v -> showGroupNameDialog("新建分组", "", name -> {
                    if (groups.create(name)) {
                        saveGroups();
                        setSelectedGroup(ShelfLogic.Groups.normalizeName(name));
                    } else {
                        Widgets.toast(ctx, "分组名不可用");
                    }
                }), null);
        Widgets.styleFilterChip(create, false);
        groupChipList.add(create);
        layoutChips(groupRow, groupChipList);
    }

    private void showGroupMenu(String groupName) {
        Context ctx = getContext();
        new GlassDialog.Builder(ctx)
                .title(groupName)
                .items(new String[]{"重命名分组", "删除分组"}, which -> {
                    if (which == 0) {
                        showGroupNameDialog("重命名分组", groupName, name -> {
                            String normalized =
                                    ShelfLogic.Groups.normalizeName(name);
                            if (groups.rename(groupName, name)) {
                                saveGroups();
                                if (groupName.equals(selectedGroup)) {
                                    selectedGroup = normalized;
                                    Prefs.putString(ctx, "shelf_group",
                                            normalized == null ? "" : normalized);
                                }
                                refreshGroupRow();
                                applyFilter();
                            } else {
                                Widgets.toast(ctx, "分组名不可用");
                            }
                        });
                    } else {
                        GlassDialog.confirmDanger(ctx, "删除分组",
                                "删除分组「" + groupName + "」？书会保留在书架。",
                                "删除", () -> {
                                    if (groups.delete(groupName)) {
                                        saveGroups();
                                        if (groupName.equals(selectedGroup)) {
                                            setSelectedGroup(null);
                                        } else {
                                            refreshGroupRow();
                                            applyFilter();
                                        }
                                    }
                                });
                    }
                })
                .dangerItem(1)
                .bottomSheet(true)
                .show();
    }

    private void showGroupNameDialog(String title, String initial,
                                     java.util.function.Consumer<String> done) {
        Context ctx = getContext();
        EditText input = new EditText(ctx);
        input.setHint("分组名");
        input.setText(initial == null ? "" : initial);
        input.setSelection(input.getText().length());
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setTextSize(Design.TEXT_BODY);
        input.setTextColor(Design.textPrimary);
        input.setHintTextColor(Design.textTertiary);
        input.setBackground(Widgets.roundedBg(
                Design.surfaceAlt, Design.RADIUS_BUTTON, ctx));
        int padH = Dimen.dp(ctx, Design.SPACE_ITEM);
        int padV = Dimen.dp(ctx, Design.HEADER_TOP);
        input.setPadding(padH, padV, padH, padV);
        new GlassDialog.Builder(ctx)
                .title(title)
                .content(input)
                .negative("取消", null)
                .positive("保存", () -> done.accept(
                        input.getText() == null ? "" : input.getText().toString()))
                .show();
    }

    private void showMoveToGroup(Book b) {
        Context ctx = getContext();
        List<String> names = groups.names();
        String[] items = new String[names.size() + 2];
        items[0] = "未分组";
        for (int i = 0; i < names.size(); i++) items[i + 1] = names.get(i);
        items[items.length - 1] = "新建分组";
        String current = groups.groupOf(b.id);
        int checked = current == null ? 0 : names.indexOf(current) + 1;
        new GlassDialog.Builder(ctx)
                .title("移入分组")
                .singleChoice(items, checked, which -> {
                    if (which == 0) {
                        groups.assign(b.id, null);
                        saveGroups();
                        applyFilter();
                    } else if (which <= names.size()) {
                        groups.assign(b.id, names.get(which - 1));
                        saveGroups();
                        applyFilter();
                    } else {
                        showGroupNameDialog("新建分组", "", name -> {
                            if (groups.create(name)) {
                                String normalized =
                                        ShelfLogic.Groups.normalizeName(name);
                                groups.assign(b.id, normalized);
                                saveGroups();
                                refreshGroupRow();
                                applyFilter();
                            } else {
                                Widgets.toast(ctx, "分组名不可用");
                            }
                        });
                    }
                })
                .bottomSheet(true)
                .show();
    }

    private void refreshFilterChips() {
        if (filterChips == null) return;
        for (int i = 0; i < filterChips.length; i++) {
            Widgets.styleFilterChip(filterChips[i], shelfFilter == i);
        }
        if (sortChip != null) Widgets.styleFilterChip(sortChip, false);
    }

    private void applyFilter() {
        java.util.Set<Long> comicIds = new java.util.HashSet<>();
        for (Book b : books) {
            if (isComicBook(b)) comicIds.add(b.id);
        }
        displayBooks.clear();
        displayBooks.addAll(ShelfLogic.apply(books, comicIds, shelfFilter,
                selectedGroup, groups, shelfSort));
        adapter.notifyDataSetChanged();
        boolean shelfEmpty = books.isEmpty();
        boolean filterEmpty = !shelfEmpty && displayBooks.isEmpty();
        emptyView.setVisibility(shelfEmpty ? VISIBLE : GONE);
        filterEmptyText.setVisibility(filterEmpty ? VISIBLE : GONE);
        grid.setVisibility(shelfEmpty || filterEmpty ? GONE : VISIBLE);
        restorePaneSelection();
    }

    @Override
    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        super.onInsetsChanged(topInsetPx, bottomSpacePx);
        if (searchPage != null) searchPage.onInsetsChanged(topInsetPx, bottomSpacePx);
        if (header != null) {
            header.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    topInsetPx + Dimen.dp(getContext(), Design.HEADER_TOP),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), Design.HEADER_BOTTOM));
        }
        if (grid != null) {
            grid.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), 96),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), bottomSpacePx);
        }
        if (paneRoot != null) {
            paneRoot.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    topInsetPx + Dimen.dp(getContext(), Design.HEADER_TOP),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), bottomSpacePx);
        }
    }

    @Override
    public void onShown() {
        if (isSearchOpen()) {
            searchPage.onShown();
            return;
        }
        reload();
    }

    public void reload() {
        if (loading) {
            pendingReload = true;
            return;
        }
        loading = true;
        App.io().execute(() -> {
            List<Book> list = bookDao.listAll();
            Map<Long, DownloadedStore.Meta> meta = new DownloadedStore(getContext()).allMeta();

            java.util.Set<String> comics = new java.util.HashSet<>();
            try {
                com.taotao.wanxiang.data.SourceDao sdao =
                        new com.taotao.wanxiang.data.SourceDao(getContext());
                java.util.Set<String> seen = new java.util.HashSet<>();
                for (Book b : list) {
                    if (b.type != 1 || b.sourceUrl == null || !seen.add(b.sourceUrl)) {
                        continue;
                    }
                    try {
                        com.taotao.wanxiang.data.SourceDao.SourceRow row = sdao.getByUrl(b.sourceUrl);
                        if (row != null && row.rawJson != null
                                && com.taotao.wanxiang.source.BookSource.isComicCached(b.sourceUrl, row.rawJson)) {
                            comics.add(b.sourceUrl);
                        }
                    } catch (Exception ignored) {

                    }
                }
            } catch (Exception ignored) {

            }
            final java.util.Set<String> comicSet = comics;
            List<ReadingStats.Segment> segments = new ReadingStatsDao(getContext()).loadAll();
            long today = ReadingStats.epochDayOfMillis(
                    System.currentTimeMillis(), java.util.TimeZone.getDefault());
            final long todaySec = ReadingStats.todaySeconds(segments, today);
            final int streak = ReadingStats.streakDays(segments, today);
            final int goal = Prefs.getInt(getContext(), ReadingStats.PREF_GOAL_MINUTES,
                    ReadingStats.DEFAULT_GOAL_MINUTES);
            App.onMain(() -> {
                loading = false;
                if (isAttachedToWindow()) {
                    stripToday.setText("今日 " + ReadingStats.todayMinutes(todaySec)
                            + "/" + goal + " 分钟");
                    stripStreak.setText("连续 " + streak + " 天");
                    stripRing.setRatio(ReadingStats.goalRatio(todaySec, goal));
                    dlMeta = meta;
                    comicSourceUrls = comicSet;
                    books.clear();
                    books.addAll(list);
                    java.util.Set<Long> existingIds = new java.util.HashSet<>();
                    for (Book b : list) existingIds.add(b.id);
                    if (groups.pruneMissing(existingIds)) saveGroups();
                    if (selectedGroup != null && !groups.contains(selectedGroup)) {
                        selectedGroup = null;
                        Prefs.putString(getContext(), "shelf_group", "");
                    }
                    refreshGroupRow();
                    if (!list.isEmpty() && getContext() instanceof MainActivity) {
                        ((MainActivity) getContext()).setPageFog(1, list.get(0).name);
                    }
                    applyFilter();
                }
                if (pendingReload) {
                    pendingReload = false;
                    reload();
                }
            });
        });
    }

    private void openReader(Book b) {
        if (b == null) return;

        ReaderRouter.open(getContext(), b);
    }

    private void showBookMenu(Book b) {
        Context ctx = getContext();
        String[] items = {"开始阅读", "书籍信息", "移入分组", "删除书籍"};

        new GlassDialog.Builder(ctx)
                .title(b.name)
                .items(items, which -> {
                    if (which == 0) openReader(b);
                    else if (which == 1) showBookInfo(b);
                    else if (which == 2) showMoveToGroup(b);
                    else if (which == 3) confirmDelete(b);
                })
                .dangerItem(3)
                .bottomSheet(true)
                .show();
    }

    private boolean isComicBook(Book b) {
        return b != null && b.type == 1 && b.sourceUrl != null
                && comicSourceUrls.contains(b.sourceUrl);
    }

    private void showBookInfo(Book b) {
        Context ctx = getContext();
        boolean comic = isComicBook(b);
        StringBuilder sb = new StringBuilder();
        sb.append("书名：").append(safe(b.name)).append('\n');
        sb.append("作者：").append(safe(b.author)).append('\n');
        if (comic) {
            sb.append("类型：漫画\n");
        }
        sb.append("来源：").append(b.type == 0 ? "本地导入" : "在线书源").append('\n');

        if (comic) {
            sb.append("话数：").append(b.totalChapters).append(" 话\n");
        } else {
            sb.append("章节：").append(b.totalChapters).append(" 章\n");
        }
        if (b.lastReadTime > 0) {
            sb.append("上次阅读：")
              .append(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                      .format(new Date(b.lastReadTime)));
        } else {
            sb.append("尚未开始阅读");
        }
        if (b.intro != null && !b.intro.isEmpty()) {
            sb.append("\n\n简介：").append(b.intro);
        }
        GlassDialog.info(ctx, "书籍信息", sb.toString());
    }

    private void confirmDelete(Book b) {
        Context ctx = getContext();
        GlassDialog.confirmDanger(ctx, "删除书籍",
                "确定要删除《" + safe(b.name) + "》吗？本地文件、阅读进度与离线下载会一并删除。",
                "删除", () -> {
                    final String groupName = groups.groupOf(b.id);
                    Runnable remove = () -> {
                        BackupStore.Snapshot snap = BackupStore.snapshot(ctx,
                                "books", "id=?",
                                new String[]{String.valueOf(b.id)});
                        BackupStore.snapshotInto(ctx, snap, "chapters",
                                "book_id=?", new String[]{String.valueOf(b.id)});
                        BackupStore.snapshotInto(ctx, snap, "bookmarks",
                                "book_id=?", new String[]{String.valueOf(b.id)});
                        if (b.localPath != null) {
                            BackupStore.moveToTrash(ctx, snap, b.localPath);
                        }
                        if (b.coverUrl != null && b.coverUrl.startsWith("file://")) {
                            BackupStore.moveToTrash(ctx, snap,
                                    b.coverUrl.substring("file://".length()));
                        }
                        final boolean removed = bookDao.delete(b.id);
                        App.onMain(() -> {
                            if (!removed) {
                                App.io().execute(
                                        () -> BackupStore.restore(ctx, snap));
                                Widgets.toast(ctx, "删除失败，请稍后重试");
                                return;
                            }
                            groups.removeBook(b.id);
                            saveGroups();
                            reload();
                            UndoBar.show(ctx, "已删除《" + safe(b.name) + "》",
                                    () -> App.io().execute(() -> {
                                        boolean restored =
                                                BackupStore.restore(ctx, snap);
                                        App.onMain(() -> {
                                            if (restored && groupName != null) {
                                                groups.assign(b.id, groupName);
                                                saveGroups();
                                            }
                                            Widgets.toast(ctx, restored
                                                    ? "已恢复" : "恢复失败");
                                            reload();
                                        });
                                    }),
                                    () -> App.io().execute(
                                            () -> BackupStore.purge(snap)));
                        });
                    };
                    BookDownloader.get().removeQueued(b.id);
                    if (BookDownloader.get().isDownloading(b.id)) {
                        BookDownloader.get().cancelAndThen(remove);
                    } else {
                        App.io().execute(remove);
                    }
                });
    }

    private void startImport() {
        Context ctx = getContext();
        if (!(ctx instanceof Activity)) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"text/plain", "text/*", "application/epub+zip"});
        try {
            ((Activity) ctx).startActivityForResult(intent, MainActivity.REQ_IMPORT_TXT);
        } catch (ActivityNotFoundException e) {

            Widgets.toastLong(ctx, "这台设备没有文件选择器，无法打开导入");
        }
    }

    public void handleImportResult(Uri uri) {
        Context ctx = getContext();
        String name = queryDisplayName(ctx, uri);
        Widgets.toast(ctx, "正在导入…");
        App.io().execute(() -> {
            try {

                int kind = TxtImporter.sniffKind(readHead(ctx, uri), name,
                        ctx.getContentResolver().getType(uri));
                if (kind == TxtImporter.KIND_UNKNOWN) {
                    throw new Exception("不支持的文件类型（仅支持 TXT / EPUB）");
                }
                Book b = kind == TxtImporter.KIND_EPUB
                        ? EpubImporter.importUri(ctx, uri, name)
                        : TxtImporter.importUri(ctx, uri, name);
                App.onMain(() -> {
                    Widgets.toast(ctx, "已导入《" + safe(b.name) + "》，共 " + b.totalChapters + " 章");
                    reload();
                });
            } catch (Exception e) {
                App.onMain(() -> Widgets.toastLong(ctx, UiCopy.fail("导入", e)));
            }
        });
    }

    private static byte[] readHead(Context ctx, Uri uri) {
        try (java.io.InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) return new byte[0];
            byte[] buf = new byte[8192];
            int off = 0;
            int n;
            while (off < buf.length && (n = in.read(buf, off, buf.length - off)) > 0) {
                off += n;
            }
            return java.util.Arrays.copyOf(buf, off);
        } catch (Exception e) {
            return new byte[0];
        }
    }

    private String queryDisplayName(Context ctx, Uri uri) {
        try (Cursor c = ctx.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String n = c.getString(idx);
                    if (n != null && !n.isEmpty()) return n;
                }
            }
        } catch (Exception ignored) {
        }
        String seg = uri.getLastPathSegment();
        return seg == null ? "未命名.txt" : seg;
    }

    private static String safe(String s) {
        return s == null || s.isEmpty() ? "—" : s;
    }

    private class ShelfAdapter extends BaseAdapter {
        private final Context ctx;

        ShelfAdapter(Context ctx) { this.ctx = ctx; }

        @Override public int getCount() { return displayBooks.size(); }
        @Override public Object getItem(int position) { return displayBooks.get(position); }
        @Override public long getItemId(int position) { return displayBooks.get(position).id; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout cell;
            CoverView cover;
            TextView name, sub, badge;
            if (convertView == null) {
                cell = new LinearLayout(ctx);
                cell.setOrientation(LinearLayout.VERTICAL);

                cell.setBackground(Widgets.cardBg(ctx, Design.surface));
                int cp = Dimen.dp(ctx, 10);
                cell.setPadding(cp, cp, cp, cp);

                android.widget.FrameLayout coverBox = new android.widget.FrameLayout(ctx);
                cover = new CoverView(ctx);
                cover.setTag("cover");
                coverBox.addView(cover, new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT));
                badge = Widgets.mediaBadge(ctx, false);
                badge.setTag("badge");
                badge.setVisibility(GONE);
                android.widget.FrameLayout.LayoutParams badgeLp =
                        new android.widget.FrameLayout.LayoutParams(
                                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                                Gravity.TOP | Gravity.START);
                badgeLp.leftMargin = Dimen.dp(ctx, Design.SPACE_XS);
                badgeLp.topMargin = Dimen.dp(ctx, Design.SPACE_XS);
                coverBox.addView(badge, badgeLp);
                cell.addView(coverBox, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                name = Widgets.text(ctx, "", Design.TEXT_BODY - 1f, Design.textPrimary, false);
                name.setMinLines(1);
                name.setMaxLines(1);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                name.setTag("name");
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                nlp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
                cell.addView(name, nlp);
                sub = Widgets.text(ctx, "", Design.TEXT_CAPTION, Design.textTertiary, false);
                sub.setMinLines(1);
                sub.setMaxLines(1);
                sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
                sub.setTag("sub");
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                slp.topMargin = Dimen.dp(ctx, Design.SPACE_XS);
                cell.addView(sub, slp);
            } else {
                cell = (LinearLayout) convertView;
                cover = (CoverView) cell.findViewWithTag("cover");
                name = (TextView) cell.findViewWithTag("name");
                sub = (TextView) cell.findViewWithTag("sub");
                badge = (TextView) cell.findViewWithTag("badge");
            }
            Book b = displayBooks.get(position);
            boolean comic = isComicBook(b);
            cover.setBook(b);
            badge.setText("漫画");
            badge.setBackground(Widgets.roundedBg(
                    Design.accent, Design.RADIUS_PILL, ctx));
            badge.setTextColor(0xFFFFFFFF);
            badge.setVisibility(comic ? VISIBLE : GONE);
            name.setText(b.name == null ? "" : b.name);

            String subText = ComicLabels.shelfProgress(comic, b.lastChapterIndex, b.totalChapters);
            if (subText.isEmpty() && b.author != null && !b.author.isEmpty()) {
                subText = b.author;
            } else if (subText.isEmpty()) {
                subText = b.type == 0 ? "本地导入" : "";
            }

            if (b.type == 1) {
                DownloadedStore.Meta m = dlMeta.get(b.id);
                if (m != null && m.done > 0) {
                    String dlBadge = ComicLabels.downloadBadge(comic,
                            m.status == DownloadedStore.STATUS_COMPLETE, m.done);
                    subText = subText.isEmpty() ? dlBadge : subText + " · " + dlBadge;
                }
            }
            sub.setText(subText);
            return cell;
        }
    }
}
