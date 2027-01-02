/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.GameMigrate;
import com.gummer.launcher.manage.InstanceCopies;
import com.gummer.launcher.manage.ModSets;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.manage.PackCatalog;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.ui.UiHooks;
import com.google.common.util.concurrent.ListenableFuture;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SwingExecutor;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 25.12.2026 (гаммер про «Нову збірку» на «Головній»: «зробити "майстер установки нової збірки" спеціально для цієї
 * кнопки (який модлоадер ти хочеш? якої версії майнкрафт? які моди ти туди хочеш?), короче за ручку провести»). Одне
 * вікно з чотирьох кроків, на кожному вже обрано те, що підійде новачку, тож можна просто тиснути «Далі».
 *
 * <p>Збірка це чиста копія розділу ({@link PackCatalog#copier}), гру ставить вікно ({@link UiHooks#installNew}), набори
 * після неї ставить {@link NewBuildQuiz.Chosen}, і його ж остання сторінка питає, що далі: грати чи додати ще моди.</p>
 */
final class BuildWizard {

    private static final Logger log = Logger.getLogger(BuildWizard.class.getName());

    static final String VANILLA = "vanilla", PACK = "pack";
    private static final String FPS = NewBuildQuiz.FPS, FRIEND = NewBuildQuiz.FRIEND;
    private static final int TILE_W = 170;
    /** Скільки версій видно плитками; решта у списку під ними. */
    private static final int TILES = 6;

    private final Window owner;
    private final Launcher launcher;
    private final JDialog d;
    private final JPanel root = new JPanel(new BorderLayout());
    /** Висота третього кроку: найвищого. */
    private int tallest = com.formdev.flatlaf.util.UIScale.scale(606);

    String loader = "fabric", game;
    final Set<String> sets = new LinkedHashSet<String>(Arrays.asList(FPS));
    private JTextField name;
    private String named;
    /** Перший запуск нового гравця ({@link FirstRun}), переносити з інших лаунчерів нічого. */
    private boolean first;
    private boolean moved, created;
    /** 01.01.2027, для події про перший запуск: до якого кроку дійшли (1-4) і чим закінчилось. */
    static int reached;
    static String ended = "-";

    private BuildWizard(Window owner, Launcher launcher) {
        this.owner = owner;
        this.launcher = launcher;
        d = new JDialog(owner, tr("wizard.window"), Dialog.ModalityType.DOCUMENT_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        root.setOpaque(false);
        d.setContentPane(root);
        LookUi.decorate(d, owner);
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    /** Кнопка «Нова збірка»: «Головна» і Ctrl+K. */
    static void open() {
        open(false);
    }

    /** @return гравець створює збірку чи пішов її переносити (false: закрив вікно) */
    static boolean open(boolean first) {
        Window owner = CommunityDock.mainWindow();
        Launcher launcher = BuildShare.launcher;
        if (launcher == null || UiHooks.installNew == null) {
            CommunityDock.openBuild(null);
            return true;
        }
        if (ProgressDialog.refuseWhileBusy(owner)) return true;
        BuildWizard w = new BuildWizard(owner, launcher);
        w.first = first;
        w.step(0);
        SwingUtilities.invokeLater(() -> KidUi.refit(w.d)); // підписи плиток знають свою висоту лише після показу
        ended = "closed";
        w.d.setVisible(true);
        if (w.moved) ended = "import";
        else if (w.created) ended = PACK.equals(w.loader) ? "catalog" : "new";
        if (w.moved) UiHooks.importBuilds.run();
        return w.moved || w.created;
    }

    // ------------------------------------------------------------------ сторінки

    private boolean vanilla() {
        return VANILLA.equals(loader);
    }

    private String kind() {
        return kindOf(loader, game);
    }

    static String kindOf(String loader, String game) {
        return (VANILLA.equals(loader) ? "Minecraft" : ModrinthPage.loaderTitle(loader)) + " " + game;
    }

    void step(int n) {
        reached = Math.max(reached, n + 1);
        root.removeAll();
        final JPanel p = new JPanel(Mig.of("insets 20 22 18 22, wrap 1, gap 0 10, fillx", "[grow,fill]", "")) {
            @Override
            public Dimension getPreferredSize() {
                // усі сторінки однієї висоти: «Далі» не бігає під мишею
                Dimension s = super.getPreferredSize();
                tallest = Math.max(tallest, s.height);
                return new Dimension(s.width, tallest);
            }
        };
        p.setOpaque(false);
        JButton next = LookUi.primary(new JButton());
        switch (n) {
            case 0:
                loaders(p, next);
                break;
            case 1:
                versions(p, next);
                break;
            case 2:
                mods(p, next);
                break;
            default:
                last(p, next);
        }
        // 25.12.2026 (гаммер: «не всі розуміють як імпортувати збірку»): перенесення видно там, де збірку створюють
        boolean bring = n == 0 && UiHooks.importBuilds != null;
        JPanel row = new JPanel(Mig.of("insets 0, gap 8", bring ? "[][]push[]" : "[]push[]", "[34!]"));
        row.setOpaque(false);
        JButton back = LookUi.secondary(new JButton(tr(n == 0 ? "button.cancel" : "wizard.back")));
        back.addActionListener(e -> {
            if (n == 0) d.dispose();
            else step(n == 3 && vanilla() ? 1 : n - 1);
        });
        row.add(back, "h 34!");
        if (bring) {
            JButton from = KidUi.iconButton(LookUi.secondary(new JButton(tr("quick.go.import"))), FunIcon.Kind.FOLDER);
            from.setToolTipText(tr("quick.go.import.sub"));
            from.addActionListener(e -> {
                DiskPick.answered(d, launcher);
                moved = true;
                d.dispose();
            });
            row.add(from, "h 34!");
        }
        row.add(next, "h 34!");
        p.add(row, n == 3 ? "pushy, aligny bottom, gapbottom 4" : "gaptop 4, gapbottom 4");
        root.add(p);
        d.getRootPane().setDefaultButton(next);
        root.revalidate();
        root.repaint();
        KidUi.refit(d);
        if (n == 3) {
            name.requestFocusInWindow();
            name.selectAll();
        } else next.requestFocusInWindow();
    }

    private void top(JPanel p, FunIcon.Kind icon, int n, String title, String sub) {
        p.add(KidUi.header(icon, title, sub));
        p.add(new KidUi.Stepper(new String[]{tr("wizard.step1"), tr("wizard.step2"), tr("wizard.step3"), tr("wizard.step4")}, n), "gaptop 4");
    }

    private static JPanel grid(Iterable<KidUi.Tile> tiles) {
        JPanel g = new JPanel(Mig.of("insets 0, wrap 3, gap 10 10, fill", "[grow,fill,sg t][grow,fill,sg t][grow,fill,sg t]", "[grow,fill,sg r]"));
        g.setOpaque(false);
        for (KidUi.Tile t : tiles) g.add(t, "wmin 0, w " + (KidUi.W - 20) / 3 + "!");
        return g;
    }

    /** Крок 1: модлоадер. */
    private void loaders(JPanel p, final JButton next) {
        top(p, first ? FunIcon.Kind.HAND : FunIcon.Kind.ROCKET, 0, tr(first ? "first.wizard" : "wizard.loader.title"),
                first ? tr("wizard.loader.title") + " " + tr("wizard.loader.sub") : tr("wizard.loader.sub"));
        final Map<String, KidUi.Tile> tiles = new LinkedHashMap<String, KidUi.Tile>();
        for (String l : new String[]{"fabric", "neoforge", "forge", "quilt", VANILLA}) {
            if (GameMigrate.versions(launcher, l).isEmpty()) continue;
            tiles.put(l, new KidUi.Tile(new JLabel(SwingHelper.createIcon(Launcher.class, "icon_" + l + ".png", 48, 48)),
                    VANILLA.equals(l) ? tr("wizard.loader.vanilla.title") : ModrinthPage.loaderTitle(l), tr("wizard.loader." + l), TILE_W));
        }
        if (UiHooks.openCatalog != null) {
            tiles.put(PACK, new KidUi.Tile(FunIcon.Kind.BOX, tr("wizard.loader.pack.title"), tr("wizard.loader.pack"), TILE_W));
        }
        if (!tiles.containsKey(loader) && !tiles.isEmpty()) loader = tiles.keySet().iterator().next();
        final List<String> ids = new ArrayList<String>(tiles.keySet());
        KidUi.Tile.radio(new ArrayList<KidUi.Tile>(tiles.values()), ids.indexOf(loader));
        final Runnable text = () -> next.setText(tr(PACK.equals(loader) ? "wizard.catalog" : "wizard.next"));
        for (final Map.Entry<String, KidUi.Tile> e : tiles.entrySet()) {
            e.getValue().onChange(() -> {
                if (!e.getValue().isSelected()) return;
                loader = e.getKey();
                text.run();
            });
        }
        text.run();
        if (DiskPick.again()) DiskPick.addRow(p, launcher, "gaptop 2"); // у першому вікні щойно був: лише після «Назад»
        p.add(grid(tiles.values()), "gaptop 2, growy, pushy");
        if (first) p.add(KidUi.tipRow(FunIcon.Kind.GLOBE, tr("first.servers")));
        next.setEnabled(!tiles.isEmpty());
        next.addActionListener(e -> {
            DiskPick.early(d, launcher);
            if (PACK.equals(loader)) {
                DiskPick.answered(d, launcher);
                created = true;
                d.dispose();
                UiHooks.openCatalog.accept(ModrinthBrowse.Kind.MODPACK);
            } else step(1);
        });
    }

    /**
     * Версії, які радимо плитками: перша та, під яку на Modrinth найбільше модів цього модлоадера (25.12.2026: Fabric 1.21.1
     * 21 тис., Forge 1.20.1 27 тис., NeoForge 1.21.1 24 тис., Quilt 1.20.1 5 тис.), далі теж з великим вибором.
     */
    static String[] popular(String loader) {
        switch (loader) {
            case "forge":
                return new String[]{"1.20.1", "1.19.2", "1.18.2", "1.16.5", "1.12.2"};
            case "neoforge":
                return new String[]{"1.21.1", "1.21.4", "26.1.2", "1.21.11", "26.2"};
            case "quilt":
                return new String[]{"1.20.1", "1.21.1", "1.21.11", "1.21.4", "1.20.4"};
            case VANILLA:
                return new String[]{"1.21.11", "1.21.1", "1.20.1", "1.16.5", "1.12.2"};
            default:
                return new String[]{"1.21.1", "1.21.11", "1.20.1", "26.2", "1.21.4"};
        }
    }

    /** Плитки версій: з модами перша найпопулярніша, далі найновіша і решта; у ванілі перша найновіша. {@code all}: від новішої. */
    static List<String> shown(String loader, List<String> all) {
        List<String> out = new ArrayList<String>();
        for (String v : popular(loader)) if (all.contains(v)) out.add(v);
        if (!all.isEmpty()) {
            String newest = all.get(0);
            out.remove(newest);
            out.add(out.isEmpty() || VANILLA.equals(loader) ? 0 : 1, newest);
        }
        return out.size() > TILES ? new ArrayList<String>(out.subList(0, TILES)) : out;
    }

    /** Підпис плитки версії. */
    static String note(String loader, String v, List<String> all) {
        if (v.equals(all.get(0))) return "wizard.version.newest";
        if (VANILLA.equals(loader)) return "wizard.version.popular";
        if (v.equals(popular(loader)[0])) return "wizard.version.best";
        return v.equals("1.12.2") ? "wizard.version.classic" : "wizard.version.many";
    }

    /** Крок 2: версія гри. */
    private void versions(JPanel p, JButton next) {
        final List<String> all = GameMigrate.versions(launcher, loader), few = shown(loader, all);
        if (game == null || !all.contains(game)) game = few.isEmpty() ? null : few.get(0);
        top(p, FunIcon.Kind.GRASS, 1, tr("wizard.version.title"), tr(vanilla() ? "wizard.version.subVanilla" : "wizard.version.sub"));
        final List<KidUi.Tile> tiles = new ArrayList<KidUi.Tile>();
        for (String v : few) {
            String note = note(loader, v, all);
            tiles.add(new KidUi.Tile(FunIcon.label(note.endsWith("newest") ? FunIcon.Kind.ROCKET : note.endsWith("best") ? FunIcon.Kind.STAR
                    : FunIcon.Kind.PICKAXE, 40), v, tr(note), TILE_W));
        }
        KidUi.Tile.radio(tiles, few.indexOf(game));
        final JComboBox<String> box = new JComboBox<String>(all.toArray(new String[0]));
        box.setMaximumRowCount(14);
        box.setSelectedItem(game);
        for (int i = 0; i < tiles.size(); i++) {
            final int at = i;
            tiles.get(i).onChange(() -> {
                if (tiles.get(at).isSelected()) box.setSelectedItem(few.get(at));
            });
        }
        box.addActionListener(e -> {
            game = (String) box.getSelectedItem();
            for (int i = 0; i < tiles.size(); i++) tiles.get(i).setSelected(few.get(i).equals(game));
        });
        JPanel body = new JPanel(Mig.of("insets 0, wrap 1, gap 0 12, fill", "[grow,fill]", "[grow,fill][]"));
        body.setOpaque(false);
        body.add(grid(tiles));
        JPanel row = new JPanel(Mig.of("insets 0, gap 10", "[][grow,fill]", "[32!]"));
        row.setOpaque(false);
        row.add(new JLabel(tr("wizard.version.all")));
        row.add(box, "wmin 0, h 32!");
        body.add(row);
        p.add(body, "gaptop 2, growy, pushy");
        next.setText(tr("wizard.next"));
        next.setEnabled(game != null);
        next.addActionListener(e -> step(vanilla() ? 3 : 2));
    }

    /** Крок 3: набори модів. Чого під цю версію немає, того не обрати. */
    private void mods(JPanel p, JButton next) {
        top(p, FunIcon.Kind.PARTY, 2, tr("wizard.mods.title"), tr("wizard.mods.sub", kind()));
        final Map<String, KidUi.Tile> tiles = NewBuildQuiz.tiles(sets);
        Instance base = GameMigrate.baseOf(launcher, loader, game);
        for (final Map.Entry<String, KidUi.Tile> e : tiles.entrySet()) {
            final String id = e.getKey();
            final KidUi.Tile t = e.getValue();
            t.setStatus(null, false);
            t.onChange(() -> {
                if (t.isSelected()) sets.add(id);
                else sets.remove(id);
            });
            if (base != null && !FPS.equals(id) && !FRIEND.equals(id)) check(base, id, t);
        }
        p.add(grid(tiles.values()), "gaptop 2, growy, pushy");
        p.add(KidUi.tipRow(FunIcon.Kind.PICKAXE, tr("wizard.mods.more")));
        next.setText(tr("wizard.next"));
        next.addActionListener(e -> step(3));
    }

    private void check(final Instance base, final String id, final KidUi.Tile t) {
        final java.util.concurrent.Future<ModSets.Plan> f = ModSets.planAsync(base, id);
        new SwingWorker<ModSets.Plan, Void>() {
            @Override
            protected ModSets.Plan doInBackground() throws Exception {
                return f.get();
            }

            @Override
            protected void done() {
                try {
                    ModSets.Plan plan = get();
                    if (plan.offline || plan.pack != null || plan.count(ModSets.State.NONE) < plan.groups.size()) return;
                } catch (Exception e) {
                    return; // не перевірилось: спробує встановлення
                }
                t.setSelected(false);
                t.setEnabled(false);
                t.setStatus(tr("wizard.mods.none"), false);
            }
        }.execute();
    }

    /** Крок 4: назва і що вийде. */
    private void last(JPanel p, JButton next) {
        top(p, FunIcon.Kind.PENCIL, 3, tr("wizard.name.title"), tr("wizard.name.sub"));
        name = new JTextField(named != null ? named : freeTitle());
        name.setFont(name.getFont().deriveFont(15f));
        name.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            private void put() {
                named = name.getText();
            }

            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                put();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                put();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                put();
            }
        });
        JPanel card = LookUi.card("insets 14 16 14 16, gap 14 2, fillx", "[][grow,fill]", "[]0[]");
        card.add(new JLabel(SwingHelper.createIcon(Launcher.class, "icon_" + loader + ".png", 48, 48)), "spany 2, aligny top");
        card.add(LookUi.title(kind(), 16f), "wrap");
        List<String> with = new ArrayList<String>();
        for (String id : sets) with.add(NewBuildQuiz.titleOf(id));
        card.add(KidUi.text(vanilla() ? tr("wizard.name.vanilla") : with.isEmpty() ? tr("wizard.name.plain") : tr("wizard.name.with", String.join(", ", with)),
                13.5f, true), "w " + (KidUi.W - 110) + "!, wmin 0");
        JPanel body = new JPanel(Mig.of("insets 0, wrap 1, gap 0 14, fillx", "[grow,fill]", ""));
        body.setOpaque(false);
        body.add(name, "h 38!");
        body.add(card);
        body.add(KidUi.tipRow(FunIcon.Kind.BOX, tr("wizard.name.later")));
        p.add(body, "gaptop 6");
        KidUi.iconButton(next, FunIcon.Kind.ROCKET).setText(tr("wizard.create"));
        next.addActionListener(e -> {
            String t = InstanceCopies.cleanTitle(name.getText());
            DiskPick.answered(d, launcher);
            created = true;
            d.dispose();
            create(owner, launcher, loader, game, vanilla() ? new LinkedHashSet<String>() : new LinkedHashSet<String>(sets), t != null ? t : freeTitle());
        });
    }

    /** «Моя збірка», а якщо така вже є, «Моя збірка 2». */
    private String freeTitle() {
        return freeTitle(launcher, tr("wizard.name.default"));
    }

    static String freeTitle(Launcher launcher, String base) {
        Set<String> busy = new LinkedHashSet<String>();
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) if (i.getTitle() != null) busy.add(i.getTitle());
        }
        String t = base;
        for (int n = 2; busy.contains(t); n++) t = base + " " + n;
        return t;
    }

    // ------------------------------------------------------------------ створення

    static void create(final Window owner, final Launcher launcher, final String loader, final String game, final Set<String> sets, final String title) {
        if (GameMigrate.baseOf(launcher, loader, game) == null) { // список збірок міг перечитатись, доки вікно було відкрите
            SwingHelper.showErrorDialog(owner, tr("wizard.failed"), tr("errorTitle"));
            return;
        }
        log.info("Build wizard: " + kindOf(loader, game) + ", sets " + sets);
        final InstanceCopies.Copier copier = PackCatalog.copier(launcher, new String[]{loader, game}, title);
        final ListenableFuture<String> task = launcher.getExecutor().submit(copier);
        ObservableFuture<String> future = new ObservableFuture<String>(task, copier);
        ProgressDialog.showProgress(owner, future, tr("wizard.window"), tr("manage.copy.preparing"));
        SwingHelper.addErrorDialogCallback(owner, future);
        future.addListener(() -> {
            final String made;
            try {
                made = task.get();
            } catch (Exception e) {
                log.log(Level.INFO, "Build wizard: not created", e);
                return; // помилку показав addErrorDialogCallback
            }
            final NewBuildQuiz.Chosen c = new NewBuildQuiz.Chosen(sets);
            c.wizard = true;
            c.mods = !VANILLA.equals(loader);
            NewBuildQuiz.decided(made, c); // вікно встановлення питати вже не буде
            UiHooks.installNew.accept(made, () -> next(launcher, made, c.next, null));
        }, SwingExecutor.INSTANCE);
    }

    /** Що гравець обрав на останній сторінці. Список збірок щойно перечитано, тож збірка береться з нього за назвою теки. */
    static void next(Launcher launcher, String name, String what, Instance known) {
        if (what == null) return;
        SwingUtilities.invokeLater(() -> {
            Instance made = known; // список саме перечитується: та, яку щойно встановлено
            synchronized (launcher.getInstances()) {
                for (Instance i : launcher.getInstances().getInstances()) if (name.equals(i.getName())) made = i;
            }
            if (made == null) return;
            if (NewBuildQuiz.PLAY.equals(what)) {
                if (UiHooks.launchInstance != null) UiHooks.launchInstance.accept(made);
            } else if (UiHooks.findMods != null) UiHooks.findMods.run(CommunityDock.mainWindow(), made);
        });
    }
}
