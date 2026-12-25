package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 25.12.2026: переклад чату, обговорень, публікацій і приватних: що перекладається, раз, і що не пишеться на диск. */
public class DescTranslateTest {

    private HttpServer server;
    private final List<JsonNode> asked = new CopyOnWriteArrayList<JsonNode>();
    private File file;

    /** Підставний сервер: «X» -> «[uk] X»; тексту зі словом limit не перекладає. */
    @Before
    public void start() throws Exception {
        file = File.createTempFile("translate", ".json");
        assertTrue(file.delete());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            JsonNode in = new ObjectMapper().readTree(x.getRequestBody());
            asked.add(in);
            StringBuilder b = new StringBuilder("{\"ok\":true,\"tr\":[");
            for (int i = 0; i < in.path("items").size(); i++) {
                String t = in.path("items").path(i).path("t").asText();
                if (i > 0) b.append(',');
                b.append(t.contains("limit") ? "null" : new ObjectMapper().writeValueAsString("[" + in.path("lang").asText() + "] " + t));
            }
            byte[] out = b.append("]}").toString().getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, out.length);
            x.getResponseBody().write(out);
            x.close();
        });
        server.start();
        use(true);
    }

    private void use(boolean ukrainian) {
        DescTranslate.use("http://127.0.0.1:" + server.getAddress().getPort() + "/", file, ukrainian);
    }

    @After
    public void stop() throws Exception {
        server.stop(0);
        DescTranslate.use(null, file, true);
        Files.deleteIfExists(file.toPath());
    }

    private static void ask(String kind, String... texts) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        DescTranslate.requestAll(Arrays.asList(texts), kind, done::countDown);
        assertTrue(done.await(10, TimeUnit.SECONDS));
    }

    @Test
    public void whatIsForeign() {
        for (String s : new String[]{"привет как дела", "где скачать", "Это не работает", "hello there my friend", "Ahoj, jak se máš?", "кто играть"})
            assertTrue(s, DescTranslate.foreign(s, true, ""));
        for (String s : new String[]{"привіт, як справи", "де ти там", "хто сервер", "gg", "Sodium", "ну та", "@GummerDragon :heart:", "https://modrinth.com/mod/sodium for", "123"})
            for (String author : new String[]{"", "uk", "en"}) assertFalse(s, DescTranslate.foreign(s, true, author));
        for (String author : new String[]{"", "uk", "en"}) {
            assertTrue(DescTranslate.foreign("привіт", false, author));
            assertTrue(DescTranslate.foreign("привет", false, author));
            assertFalse(DescTranslate.foreign("hello there", false, author));
            assertFalse(DescTranslate.foreign("Ahoj, jak se máš?", false, author));
            assertFalse(DescTranslate.foreign("look at @Василь", false, author));
        }
    }

    /** Гаммер: «Якщо в гравця укр версія лаунчера і він пише англ - не перекладати. Якщо англ - перекладати». */
    @Test
    public void latinDependsOnWhoWroteIt() {
        String english = "how do I install this mod";
        assertFalse(DescTranslate.foreign(english, true, "uk"));
        assertTrue(DescTranslate.foreign(english, true, "en"));
        assertTrue(DescTranslate.foreign(english, true, ""));
        assertTrue(DescTranslate.foreign("nice build", true, "en"));
        for (String s : new String[]{"nice build", "gg wp", "Sodium Lithium Create Better Combat", "gg wp ez lol"}) assertFalse(s, DescTranslate.foreign(s, true, ""));
        assertTrue("російське перекладається, хай хто його написав", DescTranslate.foreign("привет как дела", true, "uk"));
    }

    @Test
    public void sameWordsOfTwoPeople() {
        String s = "good night everybody";
        DescTranslate.wrote("uk", s);
        assertFalse(DescTranslate.missing(s, DescTranslate.TALK));
        DescTranslate.wrote("en", s);
        assertTrue(DescTranslate.missing(s, DescTranslate.TALK));
        DescTranslate.wrote("", s);
        assertFalse(DescTranslate.missing(s, DescTranslate.TALK));
        assertTrue("приватне перекладається на прохання", DescTranslate.can(s, DescTranslate.PRIVATE));
    }

    @Test
    public void chatTranslationCanBeTurnedOff() throws Exception {
        String s = "where is the settings button of this launcher";
        ask(DescTranslate.TALK, s);
        assertEquals("[uk] " + s, DescTranslate.cachedAll(s, DescTranslate.TALK));
        com.gummer.launcher.prefs.LauncherPrefs.set(DescTranslate.CHAT_ON, false);
        try {
            assertNull(DescTranslate.cachedAll(s, DescTranslate.TALK));
            assertFalse(DescTranslate.missing("another english sentence that is new", DescTranslate.TALK));
            assertEquals("обговорення перекладаються далі", "[uk] " + s, DescTranslate.cachedAll(s, DescTranslate.POST));
        } finally {
            com.gummer.launcher.prefs.LauncherPrefs.set(DescTranslate.CHAT_ON, true);
        }
        assertEquals("[uk] " + s, DescTranslate.cachedAll(s, DescTranslate.TALK));
    }

    @Test
    public void paragraphsKeepTheirPlaceAndAreAskedOnce() throws Exception {
        String post = "First unique paragraph here\n\nвже українською, привіт\nSecond unique paragraph";
        DescTranslate.wrote("en", post, "Second unique paragraph");
        assertTrue(DescTranslate.missing(post, DescTranslate.POST));
        assertNull(DescTranslate.cachedAll(post, DescTranslate.POST));
        ask(DescTranslate.POST, post);
        assertEquals("[uk] First unique paragraph here\n\nвже українською, привіт\n[uk] Second unique paragraph", DescTranslate.cachedAll(post, DescTranslate.POST));
        assertFalse(DescTranslate.missing(post, DescTranslate.POST));
        assertEquals(1, asked.size());
        assertEquals("post", asked.get(0).path("kind").asText());
        assertEquals(2, asked.get(0).path("items").size());
        ask(DescTranslate.TALK, "Second unique paragraph"); // той самий абзац у чаті: без запиту
        assertEquals(1, asked.size());
    }

    @Test
    public void refusedIsNotAskedAgainSoon() throws Exception {
        String s = "over the limit text one";
        ask(DescTranslate.TALK, s);
        assertNull(DescTranslate.cachedAll(s, DescTranslate.TALK));
        assertFalse(DescTranslate.missing(s, DescTranslate.TALK));
        ask(DescTranslate.TALK, s);
        assertEquals(1, asked.size());
    }

    @Test
    public void privateStaysOffTheDisk() throws Exception {
        ask(DescTranslate.PRIVATE, "my secret words for you");
        ask(DescTranslate.TALK, "open words for everybody");
        assertEquals("[uk] my secret words for you", DescTranslate.cachedAll("my secret words for you", DescTranslate.PRIVATE));
        for (int i = 0; i < 100 && !file.isFile(); i++) Thread.sleep(100);
        String saved = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        assertTrue(saved.contains("open words for everybody"));
        assertFalse(saved.contains("secret words"));
    }

    @Test
    public void englishLauncherAsksForEnglish() throws Exception {
        use(false);
        String s = "щось зовсім нове для англійської";
        ask(DescTranslate.TALK, s, "only english here");
        assertEquals("[en] " + s, DescTranslate.cachedAll(s, DescTranslate.TALK));
        assertEquals(1, asked.get(0).path("items").size());
        assertEquals("en", asked.get(0).path("lang").asText());
    }

    /** 25.12.2026: гравець перемкнув мову у відкритому лаунчері. */
    @Test
    public void languageChangesWithoutRestart() throws Exception {
        File english = File.createTempFile("translate-en", ".json");
        assertTrue(english.delete());
        String russian = "привет как дела сегодня", native1 = "зовсім нова думка для перемикання";
        ask(DescTranslate.TALK, russian);
        assertEquals("[uk] " + russian, DescTranslate.cachedAll(russian, DescTranslate.TALK));
        assertNull(DescTranslate.cachedAll(native1, DescTranslate.TALK));
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        DescTranslate.use(url, english, false);
        assertNull("переклад старою мовою не показується", DescTranslate.cachedAll(russian, DescTranslate.TALK));
        assertTrue(DescTranslate.missing(native1, DescTranslate.TALK));
        ask(DescTranslate.TALK, russian, native1);
        assertEquals("[en] " + russian, DescTranslate.cachedAll(russian, DescTranslate.TALK));
        assertEquals("[en] " + native1, DescTranslate.cachedAll(native1, DescTranslate.TALK));
        DescTranslate.use(url, file, true); // назад: українське з файла, без нового запиту
        int before = asked.size();
        ask(DescTranslate.TALK, russian);
        for (int i = 0; i < 50 && DescTranslate.cachedAll(russian, DescTranslate.TALK) == null; i++) Thread.sleep(20);
        assertEquals("[uk] " + russian, DescTranslate.cachedAll(russian, DescTranslate.TALK));
        assertEquals(before, asked.size());
        String uk = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8), en = new String(Files.readAllBytes(english.toPath()), StandardCharsets.UTF_8);
        assertTrue(uk.contains("[uk]") && !uk.contains("[en]"));
        assertTrue(en.contains("[en]") && !en.contains("[uk]"));
        Files.deleteIfExists(english.toPath());
    }
}
