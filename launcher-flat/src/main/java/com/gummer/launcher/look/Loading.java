/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.gummer.launcher.swing.Mig;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 06.12.2026 (гаммер: «підгрузка до пів секунди, і гравець її БАЧИТЬ. Ну туди хоча б якийсь "індикатор завантаження",
 * якісь три крапочки які одна за другою йдуть»). Дві речі для місць, де дані йдуть з мережі:
 * <ul>
 * <li>{@link Dots}: підпис стану з трьома крапками, що загоряються одна за одною («Шукаю •••»). Розмір не змінюється від
 * того, йде завантаження чи ні, тож сусіди не зсуваються.</li>
 * <li>{@link Skeleton}: сіра заглушка картки результату тієї ж висоти (іконка і два рядки тексту) з легким відблиском, що
 * пробігає зліва направо. Кладеться в список, поки перша сторінка ще не прийшла, тож список не стрибає з порожнечі.</li>
 * </ul>
 * Анімація одним таймером на всі видимі елементи, ~25 кадрів на секунду, і лише поки вони на екрані: малюються
 * кілька прямокутників, потік інтерфейсу це не навантажує.
 */
public final class Loading {

    private Loading() {
    }

    private static final Set<JComponent> LIVE = Collections.newSetFromMap(new WeakHashMap<JComponent, Boolean>());
    private static Timer timer;
    private static final long T0 = System.nanoTime();

    /** Мілісекунди від завантаження класу: фаза анімації однакова для всіх елементів. */
    static long now() {
        return (System.nanoTime() - T0) / 1000000L;
    }

    private static void live(JComponent c, boolean on) {
        if (on) LIVE.add(c);
        else LIVE.remove(c);
        if (!LIVE.isEmpty() && timer == null) {
            timer = new Timer(40, e -> {
                boolean any = false;
                for (JComponent x : LIVE.toArray(new JComponent[0])) {
                    if (x.isShowing()) {
                        if (!Scrolling.elsewhere(x)) x.repaint();
                        any = true;
                    }
                }
                if (!any && LIVE.isEmpty() && timer != null) {
                    timer.stop();
                    timer = null;
                }
            });
            timer.setCoalesce(true);
            timer.start();
        } else if (LIVE.isEmpty() && timer != null) {
            timer.stop();
            timer = null;
        }
    }

    /** Підпис стану з трьома крапками, що біжать, поки йде завантаження. */
    public static final class Dots extends JLabel {
        private boolean busy;

        public Dots() {
            super(" ");
        }

        /** Почати показ завантаження з цим текстом (крапки малюються після нього). */
        public void busy(String text) {
            setText(text == null || text.isEmpty() ? " " : text);
            if (!busy) {
                busy = true;
                live(this, true);
            }
            revalidate();
            repaint();
        }

        /** Звичайний текст без крапок. */
        public void idle(String text) {
            if (busy) {
                busy = false;
                live(this, false);
            }
            setText(text == null || text.isEmpty() ? " " : text);
            revalidate();
            repaint();
        }

        public boolean isBusy() {
            return busy;
        }

        @Override
        public void setText(String text) {
            super.setText(text == null || text.isEmpty() ? " " : text);
        }

        /** Місце під крапки є завжди, тож підпис однієї ширини з крапками і без. */
        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return new Dimension(d.width + dotsWidth(), d.height);
        }

        private int dotsWidth() {
            return Math.round(getFont().getSize2D() * 2.2f);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (!busy) return;
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                FontMetrics fm = g2.getFontMetrics(getFont());
                String t = getText();
                int textW = " ".equals(t) ? 0 : fm.stringWidth(t);
                Insets in = getInsets();
                float size = Math.max(3f, getFont().getSize2D() * 0.32f);
                float gap = size * 1.25f;
                float x = in.left + textW + (textW > 0 ? size * 1.4f : 0);
                float y = (getHeight() - size) / 2f + 1;
                Color base = getForeground();
                long t0 = now();
                for (int i = 0; i < 3; i++) {
                    // кожна крапка загоряється по черзі: хвиля 900 мс, зсув на третину
                    double ph = ((t0 % 900) / 900.0 - i / 3.0 + 1.0) % 1.0;
                    double a = ph < 0.5 ? 0.25 + 0.75 * Math.sin(ph * Math.PI * 2) : 0.25;
                    a = Math.max(0.25, Math.min(1.0, a));
                    g2.setColor(new Color(base.getRed(), base.getGreen(), base.getBlue(), (int) Math.round(a * base.getAlpha())));
                    g2.fill(new java.awt.geom.Ellipse2D.Float(x + i * (size + gap), y, size, size));
                }
            } finally {
                g2.dispose();
            }
        }

        @Override
        public void addNotify() {
            super.addNotify();
            if (busy) live(this, true);
        }

        @Override
        public void removeNotify() {
            live(this, false);
            super.removeNotify();
        }
    }

    /**
     * 14.12.2026 (гаммер: «отаку підгрузку "три крапочки" зроби всюди, де це треба»): звичайний підпис чи кнопка, у які
     * код пише «Завантажую...», «Перевіряю...», «Надсилаю...». Поки текст закінчується на «...» (чи «…»), ці три
     * статичні крапки прибираються і замість них праворуч від тексту біжать ті самі крапки, що в {@link Dots}. Іншим
     * текстом (результат, помилка) крапки зникають самі, тож код, який міняє текст, переписувати не треба. Свою іконку
     * компонента не чіпає (тоді нічого не робить).
     */
    public static <T extends JComponent> T autoDots(final T c) {
        if (!(c instanceof JLabel) && !(c instanceof AbstractButton)) return c;
        if (Boolean.TRUE.equals(c.getClientProperty("gc.autoDots"))) return c;
        c.putClientProperty("gc.autoDots", Boolean.TRUE);
        final DotsIcon icon = new DotsIcon(c);
        final boolean[] self = new boolean[1]; // текст без крапок ставимо ми самі: на цю зміну не реагувати
        final Runnable sync = () -> {
            if (self[0]) return;
            String t = c instanceof JLabel ? ((JLabel) c).getText() : ((AbstractButton) c).getText();
            Icon now = c instanceof JLabel ? ((JLabel) c).getIcon() : ((AbstractButton) c).getIcon();
            if (now != null && now != icon) return; // своя іконка компонента: не чіпати
            String plain = t == null ? "" : t.replaceAll("[.\u2026]+$", "");
            boolean waiting = t != null && !t.startsWith("<html") && !plain.equals(t) && !plain.trim().isEmpty();
            if (waiting) {
                self[0] = true;
                try {
                    if (c instanceof JLabel) {
                        JLabel l = (JLabel) c;
                        l.setHorizontalTextPosition(SwingConstants.LEADING);
                        l.setIconTextGap(Math.round(l.getFont().getSize2D() * 0.45f));
                        l.setIcon(icon);
                        l.setText(plain);
                    } else {
                        AbstractButton bt = (AbstractButton) c;
                        bt.setHorizontalTextPosition(SwingConstants.LEADING);
                        bt.setIconTextGap(Math.round(bt.getFont().getSize2D() * 0.45f));
                        bt.setIcon(icon);
                        bt.setText(plain);
                    }
                } finally {
                    self[0] = false;
                }
                live(c, true);
            } else if (now == icon) {
                // новий текст без «...» (результат, помилка, порожньо): крапки прибрати
                if (c instanceof JLabel) ((JLabel) c).setIcon(null);
                else ((AbstractButton) c).setIcon(null);
                live(c, false);
            }
        };
        c.addPropertyChangeListener("text", e -> sync.run());
        sync.run();
        return c;
    }

    /**
     * 14.12.2026: порожня клітинка (мініатюра скріншота), яка ще вантажиться: ті самі три крапки посередині. Зникають
     * самі, щойно код ставить свою іконку чи прибирає цю ({@code setIcon}), або коли вікно закрили.
     */
    public static JLabel waiting(final JLabel cell) {
        final DotsIcon icon = new DotsIcon(cell);
        cell.setHorizontalAlignment(SwingConstants.CENTER);
        cell.setIcon(icon);
        live(cell, true);
        cell.addPropertyChangeListener("icon", e -> {
            if (cell.getIcon() != icon) live(cell, false);
        });
        cell.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.DISPLAYABILITY_CHANGED) == 0 || cell.getIcon() != icon) return;
            live(cell, cell.isDisplayable());
        });
        return cell;
    }

    /** Три крапки, що біжать, як іконка праворуч від тексту ({@link #autoDots}). */
    private static final class DotsIcon implements Icon {
        private final JComponent owner;

        DotsIcon(JComponent owner) {
            this.owner = owner;
        }

        private float size() {
            return Math.max(3f, owner.getFont().getSize2D() * 0.32f);
        }

        @Override
        public int getIconWidth() {
            float s = size();
            return Math.round(s * 3 + s * 1.25f * 2) + 1;
        }

        @Override
        public int getIconHeight() {
            return Math.round(size()) + 2;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                float size = size(), gap = size * 1.25f;
                Color base = c.getForeground();
                if (!c.isEnabled()) {
                    Color d = UIManager.getColor("Label.disabledForeground");
                    if (d != null) base = d;
                }
                long t0 = now();
                for (int i = 0; i < 3; i++) {
                    double ph = ((t0 % 900) / 900.0 - i / 3.0 + 1.0) % 1.0;
                    double a = ph < 0.5 ? 0.25 + 0.75 * Math.sin(ph * Math.PI * 2) : 0.25;
                    a = Math.max(0.25, Math.min(1.0, a));
                    g2.setColor(new Color(base.getRed(), base.getGreen(), base.getBlue(), (int) Math.round(a * base.getAlpha())));
                    g2.fill(new java.awt.geom.Ellipse2D.Float(x + i * (size + gap), y + 1, size, size));
                }
            } finally {
                g2.dispose();
            }
        }
    }

    /** Сіра заглушка картки результату пошуку: іконка і два рядки, з відблиском. */
    public static final class Skeleton extends JComponent {
        private final int height, icon;

        /**
         * @param height висота, як у справжньої картки (тоді список не стрибає, коли вона приходить)
         * @param icon   розмір квадрата іконки (0 без іконки)
         */
        public Skeleton(int height, int icon) {
            this.height = height;
            this.icon = icon;
            setOpaque(false);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, height);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, height);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, height);
        }

        @Override
        protected void paintComponent(Graphics g) {
            LookTheme.Palette pal = LookTheme.palette();
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth(), h = getHeight();
                int arc = Math.min(16, Math.max(6, pal.radius));
                g2.setColor(pal.surface);
                g2.fill(new RoundRectangle2D.Float(0, 0, w, h, arc, arc));
                Color bar = mix(pal.surface, pal.text3, 0.22f);
                g2.setColor(bar);
                int pad = Math.max(10, (h - Math.max(icon, 36)) / 2);
                int x = pad;
                if (icon > 0) {
                    g2.fill(new RoundRectangle2D.Float(x, (h - icon) / 2f, icon, icon, 10, 10));
                    x += icon + 14;
                }
                int line = 11;
                int y1 = h / 2 - line - 4, y2 = h / 2 + 4;
                int avail = Math.max(40, w - x - pad);
                g2.fill(new RoundRectangle2D.Float(x, y1, avail * 0.38f, line, line, line));
                g2.fill(new RoundRectangle2D.Float(x, y2, avail * 0.72f, line - 2, line - 2, line - 2));
                // відблиск: світліша смуга біжить зліва направо за 1,3 с
                float ph = (now() % 1300) / 1300f;
                float cx = -w * 0.3f + ph * w * 1.6f;
                boolean dark = (pal.bg.getRed() + pal.bg.getGreen() + pal.bg.getBlue()) < 384;
                Color hi = new Color(255, 255, 255, dark ? 14 : 40);
                Color tr = new Color(255, 255, 255, 0);
                g2.setClip(new RoundRectangle2D.Float(0, 0, w, h, arc, arc));
                g2.setPaint(new LinearGradientPaint(cx - 90, 0, cx + 90, 0, new float[]{0f, 0.5f, 1f}, new Color[]{tr, hi, tr}));
                g2.fillRect(0, 0, w, h);
            } finally {
                g2.dispose();
            }
        }

        @Override
        public void addNotify() {
            super.addNotify();
            live(this, true);
        }

        @Override
        public void removeNotify() {
            live(this, false);
            super.removeNotify();
        }
    }

    /**
     * Змінити текст кнопки на час дії («Версія...» -> «Завантажую...», «Встановити» -> «Встановлюю...») так, щоб її
     * ширина не змінилась у бік зменшення і сусіди в ряду не з'їжджали: ширина тримається найбільшою з показаних.
     */
    public static void keepWidth(AbstractButton b, String text) {
        Dimension was = b.getPreferredSize();
        b.setPreferredSize(null);
        b.setText(text);
        Dimension now = b.getPreferredSize();
        Object kept = b.getClientProperty("gc.keptWidth");
        int w = Math.max(Math.max(was.width, now.width), kept instanceof Integer ? (Integer) kept : 0);
        b.putClientProperty("gc.keptWidth", w);
        b.setPreferredSize(new Dimension(w, Math.max(was.height, now.height)));
        b.revalidate();
    }

    /**
     * 09.12.2026 (гаммер: «місця, в яких є підгрузка, теж зробити з загрузочною полоскою: вікно акаунта після логіну і
     * всі місця, де є підгрузка на очах гравця»): та сама смужка, що у «Помічнику» та імпорті (JProgressBar без кінця,
     * 8 px), і напис під нею. Ставиться замість напису «Завантажую...» там, де дані йдуть з мережі чи диска.
     */
    public static JPanel busy(String text) {
        JPanel p = new JPanel(Mig.of("insets 6 0 6 0, wrap 1, gap 0 6, fillx", "[grow,fill]", ""));
        p.setOpaque(false);
        p.add(strip(), "h 8!");
        if (text != null && !text.isEmpty()) {
            JLabel l = new JLabel(text);
            l.setForeground(LookTheme.palette().text2);
            p.add(l, "wmin 0");
        }
        return p;
    }

    /** Смужка завантаження без кінця (крутиться, поки видима). */
    public static JProgressBar strip() {
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        return bar;
    }

    /**
     * 09.12.2026: смужка над написом стану, видима лише поки в написі текст завантаження ({@code busy}: точний текст чи
     * його частина) і сам напис видимий. Напис міняє код як і раніше, смужка ховається і з'являється сама. Місце під неї
     * лишається (додавати без hidemode 3), тож нічого не стрибає, коли вона зникає.
     */
    public static JProgressBar stripWhile(final JComponent label, final String... busy) {
        final JProgressBar bar = strip();
        final Runnable sync = () -> {
            String t = label instanceof JLabel ? ((JLabel) label).getText()
                    : label instanceof javax.swing.text.JTextComponent ? ((javax.swing.text.JTextComponent) label).getText() : null;
            boolean on = false;
            if (t != null && label.isVisible()) for (String b : busy) on |= b != null && !b.isEmpty() && t.contains(b);
            if (bar.isVisible() != on) bar.setVisible(on);
            bar.setIndeterminate(on); // прихована не крутиться даремно
        };
        label.addPropertyChangeListener("text", e -> sync.run());
        if (label instanceof javax.swing.text.JTextComponent) {
            ((javax.swing.text.JTextComponent) label).getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { SwingUtilities.invokeLater(sync); }
                public void removeUpdate(javax.swing.event.DocumentEvent e) { SwingUtilities.invokeLater(sync); }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { }
            });
        }
        label.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentShown(java.awt.event.ComponentEvent e) { sync.run(); }
            @Override public void componentHidden(java.awt.event.ComponentEvent e) { sync.run(); }
        });
        sync.run();
        return bar;
    }

    /** Кілька заглушок у список (до приходу першої сторінки результатів). */
    public static void fill(JComponent list, int count, int height, int icon, Object constraints) {
        for (int i = 0; i < count; i++) list.add(new Skeleton(height, icon), constraints);
    }

    /** Чи в списку зараз лише заглушки (або нічого). */
    public static boolean onlySkeletons(Container list) {
        for (Component c : list.getComponents()) if (!(c instanceof Skeleton)) return false;
        return true;
    }

    static Color mix(Color a, Color b, float t) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t),
                Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }
}
