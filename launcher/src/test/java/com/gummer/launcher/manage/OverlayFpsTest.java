package com.gummer.launcher.manage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.*;

/** 23.12.2026: Dynamic FPS не малює гру раз на секунду під оверлеєм. */
public class OverlayFpsTest {

    @Rule
    public TemporaryFolder dir = new TemporaryFolder();

    private File config() {
        return new File(dir.getRoot(), "config/dynamic_fps.json");
    }

    private void write(String s) throws Exception {
        config().getParentFile().mkdirs();
        Files.write(config().toPath(), s.replace('\'', '"').getBytes(StandardCharsets.UTF_8));
    }

    private String read() throws Exception {
        return new String(Files.readAllBytes(config().toPath()), StandardCharsets.UTF_8).replaceAll("[^A-Za-z0-9_:,{}.-]", "");
    }

    @Test
    public void noMod() throws Exception {
        assertFalse(OverlayFps.apply(dir.getRoot(), true));
        assertFalse(config().exists());
    }

    @Test
    public void firstLaunch() throws Exception {
        dir.newFolder("mods");
        dir.newFile("mods/dynamic-fps-3.11.9+minecraft-26.2.0-fabric.jar");
        assertTrue(OverlayFps.apply(dir.getRoot(), true));
        assertEquals("{states:{unfocused:{frame_rate_target:30}}}", read());
        assertFalse(OverlayFps.apply(dir.getRoot(), true));
    }

    @Test
    public void keepsTheRestAndGoesBack() throws Exception {
        write("{'enabled':true,'states':{'hovered':{'frame_rate_target':120},'unfocused':{'frame_rate_target':1,'show_toasts':false}}}");
        assertTrue(OverlayFps.apply(dir.getRoot(), true));
        assertEquals("{enabled:true,states:{hovered:{frame_rate_target:120},unfocused:{frame_rate_target:30,show_toasts:false}}}", read());
        assertTrue(OverlayFps.apply(dir.getRoot(), false));
        assertEquals("{enabled:true,states:{hovered:{frame_rate_target:120},unfocused:{frame_rate_target:1,show_toasts:false}}}", read());
    }

    @Test
    public void playersOwnNumberStays() throws Exception {
        write("{'states':{'unfocused':{'frame_rate_target':15}}}");
        assertFalse(OverlayFps.apply(dir.getRoot(), true));
        write("{'states':{'unfocused':{'frame_rate_target':30}}}");
        assertFalse(OverlayFps.apply(dir.getRoot(), false)); // 30 поставив гравець, а не лаунчер
        write("[1]");
        assertFalse(OverlayFps.apply(dir.getRoot(), true));
    }
}
