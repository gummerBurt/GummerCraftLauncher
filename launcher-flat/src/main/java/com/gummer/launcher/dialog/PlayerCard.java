/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Cosmetics;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.Mig;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Date;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 18.12.2026: картка гравця (клік по ніку в чаті чи в списку онлайн): голова скіна, статус («Грає на Main», «Хоче
 * грати разом», «У лаунчері»), з якого часу акаунт, скільки писав у чаті за 2 тижні; кнопки «Додати до друзів» (чи
 * «Прийняти заявку»), «Написати» (друзям і модераторам: особисті від незнайомців вимкнені, це головний захист дітей),
 * «Поскаржитись», «Приховати» і для модераторів «Замутити».
 */
final class PlayerCard {

    /** Чи я модератор чату (відповідь {@code chat_me}, береться при першому відкритті картки чи меню). */
    private static volatile Boolean mod;
    private static volatile String modFor;
    /** Кому сказати, коли стане відомо, чи я модератор (лише у вікні Swing). */
    private static final java.util.List<Runnable> MOD_KNOWN = new java.util.ArrayList<Runnable>();

    private PlayerCard() {
    }

    static boolean isMod() {
        ServerAccount.Login l = ServerAccount.saved();
        if (l == null) return false;
        if (!l.nick.equalsIgnoreCase(modFor)) {
            modFor = l.nick;
            mod = null; // ще невідомо
            CommunityDock.background(Community::me, me -> {
                mod = me.mod;
                java.util.List<Runnable> now = new java.util.ArrayList<Runnable>(MOD_KNOWN);
                MOD_KNOWN.clear();
                for (Runnable r : now) r.run();
            }, ex -> modFor = null); // не вийшло (немає мережі): спитати наступного разу, а не до перезапуску ніколи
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
        // 20.12.2026 (гаммер: «розширення сторінки гравця "як в стімі"»): картка стала лівою половиною сторінки гравця
        ProfileWindow.open(owner, nick);
    }

    /** Вміст картки: усі місця є одразу, {@link #fill} міняє лише написи. */
    static final class View {
        static final int W = 384;
        /** Вужче за це кнопки по одній у рядку. */
        private static final int NARROW = 350;
        final JPanel root;
        private final ProfilePage.Host host;
        private final int w;
        private final String nick;
        private final JLabel head = new JLabel(), name, status = new SeenLabel();
        /** 22.12.2026 (гаммер: «Нехай обраний плащ показується і в "Публічній сторінці" гравця»): праворуч від ніка. */
        private final JLabel cape = new JLabel();
        private final JPanel chips = new JPanel(new BorderLayout());
        private final JTextArea about = KidUi.text(" ", 13.5f, false);
        private final JLabel hours = value(), chat = value(), since = value(), fav = value();
        private final JPanel favTile;
        /** {@code hasAbout}: статус чи улюблене заповнено, є що прибирати модератору. */
        private boolean isTester, hasAbout;
        /** Відповідь сервера (чи помилка) вже є: до неї в плитках самі крапки. */
        boolean loaded;
        /** Мут або бан діє зараз: інакше знімати нічого. */
        private boolean isMuted;

        private final boolean own;

        /** {@code w}: ширина картки; 21.12.2026 картка живе і в панелі спільноти, де вона вужча за вікно. */
        View(ProfilePage.Host host, Community.Player pl, boolean own, int w) {
            this.host = host;
            this.w = w;
            root = new JPanel(Mig.of("insets 0, wrap 1, gap 0 10", "[" + w + "!,fill]", ""));
            root.setOpaque(false);
            this.own = own;
            this.nick = pl.nick;
            name = LookUi.title(pl.nick, 20f);
            JPanel top = new JPanel(Mig.of("insets 0, gap 14 3, fillx, hidemode 3", "[][0:0:,grow,fill][]", "[][][20!,grow]push"));
            top.setOpaque(false);
            // 22.12.2026 (гаммер: «аватарку обрізає, довгі ніки не видно»): місця названо прямо. Перенос рядка стояв на плащі, а
            // схований плащ (його в гравця немає) рядка не переносить: статус ставав праворуч від ніка і забирав у нього місце
            top.add(head, "cell 0 0 1 3, aligny top");
            top.add(name, "cell 1 0, wmin 0");
            top.add(cape, "cell 2 0 1 3, aligny top");
            status.setIconTextGap(7);
            status.setFont(status.getFont().deriveFont(13f));
            top.add(status, "cell 1 1, wmin 0");
            chips.setOpaque(false);
            top.add(chips, "cell 1 2, wmin 0, growy");
            root.add(top);

            JPanel say = LookUi.card("insets 10 14 10 14, fillx", "[0:0:,grow,fill]", "");
            say.add(about, "h 36!, wmin 0");
            root.add(say);
            if (own) aboutOnClick(say);
            toShop(head, this::headSlot);
            toShop(cape, p -> Cosmetics.CAPE);
            toShop(name, p -> p.x < name.getPreferredSize().width ? Cosmetics.NICK : null);

            JPanel facts = new JPanel(Mig.of("insets 0, gap 8 8, fillx, wrap 2", "[0:0:,grow,fill,sg f][0:0:,grow,fill,sg f]", ""));
            facts.setOpaque(false);
            facts.add(tile(FunIcon.Kind.STAR, hours, tr("community.card.tHours"), null));
            facts.add(tile(FunIcon.Kind.CHAT, chat, tr("community.card.tChat"), tr("community.card.tChatTip")));
            facts.add(tile(FunIcon.Kind.GRASS, since, tr("community.card.tSince"), null));
            favTile = tile(FunIcon.Kind.BOX, fav, tr("community.card.tFav"), null);
            facts.add(favTile);
            root.add(facts);
            root.add(own ? ownButtons() : buttons(), "gaptop 4");
            // 20.12.2026 (гаммер: «кнопку "закрити" ... нашо вона треба? є ж хрестик»): лише хрестик вікна
            player(pl, pl.status, true, 0);
            about("");
        }

        /** На аватарці: шапка чи рамка, залежно від того, куди показує миша. */
        private String headSlot(Point p) {
            String hat = Cosmetics.of(nick, Cosmetics.HAT), frame = Cosmetics.of(nick, Cosmetics.FRAME);
            if (hat == null || frame == null) return hat != null ? Cosmetics.HAT : Cosmetics.FRAME;
            java.awt.geom.Rectangle2D.Double f = Trinkets.face(hat, frame, 0, 0, head.getIcon().getIconWidth());
            return p.y < f.y + f.height * .2 && p.x > f.x - 6 && p.x < f.x + f.width + 6 ? Cosmetics.HAT : Cosmetics.FRAME;
        }

        /** 28.12.2026: клік по прикрасі гравця відкриває її в «Крамничці» на місці сторінки. */
        private void toShop(final JLabel c, final java.util.function.Function<Point, String> slot) {
            java.awt.event.MouseAdapter m = new java.awt.event.MouseAdapter() {
                private String id(String s) {
                    String id = s == null ? null : Cosmetics.of(nick, s);
                    return id != null && Trinkets.known(id) ? id : null;
                }

                @Override
                public void mouseMoved(java.awt.event.MouseEvent e) {
                    String s = slot.apply(e.getPoint()), id = id(s);
                    c.setCursor(id == null ? null : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                    c.setToolTipText(id == null ? null : ProfilePage.shopTip(s, id));
                }

                @Override
                public void mouseEntered(java.awt.event.MouseEvent e) {
                    mouseMoved(e);
                }

                @Override
                public void mouseReleased(java.awt.event.MouseEvent e) {
                    String s = slot.apply(e.getPoint()), id = id(s);
                    if (id != null && SwingUtilities.isLeftMouseButton(e) && c.contains(e.getPoint())) host.shop(s, id);
                }
            };
            c.addMouseListener(m);
            c.addMouseMotionListener(m);
        }

        private static JLabel value() {
            return DockUi.plain("...", 15f, true, LookTheme.palette().text);
        }

        private JPanel tile(FunIcon.Kind icon, JLabel value, String caption, String tip) {
            boolean slim = w < NARROW; // у вузькій панелі «Повідомлень в чаті» інакше не влазить
            JPanel t = LookUi.card(slim ? "insets 9 8 9 5, gap 7 0, fillx" : "insets 9 12 9 10, gap 10 0, fillx", "[][0:0:,grow,fill]", "[]0[]");
            t.add(FunIcon.label(icon, slim ? 20 : 28), "spany 2, aligny center");
            t.add(value, "wrap, wmin 0");
            t.add(DockUi.plain(caption, 11.5f, false, LookTheme.palette().text3), "wmin 0");
            t.setToolTipText(tip);
            return t;
        }

        private void player(Community.Player pl, boolean online, boolean used, long lastSeen) {
            LookTheme.Palette p = LookTheme.palette();
            head.setIcon(new AccountUi.Avatar(nick, 68, null, false, pl.uuid, pl.avatar));
            look(pl);
            boolean want = online && pl.wantUntil * 1000 > System.currentTimeMillis();
            String st = want ? FriendNotices.wantWhere(pl.wantWhere) : !used ? tr("community.card.noLauncher")
                    : !pl.status ? tr("community.loading") : online ? CommunityDock.statusText(pl) : FriendsPanel.offlineSince(lastSeen);
            status(st, online ? AccountUi.ONLINE : AccountUi.OFFLINE, want ? p.accentText : p.text2);
            chips(pl);
            isTester = pl.badges.contains("tester");
        }

        private void chips(Community.Player pl) {
            chips.removeAll();
            JComponent c = ProfileBadges.chips(pl.badges, own ? this::awards : null);
            if (c != null) chips.add(ProfileBadges.fit(c, room()), BorderLayout.CENTER);
            chips.revalidate();
            chips.repaint();
        }

        private int room() {
            return w - head.getIcon().getIconWidth() - 14 - (cape.isVisible() ? cape.getIcon().getIconWidth() + 14 : 0);
        }

        private String caped = "";

        /** Колір ніку і плащ; true: плащ з'явився чи зник, і місця біля ніку стало інакше. */
        private JButton write;

        /** Друзям, модераторам, а модератору будь-кому (24.12.2026). Значки гравця приходять уже після появи кнопок. */
        private void mayWrite(java.util.List<String> badges) {
            if (write == null) return;
            boolean can = CommunityDock.relation(Friends.state(), nick) == CommunityDock.Rel.FRIEND || MessagesPanel.mayWrite(badges);
            write.setEnabled(can);
            write.setToolTipText(can ? null : tr("community.card.writeOnlyFriends"));
        }

        private boolean look(Community.Player pl) {
            mayWrite(pl.badges);
            Color own = Trinkets.nick(Cosmetics.of(nick, Cosmetics.NICK));
            name.setForeground(own != null ? own : ProfileBadges.nickColor(pl.badges, LookTheme.palette().text));
            String worn = Cosmetics.of(nick, Cosmetics.CAPE);
            boolean has = worn != null && Trinkets.known(worn), was = cape.isVisible() && cape.getIcon() != null;
            if (!caped.equals(String.valueOf(worn))) {
                caped = String.valueOf(worn);
                cape.setIcon(has ? Trinkets.cape(worn, 64) : null);
                cape.setToolTipText(has ? tr("cos.capeOn", tr("cos.item." + worn)) : null);
            }
            cape.setVisible(has);
            fitName(room());
            return has != was;
        }

        /** 24.12.2026: прикраси змінились (зокрема приміряні): лише нік і плащ, аватарки перемальовують себе самі. */
        void dress() {
            Community.Card c = Community.cardNow(nick);
            Community.Player pl = c != null ? c.player : Community.known(nick);
            if (look(pl)) chips(pl);
        }

        /** Нік видно повністю: довгий (до 16 літер) малюється меншим шрифтом. */
        private void fitName(int room) {
            Font f = name.getFont();
            float size = 20f;
            while (size > 12f && name.getFontMetrics(f.deriveFont(size)).stringWidth(nick) * 1.06 + 2 > room) size -= .5f;
            name.setFont(f.deriveFont(size));
        }

        private void status(String text, Color dot, Color fg) {
            status.setIcon(CommunityDock.dot(dot, 9));
            status.setText(text);
            status.setToolTipText(text);
            status.setForeground(fg);
        }

        /** 22.12.2026: свій статус міняється кліком по ньому: Enter зберігає, Esc повертає як було. */
        private void aboutOnClick(final JPanel say) {
            about.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
            about.setToolTipText(tr("profile.about.editTip"));
            about.setFocusable(false);
            about.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseReleased(java.awt.event.MouseEvent e) {
                    final Community.Card c = Community.cardNow(nick);
                    if (c == null || !SwingUtilities.isLeftMouseButton(e)) return;
                    final JTextField f = AccountUi.field(Emoji.field(c.about), tr("community.profile.aboutHint"));
                    ((javax.swing.text.AbstractDocument) f.getDocument()).setDocumentFilter(new CommunityDock.Limit(ProfileBadges.ABOUT_MAX));
                    final boolean[] done = {false};
                    final Runnable back = () -> {
                        say.removeAll();
                        say.add(about, "h 36!, wmin 0");
                        say.revalidate();
                        say.repaint();
                    };
                    final Runnable save = () -> {
                        if (done[0]) return;
                        done[0] = true;
                        final String t = f.getText().trim();
                        back.run();
                        if (t.equals(c.about)) return;
                        about(t);
                        CommunityDock.background(() -> {
                            Community.setProfile(t, c.fav, c.favSrc, c.showHours);
                            return Community.card(nick);
                        }, View.this::fill, ex -> {
                            about(c.about);
                            CommunityDock.toastError(ex);
                        });
                    };
                    f.addActionListener(x -> save.run());
                    f.registerKeyboardAction(x -> {
                        done[0] = true;
                        back.run();
                    }, KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_FOCUSED);
                    f.addFocusListener(new java.awt.event.FocusAdapter() {
                        @Override
                        public void focusLost(java.awt.event.FocusEvent x) {
                            if (!x.isTemporary()) save.run();
                        }
                    });
                    say.removeAll();
                    say.add(f, "h 36!, wmin 0");
                    say.revalidate();
                    say.repaint();
                    f.requestFocusInWindow();
                }
            });
        }

        private void about(String text) {
            about.setText(text.isEmpty() ? tr("community.card.noAbout") : text);
            about.setForeground(text.isEmpty() ? LookTheme.palette().text3 : LookTheme.palette().text);
        }

        void fill(Community.Card c) {
            LookTheme.Palette p = LookTheme.palette();
            player(c.player, c.online, c.usesLauncher, c.lastSeen);
            if (c.muted) {
                String was = status.getText();
                status(tr("community.card.muted"), p.danger, p.danger);
                status.setToolTipText(was);
            }
            final String mine = c.about;
            if (own || mine.isEmpty()) about(mine);
            else {
                about.setText(" "); // переклад, якщо він потрібен, ще йде
                com.gummer.launcher.look.Say.once(java.util.Collections.singletonList(mine), () -> {
                    String s = com.gummer.launcher.look.Say.now(mine, com.gummer.launcher.manage.DescTranslate.POST);
                    about(s);
                    about.setToolTipText(s.equals(mine) ? null : tr("desc.auto") + ": " + mine);
                    root.revalidate();
                });
            }
            hours.setText(c.hours >= 0 ? String.valueOf(c.hours) : "-");
            hours.setToolTipText(c.hours >= 0 ? null : tr("community.card.hoursHidden"));
            chat.setText(String.valueOf(c.chatMessages));
            since.setText(c.registered > 0 ? new SimpleDateFormat("dd.MM.yyyy").format(new Date(c.registered * 1000)) : "-");
            com.gummer.launcher.look.Say.once(own ? new java.util.ArrayList<String>() : com.gummer.launcher.look.Say.titles(c.fav), () -> {
                String f = com.gummer.launcher.look.Say.title(c.fav, own);
                fav.setText(f.isEmpty() ? "-" : f);
                fav.setFont(fav.getFont().deriveFont(f.length() > 13 ? 12f : 15f)); // «StalDayZ [АЛЬФА]» обрізалось на «[АЛЬ...»
                boolean pack = com.gummer.launcher.manage.PackSource.known(c.favSrc);
                fav.setToolTipText(null); // підказка на всій плитці, інакше напис забирав би в неї клік
                favTile.setToolTipText(f.isEmpty() ? null : pack ? "<html>" + CommunityDock.esc(f) + "<br>" + PackOpen.tip(c.favSrc) + "</html>" : CommunityDock.esc(f));
                PackOpen.on(favTile, c.favSrc, host::close);
            });
            isTester = c.tester;
            isMuted = c.muted;
            hasAbout = !c.about.isEmpty() || !c.fav.isEmpty();
            root.revalidate();
            root.repaint();
        }

        void load() {
            CommunityDock.background(() -> Community.card(nick), c -> {
                loaded = true;
                fill(c);
            }, ex -> {
                loaded = true;
                status(CommunityDock.errorText(ex), AccountUi.OFFLINE, LookTheme.palette().danger);
                status.setToolTipText(CommunityDock.errorText(ex)); // у рядку під ніком довга причина обрізається
                // 23.12.2026: «...» це «чекай», а чекати вже нічого
                for (JLabel v : new JLabel[]{hours, chat, since, fav}) if ("...".equals(v.getText())) v.setText("-");
            });
        }

        /** 23.12.2026: разом з розділами сторінки, інакше прибрані модератором опис і соцмережі лишались на екрані. */
        private void loadPage() {
            ProfilePage p = (ProfilePage) SwingUtilities.getAncestorOfClass(ProfilePage.class, root);
            if (p != null) p.reload();
            else load();
        }

        /** 22.12.2026: сторінку гравця можна показати другові в розмові. */
        private void share() {
            ShareCards.share(SwingUtilities.getWindowAncestor(root), "[gcuser:" + nick + "]", nick);
        }

        private JButton button(FunIcon.Kind icon, String text, Runnable action) {
            JButton b = LookUi.secondary(KidUi.iconButton(new JButton(text), icon));
            b.addActionListener(e -> action.run());
            return b;
        }

        /** Кнопки по дві в рядку, а у вузькій панелі по одній: інакше написи обрізаються. */
        private MigLayout buttonGrid() {
            return w < NARROW ? Mig.of("insets 0, wrap 1, gap 8 8, fillx", "[0:0:,grow,fill]", "[36!]")
                    : Mig.of("insets 0, wrap 2, gap 8 8, fillx", "[0:0:,grow,fill,sg b][0:0:,grow,fill,sg b]", "[36!]");
        }

        /** 23.12.2026: «Значки»: здобуті, решта з поступом і вибір двох. */
        private void awards() {
            AwardsWindow.open(host.window(), () -> {
                Community.Card c = Community.cardNow(nick);
                if (c != null) fill(c);
            });
        }

        /** Своя сторінка: «Змінити профіль» і «Мій акаунт» замість кнопок для іншого гравця. */
        private JPanel ownButtons() {
            JPanel bs = new JPanel(buttonGrid());
            bs.setOpaque(false);
            JButton edit = LookUi.primary(KidUi.iconButton(new JButton(tr("community.profile.edit")), FunIcon.Kind.PENCIL));
            edit.addActionListener(e -> {
                CommunityDock.background(() -> {
                    Community.Card c = Community.cardNow(nick);
                    return c != null ? c : Community.card(nick);
                }, c -> ProfileBadges.edit(host.window(), c, () -> host.open(nick)), CommunityDock::toastError);
            });
            bs.add(edit);
            bs.add(button(FunIcon.Kind.SHIELD, tr("profile.account"), () -> {
                host.close();
                ServerAccountDialog.openMine();
            }));
            final JButton awards = button(FunIcon.Kind.TROPHY, tr("community.awards.title"), this::awards); // 23.12.2026
            bs.add(awards, "span, growx");
            // 22.12.2026: гардероб; сервер його не віддає (магазин закрито) - кнопки немає
            Wardrobe.whenOpen(() -> {
                bs.remove(awards);
                bs.add(awards);
                bs.add(button(FunIcon.Kind.STAR, tr("cos.title"), () -> Wardrobe.open(host.window())));
                bs.add(button(FunIcon.Kind.SHOP, tr("shop.title"), () -> host.shop(null, null)), "span, growx"); // 23.12.2026
                bs.revalidate();
            });
            return bs;
        }

        private JPanel buttons() {
            final CommunityDock.Rel rel = CommunityDock.relation(Friends.state(), nick);
            JPanel bs = new JPanel(buttonGrid());
            bs.setOpaque(false);
            bs.add(friendButton(bs, rel));
            write = button(FunIcon.Kind.MAIL, tr("community.card.write"), () -> {
                host.close();
                CommunityDock.openMail(nick);
            });
            mayWrite(Community.known(nick).badges);
            if (!isMod() && mod == null && ServerAccount.saved() != null) MOD_KNOWN.add(() -> mayWrite(Community.known(nick).badges));
            bs.add(write);
            bs.add(button(FunIcon.Kind.FLAG, tr("community.card.report"), () -> {
                if (!CommunityDock.needLogin()) return;
                String why = CommunityDock.askReason(host.window(), tr("community.report.titlePlayer", nick), null, true);
                if (why == null) return;
                CommunityDock.background(() -> {
                    Community.reportPlayer(nick, why);
                    return null;
                }, r -> Toasts.done(FunIcon.Kind.SHIELD, tr("community.report.sentTitle"), tr("community.report.sent")), CommunityDock::toastError);
            }));
            final boolean ign = Community.isIgnored(nick);
            JButton ignore = button(FunIcon.Kind.EYE, tr(ign ? "community.card.unignore" : "community.card.ignore"), () -> {
                Community.setIgnored(nick, !ign);
                host.close();
            });
            ignore.setToolTipText(tr("community.card.ignoreTip"));
            bs.add(ignore);
            JButton share = button(FunIcon.Kind.SEND, tr("community.share.item"), this::share);
            if (!isMod()) {
                bs.add(share, "span");
                return bs;
            }
            // 22.12.2026 (гаммер: «Кнопки "Модератор" на сторінках гравців виведи в якісь окремі менюшки, на три крапки
            // якісь, бо дуже заважають»): усі дії модератора в меню поруч з «Поділитись»
            bs.add(share, "span, split 2, growx");
            final DockUi.Round[] dots = new DockUi.Round[1];
            dots[0] = new DockUi.Round(new DockUi.Dots3(), 36, null, tr("community.mod.section"), null, () -> modMenu(dots[0]));
            bs.add(dots[0], "growx 0, w 36!");
            return bs;
        }

        /**
         * Дружба однією кнопкою: додати, прийняти, скасувати заявку, видалити. 24.12.2026 (тікет #641: «як видалити
         * друга? просто я взагалі случайно відправив»): раніше на сторінці друга тут була сіра «Ви друзі», а видалити
         * можна було лише правою кнопкою миші у списку.
         */
        private JButton friendButton(final JPanel bs, final CommunityDock.Rel rel) {
            final boolean mine = rel == CommunityDock.Rel.FRIEND, sent = rel == CommunityDock.Rel.SENT;
            JButton raw = KidUi.iconButton(new JButton(mine ? tr("friends.remove") : sent ? tr("community.card.cancel") : friendLabel(rel)), mine ? FunIcon.Kind.TRASH : FunIcon.Kind.FRIENDS);
            final JButton b = mine || sent ? LookUi.secondary(raw) : LookUi.primary(raw);
            b.setEnabled(rel != CommunityDock.Rel.SELF);
            b.addActionListener(e -> {
                if (!CommunityDock.needLogin() || mine && !PeopleView.sureRemove(host.window(), nick)) return;
                b.setEnabled(false);
                final CommunityDock.Rel next = mine || sent ? CommunityDock.Rel.NONE : rel == CommunityDock.Rel.INCOMING ? CommunityDock.Rel.FRIEND : CommunityDock.Rel.SENT;
                CommunityDock.background(() -> mine ? Friends.act("remove", "nick", nick) : sent ? Friends.act("cancel", "nick", nick)
                                : rel == CommunityDock.Rel.INCOMING ? Friends.act("answer", "nick", nick, "accept", "1") : Friends.act("add", "nick", nick),
                        r -> {
                            bs.remove(b);
                            bs.add(friendButton(bs, next), "", 0);
                            bs.revalidate();
                            bs.repaint();
                            Friends.refreshNow();
                        },
                        ex -> {
                            b.setEnabled(true);
                            CommunityDock.toastError(ex);
                        });
            });
            return b;
        }

        /** Дії модератора: мут і бан, його сторінка, значок тестера, зняти мут, прибрати статус і соцмережі. */
        private void modMenu(JComponent at) {
            JPopupMenu m = DockUi.menu();
            // 21.12.2026 (гаммер: «можливість мютити на тиждень і назавжди»): вікно вибору мут чи бан на годину, добу,
            // тиждень або назавжди з причиною
            DockUi.item(m, FunIcon.Kind.MIC, tr("community.mod.punishMenu", nick), () -> ModTools.punish(host.window(), nick, this::load));
            // 22.12.2026 (гаммер: «чому я можу натиснути "розмютити" того хто замючений не був?»)
            if (isMuted) DockUi.item(m, FunIcon.Kind.CHECK, tr("community.mod.unpunish"), () -> mute(0, "community.mod.unmuted"));
            DockUi.item(m, FunIcon.Kind.SHIELD, tr("community.modpage.title"), () -> ModPage.open(host.window(), nick));
            DockUi.separator(m);
            DockUi.item(m, FunIcon.Kind.WRENCH, tr(isTester ? "community.mod.untester" : "community.mod.tester"), () -> CommunityDock.background(() -> {
                Community.modTester(nick, !isTester);
                return null;
            }, r -> load(), CommunityDock::toastError));
            DockUi.separator(m);
            if (hasAbout) DockUi.item(m, FunIcon.Kind.TRASH, tr("community.mod.clearAbout"), () -> CommunityDock.background(() -> {
                Community.modClearAbout(nick);
                return null;
            }, r -> load(), CommunityDock::toastError));
            DockUi.item(m, FunIcon.Kind.TRASH, tr("community.mod.clearSoc"), () -> CommunityDock.background(() -> {
                Community.modClearSoc(nick);
                return null;
            }, r -> {
                Toasts.done(FunIcon.Kind.SHIELD, tr("community.mod.mutedTitle"), tr("community.mod.socCleared", nick));
                loadPage();
            }, CommunityDock::toastError));
            DockUi.item(m, FunIcon.Kind.TRASH, tr("community.mod.clearBio"), () -> CommunityDock.background(() -> {
                Community.modClearBio(nick);
                return null;
            }, r -> {
                Toasts.done(FunIcon.Kind.SHIELD, tr("community.mod.mutedTitle"), tr("community.mod.bioCleared", nick));
                loadPage();
            }, CommunityDock::toastError));
            DockUi.showInside(m, at, 0, at.getHeight() + 2);
        }

        private void mute(int minutes, String done) {
            CommunityDock.background(() -> {
                Community.modMute(nick, minutes);
                return null;
            }, r -> {
                Toasts.done(FunIcon.Kind.SHIELD, tr("community.mod.mutedTitle"), tr(done, nick));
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
