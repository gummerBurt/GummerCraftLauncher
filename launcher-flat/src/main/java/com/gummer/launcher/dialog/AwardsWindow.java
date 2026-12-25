/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Awards;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import net.miginfocom.swing.MigLayout;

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
    /** Обрані значки за порядком натискання. */
    private final List<String> picked = new ArrayList<String>();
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
        JPanel root = new JPanel(new MigLayout("insets 18 20 16 20, wrap 1, gap 0 12", "[" + W + "!,fill]", "[][grow,fill]"));
        root.add(DockUi.head(FunIcon.Kind.TROPHY, tr("community.awards.title"), tr("community.awards.note"), W));
        body.setLayout(new MigLayout("insets 0 0 4 0, wrap 2, gap 8 8, fillx", "[0:0:,grow,fill,sg a][0:0:,grow,fill,sg a]", ""));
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
        picked.clear();
        picked.addAll(ProfileBadges.picked(badges));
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

    private void toggle(String id) {
        if (busy) return;
        final List<String> was = new ArrayList<String>(picked);
        if (!picked.remove(id)) {
            while (picked.size() >= ProfileBadges.PICKS) picked.remove(0);
            picked.add(id);
        }
        busy = true;
        body.repaint();
        final List<String> now = new ArrayList<String>(picked);
        CommunityDock.background(() -> {
            Community.pickBadges(now);
            return Community.card(nick);
        }, c -> {
            busy = false;
            picked.clear();
            picked.addAll(ProfileBadges.picked(c.player.badges));
            body.repaint();
            if (changed != null) changed.run();
        }, ex -> {
            busy = false;
            picked.clear();
            picked.addAll(was);
            body.repaint();
            CommunityDock.toastError(ex);
        });
    }

    /** Картка значка: здобутий яскравий і вмикається натисканням, решта бліді зі смужкою поступу. */
    private final class Row extends JPanel {
        private final String id;
        private final boolean own;
        private boolean hover;

        Row(final String id, Awards.Award a) {
            super(new MigLayout("insets 11 12 11 12, gap 12 2, fillx, hidemode 3", "[40!][0:0:,grow,fill]", "[]0[]4[]"));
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
            boolean on = own && picked.contains(id);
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
            if (own && picked.contains(id)) com.gummer.launcher.look.Edge.pill((Graphics2D) g0, 0, 0, getWidth(), getHeight(), 16, null, LookTheme.palette().accentText);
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
