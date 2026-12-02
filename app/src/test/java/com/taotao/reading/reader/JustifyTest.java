package com.taotao.reading.reader;

/**
 * Justify（两端对齐字距，em 语义）的 JVM 自测（v1.0.9 新增，问题 A）。
 *
 * <p>复现基线 = tao v1.0.8 真机截图：字号 41px、满行 18 字自然宽 738、
 * 版心可用 764；段首行 8 字被撑满并溢出。平台实测语义（API 31）：
 * setLetterSpacing(e) 后每字（含末字）前进量 += e * textSize。</p>
 * 全部断言通过以 0 退出；任一失败以 1 退出。
 */
public final class JustifyTest {

    private static int failures = 0;

    private JustifyTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) {
        float ts = 41f; // 截图字号 px

        // 1) 满行小 slack：em 为正、计划总宽恰 = 可用宽、不溢出
        float em = Justify.letterSpacingEm(738f, 764f, 18, ts);
        check("满行产生正字距", em > 0f);
        check("满行字距量级合理（<0.1em）", em < 0.1f);
        float drawn = Justify.drawnWidthPx(738f, 18, em, ts);
        check("满行计划总宽 <= 可用宽", drawn <= 764f + 0.01f);
        check("满行计划总宽撑满（差 <1px）", drawn > 764f - 1f);

        // 2) 截图故障行：8 字、自然宽 328、可用 682（缩进后）——
        //    撑满需单 gap 44px > 上限，必须放弃对齐（返回 0），左对齐自然排
        check("截图式短行放弃对齐（不稀疏、不溢出）",
                Justify.letterSpacingEm(328f, 682f, 8, ts) == 0f);

        // 3) 无 slack / 负 slack / 单字 / 退化参数：一律 0
        check("零 slack 不对齐", Justify.letterSpacingEm(764f, 764f, 18, ts) == 0f);
        check("负 slack 不对齐", Justify.letterSpacingEm(800f, 764f, 18, ts) == 0f);
        check("单字行不对齐", Justify.letterSpacingEm(41f, 764f, 1, ts) == 0f);
        check("零字号不对齐", Justify.letterSpacingEm(100f, 764f, 10, 0f) == 0f);
        check("NaN 宽不对齐", Justify.letterSpacingEm(Float.NaN, 764f, 10, ts) == 0f);

        // 4) 上限边界：per 字恰 = 上限时对齐、恰超上限时放弃
        //    n=10, ts=41：上限 per = 0.30*41 = 12.3px -> slack 上限 123px
        check("恰在上限内对齐",
                Justify.letterSpacingEm(500f, 500f + 122f, 10, ts) > 0f);
        check("恰超上限放弃对齐",
                Justify.letterSpacingEm(500f, 500f + 124f, 10, ts) == 0f);

        // 5) 不变量扫描：任意 (自然宽, 可用宽, 字数) 组合，
        //    要么不对齐（em=0），要么计划总宽 <= 可用宽 且 单 gap <= 上限
        boolean inv = true;
        for (int n = 2; n <= 40 && inv; n++) {
            for (float slack = 0f; slack <= 900f; slack += 7.3f) {
                float natural = n * ts;
                float avail = natural + slack;
                float e = Justify.letterSpacingEm(natural, avail, n, ts);
                if (e < 0f || e > Justify.MAX_SPACING_EM + 1e-6f) { inv = false; break; }
                float total = Justify.drawnWidthPx(natural, n, e, ts);
                if (total > avail + 0.01f) { inv = false; break; }
            }
        }
        check("全组合不变量：总宽不溢出且字距不超上限", inv);

        // 6) em 语义回归：v1.0.8 的 px 直传数值（如 3.3）在新口径下不可能出现——
        //    正常满行 em 应远小于 1（旧故障 em 等效 3.3，放大 41 倍）
        float typical = Justify.letterSpacingEm(700f, 764f, 18, ts);
        check("典型满行 em << 1（与旧 px 直传量级区隔）", typical > 0f && typical < 0.2f);

        String emoji = "😀字";
        check("代理对按一个可绘制字符计数", Justify.glyphCount(emoji, 0, emoji.length()) == 2);
        check("非法范围 glyphCount 安全返回 0",
                Justify.glyphCount(emoji, 2, 1) == 0);

        if (failures > 0) {
            System.out.println("JustifyTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("JustifyTest PASS");
    }
}
