/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.SkinCatalog;
import com.gummer.launcher.look.Edge;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.SearchFocus;
import com.gummer.launcher.look.WrapRow;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.swing.NativeFileDialog;
import com.gummer.launcher.util.IdlePool;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 24.12.2026 (гаммер: «додати каталог скінів в "скіни"», «залиши повний каталог, але з можливістю адміну приховувати деякі
 * скіни»): сітка скінів відкритої галереї MineSkin ({@link SkinCatalog}), праворуч обраний скін, який можна покрутити,
 * вдягнути, домалювати чи зберегти. Сторінка додається вже з картинками: порожніх плиток немає.
 *
 * <p>Модератору на плитці під мишею видно хрестик: один клік ховає скін від усіх (ще працює Delete), і обирається
 * наступний, тож прибирати можна підряд.</p>
 *
 * <p>Те саме вікно без пошуку і категорій це «Історія скінів» ({@link #history}): останні скіни самого гравця, усі разом, і
 * (27.12.2026) «Мої скіни» ({@link #gallery}, {@link MySkins}): намальоване на цьому ПК, з «Поділитися» і «Видалити».</p>
 */
final class SkinCatalogWindow {

    /** Що зробити з обраним. */
    interface Use {
        void wear(SkinCatalog.Item item, byte[] png, boolean slim);

        void edit(int[] px, boolean slim);

        /** false: лише обрати, без «Домалювати». */
        default boolean canEdit() {
            return true;
        }
    }

    private static final int COLS = 6, TW = 88, TH = 152, GAP = 8, SIDE = 236, GRID_W = COLS * (TW + GAP) - GAP + 16;
    private static final ExecutorService PICS = IdlePool.of(12, r -> {
        Thread t = new Thread(r, "skin-catalog");
        t.setDaemon(true);
        return t;
    });

    interface Forget {
        List<SkinCatalog.Past> run(String tex) throws IOException;
    }

    private static final class Cell {
        final SkinCatalog.Item item;
        final byte[] png;
        final boolean slim;
        final BufferedImage front;
        /** Те саме на вигляд з іншого файла: у сітці стоїть раз, а ховається разом з цим. */
        final List<SkinCatalog.Item> twins = new ArrayList<SkinCatalog.Item>();
        /** Історія: коли він був на гравцеві; у каталозі null. */
        final SkinCatalog.Past past;
        /** «Мої скіни»: файл на цьому ПК; інакше null. */
        final MySkins.Skin own;
        boolean hidden;

        Cell(SkinCatalog.Item item, byte[] png, int[] px, SkinCatalog.Past past) {
            this(item, png, px, past, null);
        }

        Cell(MySkins.Skin s) {
            this(new SkinCatalog.Item("", "", false), s.png, s.px, null, s);
        }

        private Cell(SkinCatalog.Item item, byte[] png, int[] px, SkinCatalog.Past past, MySkins.Skin own) {
            this.item = item;
            this.png = png;
            this.past = past;
            this.own = own;
            BufferedImage img = SkinModel.image(px);
            slim = own != null ? own.slim : past != null ? past.slim : SkinRender.looksSlim(img);
            front = SkinRender.front(img, slim, 1);
            hidden = item.hidden;
        }

        private int look() {
            int h = Arrays.hashCode(front.getRGB(0, 0, front.getWidth(), front.getHeight(), null, 0, front.getWidth()));
            return hidden ? ~h : h;
        }

        int[] px() {
            return pixels(png);
        }
    }

    private final JDialog d;
    private final Use use;
    /** Звідки взяти історію; null: це каталог. */
    private final Callable<List<SkinCatalog.Past>> past;
    /** Прибрати з історії скін (null: всі, окрім теперішнього) і повернути, що лишилось. */
    private final Forget forget;
    /** «Мої скіни»: тека лаунчера; null: каталог чи історія. */
    private final File base;
    /** «Мої скіни» відкрито лише для вибору (публікація). */
    private final Chosen choose;
    private final JButton drop = LookUi.secondary(new JButton(tr("skinHistory.forget")));
    private final JButton dropAll = AccountUi.link(tr("skinHistory.forgetAll"));
    private final JTextField query = SearchFocus.of(AccountUi.field(new JTextField(), tr("skinCatalog.search")));
    private final JPanel cats = WrapRow.panel();
    private final Grid grid = new Grid();
    private final JScrollPane scroll;
    private final JPanel center = new JPanel(new CardLayout());
    private final JTextArea say = KidUi.text(" ", 14f, true);
    private final JButton again = LookUi.secondary(new JButton(tr("community.retry")));
    private final SkinFigure figure = new SkinFigure(SIDE, 300, 1);
    private final JButton wear = LookUi.primary(new JButton(tr("skinCatalog.wear")));
    private final JButton edit = KidUi.iconButton(LookUi.secondary(new JButton(tr("skinCatalog.edit"))), FunIcon.Kind.PENCIL);
    private final JButton save = KidUi.iconButton(LookUi.secondary(new JButton(tr("skin.download"))), FunIcon.Kind.DOWNLOAD);
    /** Історія: забрати скін у «Мої скіни»; «Мої скіни»: опублікувати його. */
    private final JButton keep = KidUi.iconButton(LookUi.secondary(new JButton(tr("mySkins.to"))), FunIcon.Kind.FOLDER);
    private final JButton share = KidUi.iconButton(LookUi.secondary(new JButton(tr("mySkins.share"))), FunIcon.Kind.ROCKET);
    /** 27.12.2026: другу чи в чат, без публікації. */
    private final JButton send = KidUi.iconButton(LookUi.secondary(new JButton(tr("send.link"))), FunIcon.Kind.SEND);
    private final JButton hide = LookUi.secondary(new JButton(tr("skinCatalog.hide")));
    private final JButton back = AccountUi.link(tr("skinCatalog.hideUndo"));
    private final JCheckBox showHidden = new JCheckBox(tr("skinCatalog.showHidden"));
    private final JLabel status = DockUi.plain(" ", 12.5f, false, LookTheme.palette().text3);
    private final Set<String> seen = new HashSet<String>();
    private final java.util.Map<Integer, Cell> looks = new java.util.HashMap<Integer, Cell>();
    private String cat = "", word = "", next = "";
    private int seq;
    private boolean busy, mod, closed;
    private Cell lastHidden;
    /** Категорії, для яких є назва; порядок і склад визначає сервер. */
    private static final List<String> CATS = Arrays.asList("girls", "boys", "anime", "fantasy", "military", "animals", "monsters", "robots", "funny", "xmas");
    private List<String> known = CATS;

    static void open(Window owner, String title, Use use) {
        new SkinCatalogWindow(owner, title, null, null, use, null, null);
    }

    interface Chosen {
        void take(int[] px, boolean slim);
    }

    /** 27.12.2026: «Мої скіни» для сервера {@code title}. */
    static void gallery(Window owner, String title, File base, Use use) {
        new SkinCatalogWindow(owner, title, null, null, use, base, null);
    }

    /** «Мої скіни», щоб обрати один. */
    static void choose(Window owner, File base, Chosen chosen) {
        new SkinCatalogWindow(owner, null, null, null, null, base, chosen);
    }

    static void history(Window owner, String title, Callable<List<SkinCatalog.Past>> past, Forget forget, Use use) {
        new SkinCatalogWindow(owner, title, past, forget, use, null, null);
    }

    private SkinCatalogWindow(Window owner, String title, Callable<List<SkinCatalog.Past>> past, Forget forget, final Use use, final File base, Chosen choose) {
        this.base = base;
        this.choose = choose;
        this.forget = forget;
        this.use = use;
        this.past = past;
        final boolean own = past != null || base != null;
        String name = tr(base != null ? "mySkins.title" : past != null ? "skinHistory.title" : "skinCatalog.title");
        grid.getAccessibleContext().setAccessibleName(name);
        d = choose != null ? DockUi.dialog(owner, name, true) : DockUi.beside(owner, name);
        JPanel root = new JPanel(Mig.of("insets 18 20 16 20, wrap 2, gap 16 10, hidemode 3", "[" + GRID_W + "!,fill][" + SIDE + "!,fill]", "[][][][grow,fill]"));
        root.add(DockUi.head(base != null ? FunIcon.Kind.SKIN : past != null ? FunIcon.Kind.CLOCK : FunIcon.Kind.PALETTE, name,
                choose != null ? tr("mySkins.chooseSub") : tr(base != null ? "mySkins.sub" : past != null ? "skinHistory.sub" : "skinCatalog.sub", title), GRID_W + SIDE + 16), "span 2");
        JPanel top = new JPanel(Mig.of("insets 0, fillx, hidemode 3, gap 16 0", "[grow,fill][]"));
        top.setOpaque(false);
        top.add(query, "h 36!");
        showHidden.setOpaque(false);
        showHidden.setVisible(false);
        showHidden.addActionListener(e -> reload());
        top.add(showHidden);
        if (!own) root.add(top, "span 2, growx");
        cats.setSize(GRID_W + SIDE + 16, 1); // ширина наперед: два ряди категорій враховуються вже в першому розкладі
        if (!own) root.add(cats, "span 2, growx, wmin 0, hmin pref");
        if (base != null) {
            JPanel bar = new JPanel(Mig.of("insets 0, gap 8 0", "[][]", "[36!]"));
            bar.setOpaque(false);
            if (choose == null) {
                JButton draw = KidUi.iconButton(LookUi.secondary(new JButton(tr("mySkins.draw"))), FunIcon.Kind.PALETTE);
                draw.addActionListener(e -> {
                    d.dispose();
                    use.edit(null, false);
                });
                bar.add(draw, "h 36!");
            }
            JButton file = KidUi.iconButton(LookUi.secondary(new JButton(tr("mySkins.file"))), FunIcon.Kind.FOLDER);
            file.addActionListener(e -> addFile());
            bar.add(file, "h 36!");
            root.add(bar, "span 2, growx");
        }

        scroll = new JScrollPane(grid, ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        SmoothWheel.attach(scroll);
        scroll.getViewport().addChangeListener(e -> more());
        center.setOpaque(false);
        center.add(new DockUi.Dots(tr("community.loading")), "wait");
        center.add(scroll, "grid");
        JPanel msg = new JPanel(Mig.of("insets 0, wrap 1, fill, hidemode 3", "[center]", "push[]12[]push"));
        msg.setOpaque(false);
        msg.add(DockUi.fixed(say, 380));
        msg.add(again, "h 34!");
        again.addActionListener(e -> reload());
        center.add(msg, "say");
        root.add(center, "h 320:500:");
        root.add(side(), "aligny top");

        query.addActionListener(e -> search());
        final Timer typed = new Timer(600, e -> search());
        typed.setRepeats(false);
        query.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                typed.restart();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                typed.restart();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
            }
        });
        d.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                closed = true;
                typed.stop();
            }
        });
        chips();
        pick(null);
        reload();
        DockUi.show(d, root, owner);
    }

    private JPanel side() {
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, gap 0 8, hidemode 3", "[" + SIDE + "!,fill]", "[grow,fill][][][][][][][][][]"));
        p.setOpaque(false);
        JPanel stage = LookUi.card("insets 6, fill", "[grow,fill]", "[grow,fill]");
        figure.getAccessibleContext().setAccessibleName(tr("skinCatalog.figure"));
        figure.setToolTipText(tr("skinCatalog.turn"));
        stage.add(figure);
        p.add(stage, "h 190:300:");
        p.add(wear, "h 38!");
        p.add(edit, "h 34!");
        p.add(save, "h 34!");
        p.add(keep, "h 34!");
        p.add(share, "h 34!");
        p.add(send, "h 34!");
        p.add(hide, "h 34!");
        p.add(drop, "h 34!");
        keep.setVisible(past != null);
        share.setVisible(base != null && choose == null);
        send.setVisible(choose == null);
        send.addActionListener(e -> {
            Cell c = grid.now;
            if (c != null) SendThing.skin(d, c.px(), c.slim);
        });
        if (use != null && !use.canEdit()) {
            wear.setText(tr("mySkins.choose"));
            edit.setVisible(false);
        }
        if (choose != null) {
            wear.setText(tr("mySkins.choose"));
            edit.setVisible(false);
            save.setVisible(false);
        }
        keep.addActionListener(e -> keep());
        share.addActionListener(e -> {
            Cell c = grid.now;
            if (c != null) SkinPublish.open(d, c.px(), c.slim, null, id -> {
                d.dispose();
                CommunityDock.openPub(id, com.gummer.launcher.account.Hub.SKIN);
            });
        });
        p.add(back, "growx 0, alignx center");
        p.add(dropAll, "growx 0, alignx center");
        drop.setVisible(false);
        dropAll.setVisible(false);
        drop.addActionListener(e -> {
            if (grid.now == null) return;
            if (base != null) {
                if (ask("mySkins.dropAsk", "mySkins.drop")) dropOwn(grid.now);
            } else if (ask("skinHistory.forgetAsk", "skinHistory.forget")) {
                drop(grid.now);
            }
        });
        dropAll.addActionListener(e -> {
            if (ask("skinHistory.forgetAllAsk", "skinHistory.forgetAll")) drop(null);
        });
        p.add(status);
        status.setHorizontalAlignment(SwingConstants.CENTER);
        hide.setVisible(false);
        back.setVisible(false);
        wear.addActionListener(e -> wear());
        edit.addActionListener(e -> {
            Cell c = grid.now;
            if (c == null) return;
            d.dispose();
            use.edit(c.px(), c.slim);
        });
        save.addActionListener(e -> save());
        hide.addActionListener(e -> {
            if (grid.now != null) hide(grid.now, !grid.now.hidden);
        });
        back.addActionListener(e -> {
            if (lastHidden != null) hide(lastHidden, false);
        });
        return p;
    }

    // ------------------------------------------------------------------ категорії і пошук

    private void chips() {
        cats.removeAll();
        ButtonGroup g = new ButtonGroup();
        List<String> all = new ArrayList<String>();
        all.add("");
        all.addAll(known);
        for (final String c : all) {
            if (!c.isEmpty() && !CATS.contains(c)) continue; // новіший сервер: категорія, якої цей лаунчер не знає
            JToggleButton b = new SkinPaint.Pill(tr("skinCatalog.cat." + (c.isEmpty() ? "new" : c)));
            b.setSelected(word.isEmpty() && c.equals(cat));
            b.addActionListener(e -> {
                cat = c;
                word = "";
                query.setText("");
                reload(true);
            });
            g.add(b);
            WrapRow.add(cats, b);
        }
        com.gummer.launcher.look.GroupKeys.install(g);
        cats.revalidate();
        cats.repaint();
    }

    private void search() {
        String w = query.getText().trim();
        if (w.equals(word) || w.length() == 1) return;
        word = w;
        if (!w.isEmpty()) cat = "";
        chips();
        reload();
    }

    private void show(String card) {
        ((CardLayout) center.getLayout()).show(center, card);
    }

    // ------------------------------------------------------------------ сторінки

    private void reload() {
        reload(false);
    }

    /** {@code clicks}: категорії клацають одну за одною; сервер питаємо лише про ту, на якій зупинились. */
    private void reload(boolean clicks) {
        seq++;
        empty = 0;
        next = "";
        seen.clear();
        looks.clear();
        busy = false;
        grid.clear();
        pick(null);
        show("wait");
        if (base != null) loadOwn(0);
        else if (past != null) loadPast();
        else if (!clicks || SkinCatalog.kept("", cat, "", showHidden.isSelected())) load("");
        else {
            final int my = seq;
            Timer t = new Timer(250, e -> {
                if (my == seq && !closed) load("");
            });
            t.setRepeats(false);
            t.start();
        }
    }

    /** Скільки сторінок поспіль не дали нічого нового. */
    private int empty;
    private static final int EMPTY_MAX = 8;

    // ------------------------------------------------------------------ «Мої скіни»

    /** {@code at}: який обрати. */
    private void loadOwn(final int at) {
        final int my = seq;
        CommunityDock.background(() -> {
            List<Cell> l = new ArrayList<Cell>();
            for (MySkins.Skin s : MySkins.list(base)) l.add(new Cell(s));
            return l;
        }, l -> {
            if (my != seq || closed) return;
            grid.clear();
            grid.add(l);
            drop.setText(tr("mySkins.drop"));
            drop.setVisible(choose == null && !l.isEmpty());
            if (l.isEmpty()) {
                pick(null);
                fail(tr(choose != null ? "mySkins.emptyChoose" : "mySkins.empty"), false);
                return;
            }
            show("grid");
            pick(l.get(Math.min(at, l.size() - 1)));
            grid.requestFocusInWindow();
        }, ex -> {
            if (my == seq && !closed) fail(CommunityDock.errorText(ex), true);
        });
    }

    private void addFile() {
        final File f = new NativeFileDialog(d).filter(tr("serverAccount.pngFilter"), "png").openFile();
        if (f == null) return;
        CommunityDock.background(() -> MySkins.addFile(base, f), r -> {
            if (closed) return;
            if (r == null) JOptionPane.showMessageDialog(d, tr("skinPaint.badFile"), tr("mySkins.title"), JOptionPane.WARNING_MESSAGE);
            else loadOwn(0);
        }, ex -> {
            if (!closed) status.setText(tr("serverAccount.skinSaveFailed", String.valueOf(ex.getMessage())));
        });
    }

    private void dropOwn(final Cell c) {
        final int at = Math.max(0, grid.cells.indexOf(c));
        CommunityDock.background(() -> MySkins.remove(c.own), gone -> {
            if (closed) return;
            if (gone) loadOwn(at);
            else status.setText(tr("mySkins.dropFailed"));
        }, ex -> {
            if (!closed) status.setText(tr("mySkins.dropFailed"));
        });
    }

    /** Скін з історії в «Мої скіни». */
    private void keep() {
        final Cell c = grid.now;
        final com.skcraft.launcher.Launcher l = BuildShare.launcher;
        if (c == null || l == null) return;
        CommunityDock.background(() -> MySkins.add(l.getBaseDir(), c.px(), c.slim), r -> {
            if (!closed) status.setText(tr("mySkins.added"));
        }, ex -> {
            if (!closed) status.setText(tr("serverAccount.skinSaveFailed", String.valueOf(ex.getMessage())));
        });
    }

    private void loadPast() {
        final int my = seq;
        CommunityDock.background(() -> cells(past.call()), l -> {
            if (my != seq || closed) return;
            grid.add(l);
            if (l.isEmpty()) {
                fail(tr("skinHistory.empty"), false);
                return;
            }
            show("grid");
            boolean can = false;
            for (Cell c : l) can |= c.past.canForget;
            drop.setVisible(can);
            dropAll.setVisible(can);
            pick(l.get(0));
            grid.requestFocusInWindow();
        }, ex -> {
            if (my == seq && !closed) fail(ServerAccountDialog.errorText(ex), true);
        });
    }

    private static List<Cell> cells(List<SkinCatalog.Past> history) throws InterruptedException, IOException {
        List<Callable<Cell>> jobs = new ArrayList<Callable<Cell>>();
        for (final SkinCatalog.Past p : history) {
            jobs.add(() -> {
                byte[] png = SkinCatalog.png(p.tex);
                int[] px = png == null ? null : pixels(png);
                return px == null ? null : new Cell(new SkinCatalog.Item("", p.tex, false), png, px, p);
            });
        }
        List<Cell> l = done(jobs);
        if (l.isEmpty() && !history.isEmpty()) throw new IOException("textures.minecraft.net"); // немає зв'язку, а не порожня історія
        return l;
    }

    /** До кінця лишилось менше двох екранів: наступна сторінка. */
    private void more() {
        Rectangle v = scroll.getViewport().getViewRect();
        if (busy || next.isEmpty() || grid.cells.isEmpty() || grid.getHeight() - v.y - v.height > v.height * 2) return;
        load(next);
    }

    private static final class Ready {
        final SkinCatalog.Page page;
        final List<Cell> cells;

        Ready(SkinCatalog.Page page, List<Cell> cells) {
            this.page = page;
            this.cells = cells;
        }
    }

    private void load(final String after) {
        busy = true;
        final int my = seq;
        final String w = word, c = w.isEmpty() ? cat : "";
        final boolean hid = showHidden.isSelected();
        CommunityDock.background(() -> ready(SkinCatalog.list(w, c, after, hid)), r -> {
            if (my != seq || closed) return;
            busy = false;
            next = r.page.next;
            mod(r.page.mod);
            if (!r.page.cats.equals(known)) {
                known = r.page.cats;
                chips();
            }
            List<Cell> fresh = new ArrayList<Cell>();
            for (Cell x : r.cells) {
                if (!seen.add(x.item.tex)) continue;
                Cell twin = looks.putIfAbsent(x.look(), x);
                if (twin == null) fresh.add(x);
                else twin.twins.add(x.item);
            }
            grid.add(fresh);
            if (!grid.cells.isEmpty()) {
                show("grid");
                if (grid.now == null) pick(grid.cells.get(0));
            }
            empty = fresh.isEmpty() ? empty + 1 : 0;
            if (empty >= EMPTY_MAX) next = ""; // далі лише повтори: не перебирати всю галерею
            if (fresh.isEmpty() && !next.isEmpty()) load(next); // самі заготовки чи вже бачене
            else if (grid.cells.isEmpty()) fail(tr("skinCatalog.empty"), false);
            else SwingUtilities.invokeLater(this::more);
        }, ex -> {
            if (my != seq || closed) return;
            busy = false;
            if (grid.cells.isEmpty()) {
                boolean unknown = ex instanceof com.gummer.launcher.account.ServerAccount.AccountException
                        && "skins_word".equals(((com.gummer.launcher.account.ServerAccount.AccountException) ex).code);
                fail(unknown ? tr("skinCatalog.word") : CommunityDock.errorText(ex), !unknown);
            } else {
                next = ""; // далі не вийшло: те, що є, лишається
                status.setText(tr("skinCatalog.noMore"));
            }
        });
    }

    private void fail(String text, boolean retry) {
        say.setText(text);
        DockUi.fixed(say, 380);
        again.setVisible(retry);
        show("say");
    }

    /** Картинки сторінки, усі разом; заготовки без тіла (лише голова чи шматок) у каталог не йдуть. */
    private static Ready ready(SkinCatalog.Page p) throws InterruptedException {
        List<Callable<Cell>> jobs = new ArrayList<Callable<Cell>>();
        for (final SkinCatalog.Item i : p.items) {
            jobs.add(() -> {
                byte[] png = SkinCatalog.png(i.tex);
                int[] px = png == null ? null : pixels(png);
                return SkinModel.whole(px) ? new Cell(i, png, px, null) : null;
            });
        }
        return new Ready(p, done(jobs));
    }

    private static List<Cell> done(List<Callable<Cell>> jobs) throws InterruptedException {
        List<Cell> l = new ArrayList<Cell>();
        for (Future<Cell> f : PICS.invokeAll(jobs)) {
            try {
                Cell c = f.get();
                if (c != null) l.add(c);
            } catch (ExecutionException e) {
                // одна зіпсована картинка сторінці не заважає
            }
        }
        return l;
    }

    static int[] pixels(byte[] png) {
        try {
            return SkinModel.pixels(ImageIO.read(new ByteArrayInputStream(png)));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ обраний

    private void pick(Cell c) {
        Cell was = grid.now;
        grid.now = c;
        grid.touch(was);
        grid.touch(c);
        for (JButton b : new JButton[]{wear, edit, save, hide, keep, share}) b.setEnabled(c != null);
        hide.setText(tr(c != null && c.hidden ? "skinCatalog.unhide" : "skinCatalog.hide"));
        figure.skin(c == null ? null : c.px(), c != null && c.slim);
        boolean on = c != null && c.past != null && c.past.now;
        if (on) wear.setEnabled(false);
        drop.setEnabled(c != null && (c.own != null || c.past != null && c.past.canForget));
        if (c != null && c.own != null) {
            status.setText(tr("mySkins.at", new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm").format(new java.util.Date(c.own.at))));
            return;
        }
        status.setText(c == null || c.past == null ? " " : on ? tr("skinHistory.now")
                : tr("skinHistory.at", new java.text.SimpleDateFormat("dd.MM.yyyy HH:mm").format(new java.util.Date(c.past.at * 1000))));
    }

    private void wear() {
        Cell c = grid.now;
        if (c == null || !wear.isEnabled()) return;
        d.dispose();
        if (choose != null) choose.take(c.px(), c.slim);
        else use.wear(c.item, c.png, c.slim);
    }

    private void save() {
        Cell c = grid.now;
        if (c == null) return;
        try {
            String f = SkinWear.save(d, c.png, c.own != null ? c.own.file.getName() : "skin-" + c.item.tex.substring(0, 8) + ".png");
            if (f != null) status.setText(tr("skinCatalog.saved"));
        } catch (IOException e) {
            status.setText(tr("serverAccount.skinSaveFailed", String.valueOf(e.getMessage())));
        }
    }

    // ------------------------------------------------------------------ прибрати з історії

    private boolean ask(String text, String yes) {
        Object[] o = {tr(yes), tr("friends.cancel")};
        return JOptionPane.showOptionDialog(d, tr(text), tr(base != null ? "mySkins.title" : "skinHistory.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, o, o[1]) == 0;
    }

    /** {@code c} null: всі, окрім того, що зараз на гравці. */
    private void drop(final Cell c) {
        final int my = seq;
        drop.setEnabled(false);
        dropAll.setEnabled(false);
        CommunityDock.background(() -> forget.run(c == null ? null : c.past.tex), left -> {
            if (my != seq || closed) return;
            dropAll.setEnabled(true);
            Set<String> have = new HashSet<String>();
            boolean can = false;
            for (SkinCatalog.Past p : left) {
                have.add(p.tex);
                can |= p.canForget;
            }
            int at = Math.max(0, grid.cells.indexOf(grid.now));
            for (int i = grid.cells.size() - 1; i >= 0; i--) if (!have.contains(grid.cells.get(i).past.tex)) grid.take(i);
            drop.setVisible(can);
            dropAll.setVisible(can);
            pick(grid.cells.isEmpty() ? null : grid.cells.get(Math.min(at, grid.cells.size() - 1)));
            grid.repaint();
            if (grid.cells.isEmpty()) fail(tr("skinHistory.empty"), false);
            else status.setText(tr(c == null ? "skinHistory.forgotAll" : "skinHistory.forgot"));
        }, ex -> {
            if (closed) return;
            dropAll.setEnabled(true);
            pick(grid.now);
            status.setText(ServerAccountDialog.errorText(ex));
        });
    }

    // ------------------------------------------------------------------ модератор

    private void mod(boolean m) {
        if (mod == m) return;
        mod = m;
        hide.setVisible(m);
        showHidden.setVisible(m);
        d.getRootPane().revalidate();
    }

    private void hide(final Cell c, final boolean on) {
        if (!mod) return;
        final int my = seq;
        CommunityDock.background(() -> {
            SkinCatalog.hide(c.item, on);
            for (SkinCatalog.Item t : new ArrayList<SkinCatalog.Item>(c.twins)) SkinCatalog.hide(t, on);
            return null;
        }, r -> {
            c.hidden = on;
            lastHidden = on ? c : null;
            back.setVisible(on);
            if (my == seq) {
                int at = grid.cells.indexOf(c);
                if (on && !showHidden.isSelected() && at >= 0) {
                    boolean was = grid.now == c;
                    grid.take(at);
                    if (was) pick(grid.cells.isEmpty() ? null : grid.cells.get(Math.min(at, grid.cells.size() - 1)));
                    more();
                } else if (!on && at < 0) {
                    grid.insert(c);
                    pick(c);
                } else if (grid.now == c) {
                    pick(c);
                }
                grid.repaint();
            }
            status.setText(tr(on ? "skinCatalog.hidden" : "skinCatalog.shown"));
        }, ex -> status.setText(CommunityDock.errorText(ex)));
    }

    // ------------------------------------------------------------------ сітка

    /** Одне полотно на всі плитки: малюється лише видиме, тож тисячі скінів не гальмують. */
    private final class Grid extends JComponent implements Scrollable {
        final List<Cell> cells = new ArrayList<Cell>();
        Cell now;
        private int hover = -1;
        private boolean onCross;
        /** Де стояла остання прихована: «Повернути» кладе її туди ж. */
        private int hole;

        Grid() {
            setFocusable(true);
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    requestFocusInWindow();
                    int i = at(e.getPoint());
                    if (i < 0) return;
                    if (SwingUtilities.isLeftMouseButton(e) && cross(i).contains(e.getPoint()) && mod) {
                        SkinCatalogWindow.this.hide(cells.get(i), !cells.get(i).hidden);
                        return;
                    }
                    SkinCatalogWindow.this.pick(cells.get(i));
                    if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) wear();
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    int i = at(e.getPoint());
                    over(i, i >= 0 && mod && cross(i).contains(e.getPoint()));
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    over(-1, false);
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            step(KeyEvent.VK_LEFT, -1);
            step(KeyEvent.VK_RIGHT, 1);
            step(KeyEvent.VK_UP, -COLS);
            step(KeyEvent.VK_DOWN, COLS);
            registerKeyboardAction(e -> wear(), KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), WHEN_FOCUSED);
            registerKeyboardAction(e -> {
                if (now != null && now.own != null) {
                    if (drop.isVisible()) drop.doClick();
                } else if (now != null && !now.hidden) {
                    SkinCatalogWindow.this.hide(now, true);
                }
            }, KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), WHEN_FOCUSED);
            getAccessibleContext();
        }

        private void step(int key, final int by) {
            registerKeyboardAction(e -> {
                int i = cells.indexOf(now) + by;
                if (i < 0 || i >= cells.size()) return;
                SkinCatalogWindow.this.pick(cells.get(i));
                scrollRectToVisible(cell(i));
            }, KeyStroke.getKeyStroke(key, 0), WHEN_FOCUSED);
        }

        private void over(int i, boolean x) {
            if (i == hover && x == onCross) return;
            int was = hover;
            hover = i;
            onCross = x;
            setCursor(Cursor.getPredefinedCursor(i < 0 ? Cursor.DEFAULT_CURSOR : Cursor.HAND_CURSOR));
            touch(was);
            touch(i);
        }

        /** Перемалювати одну плитку: миша і вибір міняють лише дві, а не всю сітку. */
        private void touch(int i) {
            if (i >= 0 && i < cells.size()) repaint(cell(i));
        }

        void touch(Cell c) {
            if (c != null) touch(cells.indexOf(c));
        }

        void clear() {
            cells.clear();
            now = null;
            hover = -1;
            resized();
            scroll.getVerticalScrollBar().setValue(0);
        }

        void add(List<Cell> l) {
            cells.addAll(l);
            resized();
        }

        void take(int i) {
            cells.remove(i);
            hole = i;
            resized();
        }

        void insert(Cell c) {
            cells.add(Math.min(hole, cells.size()), c);
            resized();
        }

        private void resized() {
            revalidate();
            repaint();
        }

        private Rectangle cell(int i) {
            return new Rectangle(i % COLS * (TW + GAP), i / COLS * (TH + GAP), TW, TH);
        }

        private Rectangle cross(int i) {
            Rectangle r = cell(i);
            return new Rectangle(r.x + r.width - 28, r.y + 4, 24, 24);
        }

        private int at(Point p) {
            if (p.x < 0 || p.x % (TW + GAP) >= TW || p.x / (TW + GAP) >= COLS || p.y % (TH + GAP) >= TH) return -1;
            int i = p.y / (TH + GAP) * COLS + p.x / (TW + GAP);
            return i < cells.size() ? i : -1;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(COLS * (TW + GAP) - GAP, (cells.size() + COLS - 1) / COLS * (TH + GAP));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            Rectangle clip = g.getClipBounds();
            int from = Math.max(0, clip.y / (TH + GAP) * COLS), to = Math.min(cells.size(), ((clip.y + clip.height) / (TH + GAP) + 1) * COLS);
            for (int i = from; i < to; i++) {
                Cell c = cells.get(i);
                Rectangle r = cell(i);
                boolean on = c == now;
                Edge.pill(g, r.x + 1, r.y + 1, r.width - 2, r.height - 2, 14, i == hover ? p.surface3 : p.surface2, on ? p.accentText : p.line, on ? 2 : 1);
                Graphics2D f = (Graphics2D) g.create();
                f.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                if (c.hidden) f.setComposite(AlphaComposite.SrcOver.derive(.3f));
                f.drawImage(c.front, r.x + (r.width - 64) / 2, r.y + (r.height - 128) / 2, 64, 128, null);
                f.dispose();
                if (mod && (i == hover || c.hidden)) mark(g, cross(i), c.hidden, i == hover && onCross);
            }
            g.dispose();
        }

        /** Хрестик «приховати» або зелений плюс «повернути». */
        private void mark(Graphics2D g, Rectangle r, boolean hidden, boolean hot) {
            g.setColor(hidden ? LookTheme.palette().accent : hot ? new Color(0xC0392B) : new Color(0, 0, 0, 170));
            g.fillOval(r.x, r.y, r.width, r.height);
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int x = r.x + r.width / 2, y = r.y + r.height / 2;
            if (hidden) {
                g.drawLine(x - 5, y, x + 5, y);
                g.drawLine(x, y - 5, x, y + 5);
            } else {
                g.drawLine(x - 4, y - 4, x + 4, y + 4);
                g.drawLine(x - 4, y + 4, x + 4, y - 4);
            }
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return new Dimension(COLS * (TW + GAP) - GAP, 500);
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle r, int o, int dir) {
            return 40;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle r, int o, int dir) {
            return Math.max(40, r.height - TH);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() != null && getParent().getHeight() > getPreferredSize().height;
        }

        @Override
        public javax.accessibility.AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleJComponent() {
                    @Override
                    public javax.accessibility.AccessibleRole getAccessibleRole() {
                        return javax.accessibility.AccessibleRole.LIST;
                    }
                };
            }
            return accessibleContext;
        }
    }
}
