/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.lanagent;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 31.12.2026: запасний шлях «Гри з другом» для будь-якої версії. */
public class RescueTest {

    private static String find(Pattern p, String s) {
        Matcher m = p.matcher(s);
        return m.find() ? m.group(1) : null;
    }

    @Test
    public void portOfTheWorldInAnyGame() {
        assertEquals("55001", find(Rescue.PORT, "[12:00:01] [Client thread/INFO]: Started on 55001"));
        assertEquals("55001", find(Rescue.PORT, "[31груд.2026 03:26:17.254] [Render thread/INFO] [net.minecraft.client.server.IntegratedServer/]: Started serving on 55001"));
        assertEquals("55001", find(Rescue.PORT, "[12:00:01] [Render thread/INFO]: [System] [CHAT] Local game hosted on port 55001"));
        assertEquals("55001", find(Rescue.PORT, "[12:00:01] [main/INFO]: [CHAT] Local game hosted on port [55001]"));
        assertEquals("Minecraft 26.x", "45177", find(Rescue.PORT, "[31груд.2026 07:49:14.924] [Render thread/INFO] [net.minecraft.client.server.IntegratedServer/]: Published LAN server on port 45177"));
        assertEquals("чужа програма", null, find(Rescue.PORT, "[12:00:01] [Web/INFO]: Webserver started on 8123"));
    }

    /** Слова в журналі можуть змінитись знову: порт однаково треба помітити, а чи це світ, вирішує сам порт. */
    @Test
    public void unknownWordsStillGiveThePort() {
        assertEquals("45177", find(Rescue.MAYBE, "[31груд.2026 07:49:14.924] [Render thread/INFO]: Opened the world to your network, port: 45177"));
        assertEquals("45177", find(Rescue.MAYBE, "[07:49:14] [Render thread/INFO]: Multiplayer scope LAN is now at 0.0.0.0:45177"));
        assertEquals(null, find(Rescue.MAYBE, "[31груд.2026 07:49:14.924] [Render thread/INFO]: Loaded 1290 recipes"));
    }

    @Test
    public void onlyTheHostsOwnWorldIsGuessed() throws Exception {
        assertTrue(mine("{\"version\":{\"name\":\"27.1\",\"protocol\":900},\"description\":\"HostTest - Світ\"}"));
        assertFalse("чужий сервер на тому ж ПК", mine("{\"version\":{\"name\":\"27.1\",\"protocol\":900},\"description\":\"A Minecraft Server\"}"));
        assertFalse("схожий нік", mine("{\"version\":{\"name\":\"27.1\",\"protocol\":900},\"description\":\"HostTest2 - Світ\"}"));
    }

    @Test
    public void addressFromTheMod() {
        assertEquals("a-b.eu.e4mc.link", find(Rescue.ADDRESS, "[e4mc-init/INFO] (e4mc) Domain assigned: a-b.eu.e4mc.link"));
        assertEquals("a-b.e4mc.link", find(Rescue.ADDRESS, "[CHAT] Local game hosted on domain [a-b.e4mc.link] (click here to stop)"));
        assertTrue(Rescue.LOST.matcher("Relay connection lost").find());
    }

    /** Сервер, який на запит стану відповідає цим текстом. */
    private static boolean asked(String json) throws Exception {
        return ask(json, null);
    }

    private static boolean mine(String json) throws Exception {
        return ask(json, "HostTest");
    }

    private static boolean ask(final String json, String nick) throws Exception {
        final ServerSocket s = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try (Socket c = s.accept()) {
                    c.getInputStream().read(new byte[256]);
                    byte[] b = json.getBytes("UTF-8");
                    ByteArrayOutputStream body = new ByteArrayOutputStream();
                    body.write(0);
                    number(body, b.length);
                    body.write(b);
                    ByteArrayOutputStream all = new ByteArrayOutputStream();
                    number(all, body.size());
                    body.writeTo(all);
                    c.getOutputStream().write(all.toByteArray());
                    c.getOutputStream().flush();
                    c.getInputStream().read(new byte[256]);
                } catch (Exception e) {
                    // перевірка скаже сама
                }
            }
        });
        t.start();
        try {
            return nick == null ? Rescue.answers("127.0.0.1", s.getLocalPort()) : Rescue.mine(s.getLocalPort(), nick);
        } finally {
            s.close();
            t.join(2000);
        }
    }

    private static void number(ByteArrayOutputStream o, int n) {
        for (; n > 127; n >>>= 7) o.write(n & 127 | 128);
        o.write(n);
    }

    @Test
    public void onlyTheWorldItselfCounts() throws Exception {
        assertTrue(asked("{\"version\":{\"name\":\"1.20.1\",\"protocol\":763},\"description\":\"Світ\"}"));
        assertFalse("ретранслятор світу вже не знає", asked("{\"version\":{\"name\":\"e4mc\",\"protocol\":-1},\"players\":{\"max\":0},\"description\":\"Unknown server\"}"));
        assertFalse("не гра", asked("{\"error\":404}"));
        ServerSocket s = new ServerSocket(0);
        int free = s.getLocalPort();
        s.close();
        assertFalse("ніхто не слухає", Rescue.answers("127.0.0.1", free));
    }
}
