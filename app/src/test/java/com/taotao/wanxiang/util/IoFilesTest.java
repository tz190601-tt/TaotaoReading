package com.taotao.wanxiang.util;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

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

        TrackedStream exact = new TrackedStream(new byte[1024]);
        check("等于上限可读", IoFiles.readAll(exact, 1024).length == 1024);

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

        try {
            IoFiles.readAll(new ByteArrayInputStream(new byte[3]), 1);
            check("小上限也拦截", false);
        } catch (IoFiles.TooLargeException e) {
            check("小上限也拦截", true);
        }
        IoFiles.TooLargeException t = new IoFiles.TooLargeException(50L * 1024 * 1024);
        check("50MB 消息逐字一致", "文件过大，超过 50MB 上限".equals(t.getMessage()));

        check("空流返回空数组", IoFiles.readAll(new ByteArrayInputStream(new byte[0]), 10).length == 0);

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
