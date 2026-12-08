package com.taotao.reading.util;

import com.taotao.reading.data.ReplaceRule;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * v1.7.0 内置兜底净化规则播种（纯 JVM）：把 2026-12-04 为《活着》汤面事件做的
 * 6 条「🧹」兜底规则（残留脚手架/孤儿碎片/汤面签名/残留标记/星号乱码段清除）
 * 直接内置进 App，升级时自动补齐，不再依赖用户手动导入规则包。
 *
 * <p>规则定义与当时交付的 taotao-rules-cleanup.json（id 2001–2005）+
 * taotao-rules-cleanup2.json（id 2006）逐字节一致，replacement 恒为空串、
 * enabled=true。它们以 🅰/🅱 标记、汤面签名、星号包裹段为锚点，
 * 正常文本零误伤（桌面已实测，见 BuiltinCleanupRulesTest 的功能用例）。</p>
 *
 * <p>应用顺序：replace_rules 表无 order 列，引擎（ReplaceDao.listAll /
 * enabledRules）按 id 升序应用，id 为 AUTOINCREMENT。播种走追加插入，
 * 新行 id 必大于全部存量行，故这 6 条天然排在播种时已有用户规则之后
 * 兜底——与当初规则包用 order 9001–9006 保证「最后执行」的语义等价。</p>
 *
 * <p>判重口径（v2.2.1 起）：与全套内置规则包 {@link BuiltinRulePack}
 * 统一为 (name, pattern) 组合——同组合（哪怕已禁用）即视为已有，
 * 不重复插、不改其状态；同名但 pattern 不同的视为另一条（主包里
 * 15 组重名规则正是靠 pattern 区分）。本包 6 条与主包 id 2001–2006
 * 逐条 (name, pattern) 相同，主包播种后本包恒补 0 条；用户在规则
 * 管理页可见、可禁用、可删除这 6 条。播种本身幂等（缺谁补谁），
 * 调用方另有 SharedPreferences 一次性标记，标记只在实际补齐后才
 * 置位，失败下次启动重试不会重复。</p>
 */
public final class BuiltinCleanupRules {

    private BuiltinCleanupRules() {
    }

    /** 内置 6 条（name, pattern），顺序即播种/应用顺序（对应原 order 9001–9006）。 */
    private static final String[][] BUILTIN = {
            {"\ud83e\uddf9\u6b8b\u7559\u811a\u624b\u67b6\u6e05\u9664", "\ud83c\udd71\uff1f\uff01\uff1a?[^\ud83c\udd70\ud83c\udd71]{0,200}\ud83c\udd71\\S{0,3}\ud83c\udd70[^\\n\ud83c\udd70\ud83c\udd71]{0,200}\ud83c\udd70\\S{0,3}"},
            {"\ud83e\uddf9\u5b64\u513f\u788e\u7247\u6e05\u9664\u00b7\u524d\u7f6e", "\ud83c\udd70[^\\n\ud83c\udd70\ud83c\udd71]{0,40}?(?=\ud83c\udd71)"},
            {"\ud83e\uddf9\u5b64\u513f\u788e\u7247\u6e05\u9664\u00b7\u843d\u5355", "\ud83c\udd70[^\\n\ud83c\udd70\ud83c\udd71]{1,40}?(?=[\uff0c\u3002\uff01\uff1f\uff1b\uff1a\u3001\\s]|$)"},
            {"\ud83e\uddf9\u6c64\u9762\u7b7e\u540d\u6e05\u9664", "\u8865\u5feb\u51cc\u4e07\u516b\u4e5d\u52c3\u52c3\u6ce2\u63d2\u6f6e\u6210\u4eba\u5e8a\u6d1e\u9f9f\u56fd\u519b\u9ec4\u6fc0[^\ud83c\udd70\ud83c\udd71]{80,120}\u6db2\u4f53\u6027\u5668uc"},
            {"\ud83e\uddf9\u6b8b\u7559\u6807\u8bb0\u6e05\u9664", "[\ud83c\udd70\ud83c\udd71]"},
            {"\ud83e\uddf9\u661f\u53f7\u4e71\u7801\u6bb5\u6e05\u9664", "[\\*\u26b9\uff0a](?=[^\\*\u26b9\uff0a\\n]{0,40}?[\\u4e00-\\u9fa5][^\\*\u26b9\uff0a\\n]{0,40}?[\\u4e00-\\u9fa5])[^\\*\u26b9\uff0a\\n]{2,40}?[\\*\u26b9\uff0a]"}
    };

    /** 内置条数（自测用）。 */
    public static int builtinSize() {
        return BUILTIN.length;
    }

    /** 6 条内置规则的新实例（replacement=""、enabled=true，id 未赋值）。 */
    public static List<ReplaceRule> builtinRules() {
        List<ReplaceRule> out = new ArrayList<ReplaceRule>();
        for (String[] pair : BUILTIN) {
            ReplaceRule r = new ReplaceRule();
            r.name = pair[0];
            r.pattern = pair[1];
            r.replacement = "";
            r.enabled = true;
            out.add(r);
        }
        return out;
    }

    /**
     * 给定现有规则集合，按 (name, pattern) 组合算出缺失的待播种列表
     * （保持内置顺序）；已有同组合（不论启用状态）即视为已播种。null 安全。
     */
    public static List<ReplaceRule> missingFrom(List<ReplaceRule> existing) {
        Set<String> keys = new HashSet<String>();
        if (existing != null) {
            for (ReplaceRule r : existing) {
                if (r != null) {
                    keys.add(keyOf(r.name, r.pattern));
                }
            }
        }
        List<ReplaceRule> out = new ArrayList<ReplaceRule>();
        for (ReplaceRule r : builtinRules()) {
            if (!keys.contains(keyOf(r.name, r.pattern))) {
                out.add(r);
            }
        }
        return out;
    }

    private static String keyOf(String name, String pattern) {
        return (name == null ? "" : name) + '' + (pattern == null ? "" : pattern);
    }
}
