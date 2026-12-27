/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Find;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.look.LookTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 21.12.2026 (гаммер: «треба зробити по них адекватний пошук і фільтрацію ... коли їх буде по 1000?»): рядок фільтрів під
 * вкладками «Спільноти». Кнопка фільтра з'являється, лише коли є з чого обирати (хоча б два значення). Значення і скільки їх
 * рахує сервер. У кожної вкладки свої фільтри.
 * <p>
 * 23.12.2026 (гаммер: «ЧОМУ ТИ НАПЕРЕД не береш необхідне місце під слоти А ВОНО ДИНАМІЧНО ПРЯМО НА ОЧАХ ГРАВЦЯ ... стрибає»):
 * рядок виникав лише з відповіддю сервера і зсував список на 40 px. Тепер місце під нього є завжди, а кнопки стоять від
 * першого кадру: ті, що були минулого разу ({@link #PREF_CHIPS}).
 */
final class HubFilters extends JPanel {

    private static final int H = 30, GAP = 6, SIDE = 14, VERSIONS = 15;
    private static final Map<String, FunIcon.Kind> TAG_ICONS = new HashMap<String, FunIcon.Kind>();

    static {
        TAG_ICONS.put("fps", FunIcon.Kind.BOLT);
        TAG_ICONS.put("vanilla", FunIcon.Kind.GRASS);
        TAG_ICONS.put("tech", FunIcon.Kind.WRENCH);
        TAG_ICONS.put("magic", FunIcon.Kind.STAR);
        TAG_ICONS.put("adventure", FunIcon.Kind.MAP);
        TAG_ICONS.put("horror", FunIcon.Kind.EYE);
        TAG_ICONS.put("build", FunIcon.Kind.HOUSE);
        TAG_ICONS.put("hard", FunIcon.Kind.SWORD);
        TAG_ICONS.put("house", FunIcon.Kind.HOUSE);
        TAG_ICONS.put("castle", FunIcon.Kind.SHIELD);
        TAG_ICONS.put("modern", FunIcon.Kind.COMPUTER);
        TAG_ICONS.put("city", FunIcon.Kind.MAP);
        TAG_ICONS.put("farm", FunIcon.Kind.PICKAXE);
        TAG_ICONS.put("redstone", FunIcon.Kind.BOLT);
        TAG_ICONS.put("machine", FunIcon.Kind.WRENCH);
        TAG_ICONS.put("decor", FunIcon.Kind.STAR);
        TAG_ICONS.put("interior", FunIcon.Kind.DOOR);
        TAG_ICONS.put("nature", FunIcon.Kind.GRASS);
        TAG_ICONS.put("statue", FunIcon.Kind.FRIENDS);
        TAG_ICONS.put("spawn", FunIcon.Kind.GLOBE);
    }

    private final Runnable changed;
    private final Map<String, Map<String, String>> chosen = new HashMap<String, Map<String, String>>();
    private final Map<String, Map<String, List<Find.Facet>>> facets = new HashMap<String, Map<String, List<Find.Facet>>>();
    private final List<Chip> chips = new ArrayList<Chip>();
    private String kind = Hub.BUILD, found = "";
    /** Панель широка: усі фільтри видно одразу, без спільної кнопки. */
    private static final int WIDE = 620;
    private boolean wide;

    @Override
    public void setBounds(int x, int y, int w, int h) {
        super.setBounds(x, y, w, h);
        if (w <= 0 || wide == w >= WIDE) return;
        wide = !wide;
        sync();
    }

    private static final String PREF_CHIPS = "community.hub.chips.";

    /** {@code row}: у цьому розділі фільтри бувають («Моя колекція» без них). */
    HubFilters(Runnable changed, boolean row) {
        super(null);
        this.changed = changed;
        setOpaque(false);
        setVisible(row);
        if (row) sync();
    }

    /** Чи стоїть кнопка фільтра: за відповіддю сервера, а до неї як минулого разу (перший раз усі звичайні). */
    private boolean offered(String key) {
        if (chosen().containsKey(key)) return true;
        if (facets.containsKey(kind)) return values(key).size() >= 2;
        String was = com.gummer.launcher.prefs.LauncherPrefs.getString(PREF_CHIPS + kind, "");
        return was.isEmpty() ? !Find.UTAG.equals(key) : java.util.Arrays.asList(was.split(",")).contains(key);
    }

    private void remember(String k) {
        StringBuilder b = new StringBuilder("-");
        for (String key : keys(k)) {
            List<Find.Facet> l = facets.get(k).get(key);
            if (l != null && l.size() >= 2) b.append(',').append(key);
        }
        if (!b.toString().equals(com.gummer.launcher.prefs.LauncherPrefs.getString(PREF_CHIPS + k, ""))) {
            com.gummer.launcher.prefs.LauncherPrefs.set(PREF_CHIPS + k, b.toString());
        }
    }

    /** Обрані фільтри цієї вкладки. */
    Map<String, String> chosen() {
        Map<String, String> m = chosen.get(kind);
        return m == null ? Collections.<String, String>emptyMap() : m;
    }

    void clear() {
        chosen.remove(kind);
        sync();
    }

    void kind(String k) {
        kind = k;
        found = "";
        sync();
    }

    /** Відповідь на першу сторінку; {@code total} менше нуля: число не показувати. */
    void answer(String k, Map<String, List<Find.Facet>> f, int total) {
        if (f != null) {
            facets.put(k, f);
            List<Find.Facet> tags = f.get(Find.UTAG); // меню тегів відкриється вже перекладеним
            List<String> said = new ArrayList<String>();
            if (tags != null) for (Find.Facet x : tags) said.addAll(com.gummer.launcher.look.Say.titles(x.value));
            com.gummer.launcher.look.Say.ready(said, com.gummer.launcher.manage.DescTranslate.POST, 3000, this::sync);
            if (total < 0) remember(k);
        }
        if (!k.equals(kind)) return;
        found = total < 0 ? "" : tr("community.hub.found", total);
        sync();
    }

    private static String[] keys(String kind) {
        // 21.12.2026: і теги гравців (Find.UTAG) у всіх трьох вкладках
        if (Hub.SCHEM.equals(kind)) return new String[]{Find.TAG, Find.MC, Find.UTAG};
        if (Hub.SKIN.equals(kind)) return new String[]{Find.TAG, Find.UTAG};
        return Hub.LOOK.equals(kind) ? new String[]{Find.UTAG} : Hub.BUILD.equals(kind) ? new String[]{Find.MC, Find.LOADER, Find.TAG, Find.UTAG}
                : new String[]{Find.PACK, Find.MC, Find.UTAG};
    }

    private List<Find.Facet> values(String key) {
        Map<String, List<Find.Facet>> m = facets.get(kind);
        List<Find.Facet> l = m == null ? null : m.get(key);
        return l == null ? Collections.<Find.Facet>emptyList() : l;
    }

    /** Напис значення: модлоадер і категорія мають назви, решта як є. */
    private static String text(String key, String v) {
        if (Find.TAG.equals(key)) return tag(v);
        if (Find.UTAG.equals(key)) return "#" + com.gummer.launcher.look.Say.tag(v);
        String s = Find.LOADER.equals(key) ? HubView.version(v, "") : v;
        return s.isEmpty() ? v : s;
    }

    /** Назва категорії; у скінів вони ті самі, що в «Каталозі скінів». */
    private static String tag(String t) {
        return tr((Find.SKIN_TAGS.contains(t) ? "skinCatalog.cat." : "community.tag.") + t);
    }

    static String tags(Collection<String> tags) {
        StringBuilder b = new StringBuilder();
        for (String t : tags) if (Find.TAGS.contains(t) || Find.SCHEM_TAGS.contains(t) || Find.SKIN_TAGS.contains(t)) b.append(b.length() > 0 ? ", " : "").append(tag(t));
        return b.toString();
    }

    /*
     * 22.12.2026: чотири кнопки фільтрів у вузькій панелі стискались до «Моди...», «Кате...». Тепер одна кнопка «Фільтри»
     * з числом обраних, усі значення в її вікні, а поруч лише обране, з хрестиком.
     */
    private void sync() {
        removeAll();
        chips.clear();
        boolean any = false;
        for (String k : keys(kind)) any |= offered(k);
        if (any && wide) { // місця досить: кожен фільтр своєю кнопкою
            for (final String k : keys(kind)) {
                String v = chosen().get(k);
                if (!offered(k)) continue;
                Chip c = new Chip(v == null ? tr("community.filter." + k) : text(k, v), v != null, true);
                c.setToolTipText(tr("community.filter." + k));
                c.addActionListener(e -> menu(c, k));
                c.cross = () -> choose(k, null);
                chips.add(c);
                add(c);
            }
        } else if (any) {
            int n = chosen().size();
            final Chip all = new Chip(n == 0 ? tr("community.filters") : tr("community.filtersOn", n), false, true);
            all.setToolTipText(tr("community.filters"));
            all.addActionListener(e -> panel(all));
            chips.add(all);
            add(all);
            for (final String k : keys(kind)) {
                String v = chosen().get(k);
                if (v == null) continue;
                Chip c = new Chip(text(k, v), true, true);
                c.setToolTipText(tr("community.filter." + k));
                c.addActionListener(e -> menu(c, k));
                c.cross = () -> choose(k, null);
                chips.add(c);
                add(c);
            }
        }
        revalidate();
        repaint();
    }

    /** Усі фільтри вкладки одним вікном: розділ за розділом, клік по значенню обирає його, по обраному знімає. */
    private void panel(Chip at) {
        final JPopupMenu m = DockUi.menu();
        JPanel col = new JPanel();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setOpaque(false);
        col.setBorder(new EmptyBorder(4, 12, 10, 12));
        for (final String k : keys(kind)) {
            List<Find.Facet> l = values(k);
            final String now = chosen().get(k);
            if (l.size() < 2 && now == null) continue;
            if (Find.MC.equals(k)) l = Find.versions(l, VERSIONS);
            else if (l.size() > VERSIONS) l = l.subList(0, VERSIONS);
            JLabel head = DockUi.plain(tr("community.filter." + k), 12.5f, true, LookTheme.palette().text2);
            head.setBorder(new EmptyBorder(8, 0, 6, 0));
            head.setAlignmentX(LEFT_ALIGNMENT);
            col.add(head);
            Wrap w = new Wrap(300);
            for (final Find.Facet f : l) {
                final boolean on = f.value.equals(now);
                Chip c = new Chip(text(k, f.value) + "  " + f.count, on, false);
                c.addActionListener(e -> {
                    m.setVisible(false);
                    choose(k, on ? null : f.value);
                });
                w.add(c);
            }
            w.setAlignmentX(LEFT_ALIGNMENT);
            col.add(w);
        }
        if (!chosen().isEmpty()) {
            JButton off = CommunityDock.flat(new JButton(tr("community.filtersClear")));
            off.setAlignmentX(LEFT_ALIGNMENT);
            off.addActionListener(e -> {
                m.setVisible(false);
                chosen.remove(kind);
                sync();
                changed.run();
            });
            col.add(Box.createVerticalStrut(8));
            col.add(off);
        }
        m.add(col);
        DockUi.showInside(m, at, 0, at.getHeight() + 2);
    }

    /** Кнопки рядками заданої ширини. */
    static class Wrap extends JPanel {
        private final int width;

        Wrap(int width) {
            super(null);
            this.width = width;
            setOpaque(false);
        }

        private int run(boolean place) {
            int x = 0, y = 0;
            for (Component c : getComponents()) {
                int w = Math.min(width, ((Chip) c).wide());
                if (x > 0 && x + w > width) {
                    x = 0;
                    y += H + GAP;
                }
                if (place) c.setBounds(x, y, w, H);
                x += w + GAP;
            }
            return y + H;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(width, run(false));
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override
        public void doLayout() {
            run(true);
        }
    }

    private void menu(Chip at, final String key) {
        JPopupMenu m = DockUi.menu();
        String now = chosen().get(key);
        DockUi.item(m, icon(key, "", now == null), tr("community.filter.all"), () -> choose(key, null));
        DockUi.separator(m);
        List<Find.Facet> l = values(key);
        if (Find.MC.equals(key)) l = Find.versions(l, VERSIONS);
        else if (l.size() > VERSIONS) l = l.subList(0, VERSIONS);
        for (final Find.Facet f : l) {
            JMenuItem i = DockUi.item(m, icon(key, f.value, f.value.equals(now)), text(key, f.value) + "  (" + f.count + ")", () -> choose(key, f.value));
            i.putClientProperty("html.disable", Boolean.TRUE); // назву модпака пише гравець
        }
        DockUi.showInside(m, at, 0, at.getHeight() + 2);
    }

    private static Icon icon(String key, String v, boolean on) {
        if (on) return new FunIcon(FunIcon.Kind.CHECK, 18);
        FunIcon.Kind k = Find.TAG.equals(key) ? TAG_ICONS.get(v) : null;
        return k != null ? new FunIcon(k, 18) : new com.formdev.flatlaf.icons.FlatAbstractIcon(18, 18, null) {
            @Override
            protected void paintIcon(Component c, Graphics2D g) {
            }
        };
    }

    /** 21.12.2026: обрати значення ззовні (клік по тегу на сторінці публікації чи скріна); список оновиться. */
    void pick(String key, String v) {
        choose(key, v);
    }

    private void choose(String key, String v) {
        String was = chosen().get(key);
        if (v == null ? was == null : v.equals(was)) return;
        Map<String, String> m = new LinkedHashMap<String, String>(chosen());
        if (v == null) m.remove(key);
        else m.put(key, v);
        chosen.put(kind, m);
        sync();
        changed.run();
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(200, H + 10);
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(0, H + 10);
    }

    @Override
    public void doLayout() {
        // обране, що не влізло, не стискається: його число видно на кнопці «Фільтри», а саме воно в її вікні
        int right = getWidth() - SIDE, x = SIDE;
        for (Chip c : chips) {
            int cw = c.wide();
            boolean fits = x == SIDE || x + cw <= right;
            c.setBounds(x, 0, fits ? cw : 0, fits ? H : 0);
            if (fits) x += cw + GAP;
            else right = 0;
        }
    }

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        if (found.isEmpty()) return;
        Graphics2D g = DockUi.smooth(g0);
        g.setFont(UIManager.getFont("Label.font").deriveFont(12f));
        g.setColor(LookTheme.palette().text3);
        FontMetrics fm = g.getFontMetrics();
        int used = SIDE;
        for (Chip c : chips) if (c.getWidth() > 0) used = c.getX() + c.getWidth() + 10;
        int sw = fm.stringWidth(found), x = chips.isEmpty() ? SIDE + 2 : getWidth() - SIDE - sw;
        if (x >= used || chips.isEmpty()) g.drawString(found, x, (H - fm.getHeight()) / 2 + fm.getAscent());
        g.dispose();
    }

    /** Кругла кнопка: фільтр зі стрілкою (обраний залитий, з хрестиком) або категорія у формі публікації. */
    static final class Chip extends JButton {
        private final String text;
        private final boolean menu;
        private boolean on;
        private Runnable cross;

        Chip(String text, boolean on, boolean menu) {
            this.text = text;
            this.on = on;
            this.menu = menu;
            CommunityDock.flatten(this);
            setBorder(new EmptyBorder(0, 0, 0, 0));
            getAccessibleContext().setAccessibleName(text);
        }

        void on(boolean on) {
            this.on = on;
            repaint();
        }

        private Font face() {
            return Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 12.5f);
        }

        int wide() {
            return DockTabs.wide(getFontMetrics(face()), text) + 28 + (menu ? 14 : 0); // 4 px запасу: за 125% літери трохи ширші
        }

        @Override
        public Dimension getPreferredSize() { // для WrapRow у рядку тегів ({@link #tagRow})
            return new Dimension(wide(), H);
        }

        /** Хрестик обраного фільтра прибирає його, а не відкриває меню. */
        @Override
        protected void processMouseEvent(MouseEvent e) {
            if (on && menu && cross != null && e.getX() > getWidth() - 26 && SwingUtilities.isLeftMouseButton(e)) {
                if (e.getID() == MouseEvent.MOUSE_RELEASED && contains(e.getPoint())) cross.run();
                return;
            }
            super.processMouseEvent(e);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight(), tail = menu ? 14 : 0;
            boolean over = getModel().isRollover() || isFocusOwner();
            g.setColor(on ? p.text : DockUi.alpha(Color.WHITE, over ? 34 : 18));
            g.fillRoundRect(0, 0, w, h, h, h);
            Color fg = on ? p.bg : over ? p.text : p.text2;
            g.setColor(fg);
            g.setFont(face());
            FontMetrics fm = g.getFontMetrics();
            String s = HubView.cut(text, fm, w - 24 - tail);
            g.drawString(s, menu ? 12 : (w - fm.stringWidth(s)) / 2, (h - fm.getHeight()) / 2 + fm.getAscent());
            if (menu) {
                g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int x = w - 18, y = h / 2;
                if (on) {
                    g.drawLine(x, y - 3, x + 6, y + 3);
                    g.drawLine(x, y + 3, x + 6, y - 3);
                } else {
                    g.drawLine(x - 1, y - 2, x + 3, y + 2);
                    g.drawLine(x + 3, y + 2, x + 7, y - 2);
                }
            }
            g.dispose();
        }
    }

    /**
     * 21.12.2026 (гаммер: «додай для "спільноти" теги від самих гравців»): теги публікації чи скріна кнопками «#тег», рядки
     * переносяться. {@code pick}: клік показує все з цим тегом (null: кнопки лише для читання).
     */
    static JComponent tagRow(java.util.List<String> tags, final java.util.function.Consumer<String> pick) {
        JPanel row = com.gummer.launcher.look.WrapRow.panel();
        for (final String t : tags) {
            Chip c = new Chip("#" + com.gummer.launcher.look.Say.tag(t), false, false);
            if (pick != null) {
                c.setToolTipText(tr("community.utag.showTip", com.gummer.launcher.look.Say.tag(t)));
                c.addActionListener(e -> pick.accept(t));
            } else {
                c.setFocusable(false);
                c.setRolloverEnabled(false);
            }
            row.add(c);
        }
        return row;
    }

    /** Поле тегів у формі: через кому, підказка з прикладом. */
    static JTextField tagField(java.util.List<String> was, boolean schem) {
        return tagField(was, schem ? "community.schem.utagHint" : "community.utag.hint");
    }

    static JTextField tagField(java.util.List<String> was, String hint) {
        JTextField f = AccountUi.field(new JTextField(), tr(hint));
        ((javax.swing.text.AbstractDocument) f.getDocument()).setDocumentFilter(new CommunityDock.Limit(Find.UTAGS_MAX * (Find.UTAG_LEN + 2)));
        f.setText(String.join(", ", was));
        f.setToolTipText(tr("community.utag.tip", Find.UTAGS_MAX));
        return f;
    }

    /** Теги з поля так, як їх прийме сервер, через кому. */
    static String tagValue(JTextField f) {
        return String.join(",", Find.utags(f.getText()));
    }

    /** Категорії у формі публікації: до {@link Find#TAGS_MAX}, рядки переносяться. */
    static final class TagPick extends JPanel {
        private final int width;
        private final java.util.List<String> all;
        private final Set<String> on = new LinkedHashSet<String>();

        TagPick(int width, String kind, Collection<String> was) {
            super(null);
            this.width = width;
            this.all = Find.tagsOf(kind);
            setOpaque(false);
            for (String t : was) if (all.contains(t)) on.add(t);
            for (final String t : all) {
                final Chip c = new Chip(tag(t), on.contains(t), false);
                c.addActionListener(e -> {
                    if (!on.remove(t)) {
                        if (on.size() >= Find.TAGS_MAX) return;
                        on.add(t);
                    }
                    c.on = on.contains(t);
                    c.repaint();
                });
                add(c);
            }
        }

        void set(Collection<String> want) {
            on.clear();
            for (String t : want) if (all.contains(t)) on.add(t);
            for (int i = 0; i < getComponentCount(); i++) ((Chip) getComponent(i)).on = on.contains(all.get(i));
            repaint();
        }

        String value() {
            StringBuilder b = new StringBuilder();
            for (String t : on) b.append(b.length() > 0 ? "," : "").append(t);
            return b.toString();
        }

        private int run(boolean place) {
            int x = 0, y = 0;
            for (Component c : getComponents()) {
                int w = ((Chip) c).wide();
                if (x > 0 && x + w > width) {
                    x = 0;
                    y += H + GAP;
                }
                if (place) c.setBounds(x, y, w, H);
                x += w + GAP;
            }
            return y + H;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(width, run(false));
        }

        @Override
        public void doLayout() {
            run(true);
        }
    }
}
