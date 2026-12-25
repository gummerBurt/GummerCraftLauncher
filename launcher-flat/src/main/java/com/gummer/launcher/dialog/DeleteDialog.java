/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.util.SelfRestart;
import com.gummer.launcher.util.Uninstall;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.SharedLocale;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 28.11.2026 (власник: редизайн у стилі «Гри з другом», пункт «Видалення: вікно з чітким "що зникне"»; і пункт плану
 * «кнопка видалення не працює (крутиться і нічого)»). Вікно «Видалити всі збірки» / «Видалити лаунчер та всі збірки».
 *
 * <p>Що було не так. Раніше кнопка ставила курсор очікування, у фоні рахувала розмір усього, що видалиться (на ПК
 * власника 34 ГБ, 7 тек, 6 с з теплим кешем диска, з холодним набагато довше), і лише потім показувала вікно. Будь-який
 * виняток у тому фоновому завданні губився у Future: курсор крутився далі, вікна не було, у лозі нічого. Саме
 * видалення збірок (сотні тисяч файлів, кілька хвилин) теж ішло мовчки під курсором. Тепер вікно відкривається одразу,
 * розмір дораховується в ньому, видалення показує лічильник файлів, а будь-яка помилка пишеться в лог і показується
 * гравцю в цьому ж вікні.
 */
final class DeleteDialog {

    private static final Logger log = Logger.getLogger(DeleteDialog.class.getName());

    private DeleteDialog() {
    }

    private static String tr(String key, Object... args) {
        return args.length == 0 ? SharedLocale.tr(key) : SharedLocale.tr(key, args); // без аргументів апостроф лишається як є
    }

    private static String size(long bytes) {
        return Uninstall.human(bytes, tr("settings.danger.gb"), tr("settings.danger.mb"));
    }

    /**
     * @param planner  план видалення (рахується у фоні, тут можна ходити по диску)
     * @param backups  тека бекапів світів (лише для «всіх збірок»), або null
     */
    static void show(final Window owner, final Launcher launcher, final boolean everything,
                     final Callable<Uninstall.Plan> planner, final File backups) {
        final String k = everything ? "settings.danger.all" : "settings.danger.builds";
        final JDialog d = new JDialog(owner, tr(k + "Title"), Dialog.ModalityType.DOCUMENT_MODAL);
        final LookTheme.Palette pal = LookTheme.palette();
        final JPanel root = KidUi.column();
        root.add(KidUi.header(FunIcon.Kind.TRASH, tr(k + "Title"), tr(everything ? "settings.danger.kid.allSub" : "settings.danger.kid.buildsSub")));

        root.add(LookUi.title(tr("settings.danger.kid.gone"), 15f), "gaptop 4");
        if (everything) {
            root.add(KidUi.tipRow(FunIcon.Kind.GRASS, tr("settings.danger.kid.goneAll1")));
            root.add(KidUi.tipRow(FunIcon.Kind.SHIELD, tr("settings.danger.kid.goneAll2")));
        } else {
            root.add(KidUi.tipRow(FunIcon.Kind.GRASS, tr("settings.danger.kid.goneBuilds")));
            root.add(KidUi.tipRow(FunIcon.Kind.BOX, tr("settings.danger.kid.goneFiles")));
        }
        root.add(LookUi.title(tr("settings.danger.kid.stays"), 15f), "gaptop 2");
        root.add(KidUi.tipRow(FunIcon.Kind.CHECK, tr(everything ? "settings.danger.kid.staysAll" : "settings.danger.kid.staysBuilds")));

        final JLabel sizeLabel = new JLabel(tr("settings.danger.kid.counting"));
        sizeLabel.setFont(Fonts.derive(sizeLabel.getFont(), Font.BOLD, 15f));
        sizeLabel.setForeground(pal.text);
        root.add(sizeLabel, "gaptop 6");
        // 09.12.2026: смужка, поки рахується розмір
        root.add(com.gummer.launcher.look.Loading.stripWhile(sizeLabel, tr("settings.danger.kid.counting")), "h 6!, growx");

        final JCheckBox withBackups = new JCheckBox((String) null);
        final JPanel backupsRow = KidUi.toggleRow(FunIcon.Kind.SHIELD, tr("settings.danger.kid.backups"), " ", null, withBackups);
        backupsRow.setVisible(false);
        root.add(backupsRow, "hidemode 3, wmin 0");

        final JCheckBox sure = new JCheckBox((String) null);
        root.add(KidUi.toggleRow(FunIcon.Kind.HAND, tr("settings.danger.confirm"), tr("settings.danger.kid.sureSub"), null, sure), "wmin 0");

        final JButton delete = KidUi.iconButton(LookUi.dangerSolid(new JButton(tr("settings.danger.delete"))), FunIcon.Kind.TRASH);
        delete.setEnabled(false);
        final JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.putClientProperty("FlatLaf.styleClass", null);
        JPanel buttons = new JPanel(new MigLayout("insets 0, gap 8", "push[][]", "[34!]"));
        buttons.setOpaque(false);
        buttons.add(cancel, "h 34!");
        buttons.add(delete, "h 34!");
        root.add(buttons, "gaptop 6, gapbottom 4");

        final Uninstall.Plan[] plan = {null};
        final long[] backupBytes = {0};
        final Runnable refresh = () -> {
            if (plan[0] != null) {
                long total = plan[0].bytes + (withBackups.isSelected() ? backupBytes[0] : 0);
                sizeLabel.setText(tr("settings.danger.kid.size", size(total)));
            }
            delete.setEnabled(plan[0] != null && sure.isSelected());
        };
        sure.addActionListener(e -> refresh.run());
        withBackups.addActionListener(e -> refresh.run());
        cancel.addActionListener(e -> d.dispose());

        // план і розмір у фоні, поки вікно вже відкрите
        launcher.getExecutor().submit(() -> {
            Uninstall.Plan p = null;
            long b = 0;
            Throwable error = null;
            long t0 = System.currentTimeMillis();
            try {
                p = planner.call();
                if (backups != null && backups.isDirectory()) b = Uninstall.size(backups);
                log.info("Delete " + (everything ? "everything" : "builds") + ": " + p.delete.size() + " entries, "
                        + p.bytes + " bytes, backups " + b + " bytes, counted in " + (System.currentTimeMillis() - t0) + " ms");
            } catch (Throwable t) {
                error = t;
                log.log(Level.WARNING, "Delete: plan failed", t);
            }
            final Uninstall.Plan got = p;
            final long gotBackups = b;
            final Throwable err = error;
            SwingUtilities.invokeLater(() -> {
                if (err != null) {
                    sizeLabel.setText(tr("settings.danger.kid.sizeFailed", String.valueOf(err.getMessage())));
                    sizeLabel.setForeground(pal.danger);
                    return;
                }
                plan[0] = got;
                backupBytes[0] = gotBackups;
                if (!everything && gotBackups > 0) {
                    ((JLabel) findSub(backupsRow)).setText(tr("settings.danger.kid.backupsSub", size(gotBackups)));
                    backupsRow.setVisible(true);
                }
                refresh.run();
                if (d.isVisible()) KidUi.refit(d);
            });
        });

        delete.addActionListener(e -> {
            if (plan[0] == null || !sure.isSelected()) return;
            if (Uninstall.RUNNING_GAMES.get() > 0) { // гру могли запустити, поки вікно було відкрите
                JOptionPane.showMessageDialog(d, tr("settings.danger.gameRunning"), tr("settings.danger.title"), JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (everything) {
                try {
                    com.gummer.launcher.util.Gpu.forgetAll(launcher.getBaseDir()); // 19.11.2026: записи відеокарти в реєстрі
                    Uninstall.deleteAfterExit(plan[0]);
                } catch (Throwable ex) {
                    log.log(Level.WARNING, "Delete everything: could not start", ex);
                    JOptionPane.showMessageDialog(d, tr("settings.danger.failed", String.valueOf(ex.getMessage())),
                            tr("settings.danger.all"), JOptionPane.ERROR_MESSAGE);
                    return;
                }
                d.dispose();
                JOptionPane.showMessageDialog(owner, tr("settings.danger.allBye"), tr("settings.danger.all"), JOptionPane.INFORMATION_MESSAGE);
                System.exit(0);
                return;
            }
            deleteBuilds(d, launcher, withBackups.isSelected());
        });

        d.setContentPane(root);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        LookUi.decorate(d, owner);
        KidUi.refit(d);
        d.setVisible(true);
    }

    /** Підпис (другий JLabel) рядка-перемикача {@link KidUi#toggleRow}. */
    private static Component findSub(JPanel row) {
        JLabel last = null;
        for (Component c : row.getComponents()) if (c instanceof JLabel && ((JLabel) c).getIcon() == null) last = (JLabel) c;
        return last;
    }

    /** Видалення збірок у тому ж вікні: смужка і лічильник файлів, потім «Готово» і перезапуск лаунчера. */
    private static void deleteBuilds(final JDialog d, final Launcher launcher, final boolean withBackups) {
        final JPanel root = KidUi.column();
        root.add(KidUi.header(FunIcon.Kind.TRASH, tr("settings.danger.kid.deleting"), tr("settings.danger.kid.wait")));
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        root.add(bar, "h 8!, gaptop 6");
        final JLabel count = new JLabel(" ");
        count.setForeground(LookTheme.palette().text2);
        root.add(count, "gapbottom 6");
        d.setContentPane(root);
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        KidUi.refit(d);

        final AtomicLong deleted = new AtomicLong();
        final Timer tick = new Timer(250, e -> count.setText(tr("settings.danger.kid.deletingN", deleted.get())));
        tick.start();
        launcher.getExecutor().submit(() -> {
            int failed;
            Throwable error = null;
            long t0 = System.currentTimeMillis();
            try {
                // 19.11.2026: значення відеокарти в реєстрі, які записав лаунчер, прибрати разом з Java, для якої вони
                com.gummer.launcher.util.Gpu.forgetAll(launcher.getBaseDir());
                failed = Uninstall.deleteNow(Uninstall.builds(launcher.getBaseDir(), withBackups), deleted);
                log.info("Delete builds: " + deleted.get() + " files deleted, " + failed + " failed, "
                        + (System.currentTimeMillis() - t0) + " ms");
            } catch (Throwable t) {
                failed = -1;
                error = t;
                log.log(Level.WARNING, "Delete builds failed after " + deleted.get() + " files", t);
            }
            final int f = failed;
            final Throwable err = error;
            SwingUtilities.invokeLater(() -> {
                tick.stop();
                done(d, f, err);
            });
        });
    }

    private static void done(final JDialog d, int failed, Throwable err) {
        final JPanel root = KidUi.column();
        String text = err != null ? tr("settings.danger.kid.failed", String.valueOf(err.getMessage()))
                : failed == 0 ? tr("settings.danger.buildsDone") : tr("settings.danger.buildsPartial", failed);
        root.add(KidUi.header(err == null && failed == 0 ? FunIcon.Kind.CHECK : FunIcon.Kind.CONFUSED,
                tr(err == null && failed == 0 ? "settings.danger.kid.doneTitle" : "settings.danger.kid.partialTitle"), text));
        JButton ok = KidUi.iconButton(LookUi.primary(new JButton(tr("settings.danger.kid.restart"))), FunIcon.Kind.ROCKET);
        ok.putClientProperty("FlatLaf.styleClass", null);
        JPanel buttons = new JPanel(new MigLayout("insets 0, gap 8", "push[]", "[34!]"));
        buttons.setOpaque(false);
        buttons.add(ok, "h 34!");
        root.add(buttons, "gaptop 6, gapbottom 4");
        d.setContentPane(root);
        KidUi.refit(d);
        Runnable restart = () -> {
            d.dispose();
            // у пам'яті лишились списки збірок і кешів: найпростіше і найнадійніше почати з чистого запуску
            if (!SelfRestart.relaunchBootstrap()) {
                JOptionPane.showMessageDialog(null, tr("settings.danger.reopen"), tr("settings.danger.builds"), JOptionPane.INFORMATION_MESSAGE);
                System.exit(0);
            }
        };
        ok.addActionListener(e -> restart.run());
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                restart.run();
            }
        });
    }
}
