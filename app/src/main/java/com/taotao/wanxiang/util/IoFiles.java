package com.taotao.wanxiang.util;

import android.content.Context;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

public final class IoFiles {

    public static final class TooLargeException extends IOException {
        TooLargeException(long maxBytes) {
            super(maxBytes % (1024 * 1024) == 0
                    ? "文件过大，超过 " + (maxBytes / (1024 * 1024)) + "MB 上限"
                    : "文件过大，超过 " + maxBytes + " 字节上限");
        }
    }

    private IoFiles() {
    }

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

    public static byte[] readAllBytes(Context ctx, Uri uri, long maxBytes) throws Exception {
        InputStream in = ctx.getContentResolver().openInputStream(uri);
        if (in == null) {
            throw new Exception("无法打开文件: " + uri);
        }
        return readAll(in, maxBytes);
    }
}
