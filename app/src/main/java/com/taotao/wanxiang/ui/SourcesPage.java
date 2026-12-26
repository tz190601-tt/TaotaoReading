package com.taotao.wanxiang.ui;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;

import com.taotao.wanxiang.MainActivity;
import com.taotao.wanxiang.data.SourceDao;
import com.taotao.wanxiang.data.SourceHealthChecker;
import com.taotao.wanxiang.data.SourceStatsStore;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.source.LoginUrlResolver;
import com.taotao.wanxiang.source.SourceCompatibility;
import com.taotao.wanxiang.source.SourceHealth;
import com.taotao.wanxiang.source.SourceStats;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.Prefs;

import com.taotao.wanxiang.util.UiCopy;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public class SourcesPage extends PageView {

    private volatile String lastCompatibilitySummary = "";

    private static final String UNGROUPED = "未分组";

    private static final String PREF_KEY_GROUP_COLLAPSED = "src_group_collapsed_";

    private final SourceDao sourceDao;

    private int reloadSeq = 0;
    private final List<SourceDao.SourceRow> rows = new ArrayList<>();

    private final Map<String, Integer> typeByUrl = new java.util.HashMap<>();

    private final Map<String, SourceStats.Record> statsByUrl = new java.util.HashMap<>();

    private final Map<String, BookSource> loginByUrl = new java.util.HashMap<>();

    private final ToggleSequencer toggleSequencer = new ToggleSequencer();

    static final class ToggleSequencer {
        private final Map<String, Integer> latest = new java.util.HashMap<>();

        synchronized int next(String url) {
            int seq = latest.containsKey(url) ? latest.get(url) + 1 : 1;
            latest.put(url, seq);
            return seq;
        }

        synchronized boolean isLatest(String url, int seq) {
            Integer cur = latest.get(url);
            return cur != null && cur == seq;
        }

        synchronized int persistIfLatest(String url, int seq,
                                         java.util.function.BooleanSupplier write) {
            if (!isLatest(url, seq)) return 0;
            try {
                return write.getAsBoolean() ? 1 : 2;
            } catch (Exception e) {
                return 2;
            }
        }
    }

    private int typeFilter = 0;
    private TextView filterAllBtn, filterTextBtn, filterComicBtn;

    private final List<Object> display = new ArrayList<>();

    private final Set<String> collapsedGroups = new HashSet<>();
    private ListView list;
    private SourceAdapter adapter;
    private LinearLayout emptyView;
    private LinearLayout filterEmptyView;
    private boolean sourcesLoaded;
    private LinearLayout header;

    private TextView healthBtn;
    private TextView healthStatus;
    private final AtomicBoolean healthRunning = new AtomicBoolean(false);
    private final AtomicBoolean healthCancel = new AtomicBoolean(false);

    public SourcesPage(Context context) {
        super(context);
        sourceDao = new SourceDao(context);
        buildUi(context);
        reload();
    }

    private void buildUi(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        int padH = Dimen.dp(ctx, Design.SPACE_PAGE);

        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH, Dimen.dp(ctx, Design.HEADER_BOTTOM));
        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.ImageView back = new android.widget.ImageView(ctx);
        back.setImageDrawable(Icons.of(ctx, Icons.BACK, Design.textPrimary, 24));
        back.setContentDescription("返回");
        int backSize = Dimen.dp(ctx, 40);
        back.setLayoutParams(new LinearLayout.LayoutParams(backSize, backSize));
        back.setPadding(Dimen.dp(ctx, 8), Dimen.dp(ctx, 8), Dimen.dp(ctx, 8), Dimen.dp(ctx, 8));
        back.setBackground(Widgets.glassPillBg(ctx));
        back.setClickable(true);
        back.setFocusable(true);
        back.setOnClickListener(v -> {
            if (ctx instanceof Activity) ((Activity) ctx).finish();
        });
        titleRow.addView(back);
        TextView title = Widgets.pageTitle(ctx, "书源管理");
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        titleRow.addView(title, titleLp);
        header.addView(titleRow);
        root.addView(header);

        LinearLayout buttons = new LinearLayout(ctx);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        TextView fileBtn = Widgets.primaryButton(ctx, "从文件导入");
        fileBtn.setOnClickListener(v -> startFileImport());
        TextView pasteBtn = Widgets.ghostButton(ctx, "粘贴导入");
        pasteBtn.setOnClickListener(v -> showPasteDialog());
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        b2.leftMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        buttons.addView(fileBtn, b1);
        buttons.addView(pasteBtn, b2);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        header.addView(buttons, blp);

        LinearLayout actionRow = new LinearLayout(ctx);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        filterAllBtn = filterChip(ctx, "全部", 0);
        filterTextBtn = filterChip(ctx, "文字", 1);
        filterComicBtn = filterChip(ctx, "漫画", 2);
        actionRow.addView(filterAllBtn);
        LinearLayout.LayoutParams f2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        f2.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
        actionRow.addView(filterTextBtn, f2);
        LinearLayout.LayoutParams f3 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        f3.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
        actionRow.addView(filterComicBtn, f3);
        actionRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
        healthBtn = Widgets.text(ctx, "书源体检", Design.TEXT_SUB, Design.textPrimary, false);
        healthBtn.setGravity(Gravity.CENTER);
        healthBtn.setSingleLine(true);
        healthBtn.setPadding(Dimen.dp(ctx, 14), Dimen.dp(ctx, 6), Dimen.dp(ctx, 14), Dimen.dp(ctx, 6));
        healthBtn.setBackground(Widgets.glassPillBg(ctx));
        healthBtn.setClickable(true);
        healthBtn.setOnClickListener(v -> onHealthButton());
        actionRow.addView(healthBtn);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        header.addView(actionRow, alp);
        refreshFilterChips();

        healthStatus = Widgets.text(ctx, "", Design.TEXT_CAPTION, Design.textTertiary, false);
        healthStatus.setVisibility(GONE);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = Dimen.dp(ctx, Design.SPACE_SM);
        header.addView(healthStatus, hlp);

        list = new ListView(ctx);
        list.setDivider(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        list.setDividerHeight(Dimen.dp(ctx, Design.SPACE_ITEM));
        list.setPadding(padH, Dimen.dp(ctx, Design.HEADER_BOTTOM), padH, Dimen.dp(ctx, Design.SPACE_SECTION));
        list.setClipToPadding(false);
        adapter = new SourceAdapter(ctx);
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        emptyView = Widgets.emptyState(ctx, Icons.TAB_SOURCE, "暂无书源", null);
        emptyView.setVisibility(GONE);

        root.addView(emptyView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        filterEmptyView = Widgets.emptyState(ctx, Icons.TAB_SOURCE, "暂无此类书源", null);
        filterEmptyView.setVisibility(GONE);
        root.addView(filterEmptyView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    @Override
    public void onInsetsChanged(int topInsetPx, int bottomSpacePx) {
        super.onInsetsChanged(topInsetPx, bottomSpacePx);
        if (header != null) {
            header.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE),
                    topInsetPx + Dimen.dp(getContext(), Design.HEADER_TOP),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), Design.HEADER_BOTTOM));
        }
        if (list != null) {
            list.setPadding(Dimen.dp(getContext(), Design.SPACE_PAGE), Dimen.dp(getContext(), Design.HEADER_BOTTOM),
                    Dimen.dp(getContext(), Design.SPACE_PAGE), bottomSpacePx);
        }
    }

    @Override
    public void onShown() {
        reload();
    }

    private void setHealthStatus(String text) {
        if (healthStatus == null) return;
        healthStatus.setText(text);
        healthStatus.setVisibility(text == null || text.isEmpty() ? GONE : VISIBLE);
    }

    private TextView filterChip(Context ctx, String label, final int filter) {
        TextView t = Widgets.text(ctx, label, Design.TEXT_SUB, Design.textSecondary, false);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        int ph = Dimen.dp(ctx, 14);
        int pv = Dimen.dp(ctx, 6);
        t.setPadding(ph, pv, ph, pv);
        t.setClickable(true);
        t.setOnClickListener(v -> {
            if (typeFilter == filter) return;
            typeFilter = filter;
            refreshFilterChips();
            rebuildDisplay();
            adapter.notifyDataSetChanged();
            updateEmptyState();
        });
        return t;
    }

    private void refreshFilterChips() {
        if (filterAllBtn == null) return;
        TextView[] chips = {filterAllBtn, filterTextBtn, filterComicBtn};
        for (int i = 0; i < chips.length; i++) {
            Widgets.styleFilterChip(chips[i], typeFilter == i);
        }
    }

    private void updateEmptyState() {
        if (!sourcesLoaded || emptyView == null || filterEmptyView == null
                || list == null) {
            return;
        }
        emptyView.setVisibility(rows.isEmpty() ? VISIBLE : GONE);
        filterEmptyView.setVisibility(
                !rows.isEmpty() && display.isEmpty() ? VISIBLE : GONE);
        list.setVisibility(display.isEmpty() ? GONE : VISIBLE);
    }

    private boolean isComicRow(SourceDao.SourceRow r) {
        Integer t = typeByUrl.get(r.url);
        return t != null && ComicLabels.isComicType(t);
    }

    public void reload() {
        final int seq = ++reloadSeq;
        App.io().execute(() -> {
            List<SourceDao.SourceRow> all = sourceDao.listAll();

            Map<String, Integer> types = new java.util.HashMap<>();
            Map<String, BookSource> logins = new java.util.HashMap<>();
            for (SourceDao.SourceRow r : all) {
                int t = 0;
                try {
                    if (r.rawJson != null && !r.rawJson.isEmpty()) {
                        BookSource parsed = BookSource.parse(r.rawJson);
                        t = parsed.bookSourceType;

                        if (LoginUrlResolver.hasLogin(parsed)) {
                            logins.put(r.url, parsed);
                        }
                    }
                } catch (Exception ignored) {

                }
                types.put(r.url, t);
            }

            List<String> statUrls = new ArrayList<>();
            for (SourceDao.SourceRow r : all) {
                statUrls.add(r.url);
            }
            final Map<String, SourceStats.Record> stats =
                    SourceStatsStore.loadAll(getContext(), statUrls);
            App.onMain(() -> {
                if (seq != reloadSeq || !isAttachedToWindow()) return;
                rows.clear();
                rows.addAll(all);
                typeByUrl.clear();
                typeByUrl.putAll(types);
                statsByUrl.clear();
                statsByUrl.putAll(stats);
                loginByUrl.clear();
                loginByUrl.putAll(logins);
                rebuildDisplay();
                adapter.notifyDataSetChanged();
                if (!all.isEmpty() && getContext() instanceof MainActivity) {
                    ((MainActivity) getContext()).setPageFog(0, all.get(0).name);
                }
                if (!healthRunning.get()) {
                    setHealthStatus(healthSummaryText(all, stats));
                }
                sourcesLoaded = true;
                updateEmptyState();
            });
        });
    }

    private static String healthSummaryText(List<SourceDao.SourceRow> all,
                                              Map<String, SourceStats.Record> stats) {
        int ok = 0, slow = 0, dead = 0;
        for (SourceDao.SourceRow r : all) {
            if (r.healthTime <= 0) continue;
            switch (SourceHealth.statusFromCode(r.healthStatus)) {
                case OK: ok++; break;
                case SLOW: slow++; break;
                case DEAD: dead++; break;
                default: break;
            }
        }
        StringBuilder sb = new StringBuilder();
        if (ok + slow + dead > 0) {
            sb.append("上次体检：正常 ").append(ok)
                    .append(" · 慢 ").append(slow)
                    .append(" · 失效 ").append(dead);
        }
        java.util.Collection<SourceStats.Record> records =
                stats == null ? null : stats.values();
        int contentRate = SourceStats.aggregatePercent(records, SourceStats.Ring.CONTENT);
        int tocRate = SourceStats.aggregatePercent(records, SourceStats.Ring.TOC);
        int unhealthy = SourceStats.unhealthyCount(records);
        if (contentRate >= 0 || tocRate >= 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("真机成功率");
            if (tocRate >= 0) sb.append(" 目录 ").append(tocRate).append("%");
            if (contentRate >= 0) sb.append(" 正文 ").append(contentRate).append("%");
        }
        if (unhealthy > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("连续失败源 ").append(unhealthy);
        }
        return sb.toString();
    }

    private static String healthLabel(SourceDao.SourceRow r) {
        SourceHealth.Status st = SourceHealth.statusFromCode(r.healthStatus);
        String when = new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT)
                .format(new Date(r.healthTime));
        switch (st) {
            case OK:
                return "正常 · " + r.healthMs + "ms · " + when + " 检查";
            case SLOW:
                return "慢 · " + (r.healthMs >= 1000
                        ? String.format(Locale.ROOT, "%.1fs", r.healthMs / 1000.0)
                        : r.healthMs + "ms") + " · " + when + " 检查";
            case DEAD:
                return "失效 · " + when + " 检查";
            default:
                return "";
        }
    }

    private void onHealthButton() {
        if (healthRunning.get()) {
            healthCancel.set(true);
            setHealthStatus("正在取消体检…");
            return;
        }
        final Context ctx = getContext();
        final List<SourceDao.SourceRow> targets = new ArrayList<>();
        for (SourceDao.SourceRow r : rows) {
            if (r.enabled) {
                targets.add(r);
            }
        }
        if (targets.isEmpty()) {
            Widgets.toast(ctx, "没有已启用的书源可体检");
            return;
        }
        healthCancel.set(false);
        healthRunning.set(true);
        healthBtn.setText("取消体检");
        setHealthStatus("体检中… 已检 0/共 " + targets.size());
        App.io().execute(() -> {
            List<SourceHealthChecker.Result> results = SourceHealthChecker.check(
                    targets,
                    (done, total) -> App.onMain(() -> {

                        if (isAttachedToWindow() && healthRunning.get() && !healthCancel.get()) {
                            setHealthStatus("体检中… 已检 " + done + "/共 " + total);
                        }
                    }),
                    healthCancel);
            if (results == null) {

                App.onMain(() -> {
                    healthRunning.set(false);
                    if (!isAttachedToWindow()) return;
                    healthBtn.setText("书源体检");
                    setHealthStatus("");
                    Widgets.toast(ctx, "书源体检进行中");
                });
                return;
            }

            List<SourceDao.HealthUpdate> updates = new ArrayList<>();
            int ok = 0, slow = 0, dead = 0;
            for (SourceHealthChecker.Result res : results) {
                updates.add(new SourceDao.HealthUpdate(res.url,
                        SourceHealth.codeOf(res.status), res.elapsedMs, res.checkedAt));
                switch (res.status) {
                    case OK: ok++; break;
                    case SLOW: slow++; break;
                    case DEAD: dead++; break;
                    default: break;
                }
            }

            int saved = sourceDao.updateHealthBatch(updates);
            final boolean wasCancelled = healthCancel.get();
            final int fOk = ok, fSlow = slow, fDead = dead, fTotal = results.size();
            final int fSaved = saved;
            App.onMain(() -> {
                healthRunning.set(false);
                if (!isAttachedToWindow()) {
                    return;
                }
                healthBtn.setText("书源体检");
                if (fSaved < fTotal) {
                    Widgets.toast(ctx, "体检结果保存失败（" + fSaved + "/" + fTotal
                            + "），请重试体检");
                } else {
                    Widgets.toast(ctx, wasCancelled
                            ? "体检已取消，已检 " + fTotal + " 个的结果已保存"
                            : "体检完成：正常 " + fOk + " · 慢 " + fSlow + " · 失效 " + fDead);
                }
                reload();
            });
        });
    }

    private void startFileImport() {
        Context ctx = getContext();
        if (!(ctx instanceof Activity)) return;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/json", "text/plain", "text/*"});
        try {
            ((Activity) ctx).startActivityForResult(intent, MainActivity.REQ_IMPORT_SOURCE);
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
                    if (in == null) throw new Exception("无法打开文件");
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    long total = 0;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > 20 * 1024 * 1024) throw new Exception("文件过大");
                        bos.write(buf, 0, n);
                    }
                    text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                }
                final String importText = text;
                if (com.taotao.wanxiang.data.AggregateImporter.isAggregate(importText)) {
                    App.onMain(() -> AggregateImportUi.tryHandle(
                            ctx, importText, this::reload));
                    return;
                }
                int[] res = importJson(text);
                App.onMain(() -> {
                    String line = ComicLabels.importResultLine(res[0], res[1]);
                    String summary = lastCompatibilitySummary;
                    String msg = !line.isEmpty() ? line : "没有解析到有效书源";
                    if (!summary.isEmpty()) msg += "\n" + summary;
                    Widgets.toastLong(ctx, msg);
                    reload();
                });
            } catch (Exception e) {
                App.onMain(() -> Widgets.toastLong(ctx, UiCopy.fail("导入", e)));
            }
        });
    }

    private void showPasteDialog() {
        Context ctx = getContext();
        EditText input = new EditText(ctx);
        input.setHint("粘贴书源或聚合源 JSON");
        input.setTextSize(Design.TEXT_SUB);
        input.setTextColor(Design.textPrimary);

        input.setHintTextColor(Design.textTertiary);
        input.setMinLines(6);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setBackground(Widgets.roundedBg(Design.surfaceAlt, Design.RADIUS_BUTTON, ctx));
        int pad = Dimen.dp(ctx, Design.SPACE_ITEM);
        input.setPadding(pad, pad, pad, pad);

        new GlassDialog.Builder(ctx)
                .title("粘贴导入书源")
                .content(input)
                .negative("取消", null)
                .positive("导入", () -> {
                    String text = input.getText() == null ? "" : input.getText().toString();
                    if (AggregateImportUi.tryHandle(ctx, text, this::reload)) {
                        return;
                    }
                    App.io().execute(() -> {
                        int[] res = importJson(text);
                        App.onMain(() -> {
                            String line = ComicLabels.importResultLine(res[0], res[1]);
                            String summary = lastCompatibilitySummary;
                            String msg = !line.isEmpty()
                                    ? line : "没有解析到有效书源，检查 JSON 格式";
                            if (!summary.isEmpty()) msg += "\n" + summary;
                            Widgets.toastLong(ctx, msg);
                            reload();
                        });
                    });
                })
                .show();
    }

    private int[] importJson(String text) {
        if (text == null || text.trim().isEmpty()) return new int[]{0, 0};
        List<BookSource> sources;
        try {
            sources = BookSource.parseArray(text);
        } catch (Exception e) {
            return new int[]{0, 0};
        }

        java.util.Map<String, BookSource> dedup = new java.util.LinkedHashMap<>();
        for (BookSource s : sources) {
            if (s.bookSourceUrl != null) dedup.put(s.bookSourceUrl, s);
        }
        sources = new ArrayList<>(dedup.values());
        List<SourceDao.SourceRow> rows = new ArrayList<SourceDao.SourceRow>();
        int comics = 0;
        lastCompatibilitySummary = SourceCompatibility.summarizeBatch(sources);
        for (BookSource s : sources) {
            SourceDao.SourceRow row = new SourceDao.SourceRow();
            row.url = s.bookSourceUrl;
            row.name = s.bookSourceName;
            row.group = s.bookSourceGroup;
            row.enabled = s.enabled;
            row.rawJson = s.rawJson;
            rows.add(row);
            if (s.isComic()) comics++;
        }
        int saved = sourceDao.upsertAll(rows);

        return new int[]{saved, Math.min(comics, saved)};
    }

    private void confirmDelete(SourceDao.SourceRow row) {
        Context ctx = getContext();
        GlassDialog.confirmDanger(ctx, "删除书源",
                "确定要删除书源「" + (row.name == null ? row.url : row.name) + "」吗？",
                "删除", () -> {
                    App.io().execute(() -> {
                        sourceDao.delete(row.url);
                        App.onMain(() -> {
                            Widgets.toast(ctx, "已删除");
                            reload();
                        });
                    });
                });
    }

    private void openLogin(BookSource src) {
        Context ctx = getContext();
        LoginUrlResolver.Result res = LoginUrlResolver.resolve(src);
        switch (res.kind) {
            case WEBVIEW: {
                Intent intent = new Intent(ctx, SourceLoginActivity.class);
                intent.putExtra(SourceLoginActivity.EXTRA_SOURCE_KEY, src.bookSourceUrl);
                intent.putExtra(SourceLoginActivity.EXTRA_SOURCE_NAME, src.bookSourceName);
                intent.putExtra(SourceLoginActivity.EXTRA_LOGIN_URL, res.url);
                ctx.startActivity(intent);
                break;
            }
            case UNSUPPORTED:
                GlassDialog.info(ctx, "该书源的登录暂不支持", res.reason);
                break;
            default:
                Widgets.toast(ctx, "该书源没有登录配置");
                break;
        }
    }

    private static final class GroupHeader {
        final String group;
        final int count;
        final int enabledCount;

        GroupHeader(String group, int count, int enabledCount) {
            this.group = group;
            this.count = count;
            this.enabledCount = enabledCount;
        }
    }

    private static String groupNameOf(SourceDao.SourceRow r) {
        return r.group == null || r.group.trim().isEmpty() ? UNGROUPED : r.group.trim();
    }

    private boolean isGroupCollapsedPersisted(String group) {
        return Prefs.getBool(getContext(), PREF_KEY_GROUP_COLLAPSED + group, false);
    }

    private void persistGroupCollapsed(String group, boolean collapsed) {
        Prefs.putBool(getContext(), PREF_KEY_GROUP_COLLAPSED + group, collapsed);
    }

    private void rebuildDisplay() {
        display.clear();
        Map<String, List<SourceDao.SourceRow>> byGroup = new LinkedHashMap<>();
        for (SourceDao.SourceRow r : rows) {

            if (typeFilter == 1 && isComicRow(r)) continue;
            if (typeFilter == 2 && !isComicRow(r)) continue;
            String g = groupNameOf(r);
            List<SourceDao.SourceRow> bucket = byGroup.get(g);
            if (bucket == null) {
                bucket = new ArrayList<>();
                byGroup.put(g, bucket);
            }
            bucket.add(r);
        }
        List<String> order = new ArrayList<>(byGroup.keySet());
        if (order.remove(UNGROUPED)) {
            order.add(UNGROUPED);
        }

        collapsedGroups.clear();
        for (String g : order) {
            if (isGroupCollapsedPersisted(g)) {
                collapsedGroups.add(g);
            }
        }
        for (String g : order) {
            List<SourceDao.SourceRow> bucket = byGroup.get(g);
            int enabledInGroup = 0;
            for (SourceDao.SourceRow r : bucket) {
                if (r.enabled) enabledInGroup++;
            }
            display.add(new GroupHeader(g, bucket.size(), enabledInGroup));
            if (!collapsedGroups.contains(g)) {
                display.addAll(bucket);
            }
        }
    }

    private void toggleGroup(String group) {

        boolean collapsed = !isGroupCollapsedPersisted(group);
        persistGroupCollapsed(group, collapsed);
        if (collapsed) {
            collapsedGroups.add(group);
        } else {
            collapsedGroups.remove(group);
        }
        rebuildDisplay();
        adapter.notifyDataSetChanged();
    }

    private static final class HeaderHolder {
        TextView label;
        TextView meta;
        TextView arrow;
    }

    private static final class SourceHolder {
        TextView name;
        TextView badge;
        TextView url;
        Switch toggle;
        TextView loginBtn;
        android.widget.ImageView delIcon;
    }

    private class SourceAdapter extends BaseAdapter {
        private static final int TYPE_HEADER = 0;
        private static final int TYPE_SOURCE = 1;

        private final Context ctx;

        SourceAdapter(Context ctx) { this.ctx = ctx; }

        @Override public int getCount() { return display.size(); }
        @Override public Object getItem(int position) { return display.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public int getViewTypeCount() { return 2; }

        @Override
        public int getItemViewType(int position) {
            return display.get(position) instanceof GroupHeader ? TYPE_HEADER : TYPE_SOURCE;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (getItemViewType(position) == TYPE_HEADER) {
                return headerView((GroupHeader) display.get(position), convertView);
            }
            return sourceView((SourceDao.SourceRow) display.get(position), convertView);
        }

        private View headerView(final GroupHeader h, View convertView) {
            LinearLayout row;
            HeaderHolder holder;
            if (convertView != null && convertView.getTag() instanceof HeaderHolder) {
                row = (LinearLayout) convertView;
                holder = (HeaderHolder) convertView.getTag();
            } else {

                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Widgets.cardBg(ctx, Design.surfaceAlt));

                int hp = Dimen.dp(ctx, Design.SPACE_ITEM);
                row.setPadding(hp, hp, hp, hp);
                row.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                row.setClickable(true);
                holder = new HeaderHolder();
                LinearLayout texts = new LinearLayout(ctx);
                texts.setOrientation(LinearLayout.VERTICAL);
                holder.label = Widgets.text(ctx, "", Design.TEXT_BODY, Design.textPrimary, true);
                holder.label.setMaxLines(1);
                holder.label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                texts.addView(holder.label);
                holder.meta = Widgets.text(ctx, "", Design.TEXT_CAPTION, Design.textTertiary, false);
                holder.meta.setVisibility(GONE);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                mlp.topMargin = Dimen.dp(ctx, 2);
                texts.addView(holder.meta, mlp);
                row.addView(texts, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                holder.arrow = Widgets.text(ctx, "", Design.TEXT_BODY, Design.textSecondary, false);
                holder.arrow.setGravity(Gravity.CENTER);
                row.addView(holder.arrow);
                row.setTag(holder);
            }
            boolean collapsed = collapsedGroups.contains(h.group);
            holder.label.setText(h.group);
            holder.arrow.setText(collapsed ? "▸" : "▾");
            row.setOnClickListener(v -> toggleGroup(h.group));
            return row;
        }

        private View sourceView(final SourceDao.SourceRow r, View convertView) {
            LinearLayout row;
            SourceHolder holder;
            if (convertView != null && convertView.getTag() instanceof SourceHolder) {
                row = (LinearLayout) convertView;
                holder = (SourceHolder) convertView.getTag();
            } else {

                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Widgets.cardBg(ctx, Design.surface));
                int p = Dimen.dp(ctx, Design.SPACE_ITEM);
                row.setPadding(p, p, Dimen.dp(ctx, Design.SPACE_SM), p);
                row.setLayoutParams(new android.widget.AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                holder = new SourceHolder();
                LinearLayout texts = new LinearLayout(ctx);
                texts.setOrientation(LinearLayout.VERTICAL);

                LinearLayout nameRow = new LinearLayout(ctx);
                nameRow.setOrientation(LinearLayout.HORIZONTAL);
                nameRow.setGravity(Gravity.CENTER_VERTICAL);
                holder.name = Widgets.text(ctx, "", Design.TEXT_BODY + 1f, Design.textPrimary, true);
                holder.name.setMaxLines(1);
                holder.name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                nameRow.addView(holder.name, new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                holder.badge = Widgets.comicBadge(ctx);
                holder.badge.setVisibility(GONE);
                LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                blp2.leftMargin = Dimen.dp(ctx, Design.SPACE_SM);
                nameRow.addView(holder.badge, blp2);
                texts.addView(nameRow);
                holder.url = Widgets.text(ctx, "", Design.TEXT_CAPTION, Design.textTertiary, false);
                holder.url.setMaxLines(1);
                holder.url.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                ulp.topMargin = Dimen.dp(ctx, 2);
                texts.addView(holder.url, ulp);
                row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                holder.loginBtn = Widgets.ghostButton(ctx, "登录");
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                llp.rightMargin = Dimen.dp(ctx, Design.SPACE_SM);
                row.addView(holder.loginBtn, llp);

                holder.toggle = Widgets.modernSwitch(ctx);
                row.addView(holder.toggle);

                holder.delIcon = new android.widget.ImageView(ctx);
                holder.delIcon.setImageDrawable(Icons.of(ctx, Icons.TRASH, Design.danger, 20));
                holder.delIcon.setContentDescription("删除书源");
                holder.delIcon.setBackground(Widgets.pressBg(ctx, Design.surfaceAlt, Design.RADIUS_PILL));
                holder.delIcon.setClickable(true);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        Dimen.dp(ctx, 36), Dimen.dp(ctx, 36));
                holder.delIcon.setPadding(Dimen.dp(ctx, Design.SPACE_SM), Dimen.dp(ctx, Design.SPACE_SM), Dimen.dp(ctx, Design.SPACE_SM), Dimen.dp(ctx, Design.SPACE_SM));
                row.addView(holder.delIcon, dlp);
                row.setTag(holder);
            }
            holder.name.setText(r.name == null || r.name.isEmpty() ? "(未命名书源)" : r.name);
            holder.badge.setVisibility(isComicRow(r) ? VISIBLE : GONE);

            StringBuilder sub = new StringBuilder(r.url == null ? "" : r.url);
            int subLines = 1;
            if (r.healthTime > 0) {
                sub.append("\n").append(healthLabel(r));
                subLines++;
            }
            String statsLine = SourceStatsStore.summaryLine(statsByUrl.get(r.url));
            if (!statsLine.isEmpty()) {
                sub.append("\n").append(statsLine);
                subLines++;
            }
            holder.url.setMaxLines(subLines);
            holder.url.setText(sub.toString());
            holder.toggle.setOnCheckedChangeListener(null);
            holder.toggle.setChecked(r.enabled);
            holder.toggle.setContentDescription(
                    (r.name == null || r.name.isEmpty() ? "书源" : r.name) + " 启用开关");
            holder.toggle.setOnCheckedChangeListener((btn, checked) -> {

                r.enabled = checked;
                final int seq = toggleSequencer.next(r.url);
                App.io().execute(() -> {
                    final int persisted = toggleSequencer.persistIfLatest(r.url, seq,
                            () -> sourceDao.setEnabled(r.url, checked));
                    if (persisted == 0) return;
                    App.onMain(() -> {
                        if (!toggleSequencer.isLatest(r.url, seq)) {
                            return;
                        }
                        if (persisted == 1) {
                            Widgets.toast(ctx, checked ? "已启用" : "已停用");
                        } else {
                            r.enabled = !checked;
                            adapter.notifyDataSetChanged();
                            Widgets.toast(ctx, "保存失败，已还原");
                        }
                    });
                });
            });
            holder.delIcon.setOnClickListener(v -> confirmDelete(r));

            final BookSource parsed = loginByUrl.get(r.url);
            if (parsed != null) {
                holder.loginBtn.setVisibility(VISIBLE);
                holder.loginBtn.setOnClickListener(v -> openLogin(parsed));
            } else {
                holder.loginBtn.setVisibility(GONE);
                holder.loginBtn.setOnClickListener(null);
            }
            return row;
        }
    }
}
