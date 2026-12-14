/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.LauncherImport;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;
import com.skcraft.launcher.util.SwingExecutor;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Вікно «Імпорт з інших лаунчерів» (19.11.2026): список знайдених збірок Prism, MultiMC, CurseForge, ATLauncher,
 * Modrinth App, офіційного лаунчера і TLauncher з галочками, «Вибрати теку вручну» для нестандартних місць, галочка
 * «Копіювати світи». Логіка: {@link LauncherImport}. Однакове для трьох виглядів лаунчера.
 */
public final class ImportOtherDialog {

    private ImportOtherDialog() {
    }

    private static final java.util.logging.Logger log = java.util.logging.Logger.getLogger(ImportOtherDialog.class.getName());

    /**
     * @param onImported назва останньої імпортованої збірки (вибрати її і перечитати список); null: була помилка, лише перечитати
     *
     * <p>22.11.2026 (власник тестував у брата з кількома лаунчерами: «лаунчер підвисав і вікно імпорта не відкривалось»):
     * раніше вікно відкривалось лише після пошуку і підрахунку розміру кожної збірки зі світами (обхід усіх файлів), а
     * помилка в цьому фоновому завданні губилась без логу, і вікно не відкривалось зовсім. Тепер вікно одразу, пошук у
     * ньому з написом «Шукаю...», розміри дописуються пізніше, помилки в лог.</p>
     */
    public static void show(Window owner, Launcher launcher, Consumer<String> onImported) {
        open(owner, launcher, onImported);
    }

    /** Розміри знайдених збірок у фоні, підпис рядка оновлюється, коли розмір готовий. */
    private static void sizesLater(Launcher launcher, List<LauncherImport.Found> found, Map<LauncherImport.Found, JLabel> subs) {
        launcher.getExecutor().submit(() -> {
            long t0 = System.currentTimeMillis();
            for (LauncherImport.Found f : found) {
                if (f.problem != null) continue;
                try {
                    f.bytes = LauncherImport.size(f, true);
                } catch (RuntimeException e) {
                    log.log(java.util.logging.Level.WARNING, "Import: size of " + f.gameDir + " failed", e);
                    continue;
                }
                SwingUtilities.invokeLater(() -> {
                    JLabel l = subs.get(f);
                    if (l != null) l.setText(subText(f));
                });
            }
            log.info("Import: sizes of " + found.size() + " builds in " + (System.currentTimeMillis() - t0) + " ms");
        });
    }

    private static String subText(LauncherImport.Found f) {
        return f.source + "  ·  " + (f.mc != null ? f.loaderTitle() + " " + f.mc : "?")
                + (f.bytes > 0 ? "  ·  " + com.gummer.launcher.util.Uninstall.human(f.bytes,
                SharedLocale.tr("settings.danger.gb"), SharedLocale.tr("settings.danger.mb")) : "");
    }

    /**
     * 28.11.2026 (власник: «переведи в подібний стиль як у грі з другом тепер і імпорт з інших лаунчерів - з
     * опитувальником»): заголовок з іконкою, смужка кроків (Шукаю, Вибираєш, Переношу), знайдені збірки картками з
     * галочкою (клік по всій картці), «Копіювати світи» рядком з іконкою, «Вибрати теку вручну» з іконкою теки. Замість
     * абзацу пояснення одне речення. Логіка пошуку і переносу ({@link LauncherImport}) та сама.
     */
    private static void open(Window owner, Launcher launcher, Consumer<String> onImported) {
        final JDialog d = new JDialog(owner, SharedLocale.tr("import.title"), Dialog.ModalityType.DOCUMENT_MODAL);
        final LookTheme.Palette pal = LookTheme.palette();
        final JPanel root = KidUi.column();
        root.add(KidUi.header(FunIcon.Kind.BOX, SharedLocale.tr("import.kid.title"), SharedLocale.tr("import.kid.sub")));
        final String[] steps = {SharedLocale.tr("import.kid.step1"), SharedLocale.tr("import.kid.step2"), SharedLocale.tr("import.kid.step3")};
        final JPanel stepHolder = new JPanel(new BorderLayout());
        stepHolder.setOpaque(false);
        stepHolder.add(new KidUi.Stepper(steps, 0));
        root.add(stepHolder, "gaptop 4");
        root.add(LookUi.title(SharedLocale.tr("import.kid.what"), 16f), "gaptop 2");

        final JPanel list = new JPanel(new MigLayout("insets 2, wrap 1, gap 0 8, fillx", "[grow,fill]", ""));
        list.setOpaque(false);
        final Map<LauncherImport.Found, JCheckBox> boxes = new LinkedHashMap<LauncherImport.Found, JCheckBox>();
        final Map<LauncherImport.Found, JLabel> subs = new java.util.concurrent.ConcurrentHashMap<LauncherImport.Found, JLabel>();
        final JButton go = KidUi.iconButton(LookUi.primary(new JButton(SharedLocale.tr("import.kid.go"))), FunIcon.Kind.PLAY);
        go.putClientProperty("FlatLaf.styleClass", null);
        Runnable refreshGo = () -> {
            int n = 0;
            for (JCheckBox b : boxes.values()) if (b.isSelected()) n++;
            go.setEnabled(n > 0);
            go.setText(n > 1 ? SharedLocale.tr("import.kid.goN", n) : SharedLocale.tr("import.kid.go"));
        };
        Consumer<List<LauncherImport.Found>> fill = found -> {
            if (boxes.isEmpty()) list.removeAll(); // напис «Шукаю...» або «не знайдено»
            for (LauncherImport.Found f : found) {
                if (boxes.containsKey(f) || containsSame(boxes, f)) continue;
                JCheckBox b = new JCheckBox((String) null);
                b.setOpaque(false);
                JLabel sub = new JLabel(subText(f));
                subs.put(f, sub);
                list.add(buildRow(f, b, sub, refreshGo), "wmin 0");
                if (f.problem == null) b.setSelected(!f.dotMinecraft); // .minecraft часто спільна на всі версії: лише якщо гравець сам вибере
                boxes.put(f, b);
            }
            if (boxes.isEmpty()) {
                list.add(KidUi.tipRow(FunIcon.Kind.CONFUSED, SharedLocale.tr("import.kid.none")), "wmin 0");
            } else {
                stepHolder.removeAll();
                stepHolder.add(new KidUi.Stepper(steps, 1));
                stepHolder.revalidate();
                stepHolder.repaint();
            }
            refreshGo.run();
            list.revalidate();
            list.repaint();
        };
        JPanel searching = new JPanel(new MigLayout("insets 6 0 6 0, wrap 1, gap 0 6, fillx", "[grow,fill]", ""));
        searching.setOpaque(false);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        searching.add(bar, "h 8!");
        JLabel sl = com.gummer.launcher.look.Loading.autoDots(new JLabel(SharedLocale.tr("import.kid.searching"))); // 14.12.2026 (гаммер: «три крапочки ... всюди, де це треба»): «...» у тексті стає крапками, що біжать
        sl.setForeground(pal.text2);
        searching.add(sl);
        list.add(searching, "wmin 0");
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        root.add(scroll, "hmin 70, hmax 300, wmin 0");

        final JCheckBox worlds = new JCheckBox((String) null, true);
        root.add(KidUi.toggleRow(FunIcon.Kind.GRASS, SharedLocale.tr("import.kid.worlds"), SharedLocale.tr("import.kid.worldsSub"), null, worlds), "gaptop 2");

        JButton pick = KidUi.iconButton(LookUi.secondary(new JButton(SharedLocale.tr("import.pick"))), FunIcon.Kind.FOLDER);
        pick.putClientProperty("FlatLaf.styleClass", null);
        pick.setToolTipText(SharedLocale.tr("import.kid.pickTip"));
        // 29.11.2026 (власник: «велика кнопка "Імпорт збірки" - там теж варто додати імпорт через .mrpack, це перше місце
        // куди пішов мій брат імпортувати збірку»): файл модпака Modrinth чи CurseForge, як «Імпортувати збірку Modrinth
        // або CurseForge» у меню списку (друг надіслав файл з «Передати збірку другу»)
        JButton packFile = KidUi.iconButton(LookUi.secondary(new JButton(SharedLocale.tr("import.packFile"))), FunIcon.Kind.BOX);
        packFile.putClientProperty("FlatLaf.styleClass", null);
        packFile.setToolTipText(SharedLocale.tr("import.packFileTip"));
        JButton cancel = LookUi.secondary(new JButton(SharedLocale.tr("button.cancel")));
        cancel.putClientProperty("FlatLaf.styleClass", null);
        JPanel buttons = new JPanel(new MigLayout("insets 0, gap 8", "[][]push[][]", "[34!]"));
        buttons.setOpaque(false);
        buttons.add(pick, "h 34!");
        buttons.add(packFile, "h 34!");
        buttons.add(cancel, "h 34!");
        buttons.add(go, "h 34!");
        root.add(buttons, "gaptop 6, gapbottom 4");

        pick.addActionListener(e -> {
            File dir = new com.gummer.launcher.swing.NativeFileDialog(d).title(SharedLocale.tr("import.pickTitle")).openFolder();
            if (dir == null) return;
            d.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            launcher.getExecutor().submit(() -> {
                List<LauncherImport.Found> found;
                try {
                    found = LauncherImport.detect(dir);
                } catch (RuntimeException ex) {
                    log.log(java.util.logging.Level.WARNING, "Import: detect " + dir + " failed", ex);
                    found = new ArrayList<LauncherImport.Found>();
                }
                final List<LauncherImport.Found> got = found;
                log.info("Import: " + got.size() + " builds in the chosen folder " + dir);
                SwingUtilities.invokeLater(() -> {
                    List<LauncherImport.Found> found2 = got;
                    d.setCursor(Cursor.getDefaultCursor());
                    if (found2.isEmpty()) {
                        JOptionPane.showMessageDialog(d, SharedLocale.tr("import.notFound", dir.getAbsolutePath()),
                                SharedLocale.tr("import.title"), JOptionPane.INFORMATION_MESSAGE);
                        return;
                    }
                    fill.accept(found2);
                    for (LauncherImport.Found f : found2) {
                        JCheckBox b = boxes.get(f);
                        if (b != null && b.isEnabled() && found2.size() == 1) b.setSelected(true);
                    }
                    refreshGo.run();
                    sizesLater(launcher, found2, subs);
                });
            });
        });
        packFile.addActionListener(e -> {
            File file = new com.gummer.launcher.swing.NativeFileDialog(d).title(SharedLocale.tr("mrpack.chooseTitle"))
                    .filter("Modrinth, CurseForge (.mrpack, .zip)", "mrpack", "zip").openFile();
            if (file == null) return;
            d.dispose();
            importPackFile(owner, launcher, file, onImported);
        });
        cancel.addActionListener(e -> d.dispose());
        go.addActionListener(e -> {
            final List<LauncherImport.Found> chosen = new ArrayList<LauncherImport.Found>();
            for (Map.Entry<LauncherImport.Found, JCheckBox> en : boxes.entrySet()) {
                if (en.getValue().isSelected() && en.getKey().problem == null) chosen.add(en.getKey());
            }
            if (chosen.isEmpty()) return;
            d.dispose();
            run(owner, launcher, chosen, worlds.isSelected(), onImported);
        });

        // пошук у фоні, поки вікно вже відкрите
        launcher.getExecutor().submit(() -> {
            long t0 = System.currentTimeMillis();
            List<LauncherImport.Found> found;
            try {
                found = LauncherImport.scan();
            } catch (RuntimeException ex) {
                log.log(java.util.logging.Level.WARNING, "Import: scan failed", ex);
                found = new ArrayList<LauncherImport.Found>();
            }
            final List<LauncherImport.Found> got = found;
            log.info("Import: " + got.size() + " builds found in " + (System.currentTimeMillis() - t0) + " ms");
            SwingUtilities.invokeLater(() -> {
                fill.accept(got);
                sizesLater(launcher, got, subs);
            });
        });

        d.setContentPane(root);
        LookUi.decorate(d, owner);
        d.pack();
        d.setMinimumSize(new Dimension(720, 300));
        d.setLocationRelativeTo(owner);
        d.setVisible(true);
    }

    /** Картка знайденої збірки: іконка, назва, «звідки · версія · розмір», галочка праворуч; клік по картці перемикає. */
    private static JPanel buildRow(LauncherImport.Found f, final JCheckBox b, JLabel sub, Runnable changed) {
        LookTheme.Palette pal = LookTheme.palette();
        JPanel r = LookUi.card("insets 8 12 8 10, gap 12 0, fillx", "[][grow,fill][]", "[]0[]");
        r.add(FunIcon.label(f.problem == null ? FunIcon.Kind.BOX : FunIcon.Kind.CONFUSED, 32), "spany 2");
        JLabel t = LookUi.title(f.title, 14f);
        r.add(t, "wmin 0");
        r.add(b, "spany 2, wrap");
        sub.setForeground(pal.text3);
        sub.setFont(sub.getFont().deriveFont(12f));
        r.add(sub, "wmin 0");
        if (f.problem != null) {
            b.setEnabled(false);
            t.setForeground(pal.text3);
            JTextArea why = LookUi.body(SharedLocale.tr("import.problem." + f.problem), true);
            why.setFont(why.getFont().deriveFont(12f));
            r.add(why, "newline, skip 1, spanx 2, wmin 0");
            return r;
        }
        r.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> changed.run());
        r.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                b.doClick();
            }
        });
        return r;
    }

    private static boolean containsSame(Map<LauncherImport.Found, JCheckBox> boxes, LauncherImport.Found f) {
        for (LauncherImport.Found o : boxes.keySet()) {
            if (o.gameDir != null && o.gameDir.equals(f.gameDir) && String.valueOf(o.mc).equals(String.valueOf(f.mc))
                    && o.loader.equals(f.loader)) return true;
        }
        return false;
    }

    /** Файл модпака (.mrpack Modrinth чи .zip CurseForge): той самий імпорт, що з меню списку збірок. */
    private static void importPackFile(Window owner, Launcher launcher, File file, Consumer<String> onImported) {
        final com.gummer.launcher.modrinth.MrpackPacks importer = new com.gummer.launcher.modrinth.MrpackPacks();
        com.google.common.util.concurrent.ListenableFuture<String> task = launcher.getExecutor().submit(
                () -> importer.importFile(launcher, file));
        ObservableFuture<String> future = new ObservableFuture<String>(task, importer);
        ProgressDialog.showProgress(owner, future, SharedLocale.tr("mrpack.progressTitle"), SharedLocale.tr("mrpack.progressText", file.getName()));
        SwingHelper.addErrorDialogCallback(owner, future);
        future.addListener(() -> {
            try {
                String name = task.get();
                if (name != null) launcher.getConfig().setLastInstance(name);
                onImported.accept(name);
            } catch (Exception ignored) {
                onImported.accept(null); // помилку вже показав addErrorDialogCallback
            }
        }, SwingExecutor.INSTANCE);
    }

    private static void run(Window owner, Launcher launcher, List<LauncherImport.Found> chosen, boolean worlds,
                            Consumer<String> onImported) {
        final LauncherImport importer = new LauncherImport();
        com.google.common.util.concurrent.ListenableFuture<String> task = launcher.getExecutor().submit(() -> {
            String last = null;
            for (LauncherImport.Found f : chosen) last = importer.importOne(launcher, f, worlds);
            return last;
        });
        ObservableFuture<String> future = new ObservableFuture<String>(task, importer);
        ProgressDialog.showProgress(owner, future, SharedLocale.tr("import.progressTitle"),
                SharedLocale.tr("import.progressText", chosen.size()));
        SwingHelper.addErrorDialogCallback(owner, future);
        future.addListener(() -> {
            try {
                String name = task.get();
                if (name != null) onImported.accept(name);
            } catch (Exception ignored) {
                // помилку вже показав addErrorDialogCallback; збірки до помилки вже створено, тож список перечитати
                onImported.accept(null);
            }
        }, SwingExecutor.INSTANCE);
    }
}
