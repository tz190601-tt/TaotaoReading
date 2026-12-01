package com.taotao.reading.util;

import com.taotao.reading.data.ReplaceRule;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * v1.0.3 一次性存量迁移（纯 JVM）：剔除旧版导入逻辑误入全局净化规则的
 * 「标题/目录专用」规则（Legado 里 scopeContent=false 的那批）。
 *
 * <p>背景：v1.0.2 及更早的导入只看 scope 字符串，这批规则 scope 为空被放行，
 * 但它们是给章节标题排版用的（如 pattern 为 [\S\s]+ 的标题脚本），作用到正文
 * 会把正文搅乱。存量规则的持久化模型（replace_rules 表）只有
 * name/pattern/replacement/enabled，没有保留 scopeContent，无法按标记迁移，
 * 故内置这批规则在 luanmuc 配套 clean_rules.json 中的 (name, pattern) 名单，
 * 按名+式精确匹配剔除。名单内 28 条的 pattern 在全集 1176 条中互不重复、
 * 且与正文规则零碰撞（已离线核对），不会误删正文规则。</p>
 *
 * <p>幂等：名单匹配只认现存规则，删完再跑结果为空集；调用方另有
 * SharedPreferences 一次性标记双保险。今后导入走 {@link ReplaceRuleImport}
 * 已在源头跳过 scopeContent=false，不会再引入这类规则。</p>
 */
public final class ReplaceRuleMigration {

    private ReplaceRuleMigration() {
    }

    /** luanmuc clean_rules.json 中 scopeContent=false 的 28 条（name, pattern）。 */
    private static final String[][] TITLE_ONLY_BLOCKLIST = {
            {"\u672a\u5339\u914d\u76ee\u5f55\u524d\u624b\u52a8\u6dfb\u52a0\u7684\u7279\u6b8a\u5b57\u7b26\u51c0\u5316", "^(\\s{0,4})[\\p{So}#\u00b7]\\s{0,1}"},
            {"\u76ee\u5f55\u5c55\u793a\u5ffd\u7565\u7f29\u8fdb", "^\\s{1,}"},
            {"\ud83d\udcc4\u683c\u5f0f", "[\\S\\s]+"},
            {"\u76ee\u5f55\u89c4\u8303\u5316", "\\s[0-9]{0,5}\\.$"},
            {"\u6e05\u7406\u76ee\u5f55\u6708\u7968\u548c\u6253\u8d4f", "[\uff08\u3008\uff3b\uff5b\u3010\u3016\u300e\u300c].*[\u7968\u7968|\u6539|\u6708\u7968|\u9996\u8ba2|\u66f4|\u6253\u8d4f].*[\u300d\u3017\u3011\uff5d\uff3d\u3009\uff09]$"},
            {"#01 \u6570\u5b57\u6807\u9898#JS", "^\u7b2c[\u96f6\u3007\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e\u5343\u4e24]{1,7}[\u7ae0\u8282]|(?i)(?<=\\w\\W{0,3})[\\(\\[\\{\uff08\uff3b\uff5b\u3010](?=\\S{0,18}(?:[\u66f4\u8c22\u795d\u7968\u76df\u7ae0]|\u6c42\\w{0,4}[\u8ba2\u63a8\u85cf]|\u63a8\u8350|\u606d\u559c|\u5feb\u4e50|\u5408[\u4e001]|[\u5343\u4e07KW]\u5b57|\\d[KW]|\\d/\\d))\\S{0,19}$"},
            {"\u7ae0\u8282\u76ee\u5f55\u4fee\u6b631", "^([0-9]+)\\s(.*)"},
            {"\u7ae0\u8282\u76ee\u5f55\u4fee\u6b632", "^(\u7b2c[\\u4e00-\\u9fa50-9]+\u7ae0)\\s[[0-9]|\\.|\\*\\?]*(.*)"},
            {"\ud83c\udf08\u4f18\u5316\u76ee\u5f55", "[\\s\\S]*(?:[\uff21-\uff3a\uff41-\uff5a\uff10-\uff19]|[(\uff08\u3010,?!]|\u756a\u5916|\u7ae0\\S|[\u7ae0\u8bdd\u96c6\u8282\u56de][\\u2003\\u3000]|[\u7ae0\u8bdd\u96c6\u8282\u56de]\\s{2,}|\u7ae0\\s[\u7ae0\u7b2c\uff1a\u3001]|\u7bc7\u7b2c|[\u8bdd\u96c6\u8282\u56de\u5377][\uff1a:\u3001]|[\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341]\u3001[\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341])[\\s\\S]*|^[^\u4e00-\ua000]+\u7b2c|^[^\u4e00-\ua000]*[\\d\u96f6\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341][\\s\\S]*|^\u7b2c[\\d\u96f6\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e]+\u82b1 |^\u7b2c[\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d]\u628a[\u96f6\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341]{2,3}\u7ae0"},
            {"\ud83c\udf08\u8f6c\u6362\u76ee\u5f55\u5e8f\u53f7", "(?<=\u7b2c)[\u96f6\u4e00\u4e8c\u4e24\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e\u5343\u4e07\u81f3\u3001]+(?=[\u7ae0\u96c6])|(?<=\u7b2c)\\d+(?=[\u56de\u5377])|^\u7b2c0+\\d+"},
            {"\u53bb\u5404\u79cd\u6c42/\u4e3a/\u611f", "[\\(\uff08\u3010\u300a].*[\u6c42\u611f\u76df\u4e3a\u767d\u94f6\u63a8\u4e0d\u522b\u8ffd\u8270\u8865\u522bA-Za-z].*[\u300b\u3011\uff09\\)].*|[\u6c42\u611f\u76df\u4e3a\u767d\u94f6\u63a8\u4e0d\u522b\u8ffd\u8270\u8865\u522bA-Za-z].*[\u300b\u3011\uff09\\)].*"},
            {"\u4e66\u540d\u51c0\u5316\u6807\u9898", "\u300a.*\u300b"},
            {"\u2461JS\u6807\u9898", "(\\n|.)*"},
            {"\uffe101 \u7ae0\u8282\u540d\u79f0\u89c4\u6574", "^((?:[\u273f\u274d]\u00b7)?)\u7b2c([\\d\u96f6\u4e00\u4e8c\u4e24\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e\u5343\u4e07\u58f9\u8d30\u53c1\u8086\u4f0d\u9646\u67d2\u634c\u7396\u62fe\u4f70\u4edf]+)\\s?(?!\u7ae0|\u8282|\u8bdd|\u5377)[\u3001\uff0e\uff0c\\-\\:\uff1a\\\u00b7\\_\\s]|^((?:[\u273f\u274d]\u00b7)?)(?:\u7b2c\\d+\u7ae0)?\\s?([\\d\u96f6\u4e00\u4e8c\u4e24\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e\u5343\u4e07\u58f9\u8d30\u53c1\u8086\u4f0d\u9646\u67d2\u634c\u7396\u62fe\u4f70\u4edf]+)\\s?\u7ae0[\u3001\uff0e\uff0c\\-\\:\uff1a\\\u00b7\\_\\s]?|^((?:[\u273f\u274d]\u00b7)?)(\\d+)(?:\\s*(?!\u5e74|\u6708|\u65e5|\u7ae0|\u8282|\u5377|\uff05|\\%|\\d+)[\uff5c\u3001\uff0e\uff0c\\-\\:\uff1a\\\u00b7\\_\\-]*(?!\\.\\d)|\\s*$)|\u7b2c\\s+(.+)\\s+\u7ae0"},
            {"\uffe102 \u5c3e\u5e8f\u53f7\u52a0\u62ec\u53f7", "(\\S+)(?<![\\d\u96f6\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u58f9\u8d30\u53c1\u8086\u4f0d\u9646\u67d2\u634c\u7396]\u7ae0)\\s+([\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u58f9\u8d30\u53c1\u8086\u4f0d\u9646\u67d2\u634c\u7396\u62fe\u4e0a\u4e2d\u4e0b\u5b8c\u7ed3\u7ec8]+|\u5927\u7ed3\u5c40|\u756a\u5916|\u5b8c\u7ed3)$|(\\S+)(?<!\\d(?:\\.)?|[\\d\u96f6\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u58f9\u8d30\u53c1\u8086\u4f0d\u9646\u67d2\u634c\u7396]\u7ae0|(?:[Cc]hapter|[Ss]ection|[Pp]art|\uff30\uff21\uff32\uff34|[Nn][oO]|[Ee]pisode)(?:\\.)?|\u5206\u5377\u9605\u8bfb|[\\d\u7ae0]\uff5c|\u756a\u5916|P|-)\\s*((?:[\u4e0a\u4e2d\u4e0b\u7ec8]?\\d+[\u4e0a\u4e2d\u4e0b\u7ec8]?)|(?:\\d+\u3001\\d+))$|(\\S)\\s*[\u3010\uff08\\(\\[]([\\d\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u58f9\u8d30\u53c1\u8086\u4f0d\u9646\u67d2\u634c\u7396\u62fe\u4e0a\u4e2d\u4e0b\u5b8c\u7ed3\u7ec8]+|\u5927\u7ed3\u5c40|\u756a\u5916|\u5b8c\u7ed3)[\u3011\uff09\\)\\]]?$"},
            {"\uffe103 \u7ae0\u8282\u540d\u91cd\u590d\u2460", "(?i)(?:\u7b2c.+\u7ae0|\\d+)[\uff5c\u2013\u3001\u00b7\uff0e\\.\\s]*((?:[Cc]hapter|[Cc]h[ap]{1,2}ter|[Ss]ection|[Pp]art|\uff30\uff21\uff32\uff34|[Nn][oO]\\.|[Ee]pisode)[\u2013\u3001\u00b7\uff0e\\.\\s]*\\d+)[\u2013\u3001\u00b7\uff0e\\.\\s]*"},
            {"\uffe104 \u7ae0\u8282\u540d\u91cd\u590d\u2461", "^((?:[\u273f\u274d]\u00b7)?)\\d+[\uff5c\u3001\u00b7\uff0e\\.\\s]+(\\d+)[\uff1a\uff5c\u3001\u00b7\uff0e\\.\\s]{1,2}(?!\u8bdd)|^((?:[\u273f\u274d]\u00b7)?)\\d+[\uff5c\u3001\u00b7\uff0e\\.\\s]*\u7b2c(.+)\u7ae0|^((?:[\u273f\u274d]\u00b7)?)\u7b2c.+\u7ae0[\uff5c\u3001\u00b7\uff0e\\.\\s]*\u7b2c(.+)\u7ae0|^((?:[\u273f\u274d]\u00b7)?)\u7b2c.+\u7ae0[\uff5c\u3001\u00b7\uff0e\\.\\s]*(\\d+)([\\s\\.]{1,2}|$)"},
            {"\uffe105 \u7ae0\u8282\u7b26\u53f7\u51c0\u5316", "(\u7b2c\\s?[\\d\u96f6\u4e00\u4e8c\u4e24\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e\u5343\u4e07\u58f9\u8d30\u53c1\u8086\u4f0d\u9646\u67d2\u634c\u7396\u62fe\u4f70\u4edf]+\\s?[\u7ae0\u8282\u96c6\u5377\u95c2\u8bdd\u8a71](?!\\])|\u6587\u6848|\u7b80\u4ecb|(?:[Cc]hapter|[Cc]h[ap]{1,2}ter|[Ss]ection|[Pp]art|\uff30\uff21\uff32\uff34|[Nn][oO]\\.|[Ee]pisode)[\u3001\u00b7\uff0e\\.\\s]*\\d+)[\uff5c\uff0d\u2013\u3001\uff0e\uff0c\uff1a\\,\\\u00b7\\-\\:\\.\\_\\s]*"},
            {"\u2465 js\u4e2d\u6587\u6807\u9898\u8f6c\u6570\u5b57(\u53ef\u9009)", "^.*(?=(\u7ae0|\u8282|\u56de|\u5377|\u90e8|\u8bdd|\u518c|\u7bc7|\u5366) )"},
            {"#02 \u6570\u5b57\u6807\u9898\u2461", "\u2a68\\d{0,12}?((?<=\u7b2c\u2a68)10(?=\\d{10}\u2a68\u5341[\u7ae0\u8282])|1(?=\\d{11}\u2a68\u4e00|(?<=[\u7b2c\u767e\u5343\u96f6\u3007]\u2a681)\\d{11}\u2a68\u5341|(?<=\u7b2c\u2a681)\\d{11}\u2a68[\u5343\u767e])|000(?=\\d{8}\u2a68\u5343[\u7ae0\u8282])|00(?=\\d{9}\u2a68\u767e[\u7ae0\u8282])|0(?=\\d{10}\u2a68[\u96f6\u3007\u5341\u767e\u5343])|2(?=\\d{7}\u2a68[\u4e8c\u4e24])|3(?=\\d{6}\u2a68\u4e09)|4(?=\\d{5}\u2a68\u56db)|5(?=\\d{4}\u2a68\u4e94)|6(?=\\d{3}\u2a68\u516d)|7(?=\\d{2}\u2a68\u4e03)|8(?=\\d\u2a68\u516b)|9(?=\u2a68\u4e5d)|(?=\\d{12}\u2a68\\W))\\d{0,12}\u2a68(?:[\u4e00\u4e8c\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u4e24][\u5341\u767e\u5343]?|[\u5341\u767e\u5343\u96f6\u3007]|[\\h\\(\\[\\{\uff08\uff3b\uff5b\u3010][^\\n]+$)"},
            {"3 \u52a0\u7b2c(\u7b2c\u4e00\u6b65)", "(^[\u25cb\u3007\u96f6\u58f9\u8d30\u53c1\u8086\u4f0d\u9646\u67d2\u634c\u7396\u62fe\u4f70\u4edf\u4e00\u4e8c\u4e24\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e\u5343\u4e07(a-z)(A-Z)\\d]+)(\u7ae0(?!\u9c7c)|\u8282(?!\u76ee|\u65e5)|\u56de(?!\u5408|\u5bb6|\u53bb)|\u5377|\u96c6(?!\u5408|\u4e2d)|\u90e8(?!\u5206|\u961f|\u957f|\u95e8|\u9996|\u843d)|\u8bdd)? "},
            {"2 \u7b2cXXX\u7ae0 XXX(\u89c4\u8303\u7ae0\u8282)", "(^\u7b2c?[\u25cb\u3007\u96f6\u58f9\u8d30\u53c1\u8086\u4f0d\u9646\u67d2\u634c\u7396\u62fe\u4f70\u4edf\u4e00\u4e8c\u4e24\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e\u5343\u4e07(a-z)(A-Z)\\d]+)(\u7ae0(?!\u9c7c)|\u8282(?!\u76ee|\u65e5)|\u56de(?!\u5408|\u5bb6|\u53bb)|\u5377|\u96c6(?!\u5408|\u4e2d)|\u90e8(?!\u5206|\u961f|\u957f|\u95e8|\u9996|\u843d)|\u8bdd)?([ :\uff1a\\-.\u3001~\uff0c]*)(\\S*)"},
            {"5 \u52a0\u7ae0(\u7b2c\u4e00\u6b65)", "(^\u7b2c[\u25cb\u3007\u96f6\u58f9\u8d30\u53c1\u8086\u4f0d\u9646\u67d2\u634c\u7396\u62fe\u4f70\u4edf\u4e00\u4e8c\u4e24\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e\u5343\u4e07\\d]*) "},
            {"6 \u52a0\u7ae0(\u7b2c\u4e8c\u6b65)", "(^\\S*\u7ae0) (\u7ae0(?!\u9c7c)|\u8282(?!\u76ee|\u65e5)|\u56de(?!\u5408|\u5bb6|\u53bb)|\u5377|\u96c6(?!\u5408|\u4e2d)|\u90e8(?!\u5206|\u961f|\u957f|\u95e8|\u9996|\u843d)|\u8bdd)"},
            {"4 \u52a0\u7b2c(\u7b2c\u4e8c\u6b65)", "\u7b2c(?=\u7b2c.*(\u7ae0(?!\u9c7c)|\u8282(?!\u76ee|\u65e5)|\u56de(?!\u5408|\u5bb6|\u53bb)|\u5377|\u96c6(?!\u5408|\u4e2d)|\u90e8(?!\u5206|\u961f|\u957f|\u95e8|\u9996|\u843d)|\u8bdd))"},
            {"7 \u52a0\u7ae0(\u7b2c\u4e09\u6b65)", "(^\u7b2c\\S*)(\u7ae0)([\u25cb\u3007\u96f6\u58f9\u8d30\u53c1\u8086\u4f0d\u9646\u67d2\u634c\u7396\u62fe\u4f70\u4edf\u4e00\u4e8c\u4e24\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e\u5343\u4e07(a-z)(A-Z)\\d]+)(\u7ae0)"},
            {"12 \u7b2cXXX\u7ae0 XXX(\u89c4\u8303\u7ae0\u8282)", "(^\u7b2c[\u25cb\u3007\u96f6\u58f9\u8d30\u53c1\u8086\u4f0d\u9646\u67d2\u634c\u7396\u62fe\u4f70\u4edf\u4e00\u4e8c\u4e24\u4e09\u56db\u4e94\u516d\u4e03\u516b\u4e5d\u5341\u767e\u5343\u4e07(a-z)(A-Z)\\d]+)(\u7ae0(?!\u9c7c)|\u8282(?!\u76ee|\u65e5)|\u56de(?!\u5408|\u5bb6|\u53bb)|\u5377|\u96c6(?!\u5408|\u4e2d)|\u90e8(?!\u5206|\u961f|\u957f|\u95e8|\u9996|\u843d)|\u8bdd)([ :\uff1a\\-.\u3001\uff5e\uff0c]*)(\\S*)"},
            {"\u2467 js\u6807\u9898\u4e2d\u6570\u5b57\u8f6c\u4e2d\u6587(\u53ef\u9009)", "(?<!^\u7b2c\\d{0,10})\\d+(?!\\d*\u7ae0 )"},
    };

    private static final Set<String> KEYS = new HashSet<String>();

    static {
        for (String[] pair : TITLE_ONLY_BLOCKLIST) {
            KEYS.add(key(pair[0], pair[1]));
        }
    }

    private static String key(String name, String pattern) {
        return (name == null ? "" : name) + "\u0000" + (pattern == null ? "" : pattern);
    }

    /** 名单条数（自测用）。 */
    public static int blocklistSize() {
        return TITLE_ONLY_BLOCKLIST.length;
    }

    /** 该存量规则是否命中标题专用名单（name 与 pattern 须同时精确相等）。 */
    public static boolean isTitleOnly(ReplaceRule r) {
        return r != null && KEYS.contains(key(r.name, r.pattern));
    }

    /** 从全部存量规则中筛出待剔除的标题专用规则（保持原顺序）；无命中返回空列表。 */
    public static List<ReplaceRule> filterTitleOnly(List<ReplaceRule> all) {
        List<ReplaceRule> out = new ArrayList<ReplaceRule>();
        if (all != null) {
            for (ReplaceRule r : all) {
                if (isTitleOnly(r)) {
                    out.add(r);
                }
            }
        }
        return out;
    }
}
