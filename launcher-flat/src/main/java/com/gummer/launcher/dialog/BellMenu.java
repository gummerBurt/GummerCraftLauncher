/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер вибрав: «Сповіщення з дією»): вікно дзвіночка. Раніше це було меню з рядків, у яких після
 * перезапуску лаунчера клік нічого не робив. Тепер у кожного сповіщення свої кнопки («Прийняти», «Відповісти», «Відкрити»,
 * {@link NoteAct}), нові підсвічені, а «Не турбувати» і «Очистити» вгорі.
 */
final class BellMenu {

    private static final int W = 390, MAX = 25, HEIGHT = 460;

    private BellMenu() {
    }

    static JPopupMenu build(final Runnable dndChanged) {
        final JPopupMenu m = DockUi.menu();
        final LookTheme.Palette p = LookTheme.palette();
        final boolean quiet = Toasts.dnd();
        JPanel root = new JPanel(new BorderLayout());
        root.setOpaque(false);

        JPanel top = new JPanel(Mig.of("insets 6 12 8 8, gap 6 0, fillx", "[0:0:,grow,fill][][]", "[]"));
        top.setOpaque(false);
        top.add(LookUi.title(tr("notify.bellLabel"), 15f), "wmin 0");
        JButton dnd = CommunityDock.flat(new JButton(tr(quiet ? "notify.dndOff" : "notify.dndOn")));
        dnd.setFont(dnd.getFont().deriveFont(12f));
        dnd.setForeground(quiet ? p.danger : p.text2);
        dnd.addActionListener(e -> {
            Toasts.dnd(!quiet);
            m.setVisible(false);
            dndChanged.run();
        });
        top.add(dnd);
        final List<Toasts.Note> h = Toasts.history();
        if (!h.isEmpty()) {
            JButton clear = CommunityDock.flat(new JButton(new FunIcon(FunIcon.Kind.TRASH, 17)));
            clear.setToolTipText(tr("notify.historyClear"));
            clear.addActionListener(e -> {
                m.setVisible(false);
                Toasts.clearHistory();
            });
            top.add(clear);
        }
        root.add(top, BorderLayout.NORTH);

        JPanel list = new CommunityDock.Rows();
        long seen = Toasts.seenAt();
        for (int i = 0; i < Math.min(MAX, h.size()); i++) list.add(row(m, h.get(i), !h.get(i).seen && h.get(i).at > seen));
        if (h.isEmpty()) {
            JPanel none = DockUi.empty(FunIcon.Kind.SUN, tr("notify.historyEmpty"));
            list.add(none);
        }
        JScrollPane sp = DockView.scroll(list);
        sp.setBorder(new EmptyBorder(0, 0, 4, 0));
        // висота за вмістом, але не вища за місце на екрані
        list.setSize(W, Short.MAX_VALUE);
        layAll(list); // меню ще не на екрані, тож validate() нічого не розкладає; другий прохід бачить справжні ширини текстів
        layAll(list);
        int need = 0;
        for (Component c : list.getComponents()) need += c.getPreferredSize().height;
        sp.setPreferredSize(new Dimension(W, Math.min(HEIGHT, need + 6)));
        root.add(sp, BorderLayout.CENTER);
        m.add(root);
        return m;
    }

    private static void layAll(Container c) {
        for (Component k : c.getComponents()) if (k instanceof JPanel) ((JPanel) k).invalidate();
        c.doLayout();
        for (Component k : c.getComponents()) if (k instanceof JPanel) layAll((JPanel) k);
    }

    private static JComponent row(final JPopupMenu m, final Toasts.Note x, final boolean fresh) {
        final LookTheme.Palette p = LookTheme.palette();
        JPanel r = new JPanel(Mig.of("insets 8 12 8 12, gap 10 2, fillx", "[][0:0:,grow,fill][]", "")) {
            @Override
            protected void paintComponent(Graphics g0) {
                if (!fresh) return;
                Graphics2D g = DockUi.smooth(g0);
                g.setColor(DockUi.alpha(p.accentText, 26));
                g.fillRoundRect(6, 1, getWidth() - 12, getHeight() - 2, 14, 14);
                g.dispose();
            }
        };
        r.setOpaque(false);
        final List<NoteAct.Button> bs = NoteAct.buttons(x.act);
        r.add(FunIcon.label(x.icon, 24), "spany " + (bs.isEmpty() ? 2 : 3) + ", aligny top, gaptop 2");
        JTextArea title = KidUi.said(x.title, 13f, false);
        title.setFont(Fonts.derive(title.getFont(), Font.BOLD));
        title.setSize(W - 120, Short.MAX_VALUE);
        r.add(title, "wmin 0");
        r.add(DockUi.plain(when(x.at), 11f, false, p.text3), "aligny top, gaptop 2, wrap");
        JTextArea text = KidUi.said(x.text, 12.5f, true);
        text.setSize(W - 74, Short.MAX_VALUE);
        r.add(text, "spanx 2, growx, w 0:0:, wrap"); // бажана ширина 0: інакше довгий текст забирав місце в заголовка
        if (!bs.isEmpty()) {
            JPanel row = new JPanel(new NameFlow());
            row.setOpaque(false);
            for (final NoteAct.Button b : bs) {
                JButton k = b.main ? LookUi.primary(new JButton(b.text)) : LookUi.secondary(new JButton(b.text));
                FeedView.small(k, () -> {
                    m.setVisible(false);
                    b.run.run();
                });
                JPanel hold = new JPanel(new BorderLayout());
                hold.setOpaque(false);
                hold.setBorder(new EmptyBorder(4, 0, 0, 8));
                hold.add(k);
                row.add(hold);
            }
            r.add(row, "spanx 2, growx, w 0:0:");
        }
        // 28.12.2026: клік по самому сповіщенню веде туди ж, куди картка; без постійної дії працює, доки лаунчер не закрили
        final Runnable open = x.click != null ? x.click : x.act.isEmpty() ? null : () -> NoteAct.open(x.act);
        if (open != null) {
            r.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            java.awt.event.MouseAdapter go = new java.awt.event.MouseAdapter() {
                @Override
                public void mouseReleased(java.awt.event.MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e) || !e.getComponent().contains(e.getPoint())) return;
                    m.setVisible(false);
                    CommunityDock.follow(x.act, open);
                }
            };
            for (Component c : new Component[]{r, title, text}) {
                c.addMouseListener(go);
                c.setCursor(r.getCursor());
            }
        }
        return r;
    }

    private static String when(long at) {
        long midnight = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        return new SimpleDateFormat(at >= midnight ? "HH:mm" : "dd.MM").format(new Date(at));
    }
}
