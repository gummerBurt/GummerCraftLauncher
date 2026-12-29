/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.InstanceList;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.LauncherException;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * 15.12.2026 (гаммер: «Дітям буде легше, якшо саме ЇХ збірка перенесеться на іншу версію, а не створеться копія ...
 * лишати бекап на старій версії варто, але лише як тимчасовий бекап, аби дитина могла натиснути кнопку "повернутись на
 * попередню версію", а не плодити збірки»). Попередня версія збірки після {@link GameMigrate}: стара тека збірки цілою
 * лежить у {@value #DIR} нової, опис у {@value #INFO}. Усе робиться перейменуванням тек на тому ж диску: або стара
 * збірка на місці, або вже нова, проміжного стану немає.
 * <p>
 * Повернення міняє їх місцями: поточна версія стає «попередньою», тож і зайвий клік, і прогрес у новій версії не
 * губляться. Копія тимчасова ({@link #purge}), але та, де є щось, чого немає в поточній версії (світи після переходу на
 * старішу гру, блоки вимкнених модів), видаляється лише кнопкою.
 */
public final class GamePrevious {

    private static final Logger log = Logger.getLogger(GamePrevious.class.getName());
    private static final ObjectMapper MAPPER = Json.newMapper();
    public static final String DIR = "previous";
    public static final String INFO = "previous.json";
    public static final int KEEP_DAYS = 30;
    /** Скільки треба награти в новій версії, щоб копію можна було прибрати. */
    private static final long PLAYED_SECONDS = 3600;
    /** Від версії гри не залежать: не копіюються, а переїздять разом з гравцем туди і назад. */
    static final String[] ASIDE = {"screenshots", "replay_recordings", "backups"};

    /** Опис попередньої версії. */
    public static final class Info {
        /** Назва її теки до переходу. */
        public String name;
        public String game;
        public long at;
        /** Час гри збірки в момент переходу. */
        long play;
        /** У копії немає нічого, чого немає в поточній версії. */
        public boolean spare;
    }

    private GamePrevious() {
    }

    /** Попередня версія збірки, або null. */
    public static Info of(Instance i) {
        return i == null || i.peekDir() == null ? null : read(i.peekDir());
    }

    static Info read(File dir) {
        File f = new File(dir, INFO);
        if (!f.isFile() || !new File(new File(dir, DIR), "instance.json").isFile()) return null;
        try {
            JsonNode n = MAPPER.readTree(f);
            Info i = new Info();
            i.name = n.path("name").asText("");
            i.game = n.path("game").asText("?");
            i.at = n.path("at").asLong();
            i.play = n.path("play").asLong();
            i.spare = n.path("spare").asBoolean(false);
            return i;
        } catch (IOException | RuntimeException e) {
            log.info("Previous version of " + dir.getName() + " not read: " + e);
            return null;
        }
    }

    private static void write(File dir, Info i) throws IOException {
        ObjectNode n = MAPPER.createObjectNode();
        n.put("name", i.name);
        n.put("game", i.game);
        n.put("at", i.at);
        n.put("play", i.play);
        n.put("spare", i.spare);
        MAPPER.writeValue(new File(dir, INFO), n);
    }

    /** Розмір копії в байтах (обходить теку, не з потоку інтерфейсу). */
    public static long size(Instance i) {
        File d = new File(i.peekDir(), DIR);
        long s = size(d);
        SIZES.put(sizeKey(d), s);
        return s;
    }

    /**
     * 17.12.2026 (тест 1.46, гаммер: «Видалити копію» міняється «на очах»): розмір рахується заздалегідь, коли
     * відкривається «Налаштування збірки», і кнопка в «Версіях» одразу з розміром.
     */
    private static final java.util.Map<String, Long> SIZES = new java.util.concurrent.ConcurrentHashMap<String, Long>();

    private static String sizeKey(File d) {
        File info = new File(d.getParentFile(), INFO);
        return d.getAbsolutePath() + "@" + info.lastModified();
    }

    /** Уже порахований розмір копії або null. */
    public static Long cachedSize(Instance i) {
        return SIZES.get(sizeKey(new File(i.peekDir(), DIR)));
    }

    /** Порахувати розмір у фоні, якщо ще не пораховано. */
    public static void sizeLater(Instance i) {
        if (cachedSize(i) != null) return;
        Thread t = new Thread(() -> size(i), "previous-size");
        t.setDaemon(true);
        t.start();
    }

    private static long size(File f) {
        if (f.isFile()) return f.length();
        long s = 0;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) s += size(k);
        return s;
    }

    // ------------------------------------------------------------------ переїзд

    /** Чи можна зараз перейменувати теку збірки (гра закрита). Перевірка до довгого копіювання. */
    static void checkFree(File dir) throws LauncherException {
        File probe = new File(dir.getParentFile(), dir.getName() + ".moving");
        if (!rename(dir, probe)) throw busy();
        if (!rename(probe, dir)) throw new LauncherException("Cannot rename " + probe + " back", SharedLocale.tr("migrate.busy"));
    }

    private static LauncherException busy() {
        return new LauncherException("The files of the build are in use", SharedLocale.tr("migrate.busy"));
    }

    /** Значки й перевірки лаунчера на мить відкривають jar збірки, тож кілька спроб. */
    private static boolean rename(File from, File to) {
        for (int n = 0; n < 15; n++) {
            try {
                Files.move(from.toPath(), to.toPath());
                return true;
            } catch (IOException e) {
                if (n == 14) log.info("Cannot move " + from + " to " + to + ": " + e);
                try {
                    Thread.sleep(200);
                } catch (InterruptedException x) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }

    /** Стара тека {@code old} стає попередньою версією готової збірки {@code now}. Не вийшло: стара збірка як була. */
    static void attach(File now, File old, String game, long play, boolean spare) throws Exception {
        Info i = new Info();
        i.name = old.getName();
        i.game = game;
        i.at = System.currentTimeMillis();
        i.play = play;
        i.spare = spare;
        write(now, i);
        File prev = new File(now, DIR);
        if (!rename(old, prev)) throw busy();
        aside(prev, now);
        // копія зберігається одна; ще старіша лишається, лише якщо в ній є щось своє
        Info older = read(prev);
        if (older != null && older.spare) drop(prev);
    }

    /** Повернутись на попередню версію. Поточна стає попередньою. Повертає назву теки збірки. */
    public static String back(Launcher launcher, Instance current) throws Exception {
        String was = current.getName();
        String name = back(launcher.getInstancesDir(), current.getDir(), InstanceCopies.minecraftVersionOf(current), current.getPlaySeconds());
        current.markDirGone(name); // 17.12.2026: старий об'єкт збірки більше не відтворює її теку
        BuildFolders.renamed(was, name);
        return name;
    }

    static String back(File instances, File now, String game, long play) throws Exception {
        Info i = read(now);
        if (i == null) throw new IOException("No previous version in " + now);
        File prev = new File(now, DIR), target = new File(instances, i.name);
        // у теці збірки лаунчер міг лишити порожню теку з такою назвою, або гравець встановив ту саму чисту версію
        if (target.exists() && InstanceList.isPhantom(target)) InstanceCopies.deleteQuietly(target);
        if (i.name.isEmpty() || target.exists()) target = InstanceCopies.newDir(instances);

        Info mine = new Info();
        mine.name = now.getName();
        mine.game = game;
        mine.at = System.currentTimeMillis();
        mine.play = play;
        mine.spare = untouched(now, i);
        Instance left = Persistence.load(new File(now, "instance.json"), Instance.class);
        String counter = left.getPlayId();

        if (!rename(prev, target)) throw busy();
        File chain = new File(target, DIR), slot = new File(target, DIR);
        Info older = read(target);
        boolean moved = older == null || rename(chain, prev); // ще старіша копія лишається останньою в ланцюжку
        if (!moved || !rename(now, slot)) {
            if (older != null && moved) rename(prev, chain);
            rename(target, prev);
            throw busy();
        }
        if (older != null) write(slot, older);
        else Files.deleteIfExists(new File(slot, INFO).toPath());
        write(target, mine);
        aside(slot, target);
        swapArt(slot, target);

        Instance b = Persistence.load(new File(target, "instance.json"), Instance.class);
        b.setDir(target);
        if (!target.getName().equals(i.name) && !b.isCopy()) {
            b.setCopyOf(i.name);
            b.setMoved(true);
            if (b.getCustomTitle() == null) b.setCustomTitle(InstanceCopies.kindTitleOf(b));
        }
        b.setName(target.getName());
        b.setPlaySeconds(Math.max(play, b.getPlaySeconds()));
        if (left.getPlayOwner() != null) com.gummer.launcher.util.PlayTime.moved(left, b); // 29.12.2026: чий це час
        if (counter != null) b.setPlayId(counter); // 27.12.2026: той самий лічильник, інакше сервер додав би цей час удруге
        Persistence.commit(b);
        log.info("Back to " + i.game + ": " + now.getName() + " -> " + target.getName() + ", previous " + mine.game + " spare " + mine.spare);
        return target.getName();
    }

    /** Після переходу в новій версії не грали і світів не додавали. */
    private static boolean untouched(File dir, Info since) {
        File[] w = new File(dir, "minecraft/saves").listFiles();
        if (w != null) for (File x : w) if (new File(x, "level.dat").lastModified() > since.at) return false;
        return true;
    }

    /**
     * 17.12.2026 (тест 1.46, гаммер: відновив стандартне оформлення, повернувся на попередню версію, і повернулась
     * стара іконка): іконка, фон і логотип належать збірці, а не версії гри, тож ідуть за гравцем. Попередня версія
     * отримує ті, що були в неї, щоб повернення назад теж нічого не губило.
     */
    static void swapArt(File was, File now) {
        for (String n : new String[]{InstanceArt.ICON, InstanceArt.BACKGROUND, InstanceArt.LOGO}) {
            File a = new File(was, n), b = new File(now, n), tmp = new File(now, n + ".swap");
            if (!a.exists() && !b.exists()) continue;
            try {
                if (b.exists()) Files.move(b.toPath(), tmp.toPath(), StandardCopyOption.REPLACE_EXISTING);
                if (a.exists()) Files.move(a.toPath(), b.toPath());
                if (tmp.exists()) Files.move(tmp.toPath(), a.toPath());
            } catch (IOException e) {
                log.info("Build art not carried over: " + n + ": " + e);
            }
            InstanceArt.forget(a);
            InstanceArt.forget(b);
        }
    }

    private static void aside(File from, File to) {
        for (String n : ASIDE) merge(new File(from, "minecraft/" + n), new File(to, "minecraft/" + n));
    }

    private static void merge(File from, File to) {
        if (!from.exists()) return;
        if (!to.exists()) {
            try {
                Files.move(from.toPath(), to.toPath());
            } catch (IOException e) {
                log.info("Left in the previous version: " + from + ": " + e);
            }
            return;
        }
        File[] kids = from.isDirectory() && to.isDirectory() ? from.listFiles() : null;
        if (kids != null) for (File k : kids) merge(k, new File(to, k.getName()));
    }

    // ------------------------------------------------------------------ прибирання

    /** Прибрати попередню версію (у кошик). */
    public static void discard(Instance i) throws IOException {
        drop(i.getDir());
    }

    static void drop(File dir) throws IOException {
        File prev = new File(dir, DIR);
        if (!trash(prev)) InstanceCopies.deleteQuietly(prev); // система без кошика
        if (prev.exists()) throw new IOException("Cannot delete " + prev);
        Files.deleteIfExists(new File(dir, INFO).toPath());
    }

    /**
     * 16.12.2026: у кошик (бекапи світів, «Видалити світ»); false: не вдалось. Шлях усередині довший за 259 знаків: не
     * чіпаємо зовсім, бо такі файли Windows не кладе в кошик, а мовчки стирає.
     */
    public static boolean toTrash(File f) {
        if (tooLong(f)) {
            java.util.logging.Logger.getLogger(GamePrevious.class.getName()).info("Not to the recycle bin, path too long inside: " + f);
            return false;
        }
        // 28.12.2026: завелике для кошика чи диск без кошика: Windows стерла б назавжди, а Java сказала б «успішно»
        if (!com.gummer.launcher.util.RecycleBin.fits(f, com.gummer.launcher.util.Uninstall.size(f))) {
            java.util.logging.Logger.getLogger(GamePrevious.class.getName()).info("Not to the recycle bin, no place for it there: " + f);
            return false;
        }
        return trash(f);
    }

    static boolean tooLong(File f) {
        if (f.getAbsolutePath().length() > 259) return true;
        File[] kids = f.isDirectory() ? f.listFiles() : null;
        if (kids != null) for (File k : kids) if (tooLong(k)) return true;
        return false;
    }

    static boolean trash(File f) {
        try {
            return java.awt.Desktop.isDesktopSupported()
                    && Boolean.TRUE.equals(java.awt.Desktop.class.getMethod("moveToTrash", File.class).invoke(java.awt.Desktop.getDesktop(), f));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false; // Java 8
        }
    }

    static boolean expired(Info i, long play, long now) {
        return i.spare && now - i.at > KEEP_DAYS * 24L * 3600 * 1000 && play - i.play >= PLAYED_SECONDS;
    }

    /** На старті, у фоні: копії, старші за {@link #KEEP_DAYS} днів, якщо в нову версію справді грають. */
    public static void purge(Launcher launcher) {
        List<Instance> list = new ArrayList<Instance>();
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) if (i.isLocal()) list.add(i);
        }
        for (Instance i : list) {
            Info p = of(i);
            if (p == null || !expired(p, i.getPlaySeconds(), System.currentTimeMillis()) || read(new File(i.peekDir(), DIR)) != null) continue;
            try {
                discard(i);
                log.info("Previous version " + p.game + " of " + i.getName() + " moved to the recycle bin after " + KEEP_DAYS + " days");
            } catch (IOException | RuntimeException e) {
                log.info("Previous version of " + i.getName() + " not removed: " + e);
            }
        }
    }
}
