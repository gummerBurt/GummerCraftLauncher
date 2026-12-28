package com.gummer.launcher.stats;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 28.12.2026: клас помилки і пакет для невідомих вильотів, без тексту повідомлення, шляхів і ніка. */
public class ErrorSpotTest {

    private static final String REPORT = "---- Minecraft Crash Report ----\n// Oops.\n\nTime: 2026-12-28 10:00:00\nDescription: Rendering overlay\n\n"
            + "java.lang.RuntimeException: Player Gummer_UA at C:\\Users\\Petro\\Documents\\GummerCraft\n"
            + "\tat net.minecraft.client.Minecraft.run(Minecraft.java:1) ~[client.jar%23!/:?] {re:mixin}\n"
            + "Caused by: java.lang.NullPointerException: Cannot invoke \"x\" because C:\\Users\\Petro is null\n"
            + "\tat TRANSFORMER/minecraft@1.21.1/net.minecraft.client.Options.load(Options.java:5) ~[x] {}\n"
            + "\tat TRANSFORMER/iris@1.8/net.coderbot.iris.pipeline.Shadow.go(Shadow.java:87) ~[iris.jar%23306!/:?] {re:classloading}\n"
            + "\t... 12 more\n\nA detailed walkthrough of the error\n";

    @Test
    public void rootCauseAndFirstForeignPackage() {
        assertEquals("&ec=java.lang.NullPointerException&ep=net.coderbot.iris", ErrorSpot.query(REPORT, "nothing"));
    }

    @Test
    public void nothingPersonalLeaves() {
        String q = ErrorSpot.query(REPORT, REPORT);
        assertFalse(q, q.contains("Petro") || q.contains("Gummer_UA") || q.contains("C:") || q.contains("Users"));
        assertTrue(q, q.matches("[A-Za-z0-9._&=]+"));
        // рядки чату і шляхи, схожі на стек
        assertEquals("&ec=none", ErrorSpot.query(null, "[10:00:00] [Render thread/INFO]: [CHAT] <Petro> at com.petro.secret.Home.address(12)\n"
                + "Loaded C:\\Users\\Petro\\my.secret.FileError\n\tat C:\\Users\\Petro\\x(1)\n"));
    }

    @Test
    public void ordinaryLogErrorsAreNotTheCause() {
        StringBuilder log = new StringBuilder("[10:00:00] [Render thread/ERROR]: Could not load recipe\n"
                + "com.google.gson.JsonParseException: x\n\tat com.somemod.recipes.Loader.go(Loader.java:1)\n");
        for (int i = 0; i < 60; i++) log.append("[10:00:01] [Render thread/INFO]: ok ").append(i).append('\n');
        assertEquals("&ec=none", ErrorSpot.query(null, log.toString()));
        // та сама помилка в самому кінці вже може бути причиною
        String end = "java.lang.IllegalStateException: x\n\tat com.somemod.core.Main.go(Main.java:1)\n";
        assertEquals("&ec=java.lang.IllegalStateException&ep=com.somemod.core", ErrorSpot.query(null, log + end));
        // а запит до Realms ні
        String realms = "com.mojang.realmsclient.exception.RealmsServiceException: x\n\tat com.mojang.realmsclient.client.RealmsClient.execute(RealmsClient.java:1)\n";
        assertEquals("&ec=none", ErrorSpot.query(null, log + realms));
    }

    /** Екран помилок модів виду other: перша фатальна помилка, а не її наслідки. */
    @Test
    public void modErrorScreen() {
        String log = "[main/ERROR]: Failed to create mod instance. ModID: a, class com.a.mod.A\n"
                + "java.lang.reflect.InvocationTargetException: null\n\tat java.base/jdk.internal.reflect.X.y(Unknown Source) ~[?:?] {}\n"
                + "Caused by: java.lang.NoClassDefFoundError: com/b/Api\n\tat com.a.mod.A.<init>(A.java:20) ~[a.jar%23200!/:?] {}\n"
                + "[main/ERROR]: Failed to create mod instance. ModID: c, class com.c.mod.C\n"
                + "java.lang.IllegalStateException: x\n\tat com.c.mod.C.<init>(C.java:20) ~[c.jar%23200!/:?] {}\n";
        assertEquals("&ec=java.lang.NoClassDefFoundError&ep=com.a.mod", ErrorSpot.query(null, log));
    }
}
