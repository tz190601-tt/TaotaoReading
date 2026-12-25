package com.taotao.wanxiang.ui;

import android.view.View;

import com.taotao.wanxiang.util.App;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

final class OpenSourceNotices {
    private static final String[][] DOCUMENTS = {
            {"项目与第三方组件", "Components.txt"},
            {"Apache License 2.0", "Apache-2.0.txt"},
            {"版权与署名", "NOTICE.txt"},
            {"MIT 与 BSD 许可", "MIT-BSD.txt"},
            {"Rhino 与 MPL 2.0", "Rhino.txt"}
    };

    private OpenSourceNotices() {}

    static void show(View anchor) {
        String[] labels = new String[DOCUMENTS.length];
        for (int i = 0; i < labels.length; i++) labels[i] = DOCUMENTS[i][0];
        GlassDialog.menu(anchor.getContext(), "开源许可", labels,
                index -> load(anchor, DOCUMENTS[index]));
    }

    private static void load(View anchor, String[] document) {
        android.content.res.AssetManager assets = anchor.getResources().getAssets();
        App.io().execute(() -> {
            StringBuilder text = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    assets.open("licenses/" + document[1]), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) text.append(line).append('\n');
            } catch (IOException e) {
                App.onMain(() -> {
                    if (anchor.isShown()) Widgets.toast(anchor.getContext(), "无法读取许可文件");
                });
                return;
            }
            App.onMain(() -> {
                if (!anchor.isShown()) return;
                new GlassDialog.Builder(anchor.getContext()).title(document[0])
                        .message(text.toString()).negative("返回列表", () -> show(anchor))
                        .positive("关闭", null).show();
            });
        });
    }
}
