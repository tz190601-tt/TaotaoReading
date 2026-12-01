package com.taotao.reading.reader;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 听书播放器：封装 {@link TextToSpeech}，按片段队列朗读并预排窗口。
 *
 * <p>状态机：IDLE / SPEAKING / PAUSED。初始化异步，任何异常都走
 * {@link Listener#onUnavailable(String)}，绝不向外抛。所有 Listener 回调都切到主线程。
 * utteranceId 用片段下标字符串；onStart 记当前片，onDone 补排一片，
 * 最后一片 onDone 回调 onFinished。onError 按「跳过该片」处理防卡死。</p>
 */
public class TtsPlayer {

    public interface Listener {
        void onReady();
        void onUnavailable(String reason);
        void onSegmentStart(int index);
        void onFinished();
        void onStopped();
    }

    private static final int STATE_IDLE = 0;
    private static final int STATE_SPEAKING = 1;
    private static final int STATE_PAUSED = 2;
    private static final int WINDOW = 5; // 预排窗口（首片 + 后续至多共 5 片在队列中）

    private final Context appContext;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());

    private TextToSpeech tts;
    private boolean ready = false;
    private boolean unavailable = false;
    private int state = STATE_IDLE;

    private List<TtsSegmenter.Segment> segments;
    private int currentIndex = -1;
    private int nextToQueue = -1; // 下一个尚未入队的片段下标
    private float rate = 1.0f;

    // 就绪前收到的 start 请求，就绪后自动执行
    private List<TtsSegmenter.Segment> pendingSegments;
    private int pendingFrom = 0;
    private float pendingRate = 1.0f;
    private boolean hasPending = false;

    public TtsPlayer(Context ctx, Listener listener) {
        this.appContext = ctx == null ? null : ctx.getApplicationContext();
        this.listener = listener;
        try {
            if (appContext == null) throw new IllegalStateException("context is null");
            tts = new TextToSpeech(appContext, new TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) { handleInit(status); }
            });
        } catch (Throwable e) {
            unavailable = true;
            postUnavailable("语音引擎初始化失败：" + errText(e));
        }
    }

    private static String errText(Throwable e) {
        String m = e == null ? null : e.getMessage();
        return m == null || m.isEmpty() ? "未知错误" : m;
    }

    private void handleInit(int status) {
        if (status != TextToSpeech.SUCCESS || tts == null) {
            unavailable = true;
            postUnavailable("设备缺少中文语音数据或语音引擎不可用");
            return;
        }
        try {
            int r = tts.setLanguage(Locale.SIMPLIFIED_CHINESE);
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                r = tts.setLanguage(Locale.CHINESE);
            }
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                unavailable = true;
                postUnavailable("设备缺少中文语音数据，请到系统设置中安装中文语音后重试");
                return;
            }
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) { handleStart(utteranceId); }
                @Override public void onDone(String utteranceId) { handleDone(utteranceId); }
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

    // ---------- 播放控制 ----------

    public void start(List<TtsSegmenter.Segment> segs, int fromIndex, float speechRate) {
        if (segs == null || segs.isEmpty()) return;
        rate = speechRate > 0 ? speechRate : 1.0f;
        if (!ready || tts == null) {
            if (unavailable) return;
            // 尚未就绪：暂存，等 onInit 成功后由 handleInit 自动开始
            pendingSegments = new ArrayList<TtsSegmenter.Segment>(segs);
            pendingFrom = clampIndex(fromIndex, segs.size());
            pendingRate = rate;
            hasPending = true;
            return;
        }
        segments = new ArrayList<TtsSegmenter.Segment>(segs);
        beginAt(clampIndex(fromIndex, segments.size()));
    }

    /** 从下标 at 重新起播：FLUSH 首片 + ADD 预排至窗口上限。调用方须保证 ready。 */
    private void beginAt(int at) {
        if (tts == null || segments == null || segments.isEmpty()) return;
        try { tts.setSpeechRate(rate); } catch (Throwable ignored) {}
        state = STATE_SPEAKING;
        currentIndex = at;
        nextToQueue = at;
        speakNext(TextToSpeech.QUEUE_FLUSH);
        while (nextToQueue < segments.size() && nextToQueue - at < WINDOW) {
            speakNext(TextToSpeech.QUEUE_ADD);
        }
    }

    private void speakNext(int queueMode) {
        if (tts == null || segments == null || nextToQueue < 0 || nextToQueue >= segments.size()) return;
        int idx = nextToQueue;
        nextToQueue++;
        try {
            Bundle params = new Bundle();
            tts.speak(segments.get(idx).text, queueMode, params, String.valueOf(idx));
        } catch (Throwable ignored) {
            // 单片 speak 失败不应崩溃；进度回调缺失时由 onError/后续片兜底
        }
    }

    public void pause() {
        if (state != STATE_SPEAKING) return;
        // 先置 PAUSED 再 stop：stop 触发的 onDone/onError 会因状态不符被忽略，currentIndex 即为续播点
        state = STATE_PAUSED;
        try { if (tts != null) tts.stop(); } catch (Throwable ignored) {}
    }

    public void resume() {
        if (state != STATE_PAUSED || segments == null || segments.isEmpty()) return;
        if (!ready || tts == null) return;
        beginAt(clampIndex(currentIndex, segments.size()));
    }

    public void next() {
        if (segments == null || segments.isEmpty()) return;
        int target = currentIndex + 1;
        if (target >= segments.size()) return;
        if (state == STATE_PAUSED) { currentIndex = target; return; }
        if (!ready || tts == null) return;
        beginAt(target);
    }

    public void prev() {
        if (segments == null || segments.isEmpty()) return;
        int target = Math.max(0, currentIndex - 1);
        if (state == STATE_PAUSED) { currentIndex = target; return; }
        if (!ready || tts == null) return;
        beginAt(target);
    }

    public void setRate(float newRate) {
        if (newRate > 0) rate = newRate;
        if (state == STATE_SPEAKING && ready && tts != null && segments != null && !segments.isEmpty()) {
            beginAt(clampIndex(currentIndex, segments.size())); // 从当前片重播使新语速立即生效
        }
    }

    /** 停止并回到 IDLE；不回调 onFinished。 */
    public void stop() {
        hasPending = false;
        pendingSegments = null;
        state = STATE_IDLE;
        try { if (tts != null) tts.stop(); } catch (Throwable ignored) {}
    }

    public void shutdown() {
        stop();
        try { if (tts != null) tts.shutdown(); } catch (Throwable ignored) {}
        tts = null;
        ready = false;
    }

    // ---------- 状态查询 ----------

    public boolean isSpeaking() { return state == STATE_SPEAKING; }
    public boolean isPaused() { return state == STATE_PAUSED; }
    public boolean isReady() { return ready; }
    public int getCurrentIndex() { return currentIndex; }

    // ---------- Utterance 回调（可能在非主线程，切主线程处理） ----------

    private static int parseIndex(String utteranceId) {
        try { return Integer.parseInt(utteranceId); } catch (Exception e) { return -1; }
    }

    private void handleStart(final String utteranceId) {
        main.post(new Runnable() {
            @Override public void run() {
                if (state != STATE_SPEAKING) return;
                int idx = parseIndex(utteranceId);
                if (idx < 0) return;
                currentIndex = idx;
                if (listener != null) listener.onSegmentStart(idx);
            }
        });
    }

    private void handleDone(final String utteranceId) {
        main.post(new Runnable() {
            @Override public void run() {
                if (state != STATE_SPEAKING || segments == null) return;
                int idx = parseIndex(utteranceId);
                if (idx < 0) return;
                if (idx >= segments.size() - 1) {
                    state = STATE_IDLE;
                    if (listener != null) listener.onFinished();
                } else {
                    // 补排一片，保持窗口
                    speakNext(TextToSpeech.QUEUE_ADD);
                }
            }
        });
    }

    private void handleError(final String utteranceId) {
        main.post(new Runnable() {
            @Override public void run() {
                if (state != STATE_SPEAKING || segments == null) return;
                int idx = parseIndex(utteranceId);
                if (idx < 0) return;
                if (idx >= segments.size() - 1) {
                    // 最后一片出错：以 onStopped 收尾，避免卡在 SPEAKING
                    state = STATE_IDLE;
                    if (listener != null) listener.onStopped();
                } else {
                    // 跳过出错片：补排下一片（已入队片段会继续自然播放）
                    speakNext(TextToSpeech.QUEUE_ADD);
                }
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
