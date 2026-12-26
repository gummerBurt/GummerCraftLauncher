package com.gummer.launcher.modrinth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 26.12.2026: збірка сервера ГК хоста і те, що на ньому змінилось. */
public class HostPackTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();
    private final ObjectMapper json = new ObjectMapper();

    private JsonNode read(String s) throws Exception {
        return json.readTree(s.replace('`', '"'));
    }

    @Test
    public void listsWhatIsNew() throws Exception {
        HostPack.News n = HostPack.diff(read("[{`name`:`a-2.jar`,`sha`:`a2`,`title`:`Alpha`,`pid`:`AAA`},{`name`:`b.jar`,`sha`:`b1`,`title`:`Beta`},"
                        + "{`name`:`c.jar`,`sha`:`c1`,`title`:`Gamma`,`pid`:`cf-77`},{`name`:`own.jar`,`sha`:`o2`,`title`:`Own`}]"),
                read("{`mods/a-1.jar`:{`sha1`:`a1`,`project`:`AAA`},`mods/B-site.jar`:{`sha1`:`B1`},`mods/own.jar`:{`sha1`:`o1`},`mods/old.jar`:{`sha1`:`x`},`config/a.toml`:{`sha1`:`z`}}"));
        assertEquals(Collections.singletonList("Gamma"), n.added);
        assertEquals(Arrays.asList("Alpha", "Own"), n.updated);
        assertEquals("файл з тією самою сумою під іншою назвою це той самий мод, а конфіги не моди", Collections.singletonList("old"), n.removed);
    }

    @Test
    public void curseForgeProject() throws Exception {
        HostPack.News n = HostPack.diff(read("[{`name`:`j-2.jar`,`sha`:`2`,`title`:`JEI`,`pid`:`cf-238222`}]"), read("{`mods/j-1.jar`:{`sha1`:`1`,`curseforge`:238222}}"));
        assertEquals(Collections.singletonList("JEI"), n.updated);
        assertTrue(n.added.isEmpty() && n.removed.isEmpty());
    }

    @Test
    public void onlyServerBuilds() throws Exception {
        assertTrue(HostPack.is(read("{`host`:`s:1`,`hostCode`:`abc`}")));
        assertFalse(HostPack.is(read("{`projectId`:`x`}")));
        assertFalse(HostPack.is(read("{`host`:`s:1`}")));
    }

    private static void entry(MrpackUpdate.Plan p, String path, boolean client) {
        MrpackUpdate.Entry e = new MrpackUpdate.Entry();
        e.path = path;
        e.sha1 = "f00";
        e.client = client;
        p.entries.put(path, e);
    }

    /** Без модів сервера на нього не зайти, а клієнтські друг міг прибрати чи замінити у себе. */
    @Test
    public void serverModsWin() throws Exception {
        File content = tmp.newFolder("minecraft"), mods = new File(content, "mods");
        assertTrue(mods.mkdirs());
        Files.write(new File(mods, "off.jar.disabled").toPath(), new byte[]{1});
        Files.write(new File(mods, "own-9.jar").toPath(), new byte[]{9});
        Files.write(new File(mods, "changed.jar").toPath(), new byte[]{7});
        MrpackUpdate.Plan p = new MrpackUpdate.Plan();
        for (String s : new String[]{"off", "own-1", "gone", "lost", "changed"}) entry(p, "mods/" + s + ".jar", false);
        entry(p, "mods/map.jar", true);
        entry(p, "config/x.toml", false);
        MrpackUpdate.Change.Type gone = MrpackUpdate.Change.Type.DELETED_BY_YOU;
        p.changes.add(new MrpackUpdate.Change(MrpackUpdate.Change.Type.OWN_VERSION, "mods/own-9.jar", "mods/own-1.jar", false));
        p.changes.add(new MrpackUpdate.Change(gone, "mods/gone.jar", "mods/gone.jar", false));
        p.changes.add(new MrpackUpdate.Change(gone, "mods/map.jar", "mods/map.jar", false));
        HostPack.adjust(p, content);
        Map<String, String> got = new TreeMap<String, String>();
        for (MrpackUpdate.Change c : p.changes) got.put(c.path, c.type + " " + c.newPath);
        assertEquals("{mods/changed.jar=UPDATE mods/changed.jar, mods/gone.jar=ADD mods/gone.jar, mods/lost.jar=ADD mods/lost.jar, "
                + "mods/map.jar=DELETED_BY_YOU mods/map.jar, mods/off.jar=UPDATE mods/off.jar, mods/own-9.jar=UPDATE mods/own-1.jar}", got.toString());
    }
}
