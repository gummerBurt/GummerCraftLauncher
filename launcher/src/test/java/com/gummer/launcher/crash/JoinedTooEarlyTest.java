package com.gummer.launcher.crash;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 14.12.2026: тікет #413 (вхід на сервер до завантаження текстур) і «Графічний API» гри 26.x. */
public class JoinedTooEarlyTest {

    private static final String NL = System.lineSeparator();

    private static String lines(String... l) {
        return String.join(NL, l) + NL;
    }

    /** Рядки з game-latest.log тікета #413 у їхньому порядку (скорочено). */
    @Test
    public void ticket413JoinBeforeTextures() {
        String log = lines(
                "[19:51:57] [main/INFO]: Loading Minecraft 1.16.5 with Fabric Loader 0.16.10",
                "[19:52:14] [main/INFO]: Connecting to play.gummercraft.fun, 25565",
                "[19:52:14] [main/INFO]: Reloading ResourceManager: Default, Runtime Resource Packebe:pack, Fabric Mods",
                "[19:52:18] [main/INFO]: Creating pipeline for dimension OVERWORLD",
                "[19:52:18] [main/FATAL]: Error executing task on Client",
                "java.lang.NullPointerException: null",
                "\tat me.jellysquid.mods.sodium.client.render.pipeline.FluidRenderer.<init>(FluidRenderer.java:62) ~[sod.jar:?]",
                "\tat net.minecraft.class_634.method_11120(class_634.java:382) ~[client-intermediary.jar:?]",
                "[19:52:19] [main/FATAL]: Unreported exception thrown!",
                "[19:52:19] [main/INFO]: Created: 1024x1024x1 minecraft:textures/atlas/blocks.png-atlas");
        CrashAnalyzer.Diagnosis d = CrashAnalyzer.joinedTooEarly(log, null);
        assertNotNull(d);
        assertEquals("joinEarly", d.key);
        assertEquals(CrashAnalyzer.Action.NO_QUICK_JOIN, d.action);
    }

    /** Звичайний вхід: текстури готові до підключення, помилка пізніше в грі не наша. */
    @Test
    public void joinAfterTexturesIsNotIt() {
        String log = lines(
                "[19:51:57] [main/INFO]: Reloading ResourceManager: Default, Fabric Mods",
                "[19:52:10] [main/INFO]: Created: 1024x1024x1 minecraft:textures/atlas/blocks.png-atlas",
                "[19:53:00] [main/INFO]: Connecting to play.gummercraft.fun, 25565",
                "[19:55:18] [main/FATAL]: Error executing task on Client",
                "java.lang.NullPointerException: null");
        assertNull(CrashAnalyzer.joinedTooEarly(log, null));
    }

    /** Довгий лог, прочитаний з кінця: початку завантаження немає, вирішувати нема з чого. */
    @Test
    public void cutLogIsNotIt() {
        String log = lines(
                "[20:10:00] [main/INFO]: Connecting to play.gummercraft.fun, 25565",
                "[20:12:18] [main/FATAL]: Error executing task on Client");
        assertNull(CrashAnalyzer.joinedTooEarly(log, null));
    }

    @Test
    public void noConnectionIsNotIt() {
        String log = lines(
                "[19:52:14] [main/INFO]: Reloading ResourceManager: Default",
                "[19:52:18] [main/FATAL]: Error executing task on Client");
        assertNull(CrashAnalyzer.joinedTooEarly(log, null));
        assertNull(CrashAnalyzer.joinedTooEarly(null, null));
    }

    @Test
    public void graphicsApiOptions() throws IOException {
        File dir = Files.createTempDirectory("gfxapi").toFile();
        File options = new File(dir, "options.txt");
        assertEquals("default", CrashAnalyzer.graphicsApi(options));
        Files.write(options.toPath(), lines("version:4671", "preferredGraphicsBackend:\"vulkan\"", "fov:0.0").getBytes(StandardCharsets.UTF_8));
        assertEquals("vulkan", CrashAnalyzer.graphicsApi(options));
        CrashAnalyzer.setGraphicsApi(options, CrashAnalyzer.GRAPHICS_OPENGL);
        assertEquals("opengl", CrashAnalyzer.graphicsApi(options));
        String text = new String(Files.readAllBytes(options.toPath()), StandardCharsets.UTF_8);
        assertTrue(text.contains("fov:0.0"));
        assertTrue(text.contains("version:4671"));
    }

    @Test
    public void graphicsApiOnlyFrom26() {
        assertTrue(CrashAnalyzer.hasGraphicsApi("26.3"));
        assertTrue(CrashAnalyzer.hasGraphicsApi("26.1.1"));
        assertFalse(CrashAnalyzer.hasGraphicsApi("1.21.11"));
        assertFalse(CrashAnalyzer.hasGraphicsApi("1.16.5"));
        assertFalse(CrashAnalyzer.hasGraphicsApi(null));
    }
}
