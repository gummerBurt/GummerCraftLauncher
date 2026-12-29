package com.gummer.launcher.manage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.*;

/** 29.12.2026: вікно Distant Horizons про нову версію не закриває собою сервер, на який гра зайшла сама. */
public class DhUpdateWindowTest {

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    /** Як у справжньому файлі 3.4.1: таби, коментарі і вкладені розділи. */
    private static String toml(boolean check, boolean silent) {
        return "_version = 6\r\n\n[client]\n\t[client.advanced]\n\n\t\t[client.advanced.autoUpdater]\n"
                + "\t\t\t# Automatically check for updates on game launch?\n\t\t\tenableAutoUpdater = " + check + "\n"
                + "\t\t\t# Прихований рядок\n\t\t\tenableSilentUpdates = " + silent + "\n\t\t[client.advanced.debugging]\n\t\t\tlodOnlyMode = true\n";
    }

    private File config() {
        return new File(dir.getRoot(), "config/DistantHorizons.toml");
    }

    private void write(String s) throws Exception {
        config().getParentFile().mkdirs();
        Files.write(config().toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    private String read() throws Exception {
        return new String(Files.readAllBytes(config().toPath()), StandardCharsets.UTF_8);
    }

    private boolean apply(boolean straightIn) throws Exception {
        return DhUpdateWindow.apply(dir.getRoot(), straightIn);
    }

    @Test
    public void noMod() throws Exception {
        assertFalse(apply(true));
        assertFalse(config().exists());
    }

    @Test
    public void offForTheServerAndBackForTheMenu() throws Exception {
        write(toml(true, false));
        assertFalse(apply(false));
        assertTrue(apply(true));
        assertEquals(toml(false, false), read());
        assertFalse(apply(true));
        assertTrue(apply(false));
        assertEquals(toml(true, false), read());
        assertFalse(apply(false));
    }

    @Test
    public void playersOwnChoiceStays() throws Exception {
        write(toml(false, false));
        assertFalse(apply(true));
        assertFalse(apply(false));
        write(toml(true, true)); // мод оновлюється мовчки, вікна немає
        assertFalse(apply(true));
        assertEquals(toml(true, true), read());
    }

    @Test
    public void firstLaunch() throws Exception {
        dir.newFolder("mods");
        dir.newFile("mods/DistantHorizons-3.4.1-26.2-fabric-neoforge.jar");
        assertFalse(apply(false));
        assertTrue(apply(true));
        assertEquals("[client.advanced.autoUpdater]\nenableAutoUpdater = false\n", read());
    }

    @Test
    public void straightIn() {
        assertTrue(DhUpdateWindow.straightIn(Arrays.asList("--username", "a", "--quickPlayMultiplayer", "play.gummercraft.fun")));
        assertTrue(DhUpdateWindow.straightIn(Arrays.asList("--quickPlaySingleplayer", "World")));
        assertTrue(DhUpdateWindow.straightIn(Arrays.asList("--server", "a", "--port", "1")));
        assertFalse(DhUpdateWindow.straightIn(Arrays.asList("--username", "server")));
    }
}
