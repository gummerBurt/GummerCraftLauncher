/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.server;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Онлайн сервера для картки (з 1.32): звичайний «пінг зі списку серверів» Minecraft (Server List Ping), той самий,
 * що робить гра в меню мультиплеєра. Помилка дає null (картка просто без онлайну).
 * З 1.43.7 наші сервери (список "known" у {@link #FEED_URL}) не пінгуються, онлайн береться з файлу node01;
 * якщо файл недоступний, наші адреси пінгуються не частіше, ніж раз на 5 хв, чужі як і раніше.
 */
public final class ServerPing {

    /** Онлайн і максимум гравців. */
    public static final class Status {
        public final int online;
        public final int max;

        Status(int online, int max) {
            this.online = online;
            this.max = max;
        }
    }

    // 14.11.2026: було 60 с, як і таймер опитування, тож кожен другий тік брав кеш і цифра жила ~2 хв.
    // Кеш лише щоб не пінгувати ту саму адресу двічі за один прохід (пак і картка новини з тим самим сервером).
    private static final long CACHE_MS = 15_000L;
    private static final Map<String, Object[]> cache = new ConcurrentHashMap<String, Object[]>();

    private ServerPing() {
    }

    // 03.12.2026 (1.43.7): онлайн наших серверів береться з файлу, який node01 оновлює кожні 10 с прямими пінгами
    // всередині мережі. Пінг кожного відкритого лаунчера через TCPShield (Free-план, поріг мітигації 5 підключень/с
    // на всю мережу) при ~250 гравцях лаунчера на добу впирався в поріг, і TCPShield гальмував вхід у гру всім.
    static final String FEED_URL = "https://launch.gummercraft.fun/status/online.json";
    private static final long FEED_MS = 10_000L;
    /** Файл недоступний: наші адреси пінгуються самі, але не частіше, ніж раз на 5 хв. */
    private static final long FALLBACK_MS = 300_000L;
    private static final Object feedLock = new Object();
    private static long feedAt;
    private static java.util.Set<String> feedKnown;
    private static Map<String, Status> feedServers;

    /** Адреса «host» або «host:port». Блокує до ~5 с, тож лише не з EDT. */
    public static Status query(String address) {
        if (address == null || address.trim().isEmpty()) return null;
        String host = split(address.trim())[0].toLowerCase(java.util.Locale.ROOT);
        boolean feedOk = loadFeed();
        boolean ours;
        synchronized (feedLock) {
            if (feedOk && feedKnown.contains(host)) return feedServers.get(host);
            ours = isOurHost(host) || (feedKnown != null && feedKnown.contains(host));
        }
        long ttl = ours ? FALLBACK_MS : CACHE_MS;
        Object[] cached = cache.get(address);
        if (cached != null && System.currentTimeMillis() - (Long) cached[0] < ttl) {
            return (Status) cached[1];
        }
        Status s;
        try {
            s = ping(address.trim());
        } catch (Exception e) {
            s = null;
        }
        cache.put(address, new Object[]{System.currentTimeMillis(), s});
        return s;
    }

    private static long feedOkAt;

    static boolean isOurHost(String host) {
        return host.equals("gummercraft.fun") || host.endsWith(".gummercraft.fun")
                || host.equals("staldayz.com") || host.endsWith(".staldayz.com")
                || host.equals("gummer.cc") || host.endsWith(".gummer.cc");
    }

    /** true: свіжий файл онлайну є (з нього і відповідати); false: недоступний чи застарілий. */
    private static boolean loadFeed() {
        synchronized (feedLock) {
            long now = System.currentTimeMillis();
            if (now - feedAt < FEED_MS) return feedServers != null && now - feedOkAt < 60_000L;
            feedAt = now;
            java.net.HttpURLConnection c = null;
            try {
                c = (java.net.HttpURLConnection) new java.net.URL(FEED_URL).openConnection();
                c.setConnectTimeout(4000);
                c.setReadTimeout(4000);
                c.setUseCaches(false);
                c.setRequestProperty("User-Agent", "GummerCraftLauncher");
                if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
                // Застарілий файл (служба на node01 зупинилась): годинник сервера проти дати файлу, не годинник гравця.
                long date = c.getDate(), modified = c.getLastModified();
                if (date > 0 && modified > 0 && date - modified > 120_000L) throw new IOException("stale");
                JsonNode root;
                try (java.io.InputStream in = c.getInputStream()) {
                    root = Json.newMapper().readTree(in);
                }
                java.util.Set<String> known = new java.util.HashSet<String>();
                for (JsonNode k : root.path("known")) known.add(k.asText().toLowerCase(java.util.Locale.ROOT));
                Map<String, Status> servers = new java.util.HashMap<String, Status>();
                java.util.Iterator<Map.Entry<String, JsonNode>> it = root.path("servers").fields();
                while (it.hasNext()) {
                    Map.Entry<String, JsonNode> e = it.next();
                    servers.put(e.getKey().toLowerCase(java.util.Locale.ROOT),
                            new Status(e.getValue().path("online").asInt(), e.getValue().path("max").asInt()));
                }
                if (known.isEmpty()) throw new IOException("empty");
                feedKnown = known;
                feedServers = servers;
                feedOkAt = now;
                return true;
            } catch (Exception e) {
                return feedServers != null && now - feedOkAt < 60_000L;
            } finally {
                if (c != null) c.disconnect();
            }
        }
    }

    static String[] split(String address) {
        int colon = address.lastIndexOf(':');
        if (colon > 0 && address.indexOf(':') == colon) {
            return new String[]{address.substring(0, colon), address.substring(colon + 1)};
        }
        return new String[]{address, "25565"};
    }

    /**
     * 26.12.2026 (тікет #620): світ друга за адресою ретранслятора (e4mc, e4all) вже закрито чи відкрито заново. Сам
     * ретранслятор тоді відповідає замість світу: 0 місць і «Unknown server. Check address and try again.». Немає
     * відповіді чи помилка мережі: false, гру не зупиняємо. Блокує до ~8 с, лише не з EDT.
     */
    public static boolean relayLost(String address) {
        if (address == null || address.trim().isEmpty()) return false;
        if (!relay(address)) return false;
        try {
            return relayLost(ask(address.trim(), 4000));
        } catch (Exception e) {
            return false;
        }
    }

    /** 27.12.2026: світи друзів за своїм запасним ретранслятором (node02), а не наші сервери. */
    public static final String OWN_RELAY = ".world.gummercraft.fun";

    /** Адреса світу друга від ретранслятора: ім'я, а не IP, і не наш сервер. */
    public static boolean relay(String address) {
        String host = hostOf(address);
        if (host.endsWith(OWN_RELAY)) return true;
        return !isOurHost(host) && host.matches(".*[a-z].*[.].*[a-z].*");
    }

    /** Адреса без порту, малими літерами. */
    public static String hostOf(String address) {
        return split(address.trim())[0].toLowerCase(java.util.Locale.ROOT);
    }

    /** 27.12.2026: за цією адресою відповідає сервер чи світ гри. Блокує до двох {@code timeoutMs}, лише не з EDT. */
    public static boolean answers(String address, int timeoutMs) {
        try {
            return ask(address, timeoutMs).has("version");
        } catch (Exception e) {
            return false;
        }
    }

    static boolean relayLost(JsonNode status) {
        return status.path("players").path("max").asInt(-1) == 0 && status.path("description").toString().contains("Unknown server");
    }

    private static Status ping(String address) throws IOException {
        JsonNode players = ask(address, 4000).path("players");
        if (!players.has("online")) return null;
        return new Status(players.path("online").asInt(), players.path("max").asInt());
    }

    /** Відповідь сервера на запит стану (Server List Ping), як вона є. */
    private static JsonNode ask(String address, int timeoutMs) throws IOException {
        String[] hp = split(address);
        String host = hp[0];
        int port = Integer.parseInt(hp[1]);
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            socket.setSoTimeout(timeoutMs);
            OutputStream out = socket.getOutputStream();
            DataInputStream in = new DataInputStream(socket.getInputStream());

            ByteArrayOutputStream hs = new ByteArrayOutputStream();
            writeVarInt(hs, 0);            // пакет handshake
            writeVarInt(hs, 767);          // протокол (для статусу сервер приймає будь-який)
            byte[] hb = host.getBytes(StandardCharsets.UTF_8);
            writeVarInt(hs, hb.length);
            hs.write(hb);
            hs.write((port >> 8) & 0xFF);
            hs.write(port & 0xFF);
            writeVarInt(hs, 1);            // наступний стан: status
            ByteArrayOutputStream packet = new ByteArrayOutputStream();
            writeVarInt(packet, hs.size());
            hs.writeTo(packet);
            writeVarInt(packet, 1);        // довжина запиту статусу
            writeVarInt(packet, 0);        // пакет status request
            out.write(packet.toByteArray());
            out.flush();

            readVarInt(in);                // довжина пакета
            int id = readVarInt(in);
            if (id != 0) throw new IOException("Unexpected packet " + id);
            int len = readVarInt(in);
            if (len <= 0 || len > 1 << 20) throw new IOException("Bad status length " + len);
            byte[] json = new byte[len];
            in.readFully(json);
            return Json.noHtml(Json.newMapper().readTree(json));
        }
    }

    private static void writeVarInt(OutputStream out, int value) throws IOException {
        while ((value & ~0x7F) != 0) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            int b = in.readUnsignedByte();
            value |= (b & 0x7F) << (7 * i);
            if ((b & 0x80) == 0) return value;
        }
        throw new IOException("VarInt too long");
    }
}
