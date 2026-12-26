/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 25.12.2026 (тікети #666, #667): jar, який Fabric готує перед грою, тримає інша копія гри. */
public class Ticket666Test {

    @Test
    public void onlyUnfinishedFabricJars() {
        String game = "C:/Users/Igor/Documents/GummerCraft/instances/fabric-1.21.7/minecraft/";
        String tmp = game + ".fabric/remappedJars/minecraft-1.21.7-0.20.1/client-intermediary.jar.tmp";
        assertTrue(CrashAnalyzer.heldByOtherCopy(tmp));
        assertTrue(CrashAnalyzer.heldByOtherCopy(tmp.replace('/', (char) 92)));
        assertFalse(CrashAnalyzer.heldByOtherCopy(game + "options.txt"));
        assertFalse(CrashAnalyzer.heldByOtherCopy(game + "config/mod.json.tmp"));
        assertFalse(CrashAnalyzer.heldByOtherCopy(null));
    }
}
