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

public final class ReaderRouter {

    private ReaderRouter() {
    }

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
