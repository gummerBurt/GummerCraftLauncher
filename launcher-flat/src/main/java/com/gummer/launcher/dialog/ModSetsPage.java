/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.ModSets;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.swing.Mig;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 26.11.2026 (власник: «Набори модів» у «Керуванні збіркою», «робимо вже», ТЗ «Лаунчер - робоча/НАБОРИ-МОДІВ.md»):
 * підвкладка «Набори модів» розділу «Моди», між «Мої моди» і «Знайти моди». Набори: «Гра з другом» (помічник
 * {@link FriendPlayDialog}), «ФПС» (та сама картка, що в «Продуктивності»), «Зручність», «Мапа», «Шейдери»,
 * «Атмосфера і звук» ({@link ModSets}). Що є саме для цієї збірки, рахується у фоні при першому відкритті: кожна група
 * своєю галочкою, наявні аналоги позначено «уже є», чого немає під цю гру, сіре з поясненням.
 *
 * <p>28.11.2026 (власник: «вкладку "набори модів" теж переведи в такий стиль, щоб піздюк не мусів скролити і читати
 * сухий текст»): спершу сітка плиток (велика іконка, назва, один рядок і стан: «можна додати 3», «поставлено», «немає
 * для цієї гри»), усе видно без прокрутки. Клік по плитці відкриває сам набір з галочками і кнопкою «Назад»; «Гра з
 * другом» одразу відкриває помічника.</p>
 */
final class ModSetsPage extends JPanel {

    private static final Logger log = Logger.getLogger(ModSetsPage.class.getName());
    private static final String[] SETS = {ModSets.COMFORT, ModSets.MAP, ModSets.SHADERS, ModSets.AMBIENCE};
    private static final FunIcon.Kind[] ICONS = {FunIcon.Kind.WRENCH, FunIcon.Kind.MAP, FunIcon.Kind.SUN, FunIcon.Kind.MUSIC};
    private static final int TILE_W = 190;

    private final Window owner;
    private final Instance instance;
    private final LookTheme.Palette pal = LookTheme.palette();
    private final Runnable changed;
    private final List<SetCard> cards = new ArrayList<SetCard>();
    private final JPanel grid;
    private KidUi.Tile fpsTile;
    private boolean loaded;

    /**
     * @param friend  відкрити «Гру з другом», або null (немає для цієї збірки)
     * @param fps     картка «ФПС» з «Продуктивності» (новий екземпляр), або null
     * @param changed після встановлення чи прибирання: перечитати «Мої моди»
     */
    ModSetsPage(Window owner, Instance instance, Runnable friend, JComponent fps, Runnable changed) {
        super(new BorderLayout());
        setOpaque(false);
        this.owner = owner;
        this.instance = instance;
        this.changed = changed;
        grid = new JPanel(Mig.of("insets 4 0 0 0, wrap 1, gap 0 12, fillx", "[grow,fill]", ""));
        grid.setOpaque(false);
        JPanel head = new JPanel(Mig.of("insets 0, gap 14 2, fillx", "[][grow,fill]", "[]0[]"));
        head.setOpaque(false);
        head.add(FunIcon.label(FunIcon.Kind.BOX, 44), "spany 2, aligny top");
        head.add(LookUi.title(tr("sets.title"), 18f), "wrap");
        head.add(LookUi.body(tr("sets.kid.sub"), true), "wmin 0");
        grid.add(head, "wmin 0");

        JPanel tiles = new JPanel(Mig.of("insets 0, wrap 3, gap 10 10, fillx",
                "[grow,fill,sg t][grow,fill,sg t][grow,fill,sg t]", "[fill]"));
        tiles.setOpaque(false);
        if (friend != null) {
            KidUi.Tile t = new KidUi.Tile(FunIcon.Kind.FRIENDS, tr("friend.title"), tr("sets.kid.friend"), TILE_W).onClick(friend);
            tiles.add(t, "wmin 0");
            friendTile = t;
        }
        if (fps != null) {
            fpsTile = new KidUi.Tile(FunIcon.Kind.ROCKET, tr("sets.kid.fps.title"), tr("sets.kid.fps"), TILE_W)
                    .onClick(() -> open(null, null, null, fps));
            tiles.add(fpsTile, "wmin 0");
        }
        for (int i = 0; i < SETS.length; i++) {
            final SetCard c = new SetCard(SETS[i]);
            cards.add(c);
            final FunIcon.Kind icon = ICONS[i];
            c.tile = new KidUi.Tile(icon, tr("sets." + SETS[i] + ".title"), tr("sets.kid." + SETS[i]), TILE_W)
                    .onClick(() -> open(icon, tr("sets." + c.id + ".title"), tr("sets." + c.id + ".text"), c));
            tiles.add(c.tile, "wmin 0");
        }
        // 28.11.2026 (власник: «зелений текст показується поступово, з великим кд»): плани всіх наборів рахуються
        // одразу з відкриттям вікна (паралельно, знайдене пам'ятається на диску), а готові показуються без «Перевіряю...»
        ModSets.prefetch(instance);
        // з кешем на диску план це десятки мілісекунд: трохи почекати, щоб плитки відкрились уже з написами, а не
        // з «Перевіряю...». 29.12.2026: не довше за 60 мс на всі разом (було 400): без мережі чи на повільній клік по збірці
        // тримав увесь лаунчер
        long until = System.currentTimeMillis() + 60;
        for (SetCard c : cards) c.showIfReady(until);
        grid.add(tiles, "wmin 0");
        if (friend != null) {
            // 26.11.2026 (власник: «кнопку "видалити моди мультиплеєра", котра видалятиме моди для ігор з другом. Про всяк»)
            JButton rm = LookUi.secondary(new JButton(tr("sets.friend.remove")));
            rm.setFocusable(false);
            rm.setToolTipText(tr("sets.friend.removeTip"));
            rm.addActionListener(e -> removeFriendMods());
            JPanel row = new JPanel(Mig.of("insets 0, gap 8", "[]push", "[30!]"));
            row.setOpaque(false);
            row.add(rm, "h 30!");
            grid.add(row, "wmin 0");
        }
        add(grid, BorderLayout.CENTER);
        fpsStatus();
        // стан «Гри з другом» з фонової перевірки, яку вже тримає список збірок (значок), без очікування
        if (friendTile != null && com.gummer.launcher.manage.FriendReady.of(instance)) friendTile.setStatus(tr("sets.kid.friendReady"), true);
    }

    private KidUi.Tile friendTile;

    /** Відкрити набір (замість сітки): «Назад», заголовок з іконкою (якщо є) і вміст. */
    private void open(FunIcon.Kind icon, String title, String text, JComponent body) {
        JPanel p = new JPanel(Mig.of("insets 4 0 0 0, wrap 1, gap 0 12, fillx", "[grow,fill]", ""));
        p.setOpaque(false);
        JButton back = KidUi.iconButton(LookUi.secondary(new JButton(tr("sets.kid.back"))), FunIcon.Kind.BACK);
        back.setFocusable(false);
        back.addActionListener(e -> {
            fpsStatus();
            swap(grid);
        });
        p.add(back, "h 32!, growx 0");
        if (icon != null) {
            JPanel head = new JPanel(Mig.of("insets 0, gap 14 2, fillx", "[][grow,fill]", "[]0[]"));
            head.setOpaque(false);
            head.add(FunIcon.label(icon, 44), "spany 2, aligny top");
            head.add(LookUi.title(title, 18f), "wrap");
            head.add(LookUi.body(text, true), "wmin 0");
            p.add(head, "wmin 0");
        }
        if (body instanceof SetCard) ((SetCard) body).fill();
        p.add(body, "wmin 0");
        swap(p);
    }

    private void swap(JComponent c) {
        removeAll();
        add(c, BorderLayout.CENTER);
        revalidate();
        repaint();
        // сторінка в прокрутці вікна: на початок, інакше після довгого набору сітка відкривалась би з середини
        JViewport vp = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
        if (vp != null) vp.setViewPosition(new Point(0, 0));
    }

    /** Стан плитки ФПС: моди для ФПС уже поставлено чи ні. */
    private void fpsStatus() {
        if (fpsTile == null) return;
        boolean has = !com.gummer.launcher.manage.FpsPresets.addedMods(instance).isEmpty();
        fpsTile.setStatus(has ? tr("sets.kid.installed") : null, true);
    }

    /** Перше відкриття вкладки: порахувати, що є для збірки (кожен набір окремо, у фоні). */
    void loadIfNeeded() {
        if (loaded) return;
        loaded = true;
        for (SetCard c : cards) c.load();
        if (friendTile != null) {
            new SwingWorker<Boolean, Void>() {
                @Override
                protected Boolean doInBackground() {
                    return com.gummer.launcher.manage.FriendPlay.hasFriendMod(instance);
                }

                @Override
                protected void done() {
                    try {
                        friendTile.setStatus(get() ? tr("sets.kid.friendReady") : null, true);
                    } catch (Exception ignored) {
                        // без стану
                    }
                }
            }.execute();
        }
    }

    /** «Видалити моди мультиплеєра»: знайти моди гри з другом, показати їх і видалити після «так». */
    private void removeFriendMods() {
        new SwingWorker<List<com.gummer.launcher.manage.InstanceMods.Mod>, Void>() {
            @Override
            protected List<com.gummer.launcher.manage.InstanceMods.Mod> doInBackground() {
                return com.gummer.launcher.manage.FriendPlay.friendMods(instance);
            }

            @Override
            protected void done() {
                List<com.gummer.launcher.manage.InstanceMods.Mod> mods;
                try {
                    mods = get();
                } catch (Exception ex) {
                    SwingHelper.showErrorDialog(owner, tr("fps.failed", String.valueOf(ex.getMessage())), tr("friend.title"));
                    return;
                }
                if (mods.isEmpty()) {
                    // 27.12.2026: збірку налаштовано без мода: прибрати саме налаштування
                    boolean own = com.gummer.launcher.lan.FriendNet.unmark(instance);
                    if (own) com.gummer.launcher.manage.FriendReady.recheck(instance);
                    if (own && friendTile != null) friendTile.setStatus(null, true);
                    SwingHelper.showMessageDialog(owner, tr(own ? "sets.friend.ownRemoved" : "sets.friend.removeNone"), tr("friend.title"), null, JOptionPane.INFORMATION_MESSAGE);
                    return;
                }
                List<String> names = new ArrayList<String>();
                for (com.gummer.launcher.manage.InstanceMods.Mod m : mods) names.add(m.file.getName());
                if (!SwingHelper.confirmDialog(owner, tr("sets.friend.removeConfirm", String.join("\n", names)), tr("friend.title"))) return;
                int n = com.gummer.launcher.manage.FriendPlay.removeFriendMods(instance, mods);
                SwingHelper.showMessageDialog(owner, tr("fps.removed", n), tr("friend.title"), null, JOptionPane.INFORMATION_MESSAGE);
                if (changed != null) changed.run();
            }
        }.execute();
    }

    private static JPanel card() {
        return LookUi.card("insets 16 18 16 18, wrap 1, gap 0 4, fillx", "[grow,fill]", "");
    }

    private JCheckBox check(String text, boolean selected) {
        JCheckBox b = new JCheckBox(text, selected);
        b.setOpaque(false);
        b.setForeground(pal.text);
        b.setFocusPainted(false);
        b.putClientProperty("FlatLaf.style", "icon.borderWidth: 1; icon.borderColor: " + LookUi.hex(pal.text3)
                + "; icon.background: " + LookUi.hex(pal.surface2)
                + "; icon.selectedBorderColor: " + LookUi.hex(pal.accent)
                + "; icon.selectedBackground: " + LookUi.hex(pal.accent)
                + "; icon.checkmarkColor: #FFFFFF"
                + "; icon.disabledBorderColor: " + LookUi.hex(pal.line)
                + "; icon.disabledBackground: " + LookUi.hex(pal.surface)
                + "; disabledText: " + LookUi.hex(pal.text3));
        return b;
    }

    /** 28.11.2026: рядок групи: назва жирним, моди сірим (раніше «Назва: моди» одним кольором). */
    private String rowText(String name, String what) {
        return "<html><b>" + esc(name) + "</b>&nbsp;&nbsp;<span style='color:" + LookUi.hex(pal.text3) + "'>" + esc(what) + "</span></html>";
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String loaderTitle(String[] loaders) {
        if (loaders == null || loaders.length == 0) return "?";
        String l = loaders[0];
        return l.equals("neoforge") ? "NeoForge" : Character.toUpperCase(l.charAt(0)) + l.substring(1);
    }

    /** Картка одного набору. */
    private final class SetCard extends JPanel {
        final String id;
        final JTextArea status;
        final JPanel rows = new JPanel(Mig.of("insets 0, wrap 1, gap 0 2, fillx", "[grow,fill]", ""));
        final JButton install = com.gummer.launcher.look.Loading.autoDots(LookUi.primary(new JButton(tr("sets.install")))); // 14.12.2026
        final JButton remove = LookUi.secondary(new JButton(tr("sets.remove")));
        final Map<String, JCheckBox> boxes = new LinkedHashMap<String, JCheckBox>();
        JCheckBox packBox;
        ModSets.Plan plan;
        KidUi.Tile tile;

        SetCard(String id) {
            super(new BorderLayout());
            this.id = id;
            setOpaque(false);
            JPanel c = card();
            add(c, BorderLayout.CENTER);
            rows.setOpaque(false);
            c.add(rows, "wmin 0");
            status = LookUi.body(tr("sets.checking"), true);
            status.setFont(status.getFont().deriveFont(12f));
            // 09.12.2026: смужка завантаження, поки набір перевіряється
            c.add(com.gummer.launcher.look.Loading.stripWhile(status, tr("sets.checking")), "h 6!, gaptop 4, hidemode 3");
            c.add(status, "wmin 0, gaptop 2, hidemode 3");
            JPanel actions = new JPanel(Mig.of("insets 0, gap 8, hidemode 3", "[][]push", "[32!]"));
            actions.setOpaque(false);
            install.setEnabled(false);
            install.setFocusable(false);
            remove.setFocusable(false);
            actions.add(install, "h 32!");
            actions.add(remove, "h 32!");
            c.add(actions, "gaptop 8, wmin 0");
            remove.setVisible(!ModSets.added(instance, id).isEmpty());
            install.addActionListener(e -> install());
            remove.addActionListener(e -> remove());
        }

        /** План уже пораховано (наперед чи раніше): показати одразу; інакше «Перевіряю...» до {@link #load}. */
        void showIfReady(long until) {
            java.util.concurrent.Future<ModSets.Plan> f = ModSets.planAsync(instance, id);
            try {
                long wait = until - System.currentTimeMillis();
                ModSets.Plan p = wait > 0 ? f.get(wait, java.util.concurrent.TimeUnit.MILLISECONDS) : f.isDone() ? f.get() : null;
                if (p != null) {
                    show(p);
                    return;
                }
            } catch (Exception ignored) {
                // не встигло чи збій: покаже load
            }
            tile.setStatus(tr("sets.kid.checking"), false);
        }

        void load() {
            final java.util.concurrent.Future<ModSets.Plan> f = ModSets.planAsync(instance, id);
            if (f.isDone() && plan != null) {
                try {
                    ModSets.Plan p = f.get();
                    if (p != plan) show(p);
                    return;
                } catch (Exception ignored) {
                    // далі як завжди
                }
            }
            new SwingWorker<ModSets.Plan, Void>() {
                @Override
                protected ModSets.Plan doInBackground() throws Exception {
                    return f.get();
                }

                @Override
                protected void done() {
                    try {
                        show(get());
                    } catch (Exception ex) {
                        log.log(Level.WARNING, "Mod set plan failed: " + id, ex);
                        status.setText(tr("sets.failed"));
                        tile.setStatus(tr("sets.kid.failed"), false);
                    }
                }
            }.execute();
        }

        void show(ModSets.Plan p) {
            plan = p;
            filled = false;
            boolean added = !ModSets.added(instance, id).isEmpty();
            remove.setVisible(added);
            // стан на плитці сітки
            int can = p.count(ModSets.State.READY) + (ModSets.SHADERS.equals(id) && p.pack != null ? 1 : 0);
            if (added && can == 0) tile.setStatus(tr("sets.kid.installed"), true);
            else if (can > 0) tile.setStatus(tr("sets.kid.can", can), true);
            else if (p.count(ModSets.State.NONE) == p.groups.size()) tile.setStatus(tr("sets.kid.none"), false);
            else tile.setStatus(tr("sets.kid.allHave"), false);
            if (getParent() != null) fill();
        }

        /** Рядки набору вже відповідають {@link #plan}. */
        private boolean filled;

        /**
         * 23.12.2026: рядки набору (прапорці з HTML) будуються, коли його відкривають. Раніше всі набори одразу, хоч видно
         * лише плитки: третина затримки кожного відкриття розділу «Моди».
         */
        void fill() {
            final ModSets.Plan p = plan;
            if (p == null || filled) return;
            filled = true;
            rows.removeAll();
            boxes.clear();
            String game = ModrinthBrowse.gameVersionOf(instance);
            String loader = loaderTitle(ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance));
            for (ModSets.Group g : p.groups) {
                String name = tr("sets." + id + "." + g.id);
                JCheckBox b;
                if (g.state == ModSets.State.READY) {
                    b = check(rowText(name, g.titles()), true);
                    boxes.put(g.id, b);
                } else if (g.state == ModSets.State.HAVE) {
                    b = check(rowText(name, tr("sets.have", g.titles())), true);
                    b.setEnabled(false);
                } else {
                    b = check(rowText(name, tr("sets.none", loader, game != null ? game : "?")), false);
                    b.setEnabled(false);
                }
                b.addActionListener(e -> updateInstall());
                rows.add(b, "wmin 0");
            }
            if (ModSets.SHADERS.equals(id)) {
                if (p.pack != null) {
                    String preset = tr("fps.preset." + p.preset.name().toLowerCase(java.util.Locale.ROOT));
                    packBox = check(tr("sets.shaders.pack", p.pack.title() + (p.pack.curse ? " (CurseForge)" : ""), preset), true);
                    packBox.addActionListener(e -> updateInstall());
                    rows.add(packBox, "wmin 0");
                } else {
                    packBox = null;
                }
            }
            String note = null;
            if (p.count(ModSets.State.READY) == 0 && (packBox == null)) {
                note = p.count(ModSets.State.NONE) == p.groups.size()
                        ? (ModSets.SHADERS.equals(id) ? shaderNone(loader, game) : tr("sets.allNone", loader, game != null ? game : "?"))
                        : tr("sets.allHave");
            } else if (ModSets.SHADERS.equals(id) && p.optifine) {
                note = tr("sets.shaders.optifine");
            }
            status.setText(note == null ? "" : note);
            status.setVisible(note != null);
            updateInstall();
            revalidate();
            repaint();
        }

        void updateInstall() {
            boolean any = packBox != null && packBox.isSelected();
            for (JCheckBox b : boxes.values()) any |= b.isSelected();
            install.setEnabled(plan != null && any);
        }

        void install() {
            final Set<String> groups = new LinkedHashSet<String>();
            List<String> what = new ArrayList<String>();
            for (Map.Entry<String, JCheckBox> e : boxes.entrySet()) {
                if (!e.getValue().isSelected()) continue;
                groups.add(e.getKey());
                what.add(plan.group(e.getKey()).titles());
            }
            final boolean pack = packBox != null && packBox.isSelected();
            if (pack) what.add(plan.pack.title());
            if (!SwingHelper.confirmDialog(owner, tr("sets.confirm", tr("sets." + id + ".title"), String.join(", ", what)), tr("sets.title"))) return;
            install.setEnabled(false);
            install.setText(tr("crash.action.working"));
            final ModSets.Plan p = plan;
            new SwingWorker<ModSets.Result, String>() {
                @Override
                protected ModSets.Result doInBackground() throws Exception {
                    return ModSets.install(instance, p, groups, pack, this::publish);
                }

                @Override
                protected void process(List<String> chunks) {
                    install.setText(tr("fps.installing", chunks.get(chunks.size() - 1)));
                }

                @Override
                protected void done() {
                    install.setText(tr("sets.install"));
                    ModSets.Result r;
                    try {
                        r = get();
                    } catch (Exception ex) {
                        Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                        log.log(Level.WARNING, "Mod set install failed: " + id, t);
                        SwingHelper.showErrorDialog(owner, tr("fps.failed", String.valueOf(t.getMessage())), tr("sets.title"));
                        updateInstall();
                        return;
                    }
                    String msg = r.installed.isEmpty() ? tr("fps.addedNone") : tr("fps.added", r.shown());
                    if (r.pack != null) msg += "\n\n" + tr("sets.shaders.packOn", r.pack);
                    if (!r.skipped.isEmpty()) msg += "\n\n" + tr("fps.skipped") + "\n" + String.join("\n", r.skipped);
                    SwingHelper.showMessageDialog(owner, msg, tr("sets." + id + ".title"), null, JOptionPane.INFORMATION_MESSAGE);
                    if (changed != null) changed.run();
                    status.setText(tr("sets.checking"));
                    status.setVisible(true);
                    load();
                }
            }.execute();
        }

        void remove() {
            List<String> files = ModSets.added(instance, id);
            if (!SwingHelper.confirmDialog(owner, tr("sets.removeConfirm", String.join(", ", files)), tr("sets." + id + ".title"))) return;
            try {
                int n = ModSets.remove(instance, id);
                SwingHelper.showMessageDialog(owner, tr("fps.removed", n), tr("sets." + id + ".title"), null, JOptionPane.INFORMATION_MESSAGE);
                if (changed != null) changed.run();
                status.setText(tr("sets.checking"));
                status.setVisible(true);
                load();
            } catch (java.io.IOException ex) {
                SwingHelper.showErrorDialog(owner, tr("fps.failed", String.valueOf(ex.getMessage())), tr("sets.title"));
            }
        }
    }

    /** Чому шейдерів немає під цю збірку, і що можна зробити. */
    static String shaderNone(String loader, String game) {
        return tr("shaders.helper.none", loader, game != null ? game : "?");
    }
}
