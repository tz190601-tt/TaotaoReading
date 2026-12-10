package com.taotao.reading.data;

import android.content.Context;

import com.taotao.reading.source.SourceEngine;
import com.taotao.reading.source.SourceStats;
import com.taotao.reading.util.AppContext;
import com.taotao.reading.util.Prefs;

import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 真机四环健康统计的落盘层（v2.3.16，漫画根治 D 包第 3 件）。
 *
 * <p>存储口径：沿用 App 既有 Prefs（SharedPreferences）习惯，不改
 * 数据库表——每源一条记录，key 为 {@code srcstats_v1_} + 源 URL 的
 * MD5，value 为 {@link SourceStats#serialize} 的紧凑串。读写全程
 * 同步锁内完成（引擎观察者从任意抓取线程回调进来），单次记账只是
 * 一次 SP 读改写，开销可忽略。</p>
 *
 * <p>数据只来自真实使用的四环调用（经 SourceEngine 的观察者钩子），
 * 不做主动探测、不做手动体检页。统计只用于搜索折叠、换源候选排序
 * 与书源页的状态展示，绝不据此禁用/删除书源。</p>
 */
public final class SourceStatsStore {

    private static final String KEY_PREFIX = "srcstats_v1_";
    private static final Object LOCK = new Object();
    private static volatile boolean observerInstalled;

    private SourceStatsStore() {
    }

    private static String keyOf(String sourceUrl) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest((sourceUrl == null ? "" : sourceUrl).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(KEY_PREFIX);
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return KEY_PREFIX + Integer.toHexString(
                    (sourceUrl == null ? "" : sourceUrl).hashCode());
        }
    }

    /** 记一次四环结果（线程安全；ctx 为 null 直接跳过）。 */
    public static void record(Context ctx, String sourceUrl, SourceStats.Ring ring,
                              boolean success, SourceStats.FailKind kind) {
        if (ctx == null || sourceUrl == null || sourceUrl.isEmpty() || ring == null) {
            return;
        }
        synchronized (LOCK) {
            try {
                Context app = ctx.getApplicationContext();
                String key = keyOf(sourceUrl);
                SourceStats.Record r = SourceStats.parse(Prefs.getString(app, key, ""));
                r.record(ring, success, kind, System.currentTimeMillis());
                Prefs.putString(app, key, SourceStats.serialize(r));
            } catch (Exception ignored) {
                // 统计落盘失败不影响任何主流程
            }
        }
    }

    /** 读单源记录；无记录返回空记录（非 null）。 */
    public static SourceStats.Record load(Context ctx, String sourceUrl) {
        if (ctx == null || sourceUrl == null) {
            return new SourceStats.Record();
        }
        synchronized (LOCK) {
            try {
                return SourceStats.parse(Prefs.getString(
                        ctx.getApplicationContext(), keyOf(sourceUrl), ""));
            } catch (Exception e) {
                return new SourceStats.Record();
            }
        }
    }

    /** 批量读（搜索折叠 / 换源候选排序用）：只收有数据的源，省内存。 */
    public static Map<String, SourceStats.Record> loadAll(Context ctx, List<String> urls) {
        Map<String, SourceStats.Record> out = new HashMap<String, SourceStats.Record>();
        if (ctx == null || urls == null) {
            return out;
        }
        synchronized (LOCK) {
            try {
                Context app = ctx.getApplicationContext();
                for (String u : urls) {
                    if (u == null || u.isEmpty()) {
                        continue;
                    }
                    SourceStats.Record r = SourceStats.parse(
                            Prefs.getString(app, keyOf(u), ""));
                    if (r.hasData()) {
                        out.put(u, r);
                    }
                }
            } catch (Exception ignored) {
                // 读不到统计按无数据处理，调用方有中性口径兜底
            }
        }
        return out;
    }

    /**
     * 注册引擎四环观察者（AppContext.onCreate 调用，全进程一次）：
     * 回调里取 ApplicationContext 落盘，不持有任何 Activity。
     */
    public static void installObserver() {
        if (observerInstalled) {
            return;
        }
        observerInstalled = true;
        SourceEngine.setFetchObserver(new SourceEngine.FetchObserver() {
            @Override
            public void onFetch(String sourceUrl, SourceStats.Ring ring, boolean success,
                                SourceStats.FailKind kind) {
                record(AppContext.get(), sourceUrl, ring, success, kind);
            }
        });
    }

    // ------------------------------------------------------------------
    // 展示
    // ------------------------------------------------------------------

    private static String kindLabel(SourceStats.FailKind kind) {
        if (kind == null) {
            return "";
        }
        switch (kind) {
            case EMPTY:
                return "源站没数据";
            case INVALID:
                return "数据异常";
            case NETWORK:
                return "网络失败";
            case OTHER:
                return "其他失败";
            default:
                return "";
        }
    }

    /**
     * 书源页行副标题用的真机统计一行：无数据返回空串；有数据给
     * 「真机：正文 成功 A · 失败 B」式摘要，不健康时点名连续失败的环
     * 与最近失败分型。只报正文/目录两环（阅读链），搜索环噪声大不展示。
     */
    public static String summaryLine(SourceStats.Record r) {
        if (r == null || !r.hasData()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("真机记录：");
        sb.append("目录 ").append(r.okCount(SourceStats.Ring.TOC))
                .append("/").append(r.okCount(SourceStats.Ring.TOC)
                        + r.failCount(SourceStats.Ring.TOC));
        sb.append(" · 正文 ").append(r.okCount(SourceStats.Ring.CONTENT))
                .append("/").append(r.okCount(SourceStats.Ring.CONTENT)
                        + r.failCount(SourceStats.Ring.CONTENT));
        SourceStats.Ring worst = null;
        if (r.consecFail(SourceStats.Ring.CONTENT)
                >= r.consecFail(SourceStats.Ring.TOC)) {
            worst = SourceStats.Ring.CONTENT;
        } else {
            worst = SourceStats.Ring.TOC;
        }
        if (SourceStats.isUnhealthy(r)) {
            sb.append(" · ").append(worst == SourceStats.Ring.CONTENT ? "正文" : "目录")
                    .append("连续失败 ").append(r.consecFail(worst)).append(" 次");
            String kl = kindLabel(r.lastKind(worst));
            if (!kl.isEmpty()) {
                sb.append("（最近：").append(kl).append("）");
            }
        } else if (r.lastAt(SourceStats.Ring.CONTENT) > 0
                || r.lastAt(SourceStats.Ring.TOC) > 0) {
            long at = Math.max(r.lastAt(SourceStats.Ring.CONTENT),
                    r.lastAt(SourceStats.Ring.TOC));
            sb.append(" · 最近 ").append(new SimpleDateFormat("MM-dd HH:mm", Locale.ROOT)
                    .format(new Date(at)));
        }
        return sb.toString();
    }
}
