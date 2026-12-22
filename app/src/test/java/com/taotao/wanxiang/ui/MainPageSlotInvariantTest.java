package com.taotao.wanxiang.ui;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Pattern;

public class MainPageSlotInvariantTest {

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
        String main = read("src/main/java/com/taotao/wanxiang/MainActivity.java");
        check("main source readable", !main.isEmpty());

        Pattern slotBackground = Pattern.compile(
                "pageSlots\\s*\\[[^\\]]*\\]\\s*\\.setBackground");
        check("slots carry no background", !slotBackground.matcher(main).find());

        int fogAdd = main.indexOf("pageContainer.addView(fogView");
        int slotAdd = main.indexOf("pageContainer.addView(pageSlots[i]");
        check("fog underlay below slots", fogAdd >= 0 && slotAdd > fogAdd);

        check("fog applied to underlay only",
                main.contains("fogView.setBackground(")
                        && !main.contains("pageSlots[index].setBackground("));

        check("current slot shown", main.contains(
                "pageSlots[index].setVisibility(View.VISIBLE)"));
        check("old slot hidden after fade", main.contains(
                "oldSlot.setVisibility(View.GONE)"));
        check("slots start gone", main.contains(
                "pageSlots[i].setVisibility(android.view.View.GONE)"));
        check("resume restores alpha", main.contains("current.setAlpha(1f)"));

        check("five slots", main.contains("new PageView[PageKeys.ORDER.length]")
                && main.contains("new FrameLayout[PageKeys.ORDER.length]"));
        check("tab labels five", main.contains("tabBar.setTabs(PageKeys.TITLES"));
        check("fog seeds five", main.contains(
                "new String[]{\"万象\", \"书架\", \"影视\", \"音乐\", \"我的\"}"));

        System.out.println("MainPageSlotInvariantTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }
}
