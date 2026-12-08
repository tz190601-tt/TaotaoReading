package com.taotao.reading.ui;

import android.app.Activity;
import android.app.Dialog;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.taotao.reading.data.Book;
import com.taotao.reading.data.BookDownloader;
import com.taotao.reading.data.DownloadLogic;
import com.taotao.reading.data.DownloadedStore;
import com.taotao.reading.util.App;
import com.taotao.reading.util.Dimen;

/**
 * 「下载整本」统一入口（1.0.5）：书籍详情页与阅读器菜单共用。
 * 按当前状态分流：已全部下载 → 管理弹窗（可删除本地下载，删下载不删书架）；
 * 未下载/部分下载/有失败章 → 开始或续下（已下章节跳过、失败章自动重试），
 * 带进度弹窗、可取消；单章失败不整本作废，结束时给汇总报告。
 */
public final class DownloadUi {

    private DownloadUi() {}

    /**
     * @param colorsOrNull 阅读器自有主题时传 {surface, primary, secondary, accent}
     *                     覆盖弹窗配色；其余页面传 null 走全局 Design 色。
     * @param onChanged    下载完成/删除后回调（刷新页面上的下载状态展示），可 null。
     */
    public static void show(final Activity act, final Book book,
                            final Runnable onChanged, final int[] colorsOrNull) {
        if (act == null || book == null) return;
        if (book.type != 1) {
            Widgets.toast(act, "本地书籍已保存在设备上，无需下载");
            return;
        }
        final DownloadedStore store = new DownloadedStore(act);
        // v1.5.1：meta 是单行 DB 读，原实现在调用方线程（多为主线程点击）
        // 同步执行；挪 IO 线程查询，回主线程续走原有分支逻辑。
        // v2.2.0：同趟顺带判漫画（查源 parse 类型），下载文案的计数单位
        // 随类型走（漫画=话、文字=章），判定失败按文字处理不挡下载。
        App.io().execute(() -> {
            final DownloadedStore.Meta meta = store.meta(book.id);
            boolean comic = false;
            try {
                if (book.sourceUrl != null) {
                    com.taotao.reading.data.SourceDao.SourceRow row =
                            new com.taotao.reading.data.SourceDao(act).getByUrl(book.sourceUrl);
                    if (row != null && row.rawJson != null) {
                        comic = com.taotao.reading.source.BookSource.parse(row.rawJson).isComic();
                    }
                }
            } catch (Exception ignored) {
                comic = false;
            }
            final boolean fComic = comic;
            App.onMain(() -> showWithMeta(act, book, store, meta, onChanged, colorsOrNull, fComic));
        });
    }

    /** 已取到下载元数据后的原 show 主体（主线程执行）。 */
    private static void showWithMeta(final Activity act, final Book book,
                                     final DownloadedStore store,
                                     final DownloadedStore.Meta meta,
                                     final Runnable onChanged, final int[] colorsOrNull,
                                     final boolean comic) {
        final String unit = comic ? "话" : "章";
        if (act.isFinishing()) return;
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
        // 进度内容：横向进度条 + 状态文案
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
            // 阅读器自有主题：正文文案跟随阅读器次级色，与弹窗覆盖色一致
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
                .negative("取消下载", () -> BookDownloader.get().cancel());
        applyColors(b, colorsOrNull);
        final Dialog dialog = b.build();
        dialog.show();

        BookDownloader.get().start(act, book, new BookDownloader.Listener() {
            @Override
            public void onProgress(long bookId, int done, int total, int failedCount) {
                if (act.isFinishing() || !dialog.isShowing()) return;
                if (total > 0) {
                    bar.setProgress(DownloadLogic.percent(total, done));
                    status.setText("已下载 " + done + " / " + total + " " + unit
                            + (failedCount > 0 ? "（失败 " + failedCount + " " + unit + "）" : ""));
                }
            }

            @Override
            public void onFinished(long bookId, BookDownloader.Result r) {
                if (dialog.isShowing()) dialog.dismiss();
                if (onChanged != null) onChanged.run();
                if (act.isFinishing()) return;
                if (r.error != null) {
                    Widgets.toast(act, r.error);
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
                            .positive("知道了", null);
                    applyColors(ib, colorsOrNull);
                    ib.show();
                }
            }
        });
    }

    /**
     * v1.6.0 多源交叉校验汇总行；未启用/未解析出备用源时为空串（不显示）。
     * v1.9.0：胜出章里仍有重污染的，追加一句「仍有 Z 章疑似污染」；
     * Z=0 不加，不拿干净话术刷存在感。
     */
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
