/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.schem;

import com.gummer.launcher.manage.FriendPlay;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.ModSources;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.skcraft.launcher.Instance;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 22.12.2026 (гаммер: «інші гравці одним кліком вставляти ці схематики у свої збірки (якщо в збірці немає моду для
 * схематик, щоб лаунчер автоматично його ставив, якщо такий мод є для його збірки)»): файл у теку збірки і мод, який його
 * покаже. Fabric і Quilt: Litematica; Forge і NeoForge: Forgematica, а для старих версій Litematica для Forge. Збірка вже
 * має Create (.nbt) чи WorldEdit (.schem, .schematic): нічого не додається.
 */
@Log
public final class SchemInstall {

    public static final String LITEMATICA = "litematica", FORGEMATICA = "forgematica", CREATE = "create", WORLDEDIT = "worldedit";

    /** Що буде зі збіркою. */
    public enum State {
        /** Мод, який покаже схематику, вже є. */
        READY,
        /** Лаунчер додасть мод {@link Plan#mod}. */
        ADD,
        /** Для цієї версії гри та модлоадера такого мода немає (або сайти модів не відповіли). */
        NONE,
        /** Гра без модлоадера. */
        VANILLA,
        /** Збірка ГаммерКрафту: свої моди в неї не додаються. */
        LOCKED
    }

    public static final class Plan {
        public final State state;
        /** slug мода: наявного чи того, що буде додано. */
        public final String mod;

        public Plan(State state, String mod) {
            this.state = state;
            this.mod = mod;
        }

        public boolean can() {
            return state == State.READY || state == State.ADD;
        }
    }

    /** Що зроблено. */
    public static final class Done {
        public String mod, file;
        /** Мод щойно додано. */
        public boolean added;
        /** Файл підготовлено для старшої версії гри ({@link #accepts}). */
        public boolean older;
        /** Блоки схематики, яких у версії гри цієї збірки немає. */
        public Set<String> absent = new TreeSet<String>();
    }

    // ------------------------------------------------------------------ версія формату .litematic

    /**
     * 22.12.2026 (гаммер: «схематики ж і по версіях відрізняються, так? Але я міняв в .db файлі одну цифру і схематика з
     * невірної версії ставала вірно»): Litematica відмовляється від файлу, чия {@code Version} більша за її власну
     * («unsupported schematic version»), хоча самі блоки записано так само. Найбільша, яку відкриє Litematica (і Forgematica)
     * для гри {@code game}: за кодом гілок обох авторів на GitHub 22.12.2026.
     */
    static int accepts(String game) {
        if (game == null) return 7;
        if (!SchemFiles.newer(game, "1.12.2")) return 4;
        if (SchemFiles.newer("1.18", game)) return 5;
        return SchemFiles.newer("1.20.5", game) ? 6 : 7;
    }

    /** Копія {@code from} у {@code to} з версією формату не вищою за {@code max}; решта байтів та сама. false: міняти нічого. */
    static boolean adapt(File from, File to, int max) throws IOException {
        byte[] all;
        try (java.io.InputStream in = Files.newInputStream(from.toPath())) {
            all = Nbt.bytes(in);
        }
        int at = Nbt.intAt(all, "Version");
        if (at < 0) return false;
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(all);
        // від 1.13 назви блоків інші, ніж у 1.12.2: там підміна цифри дала б порожню споруду
        if (b.getInt(at) <= max || max < 5) return false;
        b.putInt(at, max);
        try (java.io.OutputStream o = new java.util.zip.GZIPOutputStream(Files.newOutputStream(to.toPath()))) {
            o.write(all);
        }
        return true;
    }

    /** Схематики збірки, які її Litematica не відкриє: збережені в новішій версії гри. Читає файли: не в потоці інтерфейсу. */
    public static List<File> tooNew(Instance in) {
        List<File> out = new ArrayList<File>();
        int max = accepts(ModrinthBrowse.gameVersionOf(in));
        if (max < 5 || max >= 7) return out;
        for (File f : SchemFiles.mine(in)) {
            if (!f.getName().toLowerCase(java.util.Locale.ROOT).endsWith("." + Schem.LITEMATIC) || f.length() > Schem.MAX_BYTES * 3) continue;
            try (java.io.InputStream s = Files.newInputStream(f.toPath())) {
                byte[] all = Nbt.bytes(s);
                int at = Nbt.intAt(all, "Version");
                if (at >= 0 && java.nio.ByteBuffer.wrap(all).getInt(at) > max) out.add(f);
            } catch (IOException e) {
                log.info("Schematic " + f.getName() + " not checked: " + e.getMessage());
            }
        }
        return out;
    }

    /** Підготувати {@link #tooNew} для версії гри збірки, на місці; повертає, скільки вдалось. */
    public static int prepare(Instance in) throws IOException {
        int n = 0, max = accepts(ModrinthBrowse.gameVersionOf(in));
        for (File f : tooNew(in)) {
            File t = new File(f.getParentFile(), f.getName() + ".tmp");
            try {
                if (!adapt(f, t, max)) continue;
                Files.move(t.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
                n++;
            } finally {
                t.delete();
            }
        }
        return n;
    }

    private SchemInstall() {
    }

    /** Назва мода для людей. */
    public static String title(String mod) {
        return LITEMATICA.equals(mod) ? "Litematica" : FORGEMATICA.equals(mod) ? "Forgematica" : CREATE.equals(mod) ? "Create" : WORLDEDIT.equals(mod) ? "WorldEdit" : mod;
    }

    /** Мод зі встановлених ({@code ids}), який відкриє файл цього формату, або null. */
    static String present(Set<String> ids, String format) {
        // litematica-printer і подібні додатки самі схематику не показують, тож id збігається повністю
        if (ids.contains(LITEMATICA)) return LITEMATICA;
        if (ids.contains(FORGEMATICA)) return FORGEMATICA;
        if (Schem.STRUCTURE.equals(format) && ids.contains(CREATE)) return CREATE;
        if ((Schem.SPONGE.equals(format) || Schem.OLD.equals(format)) && ids.contains(WORLDEDIT)) return WORLDEDIT;
        return null;
    }

    /** Моди, які пробувати додати, за порядком. */
    static List<String> candidates(String[] loaders) {
        if (loaders == null || loaders.length == 0) return new ArrayList<String>();
        return "fabric".equals(loaders[0]) || "quilt".equals(loaders[0]) ? Arrays.asList(LITEMATICA) : Arrays.asList(FORGEMATICA, LITEMATICA);
    }

    /**
     * 22.12.2026 (гаммер: «усім збіркам для яких схематика мала б спрацювати додай в "керування збіркою" ... розділ»): чи
     * буває мод для схематик під цю версію гри та модлоадер. Без мережі, за версіями Litematica і Forgematica на Modrinth
     * (22.12.2026); чи він справді є саме зараз, скаже {@link #plan}.
     */
    public static boolean works(Instance in) {
        if (FriendPlay.availability(in) != FriendPlay.Availability.OK) return false;
        String[] l = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
        return works(l == null || l.length == 0 ? "" : l[0], ModrinthBrowse.gameVersionOf(in));
    }

    static boolean works(String loader, String game) {
        if (game == null) return false;
        if ("fabric".equals(loader) || "quilt".equals(loader)) return !SchemFiles.newer("1.14", game);
        if ("neoforge".equals(loader)) return !SchemFiles.newer("1.20.1", game);
        return "forge".equals(loader) && (game.equals("1.12.2") || !SchemFiles.newer("1.16.4", game) && !SchemFiles.newer(game, "1.20.1"));
    }

    /** Читає моди збірки і питає сайти модів: не в потоці інтерфейсу. */
    public static Plan plan(Instance in, String format) throws InterruptedException {
        String have = present(FriendPlay.installedIds(in), format);
        if (have != null) return new Plan(State.READY, have);
        FriendPlay.Availability a = FriendPlay.availability(in);
        if (a == FriendPlay.Availability.VANILLA) return new Plan(State.VANILLA, null);
        if (a != FriendPlay.Availability.OK) return new Plan(State.LOCKED, null);
        String game = ModrinthBrowse.gameVersionOf(in);
        String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
        for (String slug : candidates(loaders)) if (ModSources.find(slug, ModrinthBrowse.Kind.MOD, game, loaders) != null) return new Plan(State.ADD, slug);
        return new Plan(State.NONE, null);
    }

    /**
     * Додати схематику {@code file} (вже перевірену {@link Schem#read}) у збірку під назвою {@code title}. {@code pub}: номер
     * публікації; додана раніше замінюється новою версією. Не в потоці інтерфейсу.
     */
    public static Done install(com.skcraft.launcher.Launcher l, Instance in, File file, Schem s, String title, String pub) throws IOException, InterruptedException {
        String format = s.format;
        Done d = mod(in, format);
        int max = accepts(ModrinthBrowse.gameVersionOf(in));
        File ready = Schem.LITEMATIC.equals(format) && s.fileVersion > max ? new File(file.getPath() + ".old") : null;
        try {
            if (ready != null && adapt(file, ready, max)) {
                file = ready;
                d.older = true;
            }
            put(in, file, format, title, pub, d);
        } finally {
            if (ready != null) ready.delete();
        }
        d.absent = SchemFiles.absent(l, s, in);
        return d;
    }

    private static void put(Instance in, File file, String format, String title, String pub, Done d) throws IOException {
        File dir = dir(in, d.mod);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        Map<String, String> was = SchemFiles.added(in);
        String old = was.get(pub);
        File to = old != null && old.endsWith("." + format) && new File(dir, old).isFile() ? new File(dir, old) : free(dir, safe(title), format, file);
        Files.copy(file.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        SchemFiles.remember(in, pub, to.getName());
        d.file = to.getName();
    }

    /** Тека схематик, яку читає {@code mod} ({@code null}: звичайна). */
    public static File dir(Instance in, String mod) {
        return new File(in.getContentDir(), WORLDEDIT.equals(mod) ? "config/worldedit/schematics" : "schematics");
    }

    /** Мод, який покаже схематику формату {@code format}: наявний або щойно доданий. Не в потоці інтерфейсу. */
    public static Done mod(Instance in, String format) throws IOException, InterruptedException {
        Done d = new Done();
        d.mod = present(FriendPlay.installedIds(in), format);
        if (d.mod == null) {
            if (FriendPlay.availability(in) != FriendPlay.Availability.OK) throw new IOException("mods are locked here");
            String game = ModrinthBrowse.gameVersionOf(in);
            String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
            File mods = InstanceMods.modsDir(in);
            mods.mkdirs();
            FriendPlay.Result r = new FriendPlay.Result();
            for (String slug : candidates(loaders)) {
                if (FriendPlay.installOne(slug, game, loaders, mods, r) == null) continue;
                d.mod = slug;
                d.added = true;
                break;
            }
            com.gummer.launcher.manage.PreLaunchCheck.dropFabricApi(in);
            log.info("Schematic mod for " + in.getName() + ": " + d.mod + ", files " + r.installedFiles + ", notes " + r.notes);
            if (d.mod == null) throw new NoMod(r.notes.isEmpty() ? "" : String.join(String.valueOf((char) 10), r.notes));
        }
        return d;
    }

    /** Мод для схематик не додався; повідомлення: чому, якщо відомо. */
    public static final class NoMod extends IOException {
        NoMod(String why) {
            super(why);
        }
    }

    /** Вільна назва файлу; той самий вміст вдруге не копіюється під іншою. */
    private static File free(File dir, String name, String ext, File same) throws IOException {
        for (int i = 1; ; i++) {
            File f = new File(dir, name + (i == 1 ? "" : " (" + i + ")") + "." + ext);
            if (!f.exists() || f.length() == same.length() && Arrays.equals(Files.readAllBytes(f.toPath()), Files.readAllBytes(same.toPath()))) return f;
        }
    }

    /** Назва публікації як назва файлу: без знаків, яких не дозволяє Windows. */
    static String safe(String title) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < title.length() && b.length() < 60; ) {
            int c = title.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isLetterOrDigit(c) || c == '-' || c == '_' || c == '(' || c == ')') b.appendCodePoint(c);
            else if (b.length() > 0 && b.charAt(b.length() - 1) != ' ') b.append(' ');
        }
        String s = b.toString().trim();
        return s.isEmpty() || s.matches("(?i)(con|prn|aux|nul|com[0-9]|lpt[0-9])") ? "schematic " + s : s;
    }

    /** Моди з {@code need}, яких у збірці немає: їхніх блоків у ній не буде. */
    public static Set<String> missing(Instance in, java.util.Collection<String> need) {
        Set<String> out = new TreeSet<String>(need);
        if (!out.isEmpty()) out.removeAll(FriendPlay.installedIds(in));
        return out;
    }
}
