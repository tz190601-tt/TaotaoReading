package com.taotao.reading.ui;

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

import com.taotao.reading.util.Dimen;
import com.taotao.reading.util.SourceCookies;

/**
 * 书源网页登录页（v1.1.2 新增）。
 *
 * <p>用 WebView 打开书源的 loginUrl，用户手动完成登录（账密/验证码都由
 * 用户在页面里操作，本页不收集不代填），点「完成」后把 WebView 的
 * Cookie 同步进该源的 per-source Cookie 存储（{@link SourceCookies}），
 * 之后引擎抓取自动带上。存储独立于 WebView 自身的 Cookie，App 重启
 * 不丢。</p>
 *
 * <p>进入前由 SourcesPage 经 LoginUrlResolver 判定形态：只有 WEBVIEW
 * 形态才打开本页，JS/loginUi 形态在入口处就给明确提示，不会到这里。</p>
 */
public class SourceLoginActivity extends Activity {

    public static final String EXTRA_SOURCE_KEY = "source_key";
    public static final String EXTRA_SOURCE_NAME = "source_name";
    public static final String EXTRA_LOGIN_URL = "login_url";

    private WebView webView;
    private String sourceKey = "";
    private String loginUrl = "";
    private TextView statusText;

    /** Cookie 持久化后端的文件名（独立于设置文件，避免互相干扰）。 */
    static final String COOKIE_PREFS = "taotao_cookies";
    static final String KEY_JAR = "jar_v1";

    /** 在任意入口（MainActivity / 本页）幂等注入 Cookie 持久化后端。 */
    public static void initCookieStore(Context ctx) {
        final SharedPreferences sp = ctx.getApplicationContext()
                .getSharedPreferences(COOKIE_PREFS, Context.MODE_PRIVATE);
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
        setTheme(Design.dark ? com.taotao.reading.R.style.AppTheme_Dark
                : com.taotao.reading.R.style.AppTheme);
        initCookieStore(this);
        sourceKey = getIntent().getStringExtra(EXTRA_SOURCE_KEY);
        if (sourceKey == null) sourceKey = "";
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

        statusText = Widgets.text(this, "正在加载登录页…在页面里完成登录后，点右上角「完成」保存登录状态。",
                Design.TEXT_CAPTION, Design.textTertiary, false);
        statusText.setPadding(pad, 0, pad, Dimen.dp(this, Design.HEADER_BOTTOM));
        root.addView(statusText);

        webView = new WebView(this);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        // 安全收紧（v1.3.0 审查）：登录页只走 http/https，禁止 file:// 与
        // content:// 访问，防止恶意书源把 loginUrl 指向本地文件；混合内容
        // 维持平台默认的从不允许（显式写明防 targetSdk 升级后默认漂移）。
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setUserAgentString(com.taotao.reading.util.Http.DEFAULT_UA);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, true);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                statusText.setText("已打开：" + url + "。完成登录后点右上角「完成」保存登录状态。");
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

    /** 把 WebView 当前 Cookie 同步进该源的存储后退出。 */
    private void finishWithSync() {
        CookieManager cm = CookieManager.getInstance();
        cm.flush();
        // 登录可能跨子域名跳转：登录页地址与站点根地址两处都取一次
        syncFrom(cm, loginUrl);
        syncFrom(cm, sourceKey);
        String current = webView.getUrl();
        if (current != null) {
            syncFrom(cm, current);
        }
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
            SourceCookies.absorbCookieHeader(sourceKey, cookies);
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
