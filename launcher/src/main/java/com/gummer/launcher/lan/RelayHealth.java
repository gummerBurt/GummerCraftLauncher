/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.lan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.java.Log;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLConnection;

/**
 * 27.12.2026: чи працює {@code e4mc.link}. Моди e4mc та e4all у збірці ходять лише туди і запасного не мають, тож коли
 * він лежить, світ відкриває тунель лаунчера ({@link FriendNet}) через інший ретранслятор. Збіркам без мода перевірка
 * не потрібна: тунель перебирає ретранслятори сам.
 */
@Log
final class RelayHealth {

    static final String BROKER = "https://broker.e4mc.link/getBestRelay";
    private static final int TIMEOUT_MS = 4000;
    private static final long KEEP_MS = 5L * 60 * 1000;

    private static long at;
    private static boolean down;

    private RelayHealth() {
    }

    /** Мережа, до 8 с, якщо не відповідає; не з потоку інтерфейсу. */
    static synchronized boolean e4mcDown() {
        long now = System.currentTimeMillis();
        if (at == 0 || now - at > KEEP_MS) {
            down = down(System.getProperty("gummer.relay.probe", BROKER), 25565);
            at = now;
        }
        return down;
    }

    /** Список ретрансляторів не відповідає або той, кого він назвав, не пускає гравців. */
    static boolean down(String broker, int playersPort) {
        try {
            URLConnection c = new URL(broker).openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            String host;
            try (InputStream in = c.getInputStream()) {
                JsonNode n = new ObjectMapper().readTree(in);
                host = n == null ? "" : n.path("host").asText("");
            }
            if (host.isEmpty()) throw new IOException("no relay in the answer");
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(host, playersPort), TIMEOUT_MS);
            }
            return false;
        } catch (IOException e) {
            log.info("Friend play: e4mc.link does not answer, the launcher opens the world itself: " + e);
            return true;
        }
    }
}
