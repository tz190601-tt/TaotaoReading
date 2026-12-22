package com.taotao.wanxiang.data;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class DbCorruptBackupTest {

    private static int failures = 0;

    private DbCorruptBackupTest() {}

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    private static File write(File dir, String name, String body) throws Exception {
        File f = new File(dir, name);
        Files.write(f.toPath(), body.getBytes(StandardCharsets.UTF_8));
        return f;
    }

    private static String read(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("dbcorrupt").toFile();

        File main1 = write(dir, "a.db", "main-data");
        write(dir, "a.db-wal", "wal-data");
        DbHelper.BackupResult r1 = DbHelper.backupCorruptFiles(
                main1.getAbsolutePath(), 100L);
        check("改名成功已保全", r1.mainPreserved && !r1.mainLeftInPlace);
        check("改名成功状态 backup",
                DbHelper.CORRUPT_STATE_BACKUP.equals(r1.state()));
        check("备份路径内容一致", r1.backupPath != null
                && "main-data".equals(read(new File(r1.backupPath))));
        check("原件已移走", !main1.exists());
        check("wal 已移走", !new File(dir, "a.db-wal").exists());

        File main2 = write(dir, "b.db", "keep-me-please");
        DbHelper.FileMover renameFails = new DbHelper.FileMover() {
            @Override public boolean rename(File src, File dest) { return false; }

            @Override public boolean copy(File src, File dest) {
                try {
                    Files.copy(src.toPath(), dest.toPath());
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }
        };
        DbHelper.BackupResult r2 = DbHelper.backupCorruptFiles(
                main2.getAbsolutePath(), 200L, renameFails);
        check("改名失败复制保全", r2.mainPreserved);
        check("复制副本内容一致", r2.backupPath != null
                && "keep-me-please".equals(read(new File(r2.backupPath))));
        check("复制校验后原件才删", !main2.exists());

        File main3 = write(dir, "c.db", "only-copy");
        DbHelper.FileMover allFails = new DbHelper.FileMover() {
            @Override public boolean rename(File src, File dest) { return false; }

            @Override public boolean copy(File src, File dest) { return false; }
        };
        DbHelper.BackupResult r3 = DbHelper.backupCorruptFiles(
                main3.getAbsolutePath(), 300L, allFails);
        check("全失败不删原件", main3.exists()
                && "only-copy".equals(read(main3)));
        check("全失败状态 in_place",
                DbHelper.CORRUPT_STATE_IN_PLACE.equals(r3.state()));
        check("全失败无备份路径", r3.backupPath == null && !r3.mainPreserved);

        File main4 = write(dir, "d.db", "truncated-copy-source");
        DbHelper.FileMover shortCopy = new DbHelper.FileMover() {
            @Override public boolean rename(File src, File dest) { return false; }

            @Override public boolean copy(File src, File dest) {
                try {
                    Files.write(dest.toPath(),
                            "x".getBytes(StandardCharsets.UTF_8));
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }
        };
        DbHelper.BackupResult r4 = DbHelper.backupCorruptFiles(
                main4.getAbsolutePath(), 400L, shortCopy);
        check("副本大小不一致不删原件", main4.exists() && !r4.mainPreserved);
        check("副本大小不一致状态 in_place",
                DbHelper.CORRUPT_STATE_IN_PLACE.equals(r4.state()));

        DbHelper.BackupResult r5 = DbHelper.backupCorruptFiles(
                new File(dir, "missing.db").getAbsolutePath(), 500L);
        check("无文件状态 none", DbHelper.CORRUPT_STATE_NONE.equals(r5.state()));
        check("memory 路径状态 none", DbHelper.CORRUPT_STATE_NONE.equals(
                DbHelper.backupCorruptFiles(":memory:", 600L).state()));

        if (failures > 0) {
            System.out.println("DbCorruptBackupTest: " + failures + " failed");
            System.exit(1);
        }
        System.out.println("DbCorruptBackupTest: all passed");
    }
}
