/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.manage.BuildFolders;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.*;
import java.awt.*;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;

import static com.skcraft.launcher.util.SharedLocale.tr;

/** 16.12.2026: меню і запитання папок збірок ({@link BuildFolders}), спільні для «Робочого столу» і бокового меню. */
final class FolderMenu {

    private FolderMenu() {
    }

    /**
     * 18.12.2026 (гаммер: «тисну "видалити папку" в боковому меню - вікно підтвердження з'являється знизу зліва»): вікна
     * меню папки ставились по центру рядка, по якому клацнули (рядок бокового меню, плитка), а не лаунчера. Тепер по
     * центру вікна, в якому цей рядок.
     */
    static Component center(Component c) {
        Window w = c == null ? null : SwingUtilities.getWindowAncestor(c);
        return w != null ? w : c;
    }

    /** Запитати назву; null, якщо гравець передумав чи лишив порожньою. */
    static String askName(Component owner, String title, String initial) {
        Object s = JOptionPane.showInputDialog(center(owner), tr("folders.name"), title, JOptionPane.PLAIN_MESSAGE, null, null, initial);
        return s == null || s.toString().trim().isEmpty() ? null : s.toString();
    }

    /** Створити папку з цими збірками. Повертає id або null. */
    static String create(Component owner, Collection<String> keys, Runnable changed) {
        // 19.12.2026 (тест 1.46, 114, гаммер: підказка «не скинулась коли я натиснув кнопку "нова папка", скинулась лише
        // коли я натиснув прямо на підказку»): позначалась лише після створеної папки, тож поки вікно з назвою відкрите
        // чи його скасували, виноска лишалась. Натиснув «Нова папка»: виноска закривається і більше не показується.
        CoachMark.used(CoachMark.FOLDERS_SEEN);
        String name = askName(owner, tr("folders.new"), tr("folders.new"));
        if (name == null) return null;
        String id = BuildFolders.create(name, keys);
        if (id != null && changed != null) changed.run();
        return id;
    }

    /** Підменю «У папку» для збірки. */
    static JMenu of(final Component owner, final Instance i, Icon icon, final Runnable changed) {
        JMenu m = new JMenu(tr("folders.menu"));
        m.setIcon(icon);
        final String key = BuildFolders.keyOf(i);
        BuildFolders.Folder in = BuildFolders.folderOf(key);
        for (final BuildFolders.Folder f : BuildFolders.list()) {
            JMenuItem x = new JMenuItem(f.name);
            x.setEnabled(in == null || !in.id.equals(f.id));
            x.addActionListener(e -> {
                BuildFolders.put(key, f.id, null);
                changed.run();
            });
            m.add(x);
        }
        if (m.getItemCount() > 0) m.addSeparator();
        JMenuItem fresh = new JMenuItem(tr("folders.newMenu"));
        fresh.addActionListener(e -> create(owner, Arrays.asList(key), changed));
        m.add(fresh);
        if (in != null) {
            JMenuItem out = new JMenuItem(tr("folders.out"));
            out.addActionListener(e -> {
                BuildFolders.put(key, null, null);
                changed.run();
            });
            m.add(out);
        }
        return m;
    }

    /**
     * 16.12.2026 (гаммер: «Колір і значок папки ... ідеально, го»): кольори папок. Насичені, щоб відрізнялись і на темному
     * склі Liquid Glass, і на сірому тлі Класики.
     */
    static final String[] COLORS = {"#E5484D", "#F76B15", "#FFC53D", "#46A758", "#12A594", "#3E63DD", "#8E4EC6", "#D6409F"};
    /** Намальовані значки папок (FunIcon, без файлів і ліцензій). */
    static final FunIcon.Kind[] ICONS = {FunIcon.Kind.SWORD, FunIcon.Kind.PICKAXE, FunIcon.Kind.HEART, FunIcon.Kind.STAR,
            FunIcon.Kind.HOUSE, FunIcon.Kind.GRASS, FunIcon.Kind.ROCKET, FunIcon.Kind.SHIELD, FunIcon.Kind.BOLT,
            FunIcon.Kind.MUSIC, FunIcon.Kind.FRIENDS, FunIcon.Kind.MAP};

    /** Колір папки або null. */
    static Color colorOf(BuildFolders.Folder f) {
        if (f == null || f.color == null) return null;
        try {
            return Color.decode(f.color);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Значок папки розміром size або null (тоді іконки збірок усередині). */
    static Icon iconOf(BuildFolders.Folder f, int size) {
        if (f == null || f.icon == null) return null;
        // кличеться з малювання на кожен кадр: готова іконка береться з кешу, а не стискається з картинки щоразу
        java.awt.image.BufferedImage img = BuildFolders.OWN_ICON.equals(f.icon)
                ? com.gummer.launcher.manage.InstanceArt.image(BuildFolders.iconFile(f.id)) : null;
        String key = f.id + "|" + f.icon + "|" + size + "|" + (img == null ? 0 : System.identityHashCode(img));
        Icon done = ICON_CACHE.get(key);
        if (done != null) return done;
        if (BuildFolders.OWN_ICON.equals(f.icon)) {
            done = img == null ? null : new com.skcraft.launcher.swing.CrispIcon(img, size, size);
        } else {
            try {
                done = new FunIcon(FunIcon.Kind.valueOf(f.icon), size);
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
        if (done == null) return null;
        if (ICON_CACHE.size() > 64) ICON_CACHE.clear();
        ICON_CACHE.put(key, done);
        return done;
    }

    private static final java.util.Map<String, Icon> ICON_CACHE = new java.util.HashMap<String, Icon>();

    /** Сітка кнопок усередині підменю: клік закриває все меню. */
    private static JPanel grid(int cols) {
        JPanel g = new JPanel(new GridLayout(0, cols, 4, 4));
        g.setOpaque(false);
        g.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        return g;
    }

    private static JButton cell(Icon icon, String tip, Runnable action) {
        JButton b = new JButton(icon);
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.putClientProperty("JButton.buttonType", "toolBarButton");
        b.setPreferredSize(new Dimension(34, 34));
        b.addActionListener(e -> {
            MenuSelectionManager.defaultManager().clearSelectedPath();
            action.run();
        });
        return b;
    }

    /** Кружечок кольору для кнопки. */
    private static Icon swatch(final Color c, final int size) {
        return new Icon() {
            @Override
            public void paintIcon(Component comp, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int d = size <= 16 ? size - 4 : size, o = (size - d) / 2; // у меню кружечок не більший за значок поруч
                com.gummer.launcher.look.Edge.pill(g, x + o, y + o, d, d, d, c, new Color(255, 255, 255, 90));
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    /** Підменю «Колір» і «Значок» папки. */
    private static void addLook(JPopupMenu p, final Component invoker, final BuildFolders.Folder f, final Runnable changed) {
        JMenu color = new JMenu(tr("folders.color"));
        color.setIcon(swatch(colorOf(f) != null ? colorOf(f) : new Color(0xE0A12E), 16));
        JPanel cs = grid(4);
        for (final String c : COLORS) cs.add(cell(swatch(Color.decode(c), 20), null, () -> {
            BuildFolders.setColor(f.id, c);
            changed.run();
        }));
        color.add(cs);
        JMenuItem noColor = new JMenuItem(tr("folders.colorNone"));
        noColor.setEnabled(f.color != null);
        noColor.addActionListener(e -> {
            BuildFolders.setColor(f.id, null);
            changed.run();
        });
        color.add(noColor);
        p.add(color);

        JMenu icon = new JMenu(tr("folders.icon"));
        Icon now = iconOf(f, 16);
        icon.setIcon(now != null ? now : new FunIcon(FunIcon.Kind.FOLDER, 16));
        JPanel is = grid(6);
        for (final FunIcon.Kind k : ICONS) is.add(cell(new FunIcon(k, 22), null, () -> {
            BuildFolders.setIcon(f.id, k.name());
            changed.run();
        }));
        icon.add(is);
        JMenuItem own = new JMenuItem(tr("folders.iconOwn"));
        own.addActionListener(e -> pickOwn(invoker, f, changed));
        icon.add(own);
        JMenuItem noIcon = new JMenuItem(tr("folders.iconNone"));
        noIcon.setEnabled(f.icon != null);
        noIcon.addActionListener(e -> {
            BuildFolders.setIcon(f.id, null);
            changed.run();
        });
        icon.add(noIcon);
        p.add(icon);
    }

    /** Свій PNG чи JPG на значок папки: системне вікно вибору, зменшення у фоні. */
    private static void pickOwn(final Component invoker, final BuildFolders.Folder f, final Runnable changed) {
        final java.io.File source = new com.gummer.launcher.swing.NativeFileDialog(invoker)
                .title(tr("folders.iconOwn"))
                .filter("PNG, JPG, GIF, BMP", "png", "jpg", "jpeg", "gif", "bmp")
                .openFile();
        if (source == null) return;
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                BuildFolders.setOwnIcon(f.id, source);
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    changed.run();
                } catch (Exception ex) {
                    Throwable c = ex.getCause() != null ? ex.getCause() : ex;
                    SwingHelper.showErrorDialog(center(invoker), tr("manage.art.failed", c.getMessage()), tr("folders.icon"));
                }
            }
        }.execute();
    }

    /**
     * 16.12.2026 (гаммер: «губляться між купою можливостей»): окремий розділ меню збірки з підписом «Робочий стіл»:
     * «У папку», «Сховати збірку», «Нотатка...».
     */
    static void addDeskGroup(JPopupMenu popup, Component owner, Instance i, Icon folderIcon, Icon icon, Runnable changed) {
        if (!i.isLocal()) return;
        popup.addSeparator();
        JLabel cap = new JLabel(tr("builds.deskGroup"));
        cap.putClientProperty("FlatLaf.styleClass", "small");
        cap.setForeground(UIManager.getColor("Label.disabledForeground"));
        cap.setBorder(BorderFactory.createEmptyBorder(4, 12, 2, 12));
        popup.add(cap);
        popup.add(of(owner, i, folderIcon, changed));
        addBuildItems(popup, owner, i, icon, changed);
    }

    /**
     * 16.12.2026: «Сховати збірку» і «Нотатка...» в меню збірки (бокове меню і стіл). Збірки ГК не ховаються
     * (гаммер: «Збірки ГК сховати не можна»), нотатку можна будь-якій.
     */
    static void addBuildItems(JPopupMenu popup, final Component owner, final Instance i, Icon icon, final Runnable changed) {
        final String key = BuildFolders.keyOf(i);
        if (BuildFolders.canHide(i)) {
            final boolean hidden = BuildFolders.hidden(key);
            JMenuItem h = new JMenuItem(tr(hidden ? "builds.unhide" : "builds.hide"), icon);
            h.addActionListener(e -> {
                BuildFolders.setHidden(key, !hidden);
                changed.run();
            });
            popup.add(h);
        }
        JMenuItem n = new JMenuItem(tr("builds.note"), icon);
        n.addActionListener(e -> {
            Object s = JOptionPane.showInputDialog(owner, tr("builds.noteAsk", BuildFolders.MAX_NOTE), tr("builds.note"),
                    JOptionPane.PLAIN_MESSAGE, null, null, BuildFolders.note(i));
            if (s == null) return;
            BuildFolders.setNote(key, s.toString());
            changed.run();
        });
        popup.add(n);
    }

    /** Меню папки: назва, колір і значок, видалення. */
    static void show(final Component invoker, int x, int y, final BuildFolders.Folder f, final Runnable changed) {
        JPopupMenu p = new JPopupMenu();
        addLook(p, invoker, f, changed);
        p.addSeparator();
        JMenuItem rename = new JMenuItem(tr("folders.rename"));
        rename.addActionListener(e -> {
            String n = askName(invoker, tr("folders.rename"), f.name);
            if (n == null) return;
            BuildFolders.rename(f.id, n);
            changed.run();
        });
        p.add(rename);
        JMenuItem delete = new JMenuItem(tr("folders.delete"));
        delete.addActionListener(e -> {
            if (!f.builds.isEmpty() && !SwingHelper.confirmDialog(center(invoker), tr("folders.deleteConfirm", f.name), tr("folders.delete"))) return;
            BuildFolders.delete(f.id);
            changed.run();
        });
        p.add(delete);
        p.show(invoker, x, y);
    }

    /** Меню підпису звичайного розділу (Fabric, Forge...), коли переставляли розділи чи збірки в ньому. */
    static void showSection(Component invoker, int x, int y, final String section, final Runnable changed) {
        JPopupMenu p = new JPopupMenu();
        if (!BuildFolders.inside(section).isEmpty()) {
            JMenuItem builds = new JMenuItem(tr("folders.buildsReset"));
            builds.addActionListener(e -> {
                BuildFolders.resetInside(section);
                changed.run();
            });
            p.add(builds);
        }
        JMenuItem reset = new JMenuItem(tr("folders.sectionsReset"));
        reset.addActionListener(e -> {
            BuildFolders.resetSections();
            changed.run();
        });
        if (!BuildFolders.sections().isEmpty()) p.add(reset);
        p.show(invoker, x, y);
    }

    /** Меню порожнього місця «Робочого столу» (з 20.12.2026 DesktopPage.emptyMenu з пунктами палітри, тут лише нова папка). */
    static void showEmpty(final Component invoker, int x, int y, final Runnable changed) {
        JPopupMenu p = new JPopupMenu();
        JMenuItem fresh = new JMenuItem(tr("folders.newMenu"));
        fresh.addActionListener(e -> create(invoker, Collections.<String>emptyList(), changed));
        p.add(fresh);
        p.show(invoker, x, y);
    }

    /** Те, що тягнуть, біля вказівника: іконка (або без неї) і назва. */
    static void ghost(Graphics2D g0, Component c, Point at, Icon icon, String title) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        com.gummer.launcher.look.TextAA.apply(g);
        g.setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 12.5f));
        FontMetrics fm = g.getFontMetrics();
        String t = title.length() > 26 ? title.substring(0, 25) + "…" : title;
        int iw = icon == null ? 0 : 24, w = fm.stringWidth(t) + 24 + iw, h = 32;
        int x = Math.max(2, Math.min(at.x + 12, c.getWidth() - w - 2)), y = at.y + 8;
        com.gummer.launcher.look.Edge.pill(g, x, y, w, h, 14, new Color(28, 31, 38, 235), com.gummer.launcher.look.LookTheme.palette().accent);
        if (icon != null) {
            Graphics2D gi = (Graphics2D) g.create();
            double s = 20.0 / Math.max(1, icon.getIconWidth());
            gi.translate(x + 9, y + 6);
            gi.scale(s, s);
            icon.paintIcon(c, gi, 0, 0);
            gi.dispose();
        }
        g.setColor(Color.WHITE);
        g.drawString(t, x + 12 + iw, y + (h + fm.getAscent() - fm.getDescent()) / 2);
        g.dispose();
    }

    /**
     * Маленька папка перед підписом розділу в боковому меню (колір підпису вже вибрано). 16.12.2026: папка зі значком
     * малює значок, з кольором малюється цим кольором.
     */
    static void glyph(Graphics2D g, int x, int baseline, int w, BuildFolders.Folder f) {
        int h = Math.round(w * 0.72f), y = baseline - h + 1;
        Icon icon = iconOf(f, w + 2);
        if (icon != null) {
            icon.paintIcon(null, g, x - 1, baseline - w);
            return;
        }
        Color c = colorOf(f);
        Color was = g.getColor();
        if (c != null) g.setColor(c);
        g.fillRoundRect(x, y - 2, w / 2, 5, 3, 3);
        g.fillRoundRect(x, y, w, h, 3, 3);
        g.setColor(was);
    }
}
