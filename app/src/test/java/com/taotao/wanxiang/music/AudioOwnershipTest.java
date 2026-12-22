package com.taotao.wanxiang.music;

import java.util.concurrent.atomic.AtomicInteger;

public class AudioOwnershipTest {
    private static int failed;
    private static void check(String name, boolean ok) {
        if (!ok) { failed++; System.out.println("FAIL " + name); }
    }
    public static void main(String[] args) {
        AtomicInteger seen = new AtomicInteger(-1);
        AudioOwnership.Listener listener = seen::set;
        AudioOwnership.addListener(listener);
        long g1 = AudioOwnership.claim(AudioOwnership.OWNER_MUSIC);
        check("claim music", AudioOwnership.owner() == AudioOwnership.OWNER_MUSIC
                && AudioOwnership.isCurrent(AudioOwnership.OWNER_MUSIC, g1)
                && seen.get() == AudioOwnership.OWNER_MUSIC);
        long g2 = AudioOwnership.claim(AudioOwnership.OWNER_VIDEO);
        check("claim video invalidates", g2 > g1
                && !AudioOwnership.isCurrent(AudioOwnership.OWNER_MUSIC, g1));
        AudioOwnership.release(AudioOwnership.OWNER_MUSIC);
        check("release wrong owner no-op",
                AudioOwnership.owner() == AudioOwnership.OWNER_VIDEO);
        AudioOwnership.release(AudioOwnership.OWNER_VIDEO);
        check("release", AudioOwnership.owner() == AudioOwnership.OWNER_NONE);
        AudioOwnership.removeListener(listener);
        System.out.println("AudioOwnershipTest failed=" + failed);
        if (failed > 0) System.exit(1);
    }
}
