package com.taotao.reading.glass;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * v2.3.10 玻璃配方统一回归自测：阅读内菜单栏（文字/漫画顶底栏 + 朗读
 * 控制条）须与外部弹窗（GlassDialog/GlassPanelView）共用同一套弹窗
 * 配方——模糊 36dp、衬底 alpha 0x08、圆角 24dp，数值只许出现在
 * {@link GlassHelper} 的 DIALOG 组常量里（唯一出处）。
 *
 * <p>断言分两层：① 常量值本身（编译期常量，JVM 内联可读）；
 * ② 源码接线（读工程源文件断言关键引用在位、防回滚）：GlassPanelView
 * 的面板模糊引用共享常量、GlassBar.createReaderBar 引用圆角/配方
 * 开关、ensureBacking 在弹窗配方+模糊档走 dialogBackingColor、
 * 两阅读器的栏内文字都接了 applyGlassTextShadow 阴影兜底。</p>
 */
public final class GlassRecipeUnifyTest {

    private static int failures = 0;

    private GlassRecipeUnifyTest() {}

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
        // ① 配方常量值
        check("弹窗模糊半径 36dp", GlassHelper.DIALOG_BLUR_RADIUS_DP == 36f);
        check("弹窗圆角 24dp", GlassHelper.DIALOG_CORNER_RADIUS_DP == 24f);
        check("弹窗衬底 alpha 0x08", GlassHelper.DIALOG_MIN_BACKING_ALPHA == 0x08);
        check("全局 tint 拉满 0", GlassHelper.GLASS_TINT_ALPHA == 0);
        check("旧阅读栏高衬底常量保留(半透明档兜底)",
                GlassHelper.READER_BAR_MIN_BACKING_ALPHA == 0xA6);

        // ② 源码接线
        String base = "app/src/main/java/com/taotao/reading/";
        String panel = read(base + "glass/GlassPanelView.java");
        check("GlassPanelView 模糊引用共享常量",
                panel.contains("GlassHelper.DIALOG_BLUR_RADIUS_DP"));
        String bar = read(base + "glass/GlassBar.java");
        check("createReaderBar 开弹窗配方",
                bar.contains("dialogRecipe = true"));
        check("createReaderBar 圆角取弹窗常量",
                bar.contains("GlassHelper.DIALOG_CORNER_RADIUS_DP"));
        check("GlassBar BlurView 模糊取弹窗常量",
                bar.contains("facade.setBlurRadius(GlassHelper.DIALOG_BLUR_RADIUS_DP)"));
        check("GlassBar 液态模糊取弹窗常量",
                bar.contains("liquidView.setBlurRadiusPx(")
                        && bar.contains("GlassHelper.DIALOG_BLUR_RADIUS_DP"));
        check("ensureBacking 弹窗配方走 dialogBackingColor",
                bar.contains("GlassHelper.dialogBackingColor(darkMode)"));
        String reader = read(base + "reader/ReaderActivity.java");
        check("文字阅读器栏内文字阴影兜底",
                reader.contains("GlassHelper.applyGlassTextShadow"));
        String comic = read(base + "reader/ComicReaderActivity.java");
        check("漫画阅读器栏内文字阴影兜底",
                comic.contains("GlassHelper.applyGlassTextShadow"));

        if (failures > 0) {
            System.out.println("GlassRecipeUnifyTest: " + failures + " FAIL");
            System.exit(1);
        }
        System.out.println("GlassRecipeUnifyTest: all ok");
    }
}
