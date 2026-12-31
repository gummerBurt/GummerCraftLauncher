/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.Edge;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.UiPlace;
import com.skcraft.launcher.Instance;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * 22.12.2026: вибір інтерфейсу мініатюрами замість випадного списку: знімок вікна з цим інтерфейсом і назва збірки під
 * ним. Вибране лежить у тому самому {@link JComboBox}, що й раніше (він лише не показується), тож форма працює з ним, як
 * завжди. Знімки готові наперед ({@link LookShots}): вибір лише показує їх і збірок у вікні не перемикає.
 */
final class LookPick extends JPanel {
    private static final int GAP = 8, NAME = 24, COLS = 3, BAR = 12;

    private final List<Tile> tiles = new ArrayList<Tile>();
    private final JPanel grid = new JPanel(null);

    /** {@code w}: ширина; {@code rows}: скільки рядів видно без прокрутки. */
    LookPick(final JComboBox<Instance> box, int w, int rows) {
        super(new BorderLayout());
        setOpaque(false);
        grid.setOpaque(false);
        int n = box.getItemCount(), cols = n < COLS ? Math.max(2, n) : COLS, lines = (n + cols - 1) / cols;
        boolean scroll = lines > rows;
        int tw = ((scroll ? w - BAR : w) - GAP * (cols - 1)) / cols, th = tw * 9 / 16 + NAME;
        if (cols == 2) {
            tw = Math.min(tw, 200);
            th = tw * 9 / 16 + NAME;
        }
        ButtonGroup one = new ButtonGroup();
        UiPlace place = UiPlace.current();
        for (int i = 0; i < n; i++) {
            final Tile t = new Tile(box.getItemAt(i), place);
            t.setBounds(i % cols * (tw + GAP), i / cols * (th + GAP), tw, th);
            t.setSelected(i == box.getSelectedIndex());
            t.addActionListener(e -> box.setSelectedItem(t.in));
            one.add(t);
            tiles.add(t);
            grid.add(t);
            t.load();
        }
        step(KeyEvent.VK_LEFT, -1);
        step(KeyEvent.VK_RIGHT, 1);
        step(KeyEvent.VK_UP, -cols);
        step(KeyEvent.VK_DOWN, cols);
        grid.setPreferredSize(new Dimension(w - (scroll ? BAR : 0), lines * (th + GAP) - GAP));
        JScrollPane sp = new JScrollPane(grid, scroll ? JScrollPane.VERTICAL_SCROLLBAR_ALWAYS : JScrollPane.VERTICAL_SCROLLBAR_NEVER,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(28);
        add(sp);
        // більше, ніж видно: наступний ряд визирає, щоб було ясно, що є ще
        setPreferredSize(new Dimension(w, scroll ? rows * (th + GAP) + 22 : lines * (th + GAP) - GAP));
    }

    @Override
    public void addNotify() {
        super.addNotify();
        SwingUtilities.invokeLater(() -> {
            for (Tile t : tiles) if (t.isSelected()) grid.scrollRectToVisible(t.getBounds());
        });
    }

    private void step(int key, final int by) {
        String name = "gc.look" + by;
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke(key, 0), name);
        getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int at = -1;
                for (int i = 0; i < tiles.size(); i++) if (tiles.get(i).isFocusOwner()) at = i;
                if (at < 0 || at + by < 0 || at + by >= tiles.size()) return;
                Tile t = tiles.get(at + by);
                t.requestFocusInWindow();
                t.doClick(0);
                grid.scrollRectToVisible(t.getBounds());
            }
        });
    }

    /** Знімок інтерфейсу щойно зроблено: показати на його плитці. */
    void show(Instance in, BufferedImage im) {
        for (Tile t : tiles) if (t.in == in) t.set(im);
    }

    private static final class Tile extends JToggleButton {
        final Instance in;
        final String key;
        private BufferedImage image;

        Tile(Instance in, UiPlace place) {
            this.in = in;
            key = place == null ? null : LookShots.key(place, in);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            putClientProperty("html.disable", Boolean.TRUE);
            getAccessibleContext().setAccessibleName(in.getTitle());
        }

        void load() {
            CommunityDock.background(() -> key == null ? null : LookShots.read(key, in), this::set, ex -> {
            });
        }

        void set(BufferedImage im) {
            if (im != null) image = im;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight(), ph = h - NAME;
            boolean on = isSelected(), hot = getModel().isRollover() || isFocusOwner();
            Edge.pill(g, 0, 0, w, h, 14, on ? p.accentText : hot ? p.surface3 : p.surface2, on ? p.accentText : hot ? p.text3 : p.line);
            if (on) Edge.pill(g, 2, 2, w - 4, h - 4, 11, p.surface3, p.surface3); // вибраний: рамка 2 px
            Graphics2D c = (Graphics2D) g.create();
            c.clip(new java.awt.geom.RoundRectangle2D.Double(2, 2, w - 4, ph + 12, 11, 11));
            c.clipRect(2, 2, w - 4, ph - 2);
            if (image != null) {
                double k = Math.max((w - 4) / (double) image.getWidth(), (ph - 2) / (double) image.getHeight());
                int dw = (int) Math.ceil(image.getWidth() * k), dh = (int) Math.ceil(image.getHeight() * k);
                double sc = com.gummer.launcher.look.DevicePixels.scale(c);
                com.gummer.launcher.look.DevicePixels.draw(c, com.gummer.launcher.look.DevicePixels.cached(image, com.gummer.launcher.look.DevicePixels.px(dw, sc), com.gummer.launcher.look.DevicePixels.px(dh, sc), true), 2 + (w - 4 - dw) / 2, 2 + (ph - 2 - dh) / 2, dw, dh);
            }
            c.dispose();
            g.setFont(Fonts.derive(UIManager.getFont("Label.font"), on ? Font.BOLD : Font.PLAIN, 12.5f));
            FontMetrics fm = g.getFontMetrics();
            String s = in.getTitle();
            if (fm.stringWidth(s) > w - 16) {
                while (s.length() > 1 && fm.stringWidth(s + "...") > w - 16) s = s.substring(0, s.offsetByCodePoints(s.length(), -1));
                s = s.trim() + "...";
            }
            setToolTipText(s.equals(in.getTitle()) ? null : in.getTitle());
            g.setColor(on ? p.text : p.text2);
            g.drawString(s, (w - fm.stringWidth(s)) / 2, ph + (NAME - fm.getHeight()) / 2 + fm.getAscent());
            g.dispose();
        }
    }
}
