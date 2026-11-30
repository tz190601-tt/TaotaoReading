package com.taotao.reading.data;

/**
 * 书籍模型（书架条目）。type：0=本地 TXT，1=在线书籍。
 * 字段与 books 表一一对应，全部 public 便于各层直接读写。
 */
public class Book {

    public long id;
    public String name;
    public String author;
    public String intro;
    public String coverUrl;
    /** 本地 TXT 文件路径（type=0 时有效）。 */
    public String localPath;
    /** 本地文件原始编码（如 UTF-8/GBK），在线书籍可为空。 */
    public String charset;
    /** 所属书源的 bookSourceUrl（在线书籍）。 */
    public String sourceUrl;
    /** 书籍详情页 URL（在线书籍）。 */
    public String bookUrl;
    /** 目录页 URL（在线书籍）。 */
    public String tocUrl;
    public String lastChapterTitle;
    public int totalChapters;
    public int lastChapterIndex;
    /** 当前章节内的阅读偏移（字符偏移）。 */
    public int lastReadOffset;
    /** 0=本地 TXT，1=在线。 */
    public int type;
    public long lastReadTime;
    public long addTime;

    public Book() {
    }
}
