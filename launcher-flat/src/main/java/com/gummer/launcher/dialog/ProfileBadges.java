/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Cosmetics;
import com.gummer.launcher.account.Profile;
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

    static FunIcon.Kind icon(String badge) {
        if ("creator".equals(badge)) return FunIcon.Kind.PICKAXE; // 19.12.2026: «Творець ГаммерКрафту» (gummer)
        if ("mod".equals(badge)) return FunIcon.Kind.SHIELD;
        if ("tester".equals(badge)) return FunIcon.Kind.WRENCH;
        if ("donor".equals(badge)) return FunIcon.Kind.STAR;
        if ("patron".equals(badge)) return FunIcon.Kind.HEART; // 22.12.2026: меценат лаунчера (донатер це VIP на серверах)
        // 23.12.2026: досягнення (launcherAwards.php)
        if ("company".equals(badge)) return FunIcon.Kind.FRIENDS;
        if ("pair".equals(badge)) return FunIcon.Kind.RINGS;
        if ("host".equals(badge)) return FunIcon.Kind.HOUSE;
        if ("evening".equals(badge)) return FunIcon.Kind.MOON;
        if ("builder".equals(badge)) return FunIcon.Kind.BOX;
        if ("people".equals(badge)) return FunIcon.Kind.TROPHY;
        if ("architect".equals(badge)) return FunIcon.Kind.BLUEPRINT;
        if ("designer".equals(badge)) return FunIcon.Kind.PALETTE;
        if ("photo".equals(badge)) return FunIcon.Kind.CAMERA;
        if ("rescuer".equals(badge)) return FunIcon.Kind.BUOY;
        if ("greeter".equals(badge)) return FunIcon.Kind.HAND;
        if ("dragon".equals(badge)) return FunIcon.Kind.DRAGON;
        if ("wither".equals(badge)) return FunIcon.Kind.WITHER;
        if ("veteran".equals(badge)) return FunIcon.Kind.MEDAL;
        if ("traveler".equals(badge)) return FunIcon.Kind.COMPASS;
        if ("gc".equals(badge)) return FunIcon.Kind.GC;
        return null; // новіший сервер може прислати значок, якого ця версія не знає
    }

    /** Колір ніку: донатеру золотий (на світлій темі темніший, щоб читався), решті {@code usual}. */
    static Color nickColor(List<String> badges, Color usual) {
        Color own = Trinkets.nick(Cosmetics.of(badges, Cosmetics.NICK));
        if (own != null) return own;
        if (!badges.contains("donor")) return usual;
        Color bg = LookTheme.palette().bg;
        return bg.getRed() + bg.getGreen() + bg.getBlue() < 384 ? new Color(0xF2C14E) : new Color(0x9A6400);
    }

    /** Значки без підписів (біля ніку в чаті і в списку онлайн), назва в підказці. */
    static void addIcons(JComponent row, List<String> badges, int size) {
        // 23.12.2026: значків побільшало, тож біля ніку лише обрані два, а команду видно завжди
        List<String> show = picked(badges);
        for (String b : new String[]{"mod", "creator"}) if (badges.contains(b) && !show.contains(b)) show.add(0, b);
        for (String b : show) {
            FunIcon.Kind k = icon(b);
            if (k == null) continue;
            JLabel l = new JLabel(new FunIcon(k, size));
            l.setToolTipText(tr("community.badge." + b));
            row.add(Box.createHorizontalStrut(4));
            row.add(l);
        }
    }

    /** Скільки значків видно на сторінці одразу; решта в «+N». */
    static final int PICKS = 2;

    /** Значки гравця, які ця версія знає. */
    static List<String> known(List<String> badges) {
        List<String> out = new java.util.ArrayList<String>();
        for (String b : badges) if (icon(b) != null) out.add(b);
        return out;
    }

    /**
     * 22.12.2026 (гаммер: «гравець зможе обрати 2 для показу в профілі, інші лише на розклікування»): обрані гравцем значки
     * ({@code c:pick:mod+tester} від сервера), а чого бракує до двох, за порядком.
     */
    static List<String> picked(List<String> badges) {
        List<String> out = new java.util.ArrayList<String>();
        for (String b : slots(badges)) if (b != null) out.add(b);
        return out;
    }

    /** Порожній слот у виборі гравця: «mod+-», «-+-». Без жодного такого слота бракує до двох за порядком, як раніше. */
    static final String EMPTY = "-";

    /**
     * 29.12.2026 (гаммер: «робимо два слота під значок (1 і 2) і даємо в кожен слот запхати по значку або по жодному»):
     * що стоїть у слотах, null: порожньо.
     */
    static String[] slots(List<String> badges) {
        List<String> all = known(badges);
        String[] out = new String[PICKS];
        String pick = Cosmetics.of(badges, "pick");
        String[] want = pick == null ? new String[0] : pick.split("[+]");
        boolean exact = java.util.Arrays.asList(want).contains(EMPTY);
        int n = 0;
        for (String b : want) {
            if (n == PICKS) break;
            boolean ok = all.contains(b) && !java.util.Arrays.asList(out).contains(b);
            if (ok) out[n++] = b;
            else if (exact) n++;
        }
        for (String b : all) if (!exact && n < PICKS && !java.util.Arrays.asList(out).contains(b)) out[n++] = b;
        return out;
    }

    /** Значки з підписами для картки гравця або null, якщо їх немає. */
    static JComponent chips(List<String> badges) {
        return chips(badges, (Runnable) null);
    }

    /** {@code all}: що відкриває «+N» на своїй сторінці ({@link AwardsWindow}); null: список усіх значків гравця. */
    static JComponent chips(final List<String> badges, final Runnable all) {
        List<String> first = picked(badges);
        JComponent p = chips(badges, first);
        final int more = known(badges).size() - first.size();
        if (more <= 0 || p == null && all == null) return p;
        // 29.12.2026: обидва слоти порожні: іншим значків не видно зовсім, а на своїй сторінці звідси їх повертають
        final JLabel l = DockUi.plain(p == null ? tr("community.awards.title") : "+" + more, 12f, true, LookTheme.palette().accentText);
        if (p == null) {
            p = new JPanel(new NameFlow());
            p.setOpaque(false);
        } else {
            p.add(Box.createHorizontalStrut(12));
        }
        l.setToolTipText(tr("community.badge.more"));
        l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        l.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                if (all != null) {
                    all.run();
                    return;
                }
                JPopupMenu m = DockUi.menu();
                if (Emoji.again(m, l)) return;
                List<String> has = known(badges);
                JPanel list = new JPanel(Mig.of("insets 8 12 8 14, wrap " + (has.size() > 8 ? 2 : 1) + ", gap 18 8", "", ""));
                list.setOpaque(false);
                for (String b : has) list.add(chips(badges, java.util.Collections.singletonList(b)));
                m.add(list);
                m.show(l, 0, l.getHeight() + 4);
            }
        });
        p.add(l);
        return p;
    }

    /** Не вміщається в {@code room}: з кінця лишаються самі іконки, назва в підказці. */
    static JComponent fit(JComponent chips, int room) {
        for (int i = chips.getComponentCount() - 1; i >= 0 && chips.getPreferredSize().width > room; i--) {
            Component x = chips.getComponent(i);
            if (!(x instanceof JLabel) || ((JLabel) x).getIcon() == null) continue;
            JLabel l = (JLabel) x;
            l.setToolTipText(l.getText() + ". " + l.getToolTipText());
            l.setText(null);
        }
        return chips;
    }

    private static JComponent chips(List<String> badges, List<String> show) {
        JPanel p = new JPanel(new NameFlow());
        p.setOpaque(false);
        for (String b : show) {
            FunIcon.Kind k = icon(b);
            if (k == null) continue;
            JLabel l = new JLabel(tr("community.badge." + b), new FunIcon(k, 16), SwingConstants.LEFT);
            l.setIconTextGap(4);
            l.setFont(Fonts.derive(l.getFont(), Font.BOLD, 12f));
            l.setForeground("donor".equals(b) ? nickColor(badges, LookTheme.palette().text2) : LookTheme.palette().text2);
            String since = "patron".equals(b) ? Cosmetics.of(badges, "since") : null;
            l.setToolTipText(since != null && since.matches("[0-9]{9,11}") ? tr("community.badge.patronSince", new java.text.SimpleDateFormat("dd.MM.yyyy").format(new java.util.Date(Long.parseLong(since) * 1000)))
                    : tr("community.badge." + b + "Tip"));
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

        private boolean tried;

        /** Відповідь сервера (чи помилка) вже є. */
        boolean loaded() {
            return tried || card != null;
        }

        void load() {
            CommunityDock.background(() -> Community.card(nick), this::fill, ex -> {
                tried = true;
                if (card == null) text(CommunityDock.errorText(ex), true);
            });
        }

        private void text(String s, boolean dim) {
            about.setText(s);
            about.setForeground(dim ? LookTheme.palette().text3 : LookTheme.palette().text);
        }

        /** 23.12.2026: підписи значків не вміщаються поруч з кнопкою: залишаються іконки, а не «Т...». */
        private void room(final JComponent b) {
            if (chips.getWidth() > 0) fit(b, chips.getWidth());
            else chips.addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    chips.removeComponentListener(this);
                    fit(b, chips.getWidth());
                }
            });
        }

        void fill(Community.Card c) {
            card = c;
            edit.setEnabled(true);
            text(c.about.isEmpty() ? tr("community.profile.empty") : c.about, c.about.isEmpty());
            fav.setText(c.fav.isEmpty() ? " " : tr("community.card.fav", c.fav));
            fav.setToolTipText(c.fav.isEmpty() ? null : CommunityDock.esc(c.fav));
            chips.removeAll();
            JComponent b = chips(c.player.badges, () -> AwardsWindow.open(SwingUtilities.getWindowAncestor(this), this::load));
            if (b != null) {
                JPanel mid = new JPanel(new GridBagLayout());
                mid.setOpaque(false);
                GridBagConstraints g = new GridBagConstraints();
                g.weightx = 1;
                g.anchor = GridBagConstraints.WEST;
                mid.add(b, g);
                chips.add(mid);
                room(b);
            }
            revalidate();
            repaint();
        }
    }

    /** «Мій профіль»: після збереження {@code saved} (у потоці вікна). */
    static void edit(final Window owner, final Community.Card c, final Runnable saved) {
        final int w = 380;
        if (DockUi.raise(tr("community.profile.title"))) return;
        final JDialog d = DockUi.beside(owner, tr("community.profile.title"));
        JPanel root = DockUi.column(w);
        root.add(DockUi.head(FunIcon.Kind.PENCIL, tr("community.profile.title"), tr("community.profile.note"), w));

        JPanel box = LookUi.card("insets 12 14 14 14, wrap 1, fillx, gap 0 5", "[0:0:,grow,fill]", "");
        box.add(AccountUi.label(tr("community.profile.about")));
        final JTextField about = AccountUi.field(Emoji.field(c.about), tr("community.profile.aboutHint"));
        ((AbstractDocument) about.getDocument()).setDocumentFilter(new CommunityDock.Limit(ABOUT_MAX));
        about.setCaretPosition(0);
        box.add(about, "h 38!, wmin 0");

        box.add(AccountUi.label(tr("community.profile.fav")), "gaptop 8");
        final JComboBox<String> fav = new JComboBox<String>();
        final java.util.Map<String, Instance> favOf = new java.util.HashMap<String, Instance>();
        fav.addItem(tr("community.profile.favNone"));
        Launcher l = BuildShare.launcher;
        if (l != null) {
            for (int i = 0; i < l.getInstances().size(); i++) {
                Instance in = l.getInstances().get(i);
                String t = cut(in.getTitle());
                if (in.isInstalled() && !t.isEmpty() && ((DefaultComboBoxModel<String>) fav.getModel()).getIndexOf(t) < 0) {
                    fav.addItem(t);
                    favOf.put(t, in);
                }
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

        // 20.12.2026 (гаммер: «розширення сторінки гравця "як в стімі"»): ім'я, місто, про себе, друзі та стіна
        Profile.Mine was = Profile.mineNow();
        JPanel page = LookUi.card("insets 12 14 14 14, wrap 2, fillx, gap 8 5", "[0:0:,grow,fill,sg p][0:0:,grow,fill,sg p]", "");
        page.add(AccountUi.label(tr("profile.edit.name")));
        page.add(AccountUi.label(tr("profile.edit.place")));
        final JTextField name = AccountUi.field(Emoji.field(was == null ? "" : was.name), tr("profile.edit.nameHint"));
        ((AbstractDocument) name.getDocument()).setDocumentFilter(new CommunityDock.Limit(Profile.NAME));
        page.add(name, "h 38!, wmin 0");
        final JTextField place = AccountUi.field(Emoji.field(was == null ? "" : was.place), tr("profile.edit.placeHint"));
        ((AbstractDocument) place.getDocument()).setDocumentFilter(new CommunityDock.Limit(Profile.PLACE));
        page.add(place, "h 38!, wmin 0");
        page.add(AccountUi.label(tr("profile.edit.bio")), "span 2, gaptop 8");
        final JTextArea bio = Emoji.area(was == null ? "" : was.bio, 4, 20);
        bio.setLineWrap(true);
        bio.setWrapStyleWord(true);
        bio.setMargin(new Insets(7, 10, 7, 10));
        bio.setFont(name.getFont());
        ((AbstractDocument) bio.getDocument()).setDocumentFilter(new CommunityDock.Limit(Profile.BIO));
        JScrollPane bioScroll = new JScrollPane(bio, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        page.add(bioScroll, "span 2, h 96!, wmin 0");
        final JCheckBox friends = new JCheckBox(tr("profile.edit.friends"), was == null || was.friends);
        friends.setOpaque(false);
        friends.setIconTextGap(10);
        page.add(friends, "span 2, wmin 0, gaptop 8");
        page.add(AccountUi.label(tr("profile.edit.wall")), "span 2, gaptop 8");
        final String[] modes = {Profile.WALL_ALL, Profile.WALL_FRIENDS, Profile.WALL_OFF};
        final JComboBox<String> wall = new JComboBox<String>(new String[]{tr("profile.edit.wallAll"), tr("profile.edit.wallFriends"), tr("profile.edit.wallOff")});
        wall.setSelectedIndex(was == null ? 0 : Math.max(0, java.util.Arrays.asList(modes).indexOf(was.wall)));
        page.add(wall, "span 2, h 38!, wmin 0");
        root.add(page);
        // 21.12.2026 (гаммер: «гравці в профіль могли додавати свої соцмережі»): нік чи посилання, сервер лишає нік
        JPanel socBox = LookUi.card("insets 12 14 14 14, wrap 2, fillx, gap 8 5", "[0:0:,grow,fill,sg s][0:0:,grow,fill,sg s]", "");
        socBox.add(AccountUi.label(tr("profile.soc.title")), "span 2");
        final SocialLinks.Fields socField = new SocialLinks.Fields();
        if (was != null) socField.fill(was.soc);
        socBox.add(socField, "span 2, wmin 0");
        JTextArea see = KidUi.text(SocialLinks.who(was == null ? "" : was.socShow), 12.5f, true);
        socBox.add(DockUi.fixed(see, w - 28), "span 2, wmin 0, gaptop 6");
        root.add(socBox);
        final boolean[] known = {was != null};
        if (was == null) {
            // поля доступні, щойно прийде те, що вже збережено (інакше збереження стерло б ім'я, місто і текст)
            for (JComponent x : new JComponent[]{name, place, bio, friends, wall}) x.setEnabled(false);
            socField.allow(false);
            CommunityDock.background(() -> Profile.mine(true), m -> {
                name.setText(m.name);
                place.setText(m.place);
                bio.setText(m.bio);
                bio.setCaretPosition(0);
                friends.setSelected(m.friends);
                wall.setSelectedIndex(Math.max(0, java.util.Arrays.asList(modes).indexOf(m.wall)));
                for (JComponent x : new JComponent[]{name, place, bio, friends, wall}) x.setEnabled(true);
                socField.fill(m.soc);
                socField.allow(true);
                see.setText(SocialLinks.who(m.socShow));
                known[0] = true;
            }, ex -> {
                // старий сервер чи немає мережі: друга частина просто не зберігається
            });
        }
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
            final String nm = name.getText().trim(), pl = place.getText().trim(), b = bio.getText().trim(), wm = modes[Math.max(0, wall.getSelectedIndex())];
            final boolean fr = friends.isSelected(), page2 = known[0];
            final java.util.Map<String, String> so = socField.values();
            CommunityDock.background(() -> {
                Instance in = favOf.get(f); // 27.12.2026: звідки модпак, щоб інші відкрили його в каталозі
                Community.setProfile(a, f, in != null ? com.gummer.launcher.manage.PackSource.of(in) : f.equals(c.fav) ? c.favSrc : "", h);
                if (page2) Profile.set(nm, pl, b, fr, wm, so);
                return null;
            }, r -> {
                d.dispose();
                saved.run();
            }, ex -> {
                save.setEnabled(true);
                error.setText(socField.error(ex));
                DockUi.fixed(error, w);
                error.setVisible(true);
                DockUi.refit(d); // 23.12.2026: «Зберегти» ховалась за панеллю завдань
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
