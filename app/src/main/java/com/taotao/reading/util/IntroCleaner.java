package com.taotao.reading.util;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 详情简介清洗：不少 Legado 书源的 ruleBookInfo.intro 是模板形态，把整段
 * 详情文本拼出来——「🔔 更新时间：{{@@…}}」「📂 内容简介：{{@@…}}」这类
 * 字段标签行原样进了 intro（v1.0.6 真机实测：笔趣阁132《活着》详情页
 * 简介只剩两个标签、内容为空）。展示前统一清洗：
 * <ul>
 *   <li>元信息标签段（更新时间 / 最后更新时间 / 更新日期）整段丢弃——
 *       那不是简介正文；（「最新章节：」不在此列：v1.0.2 起的既有行为是
 *       保留其文本，SourceEngineTest 有专门断言，不在此改动。）</li>
 *   <li>正文标签段（内容简介 / 书籍简介 / 作品简介 / 小说简介 / 图书简介 /
 *       简介）剥掉标签，只留其后的正文；</li>
 *   <li>每段开头的 emoji / 符号前缀（如 🔔、📂）一并去掉；</li>
 *   <li>清洗后为空返回 ""，调用方据此显示「暂无简介」。</li>
 * </ul>
 * 按标签出现位置切段，不依赖换行：上游 stripHtml 会把换行压成空格，
 * 换行形态与空格形态都要处理。
 */
public final class IntroCleaner {

    /** 元信息标签：整段丢弃（仅更新时间家族，见类注释）。 */
    private static final String[] DROP_LABELS = {
            "最后更新时间", "更新时间", "更新日期"
    };
    /** 正文标签：剥标签留正文。 */
    private static final String[] KEEP_LABELS = {
            "内容简介", "书籍简介", "作品简介", "小说简介", "图书简介", "简介"
    };

    private static final Pattern LABEL_PATTERN = buildLabelPattern();

    private static Pattern buildLabelPattern() {
        // 标签必须位于段首，或前面是空白/标点/符号边界；避免正常句子里的
        // “这本书的简介：……”被误判成字段标签。
        StringBuilder sb = new StringBuilder("(^|[\\s\\p{P}\\p{S}])(");
        boolean first = true;
        for (String l : DROP_LABELS) {
            if (!first) sb.append('|');
            sb.append(Pattern.quote(l));
            first = false;
        }
        for (String l : KEEP_LABELS) {
            sb.append('|').append(Pattern.quote(l));
        }
        sb.append(")\\s*[:：]");
        return Pattern.compile(sb.toString());
    }

    private IntroCleaner() {}

    /** 清洗 intro 文本；null 按空串处理，清洗后无正文返回 ""。 */
    public static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return "";
        }
        Matcher m = LABEL_PATTERN.matcher(s);
        List<String> kept = new ArrayList<>();
        int prevEnd = 0;
        String prevLabel = null;
        boolean found = false;
        while (m.find()) {
            found = true;
            addSegment(kept, prevLabel, s.substring(prevEnd, m.start(2)));
            prevLabel = m.group(2);
            prevEnd = m.end();
        }
        if (!found) {
            // 没有任何字段标签：只去掉开头的 emoji/符号前缀
            String only = stripLeadingSymbols(s);
            return only.trim();
        }
        addSegment(kept, prevLabel, s.substring(prevEnd));
        StringBuilder out = new StringBuilder();
        for (String seg : kept) {
            if (seg.isEmpty()) continue;
            if (out.length() > 0) out.append('\n');
            out.append(seg);
        }
        return out.toString().trim();
    }

    /**
     * 处理一个标签段：label 为 null 表示第一个标签之前的头部文本（保留）；
     * 元信息标签段丢弃；正文标签段保留其内容（标签本身已在切段时排除）。
     */
    private static void addSegment(List<String> kept, String label, String segment) {
        if (label != null && isDropLabel(label)) {
            return;
        }
        String seg = stripLeadingSymbols(segment).trim();
        if (!seg.isEmpty()) {
            kept.add(seg);
        }
    }

    private static boolean isDropLabel(String label) {
        for (String l : DROP_LABELS) {
            if (l.equals(label)) return true;
        }
        return false;
    }

    /** 去掉字符串开头的 emoji / 符号 / 空白（如「🔔 」「📂 」前缀）。 */
    static String stripLeadingSymbols(String s) {
        // 必须按 codePoint 迭代：emoji 多在增补平面（代理对），按 char 查
        // 类型得到的是 SURROGATE 而非 OTHER_SYMBOL，会剥不掉（自测实证）。
        int i = 0;
        while (i < s.length()) {
            int cp = s.codePointAt(i);
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)
                    || cp == 0xFEFF || cp == 0xFE0F) { // BOM / 变体选择符
                i += Character.charCount(cp);
                continue;
            }
            int type = Character.getType(cp);
            if (type == Character.OTHER_SYMBOL || type == Character.MATH_SYMBOL) {
                i += Character.charCount(cp);
                continue;
            }
            break;
        }
        return s.substring(i);
    }
}
