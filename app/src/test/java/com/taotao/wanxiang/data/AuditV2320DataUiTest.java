package com.taotao.wanxiang.data;

import com.taotao.wanxiang.source.SourceStats;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

public final class AuditV2320DataUiTest {

    private static int failures = 0;

    private AuditV2320DataUiTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static SourceStats.Record recAt(long ts) {
        SourceStats.Record r = new SourceStats.Record();
        r.record(SourceStats.Ring.CONTENT, true, SourceStats.FailKind.NONE, ts);
        return r;
    }

    public static void main(String[] args) {

        Map<String, SourceStats.Record> m = new HashMap<>();
        m.put("a", recAt(100));
        m.put("b", recAt(300));
        m.put("c", recAt(200));
        check("M6 未超限不淘汰", SourceStatsStore.selectPruneKeys(m, 3).isEmpty());
        List<String> doomed = SourceStatsStore.selectPruneKeys(m, 2);
        check("M6 超限淘汰最旧", doomed.size() == 1 && "a".equals(doomed.get(0)));
        doomed = SourceStatsStore.selectPruneKeys(m, 1);
        check("M6 淘汰按活动升序", doomed.size() == 2
                && "a".equals(doomed.get(0)) && "c".equals(doomed.get(1)));
        check("M6 上限为正且有界", SourceStatsStore.MAX_KEYS > 0
                && SourceStatsStore.MAX_KEYS <= 4096);

        SourceStats.Record orig = recAt(500);
        SourceStats.Record copy = SourceStatsStore.copyOf(orig);
        copy.record(SourceStats.Ring.CONTENT, false, SourceStats.FailKind.NETWORK, 600);
        check("M6 快照拷贝独立", orig.failCount(SourceStats.Ring.CONTENT) == 0
                && copy.failCount(SourceStats.Ring.CONTENT) == 1);
        check("M6 copyOf null 安全", !SourceStatsStore.copyOf(null).hasData());

        check("M11 损坏备份命名", "taotao.db.corrupt-123"
                .equals(DbHelper.corruptBackupName("taotao.db", 123L)));
        check("M11 WAL 侧文件备份命名", "taotao.db-wal.corrupt-9"
                .equals(DbHelper.corruptBackupName("taotao.db-wal", 9L)));

        check("L5 三表孤儿清理", BookDao.ORPHAN_CLEANUP_SQL.length == 3);
        boolean allGuarded = true;
        for (String sql : BookDao.ORPHAN_CLEANUP_SQL) {
            if (!sql.contains("NOT IN (SELECT id FROM books)")) allGuarded = false;
        }
        check("L5 清理只删无主行", allGuarded);

        byte[] epubHead = ("PK\003\004....mimetypeapplication/epub+zip....")
                .getBytes(StandardCharsets.US_ASCII);
        check("L6 改名 txt 的 EPUB 按内容识别",
                TxtImporter.sniffKind(epubHead, "book.txt", "text/plain")
                        == TxtImporter.KIND_EPUB);
        byte[] zipHead = "PK\003\004....hello.txt....".getBytes(StandardCharsets.US_ASCII);
        check("L6 普通 zip 拒绝",
                TxtImporter.sniffKind(zipHead, "book.epub", null)
                        == TxtImporter.KIND_UNKNOWN);
        byte[] pdfHead = "%PDF-1.7 binary".getBytes(StandardCharsets.US_ASCII);
        check("L6 PDF 拒绝",
                TxtImporter.sniffKind(pdfHead, "book.txt", null)
                        == TxtImporter.KIND_UNKNOWN);
        byte[] txtHead = "第一章 开始\n正文内容".getBytes(StandardCharsets.UTF_8);
        check("L6 正常文本", TxtImporter.sniffKind(txtHead, "book.epub", null)
                == TxtImporter.KIND_TXT);
        byte[] binHead = new byte[]{1, 2, 0, 3, 4};
        check("L6 含 NUL 二进制拒绝",
                TxtImporter.sniffKind(binHead, "book.txt", null)
                        == TxtImporter.KIND_UNKNOWN);
        byte[] utf16 = new byte[]{(byte) 0xFF, (byte) 0xFE, 0x2C, 0x7B, 0x00, 0x00};
        check("L6 UTF-16 文本不误杀",
                TxtImporter.sniffKind(utf16, "book.txt", null) == TxtImporter.KIND_TXT);
        check("L6 空头退回扩展名",
                TxtImporter.sniffKind(new byte[0], "a.epub", null) == TxtImporter.KIND_EPUB
                        && TxtImporter.sniffKind(null, "a.txt", null) == TxtImporter.KIND_TXT);

        check("L7 首次占用成功", SourceHealthChecker.tryAcquire());
        check("L7 并发占用失败", !SourceHealthChecker.tryAcquire());
        List<SourceDao.SourceRow> rows = new ArrayList<>();
        SourceDao.SourceRow row = new SourceDao.SourceRow();
        row.url = "http://127.0.0.1:1/";
        rows.add(row);
        check("L7 忙时 check 返回 null",
                SourceHealthChecker.check(rows, null, new AtomicBoolean(false)) == null);
        SourceHealthChecker.release();
        check("L7 释放后可再占用", SourceHealthChecker.tryAcquire());
        SourceHealthChecker.release();
        check("L7 空名单不占名额",
                SourceHealthChecker.check(new ArrayList<>(), null, null).isEmpty()
                        && !SourceHealthChecker.isRunning());

        if (failures > 0) {
            System.out.println("AuditV2320DataUiTest(data): " + failures + " FAIL");
            System.exit(1);
        }
        System.out.println("PASS");
    }
}
