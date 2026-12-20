/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Friends.Friend;
import com.gummer.launcher.account.Friends.Invite;
import com.gummer.launcher.account.Friends.JoinAsk;
import com.gummer.launcher.account.Friends.Request;
import com.gummer.launcher.account.Friends.State;
import com.gummer.launcher.account.PlayingNow;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import lombok.extern.java.Log;

import javax.swing.*;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.11.2026: сповіщення про друзів (власник: «дуже правильна ідея»): нова заявка, запрошення, повідомлення, друг
 * відкрив світ, друг «Хоче грати», друг проситься у гру, відповідь на мій запит. Порівнює кожен новий стан
 * {@link Friends} з попереднім; перший стан після старту лише запам'ятовується (нічого старого не сповіщає).
 *
 * <p>І логіка «Попроситись у гру»: у хоста картка з «Пустити» / «Не зараз» (агент гри відкриває світ і пускає цей
 * нік, другу без збірки вона їде запрошенням); у того, хто просився, після «Пустити» гра сама запускається і заходить
 * за адресою світу друга.</p>
 */
@Log
public final class FriendNotices {

    private static Launcher launcher;
    private static boolean started;
    private static State prev;
    /** Запити до мене, для яких картку вже показано (id -> картка). */
    private static final Map<String, JWindow> joinCards = new HashMap<String, JWindow>();
    /** 08.12.2026: прохання, для яких зараз у фоні читаємо режим збірки (картки ще немає). */
    private static final Set<String> joinChecking = new HashSet<String>();
    /** Мої запити, відповідь на які вже оброблено. */
    private static final Set<String> joinHandled = new HashSet<String>();
    /** Друг пустив, чекаємо адресу його світу: нік -> [збірка, до коли]. */
    private static final Map<String, Object[]> waitingWorld = new HashMap<String, Object[]>();
    static final long WAIT_WORLD_MS = 120_000L;

    private FriendNotices() {
    }

    /** Один раз з {@code FancyLauncher}, після {@link Friends#start}. */
    public static synchronized void start(Launcher l) {
        if (started) return;
        started = true;
        launcher = l;
        Friends.addListener(() -> SwingUtilities.invokeLater(FriendNotices::onState));
    }

    private static void onState() {
        State s = Friends.state();
        if (s == null) {
            prev = null; // вихід з акаунта: наступний вхід почнеться без сповіщень про старе
            return;
        }
        if (s.cached) return; // 29.11.2026: стан з диска не точка відліку, сповіщення рахуються від свіжого з сервера
        State old = prev;
        prev = s;
        try {
            away(s, old == null);
            if (old != null && old.me.equalsIgnoreCase(s.me)) diff(old, s);
            joinRequests(s, old == null);
            myRequests(s, old == null);
            worldWaits(s);
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Friend notices failed", e);
        }
    }

    private static void diff(State old, State s) {
        Set<String> was = new HashSet<String>();
        for (Request r : old.incoming) was.add(r.nick.toLowerCase());
        for (Request r : s.incoming) {
            if (!was.contains(r.nick.toLowerCase()) && NotifyPrefs.on(NotifyPrefs.REQUEST)) Toasts.show(FunIcon.Kind.HAND, tr("notify.requestTitle"), tr("notify.request", r.nick), FriendNotices::openAccount);
        }
        was.clear();
        for (Invite i : old.invitesIn) was.add(i.id);
        for (Invite i : s.invitesIn) {
            if (!was.contains(i.id) && !i.accepted() && NotifyPrefs.on(NotifyPrefs.INVITE)) Toasts.show(FunIcon.Kind.SEND, tr("notify.inviteTitle", i.nick), tr("notify.invite", i.pack), FriendNotices::openAccount);
        }
        Map<String, Friend> before = new HashMap<String, Friend>();
        for (Friend f : old.friends) before.put(f.nick.toLowerCase(), f);
        for (Friend f : s.friends) {
            Friend b = before.get(f.nick.toLowerCase());
            if (b == null) continue;
            // 18.12.2026: лаунчер згорнутий чи йде гра: сповіщення Windows (ChatNotices), інакше картка як раніше
            if (f.unread > b.unread && NotifyPrefs.on(NotifyPrefs.MESSAGE)) ChatNotices.show(FunIcon.Kind.CHAT, tr("notify.messageTitle", f.nick), tr("notify.message", f.unread), FriendNotices::openAccount);
            if (f.world != null && b.world == null && NotifyPrefs.on(NotifyPrefs.WORLD) && !FriendWait.watching(f.nick)) {
                // 30.11.2026 (власник: «адреса другу може надсилатись автоматично?»): якщо ця збірка друга в мене вже є
                // (з минулого запрошення), клік по картці одразу запускає гру і заходить у світ, без вкладки «Друзі»
                final Friend fr = f;
                final Instance have = f.world.pack.isEmpty() ? null : mine(f.nick, f.world.pack);
                String pack = f.world.pack.isEmpty() ? f.world.address : f.world.pack;
                if (have != null) {
                    Toasts.show(FunIcon.Kind.GLOBE, tr("notify.worldTitle", f.nick), tr("notify.worldJoin", pack), () -> go(have, fr.world.address, fr.nick));
                } else {
                    Toasts.show(FunIcon.Kind.GLOBE, tr("notify.worldTitle", f.nick), tr("notify.world", pack), FriendNotices::openAccount);
                }
            }
            if (f.wantUntil > s.now && b.wantUntil <= old.now && NotifyPrefs.on(NotifyPrefs.WANT)) {
                Toasts.show(FunIcon.Kind.PARTY, tr("notify.wantTitle", f.nick), wantWhere(f.wantWhere), FriendNotices::openAccount);
            }
        }
    }

    // ------------------------------------------------------------------ «Поки тебе не було»

    /** Що вже бачено: «нік|r:заявка,i:запрошення,m:друг:непрочитані», останній стан минулого запуску. */
    static final String AWAY_SEEN = "notify.awaySeen";

    /**
     * 30.11.2026 (власник: «додати одну тиху картку на старті: "Поки тебе не було: 2 заявки, 3 повідомлення"»): перший
     * свіжий стан після старту (чи входу) лише запам'ятовується, тож про те, що прийшло, поки лаунчер був закритий,
     * раніше не було нічого, крім чисел у вікні «Акаунт». Тепер одна картка без звуку з тим, що нове з минулого запуску.
     * Що вже бачено, пишеться на кожну зміну стану: те, про що була картка під час роботи лаунчера, на старті не
     * повторюється, і заявка, яку гравець ігнорує, не з'являється щоразу.
     */
    private static void away(State s, boolean first) {
        String me = s.me == null ? "" : s.me.toLowerCase();
        StringBuilder now = new StringBuilder(me).append('|');
        for (Request r : s.incoming) now.append("r:").append(r.nick.toLowerCase()).append(',');
        for (Invite i : s.invitesIn) if (!i.accepted()) now.append("i:").append(i.id).append(',');
        for (Friend f : s.friends) if (f.unread > 0) now.append("m:").append(f.nick.toLowerCase()).append(':').append(f.unread).append(',');
        String saved = com.gummer.launcher.prefs.LauncherPrefs.getString(AWAY_SEEN, "");
        if (!now.toString().equals(saved)) com.gummer.launcher.prefs.LauncherPrefs.set(AWAY_SEEN, now.toString());
        if (!first || !NotifyPrefs.on(NotifyPrefs.AWAY)) return;
        Set<String> seen = new HashSet<String>();
        Map<String, Integer> seenUnread = new HashMap<String, Integer>();
        if (saved.startsWith(me + "|")) {
            for (String k : saved.substring(me.length() + 1).split(",")) {
                if (k.isEmpty()) continue;
                seen.add(k);
                if (k.startsWith("m:")) {
                    int c = k.lastIndexOf(':');
                    try {
                        seenUnread.put(k.substring(2, c), Integer.parseInt(k.substring(c + 1)));
                    } catch (RuntimeException ignored) {
                        // зіпсований запис: рахуємо як 0
                    }
                }
            }
        }
        int req = 0, inv = 0, msg = 0;
        if (NotifyPrefs.on(NotifyPrefs.REQUEST)) for (Request r : s.incoming) if (!seen.contains("r:" + r.nick.toLowerCase())) req++;
        if (NotifyPrefs.on(NotifyPrefs.INVITE)) for (Invite i : s.invitesIn) if (!i.accepted() && !seen.contains("i:" + i.id)) inv++;
        if (NotifyPrefs.on(NotifyPrefs.MESSAGE)) {
            for (Friend f : s.friends) {
                Integer was = seenUnread.get(f.nick.toLowerCase());
                msg += Math.max(0, f.unread - (was == null ? 0 : was));
            }
        }
        String text = awayText(req, inv, msg);
        if (text.isEmpty()) return;
        log.info("Friends while away: " + req + " requests, " + inv + " invites, " + msg + " messages (quiet card)");
        Toasts.quiet(FunIcon.Kind.FRIENDS, tr("notify.awayTitle"), text, FriendNotices::openAccount);
    }

    /** Рядки зведення, лише ненульові («Заявки в друзі: 2» і т. д.); порожньо, якщо нового немає. */
    static String awayText(int req, int inv, int msg) {
        StringBuilder b = new StringBuilder();
        if (req > 0) b.append(tr("notify.awayRequests", req));
        if (inv > 0) b.append(b.length() > 0 ? "\n" : "").append(tr("notify.awayInvites", inv));
        if (msg > 0) b.append(b.length() > 0 ? "\n" : "").append(tr("notify.awayMessages", msg));
        return b.toString();
    }

    static String wantWhere(String where) {
        if ("main".equals(where)) return tr("friends.want.whereMain");
        if ("staldayz".equals(where)) return tr("friends.want.whereStal");
        if ("own".equals(where)) return tr("friends.want.whereOwn");
        return tr("friends.want.whereAny");
    }

    // ------------------------------------------------------------------ хост: хтось проситься до мене

    private static void joinRequests(State s, boolean first) {
        Set<String> live = new HashSet<String>();
        for (JoinAsk a : s.joinIn) {
            live.add(a.id);
            if (joinCards.containsKey(a.id)) continue;
            // 30.11.2026: вимкнено у вкладці «Сповіщення»: прохання минає саме (5 хв); увімкнув знову, і живе з'явиться
            if (!NotifyPrefs.on(NotifyPrefs.JOIN_ASK)) continue;
            final JoinAsk ask = a;
            final int ms = (int) Math.max(5_000L, Math.min(300_000L, (a.expires - s.now) * 1000L));
            // 08.12.2026 (тікети #308, #309): друг з іншої мережі, а збірка хоста, можливо, лише для гри поруч. Режим
            // збірки читається з диска, тож у фоні; картку показуємо після (поки перевіряємо, удруге не почнемо)
            if (Boolean.FALSE.equals(a.sameNet)) {
                if (!joinChecking.add(a.id)) continue;
                final Instance in = PlayingNow.current();
                final boolean[] lan = new boolean[1];
                background(() -> {
                    lan[0] = lanOnly(in);
                    return null;
                }, () -> {
                    joinChecking.remove(ask.id);
                    if (joinCards.containsKey(ask.id) || !NotifyPrefs.on(NotifyPrefs.JOIN_ASK)) return;
                    if (lan[0]) {
                        joinCards.put(ask.id, Toasts.show(FunIcon.Kind.HAND, tr("notify.joinTitle", ask.nick),
                                tr("notify.joinFarLan", ask.nick, ask.pack), ms, null,
                                new String[]{tr("notify.joinFarHow"), tr("notify.joinYes")}, k -> {
                                    if (k == 0) setup(ask, in);
                                    else answer(ask, true);
                                }));
                    } else {
                        joinCards.put(ask.id, joinCard(ask, ms));
                    }
                });
                continue;
            }
            joinCards.put(a.id, joinCard(ask, ms));
        }
        // запит прострочено чи скасовано: картку прибрати
        for (String id : new HashSet<String>(joinCards.keySet())) {
            if (!live.contains(id)) {
                Toasts.close(joinCards.remove(id));
            }
        }
    }

    private static JWindow joinCard(JoinAsk ask, int ms) {
        return Toasts.show(FunIcon.Kind.HAND, tr("notify.joinTitle", ask.nick), tr("notify.join", ask.pack),
                ms, null, new String[]{tr("notify.joinYes"), tr("notify.joinNo")}, k -> answer(ask, k == 0));
    }

    /** Збірка, у якій зараз граю, налаштована лише для гри поруч (LAN World Plug-n-Play без e4all). Читає диск. */
    private static boolean lanOnly(Instance in) {
        if (in == null) return false;
        com.gummer.launcher.manage.FriendPlay.Result r = com.gummer.launcher.manage.FriendPlay.existing(in);
        return r != null && r.mode == com.gummer.launcher.manage.FriendPlay.Mode.LAN;
    }

    /**
     * 08.12.2026: «Як пустити»: друг далеко, а збірка для гри поруч. Відповідь «setup» (друг одразу бачить причину і може
     * попроситись знову без паузи) і картка з кроками.
     */
    private static void setup(JoinAsk ask, Instance in) {
        joinCards.remove(ask.id);
        background(() -> Friends.act("join_answer", "id", ask.id, "ok", "setup", "lan", "1"),
                () -> Toasts.show(FunIcon.Kind.FRIENDS, tr("notify.joinSetupTitle", ask.nick),
                        tr("notify.joinSetup", in != null ? in.getTitle() : ask.pack), null));
    }

    private static void answer(JoinAsk ask, boolean yes) {
        joinCards.remove(ask.id);
        final Instance in = PlayingNow.current();
        if (yes && in != null) {
            boolean ok = com.gummer.launcher.lan.LanAgent.letIn(in, ask.nick);
            if (!ok) Toasts.show(FunIcon.Kind.CONFUSED, tr("notify.joinManualTitle"), tr("notify.joinManual"), null);
        }
        // 05.12.2026 (тікет #246): у збірці лише мод для гри поруч (LAN World Plug-n-Play і т. ін.), без e4all / e4mc.
        // Світ відкривається лише для домашньої мережі, адреси для друга немає, і друг «далеко» чекав даремно, а хост
        // бачив «вже йде до тебе». Тепер хост одразу знає, що треба вибрати «Далеко» в «Грі з другом»
        final boolean[] lanOnly = new boolean[1];
        background(() -> {
            // 08.12.2026: режим збірки йде з відповіддю, і гість одразу знає, чи чекати світ в інтернеті
            if (yes && in != null) lanOnly[0] = lanOnly(in);
            if (yes && in != null) Friends.act("join_answer", "id", ask.id, "ok", "1", "lan", lanOnly[0] ? "1" : "0");
            else Friends.act("join_answer", "id", ask.id, "ok", yes ? "1" : "0");
            return null;
        }, () -> {
            if (yes && in != null && !ask.have && launcher != null) {
                // у друга немає цієї збірки: вона їде тим самим шляхом, що і «Запросити в гру»
                FriendInvite.sendForJoin(null, launcher, in, ask.nick);
            }
            // 08.12.2026: друг з тієї самої мережі зайде і в світ лише для мережі: тоді попередження зайве
            if (yes && lanOnly[0] && !Boolean.TRUE.equals(ask.sameNet)) {
                Toasts.show(FunIcon.Kind.CONFUSED, tr("notify.joinLanOnlyTitle"), tr("notify.joinLanOnly", ask.nick), null);
            } else if (yes && (in == null || ask.have || launcher == null)) {
                Toasts.show(FunIcon.Kind.CHECK, tr("notify.joinLetTitle", ask.nick), tr("notify.joinLet"), null);
            }
        });
    }

    // ------------------------------------------------------------------ той, хто просився

    private static void myRequests(State s, boolean first) {
        for (JoinAsk a : s.joinOut) {
            if ("pending".equals(a.state) || joinHandled.contains(a.id)) continue;
            joinHandled.add(a.id);
            if (first) continue; // відповіді до старту лаунчера не сповіщаємо
            if ("ok".equals(a.state)) approved(a, s);
            else if (!NotifyPrefs.on(NotifyPrefs.JOIN_MINE) || FriendWait.watching(a.nick)) continue;
            else if ("setup".equals(a.state)) Toasts.show(FunIcon.Kind.SUN, tr("notify.joinSetupGuestTitle", a.nick), tr("wait.ask.setup", a.nick), null);
            else if ("no".equals(a.state)) Toasts.show(FunIcon.Kind.SUN, tr("notify.joinNoTitle", a.nick), tr("notify.joinNoText"), null);
            else if ("expired".equals(a.state)) Toasts.show(FunIcon.Kind.SUN, tr("notify.joinLateTitle", a.nick), tr("notify.joinLateText"), null);
        }
    }

    private static void approved(JoinAsk a, State s) {
        // 30.11.2026: вікно очікування (FriendWait) уже показує відповідь: картка лише без нього
        final boolean say = NotifyPrefs.on(NotifyPrefs.JOIN_MINE) && !FriendWait.watching(a.nick);
        // 08.12.2026 (тікети #308, #309): збірка друга лише для гри поруч. З іншої мережі адреси в інтернеті не буде,
        // і чекати 2 хв марно: одразу причина. З тієї самої мережі світ видно в «Мережевій грі»: гра запускається без адреси
        if (Boolean.TRUE.equals(a.hostLan)) {
            if (Boolean.TRUE.equals(a.sameNet) && a.have) {
                Instance in = mine(a.nick, a.pack);
                if (in != null) {
                    goLan(in, a.nick);
                    return;
                }
            }
            if (!Boolean.TRUE.equals(a.sameNet)) {
                if (say) Toasts.show(FunIcon.Kind.CONFUSED, tr("notify.joinOkTitle", a.nick),
                        tr(Boolean.FALSE.equals(a.sameNet) ? "wait.ask.farLan" : "wait.ask.noWorld", a.nick), null);
                return;
            }
        }
        if (!a.have) {
            if (say) Toasts.show(FunIcon.Kind.SEND, tr("notify.joinOkTitle", a.nick), tr("notify.joinOkPack"), FriendNotices::openAccount);
            return;
        }
        Instance in = mine(a.nick, a.pack);
        if (in == null) {
            if (say) Toasts.show(FunIcon.Kind.CONFUSED, tr("notify.joinOkTitle", a.nick), tr("notify.joinOkNoPack"), FriendNotices::openAccount);
            return;
        }
        waitingWorld.put(a.nick.toLowerCase(), new Object[]{in, System.currentTimeMillis() + WAIT_WORLD_MS, a.nick});
        Friends.fastFor(WAIT_WORLD_MS);
        if (say) Toasts.show(FunIcon.Kind.CHECK, tr("notify.joinOkTitle", a.nick), tr("notify.joinOkWait"), null);
        worldWaits(s);
    }

    /** Друг пустив: щойно його світ з'явився (адреса ретранслятора), запуск і вхід; за 2 хв без адреси підказка. */
    private static void worldWaits(State s) {
        if (waitingWorld.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (String key : new HashSet<String>(waitingWorld.keySet())) {
            Object[] w = waitingWorld.get(key);
            Instance in = (Instance) w[0];
            Friend f = null;
            for (Friend x : s.friends) if (x.nick.equalsIgnoreCase(key)) f = x;
            if (f != null && f.world != null) {
                waitingWorld.remove(key);
                go(in, f.world.address, (String) w[2]);
            } else if (now > (Long) w[1]) {
                waitingWorld.remove(key);
                if (NotifyPrefs.on(NotifyPrefs.JOIN_MINE)) Toasts.show(FunIcon.Kind.CONFUSED, tr("notify.joinNoWorldTitle", (String) w[2]), tr("notify.joinNoWorld"), null);
            }
        }
    }

    /** 08.12.2026: друг поруч, а світ відкрито лише для мережі: гра без адреси, вхід через «Мережева гра». */
    private static void goLan(Instance in, String nick) {
        if (com.gummer.launcher.util.Uninstall.RUNNING_GAMES.get() > 0) {
            if (NotifyPrefs.on(NotifyPrefs.JOIN_MINE)) Toasts.show(FunIcon.Kind.ESC, tr("notify.joinCloseGameTitle"), tr("notify.joinCloseGame", nick), null);
            return;
        }
        java.util.function.Consumer<Instance> launch = UiHooks.launchInstance;
        if (launch == null) return;
        if (NotifyPrefs.on(NotifyPrefs.JOIN_MINE) && !FriendWait.watching(nick)) {
            Toasts.show(FunIcon.Kind.PLAY, tr("notify.joinGoTitle", nick), tr("wait.ask.lanGo", nick), null);
        }
        launch.accept(in);
    }

    private static void go(Instance in, String address, String nick) {
        if (com.gummer.launcher.util.Uninstall.RUNNING_GAMES.get() > 0) {
            if (NotifyPrefs.on(NotifyPrefs.JOIN_MINE)) Toasts.show(FunIcon.Kind.ESC, tr("notify.joinCloseGameTitle"), tr("notify.joinCloseGame", nick), null);
            return;
        }
        java.util.function.Consumer<Instance> launch = UiHooks.launchInstance;
        if (launch == null) return;
        FriendJoin.joinOnNextLaunch(in.getName(), address);
        if (NotifyPrefs.on(NotifyPrefs.JOIN_MINE)) Toasts.show(FunIcon.Kind.PLAY, tr("notify.joinGoTitle", nick), tr("notify.joinGo", in.getTitle()), null);
        launch.accept(in);
    }

    /** Моя збірка, що відповідає збірці друга (з минулого запрошення), або null. */
    static Instance mine(String friendNick, String pack) {
        if (launcher == null) return null;
        String name = FriendJoin.instanceFor(null, friendNick, pack, n -> find(n) != null);
        return name == null ? null : find(name);
    }

    static Instance find(String name) {
        com.skcraft.launcher.InstanceList all = launcher.getInstances();
        for (int k = 0; k < all.size(); k++) if (all.get(k).getName().equals(name) && all.get(k).isLocal()) return all.get(k);
        return null;
    }

    /** Для {@link FriendWait}: лаунчер (після {@link #start}) або null. */
    static Launcher launcher() {
        return launcher;
    }

    static void openAccount() {
        Runnable r = UiHooks.openAccount;
        if (r != null) r.run();
    }

    private static void background(java.util.concurrent.Callable<?> work, Runnable ok) {
        Thread t = new Thread(() -> {
            try {
                work.call();
                SwingUtilities.invokeLater(ok);
            } catch (Exception e) {
                log.log(Level.INFO, "Friend action failed", e);
                SwingUtilities.invokeLater(() -> Toasts.show(FunIcon.Kind.CONFUSED, tr("notify.failTitle"), FriendsPanel.errorText(e), null));
            }
        }, "GummerCraft friend action");
        t.setDaemon(true);
        t.start();
    }
}
