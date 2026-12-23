/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.InstanceTableModel;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.event.KeyEvent;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 19.12.2026 (гаммер: «Додай "пошук по збірках" на робочому столі та в лівому меню збірок. В мене вже збірок 30 з тими
 * тестами і шукати їх заїбешся»). Поле пошуку і правило збігу, спільні для списку зліва (у всіх трьох виглядах) і
 * «Робочого столу». Збіг: кожне слово запиту є в назві збірки, її теці, модлоадері чи версії гри, без різниці великих
 * і малих літер. Esc очищає поле.
 */
public final class BuildSearch {

    private BuildSearch() {
    }

    /** Поле «Пошук збірок»; {@code changed} отримує запит (обрізаний, може бути порожнім) після кожної зміни. */
    public static JTextField field(final Consumer<String> changed) {
        final JTextField f = SearchFocus.of(new JTextField());
        f.putClientProperty("JTextField.placeholderText", tr("launcher.searchBuilds"));
        f.putClientProperty("JTextField.showClearButton", true);
        f.putClientProperty("JTextField.leadingIcon", new MagnifierIcon());
        f.setToolTipText(tr("launcher.searchBuildsTip"));
        f.getDocument().addDocumentListener(new DocumentListener() {
            private void fire() {
                changed.accept(f.getText().trim());
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                fire();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                fire();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                fire();
            }
        });
        f.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "gc-clear-search");
        f.getActionMap().put("gc-clear-search", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                f.setText("");
            }
        });
        return f;
    }

    /** 23.12.2026: напис «Нічого не знайдено» замість порожнього списку. */
    public static JLabel nothing() {
        JLabel l = new JLabel(tr("quick.none"), SwingConstants.CENTER);
        l.setForeground(LookTheme.palette().text2);
        l.setBorder(BorderFactory.createEmptyBorder(14, 8, 14, 8));
        return l;
    }

    /** Показати чи прибрати {@link #nothing} вгорі списку. */
    public static void nothing(JScrollPane list, boolean on) {
        boolean was = list.getClientProperty("gc.nothing") != null;
        if (on == was) return;
        if (on) {
            JViewport usual = list.getColumnHeader(); // у таблиці тут свій (порожній) заголовок
            JViewport v = new JViewport();
            v.setOpaque(false);
            v.setView(nothing());
            list.putClientProperty("gc.nothing", usual == null ? Boolean.TRUE : usual);
            list.setColumnHeader(v);
        } else {
            Object usual = list.getClientProperty("gc.nothing");
            list.putClientProperty("gc.nothing", null);
            list.setColumnHeader(usual instanceof JViewport ? (JViewport) usual : null);
        }
        list.revalidate();
        list.repaint();
    }

    /** Правило для {@link InstanceTableModel#setFilter}: null, якщо запит порожній (показати все). */
    public static Predicate<Instance> filter(final InstanceTableModel model, String query) {
        final String[] words = words(query);
        if (words.length == 0) return null;
        return i -> matches(words, textOf(model, i));
    }

    /** Чи збірка {@code i} підходить під запит. */
    public static boolean matches(InstanceTableModel model, Instance i, String query) {
        String[] words = words(query);
        return words.length == 0 || matches(words, textOf(model, i));
    }

    static boolean matches(String[] words, String text) {
        for (String w : words) if (!text.contains(w)) return false;
        return true;
    }

    static String[] words(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return q.isEmpty() ? new String[0] : q.split("\\s+");
    }

    private static String textOf(InstanceTableModel model, Instance i) {
        StringBuilder sb = new StringBuilder();
        if (i.getTitle() != null) sb.append(i.getTitle()).append(' ');
        if (i.getName() != null) sb.append(i.getName()).append(' ');
        try {
            if (model != null) {
                if (i.isVanilla()) sb.append(model.pickerTitleOf(i)).append(' ');
                sb.append(model.versionLabelOf(i)).append(' ');
            }
            sb.append(tr("launcher.installed.section." + InstanceTableModel.installedSectionOf(i)));
        } catch (RuntimeException ignored) {
            // без версії та модлоадера
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /** Лупа в полі: проста, у кольорі підказки, щоб не тягнути svg. */
    private static final class MagnifierIcon implements Icon {
        @Override
        public void paintIcon(java.awt.Component c, java.awt.Graphics g0, int x, int y) {
            java.awt.Graphics2D g = (java.awt.Graphics2D) g0.create();
            g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            java.awt.Color col = UIManager.getColor("TextField.placeholderForeground");
            g.setColor(col != null ? col : java.awt.Color.GRAY);
            g.setStroke(new java.awt.BasicStroke(1.6f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            // 19.12.2026 (тест 1.46, гаммер: «лупу треба трохи посунути правіше та відцентрувати по вертикалі»): лупа
            // (коло 8 і ручка, разом 12 px заввишки) по центру висоти самого поля, а не там, куди FlatLaf ставить значок,
            // і на 4 px правіше від лівого краю значка
            float top = c != null ? (c.getHeight() - 12f) / 2f : y + 1;
            float left = x + 4;
            g.draw(new java.awt.geom.Ellipse2D.Float(left, top, 8.5f, 8.5f)); // edge-ok: лупа штрихом 1.6, не рамка
            g.draw(new java.awt.geom.Line2D.Float(left + 7.4f, top + 7.4f, left + 11.5f, top + 11.5f));
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return 18;
        }

        @Override
        public int getIconHeight() {
            return 14;
        }
    }
}
