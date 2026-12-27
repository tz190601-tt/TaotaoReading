package com.taotao.wanxiang.music;

import java.util.HashSet;
import java.util.List;

public final class LibraryQueueTest {
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    public static void main(String[] args) {
        MusicLogic.QueueState queue = new MusicLogic.QueueState();
        List<Long> original = List.of(2L, 1L, 2L, 1L, 3L);
        queue.setQueue(List.of(41L, 42L, 43L, 44L, 45L), original, 3);
        queue.history.addAll(List.of(0, 1, 2, 3));
        check(!queue.removeTrack(2), "keep selected duplicate");
        check(queue.trackIds.equals(List.of(1L, 1L, 3L)), "remove all occurrences");
        check(queue.entryIds.equals(List.of(42L, 44L, 45L)), "keep stable entry IDs");
        check(queue.history.equals(List.of(0, 1)) && queue.currentIndex == 1, "remap history");
        queue.append(4L);
        check(queue.restoreTrack(2, original).equals(List.of(0, 2)), "undo positions");
        check(queue.trackIds.equals(List.of(2L, 1L, 2L, 1L, 3L, 4L)), "retain append");
        check(queue.currentIndex == 3 && queue.currentTrackId() == 1, "keep same occurrence");
        check(queue.restoreTrack(2, original).isEmpty(), "undo only once");
        check(new HashSet<>(queue.shuffleOrder).size() == queue.size()
                && queue.shuffleOrder.get(queue.shufflePos) == queue.currentIndex, "shuffle aligned");
        check(queue.removeTrack(1) && queue.currentTrackId() == 3, "select following track");
        queue.setQueue(null, List.of(8L, 9L), 1);
        check(queue.restoreTrack(2, original).isEmpty(), "leave replacement queue alone");
        queue.setQueue(null, List.of(2L, 2L), 0);
        check(queue.removeTrack(2) && queue.size() == 0 && queue.currentIndex == -1,
                "empty after removing last track");
        check(queue.restoreTrack(2, List.of(2L, 2L)).equals(List.of(0, 1)), "restore empty queue");
        System.out.println("LibraryQueueTest passed");
    }
}
