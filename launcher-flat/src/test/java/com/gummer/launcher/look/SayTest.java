package com.gummer.launcher.look;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.manage.DescTranslate;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import javax.swing.SwingUtilities;
import java.io.File;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 25.12.2026: назви спільноти перекладаються лише в англійському лаунчері, свої ніколи, показ рівно один раз. */
public class SayTest {

    private HttpServer server;
    private File file;
    private volatile int delay;

    /** Підставний сервер: «X» -> «EN X». */
    @Before
    public void start() throws Exception {
        file = File.createTempFile("say", ".json");
        assertTrue(file.delete());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            JsonNode in = new ObjectMapper().readTree(x.getRequestBody());
            try {
                Thread.sleep(delay);
            } catch (InterruptedException e) {
                return;
            }
            StringBuilder b = new StringBuilder("{\"ok\":true,\"tr\":[");
            for (int i = 0; i < in.path("items").size(); i++) {
                if (i > 0) b.append(',');
                b.append(new ObjectMapper().writeValueAsString("EN " + in.path("items").path(i).path("t").asText()));
            }
            byte[] out = b.append("]}").toString().getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, out.length);
            x.getResponseBody().write(out);
            x.close();
        });
        server.start();
    }

    private void use(boolean ukrainian) {
        DescTranslate.use("http://127.0.0.1:" + server.getAddress().getPort() + "/", file, ukrainian);
    }

    @After
    public void stop() {
        DescTranslate.use(null, null, true);
        server.stop(0);
        file.delete();
    }

    private static int shown(List<String> texts) throws Exception {
        final AtomicInteger n = new AtomicInteger();
        final CountDownLatch done = new CountDownLatch(1);
        SwingUtilities.invokeAndWait(() -> Say.once(texts, () -> {
            n.incrementAndGet();
            done.countDown();
        }));
        assertTrue(done.await(10, TimeUnit.SECONDS));
        Thread.sleep(3000); // межа очікування 2,5 с не має показати вдруге
        SwingUtilities.invokeAndWait(() -> {
        });
        return n.get();
    }

    @Test
    public void namesAreEnglishOnlyInTheEnglishLauncher() throws Exception {
        String theirs = "Зимова хатинка для проби", latin = "Better Vanilla", tag = "Виживання";
        use(false);
        assertEquals(1, shown(Say.titles(theirs, latin, tag)));
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("EN " + theirs, Say.title(theirs, false));
            assertEquals("своя назва лишається своєю", theirs, Say.title(theirs, true));
            assertEquals(latin, Say.title(latin, false));
            assertEquals("en виживання", Say.tag(tag));
            assertEquals("PvP", Say.tag("PvP"));
        });
        use(true);
        assertTrue(Say.titles(theirs, latin).isEmpty());
        SwingUtilities.invokeAndWait(() -> {
            assertEquals(theirs, Say.title(theirs, false));
            assertEquals("Winter House Of Mine", Say.title("Winter House Of Mine", false));
            assertEquals(tag, Say.tag(tag));
        });
        assertEquals(1, shown(Arrays.asList("уже українською, нічого чекати")));
    }

    /** Чат: крапки не довше дозволеного, далі оригінал; поки перекладач спізнюється, наступні тексти крапок не мають. */
    @Test
    public void slowTranslatorHidesNothingForLong() throws Exception {
        final String first = "перше повільне повідомлення", second = "друге повільне повідомлення", talk = DescTranslate.TALK;
        final AtomicInteger changed = new AtomicInteger();
        final Runnable redraw = changed::incrementAndGet;
        delay = 1500;
        use(false);
        SwingUtilities.invokeAndWait(() -> {
            Say.fetch(Arrays.asList(first), talk, 400, redraw);
            assertTrue(Say.waiting(first));
            Say.fetch(Arrays.asList(first), talk, 400, redraw); // ще одне оновлення чату відлік не подовжує
        });
        Thread.sleep(700);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("час крапок минув", 1, changed.get());
            assertTrue(!Say.waiting(first) && Say.asking(first));
            assertEquals(first, Say.now(first, talk));
            Say.fetch(Arrays.asList(first, second), talk, 400, redraw);
            assertTrue("перекладач спізнюється: одразу оригінал", !Say.waiting(second));
        });
        Thread.sleep(3200);
        SwingUtilities.invokeAndWait(() -> {
            assertEquals("EN " + first, Say.now(first, talk));
            assertEquals("EN " + second, Say.now(second, talk));
            assertTrue(!Say.asking(first) && !Say.asking(second));
            assertEquals(3, changed.get());
        });
    }
}
