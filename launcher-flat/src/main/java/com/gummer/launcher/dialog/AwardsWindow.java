/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Awards;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.ServerAccount;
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
 * 23.12.2026 (гаммер: «досягнення це значки профіля», «гравець зможе обрати 2 для показу»): «Значки»: усі, які можна
 * здобути, скільки до кожного залишилось, і вибір двох для сторінки натисканням по здобутих.
 */
final class AwardsWindow {

    private static final int W = 640;

    private final JDialog d;
    private final String nick;
    private final Runnable changed;
    private final JPanel body = new ProfileWindow.Body();
    /** 29.12.2026: слоти 1 і 2, null: порожній. {@code active}: куди стане наступний значок. */
    private String[] slots = new String[ProfileBadges.PICKS];
    private int active;
    private final JPanel top = new JPanel(Mig.of("insets 0, gap 8 0, fillx", "[0:0:,grow,fill,sg s][0:0:,grow,fill,sg s]", "[56!]"));
    private List<String> mine = new ArrayList<String>();
    private boolean busy;

    /** {@code changed}: вибір змінився, оновити свою сторінку. */
    static void open(Window owner, Runnable changed) {
        ServerAccount.Login me = ServerAccount.saved();
        if (me == null) return;
        Toasts.visited("awards");
        if (DockUi.raise(tr("community.awards.title"))) return;
        new AwardsWindow(owner, me.nick, changed);
    }

    private AwardsWindow(Window owner, String nick, Runnable changed) {
        this.nick = nick;
        this.changed = changed;
        d = DockUi.dialog(owner, tr("community.awards.title"), false);
        JPanel root = new JPanel(Mig.of("insets 18 20 16 20, wrap 1, gap 0 12", "[" + W + "!,fill]", "[][][grow,fill]"));
        root.add(DockUi.head(FunIcon.Kind.TROPHY, tr("community.awards.title"), tr("community.awards.note"), W));
        top.setOpaque(false);
        for (int i = 0; i < slots.length; i++) top.add(new Slot(i), "h 56!");
        root.add(top);
        body.setLayout(Mig.of("insets 0 0 4 0, wrap 2, gap 8 8, fillx", "[0:0:,grow,fill,sg a][0:0:,grow,fill,sg a]", ""));
        body.add(new DockUi.Dots(tr("community.loading")), "span 2, h 96!");
        JScrollPane sp = new JScrollPane(body, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(24);
        SmoothWheel.attach(sp);
        root.add(sp, "h 200:520:");
        load();
        DockUi.show(d, root, owner);
    }

    private void load() {
        CommunityDock.background(() -> {
            List<Awards.Award> all = Awards.list();
            return new Object[]{all, Community.card(nick)};
        }, r -> {
            @SuppressWarnings("unchecked") List<Awards.Award> all = (List<Awards.Award>) r[0];
            fill(all, ((Community.Card) r[1]).player.badges);
        }, ex -> {
            body.removeAll();
            JTextArea t = DockUi.fixed(KidUi.text(CommunityDock.errorText(ex), 13f, false), W - 20);
            t.setForeground(LookTheme.palette().text3);
            body.add(t, "span 2");
            body.revalidate();
            body.repaint();
        });
    }

    private void fill(List<Awards.Award> all, List<String> badges) {
        mine = ProfileBadges.known(badges);
        take(badges);
        body.removeAll();
        List<Awards.Award> not = new ArrayList<Awards.Award>();
        List<String> known = new ArrayList<String>();
        for (Awards.Award a : all) known.add(a.id);
        for (String b : mine) if (!known.contains(b)) body.add(new Row(b, null), "growy"); // модератор, тестер, донатер, меценат
        for (Awards.Award a : all) {
            if (ProfileBadges.icon(a.id) == null) continue; // новіший сервер
            if (a.at > 0) body.add(new Row(a.id, a), "growy");
            else not.add(a);
        }
        // ближчі до мети вище
        not.sort((x, y) -> Double.compare((double) y.n / y.of, (double) x.n / x.of));
        for (Awards.Award a : not) body.add(new Row(a.id, a), "growy");
        body.revalidate();
        body.repaint();
    }

    private int slotOf(String id) {
        return java.util.Arrays.asList(slots).indexOf(id);
    }

    private void take(List<String> badges) {
        slots = ProfileBadges.slots(badges);
        int free = slotOf(null);
        if (free >= 0 && slots[active] != null) active = free;
        top.repaint();
    }

    /** Натиснули значок: зі слота він знімається, інший стає в порожній слот, а коли обидва зайняті, на місце обраного. */
    private void toggle(String id) {
        if (busy) return;
        int at = slotOf(id);
        String[] now = slots.clone();
        if (at >= 0) {
            now[at] = null;
            active = at;
        } else {
            int free = slots[active] == null ? active : slotOf(null);
            if (free >= 0) active = free;
            now[active] = id;
        }
        save(now);
    }

    private void save(String[] now) {
        if (busy) return;
        final String[] was = slots;
        slots = now;
        busy = true;
        body.repaint();
        top.repaint();
        final List<String> send = new ArrayList<String>();
        for (String s : now) send.add(s == null ? ProfileBadges.EMPTY : s);
        CommunityDock.background(() -> {
            Community.pickBadges(send);
            return Community.card(nick);
        }, c -> {
            busy = false;
            take(c.player.badges);
            body.repaint();
            if (changed != null) changed.run();
        }, ex -> {
            busy = false;
            slots = was;
            body.repaint();
            top.repaint();
            CommunityDock.toastError(ex);
        });
    }

    /** Слот угорі: номер, значок і хрестик, щоб його зняти. Натиснутий слот отримає наступний значок. */
    private final class Slot extends JComponent {
        private static final int CROSS = 38;
        private final int n;
        private boolean hover, cross;

        Slot(int n) {
            this.n = n;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    hover = true;
                    cross = slots[Slot.this.n] != null && e.getX() >= getWidth() - CROSS;
                    setToolTipText(cross ? tr("community.awards.take") : null);
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = cross = false;
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e) || !contains(e.getPoint())) return;
                    active = Slot.this.n;
                    if (cross && slots[active] != null) {
                        String[] now = slots.clone();
                        now[active] = null;
                        save(now);
                    }
                    top.repaint();
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int h = getHeight(), w = getWidth();
            String id = slots[n];
            g.setColor(hover ? p.surface2 : p.surface);
            g.fillRoundRect(0, 0, w, h, 16, 16);
            if (id != null && ProfileBadges.icon(id) != null) {
                new FunIcon(ProfileBadges.icon(id), 32).paintIcon(this, g, 12, (h - 32) / 2);
            } else {
                g.setColor(p.line);
                g.fillRoundRect(12, (h - 32) / 2, 32, 32, 12, 12);
                g.setColor(p.text3);
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(22, h / 2, 34, h / 2);
                g.drawLine(28, h / 2 - 6, 28, h / 2 + 6);
            }
            Font f = UIManager.getFont("Label.font");
            g.setFont(f.deriveFont(11.5f));
            g.setColor(p.text3);
            g.drawString(tr("community.awards.slot", n + 1), 56, h / 2 - 5);
            g.setFont(com.gummer.launcher.util.Fonts.derive(f, Font.BOLD, 14f));
            g.setColor(id == null ? p.text2 : p.text);
            g.drawString(id == null ? tr("community.awards.empty") : tr("community.badge." + id), 56, h / 2 + 13);
            if (id != null) {
                int cx = w - CROSS / 2 - 2, cy = h / 2;
                g.setColor(cross ? p.text : p.text3);
                g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(cx - 5, cy - 5, cx + 5, cy + 5);
                g.drawLine(cx - 5, cy + 5, cx + 5, cy - 5);
            }
            g.dispose();
        }

        @Override
        protected void paintBorder(Graphics g0) {
            if (n == active) com.gummer.launcher.look.Edge.pill((Graphics2D) g0, 0, 0, getWidth(), getHeight(), 16, null, LookTheme.palette().accentText);
        }
    }

    /** Картка значка: здобутий яскравий і вмикається натисканням, решта бліді зі смужкою поступу. */
    private final class Row extends JPanel {
        private final String id;
        private final boolean own;
        private boolean hover;

        Row(final String id, Awards.Award a) {
            super(Mig.of("insets 11 12 11 12, gap 12 2, fillx, hidemode 3", "[40!][0:0:,grow,fill]", "[]0[]4[]"));
            this.id = id;
            own = a == null || a.at > 0;
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            JComponent pic = new JComponent() {
                @Override
                protected void paintComponent(Graphics g0) {
                    Graphics2D g = (Graphics2D) g0.create();
                    if (!own) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, .38f));
                    new FunIcon(ProfileBadges.icon(id), 40).paintIcon(this, g, 0, (getHeight() - 40) / 2);
                    g.dispose();
                }
            };
            add(pic, "spany 3, w 40!, h 44!, aligny center");
            add(DockUi.plain(tr("community.badge." + id), 14f, true, own ? p.text : p.text2), "wrap, wmin 0");
            JTextArea how = DockUi.fixed(KidUi.text(tr("community.badge." + id + "Tip"), 12f, true), W / 2 - 82);
            add(how, "wrap, wmin 0");
            String state;
            if (a == null) state = "";
            else if (own) state = tr("community.awards.got", new SimpleDateFormat("dd.MM.yyyy").format(new Date(a.at * 1000)));
            else state = a.of > 1 ? tr("community.awards.of", a.n, a.of) : "";
            if (!own && a.of > 1) add(new Bar((double) a.n / a.of, state), "h 16!");
            else if (!state.isEmpty()) add(DockUi.plain(state, 11.5f, false, p.text3), "wmin 0");
            if (!own) return;
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter m = new MouseAdapter() {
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
                    if (SwingUtilities.isLeftMouseButton(e)) toggle(id);
                }
            };
            addMouseListener(m);
            how.addMouseListener(m); // текст перехоплює мишу
            how.setCursor(getCursor());
            how.setFocusable(false);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            boolean on = own && slotOf(id) >= 0;
            g.setColor(hover ? p.surface2 : p.surface);
            g.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
            if (on) {
                new FunIcon(FunIcon.Kind.CHECK, 18).paintIcon(this, g, getWidth() - 27, 9);
            }
            g.dispose();
            super.paintComponent(g0);
        }

        @Override
        protected void paintBorder(Graphics g0) {
            if (own && slotOf(id) >= 0) com.gummer.launcher.look.Edge.pill((Graphics2D) g0, 0, 0, getWidth(), getHeight(), 16, null, LookTheme.palette().accentText);
        }
    }

    /** Поступ: тонка смужка і «3 з 10» праворуч. */
    private static final class Bar extends JComponent {
        private final double part;
        private final String text;

        Bar(double part, String text) {
            this.part = Math.max(0, Math.min(1, part));
            this.text = text;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            g.setFont(UIManager.getFont("Label.font").deriveFont(11.5f));
            FontMetrics fm = g.getFontMetrics();
            int tw = fm.stringWidth(text), w = getWidth() - tw - 10, y = getHeight() / 2 - 3;
            g.setColor(p.line);
            g.fillRoundRect(0, y, w, 6, 6, 6);
            if (part > 0) {
                g.setColor(p.accent);
                g.fillRoundRect(0, y, Math.max(6, (int) Math.round(w * part)), 6, 6, 6);
            }
            g.setColor(p.text3);
            g.drawString(text, getWidth() - tw, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
            g.dispose();
        }
    }
}
