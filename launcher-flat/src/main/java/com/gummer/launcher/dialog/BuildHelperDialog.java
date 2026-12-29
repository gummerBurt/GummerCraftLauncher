/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.crash.DiskCheck;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.BuildDoctor;
import com.gummer.launcher.swing.Mig;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 01.12.2026: вікно «Помічник» збірки (власник: назва «Помічник», дія всередині «Лагодити збірку»). Три кроки:
 * перевірка ({@link BuildDoctor#scan}), список знайденого з питанням «Лагодити збірку» / «Не треба», підсумок: що
 * зроблено, що лишилось гравцю, «Повернути як було». Вхід з «Керування збіркою», ПКМ по збірці, ключа біля
 * «Налаштування збірки» і вікна вильоту. Вигляд як «Гра з другом» ({@link KidUi}).
 */
public final class BuildHelperDialog {

    private static final Logger log = Logger.getLogger(BuildHelperDialog.class.getName());
    /** Рядків у списку, далі «і ще N»: вікно не має вилазити за екран. */
    private static final int MAX_ROWS = 8;

    private final Window owner;
    private final Launcher launcher;
    private final Instance instance;
    private final Runnable changed;
    private final JDialog d;
    private final JPanel stepHolder = new JPanel(new BorderLayout());
    private final JPanel body = new JPanel(Mig.of("insets 0, wrap 1, gap 0 8, fillx", "[grow,fill]", ""));
    /**
     * Ряд кнопок: ліві («Повернути як було», «Надіслати звіт») і праві. 01.12.2026 (власник: «між кнопками не рівна
     * відстань»): розпірка між ними була голим {@code push} без мінімуму, і коли кнопки ширші за текст вікна (англійська,
     * більший шрифт Linux чи масштаб), вона стискалась до нуля. Тепер не менше тих самих 8, а вікно розширюється під кнопки.
     */
    private final JPanel buttons = new JPanel(Mig.of("insets 0, gap 8", "[]8:push[][]", "[34!]"));
    private final String[] steps = {tr("helper.step1"), tr("helper.step2"), tr("helper.step3")};
    /** Останній скан до лагодження і підсумок лагодження: для «Поділитися звітом». */
    private BuildDoctor.Report lastFound;
    private BuildDoctor.Result lastFixed;
    /** 02.12.2026: для анонімної статистики (HelperStats): що помічник сказав спершу і що гравець зробив. */
    private BuildDoctor.Report firstFound;
    private final java.util.Set<String> acts = new java.util.LinkedHashSet<String>();
    /**
     * 01.12.2026: відкрито «Запуском» ({@link #ask}): «Не треба» і «Готово» звуться «Не треба, грати» і «Грати» та
     * запускають гру, хрестик скасовує запуск; встановлення після лагодження робить сам запуск.
     */
    private boolean launchMode;
    /** 28.12.2026: що полагоджено, поки вікно відкрите (для статистики «Лагодити»). */
    private final java.util.List<BuildDoctor.Finding> fixedAll = new java.util.ArrayList<BuildDoctor.Finding>();
    /** Режим запуску: гравець вибрав грати. */
    private boolean play;
    /** Пробний запуск: «Пропустити» чи закрите вікно. */
    private volatile boolean trialSkip;
    /** Скільки разів після вильоту на пробі лагодили ще раз (не більше {@link #TRIAL_ROUNDS}). */
    private int trialRound;
    private static final int TRIAL_ROUNDS = 2;
    /** Пробі бракувало файлів гри, і збірку вже доставляли (вдруге не пробуємо). */
    private boolean trialInstalled;
    /**
     * 01.12.2026 ~18:20: пробний запуск ВИМКНЕНО до рішення власника (власник: «А піздюки зрозуміють схуялі їх майнкрафт
     * запускатись сам почав? ... Поки прибирай», план «Лаунчер: пробний запуск у помічнику», без дати). Код робочий і
     * перевірений (Fabric, NeoForge, Forge 1.20.1 і 1.16.5), увімкнути: true. Поки false, немає ні автоматичної проби після
     * лагодження, ні кнопки «Перевірити запуск».
     */
    private static final boolean TRIAL = false;
    /** Без автоматичного пробного запуску після лагодження: лише для проб вікна на даних без файлів гри. */
    private static final boolean AUTO_TRIAL = TRIAL && !"off".equals(System.getProperty("gummercraft.helper.trial"));

    private BuildHelperDialog(Window owner, Launcher launcher, Instance instance, Runnable changed) {
        this.owner = owner;
        this.launcher = launcher;
        this.instance = instance;
        this.changed = changed;
        d = new JDialog(owner, tr("helper.windowTitle"), Dialog.ModalityType.DOCUMENT_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel root = KidUi.column();
        root.add(KidUi.header(FunIcon.Kind.WRENCH, tr("helper.title"), tr("helper.sub", instance.getTitle())));
        stepHolder.setOpaque(false);
        root.add(stepHolder, "gaptop 4");
        body.setOpaque(false);
        root.add(body, "wmin 0");
        buttons.setOpaque(false);
        root.add(buttons, "gaptop 8, gapbottom 4");
        d.setContentPane(root);
        LookUi.decorate(d, owner);
        // вікно закрито під час пробного запуску: гра закривається
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                trialSkip = true;
                com.gummer.launcher.stats.HelperStats.helperClosed(launcher, instance, firstFound, fixedAll, acts, launchMode, play);
            }
        });
    }

    /** Відкрити помічника для збірки. {@code changed}: після будь-якої зміни збірки (оновити список, значки). */
    public static void open(Window owner, Launcher launcher, Instance instance, Runnable changed) {
        if (!BuildDoctor.supported(instance)) {
            SwingHelper.showMessageDialog(owner, tr("helper.notSupported"), tr("helper.windowTitle"), null, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        BuildHelperDialog h = new BuildHelperDialog(owner, launcher, instance, changed);
        h.scan();
        h.d.setVisible(true);
    }

    /**
     * 01.12.2026 (власник: «якщо в збірці є помилки ... і гравець тисне "запуск", нехай запуск теж відкриє помічника»):
     * «Помічник» перед запуском. Модальний, з потоку інтерфейсу. true: грати далі, false: запуск скасовано.
     */
    public static boolean ask(Window owner, Launcher launcher, Instance instance, Runnable changed) {
        BuildHelperDialog h = new BuildHelperDialog(owner, launcher, instance, changed);
        h.launchMode = true;
        h.scan();
        h.d.setVisible(true);
        return h.play;
    }

    /** «Не треба» / «Готово», а в режимі запуску «Не треба, грати» / «Грати». */
    private JButton closeButton(String key, String playKey, boolean primary) {
        JButton b = new JButton(tr(launchMode ? playKey : key));
        b = primary ? LookUi.primary(b) : LookUi.secondary(b);
        if (primary) b.putClientProperty("FlatLaf.styleClass", null);
        b.addActionListener(e -> {
            play = launchMode;
            d.dispose();
        });
        return b;
    }

    private void step(int n) {
        stepHolder.removeAll();
        stepHolder.add(new KidUi.Stepper(steps, n));
    }

    private void refit() {
        body.revalidate();
        buttons.revalidate();
        KidUi.refit(d);
    }

    private JLabel busy(String text) {
        body.removeAll();
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        body.add(bar, "h 8!, gaptop 8");
        JLabel l = com.gummer.launcher.look.Loading.autoDots(new JLabel(text)); // 14.12.2026: «...» біжить
        l.setForeground(LookTheme.palette().text2);
        body.add(l, "wmin 0, w " + KidUi.W + "!");
        buttons.removeAll();
        return l;
    }

    // ------------------------------------------------------------------ 1. перевірка

    private void scan() {
        step(0);
        busy(tr("helper.scanning"));
        refit();
        Thread t = new Thread(() -> {
            BuildDoctor.Report r;
            try {
                r = BuildDoctor.scan(launcher, instance);
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "Helper scan failed", e);
                r = new BuildDoctor.Report();
            }
            final BuildDoctor.Report report = r;
            SwingUtilities.invokeLater(() -> {
                if (d.isDisplayable()) showFindings(report);
            });
        }, "GummerCraft helper scan");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ 2. що знайдено

    private void showFindings(final BuildDoctor.Report r) {
        lastFound = r;
        if (firstFound == null) firstFound = r;
        lastFixed = null;
        step(r.fixable() ? 1 : 2);
        body.removeAll();
        buttons.removeAll();
        if (r.findings.isEmpty()) {
            body.add(KidUi.tipRow(FunIcon.Kind.CHECK, tr("helper.allGood")), "wmin 0, gaptop 6");
        } else {
            body.add(LookUi.title(r.problems() > 0 ? tr("helper.found", r.problems()) : tr("helper.foundWarnings"), 16f), "gaptop 2");
            int n = 0;
            for (BuildDoctor.Finding f : r.findings) {
                if (n++ == MAX_ROWS) {
                    body.add(KidUi.text(tr("helper.more", r.findings.size() - MAX_ROWS), 12.5f, true), "wmin 0");
                    break;
                }
                body.add(findingRow(f, r), "wmin 0");
            }
        }
        if (r.fixable()) {
            body.add(LookUi.title(tr("helper.ask"), 15f), "gaptop 8");
            body.add(KidUi.text(tr("helper.askSub"), 13f, true), "wmin 0, w " + KidUi.W + "!");
            JButton no = closeButton("helper.no", "helper.noPlay", false);
            JButton go = KidUi.iconButton(LookUi.primary(new JButton(tr("helper.fix"))), FunIcon.Kind.WRENCH);
            go.putClientProperty("FlatLaf.styleClass", null);
            go.addActionListener(e -> {
                acts.add("fix");
                fix(r);
            });
            buttons.add(leftButtons(), "h 34!");
            buttons.add(no, "h 34!");
            buttons.add(go, "h 34!");
            d.getRootPane().setDefaultButton(go);
        } else {
            // «натисни кнопку біля неї»: у блокування Windows (#622) кнопки немає, порада вже в самому тексті
            boolean button = false;
            for (BuildDoctor.Finding f : r.findings) button |= !f.warning && f.kind != BuildDoctor.Kind.HORIZON_BLOCKED;
            if (button) body.add(KidUi.tipRow(FunIcon.Kind.HAND, tr("helper.manualOnly")), "wmin 0, gaptop 6");
            JButton close = closeButton("helper.close", "helper.play", true);
            buttons.add(leftButtons(), "h 34!");
            if (TRIAL && !launchMode && r.problems() == 0) {
                // 01.12.2026: пробний запуск і без лагодження («чи запускається моя збірка взагалі?»)
                buttons.add(trialButton(), "h 34!");
            } else {
                buttons.add(new JLabel(), "skip 0");
            }
            buttons.add(close, "h 34!");
            d.getRootPane().setDefaultButton(close);
        }
        refit();
    }

    /** Рядок знахідки: іконка за видом, текст і, де є, кнопка дії (виліт, місце, пам'ять). */
    private JPanel findingRow(BuildDoctor.Finding f, BuildDoctor.Report r) {
        FunIcon.Kind icon = f.warning ? FunIcon.Kind.CONFUSED : f.fixable ? FunIcon.Kind.WRENCH : FunIcon.Kind.HAND;
        JPanel row = new JPanel(Mig.of("insets 0, gap 10 0, fillx", "[][grow,fill][]", "[top]"));
        row.setOpaque(false);
        row.add(FunIcon.label(icon, 22));
        JButton action = null;
        if (f.kind == BuildDoctor.Kind.LAST_CRASH && r.crash != null) {
            action = LookUi.secondary(new JButton(tr("helper.action.crash")));
            final com.gummer.launcher.crash.CrashAnalyzer.Diagnosis crash = r.crash;
            action.addActionListener(e -> {
                d.dispose();
                com.gummer.launcher.crash.CrashDialog.launcher = launcher;
                com.gummer.launcher.crash.CrashDialog.show(owner, instance, crash, null);
            });
        } else if (f.kind == BuildDoctor.Kind.HORIZON_OLD || f.kind == BuildDoctor.Kind.HORIZON_NEEDS) {
            action = LookUi.secondary(new JButton(tr("hmods.button")));
            action.addActionListener(e -> {
                HorizonModsDialog.open(d, launcher, instance);
                scan();
            });
        } else if (f.kind == BuildDoctor.Kind.OLD_CONFIGS) {
            // 01.12.2026: лише показати; прибирає гравець сам, якщо впевнений
            action = LookUi.secondary(new JButton(tr("helper.action.openConfigs")));
            action.addActionListener(e -> SwingHelper.browseDir(new java.io.File(instance.getContentDir(), "config"), d));
        } else if (f.kind == BuildDoctor.Kind.DISK) {
            action = LookUi.secondary(new JButton(tr("helper.action.disk")));
            action.addActionListener(e -> DiskCheck.showCleanup(d, launcher, instance.getContentDir()));
        } else if (f.isChoice()) {
            // 01.12.2026 (власник: «нехай на це реагує ... повний помічник»): вибір одразу, ще до «Лагодити збірку»
            // (якщо гравець не вибере, «Лагодити збірку» спершу спробує сумісні версії, CompatFix)
            return choiceRow(f);
        } else if (f.kind == BuildDoctor.Kind.MEMORY && com.gummer.launcher.ui.UiHooks.instanceSettings != null) {
            action = LookUi.secondary(new JButton(tr("helper.action.memory")));
            action.addActionListener(e -> {
                d.dispose();
                com.gummer.launcher.ui.UiHooks.instanceSettings.run(owner, instance);
            });
        }
        int w = KidUi.W - 40 - (action != null ? action.getPreferredSize().width + 10 : 0);
        row.add(KidUi.text(f.text, 13.5f, false), "w " + w + "!, wmin 0, gaptop 2");
        if (action != null) row.add(action, "h 30!, aligny top");
        return row;
    }

    /**
     * 01.12.2026 (власник схвалив «вибір, який із двох несумісних модів лишити»): рядок несумісної пари з двома
     * кнопками «Лишити А» і «Лишити Б»; другий мод вимикається (файл лишається, увімкнути можна у «Моди»).
     */
    private JPanel choiceRow(BuildDoctor.Finding f) {
        final com.gummer.launcher.manage.PreLaunchCheck.Issue is = f.issue;
        JPanel row = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6, fillx", "[grow,fill]", ""));
        row.setOpaque(false);
        JPanel top = new JPanel(Mig.of("insets 0, gap 10 0, fillx", "[][grow,fill]", "[top]"));
        top.setOpaque(false);
        top.add(FunIcon.label(FunIcon.Kind.HAND, 22));
        top.add(KidUi.text(tr("helper.choice", is.mod, is.detail), 13.5f, false), "w " + (KidUi.W - 40) + "!, wmin 0, gaptop 2");
        row.add(top, "wmin 0");
        JPanel pick = new JPanel(Mig.of("insets 0 32 0 0, gap 8", "[][]", "[30!]"));
        pick.setOpaque(false);
        JButton keepA = LookUi.secondary(new JButton(tr("helper.keep", is.mod)));
        JButton keepB = LookUi.secondary(new JButton(tr("helper.keep", is.detail)));
        keepA.addActionListener(e -> keep(is, false));
        keepB.addActionListener(e -> keep(is, true));
        // 01.12.2026: межа в масштабі FlatLaf, як і шрифт кнопки (Linux з більшим шрифтом, flatlaf.uiScale): без цього
        // на 1.75 «Залишити EntityCulling» обрізалось до «Залишити Entity...». На 100% межа та сама
        int keepMax = com.formdev.flatlaf.util.UIScale.scale(KidUi.W / 2 - 24);
        pick.add(keepA, "h 30!, wmax " + keepMax);
        pick.add(keepB, "h 30!, wmax " + keepMax);
        row.add(pick, "wmin 0");
        return row;
    }

    private void keep(com.gummer.launcher.manage.PreLaunchCheck.Issue is, boolean keepOther) {
        acts.add("keep");
        try {
            String off = BuildDoctor.keepOne(instance, is, keepOther);
            com.gummer.launcher.popup.ShowNotification.showNotification(LauncherFrameFlat.rootFrame, LauncherFrameFlat.class,
                    com.gummer.launcher.popup.Notification.Type.SUCCESS, tr("helper.kept", keepOther ? is.detail : is.mod, off));
        } catch (java.io.IOException e) {
            log.log(Level.WARNING, "Helper: keep one mod failed", e);
            SwingHelper.showErrorDialog(d, tr("helper.keepFailed", String.valueOf(e.getLocalizedMessage())), tr("helper.windowTitle"));
        }
        if (changed != null) changed.run();
        scan();
    }

    /** Ліві кнопки ряду: «Повернути як було» (якщо є знімок) і «Поділитися звітом» (якщо є підтримка). */
    private JPanel leftButtons() {
        JPanel p = new JPanel(Mig.of("insets 0, gap 8", "[][]", "[34!]"));
        p.setOpaque(false);
        p.add(restoreButton(), "h 34!, hidemode 3");
        final com.gummer.launcher.ui.UiHooks.Support support = com.gummer.launcher.ui.UiHooks.support;
        if (support != null) {
            JButton share = LookUi.secondary(new JButton(tr("helper.share")));
            share.setToolTipText(tr("helper.shareTip"));
            share.addActionListener(e -> {
                String text = BuildDoctor.reportText(instance, lastFound, lastFixed);
                acts.add("share");
                d.dispose();
                BuildDoctor.Report now = lastFixed != null && lastFixed.after != null ? lastFixed.after : lastFound;
                boolean quiet = (now == null || now.problems() == 0) && (lastFixed == null || lastFixed.failed.isEmpty());
                // проблем немає: зі звіту не видно, з чим гравець прийшов, місце для його слів перед звітом
                support.open(owner, com.gummer.launcher.support.SupportService.defaultTopic(instance), quiet ? "\n\n" + text : text, instance);
                if (quiet) SupportDialog.needOwnWords();
            });
            p.add(share, "h 34!");
        }
        return p;
    }

    /** «Повернути як було»: лише якщо є знімок останнього «Лагодити збірку». */
    private JButton restoreButton() {
        JButton b = LookUi.secondary(new JButton(tr("helper.restore")));
        b.setToolTipText(tr("helper.restoreTip"));
        b.setVisible(BuildDoctor.Snapshot.usable(instance)); // 11.12.2026: лише коли моди знімка цілі
        b.addActionListener(e -> {
            if (!SwingHelper.confirmDialog(d, tr("helper.restoreConfirm", instance.getTitle()), tr("helper.restore"))) return;
            acts.add("restore");
            busy(tr("helper.restoring"));
            refit();
            Thread t = new Thread(() -> {
                String err = null;
                try {
                    BuildDoctor.Snapshot.restore(instance);
                } catch (Exception ex) {
                    log.log(Level.WARNING, "Helper restore failed", ex);
                    err = String.valueOf(ex.getLocalizedMessage());
                }
                final String error = err;
                SwingUtilities.invokeLater(() -> {
                    if (changed != null) changed.run();
                    if (error != null) SwingHelper.showErrorDialog(d, tr("helper.restoreFailed", error), tr("helper.restore"));
                    else com.gummer.launcher.popup.ShowNotification.showNotification(LauncherFrameFlat.rootFrame, LauncherFrameFlat.class,
                            com.gummer.launcher.popup.Notification.Type.SUCCESS, tr("helper.restored", instance.getTitle()));
                    afterChange(false);
                });
            }, "GummerCraft helper restore");
            t.setDaemon(true);
            t.start();
        });
        return b;
    }

    // ------------------------------------------------------------------ 3. лагоджу

    private void fix(final BuildDoctor.Report before) {
        fix(before, false, null);
    }

    /** {@code again}: друге коло після вильоту на пробному запуску; {@code note}: рядок про той виліт над підсумком. */
    private void fix(final BuildDoctor.Report before, final boolean again, final String note) {
        step(1);
        final JLabel status = busy(tr("helper.fixing"));
        refit();
        Thread t = new Thread(() -> {
            BuildDoctor.Result res;
            try {
                res = BuildDoctor.fix(launcher, instance, before, s -> SwingUtilities.invokeLater(() -> status.setText(s)), again);
            } catch (InterruptedException e) {
                return;
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "Helper fix failed", e);
                res = new BuildDoctor.Result();
                res.failed.add(tr("helper.fail.unexpected", String.valueOf(e.getLocalizedMessage())));
                res.after = BuildDoctor.scan(launcher, instance);
            }
            final BuildDoctor.Result result = res;
            SwingUtilities.invokeLater(() -> {
                if (changed != null) changed.run();
                if (!d.isDisplayable()) return;
                showResult(result);
                if (note != null) {
                    body.add(KidUi.tipRow(FunIcon.Kind.CONFUSED, note), "wmin 0, gaptop 4", 0);
                    refit();
                }
                // 01.12.2026: пробний запуск (крок 4): лише з ключа (з «Запуску» гра і так стартує) і лише коли відомих
                // помічнику проблем не лишилось (інакше гра впаде на них же)
                final boolean trial = AUTO_TRIAL && !launchMode && (result.after == null || result.after.problems() == 0);
                // новий завантажувач чи Java ставляться встановленням збірки, одразу, щоб гравець не чекав на «Грати»
                // у режимі запуску встановлює сам запуск після «Грати» (два встановлення разом не можна)
                if (result.needsInstall && !launchMode) {
                    InstanceManageDialog.installOnly(d, launcher, instance, () -> {
                        if (changed != null) changed.run();
                        afterChange(true);
                        if (trial) startTrial();
                    });
                } else if (trial && !result.done.isEmpty()) {
                    startTrial();
                }
            });
        }, "GummerCraft helper fix");
        t.setDaemon(true);
        t.start();
    }

    /** Після встановлення чи «Повернути як було»: перевірити ще раз і показати, що лишилось. */
    private void afterChange(boolean keepResult) {
        if (!d.isDisplayable()) return;
        if (!keepResult) {
            scan();
            return;
        }
        // підсумок лишається на екрані; рядок «Встановлено» додається внизу
        body.add(KidUi.tipRow(FunIcon.Kind.CHECK, tr("helper.installed")), "wmin 0");
        refit();
    }

    // ------------------------------------------------------------------ 4. підсумок

    private void showResult(final BuildDoctor.Result res) {
        lastFixed = res;
        fixedAll.addAll(res.fixed);
        step(2);
        body.removeAll();
        buttons.removeAll();
        BuildDoctor.Report after = res.after != null ? res.after : new BuildDoctor.Report();
        if (!res.done.isEmpty()) {
            body.add(LookUi.title(tr("helper.doneTitle", res.done.size()), 16f), "gaptop 2");
            addRows(res.done, FunIcon.Kind.CHECK);
        }
        if (!res.failed.isEmpty()) {
            body.add(LookUi.title(tr("helper.failedTitle"), 15f), "gaptop 6");
            addRows(res.failed, FunIcon.Kind.CONFUSED);
            // 13.12.2026 (тікет #399): мод є на CurseForge під іншою назвою (warborn це «Warborn Resurgence») або автор
            // дозволяє качати його лише з сайту. Пошук на сайті і підказка, куди подіти файл
            for (final String id : res.notFound) {
                JButton look = LookUi.secondary(new JButton(tr("helper.searchCurse", id)));
                look.setToolTipText(tr("helper.searchCurseTip"));
                look.addActionListener(e -> com.skcraft.launcher.swing.SwingHelper.openURL(
                        "https://www.curseforge.com/minecraft/search?class=mc-mods&search=" + id.replace('_', '+'), d));
                body.add(look, "wmin 0, gaptop 2, growx 0");
                JButton mr = LookUi.secondary(new JButton(tr("helper.searchModrinth", id))); // 29.12.2026: і навпаки
                mr.setToolTipText(tr("helper.searchModrinthTip"));
                mr.addActionListener(e -> com.skcraft.launcher.swing.SwingHelper.openURL(
                        "https://modrinth.com/discover/mods?q=" + id.replace('_', '+'), d));
                body.add(mr, "wmin 0, gaptop 2, growx 0");
            }
            if (!res.notFound.isEmpty()) body.add(KidUi.text(tr("helper.searchCurseHint"), 12.5f, true), "wmin 0, w " + KidUi.W + "!, gaptop 2");
        }
        boolean modsLeft = false;
        if (after.problems() > 0) {
            body.add(LookUi.title(tr("helper.leftTitle", after.problems()), 15f), "gaptop 6");
            int n = 0;
            for (BuildDoctor.Finding f : after.findings) {
                if (f.warning) continue;
                if (f.kind == BuildDoctor.Kind.MODS && !f.isChoice()) modsLeft = true;
                if (n++ < MAX_ROWS) body.add(findingRow(f, after), "wmin 0");
            }
            if (n > MAX_ROWS) body.add(KidUi.text(tr("helper.more", n - MAX_ROWS), 12.5f, true), "wmin 0");
        } else if (res.failed.isEmpty()) {
            body.add(KidUi.tipRow(FunIcon.Kind.PARTY, res.done.isEmpty() ? tr("helper.allGood") : tr("helper.fixedAll")), "wmin 0, gaptop 6");
        }
        if (res.needsInstall) body.add(KidUi.tipRow(FunIcon.Kind.BOX, tr(launchMode ? "helper.needsInstallPlay" : "helper.needsInstall")), "wmin 0, gaptop 4");
        if (res.snapshot != null) body.add(KidUi.text(tr("helper.snapshotNote"), 12.5f, true), "wmin 0, w " + KidUi.W + "!, gaptop 6");

        buttons.add(leftButtons(), "h 34!");
        if (modsLeft) {
            JButton off = LookUi.secondary(new JButton(tr("helper.disableLeft")));
            off.setToolTipText(tr("helper.disableLeftTip"));
            off.addActionListener(e -> {
                int n = BuildDoctor.disableLeft(instance);
                if (changed != null) changed.run();
                com.gummer.launcher.popup.ShowNotification.showNotification(LauncherFrameFlat.rootFrame, LauncherFrameFlat.class,
                        com.gummer.launcher.popup.Notification.Type.SUCCESS, tr("helper.disabled", n));
                scan();
            });
            buttons.add(off, "h 34!");
        } else {
            buttons.add(new JLabel(), "skip 0");
        }
        JButton close = closeButton("helper.close", "helper.play", true);
        buttons.add(close, "h 34!");
        d.getRootPane().setDefaultButton(close);
        refit();
    }

    // ------------------------------------------------------------------ 5. пробний запуск

    /** «Перевірити запуск»: пробний запуск без лагодження. */
    private JButton trialButton() {
        final JButton b = LookUi.secondary(new JButton(tr("helper.trial.button")));
        b.setToolTipText(tr("helper.trial.buttonTip"));
        b.addActionListener(e -> {
            b.setEnabled(false);
            startTrial();
        });
        return b;
    }

    /**
     * 01.12.2026: пробний запуск ({@link com.gummer.launcher.manage.TrialLaunch}): блок з таймером і «Пропустити» внизу
     * підсумку. Виліт, а новий скан знаходить, що лагодити: ще одне коло лагодження і проба знову (не більше двох кіл).
     */
    private void startTrial() {
        if (!d.isDisplayable()) return;
        trialSkip = false;
        final int limit = com.gummer.launcher.manage.TrialLaunch.timeoutSeconds(instance);
        final JPanel box = new JPanel(Mig.of("insets 0, wrap 1, gap 0 4, fillx", "[grow,fill]", ""));
        box.setOpaque(false);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        box.add(bar, "h 8!, gaptop 4");
        JPanel row = new JPanel(Mig.of("insets 0, gap 10 0, fillx", "[grow,fill][]", "[30!]"));
        row.setOpaque(false);
        final JLabel status = com.gummer.launcher.look.Loading.autoDots(new JLabel(tr("helper.trial.preparing")));
        status.setForeground(LookTheme.palette().text2);
        row.add(status, "wmin 0");
        final JButton skip = LookUi.secondary(new JButton(tr("helper.trial.skip")));
        skip.addActionListener(e -> {
            trialSkip = true;
            skip.setEnabled(false);
        });
        row.add(skip, "h 30!");
        box.add(row, "wmin 0");
        box.add(KidUi.text(tr("helper.trial.note", limit / 60), 12.5f, true), "wmin 0, w " + KidUi.W + "!");
        body.add(box, "wmin 0, gaptop 6");
        refit();
        Thread t = new Thread(() -> {
            final com.gummer.launcher.manage.TrialLaunch.Result r = com.gummer.launcher.manage.TrialLaunch.run(launcher, instance,
                    s -> SwingUtilities.invokeLater(() -> status.setText(tr("helper.trial.running", mmss(s)))),
                    () -> trialSkip);
            SwingUtilities.invokeLater(() -> trialDone(box, r));
        }, "GummerCraft helper trial launch");
        t.setDaemon(true);
        t.start();
    }

    private void trialDone(JPanel box, final com.gummer.launcher.manage.TrialLaunch.Result r) {
        if (changed != null) changed.run();
        if (!d.isDisplayable()) return;
        body.remove(box);
        switch (r.outcome) {
            case MENU:
                body.add(KidUi.tipRow(FunIcon.Kind.PARTY, tr("helper.trial.menu", mmss(r.seconds))), "wmin 0, gaptop 6");
                break;
            case CRASH:
                final String title = r.crash != null ? com.gummer.launcher.crash.CrashDialog.titleOf(r.crash) : tr("helper.trial.crashUnknown");
                if (trialRound < TRIAL_ROUNDS) {
                    // що з вильоту помічник уміє лагодити сам (новий скан бачить і свіжу відмітку вильоту)
                    body.add(busyRow(tr("helper.trial.rescan")), "wmin 0, gaptop 6");
                    refit();
                    Thread t = new Thread(() -> {
                        BuildDoctor.Report again;
                        try {
                            again = BuildDoctor.scan(launcher, instance);
                        } catch (RuntimeException e) {
                            log.log(Level.WARNING, "Helper rescan after the trial failed", e);
                            again = null;
                        }
                        final BuildDoctor.Report rep = again;
                        SwingUtilities.invokeLater(() -> {
                            if (!d.isDisplayable()) return;
                            if (rep != null && rep.fixable()) {
                                trialRound++;
                                fix(rep, true, tr("helper.trial.crashAgain", title));
                            } else {
                                trialCrashRow(title, r);
                            }
                        });
                    }, "GummerCraft helper rescan");
                    t.setDaemon(true);
                    t.start();
                    return;
                }
                trialCrashRow(title, r);
                return;
            case TIMEOUT:
                body.add(KidUi.tipRow(FunIcon.Kind.CONFUSED, tr("helper.trial.timeout", com.gummer.launcher.manage.TrialLaunch.timeoutSeconds(instance) / 60)), "wmin 0, gaptop 6");
                break;
            case BUSY:
                body.add(KidUi.tipRow(FunIcon.Kind.HAND, tr("helper.trial.busy")), "wmin 0, gaptop 6");
                break;
            case ERROR:
                // бракує файлів гри (Runner, як і «Запуск», тоді знімає позначку «встановлено»): доставити і спробувати
                // ще раз, один раз
                if (!instance.isInstalled() && !trialInstalled && !launcher.getInstances().isOffline()) {
                    trialInstalled = true;
                    body.add(KidUi.tipRow(FunIcon.Kind.BOX, tr("helper.trial.installing")), "wmin 0, gaptop 6");
                    refit();
                    InstanceManageDialog.installOnly(d, launcher, instance, () -> {
                        if (changed != null) changed.run();
                        startTrial();
                    });
                    return;
                }
                body.add(KidUi.tipRow(FunIcon.Kind.CONFUSED, tr("helper.trial.error", String.valueOf(r.error))), "wmin 0, gaptop 6");
                break;
            default:
                body.add(KidUi.text(tr("helper.trial.skipped"), 12.5f, true), "wmin 0, gaptop 6");
        }
        refit();
    }

    /** Виліт на пробі, який помічник сам не лагодить: причина і кнопка «Що сталося» (вікно вильоту). */
    private void trialCrashRow(String title, final com.gummer.launcher.manage.TrialLaunch.Result r) {
        for (Component c : body.getComponents()) if ("busyRow".equals(c.getName())) body.remove(c);
        JPanel row = new JPanel(Mig.of("insets 0, gap 10 0, fillx", "[][grow,fill][]", "[top]"));
        row.setOpaque(false);
        row.add(FunIcon.label(FunIcon.Kind.CONFUSED, 22));
        JButton why = null;
        if (r.crash != null) {
            why = LookUi.secondary(new JButton(tr("helper.action.crash")));
            why.addActionListener(e -> {
                d.dispose();
                com.gummer.launcher.crash.CrashDialog.launcher = launcher;
                com.gummer.launcher.crash.CrashDialog.show(owner, instance, r.crash, null);
            });
        }
        int w = KidUi.W - 40 - (why != null ? why.getPreferredSize().width + 10 : 0);
        row.add(KidUi.text(tr("helper.trial.crash", title), 13.5f, false), "w " + w + "!, wmin 0, gaptop 2");
        if (why != null) row.add(why, "h 30!, aligny top");
        body.add(row, "wmin 0, gaptop 6");
        refit();
    }

    private JPanel busyRow(String text) {
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, gap 0 4, fillx", "[grow,fill]", ""));
        p.setOpaque(false);
        p.setName("busyRow");
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        p.add(bar, "h 8!");
        JLabel l = new JLabel(text);
        l.setForeground(LookTheme.palette().text2);
        p.add(l, "wmin 0");
        return p;
    }

    private static String mmss(int s) {
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }

    private void addRows(List<String> lines, FunIcon.Kind icon) {
        int n = 0;
        for (String s : lines) {
            if (n++ == MAX_ROWS) {
                body.add(KidUi.text(tr("helper.more", lines.size() - MAX_ROWS), 12.5f, true), "wmin 0");
                break;
            }
            body.add(KidUi.tipRow(icon, s), "wmin 0");
        }
    }
}
