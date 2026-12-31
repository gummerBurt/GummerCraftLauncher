/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Cosmetics;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026: «Прикраси»: рамка, шапка, фон сторінки, колір ніку і повідомлень, плащ. Кнопка сюди є лише тоді, коли сервер
 * віддав гардероб ({@link Cosmetics#mine}): доки прикраси закрито, його бачить тільки творець.
 *
 * <p>22.12.2026 (гаммер: «Все що недоступне проклацати він не мав би, а доступне мало б бути виділено. А також коли гравець
 * клацає по недоступні щоб писало "цей елемент можна придбати. напиши в підтримку"»): недоступне бліде з замком, не
 * вдягається і не приміряється, а клік по ньому розповідає, як його отримати ({@link #locked}). Доступне яскраве і стоїть
 * першим.</p>
 */
final class Wardrobe {

    private static final int W = 660, TILE_W = 86, TILE_H = 92;

    private static Wardrobe now;

    /** Приміряне забути, коли закрито і «Прикраси», і «Крамничку». */
    static void forgetTrial(String nick) {
        if (now != null || Shop.isOpen() || Cosmetics.trial().isEmpty()) return;
        Cosmetics.tryOn(null, null); // відкрита сторінка гравця почує це сама
    }

    /** Приміряні прикраси, які можна купити. */
    private java.util.List<Cosmetics.Item> toBuy() {
        java.util.List<Cosmetics.Item> l = new java.util.ArrayList<Cosmetics.Item>();
        for (String id : Cosmetics.trial().values()) {
            Cosmetics.Item i = item(id);
            if (com.gummer.launcher.account.ShopCart.sold(i)) l.add(i);
        }
        return l;
    }

    /** До «Крамнички»; приміряне залишається на зразку. */
    private void shop(java.util.List<Cosmetics.Item> items) {
        Window owner = d.getOwner();
        Shop.openWith(owner, items);
        d.dispose();
    }

    private final JDialog d;
    private final String nick;
    private final Preview preview = new Preview();
    private final java.util.List<Tile> tiles = new java.util.ArrayList<Tile>();
    private Cosmetics.Mine mine;
    private boolean busy;

    private String now(String slot) {
        return mine.on.get(slot);
    }

    /** Приміряне, а як нічого не приміряно, вдягнуте. */
    private String worn(String slot) {
        String t = Cosmetics.trial().get(slot);
        return t != null ? t : now(slot);
    }

    private Cosmetics.Item item(String id) {
        for (Cosmetics.Item i : mine.items) if (i.id.equals(id)) return i;
        return null;
    }

    static String name(Cosmetics.Item i) {
        return tr("cos.item." + i.id);
    }

    // ---- 22.12.2026: «Приміряти»

    private final JPanel trying = new JPanel(Mig.of("insets 8 14 8 8, gap 8 0, fillx", "[0:0:,grow,fill][][][]", "[]"));

    private void tryOn(Cosmetics.Item i) {
        Cosmetics.tryOn(i.slot, i.id);
        tried();
    }

    /** Приміряне змінилось: смуга під зразком, плитки і своя сторінка, якщо вона відкрита. */
    private void tried() {
        java.util.List<String> names = new java.util.ArrayList<String>();
        int sum = 0;
        for (String id : Cosmetics.trial().values()) {
            Cosmetics.Item i = item(id);
            if (i == null) continue;
            names.add("«" + name(i) + "»");
            sum += i.price;
        }
        trying.removeAll();
        trying.setVisible(!names.isEmpty());
        if (!names.isEmpty()) {
            JTextArea what = KidUi.text(sum > 0 ? tr("cos.try.now", String.join(", ", names), sum) : tr("cos.try.nowFree", String.join(", ", names)), 12.5f, false);
            final java.util.List<Cosmetics.Item> buy = toBuy();
            trying.add(DockUi.fixed(what, buy.isEmpty() ? 340 : 230), "wmin 0, aligny center");
            if (!buy.isEmpty()) {
                JButton b = LookUi.primary(new JButton(tr("shop.add")));
                b.addActionListener(e -> shop(buy));
                trying.add(b, "h 34!");
            }
            trying.add(small(FunIcon.Kind.FRIENDS, tr("cos.try.page"), () -> {
                if (!ProfileWindow.front(nick)) ProfileWindow.open(d, nick);
            }), "h 34!");
            trying.add(small(null, tr("cos.try.off"), () -> {
                Cosmetics.tryOn(null, null);
                tried();
            }), "h 34!");
        }
        d.getRootPane().revalidate();
        trying.repaint();
        preview.repaint();
        for (Tile t : tiles) t.fresh();
    }

    private static JButton small(FunIcon.Kind icon, String text, Runnable run) {
        JButton b = LookUi.secondary(new JButton(text));
        if (icon != null) KidUi.iconButton(b, icon);
        b.addActionListener(e -> run.run());
        return b;
    }

    /** Групи вікна: місце і назва; широкі фони окремо від звичайних ({@link Scenes}). */
    static final String WIDE = "wide";
    static final String[] GROUPS = {Cosmetics.FRAME, Cosmetics.HAT, Cosmetics.BG, WIDE, Cosmetics.NICK, Cosmetics.BUBBLE, Cosmetics.CAPE};

    static boolean in(String group, Cosmetics.Item i) {
        boolean wide = Scenes.has(i.id);
        return Trinkets.known(i.id) && (WIDE.equals(group) ? wide : i.slot.equals(group) && !wide); // невідоме: новіший сервер
    }

    /**
     * Ненав'язлива кнопка сюди (сторінка гравця, «Акаунт ГК», «Головна»): {@code add} викликається одразу або коли сервер
     * відповість; гардероб для гравця закрито: ніколи.
     */
    static void whenOpen(final Runnable add) {
        if (ServerAccount.saved() == null) return;
        if (Cosmetics.mineNow() != null) add.run();
        else CommunityDock.background(Cosmetics::mine, m -> {
            if (m != null) add.run();
        }, ex -> {
        });
    }

    static void open(Window owner) {
        ServerAccount.Login me = ServerAccount.saved();
        Cosmetics.Mine m = Cosmetics.mineNow();
        if (me == null || m == null) return;
        Toasts.visited("cos");
        if (DockUi.raise(tr("cos.title"))) return;
        new Wardrobe(owner, me.nick, m);
    }

    private Wardrobe(Window owner, String nick, Cosmetics.Mine m) {
        this.nick = nick;
        this.mine = m;
        d = DockUi.dialog(owner, tr("cos.title"), false);
        JPanel root = new JPanel(Mig.of("insets 18 20 16 20, wrap 1, gap 0 12", "[" + W + "!,fill]", "[][][][grow,fill]"));
        JPanel top = new JPanel(new BorderLayout(12, 0));
        top.setOpaque(false);
        JButton shop = KidUi.iconButton(LookUi.secondary(new JButton(tr("shop.title"))), FunIcon.Kind.SHOP);
        shop.addActionListener(e -> shop(java.util.Collections.<Cosmetics.Item>emptyList()));
        JPanel at = new JPanel(Mig.of("insets 0", "", "[36!]"));
        at.setOpaque(false);
        at.add(shop);
        top.add(DockUi.head(FunIcon.Kind.STAR, tr("cos.title"), tr(m.open ? "cos.note" : "cos.closed"), W - 12 - shop.getPreferredSize().width));
        top.add(at, BorderLayout.EAST);
        root.add(top);
        root.add(preview, "h 150!");
        trying.setOpaque(false);
        trying.setBorder(new com.formdev.flatlaf.ui.FlatLineBorder(new Insets(1, 1, 1, 1), LookTheme.palette().accentText, 1, 16));
        trying.setVisible(false);
        root.add(trying, "hidemode 3");
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                if (now == Wardrobe.this) now = null;
                forgetTrial(nick);
            }
        });
        now = this;
        JPanel all = new ProfileWindow.Body();
        all.setLayout(Mig.of("insets 0 0 4 0, wrap 1, gap 0 6, fillx", "[0:0:,grow,fill]", ""));
        for (String group : GROUPS) {
            java.util.List<Tile> row = new java.util.ArrayList<Tile>();
            if (!WIDE.equals(group)) row.add(new Tile(group, null));
            for (int turn = 0; turn < 4; turn++) { // нове, вдягнуте, решта доступного, недоступне: у згорнутому ряду видно головне
                for (Cosmetics.Item i : m.items) {
                    if (!in(group, i) || (Cosmetics.fresh(i.id) ? 0 : i.own ? i.id.equals(now(i.slot)) ? 1 : 2 : 3) != turn) continue;
                    Tile t = new Tile(i.slot, i);
                    row.add(t);
                }
            }
            tiles.addAll(row);
            if (!row.isEmpty()) all.add(new Shelf(group, row), "gaptop 6"); // порожньо: старий сервер
        }
        JScrollPane sp = new JScrollPane(all, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        SmoothWheel.attach(sp);
        root.add(sp, "h 200:440:");
        if (!Cosmetics.trial().isEmpty()) tried(); // приміряв у «Крамничці» і перейшов сюди
        DockUi.show(d, root, owner);
    }

    /**
     * 22.12.2026 (гаммер: «якщо прикрас вже на два ряди, показуй ряд та кнопку "розгорнути", де вже будуть всі»): назва групи,
     * один ряд плиток і «Розгорнути» праворуч від назви, коли плиток більше.
     */
    private static final class Shelf extends JPanel {
        private static final int ROW = 7;

        Shelf(String group, java.util.List<Tile> tiles) {
            super(Mig.of("insets 0, gap 0 6, wrap 1, fillx", "[grow,fill]", ""));
            setOpaque(false);
            JPanel head = new JPanel(new BorderLayout(8, 0));
            head.setOpaque(false);
            head.add(DockUi.plain(tr("cos.slot." + group), 14.5f, true, LookTheme.palette().text), BorderLayout.CENTER);
            JPanel first = line(), rest = line();
            for (int i = 0; i < tiles.size(); i++) (i < ROW ? first : rest).add(tiles.get(i));
            add(head);
            add(first);
            if (tiles.size() <= ROW) return;
            final JButton more = CommunityDock.flat(new JButton(tr("cos.more", tiles.size() - ROW)));
            more.addActionListener(e -> {
                boolean open = rest.getParent() == null;
                if (open) add(rest, "gaptop 2");
                else remove(rest);
                more.setText(open ? tr("community.fold") : tr("cos.more", tiles.size() - ROW));
                revalidate();
                repaint();
            });
            head.add(more, BorderLayout.EAST);
        }

        private static JPanel line() {
            JPanel p = new JPanel(Mig.of("insets 0, gap 7 8, wrap " + ROW, "", ""));
            p.setOpaque(false);
            return p;
        }
    }

    private void wear(final String slot, final String item) {
        if (busy) return;
        busy = true;
        CommunityDock.background(() -> Cosmetics.wear(slot, item), m -> {
            busy = false;
            mine = m;
            Cosmetics.tryOn(slot, null);
            tried();
        }, ex -> {
            busy = false;
            CommunityDock.toastError(ex);
        });
    }

    /** Як це виглядає разом: шматок сторінки, аватарка, нік, повідомлення і плащ. */
    private final class Preview extends JComponent {
        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight();
            g.setColor(p.surface);
            g.fillRoundRect(0, 0, w, h, 20, 20);
            Shape clip = g.getClip();
            g.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, 20, 20));
            String bg = worn(Cosmetics.BG);
            int left = 0;
            if (bg != null && Scenes.has(bg)) { // широкий: сцена з боків, як у вікні сторінки
                left = 104;
                Graphics2D s = (Graphics2D) g.create();
                double k = .5;
                s.scale(k, k);
                Scenes.paint(s, bg, (int) (w / k), (int) (h / k), (int) (left / k), (int) ((w - 2 * left) / k), Alive.now());
                s.dispose();
                g.setColor(DockUi.alpha(new Color(p.bg.getRGB()), 232));
                g.fillRect(left, 0, w - 2 * left, h);
                Alive.ask(this, 0, 0, left, h);
                Alive.ask(this, w - left, 0, left, h);
            } else {
                Trinkets.back(g, bg, w, h, this);
            }
            g.setClip(clip);
            Community.Player pl = Community.known(nick);
            String hat = worn(Cosmetics.HAT), frame = worn(Cosmetics.FRAME);
            int ax = left > 0 ? left + 14 : 24, tx = ax + 114;
            java.awt.geom.Rectangle2D.Double f = Trinkets.face(hat, frame, ax, (h - 96) / 2, 96);
            Trinkets.frame(g, hat, frame, ax, (h - 96) / 2, 96, this);
            AccountUi.Avatar.bare(g, nick, pl.uuid, pl.avatar, f);
            Trinkets.hat(g, hat, f, (h - 96) / 2, 96, this);
            Color nc = Trinkets.nick(worn(Cosmetics.NICK));
            g.setColor(nc == null ? p.text : nc);
            g.setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 20f));
            g.drawString(nick, tx, 64);
            String say = tr("cos.sample");
            g.setFont(UIManager.getFont("Label.font").deriveFont(13.5f));
            int tw = g.getFontMetrics().stringWidth(say);
            g.setColor(Trinkets.bubble(worn(Cosmetics.BUBBLE), p.accent));
            g.fillRoundRect(tx, 80, tw + 24, 34, 16, 16);
            g.setColor(Color.WHITE);
            g.drawString(say, tx + 12, 102);
            String cape = worn(Cosmetics.CAPE);
            if (cape != null) Trinkets.cape(cape, h - 54).paintIcon(this, g, w - (left > 0 ? 82 : 96), 25);
            g.dispose();
        }
    }

    private final class Tile extends JComponent {
        private final String slot;
        private final Cosmetics.Item item;
        private boolean hover;

        /** {@code item} null: нічого не вдягати. */
        Tile(String slot, Cosmetics.Item item) {
            this.slot = slot;
            this.item = item;
            setPreferredSize(new Dimension(TILE_W, TILE_H));
            final boolean own = item == null || item.own;
            String name = name();
            setToolTipText(own ? name : name + ". " + (!item.sale ? tr("cos.buy.no") : item.price > 0 ? tr("cos.price", item.price) : tr("cos.locked")));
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
                    if (!SwingUtilities.isLeftMouseButton(e) || !contains(e.getPoint())) return;
                    String slot = Tile.this.slot, id = Tile.this.item == null ? "" : Tile.this.item.id;
                    if (!own) locked(d, nick, Tile.this.item);
                    else if (!id.equals(mine.on.containsKey(slot) ? mine.on.get(slot) : "")) wear(slot, id);
                    else if (!id.isEmpty()) wear(slot, ""); // ще раз по вдягнутому: зняти
                }
            });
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

        private String name() {
            return item == null ? tr("cos.none." + slot) : tr("cos.item." + item.id);
        }

        private String was = "";
        /** Бліда картинка з минулого малювання: під час прокрутки вона та сама. */
        private java.awt.image.BufferedImage pale;

        private String state() {
            return on() + "|" + (item != null && item.id.equals(Cosmetics.trial().get(slot)));
        }

        /** Вдягнуте чи приміряне змінилось: перемалюватись, лише якщо це про цю плитку. */
        void fresh() {
            if (!state().equals(was)) repaint();
        }

        private boolean on() {
            String now = now(slot);
            return item == null ? now == null : item.id.equals(now);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            was = state();
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight(), cx = w / 2;
            boolean shut = item != null && !item.own, test = shut && item.id.equals(Cosmetics.trial().get(slot));
            // доступне: яскраве, з помітною рамкою; недоступне: майже без тла, бліде і з замком
            com.gummer.launcher.look.Edge.pill(g, 1, 1, w - 2, h - 2, 16, shut ? hover ? p.surface2 : p.surface : hover ? p.surface3 : p.surface2,
                    on() || test ? p.accentText : shut || item == null ? p.line : p.text3, on() || test ? 2 : 1);
            if (item != null) pale = faded(g, shut && !test && !hover ? .6f : 1f, w, h, Glide.paints(this) ? pale : null, b -> picture(b, slot, item.id, nick, cx, 10, w, shut && !hover ? null : this));
            g.setColor(on() ? p.text : shut ? p.text3 : p.text2);
            g.setFont(Fonts.derive(UIManager.getFont("Label.font"), on() ? Font.BOLD : Font.PLAIN, 11.5f));
            FontMetrics fm = g.getFontMetrics();
            if (item == null) { // 23.12.2026: «Без прикрас» жирним в один рядок торкалось країв плитки
                String[] ws = name().split(" ");
                for (int i = 0, y = h / 2 + 4 - (ws.length - 1) * 8; i < ws.length; i++, y += 16) g.drawString(ws[i], cx - fm.stringWidth(ws[i]) / 2, y);
                g.dispose();
                return;
            }
            // 25.12.2026: «Синій вогонь» жирним не вміщався: спершу трохи менший шрифт, а вже потім три крапки
            for (float f = 11f; f >= 10f && fm.stringWidth(name()) > w - 8; f -= .5f) fm = g.getFontMetrics(g.getFont().deriveFont(f));
            g.setFont(fm.getFont());
            String t = HubView.cut(name(), fm, w - 8);
            g.drawString(t, cx - fm.stringWidth(t) / 2, shut && item.price > 0 && item.sale ? h - 21 : h - 12);
            if (shut && item.price > 0 && item.sale) price(g, cx, h - 7, w - 12, item.full, item.price, p.text2);
            else if (shut) lock(g, cx, 34);
            else if (on() && item != null) mark(g, w - 13, 13);
            g.dispose();
        }
    }

    /** Ціна з маленьким замком під назвою недоступної прикраси; саму прикрасу видно повністю. {@code y}: базова лінія. */
    static void price(Graphics2D g, int cx, int y, int room, int full, int price, Color c) {
        String text = tr("cos.uah", price);
        Font f = Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 11.5f);
        if (full > price) { // 24.12.2026: знижка: замість замка стара ціна
            Sale.prices(g, full, text, cx, y, room, f, c, Sale.RED_HOVER);
            return;
        }
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        int w = fm.stringWidth(text) + 13, x = cx - w / 2;
        Graphics2D l = (Graphics2D) g.create();
        l.translate(x + 4, y - 4);
        l.scale(.55, .55);
        l.setColor(c);
        l.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        l.draw(new java.awt.geom.Arc2D.Double(-4.5, -9, 9, 10, 0, 180, java.awt.geom.Arc2D.OPEN));
        l.fillRoundRect(-7, -3, 14, 10, 3, 3);
        l.dispose();
        g.setColor(c);
        g.drawString(text, x + 13, y);
    }

    /** Замок посередині недоступної плитки. */
    static void lock(Graphics2D g, int cx, int cy) {
        g.setColor(new Color(0, 0, 0, 150));
        g.fillOval(cx - 15, cy - 15, 30, 30);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new java.awt.geom.Arc2D.Double(cx - 4.5, cy - 8, 9, 10, 0, 180, java.awt.geom.Arc2D.OPEN));
        g.fillRoundRect(cx - 7, cy - 2, 14, 10, 3, 3);
        g.setColor(new Color(0, 0, 0, 170));
        g.fillOval(cx - 1, cy + 1, 3, 4);
    }

    /** Вдягнуто: зелений кружечок з галочкою. */
    static void mark(Graphics2D g, int cx, int cy) {
        g.setColor(LookTheme.palette().accent);
        g.fillOval(cx - 8, cy - 8, 16, 16);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawPolyline(new int[]{cx - 3, cx - 1, cx + 4}, new int[]{cy, cy + 3, cy - 3}, 3);
    }

    /** Недоступний предмет: який він, скільки коштує, «Приміряти» і кнопка, щоб написати про нього в підтримку. */
    private void locked(final Window owner, final String nick, final Cosmetics.Item i) {
        final JDialog d = DockUi.beside(owner, tr("cos.item." + i.id));
        JPanel root = DockUi.column(380);
        JComponent look = new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = DockUi.smooth(g0);
                int w = getWidth(), h = getHeight();
                com.gummer.launcher.look.Edge.pill(g, 0, 0, w, h, 18, LookTheme.palette().surface2, LookTheme.palette().line, 1);
                if (Cosmetics.BG.equals(i.slot)) {
                    g.clip(new java.awt.geom.RoundRectangle2D.Double(1, 1, w - 2, h - 2, 18, 18));
                    if (Scenes.has(i.id)) g.scale(.6, .6);
                    Trinkets.back(g, i.id, Scenes.has(i.id) ? (int) Math.ceil(w / .6) : w, Scenes.has(i.id) ? (int) Math.ceil(h / .6) : h, this);
                } else {
                    double k = 2.4;
                    g.scale(k, k);
                    picture(g, i.slot, i.id, nick, (int) (w / 2 / k), (int) ((h / k - 48) / 2), (int) (w / k), this);
                    // рамка просить кадр у своїх точках, а тут полотно збільшене: перемальовувався не той шматок, і вона стояла
                    if (Trinkets.live(i.id)) Alive.ask(this, 0, 0, w, h);
                }
                g.dispose();
            }
        };
        root.add(look, "h 160!");
        root.add(LookUi.title(tr("cos.item." + i.id), 18f), "gaptop 4");
        root.add(DockUi.plain(tr("cos.slot." + (Scenes.has(i.id) ? WIDE : i.slot)), 12.5f, false, LookTheme.palette().text3), "gaptop -8");
        final boolean sold = com.gummer.launcher.account.ShopCart.sold(i);
        if (sold) root.add(Sale.price(mine, i.full, i.price, tr("cos.price", i.price), 16f), "al left");
        StringBuilder say = new StringBuilder(tr(sold ? "cos.buy.priced" : i.sale ? "cos.buy.text" : "cos.buy.no"));
        if (i.price > 0 && "patron".equals(i.tier) && mine.patronPrice > 0) say.append("\n\n").append(tr("cos.buy.patron", mine.patronPrice));
        final Cosmetics.Kit kit = sold ? com.gummer.launcher.account.ShopCart.kit(mine, i.id) : null;
        if (kit != null && !com.skcraft.launcher.util.SharedLocale.trOr("cos.kit." + kit.id, "").isEmpty()) say.append("\n\n").append(tr("cos.buy.kit", tr("cos.kit." + kit.id), kit.price));
        else if (sold && com.gummer.launcher.account.ShopCart.part(i) != null && !"patron".equals(i.tier) && mine.setPrice > 0) say.append("\n\n").append(tr("cos.buy.set", mine.setPrice));
        root.add(DockUi.fixed(KidUi.text(say.toString(), 13.5f, false), 380));
        final boolean worn = i.id.equals(Cosmetics.trial().get(i.slot));
        JButton no = KidUi.iconButton(LookUi.secondary(new JButton(tr(worn ? "cos.try.off" : "cos.try"))), FunIcon.Kind.EYE);
        no.addActionListener(e -> {
            d.dispose();
            if (worn) {
                Cosmetics.tryOn(i.slot, null);
                tried();
            } else {
                tryOn(i);
            }
        });
        final com.gummer.launcher.ui.UiHooks.Support s = com.gummer.launcher.ui.UiHooks.support;
        if (sold) {
            JButton go = KidUi.iconButton(LookUi.primary(new JButton(tr("shop.add"))), FunIcon.Kind.SHOP);
            go.addActionListener(e -> {
                d.dispose();
                shop(java.util.Collections.singletonList(i));
            });
            root.add(DockUi.buttons(no, go));
        } else if (s == null || !i.sale) {
            root.add(DockUi.buttons(no));
        } else {
            JButton go = KidUi.iconButton(LookUi.primary(new JButton(tr("errors.writeSupport"))), FunIcon.Kind.CHAT);
            go.addActionListener(e -> {
                d.dispose();
                s.open(CommunityDock.mainWindow(), "Донат", tr("cos.buy.ask", tr("cos.item." + i.id), tr("cos.slot." + (Scenes.has(i.id) ? WIDE : i.slot)), nick));
            });
            root.add(DockUi.buttons(no, go));
        }
        DockUi.show(d, root, owner);
    }

    /**
     * Бліда картинка плитки одним шаром. 24.12.2026 (гаммер: «на заблокованих отут шапки напівпрозорі»): блідими були
     * обличчя і шапка кожне окремо, тож крізь шапку просвічувало обличчя. {@code ready}: така картинка вже є (30.12.2026:
     * під час прокрутки нова на кожну плитку щокадру коштувала 6 мс). Повертає, що намальовано; null: непрозора, без шару.
     */
    static java.awt.image.BufferedImage faded(Graphics2D g, float alpha, int w, int h, java.awt.image.BufferedImage ready, java.util.function.Consumer<Graphics2D> paint) {
        if (alpha >= 1f) {
            paint.accept(g);
            return null;
        }
        double k = Math.max(1, g.getTransform().getScaleX());
        int pw = (int) Math.ceil(w * k), ph = (int) Math.ceil(h * k);
        java.awt.image.BufferedImage im = ready;
        if (im == null || im.getWidth() != pw || im.getHeight() != ph) {
            im = new java.awt.image.BufferedImage(pw, ph, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            Graphics2D b = DockUi.smooth(im.createGraphics());
            b.scale(k, k);
            paint.accept(b);
            b.dispose();
        }
        Graphics2D on = (Graphics2D) g.create();
        on.scale(1 / k, 1 / k);
        on.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
        on.drawImage(im, 0, 0, null);
        on.dispose();
        return im;
    }

    /** Предмет на плитці шириною {@code w}: малюнок 48 точок від {@code y}. {@code c}: де рухоме просить кадри (null: стоїть). */
    static void picture(Graphics2D g, String slot, String id, String nick, int cx, int y, int w, Component c) {
        int s = 48, x = cx - s / 2;
        switch (slot) {
            case Cosmetics.FRAME:
            case Cosmetics.HAT:
                String hat = Cosmetics.HAT.equals(slot) ? id : null, frame = Cosmetics.FRAME.equals(slot) ? id : null;
                java.awt.geom.Rectangle2D.Double f = Trinkets.face(hat, frame, x, y, s);
                Trinkets.frame(g, hat, frame, x, y, s, c);
                Community.Player pl = Community.known(nick);
                AccountUi.Avatar.bare(g, nick, pl.uuid, pl.avatar, f);
                Trinkets.hat(g, hat, f, y, s, c);
                break;
            case Cosmetics.BG:
                Graphics2D b = (Graphics2D) g.create();
                b.clip(new java.awt.geom.RoundRectangle2D.Double(10, y, w - 20, s, 12, 12));
                if (Scenes.has(id)) {
                    b.translate(10, y);
                    b.scale(.34, .34);
                    Trinkets.back(b, id, (int) Math.ceil((w - 20) / .34), (int) Math.ceil(s / .34), c);
                } else {
                    Trinkets.back(b, id, w, s + 34, c);
                }
                b.dispose();
                break;
            case Cosmetics.NICK:
                g.setColor(Trinkets.nick(id));
                g.setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 24f));
                FontMetrics fm = g.getFontMetrics();
                g.drawString("Aa", cx - fm.stringWidth("Aa") / 2, y + 33);
                break;
            case Cosmetics.BUBBLE:
                g.setColor(Trinkets.bubble(id, LookTheme.palette().accent));
                g.fillRoundRect(cx - 28, y + 9, 56, 30, 16, 16);
                g.setColor(DockUi.alpha(Color.WHITE, 220));
                g.fillRoundRect(cx - 16, y + 18, 32, 4, 4, 4);
                g.fillRoundRect(cx - 16, y + 26, 20, 4, 4, 4);
                break;
            default:
                Trinkets.cape(g, id, cx - 15, y, 48);
        }
    }

    // ------------------------------------------------------------------ спільна ціль

    /** Смуга «зібрано з потрібного» для «Головної», або null: цілі немає (сервер її не віддав). */
    static JComponent goal() {
        final Cosmetics.Goal x = Cosmetics.goal();
        if (x == null) return null;
        LookTheme.Palette p = LookTheme.palette();
        DockUi.Box b = new DockUi.Box(new BorderLayout(), DockUi.alpha(Color.WHITE, 16), 18, null);
        JPanel r = new JPanel(Mig.of("insets 12 14 12 14, gap 12 6, fillx", "[][0:0:,grow,fill][]", "[]2[14!]"));
        r.setOpaque(false);
        r.add(FunIcon.label(FunIcon.Kind.HEART, 34), "spany 2");
        JPanel top = new JPanel(new BorderLayout(10, 0));
        top.setOpaque(false);
        top.add(DockUi.plain(x.title.isEmpty() ? tr("cos.goal") : x.title, 14f, true, p.text), BorderLayout.CENTER);
        top.add(DockUi.plain(tr("cos.goalOf", sum(x.have, x.cur), sum(x.need, x.cur)), 13f, false, p.text2), BorderLayout.EAST);
        r.add(top, "wmin 0");
        if (x.url.startsWith("https://")) {
            final JButton go = LookUi.primary(new JButton(tr("cos.goalHelp")));
            go.addActionListener(e -> com.skcraft.launcher.swing.SwingHelper.openURL(x.url, go));
            r.add(go, "spany 2, h 34!, wrap");
        } else {
            r.add(new JLabel(), "spany 2, wrap");
        }
        r.add(new JComponent() {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = DockUi.smooth(g0);
                int w = getWidth(), h = 10, y = (getHeight() - h) / 2;
                g.setColor(DockUi.alpha(LookTheme.palette().text3, 70));
                g.fillRoundRect(0, y, w, h, h, h);
                g.setColor(LookTheme.palette().accent);
                int f = (int) Math.round(w * Math.min(1, x.have / x.need));
                if (f > 0) g.fillRoundRect(0, y, Math.max(h, f), h, h, h);
                g.dispose();
            }
        }, "growx, h 14!");
        b.add(r);
        JPanel wide = new JPanel(new BorderLayout());
        wide.setOpaque(false);
        wide.setBorder(new javax.swing.border.EmptyBorder(8, 14, 6, 14));
        wide.add(b);
        return wide;
    }

    private static String sum(double v, String cur) {
        String n = v == Math.rint(v) ? String.valueOf((long) v) : String.format(java.util.Locale.ROOT, "%.2f", v).replace('.', ',');
        return cur.isEmpty() ? n : n + " " + cur;
    }
}
