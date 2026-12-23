package com.taotao.wanxiang.source;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public final class SourceStats {

    public enum Ring { SEARCH, DETAIL, TOC, CONTENT }

    public enum FailKind { NONE, EMPTY, INVALID, NETWORK, OTHER }

    public static final int UNHEALTHY_CONSEC_FAILS = 3;

    private static final int RING_COUNT = Ring.values().length;

    private SourceStats() {
    }

    public static final class Record {
        public final int[] ok = new int[RING_COUNT];
        public final int[] fail = new int[RING_COUNT];
        public final int[] consecFail = new int[RING_COUNT];

        public final int[] lastKind = new int[RING_COUNT];

        public final long[] lastAt = new long[RING_COUNT];

        public Record() {
            for (int i = 0; i < RING_COUNT; i++) {
                lastKind[i] = FailKind.NONE.ordinal();
            }
        }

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

        public boolean hasData() {
            for (int i = 0; i < RING_COUNT; i++) {
                if (ok[i] + fail[i] > 0) {
                    return true;
                }
            }
            return false;
        }

        public double successRate(Ring ring) {
            int i = ring.ordinal();
            int total = ok[i] + fail[i];
            return total <= 0 ? -1 : (double) ok[i] / total;
        }

        public double contentScore() {
            double r = successRate(Ring.CONTENT);
            if (r >= 0) {
                return r;
            }
            r = successRate(Ring.TOC);
            return r >= 0 ? r : 0.5;
        }
    }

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

    public static final long UNHEALTHY_DECAY_MS = 7L * 24 * 3600 * 1000;

    public static int aggregatePercent(java.util.Collection<Record> records, Ring ring) {
        long ok = 0;
        long total = 0;
        if (records != null && ring != null) {
            for (Record r : records) {
                if (r == null) continue;
                ok += r.okCount(ring);
                total += r.okCount(ring) + r.failCount(ring);
            }
        }
        if (total < 10) return -1;
        return (int) Math.round(ok * 100.0 / total);
    }

    public static int unhealthyCount(java.util.Collection<Record> records) {
        int n = 0;
        if (records != null) {
            for (Record r : records) {
                if (r != null && isUnhealthy(r)) n++;
            }
        }
        return n;
    }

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

    public static int demoteUnhealthy(List<SearchBook> results, Map<String, Record> stats) {
        if (results == null || results.isEmpty()) {
            return 0;
        }
        List<SearchBook> healthy = new ArrayList<SearchBook>(results.size());
        List<SearchBook> demoted = new ArrayList<SearchBook>();
        for (SearchBook b : results) {
            if (b == null) {
                healthy.add(null);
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
