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

    /** Адреса у вікні така сама, яку складе сервіс (Address.latin і його LogicTest). */
    @Test
    public void addressReadsLikeOnTheService() throws Exception {
        JsonNode l = json("{'н':'n','а':'a','ш':'sh','с':'s','в':'v','і':'i','т':'t','щ':'shch','п':'p','я':'ia'}");
        assertEquals("nash-svit", ServerMaker.latin(" Наш  світ! ", l));
        assertEquals("piat-svitiv-2", ServerMaker.latin("П'ять світів 2", l));
        assertEquals("", ServerMaker.latin("!!!", l));
        assertEquals("aaaaaaaaaaaaaaaaaaaaaaa", ServerMaker.latin("aaaaaaaaaaaaaaaaaaaaaaa bbb", l));
    }

    /** Що сервіс візьме з CurseForge сам, те не вивантажуємо. Старий сервіс цього не вміє, і тоді їде все. */
    @Test
    public void onlyWhatIsNowhereIsUploaded() throws Exception {
        List<String> need = Arrays.asList("a", "b", "c");
        assertEquals(Arrays.asList("b"), ServerMaker.kept(need, json("['b','x']")));
        assertTrue(ServerMaker.kept(need, json("[]")).isEmpty());
        assertEquals(need, ServerMaker.kept(need, json("{}").path("need")));
        assertEquals(need, ServerMaker.left(null, need, new ObjectMapper().createObjectNode()));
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
        assertFalse("виданий сервер не дає робити нові", ServerMaker.allowed(json("{'launcher':false,'mine':true}")));
        assertTrue(ServerMaker.owner(json("{'launcher':false,'mine':true}")));
        assertFalse(ServerMaker.owner(json("{'launcher':true}")));
    }

    @Test
    public void planFollowsTheWeightOfServerMods() throws Exception {
        // справжні збірки за заміром 26.12.2026: серверні моди, їхня вага в МБ, тариф
        Object[][] packs = {{0, 0, "friends"}, {11, 19, "friends"}, {58, 140, "friends"}, {1, 151, "friends"}, {115, 243, "mods"}, {77, 244, "mods"},
                {294, 323, "mods"}, {132, 420, "mods"}, {300, 638, "pack"}, {357, 817, "max"}, {251, 1190, "max"}, {600, 3000, "max"}};
        for (Object[] p : packs) {
            assertEquals(p[1] + " МБ", p[2], new ServerMaker.Fit("fabric", "1.21.1", "1", 400, (Integer) p[0], (Integer) p[1] * 1048576L, 0).plan());
        }
        assertTrue("більше за найбільший тариф", ServerMaker.need(null, 600, 3000 * 1048576L, 0) > 8192);
    }

    /** Числа віддає сервіс, а Valkyrien Skies просить більше, ніж видно з ваги. */
    @Test
    public void adviceComesFromTheService() throws Exception {
        JsonNode o = json("{'advice':{'base':3000,'mod':0,'mb':0,'heavy':{'valkyrienskies':4096},'plans':{'a':4096,'b':10240}}}");
        assertEquals(4096, ServerMaker.need(o, 100, 1 << 30, 0));
        assertEquals("[a, b]", ServerMaker.sizes(o).keySet().toString());
        List<File> mods = Arrays.asList(new File("Valkyrienskies-120-2.4.11.jar"), new File("valkyrienskies-old.jar"), new File("jei.jar"));
        assertEquals(4096, ServerMaker.extra(o, mods));
        assertEquals(8192, ServerMaker.need(o, 3, 0, ServerMaker.extra(o, mods)));
        assertEquals(0, ServerMaker.extra(null, mods));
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

    /** 26.12.2026: збірка на сервер, який вже є. */
    @Test
    public void buildGoesToTheServerThePlayerHas() throws Exception {
        JsonNode server = json("{'id':'c029b070','name':'Світ','limits':{'mem':4294967296},'online':['Olya','Kim']}");
        ServerMaker.Place p = new ServerMaker.Place(server, json("{'cores':{'fabric':['26.2','1.21.11']},'any':{'fabric':['26.2','1.21.11','1.20.1']}}"));
        assertEquals(4096, p.mem);
        assertEquals(2, p.online);
        assertTrue(p.keeps(new ServerMaker.Fit("fabric", "1.21.11", "1", 5)));
        assertFalse("на старшій версії гри світ не відкриється", p.keeps(new ServerMaker.Fit("fabric", "1.20.1", "1", 5)));
        assertFalse(p.keeps(new ServerMaker.Fit("forge", "26.2", "1", 5)));
        assertTrue(p.fits(new ServerMaker.Fit("fabric", "26.2", "1", 200, 132, 420L << 20, 0)));
        assertFalse(p.fits(new ServerMaker.Fit("fabric", "26.2", "1", 200, 300, 638L << 20, 0)));
        assertEquals("/api/servers/c029b070/build", new ServerMaker.Job("x", "Світ", p.id).url());
        assertEquals("/api/make", new ServerMaker.Job("x", "Світ").url());
    }

    /** 26.12.2026: полиця збірок. З новим світом попередня збірка чекає на ній, а з повної полиці спершу щось прибирають. */
    @Test
    public void previousBuildWaitsOnTheShelf() throws Exception {
        JsonNode server = json("{'id':'c029b070','name':'Світ'}"), core = json("{'core':'fabric','mc':'1.21.11','world':true,'cores':{'fabric':['1.21.11']}}");
        ServerMaker.Fit mods = new ServerMaker.Fit("fabric", "1.21.11", "1", 5), same = new ServerMaker.Fit("fabric", "1.21.11", "1", 0), other = new ServerMaker.Fit("paper", "1.21.11", "1", 0);
        JsonNode one = json("{'shelf':{'max':2,'items':[{'id':7,'name':'Магія','mc':'1.20.1'}]}}"), two = json("{'shelf':{'max':2,'items':[{'id':7,'name':'Магія','mc':'1.20.1'},{'id':9,'name':null,'mc':'1.21.1'}]}}");
        ServerMaker.Place p = new ServerMaker.Place(server, core, one);
        assertTrue(p.shelves(mods, true));
        assertFalse("світ їде далі з новою збіркою", p.shelves(mods, false));
        assertFalse("те саме ядро з новим світом це та сама збірка", p.shelves(same, true));
        assertTrue(p.shelves(other, true));
        assertTrue(p.full().isEmpty());
        List<String[]> full = new ServerMaker.Place(server, core, two).full();
        assertEquals("7 Магія|9 Minecraft 1.21.1", String.join(" ", full.get(0)) + "|" + String.join(" ", full.get(1)));
        ServerMaker.Place old = new ServerMaker.Place(server, core);
        assertFalse("старший сервіс про полицю не знає", old.shelves(mods, true));
        assertTrue(old.full().isEmpty());
        assertFalse("світу ще немає", new ServerMaker.Place(server, json("{'world':false}"), one).shelves(mods, true));
    }

    /** Збірка, повернута з полиці, грає зі своєю збіркою в лаунчері, а не з останньою перенесеною. */
    @Test
    public void everyShelvedBuildHasItsOwn() throws Exception {
        com.gummer.launcher.prefs.LauncherPrefs.init(tmp.newFolder());
        ServerMaker.build("s1", "стара");
        assertEquals("обрано ще до полиці", Arrays.asList("s1/a", "s1", "s1|x"), ServerMaker.buildKeys("s1", "a", "s1|x"));
        ServerMaker.builds("s1", "a", "Магія");
        ServerMaker.builds("s1", "b", "Космос");
        assertEquals("Космос", ServerMaker.build("s1"));
        assertEquals(Arrays.asList("s1/a"), ServerMaker.buildKeys("s1", "a", "s1|x"));
        assertEquals("Магія", ServerMaker.build("s1/a"));
        assertEquals(Arrays.asList("s1/b", "s1", "s1|x"), ServerMaker.buildKeys("s1", "b", "s1|x"));
        assertEquals("збірку без номера не плутаємо з останньою", 0, ServerMaker.buildKeys("s1", "", "s1|x").size());
        ServerMaker.builds("s1", "", "Проста");
        assertEquals(Arrays.asList("s1", "s1|x"), ServerMaker.buildKeys("s1", "", "s1|x"));
        assertEquals("Магія", ServerMaker.build("s1/a"));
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
