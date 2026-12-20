package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Logger;

/**
 * 15.12.2026 (гаммер: «Не хочеш всі набори переглянути на такі помилки?»): чи не зламав збірку мод, який лаунчер щойно
 * поставив сам («Набори модів», «ФПС»). Порівнюються проблеми до і після, знайдені тими самими перевірками, що і перед
 * запуском ({@link PreLaunchCheck}, {@link ModVersionFix}). Те, що було не так і раніше, набору не стосується. Дані про
 * залежності на Modrinth і CurseForge бувають неповні (Inventory Profiles Next без Kotlin, AmbientSounds без
 * CreativeCore), а тут читається опис із самого jar.
 */
final class SetCheck {

    private static final Logger log = Logger.getLogger(SetCheck.class.getName());
    /** Докачана бібліотека може сама чогось вимагати. */
    private static final int ROUNDS = 3;

    private SetCheck() {
    }

    static Set<String> problems(Instance instance) {
        Set<String> out = new LinkedHashSet<String>();
        try {
            for (PreLaunchCheck.Issue i : PreLaunchCheck.find(instance)) out.add(key(i));
            for (ModVersionFix.Problem p : ModVersionFix.find(instance)) out.add(p.toString());
        } catch (RuntimeException e) {
            log.info("Mod set check failed: " + e);
        }
        return out;
    }

    private static String key(PreLaunchCheck.Issue i) {
        return i.kind + " " + i.mod + ": " + i.detail;
    }

    /**
     * Докачати, чого бракує щойно поставленим модам. {@code titles} (можна null) отримує докачане.
     *
     * @return нова проблема, яку не вдалось прибрати, або null
     */
    static String settle(Instance instance, Set<String> before, List<String> titles) throws InterruptedException {
        for (int round = 0; ; round++) {
            List<PreLaunchCheck.Issue> missing = new ArrayList<PreLaunchCheck.Issue>();
            try {
                for (PreLaunchCheck.Issue i : PreLaunchCheck.find(instance)) {
                    if (before.contains(key(i))) continue;
                    if (i.fabricApi) continue; // 19.12.2026 (#508): другий Fabric API вимкне ModSets, коли група встановиться
                    if (i.kind != PreLaunchCheck.Kind.MISSING) return key(i);
                    missing.add(i);
                }
            } catch (RuntimeException e) {
                log.info("Mod set check failed: " + e);
                return null;
            }
            if (missing.isEmpty()) break;
            if (round >= ROUNDS) return key(missing.get(0));
            boolean got = false;
            for (PreLaunchCheck.Issue i : missing) {
                File jar = i.disable.isEmpty() ? null : i.disable.get(0).file;
                for (String id : i.detail.split(",\\s*")) {
                    List<String> names = DepFetch.fetch(instance, jar, Collections.singletonList(id), null);
                    got |= !names.isEmpty();
                    if (titles != null) titles.addAll(names);
                }
            }
            if (!got) return key(missing.get(0));
        }
        for (ModVersionFix.Problem p : ModVersionFix.find(instance)) if (!before.contains(p.toString())) return p.toString();
        return null;
    }
}
