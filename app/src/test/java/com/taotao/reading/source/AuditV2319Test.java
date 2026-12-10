package com.taotao.reading.source;

import com.taotao.reading.util.FriendlyError;
import com.taotao.reading.util.Http;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;

/**
 * v2.3.19 全代码审查修复的纯逻辑回归：空章选优、健康衰减、
 * FriendlyError cause 环、header 清洗、图片 URL 校验、
 * 强制 charset 信任、榜单分组见 DiscoverSectionsTest。
 */
public final class AuditV2319Test {

    private static int failures = 0;

    private AuditV2319Test() {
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
        // M19：空候选不能靠 0 分胜出（最长章有 1 处广告扣分也赢空章）
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) sb.append("正文内容继续推进剧情发展。");
        String polluted = sb + "请收藏本站";
        List<ChapterQuality.Candidate> cands = Arrays.asList(
                new ChapterQuality.Candidate("", false),
                new ChapterQuality.Candidate(polluted, true));
        check("空章不胜出", ChapterQuality.pickBest(cands) == 1);
        check("空文本扣分最高", ChapterQuality.score("") == ChapterQuality.EMPTY_PENALTY
                && ChapterQuality.score(null) == ChapterQuality.EMPTY_PENALTY
                && ChapterQuality.score("  \n ") == ChapterQuality.EMPTY_PENALTY);

        // M20：连续失败衰减——7 天前的失败不再判不健康，刚失败的仍判
        SourceStats.Record r = new SourceStats.Record();
        long now = System.currentTimeMillis();
        for (int i = 0; i < 3; i++) {
            r.record(SourceStats.Ring.CONTENT, false,
                    SourceStats.FailKind.NETWORK, now - 8L * 24 * 3600 * 1000);
        }
        check("8 天前连续失败已衰减", !SourceStats.isUnhealthy(r));
        SourceStats.Record r2 = new SourceStats.Record();
        for (int i = 0; i < 3; i++) {
            r2.record(SourceStats.Ring.TOC, false, SourceStats.FailKind.EMPTY, now);
        }
        check("刚连续失败仍不健康", SourceStats.isUnhealthy(r2));

        // L2：cause 环不死循环
        Exception a = new Exception("a");
        Exception b = new Exception("b", a);
        a.initCause(b);
        check("cause 环有界返回", FriendlyError.of(a) != null);

        // Http header 清洗
        check("非法 header 名丢弃", Http.sanitizeHeaderName("Bad Name") == null
                && Http.sanitizeHeaderName("X-Custom_1") != null);
        check("CR/LF header 值丢弃", Http.sanitizeHeaderValue("a\r\nInjected: 1") == null
                && Http.sanitizeHeaderValue("normal") != null);

        // M18：图片 URL 校验剔除空/javascript，保留 http/file/data
        ComicPages.Validation v = ComicPages.validateImageUrls(Arrays.asList(
                "", "javascript:alert(1)", "https://x.example/1.jpg",
                "file:///data/a.jpg", "data:image/png;base64,AAAA"));
        check("图片校验剔除空与 javascript", v.kept.size() == 3);

        // M17：强制 GBK 且仅个别替换符时信任声明，不被 GB18030 乱码推翻
        byte[] gbk = "中文正文内容测试章节".getBytes(java.nio.charset.Charset.forName("GBK"));
        String decoded = CharsetDecider.decode(gbk, "GBK", null);
        check("强制 GBK 正常解码", decoded.contains("中文正文"));

        // ExploreAggregate Pager 页数上限与下标守卫
        check("Pager 下标守卫不抛", new ExploreAggregate.Pager(
                java.util.Collections.emptyList()).entryAt(5) == null);

        if (failures > 0) {
            System.out.println("AuditV2319Test FAILURES=" + failures);
            System.exit(1);
        }
        System.out.println("AuditV2319Test ALL OK");
    }
}
