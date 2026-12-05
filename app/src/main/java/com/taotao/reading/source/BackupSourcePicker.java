package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 多源交叉校验的备用源选取（纯逻辑，v1.6.0）。
 *
 * <p>口径：从已启用书源中排除主源，最多取 {@link #MAX_BACKUPS} 个。
 * 独立性优先——与主源同家族的排后（家族 = 书源名去掉尾部数字，如
 * 「笔趣阁132」「笔趣阁71」同属笔趣阁系，文本常出自同一上游，互比
 * 等于没比）；免登录组（分组名含「免登录」）优先；其余按传入顺序
 * （调用方按书源列表顺序赋 order，即导入时的 customOrder 顺序）。</p>
 */
public final class BackupSourcePicker {

    public static final int MAX_BACKUPS = 2;

    /** 选取输入：书源名 / 标识 URL / 分组名 / 顺序号。 */
    public static final class SourceInfo {
        public final String name;
        public final String url;
        public final String group;
        public final int order;

        public SourceInfo(String name, String url, String group, int order) {
            this.name = name;
            this.url = url;
            this.group = group;
            this.order = order;
        }
    }

    private BackupSourcePicker() {
    }

    /** 家族键：书源名去掉尾部数字（半角/全角）与空白后的部分。 */
    static String familyKey(String name) {
        if (name == null) {
            return "";
        }
        String s = name.trim();
        int end = s.length();
        while (end > 0) {
            char c = s.charAt(end - 1);
            if ((c >= '0' && c <= '9') || (c >= '０' && c <= '９')
                    || Character.isWhitespace(c)) {
                end--;
            } else {
                break;
            }
        }
        return s.substring(0, end);
    }

    /** 同家族：家族键相等或互为前缀（键长 <2 不判家族，避免单字误判）。 */
    static boolean sameFamily(String a, String b) {
        String fa = familyKey(a);
        String fb = familyKey(b);
        if (fa.length() < 2 || fb.length() < 2) {
            return false;
        }
        return fa.equals(fb) || fa.startsWith(fb) || fb.startsWith(fa);
    }

    static boolean noLoginGroup(String group) {
        return group != null && group.contains("免登录");
    }

    /**
     * @param enabled 全部已启用书源（含主源，按列表顺序）
     * @return 选出的备用源（0–2 个，已按优先级排序）
     */
    public static List<SourceInfo> pick(List<SourceInfo> enabled,
                                        final String mainName, String mainUrl) {
        List<SourceInfo> pool = new ArrayList<SourceInfo>();
        if (enabled != null) {
            for (SourceInfo s : enabled) {
                if (s == null || s.url == null) {
                    continue;
                }
                if (mainUrl != null && mainUrl.equals(s.url)) {
                    continue;
                }
                pool.add(s);
            }
        }
        Collections.sort(pool, new Comparator<SourceInfo>() {
            @Override
            public int compare(SourceInfo a, SourceInfo b) {
                int fa = sameFamily(a.name, mainName) ? 1 : 0;
                int fb = sameFamily(b.name, mainName) ? 1 : 0;
                if (fa != fb) {
                    return fa - fb;
                }
                int na = noLoginGroup(a.group) ? 0 : 1;
                int nb = noLoginGroup(b.group) ? 0 : 1;
                if (na != nb) {
                    return na - nb;
                }
                return a.order - b.order;
            }
        });
        if (pool.size() > MAX_BACKUPS) {
            return new ArrayList<SourceInfo>(pool.subList(0, MAX_BACKUPS));
        }
        return pool;
    }
}
