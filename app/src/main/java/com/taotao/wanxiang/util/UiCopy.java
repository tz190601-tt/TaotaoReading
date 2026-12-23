package com.taotao.wanxiang.util;

public final class UiCopy {

    private UiCopy() {
    }

    public static String fail(String action, Throwable e) {
        return fail(action, FriendlyError.of(e));
    }

    public static String fail(String action, String detail) {
        String act = action == null ? "" : action.trim();
        String head = act.isEmpty() ? "操作失败" : act + "失败";
        if (detail == null) {
            return head + "，请稍后重试";
        }
        String d = detail.trim();
        if (d.isEmpty() || d.equals("未知错误") || d.equals("操作失败，请稍后重试")) {
            return head + "，请稍后重试";
        }
        if (d.startsWith(head)) {
            return d;
        }
        if (d.startsWith("操作失败")) {
            return head + d.substring("操作失败".length());
        }
        return head + "：" + d;
    }

    public static String empty(String noun) {
        return "还没有" + (noun == null ? "内容" : noun.trim());
    }

    public static String noResult(String keyword) {
        String k = keyword == null ? "" : keyword.trim();
        if (k.isEmpty()) {
            return "没有找到相关内容";
        }
        k = TextTruncate.ellipsize(k, 20);
        return "没有找到「" + k + "」，换个关键词试试";
    }
}
