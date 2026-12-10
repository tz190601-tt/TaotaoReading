package com.taotao.reading.ui;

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

import com.taotao.reading.MainActivity;
import com.taotao.reading.data.SourceDao;
import com.taotao.reading.data.SourceHealthChecker;
import com.taotao.reading.data.SourceStatsStore;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.source.LoginUrlResolver;
import com.taotao.reading.source.SourceCompatibility;
import com.taotao.reading.source.SourceHealth;
import com.taotao.reading.source.SourceStats;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;
import com.taotao.reading.util.Prefs;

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

/** 书源页：导入（文件/粘贴）、启用停用、删除。本应用不内置任何书源。 */
public class SourcesPage extends PageView {

    private volatile String lastCompatibilitySummary = "";

    /** group 为空/空白的书源归入此组，恒排最后。 */
    private static final String UNGROUPED = "未分组";

    /**
     * 分组折叠状态的 SharedPreferences key 前缀：完整 key = 前缀 + 组名，值为 boolean
     * （true=折叠）。存于 Prefs 的 taotao_settings 文件。未记录过的组默认 false=展开，
     * 与旧版默认行为一致。组被删除/改名后残留的记录无害，不做清理。
     */
    private static final String PREF_KEY_GROUP_COLLAPSED = "src_group_collapsed_";

    private final SourceDao sourceDao;
    /** reload 序号：连续 reload 时只认最后一次结果，防旧查询后到覆盖新状态。 */
    private int reloadSeq = 0;
    private final List<SourceDao.SourceRow> rows = new ArrayList<>();
    /**
     * 书源类型缓存（v2.2.0）：url → Legado bookSourceType。reload 的后台
     * 线程里逐行 parse rawJson 算好（主线程 parse 在千级源规模下会冻屏，
     * 与发现页搜索备源同口径），徽标与类型筛选都只读这张表。
     */
    private final Map<String, Integer> typeByUrl = new java.util.HashMap<>();
    /** 真机四环统计快照（v2.3.16）：reload 时后台加载，主线程只读，供行副标题展示。 */
    private final Map<String, SourceStats.Record> statsByUrl = new java.util.HashMap<>();
    /** 类型筛选（v2.2.0）：0=全部、1=文字、2=漫画；只影响展示，不动启用状态与体检范围。 */
    private int typeFilter = 0;
    private TextView filterAllBtn, filterTextBtn, filterComicBtn;
    /** 展示列表：GroupHeader 与 SourceRow 混合，由 rebuildDisplay() 按 rows + 折叠状态重建。 */
    private final List<Object> display = new ArrayList<>();
    /**
     * 已折叠的组名（内存缓存）。权威来源是 SharedPreferences：
     * rebuildDisplay() 每次重建展示列表前都会按持久化值刷新本集合，
     * toggleGroup() 切换时先写回持久化再刷新，因此切 Tab 重渲染、
     * 页面/进程重建都不会丢失折叠状态。
     */
    private final Set<String> collapsedGroups = new HashSet<>();
    private ListView list;
    private SourceAdapter adapter;
    private LinearLayout emptyView;
    private TextView countText;
    private LinearLayout header;
    /** 书源体检（v1.9.0）：入口按钮与状态/进度文案；运行态守卫防重复发起。 */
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

        // v2.2.3 顶部入口区重整：标题/计数/说明、导入按钮行、筛选+体检
        // 操作行、体检状态行全部收进同一个 header 容器（旧版是四个独立
        // 容器各带一份左右 padding 与参差的上下 padding，行距不一、体检
        // 按钮单独悬一行）。现在全区共用 header 的一对左右边距（与下方
        // 列表卡片同为 SPACE_PAGE），行间统一 SPACE_ITEM 节奏：
        //   标题 → 计数 → 说明 →（12dp）导入按钮行 →（12dp）操作行
        //   （左：全部/文字/漫画 chips；右：书源体检）→（8dp）体检状态
        // 操作行内 chips 与体检按钮同高同基线：体检按钮改用与 chip 相同
        // 的字号/内距胶囊样式（旧 ghostButton 高 43dp、chip 仅 28dp，
        // 同行必然高低错位），靠右对齐、主文字色与筛选 chip 区分。
        header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(padH, Dimen.dp(ctx, Design.HEADER_TOP), padH, Dimen.dp(ctx, Design.HEADER_BOTTOM));
        header.addView(Widgets.pageTitle(ctx, "书源"));
        countText = Widgets.text(ctx, "", Design.TEXT_META, Design.textSecondary, false); // v2.0.1：同书架计数行口径
        header.addView(countText);
        header.addView(Widgets.text(ctx, "本应用不内置任何书源，导入你信任的 Legado 格式书源 JSON 即可使用。",
                Design.TEXT_CAPTION, Design.textTertiary, false));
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

        // 操作行：左 = 类型筛选 chips（v2.2.0：全部/文字/漫画 单选切换，
        // 漫画源可单独筛出核对）；右 = 书源体检入口（v1.9.0）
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
        healthBtn.setPadding(Dimen.dp(ctx, 14), Dimen.dp(ctx, 5), Dimen.dp(ctx, 14), Dimen.dp(ctx, 5));
        healthBtn.setBackground(Widgets.pressBg(ctx, Design.surfaceAlt, Design.RADIUS_PILL));
        healthBtn.setClickable(true);
        healthBtn.setOnClickListener(v -> onHealthButton());
        actionRow.addView(healthBtn);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Dimen.dp(ctx, Design.SPACE_ITEM);
        header.addView(actionRow, alp);
        refreshFilterChips();

        // 体检摘要/进度行：无内容时 GONE 不占位（旧版空行也留着一行高，
        // 入口区显空荡）；有体检结果/进行中时才出现，全宽单行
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

        emptyView = Widgets.emptyState(ctx, Icons.TAB_SOURCE, "还没有书源",
                "导入书源后，就能在「发现」里搜书了");
        emptyView.setVisibility(GONE);
        // 空状态必须进 root 的纵向流（占列表的剩余空间），不能整页覆盖，
        // 否则会与头部标题/说明和导入按钮行重叠（v0.2 真机截图实锤）。
        root.addView(emptyView, new LinearLayout.LayoutParams(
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

    /** 类型筛选 chip：点击切换筛选并重建展示列表（筛选状态不持久化，页面重建回「全部」）。 */
    /** 体检状态行统一入口：空文案时 GONE 不占位，非空时显示（v2.2.3）。 */
    private void setHealthStatus(String text) {
        if (healthStatus == null) return;
        healthStatus.setText(text);
        healthStatus.setVisibility(text == null || text.isEmpty() ? GONE : VISIBLE);
    }

    private TextView filterChip(Context ctx, String label, final int filter) {
        TextView t = Widgets.text(ctx, label, Design.TEXT_SUB, Design.textSecondary, false);
        t.setGravity(Gravity.CENTER);
        int ph = Dimen.dp(ctx, 14);
        int pv = Dimen.dp(ctx, 5);
        t.setPadding(ph, pv, ph, pv);
        t.setClickable(true);
        t.setOnClickListener(v -> {
            if (typeFilter == filter) return;
            typeFilter = filter;
            refreshFilterChips();
            rebuildDisplay();
            adapter.notifyDataSetChanged();
        });
        return t;
    }

    /** 按当前筛选刷新三个 chip 的选中造型（选中 = accent 实底白字）。 */
    private void refreshFilterChips() {
        if (filterAllBtn == null) return;
        TextView[] chips = {filterAllBtn, filterTextBtn, filterComicBtn};
        for (int i = 0; i < chips.length; i++) {
            boolean selected = typeFilter == i;
            chips[i].setBackground(Widgets.roundedBg(
                    selected ? Design.accent : Design.surfaceAlt, Design.RADIUS_PILL, getContext()));
            chips[i].setTextColor(selected ? 0xFFFFFFFF : Design.textSecondary);
        }
    }

    /** 某行是否漫画源（只读 reload 时算好的类型表；未知按文字处理）。 */
    private boolean isComicRow(SourceDao.SourceRow r) {
        Integer t = typeByUrl.get(r.url);
        return t != null && ComicLabels.isComicType(t);
    }

    public void reload() {
        final int seq = ++reloadSeq;
        App.io().execute(() -> {
            List<SourceDao.SourceRow> all = sourceDao.listAll();
            // v2.2.0：类型表在后台线程算（逐行 parse rawJson），主线程只读
            Map<String, Integer> types = new java.util.HashMap<>();
            int comics = 0;
            for (SourceDao.SourceRow r : all) {
                int t = 0;
                try {
                    if (r.rawJson != null && !r.rawJson.isEmpty()) {
                        t = BookSource.parse(r.rawJson).bookSourceType;
                    }
                } catch (Exception ignored) {
                    // rawJson 损坏按文字处理，与 parseRowSource 的兜底口径一致
                }
                types.put(r.url, t);
                if (ComicLabels.isComicType(t)) comics++;
            }
            // v2.3.16：真机四环统计快照同在后台加载（SP 读取），主线程只读
            List<String> statUrls = new ArrayList<>();
            for (SourceDao.SourceRow r : all) {
                statUrls.add(r.url);
            }
            final Map<String, SourceStats.Record> stats =
                    SourceStatsStore.loadAll(getContext(), statUrls);
            final int comicTotal = comics;
            App.onMain(() -> {
                if (seq != reloadSeq || !isAttachedToWindow()) return; // 已有更新的 reload，旧结果丢弃
                rows.clear();
                rows.addAll(all);
                typeByUrl.clear();
                typeByUrl.putAll(types);
                statsByUrl.clear();
                statsByUrl.putAll(stats);
                rebuildDisplay();
                adapter.notifyDataSetChanged();
                long enabled = all.stream().filter(r -> r.enabled).count();
                countText.setText(ComicLabels.sourceCountLine(all.size(), comicTotal, enabled));
                if (!healthRunning.get()) {
                    setHealthStatus(healthSummaryText(all));
                }
                emptyView.setVisibility(all.isEmpty() ? VISIBLE : GONE);
                list.setVisibility(all.isEmpty() ? GONE : VISIBLE);
            });
        });
    }

    // ---------- 书源体检（v1.9.0） ----------

    /** 体检汇总文案：有体检记录时给「上次体检：正常 A · 慢 B · 失效 C」，无记录为空串。 */
    private static String healthSummaryText(List<SourceDao.SourceRow> all) {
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
        if (ok + slow + dead == 0) {
            return "";
        }
        return "上次体检：正常 " + ok + " · 慢 " + slow + " · 失效 " + dead
                + "（失效源搜索时自动跳过）";
    }

    /** 单行体检标记：如「失效 · 12-07 21:30 检查」「慢 · 4.2s · 12-07 21:30 检查」。 */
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
                return "失效 · " + when + " 检查（搜索时跳过，可重新体检）";
            default:
                return "";
        }
    }

    /** 体检按钮：空闲时发起，运行中点按为取消（已检结果仍会落库）。 */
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
                        // v2.0.1：补 attach 守卫，与本页 reload 回调同口径，
                        // 防宿主销毁后对游离 View 改文案
                        if (isAttachedToWindow() && healthRunning.get() && !healthCancel.get()) {
                            setHealthStatus("体检中… 已检 " + done + "/共 " + total);
                        }
                    }),
                    healthCancel);
            // 落库：单事务批量更新 health 三列，只标记不动启用状态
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
            // v2.0.1：检查落库返回值——原先丢弃，落库失败时完成提示仍称
            // 「结果已保存」，属假报；改为按实际保存数披露
            int saved = sourceDao.updateHealthBatch(updates);
            final boolean wasCancelled = healthCancel.get();
            final int fOk = ok, fSlow = slow, fDead = dead, fTotal = results.size();
            final int fSaved = saved;
            App.onMain(() -> {
                healthRunning.set(false);
                if (!isAttachedToWindow()) {
                    return; // v2.0.1：宿主已销毁，不再碰游离 View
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

    // ---------- 导入 ----------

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
            // 无 DocumentsUI 的设备上没有文件选择器可调起，提示即可，绝不闪退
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
                String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
                App.onMain(() -> Widgets.toastLong(ctx, "导入失败：" + msg));
            }
        });
    }

    private void showPasteDialog() {
        Context ctx = getContext();
        EditText input = new EditText(ctx);
        input.setHint("粘贴书源 JSON（单个对象或数组）");
        input.setTextSize(Design.TEXT_SUB);
        input.setTextColor(Design.textPrimary);
        // v2.2.1：与净化规则粘贴导入框（ReplaceRulesActivity.showPasteImportDialog）
        // 对齐三件套——原先缺 hint 色/背景/padding，hint 走默认白色在浅色
        // 输入区底色上几乎看不见（真机实证）
        input.setHintTextColor(Design.textTertiary);
        input.setMinLines(6);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setBackground(Widgets.roundedBg(Design.surfaceAlt, Design.RADIUS_BUTTON, ctx));
        int pad = Dimen.dp(ctx, Design.SPACE_ITEM);
        input.setPadding(pad, pad, pad, pad);
        // content 直接传输入框：GlassDialog 统一负责内容边距，不再套 box 重复加 padding
        new GlassDialog.Builder(ctx)
                .title("粘贴导入书源")
                .content(input)
                .negative("取消", null)
                .positive("导入", () -> {
                    String text = input.getText() == null ? "" : input.getText().toString();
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

    /**
     * 解析并入库，返回 {成功条数, 其中漫画源条数}。坏条目跳过不影响整体。
     * v2.2.0：漫画源与文字源走同一条入库路径（upsertAll 整批事务），
     * 类型只做统计不做区别对待——体检、搜索、发现对两类源一视同仁。
     */
    private int[] importJson(String text) {
        if (text == null || text.trim().isEmpty()) return new int[]{0, 0};
        List<BookSource> sources;
        try {
            sources = BookSource.parseArray(text);
        } catch (Exception e) {
            return new int[]{0, 0};
        }
        // v1.5.1：整批一次事务提交（原逐条 upsert 各自 autocommit）
        // v2.3.19 审查 M12：同批重复 URL 先去重（保留后一条），
        // 导入计数不再虚报、DB 只落一行却报 N 个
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
        // 落库数与解析数不一致（极端情况下整批失败）时漫画数按落库口径封顶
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

    /** 解析行内 rawJson 为 BookSource（失败返回空源，登录入口随之隐藏）。 */
    private BookSource parseRowSource(SourceDao.SourceRow r) {
        try {
            if (r.rawJson != null && !r.rawJson.isEmpty()) {
                return BookSource.parse(r.rawJson);
            }
        } catch (Exception ignored) {
            // rawJson 损坏时按无登录处理
        }
        BookSource empty = new BookSource();
        empty.bookSourceUrl = r.url == null ? "" : r.url;
        return empty;
    }

    /** 打开登录：WEBVIEW 形态进登录页；JS/表单形态给明确提示，不静默失败。 */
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

    // ---------- 分组 ----------

    /** 组头行数据（v2.2.1：补已启用数，组头副信息行展示「N 个 · 已启用 M」）。 */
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

    /** 读某组的持久化折叠状态；无记录时默认 false（展开），保持旧版默认行为。 */
    private boolean isGroupCollapsedPersisted(String group) {
        return Prefs.getBool(getContext(), PREF_KEY_GROUP_COLLAPSED + group, false);
    }

    /** 立即持久化某组的折叠状态（apply 异步落盘，进程被杀前系统会尽量刷盘）。 */
    private void persistGroupCollapsed(String group, boolean collapsed) {
        Prefs.putBool(getContext(), PREF_KEY_GROUP_COLLAPSED + group, collapsed);
    }

    /**
     * 按组重建展示列表：组顺序 = 在 rows 中首次出现顺序，「未分组」恒排最后；
     * 折叠的组只保留组头行。rows 或折叠状态变化后调用。
     */
    private void rebuildDisplay() {
        display.clear();
        Map<String, List<SourceDao.SourceRow>> byGroup = new LinkedHashMap<>();
        for (SourceDao.SourceRow r : rows) {
            // v2.2.0：类型筛选先行——被筛掉的行不进分组，组头计数随之
            // 变成筛选后口径；rows 本身不动，体检/计数仍按全量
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
        // 每次重建都以 SharedPreferences 为准刷新折叠缓存：
        // onShown()->reload() 的重渲染、页面重建、杀进程重启后都恢复上次的折叠状态。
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
        // 以持久化值为准取反并立即写回，再重建展示列表（rebuildDisplay 会再同步一次缓存）。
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

    // ---------- 列表 ----------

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
                // convertView 为 null 或是书源行（类型不匹配）→ 新建组头行
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setBackground(Widgets.cardBg(ctx, Design.surfaceAlt));
                // v2.2.1：组头卡片化口径与书源行统一（同 SPACE_ITEM 内边距），
                // 信息改两行：组名 + 「N 个 · 已启用 M」副信息，不再只有组名加数量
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
            holder.meta.setText(h.count + " 个 · 已启用 " + h.enabledCount);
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
                // convertView 为 null 或是组头行（类型不匹配）→ 新建书源行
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
                // v2.2.0：名称行 = 名称 + 「漫画」徽标（type=2 才显示），
                // 与发现结果卡同款造型，漫画源在管理页也一眼可辨
                LinearLayout nameRow = new LinearLayout(ctx);
                nameRow.setOrientation(LinearLayout.HORIZONTAL);
                nameRow.setGravity(Gravity.CENTER_VERTICAL);
                holder.name = Widgets.text(ctx, "", Design.TEXT_BODY, Design.textPrimary, true);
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

                // v1.1.2：登录入口——仅对声明了 loginUrl 的源显示（绑定时定可见性）
                holder.loginBtn = Widgets.ghostButton(ctx, "登录");
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                llp.rightMargin = Dimen.dp(ctx, Design.SPACE_SM);
                row.addView(holder.loginBtn, llp);

                holder.toggle = Widgets.modernSwitch(ctx);
                row.addView(holder.toggle);

                holder.delIcon = new android.widget.ImageView(ctx);
                holder.delIcon.setImageDrawable(Icons.of(ctx, Icons.TRASH, Design.danger, 20));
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
            // v1.9.0：有体检记录时 URL 行下追加一行健康标记（正常/慢/失效 + 耗时 + 检查时间）
            // v2.3.16：再追加真机四环统计一行（有真实使用记录才有），两行都无时只显示 URL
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
            holder.toggle.setOnCheckedChangeListener((btn, checked) -> {
                // v1.5.1：照净化规则开关的回滚模板（ReplaceRulesActivity
                // .toggleEnabled）——先翻本地态，落库失败再回滚并提示；
                // 重绑时 getView 先置空监听再 setChecked，不会误触发本回调
                r.enabled = checked;
                App.io().execute(() -> {
                    boolean ok = sourceDao.setEnabled(r.url, checked);
                    App.onMain(() -> {
                        if (ok) {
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
            // 登录入口：解析该源 rawJson 的 loginUrl 决定显示与行为
            final BookSource parsed = parseRowSource(r);
            if (LoginUrlResolver.hasLogin(parsed)) {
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
