package com.taotao.reading.util;

import android.app.Application;
import android.content.Context;

public final class AppContext extends Application {

    private static volatile AppContext instance;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;

        com.taotao.reading.data.SourceStatsStore.installObserver();
    }

    public static Context get() {
        AppContext a = instance;
        return a == null ? null : a.getApplicationContext();
    }
}
