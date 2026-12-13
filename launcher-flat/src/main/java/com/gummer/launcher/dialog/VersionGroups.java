/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.vanilla.VanillaVersions;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 13.12.2026 (гаммер: «Першоквітневі зроби окремою категорію, туди ж категорії альфа бета класік прекласік ітд. Бо
 * зараз все трохи засрано»): у списку версій Vanilla першоквітневі і «музей» (релізи до 1.7.10, Beta, Alpha, Classic,
 * Pre-classic) сховані під рядками-заголовками, що розгортаються кліком, і список не закривається. Встановлені версії
 * з цих груп лишаються на своєму місці вгорі. Група, де вибрана версія, розгорнута, коли гравець на неї переходить.
 * Спільне для трьох виглядів ({@link LauncherFrameFlat}, {@link LauncherFrameFlat2}, {@link LauncherFrameFlat3}).
 */
final class VersionGroups {

    static final String APRIL = "april";
    static final String OLD = "old";
    private static final String BUSY = "gummer.versionGroupsBusy";

    /** Рядок-заголовок групи в списку версій. Не вибирається. */
    static final class Header extends Instance {
        final String kind;
        int count;
        boolean open;

        Header(String kind) {
            this.kind = kind;
            setName("~group-" + kind);
            setTitle(kind);
        }
    }

    private final Header april = new Header(APRIL);
    private final Header old = new Header(OLD);
    private final Set<String> opened = new HashSet<String>();
    private Instance lastShown;

    static boolean isHeader(Object o) {
        return o instanceof Header;
    }

    /** Чи список зараз перебудовується тут (тоді вибір у полі не означає, що гравець вибрав версію). */
    static boolean busy(JComboBox<?> box) {
        return Boolean.TRUE.equals(box.getClientProperty(BUSY));
    }

    private static String groupOf(Instance i) {
        if (i == null || i instanceof Header) return null;
        if (i.isLocal() && i.isInstalled()) return null; // встановлені на своєму місці
        if (VanillaVersions.aprilIndex(i) >= 0) return APRIL;
        if (VanillaVersions.museumIndex(i) >= 0) return OLD;
        return null;
    }

    /** Рядки списку: версії поза групами в їхньому порядку, далі заголовок і (якщо розгорнута) версії кожної групи. */
    List<Instance> view(List<Instance> members, Instance shown) {
        if (shown != lastShown) {
            lastShown = shown;
            String g = groupOf(shown);
            if (g != null) opened.add(g);
        }
        List<Instance> rest = new ArrayList<Instance>();
        List<Instance> a = new ArrayList<Instance>();
        List<Instance> o = new ArrayList<Instance>();
        for (Instance i : members) {
            String g = groupOf(i);
            if (APRIL.equals(g)) a.add(i);
            else if (OLD.equals(g)) o.add(i);
            else rest.add(i);
        }
        if (a.size() + o.size() < 2) return members; // ховати нічого: як було
        List<Instance> out = new ArrayList<Instance>(rest);
        add(out, april, a);
        add(out, old, o);
        return out;
    }

    private void add(List<Instance> out, Header h, List<Instance> items) {
        if (items.isEmpty()) return;
        h.count = items.size();
        h.open = opened.contains(h.kind);
        out.add(h);
        if (h.open) out.addAll(items);
    }

    /** Текст рядка-заголовка (HTML). */
    static String html(Header h) {
        String arrow = h.open ? "▾" : "▸";
        String color = APRIL.equals(h.kind) ? "#f39bd0" : "#c9b98a";
        String hint = OLD.equals(h.kind) ? tr("launcher.versionGroup.oldHint") + " · " : "";
        return "<html><nobr><span style=\"color:" + color + "\">" + arrow + "&nbsp;<b>"
                + SwingHelper.htmlEscape(tr("launcher.versionGroup." + h.kind)) + "</b></span>&nbsp;&nbsp;"
                + "<span style=\"color:#8a8f98;font-size:11\">" + SwingHelper.htmlEscape(hint) + h.count + "</span></nobr></html>";
    }

    /**
     * Клік по заголовку в розкритому списку розгортає чи згортає групу, і список лишається відкритим. Рядки міняються в
     * тій самій моделі: новий список (setModel) закрив би вікно списку.
     */
    void install(final JComboBox<Instance> box, final java.util.function.Supplier<List<Instance>> members,
                 final java.util.function.Supplier<Instance> shown) {
        Object popup = box.getUI().getAccessibleChild(box, 0);
        if (!(popup instanceof javax.swing.plaf.basic.ComboPopup)) return;
        final JList<?> list = ((javax.swing.plaf.basic.ComboPopup) popup).getList();
        final MouseListener[] old = list.getMouseListeners();
        for (MouseListener l : old) list.removeMouseListener(l);
        list.addMouseListener(new MouseListener() {
            private boolean onHeader(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                return i >= 0 && list.getCellBounds(i, i) != null && list.getCellBounds(i, i).contains(e.getPoint())
                        && isHeader(list.getModel().getElementAt(i));
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (!onHeader(e)) for (MouseListener l : old) l.mouseClicked(e);
            }

            @Override
            public void mousePressed(MouseEvent e) {
                if (!onHeader(e)) for (MouseListener l : old) l.mousePressed(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (!onHeader(e)) {
                    for (MouseListener l : old) l.mouseReleased(e);
                    return;
                }
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                Header h = (Header) list.getModel().getElementAt(list.locationToIndex(e.getPoint()));
                toggle(box, h, members.get(), shown.get());
                int at = indexOf(box, h);
                if (at >= 0) {
                    list.setSelectedIndex(at);
                    if (h.open) list.ensureIndexIsVisible(Math.min(box.getItemCount() - 1, at + Math.min(h.count, box.getMaximumRowCount() - 1)));
                    list.ensureIndexIsVisible(at);
                }
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                for (MouseListener l : old) l.mouseEntered(e);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                for (MouseListener l : old) l.mouseExited(e);
            }
        });
    }

    private static int indexOf(JComboBox<Instance> box, Object o) {
        for (int k = 0; k < box.getItemCount(); k++) if (box.getItemAt(k) == o) return k;
        return -1;
    }

    private void toggle(JComboBox<Instance> box, Header h, List<Instance> members, Instance shown) {
        if (h.open) opened.remove(h.kind);
        else opened.add(h.kind);
        List<Instance> want = view(members, shown);
        if (!(box.getModel() instanceof DefaultComboBoxModel)) return;
        @SuppressWarnings("unchecked")
        DefaultComboBoxModel<Instance> m = (DefaultComboBoxModel<Instance>) box.getModel();
        box.putClientProperty(BUSY, Boolean.TRUE);
        try {
            // спільний початок і кінець лишаються, міняється лише середина (рядки групи)
            int start = 0;
            while (start < m.getSize() && start < want.size() && m.getElementAt(start) == want.get(start)) start++;
            int endOld = m.getSize(), endNew = want.size();
            while (endOld > start && endNew > start && m.getElementAt(endOld - 1) == want.get(endNew - 1)) {
                endOld--;
                endNew--;
            }
            for (int k = endOld - 1; k >= start; k--) m.removeElementAt(k);
            for (int k = start; k < endNew; k++) m.insertElementAt(want.get(k), k);
            m.setSelectedItem(shown);
        } finally {
            box.putClientProperty(BUSY, null);
        }
        box.repaint();
    }

    /** Рендерер для заголовка: готовий компонент з кешу рядків (див. {@link HtmlCellCache}). */
    static Component render(HtmlCellCache cells, JList<?> list, Header h, int index, boolean isSelected, boolean cellHasFocus) {
        Component c = cells.of(h, index).getListCellRendererComponent(list, html(h), index, isSelected, cellHasFocus);
        c.setFont(c.getFont().deriveFont(Font.PLAIN, 14f));
        if (c instanceof JComponent) {
            ((JComponent) c).setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(255, 255, 255, 40)),
                    BorderFactory.createEmptyBorder(6, 10, 6, 10)));
            ((JComponent) c).setToolTipText(tr(h.open ? "launcher.versionGroup.close" : "launcher.versionGroup.open"));
        }
        return c;
    }
}
