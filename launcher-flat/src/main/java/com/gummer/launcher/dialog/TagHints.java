/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.util.Fonts;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.*;
import java.util.List;

/**
 * 29.12.2026: підказки до {@code #} у полі чату: місця лаунчера ({@link Places}), які стануть посиланнями. Стрілки, Enter або
 * Tab вставляють, Esc ховає. Список стоїть над полем у шарі вікна, фокус лишається в полі.
 */
final class TagHints {
    private static final int ROW = 34, MOST = 6;

    private final JTextArea in;
    private final JComponent under;
    private final DefaultListModel<String[]> model = new DefaultListModel<String[]>();
    private final JList<String[]> list = new JList<String[]>(model);
    /** Де починається решітка, до якої підказки. */
    private int from = -1;
    private boolean quiet;

    /** {@code under}: поле разом з рамкою, над ним стоятиме список. */
    static void install(JTextArea in, JComponent under) {
        new TagHints(in, under);
    }

    private TagHints(JTextArea in, JComponent under) {
        this.in = in;
        this.under = under;
        list.setFocusable(false);
        list.setFixedCellHeight(ROW);
        list.setCellRenderer(new Cell());
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i >= 0) list.setSelectedIndex(i);
            }

            @Override
            public void mousePressed(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i >= 0) put(model.get(i)[0]);
            }
        };
        list.addMouseListener(m);
        list.addMouseMotionListener(m);
        in.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                later();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                later();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        in.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (list.getParent() == null || e.isControlDown() || e.isAltDown()) return;
                int k = e.getKeyCode(), n = model.size();
                if (k == KeyEvent.VK_DOWN || k == KeyEvent.VK_UP) {
                    list.setSelectedIndex(Math.floorMod(list.getSelectedIndex() + (k == KeyEvent.VK_DOWN ? 1 : -1), n));
                } else if ((k == KeyEvent.VK_ENTER || k == KeyEvent.VK_TAB) && !e.isShiftDown() && list.getSelectedValue() != null) {
                    // тег уже набрано повністю: Enter надсилає повідомлення, як завжди
                    if (k == KeyEvent.VK_ENTER && list.getSelectedValue()[0].equals("#" + typed())) {
                        hide();
                        return;
                    }
                    put(list.getSelectedValue()[0]);
                } else if (k == KeyEvent.VK_ESCAPE) hide();
                else return;
                e.consume();
            }
        });
        in.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                hide();
            }
        });
        in.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && !in.isShowing()) hide();
        });
    }

    private void later() {
        if (!quiet) SwingUtilities.invokeLater(this::look);
    }

    /** Набране після решітки до курсора. */
    private String typed() {
        int to = in.getCaretPosition();
        return from < 0 || from >= to ? "" : in.getText().substring(from + 1, to);
    }

    /** Місце решітки, до якої дописують, або -1. */
    static int hash(String text, int caret) {
        int i = Math.min(caret, text.length()) - 1;
        while (i >= 0 && (Character.isLetterOrDigit(text.charAt(i)) || text.charAt(i) == '-')) i--;
        if (i < 0 || text.charAt(i) != '#') return -1;
        return i == 0 || Character.isWhitespace(text.charAt(i - 1)) || text.charAt(i - 1) == '(' ? i : -1;
    }

    private void look() {
        from = in.isFocusOwner() ? hash(in.getText(), in.getCaretPosition()) : -1;
        List<String[]> found = from < 0 ? null : Places.hints(typed(), MOST);
        if (found == null || found.isEmpty()) {
            hide();
            return;
        }
        model.clear();
        for (String[] f : found) model.addElement(f);
        list.setSelectedIndex(0);
        JRootPane root = SwingUtilities.getRootPane(in);
        if (root == null || !in.isShowing()) return;
        LookTheme.Palette p = LookTheme.palette();
        list.setBackground(p.surface);
        list.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(p.line), BorderFactory.createEmptyBorder(4, 4, 4, 4)));
        JLayeredPane over = root.getLayeredPane();
        Point a = SwingUtilities.convertPoint(under, 0, 0, over);
        int w = Math.max(220, Math.min(420, under.getWidth())), h = model.size() * ROW + 10;
        Rectangle was = list.getParent() == null ? null : list.getBounds();
        if (was == null) over.add(list, JLayeredPane.POPUP_LAYER);
        list.setBounds(Math.max(4, Math.min(a.x, over.getWidth() - w - 4)), Math.max(4, a.y - h - 4), w, h);
        list.doLayout();
        list.repaint();
        if (was != null) over.repaint(was.x, was.y, was.width, was.height);
    }

    private void put(String tag) {
        int to = in.getCaretPosition(), at = from;
        hide();
        if (at < 0 || at > to) return;
        quiet = true;
        try {
            boolean space = to >= in.getText().length() || !Character.isWhitespace(in.getText().charAt(to));
            in.replaceRange(tag + (space ? " " : ""), at, to);
        } finally {
            quiet = false;
        }
        in.requestFocusInWindow();
    }

    private void hide() {
        Container over = list.getParent();
        if (over == null) return;
        Rectangle r = list.getBounds();
        over.remove(list);
        over.repaint(r.x, r.y, r.width, r.height);
    }

    private static final class Cell extends JComponent implements ListCellRenderer<String[]> {
        private String[] v;
        private boolean on;

        @Override
        public Component getListCellRendererComponent(JList<? extends String[]> l, String[] value, int index, boolean selected, boolean focus) {
            v = value;
            on = selected;
            return this;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight();
            if (on) {
                g.setColor(p.surface3);
                g.fillRoundRect(0, 1, w, h - 2, 12, 12);
            }
            Font f = UIManager.getFont("Label.font"), bold = Fonts.derive(f, Font.BOLD, 13f), small = f.deriveFont(12f);
            FontMetrics b = g.getFontMetrics(bold), s = g.getFontMetrics(small);
            int y = (h - b.getHeight()) / 2 + b.getAscent();
            g.setFont(bold);
            g.setColor(p.accentText);
            g.drawString(v[0], 10, y);
            int x = 10 + b.stringWidth(v[0]) + 14;
            g.setFont(small);
            g.setColor(p.text2);
            String t = BottomBar.clip(v[1], s, Math.max(0, w - x - 10));
            g.drawString(t, w - 10 - s.stringWidth(t), y);
            g.dispose();
        }
    }
}
