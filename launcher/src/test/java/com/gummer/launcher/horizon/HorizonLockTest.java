package com.gummer.launcher.horizon;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.file.Files;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 24.12.2026: «Не оновлювати цей мод» у збірках Horizon: лаунчер оновлює їхні моди перед кожним запуском. */
public class HorizonLockTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void lockedIsNotAnUpdate() throws Exception {
        File game = tmp.getRoot();
        assertTrue(new File(game, "horizon-mods").mkdirs());
        Files.write(new File(game, "horizon-mods/m.hmod").toPath(), new byte[]{1});
        Files.write(new File(game, HorizonMods.RECORD).toPath(),
                "{'m':{'file':'m.hmod','kind':'mod','version':'1','sha256':'old'}}".replace((char) 39, (char) 34).getBytes("UTF-8"));
        HorizonMods.Catalog c = new HorizonMods.Catalog();
        HorizonMods.Project p = new HorizonMods.Project();
        p.id = "m";
        p.kind = HorizonMods.Kind.MOD;
        HorizonMods.Version v = new HorizonMods.Version();
        v.version = "2";
        v.sha256 = "new";
        v.game = "26.1";
        p.versions.add(v);
        c.projects.add(p);
        String mc = "26.1";
        Map<String, JsonNode> have = HorizonMods.installed(game);
        assertEquals("the newest version is found", v, p.newest(mc));
        assertEquals(HorizonMods.State.UPDATE, HorizonMods.stateOf(c, p, have, mc));
        HorizonMods.lock(game, "m", true);
        have = HorizonMods.installed(game);
        assertTrue(HorizonMods.locked(have.get("m")));
        assertEquals(HorizonMods.State.INSTALLED, HorizonMods.stateOf(c, p, have, mc));
        c.revokedIds.put("m", "bad");
        assertEquals("taken down is removed even when locked", HorizonMods.State.REVOKED, HorizonMods.stateOf(c, p, have, mc));
        c.revokedIds.clear();
        HorizonMods.lock(game, "m", false);
        have = HorizonMods.installed(game);
        assertFalse(HorizonMods.locked(have.get("m")));
        assertEquals(HorizonMods.State.UPDATE, HorizonMods.stateOf(c, p, have, mc));
    }
}
