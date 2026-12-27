package com.taotao.wanxiang.util;

import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;

public final class RequestCancellationTest {
    public static void main(String[] args) throws Exception {
        int[] closed = {0};
        HttpURLConnection connection = new HttpURLConnection(new URL("https://example.org/")) {
            public void connect() { throw new AssertionError("no network"); }
            public boolean usingProxy() { return false; }
            public void disconnect() { closed[0]++; }
        };
        var request = new GuardedFetch.RequestScope();
        request.run(() -> {
            try {
                GuardedFetch.register(connection);
                new GuardedFetch.RequestScope().run(() -> {
                    if (GuardedFetch.cancelled()) throw new AssertionError("子任务状态串用");
                });
                request.cancel(Runnable::run);
                if (!GuardedFetch.cancelled() || closed[0] != 1) throw new AssertionError("未断开活动连接");
                GuardedFetch.register(connection);
                throw new AssertionError("取消后禁止重试");
            } catch (InterruptedIOException expected) {
                if (!GuardedFetch.cancelled()) throw new AssertionError("连接提前取消");
            }
        });
        request.run(() -> { throw new AssertionError("已取消任务不得启动"); });
        GuardedFetch.register(connection);
        if (GuardedFetch.cancelled()) throw new AssertionError("线程复用时状态泄漏");
    }
}
