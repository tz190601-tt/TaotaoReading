package com.taotao.wanxiang.ui;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.taotao.wanxiang.util.Dimen;
import com.taotao.wanxiang.util.SourceCookies;

public class SourceLoginActivity extends Activity {

    public static final String EXTRA_SOURCE_KEY = "source_key";
    public static final String EXTRA_SOURCE_NAME = "source_name";
    public static final String EXTRA_LOGIN_URL = "login_url";

    private WebView webView;
    private String sourceKey = "";
    private String loginUrl = "";
    private TextView statusText;

    static final String COOKIE_PREFS = "taotao_cookies";
    static final String KEY_JAR = "jar_v1";

    private static volatile SharedPreferences cookieSp;

    public static void initCookieStore(Context ctx) {
        final SharedPreferences sp = ctx.getApplicationContext()
                .getSharedPreferences(COOKIE_PREFS, Context.MODE_PRIVATE);
        cookieSp = sp;
        SourceCookies.initStore(new SourceCookies.Store() {
            @Override
            public String load() {
                try {
                    return sp.getString(KEY_JAR, "");
                } catch (ClassCastException e) {
                    return "";
                }
            }

            @Override
            public void save(String data) {
                sp.edit().putString(KEY_JAR, data).apply();
            }
        });
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Design.apply(this);
        setTheme(Design.dark ? com.taotao.wanxiang.R.style.AppTheme_Dark
                : com.taotao.wanxiang.R.style.AppTheme);
        initCookieStore(this);
        sourceKey = getIntent().getStringExtra(EXTRA_SOURCE_KEY);
        if (sourceKey == null) sourceKey = "";
        com.taotao.wanxiang.source.LoginGate.begin(sourceKey);
        String sourceName = getIntent().getStringExtra(EXTRA_SOURCE_NAME);
        loginUrl = getIntent().getStringExtra(EXTRA_LOGIN_URL);
        if (loginUrl == null) loginUrl = "";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Design.bg);
        int pad = Dimen.dp(this, Design.SPACE_PAGE);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(pad, Dimen.dp(this, Design.HEADER_TOP), pad, Dimen.dp(this, Design.HEADER_BOTTOM));
        TextView title = Widgets.text(this,
                "登录" + (sourceName == null || sourceName.isEmpty() ? "" : "：" + sourceName),
                Design.TEXT_TITLE, Design.textPrimary, true);
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView done = Widgets.primaryButton(this, "完成");
        done.setOnClickListener(v -> finishWithSync());
        bar.addView(done);
        root.addView(bar);

        statusText = Widgets.text(this, "正在加载登录页…",
                Design.TEXT_CAPTION, Design.textTertiary, false);
        statusText.setPadding(pad, 0, pad, Dimen.dp(this, Design.HEADER_BOTTOM));
        root.addView(statusText);

        webView = new WebView(this);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);

        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setUserAgentString(com.taotao.wanxiang.util.Http.DEFAULT_UA);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                statusText.setText("已打开：" + url);
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                statusText.setText("正在加载：" + url);
            }
        });
        root.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        if (!loginUrl.isEmpty()) {
            webView.loadUrl(loginUrl);
        } else {
            statusText.setText("登录地址为空，无法打开。");
        }
    }

    private void syncCookies() {
        if (webView == null) {
            return;
        }
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.flush();

            syncFrom(cm, loginUrl);
            syncFrom(cm, sourceKey);
            String current = webView.getUrl();
            if (current != null) {
                syncFrom(cm, current);
            }

            SharedPreferences sp = cookieSp;
            if (sp != null) {
                sp.edit().commit();
            }
        } catch (Exception ignored) {

        }
    }

    @Override
    protected void onPause() {
        syncCookies();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        syncCookies();
        super.onBackPressed();
    }

    private void finishWithSync() {
        syncCookies();
        if (SourceCookies.hasAny(sourceKey)) {
            Widgets.toast(this, "登录状态已保存");
        } else {
            Widgets.toastLong(this, "没有取到登录 Cookie：可能还没登录成功，或该站点不靠 Cookie 保持登录");
        }
        finish();
    }

    private void syncFrom(CookieManager cm, String url) {
        if (url == null || url.isEmpty()) {
            return;
        }
        String cookies = cm.getCookie(url);
        if (cookies != null && !cookies.isEmpty()) {
            SourceCookies.absorbCookieHeader(sourceKey, cookies, url);
        }
    }

    @Override
    protected void onDestroy() {
        syncCookies();
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
        } catch (Exception ignored) {

        }
        com.taotao.wanxiang.source.LoginGate.end();
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
