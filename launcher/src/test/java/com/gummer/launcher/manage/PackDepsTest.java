package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 26.12.2026, тікети #521 і #557 (Prominence II без FTB Quests): відсутні моди докачуються одразу після встановлення. */
public class PackDepsTest {
    private static final Set<String> NONE = Collections.emptySet();
    private File game, mods;
    private Instance pack;
    private final List<String> asked = new ArrayList<String>();

    @Before
    public void build() throws Exception {
        File dir = Files.createTempDirectory("gc-deps").toFile();
        game = new File(dir, "minecraft");
        mods = new File(game, "mods");
        assertTrue(mods.mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(), "{\"loader\":\"fabric\",\"loaderVersion\":\"0.16.10\",\"mc\":\"1.20.1\"}".getBytes(StandardCharsets.UTF_8));
        pack = new Instance();
        pack.setName("mrpack-deps-" + dir.getName());
        pack.setLocal(true);
        pack.setInstalled(true);
        pack.setDir(dir);
    }

    private void mod(String file, String id, String rest) {
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(mods, file)))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(("{\"schemaVersion\":1,\"id\":\"" + id + "\",\"version\":\"1.0.0\"" + rest + "}").getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String needs(String id) {
        return ",\"depends\":{\"" + id + "\":\"*\"}";
    }

    /** Джерело, де є ftbquests (йому потрібен ftblibrary) і ftblibrary. */
    private void source(Instance i, File from, List<String> ids) {
        for (String id : ids) {
            asked.add(id);
            if (id.equals("ftbquests")) mod("ftb-quests.jar", id, needs("ftblibrary"));
            if (id.equals("ftblibrary")) mod("ftb-library.jar", id, "");
            if (id.equals("clash")) mod("clash.jar", id, ",\"breaks\":{\"create\":\"*\"}");
        }
    }

    private List<String> fill(Set<String> skip) throws Exception {
        return PackDeps.fill(pack, skip, s -> { }, this::source);
    }

    @Test
    public void fetchesWhatIsMissingAndWhatThatNeeds() throws Exception {
        mod("create.jar", "create", "");
        mod("quests.jar", "create_questing", needs("ftbquests"));
        assertEquals(Arrays.asList("ftb-library.jar", "ftb-quests.jar"), fill(NONE));
        assertEquals(Arrays.asList("ftbquests", "ftblibrary"), asked);
        assertTrue(PreLaunchCheck.find(pack).isEmpty());
        asked.clear();
        assertTrue(fill(NONE).isEmpty());
        assertTrue("усе на місці: мережу не чіпаємо", asked.isEmpty());
    }

    @Test
    public void authorDroppedTheDependencyButTheGameNeedsIt() throws Exception {
        mod("quests.jar", "create_questing", needs("ftbquests"));
        assertTrue(new File(game, "config").mkdirs());
        Files.write(new File(game, "config/fabric_loader_dependencies.json").toPath(),
                "{\"version\":1,\"overrides\":{\"create_questing\":{\"-depends\":{\"ftbquests\":\"\"}}}}".getBytes(StandardCharsets.UTF_8));
        assertEquals(2, fill(NONE).size());
    }

    @Test
    public void whatIsNowhereIsAskedOnceAndDoesNotFail() throws Exception {
        mod("a.jar", "a", needs("nowhere"));
        assertTrue(fill(NONE).isEmpty());
        assertEquals(Collections.singletonList("nowhere"), asked);
        assertEquals(1, PreLaunchCheck.find(pack).size());
        PackDeps.fill(pack, NONE, s -> { }, (i, m, ids) -> { throw new IllegalStateException("мережа"); });
    }

    @Test
    public void disabledModStaysDisabled() throws Exception {
        mod("a.jar", "a", needs("ftblibrary"));
        mod("ftb-library.jar.disabled", "ftblibrary", "");
        assertTrue(fill(NONE).isEmpty());
        assertTrue(asked.isEmpty());
    }

    @Test
    public void modThatBreaksThePackIsRemovedAgain() throws Exception {
        mod("create.jar", "create", "");
        mod("a.jar", "a", needs("clash"));
        assertTrue(fill(NONE).isEmpty());
        assertFalse(new File(mods, "clash.jar").exists());
        assertTrue(new File(mods, "create.jar").isFile());
    }

    @Test
    public void updateDoesNotBringBackWhatThePlayerRemoved() throws Exception {
        mod("a.jar", "a", needs("ftblibrary"));
        assertTrue("гравець нічого не видаляв", PackDeps.chosen(pack).isEmpty());
        BuildDoctor.rememberRemoved(pack, "mods/ftb-library.jar");
        Set<String> chosen = PackDeps.chosen(pack);
        assertEquals(1, chosen.size());
        mod("quests.jar", "create_questing", needs("ftbquests"));
        fill(chosen);
        assertEquals("нове докачано, видалене гравцем для a.jar окремо не шукали", "ftbquests", asked.get(0));
    }
}
