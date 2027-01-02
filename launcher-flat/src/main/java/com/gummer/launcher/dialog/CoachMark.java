package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.util.SharedLocale;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.HierarchyBoundsAdapter;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;

/**
 * 17.11.2026: підказка-виноска зі стрілкою над кнопкою «Збірка» (вирішено: «кнопку налаштування збірки варто якось
 * захайлайтити»). Поки гравець жодного разу не відкрив вікно «Керування збіркою», кнопка має зелену рамку
 * ({@link #ATTENTION}), а через півтори секунди після старту над нею з'являється ця виноска. Клік по виносці
 * відкриває вікно, хрестик лише ховає її до наступного запуску. Після першого відкриття вікна прапорець
 * {@code manageTipSeen} у конфігу, і більше нічого не показується. Без анімації: малюється один раз, на FPS не впливає.
 */
public final class CoachMark extends JComponent {
    /** Клієнтська властивість кнопки: true малює зелену рамку уваги (Btn класики і бібліотеки, HotbarSlot скла). */
    public static final String ATTENTION = "gc.attention";
    public static final Color RING = new Color(0x5C, 0xC2, 0x3F);

    private static final int W = 300, PAD = 14, ARROW = 9, ARC = 14, CLOSE = 22;
    private static CoachMark current;

    private final JComponent target;
    private final String title, text, hint;
    private final Font titleFont, textFont, hintFont;
    private List<String> lines = new ArrayList<String>();
    private boolean below;
    private int arrowX;
    private boolean overClose;

    private CoachMark(JComponent target, String title, String text, String hint) {
        this.target = target;
        this.title = title;
        this.text = text;
        this.hint = hint;
        Font base = UIManager.getFont("Label.font");
        if (base == null) base = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
        titleFont = Fonts.derive(base, Font.BOLD, 14f);
        textFont = Fonts.derive(base, Font.PLAIN, 12.5f);
        hintFont = Fonts.derive(base, Font.BOLD, 12f);
        setOpaque(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (inClose(e.getPoint())) {
                    close();
                } else {
                    Object onBody = getClientProperty("gc.onBody");
                    close();
                    if (onBody instanceof Runnable) ((Runnable) onBody).run();
                    if (CoachMark.this.target instanceof AbstractButton) ((AbstractButton) CoachMark.this.target).doClick();
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                boolean over = inClose(e.getPoint());
                if (over != overClose) {
                    overClose = over;
                    repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (overClose) {
                    overClose = false;
                    repaint();
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    /** 22.12.2026: жодної виноски на екрані (знайомство з розділами не з'являється поверх неї). */
    static boolean idle() {
        return current == null || !current.isVisible();
    }

    private static java.lang.ref.WeakReference<JComponent> manageButton = new java.lang.ref.WeakReference<JComponent>(null);

    /**
     * Зелена рамка на «Керуванні збіркою», поки вікно жодного разу не відкривали. 01.01.2027: виноски над кнопкою більше
     * немає, а новому гравцю і рамка не світиться до першої гри: спершу картка «Що далі?» ({@link AfterGame}).
     */
    public static void manageRing(Launcher launcher, JComponent button) {
        if (launcher == null || button == null) return;
        manageButton = new java.lang.ref.WeakReference<JComponent>(button);
        if (!AfterGame.waits(launcher)) ringNow(launcher);
    }

    static void ringNow(Launcher launcher) {
        JComponent b = manageButton.get();
        if (b == null || launcher.getConfig().isManageTipSeen()) return;
        b.putClientProperty(ATTENTION, Boolean.TRUE);
        b.repaint();
    }

    /** Палітра редактора інтерфейсу: виноску бачили або редактор уже відкривали (LauncherPrefs). */
    public static final String EDITOR_SEEN = "tip.editorSeen";
    /** «Нова папка» на «Робочому столі»: те саме. */
    public static final String FOLDERS_SEEN = "tip.foldersSeen";
    /** Зі скількох збірок радити папки. */
    static final int FOLDERS_FROM = 3;

    private static int builds() {
        Launcher l = BuildShare.launcher;
        if (l == null) return 0;
        int n = 0;
        synchronized (l.getInstances()) {
            for (com.skcraft.launcher.Instance i : l.getInstances().getInstances()) if (i.isInstalled()) n++;
        }
        return n;
    }

    /** Скільки разів показати виноску, на яку не клацнули, перш ніж більше не показувати. */
    private static final int TIP_SHOWS = 3;

    /**
     * 18.12.2026 (гаммер: «Хто вперше зайшов на нього після оновлення 1.46 - показати підказку "ти можеш створити папки
     * для збірок та відсортувати їх як забажаєш"»): виноска над «Нова папка» на «Робочому столі», один раз.
     */
    public static void foldersTip(final JComponent newFolder) {
        // 19.12.2026 (гаммер: «підказка на робочому столі зявляється десь за секунду після того як на нього перейти»): одразу
        // 01.01.2027: двом збіркам папки ні до чого. Рахується щоразу, бо сторінка будується раз, а збірки додаються потім
        if (newFolder.getClientProperty("gc.foldersTip") != null) return;
        newFolder.putClientProperty("gc.foldersTip", Boolean.TRUE);
        later(null, FOLDERS_SEEN, () -> newFolder.isShowing() && builds() >= FOLDERS_FROM ? newFolder : null, "folders.tip", 100);
    }

    /** Кнопку, на яку вказувала виноска, натиснули: виноску більше не показувати. */
    public static void used(String key) {
        if (!LauncherPrefs.getBoolean(key, false)) LauncherPrefs.set(key, true);
        if (current != null && key.equals(current.getClientProperty("gc.tipKey"))) current.close();
    }

    /**
     * Чекати, поки кнопка покажеться у вікні, яке зараз активне, і поки немає іншої виноски, потім waitMs (палітра 1,5 с, папки одразу) і показати.
     * Чекає до 30 хв за запуск. Показана {@link #TIP_SHOWS} рази без кліку: більше не показується.
     */
    private static void later(final RootPaneContainer frame, final String key, final java.util.function.Supplier<JComponent> target, final String lang,
                              final int waitMs) {
        if (LauncherPrefs.getBoolean(key, false)) return;
        final int[] tries = {0, 0};
        final Timer t = new Timer(100, null); // крок 100 мс: виноска через waitMs, як кнопка стала на екрані
        t.addActionListener(e -> {
            if (LauncherPrefs.getBoolean(key, false) || ++tries[0] > 18000) {
                t.stop();
                return;
            }
            JComponent b = target.get();
            Window w = b != null && b.isShowing() ? SwingUtilities.getWindowAncestor(b) : null;
            RootPaneContainer root = frame != null ? frame : w instanceof RootPaneContainer ? (RootPaneContainer) w : null;
            // 19.12.2026: виноска, схована разом зі своєю кнопкою (на «Робочому столі» немає «Налаштування збірки»), іншим
            // не заважає: раніше підказка папок у нового гравця не з'являлась зовсім, доки не пройдено «Налаштування збірки»
            boolean busy = current != null && current.isVisible() || SectionTour.showing();
            if (b == null || !b.isShowing() || !b.isVisible() || w == null || !w.isActive() || busy || root == null
                    || (frame instanceof Window && w != frame)) {
                tries[1] = 0;
                return;
            }
            if (++tries[1] * 100 < waitMs) return;
            t.stop();
            int shown = 0;
            try {
                shown = Integer.parseInt(LauncherPrefs.getString(key + ".shown", "0"));
            } catch (NumberFormatException ignored) {
            }
            LauncherPrefs.set(key + ".shown", String.valueOf(shown + 1));
            if (shown + 1 >= TIP_SHOWS) LauncherPrefs.set(key, true);
            show(root, b, SharedLocale.tr(lang + ".title"), SharedLocale.tr(lang + ".text"), SharedLocale.tr(lang + ".open"));
            if (current != null) {
                current.putClientProperty("gc.tipKey", key);
                current.putClientProperty("gc.onBody", (Runnable) () -> LauncherPrefs.set(key, true));
            }
        });
        t.start();
    }

    /** Вікно збірки відкрили: рамку і виноску прибрати назавжди. */
    public static void manageSeen(Launcher launcher, JComponent button) {
        if (button != null && button.getClientProperty(ATTENTION) != null) {
            button.putClientProperty(ATTENTION, null);
            button.repaint();
        }
        if (current != null) current.close();
        if (launcher != null && !launcher.getConfig().isManageTipSeen()) {
            launcher.getConfig().setManageTipSeen(true);
            Persistence.commitAndForget(launcher.getConfig());
        }
    }

    /** Рамка уваги для paintComponent кнопок: зелений контур з тим самим заокругленням. */
    public static void paintRing(Graphics2D g, JComponent c, int arc) {
        if (c.getClientProperty(ATTENTION) == null) return;
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            com.gummer.launcher.look.Edge.pill(g2, 0, 0, c.getWidth(), c.getHeight(), arc + 2, null, RING, 2.0);
        } finally {
            g2.dispose();
        }
    }

    private static void show(RootPaneContainer frame, JComponent target, String title, String text, String hint) {
        if (current != null) current.close();
        final JLayeredPane layers = frame.getLayeredPane();
        final CoachMark tip = new CoachMark(target, title, text, hint);
        current = tip;
        layers.add(tip, JLayeredPane.POPUP_LAYER);
        tip.place();
        final ComponentAdapter onResize = new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                tip.place();
            }

            @Override
            public void componentMoved(ComponentEvent e) {
                tip.place();
            }
        };
        layers.addComponentListener(onResize);
        target.addComponentListener(onResize);
        target.addHierarchyBoundsListener(new HierarchyBoundsAdapter() {
            @Override
            public void ancestorMoved(HierarchyEvent e) {
                tip.place();
            }

            @Override
            public void ancestorResized(HierarchyEvent e) {
                tip.place();
            }
        });
        // 17.11.2026: кнопка зникла разом з батьком (сторінка Modrinth ховає «Збірку» і «Запуск»): виноска теж ховається
        // і повертається з кнопкою (раніше лишалась висіти над сторінкою Modrinth, вказуючи в порожнечу)
        final HierarchyListener onShowing = e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) SwingUtilities.invokeLater(tip::place);
        };
        target.addHierarchyListener(onShowing);
        tip.putClientProperty("gc.cleanup", (Runnable) () -> {
            layers.removeComponentListener(onResize);
            target.removeComponentListener(onResize);
            target.removeHierarchyListener(onShowing);
        });
    }

    private void close() {
        Container parent = getParent();
        Object cleanup = getClientProperty("gc.cleanup");
        if (cleanup instanceof Runnable) ((Runnable) cleanup).run();
        if (parent != null) {
            Rectangle r = getBounds();
            parent.remove(this);
            parent.repaint(r.x, r.y, r.width, r.height);
        }
        if (current == this) current = null;
    }

    /** Над кнопкою, якщо там є місце, інакше під нею; стрілка на центр кнопки. */
    private void place() {
        Container layers = getParent();
        if (layers == null) return;
        if (!target.isShowing()) {
            setVisible(false);
            return;
        }
        FontMetrics tm = getFontMetrics(textFont);
        lines = wrap(text, tm, W - 2 * PAD);
        int h = bodyHeight() + ARROW;
        Point p = SwingUtilities.convertPoint(target.getParent(), target.getLocation(), layers);
        int cx = p.x + target.getWidth() / 2;
        int x = Math.max(8, Math.min(cx - W / 2, layers.getWidth() - W - 8));
        below = p.y - h - 2 < 8;
        int y = below ? p.y + target.getHeight() + 2 : p.y - h - 2;
        arrowX = Math.max(ARC + ARROW, Math.min(cx - x, W - ARC - ARROW));
        setBounds(x, y, W, h);
        setVisible(true);
        revalidate();
        repaint();
    }

    private int bodyHeight() {
        FontMetrics t = getFontMetrics(titleFont), b = getFontMetrics(textFont), hm = getFontMetrics(hintFont);
        return PAD + t.getHeight() + 6 + lines.size() * b.getHeight() + 8 + hm.getHeight() + PAD;
    }

    private boolean inClose(Point p) {
        int top = below ? ARROW : 0;
        return p.x >= W - CLOSE - 6 && p.y >= top + 4 && p.y <= top + CLOSE + 6;
    }

    private static List<String> wrap(String s, FontMetrics fm, int width) {
        List<String> out = new ArrayList<String>();
        StringBuilder line = new StringBuilder();
        for (String word : s.split(" ")) {
            String t = line.length() == 0 ? word : line + " " + word;
            if (fm.stringWidth(t) > width && line.length() > 0) {
                out.add(line.toString());
                line.setLength(0);
                line.append(word);
            } else {
                line.setLength(0);
                line.append(t);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            com.gummer.launcher.look.TextAA.apply(g2);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            int bh = getHeight() - ARROW;
            int top = below ? ARROW : 0;
            // бульбашка зі стрілкою одним контуром
            Path2D.Float shape = new Path2D.Float();
            shape.append(new RoundRectangle2D.Float(0.75f, top + 0.75f, W - 1.5f, bh - 1.5f, ARC, ARC), false);
            Path2D.Float arrow = new Path2D.Float();
            if (below) {
                arrow.moveTo(arrowX - ARROW, top + 1);
                arrow.lineTo(arrowX, 0.75f);
                arrow.lineTo(arrowX + ARROW, top + 1);
            } else {
                arrow.moveTo(arrowX - ARROW, bh - 1);
                arrow.lineTo(arrowX, getHeight() - 0.75f);
                arrow.lineTo(arrowX + ARROW, bh - 1);
            }
            arrow.closePath();
            java.awt.geom.Area area = new java.awt.geom.Area(shape);
            area.add(new java.awt.geom.Area(arrow));
            g2.setColor(new Color(0x1B, 0x1E, 0x22, 250));
            g2.fill(area);
            g2.setColor(RING);
            g2.setStroke(new BasicStroke(1.5f));
            g2.draw(area);

            int y = top + PAD;
            FontMetrics tm = g2.getFontMetrics(titleFont);
            g2.setFont(titleFont);
            g2.setColor(Color.WHITE);
            g2.drawString(title, PAD, y + tm.getAscent());
            y += tm.getHeight() + 6;
            FontMetrics bm = g2.getFontMetrics(textFont);
            g2.setFont(textFont);
            g2.setColor(new Color(0xC8, 0xCD, 0xD4));
            for (String l : lines) {
                g2.drawString(l, PAD, y + bm.getAscent());
                y += bm.getHeight();
            }
            y += 8;
            FontMetrics hm = g2.getFontMetrics(hintFont);
            g2.setFont(hintFont);
            g2.setColor(RING);
            g2.drawString(hint + "  →", PAD, y + hm.getAscent());

            // хрестик
            int cx = W - PAD - 5, cy = top + PAD + 5;
            g2.setColor(overClose ? Color.WHITE : new Color(0x8A, 0x90, 0x99));
            g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawLine(cx - 5, cy - 5, cx + 5, cy + 5);
            g2.drawLine(cx + 5, cy - 5, cx - 5, cy + 5);
        } finally {
            g2.dispose();
        }
    }
}
