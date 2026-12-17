package com.taotao.wanxiang.source;

import java.lang.reflect.Method;
import java.util.List;

public final class SourceSwitchPersistTest {

    private static int failures = 0;

    private SourceSwitchPersistTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok   - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    public static void main(String[] args) throws Exception {

        boolean threw = false;
        try {
            SourceSwitchHelper.ensurePersisted(true);
        } catch (Exception e) {
            threw = true;
        }
        check("落库成功时 ensurePersisted 放行", !threw);

        String msg = null;
        try {
            SourceSwitchHelper.ensurePersisted(false);
        } catch (Exception e) {
            msg = e.getMessage();
        }
        check("落库失败时 ensurePersisted 抛异常", msg != null);
        check("失败文案说明数据未变更",
                msg != null && msg.contains("未变更"));

        Class<?> dao = Class.forName("com.taotao.wanxiang.data.BookDao");
        Class<?> book = Class.forName("com.taotao.wanxiang.data.Book");
        Method m = null;
        try {
            m = dao.getMethod("applySourceSwitch", book, List.class,
                    int.class, int.class);
        } catch (NoSuchMethodException e) {

        }
        check("BookDao.applySourceSwitch(Book,List,int,int) 存在", m != null);
        check("applySourceSwitch 返回 boolean",
                m != null && m.getReturnType() == boolean.class);

        if (failures > 0) {
            System.out.println("FAIL: " + failures + " 条断言失败");
            System.exit(1);
        }
        System.out.println("PASS");
    }
}
