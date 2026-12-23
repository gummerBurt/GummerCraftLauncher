/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.manage.Worlds;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.SavedSession;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 23.12.2026 (гаммер: «Усі 15 значків топ + "Гравець ГК"»): значки за досягнення. Рахує і видає їх сервер
 * ({@code launcherAwards.php}), а чотири з них він знає лише від цього ПК ({@link #scan}): переможені дракон і візери зі
 * статистики світів, зіграні години збірок. Їдуть лише чотири числа, без назв світів і збірок.
 */
public final class Awards {

    private static final Logger log = Logger.getLogger(Awards.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SENT = "awards.sent";
    /** Більший файл не статистика гравця. */
    private static final long MAX_FILE = 8L * 1024 * 1024;

    private Awards() {
    }

    /** Значок і скільки до нього: {@code n} з {@code of}; {@code at}: коли здобуто (с), 0: ще ні. */
    public static final class Award {
        public final String id;
        public final int n, of;
        public final long at;

        Award(JsonNode j) {
            id = j.path("id").asText("");
            n = j.path("n").asInt(0);
            of = Math.max(1, j.path("of").asInt(1));
            at = j.path("at").asLong(0);
        }
    }

    static List<Award> parse(JsonNode a) {
        List<Award> out = new ArrayList<Award>();
        for (JsonNode j : a) out.add(new Award(j));
        return Collections.unmodifiableList(out);
    }

    /** Усі значки гравця з поступом. */
    public static List<Award> list() throws IOException {
        Launcher l = launcher;
        try {
            if (l != null) send(l); // щойно зігране видно одразу
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Could not send the awards", e);
        }
        return parse(Friends.ask("award_list").path("awards"));
    }

    // ------------------------------------------------------------------ числа з цього ПК

    private static volatile Launcher launcher;

    /** Один раз після старту лаунчера; далі після кожної гри ({@link #played}). */
    public static void start(Launcher l) {
        launcher = l;
        background(100_000L); // запуск лаунчера важливіший
    }

    static void played() {
        background(3_000L); // гра щойно закрилась, хай допише світ
    }

    private static void background(final long wait) {
        final Launcher l = launcher;
        if (l == null) return;
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(wait);
                send(l);
            } catch (InterruptedException e) {
                // лаунчер закривається
            } catch (IOException | RuntimeException e) {
                log.log(Level.FINE, "Could not send the awards", e);
            }
        }, "community-awards");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** Надіслати числа, якщо вони змінились відтоді, як їх прийняв сервер. */
    private static synchronized void send(Launcher l) throws IOException {
        ServerAccount.Login me = ServerAccount.saved();
        if (me == null) return;
        int[] n = scan(l, me.nick);
        if (n[0] + n[1] + n[2] + n[3] == 0) return;
        String sig = me.nick.toLowerCase(Locale.ROOT) + "|" + n[0] + "|" + n[1] + "|" + n[2] + "|" + n[3];
        if (sig.equals(LauncherPrefs.getString(SENT, ""))) return;
        Friends.ask("award_pc", "dragon", String.valueOf(n[0]), "wither", String.valueOf(n[1]), "veteran", String.valueOf(n[2]), "traveler", String.valueOf(n[3]));
        LauncherPrefs.set(SENT, sig);
    }

    /** {дракони, візери, найбільше годин в одній збірці, збірок, де зіграно від години}. */
    static int[] scan(Launcher l, String nick) {
        Set<String> ids = ids(l, nick);
        int[] n = new int[4];
        for (int x = 0; x < l.getInstances().size(); x++) {
            Instance i = l.getInstances().get(x);
            if (i == null) continue;
            long h = Math.max(0, i.getPlaySeconds()) / 3600;
            n[2] = (int) Math.max(n[2], Math.min(99_999, h));
            if (h >= 1) n[3]++;
            if (!i.isInstalled()) continue;
            for (File world : Worlds.list(i)) {
                int[] k = world(world, ids);
                n[0] += k[0];
                n[1] += k[1];
            }
        }
        return n;
    }

    /** UUID, під якими гравець грає в одиночних світах: його акаунти в лаунчері та офлайн-UUID ніків. */
    private static Set<String> ids(Launcher l, String nick) {
        Set<String> out = new HashSet<String>();
        out.add(offline(nick));
        for (int i = 0; i < l.getAccounts().getSize(); i++) {
            SavedSession s = l.getAccounts().getElementAt(i);
            if (s.getUsername() != null) out.add(offline(s.getUsername()));
            if (s.getUuid() != null) out.add(plain(s.getUuid()));
        }
        return out;
    }

    private static String offline(String nick) {
        return plain(UUID.nameUUIDFromBytes(("OfflinePlayer:" + nick).getBytes(StandardCharsets.UTF_8)).toString());
    }

    private static String plain(String uuid) {
        return uuid.replace("-", "").toLowerCase(Locale.ROOT);
    }

    /**
     * Скільки разів гравець переміг дракона і візера в цьому світі. У світі, де грали з друзями, лежать файли всіх, тож
     * беруться лише свої; файл один: грав лише господар.
     */
    static int[] world(File world, Collection<String> ids) {
        int[] n = new int[2];
        File[] fs = new File(world, "stats").listFiles((d, name) -> name.endsWith(".json"));
        if (fs == null) return n;
        for (File f : fs) {
            String who = plain(f.getName().substring(0, f.getName().length() - 5));
            if (fs.length > 1 && !ids.contains(who) || f.length() > MAX_FILE) continue;
            try {
                int[] k = kills(MAPPER.readTree(f));
                n[0] += k[0];
                n[1] += k[1];
            } catch (IOException | RuntimeException e) {
                // недописаний чи чужий файл
            }
        }
        return n;
    }

    /**
     * {@code stats/<uuid>.json}: з 1.13 це {@code stats -> minecraft:killed -> minecraft:ender_dragon}, раніше плоский
     * список {@code stat.killEntity.EnderDragon} і {@code stat.killEntity.WitherBoss} (1.11 і 1.12: {@code ender_dragon}, {@code wither}).
     */
    static int[] kills(JsonNode n) {
        int[] out = new int[2];
        JsonNode killed = n.path("stats").path("minecraft:killed");
        if (killed.isObject()) {
            out[0] = count(killed.path("minecraft:ender_dragon"));
            out[1] = count(killed.path("minecraft:wither"));
            return out;
        }
        for (Iterator<Map.Entry<String, JsonNode>> it = n.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> e = it.next();
            String k = e.getKey().toLowerCase(Locale.ROOT).replace("_", "").replace("minecraft.", "").replace("minecraft:", "");
            if (k.equals("stat.killentity.enderdragon")) out[0] += count(e.getValue());
            else if (k.equals("stat.killentity.witherboss") || k.equals("stat.killentity.wither")) out[1] += count(e.getValue());
        }
        return out;
    }

    private static int count(JsonNode v) {
        return Math.max(0, Math.min(9_999, v.asInt(0)));
    }
}
