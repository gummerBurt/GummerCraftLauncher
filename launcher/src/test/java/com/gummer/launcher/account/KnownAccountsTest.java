/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.gummer.launcher.prefs.LauncherPrefs;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 27.12.2026: «Змінити акаунт»: два акаунти перемикаються без пароля, а погаслий вхід просить його. */
public class KnownAccountsTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();
    private final long later = System.currentTimeMillis() / 1000 + 30 * 86400;

    @Before
    public void clean() throws Exception {
        LauncherPrefs.init(tmp.newFolder());
        wipe();
    }

    @After
    public void wipe() {
        ServerAccount.keepNext(true);
        ServerAccount.forget();
        LauncherPrefs.set("serverAccountKnown", "[]");
        LauncherPrefs.set("serverAccountNick", "");
    }

    private void login(String nick, String token, long expires) throws Exception {
        Method m = ServerAccount.class.getDeclaredMethod("remember", ServerAccount.Login.class);
        m.setAccessible(true);
        m.invoke(null, new ServerAccount.Login(token, nick, "u-" + nick, expires));
    }

    private static List<String> nicks() {
        List<String> out = new ArrayList<String>();
        for (KnownAccounts.Entry e : KnownAccounts.list()) out.add(e.nick);
        return out;
    }

    @Test
    public void switchBackAndForthWithoutPassword() throws Exception {
        login("Rico", "t-rico", later);
        login("Brat", "t-brat", later);
        assertEquals("[Brat, Rico]", nicks().toString());
        assertEquals("t-rico", ServerAccount.use("rico").token);
        assertEquals("Rico", ServerAccount.savedNick());
        assertEquals("останній використаний перший", "[Rico, Brat]", nicks().toString());
        ServerAccount.forget(); // «Вийти», акаунт залишено в списку
        assertNull(ServerAccount.saved());
        assertEquals("t-brat", ServerAccount.use("Brat").token);
        assertEquals("t-brat", ServerAccount.saved().token);
    }

    @Test
    public void listenersSeeBothSteps() throws Exception {
        login("Rico", "t-rico", later);
        final List<String> seen = new ArrayList<String>();
        Runnable r = () -> seen.add(ServerAccount.savedNick());
        ServerAccount.addAccountListener(r);
        try {
            login("Brat", "t-brat", later);
            login("Brat", "t-brat2", later);
        } finally {
            ServerAccount.removeAccountListener(r);
        }
        assertEquals("спершу вихід зі старого, тоді новий; той самий нік не подія", "[, Brat]", seen.toString());
    }

    @Test
    public void tokenIsNotPlainOnWindows() throws Exception {
        login("Rico", "t-secret", later);
        if (com.sun.jna.Platform.isWindows()) assertFalse(LauncherPrefs.getString("serverAccountKnown", "").contains("t-secret"));
    }

    @Test
    public void rejectedAndExpiredNeedPassword() throws Exception {
        login("Rico", "t-rico", later);
        login("Brat", "t-brat", later);
        KnownAccounts.stale("t-rico");
        assertNull(ServerAccount.use("Rico"));
        assertEquals("невдала зміна не виходить з теперішнього", "Brat", ServerAccount.savedNick());
        assertEquals("нік залишився в списку", 2, nicks().size());
        login("Old", "t-old", System.currentTimeMillis() / 1000 - 5);
        assertNull(ServerAccount.use("Old"));
        KnownAccounts.remove("OLD");
        assertEquals(2, nicks().size());
    }

    @Test
    public void notRememberedIsNotListed() throws Exception {
        login("Rico", "t-rico", later);
        ServerAccount.keepNext(false);
        login("Guest", "t-guest", later);
        assertNotNull("до закриття лаунчера вхід діє", ServerAccount.saved());
        assertTrue(ServerAccount.temporary());
        assertEquals("[Rico]", nicks().toString());
        login("Guest", "t-guest2", later); // новий пароль у цьому ж вході
        assertEquals("галочку не ставили: у список не потрапляє", "[Rico]", nicks().toString());
        ServerAccount.keepNext(false);
        ServerAccount.forget();
        login("Rico", "t-rico3", later);
        assertEquals("увійшов без галочки в акаунт зі списку: прибрано", "[]", nicks().toString());
    }

    @Test
    public void renewKeepsTheRightAccount() throws Exception {
        login("Rico", "t-rico", later - 20 * 86400);
        login("Brat", "t-brat", later - 20 * 86400);
        Method m = ServerAccount.class.getDeclaredMethod("renewed", ServerAccount.Login.class, String.class);
        m.setAccessible(true);
        m.invoke(null, new ServerAccount.Login("t-rico-new", "Rico", "u-Rico", later), "t-rico");
        assertEquals("теперішній акаунт не змінився", "t-brat", ServerAccount.saved().token);
        m.invoke(null, new ServerAccount.Login("t-brat-new", "Brat", "u-Brat", later), "t-brat");
        assertEquals("t-brat-new", ServerAccount.saved().token);
        assertEquals("[Brat, Rico]", nicks().toString());
        assertEquals("t-rico-new", ServerAccount.use("Rico").token);
    }

    @Test
    public void renewOnceAWeek() {
        long now = 1_800_000_000_000L, sec = now / 1000;
        assertFalse("щойно увійшов", ServerAccount.due(sec + 30 * 86400, now));
        assertFalse(ServerAccount.due(sec + 24 * 86400, now));
        assertTrue(ServerAccount.due(sec + 22 * 86400, now));
        assertTrue(ServerAccount.due(sec + 60, now));
        assertFalse("погас", ServerAccount.due(sec - 1, now));
    }
}
