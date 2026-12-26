/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.curseforge.CurseBrowse;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 25.12.2026 (ідея №42 гравця: «більше фільтрів для завантаження модів, приблизно як у Prism Launcher»): кнопка «Фільтри»
 * пошуку в «Додати +» і у вікні збірки. Кілька категорій одразу, де працює мод, відкритий код і «не показувати
 * встановлені». CurseForge приймає одну категорію і не знає, де мод працює, тож зайвого там немає.
 */
final class ModFilters extends JButton {
    private static final Logger log = Logger.getLogger(ModFilters.class.getName());
    private static final int WIDTH = 330;

    private final Launcher launcher;
    /** Пошук усередині збірки: видно, що з модів уже встановлено. */
    private final boolean build;
    private final Set<String> cats = new LinkedHashSet<String>();
    private ModrinthBrowse.Kind kind = ModrinthBrowse.Kind.MOD;
    private boolean curse, open, hide;
    private int side;
    private Integer curseCat;
    private List<Object[]> curseCats = new ArrayList<Object[]>();
    private final Timer later;
    private JPopupMenu menu;
    private JButton reset;

    ModFilters(Launcher launcher, boolean build, Runnable changed) {
        this.launcher = launcher;
        this.build = build;
        // кілька кліків поспіль у вікні фільтрів це один пошук
        later = new Timer(350, e -> changed.run());
        later.setRepeats(false);
        LookUi.secondary(this);
        setFocusable(false);
        addActionListener(e -> showMenu());
        label();
    }

    /** Інша вкладка чи сайт: категорії в них різні, решта вибору лишається. */
    void kind(ModrinthBrowse.Kind k, boolean cf) {
        if (k != kind || cf != curse) {
            cats.clear();
            curseCat = null;
            curseCats = new ArrayList<Object[]>();
        }
        kind = k;
        curse = cf;
        label();
        if (isShowing()) load();
    }

    /** Категорії CurseForge у фоні. Лише коли сторінку показано: наш cf.php не має отримувати запит з кожного старту. */
    void load() {
        if (!curse || !curseCats.isEmpty()) return;
        final ModrinthBrowse.Kind k = kind;
        ModrinthBrowse.POOL.submit(() -> {
            try {
                final List<Object[]> got = CurseBrowse.categories(launcher, k);
                SwingUtilities.invokeLater(() -> {
                    if (k != kind || !curse) return;
                    curseCats = got;
                    if (menu != null && menu.isVisible()) {
                        fill();
                        menu.pack();
                    }
                });
            } catch (Exception e) {
                log.log(Level.INFO, "No CurseForge categories", e);
            }
        });
    }

    /** Скинути все; пошук не починає. */
    void clear() {
        later.stop();
        cats.clear();
        curseCat = null;
        side = 0;
        open = hide = false;
        label();
    }

    int count() {
        return cats.size() + (curseCat != null ? 1 : 0) + (side() != ModrinthBrowse.Filter.POPULAR ? 1 : 0) + (open() ? 1 : 0) + (hidden() ? 1 : 0);
    }

    /** Для порівняння, чи змінився пошук. */
    String key() {
        return categories() + "|" + curseCat + "|" + side() + "|" + open() + "|" + hidden();
    }

    /** Категорії Modrinth через кому або null. */
    String categories() {
        return cats.isEmpty() ? null : String.join(",", cats);
    }

    Integer curseCategory() {
        return curseCat;
    }

    ModrinthBrowse.Filter side() {
        return !sides() || side == 0 ? ModrinthBrowse.Filter.POPULAR : side == 1 ? ModrinthBrowse.Filter.CLIENT : ModrinthBrowse.Filter.SERVER;
    }

    boolean open() {
        return open && !curse;
    }

    boolean hidden() {
        return hide && hideable();
    }

    private boolean sides() {
        return !curse && kind == ModrinthBrowse.Kind.MOD;
    }

    /** У «Додати +» збірку ще не обрано, тож «встановлено» там знають лише модпаки. */
    private boolean hideable() {
        return build || kind == ModrinthBrowse.Kind.MODPACK;
    }

    private String[] names() {
        return kind == ModrinthBrowse.Kind.MOD ? ModrinthBrowse.MOD_CATEGORIES : kind == ModrinthBrowse.Kind.RESOURCEPACK
                ? ModrinthBrowse.RESOURCEPACK_CATEGORIES : kind == ModrinthBrowse.Kind.SHADER ? ModrinthBrowse.SHADER_CATEGORIES
                : ModrinthBrowse.MODPACK_CATEGORIES;
    }

    private void label() {
        int n = count();
        setText(n == 0 ? tr("community.filters") : tr("community.filtersOn", n));
        setForeground(n == 0 ? null : LookTheme.palette().accentText);
        if (reset != null) reset.setEnabled(n > 0);
    }

    /** Ширина стала: з числом кнопка не ширша, і рядок пошуку не смикається. */
    @Override
    public Dimension getPreferredSize() {
        Dimension d = super.getPreferredSize();
        FontMetrics fm = getFontMetrics(getFont());
        d.width += Math.max(0, fm.stringWidth(tr("community.filtersOn", 88)) - fm.stringWidth(getText()));
        return d;
    }

    private void picked() {
        label();
        later.restart();
    }

    private void showMenu() {
        // меню нове щоразу: повторний клік по кнопці має його закрити (DockUi.showInside)
        menu = DockUi.menu();
        load();
        fill();
        DockUi.showInside(menu, this, 0, getHeight() + 2);
    }

    private void fill() {
        JPanel col = new JPanel();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setOpaque(false);
        col.setBorder(new EmptyBorder(4, 12, 10, 12));
        if (hideable() || !curse) {
            HubFilters.Wrap w = head(col, tr("filters.show"));
            if (sides()) {
                final HubFilters.Chip client = chip(w, tr("manage.browse.sort.client"), side == 1), server = chip(w, tr("manage.browse.sort.server"), side == 2);
                client.setToolTipText(tr("manage.browse.sort.tip"));
                server.setToolTipText(tr("manage.browse.sort.tip"));
                client.addActionListener(e -> side(1, client, server));
                server.addActionListener(e -> side(2, server, client));
            }
            if (!curse) {
                final HubFilters.Chip c = chip(w, tr("filters.open"), open);
                c.setToolTipText(tr("filters.open.tip"));
                c.addActionListener(e -> {
                    c.on(open = !open);
                    picked();
                });
            }
            if (hideable()) {
                final HubFilters.Chip c = chip(w, tr("filters.hide"), hide);
                c.addActionListener(e -> {
                    c.on(hide = !hide);
                    picked();
                });
            }
        }
        HubFilters.Wrap w = head(col, tr(curse ? "filters.catsOne" : "filters.cats"));
        if (curse) {
            final List<HubFilters.Chip> all = new ArrayList<HubFilters.Chip>();
            for (final Object[] o : curseCats) {
                final HubFilters.Chip c = chip(w, (String) o[1], o[0].equals(curseCat));
                all.add(c);
                c.addActionListener(e -> {
                    curseCat = o[0].equals(curseCat) ? null : (Integer) o[0];
                    for (HubFilters.Chip x : all) x.on(x == c && curseCat != null);
                    picked();
                });
            }
        } else {
            for (final String n : names()) {
                final HubFilters.Chip c = chip(w, tr("mpage.cat." + n), cats.contains(n));
                c.addActionListener(e -> {
                    if (!cats.remove(n)) cats.add(n);
                    c.on(cats.contains(n));
                    picked();
                });
            }
        }
        reset = LookUi.secondary(new JButton(tr("community.filtersClear")));
        reset.setFocusable(false);
        reset.setAlignmentX(LEFT_ALIGNMENT);
        reset.setEnabled(count() > 0);
        reset.addActionListener(e -> {
            clear();
            fill();
            menu.revalidate();
            menu.repaint();
            later.restart();
        });
        col.add(Box.createVerticalStrut(10));
        col.add(reset);
        menu.removeAll();
        menu.add(col);
    }

    private void side(int n, HubFilters.Chip me, HubFilters.Chip other) {
        side = side == n ? 0 : n;
        me.on(side == n);
        other.on(false);
        picked();
    }

    private static HubFilters.Chip chip(HubFilters.Wrap w, String text, boolean on) {
        HubFilters.Chip c = new HubFilters.Chip(text, on, false);
        w.add(c);
        return c;
    }

    private static HubFilters.Wrap head(JPanel col, String text) {
        JLabel l = DockUi.plain(text, 12.5f, true, LookTheme.palette().text2);
        l.setBorder(new EmptyBorder(8, 0, 6, 0));
        l.setAlignmentX(LEFT_ALIGNMENT);
        col.add(l);
        HubFilters.Wrap w = new HubFilters.Wrap(WIDTH);
        w.setAlignmentX(LEFT_ALIGNMENT);
        col.add(w);
        return w;
    }
}
