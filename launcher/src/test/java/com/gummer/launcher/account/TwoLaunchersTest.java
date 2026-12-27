/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 27.12.2026: другий відкритий лаунчер не стирає світ і гру, про які сказав перший. */
public class TwoLaunchersTest {

    private static final Friends.World WORLD = new Friends.World("abc.e4mc.link", "Збірка", "1.21.1");

    private static List<String> next(Friends.Said s, String nick, Friends.World w, String play) {
        List<String> kv = Arrays.asList(s.next(nick, w, play, "*"));
        s.sent(nick, w, play);
        return kv;
    }

    @Test
    public void silentLauncherErasesNothing() {
        Friends.Said s = new Friends.Said();
        List<String> first = next(s, "Vemchik", null, "-");
        assertFalse("світу цей лаунчер не відкривав", first.contains("world"));
        assertTrue("гра, що лишилась від закритого силою лаунчера", first.contains("playing"));
        assertFalse(s.any());
        assertEquals(Arrays.asList("party", "1", "wc", "1"), next(s, "Vemchik", null, "-"));
    }

    @Test
    public void ownWorldIsClosedOnce() {
        Friends.Said s = new Friends.Said();
        next(s, "Vemchik", WORLD, "{}");
        assertTrue(s.any());
        List<String> open = next(s, "Vemchik", WORLD, "{}");
        assertEquals("abc.e4mc.link", open.get(open.indexOf("world") + 1));
        assertEquals("*", open.get(open.indexOf("world_to") + 1));
        List<String> closed = next(s, "Vemchik", null, "{}");
        assertEquals("-", closed.get(closed.indexOf("world") + 1));
        assertFalse(next(s, "Vemchik", null, "{}").contains("world"));
        List<String> left = next(s, "Vemchik", null, "-");
        assertEquals("-", left.get(left.indexOf("playing") + 1));
        assertFalse(s.any());
    }

    /** Відповіді не було: наступного разу сказати ще раз. */
    @Test
    public void unsentIsRepeated() {
        Friends.Said s = new Friends.Said();
        next(s, "Vemchik", WORLD, "{}");
        s.next("Vemchik", null, "-", "");
        assertTrue(Arrays.asList(s.next("Vemchik", null, "-", "")).contains("world"));
    }

    @Test
    public void otherAccountStartsAnew() {
        Friends.Said s = new Friends.Said();
        next(s, "Vemchik", WORLD, "{}");
        List<String> other = next(s, "gummer", null, "-");
        assertFalse(other.contains("world"));
        assertTrue(other.contains("playing"));
    }

    @Test
    public void titleWithoutAddress() {
        assertEquals("MyPack net 1.20.1", Lobby.plainTitle("MyPack.net 1.20.1"));
        assertEquals("Fabric 26.4", Lobby.plainTitle("Fabric 26.4"));
        assertEquals("site com", Lobby.plainTitle("https://www.site.com"));
        assertEquals("", Lobby.plainTitle(null));
    }
}
