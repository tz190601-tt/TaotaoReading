package com.taotao.reading.source;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 多源交叉校验的目录对齐（纯逻辑，v1.6.0）：把备用源目录对齐到主源目录。
 *
 * <p>口径：先按 {@link SourceChanger#normalize} 归一化标题精确匹配（剥空白、
 * 书名号、括号与连字符家族——「第10章（上）」与「第10章-上」视为同章）；
 * 标题没对上的章，若两边章数相等，按同序位兜底；仍对不上的记 -1，
 * 调用方视该备用源在该章缺章。同一备用章被精确命中后不重复分配。</p>
 */
public final class ChapterAlign {

    private ChapterAlign() {
    }

    /**
     * @return 长度等于 mainTitles 的数组：main[i] 对应的备用目录下标，无对应为 -1。
     */
    public static int[] align(List<String> mainTitles, List<String> backupTitles) {
        int n = mainTitles == null ? 0 : mainTitles.size();
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            out[i] = -1;
        }
        if (n == 0 || backupTitles == null || backupTitles.isEmpty()) {
            return out;
        }
        // 归一化标题 → 备用下标队列（同名多章按出现顺序逐个分配）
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
        // 序位兜底：两边章数相等时，未命中的主章按同序位取（该位未被占用才行）
        // v2.0.1：兜底也要求两边归一化标题都非空——精确阶段明确跳过空标题，
        // 原先兜底不查，空标题章会被同序位误配到不相干的备用章上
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
