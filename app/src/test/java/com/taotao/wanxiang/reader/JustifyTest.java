package com.taotao.wanxiang.reader;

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
        float ts = 41f;

        float em = Justify.letterSpacingEm(738f, 764f, 18, ts);
        check("满行产生正字距", em > 0f);
        check("满行字距量级合理（<0.1em）", em < 0.1f);
        float drawn = Justify.drawnWidthPx(738f, 18, em, ts);
        check("满行计划总宽 <= 可用宽", drawn <= 764f + 0.01f);
        check("满行计划总宽撑满（差 <1px）", drawn > 764f - 1f);

        check("截图式短行放弃对齐（不稀疏、不溢出）",
                Justify.letterSpacingEm(328f, 682f, 8, ts) == 0f);

        check("零 slack 不对齐", Justify.letterSpacingEm(764f, 764f, 18, ts) == 0f);
        check("负 slack 不对齐", Justify.letterSpacingEm(800f, 764f, 18, ts) == 0f);
        check("单字行不对齐", Justify.letterSpacingEm(41f, 764f, 1, ts) == 0f);
        check("零字号不对齐", Justify.letterSpacingEm(100f, 764f, 10, 0f) == 0f);
        check("NaN 宽不对齐", Justify.letterSpacingEm(Float.NaN, 764f, 10, ts) == 0f);

        check("恰在上限内对齐",
                Justify.letterSpacingEm(500f, 500f + 122f, 10, ts) > 0f);
        check("恰超上限放弃对齐",
                Justify.letterSpacingEm(500f, 500f + 124f, 10, ts) == 0f);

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
