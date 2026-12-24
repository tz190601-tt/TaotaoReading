package com.taotao.wanxiang.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.taotao.wanxiang.ui.HomeLogic;
import com.taotao.wanxiang.video.WatchEntry;

public final class ResumeState {
    private ResumeState() {}

    private static SharedPreferences store(Context ctx) {
        return ctx.getSharedPreferences("reading_resume", Context.MODE_PRIVATE);
    }

    public static void save(Context ctx, long id, int chapter, int offset,
                            int page, int pages, boolean end) {
        if (page < 0 || page >= pages) return;
        store(ctx).edit().putString("book:" + id,
                chapter + ":" + offset + ":" + page + ":" + pages + ":" + end).apply();
    }

    public static int progress(Context ctx, Book book) {
        int chapter = book.lastChapterIndex;
        String[] parts = store(ctx).getString("book:" + book.id, "").split(":");
        if (parts.length == 5 && parts[0].equals(String.valueOf(chapter))
                && parts[1].equals(String.valueOf(book.lastReadOffset))) {
            try {
                int page = Integer.parseInt(parts[2]);
                int pages = Integer.parseInt(parts[3]);
                return HomeLogic.bookProgress(book.totalChapters, chapter, page, pages,
                        pages > 0 && page == pages - 1 && Boolean.parseBoolean(parts[4]));
            } catch (NumberFormatException ignored) {
            }
        }
        return HomeLogic.bookProgress(book.totalChapters, chapter, 0, 0, false);
    }

    private static String videoKey(WatchEntry entry) {
        return "video:" + entry.siteKey.length() + ":" + entry.siteKey + entry.vodId;
    }

    public static void rememberNext(Context ctx, WatchEntry entry, String next) {
        if (entry.siteKey == null || !HomeLogic.isVideoFinished(entry.positionMs, entry.durationMs)) return;
        store(ctx).edit().putString(videoKey(entry), entry.updateTime + ":" + next).apply();
    }

    public static String next(Context ctx, WatchEntry entry) {
        if (entry.siteKey == null) return null;
        String value = store(ctx).getString(videoKey(entry), "");
        String prefix = entry.updateTime + ":";
        return value.startsWith(prefix) ? value.substring(prefix.length()) : null;
    }
}
