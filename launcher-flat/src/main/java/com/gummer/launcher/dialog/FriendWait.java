/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.PlayLink;
import com.gummer.launcher.account.Friends.Friend;
import com.gummer.launcher.account.Friends.Invite;
import com.gummer.launcher.account.Friends.JoinAsk;
import com.gummer.launcher.account.Friends.State;
import com.gummer.launcher.account.Friends.World;
import com.gummer.launcher.dialog.WaitWindow.Row;
import com.gummer.launcher.lan.HostWatch;
import com.gummer.launcher.util.Uninstall;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

import static com.gummer.launcher.dialog.WaitWindow.State.*;
import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 30.11.2026 (власник: «Робимо і застосовуємо до шаблонів»): лаунчер сам веде гравця через очікування друга, вікном
 * з індикаторами ({@link WaitWindow}) замість одного тексту, який треба запам'ятати:
 * <ul>
 * <li><b>{@link #afterInstall}</b>: збірку від друга встановлено; друг у мережі; друг відкрив світ, і гра сама
 *     запускається через 5 с (можна скасувати).</li>
 * <li><b>{@link #asked}</b>: «Попроситись в гру»: прохання надіслано; друг пустив чи ні; світ відкрито (гру запускає
 *     {@link FriendNotices}) чи друг надсилає збірку.</li>
 * <li><b>{@link #host}</b>: хост у «Грі з другом»: гра запущена; світ відкрито для мережі; адреса від ретранслятора з
 *     кнопкою «Копіювати»; друг підключається; друг зайшов.</li>
 * </ul>
 * Поки вікно друзів відкрите, стан друзів оновлюється раз на 5 с ({@link Friends#fastFor}), а не раз на 45.
 */
@Log
final class FriendWait {

    /** Друзі (нік у нижньому регістрі), за якими зараз стежить вікно: картки про них {@link FriendNotices} не дублює. */
    private static final Set<String> WATCHING = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final int AUTO_JOIN_SEC = 5;
    private static final long FAST_MS = 3 * 60_000L;
    /** Скільки друг має грати без відкритого світу, щоб підказати, як його відкрити. */
    private static final long NOT_SHARED_MS = 5 * 60_000L;

    private FriendWait() {
    }

    static boolean watching(String nick) {
        return nick != null && WATCHING.contains(nick.toLowerCase(Locale.ROOT));
    }

    // ------------------------------------------------------------------ збірку від друга встановлено

    /**
     * Замість вікна «Готово! Збірка вже стоїть ...»: чекаємо, поки друг відкриє світ, і заходимо.
     *
     * @param extra додатковий рядок (скільки файлів прибрано перевіркою) або порожньо
     */
    static void afterInstall(Window owner, Launcher launcher, Invite inv, String instanceName, String extra) {
        afterInstall(owner, launcher, inv, instanceName, extra, null);
    }

    /** {@code link}: гість за посиланням «Гра з другом»: світ видно з нього, а не зі списку друзів, акаунт не потрібен. */
    static void afterInstall(Window owner, Launcher launcher, Invite inv, String instanceName, String extra, final PlayLink.Info link) {
        final String nick = inv.nick;
        final WaitWindow w = new WaitWindow(owner, FunIcon.Kind.PARTY, tr("wait.pack.title"), tr("wait.pack.sub", nick));
        w.row(tr("wait.pack.installed", inv.pack), DONE);
        final Row online = w.row(tr("wait.friend.online", nick), TODO);
        final Row world = w.row(tr("wait.world.wait", nick), TODO);
        if (!extra.isEmpty()) w.note(extra.trim());
        final JButton remind = link != null ? null : WaitWindow.button(tr("wait.remind"), FunIcon.Kind.CHAT, false, () -> { });
        final JButton join = WaitWindow.button(tr("wait.join", nick), FunIcon.Kind.PLAY, true, () -> { });
        final JButton close = WaitWindow.button(tr("friend.close"), null, false, w::close);
        join.setEnabled(false);
        // ширина під найдовший текст кнопки («Заходимо через 5 с»), інакше відлік обрізається трикрапкою
        join.setText(tr("wait.joinIn", AUTO_JOIN_SEC));
        int wide = join.getPreferredSize().width;
        join.setText(tr("wait.startIn", AUTO_JOIN_SEC));
        wide = Math.max(wide, join.getPreferredSize().width);
        join.setText(tr("wait.join", nick));
        join.setPreferredSize(new Dimension(Math.max(wide, join.getPreferredSize().width) + 8, join.getPreferredSize().height));
        final World[] open = {null};
        final boolean[] stayed = {false}; // «Не заходити»: заздалегідь гру вже не пропонуємо
        final int[] left = {-1};
        final Timer count = new Timer(1000, null);
        final Runnable doJoin = () -> {
            count.stop();
            World at = open[0];
            Instance mine = find(launcher, instanceName);
            if (at == null || mine == null) return;
            if (Uninstall.RUNNING_GAMES.get() > 0) {
                w.note(tr("wait.closeGame"));
                return;
            }
            FriendInvite.join(w.dialog, mine, FriendsPanel.withPort(at.address));
        };
        // 27.12.2026: друг уже запускає цю збірку, а світу ще немає: гра вантажиться тим часом і зайде, щойно він відкриється
        final Runnable start = () -> {
            count.stop();
            Instance mine = find(launcher, instanceName);
            if (mine != null && FriendNotices.early(mine, nick, false, link == null || PlayLink.now(link.id) == null ? link : PlayLink.now(link.id))) {
                w.close();
                return;
            }
            stayed[0] = true; // не вийшло (інша гра вже йде): чекаємо світ, як раніше
            join.setText(tr("wait.join", nick));
            join.setEnabled(false);
            w.note(null);
            w.buttons(close, join);
        };
        count.addActionListener(e -> {
            if (--left[0] <= 0) (open[0] != null ? doJoin : start).run();
            else join.setText(tr(open[0] != null ? "wait.joinIn" : "wait.startIn", left[0]));
        });
        join.addActionListener(e -> (open[0] != null ? doJoin : start).run());
        if (remind != null) remind.addActionListener(e -> remind(w, remind, nick, tr("wait.remindPack", inv.pack)));
        final JButton stay = WaitWindow.button(tr("wait.dontJoin"), null, false, () -> {
            count.stop();
            stayed[0] = true;
            join.setText(tr("wait.join", nick));
            join.setEnabled(open[0] != null);
            w.note(null);
            w.buttons(close, join);
        });
        w.buttons(remind, close, join);
        final long[] playing = {0};

        Runnable update = () -> {
            if (!w.isOpen()) return;
            State s = Friends.state();
            final PlayLink.Info l = link == null ? null : PlayLink.now(link.id);
            if (link == null ? s == null : l == null) return;
            Friend f = link != null ? null : friend(s, nick);
            World now = l == null ? null : l.world;
            if (link == null) for (Invite i : s.invitesIn) if (i.id.equals(inv.id) && i.world != null) now = i.world;
            if (now == null && f != null) now = f.world;
            boolean on = f != null && f.online || l != null && l.online || now != null;
            online.set(on ? DONE : WAIT, tr(on ? "wait.friend.onlineYes" : "wait.friend.online", nick));
            if (now != null && open[0] == null) {
                open[0] = now;
                world.set(DONE, tr("wait.world.open", nick));
                join.setEnabled(true);
                w.attention();
                w.note(null);
                if (Uninstall.RUNNING_GAMES.get() > 0) {
                    w.note(tr("wait.closeGame"));
                    w.buttons(close, join);
                } else if (stayed[0]) { // «Не заходити» вже натиснуто: лише кнопка, без відліку
                    join.setText(tr("wait.join", nick));
                    w.buttons(close, join);
                } else {
                    left[0] = AUTO_JOIN_SEC;
                    join.setText(tr("wait.joinIn", left[0]));
                    w.buttons(stay, join);
                    count.start();
                }
            } else if (now == null && open[0] != null) {
                // друг закрив світ, поки ми чекали відліку
                open[0] = null;
                count.stop();
                join.setEnabled(false);
                join.setText(tr("wait.join", nick));
                world.set(on ? WAIT : TODO, tr("wait.world.closed", nick));
                w.buttons(remind, close, join);
            } else if (now == null) {
                world.set(on ? WAIT : TODO, tr("wait.world.wait", nick));
                boolean starts = l != null ? l.game : f != null && f.playing != null && f.playing.own() && f.playing.title.equalsIgnoreCase(inv.pack);
                if (starts && !stayed[0] && !count.isRunning() && Uninstall.RUNNING_GAMES.get() == 0) {
                    left[0] = AUTO_JOIN_SEC;
                    join.setText(tr("wait.startIn", left[0]));
                    join.setEnabled(true);
                    w.note(tr("wait.early", nick));
                    w.buttons(stay, join);
                    w.attention();
                    count.start();
                } else if (!starts && count.isRunning()) { // друг закрив гру, поки йшов відлік
                    count.stop();
                    join.setText(tr("wait.join", nick));
                    join.setEnabled(false);
                    w.note(null);
                    w.buttons(remind, close, join);
                }
                // 24.12.2026 (тікет #620): друг 20 хв грав у своєму світі, не відкритому для друзів, а гість бачив лише «ще
                // не відкрив світ» і чекав. Гра з модами завантажується кілька хвилин, тому підказка не одразу
                if (l != null && l.other) w.note(tr("playLink.other", nick));
                if (l != null ? !l.game : f == null || f.playing == null || !f.playing.own()) playing[0] = 0;
                else if (playing[0] == 0) playing[0] = System.currentTimeMillis();
                else if (System.currentTimeMillis() - playing[0] > NOT_SHARED_MS) w.note(tr("wait.world.notShared", nick));
            }
        };
        if (link == null) watch(w, nick, update);
        else follow(w, link, update);
        final Timer again = new Timer(20_000, e -> update.run()); // стан друга може не мінятись, а час іде
        again.start();
        w.onClose(() -> {
            count.stop();
            again.stop();
        });
        w.show();
    }

    // ------------------------------------------------------------------ «Попроситись в гру»

    /** Прохання надіслано ({@code id} з відповіді сервера, може бути порожнім): чекаємо відповіді друга. */
    static void asked(Window owner, Friend f, boolean have, String id) {
        final String nick = f.nick;
        final WaitWindow w = new WaitWindow(owner, FunIcon.Kind.HAND, tr("wait.ask.title", nick), tr("wait.ask.sub", nick));
        w.row(tr("wait.ask.sent", nick), DONE);
        final Row answer = w.row(tr("wait.ask.wait", nick), WAIT);
        final Row next = w.row(tr(have ? "wait.ask.world" : "wait.ask.pack", nick), TODO);
        final JButton close = WaitWindow.button(tr("friend.close"), null, false, w::close);
        final String[] ask = {id == null ? "" : id};
        final JButton cancel = WaitWindow.button(tr("wait.ask.cancel"), null, false, () -> { });
        cancel.addActionListener(e -> {
            cancel.setEnabled(false);
            String askId = ask[0];
            background(() -> {
                if (!askId.isEmpty()) Friends.act("join_cancel", "id", askId);
                return null;
            }, ok -> w.close(), err -> {
                cancel.setEnabled(true);
                w.note(FriendsPanel.errorText(err));
            });
        });
        w.buttons(cancel, close);
        final boolean[] done = {false}, early = {false};
        final long[] since = {0};
        final JButton[] install = {null};

        Runnable update = () -> {
            if (!w.isOpen() || done[0]) return;
            State s = Friends.state();
            if (s == null) return;
            JoinAsk mine = null;
            for (JoinAsk a : s.joinOut) {
                if (!ask[0].isEmpty() ? a.id.equals(ask[0]) : a.nick.equalsIgnoreCase(nick) && (mine == null || a.created > mine.created)) mine = a;
            }
            if (mine == null) return;
            ask[0] = mine.id;
            if ("pending".equals(mine.state)) return;
            if ("no".equals(mine.state) || "expired".equals(mine.state) || "cancel".equals(mine.state) || "setup".equals(mine.state)) {
                done[0] = true;
                // 08.12.2026: «setup»: друг пішов переводити збірку на гру через інтернет, можна попроситись знову
                answer.set(FAIL, tr("no".equals(mine.state) ? "wait.ask.no" : "setup".equals(mine.state) ? "wait.ask.setup" : "wait.ask.late", nick));
                next.hide(true);
                w.buttons(close);
                return;
            }
            // «ok»: друг пустив
            answer.set(DONE, tr("wait.ask.ok", nick));
            // 08.12.2026 (тікети #308, #309): збірка друга лише для гри поруч. Інша мережа (чи невідомо): адреси в
            // інтернеті не буде, причина одразу. Та сама мережа: FriendNotices запускає гру, вхід через «Мережева гра»
            // Збірки ще немає, а мережа та сама: збірка їде як завжди, далі вхід так само через «Мережева гра»
            if (Boolean.TRUE.equals(mine.hostLan) && !(Boolean.TRUE.equals(mine.sameNet) && !have)) {
                done[0] = true;
                if (Boolean.TRUE.equals(mine.sameNet)) {
                    next.set(DONE, tr("wait.ask.lanGo", nick));
                } else {
                    next.set(FAIL, tr(Boolean.FALSE.equals(mine.sameNet) ? "wait.ask.farLan" : "wait.ask.noWorld", nick));
                }
                w.buttons(close);
                return;
            }
            Friend fr = friend(s, nick);
            if (have) {
                if (FriendNotices.early(nick) && !early[0]) {
                    early[0] = true;
                    since[0] = System.currentTimeMillis();
                }
                if (fr != null && fr.world != null) {
                    done[0] = true;
                    // гру запускає FriendNotices (worldWaits), тут лише показуємо і закриваємо
                    w.note(null);
                    next.set(DONE, tr(early[0] ? "wait.ask.goingIn" : "wait.ask.going", nick));
                    w.buttons(close);
                    Timer t = new Timer(4000, e -> w.close());
                    t.setRepeats(false);
                    t.start();
                } else if (early[0]) {
                    // 27.12.2026: гра вже вантажиться і зайде сама, щойно світ відкриється; закрили гру: чекати нічого
                    if (!FriendNotices.early(nick)) {
                        w.close();
                        return;
                    }
                    next.set(WAIT, tr("wait.ask.early", nick));
                    w.buttons(close);
                    if (System.currentTimeMillis() - since[0] > FriendNotices.WAIT_WORLD_MS) w.note(tr("wait.ask.noWorld", nick));
                } else if (mine.answered > 0 && s.now - mine.answered > FriendNotices.WAIT_WORLD_MS / 1000L) {
                    // FriendNotices чекає світ 2 хв і далі гру сам не запускає
                    done[0] = true;
                    next.set(FAIL, tr("wait.ask.noWorld", nick));
                    w.buttons(close);
                } else {
                    next.set(WAIT, tr("wait.ask.worldWait", nick));
                    w.buttons(close);
                }
                return;
            }
            Invite inv = null;
            for (Invite i : s.invitesIn) if (i.nick.equalsIgnoreCase(nick) && !"declined".equals(i.state)) inv = i;
            if (inv == null || !inv.packReady) {
                next.set(WAIT, tr("wait.ask.packWait", nick));
                w.buttons(close);
                return;
            }
            next.set(DONE, tr("wait.ask.packReady", nick, inv.pack));
            if (install[0] == null) {
                final Invite target = inv;
                install[0] = WaitWindow.button(tr("friends.installPack"), FunIcon.Kind.BOX, true, () -> { });
                install[0].addActionListener(e -> {
                    install[0].setEnabled(false);
                    Launcher l = FriendNotices.launcher();
                    background(() -> target.accepted() ? null : Friends.act("invite_answer", "id", target.id, "accept", "1"), ok -> {
                        done[0] = true;
                        Window o = w.dialog.getOwner();
                        w.close();
                        if (l != null) FriendInvite.install(o, l, target);
                    }, err -> {
                        install[0].setEnabled(true);
                        w.note(FriendsPanel.errorText(err));
                    });
                });
                w.buttons(close, install[0]);
                w.attention();
            }
        };
        watch(w, nick, update);
        final Timer again = new Timer(5000, e -> update.run()); // стан друга може не мінятись, а гру закрили
        again.start();
        w.onClose(again::stop);
        w.show();
    }

    // ------------------------------------------------------------------ хост у «Грі з другом»

    /**
     * «Граємо!» натиснуто, гра запускається: показуємо, що відбувається в грі хоста.
     *
     * @param near збірка не вміє через інтернет: адреси немає, друг бачить світ у «Гра в мережі»
     */
    static void host(Window owner, Launcher launcher, Instance instance, boolean near) {
        final boolean[] only = {near}; // чи стане так і без цього, видно лише після запуску (FriendNet.nearOnly)
        final boolean acct = !near && launcher != null && com.gummer.launcher.account.ServerAccount.saved() != null;
        final WaitWindow w = new WaitWindow(owner, FunIcon.Kind.FRIENDS, tr("wait.host.title"), tr(near ? "wait.host.subLan" : acct ? "wait.host.subNetAcct" : "wait.host.subNet"));
        final Row game = w.row(tr("wait.host.game"), WAIT);
        final Row world = w.row(tr("wait.host.world"), TODO);
        final Row addr = near ? null : w.row(tr("wait.host.addr"), TODO);
        // 30.11.2026 (власник: «А адреса другу може надсилатись автоматично?»): з акаунтом GummerCraft адресу світу
        // друзі в лаунчері отримують самі (WorldWatch), а «Покликати друга» шле запрошення: друг заходить без адреси
        final Row friends = acct ? w.row(tr(Friends.worldOnlyChosen() ? "wait.host.friendsSeeChosen" : "wait.host.friendsSee"), TODO) : null;
        final Row friend = w.row(tr(near ? "wait.host.friendLan" : "wait.host.friendNet"), TODO);
        final JButton close = WaitWindow.button(tr("friend.close"), null, false, w::close);
        final JButton call = acct ? WaitWindow.button(tr("wait.host.call"), FunIcon.Kind.SEND, false,
                () -> FriendInvite.pickFriendAndSend(w.dialog, launcher, instance, null)) : null;
        final String[] address = {null};
        // 27.12.2026 (гаммер: «нехай буде і посилання і так як є - на вибір (з дуже великим АБО)»)
        final PlayCards cards = near || launcher == null ? null : new PlayCards(launcher, instance);
        w.extra(cards == null ? null : cards.with(acct ? WorldWho.panel() : null));
        if (cards != null) w.onClose(cards::closed);
        w.buttons(call, close);
        final FriendClash[] clash = {null}; // 28.12.2026: мод, який не впустив друга
        final Set<String> inside = new LinkedHashSet<String>(), ever = new java.util.HashSet<String>();
        // 27.12.2026: сервер друзів не відповідає, тож світу в лаунчері вони не побачать: сказати це, адреса працює і без нього
        final Runnable seen = () -> {
            if (friends == null || address[0] == null || !w.isOpen()) return;
            if (Friends.lastError() != null) friends.set(FAIL, tr("wait.host.friendsNo"));
            else friends.set(DONE, tr(Friends.worldOnlyChosen() ? "wait.host.friendsSeeChosenOk" : "wait.host.friendsSeeOk"));
        };
        if (friends != null) {
            Runnable on = () -> SwingUtilities.invokeLater(seen);
            Friends.addListener(on);
            w.onClose(() -> Friends.removeListener(on));
        }

        HostWatch watch = HostWatch.start(instance, (ev, value) -> {
            final FriendClash found = ev == HostWatch.Event.MOD_CLASH ? FriendClash.of(instance, value) : null; // читає диск
            SwingUtilities.invokeLater(() -> {
            if (!w.isOpen()) return;
            switch (ev) {
                case MOD_CLASH:
                    clash[0] = found;
                    inside.remove(found.nick);
                    friend.set(FAIL, tr("wait.host.clash", found.nick, found.name));
                    w.note(tr(found.mod == null ? "friend.clash.keep" : "friend.clash.text", found.name));
                    w.buttons(call, close, found.mod == null ? null : WaitWindow.button(tr("friend.clash.off", found.name), FunIcon.Kind.WRENCH, true, () -> {
                        found.off();
                        w.buttons(call, close);
                        w.note(null);
                    }));
                    found.tell();
                    w.attention();
                    break;
                case STARTED:
                    game.set(DONE, tr("wait.host.gameOn"));
                    world.set(WAIT, tr("wait.host.world"));
                    if (addr != null && com.gummer.launcher.lan.FriendNet.nearOnly(instance)) {
                        // 27.12.2026: тунелю в цій грі немає (Java для нього не завантажилась): не чекати адресу, якої не буде
                        only[0] = true;
                        addr.set(FAIL, tr("wait.host.addrNone"));
                        if (friends != null) friends.hide(true);
                        w.extra(null);
                    }
                    break;
                case LAN_OPEN:
                    if (world.state() == DONE) break;
                    world.set(DONE, value.isEmpty() || !only[0] ? tr("wait.host.worldOpen") : tr("wait.host.worldOpenPort", value));
                    if (addr != null && address[0] == null && !only[0]) addr.set(WAIT, tr("wait.host.addrWait"));
                    if (inside.isEmpty()) friend.set(WAIT, tr(only[0] ? "wait.host.friendLan" : address[0] == null ? "wait.host.friendNet" : "wait.host.friendSend"));
                    break;
                case LAN_FAIL:
                    if (world.state() != DONE) world.set(FAIL, tr("wait.host.worldFail"));
                    break;
                case ADDRESS:
                    address[0] = value;
                    if (world.state() != DONE) world.set(DONE, tr("wait.host.worldOpen"));
                    if (addr != null) {
                        addr.set(DONE, tr("wait.host.addrOk", FriendsPanel.withPort(value)));
                        if (cards != null) cards.address(FriendsPanel.withPort(value));
                    }
                    seen.run();
                    if (inside.isEmpty()) friend.set(WAIT, tr("wait.host.friendSend"));
                    w.attention();
                    break;
                case ADDRESS_LOST: // 27.12.2026: ретранслятор не відповідає, тунель пробує ще сам
                    address[0] = null;
                    if (cards != null) cards.address(null);
                    if (addr != null) addr.set(WAIT, tr("wait.host.addrRetry"));
                    if (friends != null) friends.set(TODO, tr(Friends.worldOnlyChosen() ? "wait.host.friendsSeeChosen" : "wait.host.friendsSee"));
                    w.note(null);
                    w.buttons(call, close);
                    break;
                case CONNECTING:
                    if (!inside.contains(value)) friend.set(WAIT, tr("wait.host.connecting", value));
                    clash[0] = null;
                    break;
                case JOINED:
                    // один вхід дає в лозі 2-3 рядки («logged in», «joined the game», той самий у чаті): картка один раз
                    if (!inside.add(value)) break;
                    ever.add(value);
                    friend.set(DONE, tr("wait.host.joined", String.join(", ", inside)));
                    Toasts.show(FunIcon.Kind.PARTY, tr("wait.host.joinedTitle", value), tr("wait.host.joinedText"), null);
                    break;
                case LEFT:
                    if (clash[0] != null && value.equalsIgnoreCase(clash[0].nick)) break; // причину вже сказано
                    if (inside.remove(value)) {
                        friend.set(inside.isEmpty() ? WAIT : DONE, inside.isEmpty() ? tr("wait.host.left", value) : tr("wait.host.joined", String.join(", ", inside)));
                    } else if (!ever.contains(value) && inside.isEmpty()) {
                        // обірвалось ще до входу у світ (інша збірка, версія, ліцензія)
                        friend.set(WAIT, tr("wait.host.cantJoin", value));
                    }
                    break;
                case WORLD_CLOSED:
                    inside.clear();
                    address[0] = null;
                    if (cards != null) cards.address(null);
                    world.set(WAIT, tr("wait.host.worldClosed"));
                    if (addr != null && !only[0]) addr.set(TODO, tr("wait.host.addr"));
                    if (friends != null) friends.set(TODO, tr(Friends.worldOnlyChosen() ? "wait.host.friendsSeeChosen" : "wait.host.friendsSee"));
                    friend.set(TODO, tr(only[0] ? "wait.host.friendLan" : "wait.host.friendNet"));
                    w.note(null);
                    w.buttons(call, close);
                    break;
                case GAME_CLOSED:
                    game.set(DONE, tr("wait.host.gameClosed"));
                    world.hide(true);
                    if (addr != null) addr.hide(true);
                    if (friends != null) friends.hide(true);
                    friend.hide(true);
                    w.extra(null);
                    w.note(null);
                    w.buttons(close);
                    break;
                default:
                    break;
            }
            });
        });
        // 01.12.2026 (власник: хрестик у «Обери акаунт для гри» лишав це вікно чекати гру, «треба закривати і
        // "граємо з друзями"»): запуск обірвався до старту гри, тож і чекати нічого, вікно закривається само
        final String name = instance.getName();
        final Runnable unlisten = com.gummer.launcher.ui.LaunchAbort.listen(n -> SwingUtilities.invokeLater(() -> {
            if (name.equals(n) && w.isOpen() && game.state() == WAIT) w.close();
        }));
        w.onClose(() -> {
            unlisten.run();
            watch.stop();
        });
        w.show();
    }

    // ------------------------------------------------------------------ спільне

    /** Оновлювати вікно з кожним станом друзів (раз на 5 с, поки воно відкрите). */
    private static void watch(WaitWindow w, String nick, Runnable update) {
        String key = nick.toLowerCase(Locale.ROOT);
        WATCHING.add(key);
        Runnable listener = () -> SwingUtilities.invokeLater(update);
        Friends.addListener(listener);
        Friends.fastFor(FAST_MS);
        // fastFor діє 3 хв: поки вікно відкрите, продовжуємо
        Timer keep = new Timer((int) (FAST_MS - 20_000L), e -> Friends.fastFor(FAST_MS));
        keep.start();
        w.onClose(() -> {
            keep.stop();
            Friends.removeListener(listener);
            WATCHING.remove(key);
        });
        update.run();
    }

    /** Те саме для гостя за посиланням: про зміни каже сервер ({@link PlayLink#watch}). */
    private static void follow(WaitWindow w, PlayLink.Info link, Runnable update) {
        String key = link.from.toLowerCase(Locale.ROOT);
        WATCHING.add(key);
        Runnable on = () -> SwingUtilities.invokeLater(update);
        PlayLink.watch(link, on);
        w.onClose(() -> {
            PlayLink.unwatch(on);
            WATCHING.remove(key);
        });
        update.run();
    }

    /** «Нагадати»: особисте повідомлення другу від імені гравця (гравець сам натиснув). */
    private static void remind(WaitWindow w, JButton b, String nick, String text) {
        b.setEnabled(false);
        background(() -> Friends.ask("msg_send", "nick", nick, "text", text), ok -> b.setText(tr("wait.reminded")), err -> {
            b.setEnabled(true);
            w.note(FriendsPanel.errorText(err));
        });
    }

    private static Friend friend(State s, String nick) {
        for (Friend f : s.friends) if (f.nick.equalsIgnoreCase(nick)) return f;
        return null;
    }

    private static Instance find(Launcher launcher, String name) {
        if (launcher == null || name == null) return null;
        com.skcraft.launcher.InstanceList all = launcher.getInstances();
        for (int k = 0; k < all.size(); k++) if (all.get(k).getName().equals(name) && all.get(k).isLocal()) return all.get(k);
        return null;
    }

    private static <T> void background(java.util.concurrent.Callable<T> work, java.util.function.Consumer<T> ok,
                                       java.util.function.Consumer<Throwable> err) {
        Thread t = new Thread(() -> {
            try {
                T r = work.call();
                SwingUtilities.invokeLater(() -> ok.accept(r));
            } catch (Exception e) {
                log.log(Level.INFO, "Friend wait action failed", e);
                SwingUtilities.invokeLater(() -> err.accept(e));
            }
        }, "GummerCraft friend wait");
        t.setDaemon(true);
        t.start();
    }
}
