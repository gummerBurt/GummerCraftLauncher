/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookTheme;
import com.skcraft.launcher.util.SharedLocale;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 20.12.2026 (гаммер: «я хочу щоб по керуванні чат був максимально схожий на телеграм в плані UI/UX»): керування
 * прокруткою, спільне для загального чату ({@link CommunityDock}) і особистих ({@link MessagesPanel}).
 *
 * <p>Плавне колесо, видима смуга, затиснута середня кнопка, кругла кнопка вниз з лічильником нових, дата згори під час
 * прокрутки, PageUp і PageDown з поля вводу. Плавний рух рахує, скільки лишилось проїхати, а не куди: коли рядки
 * додаються чи ростуть посеред руху, він не збивається.</p>
 */
final class ChatScroll extends JPanel {
    /** Далі від низу, ніж стільки: показати кнопку вниз. */
    private static final int FAR = 120;

    final JScrollPane pane;
    private final JScrollBar bar;
    private final DockUi.Round down;
    private final DayPill day = new DayPill("", true);
    /** Гравець прокрутив сам. */
    private Runnable user = () -> {
    };
    private Runnable onDown;
    private Supplier<String> dayAt;

    ChatScroll(JScrollPane pane, IntSupplier unread) {
        super(null);
        this.pane = pane;
        this.bar = pane.getVerticalScrollBar();
        this.glide = new Glide(pane);
        this.onDown = this::toBottom;
        setOpaque(false);
        LookTheme.Palette p = LookTheme.palette();
        down = new DockUi.Round(new Arrow(), 38, new Color(p.surface3.getRGB()), tr("chat.toBottom"), unread, () -> onDown.run());
        down.setFocusable(false);
        down.setVisible(false);
        day.setVisible(false);
        add(down);
        add(day);
        add(pane);
        pane.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE); // поверх чату лежать кнопка і дата
        wideBar(bar);
        bar.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                byUser();
            }
        });
        bar.addAdjustmentListener(e -> refreshDown());
        pane.setWheelScrollingEnabled(false);
        pane.addMouseWheelListener(this::wheel);
        dayHide.setRepeats(false);
    }

    static void wideBar(JScrollBar b) {
        b.setOpaque(false); // 22.12.2026: інакше під прозорою доріжкою видно темну смугу
        LookTheme.Palette p = LookTheme.palette();
        // гаммер: «має бути полосочка скролу чату». Загальна смуга 6 px з бігунком 2 px на склі не видно: у чаті ширша, з
        // бігунком кольору тексту, при наведенні яскравіша
        String th = DockUi.hexA(p.text, 70), hover = DockUi.hexA(p.text, 140), press = DockUi.hexA(p.text, 190);
        b.putClientProperty("FlatLaf.style", "width: 10; minimumThumbSize: 10,36; thumbInsets: 1,2,1,2; thumbArc: 999;"
                + " track: #00000000; thumb: " + th + "; hoverThumbColor: " + hover + "; pressedThumbColor: " + press
                + "; hoverTrackColor: #00000000; pressedTrackColor: #00000000; showButtons: false");
    }

    void onUser(Runnable r) {
        user = r;
    }

    /** Що робить кнопка вниз (без цього: у самий низ). */
    void onDown(Runnable r) {
        onDown = r;
    }

    /** Дата верхнього видимого повідомлення, або null: її не показувати. */
    void days(Supplier<String> s) {
        dayAt = s;
    }

    private void byUser() {
        glide.stop();
        touched();
    }

    private void touched() {
        user.run();
        SwingUtilities.invokeLater(this::showDay);
    }

    // ------------------------------------------------------------------ кнопка вниз і дата

    int fromBottom() {
        return bar.getMaximum() - bar.getVisibleAmount() - bar.getValue();
    }

    boolean atBottom() {
        return fromBottom() <= 40;
    }

    /** Показати чи сховати кнопку вниз, перемалювати лічильник. */
    void refreshDown() {
        boolean show = bar.isVisible() && fromBottom() > FAR;
        if (down.isVisible() != show) down.setVisible(show);
        else if (show) down.repaint();
    }

    private final Timer dayHide = new Timer(1300, e -> day.setVisible(false));

    private void showDay() {
        String s = dayAt == null || fromBottom() <= 2 ? null : dayAt.get();
        if (s == null) {
            day.setVisible(false);
            return;
        }
        day.text(s);
        Dimension d = day.getPreferredSize();
        day.setBounds((getWidth() - d.width) / 2, 6, d.width, d.height);
        day.setVisible(true);
        dayHide.restart();
    }

    // ------------------------------------------------------------------ плавна прокрутка

    /** 21.12.2026: рух під кадр монітора замість таймера Swing ({@link Glide}). */
    private final Glide glide;

    private void wheel(MouseWheelEvent e) {
        if (e.isControlDown()) return;
        if (!bar.isVisible()) {
            if (e.getPreciseWheelRotation() < 0) user.run();
            return;
        }
        double px = e.getScrollType() == MouseWheelEvent.WHEEL_BLOCK_SCROLL ? e.getPreciseWheelRotation() * (bar.getVisibleAmount() - 32)
                : e.getPreciseWheelRotation() * Math.max(1, e.getScrollAmount()) * 28;
        e.consume();
        glide.by(px); // різко назад: старе не докочується
        touched();
    }

    /** Плавно поставити {@code value} (здалеку спершу стрибок, останній екран плавно, як у Telegram). */
    void glideTo(int value) {
        int max = Math.max(0, bar.getMaximum() - bar.getVisibleAmount());
        value = Math.max(0, Math.min(max, value));
        int d = value - bar.getValue(), far = bar.getVisibleAmount();
        glide.stop();
        if (Math.abs(d) > far * 2) bar.setValue(value - (d < 0 ? -far : far));
        glide.to(value);
    }

    void toBottom() {
        user.run();
        glideTo(Integer.MAX_VALUE);
    }

    /** Рух, що ще триває, зупинити (чат ставлять на місце). */
    void stop() {
        glide.stop();
    }

    /** PageUp і PageDown гортають чат, поки курсор у полі вводу. */
    void keys(JComponent input) {
        bind(input, KeyEvent.VK_PAGE_UP, () -> page(-1));
        bind(input, KeyEvent.VK_PAGE_DOWN, () -> page(1));
    }

    private void page(int dir) {
        glide.by(dir * Math.max(40, bar.getVisibleAmount() - 48));
        touched();
    }

    private static void bind(JComponent c, int key, Runnable r) {
        bind(c, KeyStroke.getKeyStroke(key, 0), r);
    }

    static void bind(JComponent c, KeyStroke k, final Runnable r) {
        c.getInputMap().put(k, "gc.chat." + k);
        c.getActionMap().put("gc.chat." + k, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }

    // ------------------------------------------------------------------ середня кнопка

    /*
     * 20.12.2026, гаммер: «середня кнопка миші - зажати - їздити по чату». Як у браузері: затиснув колесо, відвів мишу
     * вгору чи вниз, і чат їде тим швидше, чим далі курсор від точки натискання; відпустив - зупинився. Слухач на весь
     * Toolkit (рядки, бульбашки і посилання мають свої слухачі миші й інакше з'їли б натискання), але реагує лише на
     * натискання всередині цього чату.
     */
    private final AWTEventListener middle = ev -> onMiddle((MouseEvent) ev);
    private final Timer midTick = new Timer(15, e -> midStep());
    private Point midAt;
    private int midDy;
    /**
     * Курсор-стрілки на весь чат, поки колесо затиснуте. 23.12.2026: він стояв на рядку, над яким затиснули колесо, рядок
     * від'їжджав, і стрілки зникали. Прозорий і без слухачів миші: рух і відпускання далі отримує той самий рядок.
     */
    private final JComponent midGlass = new JComponent() {
    };

    @Override
    public void addNotify() {
        super.addNotify();
        Toolkit.getDefaultToolkit().addAWTEventListener(middle, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_MOTION_EVENT_MASK);
    }

    @Override
    public void removeNotify() {
        Toolkit.getDefaultToolkit().removeAWTEventListener(middle);
        midStop();
        stop();
        super.removeNotify();
    }

    private void onMiddle(MouseEvent e) {
        int id = e.getID();
        Component src = e.getComponent();
        if (src == null) return;
        if (id == MouseEvent.MOUSE_PRESSED && SwingUtilities.isMiddleMouseButton(e)) {
            if (!pane.isShowing() || !SwingUtilities.isDescendingFrom(src, pane.getViewport())) return;
            byUser();
            midAt = SwingUtilities.convertPoint(src, e.getPoint(), pane);
            midDy = 0;
            midGlass.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            midGlass.setBounds(0, 0, getWidth(), getHeight());
            add(midGlass, 0);
            midTick.start();
            e.consume();
        } else if (midAt != null && id == MouseEvent.MOUSE_DRAGGED) {
            midDy = SwingUtilities.convertPoint(src, e.getPoint(), pane).y - midAt.y;
            midGlass.setCursor(Cursor.getPredefinedCursor(Math.abs(midDy) <= 8 ? Cursor.MOVE_CURSOR
                    : midDy < 0 ? Cursor.N_RESIZE_CURSOR : Cursor.S_RESIZE_CURSOR));
            e.consume();
        } else if (midAt != null && id == MouseEvent.MOUSE_RELEASED && SwingUtilities.isMiddleMouseButton(e)) {
            midStop();
            e.consume();
        }
    }

    private void midStep() {
        int d = Math.abs(midDy) - 8; // мертва зона біля точки натискання
        if (d <= 0) return;
        int step = Math.min(80, d / 5 + d * d / 400 + 1);
        bar.setValue(bar.getValue() + (midDy < 0 ? -step : step));
        showDay();
    }

    private void midStop() {
        midTick.stop();
        midAt = null;
        remove(midGlass);
    }

    // ------------------------------------------------------------------ розкладка

    @Override
    public void doLayout() {
        pane.setBounds(0, 0, getWidth(), getHeight());
        Dimension d = down.getPreferredSize();
        down.setBounds(getWidth() - d.width - 10 - pane.getInsets().right, getHeight() - d.height - 10, d.width, d.height);
        refreshDown();
    }

    @Override
    public boolean isOptimizedDrawingEnabled() {
        return false;
    }

    @Override
    public Dimension getPreferredSize() {
        return pane.getPreferredSize();
    }

    @Override
    public Dimension getMinimumSize() {
        return pane.getMinimumSize();
    }

    // ------------------------------------------------------------------ дати

    static boolean sameDay(long a, long b) {
        return key(a * 1000) == key(b * 1000);
    }

    private static int key(long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR);
    }

    /** «Сьогодні», «Вчора», «18 грудня», торішнє з роком. {@code at} у секундах. */
    static String dayName(long at) {
        Calendar now = Calendar.getInstance(), then = Calendar.getInstance();
        then.setTimeInMillis(at * 1000);
        int year = now.get(Calendar.YEAR);
        if (key(at * 1000) == key(now.getTimeInMillis())) return tr("chat.today");
        now.add(Calendar.DAY_OF_YEAR, -1);
        if (key(at * 1000) == key(now.getTimeInMillis())) return tr("chat.yesterday");
        return new SimpleDateFormat(then.get(Calendar.YEAR) == year ? "d MMMM" : "d MMMM yyyy", SharedLocale.getLocale()).format(new Date(at * 1000));
    }

    /** Рядок чату з датою чи написом посередині. */
    static JPanel line(String text, boolean accent) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        row.setOpaque(false);
        row.setBorder(new EmptyBorder(12, 0, 0, 0));
        DayPill pill = new DayPill(text, false);
        pill.accent = accent;
        row.add(pill);
        return row;
    }

    /** Овальна плашка з текстом. */
    static final class DayPill extends JComponent {
        private String text;
        private final boolean solid;
        private boolean accent;

        DayPill(String text, boolean solid) {
            this.text = text;
            this.solid = solid;
            setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 11.5f));
        }

        void text(String s) {
            if (s.equals(text)) return;
            text = s;
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(getFontMetrics(getFont()).stringWidth(text) + 22, 22);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            g.setColor(accent ? DockUi.alpha(p.accentText, 46) : solid ? new Color(p.surface3.getRGB()) : DockUi.alpha(p.text, 24));
            g.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
            g.setColor(accent ? p.accentText : p.text2);
            FunIcon.centerText(g, getFont(), text, getWidth() / 2.0, getHeight() / 2.0);
            g.dispose();
        }
    }

    /** Стрілка вниз. */
    private static final class Arrow implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(LookTheme.palette().text);
            g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawPolyline(new int[]{x + 2, x + 8, x + 14}, new int[]{y + 6, y + 12, y + 6}, 3);
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return 16;
        }

        @Override
        public int getIconHeight() {
            return 16;
        }
    }
}
