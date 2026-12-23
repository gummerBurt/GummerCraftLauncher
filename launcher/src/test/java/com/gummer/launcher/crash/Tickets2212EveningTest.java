package com.gummer.launcher.crash;

import org.junit.Test;

import static org.junit.Assert.*;

/** 22.12.2026, тікет #585: вхід у світ друга з іншими модами (Forge 1.20.1). */
public class Tickets2212EveningTest {
    private static final String CRASH = "---- Minecraft Crash Report ----\nDescription: Ticking screen\n\n"
            + "java.lang.NullPointerException: Cannot invoke \"org.apache.commons.lang3.tuple.Pair.getLeft()\" because the return value of \"java.util.Map.get(Object)\" is null\n"
            + "\tat net.minecraftforge.client.gui.ModMismatchDisconnectedScreen$MismatchInfoPanel.<init>(ModMismatchDisconnectedScreen.java:137) ~[forge-1.20.1-47.4.28-universal.jar%23299!/:?] {re:classloading}\n";
    private static final String LOG = "[22.12.2026 19:00:18.197] [Render thread/ERROR] [net.minecraftforge.network.HandshakeHandler/FMLHANDSHAKE]: Missing registry data for impl connection:\n"
            + "\tjcraft:stand_type: jcraft_d4clt:d4c_love_train\n"
            + "\tjcraft:stand_type: jcraft_saw:soft_and_wet\n"
            + "\tminecraft:entity_type: jcraft_spin_addon:steel_ball_projectile\n"
            + "\tminecraft:entity_type: jcraft_saw:bubble\n\n"
            + "[22.12.2026 19:00:18.197] [defaultEventLoopGroup-2-1/ERROR] [net.minecraftforge.network.HandshakeHandler/FMLHANDSHAKE]: Failed to load registry, closing connection.\n";

    @Test
    public void namesTheMods() {
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.match(LOG + CRASH, null, CRASH);
        assertEquals("worldMods", d.key);
        assertEquals("jcraft_d4clt, jcraft_saw, jcraft_spin_addon", d.detail);
        d = CrashAnalyzer.match((LOG + CRASH).replace("\n", "\r\n"), null, CRASH);
        assertEquals("jcraft_d4clt, jcraft_saw, jcraft_spin_addon", d.detail);
    }

    @Test
    public void withoutTheList() {
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.match(CRASH, null, CRASH);
        assertEquals("worldMods", d.key);
        assertNull(d.detail);
        // сам перелік без падіння вікна вильотом не є
        assertNull(CrashAnalyzer.worldMods(LOG, null));
    }
}
