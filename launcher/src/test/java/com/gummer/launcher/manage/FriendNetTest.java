package com.gummer.launcher.manage;

import com.gummer.launcher.lan.FriendNet;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 27.12.2026: «Гра з другом» без мода у збірці. */
public class FriendNetTest {

    private static Instance build(String loader, String mc) throws Exception {
        File dir = Files.createTempDirectory("gc-friend").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(),
                ("{\"loader\":\"" + loader + "\",\"loaderVersion\":\"0.18.4\",\"mc\":\"" + mc + "\"}").getBytes(StandardCharsets.UTF_8));
        Instance i = new Instance();
        i.setName("mrpack-friend-" + dir.getName());
        i.setDir(dir);
        return i;
    }

    private static void mod(Instance i, String id) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(i.getDir(), "minecraft/mods/" + id + ".jar")))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0\",\"name\":\"" + id + "\"}").getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
    }

    @Test
    public void gameVersions() {
        for (String v : new String[]{"1.8", "1.8.9", "1.12.2", "1.16.5", "1.20.1", "1.21.11", "1.21.1-rc1", "26.1", "26.4.1", "26.4-snapshot-3", "15w40b", "25w31a"})
            assertTrue(v, FriendNet.fits(v));
        for (String v : new String[]{null, "", "1.7.10", "1.6.4", "1.2.5", "b1.7.3", "a1.0.4", "c0.30", "13w41a", "rd-132211"})
            assertFalse(v, FriendNet.fits(v));
    }

    /** Нічого не встановлюється, збірка лише пам'ятає вибір; наступне відкриття помічника його показує. */
    @Test
    public void setupLeavesNoMods() throws Exception {
        Instance i = build("fabric", "26.4.1");
        File mods = new File(i.getDir(), "minecraft/mods");
        assertNull(FriendPlay.existing(i));
        assertFalse(FriendPlay.hasFriendMod(i));
        assertFalse(FriendPlay.readyForInternet(i));

        FriendPlay.Result r = FriendPlay.setup(i, FriendPlay.Mode.LAN, false, false);
        assertTrue(r.own());
        assertTrue(FriendPlay.hasFriendMod(i));
        assertEquals(FriendPlay.Mode.LAN, FriendPlay.existing(i).mode);
        assertFalse("для гри поруч: запрошення через інтернет налаштує збірку заново", FriendPlay.readyForInternet(i));
        assertFalse(FriendNet.offline(i));

        i.setJavaRuntime("25");
        r = FriendPlay.setup(i, FriendPlay.Mode.INTERNET, true, false);
        assertTrue(r.own());
        assertNull(r.why);
        r = FriendPlay.existing(i);
        assertEquals(FriendPlay.Mode.INTERNET, r.mode);
        assertTrue(r.own() && r.preexisting && r.offline);
        assertTrue(FriendPlay.readyForInternet(i));
        assertEquals(0, mods.list().length);

        assertTrue(FriendNet.unmark(i));
        assertFalse(FriendPlay.hasFriendMod(i));
        assertFalse(FriendNet.unmark(i));
    }

    /** Мод для гри через інтернет, який гравець уже має, відкриває світ сам: другої адреси лаунчер не робить. */
    @Test
    public void ownModStays() throws Exception {
        Instance i = build("fabric", "1.21.1");
        mod(i, "e4mc");
        FriendPlay.Result r = FriendPlay.setup(i, FriendPlay.Mode.INTERNET, true, false);
        assertFalse(r.own());
        assertEquals("e4mc", r.slug);
        assertEquals("e4mc", FriendPlay.netModIn(i));
        assertEquals("e4mc", FriendPlay.existing(i).slug);
        assertEquals(1, new File(i.getDir(), "minecraft/mods").list().length);
        assertFalse("гра зі своїм модом адреси від лаунчера не чекає", FriendNet.armed(i));
    }

    /** Ваніль: без копії на Fabric, з 1.8. */
    @Test
    public void vanillaPlaysItself() throws Exception {
        assertTrue(FriendPlay.playable(build("vanilla", "1.12.2")));
        assertFalse(FriendPlay.playable(build("vanilla", "1.7.10")));
        assertTrue(FriendPlay.playable(build("fabric", "1.21.1")));
        assertFalse(FriendPlay.netModOff(build("vanilla", "26.4.1")));
    }
}
