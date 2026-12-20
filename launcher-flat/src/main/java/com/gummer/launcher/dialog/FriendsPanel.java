package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Friends.Friend;
import com.gummer.launcher.account.Friends.Invite;
import com.gummer.launcher.account.Friends.Request;
import com.gummer.launcher.account.Friends.State;
import com.gummer.launcher.account.ServerAccount.AccountException;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.FriendPlay;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.SwingHelper;
import lombok.extern.java.Log;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.11.2026: вкладки «Друзі» і «Заявки в друзі» у вікні «Акаунт ГК» ({@link ServerAccountDialog}).
 *
 * <p>«Друзі»: поле ніку і «Додати друга», список з кружечком (зелений: лаунчер друга відкритий, сірий: закритий),
 * «Видалити з друзів». «Заявки в друзі»: вхідні («Прийняти», «Відхилити») і свої без відповіді («Скасувати»).
 * Дані: {@link Friends} (оновлення раз на 45 с і одразу після кожної дії).</p>
 *
 * <p>Етап 2 (29.11.2026): у рядку друга «Запросити в гру» (вибір своєї збірки), вкладка «Куди мене покликали»:
 * вхідні запрошення («Прийняти», «Відхилити»), відкриті світи друзів з адресою, свої запрошення («Скасувати»).</p>
 *
 * <p>29.11.2026, редизайн «для дітей» (власник: «редизайни все де "аккаунт ГК"»): картки з круглим аватаром і
 * кружечком онлайну, картка «Знайди друга за ніком», фільтр «Усі» / «У лаунчері», великі кольорові кнопки з
 * іконками, порожні розділи з великою картинкою. Логіка та сама.</p>
 */
@Log
final class FriendsPanel extends JPanel {

    static final Color GREEN = new Color(0x3C, 0xB0, 0x43);
    static final Color RED = new Color(0xD9, 0x53, 0x4F);
    private static final Color ERROR = new Color(0xE0, 0x6C, 0x5B);

    enum Mode { FRIENDS, REQUESTS, INVITES }

    private final Mode mode;
    private final Launcher launcher;
    private final JPanel list = new JPanel(new MigLayout("insets 0 0 4 0, wrap 1, fillx, gapy 8", "[0:0:,grow,fill]", ""));
    private final JLabel status = com.gummer.launcher.look.Loading.autoDots(new JLabel(" ")); // 14.12.2026 (гаммер: «три крапочки ... всюди, де це треба»): «...» у тексті стає крапками, що біжать
    private final JTextField nick = AccountUi.field(new JTextField(16), tr("friends.nickHint"));
    private final JButton add = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.add"))), FunIcon.Kind.FRIENDS);
    private final JToggleButton chipAll = chip(), chipOnline = chip();
    /** 29.11.2026: «Хочу грати». */
    private final JButton want = KidUi.iconButton(LookUi.secondary(new JButton(tr("friends.want.on"))), FunIcon.Kind.PARTY);
    /** 14.12.2026: «Мій світ: усі друзі / обрані (N) / ніхто», відкриває вікно приватності. */
    private final JButton privacy = KidUi.iconButton(LookUi.secondary(new JButton(" ")), FunIcon.Kind.SHIELD);
    private final JPanel bar = new JPanel(new MigLayout("insets 0, gap 6 6, fillx, hidemode 3", "", ""));
    private int barRows = -1;
    private JComponent intro;
    private boolean onlineOnly;
    /** 29.11.2026: «Написати» в рядку друга відкриває вкладку «Повідомлення» з ним (null: кнопки немає). */
    private Consumer<String> onMessage;
    private final Runnable listener = () -> SwingUtilities.invokeLater(() -> rebuild(false));

    /** @param onClose null: без своєї кнопки «Закрити» (вікно акаунта має одну спільну внизу) */
    FriendsPanel(Mode mode, Launcher launcher, Runnable onClose) {
        super(new MigLayout("insets 4 20 12 20, wrap 1, fillx, gap 0 10", "[0:0:,grow,fill]", ""));
        setOpaque(false);
        this.mode = mode;
        this.launcher = launcher;
        if (mode == Mode.INVITES) add(note(FunIcon.Kind.GLOBE, tr("friends.relayNote")), "wmin 0");
        if (mode == Mode.FRIENDS) {
            // 14.12.2026 (тестер Vemchik: «зменшити вікно "знайти друга" і збільшити список друзів»): пошук одним рядком,
            // пояснення в підказці (повністю лише коли друзів ще немає), приватність світу за кнопкою зі станом
            JPanel find = new JPanel(new MigLayout("insets 0, wrap 1, gap 0 6, fillx, hidemode 3", "[0:0:,grow,fill]", ""));
            find.setOpaque(false);
            nick.setToolTipText(html(tr("friends.intro"), 340));
            add.setToolTipText(nick.getToolTipText());
            find.add(nick, "h 36!, split 2, growx, wmin 0"); // текст нижче в тій самій колонці: зі span він стискав поле до нуля
            find.add(add, "h 36!, growx 0, gapleft 8");
            status.setFont(status.getFont().deriveFont(Font.BOLD, 12.5f));
            find.add(status, "wmin 0");
            status.setVisible(false);
            intro = KidUi.text(tr("friends.intro"), 12.5f, true);
            intro.setVisible(false);
            find.add(intro, "wmin 0");
            add(find, "wmin 0");
            ButtonGroup g = new ButtonGroup();
            g.add(chipAll);
            g.add(chipOnline);
            chipAll.setSelected(true);
            chipAll.addActionListener(e -> filter(false));
            chipOnline.addActionListener(e -> filter(true));
            com.gummer.launcher.look.GroupKeys.install(g);
            // 29.11.2026: «Хочу грати» (друзі бачать мене вгорі списку годину)
            want.addActionListener(e -> toggleWant());
            privacy.addActionListener(e -> {
                WorldWho.privacyDialog(this);
                paintPrivacy();
            });
            paintPrivacy();
            bar.setOpaque(false);
            bar.addComponentListener(new java.awt.event.ComponentAdapter() {
                @Override
                public void componentResized(java.awt.event.ComponentEvent e) {
                    arrangeBar();
                }
            });
            arrangeBar();
            add(bar, "wmin 0");
            add.addActionListener(e -> doAdd());
            nick.addActionListener(e -> doAdd());
        }
        JScrollPane scroll = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        list.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        // список прокручується всередині: вікно не росте під кожного нового друга
        scroll.setPreferredSize(new Dimension(com.formdev.flatlaf.util.UIScale.scale(300), com.formdev.flatlaf.util.UIScale.scale(120)));
        add(scroll, "grow, pushy");
        if (onClose != null) {
            JButton close = LookUi.secondary(new JButton(tr("serverAccount.close")));
            close.addActionListener(e -> onClose.run());
            add(close, "growx 0, alignx right, gaptop 4");
        }
        rebuild();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        Friends.addListener(listener);
        Friends.refreshNow();
    }

    @Override
    public void removeNotify() {
        Friends.removeListener(listener);
        super.removeNotify();
    }

    /** Відбиток показаного стану (див. {@link #rebuild(boolean)}). */
    private String shownKey;

    void setOnMessage(Consumer<String> onMessage) {
        this.onMessage = onMessage;
        rebuild();
    }

    /** Фільтри, «Хочу грати» і приватність одним рядком, а у вузькому вікні двома. */
    private void arrangeBar() {
        int gap = com.formdev.flatlaf.util.UIScale.scale(6);
        int need = 4 * gap + want.getPreferredSize().width + privacy.getPreferredSize().width
                + (chipAll.isVisible() ? chipAll.getPreferredSize().width + chipOnline.getPreferredSize().width : 0);
        int rows = bar.getWidth() > 0 && need > bar.getWidth() ? 2 : 1;
        if (!chipAll.isVisible()) rows = 0; // друзів ще немає: кнопки ліворуч
        if (rows == barRows) return;
        barRows = rows;
        bar.removeAll();
        if (rows > 0) {
            bar.add(chipAll, "h 30!, split");
            bar.add(chipOnline, rows == 2 ? "h 30!, wrap" : "h 30!");
        }
        bar.add(want, rows == 1 ? "h 30!, gapleft push" : "h 30!, split");
        bar.add(privacy, "h 30!, wmin 0");
        revalidate();
        repaint();
    }

    private void paintPrivacy() {
        boolean none = Friends.worldOnlyChosen() && WorldWho.chosenCount() == 0;
        privacy.setText(none ? tr("friends.privacy.none") : Friends.worldOnlyChosen()
                ? tr("friends.privacy.chosen", WorldWho.chosenCount()) : tr("friends.privacy.all"));
        privacy.setToolTipText(html(tr(none ? "friends.privacy.noneText" : "friends.privacy.tip"), 340));
        arrangeBar();
    }

    private void filter(boolean online) {
        onlineOnly = online;
        rebuild();
    }

    // ------------------------------------------------------------------ список

    private void rebuild() {
        rebuild(true);
    }

    /** @param force false (відповідь сервера): той самий стан, фільтр і помилка не перебудовують список */
    private void rebuild(boolean force) {
        State s = Friends.state();
        StringBuilder key = new StringBuilder(s == null ? "-" : s.key).append('|').append(Friends.lastError()).append('|').append(onlineOnly);
        // запрошення: «Встановити» чи «Грати» залежить ще й від збірок на ПК (список у пам'яті)
        if (s != null && mode == Mode.INVITES) for (Invite i : s.invitesIn) key.append(FriendInvite.installedFor(launcher, i) != null ? '1' : '0');
        if (!force && key.toString().equals(shownKey)) return;
        shownKey = key.toString();
        list.removeAll();
        if (s == null) {
            boolean net = Friends.lastError() != null;
            // 09.12.2026: поки список іде з сервера, смужка завантаження, а не лише напис
            if (net) list.add(AccountUi.empty(FunIcon.Kind.CONFUSED, tr("friends.noNet")));
            else list.add(com.gummer.launcher.look.Loading.busy(tr("friends.loading")), "growx, wmin 0");
        } else if (mode == Mode.REQUESTS) {
            buildRequests(s);
        } else if (mode == Mode.INVITES) {
            buildInvites(s);
        } else {
            buildFriends(s);
        }
        if (s != null && "network".equals(Friends.lastError())) list.add(note(FunIcon.Kind.CONFUSED, tr("friends.noNet")), "gaptop 4, wmin 0");
        list.revalidate();
        list.repaint();
    }

    private void buildFriends(State s) {
        int online = 0;
        for (Friend f : s.friends) if (f.online) online++;
        chipAll.setText(tr("friends.kid.filterAll", s.friends.size()));
        chipOnline.setText(tr("friends.kid.filterOnline", online));
        chipAll.setVisible(!s.friends.isEmpty());
        chipOnline.setVisible(!s.friends.isEmpty());
        intro.setVisible(s.friends.isEmpty());
        // 30.11.2026 (власник: «"Хочу грати" нічого не робить»): текст кнопки ставився лише при друзях, а без друзів сервер
        // вмикав і знімав «Хочу грати», та кнопка цього не показувала
        boolean iWant = s.wantUntil > s.now;
        want.setText(iWant ? tr("friends.want.off", Math.max(1, (s.wantUntil - s.now + 59) / 60)) : tr("friends.want.on"));
        want.setToolTipText(iWant ? tr("friends.want.offTip") : null);
        paintPrivacy();
        if (s.friends.isEmpty()) {
            list.add(AccountUi.empty(FunIcon.Kind.FRIENDS, tr("friends.empty")));
            return;
        }
        int shown = 0;
        // 29.11.2026: хто «Хоче грати», ті вгорі (сервер сортує лише онлайн і нік)
        List<Friend> sorted = new ArrayList<Friend>(s.friends);
        sorted.sort((a, b) -> Boolean.compare(b.wantUntil > s.now, a.wantUntil > s.now));
        for (Friend f : sorted) {
            if (onlineOnly && !f.online) continue;
            shown++;
            JPanel row = cardRow(f.nick);
            row.add(new JLabel(new AccountUi.Avatar(f, 44, f.online, false)), "spany 2, aligny center");
            row.add(LookUi.title(f.nick, 15f), "growx, wmin 0");
            JButton invite;
            if (f.online && f.playing != null && !f.playing.own()) {
                // 29.11.2026: друг на Main чи StalDayZ: зайти туди ж
                invite = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.joinServer"))), FunIcon.Kind.PLAY);
                invite.addActionListener(e -> FriendJoinFlow.joinServer(SwingUtilities.getWindowAncestor(this), launcher, f));
            } else if (f.online && f.playing != null) {
                // друг у своїй збірці: попроситись, він вирішує
                invite = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.joinAsk"))), FunIcon.Kind.HAND);
                invite.addActionListener(e -> FriendJoinFlow.ask(invite, f));
            } else {
                invite = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.invite"))), FunIcon.Kind.SEND);
                invite.addActionListener(e -> doInvite(f.nick));
            }
            JButton remove = AccountUi.iconOnly(FunIcon.Kind.TRASH, tr("friends.remove"));
            remove.addActionListener(e -> doRemove(f.nick));
            if (onMessage != null) {
                JButton write = AccountUi.iconOnly(FunIcon.Kind.CHAT, tr("friends.msg.write"));
                write.addActionListener(e -> onMessage.accept(f.nick));
                row.add(invite, "spany 2, aligny center, h 36!, split 3");
                row.add(write, "aligny center, w 36!, h 36!");
            } else {
                row.add(invite, "spany 2, aligny center, h 36!, split 2");
            }
            row.add(remove, "aligny center, w 36!, h 36!, wrap");
            String sub;
            if (f.world != null) sub = tr("friends.inWorld", f.world.pack.isEmpty() ? f.world.address : f.world.pack);
            else if (f.online && f.playing != null) sub = FriendJoinFlow.playingText(f.playing);
            else if (f.online) sub = tr("friends.online");
            else if (f.seen > 0) sub = tr("friends.offlineAgo", ago(s.now - f.seen));
            else sub = tr("friends.offline");
            // 29.11.2026: «Хоче грати» перед станом
            if (f.wantUntil > s.now) sub = tr("friends.want.badge") + " · " + sub;
            row.add(AccountUi.status(sub, f.online || f.world != null), "growx, wmin 0");
            list.add(row);
        }
        if (shown == 0) list.add(AccountUi.empty(FunIcon.Kind.SUN, tr("friends.kid.filterNone")));
    }

    private void buildRequests(State s) {
        if (s.incoming.isEmpty() && s.outgoing.isEmpty()) {
            list.add(AccountUi.empty(FunIcon.Kind.HAND, tr("friends.requestsEmpty")));
            return;
        }
        if (!s.incoming.isEmpty()) {
            list.add(AccountUi.section(tr("friends.requestsIn"), s.incoming.size()));
            for (Request r : s.incoming) {
                JPanel row = cardRow(r.nick);
                row.add(new JLabel(new AccountUi.Avatar(r.nick, 44, null, false)), "spany 2, aligny center");
                row.add(LookUi.title(r.nick, 15f), "growx, wmin 0");
                JButton yes = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.accept"))), FunIcon.Kind.CHECK);
                JButton no = LookUi.danger(new JButton(tr("friends.decline")));
                yes.addActionListener(e -> act(yes, "answer", "nick", r.nick, "accept", "1"));
                no.addActionListener(e -> act(no, "answer", "nick", r.nick, "accept", "0"));
                row.add(yes, "spany 2, aligny center, h 36!, split 2");
                row.add(no, "aligny center, h 36!, wrap");
                row.add(AccountUi.status(tr("friends.kid.wantsFriend"), false), "growx, wmin 0");
                list.add(row);
            }
        }
        if (!s.outgoing.isEmpty()) {
            list.add(AccountUi.section(tr("friends.requestsOut"), s.outgoing.size()), "gaptop 8");
            for (Request r : s.outgoing) {
                JPanel row = cardRow(r.nick);
                row.add(new JLabel(new AccountUi.Avatar(r.nick, 36, null, true)), "spany 2, aligny center");
                JLabel name = LookUi.title(r.nick, 14f);
                name.setForeground(LookTheme.palette().text2);
                row.add(name, "growx, wmin 0");
                JButton cancel = LookUi.secondary(new JButton(tr("friends.cancel")));
                cancel.addActionListener(e -> act(cancel, "cancel", "nick", r.nick));
                row.add(cancel, "spany 2, aligny center, h 34!, wrap");
                row.add(AccountUi.status(tr("friends.invitePending"), false), "growx, wmin 0");
                list.add(row);
            }
        }
    }

    /** «Куди мене покликали»: запрошення мені, відкриті світи друзів без запрошення, мої запрошення. */
    private void buildInvites(State s) {
        Set<String> covered = new HashSet<String>();
        List<Friend> openWorlds = new ArrayList<Friend>();
        for (Invite i : s.invitesIn) covered.add(i.nick.toLowerCase());
        for (Friend f : s.friends) if (f.world != null && !covered.contains(f.nick.toLowerCase())) openWorlds.add(f);
        if (s.invitesIn.isEmpty() && openWorlds.isEmpty() && s.invitesOut.isEmpty()) {
            list.add(AccountUi.empty(FunIcon.Kind.PARTY, tr("friends.invitesEmpty")));
            return;
        }
        if (!s.invitesIn.isEmpty()) {
            list.add(AccountUi.section(tr("friends.invitesIn"), s.invitesIn.size()));
            for (Invite i : s.invitesIn) {
                JPanel row = row();
                boolean live = i.world != null || i.online;
                row.add(new JLabel(new AccountUi.Avatar(i.nick, 48, live, false)), "spany 2, aligny top");
                JTextArea title = LookUi.body(tr("friends.inviteFrom", i.nick, i.pack), false);
                title.setFont(UIManager.getFont("Label.font").deriveFont(Font.BOLD, 14.5f));
                title.setForeground(LookTheme.palette().text);
                row.add(title, "growx, wmin 0");
                if (!i.accepted()) {
                    JButton yes = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.accept"))), FunIcon.Kind.CHECK);
                    JButton no = LookUi.danger(new JButton(tr("friends.decline")));
                    // прийняти і одразу встановити збірку, якщо файл уже на сервері (етап 3)
                    yes.addActionListener(e -> {
                        yes.setEnabled(false);
                        background(() -> Friends.act("invite_answer", "id", i.id, "accept", "1"), resp -> {
                            if (i.packReady && FriendInvite.installedFor(launcher, i) == null) {
                                FriendInvite.install(SwingUtilities.getWindowAncestor(this), launcher, i);
                            }
                        }, ex -> {
                            yes.setEnabled(true);
                            showError(ex);
                        });
                    });
                    no.addActionListener(e -> act(no, "invite_answer", "id", i.id, "accept", "0"));
                    row.add(yes, "spany 2, aligny center, h 36!, split 2");
                    row.add(no, "aligny center, h 36!, wrap");
                    String info = tr("friends.inviteInfo", gameLine(i.mc, i.loader), hoursLeft(i.expires - s.now));
                    if (i.packReady && i.packSize > 0) info += " " + tr("friends.packSizeLine", FriendInvite.mb(i.packSize));
                    row.add(muted(info), "growx, wmin 0");
                } else {
                    Instance mine = FriendInvite.installedFor(launcher, i);
                    if (mine == null && i.packReady && !i.downloaded) {
                        JButton inst = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.installPack"))), FunIcon.Kind.BOX);
                        inst.addActionListener(e -> FriendInvite.install(SwingUtilities.getWindowAncestor(this), launcher, i));
                        row.add(inst, "spany 2, aligny center, h 38!, wrap");
                        row.add(muted(tr("friends.installHint", FriendInvite.mb(i.packSize))), "growx, wmin 0");
                    } else if (mine == null && i.packReady) {
                        // уже скачано раніше, а збірки нема (видалили): файл міг ще не зникнути, пробуємо ще раз
                        JButton inst = KidUi.iconButton(LookUi.secondary(new JButton(tr("friends.installPack"))), FunIcon.Kind.BOX);
                        inst.addActionListener(e -> FriendInvite.install(SwingUtilities.getWindowAncestor(this), launcher, i));
                        row.add(inst, "spany 2, aligny center, h 36!, wrap");
                        row.add(muted(tr("friends.installAgain", i.nick)), "growx, wmin 0");
                    } else if (mine == null) {
                        row.add(new JLabel(""), "wrap");
                        row.add(muted(tr("friends.packUploading", i.nick)), "growx, wmin 0");
                    } else if (i.world != null) {
                        String address = withPort(i.world.address);
                        JButton join = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.join"))), FunIcon.Kind.PLAY);
                        join.addActionListener(e -> FriendInvite.join(SwingUtilities.getWindowAncestor(this), mine, address));
                        row.add(join, "spany 2, aligny top, h 40!, split 2, flowy, sgx btn");
                        row.add(copyButton(i.world.address), "h 32!, sgx btn, wrap");
                        row.add(muted(tr("friends.inviteWorldOpen", address)), "growx, wmin 0");
                    } else {
                        JButton join = KidUi.iconButton(LookUi.secondary(new JButton(tr("friends.worldClosed"))), FunIcon.Kind.PLAY);
                        join.setEnabled(false);
                        row.add(join, "spany 2, aligny center, h 36!, wrap");
                        row.add(muted(tr("friends.inviteWaiting", i.nick)), "growx, wmin 0");
                    }
                }
                list.add(row);
            }
        }
        if (!openWorlds.isEmpty()) {
            list.add(AccountUi.section(tr("friends.openWorlds"), openWorlds.size()), "gaptop 8");
            for (Friend f : openWorlds) {
                JPanel row = row();
                row.add(new JLabel(new AccountUi.Avatar(f, 44, true, false)), "spany 2, aligny center");
                row.add(LookUi.title(f.nick, 15f), "growx, wmin 0");
                row.add(copyButton(f.world.address), "spany 2, aligny center, h 34!, wrap");
                row.add(AccountUi.status(tr("friends.openWorldLine", f.world.pack.isEmpty() ? "?" : f.world.pack, withPort(f.world.address)), true), "growx, wmin 0");
                list.add(row);
            }
        }
        if (!s.invitesOut.isEmpty()) {
            list.add(AccountUi.section(tr("friends.invitesOut"), s.invitesOut.size()), "gaptop 8");
            for (Invite i : s.invitesOut) {
                JPanel row = row();
                row.add(new JLabel(new AccountUi.Avatar(i.nick, 36, null, true)), "spany 2, aligny center");
                JTextArea t = LookUi.body(tr("friends.inviteTo", i.nick, i.pack), false);
                t.setFont(t.getFont().deriveFont(Font.BOLD, 13.5f));
                row.add(t, "growx, wmin 0");
                JButton cancel = LookUi.secondary(new JButton(tr("friends.cancel")));
                cancel.addActionListener(e -> act(cancel, "invite_cancel", "id", i.id));
                row.add(cancel, "spany 2, aligny center, h 34!, wrap");
                String st = "declined".equals(i.state) ? "friends.inviteDeclined"
                        : !i.packReady ? "friends.inviteOutNoPack"
                        : i.downloaded ? "friends.inviteOutTaken"
                        : "accepted".equals(i.state) ? "friends.inviteAccepted" : "friends.invitePending";
                boolean good = "friends.inviteOutTaken".equals(st) || "friends.inviteAccepted".equals(st);
                if (st.equals("friends.inviteOutNoPack")) row.add(muted(tr(st)), "growx, wmin 0");
                else row.add(AccountUi.status(tr(st), good), "growx, wmin 0");
                list.add(row);
            }
        }
    }

    /** Адреса з портом 25565: ретранслятор e4mc слухає лише його (власник 29.11: «встав її - з портом 25565»). */
    static String withPort(String address) {
        return address.matches(".*:\\d+$") ? address : address + ":25565";
    }

    private JButton copyButton(String raw) {
        String address = withPort(raw);
        JButton b = KidUi.iconButton(LookUi.secondary(new JButton(tr("friends.copyAddress"))), FunIcon.Kind.COPY);
        b.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(address), null);
            b.setText(tr("friends.copied"));
        });
        return b;
    }

    private static String gameLine(String mc, String loader) {
        String l = loader == null || loader.isEmpty() ? "" : " " + Character.toUpperCase(loader.charAt(0)) + loader.substring(1);
        return "Minecraft " + (mc == null || mc.isEmpty() ? "?" : mc) + l;
    }

    private static String hoursLeft(long sec) {
        return String.valueOf(Math.max(1, (sec + 3599) / 3600));
    }

    // ------------------------------------------------------------------ дії

    /** Збірки, в які можна покликати: свої з завантажувачем модів, встановлені (як «Гра з другом»). */
    private List<Instance> invitable() {
        List<Instance> out = new ArrayList<Instance>();
        if (launcher == null) return out;
        com.skcraft.launcher.InstanceList all = launcher.getInstances();
        for (int k = 0; k < all.size(); k++) {
            Instance in = all.get(k);
            if (in.isInstalled() && FriendPlay.availability(in) == FriendPlay.Availability.OK) out.add(in);
        }
        return out;
    }

    private void doInvite(String who) {
        List<Instance> packs = invitable();
        if (packs.isEmpty()) {
            JOptionPane.showMessageDialog(this, tr("friends.inviteNoPacks"), tr("friends.invite"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JComboBox<Instance> box = new JComboBox<Instance>(packs.toArray(new Instance[0]));
        box.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean focus) {
                Instance in = (Instance) v;
                String[] ld = in == null ? null : ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
                String text = in == null ? "" : in.getTitle() + "   (" + gameLine(ModrinthBrowse.gameVersionOf(in), ld == null || ld.length == 0 ? "" : ld[0]) + ")";
                return super.getListCellRendererComponent(l, text, i, sel, focus);
            }
        });
        JPanel p = new JPanel(new MigLayout("insets 0, wrap 1, fillx", "[420:420:,grow,fill]", ""));
        p.add(new JLabel(html(tr("friends.inviteAsk", who))));
        p.add(box, "gaptop 6");
        p.add(wrapText(tr("friends.inviteHow")), "gaptop 10");
        p.add(muted(tr("friends.relayNote")), "gaptop 6");
        Object[] options = {tr("friends.inviteSend"), tr("friends.cancel")};
        // 30.11.2026 (власник: «тисну "запросити в гру" ... нічого не стається»): без freeze JOptionPane падав з NPE
        // «xTotal is null» (FlatLaf + MigLayout з текстом, що переноситься, як 18.11), і вікно не з'являлось
        LookUi.freeze(p);
        int r = JOptionPane.showOptionDialog(this, p, tr("friends.invite"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        Instance in = (Instance) box.getSelectedItem();
        if (r != 0 || in == null) return;
        FriendInvite.send(SwingUtilities.getWindowAncestor(this), launcher, in, who, null);
    }

    /** 29.11.2026: «Хочу грати» на годину або зняти. */
    private void toggleWant() {
        State s = Friends.state();
        boolean on = s == null || s.wantUntil <= s.now;
        want.setEnabled(false);
        background(() -> Friends.act("want", "minutes", on ? "60" : "0", "where", ""), resp -> want.setEnabled(true), ex -> {
            want.setEnabled(true);
            showError(ex);
        });
    }

    private void doAdd() {
        String n = nick.getText().trim();
        if (n.isEmpty()) {
            nick.requestFocusInWindow();
            return;
        }
        add.setEnabled(false);
        status.setVisible(true);
        status.setForeground(LookTheme.palette().text2);
        status.setText(tr("friends.adding"));
        background(() -> Friends.act("add", "nick", n), resp -> {
            add.setEnabled(true);
            nick.setText("");
            String who = resp.path("nick").asText(n);
            status.setForeground(AccountUi.ONLINE);
            status.setText(html("friends".equals(resp.path("result").asText()) ? tr("friends.nowFriends", who) : tr("friends.sent", who)));
        }, ex -> {
            add.setEnabled(true);
            status.setForeground(ERROR);
            status.setText(html(errorText(ex)));
        });
    }

    private void doRemove(String who) {
        int r = JOptionPane.showConfirmDialog(this, tr("friends.removeAsk", who), tr("friends.remove"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        background(() -> Friends.act("remove", "nick", who), resp -> { }, this::showError);
    }

    private void act(JButton b, String action, String... kv) {
        b.setEnabled(false);
        background(() -> Friends.act(action, kv), resp -> { }, ex -> {
            b.setEnabled(true);
            showError(ex);
        });
    }

    private void showError(Throwable ex) {
        JOptionPane.showMessageDialog(this, errorText(ex), tr("friends.tab"), JOptionPane.WARNING_MESSAGE);
    }

    static String errorText(Throwable ex) {
        if (ex instanceof AccountException) return ((AccountException) ex).text();
        log.log(Level.WARNING, "Friends request failed", ex);
        return tr("serverAccount.error.unknown", ex.getClass().getSimpleName());
    }

    private static <T> void background(Callable<T> work, Consumer<T> ok, Consumer<Throwable> err) {
        Thread t = new Thread(() -> {
            try {
                T r = work.call();
                SwingUtilities.invokeLater(() -> ok.accept(r));
            } catch (Throwable e) {
                SwingUtilities.invokeLater(() -> err.accept(e));
            }
        }, "friends-action");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ дрібниці

    static String ago(long sec) {
        if (sec < 60) return tr("friends.agoNow");
        if (sec < 3600) return tr("friends.agoMin", sec / 60);
        if (sec < 86400) return tr("friends.agoHour", sec / 3600);
        return tr("friends.agoDay", sec / 86400);
    }

    static JButton green(JButton b) {
        b.setBackground(GREEN);
        b.setForeground(Color.WHITE);
        return b;
    }

    /** Картка рядка: аватар, нік і статус, кнопки праворуч. */
    private static JPanel row() {
        return LookUi.card("insets 10 12 10 12, gap 12 2, fillx", "[][0:0:,grow,fill][]", "");
    }

    /**
     * 20.12.2026 (гаммер: «щоб зі списку друзів можна було так само клацнути на друга та побачити його картку, як якщо
     * клікнути на гравця в списку "онлайн"»): клік по рядку (аватар, нік, стан) відкриває картку гравця. Кнопки рядка
     * мають свої слухачі миші, тож натискання на них сюди не доходить.
     */
    private JPanel cardRow(final String who) {
        final JPanel row = row();
        row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        final java.awt.event.MouseAdapter click = new java.awt.event.MouseAdapter() {
            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                Component c = e.getComponent();
                if (SwingUtilities.isLeftMouseButton(e) && c.contains(e.getPoint())) {
                    PlayerCard.open(SwingUtilities.getWindowAncestor(FriendsPanel.this), who);
                }
            }
        };
        row.addMouseListener(click);
        // написи з підказкою (стан, «Хоче грати») ловлять мишу самі: їм той самий клік, кнопкам ні
        row.addContainerListener(new java.awt.event.ContainerAdapter() {
            @Override
            public void componentAdded(java.awt.event.ContainerEvent e) {
                Component c = e.getChild();
                if (c instanceof AbstractButton) return;
                c.addMouseListener(click);
                c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            }
        });
        return row;
    }

    /** Фільтр-«таблетка» над списком друзів. */
    private static JToggleButton chip() {
        JToggleButton b = new JToggleButton(" ");
        LookTheme.Palette pal = LookTheme.palette();
        b.putClientProperty("FlatLaf.style", "arc: 999; font: bold -1; margin: 4,14,4,14; selectedBackground: " + LookUi.hex(pal.accent)
                + "; selectedForeground: #FFFFFF; background: " + LookUi.hex(pal.surface2) + "; hoverBackground: "
                + LookUi.hex(pal.surface3) + "; borderWidth: 0; focusWidth: 0");
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    /** Порада з іконкою над списком (ретранслятор, немає зв'язку). */
    static JPanel note(FunIcon.Kind icon, String text) {
        JPanel r = LookUi.card("insets 8 12 8 12, gap 10 0, fillx", "[][0:0:,grow,fill]", "[top]");
        r.add(FunIcon.label(icon, 24));
        r.add(KidUi.text(text, 12.5f, true), "growx, wmin 0, gaptop 2");
        return r;
    }

    /** Підказка з переносом на ширині {@code width}. */
    private static String html(String s, int width) {
        return "<html><body style='width:" + width + "px'>" + SwingHelper.htmlEscape(s) + "</body></html>";
    }

    private static String html(String s) {
        return "<html>" + SwingHelper.htmlEscape(s) + "</html>";
    }

    /** Сірий текст, що переноситься (довгі назви збірок і адреси не обрізаються). */
    private static JTextArea muted(String text) {
        return KidUi.text(text, 12.5f, true);
    }

    private static JTextArea wrapText(String text) {
        JTextArea a = new JTextArea(text);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setEditable(false);
        a.setFocusable(false);
        a.setOpaque(false);
        a.setBorder(null);
        a.setFont(UIManager.getFont("Label.font"));
        a.setForeground(UIManager.getColor("Label.foreground"));
        return a;
    }

    /** Кружечок онлайну. */
    static final class Dot implements Icon {
        private final Color color;

        Dot(Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int d = getIconWidth();
            com.gummer.launcher.look.Edge.pill(g2, x, y, d, d, d, color, color.darker());
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return com.formdev.flatlaf.util.UIScale.scale(12);
        }

        @Override
        public int getIconHeight() {
            return getIconWidth();
        }
    }
}
