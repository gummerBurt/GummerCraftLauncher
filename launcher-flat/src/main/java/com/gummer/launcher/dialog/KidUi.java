/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.text.View;
import java.awt.*;

/**
 * 28.11.2026: спільні шматки «дитячого» вигляду (власник: «переведи в подібний стиль як у грі з другом ... з
 * опитувальником»). Винесено з {@link FriendPlayDialog} без змін вигляду: заголовок з великою іконкою, смужка кроків,
 * великі картки вибору, рядки-галочки, кроки з цифрами. Ними ж зроблено «Імпорт з інших лаунчерів»
 * ({@link ImportOtherDialog}), «Набори модів» ({@link ModSetsPage}) і опитувальник нової збірки ({@link NewBuildQuiz}).
 */
final class KidUi {

    private KidUi() {
    }

    /**
     * Розмір під поточну сторінку. Тексти з переносом (JTextArea) знають свою висоту лише після першої розкладки на
     * потрібну ширину, тож перший pack дає зайве місце внизу; другий уже точний.
     */
    static void refit(JDialog d) {
        d.pack();
        d.validate();
        // 26.11.2026 (власник: «тут вікно занадто велике»): коли вікно вже показане, другий pack брав закешовані
        // розміри розкладки з першого (текст ще без ширини, тобто вищий): «Готово» мало 554 px замість 358. Нова
        // висота тексту кеш не скидає, тож скидаємо його самі для всього дерева.
        invalidateAll(d.getContentPane());
        d.pack();
        d.setLocationRelativeTo(d.getOwner());
    }

    static void invalidateAll(Component c) {
        c.invalidate();
        if (c instanceof Container) for (Component ch : ((Container) c).getComponents()) invalidateAll(ch);
    }

    static final int W = 540;

    static JTextArea text(String s, float size, boolean dim) {
        JTextArea a = LookUi.body(s, dim);
        a.setFont(a.getFont().deriveFont(size));
        return a;
    }

    /**
     * 30.11.2026 (власник про «Поскаржитись»: «теж надто велике вікно»): текст для JOptionPane з точною шириною. Без
     * неї текст з переносом розкладався на ~100 px і давав вікно 342 px заввишки з одним словом у рядку.
     */
    static JTextArea dialogText(String s, int width) {
        JTextArea a = text(s, 13.5f, false);
        int w = com.formdev.flatlaf.util.UIScale.scale(width);
        a.setSize(w, Short.MAX_VALUE);
        a.setPreferredSize(new Dimension(w, a.getPreferredSize().height));
        return a;
    }

    /** Заголовок сторінки: велика іконка, назва і підзаголовок. */
    static JPanel header(FunIcon.Kind icon, String title, String sub) {
        JPanel h = new JPanel(new MigLayout("insets 0, gap 14 2, fillx", "[][grow,fill]", "[]0[]"));
        h.setOpaque(false);
        h.add(FunIcon.label(icon, 52), "spany 2, aligny top");
        h.add(LookUi.title(title, 21f), "wrap");
        if (sub != null) h.add(text(sub, 13.5f, true), "w " + (W - 70) + "!, wmin 0");
        return h;
    }

    static JPanel column() {
        JPanel p = new JPanel(new MigLayout("insets 20 22 18 22, wrap 1, gap 0 10, fillx", "[grow,fill]", ""));
        p.setOpaque(false);
        return p;
    }

    /** Смужка кроків «Як граємо, Ставлю мод, Заходимо в гру, Кличемо друга»: зроблені з галочкою, поточний кольором. */
    static final class Stepper extends JComponent {
        private final int current;
        private final String[] names;

        Stepper(String[] names, int current) {
            this.names = names;
            this.current = current;
            setPreferredSize(new Dimension(W, 54));
            setMinimumSize(new Dimension(W, 54));
            setFont(UIManager.getFont("Label.font").deriveFont(11.5f));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            LookTheme.Palette pal = LookTheme.palette();
            int n = names.length, d = 26, w = getWidth(), slot = w / n, cy = 15;
            for (int i = 0; i < n - 1; i++) {
                g.setColor(i < current ? new Color(0x2EB872) : pal.line);
                g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(slot * i + slot / 2 + d / 2 + 4, cy, slot * (i + 1) + slot / 2 - d / 2 - 4, cy);
            }
            for (int i = 0; i < n; i++) {
                int cx = slot * i + slot / 2;
                if (i < current) {
                    new FunIcon(FunIcon.Kind.CHECK, d).paintIcon(this, g, cx - d / 2, cy - d / 2);
                } else if (i == current) {
                    FunIcon.number(i + 1, d).paintIcon(this, g, cx - d / 2, cy - d / 2);
                } else {
                    g.setColor(pal.line);
                    g.setStroke(new BasicStroke(2f));
                    g.drawOval(cx - d / 2 + 1, cy - d / 2 + 1, d - 2, d - 2);
                    g.setColor(pal.text3);
                    FunIcon.centerText(g, getFont().deriveFont(Font.BOLD, 13f), String.valueOf(i + 1), cx, cy);
                }
                g.setFont(i == current ? getFont().deriveFont(Font.BOLD) : getFont());
                g.setColor(i == current ? pal.text : pal.text3);
                FontMetrics fm = g.getFontMetrics();
                g.drawString(names[i], cx - fm.stringWidth(names[i]) / 2, cy + d / 2 + 16);
            }
            g.dispose();
        }
    }

    /** Велика картка вибору: іконка, назва, підпис; підсвічується під мишею, натискається мишею, Enter і пробілом. */
    static JPanel choiceCard(FunIcon.Kind icon, String title, String sub, Runnable action) {
        // [0] миша над карткою, [1] фокус прийшов з клавіатури (перший автоматичний фокус вікна рамкою не малюється)
        final boolean[] hover = {false, false};
        final int[] focusCount = {0};
        final JPanel c = new JPanel(new MigLayout("insets 16 14 16 14, wrap 1, gap 0 6, align center top", "[center]", "")) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                LookTheme.Palette pal = LookTheme.palette();
                boolean on = hover[0] || (hover[1] && isFocusOwner());
                // фокус клавіатури лише рамкою: заливка на першій картці виглядала як уже зроблений вибір
                g.setColor(hover[0] ? blend(pal.surface, pal.accent, .16f) : pal.surface);
                g.fillRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 22, 22);
                g.setColor(on ? pal.accent : pal.line);
                g.setStroke(new BasicStroke(on ? 2.5f : 1.5f));
                g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 22, 22);
                g.dispose();
            }
        };
        c.setOpaque(false);
        c.setFocusable(true);
        c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        c.add(FunIcon.label(icon, 64));
        c.add(LookUi.title(title, 16f), "gaptop 4");
        CenterNote s = new CenterNote(sub, 220, 12.5f);
        c.add(s, "w 220!");
        c.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseEntered(java.awt.event.MouseEvent e) {
                hover[0] = true;
                c.repaint();
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent e) {
                hover[0] = false;
                c.repaint();
            }

            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                action.run();
            }
        });
        c.addKeyListener(new java.awt.event.KeyAdapter() {
            @Override
            public void keyPressed(java.awt.event.KeyEvent e) {
                if (e.getKeyCode() == java.awt.event.KeyEvent.VK_ENTER || e.getKeyCode() == java.awt.event.KeyEvent.VK_SPACE) action.run();
            }
        });
        c.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent e) {
                hover[1] = ++focusCount[0] > 1;
                c.repaint();
            }

            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                c.repaint();
            }
        });
        return c;
    }

    static Color blend(Color a, Color b, float t) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    /** Рядок-перемикач: іконка, назва, підпис і галочка праворуч; клік будь-де по рядку перемикає. */
    static JPanel toggleRow(FunIcon.Kind icon, String title, String sub, String tip, final JCheckBox box) {
        JPanel r = LookUi.card("insets 8 12 8 10, gap 12 0, fillx", "[][grow,fill][]", "[]0[]");
        r.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        r.add(FunIcon.label(icon, 32), "spany 2");
        r.add(LookUi.title(title, 13.5f));
        box.setOpaque(false);
        r.add(box, "spany 2, wrap");
        JLabel s = new JLabel(sub);
        s.setForeground(LookTheme.palette().text3);
        s.setFont(s.getFont().deriveFont(12f));
        r.add(s, "wmin 0");
        if (tip != null) {
            r.setToolTipText(tip);
            box.setToolTipText(tip);
        }
        r.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                box.doClick();
            }
        });
        return r;
    }

    /** Крок у грі: кольорова цифра, іконка і одне-два речення. */
    static JPanel stepRow(int n, FunIcon.Kind icon, String s) {
        JPanel r = new JPanel(new MigLayout("insets 0, gap 10 0, fillx", "[][][grow,fill]", "[top]"));
        r.setOpaque(false);
        r.add(new JLabel(FunIcon.number(n, 28)));
        r.add(FunIcon.label(icon, 28));
        r.add(text(s, 14f, false), "w " + (W - 90) + "!, wmin 0, gaptop 4");
        return r;
    }

    /** Порада з іконкою (сторінка «Друг не бачить гру?» і нотатки під кроками). */
    static JPanel tipRow(FunIcon.Kind icon, String s) {
        JPanel r = new JPanel(new MigLayout("insets 0, gap 10 0, fillx", "[][grow,fill]", "[top]"));
        r.setOpaque(false);
        r.add(FunIcon.label(icon, 22));
        r.add(text(s, 13.5f, false), "w " + (W - 50) + "!, wmin 0, gaptop 2");
        return r;
    }

    static JButton iconButton(JButton b, FunIcon.Kind icon) {
        b.setIcon(new FunIcon(icon, 18));
        b.setIconTextGap(8);
        return b;
    }

    /**
     * 28.11.2026: плитка опитувальника: велика іконка, назва, один рядок підпису і (за бажанням) рядок стану знизу.
     * Два режими: вибір галочкою ({@link #selectable}, вибрана плитка з зеленою рамкою і галочкою в куті) або дія по кліку
     * (набори модів: відкрити набір). Миша, Enter і пробіл, як у {@link #choiceCard}.
     */
    /**
     * 06.12.2026 (гаммер: «відкриваєш налаштування - і тексти під Liquid Glass/Класика/Бібліотека пів секунди стоять в
     * одному місці, а за пів секунди "їдуть" трохи вище»). Підпис у два рядки по центру фіксованої ширини. Звичайний html
     * JLabel тут малювався двічі по-різному: розкладка вікна (MigLayout питає мінімальний і бажаний розмір) перемірювала
     * html-розмітку на всю ширину тексту в один рядок (166 px замість 126), і перше малювання брало висоту одного рядка
     * та ставило текст по центру мітки, на 8 px нижче. Саме малювання вже розкладало розмітку на справжню ширину, тож
     * будь-яке наступне перемальовування (наведення миші, курсор) ставило текст на місце. Тепер ширина розмітки
     * виставляється перед кожним розміром і кожним малюванням, і перший кадр такий самий, як решта.
     */
    static final class CenterNote extends JLabel {
        private final int w;

        CenterNote(String text, int width, float size) {
            super("<html><div style='text-align:center'>" + text + "</div></html>");
            this.w = width;
            setForeground(LookTheme.palette().text3);
            setFont(getFont().deriveFont(size));
            setHorizontalAlignment(SwingConstants.CENTER);
        }

        private View fit(int width) {
            View v = (View) getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey);
            if (v != null) {
                Insets in = getInsets();
                v.setSize(Math.max(1, width - in.left - in.right), 0);
            }
            return v;
        }

        @Override
        public Dimension getPreferredSize() {
            View v = fit(w);
            if (v == null) return super.getPreferredSize();
            Insets in = getInsets();
            return new Dimension(w, (int) Math.ceil(v.getPreferredSpan(View.Y_AXIS)) + in.top + in.bottom);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g) {
            fit(getWidth() > 0 ? getWidth() : w);
            super.paintComponent(g);
        }
    }

    static final class Tile extends JPanel {
        private boolean hover, keyFocus, selected, selectable;
        private int focusCount;
        private Runnable action;
        final JLabel status = com.gummer.launcher.look.Loading.autoDots(new JLabel()); // 14.12.2026: «Перевіряю...» плитки з крапками, що біжать
        private final java.util.List<Runnable> listeners = new java.util.ArrayList<Runnable>();

        Tile(FunIcon.Kind icon, String title, String sub, int width) {
            this(FunIcon.label(icon, 48), title, sub, width);
        }

        /** 28.11.2026: плитка з довільною картинкою замість іконки (мініатюра вигляду лаунчера, прапор мови). */
        Tile(JComponent picture, String title, String sub, int width) {
            super(new MigLayout("insets 14 10 12 10, wrap 1, gap 0 4, align center top", "[center]", ""));
            setOpaque(false);
            setFocusable(true);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            add(picture);
            add(LookUi.title(title, 15f), "gaptop 2");
            if (sub != null) {
                int lw = width - 24;
                add(new CenterNote(sub, lw, 12f), "w " + lw + "!");
            }
            status.setFont(status.getFont().deriveFont(Font.BOLD, 12f));
            status.setHorizontalAlignment(SwingConstants.CENTER);
            status.setVisible(false);
            add(status, "hidemode 3, gaptop 2");
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseEntered(java.awt.event.MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(java.awt.event.MouseEvent e) {
                    hover = false;
                    repaint();
                }

                @Override
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (isEnabled()) press();
                }
            });
            addKeyListener(new java.awt.event.KeyAdapter() {
                @Override
                public void keyPressed(java.awt.event.KeyEvent e) {
                    if (isEnabled() && (e.getKeyCode() == java.awt.event.KeyEvent.VK_ENTER || e.getKeyCode() == java.awt.event.KeyEvent.VK_SPACE)) press();
                }
            });
            addFocusListener(new java.awt.event.FocusAdapter() {
                @Override
                public void focusGained(java.awt.event.FocusEvent e) {
                    keyFocus = ++focusCount > 1;
                    repaint();
                }

                @Override
                public void focusLost(java.awt.event.FocusEvent e) {
                    repaint();
                }
            });
        }

        /** Плитка-галочка: клік вибирає і знімає вибір. */
        Tile selectable(boolean on) {
            selectable = true;
            selected = on;
            return this;
        }

        private java.util.List<Tile> group;

        /**
         * 28.11.2026: одна з кількох (як перемикач): клік вибирає цю і знімає вибір з решти групи, повторний клік
         * вибору не знімає, а ще раз кличе слухачів. Слухачі {@link #onChange} спрацьовують лише на плитці, яку вибрали.
         */
        static void radio(java.util.List<Tile> tiles, int selectedIndex) {
            for (int i = 0; i < tiles.size(); i++) {
                Tile t = tiles.get(i);
                t.selectable = true;
                t.selected = i == selectedIndex;
                t.group = tiles;
            }
        }

        Tile onClick(Runnable r) {
            action = r;
            return this;
        }

        /** Слухач зміни вибору. */
        Tile onChange(Runnable r) {
            listeners.add(r);
            return this;
        }

        boolean isSelected() {
            return selected;
        }

        void setSelected(boolean on) {
            if (selected == on) return;
            selected = on;
            repaint();
            for (Runnable r : listeners) r.run();
        }

        /** Рядок стану під підписом (null: сховати); green: зеленим, інакше сірим. */
        void setStatus(String text, boolean green) {
            // 06.12.2026 (гаммер: «кнопки бігають від догрузки даних»): напис під плиткою («Радимо для твого ПК», «✓ Готово
            // до гри») з'являвся пізніше і робив плитку вищою, тож усе нижче з'їжджало. Щойно плитка має стан, місце під
            // напис лишається завжди, без напису там пробіл
            status.setText(text == null || text.isEmpty() ? " " : text);
            status.setForeground(green ? new Color(0x2EB872) : LookTheme.palette().text3);
            status.setVisible(true);
            revalidate();
            repaint();
        }

        private void press() {
            if (group != null) {
                if (!selected) {
                    for (Tile t : group) {
                        if (t != this && t.selected) {
                            t.selected = false;
                            t.repaint();
                        }
                    }
                    setSelected(true);
                } else {
                    for (Runnable r : listeners) r.run(); // ще раз ту саму (пресет ФПС: застосувати знову)
                }
            } else if (selectable) setSelected(!selected);
            if (action != null) action.run();
        }

        @Override
        public void setEnabled(boolean on) {
            super.setEnabled(on);
            setCursor(Cursor.getPredefinedCursor(on ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            LookTheme.Palette pal = LookTheme.palette();
            boolean on = isEnabled() && (hover || (keyFocus && isFocusOwner()));
            Color fill = selected ? blend(pal.surface, pal.accent, hover ? .24f : .16f) : hover && isEnabled() ? blend(pal.surface, pal.accent, .1f) : pal.surface;
            g.setColor(fill);
            g.fillRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 22, 22);
            g.setColor(selected || on ? pal.accent : pal.line);
            g.setStroke(new BasicStroke(selected ? 2.5f : on ? 2f : 1.5f));
            g.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 22, 22);
            g.dispose();
        }

        @Override
        protected void paintChildren(Graphics g) {
            if (!isEnabled() && g instanceof Graphics2D) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, .45f));
                super.paintChildren(g2);
                g2.dispose();
            } else {
                super.paintChildren(g);
            }
            paintCheck(g);
        }

        /**
         * 30.11.2026 (власник: «галочки за картками»): галочка і кружечок поверх картинки плитки. Раніше вони малювались
         * у {@code paintComponent}, а широка мініатюра вигляду в «Налаштуваннях» лягала зверху і ховала їх.
         */
        private void paintCheck(Graphics g0) {
            if (!selectable) return;
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int d = 22, x = getWidth() - d - 10, y = 10;
            if (selected) {
                new FunIcon(FunIcon.Kind.CHECK, d).paintIcon(this, g, x, y);
            } else {
                g.setColor(LookTheme.palette().line);
                g.setStroke(new BasicStroke(2f));
                g.drawOval(x + 1, y + 1, d - 2, d - 2);
            }
            g.dispose();
        }
    }
}
