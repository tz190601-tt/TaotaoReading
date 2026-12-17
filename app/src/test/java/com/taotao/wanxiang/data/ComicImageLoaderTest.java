package com.taotao.wanxiang.data;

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

        String k1 = ComicImageLoader.diskFileName("https://img.example.com/p1.jpg");
        check("键稳定", k1.equals(ComicImageLoader.diskFileName("https://img.example.com/p1.jpg")));
        check("键区分", !k1.equals(ComicImageLoader.diskFileName("https://img.example.com/p2.jpg")));
        check("键格式", k1.endsWith(".img") && k1.length() == 36);

        check("选项不影响键", k1.equals(ComicImageLoader.diskFileName(
                "https://img.example.com/p1.jpg,{\"headers\":{\"Referer\":\"https://a.com/\"}}")));
        check("null 键安全", ComicImageLoader.diskFileName(null).endsWith(".img"));

        check("小图不采样", ComicImageLoader.sampleSizeFor(800, 1200, 1080) == 1);

        check("宽图采样", ComicImageLoader.sampleSizeFor(4000, 3000, 1000) == 4);

        check("像素封顶", ComicImageLoader.sampleSizeFor(10000, 10000, 0) == 4);

        check("长图高度封顶", ComicImageLoader.sampleSizeFor(1000, 40000, 0) == 8);

        check("未知尺寸", ComicImageLoader.sampleSizeFor(0, 0, 1080) == 1
                && ComicImageLoader.sampleSizeFor(-1, 100, 100) == 1);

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
