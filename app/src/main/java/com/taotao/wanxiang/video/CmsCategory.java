package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class CmsCategory {

    public String id = "";
    public String pid = "0";
    public String name = "";
    public final List<CmsCategory> children = new ArrayList<>();

    public CmsCategory() {
    }

    public CmsCategory(String id, String pid, String name) {
        this.id = id == null ? "" : id;
        this.pid = pid == null || pid.isEmpty() ? "0" : pid;
        this.name = name == null ? "" : name;
    }

    public boolean isLeaf() {
        return children.isEmpty();
    }

    public static List<CmsCategory> buildTree(List<CmsCategory> flat) {
        Map<String, CmsCategory> byId = new LinkedHashMap<>();
        for (CmsCategory c : flat) {
            if (c != null && c.id != null && !c.id.isEmpty()) {
                byId.put(c.id, c);
            }
        }
        List<CmsCategory> roots = new ArrayList<>();
        for (CmsCategory c : flat) {
            if (c == null || c.id == null || c.id.isEmpty()) {
                continue;
            }
            String pid = c.pid == null ? "0" : c.pid;
            CmsCategory parent = "0".equals(pid) ? null : byId.get(pid);
            if (parent == null || parent == c) {
                roots.add(c);
            } else {
                parent.children.add(c);
            }
        }
        return roots;
    }

    public static List<CmsCategory> leavesOf(List<CmsCategory> roots) {
        List<CmsCategory> out = new ArrayList<>();
        for (CmsCategory r : roots) {
            collectLeaves(r, out);
        }
        return out;
    }

    private static void collectLeaves(CmsCategory c, List<CmsCategory> out) {
        if (c.children.isEmpty()) {
            out.add(c);
            return;
        }
        for (CmsCategory child : c.children) {
            collectLeaves(child, out);
        }
    }

    static final String[] BLOCKED_KEYWORDS = {
            "伦理", "福利", "成人", "情色", "色情", "写真",
            "美女", "主播", "艳情", "h漫", "18禁", "午夜",
            "三级", "擦边", "里番"
    };

    private static String foldTraditional(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '倫':
                    c = '伦';
                    break;
                case '艷':
                    c = '艳';
                    break;
                case '寫':
                    c = '写';
                    break;
                case '級':
                    c = '级';
                    break;
                case '邊':
                    c = '边';
                    break;
                case '裏':
                    c = '里';
                    break;
                case '論':
                    c = '论';
                    break;
                default:
                    break;
            }
            out.append(c);
        }
        return out.toString();
    }

    public static boolean isBlockedName(String name) {
        if (name == null) {
            return false;
        }
        String s = foldTraditional(name.toLowerCase(Locale.ROOT).replaceAll("\\s+", ""));
        if (s.isEmpty()) {
            return false;
        }
        for (String kw : BLOCKED_KEYWORDS) {
            if (s.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    public static List<CmsCategory> filterBlocked(List<CmsCategory> roots) {
        List<CmsCategory> out = new ArrayList<>();
        if (roots == null) {
            return out;
        }
        for (CmsCategory r : roots) {
            CmsCategory kept = pruneBlocked(r);
            if (kept != null) {
                out.add(kept);
            }
        }
        return out;
    }

    private static CmsCategory pruneBlocked(CmsCategory c) {
        if (c == null || isBlockedName(c.name)) {
            return null;
        }
        CmsCategory copy = new CmsCategory(c.id, c.pid, c.name);
        for (CmsCategory child : c.children) {
            CmsCategory kept = pruneBlocked(child);
            if (kept != null) {
                copy.children.add(kept);
            }
        }
        return copy;
    }

    public static Set<String> blockedIds(List<CmsCategory> roots) {
        Set<String> out = new HashSet<>();
        if (roots == null) {
            return out;
        }
        for (CmsCategory r : roots) {
            collectBlockedIds(r, false, out);
        }
        return out;
    }

    private static void collectBlockedIds(CmsCategory c, boolean ancestorBlocked,
                                          Set<String> out) {
        if (c == null) {
            return;
        }
        boolean blocked = ancestorBlocked || isBlockedName(c.name);
        if (blocked && c.id != null && !c.id.isEmpty()) {
            out.add(c.id);
        }
        for (CmsCategory child : c.children) {
            collectBlockedIds(child, blocked, out);
        }
    }

    public static boolean isBlockedItem(VodItem item, Set<String> blockedIds) {
        if (item == null) {
            return false;
        }
        if (blockedIds != null && item.typeId != null && blockedIds.contains(item.typeId)) {
            return true;
        }
        return isBlockedName(item.typeName);
    }

    public static List<VodItem> filterBlockedItems(List<VodItem> items,
                                                   Set<String> blockedIds) {
        List<VodItem> out = new ArrayList<>();
        if (items == null) {
            return out;
        }
        for (VodItem item : items) {
            if (!isBlockedItem(item, blockedIds)) {
                out.add(item);
            }
        }
        return out;
    }

    public static List<CmsCategory> filterByWhitelist(List<CmsCategory> roots,
                                                      List<String> whitelist) {
        if (whitelist == null || whitelist.isEmpty()) {
            return roots;
        }
        List<CmsCategory> out = new ArrayList<>();
        for (CmsCategory r : roots) {
            CmsCategory kept = filterNode(r, whitelist);
            if (kept != null) {
                out.add(kept);
            }
        }
        return out.isEmpty() ? roots : out;
    }

    private static CmsCategory filterNode(CmsCategory c, List<String> whitelist) {
        boolean selfMatch = whitelist.contains(c.name) || whitelist.contains(c.id);
        List<CmsCategory> keptChildren = new ArrayList<>();
        for (CmsCategory child : c.children) {
            CmsCategory k = filterNode(child, whitelist);
            if (k != null) {
                keptChildren.add(k);
            }
        }
        if (!selfMatch && keptChildren.isEmpty()) {
            return null;
        }
        CmsCategory copy = new CmsCategory(c.id, c.pid, c.name);
        if (selfMatch) {
            copy.children.addAll(c.children);
        } else {
            copy.children.addAll(keptChildren);
        }
        return copy;
    }
}
