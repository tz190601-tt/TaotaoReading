package com.taotao.reading.reader;

import java.util.List;

/**
 * TtsSegmenter JVM 自测：
 * javac -encoding UTF-8 -d /tmp/tts-seg TtsSegmenter.java TtsSegmenterTest.java
 * &amp;&amp; java -cp /tmp/tts-seg com.taotao.reading.reader.TtsSegmenterTest
 */
public class TtsSegmenterTest {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(boolean cond, String label) {
        if (cond) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label);
        }
    }

    /** 每片偏移精确：原文在 startOffset 处截取应恰好还原片文本；且偏移严格递增。 */
    private static void checkOffsetsExact(String text, List<TtsSegmenter.Segment> segs, String label) {
        boolean ok = true;
        int prev = -1;
        for (TtsSegmenter.Segment s : segs) {
            if (s.startOffset <= prev) ok = false;
            prev = s.startOffset;
            int end = s.startOffset + s.text.length();
            if (end > text.length() || !text.substring(s.startOffset, end).equals(s.text)) ok = false;
        }
        check(ok, label);
    }

    private static String stripWs(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isWhitespace(s.charAt(i))) sb.append(s.charAt(i));
        }
        return sb.toString();
    }

    private static String concat(List<TtsSegmenter.Segment> segs) {
        StringBuilder sb = new StringBuilder();
        for (TtsSegmenter.Segment s : segs) sb.append(s.text);
        return sb.toString();
    }

    public static void main(String[] args) {
        // 1) 多段落偏移正确（含空段跳过）
        String t1 = "第一句。第二句！\n第二段开始？继续说；结束。\n\n第三段只有一句。";
        List<TtsSegmenter.Segment> s1 = TtsSegmenter.segment(t1);
        check(s1.size() == 6, "多段落应切 6 片，实际 " + s1.size());
        checkOffsetsExact(t1, s1, "多段落每片偏移精确还原");
        if (s1.size() == 6) {
            check(s1.get(0).startOffset == 0 && "第一句。".equals(s1.get(0).text), "首片从 0 开始");
            check(s1.get(2).startOffset == t1.indexOf("第二段开始？")
                    && "第二段开始？".equals(s1.get(2).text), "第二段首片偏移正确");
            check(s1.get(5).startOffset == t1.indexOf("第三段只有一句。")
                    && "第三段只有一句。".equals(s1.get(5).text), "空段跳过后第三段偏移正确");
        }
        check(stripWs(concat(s1)).equals(stripWs(t1)), "多段落拼接去空白后还原原文");

        // 2) 长段切分：每片 <= 上限且拼接还原（带标点的长句）
        StringBuilder lb = new StringBuilder();
        for (int i = 0; i < 30; i++) lb.append("这是一个比较长的句子，用来测试超长切分逻辑是否正确，");
        lb.append("结束。");
        String t2 = lb.toString();
        List<TtsSegmenter.Segment> s2 = TtsSegmenter.segment(t2);
        boolean allLe = !s2.isEmpty();
        for (TtsSegmenter.Segment s : s2) if (s.text.length() > TtsSegmenter.MAX_LEN) allLe = false;
        check(s2.size() > 1, "长段应切多片，实际 " + s2.size());
        check(allLe, "长段每片 <= " + TtsSegmenter.MAX_LEN + " 字");
        checkOffsetsExact(t2, s2, "长段每片偏移精确还原");
        check(stripWs(concat(s2)).equals(stripWs(t2)), "长段拼接去空白后还原原文");

        // 3) 无标点超长硬切
        StringBuilder hb = new StringBuilder();
        for (int i = 0; i < 500; i++) hb.append('字');
        String t3 = hb.toString();
        List<TtsSegmenter.Segment> s3 = TtsSegmenter.segment(t3);
        boolean hardOk = s3.size() >= 4;
        for (TtsSegmenter.Segment s : s3) if (s.text.length() > TtsSegmenter.MAX_LEN) hardOk = false;
        check(hardOk, "无标点长文硬切为多片且每片 <= 上限，实际 " + s3.size() + " 片");
        check(concat(s3).equals(t3), "硬切拼接精确还原原文");
        checkOffsetsExact(t3, s3, "硬切每片偏移精确还原");

        // 4) 空文本 / 纯空白
        check(TtsSegmenter.segment("").isEmpty(), "空文本返回空");
        check(TtsSegmenter.segment("   \n \n\t  ").isEmpty(), "纯空白返回空");
        check(TtsSegmenter.segment(null).isEmpty(), "null 返回空");

        // 5) 标点边界：句末标点与引号收尾组合不被拆散
        String t5 = "他说：“走吧。”她笑了！真的吗？好的；走吧…出发!OK?yes;完。";
        List<TtsSegmenter.Segment> s5 = TtsSegmenter.segment(t5);
        check(s5.size() == 9, "标点边界应切 9 片，实际 " + s5.size());
        checkOffsetsExact(t5, s5, "标点边界每片偏移精确还原");
        if (s5.size() == 9) {
            check("他说：“走吧。”".equals(s5.get(0).text), "引号收尾组合并入本句：" + s5.get(0).text);
            check("她笑了！".equals(s5.get(1).text), "感叹号边界");
            check("真的吗？".equals(s5.get(2).text), "问号边界");
            check("好的；".equals(s5.get(3).text), "分号边界");
            check("走吧…".equals(s5.get(4).text), "省略号边界");
            check("出发!".equals(s5.get(5).text), "半角感叹号边界");
            check("OK?".equals(s5.get(6).text), "半角问号边界");
            check("yes;".equals(s5.get(7).text), "半角分号边界");
            check("完。".equals(s5.get(8).text), "末句边界");
        }
        check(stripWs(concat(s5)).equals(stripWs(t5)), "标点样例拼接去空白后还原原文");

        // 6) 首尾空白片跳过、偏移指向首个非空白字
        String t6 = "   \n  有内容的一句。  \n   ";
        List<TtsSegmenter.Segment> s6 = TtsSegmenter.segment(t6);
        check(s6.size() == 1 && s6.get(0).startOffset == t6.indexOf("有内容的一句。"),
                "空白段跳过且偏移指向正文");

        System.out.println("PASS: " + passed + "  FAIL: " + failed);
        if (failed > 0) System.exit(1);
    }
}
