/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/**
 * 19.11.2026 (власник: «Відкат моду після оновлення. -- та, це легко, давай»). Коли мод оновлюється з Modrinth
 * ({@link ModUpdates#apply}), стара версія не видаляється, а кладеться в {@code <гра>/.gummer/mod-prev/}. Якщо після
 * цього гра впала і винним названо саме цей мод (помічник при вильоті), з'являється кнопка «Повернути попередню версію».
 * Копія живе 30 днів; для мода лишається лише одна, остання. Тека поза {@code mods/}, тож гра її не бачить.
 */
public final class ModRollback {

    private static final Logger log = Logger.getLogger(ModRollback.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** Скільки тримати копію старої версії. */
    private static final long KEEP_MS = 30L * 24 * 3600 * 1000;
    /** Кнопку пропонуємо, якщо мод оновлено не раніше ніж стільки тому. */
    public static final long OFFER_MS = 14L * 24 * 3600 * 1000;

    /** Що можна повернути. */
    public static final class Entry {
        /** Поточний (новий) файл у mods. */
        public final File current;
        /** Збережена стара версія. */
        public final File prev;
        public final String prevVersion;
        public final long time;
        final String projectId;

        Entry(File current, File prev, String prevVersion, long time, String projectId) {
            this.current = current;
            this.prev = prev;
            this.prevVersion = prevVersion;
            this.time = time;
            this.projectId = projectId;
        }

        /** 13.12.2026: версія, до якої повернеться: з самого jar, інакше номер, записаний при оновленні. */
        public String shownVersion() {
            String v = ModInfo.of(prev).version;
            if (v == null || v.contains("${")) v = prevVersion;
            return v == null || v.isEmpty() ? "?" : v;
        }

        /** 13.12.2026: «Sodium 0.9.2»: назва мода і версія, до якої повернеться. */
        public String title() {
            String n = ModInfo.of(prev).name;
            if (n == null || n.isEmpty()) n = ModInfo.of(current).name;
            if (n == null || n.isEmpty()) n = current.getName();
            return n + " " + shownVersion();
        }
    }

    private ModRollback() {
    }

    /**
     * 14.12.2026 (замір: «Моди» першим разом після оновлення модів тримали вікно ~250 мс): версію збереженого jar рядок
     * списку читав сам, у потоці інтерфейсу. Тут вона читається наперед, у фоні, разом з рештою модів; далі з кешу ModInfo.
     */
    public static void warm(File modsDir) {
        for (File prev : kept(modsDir)) {
            if (known(prev)) continue;
            ModInfo.of(prev);
            WARMED.add(prev.getAbsolutePath());
        }
    }

    /** Чи версії всіх збережених jar уже прочитані, тож рядки списку нічого не читатимуть з диска. */
    public static boolean warmed(File modsDir) {
        for (File prev : kept(modsDir)) if (!known(prev)) return false;
        return true;
    }

    /** Уже читані тут файли: битий jar у кеш ModInfo не потрапляє, і без цього переліку читався б щоразу. */
    private static final java.util.Set<String> WARMED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static boolean known(File prev) {
        return WARMED.contains(prev.getAbsolutePath()) || ModInfo.peek(prev) != null;
    }

    private static List<File> kept(File modsDir) {
        List<File> out = new ArrayList<File>();
        for (JsonNode e : read(modsDir)) {
            File prev = new File(store(modsDir), e.path("prev").asText("-"));
            if (System.currentTimeMillis() - e.path("time").asLong(0) <= KEEP_MS && prev.isFile()) out.add(prev);
        }
        return out;
    }

    private static File store(File modsDir) {
        return new File(new File(modsDir.getParentFile(), ".gummer"), "mod-prev");
    }

    private static File index(File modsDir) {
        return new File(store(modsDir), "index.json");
    }

    private static ArrayNode read(File modsDir) {
        File f = index(modsDir);
        try {
            if (f.isFile()) {
                JsonNode n = MAPPER.readTree(f);
                if (n.isArray()) return (ArrayNode) n;
            }
        } catch (IOException | RuntimeException e) {
            log.info("Mod rollback index unreadable: " + e);
        }
        return MAPPER.createArrayNode();
    }

    private static void write(File modsDir, ArrayNode a) throws IOException {
        File f = index(modsDir);
        f.getParentFile().mkdirs();
        File tmp = new File(f.getPath() + ".tmp");
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(tmp, a);
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static String base(String name) {
        return name.toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED) ? name.substring(0, name.length() - InstanceMods.DISABLED.length()) : name;
    }

    /**
     * Перед заміною: перенести старий файл у сховище замість видалення. Не вийшло: як раніше (виклик потім його видалить).
     *
     * @return true, якщо старий файл уже перенесено
     */
    public static boolean keep(File old, String newName, String prevVersion, String projectId) { // 25.11.2026: public для оновлень з CurseForge
        File modsDir = old.getParentFile();
        try {
            File dir = store(modsDir);
            dir.mkdirs();
            ArrayNode a = read(modsDir);
            prune(modsDir, a, base(newName), base(old.getName()));
            File dest = new File(dir, System.currentTimeMillis() + "-" + base(old.getName()));
            Files.move(old.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
            ObjectNode e = a.addObject();
            e.put("current", base(newName));
            e.put("prev", dest.getName());
            e.put("prevName", base(old.getName()));
            e.put("prevVersion", prevVersion == null ? "" : prevVersion);
            e.put("time", System.currentTimeMillis());
            if (projectId != null) e.put("project", projectId);
            write(modsDir, a);
            ModLock.renamed(modsDir, old.getName(), newName);
            return true;
        } catch (IOException | RuntimeException e) {
            log.info("Mod rollback: could not keep " + old.getName() + ": " + e);
            return false;
        }
    }

    /**
     * 21.12.2026 (тікет #562: у збірці лишились обидві версії AmbientSounds): нова версія {@code fresh} вже в теці, стару
     * прибрати. Стару тримає запущена гра чи антивірус: нова теж прибирається, і оновлення не вдалось; інакше в збірці
     * лишались би обидві.
     */
    public static void replace(File old, File fresh, String prevVersion, String projectId) throws IOException {
        if (keep(old, fresh.getName(), prevVersion, projectId)) return;
        try {
            Files.deleteIfExists(old.toPath());
        } catch (IOException e) {
            Files.deleteIfExists(fresh.toPath());
            log.info("Mod rollback: " + old.getName() + " is in use, " + fresh.getName() + " taken back");
            throw e;
        }
    }

    /** Прибрати старі копії (старші за 30 днів) і попередні копії цього ж мода. */
    private static void prune(File modsDir, ArrayNode a, String newBase, String oldBase) {
        long now = System.currentTimeMillis();
        for (int i = a.size() - 1; i >= 0; i--) {
            JsonNode e = a.get(i);
            String cur = e.path("current").asText("");
            boolean same = cur.equals(oldBase) || cur.equals(newBase);
            if (same || now - e.path("time").asLong(0) > KEEP_MS) {
                new File(store(modsDir), e.path("prev").asText("-")).delete();
                a.remove(i);
            }
        }
    }

    /** Нещодавнє оновлення цього файлу, яке можна відкотити, або null. */
    public static Entry recentFor(File modFile) {
        return recentFor(modFile, OFFER_MS);
    }

    /** 13.12.2026: те саме, але не старше за {@code maxAge} (у списку модів увесь час, поки копія живе). */
    public static Entry recentFor(File modFile, long maxAge) {
        if (modFile == null) return null;
        File modsDir = modFile.getParentFile();
        String name = base(modFile.getName());
        ArrayNode a = read(modsDir);
        for (int i = a.size() - 1; i >= 0; i--) {
            JsonNode e = a.get(i);
            if (!name.equals(e.path("current").asText(""))) continue;
            long t = e.path("time").asLong(0);
            if (System.currentTimeMillis() - t > maxAge) return null;
            File prev = new File(store(modsDir), e.path("prev").asText("-"));
            if (!prev.isFile()) return null;
            return new Entry(modFile, prev, e.path("prevVersion").asText(""), t, e.path("project").asText(null));
        }
        return null;
    }

    /** Повернути стару версію: новий файл видаляється, старий стає на його місце (вимкнений лишається вимкненим). */
    public static File rollback(Entry en) throws IOException {
        File modsDir = en.current.getParentFile();
        ArrayNode a = read(modsDir);
        String prevName = null;
        for (int i = a.size() - 1; i >= 0; i--) {
            JsonNode e = a.get(i);
            if (en.prev.getName().equals(e.path("prev").asText(""))) {
                prevName = e.path("prevName").asText(null);
                a.remove(i);
            }
        }
        if (prevName == null) prevName = en.prev.getName().replaceFirst("^[0-9]+-", "");
        boolean disabled = en.current.getName().toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED);
        File target = new File(modsDir, disabled ? prevName + InstanceMods.DISABLED : prevName);
        Files.move(en.prev.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        if (!target.equals(en.current)) Files.deleteIfExists(en.current.toPath());
        write(modsDir, a);
        ModLock.renamed(modsDir, en.current.getName(), prevName);
        if (en.projectId != null) ModrinthBrowse.record(modsDir, en.projectId, prevName);
        log.info("Mod rolled back: " + en.current.getName() + " -> " + target.getName());
        return target;
    }

    // ------------------------------------------------------------------ 13.12.2026: відкат з перевіркою залежностей

    /** Скільки в списку модів пропонувати повернути попередню версію: увесь час, поки копія живе. */
    public static final long KEEP_OFFER_MS = KEEP_MS;

    /**
     * 13.12.2026 (тікет #403): що саме відкотити. Після вильоту на Sodium 0.9.4 вікно вильоту повернуло Sodium 0.9.2, а
     * Iris 1.12.3 (хоче sodium «>=0.9.3-») лишило, і збірка впала вже на залежностях. Тепер перед відкатом кожна стара
     * версія звіряється з умовами інших увімкнених модів ({@link DepRanges}) і навпаки (умови самої старої версії до
     * поточних модів). Мод, якого стара версія не влаштовує, відкочується разом, якщо його попередня версія теж збережена
     * і підходить; інакше цей відкат не робиться ({@link #blocked}).
     */
    public static final class Plan {
        /** Що відкотити разом (перші це те, що просили). */
        public final List<Entry> entries = new ArrayList<Entry>();
        /** Відкат, який не можна зробити, і чому («Iris 1.12.3 потребує sodium >=0.9.3»). */
        public final Map<Entry, String> blocked = new LinkedHashMap<Entry, String>();

        public boolean isEmpty() {
            return entries.isEmpty();
        }

        /** «Sodium 0.9.2, Iris 1.11.7»: назви і версії, до яких повернеться. */
        public String describe() {
            StringBuilder b = new StringBuilder();
            for (Entry e : entries) {
                if (b.length() > 0) b.append(", ");
                b.append(e.title());
            }
            return b.toString();
        }
    }

    /** План відкату {@code roots}: з модами, які без цього зламаються, або без тих, що не відкотити. */
    public static Plan plan(com.skcraft.launcher.Instance instance, List<Entry> roots) {
        Plan p = new Plan();
        Map<File, Entry> set = new LinkedHashMap<File, Entry>();
        for (Entry e : roots) if (e != null) set.put(e.current, e);
        String loader, game;
        List<InstanceMods.Mod> mods;
        try {
            loader = PreLaunchCheck.loaderOf(instance);
            game = ModrinthBrowse.gameVersionOf(instance);
            mods = InstanceMods.list(instance);
        } catch (RuntimeException e) {
            log.info("Mod rollback plan: " + e);
            p.entries.addAll(set.values());
            return p;
        }
        for (int round = 0; round < 6; round++) {
            boolean changed = false;
            for (Entry e : new ArrayList<Entry>(set.values())) {
                String why = breaks(e, set, mods, loader, game);
                if (why == null) continue;
                // хтось не підходить: якщо в нього теж є збережена попередня версія, яка підходить, відкотити разом
                Entry with = helper(e, set, mods, loader, game);
                if (with != null) {
                    set.put(with.current, with);
                } else {
                    set.remove(e.current);
                    p.blocked.put(e, why);
                    log.info("Mod rollback skipped: " + e.current.getName() + " -> " + e.prevVersion + ": " + why);
                }
                changed = true;
            }
            if (!changed) break;
        }
        p.entries.addAll(set.values());
        return p;
    }

    /**
     * Чому відкат {@code e} (разом з рештою {@code set}) щось зламає, або null. Дивиться обидва боки: умови інших модів
     * до старої версії і умови старої версії до інших модів (з тими, що теж відкочуються, у їхніх старих версіях).
     */
    private static String breaks(Entry e, Map<File, Entry> set, List<InstanceMods.Mod> mods, String loader, String game) {
        ModInfo old = ModInfo.of(e.prev).forLoader(loader, game);
        java.util.Set<String> ids = ids(old);
        String oldVer = old.version;
        for (InstanceMods.Mod m : mods) {
            if (!m.enabled || m.file.equals(e.current)) continue;
            Entry other = set.get(m.file);
            File f = other != null ? other.prev : m.file;
            ModInfo mi = ModInfo.of(f);
            // умови мода m (чи його старої версії, якщо він теж відкочується) до старої версії e
            if (oldVer != null) {
                for (DepRanges.Cond c : DepRanges.of(mi, f, loader, game)) {
                    if (c.id != null && ids.contains(c.id.toLowerCase(Locale.ROOT)) && Boolean.FALSE.equals(c.accepts(oldVer))) {
                        String v = mi.forLoader(loader, game).version;
                        return c.by + (v != null ? " " + v : "") + " → " + c.id + " " + c.text();
                    }
                }
            }
            // умови старої версії e до мода m
            ModInfo now = mi.forLoader(loader, game);
            if (now.version == null) continue;
            java.util.Set<String> mIds = ids(now);
            for (DepRanges.Cond c : DepRanges.of(ModInfo.of(e.prev), e.prev, loader, game)) {
                if (c.id != null && mIds.contains(c.id.toLowerCase(Locale.ROOT)) && Boolean.FALSE.equals(c.accepts(now.version))) {
                    return c.by + (oldVer != null ? " " + oldVer : "") + " → " + c.id + " " + c.text();
                }
            }
        }
        return null;
    }

    /** Мод, через який відкат {@code e} не проходить, якщо в нього самого є збережена попередня версія (ще не в плані). */
    private static Entry helper(Entry e, Map<File, Entry> set, List<InstanceMods.Mod> mods, String loader, String game) {
        ModInfo old = ModInfo.of(e.prev).forLoader(loader, game);
        java.util.Set<String> ids = ids(old);
        for (InstanceMods.Mod m : mods) {
            if (!m.enabled || set.containsKey(m.file)) continue;
            boolean involved = false;
            if (old.version != null) for (DepRanges.Cond c : DepRanges.of(ModInfo.of(m.file), m.file, loader, game)) {
                if (c.id != null && ids.contains(c.id.toLowerCase(Locale.ROOT)) && Boolean.FALSE.equals(c.accepts(old.version))) involved = true;
            }
            ModInfo now = ModInfo.of(m.file).forLoader(loader, game);
            java.util.Set<String> mIds = ids(now);
            for (DepRanges.Cond c : DepRanges.of(ModInfo.of(e.prev), e.prev, loader, game)) {
                if (c.id != null && mIds.contains(c.id.toLowerCase(Locale.ROOT)) && now.version != null && Boolean.FALSE.equals(c.accepts(now.version))) involved = true;
            }
            if (!involved) continue;
            Entry r = recentFor(m.file, KEEP_MS);
            if (r != null) return r;
        }
        return null;
    }

    private static java.util.Set<String> ids(ModInfo mi) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        if (mi.id != null) out.add(mi.id.toLowerCase(Locale.ROOT));
        for (String p : mi.provides) out.add(p.toLowerCase(Locale.ROOT));
        return out;
    }

    /** Відкотити все з плану. Повертає «Sodium 0.9.4 → 0.9.2» по кожному; що не вдалось, у журналі. */
    public static List<String> rollback(Plan plan) throws IOException {
        return rollback(plan, false);
    }

    /**
     * 24.12.2026: {@code lock}: гравець повернув саме ці моди, тож далі їх не оновлювати ({@link ModLock}), інакше наступне
     * «Оновити все» затерло б повернуте. Набір після «Оновити все» повертається без замків: винний мод там невідомий, і
     * замок на всіх лишив би збірку без оновлень.
     */
    public static List<String> rollback(Plan plan, boolean lock) throws IOException {
        List<String> done = new ArrayList<String>();
        IOException first = null;
        for (Entry e : plan.entries) {
            String now = ModInfo.of(e.current).version;
            String title = e.title();
            try {
                File back = rollback(e);
                if (lock) ModLock.set(back, true);
                done.add(title.replaceFirst(" [^ ]+$", "") + " " + (now != null ? now : "?") + " → " + e.shownVersion());
            } catch (IOException ex) {
                log.info("Mod rollback failed: " + e.current.getName() + ": " + ex);
                if (first == null) first = ex;
            }
        }
        if (first != null && done.isEmpty()) throw first;
        return done;
    }

    // ------------------------------------------------------------------ 13.12.2026: відкат пакетом після «Оновити все»

    private static File batchFile(File modsDir) {
        return new File(store(modsDir), "batch.json");
    }

    /**
     * Після «Оновити все»: запам'ятати, які оновлення зроблено разом (від {@code since}). Попередній набір забувається.
     * Пропонується, поки гра після нього жодного разу не закрилась без вильоту ({@link #batchOk}).
     */
    public static void markBatch(File modsDir, long since) {
        try {
            ArrayNode a = read(modsDir);
            ArrayNode files = MAPPER.createArrayNode();
            for (JsonNode e : a) if (e.path("time").asLong(0) >= since) files.add(e.path("current").asText(""));
            if (files.size() == 0) return;
            ObjectNode n = MAPPER.createObjectNode();
            n.put("time", since);
            n.set("files", files);
            File f = batchFile(modsDir);
            f.getParentFile().mkdirs();
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(f, n);
            log.info("Mod update batch remembered: " + files.size() + " mod(s)");
        } catch (IOException | RuntimeException e) {
            log.info("Mod update batch not remembered: " + e);
        }
    }

    /** Гра закрилась без вильоту: оновлення пакетом спрацювали, більше їх не пропонувати повертати. */
    public static void batchOk(com.skcraft.launcher.Instance instance) {
        try {
            File f = batchFile(InstanceMods.modsDir(instance));
            if (!f.isFile()) return;
            ObjectNode n = (ObjectNode) MAPPER.readTree(f);
            if (n.path("ok").asBoolean(false)) return;
            n.put("ok", true);
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(f, n);
        } catch (IOException | RuntimeException ignored) {
            // без позначки: набір пропонуватиметься до кінця строку
        }
    }

    /** Останній набір оновлень, який ще можна повернути. */
    public static final class Batch {
        public final long time;
        /** Що повертати: лише ті моди, які після оновлення не мінялись (файл той самий і копія є). */
        public final List<Entry> entries;
        /** Гра після набору вже закривалась без вильоту. */
        public final boolean ok;

        Batch(long time, List<Entry> entries, boolean ok) {
            this.time = time;
            this.entries = entries;
            this.ok = ok;
        }
    }

    /** Набір оновлень у теці модів збірки (не старший за {@link #OFFER_MS}), або null. */
    public static Batch batch(com.skcraft.launcher.Instance instance) {
        try {
            File modsDir = InstanceMods.modsDir(instance);
            File f = batchFile(modsDir);
            if (!f.isFile()) return null;
            JsonNode n = MAPPER.readTree(f);
            long time = n.path("time").asLong(0);
            if (System.currentTimeMillis() - time > OFFER_MS) return null;
            List<Entry> out = new ArrayList<Entry>();
            for (JsonNode x : n.path("files")) {
                String name = x.asText("");
                if (name.isEmpty()) continue;
                File cur = new File(modsDir, name);
                if (!cur.isFile()) cur = new File(modsDir, name + InstanceMods.DISABLED);
                // гравець після оновлення сам змінив чи прибрав мод: не чіпаємо
                Entry e = cur.isFile() ? recentFor(cur, KEEP_MS) : null;
                if (e != null && e.time >= time) out.add(e);
            }
            return out.isEmpty() ? null : new Batch(time, out, n.path("ok").asBoolean(false));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Набір повернуто: більше не пропонувати. */
    public static void batchDone(com.skcraft.launcher.Instance instance) {
        try {
            File f = batchFile(InstanceMods.modsDir(instance));
            if (f.isFile()) Files.move(f.toPath(), new File(f.getPath() + ".done").toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException ignored) {
            // запропонується ще раз, але моди вже повернуто: кнопка нічого не знайде
        }
    }
}
