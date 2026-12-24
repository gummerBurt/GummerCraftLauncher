package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.gummer.launcher.crash.CrashAnalyzer;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 24.12.2026 (тікет #626): у збірку на 26.4.1 перенесли моди з 26.3. «Полагодити» замінило ті, що самі пишуть «лише 26.3»,
 * а {@code mcwifipnp-2.1.4-26.3-fabric.jar} пише «від 26.3 до 27», і його залишило, хоча версія для 26.4.1 була. Світ
 * через нього завантажувався без кінця. Тому, коли в збірці знайдено моди не для цієї гри, разом з ними оновлюються і
 * решта модів, зроблених для іншої версії, якщо для цієї вже є своя (Modrinth, потім CurseForge). Немає: мод не чіпаємо.
 */
final class StaleMods {
    private static final Logger log = Logger.getLogger(StaleMods.class.getName());

    private StaleMods() {
    }

    /** Мод зроблено для іншої версії гри: за сторінкою файла на Modrinth, а без неї за назвою файла чи версією мода. */
    static boolean stale(String fileName, String version, String game, JsonNode modrinth) {
        JsonNode games = modrinth != null ? modrinth.path("game_versions") : MissingNode.getInstance();
        if (games.isArray() && games.size() > 0) {
            for (JsonNode g : games) if (game.equals(g.asText())) return false;
            return true;
        }
        List<String> tags = new ArrayList<String>(CrashAnalyzer.fileGameTags(fileName));
        String own = CrashAnalyzer.mcTag(version);
        if (own != null) tags.add(own);
        int[] g = McRange.parse(game);
        boolean other = false;
        for (String tag : tags) {
            int[] t = McRange.parse(tag);
            if (g == null || t == null || t.length < 2 || g.length < 2) continue;
            if (t[0] == g[0] && t[1] == g[1]) return false; // мод для 26.4 іде і на 26.4.1
            // «spawnermod-1.3.1.jar»: це версія самого мода, а не гри
            if (t[0] == g[0] && (t[0] > 1 || t[1] >= 12)) other = true;
        }
        return other;
    }

    /** Назви оновлених модів. Лише коли перевірка вже знайшла мод не для цієї гри. Мережа: не з потоку інтерфейсу. */
    static List<String> fix(Instance instance, List<PreLaunchCheck.Issue> issues, List<String> missing, Consumer<String> say)
            throws InterruptedException {
        List<String> done = new ArrayList<String>();
        boolean moved = false;
        Set<File> known = new HashSet<File>();
        for (PreLaunchCheck.Issue is : issues) {
            if (is.kind != PreLaunchCheck.Kind.WRONG_GAME) continue;
            moved = true;
            for (InstanceMods.Mod m : is.disable) known.add(m.file);
        }
        String game = ModrinthBrowse.gameVersionOf(instance);
        String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        if (!moved || game == null || loaders == null || loaders.length == 0) return done;

        Map<String, File> byHash = new HashMap<String, File>();
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (!m.enabled || m.locked || known.contains(m.file) || !m.file.isFile() || !ModLock.allow(m.file)) continue;
            try {
                byHash.put(ModSides.sha1Cached(m.file), m.file);
            } catch (IOException e) {
                // файл зник чи зайнятий
            }
        }
        if (byHash.isEmpty()) return done;
        JsonNode pages = MissingNode.getInstance();
        try {
            Map<String, Object> body = new HashMap<String, Object>();
            body.put("hashes", new ArrayList<String>(byHash.keySet()));
            body.put("algorithm", "sha1");
            pages = ModUpdates.post("version_files", body);
        } catch (IOException e) {
            log.info("Stale mods: Modrinth is unavailable, file names only: " + e);
        }
        List<File> old = new ArrayList<File>();
        for (Map.Entry<String, File> e : byHash.entrySet()) {
            if (stale(e.getValue().getName(), ModInfo.of(e.getValue()).version, game, pages.path(e.getKey()))) old.add(e.getValue());
        }
        if (old.isEmpty()) return done;
        for (ModUpdates.Update u : ModUpdates.check(old, game, loaders).values()) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            ModInfo mi = ModInfo.of(u.file);
            String name = mi.name != null ? mi.name : u.file.getName();
            if (say != null) say.accept(tr("helper.step.swap", name));
            try {
                File nf = ModUpdates.apply(u, game, loaders, missing, null);
                log.info("Stale mods: " + u.file.getName() + " -> " + nf.getName() + " for " + game);
                done.add(name);
            } catch (IOException e) {
                log.info("Stale mods: " + u.file.getName() + " was not updated: " + e);
            }
        }
        return done;
    }
}
