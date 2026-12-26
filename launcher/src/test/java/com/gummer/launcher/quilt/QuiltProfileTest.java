package com.gummer.launcher.quilt;

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

/** 26.12.2026, тікет #697: Quilt Loader 0.30.2 для Minecraft 26.4.1 не існує (404), а 0.30.1 є. */
public class QuiltProfileTest {
    private HttpServer server;
    private String meta;
    private final List<String> asked = new ArrayList<String>();
    private volatile String good = "0.30.1";
    private volatile int code = 404;

    @Before
    public void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", x -> {
            String loader = x.getRequestURI().getPath().split("/")[4];
            asked.add(loader);
            byte[] b = loader.getBytes("UTF-8");
            x.sendResponseHeaders(loader.equals(good) ? 200 : code, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        server.start();
        meta = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @After
    public void stop() {
        server.stop(0);
    }

    private String[] get(String loader) throws Exception {
        String[] used = {loader};
        assertEquals(good, new String(QuiltVersions.profile(meta, "26.4.1", used, () -> Arrays.asList("0.30.2", "0.30.1", "0.30.0", "0.29.2")), "UTF-8"));
        return used;
    }

    @Test
    public void takesTheClosestOlder() throws Exception {
        assertEquals("0.30.1", get("0.30.2")[0]);
        assertEquals(Arrays.asList("0.30.2", "0.30.1"), asked);
    }

    @Test
    public void keepsTheChosenWhenItExists() throws Exception {
        good = "0.30.0";
        assertEquals("0.30.0", get("0.30.0")[0]);
        assertEquals(1, asked.size());
    }

    @Test
    public void oldestTakesNewer() throws Exception {
        assertEquals("0.30.1", get("0.29.2")[0]);
    }

    @Test
    public void nothingFits() throws Exception {
        good = "none";
        String[] used = {"0.30.2"};
        try {
            QuiltVersions.profile(meta, "26.4.1", used, () -> Arrays.asList("0.30.2", "0.30.1"));
            fail();
        } catch (IOException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("404"));
            assertEquals("0.30.2", used[0]);
        }
    }
}
