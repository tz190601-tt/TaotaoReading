package com.taotao.reading.data;

/**
 * 章节模型。本地 TXT 章节用 startOffset/endOffset 定位正文（字符偏移，左闭右开），
 * url 为 null；在线章节用 url 拉取正文，偏移字段为 0。
 */
public class Chapter {

    public long bookId;
    /** 章节序号（从 0 开始）。 */
    public int index;
    public String title;
    /** 在线章节的正文页 URL；本地章节为 null。 */
    public String url;
    public int startOffset;
    public int endOffset;

    public Chapter() {
    }
}
