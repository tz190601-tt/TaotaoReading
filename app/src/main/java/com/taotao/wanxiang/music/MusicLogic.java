package com.taotao.wanxiang.music;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

public final class MusicLogic {

    public static final int MODE_SEQUENCE = 0;
    public static final int MODE_LOOP_ALL = 1;
    public static final int MODE_LOOP_ONE = 2;
    public static final int MODE_SHUFFLE = 3;

    private MusicLogic() {}

    public static String localSourceKey(String provider, String documentId, String uri) {
        if (provider != null && !provider.isEmpty()
                && documentId != null && !documentId.isEmpty()) {
            return "local:" + provider + ":" + documentId;
        }
        return "local:uri:" + (uri == null ? "" : uri);
    }

    public static String onlineSourceKey(String sourceId, String trackId) {
        return "online:" + safe(sourceId) + ":" + safe(trackId);
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }

    public static String hostOf(String url) {
        if (url == null) return "";
        try {
            String host = new URI(url.trim()).getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return "";
        }
    }

    public static boolean isHttps(String url) {
        return url != null && url.trim().toLowerCase(Locale.ROOT).startsWith("https://");
    }

    public static boolean hostAllowed(String url, String baseUrl, List<String> mediaHosts) {
        if (!isHttps(url)) return false;
        String host = hostOf(url);
        if (host.isEmpty()) return false;
        if (host.equals(hostOf(baseUrl))) return true;
        if (mediaHosts != null) {
            for (String h : mediaHosts) {
                if (h != null && host.equals(h.trim().toLowerCase(Locale.ROOT))) return true;
            }
        }
        return false;
    }

    public static String buildSearchUrl(MusicSource source, String query, int page) {
        String path = source.search.replace("{query}", encode(query == null ? "" : query))
                .replace("{page}", String.valueOf(Math.max(1, page)));
        return joinUrl(source.baseUrl, path);
    }

    public static String buildPlayUrl(MusicSource source, String trackId) {
        String path = source.play.replace("{id}", encode(trackId == null ? "" : trackId));
        return joinUrl(source.baseUrl, path);
    }

    public static String joinUrl(String base, String path) {
        String b = base == null ? "" : base.trim();
        String p = path == null ? "" : path.trim();
        if (p.startsWith("https://") || p.startsWith("http://")) return p;
        while (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        if (!p.startsWith("/")) p = "/" + p;
        return b + p;
    }

    public static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }

    public static int searchRank(String title, String artist, String album, String query) {
        String q = normalize(query);
        if (q.isEmpty()) return 3;
        String t = normalize(title);
        String a = normalize(artist);
        String al = normalize(album);
        if (t.equals(q) || a.equals(q) || al.equals(q)) return 0;
        if (t.startsWith(q) || a.startsWith(q) || al.startsWith(q)) return 1;
        if (t.contains(q) || a.contains(q) || al.contains(q)) return 2;
        return -1;
    }

    public static String normalize(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    public static void sortBySearchRank(List<MusicTrack> tracks, final String query) {
        Collections.sort(tracks, new Comparator<MusicTrack>() {
            @Override
            public int compare(MusicTrack x, MusicTrack y) {
                int rx = searchRank(x.title, x.artist, x.album, query);
                int ry = searchRank(y.title, y.artist, y.album, query);
                if (rx != ry) return Integer.compare(rx, ry);
                long lx = Math.max(x.lastPlayedAt, x.addTime);
                long ly = Math.max(y.lastPlayedAt, y.addTime);
                if (lx != ly) return Long.compare(ly, lx);
                return x.displayTitle().compareTo(y.displayTitle());
            }
        });
    }

    public static final class QueueState {
        public final List<Long> entryIds = new ArrayList<>();
        public final List<Long> trackIds = new ArrayList<>();
        public int currentIndex = -1;
        public int mode = MODE_SEQUENCE;
        public final List<Integer> history = new ArrayList<>();
        public List<Integer> shuffleOrder = new ArrayList<>();
        public int shufflePos = -1;

        public int size() {
            return trackIds.size();
        }

        public long currentTrackId() {
            if (currentIndex < 0 || currentIndex >= trackIds.size()) return -1;
            return trackIds.get(currentIndex);
        }

        public void setQueue(List<Long> entries, List<Long> tracks, int startIndex) {
            entryIds.clear();
            trackIds.clear();
            history.clear();
            if (entries != null) entryIds.addAll(entries);
            if (tracks != null) trackIds.addAll(tracks);
            currentIndex = trackIds.isEmpty() ? -1
                    : Math.max(0, Math.min(startIndex, trackIds.size() - 1));
            rebuildShuffle(new Random());
        }

        public void rebuildShuffle(Random random) {
            shuffleOrder = new ArrayList<>();
            for (int i = 0; i < trackIds.size(); i++) shuffleOrder.add(i);
            Collections.shuffle(shuffleOrder, random);
            if (currentIndex >= 0) {
                shuffleOrder.remove(Integer.valueOf(currentIndex));
                shuffleOrder.add(0, currentIndex);
            }
            shufflePos = shuffleOrder.isEmpty() ? -1 : 0;
        }

        public int nextIndex(boolean auto) {
            int n = trackIds.size();
            if (n == 0 || currentIndex < 0) return -1;
            if (auto && mode == MODE_LOOP_ONE) return currentIndex;
            if (mode == MODE_SHUFFLE) {
                if (shuffleOrder.size() != n) rebuildShuffle(new Random());
                if (shufflePos + 1 < shuffleOrder.size()) {
                    return shuffleOrder.get(shufflePos + 1);
                }
                return auto ? -1 : shuffleOrder.get(0);
            }
            if (currentIndex + 1 < n) return currentIndex + 1;
            if (mode == MODE_LOOP_ALL) return 0;
            return auto ? -1 : currentIndex;
        }

        public boolean moveNext(boolean auto) {
            int next = nextIndex(auto);
            if (next < 0) return false;
            if (next != currentIndex) {
                history.add(currentIndex);
                if (mode == MODE_SHUFFLE) {
                    int pos = shuffleOrder.indexOf(next);
                    shufflePos = pos >= 0 ? pos : shufflePos + 1;
                }
                currentIndex = next;
            }
            return true;
        }

        public boolean movePrevious() {
            if (!history.isEmpty()) {
                int prev = history.remove(history.size() - 1);
                if (prev >= 0 && prev < trackIds.size()) {
                    currentIndex = prev;
                    if (mode == MODE_SHUFFLE) {
                        int pos = shuffleOrder.indexOf(prev);
                        if (pos >= 0) shufflePos = pos;
                    }
                    return true;
                }
            }
            if (currentIndex > 0) {
                currentIndex--;
                return true;
            }
            return false;
        }

        public void jumpTo(int index) {
            if (index < 0 || index >= trackIds.size()) return;
            if (index != currentIndex && currentIndex >= 0) history.add(currentIndex);
            currentIndex = index;
            if (mode == MODE_SHUFFLE) {
                int pos = shuffleOrder.indexOf(index);
                if (pos >= 0) shufflePos = pos;
            }
        }

        public int insertNext(long trackId) {
            int at = currentIndex < 0 ? trackIds.size() : currentIndex + 1;
            trackIds.add(at, trackId);
            entryIds.clear();
            shiftIndexes(at, 1);
            if (currentIndex < 0) currentIndex = 0;
            rebuildShuffle(new Random());
            return at;
        }

        public int append(long trackId) {
            trackIds.add(trackId);
            entryIds.clear();
            if (currentIndex < 0) currentIndex = 0;
            rebuildShuffle(new Random());
            return trackIds.size() - 1;
        }

        private void shiftIndexes(int from, int delta) {
            for (int i = 0; i < history.size(); i++) {
                if (history.get(i) >= from) history.set(i, history.get(i) + delta);
            }
        }

        public void setMode(int newMode, Random random) {
            mode = newMode;
            if (mode == MODE_SHUFFLE) rebuildShuffle(random);
        }
    }

    public static final class LrcLine {
        public long timeMs;
        public String text = "";
    }

    public static List<LrcLine> parseLrc(String content) {
        List<LrcLine> out = new ArrayList<>();
        if (content == null) return out;
        String text = content;
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') text = text.substring(1);
        long offset = 0;
        String[] lines = text.split("\\r?\\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.startsWith("[offset:")) {
                int end = line.indexOf(']');
                if (end > 8) {
                    try {
                        offset = Long.parseLong(line.substring(8, end).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        for (String raw : lines) {
            String line = raw.trim();
            List<Long> stamps = new ArrayList<>();
            int pos = 0;
            while (pos < line.length() && line.charAt(pos) == '[') {
                int end = line.indexOf(']', pos);
                if (end < 0) break;
                long stamp = parseStamp(line.substring(pos + 1, end));
                if (stamp < 0) break;
                stamps.add(stamp);
                pos = end + 1;
            }
            if (stamps.isEmpty()) continue;
            String lyric = line.substring(pos).trim();
            for (long stamp : stamps) {
                LrcLine l = new LrcLine();
                l.timeMs = Math.max(0, stamp + offset);
                l.text = lyric;
                out.add(l);
            }
        }
        Collections.sort(out, new Comparator<LrcLine>() {
            @Override
            public int compare(LrcLine a, LrcLine b) {
                return Long.compare(a.timeMs, b.timeMs);
            }
        });
        return out;
    }

    private static long parseStamp(String s) {
        try {
            int colon = s.indexOf(':');
            if (colon <= 0) return -1;
            long min = Long.parseLong(s.substring(0, colon).trim());
            String rest = s.substring(colon + 1).trim();
            double sec = Double.parseDouble(rest);
            if (min < 0 || sec < 0 || sec >= 60) return -1;
            return min * 60000L + Math.round(sec * 1000.0);
        } catch (Exception e) {
            return -1;
        }
    }

    public static int lrcIndexAt(List<LrcLine> lines, long positionMs) {
        int idx = -1;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).timeMs <= positionMs) idx = i;
            else break;
        }
        return idx;
    }

    public static String formatTime(long ms) {
        if (ms < 0) ms = 0;
        long totalSec = ms / 1000;
        long min = totalSec / 60;
        long sec = totalSec % 60;
        return String.format(Locale.ROOT, "%d:%02d", min, sec);
    }

    public static List<MusicTrack> dedupeBySourceKey(List<MusicTrack> tracks) {
        List<MusicTrack> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (MusicTrack t : tracks) {
            String key = t.sourceKey == null ? "" : t.sourceKey;
            if (!key.isEmpty() && !seen.add(key)) continue;
            out.add(t);
        }
        return out;
    }
}
