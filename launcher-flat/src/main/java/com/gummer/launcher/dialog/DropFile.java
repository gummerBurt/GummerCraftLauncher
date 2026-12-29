/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Hub;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.FileKind;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.ModInfo;
import com.gummer.launcher.manage.ModNeeds;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.schem.Schem;
import com.gummer.launcher.ui.UiHooks;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.util.RunningGame;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.12.2026 (гаммер: «1 топ»): файл, перетягнутий будь-куди в головне вікно: мод, ресурспак, шейдери, схематика, світ чи ціла
 * збірка. Лаунчер упізнає його ({@link FileKind}) і питає, в яку збірку, а збірку імпортує. Картинки не його: вони йдуть у
 * поле чату, як і раніше.
 */
final class DropFile {
    private static final Logger log = Logger.getLogger(DropFile.class.getName());

    private DropFile() {
    }

    // ------------------------------------------------------------------ головне вікно

    /** Приймати файли всім вікном; {@code table}: список збірок (свій обробник Swing файли відкидав би). */
    static void install(JFrame frame, JComponent table) {
        TransferHandler h = new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport s) {
                if (!s.isDrop() || !ours(s.getTransferable())) return false;
                Veil.show(frame);
                return true;
            }

            @Override
            public boolean importData(TransferSupport s) { // відпустили раніше, ніж з'явилась завіса
                if (!canImport(s)) return false;
                Veil.lift();
                List<File> f = files(s.getTransferable());
                if (f.isEmpty()) return false;
                Component at = s.getComponent();
                Instance in = LaunchBar.at(at, s.getDropLocation().getDropPoint());
                SwingUtilities.invokeLater(() -> take(frame, f, in));
                return true;
            }
        };
        frame.getRootPane().setTransferHandler(h);
        table.setTransferHandler(h);
    }

    /** Чи є серед файлів ті, що лаунчер уміє; доки файли ще не видно (не Windows), вважаємо, що є. */
    private static boolean ours(Transferable t) {
        if (!t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) return false;
        List<File> f;
        try {
            f = read(t);
        } catch (Exception e) {
            return true;
        }
        for (File x : f) if (FileKind.maybe(x)) return true;
        return false;
    }

    @SuppressWarnings("unchecked")
    private static List<File> read(Transferable t) throws Exception {
        return new ArrayList<File>((List<File>) t.getTransferData(DataFlavor.javaFileListFlavor));
    }

    static List<File> files(Transferable t) {
        try {
            return read(t);
        } catch (Exception e) {
            log.log(Level.WARNING, "Dropped files cannot be read", e);
            return Collections.emptyList();
        }
    }

    /** Напис поверх вікна, поки файл тримають над ним. Далі всі події перетягування йдуть їй. */
    private static final class Veil extends JComponent {
        private static Veil now;
        private final JFrame frame;
        /** Подій немає: файл віднесли геть чи відпустили в іншому місці. */
        private final Timer gone = new Timer(1200, e -> lift());

        private Veil(JFrame frame) {
            this.frame = frame;
            gone.setRepeats(false);
            new DropTarget(this, DnDConstants.ACTION_COPY, new DropTargetAdapter() {
                @Override
                public void dragEnter(DropTargetDragEvent e) {
                    dragOver(e);
                }

                @Override
                public void dragOver(DropTargetDragEvent e) {
                    e.acceptDrag(DnDConstants.ACTION_COPY);
                    gone.restart();
                }

                @Override
                public void dragExit(DropTargetEvent e) {
                    Veil.lift();
                }

                @Override
                public void drop(DropTargetDropEvent e) {
                    e.acceptDrop(DnDConstants.ACTION_COPY);
                    final List<File> f = files(e.getTransferable());
                    e.dropComplete(!f.isEmpty());
                    final Instance in = LaunchBar.at(Veil.this, e.getLocation());
                    Veil.lift();
                    if (!f.isEmpty()) SwingUtilities.invokeLater(() -> take(frame, f, in)); // Провідник не чекає на наші вікна
                }
            });
        }

        static void show(JFrame frame) {
            if (now != null && now.frame == frame) return;
            lift();
            Veil v = new Veil(frame);
            now = v;
            JLayeredPane lp = frame.getLayeredPane();
            lp.add(v, Integer.valueOf(JLayeredPane.DRAG_LAYER - 10));
            v.setBounds(0, 0, lp.getWidth(), lp.getHeight());
            v.repaint();
            v.gone.start();
        }

        static void lift() {
            Veil v = now;
            if (v == null) return;
            now = null;
            v.gone.stop();
            Container p = v.getParent();
            if (p == null) return;
            p.remove(v);
            p.repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight();
            g.setColor(DockUi.alpha(p.bg, 205));
            g.fillRect(0, 0, w, h);
            Font f = UIManager.getFont("Label.font"), big = Fonts.derive(f, Font.BOLD, 22f), small = f.deriveFont(14f);
            String a = tr("drop.title"), b = tr("drop.kinds");
            FontMetrics m = g.getFontMetrics(big), s = g.getFontMetrics(small);
            int bw = Math.min(w - 40, Math.max(m.stringWidth(a), s.stringWidth(b)) + 80), bh = 190, x = (w - bw) / 2, y = (h - bh) / 2;
            g.setColor(p.surface);
            g.fillRoundRect(x, y, bw, bh, 28, 28);
            g.setColor(p.accent);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{8f, 8f}, 0f));
            g.drawRoundRect(x + 10, y + 10, bw - 21, bh - 21, 20, 20); // edge-ok: пунктир усередині картки
            new FunIcon(FunIcon.Kind.BOX, 56).paintIcon(this, g, (w - 56) / 2, y + 26);
            g.setFont(big);
            g.setColor(p.text);
            g.drawString(a, (w - m.stringWidth(a)) / 2, y + 118);
            g.setFont(small);
            g.setColor(p.text2);
            String c = BottomBar.clip(b, s, bw - 40);
            g.drawString(c, (w - s.stringWidth(c)) / 2, y + 148);
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ розкласти за видами

    /** Файли в головному вікні; {@code hint}: збірка, на яку їх відпустили, або null. */
    static void take(final Window owner, final List<File> files, final Instance hint) {
        CommunityDock.background(() -> sort(files), kinds -> {
            Launcher l = BuildShare.launcher;
            if (l == null) return;
            lost(kinds.remove(FileKind.UNKNOWN));
            worldsAndPacks(owner, l, null, kinds, null);
            List<File> schems = kinds.remove(FileKind.SCHEM);
            if (schems != null) for (File f : schems) schem(owner, f);
            if (kinds.isEmpty()) return;
            choose(owner, l, kinds, hint);
        }, e -> log.log(Level.WARNING, "Dropped files", e));
    }

    /** В яку збірку; жодна не підходить: запропонувати нову, під ці файли. */
    private static void choose(final Window owner, final Launcher l, final Map<FileKind, List<File>> kinds, final Instance hint) {
        final List<Instance> builds = SchemUi.builds(l);
        final Runnable old = () -> {
            if (builds.isEmpty()) noBuilds(owner);
            else new Ask(owner, kinds, builds, hint).show();
        };
        if (!kinds.containsKey(FileKind.MOD) && !kinds.containsKey(FileKind.SHADER)) {
            old.run();
            return;
        }
        final String name = kinds.values().iterator().next().get(0).getName();
        final Timer slow = new Timer(800, e -> Toasts.quiet(FunIcon.Kind.BOX, tr("drop.new.slow"), name, null)); // сайт мода відповідає не одразу
        slow.setRepeats(false);
        slow.start();
        CommunityDock.background(() -> Offer.of(l, kinds, builds, hint), o -> {
            slow.stop();
            if (o == null) old.run();
            else o.show(owner, old);
        }, e -> {
            slow.stop();
            log.log(Level.INFO, "No build to offer for the dropped files", e);
            old.run();
        });
    }

    /** Найгірше серед файлів. */
    private static FileKind.Fit fit(Map<FileKind, List<File>> kinds, Instance in) {
        FileKind.Fit worst = FileKind.Fit.OK;
        for (Map.Entry<FileKind, List<File>> e : kinds.entrySet()) for (File f : e.getValue()) {
            FileKind.Fit x = e.getKey().fit(f, in);
            if (x.ordinal() > worst.ordinal()) worst = x;
        }
        return worst;
    }

    /** Лише ті файли, які збірці підходять. */
    private static Map<FileKind, List<File>> good(Map<FileKind, List<File>> kinds, Instance in) {
        Map<FileKind, List<File>> out = new EnumMap<FileKind, List<File>>(FileKind.class);
        for (Map.Entry<FileKind, List<File>> e : kinds.entrySet()) for (File f : e.getValue()) {
            if (e.getKey().fit(f, in) == FileKind.Fit.OK) out.computeIfAbsent(e.getKey(), x -> new ArrayList<File>()).add(f);
        }
        return out;
    }

    private static int count(Map<FileKind, List<File>> kinds) {
        int n = 0;
        for (List<File> l : kinds.values()) n += l.size();
        return n;
    }

    /** «A, B, C та ще 4»: назви файлів з {@code all}, яких немає в {@code taken}. */
    private static String rest(Map<FileKind, List<File>> all, Map<FileKind, List<File>> taken) {
        List<String> names = new ArrayList<String>();
        for (Map.Entry<FileKind, List<File>> e : all.entrySet()) for (File f : e.getValue()) {
            if (!taken.containsKey(e.getKey()) || !taken.get(e.getKey()).contains(f)) names.add(nameOf(f));
        }
        int show = names.size() <= 6 ? names.size() : 5;
        String s = String.join(", ", names.subList(0, show));
        return show == names.size() ? s : tr("drop.rest", s, names.size() - show);
    }

    /** Файли у вікні «Керування збіркою»: одразу в неї. {@code add}: покласти файли виду в теку і показати вкладку. */
    interface Into {
        void add(FileKind kind, List<File> files);
    }

    static void into(final Window owner, final Launcher l, final Instance in, List<File> files, final Into add, final Runnable worlds) {
        final FileKind.Fit[] mods = {FileKind.Fit.OK};
        final boolean[] some = {false};
        CommunityDock.background(() -> {
            Map<FileKind, List<File>> k = sort(files);
            if (k.containsKey(FileKind.MOD)) {
                Map<FileKind, List<File>> m = Collections.singletonMap(FileKind.MOD, k.get(FileKind.MOD));
                mods[0] = fit(m, in);
                some[0] = !good(m, in).isEmpty();
            }
            return k;
        }, kinds -> {
            worldsAndPacks(owner, l, in, kinds, worlds);
            // 29.12.2026: мод для іншої збірки в цю не кладеться: питаємо, в яку, або пропонуємо створити
            if (mods[0] == FileKind.Fit.VANILLA || mods[0] == FileKind.Fit.LOADER || mods[0] == FileKind.Fit.GAME && some[0]) {
                Map<FileKind, List<File>> only = new EnumMap<FileKind, List<File>>(FileKind.class);
                only.put(FileKind.MOD, kinds.remove(FileKind.MOD));
                choose(owner, l, only, in);
            } else if (mods[0] == FileKind.Fit.GAME && !anyway(owner, in)) kinds.remove(FileKind.MOD);
            for (Map.Entry<FileKind, List<File>> e : kinds.entrySet()) add.add(e.getKey(), e.getValue());
        }, e -> log.log(Level.WARNING, "Dropped files", e));
    }

    private static boolean anyway(Window owner, Instance in) {
        Object[] o = {tr("drop.go"), tr("button.cancel")};
        return JOptionPane.showOptionDialog(owner, KidUi.dialogText(tr("drop.fit.game", LaunchBar.titleOf(in)), 380), LaunchBar.titleOf(in),
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, o, o[1]) == 0;
    }

    private static Map<FileKind, List<File>> sort(List<File> files) {
        Map<FileKind, List<File>> out = new EnumMap<FileKind, List<File>>(FileKind.class);
        for (File f : files) {
            FileKind k = FileKind.of(f);
            log.info("Dropped: " + f.getName() + " is " + k);
            out.computeIfAbsent(k, x -> new ArrayList<File>()).add(f);
        }
        return out;
    }

    static void lost(List<File> files) {
        if (files != null) Toasts.quiet(FunIcon.Kind.CONFUSED, tr("drop.unknown", files.get(0).getName()), tr("drop.unknownText"), null);
    }

    private static void worldsAndPacks(Window owner, final Launcher l, Instance in, Map<FileKind, List<File>> kinds, Runnable worlds) {
        List<File> packs = kinds.remove(FileKind.PACK), saves = kinds.remove(FileKind.WORLD);
        if (packs != null) for (File f : packs) FriendInvite.trusted(owner, l, f, ok -> {
            if (UiHooks.importPack != null) UiHooks.importPack.accept(ok);
        });
        if (saves != null) for (File f : saves) WorldImportDialog.showFile(owner, l, f, in, name -> {
            NewBuildQuiz.moved(l, name, 0, true);
            if (UiHooks.installNew != null) UiHooks.installNew.accept(name, () -> {
            });
        }, worlds);
    }

    /** Схематика: те саме вікно, що й для схематики з повідомлення (мод для схематик за потреби встановиться). */
    private static void schem(final Window owner, final File f) {
        CommunityDock.background(() -> {
            if (f.length() > Schem.MAX_BYTES) throw new IOException("schematic is too big: " + f.length());
            return Schem.read(f);
        }, s -> {
            String name = f.getName().substring(0, f.getName().lastIndexOf('.')).replace('_', ' ');
            SchemUi.addFile(owner, Hub.schem(name, s, f.length()), (to, progress) -> Files.copy(f.toPath(), to.toPath()));
        }, e -> {
            log.log(Level.INFO, "Dropped schematic cannot be read: " + f, e);
            lost(Collections.singletonList(f));
        });
    }

    private static void noBuilds(Window owner) {
        Object[] o = {tr("bar.add"), tr("button.cancel")};
        if (JOptionPane.showOptionDialog(owner, KidUi.dialogText(tr("drop.noBuilds"), 380), tr("drop.which"), JOptionPane.DEFAULT_OPTION,
                JOptionPane.INFORMATION_MESSAGE, null, o, o[0]) == 0) BuildWizard.open();
    }

    // ------------------------------------------------------------------ нова збірка під ці файли

    /**
     * 29.12.2026 (гаммер: «"це мод для такогото модлоадера такої то версії, такої збірки в тебе немає. Створити її та
     * помістити цей мод в неї?"»).
     */
    private static final class Offer {
        private static final int W = 460;
        private final Launcher l;
        private final Map<FileKind, List<File>> kinds;
        private final ModNeeds needs;
        /** Є збірка, в яку файл покласти все ж можна (інша версія гри). */
        private final boolean others;

        private Offer(Launcher l, Map<FileKind, List<File>> kinds, ModNeeds needs, boolean others) {
            this.l = l;
            this.kinds = kinds;
            this.needs = needs;
            this.others = others;
        }

        /** null: підходить наявна збірка або невідомо, яка потрібна. Питає сайти. */
        static Offer of(Launcher l, Map<FileKind, List<File>> kinds, List<Instance> builds, Instance hint) throws Exception {
            boolean others = false;
            int most = 0; // скільки модів уже підходить наявній збірці
            for (Instance in : builds) {
                FileKind.Fit f = fit(kinds, in);
                if (f == FileKind.Fit.OK) return null;
                List<File> good = good(kinds, in).get(FileKind.MOD);
                if (good != null) most = Math.max(most, good.size());
                others |= f.can() || good != null;
            }
            String game = hint == null ? null : ModrinthBrowse.gameVersionOf(hint);
            List<File> mods = kinds.get(FileKind.MOD);
            ModNeeds n = mods != null ? ModNeeds.of(l, mods, BuildWizard::popular, game) : ModNeeds.shaders(l, BuildWizard::popular, game);
            if (n.builds.isEmpty() || most > 0 && most >= (n.parts == null ? mods.size() : n.parts.get(n.best).size())) return null;
            return new Offer(l, kinds, n, others);
        }

        /** Файли, які підуть у збірку номер {@code build}. */
        private Map<FileKind, List<File>> into(int build) {
            if (needs.parts == null) return kinds;
            Map<FileKind, List<File>> out = new EnumMap<FileKind, List<File>>(kinds);
            List<File> mods = new ArrayList<File>();
            for (int i : needs.parts.get(build)) mods.add(kinds.get(FileKind.MOD).get(i));
            out.put(FileKind.MOD, mods);
            return out;
        }

        private String text(int at) {
            String[] build = needs.builds.get(at);
            String kind = BuildWizard.kindOf(build[0], build[1]);
            List<File> mods = kinds.get(FileKind.MOD);
            if (mods == null) return tr("drop.new.shader", kind);
            if (needs.parts != null) return tr("drop.new.mixed", kind, needs.parts.get(at).size(), mods.size());
            if (needs.guess) return tr(mods.size() == 1 ? "drop.new.guess" : "drop.new.guesses", ModrinthPage.loaderTitle(build[0]));
            return mods.size() == 1 ? tr("drop.new.mod", nameOf(mods.get(0)), kind) : tr("drop.new.mods", kind);
        }

        void show(final Window owner, final Runnable list) {
            final JDialog d = DockUi.dialog(owner, tr("drop.new.window"), true);
            JPanel c = DockUi.column(W);
            boolean mod = kinds.containsKey(FileKind.MOD);
            c.add(DockUi.head(mod ? FunIcon.Kind.PICKAXE : FunIcon.Kind.SUN, tr("drop.new.window"), null, W));
            final JTextArea text = KidUi.text(text(needs.best), 13.5f, false);
            text.setSize(W, Short.MAX_VALUE);
            c.add(text, "w " + W + "!");
            final String[] titles = new String[needs.builds.size()];
            for (int i = 0; i < titles.length; i++) titles[i] = BuildWizard.kindOf(needs.builds.get(i)[0], needs.builds.get(i)[1]);
            if (needs.parts != null) for (int i = 0; i < titles.length; i++) titles[i] = tr("drop.new.count", titles[i], needs.parts.get(i).size());
            final JTextArea out = needs.parts == null ? null : KidUi.text(tr("drop.new.rest", rest(kinds, into(needs.best))), 12.5f, true);
            final JComboBox<String> box = new JComboBox<String>(titles);
            box.setMaximumRowCount(12);
            box.setSelectedIndex(needs.best);
            box.addActionListener(e -> {
                text.setText(text(box.getSelectedIndex()));
                if (out != null) out.setText(tr("drop.new.rest", rest(kinds, into(box.getSelectedIndex()))));
                DockUi.refit(d);
            });
            if (titles.length > 1) {
                JLabel say = DockUi.plain(tr("drop.new.version"), 12.5f, false, com.gummer.launcher.look.LookTheme.palette().text);
                say.setLabelFor(box);
                JPanel row = new JPanel(com.gummer.launcher.swing.Mig.of("insets 0, gap 10", "[][grow,fill]", "[32!]"));
                row.setOpaque(false);
                row.add(say);
                row.add(box, "wmin 0, h 32!");
                c.add(row);
            }
            if (out != null) {
                out.setSize(W, Short.MAX_VALUE);
                c.add(out, "w " + W + "!");
            }
            JButton cancel = LookUi.secondary(new JButton(tr("button.cancel"))), other = LookUi.secondary(new JButton(tr("drop.new.other")));
            JButton go = LookUi.primary(new JButton(tr("drop.new.go")));
            cancel.addActionListener(e -> d.dispose());
            other.addActionListener(e -> {
                d.dispose();
                SwingUtilities.invokeLater(list);
            });
            go.addActionListener(e -> {
                d.dispose();
                create(needs.builds.get(box.getSelectedIndex()), into(box.getSelectedIndex()));
            });
            c.add(others ? DockUi.buttons(cancel, other, go) : DockUi.buttons(cancel, go));
            d.getRootPane().setDefaultButton(go);
            SwingUtilities.invokeLater(go::requestFocusInWindow);
            DockUi.show(d, c, owner);
        }

        private void create(final String[] build, final Map<FileKind, List<File>> kinds) {
            final Window owner = CommunityDock.mainWindow();
            if (com.gummer.launcher.manage.GameMigrate.baseOf(l, build[0], build[1]) == null) { // список міг перечитатись, доки вікно було відкрите
                com.skcraft.launcher.swing.SwingHelper.showErrorDialog(owner, tr("wizard.failed"), tr("errorTitle"));
                return;
            }
            final List<File> mods = kinds.containsKey(FileKind.MOD) ? kinds.get(FileKind.MOD) : Collections.<File>emptyList();
            File first = kinds.values().iterator().next().get(0);
            final String title = BuildWizard.freeTitle(l, tr("drop.new.name", nameOf(first)));
            log.info("Dropped files: new build " + build[0] + " " + build[1]);
            final com.gummer.launcher.manage.InstanceCopies.Copier copier = com.gummer.launcher.manage.PackCatalog.copier(l, build, title);
            final Fetch.Mark mark = Fetch.mark();
            final com.skcraft.concurrency.ObservableFuture<Instance> future = Fetch.start(owner, l, title, null, true, () -> ModNeeds.make(l, copier, build, in -> {
                for (Map.Entry<FileKind, List<File>> e : kinds.entrySet()) for (File f : e.getValue()) copy(e.getKey(), f, in);
            }, mods, kinds.containsKey(FileKind.SHADER) && "fabric".equals(build[0])), copier, tr("wizard.window"), title);
            future.addListener(() -> Fetch.then(mark, () -> {
                final Instance made;
                try {
                    made = future.get();
                } catch (Exception e) {
                    Fetch.errors(owner, future, title);
                    return;
                }
                Fetch.show(l, made.getName());
                Instance listed = Fetch.named(made.getName());
                InstanceManageDialog.installOnly(Fetch.alive(owner), l, listed != null ? listed : made, null);
            }), com.skcraft.launcher.util.SwingExecutor.INSTANCE);
        }
    }

    /** Назва мода з нього самого, інакше назва файлу. */
    private static String nameOf(File f) {
        String n = FileKind.MOD == FileKind.of(f) ? ModInfo.of(f).name : null;
        if (n == null || n.trim().isEmpty() || n.contains("${")) n = f.getName().replaceAll("(?i)[.](jar|zip|litemod)$", "");
        n = n.trim();
        return n.length() > 60 ? n.substring(0, 59).trim() + "…" : n;
    }

    // ------------------------------------------------------------------ в яку збірку

    private static final class Ask {
        private static final int W = 460;
        private final Window owner;
        private final Map<FileKind, List<File>> kinds;
        private final JDialog d;
        private final DefaultListModel<Instance> model = new DefaultListModel<Instance>();
        private final JList<Instance> list = new JList<Instance>(model);
        private final Map<Instance, FileKind.Fit> fits = new HashMap<Instance, FileKind.Fit>();
        /** Збірці підходять не всі файли: ті, що підходять (додаються лише вони). */
        private final Map<Instance, Map<FileKind, List<File>>> some = new HashMap<Instance, Map<FileKind, List<File>>>();
        private final Row row = new Row(fits, some);
        private final JTextArea note = KidUi.text(" ", 12.5f, true);
        private final JButton go = LookUi.primary(new JButton(tr("drop.go")));
        private final JPanel content = DockUi.column(W);
        private boolean touched, picking, closed;

        Ask(Window owner, Map<FileKind, List<File>> kinds, List<Instance> builds, Instance hint) {
            this.owner = owner;
            this.kinds = kinds;
            d = DockUi.dialog(owner, tr("drop.which"), true);
            int n = 0;
            for (List<File> l : kinds.values()) n += l.size();
            FileKind first = kinds.keySet().iterator().next();
            content.add(DockUi.head(first == FileKind.MOD ? FunIcon.Kind.PICKAXE : first == FileKind.SHADER ? FunIcon.Kind.SUN : FunIcon.Kind.PALETTE,
                    tr("drop.which"), n == 1 ? tr("drop.kind." + first.name().toLowerCase(java.util.Locale.ROOT), kinds.get(first).get(0).getName())
                            : tr("drop.many", n, kinds.get(first).get(0).getName()), W));
            if (hint != null && builds.remove(hint)) builds.add(0, hint);
            for (Instance in : builds) model.addElement(in);
            list.setOpaque(false);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setCellRenderer(row);
            list.setFixedCellHeight(Row.H);
            list.setFixedCellWidth(W - 20);
            list.getAccessibleContext().setAccessibleName(tr("drop.which"));
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    hot(e);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    if (row.hot < 0) return;
                    row.hot = -1;
                    list.repaint();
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
            JScrollPane sp = WorldImportDialog.scroll(list);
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
            touched = false;
            check(0, hint != null);
        }

        void show() {
            DockUi.show(d, content, owner);
            closed = true;
        }

        private void hot(MouseEvent e) {
            int at = list.locationToIndex(e.getPoint());
            if (at >= 0 && !list.getCellBounds(at, at).contains(e.getPoint())) at = -1;
            list.setCursor(Cursor.getPredefinedCursor(at >= 0 ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            if (at == row.hot) return;
            row.hot = at;
            list.repaint();
        }

        private void pick(int at) {
            picking = true;
            list.setSelectedIndex(at);
            picking = false;
        }

        /** Збірки перевіряються по одній: вікно відкрите одразу, а першою обирається та, якій файл підходить. */
        private void check(final int at, final boolean chosen) {
            if (closed || at >= model.size()) return;
            final Instance in = model.get(at);
            final Map<FileKind, List<File>> part = new EnumMap<FileKind, List<File>>(FileKind.class);
            CommunityDock.background(() -> {
                FileKind.Fit f = fit(kinds, in);
                if (f != FileKind.Fit.OK) part.putAll(good(kinds, in));
                return f;
            }, f -> {
                fits.put(in, f);
                if (!part.isEmpty()) some.put(in, part);
                if (!touched && !chosen) {
                    int best = -1, most = -1;
                    for (int i = 0; i <= at; i++) if (score(model.get(i)) > most) most = score(model.get(best = i));
                    if (best >= 0 && list.getSelectedIndex() != best) {
                        pick(best);
                        list.ensureIndexIsVisible(best);
                    }
                }
                list.repaint();
                about();
                check(at + 1, chosen);
            }, e -> {
                fits.put(in, FileKind.Fit.OK);
                about();
                check(at + 1, chosen);
            });
        }

        /** Скільки файлів піде в збірку; 0: лише ризикнути з іншою версією гри, -1: ніяк. */
        private int score(Instance in) {
            FileKind.Fit f = fits.get(in);
            return f == FileKind.Fit.OK ? Integer.MAX_VALUE : some.containsKey(in) ? count(some.get(in)) : f != null && f.can() ? 0 : -1;
        }

        private void about() {
            Instance in = list.getSelectedValue();
            FileKind.Fit f = in == null ? null : fits.get(in);
            Map<FileKind, List<File>> part = some.get(in);
            go.setEnabled(f != null && (f.can() || part != null));
            String text = f == null ? tr("community.schem.checking") : f == FileKind.Fit.OK ? tr("drop.ok")
                    : tr("drop.fit." + f.name().toLowerCase(java.util.Locale.ROOT), LaunchBar.titleOf(in));
            if (f == FileKind.Fit.VANILLA && !kinds.containsKey(FileKind.MOD)) text = tr("drop.fit.vanillaShader");
            if (part != null) text = tr("drop.fit.some", count(part), count(kinds), rest(kinds, part));
            if (text.equals(note.getText())) return;
            note.setText(text);
            DockUi.refit(d);
        }

        private void run() {
            final Instance in = list.getSelectedValue();
            FileKind.Fit f = in == null ? null : fits.get(in);
            Map<FileKind, List<File>> part = some.get(in);
            if (f == null || !f.can() && part == null || Fetch.refuse(in)) return;
            closed = true;
            d.dispose();
            put(in, part != null ? part : kinds);
        }
    }

    /** Скопіювати в збірку і сказати, що вийшло; клік по сповіщенню відкриває вкладку. */
    private static void put(final Instance in, final Map<FileKind, List<File>> kinds) {
        final FileKind first = kinds.keySet().iterator().next();
        CommunityDock.background(() -> {
            int[] n = new int[2];
            for (Map.Entry<FileKind, List<File>> e : kinds.entrySet()) for (File f : e.getValue()) n[copy(e.getKey(), f, in) ? 0 : 1]++;
            return n;
        }, n -> {
            if (UiHooks.showInstance != null) UiHooks.showInstance.accept(null);
            String title = n[0] == 0 ? tr("drop.already") : n[1] == 0 ? tr("manage.added", n[0]) : tr("manage.addedSkipped", n[0], n[1]);
            String text = LaunchBar.titleOf(in) + (RunningGame.any() && n[0] > 0 ? ". " + tr("drop.nextStart") : "");
            Toasts.done(first == FileKind.SHADER ? FunIcon.Kind.SUN : FunIcon.Kind.BOX, title, text, () -> {
                if (UiHooks.managePage != null) UiHooks.managePage.open(in, page(first));
            });
        }, e -> {
            log.log(Level.WARNING, "Cannot add the dropped file", e);
            com.skcraft.launcher.swing.SwingHelper.showErrorDialog(CommunityDock.mainWindow(), tr("drop.failed"), tr("errorTitle"), e);
        });
    }

    static int page(FileKind k) {
        return k == FileKind.MOD ? InstanceManageDialog.MODS : k == FileKind.SHADER ? InstanceManageDialog.SHADERS : InstanceManageDialog.RESOURCEPACKS;
    }

    /**
     * false: такий файл там уже є. Мод, який у збірці вже є іншої версії: стара версія вимикається (лежить поруч як
     * {@code .disabled}), бо з двома гра не запуститься.
     */
    static boolean copy(FileKind kind, File f, Instance in) throws IOException {
        File dir = kind.dir(in);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        File to = new File(dir, f.getName());
        if (to.exists() || new File(dir, f.getName() + InstanceMods.DISABLED).exists()) return false;
        List<File> old = new ArrayList<File>();
        String id = kind == FileKind.MOD ? ModInfo.of(f).id : null;
        if (id != null) for (File x : InstanceMods.enabledFiles(dir)) if (id.equals(ModInfo.of(x).id)) old.add(x);
        if (f.isDirectory()) FriendPlayDialog.copyTree(f.toPath(), to.toPath());
        else Files.copy(f.toPath(), to.toPath());
        for (File x : old) {
            File off = new File(dir, x.getName() + InstanceMods.DISABLED);
            log.info("Dropped mod " + f.getName() + " replaces " + x.getName() + " in " + in.getName());
            if (off.exists() || !x.renameTo(off)) {
                Files.delete(to.toPath()); // гра тримає старий файл: дві версії разом гру не запустять
                throw new IOException(tr("drop.busyFile", x.getName()));
            }
        }
        return true;
    }

    /** Збірка: іконка, назва, версія; тьмяна, якщо файл їй не підходить. */
    private static final class Row extends JComponent implements ListCellRenderer<Instance> {
        static final int H = 58;
        private static final int ICON = 36, GAP = 6;
        int hot = -1;
        private final Map<Instance, FileKind.Fit> fits;
        private final Map<Instance, ?> some;
        private Instance in;
        private boolean on, over;

        Row(Map<Instance, FileKind.Fit> fits, Map<Instance, ?> some) {
            this.fits = fits;
            this.some = some;
        }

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
            int w = getWidth(), h = getHeight() - GAP;
            g.setColor(on ? DockUi.alpha(p.accent, 60) : DockUi.alpha(Color.WHITE, over ? 30 : 14));
            g.fillRoundRect(0, 0, w, h, 18, 18);
            if (on) com.gummer.launcher.look.Edge.pill(g, 0, 0, w, h, 18, null, p.accent, 1.6);
            FileKind.Fit fit = fits.get(in);
            if (fit != null && !fit.can() && !some.containsKey(in)) g.setComposite(AlphaComposite.SrcOver.derive(0.5f));
            Icon face = LaunchBar.iconOf(in);
            (face == null ? new FunIcon(FunIcon.Kind.BOX, ICON) : LaunchBar.sized(face, ICON)).paintIcon(this, g, 12, (h - ICON) / 2);
            Font f = UIManager.getFont("Label.font");
            int x = 12 + ICON + 12, room = w - 14 - x;
            g.setFont(Fonts.derive(f, Font.BOLD, 14.5f));
            g.setColor(p.text);
            g.drawString(HubView.cut(LaunchBar.titleOf(in), g.getFontMetrics(), room), x, h / 2 - 2);
            g.setFont(Fonts.derive(f, Font.PLAIN, 12f));
            g.setColor(p.text3);
            String[] l = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
            g.drawString(HubView.cut(HubView.version(l == null || l.length == 0 ? "" : l[0], ModrinthBrowse.gameVersionOf(in)), g.getFontMetrics(), room), x, h / 2 + 15);
            g.dispose();
        }
    }
}
