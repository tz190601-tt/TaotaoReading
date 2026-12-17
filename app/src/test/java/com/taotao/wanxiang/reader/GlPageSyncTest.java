package com.taotao.wanxiang.reader;

import com.taotao.wanxiang.reader.GlPageSync.Action;

public class GlPageSyncTest {

    private static int checks = 0;

    private static void eq(Object expected, Object actual, String msg) {
        checks++;
        if (!expected.equals(actual)) {
            throw new AssertionError(msg + " expected=" + expected + " actual=" + actual);
        }
    }

    public static void main(String[] args) {

        GlPageSync s = new GlPageSync();
        eq(Action.PUSH_TO_GL, s.decide(0, 3, 10), "init push");
        eq(3, s.targetIndex(), "init target");

        eq(Action.NONE, s.decide(3, 3, 10), "steady none");
        eq(3, s.syncedIndex(), "steady synced");

        eq(Action.PULL_FROM_GL, s.decide(4, 3, 10), "gl flip pull");
        eq(4, s.targetIndex(), "pull target");
        eq(Action.NONE, s.decide(4, 4, 10), "after pull none");

        eq(Action.PULL_FROM_GL, s.decide(3, 4, 10), "gl back pull");
        eq(3, s.targetIndex(), "pull back target");

        eq(Action.PUSH_TO_GL, s.decide(3, 4, 10), "auto push");
        eq(4, s.targetIndex(), "push target");

        eq(Action.PUSH_TO_GL, s.decide(5, 6, 10), "both moved reader wins");
        eq(6, s.targetIndex(), "both moved target");

        GlPageSync empty = new GlPageSync();
        eq(Action.NONE, empty.decide(0, 0, 0), "empty none");
        eq(-1, empty.syncedIndex(), "empty unsynced");

        s.reset();
        eq(Action.PUSH_TO_GL, s.decide(6, 2, 10), "after reset push");
        eq(2, s.targetIndex(), "after reset target");

        GlPageSync cut = new GlPageSync();
        eq(Action.PUSH_TO_GL, cut.decide(0, 4, 5), "cut init push");
        eq(Action.NONE, cut.decide(8, 4, 5), "gl overflow clamped to 4 == reader");

        GlPageSync cut2 = new GlPageSync();
        eq(Action.PUSH_TO_GL, cut2.decide(0, 2, 5), "cut2 init push");
        eq(Action.PULL_FROM_GL, cut2.decide(9, 2, 5), "gl clamped pull");
        eq(4, cut2.targetIndex(), "gl clamped target");

        GlPageSync neg = new GlPageSync();
        eq(Action.NONE, neg.decide(-3, 0, 5), "neg clamped agree");
        eq(0, neg.syncedIndex(), "neg synced 0");
        eq(Action.NONE, neg.decide(-1, 0, 5), "neg clamped none");

        System.out.println("GlPageSyncTest ALL OK (" + checks + " checks)");
    }
}
