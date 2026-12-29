/*
 * SK's Minecraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher.swing;

import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableModel;
import java.util.LinkedHashMap;
import java.util.Map;

public class InstanceTable extends DefaultTable {

    public InstanceTable() {
        super();
        setTableHeader(null);
        setShowVerticalLines(false);
        setRowHeight(48);
        setFocusable(false); // don't highlight single cell or row
        // GummerCraft 19.11.2026 (власник: «Коли я тисну "імпорт збірки" ... на мілісекунду показується бекграунд
        // модрінта»): рядок «Імпорт збірки» не вибирається взагалі, тож ні фон, ні сторінка Modrinth, ні кнопки не
        // встигають змінитись; замість вибору викликається onImportRow
        setSelectionModel(new javax.swing.DefaultListSelectionModel() {
            @Override
            public void setSelectionInterval(int index0, int index1) {
                if (importRowAt(index1) || stubRowAt(index1)) return;
                super.setSelectionInterval(index0, index1);
            }

            @Override
            public void addSelectionInterval(int index0, int index1) {
                if (importRowAt(index1) || stubRowAt(index1)) return;
                super.addSelectionInterval(index0, index1);
            }
        });
        setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION); // як у DefaultTable, для нової моделі
        // 16.12.2026 (тестер: «табуляція не циклічна ... між тими версіями, які в тебе є»): Tab і Shift+Tab ходять по
        // збірках по колу (вийти зі списку: Ctrl+Tab, як у кожній таблиці Swing)
        bindTab("TAB", 1);
        bindTab("shift TAB", -1);
        // 17.12.2026 (тест 1.46, гаммер: «клавіші (стрілки) в боковому меню не працюють»): таблиця не бере фокус
        // (setFocusable(false) вище), тож її власні стрілки не спрацьовували ніколи. Стрілки на рівні вікна: поле
        // вводу, список і «Робочий стіл», що мають свої стрілки, забирають їх раніше
        bindStep("UP", -1);
        bindStep("DOWN", 1);
        // 18.12.2026 (тест 1.46 (9), 101): Enter після стрілок веде на сторінку обраної збірки, далі стрілки ходять по її
        // кнопках аж до «Грати» (PadNav у launcher-flat через {@link #keyboardEnter})
        putClientProperty("gc.padSidebar", Boolean.TRUE);
        // 18.12.2026 (107): список збірок це зона клавіатури 2 (PadNav.ZONE у launcher-flat): Tab між зонами, а збірки стрілками
        putClientProperty("gc.padZone", 2);
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(javax.swing.KeyStroke.getKeyStroke("ENTER"), "gc.enter");
        getActionMap().put("gc.enter", new javax.swing.AbstractAction() {
            @Override
            public boolean isEnabled() {
                if (!keyArmed || keyboardEnter == null || !isShowing() || getSelectedRow() < 0) return false;
                java.awt.Component f = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                // Enter у полі вводу, на кнопці чи у випадному списку належить їм
                return !(f instanceof javax.swing.text.JTextComponent || f instanceof javax.swing.AbstractButton || f instanceof javax.swing.JComboBox);
            }

            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                keyArmed = false;
                keyboardEnter.accept(InstanceTable.this);
            }
        });
        addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                keyArmed = false; // збірку обрали мишею: Enter більше не про неї
            }
        });
    }

    /** 18.12.2026: що робить Enter після стрілок у боковому меню (ставить launcher-flat), null: нічого. */
    public static volatile java.util.function.Consumer<java.awt.Component> keyboardEnter;
    /** 18.12.2026: стрілка вгору з першої збірки, коли список у фокусі (ставить launcher-flat), null: нічого. */
    public static volatile java.util.function.Consumer<java.awt.Component> keyboardTop;
    /** Останню збірку обрано стрілками чи Tab, а не мишею. */
    private boolean keyArmed;

    private void bindStep(String key, final int dir) {
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(javax.swing.KeyStroke.getKeyStroke(key), "gc.step." + key);
        // коли список у фокусі (повернулись стрілкою ліворуч зі сторінки збірки): ті самі кроки, без підписів папок
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(javax.swing.KeyStroke.getKeyStroke(key), "gc.step." + key);
        getActionMap().put("gc.step." + key, new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (!isShowing()) return;
                int from = getSelectedRow();
                int row = nextByTab(from, dir);
                // без кола, як звичайні стрілки: з останньої збірки вниз нікуди
                if (row < 0 || from >= 0 && (dir > 0 ? row < from : row > from)) {
                    // 18.12.2026 (тест 1.46 (10), 107: «до вибору встановлені/додати+ я дійти не зміг»): список у фокусі
                    // (навігація стрілками), вище першої збірки: на перемикач над списком
                    if (dir < 0 && keyboardTop != null && isFocusOwner()) keyboardTop.accept(InstanceTable.this);
                    return;
                }
                setRowSelectionInterval(row, row);
                keyArmed = true;
                scrollRectToVisible(getCellRect(row, 0, true));
            }
        });
    }

    private void bindTab(String key, final int dir) {
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(javax.swing.KeyStroke.getKeyStroke(key), "gc." + key);
        getActionMap().put("gc." + key, new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                int row = nextByTab(getSelectedRow(), dir);
                if (row < 0) return;
                setRowSelectionInterval(row, row);
                keyArmed = true;
                scrollRectToVisible(getCellRect(row, 0, true));
            }
        });
    }

    /**
     * Наступний рядок для Tab, -1: немає куди. У «Встановлених» лише справжні збірки (без «Робочого столу», підписів
     * папок і «+ Додати збірку», який перекидав у «Додати»), у «Додати» ще й сторінки Modrinth та CurseForge.
     */
    int nextByTab(int from, int dir) {
        int n = getRowCount();
        if (n == 0 || !(getModel() instanceof InstanceTableModel)) return -1;
        InstanceTableModel m = (InstanceTableModel) getModel();
        int row = from < 0 ? (dir > 0 ? -1 : n) : from;
        for (int k = 0; k < n; k++) {
            row = Math.floorMod(row + dir, n);
            int model = convertRowIndexToModel(row);
            com.skcraft.launcher.Instance i = m.getInstanceAt(model);
            if (m.isCollapsedStubAt(model) || InstanceTableModel.isImportRow(i) || InstanceTableModel.isAddRow(i)
                    || InstanceTableModel.isFolderRow(i) || InstanceTableModel.isDesktopRow(i)) continue;
            if (m.isInstalledOnly() && InstanceTableModel.isBrowser(i)) continue;
            return row == from ? -1 : row;
        }
        return -1;
    }

    /**
     * 21.11.2026 (власник: «згортати та розгортати категорії кліканням на назву категорії»): висота підпису розділу над
     * рядком у пікселях (0, якщо підпису немає). Задає вигляд, що вміє згортати розділи «Встановлених»; null: згортання немає.
     * Клік лівою по підпису згортає чи розгортає розділ і рядок не вибирає; згорнутий розділ це рядок-заглушка лише з підписом.
     */
    public java.util.function.IntUnaryOperator captionHeight;

    /** 16.12.2026: перетягування збірок і папок (FolderDrag); true: подію оброблено. null: вигляд папок не має. */
    public java.util.function.Predicate<java.awt.event.MouseEvent> mouseHook;
    /** Малювання поверх списку (що і куди тягнуть). */
    public java.util.function.Consumer<java.awt.Graphics2D> overlay;

    @Override
    protected void processMouseMotionEvent(java.awt.event.MouseEvent e) {
        if (mouseHook != null && mouseHook.test(e)) return;
        super.processMouseMotionEvent(e);
    }

    @Override
    public void paint(java.awt.Graphics g) {
        super.paint(g);
        if (overlay == null) return;
        java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
        overlay.accept(g2);
        g2.dispose();
    }

    @Override
    protected void processMouseEvent(java.awt.event.MouseEvent e) {
        if (mouseHook != null && mouseHook.test(e)) {
            e.consume();
            return;
        }
        final int caption = captionAt(e.getPoint());
        if (caption >= 0) {
            if (e.getID() == java.awt.event.MouseEvent.MOUSE_PRESSED && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                final InstanceTableModel m = (InstanceTableModel) getModel();
                javax.swing.SwingUtilities.invokeLater(() -> m.toggleSectionAt(caption));
            }
            e.consume();
            return;
        }
        super.processMouseEvent(e);
    }

    /** Рядок моделі, чий підпис розділу (клік згортає його) у цій точці, або -1. */
    public int captionAt(java.awt.Point p) {
        if (captionHeight == null || !(getModel() instanceof InstanceTableModel)) return -1;
        int viewRow = rowAtPoint(p);
        if (viewRow < 0) return -1;
        InstanceTableModel m = (InstanceTableModel) getModel();
        int row = convertRowIndexToModel(viewRow);
        return m.isToggleCaptionAt(row) && (m.isCollapsedStubAt(row) || p.y - getCellRect(viewRow, 0, true).y < captionHeight.applyAsInt(viewRow)) ? row : -1;
    }

    /** 21.11.2026: рядок-заглушка згорнутого розділу не вибирається; стрілки його перестрибують. */
    private boolean stubRowAt(int viewRow) {
        if (viewRow < 0 || !(getModel() instanceof InstanceTableModel)) return false;
        InstanceTableModel m = (InstanceTableModel) getModel();
        int row;
        try {
            row = convertRowIndexToModel(viewRow);
        } catch (IndexOutOfBoundsException e) {
            return false;
        }
        if (!m.isCollapsedStubAt(row)) return false;
        if (java.awt.EventQueue.getCurrentEvent() instanceof java.awt.event.KeyEvent) {
            int sel = getSelectedRow();
            int dir = sel >= 0 && sel > viewRow ? -1 : 1;
            int next = viewRow + dir;
            while (next >= 0 && next < getRowCount() && m.isCollapsedStubAt(convertRowIndexToModel(next))) next += dir;
            if (next >= 0 && next < getRowCount() && next != sel) {
                final int n = next;
                javax.swing.SwingUtilities.invokeLater(() -> {
                    setRowSelectionInterval(n, n);
                    scrollRectToVisible(getCellRect(n, 0, true));
                });
            }
        }
        return true;
    }

    /** 19.11.2026: що робити, коли гравець натиснув рядок «Імпорт збірки» (вікно імпорту). */
    public Runnable onImportRow;

    private boolean importRowAt(int viewRow) {
        if (viewRow < 0 || !(getModel() instanceof InstanceTableModel)) return false;
        int row;
        try {
            row = convertRowIndexToModel(viewRow);
        } catch (IndexOutOfBoundsException e) {
            return false;
        }
        InstanceTableModel m = (InstanceTableModel) getModel();
        if (row >= m.getRowCount() || !InstanceTableModel.isImportRow(m.getInstanceAt(row))) return false;
        // 21.11.2026: стрілки (клавіатура, геймпад Steam Deck) рядок імпорту перестрибують, вікно не відкривають:
        // інакше прохід списком униз відкривав «Імпорт з інших лаунчерів» сам. Вікно лише на клік мишею
        java.awt.AWTEvent ev = java.awt.EventQueue.getCurrentEvent();
        if (ev instanceof java.awt.event.KeyEvent) {
            int sel = getSelectedRow();
            int next = viewRow + (sel >= 0 && sel > viewRow ? -1 : 1);
            if (next >= 0 && next < getRowCount() && next != sel) {
                final int n = next;
                javax.swing.SwingUtilities.invokeLater(() -> {
                    setRowSelectionInterval(n, n);
                    scrollRectToVisible(getCellRect(n, 0, true));
                });
            }
            return true;
        }
        Runnable r = onImportRow;
        if (r != null) javax.swing.SwingUtilities.invokeLater(r);
        return true;
    }

    /**
     * GummerCraft 16.11.2026: окрема мітка на кожен текст назви збірки (він в HTML). Спільна мітка розбирала HTML заново
     * для кожного рядка на кожній перемальовці; тепер лише коли текст рядка змінився. Лише для звичайного рендерера.
     */
    private final Map<Object, DefaultTableCellRenderer> htmlLabels = new LinkedHashMap<Object, DefaultTableCellRenderer>(32, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Object, DefaultTableCellRenderer> eldest) {
            return size() > 64;
        }
    };

    @Override
    public TableCellRenderer getCellRenderer(int row, int column) {
        TableCellRenderer base = super.getCellRenderer(row, column);
        if (base != null && base.getClass() == DefaultTableCellRenderer.UIResource.class) {
            Object value = getValueAt(row, column);
            if (value instanceof String && ((String) value).startsWith("<html")) {
                DefaultTableCellRenderer r = htmlLabels.get(value);
                if (r == null) {
                    r = new com.gummer.launcher.swing.StableHtmlRenderer.UIResource(); // 28.11.2026: без розбору HTML на кожному кадрі
                    htmlLabels.put(value, r);
                }
                return r;
            }
        }
        return base;
    }

    @Override
    public void setModel(TableModel dataModel) {
        super.setModel(dataModel);
        try {
            getColumnModel().getColumn(0).setMaxWidth(48);
        } catch (ArrayIndexOutOfBoundsException e) {
        }
    }
}
