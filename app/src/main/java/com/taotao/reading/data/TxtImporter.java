package com.taotao.reading.data;

import android.content.Context;
import android.net.Uri;

import com.taotao.reading.reader.ChapterSplitter;
import com.taotao.reading.util.IoFiles;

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

public final class TxtImporter {

    private static final long MAX_BYTES = 50L * 1024 * 1024;

    private TxtImporter() {
    }

    public static final int KIND_TXT = 0;
    public static final int KIND_EPUB = 1;
    public static final int KIND_UNKNOWN = 2;

    public static int sniffKind(byte[] head, String displayName, String mimeType) {
        if (head == null || head.length == 0) {

            return isEpubName(displayName) || isEpubMime(mimeType)
                    ? KIND_EPUB : KIND_TXT;
        }
        if (head.length >= 4 && head[0] == 'P' && head[1] == 'K'
                && (head[2] == 3 || head[2] == 5 || head[2] == 7)) {
            return containsAscii(head, "application/epub+zip")
                    ? KIND_EPUB : KIND_UNKNOWN;
        }
        if (startsWithAscii(head, "%PDF")
                || startsWithBytes(head, new byte[]{(byte) 0x89, 'P', 'N', 'G'})
                || startsWithBytes(head, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF})
                || startsWithAscii(head, "GIF8")
                || startsWithBytes(head, new byte[]{0x7F, 'E', 'L', 'F'})
                || startsWithAscii(head, "Rar!")
                || startsWithBytes(head, new byte[]{0x1F, (byte) 0x8B})) {
            return KIND_UNKNOWN;
        }
        boolean utf16 = head.length >= 2
                && (((head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xFE)
                || ((head[0] & 0xFF) == 0xFE && (head[1] & 0xFF) == 0xFF));
        if (!utf16) {
            int n = Math.min(head.length, 4096);
            for (int i = 0; i < n; i++) {
                if (head[i] == 0) {
                    return KIND_UNKNOWN;
                }
            }
        }
        return KIND_TXT;
    }

    private static boolean isEpubName(String name) {
        return name != null && name.toLowerCase(java.util.Locale.ROOT).endsWith(".epub");
    }

    private static boolean isEpubMime(String mime) {
        return mime != null && mime.toLowerCase(java.util.Locale.ROOT)
                .contains("application/epub");
    }

    private static boolean startsWithAscii(byte[] head, String prefix) {
        if (head.length < prefix.length()) return false;
        for (int i = 0; i < prefix.length(); i++) {
            if (head[i] != (byte) prefix.charAt(i)) return false;
        }
        return true;
    }

    private static boolean startsWithBytes(byte[] head, byte[] prefix) {
        if (head.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if (head[i] != prefix[i]) return false;
        }
        return true;
    }

    private static boolean containsAscii(byte[] head, String needle) {
        int n = Math.min(head.length, 8192);
        outer:
        for (int i = 0; i + needle.length() <= n; i++) {
            for (int j = 0; j < needle.length(); j++) {
                if (head[i + j] != (byte) needle.charAt(j)) continue outer;
            }
            return true;
        }
        return false;
    }

    public static Book importUri(Context ctx, Uri uri, String displayName) throws Exception {
        Context app = ctx.getApplicationContext();

        byte[] bytes = IoFiles.readAllBytes(app, uri, MAX_BYTES);

        Decoded decoded = decode(bytes);
        String text = decoded.text.replace("\r\n", "\n").replace("\r", "\n");
        if (text.trim().isEmpty()) {

            throw new Exception("文件内容为空");
        }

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
            if (!dao.saveChapters(id, chapters)) {

                throw new Exception("保存章节失败");
            }

            book.localPath = outFile.getAbsolutePath();
            book.totalChapters = chapters.size();
            if (!chapters.isEmpty()) {
                book.lastChapterTitle = chapters.get(0).title;
            }
            book.addTime = now;
            book.lastReadTime = System.currentTimeMillis();
            if (!dao.update(book)) {
                throw new Exception("回填书籍信息失败");
            }
            return book;
        } catch (Throwable e) {

            try {
                dao.delete(id);
            } catch (Throwable ignored) {

            }
            if (outFile != null && outFile.exists()) {

                outFile.delete();
            }
            if (e instanceof Error) throw (Error) e;
            throw (Exception) e;
        }
    }

    private static class Decoded {
        String text;

        String charsetName;
    }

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

        try {
            d.text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            d.charsetName = "UTF-8";
            return d;
        } catch (CharacterCodingException e) {

        }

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
