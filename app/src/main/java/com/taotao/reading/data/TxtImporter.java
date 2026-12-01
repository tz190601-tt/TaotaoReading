package com.taotao.reading.data;

import android.content.Context;
import android.net.Uri;

import com.taotao.reading.reader.ChapterSplitter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 本地 TXT 导入：读取 Uri 全部字节 → 探测编码解码 → 落盘为 UTF-8 文本 →
 * 拆分章节 → 写入数据库。任何一步失败都会清理已插入的书行与已写文件后抛异常。
 *
 * 本方法做大量 IO，请在后台线程调用。
 */
public final class TxtImporter {

    /**
     * 文件大小上限 50MB。导入全程要同时持有原始字节、解码 String 与 UTF-8 输出
     * 多份副本（峰值约为文件大小的 3–4 倍），上限须与安卓应用堆（常 256–512MB）匹配，
     * 200MB 级文件在解码/落盘阶段必然 OOM。
     */
    private static final long MAX_BYTES = 50L * 1024 * 1024;

    private TxtImporter() {
    }

    /**
     * 导入一个 TXT 文件 Uri。
     *
     * @param displayName 文件显示名（含扩展名），书名取去扩展名后的部分
     * @return 导入完成的 Book（已回填 id、localPath、totalChapters 等）
     */
    public static Book importUri(Context ctx, Uri uri, String displayName) throws Exception {
        Context app = ctx.getApplicationContext();

        // 1) 读取全部字节（带大小上限）
        byte[] bytes = readAll(app, uri);

        // 2) 编码探测并解码
        Decoded decoded = decode(bytes);
        String text = decoded.text.replace("\r\n", "\n").replace("\r", "\n");

        // 3) 先插入占位书拿到 id
        BookDao dao = new BookDao(app);
        Book book = new Book();
        book.name = stripExtension(displayName);
        book.type = 0;
        book.charset = decoded.charsetName;
        long now = System.currentTimeMillis();
        book.addTime = now;
        book.lastReadTime = now;
        long id = dao.insert(book);
        if (id <= 0) {
            throw new Exception("插入书籍记录失败");
        }
        book.id = id;

        File outFile = null;
        try {
            // 4) 解码后文本以 UTF-8 写入 files/books/book_<id>.txt
            File dir = new File(app.getFilesDir(), "books");
            if (!dir.exists() && !dir.mkdirs()) {
                throw new Exception("无法创建书籍目录: " + dir);
            }
            outFile = new File(dir, "book_" + id + ".txt");
            FileOutputStream fos = new FileOutputStream(outFile);
            try {
                fos.write(text.getBytes(StandardCharsets.UTF_8));
                fos.flush();
            } finally {
                fos.close();
            }

            // 5) 拆分章节并保存
            List<ChapterSplitter.Part> parts = ChapterSplitter.split(text);
            List<Chapter> chapters = new ArrayList<Chapter>();
            if (parts != null) {
                for (int i = 0; i < parts.size(); i++) {
                    ChapterSplitter.Part p = parts.get(i);
                    Chapter ch = new Chapter();
                    ch.bookId = id;
                    ch.index = i;
                    ch.title = p.title;
                    ch.url = null;
                    ch.startOffset = p.start;
                    ch.endOffset = p.end;
                    chapters.add(ch);
                }
            }
            dao.saveChapters(id, chapters);

            // 6) 回填书籍信息
            book.localPath = outFile.getAbsolutePath();
            book.totalChapters = chapters.size();
            if (!chapters.isEmpty()) {
                book.lastChapterTitle = chapters.get(0).title;
            }
            book.addTime = now;
            book.lastReadTime = System.currentTimeMillis();
            dao.update(book);
            return book;
        } catch (Exception e) {
            // 回滚：删章节与书行、删已写文件
            try {
                dao.delete(id);
            } catch (Exception ignored) {
                // 回滚失败也继续抛原异常
            }
            if (outFile != null && outFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
            }
            throw e;
        }
    }

    // ------------------------------------------------------------------ 内部

    private static byte[] readAll(Context ctx, Uri uri) throws Exception {
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) {
            throw new Exception("无法打开文件: " + uri);
        }
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_BYTES) {
                    throw new Exception("文件过大，超过 50MB 上限");
                }
                baos.write(buf, 0, n);
            }
            return baos.toByteArray();
        } finally {
            in.close();
        }
    }

    private static class Decoded {
        String text;
        /** 探测到的源编码名：UTF-8 / UTF-16LE / UTF-16BE / GBK。 */
        String charsetName;
    }

    /**
     * 编码探测顺序：BOM（UTF-8 / UTF-16LE / UTF-16BE）→ 严格 UTF-8 解码
     * （CharsetDecoder REPORT 模式，失败回退）→ GBK 解码。
     */
    private static Decoded decode(byte[] bytes) throws Exception {
        Decoded d = new Decoded();
        if (bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB
                && (bytes[2] & 0xFF) == 0xBF) {
            d.charsetName = "UTF-8";
            d.text = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
            return d;
        }
        if (bytes.length >= 2
                && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            d.charsetName = "UTF-16LE";
            d.text = new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
            return d;
        }
        if (bytes.length >= 2
                && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            d.charsetName = "UTF-16BE";
            d.text = new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
            return d;
        }
        // 严格 UTF-8：任一非法字节即判定失败
        try {
            d.text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            d.charsetName = "UTF-8";
            return d;
        } catch (CharacterCodingException e) {
            // 不是合法 UTF-8，回退 GBK
        }
        // GBK 同样严格解码：宽容解码对任意字节都不报错，二进制/其他编码文件
        // 会被静默导入成乱码书；严格失败则明确报错让用户知道文件不可用。
        try {
            d.text = Charset.forName("GBK").newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            d.charsetName = "GBK";
            return d;
        } catch (CharacterCodingException e) {
            throw new Exception("无法识别文件编码（仅支持 UTF-8 / UTF-16 / GBK 文本）");
        }
    }

    /** 去掉文件名扩展名（最后一个 '.' 之后的部分）；无扩展名或为空时给默认名。 */
    private static String stripExtension(String displayName) {
        if (displayName == null || displayName.trim().length() == 0) {
            return "未命名书籍";
        }
        String name = displayName.trim();
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        return name.length() == 0 ? "未命名书籍" : name;
    }
}
