package com.taotao.reading.ui;

import android.content.Context;
import android.content.Intent;

import com.taotao.reading.data.Book;
import com.taotao.reading.data.BookDao;
import com.taotao.reading.data.SourceDao;
import com.taotao.reading.reader.ComicReaderActivity;
import com.taotao.reading.reader.ReaderActivity;
import com.taotao.reading.source.BookSource;
import com.taotao.reading.util.App;

/**
 * 阅读入口分流（v2.1.0）：漫画书（来源书源 bookSourceType=2）进
 * {@link ComicReaderActivity}，其余（本地书、文字在线书）进原
 * {@link ReaderActivity}，两条线严格不串。
 *
 * <p>判定需要按 book.sourceUrl 查书源并解析 rawJson（DB 读 + JSON 解析），
 * 故统一在 IO 线程判定后回主线程启动 Activity；判定异常一律回退文字
 * 阅读器（与旧行为一致，不让漫画分流故障挡住正常读书）。</p>
 */
public final class ReaderRouter {

    private ReaderRouter() {
    }

    /** 按 Book 对象分流打开。 */
    public static void open(final Context ctx, final Book book) {
        if (ctx == null || book == null) {
            return;
        }
        if (book.type != 1 || book.sourceUrl == null) {
            start(ctx, book.id, false);
            return;
        }
        final long bookId = book.id;
        final String sourceUrl = book.sourceUrl;
        App.io().execute(() -> {
            boolean comic = isComicSource(ctx, sourceUrl);
            App.onMain(() -> start(ctx, bookId, comic));
        });
    }

    /** 按 bookId 分流打开（详情页只有 id 的场景）。 */
    public static void open(final Context ctx, final long bookId) {
        App.io().execute(() -> {
            Book book = new BookDao(ctx).get(bookId);
            if (book == null) {
                return;
            }
            boolean comic = book.type == 1 && book.sourceUrl != null
                    && isComicSource(ctx, book.sourceUrl);
            App.onMain(() -> start(ctx, bookId, comic));
        });
    }

    private static boolean isComicSource(Context ctx, String sourceUrl) {
        try {
            SourceDao.SourceRow row = new SourceDao(ctx).getByUrl(sourceUrl);
            if (row == null || row.rawJson == null) {
                return false;
            }
            return BookSource.parse(row.rawJson).isComic();
        } catch (Exception e) {
            return false;
        }
    }

    private static void start(Context ctx, long bookId, boolean comic) {
        Intent i = new Intent(ctx,
                comic ? ComicReaderActivity.class : ReaderActivity.class);
        i.putExtra("bookId", bookId);
        ctx.startActivity(i);
    }
}
