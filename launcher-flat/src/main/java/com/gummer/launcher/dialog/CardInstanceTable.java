/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.PackLook;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.InstanceTable;
import com.skcraft.launcher.swing.InstanceTableModel;

import javax.swing.*;
import javax.swing.event.TableModelEvent;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * Дизайн 1.35: список збірок картками. Кожен рядок це заокруглена картка, вибрана підсвічена кольором своєї збірки
 * (смужка ліворуч), під мишею світліша. Над першим сервером і над першою збіркою для одиночної гри підпис розділу.
 */
public class CardInstanceTable extends InstanceTable {

    private static final int BASE_ROW_H = 46;
    private static final int BASE_CAPTION_H = 22;
    private static final int BASE_GAP = 3;
    /** Місце під зірочку праворуч (paintStars), поверх 6 px, які текст і так лишає до краю. */
    private static final int STAR_RESERVE = 13;
    /** 17.11.2026: розміри з множником (розгорнуте скло, setZoom). */
    private double zoom = 1.0;
    private int ROW_H = BASE_ROW_H;
    private int CAPTION_H = BASE_CAPTION_H;
    private int GAP = BASE_GAP;

    private int hoverRow = -1;
    /** 21.11.2026: вміст клітинки заглушки згорнутого розділу виштовхується за межі рядка (видно лише підпис). */
    private static final javax.swing.border.Border STUB_BORDER = BorderFactory.createEmptyBorder(4000, 0, 0, 0);

    private static final Color TEXT = new Color(222, 222, 222);
    /** Рамки клітинок: [є підпис розділу][перша колонка]. */
    private javax.swing.border.Border[][] BORDERS = borders(BASE_CAPTION_H, 6);

    private static javax.swing.border.Border[][] borders(int caption, int left) {
        return new javax.swing.border.Border[][]{
                {BorderFactory.createEmptyBorder(0, 0, 0, 0), BorderFactory.createEmptyBorder(0, left, 0, 0)},
                {BorderFactory.createEmptyBorder(caption, 0, 0, 0), BorderFactory.createEmptyBorder(caption, left, 0, 0)}};
    }

    /**
     * 17.11.2026 (власник: «в повноекранці масштабувати (збільшити)» список Liquid Glass): висота карток, підписи,
     * колонка іконок, текст і іконки (модель) з множником. 1 у звичайному вікні.
     */
    public void setZoom(double z) {
        if (z == zoom) return;
        zoom = z;
        ROW_H = (int) Math.round(BASE_ROW_H * z);
        CAPTION_H = (int) Math.round(BASE_CAPTION_H * z);
        GAP = Math.max(2, (int) Math.round(BASE_GAP * z));
        BORDERS = borders(CAPTION_H, (int) Math.round(6 * z));
        if (getColumnCount() > 0) {
            int w = (int) Math.round(48 * z);
            getColumnModel().getColumn(0).setMaxWidth(w);
            getColumnModel().getColumn(0).setMinWidth(w);
            getColumnModel().getColumn(0).setPreferredWidth(w);
        }
        if (getModel() instanceof InstanceTableModel) ((InstanceTableModel) getModel()).setZoom(z);
        updateRowHeights();
        revalidate();
        repaint();
    }

    /** 20.12.2026 (1.46.1): назва і підпис малюються напряму ({@link com.gummer.launcher.swing.RowText}), без HTML. */
    private final TextCell textCell = new TextCell();

    private static final class TextCell extends javax.swing.table.DefaultTableCellRenderer {
        private final java.util.Map<String, com.gummer.launcher.swing.RowText> parsed =
                new java.util.LinkedHashMap<String, com.gummer.launcher.swing.RowText>(32, 0.75F, true) {
                    @Override
                    protected boolean removeEldestEntry(java.util.Map.Entry<String, com.gummer.launcher.swing.RowText> eldest) {
                        return size() > 64;
                    }
                };
        private com.gummer.launcher.swing.RowText row;

        /** 23.12.2026: дітей немає, розкладати нічого, а Swing після validate кожної комірки питає у Windows, де миша (2-3 мс на кадр). */
        @Override
        public void validate() {
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean sel, boolean focus, int r, int c) {
            setFont(table.getFont());
            final int size = getFont().getSize();
            row = parsed.computeIfAbsent(size + "|" + value, k -> com.gummer.launcher.swing.RowText.parse((String) value, size));
            setText(row.plain()); // не малюється, для екранних читачів
            return this; // колір і рамку ставить prepareRenderer
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (row == null) return;
            Graphics2D g2 = (Graphics2D) g.create();
            com.gummer.launcher.look.TextAA.apply(g2);
            Insets in = getInsets();
            row.paint(g2, getFont(), getForeground(), in.left, in.top, getHeight() - in.top - in.bottom);
            g2.dispose();
        }
    }

    public CardInstanceTable() {
        setRowHeight(ROW_H);
        setSelectionBackground(new Color(0, 0, 0, 0));
        MouseAdapter hover = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                setHover(rowAtPoint(e.getPoint()));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                setHover(-1);
            }
        };
        addMouseListener(hover);
        addMouseMotionListener(hover);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        captionHeight = row -> captionFor(row) != null ? CAPTION_H : 0; // 21.11.2026: клік по підпису згортає розділ
    }

    /** 21.11.2026: рядок-заглушка згорнутого розділу «Встановлених» (лише підпис, без картки). */
    private boolean stubAt(int row) {
        Instance inst = instanceAt(row);
        return inst != null && ((InstanceTableModel) getModel()).isCollapsedStub(inst);
    }

    /**
     * 21.11.2026: трикутник біля підпису розділу, що згортається: вниз, коли розгорнутий, вправо, коли згорнутий.
     * Малюється, а не символом шрифту: у Inter немає гарантованих ▸ і ▾.
     */
    public static void caret(Graphics2D g2, int x, int baseline, int size, boolean collapsed) {
        int cy = baseline - size / 2 - 1;
        Polygon p = new Polygon();
        if (collapsed) {
            p.addPoint(x, cy - size / 2);
            p.addPoint(x + size * 2 / 3, cy);
            p.addPoint(x, cy + size / 2);
        } else {
            p.addPoint(x - 1, cy - size / 3);
            p.addPoint(x + size - 1, cy - size / 3);
            p.addPoint(x + size / 2 - 1, cy + size / 3);
        }
        g2.fillPolygon(p);
    }

    /** 17.11.2026: модель скорочує текст під ширину колонки (довге переносилось і обрізалось знизу). */
    @Override
    public void doLayout() {
        super.doLayout();
        if (getModel() instanceof InstanceTableModel && getColumnCount() > 1) {
            int w = getColumnModel().getColumn(1).getWidth() - 6;
            ((InstanceTableModel) getModel()).setStarReserve((int) Math.round(STAR_RESERVE * zoom));
            if (((InstanceTableModel) getModel()).setTextArea(getFont(), w)) repaint();
        }
    }

    /** Повний текст скороченого рядка. */
    @Override
    public String getToolTipText(MouseEvent e) {
        int row = rowAtPoint(e.getPoint());
        if (row >= 0 && getModel() instanceof InstanceTableModel) {
            String full = ((InstanceTableModel) getModel()).tooltipAt(convertRowIndexToModel(row));
            if (full != null) return full;
        }
        return super.getToolTipText(e);
    }

    private void setHover(int row) {
        if (row != hoverRow) {
            int old = hoverRow;
            hoverRow = row;
            // лише дві картки (стара і нова під мишею), не весь список
            repaintRow(old);
            repaintRow(row);
        }
    }

    private void repaintRow(int row) {
        if (row >= 0 && row < getRowCount()) {
            Rectangle r = getCellRect(row, 0, true);
            repaint(0, r.y, getWidth(), r.height);
        }
    }

    @Override
    public TableCellRenderer getCellRenderer(int row, int column) {
        Object value = getValueAt(row, column);
        if (value instanceof String && ((String) value).startsWith("<html")) return textCell;
        return super.getCellRenderer(row, column);
    }

    @Override
    public void tableChanged(TableModelEvent e) {
        super.tableChanged(e);
        // висота рядків: над першим рядком розділу місце під підпис. JTable при повному оновленні скидає висоти, тож
        // ставимо їх одразу, до перемальовування (17.11.2026: раніше лише через invokeLater, і один кадр список
        // малювався з неправильною розкладкою, «блим» через секунду після старту); invokeLater лишається про запас
        if (getModel() instanceof InstanceTableModel) updateRowHeights();
        SwingUtilities.invokeLater(this::updateRowHeights);
    }

    private void updateRowHeights() {
        for (int row = 0; row < getRowCount(); row++) {
            int h = stubAt(row) ? CAPTION_H + GAP : ROW_H + (captionFor(row) != null ? CAPTION_H : 0);
            if (getRowHeight(row) != h) setRowHeight(row, h);
        }
    }

    private Instance instanceAt(int row) {
        if (!(getModel() instanceof InstanceTableModel) || row < 0 || row >= getRowCount()) return null;
        try {
            return ((InstanceTableModel) getModel()).getInstanceAt(convertRowIndexToModel(row));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Підпис розділу над рядком або null. */
    private String captionFor(int row) {
        Instance inst = instanceAt(row);
        if (inst == null) return null;
        // 17.11.2026 (власник: «для modrinth зліва зроби категорію (напис) - Модпаки одним кліком»)
        // 19.11.2026: імпорт під Modrinth, у тому ж розділі. 24.11.2026 (власник: «нехай і модрінт, і курс фордж і імпорт
        // збірки будуть під одною категорією "модпаки одним кліком", хз навіщо той чат додав окрему, таку ж категорію»):
        // рядок CurseForge теж; у Бібліотеці і Класиці це вже було, у Склі забули
        if (InstanceTableModel.isImportRow(inst) || InstanceTableModel.isCurseRow(inst)) return null;
        if (InstanceTableModel.isFolderRow(inst)) return inst.getTitle(); // 16.12.2026: порожня папка
        if (InstanceTableModel.isDesktopRow(inst)) return null; // 25.11.2026: «Робочий стіл» угорі «Встановлених» без підпису
        if (InstanceTableModel.isBrowser(inst) && !InstanceTableModel.isAddRow(inst)) return tr("launcher.section.modrinth");
        Instance prev = row > 0 ? instanceAt(row - 1) : null;
        InstanceTableModel m = (InstanceTableModel) getModel();
        if (m.isInstalledOnly()) return m.installedCaption(inst, prev); // 17.11.2026: розділи як в «Усі»
        boolean builtIn = inst.isBuiltIn();
        if (prev != null && prev.isBuiltIn() == builtIn) return null;
        return tr(builtIn ? "look.section.local" : "look.section.servers");
    }

    @Override
    public Component prepareRenderer(TableCellRenderer renderer, int row, int column) {
        Component c = super.prepareRenderer(renderer, row, column);
        if (c instanceof JComponent) {
            JComponent jc = (JComponent) c;
            jc.setOpaque(false);
            // картка ширша за клітинку на GAP згори і знизу: текст по центру картки
            jc.setBorder(stubAt(row) ? STUB_BORDER : BORDERS[captionFor(row) != null ? 1 : 0][column == 0 ? 1 : 0]);
        }
        c.setForeground(isRowSelected(row) ? Color.WHITE : TEXT);
        return c;
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            com.gummer.launcher.look.TextAA.apply(g2);
            Rectangle clip = g2.getClipBounds();
            int width = getWidth();
            for (int row = 0; row < getRowCount(); row++) {
                Rectangle r = getCellRect(row, 0, true);
                if (clip != null && (r.y > clip.y + clip.height || r.y + r.height < clip.y)) continue;
                String caption = captionFor(row);
                int top = r.y + (caption != null ? CAPTION_H : 0);
                if (caption != null) {
                    g2.setFont(Fonts.derive(getFont(), Font.BOLD, (float) (11 * zoom)));
                    g2.setColor(new Color(255, 255, 255, 135));
                    int cx = (int) Math.round(4 * zoom), cb = r.y + CAPTION_H - (int) Math.round(7 * zoom);
                    InstanceTableModel m = (InstanceTableModel) getModel();
                    int mrow = convertRowIndexToModel(row);
                    if (m.isToggleCaptionAt(mrow)) {
                        // 22.11.2026: стрілка перед підписом, як у дереві тек: після «ГаммерКрафт» вона налазила на «т» (на
                        // екрані слово ширше, ніж міряє шрифт), перед підписом відстань не залежить від ширини букв
                        caret(g2, cx + 1, cb, (int) Math.round(6 * zoom), m.isCollapsedStubAt(mrow));
                        cx += (int) Math.round(12 * zoom);
                    }
                    if (m.folderAt(mrow) != null) {
                        int fw = (int) Math.round(11 * zoom);
                        FolderMenu.glyph(g2, cx, cb, fw, m.folderAt(mrow));
                        cx += fw + (int) Math.round(5 * zoom);
                    }
                    g2.drawString(caption, cx, cb);
                }
                if (stubAt(row)) continue; // згорнутий розділ: лише підпис
                int x = 1, y = top + GAP / 2, w = width - 2, h = ROW_H - GAP;
                int arc = (int) Math.round(10 * zoom), bar = (int) Math.round(7 * zoom);
                boolean selected = isRowSelected(row);
                Color accent = PackLook.accentOf(instanceAt(row));
                if (selected) {
                    com.gummer.launcher.look.Edge.pill(g2, x, y, w, h, arc, new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 52),
                            new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 150)); // 20.11.2026: по фізичних пікселях
                    g2.setColor(accent);
                    g2.fillRoundRect(x + 1, y + bar, Math.max(3, (int) Math.round(3 * zoom)), h - 2 * bar, 3, 3);
                } else {
                    g2.setColor(row == hoverRow ? new Color(255, 255, 255, 30) : new Color(255, 255, 255, 11));
                    g2.fillRoundRect(x, y, w, h, arc, arc);
                }
            }
        } finally {
            g2.dispose();
        }
        super.paintComponent(g);
        paintStars(g);
    }

    /**
     * 18.12.2026 (тест 1.46 (10), 41, гаммер: «нехай було як було, але позначка зірочки нехай буде і в боковому меню. Тоді
     * буде ясно, якого хріна модпак тільки на першому місці стоїть»): збірка із зірочкою «Робочого столу» стоїть у своєму
     * розділі першою, тож у меню біля неї та сама жовта зірочка, праворуч у картці.
     */
    private void paintStars(Graphics g) {
        if (!(getModel() instanceof InstanceTableModel)) return;
        InstanceTableModel m = (InstanceTableModel) getModel();
        // 19.12.2026 (гаммер: «Нашо у "Додати+" показувати зірочки на модпаках? ... Це не має сенсу»): зірочка пояснює
        // порядок встановлених збірок, а в «Додати +» (список «Усі») її немає
        if (!m.isInstalledOnly()) return;
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Rectangle clip = g2.getClipBounds();
            int ro = (int) Math.round(5 * zoom);
            for (int row = 0; row < getRowCount(); row++) {
                Rectangle r = getCellRect(row, 0, true);
                if (clip != null && (r.y > clip.y + clip.height || r.y + r.height < clip.y)) continue;
                if (stubAt(row) || !m.isStarred(instanceAt(row))) continue;
                int top = r.y + (captionFor(row) != null ? CAPTION_H : 0);
                double cx = getWidth() - 2 - Math.round(10 * zoom), cy = top + ROW_H / 2.0 + 8 * zoom, ri = ro * 0.45; // 20.12.2026: на рівні другого рядка, щоб назва з онлайном влазила
                java.awt.geom.Path2D.Double star = new java.awt.geom.Path2D.Double();
                for (int k = 0; k < 10; k++) {
                    double a = -Math.PI / 2 + k * Math.PI / 5, rr = k % 2 == 0 ? ro : ri;
                    if (k == 0) star.moveTo(cx + rr * Math.cos(a), cy + rr * Math.sin(a));
                    else star.lineTo(cx + rr * Math.cos(a), cy + rr * Math.sin(a));
                }
                star.closePath();
                g2.setColor(new Color(0xF5, 0xC5, 0x42)); // як зірочка на «Робочому столі»
                g2.fill(star);
            }
        } finally {
            g2.dispose();
        }
    }
}
