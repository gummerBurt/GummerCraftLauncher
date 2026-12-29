/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.RoundBg;
import com.gummer.launcher.look.Still;

import com.gummer.launcher.account.Cosmetics;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * Сторінка гравця ({@link ProfilePage}) окремим вікном, завжди одним.
 *
 * <p>21.12.2026 вона відкривалась у панелі поруч з розділом. 22.12.2026 гаммер: «Сторінки гравців мають завжди ставати
 * окремим вікном - хуйова ідея сторінку гравця ділити з чатом». Інший гравець показується в тому самому вікні, без
 * нового. Перехід зі сторінки на сторінку і з «Акаунта ГК» дає кнопку, щоб повернутись.</p>
 */
final class ProfileWindow implements ProfilePage.Host {

    private static ProfileWindow now;

    static {
        // гравець змінив чи приміряв прикрасу, доки його сторінка відкрита. 24.12.2026 (гаммер: «Достатньо ж щоб перемалювався
        // лише елемент котрий я міняю»): раніше сторінка збиралась з нуля, з крапками завантаження і прокруткою нагору
        com.gummer.launcher.account.Cosmetics.addListener(() -> SwingUtilities.invokeLater(() -> {
            if (now == null || !now.d.isShowing() || now.gate.held()) return;
            now.page.dress();
            String back = now.page.back();
            if (java.util.Objects.equals(back, now.backWas)) return;
            now.backWas = back;
            now.resize(); // ширина вікна за новим фоном
            now.d.getContentPane().repaint();
        }));
    }

    /** Крок анімації, з яким намальовано смугу з кнопкою. */
    private long barAt = -1;
    private final JDialog d;
    /** Гравці, зі сторінок яких прийшли сюди. */
    private final java.util.ArrayDeque<String> before = new java.util.ArrayDeque<String>();
    private final JPanel body = new Body();
    private final JScrollPane sp = new JScrollPane(body, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER) {
        /** Підказка на фоні гравця. */
        @Override
        public String getToolTipText(MouseEvent e) {
            return onBack(e) ? ProfilePage.shopTip(Cosmetics.BG, page.back()) : null;
        }
    };
    /**
     * Смуга з кнопкою «Повернутись». 29.12.2026 (гаммер: «кнопка "Повернутись до" опиняється посеред сторінки»): відступ був
     * рамкою, яку міняли посеред розкладки вікна, і після переходу з широкої сторінки на вузьку залишався старий.
     */
    private final JPanel bar = new JPanel(null) {
        @Override
        public Dimension getPreferredSize() {
            return new Dimension(0, getComponentCount() == 0 ? 0 : 12 + getComponent(0).getPreferredSize().height);
        }

        @Override
        public void doLayout() {
            if (getComponentCount() == 0) return;
            Dimension b = getComponent(0).getPreferredSize();
            int x = left();
            getComponent(0).setBounds(x, 12, Math.max(0, Math.min(b.width, getWidth() - x - 20)), b.height);
        }
    };
    private final DotsGate gate = new DotsGate(sp);
    private ProfilePage page;
    /** Фон, з яким сторінку намальовано. */
    private String backWas;
    /** Відкрито з «Акаунта ГК». */
    private boolean account;

    /** 28.12.2026: сторінка гравця одразу на стіні (клік по сповіщенню про запис на ній). */
    static void openWall(Window from, String nick) {
        open(from, nick);
        if (now != null && now.page.nick.equalsIgnoreCase(nick)) now.page.toWall();
    }

    static void open(Window from, final String nick) {
        if (nick == null || nick.isEmpty()) return;
        boolean mine = from instanceof ServerAccountDialog;
        if (mine) {
            // «Моя публічна сторінка нехай закриває аккаунт гк, але нехай там буде кнопка "повернутись"»; з незбереженим
            // скіном гравець може залишитись в акаунті
            Window up = from.getOwner();
            if (!((ServerAccountDialog) from).leave()) return;
            from = up;
        }
        from = GameOverlay.owner(from);
        if (now != null && now.d.isShowing()) {
            boolean inside = false; // клік у самій сторінці чи у вікні, відкритому з неї
            for (Window w = from; w != null; w = w.getOwner()) inside |= w == now.d;
            if (inside || now.d.getOwner() == from) {
                if (!inside) {
                    now.before.clear();
                    now.account = mine;
                }
                if (!now.page.nick.equalsIgnoreCase(nick)) {
                    if (inside) now.before.push(now.page.nick);
                    now.put(nick);
                } else {
                    now.leaveShop();
                    now.back();
                }
                now.d.toFront();
                return;
            }
        }
        if (now != null) now.d.dispose();
        now = new ProfileWindow(from, mine, nick);
    }

    private ProfileWindow(Window owner, boolean account, String nick) {
        this.account = account;
        d = DockUi.dialog(owner, nick, false);
        body.setLayout(new LayoutManager() { // сторінка посередині: з широким фоном вікно ширше за неї
            @Override
            public void addLayoutComponent(String name, Component c) {
            }

            @Override
            public void removeLayoutComponent(Component c) {
            }

            @Override
            public Dimension preferredLayoutSize(Container p) {
                return p.getComponentCount() == 0 ? new Dimension() : p.getComponent(0).getPreferredSize();
            }

            @Override
            public Dimension minimumLayoutSize(Container p) {
                return new Dimension();
            }

            @Override
            public void layoutContainer(Container p) {
                if (p.getComponentCount() == 0) return;
                int w = Math.min(p.getWidth(), p.getComponent(0).getPreferredSize().width);
                p.getComponent(0).setBounds((p.getWidth() - w) / 2, 0, w, p.getHeight());
                beside = (p.getWidth() - w) / 2;
                bar.doLayout();
            }
        });
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getVerticalScrollBar().setUnitIncrement(24);
        SmoothWheel.attach(sp);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        bar.setOpaque(false);
        // 22.12.2026 (гаммер: «фон не до самого верху, виправ»): фон сторінки малює все вікно, і смуга з «Повернутись» теж
        // на ньому; з прокруткою він їде разом зі сторінкою
        root = new JPanel(new BorderLayout()) {
            /** Широкий фон закриває все вікно: того, що під ним, не малювати. */
            @Override
            public boolean isOpaque() {
                return covered() || super.isOpaque();
            }

            @Override
            public void paint(Graphics g) {
                if (old && drawOld(g)) return;
                Rectangle c = g.getClipBounds();
                if (c == null || c.contains(0, 0, getWidth(), getHeight())) {
                    double[] f = Still.fractionOf(g);
                    if (f != null) live = f;
                }
                super.paint(g);
            }

            /** Доки видно стару сторінку, усе малюється звідси, а клацати невидиму нову не можна. */
            @Override
            protected boolean isPaintingOrigin() {
                return old;
            }

            @Override
            public boolean contains(int x, int y) {
                return !old && super.contains(x, y);
            }

            private boolean covered() {
                return shop == null && page != null && !gate.held() && page.wide();
            }

            @Override
            protected void paintComponent(Graphics g) {
                if (!covered()) super.paintComponent(g);
                if (shop == null && page != null && !gate.held()) page.paintBack(g, this, sp.getVerticalScrollBar().getValue());
            }
        };
        sp.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE); // інакше зсувались би готові пікселі разом з фоном
        // 23.12.2026: тут перемальовувалось усе вікно, і кожен крок прокрутки малював сторінку двічі. Саму сторінку малює
        // прокрутка, а широкий фон стоїть на місці: смузі з кнопкою вистачає нового кроку анімації
        sp.getVerticalScrollBar().addAdjustmentListener(e -> {
            if (page == null || !page.hasBack() || !bar.isVisible() || page.wide() && barAt == Alive.now()) return;
            barAt = Alive.now();
            root.repaint(0, 0, root.getWidth(), bar.getHeight());
        });
        MouseAdapter look = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                e.getComponent().setCursor(onBack(e) ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                e.getComponent().setCursor(null);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && onBack(e)) shop(Cosmetics.BG, page.back());
            }
        };
        for (JComponent c : new JComponent[]{sp, root}) { // смуга з «Повернутись» теж на фоні
            c.addMouseListener(look);
            c.addMouseMotionListener(look);
        }
        ToolTipManager.sharedInstance().registerComponent(sp);
        d.getRootPane().registerKeyboardAction(e -> { // Esc у «Крамничці» повертає на сторінку
            if (MenuSelectionManager.defaultManager().getSelectedPath().length > 0) MenuSelectionManager.defaultManager().clearSelectedPath();
            else if (shop != null) leaveShop();
            else d.dispose();
        }, KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                Shop s = shop;
                shop = null;
                if (s != null) s.over();
            }
        });
        gate.again = () -> {
            if (!old) gate.repaint();
            else if (System.nanoTime() - oldAt > WAIT_NS) root.repaint();
        };
        gate.opened = this::reveal;
        root.add(bar, BorderLayout.NORTH);
        root.add(gate, BorderLayout.CENTER);
        d.setContentPane(Emoji.host(root)); // 21.12.2026: кольорові емодзі в статусі, профілі, стіні
        put(nick);
        LookUi.decorate(d, owner);
        GraphicsConfiguration gc = owner != null ? owner.getGraphicsConfiguration()
                : GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
        int height = Math.min(860, LookUi.work(gc).height * 88 / 100);
        d.setMinimumSize(new Dimension(520, 360));
        wide = page.wide();
        d.setSize(width(gc), height);
        LookUi.center(d, owner);
        d.setVisible(true);
        ready = true;
    }

    // ------------------------------------------------------------------ «Крамничка» на місці сторінки (28.12.2026)

    private final JPanel root;
    /** Відкрита замість сторінки; сторінка чекає, з тією самою прокруткою. */
    private Shop shop;
    private JPanel shopBox;
    /** Вікно до «Крамнички» і з нею; null: ширини вистачало. */
    private Rectangle narrow, broad;

    /** Скільки вікна ліворуч від сторінки. */
    private int beside;

    /** Кнопка «Повернутись» рівно над лівим краєм вмісту. */
    private int left() {
        return shop != null && shopBox != null ? shop.view().getX() + Shop.INSIDE : beside + 20;
    }

    /*
     * 29.12.2026 (гаммер: «перебудова широких і вузьких сторінок багана - сторінка перезбирується на очах і прям видно, як
     * елементи стрибають на свої місця»): вікно міняло ширину одразу, кнопка переїжджала, замість сторінки були крапки, і
     * лише потім з'являлась сама сторінка. Тепер на екрані стоїть готова картинка старої сторінки (довше ніж WAIT_NS ще й з
     * крапками), доки нова не готова вся, а тоді ширина, кнопка і сторінка міняються за один кадр.
     */
    private final Still oldPic = new Still();
    private boolean old;
    private long oldAt;
    private double[] live;
    private static final long WAIT_NS = 180_000_000L;

    private void keepOld() {
        if (old || !ready || shop != null || gate.held() || !d.isShowing() || !(d.getContentPane() instanceof JComponent)) return;
        JComponent all = (JComponent) d.getContentPane(); // разом зі склом під сторінкою
        if (live != null) oldPic.fraction(live[0], live[1]);
        old = oldPic.take(all, SwingUtilities.convertPoint(all, 0, 0, d.getRootPane()), all::paint);
        oldAt = System.nanoTime();
    }

    private boolean drawOld(Graphics g) {
        Point at = SwingUtilities.convertPoint(root, 0, 0, d.getContentPane());
        Graphics2D o = (Graphics2D) g.create();
        try {
            o.translate(-at.x, -at.y);
            if (!oldPic.draw(o, d.getContentPane(), 1f)) {
                old = false; // відеопам'ять забрали: крапки, як раніше
                return false;
            }
        } finally {
            o.dispose();
        }
        if (System.nanoTime() - oldAt > WAIT_NS) {
            g.setColor(DockUi.alpha(LookTheme.palette().bg, 150));
            g.fillRect(0, 0, root.getWidth(), root.getHeight());
            int w = 116, h = 56;
            Graphics2D dots = (Graphics2D) g.create((root.getWidth() - w) / 2, (root.getHeight() - h) / 2, w, h); // на плашці: під ними текст
            RoundBg.paint(dots, w, h, 20, LookTheme.palette().surface2, LookTheme.palette().line, 1);
            DockUi.Dots.draw(dots, w, h);
            dots.dispose();
        }
        return true;
    }

    /** Нова сторінка готова: ширина вікна, кнопка і сторінка разом. */
    private void reveal() {
        old = false;
        oldPic.drop();
        Rectangle to = shop == null && page.wide() != wide ? target(page.wide()) : null;
        if (to != null && d.isShowing()) {
            // перше малювання нового розміру найдовше (сцена, картки): хай мине, доки вікно ще старе
            root.setSize(to.width - d.getInsets().left - d.getInsets().right, root.getHeight());
            root.validate();
            Still first = new Still();
            first.take(root, new Point(0, 0), root::paint);
            first.drop();
        }
        resize();
    }

    /**
     * Нове місце вікна разом з розкладкою. 28.12.2026 (гаммер: «сторінка друга наче "припасовується" на місце та їде трохи
     * вбік»): без validate перший кадр малювався у вікні нової ширини за старою розкладкою.
     */
    private void place(Rectangle r) {
        d.setBounds(r);
        d.validate();
        if (d.isShowing()) d.getRootPane().paintImmediately(0, 0, d.getRootPane().getWidth(), d.getRootPane().getHeight());
    }

    private boolean onBack(MouseEvent e) {
        return shop == null && page != null && !gate.held() && page.onBack(SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), page));
    }

    @Override
    public void shop(String slot, String id) {
        if (shop != null) return;
        shop = Shop.inside(d, slot, id, this::leaveShop);
        if (shop == null) return;
        shopBox = new JPanel(com.gummer.launcher.swing.Mig.of("insets 0, fill", "[center]", "[grow,fill]")) {
            @Override
            public void doLayout() {
                super.doLayout();
                bar.doLayout(); // кнопка над вмістом «Крамнички»
            }
        };
        shopBox.setOpaque(false);
        shopBox.add(shop.view());
        root.remove(gate);
        root.add(shopBox, BorderLayout.CENTER);
        d.setTitle(tr("shop.title"));
        back();
        Rectangle was = d.getBounds(), s = d.getGraphicsConfiguration().getBounds();
        int w = shopBox.getPreferredSize().width + d.getInsets().left + d.getInsets().right;
        broad = null;
        if (was.width < w - 10) { // кілька пікселів (товща рамка вікна на 100%) забирає бічне поле, вікно не рухається
            narrow = was;
            place(new Rectangle(Math.max(s.x + 10, Math.min(was.x + (was.width - w) / 2, s.x + s.width - w - 10)), was.y, w, was.height));
            broad = d.getBounds();
        }
        root.revalidate();
        root.repaint();
    }

    private void leaveShop() {
        if (shop == null) return;
        Shop was = shop;
        shop = null;
        was.over();
        root.remove(shopBox);
        shopBox = null;
        root.add(gate, BorderLayout.CENTER);
        d.setTitle(page.nick);
        back();
        if (d.getBounds().equals(broad)) place(narrow);
        root.revalidate();
        root.repaint();
        resize(); // приміряний фон міг залишитись
    }

    /** Вікно вже показане: фон гравця змінює його ширину. */
    private boolean ready, wide;
    /** Смуга малюнка з кожного боку широкого фону: бажана і найвужча, у якій ще щось видно. */
    private static final int SIDE = 230, SIDE_MIN = 70;

    /** Ширина вікна: сторінка, а з широким фоном ще й по смузі малюнка з боків, скільки дає екран. */
    private int width(GraphicsConfiguration gc) {
        return width(gc, wide);
    }

    private int width(GraphicsConfiguration gc, boolean wide) {
        int w = page.windowWidth() + sp.getVerticalScrollBar().getPreferredSize().width + 4 + d.getInsets().left + d.getInsets().right;
        if (!wide) return w;
        int side = Math.min(SIDE, (LookUi.work(gc).width - 40 - w) / 2);
        return side < SIDE_MIN ? w : w + 2 * side;
    }

    /**
     * 22.12.2026 (гаммер: «хто купив/отримав простий фон (як зараз) - вікно стандартне. Хто отримав/купив широкий фон - він
     * стає широким»): перейшли до гравця з іншим фоном чи змінили свій. Середина вікна залишається на місці, а ширина, яку
     * гравець обрав сам, не чіпається, доки вид фону той самий.
     */
    private void resize() {
        if (!ready || shop != null || page.wide() == wide) return;
        wide = page.wide();
        place(target(wide));
    }

    /** Де стоятиме вікно з широким чи звичайним фоном. */
    private Rectangle target(boolean wide) {
        Rectangle was = d.getBounds(), s = d.getGraphicsConfiguration().getBounds();
        int w = width(d.getGraphicsConfiguration(), wide);
        return new Rectangle(Math.max(s.x + 10, Math.min(was.x + (was.width - w) / 2, s.x + s.width - w - 10)), was.y, w, was.height);
    }

    /** Сторінка цього гравця відкрита: вивести її вперед. */
    static boolean front(String nick) {
        if (now == null || !now.d.isShowing() || !now.page.nick.equalsIgnoreCase(nick)) return false;
        now.leaveShop();
        now.d.toFront();
        return true;
    }

    /** Показати гравця в цьому вікні. */
    private void put(String nick) {
        keepOld();
        leaveShop();
        d.setTitle(nick);
        Toasts.visited("wall:" + nick);
        Toasts.visited("player:" + nick);
        page = new ProfilePage(this, nick, 20);
        page.fit(page.windowWidth());
        body.removeAll();
        body.add(page);
        back();
        body.revalidate();
        body.repaint();
        sp.getVerticalScrollBar().setValue(0);
        page.reload();
        gate.hold(() -> {
            if (!page.ready()) return false;
            backWas = page.back(); // який у гравця фон, могла сказати лише відповідь сервера; ширину під нього ставить reveal
            page.dress();
            return true;
        });
    }

    /** Кнопка назад: до попереднього гравця або в «Акаунт ГК»; прийшли нізвідки, то її немає. */
    private void back() {
        bar.removeAll();
        final String was = shop != null ? page.nick : before.peek();
        if (was != null || account) {
            JButton b = DockView.secondary(FunIcon.Kind.BACK, was != null ? tr("community.card.backTo", was) : tr("community.card.backAccount"), () -> {
                if (shop != null) {
                    leaveShop();
                } else if (was != null) {
                    before.pop();
                    put(was);
                } else {
                    d.dispose();
                    ServerAccountDialog.openMine();
                }
            });
            b.setPreferredSize(new Dimension(b.getPreferredSize().width, 32));
            bar.add(b);
        }
        bar.setVisible(bar.getComponentCount() > 0);
        bar.revalidate();
        bar.repaint();
    }

    @Override
    public Window window() {
        return d;
    }

    @Override
    public boolean alive(ProfilePage p) {
        return p == page && d.isDisplayable();
    }

    @Override
    public void close() {
        d.dispose();
    }

    @Override
    public void open(String nick) {
        if (page.nick.equalsIgnoreCase(nick)) { // змінив свій профіль
            page.reload();
            return;
        }
        before.push(page.nick);
        put(nick);
    }

    /** Ширина за вмістом, прокрутка лише вертикальна. */
    static final class Body extends JPanel implements Scrollable {
        Body() {
            setOpaque(false);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle r, int o, int dir) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle r, int o, int dir) {
            return Math.max(24, r.height - 48);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }
}
