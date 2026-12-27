package com.taotao.wanxiang.video;

import android.net.Uri;

import androidx.annotation.OptIn;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.C;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;

import com.taotao.wanxiang.util.Http;
import com.taotao.wanxiang.util.SsrfGuard;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;

@OptIn(markerClass = UnstableApi.class)
public class GuardedHttpDataSource extends BaseDataSource {

    public static class Factory implements DataSource.Factory {
        private final Map<String, String> defaultHeaders = new LinkedHashMap<>();
        private final java.util.function.Predicate<String> hostAllowed;

        public Factory(Map<String, String> defaultHeaders) {
            this(defaultHeaders, null);
        }

        public Factory(Map<String, String> defaultHeaders,
                       java.util.function.Predicate<String> hostAllowed) {
            this.hostAllowed = hostAllowed;
            if (defaultHeaders != null) {
                for (Map.Entry<String, String> e : defaultHeaders.entrySet()) {
                    String name = Http.sanitizeHeaderName(e.getKey());
                    String value = Http.sanitizeHeaderValue(e.getValue());
                    if (name != null && value != null && !value.isEmpty()) {
                        this.defaultHeaders.put(name, value);
                    }
                }
            }
        }

        @Override
        public DataSource createDataSource() {
            return new GuardedHttpDataSource(new LinkedHashMap<>(defaultHeaders),
                    hostAllowed);
        }
    }

    private static final int MAX_REDIRECTS = 5;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 20000;

    private final Map<String, String> defaultHeaders;
    private final java.util.function.Predicate<String> hostAllowed;
    private HttpURLConnection connection;
    private InputStream input;
    private Uri uri;
    private long bytesRemaining;
    private boolean opened;

    public GuardedHttpDataSource(Map<String, String> defaultHeaders) {
        this(defaultHeaders, null);
    }

    public GuardedHttpDataSource(Map<String, String> defaultHeaders,
                                 java.util.function.Predicate<String> hostAllowed) {
        super(true);
        this.defaultHeaders = defaultHeaders == null
                ? new LinkedHashMap<>() : defaultHeaders;
        this.hostAllowed = hostAllowed;
    }

    @Override
    public long open(DataSpec dataSpec) throws IOException {
        uri = dataSpec.uri;
        transferInitializing(dataSpec);
        String url = GuardedHttpLogic.enforceHttps(dataSpec.uri.toString());
        if (url == null) {
            throw new IOException("非 https 地址被拒绝");
        }
        Map<String, String> headers = new LinkedHashMap<>(defaultHeaders);
        for (Map.Entry<String, String> e : dataSpec.httpRequestHeaders.entrySet()) {
            String name = Http.sanitizeHeaderName(e.getKey());
            String value = Http.sanitizeHeaderValue(e.getValue());
            if (name != null && value != null) {
                headers.put(name, value);
            }
        }
        String range = GuardedHttpLogic.rangeHeader(dataSpec.position, dataSpec.length);
        String current = url;
        String origin = url;
        HttpURLConnection conn = null;
        int code = -1;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            SsrfGuard.checkUrl(current);
            if (hostAllowed != null && !hostAllowed.test(current)) {
                throw new IOException("媒体域名未声明");
            }
            conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            boolean sameOrigin = Http.sameOrigin(origin, current);
            for (Map.Entry<String, String> e : headers.entrySet()) {
                if (!sameOrigin && Http.isCredentialHeader(e.getKey())) {
                    continue;
                }
                conn.setRequestProperty(e.getKey(), e.getValue());
            }
            if (!hasHeader(headers, "User-Agent")) {
                conn.setRequestProperty("User-Agent", Http.DEFAULT_UA);
            }
            if (range != null) {
                conn.setRequestProperty("Range", range);
            }
            conn.setRequestProperty("Accept-Encoding", "identity");
            try {
                code = conn.getResponseCode();
            } catch (IOException e) {
                conn.disconnect();
                throw e;
            }
            if (GuardedHttpLogic.isRedirect(code)) {
                String location = conn.getHeaderField("Location");
                String next = GuardedHttpLogic.resolveRedirect(current, location);
                conn.disconnect();
                if (next == null) {
                    throw new IOException("重定向地址无效");
                }
                if (HttpsUpgrade.isHttp(next)) {
                    throw new IOException("重定向降级被拒绝");
                }
                String enforced = GuardedHttpLogic.enforceHttps(next);
                if (enforced == null) {
                    throw new IOException("重定向地址被拒绝");
                }
                current = enforced;
                continue;
            }
            break;
        }
        if (conn != null && code == 416 && dataSpec.position > 0) {
            long total416 = GuardedHttpLogic.parseContentRangeTotal(
                    conn.getHeaderField("Content-Range"));
            if (GuardedHttpLogic.rangeNotSatisfiableIsEof(total416, dataSpec.position)) {
                connection = conn;
                input = new java.io.ByteArrayInputStream(new byte[0]);
                bytesRemaining = 0;
                opened = true;
                transferStarted(dataSpec);
                return 0;
            }
        }
        if (conn == null || (code != 200 && code != 206)) {
            if (conn != null) {
                conn.disconnect();
            }
            throw new IOException("HTTP " + code);
        }
        connection = conn;
        try {
            input = conn.getInputStream();
            long total;
            if (code == 206) {
                String contentRange = conn.getHeaderField("Content-Range");
                long rangeStart = GuardedHttpLogic.parseContentRangeStart(contentRange);
                if (rangeStart == GuardedHttpLogic.UNKNOWN) {
                    throw new IOException("206 响应缺少有效 Content-Range");
                }
                if (rangeStart > dataSpec.position) {
                    throw new IOException("206 起始偏移不匹配");
                }
                if (rangeStart < dataSpec.position) {
                    skipFully(input, dataSpec.position - rangeStart);
                }
                total = GuardedHttpLogic.parseContentRangeTotal(contentRange);
                if (total == GuardedHttpLogic.UNKNOWN) {
                    long len = GuardedHttpLogic.parseContentLength(
                            conn.getHeaderField("Content-Length"));
                    total = len == GuardedHttpLogic.UNKNOWN
                            ? GuardedHttpLogic.UNKNOWN
                            : rangeStart + len;
                }
            } else {
                total = GuardedHttpLogic.parseContentLength(
                        conn.getHeaderField("Content-Length"));
                if (dataSpec.position > 0) {
                    skipFully(input, dataSpec.position);
                }
            }
            bytesRemaining = GuardedHttpLogic.remainingLength(total, dataSpec.position,
                    dataSpec.length);
        } catch (IOException e) {
            try {
                close();
            } catch (IOException ignored) {
            }
            throw e;
        }
        opened = true;
        transferStarted(dataSpec);
        return bytesRemaining == GuardedHttpLogic.UNKNOWN ? C.LENGTH_UNSET : bytesRemaining;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (input == null) {
            throw new IOException("数据源未打开");
        }
        if (length == 0) {
            return 0;
        }
        if (bytesRemaining == 0) {
            return C.RESULT_END_OF_INPUT;
        }
        int toRead = length;
        if (bytesRemaining != GuardedHttpLogic.UNKNOWN) {
            toRead = (int) Math.min(length, bytesRemaining);
        }
        int read = input.read(buffer, offset, toRead);
        if (read == -1) {
            return C.RESULT_END_OF_INPUT;
        }
        if (bytesRemaining != GuardedHttpLogic.UNKNOWN) {
            bytesRemaining -= read;
        }
        bytesTransferred(read);
        return read;
    }

    @Override
    public Uri getUri() {
        return uri;
    }

    @Override
    public void close() throws IOException {
        if (input != null) {
            try {
                input.close();
            } catch (IOException ignored) {
            }
            input = null;
        }
        if (connection != null) {
            connection.disconnect();
            connection = null;
        }
        if (opened) {
            opened = false;
            transferEnded();
        }
    }

    private static boolean hasHeader(Map<String, String> headers, String name) {
        for (String k : headers.keySet()) {
            if (k.equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    private static void skipFully(InputStream in, long bytes) throws IOException {
        long remaining = bytes;
        byte[] scratch = new byte[8192];
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped <= 0) {
                int r = in.read(scratch, 0, (int) Math.min(scratch.length, remaining));
                if (r == -1) {
                    throw new IOException("流截断：跳过字节不足");
                }
                skipped = r;
            }
            remaining -= skipped;
        }
    }
}
