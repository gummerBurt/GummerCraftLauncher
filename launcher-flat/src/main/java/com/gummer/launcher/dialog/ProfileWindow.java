/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookUi;

import javax.swing.*;
import java.awt.*;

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
    private final JScrollPane sp = new JScrollPane(body, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    private final JPanel bar = new JPanel(new BorderLayout());
    private final DotsGate gate = new DotsGate(sp);
    private ProfilePage page;
    /** Фон, з яким сторінку намальовано. */
    private String backWas;
    /** Відкрито з «Акаунта ГК». */
    private boolean account;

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
                bar.setBorder(new javax.swing.border.EmptyBorder(12, 20 + (p.getWidth() - w) / 2, 0, 20));
            }
        });
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getVerticalScrollBar().setUnitIncrement(24);
        SmoothWheel.attach(sp);
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        bar.setOpaque(false);
        bar.setBorder(new javax.swing.border.EmptyBorder(12, 20, 0, 20));
        // 22.12.2026 (гаммер: «фон не до самого верху, виправ»): фон сторінки малює все вікно, і смуга з «Повернутись» теж
        // на ньому; з прокруткою він їде разом зі сторінкою
        final JPanel root = new JPanel(new BorderLayout()) {
            /** Широкий фон закриває все вікно: того, що під ним, не малювати. */
            @Override
            public boolean isOpaque() {
                return covered() || super.isOpaque();
            }

            private boolean covered() {
                return page != null && !gate.held() && page.wide();
            }

            @Override
            protected void paintComponent(Graphics g) {
                if (!covered()) super.paintComponent(g);
                if (page != null && !gate.held()) page.paintBack(g, this, sp.getVerticalScrollBar().getValue());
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

    /** Вікно вже показане: фон гравця змінює його ширину. */
    private boolean ready, wide;
    /** Смуга малюнка з кожного боку широкого фону: бажана і найвужча, у якій ще щось видно. */
    private static final int SIDE = 230, SIDE_MIN = 70;

    /** Ширина вікна: сторінка, а з широким фоном ще й по смузі малюнка з боків, скільки дає екран. */
    private int width(GraphicsConfiguration gc) {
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
        if (!ready || page.wide() == wide) return;
        wide = page.wide();
        Rectangle was = d.getBounds(), s = d.getGraphicsConfiguration().getBounds();
        int w = width(d.getGraphicsConfiguration());
        int x = Math.max(s.x + 10, Math.min(was.x + (was.width - w) / 2, s.x + s.width - w - 10));
        d.setBounds(x, was.y, w, was.height);
        d.validate();
    }

    /** Показати гравця в цьому вікні. */
    /** Сторінка цього гравця відкрита: вивести її вперед. */
    static boolean front(String nick) {
        if (now == null || !now.d.isShowing() || !now.page.nick.equalsIgnoreCase(nick)) return false;
        now.d.toFront();
        return true;
    }

    private void put(String nick) {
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
            resize(); // який у гравця фон, могла сказати лише відповідь сервера
            backWas = page.back();
            page.dress();
            return true;
        });
        resize();
    }

    /** Кнопка назад: до попереднього гравця або в «Акаунт ГК»; прийшли нізвідки, то її немає. */
    private void back() {
        bar.removeAll();
        final String was = before.peek();
        if (was != null || account) {
            JButton b = DockView.secondary(FunIcon.Kind.BACK, was != null ? tr("community.card.backTo", was) : tr("community.card.backAccount"), () -> {
                if (was != null) {
                    before.pop();
                    put(was);
                } else {
                    d.dispose();
                    ServerAccountDialog.openMine();
                }
            });
            b.setPreferredSize(new Dimension(b.getPreferredSize().width, 32));
            bar.add(b, BorderLayout.WEST);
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
