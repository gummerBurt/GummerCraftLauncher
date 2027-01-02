package com.gummer.launcher.manage;

import com.gummer.launcher.util.DataDirLive;
import com.skcraft.launcher.Instance;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 02.01.2027: майстер нової збірки лишав порожню теку instances/fabric-1.21.1, навіть коли його скасували, і лаунчер рахував
 * її за збірку: обраний диск ігнорувався. Запитання про ще не встановлену версію нічого на диску не створюють.
 */
public class NoEmptyBuildFoldersTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Instance version(File base, String name) {
        Instance i = new Instance();
        i.setName(name);
        i.setTitle(name);
        i.setDir(new File(new File(base, "instances"), name));
        return i;
    }

    @Test
    public void askingCreatesNothing() throws Exception {
        File base = tmp.newFolder("base"), inst = new File(base, "instances");
        assertTrue(inst.mkdir());
        for (String n : new String[]{"fabric-1.21.1", "forge-1.12.2", "neoforge-1.21.1", "quilt-1.20.1", "vanilla-1.21.11"}) {
            Instance i = version(base, n);
            assertEquals(0, InstanceMods.list(i).size());
            assertTrue(PreLaunchCheck.find(i).isEmpty());
            ModSets.planAsync(i, "fps").cancel(true);
            BuildDoctor.Badges.of(i);
        }
        assertArrayEquals(new String[0], inst.list());
    }

    /** Порожня тека від старішого лаунчера: не збірка, а тека з файлами гравця збірка. */
    @Test
    public void onlyRealBuildsCount() throws Exception {
        File base = tmp.newFolder("count");
        assertEquals(0, DataDirLive.count(base));
        Files.createDirectories(new File(base, "instances/fabric-1.21.1/minecraft/mods").toPath());
        Files.write(new File(base, "instances/fabric-1.21.1/minecraft/" + ModSides.HASH_FILE).toPath(), new byte[]{1});
        assertEquals(0, DataDirLive.count(base));
        Files.createDirectories(new File(base, "instances/copy-a/minecraft/saves/Світ").toPath());
        Files.write(new File(base, "instances/copy-a/minecraft/saves/Світ/level.dat").toPath(), new byte[]{1});
        assertEquals(1, DataDirLive.count(base));
    }
}
