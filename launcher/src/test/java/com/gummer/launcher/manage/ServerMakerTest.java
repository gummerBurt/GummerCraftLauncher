package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 24.12.2026: сервер зі збірки. Яке ядро і тариф обрати, що з налаштувань поїде на сервер, як читається відповідь сервісу. */
public class ServerMakerTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static JsonNode json(String s) throws Exception {
        return new ObjectMapper().readTree(s.replace('\'', '"'));
    }

    private static final String CORES = "{'cores':{'paper':['1.21.1','1.8.8'],'vanilla':['1.21.1','1.7.10','1.8.8'],'fabric':['1.21.1'],"
            + "'forge':['1.7.10','1.12.2'],'neoforge':['1.21.1']},'plans':['friends','mods','pack','max']}";

    @Test
    public void coreFollowsTheBuild() throws Exception {
        JsonNode o = json(CORES);
        assertEquals("fabric", ServerMaker.fit(o, "fabric", "0.16.9", "1.21.1", 5).core);
        assertEquals("forge", ServerMaker.fit(o, "forge", "14.23.5.2860", "1.12.2", 5).core);
        // чиста гра: Paper, а де його немає, звичайний сервер Mojang
        assertEquals("paper", ServerMaker.fit(o, null, null, "1.21.1", 0).core);
        assertEquals("vanilla", ServerMaker.fit(o, null, null, "1.7.10", 0).core);
        // іншого завантажувача чи іншої версії замість потрібної не підставляємо: моди б не запустились
        assertNull(ServerMaker.fit(o, "fabric", "0.16.9", "1.12.2", 5).core);
        assertNull(ServerMaker.fit(o, "quilt", "0.27", "1.21.1", 5).core);
        assertNull(ServerMaker.fit(o, null, null, null, 0).core);
        assertNull(ServerMaker.fit(null, "fabric", "0.16.9", "1.21.1", 5).core);
    }

    @Test
    public void hiddenUntilTheServiceSwitchesItOn() throws Exception {
        assertFalse("сервіс, який ще не вміє збірок", ServerMaker.allowed(json(CORES)));
        assertFalse(ServerMaker.allowed(json("{'launcher':false}")));
        assertTrue(ServerMaker.allowed(json("{'launcher':true}")));
    }

    @Test
    public void planFollowsTheNumberOfMods() throws Exception {
        JsonNode o = json(CORES);
        int[] mods = {0, 1, 40, 41, 150, 151};
        String[] plans = {"friends", "mods", "mods", "pack", "pack", "max"};
        for (int i = 0; i < mods.length; i++) assertEquals(plans[i], ServerMaker.fit(o, "fabric", "1", "1.21.1", mods[i]).plan());
    }

    private void file(File game, String path, String s) throws Exception {
        File f = new File(game, path);
        assertTrue(f.getParentFile().isDirectory() || f.getParentFile().mkdirs());
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void packTakesOnlyTheSettings() throws Exception {
        File game = tmp.newFolder(), zip = tmp.newFile();
        file(game, "config/a.toml", "a");
        file(game, "config/sub/b.json", "b");
        file(game, "kubejs/server_scripts/c.js", "c");
        // цього на сервері бути не має: чужі світи, список серверів, особисті налаштування, логи, старі копії
        for (String no : Arrays.asList("saves/world/level.dat", "servers.dat", "options.txt", "logs/latest.log", "screenshots/1.png",
                "config/a.toml.bak", "config/.hidden", "config/x.log", "mods/m.jar")) file(game, no, "x");
        String sha = ServerMaker.pack(game, zip);
        List<String> names = new ArrayList<String>();
        try (ZipInputStream in = new ZipInputStream(new FileInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) names.add(e.getName());
        }
        assertEquals(Arrays.asList("config/a.toml", "config/sub/b.json", "kubejs/server_scripts/c.js"), names);
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(zip.toPath()))) hex.append(String.format("%02x", b));
        assertEquals("сума має бути від готового файлу, інакше сервіс його не прийме", hex.toString(), sha);
        assertNull(ServerMaker.pack(tmp.newFolder(), tmp.newFile()));
    }

    @Test
    public void readsTheAnswer() throws Exception {
        ServerMaker.Job j = new ServerMaker.Job("mrpack-x", "Мій");
        ServerMaker.read(j, json("{'state':'move','step':'Завантажую моди','pct':30}"));
        assertEquals(ServerMaker.State.MAKING, j.state);
        assertEquals(30, j.pct);
        assertTrue(j.busy());
        ServerMaker.read(j, json("{'state':'done','server':'abcd1234','address':'x.host.gummercraft.fun:25616','left':[{'name':'Sodium','why':'потрібен лише гравцям'}]}"));
        assertEquals(ServerMaker.State.DONE, j.state);
        assertEquals("x.host.gummercraft.fun:25616", j.address);
        assertEquals("Sodium", j.left.get(0)[0]);
        assertFalse(j.busy());
        ServerMaker.read(j, json("{'state':'fail','error':'Немає місця'}"));
        assertEquals(ServerMaker.State.FAILED, j.state);
        assertEquals("Немає місця", j.error);
    }
}
