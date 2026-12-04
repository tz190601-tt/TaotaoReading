package com.taotao.reading.util;

import android.content.Context;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * 文件/流读取工具（v1.3.0 审查收敛）：此前 EpubImporter 与 TxtImporter 各自
 * 复制了一份逐字相同的 readAll（打开 Uri 流、带上限全量读入），现统一到
 * 这里，避免两处上限与关闭语义日后漂移。
 *
 * <p>语义与原实现一致：流由本类负责关闭；累计字节超过 maxBytes 立即抛
 * {@link TooLargeException}（消息口径与原导入器一致：「文件过大，超过
 * NMB 上限」），防止超大文件 OOM。</p>
 */
public final class IoFiles {

    /** 文件超过大小上限。消息格式与历史导入器保持一致。 */
    public static final class TooLargeException extends IOException {
        TooLargeException(long maxBytes) {
            super(maxBytes % (1024 * 1024) == 0
                    ? "文件过大，超过 " + (maxBytes / (1024 * 1024)) + "MB 上限"
                    : "文件过大，超过 " + maxBytes + " 字节上限");
        }
    }

    private IoFiles() {
    }

    /**
     * 把输入流全量读入内存并关闭它。
     *
     * @param in       输入流（本方法接管关闭责任，异常路径也关）
     * @param maxBytes 累计字节上限，超过即抛 {@link TooLargeException}
     */
    public static byte[] readAll(InputStream in, long maxBytes) throws IOException {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            long total = 0;
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > maxBytes) {
                    throw new TooLargeException(maxBytes);
                }
                baos.write(buf, 0, n);
            }
            return baos.toByteArray();
        } finally {
            in.close();
        }
    }

    /**
     * 打开 content Uri 并全量读入（导入本地书籍用）。
     *
     * @throws Exception 打不开流时抛与历史一致的「无法打开文件」异常；
     *                   超限抛 {@link TooLargeException}
     */
    public static byte[] readAllBytes(Context ctx, Uri uri, long maxBytes) throws Exception {
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) {
            throw new Exception("无法打开文件: " + uri);
        }
        return readAll(in, maxBytes);
    }
}
