/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.gummer.launcher.crash.DiskCheck;
import com.gummer.launcher.shared.BootstrapConfig;
import com.skcraft.launcher.Launcher;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 05.12.2026: вікна перенесення теки даних ({@link DataDirMove}): «Тека даних» у налаштуваннях і кнопка «Перенести гру»
 * у вікні зависання. Вибір теки (досить вибрати диск: на непорожньому лаунчер створить {@code GummerCraft}), питання з
 * розміром і вільним місцем («Перенести» чи «Почати з порожньої теки»), вікно з поступом і «Скасувати», перезапуск.
 */
@Log
public final class DataDirMoveUi {

    private DataDirMoveUi() {
    }

    /*
     * 05.12.2026 (проба 1.43.13 записала теку проби в справжній bootstrap.yml гаммера, і його лаунчер відкрився без
     * збірок): що вікна роблять з установкою, винесено сюди. У лаунчері це справжні bootstrap.yml і перезапуск; проба
     * підставляє свої і нічого справжнього не чіпає.
     */
    /** Записати нову теку даних. */
    static DataDirMove.IOAction<File> switchTo = DataDirMove::switchBootstrap;
    /** Перезапустити лаунчер з нової теки; false: не вдалося (тоді вікно «перезапусти сам»). */
    static java.util.function.BooleanSupplier restarter = SelfRestart::relaunchBootstrap;
    /** Тека даних з bootstrap.yml (null: його немає). */
    static java.util.function.Supplier<File> configured = () -> com.gummer.launcher.util.BootCfg.get().getWorkingDirectory();

    /** Тека з bootstrap.yml або null (і для DataDirCheck). */
    static File configuredDir() {
        try {
            return configured.get();
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Data dir: no bootstrap.yml", e);
            return null;
        }
    }

    /** З потоку інтерфейсу. */
    public static void pickAndMove(Window owner, Launcher launcher) {
        final File base = launcher.getBaseDir().getAbsoluteFile();
        if (!canMove(owner, base)) return;
        File start = base.getParentFile() != null ? base.getParentFile() : base;
        File picked = new com.gummer.launcher.swing.NativeFileDialog(owner)
                .title(tr("datadir.pick.title"))
                .folder(start)
                .okLabel(tr("options.installDir.fileChooser.buttonAccept"))
                .openFolder();
        if (picked == null) return;
        proceed(owner, base, picked, DataDirMove.resolve(picked, base), null);
    }

    /**
     * 05.12.2026 (гаммер: «Якщо справді є небезпека, що гравець перенесе папку лаунчера, а потім його відкриє і побачить
     * порожній лаунчер, як я - робимо ВЖЕ»): перенести в уже вибрану лаунчером теку (кнопка вікна вильоту «шлях з
     * літерами, яких Java не бачить» і вікна «Windows не дає писати в теку»). Раніше там перемикалась лише тека з
     * акаунтом і налаштуваннями, і модпаки та свої збірки гравця лишались у старій теці: лаунчер відкривався без них.
     * Тепер те саме повне перенесення, що і в «Теці даних».
     *
     * @param why пояснення, чому переносити (над питанням з розміром), або null
     */
    public static void moveTo(Window owner, Launcher launcher, File target, String why) {
        final File base = launcher.getBaseDir().getAbsoluteFile();
        if (!canMove(owner, base)) return;
        proceed(owner, base, target, DataDirMove.resolve(target, base), why);
    }

    /** Гра не запущена і теку задає bootstrap.yml (портативний лаунчер не переносимо, лише пояснення). */
    private static boolean canMove(Window owner, File base) {
        if (Uninstall.RUNNING_GAMES.get() > 0) {
            info(owner, tr("datadir.gameRunning"), JOptionPane.WARNING_MESSAGE);
            return false;
        }
        File cfg = configuredDir();
        if (cfg == null || !DataDirMove.same(cfg.getAbsoluteFile(), base)) {
            // портативний лаунчер: тека даних це тека самого лаунчера, bootstrap.yml її не задає
            info(owner, tr("datadir.portable", base.getAbsolutePath()), JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        return true;
    }

    /** Скільки збірок у теці даних (теки в instances): для попередження, що їх не буде видно. */
    static int builds(File base) {
        return DataDirLive.count(base);
    }

    /**
     * 02.01.2027 (гаммер: «чому ми даємо гравцю обрати лише диск? Може краще папку на диску також?»): новачок вказує теку для
     * збірок. Ті самі перевірки, що й у «Теці даних», але без перенесення: його зробить {@link DataDirLive}. null: передумав
     * чи тека не підходить (чому, вже сказано).
     */
    public static Disks.Disk pickForBuilds(Window owner, Launcher launcher) {
        File base = launcher.getBaseDir().getAbsoluteFile();
        File picked = new com.gummer.launcher.swing.NativeFileDialog(owner).title(tr("disk.pick.title"))
                .okLabel(tr("options.installDir.fileChooser.buttonAccept")).openFolder();
        return picked == null ? null : forBuilds(owner, base, picked);
    }

    static Disks.Disk forBuilds(Window owner, File base, File picked) {
        DataDirMove.Target t = DataDirMove.resolve(picked, base);
        String no = t.kind == DataDirMove.Kind.SAME ? null : refusal(picked, t);
        long free = DiskCheck.free(t.dir);
        if (no == null && t.kind != DataDirMove.Kind.SAME && free >= 0 && free < Disks.ENOUGH) {
            no = tr("disk.little", DiskCheck.drive(t.dir), DiskCheck.human(free), DiskCheck.human(Disks.ENOUGH));
        }
        if (no != null) {
            info(owner, no, JOptionPane.WARNING_MESSAGE);
            return null;
        }
        boolean same = t.kind == DataDirMove.Kind.SAME;
        Disks.Disk d = new Disks.Disk(new File(DiskCheck.drive(t.dir) + File.separator), same ? base : t.dir, free, same, t.kind == DataDirMove.Kind.EXISTING);
        d.custom = true;
        return d;
    }

    /** Чому тека не підходить, або null. */
    private static String refusal(File picked, DataDirMove.Target t) {
        String where = t.dir.getAbsolutePath();
        switch (t.kind) {
            case SAME:
                return tr("datadir.same");
            case INSIDE:
                return tr("datadir.inside");
            case FOREIGN:
                return tr("datadir.foreign", picked.getAbsolutePath());
            case BAD_LETTERS:
                return tr("datadir.badLettersPick", where);
            case BAD_CHAR:
                return tr("datadir.badCharPick", where, DataDirCheck.badChar(where));
            case NOT_WRITABLE:
                return tr("datadir.notWritablePick", where);
            default:
                return null;
        }
    }

    /** Скільки збірок у теці GummerCraft на іншому диску. */
    public static int buildsIn(File dir) {
        return builds(dir);
    }

    /**
     * 01.01.2027: щойно встановлений лаунчер (збірок ще немає) відкриває теку GummerCraft, яка лишилась на іншому диску:
     * перемкнути й перезапустити. Свої дрібні файли з теперішньої теки докопіюються, лише якщо там таких немає, а
     * теперішню порожню теку прибере наступний старт.
     */
    public static void openExisting(Window owner, Launcher launcher, File dir) {
        File base = launcher.getBaseDir().getAbsoluteFile();
        try {
            DataDirMove.useExisting(base, dir, switchTo);
            if (builds(base) == 0 && !new File(dir, DataDirMove.MARKER).exists()) {
                List<File> old = new java.util.ArrayList<>(DataDirMove.entries(base));
                old.add(new File(base, DataDirMove.ALL));
                DataDirMove.writeMarker(dir, base, old);
            }
        } catch (IOException | RuntimeException e) {
            log.log(Level.WARNING, "Data dir: existing folder was not opened", e);
            info(owner, tr("datadir.failed", String.valueOf(e.getMessage())), JOptionPane.ERROR_MESSAGE);
            return;
        }
        restart(owner);
    }

    private static void proceed(Window owner, final File base, File picked, final DataDirMove.Target t, String why) {
        String where = t.dir.getAbsolutePath();
        String lead = why == null || why.isEmpty() ? "" : why + "\n\n";
        String no = refusal(picked, t);
        if (no != null) {
            info(owner, no, t.kind == DataDirMove.Kind.SAME ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
            return;
        }
        switch (t.kind) {
            case EXISTING: {
                // 06.12.2026 (гравець: після переходу на теку на D «кудись віднялось 500МБ з диску С»): стара тека
                // лишалась цілою, і лаунчер не казав, що її можна прибрати. Тепер видно, скільки вона займає, і можна
                // перейти з видаленням. Видаляє вже новий лаунчер після перезапуску (позначка, як після перенесення:
                // нічого не зайнято), лише наше і лише всередині старої теки, bootstrap.yml лишається
                final long[] oldSize = {-1};
                final List<File>[] oldEntries = new List[1];
                runWithWait(owner, tr("datadir.counting"), () -> {
                    oldEntries[0] = DataDirMove.entries(base);
                    oldSize[0] = DataDirMove.size(oldEntries[0]);
                });
                boolean canFree = oldEntries[0] != null && !oldEntries[0].isEmpty() && oldSize[0] > 0
                        && !new File(t.dir, DataDirMove.MARKER).exists(); // там ще не прибрано попереднє: не затираємо
                String human = canFree ? DiskCheck.human(oldSize[0]) : "";
                Object[] o = canFree ? new Object[]{tr("datadir.existingButton"), tr("datadir.existingFreeButton"), tr("button.cancel")}
                        : new Object[]{tr("datadir.existingButton"), tr("button.cancel")};
                // збірки теперішньої теки в лаунчері тоді не видно: кажемо чесно скільки
                String ask = lead + tr("datadir.existing", where, builds(base));
                if (canFree) ask += "\n\n" + tr("datadir.existingFree", base.getAbsolutePath(), human);
                int a = choose(owner, ask, o, JOptionPane.QUESTION_MESSAGE);
                boolean free = canFree && a == 1;
                if (a != 0 && !free) return;
                if (free) {
                    Object[] c = {tr("datadir.existingFreeConfirm"), tr("button.cancel")};
                    if (choose(owner, tr("datadir.existingFreeWarn", base.getAbsolutePath(), human, builds(base)), c,
                            JOptionPane.WARNING_MESSAGE) != 0) return;
                }
                try {
                    DataDirMove.useExisting(base, t.dir, switchTo);
                } catch (IOException | RuntimeException e) {
                    log.log(Level.WARNING, "Data dir: switch failed", e);
                    info(owner, tr("datadir.failed", String.valueOf(e.getMessage())), JOptionPane.ERROR_MESSAGE);
                    return;
                }
                if (free) {
                    try {
                        DataDirMove.writeMarker(t.dir, base, oldEntries[0]);
                        log.info("Data dir: switched to existing " + t.dir + ", old " + base + " (" + oldSize[0] + " bytes) marked for cleanup");
                    } catch (IOException e) {
                        // перемкнуто, лише старе не прибереться само: не страшно, кажемо в лозі
                        log.log(Level.WARNING, "Data dir: cleanup marker failed", e);
                    }
                }
                restart(owner);
                return;
            }
            default:
                break;
        }

        // розмір рахуємо у фоні: на великих теках це секунди
        final long[] size = {-1};
        final List<File>[] entries = new List[1];
        runWithWait(owner, tr("datadir.counting"), () -> {
            entries[0] = DataDirMove.entries(base);
            size[0] = DataDirMove.size(entries[0]);
        });
        if (entries[0] == null) return;
        boolean sameDisk = DataDirMove.sameVolume(base, t.dir);
        long free = DiskCheck.free(t.dir);
        String drive = DiskCheck.drive(t.dir);
        boolean noSpace = !sameDisk && free >= 0 && free < size[0] + DataDirMove.MARGIN;

        StringBuilder msg = new StringBuilder(lead);
        if (noSpace) {
            msg.append(tr("datadir.noSpace", drive, DiskCheck.human(free), DiskCheck.human(size[0])));
        } else {
            msg.append(tr("datadir.ask", where, DiskCheck.human(size[0])));
            msg.append("\n\n").append(sameDisk ? tr("datadir.askSame") : tr("datadir.askOther", drive, free >= 0 ? DiskCheck.human(free) : "?"));
        }
        if (t.oneDrive) msg.append("\n\n").append(tr("datadir.askOneDrive"));
        msg.append("\n\n").append(tr("datadir.askFresh"));
        Object[] options = noSpace
                ? new Object[]{tr("datadir.fresh"), tr("button.cancel")}
                : new Object[]{tr("datadir.moveAll"), tr("datadir.fresh"), tr("button.cancel")};
        int a = choose(owner, msg.toString(), options, noSpace ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE);
        boolean fresh = noSpace ? a == 0 : a == 1;
        boolean all = !noSpace && a == 0;
        if (!fresh && !all) return;

        int n = builds(base);
        if (fresh && n > 0) {
            // «з порожньої» лишає модпаки і свої збірки в старій теці: лаунчер без них, як порожній. Ще раз спитати
            Object[] o = noSpace ? new Object[]{tr("datadir.freshAnyway"), tr("button.cancel")}
                    : new Object[]{tr("datadir.moveAll"), tr("datadir.freshAnyway"), tr("button.cancel")};
            int b = choose(owner, tr("datadir.freshWarn", n, base.getAbsolutePath()), o, JOptionPane.WARNING_MESSAGE);
            if (!noSpace && b == 0) {
                fresh = false;
                all = true;
            } else if (b != (noSpace ? 0 : 1)) {
                return;
            }
        }
        if (fresh) {
            try {
                DataDirMove.useExisting(base, t.dir, switchTo);
            } catch (IOException | RuntimeException e) {
                log.log(Level.WARNING, "Data dir: fresh switch failed", e);
                info(owner, tr("datadir.failed", String.valueOf(e.getMessage())), JOptionPane.ERROR_MESSAGE);
                return;
            }
            restart(owner);
            return;
        }
        if (runMove(owner, base, t.dir)) restart(owner);
    }

    /** Вікно з поступом; true, якщо перемкнуто на нову теку. */
    private static boolean runMove(Window owner, final File base, final File target) {
        final JDialog dialog = new JDialog(owner, tr("datadir.progressTitle"), Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        final JLabel label = new JLabel(" ");
        final JProgressBar bar = new JProgressBar(0, 1000);
        final JButton cancel = new JButton(tr("button.cancel"));
        final AtomicBoolean stop = new AtomicBoolean();
        cancel.addActionListener(e -> {
            stop.set(true);
            cancel.setEnabled(false);
        });
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setBorder(BorderFactory.createEmptyBorder(16, 18, 14, 18));
        label.setPreferredSize(new Dimension(420, label.getPreferredSize().height));
        p.add(label, BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        JPanel b = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        b.add(cancel);
        p.add(b, BorderLayout.SOUTH);
        dialog.setContentPane(p);
        dialog.pack();
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(owner);

        final Object[] outcome = new Object[1];
        final long[] lastUi = {0};
        final String[] lastWhat = {""};
        Thread worker = new Thread(() -> {
            try {
                outcome[0] = DataDirMove.move(base, target, new DataDirMove.Progress() {
                    @Override
                    public void update(long done, long total, String what, DataDirMove.Stage stage) {
                        long now = System.currentTimeMillis();
                        if (stage == DataDirMove.Stage.COPY && now - lastUi[0] < 120 && what.equals(lastWhat[0])) return;
                        lastUi[0] = now;
                        lastWhat[0] = what;
                        final int v = total > 0 ? (int) Math.min(1000, done * 1000 / total) : 0;
                        final String text = stage == DataDirMove.Stage.COPY ? tr("datadir.progress.copy", what) + "  " + DiskCheck.human(done) + " / " + DiskCheck.human(total)
                                : stage == DataDirMove.Stage.SWITCH ? tr("datadir.progress.switch") : tr("datadir.progress.clean");
                        final boolean canCancel = stage == DataDirMove.Stage.COPY;
                        SwingUtilities.invokeLater(() -> {
                            bar.setValue(v);
                            label.setText(text);
                            if (!canCancel) cancel.setEnabled(false);
                        });
                    }

                    @Override
                    public boolean cancelled() {
                        return stop.get();
                    }
                }, switchTo);
            } catch (Throwable e) {
                outcome[0] = e;
            } finally {
                SwingUtilities.invokeLater(dialog::dispose);
            }
        }, "GummerCraft data dir move");
        worker.setDaemon(false); // не обривати копію, якщо вікно лаунчера закриють
        worker.start();
        dialog.setVisible(true); // чекає до кінця

        if (outcome[0] instanceof DataDirMove.Result) {
            DataDirMove.Result r = (DataDirMove.Result) outcome[0];
            log.info("Data dir move done: " + r.bytes + " bytes, renamed=" + r.renamed + ", left for next start " + r.leftForLater);
            return true;
        }
        if (outcome[0] instanceof DataDirMove.Cancelled) {
            info(owner, tr("datadir.cancelled"), JOptionPane.INFORMATION_MESSAGE);
        } else {
            Throwable e = (Throwable) outcome[0];
            log.log(Level.WARNING, "Data dir move failed", e);
            info(owner, tr("datadir.failed", e == null ? "?" : String.valueOf(e.getMessage())), JOptionPane.ERROR_MESSAGE);
        }
        return false;
    }

    private static void restart(Window owner) {
        if (!restarter.getAsBoolean()) {
            info(owner, tr("datadir.restartManually"), JOptionPane.INFORMATION_MESSAGE);
        }
    }

    /** Коротка робота у фоні з вікном «зачекай» (без кнопок). */
    private static void runWithWait(Window owner, String text, Runnable job) {
        final JDialog d = new JDialog(owner, tr("datadir.progressTitle"), Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        p.add(new JLabel(text), BorderLayout.NORTH);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        p.add(bar, BorderLayout.CENTER);
        d.setContentPane(p);
        d.pack();
        d.setLocationRelativeTo(owner);
        Thread th = new Thread(() -> {
            try {
                job.run();
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "Data dir: counting failed", e);
            } finally {
                SwingUtilities.invokeLater(d::dispose);
            }
        }, "GummerCraft data dir size");
        th.setDaemon(true);
        th.start();
        d.setVisible(true);
    }

    private static JTextArea text(String s) {
        JTextArea a = new JTextArea(s);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setEditable(false);
        a.setOpaque(false);
        a.setBorder(null);
        a.setFont(UIManager.getFont("Label.font"));
        a.setSize(new Dimension(460, 10));
        a.setPreferredSize(new Dimension(460, a.getPreferredSize().height));
        return a;
    }

    private static void info(Window owner, String s, int type) {
        JOptionPane.showMessageDialog(owner, text(s), tr("datadir.progressTitle"), type);
    }

    private static int choose(Window owner, String s, Object[] options, int type) {
        return JOptionPane.showOptionDialog(owner, text(s), tr("datadir.progressTitle"), JOptionPane.DEFAULT_OPTION, type,
                null, options, options[0]);
    }
}
