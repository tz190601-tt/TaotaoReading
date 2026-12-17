package com.taotao.wanxiang.source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

public final class BackupSourcePicker {

    public static final int MAX_BACKUPS = 2;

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
