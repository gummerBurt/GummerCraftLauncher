/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.Edge;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.NativeFileDialog;
import com.gummer.launcher.util.IdlePool;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.function.IntConsumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 24.12.2026 (гаммер: «чи можемо ми додати якусь мінімальну малювалку по скіну гравця зі збереженням, відкатом та
 * застосуванням?»): фігурка, яку крутять мишею, і пензель прямо по ній. Чернетка пишеться на диск після кожного руху, тож
 * закрите вікно нічого не губить; у гру скін іде лише кнопкою «Застосувати».
 */
final class SkinPaint {

    /** Готовий скін. */
    interface Done {
        void run(byte[] png, boolean slim);
    }

    private enum Tool {BRUSH, ERASER, FILL, PICK}

    private static final int FIG_W = 440, FIG_H = 500, SIDE = 296;
    private static final int[] BASIC = {0xFFFFFF, 0xC3C8CF, 0x7F8792, 0x3C434D, 0x15181C, 0x6B3F22, 0xA8693A, 0xE8C4A0, 0xF7DFC4, 0xE23B3B, 0xF28C28, 0xF7D038,
            0x5DBB46, 0x1F7A3A, 0x35C2C9, 0x2D7FE0, 0x1E3A8A, 0x7B3FE4, 0xC23BD1, 0xF27BB5};
    private static final ExecutorService DISK = IdlePool.of(1, r -> {
        Thread t = new Thread(r, "skin-drafts");
        t.setDaemon(true);
        return t;
    });

    private final JDialog d;
    private final File baseDir;
    private final Drafts drafts;
    private final int[] mine;
    private final boolean mineSlim;
    private final Done done;
    private final SkinCanvas canvas;
    private final Figure figure = new Figure();
    private final Colors colors = new Colors();
    private final Swatches used = new Swatches(20);
    private final JTextArea note = KidUi.text(" ", 12.5f, true);
    private final JButton undo = new IconButton(Glyph.UNDO, tr("skinPaint.undo")), redo = new IconButton(Glyph.REDO, tr("skinPaint.redo"));
    private final JButton apply = LookUi.primary(new JButton(tr("skinPaint.apply")));
    private final JToggleButton body = new Pill(tr("skinPaint.layerBody")), over = new Pill(tr("skinPaint.layerOver"));
    private final JToggleButton classic = new Pill(tr("serverAccount.armsClassic")), slim = new Pill(tr("serverAccount.armsSlim"));
    private final JCheckBox mirror = new JCheckBox(tr("skinPaint.mirror")), grid = new JCheckBox(tr("skinPaint.grid"), true);
    private final JToggleButton[] tools = new JToggleButton[Tool.values().length];
    private Tool tool = Tool.BRUSH;
    private int size = 1;
    private boolean applied;

    /**
     * @param where для якого сервера скін (назва чернетки)
     * @param skin  з чого почати: свій скін чи скін з каталогу; null: чистий аркуш
     * @param fresh почати саме з {@code skin}, а не з чернетки
     */
    static void open(Window owner, File baseDir, String where, String title, int[] skin, boolean slim, boolean fresh, Done done) {
        if (DockUi.raise(tr("skinPaint.title"))) return; // недомальоване не губиться
        new SkinPaint(owner, baseDir, new Drafts(baseDir, where), title, skin, slim, fresh, done);
    }

    /** Чернетка застосована: більше не потрібна. */
    static void forget(File baseDir, String where) {
        final Drafts dr = new Drafts(baseDir, where);
        DISK.execute(dr::drop);
    }

    private SkinPaint(Window owner, File baseDir, Drafts drafts, String title, int[] skin, boolean skinSlim, boolean fresh, Done done) {
        this.baseDir = baseDir;
        this.drafts = drafts;
        this.done = done;
        mine = skin == null ? SkinCanvas.blank() : skin;
        mineSlim = skin != null && skinSlim;
        Drafts.Draft old = drafts.read();
        if (old != null && Arrays.equals(old.px, mine)) old = null;
        final boolean draft = old != null && !fresh, kept = old != null && fresh;
        // чернетка і скін, з якого почато, сусідні кроки: «Скасувати» веде від чернетки до скіна або від нового скіна до чернетки
        canvas = kept ? new SkinCanvas(old.px, old.slim) : new SkinCanvas(mine, mineSlim);
        if (kept) canvas.replace(mine, mineSlim);
        if (draft) canvas.replace(old.px, old.slim);
        d = DockUi.beside(owner, tr("skinPaint.title")); // 29.12.2026: малюють довго, чат поруч працює
        JPanel root = new JPanel(Mig.of("insets 18 20 16 20, gap 18 12, wrap 2", "[" + FIG_W + "!,fill][" + SIDE + "!,fill]", "[][grow,fill][]"));
        root.add(DockUi.head(FunIcon.Kind.PALETTE, tr("skinPaint.title"), tr("skinPaint.sub", title), FIG_W + SIDE + 18), "span 2");
        root.add(left(), "grow, h 330:" + (FIG_H + 48) + ":");
        root.add(right(), "aligny top");
        root.add(foot(), "span 2, growx");

        keys();
        select(Tool.BRUSH);
        layer(false);
        arms();
        if (draft) say(tr("skinPaint.draft"));
        else if (kept) say(tr("skinPaint.kept"));
        else say(tr(skin == null ? "skinPaint.blankNote" : "skinPaint.hint"));
        refresh();
        final Timer save = new Timer(700, e -> store());
        save.setRepeats(false);
        saver = save;
        d.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                save.stop();
                if (!applied && changed()) store();
            }
        });
        DockUi.show(d, root, owner);
    }

    private final Timer saver;

    // ------------------------------------------------------------------ розкладка

    private JPanel left() {
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, gap 0 8", "[grow,fill]", "[grow,fill][]"));
        p.setOpaque(false);
        p.add(figure);
        JPanel r = new JPanel(Mig.of("insets 0, gap 5 0, fillx", "[][]push[][][][]", "[32!]"));
        r.setOpaque(false);
        r.add(undo, "w 38!, h 32!");
        r.add(redo, "w 38!, h 32!");
        r.add(turn(tr("skinPaint.front"), 0), "h 32!");
        r.add(turn(tr("skinPaint.back"), Math.PI), "h 32!");
        r.add(turn(tr("skinPaint.right"), Math.PI / 2), "h 32!");
        r.add(turn(tr("skinPaint.left"), -Math.PI / 2), "h 32!");
        p.add(r);
        undo.addActionListener(e -> step(true));
        redo.addActionListener(e -> step(false));
        return p;
    }

    private JButton turn(String text, final double yaw) {
        JButton b = LookUi.secondary(new JButton(text));
        b.addActionListener(e -> figure.face(yaw, 0));
        return b;
    }

    private JPanel right() {
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, gap 0 7, hidemode 3", "[" + SIDE + "!,fill]", ""));
        p.setOpaque(false);
        String[] names = {tr("skinPaint.brush"), tr("skinPaint.eraser"), tr("skinPaint.fill"), tr("skinPaint.pick")};
        Glyph[] icons = {Glyph.BRUSH, Glyph.ERASER, Glyph.FILL, Glyph.PICK};
        JPanel t = row("gap 6 0", "[grow,fill,sg t][grow,fill,sg t][grow,fill,sg t][grow,fill,sg t]");
        ButtonGroup g = new ButtonGroup();
        for (final Tool x : Tool.values()) {
            JToggleButton b = new ToolButton(icons[x.ordinal()], names[x.ordinal()]);
            tools[x.ordinal()] = b;
            g.add(b);
            b.addActionListener(e -> select(x));
            t.add(b, "h 56!");
        }
        com.gummer.launcher.look.GroupKeys.install(g);
        p.add(t);

        JPanel s = row("gap 6 0", "[grow][][][]");
        s.add(label(tr("skinPaint.size")), "growx");
        ButtonGroup sg = new ButtonGroup();
        for (int i = 1; i <= 3; i++) {
            final int n = i;
            JToggleButton b = new Pill(String.valueOf(i));
            b.getAccessibleContext().setAccessibleName(tr("skinPaint.size") + " " + i);
            b.setSelected(i == 1);
            sg.add(b);
            b.addActionListener(e -> size = n);
            s.add(b, "w 40!, h 28!");
        }
        com.gummer.launcher.look.GroupKeys.install(sg);
        p.add(s);

        p.add(pair(tr("skinPaint.layer"), body, over));
        p.add(pair(tr("skinPaint.arms"), classic, slim));
        body.addActionListener(e -> layer(false));
        over.addActionListener(e -> layer(true));
        classic.addActionListener(e -> setArms(false));
        slim.addActionListener(e -> setArms(true));

        JPanel c = row("gap 10 0", "[][]push[]");
        for (JCheckBox b : new JCheckBox[]{mirror, grid}) {
            b.setOpaque(false);
            c.add(b);
        }
        mirror.setToolTipText(tr("skinPaint.mirrorTip"));
        grid.addActionListener(e -> {
            figure.look.grid = grid.isSelected();
            figure.changed();
        });
        c.add(new Parts());
        p.add(c);

        p.add(colors, "h 126!, gaptop 2");
        p.add(new Swatches(BASIC));
        p.add(label(tr("skinPaint.used")), "gaptop 2");
        p.add(used);
        p.add(DockUi.fixed(note, SIDE), "gaptop 2, h 36!");
        return p;
    }

    private JPanel foot() {
        JPanel p = row("gap 8 0", "[][][]push[][]");
        final JButton from = LookUi.secondary(new JButton(tr("skinPaint.from")));
        from.addActionListener(e -> {
            JPopupMenu m = DockUi.menu();
            if (Emoji.again(m, from)) return;
            DockUi.item(m, FunIcon.Kind.BACK, tr("skinPaint.fromMine"), () -> start(mine, mineSlim));
            DockUi.item(m, FunIcon.Kind.PENCIL, tr("skinPaint.fromBlank"), () -> start(SkinCanvas.blank(), false));
            DockUi.item(m, FunIcon.Kind.FOLDER, tr("skinPaint.fromFile"), this::openFile);
            m.show(from, 0, -m.getPreferredSize().height - 4);
        });
        // 27.12.2026 (гаммер: «Пряма кнопка "скачати" намальований в малювалці скін, питали вже про це»): вона вже була, але
        // звалась «Зберегти PNG», і гравці її не впізнавали
        JButton save = KidUi.iconButton(LookUi.secondary(new JButton(tr("skin.download"))), FunIcon.Kind.DOWNLOAD);
        save.setToolTipText(tr("skinPaint.saveTip"));
        JButton keep = KidUi.iconButton(LookUi.secondary(new JButton(tr("mySkins.to"))), FunIcon.Kind.FOLDER);
        keep.setToolTipText(tr("skinPaint.keepTip"));
        keep.addActionListener(e -> keep(true));
        save.addActionListener(e -> saveFile());
        JButton close = LookUi.secondary(new JButton(tr("skinPaint.close")));
        close.setToolTipText(tr("skinPaint.closeTip"));
        close.addActionListener(e -> d.dispose());
        apply.addActionListener(e -> apply());
        p.add(from, "h 36!");
        p.add(save, "h 36!");
        p.add(keep, "h 36!");
        p.add(close, "h 36!");
        p.add(apply, "h 36!");
        return p;
    }

    private static JPanel row(String gaps, String cols) {
        JPanel p = new JPanel(Mig.of("insets 0, fillx, " + gaps, cols, "[]"));
        p.setOpaque(false);
        return p;
    }

    private static JPanel pair(String name, JToggleButton a, JToggleButton b) {
        JPanel p = row("gap 6 0", "[grow][][]");
        ButtonGroup g = new ButtonGroup();
        g.add(a);
        g.add(b);
        com.gummer.launcher.look.GroupKeys.install(g);
        p.add(label(name), "growx");
        p.add(a, "h 28!");
        p.add(b, "h 28!");
        return p;
    }

    private static JLabel label(String s) {
        return DockUi.plain(s, 13f, false, LookTheme.palette().text2);
    }

    // ------------------------------------------------------------------ дії

    private void keys() {
        JRootPane r = d.getRootPane();
        r.registerKeyboardAction(e -> step(true), KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK), JComponent.WHEN_IN_FOCUSED_WINDOW);
        r.registerKeyboardAction(e -> step(false), KeyStroke.getKeyStroke(KeyEvent.VK_Y, InputEvent.CTRL_DOWN_MASK), JComponent.WHEN_IN_FOCUSED_WINDOW);
        r.registerKeyboardAction(e -> step(false), KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    private void say(String s) {
        note.setText(s);
    }

    private void select(Tool t) {
        tool = t;
        tools[t.ordinal()].setSelected(true);
    }

    private void layer(boolean top) {
        (top ? over : body).setSelected(true);
        figure.look.over = figure.look.paintOver = top;
        figure.look.grid = grid.isSelected();
        figure.changed();
    }

    private void arms() {
        (canvas.slim ? slim : classic).setSelected(true);
    }

    private void setArms(boolean s) {
        canvas.arms(s);
        refresh();
        touch();
    }

    private void step(boolean back) {
        if (back ? !canvas.canUndo() : !canvas.canRedo()) return;
        if (back) canvas.undo();
        else canvas.redo();
        arms();
        refresh();
        touch();
    }

    private void start(int[] px, boolean s) {
        canvas.replace(px, s);
        arms();
        refresh();
        touch();
    }

    /** Після зміни пікселів: фігурка, кнопки, кольори скіна. */
    private void refresh() {
        figure.skin(canvas.px, canvas.slim);
        undo.setEnabled(canvas.canUndo());
        redo.setEnabled(canvas.canRedo());
        apply.setEnabled(changed());
        used.set(canvas.colors(20));
    }

    private boolean changed() {
        return canvas.slim != mineSlim || !Arrays.equals(canvas.px, mine);
    }

    private void touch() {
        if (saver != null) saver.restart();
    }

    private void store() {
        final int[] px = canvas.px.clone();
        final boolean s = canvas.slim, same = !changed();
        DISK.execute(() -> {
            if (same) drafts.drop();
            else drafts.write(px, s);
        });
    }

    private void openFile() {
        File f = new NativeFileDialog(d).filter(tr("serverAccount.pngFilter"), "png").openFile();
        if (f == null) return;
        int[] px = null;
        try {
            if (f.length() <= 1 << 20) px = SkinModel.pixels(ImageIO.read(f));
        } catch (IOException | RuntimeException e) {
            // не картинка: текст нижче
        }
        if (px == null) say(tr("skinPaint.badFile"));
        else start(px, SkinRender.looksSlim(SkinModel.image(px)));
    }

    private void saveFile() {
        try {
            String f = SkinWear.save(d, png(canvas.px), "my-skin.png");
            if (f == null) return;
            keep(false);
            say(tr("serverAccount.skinSaved", f));
        } catch (IOException e) {
            say(tr("serverAccount.skinSaveFailed", String.valueOf(e.getMessage())));
        }
    }

    /** Готовий малюнок у «Мої скіни»: кнопкою, а ще сам собою зі «Скачати» і «Застосувати», якщо щось намальовано. */
    private void keep(final boolean tell) {
        if (!tell && !changed()) return;
        final int[] px = canvas.px.clone();
        final boolean s = canvas.slim;
        CommunityDock.background(() -> MySkins.add(baseDir, px, s), fresh -> {
            if (tell && d.isDisplayable()) say(tr("mySkins.added"));
        }, ex -> {
            java.util.logging.Logger.getLogger(SkinPaint.class.getName()).log(java.util.logging.Level.WARNING, "Skin not kept", ex);
            if (tell && d.isDisplayable()) say(tr("serverAccount.skinSaveFailed", String.valueOf(ex.getMessage())));
        });
    }

    private void apply() {
        try {
            byte[] png = png(canvas.px);
            keep(false);
            store(); // доки сервер не прийняв скін, чернетка лишається
            applied = true;
            d.dispose();
            done.run(png, canvas.slim);
        } catch (IOException e) {
            say(tr("serverAccount.skinSaveFailed", String.valueOf(e.getMessage())));
        }
    }

    /** PNG для гри: тіло завжди непрозоре, як його і покаже гра. */
    static byte[] png(int[] px) throws IOException {
        int[] p = px.clone();
        for (SkinModel.Face f : SkinModel.faces(true)) {
            if (f.over) continue;
            for (int y = f.y; y < f.y + f.h; y++) for (int x = f.x; x < f.x + f.w; x++) p[y * SkinModel.S + x] |= 0xFF000000;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(SkinModel.image(p), "png", out)) throw new IOException("no PNG writer");
        return out.toByteArray();
    }

    // ------------------------------------------------------------------ чернетка на диску

    /** Одна чернетка на сервер: {@code skin-drafts/<сервер>.png} або {@code <сервер>-slim.png}. */
    static final class Drafts {
        static final class Draft {
            final int[] px;
            final boolean slim;

            Draft(int[] px, boolean slim) {
                this.px = px;
                this.slim = slim;
            }
        }

        private final File classic, slim;

        Drafts(File baseDir, String where) {
            File dir = new File(baseDir, "skin-drafts");
            classic = new File(dir, where + ".png");
            slim = new File(dir, where + "-slim.png");
        }

        Draft read() {
            File f = slim.isFile() && slim.lastModified() >= classic.lastModified() ? slim : classic;
            if (!f.isFile()) return null;
            try {
                int[] px = SkinModel.pixels(ImageIO.read(f));
                return px == null ? null : new Draft(px, f == slim);
            } catch (IOException | RuntimeException e) {
                return null;
            }
        }

        void write(int[] px, boolean s) {
            File f = s ? slim : classic, tmp = new File(f.getPath() + ".tmp");
            try {
                Files.createDirectories(f.getParentFile().toPath());
                ImageIO.write(SkinModel.image(px), "png", tmp);
                Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists((s ? classic : slim).toPath());
            } catch (IOException e) {
                java.util.logging.Logger.getLogger(SkinPaint.class.getName()).log(java.util.logging.Level.WARNING, "Skin draft not saved", e);
            }
        }

        void drop() {
            try {
                Files.deleteIfExists(classic.toPath());
                Files.deleteIfExists(slim.toPath());
            } catch (IOException e) {
                // залишиться чернетка: нічого страшного
            }
        }
    }

    // ------------------------------------------------------------------ фігурка з пензлем

    private final class Figure extends SkinFigure {
        private boolean drawing;
        private Point last;

        Figure() {
            super(FIG_W, FIG_H, 4);
            getAccessibleContext().setAccessibleName(tr("skinPaint.title"));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            Edge.pill(g, 0, 0, getWidth(), getHeight(), 18, p.surface, p.line);
            g.clip(new java.awt.geom.RoundRectangle2D.Double(1, 1, getWidth() - 2, getHeight() - 2, 18, 18));
            super.paintComponent(g);
            g.dispose();
        }

        @Override
        boolean down(MouseEvent e) {
            if (!SwingUtilities.isLeftMouseButton(e)) return false;
            int i = pick(e.getPoint());
            if (i < 0) return false;
            if (tool == Tool.PICK || e.isAltDown()) {
                colors.set(color(i));
                if (tool == Tool.PICK) select(Tool.BRUSH);
                return true;
            }
            canvas.begin();
            drawing = true;
            last = e.getPoint();
            dab(i);
            if (tool == Tool.FILL) up(e);
            return true;
        }

        /** Колір, який видно в цьому місці: під прозорим верхнім шаром це колір тіла. */
        private int color(int i) {
            SkinModel.Face f = SkinModel.faceOf(i, canvas.slim);
            if (f != null && f.over && canvas.px[i] >>> 24 < 26) {
                for (SkinModel.Face b : SkinModel.faces(canvas.slim)) {
                    if (!b.over && b.part == f.part && b.side == f.side) return canvas.px[(b.y + i / SkinModel.S - f.y) * SkinModel.S + b.x + i % SkinModel.S - f.x];
                }
            }
            return canvas.px[i];
        }

        private void dab(int i) {
            boolean m = mirror.isSelected();
            if (tool == Tool.ERASER) canvas.erase(i, size, m);
            else if (tool == Tool.FILL) canvas.fill(i, m, 0xFF000000 | colors.rgb());
            else canvas.paint(i, size, m, 0xFF000000 | colors.rgb());
            changed();
        }

        @Override
        void drag(MouseEvent e) {
            if (!drawing) return;
            // швидкий рух: проміжні точки, щоб лінія була суцільна
            Point a = last, b = e.getPoint();
            int n = Math.max(1, (int) Math.ceil(a.distance(b) / 3));
            int was = -1;
            for (int k = 1; k <= n; k++) {
                int i = pick(new Point(a.x + (b.x - a.x) * k / n, a.y + (b.y - a.y) * k / n));
                if (i >= 0 && i != was) dab(i);
                was = i;
            }
            last = b;
            over(e);
        }

        @Override
        void up(MouseEvent e) {
            if (!drawing) return;
            drawing = false;
            canvas.end();
            refresh();
            touch();
        }

        @Override
        void over(MouseEvent e) {
            int i = e == null ? -1 : pick(e.getPoint());
            boolean[] hot = null;
            if (i >= 0) {
                hot = new boolean[SkinModel.N];
                int n = tool == Tool.FILL || tool == Tool.PICK ? 1 : size;
                for (int k : canvas.brush(i, n, mirror.isSelected() && tool != Tool.PICK)) hot[k] = true;
            }
            setCursor(Cursor.getPredefinedCursor(i >= 0 ? Cursor.CROSSHAIR_CURSOR : Cursor.HAND_CURSOR));
            if (Arrays.equals(hot, look.hot)) return;
            look.hot = hot;
            changed();
        }
    }

    // ------------------------------------------------------------------ колір

    /** Квадрат «насиченість і яскравість», смуга відтінків, зразок і код кольору. */
    private static final class Colors extends JPanel {
        private float h = .58f, s = .8f, b = .88f;
        private final JTextField hex = AccountUi.field(new JTextField(), null);
        private boolean quiet;
        private final JComponent box = new JComponent() {
            private BufferedImage img;
            private float hue = -1;

            @Override
            protected void paintComponent(Graphics g0) {
                int w = getWidth(), t = getHeight();
                if (w < 2 || t < 2) return;
                if (img == null || img.getWidth() != w || img.getHeight() != t || hue != h) {
                    img = new BufferedImage(w, t, BufferedImage.TYPE_INT_RGB);
                    for (int y = 0; y < t; y++) for (int x = 0; x < w; x++) img.setRGB(x, y, Color.HSBtoRGB(h, x / (w - 1f), 1 - y / (t - 1f)));
                    hue = h;
                }
                Graphics2D g = DockUi.smooth(g0);
                g.setClip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, t, 10, 10));
                g.drawImage(img, 0, 0, null);
                ring(g, s * (w - 1), (1 - b) * (t - 1));
                g.dispose();
            }
        };
        private final JComponent strip = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = DockUi.smooth(g0);
                int w = getWidth(), t = getHeight();
                g.setClip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, t, 10, 10));
                Color[] c = new Color[7];
                for (int i = 0; i < 7; i++) c[i] = Color.getHSBColor(i / 6f, .95f, .95f);
                g.setPaint(new LinearGradientPaint(0, 0, 0, Math.max(1, t), new float[]{0, 1 / 6f, 2 / 6f, 3 / 6f, 4 / 6f, 5 / 6f, 1}, c));
                g.fillRect(0, 0, w, t);
                ring(g, w / 2.0, h * (t - 1));
                g.dispose();
            }
        };
        private final JComponent now = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = DockUi.smooth(g0);
                Edge.pill(g, 0, 0, getWidth(), getHeight(), 12, new Color(rgb()), LookTheme.palette().text3);
                g.dispose();
            }
        };

        Colors() {
            super(Mig.of("insets 0, gap 8 8", "[grow,fill][20!,fill][78!,fill]", "[grow,fill][34!]"));
            setOpaque(false);
            add(box, "spany 2");
            add(strip, "spany 2");
            add(now, "wrap");
            add(hex);
            box.getAccessibleContext();
            hex.getAccessibleContext().setAccessibleName(tr("skinPaint.hex"));
            hex.setFont(hex.getFont().deriveFont(12.5f));
            hex.putClientProperty("FlatLaf.style", "margin: 4,6,4,6");
            drag(box, (x, y) -> {
                s = x;
                b = 1 - y;
            });
            drag(strip, (x, y) -> h = Math.min(.9999f, y));
            hex.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override
                public void insertUpdate(javax.swing.event.DocumentEvent e) {
                    typed();
                }

                @Override
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                    typed();
                }

                @Override
                public void changedUpdate(javax.swing.event.DocumentEvent e) {
                }
            });
            fresh(true);
        }

        private interface At {
            void set(float x, float y);
        }

        private void drag(final JComponent c, final At at) {
            c.setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    mouseDragged(e);
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    at.set(Math.max(0, Math.min(1, e.getX() / (c.getWidth() - 1f))), Math.max(0, Math.min(1, e.getY() / (c.getHeight() - 1f))));
                    fresh(true);
                }
            };
            c.addMouseListener(m);
            c.addMouseMotionListener(m);
        }

        private static void ring(Graphics2D g, double x, double y) {
            java.awt.geom.Ellipse2D e = new java.awt.geom.Ellipse2D.Double(x - 6, y - 6, 12, 12);
            g.setStroke(new BasicStroke(3.4f));
            g.setColor(new Color(0, 0, 0, 170));
            g.draw(e);
            g.setStroke(new BasicStroke(1.8f));
            g.setColor(Color.WHITE);
            g.draw(e);
        }

        private void typed() {
            if (quiet) return;
            String t = hex.getText().trim().replace("#", "");
            if (!t.matches("[0-9a-fA-F]{6}")) return;
            take(Integer.parseInt(t, 16));
            fresh(false);
        }

        private void take(int rgb) {
            float[] v = Color.RGBtoHSB(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, null);
            if (v[1] > 0 && v[2] > 0) h = v[0]; // у сірого відтінку немає: смуга лишається, де була
            s = v[1];
            b = v[2];
        }

        void set(int rgb) {
            take(rgb);
            fresh(true);
        }

        int rgb() {
            return Color.HSBtoRGB(h, s, b) & 0xFFFFFF;
        }

        private void fresh(boolean text) {
            if (text) {
                quiet = true;
                hex.setText(String.format("#%06X", rgb()));
                quiet = false;
            }
            repaint();
        }
    }

    /** Ряди кольорів, по десять. */
    private final class Swatches extends JComponent {
        private static final int COLS = 10, H = 24;
        private int[] list;
        private final int room;
        private int over = -1;

        Swatches(int room) {
            this(new int[0], room);
        }

        Swatches(int[] list) {
            this(list, list.length);
        }

        private Swatches(int[] list, int room) {
            this.list = list;
            this.room = room;
            setPreferredSize(new Dimension(SIDE, (room + COLS - 1) / COLS * (H + 5) - 5));
            setToolTipText("");
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    int i = at(e.getPoint());
                    if (i < 0) return;
                    colors.set(Swatches.this.list[i]);
                    if (tool == Tool.ERASER || tool == Tool.PICK) SkinPaint.this.select(Tool.BRUSH);
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    hover(at(e.getPoint()));
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover(-1);
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        private void hover(int i) {
            if (over == i) return;
            over = i;
            setCursor(Cursor.getPredefinedCursor(i < 0 ? Cursor.DEFAULT_CURSOR : Cursor.HAND_CURSOR));
            repaint();
        }

        void set(List<Integer> l) {
            int[] n = new int[Math.min(room, l.size())];
            for (int i = 0; i < n.length; i++) n[i] = l.get(i);
            if (Arrays.equals(n, list)) return;
            list = n;
            repaint();
        }

        private Rectangle cell(int i) {
            double w = (getWidth() + 5) / (double) COLS;
            int x = (int) Math.round(i % COLS * w);
            return new Rectangle(x, i / COLS * (H + 5), (int) Math.round((i % COLS + 1) * w) - 5 - x, H);
        }

        private int at(Point p) {
            for (int i = 0; i < list.length; i++) if (cell(i).contains(p)) return i;
            return -1;
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            int i = at(e.getPoint());
            return i < 0 ? null : String.format("#%06X", list[i]);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            for (int i = 0; i < list.length; i++) {
                Rectangle r = cell(i);
                Edge.pill(g, r.x, r.y, r.width, r.height, 8, new Color(list[i]), i == over ? p.text : p.line, i == over ? 2 : 1);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ частини тіла

    /** Маленька фігурка: клік ховає частину тіла, щоб дістатись до сусідньої (між ногами, під рукою). */
    private final class Parts extends JComponent {
        private final Rectangle[] r = {new Rectangle(7, 0, 12, 10), new Rectangle(7, 11, 12, 14), new Rectangle(0, 11, 6, 14), new Rectangle(20, 11, 6, 14),
                new Rectangle(7, 26, 5, 14), new Rectangle(14, 26, 5, 14)};

        Parts() {
            setPreferredSize(new Dimension(28, 42));
            setToolTipText(tr("skinPaint.partsTip"));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    for (int i = 0; i < r.length; i++) {
                        if (!r[i].contains(e.getX() - 1, e.getY() - 1)) continue;
                        figure.look.off[i] = !figure.look.off[i];
                        figure.changed();
                        repaint();
                        return;
                    }
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            for (int i = 0; i < r.length; i++) {
                boolean off = figure.look.off[i];
                Edge.pill(g, r[i].x + 1, r[i].y + 1, r[i].width, r[i].height, 3, off ? p.surface : p.text2, off ? p.text3 : p.text2);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ кнопки

    /** Обране серед кількох: коротка кнопка-перемикач. */
    static final class Pill extends JToggleButton {
        Pill(String text) {
            super(text);
            CommunityDock.flatten(this);
            setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
            setFont(Fonts.derive(getFont(), Font.BOLD, 12.5f));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            boolean on = isSelected(), hot = getModel().isRollover();
            Edge.pill(g, 0, 0, getWidth(), getHeight(), getHeight(), on ? p.text : hot ? p.surface3 : p.surface2, isFocusOwner() ? p.accentText : on ? p.text : p.line,
                    isFocusOwner() ? 2 : 1);
            g.setFont(getFont());
            g.setColor(on ? p.bg : p.text2);
            FontMetrics fm = g.getFontMetrics();
            g.drawString(getText(), (getWidth() - fm.stringWidth(getText())) / 2, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
            g.dispose();
        }
    }

    private static final class ToolButton extends JToggleButton {
        private final Glyph glyph;

        ToolButton(Glyph glyph, String text) {
            super(text);
            this.glyph = glyph;
            CommunityDock.flatten(this);
            setBorder(BorderFactory.createEmptyBorder());
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            boolean on = isSelected(), hot = getModel().isRollover();
            Edge.pill(g, 0, 0, getWidth(), getHeight(), 14, on || hot ? p.surface3 : p.surface2, on || isFocusOwner() ? p.accentText : p.line, on || isFocusOwner() ? 2 : 1);
            glyph.paint(g, getWidth() / 2.0 - 10, 8, on ? p.text : p.text2);
            g.setFont(Fonts.derive(UIManager.getFont("Label.font"), on ? Font.BOLD : Font.PLAIN, 11.5f));
            g.setColor(on ? p.text : p.text2);
            FontMetrics fm = g.getFontMetrics();
            String s = HubView.cut(getText(), fm, getWidth() - 6);
            g.drawString(s, (getWidth() - fm.stringWidth(s)) / 2, getHeight() - 9);
            g.dispose();
        }
    }

    private static final class IconButton extends JButton {
        private final Glyph glyph;

        IconButton(Glyph glyph, String tip) {
            this.glyph = glyph;
            CommunityDock.flatten(this);
            setBorder(BorderFactory.createEmptyBorder());
            setToolTipText(tip);
            getAccessibleContext().setAccessibleName(tip);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            Edge.pill(g, 0, 0, getWidth(), getHeight(), 12, isEnabled() && getModel().isRollover() ? p.surface3 : p.surface2, isFocusOwner() ? p.accentText : p.line, isFocusOwner() ? 2 : 1);
            glyph.paint(g, getWidth() / 2.0 - 10, getHeight() / 2.0 - 10, isEnabled() ? p.text : DockUi.alpha(p.text3, 110));
            g.dispose();
        }
    }

    /** Значки інструментів, поле 20x20. */
    private enum Glyph {
        BRUSH, ERASER, FILL, PICK, UNDO, REDO;

        void paint(Graphics2D g0, double x, double y, Color c) {
            Graphics2D g = (Graphics2D) g0.create();
            g.translate(x, y);
            g.setColor(c);
            g.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            Path2D p = new Path2D.Double();
            switch (this) {
                case BRUSH:
                    line(p, 4, 16, 5, 12, 14, 3, 17, 6, 8, 15);
                    p.closePath();
                    g.draw(p);
                    g.draw(new java.awt.geom.Line2D.Double(11.5, 5.5, 14.5, 8.5));
                    break;
                case ERASER:
                    line(p, 3, 12, 11, 4, 17, 10, 11, 16, 7, 16);
                    p.closePath();
                    g.draw(p);
                    g.draw(new java.awt.geom.Line2D.Double(7, 8, 13, 14));
                    break;
                case FILL:
                    line(p, 9, 3, 16, 10, 9, 17, 2, 10);
                    p.closePath();
                    g.draw(p);
                    Path2D low = new Path2D.Double();
                    line(low, 2, 10, 16, 10, 9, 17);
                    low.closePath();
                    g.fill(low);
                    g.fill(new java.awt.geom.Ellipse2D.Double(16, 13, 3.4, 4.6));
                    break;
                case PICK:
                    line(p, 3, 17, 4, 13, 11, 6, 14, 9, 7, 16);
                    p.closePath();
                    g.draw(p);
                    g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(new java.awt.geom.Line2D.Double(13.6, 6.4, 15.6, 4.4));
                    break;
                default:
                    if (this == REDO) g.transform(new AffineTransform(-1, 0, 0, 1, 20, 0));
                    line(p, 7, 4, 3, 8, 7, 12);
                    g.draw(p);
                    Path2D tail = new Path2D.Double();
                    tail.moveTo(3, 8);
                    tail.lineTo(12, 8);
                    tail.curveTo(19, 8, 19, 16.5, 12, 16.5);
                    tail.lineTo(8, 16.5);
                    g.draw(tail);
            }
            g.dispose();
        }

        private static void line(Path2D p, double... xy) {
            p.moveTo(xy[0], xy[1]);
            for (int i = 2; i < xy.length; i += 2) p.lineTo(xy[i], xy[i + 1]);
        }
    }
}
