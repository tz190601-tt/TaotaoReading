package com.taotao.reading.source;

import java.lang.reflect.Method;
import java.util.List;

/**
 * 换源落库单事务契约的 JVM 自测（v1.5.1 新增）。
 *
 * <p>背景：v1.5.0 及以前 switchBook 依次调用 BookDao.update /
 * saveChapters / updateProgress 三个 void 静默方法，各自提交——中途
 * 失败界面仍按换源成功继续。v1.5.1 改为 BookDao.applySourceSwitch
 * 单事务组合（任一步失败整笔回滚、返回 boolean），switchBook 经
 * ensurePersisted 把 false 转成异常上抛，调用方走失败提示。</p>
 *
 * <p>BookDao 本身依赖 Android SQLite，JVM 自测环境（android.jar 桩）
 * 无法真跑事务，故本测试钉住可测的两层：①ensurePersisted 的
 * 成功放行 / 失败上抛契约（含异常文案）；②反射钉住
 * BookDao.applySourceSwitch 的签名（boolean 返回 + 四参），防回归
 * 拆回三个 void 调用。事务本身的原子性由模拟器换源路径与代码审查
 * 覆盖（见 v1.5.1 汇报）。</p>
 *
 * 全部断言通过打印 PASS 并以 0 退出；任一失败打印 FAIL 并以 1 退出。
 */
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
        // ① 成功放行：不抛异常
        boolean threw = false;
        try {
            SourceSwitchHelper.ensurePersisted(true);
        } catch (Exception e) {
            threw = true;
        }
        check("落库成功时 ensurePersisted 放行", !threw);

        // ① 失败上抛：抛异常且文案说明数据未变更
        String msg = null;
        try {
            SourceSwitchHelper.ensurePersisted(false);
        } catch (Exception e) {
            msg = e.getMessage();
        }
        check("落库失败时 ensurePersisted 抛异常", msg != null);
        check("失败文案说明数据未变更",
                msg != null && msg.contains("未变更"));

        // ② 组合方法签名钉死：boolean applySourceSwitch(Book, List, int, int)
        Class<?> dao = Class.forName("com.taotao.reading.data.BookDao");
        Class<?> book = Class.forName("com.taotao.reading.data.Book");
        Method m = null;
        try {
            m = dao.getMethod("applySourceSwitch", book, List.class,
                    int.class, int.class);
        } catch (NoSuchMethodException e) {
            // 留空走断言失败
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
