/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 16.12.2026 (гаммер: «гравець міг свої папки створювати, як в боковому меню, так і на робочому столі»): папки збірок.
 * Один набір на обидва місця. Живуть лише в {@code launcher-ui.json}: на диску збірки не рухаються. Збірка лежить
 * щонайбільше в одній папці. Версії Main це один рядок меню, тож у папку йдуть усі разом ({@link #keyOf}).
 */
public final class BuildFolders {

    private static final Logger log = Logger.getLogger(BuildFolders.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    private static final String PREF = "buildFolders";
    /** Збірки з зірочкою на «Робочому столі», назва на рядок. */
    private static final String PINS = "desktopPinned";
    public static final int MAX_NAME = 24;

    /** Найдовша нотатка під назвою збірки. */
    public static final int MAX_NOTE = 40;
    /** Значок папки зі своєї картинки: файл {@link #iconFile}. Інші значки це назви намальованих кодом (FunIcon). */
    public static final String OWN_ICON = "file";

    /** Папка. Об'єкт лише для читання: зміни через методи класу. */
    public static final class Folder {
        public final String id;
        public final String name;
        public final List<String> builds;
        /** 16.12.2026: колір {@code #RRGGBB} або null. */
        public final String color;
        /** 16.12.2026: значок (назва намальованого чи {@link #OWN_ICON}) або null: іконки збірок усередині. */
        public final String icon;

        Folder(String id, String name, List<String> builds) {
            this(id, name, builds, null, null);
        }

        Folder(String id, String name, List<String> builds, String color, String icon) {
            this.id = id;
            this.name = name;
            this.builds = builds;
            this.color = color;
            this.icon = icon;
        }

        Folder with(String name, List<String> builds, String color, String icon) {
            return new Folder(id, name, builds, color, icon);
        }
    }

    private static final class State {
        final List<Folder> folders = new ArrayList<Folder>();
        /** Свій порядок «Робочого столу»: {@code b:<назва теки>} і {@code f:<id>}. */
        List<String> order = new ArrayList<String>();
        /** Свій порядок бокового меню: розділи (fabric, forge...) і з 16.12.2026 папки ({@code folder:<id>}) вперемішку; порожньо: звичайний. */
        List<String> sections = new ArrayList<String>();
        /** 16.12.2026: свій порядок збірок усередині звичайного розділу меню: fabric, forge... -> ключі {@link #keyOf}. */
        java.util.Map<String, List<String>> inside = new java.util.LinkedHashMap<String, List<String>>();
        /** 16.12.2026: сховані збірки (ключі {@link #keyOf}): ні на столі, ні в меню, лише в «Сховані». */
        List<String> hidden = new ArrayList<String>();
        /** 16.12.2026: нотатки під назвою збірки: ключ {@link #keyOf} -> текст. */
        java.util.Map<String, String> notes = new java.util.LinkedHashMap<String, String>();
    }

    private static String raw;
    private static State state = new State();

    private BuildFolders() {
    }

    // ------------------------------------------------------------------ читання

    private static State load() {
        String now = LauncherPrefs.getString(PREF, "");
        if (now.equals(raw)) return state;
        State s = new State();
        if (!now.isEmpty()) {
            try {
                JsonNode n = MAPPER.readTree(now);
                for (JsonNode f : n.path("folders")) {
                    String id = f.path("id").asText("");
                    if (id.isEmpty()) continue;
                    s.folders.add(new Folder(id, f.path("name").asText(""), strings(f.path("builds")),
                            color(f.path("color").asText(null)), f.path("icon").asText(null)));
                }
                s.order = strings(n.path("order"));
                s.sections = strings(n.path("sections"));
                s.hidden = strings(n.path("hidden"));
                java.util.Iterator<java.util.Map.Entry<String, JsonNode>> in = n.path("inside").fields();
                while (in.hasNext()) {
                    java.util.Map.Entry<String, JsonNode> e = in.next();
                    s.inside.put(e.getKey(), strings(e.getValue()));
                }
                java.util.Iterator<java.util.Map.Entry<String, JsonNode>> it = n.path("notes").fields();
                while (it.hasNext()) {
                    java.util.Map.Entry<String, JsonNode> e = it.next();
                    String t = note(e.getValue().asText(""));
                    if (!t.isEmpty()) s.notes.put(e.getKey(), t);
                }
            } catch (Exception e) {
                log.log(Level.INFO, "Build folders are unreadable", e);
            }
        }
        raw = now;
        state = s;
        return s;
    }

    private static List<String> strings(JsonNode n) {
        LinkedHashSet<String> out = new LinkedHashSet<String>();
        for (JsonNode x : n) out.add(x.asText());
        return new ArrayList<String>(out);
    }

    private static void save(State s) {
        ObjectNode n = MAPPER.createObjectNode();
        ArrayNode fs = n.putArray("folders");
        for (Folder f : s.folders) {
            ObjectNode o = fs.addObject();
            o.put("id", f.id);
            o.put("name", f.name);
            ArrayNode b = o.putArray("builds");
            for (String x : f.builds) b.add(x);
            if (f.color != null) o.put("color", f.color);
            if (f.icon != null) o.put("icon", f.icon);
        }
        ArrayNode order = n.putArray("order");
        for (String x : s.order) order.add(x);
        ArrayNode sections = n.putArray("sections");
        for (String x : s.sections) sections.add(x);
        ObjectNode inside = n.putObject("inside");
        for (java.util.Map.Entry<String, List<String>> e : s.inside.entrySet()) {
            ArrayNode b = inside.putArray(e.getKey());
            for (String x : e.getValue()) b.add(x);
        }
        ArrayNode hidden = n.putArray("hidden");
        for (String x : s.hidden) hidden.add(x);
        ObjectNode notes = n.putObject("notes");
        for (java.util.Map.Entry<String, String> e : s.notes.entrySet()) notes.put(e.getKey(), e.getValue());
        String text = n.toString();
        logChanges(state, s);
        LauncherPrefs.set(PREF, text);
        raw = text;
        state = s;
    }

    /**
     * 17.12.2026 (тест 1.46, сценарій 1: після зміни версії збірка опинилась поза своєю папкою, а повтор цього не дав):
     * кожна зміна складу папок у журнал разом з тим, хто її зробив, щоб наступний такий випадок показав причину.
     */
    private static void logChanges(State was, State now) {
        java.util.Map<String, List<String>> a = new java.util.LinkedHashMap<String, List<String>>();
        for (Folder f : was.folders) a.put(f.id, f.builds);
        StringBuilder diff = new StringBuilder();
        for (Folder f : now.folders) {
            List<String> before = a.remove(f.id);
            if (!f.builds.equals(before)) diff.append(' ').append(f.id).append(' ').append(before).append(" -> ").append(f.builds);
        }
        for (java.util.Map.Entry<String, List<String>> e : a.entrySet()) diff.append(' ').append(e.getKey()).append(' ').append(e.getValue()).append(" -> deleted");
        if (diff.length() == 0) return;
        StringBuilder by = new StringBuilder();
        StackTraceElement[] st = new Throwable().getStackTrace();
        for (int k = 2; k < Math.min(st.length, 6); k++) by.append(k > 2 ? " < " : "").append(st[k].getClassName().replaceAll(".*\\.", "")).append('.').append(st[k].getMethodName());
        log.info("Build folders changed:" + diff + " (by " + by + ")");
    }

    private static State copy() {
        State now = load(), s = new State();
        for (Folder f : now.folders) s.folders.add(f.with(f.name, new ArrayList<String>(f.builds), f.color, f.icon));
        s.order = new ArrayList<String>(now.order);
        s.sections = new ArrayList<String>(now.sections);
        s.hidden = new ArrayList<String>(now.hidden);
        for (java.util.Map.Entry<String, List<String>> e : now.inside.entrySet()) s.inside.put(e.getKey(), new ArrayList<String>(e.getValue()));
        s.notes = new java.util.LinkedHashMap<String, String>(now.notes);
        return s;
    }

    /** {@code #RRGGBB} великими літерами або null. */
    static String color(String c) {
        return c != null && c.matches("#[0-9a-fA-F]{6}") ? c.toUpperCase(java.util.Locale.ROOT) : null;
    }

    /** Нотатка: один рядок без зайвих пробілів, не довша за {@link #MAX_NOTE}. */
    static String note(String text) {
        String n = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        return n.length() > MAX_NOTE ? n.substring(0, MAX_NOTE).trim() : n;
    }

    /** Під яким ключем збірка лежить у папці. */
    public static String keyOf(Instance i) {
        // 17.12.2026 (тест 1.46, гаммер: після зміни версії збірка «з'їжджає вниз» з папки): між BuildFolders.renamed і
        // перечитуванням списку меню малює ще старий об'єкт збірки, а його назви в папці вже немає. currentName: нова назва
        return "main".equals(i.getGroup()) && !i.isBuiltIn() && !i.isOrphaned() ? "g:main" : i.currentName();
    }

    public static synchronized List<Folder> list() {
        return new ArrayList<Folder>(load().folders);
    }

    public static synchronized Folder byId(String id) {
        for (Folder f : load().folders) if (f.id.equals(id)) return f;
        return null;
    }

    public static synchronized Folder folderOf(String key) {
        for (Folder f : load().folders) if (f.builds.contains(key)) return f;
        return null;
    }

    public static Folder folderOf(Instance i) {
        return folderOf(keyOf(i));
    }

    public static synchronized List<String> order() {
        return new ArrayList<String>(load().order);
    }

    /** Свій порядок розділів бокового меню; порожньо: звичайний. Розділ, якого тут немає, стоїть після цих. */
    public static synchronized List<String> sections() {
        return new ArrayList<String>(load().sections);
    }

    /** Свій порядок збірок у звичайному розділі меню (fabric, forge...); порожньо: звичайний. */
    public static synchronized List<String> inside(String section) {
        List<String> l = load().inside.get(section);
        return l == null ? new ArrayList<String>() : new ArrayList<String>(l);
    }

    /** Чи стоїть на збірці зірочка. Зірочка одна на стіл і папку: де збірка лежить, там вона і зверху. */
    public static boolean starred(String name) {
        return java.util.Arrays.asList(LauncherPrefs.getString(PINS, "").split("\n")).contains(name);
    }

    /** Сховану збірку видно лише в «Сховані». */
    public static synchronized boolean hidden(String key) {
        return load().hidden.contains(key);
    }

    public static boolean hidden(Instance i) {
        return hidden(keyOf(i));
    }

    /** Ховати можна лише свої збірки: модпаки GummerCraft і StalDayZ завжди на виду. */
    public static boolean canHide(Instance i) {
        return i != null && i.isBuiltIn() && i.isLocal();
    }

    public static synchronized int hiddenCount() {
        return load().hidden.size();
    }

    /** Нотатка під назвою збірки, порожньо: немає. */
    public static synchronized String note(Instance i) {
        String n = load().notes.get(keyOf(i));
        return n == null ? "" : n;
    }

    /** Картинка свого значка папки (у теці лаунчера, поруч з launcher-ui.json). */
    public static File iconFile(String id) {
        return new File(new File(LauncherPrefs.baseDir(), "folder-icons"), id.replaceAll("[^A-Za-z0-9_-]", "_") + ".png");
    }

    // ------------------------------------------------------------------ зміни

    /** Сховати збірку (з папки вона виходить) або показати знову. */
    public static synchronized void setHidden(String key, boolean hide) {
        State s = copy();
        s.hidden.remove(key);
        if (hide) {
            s.hidden.add(key);
            for (Folder f : s.folders) f.builds.remove(key);
        }
        save(s);
    }

    /** Нотатка під назвою збірки; порожній текст прибирає. */
    public static synchronized void setNote(String key, String text) {
        State s = copy();
        String n = note(text);
        if (n.isEmpty()) s.notes.remove(key);
        else s.notes.put(key, n);
        save(s);
    }

    /** Колір папки ({@code #RRGGBB}, null: без кольору). */
    public static synchronized void setColor(String id, String color) {
        State s = copy();
        for (int i = 0; i < s.folders.size(); i++) {
            Folder f = s.folders.get(i);
            if (f.id.equals(id)) s.folders.set(i, f.with(f.name, f.builds, color(color), f.icon));
        }
        save(s);
    }

    /** Значок папки: назва намальованого, {@link #OWN_ICON} (картинка вже в {@link #iconFile}) або null. */
    public static synchronized void setIcon(String id, String icon) {
        State s = copy();
        for (int i = 0; i < s.folders.size(); i++) {
            Folder f = s.folders.get(i);
            if (f.id.equals(id)) s.folders.set(i, f.with(f.name, f.builds, f.color, icon == null || icon.isEmpty() ? null : icon));
        }
        save(s);
        if (!OWN_ICON.equals(icon)) dropIcon(id);
    }

    /** Свій значок з картинки (квадрат 128x128, як іконка збірки). Довго на великій картинці: не з потоку вікна. */
    public static void setOwnIcon(String id, File source) throws java.io.IOException {
        File f = iconFile(id);
        f.getParentFile().mkdirs();
        InstanceArt.writeIcon(source, f);
        setIcon(id, OWN_ICON);
    }

    private static void dropIcon(String id) {
        try {
            InstanceArt.clear(iconFile(id));
        } catch (Exception e) {
            log.log(Level.FINE, "Folder icon stays", e);
        }
    }

    /** Переставити розділ меню перед {@code before} (null: у кінець). {@code shown}: розділи в меню зараз, по порядку. */
    public static synchronized void moveSection(Collection<String> shown, String id, String before) {
        if (id.equals(before)) return;
        State s = copy();
        // основа це порядок на екрані (там і папки, яких у збереженому ще немає); збережені, яких зараз не видно (розділ
        // без збірок), стають одразу після свого попереднього сусіда
        List<String> all = new ArrayList<String>(new LinkedHashSet<String>(shown));
        String prev = null;
        for (String x : s.sections) {
            if (!all.contains(x)) all.add(prev == null ? 0 : all.indexOf(prev) + 1, x);
            prev = x;
        }
        all.remove(id);
        s.sections = all;
        int at = before == null ? -1 : s.sections.indexOf(before);
        s.sections.add(at < 0 ? s.sections.size() : at, id);
        save(s);
    }

    /**
     * 16.12.2026 (гаммер: «у створених папках міняти порядок збірок можна, а в папках стандартних, лоадерівських, не
     * можна»): переставити збірку всередині розділу перед {@code before} (null: у кінець); з папки вона виходить.
     * {@code shown}: збірки розділу в меню зараз, по порядку.
     */
    public static synchronized void moveInside(String section, Collection<String> shown, String key, String before) {
        if (key.equals(before)) return;
        State s = copy();
        for (Folder f : s.folders) f.builds.remove(key);
        // як у moveSection: збірки, яких зараз у розділі не видно (у папці, сховані), лишаються біля свого сусіда
        List<String> all = new ArrayList<String>(new LinkedHashSet<String>(shown));
        String prev = null;
        List<String> saved = s.inside.get(section);
        if (saved != null) {
            for (String x : saved) {
                if (!all.contains(x)) all.add(prev == null ? 0 : all.indexOf(prev) + 1, x);
                prev = x;
            }
        }
        all.remove(key);
        int at = before == null ? -1 : all.indexOf(before);
        all.add(at < 0 ? all.size() : at, key);
        s.inside.put(section, all);
        save(s);
    }

    public static synchronized void resetInside(String section) {
        State s = copy();
        if (s.inside.remove(section) != null) save(s);
    }

    public static synchronized void resetSections() {
        State s = copy();
        s.sections.clear();
        save(s);
    }

    private static String clean(String name) {
        String n = name == null ? "" : name.replaceAll("\\s+", " ").trim();
        return n.length() > MAX_NAME ? n.substring(0, MAX_NAME).trim() : n;
    }

    /** Нова папка (остання в списку) з цими збірками. null: назва порожня. */
    public static synchronized String create(String name, Collection<String> keys) {
        String n = clean(name);
        if (n.isEmpty()) return null;
        State s = copy();
        String id = Long.toString(System.currentTimeMillis(), 36);
        while (byId(id) != null) id += "x";
        for (Folder f : s.folders) f.builds.removeAll(keys);
        s.folders.add(new Folder(id, n, new ArrayList<String>(new LinkedHashSet<String>(keys))));
        save(s);
        return id;
    }

    public static synchronized void rename(String id, String name) {
        String n = clean(name);
        if (n.isEmpty()) return;
        State s = copy();
        for (int i = 0; i < s.folders.size(); i++) {
            Folder f = s.folders.get(i);
            if (f.id.equals(id)) s.folders.set(i, f.with(n, f.builds, f.color, f.icon));
        }
        save(s);
    }

    /** Прибрати папку; її збірки знову поза папками. */
    public static synchronized void delete(String id) {
        State s = copy();
        for (int i = s.folders.size() - 1; i >= 0; i--) if (s.folders.get(i).id.equals(id)) s.folders.remove(i);
        s.order.remove("f:" + id);
        s.sections.remove("folder:" + id);
        save(s);
        dropIcon(id);
    }

    /**
     * Покласти збірку в папку {@code id} (null: прибрати з папок) перед {@code before} (null чи такої немає: у кінець).
     */
    public static synchronized void put(String key, String id, String before) {
        if (key.equals(before)) return;
        State s = copy();
        for (Folder f : s.folders) f.builds.remove(key);
        for (Folder f : s.folders) {
            if (!f.id.equals(id)) continue;
            int at = before == null ? -1 : f.builds.indexOf(before);
            f.builds.add(at < 0 ? f.builds.size() : at, key);
        }
        save(s);
    }

    /**
     * 17.12.2026 (тест 1.46, гаммер: копія на іншій версії «створюється в папку НеоФордж, а не там, де оригінал»):
     * копія стає в ту саму папку одразу після оригіналу. Оригінал не в папці: нічого не міняється.
     */
    public static synchronized void besides(String original, String twin) {
        if (original == null || twin == null || original.equals(twin)) return;
        State s = copy();
        for (Folder f : s.folders) {
            int at = f.builds.indexOf(original);
            if (at < 0) continue;
            for (Folder o : s.folders) o.builds.remove(twin);
            f.builds.add(f.builds.indexOf(original) + 1, twin);
            save(s);
            return;
        }
    }

    /** Порядок збірок у папці; ті, яких у {@code keys} немає (не встановлені зараз), лишаються в кінці. */
    public static synchronized void setBuilds(String id, Collection<String> keys) {
        State s = copy();
        for (Folder f : s.folders) {
            if (!f.id.equals(id)) continue;
            LinkedHashSet<String> all = new LinkedHashSet<String>(keys);
            all.retainAll(f.builds);
            all.addAll(f.builds);
            f.builds.clear();
            f.builds.addAll(all);
        }
        save(s);
    }

    /** Переставити папку перед {@code before} (null: у кінець). Порядок папок на «Робочому столі» міняється так само. */
    public static synchronized void move(String id, String before) {
        if (id.equals(before)) return;
        State s = copy();
        Folder moved = null;
        for (Folder f : s.folders) if (f.id.equals(id)) moved = f;
        if (moved == null) return;
        s.folders.remove(moved);
        int at = s.folders.size();
        for (int i = 0; i < s.folders.size(); i++) if (s.folders.get(i).id.equals(before)) at = i;
        s.folders.add(at, moved);
        // місця папок у своєму порядку ті самі, послідовність нова; папка, якої там ще не було, стоїть на столі останньою
        List<String> seq = new ArrayList<String>();
        for (Folder f : s.folders) {
            seq.add("f:" + f.id);
            if (!s.order.isEmpty() && !s.order.contains("f:" + f.id)) s.order.add("f:" + f.id);
        }
        int n = 0;
        for (int i = 0; i < s.order.size(); i++) if (s.order.get(i).startsWith("f:") && n < seq.size()) s.order.set(i, seq.get(n++));
        save(s);
    }

    /** Свій порядок «Робочого столу». Папки в боковому меню стають у тій самій послідовності. */
    public static synchronized void setOrder(Collection<String> order) {
        State s = copy();
        final List<String> o = new ArrayList<String>(new LinkedHashSet<String>(order));
        for (String x : s.order) if (!o.contains(x)) o.add(x); // збірки, яких зараз немає
        s.order = o;
        java.util.Collections.sort(s.folders, (a, b) -> Integer.compare(at(o, a), at(o, b)));
        save(s);
    }

    private static int at(List<String> order, Folder f) {
        int i = order.indexOf("f:" + f.id);
        return i < 0 ? Integer.MAX_VALUE : i;
    }

    /** Тека збірки дістала іншу назву (перехід на іншу версію Minecraft): місце в папці, порядок і зірочка лишаються. */
    public static synchronized void renamed(String from, String to) {
        if (from == null || to == null || from.equals(to)) return;
        State s = copy();
        boolean any = java.util.Collections.replaceAll(s.order, "b:" + from, "b:" + to);
        for (Folder f : s.folders) any |= java.util.Collections.replaceAll(f.builds, from, to);
        any |= java.util.Collections.replaceAll(s.hidden, from, to);
        for (List<String> l : s.inside.values()) any |= java.util.Collections.replaceAll(l, from, to);
        String note = s.notes.remove(from);
        if (note != null) {
            s.notes.put(to, note);
            any = true;
        }
        if (any) save(s);
        String pins = LauncherPrefs.getString(PINS, "");
        List<String> l = new ArrayList<String>(java.util.Arrays.asList(pins.split("\n")));
        if (java.util.Collections.replaceAll(l, from, to)) LauncherPrefs.set(PINS, String.join("\n", l));
        com.gummer.launcher.prefs.UiLayout.renamed(from, to); // 16.12.2026: свій логотип і фон з редактора інтерфейсу
    }
}
