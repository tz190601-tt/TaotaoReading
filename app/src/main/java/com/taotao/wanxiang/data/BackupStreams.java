package com.taotao.wanxiang.data;

import com.taotao.wanxiang.util.Json;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;

final class BackupStreams {
    private BackupStreams() {}

    static void write(Object document, OutputStream destination, int limit) throws IOException {
        OutputStream bounded = new OutputStream() {
            private int remaining = limit;

            private void reserve(int count) throws IOException {
                if (count > remaining) throw new IOException("备份超过 64 MiB，未写入文件");
                remaining -= count;
            }

            @Override public void write(int b) throws IOException {
                reserve(1);
                destination.write(b);
            }

            @Override public void write(byte[] b, int off, int len) throws IOException {
                reserve(len);
                destination.write(b, off, len);
            }

            @Override public void flush() throws IOException {
                destination.flush();
            }
        };
        try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(bounded, StandardCharsets.UTF_8))) {
            Json.writeTo(writer, document);
        }
    }
}
