package com.taotao.wanxiang.ui;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.AbsoluteSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.taotao.wanxiang.R;
import com.taotao.wanxiang.data.ReadingStats;
import com.taotao.wanxiang.data.ReadingStatsDao;
import com.taotao.wanxiang.glass.GlassBar;
import com.taotao.wanxiang.glass.blur.BlurTarget;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.Prefs;

import java.util.List;
import java.util.TimeZone;

public class ReadingStatsActivity extends Activity {

    private ProgressRingView ring;
    private TextView todayText;
    private TextView goalText;
    private TextView weekText;
    private TextView totalText;
    private TextView streakText;
    private TextView weekReportText;
    private HeatmapView heatmap;
    private LinearLayout weekBooksBox;
    private long todaySeconds;
    private int goalMinutes = ReadingStats.DEFAULT_GOAL_MINUTES;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Design.apply(this);
        setTheme(Design.dark ? R.style.AppTheme_Dark : R.style.AppTheme);
        super.onCreate(savedInstanceState);
        setupEdgeToEdge();
        goalMinutes = Prefs.getInt(this, ReadingStats.PREF_GOAL_MINUTES,
                ReadingStats.DEFAULT_GOAL_MINUTES);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    private void setupEdgeToEdge() {
        Window w = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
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

        BlurTarget bgTarget = new BlurTarget(this);
        View bgView = new View(this);
        bgView.setBackgroundColor(Design.bg);
        bgTarget.addView(bgView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(bgTarget, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padH = Dimen.dp(this, Design.SPACE_PAGE);
        content.setPadding(padH, Dimen.dp(this, 64), padH, Dimen.dp(this, 32));
        scroll.addView(content);
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        GlassBar card = GlassBar.createReaderBar(this, bgTarget, Design.dark);
        LinearLayout cardIn = new LinearLayout(this);
        cardIn.setOrientation(LinearLayout.VERTICAL);
        cardIn.setGravity(Gravity.CENTER_HORIZONTAL);
        int cardPad = Dimen.dp(this, Design.SPACE_SECTION);
        cardIn.setPadding(cardPad, cardPad, cardPad, cardPad);

        FrameLayout ringBox = new FrameLayout(this);
        ring = new ProgressRingView(this, 10);
        int ringSize = Dimen.dp(this, 168);
        ringBox.addView(ring, new FrameLayout.LayoutParams(ringSize, ringSize));
        LinearLayout ringCenter = new LinearLayout(this);
        ringCenter.setOrientation(LinearLayout.VERTICAL);
        ringCenter.setGravity(Gravity.CENTER);
        todayText = Widgets.text(this, "", Design.TEXT_BODY, Design.textPrimary, true);
        todayText.setGravity(Gravity.CENTER);
        ringCenter.addView(todayText);
        goalText = Widgets.text(this, "", Design.TEXT_META, Design.textSecondary, false);
        goalText.setGravity(Gravity.CENTER);
        goalText.setClickable(true);
        goalText.setBackground(Widgets.glassPillBg(this));
        goalText.setPadding(Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, 5),
                Dimen.dp(this, Design.SPACE_ITEM), Dimen.dp(this, 5));
        LinearLayout.LayoutParams goalLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        goalLp.topMargin = Dimen.dp(this, Design.SPACE_SM);
        goalLp.gravity = Gravity.CENTER_HORIZONTAL;
        ringCenter.addView(goalText, goalLp);
        goalText.setOnClickListener(v -> showGoalDialog());
        ringBox.addView(ringCenter, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        cardIn.addView(ringBox, new LinearLayout.LayoutParams(ringSize, ringSize));
        card.addView(cardIn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        content.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout columns = new LinearLayout(this);
        columns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams columnsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        columnsLp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(columns, columnsLp);
        weekText = addColumn(columns, "本周");
        totalText = addColumn(columns, "累计");
        streakText = addColumn(columns, "连续");

        weekReportText = Widgets.text(this, "", Design.TEXT_SUB,
                Design.textSecondary, false);
        weekReportText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams reportLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        reportLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        content.addView(weekReportText, reportLp);

        TextView heatTitle = Widgets.sectionTitle(this, "近 15 周");
        LinearLayout.LayoutParams heatTitleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        heatTitleLp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(heatTitle, heatTitleLp);
        heatmap = new HeatmapView(this);
        LinearLayout.LayoutParams heatLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        heatLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
        content.addView(heatmap, heatLp);

        TextView weekTitle = Widgets.sectionTitle(this, "本周在读");
        LinearLayout.LayoutParams weekTitleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        weekTitleLp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(weekTitle, weekTitleLp);
        weekBooksBox = new LinearLayout(this);
        weekBooksBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(weekBooksBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout group = Widgets.groupCard(this);
        LinearLayout.LayoutParams groupLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        groupLp.topMargin = Dimen.dp(this, Design.SPACE_SECTION);
        content.addView(group, groupLp);

        LinearLayout recordRow = manualRow("记录阅读时长", Design.textPrimary);
        Switch recordSwitch = Widgets.modernSwitch(this);
        recordSwitch.setChecked(Prefs.getBool(this, ReadingStats.PREF_RECORD_ENABLED, true));
        recordSwitch.setOnCheckedChangeListener((btn, checked) ->
                Prefs.putBool(this, ReadingStats.PREF_RECORD_ENABLED, checked));
        recordRow.addView(recordSwitch);
        recordRow.setOnClickListener(v -> recordSwitch.toggle());
        group.addView(recordRow);
        group.addView(Widgets.insetDivider(this));
        LinearLayout clearRow = manualRow("清空记录", Design.danger);
        clearRow.setOnClickListener(v -> GlassDialog.confirmDanger(this, "清空记录",
                "确定要清空全部阅读时长记录吗？", "清空", () -> {
                    App.io().execute(() -> {
                        new ReadingStatsDao(this).clearAll();
                        App.onMain(this::reload);
                    });
                }));
        group.addView(clearRow);

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(padH, Dimen.dp(this, 8), padH, Dimen.dp(this, 8));
        ImageView back = new ImageView(this);
        back.setImageDrawable(Icons.of(this, Icons.BACK, Design.textPrimary, 22));
        back.setBackground(Widgets.pressBg(this, Design.surfaceAlt, Design.RADIUS_PILL));
        int bp = Dimen.dp(this, 9);
        back.setPadding(bp, bp, bp, bp);
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        topBar.addView(back, new LinearLayout.LayoutParams(Dimen.dp(this, 40), Dimen.dp(this, 40)));
        TextView title = Widgets.text(this, "阅读时长", Design.TEXT_HEADING, Design.textPrimary, true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
        topBar.addView(title, titleLp);
        FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        topLp.gravity = Gravity.TOP;
        root.addView(topBar, topLp);

        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.statusBars()).top;
                bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            topBar.setPadding(padH, top + Dimen.dp(this, 8), padH, Dimen.dp(this, 8));
            content.setPadding(padH, top + Dimen.dp(this, 64), padH,
                    Dimen.dp(this, 32) + bottom);
            return insets;
        });
        root.requestApplyInsets();
        renderGoal();
    }

    private TextView addColumn(LinearLayout columns, String label) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView labelText = Widgets.text(this, label, Design.TEXT_META, Design.textSecondary, false);
        labelText.setGravity(Gravity.CENTER);
        column.addView(labelText);
        TextView valueText = Widgets.text(this, "", Design.TEXT_HEADING, Design.textPrimary, true);
        valueText.setGravity(Gravity.CENTER);
        valueText.setSingleLine(true);
        LinearLayout.LayoutParams valueLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        valueLp.topMargin = Dimen.dp(this, Design.SPACE_XS);
        column.addView(valueText, valueLp);
        columns.addView(column, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return valueText;
    }

    private LinearLayout manualRow(String title, int titleColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Widgets.pressBg(this, Design.surface, 0));
        int padH = Dimen.dp(this, Design.SPACE_PAGE);
        int padV = Dimen.dp(this, Design.ROW_PAD_V);
        row.setPadding(padH, padV, padH, padV);
        row.setClickable(true);
        TextView titleText = Widgets.text(this, title, Design.TEXT_BODY, titleColor, false);
        row.addView(titleText, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private void renderGoal() {
        long minutes = ReadingStats.todayMinutes(todaySeconds);
        String number = String.valueOf(minutes);
        SpannableString text = new SpannableString(number + " 分钟");
        text.setSpan(new AbsoluteSizeSpan(Dimen.dp(this, 44)), 0, number.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        todayText.setText(text);
        goalText.setText(goalText.getContext().getString(R.string.reading_goal, goalMinutes));
        ring.setRatio(ReadingStats.goalRatio(todaySeconds, goalMinutes));
    }

    private void showGoalDialog() {
        String[] items = new String[ReadingStats.GOAL_OPTIONS.length];
        int checked = 0;
        for (int i = 0; i < items.length; i++) {
            items[i] = ReadingStats.GOAL_OPTIONS[i] + " 分钟";
            if (ReadingStats.GOAL_OPTIONS[i] == goalMinutes) {
                checked = i;
            }
        }
        new GlassDialog.Builder(this)
                .title("每日目标")
                .singleChoice(items, checked, which -> {
                    goalMinutes = ReadingStats.GOAL_OPTIONS[which];
                    Prefs.putIntSync(this, ReadingStats.PREF_GOAL_MINUTES, goalMinutes);
                    renderGoal();
                })
                .show();
    }

    private void reload() {
        App.io().execute(() -> {
            List<ReadingStats.Segment> segments = new ReadingStatsDao(this).loadAll();
            long today = ReadingStats.epochDayOfMillis(
                    System.currentTimeMillis(), TimeZone.getDefault());
            long todaySec = ReadingStats.todaySeconds(segments, today);
            long weekSec = ReadingStats.weekSeconds(segments, today);
            long totalSec = ReadingStats.totalSeconds(segments);
            int streak = ReadingStats.streakDays(segments, today);
            long[] cells = ReadingStats.heatmapSeconds(segments, today);
            long startDay = ReadingStats.heatmapStartDay(today);
            List<ReadingStats.BookTotal> top = ReadingStats.weekTopBooks(segments, today, 5);
            long lastWeekSec = ReadingStats.lastWeekSeconds(segments, today);
            int delta = ReadingStats.weekDeltaPercent(weekSec, lastWeekSec);
            int activeDays = ReadingStats.activeDaysInWeek(segments, today);
            long dailyAvg = ReadingStats.dailyAverageSeconds(segments, today, 14);
            StringBuilder report = new StringBuilder("本周报告：");
            if (weekSec <= 0) {
                report.append("本周暂无阅读记录");
            } else {
                if (delta == Integer.MAX_VALUE) {
                    report.append("上周未读，本周已开读");
                } else if (delta > 0) {
                    report.append("较上周多 ").append(delta).append("%");
                } else if (delta < 0) {
                    report.append("较上周少 ").append(-delta).append("%");
                } else {
                    report.append("与上周持平");
                }
                report.append(" · 阅读 ").append(activeDays).append(" 天");
                if (dailyAvg >= 60) {
                    report.append(" · 近两周日均 ")
                            .append(ReadingStats.formatDuration(dailyAvg));
                }
            }
            final String reportText = report.toString();
            App.onMain(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                todaySeconds = todaySec;
                renderGoal();
                weekText.setText(ReadingStats.formatDuration(weekSec));
                totalText.setText(ReadingStats.formatDuration(totalSec));
                streakText.setText(streakText.getContext().getString(R.string.reading_days, streak));
                weekReportText.setText(reportText);
                heatmap.setData(cells, startDay, today);
                renderWeekBooks(top);
            });
        });
    }

    private void renderWeekBooks(List<ReadingStats.BookTotal> top) {
        weekBooksBox.removeAllViews();
        if (top.isEmpty()) {
            TextView empty = Widgets.text(this, "本周暂无阅读记录",
                    Design.TEXT_SUB, Design.textSecondary, false);
            LinearLayout.LayoutParams emptyLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            emptyLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
            weekBooksBox.addView(empty, emptyLp);
            return;
        }
        long max = Math.max(1, top.get(0).seconds);
        for (ReadingStats.BookTotal book : top) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = Dimen.dp(this, Design.SPACE_ITEM);
            weekBooksBox.addView(row, rowLp);

            LinearLayout line = new LinearLayout(this);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = Widgets.text(this, book.bookName, Design.TEXT_BODY,
                    Design.textPrimary, false);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            line.addView(name, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView duration = Widgets.text(this, ReadingStats.formatDuration(book.seconds),
                    Design.TEXT_SUB, Design.textSecondary, false);
            duration.setSingleLine(true);
            LinearLayout.LayoutParams durationLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            durationLp.leftMargin = Dimen.dp(this, Design.SPACE_ITEM);
            line.addView(duration, durationLp);
            row.addView(line);

            FrameLayout bar = new FrameLayout(this);
            bar.setBackground(Widgets.roundedBg(Design.surfaceAlt, Design.RADIUS_PILL, this));
            View fill = new View(this);
            fill.setBackground(Widgets.roundedBg(Design.accent, Design.RADIUS_PILL, this));
            float ratio = (float) book.seconds / (float) max;
            LinearLayout barInner = new LinearLayout(this);
            barInner.setOrientation(LinearLayout.HORIZONTAL);
            barInner.addView(fill, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.MATCH_PARENT, Math.max(0.02f, ratio)));
            barInner.addView(new View(this), new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.MATCH_PARENT, Math.max(0f, 1f - ratio)));
            bar.addView(barInner, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Dimen.dp(this, 4));
            barLp.topMargin = Dimen.dp(this, Design.SPACE_SM);
            row.addView(bar, barLp);
        }
    }
}
