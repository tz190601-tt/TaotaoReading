package com.taotao.wanxiang.data;

public final class ReplaceDaoInsertCountTest {

    private static int failures = 0;

    private ReplaceDaoInsertCountTest() {}

    private static void check(String name, int expected, int actual) {
        if (expected == actual) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name + " expected=" + expected + " actual=" + actual);
        }
    }

    public static void main(String[] args) {
        check("全部成功失败数为0", 0, ReplaceDao.countFailed(10, 10));
        check("部分成功计差额", 3, ReplaceDao.countFailed(10, 7));
        check("整批回滚全计失败", 10, ReplaceDao.countFailed(10, 0));
        check("空批失败数为0", 0, ReplaceDao.countFailed(0, 0));
        check("成功数异常不为负", 0, ReplaceDao.countFailed(5, 8));
        if (failures > 0) {
            throw new AssertionError(failures + " checks failed");
        }
        System.out.println("ReplaceDaoInsertCountTest OK");
    }
}
