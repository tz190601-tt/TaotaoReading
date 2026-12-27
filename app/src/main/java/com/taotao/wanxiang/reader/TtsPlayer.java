package com.taotao.wanxiang.reader;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.ArrayList;
import java.util.List;
import com.taotao.wanxiang.music.AudioOwnership;

import java.util.Locale;

public class TtsPlayer {

    public interface Listener {
        void onReady();
        void onUnavailable(String reason);
        void onSegmentStart(int index);
        void onFinished();
        void onStopped();

        void onPlaybackFailed(String reason);
    }

    static final long PROBE_TIMEOUT_MS = 8_000L;

    static final long START_WATCHDOG_MS = 6_000L;

    static boolean probeTimedOut(long startedMs, long nowMs) {
        return nowMs - startedMs >= PROBE_TIMEOUT_MS;
    }

    private static final int STATE_IDLE = 0;
    private static final int STATE_SPEAKING = 1;
    private static final int STATE_PAUSED = 2;
    private static final int WINDOW = 5;

    private final Context appContext;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());

    private TextToSpeech tts;
    private boolean ready = false;
    private boolean unavailable = false;
    private boolean destroyed = false;

    private TextToSpeech probeInstance;
    private int probeSeq = 0;
    private List<String> probeQueue;
    private int detectedEngineCount = -1;
    private boolean noChineseEngine = false;
    private int generation = 0;
    private int state = STATE_IDLE;

    private List<TtsSegmenter.Segment> segments;
    private int currentIndex = -1;
    private int nextToQueue = -1;
    private float rate = 1.0f;

    private Runnable probeTimeoutTask;
    private Runnable startWatchdogTask;
    private boolean segmentStarted;
    private List<TtsSegmenter.Segment> pendingSegments;
    private int pendingFrom = 0;
    private float pendingRate = 1.0f;
    private boolean hasPending = false;

    private AudioOwnership.Listener ownershipListener;

    public TtsPlayer(Context ctx, Listener listener) {
        this.appContext = ctx == null ? null : ctx.getApplicationContext();
        this.listener = listener;
        ownershipListener = newOwner -> {
            if (newOwner != AudioOwnership.OWNER_TTS && state == STATE_SPEAKING) {
                main.post(() -> {
                    if (state == STATE_SPEAKING) {
                        stop();
                        if (this.listener != null) this.listener.onStopped();
                    }
                });
            }
        };
        AudioOwnership.addListener(ownershipListener);
        if (appContext == null) {
            unavailable = true;
            postUnavailable("语音引擎初始化失败：context is null");
            return;
        }
        createEngine(null);
    }

    private static String errText(Throwable e) {
        String m = e == null ? null : e.getMessage();
        return m == null || m.isEmpty() ? "未知错误" : m;
    }

    private void createEngine(final String engineName) {
        final int seq = ++probeSeq;
        cancelProbeTimeout();

        probeTimeoutTask = new Runnable() {
            @Override public void run() {
                if (seq != probeSeq || destroyed || ready) return;
                probeSeq++;
                if (detectedEngineCount < 0) {
                    collectEngines();
                }
                probeNext();
            }
        };
        main.postDelayed(probeTimeoutTask, PROBE_TIMEOUT_MS);
        try {
            TextToSpeech.OnInitListener l = new TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) { handleEngineInit(seq, status); }
            };
            probeInstance = engineName == null
                    ? new TextToSpeech(appContext, l)
                    : new TextToSpeech(appContext, l, engineName);
        } catch (Throwable e) {

            probeInstance = null;
            main.post(new Runnable() {
                @Override public void run() {
                    if (seq == probeSeq && !destroyed) probeNext();
                }
            });
        }
    }

    private void cancelProbeTimeout() {
        if (probeTimeoutTask != null) {
            main.removeCallbacks(probeTimeoutTask);
            probeTimeoutTask = null;
        }
    }

    private void handleEngineInit(int seq, int status) {
        if (seq == probeSeq) cancelProbeTimeout();
        if (seq != probeSeq) {

            return;
        }
        if (destroyed) {

            if (probeInstance != null) {
                try { probeInstance.shutdown(); } catch (Throwable ignored) {}
                probeInstance = null;
            }
            return;
        }
        if (detectedEngineCount < 0) {
            collectEngines();
        }
        if (status == TextToSpeech.SUCCESS && probeInstance != null
                && chineseSupported(probeInstance)) {
            tts = probeInstance;
            probeInstance = null;
            finishReady();
            return;
        }
        probeNext();
    }

    private void collectEngines() {
        probeQueue = new ArrayList<String>();
        try {
            List<TextToSpeech.EngineInfo> engines =
                    probeInstance == null ? null : probeInstance.getEngines();
            detectedEngineCount = engines == null ? 0 : engines.size();
            String def = null;
            try {
                if (probeInstance != null) def = probeInstance.getDefaultEngine();
            } catch (Throwable ignored) {}
            if (engines != null) {
                for (TextToSpeech.EngineInfo e : engines) {
                    if (e != null && e.name != null && !e.name.equals(def)) {
                        probeQueue.add(e.name);
                    }
                }
            }
        } catch (Throwable e) {
            detectedEngineCount = 0;
        }
    }

    private void probeNext() {
        if (destroyed) return;
        if (probeInstance != null) {
            try { probeInstance.shutdown(); } catch (Throwable ignored) {}
            probeInstance = null;
        }
        if (probeQueue == null || probeQueue.isEmpty()) {
            failNoChinese();
            return;
        }
        createEngine(probeQueue.remove(0));
    }

    private boolean chineseSupported(TextToSpeech t) {
        try {
            int r = Math.max(t.isLanguageAvailable(Locale.SIMPLIFIED_CHINESE),
                    t.isLanguageAvailable(Locale.CHINESE));
            if (r < TextToSpeech.LANG_AVAILABLE) return false;
            if (t.setLanguage(Locale.SIMPLIFIED_CHINESE) >= TextToSpeech.LANG_AVAILABLE) {
                return true;
            }
            return t.setLanguage(Locale.CHINESE) >= TextToSpeech.LANG_AVAILABLE;
        } catch (Throwable e) {
            return false;
        }
    }

    private void failNoChinese() {
        unavailable = true;
        noChineseEngine = true;
        int n = Math.max(0, detectedEngineCount);
        postUnavailable(n == 0
                ? "设备上未检测到语音引擎（共 0 个），请到系统文字转语音设置中安装语音引擎与中文语音数据后重试"
                : "已检测设备上的 " + n + " 个语音引擎，均不支持中文（缺少中文语音数据），可到系统文字转语音设置中切换引擎或下载中文语音数据后重试");
    }

    private void finishReady() {
        try {
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) { handleStart(utteranceId); }
                @Override public void onDone(String utteranceId) { handleDone(utteranceId); }
                @Deprecated
                @Override public void onError(String utteranceId) { handleError(utteranceId); }
                @Override public void onError(String utteranceId, int errorCode) { handleError(utteranceId); }
            });
        } catch (Throwable e) {
            unavailable = true;
            postUnavailable("语音引擎初始化失败：" + errText(e));
            return;
        }
        ready = true;
        main.post(new Runnable() {
            @Override public void run() { if (listener != null) listener.onReady(); }
        });
        if (hasPending) {
            hasPending = false;
            final List<TtsSegmenter.Segment> ps = pendingSegments;
            final int pf = pendingFrom;
            final float pr = pendingRate;
            pendingSegments = null;
            main.post(new Runnable() {
                @Override public void run() { start(ps, pf, pr); }
            });
        }
    }

    public void start(List<TtsSegmenter.Segment> segs, int fromIndex, float speechRate) {
        if (destroyed) {

            postUnavailable("朗读已关闭");
            return;
        }
        if (segs == null || segs.isEmpty()) {

            postPlaybackFailed("本章暂无内容可朗读");
            return;
        }
        rate = speechRate > 0 ? speechRate : 1.0f;
        if (!ready || tts == null) {
            if (unavailable) {

                postUnavailable(noChineseEngine
                        ? "设备上的语音引擎均不支持中文" : "朗读不可用");
                return;
            }

            pendingSegments = new ArrayList<TtsSegmenter.Segment>(segs);
            pendingFrom = clampIndex(fromIndex, segs.size());
            pendingRate = rate;
            hasPending = true;
            return;
        }
        segments = new ArrayList<TtsSegmenter.Segment>(segs);
        beginAt(clampIndex(fromIndex, segments.size()));
    }

    private void armStartWatchdog() {
        cancelStartWatchdog();
        segmentStarted = false;
        final int gen = generation;
        startWatchdogTask = new Runnable() {
            @Override public void run() {

                if (destroyed || state != STATE_SPEAKING || gen != generation
                        || segmentStarted) {
                    return;
                }
                state = STATE_IDLE;
                try { if (tts != null) tts.stop(); } catch (Throwable ignored) {}
                postPlaybackFailed("朗读启动失败（语音引擎无响应）");
            }
        };
        main.postDelayed(startWatchdogTask, START_WATCHDOG_MS);
    }

    private void cancelStartWatchdog() {
        if (startWatchdogTask != null) {
            main.removeCallbacks(startWatchdogTask);
            startWatchdogTask = null;
        }
    }

    private void beginAt(int at) {
        if (tts == null || segments == null || segments.isEmpty()) return;
        generation++;
        try { tts.setSpeechRate(rate); } catch (Throwable ignored) {}
        state = STATE_SPEAKING;
        currentIndex = at;
        nextToQueue = at;
        armStartWatchdog();
        speakNext(TextToSpeech.QUEUE_FLUSH);
        while (nextToQueue < segments.size() && nextToQueue - at < WINDOW) {
            speakNext(TextToSpeech.QUEUE_ADD);
        }
    }

    private String utteranceId(int idx) {
        return generation + ":" + idx;
    }

    private void speakNext(int queueMode) {

        while (tts != null && segments != null
                && nextToQueue >= 0 && nextToQueue < segments.size()) {
            int idx = nextToQueue;
            nextToQueue++;
            int rc;
            try {
                Bundle params = new Bundle();
                rc = tts.speak(segments.get(idx).text, queueMode, params, utteranceId(idx));
            } catch (Throwable e) {
                rc = TextToSpeech.ERROR;
            }
            if (rc != TextToSpeech.ERROR) {
                return;
            }
            if (idx >= segments.size() - 1) {
                state = STATE_IDLE;
                cancelStartWatchdog();

                postPlaybackFailed("朗读启动失败（语音引擎拒绝播放）");
                return;
            }
            queueMode = TextToSpeech.QUEUE_ADD;
        }
    }

    public void pause() {
        cancelStartWatchdog();
        if (state != STATE_SPEAKING) return;

        state = STATE_PAUSED;
        try { if (tts != null) tts.stop(); } catch (Throwable ignored) {}
    }

    public void resume() {
        if (state != STATE_PAUSED || segments == null || segments.isEmpty()) return;
        if (!ready || tts == null) {
            postPlaybackFailed("朗读不可用");
            return;
        }
        beginAt(clampIndex(currentIndex, segments.size()));
    }

    public void next() {
        if (segments == null || segments.isEmpty()) return;
        if (state != STATE_SPEAKING && state != STATE_PAUSED) return;
        int target = currentIndex + 1;
        if (target >= segments.size()) return;
        if (state == STATE_PAUSED) {
            currentIndex = target;
            notifySegmentSelected(target);
            return;
        }
        if (!ready || tts == null) return;
        beginAt(target);
    }

    public void prev() {
        if (segments == null || segments.isEmpty()) return;
        if (state != STATE_SPEAKING && state != STATE_PAUSED) return;
        int target = Math.max(0, currentIndex - 1);
        if (state == STATE_PAUSED) {
            currentIndex = target;
            notifySegmentSelected(target);
            return;
        }
        if (!ready || tts == null) return;
        beginAt(target);
    }

    private void notifySegmentSelected(final int idx) {
        main.post(new Runnable() {
            @Override public void run() { if (listener != null) listener.onSegmentStart(idx); }
        });
    }

    public void setRate(float newRate) {
        if (newRate > 0) rate = newRate;
        if (state == STATE_SPEAKING && ready && tts != null && segments != null && !segments.isEmpty()) {
            beginAt(clampIndex(currentIndex, segments.size()));
        }
    }

    public void stop() {
        cancelStartWatchdog();
        hasPending = false;
        pendingSegments = null;
        state = STATE_IDLE;
        try { if (tts != null) tts.stop(); } catch (Throwable ignored) {}
    }

    public void shutdown() {
        AudioOwnership.removeListener(ownershipListener);
        destroyed = true;
        cancelProbeTimeout();
        cancelStartWatchdog();
        probeSeq++;
        stop();
        try { if (tts != null) tts.shutdown(); } catch (Throwable ignored) {}
        tts = null;
        try { if (probeInstance != null) probeInstance.shutdown(); } catch (Throwable ignored) {}
        probeInstance = null;
        ready = false;
    }

    public boolean isNoChineseEngine() { return noChineseEngine; }

    public int getDetectedEngineCount() { return detectedEngineCount; }

    public boolean isSpeaking() { return state == STATE_SPEAKING; }
    public boolean isPaused() { return state == STATE_PAUSED; }
    public boolean isReady() { return ready; }
    public int getCurrentIndex() { return currentIndex; }

    private static int parseGeneration(String utteranceId) {
        if (utteranceId == null) return -1;
        int colon = utteranceId.indexOf(':');
        if (colon <= 0) return -1;
        try { return Integer.parseInt(utteranceId.substring(0, colon)); }
        catch (Exception e) { return -1; }
    }

    private static int parseIndex(String utteranceId) {
        if (utteranceId == null) return -1;
        int colon = utteranceId.indexOf(':');
        String tail = colon < 0 ? utteranceId : utteranceId.substring(colon + 1);
        try { return Integer.parseInt(tail); } catch (Exception e) { return -1; }
    }

    private boolean isCurrentGeneration(String utteranceId) {
        return parseGeneration(utteranceId) == generation;
    }

    private void handleStart(final String utteranceId) {
        main.post(new Runnable() {
            @Override public void run() {
                if (state != STATE_SPEAKING) return;
                if (!isCurrentGeneration(utteranceId)) return;
                int idx = parseIndex(utteranceId);
                if (idx < 0) return;
                segmentStarted = true;
                cancelStartWatchdog();
                currentIndex = idx;
                if (listener != null) listener.onSegmentStart(idx);
            }
        });
    }

    private void handleDone(final String utteranceId) {
        main.post(new Runnable() {
            @Override public void run() {
                if (state != STATE_SPEAKING || segments == null) return;
                if (!isCurrentGeneration(utteranceId)) return;
                int idx = parseIndex(utteranceId);
                if (idx < 0) return;
                if (idx >= segments.size() - 1) {
                    state = STATE_IDLE;
                    if (listener != null) listener.onFinished();
                } else {

                    speakNext(TextToSpeech.QUEUE_ADD);
                }
            }
        });
    }

    private void handleError(final String utteranceId) {
        main.post(new Runnable() {
            @Override public void run() {
                if (state != STATE_SPEAKING || segments == null) return;
                if (!isCurrentGeneration(utteranceId)) return;
                int idx = parseIndex(utteranceId);
                if (idx < 0) return;
                if (idx >= segments.size() - 1) {

                    state = STATE_IDLE;
                    cancelStartWatchdog();
                    postPlaybackFailed("朗读中断（语音引擎出错）");
                } else {

                    speakNext(TextToSpeech.QUEUE_ADD);
                }
            }
        });
    }

    private void postPlaybackFailed(final String reason) {
        main.post(new Runnable() {
            @Override public void run() {
                if (listener != null) listener.onPlaybackFailed(reason);
            }
        });
    }

    private void postUnavailable(final String reason) {
        main.post(new Runnable() {
            @Override public void run() { if (listener != null) listener.onUnavailable(reason); }
        });
    }

    private static int clampIndex(int idx, int size) {
        if (size <= 0) return 0;
        return Math.max(0, Math.min(idx, size - 1));
    }
}
