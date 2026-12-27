package com.taotao.wanxiang.data;

import android.content.Context;

import com.taotao.wanxiang.music.MusicDao;
import com.taotao.wanxiang.music.MusicSource;
import com.taotao.wanxiang.music.MusicSourceParser;
import com.taotao.wanxiang.source.BookSource;
import com.taotao.wanxiang.source.SourceCompatibility;
import com.taotao.wanxiang.util.Json;
import com.taotao.wanxiang.video.VideoException;
import com.taotao.wanxiang.video.VideoRepository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AggregateImporter {

    public static final int MAX_AGGREGATE_BYTES = 20 * 1024 * 1024;

    private AggregateImporter() {
    }

    public static final class Sections {
        public String name = "涛涛万象聚合源";
        public String version = "";
        public String bookJson = "";
        public String videoJson = "";
        public final List<String> musicJsons = new ArrayList<>();
        public int bookCount;
        public int videoCount;
        public int musicCount;
        public final List<String> errors = new ArrayList<>();

        public boolean hasAny() {
            return bookCount > 0 || videoCount > 0 || musicCount > 0;
        }
    }

    public static final class Preview {
        public Sections sections;
        public int bookValid;
        public int bookComic;
        public int videoValid;
        public int videoSkipped;
        public final List<MusicSource> musicSources = new ArrayList<>();
        public int musicErrors;
        public final List<String> errors = new ArrayList<>();

        public boolean hasValid() {
            return bookValid > 0 || videoValid > 0 || !musicSources.isEmpty();
        }

        public String message() {
            StringBuilder sb = new StringBuilder();
            sb.append(sections.name);
            if (!sections.version.isEmpty()) {
                sb.append(" · ").append(sections.version);
            }
            sb.append("\n书源 ").append(bookValid);
            if (bookComic > 0) {
                sb.append("（含漫画 ").append(bookComic).append("）");
            }
            sb.append("\n影视站点 ").append(videoValid);
            if (videoSkipped > 0) {
                sb.append("（跳过 ").append(videoSkipped).append("）");
            }
            sb.append("\n音乐源 ").append(musicSources.size());
            for (MusicSource s : musicSources) {
                sb.append("\n").append(s.name).append(" v").append(s.protocolVersion)
                        .append(" · ").append(s.host());
                if (!s.mediaHosts.isEmpty()) {
                    sb.append(" · 媒体域名：");
                    for (int i = 0; i < s.mediaHosts.size(); i++) {
                        if (i > 0) sb.append("、");
                        String host = s.mediaHosts.get(i);
                        sb.append("*".equals(host) ? "任意 HTTPS 域名" : host);
                    }
                }
            }
            sb.append("\n导入只覆盖同名源，不删除已有源"
                    + "（例外：已移除的 iTunes/Deezer 试听源会被清理，"
                    + "包内同类试听源不会导入）。");
            if (!errors.isEmpty()) {
                sb.append("\n").append(String.join("\n", errors));
            }
            return sb.toString();
        }
    }

    public static final class Report {
        public int bookSaved;
        public int bookComic;
        public int videoAccepted;
        public int videoSkipped;
        public int musicAdded;
        public int musicUpdated;
        public int failedSections;
        public final List<String> notes = new ArrayList<>();

        public boolean allFailed() {
            return bookSaved == 0 && videoAccepted == 0
                    && musicAdded == 0 && musicUpdated == 0
                    && failedSections > 0;
        }

        public String summary() {
            StringBuilder sb = new StringBuilder(allFailed()
                    ? "聚合源导入失败"
                    : failedSections > 0 ? "聚合源部分导入完成" : "聚合源导入完成");
            sb.append("\n书源 ").append(bookSaved);
            if (bookComic > 0) {
                sb.append("（含漫画 ").append(bookComic).append("）");
            }
            sb.append("\n影视站点 ").append(videoAccepted);
            if (videoSkipped > 0) {
                sb.append("（跳过 ").append(videoSkipped).append("）");
            }
            sb.append("\n音乐源 新增 ").append(musicAdded)
                    .append(" · 更新 ").append(musicUpdated);
            for (String note : notes) {
                sb.append("\n").append(note);
            }
            return sb.toString();
        }
    }

    public static boolean isAggregate(String text) {
        if (text == null) return false;
        String trimmed = text.trim();
        if (!trimmed.startsWith("{")) return false;
        try {
            Map<String, Object> map = Json.asObject(Json.parse(trimmed));
            return map.get("taotaoAggregate") instanceof Number;
        } catch (Exception e) {
            return false;
        }
    }

    public static Sections parse(String text) {
        Sections sections = new Sections();
        if (text == null || text.trim().isEmpty()) {
            sections.errors.add("聚合源为空");
            return sections;
        }
        if (text.length() > MAX_AGGREGATE_BYTES) {
            sections.errors.add("聚合源超过 20 MiB 上限");
            return sections;
        }
        Map<String, Object> map;
        try {
            map = Json.asObject(Json.parse(text));
        } catch (Exception e) {
            sections.errors.add("聚合源不是有效 JSON");
            return sections;
        }
        Object marker = map.get("taotaoAggregate");
        if (!(marker instanceof Number)) {
            sections.errors.add("不是聚合源文件");
            return sections;
        }
        if (((Number) marker).doubleValue() != 1.0) {
            sections.errors.add("不支持的聚合源版本");
            return sections;
        }
        String name = Json.getString(map, "name", "").trim();
        if (!name.isEmpty()) sections.name = name;
        sections.version = Json.getString(map, "version", "").trim();

        List<Object> books = Json.asArray(map.get("bookSources"));
        sections.bookCount = books.size();
        if (!books.isEmpty()) {
            sections.bookJson = Json.stringify(books);
        }

        List<Object> videos = Json.asArray(map.get("videoSites"));
        sections.videoCount = videos.size();
        if (!videos.isEmpty()) {
            Map<String, Object> videoConfig = new LinkedHashMap<>();
            videoConfig.put("sites", videos);
            List<Object> parses = Json.asArray(map.get("videoParses"));
            if (!parses.isEmpty()) {
                videoConfig.put("parses", parses);
            }
            sections.videoJson = Json.stringify(videoConfig);
        }

        List<Object> musics = Json.asArray(map.get("musicSources"));
        sections.musicCount = musics.size();
        if (!musics.isEmpty()) {
            List<Object> v2 = new ArrayList<>();
            List<Object> v3 = new ArrayList<>();
            for (Object item : musics) {
                Map<String, Object> itemMap = Json.asObject(item);
                if (itemMap.get("operations") != null) {
                    v3.add(item);
                } else {
                    v2.add(item);
                }
            }
            if (!v2.isEmpty()) {
                sections.musicJsons.add(musicConfigJson(2, v2));
            }
            if (!v3.isEmpty()) {
                sections.musicJsons.add(musicConfigJson(3, v3));
            }
        }

        if (!sections.hasAny()) {
            sections.errors.add("聚合源里没有书源、影视站点或音乐源");
        }
        return sections;
    }

    private static String musicConfigJson(int version, List<Object> sources) {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("version", version);
        config.put("sources", sources);
        return Json.stringify(config);
    }

    public static Preview preview(String text) {
        Preview preview = new Preview();
        preview.sections = parse(text);
        preview.errors.addAll(preview.sections.errors);
        if (!preview.sections.bookJson.isEmpty()) {
            List<BookSource> books = dedupBooks(
                    BookSource.parseArray(preview.sections.bookJson));
            preview.bookValid = books.size();
            for (BookSource s : books) {
                if (s.isComic()) preview.bookComic++;
            }
            if (books.isEmpty()) {
                preview.errors.add("书源段没有有效书源");
            }
        }
        if (!preview.sections.videoJson.isEmpty()) {
            try {
                com.taotao.wanxiang.video.VideoConfigParser.Result parsed =
                        com.taotao.wanxiang.video.VideoConfigParser.parse(
                                preview.sections.videoJson);
                preview.videoValid = parsed.sites.size();
                preview.videoSkipped = parsed.skippedSpider + parsed.skippedUnknown
                        + parsed.skippedInvalid + parsed.duplicateKeys;
                if (parsed.sites.isEmpty()) {
                    preview.errors.add("影视段没有可用 CMS 站点");
                }
            } catch (VideoException e) {
                preview.errors.add("影视段解析失败：" + e.getMessage());
            }
        }
        Map<String, MusicSource> musicById = new LinkedHashMap<>();
        for (String musicJson : preview.sections.musicJsons) {
            MusicSourceParser.Result parsed = MusicSourceParser.parseConfig(musicJson);
            for (MusicSource s : parsed.sources) {
                if (!isRemovedPreviewSource(s.id)) {
                    musicById.put(s.id == null ? "" : s.id, s);
                }
            }
            preview.errors.addAll(parsed.errors);
            preview.musicErrors += parsed.errors.size();
        }
        preview.musicSources.addAll(musicById.values());
        return preview;
    }

    private static boolean isRemovedPreviewSource(String id) {
        return id != null && ("itunes".equalsIgnoreCase(id)
                || "deezer".equalsIgnoreCase(id));
    }

    private static List<BookSource> dedupBooks(List<BookSource> sources) {
        Map<String, BookSource> dedup = new LinkedHashMap<>();
        for (BookSource s : sources) {
            if (s.bookSourceUrl != null && !s.bookSourceUrl.trim().isEmpty()) {
                dedup.put(s.bookSourceUrl, s);
            }
        }
        return new ArrayList<>(dedup.values());
    }

    public static Report importAll(Context ctx, String text) {
        Preview preview = preview(text);
        Report report = new Report();
        Sections sections = preview.sections;
        if (!sections.errors.isEmpty() && !sections.hasAny()) {
            report.notes.addAll(sections.errors);
            return report;
        }

        if (!sections.bookJson.isEmpty()) {
            List<BookSource> books = dedupBooks(BookSource.parseArray(sections.bookJson));
            List<SourceDao.SourceRow> rows = new ArrayList<>();
            int comics = 0;
            for (BookSource s : books) {
                SourceDao.SourceRow row = new SourceDao.SourceRow();
                row.url = s.bookSourceUrl;
                row.name = s.bookSourceName;
                row.group = s.bookSourceGroup;
                row.enabled = s.enabled;
                row.rawJson = s.rawJson;
                rows.add(row);
                if (s.isComic()) comics++;
            }
            boolean bookFailed = false;
            if (rows.isEmpty()) {
                bookFailed = true;
                report.failedSections++;
                report.notes.add("书源段没有有效书源");
            }
            try {
                report.bookSaved = new SourceDao(ctx).upsertAll(rows);
            } catch (RuntimeException e) {
                report.bookSaved = 0;
                bookFailed = true;
                report.failedSections++;
                report.notes.add("书源段导入失败："
                        + (e.getMessage() == null ? "未知错误" : e.getMessage()));
            }
            report.bookComic = Math.min(comics, report.bookSaved);
            if (!bookFailed && report.bookSaved < rows.size()) {
                report.failedSections++;
                report.notes.add("书源段导入失败：成功 " + report.bookSaved
                        + "，共 " + rows.size());
            }
            String compat = SourceCompatibility.summarizeBatch(books);
            if (!compat.isEmpty()) {
                report.notes.add(compat);
            }
        }

        if (!sections.videoJson.isEmpty()) {
            try {
                VideoRepository.ImportReport video = new VideoRepository(ctx)
                        .importAggregate(sections.name, sections.videoJson);
                report.videoAccepted = video.accepted;
                report.videoSkipped = video.skippedSpider + video.skippedUnknown
                        + video.skippedInvalid + video.duplicateKeys;
            } catch (VideoException e) {
                report.failedSections++;
                report.notes.add("影视段导入失败：" + e.getMessage());
            }
        }

        try {
            MusicDao dao = new MusicDao(ctx);
            dao.deleteSource("itunes");
            dao.deleteSource("deezer");
            if (!preview.musicSources.isEmpty()) {
                MusicDao.ImportOutcome outcome =
                        dao.importSources(preview.musicSources, "");
                report.musicAdded = outcome.added;
                report.musicUpdated = outcome.updated;
                report.notes.addAll(outcome.conflicts);
                if (!outcome.conflicts.isEmpty()) {
                    report.failedSections++;
                }
            }
            if (preview.musicErrors > 0) {
                report.failedSections++;
            }
        } catch (RuntimeException e) {
            report.failedSections++;
            report.notes.add("音乐段导入失败："
                    + (e.getMessage() == null ? "未知错误" : e.getMessage()));
        }
        for (String error : preview.errors) {
            if (!report.notes.contains(error)) {
                report.notes.add(error);
            }
        }
        return report;
    }
}
