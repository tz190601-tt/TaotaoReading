package com.taotao.wanxiang.video;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
