/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Date;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 18.12.2026: картка гравця (клік по ніку в чаті чи в списку онлайн): голова скіна, статус («Грає на Main», «Хоче
 * грати разом», «У лаунчері»), з якого часу акаунт, скільки писав у чаті за 2 тижні; кнопки «Додати до друзів» (чи
 * «Прийняти заявку»), «Написати» (лише друзям: особисті від незнайомців вимкнені, це головний захист дітей),
 * «Поскаржитись», «Приховати» і для модераторів «Замутити».
 */
final class PlayerCard {

    /** Чи я модератор чату (відповідь {@code chat_me}, береться при першому відкритті картки чи меню). */
    private static volatile Boolean mod;
    private static volatile String modFor;
    private static JDialog openNow;

    private PlayerCard() {
    }

    static boolean isMod() {
        ServerAccount.Login l = ServerAccount.saved();
        if (l == null) return false;
        if (!l.nick.equalsIgnoreCase(modFor)) {
            modFor = l.nick;
            mod = Boolean.FALSE;
            CommunityDock.background(Community::me, me -> mod = me.mod, ex -> {
            });
        }
        return Boolean.TRUE.equals(mod);
    }

    /**
     * Картка гравця; своя: «Акаунт на ГаммерКрафті», «Мій акаунт» (там і «Змінити профіль»).
     *
     * <p>18.12.2026 (гаммер: «профіль іншого гравця довго прогружається і наче проскакує»): було вікно «Завантаження», яке
     * після відповіді ставало іншого розміру і стрибало на нове місце. Тепер картка одразу повна і свого кінцевого розміру:
     * нік, голова, значки і «Грає на ...» вже відомі зі списку онлайн чи чату, решта з минулого відкриття або «...», а
     * відповідь сервера лише міняє написи на місці.</p>
     */
    static void open(final Window owner, final String nick) {
        ServerAccount.Login me = ServerAccount.saved();
        if (me != null && me.nick.equalsIgnoreCase(nick)) {
            ServerAccountDialog.openTab(0);
            return;
        }
        isMod();
        if (openNow != null) openNow.dispose();
        JDialog d = DockUi.dialog(owner, nick, false);
        openNow = d;
        View v = new View(d, Community.known(nick));
        Community.Card was = Community.cardNow(nick);
        if (was != null) v.fill(was);
        DockUi.show(d, v.root, owner);
        v.load();
    }

    /** Вміст картки: усі місця є одразу, {@link #fill} міняє лише написи. */
    static final class View {
        static final int W = 384;
        final JPanel root = DockUi.column(W);
        private final JDialog d;
        private final String nick;
        private final JLabel head = new JLabel(), name, status = new JLabel();
        private final JPanel chips = new JPanel(new BorderLayout());
        private final JTextArea about = KidUi.text(" ", 13.5f, false);
        private final JLabel hours = value(), chat = value(), since = value(), fav = value();
        private JButton tester, clear;
        private boolean isTester;

        View(JDialog d, Community.Player pl) {
            this.d = d;
            this.nick = pl.nick;
            name = LookUi.title(pl.nick, 20f);
            JPanel top = new JPanel(new MigLayout("insets 0, gap 14 3, fillx", "[][0:0:,grow,fill]", "[][][20!]"));
            top.setOpaque(false);
            top.add(head, "spany 3, aligny top");
            top.add(name, "wrap, wmin 0");
            status.setIconTextGap(7);
            status.setFont(status.getFont().deriveFont(13f));
            top.add(status, "wrap, wmin 0");
            chips.setOpaque(false);
            top.add(chips, "wmin 0, growy");
            root.add(top);

            JPanel say = LookUi.card("insets 10 14 10 14, fillx", "[0:0:,grow,fill]", "");
            say.add(about, "h 36!, wmin 0");
            root.add(say);

            JPanel facts = new JPanel(new MigLayout("insets 0, gap 8 8, fillx, wrap 2", "[0:0:,grow,fill,sg f][0:0:,grow,fill,sg f]", ""));
            facts.setOpaque(false);
            facts.add(tile(FunIcon.Kind.STAR, hours, tr("community.card.tHours"), null));
            facts.add(tile(FunIcon.Kind.CHAT, chat, tr("community.card.tChat"), tr("community.card.tChatTip")));
            facts.add(tile(FunIcon.Kind.GRASS, since, tr("community.card.tSince"), null));
            facts.add(tile(FunIcon.Kind.BOX, fav, tr("community.card.tFav"), null));
            root.add(facts);
            root.add(buttons(), "gaptop 4");
            JButton close = LookUi.secondary(new JButton(tr("serverAccount.close")));
            close.addActionListener(e -> d.dispose());
            root.add(DockUi.buttons(close));
            player(pl, pl.status, true);
            about("");
        }

        private static JLabel value() {
            return DockUi.plain("...", 15f, true, LookTheme.palette().text);
        }

        private static JPanel tile(FunIcon.Kind icon, JLabel value, String caption, String tip) {
            JPanel t = LookUi.card("insets 9 12 9 10, gap 10 0, fillx", "[][0:0:,grow,fill]", "[]0[]");
            t.add(FunIcon.label(icon, 28), "spany 2, aligny center");
            t.add(value, "wrap, wmin 0");
            t.add(DockUi.plain(caption, 11.5f, false, LookTheme.palette().text3), "wmin 0");
            t.setToolTipText(tip);
            return t;
        }

        private void player(Community.Player pl, boolean online, boolean used) {
            LookTheme.Palette p = LookTheme.palette();
            head.setIcon(new AccountUi.Avatar(nick, 68, null, false, pl.uuid, pl.avatar));
            name.setForeground(ProfileBadges.nickColor(pl.badges, p.text));
            boolean want = online && pl.wantUntil * 1000 > System.currentTimeMillis();
            String st = want ? FriendNotices.wantWhere(pl.wantWhere) : !used ? tr("community.card.noLauncher")
                    : pl.status ? CommunityDock.statusText(pl, online) : tr("community.loading");
            status(st, online ? AccountUi.ONLINE : AccountUi.OFFLINE, want ? p.accentText : p.text2);
            chips.removeAll();
            JComponent c = ProfileBadges.chips(pl.badges);
            if (c != null) chips.add(c, BorderLayout.CENTER);
            chips.revalidate();
            isTester = pl.badges.contains("tester");
        }

        private void status(String text, Color dot, Color fg) {
            status.setIcon(CommunityDock.dot(dot, 9));
            status.setText(text);
            status.setToolTipText(text);
            status.setForeground(fg);
        }

        private void about(String text) {
            about.setText(text.isEmpty() ? tr("community.card.noAbout") : text);
            about.setForeground(text.isEmpty() ? LookTheme.palette().text3 : LookTheme.palette().text);
        }

        void fill(Community.Card c) {
            LookTheme.Palette p = LookTheme.palette();
            player(c.player, c.online, c.usesLauncher);
            if (c.muted) {
                String was = status.getText();
                status(tr("community.card.muted"), p.danger, p.danger);
                status.setToolTipText(was);
            }
            about(c.about);
            hours.setText(c.hours >= 0 ? String.valueOf(c.hours) : "-");
            hours.setToolTipText(c.hours >= 0 ? null : tr("community.card.hoursHidden"));
            chat.setText(String.valueOf(c.chatMessages));
            since.setText(c.registered > 0 ? new SimpleDateFormat("dd.MM.yyyy").format(new Date(c.registered * 1000)) : "-");
            fav.setText(c.fav.isEmpty() ? "-" : c.fav);
            fav.setToolTipText(c.fav.isEmpty() ? null : CommunityDock.esc(c.fav));
            isTester = c.tester;
            if (tester != null) tester.setText(tr(isTester ? "community.mod.untester" : "community.mod.tester"));
            if (clear != null) clear.setEnabled(!c.about.isEmpty() || !c.fav.isEmpty());
            root.revalidate();
            root.repaint();
        }

        void load() {
            CommunityDock.background(() -> Community.card(nick), c -> {
                if (d.isDisplayable()) fill(c);
            }, ex -> {
                if (d.isDisplayable()) status(CommunityDock.errorText(ex), AccountUi.OFFLINE, LookTheme.palette().danger);
            });
        }

        private JButton button(FunIcon.Kind icon, String text, Runnable action) {
            JButton b = LookUi.secondary(KidUi.iconButton(new JButton(text), icon));
            b.addActionListener(e -> action.run());
            return b;
        }

        private JPanel buttons() {
            final CommunityDock.Rel rel = CommunityDock.relation(Friends.state(), nick);
            JPanel bs = new JPanel(new MigLayout("insets 0, wrap 2, gap 8 8, fillx", "[0:0:,grow,fill,sg b][0:0:,grow,fill,sg b]", "[36!]"));
            bs.setOpaque(false);
            final JButton friend = LookUi.primary(KidUi.iconButton(new JButton(friendLabel(rel)), FunIcon.Kind.FRIENDS));
            friend.setEnabled(rel == CommunityDock.Rel.NONE || rel == CommunityDock.Rel.INCOMING);
            friend.addActionListener(e -> {
                if (!CommunityDock.needLogin()) return;
                friend.setEnabled(false);
                CommunityDock.background(() -> rel == CommunityDock.Rel.INCOMING ? Friends.act("answer", "nick", nick, "accept", "1") : Friends.act("add", "nick", nick),
                        r -> {
                            friend.setText(friendLabel(rel == CommunityDock.Rel.INCOMING ? CommunityDock.Rel.FRIEND : CommunityDock.Rel.SENT));
                            Friends.refreshNow();
                        },
                        ex -> {
                            friend.setEnabled(true);
                            CommunityDock.toastError(ex);
                        });
            });
            bs.add(friend);
            JButton write = button(FunIcon.Kind.MAIL, tr("community.card.write"), () -> {
                d.dispose();
                ServerAccountDialog.openMessages(nick);
            });
            write.setEnabled(rel == CommunityDock.Rel.FRIEND);
            write.setToolTipText(rel == CommunityDock.Rel.FRIEND ? null : tr("community.card.writeOnlyFriends"));
            bs.add(write);
            bs.add(button(FunIcon.Kind.FLAG, tr("community.card.report"), () -> {
                if (!CommunityDock.needLogin()) return;
                String why = CommunityDock.askReason(d, tr("community.report.titlePlayer", nick), null);
                if (why == null) return;
                CommunityDock.background(() -> {
                    Community.reportPlayer(nick, why);
                    return null;
                }, r -> Toasts.show(FunIcon.Kind.SHIELD, tr("community.report.sentTitle"), tr("community.report.sent"), null), CommunityDock::toastError);
            }));
            final boolean ign = Community.isIgnored(nick);
            JButton ignore = button(FunIcon.Kind.EYE, tr(ign ? "community.card.unignore" : "community.card.ignore"), () -> {
                Community.setIgnored(nick, !ign);
                d.dispose();
            });
            ignore.setToolTipText(tr("community.card.ignoreTip"));
            bs.add(ignore);
            if (!isMod()) return bs;
            // 19.12.2026 (гаммер): дії модератора окремим розділом з підписом, не впереміш з кнопками гравця
            JLabel modHead = new JLabel(tr("community.mod.section"), new FunIcon(FunIcon.Kind.SHIELD, 16), SwingConstants.LEFT);
            modHead.setFont(modHead.getFont().deriveFont(Font.BOLD, 12f));
            modHead.setForeground(LookTheme.palette().text3);
            bs.add(modHead, "span 2, gaptop 10");
            JButton mute = LookUi.danger(KidUi.iconButton(new JButton(tr("community.mod.mute1h", nick)), FunIcon.Kind.MIC));
            mute.addActionListener(e -> mute(60, "community.mod.muted"));
            bs.add(mute, "span 2"); // довгий напис з ніком: на всю ширину
            tester = button(FunIcon.Kind.WRENCH, tr("community.mod.tester"), () -> CommunityDock.background(() -> {
                Community.modTester(nick, !isTester);
                return null;
            }, r -> load(), CommunityDock::toastError));
            bs.add(tester, "span 2");
            bs.add(button(FunIcon.Kind.CHECK, tr("community.mod.unmute"), () -> mute(0, "community.mod.unmuted")));
            clear = button(FunIcon.Kind.TRASH, tr("community.mod.clearAbout"), () -> CommunityDock.background(() -> {
                Community.modClearAbout(nick);
                return null;
            }, r -> load(), CommunityDock::toastError));
            clear.setEnabled(false);
            bs.add(clear);
            return bs;
        }

        private void mute(int minutes, String done) {
            CommunityDock.background(() -> {
                Community.modMute(nick, minutes);
                return null;
            }, r -> {
                Toasts.show(FunIcon.Kind.SHIELD, tr("community.mod.mutedTitle"), tr(done, nick), null);
                load();
            }, CommunityDock::toastError);
        }
    }

    static String friendLabel(CommunityDock.Rel rel) {
        switch (rel) {
            case FRIEND:
                return tr("community.card.isFriend");
            case SENT:
                return tr("community.card.sent");
            case INCOMING:
                return tr("community.card.accept");
            default:
                return tr("community.card.add");
        }
    }
}
