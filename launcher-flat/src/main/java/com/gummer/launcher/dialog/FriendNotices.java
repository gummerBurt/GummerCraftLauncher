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
import com.gummer.launcher.account.Party;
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
    /** До коли діє прохання (id -> с). */
    private static final Map<String, Long> joinEnds = new HashMap<String, Long>();
    /** 08.12.2026: прохання, для яких зараз у фоні читаємо режим збірки (картки ще немає). */
    private static final Set<String> joinChecking = new HashSet<String>();
    /** Мої запити, відповідь на які вже оброблено. */
    private static final Set<String> joinHandled = new HashSet<String>();
    /** Друг пустив, чекаємо адресу його світу: нік -> на що чекаємо. */
    private static final Map<String, Waiting> waitingWorld = new HashMap<String, Waiting>();

    private static final class Waiting {
        final Instance in;
        final String nick;
        final long since = System.currentTimeMillis();
        /** 27.12.2026: гру вже запущено, світ чекає вона ({@link com.gummer.launcher.lan.EarlyJoin}); near: лише у своїй мережі. */
        final boolean early, near;
        boolean ran;
        /** 27.12.2026: гість за посиланням: світ і гру друга видно з нього, друзями бути не обов'язково. */
        String link;
        /** Друга бачили в грі; відколи він не в мережі чи вийшов з гри (0: на місці). */
        boolean played;
        long gone;

        Waiting(Instance in, String nick, boolean early, boolean near) {
            this.in = in;
            this.nick = nick;
            this.early = early;
            this.near = near;
        }
    }

    /** Поки когось чекаємо: стан друзів може не мінятись, а час, гра і світ у своїй мережі міняються. */
    private static final javax.swing.Timer waitTick = new javax.swing.Timer(3000, e -> worldWaits(Friends.state()));
    private static long fastAt;
    static final long WAIT_WORLD_MS = 120_000L;

    private FriendNotices() {
    }

    /** Один раз з {@code FancyLauncher}, після {@link Friends#start}. */
    public static void extras(com.skcraft.launcher.Launcher launcher) {
        com.gummer.launcher.account.Cloud.start(launcher, CloudDialog::offer);
        com.gummer.launcher.account.PlayStats.start(launcher);
        com.gummer.launcher.account.PlayStats.addListener(() -> SwingUtilities.invokeLater(() -> playTime(launcher)));
        com.gummer.launcher.account.Awards.start(launcher);
        FriendAsk.install(launcher);
        SwingUtilities.invokeLater(SectionTour::once);
    }

    /** Написи «Зіграно», з якими списки намальовано востаннє. */
    private static String playShown = "";

    /*
     * 29.12.2026 (гаммер: «перевір чи нові функції не мають улюблених наших багів типу постійно промальовувати все вікно»):
     * сервер відповів, і всі відкриті вікна малювались цілком, хоч час той самий. Тепер лише коли якийсь напис справді
     * інший, і лише списки збірок, де він видний.
     */
    private static void playTime(Launcher l) {
        StringBuilder k = new StringBuilder();
        com.skcraft.launcher.InstanceList all = l.getInstances();
        for (int i = 0; i < all.size(); i++) {
            Instance in = all.get(i);
            k.append(in.getName()).append('=').append(com.gummer.launcher.util.PlayTime.label(com.gummer.launcher.util.PlayTime.shown(in))).append(';');
        }
        if (k.toString().equals(playShown)) return;
        playShown = k.toString();
        for (java.awt.Window w : java.awt.Window.getWindows()) if (w.isShowing()) playTime(w);
    }

    private static void playTime(java.awt.Container c) {
        for (java.awt.Component x : c.getComponents()) {
            if (!x.isVisible()) continue;
            if (x instanceof com.skcraft.launcher.swing.InstanceTable || x instanceof com.gummer.launcher.ui3.PackShelf) x.repaint();
            else if (x instanceof DesktopPage) ((DesktopPage) x).refresh(); // підпис плитки складено наперед
            else if (x instanceof java.awt.Container) playTime((java.awt.Container) x);
        }
    }

    public static synchronized void start(Launcher l) {
        com.gummer.launcher.lan.FriendNet.onHosting = FriendNotices::showAddress;
        if (started) return;
        started = true;
        launcher = l;
        Friends.addListener(() -> SwingUtilities.invokeLater(FriendNotices::onState));
        new Timer(20_000, e -> evening(Friends.state())).start(); // нагадування про вечір гри приходить за часом, а не за зміною стану
    }

    /** Вечори гри, про які вже нагадано: «паті/час». */
    private static final Set<String> eveningTold = new HashSet<String>();
    /** Прохання пустити в гру за моєю карткою «Шукаю гравців», про які картка вже була. */
    private static final Map<String, JWindow> askCards = new HashMap<String, JWindow>();
    /** Нове в тих, за ким стежу, про що картка вже була. */
    private static final Set<String> followTold = new HashSet<String>();

    /** 22.12.2026 (гаммер вибрав: «Вечір гри»): за 15 хв до гри нагадати тим, хто не відмовився. */
    private static void evening(State s) {
        if (s == null || !NotifyPrefs.on(NotifyPrefs.INVITE)) return;
        for (Party p : s.parties) if (p.plan != null && p.plan.at != 0) evening(p);
    }

    private static final Set<String> lobbyTold = new HashSet<String>();

    /** 23.12.2026: я просив цього друга відкрити світ: про те саме вже є «знову у своєму світі», двох сповіщень не треба. */
    private static boolean asked(State s, String nick) {
        for (com.gummer.launcher.account.Lobby.Event e : s.lobby.ready) if (e.nick.equalsIgnoreCase(nick)) return true;
        return false;
    }

    /** Коли світ друга востаннє бачили відкритим (нік -> мс). */
    private static final Map<String, Long> worldOpen = new HashMap<String, Long>();
    static final long WORLD_QUIET_MS = 30 * 60_000L;

    /**
     * 24.12.2026 (тікет #641: «мені постійно пише що мій друг відкрив сервер»): друг перезаходить у світ або в нього
     * кліпає інтернет, і кожна поява світу була новим сповіщенням. Тепер лише якщо пів години світу не було.
     */
    static synchronized boolean worldIsNews(String nick, boolean open, boolean wasOpen, long now) {
        String k = nick.toLowerCase(java.util.Locale.ROOT);
        Long last = worldOpen.get(k);
        if (open || wasOpen) worldOpen.put(k, now);
        return open && !wasOpen && (last == null || now - last >= WORLD_QUIET_MS);
    }

    /** 22.12.2026: публічні лоббі: просять відкрити світ, запитали, відповіли, відкрився світ, якого чекав. */
    private static void lobby(State s, boolean first) {
        for (final com.gummer.launcher.account.Lobby.Event e : s.lobby.ready) {
            if (!NotifyPrefs.on(NotifyPrefs.WORLD) || !lobbyTold.add("r" + e.id + e.at)) continue;
            com.gummer.launcher.look.Say.once(com.gummer.launcher.look.Say.titles(e.title), () -> Toasts.news(FunIcon.Kind.GLOBE, tr("notify.lobbyReadyTitle", e.nick),
                    tr("notify.lobbyReady", com.gummer.launcher.look.Say.title(e.title, false)), "lobby:" + e.id));
            CommunityDock.background(() -> { // прохання виконано
                com.gummer.launcher.account.Lobby.want(e.id, false);
                return null;
            }, r -> {
            }, ex -> {
            });
        }
        for (com.gummer.launcher.account.Lobby.Event e : s.lobby.wants) {
            if (lobbyTold.add("w" + e.id + e.nick + e.at) && !first && NotifyPrefs.on(NotifyPrefs.INVITE)) {
                Toasts.news(FunIcon.Kind.HAND, tr("notify.lobbyWantTitle", e.nick), tr("notify.lobbyWant", e.title), "lobby:" + e.id);
            }
        }
        for (com.gummer.launcher.account.Lobby.Event e : s.lobby.said) {
            if (lobbyTold.add("s" + e.cid) && !first && NotifyPrefs.on(NotifyPrefs.COMMENTS)) {
                java.util.List<String> words = com.gummer.launcher.look.Say.titles(e.title);
                words.add(e.text);
                com.gummer.launcher.look.Say.once(words, () -> Toasts.news(FunIcon.Kind.CHAT, tr("notify.lobbySaidTitle", e.nick, com.gummer.launcher.look.Say.title(e.title, false)), post(e.text), "said:lobby:" + e.id));
            }
        }
    }

    /** 25.12.2026: чуже публічне мовою лаунчера. */
    private static String post(String text) {
        return com.gummer.launcher.look.Say.now(text, com.gummer.launcher.manage.DescTranslate.POST);
    }

    private static void evening(Party p) {
        final long left = p.plan.at - System.currentTimeMillis() / 1000L;
        Party.Member me = p.me();
        if (left > 15 * 60 || left < -5 * 60 || me == null || me.rsvp == 0 || !eveningTold.add(p.id + "/" + p.plan.at)) return;
        String game = PartyView.title(p) + ": " + (p.game == null ? tr("community.party.noGame") : PartyView.gameText(p.game));
        ChatNotices.show(FunIcon.Kind.CLOCK, left > 60 ? tr("notify.planSoon", (left + 59) / 60) : tr("notify.planNow"), game, "party:" + p.id);
    }

    /** Хтось хоче пограти зі мною (картка «Шукаю гравців»): пустити можна прямо зі сповіщення. */
    private static void lfgAsks(State s) {
        Set<String> live = new HashSet<String>();
        final long id = s.lfgMine;
        for (final com.gummer.launcher.account.Plus.Ask a : s.lfgAsks) {
            final String key = id + "/" + a.nick;
            live.add(key);
            if (askCards.containsKey(key) || !NotifyPrefs.on(NotifyPrefs.INVITE)) continue;
            askCards.put(key, Toasts.news(FunIcon.Kind.HAND, tr("notify.lfgTitle", a.nick), tr("notify.lfg"), 60_000, "party",
                    new String[]{tr("friends.accept"), tr("community.party.no")}, b -> CommunityDock.background(
                            () -> com.gummer.launcher.account.Plus.answer(id, a.nick, b == 0), r -> {
                                if (b == 0) PartyView.open(r == null ? null : r.id);
                            }, CommunityDock::toastError)));
        }
        for (java.util.Iterator<Map.Entry<String, JWindow>> it = askCards.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, JWindow> e = it.next();
            if (live.contains(e.getKey())) continue;
            it.remove();
            if (e.getValue() != null) Toasts.settled(e.getValue());
        }
    }

    /** 22.12.2026 (гаммер вибрав: «Стежити за збіркою»): вийшла нова версія чи автор опублікував нове. */
    private static void follow(State s) {
        for (final com.gummer.launcher.account.Plus.Fresh f : s.followNew) {
            if (!followTold.add(f.k + "/" + f.ref + "/" + f.ver)) continue;
            if (NotifyPrefs.on(NotifyPrefs.FOLLOW)) {
                java.util.List<String> words = com.gummer.launcher.look.Say.titles(f.title);
                if (!f.author()) words.add(f.news);
                com.gummer.launcher.look.Say.once(words, () -> {
                    String title = com.gummer.launcher.look.Say.title(f.title, false), news = post(f.news);
                    String text = f.author() ? title : news.isEmpty() ? tr("notify.followText") : news.length() > 140 ? news.substring(0, 140) + "…" : news;
                    Toasts.news(FunIcon.Kind.ROCKET, f.author() ? tr("notify.followAuthor", f.nick) : tr("notify.followPub", title), text, "pub:" + f.id);
                });
            }
            CommunityDock.background(() -> {
                com.gummer.launcher.account.Plus.followSeen(f);
                return null;
            }, r -> {
            }, ex -> log.log(Level.FINE, "Could not mark the followed build as seen", ex));
        }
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
            mine(s);
            partyCalls(s);
            lfgAsks(s);
            follow(s);
            evening(s);
            lobby(s, old == null || !old.me.equalsIgnoreCase(s.me));
            gift(old, s);
            awards(s);
            joinRequests(s, old == null);
            myRequests(s, old == null);
            worldWaits(s);
            NoteAct.settle(s);
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Friend notices failed", e);
        }
    }

    /**
     * 21.12.2026 (гаммер: «підписка на тему зі сповіщенням про відповідь», «Новини ГаммерКрафту»): нова відповідь у
     * підписаній темі (клік відкриває тему) і нова новина. Лаунчер згорнутий чи йде гра: сповіщення Windows, як особисті.
     */
    private static void forum(State old, State s) {
        Map<Long, Long> before = new HashMap<Long, Long>();
        for (com.gummer.launcher.account.Forum.Fresh f : old.forumNew) before.put(f.tid, f.top);
        for (final com.gummer.launcher.account.Forum.Fresh f : s.forumNew) {
            Long was = before.get(f.tid);
            if (was != null && was >= f.top || !NotifyPrefs.on(NotifyPrefs.FORUM)) continue;
            com.gummer.launcher.look.Say.once(java.util.Collections.singletonList(f.title), () -> ChatNotices.show(FunIcon.Kind.FORUM, tr("notify.forumTitle", post(f.title)),
                    tr("notify.forum", f.nick), "topic:" + f.tid));
        }
        if (s.newsTop > old.newsTop && old.newsTop > 0 && ForumView.newsFresh(s) && NotifyPrefs.on(NotifyPrefs.NEWS)) {
            ChatNotices.show(FunIcon.Kind.STAR, tr("notify.newsTitle"), tr("notify.news"), "news");
        }
    }

    /**
     * 22.12.2026: гравцю видали прикраси. Картка приходить і тоді, коли лаунчер був закритий (до якого часу вже сказано,
     * пам'ятає {@code cos.gift.<нік>}); гардероб перечитується і коли щось забрали.
     */
    private static void gift(State old, final State s) {
        boolean first = old == null || !old.me.equalsIgnoreCase(s.me);
        if (first ? s.gift == 0 : old.cosmetics.equals(s.cosmetics)) return;
        final String key = "cos.gift." + s.me.toLowerCase();
        CommunityDock.background(com.gummer.launcher.account.Cosmetics::mine, m -> {
            if (m == null || String.valueOf(s.gift).equals(com.gummer.launcher.prefs.LauncherPrefs.getString(key, "0"))) return;
            com.gummer.launcher.prefs.LauncherPrefs.set(key, String.valueOf(s.gift));
            ChatNotices.show(FunIcon.Kind.STAR, tr("notify.giftTitle"), tr("notify.gift"), "cos");
        }, ex -> log.log(Level.FINE, "Could not read cosmetics", ex));
    }

    /** 23.12.2026: здобуто значок. До якого часу вже сказано, пам'ятає {@code awards.told.<нік>}; кілька одразу: одна картка. */
    private static void awards(State s) {
        String key = "awards.told." + s.me.toLowerCase();
        long told = Long.parseLong(com.gummer.launcher.prefs.LauncherPrefs.getString(key, "0")), top = told;
        java.util.List<String> fresh = new java.util.ArrayList<String>();
        for (com.gummer.launcher.account.Awards.Award a : s.awards) {
            if (a.at <= told) continue;
            top = Math.max(top, a.at);
            if (ProfileBadges.icon(a.id) != null) fresh.add(a.id);
        }
        if (top == told) return;
        com.gummer.launcher.prefs.LauncherPrefs.set(key, String.valueOf(top));
        if (fresh.isEmpty()) return;
        java.util.List<String> names = new java.util.ArrayList<String>();
        for (String id : fresh) names.add("«" + tr("community.badge." + id) + "»");
        if (fresh.size() == 1) ChatNotices.show(ProfileBadges.icon(fresh.get(0)), tr("notify.awardTitle", names.get(0)), tr("notify.award"), "awards");
        else ChatNotices.show(FunIcon.Kind.TROPHY, tr("notify.awardsTitle", fresh.size()), String.join(", ", names), "awards");
    }

    /** Коментарі, про які картка вже була, а сервер ще не знає, що я їх бачив: «нік/номери». */
    private static final Set<String> mineShown = new HashSet<String>();

    /**
     * 21.12.2026: коментарі до мого і вподобайки за добу. Що я вже бачив, пам'ятає сервер ({@code Hub.seen}), тож картка
     * приходить і про те, що написали, поки лаунчер був закритий. Вимкнене в налаштуваннях теж позначається баченим.
     */
    private static void mine(final State s) {
        final boolean said = !s.mineNew.isEmpty(), likes = s.mineLikes != null && s.mineLikes.count > 0;
        if (!said && !likes) return;
        String who = s.me.toLowerCase() + "/";
        boolean fresh = said && mineShown.add(who + s.mineTopPub + "/" + s.mineTopShot + "/" + s.mineTopWall + "/" + s.mineTopWallSaid);
        boolean sum = likes && mineShown.add(who + "likes/" + s.now / 43200);
        if (!fresh && !sum) return;
        if (fresh && NotifyPrefs.on(NotifyPrefs.COMMENTS)) {
            for (final Friends.Mine m : s.mineNew) {
                String head = "pub".equals(m.kind) ? tr("notify.commentPub", m.title) : "wallc".equals(m.kind) ? tr("notify.commentWallPost", m.title) : tr("shot".equals(m.kind) ? "notify.commentShot" : "notify.commentWall");
                com.gummer.launcher.look.Say.once(java.util.Collections.singletonList(m.text), () -> {
                    String words = post(m.text), text = m.nick + ": " + (words.length() > 140 ? words.substring(0, 140) + "…" : words);
                    ChatNotices.show(FunIcon.Kind.CHAT, head, m.count > 1 ? text + " " + tr("notify.commentMore", m.count - 1) : text, (m.kind.startsWith("wall") ? "" : "said:") + mineAct(m.kind, m.ref, s.me));
                });
            }
        }
        if (sum && NotifyPrefs.on(NotifyPrefs.LIKES)) {
            final Friends.MineLikes l = s.mineLikes;
            String text = l.of > 1 ? tr("notify.likesMany", l.count) : "pub".equals(l.kind) ? tr("notify.likesPub", l.title, l.count) : tr("notify.likesShot", l.count);
            Toasts.news(FunIcon.Kind.HEART, tr("notify.likesTitle"), text, "likes:" + mineAct(l.kind, l.ref, s.me));
        }
        CommunityDock.background(() -> {
            com.gummer.launcher.account.Hub.seen(fresh ? s.mineTopPub : 0, fresh ? s.mineTopShot : 0, fresh ? s.mineTopWall : 0, fresh ? s.mineTopWallSaid : 0, sum);
            return null;
        }, r -> {
        }, ex -> log.log(Level.FINE, "Could not mark comments as seen", ex));
    }

    private static String mineAct(String kind, String ref, String me) {
        return "pub".equals(kind) ? "pub:" + ref : "shot".equals(kind) ? "shot:" + ref : "wall:" + ("wallc".equals(kind) && !ref.isEmpty() ? ref : me);
    }

    /** Запрошення в паті, для яких картку вже показано (id паті і час запрошення -> картка). */
    private static final Map<String, JWindow> partyCards = new HashMap<String, JWindow>();

    /** 20.12.2026: друг кличе в паті: картка з кнопками; запрошення скасували чи відповіли в розділі, картка зникає. */
    private static void partyCalls(State s) {
        Set<String> live = new HashSet<String>();
        for (final Party.Call c : s.partyIn) {
            final String key = c.id + "/" + c.at;
            live.add(key);
            if (partyCards.containsKey(key) || !NotifyPrefs.on(NotifyPrefs.INVITE)) continue;
            String text = c.game == null ? tr("notify.party") : tr("notify.partyGame", PartyView.gameText(c.game));
            partyCards.put(key, Toasts.news(FunIcon.Kind.PARTY, tr("notify.partyTitle", c.from), text, 60_000, "party:" + c.id,
                    new String[]{tr("community.party.join"), tr("community.party.no")}, b -> CommunityDock.background(() -> {
                        Party.answer(c.id, b == 0);
                        return null;
                    }, r -> {
                        if (b == 0) PartyView.open(c.id);
                    }, CommunityDock::toastError)));
        }
        for (java.util.Iterator<Map.Entry<String, JWindow>> it = partyCards.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, JWindow> e = it.next();
            if (live.contains(e.getKey())) continue;
            it.remove();
            if (e.getValue() != null) Toasts.settled(e.getValue());
        }
    }

    private static void said(Friend f) {
        if (!NotifyPrefs.on(NotifyPrefs.MESSAGE) || CommunityDock.reading(f.nick)) return;
        String text = f.lastText.isEmpty() || f.lastMine ? tr("notify.message", f.unread) : BuildShare.plain(f.lastText);
        ChatNotices.show(FunIcon.Kind.CHAT, tr("notify.messageTitle", f.nick), text.length() > 140 ? text.substring(0, 140) + "…" : text, "dm:" + f.nick);
    }

    private static void diff(State old, State s) {
        forum(old, s);
        // автор картки «Шукаю гравців» пустив мене: я вже в його паті, хоч у паті ніхто не кликав
        for (Party p : s.parties) {
            if (old.party(p.id) != null || p.members.size() < 2 || p.iLead() || p.leader() == null) continue;
            boolean called = false; // сам прийняв запрошення: казати нічого
            for (Party.Call c : old.partyIn) called |= c.id.equals(p.id);
            if (!called) Toasts.news(FunIcon.Kind.PARTY, tr("notify.lfgInTitle"), tr("notify.lfgIn", p.leader().nick), "party:" + p.id);
        }
        Set<String> was = new HashSet<String>();
        for (Request r : old.incoming) was.add(r.nick.toLowerCase());
        for (Request r : s.incoming) {
            if (!was.contains(r.nick.toLowerCase()) && NotifyPrefs.on(NotifyPrefs.REQUEST)) Toasts.news(FunIcon.Kind.HAND, tr("notify.requestTitle"), tr("notify.request", r.nick), "req:" + r.nick);
        }
        was.clear();
        for (Invite i : old.invitesIn) was.add(i.id);
        for (Invite i : s.invitesIn) {
            if (!was.contains(i.id) && !i.accepted() && NotifyPrefs.on(NotifyPrefs.INVITE)) Toasts.news(FunIcon.Kind.SEND, tr("notify.inviteTitle", i.nick), tr("notify.invite", i.pack), "calls:" + i.nick);
        }
        Map<String, Friend> before = new HashMap<String, Friend>();
        for (Friend f : old.friends) before.put(f.nick.toLowerCase(), f);
        // 24.12.2026: розмова з модератором чи модератора: не друг, тож попереднього стану може не бути зовсім
        Map<String, Integer> read = new HashMap<String, Integer>();
        for (Friend f : old.former) read.put(f.nick.toLowerCase(), f.unread);
        for (Friend f : s.former) {
            Integer b = read.get(f.nick.toLowerCase());
            if (f.write && f.unread > (b == null ? 0 : b)) said(f);
        }
        for (Friend f : s.friends) {
            Friend b = before.get(f.nick.toLowerCase());
            boolean fresh = worldIsNews(f.nick, f.world != null, b != null && b.world != null, System.currentTimeMillis());
            if (b == null) continue;
            // 18.12.2026: лаунчер згорнутий чи йде гра: сповіщення Windows (ChatNotices), інакше картка як раніше
            // 22.12.2026: у картці одразу текст, а не лише «1 повідомлення»; розмова, що зараз на екрані, без сповіщення
            if (f.unread > b.unread) said(f);
            if (fresh && NotifyPrefs.on(NotifyPrefs.WORLD) && !FriendWait.watching(f.nick) && !asked(s, f.nick) && !waitingWorld.containsKey(f.nick.toLowerCase())) {
                // 30.11.2026 (власник: «адреса другу може надсилатись автоматично?»): якщо ця збірка друга в мене вже є
                // (з минулого запрошення), клік по картці одразу запускає гру і заходить у світ, без вкладки «Друзі»
                final Friend fr = f;
                final Instance have = f.world.pack.isEmpty() ? null : mine(f, f.world.pack);
                String pack = f.world.pack.isEmpty() ? f.world.address : f.world.pack;
                if (have != null) {
                    Toasts.news(FunIcon.Kind.GLOBE, tr("notify.worldTitle", f.nick), tr("notify.worldJoin", pack), "world:" + f.nick, () -> go(have, fr.world.address, fr.nick));
                } else {
                    Toasts.news(FunIcon.Kind.GLOBE, tr("notify.worldTitle", f.nick), tr("notify.world", pack), "calls:" + f.nick);
                }
            }
            if (f.wantUntil > s.now && b.wantUntil <= old.now && NotifyPrefs.on(NotifyPrefs.WANT)) {
                Toasts.news(FunIcon.Kind.PARTY, tr("notify.wantTitle", f.nick), wantWhere(f.wantWhere), "want:" + f.nick);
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
        for (Friend f : s.talks()) if (f.unread > 0) now.append("m:").append(f.nick.toLowerCase()).append(':').append(f.unread).append(',');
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
            for (Friend f : s.talks()) {
                Integer was = seenUnread.get(f.nick.toLowerCase());
                msg += Math.max(0, f.unread - (was == null ? 0 : was));
            }
        }
        String text = awayText(req, inv, msg);
        if (text.isEmpty()) return;
        log.info("Friends while away: " + req + " requests, " + inv + " invites, " + msg + " messages (quiet card)");
        final String act = msg > 0 && req == 0 && inv == 0 ? "dm:" : "people";
        Toasts.quietNews(FunIcon.Kind.FRIENDS, tr("notify.awayTitle"), text, act);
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
            joinEnds.put(a.id, a.expires);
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
                        joinCards.put(ask.id, Toasts.news(FunIcon.Kind.HAND, tr("notify.joinTitle", ask.nick),
                                tr("notify.joinFarLan", ask.nick, ask.pack), ms, "calls:" + ask.nick,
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
                Long end = joinEnds.remove(id);
                JWindow w = joinCards.remove(id);
                if (end != null && s.now < end) Toasts.settled(w); // відповів у «Друзях» чи друг передумав
                else Toasts.close(w); // не встиг відповісти: на дзвіночку залишається
            }
        }
    }

    private static JWindow joinCard(JoinAsk ask, int ms) {
        return Toasts.news(FunIcon.Kind.HAND, tr("notify.joinTitle", ask.nick), tr("notify.join", ask.pack),
                ms, "calls:" + ask.nick, new String[]{tr("notify.joinYes"), tr("notify.joinNo")}, k -> answer(ask, k == 0));
    }

    /**
     * Світ збірки, у якій зараз граю, відкриється лише для домашньої мережі: ні мода для гри через інтернет, ні тунелю
     * лаунчера (27.12.2026, {@link com.gummer.launcher.lan.FriendNet}). Читає диск.
     */
    private static boolean lanOnly(Instance in) {
        return in != null && com.gummer.launcher.manage.FriendPlay.playable(in) && !com.gummer.launcher.lan.FriendNet.armed(in)
                && com.gummer.launcher.manage.FriendPlay.netModIn(in) == null;
    }

    /** 27.12.2026: гра отримала адресу в інтернеті без вікна «Граємо з другом»: показати її сповіщенням з копіюванням. */
    private static final java.util.Map<String, com.gummer.launcher.lan.HostWatch> hosting = new java.util.concurrent.ConcurrentHashMap<String, com.gummer.launcher.lan.HostWatch>();

    private static void showAddress(final Instance in) {
        com.gummer.launcher.lan.HostWatch old = hosting.put(in.getName(), com.gummer.launcher.lan.HostWatch.start(in, (ev, address) -> {
            if (ev == com.gummer.launcher.lan.HostWatch.Event.MOD_CLASH) {
                FriendClash clash = FriendClash.of(in, address);
                SwingUtilities.invokeLater(clash::tell);
            }
            if (ev != com.gummer.launcher.lan.HostWatch.Event.ADDRESS) return;
            SwingUtilities.invokeLater(() -> Toasts.show(FunIcon.Kind.GLOBE, tr("friend.address.title"), tr("friend.address.text", FriendsPanel.withPort(address)),
                    20000, null, com.gummer.launcher.account.ServerAccount.saved() == null || launcher == null ? new String[]{tr("friends.copyAddress")}
                            : new String[]{tr("friends.copyAddress"), tr("community.code.copyLink")}, k -> {
                        if (k == 1) PlayCards.quick(launcher, in);
                        else java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                                .setContents(new java.awt.datatransfer.StringSelection(FriendsPanel.withPort(address)), null);
                    }));
        }));
        if (old != null) old.stop();
    }

    /**
     * 08.12.2026: «Як пустити»: друг далеко, а збірка для гри поруч. Відповідь «setup» (друг одразу бачить причину і може
     * попроситись знову без паузи) і картка з кроками.
     */
    private static void setup(JoinAsk ask, Instance in) {
        joinCards.remove(ask.id);
        background(() -> Friends.act("join_answer", "id", ask.id, "ok", "setup", "lan", "1"),
                () -> Toasts.done(FunIcon.Kind.FRIENDS, tr("notify.joinSetupTitle", ask.nick),
                        tr("notify.joinSetup", in != null ? in.getTitle() : ask.pack)));
    }

    private static void answer(JoinAsk ask, boolean yes) {
        joinCards.remove(ask.id);
        final Instance in = PlayingNow.current();
        // 05.12.2026 (тікет #246): у збірці лише мод для гри поруч (LAN World Plug-n-Play і т. ін.), без e4all / e4mc.
        // Світ відкривається лише для домашньої мережі, адреси для друга немає, і друг «далеко» чекав даремно, а хост
        // бачив «вже йде до тебе». Тепер хост одразу знає, що гру потрібно запустити з «Гри з другом»
        final boolean[] lanOnly = new boolean[1], failed = new boolean[1];
        background(() -> {
            // 08.12.2026: режим збірки йде з відповіддю, і гість одразу знає, чи чекати світ в інтернеті
            if (yes && in != null) {
                // 27.12.2026: запущена гра дістає адресу в інтернеті завжди, а друга з цієї самої мережі його лаунчер
                // проведе навпростець (NearWorld)
                boolean net = com.gummer.launcher.lan.FriendNet.armed(in);
                lanOnly[0] = !net && lanOnly(in);
                failed[0] = !com.gummer.launcher.lan.LanAgent.letIn(in, ask.nick, net);
            }
            if (yes && in != null) Friends.act("join_answer", "id", ask.id, "ok", "1", "lan", lanOnly[0] ? "1" : "0");
            else Friends.act("join_answer", "id", ask.id, "ok", yes ? "1" : "0");
            return null;
        }, () -> {
            if (failed[0]) Toasts.show(FunIcon.Kind.CONFUSED, tr("notify.joinManualTitle"), tr("notify.joinManual"), null);
            if (yes && in != null && !ask.have && launcher != null) {
                // у друга немає цієї збірки: вона їде тим самим шляхом, що і «Запросити в гру»
                FriendInvite.sendForJoin(null, launcher, in, ask.nick);
            }
            // 08.12.2026: друг з тієї самої мережі зайде і в світ лише для мережі: тоді попередження зайве
            if (yes && lanOnly[0] && !Boolean.TRUE.equals(ask.sameNet)) {
                Toasts.show(FunIcon.Kind.CONFUSED, tr("notify.joinLanOnlyTitle"), tr("notify.joinLanOnly", ask.nick), null);
            } else if (yes && (in == null || ask.have || launcher == null)) {
                Toasts.done(FunIcon.Kind.CHECK, tr("notify.joinLetTitle", ask.nick), tr("notify.joinLet"));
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
            else if ("setup".equals(a.state)) Toasts.news(FunIcon.Kind.SUN, tr("notify.joinSetupGuestTitle", a.nick), tr("wait.ask.setup", a.nick), "calls:" + a.nick);
            else if ("no".equals(a.state)) Toasts.news(FunIcon.Kind.SUN, tr("notify.joinNoTitle", a.nick), tr("notify.joinNoText"), "calls:" + a.nick);
            else if ("expired".equals(a.state)) Toasts.news(FunIcon.Kind.SUN, tr("notify.joinLateTitle", a.nick), tr("notify.joinLateText"), "calls:" + a.nick);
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
                    if (!early(in, a.nick, true)) goLan(in, a.nick);
                    return;
                }
            }
            if (!Boolean.TRUE.equals(a.sameNet)) {
                if (say) Toasts.news(FunIcon.Kind.CONFUSED, tr("notify.joinOkTitle", a.nick),
                        tr(Boolean.FALSE.equals(a.sameNet) ? "wait.ask.farLan" : "wait.ask.noWorld", a.nick), "calls:" + a.nick);
                return;
            }
        }
        if (!a.have) {
            if (say) Toasts.news(FunIcon.Kind.SEND, tr("notify.joinOkTitle", a.nick), tr("notify.joinOkPack"), "calls:" + a.nick);
            return;
        }
        Instance in = mine(a.nick, a.pack);
        if (in == null) {
            if (say) Toasts.news(FunIcon.Kind.CONFUSED, tr("notify.joinOkTitle", a.nick), tr("notify.joinOkNoPack"), "calls:" + a.nick);
            return;
        }
        // 27.12.2026 (гаммер: «Ранній старт гри в друга - робимо»): світу ще немає: гра вантажиться вже зараз
        boolean open = false;
        for (Friend x : s.friends) open |= x.nick.equalsIgnoreCase(a.nick) && x.world != null;
        if (!open && early(in, a.nick, false)) {
            if (say) Toasts.news(FunIcon.Kind.PLAY, tr("notify.joinOkTitle", a.nick), tr("notify.joinOkEarly"), "calls:" + a.nick);
            return;
        }
        waitOn(new Waiting(in, a.nick, false, false));
        if (say) Toasts.news(FunIcon.Kind.CHECK, tr("notify.joinOkTitle", a.nick), tr("notify.joinOkWait"), "calls:" + a.nick);
        worldWaits(s);
    }

    /** Друг пустив: щойно його світ з'явився (адреса ретранслятора), запуск і вхід; за 2 хв без адреси підказка. */
    private static void worldWaits(State s) {
        if (closing != null && com.gummer.launcher.util.Uninstall.RUNNING_GAMES.get() == 0) {
            closed(closing);
            closing = null;
        }
        boolean links = false;
        for (Waiting w : waitingWorld.values()) links |= w.link != null;
        if (!links) com.gummer.launcher.account.PlayLink.unwatch(LINK_KEPT);
        if (waitingWorld.isEmpty() && closing == null) waitTick.stop();
        if (waitingWorld.isEmpty() || s == null && !links) return;
        long now = System.currentTimeMillis();
        if (s != null && now - fastAt > WAIT_WORLD_MS - 20_000L) {
            fastAt = now;
            Friends.fastFor(WAIT_WORLD_MS);
        }
        for (String key : new HashSet<String>(waitingWorld.keySet())) {
            Waiting w = waitingWorld.get(key);
            if (w == null) continue;
            Friend f = null;
            if (s != null) for (Friend x : s.friends) if (x.nick.equalsIgnoreCase(key)) f = x;
            com.gummer.launcher.account.PlayLink.Info li = w.link == null ? null : com.gummer.launcher.account.PlayLink.now(w.link);
            if (w.link == null && s == null) continue;
            com.gummer.launcher.account.Friends.World open = li != null ? li.world : f != null ? f.world : null;
            if (w.early) {
                boolean game = com.gummer.launcher.util.Uninstall.RUNNING_GAMES.get() > 0;
                w.ran |= game;
                // адресу вже передано, гру закрито, запуск скасовано чи він так і не почався
                if (!com.gummer.launcher.lan.EarlyJoin.waiting(w.in.getName()) || w.ran && !game || !w.ran && now - w.since > EARLY_START_MS) {
                    if (com.gummer.launcher.lan.EarlyJoin.waiting(w.in.getName())) com.gummer.launcher.lan.EarlyJoin.forget(w.in.getName());
                    waitingWorld.remove(key);
                    if (w.ran && !game) closed(w);
                } else if (w.near) {
                    com.gummer.launcher.lan.EarlyJoin.world(w.in, null);
                } else if (open != null) {
                    com.gummer.launcher.lan.EarlyJoin.world(w.in, open.address);
                } else if (w.ran && (f != null || li != null)) {
                    boolean plays = li != null ? li.game : f.playing != null;
                    w.played |= plays;
                    boolean here = (li != null ? li.online : f.online) && (plays || !w.played);
                    w.gone = here ? 0 : w.gone == 0 ? now : w.gone;
                    // друг пішов: гру гостя закриває агент, а підказка з'явиться, коли вона справді закриється
                    if (w.gone > 0 && now - w.gone > GONE_MS) com.gummer.launcher.lan.EarlyJoin.leave(w.in);
                    if (w.gone > 0 && now - w.gone > GONE_MS) {
                        waitingWorld.remove(key);
                        closing = w;
                    }
                }
            } else if (open != null) {
                waitingWorld.remove(key);
                go(w.in, open.address, w.nick);
            } else if (now - w.since > WAIT_WORLD_MS) {
                waitingWorld.remove(key);
                if (NotifyPrefs.on(NotifyPrefs.JOIN_MINE)) Toasts.news(FunIcon.Kind.CONFUSED, tr("notify.joinNoWorldTitle", w.nick), tr("notify.joinNoWorld"), "calls:" + w.nick);
            }
        }
    }

    /** Друг вийшов: стільки ще чекаємо, бо він міг перезапустити гру чи лаунчер. */
    private static final long GONE_MS = 3 * 60_000L;
    /** Гра, якій сказано закритись: підказка, коли закриється ({@link #closed}). */
    private static Waiting closing;

    /** 27.12.2026 (гаммер: «Чи буде вічно грузити комп?»): гру закрито, бо друг так і не відкрив світ; гравець має знати чому. */
    private static void closed(final Waiting w) {
        CommunityDock.background(() -> com.gummer.launcher.lan.EarlyJoin.closed(w.in), yes -> {
            if (yes) Toasts.news(FunIcon.Kind.CONFUSED, tr("notify.joinClosedTitle", w.nick), tr("notify.joinClosed"), "calls:" + w.nick);
        }, ex -> {
        });
    }

    /** Скільки запуск гри може тривати до самої гри (оновлення збірки, вибір акаунта). */
    private static final long EARLY_START_MS = 15 * 60_000L;

    private static void waitOn(Waiting w) {
        waitingWorld.put(w.nick.toLowerCase(), w);
        fastAt = System.currentTimeMillis();
        Friends.fastFor(WAIT_WORLD_MS);
        waitTick.start();
    }

    /**
     * 27.12.2026: запустити гру, не чекаючи світу друга: він пустив або його запрошення прийнято. Щойно світ відкриється,
     * гра зайде туди сама. false: зараз не можна (інша гра вже йде), лишається звичайне очікування.
     */
    static boolean early(Instance in, String nick, boolean near) {
        return early(in, nick, near, null);
    }

    /** Сервер сказав, що у друга з посиланням щось змінилось: адреса йде в гру одразу, а не за {@link #waitTick}. */
    private static final Runnable LINK_KEPT = () -> SwingUtilities.invokeLater(() -> worldWaits(Friends.state()));

    /** {@code link}: друг дав посилання «Гра з другом», за його світом стежимо через нього. */
    static boolean early(Instance in, String nick, boolean near, com.gummer.launcher.account.PlayLink.Info link) {
        java.util.function.Consumer<Instance> launch = UiHooks.launchInstance;
        if (launch == null || com.gummer.launcher.util.Uninstall.RUNNING_GAMES.get() > 0 || !com.gummer.launcher.lan.LanAgent.canWait(in)) return false;
        com.gummer.launcher.lan.EarlyJoin.manual = (who, address) -> SwingUtilities.invokeLater(() ->
                Toasts.show(FunIcon.Kind.GLOBE, tr("notify.joinEarlyTitle", who), tr("notify.joinEarlyManual", FriendsPanel.withPort(address)), 30000, null,
                        new String[]{tr("friends.copyAddress")}, k -> java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                                .setContents(new java.awt.datatransfer.StringSelection(FriendsPanel.withPort(address)), null)));
        com.gummer.launcher.lan.EarlyJoin.begin(in.getName(), nick, near);
        Waiting w = new Waiting(in, nick, true, near);
        if (link != null) {
            w.link = link.id;
            com.gummer.launcher.account.PlayLink.unwatch(LINK_KEPT);
            com.gummer.launcher.account.PlayLink.watch(link, LINK_KEPT);
        }
        waitOn(w);
        launch.accept(in);
        return true;
    }

    /** Гра вже запущена і чекає світ цього друга. */
    static boolean early(String nick) {
        Waiting w = waitingWorld.get(nick.toLowerCase());
        return w != null && w.early;
    }

    /** 08.12.2026: друг поруч, а світ відкрито лише для мережі: лаунчер знайде світ за ніком, а ні, то вхід через «Гра в мережі». */
    private static void goLan(Instance in, String nick) {
        if (com.gummer.launcher.util.Uninstall.RUNNING_GAMES.get() > 0) {
            if (NotifyPrefs.on(NotifyPrefs.JOIN_MINE)) Toasts.show(FunIcon.Kind.ESC, tr("notify.joinCloseGameTitle"), tr("notify.joinCloseGame", nick), null);
            return;
        }
        java.util.function.Consumer<Instance> launch = UiHooks.launchInstance;
        if (launch == null) return;
        com.gummer.launcher.account.FriendJoin.joinNearOnNextLaunch(in.getName(), nick);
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

    /**
     * 27.12.2026: моя збірка для гри, у яку друг грає зараз, або null. Його лаунчер каже моди збірки: беремо ту, що збігається
     * (і коли обидва поставили той самий модпак самі), а не за назвою, бо з іншими модами у світ не пустить. Старий
     * лаунчер друга модів не каже: як раніше, за назвою з минулого запрошення.
     */
    static Instance mine(Friend f, String pack) {
        if (f.playing == null || com.gummer.launcher.account.BuildId.parse(f.playing.pack) == null || launcher == null) return mine(f.nick, pack);
        String l = f.playing.loader;
        Instance in = com.gummer.launcher.account.BuildId.match(FriendInvite.builds(launcher), f.playing.pack, f.playing.mc,
                "vanilla".equals(l) ? "" : l.matches("fabric|quilt|forge|neoforge") ? l : null);
        if (in != null) FriendJoin.remember(null, f.nick, pack, in.getName());
        return in;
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
