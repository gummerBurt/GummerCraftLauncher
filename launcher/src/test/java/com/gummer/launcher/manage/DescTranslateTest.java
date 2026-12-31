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
    /** Бодя переклав і те, на що не вистачило ліміту. */
    private volatile boolean bodya;
    /** Відбитки виправленого, які сервер віддасть на «fixed», і з якого часу лаунчер питав. */
    private volatile String fixed = "";
    private final List<Long> since = new CopyOnWriteArrayList<Long>();
    /** Сервер лежить. */
    private volatile boolean down;

    /** Підставний сервер: «X» -> «[uk] X»; тексту зі словом limit не перекладає. */
    @Before
    public void start() throws Exception {
        file = File.createTempFile("translate", ".json");
        assertTrue(file.delete());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            JsonNode in = new ObjectMapper().readTree(x.getRequestBody());
            if (in.has("fixed")) {
                since.add(in.path("fixed").asLong());
                byte[] f = ("{\"ok\":true,\"now\":1000,\"fixed\":[" + fixed + "]}").getBytes(StandardCharsets.UTF_8);
                x.sendResponseHeaders(down ? 503 : 200, down ? -1 : f.length);
                if (!down) x.getResponseBody().write(f);
                x.close();
                return;
            }
            asked.add(in);
            if (down) {
                x.sendResponseHeaders(503, -1);
                x.close();
                return;
            }
            StringBuilder b = new StringBuilder("{\"ok\":true,\"tr\":[");
            for (int i = 0; i < in.path("items").size(); i++) {
                String t = in.path("items").path(i).path("t").asText();
                if (i > 0) b.append(',');
                b.append(t.contains("limit") && !bodya ? "null" : new ObjectMapper().writeValueAsString("[" + in.path("lang").asText() + "] " + t));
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

    private void waitFor(java.util.concurrent.Callable<Boolean> what) throws Exception {
        long end = System.currentTimeMillis() + 10_000;
        while (!what.call()) {
            assertTrue("не дочекались", System.currentTimeMillis() < end);
            Thread.sleep(20);
        }
    }

    /** Гаммер про виправлені переклади: «а забустити його зміну можна?». Забувається лише виправлене, решта лишається в кеші. */
    @Test
    public void correctedTranslationsAreFetchedAgain() throws Exception {
        String bad = "Adds a corrected thing to the game", good = "Adds an untouched thing to the game";
        ObjectMapper m = new ObjectMapper();
        File mine = File.createTempFile("corrected", ".json");
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        ask(DescTranslate.TALK, "where is the limit of this button"); // черга порожня, у кеші нічого не додалось
        since.clear();
        DescTranslate.use(null, mine, false);
        m.writeValue(mine, Arrays.asList(Arrays.asList("Mod\n" + bad, "старе"), Arrays.asList("Інша назва\n" + bad, "старе"), Arrays.asList("Mod\n" + good, "добре")));
        down = true;
        DescTranslate.use(url, mine, true);
        waitFor(() -> since.size() == 1 && DescTranslate.cached(good, "Mod") != null);
        assertEquals("сервер лежить: старе краще, ніж нічого", "старе", DescTranslate.cached(bad, "Mod"));
        down = false;
        fixed = "\"" + DescTranslate.print(bad) + "\",\"0123456789abcdef\"";
        DescTranslate.use(url, mine, true);
        waitFor(() -> since.size() == 2 && DescTranslate.cached(bad, "Mod") == null);
        assertEquals("про перший раз сервер не відповів, тож питаємо з початку", 0L, (long) since.get(1));
        assertNull("той самий текст під іншою назвою", DescTranslate.cached(bad, "Інша назва"));
        assertEquals("добре", DescTranslate.cached(good, "Mod"));
        waitFor(() -> m.readTree(mine).size() == 2);
        assertEquals("1000", m.readTree(mine).path(0).path(0).asText());
        fixed = "";
        DescTranslate.use(null, mine, false);
        DescTranslate.use(url, mine, true);
        waitFor(() -> since.size() == 3 && DescTranslate.cached(good, "Mod") != null);
        assertEquals("наступного разу лише новіше", 1000L, (long) since.get(2));
        CountDownLatch done = new CountDownLatch(1);
        DescTranslate.request(bad, "Mod", s -> done.countDown());
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals("[uk] " + bad, DescTranslate.cached(bad, "Mod"));
        Files.deleteIfExists(mine.toPath());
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

    /** Гаммер: «Перекласти» «тільки під іншомовними ніж мова лаунчера повідомленнями». */
    @Test
    public void translateIsOfferedOnlyUnderForeignMessages() {
        for (String s : new String[]{"how are you", "do you want to play", "привет как дела", "Это не работает", "jak se máš", "привіт\nwhere are you now"})
            assertTrue(s, DescTranslate.offer(s));
        for (String s : new String[]{"привіт, як справи", "gg wp", "nice build", "Sodium Lithium Create Better Combat", "ok", "https://modrinth.com/mod/sodium", "😀 😀 gg wp", ""})
            assertFalse(s, DescTranslate.offer(s));
        assertTrue("права кнопка перекладе і це", DescTranslate.can("nice build", DescTranslate.PRIVATE));
        use(false);
        assertTrue(DescTranslate.offer("привіт"));
        assertTrue(DescTranslate.offer("привет"));
        assertFalse(DescTranslate.offer("how are you"));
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

    private static final java.util.concurrent.atomic.AtomicInteger arrived = new java.util.concurrent.atomic.AtomicInteger();

    static {
        DescTranslate.onArrived(arrived::incrementAndGet);
    }

    private static void wait(int was) throws Exception {
        for (int i = 0; i < 700 && arrived.get() == was; i++) Thread.sleep(10);
        assertEquals(was + 1, arrived.get());
    }

    /** 25.12.2026 (гаммер: «Про обсервер чув?»): переклад приходить сам, а не з наступним відкриттям сторінки. */
    @Test
    public void lateTranslationComesByItself() throws Exception {
        String s = "this one is over the limit today", d = "Adds a  limit to hoppers";
        CountDownLatch done = new CountDownLatch(1);
        ask(DescTranslate.TALK, s);
        DescTranslate.request(d, "Hopper", x -> done.countDown());
        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertTrue(DescTranslate.awaited(s, DescTranslate.TALK));
        assertNull(DescTranslate.cached(d, "Hopper"));
        int before = asked.size(), was = arrived.get();
        bodya = true;
        DescTranslate.arrived("uk", Arrays.asList("0123456789abcdef")); // чуже
        DescTranslate.arrived("en", Arrays.asList(DescTranslate.print(s))); // не наша мова
        Thread.sleep(400);
        assertEquals(before, asked.size());
        DescTranslate.arrived("uk", Arrays.asList("0123456789abcdef", DescTranslate.print("Adds a limit to hoppers")));
        wait(was);
        assertEquals("[uk] Adds a limit to hoppers", DescTranslate.cached(d, "Hopper"));
        assertEquals("лише своє і одним запитом", before + 1, asked.size());
        assertEquals("Hopper", asked.get(before).path("items").path(0).path("n").asText());
        assertTrue("на решту чекаємо далі", DescTranslate.awaited(s, DescTranslate.TALK));
        DescTranslate.arrived("uk", Arrays.asList(DescTranslate.print(s)));
        wait(was + 1);
        assertEquals("[uk] " + s, DescTranslate.cachedAll(s, DescTranslate.TALK));
        assertFalse(DescTranslate.awaited(s, DescTranslate.TALK));
        DescTranslate.arrived("uk", Arrays.asList(DescTranslate.print(s)));
        Thread.sleep(400);
        assertEquals("те саме вдруге не питаємо", before + 2, asked.size());
    }

    /** Зв'язку не було, підказка пройшла повз: питаємо раз, коли він з'явився. Ще не готове: чекаємо далі. */
    @Test
    public void afterReconnectAskedOnce() throws Exception {
        String s = "another text over the limit now";
        ask(DescTranslate.TALK, s);
        ask(DescTranslate.PRIVATE, "secret over the limit");
        assertFalse("приватне на сервері не зберігається", DescTranslate.awaited("secret over the limit", DescTranslate.PRIVATE));
        int before = asked.size(), was = arrived.get();
        DescTranslate.reconnected();
        for (int i = 0; i < 700 && asked.size() == before; i++) Thread.sleep(10);
        Thread.sleep(300);
        assertEquals(before + 1, asked.size());
        assertEquals("перекладу ще немає: перемальовувати нічого", was, arrived.get());
        assertTrue(DescTranslate.awaited(s, DescTranslate.TALK));
        bodya = true;
        DescTranslate.arrived("uk", Arrays.asList(DescTranslate.print(s)));
        wait(was);
        assertEquals("[uk] " + s, DescTranslate.cachedAll(s, DescTranslate.TALK));
        DescTranslate.reconnected();
        Thread.sleep(300);
        assertEquals("чекати нема на що", before + 2, asked.size());
    }

    private static final java.util.concurrent.atomic.AtomicInteger revived = new java.util.concurrent.atomic.AtomicInteger();

    static {
        DescTranslate.onRevived(revived::incrementAndGet);
    }

    /** 25.12.2026 (макбук гаммера): невдалий запит не лишає чат чужою мовою на 5 хвилин, після паузи питаємо самі. */
    @Test
    public void failedRequestIsRepeatedByItself() throws Exception {
        long[] was = DescTranslate.pauses;
        DescTranslate.pauses = new long[]{200, 400};
        try {
            String s = "the server was down when i asked about this", later = "and this one was shown while it was down";
            down = true;
            int n = revived.get();
            ask(DescTranslate.TALK, s);
            assertNull(DescTranslate.cachedAll(s, DescTranslate.TALK));
            assertTrue(DescTranslate.offline());
            assertFalse(DescTranslate.missing(later, DescTranslate.TALK));
            assertTrue(DescTranslate.lacks(later, DescTranslate.TALK));
            for (int i = 0; i < 500 && asked.size() < 2; i++) Thread.sleep(10); // повтор теж не вдався
            assertEquals(n, revived.get());
            down = false;
            for (int i = 0; i < 700 && revived.get() == n; i++) Thread.sleep(10);
            assertEquals(n + 1, revived.get());
            assertEquals("[uk] " + s, DescTranslate.cachedAll(s, DescTranslate.TALK));
            assertTrue(DescTranslate.missing(later, DescTranslate.TALK));
            int all = asked.size();
            Thread.sleep(700);
            assertEquals("сервер ожив: більше не питаємо", all, asked.size());
        } finally {
            DescTranslate.pauses = was;
        }
    }

    @Test
    public void newLanguageIsAskedRightAfterAFailure() throws Exception {
        down = true;
        ask(DescTranslate.TALK, "nobody answers this question here");
        assertTrue(DescTranslate.offline());
        down = false;
        use(false);
        assertFalse(DescTranslate.offline());
        String s = "старі повідомлення чату";
        ask(DescTranslate.TALK, s);
        assertEquals("[en] " + s, DescTranslate.cachedAll(s, DescTranslate.TALK));
    }

    /** Відбиток такий самий, як у launcherTranslate.php: hash('sha256', 'Adds trains'). */
    @Test
    public void printIsTheSameAsOnTheServer() {
        assertEquals("48886010425c27d6", DescTranslate.print("Adds\u00a0 trains "));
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
        // файл читається у фоні: запит, який його випередив, пішов би на сервер ще раз
        for (int i = 0; i < 200 && DescTranslate.cachedAll(russian, DescTranslate.TALK) == null; i++) Thread.sleep(20);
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
