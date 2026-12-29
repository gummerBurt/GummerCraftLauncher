/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * 16.11.2026: спільні шматки вікон лаунчера, що малюються в стилі поточного вигляду ({@link LookTheme}):
 * картка розділу, бічна навігація, заголовки, текст з переносом, головна і звичайна кнопки, оформлення діалогу.
 */
public final class LookUi {

    private LookUi() {
    }

    /**
     * 23.12.2026: по центру лаунчера і в межах екрана. Сама Java високе вікно, якому бракує місця знизу, ставить збоку від
     * лаунчера, і форма публікації відкривалась під лівим краєм екрана.
     */
    public static void center(Window d, Window owner) {
        d.setLocationRelativeTo(owner);
        if (owner == null || !owner.isShowing()) return;
        if (owner.getGraphicsConfiguration() == null) return;
        Rectangle s = work(owner.getGraphicsConfiguration()), o = owner.getBounds();
        int x = o.x + (o.width - d.getWidth()) / 2, y = o.y + (o.height - d.getHeight()) / 2;
        d.setLocation(Math.max(s.x, Math.min(x, s.x + s.width - d.getWidth())), Math.max(s.y, Math.min(y, s.y + s.height - d.getHeight())));
    }

    /**
     * Найменший розмір головного вікна. 23.12.2026 (гравець з екраном 1280x720): 725 точок вище за місце над панеллю
     * завдань, тож вікно не можна було ні вмістити, ні зменшити.
     */
    public static Dimension leastMain(Window w) {
        return new Dimension(1194, Math.max(600, Math.min(725 + MorphRootPane.BAR, workHeight(w))));
    }

    /** Головне вікно не вище робочої області і не заходить під панель завдань. */
    public static void intoWork(Window w) {
        GraphicsConfiguration gc = w.getGraphicsConfiguration();
        if (gc == null) return;
        Rectangle s = gc.getBounds();
        Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        int most = workHeight(w);
        if (w.getHeight() > most) w.setSize(w.getWidth(), Math.max(most, w.getMinimumSize().height));
        int y = Math.max(s.y + in.top, Math.min(w.getY(), s.y + in.top + most - w.getHeight()));
        if (y != w.getY()) w.setLocation(w.getX(), y);
    }

    /** Найбільша висота вікна: екран без панелі завдань. */
    public static int workHeight(Window w) {
        return work(w == null ? null : w.getGraphicsConfiguration()).height;
    }

    /** 24.12.2026: екран без панелі завдань, логічні точки. Один розрахунок на всі вікна; gc null: головний екран. */
    public static Rectangle work(GraphicsConfiguration gc) {
        if (gc == null) gc = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
        Rectangle b = gc.getBounds();
        Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        Rectangle r = new Rectangle(b.x + in.left, b.y + in.top, b.width - in.left - in.right, b.height - in.top - in.bottom);
        // перевірка малих екранів на великому моніторі
        r.width = Math.min(r.width, Integer.getInteger("gc.probeWidth", r.width));
        r.height = Math.min(r.height, Integer.getInteger("gc.probeHeight", r.height));
        return r;
    }

    /** Оформити діалог під поточний вигляд: у Liquid Glass скляне тло з головного вікна. Викликати в кінці конструктора. */
    public static void decorate(JDialog d, Window owner) {
        LookTheme.Palette p = LookTheme.palette();
        if (p.glass()) {
            Backdrop.install(d, owner);
        } else {
            d.getContentPane().setBackground(p.bg);
        }
    }

    /** Картка розділу: у склі напівпрозора з тонкою світлою рамкою, у Класиці поверхня з лінією, у Бібліотеці без рамки. */
    private static final Color GLASS_FILL = new Color(255, 255, 255, 14), GLASS_LINE = new Color(255, 255, 255, 30);

    public static JPanel card(String layout, String cols, String rows) {
        JPanel c = new JPanel(Mig.of(layout, cols, rows)) {
            @Override
            protected void paintComponent(Graphics g) {
                LookTheme.Palette p = LookTheme.palette();
                Graphics2D g2 = (Graphics2D) g.create();
                int r = p.radius * 2 > getHeight() ? getHeight() / 2 : p.radius;
                // 17.11.2026: готова картинка замість згладженої фігури на кожен кадр (RoundBg)
                if (p.glass()) {
                    RoundBg.paint(g2, getWidth(), getHeight(), r * 2, GLASS_FILL, GLASS_LINE, 1);
                } else {
                    RoundBg.paint(g2, getWidth(), getHeight(), r * 2, p.surface, p.library() ? null : p.line, 1);
                }
                g2.dispose();
            }
        };
        c.setOpaque(false);
        return c;
    }

    public static JLabel title(String text, float size) {
        JLabel l = new JLabel(text) {
            @Override
            public FontMetrics getFontMetrics(Font f) { // 23.12.2026: остання літера чи крапка довгого ніка зрізалась на 125%
                return ScreenMetrics.of(f, super.getFontMetrics(f), getGraphicsConfiguration());
            }
        };
        l.setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, size));
        l.setForeground(LookTheme.palette().text);
        return l;
    }

    /**
     * 18.11.2026 (власник: «Нова збірка з цим модом» не спрацьовує; лог: NullPointerException «this.xTotal is null» у
     * BoxLayout вікна JOptionPane). Панель MigLayout з текстом, що переноситься, рахує розмір у два проходи, і між ними
     * MigLayout.adjustWindowSize переміряв усе вікно JOptionPane посеред його ж розрахунку. Перед показом у JOptionPane
     * розмір такої панелі рахується тут, поки вона ще без вікна, і фіксується.
     */
    public static <T extends JComponent> T freeze(T c) {
        for (int i = 0; i < 3; i++) {
            Dimension d = c.getPreferredSize();
            c.setSize(d);
            c.doLayout();
            for (Component k : c.getComponents()) if (k instanceof Container) ((Container) k).doLayout();
        }
        c.setPreferredSize(c.getPreferredSize());
        return c;
    }

    /** Текст, що переноситься по ширині (JLabel з html ламався при масштабі Windows). */
    public static JTextArea body(String text, boolean dim) {
        // 17.11.2026: текст лише для читання не прокручує сторінку до своєї каретки (інакше сторінка «Моди» і пошук
        // Modrinth, що наповнюються у фоні, відкривались прокрученими на середину)
        JTextArea a = new JTextArea(plainText(stripHtml(text))) {
            @Override
            public void scrollRectToVisible(Rectangle r) {
            }

            // 22.12.2026 (гаммер: «емодзі прапор України в статусі не видно»): статус, дописи і коментарі теж з кольоровими
            @Override
            protected void paintComponent(Graphics g0) {
                com.gummer.launcher.dialog.Emoji.typed(this, g0, g -> super.paintComponent(g));
            }

            // 19.11.2026 (власник: «якщо швидко перемикатись в "збірка" між кнопками ресурспаки шейдери моди -
            // залагує на пів секунди», Pixelmon): MigLayout на кожній розкладці питає базову лінію кожного тексту, а
            // JTextArea з переносом рядків щоразу наново розкладає весь свій текст (BoxView.setSize). 20 описів з
            // Modrinth давали ~1,7 с у потоці інтерфейсу. Текст тут завжди зверху, тож базова лінія це базова лінія
            // першого рядка: відступ плюс висота шрифту над лінією, без розкладки (вирівнювання те саме, що і було)
            @Override
            public int getBaseline(int width, int height) {
                if (width < 0 || height < 0) return super.getBaseline(width, height);
                return getInsets().top + getFontMetrics(getFont()).getAscent();
            }

            @Override
            public Component.BaselineResizeBehavior getBaselineResizeBehavior() {
                return Component.BaselineResizeBehavior.CONSTANT_ASCENT;
            }

            // 30.11.2026 (власник: «робиться лінія скролу в "запрошення в гру"»): текст з переносом віддає бажану
            // висоту для своєї поточної ширини, а на першій розкладці ширина ще 0 (слово на рядок). Батьківська
            // панель запам'ятовувала цю висоту, і без нової розкладки картка лишалась завищеною (у прокрутці
            // з'являлась смуга). Коли ширина стала іншою і висота для неї не та, що дали, просимо ще одну розкладку.
            // Не частіше 6 разів на текст: від гойдання ширини (смуга прокрутки то є, то немає) не зациклиться
            private int laidW = -1;
            private int fixes;

            @Override
            public void setBounds(int x, int y, int w, int h) {
                super.setBounds(x, y, w, h);
                if (w > 0 && w != laidW && getLineWrap() && fixes < 6) {
                    laidW = w;
                    if (getPreferredSize().height != h) {
                        fixes++;
                        SwingUtilities.invokeLater(this::revalidate);
                    }
                }
            }
        };
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setEditable(false);
        a.setFocusable(false);
        a.setOpaque(false);
        // 22.12.2026: перенос рахує літери цілими пікселями, а малюються вони дробовими, рядок до ~1,5 % ширший: без
        // запасу справа край довгого рядка зрізався («...the first one or searc»)
        a.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 0, 0, 7));
        // 17.11.2026: каретка тексту, доданого у фоні (список модів, Modrinth), не прокручує сторінку до себе
        if (a.getCaret() instanceof javax.swing.text.DefaultCaret) {
            ((javax.swing.text.DefaultCaret) a.getCaret()).setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        }
        a.setFont(UIManager.getFont("Label.font").deriveFont(dim ? 12.5f : 13.5f));
        a.setForeground(dim ? LookTheme.palette().text3 : LookTheme.palette().text2);
        return a;
    }

    /**
     * 17.11.2026: без емодзі та інших символів поза основною площиною Unicode. Один такий символ (часто в описах з
     * Modrinth) перемикає JTextArea у повільну «складну» розкладку тексту, і кожен перерахунок сторінки займав сотні
     * мілісекунд процесора (вікно підвисало). Шрифт лаунчера їх однаково не малює.
     */
    public static String plainText(String s) {
        if (s == null) return "";
        StringBuilder b = null;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean drop = Character.isSurrogate(c) || c == 0x200D || (c >= 0xFE00 && c <= 0xFE0F); // ZWJ, варіанти вигляду
            if (drop && b == null) b = new StringBuilder(s.length()).append(s, 0, i);
            else if (!drop && b != null) b.append(c);
        }
        return b == null ? s : b.toString().replaceAll("  +", " ").trim();
    }

    public static String stripHtml(String s) {
        if (s == null) return "";
        return s.replaceAll("(?i)<br\\s*/?>", " ").replaceAll("<[^>]+>", "").replace("&nbsp;", " ").replace("&amp;", "&").trim();
    }

    /** Головна дія (зелена). */
    public static JButton primary(JButton b) {
        LookTheme.Palette p = LookTheme.palette();
        b.putClientProperty("FlatLaf.style", "background: " + hex(p.accent) + "; foreground: #FFFFFF; hoverBackground: "
                + hex(p.accentHover) + "; pressedBackground: " + hex(p.accentPressed) + "; borderColor: " + hex(p.accent)
                + "; hoverBorderColor: " + hex(p.accentHover) + "; focusedBorderColor: " + hex(p.accentText)
                + "; font: bold; arc: " + p.buttonArc);
        return b;
    }

    /** Небезпечна дія (видалення): червоний контур, червона заливка лише при наведенні. */
    public static JButton danger(JButton b) {
        LookTheme.Palette p = LookTheme.palette();
        b.putClientProperty("FlatLaf.style", "foreground: " + hex(p.danger) + "; borderColor: " + hex(p.danger)
                + "; hoverBorderColor: " + hex(p.danger) + "; focusedBorderColor: " + hex(p.danger)
                + "; hoverBackground: " + hex(p.danger) + "; pressedBackground: " + hex(p.danger.darker())
                + "; font: bold; arc: " + p.buttonArc);
        b.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseEntered(java.awt.event.MouseEvent e) {
                if (b.isEnabled()) b.setForeground(Color.WHITE);
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent e) {
                b.setForeground(p.danger);
            }
        });
        return b;
    }

    /** Підтвердження небезпечної дії: суцільна червона кнопка. */
    public static JButton dangerSolid(JButton b) {
        LookTheme.Palette p = LookTheme.palette();
        b.putClientProperty("FlatLaf.style", "background: " + hex(p.danger) + "; foreground: #FFFFFF; borderColor: "
                + hex(p.danger) + "; hoverBackground: " + hex(p.danger.darker()) + "; pressedBackground: "
                + hex(p.danger.darker().darker()) + "; disabledText: #FFFFFF99; font: bold; arc: " + p.buttonArc);
        return b;
    }

    /** Звичайна дія. */
    public static JButton secondary(JButton b) {
        LookTheme.Palette p = LookTheme.palette();
        if (p.glass()) {
            b.putClientProperty("FlatLaf.style", "background: #2A2E35; hoverBackground: #353A42; borderColor: #3E434C; arc: " + p.buttonArc);
        } else {
            b.putClientProperty("FlatLaf.style", "arc: " + p.buttonArc);
        }
        return b;
    }

    public static String hex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    /**
     * Бічна навігація розділів. У склі і Бібліотеці вибраний пункт «таблеткою», у Класиці смужка акценту зліва.
     */
    public static final class Nav extends JPanel {
        private final List<Item> items = new ArrayList<Item>();
        private final IntConsumer onSelect;
        private int selected;

        public Nav(String[] labels, IntConsumer onSelect) {
            super(Mig.of("insets 0, wrap 1, gap 0 4, fillx", "[grow,fill]", ""));
            this.onSelect = onSelect;
            setOpaque(false);
            for (int i = 0; i < labels.length; i++) {
                Item it = new Item(labels[i], i);
                items.add(it);
                add(it, "h 38!");
            }
        }

        public void select(int i) {
            selected = i;
            for (Item it : items) it.repaint();
            onSelect.accept(i);
        }

        private final class Item extends JComponent {
            private final String label;
            private final int index;
            private boolean hover;

            Item(String label, int index) {
                this.label = label;
                this.index = index;
                setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.PLAIN, 13.5f));
                setFocusable(true);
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
                    public void mousePressed(MouseEvent e) {
                        select(index);
                    }
                });
                setToolTipText(null);
            }

            // 17.11.2026: без власного розміру JComponent бере за мінімум свій поточний розмір, і пункт міг лишитись
            // ширшим за колонку меню (права рамка вибраного пункту обрізалась). Ширину задає лише колонка.
            @Override
            public Dimension getMinimumSize() {
                return new Dimension(0, 38);
            }

            @Override
            public Dimension getPreferredSize() {
                return new Dimension(0, 38);
            }

            @Override
            protected void paintComponent(Graphics g) {
                LookTheme.Palette p = LookTheme.palette();
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                com.gummer.launcher.look.TextAA.apply(g2);
                int w = getWidth(), h = getHeight();
                boolean on = selected == index;
                int arc = p.library() ? h : p.glass() ? 12 : 6;
                if (on) {
                    if (p.glass()) {
                        // 17.11.2026: рамка на півпікселя всередині, щоб на 125% і 150% жоден її край не падав за межу пункту
                        // 20.11.2026: по фізичних пікселях (Edge), рамка однакова зверху і знизу
                        Edge.pill(g2, 0, 0, w, h, arc, new Color(255, 255, 255, 30), new Color(255, 255, 255, 46));
                    } else if (p.library()) {
                        g2.setColor(p.surface3);
                        g2.fillRoundRect(0, 0, w, h, arc, arc);
                    } else {
                        g2.setColor(p.surface2);
                        g2.fillRoundRect(0, 0, w, h, arc, arc);
                        g2.setColor(p.accentHover);
                        g2.fillRoundRect(0, 6, 3, h - 12, 3, 3);
                    }
                } else if (hover) {
                    g2.setColor(p.glass() ? new Color(255, 255, 255, 14) : p.surface);
                    g2.fillRoundRect(0, 0, w, h, arc, arc);
                }
                Font f = on ? Fonts.derive(getFont(), Font.BOLD) : getFont();
                g2.setFont(f);
                FontMetrics fm = g2.getFontMetrics();
                g2.setColor(on ? p.text : hover ? p.text : p.text2);
                g2.drawString(label, p.library() ? 16 : 14, (h - fm.getHeight()) / 2 + fm.getAscent());
                g2.dispose();
            }
        }
    }
}
