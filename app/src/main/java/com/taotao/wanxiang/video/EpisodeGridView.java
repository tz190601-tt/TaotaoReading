package com.taotao.wanxiang.video;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.taotao.wanxiang.ui.Design;
import com.taotao.wanxiang.ui.Widgets;
import com.taotao.wanxiang.util.AdaptiveLayout;
import com.taotao.wanxiang.util.Dimen;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class EpisodeGridView extends LinearLayout {

    public interface Listener {
        void onEpisodeSelected(int lineIndex, int episodeIndex);

        void onLineSelected(int lineIndex);
    }

    private final EditText searchInput;
    private final LinearLayout lineRow;
    private final GridView grid;
    private final List<Integer> filtered = new ArrayList<>();
    private final EpisodeAdapter adapter;
    private final List<EpisodeParser.PlayLine> lines = new ArrayList<>();
    private final Map<String, EpisodeProgress> progress = new HashMap<>();
    private final Map<String, Integer> watchStateCache = new HashMap<>();
    private int selectedLine;
    private int selectedEpisode = -1;
    private boolean expandedHeight;
    private Listener listener;
    private final int minColumns;

    public EpisodeGridView(Context ctx) {
        this(ctx, 4);
    }

    public EpisodeGridView(Context context, int minColumns) {
        super(context);
        this.minColumns = Math.max(2, minColumns);
        setOrientation(VERTICAL);
        searchInput = Widgets.searchInput(context, "搜索选集");
        searchInput.setImeOptions(
                android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        searchInput.setVisibility(GONE);
        searchInput.addTextChangedListener(
                new android.text.TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int start,
                                                  int count, int after) {
                    }

                    @Override
                    public void onTextChanged(CharSequence s, int start,
                                              int before, int count) {
                    }

                    @Override
                    public void afterTextChanged(android.text.Editable s) {
                        refreshFilter();
                    }
                });
        LayoutParams searchLp = new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        searchLp.bottomMargin = Dimen.dp(context, Design.SPACE_SM);
        addView(searchInput, searchLp);
        HorizontalScrollView scroll = new LineScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        lineRow = new LinearLayout(context);
        lineRow.setOrientation(HORIZONTAL);
        lineRow.setPadding(0, Dimen.dp(context, Design.SPACE_SM), 0,
                Dimen.dp(context, Design.SPACE_SM));
        scroll.addView(lineRow, new HorizontalScrollView.LayoutParams(
                HorizontalScrollView.LayoutParams.WRAP_CONTENT,
                HorizontalScrollView.LayoutParams.WRAP_CONTENT));
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        grid = new GridView(context);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(Dimen.dp(context, AdaptiveLayout.EPISODE_CELL_DP));
        grid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) updateGridHeight();
        });
        grid.setHorizontalSpacing(Dimen.dp(context, Design.SPACE_SM));
        grid.setVerticalSpacing(Dimen.dp(context, Design.SPACE_SM));
        grid.setSelector(android.R.color.transparent);
        grid.setClipToPadding(false);
        adapter = new EpisodeAdapter(context);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= filtered.size()) {
                return;
            }
            selectedEpisode = filtered.get(position);
            adapter.notifyDataSetChanged();
            if (listener != null) {
                listener.onEpisodeSelected(selectedLine, selectedEpisode);
            }
        });
        addView(grid, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    private static final class LineScrollView extends HorizontalScrollView {
        private final int touchSlop;
        private float downX;
        private float downY;

        LineScrollView(Context context) {
            super(context);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = ev.getX();
                    downY = ev.getY();
                    break;
                case MotionEvent.ACTION_MOVE: {
                    float dx = Math.abs(ev.getX() - downX);
                    float dy = Math.abs(ev.getY() - downY);
                    if (dx > touchSlop && dx > dy && getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    break;
                default:
                    break;
            }
            return super.onInterceptTouchEvent(ev);
        }
    }

    public void setExpandedHeight(boolean expanded) {
        this.expandedHeight = expanded;
        updateGridHeight();
    }

    public void setLines(List<EpisodeParser.PlayLine> newLines,
                         Map<String, EpisodeProgress> progressMap,
                         int lineIndex, int episodeIndex) {
        lines.clear();
        if (newLines != null) {
            lines.addAll(newLines);
        }
        progress.clear();
        watchStateCache.clear();
        if (progressMap != null) {
            progress.putAll(progressMap);
        }
        selectedLine = clampLine(lineIndex);
        selectedEpisode = episodeIndex;
        if (searchInput.getText().length() > 0) {
            searchInput.setText("");
        }
        rebuildLineChips();
        refreshFilter();
    }

    public void selectEpisode(int lineIndex, int episodeIndex) {
        selectedLine = clampLine(lineIndex);
        selectedEpisode = episodeIndex;
        rebuildLineChips();
        refreshFilter();
    }

    private void refreshFilter() {
        EpisodeParser.PlayLine line = currentLine();
        List<String> names = new ArrayList<>();
        if (line != null) {
            for (EpisodeParser.Episode ep : line.episodes) {
                names.add(ep == null ? "" : ep.name);
            }
        }
        filtered.clear();
        filtered.addAll(EpisodeSearch.filter(names,
                searchInput.getText().toString()));
        searchInput.setVisibility(names.size() > EpisodeSearch.SHOW_THRESHOLD
                ? VISIBLE : GONE);
        adapter.notifyDataSetChanged();
        updateGridHeight();
    }

    public int getSelectedLine() {
        return selectedLine;
    }

    public int getSelectedEpisode() {
        return selectedEpisode;
    }

    public EpisodeParser.PlayLine currentLine() {
        if (lines.isEmpty()) {
            return null;
        }
        return lines.get(clampLine(selectedLine));
    }

    public List<EpisodeParser.PlayLine> getLines() {
        return lines;
    }

    private int clampLine(int index) {
        if (lines.isEmpty()) {
            return 0;
        }
        return Math.max(0, Math.min(index, lines.size() - 1));
    }

    private void rebuildLineChips() {
        Context ctx = getContext();
        lineRow.removeAllViews();
        for (int i = 0; i < lines.size(); i++) {
            EpisodeParser.PlayLine line = lines.get(i);
            TextView chip = Widgets.chip(ctx, line.name, i == selectedLine);
            chip.setClickable(true);
            chip.setFocusable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Dimen.dp(ctx, Design.SPACE_SM);
            chip.setLayoutParams(lp);
            final int index = i;
            chip.setOnClickListener(v -> {
                if (selectedLine != index) {
                    selectedLine = index;
                    selectedEpisode = -1;
                    if (searchInput.getText().length() > 0) {
                        searchInput.setText("");
                    }
                    rebuildLineChips();
                    refreshFilter();
                    if (listener != null) {
                        listener.onLineSelected(index);
                    }
                }
            });
            lineRow.addView(chip);
        }
        lineRow.setVisibility(lines.size() > 1 ? VISIBLE : GONE);
    }

    private int currentColumns() {
        int width = grid.getWidth();
        if (width <= 0) return minColumns;
        int available = width - grid.getPaddingLeft() - grid.getPaddingRight();
        return AdaptiveLayout.autoFitColumns(available,
                Dimen.dp(getContext(), AdaptiveLayout.EPISODE_CELL_DP),
                Dimen.dp(getContext(), Design.SPACE_SM));
    }

    private void updateGridHeight() {
        if (!expandedHeight) {
            grid.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
            return;
        }
        int count = filtered.size();
        int columns = currentColumns();
        int rows = (count + columns - 1) / columns;
        int cellH = Dimen.dp(getContext(), 44);
        int spacing = Dimen.dp(getContext(), Design.SPACE_SM);
        int height = rows <= 0 ? 0 : rows * cellH + (rows - 1) * spacing;
        grid.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, height));
    }

    private class EpisodeAdapter extends BaseAdapter {

        private final Context ctx;

        EpisodeAdapter(Context ctx) {
            this.ctx = ctx;
        }

        @Override
        public int getCount() {
            return filtered.size();
        }

        @Override
        public Object getItem(int position) {
            EpisodeParser.PlayLine line = currentLine();
            if (line == null || position < 0
                    || position >= filtered.size()) {
                return null;
            }
            return line.episodes.get(filtered.get(position));
        }

        @Override
        public long getItemId(int position) {
            return position >= 0 && position < filtered.size()
                    ? filtered.get(position) : position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            EpisodeParser.PlayLine line = currentLine();
            int episodeIndex = filtered.get(position);
            EpisodeParser.Episode ep = line.episodes.get(episodeIndex);
            LinearLayout cell;
            TextView nameView;
            View dot;
            if (convertView instanceof LinearLayout) {
                cell = (LinearLayout) convertView;
                nameView = (TextView) cell.getChildAt(0);
                dot = cell.getChildAt(1);
            } else {
                cell = new LinearLayout(ctx);
                cell.setOrientation(VERTICAL);
                cell.setGravity(Gravity.CENTER);
                cell.setLayoutParams(new GridView.LayoutParams(
                        GridView.LayoutParams.MATCH_PARENT, Dimen.dp(ctx, 44)));
                nameView = Widgets.text(ctx, "", Design.TEXT_SUB, Design.textPrimary, false);
                nameView.setGravity(Gravity.CENTER);
                nameView.setSingleLine(true);
                nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
                cell.addView(nameView, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
                dot = new View(ctx);
                LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                        Dimen.dp(ctx, 5), Dimen.dp(ctx, 5));
                dotLp.topMargin = Dimen.dp(ctx, 3);
                dot.setLayoutParams(dotLp);
                cell.addView(dot);
            }
            nameView.setText(ep.name);
            boolean current = episodeIndex == selectedEpisode;
            Integer cachedState = watchStateCache.get(ep.name);
            int watchState = cachedState == null
                    ? VideoPlaybackLogic.watchState(progress.values(), ep.name)
                    : cachedState;
            watchStateCache.put(ep.name, watchState);
            boolean watched = watchState == VideoPlaybackLogic.WATCH_WATCHED;
            boolean inProgress = watchState == VideoPlaybackLogic.WATCH_IN_PROGRESS;
            cell.setBackground(Widgets.pressBg(ctx,
                    current ? Design.accentSoft : Design.surface, Design.RADIUS_BUTTON));
            nameView.setTextColor(current ? Design.accent : Design.textPrimary);
            nameView.setTypeface(current
                    ? android.graphics.Typeface.DEFAULT_BOLD
                    : android.graphics.Typeface.DEFAULT);
            if (watched || inProgress) {
                dot.setVisibility(VISIBLE);
                dot.setBackground(Widgets.roundedBg(
                        watched ? Design.accent : Design.textTertiary, 100, ctx));
            } else {
                dot.setVisibility(INVISIBLE);
            }
            return cell;
        }
    }
}
