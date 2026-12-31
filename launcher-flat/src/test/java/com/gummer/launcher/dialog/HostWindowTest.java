/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.support.SupportMessage;
import org.junit.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 25.12.2026: «Мій сервер» у лаунчері: які збірки підходять серверу, адреси запитів, розмова з підтримкою і тексти. */
public class HostWindowTest {

    private static JsonNode json(String s) throws Exception {
        return new ObjectMapper().readTree(s.replace('\'', '"'));
    }

    @Test
    public void moddedServerNeedsItsLoader() {
        assertTrue(HostWindow.fits("fabric", false, "Fabric"));
        assertFalse(HostWindow.fits("fabric", false, "Forge"));
        assertFalse("vanilla cannot join a modded server", HostWindow.fits("forge", true, "Forge"));
        assertTrue(HostWindow.fits("mohist", false, "Forge"));
        assertTrue(HostWindow.fits("youer", false, "NeoForge"));
        assertFalse(HostWindow.fits("youer", false, "Forge"));
        assertTrue(HostWindow.fits("arclight-neoforge", false, "NeoForge"));
        assertFalse("neoforge is not forge", HostWindow.fits("neoforge", false, "Forge"));
    }

    /** 30.12.2026: сервера немає, отже замість вікна сторінка ГК хосту. Чуже, яке бачить підтримка, своїм не рахується. */
    @Test
    public void windowOnlyForThoseWhoHaveAServer() throws Exception {
        assertFalse(HostWindow.any(null));
        assertFalse(HostWindow.any(json("{'nick':'Alex','servers':[],'making':[]}")));
        assertTrue(HostWindow.any(json("{'nick':'Alex','servers':[{'id':'a'}],'making':[]}")));
        assertTrue("сервер саме створюється", HostWindow.any(json("{'nick':'Alex','servers':[],'making':[{'name':'S','state':'install'}]}")));
        assertFalse("чуже створення", HostWindow.any(json("{'nick':'Alex','servers':[],'making':[{'name':'S','state':'fail','owner':'Bob'}]}")));
        assertEquals(1, HostWindow.making(json("{'nick':'Alex','making':[{'name':'S','owner':'alex'},{'name':'T','owner':'Bob'}]}")).size());
    }

    /** 31.12.2026: виданий чистий сервер теж свій, і вікно перемальовується лише тоді, коли список справді змінився. */
    @Test
    public void givenBlankServerOpensTheWindow() throws Exception {
        JsonNode blank = json("{'nick':'Alex','servers':[],'making':[],'blank':[{'ref':'r1','name':'','plan':'mods','mem':4096}]}");
        assertTrue(HostWindow.any(blank));
        assertEquals("r1", HostWindow.blanks(blank).get(0).path("ref").asText());
        assertTrue("старий сервіс без blank", HostWindow.blanks(json("{'servers':[]}")).isEmpty());
        JsonNode making = json("{'nick':'Alex','servers':[],'making':[{'name':'Наш світ','state':'install'}],'blank':[]}");
        assertFalse(HostWindow.what(blank).equals(HostWindow.what(making)));
        JsonNode done = json("{'nick':'Alex','servers':[{'id':'a','name':'Наш світ','state':'offline'}],'making':[],'blank':[]}");
        assertEquals("Наш світ", HostWindow.ready(making, done));
        assertNull("той самий список", HostWindow.ready(done, done));
        assertNull("сервер просто дали", HostWindow.ready(blank, done));
        assertEquals("стан сервера сторінку не перемальовує", HostWindow.what(done),
                HostWindow.what(json("{'nick':'Alex','servers':[{'id':'a','name':'Наш світ','state':'running'}],'making':[],'blank':[]}")));
    }

    @Test
    public void setupKeepsTheVersionTheCoreHas() throws Exception {
        assertEquals("1.21.1", HostSetup.version(json("['26.4.1','1.21.1']"), "1.21.1"));
        assertEquals("26.4.1", HostSetup.version(json("['26.4.1','1.21.1']"), "1.12.2"));
        assertEquals("", HostSetup.version(json("[]"), "1.12.2"));
    }

    @Test
    public void pluginServerTakesAnyBuild() {
        assertTrue(HostWindow.fits("paper", true, "Vanilla"));
        assertTrue(HostWindow.fits("paper", false, "Fabric"));
        assertTrue(HostWindow.fits("vanilla", false, "Forge"));
    }

    @Test
    public void addressesOfRequests() {
        assertEquals("/api/servers/a1/players", HostWindow.url("a1", "players"));
        assertEquals("/api/servers/a1/addons?type=mod", HostWindow.url("a1", "addons:mod"));
        assertEquals("/api/servers/a1/addons/picks?type=plugin", HostWindow.url("a1", "picks:plugin"));
        assertEquals("/api/servers/a1/addons/search?type=mod&q=a%3Ab", HostWindow.url("a1", "search:type=mod&q=a%3Ab"));
    }

    /** «Класична панель» відкриває Pterodactyl за посиланням сервісу, а не сторінку сайту. */
    @Test
    public void classicPanelIsTheAddressOfTheService() throws Exception {
        assertEquals("https://host-panel.gummercraft.fun/gc-enter?t=a.b", HostWindow.classicUrl(json("{'url':'https://host-panel.gummercraft.fun/gc-enter?t=a.b'}")));
        for (String bad : new String[]{"{}", "{'url':'http://host-panel.gummercraft.fun'}", "{'url':'file:///C:/a.exe'}"}) {
            try {
                HostWindow.classicUrl(json(bad));
            } catch (java.io.IOException expected) {
                continue; // без адреси браузер не відкривається
            }
            org.junit.Assert.fail(bad);
        }
    }

    /** 31.12.2026: у «Радимо» після наших порад «Показати ще» бере популярне з каталогу. */
    @Test
    public void adviceGoesOnWithTheCatalog() {
        HostPages.Look l = new HostPages.Look();
        assertEquals("picks:plugin", HostPages.key("plugin", l, 0));
        l.sort = "new";
        l.solo = true;
        assertEquals("search:type=plugin&q=&cat=&sort=popular&source=&solo=&page=0", HostPages.key("plugin", l, 1));
        assertEquals("search:type=plugin&q=&cat=&sort=popular&source=&solo=&page=2", HostPages.key("plugin", l, 3));
        l.q = "tpa";
        assertEquals("search:type=plugin&q=tpa&cat=&sort=new&source=&solo=1&page=0", HostPages.key("plugin", l, 0));
        l.q = "";
        l.cat = "world";
        l.sort = "";
        assertEquals("search:type=mod&q=&cat=world&sort=popular&source=&solo=1&page=1", HostPages.key("mod", l, 1));
    }

    @Test
    public void addressesOfConfigs() {
        assertEquals("/api/servers/a1/configs?type=plugin", HostWindow.url("a1", "configs:plugin"));
        assertEquals("/api/servers/a1/config?file=plugins%2FA+B%2Fконфіг.yml".replace("конфіг", "%D0%BA%D0%BE%D0%BD%D1%84%D1%96%D0%B3"),
                HostWindow.url("a1", "config:plugins/A B/конфіг.yml"));
    }

    @Test
    public void configsByOwner() throws Exception {
        JsonNode addons = json("{'items':[{'file':'plugins/ess.jar','title':'EssentialsX'},{'file':'plugins/off.jar','title':'Off'},{'file':'plugins/no.jar','title':'No'}]}");
        JsonNode configs = json("{'items':{'plugins/ess.jar':[{'path':'plugins/Essentials/config.yml'},{'path':'plugins/Essentials/kits.yml'}],"
                + "'plugins/off.jar.disabled':[{'path':'plugins/Off/config.yml'}]},"
                + "'other':[{'path':'config/create-common.toml'},{'path':'plugins/Old/a.yml'},{'path':'plugins/Old/b/c.yml'}]}");
        List<HostConfigs.Owner> l = HostConfigs.owners(configs, addons);
        assertEquals(4, l.size());
        assertEquals("EssentialsX", l.get(0).title);
        assertEquals(2, l.get(0).files.size());
        assertEquals("вимкнений плагін теж має конфіги", "Off", l.get(1).title);
        assertEquals("create-common", l.get(2).title);
        assertEquals("Old", l.get(3).title);
        assertEquals(2, l.get(3).files.size());
        assertTrue("шукають і за назвою файлу", l.get(0).fits("kits"));
        assertFalse(l.get(1).fits("kits"));
        assertTrue("список ще в дорозі", HostConfigs.of(null, addons.path("items").path(0)).isEmpty());
    }

    @Test
    public void pluginReloadInsteadOfRestart() throws Exception {
        JsonNode ui = json("{'reloads':{'Essentials':'Essentials','ViaVersion':'ViaVersion'}}");
        assertEquals("Essentials", HostConfigs.soft(ui, "plugins/Essentials/config.yml"));
        assertEquals("", HostConfigs.soft(ui, "plugins/Vault/config.yml"));
        assertEquals("", HostConfigs.soft(ui, "config/Essentials/config.yml"));
        assertEquals(1, HostConfigs.reloads(ui, json("{'waits':[{'type':'config','path':'plugins/Essentials/config.yml'},{'type':'config','path':'plugins/Essentials/kits.yml'}]}")).size());
        assertTrue("разом з новим модом потрібен перезапуск",
                HostConfigs.reloads(ui, json("{'waits':[{'type':'config','path':'plugins/Essentials/config.yml'},{'type':'file','title':'Create'}]}")).isEmpty());
        assertTrue(HostConfigs.reloads(ui, json("{}")).isEmpty());
    }

    @Test
    public void fieldsOfAConfig() throws Exception {
        JsonNode c = json("{'places':{'drops':'Здобич'}}"), i = json("{'key':'max-drops','name':'Найбільше здобичі','group':'drops / mobs','hint':''}");
        assertEquals("Здобич / mobs", HostConfigs.place(c, "drops / mobs"));
        assertTrue(HostConfigs.fits(c, i, "здобич"));
        assertTrue("оригінальна назва теж шукається", HostConfigs.fits(c, i, "max-dr"));
        assertFalse(HostConfigs.fits(c, i, "телепорт"));
        assertEquals("[EASY, HARD]", HostConfigs.choice(json("['EASY','HARD']"), "HARD").keySet().toString());
        assertEquals("вписане руками не губиться", "[insane, easy]", HostConfigs.choice(json("{'easy':'Легко'}"), "insane").keySet().toString());
        assertEquals("a\nb", HostConfigs.lf("a\r\nb"));
    }

    @Test
    public void gameVersions() {
        assertTrue(HostPages.older("1.21.9", "1.21.10"));
        assertTrue(HostPages.older("1.21.11", "26.1"));
        assertFalse(HostPages.older("26.4.1", "26.4.1"));
        assertFalse(HostPages.older("1.21", "1.21.0"));
        assertFalse("snapshot does not break it", HostPages.older("26w14a", "26w14a"));
    }

    @Test
    public void wordsOfTheService() throws Exception {
        assertEquals("Create і 3 інші", HostPages.filled("{0} і {1} інші", json("['Create', 3]")));
        assertEquals("без слів", HostPages.filled("без слів", json("null")));
    }

    @Test
    public void pageOfAnAddon() throws Exception {
        assertEquals("https://modrinth.com/project/create", HostPages.page(json("{'source':'modrinth','project':'create'}")));
        assertEquals("https://hangar.papermc.io/EssentialsX/Essentials", HostPages.page(json("{'source':'hangar','project':'EssentialsX/Essentials'}")));
        assertNull(HostPages.page(json("{'source':'modrinth','project':'../../evil?x'}")));
        assertNull(HostPages.page(json("{'source':'file','project':'create'}")));
    }

    @Test
    public void talkWithSupport() throws Exception {
        List<SupportMessage> l = HostTalk.read(json("{'talk':true,'unread':1,'items':[{'id':7,'type':0,'text':'Привіт','at':100,'who':'','files':[]},"
                + "{'id':8,'type':1,'text':null,'at':200,'who':'Гаммер','files':['https://support.gummercraft.fun/a.png']}]}"));
        assertEquals(2, l.size());
        assertEquals("Привіт", l.get(0).content);
        assertEquals("seconds from the service, milliseconds here", 100000L, l.get(0).createdAt);
        assertEquals(1, l.get(1).messageType);
        assertEquals("", l.get(1).content);
        assertEquals(1, l.get(1).attachments.size());
        assertTrue("no talk yet", HostTalk.read(json("{'talk':false,'items':[]}")).isEmpty());
    }

    /** Кнопки описує сервіс (ui.json, buttons): лаунчер показує їх за тими самими умовами, що і сайт. */
    @Test
    public void buttonsComeFromTheService() throws Exception {
        JsonNode on = json("{'state':'running','asleep':false,'types':['plugin']}"), off = json("{'state':'offline','asleep':true,'types':['mod']}");
        JsonNode ui = json("{'open':true,'support':'','gate':null}");
        JsonNode stop = json("{'id':'stop','at':'state','state':['running'],'do':'power:stop'}");
        assertTrue(HostHome.shown(stop, "state", on, ui, false));
        assertFalse(HostHome.shown(stop, "state", off, ui, false));
        assertFalse("other place", HostHome.shown(stop, "nav", on, ui, false));
        assertFalse(HostHome.shown(json("{'at':'state','only':'site'}"), "state", on, ui, true));
        assertTrue(HostHome.shown(json("{'at':'state','only':'launcher'}"), "state", on, ui, true));
        assertTrue(HostHome.shown(json("{'at':'state','asleep':true}"), "state", off, ui, false));
        assertFalse(HostHome.shown(json("{'at':'state','asleep':true}"), "state", on, ui, false));
        assertTrue(HostHome.shown(json("{'at':'state','type':'mod'}"), "state", off, ui, false));
        assertFalse(HostHome.shown(json("{'at':'state','type':'mod'}"), "state", on, ui, false));
        assertFalse(HostHome.shown(json("{'at':'state','staff':true}"), "state", on, ui, false));
        assertTrue(HostHome.shown(json("{'at':'state','needs':'open'}"), "state", on, ui, false));
        assertFalse(HostHome.shown(json("{'at':'state','needs':'gate'}"), "state", on, ui, false));
        assertFalse(HostHome.shown(json("{'at':'state','needs':'nothing'}"), "state", on, ui, false));
    }

    @Test
    public void ukrainianCounts() throws Exception {
        JsonNode f = json("['гравець','гравці','гравців']");
        assertEquals("1 гравець", HostHome.count(1, f));
        assertEquals("3 гравці", HostHome.count(3, f));
        assertEquals("11 гравців", HostHome.count(11, f));
        assertEquals("22 гравці", HostHome.count(22, f));
        assertEquals("112 гравців", HostHome.count(112, f));
    }

    /** Обличчя за ніком таке саме, як на сайті: числа взято з art.js у браузері. */
    @Test
    public void faceIsTheSameAsOnTheSite() {
        HostSkin.Face a = new HostSkin.Face("Notch", 8), b = new HostSkin.Face("notch", 8);
        assertEquals(a.skin, b.skin);
        assertEquals(a.wear, b.wear);
        assertEquals(new java.awt.Color(0xE5B088), a.skin);
    }

    @Test
    public void bothLanguagesHaveTheSameWords() throws Exception {
        Properties uk = lang("uk_ua"), en = lang("en_us");
        int n = 0;
        for (String k : uk.stringPropertyNames()) {
            if (!k.startsWith("host.") && !k.startsWith("community.sec.server")) continue;
            n++;
            assertTrue("en: " + k, en.containsKey(k));
            for (int i = 0; i < 4; i++) {
                String a = "{" + i + "}";
                assertEquals(k + " " + a, uk.getProperty(k).contains(a), en.getProperty(k).contains(a));
            }
        }
        for (String k : en.stringPropertyNames()) if (k.startsWith("host.")) assertTrue("uk: " + k, uk.containsKey(k));
        assertTrue(n > 150);
    }

    private static Properties lang(String id) throws Exception {
        Properties p = new Properties();
        try (InputStream in = HostWindow.class.getResourceAsStream("/com/gummer/launcher/lang/Launcher_" + id + ".properties")) {
            p.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return p;
    }

    /** Напівпрозорий текст Java малює ширше, ніж міряє, і кінець рядка обрізається. */
    @Test
    public void softTextIsOpaque() {
        java.awt.Color c = HostSkin.soft(HostScene.Mood.DAY.ground(), 225);
        assertEquals(255, c.getAlpha());
        assertEquals(java.awt.Color.WHITE, HostSkin.soft(java.awt.Color.BLACK, 255));
        assertEquals(java.awt.Color.BLACK, HostSkin.soft(java.awt.Color.BLACK, 0));
    }
}
