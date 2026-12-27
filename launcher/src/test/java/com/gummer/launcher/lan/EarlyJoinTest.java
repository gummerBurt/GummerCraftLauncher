/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.lan;

import com.gummer.launcher.account.FriendJoin;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.*;

/** 27.12.2026: гра гостя стартує ще до того, як друг відкрив світ, і отримує адресу потім. */
public class EarlyJoinTest {

    private static Instance build() throws Exception {
        File dir = Files.createTempDirectory("gc-early").toFile();
        assertTrue(new File(dir, "minecraft/logs").mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(),
                "{\"loader\":\"fabric\",\"loaderVersion\":\"0.18.4\",\"mc\":\"1.21.1\"}".getBytes(StandardCharsets.UTF_8));
        Instance i = new Instance();
        i.setName("mrpack-early-" + dir.getName());
        i.setDir(dir);
        return i;
    }

    private static String control(Instance i) throws Exception {
        File f = LanAgent.control(i);
        return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
    }

    private static void until(java.util.concurrent.Callable<Boolean> done) throws Exception {
        for (int k = 0; k < 100 && !done.call(); k++) Thread.sleep(50);
        assertTrue(done.call());
    }

    /** Гра вже чекає: адреса йде їй у файл, а «Пустити» іншого друга її не стирає. */
    @Test
    public void worldOpensAfterTheGameStarted() throws Exception {
        Instance i = build();
        EarlyJoin.begin(i.getName(), "Friend", false);
        FriendJoin.Target t = FriendJoin.take(i);
        assertTrue(t.early);
        assertNull(t.address);
        assertEquals(EarlyJoin.HOLD, EarlyJoin.target(i));
        assertEquals(EarlyJoin.WAIT_SEC, EarlyJoin.arm(i));
        assertTrue(EarlyJoin.waiting(i.getName()));
        EarlyJoin.world(i, "192.168.0.10:54778");
        until(() -> !EarlyJoin.waiting(i.getName()));
        until(() -> control(i).equals("join=192.168.0.10:54778\n"));
        LanAgent.letIn(i, "Other", false);
        assertTrue(control(i), control(i).startsWith("join=192.168.0.10:54778\n") && control(i).contains("admit=Other"));
    }

    /** Світ відкрився, поки лаунчер ще оновлював збірку: звичайний вхід за справжньою адресою. */
    @Test
    public void worldOpensBeforeTheGameStarted() throws Exception {
        Instance i = build();
        EarlyJoin.begin(i.getName(), "Friend", false);
        EarlyJoin.world(i, "192.168.0.10:54778");
        until(() -> !EarlyJoin.waiting(i.getName()));
        assertEquals("192.168.0.10:54778", EarlyJoin.target(i));
        assertEquals(0, EarlyJoin.arm(i));
    }

    @Test
    public void cancelledLaunchForgets() throws Exception {
        Instance i = build();
        EarlyJoin.begin(i.getName(), "Friend", false);
        com.gummer.launcher.ui.LaunchAbort.fire(i.getName());
        assertFalse(EarlyJoin.waiting(i.getName()));
        assertEquals(0, EarlyJoin.arm(i));
        FriendJoin.take(i);
    }

    @Test
    public void readsWhatTheGameSays() {
        String wait = "[x] [STDOUT]: [GummerLAN] the game is ready, waiting for the friend's world\n";
        assertEquals(0, EarlyJoin.state("Setting user: A\n"));
        assertEquals(0, EarlyJoin.state(wait));
        assertEquals(1, EarlyJoin.state(wait + "[GummerLAN] the friend's world is open, joining a:1\nCouldn't connect to server"));
        assertEquals(1, EarlyJoin.state(wait + "[GummerLAN] the player does not want to wait any more\n"));
        assertEquals(-1, EarlyJoin.state("[ERROR]: Couldn't connect to server\n"));
    }
}
