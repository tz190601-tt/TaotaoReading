package com.taotao.wanxiang;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

public final class SelfTestRunner {

    private SelfTestRunner() {
    }

    public static void main(String[] args) throws Exception {
        String dir = System.getProperty("selftest.classes");
        if (dir == null || dir.trim().isEmpty()) {
            throw new IllegalStateException("缺少 selftest.classes");
        }
        Path root = Paths.get(dir).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            throw new IllegalStateException("自测 class 目录不存在: " + root);
        }
        List<String> names = new ArrayList<String>();
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(Files::isRegularFile).forEach(p -> {
                String rel = root.relativize(p).toString().replace('\\', '/');
                if (!rel.startsWith("com/taotao/wanxiang/")
                        || !rel.endsWith("Test.class")
                        || rel.contains("$")) {
                    return;
                }
                names.add(rel.substring(0, rel.length() - ".class".length())
                        .replace('/', '.'));
            });
        }
        Collections.sort(names);
        if (names.isEmpty()) {
            throw new IllegalStateException("未发现任何 *Test 类，拒绝 0 tests 绿灯");
        }
        List<String> failed = new ArrayList<String>();
        List<String> skipped = new ArrayList<>();
        int offlineScenarios = 0;
        int skippedScenarios = 0;
        long started = System.currentTimeMillis();
        String osName = System.getProperty("os.name", "").toLowerCase();
        String javaBinary = Paths.get(System.getProperty("java.home"), "bin",
                osName.contains("win") ? "java.exe" : "java").toString();
        for (String name : names) {
            System.out.println("RUN " + name);
            long one = System.currentTimeMillis();
            try {
                List<String> cmd = new ArrayList<String>();
                cmd.add(javaBinary);
                cmd.add("-Dfile.encoding=UTF-8");
                cmd.add("-Dtestdata.dir=" + System.getProperty("testdata.dir", "testdata"));
                cmd.add("-cp");
                cmd.add(System.getProperty("java.class.path"));
                cmd.add(name);
                File workDir = new File(System.getProperty("selftest.workdir", "."));
                Process p = new ProcessBuilder(cmd).directory(workDir).inheritIO()
                        .redirectOutput(ProcessBuilder.Redirect.PIPE).start();
                int skippedHere = 0;
                try (BufferedReader output = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = output.readLine()) != null) {
                        System.out.println(line);
                        if (line.startsWith("[OFFLINE] ")) offlineScenarios++;
                        if (line.startsWith("[SKIP] ") || line.startsWith("SKIP - ")) {
                            skippedHere++;
                        }
                    }
                }
                if (skippedHere > 0) {
                    skippedScenarios += skippedHere;
                    skipped.add(name + " (" + skippedHere + ")");
                }
                int rc = p.waitFor();
                if (rc != 0) {
                    failed.add(name);
                    System.out.println("  FAIL exit=" + rc);
                } else {
                    System.out.println("  PASS " + (System.currentTimeMillis() - one) + "ms");
                }
            } catch (Throwable t) {
                failed.add(name);
                System.out.println("  FAIL " + t.getClass().getSimpleName() + ": " + t.getMessage());
                t.printStackTrace(System.out);
            }
        }
        long elapsed = System.currentTimeMillis() - started;
        System.out.println("JVM offline sample substitutions: " + offlineScenarios);
        System.out.println("JVM skipped scenarios: " + skippedScenarios + " " + skipped);
        System.out.println("JVM self-tests: " + (names.size() - failed.size()) + "/" + names.size()
                + " passed in " + elapsed + "ms");
        if (!failed.isEmpty()) {
            System.out.println("FAILED: " + failed);
            System.exit(1);
        }
    }
}
