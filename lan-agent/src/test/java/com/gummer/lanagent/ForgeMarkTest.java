package com.gummer.lanagent;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/** 31.12.2026: Forge від 1.20.2 через ретранслятор не пускав жодного друга (#791). */
public class ForgeMarkTest {

    @Test
    public void relayGetsTheMarkItKnowsAndTheHostGetsTheRealOne() {
        for (String host : new String[]{"rack-gullible.de.e4mc.link", "skier-daffodil.world.gummercraft.fun"}) {
            String sent = ForgeMark.sent(host + "\0FORGE");
            assertEquals(host + "\0FML3\0", sent);
            assertEquals(host + "\0FORGE", ForgeMark.read(sent));
        }
        // крапку в кінці ретранслятор теж не розуміє
        assertEquals("a.e4mc.link\0FML3\0", ForgeMark.sent("A.e4mc.link.\0FORGE"));
    }

    public static final class Packet {
        private final int version;
        private final String host;
        private final int port;

        public Packet(int version, String host, int port) {
            this.version = version;
            this.host = host;
            this.port = port;
        }
    }

    @Test
    public void addressWithPropertiesSince264() throws Exception {
        String sent = ForgeMark.sent("haiku.de.e4mc.link?FORGE=0");
        assertEquals("haiku.de.e4mc.link\0FML3\0", sent);
        assertEquals("haiku.de.e4mc.link", ForgeMark.sent("haiku.de.e4mc.link?_o=x"));
        assertEquals("mc.gummercraft.fun?FORGE=0", ForgeMark.sent("mc.gummercraft.fun?FORGE=0"));
        Packet p = (Packet) ForgeMark.read(new Packet(800, sent, 25565));
        assertEquals("800 haiku.de.e4mc.link?FORGE=0 25565", p.version + " " + p.host + " " + p.port);
        Packet same = new Packet(800, "haiku.de.e4mc.link", 25565);
        org.junit.Assert.assertSame(same, ForgeMark.read((Object) same));
    }

    @Test
    public void otherServersSeeWhatTheGameSends() {
        for (String s : new String[]{"mc.gummercraft.fun\0FORGE", "192.168.0.5\0FORGE", "a.e4mc.link", "a.e4mc.link\0FML3\0",
                "e4mc.link.example.com\0FORGE", "", "\0FORGE"}) assertEquals(s, ForgeMark.sent(s));
        for (String s : new String[]{"a.e4mc.link\0FORGE", "a.e4mc.link", "", "a\0FML2\0"}) assertEquals(s, ForgeMark.read(s));
        assertNull(ForgeMark.sent(null));
        assertNull(ForgeMark.read((String) null));
    }
}
