package com.taotao.wanxiang.source;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ChapterAlignTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {

        int[] a1 = ChapterAlign.align(
                titles("第一章 开始", "第二章 继续", "第三章 结尾"),
                titles("第二章 继续", "第一章 开始", "第三章 结尾"));
        check("精确匹配乱序", a1.length == 3 && a1[0] == 1 && a1[1] == 0 && a1[2] == 2);

        int[] a2 = ChapterAlign.align(
                titles("第10章（上）", "第10章（下）"),
                titles("第10章-上", "第10章(下)"));
        check("括号连字符差异仍对齐", a2[0] == 0 && a2[1] == 1);

        int[] a3 = ChapterAlign.align(
                titles("第一章", "外传 幕间", "第二章"),
                titles("第一章", "第二章"));
        check("章数不等缺章为 -1", a3[0] == 0 && a3[1] == -1 && a3[2] == 1);

        int[] a4 = ChapterAlign.align(
                titles("其一", "其二", "其三"),
                titles("One", "Two", "Three"));
        check("章数相等序位兜底", a4[0] == 0 && a4[1] == 1 && a4[2] == 2);

        int[] a5 = ChapterAlign.align(titles("第一章"), new ArrayList<String>());
        check("空备用目录全 -1", a5.length == 1 && a5[0] == -1);
        check("空主目录空数组",
                ChapterAlign.align(new ArrayList<String>(), titles("第一章")).length == 0);
        check("null 输入不崩",
                ChapterAlign.align(null, null).length == 0);

        int[] a6 = ChapterAlign.align(
                titles("楔子", "楔子"),
                titles("楔子", "楔子", "第一章"));
        check("重复标题不重复分配", a6[0] == 0 && a6[1] == 1);

        int[] a7 = ChapterAlign.align(
                titles("第一章", "", "第三章"),
                titles("第一章", "随便什么", "第三章"));
        check("空标题不走序位兜底", a7[0] == 0 && a7[1] == -1 && a7[2] == 2);

        System.out.println("ChapterAlignTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static List<String> titles(String... ts) {
        return new ArrayList<String>(Arrays.asList(ts));
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL: " + name);
        }
    }
}
