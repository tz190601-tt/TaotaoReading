package com.taotao.wanxiang.video;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CmsXmlParser {

    private static final int MAX_INPUT = 8 * 1024 * 1024;
    private static final int MAX_DEPTH = 32;
    private static final int MAX_NODES = 200000;

    static class Node {
        String name = "";
        final Map<String, String> attrs = new LinkedHashMap<>();
        final StringBuilder text = new StringBuilder();
        final List<Node> children = new ArrayList<>();

        String childText(String childName) {
            for (Node c : children) {
                if (c.name.equals(childName)) {
                    return c.text.toString().trim();
                }
            }
            return "";
        }

        Node child(String childName) {
            for (Node c : children) {
                if (c.name.equals(childName)) {
                    return c;
                }
            }
            return null;
        }
    }

    private CmsXmlParser() {
    }

    public static CmsResult parse(String body) throws VideoException {
        Node root = parseTree(body);
        CmsResult result = new CmsResult();
        Node listNode = findFirst(root, "list");
        if (listNode != null) {
            result.page = CmsJsonParser.parseInt(listNode.attrs.getOrDefault("page", "1"), 1);
            result.pageCount = CmsJsonParser.parseInt(
                    listNode.attrs.getOrDefault("pagecount", "1"), 1);
            result.total = CmsJsonParser.parseLong(
                    listNode.attrs.getOrDefault("recordcount", "0"), 0);
            for (Node v : listNode.children) {
                if (!v.name.equals("video")) {
                    continue;
                }
                VodItem item = parseVideo(v);
                if (!item.id.isEmpty() || !item.name.isEmpty()) {
                    result.items.add(item);
                }
            }
        }
        Node classNode = findFirst(root, "class");
        if (classNode != null) {
            for (Node ty : classNode.children) {
                if (!ty.name.equals("ty")) {
                    continue;
                }
                String id = ty.attrs.getOrDefault("id", "");
                if (id.isEmpty()) {
                    continue;
                }
                result.categories.add(new CmsCategory(id, "0", ty.text.toString().trim()));
            }
        }
        if (listNode == null && classNode == null) {
            throw new VideoException(VideoException.Kind.PARSE, "XML 缺少 list/class 节点");
        }
        return result;
    }

    static VodItem parseVideo(Node v) {
        VodItem item = new VodItem();
        item.id = v.childText("id");
        item.name = v.childText("name");
        item.pic = v.childText("pic");
        item.remarks = v.childText("note");
        item.year = v.childText("year");
        item.area = v.childText("area");
        item.lang = v.childText("lang");
        item.actor = v.childText("actor");
        item.director = v.childText("director");
        item.content = v.childText("des");
        item.typeId = v.childText("tid");
        item.typeName = v.childText("type");
        Node dl = v.child("dl");
        if (dl != null) {
            for (Node dd : dl.children) {
                if (!dd.name.equals("dd")) {
                    continue;
                }
                String flag = dd.attrs.getOrDefault("flag", "");
                String episodes = dd.text.toString().trim();
                if (!episodes.isEmpty()) {
                    item.rawLines.add(new VodItem.RawLine(flag, episodes));
                }
            }
        }
        if (item.rawLines.isEmpty()) {
            String dt = v.childText("dt");
            if (!dt.isEmpty()) {
                item.playFrom = dt;
            }
        }
        return item;
    }

    private static Node findFirst(Node node, String name) {
        if (node == null) {
            return null;
        }
        if (node.name.equals(name)) {
            return node;
        }
        for (Node c : node.children) {
            Node found = findFirst(c, name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    static Node parseTree(String body) throws VideoException {
        if (body == null || body.isEmpty()) {
            throw new VideoException(VideoException.Kind.PARSE, "XML 为空");
        }
        if (body.length() > MAX_INPUT) {
            throw new VideoException(VideoException.Kind.PARSE, "XML 过大");
        }
        Node root = new Node();
        root.name = "#root";
        Deque<Node> stack = new ArrayDeque<>();
        stack.push(root);
        int nodes = 0;
        int i = 0;
        int len = body.length();
        while (i < len) {
            int lt = body.indexOf('<', i);
            if (lt < 0) {
                appendText(stack.peek(), decodeEntities(body.substring(i)));
                break;
            }
            if (lt > i) {
                appendText(stack.peek(), decodeEntities(body.substring(i, lt)));
            }
            if (body.startsWith("<!--", lt)) {
                int end = body.indexOf("-->", lt + 4);
                if (end < 0) {
                    break;
                }
                i = end + 3;
                continue;
            }
            if (body.startsWith("<![CDATA[", lt)) {
                int end = body.indexOf("]]>", lt + 9);
                if (end < 0) {
                    throw new VideoException(VideoException.Kind.PARSE, "CDATA 未闭合");
                }
                appendText(stack.peek(), body.substring(lt + 9, end));
                i = end + 3;
                continue;
            }
            if (body.startsWith("<?", lt)) {
                int end = body.indexOf("?>", lt + 2);
                if (end < 0) {
                    break;
                }
                i = end + 2;
                continue;
            }
            if (body.startsWith("<!", lt)) {
                int end = body.indexOf('>', lt + 2);
                if (end < 0) {
                    break;
                }
                i = end + 1;
                continue;
            }
            int gt = findTagEnd(body, lt);
            if (gt < 0) {
                throw new VideoException(VideoException.Kind.PARSE, "标签未闭合");
            }
            String inside = body.substring(lt + 1, gt).trim();
            i = gt + 1;
            if (inside.isEmpty()) {
                continue;
            }
            if (inside.startsWith("/")) {
                String closeName = inside.substring(1).trim().split("\\s+")[0];
                while (stack.size() > 1) {
                    Node top = stack.pop();
                    if (top.name.equals(closeName)) {
                        break;
                    }
                }
                continue;
            }
            boolean selfClosing = inside.endsWith("/");
            if (selfClosing) {
                inside = inside.substring(0, inside.length() - 1).trim();
            }
            Node node = new Node();
            int sp = firstSpace(inside);
            if (sp < 0) {
                node.name = inside;
            } else {
                node.name = inside.substring(0, sp);
                parseAttrs(inside.substring(sp + 1), node.attrs);
            }
            if (++nodes > MAX_NODES) {
                throw new VideoException(VideoException.Kind.PARSE, "XML 节点过多");
            }
            stack.peek().children.add(node);
            if (!selfClosing) {
                if (stack.size() > MAX_DEPTH) {
                    throw new VideoException(VideoException.Kind.PARSE, "XML 嵌套过深");
                }
                stack.push(node);
            }
        }
        return root;
    }

    private static void appendText(Node node, String text) {
        if (node != null && text != null && !text.isEmpty()) {
            node.text.append(text);
        }
    }

    private static int findTagEnd(String s, int lt) {
        char quote = 0;
        for (int i = lt + 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                return i;
            }
        }
        return -1;
    }

    private static int firstSpace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) {
                return i;
            }
        }
        return -1;
    }

    static void parseAttrs(String s, Map<String, String> out) {
        int i = 0;
        int len = s.length();
        while (i < len) {
            while (i < len && Character.isWhitespace(s.charAt(i))) {
                i++;
            }
            if (i >= len) {
                break;
            }
            int eq = s.indexOf('=', i);
            if (eq < 0) {
                break;
            }
            String name = s.substring(i, eq).trim();
            i = eq + 1;
            while (i < len && Character.isWhitespace(s.charAt(i))) {
                i++;
            }
            String value;
            if (i < len && (s.charAt(i) == '"' || s.charAt(i) == '\'')) {
                char q = s.charAt(i);
                int end = s.indexOf(q, i + 1);
                if (end < 0) {
                    end = len;
                }
                value = s.substring(i + 1, end);
                i = Math.min(end + 1, len);
            } else {
                int end = i;
                while (end < len && !Character.isWhitespace(s.charAt(end))) {
                    end++;
                }
                value = s.substring(i, end);
                i = end;
            }
            if (!name.isEmpty()) {
                out.put(name, decodeEntities(value));
            }
        }
    }

    static String decodeEntities(String s) {
        if (s == null || s.indexOf('&') < 0) {
            return s == null ? "" : s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            int amp = s.indexOf('&', i);
            if (amp < 0) {
                sb.append(s, i, s.length());
                break;
            }
            sb.append(s, i, amp);
            int semi = s.indexOf(';', amp);
            if (semi < 0 || semi - amp > 12) {
                sb.append('&');
                i = amp + 1;
                continue;
            }
            String ent = s.substring(amp + 1, semi);
            String decoded = decodeEntity(ent);
            if (decoded == null) {
                sb.append(s, amp, semi + 1);
            } else {
                sb.append(decoded);
            }
            i = semi + 1;
        }
        return sb.toString();
    }

    private static String decodeEntity(String ent) {
        switch (ent) {
            case "amp":
                return "&";
            case "lt":
                return "<";
            case "gt":
                return ">";
            case "quot":
                return "\"";
            case "apos":
                return "'";
            case "nbsp":
                return " ";
            default:
                break;
        }
        try {
            if (ent.startsWith("#x") || ent.startsWith("#X")) {
                int cp = Integer.parseInt(ent.substring(2), 16);
                return new String(Character.toChars(cp));
            }
            if (ent.startsWith("#")) {
                int cp = Integer.parseInt(ent.substring(1));
                return new String(Character.toChars(cp));
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }
}
