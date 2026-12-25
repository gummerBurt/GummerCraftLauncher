package com.gummer.launcher.dialog;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Тікет #641: світ друга, який закривається і відкривається, не сповіщає щоразу. */
public class Ticket641Test {

    private static final long MIN = 60_000L;

    @Test
    public void blinkingWorldIsToldOnce() {
        String n = "Blink641";
        assertFalse(FriendNotices.worldIsNews(n, false, false, 0));
        assertTrue(FriendNotices.worldIsNews(n, true, false, MIN));
        assertFalse("той самий стан", FriendNotices.worldIsNews(n, true, true, 2 * MIN));
        assertFalse("закрився", FriendNotices.worldIsNews(n, false, true, 3 * MIN));
        assertFalse("знову за 5 хв", FriendNotices.worldIsNews(n, true, false, 8 * MIN));
        assertFalse(FriendNotices.worldIsNews(n, false, true, 100 * MIN));
        assertFalse("пауза від закриття, а не від картки", FriendNotices.worldIsNews(n, true, false, 110 * MIN));
        assertFalse(FriendNotices.worldIsNews(n, false, true, 111 * MIN));
        assertTrue("пів години світу не було", FriendNotices.worldIsNews("blink641", true, false, 141 * MIN));
    }

    @Test
    public void friendsDoNotSilenceEachOther() {
        assertTrue(FriendNotices.worldIsNews("A641", true, false, MIN));
        assertTrue(FriendNotices.worldIsNews("B641", true, false, MIN));
    }

    /** Лаунчер запущено, коли світ уже відкритий: коротка перерва не новина. */
    @Test
    public void openBeforeStartIsRemembered() {
        assertFalse(FriendNotices.worldIsNews("C641", false, true, MIN));
        assertFalse(FriendNotices.worldIsNews("C641", true, false, 2 * MIN));
    }
}
