/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Cosmetics;
import com.gummer.launcher.account.ShopCart;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 24.12.2026 (гаммер: «дороби відображення плащів в скінах - більшість їх саме там шукає»): ряд плащів у вікні «Скіни».
 * Свій вдягається кліком, як у «Прикрасах» ({@link Wardrobe}); чужий приміряється на фігурку поруч, і одразу є «В кошик».
 * Приміряне тут живе лише тут. Доки сервер не віддав гардероб, ряду немає.
 */
final class CapeShelf extends JPanel {

    private static final int TILE_W = 64, TILE_H = 88, SALE_H = 15, GAP = 6;

    private final Window owner;
    /** Плащ, який зараз видно на фігурці, або null. */
    private final Consumer<String> show;
    private final JPanel row = new Row();
    private final JPanel trying = new JPanel(Mig.of("insets 6 0 0 0, gap 8 0, fillx", "[0:0:,grow,fill][][]", "[]"));
    private Cosmetics.Mine mine;
    private String tried;
    private boolean busy;

    CapeShelf(Window owner, Consumer<String> show) {
        super(Mig.of("insets 12 14 12 14, wrap 1, fillx, gap 0 6, hidemode 3", "[0:0:,grow,fill]", ""));
        this.owner = owner;
        this.show = show;
        setOpaque(false);
        JLabel name = LookUi.title(tr("cos.slot.cape"), 15.5f);
        name.setIcon(new FunIcon(FunIcon.Kind.STAR, 24));
        add(name, "growx 0, alignx center");
        JLabel note = new JLabel("<html><div style='text-align:center'>" + com.skcraft.launcher.swing.SwingHelper.htmlEscape(tr("serverAccount.capeNote")) + "</div></html>", SwingConstants.CENTER);
        note.setFont(note.getFont().deriveFont(12.5f));
        note.setForeground(LookTheme.palette().text3);
        add(note, "wmin 0, gapbottom 2");
        add(row, "growx");
        trying.setOpaque(false);
        add(trying, "growx");
        trying.setVisible(false);
        setVisible(false);
    }

    /** Гардероб з сервера (той самий об'єкт: нічого не змінилось). true: вміст став інакшим. */
    boolean fill(Cosmetics.Mine m) {
        if (m == mine) return false;
        mine = m;
        row.removeAll();
        if (m != null) {
            for (int turn = 0; turn < 4; turn++) { // новий, вдягнений, решта своїх, недоступні
                for (Cosmetics.Item i : m.items) {
                    if (Wardrobe.in(Cosmetics.CAPE, i) && (Cosmetics.fresh(i.id) ? 0 : i.own ? i.id.equals(on()) ? 1 : 2 : 3) == turn) row.add(new Tile(i));
                }
            }
            if (row.getComponentCount() > 0) row.add(new Tile(null), 0);
        }
        setVisible(row.getComponentCount() > 0);
        if (tried != null && (item(tried) == null || item(tried).own)) tried = null;
        changed();
        return true;
    }

    /** Приміряне забути (вікно закрито чи інша сторінка). */
    void forget() {
        if (tried == null) return;
        tried = null;
        changed();
    }

    /** Вдягнений плащ або null. */
    private String on() {
        return mine == null ? null : mine.on.get(Cosmetics.CAPE);
    }

    String shown() {
        return tried != null ? tried : on();
    }

    private Cosmetics.Item item(String id) {
        if (mine != null) for (Cosmetics.Item i : mine.items) if (i.id.equals(id)) return i;
        return null;
    }

    private void changed() {
        trying.removeAll();
        final Cosmetics.Item i = tried == null ? null : item(tried);
        trying.setVisible(i != null);
        if (i != null) {
            boolean sold = ShopCart.sold(i);
            String name = "«" + Wardrobe.name(i) + "»";
            trying.add(KidUi.text(sold ? tr("cos.try.now", name, i.price) : tr("cos.try.nowFree", name) + " " + tr(i.sale ? "cos.buy.text" : "cos.buy.no"), 12.5f, false),
                    "wmin 0, aligny center");
            if (sold) {
                JButton b = KidUi.iconButton(LookUi.primary(new JButton(tr("shop.add"))), FunIcon.Kind.SHOP);
                b.addActionListener(e -> Shop.openWith(owner, Collections.singletonList(i)));
                trying.add(b, "h 34!");
            }
            JButton off = LookUi.secondary(new JButton(tr("cos.try.off")));
            off.addActionListener(e -> forget());
            trying.add(off, "h 34!");
        }
        revalidate();
        repaint();
        show.accept(shown());
    }

    private void click(Cosmetics.Item i) {
        if (i != null && !i.own) {
            tried = i.id.equals(tried) ? null : i.id;
            changed(); SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> trying.scrollRectToVisible(new Rectangle(trying.getSize())))); // «В кошик» перед очима і на низькому екрані
            return;
        }
        String now = on(), id = i == null ? "" : i.id;
        if (tried != null) {
            tried = null;
            changed();
            if (id.equals(now == null ? "" : now)) return; // з приміряного назад до свого
        }
        if (busy || i == null && now == null) return;
        busy = true;
        // ще раз по вдягненому: зняти, як у «Прикрасах»
        CommunityDock.background(() -> Cosmetics.wear(Cosmetics.CAPE, id.equals(now) ? "" : id), m -> {
            busy = false;
            fill(m);
        }, ex -> {
            busy = false;
            CommunityDock.toastError(ex);
        });
    }

    /** Плитки однакової ширини на весь ряд; не влазять, то кілька рядів. */
    private static final class Row extends JPanel {
        Row() {
            super(null);
            setOpaque(false);
            addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    if (tall(getWidth()) != getHeight()) SwingUtilities.invokeLater(Row.this::revalidate);
                }
            });
        }

        private int cols(int width) {
            return Math.max(1, Math.min(Math.max(1, getComponentCount()), (width + GAP) / (TILE_W + GAP)));
        }

        /** 25.12.2026 (гаммер: «тут тільки з цифрами проблемка»): дві ціни в один рядок ширші за плитку, тож зі знижкою вона вища. */
        private int high() {
            for (Component c : getComponents()) if (((Tile) c).cheaper()) return TILE_H + SALE_H;
            return TILE_H;
        }

        private int tall(int width) {
            int c = cols(width);
            return (getComponentCount() + c - 1) / c * (high() + GAP) - (getComponentCount() > 0 ? GAP : 0);
        }

        @Override
        public void doLayout() {
            int w = getWidth(), c = cols(w), tile = high();
            for (int i = 0; i < getComponentCount(); i++) {
                int x = (w + GAP) * (i % c) / c, next = (w + GAP) * (i % c + 1) / c;
                getComponent(i).setBounds(x, i / c * (tile + GAP), next - x - GAP, tile);
            }
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, getPreferredSize().height);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(400, tall(getWidth() > 0 ? getWidth() : 790));
        }
    }

    private final class Tile extends JComponent {
        private final Cosmetics.Item item;
        private boolean hover;

        Tile(Cosmetics.Item item) {
            this.item = item;
            setToolTipText(item == null || item.own ? name() : name() + ". " + (!item.sale ? tr("cos.buy.no") : item.price > 0 ? tr("cos.price", item.price) : tr("cos.locked")));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) click(Tile.this.item);
                }
            });
        }

        private boolean cheaper() {
            return item != null && !item.own && item.sale && item.price > 0 && item.full > item.price;
        }

        private String name() {
            return item == null ? tr("cos.none.cape") : Wardrobe.name(item);
        }

        /** Бліда картинка з минулого малювання: під час прокрутки вона та сама. */
        private java.awt.image.BufferedImage pale;

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            final int w = getWidth(), h = getHeight(), cx = w / 2;
            boolean shut = item != null && !item.own, priced = shut && item.price > 0 && item.sale;
            boolean on = item == null ? shown() == null : item.id.equals(shown()), worn = item != null && item.id.equals(on());
            com.gummer.launcher.look.Edge.pill(g, 1, 1, w - 2, h - 2, 14, shut ? hover ? p.surface2 : p.surface : hover ? p.surface3 : p.surface2,
                    on ? p.accentText : shut || item == null ? p.line : p.text3, on ? 2 : 1);
            g.setFont(Fonts.derive(UIManager.getFont("Label.font"), on ? Font.BOLD : Font.PLAIN, 11f));
            FontMetrics fm = g.getFontMetrics();
            g.setColor(on ? p.text : p.text2);
            if (item == null) {
                String[] ws = name().split(" ");
                for (int i = 0, y = h / 2 + 4 - (ws.length - 1) * 8; i < ws.length; i++, y += 16) g.drawString(ws[i], cx - fm.stringWidth(ws[i]) / 2, y);
                g.dispose();
                return;
            }
            pale = Wardrobe.faded(g, shut && !on && !hover ? .6f : 1f, w, h, Glide.paints(this) ? pale : null, b -> Trinkets.cape(b, item.id, cx - 15, 8, 48));
            for (float f = 10f; f >= 8.5f && fm.stringWidth(name()) > w - 4; f -= 0.5f) { // «GummerCraft»
                g.setFont(g.getFont().deriveFont(f));
                fm = g.getFontMetrics();
            }
            String t = HubView.cut(name(), fm, w - 4);
            g.drawString(t, cx - fm.stringWidth(t) / 2, cheaper() ? h - 19 - SALE_H : priced ? h - 19 : h - 12 - (h - TILE_H) / 2);
            if (cheaper()) Sale.stacked(g, item.full, tr("cos.uah", item.price), cx, h - 7, SALE_H - 1, Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 11.5f), p.text2, Sale.RED_HOVER);
            else if (priced) Wardrobe.price(g, cx, h - 6, w - 8, item.full, item.price, p.text2);
            else if (shut && !on) Wardrobe.lock(g, cx, 32);
            else if (worn) Wardrobe.mark(g, w - 12, 12);
            g.dispose();
        }

        @Override
        public javax.accessibility.AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleJComponent() {
                };
                accessibleContext.setAccessibleName(name());
            }
            return accessibleContext;
        }
    }

    /** Для тестів і проб: плитки по порядку. */
    List<String> ids() {
        List<String> l = new ArrayList<String>();
        for (Component c : row.getComponents()) l.add(((Tile) c).item == null ? "" : ((Tile) c).item.id);
        return l;
    }
}
