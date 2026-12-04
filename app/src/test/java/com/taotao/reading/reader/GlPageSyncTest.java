package com.taotao.reading.reader;

import com.taotao.reading.reader.GlPageSync.Action;

/**
 * GlPageSync 同步决策测试（v1.5.0）：GL 卷页与阅读器的页索引双向同步。
 * 覆盖：初始 PUSH、GL 翻页 PULL、程序化翻页 PUSH、两侧同动阅读器优先、
 * 无页数不动作、切章页数变化时索引夹紧。
 * 纯逻辑 main 断言（与工程其他 *Test 同口径，失败抛 AssertionError）。
 */
public class GlPageSyncTest {

    private static int checks = 0;

    private static void eq(Object expected, Object actual, String msg) {
        checks++;
        if (!expected.equals(actual)) {
            throw new AssertionError(msg + " expected=" + expected + " actual=" + actual);
        }
    }

    public static void main(String[] args) {
        // 1) 初始未同步：阅读器是真源 -> PUSH 到阅读器索引
        GlPageSync s = new GlPageSync();
        eq(Action.PUSH_TO_GL, s.decide(0, 3, 10), "init push");
        eq(3, s.targetIndex(), "init target");
        // 同步后两侧一致 -> NONE
        eq(Action.NONE, s.decide(3, 3, 10), "steady none");
        eq(3, s.syncedIndex(), "steady synced");

        // 2) 用户在 GL 里翻页（只有 GL 动）-> PULL 回写
        eq(Action.PULL_FROM_GL, s.decide(4, 3, 10), "gl flip pull");
        eq(4, s.targetIndex(), "pull target");
        eq(Action.NONE, s.decide(4, 4, 10), "after pull none");
        // GL 回翻同理
        eq(Action.PULL_FROM_GL, s.decide(3, 4, 10), "gl back pull");
        eq(3, s.targetIndex(), "pull back target");

        // 3) 程序化翻页（只有阅读器动，如自动阅读/TTS）-> PUSH
        eq(Action.PUSH_TO_GL, s.decide(3, 4, 10), "auto push");
        eq(4, s.targetIndex(), "push target");

        // 4) 两侧都动且不一致（GL 动画中程序化翻页）-> 阅读器优先 PUSH
        eq(Action.PUSH_TO_GL, s.decide(5, 6, 10), "both moved reader wins");
        eq(6, s.targetIndex(), "both moved target");

        // 5) 无页数（空章）-> NONE 且不推进
        GlPageSync empty = new GlPageSync();
        eq(Action.NONE, empty.decide(0, 0, 0), "empty none");
        eq(-1, empty.syncedIndex(), "empty unsynced");

        // 6) reset 后重新以阅读器为准
        s.reset();
        eq(Action.PUSH_TO_GL, s.decide(6, 2, 10), "after reset push");
        eq(2, s.targetIndex(), "after reset target");

        // 7) 切章页数变小：索引夹紧后再比较（GL 残留旧索引 8，新章只有 5 页）
        GlPageSync cut = new GlPageSync();
        eq(Action.PUSH_TO_GL, cut.decide(0, 4, 5), "cut init push"); // synced=4
        eq(Action.NONE, cut.decide(8, 4, 5), "gl overflow clamped to 4 == reader");
        // GL 索引夹紧后与 synced 不同且阅读器没动 -> PULL 到夹紧值
        GlPageSync cut2 = new GlPageSync();
        eq(Action.PUSH_TO_GL, cut2.decide(0, 2, 5), "cut2 init push"); // synced=2
        eq(Action.PULL_FROM_GL, cut2.decide(9, 2, 5), "gl clamped pull");
        eq(4, cut2.targetIndex(), "gl clamped target");

        // 8) 负索引夹紧到 0（夹紧后两侧同为 0，初始即达成一致）
        GlPageSync neg = new GlPageSync();
        eq(Action.NONE, neg.decide(-3, 0, 5), "neg clamped agree");
        eq(0, neg.syncedIndex(), "neg synced 0");
        eq(Action.NONE, neg.decide(-1, 0, 5), "neg clamped none");

        System.out.println("GlPageSyncTest ALL OK (" + checks + " checks)");
    }
}
