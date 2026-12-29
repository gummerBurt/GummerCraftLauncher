/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 23.12.2026 (гаммер: «Усі 15 значків топ + "Гравець ГК"»): значки за досягнення. Рахує і видає їх сервер
 * ({@code launcherAwards.php}), а чотири з них він знає лише від цього ПК ({@link #scan}): переможені дракон і візери
 * ({@link Kills}), зіграні години збірок ({@link PlayStats}). Їдуть лише чотири числа, без назв світів і збірок.
 */
public final class Awards {

    private static final Logger log = Logger.getLogger(Awards.class.getName());
    private static final String SENT = "awards.sent";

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
        background(3_000L); // спершу час і недавні збірки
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
        int[] wait = Kills.waiting(me.nick), n = scan(l, me.nick, wait);
        if (n[0] + n[1] + n[2] + n[3] == 0) return;
        String sig = me.nick.toLowerCase(Locale.ROOT) + "|" + n[0] + "|" + n[1] + "|" + n[2] + "|" + n[3];
        if (wait[0] + wait[1] == 0 && sig.equals(LauncherPrefs.getString(SENT, ""))) return;
        Friends.ask("award_pc", "dragon", String.valueOf(n[0]), "wither", String.valueOf(n[1]), "veteran", String.valueOf(n[2]), "traveler", String.valueOf(n[3]));
        LauncherPrefs.set(SENT, sig);
        if (wait[0] + wait[1] > 0) Kills.accepted(me.nick, wait);
    }

    /** {дракони, візери, найбільше годин в одній збірці, збірок, де зіграно від години}: усе лише цього Акаунта ГК. */
    private static int[] scan(Launcher l, String nick, int[] wait) throws IOException {
        int[] n = new int[4];
        // 29.12.2026 (гаммер: «Значки та досягнення теж мають бути підв'язані до аккаунта»): години цього акаунта, а не ПК
        for (PlayStats.Build b : PlayStats.builds(l)) {
            n[2] = (int) Math.max(n[2], Math.min(99_999, b.sec / 3600));
            if (b.sec >= 3600) n[3]++;
        }
        int[] old = Kills.old(new ArrayList<Instance>(l.getInstances().getInstances()), nick);
        n[0] = old[0];
        n[1] = old[1];
        if (wait[0] + wait[1] == 0) return n;
        // сервер зберігає найбільше число: нові перемоги додаються до того, що він уже знає (і з іншого ПК)
        for (Award a : parse(Friends.ask("award_list").path("awards"))) {
            if (a.id.equals("dragon")) n[0] = Math.max(n[0], a.n);
            if (a.id.equals("wither")) n[1] = Math.max(n[1], a.n);
        }
        n[0] += wait[0];
        n[1] += wait[1];
        return n;
    }

    // ------------------------------------------------------------------ сеанс гри: чиї це перемоги

    /** Гру запущено. Викликати не з потоку вікна: читає світи. */
    public static void gameStarted(Instance i) {
        try {
            Kills.begin(i, Kills.ids(known()));
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Could not count the kills before the game", e);
        }
    }

    /** Гру закрито; {@code nick}: Акаунт ГК, який був у лаунчері на її старті. */
    public static void gameEnded(Instance i, String nick) {
        try {
            Kills.end(i, nick, Kills.ids(known()));
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Could not count the kills of the game", e);
        }
    }

    /** Список збірок прочитано: перший раз після оновлення записати перемоги, які вже є у світах. */
    static void loaded(final Launcher l, final List<Instance> in) {
        Thread t = new Thread(() -> {
            try {
                PlayStats.claim(l, in);
            } catch (RuntimeException e) {
                log.log(Level.INFO, "Could not count the old kills", e);
            }
        }, "community-awards-old");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private static Launcher known() {
        return launcher != null ? launcher : com.gummer.launcher.curseforge.CurseBrowse.shared();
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
