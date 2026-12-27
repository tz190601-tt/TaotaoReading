package com.taotao.wanxiang.util;

import android.webkit.WebSettings;

public final class SourceWebSettings {
    private SourceWebSettings() {}

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    public static void configure(WebSettings settings) {
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setDomStorageEnabled(true);
        settings.setJavaScriptEnabled(true);
    }
}
