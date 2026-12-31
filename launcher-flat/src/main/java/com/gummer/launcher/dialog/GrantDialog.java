/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Cosmetics;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.Mig;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер: «Дай можливість наразі видавати "донат" гравцям вручну вже ... В сторінці модератора - гравець -
 * видати донат, а гравець вже сам в меню "прикраси" зможе собі це налаштувати»): що видано гравцю і на який строк. Лише
 * творець (сервер інших не пускає). Клік по плитці: видати, у виданої: забрати, ще раз: видати на вибраний строк наново.
 * Нічого не надсилається, доки не натиснуто «Зберегти».
 */
final class GrantDialog {

    private static final int W = 660, TILE_W = 86, TILE_H = 104;
    /**
     * Дні; 0: назавжди. 23.12.2026 (гаммер: «Чому 30 днів?»): стояло 30 на все, а «Крамничка» обіцяє прикраси назавжди.
     * Тепер прикраси типово назавжди, а «Меценат» має свій строк, типово місяць.
     */
    private static final int[] DAYS = {0, 30, 90, 365}, PATRON_DAYS = {30, 90, 365, 0};
    private static final int KEEP = 0, GIVE = 1, TAKE = 2;

    private final JDialog d;
    private final String nick;
    private final Runnable after;
    private final List<Tile> tiles = new ArrayList<Tile>();
    private final JToggleButton[] term = new JToggleButton[DAYS.length], patronTerm = new JToggleButton[PATRON_DAYS.length];
    private final JButton save = LookUi.primary(new JButton(tr("cos.grant.save")));

    static void open(final Component parent, final String nick, final Runnable after) {
        final Window owner = parent instanceof Window ? (Window) parent : SwingUtilities.getWindowAncestor(parent);
        CommunityDock.background(() -> Cosmetics.given(nick), g -> new GrantDialog(owner, nick, g, after), CommunityDock::toastError);
    }

    private GrantDialog(Window owner, final String nick, Cosmetics.Given g, Runnable after) {
        this.nick = nick;
        this.after = after;
        d = DockUi.dialog(owner, tr("cos.grant.title", nick), true);
        LookTheme.Palette p = LookTheme.palette();
        JPanel root = new JPanel(Mig.of("insets 18 20 16 20, wrap 1, gap 0 12", "[" + W + "!,fill]", "[][][][][][grow,fill][]"));
        root.add(DockUi.head(FunIcon.Kind.STAR, tr("cos.grant.title", nick), tr("cos.grant.sub"), W));
        // 25.12.2026 (гаммер: «А чому двічі можна обрати строк? Трішки плутанина»): строк прикрас стояв над «Меценатом» без
        // підпису. Тепер у кожного свій заголовок, і обидва строки видно завжди, а гортаються лише прикраси
        // 25.12.2026 (гаммер: «варто показувати те що в гравця вже є»): строк чинного «Мецената» у заголовку, а видані
        // прикраси першою групою списку, а не лише рамкою на плитках по всіх розділах
        Long patron = g.until.get("patron");
        root.add(DockUi.plain(patron == null ? tr("cos.grant.patronNone") : patron == 0 ? tr("cos.grant.patronForever")
                : tr("cos.grant.patronTill", day(patron)), 14.5f, true, patron == null ? p.text : p.accentText));
        JPanel pr = new JPanel(Mig.of("insets 0, gap 12 8, wrap 2", "[][0:0:,grow,fill]", "[grow][]"));
        pr.setOpaque(false);
        pr.add(tile(g, "", "patron"), "spany 2");
        pr.add(KidUi.text(tr("cos.grant.patronText"), 13f, true), "wmin 0");
        pr.add(terms(p, patronTerm, PATRON_DAYS), "wmin 0");
        root.add(pr, "gaptop -6");
        root.add(DockUi.plain(tr("cos.title"), 14.5f, true, p.text));
        root.add(terms(p, term, DAYS), "gaptop -6");

        JPanel all = new ProfileWindow.Body();
        all.setLayout(Mig.of("insets 0 0 4 0, wrap 1, gap 0 6, fillx", "[0:0:,grow,fill]", ""));
        JPanel has = tiles();
        for (Cosmetics.Item i : g.items) if (g.until.containsKey(i.id)) has.add(tile(g, i.slot, i.id));
        int n = has.getComponentCount();
        all.add(DockUi.plain(n == 0 ? tr("cos.grant.hasNone") : tr("cos.grant.has", n), 13f, true, n == 0 ? p.text3 : p.accentText));
        if (n > 0) all.add(has);
        for (String slot : Wardrobe.GROUPS) {
            JPanel r = tiles();
            for (Cosmetics.Item i : g.items) {
                if (Wardrobe.in(slot, i) && i.fits(nick) && !g.until.containsKey(i.id)) r.add(tile(g, i.slot, i.id));
            }
            if (r.getComponentCount() == 0) continue;
            all.add(DockUi.plain(tr("cos.slot." + slot), 13f, true, p.text2), "gaptop 6");
            all.add(r);
        }
        JScrollPane sp = new JScrollPane(all, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        SmoothWheel.attach(sp);
        root.add(sp, "h 160:330:");
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> d.dispose());
        save.addActionListener(e -> save());
        save.setEnabled(false);
        root.add(DockUi.buttons(cancel, save));
        DockUi.show(d, root, owner);
    }

    private static JPanel tiles() {
        JPanel r = new JPanel(Mig.of("insets 0, gap 7 8, wrap 7", "", ""));
        r.setOpaque(false);
        return r;
    }

    private static String day(long at) {
        return new SimpleDateFormat("dd.MM.yy").format(new Date(at * 1000));
    }

    private Tile tile(Cosmetics.Given g, String slot, String id) {
        Tile t = new Tile(slot, id, g.until.get(id));
        tiles.add(t);
        return t;
    }

    private JPanel terms(LookTheme.Palette p, JToggleButton[] to, int[] days) {
        JPanel row = new JPanel(Mig.of("insets 0, gap 6 0, fillx", "[grow,fill][grow,fill][grow,fill][grow,fill]", ""));
        row.setOpaque(false);
        ButtonGroup g = new ButtonGroup();
        for (int i = 0; i < days.length; i++) {
            to[i] = ModTools.pill(p, days[i] == 0 ? tr("community.mod.term.forever") : tr("community.modpage.nDays", days[i]), null);
            to[i].addActionListener(e -> d.repaint());
            g.add(to[i]);
            row.add(to[i], "h 34!");
        }
        to[0].setSelected(true);
        return row;
    }

    private int days(boolean patron) {
        JToggleButton[] at = patron ? patronTerm : term;
        int[] days = patron ? PATRON_DAYS : DAYS;
        for (int i = 0; i < at.length; i++) if (at[i].isSelected()) return days[i];
        return days[0];
    }

    private String ids(int what) {
        String a = ids(what, false), b = ids(what, true);
        return a + (a.isEmpty() || b.isEmpty() ? "" : ",") + b;
    }

    private String ids(int what, boolean patron) {
        StringBuilder b = new StringBuilder();
        for (Tile t : tiles) if (t.act == what && patron == "patron".equals(t.id)) b.append(b.length() == 0 ? "" : ",").append(t.id);
        return b.toString();
    }

    private void save() {
        final String give = ids(GIVE), take = ids(TAKE), items = ids(GIVE, false), patron = ids(GIVE, true);
        final int days = days(false), patronDays = days(true);
        save.setEnabled(false);
        CommunityDock.background(() -> {
            if (!take.isEmpty()) Cosmetics.grant(nick, take, -1);
            if (!items.isEmpty()) Cosmetics.grant(nick, items, days);
            if (!patron.isEmpty()) Cosmetics.grant(nick, patron, patronDays);
            return null;
        }, r -> {
            d.dispose();
            Toasts.done(FunIcon.Kind.STAR, tr("cos.grant.doneTitle"), tr(give.isEmpty() ? "cos.grant.taken" : "cos.grant.done", nick));
            if (after != null) after.run();
        }, ex -> {
            save.setEnabled(true);
            CommunityDock.toastError(ex);
        });
    }

    /** «gold,crown 30» з журналу дій словами. */
    static String names(String text) {
        int sp = text.indexOf(' ');
        StringBuilder b = new StringBuilder();
        for (String id : (sp < 0 ? text : text.substring(0, sp)).split(",")) {
            b.append(b.length() == 0 ? "" : ", ").append("patron".equals(id) ? tr("cos.grant.patron") : Trinkets.known(id) ? tr("cos.item." + id) : id);
        }
        return sp < 0 ? b.toString() : b.append(" (").append(tr("community.modpage.nDays", text.substring(sp + 1))).append(')').toString();
    }

    private final class Tile extends JComponent {
        private final String slot, id;
        /** До коли видано (с), 0: назавжди, null: не видано. */
        private final Long until;
        private int act = KEEP;
        private boolean hover;

        Tile(String slot, String id, Long until) {
            this.slot = slot;
            this.id = id;
            this.until = until;
            setPreferredSize(new Dimension(TILE_W, TILE_H));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(name());
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e) || !contains(e.getPoint())) return;
                    act = Tile.this.until == null ? act == KEEP ? GIVE : KEEP : act == KEEP ? TAKE : act == TAKE ? GIVE : KEEP;
                    repaint();
                    save.setEnabled(!ids(GIVE).isEmpty() || !ids(TAKE).isEmpty());
                }
            });
        }

        private String name() {
            return "patron".equals(id) ? tr("cos.grant.patron") : tr("cos.item." + id);
        }

        private String state() {
            if (act == TAKE) return tr("cos.grant.take");
            // 23.12.2026: чинний «Меценат» продовжується від свого кінця, а не від сьогодні
            int days = days(slot.isEmpty());
            if (act == GIVE && days > 0 && slot.isEmpty() && until != null && until > 0) {
                return tr("cos.grant.till", day(until + days * 86400L));
            }
            if (act == GIVE) return days == 0 ? tr("community.mod.term.forever") : tr("community.modpage.nDays", days);
            return until == null ? "" : until == 0 ? tr("community.mod.term.forever") : tr("cos.grant.till", day(until));
        }

        /** Бліда картинка з минулого малювання: під час прокрутки вона та сама. */
        private java.awt.image.BufferedImage pale;

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight(), cx = w / 2;
            boolean on = act == GIVE || until != null && act == KEEP;
            Color line = act == TAKE ? p.danger : on ? p.accentText : p.line;
            com.gummer.launcher.look.Edge.pill(g, 1, 1, w - 2, h - 2, 16, hover ? p.surface3 : p.surface2, line, on || act == TAKE ? 2 : 1);
            pale = Wardrobe.faded(g, act == TAKE ? .45f : 1f, w, h, Glide.paints(this) ? pale : null, b -> {
                if (slot.isEmpty()) new FunIcon(FunIcon.Kind.HEART, 44).paintIcon(this, b, cx - 22, 12);
                else Wardrobe.picture(b, slot, id, nick, cx, 10, w, hover || act == GIVE ? this : null);
            });
            text(g, name(), 11.5f, p.text, cx, h - 24);
            text(g, state(), 10.5f, act == TAKE ? p.danger : act == GIVE ? p.accentText : p.text3, cx, h - 9);
            g.dispose();
        }

        private void text(Graphics2D g, String s, float size, Color c, int cx, int y) {
            g.setFont(UIManager.getFont("Label.font").deriveFont(size));
            g.setColor(c);
            s = HubView.cut(s, g.getFontMetrics(), getWidth() - 8);
            g.drawString(s, cx - g.getFontMetrics().stringWidth(s) / 2, y);
        }
    }
}
