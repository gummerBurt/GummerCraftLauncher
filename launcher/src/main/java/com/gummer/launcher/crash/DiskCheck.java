/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.gummer.launcher.install.DiskSpaceException;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.LauncherException;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.11.2026 (тікети #164-#166: на диску гравця було 99 МБ, моди не змогли записати налаштування, гра тричі падала, а
 * лаунчер писав «причину визначити не вдалося»). Лаунчер сам міряє вільне місце на диску збірки:
 * <ul>
 * <li>перед запуском ({@link #beforeLaunch}): менше {@link #LOW} - вікно «Мало місця» з «Звільнити місце»,
 * «Все одно грати» і «Скасувати» (на повному диску гра не збереже світ і налаштування);</li>
 * <li>у розборі вильоту ({@link CrashAnalyzer}): менше {@link #LOW} - головна причина, менше {@link #TIGHT} - коли іншої
 * певної причини немає;</li>
 * <li>вікно «Звільнити місце» ({@link #showCleanup}): що лаунчер може прибрати сам (тимчасові файли, старі логи і звіти
 * про збої збірок) з розміром, найбільші збірки для довідки і «Очищення диска Windows».</li>
 * </ul>
 */
public final class DiskCheck {

    private static final Logger log = Logger.getLogger(DiskCheck.class.getName());

    /** Менше цього гра майже напевно не допише світ чи налаштування: попередження перед запуском, причина вильоту. */
    public static final long LOW = 500L * 1024 * 1024;
    /** Менше цього місце називається причиною вильоту, якщо іншої певної немає. */
    public static final long TIGHT = 1024L * 1024 * 1024;
    /** Старі логи і звіти: старші за стільки днів. */
    private static final long OLD_MS = 3L * 24 * 3600 * 1000;

    private DiskCheck() {
    }

    /** Вільне місце на диску, де лежить dir (найближча наявна тека), або -1, якщо ОС не сказала. */
    public static long free(File dir) {
        File d = dir == null ? null : dir.getAbsoluteFile();
        while (d != null && !d.exists()) d = d.getParentFile();
        if (d == null) return -1;
        long free = d.getUsableSpace();
        return free > 0 ? free : (d.getTotalSpace() > 0 ? 0 : -1);
    }

    /** Корінь диска («C:\»). */
    public static String drive(File dir) {
        File r = dir == null ? null : dir.getAbsoluteFile();
        while (r != null && r.getParentFile() != null) r = r.getParentFile();
        return r == null ? String.valueOf(dir) : r.getPath();
    }

    public static String human(long bytes) {
        // «1.0 ГБ» читається дивно: «1 ГБ»
        return DiskSpaceException.human(bytes, tr("settings.danger.gb"), tr("settings.danger.mb")).replace(".0 ", " ");
    }

    /** Рядок для system.txt звернення: «12,3 ГБ з 476,9 ГБ (C:\)». */
    public static String line(File dir) {
        long free = free(dir);
        if (free < 0) return "невідомо";
        File d = dir.getAbsoluteFile();
        while (d != null && !d.exists()) d = d.getParentFile();
        long total = d == null ? 0 : d.getTotalSpace();
        return DiskSpaceException.human(free, "ГБ", "МБ") + (total > 0 ? " з " + DiskSpaceException.human(total, "ГБ", "МБ") : "")
                + " (" + drive(dir) + ")" + (free < LOW ? " - МАЛО" : "");
    }

    /**
     * Перед запуском, з потоку запуску. Місця досить чи ОС не сказала: одразу далі. Інакше питає гравця; «Скасувати»
     * зупиняє запуск, «Звільнити місце» відкриває вікно очищення і після нього перевіряє ще раз.
     */
    public static void beforeLaunch(final Launcher launcher, final Instance instance) throws LauncherException {
        for (int round = 0; round < 3; round++) {
            final long free = free(instance.getContentDir());
            if (free < 0 || free >= LOW) return;
            log.info("Low disk space before launch: " + free + " bytes free on " + drive(instance.getContentDir()));
            final int[] answer = {2};
            try {
                SwingUtilities.invokeAndWait(() -> answer[0] = ask(instance, free));
            } catch (Exception e) {
                return; // вікно не показалось: не заважаємо запуску
            }
            if (answer[0] == 1) return;
            if (answer[0] != 0) throw new LauncherException("Cancelled: low disk space", tr("disk.launchCancelled"));
            try {
                SwingUtilities.invokeAndWait(() -> showCleanup(null, launcher, instance.getContentDir()));
            } catch (Exception e) {
                return;
            }
        }
    }

    /** 0 звільнити місце, 1 все одно грати, інше скасувати. */
    private static int ask(Instance instance, long free) {
        String msg = "<html><div style=\"width: 400px\"><b>" + SwingHelper.htmlEscape(tr("disk.lowTitle")) + "</b><br><br>"
                + SwingHelper.htmlEscape(tr("disk.lowText", drive(instance.getContentDir()), human(free), human(TIGHT)))
                + "</div></html>";
        Object[] options = {tr("disk.action.clean"), tr("disk.action.playAnyway"), tr("disk.action.cancel")};
        return JOptionPane.showOptionDialog(null, msg, tr("disk.windowTitle"), JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, options, options[0]);
    }

    /** Що можна прибрати одним рядком у вікні. */
    static final class Item {
        final String label;
        final List<File> files = new ArrayList<File>();
        long bytes;
        final JCheckBox box = new JCheckBox();

        Item(String label) {
            this.label = label;
        }
    }

    /** Найбільша збірка для довідки. */
    static final class Big {
        final File dir;
        String title;
        final long bytes;

        Big(File dir, long bytes) {
            this.dir = dir;
            this.bytes = bytes;
        }
    }

    /**
     * Вікно «Звільнити місце» (модальне, з потоку інтерфейсу). Розміри рахуються у фоні. Видаляється лише те, що
     * лаунчер сам створює і що не потрібне для гри: вміст {@code temp} (крім змінених за останні 10 хв, там може бути
     * гра, що йде), старі логи, звіти про збої і {@code hs_err} збірок, старі логи лаунчера. Збірки і світи не чіпає.
     */
    public static void showCleanup(Window owner, final Launcher launcher, final File gameDir) {
        final JDialog dialog = new JDialog(owner, tr("disk.windowTitle"), Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel p = new JPanel(new BorderLayout(0, 12));
        p.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));

        final JLabel head = new JLabel();
        p.add(head, BorderLayout.NORTH);
        final JPanel list = new JPanel();
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        final JLabel wait = new JLabel(tr("disk.counting"));
        list.add(wait);
        p.add(list, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        final JButton clean = new JButton(tr("disk.action.cleanSelected"));
        clean.setEnabled(false);
        if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows")) {
            JButton win = new JButton(tr("disk.action.windowsCleanup"));
            win.setToolTipText(tr("disk.action.windowsCleanupTip"));
            win.addActionListener(e -> {
                try {
                    String letter = drive(gameDir).replace("\\", "");
                    new ProcessBuilder("cleanmgr.exe", "/d", letter).start();
                } catch (IOException ex) {
                    JOptionPane.showMessageDialog(dialog, tr("disk.windowsCleanupFailed"), tr("disk.windowTitle"), JOptionPane.INFORMATION_MESSAGE);
                }
            });
            buttons.add(win);
        }
        buttons.add(clean);
        JButton close = new JButton(tr("disk.action.close"));
        close.addActionListener(e -> dialog.dispose());
        buttons.add(close);
        p.add(buttons, BorderLayout.SOUTH);
        updateHead(head, gameDir);

        final List<Item> items = new ArrayList<Item>();
        final List<Big> bigs = new ArrayList<Big>();
        final SwingWorker<Void, Void> count = new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                collect(launcher, items, bigs);
                return null;
            }

            @Override
            protected void done() {
                if (isCancelled()) return;
                list.remove(wait);
                boolean any = false;
                for (Item it : items) {
                    if (it.bytes <= 0) continue;
                    it.box.setText(tr("disk.item", it.label, human(it.bytes)));
                    it.box.setSelected(true);
                    list.add(it.box);
                    any = true;
                }
                if (!any) list.add(new JLabel(tr("disk.nothing")));
                if (!bigs.isEmpty()) {
                    StringBuilder sb = new StringBuilder("<html><br><b>").append(SwingHelper.htmlEscape(tr("disk.bigTitle"))).append("</b><br>");
                    for (Big b : bigs) sb.append(SwingHelper.htmlEscape(b.title)).append(" - ").append(SwingHelper.htmlEscape(human(b.bytes))).append("<br>");
                    sb.append(SwingHelper.htmlEscape(tr("disk.bigHint"))).append("</html>");
                    list.add(new JLabel(sb.toString()));
                }
                clean.setEnabled(any);
                if (dialog.isDisplayable()) dialog.pack(); // закрите вікно pack() створював наново (25.12.2026)
            }
        };
        // 25.12.2026: вікно закрили, а диск читався далі, і кожне нове відкриття додавало ще один підрахунок
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                count.cancel(true);
            }
        });
        count.execute();

        clean.addActionListener(e -> {
            long freed = 0;
            for (Item it : items) {
                if (!it.box.isSelected() || it.bytes <= 0) continue;
                for (File f : it.files) freed += deleteQuietly(f);
                it.box.setSelected(false);
                it.box.setEnabled(false);
            }
            clean.setEnabled(false);
            updateHead(head, gameDir);
            dialog.pack();
            JOptionPane.showMessageDialog(dialog, tr("disk.cleaned", human(freed), human(Math.max(0, free(gameDir)))),
                    tr("disk.windowTitle"), JOptionPane.INFORMATION_MESSAGE);
        });

        dialog.setContentPane(p);
        dialog.pack();
        dialog.setMinimumSize(new Dimension(520, dialog.getHeight()));
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }

    private static void updateHead(JLabel head, File gameDir) {
        long free = free(gameDir);
        head.setText("<html><div style=\"width: 440px\">" + SwingHelper.htmlEscape(tr("disk.cleanHead", drive(gameDir),
                free < 0 ? "?" : human(free), human(TIGHT))) + "</div></html>");
    }

    /** Що можна прибрати, і найбільші збірки (до 5). Помилки читання тек пропускаються. */
    static void collect(Launcher launcher, List<Item> items, List<Big> bigs) {
        long now = System.currentTimeMillis();
        Item temp = new Item(tr("disk.itemTemp"));
        File[] tmp = launcher.getTemporaryDir().listFiles();
        if (tmp != null && !com.gummer.launcher.install.Downloads.any()) { // 29.12.2026: призупинене завантаження тримає там свої файли
            for (File f : tmp) {
                if (newestChange(f) > now - 10 * 60 * 1000L) continue; // зараз використовується
                temp.files.add(f);
                temp.bytes += size(f);
            }
        }
        items.add(temp);

        Item logs = new Item(tr("disk.itemLogs"));
        File[] inst = launcher.getInstancesDir().listFiles();
        List<Big> all = new ArrayList<Big>();
        if (inst != null) {
            for (File dir : inst) {
                if (Thread.currentThread().isInterrupted()) return; // вікно закрито
                if (!dir.isDirectory()) continue;
                File game = new File(dir, "minecraft");
                if (!game.isDirectory()) game = dir;
                oldFiles(new File(game, "logs"), now, logs, true);
                oldFiles(new File(game, "crash-reports"), now, logs, false);
                File[] top = game.listFiles((d, n) -> n.startsWith("hs_err_pid") && n.endsWith(".log"));
                if (top != null) for (File f : top) addIfOld(f, now, logs);
                all.add(new Big(dir, size(dir)));
            }
        }
        oldFiles(new File(launcher.getBaseDir(), "logs"), now, logs, false);
        items.add(logs);

        Collections.sort(all, (a, b) -> Long.compare(b.bytes, a.bytes));
        for (Big b : all) {
            if (bigs.size() >= 5 || b.bytes < 200L * 1024 * 1024) break;
            b.title = titleOf(launcher, b.dir); // лише для показаних: пошук назви перебирає всі збірки з диска
            bigs.add(b);
        }
    }

    private static String titleOf(Launcher launcher, File dir) {
        try {
            com.skcraft.launcher.InstanceList list = launcher.getInstances();
            for (int n = 0; n < list.size(); n++) {
                Instance i = list.get(n);
                if (dir.getAbsoluteFile().equals(i.getDir().getAbsoluteFile())) return i.getTitle();
            }
        } catch (RuntimeException ignored) {
            // назва теки
        }
        return dir.getName();
    }

    /** Старі файли теки: у logs лише архіви (.gz) і старі .log, у crash-reports усе старе. */
    private static void oldFiles(File dir, long now, Item into, boolean logsDir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (!f.isFile()) continue;
            if (logsDir && "latest.log".equals(f.getName())) continue;
            addIfOld(f, now, into);
        }
    }

    private static void addIfOld(File f, long now, Item into) {
        if (f.lastModified() > now - OLD_MS) return;
        into.files.add(f);
        into.bytes += f.length();
    }

    private static long newestChange(File f) {
        if (!f.isDirectory()) return f.lastModified();
        // лише файли: дата самої теки змінюється від будь-якого видалення поруч і нічого не каже
        long[] newest = {0};
        walk(f, (p, a) -> newest[0] = Math.max(newest[0], a.lastModifiedTime().toMillis()));
        return newest[0];
    }

    static long size(File f) {
        if (!f.isDirectory()) return f.length();
        long[] sum = {0};
        walk(f, (p, a) -> sum[0] += a.size());
        return sum[0];
    }

    private interface Visit {
        void file(Path p, BasicFileAttributes a);
    }

    private static void walk(File root, final Visit v) {
        try {
            Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (Thread.currentThread().isInterrupted()) return FileVisitResult.TERMINATE; // вікно закрито
                    v.file(file, attrs);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // що встигли порахувати
        }
    }

    /** Видалити файл чи теку; скільки байтів звільнено (що не видалилось, пропускається). */
    private static long deleteQuietly(File f) {
        final long[] freed = {0};
        try {
            if (!f.isDirectory()) {
                long len = f.length();
                if (Files.deleteIfExists(f.toPath())) freed[0] += len;
                return freed[0];
            }
            Files.walkFileTree(f.toPath(), new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    try {
                        Files.delete(file);
                        freed[0] += attrs.size();
                    } catch (IOException ignored) {
                        // зайнятий файл: далі
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                    try {
                        Files.delete(dir);
                    } catch (IOException ignored) {
                        // не порожня: щось не видалилось
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            log.log(Level.FINE, "Cleanup of " + f + " stopped", e);
        }
        return freed[0];
    }
}
