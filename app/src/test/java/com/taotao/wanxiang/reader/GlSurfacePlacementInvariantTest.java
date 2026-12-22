package com.taotao.wanxiang.reader;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class GlSurfacePlacementInvariantTest {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static String read(String rel) {
        String[] prefixes = {"", "app/", "../", "../../"};
        for (String prefix : prefixes) {
            File f = new File(prefix + rel);
            if (f.isFile()) {
                try {
                    return new String(Files.readAllBytes(f.toPath()),
                            StandardCharsets.UTF_8);
                } catch (Exception ignored) {
                }
            }
        }
        return "";
    }

    public static void main(String[] args) {
        String reader = read(
                "src/main/java/com/taotao/wanxiang/reader/ReaderActivity.java");
        check("reader source readable", !reader.isEmpty());

        check("canvas page inside blur target",
                reader.contains("blurTarget.addView(readerView"));
        check("gl surface outside blur target",
                !reader.contains("blurTarget.addView(glView")
                        && !reader.contains("blurTarget.removeView(old)"));
        check("gl surface added to root",
                reader.contains("root.addView(glView"));

        int blurAdd = reader.indexOf("root.addView(blurTarget");
        int glAdd = reader.indexOf("root.addView(glView");
        int topAdd = reader.indexOf("root.addView(topBar");
        check("z order blur then gl then bars",
                blurAdd >= 0 && glAdd > blurAdd && topAdd > glAdd);

        check("no gl view recreation on resize",
                !reader.contains("recreateGlView"));
        check("size change resyncs and renders",
                reader.contains("glSync.reset()")
                        && reader.contains("view.requestRender()"));

        String manifest = read("app/src/main/AndroidManifest.xml");
        int readerAt = manifest.indexOf(".reader.ReaderActivity");
        String readerEntry = readerAt >= 0
                ? manifest.substring(readerAt,
                        Math.min(manifest.length(), readerAt + 220))
                : "";
        check("reader recreates on rotation",
                readerEntry.contains("keyboardHidden")
                        && !readerEntry.contains("orientation")
                        && !readerEntry.contains("screenSize"));

        System.out.println("GlSurfacePlacementInvariantTest: " + passed
                + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
}
