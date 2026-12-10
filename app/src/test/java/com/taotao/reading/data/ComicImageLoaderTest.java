package com.taotao.reading.data;

/**
 * ComicImageLoader 纯方法单测（v2.1.0）：磁盘缓存键（同 URL 稳定、
 * 异 URL 不撞、选项后缀不影响键）与解码采样率（目标宽度、像素/高度封顶）。
 */
public final class ComicImageLoaderTest {

    private static int failures = 0;

    private ComicImageLoaderTest() {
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
        // 1. 缓存键稳定与区分
        String k1 = ComicImageLoader.diskFileName("https://img.example.com/p1.jpg");
        check("键稳定", k1.equals(ComicImageLoader.diskFileName("https://img.example.com/p1.jpg")));
        check("键区分", !k1.equals(ComicImageLoader.diskFileName("https://img.example.com/p2.jpg")));
        check("键格式", k1.endsWith(".img") && k1.length() == 36);
        // 选项后缀（headers）不进键：同一图带不带防盗链选项共用一份缓存
        check("选项不影响键", k1.equals(ComicImageLoader.diskFileName(
                "https://img.example.com/p1.jpg,{\"headers\":{\"Referer\":\"https://a.com/\"}}")));
        check("null 键安全", ComicImageLoader.diskFileName(null).endsWith(".img"));

        // 2. 采样率：小图不采样
        check("小图不采样", ComicImageLoader.sampleSizeFor(800, 1200, 1080) == 1);
        // 宽图按目标宽度：4000 宽、目标 1000 → 采样 2（2000>=1000，再采变 1000<1000 停？口径：rawW/(s*2)>=target 才继续）
        check("宽图采样", ComicImageLoader.sampleSizeFor(4000, 3000, 1000) == 4);
        // 像素封顶：10000x10000=1亿像素，目标宽 0（不按宽采样）→ 采样到 ≤1200 万：s=4 时 2500*2500=625万 ✓，s=2 时 5000*5000=2500万 ✗ → 4
        check("像素封顶", ComicImageLoader.sampleSizeFor(10000, 10000, 0) == 4);
        // 高度封顶：宽 1000、高 40000 的条漫长图 → 高 ≤8192：s=8 时 5000 ✓（像素 125*5000=62.5万 ✓），s=4 时 10000 ✗ → 8
        check("长图高度封顶", ComicImageLoader.sampleSizeFor(1000, 40000, 0) == 8);
        // 尺寸未知不采样
        check("未知尺寸", ComicImageLoader.sampleSizeFor(0, 0, 1080) == 1
                && ComicImageLoader.sampleSizeFor(-1, 100, 100) == 1);

        // 3. v2.3.16 退避重试口径：500 → 1500 → 封顶 3000，单调不减
        check("退避一档", ComicImageLoader.retryDelayMs(0) == 500L);
        check("退避二档", ComicImageLoader.retryDelayMs(1) == 1500L);
        check("退避封顶", ComicImageLoader.retryDelayMs(2) == 3000L
                && ComicImageLoader.retryDelayMs(9) == 3000L);
        check("退避负数回一档", ComicImageLoader.retryDelayMs(-1) == 500L);
        check("重试上限为 2", ComicImageLoader.MAX_FETCH_RETRIES == 2);

        if (failures > 0) {
            System.out.println("ComicImageLoaderTest FAILED: " + failures);
            System.exit(1);
        }
        System.out.println("ComicImageLoaderTest ALL PASS");
    }
}
