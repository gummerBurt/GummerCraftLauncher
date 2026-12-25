/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.GameMigrate;
import com.gummer.launcher.manage.InstanceCopies;
import com.gummer.launcher.manage.WorldImport;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Instance;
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
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 15.12.2026 (гаммер: «гравець мав збірку на 26.3 і хоче змігрувати на 26.4»): вікно «Інша версія Minecraft». Вибір версії,
 * що з модами (є версія, ще немає), і збірка переходить на неї. Логіка: {@link GameMigrate}, повернення: GamePrevious.
 */
public final class GameMigrateDialog {

    private static final Logger log = Logger.getLogger(GameMigrateDialog.class.getName());

    private final Window owner;
    private final Launcher launcher;
    private final Instance source;
    private final List<Instance> targets;
    private final Consumer<String> created;

    private final JDialog d;
    private final JComboBox<String> version = new JComboBox<String>();
    private final JPanel result = new JPanel(new MigLayout("insets 0, wrap 1, gap 0 8, fillx", "[grow,fill]", ""));
    private final JButton go = KidUi.iconButton(LookUi.primary(new JButton(tr("migrate.go"))), FunIcon.Kind.ROCKET);
    private GameMigrate.Plan plan;
    /** Червоний перемикач «Перенести і світи» (лише старіша версія). */
    final JCheckBox risk = new JCheckBox();
    /** 16.12.2026 (гаммер): перемкнути саму збірку чи зробити копію на іншій версії. */
    final KidUi.Tile self = KidUi.Tile.small(FunIcon.Kind.ROCKET, tr("migrate.mode.self"), tr("migrate.mode.selfSub"), 230);
    final KidUi.Tile copy = KidUi.Tile.small(FunIcon.Kind.COPY, tr("migrate.mode.copy"), tr("migrate.mode.copySub"), 230);
    private int asked;

    /** @param created назва теки збірки після переходу */
    public static void show(Window owner, Launcher launcher, Instance source, Consumer<String> created) {
        List<Instance> targets = GameMigrate.targets(launcher, source);
        // 17.12.2026 (тест 1.46, гаммер: «додати в список доступних версій, навіть якщо вона попередня»): версія
        // збереженої попередньої копії теж у списку. «Повернутись» віддає ту копію як була, а тут поточна збірка
        // переходить на ту саму версію з усім, що в ній зараз; стара копія лишається в ланцюжку попередніх.
        if (targets.isEmpty()) {
            JOptionPane.showMessageDialog(owner, tr("migrate.noVersions"), tr("migrate.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        new GameMigrateDialog(owner, launcher, source, targets, created).open();
    }

    GameMigrateDialog(Window owner, Launcher launcher, Instance source, List<Instance> targets, Consumer<String> created) {
        this.owner = owner;
        this.launcher = launcher;
        this.source = source;
        this.targets = targets;
        this.created = created;
        this.d = new JDialog(owner, tr("migrate.title"), Dialog.ModalityType.DOCUMENT_MODAL);
        this.d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
    }

    private static String tr(String key, Object... args) {
        return args.length == 0 ? SharedLocale.tr(key) : SharedLocale.tr(key, args);
    }

    private static JLabel label(String key) {
        JLabel l = new JLabel(tr(key));
        l.setForeground(LookTheme.palette().text);
        return l;
    }

    private Instance base() {
        return targets.get(Math.max(0, version.getSelectedIndex()));
    }

    private boolean hasWorlds() {
        File[] w = new File(source.getContentDir(), "saves").listFiles(f -> new File(f, "level.dat").isFile());
        return w != null && w.length > 0;
    }

    JPanel content() {
        JPanel root = KidUi.column();
        root.add(KidUi.header(FunIcon.Kind.ROCKET, tr("migrate.title"), tr("migrate.sub")));
        JPanel pick = new JPanel(new MigLayout("insets 0, gap 10 6, fillx", "[][grow,fill]", "[32!]"));
        pick.setOpaque(false);
        pick.add(label("migrate.version"));
        for (Instance i : targets) version.addItem(InstanceCopies.kindTitleOf(i));
        pick.add(version, "wmin 0");
        root.add(pick, "gaptop 4, wmin 0");
        root.add(KidUi.choice(self, copy), "wmin 0");
        Runnable mode = () -> {
            go.setText(tr(copy.isSelected() ? "migrate.mode.copy" : "migrate.go"));
            if (plan != null) show(plan);
        };
        self.onChange(mode);
        copy.onChange(mode);
        if (com.gummer.launcher.modrinth.MrpackUpdate.canUpdate(source)) {
            root.add(KidUi.tipRow(FunIcon.Kind.BOX, tr("migrate.modpack")), "wmin 0");
        }
        result.setOpaque(false);
        root.add(WorldImportDialog.scroll(result), "h 190!, wmin 0, gaptop 4");
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.putClientProperty("FlatLaf.styleClass", null);
        cancel.addActionListener(e -> d.dispose());
        go.putClientProperty("FlatLaf.styleClass", null);
        go.addActionListener(e -> start());
        JPanel buttons = new JPanel(new MigLayout("insets 0, gap 8", "push[][]", "[34!]"));
        buttons.setOpaque(false);
        buttons.add(cancel, "h 34!");
        buttons.add(go, "h 34!");
        root.add(buttons, "gaptop 6, gapbottom 4");
        return root;
    }

    private void open() {
        d.setContentPane(content());
        version.addActionListener(e -> look());
        look();
        LookUi.decorate(d, owner);
        KidUi.refit(d);
        d.setVisible(true);
        asked++; // закрите вікно: відповідь пошуку вже не потрібна
    }

    /** Що з модами на вибраній версії (у фоні). */
    private void look() {
        final Instance base = base();
        final int mine = ++asked;
        plan = null;
        go.setEnabled(false);
        result.removeAll();
        JLabel wait = com.gummer.launcher.look.Loading.autoDots(new JLabel(tr("migrate.searching")));
        wait.setForeground(LookTheme.palette().text2);
        result.add(wait, "wmin 0");
        result.revalidate();
        result.repaint();
        new SwingWorker<GameMigrate.Plan, Void>() {
            @Override
            protected GameMigrate.Plan doInBackground() throws Exception {
                return GameMigrate.plan(launcher, source, base);
            }

            @Override
            protected void done() {
                if (mine != asked) return;
                try {
                    show(get());
                } catch (Exception e) {
                    log.log(Level.WARNING, "Migration: mods of " + source.getName() + " not checked", e);
                    result.removeAll();
                    result.add(KidUi.tipRow(FunIcon.Kind.CONFUSED, tr("migrate.failed")), "wmin 0");
                    JButton again = LookUi.secondary(new JButton(tr("migrate.again")));
                    again.addActionListener(x -> look());
                    result.add(again, "growx 0, h 32!");
                    result.revalidate();
                    result.repaint();
                }
            }
        }.execute();
    }

    void show(GameMigrate.Plan p) {
        plan = p;
        result.removeAll();
        int ready = p.of(GameMigrate.State.FOUND).size() + p.of(GameMigrate.State.SAME).size();
        List<GameMigrate.Item> none = p.of(GameMigrate.State.NONE), site = p.of(GameMigrate.State.SITE);
        if (ready + none.size() + site.size() == 0) {
            result.add(KidUi.tipRow(FunIcon.Kind.CHECK, tr("migrate.noMods")), "wmin 0");
        } else {
            if (ready > 0) result.add(KidUi.tipRow(FunIcon.Kind.CHECK, tr("migrate.ready", ready, ready + none.size() + site.size(), p.game)), "wmin 0");
            if (!site.isEmpty()) result.add(KidUi.tipRow(FunIcon.Kind.HAND, tr("migrate.site", names(site))), "wmin 0");
            if (!none.isEmpty()) {
                result.add(KidUi.tipRow(FunIcon.Kind.CONFUSED, tr("migrate.none", p.game, names(none))), "wmin 0");
                if (hasWorlds() && !p.older()) result.add(KidUi.tipRow(FunIcon.Kind.GRASS, tr(copy.isSelected() ? "migrate.worldsWarnCopy" : "migrate.worldsWarn")), "wmin 0");
            }
        }
        for (java.awt.event.ItemListener l : risk.getItemListeners()) risk.removeItemListener(l);
        risk.setSelected(false); // інша версія: вирішити ще раз
        if (p.older() && hasWorlds()) {
            final JPanel stay = KidUi.tipRow(FunIcon.Kind.GRASS, tr(copy.isSelected() ? "migrate.olderCopy" : "migrate.older"));
            result.add(stay, "wmin 0, hidemode 3");
            // 16.12.2026: у межах однієї лінійки (26.x -> 26.y) м'якше, ніж через лінійки (Worlds.sameLine)
            String mild = com.gummer.launcher.manage.Worlds.sameLine(p.game, p.fromGame) ? "Mild" : "";
            result.add(KidUi.dangerRow(tr((copy.isSelected() ? "migrate.riskCopy" : "migrate.risk") + mild),
                    tr((copy.isSelected() ? "migrate.riskSubCopy" : "migrate.riskSub") + mild), risk, KidUi.W - 130), "wmin 0");
            risk.addItemListener(e -> {
                stay.setVisible(!risk.isSelected());
                result.revalidate();
            });
        }
        go.setEnabled(true);
        result.revalidate();
        result.repaint();
    }

    private static String names(List<GameMigrate.Item> l) {
        List<String> n = new ArrayList<String>();
        for (GameMigrate.Item i : l) n.add(i.name);
        return String.join(", ", n);
    }

    private void start() {
        if (plan == null) return;
        File[] w = new File(source.getContentDir(), "saves").listFiles(File::isDirectory);
        if (w != null) {
            for (File x : w) {
                if (!WorldImport.isOpen(x)) continue;
                JOptionPane.showMessageDialog(d, KidUi.dialogText(tr("worldImport.open", x.getName()), 420), tr("migrate.title"), JOptionPane.INFORMATION_MESSAGE);
                return;
            }
        }
        final GameMigrate.Plan p = plan;
        final GameMigrate job = new GameMigrate(launcher, p, risk.isSelected(), copy.isSelected());
        d.dispose();
        com.google.common.util.concurrent.ListenableFuture<String> task = launcher.getExecutor().submit(job);
        ObservableFuture<String> future = new ObservableFuture<String>(task, job);
        ProgressDialog.showProgress(owner, future, tr("migrate.title"), tr("manage.copy.preparing"));
        SwingHelper.addErrorDialogCallback(owner, future);
        future.addListener(() -> {
            try {
                String made = task.get();
                String text = summary(p, job);
                JOptionPane.showMessageDialog(owner, KidUi.dialogText(text, 460), tr("migrate.title"), JOptionPane.INFORMATION_MESSAGE);
                created.accept(made);
            } catch (Exception ignored) {
                // помилку показав addErrorDialogCallback, збірка лишилась на старій версії
            }
        }, SwingExecutor.INSTANCE);
    }

    static String summary(GameMigrate.Plan p, GameMigrate job) {
        StringBuilder s = new StringBuilder(job.separate ? tr("migrate.doneCopy", job.title, p.game, p.source.getTitle())
                : tr("migrate.done", job.title, p.game, p.fromGame));
        if (job.risky) s.append("\n\n").append((job.separate ? tr("migrate.doneRiskCopy", p.source.getTitle()) : tr("migrate.doneRisk", p.fromGame)));
        if (!job.held.isEmpty()) s.append("\n\n").append(tr("migrate.doneHeld", String.join(", ", job.held)));
        if (!job.waiting.isEmpty()) s.append("\n\n").append(tr("migrate.doneWaiting", String.join(", ", job.waiting)));
        if (!job.missing.isEmpty()) s.append("\n\n").append(tr("migrate.doneMissing", String.join(", ", job.missing)));
        return s.toString();
    }
}
