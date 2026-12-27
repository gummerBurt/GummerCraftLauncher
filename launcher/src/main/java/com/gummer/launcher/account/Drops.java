/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.schem.Schem;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongConsumer;

/**
 * 27.12.2026 (гаммер: «все це варто дозволяти слати і в чат, особливо скіни (окрім світів)»): скін, схематика чи світ у
 * повідомленні ({@code launcherDrops.php}). У тексті позначка {@code [gcfile:<вид>_<id>]}. Скін не зникає, схематика і світ
 * зберігаються 7 днів; світ може забрати лише друг, якому його надіслано.
 */
public final class Drops {
    public static final String SKIN = "skin", SCHEM = "schem", WORLD = "world";
    /** Те саме, що LD_WORLD_MAX і LH_SCHEM_MAX на сервері. */
    public static final long WORLD_MAX = 300L * 1024 * 1024, SCHEM_MAX = 10L * 1024 * 1024;

    private Drops() {
    }

    /** Уже відомий файл, без запиту; null: ще не питали. */
    public static Drop known(String id) {
        return KNOWN.get(id);
    }

    /** Вид у позначці, щоб сповіщення і список розмов сказали, що надіслано, без запиту на сервер. */
    public static String tag(String kind, String id) {
        return "[gcfile:" + kind + "_" + id + "]";
    }

    /** Вид з позначки ({@code skin_<id>}); порожньо: такого цей лаунчер не знає. */
    public static String kindOf(String ref) {
        for (String k : new String[]{SKIN, SCHEM, WORLD}) if (ref.startsWith(k + "_")) return k;
        return "";
    }

    public static String idOf(String ref) {
        return ref.substring(ref.indexOf('_') + 1);
    }

    public static final class Drop {
        public final String id, kind, title, mc, loader, from, sha;
        public final long size, expires;
        public final boolean ready, slim;
        private final JsonNode raw;

        Drop(JsonNode n) {
            raw = n;
            id = n.path("id").asText("");
            kind = n.path("kind").asText("");
            title = n.path("title").asText("");
            mc = n.path("mc").asText("");
            loader = n.path("loader").asText("");
            from = n.path("from").asText("");
            sha = n.path("sha").asText("");
            size = n.path("size").asLong(0);
            expires = n.path("expires").asLong(0);
            ready = n.path("ready").asBoolean(false);
            slim = "1".equals(n.path("meta").path("slim").asText(""));
        }

        public boolean mine() {
            ServerAccount.Login l = ServerAccount.saved();
            return l != null && l.nick.equalsIgnoreCase(from);
        }

        /** Схематика так, як її знає «Додати в збірку» на сторінці публікації. */
        public Hub.Item item() {
            ObjectNode n = ((ObjectNode) raw).deepCopy();
            n.putObject("by").put("nick", from);
            return new Hub.Item(n);
        }
    }

    private static final Set<String> GONE = ConcurrentHashMap.newKeySet();
    private static final Map<String, Drop> KNOWN = new ConcurrentHashMap<String, Drop>();

    /** Без входу. Готове кешується; чого вже немає, вдруге не питаємо. */
    public static Drop info(String id) throws IOException {
        Drop d = KNOWN.get(id);
        if (d != null) return d;
        if (GONE.contains(id) || !id.matches("[0-9a-f]{24}")) throw FriendTransfer.error("drop_gone");
        try {
            d = new Drop(Community.api().socialPublic("drop_info", 15000, "id", id));
        } catch (ServerAccount.AccountException e) {
            if ("drop_gone".equals(e.code)) GONE.add(id);
            throw e;
        }
        if (d.ready) KNOWN.put(id, d);
        return d;
    }

    /** PNG надісланого скіна. */
    public static byte[] skin(String id) throws IOException {
        return FriendTransfer.bytes("drop_skin", Hub.SKIN_MAX * 2, "id", id);
    }

    /** Скін на сервер; той самий скін того самого гравця дістає той самий номер. */
    public static String sendSkin(byte[] png, boolean slim) throws IOException {
        String id = FriendTransfer.post("drop_wear", "", slim ? 1 : 0, png).path("id").asText("");
        if (id.isEmpty()) throw FriendTransfer.error("server_error");
        return id;
    }

    public static String sendSchem(File gz, String title, String mc, Schem s) throws IOException, InterruptedException {
        ObjectNode m = new ObjectMapper().createObjectNode();
        m.put("w", String.valueOf(s.w));
        m.put("h", String.valueOf(s.h));
        m.put("l", String.valueOf(s.l));
        if (s.blocks > 0) m.put("blocks", String.valueOf(s.blocks));
        if (!s.mods.isEmpty()) m.put("ns", String.join(",", s.mods));
        return send(SCHEM, null, title, mc, "", m.toString(), gz, SCHEM_MAX, "schem_big", n -> {
        });
    }

    /** Світ другу {@code nick}. */
    public static String sendWorld(File zip, String nick, String title, String mc, String loader, LongConsumer progress) throws IOException, InterruptedException {
        return send(WORLD, nick, title, mc, loader, "{}", zip, WORLD_MAX, "world_big", progress);
    }

    private static String send(String kind, String nick, String title, String mc, String loader, String meta, File f, long max, String tooBig,
                               LongConsumer progress) throws IOException, InterruptedException {
        if (f.length() > max) throw FriendTransfer.error(tooBig); // до запису на сервері: він прибирає найстаріший, коли їх забагато
        String id = Friends.ask("drop_new", "kind", kind, "title", title, "mc", mc == null ? "" : mc, "loader", loader == null ? "" : loader,
                "meta", meta, "nick", nick == null ? "" : nick).path("id").asText("");
        if (id.isEmpty()) throw FriendTransfer.error("server_error");
        FriendTransfer.upload("drop_upload", id, f, max, tooBig, progress);
        return id;
    }

    public static void download(Drop d, File target, LongConsumer progress) throws IOException, InterruptedException {
        FriendTransfer.download("drop_get", d.id, d.size, d.sha, target, progress);
    }

    /** Прибрати своє, модератору будь-чий скін чи схематику. */
    public static void off(String id) throws IOException {
        Friends.ask("drop_off", "id", id);
        KNOWN.remove(id);
        GONE.add(id);
    }
}
