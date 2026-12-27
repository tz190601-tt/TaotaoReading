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

import com.taotao.wanxiang.util.SearchText;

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

    public static boolean isHlsUri(String uri) {
        if (uri == null) return false;
        String u = uri.toLowerCase(Locale.ROOT);
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        int h = u.indexOf('#');
        if (h >= 0) u = u.substring(0, h);
        return u.endsWith(".m3u8");
    }

    public static boolean hostAllowed(String url, String baseUrl, List<String> mediaHosts) {
        if (!isHttps(url)) return false;
        String trimmed = url.trim();
        if (trimmed.length() > 4096) return false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= ' ' || c == 0x7F || c == '\\') return false;
        }
        int authorityEnd = trimmed.length();
        for (int i = 8; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '/' || c == '?' || c == '#') {
                authorityEnd = i;
                break;
            }
        }
        if (trimmed.substring(8, authorityEnd).contains("@")) return false;
        String host = normalizeHost(hostOf(url));
        if (host.isEmpty()) return false;
        int port = effectivePort(url);
        if (port < 1 || port > 65535) return false;
        String baseHost = normalizeHost(hostOf(baseUrl));
        if (!baseHost.isEmpty() && host.equals(baseHost)
                && (port == 443 || port == effectivePort(baseUrl))) return true;
        if (mediaHosts != null) {
            for (String h : mediaHosts) {
                if (h == null) continue;
                String entry = h.trim().toLowerCase(Locale.ROOT);
                int entryPort = 443;
                int colon = entry.lastIndexOf(':');
                if (colon > 0) {
                    try {
                        entryPort = Integer.parseInt(entry.substring(colon + 1));
                    } catch (NumberFormatException e) {
                        continue;
                    }
                    if (entryPort < 1 || entryPort > 65535) continue;
                    entry = entry.substring(0, colon);
                }
                if (port != entryPort) continue;
                if (entry.equals("*")) {
                    if (colon < 0 && port != 443) continue;
                    return true;
                }
                if (entry.startsWith("*.")) {
                    String suffixHost = normalizeHost(entry.substring(2));
                    if (suffixHost.isEmpty()) continue;
                    String suffix = "." + suffixHost;
                    if (host.endsWith(suffix) && host.length() > suffix.length()) {
                        return true;
                    }
                } else if (host.equals(normalizeHost(entry))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String normalizeHost(String host) {
        if (host == null) return "";
        String h = host.trim().toLowerCase(Locale.ROOT);
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        if (h.isEmpty() || h.startsWith(".") || h.endsWith(".")
                || h.contains("..")) {
            return "";
        }
        return h;
    }

    public static int effectivePort(String url) {
        if (url == null) return 443;
        try {
            int port = new URI(url.trim()).getPort();
            return port < 0 ? 443 : port;
        } catch (Exception e) {
            return -1;
        }
    }

    public static boolean validMediaHost(String entry) {
        if (entry == null) return false;
        String h = entry.trim().toLowerCase(Locale.ROOT);
        int colon = h.lastIndexOf(':');
        if (colon > 0) {
            String portText = h.substring(colon + 1);
            if (!portText.matches("[0-9]{1,5}")) return false;
            int port = Integer.parseInt(portText);
            if (port < 1 || port > 65535) return false;
            h = h.substring(0, colon);
        }
        if (h.equals("*")) return true;
        if (h.startsWith("*.")) h = h.substring(2);
        return h.matches("[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+");
    }

    public static long lyricExtrapolate(long anchorPos, long elapsedMs, float speed) {
        float rate = speed > 0f && speed < 10f ? speed : 1f;
        return anchorPos + Math.round(Math.max(0L, elapsedMs) * rate);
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
        return SearchText.normalize(s);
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
            return -1;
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
            while (!history.isEmpty()) {
                int prev = history.remove(history.size() - 1);
                if (prev >= 0 && prev < trackIds.size()
                        && prev != currentIndex) {
                    currentIndex = prev;
                    if (mode == MODE_SHUFFLE) {
                        int pos = shuffleOrder.indexOf(prev);
                        if (pos >= 0) shufflePos = pos;
                    }
                    return true;
                }
            }
            if (mode == MODE_SHUFFLE) {
                int anchor = shufflePos;
                if (anchor < 0 || anchor >= shuffleOrder.size()
                        || shuffleOrder.get(anchor) != currentIndex) {
                    anchor = shuffleOrder.indexOf(currentIndex);
                }
                if (anchor <= 0) return false;
                int prev = shuffleOrder.get(anchor - 1);
                if (prev < 0 || prev >= trackIds.size()
                        || prev == currentIndex) {
                    return false;
                }
                currentIndex = prev;
                shufflePos = anchor - 1;
                return true;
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
            boolean shuffleSynced = shuffleOrder.size() == trackIds.size();
            trackIds.add(at, trackId);
            entryIds.clear();
            shiftIndexes(at, 1);
            if (currentIndex < 0) currentIndex = 0;
            if (shuffleSynced) {
                for (int i = 0; i < shuffleOrder.size(); i++) {
                    if (shuffleOrder.get(i) >= at) {
                        shuffleOrder.set(i, shuffleOrder.get(i) + 1);
                    }
                }
                int insertPos = shufflePos < 0 ? shuffleOrder.size()
                        : Math.min(shufflePos + 1, shuffleOrder.size());
                shuffleOrder.add(insertPos, at);
                int pos = shuffleOrder.indexOf(currentIndex);
                if (pos >= 0) shufflePos = pos;
            } else {
                rebuildShuffle(new Random());
            }
            return at;
        }

        public int append(long trackId) {
            boolean shuffleSynced = shuffleOrder.size() == trackIds.size();
            trackIds.add(trackId);
            entryIds.clear();
            if (currentIndex < 0) currentIndex = 0;
            if (shuffleSynced) {
                shuffleOrder.add(trackIds.size() - 1);
                int pos = shuffleOrder.indexOf(currentIndex);
                if (pos >= 0) shufflePos = pos;
            } else {
                rebuildShuffle(new Random());
            }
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

        public boolean move(int index, int delta) {
            if (delta > trackIds.size() || delta < -trackIds.size()) {
                return false;
            }
            int target = index + delta;
            if (index < 0 || index >= trackIds.size()
                    || target < 0 || target >= trackIds.size()
                    || delta == 0) {
                return false;
            }
            return moveTo(index, target);
        }

        public boolean moveToNext(int index) {
            if (currentIndex < 0 || index < 0 || index >= trackIds.size()
                    || index == currentIndex || index == currentIndex + 1) {
                return false;
            }
            int target = index < currentIndex ? currentIndex : currentIndex + 1;
            return moveTo(index, target);
        }

        private boolean moveTo(int from, int to) {
            if (from == to) return false;
            Long trackId = trackIds.remove(from);
            trackIds.add(to, trackId);
            if (entryIds.size() == trackIds.size()) {
                Long entryId = entryIds.remove(from);
                entryIds.add(to, entryId);
            } else {
                entryIds.clear();
            }
            currentIndex = remapMovedIndex(currentIndex, from, to);
            for (int i = 0; i < history.size(); i++) {
                history.set(i, remapMovedIndex(history.get(i), from, to));
            }
            for (int i = 0; i < shuffleOrder.size(); i++) {
                shuffleOrder.set(i, remapMovedIndex(shuffleOrder.get(i), from, to));
            }
            int pos = shuffleOrder.indexOf(currentIndex);
            if (pos >= 0) shufflePos = pos;
            return true;
        }

        private static int remapMovedIndex(int index, int from, int to) {
            if (index < 0) return index;
            if (index == from) return to;
            if (from < to && index > from && index <= to) return index - 1;
            if (to < from && index >= to && index < from) return index + 1;
            return index;
        }

        public boolean removeTrack(long trackId) {
            boolean current = currentTrackId() == trackId;
            for (int i = trackIds.size() - 1; i >= 0; i--) {
                if (trackIds.get(i) == trackId) removeAt(i);
            }
            return current;
        }

        public List<Integer> restoreTrack(long trackId, List<Long> previous) {
            List<Integer> restored = new ArrayList<>();
            if (trackIds.contains(trackId) || !previous.contains(trackId)) return restored;
            Set<Long> remaining = new HashSet<>(previous);
            remaining.remove(trackId);
            if (remaining.isEmpty() ? !trackIds.isEmpty() : Collections.disjoint(remaining, trackIds)) {
                return restored;
            }
            for (int i = 0; i < previous.size(); i++) {
                if (previous.get(i) != trackId) continue;
                int end = append(trackId);
                int at = Math.min(i, end);
                if (at < end) move(end, at - end);
                restored.add(at);
            }
            return restored;
        }

        public int removeAt(int index) {
            if (index < 0 || index >= trackIds.size()) return -1;
            boolean wasCurrent = index == currentIndex;
            trackIds.remove(index);
            if (entryIds.size() == trackIds.size() + 1) {
                entryIds.remove(index);
            } else {
                entryIds.clear();
            }
            List<Integer> keptHistory = new ArrayList<>();
            for (int entry : history) {
                if (entry == index) continue;
                keptHistory.add(entry > index ? entry - 1 : entry);
            }
            history.clear();
            history.addAll(keptHistory);
            List<Integer> keptShuffle = new ArrayList<>();
            for (int entry : shuffleOrder) {
                if (entry == index) continue;
                keptShuffle.add(entry > index ? entry - 1 : entry);
            }
            shuffleOrder = keptShuffle;
            if (trackIds.isEmpty()) {
                currentIndex = -1;
                shufflePos = -1;
            } else if (index < currentIndex) {
                currentIndex--;
            } else if (wasCurrent && currentIndex >= trackIds.size()) {
                currentIndex = trackIds.size() - 1;
            }
            int pos = shuffleOrder.indexOf(currentIndex);
            shufflePos = pos >= 0 ? pos : (shuffleOrder.isEmpty() ? -1 : 0);
            return wasCurrent ? 1 : 0;
        }
    }

    public static final class LrcWord {
        public long timeMs;
        public long endMs;
        public int startChar;
        public String text = "";
    }

    public static final class LrcLine {
        public long timeMs;
        public String text = "";
        public final List<LrcWord> words = new ArrayList<>();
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
                        offset = Math.max(-3600000L, Math.min(3600000L,
                                Long.parseLong(line.substring(8, end).trim())));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        for (String raw : lines) {
            if (out.size() >= 10000) break;
            String line = raw.trim();
            List<Long> stamps = new ArrayList<>();
            int pos = 0;
            while (pos < line.length() && line.charAt(pos) == '[') {
                int end = line.indexOf(']', pos);
                if (end < 0) break;
                long stamp = parseStamp(line.substring(pos + 1, end));
                if (stamp < 0) break;
                if (stamps.size() < 16) stamps.add(stamp);
                pos = end + 1;
            }
            if (stamps.isEmpty()) continue;
            String body = line.substring(pos);
            if (body.length() > 2000) body = body.substring(0, 2000);
            for (long stamp : stamps) {
                if (out.size() >= 10000) break;
                LrcLine l = new LrcLine();
                l.timeMs = Math.max(0, stamp + offset);
                parseWords(l, body, stamp - stamps.get(0) + offset);
                out.add(l);
            }
        }
        Collections.sort(out, new Comparator<LrcLine>() {
            @Override
            public int compare(LrcLine a, LrcLine b) {
                return Long.compare(a.timeMs, b.timeMs);
            }
        });
        for (int i = 0; i < out.size(); i++) {
            LrcLine l = out.get(i);
            long lineEnd = i + 1 < out.size() ? out.get(i + 1).timeMs : l.timeMs + 5000;
            for (int w = 0; w < l.words.size(); w++) {
                LrcWord word = l.words.get(w);
                long next = w + 1 < l.words.size()
                        ? l.words.get(w + 1).timeMs : lineEnd;
                word.endMs = Math.max(word.timeMs, next);
            }
        }
        return out;
    }

    private static void parseWords(LrcLine line, String body, long shiftMs) {
        StringBuilder plain = new StringBuilder();
        int i = 0;
        long pending = -1;
        while (i < body.length()) {
            char c = body.charAt(i);
            if (c == '<') {
                int end = body.indexOf('>', i);
                if (end > i) {
                    long stamp = parseStamp(body.substring(i + 1, end));
                    if (stamp >= 0) {
                        pending = Math.max(0, stamp + shiftMs);
                        i = end + 1;
                        continue;
                    }
                }
            }
            int start = i;
            while (i < body.length()) {
                if (body.charAt(i) == '<') {
                    int end = body.indexOf('>', i);
                    if (end > i && parseStamp(body.substring(i + 1, end)) >= 0) break;
                }
                i++;
            }
            String segment = body.substring(start, i);
            if (!segment.isEmpty() && line.words.size() < 200) {
                LrcWord word = new LrcWord();
                word.timeMs = pending >= 0 ? pending : line.timeMs;
                word.startChar = plain.length();
                word.text = segment;
                line.words.add(word);
            }
            plain.append(segment);
            pending = -1;
        }
        line.text = plain.toString().trim();
        if (!line.text.equals(plain.toString())) {
            int lead = 0;
            while (lead < plain.length()
                    && Character.isWhitespace(plain.charAt(lead))) lead++;
            for (LrcWord word : line.words) {
                word.startChar = Math.max(0, word.startChar - lead);
            }
        }
        boolean timed = false;
        for (LrcWord word : line.words) {
            if (word.timeMs != line.timeMs) timed = true;
        }
        if (!timed) line.words.clear();
    }

    private static long parseStamp(String s) {
        try {
            int colon = s.indexOf(':');
            if (colon <= 0) return -1;
            long min = Long.parseLong(s.substring(0, colon).trim());
            String rest = s.substring(colon + 1).trim();
            double sec = Double.parseDouble(rest);
            if (min < 0 || min > 10000 || Double.isNaN(sec)
                    || Double.isInfinite(sec) || sec < 0 || sec >= 60) return -1;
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

    public static int lrcHighlightedChars(LrcLine line, long nextLineMs,
                                          long positionMs) {
        if (line == null || line.text.isEmpty()) return 0;
        if (positionMs <= line.timeMs) return 0;
        if (!line.words.isEmpty()) {
            int chars = 0;
            for (LrcWord word : line.words) {
                if (positionMs >= word.endMs) {
                    chars = word.startChar + word.text.length();
                } else if (positionMs > word.timeMs) {
                    long span = Math.max(1, word.endMs - word.timeMs);
                    int part = (int) (word.text.length()
                            * (positionMs - word.timeMs) / span);
                    chars = word.startChar + Math.min(word.text.length(), part);
                    break;
                } else {
                    break;
                }
            }
            return Math.min(line.text.length(), chars);
        }
        long end = nextLineMs > line.timeMs ? nextLineMs : line.timeMs + 5000;
        if (positionMs >= end) return line.text.length();
        return (int) (line.text.length() * (positionMs - line.timeMs)
                / (end - line.timeMs));
    }

    public static boolean isLrcName(String name) {
        return name != null
                && name.toLowerCase(Locale.ROOT).endsWith(".lrc");
    }

    public static String baseNameNoExt(String name) {
        if (name == null) return "";
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        String base = slash >= 0 ? name.substring(slash + 1) : name;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        return base.trim().toLowerCase(Locale.ROOT);
    }

    public static String sidecarKey(String provider, String parentDocumentId,
                                    String fileName) {
        return safe(provider) + "|" + safe(parentDocumentId) + "|"
                + baseNameNoExt(fileName);
    }

    public static int averageColor(int[] pixels) {
        if (pixels == null || pixels.length == 0) return 0;
        long r = 0;
        long g = 0;
        long b = 0;
        int count = 0;
        for (int pixel : pixels) {
            int alpha = (pixel >>> 24) & 0xFF;
            if (alpha < 128) continue;
            r += (pixel >> 16) & 0xFF;
            g += (pixel >> 8) & 0xFF;
            b += pixel & 0xFF;
            count++;
        }
        if (count == 0) return 0;
        return 0xFF000000 | ((int) (r / count) << 16)
                | ((int) (g / count) << 8) | (int) (b / count);
    }

    public static int blendColor(int base, int tint, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        int r = Math.round(((base >> 16) & 0xFF) * (1f - t)
                + ((tint >> 16) & 0xFF) * t);
        int g = Math.round(((base >> 8) & 0xFF) * (1f - t)
                + ((tint >> 8) & 0xFF) * t);
        int b = Math.round((base & 0xFF) * (1f - t) + (tint & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    public static int backdropColor(int base, int coverColor, boolean dark) {
        if (coverColor == 0) return base;
        int r = (coverColor >> 16) & 0xFF;
        int g = (coverColor >> 8) & 0xFF;
        int b = coverColor & 0xFF;
        int gray = (r + g + b) / 3;
        int soft = 0xFF000000
                | (Math.round(r * 0.65f + gray * 0.35f) << 16)
                | (Math.round(g * 0.65f + gray * 0.35f) << 8)
                | Math.round(b * 0.65f + gray * 0.35f);
        return blendColor(base, soft, dark ? 0.42f : 0.22f);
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

    public static String tagKey(String s) {
        if (s == null) return "";
        String t = s.replace('\u3000', ' ').replace('\u00A0', ' ')
                .trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (Character.isWhitespace(c)) {
                space = sb.length() > 0;
                continue;
            }
            if (space) sb.append(' ');
            space = false;
            sb.append(c);
        }
        return sb.toString();
    }

    public static String cleanTag(String s) {
        if (s == null) return "";
        return s.replace('\u3000', ' ').replace('\u00A0', ' ')
                .replaceAll("\\s+", " ").trim();
    }

    public static List<String> splitArtists(String artist) {
        List<String> out = new ArrayList<>();
        String raw = cleanTag(artist);
        if (raw.isEmpty()) return out;
        String marked = raw
                .replaceAll("(?i)\\s+(?:feat\\.?|ft\\.?|featuring)\\s+", "\u0001")
                .replaceAll("\\s*[、;；]\\s*", "\u0001")
                .replaceAll("\\s+[/&]\\s+", "\u0001");
        Set<String> seen = new HashSet<>();
        for (String part : marked.split("\u0001")) {
            String name = cleanTag(part);
            if (!name.isEmpty() && seen.add(tagKey(name))) out.add(name);
        }
        if (out.isEmpty()) out.add(raw);
        return out;
    }

    public static final class TrackGroup {
        public String title = "";
        public String subtitle = "";
        public boolean unknown;
        public final List<MusicTrack> tracks = new ArrayList<>();
    }

    public static List<TrackGroup> groupTracks(List<MusicTrack> tracks,
                                               boolean byAlbum) {
        java.util.Map<String, TrackGroup> map =
                new java.util.LinkedHashMap<>();
        if (tracks != null) {
            for (MusicTrack t : tracks) {
                if (t == null) continue;
                if (byAlbum) {
                    String album = cleanTag(t.album);
                    String artist = cleanTag(t.artist);
                    String key = album.isEmpty() ? ""
                            : tagKey(album) + "\u0001" + tagKey(artist);
                    TrackGroup group = map.get(key);
                    if (group == null) {
                        group = new TrackGroup();
                        group.unknown = album.isEmpty();
                        group.title = album.isEmpty() ? "未知专辑" : album;
                        group.subtitle = artist;
                        map.put(key, group);
                    }
                    group.tracks.add(t);
                } else {
                    List<String> names = splitArtists(t.artist);
                    if (names.isEmpty()) names.add("未知歌手");
                    for (String name : names) {
                        String key = "未知歌手".equals(name)
                                ? "" : tagKey(name);
                        TrackGroup group = map.get(key);
                        if (group == null) {
                            group = new TrackGroup();
                            group.unknown = key.isEmpty();
                            group.title = name;
                            map.put(key, group);
                        }
                        group.tracks.add(t);
                    }
                }
            }
        }
        List<TrackGroup> out = new ArrayList<>(map.values());
        Collections.sort(out, (a, b) -> {
            if (a.unknown != b.unknown) return a.unknown ? 1 : -1;
            int byTitle = tagKey(a.title).compareTo(tagKey(b.title));
            if (byTitle != 0) return byTitle;
            return tagKey(a.subtitle).compareTo(tagKey(b.subtitle));
        });
        return out;
    }

    public static MusicTrack mergeRescan(MusicTrack oldTrack,
                                         MusicTrack fresh) {
        if (oldTrack == null) return fresh;
        if (fresh == null) return oldTrack;
        MusicTrack merged = oldTrack.copy();
        if (!cleanTag(fresh.title).isEmpty()) {
            merged.title = cleanTag(fresh.title);
        }
        if (!cleanTag(fresh.artist).isEmpty()) {
            merged.artist = cleanTag(fresh.artist);
        }
        if (!cleanTag(fresh.album).isEmpty()) {
            merged.album = cleanTag(fresh.album);
        }
        if (fresh.durationMs > 0) merged.durationMs = fresh.durationMs;
        merged.rgPresent = fresh.rgPresent;
        merged.rgGainDb = fresh.rgGainDb;
        merged.rgPeak = fresh.rgPeak;
        merged.available = true;
        return merged;
    }

    public static boolean needsRescan(List<MusicTrack> tracks) {
        if (tracks == null) return false;
        for (MusicTrack t : tracks) {
            if (t != null && !t.isOnline() && !t.rgPresent) return true;
        }
        return false;
    }

    public static final String MEDIA_ROOT = "root";
    public static final String MEDIA_LIBRARY = "library";
    public static final String MEDIA_LIKED = "liked";
    public static final String MEDIA_PLAYLISTS = "playlists";

    public static String mediaIdForTrack(String parent, long trackId) {
        return safe(parent) + ":" + trackId;
    }

    public static String mediaIdForPlaylist(long playlistId) {
        return "playlist:" + playlistId;
    }

    public static String mediaIdForPlaylistTrack(long playlistId,
                                                 long trackId) {
        return "playlist:" + playlistId + ":" + trackId;
    }

    public static long[] parseMediaId(String mediaId) {
        if (mediaId == null) return null;
        String[] parts = mediaId.trim().split(":");
        try {
            if (parts.length == 2
                    && (MEDIA_LIBRARY.equals(parts[0])
                    || MEDIA_LIKED.equals(parts[0]))) {
                long trackId = Long.parseLong(parts[1]);
                return trackId > 0
                        ? new long[]{MEDIA_LIBRARY.equals(parts[0]) ? 0 : 1,
                                -1, trackId} : null;
            }
            if (parts.length == 3 && "playlist".equals(parts[0])) {
                long playlistId = Long.parseLong(parts[1]);
                long trackId = Long.parseLong(parts[2]);
                return playlistId > 0 && trackId > 0
                        ? new long[]{2, playlistId, trackId} : null;
            }
        } catch (NumberFormatException ignored) {
        }
        return null;
    }

    public static boolean browseClientAllowed(String packageName,
                                              String ownPackage) {
        if (packageName == null || packageName.isEmpty()) return false;
        return packageName.equals(ownPackage)
                || packageName.equals("com.google.android.projection.gearhead")
                || packageName.equals("com.google.android.carassistant")
                || packageName.equals("com.google.android.apps.automotive.templates.host")
                || packageName.equals("android")
                || packageName.equals("com.android.systemui");
    }

    public static int clampCacheMb(int mb) {
        if (mb <= 128) return 128;
        if (mb <= 256) return 256;
        if (mb <= 512) return 512;
        if (mb <= 1024) return 1024;
        return 2048;
    }

    public static String formatBytes(long bytes) {
        if (bytes <= 0) return "0 B";
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.ROOT, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.ROOT, "%.0f MB", mb);
        return String.format(Locale.ROOT, "%.1f GB", mb / 1024.0);
    }

    public static String sleepLabel(long remainingMs, boolean atTrackEnd) {
        if (atTrackEnd) return "定时 · 本曲结束";
        if (remainingMs > 0) {
            long ceilSec = (remainingMs + 999L) / 1000L;
            return "定时 " + formatTime(ceilSec * 1000L);
        }
        return "定时关闭";
    }

    public static long queueRenderSignature(List<Long> trackIds, int index,
                                            boolean playing) {
        long hash = trackIds == null ? 0 : trackIds.size();
        if (trackIds != null) {
            for (Long id : trackIds) hash = hash * 31 + (id == null ? 0 : id);
        }
        hash = hash * 31 + index;
        hash = hash * 31 + (playing ? 1 : 0);
        return hash;
    }

    public static long tickDelayMs(boolean playing, boolean buffering,
                                   boolean sleepActive) {
        return playing || buffering || sleepActive ? 1000L : 5000L;
    }

    public static String miniPlayerSignature(String trackKey, boolean playing,
                                             boolean hasQueue) {
        if (!hasQueue) return "";
        return (trackKey == null ? "" : trackKey) + "|" + playing;
    }

    public static java.util.Map<Long, List<MusicTrack>> groupPlaylistCovers(
            List<Long> playlistIds, List<MusicTrack> tracks, int limitPer) {
        java.util.Map<Long, List<MusicTrack>> out =
                new java.util.LinkedHashMap<>();
        if (playlistIds == null || tracks == null) return out;
        int limit = Math.max(1, Math.min(24, limitPer));
        int n = Math.min(playlistIds.size(), tracks.size());
        for (int i = 0; i < n; i++) {
            Long pid = playlistIds.get(i);
            MusicTrack track = tracks.get(i);
            if (pid == null || track == null) continue;
            List<MusicTrack> list = out.get(pid);
            if (list == null) {
                list = new ArrayList<>();
                out.put(pid, list);
            }
            if (list.size() < limit) list.add(track);
        }
        return out;
    }

    public static List<MusicTrack> mosaicPicks(List<MusicTrack> tracks) {
        List<MusicTrack> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (tracks == null) return out;
        for (MusicTrack track : tracks) {
            if (track == null) continue;
            String key;
            if (track.isOnline()) {
                if (track.coverUrl == null || track.coverUrl.trim().isEmpty()) {
                    continue;
                }
                key = "url:" + track.coverUrl.trim();
            } else if (!cleanTag(track.album).isEmpty()) {
                key = "album:" + tagKey(track.album) + "\u0001"
                        + tagKey(track.artist);
            } else {
                key = "track:" + safe(track.sourceKey) + safe(track.uri);
            }
            if (!seen.add(key)) continue;
            out.add(track);
            if (out.size() >= 4) break;
        }
        return out;
    }
}
