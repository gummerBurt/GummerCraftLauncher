/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 26.12.2026 (гаммер: «це мастхев», тікети #521, #557): обов'язкові моди, яких немає в самому модпаку, докачуються одразу
 * після його встановлення чи оновлення. На Modrinth модпак не може містити мод, який є лише на CurseForge (найчастіше FTB
 * Quests), і раніше гравець дізнавався про це з вікна перед першим запуском. Перевірка і докачування ті самі, що за
 * кнопкою «Докачати та запустити» ({@link PreLaunchCheck}, {@link DepFetch}).
 * <p>
 * Чого не знайшлось, лишається тому вікну. Мод, який лежить у збірці вимкненим, не вмикається: так вирішив автор або
 * гравець. Встановлення через цей крок ніколи не падає.
 */
public final class PackDeps {

    private static final Logger log = Logger.getLogger(PackDeps.class.getName());
    /** Докачаному моду теж може чогось бракувати. */
    private static final int ROUNDS = 3;

    /** Звідки береться те, чого бракує (у тестах без мережі). */
    interface Source {
        void fetch(Instance instance, File mod, List<String> ids) throws InterruptedException;
    }

    private PackDeps() {
    }

    /**
     * Перед оновленням: проблеми, які гравець створив чи прийняв сам (видаляв моди у «Моди збірки» або вибрав «Запустити
     * як є»). Їх {@link #fill} не чіпає, інакше оновлення повертало б видалене.
     */
    public static Set<String> chosen(Instance instance) {
        Set<String> all = new HashSet<String>(), missing = new HashSet<String>();
        try {
            for (PreLaunchCheck.Issue is : PreLaunchCheck.find(instance)) {
                all.add(HelperSeen.key(is));
                if (is.kind == PreLaunchCheck.Kind.MISSING) missing.add(HelperSeen.key(is));
            }
            if (!BuildDoctor.removedByPlayer(instance).isEmpty() || HelperSeen.accepted(instance, all)) return missing;
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Modpack check before the update failed", e);
        }
        return new HashSet<String>();
    }

    /**
     * Докачати обов'язкові моди, яких бракує збірці. Не з потоку інтерфейсу.
     *
     * @param skip те, що повернув {@link #chosen} (після встановлення порожньо)
     * @param say  рядок стану для вікна
     * @return назви нових файлів у теці модів
     */
    public static List<String> fill(Instance instance, Set<String> skip, Consumer<String> say) throws InterruptedException {
        return fill(instance, skip, say, (i, mod, ids) -> DepFetch.fetch(i, mod, ids, null));
    }

    static List<String> fill(Instance instance, Set<String> skip, Consumer<String> say, Source from) throws InterruptedException {
        List<String> added = new ArrayList<String>();
        File dir = InstanceMods.modsDir(instance);
        if (!dir.isDirectory()) return added;
        Set<String> was = names(dir);
        try {
            say.accept(SharedLocale.tr("mrpack.status.deps"));
            List<PreLaunchCheck.Issue> issues = PreLaunchCheck.find(instance);
            Set<String> old = new HashSet<String>(), tried = new HashSet<String>(skip);
            for (PreLaunchCheck.Issue is : issues) old.add(HelperSeen.key(is));
            for (int round = 0; round < ROUNDS; round++) {
                Set<String> before = names(dir);
                for (PreLaunchCheck.Issue is : issues) {
                    if (is.kind != PreLaunchCheck.Kind.MISSING || is.disable.isEmpty() || !is.enable.isEmpty()) continue;
                    if (!tried.add(HelperSeen.key(is))) continue;
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    say.accept(SharedLocale.tr("helper.step.deps", is.mod));
                    from.fetch(instance, is.disable.get(0).file, Arrays.asList(is.detail.split(",\\s*")));
                }
                if (names(dir).equals(before)) break;
                issues = PreLaunchCheck.find(instance);
            }
            dropClashing(instance, dir, was, old);
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Could not check which mods the modpack lacks", e);
        }
        for (String n : names(dir)) if (!was.contains(n)) added.add(n);
        if (!added.isEmpty()) log.info("The modpack " + instance.getName() + " lacked required mods, downloaded: " + added);
        return added;
    }

    /** Докачаний мод, з яким збірка отримала нову проблему (дублікат, несумісність), прибирається: гірше не робимо. */
    private static void dropClashing(Instance instance, File dir, Set<String> was, Set<String> old) {
        if (names(dir).equals(was)) return;
        for (PreLaunchCheck.Issue is : PreLaunchCheck.find(instance)) {
            if (is.kind == PreLaunchCheck.Kind.MISSING || old.contains(HelperSeen.key(is))) continue;
            List<InstanceMods.Mod> about = new ArrayList<InstanceMods.Mod>(is.disable);
            if (is.by != null) about.add(is.by);
            if (is.other != null) about.add(is.other);
            for (InstanceMods.Mod m : about) {
                if (was.contains(m.file.getName()) || !m.file.isFile()) continue;
                log.info("Downloaded " + m.file.getName() + " removed again, it does not fit this modpack: " + is.kind + " " + is.mod + " " + is.detail);
                if (!m.file.delete()) m.file.deleteOnExit();
            }
        }
    }

    private static Set<String> names(File dir) {
        Set<String> out = new java.util.TreeSet<String>();
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) if (f.isFile() && !f.getName().startsWith(".")) out.add(f.getName());
        return out;
    }
}
