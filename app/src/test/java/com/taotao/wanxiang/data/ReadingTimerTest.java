package com.taotao.wanxiang.data;

import java.util.List;

public final class ReadingTimerTest {

    private static int failures = 0;

    private ReadingTimerTest() {
    }

    private static void check(String name, long expected, long actual) {
        if (expected == actual) {
            System.out.println("ok - " + name);
        } else {
            failures++;
            System.out.println("FAIL - " + name + " expected=" + expected + " actual=" + actual);
        }
    }

    private static long totalMs(List<long[]> intervals) {
        long sum = 0;
        for (long[] interval : intervals) {
            sum += interval[1] - interval[0];
        }
        return sum;
    }

    public static void main(String[] args) {
        long minute = 60 * 1000L;

        ReadingTimer active = new ReadingTimer(ReadingTimer.TEXT_IDLE_LIMIT_MS,
                ReadingTimer.IDLE_GRACE_MS);
        active.start(0);
        active.interaction(minute);
        active.interaction(2 * minute);
        check("heartbeat active flush", 150 * 1000L, totalMs(active.heartbeat(150 * 1000L)));
        check("heartbeat no double count", 0, totalMs(active.heartbeat(150 * 1000L)));
        check("pause settles remainder", 30 * 1000L, totalMs(active.pause(3 * minute)));
        check("pause again empty", 0, totalMs(active.pause(4 * minute)));

        ReadingTimer idle = new ReadingTimer(ReadingTimer.TEXT_IDLE_LIMIT_MS,
                ReadingTimer.IDLE_GRACE_MS);
        idle.start(0);
        check("heartbeat capped at grace", 2 * minute, totalMs(idle.heartbeat(4 * minute)));
        check("idle pause adds nothing past grace", 0, totalMs(idle.pause(10 * minute)));

        ReadingTimer slowPage = new ReadingTimer(ReadingTimer.TEXT_IDLE_LIMIT_MS,
                ReadingTimer.IDLE_GRACE_MS);
        slowPage.start(0);
        check("slow page heartbeat capped", 2 * minute,
                totalMs(slowPage.heartbeat(3 * minute)));
        slowPage.interaction(4 * minute);
        check("slow page gap credited on turn", 2 * minute,
                totalMs(slowPage.heartbeat(4 * minute)));
        check("slow page pause remainder", minute, totalMs(slowPage.pause(5 * minute)));

        ReadingTimer resumed = new ReadingTimer(ReadingTimer.COMIC_IDLE_LIMIT_MS,
                ReadingTimer.IDLE_GRACE_MS);
        resumed.start(0);
        resumed.interaction(10 * minute);
        check("idle gap before resume not counted", 2 * minute,
                totalMs(resumed.heartbeat(10 * minute)));
        resumed.interaction(11 * minute);
        check("after resume counts again", 2 * minute, totalMs(resumed.pause(12 * minute)));

        ReadingTimer boundary = new ReadingTimer(ReadingTimer.TEXT_IDLE_LIMIT_MS,
                ReadingTimer.IDLE_GRACE_MS);
        boundary.start(0);
        check("pause exactly at idle limit counts full", 5 * minute,
                totalMs(boundary.pause(5 * minute)));
        ReadingTimer pastBoundary = new ReadingTimer(ReadingTimer.TEXT_IDLE_LIMIT_MS,
                ReadingTimer.IDLE_GRACE_MS);
        pastBoundary.start(0);
        check("pause past idle limit counts grace only", 2 * minute,
                totalMs(pastBoundary.pause(5 * minute + 1)));

        ReadingTimer restarted = new ReadingTimer(ReadingTimer.TEXT_IDLE_LIMIT_MS,
                ReadingTimer.IDLE_GRACE_MS);
        restarted.start(0);
        check("first session", minute, totalMs(restarted.pause(minute)));
        restarted.start(10 * minute);
        check("second session independent", 2 * minute,
                totalMs(restarted.pause(12 * minute)));

        if (failures > 0) {
            throw new AssertionError(failures + " checks failed");
        }
        System.out.println("ReadingTimerTest OK");
    }
}
