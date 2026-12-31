package com.gummer.launcher.modrinth;

import com.skcraft.launcher.Instance;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 30.12.2026, тікет #784: файли імпортованої збірки зникли, а гравець бачив сире «no mrpack.json». */
public class Ticket784Test {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Instance pack(File dir, String name) {
        Instance i = new Instance();
        i.setName(name);
        i.setTitle("Fabric 1.21.11");
        i.setDir(dir);
        i.setLocal(true);
        i.setInstalled(true);
        return i;
    }

    private static void info(File dir, String text) throws Exception {
        Files.write(new File(dir, "mrpack.json").toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void goneSaysWhatToDo() throws Exception {
        Instance i = pack(tmp.newFolder(), "mrpack-fabric-1-21-11");
        MrpackPacks.PackGone g = MrpackPacks.gone(i);
        assertNotNull(g);
        assertFalse(g.unreadable);
        assertEquals("mrpack-fabric-1-21-11: no mrpack.json", g.getMessage()); // у звіт далі йде та сама ознака
        assertFalse(g.getLocalizedMessage(), g.getLocalizedMessage().contains("mrpack.json"));
        assertTrue(g.getLocalizedMessage(), g.getLocalizedMessage().contains("Fabric 1.21.11") && g.getLocalizedMessage().contains("OneDrive"));
        assertTrue(g.heading(), g.heading().contains("Fabric 1.21.11"));
        try {
            MrpackPacks.buildManifest(null, i);
            fail();
        } catch (MrpackPacks.PackGone expected) {
            assertFalse(expected.unreadable);
        }
    }

    @Test
    public void restoredFilesAreSeenAtOnce() throws Exception {
        File dir = tmp.newFolder();
        Instance i = pack(dir, "mrpack-back");
        assertNotNull(MrpackPacks.gone(i));
        info(dir, "{\"mc\":\"1.21.11\",\"loader\":\"fabric\"}");
        assertNull(MrpackPacks.gone(i)); // без двох секунд кешу
    }

    @Test
    public void unreadableIsNotGone() throws Exception {
        File dir = tmp.newFolder();
        info(dir, "{\"mc\":");
        MrpackPacks.PackGone g = MrpackPacks.gone(pack(dir, "mrpack-broken"));
        assertNotNull(g);
        assertTrue(g.unreadable);
        assertFalse(g.getLocalizedMessage().contains("''"));
    }

    @Test
    public void otherBuildsAreNotTouched() throws Exception {
        assertNull(MrpackPacks.gone(pack(tmp.newFolder(), "fabric-1.21.11")));
        assertNull(MrpackPacks.gone(null));
        File missing = new File(tmp.getRoot(), "none");
        assertNotNull(MrpackPacks.gone(pack(missing, "mrpack-none")));
        assertFalse("перевірка не створює теку", missing.exists());
    }
}
