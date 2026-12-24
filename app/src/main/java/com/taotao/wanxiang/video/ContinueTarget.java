package com.taotao.wanxiang.video;

import com.taotao.wanxiang.ui.HomeLogic;

import java.util.List;

public final class ContinueTarget {
    public final int line;
    public final int episode;

    public final ResumeResolver.Snapshot resume;

    private ContinueTarget(int line, int episode, ResumeResolver.Snapshot resume) {
        this.resume = resume;
        this.line = line;
        this.episode = episode;
    }

    public static ContinueTarget resolve(WatchEntry entry, List<EpisodeParser.PlayLine> lines) {
        if (entry == null || entry.episodeName == null || entry.episodeName.trim().isEmpty()) return null;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < lines.size(); i++) {
                EpisodeParser.PlayLine line = lines.get(i);
                if (java.util.Objects.equals(line.name, entry.lineName) != (pass == 0)) continue;
                int episode = EpisodeMatcher.match(entry.episodeName, 0, line.episodes);
                if (episode < 0) continue;
                if (HomeLogic.isVideoFinished(entry.positionMs, entry.durationMs)) {
                    if (episode + 1 >= line.episodes.size()) return null;
                    return new ContinueTarget(i, episode + 1, null);
                }
                return new ContinueTarget(i, episode, new ResumeResolver.Snapshot(
                        entry.positionMs, entry.durationMs));
            }
        }
        return null;
    }
}
