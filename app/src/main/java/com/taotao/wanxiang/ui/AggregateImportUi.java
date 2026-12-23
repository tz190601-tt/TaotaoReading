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
        App.io().execute(() -> {
            AggregateImporter.Preview preview = AggregateImporter.preview(text);
            App.onMain(() -> {
                if (!preview.sections.hasAny()) {
                    GlassDialog.info(ctx, "导入失败",
                            preview.errors.isEmpty() ? "聚合源里没有可导入的源"
                                    : String.join("\n", preview.errors));
                    return;
                }
                new GlassDialog.Builder(ctx)
                        .title("导入聚合源")
                        .message(preview.message())
                        .positive("导入", () -> App.io().execute(() -> {
                            AggregateImporter.Report report =
                                    AggregateImporter.importAll(ctx, text);
                            App.onMain(() -> {
                                GlassDialog.info(ctx, "导入完成", report.summary());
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
