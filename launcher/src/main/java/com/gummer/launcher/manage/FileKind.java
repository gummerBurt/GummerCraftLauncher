/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.schem.Schem;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 29.12.2026 (гаммер: «1 топ»): що за файл перетягнули в лаунчер. Визначає вміст, а не назва: у {@code .zip} буває і
 * світ, і ресурспак, і шейдери, і ціла збірка.
 */
public enum FileKind {
    PACK, WORLD, MOD, RESOURCEPACK, SHADER, SCHEM, UNKNOWN;

    /** Чи може лаунчер узагалі щось зробити з таким файлом: лише за назвою, без читання (поки файл тягнуть над вікном). */
    public static boolean maybe(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (n.endsWith(".zip") || n.endsWith(".jar") || n.endsWith(".mrpack") || n.endsWith(".mcworld") || n.endsWith(".litemod")) return true;
        return Schem.isFile(n) || f.isDirectory();
    }

    /** Читає архів чи теку: не в потоці інтерфейсу. */
    public static FileKind of(File f) {
        if (f.isDirectory()) return ofDir(f);
        String n = f.getName().toLowerCase(Locale.ROOT);
        if (Schem.isFile(n)) return SCHEM;
        if (n.endsWith(".mrpack")) return PACK;
        if (n.endsWith(".mcworld")) return WORLD;
        if (n.endsWith(".jar") || n.endsWith(".litemod")) return MOD;
        if (!n.endsWith(".zip")) return UNKNOWN;
        try (ZipFile z = WorldImport.open(f)) {
            Set<String> names = new HashSet<String>();
            for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) names.add(WorldImport.norm(e.nextElement().getName()));
            return ofNames(names);
        } catch (IOException | RuntimeException e) {
            return UNKNOWN;
        }
    }

    private static FileKind ofDir(File d) {
        if (new File(d, "level.dat").isFile()) return WORLD;
        if (new File(d, "shaders").isDirectory()) return SHADER;
        if (new File(d, "pack.mcmeta").isFile() && new File(d, "assets").isDirectory()) return RESOURCEPACK;
        return UNKNOWN;
    }

    static FileKind ofNames(Set<String> names) {
        Set<String> top = new HashSet<String>();
        String root = null; // єдина тека в корені: увесь вміст лежить у ній
        boolean one = true, level = false;
        int mods = 0;
        for (String n : names) {
            int cut = n.indexOf('/');
            String head = cut < 0 ? n : n.substring(0, cut);
            top.add(cut < 0 ? n : head + "/");
            if (cut < 0) one = false;
            else if (root == null) root = head;
            else if (!root.equals(head)) one = false;
            if (n.equals("level.dat") || n.endsWith("/level.dat")) level = true;
            if (n.endsWith(".jar") && n.matches("(?:[^/]+/){0,2}mods/[^/]+")) mods++;
        }
        String in = one && root != null ? root + "/" : "";
        if (names.contains("modrinth.index.json")) return PACK;
        for (String x : new String[]{"mmc-pack.json", "minecraftinstance.json", "instance.cfg"}) if (names.contains(x) || names.contains(in + x)) return PACK;
        if (names.contains("fabric.mod.json") || names.contains("quilt.mod.json") || names.contains("mcmod.info")
                || names.contains("META-INF/mods.toml") || names.contains("META-INF/neoforge.mods.toml")) return MOD;
        if (names.contains("manifest.json") && !names.contains("pack.mcmeta") && !level) return PACK; // CurseForge
        if (mods > 0) return PACK;
        if (level) return WORLD;
        if (top.contains("shaders/") || starts(names, in + "shaders/")) return SHADER;
        if (top.contains("assets/")) return RESOURCEPACK;
        return UNKNOWN;
    }

    private static boolean starts(Set<String> names, String with) {
        for (String n : names) if (n.startsWith(with)) return true;
        return false;
    }

    // ------------------------------------------------------------------ чи підходить збірці

    /** OK: можна класти. GAME: мод зроблено для іншої версії гри (можна, з попередженням). Решта: не запрацює. */
    public enum Fit {
        OK, GAME, LOADER, VANILLA, LOCKED;

        public boolean can() {
            return this == OK || this == GAME;
        }
    }

    /** Читає файл і моди збірки: не в потоці інтерфейсу. */
    public Fit fit(File f, Instance in) {
        if (this == PACK || this == WORLD || this == UNKNOWN) return Fit.OK;
        if (this == SCHEM) return Fit.OK;
        if (InstanceMods.packModsLocked(in) && this != SHADER) return Fit.LOCKED;
        if (this == RESOURCEPACK) return Fit.OK;
        if (this == SHADER) return ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.SHADER, in) == null ? Fit.VANILLA : Fit.OK;
        String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
        if (loaders == null) return in.isVanillaLike() ? Fit.VANILLA : Fit.LOCKED;
        ModInfo mi = ModInfo.of(f);
        String game = ModrinthBrowse.gameVersionOf(in);
        Fit fit = fit(mi, loaders, game);
        if (fit == Fit.LOADER && mi.loaders.contains("fabric")) { // Sinytra Connector запускає моди Fabric на Forge
            Set<String> ids = FriendPlay.installedIds(in);
            if (ids.contains("connector") || ids.contains("connectormod")) return Fit.OK;
        }
        return fit;
    }

    static Fit fit(ModInfo mi, String[] loaders, String game) {
        if (mi.loaders.isEmpty()) return Fit.OK; // не знаємо, і не заважаємо
        String use = null;
        for (String l : loaders) if (use == null && mi.loaders.contains(l)) use = l;
        // NeoForge для 1.20.1 приймає моди Forge
        if (use == null && "neoforge".equals(loaders[0]) && "1.20.1".equals(game) && mi.loaders.contains("forge")) use = "forge";
        if (use == null) return Fit.LOADER;
        return game != null && (ModNeeds.wrongEra(mi, use, game) || Boolean.FALSE.equals(LauncherImport.acceptsGame(mi, use, game))) ? Fit.GAME : Fit.OK;
    }

    /** Тека збірки для такого файлу. */
    public File dir(Instance in) {
        if (this == MOD) return InstanceMods.modsDir(in);
        return new File(in.getContentDir(), this == SHADER ? "shaderpacks" : "resourcepacks");
    }
}
