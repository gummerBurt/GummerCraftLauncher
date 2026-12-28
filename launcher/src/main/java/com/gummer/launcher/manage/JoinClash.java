/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 28.12.2026 (гравець зі збіркою The Broken Script Enhanced, NeoForge 1.21.1): друг заходить у світ і одразу вилітає з
 * «Недійсні дані гравця». Причина в мода хоста: він шле свої дані кожному, хто зайшов, а в друга цього мода немає або він
 * іншої версії. Тоді NeoForge кидає {@code Payload essential:sps may not be sent to the client!}, і гра викидає друга.
 * Essential до того ж оновлює себе сам, тож у двох однакових збірках він буває різним.
 *
 * <p>Для Essential це обходить агент (дані просто не йдуть), решту модів лаунчер називає і пропонує вимкнути: вікно
 * «Граємо з другом» і сповіщення одразу, «Помічник» після гри.</p>
 */
public final class JoinClash {

    private static final Logger log = Logger.getLogger(JoinClash.class.getName());
    /** Гра хоста не змогла впустити друга; причина в наступних рядках. */
    public static final Pattern PLACE = Pattern.compile("Couldn't place player in world");
    /** Дані мода, які друг не може прийняти: простір імен і є id мода. */
    public static final Pattern PAYLOAD = Pattern.compile("Payload ([a-z0-9_.-]+):\\S+ may not be sent to the client");
    private static final long MAX = 16L << 20;

    /** Останній прочитаний журнал: «Помічник» питає перед кожним запуском, а журнал буває на мегабайти. */
    private static String cacheKey, cacheId;

    private JoinClash() {
    }

    /** Id мода, через який останнього разу не зайшов друг, з {@code logs/latest.log}; null, якщо такого не було. */
    static synchronized String lastId(File gameDir) {
        File f = new File(new File(gameDir, "logs"), "latest.log");
        if (!f.isFile()) return null;
        String key = f.getPath() + "|" + f.length() + "|" + f.lastModified();
        if (key.equals(cacheKey)) return cacheId;
        String id;
        long from = Math.max(0, f.length() - MAX);
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] b = new byte[(int) Math.min(MAX, r.length() - from)];
            r.seek(from);
            r.readFully(b);
            id = idIn(new String(b, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return null; // журнал саме пише гра: не запам'ятовувати
        }
        cacheKey = key;
        cacheId = id;
        return id;
    }

    static String idIn(String text) {
        String id = null;
        Matcher m = PLACE.matcher(text);
        while (m.find()) {
            // виняток іде одразу за рядком про гравця
            Matcher p = PAYLOAD.matcher(text).region(m.end(), Math.min(text.length(), m.end() + 600));
            if (p.find()) id = p.group(1);
        }
        return id;
    }

    /** Увімкнений мод збірки з цим id, або null. */
    public static InstanceMods.Mod mod(Instance instance, String id) {
        if (instance == null || id == null || id.equals("minecraft") || id.equals("neoforge") || id.equals("forge")) return null;
        InstanceMods.Mod loose = null;
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (!m.enabled) continue;
            ModInfo i = ModInfo.of(m.file);
            if (id.equalsIgnoreCase(i.id)) return m;
            if (loose == null && (i.provides.contains(id) || plain(m.name).startsWith(plain(id)))) loose = m;
        }
        return loose;
    }

    private static String plain(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /**
     * Мод, через який останнього разу не зайшов друг, якщо він і досі ввімкнений і відтоді не мінявся. Моди StalDayZ і ті,
     * без яких не працюють інші, не називаються: порада вимкнути їх зламала б збірку.
     */
    public static InstanceMods.Mod find(Instance instance) {
        if (instance == null || instance.getContentDir() == null) return null;
        String id = lastId(instance.getContentDir());
        if (id == null) return null;
        InstanceMods.Mod m = mod(instance, id);
        if (m == null || !canDisable(instance, m)) return null;
        File latest = new File(new File(instance.getContentDir(), "logs"), "latest.log");
        return m.file.lastModified() > latest.lastModified() ? null : m;
    }

    /** Чи можна вимкнути мод і не зламати збірку та світ: він не закритий модпаком, не потрібен іншому модові і не додає блоків. */
    public static boolean canDisable(Instance instance, InstanceMods.Mod mod) {
        if (mod.locked || addsBlocks(mod.file)) return false;
        String id = ModInfo.of(mod.file).id;
        if (id == null) return true;
        String[] l = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        String loader = l == null || l.length == 0 ? null : l[0], game = ModrinthBrowse.gameVersionOf(instance);
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (!m.enabled || m.file.equals(mod.file)) continue;
            if (ModInfo.of(m.file).dependsFor(loader, game).contains(id.toLowerCase(Locale.ROOT))) return false;
        }
        return true;
    }

    /** Мод додає блоки чи предмети: без нього вони зникнуть зі світу. */
    private static boolean addsBlocks(File jar) {
        try (ZipFile z = new ZipFile(jar)) {
            for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) {
                String n = e.nextElement().getName();
                if (n.startsWith("assets/") && !n.startsWith("assets/minecraft/") && n.endsWith(".json")
                        && (n.contains("/blockstates/") || n.contains("/models/item/") || n.contains("/items/"))) return true;
            }
            return false;
        } catch (IOException e) {
            return true; // не прочитати: не радити
        }
    }

    /** Назва мода для гравця: з опису, а без нього з назви файлу до номера версії. */
    public static String nameOf(InstanceMods.Mod m) {
        ModInfo i = ModInfo.of(m.file);
        String n = i.id == null ? null : i.name; // без опису назвою стає ім'я файлу
        return n != null && !n.isEmpty() ? n : m.name.replaceAll("(?i)[-_ ]?v?\\d.*$|\\.jar$", "");
    }

    /** «Помічник»: вимкнути мод, через який не заходить друг. Файл лишається, увімкнути можна у «Модах». */
    public static void fix(Instance instance, List<String> done, List<String> failed) {
        InstanceMods.Mod m = find(instance);
        if (m == null) return;
        String name = nameOf(m);
        try {
            disable(instance, m);
            done.add(SharedLocale.tr("helper.done.joinClash", name));
        } catch (IOException e) {
            failed.add(SharedLocale.tr("helper.fail.disable", name, e.getLocalizedMessage()));
        }
    }

    public static void disable(Instance instance, InstanceMods.Mod m) throws IOException {
        InstanceMods.setEnabled(instance, m, false);
        log.info("Join of " + instance.getName() + ": disabled " + m.file.getName());
    }
}
