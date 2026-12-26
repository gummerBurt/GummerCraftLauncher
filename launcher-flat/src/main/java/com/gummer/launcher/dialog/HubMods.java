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
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * 21.12.2026 (гаммер схвалив: «Список модів на сторінці збірки ... знайдений мод підсвітити»): назви модів збірки
 * стовпцями за алфавітом, а ті, що збіглись з пошуком, першими і виділені.
 */
final class HubMods extends JComponent implements DockFlow.Tall {

    private static final int ROW = 24, COL = 176, MAX = 30;
    /** Назви за публікацією і часом її зміни: сторінка відкривається повторно без мережі. */
    private static final Map<String, List<Hub.Mod>> KNOWN = new LinkedHashMap<String, List<Hub.Mod>>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<Hub.Mod>> e) {
            return size() > MAX;
        }
    };

    private final List<Hub.Mod> names = new ArrayList<Hub.Mod>();
    private final int hits;
    /** Над яким модом миша, -1: над жодним, що має сторінку. */
    private int over = -1;

    HubMods(List<Hub.Mod> all, String query) {
        List<Hub.Mod> rest = new ArrayList<Hub.Mod>();
        for (Hub.Mod n : all) (hit(n.name, query) ? names : rest).add(n);
        hits = names.size();
        names.addAll(rest);
        setToolTipText("");
        // 25.12.2026 (rraccoon: «дав би зразу клікабельність щоб відкрити сторінку моду»)
        MouseAdapter a = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                over(at(e.getX(), e.getY()));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                over(-1);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                int n = at(e.getX(), e.getY());
                String url = n < 0 || !SwingUtilities.isLeftMouseButton(e) ? null : page(names.get(n));
                if (url != null) com.skcraft.launcher.swing.SwingHelper.openURL(url, HubMods.this);
            }
        };
        addMouseListener(a);
        addMouseMotionListener(a);
    }

    static boolean any(List<Hub.Mod> all, String query) {
        for (Hub.Mod n : all) if (hit(n.name, query)) return true;
        return false;
    }

    /** Сторінка мода на сайті, з якого його взято; null: у збірці лише файл, звідки він, невідомо. */
    static String page(Hub.Mod m) {
        if (m.project != null && m.project.matches("[A-Za-z0-9]{4,16}")) return "https://modrinth.com/mod/" + m.project;
        return m.curse > 0 ? "https://www.curseforge.com/projects/" + m.curse : null;
    }

    static boolean pages(List<Hub.Mod> all) {
        for (Hub.Mod m : all) if (page(m) != null) return true;
        return false;
    }

    private void over(int n) {
        int now = n >= 0 && page(names.get(n)) != null ? n : -1;
        if (now == over) return;
        Rectangle was = cell(over);
        over = now;
        setCursor(now < 0 ? null : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        if (was != null) repaint(was);
        if (now >= 0) repaint(cell(now));
    }

    private Rectangle cell(int n) {
        int c = cols(getWidth()), cw = getWidth() / c;
        return n < 0 ? null : new Rectangle(n % c * cw, 8 + n / c * ROW, cw, ROW);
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
    static List<Hub.Mod> load(Hub.Item i) throws java.io.IOException {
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
        TreeMap<String, Hub.Mod> sorted = new TreeMap<String, Hub.Mod>((a, b) -> {
            int c = a.compareToIgnoreCase(b);
            return c != 0 ? c : a.compareTo(b);
        });
        for (Hub.Mod m : mods) {
            String t = m.project == null ? null : real.get(m.project);
            t = t == null || t.trim().isEmpty() ? m.name : t.trim();
            Hub.Mod same = sorted.get(t);
            if (!t.isEmpty() && (same == null || page(same) == null)) sorted.put(t, new Hub.Mod(t, m.project, m.curse));
        }
        List<Hub.Mod> out = new ArrayList<Hub.Mod>(sorted.values());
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
        if (n < 0) return null;
        Hub.Mod m = names.get(n);
        return page(m) == null ? m.name : com.skcraft.launcher.util.SharedLocale.tr("community.hub.modPage", m.name, m.project != null ? "Modrinth" : "CurseForge");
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
            String s = HubView.cut(names.get(n).name, fm, cw - 26);
            if (hit) {
                g.setColor(DockUi.alpha(p.accent, 60));
                g.fillRoundRect(x + 6, y + 1, fm.stringWidth(s) + 14, ROW - 2, 10, 10);
            }
            int base = y + (ROW - fm.getHeight()) / 2 + fm.getAscent();
            g.setColor(n == over ? p.accentText : hit ? p.text : p.text2);
            g.drawString(s, x + 13, base);
            if (n == over) g.fillRect(x + 13, base + 2, fm.stringWidth(s), 1);
        }
        g.dispose();
    }
}
