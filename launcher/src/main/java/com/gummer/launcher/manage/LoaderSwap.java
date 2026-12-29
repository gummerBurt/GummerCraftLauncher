/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Logger;

/**
 * 1.36.1 (19.11.2026, власник: «Шукати відповідники модів з неофордж в форджі та заміняти їх»): мод не під завантажувач
 * збірки (NeoForge-мод у Forge-збірці, Fabric-мод у Forge і навпаки) замінюється версією того самого проекту на Modrinth
 * під завантажувач і версію гри збірки. Проект шукається за sha1 файлу, а якщо файлу на Modrinth немає, за id мода
 * ({@link DepFetch#slugOf}). Стабільна версія має перевагу над бетою. Ставиться як оновлення мода ({@link ModUpdates#apply}):
 * sha512, старий файл прибирається, обов'язкові залежності докачуються. Не знайшлось: старий файл лишається як є
 * (перевірка після цього запропонує його вимкнути).
 */
final class LoaderSwap {

    private static final Logger log = Logger.getLogger(LoaderSwap.class.getName());
    private static final String API = "https://api.modrinth.com/v2/";

    private LoaderSwap() {
    }

    /** @return новий файл або null (заміни немає чи не вдалось). */
    static File replace(Instance instance, File jar, ModInfo mi, List<String> missing) throws InterruptedException {
        String game = ModrinthBrowse.gameVersionOf(instance);
        String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        if (game == null || loaders == null || loaders.length == 0 || jar == null || !jar.isFile()) return null;
        if (!ModLock.allow(jar)) return null;
        String project = null;
        try {
            project = ModrinthBrowse.getJson(API + "version_file/" + ModrinthBrowse.sha(jar, "SHA-1") + "?algorithm=sha1")
                    .path("project_id").asText(null);
        } catch (IOException e) {
            // файлу на Modrinth немає: шукаємо за id мода
        }
        if (project == null && mi != null && mi.id != null) {
            String slug = DepFetch.slugOf(mi.id);
            if (slug != null) {
                try {
                    JsonNode p = ModrinthBrowse.getJson(API + "project/" + slug);
                    if ("mod".equals(p.path("project_type").asText("mod"))) project = p.path("id").asText(null);
                } catch (IOException e) {
                    // і за id немає
                }
            }
        }
        if (project == null) {
            log.info("Loader swap: " + jar.getName() + " is not on Modrinth");
            return fromCurse(jar, mi, game, loaders, missing);
        }
        try {
            StringBuilder l = new StringBuilder("[");
            for (int i = 0; i < loaders.length; i++) l.append(i > 0 ? "," : "").append('"').append(loaders[i]).append('"');
            JsonNode versions = ModrinthBrowse.getJson(API + "project/" + project + "/version?game_versions="
                    + ModrinthBrowse.enc("[\"" + game + "\"]") + "&loaders=" + ModrinthBrowse.enc(l.append(']').toString()));
            JsonNode chosen = null;
            for (JsonNode v : versions) { // від найновішої: перша стабільна, інакше найновіша будь-яка
                if (chosen == null) chosen = v;
                if ("release".equals(v.path("version_type").asText(""))) {
                    chosen = v;
                    break;
                }
            }
            if (chosen == null) {
                log.info("Loader swap: no " + Arrays.toString(loaders) + " " + game + " version of " + project + " (" + jar.getName() + ")");
                return fromCurse(jar, mi, game, loaders, missing);
            }
            JsonNode primary = SourcesJar.mainFile(chosen);
            if (primary == null) return fromCurse(jar, mi, game, loaders, missing);
            // 12.12.2026 (тікети #375-#377): Modrinth дав для цієї збірки той самий файл, що вже стоїть. Раніше він
            // «встановлювався» заново, помічник писав «встановлено версію під цю збірку», а проблема лишалась
            String same = primary.path("hashes").path("sha1").asText("");
            if (!same.isEmpty() && same.equalsIgnoreCase(ModrinthBrowse.sha(jar, "SHA-1"))) {
                log.info("Loader swap: " + jar.getName() + " is already the " + game + " version on Modrinth, asking CurseForge");
                return fromCurse(jar, mi, game, loaders, missing); // 29.12.2026: там може бути інший файл
            }
            ModUpdates.Update u = new ModUpdates.Update(jar, project, chosen.path("version_number").asText("?"), chosen,
                    primary, mi != null && mi.version != null ? mi.version : "?", "");
            File out = ModUpdates.apply(u, game, loaders, missing, null);
            log.info("Loader swap: " + jar.getName() + " -> " + out.getName());
            return out;
        } catch (IOException e) {
            // 20.12.2026: Modrinth не відповів чи файл не скачався: це ще не «заміни немає». 29.12.2026: і коли версія з
            // Modrinth вимагає новіший модлоадер або її не приймають моди збірки
            log.info("Loader swap from Modrinth failed for " + jar.getName() + ", trying CurseForge: " + e);
            return jar.isFile() ? fromCurse(jar, mi, game, loaders, missing) : null;
        }
    }

    /**
     * 26.11.2026 (власник: «шукати і на Modrinth, і на CurseForge»): на Modrinth заміни немає, тож той самий мод з
     * CurseForge: за fingerprint файлу (той самий проєкт), інакше за назвою мода ({@link ModSources}). Старий файл на час
     * встановлення відкладається (інакше «мод з таким id уже є» лишив би його), потім іде у сховище відкату.
     */
    private static File fromCurse(File jar, ModInfo mi, String game, String[] loaders, List<String> missing) throws InterruptedException {
        com.skcraft.launcher.Launcher l = com.gummer.launcher.curseforge.CurseBrowse.shared();
        if (l == null) return null;
        ModrinthBrowse.Hit hit = null;
        try {
            long fp = com.gummer.launcher.curseforge.CurseForge.fingerprint(jar);
            int[] m = com.gummer.launcher.curseforge.CurseForge.matchFingerprints(l, java.util.Collections.singletonList(fp)).get(fp);
            if (m != null && m[1] > 0) {
                hit = new ModrinthBrowse.Hit();
                hit.id = com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX + m[1];
                hit.title = mi != null && mi.name != null ? mi.name : jar.getName();
                if (com.gummer.launcher.curseforge.CurseBrowse.fileChoices(l, ModrinthBrowse.Kind.MOD, hit, game, loaders).isEmpty()) hit = null;
            }
        } catch (IOException e) {
            log.info("Loader swap: CurseForge fingerprint lookup failed for " + jar.getName() + ": " + e.getMessage());
        }
        if (hit == null && mi != null && mi.name != null && !mi.name.trim().isEmpty()) {
            ModSources.Found f = ModSources.find("cf:" + mi.name, ModrinthBrowse.Kind.MOD, game, loaders);
            if (f != null) hit = f.hit;
        }
        if (hit == null) {
            log.info("Loader swap: " + jar.getName() + " is not on CurseForge for " + game + " " + Arrays.toString(loaders) + " either");
            return null;
        }
        File dir = jar.getParentFile();
        File aside = new File(dir, "." + jar.getName() + ".swapping");
        if (!jar.renameTo(aside)) return null;
        String name = null;
        boolean finished = false;
        try {
            // найновіша, що йде під збірку; за назвою не знайшлось (на CurseForge вона інша): найновіша за номером мода
            name = CurseFit.install(hit, game, loaders, dir, null, missing);
            if (name == null) {
                name = com.gummer.launcher.curseforge.CurseBrowse.installFile(l, ModrinthBrowse.Kind.MOD, hit, game, loaders, dir, null, missing, null);
                LoaderVersion have = LoaderVersion.ofModsDir(dir);
                File got = new File(dir, name);
                if (have != null && got.isFile() && !have.fits(ModInfo.of(got), dir)) {
                    log.info("Loader swap: " + name + " from CurseForge needs a newer loader");
                    java.nio.file.Files.delete(got.toPath());
                    name = null;
                }
            }
            finished = true;
        } catch (IOException e) {
            log.info("Loader swap from CurseForge failed for " + jar.getName() + ": " + e.getMessage());
            finished = true;
        } finally {
            // «Скасувати» посеред завантаження: старий мод на місце, інакше він зник би зі збірки
            if (!finished && !jar.exists() && !aside.renameTo(jar)) log.warning("Loader swap: could not put back " + jar.getName());
        }
        if (jar.exists()) return sameName(aside, jar, mi, hit.id);
        if (!aside.renameTo(jar)) log.warning("Loader swap: could not put back " + jar.getName());
        if (name == null || !new File(dir, name).isFile()) return null;
        try {
            ModRollback.replace(jar, new File(dir, name), mi != null && mi.version != null ? mi.version : "?", hit.id);
        } catch (IOException e) {
            log.info("Loader swap: " + jar.getName() + " is in use: " + e);
            return null;
        }
        log.info("Loader swap: " + jar.getName() + " -> " + name + " (CurseForge)");
        return new File(dir, name);
    }

    /** Новий файл зветься так само, як старий ({@code aside}): той самий вміст це не заміна, інший стає на його місце. */
    private static File sameName(File aside, File jar, ModInfo mi, String project) {
        File fresh = new File(jar.getParentFile(), "." + jar.getName() + ".fresh");
        try {
            boolean same = ModrinthBrowse.sha(aside, "SHA-1").equalsIgnoreCase(ModrinthBrowse.sha(jar, "SHA-1"));
            com.skcraft.launcher.install.FileMover.move(jar, fresh);
            com.skcraft.launcher.install.FileMover.move(aside, jar);
            if (same) return null;
            ModRollback.keep(jar, jar.getName(), mi != null && mi.version != null ? mi.version : "?", project);
            com.skcraft.launcher.install.FileMover.move(fresh, jar);
            log.info("Loader swap: " + jar.getName() + " replaced with the CurseForge file of the same name");
            return jar;
        } catch (IOException e) {
            log.warning("Loader swap: " + jar.getName() + " is in use: " + e);
            return null;
        } finally {
            if (fresh.exists() && !fresh.delete()) fresh.deleteOnExit();
        }
    }
}
