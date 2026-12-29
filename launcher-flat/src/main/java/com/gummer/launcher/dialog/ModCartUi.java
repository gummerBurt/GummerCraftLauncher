/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.crash.DiskCheck;
import com.gummer.launcher.curseforge.CurseBrowse;
import com.gummer.launcher.look.Loading;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.SizedDialog;
import com.gummer.launcher.look.StableScroll;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.ModCart;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.swing.Mig;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 25.12.2026 (ідея №42): «Обрані моди» ({@link ModCart}): плюсик у рядку пошуку, смуга внизу з їх числом і вікно зі
 * списком перед завантаженням. Одне на «Додати +» і на пошук у вікні збірки.
 */
final class ModCartUi {
    private static final Logger log = Logger.getLogger(ModCartUi.class.getName());

    private ModCartUi() {
    }

    /** Кнопка рядка: плюс, а в обраного галочка. Стан бере зі списку під час малювання. */
    static final class Plus extends JButton {
        private final ModCart cart;
        private final ModrinthBrowse.Hit hit;

        Plus(ModCart cart, ModrinthBrowse.Hit hit) {
            this.cart = cart;
            this.hit = hit;
            CommunityDock.flatten(this);
            setBorder(BorderFactory.createEmptyBorder());
            setToolTipText(tr("cart.plus.tip"));
            getAccessibleContext().setAccessibleName(tr("cart.plus.tip"));
            addActionListener(e -> {
                cart.toggle(hit);
                if (cart.has(hit)) warm(hit);
            });
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(30, 30);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            boolean on = cart.has(hit), over = getModel().isRollover() || isFocusOwner();
            int s = Math.min(getWidth(), getHeight()), x = (getWidth() - s) / 2, y = (getHeight() - s) / 2, arc = Math.min(s, p.buttonArc + 4);
            g.setColor(on ? over ? p.accentHover : p.accent : over ? p.surface3 : p.surface2);
            g.fillRoundRect(x, y, s, s, arc, arc);
            g.setColor(on ? Color.WHITE : over ? p.text : p.text2);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int cx = x + s / 2, cy = y + s / 2;
            if (on) {
                g.drawPolyline(new int[]{cx - 5, cx - 1, cx + 6}, new int[]{cy, cy + 4, cy - 4}, 3);
            } else {
                g.drawLine(cx - 5, cy, cx + 5, cy);
                g.drawLine(cx, cy - 5, cx, cy + 5);
            }
            g.dispose();
        }
    }

    /** Версії обраного мода наперед: вікно зі списком відкриється вже з ними. */
    private static void warm(ModrinthBrowse.Hit h) {
        if (CurseBrowse.isCurseId(h.id)) return; // CurseForge іде через наш проксі: лише коли справді потрібно
        ModrinthBrowse.POOL.submit(() -> {
            try {
                ModrinthBrowse.modVersions(h.id);
            } catch (Exception e) {
                log.log(Level.FINE, "Versions not warmed: " + h.slug, e);
            }
        });
    }

    /** Смуга «Обрано модів: N» під списком; порожній список: смуги немає. */
    static final class Bar extends JPanel {
        private final ModCart cart;
        private final JLabel count = LookUi.title("", 13.5f), names = new JLabel();
        private final Runnable sync = this::sync;

        Bar(ModCart cart, Runnable open) {
            super(Mig.of("insets 10 14 10 12, gap 10, fillx, hidemode 3", "[][0:0:,grow,fill][][]", "[34!]"));
            this.cart = cart;
            setOpaque(false);
            names.setForeground(LookTheme.palette().text3);
            JButton clear = LookUi.secondary(new JButton(tr("cart.clear")));
            clear.addActionListener(e -> cart.clear());
            JButton go = LookUi.primary(new JButton(tr("cart.open")));
            go.putClientProperty("FlatLaf.styleClass", null);
            go.addActionListener(e -> open.run());
            add(count);
            add(names, "wmin 0");
            add(clear, "h 32!");
            add(go, "h 32!");
            cart.listen(sync);
            sync();
        }

        private void sync() {
            List<String> l = new ArrayList<String>();
            for (ModrinthBrowse.Hit h : cart.items()) l.add(LookUi.plainText(h.title));
            count.setText(tr("cart.count", l.size()));
            names.setText(String.join(", ", l));
            names.setToolTipText(l.isEmpty() ? null : names.getText());
            if (isVisible() == l.isEmpty()) setVisible(!l.isEmpty());
            revalidate();
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            LookTheme.Palette p = LookTheme.palette();
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(p.glass() ? new Color(255, 255, 255, 20) : p.surface2);
            g.fillRoundRect(0, 6, getWidth(), getHeight() - 6, p.radius * 2, p.radius * 2);
            g.dispose();
        }

        @Override
        public Insets getInsets() {
            return new Insets(6, 0, 0, 0);
        }
    }

    /** Збірка, у яку можна встановити моди. */
    static final class Target {
        final Instance instance;
        final String game;
        final String[] loaders;
        int fits;

        Target(Instance instance) {
            this.instance = instance;
            this.game = ModrinthBrowse.gameVersionOf(instance);
            this.loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        }

        boolean ok() {
            return game != null && loaders != null && loaders.length > 0;
        }

        String where() {
            return ModrinthPage.loaderTitle(loaders[0]) + " " + game;
        }
    }

    private static final String PREF_TARGET = "cart.target";

    /**
     * Вікно «Обрані моди»: що саме завантажиться, у яку збірку, з якими залежностями.
     */
    static final class Window extends SizedDialog {
        private final Launcher launcher;
        private final ModCart cart;
        private final List<Target> targets;
        private final Consumer<ModCart.Installer> done;
        private final JPanel rows = new JPanel(Mig.of("insets 0 0 0 4, wrap 1, gap 0 6, fillx", "[grow,fill]", ""));
        private final Loading.Dots total = new Loading.Dots();
        private final JButton go = LookUi.primary(new JButton(tr("cart.install")));
        private final JComboBox<String> box = new JComboBox<String>();
        private Target target;
        private List<ModCart.Row> plan;
        private int generation;
        private boolean filling;

        /**
         * @param targets одна збірка (вікно збірки) або всі, куди можна встановити
         * @param done    після встановлення, у потоці інтерфейсу
         */
        Window(java.awt.Window owner, Launcher launcher, ModCart cart, List<Target> targets, Consumer<ModCart.Installer> done) {
            super(owner, tr("cart.title"), ModalityType.APPLICATION_MODAL);
            this.launcher = launcher;
            this.cart = cart;
            this.targets = targets;
            this.done = done;
            setDefaultCloseOperation(DISPOSE_ON_CLOSE);
            JPanel p = new JPanel(Mig.of("insets 18 20 16 20, wrap 1, fill", "[0:0:,grow,fill]", "[][grow,fill][]"));
            if (targets.size() == 1) {
                target = targets.get(0);
                p.add(LookUi.body(tr("cart.into", target.instance.getTitle(), target.where()), false), "gapbottom 8");
            } else {
                JPanel into = new JPanel(Mig.of("insets 0, gap 10, fillx", "[][0:0:,grow,fill]", "[34!]"));
                into.setOpaque(false);
                into.add(new JLabel(tr("cart.choose")));
                into.add(box, "wmin 0");
                box.setMaximumRowCount(14);
                box.addActionListener(e -> {
                    if (filling || box.getSelectedIndex() < 0) return;
                    target = targets.get(box.getSelectedIndex());
                    LauncherPrefs.set(PREF_TARGET, target.instance.getName());
                    plan();
                });
                p.add(into, "gapbottom 8");
            }
            rows.setOpaque(false);
            JPanel top = new JPanel(new BorderLayout());
            top.setOpaque(false);
            top.add(rows, BorderLayout.NORTH);
            JScrollPane sp = StableScroll.install(new JScrollPane(top, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                    ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER));
            sp.setBorder(null);
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.getVerticalScrollBar().setUnitIncrement(18);
            p.add(sp, "h 120:360:, growy, pushy");
            JPanel foot = new JPanel(Mig.of("insets 0, gap 8, fillx", "[0:0:,grow,fill][][]", "[34!]"));
            foot.setOpaque(false);
            total.setForeground(LookTheme.palette().text2);
            foot.add(total, "wmin 0");
            JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
            cancel.addActionListener(e -> dispose());
            foot.add(cancel, "h 34!");
            go.putClientProperty("FlatLaf.styleClass", null);
            go.addActionListener(e -> install());
            foot.add(go, "h 34!");
            p.add(foot, "gaptop 12");
            setContentPane(p);
            getRootPane().setDefaultButton(go);
            LookUi.decorate(this, owner);
            pack();
            setSize(660, 560);
            setMinimumSize(new Dimension(480, 360));
            LookUi.intoWork(this);
            LookUi.center(this, owner);
            if (target != null) plan();
            else choose();
        }

        /** Скільки з обраних модів підходить кожній збірці; найкраща зверху, минулого разу обрана попереду рівних. */
        private void choose() {
            busy(tr("cart.checking"));
            final List<ModrinthBrowse.Hit> hits = cart.items();
            CommunityDock.background(() -> {
                List<CompletableFuture<List<ModrinthBrowse.PackVersion>>> all = new ArrayList<CompletableFuture<List<ModrinthBrowse.PackVersion>>>();
                for (final ModrinthBrowse.Hit h : hits) {
                    all.add(CompletableFuture.supplyAsync(() -> {
                        try {
                            return com.gummer.launcher.manage.ModSources.versions(launcher, ModrinthBrowse.Kind.MOD, h).get(1);
                        } catch (Exception e) {
                            log.log(Level.INFO, "Versions failed: " + h.slug, e);
                            return Collections.<ModrinthBrowse.PackVersion>emptyList();
                        }
                    }, ModrinthBrowse.POOL));
                }
                for (CompletableFuture<List<ModrinthBrowse.PackVersion>> f : all) {
                    List<ModrinthBrowse.PackVersion> vs = f.get();
                    for (Target t : targets) if (ModrinthBrowse.fits(vs, t.game, t.loaders)) t.fits++;
                }
                return null;
            }, x -> {
                final String last = LauncherPrefs.getString(PREF_TARGET, "");
                targets.sort((a, b) -> a.fits != b.fits ? Integer.compare(b.fits, a.fits)
                        : Boolean.compare(last.equals(b.instance.getName()), last.equals(a.instance.getName())));
                filling = true;
                for (Target t : targets) {
                    String title = LookUi.plainText(t.instance.getTitle());
                    box.addItem(title + (title.contains(t.game) ? "" : "  (" + t.where() + ")") + "  ·  " + tr("cart.fits", t.fits, hits.size()));
                }
                box.setSelectedIndex(0);
                filling = false;
                target = targets.get(0);
                plan();
            }, e -> log.log(Level.WARNING, "Cart targets failed", e));
        }

        private void busy(String text) {
            go.setEnabled(false);
            total.busy(text);
            if (rows.getComponentCount() == 0) Loading.fill(rows, Math.min(6, Math.max(1, cart.size())), 54, 36, "wmin 0");
        }

        private void plan() {
            final int gen = ++generation;
            final Target t = target;
            final List<ModrinthBrowse.Hit> hits = cart.items();
            plan = null;
            busy(tr("cart.checking"));
            CommunityDock.background(() -> ModCart.plan(launcher, hits, t.game, t.loaders, InstanceMods.modsDir(t.instance)), r -> {
                if (gen != generation) return;
                plan = r;
                show(r);
            }, e -> {
                if (gen != generation) return;
                log.log(Level.WARNING, "Cart plan failed", e);
                total.idle(tr("manage.browse.failed"));
            });
        }

        private void show(List<ModCart.Row> l) {
            rows.removeAll();
            int mods = 0, deps = 0;
            long bytes = 0;
            for (ModCart.Row r : l) {
                rows.add(new Line(r), "wmin 0");
                if (r.state != ModCart.State.OK) continue;
                if (r.chosen()) mods++;
                else deps++;
                bytes += r.version.size;
            }
            total.idle(mods == 0 ? tr("cart.nothing") : deps == 0 ? tr("cart.total", mods, DiskCheck.human(bytes))
                    : tr("cart.totalDeps", mods, deps, DiskCheck.human(bytes)));
            go.setEnabled(mods > 0);
            rows.revalidate();
            rows.repaint();
        }

        /** Один мод списку: іконка, назва, версія і розмір, а під ними чого варто знати. */
        private final class Line extends JPanel {
            Line(final ModCart.Row r) {
                super(Mig.of("insets 8 10 8 8, gap 12 2, fillx, hidemode 3", "[36!][0:0:,grow,fill][]", "[]"));
                setOpaque(false);
                LookTheme.Palette p = LookTheme.palette();
                final ModrinthPage.PackIcon icon = new ModrinthPage.PackIcon(ModrinthBrowse.cachedIcon(r.hit.iconUrl), r.hit.title);
                add(icon, "spany 3, aligny top, w 36!, h 36!");
                if (r.hit.iconUrl != null && ModrinthBrowse.cachedIcon(r.hit.iconUrl) == null) {
                    ModrinthBrowse.POOL.submit(() -> {
                        final Image i = ModrinthBrowse.icon(r.hit.iconUrl);
                        if (i != null) SwingUtilities.invokeLater(() -> icon.set(i));
                    });
                }
                JLabel name = LookUi.title(LookUi.plainText(r.hit.title), 13.5f);
                boolean off = r.state != ModCart.State.OK;
                if (off || !r.chosen()) name.setForeground(p.text2);
                add(name, "wmin 0");
                if (r.chosen()) {
                    JButton x = LookUi.secondary(new JButton(tr("cart.remove")));
                    x.addActionListener(e -> {
                        cart.remove(Collections.singleton(r.hit.id));
                        if (cart.size() == 0) dispose();
                        else plan();
                    });
                    add(x, "spany 3, aligny center, h 30!, wrap");
                } else {
                    add(new JLabel(), "spany 3, wrap");
                }
                String site = CurseBrowse.isCurseId(r.hit.id) ? "CurseForge" : "Modrinth";
                String meta = r.version == null ? site : LookUi.plainText(r.version.number)
                        + (r.version.size > 0 ? "  ·  " + DiskCheck.human(r.version.size) : "") + "  ·  " + site;
                add(small(meta, p.text3), "skip 1, wmin 0, wrap");
                String note = null;
                Color color = p.text3;
                if (r.state == ModCart.State.HERE) {
                    note = tr("cart.here");
                } else if (r.state == ModCart.State.NO_VERSION) {
                    note = tr("cart.noVersion", target.where());
                    color = p.danger;
                } else if (r.state == ModCart.State.FAILED) {
                    note = tr("cart.fail.net");
                    color = p.danger;
                } else if (!r.clashes.isEmpty()) {
                    note = tr("cart.clash", String.join(", ", r.clashes));
                    color = p.warn;
                }
                if (!r.chosen()) {
                    String by = tr("cart.neededBy", String.join(", ", r.neededBy));
                    note = note == null ? by : note + ". " + by;
                }
                if (note != null) {
                    JTextArea n = LookUi.body(note, true);
                    n.setForeground(color);
                    add(n, "skip 1, wmin 0");
                }
            }

            private JLabel small(String text, Color c) {
                JLabel l = new JLabel(text);
                l.setFont(l.getFont().deriveFont(12f));
                l.setForeground(c);
                l.setToolTipText(text);
                return l;
            }

            @Override
            protected void paintComponent(Graphics g0) {
                LookTheme.Palette p = LookTheme.palette();
                Graphics2D g = DockUi.smooth(g0);
                g.setColor(p.glass() ? new Color(255, 255, 255, 14) : p.surface2);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), p.radius * 2, p.radius * 2);
                g.dispose();
            }
        }

        private void install() {
            if (plan == null) return;
            final List<ModrinthBrowse.Hit> hits = new ArrayList<ModrinthBrowse.Hit>();
            List<String> here = new ArrayList<String>();
            for (ModCart.Row r : plan) {
                if (!r.chosen()) continue;
                if (r.state == ModCart.State.OK) hits.add(r.hit);
                else if (r.state == ModCart.State.HERE) here.add(r.hit.id);
            }
            if (hits.isEmpty() || Fetch.refuse(target.instance)) return;
            java.awt.Window owner = getOwner();
            dispose();
            cart.remove(here);
            final Target t = target;
            final ModCart.Installer work = new ModCart.Installer(launcher, hits, t.game, t.loaders, InstanceMods.modsDir(t.instance));
            ManageFollow.closeFor(t.instance);
            final Fetch.Mark mark = Fetch.mark();
            ObservableFuture<ModCart.Installer> future = Fetch.start(owner, launcher, tr("cart.queue", t.instance.getTitle(), hits.size()), t.instance, false,
                    work, work, tr("cart.title"), tr("cart.checking"));
            future.addListener(() -> Fetch.then(mark, () -> {
                cart.remove(new ArrayList<String>(work.done));
                for (int i = 0; i < work.done.size(); i++) com.gummer.launcher.stats.LaunchStats.added(launcher, "mod");
                done.accept(work);
                report(Fetch.alive(owner), work, t);
            }), com.skcraft.launcher.util.SwingExecutor.INSTANCE);
        }
    }

    /** Що вийшло: тост, а коли щось не встановилось чи не сходиться, вікно з переліком. */
    private static void report(java.awt.Window owner, ModCart.Installer work, Target t) {
        List<String> warn = new ArrayList<String>();
        for (Map.Entry<String, Exception> e : new ArrayList<Map.Entry<String, Exception>>(work.failed.entrySet())) {
            warn.add("«" + LookUi.plainText(e.getKey()) + "»: " + ModCart.reason(e.getValue(), t.where()));
        }
        if (!work.missing.isEmpty()) warn.add(tr("cart.missing", String.join("; ", work.missing)));
        if (!work.conflicts.isEmpty()) warn.add(tr("cart.conflicts", String.join("; ", work.conflicts)));
        String ok = tr("cart.done", t.instance.getTitle(), work.done.size(), Math.max(0, work.added.size() - work.done.size()));
        if (warn.isEmpty()) {
            if (work.done.isEmpty()) return; // скасовано до першого мода
            Frame f = frame(owner);
            if (f != null) com.gummer.launcher.look.Toast.show(f, com.gummer.launcher.popup.Notification.Type.SUCCESS, ok, null);
            return;
        }
        if (!work.done.isEmpty()) warn.add(0, ok);
        JPanel text = new JPanel(Mig.of("insets 0, wrap 1, gap 0 8, fillx", "[440!,fill]", ""));
        for (String s : warn) text.add(LookUi.body(s, false), "wmin 0");
        LookUi.freeze(text);
        JOptionPane.showMessageDialog(owner, text, tr("manage.browse.depsTitle"), JOptionPane.WARNING_MESSAGE);
    }

    private static Frame frame(java.awt.Window w) {
        while (w != null && !(w instanceof Frame)) w = w.getOwner();
        return (Frame) w;
    }
}
