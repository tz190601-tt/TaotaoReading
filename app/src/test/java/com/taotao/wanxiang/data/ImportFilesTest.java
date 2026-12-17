package com.taotao.wanxiang.data;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

public class ImportFilesTest {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("importfiles-test").toFile();
        File books = new File(dir, "books");
        books.mkdirs();

        File fin = new File(books, "book_tok1.txt");
        ImportFiles.writeTemp(fin, "正文内容".getBytes(StandardCharsets.UTF_8));
        check("temp written, final absent",
                ImportFiles.tempFor(fin).isFile() && !fin.exists());
        check("commit renames temp to final",
                ImportFiles.commit(fin) && fin.isFile()
                        && !ImportFiles.tempFor(fin).exists());
        check("committed content intact",
                "正文内容".equals(new String(Files.readAllBytes(fin.toPath()),
                        StandardCharsets.UTF_8)));

        File fin2 = new File(books, "book_tok2.txt");
        ImportFiles.writeTemp(fin2, "x".getBytes(StandardCharsets.UTF_8));
        ImportFiles.discard(fin2);
        check("discard removes temp and final",
                !fin2.exists() && !ImportFiles.tempFor(fin2).exists());

        check("finalNameForTemp strips suffix",
                "book_a.txt".equals(ImportFiles.finalNameForTemp("book_a.txt.tmp")));
        check("finalNameForTemp rejects non-temp",
                ImportFiles.finalNameForTemp("book_a.txt") == null);

        File referencedFinal = new File(books, "book_ref.txt");
        ImportFiles.writeTemp(referencedFinal, "keep".getBytes(StandardCharsets.UTF_8));
        File orphanTempFinal = new File(books, "book_orphan.txt");
        ImportFiles.writeTemp(orphanTempFinal, "drop".getBytes(StandardCharsets.UTF_8));
        File orphanFinal = new File(books, "book_stray.txt");
        Files.write(orphanFinal.toPath(), "stray".getBytes(StandardCharsets.UTF_8));
        File keptFinal = new File(books, "book_kept.txt");
        Files.write(keptFinal.toPath(), "kept".getBytes(StandardCharsets.UTF_8));

        Set<String> referenced = new HashSet<String>();
        referenced.add(referencedFinal.getAbsolutePath());
        referenced.add(keptFinal.getAbsolutePath());
        ImportFiles.reconcileDir(books, referenced);

        check("reconcile completes referenced temp",
                referencedFinal.isFile()
                        && !ImportFiles.tempFor(referencedFinal).exists());
        check("reconcile drops unreferenced temp",
                !orphanTempFinal.exists()
                        && !ImportFiles.tempFor(orphanTempFinal).exists());
        check("reconcile drops orphan final", !orphanFinal.exists());
        check("reconcile keeps referenced final", keptFinal.isFile());

        check("coverFilePath parses file url",
                "/x/covers/a.jpg".equals(
                        ImportFiles.coverFilePath("file:///x/covers/a.jpg")));
        check("coverFilePath rejects http",
                ImportFiles.coverFilePath("https://img.example.com/a.jpg") == null);

        String t1 = ImportFiles.newToken();
        String t2 = ImportFiles.newToken();
        check("tokens unique", !t1.equals(t2));

        System.out.println("ImportFilesTest passed=" + passed + " failed=" + failed);
        if (failed > 0) {
            throw new AssertionError("ImportFilesTest failed=" + failed);
        }
    }
}
