/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.*;
import java.awt.*;
import java.util.Arrays;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * Вікно «Гра закрилась з помилкою» (з 1.32): причина з {@link CrashAnalyzer} людською мовою, що зробити,
 * кнопка дії (пам'ять, перевстановити пак, драйвер), «Написати в підтримку» (лог і звіт про збій лаунчер
 * додає сам) і «Відкрити консоль» для тих, хто хоче бачити лог. До 1.32 у цьому випадку просто відкривалась консоль.
 */
public final class CrashDialog {

    /** Куди веде «Як оновити драйвер» (launcher.properties driversHelpUrl); порожньо: кнопки немає. */
    public static volatile String driversHelpUrl;
    /** 19.11.2026: лаунчер (загальні параметри Java для «Прибрати параметр»), ставить LaunchProcessHandler. */
    public static volatile com.skcraft.launcher.Launcher launcher;

    private CrashDialog() {
    }

    /** Докачати залежність з Modrinth у фоні; кнопка показує, що йде робота. */
    private static void fetchDep(final JDialog dialog, final Window owner, final Instance instance, final CrashAnalyzer.Diagnosis d, final JButton b) {
        b.setEnabled(false);
        b.setText(tr("crash.action.working"));
        new SwingWorker<java.util.List<String>, Void>() {
            final java.util.List<String> missing = new java.util.ArrayList<String>();

            @Override
            protected java.util.List<String> doInBackground() throws Exception {
                return com.gummer.launcher.manage.DepFetch.fetch(instance, d.modFile, java.util.Collections.singletonList(d.depId), missing);
            }

            @Override
            protected void done() {
                java.util.List<String> got;
                try {
                    got = get();
                } catch (Exception ex) {
                    got = new java.util.ArrayList<String>();
                }
                String msg = !got.isEmpty() ? tr("crash.fetchDep.done", String.join(", ", got))
                        + (missing.isEmpty() ? "" : "\n" + tr("crash.fetchDep.partly", String.join(", ", missing)))
                        : tr("crash.fetchDep.none", d.depId)
                        // 03.12.2026 (тікет #199): чому не поставлено (жодна версія не підходить парі модів)
                        + (missing.isEmpty() ? "" : "\n" + tr("crash.fetchDep.partly", String.join(", ", missing)));
                if (!got.isEmpty()) dialog.dispose();
                else {
                    b.setText(tr("crash.action.fetchDep", d.depId));
                    b.setEnabled(true);
                }
                JOptionPane.showMessageDialog(got.isEmpty() ? dialog : owner, msg, tr(got.isEmpty() ? "crash.windowTitle" : "crash.fixedTitle"),
                        got.isEmpty() ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
            }
        }.execute();
    }

    /**
     * 25.11.2026: modClassMissing. Залежність є: оновити її і перевірити, що потрібний клас з'явився (інакше стару
     * повернуто). Залежності немає: докачати. Див. {@link com.gummer.launcher.manage.ClassFix}.
     */
    private static void fixClass(final JDialog dialog, final Window owner, final Instance instance, final CrashAnalyzer.Diagnosis d, final JButton b) {
        final String label = b.getText();
        b.setEnabled(false);
        b.setText(tr("crash.action.working"));
        new SwingWorker<com.gummer.launcher.manage.ClassFix.Result, Void>() {
            @Override
            protected com.gummer.launcher.manage.ClassFix.Result doInBackground() throws Exception {
                return d.depFile != null
                        ? com.gummer.launcher.manage.ClassFix.updateDep(instance, d.depFile, d.missingClass)
                        : com.gummer.launcher.manage.ClassFix.fetchDep(instance, d.modFile, d.depId, d.missingClass);
            }

            @Override
            protected void done() {
                com.gummer.launcher.manage.ClassFix.Result r;
                try {
                    r = get();
                } catch (Exception ex) {
                    b.setText(label);
                    b.setEnabled(true);
                    Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(dialog, tr("crash.updateMod.failed", String.valueOf(t.getLocalizedMessage())), tr("crash.windowTitle"), JOptionPane.WARNING_MESSAGE);
                    return;
                }
                String culprit = d.modName != null ? d.modName : "?";
                String msg;
                switch (r.outcome) {
                    case FIXED:
                        dialog.dispose();
                        JOptionPane.showMessageDialog(owner, d.depFile != null ? tr("crash.classFix.done", d.depId, r.what)
                                : tr("crash.classFix.fetched", r.what), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                        return;
                    case NO_UPDATE:
                        msg = tr("crash.classFix.noUpdate", d.depId, culprit);
                        break;
                    case NO_CLASS:
                        msg = tr(d.depFile != null ? "crash.classFix.noClass" : "crash.classFix.fetchedNoClass", d.depId, culprit, r.what);
                        break;
                    default:
                        msg = tr("crash.fetchDep.none", d.depId);
                        break;
                }
                // повторне натискання нічого не змінить, крім «не знайшлося» (інтернет)
                b.setText(label);
                b.setEnabled(r.outcome == com.gummer.launcher.manage.ClassFix.Outcome.NOT_FOUND);
                JOptionPane.showMessageDialog(dialog, msg, tr("crash.windowTitle"), JOptionPane.WARNING_MESSAGE);
            }
        }.execute();
    }

    /**
     * 30.11.2026 (тікет #142): сторінка модпака, з якого зроблено збірку (Modrinth за id проекту, CurseForge за числом),
     * або null: збірка не з модпака чи id невідомий.
     */
    static String packPage(Instance instance) {
        try {
            if (!instance.isMrpack()) return null;
            com.fasterxml.jackson.databind.JsonNode info = com.gummer.launcher.modrinth.MrpackPacks.info(instance);
            String id = info == null ? null : info.path("projectId").asText(null);
            if (id == null || id.isEmpty()) return null;
            if (com.gummer.launcher.curseforge.CurseBrowse.isCurseId(id)) {
                String n = id.substring(com.gummer.launcher.curseforge.CurseBrowse.ID_PREFIX.length());
                return n.matches("[0-9]+") ? "https://www.curseforge.com/projects/" + n : null;
            }
            return id.matches("[A-Za-z0-9]+") ? "https://modrinth.com/modpack/" + id : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Заголовок причини: деталь у дужках і, для нових причин, назви модів і версії ({@link #args}). */
    /** 01.12.2026: заголовок причини для «Помічника» (рядок «Останній запуск закінчився вильотом: ...»). */
    public static String titleOf(CrashAnalyzer.Diagnosis d) {
        return title(d, d.detail != null && !d.detail.isEmpty() ? " (" + d.detail + ")" : "");
    }

    private static String title(CrashAnalyzer.Diagnosis d, String detail) {
        // 28.12.2026 (тікет #729): другого мода немає зовсім: «Моду бракує іншого мода», а не «Моди не підходять один одному»
        return tr("crash." + (absent(d) ? "missingDep" : d.key) + ".title", args(d, detail));
    }

    /** Другого мода в збірці немає зовсім (про Baubles Expanded є окрема порада). */
    private static boolean absent(CrashAnalyzer.Diagnosis d) {
        return "modClassMissing".equals(d.key) && d.depAbsent && !CrashAnalyzer.BAUBLES_EXPANDED.equals(d.depId);
    }

    /**
     * 27.11.2026: аргументи текстів причини: {0} деталь у дужках (як раніше), {1} мод (A), {2} мод B, {3} версія B,
     * {4} версія гри, для якої зроблено мод, {5} версія гри збірки. Старим текстам зайві аргументи не заважають.
     */
    private static Object[] args(CrashAnalyzer.Diagnosis d, String detail) {
        return new Object[]{detail, d.modName != null ? d.modName : "?", d.depName != null ? d.depName : "?",
                d.depVersion != null ? d.depVersion : "?", d.modFor != null ? d.modFor : "?", d.gameVersion != null ? d.gameVersion : "?",
                // 29.11.2026: {6} скільки вільно на диску, {7} диск, {8} порожні конфіги через кому
                d.freeBytes >= 0 ? DiskCheck.human(d.freeBytes) : "?", d.drive != null ? d.drive : "?", blankNames(d),
                // 03.12.2026: {9} новіша версія мода A (modBreaksMod)
                d.modUpdate != null ? d.modUpdate : "?",
                // 04.12.2026: {10} деталь без дужок (номер Java для javaVersion)
                d.detail != null ? d.detail : "?",
                // 04.12.2026 (тікет #210): {11} встановлена, {12} потрібна версія драйвера відеокарти
                d.driverHave != null ? d.driverHave : "?", d.driverNeed != null ? d.driverNeed : "?",
                // 06.12.2026: {13} шейдерпак у дужках з пробілом попереду (або порожньо), {14} найбільше «Рівнів MIP-текстур»
                d.shaderPack != null ? " (" + d.shaderPack + ")" : "", d.mipMax >= 0 ? String.valueOf(d.mipMax) : "?",
                // 21.12.2026: {15} версія залежності, яка підходить моду (depTooNew)
                d.depNeed != null ? d.depNeed : "?"};
    }

    /** 13.12.2026: «Sodium 0.9.2 (Iris 1.12.3 → sodium >=0.9.3)» по рядку: що з набору не повернуто і чому. */
    public static String skippedText(com.gummer.launcher.manage.ModRollback.Plan plan) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (java.util.Map.Entry<com.gummer.launcher.manage.ModRollback.Entry, String> e : plan.blocked.entrySet()) {
            out.add(e.getKey().title() + " (" + e.getValue() + ")");
        }
        return String.join("\n", out);
    }

    /** 29.11.2026: назви порожніх конфігів для тексту («waila_plugins.json5, sodium-options.json»). */
    private static String blankNames(CrashAnalyzer.Diagnosis d) {
        java.util.List<String> names = new java.util.ArrayList<String>();
        for (String path : d.blankConfigs) names.add(path.substring(path.lastIndexOf('/') + 1));
        return names.isEmpty() ? "?" : String.join(", ", names);
    }

    /** 29.11.2026 (тікети #164-#166): відновити порожні конфіги з модпака (чи прибрати чужі) і сказати, що зроблено. */
    private static void repairConfigs(final JDialog dialog, final Window owner, final Instance instance, final JButton b) {
        final String label = b.getText();
        b.setEnabled(false);
        b.setText(tr("crash.action.working"));
        new SwingWorker<java.util.List<ConfigRepair.Fix>, Void>() {
            @Override
            protected java.util.List<ConfigRepair.Fix> doInBackground() {
                return ConfigRepair.repair(instance);
            }

            @Override
            protected void done() {
                java.util.List<ConfigRepair.Fix> fixes;
                try {
                    fixes = get();
                } catch (Exception ex) {
                    fixes = java.util.Collections.emptyList();
                }
                java.util.List<String> restored = new java.util.ArrayList<String>(), moved = new java.util.ArrayList<String>();
                for (ConfigRepair.Fix f : fixes) (f.restored ? restored : moved).add(f.name());
                if (fixes.isEmpty()) {
                    b.setText(label);
                    b.setEnabled(true);
                    JOptionPane.showMessageDialog(dialog, tr("crash.blankConfig.failed"), tr("crash.windowTitle"), JOptionPane.WARNING_MESSAGE);
                    return;
                }
                dialog.dispose();
                StringBuilder msg = new StringBuilder();
                if (!restored.isEmpty()) msg.append(tr("crash.blankConfig.restored", String.join(", ", restored)));
                if (!moved.isEmpty()) {
                    if (msg.length() > 0) msg.append("\n");
                    msg.append(tr("crash.blankConfig.moved", String.join(", ", moved)));
                }
                msg.append("\n").append(tr("crash.blankConfig.again"));
                JOptionPane.showMessageDialog(owner, msg.toString(), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
            }
        }.execute();
    }

    /**
     * 27.11.2026 (тікет #139, власник: «Вимикати мод разом з тими, кому він потрібен»): кнопка «Вимкнути «Veil» і
     * «Sable»». Список рахується одразу ({@link com.gummer.launcher.manage.ModDependents}), щоб назва кнопки казала
     * правду про те, що буде вимкнено.
     */
    /** 09.12.2026 (тікети #321, #322): увімкнути вимкнений мод, без якого інший мод не працює. */
    private static JButton enableButton(final JDialog dialog, final Window owner, final Instance instance, final java.io.File file, String name) {
        final String title = name != null ? name : file.getName();
        JButton b = new JButton(tr("crash.action.enableMod", title));
        b.addActionListener(e -> {
            java.io.File on = null;
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!m.file.equals(file) || m.enabled) continue;
                try {
                    on = com.gummer.launcher.manage.InstanceMods.setEnabled(instance, m, true);
                } catch (java.io.IOException ex) {
                    SwingHelper.showErrorDialog(dialog, tr("crash.modEnableFailed", title), tr("errorTitle"), ex);
                    return;
                }
            }
            // 15.12.2026 (тікет #442): увімкнений MixinBooter 12.7 не приймає UniversalModCore: одразу поставити ту версію,
            // яку приймають усі моди збірки
            final java.io.File enabled = on;
            b.setEnabled(false);
            new SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() throws Exception {
                    return enabled == null ? null : com.gummer.launcher.manage.LegacyDeps.refit(enabled,
                            com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance),
                            com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, instance),
                            instance.getTitle());
                }

                @Override
                protected void done() {
                    String version = null;
                    try {
                        version = get();
                    } catch (Exception ignored) {
                        // мод увімкнено, версія лишилась
                    }
                    dialog.dispose();
                    JOptionPane.showMessageDialog(owner, version == null ? tr("crash.modEnabled", title) : tr("crash.modEnabledFit", title, version),
                            tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                }
            }.execute();
        });
        return b;
    }

    private static JButton disableButton(final JDialog dialog, final Window owner, final Instance instance,
                                         java.util.List<java.io.File> roots, String firstName) {
        final java.util.List<com.gummer.launcher.manage.InstanceMods.Mod> chain = com.gummer.launcher.manage.ModDependents.withDependents(instance, roots);
        final java.util.List<String> names = new java.util.ArrayList<String>();
        for (com.gummer.launcher.manage.InstanceMods.Mod m : chain) names.add(roots.contains(m.file) && firstName != null ? firstName : modTitle(m));
        if (names.isEmpty() && firstName != null) names.add(firstName);
        final String list = com.gummer.launcher.manage.ModDependents.names(names, tr("crash.and"));
        final String first = names.isEmpty() ? "?" : names.get(0);
        JButton b = new JButton(names.size() > 1 ? tr("crash.action.disableModWith", list) : tr("crash.action.disableMod", first));
        if (names.size() > 1) b.setToolTipText(tr("crash.action.disableModWithTip", first));
        b.addActionListener(e -> {
            java.util.List<com.gummer.launcher.manage.InstanceMods.Mod> todo = chain;
            if (todo.isEmpty()) {
                todo = new java.util.ArrayList<com.gummer.launcher.manage.InstanceMods.Mod>();
                for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                    if (roots.contains(m.file) && m.enabled) todo.add(m);
                }
            }
            for (com.gummer.launcher.manage.InstanceMods.Mod m : todo) {
                try {
                    com.gummer.launcher.manage.InstanceMods.setEnabled(instance, m, false);
                } catch (java.io.IOException ex) {
                    SwingHelper.showErrorDialog(dialog, tr("crash.modDisableFailed", modTitle(m)), tr("errorTitle"), ex);
                    return;
                }
            }
            dialog.dispose();
            JOptionPane.showMessageDialog(owner, names.size() > 1 ? tr("crash.modsDisabled", list) : tr("crash.modDisabled", first),
                    tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
        });
        return b;
    }

    /** 27.11.2026 (тікет #139): поставити стабільну чи попередню версію мода B у фоні ({@link com.gummer.launcher.manage.ModSwap}). */
    private static void swapMod(final JDialog dialog, final Instance instance, final CrashAnalyzer.Diagnosis d, final JButton b) {
        final String label = b.getText();
        b.setEnabled(false);
        b.setText(tr("crash.action.working"));
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                String game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
                String[] loaders = com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, instance);
                if ("loginClash".equals(d.key)) return com.gummer.launcher.manage.LoginClash.swap(d.depFile, game, loaders, instance.getTitle());
                if ("modHidesLib".equals(d.key)) return com.gummer.launcher.manage.HiddenMixinExtras.swap(d.depFile, game, loaders, instance.getTitle());
                return com.gummer.launcher.manage.ModSwap.swap(d.depFile, d.depPrerelease, game, loaders, instance.getTitle());
            }

            @Override
            protected void done() {
                String v;
                try {
                    v = get();
                } catch (Exception ex) {
                    b.setText(label);
                    b.setEnabled(true);
                    Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                    String msg = t instanceof com.gummer.launcher.manage.ModUpdates.LoaderTooOld ? t.getLocalizedMessage()
                            : tr("crash.swapMod.failed", d.depName, String.valueOf(t.getLocalizedMessage()));
                    JOptionPane.showMessageDialog(dialog, msg, tr("crash.windowTitle"), JOptionPane.WARNING_MESSAGE);
                    return;
                }
                dialog.dispose();
                JOptionPane.showMessageDialog(dialog.getOwner(), tr("crash.swapMod.done", d.depName, v), tr("crash.fixedTitle"),
                        JOptionPane.INFORMATION_MESSAGE);
            }
        }.execute();
    }

    private static void updateMod(final JDialog dialog, final Instance instance, final java.io.File file, final JButton b) {
        updateMod(dialog, instance, file, b, tr("crash.updateMod.none"));
    }

    /** noneText: що сказати, якщо новішої версії немає (29.11.2026: для modLoaderApi своє пояснення). */
    private static void updateMod(final JDialog dialog, final Instance instance, final java.io.File file, final JButton b, final String noneText) {
        final String label = b.getText();
        b.setEnabled(false);
        b.setText(tr("crash.action.working"));
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                String game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
                String[] loaders = com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, instance);
                java.util.Map<java.io.File, com.gummer.launcher.manage.ModUpdates.Update> ups =
                        com.gummer.launcher.manage.ModUpdates.check(java.util.Collections.singletonList(file), game, loaders);
                com.gummer.launcher.manage.ModUpdates.Update u = ups.get(file);
                // 20.12.2026: «немає ні на Modrinth, ні на CurseForge» лише після пошуку мода на CurseForge і за назвою
                if (u == null) u = com.gummer.launcher.manage.ModUpdates.checkCurse(java.util.Collections.singletonList(file), game, loaders).get(file);
                if (u == null) return null;
                com.gummer.launcher.manage.ModUpdates.apply(u, game, loaders, new java.util.ArrayList<String>(), new java.util.ArrayList<String>());
                return u.versionNumber;
            }

            @Override
            protected void done() {
                String v;
                try {
                    v = get();
                } catch (Exception ex) {
                    b.setText(label);
                    b.setEnabled(true);
                    Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(dialog, tr("crash.updateMod.failed", String.valueOf(t.getLocalizedMessage())), tr("crash.windowTitle"), JOptionPane.WARNING_MESSAGE);
                    return;
                }
                if (v == null) {
                    b.setText(label);
                    JOptionPane.showMessageDialog(dialog, noneText, tr("crash.windowTitle"), JOptionPane.INFORMATION_MESSAGE);
                    return;
                }
                dialog.dispose();
                JOptionPane.showMessageDialog(dialog.getOwner(), tr("crash.updateMod.done", v), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
            }
        }.execute();
    }

    /**
     * 19.11.2026: параметр Java з налаштувань гравця, якого Java не знає. Шукається в параметрах збірки, потім у
     * загальних; прибирається лише цей параметр, решта рядка лишається як була.
     */
    static final class JvmArg {
        final String token;
        final com.skcraft.launcher.Launcher launcher;
        final Instance instance;
        final boolean inInstance;

        private JvmArg(String token, com.skcraft.launcher.Launcher launcher, Instance instance, boolean inInstance) {
            this.token = token;
            this.launcher = launcher;
            this.instance = instance;
            this.inInstance = inInstance;
        }

        static JvmArg find(com.skcraft.launcher.Launcher launcher, Instance instance, String option) {
            if (option == null || option.isEmpty()) return null;
            String own = instance.getSettings() == null ? null : instance.getSettings().getCustomJvmArgs();
            String t = match(own, option);
            if (t != null) return new JvmArg(t, launcher, instance, true);
            String global = launcher == null ? null : launcher.getConfig().getJvmArgs();
            t = match(global, option);
            return t != null ? new JvmArg(t, launcher, instance, false) : null;
        }

        /** Параметр у рядку: «-XX:+Opt», «-XX:Opt=1» для «Opt», або точний збіг («-foo» з «Unrecognized option»). */
        private static String match(String raw, String option) {
            if (raw == null || raw.trim().isEmpty()) return null;
            String opt = option.replaceFirst("^-XX:[+-]?", "");
            int eq = opt.indexOf('=');
            if (eq > 0) opt = opt.substring(0, eq);
            for (String a : com.skcraft.launcher.launch.JavaProcessBuilder.splitArgs(raw)) {
                if (a.equals(option)) return a;
                if (a.matches("-XX:[+-]?" + java.util.regex.Pattern.quote(opt) + "(=.*)?")) return a;
            }
            return null;
        }

        void remove() {
            if (inInstance) {
                instance.getSettings().setCustomJvmArgs(cut(instance.getSettings().getCustomJvmArgs()));
                com.skcraft.launcher.persistence.Persistence.commitAndForget(instance);
            } else {
                launcher.getConfig().setJvmArgs(cut(launcher.getConfig().getJvmArgs()));
                com.skcraft.launcher.persistence.Persistence.commitAndForget(launcher.getConfig());
            }
        }

        private String cut(String raw) {
            int i = raw.indexOf(token);
            if (i < 0) return raw;
            return (raw.substring(0, i) + raw.substring(i + token.length())).replaceAll("\\s{2,}", " ").trim();
        }
    }

    /** Причини в модах: для них кнопка «Моди збірки». */
    private static final java.util.Set<String> MOD_KEYS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "duplicateMod", "modConflict", "mixin", "missingDep", "depTooOld", "depTooNew", "modHidesLib", "loginClash", "modCrash", "modClassMissing", "depDisabled",
            "modBreaksMod", "modSuspect", "modStack", "modLoaderApi", "packageClash", "optionClash", "friendModClash", "friendModVersion",
            "modWrongGame", "appControl", "modConflictSet", "modConflictInside", "packetTwice", "modBadFile", "modBadData", "modFileLost", "modPinsLoader", "modInvalidFile", "libTwice",
            "keysScreen", "worldMods", "worldStuck", "friendLacksMod", "badFileName", "badFileNameFix", "featureCycle", "featureCycleTwo",
            "worldSwitch", "codeMissing"));
    /** Причини, де стара порада радить перевстановити пак: для збірок зі своїми модами є інша (adviceOwn). */
    private static final java.util.Set<String> OWN_ADVICE = new java.util.HashSet<String>(java.util.Arrays.asList(
            "duplicateMod", "modConflict", "mixin"));

    /**
     * 11.12.2026: прибрати кеш Fabric. Кошик Windows (Java 9+): повертає «»; системи без кошика (чи Java 8): тека
     * переноситься в {@code .gummer/fabric-cache-<час>} поруч, повертає цей шлях; не вдалося: null.
     */
    static String clearFabricCache(java.io.File cache) {
        try {
            Object ok = java.awt.Desktop.class.getMethod("moveToTrash", java.io.File.class).invoke(java.awt.Desktop.getDesktop(), cache);
            if (Boolean.TRUE.equals(ok) && !cache.exists()) {
                java.util.logging.Logger.getLogger(CrashDialog.class.getName()).info("Fabric cache moved to trash: " + cache);
                return "";
            }
        } catch (Exception | LinkageError ignored) {
            // Java 8 або система без кошика: нижче
        }
        java.io.File to = new java.io.File(new java.io.File(cache.getParentFile(), ".gummer"), "fabric-cache-" + System.currentTimeMillis());
        to.getParentFile().mkdirs();
        if (cache.renameTo(to)) {
            java.util.logging.Logger.getLogger(CrashDialog.class.getName()).info("Fabric cache moved to " + to);
            return to.getPath();
        }
        return null;
    }

    /** Назва мода для гравця: з jar (кешовано), інакше файл. */
    private static String modTitle(com.gummer.launcher.manage.InstanceMods.Mod m) {
        com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.peek(m.file);
        if (info == null) info = com.gummer.launcher.manage.ModInfo.of(m.file);
        return info != null && info.name != null ? info.name : m.name;
    }

    /** 25.11.2026 (тікет #122): абзац «Перед цим запуском лаунчер сам оновив» під порадою, або порожньо. */
    private static String autoFixHtml(java.util.List<com.gummer.launcher.manage.AutoFixLog.Fix> fixes) {
        if (fixes.isEmpty()) return "";
        java.util.List<String> what = new java.util.ArrayList<String>();
        for (com.gummer.launcher.manage.AutoFixLog.Fix f : fixes) what.add(f.dep + " " + f.from + " → " + f.to);
        return "<br><br><b>" + SwingHelper.htmlEscape(tr("crash.autoFix.title")) + "</b><br>"
                + SwingHelper.htmlEscape(tr("crash.autoFix.text", String.join(", ", what)));
    }

    /** 25.11.2026: абзац «Нещодавно додані моди» під порадою, або порожньо. */
    private static String recentHtml(CrashAnalyzer.Diagnosis d) {
        if (d.recentMods.isEmpty()) return "";
        java.util.List<String> names = new java.util.ArrayList<String>();
        for (com.gummer.launcher.manage.InstanceMods.Mod m : d.recentMods) names.add(modTitle(m));
        return "<br><br><b>" + SwingHelper.htmlEscape(tr("crash.recent.title")) + "</b><br>"
                + SwingHelper.htmlEscape(tr("crash.recent.text", String.join(", ", names)));
    }

    /** Показати з EDT. openConsole: що робить «Відкрити консоль» (може бути null). */
    public static void show(final Window owner, final Instance instance, final CrashAnalyzer.Diagnosis d, final Runnable openConsole) {
        // 04.12.2026 (тікети #204, #205): гра зависла під час виходу, світ збережено: не «закрилась з помилкою»
        final boolean hang = CrashAnalyzer.onExit(d);
        // 05.12.2026 (тікет #256): зависання під час завантаження чи гри теж не «закрилась з помилкою»
        final boolean frozen = "loadHang".equals(d.key) || "playHang".equals(d.key);
        // 24.12.2026 (тікет #626): гра працювала, але світ не завантажився: теж не «закрилась з помилкою»
        final String hangKey = hang || frozen || "worldStuck".equals(d.key) ? "crash." + d.key : null;
        final JDialog dialog = new JDialog(owner, tr(hangKey != null ? hangKey + ".windowTitle" : "crash.windowTitle"), Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        JPanel p = new JPanel(new BorderLayout(0, 14));
        p.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));

        // назва мода в заголовку в дужках; без назви нічого, щоб не було «null» і зайвого пробілу
        final String detail = d.detail != null && !d.detail.isEmpty() ? " (" + d.detail + ")" : "";
        // 18.11.2026: у збірках Modrinth, копіях і розділах «Перевстановити» моди не чіпає (HardResetter), тож для
        // причин у модах там радимо вкладку модів і «Повернути до початкового стану», а не перевстановлення
        final boolean ownMods = (instance.isMrpack() || instance.isCopy() || instance.isBuiltIn()) && !instance.isVanillaLike()
                && !com.gummer.launcher.manage.InstanceMods.packModsLocked(instance);
        final boolean modCause = MOD_KEYS.contains(d.key);
        // 25.11.2026 (тікет #122): завантажувач збірки, який можна підняти кнопкою (своя збірка, той самий завантажувач)
        final com.gummer.launcher.manage.LoaderVersion lv = d.action == CrashAnalyzer.Action.UPDATE_LOADER && ownMods
                ? com.gummer.launcher.manage.LoaderVersion.of(instance) : null;
        final boolean loaderButton = lv != null && lv.loader.equals(d.loader) && !lv.satisfies(d.loaderNeed) && lv.forGame(d.loaderNeed); // #405
        // 25.11.2026 (тікет #122): що лаунчер сам оновив перед цим запуском, а гра після того ще не закрилась без вильоту
        final java.util.List<com.gummer.launcher.manage.AutoFixLog.Fix> autoFixes = ownMods
                ? com.gummer.launcher.manage.AutoFixLog.pending(instance) : java.util.Collections.<com.gummer.launcher.manage.AutoFixLog.Fix>emptyList();
        final String adviceKey = "loaderTooOld".equals(d.key) && !loaderButton ? "crash.loaderTooOld.adviceManual"
                : ownMods && OWN_ADVICE.contains(d.key) ? "crash." + d.key + ".adviceOwn"
                : "worldMods".equals(d.key) && d.detail != null ? "crash.worldMods.adviceNamed"
                // 07.12.2026 (тікет #294): «Контрольований доступ до папок» вимкнено: не радити вимикати його
                // 25.12.2026 (тікети #666, #667): Fabric готує jar гри, а його тримає інша копія цієї гри
                : "accessDenied".equals(d.key) && d.otherCopy ? "crash.accessDenied.adviceOtherCopy"
                : "accessDenied".equals(d.key) && d.cfaOff ? (d.oneDrive ? "crash.accessDenied.adviceNoCfaOneDrive" : "crash.accessDenied.adviceNoCfa")
                // 26.12.2026: Horizon без доступу до файлу, а «Контрольований доступ до папок» увімкнено
                : "horizonDenied".equals(d.key) && d.action == CrashAnalyzer.Action.WINDOWS_PROTECTION ? "crash.horizonDenied.adviceCfa"
                // 29.11.2026: на повному диску мод лишив порожній конфіг: сказати, що лаунчер відновить його сам
                : "disk".equals(d.key) && d.freeBytes < 0 ? "crash.disk.adviceUnknown"
                // місце закінчилось під час гри, а зараз його вже досить: не писати «вільно лише»
                : "disk".equals(d.key) && d.freeBytes >= DiskCheck.TIGHT ? "crash.disk.adviceWas"
                : "disk".equals(d.key) && !d.blankConfigs.isEmpty() ? "crash.disk.adviceConfig"
                // 05.12.2026 (тікет #238): файл підкачки Windows повний; на системному диску мало місця, щоб він виріс
                : "memoryCommit".equals(d.key) && d.pageFileOff ? "crash.memoryCommit.advicePageOff"
                : "memoryCommit".equals(d.key) ? "crash.memoryCommit.advice" + (d.heapHigh ? "High" : "")
                        + (d.freeBytes >= 0 && d.freeBytes < CrashAnalyzer.PAGE_FILE_DISK ? "Disk" : "")
                // 30.11.2026 (тікет #171): виліт у коді OpenGL під час гри: ширша порада про драйвер
                // 05.12.2026 (тікети #234, #241): стара Intel HD на останньому драйвері: оновлювати нема куди
                // 27.12.2026 (тікет #719): гра зависла, коли шейдерпак збирав свої програми
                : "playHang".equals(d.key) && d.shaderCrash && d.action == CrashAnalyzer.Action.DISABLE_SHADERS ? "crash.playHang.adviceShaders"
                : (frozen || "noStart".equals(d.key)) && d.oneDrive ? "crash." + d.key + ".adviceOneDrive"
                // 07.12.2026 (тікет #300): гравець сам закрив вікно, поки гра вантажилась
                : "loadHang".equals(d.key) && d.closed ? (d.memoryFull ? "crash.loadHang.adviceClosedFull" : "crash.loadHang.adviceClosed")
                // 22.12.2026 (тікет #579): більше пам'яті цей ПК грі не дасть
                : frozen && d.memoryFull ? "crash." + d.key + ".adviceFull"
                // 23.12.2026 (тікет #594): бракує форка Baubles Expanded, а не «іншої версії» мода
                : "modClassMissing".equals(d.key) && CrashAnalyzer.BAUBLES_EXPANDED.equals(d.depId) ? "crash.modClassMissing.adviceBaubles"
                : absent(d) ? "crash.missingDep.advice"
                // 23.12.2026 (тікет #600): вікно закривав мод Ixeris
                : "exitCrash".equals(d.key) && d.detail != null ? "crash.exitCrash.adviceIxeris"
                // 06.12.2026 (тікети #260, #262, #263): драйвер упав, коли шейдерпак збирав свої програми; #270 ресурс-пак сервера
                : "driver".equals(d.key) && d.shaderCrash && d.action == CrashAnalyzer.Action.DISABLE_SHADERS ? (d.oldIntel ? "crash.driver.adviceShadersOldIntel" : "crash.driver.adviceShaders")
                : "mipLevels".equals(d.key) && d.serverPack ? "crash.mipLevels.adviceServer"
                : "driver".equals(d.key) && d.oldIntel ? "crash.driver.adviceOldIntel"
                // 11.12.2026 (тікет #330): Intel HD 2000 чи 3000, драйвер останній; до 1.17 допомагає стара Java 8
                : "driver".equals(d.key) && d.sandyBridge ? (CrashAnalyzer.preGl32(d.gameVersion) ? "crash.driver.adviceSandyOld" : "crash.driver.adviceSandyNew")
                // 11.12.2026 (тікет #338): мод з модпака чи не знайдений: без кнопки
                : "appControl".equals(d.key) && d.modFile == null ? "crash.appControl.adviceNoMod"
                // 24.12.2026 (тікет #626): для цієї гри вже є версія мода
                : "modWrongGame".equals(d.key) && ownMods && d.modUpdate != null ? "crash.modWrongGame.adviceUpdate"
                : "modBadData".equals(d.key) && ownMods && d.modUpdate != null ? "crash.modBadData.adviceUpdate" // 30.12.2026 (тікет #769)
                : "worldStuck".equals(d.key) && d.modFile == null ? "crash.worldStuck.adviceNoMod"
                // 28.12.2026 (тікети #136, #553): перехід між серверами, мода зі списку винних немає
                : "worldSwitch".equals(d.key) && d.modName == null ? "crash.worldSwitch.adviceNoMod"
                : "corrupt".equals(d.key) && d.modName != null ? "crash.corrupt.adviceMod"
                : "optionClash".equals(d.key) && CrashAnalyzer.MIXIN_CONFIG.equals(d.depId) ? "crash.optionClash.adviceFile" // тікет #737
                : "worldStuck".equals(d.key) && ownMods && d.modUpdate != null ? "crash.worldStuck.adviceUpdate"
                : "modWrongGame".equals(d.key) && d.modFor == null ? "crash.modWrongGame.adviceNoTag"
                // 13.12.2026 (тікет #394): мод, що приносить модуль, не знайдено (лише назви модулів)
                : "moduleMissing".equals(d.key) && d.modName == null ? "crash.moduleMissing.adviceNoMod"
                // 11.12.2026 (тікети #347, #348, #352): кеш Fabric, і на диску мало місця
                : "fabricCache".equals(d.key) && d.freeBytes >= 0 && d.freeBytes < DiskCheck.TIGHT * 2 ? "crash.fabricCache.adviceDisk"
                : "driver".equals(d.key) && d.dllInit ? "crash.driver.adviceDll" // 24.12.2026 (тікет #627)
                // 19.12.2026 (тікет #513): драйвер останній, радити новий марно
                : "driver".equals(d.key) && d.lastDriver ? "crash.driver.adviceLast"
                : "driver".equals(d.key) && d.glCrash ? "crash.driver.adviceGl"
                // 14.12.2026 (тікет #409): драйвер не дав OpenGL зовсім
                // 22.12.2026 (тікет #592): вбудована Intel без номера моделі: нового драйвера може і не бути
                : "driver".equals(d.key) && d.noGl && d.bareIntel && CrashAnalyzer.preGl32(d.gameVersion) ? "crash.driver.adviceBareIntel"
                : "driver".equals(d.key) && d.noGl ? "crash.driver.adviceNoGl"
                // 18.12.2026 (тікет #478): OpenGL старіший за 3.2, а гра 1.17+ без нього не піде
                : "driver".equals(d.key) && d.noGl32 ? "crash.driver.adviceNoGl32"
                // 30.11.2026 (тікет #142): мод, на який посилаються дані світу, є, але не тієї версії; чи без назви даних
                : "worldDataMissing".equals(d.key) && d.modPresent ? "crash.worldDataMissing.adviceHave"
                : "worldDataMissing".equals(d.key) && d.depName == null ? "crash.worldDataMissing.adviceNoPack"
                // 03.12.2026 (тікет #200): у мода A є новіша версія: порада оновити A
                : "modBreaksMod".equals(d.key) && ownMods && d.modUpdate != null && d.modFile != null ? "crash.modBreaksMod.adviceUpdate"
                // 04.12.2026 (тікет #230): мод під новішу Java, номер Java відомий
                : d.action == CrashAnalyzer.Action.NEWER_JAVA ? (d.modName != null ? "crash.javaVersion.adviceNeed" : "crash.javaVersion.adviceNeedNoMod")
                : "crash." + d.key + ".advice";
        String html = "<html><div style=\"width: 440px\">"
                + "<span style=\"font-size: 15px\"><b>" + SwingHelper.htmlEscape(tr(hangKey != null ? hangKey + ".headline" : "crash.headline", instance.getTitle())) + "</b></span><br><br>"
                + "<b>" + SwingHelper.htmlEscape(title(d, detail)) + "</b><br>"
                + SwingHelper.htmlEscape(tr(adviceKey, args(d, detail))).replace("\n", "<br>")
                // 14.12.2026 (тестер Vem: «на Лінуксі ця проблема МАЙЖЕ ЗАВЖДИ через оновлення системи, і через те, що
                // юзер затикав ребутнути пк»): після оновлення драйвера чи ядра без перезавантаження Vulkan і OpenGL падають
                + (("vulkan".equals(d.key) || "driver".equals(d.key))
                        && com.skcraft.launcher.util.Environment.detectPlatform() == com.skcraft.launcher.util.Platform.LINUX
                        ? "<br><br>" + SwingHelper.htmlEscape(tr("crash.gpu.linuxReboot")) : "")
                // 23.12.2026 (тікет #618): OpenGL не відповідає, а збірку перемкнуто саме на нього: підказати шлях назад
                + (d.noGl && d.glForced ? "<br><br>" + SwingHelper.htmlEscape(tr("crash.driver.glForced")) : "")
                + autoFixHtml(autoFixes)
                + recentHtml(d)
                + ("modClassMissing".equals(d.key) && d.depLocked
                        ? "<br><br>" + SwingHelper.htmlEscape(tr("crash.classFix.locked", d.depId, d.modName != null ? d.modName : "?")) : "")
                + "</div></html>";
        p.add(new JLabel(html), BorderLayout.CENTER);

        JPanel buttons = new JPanel(); // лише збирає кнопки дій; розкладає їх layoutButtons
        final java.util.List<JButton> help = new java.util.ArrayList<JButton>(); // «Помічник», підтримка, консоль
        JButton primary = null;
        switch (d.action) {
            case MEMORY:
                if (UiHooks.instanceSettings != null) {
                    primary = new JButton(tr("crash.action.memory"));
                    primary.addActionListener(e -> {
                        dialog.dispose();
                        UiHooks.instanceSettings.run(owner, instance);
                    });
                }
                break;
            case REINSTALL:
                if (ownMods && modCause) break; // кнопка «Моди збірки» нижче стане головною
                if (UiHooks.reinstall != null) {
                    primary = new JButton(tr("crash.action.reinstall"));
                    primary.addActionListener(e -> {
                        dialog.dispose();
                        UiHooks.reinstall.run(owner, instance);
                    });
                }
                break;
            case NEWER_JAVA:
                // 20.12.2026 (тікет #537): Forge до 1.12.2 працює лише на Java 8, новіша Java тут не допоможе. Головною
                // стає кнопка «Моди збірки» нижче (мод, зібраний під новішу Java, потрібно повернути чи вимкнути)
                if (instance.isLaunchwrapperForge()) break;
                // 04.12.2026 (тікет #230): збірка запускатиметься на потрібній Java (Instance#javaAtLeast); лаунчер
                // докачає її при запуску, і перевстановлення збірки цього не скине
                primary = new JButton(tr("crash.action.newerJava", d.detail));
                primary.addActionListener(e -> {
                    dialog.dispose();
                    try {
                        int need = Integer.parseInt(d.detail.trim());
                        instance.setJavaAtLeast(need);
                        instance.setUpdatePending(true);
                        com.skcraft.launcher.persistence.Persistence.commitAndForget(instance);
                        java.util.logging.Logger.getLogger(CrashDialog.class.getName()).info("Java for " + instance.getName()
                                + " raised to at least " + need + " (now " + instance.getJavaRuntime() + ")");
                    } catch (RuntimeException ex) {
                        java.util.logging.Logger.getLogger(CrashDialog.class.getName()).warning("Newer Java not set: " + ex);
                        return;
                    }
                    if (UiHooks.launchInstance != null) UiHooks.launchInstance.accept(instance);
                });
                break;
            case REMOVE_HORIZON_MOD: {
                // 16.12.2026 (тікет #453): у «Vanilla (Rust)» моди не вимикаються, а видаляються (у кошик), як у вікні «Моди»
                final String what = d.modName;
                primary = new JButton(tr("crash.action.removeMod", what));
                primary.addActionListener(e -> {
                    try {
                        boolean trash = com.gummer.launcher.horizon.HorizonMods.remove(instance.getContentDir(), d.detail);
                        dialog.dispose();
                        JOptionPane.showMessageDialog(owner, tr(trash ? "hmods.removedTrash" : "hmods.removedFolder", what),
                                tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                    } catch (java.io.IOException ex) {
                        SwingHelper.showErrorDialog(dialog, tr("hmods.removeFailed", what, ex.getLocalizedMessage()), tr("errorTitle"), ex);
                    }
                });
                break;
            }
            case DISABLE_MOD:
                if (d.modFile != null) {
                    // 11.12.2026 (тікет #329): мод з набору разом з модами, що без нього не працюють (Sodium та Iris)
                    primary = disableButton(dialog, owner, instance,
                            d.modFiles.isEmpty() ? java.util.Collections.singletonList(d.modFile) : d.modFiles, d.modName);
                    // 07.12.2026 (тікет #290): моди пари рівноправні, гравець вибирає, який вимкнути
                    if ("optionClash".equals(d.key) && d.depFile != null) {
                        buttons.add(disableButton(dialog, owner, instance, java.util.Collections.singletonList(d.depFile), d.depName));
                    }
                }
                break;
            case ENABLE_MOD:
                // 09.12.2026 (тікети #321, #322): Iris без Sodium, який гравець вимкнув: головна дія увімкнути Sodium,
                // поруч «Вимкнути Iris» (якщо шейдери не потрібні)
                if (d.depFile != null) primary = enableButton(dialog, owner, instance, d.depFile, d.depName);
                if (d.modFile != null) {
                    JButton off = disableButton(dialog, owner, instance, java.util.Collections.singletonList(d.modFile), d.modName);
                    if (primary == null) primary = off;
                    else buttons.add(off);
                }
                break;
            case FIX_OTHER_MOD:
                // 27.11.2026 (тікет #139): мод A не вставився в мод B. Головна дія: інша версія B (стабільна замість бети,
                // інакше попередня); поруч «Вимкнути A» разом з тими, кому A потрібен
                // 03.12.2026 (тікет #200): у A є новіша версія: головна дія оновити A, інша версія B другою кнопкою
                if (ownMods && d.modFile != null && d.modUpdate != null) {
                    final JButton upA = new JButton(tr("crash.action.updateMod", d.modName != null ? d.modName : d.modFile.getName()));
                    upA.setToolTipText(tr("crash.modBreaksMod.updateTip", d.modName != null ? d.modName : d.modFile.getName(), d.modUpdate));
                    upA.addActionListener(e -> updateMod(dialog, instance, d.modFile, upA));
                    primary = upA;
                }
                if (ownMods && d.depFile != null) {
                    final JButton swap = new JButton(tr(d.depPrerelease ? "crash.action.stableMod" : "crash.action.prevMod", d.depName));
                    swap.setToolTipText(tr(d.depPrerelease ? "crash.action.stableModTip" : "crash.action.prevModTip", d.depName,
                            d.depVersion != null ? d.depVersion : "?"));
                    swap.addActionListener(e -> swapMod(dialog, instance, d, swap));
                    if (primary == null) primary = swap;
                    else buttons.add(swap);
                }
                if (d.modFile != null) {
                    JButton off = disableButton(dialog, owner, instance, java.util.Collections.singletonList(d.modFile), d.modName);
                    if (primary == null) primary = off;
                    else buttons.add(off);
                }
                break;
            case RESET_CONFIG:
                // 19.11.2026: конфіг переноситься в .gummer/broken-config (не видаляється), мод створить новий
                if (d.configFile != null && d.configFile.isFile()) {
                    final String cfgName = d.configFile.getName();
                    primary = new JButton(tr("crash.action.resetConfig", cfgName));
                    primary.setToolTipText(tr("crash.action.resetConfigTip"));
                    primary.addActionListener(e -> {
                        try {
                            java.io.File dir = new java.io.File(new java.io.File(instance.getContentDir(), ".gummer"), "broken-config");
                            dir.mkdirs();
                            java.nio.file.Files.move(d.configFile.toPath(), new java.io.File(dir, System.currentTimeMillis() + "-" + cfgName).toPath());
                            dialog.dispose();
                            JOptionPane.showMessageDialog(owner, tr("crash.configReset", cfgName), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                        } catch (java.io.IOException ex) {
                            SwingHelper.showErrorDialog(dialog, tr("crash.configResetFailed", cfgName), tr("errorTitle"), ex);
                        }
                    });
                }
                break;
            case JVM_ARG: {
                // 19.11.2026: кнопка лише якщо параметр вписав гравець (у збірці чи в загальних налаштуваннях)
                final JvmArg arg = JvmArg.find(launcher, instance, d.detail);
                if (arg != null) {
                    primary = new JButton(tr("crash.action.removeArg", arg.token));
                    primary.addActionListener(e -> {
                        arg.remove();
                        dialog.dispose();
                        JOptionPane.showMessageDialog(owner, tr("crash.argRemoved", arg.token), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                    });
                }
                break;
            }
            case MOVE_DATA_DIR:
                // 20.11.2026 (тікет #88): лише після справжнього вильоту, щоб не чіпати тих, у кого гра з Документів іде
                // 06.12.2026: «;» чи «!» у шляху (badChar): гравець сам вибрав цю теку (часто на іншому диску, бо на C:
                // мало місця), тож вибирає нову сам, а не автоматично %LOCALAPPDATA% на C:
                // 07.12.2026 (тікет #294): accessDenied з текою в OneDrive так само: перенести гру повністю
                // 07.12.2026 (тікет #301): Java не стартувала, тека гри в OneDrive: так само
                if (launcher != null && (frozen || "badChar".equals(d.key) || "accessDenied".equals(d.key) || "noStart".equals(d.key))) {
                    // 05.12.2026 (тікет #256): тека в OneDrive: перенести гру повністю (DataDirMoveUi), а не нову порожню теку
                    primary = new JButton(tr("datadir.moveGameButton"));
                    primary.addActionListener(e -> {
                        dialog.dispose();
                        com.gummer.launcher.util.DataDirMoveUi.pickAndMove(owner, launcher);
                    });
                } else if (launcher != null) {
                    primary = new JButton(tr("datadir.moveButton"));
                    primary.addActionListener(e -> {
                        dialog.dispose();
                        com.gummer.launcher.util.DataDirCheck.offerMove(owner, launcher);
                    });
                }
                break;
            case DRIVERS:
                final String url = driversHelpUrl;
                if (url != null && !url.isEmpty()) {
                    primary = new JButton(tr("crash.action.drivers"));
                    primary.addActionListener(e -> SwingHelper.openURL(url, dialog));
                }
                break;
            case EARLY_WINDOW:
                // 25.11.2026 (тікет #121): ранній екран Forge вимикається в config/fml.toml, драйвер лишається запасною порадою
                if (d.configFile != null) {
                    primary = new JButton(tr("crash.action.earlyWindow"));
                    primary.setToolTipText(tr("crash.action.earlyWindowTip"));
                    primary.addActionListener(e -> {
                        try {
                            CrashAnalyzer.disableEarlyWindow(d.configFile);
                            dialog.dispose();
                            JOptionPane.showMessageDialog(owner, tr("crash.earlyWindowDone"), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                        } catch (java.io.IOException ex) {
                            SwingHelper.showErrorDialog(dialog, tr("crash.earlyWindowFailed"), tr("errorTitle"), ex);
                        }
                    });
                    final String drv = driversHelpUrl;
                    if (drv != null && !drv.isEmpty()) {
                        JButton b = new JButton(tr("crash.action.drivers"));
                        b.addActionListener(e -> SwingHelper.openURL(drv, dialog));
                        buttons.add(b);
                    }
                }
                break;
            case DISABLE_SHADERS:
                // 06.12.2026 (тікети #260, #262, #263): Iris і Oculus enableShaders=false, OptiFine shaderPack=OFF
                if (d.shaderConfig != null) {
                    final java.io.File cfg = d.shaderConfig;
                    primary = new JButton(tr("crash.action.disableShaders"));
                    primary.setToolTipText(tr("crash.action.disableShadersTip"));
                    primary.addActionListener(e -> {
                        try {
                            CrashAnalyzer.disableShaders(cfg);
                            java.util.logging.Logger.getLogger(CrashDialog.class.getName()).info("Shaders disabled in " + cfg);
                            dialog.dispose();
                            JOptionPane.showMessageDialog(owner, tr("crash.shadersDisabled"), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                        } catch (java.io.IOException ex) {
                            SwingHelper.showErrorDialog(dialog, tr("crash.shadersDisableFailed"), tr("errorTitle"), ex);
                        }
                    });
                }
                break;
            case LOWER_MIPMAP:
                // 06.12.2026 (тікет #270): «Рівні MIP-текстур» у options.txt збірки до того, що витримує текстура
                if (d.mipMax >= 0) {
                    final java.io.File options = new java.io.File(instance.getContentDir(), "options.txt");
                    primary = new JButton(tr("crash.action.lowerMipmap", d.mipMax));
                    primary.addActionListener(e -> {
                        try {
                            CrashAnalyzer.lowerMipmap(options, d.mipMax);
                            java.util.logging.Logger.getLogger(CrashDialog.class.getName()).info("mipmapLevels set to " + d.mipMax + " in " + options);
                            dialog.dispose();
                            JOptionPane.showMessageDialog(owner, tr("crash.mipmapLowered", d.mipMax), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                        } catch (java.io.IOException ex) {
                            SwingHelper.showErrorDialog(dialog, tr("crash.mipmapLowerFailed"), tr("errorTitle"), ex);
                        }
                    });
                }
                break;
            case CLEAR_FABRIC_CACHE: {
                // 11.12.2026 (тікети #347, #348, #352): тека .fabric збірки в кошик (Java 9+), інакше в .gummer/
                final java.io.File cache = new java.io.File(instance.getContentDir(), ".fabric");
                if (cache.isDirectory()) {
                    primary = new JButton(tr("crash.action.clearFabricCache"));
                    primary.addActionListener(e -> {
                        String where = clearFabricCache(cache);
                        if (where == null) {
                            JOptionPane.showMessageDialog(dialog, tr("crash.fabricCacheFailed"), tr("crash.windowTitle"), JOptionPane.WARNING_MESSAGE);
                            return;
                        }
                        dialog.dispose();
                        JOptionPane.showMessageDialog(owner, tr(where.isEmpty() ? "crash.fabricCacheTrash" : "crash.fabricCacheMoved", where),
                                tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                    });
                }
                break;
            }
            case USE_VBO: {
                // 11.12.2026 (тікет #327): «Використовувати VBO» в options.txt збірки, копія файлу в .gummer/
                final java.io.File options = new java.io.File(instance.getContentDir(), "options.txt");
                primary = new JButton(tr("crash.action.useVbo"));
                primary.addActionListener(e -> {
                    try {
                        java.io.File backup = CrashAnalyzer.useVbo(options);
                        java.util.logging.Logger.getLogger(CrashDialog.class.getName()).info("useVbo set to true in " + options + ", backup " + backup);
                        dialog.dispose();
                        JOptionPane.showMessageDialog(owner, tr("crash.vboSet"), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                    } catch (java.io.IOException ex) {
                        SwingHelper.showErrorDialog(dialog, tr("crash.mipmapLowerFailed"), tr("errorTitle"), ex);
                    }
                });
                break;
            }
            case REOPEN_LAUNCHER:
                // 17.12.2026 (тікет #472): «os error 448» на 1.45.4, хоча старт мав сам перевідкрити лаунчер через Провідник.
                // Кнопка робить те саме, що і «закрий лаунчер та відкрий ярликом», одним натиском
                if (com.gummer.launcher.util.RedirectGuard.canReopen()) {
                    primary = new JButton(tr("crash.action.reopenLauncher"));
                    primary.addActionListener(e -> {
                        if (com.gummer.launcher.util.RedirectGuard.reopenNow()) {
                            dialog.dispose();
                            System.exit(0);
                        } else {
                            JOptionPane.showMessageDialog(dialog, tr("crash.reopenFailed"), tr("crash.windowTitle"), JOptionPane.WARNING_MESSAGE);
                        }
                    });
                }
                break;
            case USE_OPENGL: {
                // 07.12.2026 (тікет #284): «Графічний API» на OpenGL в options.txt збірки
                final java.io.File options = new java.io.File(instance.getContentDir(), "options.txt");
                primary = new JButton(tr("crash.action.useOpenGl"));
                primary.addActionListener(e -> {
                    try {
                        CrashAnalyzer.useOpenGl(options);
                        java.util.logging.Logger.getLogger(CrashDialog.class.getName()).info("preferredGraphicsBackend set to opengl in " + options);
                        dialog.dispose();
                        JOptionPane.showMessageDialog(owner, tr("crash.openGlSet"), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                    } catch (java.io.IOException ex) {
                        SwingHelper.showErrorDialog(dialog, tr("crash.mipmapLowerFailed"), tr("errorTitle"), ex);
                    }
                });
                // 14.12.2026 (тестер Vem: «додати тут відразу кнопку "налаштування графіки"»): картка «Графічний API»
                // у «Продуктивність (ФПС)», там і повернути Vulkan
                if (UiHooks.openPerf != null) {
                    JButton gfx = new JButton(tr("crash.action.graphicsSettings"));
                    gfx.addActionListener(e -> {
                        dialog.dispose();
                        UiHooks.openPerf.run(owner, instance);
                    });
                    buttons.add(gfx);
                }
                break;
            }
            case NO_QUICK_JOIN: {
                // 14.12.2026 (тікет #413): зняти «Одразу на сервер», гра відкриє меню, і на сервер через «Мультиплеєр»
                primary = new JButton(tr("crash.action.noQuickJoin"));
                primary.addActionListener(e -> {
                    com.gummer.launcher.prefs.LauncherPrefs.set(com.gummer.launcher.prefs.LauncherPrefs.QUICK_JOIN, false);
                    java.util.logging.Logger.getLogger(CrashDialog.class.getName()).info("Quick join turned off after an early join crash");
                    Runnable r = UiHooks.quickJoinChanged;
                    if (r != null) r.run();
                    dialog.dispose();
                    JOptionPane.showMessageDialog(owner, tr("crash.noQuickJoinSet"), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                });
                break;
            }
            case WINDOWS_PROTECTION:
                // 25.11.2026 (тікети #111, #113): сторінка «Захист від програм-вимагачів» у «Безпеці Windows» (Windows 10+);
                // не відкрилась: лише текст поради
                if (com.skcraft.launcher.util.Environment.detectPlatform() == com.skcraft.launcher.util.Platform.WINDOWS) {
                    primary = new JButton(tr("crash.action.windowsProtection"));
                    primary.addActionListener(e -> {
                        try {
                            java.awt.Desktop.getDesktop().browse(new java.net.URI("windowsdefender://ransomwareprotection"));
                        } catch (Exception ex) {
                            JOptionPane.showMessageDialog(dialog, tr("crash.windowsProtectionManual"), tr("crash.windowTitle"),
                                    JOptionPane.INFORMATION_MESSAGE);
                        }
                    });
                }
                break;
            case FREE_DISK:
                // 29.11.2026 (тікети #164-#166): вікно «Звільнити місце» (що прибере сам лаунчер, найбільші збірки,
                // «Очищення диска Windows»)
                if (launcher != null) {
                    final com.skcraft.launcher.Launcher l = launcher;
                    primary = new JButton(tr("disk.action.clean"));
                    primary.addActionListener(e -> DiskCheck.showCleanup(dialog, l, instance.getContentDir()));
                }
                break;
            case REPAIR_CONFIG:
                // 29.11.2026 (тікети #164-#166): порожні конфіги: з модпака заново, чужі в .gummer/broken-config
                if (!d.blankConfigs.isEmpty()) {
                    final JButton fix = new JButton(tr("crash.action.repairConfig"));
                    fix.setToolTipText(tr("crash.action.repairConfigTip"));
                    fix.addActionListener(e -> repairConfigs(dialog, owner, instance, fix));
                    primary = fix;
                }
                break;
            case UPDATE_LOADER:
                // 25.11.2026 (тікет #122): найменша стабільна версія, не нижча за ту, яку назвав сам завантажувач
                // 13.12.2026 (тікет #405): немає версії під гру збірки - кнопки немає
                final String to = loaderButton ? lv.pick(launcher, d.loaderNeed) : null;
                if (to != null) {
                    primary = new JButton(tr("crash.action.updateLoader", lv.title(), to));
                    primary.setToolTipText(tr("crash.action.updateLoaderTip", lv.title(), lv.version));
                    primary.addActionListener(e -> {
                        try {
                            com.gummer.launcher.manage.LoaderVersion.raise(instance, to);
                            dialog.dispose();
                            JOptionPane.showMessageDialog(owner, tr("crash.loaderUpdated", lv.title(), to), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                        } catch (java.io.IOException ex) {
                            SwingHelper.showErrorDialog(dialog, tr("crash.loaderUpdateFailed", lv.title()), tr("errorTitle"), ex);
                        }
                    });
                }
                break;
            default:
                break;
        }
        // 06.12.2026 (тікети #260, #262, #263): виліт у драйвері, а в ПК дві відеокарти і збірка запускається не на окремій
        // (гравець вибрав іншу в картці «Відеокарта»): запускати на окремій. Список відеокарт уже прочитано під час запуску
        if ("driver".equals(d.key) && com.gummer.launcher.util.Gpu.choiceSupported() && com.gummer.launcher.util.Gpu.adaptersReady()
                && com.gummer.launcher.util.Gpu.choice(instance) != com.gummer.launcher.util.Gpu.DISCRETE_GPU) {
            final String gpu = com.gummer.launcher.util.Gpu.discreteOfHybrid();
            if (gpu != null) {
                JButton b = new JButton(tr("crash.action.discreteGpu", gpu));
                b.setToolTipText(tr("crash.action.discreteGpuTip"));
                b.addActionListener(e -> {
                    com.gummer.launcher.util.Gpu.setChoice(instance, com.gummer.launcher.util.Gpu.DISCRETE_GPU);
                    com.skcraft.launcher.persistence.Persistence.commitAndForget(instance);
                    java.util.logging.Logger.getLogger(CrashDialog.class.getName()).info("Graphics card for " + instance.getName() + " set to discrete: " + gpu);
                    dialog.dispose();
                    JOptionPane.showMessageDialog(owner, tr("crash.discreteGpuSet", gpu), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                });
                if (primary == null) primary = b;
                else buttons.add(b);
            }
        }
        if (d.noGl && d.glForced && UiHooks.openPerf != null) {
            JButton gfx = new JButton(tr("crash.action.graphicsSettings"));
            gfx.addActionListener(e -> {
                dialog.dispose();
                UiHooks.openPerf.run(owner, instance);
            });
            if (primary == null) primary = gfx;
            else buttons.add(gfx);
        }
        // 14.12.2026 (тікет #409, RTX 3050 і Radeon 740M): окрема відеокарта не дає OpenGL, а в ПК є ще вбудована: грати
        // на ній, поки драйвер не полагоджено
        if ((d.noGl || d.lastDriver) && com.gummer.launcher.util.Gpu.choiceSupported() && com.gummer.launcher.util.Gpu.adaptersReady()
                && com.gummer.launcher.util.Gpu.choice(instance) == com.gummer.launcher.util.Gpu.DISCRETE_GPU) {
            final String gpu = com.gummer.launcher.util.Gpu.integratedOfHybrid();
            if (gpu != null) {
                JButton b = new JButton(tr("crash.action.discreteGpu", gpu));
                b.setToolTipText(tr("crash.action.discreteGpuTip"));
                b.addActionListener(e -> {
                    com.gummer.launcher.util.Gpu.setChoice(instance, com.gummer.launcher.util.Gpu.INTEGRATED_GPU);
                    com.skcraft.launcher.persistence.Persistence.commitAndForget(instance);
                    java.util.logging.Logger.getLogger(CrashDialog.class.getName()).info("Graphics card for " + instance.getName() + " set to integrated: " + gpu);
                    dialog.dispose();
                    JOptionPane.showMessageDialog(owner, tr("crash.discreteGpuSet", gpu), tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                });
                if (primary == null) primary = b;
                else buttons.add(b);
            }
        }
        // 30.11.2026 (тікет #142): дані світу посилаються на мод, якого немає: поруч із «Перевстановити» сторінка модпака
        // (там видно, чи цей мод треба ставити окремо)
        if ("worldDataMissing".equals(d.key)) {
            final String page = packPage(instance);
            if (page != null) {
                JButton b = new JButton(tr("crash.action.packPage"));
                b.setToolTipText(page);
                b.addActionListener(e -> SwingHelper.openURL(page, dialog));
                if (primary == null) primary = b;
                else buttons.add(b);
            }
        }
        // 25.11.2026 (тікет #122): гра впала після того, як лаунчер сам оновив моди перед запуском: повернути як було.
        // Головна дія лише якщо іншої немає; відкочене лаунчер більше сам не оновлює (AutoFixLog)
        if (!autoFixes.isEmpty()) {
            JButton undo = new JButton(tr("crash.action.undoAutoFix"));
            undo.setToolTipText(tr("crash.action.undoAutoFixTip"));
            undo.addActionListener(e -> {
                try {
                    java.util.List<String> back = com.gummer.launcher.manage.AutoFixLog.rollbackAll(instance);
                    dialog.dispose();
                    JOptionPane.showMessageDialog(owner, tr("crash.autoFixUndone", String.join(", ", back)) + "\n\n" + tr("mods.lock.auto"), tr("crash.fixedTitle"),
                            JOptionPane.INFORMATION_MESSAGE);
                } catch (java.io.IOException ex) {
                    SwingHelper.showErrorDialog(dialog, tr("crash.autoFixUndoFailed"), tr("errorTitle"), ex);
                }
            });
            if (primary == null) primary = undo;
            else buttons.add(undo);
        }
        // 18.11.2026 (власник: «а можна дати можливість докачати цей мод?», «Оновити цей мод ... а можна додати?»)
        if (ownMods && "missingDep".equals(d.key) && d.depId != null) {
            final JButton fetch = new JButton(tr("crash.action.fetchDep", d.depId));
            fetch.setToolTipText(tr("crash.action.fetchDepTip"));
            fetch.addActionListener(e -> fetchDep(dialog, owner, instance, d, fetch));
            if (primary != null) buttons.add(primary); // «Вимкнути» лишається, але головна дія тепер докачати
            primary = fetch;
        }
        final java.io.File updatable = "depTooOld".equals(d.key) ? d.depFile
                : "modCrash".equals(d.key) || "mixin".equals(d.key) || "modClassMissing".equals(d.key)
                        || "modSuspect".equals(d.key) || "modStack".equals(d.key) || "modLoaderApi".equals(d.key)
                        || "modBadFile".equals(d.key) || "modFileLost".equals(d.key) || "modPinsLoader".equals(d.key) || "modInvalidFile".equals(d.key) || "exitCrash".equals(d.key)
                        || "modWrongGame".equals(d.key) || "worldStuck".equals(d.key) || "modBadData".equals(d.key) ? d.modFile : null;
        if (ownMods && updatable != null) {
            String name = "depTooOld".equals(d.key) ? d.depId : d.modName;
            final JButton upd = new JButton(tr("crash.action.updateMod", name != null ? name : updatable.getName()));
            // 29.11.2026 (тікет #162): версії під цей Forge немає: сказати прямо і що робити
            final String none = "modLoaderApi".equals(d.key) ? tr("crash.modLoaderApi.noUpdate", name != null ? name : updatable.getName())
                    : tr("crash.updateMod.none");
            upd.addActionListener(e -> updateMod(dialog, instance, updatable, upd, none));
            if ("depTooOld".equals(d.key) || ("modWrongGame".equals(d.key) || "worldStuck".equals(d.key) || "modBadData".equals(d.key)) && d.modUpdate != null) {
                if (primary != null) buttons.add(primary);
                primary = upd;
            } else {
                buttons.add(upd);
            }
        }
        // 25.11.2026 (власник: «а чому б не запропонувати скачати правильний ентіті кулінг? ... Якщо є якась залежність, щоб
        // лаунчер її детектив і докачував»): головна дія лагодить залежність (оновити чи докачати з перевіркою класу),
        // «Вимкнути» мод, що звертається, лишається поруч
        // залежність з модпаку GummerCraft не чіпаємо (depLocked): там лише порада в тексті
        if ("modClassMissing".equals(d.key) && d.depId != null && !d.depLocked) {
            final boolean have = d.depFile != null;
            final JButton fix = new JButton(tr(have ? "crash.action.updateMod" : "crash.action.fetchDep", d.depId));
            fix.setToolTipText(tr(have ? "crash.action.fixDepTip" : "crash.action.fetchDepTip"));
            fix.addActionListener(e -> fixClass(dialog, owner, instance, d, fix));
            if (primary != null) buttons.add(primary);
            primary = fix;
        }
        // 19.11.2026 (власник: «Відкат моду після оновлення ... давай»): винний мод оновлено нещодавно, а стара версія
        // збережена (ModRollback): повернути її головною дією, бо до оновлення гра працювала
        // 27.11.2026 (тікет #139): після «Поставити стабільну Sodium» гра знову впала на тій самій парі: «Повернути Sodium»
        final boolean breaks = "modBreaksMod".equals(d.key);
        final com.gummer.launcher.manage.ModRollback.Entry prev = !ownMods ? null
                : breaks ? com.gummer.launcher.manage.ModRollback.recentFor(d.depFile)
                : "modCrash".equals(d.key) || "mixin".equals(d.key) || "modClassMissing".equals(d.key)
                        || "modSuspect".equals(d.key) || "modStack".equals(d.key)
                ? com.gummer.launcher.manage.ModRollback.recentFor(d.modFile) : null;
        // 13.12.2026 (тікет #403): відкат лише з перевіркою залежностей: Sodium 0.9.2 без старого Iris ламав збірку
        final com.gummer.launcher.manage.ModRollback.Plan backPlan = prev == null ? null
                : com.gummer.launcher.manage.ModRollback.plan(instance, java.util.Collections.singletonList(prev));
        if (prev != null && backPlan.entries.contains(prev)) {
            final String name = breaks ? d.depName : d.modName != null ? d.modName : d.modFile.getName();
            final String ver = prev.prevVersion == null || prev.prevVersion.isEmpty() || "?".equals(prev.prevVersion) ? "" : " " + prev.prevVersion;
            final boolean many = backPlan.entries.size() > 1;
            JButton back = new JButton(many ? tr("crash.action.modBackMany", backPlan.describe()) : tr("crash.action.modBack", name, ver));
            back.setToolTipText(tr(many ? "crash.action.modBackManyTip" : "crash.action.modBackTip"));
            back.addActionListener(e -> {
                try {
                    java.util.List<String> done = com.gummer.launcher.manage.ModRollback.rollback(backPlan, true);
                    com.gummer.launcher.manage.UpdateBadges.recheck(instance, null);
                    dialog.dispose();
                    JOptionPane.showMessageDialog(owner, (many ? tr("crash.modBackDoneMany", String.join("\n", done)) : tr("crash.modBackDone", name, ver))
                                    + "\n\n" + tr("mods.lock.auto"),
                            tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                } catch (java.io.IOException ex) {
                    SwingHelper.showErrorDialog(dialog, tr("crash.modBackFailed", name), tr("errorTitle"), ex);
                }
            });
            if (breaks) {
                buttons.add(back);
            } else {
                if (primary != null) buttons.add(primary);
                primary = back;
            }
        }
        // 25.11.2026 (власник: «виною були три нові моди, жоден з них наш лаунчер не задетектив»): винного мода не названо,
        // але після останньої вдалої гри з'явились нові моди: вимкнути їх одним кліком. Головна дія, якщо іншої немає або
        // це «невідомо» чи «пошкоджені файли» (перевстановлення нових модів гравця не прибирає)
        if (!d.recentMods.isEmpty()) {
            // 27.11.2026: разом з модами, які без нових не запустяться (ModDependents)
            java.util.List<java.io.File> roots = new java.util.ArrayList<java.io.File>();
            for (com.gummer.launcher.manage.InstanceMods.Mod m : d.recentMods) roots.add(m.file);
            java.util.List<com.gummer.launcher.manage.InstanceMods.Mod> chain = com.gummer.launcher.manage.ModDependents.withDependents(instance, roots);
            final java.util.List<com.gummer.launcher.manage.InstanceMods.Mod> recent = chain.size() >= d.recentMods.size() ? chain : d.recentMods;
            JButton off = new JButton(recent.size() > d.recentMods.size()
                    ? tr("crash.action.disableRecentWith", d.recentMods.size(), recent.size() - d.recentMods.size())
                    : tr("crash.action.disableRecent", recent.size()));
            off.addActionListener(e -> {
                java.util.List<String> done = new java.util.ArrayList<String>();
                for (com.gummer.launcher.manage.InstanceMods.Mod m : recent) {
                    try {
                        com.gummer.launcher.manage.InstanceMods.setEnabled(instance, m, false);
                        done.add(modTitle(m));
                    } catch (java.io.IOException ex) {
                        SwingHelper.showErrorDialog(dialog, tr("crash.recentDisableFailed", modTitle(m)), tr("errorTitle"), ex);
                        return;
                    }
                }
                dialog.dispose();
                JOptionPane.showMessageDialog(owner, tr("crash.recentDisabled", String.join(", ", done)), tr("crash.fixedTitle"),
                        JOptionPane.INFORMATION_MESSAGE);
            });
            if (primary == null || "unknown".equals(d.key) || "corrupt".equals(d.key) || "crashReportBroken".equals(d.key)) {
                if (primary != null) buttons.add(primary);
                primary = off;
            } else {
                buttons.add(off);
            }
        }
        // 13.12.2026 (тікет #357, рішення гаммера 12.12): після «Оновити все» гра ще жодного разу не закрилась без вильоту:
        // «Повернути всі оновлення від ДД.ММ», навіть коли винного не знайдено. З перевіркою залежностей (план відкату)
        final com.gummer.launcher.manage.ModRollback.Batch batch = ownMods ? com.gummer.launcher.manage.ModRollback.batch(instance) : null;
        final com.gummer.launcher.manage.ModRollback.Plan batchPlan = batch == null || batch.ok ? null
                : com.gummer.launcher.manage.ModRollback.plan(instance, batch.entries);
        if (batchPlan != null && !batchPlan.isEmpty() && !(backPlan != null && backPlan.entries.containsAll(batchPlan.entries))) {
            final String day = new java.text.SimpleDateFormat("dd.MM").format(new java.util.Date(batch.time));
            JButton all = new JButton(tr("crash.action.batchBack", day, batchPlan.entries.size()));
            all.setToolTipText(tr("crash.action.batchBackTip", batchPlan.describe()));
            all.addActionListener(e -> {
                try {
                    java.util.List<String> done = com.gummer.launcher.manage.ModRollback.rollback(batchPlan);
                    com.gummer.launcher.manage.ModRollback.batchDone(instance);
                    dialog.dispose();
                    JOptionPane.showMessageDialog(owner, tr("crash.batchBackDone", day, String.join("\n", done))
                                    + (batchPlan.blocked.isEmpty() ? "" : "\n\n" + tr("crash.batchBackSkipped", skippedText(batchPlan))),
                            tr("crash.fixedTitle"), JOptionPane.INFORMATION_MESSAGE);
                } catch (java.io.IOException ex) {
                    SwingHelper.showErrorDialog(dialog, tr("crash.batchBackFailed", day), tr("errorTitle"), ex);
                }
            });
            if (primary == null || "unknown".equals(d.key) || "corrupt".equals(d.key) || "crashReportBroken".equals(d.key)) {
                if (primary != null) buttons.add(primary);
                primary = all;
            } else {
                buttons.add(all);
            }
        }
        // 19.11.2026: виліт на істоті чи блоці у світі: «Світи збірки», якщо є бекап світів цієї збірки
        final UiHooks.InstanceAction worlds = UiHooks.openWorlds;
        if ("worldTick".equals(d.key) && worlds != null && launcher != null
                && !com.gummer.launcher.manage.Worlds.backups(launcher, instance).isEmpty()) {
            JButton b = new JButton(tr("crash.action.worlds"));
            b.setToolTipText(tr("crash.action.worldsTip"));
            b.addActionListener(e -> {
                dialog.dispose();
                worlds.run(owner, instance);
            });
            buttons.add(b);
        }
        // 18.11.2026: «Моди збірки» (там оновлення і вимкнення) і «Повернути версію» модпака після його оновлення
        final UiHooks.InstanceAction mods = UiHooks.openMods;
        if (ownMods && modCause && mods != null) {
            JButton b = new JButton(tr("crash.action.mods"));
            b.addActionListener(e -> {
                dialog.dispose();
                mods.run(owner, instance);
            });
            if (primary == null) primary = b;
            else buttons.add(b);
        }
        final UiHooks.InstanceAction rollback = UiHooks.rollback;
        final String backup = instance.isMrpack() ? com.gummer.launcher.modrinth.MrpackUpdate.backupVersion(instance) : null;
        if (backup != null && rollback != null && !hang) {
            JButton b = new JButton(tr("crash.action.rollback", backup));
            b.setToolTipText(tr("crash.action.rollbackTip"));
            b.addActionListener(e -> {
                dialog.dispose();
                rollback.run(owner, instance);
            });
            buttons.add(b);
        }
        // 01.12.2026: «Помічник» збірки: повна перевірка і «Лагодити збірку» (цей вилітний помічник коротший і точковий)
        final UiHooks.InstanceAction helper = UiHooks.openHelper;
        if (helper != null && !hang && com.gummer.launcher.manage.BuildDoctor.supported(instance)) {
            JButton b = new JButton(tr("crash.action.helper"));
            b.setToolTipText(tr("crash.action.helperTip"));
            b.addActionListener(e -> {
                dialog.dispose();
                helper.run(owner, instance);
            });
            help.add(b);
        }
        if (openConsole != null) {
            JButton console = new JButton(tr("crash.action.console"));
            console.addActionListener(e -> openConsole.run());
            help.add(console);
        }
        final UiHooks.Support support = UiHooks.support;
        if (support != null && !hang) {
            JButton write = new JButton(tr("crash.action.support"));
            write.addActionListener(e -> {
                dialog.dispose();
                String text = tr("crash.supportText", instance.getTitle(), title(d, detail));
                support.open(owner, com.gummer.launcher.support.SupportService.defaultTopic(instance), text, instance);
            });
            help.add(Math.min(1, help.size()), write); // одразу під «Помічником», консоль остання
        }
        // 21.12.2026 (гаммер: «Лог вильоту, скрін чи збірку можна прикріпити одним клацанням, наприклад кнопкою "Спитати
        // спільноту" у вікні вильоту»): тема в «Допомозі» форуму з назвою вильоту і логом (лог чиститься від імені Windows)
        final UiHooks.AskCommunity ask = UiHooks.askCommunity;
        if (ask != null && !hang) {
            JButton b = new JButton(tr("crash.action.askCommunity"));
            b.setToolTipText(tr("crash.action.askCommunityTip"));
            b.addActionListener(e -> {
                dialog.dispose();
                java.io.File log = d.source != null && d.source.isFile() ? d.source : new java.io.File(instance.getContentDir(), "logs/latest.log");
                ask.ask(owner, tr("crash.askTitle", instance.getTitle()), tr("crash.askText", instance.getTitle(), title(d, detail)), log.isFile() ? log : null);
            });
            help.add(b);
        }
        if (primary != null) {
            primary.putClientProperty("JButton.buttonType", "default");
            buttons.add(primary, 0); // головна дія перша в своїй колонці
            dialog.getRootPane().setDefaultButton(primary);
        }
        JButton close = new JButton(tr("crash.action.close"));
        close.addActionListener(e -> dialog.dispose());
        // 19.12.2026 (гаммер обрав B1 з аркуша варіантів): картка «що зробить + коротка кнопка», див. CrashButtons
        java.util.List<JButton> acts = new java.util.ArrayList<JButton>();
        for (Component c : buttons.getComponents()) if (c instanceof JButton) acts.add((JButton) c);
        buttons.removeAll();
        p.add(CrashButtons.layout(acts, help, close), BorderLayout.SOUTH);
        // фокус (рамка) на головній дії, а не на першій кнопці зліва
        final JButton focus = primary != null ? primary : close;
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowOpened(java.awt.event.WindowEvent e) {
                focus.requestFocusInWindow();
            }

            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                com.gummer.launcher.manage.BuildDoctor.Badges.touched(instance); // дія вікна могла прибрати причину вильоту
            }
        });

        dialog.setContentPane(p);
        dialog.pack();
        dialog.setResizable(false);
        // 19.12.2026 (тест 1.46, гаммер: «це вікно вискочило а потім посунулось сантиметрів на 3 вверх. Само»): після гри
        // лаунчер схований і з'являється слідом за цим вікном, а через 700 мс вікно перецентровувалось уже по ньому.
        // Тепер вікно чекає, доки лаунчер з'явиться (до 1,5 с), і відкривається одразу на своєму місці
        final long waitUntil = System.currentTimeMillis() + 1500;
        Runnable show = () -> {
            dialog.setLocationRelativeTo(owner != null && owner.isShowing() ? owner : null);
            dialog.setVisible(true);
            dialog.toFront();
            // якщо лаунчер створив нове вікно чи з'явився пізніше, ще раз підняти це вікно (без зсуву)
            Timer raise = new Timer(700, e -> {
                if (dialog.isShowing()) dialog.toFront();
            });
            raise.setRepeats(false);
            raise.start();
        };
        if (owner == null || owner.isShowing()) {
            show.run();
        } else {
            Timer wait = new Timer(50, null);
            wait.addActionListener(e -> {
                if (owner.isShowing() || System.currentTimeMillis() > waitUntil) {
                    wait.stop();
                    show.run();
                }
            });
            wait.start();
        }
    }
}
