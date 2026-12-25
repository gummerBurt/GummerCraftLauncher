/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.manage.ModrinthBrowse;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * 21.12.2026 (гаммер схвалив: «Список модів на сторінці збірки ... знайдений мод підсвітити»): назви модів збірки
 * стовпцями за алфавітом, а ті, що збіглись з пошуком, першими і виділені.
 */
final class HubMods extends JComponent implements DockFlow.Tall {

    private static final int ROW = 24, COL = 176, MAX = 30;
    /** Назви за публікацією і часом її зміни: сторінка відкривається повторно без мережі. */
    private static final Map<String, List<String>> KNOWN = new LinkedHashMap<String, List<String>>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<String>> e) {
            return size() > MAX;
        }
    };

    private final List<String> names = new ArrayList<String>();
    private final int hits;

    HubMods(List<String> all, String query) {
        List<String> rest = new ArrayList<String>();
        for (String n : all) (hit(n, query) ? names : rest).add(n);
        hits = names.size();
        names.addAll(rest);
        setToolTipText("");
    }

    static boolean any(List<String> all, String query) {
        for (String n : all) if (hit(n, query)) return true;
        return false;
    }

    /** Збіг без пробілів і розділових знаків: «jei» і «Just Enough Items (JEI)», «farmersdelight» і «Farmer's Delight». */
    static boolean hit(String name, String query) {
        String q = plain(query);
        return q.length() > 1 && plain(name).contains(q);
    }

    private static String plain(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : (s == null ? "" : s).toLowerCase(Locale.ROOT).toCharArray()) if (Character.isLetterOrDigit(c)) b.append(c);
        return b.toString();
    }

    /** Мережа. Справжні назви з Modrinth; не відповів: ті, що дав сервер з назв файлів. */
    static List<String> load(Hub.Item i) throws java.io.IOException {
        String key = i.id + "/" + i.ver + "/" + i.updated;
        synchronized (KNOWN) {
            if (KNOWN.containsKey(key)) return KNOWN.get(key);
        }
        List<Hub.Mod> mods = Hub.mods(i.id);
        List<String> ids = new ArrayList<String>();
        for (Hub.Mod m : mods) if (m.project != null && !ids.contains(m.project)) ids.add(m.project);
        Map<String, String> real = java.util.Collections.emptyMap();
        boolean whole = true;
        try {
            real = ModrinthBrowse.titles(ids);
        } catch (Exception e) {
            whole = false;
        }
        TreeSet<String> sorted = new TreeSet<String>((a, b) -> {
            int c = a.compareToIgnoreCase(b);
            return c != 0 ? c : a.compareTo(b);
        });
        for (Hub.Mod m : mods) {
            String t = m.project == null ? null : real.get(m.project);
            t = t == null || t.trim().isEmpty() ? m.name : t.trim();
            if (!t.isEmpty()) sorted.add(t);
        }
        List<String> out = new ArrayList<String>(sorted);
        if (whole) synchronized (KNOWN) {
            KNOWN.put(key, out);
        }
        return out;
    }

    private static int cols(int w) {
        return Math.max(1, w / COL);
    }

    private int rows(int w) {
        int c = cols(w);
        return (names.size() + c - 1) / c;
    }

    @Override
    public int heightFor(int w) {
        return rows(w) * ROW + 16;
    }

    private int at(int x, int y) {
        int w = getWidth(), c = cols(w), n = (y - 8) / ROW * c + Math.min(c - 1, x * c / Math.max(1, w));
        return y < 8 || n < 0 || n >= names.size() ? -1 : n;
    }

    @Override
    public String getToolTipText(MouseEvent e) {
        int n = at(e.getX(), e.getY());
        return n < 0 ? null : names.get(n);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = DockUi.smooth(g0);
        LookTheme.Palette p = LookTheme.palette();
        int w = getWidth(), c = cols(w), cw = w / c;
        g.setColor(DockUi.alpha(Color.WHITE, 14));
        g.fillRoundRect(0, 0, w, getHeight(), 16, 16);
        Font plain = Fonts.derive(UIManager.getFont("Label.font"), Font.PLAIN, 12.5f), bold = Fonts.derive(plain, Font.BOLD);
        Rectangle clip = g.getClipBounds();
        for (int n = 0; n < names.size(); n++) {
            int x = n % c * cw, y = 8 + n / c * ROW;
            if (clip != null && (y > clip.y + clip.height || y + ROW < clip.y)) continue;
            boolean hit = n < hits;
            g.setFont(hit ? bold : plain);
            FontMetrics fm = g.getFontMetrics();
            String s = HubView.cut(names.get(n), fm, cw - 26);
            if (hit) {
                g.setColor(DockUi.alpha(p.accent, 60));
                g.fillRoundRect(x + 6, y + 1, fm.stringWidth(s) + 14, ROW - 2, 10, 10);
            }
            g.setColor(hit ? p.text : p.text2);
            g.drawString(s, x + 13, y + (ROW - fm.getHeight()) / 2 + fm.getAscent());
        }
        g.dispose();
    }
}
