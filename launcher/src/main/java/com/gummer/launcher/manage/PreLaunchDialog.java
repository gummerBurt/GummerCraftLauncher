/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.LauncherException;
import com.skcraft.launcher.util.SharedLocale;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 17.11.2026 ~23:30: вікно перевірки перед запуском ({@link PreLaunchCheck}). Викликається з потоку запуску (Runner):
 * питає гравця в потоці інтерфейсу і чекає відповіді. «Вимкнути і запустити» вимикає зайве (файли лишаються в теці),
 * «Запустити як є» йде далі, «Скасувати» зупиняє запуск.
 */
public final class PreLaunchDialog {

    private static final Logger log = Logger.getLogger(PreLaunchDialog.class.getName());

    private PreLaunchDialog() {
    }

    /** 01.12.2026: збірки, для яких гравець щойно бачив «Помічника» перед запуском: вікно перевірки один раз не питає. */
    private static final java.util.Set<String> SKIP = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Наступний запуск цієї збірки без вікна перевірки (гравець щойно закрив «Помічника» кнопкою «Не треба» чи «Грати»). */
    public static void skipOnce(Instance instance) {
        if (instance != null) SKIP.add(instance.getName());
    }

    public static void ask(final Instance instance) throws LauncherException {
        if (SKIP.remove(instance.getName())) {
            log.info("Pre-launch check skipped: the helper was shown right before this launch");
            return;
        }
        final List<PreLaunchCheck.Issue> issues;
        try {
            issues = PreLaunchCheck.find(instance);
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Pre-launch check failed", e);
            return; // перевірка не має заважати запуску
        }
        if (issues.isEmpty()) return;
        try (ModLock.Talk t = ModLock.talk()) {
            resolve(instance, issues);
        } finally {
            BuildDoctor.Badges.touched(instance); // 22.12.2026: «Докачати» і «Вимкнути» міняють моди, а «Проблем: 1» у списку залишалось
        }
    }

    private static void resolve(final Instance instance, final List<PreLaunchCheck.Issue> issues) throws LauncherException {
        // 21.12.2026 (тікет #562): «Запустити як є» пам'ятається, доки проблеми ті самі і гра не вилітає
        final java.util.Set<String> keys = new java.util.HashSet<String>();
        for (PreLaunchCheck.Issue is : issues) keys.add(HelperSeen.key(is));
        if (HelperSeen.accepted(instance, keys)) {
            log.info("Pre-launch check: " + issues.size() + " issue(s), the player already chose to play with them");
            return;
        }
        log.info("Pre-launch check: " + issues.size() + " issue(s)");
        final int[] answer = {-1};
        // 01.12.2026: несумісні пари: який мод лишити, вибирає гравець (за замовчуванням як раніше, вимикається перший)
        final java.util.Map<PreLaunchCheck.Issue, javax.swing.JRadioButton> keep = new java.util.IdentityHashMap<PreLaunchCheck.Issue, javax.swing.JRadioButton>();
        // 1.36.1: і мод не під завантажувач збірки (той самий мод під потрібний завантажувач з Modrinth, див. LoaderSwap)
        // 26.11.2026: і несумісність, задана версіями (CompatFix ставить сумісну версію одного з двох модів)
        final boolean canFetch = hasMissing(issues) || hasWrongLoader(issues) || CompatFix.canTry(issues);
        try {
            SwingUtilities.invokeAndWait(() -> answer[0] = show(instance, issues, canFetch, keep));
        } catch (Exception e) {
            return;
        }
        // 02.12.2026: анонімна статистика «що знайшла перевірка і що вибрав гравець» (HelperStats)
        com.gummer.launcher.stats.HelperStats.preLaunch(instance, issues, choice(answer[0]));
        toHelper(instance, answer[0]);
        if (answer[0] == FETCH) {
            // 18.11.2026 (власник: «докачати цей мод? Або докачати автоматично»): залежності з Modrinth, потім ще раз
            // перевірка; що лишилось, пропонується вимкнути як раніше (без повторного «Докачати»)
            List<String> missing = new java.util.ArrayList<String>();
            // 1.36.1 (власник: «Шукати відповідники модів з неофордж в форджі та заміняти їх»): спершу заміна модів не під
            // той завантажувач, бо в нових версій можуть бути інші залежності
            for (PreLaunchCheck.Issue is : issues) {
                // 19.11.2026: і мод не під ту версію гри (та сама заміна: версія проекту під гру і завантажувач збірки)
                if ((is.kind != PreLaunchCheck.Kind.WRONG_LOADER && is.kind != PreLaunchCheck.Kind.WRONG_GAME) || is.disable.isEmpty()) continue;
                File f = is.disable.get(0).file;
                try {
                    LoaderSwap.replace(instance, f, ModInfo.of(f), missing);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new LauncherException("Cancelled", SharedLocale.tr("prelaunch.cancelled"));
                }
            }
            // 24.12.2026 (тікет #626): і моди зі старої версії гри, які про це мовчать
            try {
                StaleMods.fix(instance, issues, missing, null);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new LauncherException("Cancelled", SharedLocale.tr("prelaunch.cancelled"));
            }
            // 26.11.2026 (гравець вимкнув Sodium, і «Iris: бракує sodium» не прибиралось ніяк): вимкнений мод, якого
            // бракує, вмикається, а несумісні версії замінюються сумісними
            try {
                List<String> changed = CompatFix.fix(instance, issues);
                if (!changed.isEmpty()) log.info("Pre-launch check: compatible versions " + changed);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new LauncherException("Cancelled", SharedLocale.tr("prelaunch.cancelled"));
            }
            for (PreLaunchCheck.Issue is : issues) {
                if (is.kind != PreLaunchCheck.Kind.MISSING || is.disable.isEmpty()) continue;
                if (!is.disable.get(0).file.isFile()) continue; // мод щойно замінено іншою версією
                try {
                    DepFetch.fetch(instance, is.disable.get(0).file, java.util.Arrays.asList(is.detail.split(",\\s*")), missing);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new LauncherException("Cancelled", SharedLocale.tr("prelaunch.cancelled"));
                }
            }
            final List<PreLaunchCheck.Issue> left;
            try {
                left = PreLaunchCheck.find(instance);
            } catch (RuntimeException e) {
                return;
            }
            if (left.isEmpty()) return;
            answer[0] = -1;
            try {
                keep.clear();
                // 03.12.2026 (тікет #199): що не докачалось і чому (жодна версія не підходить парі модів)
                SwingUtilities.invokeAndWait(() -> answer[0] = show(instance, left, false, keep, missing));
            } catch (Exception e) {
                return;
            }
            com.gummer.launcher.stats.HelperStats.preLaunch(instance, left, choice(answer[0]));
            toHelper(instance, answer[0]);
            if (answer[0] == 0) {
                disable(instance, left, keep);
            } else if (answer[0] != 1) {
                throw new LauncherException("Cancelled by pre-launch check", SharedLocale.tr("prelaunch.cancelled"));
            }
            return;
        }
        if (answer[0] == 0) {
            int n = disable(instance, issues, keep);
            log.info("Pre-launch check: disabled " + n + " mod file(s)");
        } else if (answer[0] != 1) {
            throw new LauncherException("Cancelled by pre-launch check", SharedLocale.tr("prelaunch.cancelled"));
        } else {
            HelperSeen.accept(instance, keys);
        }
    }

    /**
     * «Вимкнути та запустити»: несумісні пари за вибором гравця ({@code keep}: вибрана кнопка «лишити другий»), решта
     * як раніше. Повертає скільки файлів вимкнено.
     */
    private static int disable(Instance instance, List<PreLaunchCheck.Issue> issues,
                               java.util.Map<PreLaunchCheck.Issue, javax.swing.JRadioButton> keep) {
        List<PreLaunchCheck.Issue> rest = new java.util.ArrayList<PreLaunchCheck.Issue>();
        int n = 0;
        for (PreLaunchCheck.Issue is : issues) {
            javax.swing.JRadioButton keepOther = keep.get(is);
            if (keepOther == null) {
                rest.add(is);
                continue;
            }
            try {
                BuildDoctor.keepOne(instance, is, keepOther.isSelected());
                n++;
            } catch (java.io.IOException e) {
                log.log(Level.WARNING, "Pre-launch check: could not disable a mod of an incompatible pair", e);
            }
        }
        return n + PreLaunchCheck.disableAll(instance, rest);
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Відповідь «Докачати і запустити». */
    private static final int FETCH = 10;
    /** 01.12.2026: відповідь «Помічник»: запуск зупиняється тихо, відкривається «Помічник» збірки. */
    private static final int HELPER = 11;

    /**
     * 01.12.2026 (власник схвалив кнопку «Помічник» у вікні перевірки перед запуском): «Помічник» зупиняє запуск без
     * вікна помилки (CancellationException лаунчер не показує) і відкриває повну перевірку збірки.
     */
    private static void toHelper(final Instance instance, int answer) {
        if (answer != HELPER) return;
        final com.gummer.launcher.ui.UiHooks.InstanceAction helper = com.gummer.launcher.ui.UiHooks.openHelper;
        log.info("Pre-launch check: opening the helper for " + instance.getName());
        SwingUtilities.invokeLater(() -> {
            Window owner = null;
            for (Frame f : Frame.getFrames()) if (f.isShowing()) owner = f;
            helper.run(owner, instance);
        });
        throw new java.util.concurrent.CancellationException("Pre-launch check: helper");
    }

    /** Відповідь вікна словом для статистики. */
    private static String choice(int answer) {
        return answer == FETCH ? "fetch" : answer == 0 ? "fix" : answer == 1 ? "anyway" : answer == HELPER ? "helper" : "cancel";
    }

    private static boolean helperAvailable(Instance instance) {
        return com.gummer.launcher.ui.UiHooks.openHelper != null && BuildDoctor.supported(instance);
    }

    private static boolean hasMissing(List<PreLaunchCheck.Issue> issues) {
        for (PreLaunchCheck.Issue is : issues) if (is.kind == PreLaunchCheck.Kind.MISSING) return true;
        return false;
    }

    private static boolean hasWrongLoader(List<PreLaunchCheck.Issue> issues) {
        for (PreLaunchCheck.Issue is : issues) if (is.kind == PreLaunchCheck.Kind.WRONG_LOADER || is.kind == PreLaunchCheck.Kind.WRONG_GAME) return true;
        return false;
    }

    /** 0 вимкнути і запустити, 1 запустити як є, {@link #FETCH} докачати, {@link #HELPER} помічник, інше скасувати. */
    private static int show(Instance instance, List<PreLaunchCheck.Issue> issues, boolean canFetch,
                            java.util.Map<PreLaunchCheck.Issue, javax.swing.JRadioButton> keep) {
        return show(instance, issues, canFetch, keep, java.util.Collections.<String>emptyList());
    }

    private static int show(Instance instance, List<PreLaunchCheck.Issue> issues, boolean canFetch,
                            java.util.Map<PreLaunchCheck.Issue, javax.swing.JRadioButton> keep, List<String> notFetched) {
        StringBuilder html = new StringBuilder("<html><body style='width:460px'>");
        html.append("<b>").append(esc(SharedLocale.tr("prelaunch.title", instance.getTitle()))).append("</b><br><br>");
        int shown = 0;
        for (PreLaunchCheck.Issue is : issues) {
            if (shown++ == 8) {
                html.append(esc(SharedLocale.tr("prelaunch.more", issues.size() - 8))).append("<br>");
                break;
            }
            String key = is.kind == PreLaunchCheck.Kind.DUPLICATE ? "prelaunch.duplicate"
                    : is.kind == PreLaunchCheck.Kind.WRONG_LOADER ? "prelaunch.wrongLoader"
                    : is.kind == PreLaunchCheck.Kind.WRONG_GAME ? "prelaunch.wrongGame"
                    : is.kind == PreLaunchCheck.Kind.INCOMPATIBLE
                    // 01.12.2026: пара з вибором: без «вимкне Jade», бо що вимкнути, гравець вибирає нижче
                    ? (is.other != null && !is.disable.isEmpty() ? "helper.find.incompatible" : "prelaunch.incompatible")
                    : is.kind == PreLaunchCheck.Kind.WRONG_DEP ? "prelaunch.wrongDep"
                    : "prelaunch.missing";
            html.append("&#8226; ").append(esc(SharedLocale.tr(key, is.mod, is.detail, is.extra))).append("<br>");
        }
        if (!notFetched.isEmpty()) {
            html.append("<br>").append(esc(SharedLocale.tr("crash.fetchDep.partly", String.join(", ", notFetched)))).append("<br>");
        }
        boolean swap = canFetch && hasWrongLoader(issues);
        // 26.11.2026: лише несумісність версіями (без нестачі і заміни): своя кнопка і пояснення
        boolean compat = canFetch && !swap && !hasMissing(issues) && CompatFix.canTry(issues);
        if (swap) html.append("<br>").append(esc(SharedLocale.tr("prelaunch.swapHint")));
        else if (canFetch && CompatFix.canTry(issues)) html.append("<br>").append(esc(SharedLocale.tr("prelaunch.compatHint", SharedLocale.tr(compat ? "prelaunch.compat" : "prelaunch.fetch"))));
        html.append("<br>").append(esc(SharedLocale.tr("prelaunch.hint"))).append("</body></html>");
        java.util.List<Object> opts = new java.util.ArrayList<Object>();
        java.util.List<Integer> codes = new java.util.ArrayList<Integer>();
        if (canFetch) {
            opts.add(SharedLocale.tr(swap ? "prelaunch.swap" : compat ? "prelaunch.compat" : "prelaunch.fetch"));
            codes.add(FETCH);
        }
        opts.add(SharedLocale.tr("prelaunch.fix"));
        codes.add(0);
        opts.add(SharedLocale.tr("prelaunch.anyway"));
        codes.add(1);
        if (helperAvailable(instance)) {
            opts.add(SharedLocale.tr("prelaunch.helper"));
            codes.add(HELPER);
        }
        opts.add(SharedLocale.tr("prelaunch.cancel"));
        codes.add(-1);
        Object[] options = opts.toArray();
        Window owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        if (owner == null) {
            for (Frame f : Frame.getFrames()) if (f.isShowing()) owner = f;
        }
        // 01.12.2026 (власник: вибір з двох несумісних «нехай на це реагує і помічник перед запуском»): під текстом
        // для кожної пари «Лишити: (•) А ( ) Б»; «Вимкнути та запустити» вимикає невибраний
        Object message = html.toString();
        JPanel pairs = null;
        for (PreLaunchCheck.Issue is : issues) {
            if (is.kind != PreLaunchCheck.Kind.INCOMPATIBLE || is.other == null || is.disable.isEmpty()) continue;
            if (pairs == null) {
                pairs = new JPanel();
                pairs.setLayout(new BoxLayout(pairs, BoxLayout.Y_AXIS));
                pairs.setOpaque(false);
                JLabel l = new JLabel(html.toString());
                l.setAlignmentX(0f);
                pairs.add(l);
            }
            JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
            row.setOpaque(false);
            row.setAlignmentX(0f);
            row.add(new JLabel(SharedLocale.tr("prelaunch.keepPair", is.mod, is.detail)));
            JRadioButton a = new JRadioButton(is.mod);
            JRadioButton b = new JRadioButton(is.detail, true);
            ButtonGroup g = new ButtonGroup();
            g.add(a);
            g.add(b);
            row.add(a);
            row.add(b);
            pairs.add(row);
            keep.put(is, b);
        }
        if (pairs != null) message = pairs;
        int r = JOptionPane.showOptionDialog(owner, message, SharedLocale.tr("prelaunch.windowTitle"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
        return r >= 0 && r < codes.size() ? codes.get(r) : -1;
    }
}
