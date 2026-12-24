package com.taotao.wanxiang.ui;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class UiPolishV2344Test {

    private static int failures = 0;

    private UiPolishV2344Test() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static String read(String rel) {
        try {
            File f = new File(rel);
            if (!f.isFile()) return "";
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    public static void main(String[] args) {
        String home = read("app/src/main/java/com/taotao/wanxiang/ui/HomePage.java");
        String music = read("app/src/main/java/com/taotao/wanxiang/music/MusicPage.java");
        String mine = read("app/src/main/java/com/taotao/wanxiang/ui/MinePage.java");
        String widgets = read("app/src/main/java/com/taotao/wanxiang/ui/Widgets.java");
        check("首页书行真封面", home.contains("new CoverView(getContext())")
                && home.contains("cover.setBook(book)"));
        check("首页影视行海报", home.contains("new VideoPosterView(getContext())")
                && home.contains("poster.setPoster(item.coverUrl, item.title)"));
        check("首页分组卡片与快捷入口", home.contains("groupedRows(")
                && home.contains("quickEntries()"));
        check("首页无通用图标占位行", !home.contains("Icons.TAB_SHELF,\n                    Design.textSecondary, 28"));
        check("音乐喜欢入口拼图或图标底座",
                music.contains("mosaic.setTracks(likedTracks)")
                        && music.contains("Icons.HEART,"));
        check("音乐曲目分组卡片", music.contains("LinearLayout card = Widgets.groupCard(getContext());"));
        check("我的页行图标底座", mine.contains("Widgets.iconTile(ctx, iconType")
                && mine.contains("cardRow(ctx, Icons.IMPORT_FILE, \"聚合源导入\", 0xFF3B82C4)"));
        check("分组卡片半透明", widgets.contains("cardBg(ctx, translucentSurface())"));
        check("搜索框统一组件", widgets.contains("public static android.widget.EditText searchInput")
                && home.contains("Widgets.searchInput(ctx")
                && music.contains("Widgets.searchInput(ctx"));
        check("空状态圆形徽章", widgets.contains("badgeBg.setShape(GradientDrawable.OVAL)"));
        if (failures > 0) {
            System.out.println("UiPolishV2344Test failed=" + failures);
            System.exit(1);
        }
        System.out.println("UiPolishV2344Test failed=0");
    }
}
