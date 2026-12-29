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
 * <p>29.12.2026 (гравець у TikTok: «коли нажимаєш любу клавішу типу модів де вилазе ще 1 вікно то основне вікно
 * перестає працювати»): заслонка тепер лише над збірками списку. Чат, «Головна», новини, акаунт і кнопки вікна працюють
 * поруч з «Керуванням» і «Модами». Дія зі збіркою (запуск, оновлення, видалення, «Помічник», меню збірки, налаштування)
 * спершу закриває це вікно ({@link #close}): інакше воно тримало б старі дані збірки і записало б їх поверх нових.</p>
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
        final boolean mods = InstanceManageDialog.isModsWindow(page);
        if (same(instance, mods) && page != InstanceManageDialog.FIND_MODS && open.dialog instanceof InstanceManageDialog) {
            ((InstanceManageDialog) open.dialog).go(page);
            open.dialog.toFront();
            return;
        }
        Rectangle place = place();
        InstanceManageDialog d = InstanceManageDialog.openModeless(frame, launcher, instance, page, host, place);
        cover(new Blocker(frame, list, table, d, instance, d::currentPage, mods, reopen), d);
    }

    /** Те саме для вікна модів «Vanilla (Rust)». */
    static void openHorizon(JFrame frame, JComponent list, JTable table, Launcher launcher, Instance instance, int page,
                            BiConsumer<Instance, Integer> reopen) {
        if (same(instance, true)) {
            open.dialog.toFront();
            return;
        }
        Rectangle place = place();
        HorizonModsDialog h = HorizonModsDialog.openModeless(frame, launcher, instance, page, place);
        cover(new Blocker(frame, list, table, h.window(), instance, h::currentPage, true, reopen), h.window());
    }

    /** Відкрите зараз вікно, або null. Лише в потоці інтерфейсу. */
    private static Blocker open;

    /** Це саме вікно вже відкрите для цієї збірки: другий клік по «Збірка» чи «Моди» лише виводить його наперед. */
    private static boolean same(Instance i, boolean mods) {
        return open != null && open.shown == i && open.mods == mods && open.dialog.isShowing();
    }

    /** Де відкривати: там, де щойно стояло попереднє вікно. */
    private static Rectangle place() {
        Rectangle r = at != null ? at : open != null && open.dialog.isShowing() ? open.dialog.getBounds() : null;
        at = null;
        return r;
    }

    private static void cover(final Blocker b, JDialog d) {
        Blocker was = open;
        open = b;
        b.install();
        d.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                b.remove();
                if (open == b) open = null;
            }
        });
        if (was != null) was.dialog.dispose(); // нове вже на екрані: без миготіння
    }

    /** Закрити «Керування» чи «Моди» перед дією зі збіркою з головного вікна (немає відкритого: нічого). */
    static void close() {
        Blocker b = open;
        if (b == null) return;
        open = null;
        b.dialog.dispose();
    }

    /** 29.12.2026: закрити, лише якщо відкрито саме цю збірку (її починають ставити чи оновлювати). */
    static void closeFor(Instance i) {
        if (open != null && open.shown.getName().equals(i.getName())) close();
    }

    /** Кожен пункт меню збірки спершу закриває відкрите вікно; саме меню його не чіпає. */
    static void guard(MenuElement m) {
        for (MenuElement e : m.getSubElements()) {
            // JMenuItem кличе слухачів від останнього доданого, тож цей спрацює перед дією пункту
            if (e instanceof JMenuItem && !(e instanceof JMenu)) ((JMenuItem) e).addActionListener(x -> close());
            guard(e);
        }
    }

    /**
     * Список збірок перечитано: якщо збірку відкритого вікна видалили, оновили чи встановили повз нього, вікно закривається,
     * бо тримає старий об'єкт і записало б старі дані поверх нових.
     */
    static void reread(Launcher launcher) {
        Blocker b = open;
        if (b == null) return;
        Instance now = null;
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) {
                if (i.getName() != null && i.getName().equals(b.shown.getName())) now = i;
            }
        }
        if (!stale(b.shown, now)) return;
        close();
    }

    static boolean stale(Instance shown, Instance now) {
        if (now == shown) return false;
        return now == null || now.isInstalled() != shown.isInstalled() || !java.util.Objects.equals(now.getVersion(), shown.getVersion());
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
                    if (SwingUtilities.isLeftMouseButton(e)) clicked(e);
                    else pass(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) pass(e);
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e) {
                    JScrollPane sp = (JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, Blocker.this.list);
                    if (sp == null) pass(e);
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

        /** Права кнопка (меню збірки) і колесо полиці йдуть списку, наче заслонки немає. */
        private void pass(MouseEvent e) {
            list.dispatchEvent(SwingUtilities.convertMouseEvent(this, e, list));
        }

        /** Рядок встановленої збірки під точкою заслонки, або -1. */
        private int rowAt(int x, int y) {
            if (!list.isShowing() || !(table.getModel() instanceof InstanceTableModel)) return -1;
            Point p = SwingUtilities.convertPoint(this, x, y, list);
            if (!list.getVisibleRect().contains(p)) return -1;
            InstanceTableModel model = (InstanceTableModel) table.getModel();
            if (!model.isInstalledOnly()) return -1; // «Додати +»: звичайний список, вибирати можна як завжди
            // підпис папки не збірка: клік по ньому згортає папку і поруч з вікном
            if (list instanceof com.skcraft.launcher.swing.InstanceTable && ((com.skcraft.launcher.swing.InstanceTable) list).captionAt(p) >= 0) return -1;
            int row = list instanceof PackShelf ? ((PackShelf) list).indexAt(p) : table.rowAtPoint(p);
            if (row < 0 || row >= table.getRowCount()) return -1;
            Instance i = model.getInstanceAt(row);
            return i != null && i.isLocal() && !InstanceTableModel.isBrowser(i) ? row : -1;
        }

        /**
         * Заслонка є лише над збірками, решта вікна живе. Те, що лежить над списком (розгорнутий чат, підказка), теж
         * отримує свої кліки.
         */
        @Override
        public boolean contains(int x, int y) {
            return rowAt(x, y) >= 0 && !under(x, y);
        }

        /** Над списком у цій точці лежить щось інше з верхніх шарів вікна. */
        private boolean under(int x, int y) {
            JLayeredPane lp = frame.getLayeredPane();
            for (Component c : lp.getComponents()) {
                if (c == this || !c.isVisible() || c == frame.getContentPane() || SwingUtilities.isDescendingFrom(list, c)) continue;
                if (JLayeredPane.getLayer((JComponent) (c instanceof JComponent ? c : lp)) <= JLayeredPane.DEFAULT_LAYER) continue;
                // оздоба (сніг, тіні) кліків не ловить, тож і тут не рахується
                for (Component k = SwingUtilities.getDeepestComponentAt(c, x - c.getX(), y - c.getY()); k != null && k != lp; k = k.getParent()) {
                    if (k.getMouseListeners().length + k.getMouseMotionListeners().length + k.getMouseWheelListeners().length > 0) return true;
                }
            }
            return false;
        }

        private void clicked(MouseEvent e) {
            Instance next = null;
            int row = rowAt(e.getX(), e.getY());
            if (row >= 0) {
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
            if (next == null) { // ця сама збірка чи без вікна модів: «Керування» спливає наперед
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
