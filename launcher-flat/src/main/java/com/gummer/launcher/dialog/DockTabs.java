/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 21.12.2026 (гаммер: «Переробити за макетом»): рядок вкладок над списком. «Обговорення»: дошки чіпсами на видноті замість
 * меню, в якому їх ніхто не бачить; «Спільнота»: спокійні вкладки з підкресленням. Що не влазить у вузьку панель, іде в
 * «Ще», праворуч сортування ({@link Order}): у вузькій панелі лише значок.
 */
final class DockTabs extends JPanel {

    private static final int GAP = 6;

    private final boolean line;
    private final Consumer<String> onPick;
    private final List<Tab> tabs = new ArrayList<Tab>();
    /** Завжди в «Ще», скільки б місця не було. */
    private final List<Tab> extra = new ArrayList<Tab>();
    /** Не влізли зараз. */
    private final List<Tab> over = new ArrayList<Tab>();
    private final Tab more;
    private Order order;
    private String selected = "";

    /** {@code line}: вкладки з підкресленням, інакше чіпси. */
    DockTabs(boolean line, Consumer<String> onPick) {
        super(null);
        this.line = line;
        this.onPick = onPick;
        setOpaque(false);
        more = new Tab("", null, tr("community.moreBoards"));
        more.addActionListener(e -> menu());
        add(more);
    }

    DockTabs tab(String id, FunIcon.Kind icon, String text) {
        Tab t = new Tab(id, icon, text);
        t.addActionListener(e -> pick(id));
        tabs.add(t);
        add(t);
        return this;
    }

    DockTabs more(String id, FunIcon.Kind icon, String text) {
        extra.add(new Tab(id, icon, text));
        return this;
    }

    DockTabs order(Order o) {
        order = o;
        add(o);
        return this;
    }

    String selected() {
        return selected;
    }

    /** Крапка новин на вкладці. */
    void dot(String id, boolean on) {
        for (Tab t : tabs) if (t.id.equals(id) && t.dot != on) {
            t.dot = on;
            t.repaint();
        }
    }

    /** Позначити вибране без події. */
    void select(String id) {
        selected = id;
        for (Tab t : tabs) t.setSelected(id.equals(t.id));
        revalidate();
        repaint();
    }

    private void pick(String id) {
        boolean same = id.equals(selected);
        select(id); // клік по вибраній вкладці не знімає позначку
        if (!same) onPick.accept(id);
    }

    private void menu() {
        JPopupMenu m = DockUi.menu();
        for (Tab t : over) DockUi.item(m, new FunIcon(t.icon, 18), t.text, () -> pick(t.id));
        if (!over.isEmpty() && !extra.isEmpty()) DockUi.separator(m);
        for (Tab t : extra) DockUi.item(m, new FunIcon(t.icon, 18), t.text, () -> pick(t.id));
        DockUi.showInside(m, more, 0, more.getHeight() + 2);
        more.setSelected(hidden(selected) != null);
    }

    /** Вибране зараз сховане в «Ще»: тоді «Ще» підписано його назвою. */
    private Tab hidden(String id) {
        for (Tab t : over) if (t.id.equals(id)) return t;
        for (Tab t : extra) if (t.id.equals(id)) return t;
        return null;
    }

    private int high() {
        return line ? 34 : 30;
    }

    @Override
    public Dimension getPreferredSize() {
        Insets in = getInsets();
        return new Dimension(200, high() + in.top + in.bottom);
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(0, getPreferredSize().height);
    }

    @Override
    public void doLayout() {
        Insets in = getInsets();
        int w = getWidth() - in.left - in.right, h = high(), y = in.top;
        boolean ord = order != null && order.on;
        int full = ord ? order.wide() + GAP : 0, small = ord ? Order.SMALL + GAP : 0;
        int n = fit(w - full, tabs.size());
        boolean compact = n < tabs.size();
        if (compact) n = fit(w - small, tabs.size());
        over.clear();
        for (int i = n; i < tabs.size(); i++) over.add(tabs.get(i));
        Tab hid = hidden(selected);
        int x = in.left;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            show(t, i < n);
            if (i >= n) continue;
            int tw = t.wide(t.text);
            t.setBounds(x, y, tw, h);
            x += tw + GAP;
        }
        boolean m = !over.isEmpty() || !extra.isEmpty();
        show(more, m);
        if (m) {
            more.label = hid == null ? more.text : hid.text;
            more.setSelected(hid != null);
            more.getAccessibleContext().setAccessibleName(more.label);
            int right = getWidth() - in.right - (compact ? small : full);
            more.setBounds(x, y, Math.max(40, Math.min(more.wide(more.label), right - x)), h);
        }
        if (order != null) {
            show(order, ord);
            order.small = compact;
            int ow = compact ? Order.SMALL : order.wide();
            order.setBounds(getWidth() - in.right - ow, y, ow, h);
        }
    }

    private static void show(JComponent c, boolean on) {
        if (c.isVisible() != on) c.setVisible(on);
    }

    /** Скільки перших вкладок влазить у {@code w} разом з «Ще», якщо воно потрібне. */
    private int fit(int w, int max) {
        for (int n = max; n > 0; n--) {
            int sum = 0;
            for (int i = 0; i < n; i++) sum += tabs.get(i).wide(tabs.get(i).text) + GAP;
            if (n < tabs.size() || !extra.isEmpty()) {
                String t = more.text;
                for (int i = n; i < tabs.size(); i++) if (tabs.get(i).id.equals(selected)) t = tabs.get(i).text;
                for (Tab e : extra) if (e.id.equals(selected)) t = e.text;
                sum += more.wide(t) + GAP;
            }
            if (sum - GAP <= w) return n;
        }
        return 0;
    }

    /** Ширина напису з запасом: на екрані з масштабом (125%) літери ширші, ніж каже FontMetrics компонента. */
    static int wide(FontMetrics fm, String s) {
        // 23.12.2026: за 100% «Активність друзів» виходила ще ширшою і обрізалась: міряти і так, як напис намалюють
        return Math.max((int) Math.ceil(fm.stringWidth(s) * 1.06), DockUi.metrics(fm.getFont()).stringWidth(s)) + 2;
    }

    private static Font font(float size, boolean bold) {
        return Fonts.derive(UIManager.getFont("Label.font"), bold ? Font.BOLD : Font.PLAIN, size);
    }

    private final class Tab extends JToggleButton {
        final String id, text;
        final FunIcon.Kind icon;
        /** Що намальовано («Ще» показує назву вибраної дошки). */
        private String label;
        private boolean dot;

        Tab(String id, FunIcon.Kind icon, String text) {
            this.id = id;
            this.icon = icon;
            this.text = text;
            this.label = text;
            CommunityDock.flatten(this);
            setBorder(new EmptyBorder(0, 0, 0, 0));
            getAccessibleContext().setAccessibleName(text);
        }

        private Font face() {
            return font(line ? 14f : 12.5f, true); // ширина завжди за жирним: вибір не зсуває сусідів
        }

        int wide(String s) {
            return DockTabs.wide(getFontMetrics(face()), s) + (line ? 16 : 24) + (this == more ? 14 : 0);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight(), arrow = this == more ? 14 : 0;
            boolean on = isSelected(), over = getModel().isRollover();
            if (!line) {
                g.setColor(on ? p.text : DockUi.alpha(Color.WHITE, over ? 34 : 18));
                g.fillRoundRect(0, 0, w, h, h, h);
            }
            Color fg = on ? line ? p.text : p.bg : over ? p.text : p.text2;
            g.setColor(fg);
            Font f = face();
            g.setFont(f);
            FontMetrics fm = g.getFontMetrics();
            int side = line ? 8 : 12;
            String s = HubView.cut(label, fm, w - 2 * side - arrow);
            int sw = fm.stringWidth(s), x = (w - sw - arrow) / 2;
            g.drawString(s, x, (h - fm.getHeight()) / 2 + fm.getAscent());
            if (arrow > 0) arrow(g, x + sw + 6, h / 2 - 2, fg);
            if (dot) {
                g.setColor(p.accentText);
                g.fillOval(Math.min(x + sw + 1, w - 7), (h - fm.getHeight()) / 2 + 1, 7, 7);
            }
            if (line && on) {
                g.setColor(p.accentText);
                g.fillRoundRect(8, h - 3, w - 16, 3, 3, 3);
            }
            if (isFocusOwner() && com.gummer.launcher.look.FocusVisible.on()) { // лише з клавіатури: після кліку скидалась на крапку «нове»
                g.setColor(DockUi.alpha(p.accentText, 200));
                g.fillOval(w / 2 - 2, h - (line ? 8 : 5), 4, 4);
            }
            g.dispose();
        }
    }

    private static void arrow(Graphics2D g, int x, int y, Color c) {
        g.setColor(c);
        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        java.awt.geom.Path2D a = new java.awt.geom.Path2D.Double();
        a.moveTo(x, y);
        a.lineTo(x + 4, y + 4);
        a.lineTo(x + 8, y);
        g.draw(a);
    }

    /** Сортування і фільтр списку: напис зі стрілкою, у вузькій панелі значок. */
    static final class Order extends JButton {
        static final int SMALL = 32;
        private boolean small, on = true;
        /** Вибрано не те, що типово (фільтр, «Мої»): значок у вузькій панелі зелений. */
        private boolean lit;
        private String label = "";

        Order(Consumer<Order> open) {
            CommunityDock.flatten(this);
            setBorder(new EmptyBorder(0, 0, 0, 0));
            addActionListener(e -> open.accept(this));
        }

        void set(String text, boolean on, boolean lit) {
            label = text;
            this.on = on;
            this.lit = lit;
            setToolTipText(text);
            getAccessibleContext().setAccessibleName(text);
            Container c = getParent();
            if (c != null) {
                ((JComponent) c).revalidate();
                c.repaint();
            }
        }

        int wide() {
            return DockTabs.wide(getFontMetrics(font(12.5f, false)), label) + 30;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight();
            boolean over = getModel().isRollover() || isFocusOwner();
            if (over) {
                g.setColor(DockUi.alpha(Color.WHITE, 26));
                g.fillRoundRect(0, (h - 30) / 2, w, 30, 30, 30);
            }
            Color fg = lit ? p.accentText : over ? p.text : p.text2;
            g.setColor(fg);
            if (small) {
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int x = w / 2 - 7, y = h / 2 - 5;
                g.drawLine(x, y, x + 14, y);
                g.drawLine(x + 2, y + 5, x + 12, y + 5);
                g.drawLine(x + 5, y + 10, x + 9, y + 10);
            } else {
                g.setFont(font(12.5f, false));
                FontMetrics fm = g.getFontMetrics();
                g.drawString(label, 8, (h - fm.getHeight()) / 2 + fm.getAscent());
                arrow(g, w - 17, h / 2 - 2, fg);
            }
            g.dispose();
        }
    }
}
