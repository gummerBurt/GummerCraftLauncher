/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.Mig;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;

import static com.gummer.launcher.dialog.KidUi.*;

/**
 * 30.11.2026 (власник: «вікно з індикаторами ... щоб гравець побачив, коли його друг відкриє світ. Загалом щоб лаунчер
 * сам повідомляв та допомагав»): немодальне вікно очікування з рядками-кроками. Кожен рядок має стан: готово (зелена
 * галочка), чекаємо (крутилка), не вийшло (знак питання), ще не дійшли (сірий кружечок). Під рядками кнопки, які
 * вікно змінює по ходу. Використовують {@link FriendWait}: збірка від друга встановлена, «Попроситись в гру», хост у
 * «Грі з другом».
 */
final class WaitWindow {

    enum State { TODO, WAIT, DONE, FAIL }

    final class Row {
        private final JComponent icon;
        private final JTextArea text;
        private final JPanel panel;
        private final CardLayout cards = new CardLayout();
        private State state;

        private Row(String s, State st) {
            panel = new JPanel(Mig.of("insets 0, gap 12 0, fillx", "[30!][grow,fill]", "[top]"));
            panel.setOpaque(false);
            icon = new JPanel(cards);
            icon.setOpaque(false);
            icon.add(FunIcon.label(FunIcon.Kind.CHECK, 26), State.DONE.name());
            icon.add(FunIcon.label(FunIcon.Kind.CONFUSED, 26), State.FAIL.name());
            icon.add(new Spinner(), State.WAIT.name());
            icon.add(new Dot(), State.TODO.name());
            text = KidUi.text(s, 14f, false);
            panel.add(icon, "w 30!, h 28!");
            panel.add(text, "w 0:0:, growx, gaptop 4");
            set(st, s);
        }

        /** Новий стан і (якщо не null) новий текст. */
        void set(State st, String s) {
            state = st;
            cards.show(icon, st.name());
            if (s != null) text.setText(s);
            text.setForeground(st == State.TODO ? LookTheme.palette().text3 : LookTheme.palette().text);
            if (s != null && dialog.isShowing()) refitKeepPlace();
        }

        State state() {
            return state;
        }

        void hide(boolean h) {
            panel.setVisible(!h);
            if (dialog.isShowing()) refitKeepPlace();
        }
    }

    final JDialog dialog;
    private final JPanel rows;
    private final JPanel buttons;
    private final JTextArea note;
    private final JPanel notePanel;
    private final JPanel extra;
    private final List<Runnable> onClose = new ArrayList<Runnable>();
    private final Timer spin;
    private boolean closed;

    WaitWindow(Window owner, FunIcon.Kind icon, String title, String sub) {
        dialog = new com.gummer.launcher.look.SizedDialog(owner, title, Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel p = column();
        p.add(header(icon, title, sub));
        rows = new JPanel(Mig.of("insets 6 4 0 0, wrap 1, gap 0 12, fillx", "[grow,fill]", ""));
        rows.setOpaque(false);
        p.add(rows, "gaptop 4");
        // 30.11.2026: пояснення під кроками так само, як текст рядка (відступ на місці значка, та сама ширина): окремим
        // текстом на всю ширину вікна англійський рядок при масштабі 125% переносився ширше за вікно і обрізався
        note = KidUi.text("", 13f, true);
        notePanel = new JPanel(Mig.of("insets 0 4 0 0, gap 12 0, fillx", "[30!][grow,fill]", "[top]"));
        notePanel.setOpaque(false);
        notePanel.add(new JLabel(), "w 30!");
        notePanel.add(note, "w 0:0:, growx");
        notePanel.setVisible(false);
        p.add(notePanel, "gaptop 2, hidemode 3");
        extra = new JPanel(Mig.of("insets 0 4 0 0, wrap 1, fillx", "[grow,fill]", ""));
        extra.setOpaque(false);
        extra.setVisible(false);
        p.add(extra, "gaptop 8, hidemode 3");
        buttons = new JPanel(Mig.of("insets 0, gap 8", "push[][][]", ""));
        buttons.setOpaque(false);
        p.add(buttons, "gaptop 10");
        dialog.setContentPane(p);
        LookUi.decorate(dialog, owner);
        dialog.setMinimumSize(new Dimension(560, 10));
        spin = new Timer(60, e -> {
            if (!com.gummer.launcher.look.Scrolling.elsewhere(rows)) rows.repaint();
        });
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                fireClose();
            }
        });
    }

    Row row(String text, State st) {
        Row r = new Row(text, st);
        rows.add(r.panel, "growx, hidemode 3");
        return r;
    }

    /** Рядок під кроками (пояснення, що робити), порожній текст ховає його. */
    void note(String s) {
        note.setText(s == null ? "" : s);
        notePanel.setVisible(s != null && !s.isEmpty());
        if (dialog.isShowing()) refitKeepPlace();
    }

    /** 30.11.2026: свій блок над кнопками (перемикач «Хто бачить мій світ» у вікні хоста). */
    void extra(JComponent c) {
        extra.removeAll();
        if (c != null) extra.add(c, "growx");
        extra.setVisible(c != null);
        if (dialog.isShowing()) refitKeepPlace();
    }

    /** Кнопки знизу праворуч (остання головна). */
    void buttons(JButton... bs) {
        buttons.removeAll();
        for (JButton b : bs) if (b != null) buttons.add(b, "h 38!");
        buttons.revalidate();
        buttons.repaint();
        if (dialog.isShowing()) refitKeepPlace();
    }

    void onClose(Runnable r) {
        onClose.add(r);
    }

    void show() {
        spin.start();
        refit(dialog);
        dialog.setVisible(true);
    }

    /** Показати поверх і привернути увагу (друг відкрив світ, друг зайшов). */
    void attention() {
        if (closed) return;
        if (!dialog.isVisible()) dialog.setVisible(true);
        dialog.toFront();
        dialog.requestFocus();
    }

    void close() {
        if (!closed) dialog.dispose();
    }

    boolean isOpen() {
        return !closed && dialog.isDisplayable();
    }

    private void fireClose() {
        if (closed) return;
        closed = true;
        spin.stop();
        for (Runnable r : onClose) {
            try {
                r.run();
            } catch (RuntimeException ignored) {
                // вікно закрито, решту прибираємо далі
            }
        }
    }

    /** Новий розмір під вміст, але без стрибка на середину власника, якщо гравець пересунув вікно. */
    private void refitKeepPlace() {
        Point at = dialog.getLocation();
        dialog.pack();
        invalidateAll(dialog.getContentPane());
        dialog.pack();
        dialog.setLocation(at);
    }

    static JButton button(String text, FunIcon.Kind icon, boolean primary, Runnable action) {
        JButton b = primary ? LookUi.primary(new JButton(text)) : LookUi.secondary(new JButton(text));
        if (icon != null) iconButton(b, icon);
        b.addActionListener(e -> action.run());
        return b;
    }

    /** Крутилка: дуга, що обертається (перемальовує таймер вікна). */
    private static final class Spinner extends JComponent {
        Spinner() {
            setPreferredSize(new Dimension(26, 26));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int d = Math.min(getWidth(), getHeight()) - 6, x = (getWidth() - d) / 2, y = (getHeight() - d) / 2;
            g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(LookTheme.palette().line);
            g.drawOval(x, y, d, d); // edge-ok: під дугою того самого кола, далеко від краю
            g.setColor(new Color(0xF0A43A));
            int a = (int) ((System.currentTimeMillis() / 4) % 360);
            g.drawArc(x, y, d, d, -a, 100);
            g.dispose();
        }
    }

    /** Ще не дійшли: сірий кружечок. */
    private static final class Dot extends JComponent {
        Dot() {
            setPreferredSize(new Dimension(26, 26));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int d = Math.min(getWidth(), getHeight()) - 8, x = (getWidth() - d) / 2, y = (getHeight() - d) / 2;
            com.gummer.launcher.look.Edge.pill(g, x - 1, y - 1, d + 2, d + 2, d + 2, null, LookTheme.palette().line, 2.0);
            g.dispose();
        }
    }
}
