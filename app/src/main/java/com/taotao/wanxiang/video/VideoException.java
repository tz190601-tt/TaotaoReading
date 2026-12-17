package com.taotao.wanxiang.video;

import java.io.IOException;

public class VideoException extends IOException {

    public enum Kind {
        NETWORK,
        SSRF,
        HTTPS_DROPPED,
        UNSUPPORTED,
        PARSE,
        EMPTY,
        HTTP
    }

    public final Kind kind;
    public final int httpCode;

    public VideoException(Kind kind, String message) {
        super(message);
        this.kind = kind;
        this.httpCode = 0;
    }

    public VideoException(Kind kind, String message, int httpCode) {
        super(message);
        this.kind = kind;
        this.httpCode = httpCode;
    }

    public VideoException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
        this.httpCode = 0;
    }
}
