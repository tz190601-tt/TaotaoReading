package com.taotao.wanxiang.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class DownloadLogic {

    public enum Source { DOWNLOADED, CACHE, NETWORK }

    private DownloadLogic() {}

    public static Source chooseSource(boolean hasDownloaded, boolean hasCache) {
        if (hasDownloaded) return Source.DOWNLOADED;
        if (hasCache) return Source.CACHE;
        return Source.NETWORK;
    }

    public static List<Integer> pending(int total, Set<Integer> done) {
        List<Integer> out = new ArrayList<Integer>();
        if (total <= 0) return out;
        for (int i = 0; i < total; i++) {
            if (done == null || !done.contains(i)) out.add(i);
        }
        return out;
    }

    public static boolean isComplete(int total, int doneCount) {
        return total > 0 && doneCount >= total;
    }

    public static int percent(int total, int doneCount) {
        if (total <= 0 || doneCount <= 0) return 0;
        int p = (int) Math.round(doneCount * 100.0 / total);
        return Math.max(0, Math.min(100, p));
    }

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

    public static List<Integer> parseFailed(String csv) {
        List<Integer> out = new ArrayList<Integer>();
        if (csv == null || csv.trim().isEmpty()) return out;
        for (String part : csv.split(",")) {
            try {
                int v = Integer.parseInt(part.trim());
                if (v >= 0 && !out.contains(v)) out.add(v);
            } catch (NumberFormatException ignored) {

            }
        }
        out.sort(null);
        return out;
    }

    public static int validDoneCount(int total, java.util.Collection<Integer> indexes) {
        if (total <= 0 || indexes == null) return 0;
        int n = 0;
        java.util.Set<Integer> seen = new java.util.HashSet<Integer>();
        for (Integer i : indexes) {
            if (i != null && i >= 0 && i < total && seen.add(i)) n++;
        }
        return n;
    }

    public static int clampDone(int total, int done) {
        if (done <= 0) return 0;
        return total > 0 ? Math.min(done, total) : done;
    }

    public static int reconcileStatus(int status, int total, int done, boolean activelyDownloading) {
        if (status != 1 || activelyDownloading) return status;
        return isComplete(total, clampDone(total, done)) ? 2 : 3;
    }

    public static List<Integer> validFailed(int total, List<Integer> failed) {
        List<Integer> out = new ArrayList<Integer>();
        if (failed == null) return out;
        for (Integer i : failed) {
            if (i != null && i >= 0 && (total <= 0 || i < total) && !out.contains(i)) out.add(i);
        }
        out.sort(null);
        return out;
    }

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
