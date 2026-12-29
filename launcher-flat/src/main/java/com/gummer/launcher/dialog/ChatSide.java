/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.swing.Mig;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026: права колонка широкого чату. Перший вигляд (дві картки «Друзі онлайн» і «Шукають компанію») гаммер забракував:
 * «Полоска скролу посередині, дві картки маленькі, під ними порожнє місце». Тепер це весь список онлайну з пошуком на всю
 * висоту (той самий, що у вкладці «Онлайн» вузької панелі, вона тут зайва), над ним «Шукаю гравців» і чужі картки. Тло одне
 * на чат і колонку, між ними тонка лінія. У вузькій панелі замість колонки рядок {@link Bar} над чатом.
 */
final class ChatSide extends JPanel {
    /** Ширина колонки і від якої ширини розділу вона з'являється. */
    static final int W = 300, FROM = 800;
    /** Вище картки «Шукаю гравців» не займають: далі прокрутка. */
    private static final int CARDS_MAX = 300;

    /** 23.12.2026: картки і список онлайну за трьома крапками, доки не готове все: інакше картки зсували список. */
    final DotsGate gate;
    private final JPanel column = new JPanel(new BorderLayout(0, 8));

    /** Список онлайну під картками. */
    void list(Component c) {
        column.add(c, BorderLayout.CENTER);
    }

    void unlist(Component c) {
        column.remove(c);
    }

    ChatSide() {
        super(new BorderLayout());
        column.setOpaque(false);
        gate = new DotsGate(column);
        add(gate, BorderLayout.CENTER);
        setOpaque(false);
        setBorder(new EmptyBorder(10, 1, 0, 0));
        LfgPanel lfg = new LfgPanel(true);
        lfg.setBorder(new EmptyBorder(0, 12, 0, 12));
        final CommunityDock.Rows box = new CommunityDock.Rows();
        box.add(lfg);
        JPanel top = new JPanel(new BorderLayout()) {
            @Override
            public Dimension getPreferredSize() {
                return new Dimension(W, Math.min(CARDS_MAX, box.getPreferredSize().height));
            }
        };
        top.setOpaque(false);
        top.add(DockView.scroll(box));
        column.add(top, BorderLayout.NORTH);
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(W, super.getPreferredSize().height);
    }

    @Override
    protected void paintComponent(Graphics g) {
        g.setColor(DockUi.alpha(Color.WHITE, 22));
        g.fillRect(0, 0, 1, getHeight());
    }

    /** Рядок над чатом у вузькій панелі: клік розгортає картки під ним. */
    static final class Bar extends JPanel {
        private final JLabel text = DockUi.plain(" ", 12.5f, true, LookTheme.palette().text), arrow = DockUi.plain("›", 15f, true, LookTheme.palette().text3);
        private JScrollPane cards;
        private JComponent rows;
        private final Runnable changed = this::fill;

        Bar() {
            super(new BorderLayout(0, 6));
            setOpaque(false);
            DockUi.Row r = new DockUi.Row(Mig.of("insets 6 10 6 10, gap 8 0, fillx", "[][0:0:,grow,fill][]", ""), this::toggle);
            r.add(FunIcon.label(FunIcon.Kind.HAND, 20));
            r.add(text, "wmin 0");
            r.add(arrow);
            add(r, BorderLayout.NORTH);
            fill();
        }

        @Override
        public void addNotify() {
            super.addNotify();
            LfgPanel.listen(changed);
            LfgPanel.load(20_000);
        }

        @Override
        public void removeNotify() {
            LfgPanel.unlisten(changed);
            super.removeNotify();
        }

        private void fill() {
            int n = LfgPanel.count();
            SwingUtilities.invokeLater(this::fitCards); // спершу сам список перебудує свої картки
            text.setText(LfgPanel.mine() != null ? tr("community.lfg.barMine") : n > 0 ? tr("community.lfg.bar", n) : tr("community.lfg.look"));
        }

        /** Картки займають стільки, скільки їм треба, і не більше 250: порожній список лишав під собою діру. */
        private void fitCards() {
            if (cards == null) return;
            int h = Math.min(250, rows.getPreferredSize().height + 2);
            if (cards.isPreferredSizeSet() && cards.getPreferredSize().height == h) return;
            cards.setPreferredSize(new Dimension(100, h));
            revalidate();
        }

        private void toggle() {
            if (cards == null) {
                LfgPanel p = new LfgPanel(false);
                p.setBorder(new EmptyBorder(0, 0, 4, 4));
                CommunityDock.Rows box = new CommunityDock.Rows();
                box.add(p);
                cards = DockView.scroll(box);
                rows = box;
                box.addComponentListener(new java.awt.event.ComponentAdapter() { // текст перенісся за шириною: висота інша
                    @Override
                    public void componentResized(java.awt.event.ComponentEvent e) {
                        fitCards();
                    }
                });
                fitCards();
                add(cards, BorderLayout.CENTER);
            } else {
                remove(cards);
                cards = null;
                rows = null;
            }
            arrow.setText(cards == null ? "›" : "⌄"); // «▸» і «▾» у шрифті лаунчера немає, замість них малювалась рамка
            revalidate();
            repaint();
        }
    }
}
