package com.taotao.wanxiang.util;

import com.taotao.wanxiang.data.ReplaceRule;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class BuiltinCleanupRules {

    private BuiltinCleanupRules() {
    }

    private static final String[][] BUILTIN = {
            {"\ud83e\uddf9\u6b8b\u7559\u811a\u624b\u67b6\u6e05\u9664", "\ud83c\udd71\uff1f\uff01\uff1a?[^\ud83c\udd70\ud83c\udd71]{0,200}\ud83c\udd71\\S{0,3}\ud83c\udd70[^\\n\ud83c\udd70\ud83c\udd71]{0,200}\ud83c\udd70\\S{0,3}"},
            {"\ud83e\uddf9\u5b64\u513f\u788e\u7247\u6e05\u9664\u00b7\u524d\u7f6e", "\ud83c\udd70[^\\n\ud83c\udd70\ud83c\udd71]{0,40}?(?=\ud83c\udd71)"},
            {"\ud83e\uddf9\u5b64\u513f\u788e\u7247\u6e05\u9664\u00b7\u843d\u5355", "\ud83c\udd70[^\\n\ud83c\udd70\ud83c\udd71]{1,40}?(?=[\uff0c\u3002\uff01\uff1f\uff1b\uff1a\u3001\\s]|$)"},
            {"\ud83e\uddf9\u6c64\u9762\u7b7e\u540d\u6e05\u9664", "\u8865\u5feb\u51cc\u4e07\u516b\u4e5d\u52c3\u52c3\u6ce2\u63d2\u6f6e\u6210\u4eba\u5e8a\u6d1e\u9f9f\u56fd\u519b\u9ec4\u6fc0[^\ud83c\udd70\ud83c\udd71]{80,120}\u6db2\u4f53\u6027\u5668uc"},
            {"\ud83e\uddf9\u6b8b\u7559\u6807\u8bb0\u6e05\u9664", "[\ud83c\udd70\ud83c\udd71]"},
            {"\ud83e\uddf9\u661f\u53f7\u4e71\u7801\u6bb5\u6e05\u9664", "[\\*\u26b9\uff0a](?=[^\\*\u26b9\uff0a\\n]{0,40}?[\\u4e00-\\u9fa5][^\\*\u26b9\uff0a\\n]{0,40}?[\\u4e00-\\u9fa5])[^\\*\u26b9\uff0a\\n]{2,40}?[\\*\u26b9\uff0a]"}
    };

    public static int builtinSize() {
        return BUILTIN.length;
    }

    public static List<ReplaceRule> builtinRules() {
        List<ReplaceRule> out = new ArrayList<ReplaceRule>();
        for (String[] pair : BUILTIN) {
            ReplaceRule r = new ReplaceRule();
            r.name = pair[0];
            r.pattern = pair[1];
            r.replacement = "";
            r.enabled = true;
            r.group = "内容清理";
            out.add(r);
        }
        return out;
    }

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
