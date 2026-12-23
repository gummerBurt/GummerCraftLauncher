package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 20.12.2026, тікет #521 (Prominence II: Hasturian Era): автор модпака сам зняв залежність мода. */
public class Tickets2012Test {

    private static void mod(Instance i, String file, String json) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(InstanceMods.modsDir(i), file)))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(json.getBytes("UTF-8"));
            z.closeEntry();
        }
    }

    private static Instance build(String overrides) throws Exception {
        File dir = Files.createTempDirectory("gc-2012").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        assertTrue(new File(dir, "minecraft/config").mkdirs());
        Instance i = new Instance();
        i.setName("fabric-1.20.1");
        i.setDir(dir);
        mod(i, "Create_Questing-FABRIC-1.20.1-1.0.0.jar", "{\"schemaVersion\":1,\"id\":\"create_questing\",\"name\":\"Create Questing\",\"version\":\"1.0.0\","
                + "\"depends\":{\"minecraft\":\"~1.20.1\",\"ftbquests\":\"*\",\"create\":\"*\"}}");
        mod(i, "quest_book-1.0.0.jar", "{\"schemaVersion\":1,\"id\":\"quest_book\",\"name\":\"Quest Book\",\"version\":\"1.0.0\","
                + "\"depends\":{\"minecraft\":\"~1.20.1\",\"questlib\":\"*\"}}");
        if (overrides != null) {
            Files.write(new File(dir, "minecraft/config/fabric_loader_dependencies.json").toPath(), overrides.getBytes("UTF-8"));
        }
        return i;
    }

    private static String missing(Instance i) {
        StringBuilder sb = new StringBuilder();
        for (PreLaunchCheck.Issue is : PreLaunchCheck.find(i)) if (is.kind == PreLaunchCheck.Kind.MISSING) sb.append(is.detail);
        return sb.toString();
    }

    @Test
    public void packOverrideRemovesTheDependency() throws Exception {
        String without = missing(build(null));
        assertTrue(without, without.contains("ftbquests") && without.contains("create"));
        assertTrue(without, without.contains("questlib"));
        String with = missing(build("{\"version\":1,\"overrides\":{\"quest_book\":{\"-depends\":{\"questlib\":\"*\"}},"
                + "\"create_questing\":{\"-depends\":{\"ftbquests\":\"*\"}}}}"));
        assertFalse(with, with.contains("questlib"));
        assertTrue(with, with.contains("create"));
        // 21.12.2026, #557: без FTB Quests Create Questing валить гру, хоч автор модпака залежність і зняв
        assertTrue(with, with.contains("ftbquests"));
    }

    @Test
    public void replacedListAndBrokenFile() throws Exception {
        String replaced = missing(build("{\"version\":1,\"overrides\":{\"quest_book\":{\"depends\":{\"minecraft\":\"*\"}},"
                + "\"create_questing\":{\"depends\":{\"minecraft\":\"*\"}}}}"));
        assertFalse(replaced, replaced.contains("questlib"));
        assertTrue(replaced, replaced.contains("ftbquests"));
        assertTrue(missing(build("{oops")).contains("ftbquests"));
    }

    @Test
    public void ftbIdsAreSearchedByWords() {
        assertEquals("ftb quests", ModIdFind.words("ftbquests"));
        assertEquals("ftb library", ModIdFind.words("ftblibrary"));
        assertEquals("cloth config", ModIdFind.words("cloth-config"));
    }
}
