package com.taotao.wanxiang.reader;

import com.taotao.wanxiang.data.ComicImageLoader;
import com.taotao.wanxiang.data.ContentCache;
import com.taotao.wanxiang.data.DownloadLogic;
import com.taotao.wanxiang.data.OnlineFallbackFetcher;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;

public final class AuditV2320ReaderTest {

    private static int failures = 0;

    private AuditV2320ReaderTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) throws Exception {
        testProgressCoalescer();
        testGlPollPolicy();
        testLocalTextStore();
        testCacheKeyIsolation();
        testDownloadCountsAndMeta();
        testTimeouts();
        testImageLoaderPolicy();
        testAsyncPaginateThreshold();

        if (failures > 0) {
            System.out.println("FAIL: " + failures + " 个断言失败");
            System.exit(1);
        }
        System.out.println("PASS");
    }

    private static void testProgressCoalescer() {
        final List<Runnable> queue = new ArrayList<Runnable>();
        Executor manual = new Executor() {
            @Override public void execute(Runnable r) { queue.add(r); }
        };
        ProgressCoalescer c = new ProgressCoalescer(manual);
        final List<Integer> written = new ArrayList<Integer>();
        c.submit(() -> written.add(1));
        c.submit(() -> written.add(2));
        c.submit(() -> written.add(3));
        check("合并器只派发一个在途任务", queue.size() == 1);
        queue.remove(0).run();
        check("在途完成补写最新一份", queue.size() == 1);
        queue.remove(0).run();
        check("只写首份与最新份、不乱序", written.equals(Arrays.asList(1, 3)));
        check("写完无待写", !c.hasPending());
        c.submit(() -> written.add(4));
        c.flush();
        check("flush 后任务已派发", queue.size() == 1);
        queue.remove(0).run();
        check("flush 写入最新进度", written.equals(Arrays.asList(1, 3, 4)));
    }

    private static void testGlPollPolicy() {
        GlPollPolicy p = new GlPollPolicy();
        check("初始快轮询", p.currentIntervalMs() == GlPollPolicy.FAST_MS);
        long interval = 0;
        for (int i = 0; i < GlPollPolicy.IDLE_ROUNDS_TO_SLOW; i++) {
            interval = p.onPoll(false);
        }
        check("静止多轮退避慢轮询", interval == GlPollPolicy.SLOW_MS);
        check("索引变化回快轮询", p.onPoll(true) == GlPollPolicy.FAST_MS);
        for (int i = 0; i < GlPollPolicy.IDLE_ROUNDS_TO_SLOW; i++) p.onPoll(false);
        p.onInteraction();
        check("触摸交互回快轮询", p.currentIntervalMs() == GlPollPolicy.FAST_MS);
        check("菜单展开不轮询", !GlPollPolicy.shouldPoll(true, true, true));
        check("GL 激活且无菜单才轮询", GlPollPolicy.shouldPoll(true, false, true));
        check("非 GL 不轮询", !GlPollPolicy.shouldPoll(false, false, true));
    }

    private static void testLocalTextStore() throws Exception {
        String text = "第一章 开始\n这是正文，含 emoji 😀 和英文 abc。\n第二章 继续\n尾声。";
        File f = File.createTempFile("local-text", ".txt");
        try {
            Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
            int split = text.indexOf("第二章");
            LocalTextStore store = LocalTextStore.index(f, new int[]{0, split, text.length()});
            check("总字符数一致", store.totalChars() == text.length());
            check("首章切片一致", store.readSlice(0, split).equals(text.substring(0, split)));
            check("末章切片一致", store.readSlice(split, 0).equals(text.substring(split)));
            check("未索引边界切片一致",
                    store.readSlice(3, 12).equals(text.substring(3, 12)));
            check("越界钳制", store.readSlice(-5, 99999).equals(text));

            byte[] bom = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
            byte[] body = "正文".getBytes(StandardCharsets.UTF_8);
            byte[] all = new byte[bom.length + body.length];
            System.arraycopy(bom, 0, all, 0, bom.length);
            System.arraycopy(body, 0, all, bom.length, body.length);
            Files.write(f.toPath(), all);
            LocalTextStore bomStore = LocalTextStore.index(f, new int[]{1, 3});
            check("BOM 计一字符", bomStore.totalChars() == 3);
            check("BOM 后切片一致", bomStore.readSlice(1, 3).equals("正文"));
        } finally {

            f.delete();
        }
    }

    private static void testCacheKeyIsolation() {
        String url = "https://example.com/chapter/1";
        String a = ContentCache.key(ContentCache.scope("text", 1, "https://src-a"), url);
        String b = ContentCache.key(ContentCache.scope("text", 2, "https://src-a"), url);
        String c = ContentCache.key(ContentCache.scope("text", 1, "https://src-b"), url);
        String d = ContentCache.key(ContentCache.scope("comic", 1, "https://src-a"), url);
        check("不同书键隔离", !a.equals(b));
        check("不同源键隔离", !a.equals(c));
        check("文字/漫画键隔离", !a.equals(d));
        check("同 scope 同 URL 键稳定", a.equals(
                ContentCache.key(ContentCache.scope("text", 1, "https://src-a"), url)));
        check("scope/url 边界不歧义",
                !ContentCache.key("ab", "c").equals(ContentCache.key("a", "bc")));
    }

    private static void testDownloadCountsAndMeta() {
        check("有效 done 排除陈旧下标",
                DownloadLogic.validDoneCount(3, Arrays.asList(0, 1, 2, 5, 9)) == 3);
        check("有效 done 去重",
                DownloadLogic.validDoneCount(5, Arrays.asList(1, 1, 2)) == 2);
        check("done 钳制到 total", DownloadLogic.clampDone(10, 15) == 10);
        check("done 不为负", DownloadLogic.clampDone(10, -3) == 0);
        check("残留 DOWNLOADING 未下完校正 PARTIAL",
                DownloadLogic.reconcileStatus(1, 10, 4, false) == 3);
        check("残留 DOWNLOADING 已下完校正 COMPLETE",
                DownloadLogic.reconcileStatus(1, 10, 10, false) == 2);
        check("活跃下载不校正",
                DownloadLogic.reconcileStatus(1, 10, 4, true) == 1);
        check("非 DOWNLOADING 不校正",
                DownloadLogic.reconcileStatus(3, 10, 4, false) == 3);
        check("失败下标过滤陈旧值",
                DownloadLogic.validFailed(5, Arrays.asList(7, 2, 2, -1, 4))
                        .equals(Arrays.asList(2, 4)));
    }

    private static void testTimeouts() {
        check("兜底未超预算不超时", !OnlineFallbackFetcher.isTimedOut(1000, 1000 + 11999, 12000));
        check("兜底达预算判超时", OnlineFallbackFetcher.isTimedOut(1000, 1000 + 12000, 12000));
        check("TTS 探测未超时", !TtsPlayer.probeTimedOut(0, TtsPlayer.PROBE_TIMEOUT_MS - 1));
        check("TTS 探测达限判超时", TtsPlayer.probeTimedOut(0, TtsPlayer.PROBE_TIMEOUT_MS));
    }

    private static void testImageLoaderPolicy() throws Exception {
        java.lang.reflect.Field q = ComicImageLoader.class.getDeclaredField("QUEUE_CAPACITY");
        q.setAccessible(true);
        int cap = q.getInt(null);
        check("图片任务队列有界", cap > 0 && cap <= 256);
        java.lang.reflect.Method m = ComicImageLoader.class
                .getDeclaredMethod("storageDirName", boolean.class);
        m.setAccessible(true);
        check("下载图独立目录", "comic_downloads".equals(m.invoke(null, true)));
        check("缓存图独立目录", "comic_images".equals(m.invoke(null, false)));
    }

    private static void testAsyncPaginateThreshold() {
        check("普通章同步分页", !ReaderView.shouldPaginateAsync(5000));
        check("超大章异步分页", ReaderView.shouldPaginateAsync(
                ReaderView.ASYNC_PAGINATE_MIN_CHARS + 1));
        List<Paginator.Page> pages = new ArrayList<Paginator.Page>();
        Paginator.Page p0 = new Paginator.Page();
        p0.startOffset = 0; p0.endOffset = 100;
        Paginator.Page p1 = new Paginator.Page();
        p1.startOffset = 100; p1.endOffset = 200;
        pages.add(p0); pages.add(p1);
        check("偏移定位页", ReaderView.pageForOffset(pages, 150) == 1);
        check("偏移定位首页", ReaderView.pageForOffset(pages, 0) == 0);
    }
}
