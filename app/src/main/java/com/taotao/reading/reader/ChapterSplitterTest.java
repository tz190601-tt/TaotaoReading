package com.taotao.reading.reader;

import java.util.List;

/** JVM 自测：javac ChapterSplitter.java ChapterSplitterTest.java && java com.taotao.reading.reader.ChapterSplitterTest */
public class ChapterSplitterTest {
    static int fail = 0;
    static void check(boolean c, String msg) {
        System.out.println((c ? "  ok: " : "  FAIL: ") + msg);
        if (!c) fail++;
    }
    static void checkMono(List<ChapterSplitter.Part> ps, int len) {
        check(!ps.isEmpty() && ps.get(0).start == 0, "首 Part 从 0 开始");
        boolean mono = true;
        for (int i = 0; i < ps.size(); i++) {
            if (ps.get(i).start > ps.get(i).end) mono = false;
            if (i > 0 && ps.get(i).start != ps.get(i - 1).end) mono = false;
        }
        check(mono, "偏移单调且首尾相接");
        check(ps.get(ps.size() - 1).end == len, "末 Part end==全文长度");
    }
    public static void main(String[] args) {
        // 样例1：标准章节
        StringBuilder sb = new StringBuilder();
        sb.append("第一章 开始\n");
        for (int i = 0; i < 20; i++) sb.append("这是正文内容行。\n");
        sb.append("第二章 继续\n");
        for (int i = 0; i < 20; i++) sb.append("更多正文。\n");
        sb.append("第3章 英文章外\n");
        for (int i = 0; i < 5; i++) sb.append("正文。\n");
        sb.append("Chapter 4 English\n");
        sb.append("tail text\n");
        String t1 = sb.toString();
        List<ChapterSplitter.Part> p1 = ChapterSplitter.split(t1);
        System.out.println("样例1 章节数=" + p1.size());
        check(p1.size() == 4, "样例1 应为 4 章，实际 " + p1.size());
        if (p1.size() >= 1) check(p1.get(0).title.startsWith("第一章"), "样例1 第一章标题");
        checkMono(p1, t1.length());

        // 样例2：长前言单独成「前言」
        StringBuilder sb2 = new StringBuilder();
        for (int i = 0; i < 30; i++) sb2.append("这是一段很长的前置介绍文字，用来超过两百字阈值。\n");
        sb2.append("第一章 甲\n正文\n第二章 乙\n正文\n第三章 丙\n正文\n");
        String t2 = sb2.toString();
        List<ChapterSplitter.Part> p2 = ChapterSplitter.split(t2);
        System.out.println("样例2 章节数=" + p2.size());
        check(p2.size() == 4 && "前言".equals(p2.get(0).title), "样例2 应含前言共 4 部分，实际 " + p2.size());
        checkMono(p2, t2.length());

        // 样例3：无章节长文按 8000 字切分
        StringBuilder sb3 = new StringBuilder();
        for (int i = 0; i < 2000; i++) sb3.append("这是一段没有章节标题的长文本内容。\n");
        String t3 = sb3.toString();
        List<ChapterSplitter.Part> p3 = ChapterSplitter.split(t3);
        System.out.println("样例3 节数=" + p3.size() + " 全长=" + t3.length());
        check(p3.size() >= 3, "样例3 应切 >=3 节");
        if (!p3.isEmpty()) check("第1节".equals(p3.get(0).title), "样例3 首节标题第1节");
        checkMono(p3, t3.length());

        // 样例4：特殊独占行
        String t4 = "序章\n正文正文\n第一章 A\n正文\n第二章 B\n正文\n尾声\n结束\n";
        List<ChapterSplitter.Part> p4 = ChapterSplitter.split(t4);
        System.out.println("样例4 章节数=" + p4.size());
        check(p4.size() == 4, "样例4 应为 4 章，实际 " + p4.size());
        checkMono(p4, t4.length());

        // 样例5：空/短文本不崩溃
        check(ChapterSplitter.split("").isEmpty(), "空文本返回空列表");
        check(ChapterSplitter.split(null).isEmpty(), "null 返回空列表");
        List<ChapterSplitter.Part> p5 = ChapterSplitter.split("只有一小段。");
        check(p5.size() == 1 && p5.get(0).end == 6, "短文本 1 节");

        System.out.println(fail == 0 ? "PASS" : "FAIL (" + fail + ")");
        if (fail > 0) System.exit(1);
    }
}
