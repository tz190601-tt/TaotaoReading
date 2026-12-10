package com.taotao.reading.util;

import android.app.Application;
import android.content.Context;

/**
 * 全局 Application（v2.2.8 新增）：持有 ApplicationContext，
 * 供没有 Activity 上下文的后台链路（如 source.WebViewFetcher 在后台线程
 * 同步抓取时需要 Context 创建 WebView）取用。此前全仓没有 Application
 * 子类、也没有静态 Context 持有者，WebView 兜底无从拿 Context，故新增。
 *
 * v2.3.16 起 onCreate 另注册引擎四环观察者（真机健康统计落盘，
 * 见 data.SourceStatsStore）——纯旁路记账，不改变任何既有启动行为。
 */
public final class AppContext extends Application {

    private static volatile AppContext instance;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        // v2.3.16：真机四环健康统计——注册引擎观察者（旁路记账）
        com.taotao.reading.data.SourceStatsStore.installObserver();
    }

    /** ApplicationContext；进程未走完 Application.onCreate 时返回 null。 */
    public static Context get() {
        AppContext a = instance;
        return a == null ? null : a.getApplicationContext();
    }
}
