package com.taotao.wanxiang.music;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class M3uPlaylist {

    public static final class Entry {
        public long durationSec = -1;
        public String artist = "";
        public String title = "";
        public String location = "";

        public String label() {
            if (!artist.isEmpty() && !title.isEmpty()) return artist + " - " + title;
            if (!title.isEmpty()) return title;
            return fileNameOf(location);
        }
    }

    public static final class RenderResult {
        public String text = "";
        public int exported;
        public int skipped;
    }

    public static final class MatchResult {
        public final List<Long> matchedIds = new ArrayList<>();
        public final List<Entry> unmatched = new ArrayList<>();
        public int duplicates;
    }

    private M3uPlaylist() {}

    public static RenderResult render(String playlistName, List<MusicTrack> tracks,
                                      String baseDir) {
        RenderResult result = new RenderResult();
        StringBuilder sb = new StringBuilder();
        sb.append("#EXTM3U\n");
        String name = clean(playlistName);
        if (!name.isEmpty()) sb.append("#PLAYLIST:").append(name).append('\n');
        if (tracks != null) {
            for (MusicTrack track : tracks) {
                String location = locationOf(track, baseDir);
                if (location.isEmpty()) {
                    result.skipped++;
                    continue;
                }
                long sec = track.durationMs > 0
                        ? Math.round(track.durationMs / 1000.0) : -1;
                sb.append("#EXTINF:").append(sec).append(',')
                        .append(clean(track.displayArtist()))
                        .append(" - ")
                        .append(clean(track.displayTitle()))
                        .append('\n');
                sb.append(clean(location)).append('\n');
                result.exported++;
            }
        }
        result.text = sb.toString();
        return result;
    }

    public static String locationOf(MusicTrack track, String baseDir) {
        if (track == null) return "";
        if (track.isOnline()) {
            String url = track.playUrl == null ? "" : track.playUrl.trim();
            return url;
        }
        String path = localPath(track);
        if (path.isEmpty()) return "";
        if (baseDir != null && !baseDir.trim().isEmpty()) {
            return relativePath(path, baseDir.trim());
        }
        return path;
    }

    public static String localPath(MusicTrack track) {
        if (track == null) return "";
        String key = track.sourceKey == null ? "" : track.sourceKey;
        if (key.startsWith("local:") && !key.startsWith("local:uri:")) {
            String rest = key.substring("local:".length());
            int colon = rest.indexOf(':');
            if (colon >= 0) {
                String path = documentPath(rest.substring(colon + 1));
                if (!path.isEmpty()) return path;
            }
        }
        String uri = track.uri == null ? "" : track.uri.trim();
        if (uri.startsWith("file://")) {
            return stripLeadingSlash(decodePercent(uri.substring("file://".length())));
        }
        int doc = uri.lastIndexOf("/document/");
        if (doc >= 0) {
            String segment = uri.substring(doc + "/document/".length());
            int slash = segment.indexOf('/');
            if (slash >= 0) segment = segment.substring(0, slash);
            return documentPath(decodePercent(segment));
        }
        int tree = uri.lastIndexOf("/tree/");
        if (tree >= 0) {
            String segment = uri.substring(tree + "/tree/".length());
            int slash = segment.indexOf('/');
            if (slash >= 0) segment = segment.substring(0, slash);
            return documentPath(decodePercent(segment));
        }
        return "";
    }

    private static String documentPath(String documentId) {
        if (documentId == null) return "";
        String id = documentId.trim().replace('\\', '/');
        int colon = id.indexOf(':');
        if (colon > 0) {
            String volume = id.substring(0, colon);
            if (!volume.contains("/")) {
                return stripLeadingSlash(id.substring(colon + 1));
            }
        }
        return stripLeadingSlash(id);
    }

    public static String relativePath(String path, String baseDir) {
        List<String> target = segments(normalizePath(path));
        List<String> base = segments(normalizePath(baseDir));
        if (target.isEmpty()) return "";
        int common = 0;
        while (common < target.size() && common < base.size()
                && target.get(common).equalsIgnoreCase(base.get(common))) {
            common++;
        }
        if (common == 0) return join(target, 0);
        StringBuilder sb = new StringBuilder();
        for (int i = common; i < base.size(); i++) {
            if (sb.length() > 0) sb.append('/');
            sb.append("..");
        }
        for (int i = common; i < target.size(); i++) {
            if (sb.length() > 0) sb.append('/');
            sb.append(target.get(i));
        }
        return sb.length() == 0 ? "." : sb.toString();
    }

    public static List<Entry> parse(String text) {
        List<Entry> out = new ArrayList<>();
        if (text == null) return out;
        String body = text.startsWith("\uFEFF") ? text.substring(1) : text;
        Entry pending = null;
        for (String rawLine : body.split("\r\n|\r|\n", -1)) {
            if (out.size() >= 10000) break;
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTINF:")) {
                pending = parseExtinf(line.substring("#EXTINF:".length()));
                continue;
            }
            if (line.startsWith("#")) continue;
            Entry entry = pending == null ? new Entry() : pending;
            pending = null;
            entry.location = line;
            if (entry.title.isEmpty() && entry.artist.isEmpty()) {
                entry.title = stripExtension(fileNameOf(line));
            }
            out.add(entry);
        }
        return out;
    }

    public static String playlistName(String text) {
        if (text == null) return "";
        String body = text.startsWith("\uFEFF") ? text.substring(1) : text;
        for (String rawLine : body.split("\r\n|\r|\n", -1)) {
            String line = rawLine.trim();
            if (line.startsWith("#PLAYLIST:")) {
                return line.substring("#PLAYLIST:".length()).trim();
            }
            if (!line.isEmpty() && !line.startsWith("#")) break;
        }
        return "";
    }

    private static Entry parseExtinf(String rest) {
        Entry entry = new Entry();
        int comma = rest.indexOf(',');
        String head = comma >= 0 ? rest.substring(0, comma).trim() : rest.trim();
        String label = comma >= 0 ? rest.substring(comma + 1).trim() : "";
        String number = head.split("\\s+", 2)[0];
        try {
            double parsed = Double.parseDouble(number);
            entry.durationSec = Double.isNaN(parsed) || Double.isInfinite(parsed)
                    ? -1 : Math.max(-1L, Math.min(86400L, Math.round(parsed)));
        } catch (Exception ignored) {
            entry.durationSec = -1;
        }
        int sep = label.indexOf(" - ");
        if (sep > 0) {
            entry.artist = label.substring(0, sep).trim();
            entry.title = label.substring(sep + 3).trim();
        } else {
            entry.title = label;
        }
        return entry;
    }

    public static MatchResult match(List<Entry> entries, List<MusicTrack> library) {
        MatchResult result = new MatchResult();
        Set<Long> seen = new HashSet<>();
        List<MusicTrack> tracks = library == null
                ? new ArrayList<MusicTrack>() : library;
        if (entries == null) return result;
        List<String> trackPaths = new ArrayList<>();
        for (MusicTrack track : tracks) {
            trackPaths.add(track.isOnline() ? ""
                    : normalizePath(localPath(track)));
        }
        for (Entry entry : entries) {
            MusicTrack best = null;
            int bestScore = 0;
            boolean tie = false;
            for (int ti = 0; ti < tracks.size(); ti++) {
                MusicTrack track = tracks.get(ti);
                int score = score(entry, track, trackPaths.get(ti));
                if (score > bestScore) {
                    bestScore = score;
                    best = track;
                    tie = false;
                } else if (score > 0 && score == bestScore
                        && best != null && track.id != best.id) {
                    tie = true;
                }
            }
            if (best == null || tie) {
                result.unmatched.add(entry);
            } else if (!seen.add(best.id)) {
                result.duplicates++;
            } else {
                result.matchedIds.add(best.id);
            }
        }
        return result;
    }

    private static int score(Entry entry, MusicTrack track, String precomputedPath) {
        String location = entry.location == null ? "" : entry.location.trim();
        if (location.isEmpty()) return 0;
        String lower = location.toLowerCase(Locale.ROOT);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            String play = track.playUrl == null ? "" : track.playUrl.trim();
            return location.equals(play) ? 1000 : 0;
        }
        if (track.isOnline()) return 0;
        String entryPath = normalizePath(location);
        String trackPath = precomputedPath;
        if (entryPath.isEmpty() || trackPath.isEmpty()) return 0;
        if (entryPath.equalsIgnoreCase(trackPath)) return 1000;
        List<String> a = segments(entryPath);
        List<String> b = segments(trackPath);
        int suffix = 0;
        while (suffix < a.size() && suffix < b.size()
                && a.get(a.size() - 1 - suffix)
                        .equalsIgnoreCase(b.get(b.size() - 1 - suffix))) {
            suffix++;
        }
        if (suffix >= 2) return 100 + suffix;
        if (suffix == 1) return 10;
        return 0;
    }

    public static List<Long> moved(List<Long> ids, int index, int delta) {
        if (ids == null || index < 0 || index >= ids.size()) return null;
        int target = index + delta;
        if (target < 0 || target >= ids.size() || target == index) return null;
        List<Long> out = new ArrayList<>(ids);
        Long item = out.remove(index);
        out.add(target, item);
        return out;
    }

    public static String normalizePath(String path) {
        if (path == null) return "";
        String p = decodePercent(path.trim()).replace('\\', '/');
        String lower = p.toLowerCase(Locale.ROOT);
        if (lower.startsWith("file://")) p = p.substring("file://".length());
        List<String> kept = new ArrayList<>();
        for (String segment : p.split("/")) {
            if (segment.isEmpty() || segment.equals(".")) continue;
            if (segment.equals("..")) {
                if (!kept.isEmpty()
                        && !kept.get(kept.size() - 1).equals("..")) {
                    kept.remove(kept.size() - 1);
                } else {
                    kept.add(segment);
                }
            } else {
                kept.add(segment);
            }
        }
        return join(kept, 0);
    }

    public static String fileNameOf(String location) {
        if (location == null) return "";
        String p = decodePercent(location.trim()).replace('\\', '/');
        int slash = p.lastIndexOf('/');
        String name = slash >= 0 ? p.substring(slash + 1) : p;
        int query = name.indexOf('?');
        if (query >= 0) name = name.substring(0, query);
        return name;
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String stripLeadingSlash(String s) {
        String out = s == null ? "" : s.trim();
        while (out.startsWith("/")) out = out.substring(1);
        return out;
    }

    private static List<String> segments(String path) {
        List<String> out = new ArrayList<>();
        for (String segment : path.split("/")) {
            if (!segment.isEmpty()) out.add(segment);
        }
        return out;
    }

    private static String join(List<String> parts, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < parts.size(); i++) {
            if (sb.length() > 0) sb.append('/');
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    private static String clean(String s) {
        if (s == null) return "";
        return s.replace('\r', ' ').replace('\n', ' ').trim();
    }

    static String decodePercent(String s) {
        if (s == null || s.indexOf('%') < 0) return s == null ? "" : s;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length()) {
                int hi = Character.digit(s.charAt(i + 1), 16);
                int lo = Character.digit(s.charAt(i + 2), 16);
                if (hi >= 0 && lo >= 0) {
                    bytes.write((hi << 4) + lo);
                    i += 3;
                    continue;
                }
            }
            int cp = s.codePointAt(i);
            byte[] encoded = new String(Character.toChars(cp))
                    .getBytes(StandardCharsets.UTF_8);
            bytes.write(encoded, 0, encoded.length);
            i += Character.charCount(cp);
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }
}
