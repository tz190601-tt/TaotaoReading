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
import android.widget.ProgressBar;
import android.widget.TextView;

import com.taotao.reading.data.SourceDao;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.SearchBook;
import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;
import com.taotao.reading.util.Json;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** 发现页：多书源并发搜索（结果实时回填）+ 书源分类入口（exploreUrl 简单列举）。 */
public class DiscoverPage extends PageView {

    private final SourceDao sourceDao;
    private EditText searchInput;
    private TextView statusText;
    private ProgressBar progress;
    private ListView resultList;
    private LinearLayout exploreBox;
    private LinearLayout header;
    private final List<SearchBook> results = new ArrayList<>();
    private ResultAdapter adapter;
    private int searchToken;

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
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.leftMargin = Dimen.dp(ctx, 8);
        statusRow.addView(statusText, stLp);
        root.addView(statusRow);

        // explore 分类入口
        exploreBox = new LinearLayout(ctx);
        exploreBox.setOrientation(LinearLayout.VERTICAL);
        exploreBox.setPadding(padH, Dimen.dp(ctx, 10), padH, 0);
        root.addView(exploreBox);

        resultList = new ListView(ctx);
        resultList.setDivider(new android.graphics.drawable.ColorDrawable(
                android.graphics.Color.TRANSPARENT));
        resultList.setDividerHeight(Dimen.dp(ctx, 10));
        resultList.setPadding(padH, Dimen.dp(ctx, 6), padH, Dimen.dp(ctx, Design.SPACE_SECTION));
        resultList.setClipToPadding(false);
        adapter = new ResultAdapter(ctx);
        resultList.setAdapter(adapter);
        resultList.setOnItemClickListener((p, v, pos, id) -> openDetail(results.get(pos)));
        root.addView(resultList, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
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
    }

    @Override
    public void onShown() {
        refreshExplore();
    }

    /** explore 入口：列出带 exploreUrl 的书源，点击展示其分类（简单版）。 */
    private void refreshExplore() {
        Context ctx = getContext();
        exploreBox.removeAllViews();
        List<SourceDao.SourceRow> rows = sourceDao.listAll();
        List<BookSource> withExplore = new ArrayList<>();
        for (SourceDao.SourceRow row : rows) {
            if (!row.enabled) continue;
            try {
                BookSource s = BookSource.parse(row.rawJson);
                if (s.exploreUrl != null && !s.exploreUrl.trim().isEmpty()) withExplore.add(s);
            } catch (Exception ignored) {
            }
        }
        if (withExplore.isEmpty()) return;
        exploreBox.addView(Widgets.sectionTitle(ctx, "分类入口"));
        for (BookSource s : withExplore) {
            LinearLayout row = Widgets.settingRow(ctx, s.bookSourceName, "来自书源的分类浏览");
            Widgets.rowValue(ctx, row, "");
            row.setOnClickListener(v -> showExploreCategories(s));
            exploreBox.addView(row);
            exploreBox.addView(Widgets.divider(ctx));
        }
    }

    private void showExploreCategories(BookSource source) {
        Context ctx = getContext();
        List<String> titles = new ArrayList<>();
        try {
            Object parsed = Json.parse(source.exploreUrl.trim());
            for (Object item : Json.asArray(parsed)) {
                Map<String, Object> m = Json.asObject(item);
                String t = Json.getString(m, "title", "");
                if (!t.isEmpty()) titles.add(t);
            }
        } catch (Exception ignored) {
            // exploreUrl 不是 JSON 分类数组时走兜底提示
        }
        if (titles.isEmpty()) {
            Widgets.toast(ctx, "该书源的分类浏览将在后续版本完善，可直接用上方搜索");
            return;
        }
        GlassDialog.menu(ctx, source.bookSourceName + " · 分类",
                titles.toArray(new String[0]), w ->
                        Widgets.toast(ctx, "分类浏览将在后续版本完善，可先用搜索找书"));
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
