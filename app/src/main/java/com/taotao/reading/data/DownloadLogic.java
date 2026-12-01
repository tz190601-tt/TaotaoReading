package com.taotao.reading.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 整本下载的纯逻辑（无 Android 依赖，可 JVM 独立测试）：
 * 正文读取优先级判定、待下载队列规划、进度计算、失败章 CSV 编解码。
 */
public final class DownloadLogic {

    /** 阅读一章时正文的来源优先级：已下载本地正文 > 临时缓存 > 在线抓取。 */
    public enum Source { DOWNLOADED, CACHE, NETWORK }

    private DownloadLogic() {}

    /**
     * 本地优先判定：已下载正文命中直接用本地（无网络可读）；未命中再看
     * 临时缓存；都没有才走网络。空串视为未命中（与阅读页既有口径一致）。
     */
    public static Source chooseSource(boolean hasDownloaded, boolean hasCache) {
        if (hasDownloaded) return Source.DOWNLOADED;
        if (hasCache) return Source.CACHE;
        return Source.NETWORK;
    }

    /** 待下载队列：[0, total) 中尚未下载的章下标，升序（串行礼貌抓取的顺序）。 */
    public static List<Integer> pending(int total, Set<Integer> done) {
        List<Integer> out = new ArrayList<Integer>();
        if (total <= 0) return out;
        for (int i = 0; i < total; i++) {
            if (done == null || !done.contains(i)) out.add(i);
        }
        return out;
    }

    /** 是否整本下完（total 未知/为 0 时不算完成）。 */
    public static boolean isComplete(int total, int doneCount) {
        return total > 0 && doneCount >= total;
    }

    /** 进度百分比（0~100，total 非法时 0）。 */
    public static int percent(int total, int doneCount) {
        if (total <= 0 || doneCount <= 0) return 0;
        int p = (int) Math.round(doneCount * 100.0 / total);
        return Math.max(0, Math.min(100, p));
    }

    /** 失败章下标列表 → 持久化 CSV（升序、去重；空列表 → 空串）。 */
    public static String joinFailed(List<Integer> failed) {
        if (failed == null || failed.isEmpty()) return "";
        List<Integer> sorted = new ArrayList<Integer>();
        for (Integer i : failed) {
            if (i != null && i >= 0 && !sorted.contains(i)) sorted.add(i);
        }
        sorted.sort(null);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < sorted.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(sorted.get(i).intValue());
        }
        return sb.toString();
    }

    /** 持久化 CSV → 失败章下标列表（容忍空串/坏片段，坏片段跳过不抛）。 */
    public static List<Integer> parseFailed(String csv) {
        List<Integer> out = new ArrayList<Integer>();
        if (csv == null || csv.trim().isEmpty()) return out;
        for (String part : csv.split(",")) {
            try {
                int v = Integer.parseInt(part.trim());
                if (v >= 0 && !out.contains(v)) out.add(v);
            } catch (NumberFormatException ignored) {
                // 坏片段跳过
            }
        }
        out.sort(null);
        return out;
    }

    /** 失败汇总的人话文案：如「失败 3 章（第 5、12、40 章）」，过多时截断展示前若干。 */
    public static String failedSummary(List<Integer> failed) {
        if (failed == null || failed.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("失败 ").append(failed.size()).append(" 章（");
        int show = Math.min(failed.size(), 10);
        for (int i = 0; i < show; i++) {
            if (i > 0) sb.append("、");
            sb.append("第 ").append(failed.get(i) + 1).append(" 章");
        }
        if (failed.size() > show) sb.append(" 等");
        sb.append("），再次下载会自动重试这些章节");
        return sb.toString();
    }
}
