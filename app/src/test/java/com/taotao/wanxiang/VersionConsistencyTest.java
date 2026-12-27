package com.taotao.wanxiang;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class VersionConsistencyTest {
    private static String read(String path) throws Exception {
        File root = new File("").getAbsoluteFile();
        while (root != null && !new File(root, "app/build.gradle").isFile()) {
            root = root.getParentFile();
        }
        if (root == null) throw new AssertionError("app/build.gradle missing");
        return new String(Files.readAllBytes(new File(root, path).toPath()), StandardCharsets.UTF_8);
    }

    private static String value(String text, String regex) {
        Matcher m = Pattern.compile(regex, Pattern.MULTILINE).matcher(text);
        if (!m.find()) throw new AssertionError("Missing " + regex);
        String result = m.group(1);
        if (m.find()) throw new AssertionError("Duplicate " + regex);
        return result;
    }

    private static void require(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
    }

    public static void main(String[] args) throws Exception {
        String gradle = read("app/build.gradle");
        String manifest = read("app/src/main/AndroidManifest.xml");
        String readme = read("README.md");
        String changes = read("CHANGELOG.md");
        String name = value(gradle, "^\\s*versionName\\s*=\\s*\"([0-9]+\\.[0-9]+\\.[0-9]+)\"");
        String code = value(gradle, "^\\s*versionCode\\s*=\\s*([1-9][0-9]*)\\s*$");
        require(name.equals(value(manifest, "android:versionName=\"([^\"]+)\"")), "manifest versionName");
        require(code.equals(value(manifest, "android:versionCode=\"([0-9]+)\"")), "manifest versionCode");
        require(readme.contains("当前版本：`" + name + "`（versionCode " + code + "）"), "README version");
        Matcher entries = Pattern.compile("(?m)^## v([0-9.]+)（versionCode ([0-9]+)）").matcher(changes);
        Matcher recent = Pattern.compile("(?m)^- v([0-9.]+)\\b").matcher(readme);
        for (int i = 0; i < 3; i++) {
            require(entries.find() && recent.find(), "Missing release " + (i + 1));
            if (i == 0) require(name.equals(entries.group(1)) && code.equals(entries.group(2)), "CHANGELOG version");
            require(entries.group(1).equals(recent.group(1)), "README release " + (i + 1));
        }
        require(!recent.find(), "README must contain exactly three releases");
        System.out.println("ok - version and recent releases " + name + " (" + code + ")");
    }
}
