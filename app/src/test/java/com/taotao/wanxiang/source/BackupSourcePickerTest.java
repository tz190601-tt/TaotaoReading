package com.taotao.wanxiang.source;

import java.util.ArrayList;
import java.util.List;

public class BackupSourcePickerTest {

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {

        check("家族键剥尾数", "笔趣阁".equals(BackupSourcePicker.familyKey("笔趣阁132")));
        check("同家族", BackupSourcePicker.sameFamily("笔趣阁71", "笔趣阁132"));
        check("异家族", !BackupSourcePicker.sameFamily("独步小说网", "笔趣阁132"));

        List<BackupSourcePicker.SourceInfo> pool = new ArrayList<BackupSourcePicker.SourceInfo>();
        pool.add(info("笔趣阁132", "main", "免登录优先", 0));
        pool.add(info("笔趣阁71", "bq71", "免登录优先", 1));
        pool.add(info("独步小说网", "db", "免登录优先", 2));
        pool.add(info("和图书", "ht", "免登录优先", 3));
        pool.add(info("起点中文", "qd", "需登录（备用）", 4));
        List<BackupSourcePicker.SourceInfo> picked =
                BackupSourcePicker.pick(pool, "笔趣阁132", "main");
        check("选出 2 个", picked.size() == 2);
        check("第一为独步", picked.size() == 2 && "db".equals(picked.get(0).url));
        check("第二为和图书", picked.size() == 2 && "ht".equals(picked.get(1).url));

        List<BackupSourcePicker.SourceInfo> pool2 = new ArrayList<BackupSourcePicker.SourceInfo>();
        pool2.add(info("起点中文", "qd", "需登录（备用）", 0));
        pool2.add(info("独步小说网", "db", "免登录优先", 1));
        List<BackupSourcePicker.SourceInfo> picked2 =
                BackupSourcePicker.pick(pool2, "笔趣阁132", "main");
        check("免登录组优先", picked2.size() == 2 && "db".equals(picked2.get(0).url));

        List<BackupSourcePicker.SourceInfo> pool3 = new ArrayList<BackupSourcePicker.SourceInfo>();
        pool3.add(info("独步小说网", "db", "免登录优先", 0));
        check("候选不足返回现有",
                BackupSourcePicker.pick(pool3, "笔趣阁132", "main").size() == 1);
        check("空池返回空",
                BackupSourcePicker.pick(new ArrayList<BackupSourcePicker.SourceInfo>(),
                        "笔趣阁132", "main").isEmpty());
        check("null 池返回空", BackupSourcePicker.pick(null, "x", "y").isEmpty());

        System.out.println("BackupSourcePickerTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static BackupSourcePicker.SourceInfo info(String name, String url, String group, int order) {
        return new BackupSourcePicker.SourceInfo(name, url, group, order);
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL: " + name);
        }
    }
}
