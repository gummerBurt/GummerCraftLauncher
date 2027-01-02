/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.crash.DiskCheck;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.DataDirLive;
import com.gummer.launcher.util.DataDirMoveUi;
import com.gummer.launcher.util.Disks;
import com.gummer.launcher.util.Uninstall;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import java.awt.*;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 01.01.2027 (гаммер: «Вибір диска точно потрібен, і ще на початку»): рядок «Збірки зберігатимуться на диску D:» у
 * першому вікні нового гравця ({@link FirstRun}), а якщо першого вікна не було, то на першому кроці майстра
 * ({@link BuildWizard}). Питає рівно один раз. Немає між чим обирати ({@link Disks#forBuilds}): рядка немає зовсім, і
 * вікно виглядає так, наче його ніколи не було.
 *
 * <p>Лаунчер переходить на обраний диск на ходу ({@link DataDirLive}), коли гравець справді щось створює чи переносить
 * (02.01.2027, гаммер: «Може гравець передумав»). До того «Назад» показує рядок знову, і вибір можна змінити.</p>
 */
final class DiskPick {

    private static final Logger log = Logger.getLogger(DiskPick.class.getName());
    static final String ASKED = "disk.asked";

    private static volatile List<Disks.Disk> found = Collections.emptyList();
    private static Disks.Disk picked;
    /** Рядок щойно був у першому вікні: на першому кроці майстра його немає, доки гравець не повернеться «Назад». */
    private static boolean justShown;
    /** Для події про перший запуск: {@code -} не питали, {@code same}, {@code moved}, {@code ours}, {@code failed}. */
    static String said = "-";

    private DiskPick() {
    }

    /** Подивитись, які є диски. Не з потоку інтерфейсу: жорсткий диск, що спав, відповідає кілька секунд. */
    static void look(Launcher launcher) {
        if (launcher == null || !found.isEmpty() || LauncherPrefs.getBoolean(ASKED, false) || DataDirLive.hasBuilds(launcher.getBaseDir())) return;
        try {
            if (!DataDirLive.movable(launcher.getBaseDir()) || !DataDirLive.possible(launcher.getBaseDir())) return;
            List<Disks.Disk> l = Disks.forBuilds(launcher.getBaseDir());
            if (!l.isEmpty()) picked = Disks.best(l);
            found = l;
            log.info("Disks for builds: " + (l.isEmpty() ? "nothing to choose from" : l.size() + ", offered " + picked.letter()));
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Disks for builds: not asked", e);
        }
    }

    /** «Нова збірка» в першому вікні: диск там уже видно, двічі поспіль не питаємо. */
    static void shown() {
        justShown = true;
    }

    /** Чи показувати рядок на першому кроці майстра. */
    static boolean again() {
        boolean was = justShown;
        justShown = false;
        return !was;
    }

    static boolean asks(Launcher launcher) {
        return !found.isEmpty() && picked != null && !LauncherPrefs.getBoolean(ASKED, false) && !DataDirLive.hasBuilds(launcher.getBaseDir())
                && Uninstall.RUNNING_GAMES.get() == 0;
    }

    /** Додати рядок у колонку вікна. Питати нічого: не додає нічого, навіть відступу. */
    static void addRow(JPanel column, Launcher launcher, String constraints) {
        if (!asks(launcher)) return;
        final JPanel r = LookUi.card("insets 10 14 10 12, gap 12 0, fillx", "[][grow,fill][]", "[]0[]");
        r.setName("disk.row");
        final JLabel title = LookUi.title(" ", 14f), sub = new JLabel(" ");
        sub.setForeground(LookTheme.palette().text3);
        sub.setFont(sub.getFont().deriveFont(12f));
        r.add(FunIcon.label(FunIcon.Kind.FOLDER, 34), "spany 2");
        r.add(title, "wmin 0");
        final JButton change = LookUi.secondary(new JButton(tr("disk.change")));
        r.add(change, "spany 2, h 32!, aligny center, wrap");
        r.add(sub, "wmin 0");
        final Runnable show = () -> {
            title.setText(picked.custom ? tr("disk.titleFolder", picked.dir.getPath()) : tr("disk.title", picked.letter()));
            title.setToolTipText(picked.custom ? picked.dir.getPath() : null);
            sub.setText(tr("disk.sub", DiskCheck.human(picked.free)));
        };
        show.run();
        change.addActionListener(e -> {
            JPopupMenu m = new JPopupMenu();
            if (Emoji.again(m, change)) return; // 02.01.2027: другий клік закриває
            for (final Disks.Disk d : found) {
                JRadioButtonMenuItem i = new JRadioButtonMenuItem(tr("disk.item", d.letter(), DiskCheck.human(d.free)), d == picked);
                i.addActionListener(x -> {
                    picked = d;
                    show.run();
                });
                m.add(i);
            }
            m.addSeparator();
            JMenuItem other = new JMenuItem(tr("disk.pick"));
            other.addActionListener(x -> {
                Disks.Disk d = DataDirMoveUi.pickForBuilds(SwingUtilities.getWindowAncestor(change), launcher);
                if (d == null) return;
                picked = d.current ? found.get(0) : d;
                show.run();
            });
            m.add(other);
            m.show(change, 0, change.getHeight() + 2);
        });
        column.add(r, constraints);
    }

    /**
     * «Далі» на першому кроці: на обраному диску вже є тека гравця зі збірками, її відкриття перезапускає лаунчер, тож про
     * це питаємо до того, як гравець обере решту.
     */
    static void early(Window owner, Launcher launcher) {
        if (asks(launcher) && picked.ours) answered(owner, launcher);
    }

    /** Гравець пішов далі: диск обрано, більше не питаємо. Повертається, коли лаунчер уже працює з обраного диска. */
    static void answered(Window owner, final Launcher launcher) {
        if (!asks(launcher)) return;
        final Disks.Disk to = picked;
        if (!to.ours) LauncherPrefs.set(ASKED, true);
        if (to.current) {
            said = "same";
            return;
        }
        if (to.ours) {
            // тека GummerCraft з минулого разу (перевстановив Windows, а збірки лежать на D:): відкрити її, а не писати поверх
            String stay = tr("disk.oursStay", found.get(0).letter());
            Object[] o = {tr("disk.oursOpen"), stay};
            int a = JOptionPane.showOptionDialog(owner, KidUi.dialogText(tr("disk.ours", to.letter(), DataDirMoveUi.buildsIn(to.dir)), 420),
                    tr("first.window"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, o, o[0]);
            said = a == 0 ? "ours" : "same";
            if (a == 0) {
                LauncherPrefs.set(ASKED, true);
                DataDirMoveUi.openExisting(owner, launcher, to.dir);
            } else picked = found.get(0); // лишився на теперішньому: рядок далі видно, обрати інше ще можна
            return;
        }
        final Exception[] error = {null};
        final JDialog d = new JDialog(owner, tr("first.window"), Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel p = KidUi.column();
        p.add(KidUi.header(FunIcon.Kind.FOLDER, tr("disk.working", to.letter()), null));
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        p.add(bar, "h 8!, gaptop 2, gapbottom 6");
        d.setContentPane(p);
        LookUi.decorate(d, owner);
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        KidUi.refit(d);
        Thread t = new Thread(() -> {
            try {
                DataDirLive.move(launcher, to.dir);
            } catch (Exception e) {
                error[0] = e;
            } finally {
                SwingUtilities.invokeLater(d::dispose);
            }
        }, "GummerCraft first disk");
        t.start();
        d.setVisible(true); // до кінця переходу, на порожній теці це мить
        if (error[0] == null) {
            said = "moved";
            return;
        }
        said = "failed";
        log.log(Level.WARNING, "First disk: stayed on " + found.get(0).letter(), error[0]);
        JOptionPane.showMessageDialog(owner, KidUi.dialogText(tr("disk.failed", to.letter(), found.get(0).letter(),
                String.valueOf(error[0].getMessage())), 420), tr("first.window"), JOptionPane.WARNING_MESSAGE);
    }
}
