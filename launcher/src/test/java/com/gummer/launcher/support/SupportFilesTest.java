/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.support;

import com.sun.net.httpserver.HttpServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 24.12.2026, тікет #620: скріншоти в підтримку. Chatwoot показує картинку в розмові лише з типом image/*. */
public class SupportFilesTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13};

    private HttpServer server;
    private volatile String body;
    private volatile int code = 200;

    @Before
    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", x -> {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            try (InputStream in = x.getRequestBody()) {
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            }
            body = new String(out.toByteArray(), StandardCharsets.UTF_8);
            byte[] r = "{}".getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(code, r.length);
            x.getResponseBody().write(r);
            x.close();
        });
        server.start();
    }

    @After
    public void stop() {
        server.stop(0);
    }

    private SupportClient client() {
        return new SupportClient("http://127.0.0.1:" + server.getAddress().getPort(), "inbox");
    }

    private static Map.Entry<String, byte[]> file(String name, byte[] b) {
        return new AbstractMap.SimpleEntry<String, byte[]>(name, b);
    }

    @Test
    public void pictureAndLogHaveTheirOwnTypes() throws IOException {
        List<Map.Entry<String, byte[]>> l = new ArrayList<Map.Entry<String, byte[]>>();
        l.add(file("Знімок \"1\".png", PNG));
        l.add(file("launcher.log", "[info] ok".getBytes(StandardCharsets.UTF_8)));
        client().sendFiles("s", 7, "Привіт", l);
        assertTrue(body, body.contains("name=\"content\"\r\n\r\nПривіт\r\n"));
        assertTrue(body, body.contains("filename=\"Знімок 1.png\"\r\nContent-Type: image/png\r\n"));
        assertTrue(body, body.contains("filename=\"launcher.log\"\r\nContent-Type: text/plain; charset=utf-8\r\n"));
    }

    @Test
    public void onlyAPictureHasNoEmptyText() throws IOException {
        List<Map.Entry<String, byte[]>> l = new ArrayList<Map.Entry<String, byte[]>>();
        l.add(file("a.png", PNG));
        client().sendFiles("s", 7, "", l);
        assertFalse(body, body.contains("name=\"content\""));
    }

    @Test
    public void serverErrorIsReported() throws IOException {
        code = 413;
        List<Map.Entry<String, byte[]>> l = new ArrayList<Map.Entry<String, byte[]>>();
        l.add(file("a.png", PNG));
        try {
            client().sendFiles("s", 7, "", l);
            fail();
        } catch (SupportClient.SupportException e) {
            assertEquals(413, e.code);
        }
    }

    @Test
    public void typeComesFromTheContent() {
        assertEquals("image/png", SupportClient.imageType(PNG));
        assertEquals("image/jpeg", SupportClient.imageType(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0}));
        assertEquals("image/webp", SupportClient.imageType("RIFF0000WEBPVP8 ".getBytes(StandardCharsets.US_ASCII)));
        assertEquals("image/gif", SupportClient.imageType("GIF89a".getBytes(StandardCharsets.US_ASCII)));
        byte[] bmp = new byte[32];
        bmp[0] = 'B';
        bmp[1] = 'M';
        bmp[14] = 40;
        assertEquals("image/bmp", SupportClient.imageType(bmp));
        assertNull("лог, що починається з BM", SupportClient.imageType("BMW log: started at 12:00".getBytes(StandardCharsets.US_ASCII)));
        assertNull(SupportClient.imageType(new byte[0]));
        assertNull(SupportClient.imageType(null));
    }
}
