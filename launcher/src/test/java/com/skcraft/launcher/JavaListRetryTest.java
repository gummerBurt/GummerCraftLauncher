package com.skcraft.launcher;

import com.skcraft.launcher.util.Environment;
import com.sun.net.httpserver.HttpServer;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 01.01.2027, тікет #812: список Java не завантажився на старті, і до перезапуску лаунчера не встановлювалась жодна збірка. */
public class JavaListRetryTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void asksAgainAndKeepsACopy() throws Exception {
        final String os = Environment.getInstance().getMojangOs();
        final byte[] body = ("{\"" + os + "\":{\"17\":[]}}").getBytes(StandardCharsets.UTF_8);
        final AtomicInteger status = new AtomicInteger(404), asked = new AtomicInteger();
        HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        http.createContext("/", x -> {
            asked.incrementAndGet();
            byte[] out = status.get() == 200 ? body : new byte[0];
            x.sendResponseHeaders(status.get(), out.length == 0 ? -1 : out.length);
            if (out.length > 0) x.getResponseBody().write(out);
            x.close();
        });
        http.start();
        try {
            File base = tmp.newFolder("launcher");
            Launcher launcher = new Launcher(base);
            launcher.getProperties().setProperty("javaVersionManifestUrl", "http://127.0.0.1:" + http.getAddress().getPort() + "/java.json?key=%s");

            InstanceList list = new InstanceList(launcher);
            list.retryJavaVersions();
            assertTrue("немає ні мережі, ні копії", list.getJavaVersionsFor(os).isEmpty());

            status.set(200);
            list.retryJavaVersions();
            assertTrue("інтернет повернувся без перезапуску лаунчера", list.getJavaVersionsFor(os).containsKey("17"));
            int n = asked.get();
            list.retryJavaVersions();
            assertEquals("список є, більше не питаємо", n, asked.get());

            status.set(404);
            InstanceList next = new InstanceList(launcher); // наступний запуск без мережі
            next.retryJavaVersions();
            assertTrue("копія з диска", next.getJavaVersionsFor(os).containsKey("17"));
        } finally {
            http.stop(0);
        }
    }
}
