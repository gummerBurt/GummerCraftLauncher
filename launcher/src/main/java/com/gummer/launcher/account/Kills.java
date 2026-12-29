/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.manage.Worlds;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.util.OfflineUuid;
import com.gummer.launcher.util.PlayTime;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.SavedSession;
import com.skcraft.launcher.persistence.Persistence;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 29.12.2026 (гаммер: «На якому аккаунті вбив дракона - на той аккаунт і значок. Локальні аккаунти ігноруються взагалі»):
 * дракони і візери кожного Акаунта ГК. Гра веде лише загальний лік у світі, тож на старті гри запам'ятовується, скільки
 * там уже є ({@link #begin}), а все, що додалось до її кінця ({@link #end}), отримує акаунт, який був у лаунчері на старті
 * цієї гри. Нік у самій грі значення не має.
 *
 * <p>Перемоги до оновлення належать господарю збірки разом з її старими годинами ({@link PlayTime#of}).</p>
 */
final class Kills {

    private static final Logger log = Logger.getLogger(Kills.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** Збірки, які були до оновлення, вже переглянуто: перемоги в принесених потім світах нікому не належать. */
    private static final String COUNTED = "awards.killsCounted";
    /** Перемоги, яких сервер ще не прийняв: ключ і нік, значення «дракони візери». */
    private static final String WAIT = "awards.kills.";
    /** Більший файл не статистика гравця. */
    private static final long MAX_FILE = 8L * 1024 * 1024;

    private Kills() {
    }

    // ------------------------------------------------------------------ сеанс гри

    /** Гру запущено: що у світах уже є, цій грі не належить. */
    static void begin(Instance i, Collection<String> ids) {
        synchronized (Kills.class) {
            open(i, ids);
            Map<String, String> now = read(i);
            if (now.equals(seen(i))) return;
            remember(i, now);
        }
    }

    /** Гру закрито: нові перемоги отримує {@code nick}, а награне без входу господар збірки (як і час). */
    static void end(Instance i, String nick, Collection<String> ids) {
        synchronized (Kills.class) {
            if (i.getKillSeen() == null) { // сеанс почав старіший лаунчер: що в ньому нового, вже не дізнатись
                open(i, ids);
                return;
            }
            Map<String, String> was = seen(i), now = read(i);
            int[] n = new int[2];
            for (Map.Entry<String, String> e : now.entrySet()) {
                if (!mine(e.getKey(), i, ids)) continue;
                int[] a = pair(e.getValue()), b = pair(was.get(e.getKey()));
                n[0] += Math.max(0, a[0] - b[0]);
                n[1] += Math.max(0, a[1] - b[1]);
            }
            if (!now.equals(was)) remember(i, now);
            String who = nick != null && !nick.isEmpty() ? nick : i.getPlayOwner();
            if (n[0] + n[1] == 0 || PlayTime.SOMEONE.equals(who)) return;
            if (who == null) { // збірка ще нічия: перемоги отримає її господар, як і години
                i.setKillOld(text(add(pair(i.getKillOld()), n)));
                remember(i, now);
                return;
            }
            put(who, add(waiting(who), n));
        }
    }

    // ------------------------------------------------------------------ сервер

    /** Ще не надіслані перемоги акаунта. */
    static int[] waiting(String nick) {
        return pair(LauncherPrefs.getString(key(nick), ""));
    }

    /** Сервер прийняв {@code n}. Поки він відповідав, могла закритись ще одна гра, тож віднімаємо, а не стираємо. */
    static void accepted(String nick, int[] n) {
        synchronized (Kills.class) {
            int[] left = waiting(nick);
            put(nick, new int[]{Math.max(0, left[0] - n[0]), Math.max(0, left[1] - n[1])});
        }
    }

    /** Перемоги до оновлення на збірках цього акаунта. */
    static int[] old(Iterable<Instance> in, String nick) {
        int[] n = new int[2];
        for (Instance i : in) if (i.getKillOld() != null && nick.equalsIgnoreCase(i.getPlayOwner())) n = add(n, pair(i.getKillOld()));
        return n;
    }

    /** Один раз після оновлення: перемоги, які вже є у світах, записати за збірками. */
    static void count(Iterable<Instance> in, Collection<String> ids) {
        synchronized (Kills.class) {
            if (counted()) return;
            for (Instance i : in) open(i, ids);
            LauncherPrefs.set(COUNTED, true);
        }
    }

    private static boolean counted() {
        return LauncherPrefs.getBoolean(COUNTED, false);
    }

    /** Почати лік збірки. Чужі файли світу (друзі, що заходили) в старі перемоги не йдуть. */
    private static void open(Instance i, Collection<String> ids) {
        if (i.getKillSeen() != null) return;
        Map<String, String> now = read(i);
        if (!counted()) {
            int[] n = new int[2];
            for (Map.Entry<String, String> e : now.entrySet()) if (mine(e.getKey(), i, ids)) n = add(n, pair(e.getValue()));
            if (n[0] + n[1] > 0) i.setKillOld(text(n));
        }
        remember(i, now);
    }

    private static void remember(Instance i, Map<String, String> now) {
        i.setKillSeen(now);
        File dir = i.peekDir();
        if (dir != null && dir.isDirectory()) Persistence.commitAndForget(i); // видалену теку запис створив би знову
    }

    // ------------------------------------------------------------------ світи

    /** «світ|uuid» -> «дракони візери», лише де щось є. */
    private static Map<String, String> read(Instance i) {
        Map<String, String> out = new TreeMap<String, String>();
        for (File world : Worlds.list(i)) {
            for (File f : files(world)) {
                if (f.length() > MAX_FILE) continue;
                try {
                    int[] k = Awards.kills(MAPPER.readTree(f));
                    if (k[0] + k[1] > 0) out.put(world.getName() + "|" + plain(f.getName().substring(0, f.getName().length() - 5)), text(k));
                } catch (IOException | RuntimeException e) {
                    log.log(Level.FINE, "Could not read " + f, e); // недописаний файл
                    String k = world.getName() + "|" + plain(f.getName().substring(0, f.getName().length() - 5));
                    if (seen(i).containsKey(k)) out.put(k, seen(i).get(k)); // інакше старі перемоги потім стали б новими
                }
            }
        }
        return out;
    }

    private static File[] files(File world) {
        File[] fs = new File(world, "stats").listFiles((d, name) -> name.endsWith(".json"));
        return fs == null ? new File[0] : fs;
    }

    /** У світі, де грали з друзями, лежать файли всіх. Файл один: грали лише на цьому ПК. */
    private static boolean mine(String key, Instance i, Collection<String> ids) {
        int at = key.lastIndexOf('|');
        return ids.contains(key.substring(at + 1)) || files(new File(Worlds.savesOf(i), key.substring(0, at))).length == 1;
    }

    /** Усі, ким грають з цього лаунчера: локальні ніки, ліцензії та Акаунти ГК. Хто з них хто, неважливо. */
    static Set<String> ids(Launcher l) {
        Set<String> out = new HashSet<String>();
        for (KnownAccounts.Entry e : KnownAccounts.list()) nick(out, e.nick);
        nick(out, ServerAccount.savedNick());
        for (int i = 0; l != null && i < l.getAccounts().getSize(); i++) {
            SavedSession s = l.getAccounts().getElementAt(i);
            nick(out, s.getUsername());
            if (s.getUuid() != null) out.add(plain(s.getUuid()));
        }
        return out;
    }

    private static void nick(Set<String> out, String nick) {
        if (nick == null || nick.isEmpty()) return;
        out.add(plain(OfflineUuid.standard(nick)));
        out.add(plain(OfflineUuid.legacy(nick)));
    }

    private static String plain(Object uuid) {
        return String.valueOf(uuid).replace("-", "").toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ числа

    private static Map<String, String> seen(Instance i) {
        return i.getKillSeen() == null ? new TreeMap<String, String>() : i.getKillSeen();
    }

    private static String key(String nick) {
        return WAIT + nick.toLowerCase(Locale.ROOT);
    }

    private static void put(String nick, int[] n) {
        LauncherPrefs.set(key(nick), n[0] + n[1] == 0 ? "" : text(n));
    }

    private static int[] add(int[] a, int[] b) {
        return new int[]{a[0] + b[0], a[1] + b[1]};
    }

    private static String text(int[] n) {
        return n[0] + " " + n[1];
    }

    static int[] pair(String s) {
        if (s == null || !s.matches("[0-9]{1,8} [0-9]{1,8}")) return new int[2];
        int at = s.indexOf(' ');
        return new int[]{Integer.parseInt(s.substring(0, at)), Integer.parseInt(s.substring(at + 1))};
    }
}
