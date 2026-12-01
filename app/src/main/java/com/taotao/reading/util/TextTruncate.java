package com.taotao.reading.util;

/**
 * 显示层字符串截断工具：按固定长度截断并加省略号时保证不切断代理对。
 *
 * 按 UTF-16 码元硬截断（如 substring(0, 60)）可能正好落在表情等
 * 增补平面字符的高/低代理之间，产生孤立高代理——列表行渲染成坏字形，
 * uiautomator / 无障碍读取时还会抛 Bad surrogate pair。本工具在截断点
 * 落在高代理上时回退一位，宁可少显示一个码元也不产出孤代理。
 */
public final class TextTruncate {

    private TextTruncate() {
    }

    /**
     * 超过 maxLength（UTF-16 码元数）则截断并追加「…」；截断点代理安全。
     * null 返回空串；未超长原样返回（不加省略号）。
     */
    public static String ellipsize(String s, int maxLength) {
        if (s == null) return "";
        if (maxLength < 0) maxLength = 0;
        if (s.length() <= maxLength) return s;
        int end = maxLength;
        if (end > 0 && Character.isHighSurrogate(s.charAt(end - 1))) {
            // 第 end-1 位是高代理而其配对的低代理已被切掉，回退一位整对丢弃
            end--;
        }
        return s.substring(0, end) + "…";
    }
}
