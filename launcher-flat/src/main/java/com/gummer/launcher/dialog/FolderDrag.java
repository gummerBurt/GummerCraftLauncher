/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.manage.BuildFolders;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.InstanceTable;
import com.skcraft.launcher.swing.InstanceTableModel;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;

/**
 * 16.12.2026 (гаммер: «переміщати папки збірок, а також самі збірки всередині папок»): перетягування в боковому меню
 * (Liquid Glass і Класика, лише «Встановлені»). Збірку в папку, між збірками папки і назад; папку чи розділ (Fabric,
 * Forge...) за підпис, папки завжди над розділами. У самому розділі збірки свого порядку не мають. Збірки з зірочкою в
 * папці завжди зверху. Клік по підпису згортає, правий клік відкриває меню.
 */
final class FolderDrag {

    private static final int START = 8;

    private final InstanceTable table;
    private final InstanceTableModel model;
    private final Runnable changed;

    /** Що натиснуто: збірка ({@link #key}) або підпис розділу чи папки ({@link #section}, як InstanceTableModel.sectionAt). */
    private String key, section, title;
    /** Звичайний розділ збірки (fabric, forge...): лише в ньому вона стоїть поза папками. */
    private String home;
    private boolean starred;
    private Point pressed, at;
    /** 17.12.2026: рядок натиснутої збірки (вибирається на відпусканні, якщо її не тягнули). */
    private int pressedRow = -1;
    private boolean active;
    /** Куди: папка (null: з папок), перед ким; малюється лінія чи рамка. */
    private boolean target;
    private String toFolder, before;
    /** Куди: місце у своєму звичайному розділі ({@link #home}), або null. */
    private String toSection;
    private Rectangle box;
    private int line = -1;

    private FolderDrag(InstanceTable table, InstanceTableModel model, Runnable changed) {
        this.table = table;
        this.model = model;
        this.changed = changed;
    }

    static FolderDrag install(InstanceTable table, InstanceTableModel model, Runnable changed) {
        FolderDrag d = new FolderDrag(table, model, changed);
        table.mouseHook = d::mouse;
        table.overlay = d::paint;
        return d;
    }

    private boolean onCaption(int row, int y) {
        int h = table.captionHeight == null ? 0 : table.captionHeight.applyAsInt(row);
        return model.isCollapsedStubAt(row) || y - table.getCellRect(row, 0, true).y < h;
    }

    /** true: подію оброблено, таблиця її не бачить. */
    boolean mouse(MouseEvent e) {
        int id = e.getID();
        if (id != MouseEvent.MOUSE_PRESSED && id != MouseEvent.MOUSE_RELEASED && id != MouseEvent.MOUSE_DRAGGED) return false;
        if (!model.isInstalledOnly()) {
            reset();
            return false;
        }
        int row = table.rowAtPoint(e.getPoint());
        String caption = row >= 0 && onCaption(row, e.getY()) ? model.sectionAt(row) : null;
        if (e.isPopupTrigger() && caption != null && !active) {
            reset();
            BuildFolders.Folder f = model.folderAt(row);
            if (f != null) FolderMenu.show(table, e.getX(), e.getY(), f, changed);
            else if (!BuildFolders.sections().isEmpty() || !BuildFolders.inside(caption).isEmpty()) FolderMenu.showSection(table, e.getX(), e.getY(), caption, changed);
            return true;
        }
        if (id == MouseEvent.MOUSE_PRESSED) {
            reset();
            if (!SwingUtilities.isLeftMouseButton(e)) return caption != null;
            pressed = e.getPoint();
            if (caption != null) {
                section = caption;
                title = model.installedCaption(model.getInstanceAt(row), null);
                return true;
            }
            Instance i = row < 0 || onCaption(row, e.getY()) ? null : model.getInstanceAt(row);
            if (i != null && i.isLocal() && !InstanceTableModel.isBrowser(i)) {
                key = BuildFolders.keyOf(i);
                title = i.getTitle() != null ? i.getTitle() : i.getName();
                starred = model.isStarred(i);
                home = InstanceTableModel.installedSectionOf(i);
                // 17.12.2026 (тест 1.46 (8), гаммер: «перетягнув - відпустив, а обраною лишилась збірка, яка і була
                // обраною»): таблиця не бачить натискання, вибір ставиться на відпусканні, лише якщо збірку не тягнули
                pressedRow = row;
                return true;
            }
            return false;
        }
        if (id == MouseEvent.MOUSE_DRAGGED) {
            if (key == null && section == null) return false;
            if (!active && pressed.distance(e.getPoint()) < START) return true;
            active = true;
            at = e.getPoint();
            aim();
            table.scrollRectToVisible(new Rectangle(0, at.y - 20, 1, 40));
            table.repaint();
            return true;
        }
        if (!SwingUtilities.isLeftMouseButton(e)) return caption != null;
        if (!active) {
            boolean toggle = section != null && section.equals(caption);
            boolean own = section != null;
            int pick = key != null ? pressedRow : -1;
            reset();
            if (toggle) model.toggleSectionAt(row);
            if (pick >= 0 && pick < table.getRowCount()) { // простий клік по збірці: вибрати, як звичайний клік у списку
                table.setRowSelectionInterval(pick, pick);
                return true;
            }
            return own;
        }
        boolean go = target;
        String k = key, f = section, to = toFolder, b = before, in = toSection;
        reset();
        table.repaint();
        if (go) {
            // 16.12.2026 (гаммер: «папки і розділи вперемішку ... так і зроби»): папки і розділи в одному порядку
            if (f != null) BuildFolders.moveSection(shown(), f, b);
            else if (in != null) BuildFolders.moveInside(in, builds(in), k, b);
            else BuildFolders.put(k, to, b);
            changed.run();
        }
        return true;
    }

    /** Папки і розділи меню по порядку (крім ГК і «Сховані»: вони не тягнуться). */
    private java.util.List<String> shown() {
        java.util.LinkedHashSet<String> l = new java.util.LinkedHashSet<String>();
        for (int r = 0; r < table.getRowCount(); r++) {
            String s = model.sectionAt(r);
            if (s != null) l.add(s);
        }
        return new java.util.ArrayList<String>(l);
    }

    /** Збірки розділу по порядку. */
    private java.util.List<String> builds(String sec) {
        java.util.List<String> l = new java.util.ArrayList<String>();
        for (int r = 0; r < table.getRowCount(); r++) if (sec.equals(model.sectionAt(r))) l.add(BuildFolders.keyOf(model.getInstanceAt(r)));
        return l;
    }

    private void reset() {
        starred = false;
        key = section = title = home = toFolder = toSection = before = null;
        pressed = at = null;
        pressedRow = -1;
        box = null;
        line = -1;
        active = target = false;
    }

    private void aim() {
        target = false;
        box = null;
        line = -1;
        toFolder = toSection = before = null;
        int n = table.getRowCount();
        if (n == 0 || at.x < 0 || at.x > table.getWidth()) return;
        if (section != null) {
            aimSection(n);
            return;
        }
        int row = at.y < 0 ? 0 : table.rowAtPoint(at);
        if (row < 0) row = n - 1;
        BuildFolders.Folder f = model.folderAt(row);
        Rectangle r = table.getCellRect(row, 0, true);
        r.width = table.getWidth();
        BuildFolders.Folder mine = BuildFolders.folderOf(key);
        final String sec = model.sectionAt(row);
        // 16.12.2026: у своєму розділі (Fabric, Forge...) збірка теж стає, куди її поставили; в чужому їй місця немає
        boolean inHome = f == null && sec != null && sec.equals(home) && !BuildFolders.hidden(key) && !onCaption(row, at.y);
        if (f == null && !inHome) { // звичайні розділи: прибрати з папки
            if (mine == null) return;
            target = true;
            return;
        }
        if (inHome) toSection = sec;
        else toFolder = f.id;
        if (onCaption(row, at.y)) {
            target = mine == null || !mine.id.equals(f.id);
            box = new Rectangle(r.x, r.y, r.width, model.isCollapsedStubAt(row) ? r.height : table.captionHeight.applyAsInt(row));
            return;
        }
        int cap = table.captionHeight.applyAsInt(row);
        String here = BuildFolders.keyOf(model.getInstanceAt(row));
        boolean after = at.y > r.y + cap + (r.height - cap) / 2;
        boolean star = model.isStarred(model.getInstanceAt(row));
        if (star != starred) { // зірочки завжди зверху: найближче дозволене місце це межа між ними та рештою
            int edge = row;
            while (edge > 0 && sec.equals(model.sectionAt(edge - 1))) edge--;
            while (edge < n && sec.equals(model.sectionAt(edge)) && model.isStarred(model.getInstanceAt(edge))) edge++;
            boolean end = edge >= n || !sec.equals(model.sectionAt(edge));
            before = end ? null : BuildFolders.keyOf(model.getInstanceAt(edge));
            boolean own = inHome ? mine == null : mine != null && mine.id.equals(f.id);
            // вже стоїть на межі: остання зірочка або перша збірка без неї
            target = !own || !key.equals(before) && !(starred && edge > 0 && key.equals(BuildFolders.keyOf(model.getInstanceAt(edge - 1))));
            Rectangle q = table.getCellRect(end ? edge - 1 : edge, 0, true);
            if (target) line = end ? q.y + q.height : q.y + table.captionHeight.applyAsInt(edge);
            return;
        }
        if (after) {
            boolean last = row + 1 >= n || !sec.equals(model.sectionAt(row + 1));
            before = last ? null : BuildFolders.keyOf(model.getInstanceAt(row + 1));
        } else {
            before = here;
        }
        target = !here.equals(key) && !key.equals(before);
        if (target) line = after ? r.y + r.height : r.y + cap;
    }

    /** Папка чи розділ стає між будь-якими папками і розділами (над ГК і під «Сховані» не можна: вони не тягнуться). */
    private void aimSection(int n) {
        // 17.12.2026 (тест 1.46, гаммер: папку «не можу поміняти місцями» з розділом одразу під нею): раніше місце бралось
        // за серединою сусіднього розділу, і над його назвою чи першою збіркою папка лишалась на місці. Тепер як у
        // звичних списках: навів на розділ нижче себе, і папка стає після нього; на розділ вище, і стає перед ним
        // 17.12.2026 ~21:50 (тест 1.46 (7), гаммер: «папка досі міняється тільки з папками через одну»): риска стрибала в
        // кінець сусіда, далеко від курсора; хто вів мишу до риски, опинявся над наступним розділом, і місце стрибало ще
        // далі. Тепер місце це межа між розділами, яку курсор уже перейшов: межа «пройдена», коли курсор нижче середини
        // назви розділу під нею. Риска завжди біля курсора, і навести на неї стійко
        java.util.List<String> ids = new java.util.ArrayList<String>();
        java.util.List<int[]> span = new java.util.ArrayList<int[]>(); // верх, низ, середина назви
        for (int row = 0; row < n; row++) {
            String f = model.sectionAt(row);
            if (f == null) continue;
            Rectangle r = table.getCellRect(row, 0, true);
            int last = ids.size() - 1;
            if (last >= 0 && ids.get(last).equals(f)) { // рядки одного розділу підряд (між рядками бувають проміжки)
                span.get(last)[1] = r.y + r.height;
            } else {
                int cap = model.isCollapsedStubAt(row) || table.captionHeight == null ? r.height : table.captionHeight.applyAsInt(row);
                ids.add(f);
                span.add(new int[]{r.y, r.y + r.height, r.y + Math.max(1, cap) / 2});
            }
        }
        int me = ids.indexOf(section);
        if (me < 0 || ids.isEmpty()) return;
        int slot = 0; // перед яким розділом стати (ids.size(): у кінець)
        for (int i = 0; i < ids.size(); i++) if (at.y >= span.get(i)[2]) slot = i + 1;
        if (slot == me || slot == me + 1) return; // своє місце
        if (slot < ids.size()) put(ids.get(slot), span.get(slot)[0]);
        else put(null, span.get(ids.size() - 1)[1]);
    }

    private void put(String beforeId, int y) {
        java.util.List<String> l = shown();
        int me = 0, to = l.size();
        for (int i = 0; i < l.size(); i++) {
            if (l.get(i).equals(section)) me = i;
            if (l.get(i).equals(beforeId)) to = i;
        }
        if (to == me || to == me + 1) return; // на своєму місці
        before = beforeId;
        line = y;
        target = true;
    }

    void paint(Graphics2D g) {
        if (!active || at == null) return;
        Color a = LookTheme.palette().accent;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(a);
        if (target && box != null) {
            com.gummer.launcher.look.Edge.pill(g, box.x + 1, box.y, box.width - 2, box.height, 12, null, a, 2.0);
        }
        if (line >= 0) g.fillRoundRect(4, Math.max(0, Math.min(line - 1, table.getHeight() - 3)), table.getWidth() - 8, 3, 3, 3);
        String t = title;
        if (target && section == null && toFolder == null && (toSection == null || BuildFolders.folderOf(key) != null)) t = com.skcraft.launcher.util.SharedLocale.tr("folders.out");
        FolderMenu.ghost(g, table, at, null, t);
    }
}
