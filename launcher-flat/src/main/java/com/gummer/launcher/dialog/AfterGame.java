/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.ui.UiHooks;
import com.gummer.launcher.util.RunningGame;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import java.awt.*;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 01.01.2027 (відгук «забагато вспливашок», гаммер: «Їх потрібно зробити компактними під ситуацію»): одна картка «Що
 * далі?», коли новий гравець повернувся зі своєї першої гри: моди, друзі, «Спільнота». Раніше про це казали три речі ще
 * до першої гри: виноска над «Керуванням збіркою», затемнення з розділами і виноска на палітрі.
 *
 * <p>Один раз. Після вильоту не з'являється: там гравця чекає вікно з причиною, а картка почекає наступної гри.</p>
 */
final class AfterGame {

    private static final Logger log = Logger.getLogger(AfterGame.class.getName());
    static final String KEY = "after.game";
    private static final String WAIT = "wait", DONE = "done";
    private static final int STEP_MS = 300, CALM = 7;

    private AfterGame() {
    }

    /** Щойно встановлений лаунчер без збірок. */
    static void fresh() {
        LauncherPrefs.set(KEY, WAIT);
    }

    /** Щойно встановлений лаунчер, у якому ще не грали. Кличеться і до {@link #fresh}: на найпершому старті вікно будується раніше. */
    static boolean newcomer(Launcher launcher) {
        String s = LauncherPrefs.getString(KEY, "");
        return WAIT.equals(s) || s.isEmpty() && WhatsNew.firstEver(launcher);
    }

    /** Картка ще попереду: новий гравець або той, хто «Керування збіркою» ще не відкривав. */
    static boolean waits(Launcher launcher) {
        String s = LauncherPrefs.getString(KEY, "");
        return WAIT.equals(s) || s.isEmpty() && launcher != null && !launcher.getConfig().isManageTipSeen();
    }

    /** Гра закрилась, вікно лаунчера знову на екрані. */
    static void closed(final Launcher launcher, final java.util.function.Supplier<Instance> selected) {
        if (!waits(launcher)) return;
        final int[] calm = {0};
        final Timer t = new Timer(STEP_MS, null);
        t.addActionListener(e -> {
            Window main = CommunityDock.mainWindow();
            if (!waits(launcher) || RunningGame.any() || main == null || FirstReady.covered()) { // виліт, помічник чи гра наново: наступного разу
                t.stop();
                return;
            }
            if (!main.isShowing() || KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow() == null) {
                calm[0] = 0;
                return;
            }
            if (++calm[0] < CALM) return;
            t.stop();
            show(main, launcher, selected.get());
        });
        t.start();
    }

    private static void show(final Window main, final Launcher launcher, final Instance in) {
        LauncherPrefs.set(KEY, DONE);
        final long at = System.currentTimeMillis();
        final JDialog d = new JDialog(main, tr("after.window"), Dialog.ModalityType.MODELESS);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        final String[] answer = {"x"};
        JPanel p = KidUi.column();
        JPanel head = new JPanel(Mig.of("insets 0, gap 14, fillx", "[][grow,fill]", "[center]"));
        head.setOpaque(false);
        head.add(FunIcon.label(FunIcon.Kind.ROCKET, 48));
        head.add(LookUi.title(tr("after.title"), 21f));
        p.add(head, "gapbottom 2");
        // ваніль модів не читає, а StalDayZ і збірки GummerCraft мають свій склад: там порада про окрему збірку
        final boolean mods = in != null && !in.isVanillaLike() && !InstanceMods.packModsLocked(in);
        p.add(row(FunIcon.Kind.PICKAXE, tr(mods ? "after.mods" : "after.build"), mods ? tr("after.mods.sub", in.getTitle()) : tr("after.build.sub"), () -> {
            answer[0] = mods ? "mods" : "build";
            d.dispose();
            if (!mods) BuildWizard.open();
            else if (UiHooks.findMods != null) UiHooks.findMods.run(main, in);
        }));
        p.add(row(FunIcon.Kind.FRIENDS, tr("after.friends"), tr("after.friends.sub"), () -> {
            answer[0] = "friends";
            d.dispose();
            CommunityDock.openSection(CommunityDock.Section.PEOPLE);
        }));
        p.add(row(FunIcon.Kind.GLOBE, tr("after.hub"), tr("after.hub.sub"), () -> {
            answer[0] = "hub";
            d.dispose();
            CommunityDock.openSection(CommunityDock.Section.HUB);
        }));
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                d.removeWindowListener(this);
                log.info("After the first game: " + answer[0]);
                com.gummer.launcher.stats.LaunchStats.firstRun(launcher, "game", "r", answer[0], "t", String.valueOf((System.currentTimeMillis() - at) / 1000));
                CoachMark.ringNow(launcher); // далі про «Керування збіркою» нагадує лише рамка на кнопці
            }
        });
        d.setContentPane(p);
        LookUi.decorate(d, main);
        KidUi.refit(d);
        SwingUtilities.invokeLater(() -> KidUi.refit(d));
        d.setVisible(true);
        log.info("After the first game: shown");
    }

    /** Рядок-кнопка: значок, назва, підпис. Натискається мишею, Enter і пробілом. */
    private static JPanel row(FunIcon.Kind icon, String title, String sub, final Runnable action) {
        final boolean[] hover = {false};
        final JPanel r = new JPanel(Mig.of("insets 12 14 12 14, gap 14 1, fillx", "[][grow,fill]", "[]0[]")) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                LookTheme.Palette pal = LookTheme.palette();
                com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), 20,
                        hover[0] ? KidUi.blend(pal.surface, pal.accent, .16f) : pal.surface, hover[0] ? pal.accent : pal.line, hover[0] ? 2.5 : 1.5);
                g.dispose();
            }
        };
        r.setOpaque(false);
        r.setFocusable(true);
        r.getAccessibleContext().setAccessibleName(title);
        r.add(FunIcon.label(icon, 40), "spany 2");
        r.add(LookUi.title(title, 15f), "wrap, wmin 0");
        r.add(KidUi.text(sub, 13f, true), "w " + (KidUi.W - 90) + "!, wmin 0");
        java.awt.event.MouseAdapter m = new java.awt.event.MouseAdapter() {
            @Override
            public void mouseEntered(java.awt.event.MouseEvent e) {
                hover[0] = true;
                r.repaint();
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent e) {
                hover[0] = false;
                r.repaint();
            }

            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                action.run();
            }
        };
        r.addMouseListener(m);
        for (Component c : r.getComponents()) c.addMouseListener(m);
        r.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        r.addKeyListener(new java.awt.event.KeyAdapter() {
            @Override
            public void keyPressed(java.awt.event.KeyEvent e) {
                if (e.getKeyCode() == java.awt.event.KeyEvent.VK_ENTER || e.getKeyCode() == java.awt.event.KeyEvent.VK_SPACE) action.run();
            }
        });
        return r;
    }
}
