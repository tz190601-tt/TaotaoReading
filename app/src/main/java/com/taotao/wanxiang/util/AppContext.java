package com.taotao.wanxiang.util;

import android.app.Application;
import android.content.Context;

public final class AppContext extends Application {

    private static volatile AppContext instance;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;

        com.taotao.wanxiang.data.SourceStatsStore.installObserver();

        com.taotao.wanxiang.data.ImportFiles.reconcileAsync(this);
    }

    public static Context get() {
        AppContext a = instance;
        return a == null ? null : a.getApplicationContext();
    }
}
