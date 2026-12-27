package com.gummer.launcher.lan;

import com.gummer.launcher.server.ServerPing;
import org.junit.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;

import static org.junit.Assert.*;

/** 27.12.2026: світ друга шукається у своїй мережі, а не за відповіддю гравця «поруч чи далеко». */
public class NearWorldTest {

    @Test
    public void repliesOnlyToMyQuestion() {
        String token = "0123456789abcdef0123456789abcdef";
        assertEquals(54778, NearWorld.port(NearWorld.HERE + token + " 54778", token));
        assertEquals(0, NearWorld.port(NearWorld.HERE + "ffffffffffffffffffffffffffffffff 54778", token));
        assertEquals(0, NearWorld.port(NearWorld.HERE + token + " 70000", token));
        assertEquals(0, NearWorld.port(NearWorld.HERE + token + " 25565 x", token));
        assertEquals(0, NearWorld.port("[MOTD]Nick - World[/MOTD][AD]54778[/AD]", token));
    }

    @Test
    public void onlyRelayAddressesAreLookedFor() {
        assertTrue(ServerPing.relay("abc.eu.e4mc.link:25565"));
        assertTrue(ServerPing.relay("Abc.eu.e4mc.link"));
        assertFalse("наш сервер", ServerPing.relay("play.gummercraft.fun"));
        assertFalse("уже адреса в мережі", ServerPing.relay("192.168.0.10:54778"));
        assertFalse(ServerPing.relay("localhost:25565"));
        assertEquals("abc.eu.e4mc.link", ServerPing.hostOf(" Abc.eu.e4mc.link:25565 "));
    }

    /** Ніхто не відповів: до секунди, і гра йде за адресою в інтернеті. */
    @Test
    public void nobodyAnswers() {
        long t = System.currentTimeMillis();
        assertNull(NearWorld.find("nobody.test.e4mc.link", null));
        long ms = System.currentTimeMillis() - t;
        assertTrue("пошук " + ms + " мс", ms < 2500);
        assertNull(NearWorld.find(null, null));
    }

    /** Порт відкритий, але там не гра. */
    @Test
    public void strangePortIsNotAWorld() throws Exception {
        try (ServerSocket s = new ServerSocket()) {
            s.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0));
            assertFalse(ServerPing.answers("127.0.0.1:" + s.getLocalPort(), 300));
        }
    }
}
