package com.taotao.reading.util;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * IoFiles 的 JVM 自测（v1.3.0 新增）：验证全量读取、上限拦截与流关闭语义，
 * 这是 Epub/Txt 导入共用同一实现后必须钉住的行为契约。
 * 全部断言通过打印 PASS 并以 0 退出；任一失败以 1 退出。
 */
public final class IoFilesTest {

    private static int failures = 0;

    private IoFilesTest() {
    }

    private static void check(String name, boolean cond) {
        if (cond) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name);
        }
    }

    /** 记录是否被关闭的测试流。 */
    private static class TrackedStream extends ByteArrayInputStream {
        boolean closed;

        TrackedStream(byte[] buf) {
            super(buf);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }

    public static void main(String[] args) throws Exception {
        // 1) 正常读取：内容完整、流被关闭
        byte[] data = new byte[200_000];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) (i % 251);
        }
        TrackedStream in = new TrackedStream(data);
        byte[] got = IoFiles.readAll(in, 50L * 1024 * 1024);
        check("全量读取长度一致", got.length == data.length);
        boolean same = true;
        for (int i = 0; i < data.length; i++) {
            if (got[i] != data[i]) {
                same = false;
                break;
            }
        }
        check("全量读取内容一致", same);
        check("正常路径关闭流", in.closed);

        // 2) 恰好等于上限：允许
        TrackedStream exact = new TrackedStream(new byte[1024]);
        check("等于上限可读", IoFiles.readAll(exact, 1024).length == 1024);

        // 3) 超过上限：抛 TooLargeException、消息口径与历史一致、流仍关闭
        TrackedStream big = new TrackedStream(new byte[2048]);
        String msg = null;
        try {
            IoFiles.readAll(big, 1024);
        } catch (IoFiles.TooLargeException e) {
            msg = e.getMessage();
        }
        check("超限抛 TooLargeException", msg != null);
        check("超限消息口径", "文件过大，超过 1024 字节上限".equals(msg));
        check("超限路径关闭流", big.closed);

        // 4) 50MB 上限的消息文案与原导入器逐字一致
        try {
            IoFiles.readAll(new ByteArrayInputStream(new byte[3]), 1);
            check("小上限也拦截", false);
        } catch (IoFiles.TooLargeException e) {
            check("小上限也拦截", true);
        }
        IoFiles.TooLargeException t = new IoFiles.TooLargeException(50L * 1024 * 1024);
        check("50MB 消息逐字一致", "文件过大，超过 50MB 上限".equals(t.getMessage()));

        // 5) 空流返回空数组
        check("空流返回空数组", IoFiles.readAll(new ByteArrayInputStream(new byte[0]), 10).length == 0);

        // 6) 底层 IOException 透传且流关闭
        TrackedStream broken = new TrackedStream(new byte[10]) {
            @Override
            public synchronized int read(byte[] b, int off, int len) {
                throw new RuntimeException("boom");
            }
        };
        boolean propagated = false;
        try {
            IoFiles.readAll(broken, 1024);
        } catch (RuntimeException e) {
            propagated = "boom".equals(e.getMessage());
        }
        check("底层异常透传", propagated);
        check("异常路径关闭流", broken.closed);

        if (failures > 0) {
            System.out.println("FAIL: " + failures + " 项断言失败");
            System.exit(1);
        }
        System.out.println("PASS");
    }
}
