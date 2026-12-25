/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.dialog.FunIcon;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 18.12.2026 (гаммер: «інтерфейс редактора інтерфейсу треба теж в "дитячий стиль" переробити ... Підказки гарячих
 * клавіш показувати коли вони актуальні»): шматки дитячого вигляду редактора інтерфейсу ({@link UiPlace}). Кнопки з
 * кольоровими іконками, як у «Грі з другом» ({@link FunIcon}), і клавіші, намальовані як справжні кнопки клавіатури:
 * рядок у смузі редактора ({@link KeysLine}) і біля миші ({@link #paintKeys}). Показуються лише ті клавіші, що діють
 * саме зараз (над кнопкою, під час перетягування, з відкритим меню), а натиснута світиться зеленим.
 */
public final class EditorKit {

    private EditorKit() {
    }

    /** Зелений редактора: рамка смуги і панелі вибраного, натиснута клавіша. */
    public static final Color GREEN = new Color(0x8CE04A);
    /** Темна заливка смуги, панелі вибраного і підказки біля миші. */
    public static final Color FILL = new Color(20, 23, 30, 240);

    /** Одна підказка: клавіша (чи дія мишею) і що вона робить; hot: клавішу зараз тримають. */
    public static final class Key {
        public final String key, what;
        public final boolean hot;

        public Key(String key, String what, boolean hot) {
            this.key = key;
            this.what = what;
            this.hot = hot;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Key)) return false;
            Key k = (Key) o;
            return k.hot == hot && k.key.equals(key) && k.what.equals(what);
        }

        @Override
        public int hashCode() {
            return key.hashCode() * 31 + what.hashCode();
        }
    }

    // ------------------------------------------------------------------ меню

    /**
     * 18.12.2026 (гаммер: «ПКМ в старому стилі дуже вибивається»): меню редактора (права кнопка, «Теми», «Колір ▾»
     * тощо) у вигляді смуги: темна заливка, зелена рамка, більші пункти з кольоровими іконками і заокругленим
     * виділенням. {@code iconFor} дає іконку пункту за його текстом (null: без іконки). Підменю оформлюються так само.
     * Можна викликати повторно: вже оформлене не чіпається.
     */
    public static void styleMenu(JPopupMenu m, java.util.function.Function<String, Icon> iconFor) {
        if (m == null || Boolean.TRUE.equals(m.getClientProperty("gc.editorMenu"))) return;
        m.putClientProperty("gc.editorMenu", Boolean.TRUE);
        m.setBackground(MENU_BG);
        m.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(GREEN, 2),
                BorderFactory.createEmptyBorder(5, 3, 5, 3)));
        for (Component c : m.getComponents()) styleMenuItem(c, iconFor);
    }

    private static final Color MENU_BG = new Color(20, 23, 30);

    private static void styleMenuItem(Component c, java.util.function.Function<String, Icon> iconFor) {
        if (c instanceof JSeparator) {
            c.setForeground(new Color(255, 255, 255, 40));
            c.setBackground(MENU_BG);
            return;
        }
        if (!(c instanceof JMenuItem)) return; // рядки з кольорами та інші свої панелі лишаються як є
        JMenuItem i = (JMenuItem) c;
        i.setFont(Fonts.derive(i.getFont(), Font.BOLD, 13.5f));
        i.setIconTextGap(10);
        i.setMargin(new Insets(6, 8, 6, 16));
        i.setBackground(MENU_BG);
        if (i.isEnabled()) i.setForeground(Color.WHITE);
        i.putClientProperty("FlatLaf.style", "selectionArc: 12; selectionInsets: 1,4,1,4; minimumIconSize: 20,20;"
                + " selectionBackground: #2F4A26; selectionForeground: #FFFFFF; acceleratorForeground: #9AA4B2");
        if (i.getIcon() == null && !(i instanceof JCheckBoxMenuItem) && !(i instanceof JRadioButtonMenuItem) && iconFor != null) {
            Icon ic = iconFor.apply(i.getText());
            if (ic != null) i.setIcon(ic);
        }
        if (i instanceof JMenu) styleMenu(((JMenu) i).getPopupMenu(), iconFor);
    }

    // ------------------------------------------------------------------ іконки

    public static Icon fun(FunIcon.Kind kind, int size) {
        return new FunIcon(kind, size);
    }

    /** Кругла стрілка «Назад» (back = true) чи «Вперед», синя. */
    public static Icon arrow(final boolean back, final int size) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                g.translate(x, y);
                g.scale(size, size);
                if (!back) {
                    g.translate(1, 0);
                    g.scale(-1, 1);
                }
                boolean on = c == null || c.isEnabled();
                g.setColor(on ? new Color(0x4DA3FF) : new Color(0x7A8190));
                g.setStroke(new BasicStroke(.14f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new Arc2D.Double(.2, .22, .62, .62, 160, -250, Arc2D.OPEN));
                Path2D head = new Path2D.Double();
                head.moveTo(.04, .44);
                head.lineTo(.3, .64);
                head.lineTo(.36, .3);
                head.closePath();
                g.fill(head);
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    /** Розмір: квадратик з помаранчевою стрілкою з кута в кут. */
    public static Icon resize(final int size) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.translate(x, y);
                g.scale(size, size);
                g.setColor(new Color(0x4DA3FF));
                g.fill(new RoundRectangle2D.Double(.08, .38, .54, .54, .12, .12));
                g.setColor(new Color(0xFF9F43));
                g.setStroke(new BasicStroke(.12f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(new java.awt.geom.Line2D.Double(.36, .64, .86, .14));
                Path2D head = new Path2D.Double();
                head.moveTo(.94, .06);
                head.lineTo(.92, .42);
                head.lineTo(.58, .08);
                head.closePath();
                g.fill(head);
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    /**
     * Скинути розкладку всього дерева: підписи, змінені посеред розкладки вікна, MigLayout сам не помічав (проба 18.12:
     * кнопки без підписів лишались старої ширини і сплющувались по висоті).
     */
    public static void invalidateTree(Component c) {
        c.invalidate();
        if (c instanceof Container) for (Component k : ((Container) c).getComponents()) invalidateTree(k);
    }

    /** Кнопка смуги чи панелі вибраного з кольоровою іконкою (тексти лишаються, для тих, хто вже читає). */
    public static JButton withIcon(JButton b, Icon icon) {
        b.setIcon(icon);
        b.setIconTextGap(6);
        return b;
    }

    /** Тло смуги: темна закруглена плашка з зеленою рамкою (як панель вибраного). */
    public static void paintPanel(Graphics g0, int w, int h, int arc) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        // рамка заливкою кільця, а не лінією по краю: на екрані 125% лінія на h - 1 падала між пікселями (див. selBar)
        java.awt.geom.RoundRectangle2D outer = new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, arc, arc);
        java.awt.geom.RoundRectangle2D inner = new java.awt.geom.RoundRectangle2D.Double(2, 2, w - 4, h - 4, arc - 3, arc - 3);
        java.awt.geom.Area ring = new java.awt.geom.Area(outer);
        ring.subtract(new java.awt.geom.Area(inner));
        g.setColor(FILL);
        g.fill(inner);
        g.setColor(GREEN);
        g.fill(ring);
        g.dispose();
    }

    // ------------------------------------------------------------------ клавіші

    private static Font keyFont(Component c) {
        Font f = c != null ? c.getFont() : null;
        if (f == null) f = UIManager.getFont("Label.font");
        return Fonts.derive(f, Font.BOLD, 12f);
    }

    private static Font whatFont(Component c) {
        Font f = c != null ? c.getFont() : null;
        if (f == null) f = UIManager.getFont("Label.font");
        return Fonts.derive(f, Font.PLAIN, 12.5f);
    }

    private static final int CAP_H = 22, GAP = 14;

    /** Ширина однієї підказки (клавіша і текст). */
    private static int width(FontMetrics kf, FontMetrics wf, Key k) {
        return kf.stringWidth(k.key) + 14 + 6 + wf.stringWidth(k.what);
    }

    /**
     * Малює підказки в рядок від (x, y), стільки, скільки влазить у maxW. Повертає справжню ширину намальованого.
     * Клавіша схожа на кнопку клавіатури: світла, з тінню знизу; натиснута (hot) зелена.
     */
    public static int paintKeys(Graphics2D g0, Component c, List<Key> keys, int x, int y, int maxW) {
        Graphics2D g = (Graphics2D) g0.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            FontMetrics kf = g.getFontMetrics(keyFont(c)), wf = g.getFontMetrics(whatFont(c));
            int at = x;
            for (Key k : keys) {
                int w = width(kf, wf, k);
                if (at > x && at + w - x > maxW) break;
                int cw = kf.stringWidth(k.key) + 14;
                g.setColor(k.hot ? new Color(0x5FAE2E) : new Color(0xA9B0BD));
                g.fillRoundRect(at, y + 2, cw, CAP_H, 8, 8);
                g.setColor(k.hot ? GREEN : new Color(0xF2F4F8));
                g.fillRoundRect(at, y, cw, CAP_H - 1, 8, 8);
                g.setFont(keyFont(c));
                g.setColor(new Color(0x1B1F27));
                g.drawString(k.key, at + 7, y + (CAP_H - 1 - kf.getHeight()) / 2 + kf.getAscent());
                g.setFont(whatFont(c));
                g.setColor(k.hot ? GREEN : new Color(0xD5DAE3));
                g.drawString(k.what, at + cw + 6, y + (CAP_H - wf.getHeight()) / 2 + wf.getAscent());
                at += w + GAP;
            }
            return Math.max(0, at - x - GAP);
        } finally {
            g.dispose();
        }
    }

    /** Розмір, який займуть підказки в один рядок (для плашки біля миші). */
    public static Dimension measure(Component c, List<Key> keys) {
        if (keys.isEmpty()) return new Dimension(0, 0);
        FontMetrics kf = c.getFontMetrics(keyFont(c)), wf = c.getFontMetrics(whatFont(c));
        int w = 0;
        for (Key k : keys) w += width(kf, wf, k) + GAP;
        return new Dimension(w - GAP, CAP_H + 2);
    }

    /**
     * Підказка «що робити зараз» у смузі: переноситься на кілька рядків заданої ширини, тож довгий текст не розпирає
     * смугу у вузькому вікні (проба 18.12: у вікні 960 px «Скасувати» і «Зберегти» вилазили за край).
     */
    public static final class HintLabel extends JLabel {
        private String raw = "";
        private int wrap = 480;

        @Override
        public void setText(String t) {
            raw = t == null ? "" : t;
            super.setText(html());
        }

        /** Сам текст, без розмітки переносу. */
        public String raw() {
            return raw;
        }

        /**
         * Ширина тексту в пікселях екрана (переноситься по словах). true: змінилась. FlatLaf сам множить px з HTML на
         * свій масштаб (на Java 8 за 125% Windows це 1.25), тож у розмітку йде ширина, поділена на нього.
         */
        public boolean setWrap(int px) {
            px = Math.max(120, com.formdev.flatlaf.util.UIScale.unscale(Math.max(120, px)));
            if (px == wrap) return false;
            wrap = px;
            super.setText(html());
            return true;
        }

        private String html() {
            if (raw == null || raw.isEmpty()) return "";
            String e = raw.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
            return "<html><body style='width:" + wrap + "px'>" + e + "</body></html>"; // ширину Swing бере лише з body
        }
    }

    /** Рядок підказок у смузі редактора: лише те, що діє зараз. */
    public static final class KeysLine extends JComponent {
        private List<Key> keys = Collections.emptyList();

        public KeysLine() {
            setOpaque(false);
        }

        /** true: щось змінилось. */
        public boolean set(List<Key> k) {
            if (k == null) k = Collections.emptyList();
            if (k.equals(keys)) return false;
            keys = new ArrayList<Key>(k);
            repaint();
            return true;
        }

        /** Ширина, під яку рядок переноситься (18.12.2026: у смузі тепер повний перелік клавіш, він довгий). */
        private int wrap = 100000;

        /** true: кількість рядків змінилась (смугу треба перекласти). */
        public boolean setWrap(int px) {
            int before = rows(wrap).size();
            wrap = Math.max(120, px);
            return rows(wrap).size() != before;
        }

        /** Клавіші по рядках так, щоб кожен рядок влазив у maxW. */
        private List<List<Key>> rows(int maxW) {
            List<List<Key>> out = new ArrayList<List<Key>>();
            FontMetrics kf = getFontMetrics(keyFont(this)), wf = getFontMetrics(whatFont(this));
            List<Key> cur = new ArrayList<Key>();
            int at = 0;
            for (Key k : keys) {
                int w = width(kf, wf, k);
                if (!cur.isEmpty() && at + w > maxW) {
                    out.add(cur);
                    cur = new ArrayList<Key>();
                    at = 0;
                }
                cur.add(k);
                at += w + GAP;
            }
            if (!cur.isEmpty()) out.add(cur);
            return out;
        }

        @Override
        public Dimension getPreferredSize() {
            int n = Math.max(1, rows(wrap).size());
            return new Dimension(120, n * (CAP_H + 6) - 2);
        }

        @Override
        public Dimension getMinimumSize() {
            Dimension d = getPreferredSize();
            return new Dimension(0, d.height);
        }

        @Override
        protected void paintComponent(Graphics g) {
            int y = 1;
            for (List<Key> r : rows(Math.min(wrap, getWidth()))) {
                paintKeys((Graphics2D) g, this, r, 0, y, getWidth());
                y += CAP_H + 6;
            }
        }
    }
}
