/*
 * GummerCraft Launcher
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Logger;

/**
 * 13.12.2026 (гаммер: «Коли гравець даунгрейдне версію лоадера ... моди вимкнуться? А якщо він повернеться на лоадер
 * котрий задумав автор - увімкнуться назад?»). Пам'ять зміни модлоадера: які моди лаунчер вимкнув (старішої версії
 * не знайшлось) і які замінив старішими ({@link LoaderChoice#apply}, нова версія лежить у {@link ModRollback}), і якої
 * версії модлоадера кожен вимагав. Коли збірка знову на версії, якої досить (вибрана гравцем, «Версія автора» чи
 * Помічник), вимкнені вмикаються, а замінені повертаються на свою версію зі збереженої копії, без скачування.
 *
 * <p>Те, що гравець змінив сам після зміни модлоадера (увімкнув, видалив чи оновив мод), забувається і не чіпається.
 * Записи старші за 30 днів (стільки живе копія в {@link ModRollback}) теж забуваються.</p>
 */
public final class LoaderMemory {

    private static final Logger log = Logger.getLogger(LoaderMemory.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long KEEP_MS = 30L * 24 * 3600 * 1000;
    static final String OFF = "off", OLDER = "older";

    private LoaderMemory() {
    }

    /** Що повернеться. */
    public static final class Back {
        public final String kind;
        /** «Create 6.0.8» (заміна: версія, до якої повернеться) чи «JEI» (вимкнений). */
        public final String title;
        final String name;
        final String prev;

        Back(String kind, String title, String name, String prev) {
            this.kind = kind;
            this.title = title;
            this.name = name;
            this.prev = prev;
        }
    }

    static File file(Instance instance) {
        return new File(new File(instance.getDir(), ".gummer"), "loader-changes.json");
    }

    private static synchronized ArrayNode read(Instance instance) {
        File f = file(instance);
        try {
            if (f.isFile()) {
                JsonNode n = MAPPER.readTree(f);
                if (n.isArray()) return (ArrayNode) n;
            }
        } catch (IOException | RuntimeException e) {
            log.info("Loader changes unreadable: " + e);
        }
        return MAPPER.createArrayNode();
    }

    private static synchronized void write(Instance instance, ArrayNode a) {
        File f = file(instance);
        try {
            if (a.size() == 0) {
                if (f.isFile()) Files.delete(f.toPath());
                return;
            }
            f.getParentFile().mkdirs();
            File tmp = new File(f.getPath() + ".tmp");
            MAPPER.writerWithDefaultPrettyPrinter().writeValue(tmp, a);
            Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.info("Loader changes not saved: " + e);
        }
    }

    private static String base(String name) {
        return name.toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED) ? name.substring(0, name.length() - InstanceMods.DISABLED.length()) : name;
    }

    private static void add(Instance instance, String kind, String name, String title, LoaderVersion lv, String need, String prev,
                            String forgetOff) {
        ArrayNode a = read(instance);
        for (int i = a.size() - 1; i >= 0; i--) {
            if (forgetOff != null && OFF.equals(a.get(i).path("kind").asText("")) && forgetOff.equals(a.get(i).path("name").asText(""))) a.remove(i);
        }
        // той самий файл міг бути записаний раніше (вимкнений, а тепер замінений версією з сайту): лишається новий запис
        for (int i = a.size() - 1; i >= 0; i--) {
            if (name.equals(a.get(i).path("name").asText("")) && kind.equals(a.get(i).path("kind").asText(""))) a.remove(i);
        }
        ObjectNode e = a.addObject();
        e.put("kind", kind);
        e.put("name", name);
        e.put("title", title == null ? name : title);
        e.put("loader", lv.loader);
        e.put("need", need == null ? "" : need);
        e.put("time", System.currentTimeMillis());
        if (prev != null) e.put("prev", prev);
        write(instance, a);
    }

    /** Мод вимкнено, бо для нової версії модлоадера старішої версії не знайшлось. */
    public static void off(Instance instance, LoaderChoice.Clash k, LoaderVersion lv) {
        add(instance, OFF, base(k.mod.file.getName()), k.title, lv, k.need, null, null);
    }

    /**
     * Мод замінено старішою версією {@code dest}; нова (з якою мод вимагав {@code k.need}) лежить у {@link ModRollback}.
     * {@code fromVersion}: версія, до якої повернеться.
     */
    public static void older(Instance instance, LoaderChoice.Clash k, File dest, String fromVersion, LoaderVersion lv) {
        ModRollback.Entry en = ModRollback.recentFor(dest, KEEP_MS);
        if (en == null) {
            log.info("Loader changes: no kept copy for " + dest.getName() + ", not remembered");
            return;
        }
        // мод міг бути вимкнений цією ж пам'яттю (старий файл): тепер він замінений, «увімкнути» вже нічого
        // «Create 6.0.8», а назва файлу з CurseForge в дужках: «WarBorn Renewed (WRB-Armor-Forge-1.20.1-0.6.1)»
        String title = fromVersion == null || fromVersion.isEmpty() ? k.title
                : Character.isDigit(fromVersion.charAt(0)) ? k.title + " " + fromVersion : k.title + " (" + fromVersion + ")";
        add(instance, OLDER, base(dest.getName()), title, lv, k.need,
                en.prev.getName(), base(k.mod.file.getName()));
    }

    /**
     * Що повернеться на версії {@code target} (з потрібною версією, {@link LoaderVersion#withVersion}). Записи, яких
     * уже немає чим повернути (гравець увімкнув, видалив чи оновив мод, копія застаріла), забуваються.
     */
    public static List<Back> pending(Instance instance, LoaderVersion target) {
        List<Back> out = new ArrayList<Back>();
        if (target == null || !file(instance).isFile()) return out;
        ArrayNode a = read(instance);
        File mods = InstanceMods.modsDir(instance);
        boolean dirty = false;
        for (int i = a.size() - 1; i >= 0; i--) {
            JsonNode e = a.get(i);
            String kind = e.path("kind").asText(""), name = e.path("name").asText("");
            boolean stale = System.currentTimeMillis() - e.path("time").asLong(0) > KEEP_MS || name.isEmpty();
            if (!stale && OFF.equals(kind)) stale = !new File(mods, name + InstanceMods.DISABLED).isFile();
            if (!stale && OLDER.equals(kind)) {
                File cur = new File(mods, name).isFile() ? new File(mods, name) : new File(mods, name + InstanceMods.DISABLED);
                ModRollback.Entry en = cur.isFile() ? ModRollback.recentFor(cur, KEEP_MS) : null;
                stale = en == null || !en.prev.getName().equals(e.path("prev").asText(""));
            }
            if (stale) {
                a.remove(i);
                dirty = true;
                continue;
            }
            if (!target.loader.equals(e.path("loader").asText(target.loader))) continue;
            String need = e.path("need").asText("");
            if (!target.satisfies(need.isEmpty() ? null : need)) continue;
            out.add(0, new Back(kind, e.path("title").asText(name), name, e.path("prev").asText(null)));
        }
        if (dirty) write(instance, a);
        return out;
    }

    /** Повернути: спершу вимкнені, потім замінені. Повертає назви повернутих; що не вдалося, лишається як є. */
    public static List<String> restore(Instance instance, List<Back> backs) {
        List<String> done = new ArrayList<String>();
        if (backs == null || backs.isEmpty()) return done;
        File mods = InstanceMods.modsDir(instance);
        ArrayNode a = read(instance);
        for (String kind : new String[]{OFF, OLDER}) {
            for (Back b : backs) {
                if (!kind.equals(b.kind)) continue;
                try {
                    if (OFF.equals(kind)) {
                        InstanceMods.Mod m = null;
                        for (InstanceMods.Mod x : InstanceMods.list(instance)) if (!x.enabled && b.name.equals(x.name)) m = x;
                        if (m == null) continue;
                        InstanceMods.setEnabled(instance, m, true);
                    } else {
                        File cur = new File(mods, b.name).isFile() ? new File(mods, b.name) : new File(mods, b.name + InstanceMods.DISABLED);
                        ModRollback.Entry en = ModRollback.recentFor(cur, KEEP_MS);
                        if (en == null || !en.prev.getName().equals(b.prev)) continue;
                        ModRollback.rollback(en);
                    }
                    done.add(b.title);
                    for (int i = a.size() - 1; i >= 0; i--) {
                        if (kind.equals(a.get(i).path("kind").asText("")) && b.name.equals(a.get(i).path("name").asText(""))) a.remove(i);
                    }
                    log.info("Loader changes: " + kind + " " + b.name + " restored");
                } catch (IOException e) {
                    log.info("Loader changes: " + b.name + " not restored: " + e.getMessage());
                }
            }
        }
        write(instance, a);
        BuildDoctor.Badges.forget(instance);
        return done;
    }

    /** Повернути все, що підходить до версії модлоадера, яка зараз записана в збірці (Помічник після «Версії автора»). */
    public static List<String> restoreForCurrent(Instance instance) {
        LoaderVersion lv = LoaderVersion.of(instance);
        return lv == null ? new ArrayList<String>() : restore(instance, pending(instance, lv));
    }
}
