package com.taotao.reading.source;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 真机四环健康统计的纯逻辑（v2.3.16，漫画根治 D 包第 3 件）。
 *
 * <p>背景：v1.9.0 的 {@link SourceHealth} 是「搜索前探活」——只探站点
 * 首页通不通，不记录真实使用中搜索/详情/目录/正文四环的成败，于是
 * 一半源池在真机上的真实状态长期未知，坏源只能靠用户人肉发现。
 * 本类把每次真实调用的结果按源记账：每环的成功/失败计数、连续失败
 * 次数、最近一次失败的分型与时间。数据由引擎出口的观察者钩子喂入
 * （见 SourceEngine.setFetchObserver），落盘在 data.SourceStatsStore
 * （Prefs 单 key/源），本类只管记账口径、健康判定与序列化，零
 * Android 依赖、可 JVM 自测。</p>
 *
 * <p>口径：</p>
 * <ul>
 *   <li>失败分型与 v2.3.15 的 A3 一致：SourceDataException 的
 *       EMPTY/INVALID 原样记；异常链里有 IOException 记 NETWORK；
 *       其余记 OTHER。登录拦截单列 OTHER（是会话问题不是源坏）。</li>
 *   <li>「不健康」判定：目录或正文任一环<b>连续</b>失败 ≥
 *       {@link #UNHEALTHY_CONSEC_FAILS} 次。只看连续失败不用总失败率：
 *       偶发抖动会被下一次成功清零，持续坏才沉底/降权；搜索环不参与
 *       判定（站内没这本书是合法空结果，搜索失败噪声大）。</li>
 *   <li>统计只用于排序、折叠与候选排序，<b>绝不据此禁用或删除书源</b>
 *       （与 SourceHealth 同一条规矩：禁用与否留给用户）。</li>
 * </ul>
 */
public final class SourceStats {

    /** 四环：搜索 / 详情 / 目录 / 正文（漫画正文与文字正文同环）。 */
    public enum Ring { SEARCH, DETAIL, TOC, CONTENT }

    /** 失败分型（与 SourceEngine.SourceDataException 的 Kind 对齐并补网络/其他）。 */
    public enum FailKind { NONE, EMPTY, INVALID, NETWORK, OTHER }

    /** 连续失败达此次数（目录或正文环）判「不健康」：搜索折叠与换源降权的门槛。 */
    public static final int UNHEALTHY_CONSEC_FAILS = 3;

    private static final int RING_COUNT = Ring.values().length;

    private SourceStats() {
    }

    /** 单个书源的四环记账。字段以环 ordinal 为下标；可变、非线程安全，由存储层加锁。 */
    public static final class Record {
        public final int[] ok = new int[RING_COUNT];
        public final int[] fail = new int[RING_COUNT];
        public final int[] consecFail = new int[RING_COUNT];
        /** 每环最近一次失败的分型 ordinal（FailKind），从未失败为 NONE。 */
        public final int[] lastKind = new int[RING_COUNT];
        /** 每环最近一次事件（成功或失败）的时间戳（毫秒），无记录为 0。 */
        public final long[] lastAt = new long[RING_COUNT];

        public Record() {
            for (int i = 0; i < RING_COUNT; i++) {
                lastKind[i] = FailKind.NONE.ordinal();
            }
        }

        /** 记一次结果：成功清零连续失败；失败累加并记分型。kind 为 null 按 OTHER。 */
        public void record(Ring ring, boolean success, FailKind kind, long nowMs) {
            if (ring == null) {
                return;
            }
            int i = ring.ordinal();
            if (success) {
                ok[i]++;
                consecFail[i] = 0;
            } else {
                fail[i]++;
                consecFail[i]++;
                lastKind[i] = (kind == null ? FailKind.OTHER : kind).ordinal();
            }
            lastAt[i] = nowMs;
        }

        public int okCount(Ring ring) {
            return ok[ring.ordinal()];
        }

        public int failCount(Ring ring) {
            return fail[ring.ordinal()];
        }

        public int consecFail(Ring ring) {
            return consecFail[ring.ordinal()];
        }

        public FailKind lastKind(Ring ring) {
            int o = lastKind[ring.ordinal()];
            FailKind[] all = FailKind.values();
            return o >= 0 && o < all.length ? all[o] : FailKind.NONE;
        }

        public long lastAt(Ring ring) {
            return lastAt[ring.ordinal()];
        }

        /** 是否有任何一环的记录。 */
        public boolean hasData() {
            for (int i = 0; i < RING_COUNT; i++) {
                if (ok[i] + fail[i] > 0) {
                    return true;
                }
            }
            return false;
        }

        /**
         * 某环成功率：无记录返回 -1（未知，不当 0 也不当 1）；
         * 有记录返回 ok/(ok+fail)，范围 0–1。
         */
        public double successRate(Ring ring) {
            int i = ring.ordinal();
            int total = ok[i] + fail[i];
            return total <= 0 ? -1 : (double) ok[i] / total;
        }

        /**
         * 换源候选排序用的正文健康分：正文环成功率，无正文记录时
         * 退到目录环，再无记录给中性 0.5（未知不奖不罚）。
         */
        public double contentScore() {
            double r = successRate(Ring.CONTENT);
            if (r >= 0) {
                return r;
            }
            r = successRate(Ring.TOC);
            return r >= 0 ? r : 0.5;
        }
    }

    // ------------------------------------------------------------------
    // 失败分型
    // ------------------------------------------------------------------

    /**
     * 把一次调用抛出的异常归类：沿 cause 链找 SourceDataException
     * （EMPTY/INVALID 原样）与 IOException（NETWORK）；登录拦截与
     * 其余一切归 OTHER。t 为 null（成功）返回 NONE。
     */
    public static FailKind classify(Throwable t) {
        if (t == null) {
            return FailKind.NONE;
        }
        boolean sawIo = false;
        Throwable cur = t;
        int guard = 0;
        while (cur != null && guard++ < 64) {
            if (cur instanceof SourceEngine.SourceDataException) {
                SourceEngine.SourceDataException.Kind k =
                        ((SourceEngine.SourceDataException) cur).kind;
                return k == SourceEngine.SourceDataException.Kind.EMPTY
                        ? FailKind.EMPTY : FailKind.INVALID;
            }
            if (cur instanceof SourceEngine.LoginRequiredException) {
                return FailKind.OTHER;
            }
            if (cur instanceof IOException) {
                sawIo = true;
            }
            cur = cur.getCause();
        }
        return sawIo ? FailKind.NETWORK : FailKind.OTHER;
    }

    // ------------------------------------------------------------------
    // 健康判定 / 排序 / 折叠
    // ------------------------------------------------------------------

    /** 不健康判定衰减期：最近事件超过此久的连续失败不再沉底（v2.3.19 审查 M20，
     *  防源修好数月仍被折叠、且沉底后更少被点开的自证循环）。 */
    public static final long UNHEALTHY_DECAY_MS = 7L * 24 * 3600 * 1000;

    /** 不健康判定：目录或正文任一环连续失败 ≥ 门槛且最近事件在衰减期内。 */
    public static boolean isUnhealthy(Record record) {
        return isUnhealthy(record, System.currentTimeMillis());
    }

    static boolean isUnhealthy(Record record, long nowMs) {
        if (record == null) {
            return false;
        }
        return ringUnhealthy(record, Ring.TOC, nowMs)
                || ringUnhealthy(record, Ring.CONTENT, nowMs);
    }

    private static boolean ringUnhealthy(Record record, Ring ring, long nowMs) {
        if (record.consecFail(ring) < UNHEALTHY_CONSEC_FAILS) return false;
        long last = record.lastAt(ring);
        return last <= 0 || nowMs - last <= UNHEALTHY_DECAY_MS;
    }

    private static Record lookup(Map<String, Record> stats, String sourceUrl) {
        if (stats == null || sourceUrl == null) {
            return null;
        }
        return stats.get(sourceUrl);
    }

    /**
     * 换源候选按健康度排序（稳定排序，原地）：不健康源整体沉底；
     * 同组内按正文健康分降序；同分保持输入顺序（即 SourceChanger
     * 的匹配分序）。stats 缺失的源按中性分参与，不沉底。
     */
    public static void orderByHealth(List<SourceChanger.Scored> cands,
                                     final Map<String, Record> stats) {
        if (cands == null || cands.size() < 2) {
            return;
        }
        Collections.sort(cands, new Comparator<SourceChanger.Scored>() {
            @Override
            public int compare(SourceChanger.Scored a, SourceChanger.Scored b) {
                Record ra = a == null || a.book == null ? null : lookup(stats, a.book.sourceUrl);
                Record rb = b == null || b.book == null ? null : lookup(stats, b.book.sourceUrl);
                boolean ua = isUnhealthy(ra);
                boolean ub = isUnhealthy(rb);
                if (ua != ub) {
                    return ua ? 1 : -1;
                }
                double sa = ra == null ? 0.5 : ra.contentScore();
                double sb = rb == null ? 0.5 : rb.contentScore();
                return Double.compare(sb, sa);
            }
        });
    }

    /**
     * 搜索结果健康折叠（稳定分段，原地）：不健康源的结果整体移到
     * 末尾并打 {@link SearchBook#healthDemoted} 标记，同组内相对
     * 顺序不变；其余结果标记清零。只排序与标注，不删不禁，
     * 用户仍可点开沉底的结果。返回被折叠的条数。
     */
    public static int demoteUnhealthy(List<SearchBook> results, Map<String, Record> stats) {
        if (results == null || results.isEmpty()) {
            return 0;
        }
        List<SearchBook> healthy = new ArrayList<SearchBook>(results.size());
        List<SearchBook> demoted = new ArrayList<SearchBook>();
        for (SearchBook b : results) {
            if (b == null) {
                healthy.add(null); // null 元素保留，不静默删除（审查 M20）
                continue;
            }
            boolean bad = isUnhealthy(lookup(stats, b.sourceUrl));
            b.healthDemoted = bad;
            if (bad) {
                demoted.add(b);
            } else {
                healthy.add(b);
            }
        }
        results.clear();
        results.addAll(healthy);
        results.addAll(demoted);
        return demoted.size();
    }

    // ------------------------------------------------------------------
    // 序列化（落盘格式，单行紧凑串）
    // ------------------------------------------------------------------

    /**
     * 序列化：{@code v1} 前缀 + 每环一段 {@code ok,fail,consec,kindOrdinal,lastAt}，
     * 环间以 {@code ;} 分隔，环序固定 SEARCH/DETAIL/TOC/CONTENT。
     */
    public static String serialize(Record r) {
        if (r == null) {
            r = new Record();
        }
        StringBuilder sb = new StringBuilder("v1");
        for (int i = 0; i < RING_COUNT; i++) {
            sb.append(';')
                    .append(r.ok[i]).append(',')
                    .append(r.fail[i]).append(',')
                    .append(r.consecFail[i]).append(',')
                    .append(r.lastKind[i]).append(',')
                    .append(r.lastAt[i]);
        }
        return sb.toString();
    }

    /** 反序列化：格式不对/字段缺失一律回空记录（坏数据不带崩统计，更不带崩阅读）。 */
    public static Record parse(String s) {
        Record r = new Record();
        if (s == null || s.isEmpty()) {
            return r;
        }
        try {
            String[] parts = s.split(";");
            if (parts.length != RING_COUNT + 1 || !"v1".equals(parts[0])) {
                return r;
            }
            for (int i = 0; i < RING_COUNT; i++) {
                String[] f = parts[i + 1].split(",");
                if (f.length != 5) {
                    return new Record();
                }
                r.ok[i] = Math.max(0, Integer.parseInt(f[0].trim()));
                r.fail[i] = Math.max(0, Integer.parseInt(f[1].trim()));
                r.consecFail[i] = Math.max(0, Integer.parseInt(f[2].trim()));
                int kind = Integer.parseInt(f[3].trim());
                FailKind[] all = FailKind.values();
                r.lastKind[i] = kind >= 0 && kind < all.length
                        ? kind : FailKind.NONE.ordinal();
                r.lastAt[i] = Math.max(0, Long.parseLong(f[4].trim()));
            }
            return r;
        } catch (Exception e) {
            return new Record();
        }
    }
}
