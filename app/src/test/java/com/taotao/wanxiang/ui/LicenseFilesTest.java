package com.taotao.wanxiang.ui;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class LicenseFilesTest {
    private static String read(String path) throws Exception {
        Path file = Paths.get(path);
        if (!Files.exists(file)) file = Paths.get("..", path);
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8).replace("\r\n", "\n").trim();
    }

    private static void require(boolean ok, String file) {
        if (!ok) throw new AssertionError(file);
    }

    public static void main(String[] args) throws Exception {
        String assets = "app/src/main/assets/licenses/";
        String apache = read("LICENSE");
        require(apache.contains("END OF TERMS AND CONDITIONS")
                && apache.equals(read(assets + "Apache-2.0.txt")), "Apache-2.0");
        String notice = read("NOTICE");
        require(notice.equals(read(assets + "NOTICE.txt"))
                && notice.contains(read("docs/third-party/android-pagecurl/NOTICE")), "NOTICE");
        String components = read(assets + "Components.txt");
        require(components.contains("Rhino1_7_15_1_Release") && components.contains("BlurView"), "Components");
        String rhino = read(assets + "Rhino.txt");
        require(rhino.contains("Mozilla Public License Version 2.0")
                && rhino.contains("NOTICE-tools.txt"), "Rhino");
        String permissive = read(assets + "MIT-BSD.txt");
        for (String name : new String[]{"Jonathan Hedley", "QOS.ch", "ANTLR Project", "Checker Framework"}) {
            require(permissive.contains(name), name);
        }
    }
}
