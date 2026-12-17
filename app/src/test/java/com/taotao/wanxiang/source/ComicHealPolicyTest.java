package com.taotao.wanxiang.source;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ComicHealPolicyTest {

    private static int failures = 0;

    private ComicHealPolicyTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static SearchBook book(String name, String sourceUrl, int type) {
        SearchBook b = new SearchBook();
        b.name = name;
        b.author = "岸本齐史";
        b.bookUrl = sourceUrl + "/book/1";
        b.sourceUrl = sourceUrl;
        b.sourceName = sourceUrl;
        b.sourceType = type;
        return b;
    }

    public static void main(String[] args) throws Exception {

        check("无图不触发", !ComicHealPolicy.shouldHealChapter(0, 0));
        check("全成功不触发", !ComicHealPolicy.shouldHealChapter(20, 0));
        check("少量失败不触发", !ComicHealPolicy.shouldHealChapter(20, 9));
        check("半数失败触发", ComicHealPolicy.shouldHealChapter(20, 10));
        check("全灭触发", ComicHealPolicy.shouldHealChapter(20, 20));
        check("单页全灭触发", ComicHealPolicy.shouldHealChapter(1, 1));
        check("3 页坏 1 不触发", !ComicHealPolicy.shouldHealChapter(3, 1));
        check("3 页坏 2 触发", ComicHealPolicy.shouldHealChapter(3, 2));

        check("分页坏 2 页不触发", !ComicHealPolicy.shouldHealPaged(2));
        check("分页坏 3 页触发", ComicHealPolicy.shouldHealPaged(3));
        check("候选上限 3 家", ComicHealPolicy.MAX_CANDIDATES == 3);

        List<SourceChanger.Scored> ranked = new ArrayList<SourceChanger.Scored>(Arrays.asList(
                new SourceChanger.Scored(book("火影忍者", "https://bad.example", 2), 95),
                new SourceChanger.Scored(book("火影忍者", "https://text.example", 0), 90),
                new SourceChanger.Scored(book("火影忍者", "https://new.example", 2), 85),
                new SourceChanger.Scored(book("火影忍者", "https://good.example", 2), 80)));
        Map<String, SourceStats.Record> stats = new HashMap<String, SourceStats.Record>();
        SourceStats.Record bad = new SourceStats.Record();
        for (int i = 0; i < 3; i++) {
            bad.record(SourceStats.Ring.CONTENT, false, SourceStats.FailKind.INVALID, System.currentTimeMillis());
        }
        stats.put("https://bad.example", bad);
        SourceStats.Record good = new SourceStats.Record();
        good.record(SourceStats.Ring.CONTENT, true, null, 1L);
        stats.put("https://good.example", good);

        List<SourceChanger.Scored> cands = new ArrayList<SourceChanger.Scored>();
        for (SourceChanger.Scored s : ranked) {
            if (s.book.sourceType == 2) {
                cands.add(s);
            }
        }
        check("文字源被过滤", cands.size() == 3);
        SourceStats.orderByHealth(cands, stats);
        int attempts = Math.min(ComicHealPolicy.MAX_CANDIDATES, cands.size());
        check("尝试数封顶", attempts == 3);
        check("首选健康源", cands.get(0).book.sourceUrl.equals("https://good.example"));
        check("坏源排最后试", cands.get(attempts - 1).book.sourceUrl.equals("https://bad.example"));

        List<String> oldTitles = new ArrayList<String>();
        List<String> newTitles = new ArrayList<String>();
        for (int i = 1; i <= 20; i++) {
            oldTitles.add("第" + i + "话");
            newTitles.add("第" + i + "话 ");
        }
        SourceChanger.MapResult map = SourceChanger.mapChapter(oldTitles, 10, newTitles);
        check("章节对齐精确命中", map.index == 10 && map.exact);

        Method heal = ComicSourceHealer.class.getMethod("heal",
                android.content.Context.class, com.taotao.wanxiang.data.Book.class,
                List.class, int.class);
        check("heal 签名", heal.getReturnType() == ComicSourceHealer.Result.class);
        check("Result 含图片清单", ComicSourceHealer.Result.class
                .getField("imageUrls").getType() == List.class);
        check("Result 含对齐章序", ComicSourceHealer.Result.class
                .getField("chapterIndex").getType() == int.class);
        Method tryHeal = com.taotao.wanxiang.reader.ComicReaderActivity.class
                .getDeclaredMethod("tryHeal", int.class, int.class);
        check("阅读器已接自愈入口", tryHeal != null);
        Method trigger = com.taotao.wanxiang.reader.ComicReaderActivity.class
                .getDeclaredMethod("triggerImageHeal");
        check("阅读器已接图片失败换源", trigger != null);

        if (failures > 0) {
            System.out.println("ComicHealPolicyTest FAILED: " + failures);
            System.exit(1);
        }
        System.out.println("ComicHealPolicyTest ALL PASS");
    }
}
