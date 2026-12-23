/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.Edge;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер: «Зроби одну підказку, оверлейчик, де буде написано інтерактивно, який розділ за що відповідає»,
 * «не перевантажуй»): вікно темнішає, смуга розділів залишається яскравою, а поруч картка про розділ, на який наведено
 * мишу. Показується один раз, відкрити знову можна з «Головної». Тексти ті самі, що в підказках смуги.
 */
final class SectionTour extends JComponent {

    /** Уже бачили ({@link LauncherPrefs}). */
    static final String SEEN = "tip.sectionsSeen";
    private static final int W = 330, ARROW = 10;
    private static SectionTour now;

    private final CommunityDock dock;
    private final JLayeredPane layers;
    private final JPanel card = new JPanel(new MigLayout("insets 16 18 14 18, gap 12 0, wrap 2", "[][0:0:,grow,fill]", "[]8[]12[]"));
    private final JLabel icon = new JLabel(), title = LookUi.title(" ", 17f);
    private final JTextArea text = KidUi.text(" ", 13.5f, false);
    private int at;
    private Rectangle bubble = new Rectangle();
    private final ComponentAdapter resize = new ComponentAdapter() {
        @Override
        public void componentResized(ComponentEvent e) {
            place();
        }
    };
    private final KeyEventDispatcher esc = e -> {
        if (e.getID() != KeyEvent.KEY_PRESSED || e.getKeyCode() != KeyEvent.VK_ESCAPE) return false;
        close();
        return true;
    };

    static boolean showing() {
        return now != null;
    }

    /** Один раз: коли смуга на екрані, вікно активне і немає іншої підказки. */
    static void once() {
        if (LauncherPrefs.getBoolean(SEEN, false)) return;
        final int[] calm = {0};
        final Timer t = new Timer(500, null);
        t.addActionListener(e -> {
            if (LauncherPrefs.getBoolean(SEEN, false) || now != null) {
                t.stop();
                return;
            }
            Window w = CommunityDock.mainWindow();
            CommunityDock d = CommunityDock.main();
            boolean ok = d != null && w != null && w.isActive() && d.strip().isShowing() && CoachMark.idle() && MenuSelectionManager.defaultManager().getSelectedPath().length == 0;
            calm[0] = ok ? calm[0] + 1 : 0;
            if (calm[0] < 5) return;
            t.stop();
            open();
        });
        t.start();
    }

    static void open() {
        CommunityDock d = CommunityDock.main();
        if (now != null || d == null || !d.strip().isShowing()) return;
        now = new SectionTour(d);
    }

    private SectionTour(CommunityDock dock) {
        this.dock = dock;
        this.layers = SwingUtilities.getRootPane(dock.strip()).getLayeredPane();
        LauncherPrefs.set(SEEN, true);
        setLayout(null);
        card.setOpaque(false);
        card.add(icon);
        card.add(title, "wmin 0");
        card.add(text, "span 2, wmin 0, growx");
        JPanel foot = new JPanel(new MigLayout("insets 0, fillx, gap 10 0", "[0:0:,grow,fill][]", ""));
        foot.setOpaque(false);
        foot.add(DockUi.plain(tr("tour.hint"), 12f, false, LookTheme.palette().text3), "wmin 0");
        JButton ok = LookUi.primary(new JButton(tr("tour.ok")));
        ok.addActionListener(e -> close());
        foot.add(ok, "h 34!");
        card.add(foot, "span 2, growx");
        add(card);
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int i = hit(e.getPoint());
                setCursor(Cursor.getPredefinedCursor(i >= 0 ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                if (i >= 0) pick(i);
            }

            @Override
            public void mousePressed(MouseEvent e) {
                int i = hit(e.getPoint());
                if (i >= 0) pick(i); // повз смугу і картку клік нічого не робить: закриває кнопка або Esc
            }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        layers.add(this, JLayeredPane.MODAL_LAYER);
        layers.addComponentListener(resize);
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(esc);
        pick(0);
        place();
    }

    private void close() {
        if (now != this) return;
        now = null;
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(esc);
        layers.removeComponentListener(resize);
        layers.remove(this);
        layers.repaint();
    }

    /** Кнопка розділу {@code i} у наших координатах. */
    private Rectangle cell(int i) {
        return SwingUtilities.convertRectangle(dock.strip(), dock.sectionCell(i), this);
    }

    private int hit(Point p) {
        for (int i = 0; i < dock.sections().size(); i++) if (cell(i).contains(p)) return i;
        return -1;
    }

    private void pick(int i) {
        List<CommunityDock.Section> all = dock.sections();
        if (i >= all.size()) return;
        at = i;
        CommunityDock.Section s = all.get(i);
        icon.setIcon(new FunIcon(s.icon, 30));
        title.setText(tr(s.key("name")));
        text.setText(tr(s.key("tip")));
        place();
    }

    private void place() {
        if (now != null && now != this) return;
        // смуга з кнопками вікна залишається доступною
        Container all = SwingUtilities.getRootPane(layers).getContentPane();
        setBounds(SwingUtilities.convertRectangle(all.getParent(), all.getBounds(), layers));
        if (!dock.strip().isShowing()) return;
        DockUi.fixed(text, W - 36);
        int h = card.getPreferredSize().height;
        Rectangle c = cell(at);
        int y = Math.max(12, Math.min(c.y + c.height / 2 - h / 2, getHeight() - h - 12));
        bubble = new Rectangle(c.x - W - ARROW - 8, y, W, h);
        card.setBounds(bubble);
        card.doLayout();
        revalidate();
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = DockUi.smooth(g0);
        LookTheme.Palette p = LookTheme.palette();
        Rectangle c = cell(at), strip = SwingUtilities.convertRectangle(dock.strip(), new Rectangle(0, 0, dock.strip().getWidth(), dock.strip().getHeight()), this);
        Area dim = new Area(new Rectangle(0, 0, getWidth(), getHeight()));
        dim.subtract(new Area(strip));
        g.setColor(new Color(0, 0, 0, 150));
        g.fill(dim);
        Edge.pill(g, c.x + 4, c.y + 2, c.width - 8, c.height - 4, 16, null, CoachMark.RING, 2.0);
        Path2D.Double a = new Path2D.Double();
        int ay = Math.max(bubble.y + 20, Math.min(c.y + c.height / 2, bubble.y + bubble.height - 20));
        a.moveTo(bubble.x + bubble.width - 2, ay - ARROW);
        a.lineTo(bubble.x + bubble.width + ARROW, ay);
        a.lineTo(bubble.x + bubble.width - 2, ay + ARROW);
        a.closePath();
        Area b = new Area(new RoundRectangle2D.Double(bubble.x, bubble.y, bubble.width, bubble.height, 20, 20));
        b.add(new Area(a));
        g.setColor(new Color(p.bg.getRGB()));
        g.fill(b);
        g.setStroke(new BasicStroke(1.5f));
        g.setColor(CoachMark.RING);
        g.draw(b);
        g.dispose();
    }
}
