/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.LauncherImport;
import com.gummer.launcher.manage.WorldImport;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.SharedLocale;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Перший запуск нової установки (25.12.2026, гаммер: «Новачків багато, і вони весь час плакають», «не всі розуміють як
 * імпортувати збірку»). Лаунчер спершу шукає збірки і світи інших лаунчерів. Знайшов: питає, що перенести, чи почати
 * з нової збірки. Не знайшов: одразу майстер нової збірки ({@link BuildWizard}), у якому на першому кроці теж є
 * «Перенести з іншого лаунчера». Показується один раз, хрестик теж відповідь. 01.01.2027: тут же
 * обирають диск ({@link DiskPick}), а пропозиції Акаунта ГК одразу за майстром більше немає: увійти кличуть самі розділи.
 *
 * <p>Нову установку впізнає {@link WhatsNew#showIfUpdated}: немає ні запису про показану версію, ні збірок. Хто оновився,
 * цього вікна не бачить. Без списку версій (немає інтернету) запитання чекає наступного запуску.</p>
 */
public final class FirstRun {

    private static final Logger log = Logger.getLogger(FirstRun.class.getName());
    /** Нова установка ще не відповіла. */
    private static final String WAITS = "first.waits";
    static final String BUILDS = "builds", WORLDS = "worlds", NEW = "new";

    private static boolean wanted, listReady, open, asks, offered;
    /** Що показати, коли питання першого запуску зникне з екрана. */
    private static Runnable next;

    private FirstRun() {
    }

    /** Після появи головного вікна. {@code fresh}: щойно встановлений лаунчер без жодної збірки. */
    static void start(Launcher launcher, boolean fresh, boolean hasBuilds) {
        boolean preview = XmasGift.preview("first");
        if (fresh) LauncherPrefs.set(WAITS, true);
        if (!preview && (hasBuilds || !LauncherPrefs.getBoolean(WAITS, false))) return;
        wanted = asks = true;
        go(launcher);
    }

    /** Головне вікно прочитало список збірок (кожен вигляд кличе це сам). */
    static void ready(Launcher launcher) {
        listReady = true;
        go(launcher);
        // хто закрив перше вікно без відповіді, обере диск у майстрі, коли відкриє його пізніше
        if (!offered && launcher != null && !asks()) launcher.getExecutor().submit(() -> DiskPick.look(launcher));
        if (offered || launcher == null) return;
        offered = true;
        BuildOffer.maybe(launcher);
        ShortcutOffer.maybe(launcher); // 28.12.2026: звідси, бо картку ярлика кликав лише один вигляд з трьох
    }

    /** У цьому запуску було чи буде запитання першого запуску. */
    static boolean asks() {
        return asks || LauncherPrefs.getBoolean(WAITS, false);
    }

    /** Питання зараз на екрані: разові пропозиції зачекають. */
    static boolean showing() {
        return wanted || open;
    }

    /** 30.12.2026: одразу, а якщо перший запуск саме питає, то після нього. Потік Swing. */
    static void after(Runnable then) {
        if (showing()) next = then;
        else then.run();
    }

    private static void over() {
        open = false;
        final Runnable r = next;
        next = null;
        if (r != null) whenCalm(r);
    }

    private static void go(final Launcher launcher) {
        if (!wanted || !listReady || launcher == null) return;
        if (launcher.getInstances().isOffline() || com.gummer.launcher.manage.GameMigrate.versions(launcher, "fabric").isEmpty()) {
            wanted = false; // без інтернету ні створити, ні перенести: наступного разу
            log.info("First run: offline or no version list, waiting for the next start");
            over();
            return;
        }
        wanted = false;
        open = true;
        launcher.getExecutor().submit(() -> {
            final List<LauncherImport.Found> builds = new ArrayList<LauncherImport.Found>();
            final List<WorldImport.Found> worlds = new ArrayList<WorldImport.Found>();
            try {
                builds.addAll(LauncherImport.scan());
                for (WorldImport.Found w : WorldImport.scan(builds)) if (w.problem == null) worlds.add(w);
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "First run: scan failed", e);
            }
            DiskPick.look(launcher);
            log.info("First run: " + builds.size() + " builds and " + worlds.size() + " worlds in other launchers");
            SwingUtilities.invokeLater(() -> whenCalm(() -> ask(launcher, builds, worlds)));
        });
    }

    /** Коли на екрані немає іншого вікна з питанням (тека без запису, оновлення). */
    private static void whenCalm(final Runnable then) {
        final Timer t = new Timer(300, null);
        t.addActionListener(e -> {
            for (Window w : Window.getWindows()) if (w instanceof Dialog && w.isVisible() && ((Dialog) w).isModal()) return;
            t.stop();
            then.run();
        });
        t.start();
    }

    /** Що запропонувати. Порожньо: переносити нічого, одразу нова збірка. */
    static List<String> choices(int builds, int worlds) {
        if (builds == 0 && worlds == 0) return new ArrayList<String>();
        List<String> out = new ArrayList<String>();
        if (builds > 0) out.add(BUILDS);
        if (worlds > 0) out.add(WORLDS);
        out.add(NEW);
        return out;
    }

    /** Назви лаунчерів, де щось знайшлось: «TLauncher, CurseForge». */
    static String sources(List<LauncherImport.Found> builds) {
        Set<String> names = new LinkedHashSet<String>();
        for (LauncherImport.Found f : builds) if (f.source != null) names.add(f.source);
        return String.join(", ", names);
    }

    /** Відповідь першого вікна для події ({@code -}: вікна не було, одразу майстер). */
    private static String picked = "-";

    private static void ask(Launcher launcher, List<LauncherImport.Found> builds, List<WorldImport.Found> worlds) {
        final long at = System.currentTimeMillis();
        picked = "-";
        BuildWizard.reached = 0;
        BuildWizard.ended = "-";
        try {
            build(launcher, builds, worlds);
        } finally {
            over();
            com.gummer.launcher.stats.LaunchStats.firstRun(launcher, "start", "c", picked, "s", String.valueOf(BuildWizard.reached), "r", BuildWizard.ended,
                    "d", DiskPick.said, "t", String.valueOf((System.currentTimeMillis() - at) / 1000));
        }
    }

    private static void build(Launcher launcher, List<LauncherImport.Found> builds, List<WorldImport.Found> worlds) {
        LauncherPrefs.set(WAITS, false);
        final Window owner = CommunityDock.mainWindow();
        String[] what = {null};
        List<String> choices = choices(builds.size(), worlds.size());
        if (choices.isEmpty()) {
            if (BuildWizard.open(true)) FirstReady.expect();
            else bye();
            return;
        }
        what[0] = choose(owner, launcher, choices, sources(builds), builds.size(), worlds.size());
        log.info("First run: " + (what[0] == null ? "closed" : what[0]));
        picked = what[0] == null ? "closed" : what[0];
        if (NEW.equals(what[0])) DiskPick.shown(); // 02.01.2027: перейде на диск майстер, коли збірку справді створено
        else if (what[0] != null) DiskPick.answered(owner, launcher);
        if (what[0] != null && !NEW.equals(what[0])) FirstReady.expect();
        if (BUILDS.equals(what[0])) {
            if (UiHooks.importBuilds != null) UiHooks.importBuilds.run();
        } else if (WORLDS.equals(what[0])) {
            WorldImportDialog.show(owner, launcher, null, name -> {
                NewBuildQuiz.moved(launcher, name, 0, true);
                if (UiHooks.installNew != null) UiHooks.installNew.accept(name, () -> {
                });
            }, null);
        } else if (NEW.equals(what[0])) {
            if (BuildWizard.open(false)) FirstReady.expect();
        }
        else bye();
    }

    /** Закрив без відповіді: де знайти перенесення потім. */
    private static void bye() {
        Toasts.quiet(FunIcon.Kind.HAND, tr("first.bye"), tr("first.later"), null);
    }

    private static String choose(Window owner, Launcher launcher, List<String> choices, String from, int builds, int worlds) {
        final JDialog d = new JDialog(owner, tr("first.window"), Dialog.ModalityType.DOCUMENT_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        final String[] answer = {null};
        JPanel p = KidUi.column();
        p.add(KidUi.header(FunIcon.Kind.HAND, tr("first.title"), tr("first.sub", from)));
        DiskPick.addRow(p, launcher, "gaptop 2");
        int n = choices.size(), w = (KidUi.W - 10 * (n - 1)) / n;
        final KidUi.Tile[] top = {null};
        JPanel grid = new JPanel(Mig.of("insets 0, gap 10, fill", "", "[grow,fill]"));
        grid.setOpaque(false);
        for (final String c : choices) {
            KidUi.Tile t = BUILDS.equals(c) ? new KidUi.Tile(FunIcon.Kind.BOX, tr("first.builds"), tr("first.builds.sub", builds), w)
                    : WORLDS.equals(c) ? new KidUi.Tile(FunIcon.Kind.GRASS, tr("first.worlds"), tr("first.worlds.sub", worlds), w)
                    : new KidUi.Tile(FunIcon.Kind.ROCKET, tr("first.new"), tr("first.new.sub"), w);
            grid.add(t.onClick(() -> {
                answer[0] = c;
                d.dispose();
            }), "wmin 0, w " + w + "!");
            if (top[0] == null) top[0] = t;
        }
        p.add(grid, "gaptop 6");
        p.add(KidUi.tipRow(FunIcon.Kind.COPY, tr("first.space")), "gaptop 4");
        p.add(KidUi.tipRow(FunIcon.Kind.HOUSE, tr("first.later")));
        JButton skip = LookUi.secondary(new JButton(tr("first.skip")));
        skip.addActionListener(e -> d.dispose());
        JPanel row = new JPanel(Mig.of("insets 0", "push[]", "[34!]"));
        row.setOpaque(false);
        row.add(skip, "h 34!");
        p.add(row, "gaptop 4, gapbottom 4");
        d.setContentPane(p);
        LookUi.decorate(d, owner);
        KidUi.refit(d);
        SwingUtilities.invokeLater(top[0]::requestFocusInWindow); // а не «Змінити» в рядку диска
        SwingUtilities.invokeLater(() -> KidUi.refit(d)); // підписи плиток знають свою висоту лише після показу
        d.setVisible(true);
        return answer[0];
    }

    private static String tr(String key, Object... args) {
        return args.length == 0 ? SharedLocale.tr(key) : SharedLocale.tr(key, args);
    }
}
