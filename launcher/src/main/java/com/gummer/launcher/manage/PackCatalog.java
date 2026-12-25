/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.curseforge.CurseBrowse;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/**
 * 25.12.2026 (гаммер: «звідки йому знати що курсфордж?»): ресурспаки і шейдери у «Додати +», поза вікном збірки. Тут: які
 * версії гри має знайдене, у які збірки гравця воно піде і нова збірка під нього. Сам файл ставлять ті самі
 * {@link ModrinthBrowse#install} і {@link CurseBrowse#installFile}, що і вкладка «Знайти» в збірці.
 */
public final class PackCatalog {

    /** Мод, без якого шейдери на Fabric не вмикаються (id на Modrinth). */
    private static final String IRIS = "YL57xq9U";

    private PackCatalog() {
    }

    /** Версії ресурспака чи шейдера з версіями гри, від новішої. */
    public static List<ModrinthBrowse.PackVersion> versions(Launcher launcher, ModrinthBrowse.Kind kind, ModrinthBrowse.Hit hit)
            throws IOException, InterruptedException {
        return CurseBrowse.isCurseId(hit.id) ? CurseBrowse.packVersions(launcher, hit) : ModrinthBrowse.fileVersions(kind, hit.id);
    }

    /** Чи є серед версій така, що підходить цій грі. */
    public static boolean fits(List<ModrinthBrowse.PackVersion> versions, String game) {
        if (game != null) for (ModrinthBrowse.PackVersion v : versions) if (v.games.contains(game)) return true;
        return false;
    }

    /**
     * Чи приймає збірка таке взагалі: ванільна не має шейдерів (а ресурспаки лише з 1.6), StalDayZ чужих ресурспаків не
     * дозволяє.
     */
    public static boolean takes(Instance i, ModrinthBrowse.Kind kind) {
        if (!i.isLocal() || !i.isInstalled() || i.isHorizon()) return false;
        if (kind == ModrinthBrowse.Kind.SHADER) return ModrinthBrowse.shaderLoadersOf(i) != null;
        return !InstanceMods.packModsLocked(i) && hasResourcePacks(ModrinthBrowse.gameVersionOf(i));
    }

    /** Ресурспаки з'явились у 1.6; до того були текстурпаки іншого формату. */
    static boolean hasResourcePacks(String game) {
        return game != null && !game.matches("1[.][0-5]([.].*)?") && !game.matches("[abc][0-9].*");
    }

    public static File dirOf(Instance i, ModrinthBrowse.Kind kind) {
        return new File(i.getContentDir(), kind.folder);
    }

    /** Поставити у теку: Modrinth чи CurseForge, залежно від того, звідки знайдене. */
    public static String install(Launcher launcher, ModrinthBrowse.Kind kind, ModrinthBrowse.Hit hit, String game, String[] loaders, File dir)
            throws IOException, InterruptedException {
        dir.mkdirs();
        return CurseBrowse.isCurseId(hit.id) ? CurseBrowse.installFile(launcher, kind, hit, game, loaders, dir, null, null, null)
                : ModrinthBrowse.install(kind, hit, game, loaders, dir);
    }

    /** Випущені версії гри з цих версій, від новішої. */
    public static List<String> games(List<ModrinthBrowse.PackVersion> versions) {
        TreeSet<String> all = new TreeSet<String>((a, b) -> ModrinthBrowse.compareGame(b, a));
        for (ModrinthBrowse.PackVersion v : versions) for (String g : v.games) if (g != null && g.matches("[0-9]+([.][0-9]+)+")) all.add(g);
        return new ArrayList<String>(all);
    }

    /**
     * З чого зробити нову збірку: {модлоадер, версія гри}, від новішої гри. Шейдерам потрібен Iris, тож лише Fabric і
     * лише ті версії, для яких він є; ресурспаку модлоадер байдужий, тож перший, що є в лаунчері. Питає мережу.
     */
    public static List<String[]> newBuilds(Launcher launcher, ModrinthBrowse.Kind kind, List<ModrinthBrowse.PackVersion> versions)
            throws IOException, InterruptedException {
        boolean shader = kind == ModrinthBrowse.Kind.SHADER;
        List<ModrinthBrowse.PackVersion> iris = shader ? ModrinthBrowse.modVersions(IRIS) : null;
        List<String[]> out = new ArrayList<String[]>();
        for (String game : games(versions)) {
            if (shader && !ModrinthBrowse.fits(iris, game, new String[]{"fabric"}) || !shader && !hasResourcePacks(game)) continue;
            for (String loader : shader ? new String[]{"fabric"} : new String[]{"fabric", "forge", "neoforge", "quilt"}) {
                if (GameMigrate.baseOf(launcher, loader, game) == null) continue;
                out.add(new String[]{loader, game});
                break;
            }
        }
        return out;
    }

    /** Чиста копія розділу під нову збірку; далі {@link #fill}. */
    public static InstanceCopies.Copier copier(Launcher launcher, String[] build, String title) {
        return new InstanceCopies.Copier(launcher, GameMigrate.baseOf(launcher, build[0], build[1]), title,
                java.util.EnumSet.noneOf(InstanceCopies.Part.class));
    }

    /** Покласти знайдене в нову збірку {@code name}; шейдеру ще Iris з усім, що він вимагає. Не вийшло: збірки немає. */
    public static void fill(Launcher launcher, String name, String[] build, ModrinthBrowse.Kind kind, ModrinthBrowse.Hit hit)
            throws IOException, InterruptedException {
        File dir = new File(launcher.getInstancesDir(), name), content = new File(dir, "minecraft");
        boolean ok = false;
        try {
            boolean shader = kind == ModrinthBrowse.Kind.SHADER;
            install(launcher, kind, hit, build[1], shader ? new String[]{"iris"} : null, new File(content, kind.folder));
            if (shader) {
                ModrinthBrowse.Hit iris = new ModrinthBrowse.Hit();
                iris.id = IRIS;
                iris.slug = "iris";
                iris.title = "Iris";
                File mods = new File(content, "mods");
                mods.mkdirs();
                ModrinthBrowse.install(ModrinthBrowse.Kind.MOD, iris, build[1], new String[]{build[0]}, mods);
            }
            ok = true;
        } finally {
            if (!ok) InstanceCopies.deleteQuietly(dir);
        }
    }
}
