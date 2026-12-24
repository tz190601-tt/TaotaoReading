package com.taotao.wanxiang.data;

import android.content.SharedPreferences;

import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public final class BackupWriteTest {
    private static SharedPreferences prefs(boolean success) {
        ClassLoader loader = BackupWriteTest.class.getClassLoader();
        SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
                loader, new Class<?>[]{SharedPreferences.Editor.class},
                (self, method, args) -> {
                    if ("commit".equals(method.getName())) return success;
                    if ("putInt".equals(method.getName())) return self;
                    throw new AssertionError(method.getName());
                });
        return (SharedPreferences) Proxy.newProxyInstance(loader,
                new Class<?>[]{SharedPreferences.class}, (self, method, args) -> {
                    if ("edit".equals(method.getName())) return editor;
                    throw new AssertionError(method.getName());
                });
    }

    public static void main(String[] args) {
        Map<String, Object> entry = new HashMap<>();
        entry.put("t", "i");
        entry.put("v", 2);
        Map<String, Object> data = Collections.singletonMap("night_mode", entry);
        BackupStore.Result result = new BackupStore.Result();
        result.recordSettings("应用设置", () -> BackupStore.applyPrefs(prefs(true), data));
        result.recordSettings("空设置", () -> BackupStore.applyPrefs(null, Collections.emptyMap()));
        if (result.settings != 1 || !result.summary().startsWith("导入完成")) {
            throw new AssertionError(result.summary());
        }
        result.recordSettings("阅读设置", () -> BackupStore.applyPrefs(prefs(false), data));
        result.recordSettings("书架分组", () -> { throw new IllegalStateException(); });
        if (result.settings != 1 || !result.summary().contains("阅读设置、书架分组")
                || result.summary().contains("应用设置") || result.summary().contains("导入完成")) {
            throw new AssertionError(result.summary());
        }
    }
}
