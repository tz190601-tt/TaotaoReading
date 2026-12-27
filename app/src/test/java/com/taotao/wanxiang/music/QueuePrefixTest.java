package com.taotao.wanxiang.music;

import java.util.List;

public final class QueuePrefixTest {
    public static void main(String[] args) {
        List<Long> old = List.of(3001L, 3002L, 3001L);
        if (MusicDao.sharedPrefix(old, List.of(3001L, 3002L, 3001L, 3004L)) != 3
                || MusicDao.sharedPrefix(old, List.of(3001L, 3002L)) != 2
                || MusicDao.sharedPrefix(old, List.of(3001L, 3001L, 3002L)) != 1
                || MusicDao.sharedPrefix(old, List.of(3002L)) != 0
                || MusicDao.sharedPrefix(List.of(), old) != 0) {
            throw new AssertionError("队列前缀必须按曲目 ID 和次序比较");
        }
    }
}
