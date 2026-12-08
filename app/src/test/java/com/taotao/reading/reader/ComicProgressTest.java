package com.taotao.reading.reader;

/**
 * ComicProgress 单测（v2.1.0）：进度编码串 p{page}@{ratio} 的编码、
 * 解码往返与坏数据容错、钳制口径。
 */
public final class ComicProgressTest {

    private static int failures = 0;

    private ComicProgressTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) {
        // 1. 编码格式
        check("编码格式", ComicProgress.encode(3, 0.5f).equals("p3@0.500"));
        check("编码零", ComicProgress.encode(0, 0f).equals("p0@0.000"));

        // 2. 往返
        ComicProgress.Pos p = ComicProgress.decode(ComicProgress.encode(12, 0.25f));
        check("往返页号", p.page == 12);
        check("往返比例", Math.abs(p.ratio - 0.25f) < 0.001f);

        // 3. 钳制：负页号、比例越界、NaN
        check("负页号钳制", ComicProgress.encode(-2, 0.5f).startsWith("p0@"));
        check("比例上限钳制", ComicProgress.encode(1, 1.7f).equals("p1@1.000"));
        check("比例下限钳制", ComicProgress.encode(1, -0.2f).equals("p1@0.000"));
        check("NaN 钳制", ComicProgress.encode(1, Float.NaN).equals("p1@0.000"));

        // 4. 坏数据容错：一律 (0,0)，不抛
        String[] bad = {null, "", "abc", "p@", "p@0.5", "3@0.5", "p3", "p3@",
                "p-1@0.5x", "p999999999999@0.5"};
        boolean tolerant = true;
        for (String s : bad) {
            try {
                ComicProgress.Pos pos = ComicProgress.decode(s);
                if (pos == null || pos.page < 0 || pos.ratio < 0f || pos.ratio > 1f) {
                    tolerant = false;
                }
            } catch (Exception e) {
                tolerant = false;
            }
        }
        check("坏数据容错", tolerant);
        check("null 解码原点", ComicProgress.decode(null).page == 0
                && ComicProgress.decode(null).ratio == 0f);

        // 5. 解码侧钳制
        ComicProgress.Pos over = ComicProgress.decode("p2@1.9");
        check("解码比例钳制", over.page == 2 && over.ratio == 1f);

        if (failures > 0) {
            System.out.println("ComicProgressTest FAILED: " + failures);
            System.exit(1);
        }
        System.out.println("ComicProgressTest ALL PASS");
    }
}
