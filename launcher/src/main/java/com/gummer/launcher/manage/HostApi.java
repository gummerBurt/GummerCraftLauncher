/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.shared.TrustedTls;
import com.gummer.launcher.util.Json;
import com.gummer.launcher.util.LauncherUa;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 25.12.2026 (гаммер: «Вставляй в лаунчер сторінку гк хоста»): ті самі запити, що робить сайт host.gummercraft.fun, з
 * входом Акаунта ГК. Усе тут з мережею: не з потоку вікна. Відмови з текстом для гравця: {@link ServerMaker.Refused}.
 */
public final class HostApi {

    private static final Logger log = Logger.getLogger(HostApi.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    /** Сервіс шле «пульс» раз на 15 с: довша тиша означає, що з'єднання мертве. */
    private static final int READ_TIMEOUT_MS = 50_000;

    private HostApi() {
    }

    public static ObjectNode obj() {
        return MAPPER.createObjectNode();
    }

    public static JsonNode get(String path) throws ServerMaker.Refused {
        return ServerMaker.call("GET", path, null);
    }

    public static JsonNode post(String path, JsonNode body) throws ServerMaker.Refused {
        return ServerMaker.call("POST", path, body == null ? obj() : body);
    }

    public static void file(String path, byte[] body) throws ServerMaker.Refused {
        ServerMaker.request("POST", path, body, "application/octet-stream");
    }

    /** Ключ тестера: сервіс запам'ятовує його за акаунтом, тож вводиться він один раз. */
    public static void key(String key) throws ServerMaker.Refused {
        post("/api/key", obj().put("key", key));
        ServerMaker.recheck();
    }

    /**
     * Живі події одного сервера: {@code state}, {@code stats}, {@code job}, {@code console}, {@code changed}... Обрив
     * відновлюється з паузою від 1 с до 30 с, після нього подія {@code back}. {@code gone}: цього сервера в гравця більше немає.
     */
    public static final class Live {
        private final String server;
        private final BiConsumer<String, JsonNode> on;
        private volatile boolean closed;
        private volatile HttpURLConnection now;

        /** {@code on} кличеться з фонового потоку. */
        public Live(String server, BiConsumer<String, JsonNode> on) {
            this.server = server;
            this.on = on;
            Thread t = new Thread(this::loop, "GummerCraft host events");
            t.setDaemon(true);
            t.start();
        }

        public void close() {
            closed = true;
            final HttpURLConnection c = now;
            if (c == null) return;
            // disconnect чекає, доки читання дочекається «пульсу»: не з потоку вікна
            Thread t = new Thread(c::disconnect, "GummerCraft host events close");
            t.setDaemon(true);
            t.start();
        }

        private void loop() {
            long pause = 1000;
            boolean was = false;
            while (!closed) {
                long started = System.currentTimeMillis();
                try {
                    once(was);
                } catch (IOException | RuntimeException e) {
                    if (!closed) log.log(Level.FINE, "Host events ended", e);
                }
                if (closed) return;
                was = true;
                pause = System.currentTimeMillis() - started > 30_000 ? 1000 : Math.min(30_000, pause * 2);
                on.accept("lost", null);
                try {
                    Thread.sleep(pause);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }

        private void once(boolean again) throws IOException {
            ServerAccount.Login l = ServerAccount.saved();
            if (l == null) {
                closed = true;
                return;
            }
            TrustedTls.install();
            HttpURLConnection c = (HttpURLConnection) new URL(ServerMaker.SITE + "/api/servers/" + server + "/events").openConnection();
            now = c;
            try {
                c.setInstanceFollowRedirects(false); // токен лише нашому сервісу
                c.setConnectTimeout(15_000);
                c.setReadTimeout(READ_TIMEOUT_MS);
                c.setUseCaches(false);
                c.setRequestProperty("User-Agent", LauncherUa.USER_AGENT);
                c.setRequestProperty("Accept", "text/event-stream");
                c.setRequestProperty("Authorization", "Bearer " + l.token);
                ServerMaker.introduce(c);
                int code = c.getResponseCode();
                if (code == 404 && !closed) on.accept("gone", null); // сервер видалили або передали іншому
                if (code != 200) throw new IOException("host events HTTP " + code);
                if (again && !closed) on.accept("back", null);
                try (BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String event = null, line;
                    StringBuilder data = new StringBuilder();
                    while (!closed && (line = in.readLine()) != null) {
                        if (line.isEmpty()) {
                            if (event != null) tell(event, data.toString());
                            event = null;
                            data.setLength(0);
                        } else if (line.startsWith("event:")) {
                            event = line.substring(6).trim();
                        } else if (line.startsWith("data:")) {
                            if (data.length() > 0) data.append('\n');
                            data.append(line.substring(5).trim());
                        }
                    }
                }
            } finally {
                now = null;
                c.disconnect();
            }
        }

        private void tell(String event, String data) {
            JsonNode n;
            try {
                n = data.isEmpty() ? obj() : com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(data));
            } catch (IOException e) {
                log.log(Level.FINE, "Host event not parsed: " + event, e);
                return;
            }
            if (!closed) on.accept(event, n);
        }
    }
}
