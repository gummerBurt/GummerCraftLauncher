package com.gummer.launcher.manage;

import com.gummer.launcher.curseforge.CurseBrowse;
import com.gummer.launcher.lan.FriendNet;
import com.skcraft.launcher.Instance;
import org.junit.After;
import org.junit.Before;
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

    private com.skcraft.launcher.Launcher was;

    /** Тут лаунчера немає: інакше Java для тунелю знаходиться чи ні залежно від того, який тест пройшов раніше (29.12.2026). */
    @Before
    public void noLauncher() {
        was = CurseBrowse.shared();
        CurseBrowse.use(null);
    }

    @After
    public void restoreLauncher() {
        CurseBrowse.use(was);
    }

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

    /** Мод, який автор дозволяє лише на сайті CurseForge, шукаємо тільки там, де він справді потрібен і працює. */
    @Test
    public void retroOnlyForForge1710() {
        assertEquals("e4mc-retro", FriendPlay.netMods("1.7.10", new String[]{"forge"})[2]);
        for (String v : new String[]{null, "1.6.4", "1.7.2", "1.8.9", "1.12.2", "1.16.5", "26.4.1"})
            assertEquals(v, 2, FriendPlay.netMods(v, new String[]{"forge"}).length);
        assertEquals(2, FriendPlay.netMods("1.7.10", new String[]{"fabric"}).length);
        assertEquals(2, FriendPlay.netMods("1.7.10", null).length);
    }

    /** На 1.7.10 мода лише для своєї мережі замало, щоб кликати друга звідки завгодно. */
    @Test
    public void lanModIsNotInternet() throws Exception {
        Instance i = build("forge", "1.7.10");
        mod(i, "easylan");
        assertTrue(FriendPlay.hasFriendMod(i));
        assertFalse(FriendPlay.readyForInternet(i));
        assertTrue(FriendPlay.internetPossible(i));
        assertFalse(FriendPlay.internetPossible(build("forge", "1.6.4")));
        assertTrue(FriendPlay.internetPossible(build("fabric", "1.21.1")));
        mod(i, "e4mc_retro_minecraft");
        assertTrue(FriendPlay.readyForInternet(i));
    }

    /** Нічого не встановлюється, збірка лише пам'ятає вибір; наступне відкриття помічника його показує. */
    @Test
    public void setupLeavesNoMods() throws Exception {
        Instance i = build("fabric", "26.4.1");
        File mods = new File(i.getDir(), "minecraft/mods");
        assertNull(FriendPlay.existing(i));
        assertFalse(FriendPlay.hasFriendMod(i));
        assertFalse(FriendPlay.readyForInternet(i));

        i.setJavaRuntime("25");
        FriendPlay.Result r = FriendPlay.setup(i, false, false);
        assertTrue(r.own() && r.internet());
        assertTrue(FriendPlay.hasFriendMod(i));
        assertFalse(FriendNet.offline(i));

        r = FriendPlay.setup(i, true, false);
        assertTrue(r.own() && r.internet());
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

    /** До 27.12.2026 гравець обирав «поруч»: така збірка тепер теж відкривається обома шляхами, без нових питань. */
    @Test
    public void oldNearChoiceOpensBothWays() throws Exception {
        Instance i = build("fabric", "1.21.1");
        i.setJavaRuntime("21");
        File f = new File(i.getDir(), "minecraft/" + FriendNet.MARKER);
        assertTrue(f.getParentFile().mkdirs());
        Files.write(f.toPath(), "mode=lan\noffline=1\n".getBytes(StandardCharsets.UTF_8));
        assertTrue(FriendNet.configured(i));
        FriendPlay.Result r = FriendPlay.existing(i);
        assertTrue(r.own() && r.internet() && r.offline);
        assertTrue(FriendPlay.readyForInternet(i));

        Instance old = build("fabric", "1.21.1"); // мод для гри поруч від давнішого лаунчера
        old.setJavaRuntime("21");
        mod(old, "mcwifipnp");
        assertTrue(FriendPlay.existing(old).internet());
        assertEquals("mcwifipnp", FriendPlay.existing(old).slug);
    }

    /** Java для тунелю немає (Minecraft до 1.16.5 на Java 8, завантажити нема звідки): друг з цієї самої мережі все одно зайде. */
    @Test
    public void withoutJavaOpensNear() throws Exception {
        Instance i = build("fabric", "1.16.5");
        i.setJavaRuntime("8");
        FriendPlay.Result r = FriendPlay.setup(i, true, false);
        assertTrue(r.own());
        assertFalse(r.internet());
        assertEquals("friend.noneJava", r.why);
        assertTrue("наступний запуск спробує завантажити Java ще раз", FriendNet.configured(i));
        assertFalse(FriendPlay.readyForInternet(i));
    }

    /** 28.12.2026 (тікет #724): e4all 3 адреси не дає (і видає себе за e4mc), тож адресу дає лаунчер. 2.6 працює як раніше. */
    @Test
    public void directE4allDoesNotCount() throws Exception {
        for (String v : new String[]{"2.6.1-gc1", "3.0.0-beta+modern", "3.1.0"}) {
            Instance i = build("fabric", "1.21.1"); // своєї збірки e4all для Fabric 1.21.1 немає: файл залишається
            File jar = new File(i.getDir(), "minecraft/mods/e4all-fabric-" + v + ".jar");
            jar.getParentFile().mkdirs();
            try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(jar))) {
                z.putNextEntry(new java.util.zip.ZipEntry("fabric.mod.json"));
                z.write(("{\"schemaVersion\":1,\"id\":\"e4all\",\"version\":\"" + v + "\",\"name\":\"e4all\",\"provides\":[\"e4mc_minecraft\",\"e4mc\"]}").getBytes(StandardCharsets.UTF_8));
            }
            boolean direct = v.startsWith("3");
            assertEquals(v, direct, FriendPlay.noAddress(jar));
            assertEquals(v, direct, FriendPlay.netModIn(i) == null);
            i.setJavaRuntime("21");
            FriendPlay.Result r = FriendPlay.setup(i, true, false);
            assertEquals(v, direct, r.own());
            assertTrue(v, r.internet());
            assertTrue(v, jar.isFile());
        }
    }

    /** Мод для гри через інтернет, який гравець уже має, відкриває світ сам: другої адреси лаунчер не робить. */
    @Test
    public void ownModStays() throws Exception {
        Instance i = build("fabric", "1.21.1");
        mod(i, "e4mc");
        FriendPlay.Result r = FriendPlay.setup(i, true, false);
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
