package com.taotao.reading.source;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 章节洁净度打分与选优（纯逻辑，v1.6.0 多源交叉校验）。
 *
 * <p>打分对象是书源抓回的<b>原始正文</b>（净化在展示层做，不在下载层）：
 * {@link #score} 返回扣分，越低越干净。扣分项针对今晚真实污染形态——
 * 净化标记脚手架残留（🅰/🅱 与固定汤面对照表）、星号包裹的随机字替换段、
 * 编码替换符、生僻字乱码段、源站广告插段。</p>
 *
 * <p>选优 {@link #pickBest} 只在<b>整章</b>之间挑，严禁按段落拼接：
 * 扣分最低者胜，同分主源胜；另有长度护栏——候选比最长候选短逾 25%
 * 且最长候选扣分不高于它时，短候选先 +40 再比，防止「干净但残缺」的
 * 缺段章靠低扣分胜出。</p>
 */
public final class ChapterQuality {

    /** 净化脚手架标记 🅰/🅱：每个 +100（出现即说明该章有屏蔽段且还原链复杂）。 */
    public static final int MARKER_PENALTY = 100;
    /** 汤面对照表签名子串：命中一次 +100（脚手架原样漏出的铁证）。 */
    public static final int SOUP_PENALTY = 100;
    /** 星号包裹乱码段（内含 ≥2 汉字）：每处 +30。 */
    public static final int STAR_SEGMENT_PENALTY = 30;
    /** 残留的 ⚹ 字符：每个 +10。 */
    public static final int STAR_CHAR_PENALTY = 10;
    /** U+FFFD 替换符（解码失败痕迹）：每个 +50。 */
    public static final int REPLACEMENT_CHAR_PENALTY = 50;
    /** 广告插段词：每处 +20。 */
    public static final int AD_PENALTY = 20;
    /** 长度护栏：残缺短章的附加扣分。 */
    public static final int SHORT_PENALTY = 40;

    private static final String SOUP_SIGNATURE = "补快凌万八九勃勃波插潮";
    private static final String[] AD_WORDS = {"请收藏", "推荐票", "求月票", "加入书签", "最新网址"};

    /**
     * 星号包裹段：与净化规则「🧹星号乱码段清除」同口径——
     * 星号类字符（* ⚹ ＊）包裹、段长 2–40、段内不跨行不含同类符号；
     * 是否计分再看段内汉字数（≥2 才算乱码段，见 score）。
     */
    private static final Pattern STAR_SEGMENT =
            Pattern.compile("[\\*⚹＊][^\\*⚹＊\n]{2,40}?[\\*⚹＊]");

    /** 选优候选：一章正文 + 是否来自主源（同分时主源胜）。 */
    public static final class Candidate {
        public final String text;
        public final boolean main;

        public Candidate(String text, boolean main) {
            this.text = text;
            this.main = main;
        }
    }

    private ChapterQuality() {
    }

    /**
     * 「重污染」判定（v1.8.0 在线章节质量兜底的触发口径）：原文中出现
     * 🅰/🅱 净化脚手架标记，或命中汤面对照表签名子串——两者都是屏蔽段
     * 还原链复杂/失败的铁证，这类章靠净化规则只能整段删、正文必然残缺，
     * 值得去备用源找一整章干净的换上。星号乱码段/广告词等较轻污染
     * 不在此列（净化规则删掉即可，不值一次跨源抓取）。
     */
    public static boolean isHeavilyPolluted(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        if (text.contains(SOUP_SIGNATURE)) {
            return true;
        }
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (cp == 0x1F170 || cp == 0x1F171) {
                return true;
            }
            i += Character.charCount(cp);
        }
        return false;
    }

    /**
     * 一批正文里重污染章的计数（v1.9.0 下载完成提示「仍有 Z 章疑似污染」）。
     * 口径与 {@link #isHeavilyPolluted} 一致，null 列表/元素按不污染处理。
     */
    public static int countHeavilyPolluted(List<String> texts) {
        if (texts == null) {
            return 0;
        }
        int n = 0;
        for (String t : texts) {
            if (isHeavilyPolluted(t)) {
                n++;
            }
        }
        return n;
    }

    /** 空文本扣分（v2.3.19 审查 M19）：空章是最差候选，绝不能靠 0 分胜出。 */
    public static final int EMPTY_PENALTY = 100000;

    /** 洁净度扣分：null/空/纯空白按 EMPTY_PENALTY（最差）。 */
    public static int score(String text) {
        if (text == null || text.trim().isEmpty()) {
            return EMPTY_PENALTY;
        }
        int s = 0;
        // 🅰 U+1F170 / 🅱 U+1F171 是星平面字符，按 code point 遍历计数
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (cp == 0x1F170 || cp == 0x1F171) {
                s += MARKER_PENALTY;
            }
            i += Character.charCount(cp);
        }
        if (text.contains(SOUP_SIGNATURE)) {
            s += SOUP_PENALTY;
        }
        Matcher m = STAR_SEGMENT.matcher(text);
        while (m.find()) {
            if (cjkCount(m.group()) >= 2) {
                s += STAR_SEGMENT_PENALTY;
            }
        }
        int len = text.length();
        int rare = 0;
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c == '⚹') {
                s += STAR_CHAR_PENALTY;
            } else if (c == '�') {
                s += REPLACEMENT_CHAR_PENALTY;
            }
            // 生僻字区间：CJK 扩展 A（U+3400–U+4DBF）与基本区尾部（U+9FA6–U+9FFF），
            // 正常小说正文几乎不用，防盗乱码段却大量堆砌
            if ((c >= '㐀' && c <= '䶿') || (c >= '龦' && c <= '鿿')) {
                rare++;
            }
        }
        // 生僻字密度：占比 ≤2% 不计分（人名地名偶用不误伤）；超出部分
        // 每 0.05% 记 1 分（×2000 换算）——占比 5% 约 +60、10% 约 +160，
        // 与一处标记/一段乱码的量级相当
        if (len > 0) {
            double ratio = (double) rare / len;
            if (ratio > 0.02) {
                s += (int) Math.ceil((ratio - 0.02) * 2000);
            }
        }
        for (String w : AD_WORDS) {
            int idx = 0;
            while ((idx = text.indexOf(w, idx)) >= 0) {
                s += AD_PENALTY;
                idx += w.length();
            }
        }
        return s;
    }

    /**
     * 整章选优：返回胜出候选在列表中的下标（空列表返回 -1）。
     * 先按长度护栏调整扣分，再取最低；同分主源胜，再同分先到者胜。
     */
    public static int pickBest(List<Candidate> cands) {
        if (cands == null || cands.isEmpty()) {
            return -1;
        }
        int n = cands.size();
        int[] scores = new int[n];
        int longest = 0;
        for (int i = 0; i < n; i++) {
            // v2.0.1：候选元素本身为 null 时按最差处理（空文本、非主源）——
            // 原先直接 .text 解引用会 NPE，与 score 的 null 安全口径不一致
            Candidate ci = cands.get(i);
            String t = ci == null ? null : ci.text;
            scores[i] = score(t);
            int len = t == null ? 0 : t.length();
            Candidate cl = cands.get(longest);
            String lt = cl == null ? null : cl.text;
            if (len > (lt == null ? 0 : lt.length())) {
                longest = i;
            }
        }
        Candidate cLong = cands.get(longest);
        int maxLen = cLong == null || cLong.text == null ? 0 : cLong.text.length();
        int[] adj = scores.clone();
        if (maxLen > 0) {
            for (int i = 0; i < n; i++) {
                if (i == longest) {
                    continue;
                }
                Candidate ci = cands.get(i);
                String t = ci == null ? null : ci.text;
                int len = t == null ? 0 : t.length();
                // 护栏：短逾 25% 且最长候选扣分不高于它 → 先 +40 再比
                if (len < maxLen * 0.75 && scores[longest] <= scores[i]) {
                    adj[i] += SHORT_PENALTY;
                }
            }
        }
        int best = 0;
        for (int i = 1; i < n; i++) {
            Candidate ci = cands.get(i);
            Candidate cb = cands.get(best);
            boolean iMain = ci != null && ci.main;
            boolean bestMain = cb != null && cb.main;
            if (adj[i] < adj[best]
                    || (adj[i] == adj[best] && iMain && !bestMain)) {
                best = i;
            }
        }
        return best;
    }

    private static int cjkCount(String s) {
        int c = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            // v2.0.1：计数范围与生僻字区间对齐，含 CJK 扩展 A（U+3400–U+4DBF）——
            // 原先只数基本区，扩展 A 堆砌的星号乱码段（正是汤面典型形态）
            // 凑不满 ≥2 的门槛、漏掉整段 +30
            if ((ch >= '一' && ch <= '鿿') || (ch >= '㐀' && ch <= '䶿')) {
                c++;
            }
        }
        return c;
    }
}
