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
 * utteranceId 用「播放代次:片段下标」；每次 beginAt 重排时代次自增，
 * 迟到的旧代次回调一律丢弃（防重播/切段后误判读完或多补排）。
 * onStart 记当前片，onDone 补排一片，最后一片 onDone 回调 onFinished。
 * onError 与 speak() 同步失败都按「跳过该片」处理防卡死。</p>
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
    private boolean destroyed = false;

    // v2.2.1 引擎探测：不再只认系统默认引擎（国内 ROM 默认引擎常缺中文
    // 语音数据，机上其他引擎可能支持）。逐个实例化全部引擎探测中文，
    // 探测中的实例放 probeInstance，与正式播放用的 tts 分开管理；
    // probeSeq 每次创建实例自增，未就绪就被 shutdown 的实例其迟到
    // onInit 回调按序号丢弃。
    private TextToSpeech probeInstance;
    private int probeSeq = 0;
    private List<String> probeQueue; // 尚未探测的引擎名（已排除默认引擎）
    private int detectedEngineCount = -1; // -1=尚未枚举
    private boolean noChineseEngine = false;
    private int generation = 0;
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
        if (appContext == null) {
            unavailable = true;
            postUnavailable("语音引擎初始化失败：context is null");
            return;
        }
        createEngine(null); // 先探默认引擎，onInit 里再枚举其余引擎排队
    }

    private static String errText(Throwable e) {
        String m = e == null ? null : e.getMessage();
        return m == null || m.isEmpty() ? "未知错误" : m;
    }

    /** 创建一个探测实例（engineName=null 为系统默认引擎）。 */
    private void createEngine(final String engineName) {
        final int seq = ++probeSeq;
        try {
            TextToSpeech.OnInitListener l = new TextToSpeech.OnInitListener() {
                @Override public void onInit(int status) { handleEngineInit(seq, status); }
            };
            probeInstance = engineName == null
                    ? new TextToSpeech(appContext, l)
                    : new TextToSpeech(appContext, l, engineName);
        } catch (Throwable e) {
            // 该引擎实例都建不出来：视同不支持，继续探下一个
            probeInstance = null;
            main.post(new Runnable() {
                @Override public void run() {
                    if (seq == probeSeq && !destroyed) probeNext();
                }
            });
        }
    }

    private void handleEngineInit(int seq, int status) {
        if (seq != probeSeq) {
            // 已被更新的探测取代：旧实例在切换时已 shutdown，迟到回调直接丢弃
            return;
        }
        if (destroyed) {
            // shutdown 已先行：迟到的初始化回调直接释放探测实例、静默返回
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

    /** 首次回调时枚举全部引擎：计数 + 把非默认引擎排进待探测队列。 */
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

    /** 释放当前探测实例，转探队列里的下一个；队列空了即全部引擎都不支持中文。 */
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

    /**
     * 中文可用性判定：接受 LANG_AVAILABLE 与 LANG_COUNTRY_AVAILABLE
     * （含 VAR 变体级）——旧实现只认 setLanguage 的精确成功，国内 ROM
     * 引擎常回报国家级可用而被误判。isLanguageAvailable 先行，
     * setLanguage 实际落位成功才算数。
     */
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

    /** 全部引擎都不支持中文：置标志并给出带引擎数的现状文案（UI 层据此给「去设置」）。 */
    private void failNoChinese() {
        unavailable = true;
        noChineseEngine = true;
        int n = Math.max(0, detectedEngineCount);
        postUnavailable(n == 0
                ? "设备上未检测到语音引擎（共 0 个），请到系统文字转语音设置中安装语音引擎与中文语音数据后重试"
                : "已检测设备上的 " + n + " 个语音引擎，均不支持中文（缺少中文语音数据），可到系统文字转语音设置中切换引擎或下载中文语音数据后重试");
    }

    /** 探测命中：给正式实例挂进度监听并走原就绪流程（回调 + 暂存 start 自动执行）。 */
    private void finishReady() {
        try {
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
        if (destroyed) {
            // 已 shutdown 的播放器不再接受播放：明确回调不可用，
            // 而不是走「暂存待就绪」分支永远等不到 onInit
            postUnavailable("朗读已关闭");
            return;
        }
        if (segs == null || segs.isEmpty()) return;
        rate = speechRate > 0 ? speechRate : 1.0f;
        if (!ready || tts == null) {
            if (unavailable) return;
            // 尚未就绪：暂存，等引擎探测命中后由 finishReady 自动开始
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
        generation++; // 新一轮排队：旧队列 utterance 的迟到回调按代次丢弃
        try { tts.setSpeechRate(rate); } catch (Throwable ignored) {}
        state = STATE_SPEAKING;
        currentIndex = at;
        nextToQueue = at;
        speakNext(TextToSpeech.QUEUE_FLUSH);
        while (nextToQueue < segments.size() && nextToQueue - at < WINDOW) {
            speakNext(TextToSpeech.QUEUE_ADD);
        }
    }

    private String utteranceId(int idx) {
        return generation + ":" + idx;
    }

    private void speakNext(int queueMode) {
        // speak() 同步返回 ERROR（或抛异常）时该片不会有任何进度回调：
        // 按「该片出错」就地处理——跳过补排下一片；最后一片失败则收尾，
        // 避免队列里一片都没有却永远停在 SPEAKING 的无声卡死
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
                if (listener != null) listener.onStopped();
                return;
            }
            queueMode = TextToSpeech.QUEUE_ADD; // 首片 FLUSH 已失败，后续改追加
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
        if (state == STATE_PAUSED) {
            currentIndex = target;
            notifySegmentSelected(target); // 暂停态切段也要让 UI 跟随，否则像按钮失效
            return;
        }
        if (!ready || tts == null) return;
        beginAt(target);
    }

    public void prev() {
        if (segments == null || segments.isEmpty()) return;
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
        destroyed = true;
        probeSeq++; // 让在途的探测回调全部作废
        stop();
        try { if (tts != null) tts.shutdown(); } catch (Throwable ignored) {}
        tts = null;
        try { if (probeInstance != null) probeInstance.shutdown(); } catch (Throwable ignored) {}
        probeInstance = null;
        ready = false;
    }

    /** 本次不可用是否属于「全部引擎都不支持中文」（UI 层据此给出去设置入口）。 */
    public boolean isNoChineseEngine() { return noChineseEngine; }

    /** 枚举到的引擎总数（-1=尚未枚举完成）。 */
    public int getDetectedEngineCount() { return detectedEngineCount; }

    // ---------- 状态查询 ----------

    public boolean isSpeaking() { return state == STATE_SPEAKING; }
    public boolean isPaused() { return state == STATE_PAUSED; }
    public boolean isReady() { return ready; }
    public int getCurrentIndex() { return currentIndex; }

    // ---------- Utterance 回调（可能在非主线程，切主线程处理） ----------

    /** 解析 utteranceId 的代次部分；格式不符（旧格式/外部 id）返回 -1。 */
    private static int parseGeneration(String utteranceId) {
        if (utteranceId == null) return -1;
        int colon = utteranceId.indexOf(':');
        if (colon <= 0) return -1;
        try { return Integer.parseInt(utteranceId.substring(0, colon)); }
        catch (Exception e) { return -1; }
    }

    /** 解析 utteranceId 的片段下标部分；格式不符返回 -1。 */
    private static int parseIndex(String utteranceId) {
        if (utteranceId == null) return -1;
        int colon = utteranceId.indexOf(':');
        String tail = colon < 0 ? utteranceId : utteranceId.substring(colon + 1);
        try { return Integer.parseInt(tail); } catch (Exception e) { return -1; }
    }

    /** 代次校验：重排（beginAt）后旧队列的迟到回调代次不符，直接丢弃。 */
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
                if (!isCurrentGeneration(utteranceId)) return;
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
