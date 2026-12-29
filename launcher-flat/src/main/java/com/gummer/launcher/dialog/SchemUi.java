/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.FriendPlay;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.schem.Schem;
import com.gummer.launcher.schem.SchemFiles;
import com.gummer.launcher.schem.SchemInstall;
import com.gummer.launcher.swing.NativeFileDialog;
import com.gummer.launcher.ui.UiHooks;
import com.gummer.launcher.util.RunningGame;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.InstanceTableModel;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPOutputStream;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер: «Хочу додати в спільноту схематики ... щоб це було зручно»): вибір схематики для публікації зі знайдених
 * у збірках і «Додати в збірку» зі сторінки публікації.
 */
final class SchemUi {

    private SchemUi() {
    }

    /** «15 × 8 × 12 • Блоків: 640 • 1.21.1». */
    static String facts(int w, int h, int l, int blocks, String mc) {
        StringBuilder b = new StringBuilder();
        if (w > 0) b.append(tr("community.schem.size", w, h, l));
        if (blocks > 0) b.append(b.length() > 0 ? "  •  " : "").append(tr("community.schem.blocks", blocks));
        if (mc != null && !mc.isEmpty()) b.append(b.length() > 0 ? "  •  " : "").append("Minecraft ").append(mc);
        return b.toString();
    }

    /** Версія гри для публікації: з файлу, а якщо він її не каже, зі збірки. */
    static String game(Schem s, Instance in) {
        if (!s.gameVersion().isEmpty()) return s.gameVersion();
        String mc = in == null ? null : ModrinthBrowse.gameVersionOf(in);
        return mc == null ? "" : mc;
    }

    /** Файл для сервера: завжди gzip (дехто зберігає NBT без стиснення). {@code temp}: тека для тимчасової копії. */
    static File packed(File f, File temp) throws IOException {
        try (InputStream in = Files.newInputStream(f.toPath())) {
            if (in.read() == 0x1f && in.read() == 0x8b) return f;
        }
        File out = new File(temp, "schem-" + System.currentTimeMillis() + ".gz");
        temp.mkdirs();
        try (OutputStream o = new GZIPOutputStream(new FileOutputStream(out))) {
            Files.copy(f.toPath(), o);
        }
        return out;
    }

    // ------------------------------------------------------------------ вибір для публікації

    /** Список знайдених у збірках, «Обрати файл...» і рядок про обрану. */
    static final class Pick extends JPanel {

        interface Listener {
            /** Обрано іншу і її прочитано ({@code picture} null: намалювати не вдалось). */
            void read(SchemFiles.Found f, Schem s, BufferedImage picture);
        }

        private final JComboBox<SchemFiles.Found> box = new JComboBox<SchemFiles.Found>();
        private final JTextArea about = KidUi.text(" ", 12.5f, true);
        private final JButton file;
        private final Listener listener;
        private final Runnable resized;
        private int seq;
        private boolean filling;
        /** Файл обрав лаунчер, а не гравець: якщо він не читається, береться наступний. */
        private boolean auto;
        /** Обрана і вже прочитана, інакше null. */
        SchemFiles.Found found;
        Schem schem;

        Pick(int width, final String first, Listener listener, Runnable resized) {
            super(Mig.of("insets 0, gap 0 6, wrap 1", "[" + width + "!]", ""));
            this.listener = listener;
            this.resized = resized;
            setOpaque(false);
            box.setRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean focus) {
                    JLabel c = (JLabel) super.getListCellRendererComponent(l, "", i, sel, focus);
                    c.putClientProperty("html.disable", Boolean.TRUE);
                    SchemFiles.Found f = (SchemFiles.Found) v;
                    c.setText(f == null ? " " : f.name() + (f.in == null ? "" : "   •   " + LaunchBar.titleOf(f.in)));
                    return c;
                }
            });
            box.setMaximumRowCount(12);
            box.setEnabled(false);
            box.addActionListener(e -> {
                if (filling) return;
                auto = false;
                read();
            });
            JPanel line = new JPanel(Mig.of("insets 0, gap 8 0, fillx", "[grow,fill][]", ""));
            line.setOpaque(false);
            line.add(box, "w 0:100:, growx, h 36!");
            file = LookUi.secondary(new JButton(tr("community.schem.file")));
            file.addActionListener(e -> choose());
            line.add(file, "h 36!");
            add(line, "growx");
            about.setSize(width, Short.MAX_VALUE);
            add(about, "w " + width + "!");
            say(tr("community.schem.looking"));
            final Launcher l = BuildShare.launcher;
            if (l != null) CommunityDock.background(() -> SchemFiles.all(l), all -> fill(all, first), ex -> fill(Collections.<SchemFiles.Found>emptyList(), first));
        }

        private void say(String text) {
            about.setText(text);
            resized.run();
        }

        private void fill(List<SchemFiles.Found> all, String first) {
            if (box.getItemCount() > 0) return; // файл уже обрано з диска
            filling = true;
            SchemFiles.Found at = null;
            for (SchemFiles.Found f : all) {
                box.addItem(f);
                if (f.file.getPath().equals(first)) at = f;
            }
            if (at == null && first != null && !first.isEmpty() && new File(first).isFile()) box.addItem(at = new SchemFiles.Found(new File(first), null));
            if (at != null) box.setSelectedItem(at);
            auto = at == null;
            filling = false;
            box.setEnabled(box.getItemCount() > 0);
            if (box.getItemCount() == 0) say(tr("community.schem.none"));
            else read();
        }

        private void choose() {
            NativeFileDialog fd = new NativeFileDialog(this).title(tr("community.schem.fileTitle"))
                    .filter(tr("community.schem.files"), Schem.FORMATS.toArray(new String[0]));
            SchemFiles.Found now = (SchemFiles.Found) box.getSelectedItem();
            if (now != null) fd.folder(now.file.getParentFile());
            File f = fd.openFile();
            if (f == null) return;
            SchemFiles.Found one = null;
            for (int i = 0; i < box.getItemCount(); i++) if (box.getItemAt(i).file.equals(f)) one = box.getItemAt(i);
            filling = true;
            if (one == null) box.insertItemAt(one = new SchemFiles.Found(f, null), 0);
            box.setSelectedItem(one);
            auto = false;
            filling = false;
            box.setEnabled(true);
            read();
        }

        private void read() {
            final SchemFiles.Found f = (SchemFiles.Found) box.getSelectedItem();
            final int my = ++seq;
            found = null;
            schem = null;
            if (f == null) return;
            say(tr("community.schem.reading"));
            final Launcher l = BuildShare.launcher;
            CommunityDock.background(() -> {
                if (f.file.length() > Schem.MAX_BYTES) throw com.gummer.launcher.account.FriendTransfer.error("schem_big");
                Schem s;
                try {
                    s = Schem.read(f.file);
                } catch (IOException e) {
                    throw com.gummer.launcher.account.FriendTransfer.error("schem_bad");
                }
                return new Object[]{s, SchemFiles.picture(l, s, f.in)};
            }, r -> {
                if (my != seq) return;
                found = f;
                schem = (Schem) r[0];
                StringBuilder b = new StringBuilder(facts(schem.w, schem.h, schem.l, schem.blocks, game(schem, f.in)));
                if (!schem.mods.isEmpty()) b.append((char) 10).append(tr("community.schem.needs", String.join(", ", schem.mods)));
                if (schem.commands) b.append((char) 10).append(tr("community.schem.commandsMine"));
                say(b.toString());
                listener.read(f, schem, (BufferedImage) r[1]);
            }, ex -> {
                if (my != seq) return;
                int next = box.getSelectedIndex() + 1;
                if (auto && next < box.getItemCount()) {
                    filling = true;
                    box.setSelectedIndex(next);
                    filling = false;
                    read();
                } else {
                    auto = false;
                    say(CommunityDock.errorText(ex));
                }
            });
        }

        @Override
        public void setEnabled(boolean on) {
            super.setEnabled(on);
            box.setEnabled(on && box.getItemCount() > 0);
            file.setEnabled(on);
        }

        /** Назва для публікації: з файлу, якщо автор її дав, інакше назва файлу. */
        static String title(SchemFiles.Found f, Schem s) {
            String n = s.name.isEmpty() || s.name.equalsIgnoreCase("unnamed") ? f.name().replace('_', ' ') : s.name;
            n = n.trim();
            return n.length() > Hub.TITLE ? n.substring(0, Hub.TITLE) : n;
        }
    }

    // ------------------------------------------------------------------ додати в збірку

    /** Збірки, у які взагалі можна щось покласти: встановлені, крім Vanilla (Rust), остання запущена перша. */
    static List<Instance> builds(Launcher l) {
        List<Instance> out = new ArrayList<Instance>();
        for (Instance in : new ArrayList<Instance>(l.getInstances().getInstances())) {
            if (in.isLocal() && in.isInstalled() && !in.isHorizon() && !InstanceTableModel.isBrowser(in) && !InstanceTableModel.isDesktopRow(in)) out.add(in);
        }
        final Map<Instance, Long> at = new HashMap<Instance, Long>();
        for (Instance in : out) at.put(in, in.getLastAccessed() == null ? 0L : in.getLastAccessed().getTime());
        Collections.sort(out, (a, b) -> Long.compare(at.get(b), at.get(a)));
        return out;
    }

    /** Звідки взяти файл схематики. Не потік Swing. */
    interface Fetch {
        void get(File target, java.util.function.LongConsumer progress) throws Exception;
    }

    /** «Додати в збірку» на сторінці схематики: вибір збірки, мод для схематик за потреби, файл. */
    static void add(Window owner, Hub.Item i, Runnable done) {
        add(owner, i, (f, progress) -> Hub.download(i, f, progress), done);
    }

    /** 27.12.2026: те саме для схематики з повідомлення. */
    static void add(Window owner, Hub.Item i, Fetch from, Runnable done) {
        if (BuildShare.launcher != null && CommunityDock.needLogin()) choose(owner, i, from, done);
    }

    /** 29.12.2026: файл схематики, перетягнутий у вікно: вхід в акаунт не потрібен. */
    static void addFile(Window owner, Hub.Item i, Fetch from) {
        if (BuildShare.launcher != null) choose(owner, i, from, null);
    }

    private static void choose(Window owner, Hub.Item i, Fetch from, Runnable done) {
        Launcher l = BuildShare.launcher;
        List<Instance> all = builds(l);
        if (all.isEmpty()) {
            JOptionPane.showMessageDialog(owner, KidUi.dialogText(tr("community.schem.noBuilds"), 400), tr("community.schem.add"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        new Add(owner, l, i, from, all, done).show();
    }

    private static final class Add {
        private static final int W = 460;
        private final Window owner;
        private final Launcher launcher;
        private final Hub.Item item;
        private final Fetch from;
        private final Runnable done;
        private final JDialog d;
        private final DefaultListModel<Instance> model = new DefaultListModel<Instance>();
        private final JList<Instance> list = new JList<Instance>(model);
        private final Map<Instance, SchemInstall.Plan> plans = new HashMap<Instance, SchemInstall.Plan>();
        private final Map<Instance, Set<String>> lacks = new HashMap<Instance, Set<String>>();
        private final Row row = new Row();
        private final JTextArea note = KidUi.text(" ", 12.5f, true);
        private final JButton go = LookUi.primary(new JButton(tr("community.schem.go")));
        private final JPanel content = DockUi.column(W);
        /** Гравець уже обрав збірку сам: далі вибір не міняємо. */
        private boolean touched, picking;

        Add(Window owner, Launcher l, Hub.Item i, Fetch from, List<Instance> all, Runnable done) {
            this.owner = owner;
            this.launcher = l;
            this.item = i;
            this.from = from;
            this.done = done;
            d = DockUi.dialog(owner, tr("community.schem.add"), true);
            content.add(DockUi.head(FunIcon.Kind.BLUEPRINT, tr("community.schem.which"), HubView.name(i), W));
            // збірки тієї самої версії гри першими, ті, куди мод не додати (Vanilla, ГаммерКрафт), останніми
            List<Instance> same = new ArrayList<Instance>(), rest = new ArrayList<Instance>(), no = new ArrayList<Instance>();
            for (Instance in : all) (FriendPlay.availability(in) != FriendPlay.Availability.OK ? no : i.mc.equals(ModrinthBrowse.gameVersionOf(in)) ? same : rest).add(in);
            for (Instance in : same) model.addElement(in);
            for (Instance in : rest) model.addElement(in);
            for (Instance in : no) model.addElement(in);
            list.setOpaque(false);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setCellRenderer(row);
            list.setFixedCellHeight(Row.H);
            list.setFixedCellWidth(W - 20);
            list.getAccessibleContext().setAccessibleName(tr("community.schem.which"));
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    hot(e);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    if (row.hot >= 0) {
                        row.hot = -1;
                        list.repaint();
                    }
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    touched = true;
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && go.isEnabled() && list.locationToIndex(e.getPoint()) == list.getSelectedIndex()) run();
                }
            };
            list.addMouseListener(m);
            list.addMouseMotionListener(m);
            list.addListSelectionListener(e -> {
                if (!picking) touched = true;
                about();
            });
            JScrollPane sp = new JScrollPane(list);
            sp.setBorder(BorderFactory.createEmptyBorder());
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            sp.getVerticalScrollBar().setUnitIncrement(Row.H / 2);
            content.add(sp, "h " + Math.min(5, model.size()) * Row.H + "!");
            note.setSize(W, Short.MAX_VALUE);
            content.add(note, "w " + W + "!");
            JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
            cancel.addActionListener(e -> d.dispose());
            go.addActionListener(e -> run());
            content.add(DockUi.buttons(cancel, go));
            d.getRootPane().setDefaultButton(go);
            pick(0);
            check(0);
        }

        private void hot(MouseEvent e) {
            int at = list.locationToIndex(e.getPoint());
            if (at >= 0 && !list.getCellBounds(at, at).contains(e.getPoint())) at = -1;
            list.setCursor(Cursor.getPredefinedCursor(at >= 0 ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            if (at == row.hot) return;
            row.hot = at;
            list.repaint();
        }

        void show() {
            DockUi.show(d, content, owner);
        }

        private void pick(int at) {
            picking = true;
            list.setSelectedIndex(at);
            picking = false;
        }

        /** Збірки перевіряються по одній, видимі першими: вікно відкрите одразу. */
        private void check(final int at) {
            if (at >= model.size()) return;
            final Instance in = model.get(at);
            CommunityDock.background(() -> new Object[]{SchemInstall.plan(in, item.format), SchemInstall.missing(in, item.needs)}, r -> {
                if (!d.isDisplayable() && d.isVisible()) return;
                plans.put(in, (SchemInstall.Plan) r[0]);
                @SuppressWarnings("unchecked") Set<String> no = (Set<String>) r[1];
                lacks.put(in, no);
                checked(at);
            }, ex -> {
                plans.put(in, new SchemInstall.Plan(SchemInstall.State.NONE, null));
                checked(at);
            });
        }

        private void checked(int at) {
            // перша збірка, яка підходить: щоб у більшості випадків досить було одного натискання
            if (!touched) for (int i = 0; i < model.size() && plans.containsKey(model.get(i)); i++) {
                if (!plans.get(model.get(i)).can()) continue;
                if (list.getSelectedIndex() != i) pick(i);
                break;
            }
            list.repaint();
            about();
            if (closed) return;
            check(at + 1);
        }

        private boolean closed;

        /** Що буде з обраною збіркою. */
        private void about() {
            Instance in = list.getSelectedValue();
            SchemInstall.Plan p = in == null ? null : plans.get(in);
            go.setEnabled(p != null && p.can());
            StringBuilder b = new StringBuilder();
            if (p == null) {
                b.append(tr("community.schem.checking"));
            } else if (p.state == SchemInstall.State.VANILLA) {
                b.append(tr("community.schem.vanilla"));
            } else if (p.state == SchemInstall.State.LOCKED) {
                b.append(tr("community.schem.locked"));
            } else if (p.state == SchemInstall.State.NONE) {
                b.append(tr("community.schem.noMod"));
            } else {
                if (p.state == SchemInstall.State.ADD) b.append(tr("community.schem.willAdd", SchemInstall.title(p.mod)));
                String mc = ModrinthBrowse.gameVersionOf(in);
                // старша схематика відкриється в новішій грі без змін; новішу лаунчер готує (SchemInstall.accepts)
                if (mc != null && !item.mc.isEmpty() && SchemFiles.newer(item.mc, mc)) {
                    line(b, tr(mc.startsWith("1.12") ? "community.schem.veryOld" : Schem.LITEMATIC.equals(item.format) ? "community.schem.newer" : "community.schem.otherGame", item.mc, mc));
                }
                Collection<String> no = lacks.get(in);
                if (no != null && !no.isEmpty()) line(b, tr("community.schem.lacks", String.join(", ", no)));
                if (b.length() == 0) b.append(tr("community.schem.ready", SchemInstall.title(p.mod)));
            }
            String text = b.toString();
            if (text.equals(note.getText())) return;
            note.setText(text);
            DockUi.refit(d);
        }

        private static void line(StringBuilder b, String s) {
            b.append(b.length() > 0 ? String.valueOf((char) 10) : "").append(s);
        }

        private void run() {
            final Instance in = list.getSelectedValue();
            final SchemInstall.Plan p = in == null ? null : plans.get(in);
            if (p == null || !p.can()) return;
            closed = true;
            d.dispose();
            HubPublish.run(owner, new HubPublish.Job<SchemInstall.Done>() {
                @Override
                public SchemInstall.Done call() throws Exception {
                    File f = new File(launcher.getTemporaryDir(), "schem-" + System.currentTimeMillis() + "." + item.format);
                    f.getParentFile().mkdirs();
                    try {
                        from.get(f, got -> {
                            status = tr("friends.stepDownload", FriendInvite.mb(got), FriendInvite.mb(item.size));
                            progress = item.size > 0 ? (double) got / item.size : -1;
                        });
                        Schem s;
                        try {
                            s = Schem.read(f); // файл чужий: у збірку йде лише справжня схематика
                        } catch (IOException e) {
                            throw com.gummer.launcher.account.FriendTransfer.error("schem_bad");
                        }
                        progress = -1;
                        status = p.state == SchemInstall.State.ADD ? tr("community.schem.stepMod", SchemInstall.title(p.mod)) : tr("friends.stepPrepare");
                        try {
                            return SchemInstall.install(launcher, in, f, s, item.title, item.id);
                        } catch (SchemInstall.NoMod e) {
                            throw com.gummer.launcher.account.FriendTransfer.error("schem_mod"); // чому саме: у лозі лаунчера
                        }
                    } finally {
                        f.delete();
                    }
                }
            }, tr("community.schem.add"), LaunchBar.titleOf(in), r -> {
                if (done != null) done.run(); // 29.12.2026: зі схематикою з повідомлення тут було null, і вікно «Готово» не відкривалось
                ready(owner, item.title, item.commands, in, r);
            });
        }

        /** Збірка: іконка, назва, версія і що з модом. */
        private final class Row extends JComponent implements ListCellRenderer<Instance> {
            static final int H = 58;
            private static final int ICON = 36, GAP = 6;
            int hot = -1;
            private Instance in;
            private boolean on, over;

            @Override
            public Component getListCellRendererComponent(JList<? extends Instance> l, Instance v, int index, boolean selected, boolean focus) {
                in = v;
                on = selected;
                over = index == hot;
                return this;
            }

            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = DockUi.smooth(g0);
                LookTheme.Palette p = LookTheme.palette();
                SchemInstall.Plan plan = plans.get(in);
                boolean off = plan != null && !plan.can();
                int w = getWidth(), h = getHeight() - GAP;
                Color a = p.accent;
                g.setColor(on ? DockUi.alpha(a, 60) : DockUi.alpha(Color.WHITE, over ? 30 : 14));
                g.fillRoundRect(0, 0, w, h, 18, 18);
                if (on) com.gummer.launcher.look.Edge.pill(g, 0, 0, w, h, 18, null, a, 1.6);
                if (off) g.setComposite(AlphaComposite.SrcOver.derive(0.5f));
                Icon face = LaunchBar.iconOf(in);
                (face == null ? new FunIcon(FunIcon.Kind.BOX, ICON) : LaunchBar.sized(face, ICON)).paintIcon(this, g, 12, (h - ICON) / 2);
                Font f = UIManager.getFont("Label.font");
                String s = state(plan);
                g.setFont(Fonts.derive(f, Font.BOLD, 12f));
                FontMetrics fm = g.getFontMetrics();
                int sw = fm.stringWidth(s), x = 12 + ICON + 12, right = w - 14 - sw - 12;
                g.setColor(plan != null && plan.can() ? p.accentText : p.text3);
                g.drawString(s, w - 14 - sw, (h - fm.getHeight()) / 2 + fm.getAscent());
                g.setFont(Fonts.derive(f, Font.BOLD, 14.5f));
                g.setColor(p.text);
                g.drawString(HubView.cut(LaunchBar.titleOf(in), g.getFontMetrics(), right - x), x, h / 2 - 2);
                g.setFont(Fonts.derive(f, Font.PLAIN, 12f));
                g.setColor(p.text3);
                String[] l = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
                g.drawString(HubView.cut(HubView.version(l == null || l.length == 0 ? "" : l[0], ModrinthBrowse.gameVersionOf(in)), g.getFontMetrics(), right - x), x, h / 2 + 15);
                g.dispose();
            }

            private String state(SchemInstall.Plan plan) {
                if (plan == null) return "...";
                switch (plan.state) {
                    case READY:
                        return tr("community.schem.st.ready");
                    case ADD:
                        return "+ " + SchemInstall.title(plan.mod);
                    default:
                        return tr("community.schem.st.no");
                }
            }
        }
    }

    // ------------------------------------------------------------------ готово: що робити в грі

    /** 22.12.2026: лише кроки в грі, з розділу «Схематики» збірки. */
    static void how(Window owner, String mod) {
        final int w = 440;
        final JDialog d = DockUi.dialog(owner, tr("manage.schem.how"), true);
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.BLUEPRINT, tr("manage.schem.how"), SchemInstall.title(mod), w));
        steps(c, mod, tr("manage.schem.howName"), w);
        JButton close = LookUi.secondary(new JButton(tr("community.schem.close")));
        close.addActionListener(e -> d.dispose());
        c.add(DockUi.buttons(close));
        DockUi.show(d, c, owner);
    }

    private static void steps(JPanel c, String mod, String name, int w) {
        String kind = SchemInstall.CREATE.equals(mod) ? "create" : SchemInstall.WORLDEDIT.equals(mod) ? "worldedit" : "litematica";
        for (int n = 1; n <= 3; n++) {
            JPanel step = new JPanel(Mig.of("insets 0, gap 12 0, fillx", "[][0:0:,grow,fill]", ""));
            step.setOpaque(false);
            step.add(new JLabel(FunIcon.number(n, 26)), "aligny top");
            step.add(DockUi.fixed(KidUi.text(tr("community.schem.how." + kind + "." + n, name), 13.5f, false), w - 38), "wmin 0, aligny center");
            c.add(step);
        }
    }

    /** «oak shelf, copper chest та ще 5»: назви блоків, як у командах гри. */
    private static String names(Collection<String> blocks) {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (String x : blocks) {
            if (n++ == 5) break;
            b.append(b.length() > 0 ? ", " : "").append(x.replace('_', ' '));
        }
        return blocks.size() > 5 ? tr("community.schem.andMore", b, blocks.size() - 5) : b.toString();
    }

    static void ready(final Window owner, String title, boolean commands, final Instance in, SchemInstall.Done r) {
        final int w = 440;
        final JDialog d = DockUi.dialog(owner, tr("community.schem.doneTitle"), true);
        JPanel c = DockUi.column(w);
        String name = r.file.substring(0, r.file.lastIndexOf('.'));
        StringBuilder sub = new StringBuilder(tr("community.schem.done", title, LaunchBar.titleOf(in)));
        if (r.added) sub.append(' ').append(tr("community.schem.doneMod", SchemInstall.title(r.mod)));
        c.add(DockUi.head(FunIcon.Kind.BLUEPRINT, tr("community.schem.doneTitle"), sub.toString(), w));
        steps(c, r.mod, name, w);
        String mc = ModrinthBrowse.gameVersionOf(in);
        if (r.older) c.add(DockUi.fixed(KidUi.text(tr("community.schem.prepared", mc), 12.5f, true), w));
        if (!r.absent.isEmpty()) c.add(DockUi.fixed(KidUi.text(tr("community.schem.absent", mc, names(r.absent)), 12.5f, true), w));
        if (commands) c.add(DockUi.fixed(KidUi.text(tr("community.schem.commands"), 12.5f, true), w));
        final boolean game = RunningGame.any();
        if (game && r.added) c.add(DockUi.fixed(KidUi.text(tr("community.schem.restart"), 12.5f, true), w));
        JButton close = LookUi.secondary(new JButton(tr("community.schem.close")));
        close.addActionListener(e -> d.dispose());
        if (game) {
            c.add(DockUi.buttons(close));
        } else {
            JButton play = LookUi.primary(new JButton(tr("community.hub.play")));
            play.addActionListener(e -> {
                d.dispose();
                if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return;
                if (UiHooks.launchInstance != null) UiHooks.launchInstance.accept(in);
            });
            c.add(DockUi.buttons(close, play));
        }
        DockUi.show(d, c, owner);
    }
}
