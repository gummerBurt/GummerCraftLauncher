package com.gummer.launcher.manage;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** 26.12.2026 (#692): без інтернету «мода немає» казати не можна, відповідь тоді невідома. */
public class FriendModAnswerTest {
    private static final long NOW = 1_000_000L;

    @Test
    public void silentSitesAreNotNone() {
        assertNull(FriendPlay.netAnswer(null));
        long[] v = FriendPlay.netRemember(null, false, true, NOW);
        assertNull(FriendPlay.netAnswer(v));
        assertEquals(NOW + 60_000L, v[1]); // питати знову за хвилину, а не на кожне малювання
        assertNull(FriendPlay.netAnswer(FriendPlay.netRemember(new long[]{0, 0}, false, true, NOW)));
    }

    @Test
    public void foundBeforeStaysFound() {
        assertEquals(Boolean.TRUE, FriendPlay.netAnswer(FriendPlay.netRemember(new long[]{1, 0}, false, true, NOW)));
    }

    @Test
    public void realAnswers() {
        assertEquals(Boolean.TRUE, FriendPlay.netAnswer(FriendPlay.netRemember(null, true, false, NOW)));
        long[] none = FriendPlay.netRemember(new long[]{1, 0}, false, false, NOW);
        assertEquals(Boolean.FALSE, FriendPlay.netAnswer(none));
        assertEquals(NOW + 600_000L, none[1]);
    }
}
