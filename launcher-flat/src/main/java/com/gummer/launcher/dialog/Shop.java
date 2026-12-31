/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Cosmetics;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.account.ShopCart;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.ui.UiHooks;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 23.12.2026 (гаммер: «з цінами згоден, роби крамничку. Купівлю наразі здійснюємо написанням в техпідтримку - автодонат
 * зробимо окремо»): «Крамничка». Ліворуч прикраси за розділами, «Меценат» і набір, праворуч зразок з приміряним і кошик.
 * Клік по прикрасі приміряє її, клік по ціні кладе в кошик. «Оформити» відкриває звернення в підтримку з готовим списком і
 * сумою; видає прикраси творець ({@link GrantDialog}). З'явиться оплата: змінити лише {@link #order}.
 */
final class Shop {

    private static final int LEFT = 640, RIGHT = 256, COLS = 5, TILE_H = 138, BUY_H = 26, KIT_W = 268, KIT_H = 166;
    private static final String ALL = "all";
    private static Shop now;

    static {
        // видали чи забрали прикрасу, доки вікно відкрите; приміряне теж кличе слухачів, але гардероб тоді той самий
        Cosmetics.addListener(() -> SwingUtilities.invokeLater(() -> {
            if (now != null && Cosmetics.mineNow() != null && Cosmetics.mineNow() != now.mine) now.fill(Cosmetics.mineNow());
        }));
    }

    private final JDialog d;
    private final String nick;
    private final ShopCart cart;
    private final JPanel body = new JPanel(new BorderLayout());
    /** 24.12.2026: банер різдвяних знижок, доки вони діють. */
    private final JPanel sale = new JPanel(new BorderLayout());
    private final JPanel goods = new ProfileWindow.Body();
    private final JPanel cartBox = new JPanel(Mig.of("insets 12 14 14 14, wrap 1, gap 0 6, fillx, hidemode 3", "[0:0:,grow,fill]", "[][grow,fill][][][][][]"));
    private final List<JToggleButton> tabs = new ArrayList<JToggleButton>();
    private Preview preview;
    private JScrollPane scroll;
    private Cosmetics.Mine mine;
    private String group = ALL;
    /** «Мої прикраси»: лише коли сервер віддав гардероб. */
    private final JButton own = KidUi.iconButton(LookUi.secondary(new JButton(tr("shop.mine"))), FunIcon.Kind.STAR);

    static boolean isOpen() {
        return now != null && now.d.isShowing();
    }

    static void open(Window owner) {
        open(owner, null);
    }

    /** {@code group}: одразу цей розділ, null: усе. */
    static void open(Window owner, String group) {
        if (!CommunityDock.needLogin()) return;
        ServerAccount.Login me = ServerAccount.saved();
        if (me == null) return;
        if (group != null && isOpen() && now.mine != null && !now.in(group).isEmpty()) now.show(group);
        if (DockUi.raise(tr("shop.title"))) return;
        if (isOpen()) { // відкрита на місці сторінки гравця
            now.d.toFront();
            return;
        }
        new Shop(owner, me.nick, group);
    }

    /**
     * 28.12.2026 (гаммер: «коли гравець клацне на боковушки фона, на рамку, плащ ... йому відкриє магазин з тим, на що він
     * клацнув ... а не окремим вікном»): «Крамничка» всередині вікна {@code d}. Відкриває розділ прикраси {@code id} і
     * приміряє її; null: усе. {@code leave}: повернутись до того, що було у вікні.
     */
    static Shop inside(JDialog d, String slot, String id, Runnable leave) {
        if (!CommunityDock.needLogin()) return null;
        ServerAccount.Login me = ServerAccount.saved();
        if (me == null) return null;
        if (isOpen()) {
            Shop was = now;
            was.close();
            was.over(); // подія про закрите вікно прийде пізніше, коли тут уже приміряно нове
        }
        return new Shop(d, me.nick, slot, id, leave);
    }

    JPanel view() {
        return root;
    }

    /** Закрити «Крамничку», а не вікно, у якому вона відкрита. */
    private void close() {
        if (leave != null) leave.run();
        else d.dispose();
    }

    /** «Крамнички» на екрані вже немає. */
    void over() {
        if (now != null && now != this) return; // приміряне належить уже іншій «Крамничці»
        now = null;
        Wardrobe.forgetTrial(nick);
    }

    /** Відкрити і покласти в кошик. */
    static void openWith(Window owner, List<Cosmetics.Item> items) {
        ServerAccount.Login me = ServerAccount.saved();
        if (me == null) return;
        ShopCart c = isOpen() ? now.cart : new ShopCart(me.nick);
        for (Cosmetics.Item i : items) if (ShopCart.sold(i)) c.add(i.id);
        if (isOpen()) now.changed();
        open(owner);
    }

    /** Усе разом із заголовком. */
    private final JPanel root;
    /** Поле з боків, коли відкрито на місці сторінки гравця: разом рівно ширина сторінки, і вікно не міняє розміру. */
    static final int INSIDE = 15;
    /** null: своє вікно. */
    private final Runnable leave;
    /** Прикраса, з якою відкрито; {@code gone}: її не продають, і де про це сказати. */
    private final String wantSlot, want;
    private String gone;

    private Shop(Window owner, String nick, String group) {
        this(DockUi.dialog(owner, tr("shop.title"), false), nick, group, null, null);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                over();
            }
        });
        DockUi.show(d, root, owner);
    }

    private Shop(JDialog d, String nick, String slot, String id, Runnable leave) {
        this.d = d;
        this.nick = nick;
        this.leave = leave;
        wantSlot = slot;
        want = id;
        cart = new ShopCart(nick);
        now = this;
        int side = leave != null ? INSIDE : 20;
        root = new JPanel(Mig.of("insets 18 " + side + " 16 " + side + ", wrap 1, gap 0 12", "[" + (LEFT + 16 + RIGHT) + "!,fill]", "[][grow,fill]"));
        root.setOpaque(false);
        JPanel top = new JPanel(new BorderLayout(12, 0));
        top.setOpaque(false);
        own.setVisible(false);
        own.addActionListener(e -> wardrobe());
        JPanel at = new JPanel(Mig.of("insets 0", "", "[36!]"));
        at.setOpaque(false);
        at.add(own);
        top.add(DockUi.head(FunIcon.Kind.SHOP, tr("shop.title"), tr("shop.note"), LEFT + 16 + RIGHT - 12 - own.getPreferredSize().width));
        top.add(at, BorderLayout.EAST);
        root.add(top);
        body.setOpaque(false);
        sale.setOpaque(false);
        sale.setVisible(false);
        root.add(body, Sale.on() ? "h 330:570:" : "h 330:520:");
        Cosmetics.Mine m = Cosmetics.mineNow();
        if (m != null) {
            fill(m);
        } else {
            body.add(new DockUi.Dots(tr("community.loading")));
        }
        load(m != null); // ціни і видане могли змінитись, доки лаунчер працює
    }

    private void load(final boolean quiet) {
        CommunityDock.background(Cosmetics::mine, m -> {
            if (now != this) return;
            if (m != null) {
                if (m != mine) fill(m);
            } else {
                failed(tr("shop.closed"));
            }
        }, ex -> {
            if (now == this && !quiet) failed(CommunityDock.errorText(ex));
        });
    }

    private void failed(String why) {
        mine = null; // «Спробувати ще раз» має зібрати вміст заново
        own.setVisible(false);
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, fill", "[center]", "push[]12[]push"));
        p.setOpaque(false);
        JComponent say = KidUi.text(why, 14f, true);
        p.add(DockUi.fixed(say, Math.min(420, DockTabs.wide(say.getFontMetrics(say.getFont()), why) + 4))); // коротке стоїть по центру
        JButton again = LookUi.primary(new JButton(tr("community.retry")));
        again.addActionListener(e -> {
            swap(new DockUi.Dots(tr("community.loading")));
            load(false);
        });
        p.add(again, "h 34!");
        swap(p);
    }

    private void swap(JComponent c) {
        body.removeAll();
        body.add(c);
        body.revalidate();
        body.repaint();
    }

    private void wardrobe() {
        if (mine == null) return;
        Wardrobe.open(leave != null ? d : d.getOwner());
        close();
    }

    // ------------------------------------------------------------------ вміст

    private void fill(Cosmetics.Mine m) {
        boolean first = mine == null;
        String is = goodsKey(m);
        if (!first && is.equals(filled)) { // вдягнули інше в «Прикрасах»: товари, ціни і кошик ті самі
            mine = m;
            preview.repaint();
            return;
        }
        filled = is;
        mine = m;
        own.setVisible(true);
        sale.removeAll();
        sale.setVisible(m.onSale());
        if (m.onSale()) sale.add(new Sale.Banner(m, null));
        sale.revalidate();
        cart.clean(m);
        if (!first) {
            int y = scroll.getVerticalScrollBar().getValue();
            goods();
            cartRows();
            SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(y));
            return;
        }
        if (want != null) {
            group = Scenes.has(want) ? Wardrobe.WIDE : wantSlot;
            Cosmetics.Item i = ShopCart.find(m, want);
            if (i == null || !in(group).contains(i)) gone = group;
            if (in(group).isEmpty()) gone = group = ALL;
        } else if (wantSlot != null && !in(wantSlot).isEmpty()) group = wantSlot;
        preview = new Preview();
        JPanel all = new JPanel(Mig.of("insets 0, gap 16 10, fill", "[" + LEFT + "!,fill][" + RIGHT + "!,fill]", "[][grow,fill]"));
        all.setOpaque(false);
        JPanel head = new JPanel(Mig.of("insets 0, wrap 1, gap 0 0, hidemode 3, fillx", "[0:0:,grow,fill]", ""));
        head.setOpaque(false);
        head.add(sale, "h " + Sale.Banner.H + "!, gapbottom 12"); // лише над прикрасами: на всю ширину він стискав кошик до одного рядка
        head.add(tabs());
        all.add(head, "aligny top");

        JPanel side = new JPanel(Mig.of("insets 0, wrap 1, gap 0 10, fill", "[grow,fill]", "[176!][grow,fill]"));
        side.setOpaque(false);
        side.add(preview, "growy");
        DockUi.Box box = new DockUi.Box(new BorderLayout(), LookTheme.palette().surface2, 18, null);
        cartBox.setOpaque(false);
        box.add(cartBox);
        side.add(box, "growy, hmin 0");
        all.add(side, "spany 2, growy, hmin 0, wrap");

        goods.setLayout(Mig.of("insets 0 0 4 0, wrap 1, gap 0 8, fillx", "[0:0:,grow,fill]", ""));
        scroll = new JScrollPane(goods, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        SmoothWheel.attach(scroll);
        all.add(scroll, "hmin 0");
        if (want != null && gone == null) Cosmetics.tryOn(wantSlot, want);
        goods();
        cartRows();
        swap(all);
        if (want != null && gone == null) SwingUtilities.invokeLater(() -> find(goods));
    }

    /** Прокрутити до прикраси, з якою відкрито. */
    private void find(Container c) {
        for (Component x : c.getComponents()) {
            if (x instanceof Tile && ((Tile) x).item.id.equals(want)) ((Tile) x).scrollRectToVisible(new Rectangle(0, 0, x.getWidth(), x.getHeight()));
            else if (x instanceof Container) find((Container) x);
        }
    }

    private String filled = "";

    /** Усе, що показує «Крамничка», крім вдягнутого. */
    private static String goodsKey(Cosmetics.Mine m) {
        StringBuilder b = new StringBuilder().append(m.patron).append('|').append(m.patronUntil).append('|').append(m.patronPrice).append('|').append(m.setPrice)
                .append('|').append(m.patronFull).append('|').append(m.setFull).append('|').append(m.off).append('|').append(m.offUntil).append('|').append(m.onSale());
        for (Cosmetics.Kit k : m.kits) b.append('|').append(k.id).append(k.price).append(k.items);
        for (Cosmetics.Item i : m.items) b.append(';').append(i.id).append(i.own).append(i.got).append(i.until).append(i.sale).append(i.price).append('/').append(i.full).append(i.tier);
        return b.toString();
    }

    private JPanel tabs() {
        LookTheme.Palette p = LookTheme.palette();
        List<String> ks = new ArrayList<String>();
        ks.add(ALL);
        for (String g : Wardrobe.GROUPS) if (!in(g).isEmpty()) ks.add(g);
        tabs.clear();
        ButtonGroup bg = new ButtonGroup();
        int sum = 0;
        for (final String k : ks) {
            JToggleButton b = ModTools.pill(p, tr("shop.tab." + k), null);
            b.setName(k);
            b.setSelected(k.equals(group));
            b.addActionListener(e -> show(k));
            bg.add(b);
            tabs.add(b);
            sum += b.getPreferredSize().width + 6;
        }
        // довші назви (англійська, більший шрифт): у два рядки, а не обрізані
        int in = sum - 6 <= LEFT ? ks.size() : (ks.size() + 1) / 2;
        JPanel r = new JPanel(Mig.of("insets 0, gap 6 6, wrap " + in + ", fillx", "", "[32!]"));
        r.setOpaque(false);
        for (JToggleButton b : tabs) r.add(b, "growx, pushx");
        return r;
    }

    private void show(String g) {
        group = g;
        for (JToggleButton b : tabs) if (b.getName().equals(g)) b.setSelected(true);
        goods();
        scroll.getVerticalScrollBar().setValue(0);
    }

    /** Що продається в розділі: нове першим, далі рухоме, вже куплене в кінці. */
    private List<Cosmetics.Item> in(String g) {
        List<Cosmetics.Item> l = new ArrayList<Cosmetics.Item>();
        for (int turn = 0; turn < 4; turn++) {
            for (Cosmetics.Item i : mine.items) {
                if (!Wardrobe.in(g, i) || !i.sale || i.price <= 0) continue;
                if ((i.forever() ? 3 : Cosmetics.fresh(i.id) ? 0 : Trinkets.moves(i.id) ? 1 : 2) == turn) l.add(i);
            }
        }
        return l;
    }

    private void goods() {
        goods.removeAll();
        if (group.equals(gone)) goods.add(DockUi.fixed(KidUi.text("«" + tr("cos.item." + want) + "». " + tr("cos.buy.no"), 13f, true), LEFT - 20), "wmin 0");
        if (group.equals(ALL)) {
            kitRows.setLayout(Mig.of("insets 0, wrap 1, gap 0 8, fillx", "[0:0:,grow,fill]", ""));
            kitRows.setOpaque(false);
            kitRows();
            if (kitRows.getComponentCount() > 0) goods.add(kitRows, "gapright 6");
            two = new JPanel(Mig.of("insets 0, gap 10 0, fillx", "[0:0:,grow,fill,sg a][0:0:,grow,fill,sg a]", "[fill]"));
            two.setOpaque(false);
            if (mine.patronPrice > 0) two.add(patron());
            if (mine.setPrice > 0) two.add(set());
            if (two.getComponentCount() > 0) goods.add(two, "gapright 6");
        }
        for (String g : Wardrobe.GROUPS) {
            if (!group.equals(ALL) && !group.equals(g)) continue;
            List<Cosmetics.Item> l = in(g);
            if (l.isEmpty()) continue;
            goods.add(DockUi.plain(tr("cos.slot." + g), 14.5f, true, LookTheme.palette().text), goods.getComponentCount() == 0 ? "" : "gaptop 6");
            JPanel r = new JPanel(Mig.of("insets 0, gap 6 8, fillx, wrap " + COLS, "[0:0:,grow,fill][0:0:,grow,fill][0:0:,grow,fill][0:0:,grow,fill][0:0:,grow,fill]", ""));
            r.setOpaque(false);
            for (Cosmetics.Item i : l) r.add(new Tile(i));
            goods.add(r, "gapright 6");
        }
        if (group.equals(ALL)) { // 30.12.2026: лише перехід на тарифи, не товар кошика
            JComponent server = HostShow.teaser(tr("shop.server"), () -> HostShow.openAny(CommunityDock.mainWindow()));
            if (server != null) goods.add(server, "gaptop 10, gapright 6");
        }
        goods.revalidate();
        goods.repaint();
    }

    private final JPanel kitRows = new JPanel();
    /** «Меценат» і звичайний набір поруч; null: сервер їх не продає. */
    private JPanel two;

    private void kitRows() {
        kitRows.removeAll();
        for (Cosmetics.Kit k : kits()) kitRows.add(kit(k));
        kitRows.revalidate();
    }

    private static JPanel banner() {
        return new DockUi.Box(Mig.of("insets 12 14 12 14, gap 12 3, fill, hidemode 3", "[][0:0:,grow,fill]", "[]0[]4[]10:push[]"), LookTheme.palette().surface2, 18, null);
    }

    static String day(long s) {
        return new SimpleDateFormat("dd.MM.yyyy").format(new Date(s * 1000));
    }

    private JPanel patron() {
        LookTheme.Palette p = LookTheme.palette();
        int n = 0;
        for (Cosmetics.Item i : mine.items) if ("patron".equals(i.tier) && Trinkets.known(i.id)) n++;
        JPanel b = banner();
        b.add(FunIcon.label(FunIcon.Kind.HEART, 38), "spany 2, aligny top");
        b.add(DockUi.plain(tr("cos.grant.patron"), 15f, true, p.text), "wrap, wmin 0");
        b.add(Sale.price(mine, mine.patronFull, mine.patronPrice, tr("shop.patron.price", mine.patronPrice), 13f), "wrap, wmin 0");
        b.add(DockUi.fixed(KidUi.text(tr("shop.patron.text", n), 12.5f, true), 272), "span 2, wrap, wmin 0");
        final boolean on = mine.patron > 0, forever = mine.patronForever(), in = cart.has(ShopCart.PATRON);
        JPanel low = new JPanel(Mig.of("insets 0, gap 8 0, fillx", "[0:0:,grow,fill][]", "[32!]"));
        low.setOpaque(false);
        low.add(DockUi.plain(!on ? "" : forever ? tr("shop.patron.forever") : tr("shop.patron.till", day(mine.patronUntil)), 12.5f, false, p.text2), "wmin 0");
        if (!forever) {
            JButton go = in ? LookUi.secondary(new JButton(tr("shop.remove"))) : LookUi.primary(new JButton(tr(on ? "shop.patron.longer" : "shop.add")));
            go.addActionListener(e -> toggle(ShopCart.PATRON));
            low.add(go, "h 32!");
        }
        b.add(low, "span 2, growx");
        return b;
    }

    private JPanel set() {
        LookTheme.Palette p = LookTheme.palette();
        Map<String, Cosmetics.Item> have = cart.parts(mine);
        JPanel b = banner();
        b.add(FunIcon.label(FunIcon.Kind.BOX, 38), "spany 2, aligny top");
        b.add(DockUi.plain(tr("shop.set.title"), 15f, true, p.text), "wrap, wmin 0");
        b.add(Sale.price(mine, mine.setFull, mine.setPrice, tr("cos.uah", mine.setPrice), 13f), "wrap, wmin 0");
        b.add(DockUi.fixed(KidUi.text(tr("shop.set.text"), 12.5f, true), 272), "span 2, wrap, wmin 0");
        JPanel four = new JPanel(Mig.of("insets 0, gap 6 0, fillx", "[grow,fill][grow,fill][grow,fill][grow,fill]", "[32!]"));
        four.setOpaque(false);
        for (String part : ShopCart.PARTS) four.add(new Part(part, have.get(part)), "growy");
        b.add(four, "span 2, growx");
        return b;
    }

    // ------------------------------------------------------------------ набір з назвою (28.12.2026)

    /** Лаунчер уміє намалювати все з набору (сервер може знати новіший) і в мене є ще не все. */
    private List<Cosmetics.Kit> kits() {
        List<Cosmetics.Kit> l = new ArrayList<Cosmetics.Kit>();
        for (Cosmetics.Kit k : mine.kits) {
            boolean known = k.price > 0 && !k.items.isEmpty() && !com.skcraft.launcher.util.SharedLocale.trOr("cos.kit." + k.id, "").isEmpty();
            for (String id : k.items) known &= Trinkets.known(id) && ShopCart.find(mine, id) != null;
            if (known && !ShopCart.left(mine, k).isEmpty()) l.add(k);
        }
        return l;
    }

    /** Увесь набір на гравцеві: фон, аватарка в рамці і шапці, плащ. Рухається під мишею, як і плитки. */
    private final class KitArt extends JComponent {
        private final Cosmetics.Kit kit;
        private boolean hover;

        KitArt(Cosmetics.Kit k) {
            kit = k;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(tr("cos.try"));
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
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) tryKit(kit);
                }
            });
        }

        private String of(String slot) {
            for (String id : kit.items) if (ShopCart.find(mine, id).slot.equals(slot)) return id;
            return null;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            int w = getWidth(), h = getHeight(), size = 96, y = h - size - 12;
            Component live = hover ? this : null;
            Shape clip = g.getClip();
            g.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, 16, 16));
            String bg = of(Cosmetics.BG), hat = of(Cosmetics.HAT), frame = of(Cosmetics.FRAME), cape = of(Cosmetics.CAPE);
            if (bg != null) {
                Graphics2D s = (Graphics2D) g.create();
                double k = Scenes.has(bg) ? .67 : 1;
                s.scale(k, k);
                Trinkets.back(s, bg, (int) Math.ceil(w / k), (int) Math.ceil(h / k), null);
                s.dispose();
            }
            g.setClip(clip);
            Community.Player pl = Community.known(nick);
            java.awt.geom.Rectangle2D.Double f = Trinkets.face(hat, frame, 12, y, size);
            Trinkets.frame(g, hat, frame, 12, y, size, live);
            AccountUi.Avatar.bare(g, nick, pl.uuid, pl.avatar, f);
            Trinkets.hat(g, hat, f, y, size, live);
            if (cape != null) Trinkets.cape(cape, 78).paintIcon(this, g, 12 + size + 10, h - 78 - 16);
            if (hover) Alive.ask(this, 0, 0, w, h);
            g.dispose();
        }
    }

    private boolean tried(Cosmetics.Kit k) {
        for (String id : k.items) if (!id.equals(Cosmetics.trial().get(ShopCart.find(mine, id).slot))) return false;
        return true;
    }

    private void tryKit(Cosmetics.Kit k) {
        boolean off = tried(k);
        for (String id : k.items) {
            Cosmetics.Item i = ShopCart.find(mine, id);
            Cosmetics.tryOn(i.slot, off ? null : id);
        }
        changed();
    }

    private JPanel kit(final Cosmetics.Kit k) {
        LookTheme.Palette p = LookTheme.palette();
        final List<Cosmetics.Item> left = ShopCart.left(mine, k);
        boolean all = left.size() == k.items.size(), have = true;
        int apart = 0, full = 0;
        for (Cosmetics.Item i : left) {
            apart += i.price;
            full += i.full;
            have &= cart.has(i.id);
        }
        final boolean in = have;
        JPanel b = new DockUi.Box(Mig.of("insets 10 10 10 14, gap 14 0, fill", "[" + KIT_W + "!,fill][0:0:,grow,fill]", "[" + KIT_H + "!,fill]"), p.surface2, 18, null);
        b.add(new KitArt(k));
        JPanel r = new JPanel(Mig.of("insets 4 0 2 0, wrap 1, gap 0 4, fill", "[0:0:,grow,fill]", "[][][]push[38!]"));
        r.setOpaque(false);
        String name = tr("cos.kit." + k.id);
        JLabel title = DockUi.plain(tr("shop.kit.title", name), 16f, true, p.text);
        title.setToolTipText(name);
        r.add(title, "wmin 0");
        int price = all ? Math.min(k.price, apart) : apart;
        // без наліпки з відсотком: під час свят тут складаються дві знижки, і її «-25%» було б неправдою
        JPanel cost = new JPanel(Mig.of("insets 0, gap 6 0", "[][]", "[center]"));
        cost.setOpaque(false);
        if (full > price) cost.add(Sale.struck(String.valueOf(full), 14.5f));
        cost.add(DockUi.plain(tr("cos.uah", price), 15.5f, true, full > price ? Sale.RED_HOVER : p.accentText));
        r.add(cost, "al left, wmin 0");
        r.add(DockUi.fixed(KidUi.text(tr("cos.kit." + k.id + ".text") + (all ? "" : " " + tr("shop.kit.rest")), 12.5f, true), LEFT - KIT_W - 44), "wmin 0");
        JButton go = in ? LookUi.secondary(new JButton(tr("shop.remove"))) : LookUi.primary(new JButton(tr(all ? "shop.kit.add" : "shop.add")));
        go.addActionListener(e -> {
            for (Cosmetics.Item i : left) {
                if (in) cart.remove(i.id);
                else cart.add(i.id);
            }
            changed();
        });
        JButton on = LookUi.secondary(new JButton(tr(tried(k) ? "cos.try.off" : "cos.try")));
        on.addActionListener(e -> tryKit(k));
        r.add(DockUi.buttons(on, go));
        b.add(r);
        return b;
    }

    /** Частина набору: є в кошику чи ще обрати; клік веде в її розділ. */
    private final class Part extends JComponent {
        private final String name;
        private final boolean done;
        private boolean hover;

        Part(final String part, Cosmetics.Item i) {
            name = tr("shop.part." + part);
            done = i != null;
            setToolTipText(i == null ? tr("shop.part.pick") : Wardrobe.name(i));
            // ширина за словом: «Background» довше за «Hat» і в чверть картки не вміщається
            setPreferredSize(new Dimension(DockTabs.wide(getFontMetrics(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 11.5f)), name) + 12, 32));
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
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) Shop.this.show("color".equals(part) ? Cosmetics.NICK : part);
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight();
            com.gummer.launcher.look.Edge.pill(g, 0, 0, w, h, 12, hover ? p.surface3 : p.surface, done ? p.accentText : p.line, 1);
            g.setFont(Fonts.derive(UIManager.getFont("Label.font"), done ? Font.BOLD : Font.PLAIN, 11.5f));
            g.setColor(done ? p.text : p.text2);
            FontMetrics fm = g.getFontMetrics();
            String t = HubView.cut(name, fm, w - 8);
            g.drawString(t, (w - fm.stringWidth(t)) / 2, (h + fm.getAscent() - fm.getDescent()) / 2);
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ кошик

    private void toggle(String id) {
        if (cart.has(id)) cart.remove(id);
        else cart.add(id);
        changed();
    }

    /** Кошик змінився: рахунок, позначки на плитках, частини набору. */
    private void changed() {
        if (mine == null) return;
        cartRows();
        if (group.equals(ALL)) kitRows();
        if (group.equals(ALL) && two != null && (mine.patronPrice > 0 || mine.setPrice > 0)) {
            two.removeAll();
            if (mine.patronPrice > 0) two.add(patron());
            if (mine.setPrice > 0) two.add(set());
            two.revalidate();
        }
        body.repaint();
    }

    private void cartRows() {
        LookTheme.Palette p = LookTheme.palette();
        cartBox.removeAll();
        List<Cosmetics.Item> items = cart.items(mine);
        ShopCart.Sum s = cart.sum(mine);
        int n = items.size() + (cart.has(ShopCart.PATRON) ? 1 : 0);
        JPanel head = new JPanel(new BorderLayout(8, 0));
        head.setOpaque(false);
        head.add(DockUi.plain(n == 0 ? tr("shop.cart") : tr("shop.cart") + " · " + n, 14.5f, true, p.text));
        if (n > 0) {
            JButton no = CommunityDock.flat(new JButton(tr("shop.cart.clear")));
            no.setFont(no.getFont().deriveFont(12f));
            no.setForeground(p.text2);
            no.setMargin(new Insets(0, 4, 0, 0));
            no.addActionListener(e -> {
                cart.clear();
                changed();
            });
            head.add(no, BorderLayout.EAST);
        }
        cartBox.add(head, "h 24!");
        if (n == 0) {
            cartBox.add(DockUi.fixed(KidUi.text(tr("shop.cart.empty"), 13f, true), RIGHT - 28), "aligny top, wmin 0");
        } else {
            JPanel rows = new ProfileWindow.Body();
            rows.setLayout(Mig.of("insets 0, wrap 1, gap 0 2, fillx", "[0:0:,grow,fill]", ""));
            if (cart.has(ShopCart.PATRON)) rows.add(row(ShopCart.PATRON, tr("cos.grant.patron"), tr("shop.cart.month"), mine.patronPrice, mine.patronFull));
            for (Cosmetics.Item i : items) rows.add(row(i.id, Wardrobe.name(i), tr("cos.slot." + (Scenes.has(i.id) ? Wardrobe.WIDE : i.slot)), i.price, i.full));
            JScrollPane sp = new JScrollPane(rows, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            sp.setBorder(BorderFactory.createEmptyBorder());
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            SmoothWheel.attach(sp);
            cartBox.add(sp, "hmin 40");
            int saved = saved(items);
            if (saved > 0) cartBox.add(sum(tr("shop.cart.xmas"), "-" + tr("cos.uah", saved), 12.5f, true, Sale.RED_HOVER));
            if (s.off > 0) cartBox.add(sum(tr("shop.cart.set"), "-" + tr("cos.uah", s.off), 12.5f, false, p.accentText));
            cartBox.add(sum(tr("shop.cart.total"), tr("cos.uah", s.total), 16f, true, p.text));
            JButton go = KidUi.iconButton(LookUi.primary(new JButton(tr("shop.cart.go"))), FunIcon.Kind.CHAT);
            go.setEnabled(UiHooks.support != null);
            go.addActionListener(e -> order());
            cartBox.add(go, "h 36!, gaptop 2");
            cartBox.add(DockUi.fixed(KidUi.text(tr("shop.cart.note"), 11.5f, true), RIGHT - 28), "wmin 0");
        }
        cartBox.revalidate();
        cartBox.repaint();
    }

    /** Скільки зекономила знижка на всьому в кошику. */
    private int saved(List<Cosmetics.Item> items) {
        int n = cart.has(ShopCart.PATRON) ? mine.patronFull - mine.patronPrice : 0;
        for (Cosmetics.Item i : items) n += i.full - i.price;
        return n;
    }

    private static JPanel sum(String what, String how, float size, boolean bold, Color c) {
        JPanel r = new JPanel(new BorderLayout(8, 0));
        r.setOpaque(false);
        r.add(DockUi.plain(what, size, bold, c));
        r.add(DockUi.plain(how, size, true, c), BorderLayout.EAST);
        return r;
    }

    private JPanel row(final String id, String name, String sub, int price, int full) {
        LookTheme.Palette p = LookTheme.palette();
        JPanel r = new JPanel(Mig.of("insets 2 0 2 0, gap 6 0, fillx", "[0:0:,grow,fill][][20!]", "[]0[]"));
        r.setOpaque(false);
        r.add(DockUi.plain(name, 13f, true, p.text), "wmin 0");
        boolean cheaper = full > price;
        r.add(DockUi.plain(tr("cos.uah", price), 13f, cheaper, cheaper ? Sale.RED_HOVER : p.text), cheaper ? "al right" : "spany 2");
        JButton x = CommunityDock.flat(new JButton(DockUi.cross(10)));
        x.setToolTipText(tr("shop.remove"));
        x.getAccessibleContext().setAccessibleName(tr("shop.remove") + ": " + name);
        x.setMargin(new Insets(0, 0, 0, 0));
        x.addActionListener(e -> {
            cart.remove(id);
            changed();
        });
        r.add(x, "spany 2, w 20!, h 24!, wrap");
        r.add(DockUi.plain(sub, 11.5f, false, p.text3), "wmin 0");
        if (cheaper) r.add(Sale.struck(tr("cos.uah", full), 11.5f), "al right");
        return r;
    }

    /** Звернення в підтримку з готовим списком. Кошик порожніє, лише коли його справді надіслано. */
    private void order() {
        UiHooks.Support s = UiHooks.support;
        if (s == null || mine == null || cart.isEmpty()) return;
        s.open(GameOverlay.owner(CommunityDock.mainWindow()), "Донат", orderText(cart, mine, nick));
        SupportDialog.order(() -> {
            cart.clear();
            if (now == null) return;
            if (now != this) now.cart.clear();
            now.close();
        }, d);
    }

    static String orderText(ShopCart cart, Cosmetics.Mine mine, String nick) {
        StringBuilder b = new StringBuilder();
        if (cart.has(ShopCart.PATRON)) b.append("- ").append(tr("shop.order.patron", mine.patronPrice)).append('\n');
        for (Cosmetics.Item i : cart.items(mine)) {
            b.append("- ").append(tr("shop.order.line", tr("cos.slot." + (Scenes.has(i.id) ? Wardrobe.WIDE : i.slot)), Wardrobe.name(i), i.price)).append('\n');
        }
        ShopCart.Sum s = cart.sum(mine);
        if (s.off > 0) b.append("- ").append(tr("shop.order.set", s.off)).append('\n');
        if (mine.onSale()) b.append(tr("shop.order.xmas", mine.off)).append('\n');
        return tr("shop.order.hi") + "\n" + b + "\n" + tr("shop.order.end", s.total, nick);
    }

    // ------------------------------------------------------------------ плитка

    /** Приміряли інше в місці {@code slot}: перемалювати лише плитки цього місця. */
    private static void tried(Container c, String slot) {
        for (Component x : c.getComponents()) {
            if (x instanceof Tile) {
                if (((Tile) x).item.slot.equals(slot)) x.repaint();
            } else if (x instanceof Container) {
                tried((Container) x, slot);
            }
        }
    }

    private final class Tile extends JComponent {
        private final Cosmetics.Item item;
        private final String name;
        /** 0: миші немає, 1: над прикрасою, 2: над ціною. */
        private int hover;

        Tile(Cosmetics.Item i) {
            item = i;
            name = Wardrobe.name(i);
            setPreferredSize(new Dimension(118, TILE_H));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("");
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    set(e.getY() >= TILE_H - BUY_H - 8 ? 2 : 1);
                }

                @Override
                public void mouseEntered(MouseEvent e) {
                    mouseMoved(e);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    set(0);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e) || !contains(e.getPoint())) return;
                    if (e.getY() >= TILE_H - BUY_H - 8 && !item.forever()) toggle(item.id);
                    else tryOn();
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        private void set(int h) {
            if (hover == h) return;
            hover = h;
            repaint();
        }

        private void tryOn() {
            boolean on = item.id.equals(Cosmetics.trial().get(item.slot));
            Cosmetics.tryOn(item.slot, on ? null : item.id);
            if (group.equals(ALL) && !mine.kits.isEmpty()) kitRows(); // «Приміряти» чи «Зняти»
            preview.repaint();
            tried(goods, item.slot);
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            if (item.forever()) return name + ". " + tr("shop.have");
            if (e.getY() >= TILE_H - BUY_H - 8) return tr(cart.has(item.id) ? "shop.remove" : "shop.add");
            String more = item.until > 0 ? tr("shop.till", day(item.until)) : "patron".equals(item.tier) ? tr("shop.inPatron") : "";
            return name + (more.isEmpty() ? "" : ". " + more);
        }

        @Override
        public javax.accessibility.AccessibleContext getAccessibleContext() {
            if (accessibleContext == null) {
                accessibleContext = new AccessibleJComponent() {
                };
                accessibleContext.setAccessibleName(name + ", " + tr("cos.uah", item.price));
            }
            return accessibleContext;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight(), cx = w / 2;
            boolean on = item.id.equals(Cosmetics.trial().get(item.slot)), in = cart.has(item.id), mineNow = item.forever();
            // 29.12.2026 (гаммер: «дроп фпс при скролі крамнички»): згладжені фігури плиток брали 59% кожного кадру прокрутки
            com.gummer.launcher.look.RoundBg.pill(g, 1, 1, w - 2, h - 2, 16, hover == 1 ? p.surface3 : p.surface2, on ? p.accentText : p.line, on ? 2 : 1);
            double k = 1.25;
            Graphics2D s = (Graphics2D) g.create();
            s.scale(k, k);
            boolean moving = Trinkets.moves(item.id) && (hover > 0 || on);
            Wardrobe.picture(s, item.slot, item.id, nick, (int) Math.round(cx / k), 8, (int) (w / k), moving ? this : null);
            s.dispose();
            if (moving) Alive.ask(this, 0, 0, w, h); // малюнок просить кадр у своїх точках, а полотно збільшене
            if ("patron".equals(item.tier) && !mineNow) new FunIcon(FunIcon.Kind.HEART, 14).paintIcon(this, g, w - 21, 8);
            Font f = UIManager.getFont("Label.font");
            g.setFont(Fonts.derive(f, on ? Font.BOLD : Font.PLAIN, 12.5f));
            g.setColor(p.text);
            FontMetrics fm = g.getFontMetrics();
            String t = HubView.cut(name, fm, w - 10);
            g.drawString(t, cx - fm.stringWidth(t) / 2, h - BUY_H - 16);
            int by = h - BUY_H - 7;
            boolean cheaper = item.full > item.price && !mineNow;
            if (cheaper) Sale.tag(g, 6, 6, Sale.percent(mine), 11f);
            // 24.12.2026 (гаммер: «в магазині зроби кнопки покупки зеленими - забагато червоного вийшло»): купити - зелена,
            // а те, що вже в кошику, - темна із зеленою рамкою і галочкою, щоб їх не плутати
            if (!mineNow) {
                com.gummer.launcher.look.RoundBg.pill(g, 8, by, w - 16, BUY_H, 12, in ? hover == 2 ? p.surface3 : p.surface : hover == 2 ? p.accentHover : p.accent, in ? p.accentText : p.accentHover, in ? 1.5 : 1);
            }
            g.setFont(Fonts.derive(f, Font.BOLD, 12f));
            fm = g.getFontMetrics();
            String price = mineNow ? tr("shop.have") : hover == 2 && !in ? tr("shop.add") : tr("cos.uah", item.price);
            int pw = fm.stringWidth(price) + (in ? 14 : 0), px = cx - pw / 2, py = by + (BUY_H + fm.getAscent() - fm.getDescent()) / 2;
            g.setColor(mineNow ? p.text3 : in ? p.accentText : p.onAccent);
            if (cheaper && !in && hover != 2) {
                Sale.prices(g, item.full, price, cx, py, w - 26, Fonts.derive(f, Font.BOLD, 13f), new Color(0xD5F0C6), p.onAccent);
                g.dispose();
                return;
            }
            if (in) {
                g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int cy = by + BUY_H / 2;
                g.drawPolyline(new int[]{px, px + 3, px + 8}, new int[]{cy, cy + 3, cy - 4}, 3);
                px += 14;
            }
            g.drawString(price, px, py);
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ зразок

    /** Твоя аватарка, нік, повідомлення і плащ на твоєму фоні: приміряне, а решта те, що вдягнуто зараз. */
    private final class Preview extends JComponent {

        private String worn(String slot) {
            String t = Cosmetics.trial().get(slot);
            return t != null ? t : mine.on.get(slot);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight();
            g.setColor(p.surface2);
            g.fillRoundRect(0, 0, w, h, 20, 20);
            Shape clip = g.getClip();
            g.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, w, h, 20, 20));
            String bg = worn(Cosmetics.BG);
            if (bg != null && Scenes.has(bg)) {
                Graphics2D s = (Graphics2D) g.create();
                double k = .6;
                s.scale(k, k);
                Trinkets.back(s, bg, (int) Math.ceil(w / k), (int) Math.ceil(h / k), null);
                s.dispose();
                Alive.ask(this, 0, 0, w, h);
            } else {
                Trinkets.back(g, bg, w, h, this);
            }
            g.setClip(clip);
            String cape = worn(Cosmetics.CAPE), hat = worn(Cosmetics.HAT), frame = worn(Cosmetics.FRAME);
            int size = 84, cw = cape == null ? 0 : 58, ax = (w - size - cw) / 2, ay = 14;
            Community.Player pl = Community.known(nick);
            java.awt.geom.Rectangle2D.Double f = Trinkets.face(hat, frame, ax, ay, size);
            Trinkets.frame(g, hat, frame, ax, ay, size, this);
            AccountUi.Avatar.bare(g, nick, pl.uuid, pl.avatar, f);
            Trinkets.hat(g, hat, f, ay, size, this);
            if (cape != null) Trinkets.cape(cape, 72).paintIcon(this, g, ax + size + 14, ay + 6);
            Font font = UIManager.getFont("Label.font");
            g.setFont(Fonts.derive(font, Font.BOLD, 16f));
            FontMetrics fm = g.getFontMetrics();
            String n = HubView.cut(nick, fm, w - 24);
            int nw = fm.stringWidth(n);
            if (bg != null) { // на строкатому фоні нік читається лише на підкладці
                g.setColor(DockUi.alpha(new Color(p.bg.getRGB()), 170));
                g.fillRoundRect((w - nw) / 2 - 8, 105, nw + 16, 24, 12, 12);
            }
            Color nc = Trinkets.nick(worn(Cosmetics.NICK));
            g.setColor(nc == null ? p.text : nc);
            g.drawString(n, (w - nw) / 2, 123);
            g.setFont(font.deriveFont(13f));
            fm = g.getFontMetrics();
            String say = tr("shop.say");
            int sw = fm.stringWidth(say) + 22;
            g.setColor(Trinkets.bubble(worn(Cosmetics.BUBBLE), p.accent));
            g.fillRoundRect((w - sw) / 2, 136, sw, 28, 14, 14);
            g.setColor(Color.WHITE);
            g.drawString(say, (w - sw) / 2 + 11, 136 + (28 + fm.getAscent() - fm.getDescent()) / 2);
            g.dispose();
        }
    }
}
