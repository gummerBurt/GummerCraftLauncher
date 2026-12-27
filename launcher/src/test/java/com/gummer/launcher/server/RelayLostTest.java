/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 26.12.2026 (тікет #620): ретранслятор e4mc відповідає замість світу друга, якого за цією адресою вже немає. */
public class RelayLostTest {

    private static boolean lost(String json) throws Exception {
        return ServerPing.relayLost(new ObjectMapper().readTree(json));
    }

    @Test
    public void relayAnswersInsteadOfTheWorld() throws Exception {
        // serverlistping_response.json з vgskye/e4mc-quiclime
        assertTrue(lost("{\"version\":{\"name\":\"e4mc\",\"protocol\":-1},\"players\":{\"max\":0,\"online\":0},"
                + "\"description\":{\"text\":\"Unknown server. Check address and try again.\"}}"));
        assertFalse(lost("{\"version\":{\"name\":\"1.21.1\",\"protocol\":767},\"players\":{\"max\":8,\"online\":1},"
                + "\"description\":\"Unknown server\"}"));
        assertFalse(lost("{\"players\":{\"max\":0,\"online\":0},\"description\":\"steve - New World\"}"));
        assertFalse(lost("{}"));
    }

    @Test
    public void ownRelayIsNotOurServer() {
        assertTrue(ServerPing.relay("brave-fox.world.gummercraft.fun:25565"));
        assertFalse(ServerPing.relay("play.gummercraft.fun"));
        assertFalse(ServerPing.relay("world.gummercraft.fun"));
    }

    @Test
    public void neverAsksOurServersOrPlainIp() {
        assertFalse(ServerPing.relayLost("play.gummercraft.fun"));
        assertFalse(ServerPing.relayLost("192.168.0.5:25565"));
        assertFalse(ServerPing.relayLost((String) null));
        assertFalse(ServerPing.relayLost(" "));
    }
}
