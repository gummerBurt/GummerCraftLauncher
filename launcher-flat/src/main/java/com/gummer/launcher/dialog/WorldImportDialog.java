/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.GameMigrate;
import com.gummer.launcher.manage.InstanceCopies;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.LauncherImport;
import com.gummer.launcher.manage.WorldImport;
import com.gummer.launcher.manage.Worlds;
import com.gummer.launcher.swing.Mig;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;
import com.skcraft.launcher.util.SwingExecutor;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 15.12.2026 (гаммер: «перенести світ»): вікно «Перенести світ». Крок 1: світи інших лаунчерів, тека чи zip; крок 2: збірка
 * (та, що підходить світу за версією і модлоадером, перша). Відкрите зі сторінки «Світи» збірки, переносить одразу в неї.
 * Логіка: {@link WorldImport}.
 */
public final class WorldImportDialog {

    private static final Logger log = Logger.getLogger(WorldImportDialog.class.getName());

    private final Window owner;
    private final Launcher launcher;
    /** Збірка, в яку переносимо, або null: гравець вибирає. */
    private final Instance fixed;
    /** 16.12.2026: список бекапів світів лаунчера замість світів інших лаунчерів. */
    private final boolean backups;
    /** 16.12.2026: світи лише цієї збірки іншого лаунчера («Перенести лише світ (N)» в імпорті), або null. */
    private LauncherImport.Found only;
    private final Consumer<String> created;
    private final Runnable done;

    private final JDialog d;
    private final JPanel list = new JPanel(Mig.of("insets 2, wrap 1, gap 0 8, fillx", "[grow,fill]", ""));
    private final Set<String> shown = new HashSet<String>();

    /**
     * @param fixed   збірка, в яку переносимо, або null: вибрати у вікні
     * @param created для світу створено нову збірку з такою назвою теки
     * @param done    світ перенесено в наявну збірку
     */
    public static void show(Window owner, Launcher launcher, Instance fixed, Consumer<String> created, Runnable done) {
        new WorldImportDialog(owner, launcher, fixed, created, done, false).open();
    }

    /**
     * 16.12.2026 (гаммер: «я забекапив світ, а де він - хз. В лаунчері мав би бути доступний список бекапів світів з
     * інформацією версія - модлоадер/ваніль - час створення - назва, і там же гравець мав би мати змогу його кудись
     * перенести в якусь збірку»): бекапи всіх збірок; клік відновлює бекап у збірку, як перенос світу (ті самі
     * перевірки версії і модів), правий клік: показати в теці чи видалити. fixed: відновити саме в неї, її бекапи зверху.
     */
    public static void showBackups(Window owner, Launcher launcher, Instance fixed, Consumer<String> created, Runnable done) {
        new WorldImportDialog(owner, launcher, fixed, created, done, true).open();
    }

    /** 16.12.2026: світи однієї знайденої збірки іншого лаунчера, далі «В яку збірку?». */
    public static void showWorldsOf(Window owner, Launcher launcher, LauncherImport.Found build, Consumer<String> created) {
        WorldImportDialog w = new WorldImportDialog(owner, launcher, null, created, null, false);
        w.only = build;
        w.open();
    }

    /** 27.12.2026: світ, який надіслав друг: уже скачаний файл, одразу «В яку збірку?». Повертається, коли вікно закрито. */
    static void showFile(Window owner, Launcher launcher, File zip, Consumer<String> created) {
        showFile(owner, launcher, zip, null, created, null);
    }

    /** 29.12.2026: світ, перетягнутий у вікно; {@code fixed}: одразу в цю збірку. */
    static void showFile(Window owner, Launcher launcher, File zip, Instance fixed, Consumer<String> created, Runnable done) {
        WorldImportDialog w = new WorldImportDialog(owner, launcher, fixed, created, done, false);
        w.zip = zip;
        w.open();
    }

    private File zip;

    private WorldImportDialog(Window owner, Launcher launcher, Instance fixed, Consumer<String> created, Runnable done, boolean backups) {
        this.owner = owner;
        this.launcher = launcher;
        this.fixed = fixed;
        this.created = created;
        this.done = done;
        this.backups = backups;
        this.d = new JDialog(owner, tr(backups ? "worldBackups.title" : "worldImport.title"), Dialog.ModalityType.DOCUMENT_MODAL);
        this.d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
    }

    private static String tr(String key, Object... args) {
        return args.length == 0 ? SharedLocale.tr(key) : SharedLocale.tr(key, args);
    }

    private static JButton button(JButton b) {
        b.putClientProperty("FlatLaf.styleClass", null);
        return b;
    }

    static JScrollPane scroll(JComponent c) {
        JScrollPane s = new JScrollPane(c);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.setOpaque(false);
        s.getViewport().setOpaque(false);
        s.getVerticalScrollBar().setUnitIncrement(16);
        s.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        return s;
    }

    /** 16.12.2026 (гаммер): скопіювати світ чи повністю перенести. */
    static KidUi.Tile[] modes() {
        return new KidUi.Tile[]{
                KidUi.Tile.small(FunIcon.Kind.COPY, tr("world.mode.copy"), tr("world.mode.copySub"), 230),
                KidUi.Tile.small(FunIcon.Kind.SEND, tr("world.mode.move"), tr("world.mode.moveSub"), 230)};
    }

    final KidUi.Tile[] mode = modes();

    private boolean moving(WorldImport.Found f) {
        return mode[1].isSelected() && WorldImport.movable(f);
    }

    JPanel worldsStep() {
        JPanel root = KidUi.column();
        if (backups) {
            root.add(KidUi.header(FunIcon.Kind.SHIELD, tr("worldBackups.title"),
                    fixed != null ? tr("worldBackups.subInto", fixed.getTitle()) : tr("worldBackups.sub")));
        } else {
            root.add(KidUi.header(FunIcon.Kind.GRASS, tr("worldImport.title"), only != null ? tr("worldImport.subFrom", only.title)
                    : fixed != null ? tr("worldImport.subInto", fixed.getTitle()) : tr("worldImport.sub")));
        }
        // куди вже відомо: клік по світу одразу починає, тож вибір тут; інакше він на кроці «В яку збірку?»
        // (бекап завжди лишається на місці, тож для бекапів вибору немає)
        if (fixed != null && !backups) root.add(KidUi.choice(mode[0], mode[1]), "wmin 0");
        root.add(LookUi.title(tr(backups ? "worldBackups.which" : "worldImport.which"), 16f), "gaptop 2");
        list.setOpaque(false);
        JLabel wait = com.gummer.launcher.look.Loading.autoDots(new JLabel(tr(backups ? "worldBackups.searching" : "worldImport.searching")));
        wait.setForeground(LookTheme.palette().text2);
        list.add(wait, "wmin 0");
        root.add(scroll(list), fixed != null ? "h 240!, wmin 0" : "h 320!, wmin 0");

        JButton folder = button(KidUi.iconButton(LookUi.secondary(new JButton(tr("worldImport.folder"))), FunIcon.Kind.FOLDER));
        folder.addActionListener(e -> {
            File dir = new com.gummer.launcher.swing.NativeFileDialog(d).title(tr("worldImport.folderTitle")).openFolder();
            if (dir != null) look(dir);
        });
        if (!backups) com.gummer.launcher.swing.NativeFileDialog.prewarm(); // 17.12.2026: Провідник відкривається без затримки
        JButton zip = button(KidUi.iconButton(LookUi.secondary(new JButton(tr("worldImport.zip"))), FunIcon.Kind.BOX));
        zip.addActionListener(e -> {
            File f = new com.gummer.launcher.swing.NativeFileDialog(d).title(tr("worldImport.zipTitle"))
                    .filter("ZIP (.zip, .mcworld)", "zip", "mcworld").openFile();
            if (f != null) look(f);
        });
        JButton cancel = button(LookUi.secondary(new JButton(tr("button.cancel"))));
        cancel.addActionListener(e -> d.dispose());
        JPanel buttons = new JPanel(Mig.of("insets 0, gap 8", "[][]push[]", "[34!]"));
        buttons.setOpaque(false);
        if (backups) {
            JButton dir = button(KidUi.iconButton(LookUi.secondary(new JButton(tr("manage.worlds.openBackups"))), FunIcon.Kind.FOLDER));
            dir.addActionListener(e -> {
                File all = new File(launcher.getBaseDir(), Worlds.BACKUPS);
                //noinspection ResultOfMethodCallIgnored
                all.mkdirs();
                SwingHelper.browseDir(all, d);
            });
            buttons.add(dir, "h 34!");
            buttons.add(new JLabel(), "w 0!");
        } else {
            buttons.add(folder, "h 34!");
            buttons.add(zip, "h 34!");
        }
        buttons.add(cancel, "h 34!");
        root.add(buttons, "gaptop 6, gapbottom 4");
        return root;
    }

    private void open() {
        d.setContentPane(worldsStep());
        if (zip != null) {
            look(zip);
            LookUi.decorate(d, owner);
            KidUi.refit(d);
            d.setVisible(true);
            return;
        }
        launcher.getExecutor().submit(() -> {
            List<WorldImport.Found> found;
            try {
                found = backups ? WorldImport.backups(launcher) : only != null ? WorldImport.ofBuild(only) : WorldImport.scan();
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "World import: scan failed", e);
                found = Collections.emptyList();
            }
            if (backups && fixed != null) { // бекапи цієї збірки зверху, далі решта, кожні від новішого
                List<WorldImport.Found> own = new ArrayList<WorldImport.Found>(), rest = new ArrayList<WorldImport.Found>();
                for (WorldImport.Found f : found) (f.origin == fixed ? own : rest).add(f);
                own.addAll(rest);
                found = own;
            }
            final List<WorldImport.Found> got = found;
            log.info("World import: " + got.size() + (backups ? " world backups" : " worlds in other launchers"));
            SwingUtilities.invokeLater(() -> fill(got, false));
        });
        LookUi.decorate(d, owner);
        KidUi.refit(d);
        d.setVisible(true);
    }

    /** Світи у вибраній теці чи архіві: один одразу йде далі, кілька стають угорі списку. */
    /** Вміст вікна до екрана «Читаю...», щоб повернути його перед питанням чи помилкою. */
    private java.awt.Container calm;

    /**
     * 17.12.2026 (тест 1.46, гаммер: «Коли я обрав zip, гра потупила, і десь за секунду з'явився прогрес бар - на цьому
     * моменті пиздюк може затупити і почати клацати щось інше»): архів читається у фоні, але вікно лише міняло курсор.
     * Тепер одразу екран з крапками, далі прогрес.
     */
    private void reading(String what) {
        if (calm == null) calm = d.getContentPane();
        JPanel p = KidUi.column();
        p.add(KidUi.header(FunIcon.Kind.BOX, tr("worldImport.title"), what));
        JLabel l = com.gummer.launcher.look.Loading.autoDots(new JLabel(tr("worldImport.reading")));
        l.setForeground(LookTheme.palette().text2);
        p.add(l, "gaptop 12, wmin 0");
        d.setContentPane(p);
        d.revalidate();
        d.repaint();
    }

    /** Повернути вміст вікна після {@link #reading}. */
    private void calmDown() {
        if (calm == null) return;
        d.setContentPane(calm);
        calm = null;
        d.revalidate();
        d.repaint();
    }

    private void look(final File f) {
        d.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        reading(f.getName());
        new SwingWorker<List<WorldImport.Found>, Void>() {
            @Override
            protected List<WorldImport.Found> doInBackground() throws Exception {
                return f.isDirectory() ? WorldImport.fromFolder(f) : WorldImport.fromZip(f);
            }

            @Override
            protected void done() {
                d.setCursor(Cursor.getDefaultCursor());
                List<WorldImport.Found> found;
                try {
                    found = get();
                } catch (Exception e) {
                    calmDown();
                    log.log(Level.INFO, "World import: cannot read " + f, e);
                    say(tr("worldImport.badZip", f.getName()));
                    if (zip != null) d.dispose();
                    return;
                }
                if (found.isEmpty()) {
                    calmDown();
                    say(tr("worldImport.nothing", f.getName()));
                    if (zip != null) d.dispose();
                } else if (found.size() == 1) {
                    if (zip != null) fill(found, true); // сюди вікно повертається після питання чи помилки
                    choose(found.get(0)); // одразу у збірку: екран «Читаю...» лишається до прогресу
                } else {
                    calmDown();
                    fill(found, true);
                }
            }
        }.execute();
    }

    private void say(String text) {
        JOptionPane.showMessageDialog(d, KidUi.dialogText(text, 420), tr("worldImport.title"), JOptionPane.INFORMATION_MESSAGE);
    }

    void fill(List<WorldImport.Found> found, boolean top) {
        if (shown.isEmpty()) list.removeAll();
        int at = 0;
        for (WorldImport.Found f : found) {
            if (!shown.add(f.dir != null ? f.dir.getAbsolutePath() : f.zip.getAbsolutePath() + "!" + f.where + f.title)) continue;
            if (top) list.add(row(f), "wmin 0", at++);
            else list.add(row(f), "wmin 0");
        }
        if (shown.isEmpty()) list.add(KidUi.tipRow(FunIcon.Kind.CONFUSED, tr(backups ? "worldBackups.none" : "worldImport.none")), "wmin 0");
        list.revalidate();
        list.repaint();
    }

    private static String loaderTitle(WorldImport.Found f) {
        String t = InstanceCopies.sectionTitle(f.loader());
        return t == null ? "Minecraft" : t;
    }

    private JPanel row(final WorldImport.Found f) {
        LookTheme.Palette pal = LookTheme.palette();
        JPanel r = LookUi.card("insets 8 12 8 10, gap 12 0, fillx", "[][grow,fill]", "[]0[]");
        r.add(FunIcon.label(f.problem == null ? FunIcon.Kind.GRASS : FunIcon.Kind.CONFUSED, 32), "spany 2");
        JLabel t = LookUi.title(f.title, 14f);
        r.add(t, "wmin 0, wrap");
        String version = f.problem != null ? "" : "  ·  " + (f.mc() != null ? loaderTitle(f) + " " + f.mc() : tr("worldImport.oldVersion"));
        String sub = f.where + version + "  ·  " + new SimpleDateFormat("dd.MM.yyyy").format(new Date(f.played));
        if (f.backupOf != null) { // бекап: версія і модлоадер, коли зроблено (з часом), розмір, з якої збірки
            sub = (f.mc() != null ? loaderTitle(f) + " " + f.mc() : f.problem == null ? tr("worldImport.oldVersion") : tr("worldBackups.broken"))
                    + "  ·  " + new SimpleDateFormat("dd.MM.yyyy HH:mm").format(new Date(f.played))
                    + "  ·  " + tr("worldBackups.size", Math.max(1, f.zip.length() / (1024 * 1024)))
                    + "  ·  " + tr(f.origin != null ? "worldBackups.from" : "worldBackups.fromGone", f.where);
            r.setToolTipText(tr("worldBackups.rowTip"));
            r.setComponentPopupMenu(backupMenu(f, r));
        }
        JLabel s = new JLabel(sub);
        s.setForeground(pal.text3);
        s.setFont(s.getFont().deriveFont(12f));
        r.add(s, "wmin 0");
        if (f.problem != null) t.setForeground(pal.text3);
        r.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        r.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e)) choose(f);
            }
        });
        return r;
    }

    /** Правий клік по бекапу: показати в теці, видалити (у кошик). */
    private JPopupMenu backupMenu(final WorldImport.Found f, final JPanel row) {
        JPopupMenu m = new JPopupMenu();
        JMenuItem reveal = new JMenuItem(tr("worldBackups.reveal"));
        reveal.addActionListener(e -> {
            if (!com.gummer.launcher.util.ForegroundGrant.revealFile(f.zip)) SwingHelper.browseDir(f.zip.getParentFile(), d);
        });
        m.add(reveal);
        JMenuItem del = new JMenuItem(tr("worldBackups.delete"));
        del.addActionListener(e -> {
            if (!SwingHelper.confirmDialog(d, tr("worldBackups.deleteAsk", f.zip.getName()), tr("worldBackups.title"))) return;
            if (!com.gummer.launcher.manage.GamePrevious.toTrash(f.zip) || f.zip.exists()) {
                say(tr("worldBackups.deleteFailed", f.zip.getName()));
                return;
            }
            log.info("World backup to the recycle bin: " + f.zip);
            list.remove(row);
            if (list.getComponentCount() == 0) list.add(KidUi.tipRow(FunIcon.Kind.CONFUSED, tr("worldBackups.none")), "wmin 0");
            list.revalidate();
            list.repaint();
        });
        m.add(del);
        return m;
    }

    private void choose(WorldImport.Found f) {
        if (f.problem != null) {
            calmDown();
            say(tr("worldImport.problem." + f.problem, f.title));
            return;
        }
        if (f.dir != null && WorldImport.isOpen(f.dir)) {
            calmDown();
            say(tr("worldImport.open", f.title));
            return;
        }
        // 16.12.2026 (гаммер: «я відкрив "бекапи" ... Чому я не бачу там ото вікна "в яку збірку"? я бачу лише "світ з
        // новішої версії"»): бекап завжди з вибором збірки, ця збірка лише перша в ньому
        if (fixed != null && !backups) {
            into(f, fixed);
            return;
        }
        calm = null; // далі свій крок, екран «Читаю...» більше не потрібен
        d.setContentPane(targetsStep(f));
        KidUi.refit(d);
    }

    // ------------------------------------------------------------------ куди

    /** Чи підходить збірка світу: та сама версія гри і модлоадер. */
    private static boolean fits(WorldImport.Found f, Instance i) {
        return f.mc() != null && f.mc().equals(InstanceCopies.minecraftVersionOf(i))
                && (f.loader() == null || f.loader().equals(InstanceCopies.sectionOf(i)));
    }

    JPanel targetsStep(final WorldImport.Found f) {
        final JPanel root = KidUi.column();
        root.add(KidUi.header(FunIcon.Kind.COPY, tr("manage.worlds.kid.whereTitle"),
                tr("worldImport.whereSub", f.title, f.mc() != null ? loaderTitle(f) + " " + f.mc() : "Minecraft")));
        if (WorldImport.movable(f)) root.add(KidUi.choice(mode[0], mode[1]), "wmin 0");
        JPanel grid = new JPanel(Mig.of("insets 2 2 2 14, gap 10 10, wrap 3, fillx", "[grow,fill,sg t][grow,fill,sg t][grow,fill,sg t]", "[fill]"));
        grid.setOpaque(false);
        List<Instance> good = new ArrayList<Instance>(), rest = new ArrayList<Instance>();
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) {
                if (com.skcraft.launcher.swing.InstanceTableModel.isBrowser(i) || !com.gummer.launcher.manage.InstanceCopies.ready(i) || InstanceMods.packModsLocked(i)) continue;
                (fits(f, i) ? good : rest).add(i);
            }
        }
        // бекап: його збірка першою, з позначкою; відкрито зі «Світів» збірки: вона найперша
        if (f.origin != null && good.remove(f.origin)) good.add(0, f.origin);
        if (f.origin != null && rest.remove(f.origin)) rest.add(0, f.origin);
        if (backups && fixed != null && (good.remove(fixed) | rest.remove(fixed))) {
            grid.add(target(f, fixed, fits(f, fixed)), "wmin 0");
        }
        boolean sameBuild = f.build != null && f.build.problem == null && !"vanilla".equals(f.build.loader);
        // збірка, у якій світ жив, з тими самими модами: найнадійніше для світу з модами
        if (sameBuild) {
            grid.add(tile(FunIcon.Kind.BOX, tr("worldImport.sameMods"), f.build.title, () -> asNew(f, true)), "wmin 0");
        }
        for (Instance i : good) grid.add(target(f, i, true), "wmin 0");
        if (GameMigrate.baseOf(launcher, f.loader(), f.mc()) != null) {
            grid.add(tile(FunIcon.Kind.STAR, tr("worldImport.newBuild"), loaderTitle(f) + " " + f.mc(), () -> asNew(f, false)), "wmin 0");
        }
        for (Instance i : rest) grid.add(target(f, i, false), "wmin 0");
        if (grid.getComponentCount() == 0) root.add(KidUi.tipRow(FunIcon.Kind.CONFUSED, tr("manage.worlds.noTargets")), "wmin 0");
        else root.add(scroll(grid), "hmax 340, wmin 0");

        // світ від друга: вибирати інший нема з чого
        JButton back = button(zip != null ? LookUi.secondary(new JButton(tr("button.cancel"))) : KidUi.iconButton(LookUi.secondary(new JButton(tr("manage.worlds.kid.back"))), FunIcon.Kind.BACK));
        final Container before = d.getContentPane();
        back.addActionListener(e -> {
            if (zip != null) {
                d.dispose();
                return;
            }
            d.setContentPane(before);
            KidUi.refit(d);
        });
        JPanel buttons = new JPanel(Mig.of("insets 0", "[]push", "[34!]"));
        buttons.setOpaque(false);
        buttons.add(back, "h 34!");
        root.add(buttons, "gaptop 6, gapbottom 4");
        return root;
    }

    private static KidUi.Tile tile(FunIcon.Kind icon, String title, String sub, Runnable go) {
        String t = title.length() > 28 ? title.substring(0, 27) + "..." : title;
        KidUi.Tile tile = new KidUi.Tile(icon, t, sub, 170);
        tile.setToolTipText(title);
        return tile.onClick(go);
    }

    private KidUi.Tile target(final WorldImport.Found f, final Instance i, boolean good) {
        KidUi.Tile t = tile(FunIcon.Kind.GRASS, i.getTitle(), InstanceCopies.kindTitleOf(i), () -> into(f, i));
        if (backups && i == fixed && i != f.origin) t.setStatus(tr("worldBackups.here"), good);
        else if (i == f.origin) t.setStatus(tr("worldBackups.origin"), true);
        else if (good) t.setStatus(tr("worldImport.fits"), true);
        return t;
    }

    /** У наявну збірку; спершу все, що може зіпсувати світ. */
    private void into(final WorldImport.Found f, final Instance target) {
        if (d.getCursor().getType() == Cursor.WAIT_CURSOR) return; // другий клік, поки світ читається
        final String to = InstanceCopies.minecraftVersionOf(target), from = f.mc(), section = InstanceCopies.sectionOf(target);
        final boolean older = from != null && to != null && Worlds.compareGame(to, from) < 0, move = moving(f);
        // у копії щось зникне чи зламається: оригінал лишається, навіть коли вибрано «Перенести»
        final String keep = move ? " " + tr("world.keep") : "";
        if (older
                && !askCalm(() -> new DangerDialog(d, tr(Worlds.sameLine(to, from) ? "risk.textMild" : "risk.text", f.title, from, to)).ask())) return;
        // світ читається кілька секунд: не в потоці інтерфейсу
        d.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        reading(f.title);
        new SwingWorker<WorldImport.Missing, Void>() {
            @Override
            protected WorldImport.Missing doInBackground() {
                return WorldImport.missing(f, InstanceMods.modsDir(target));
            }

            @Override
            protected void done() {
                d.setCursor(Cursor.getDefaultCursor());
                if (!d.isDisplayable()) return; // вікно закрили, поки світ читався
                WorldImport.Missing m;
                try {
                    m = get();
                } catch (Exception e) {
                    calmDown();
                    log.log(Level.WARNING, "World import: content not checked", e);
                    return;
                }
                boolean safe = !older;
                if (!m.mods.isEmpty()) {
                    safe = false;
                    String names = String.join(", ", m.mods.subList(0, Math.min(8, m.mods.size())));
                    if (m.mods.size() > 8) names = tr("worldImport.more", names, m.mods.size() - 8);
                    calmDown();
                    if (!SwingHelper.confirmDialog(d, tr("worldImport.missing", names) + keep, tr("worldImport.title"))) return;
                } else if (!m.sure && f.modded() && !String.valueOf(f.loader()).equals(section)) {
                    safe = false;
                    calmDown();
                    if (!SwingHelper.confirmDialog(d, tr("worldImport.otherLoader", loaderTitle(f)) + keep, tr("worldImport.title"))) return;
                }
                copyInto(f, target, move && safe);
            }
        }.execute();
    }

    /** Питання поверх звичайного вмісту вікна, не поверх екрана «Читаю...». */
    private boolean askCalm(java.util.function.BooleanSupplier q) {
        calmDown();
        return q.getAsBoolean();
    }

    private void copyInto(final WorldImport.Found f, final Instance target, final boolean move) {
        run(() -> {
            WorldImport.importTo(launcher, f, target, move);
            return null;
        }, f, target.getTitle());
    }

    private void asNew(final WorldImport.Found f, final boolean mods) {
        // чиста збірка без модів світу: його блоки й предмети з модів зникнуть, оригінал лишається
        final boolean move = moving(f) && (mods || !f.modded());
        run(() -> WorldImport.importAsNew(launcher, f, mods, move), f, null);
    }

    private void run(Callable<String> job, final WorldImport.Found f, final String into) {
        d.dispose();
        com.google.common.util.concurrent.ListenableFuture<String> task = launcher.getExecutor().submit(job);
        ObservableFuture<String> future = new ObservableFuture<String>(task, new ProgressObservable() {
            @Override
            public double getProgress() {
                return -1;
            }

            @Override
            public String getStatus() {
                return tr("worldImport.progress", f.title);
            }
        });
        ProgressDialog.showProgress(owner, future, tr("worldImport.title"), tr("worldImport.progress", f.title));
        SwingHelper.addErrorDialogCallback(owner, future);
        future.addListener(() -> {
            try {
                String name = task.get();
                boolean gone = WorldImport.gone(f);
                if (mode[1].isSelected() && !gone) InstanceManageDialog.notifySuccess(tr("world.kept", f.title));
                else if (into != null) InstanceManageDialog.notifySuccess(tr(gone ? "world.moved" : "manage.worlds.copied", f.title, into));
                if (into != null) {
                    if (done != null) done.run();
                } else if (created != null) {
                    created.accept(name);
                }
            } catch (Exception ignored) {
                // помилку показав addErrorDialogCallback, недокопійований світ прибрано
            }
        }, SwingExecutor.INSTANCE);
    }
}
