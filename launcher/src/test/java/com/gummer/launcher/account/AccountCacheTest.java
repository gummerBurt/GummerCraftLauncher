/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.gummer.launcher.prefs.LauncherPrefs;
import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** 27.12.2026: «Змінити акаунт»: назад до вже відкритого одразу, і ніколи не дані іншого акаунта. */
public class AccountCacheTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();
    private HttpServer server;
    private ExecutorService pool;

    /** Відповідь профілю називає гравця за токеном «t-нік»; «t-slow» відповідає довго. */
    @Before
    public void start() throws Exception {
        LauncherPrefs.init(tmp.newFolder());
        ServerAccount.forget();
        LauncherPrefs.set("serverAccountKnown", "[]");
        pool = Executors.newCachedThreadPool();
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(pool);
        server.createContext("/", x -> {
            ByteArrayOutputStream in = new ByteArrayOutputStream();
            InputStream is = x.getRequestBody();
            byte[] buf = new byte[4096];
            for (int n; (n = is.read(buf)) > 0; ) in.write(buf, 0, n);
            String body = new String(in.toByteArray(), StandardCharsets.UTF_8), who = body.replaceAll(".*token=t-([A-Za-z]+).*", "$1");
            if (who.equals("slow")) {
                try {
                    Thread.sleep(700);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] out = ("{\"ok\":true,\"status\":\"ok\",\"nick\":\"" + who + "\",\"uuid\":\"\",\"skin\":false}").getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().set("Content-Type", "application/json");
            x.sendResponseHeaders(200, out.length);
            x.getResponseBody().write(out);
            x.close();
        });
        server.start();
        Properties p = new Properties();
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/api/launcher";
        for (ServerAccount.Target t : ServerAccount.Target.values()) p.setProperty(t.property, url);
        AccountCache.start(p, tmp.newFolder());
    }

    @After
    public void stop() {
        ServerAccount.leave();
        LauncherPrefs.set("serverAccountKnown", "[]");
        LauncherPrefs.set("serverAccountNick", "");
        server.stop(0);
        pool.shutdownNow();
    }

    private static void login(String nick) throws Exception {
        Method m = ServerAccount.class.getDeclaredMethod("remember", ServerAccount.Login.class);
        m.setAccessible(true);
        m.invoke(null, new ServerAccount.Login("t-" + nick, nick, "", System.currentTimeMillis() / 1000 + 30 * 86400));
        AccountCache.refresh();
    }

    private static String shown() {
        return AccountCache.profile() == null ? null : AccountCache.profile().path("nick").asText();
    }

    private static void await(String nick) throws InterruptedException {
        for (int i = 0; i < 250 && (!nick.equals(shown()) || AccountCache.skin(ServerAccount.Target.STALDAYZ) == null
                || AccountCache.skin(ServerAccount.Target.GUMMERCRAFT) == null); i++) Thread.sleep(20);
        assertEquals(nick, shown());
        assertNotNull(AccountCache.skin(ServerAccount.Target.STALDAYZ));
    }

    @Test
    public void switchingKeepsEachAccountItsOwnData() throws Exception {
        login("Rico");
        await("Rico");
        login("Brat");
        String now = shown();
        if (now != null) assertEquals("чужий кабінет не показуємо", "Brat", now);
        await("Brat");

        ServerAccount.use("Rico");
        assertEquals("назад без чекання", "Rico", shown());
        assertNotNull(AccountCache.skin(ServerAccount.Target.GUMMERCRAFT));

        login("slow"); // відповідь ще в дорозі, а гравець уже в іншому акаунті
        assertNull(shown());
        Thread.sleep(60);
        ServerAccount.use("Brat");
        AccountCache.refresh();
        assertEquals("Brat", shown());
        Thread.sleep(900);
        assertEquals("запізніла відповідь не для цього акаунта", "Brat", shown());

        ServerAccount.leave();
        assertNull(shown());
        ServerAccount.use("Brat");
        assertNull("вийшов: дані забуто", shown());
        ServerAccount.use("Rico");
        assertEquals("інший акаунт цього ПК не зачеплено", "Rico", shown());
        KnownAccounts.remove("Brat");
    }
}
