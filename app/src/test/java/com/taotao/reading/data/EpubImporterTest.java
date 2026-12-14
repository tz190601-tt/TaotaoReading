package com.taotao.reading.data;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class EpubImporterTest {

    private static int passed = 0;
    private static int failed = 0;

    private static final String CONTAINER_XML =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<container version=\"1.0\" "
                    + "xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">\n"
                    + "  <rootfiles>\n"
                    + "    <rootfile full-path=\"OEBPS/content.opf\" "
                    + "media-type=\"application/oebps-package+xml\"/>\n"
                    + "  </rootfiles>\n"
                    + "</container>\n";

    private static final String OPF =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<package xmlns=\"http://www.idpf.org/2007/opf\" "
                    + "unique-identifier=\"bookid\" version=\"2.0\">\n"
                    + "  <metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\" "
                    + "xmlns:opf=\"http://www.idpf.org/2007/opf\">\n"
                    + "    <dc:title>测试之书</dc:title>\n"
                    + "    <dc:creator>测试作者</dc:creator>\n"
                    + "    <dc:language>zh-CN</dc:language>\n"
                    + "    <dc:identifier id=\"bookid\">urn:uuid:test-001</dc:identifier>\n"
                    + "  </metadata>\n"
                    + "  <manifest>\n"
                    + "    <item id=\"ncx\" href=\"toc.ncx\" "
                    + "media-type=\"application/x-dtbncx+xml\"/>\n"
                    + "    <item id=\"ch1\" href=\"ch1.xhtml\" "
                    + "media-type=\"application/xhtml+xml\"/>\n"
                    + "    <item id=\"ch2\" href=\"ch2.xhtml\" "
                    + "media-type=\"application/xhtml+xml\"/>\n"
                    + "    <item id=\"cover\" href=\"images/cover.jpg\" "
                    + "media-type=\"image/jpeg\" properties=\"cover-image\"/>\n"
                    + "  </manifest>\n"
                    + "  <spine toc=\"ncx\">\n"
                    + "    <itemref idref=\"ch1\"/>\n"
                    + "    <itemref idref=\"ch2\"/>\n"
                    + "  </spine>\n"
                    + "</package>\n";

    private static final String NCX =
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                    + "<ncx xmlns=\"http://www.daisy.org/z3986/2005/ncx/\" version=\"2005-1\">\n"
                    + "  <head></head>\n"
                    + "  <docTitle><text>测试之书</text></docTitle>\n"
                    + "  <navMap>\n"
                    + "    <navPoint id=\"np1\" playOrder=\"1\">\n"
                    + "      <navLabel><text>第一章 起始</text></navLabel>\n"
                    + "      <content src=\"ch1.xhtml\"/>\n"
                    + "    </navPoint>\n"
                    + "    <navPoint id=\"np2\" playOrder=\"2\">\n"
                    + "      <navLabel><text>第二章 转折</text></navLabel>\n"
                    + "      <content src=\"ch2.xhtml\"/>\n"
                    + "    </navPoint>\n"
                    + "  </navMap>\n"
                    + "</ncx>\n";

    private static final String CH1 =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<html xmlns=\"http://www.w3.org/1999/xhtml\">"
                    + "<head><title>不应使用的标题一</title></head>"
                    + "<body><h1>不应使用的标题一</h1>"
                    + "<p>这是第一章的正文内容。</p>"
                    + "<p>第一章第二段。</p>"
                    + "<script>var x = 1;</script>"
                    + "</body></html>";

    private static final String CH2 =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                    + "<html xmlns=\"http://www.w3.org/1999/xhtml\">"
                    + "<head><title>不应使用的标题二</title></head>"
                    + "<body><p>第二章正文开始。</p><br/>"
                    + "<p>换行后的段落。</p></body></html>";

    private static final byte[] FAKE_JPG = new byte[]{
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0,
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,
            (byte) 0xFF, (byte) 0xD9};

    public static void main(String[] args) throws Exception {

        File tmpDir = Files.createTempDirectory("epub-test").toFile();
        File epubFile = new File(tmpDir, "test.epub");
        FileOutputStream fos = new FileOutputStream(epubFile);
        try {
            fos.write(buildEpub(true));
        } finally {
            fos.close();
        }
        byte[] epubBytes = Files.readAllBytes(epubFile.toPath());
        check("临时 EPUB 文件已生成", epubBytes.length > 0);

        EpubImporter.ParsedBook book = null;
        String parseError = null;
        try {
            book = EpubImporter.parse(epubBytes);
        } catch (Exception e) {
            parseError = e.getMessage();
        }
        check("parse 不抛异常" + (parseError == null ? "" : "（实际: " + parseError + "）"),
                book != null);
        if (book != null) {
            checkEq("书名取自 OPF dc:title", "测试之书", book.title);
            checkEq("作者取自 OPF dc:creator", "测试作者", book.author);
            check("章节数为 2", book.chapters.size() == 2);
            if (book.chapters.size() == 2) {
                checkEq("第一章标题取自 NCX", "第一章 起始", book.chapters.get(0).title);
                checkEq("第二章标题取自 NCX", "第二章 转折", book.chapters.get(1).title);
                check("第一章正文包含预期文本",
                        book.chapters.get(0).text.contains("这是第一章的正文内容。"));
                check("第一章正文段落换行",
                        book.chapters.get(0).text.contains("这是第一章的正文内容。\n第一章第二段。"));
                check("第一章正文不含 script 内容",
                        !book.chapters.get(0).text.contains("var x"));
                check("第二章正文包含预期文本",
                        book.chapters.get(1).text.contains("第二章正文开始。"));
            }
            check("coverBytes 非空", book.coverBytes != null && book.coverBytes.length > 0);
            checkEq("封面扩展名", "jpg", book.coverExt);
        }

        EpubImporter.ParsedBook plusBook = EpubImporter.parse(buildPlusEpub());
        check("plus 文件名 EPUB 两章均导入", plusBook.chapters.size() == 2);
        if (plusBook.chapters.size() == 2) {
            check("字面 + 的章节正文可读",
                    plusBook.chapters.get(0).text.contains("这是第一章的正文内容。"));
            check("百分号 %2B 的章节正文可读",
                    plusBook.chapters.get(1).text.contains("第二章正文开始。"));
        }

        byte[] garbage = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05, 0x06, 0x07, 0x08};
        String garbageMsg = catchMessage(garbage);
        check("随机字节抛异常", garbageMsg != null);
        check("随机字节异常带中文原因", garbageMsg != null && garbageMsg.contains("EPUB"));

        String noContainerMsg = catchMessage(buildEpub(false));
        check("缺 container.xml 的 zip 抛异常", noContainerMsg != null);
        check("缺 container 异常原因明确",
                noContainerMsg != null && noContainerMsg.contains("container.xml"));

        epubFile.delete();

        tmpDir.delete();

        System.out.println("==================================");
        System.out.println("PASS: " + passed + "  FAIL: " + failed);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static byte[] buildEpub(boolean withContainer) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(baos);
        try {
            putStored(zos, "mimetype", "application/epub+zip".getBytes(StandardCharsets.UTF_8));
            if (withContainer) {
                put(zos, "META-INF/container.xml", CONTAINER_XML);
            }
            put(zos, "OEBPS/content.opf", OPF);
            put(zos, "OEBPS/toc.ncx", NCX);
            put(zos, "OEBPS/ch1.xhtml", CH1);
            put(zos, "OEBPS/ch2.xhtml", CH2);
            zos.putNextEntry(new ZipEntry("OEBPS/images/cover.jpg"));
            zos.write(FAKE_JPG);
            zos.closeEntry();
        } finally {
            zos.close();
        }
        return baos.toByteArray();
    }

    private static byte[] buildPlusEpub() throws Exception {
        String opf = OPF.replace("ch1.xhtml", "chapter+1.xhtml")
                .replace("ch2.xhtml", "chapter%2B2.xhtml");
        String ncx = NCX.replace("ch1.xhtml", "chapter+1.xhtml")
                .replace("ch2.xhtml", "chapter%2B2.xhtml");
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(baos);
        try {
            putStored(zos, "mimetype", "application/epub+zip".getBytes(StandardCharsets.UTF_8));
            put(zos, "META-INF/container.xml", CONTAINER_XML);
            put(zos, "OEBPS/content.opf", opf);
            put(zos, "OEBPS/toc.ncx", ncx);
            put(zos, "OEBPS/chapter+1.xhtml", CH1);
            put(zos, "OEBPS/chapter+2.xhtml", CH2);
        } finally {
            zos.close();
        }
        return baos.toByteArray();
    }

    private static void put(ZipOutputStream zos, String name, String content) throws Exception {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static void putStored(ZipOutputStream zos, String name, byte[] data) throws Exception {
        ZipEntry e = new ZipEntry(name);
        e.setMethod(ZipEntry.STORED);
        e.setSize(data.length);
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(data);
        e.setCrc(crc.getValue());
        zos.putNextEntry(e);
        zos.write(data);
        zos.closeEntry();
    }

    private static String catchMessage(byte[] bytes) {
        try {
            EpubImporter.parse(bytes);
            return null;
        } catch (Exception e) {
            return e.getMessage() == null ? "" : e.getMessage();
        }
    }

    private static void check(String label, boolean ok) {
        if (ok) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label);
        }
    }

    private static void checkEq(String label, String expected, String actual) {
        boolean ok = expected == null ? actual == null : expected.equals(actual);
        if (ok) {
            passed++;
            System.out.println("[PASS] " + label);
        } else {
            failed++;
            System.out.println("[FAIL] " + label + " 期望=<" + expected + "> 实际=<" + actual + ">");
        }
    }
}
