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

    /** З потоку інтерфейсу. */
    public static void pickAndMove(Window owner, Launcher launcher) {
        final File base = launcher.getBaseDir().getAbsoluteFile();
        if (Uninstall.RUNNING_GAMES.get() > 0) {
            info(owner, tr("datadir.gameRunning"), JOptionPane.WARNING_MESSAGE);
            return;
        }
        File configured = null;
        try {
            configured = BootstrapConfig.get().getWorkingDirectory();
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Data dir: no bootstrap.yml", e);
        }
        if (configured == null || !DataDirMove.same(configured.getAbsoluteFile(), base)) {
            // портативний лаунчер: тека даних це тека самого лаунчера, bootstrap.yml її не задає
            info(owner, tr("datadir.portable", base.getAbsolutePath()), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        File start = base.getParentFile() != null ? base.getParentFile() : base;
        File picked = new com.gummer.launcher.swing.NativeFileDialog(owner)
                .title(tr("datadir.pick.title"))
                .folder(start)
                .okLabel(tr("options.installDir.fileChooser.buttonAccept"))
                .openFolder();
        if (picked == null) return;
        final DataDirMove.Target t = DataDirMove.resolve(picked, base);
        String where = t.dir.getAbsolutePath();
        switch (t.kind) {
            case SAME:
                info(owner, tr("datadir.same"), JOptionPane.INFORMATION_MESSAGE);
                return;
            case INSIDE:
                info(owner, tr("datadir.inside"), JOptionPane.WARNING_MESSAGE);
                return;
            case FOREIGN:
                info(owner, tr("datadir.foreign", picked.getAbsolutePath()), JOptionPane.WARNING_MESSAGE);
                return;
            case BAD_LETTERS:
                info(owner, tr("datadir.badLettersPick", where), JOptionPane.WARNING_MESSAGE);
                return;
            case NOT_WRITABLE:
                info(owner, tr("datadir.notWritablePick", where), JOptionPane.WARNING_MESSAGE);
                return;
            case EXISTING: {
                Object[] o = {tr("datadir.existingButton"), tr("button.cancel")};
                if (choose(owner, tr("datadir.existing", where), o, JOptionPane.QUESTION_MESSAGE) != 0) return;
                try {
                    DataDirMove.useExisting(base, t.dir, DataDirMove::switchBootstrap);
                } catch (IOException | RuntimeException e) {
                    log.log(Level.WARNING, "Data dir: switch failed", e);
                    info(owner, tr("datadir.failed", String.valueOf(e.getMessage())), JOptionPane.ERROR_MESSAGE);
                    return;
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

        StringBuilder msg = new StringBuilder();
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

        if (fresh) {
            try {
                DataDirMove.useExisting(base, t.dir, DataDirMove::switchBootstrap);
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
                }, DataDirMove::switchBootstrap);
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
        if (!SelfRestart.relaunchBootstrap()) {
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
