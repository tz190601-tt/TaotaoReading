package com.taotao.wanxiang.ui;

import android.content.Context;

import com.taotao.wanxiang.data.AggregateImporter;
import com.taotao.wanxiang.util.App;

public final class AggregateImportUi {

    private AggregateImportUi() {
    }

    public static boolean tryHandle(Context ctx, String text, Runnable onDone) {
        if (!AggregateImporter.isAggregate(text)) {
            return false;
        }
        Runnable busy = () -> App.onMain(() -> Widgets.toast(ctx, "任务繁忙，请稍后重试"));
        App.interactive(busy).execute(() -> {
            AggregateImporter.Preview preview = AggregateImporter.preview(text);
            App.onMain(() -> {
                if (!preview.hasValid()) {
                    GlassDialog.info(ctx, "导入失败",
                            preview.errors.isEmpty() ? "聚合源里没有可导入的源"
                                    : String.join("\n", preview.errors));
                    return;
                }
                new GlassDialog.Builder(ctx)
                        .title("导入聚合源")
                        .message(preview.message())
                        .positive("导入", () -> App.interactive(busy).execute(() -> {
                            AggregateImporter.Report report =
                                    AggregateImporter.importAll(ctx, text);
                            App.onMain(() -> {
                                String title = report.allFailed() ? "导入失败"
                                        : report.failedSections > 0
                                                ? "部分导入完成" : "导入完成";
                                GlassDialog.info(ctx, title, report.summary());
                                if (onDone != null) onDone.run();
                            });
                        }))
                        .negative("取消", null)
                        .show();
            });
        });
        return true;
    }
}
