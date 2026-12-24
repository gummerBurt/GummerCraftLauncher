/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.skcraft.launcher.util.SharedLocale;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/**
 * 24.12.2026 (прохання гравця DeNiL33, гаммер: «роби зараз»): «Не оновлювати цей мод». Замкнений мод пропускають «Оновити
 * все», лічильник нових версій і рядок збірки на «Головній». Замок ставить гравець; з'являється він і тоді, коли гравець
 * повернув стару версію мода, щоб наступне «Оновити все» її не затерло. Лагодження, якому потрібна інша версія
 * замкненого мода, спершу питає ({@link #allow}).
 *
 * <p>Стан у теці збірки, {@code <гра>/.gummer/mod-locks.json}: ім'я файлу і id мода. Мод впізнається за ім'ям файлу, а
 * якщо файл інший, за id: замок лишається на моді, навіть коли гравець сам поклав іншу його версію. Моди Horizon мають
 * власний запис ({@code HorizonMods.lock}).</p>
 */
public final class ModLock {

    private static final Logger log = Logger.getLogger(ModLock.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String FILE = "mod-locks.json";

    /** Прочитане з диска: {час зміни, довжина, рядки}. Рядки списку модів питають про кожен мод. */
    private static final Map<String, Object[]> CACHE = new HashMap<String, Object[]>();

    /** Відповіді гравця в межах одного лагодження: про той самий мод не питати двічі. */
    private static final ThreadLocal<Map<String, Boolean>> TALK = new ThreadLocal<Map<String, Boolean>>();

    /** Питання гравцю; у тестах підміняється. */
    interface Asker {
        boolean ask(String mod, String version);
    }

    static volatile Asker asker = ModLock::askPlayer;

    private ModLock() {
    }

    private static File file(File modsDir) {
        return new File(new File(modsDir.getParentFile(), ".gummer"), FILE);
    }

    private static String base(String name) {
        return name.toLowerCase(Locale.ROOT).endsWith(InstanceMods.DISABLED) ? name.substring(0, name.length() - InstanceMods.DISABLED.length()) : name;
    }

    private static synchronized List<String[]> read(File modsDir) {
        File f = file(modsDir);
        long time = f.lastModified(), size = f.length();
        Object[] hit = CACHE.get(f.getPath());
        if (hit != null && (Long) hit[0] == time && (Long) hit[1] == size) {
            @SuppressWarnings("unchecked") List<String[]> known = (List<String[]>) hit[2];
            return known;
        }
        List<String[]> out = new ArrayList<String[]>();
        if (time > 0) {
            try {
                for (JsonNode n : MAPPER.readTree(f)) out.add(new String[]{n.path("file").asText(""), n.path("id").asText("")});
            } catch (IOException | RuntimeException e) {
                log.info("Mod locks unreadable: " + e);
            }
        }
        CACHE.put(f.getPath(), new Object[]{time, size, out});
        return out;
    }

    private static synchronized void write(File modsDir, List<String[]> rows) throws IOException {
        ArrayNode a = MAPPER.createArrayNode();
        for (String[] r : rows) {
            ObjectNode n = a.addObject();
            n.put("file", r[0]);
            if (!r[1].isEmpty()) n.put("id", r[1]);
        }
        File f = file(modsDir);
        f.getParentFile().mkdirs();
        File tmp = new File(f.getPath() + ".tmp");
        MAPPER.writerWithDefaultPrettyPrinter().writeValue(tmp, a);
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        CACHE.remove(f.getPath());
    }

    private static String id(File jar) {
        String id = ModInfo.of(jar).id;
        return id == null ? "" : id.toLowerCase(Locale.ROOT);
    }

    /** Чи просив гравець не оновлювати цей мод. Без замків у збірці jar не читається. */
    public static boolean locked(File jar) {
        if (jar == null || jar.getParentFile() == null) return false;
        List<String[]> rows = read(jar.getParentFile());
        if (rows.isEmpty()) return false;
        String name = base(jar.getName());
        for (String[] r : rows) if (r[0].equalsIgnoreCase(name)) return true;
        boolean ids = false;
        for (String[] r : rows) ids |= !r[1].isEmpty();
        if (!ids) return false;
        String id = id(jar);
        if (!id.isEmpty()) for (String[] r : rows) if (r[1].equals(id)) return true;
        return false;
    }

    /** Замкнути чи відімкнути. */
    public static synchronized void set(File jar, boolean on) throws IOException {
        File dir = jar.getParentFile();
        String name = base(jar.getName()), id = id(jar);
        List<String[]> rows = new ArrayList<String[]>();
        for (String[] r : read(dir)) if (!r[0].equalsIgnoreCase(name) && (id.isEmpty() || !r[1].equals(id))) rows.add(r);
        if (on) rows.add(new String[]{name, id});
        write(dir, rows);
        log.info("Mod " + (on ? "locked" : "unlocked") + " for updates: " + name);
    }

    /** Гравець видалив мод: замок зникає разом з ним, встановлений знову оновлюється як звичайний. */
    public static void forget(File jar) {
        try {
            if (locked(jar)) set(jar, false);
        } catch (IOException e) {
            log.info("Mod lock not removed: " + e);
        }
    }

    /** Файл мода змінив ім'я (інша версія): замок іде за ним, навіть якщо id у jar немає. */
    static synchronized void renamed(File modsDir, String from, String to) {
        String a = base(from), b = base(to);
        if (a.equals(b)) return;
        List<String[]> rows = new ArrayList<String[]>();
        boolean changed = false;
        for (String[] r : read(modsDir)) {
            boolean it = r[0].equalsIgnoreCase(a);
            changed |= it;
            rows.add(it ? new String[]{b, r[1]} : r);
        }
        if (!changed) return;
        try {
            write(modsDir, rows);
        } catch (IOException e) {
            log.info("Mod lock not moved to " + b + ": " + e);
        }
    }

    /** Ті з файлів, які можна оновлювати. */
    public static List<File> open(Collection<File> jars) {
        List<File> out = new ArrayList<File>();
        for (File f : jars) if (!locked(f)) out.add(f);
        return out;
    }

    // ------------------------------------------------------------------ лагодження

    /** Одне лагодження: у його межах кожне питання ставиться раз. Вкладене нічого не змінює. */
    public static Talk talk() {
        return new Talk();
    }

    public static final class Talk implements AutoCloseable {
        private final boolean mine = TALK.get() == null;

        private Talk() {
            if (mine) TALK.set(new HashMap<String, Boolean>());
        }

        @Override
        public void close() {
            if (mine) TALK.remove();
        }
    }

    /**
     * Чи можна лагодженню замінити версію цього мода: незамкнений завжди, про замкнений питаємо гравця. Замок після
     * заміни лишається. Викликати не з потоку інтерфейсу, до завантаження нової версії або перед заміною файлу.
     */
    static boolean allow(File jar) {
        if (!locked(jar)) return true;
        Map<String, Boolean> talk = TALK.get();
        String key = id(jar).isEmpty() ? base(jar.getName()) : id(jar);
        Boolean said = talk == null ? null : talk.get(key);
        if (said != null) return said;
        ModInfo mi = ModInfo.of(jar);
        boolean yes = asker.ask(mi.name == null || mi.name.isEmpty() ? base(jar.getName()) : mi.name, mi.version == null || mi.version.contains("${") ? "" : mi.version);
        if (talk != null) talk.put(key, yes);
        log.info("Mod " + jar.getName() + " is locked for updates, the player " + (yes ? "allowed" : "declined") + " the fix");
        return yes;
    }

    private static boolean askPlayer(String mod, String version) {
        if (GraphicsEnvironment.isHeadless()) return false;
        final boolean[] yes = {false};
        Runnable show = () -> {
            Window owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
            if (owner == null) for (Frame f : Frame.getFrames()) if (f.isShowing()) owner = f;
            Object[] options = {SharedLocale.tr("mods.lock.askYes"), SharedLocale.tr("mods.lock.askNo")};
            yes[0] = JOptionPane.showOptionDialog(owner, SharedLocale.tr("mods.lock.ask", (mod + " " + version).trim()), SharedLocale.tr("mods.lock.askTitle"),
                    JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]) == 0;
        };
        try {
            if (SwingUtilities.isEventDispatchThread()) show.run();
            else SwingUtilities.invokeAndWait(show);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.lang.reflect.InvocationTargetException e) {
            log.info("Mod lock question failed: " + e.getCause());
        }
        return yes[0];
    }
}
