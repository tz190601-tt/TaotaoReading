package com.taotao.reading.glass;

/**
 * TabIconBounce 缩放曲线的 JVM 自测（v1.0.8 新增）：
 * 起止为 1、峰值 1.25、有回弹过冲、全程有限且连续。
 * 全部断言通过以 0 退出；任一失败以 1 退出。
 */
public final class TabIconBounceTest {

    private static int failures = 0;

    private TabIconBounceTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) {
        check("起点 scale=1", TabIconBounce.scaleAt(0f) == 1f);
        check("终点 scale=1", TabIconBounce.scaleAt(1f) == 1f);
        check("越界钳回 1", TabIconBounce.scaleAt(-0.5f) == 1f && TabIconBounce.scaleAt(1.5f) == 1f);
        check("峰值在 t=0.35 达 1.25", Math.abs(TabIconBounce.scaleAt(0.35f) - 1.25f) < 1e-4f);
        check("上冲段单调增",
                TabIconBounce.scaleAt(0.1f) < TabIconBounce.scaleAt(0.2f)
                        && TabIconBounce.scaleAt(0.2f) < TabIconBounce.scaleAt(0.34f));
        check("回落段有过冲（<1）", TabIconBounce.scaleAt(0.7f) < 1f);
        check("收尾段回到 1 附近", TabIconBounce.scaleAt(0.99f) > 0.99f && TabIconBounce.scaleAt(0.99f) <= 1f);
        // 全程有限、无跳变（相邻采样差 < 0.05）
        boolean smooth = true;
        float prev = TabIconBounce.scaleAt(0f);
        for (int i = 1; i <= 200; i++) {
            float s = TabIconBounce.scaleAt(i / 200f);
            if (Float.isNaN(s) || Float.isInfinite(s) || Math.abs(s - prev) > 0.05f) {
                smooth = false;
                break;
            }
            prev = s;
        }
        check("全程平滑无跳变", smooth);
        check("时长 300ms 量级", TabIconBounce.DURATION_MS >= 200 && TabIconBounce.DURATION_MS <= 350);

        if (failures > 0) {
            System.out.println("TabIconBounceTest FAILURES: " + failures);
            System.exit(1);
        }
        System.out.println("TabIconBounceTest PASS");
    }
}
