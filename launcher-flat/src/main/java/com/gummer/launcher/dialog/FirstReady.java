/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.ui.UiHooks;
import com.gummer.launcher.util.DesktopShortcut;
import com.gummer.launcher.util.RunningGame;
import com.skcraft.launcher.Configuration;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.persistence.Persistence;

import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 01.01.2027: «Готово!» і велика кнопка «Грати», коли нова установка поставила свою найпершу збірку. За 15-28.12 збірку
 * встановили, але гру в перший день не запустили 149 нових гравців з 2 623: лаунчер казав про це сповіщенням, а
 * досить було клацнути будь-де, поки йде завантаження, і зникало навіть вікно «Усе готово!» ({@link Fetch#quiet}).
 *
 * <p>Раз у житті установки. Вікно чекає, доки гравець повернеться в лаунчер, і не лягає поверх іншого вікна чи гри.
 * Звідки прийшла збірка (майстер, каталог, файл, перенесення), не має значення: усе закінчується в
 * {@link InstanceManageDialog#installOnly}. Хто натиснув «Запуск» ще до встановлення, вікна не бачить: гра стартує і так.</p>
 */
final class FirstReady {

    private static final Logger log = Logger.getLogger(FirstReady.class.getName());
    static final String KEY = "first.ready";
    private static final String WAIT = "wait", DONE = "done";

    /** Що сказати про цю збірку, крім «готово». */
    static final class Notes {
        /** Набори модів, які не встановились: рядки {@link NewBuildQuiz}. */
        final List<String[]> sets;
        /** Скільки збірок перенесено разом з нею. */
        final int others;
        /** «Гра з другом»: спершу її помічник. */
        final boolean friend;

        Notes(List<String[]> sets, int others, boolean friend) {
            this.sets = sets;
            this.others = others;
            this.friend = friend;
        }
    }

    private static final Map<String, Notes> NOTES = new ConcurrentHashMap<String, Notes>();
    /** Гравець уже створює чи переносить збірку: вікно буде, і картка ярлика зараз зайва. */
    private static boolean expected;
    private static Timer coming;

    private FirstReady() {
    }

    /** Щойно встановлений лаунчер без збірок. */
    static void fresh() {
        LauncherPrefs.set(KEY, WAIT);
    }

    static boolean waits() {
        return WAIT.equals(LauncherPrefs.getString(KEY, ""));
    }

    static void expect() {
        expected = true;
    }

    static boolean expected() {
        return expected && waits();
    }

    /** Гра запущена: «Готово!» вже ні до чого. */
    static void played() {
        if (waits()) LauncherPrefs.set(KEY, DONE);
    }

    static void note(Instance in, Notes n) {
        NOTES.put(in.getName(), n);
    }

    /** Збірку встановлено. @return true: про це скаже це вікно, сповіщення не треба */
    static boolean takes(final Launcher launcher, final Instance in) {
        if (!waits() || launcher == null || in == null || coming != null) return false;
        final boolean[] told = {false};
        coming = new Timer(250, null);
        coming.addActionListener(e -> {
            if (!waits() || RunningGame.any()) {
                stop();
                return;
            }
            Window main = CommunityDock.mainWindow();
            if (main == null || !main.isShowing()) return;
            if (KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() == null) {
                // гравець в іншій програмі: сповіщення зараз, а вікно, коли повернеться
                if (!told[0]) Fetch.ready(in);
                told[0] = true;
                return;
            }
            if (ProgressDialog.isBusy() || covered()) return;
            stop();
            show(main, launcher, in);
        });
        coming.start();
        return true;
    }

    private static void stop() {
        if (coming != null) coming.stop();
        coming = null;
    }

    /** На екрані інше вікно з питанням. */
    static boolean covered() {
        for (Window w : Window.getWindows()) if (w instanceof Dialog && w.isVisible() && ((Dialog) w).isModal()) return true;
        return false;
    }

    private static void show(Window owner, final Launcher launcher, final Instance in) {
        LauncherPrefs.set(KEY, DONE);
        final Notes n = NOTES.remove(in.getName());
        final long at = System.currentTimeMillis();
        final String title = in.getTitle() == null ? in.getName() : in.getTitle();
        final JDialog d = new JDialog(owner, tr("ready.window"), Dialog.ModalityType.DOCUMENT_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        final String[] answer = {"x"};
        JPanel p = KidUi.column();
        p.add(FunIcon.label(FunIcon.Kind.PARTY, 84), "growx 0, alignx center");
        p.add(LookUi.title(tr("ready.title"), 30f), "growx 0, alignx center, gaptop 2");
        p.add(new KidUi.CenterNote(tr("ready.sub", title), KidUi.W - 60, 15f), "growx 0, alignx center, w " + (KidUi.W - 60) + "!");
        if (n != null) {
            for (String[] r : n.sets) if (!"ok".equals(r[0])) p.add(KidUi.tipRow("fail".equals(r[0]) ? FunIcon.Kind.CONFUSED : FunIcon.Kind.HAND, r[1]));
            if (n.others > 0) p.add(KidUi.tipRow(FunIcon.Kind.BOX, tr("final.others", n.others)));
            if (n.friend) p.add(KidUi.tipRow(FunIcon.Kind.FRIENDS, tr("ready.friend")));
        }
        JButton play = KidUi.iconButton(LookUi.primary(new JButton(tr("ready.play"))), FunIcon.Kind.PLAY);
        play.setFont(com.gummer.launcher.util.Fonts.derive(play.getFont(), Font.BOLD, 20f));
        play.addActionListener(e -> {
            answer[0] = "play";
            d.dispose();
        });
        p.add(play, "h 58!, gaptop 8");
        final JCheckBox link = DesktopShortcut.available() && !DesktopShortcut.onDesktop() ? new JCheckBox(tr("ready.shortcut"), true) : null;
        if (link != null) {
            link.setOpaque(false);
            link.setFont(link.getFont().deriveFont(13.5f));
            p.add(link, "growx 0, alignx center, gaptop 4");
        }
        JButton later = LookUi.secondary(new JButton(tr("first.skip")));
        later.addActionListener(e -> {
            answer[0] = "later";
            d.dispose();
        });
        p.add(later, "growx 0, alignx center, h 34!, gaptop 2, gapbottom 2");
        d.setContentPane(p);
        LookUi.decorate(d, owner);
        d.getRootPane().setDefaultButton(play);
        SwingUtilities.invokeLater(play::requestFocusInWindow);
        KidUi.refit(d);
        SwingUtilities.invokeLater(() -> KidUi.refit(d));
        d.setVisible(true);

        boolean tick = link != null && link.isSelected();
        log.info("First build ready: " + answer[0] + (link == null ? "" : ", shortcut " + tick));
        com.gummer.launcher.stats.LaunchStats.firstRun(launcher, "ready", "r", answer[0], "k", link == null ? "-" : tick ? "1" : "0",
                "t", String.valueOf((System.currentTimeMillis() - at) / 1000));
        if (!"x".equals(answer[0]) && link != null) shortcut(launcher, tick);
        if (!"play".equals(answer[0])) return;
        if (n != null && n.friend && UiHooks.friendPlay != null) {
            // як «Граємо!» в NewBuildQuiz: гру запускаємо ми, помічник лише позначає збірку (тікет #300)
            com.gummer.launcher.lan.LanAgent.launchFollows = true;
            try {
                UiHooks.friendPlay.run(owner, in);
            } finally {
                com.gummer.launcher.lan.LanAgent.launchFollows = false;
            }
        }
        Fetch.play(in);
    }

    /** Відповідь про ярлик тут остаточна: окрема картка ({@link ShortcutOffer}) більше не питає. */
    private static void shortcut(Launcher launcher, boolean make) {
        Configuration c = launcher.getConfig();
        c.setShortcutOffer(ShortcutOffer.ANSWERED);
        Persistence.commitAndForget(c);
        if (!make) return;
        new Thread(() -> {
            if (!DesktopShortcut.tryCreate(tr("shortcut.description")))
                Toasts.quiet(FunIcon.Kind.CONFUSED, tr("settings.shortcut.title"), tr("settings.shortcut.failed"), null);
        }, "shortcut-create").start();
    }
}
