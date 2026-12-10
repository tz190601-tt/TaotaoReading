package com.taotao.reading.source;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * v2.3.16 漫画根治 D 包第 1/2 件回归：自愈触发策略（整章失败率
 * 门槛、分页失败门槛、候选上限）与换源决策链的离线模拟——夹具
 * 候选经「过滤漫画源 → 健康排序 → 取前 3 → 章节标题对齐」全链
 * 走通，证明正文失败时换源落点可算出；另以反射钉住
 * ComicSourceHealer 的公开契约（Android 落库部分由模拟器覆盖，
 * 与 SourceSwitchPersistTest 同口径）。
 */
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
        // ---------- 整章失败率门槛 ----------
        check("无图不触发", !ComicHealPolicy.shouldHealChapter(0, 0));
        check("全成功不触发", !ComicHealPolicy.shouldHealChapter(20, 0));
        check("少量失败不触发", !ComicHealPolicy.shouldHealChapter(20, 9));
        check("半数失败触发", ComicHealPolicy.shouldHealChapter(20, 10));
        check("全灭触发", ComicHealPolicy.shouldHealChapter(20, 20));
        check("单页全灭触发", ComicHealPolicy.shouldHealChapter(1, 1));
        check("3 页坏 1 不触发", !ComicHealPolicy.shouldHealChapter(3, 1));
        check("3 页坏 2 触发", ComicHealPolicy.shouldHealChapter(3, 2));

        // ---------- 分页门槛 / 候选上限 ----------
        check("分页坏 2 页不触发", !ComicHealPolicy.shouldHealPaged(2));
        check("分页坏 3 页触发", ComicHealPolicy.shouldHealPaged(3));
        check("候选上限 3 家", ComicHealPolicy.MAX_CANDIDATES == 3);

        // ---------- 决策链模拟：正文失败 → 候选过滤/排序/对齐 ----------
        // 候选池（模拟 SourceChanger.rank 的产出序）：坏源匹配分最高、
        // 文字源混入、无记录漫画源、健康漫画源各一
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

        // 与 ComicSourceHealer 同口径：只留漫画源 → 健康排序 → 取前 3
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

        // 章节对齐：旧目录第 11 章（下标 10）在新源目录里按标题精确命中
        List<String> oldTitles = new ArrayList<String>();
        List<String> newTitles = new ArrayList<String>();
        for (int i = 1; i <= 20; i++) {
            oldTitles.add("第" + i + "话");
            newTitles.add("第" + i + "话 ");
        }
        SourceChanger.MapResult map = SourceChanger.mapChapter(oldTitles, 10, newTitles);
        check("章节对齐精确命中", map.index == 10 && map.exact);

        // ---------- ComicSourceHealer 公开契约（反射钉住） ----------
        Method heal = ComicSourceHealer.class.getMethod("heal",
                android.content.Context.class, com.taotao.reading.data.Book.class,
                List.class, int.class);
        check("heal 签名", heal.getReturnType() == ComicSourceHealer.Result.class);
        check("Result 含图片清单", ComicSourceHealer.Result.class
                .getField("imageUrls").getType() == List.class);
        check("Result 含对齐章序", ComicSourceHealer.Result.class
                .getField("chapterIndex").getType() == int.class);
        Method tryHeal = com.taotao.reading.reader.ComicReaderActivity.class
                .getDeclaredMethod("tryHeal", int.class, int.class);
        check("阅读器已接自愈入口", tryHeal != null);
        Method trigger = com.taotao.reading.reader.ComicReaderActivity.class
                .getDeclaredMethod("triggerImageHeal");
        check("阅读器已接图片失败换源", trigger != null);

        if (failures > 0) {
            System.out.println("ComicHealPolicyTest FAILED: " + failures);
            System.exit(1);
        }
        System.out.println("ComicHealPolicyTest ALL PASS");
    }
}
