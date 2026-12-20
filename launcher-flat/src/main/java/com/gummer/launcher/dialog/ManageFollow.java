/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.Toast;
import com.gummer.launcher.popup.Notification;
import com.gummer.launcher.ui3.PackShelf;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.InstanceTableModel;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.util.function.BiConsumer;
import java.util.function.IntSupplier;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 16.12.2026 (гаммер: «відкриті в мене скріншоти в керуванні збіркою якоїсь збірки. Якщо я в цей час клацну на іншу
 * збірку - відкриються скріншоти керування збірки але іншої збірки (і загалом ось так в будь-якому розділі»).
 *
 * <p>«Керування збіркою» (Liquid Glass і Класика) більше не модальне: головне вікно накриває прозора заслонка, яка, як
 * і раніше модальність, не пускає кліки до кнопок, запуску чи меню. Лише лівий клік по збірці в списку зліва вибирає
 * її і відкриває «Керування» вже для неї, на тому самому розділі і на тому самому місці; колесо над списком його
 * гортає. Клік деінде просто підіймає вікно «Керування».</p>
 *
 * <p>19.12.2026 ~23:55 (гаммер: «таке саме ... зроби з вікном "Моди"»): так само окреме вікно «Моди» ({@link
 * InstanceManageDialog#MODS_WINDOW}) і вікно модів «Vanilla (Rust)», вкладка зберігається між ними. У збірки без цього
 * вікна (ваніль, StalDayZ) вибір не міняється, а у відкритому вікні з'являється сповіщення. І в Бібліотеці: там замість
 * списку зліва полиця внизу.</p>
 */
final class ManageFollow {
    /** Де стояло попереднє вікно: нове відкривається на тому самому місці. */
    private static Rectangle at;

    private ManageFollow() {
    }

    /**
     * Відкрити «Керування» чи «Моди» немодальним; reopen(збірка, розділ) відкриває його для іншої збірки. list: де гравець
     * клацає по збірках, сама table або полиця Бібліотеки (номер плитки = рядок table).
     */
    static void open(JFrame frame, JComponent list, JTable table, Launcher launcher, Instance instance, int page,
                     InstanceManageDialog.Host host, BiConsumer<Instance, Integer> reopen) {
        Rectangle place = at;
        at = null;
        InstanceManageDialog d = InstanceManageDialog.openModeless(frame, launcher, instance, page, host, place);
        cover(new Blocker(frame, list, table, d, instance, d::currentPage, InstanceManageDialog.isModsWindow(page), reopen), d);
    }

    /** Те саме для вікна модів «Vanilla (Rust)». */
    static void openHorizon(JFrame frame, JComponent list, JTable table, Launcher launcher, Instance instance, int page,
                            BiConsumer<Instance, Integer> reopen) {
        Rectangle place = at;
        at = null;
        HorizonModsDialog h = HorizonModsDialog.openModeless(frame, launcher, instance, page, place);
        cover(new Blocker(frame, list, table, h.window(), instance, h::currentPage, true, reopen), h.window());
    }

    private static void cover(final Blocker b, JDialog d) {
        b.install();
        d.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                b.remove();
            }
        });
    }

    private static final class Blocker extends JComponent {
        private final JFrame frame;
        private final JComponent list;
        private final JTable table;
        private final JDialog dialog;
        private final Instance shown;
        private final IntSupplier page;
        private final boolean mods;
        private String said;
        private final BiConsumer<Instance, Integer> reopen;
        private final ComponentAdapter fit = new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                setBounds(0, 0, frame.getLayeredPane().getWidth(), frame.getLayeredPane().getHeight());
            }
        };

        Blocker(JFrame frame, JComponent list, JTable table, JDialog dialog, Instance shown, IntSupplier page, boolean mods,
                BiConsumer<Instance, Integer> reopen) {
            this.frame = frame;
            this.list = list;
            this.table = table;
            this.dialog = dialog;
            this.shown = shown;
            this.page = page;
            this.mods = mods;
            this.reopen = reopen;
            setOpaque(false);
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    clicked(e);
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e) {
                    JScrollPane sp = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, Blocker.this.list);
                    if (sp == null || !sp.isShowing()) return;
                    Point p = SwingUtilities.convertPoint(Blocker.this, e.getPoint(), sp);
                    if (sp.contains(p)) sp.dispatchEvent(SwingUtilities.convertMouseEvent(Blocker.this, e, sp));
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            addMouseWheelListener(m);
        }

        void install() {
            JLayeredPane lp = frame.getLayeredPane();
            setBounds(0, 0, lp.getWidth(), lp.getHeight());
            lp.add(this, Integer.valueOf(JLayeredPane.DRAG_LAYER + 50));
            lp.addComponentListener(fit);
            lp.revalidate();
        }

        void remove() {
            JLayeredPane lp = frame.getLayeredPane();
            lp.removeComponentListener(fit);
            lp.remove(this);
            lp.repaint();
        }

        private void clicked(MouseEvent e) {
            Instance next = null;
            int row = -1;
            if (SwingUtilities.isLeftMouseButton(e) && list.isShowing()) {
                Point p = SwingUtilities.convertPoint(this, e.getPoint(), list);
                if (list.getVisibleRect().contains(p)) row = list instanceof PackShelf ? ((PackShelf) list).indexAt(p) : table.rowAtPoint(p);
                if (row >= 0 && row < table.getRowCount() && table.getModel() instanceof InstanceTableModel) {
                    InstanceTableModel model = (InstanceTableModel) table.getModel();
                    Instance i = model.getInstanceAt(row);
                    if (i != null && i.isLocal() && !InstanceTableModel.isBrowser(i) && i != shown) next = i;
                    if (mods && next != null) {
                        // гаммер: «ваніль просто не має дати натиснути або написати "В ванілі немає модів"»; те саме для
                        // закритого набору модів і для шаблону в «Додати +» чи ще не встановленої збірки
                        String why = !InstanceManageDialog.hasModsWindow(next) ? next.isVanillaLike() ? "mmods.noneVanilla" : "mmods.noneLocked"
                                : !model.isInstalledOnly() || !next.isInstalled() ? "mmods.noneInstalled" : null;
                        if (why != null) {
                            if (said != null) Toast.dismiss(said); // клацають кілька підряд: одне сповіщення, не стовпчик
                            said = tr(why, next.getTitle());
                            Toast.showIn(dialog.getRootPane(), Notification.Type.INFO, said, null);
                            next = null;
                        }
                    }
                }
            }
            if (next == null) { // як модальне вікно: головне не відповідає, «Керування» спливає наперед
                dialog.toFront();
                return;
            }
            table.setRowSelectionInterval(row, row);
            table.scrollRectToVisible(table.getCellRect(row, 0, true));
            at = dialog.getBounds();
            reopen.accept(next, page.getAsInt()); // нове вікно спершу, потім старе геть: без миготіння
            dialog.dispose();
        }
    }
}
