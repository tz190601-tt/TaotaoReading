package com.taotao.wanxiang.ui;

import com.taotao.wanxiang.R;
import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.taotao.wanxiang.data.Book;
import com.taotao.wanxiang.data.BookDownloader;
import com.taotao.wanxiang.data.DownloadLogic;
import com.taotao.wanxiang.data.DownloadedStore;
import com.taotao.wanxiang.util.App;
import com.taotao.wanxiang.util.Dimen;

public final class DownloadUi {

    private DownloadUi() {}

    public static void show(final Activity act, final Book book,
                            final Runnable onChanged, final int[] colorsOrNull) {
        if (act == null || book == null) return;
        if (book.type != 1) {
            Widgets.toast(act, "本地书籍已保存在设备上，无需下载");
            return;
        }
        final DownloadedStore store = new DownloadedStore(act);

        App.io().execute(() -> {
            final DownloadedStore.Meta meta = store.meta(book.id);

            if (meta != null && !BookDownloader.get().isDownloading(book.id)) {
                store.saveMeta(book.id, meta.total, meta.done, meta.status, meta.failed);
            }
            boolean comic = false;
            try {
                if (book.sourceUrl != null) {
                    com.taotao.wanxiang.data.SourceDao.SourceRow row =
                            new com.taotao.wanxiang.data.SourceDao(act).getByUrl(book.sourceUrl);
                    if (row != null && row.rawJson != null) {
                        comic = com.taotao.wanxiang.source.BookSource.isComicCached(row.url, row.rawJson);
                    }
                }
            } catch (Exception ignored) {
                comic = false;
            }
            final boolean fComic = comic;
            App.onMain(() -> showWithMeta(act, book, store, meta, onChanged, colorsOrNull, fComic));
        });
    }

    private static void showWithMeta(final Activity act, final Book book,
                                     final DownloadedStore store,
                                     final DownloadedStore.Meta meta,
                                     final Runnable onChanged, final int[] colorsOrNull,
                                     final boolean comic) {
        final String unit = comic ? "话" : "章";
        if (act.isFinishing() || act.isDestroyed()) return;
        int queuedPos = BookDownloader.get().queuePosition(book.id);
        if (queuedPos > 0) {
            GlassDialog.Builder qb = new GlassDialog.Builder(act)
                    .title("下载整本")
                    .message("《" + safeName(book) + "》已在下载队列中（第 " + queuedPos + " 位），前面的下载完成后自动开始。")
                    .negative("关闭", null)
                    .positiveDanger("移出队列", () -> {
                        BookDownloader.get().removeQueued(book.id);
                        Widgets.toast(act, "已移出下载队列");
                        if (onChanged != null) onChanged.run();
                    });
            applyColors(qb, colorsOrNull);
            qb.show();
            return;
        }
        if (BookDownloader.get().isDownloading(book.id)) {
            int done = meta == null ? 0 : meta.done;
            int total = meta == null ? 0 : meta.total;
            Widgets.toast(act, total > 0
                    ? "正在下载本书（已完成 " + done + "/" + total + " " + unit + "）"
                    : "正在下载本书…");
            return;
        }
        if (meta != null && meta.status == DownloadedStore.STATUS_COMPLETE) {
            GlassDialog.Builder b = new GlassDialog.Builder(act)
                    .title("下载整本")
                    .message("《" + safeName(book) + "》已全部下载（共 " + meta.total
                            + " " + unit + "），无网络也可阅读。")
                    .negative("关闭", null)
                    .positiveDanger("删除下载", () -> {
                        App.io().execute(() -> {
                            final boolean removed = store.deleteBook(book.id);
                            App.onMain(() -> {
                                Widgets.toast(act, removed
                                        ? "已删除本地下载（书架记录保留）"
                                        : "删除下载失败，请稍后重试");
                                if (removed && onChanged != null) onChanged.run();
                            });
                        });
                    });
            applyColors(b, colorsOrNull);
            b.show();
            return;
        }
        startDownload(act, book, store, onChanged, colorsOrNull, unit);
    }

    private static void startDownload(final Activity act, final Book book,
                                      final DownloadedStore store,
                                      final Runnable onChanged, final int[] colorsOrNull,
                                      final String unit) {

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Dimen.dp(act, Design.SPACE_XS), Dimen.dp(act, Design.SPACE_SM),
                Dimen.dp(act, Design.SPACE_XS), Dimen.dp(act, Design.SPACE_XS));
        final ProgressBar bar = new ProgressBar(act, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        box.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        final TextView status = Widgets.text(act, "正在准备目录…",
                Design.TEXT_SUB, Design.textSecondary, false);
        if (colorsOrNull != null && colorsOrNull.length == 4) {

            status.setTextColor(colorsOrNull[2]);
        }
        status.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Dimen.dp(act, Design.SPACE_ITEM);
        box.addView(status, slp);

        GlassDialog.Builder b = new GlassDialog.Builder(act)
                .title("下载整本")
                .content(box)
                .cancelable(false)
                .positive("暂停", () -> BookDownloader.get().pause())
                .negative("取消下载", () -> BookDownloader.get().cancelBook(book.id));
        applyColors(b, colorsOrNull);
        final GlassDialog.Handle dialog = b.build();
        dialog.show();

        final BookDownloader.Listener[] listenerRef = new BookDownloader.Listener[1];
        final Application.ActivityLifecycleCallbacks[] lifecycleRef =
                new Application.ActivityLifecycleCallbacks[1];
        final Runnable unregisterLifecycle = () -> {
            if (lifecycleRef[0] != null) {
                try {
                    act.getApplication().unregisterActivityLifecycleCallbacks(lifecycleRef[0]);
                } catch (Exception ignored) {}
                lifecycleRef[0] = null;
            }
        };
        lifecycleRef[0] = new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityDestroyed(Activity a) {
                if (a != act) return;
                unregisterLifecycle.run();
                if (listenerRef[0] != null) {
                    BookDownloader.get().detachListener(listenerRef[0]);
                }
                if (dialog.isShowing()) dialog.dismiss();
            }
            @Override public void onActivityCreated(Activity a, Bundle b) {}
            @Override public void onActivityStarted(Activity a) {}
            @Override public void onActivityResumed(Activity a) {}
            @Override public void onActivityPaused(Activity a) {}
            @Override public void onActivityStopped(Activity a) {}
            @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
        };
        try {
            act.getApplication().registerActivityLifecycleCallbacks(lifecycleRef[0]);
        } catch (Exception ignored) {
            lifecycleRef[0] = null;
        }
        listenerRef[0] = new BookDownloader.Listener() {
            @Override
            public void onProgress(long bookId, int done, int total, int failedCount) {
                if (act.isFinishing() || act.isDestroyed() || !dialog.isShowing()) return;
                if (total > 0) {
                    bar.setProgress(DownloadLogic.percent(total, done));
                    status.setText(status.getContext().getString(R.string.download_summary,
                            done, total, unit,
                            failedCount > 0 ?
                                    status.getContext().getString(R.string.download_failed, failedCount, unit) : ""));
                }
            }

            @Override
            public void onFinished(long bookId, BookDownloader.Result r) {
                unregisterLifecycle.run();
                if (dialog.isShowing()) dialog.dismiss();
                if (act.isFinishing() || act.isDestroyed()) return;
                if (onChanged != null) onChanged.run();
                if (r.error != null) {
                    Widgets.toast(act, r.error);
                } else if (r.paused) {
                    Widgets.toast(act, "已暂停，已保存 " + r.done + " " + unit + "，再次下载可继续");
                } else if (r.cancelled) {
                    Widgets.toast(act, "已取消下载，已保存 " + r.done + " " + unit + "，下次可继续");
                } else if (r.failed == null || r.failed.isEmpty()) {
                    Widgets.toast(act, "下载完成，共 " + r.total + " " + unit + "，可离线阅读"
                            + crossSummary(r));
                } else {
                    String msg = "成功下载 " + r.done + " / " + r.total + " " + unit + "。\n"
                            + DownloadLogic.failedSummary(r.failed)
                            + crossSummary(r);
                    GlassDialog.Builder ib = new GlassDialog.Builder(act)
                            .title("下载完成（部分失败）")
                            .message(msg)
                            .negative("知道了", null)
                            .positive("重试失败" + unit, () ->
                                    startDownload(act, book, store, onChanged, colorsOrNull, unit));
                    applyColors(ib, colorsOrNull);
                    ib.show();
                }
            }
        };
        int queuedAt = BookDownloader.get().start(act, book, listenerRef[0]);
        if (queuedAt > 0) {
            unregisterLifecycle.run();
            if (dialog.isShowing()) dialog.dismiss();
            Widgets.toast(act, "已加入下载队列（第 " + queuedAt + " 位）");
        }
    }

    private static String crossSummary(BookDownloader.Result r) {
        if (r == null || !r.crossChecked) {
            return "";
        }
        int checked = r.mainWins + r.backupWins + r.mainOnly;
        if (checked <= 0) {
            return "";
        }
        String s = "\n多源校验：共 " + checked + " 章，备用源胜出 " + r.backupWins + " 章";
        if (r.residualPolluted > 0) {
            s += "\n仍有 " + r.residualPolluted + " 章疑似污染";
        }
        return s;
    }

    private static void applyColors(GlassDialog.Builder b, int[] colorsOrNull) {
        if (colorsOrNull != null && colorsOrNull.length == 4) {
            b.colors(colorsOrNull[0], colorsOrNull[1], colorsOrNull[2], colorsOrNull[3]);
        }
    }

    private static String safeName(Book book) {
        return book.name == null || book.name.isEmpty() ? "本书" : book.name;
    }
}
