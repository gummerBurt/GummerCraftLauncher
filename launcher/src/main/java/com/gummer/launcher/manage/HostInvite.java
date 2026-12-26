/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.account.FriendTransfer;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.shared.TrustedTls;
import com.gummer.launcher.util.Json;
import com.gummer.launcher.util.LauncherUa;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 26.12.2026 (гаммер: «1-5 збс», пункт 1): запрошення на сервер ГК хоста. Посилання {@code host.gummercraft.fun/j/КОД}
 * веде до збірки сервера: ті самі моди, що на ньому, і його адреса. Акаунт ГК другу не потрібен.
 *
 * <p>Нік друга потрапляє у вайтлист під час запуску гри ({@link #enter}), бо лише тоді відомо, яким акаунтом він грає.</p>
 */
public final class HostInvite {

    private static final Logger log = Logger.getLogger(HostInvite.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    /** Літери коду ті самі, що у gc-host, {@code Join.LETTERS}. */
    private static final Pattern LINK = Pattern.compile("(?:gummercraft://join/|(?<![\\w.-])" + Pattern.quote(ServerMaker.SITE.replaceFirst("^https?://", ""))
            + "/j/)([2-9a-hjkmnp-z]{10})(?![0-9a-z])", Pattern.CASE_INSENSITIVE);
    private static final Map<String, String> PENDING = new ConcurrentHashMap<String, String>();
    /** Сервер не додав нік у вайтлист: текст сервісу. З фонового потоку. */
    public static volatile Consumer<String> refused;

    private HostInvite() {
    }

    /** Код запрошення з тексту або null. */
    public static String code(String text) {
        if (text == null || text.length() > 4000) return null;
        Matcher m = LINK.matcher(text);
        return m.find() ? m.group(1).toLowerCase(Locale.ROOT) : null;
    }

    public static final class Info {
        public final String code, id, name, address, mc, loader, version;
        public final int rev, mods;
        /** Пускає без ліцензії, увімкнено вайтлист, запрошення додає у вайтлист, це мій власний сервер. */
        public final boolean open, white, auto, mine;

        Info(String code, JsonNode n) {
            this.code = code;
            id = n.path("id").asText();
            name = n.path("name").asText().replaceAll("\\p{Cntrl}", " ").trim();
            address = n.path("address").asText();
            mc = n.path("mc").asText();
            loader = n.path("loader").asText().replace("-loader", "");
            version = n.path("version").asText();
            rev = n.path("rev").asInt();
            mods = n.path("mods").asInt();
            open = n.path("open").asBoolean();
            white = n.path("white").asBoolean();
            auto = n.path("auto").asBoolean();
            mine = n.path("mine").asBoolean();
        }

        /** Під цим ключем лаунчер пам'ятає збірку сервера ({@code FriendJoin}): нове посилання веде до тієї самої. */
        public String key() {
            return "host-" + id;
        }
    }

    /** Мережа: не з потоку вікна. */
    public static Info info(String code) throws ServerMaker.Refused {
        Info i = new Info(code, ServerMaker.exchange("GET", "/api/join/" + code, null, "application/json", token()));
        if (!i.id.matches("[0-9a-f]{16}") || !i.address.matches("[A-Za-z0-9.-]{1,253}(:[0-9]{1,5})?") || i.name.isEmpty()) throw new ServerMaker.Refused(502, "", null);
        return i;
    }

    /** Моди збірки сервера: {name, sha, title, pid, client}. Мережа: не з потоку вікна. */
    public static JsonNode parts(String code) throws ServerMaker.Refused {
        return ServerMaker.exchange("GET", "/api/join/" + code + "/mods", null, "application/json", null).path("mods");
    }

    private static String token() {
        ServerAccount.Login l = ServerAccount.saved();
        return l == null ? null : l.token;
    }

    /** Файл збірки сервера. Мережа: не з потоку вікна. */
    public static void download(String code, File to, LongConsumer got) throws IOException, InterruptedException {
        TrustedTls.install();
        HttpURLConnection c = (HttpURLConnection) new URL(ServerMaker.SITE + "/api/join/" + code + "/pack.mrpack").openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(15_000);
        c.setReadTimeout(120_000); // сервіс спершу складає файл
        c.setRequestProperty("User-Agent", LauncherUa.USER_AGENT);
        c.setRequestProperty("X-GC-From", "launcher");
        int status = c.getResponseCode();
        if (status != 200) throw new ServerMaker.Refused(status, ServerMaker.errorOf(c), null);
        long size = c.getContentLengthLong(), n = 0;
        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(to)) {
            byte[] b = new byte[64 * 1024];
            int r;
            while ((r = in.read(b)) > 0) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                n += r;
                if (n > FriendTransfer.MAX_SIZE) throw new IOException("The server pack is too large");
                out.write(b, 0, r);
                got.accept(n);
            }
        }
        if (size >= 0 && n != size) throw new IOException("The server pack is cut off: " + n + " of " + size);
    }

    /** Наступний запуск цієї збірки спершу додасть нік гравця на сервер. */
    public static void enterOnNextLaunch(String instanceName, String code) {
        PENDING.put(instanceName, code);
    }

    /**
     * Перед запуском гри: нік у вайтлист. Чекає не довше 12 с, гра запускається в будь-якому разі, бо нік міг бути у
     * списку вже давно.
     */
    public static void enter(Instance instance, final String nick) {
        final String code = instance == null ? null : PENDING.remove(instance.getName());
        if (code == null || nick == null) return;
        Thread t = new Thread(() -> {
            try {
                JsonNode n = ServerMaker.exchange("POST", "/api/join/" + code, MAPPER.createObjectNode().put("nick", nick).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        "application/json", null);
                log.info("Server invite: " + nick + (n.path("in").asBoolean() ? " is on the list" : " will be on the list once the server starts"));
            } catch (ServerMaker.Refused e) {
                log.log(Level.INFO, "Server invite: the player was not added", e);
                final Consumer<String> r = refused;
                if (r != null && !e.network && e.getMessage() != null && !e.getMessage().isEmpty()) r.accept(e.getMessage());
            }
        }, "GummerCraft server invite");
        t.setDaemon(true);
        t.start();
        try {
            t.join(12_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
