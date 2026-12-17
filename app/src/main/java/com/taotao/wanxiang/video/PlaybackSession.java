package com.taotao.wanxiang.video;

public final class PlaybackSession {

    public enum EndedDecision {
        DROP, SAVE_AND_ADVANCE
    }

    public enum ErrorDecision {
        DROP, HANDLE
    }

    private int generation;
    private int loadedGeneration = -1;
    private int loadedLine = -1;
    private int loadedEpisode = -1;
    private String loadedLineName = "";
    private String loadedEpisodeName = "";
    private boolean loadedReady;
    private boolean endedHandled;
    private long resumePositionMs;
    private int resumeGeneration = -1;
    private boolean userIntent = true;
    private boolean pagePlayable = true;

    public int generation() {
        return generation;
    }

    public int requestSwitch() {
        generation++;
        return generation;
    }

    public boolean isCurrent(int gen) {
        return gen == generation;
    }

    public void beginLoad(int line, int episode, String lineName, String episodeName) {
        loadedLine = line;
        loadedEpisode = episode;
        loadedLineName = lineName == null ? "" : lineName;
        loadedEpisodeName = episodeName == null ? "" : episodeName;
        loadedGeneration = generation;
        loadedReady = false;
        endedHandled = false;
    }

    public boolean hasLoadedMedia() {
        return loadedGeneration == generation && loadedLine >= 0;
    }

    public boolean onReady() {
        if (!hasLoadedMedia()) {
            return false;
        }
        loadedReady = true;
        return true;
    }

    public EndedDecision onEnded() {
        if (!hasLoadedMedia() || !loadedReady || endedHandled) {
            return EndedDecision.DROP;
        }
        endedHandled = true;
        return EndedDecision.SAVE_AND_ADVANCE;
    }

    public ErrorDecision onError() {
        return hasLoadedMedia() ? ErrorDecision.HANDLE : ErrorDecision.DROP;
    }

    public boolean canSaveProgress() {
        return hasLoadedMedia() && loadedReady;
    }

    public int loadedLine() {
        return loadedLine;
    }

    public int loadedEpisode() {
        return loadedEpisode;
    }

    public String loadedLineName() {
        return loadedLineName;
    }

    public String loadedEpisodeName() {
        return loadedEpisodeName;
    }

    public void setResume(long positionMs) {
        resumePositionMs = Math.max(0, positionMs);
        resumeGeneration = generation;
    }

    public long consumeResume() {
        if (!loadedReady || resumeGeneration != generation) {
            return 0;
        }
        long value = resumePositionMs;
        resumePositionMs = 0;
        resumeGeneration = -1;
        return value;
    }

    public void setUserIntent(boolean intent) {
        userIntent = intent;
    }

    public boolean userIntent() {
        return userIntent;
    }

    public void setPagePlayable(boolean playable) {
        pagePlayable = playable;
    }

    public boolean pagePlayable() {
        return pagePlayable;
    }

    public boolean shouldPlay() {
        return userIntent && pagePlayable;
    }
}
