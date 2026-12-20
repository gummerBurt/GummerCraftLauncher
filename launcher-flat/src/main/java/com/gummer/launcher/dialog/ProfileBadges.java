/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 18.12.2026 (гаммер вибрав з ідей «профіль зі значками»): значки «модератор», «тестер», «донатер» біля ніку, колір
 * ніку донатерам і вікно «Мій профіль» (статус, улюблена збірка, чи показувати години). Значки дає лише сервер
 * ({@code ls_badges}), лаунчер їх малює.
 */
final class ProfileBadges {

    static final int ABOUT_MAX = 80, FAV_MAX = 48;

    private ProfileBadges() {
    }

    private static FunIcon.Kind icon(String badge) {
        if ("creator".equals(badge)) return FunIcon.Kind.PICKAXE; // 19.12.2026: «Творець ГаммерКрафту» (gummer)
        if ("mod".equals(badge)) return FunIcon.Kind.SHIELD;
        if ("tester".equals(badge)) return FunIcon.Kind.WRENCH;
        if ("donor".equals(badge)) return FunIcon.Kind.STAR;
        return null; // новіший сервер може прислати значок, якого ця версія не знає
    }

    /** Колір ніку: донатеру золотий (на світлій темі темніший, щоб читався), решті {@code usual}. */
    static Color nickColor(List<String> badges, Color usual) {
        if (!badges.contains("donor")) return usual;
        Color bg = LookTheme.palette().bg;
        return bg.getRed() + bg.getGreen() + bg.getBlue() < 384 ? new Color(0xF2C14E) : new Color(0x9A6400);
    }

    /** Значки без підписів (біля ніку в чаті і в списку онлайн), назва в підказці. */
    static void addIcons(JComponent row, List<String> badges, int size) {
        for (String b : badges) {
            FunIcon.Kind k = icon(b);
            if (k == null) continue;
            JLabel l = new JLabel(new FunIcon(k, size));
            l.setToolTipText(tr("community.badge." + b));
            row.add(Box.createHorizontalStrut(4));
            row.add(l);
        }
    }

    /** Значки з підписами для картки гравця або null, якщо їх немає. */
    static JComponent chips(List<String> badges) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        p.setOpaque(false);
        for (String b : badges) {
            FunIcon.Kind k = icon(b);
            if (k == null) continue;
            JLabel l = new JLabel(tr("community.badge." + b), new FunIcon(k, 16), SwingConstants.LEFT);
            l.setIconTextGap(4);
            l.setFont(l.getFont().deriveFont(Font.BOLD, 12f));
            l.setForeground("donor".equals(b) ? nickColor(badges, LookTheme.palette().text2) : LookTheme.palette().text2);
            l.setToolTipText(tr("community.badge." + b + "Tip"));
            if (p.getComponentCount() > 0) p.add(Box.createHorizontalStrut(12));
            p.add(l);
        }
        return p.getComponentCount() == 0 ? null : p;
    }

    /**
     * 18.12.2026 (гаммер: «кнопочка "змінити профіль" має бути десь там», у «Мій акаунт»): картка «Мій профіль» зверху
     * кабінету. Місце під статус і збірку є одразу, відповідь сервера лише міняє написи.
     */
    static final class Mine extends JPanel {
        private final String nick;
        private final JTextArea about = KidUi.text(" ", 13.5f, false);
        private final JLabel fav = DockUi.plain(" ", 12.5f, false, LookTheme.palette().text3);
        private final JPanel chips = new JPanel(new BorderLayout());
        private final JButton edit = LookUi.secondary(KidUi.iconButton(new JButton(tr("community.profile.edit")), FunIcon.Kind.PENCIL));
        private Community.Card card;

        Mine(String nick) {
            super(new BorderLayout());
            this.nick = nick;
            setOpaque(false);
            JPanel c = LookUi.card("insets 12 14 12 14, wrap 1, gap 0 4, fillx", "[0:0:,grow,fill]", "[30!][36!][]");
            JPanel top = new JPanel(new BorderLayout(14, 0));
            top.setOpaque(false);
            JLabel title = LookUi.title(tr("community.profile.title"), 14.5f);
            title.setIcon(new FunIcon(FunIcon.Kind.STAR, 26));
            title.setIconTextGap(10);
            top.add(title, BorderLayout.WEST);
            chips.setOpaque(false);
            top.add(chips, BorderLayout.CENTER);
            top.add(edit, BorderLayout.EAST);
            c.add(top, "wmin 0");
            c.add(about, "wmin 0, h 36!");
            c.add(fav, "wmin 0");
            add(c);
            edit.setEnabled(false);
            edit.addActionListener(e -> {
                if (card != null) edit(SwingUtilities.getWindowAncestor(this), card, this::load);
            });
            Community.Card was = Community.cardNow(nick);
            if (was != null) fill(was);
            else text(tr("community.loading"), true);
        }

        void load() {
            CommunityDock.background(() -> Community.card(nick), this::fill, ex -> {
                if (card == null) text(CommunityDock.errorText(ex), true);
            });
        }

        private void text(String s, boolean dim) {
            about.setText(s);
            about.setForeground(dim ? LookTheme.palette().text3 : LookTheme.palette().text);
        }

        void fill(Community.Card c) {
            card = c;
            edit.setEnabled(true);
            text(c.about.isEmpty() ? tr("community.profile.empty") : c.about, c.about.isEmpty());
            fav.setText(c.fav.isEmpty() ? " " : tr("community.card.fav", c.fav));
            fav.setToolTipText(c.fav.isEmpty() ? null : CommunityDock.esc(c.fav));
            chips.removeAll();
            JComponent b = chips(c.player.badges);
            if (b != null) {
                JPanel mid = new JPanel(new GridBagLayout());
                mid.setOpaque(false);
                GridBagConstraints g = new GridBagConstraints();
                g.weightx = 1;
                g.anchor = GridBagConstraints.WEST;
                mid.add(b, g);
                chips.add(mid);
            }
            revalidate();
            repaint();
        }
    }

    /** «Мій профіль»: після збереження {@code saved} (у потоці вікна). */
    static void edit(final Window owner, final Community.Card c, final Runnable saved) {
        final int w = 380;
        final JDialog d = DockUi.dialog(owner, tr("community.profile.title"), true);
        JPanel root = DockUi.column(w);
        root.add(DockUi.head(FunIcon.Kind.PENCIL, tr("community.profile.title"), tr("community.profile.note"), w));

        JPanel box = LookUi.card("insets 12 14 14 14, wrap 1, fillx, gap 0 5", "[0:0:,grow,fill]", "");
        box.add(AccountUi.label(tr("community.profile.about")));
        final JTextField about = AccountUi.field(new JTextField(c.about), tr("community.profile.aboutHint"));
        ((AbstractDocument) about.getDocument()).setDocumentFilter(new CommunityDock.Limit(ABOUT_MAX));
        about.setCaretPosition(0);
        box.add(about, "h 38!, wmin 0");

        box.add(AccountUi.label(tr("community.profile.fav")), "gaptop 8");
        final JComboBox<String> fav = new JComboBox<String>();
        fav.addItem(tr("community.profile.favNone"));
        Launcher l = BuildShare.launcher;
        if (l != null) {
            for (int i = 0; i < l.getInstances().size(); i++) {
                Instance in = l.getInstances().get(i);
                String t = cut(in.getTitle());
                if (in.isInstalled() && !t.isEmpty() && ((DefaultComboBoxModel<String>) fav.getModel()).getIndexOf(t) < 0) fav.addItem(t);
            }
        }
        if (!c.fav.isEmpty()) {
            // збірку могли видалити чи перейменувати: вибір залишається, поки гравець його не змінить
            if (((DefaultComboBoxModel<String>) fav.getModel()).getIndexOf(c.fav) < 0) fav.addItem(c.fav);
            fav.setSelectedItem(c.fav);
        }
        fav.setMaximumRowCount(12);
        box.add(fav, "h 38!, wmin 0");

        final JCheckBox hours = new JCheckBox(tr("community.profile.hours"), c.showHours);
        hours.setOpaque(false);
        hours.setIconTextGap(10);
        box.add(hours, "wmin 0, gaptop 8");
        root.add(box);
        final JTextArea error = KidUi.text(" ", 12.5f, false);
        error.setForeground(LookTheme.palette().danger);
        root.add(error, "hidemode 3, wmin 0");
        error.setVisible(false);

        final JButton save = LookUi.primary(new JButton(tr("community.profile.save")));
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> d.dispose());
        save.addActionListener(e -> {
            save.setEnabled(false);
            final String a = about.getText().trim();
            final String f = fav.getSelectedIndex() <= 0 ? "" : String.valueOf(fav.getSelectedItem());
            final boolean h = hours.isSelected();
            CommunityDock.background(() -> {
                Community.setProfile(a, f, h);
                return null;
            }, r -> {
                d.dispose();
                saved.run();
            }, ex -> {
                save.setEnabled(true);
                error.setText(CommunityDock.errorText(ex));
                DockUi.fixed(error, w);
                error.setVisible(true);
                d.pack();
            });
        });
        root.add(DockUi.buttons(cancel, save));
        d.getRootPane().setDefaultButton(save);
        DockUi.show(d, root, owner);
    }

    static String cut(String s) {
        String t = s == null ? "" : s.trim();
        return t.length() > FAV_MAX ? t.substring(0, FAV_MAX).trim() : t;
    }
}
