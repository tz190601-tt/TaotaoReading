package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * SourceChanger 纯 JVM 自测：score / rank / mapChapter。
 * 运行：javac -d /tmp/tc SearchBook.java SourceChanger.java SourceChangerTest.java
 *       java -cp /tmp/tc com.taotao.reading.source.SourceChangerTest
 */
public class SourceChangerTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        // ---------- score ----------
        SearchBook same = book("斗破苍穹", "天蚕土豆", "srcA");
        checkEqD("同名同作者=100", 100, SourceChanger.score(same, "斗破苍穹", "天蚕土豆"));
        checkEqD("书名带《》与空白仍相等", 100,
                SourceChanger.score(book("《斗 破 苍 穹》", "天蚕土豆", "s"), "斗破苍穹", "天蚕土豆"));
        checkEqD("同名作者空=70", 70, SourceChanger.score(same, "斗破苍穹", ""));
        checkEqD("书名包含+作者相等=80", 80,
                SourceChanger.score(book("斗破苍穹之无上之境", "天蚕土豆", "s"), "斗破苍穹", "天蚕土豆"));
        checkEqD("书名包含+作者包含=68", 68,
                SourceChanger.score(book("斗破苍穹外传", "天蚕土豆 著", "s"), "斗破苍穹", "天蚕土豆"));
        double diff = SourceChanger.score(book("西游记", "吴承恩", "s"), "斗破苍穹", "天蚕土豆");
        check("异名异作者低分(<50, 实际 " + diff + ")", diff < 50);
        double overlapOnly = SourceChanger.score(book("斗破苍穹传", "", "s"), "斗破乾坤", "");
        check("字符重合给 0-40 分(实际 " + overlapOnly + ")", overlapOnly > 0 && overlapOnly < 40);
        checkEqD("候选为 null 得 0", 0, SourceChanger.score(null, "斗破苍穹", "天蚕土豆"));

        // ---------- rank ----------
        List<SearchBook> cands = new ArrayList<SearchBook>();
        cands.add(book("斗破苍穹", "天蚕土豆", "self"));          // 自身源，应排除
        cands.add(book("斗破苍穹", "天蚕土豆", "srcB"));          // 100
        cands.add(book("斗破苍穹之无上之境", "天蚕土豆", "srcC")); // 80
        cands.add(book("西游记", "吴承恩", "srcD"));               // 低分，应过滤
        cands.add(book("斗破苍穹", "佚名", "srcE"));               // 70
        List<SourceChanger.Scored> ranked =
                SourceChanger.rank(cands, "斗破苍穹", "天蚕土豆", "self");
        check("rank 排除自身源+阈值过滤后剩 3", ranked.size() == 3);
        check("rank 降序第一为 100 分 srcB",
                ranked.size() == 3 && "srcB".equals(ranked.get(0).book.sourceUrl) && ranked.get(0).score == 100);
        check("rank 降序第二为 80 分 srcC",
                ranked.size() == 3 && "srcC".equals(ranked.get(1).book.sourceUrl) && ranked.get(1).score == 80);
        check("rank 降序第三为 70 分 srcE",
                ranked.size() == 3 && "srcE".equals(ranked.get(2).book.sourceUrl) && ranked.get(2).score == 70);
        check("rank 空输入返回空", SourceChanger.rank(null, "x", "y", "z").isEmpty());
        check("rank exclude 为 null 不排除",
                SourceChanger.rank(cands, "斗破苍穹", "天蚕土豆", null).size() == 4);

        // ---------- mapChapter ----------
        List<String> oldT = Arrays.asList("第一章 开始", "第二章 继续", "第三章 转折", "第四章 高潮", "第五章 结局");
        List<String> newT = Arrays.asList("序章", "第一章 开始", "第二章 继续", "第三章 转折", "第四章 高潮", "第五章 结局");
        SourceChanger.MapResult r1 = SourceChanger.mapChapter(oldT, 2, newT);
        check("精确命中下标(期望3, 实际" + r1.index + ")", r1.index == 3 && r1.exact);
        SourceChanger.MapResult r1b = SourceChanger.mapChapter(oldT, 0,
                Arrays.asList("第一章开始", "第二章继续"));
        check("精确命中忽略空白差异", r1b.index == 0 && r1b.exact);

        // v1.5.1 归一化补全：半角/全角括号与连字符差异不挡精确命中
        SourceChanger.MapResult r1c = SourceChanger.mapChapter(
                Arrays.asList("第10章（上）", "第11章（下）"), 1,
                Arrays.asList("第9章", "第10章(上)", "第11章-下"));
        check("括号/连字符差异仍精确命中(期望2, 实际" + r1c.index + ")",
                r1c.index == 2 && r1c.exact);
        SourceChanger.MapResult r1d = SourceChanger.mapChapter(
                Arrays.asList("第3章 — 决战"), 0,
                Arrays.asList("第3章-决战", "第4章"));
        check("破折号差异仍精确命中(期望0, 实际" + r1d.index + ")",
                r1d.index == 0 && r1d.exact);

        // 邻近命中：当前章改名，但前一章标题可命中 -> 按偏移推算
        List<String> newT2 = Arrays.asList("第一章 开始", "第二章 继续", "第三章 改名了", "第四章 高潮", "第五章 结局");
        SourceChanger.MapResult r2 = SourceChanger.mapChapter(oldT, 2, newT2);
        check("邻近命中推算下标(期望2, 实际" + r2.index + ")", r2.index == 2 && !r2.exact);
        // 邻近命中（后邻）：当前与前章都改名，后一章可命中
        List<String> newT3 = Arrays.asList("第一章 开始", "第二章 变了", "第三章 也变了", "第四章 高潮", "第五章 结局");
        SourceChanger.MapResult r2b = SourceChanger.mapChapter(oldT, 2, newT3);
        check("后邻命中推算下标(期望2, 实际" + r2b.index + ")", r2b.index == 2 && !r2b.exact);

        // 比例回退：标题全不相同，old 11 章 idx5 -> new 21 章期望 round(5/10*20)=10
        List<String> oldP = new ArrayList<String>();
        for (int i = 0; i < 11; i++) oldP.add("旧第" + i + "章");
        List<String> newP = new ArrayList<String>();
        for (int i = 0; i < 21; i++) newP.add("新第" + i + "章");
        SourceChanger.MapResult r3 = SourceChanger.mapChapter(oldP, 5, newP);
        check("比例回退下标(期望10, 实际" + r3.index + ")", r3.index == 10 && !r3.exact);
        SourceChanger.MapResult r3b = SourceChanger.mapChapter(oldP, 10, newP);
        check("比例回退末章钳制(期望20, 实际" + r3b.index + ")", r3b.index == 20 && !r3b.exact);

        // 空目录
        SourceChanger.MapResult r4 = SourceChanger.mapChapter(oldT, 2, new ArrayList<String>());
        check("空新目录返回 -1", r4.index == -1 && !r4.exact);
        SourceChanger.MapResult r5 = SourceChanger.mapChapter(oldT, 2, null);
        check("null 新目录返回 -1", r5.index == -1);

        System.out.println("==================================");
        System.out.println("PASS: " + passed + "  FAIL: " + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static SearchBook book(String name, String author, String sourceUrl) {
        SearchBook b = new SearchBook();
        b.name = name;
        b.author = author;
        b.sourceUrl = sourceUrl;
        return b;
    }

    private static void check(String label, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label);
        }
    }

    private static void checkEqD(String label, double expected, double actual) {
        boolean ok = Math.abs(expected - actual) < 0.001;
        if (ok) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label + " 期望=<" + expected + "> 实际=<" + actual + ">");
        }
    }
}
