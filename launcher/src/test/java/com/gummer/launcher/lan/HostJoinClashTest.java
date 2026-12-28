package com.gummer.launcher.lan;

import com.gummer.launcher.manage.BuildDoctor;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.JoinClash;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 28.12.2026: друг не заходить через мод хоста. Рядки зі справжньої гри: Essential 1.5.3 у хоста, 1.4.1.1 у друга. */
public class HostJoinClashTest {
    private static final String LOG = "[13:55:44] [Render thread/INFO] [minecraft/Minecraft]: Setting user: HostTest\n"
            + "[13:55:45] [Server thread/INFO] [minecraft/PlayerList]: HostTest[local:E:2f1b] logged in with entity id 1 at (1.5, 71.0, 1.5)\n"
            + "[13:55:50] [User Authenticator #1/INFO] [minecraft/ServerLoginPacketListenerImpl]: UUID of player GuestTest1 is 1f74e4a0-35cf-3ae4-b2f4-f0764606ed06\n"
            + "[13:55:51] [Server thread/INFO] [minecraft/PlayerList]: GuestTest1[endpointadwiufetn7wvfbvtzdzr2xiriaa] logged in with entity id 244 at (381.5, 75.0, 53.5)\n"
            + "[13:55:51] [Server thread/INFO] [minecraft/MinecraftServer]: GuestTest1 приєднується до гри\n";
    private static final String CLASH = "[13:55:51] [Server thread/ERROR] [minecraft/ServerConfigurationPacketListenerImpl]: Couldn't place player in world\n"
            + "java.lang.UnsupportedOperationException: Payload essential:sps may not be sent to the client!\n"
            + "\tat TRANSFORMER/neoforge@21.1.269/net.neoforged.neoforge.network.registration.NetworkRegistry.checkPacket(NetworkRegistry.java:451)\n";
    private static final String LEFT = "[13:55:51] [Server thread/INFO] [minecraft/ServerGamePacketListenerImpl]: GuestTest1 lost connection: Недійсні дані гравця\n";

    private static List<String> events(String log) {
        final List<String> out = new ArrayList<String>();
        HostWatch w = HostWatch.start(null, (e, v) -> out.add(e + " " + v));
        for (String l : log.split("\n")) w.scan(l);
        return out;
    }

    @Test
    public void hostSeesWhoAndWhy() {
        assertEquals(Arrays.asList("CONNECTING GuestTest1", "JOINED GuestTest1"), events(LOG));
        assertEquals(Arrays.asList("CONNECTING GuestTest1", "JOINED GuestTest1", "MOD_CLASH essential|GuestTest1", "LEFT GuestTest1"), events(LOG + CLASH + LEFT));
        // звичайна адреса і адреса IPv6
        assertEquals(Arrays.asList("JOINED Petro"), events("[1] [x]: Petro[/127.0.0.1:52110] logged in with entity id 5 at (0, 0, 0)"));
        assertEquals(Arrays.asList("JOINED Petro"), events("[1] [x]: Petro[/[0:0:0:0:0:0:0:1]:52110] logged in with entity id 5 at (0, 0, 0)"));
        // інша причина: мод не називається
        assertEquals(Arrays.asList("LEFT GuestTest1"), events(CLASH.replace("Payload essential:sps may not be sent to the client!", "null") + LEFT));
    }

    private static File jar(File dir, String name, String toml, String... entries) throws Exception {
        File f = new File(dir, name);
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            if (toml != null) {
                z.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
                z.write(toml.getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
            z.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            z.closeEntry();
            for (String e : entries) {
                z.putNextEntry(new ZipEntry(e));
                z.closeEntry();
            }
        }
        f.setLastModified(System.currentTimeMillis() - 3600_000L);
        return f;
    }

    private static String toml(String id, String name, String needs) {
        return "modLoader=\"javafml\"\nloaderVersion=\"[1,)\"\nlicense=\"MIT\"\n[[mods]]\nmodId=\"" + id + "\"\nversion=\"1.0\"\ndisplayName=\"" + name + "\"\n"
                + (needs == null ? "" : "[[dependencies." + id + "]]\nmodId=\"" + needs + "\"\ntype=\"required\"\nversionRange=\"[1,)\"\nside=\"BOTH\"\n");
    }

    private static Instance build(String modId) throws Exception {
        File dir = Files.createTempDirectory("gc-join").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        assertTrue(new File(dir, "minecraft/logs").mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(),
                "{\"loader\":\"neoforge\",\"loaderVersion\":\"21.1.249\",\"mc\":\"1.21.1\"}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "minecraft/logs/latest.log").toPath(), (LOG + CLASH.replace("essential", modId) + LEFT).getBytes(StandardCharsets.UTF_8));
        Instance i = new Instance();
        i.setName("mrpack-broken-script");
        i.setDir(dir);
        return i;
    }

    @Test
    public void helperOffersToDisableIt() throws Exception {
        Instance i = build("essential");
        File mods = new File(i.getDir(), "minecraft/mods");
        assertNull(JoinClash.find(i));
        // опису мода в jar Essential немає: лише його завантажувач
        File essential = jar(mods, "Essential_1-4-1-1_neoforge_1-21-1.jar", null);
        InstanceMods.Mod m = JoinClash.find(i);
        assertNotNull(m);
        assertEquals("Essential", JoinClash.nameOf(m));
        assertTrue(BuildDoctor.keysBeforeLaunch(null, i).contains("join|Essential_1-4-1-1_neoforge_1-21-1.jar"));

        List<String> done = new ArrayList<String>(), failed = new ArrayList<String>();
        JoinClash.fix(i, done, failed);
        assertEquals(1, done.size());
        assertTrue(failed.isEmpty());
        assertFalse(essential.exists());
        assertTrue(new File(mods, essential.getName() + ".disabled").isFile());
        assertNull(JoinClash.find(i));
    }

    @Test
    public void neverBreaksTheBuildOrTheWorld() throws Exception {
        // мод потрібен іншому
        Instance i = build("cosy");
        File mods = new File(i.getDir(), "minecraft/mods");
        File cosy = jar(mods, "cosy-1.0.jar", toml("cosy", "Cosy", null));
        assertNotNull(JoinClash.find(i));
        jar(mods, "cosy-addon-1.0.jar", toml("cosyaddon", "Cosy Addon", "cosy"));
        assertNull(JoinClash.find(i));
        // мод оновлено після тієї гри: чи заважає він і досі, невідомо
        assertTrue(new File(mods, "cosy-addon-1.0.jar").renameTo(new File(mods, "cosy-addon-1.0.jar.disabled")));
        assertNotNull(JoinClash.find(i));
        assertTrue(cosy.setLastModified(System.currentTimeMillis() + 60_000L));
        assertNull(JoinClash.find(i));
        // мод з блоками: без нього вони зникнуть зі світу
        i = build("bricks");
        jar(new File(i.getDir(), "minecraft/mods"), "bricks-1.0.jar", toml("bricks", "Bricks", null), "assets/bricks/blockstates/red.json");
        assertNull(JoinClash.find(i));
    }
}
