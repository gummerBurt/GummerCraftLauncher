/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.formdev.flatlaf.ui.FlatOptionPaneUI;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.plaf.ComponentUI;
import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;

/**
 * 22.12.2026 (гаммер: «Легасі-вікна треба поперероблячти, вибиваються тепер дико»): стандартні вікна Java (питання,
 * помилка, повідомлення, вибір, введення тексту) викликаються з понад 200 місць. Замість правки кожного виклику вигляд
 * один на всіх: скло чи тло поточного вигляду, велика назва, свій значок, текст з переносом, однакові кнопки.
 */
public final class DialogSkin extends FlatOptionPaneUI {

    private static final int TEXT_W = 420;

    private final JLabel heading = LookUi.title("", 17f);
    /** Скло саме ставиться: події від заміни вмісту вікна не рахуються. */
    private boolean dressing;
    private HierarchyListener watch;

    /** Викликає Swing через UIManager. */
    public static ComponentUI createUI(JComponent c) {
        return new DialogSkin();
    }

    /** Один раз після встановлення LaF. */
    public static void install() {
        UIManager.put("OptionPaneUI", DialogSkin.class.getName());
        UIManager.put(DialogSkin.class.getName(), DialogSkin.class); // клас з нашого завантажувача, без пошуку за назвою
        com.gummer.launcher.ui.UiHooks.ring = (g, w, h, arc, line, width) -> Edge.pill(g, 0, 0, w, h, arc, null, line, width);
        com.gummer.launcher.ui.UiHooks.dialogSkin = d -> {
            LookUi.decorate(d, d.getOwner());
            // Esc закриває так само, як хрестик; вікно ходу роботи ні: випадкове натискання перервало б встановлення
            if (!(d instanceof com.skcraft.launcher.dialog.ProgressDialog)) d.getRootPane().registerKeyboardAction(
                    e -> d.dispatchEvent(new java.awt.event.WindowEvent(d, java.awt.event.WindowEvent.WINDOW_CLOSING)),
                    KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        };
    }

    @Override
    protected void installListeners() {
        super.installListeners();
        watch = e -> {
            Window w = SwingUtilities.getWindowAncestor(optionPane);
            if (!(w instanceof JDialog)) return;
            if ((e.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0) name((JDialog) w);
            // перед першим кадром: вікно вже має розмір і місце, але ще не намальоване
            // 22.12.2026 (гаммер: «Встановити інтерфейс дуже сильно лагає ... залагав весь лаунчер»): decorate міняє вміст вікна,
            // і старий вміст, коли його виймають, сам шле цю подію ще раз. Без dressing це йшло по колу до переповнення стека,
            // з новим розмитим знімком усього вікна на кожному колі (5,6 с)
            if (!dressing && (e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && w.isShowing()
                    && !(((JDialog) w).getContentPane() instanceof Backdrop)) {
                dressing = true;
                try {
                    LookUi.decorate((JDialog) w, w.getOwner());
                } finally {
                    dressing = false;
                }
                w.revalidate();
            }
        };
        optionPane.addHierarchyListener(watch);
    }

    @Override
    protected void uninstallListeners() {
        if (watch != null) optionPane.removeHierarchyListener(watch);
        watch = null;
        super.uninstallListeners();
    }

    private void name(JDialog d) {
        String t = d.getTitle();
        Object m = optionPane.getMessage();
        boolean on = t != null && !t.trim().isEmpty() && !t.equals(m);
        heading.setText(on ? t : "");
        heading.setVisible(on);
    }

    @Override
    protected Container createMessageArea() {
        Container body = super.createMessageArea();
        JPanel p = new JPanel(Mig.of("insets 6 6 4 6, gap 16 6, fillx, hidemode 3", "[][grow,fill]", "[][]"));
        p.setOpaque(false);
        p.setAlignmentX(Component.CENTER_ALIGNMENT); // MigLayout каже BoxLayout «ліворуч», і текст з'їжджав праворуч від середини
        Icon icon = getIcon();
        if (icon != null) p.add(new JLabel(icon), "spany 2, aligny top");
        heading.setVisible(!heading.getText().isEmpty());
        p.add(heading, "wrap, wmin 0");
        p.add(body, "wmin 0" + (icon == null ? ", spanx" : ""));
        flush(body);
        return p;
    }

    /** Swing лишає перед текстом місце під свій значок, а він уже стоїть ліворуч: текст має починатись під назвою. */
    private static void flush(Container c) {
        for (Component x : c.getComponents()) {
            if ("OptionPane.separator".equals(x.getName())) x.setPreferredSize(new Dimension(0, 1));
            else if (x instanceof JPanel) flush((JPanel) x);
        }
    }

    /** Значок стоїть у {@link #createMessageArea} ліворуч від назви і тексту. */
    @Override
    protected void addIcon(Container top) {
    }

    @Override
    protected Icon getIconForType(int type) {
        switch (type) {
            case JOptionPane.ERROR_MESSAGE:
                return new Mark(new Color(0xE5534B), '!');
            case JOptionPane.WARNING_MESSAGE:
                return new Mark(new Color(0xE8A317), '!');
            case JOptionPane.INFORMATION_MESSAGE:
                return new Mark(new Color(0x3B8FE0), 'i');
            case JOptionPane.QUESTION_MESSAGE:
                return new Mark(LookTheme.palette().accent, '?');
            default:
                return null;
        }
    }

    /**
     * 23.12.2026: текст з переносом у MigLayout всередині JOptionPane завжди давав NPE «xTotal is null», і вікно мовчки не
     * відкривалось. Так не працювали схожі теми перед зверненням (і саме звернення) та прив'язка ліцензії старим паролем.
     */
    private static boolean wraps(Container c) {
        for (Component x : c.getComponents()) {
            if (c.getLayout() instanceof MigLayout && (x instanceof JTextArea || x instanceof JEditorPane)) return true;
            if (x instanceof JPanel && wraps((JPanel) x)) return true;
        }
        return false;
    }

    /** Звичайний текст: абзаци з переносом за шириною, а не один довгий рядок на пів екрана. */
    @Override
    protected void addMessageComponents(Container box, GridBagConstraints cons, Object msg, int max, boolean made) {
        if (msg instanceof JComponent && !((JComponent) msg).isPreferredSizeSet() && wraps((JComponent) msg)) LookUi.freeze((JComponent) msg);
        if (msg instanceof String && !((String) msg).trim().toLowerCase(java.util.Locale.ROOT).startsWith("<html")) {
            String s = ((String) msg).trim();
            if (s.isEmpty()) return;
            JTextArea t = LookUi.body(s, false);
            t.setFont(t.getFont().deriveFont(13.5f));
            t.setForeground(LookTheme.palette().text2);
            FontMetrics fm = t.getFontMetrics(t.getFont());
            int w = 0;
            for (String line : s.split("\n")) w = Math.max(w, fm.stringWidth(line) + 4);
            w = Math.max(240, Math.min(TEXT_W, w));
            t.setSize(w, Short.MAX_VALUE);
            t.setPreferredSize(new Dimension(w, t.getPreferredSize().height));
            super.addMessageComponents(box, cons, t, max, true);
            return;
        }
        super.addMessageComponents(box, cons, msg, max, made);
    }

    @Override
    protected void addButtonComponents(Container box, Object[] buttons, int initial) {
        super.addButtonComponents(box, buttons, initial);
        for (Component c : box.getComponents()) {
            if (!(c instanceof JButton)) continue;
            JButton b = (JButton) c;
            b.setMargin(new Insets(7, 18, 7, 18));
            b.setFont(Fonts.derive(b.getFont(), Font.BOLD, 13f));
        }
    }

    /** Круглий значок: кольорове коло зі знаком, намальований фігурами (рівний на будь-якому масштабі). */
    static final class Mark implements Icon {
        private static final int S = 40;
        private final Color c;
        private final char kind;

        Mark(Color c, char kind) {
            this.c = c;
            this.kind = kind;
        }

        @Override
        public void paintIcon(Component on, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.translate(x, y);
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 46));
            g.fill(new Ellipse2D.Double(0, 0, S, S));
            g.setColor(c);
            g.fill(new Ellipse2D.Double(5, 5, S - 10, S - 10));
            g.setColor(Color.WHITE);
            if (kind == '?') {
                Path2D q = new Path2D.Double();
                q.moveTo(15.6, 16.6);
                q.curveTo(15.6, 10.6, 24.4, 10.6, 24.4, 16.6);
                q.curveTo(24.4, 19.6, 20, 19.8, 20, 23.2);
                g.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(q);
                g.fill(new Ellipse2D.Double(18.2, 26, 3.6, 3.6));
            } else if (kind == 'i') {
                g.fill(new Ellipse2D.Double(18.1, 11.2, 3.8, 3.8));
                g.fill(new RoundRectangle2D.Double(18.5, 17.4, 3, 11.4, 3, 3));
            } else {
                g.fill(new RoundRectangle2D.Double(18.4, 11.2, 3.2, 11.8, 3.2, 3.2));
                g.fill(new Ellipse2D.Double(18.1, 25.4, 3.8, 3.8));
            }
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return S;
        }

        @Override
        public int getIconHeight() {
            return S;
        }
    }
}
