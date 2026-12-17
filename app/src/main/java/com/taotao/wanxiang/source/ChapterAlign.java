package com.taotao.wanxiang.source;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ChapterAlign {

    private ChapterAlign() {
    }

    public static int[] align(List<String> mainTitles, List<String> backupTitles) {
        int n = mainTitles == null ? 0 : mainTitles.size();
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = -1;
        }
        if (n == 0 || backupTitles == null || backupTitles.isEmpty()) {
            return out;
        }

        Map<String, List<Integer>> byNorm = new HashMap<String, List<Integer>>();
        for (int j = 0; j < backupTitles.size(); j++) {
            String t = SourceChanger.normalize(backupTitles.get(j));
            if (t.isEmpty()) {
                continue;
            }
            List<Integer> q = byNorm.get(t);
            if (q == null) {
                q = new ArrayList<Integer>();
                byNorm.put(t, q);
            }
            q.add(j);
        }
        boolean[] used = new boolean[backupTitles.size()];
        for (int i = 0; i < n; i++) {
            String t = SourceChanger.normalize(mainTitles.get(i));
            if (t.isEmpty()) {
                continue;
            }
            List<Integer> q = byNorm.get(t);
            if (q != null && !q.isEmpty()) {
                int j = q.remove(0);
                out[i] = j;
                used[j] = true;
            }
        }

        if (backupTitles.size() == n) {
            for (int i = 0; i < n; i++) {
                if (out[i] < 0 && !used[i]
                        && !SourceChanger.normalize(mainTitles.get(i)).isEmpty()
                        && !SourceChanger.normalize(backupTitles.get(i)).isEmpty()) {
                    out[i] = i;
                    used[i] = true;
                }
            }
        }
        return out;
    }
}
