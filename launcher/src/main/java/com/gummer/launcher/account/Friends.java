package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.account.ServerAccount.Login;
import lombok.extern.java.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * 29.11.2026: друзі в лаунчері (міні-соцмережа, «Акаунт ГК» → «Друзі» і «Заявки в друзі»).
 *
 * <p>Поки гравець увійшов в акаунт GummerCraft, лаунчер раз на {@link #PING_SEC} с питає сервер стан
 * ({@code state}): це і є сигнал «лаунчер відкритий» для друзів (зелений кружечок), і відповідь зі списком друзів,
 * заявок і світів друзів. На виході {@code bye}: у друзів одразу червоний.</p>
 *
 * <p>Сервер: {@code launcherSocial.php} на node01 ({@code /api/launcher/s/<дія>}). Чату немає: лише нік, онлайн
 * і (на етапі 2) запрошення в гру.</p>
 */
@Log
public final class Friends {

    public static final int PING_SEC = 45;
    private static final int TIMEOUT_MS = 15000;

    public static final class World {
        public final String address;
        public final String pack;
        public final String mc;

        World(String address, String pack, String mc) {
            this.address = address;
            this.pack = pack;
            this.mc = mc;
        }
    }

    public static final class Friend {
        public final String nick;
        public final boolean online;
        /** Коли лаунчер друга востаннє давав сигнал (с, час сервера), 0 = ще не відкривав (до 27.12.2026 і коли закрив). */
        public final long seen;
        /** Відкритий світ друга (адреса ретранслятора) або null. */
        public final World world;
        /** 29.11.2026: непрочитані особисті повідомлення від цього друга. */
        public int unread;
        /** 29.11.2026: у що грає друг (Main, StalDayZ, своя збірка) або null. */
        public Playing playing;
        /** 29.11.2026: «Хочу грати» до цього часу (с, час сервера), 0: не шукає компанію; де (main, staldayz, own, порожньо). */
        public long wantUntil;
        public String wantWhere = "";
        /**
         * 30.11.2026 (власник: «в повідомленнях нехай аватаркою буде мініатюра голови скіна, а якої - щоб гравець міг сам
         * обрати»): чий скін друг обрав для аватарки: {@code gc} (GummerCraft), {@code dz} (StalDayZ), порожньо: сам
         * лаунчер ({@link FriendHeads}: GummerCraft, якщо там є свій скін, інакше StalDayZ). {@code uuid}: для сервера скінів.
         */
        public String avatar = "", uuid = "";
        /** 21.12.2026: час останнього особистого з цим другом у будь-який бік (с, час сервера), 0: не листувались або старий сервер. */
        public long last;
        /** 22.12.2026: останнє повідомлення для списку розмов: текст, чи це картинка, чи написав я, чи прочитано. */
        public String lastText = "";
        public boolean lastPic, lastMine, lastSeen;
        /** 23.12.2026: вже не друг, але переписка залишилась: лише читання ({@link State#former}). */
        public boolean former;
        /**
         * 24.12.2026 (гаммер: «Модератору може написати будь-хто, і модератор теж може написати будь-кому»): не друг, але
         * писати можна, бо він модератор ({@link #mod}) або модератор я. Такі приходять у {@link State#former}.
         */
        public boolean write, mod;

        /** Розмова, якої на сервері ще немає: з модератором або модератора з гравцем. */
        public static Friend stranger(String nick, String uuid, String avatar, boolean mod) {
            Friend f = new Friend(nick, false, 0, null);
            f.former = f.write = true;
            f.mod = mod;
            f.avatar = avatar == null ? "" : avatar;
            f.uuid = uuid == null ? "" : uuid;
            if (f.uuid.isEmpty()) f.uuid = offline(nick);
            return f;
        }

        Friend(String nick, boolean online, long seen, World world) {
            this.nick = nick;
            this.online = online;
            this.seen = seen;
            this.world = world;
        }
    }

    public static final class Request {
        public final String nick;
        public final long at;
        /** 22.12.2026: скільки в нас спільних друзів. */
        public int common;

        Request(String nick, long at) {
            this.nick = nick;
            this.at = at;
        }
    }

    /** 29.11.2026, етап 2: запрошення в гру. */
    public static final class Invite {
        public final String id;
        /** хто кличе (для вхідних) або кого покликали (для своїх) */
        public final String nick;
        public final String pack;
        public final String packId;
        public final String mc;
        public final String loader;
        public final long created;
        public final long expires;
        /** pending, accepted, declined */
        public final String state;
        /** лаунчер того, хто кличе, відкритий (лише вхідні) */
        public final boolean online;
        /** відкритий світ того, хто кличе, або null (лише вхідні) */
        public final World world;
        /** етап 3: збірку завантажено на сервер і її можна скачати */
        public boolean packReady;
        public long packSize;
        public String packSha = "";
        /** етап 3 (свої запрошення): друг уже скачав збірку */
        public boolean downloaded;

        public Invite(String id, String nick, String pack, String packId, String mc, String loader, long created, long expires,
               String state, boolean online, World world) {
            this.id = id;
            this.nick = nick;
            this.pack = pack;
            this.packId = packId;
            this.mc = mc;
            this.loader = loader;
            this.created = created;
            this.expires = expires;
            this.state = state;
            this.online = online;
            this.world = world;
        }

        public boolean accepted() {
            return "accepted".equals(state);
        }
    }

    /** 29.11.2026: у що грає гравець; kind: {@code main}, {@code staldayz}, {@code own} (своя збірка). */
    public static final class Playing {
        public final String kind, title, ver, mc, loader;
        /** 27.12.2026: номер і моди своєї збірки ({@link BuildId#packId}) або порожньо (старий лаунчер друга). */
        public String pack = "";

        public Playing(String kind, String title, String ver, String mc, String loader) {
            this.kind = kind;
            this.title = title == null ? "" : title;
            this.ver = ver == null ? "" : ver;
            this.mc = mc == null ? "" : mc;
            this.loader = loader == null ? "" : loader;
        }

        public boolean own() {
            return "own".equals(kind);
        }

        String json() {
            com.fasterxml.jackson.databind.node.ObjectNode o = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
            o.put("kind", kind).put("title", title).put("ver", ver).put("mc", mc).put("loader", loader);
            if (!pack.isEmpty()) o.put("pack", pack);
            return o.toString();
        }

        public static Playing of(JsonNode n) {
            if (n == null || !n.isObject() || n.path("kind").asText("").isEmpty()) return null;
            Playing p = new Playing(n.path("kind").asText(), n.path("title").asText(""), n.path("ver").asText(""), n.path("mc").asText(""),
                    n.path("loader").asText(""));
            p.pack = n.path("pack").asText("");
            return p;
        }
    }

    /** 29.11.2026: запит «Попроситись у гру» (до мене: від {@code nick}; мій: до {@code nick}). */
    public static final class JoinAsk {
        public final String id, nick, pack;
        /** У того, хто проситься, вже є ця збірка (з минулого запрошення). */
        public final boolean have;
        public final long created, expires, answered;
        /** pending, ok, no, cancel, expired, setup (хост пішов налаштовувати гру через інтернет) */
        public final String state;
        /**
         * 08.12.2026 (тікети #308, #309): з однієї публічної адреси хост і гість (одна мережа), null: сервер не знає
         * (старий сервер, IPv4 проти IPv6). Хосту: зараз; гостю: на момент відповіді.
         */
        public Boolean sameNet;
        /** 08.12.2026: гостю: збірка хоста лише для гри поруч (LAN), null: старий лаунчер хоста. */
        public Boolean hostLan;

        JoinAsk(String id, String nick, String pack, boolean have, long created, long expires, String state, long answered) {
            this.id = id;
            this.nick = nick;
            this.pack = pack;
            this.have = have;
            this.created = created;
            this.expires = expires;
            this.state = state;
            this.answered = answered;
        }
    }

    public static final class State {
        /** 29.11.2026: стан з диска (до першої відповіді сервера); сповіщення його не беруть за точку відліку. */
        public boolean cached;
        public final String me;
        /** Час сервера (с) на момент відповіді: «був N хв тому» рахується від нього, а не від годинника ПК. */
        public final long now;
        public final List<Friend> friends;
        public final List<Request> incoming;
        public final List<Request> outgoing;
        /** Куди мене покликали. */
        public final List<Invite> invitesIn;
        /** Кого покликав я. */
        public final List<Invite> invitesOut;
        /**
         * 29.11.2026: відбиток стану (відповідь сервера без {@code now} плюс хвилина): однаковий відбиток означає, що
         * вікно нічого не перебудовує (раніше кожна відповідь заново будувала списки, і вікно «скакало»).
         */
        public String key = "";
        /** 29.11.2026: запити «Попроситись у гру» до мене (живі) і мої (за 10 хв). */
        public List<JoinAsk> joinIn = Collections.emptyList(), joinOut = Collections.emptyList();
        /** 29.11.2026: моє «Хочу грати» до цього часу (с), 0: вимкнено. */
        public long wantUntil;
        /** 30.11.2026: моя аватарка для друзів ({@code gc}, {@code dz}, порожньо: сам лаунчер), див. {@link Friend#avatar}. */
        public String avatar = "";
        /** 20.12.2026: мої приватні лоббі (останнє, куди прийшов, перше) і куди мене кличуть. */
        public List<Party> parties = Collections.emptyList();
        public List<Party.Call> partyIn = Collections.emptyList();
        /** Номер найновішої події друзів у стрічці (лічильник на смузі). */
        public long feedTop;
        /** 21.12.2026: форум: тем з новими відповідями серед моїх підписок, до трьох таких тем і номер найновішої новини. */
        public int forumUnread;
        public List<Forum.Fresh> forumNew = Collections.emptyList();
        public long newsTop;
        /** 22.12.2026: прикраси: мітка моїх прав (міняється, коли щось видали чи забрали) і коли видали востаннє (с). */
        public String cosmetics = "";
        public long gift;
        /** 23.12.2026: значки, здобуті за останні 14 днів. */
        public List<Awards.Award> awards = Collections.emptyList();
        /**
         * 21.12.2026 (гаммер схвалив: «Автор дізнається про коментарі та вподобайки»): нові коментарі до моїх публікацій,
         * скріншотів і на моїй стіні (сервер пам'ятає, що я вже бачив: {@link Hub#seen}), до яких номерів вони, і
         * вподобайки за добу одним підсумком (null: немає).
         */
        public List<Mine> mineNew = Collections.emptyList();
        public int mineTotal;
        public long mineTopPub, mineTopShot, mineTopWall, mineTopWallSaid;
        public MineLikes mineLikes;
        /** 22.12.2026: нове в збірках і авторів, за якими стежу; хто проситься в мою картку «Шукаю гравців»; її номер (0: немає). */
        public List<Plus.Fresh> followNew = Collections.emptyList();
        public List<Plus.Ask> lfgAsks = Collections.emptyList();
        public long lfgMine;
        /** 22.12.2026: публічні лоббі: що нового для мене як господаря чи гостя. */
        public Lobby.News lobby = Lobby.News.NONE;
        /** 22.12.2026: я приховую «прочитано» (і сам його не бачу). */
        public boolean hideRead;
        /** 23.12.2026 (гаммер: «чати навіть з колишніми друзями видаляти не треба»): з ким є переписка, але вже не друзі. */
        public List<Friend> former = Collections.emptyList();

        State(String me, long now, List<Friend> friends, List<Request> incoming, List<Request> outgoing,
              List<Invite> invitesIn, List<Invite> invitesOut) {
            this.me = me;
            this.now = now;
            this.friends = friends;
            this.incoming = incoming;
            this.outgoing = outgoing;
            this.invitesIn = invitesIn;
            this.invitesOut = invitesOut;
        }

        /** Моє приватне лоббі з цим номером або null. */
        public Party party(String id) {
            for (Party p : parties) if (p.id.equals(id)) return p;
            return null;
        }

        /** Усього непрочитаних особистих повідомлень від друзів. */
        public int unreadMessages() {
            int n = 0;
            for (Friend f : talks()) n += f.unread;
            return n;
        }

        /** Усі, з ким можна листуватись і вже є про що: друзі та розмови з модератором чи модератора. */
        public List<Friend> talks() {
            List<Friend> out = new ArrayList<Friend>(friends);
            for (Friend f : former) if (f.write) out.add(f);
            return out;
        }

        /** Нові запрошення, на які ще не відповіли. */
        public int pendingInvites() {
            int n = 0;
            for (Invite i : invitesIn) if (!i.accepted()) n++;
            return n;
        }
    }

    private static volatile ServerAccount api;
    private static volatile State last;
    /** Остання помилка оновлення (код {@link ServerAccount.AccountException}) або null. */
    private static volatile String lastError;
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();
    private static ScheduledExecutorService exec;
    private static volatile boolean byeSent;
    /** Мій відкритий світ (з логу гри, {@link WorldWatch}) або null. */
    private static volatile World myWorld;

    private Friends() {
    }

    /** Запуск з лаунчера: фонове оновлення раз на {@link #PING_SEC} с і {@code bye} при виході. */
    public static synchronized void start(Properties launcherProperties) {
        start(launcherProperties, null);
    }

    /**
     * 29.11.2026 (власник: «перша підгрузка занадто довга - на секунду немає ніякої інформації»): останній стан друзів
     * ще й на диску ({@code <лаунчер>/account-cache/friends.json}), тож вкладки «Друзі», «Заявки», «Повідомлення»
     * заповнені одразу після запуску, а свіже з сервера приходить за мить і замінює його. Перше опитування одразу, а
     * не через 2 с.
     */
    public static synchronized void start(Properties launcherProperties, java.io.File baseDir) {
        if (exec != null) return;
        api = new ServerAccount(launcherProperties);
        diskFile = baseDir == null ? null : new java.io.File(new java.io.File(baseDir, "account-cache"), "friends.json");
        exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "GummerCraft friends");
            t.setDaemon(true);
            return t;
        });
        exec.execute(Friends::loadDisk);
        exec.scheduleWithFixedDelay(Friends::poll, 0, PING_SEC, TimeUnit.SECONDS);
        Runtime.getRuntime().addShutdownHook(new Thread(Friends::bye, "GummerCraft friends bye"));
    }

    public static State state() {
        return last;
    }

    public static String lastError() {
        return lastError;
    }

    public static void addListener(Runnable r) {
        listeners.add(r);
    }

    public static void removeListener(Runnable r) {
        listeners.remove(r);
    }

    /** Оновити зараз (після входу, виходу, своєї дії). Не блокує. */
    public static void refreshNow() {
        ScheduledExecutorService e = exec;
        // 29.11.2026: кілька викликів поспіль (вікно, три списки, розмова) дають один запит, а не чотири
        if (e == null || !pollQueued.compareAndSet(false, true)) return;
        e.execute(() -> {
            pollQueued.set(false);
            poll();
        });
    }

    private static final java.util.concurrent.atomic.AtomicBoolean pollQueued = new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * 27.12.2026 (журнал сервера: у п'яти господарів світ зникав у друзів кожні 45 с): в одного гравця бувають відкриті два
     * лаунчери, а «світу немає» і «не граю» слав кожен, тож другий стирав те, що сказав перший. Тепер лаунчер каже «немає»
     * лише про те, що сам і сказав; «не граю» ще раз після входу, на випадок, що минулий лаунчер закрито силою.
     */
    static final class Said {
        private String nick = "";
        private boolean world, playing;

        synchronized String[] next(String who, World w, String play, String worldTo) {
            forget(who);
            List<String> kv = new ArrayList<String>(java.util.Arrays.asList("party", "1", "wc", "1"));
            if (w != null) kv.addAll(java.util.Arrays.asList("world", w.address, "world_pack", w.pack, "world_mc", w.mc, "world_to", worldTo));
            else if (world) kv.addAll(java.util.Arrays.asList("world", "-"));
            if (playing || !"-".equals(play)) kv.addAll(java.util.Arrays.asList("playing", play));
            return kv.toArray(new String[0]);
        }

        synchronized void sent(String who, World w, String play) {
            forget(who);
            world = w != null;
            playing = !"-".equals(play);
        }

        /** Чи є що прибирати з сервера, коли лаунчер закривається. */
        synchronized boolean any() {
            return world || playing;
        }

        private void forget(String who) {
            if (who.equals(nick)) return;
            nick = who;
            world = false;
            playing = true;
        }
    }

    private static final Said SAID = new Said();

    /**
     * Дія з вікна (add, answer, cancel, remove) у потоці виклику; після неї стан оновлюється у фоні.
     *
     * @throws ServerAccount.AccountException з кодом сервера ({@code friend_unknown}, {@code friend_sent}...)
     */
    public static JsonNode act(String action, String... kv) throws IOException {
        Login l = ServerAccount.saved();
        if (l == null) throw new ServerAccount.AccountException("token_invalid", 0, null);
        ServerAccount a = api != null ? api : new ServerAccount(null);
        try {
            return a.social(l, action, TIMEOUT_MS, kv);
        } finally {
            refreshNow();
        }
    }

    /**
     * 30.11.2026: моя аватарка для друзів: {@code gc} (GummerCraft), {@code dz} (StalDayZ), порожньо: сам лаунчер. У потоці
     * виклику (мережа), стан оновлюється у фоні; друзі побачать з наступним своїм оновленням (до {@link #PING_SEC} с).
     */
    public static void setAvatar(String choice) throws IOException {
        act("avatar", "avatar", "gc".equals(choice) || "dz".equals(choice) ? choice : "");
    }

    /**
     * 29.11.2026: запит без негайного оновлення стану (повідомлення: розмова опитується раз на кілька секунд, а стан
     * друзів і далі раз на {@link #PING_SEC} с).
     */
    public static JsonNode ask(String action, String... kv) throws IOException {
        Login l = ServerAccount.saved();
        if (l == null) throw new ServerAccount.AccountException("token_invalid", 0, null);
        ServerAccount a = api != null ? api : new ServerAccount(null);
        return a.social(l, action, TIMEOUT_MS, kv);
    }

    /** Те саме, коли сервер відповідає довго (MineSkin підписує скін до 80 с). */
    static JsonNode askLong(String action, String... kv) throws IOException {
        Login l = ServerAccount.saved();
        if (l == null) throw new ServerAccount.AccountException("token_invalid", 0, null);
        ServerAccount a = api != null ? api : new ServerAccount(null);
        return a.social(l, action, 90000, kv);
    }

    private static void poll() {
        Login l = ServerAccount.saved();
        if (l == null || api == null) {
            if (last != null || l == null) dropDisk();
            set(null, null);
            return;
        }
        try {
            World w = myWorld;
            // 29.11.2026: у що я граю (друзі бачать «Грає на Main»), якщо гравець не вимкнув це в «Друзях»
            Playing pl = myPlaying;
            String playing = pl != null && showPlaying() ? pl.json() : "-";
            JsonNode n = api.social(l, "state", TIMEOUT_MS, SAID.next(l.nick, w, playing, w == null ? "" : worldTo()));
            SAID.sent(l.nick, w, playing);
            byeSent = false;
            State fresh = parse(n);
            set(fresh, null);
            Lobby.host(w, fresh); // 22.12.2026: світ відкрився, сервер ще не знає, чия це сторінка
            saveDisk(l.nick, n);
        } catch (ServerAccount.AccountException e) {
            // недійсний токен: ServerAccount уже забув вхід, список зникне
            if (e.isTokenInvalid()) dropDisk();
            set(e.isTokenInvalid() ? null : last, e.code);
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Friends state failed", e);
            set(last, "network");
        }
        // 29.11.2026: поки чекаємо відповіді на «Попроситись у гру» чи адресу світу друга, стан раз на 5 с.
        // 19.12.2026: з живим з'єднанням Push відповідь друга і його світ приходять підказкою «me», опитувати не треба
        ScheduledExecutorService e = exec;
        if (e != null && !Push.authed() && System.currentTimeMillis() < fastUntil && fastQueued.compareAndSet(false, true)) {
            e.schedule(() -> {
                fastQueued.set(false);
                poll();
            }, FAST_SEC, TimeUnit.SECONDS);
        }
    }

    static final int FAST_SEC = 5;
    private static volatile long fastUntil;
    private static final java.util.concurrent.atomic.AtomicBoolean fastQueued = new java.util.concurrent.atomic.AtomicBoolean();
    /** 29.11.2026: у що я граю зараз (з {@code LaunchProcessHandler}) або null. */
    private static volatile Playing myPlaying;
    public static final String SHOW_PLAYING = "friends.showPlaying";

    /** Оновлювати стан частіше (раз на {@link #FAST_SEC} с) наступні {@code ms} мс. */
    public static void fastFor(long ms) {
        fastUntil = Math.max(fastUntil, System.currentTimeMillis() + ms);
        refreshNow();
    }

    // ------------------------------------------------------------------ кому видно мій світ (30.11.2026)

    /**
     * 30.11.2026 (власник: «перемикач "Зайти можуть усі друзі" та "Зайти можуть лише обрані друзі" ... бо ще весь
     * френдлист попреться»): кому сервер показує адресу мого відкритого світу. Запрошення («Покликати друга») світ
     * показують і так: туди кличуть явно.
     */
    public static final String WORLD_ONLY_CHOSEN = "friends.worldOnlyChosen", WORLD_CHOSEN = "friends.worldChosen";

    public static boolean worldOnlyChosen() {
        return com.gummer.launcher.prefs.LauncherPrefs.getBoolean(WORLD_ONLY_CHOSEN, false);
    }

    /** Обрані друзі (ніки в нижньому регістрі). */
    public static java.util.Set<String> worldChosen() {
        java.util.Set<String> out = new java.util.TreeSet<String>();
        for (String n : com.gummer.launcher.prefs.LauncherPrefs.getString(WORLD_CHOSEN, "").split(",")) {
            if (!n.trim().isEmpty()) out.add(n.trim().toLowerCase(java.util.Locale.ROOT));
        }
        return out;
    }

    /** Зберегти вибір і одразу сказати серверу (друзі побачать з наступним своїм оновленням). */
    public static void setWorldWho(boolean onlyChosen, java.util.Collection<String> chosen) {
        com.gummer.launcher.prefs.LauncherPrefs.set(WORLD_ONLY_CHOSEN, onlyChosen);
        if (chosen != null) {
            java.util.Set<String> set = new java.util.TreeSet<String>();
            for (String n : chosen) if (n != null && !n.trim().isEmpty()) set.add(n.trim().toLowerCase(java.util.Locale.ROOT));
            com.gummer.launcher.prefs.LauncherPrefs.set(WORLD_CHOSEN, String.join(",", set));
        }
        refreshNow();
    }

    /** Для сервера: {@code *} усім друзям, інакше ніки через кому (порожньо: нікому). */
    static String worldTo() {
        return worldOnlyChosen() ? String.join(",", worldChosen()) : "*";
    }

    /** Показувати друзям, у що я граю (галочка в «Друзях», типово так). */
    public static boolean showPlaying() {
        return com.gummer.launcher.prefs.LauncherPrefs.getBoolean(SHOW_PLAYING, true);
    }

    /** Гра почалась ({@code p}) чи закрилась ({@code null}): друзі побачать після найближчого оновлення, його запускаємо одразу. */
    public static void setPlaying(Playing p) {
        myPlaying = p;
        refreshNow();
        Community.gameChanged(); // 18.12.2026: лічильник «у грі» одразу, а не за хвилину
    }

    public static Playing myPlaying() {
        return myPlaying;
    }

    static State parse(JsonNode n) {
        State s = parseState(n);
        JsonNode copy = n.deepCopy();
        if (copy.isObject()) ((com.fasterxml.jackson.databind.node.ObjectNode) copy).remove("now");
        s.key = copy.toString() + "|" + s.now / 60;
        return s;
    }

    private static List<Friend> people(JsonNode arr) {
        List<Friend> friends = new ArrayList<Friend>();
        for (JsonNode f : arr) {
            JsonNode w = f.path("world");
            World world = w.isObject() && !w.path("address").asText("").isEmpty()
                    ? new World(w.path("address").asText(), w.path("pack").asText(""), w.path("mc").asText(""))
                    : null;
            friends.add(new Friend(f.path("nick").asText(""), f.path("online").asBoolean(false), f.path("seen").asLong(0), world));
            Friend fr = friends.get(friends.size() - 1);
            Cosmetics.learn(fr.nick, Community.badgesOf(f.path("b"))); // рамка і шапка аватарки
            fr.unread = f.path("unread").asInt(0);
            fr.last = f.path("last").asLong(0);
            JsonNode lm = f.path("lm");
            fr.lastText = lm.path("text").asText("");
            fr.lastPic = lm.path("img").asBoolean(false);
            fr.lastMine = lm.path("mine").asBoolean(false);
            fr.lastSeen = lm.path("seen").asBoolean(false);
            fr.playing = Playing.of(f.path("playing"));
            fr.wantUntil = f.path("want").path("until").asLong(0);
            fr.wantWhere = f.path("want").path("where").asText("");
            fr.avatar = f.path("avatar").asText("");
            fr.write = f.path("write").asBoolean(false);
            fr.mod = f.path("mod").asBoolean(false);
            // сервер друзів до 30.11 UUID не шле: офлайн-UUID з ніку (так його рахують AuthMe і сервери скінів)
            fr.uuid = f.path("uuid").asText("");
            if (fr.uuid.isEmpty() && !fr.nick.isEmpty()) {
                fr.uuid = offline(fr.nick);
            }
        }
        return friends;
    }

    private static String offline(String nick) {
        return java.util.UUID.nameUUIDFromBytes(("OfflinePlayer:" + nick).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    private static State parseState(JsonNode n) {
        List<Friend> friends = people(n.path("friends")), former = people(n.path("former"));
        for (Friend f : former) f.former = true;
        State s = new State(n.path("me").asText(""), n.path("now").asLong(System.currentTimeMillis() / 1000L),
                Collections.unmodifiableList(friends), requests(n.path("incoming")), requests(n.path("outgoing")),
                invites(n.path("invites_in"), "from"), invites(n.path("invites_out"), "to"));
        s.joinIn = joins(n.path("join_in"), "from");
        s.joinOut = joins(n.path("join_out"), "to");
        s.wantUntil = n.path("want").path("until").asLong(0);
        s.avatar = n.path("avatar").asText("");
        s.parties = Party.list(n.path("parties"));
        s.lobby = Lobby.News.of(n.path("lobby"));
        s.partyIn = Party.calls(n.path("party_in"));
        s.feedTop = n.path("feed_top").asLong(0);
        s.forumUnread = n.path("forum_unread").asInt(0);
        s.forumNew = Forum.fresh(n.path("forum_new"));
        s.newsTop = n.path("news_top").asLong(0);
        s.cosmetics = n.path("cos").path("v").asText("");
        s.gift = n.path("cos").path("got").asLong(0);
        s.awards = Awards.parse(n.path("aw"));
        s.mineTotal = n.path("mine_total").asInt(0);
        List<Mine> mine = new ArrayList<Mine>();
        for (JsonNode m : n.path("mine_new")) mine.add(new Mine(m));
        s.mineNew = Collections.unmodifiableList(mine);
        s.mineTopPub = n.path("mine_top").path("c").asLong(0);
        s.mineTopShot = n.path("mine_top").path("s").asLong(0);
        s.mineTopWall = n.path("mine_top").path("w").asLong(0);
        s.mineTopWallSaid = n.path("mine_top").path("wc").asLong(0);
        s.mineLikes = n.path("mine_likes").isObject() ? new MineLikes(n.path("mine_likes")) : null;
        s.followNew = Plus.fresh(n.path("follow_new"));
        s.lfgAsks = Plus.asks(n.path("lfg_asks"));
        s.lfgMine = n.path("lfg_mine").asLong(0);
        s.hideRead = n.path("hide_read").asBoolean(false);
        s.former = Collections.unmodifiableList(former);
        return s;
    }

    /** Нові коментарі до одного мого: публікації ({@code pub}), скріншота ({@code shot}), на стіні ({@code wall}) чи під записом на ній ({@code wallc}, {@link #ref}: чия стіна). */
    public static final class Mine {
        public final String kind, ref, title, nick, text;
        /** Скільки нових; {@link #nick} і {@link #text} з останнього. */
        public final int count;

        Mine(JsonNode n) {
            kind = n.path("k").asText("");
            ref = n.path("ref").asText("");
            title = n.path("title").asText("");
            nick = n.path("nick").asText("");
            text = n.path("text").asText("");
            count = n.path("n").asInt(1);
        }
    }

    /** Вподобайки за добу: скільки, на скількох публікаціях і скріншотах, і де їх найбільше. */
    public static final class MineLikes {
        public final int count, of;
        public final String kind, ref, title;

        MineLikes(JsonNode n) {
            count = n.path("n").asInt(0);
            of = n.path("of").asInt(1);
            kind = n.path("k").asText("");
            ref = n.path("ref").asText("");
            title = n.path("title").asText("");
        }
    }

    private static Boolean tri(JsonNode n) {
        return n.isBoolean() ? Boolean.valueOf(n.asBoolean()) : null;
    }

    private static List<JoinAsk> joins(JsonNode arr, String nickField) {
        List<JoinAsk> out = new ArrayList<JoinAsk>();
        for (JsonNode j : arr) {
            out.add(new JoinAsk(j.path("id").asText(""), j.path(nickField).asText(""), j.path("pack").asText(""), j.path("have").asBoolean(false),
                    j.path("created").asLong(0), j.path("expires").asLong(0), j.path("state").asText("pending"), j.path("answered").asLong(0)));
            JoinAsk last = out.get(out.size() - 1);
            last.sameNet = tri(j.path("same_net"));
            last.hostLan = tri(j.path("host_lan"));
        }
        return Collections.unmodifiableList(out);
    }

    private static List<Invite> invites(JsonNode arr, String nickField) {
        List<Invite> out = new ArrayList<Invite>();
        for (JsonNode i : arr) {
            JsonNode w = i.path("world");
            World world = w.isObject() && !w.path("address").asText("").isEmpty()
                    ? new World(w.path("address").asText(), w.path("pack").asText(""), w.path("mc").asText(""))
                    : null;
            out.add(new Invite(i.path("id").asText(""), i.path("nick").asText(i.path(nickField).asText("")), i.path("pack").asText(""),
                    i.path("pack_id").asText(""), i.path("mc").asText(""), i.path("loader").asText(""), i.path("created").asLong(0),
                    i.path("expires").asLong(0), i.path("state").asText("pending"), i.path("online").asBoolean(false), world));
            Invite last = out.get(out.size() - 1);
            last.packReady = i.path("pack_ready").asBoolean(false);
            last.packSize = i.path("pack_size").asLong(0);
            last.packSha = i.path("pack_sha").asText("");
            last.downloaded = i.path("downloaded").asBoolean(false);
        }
        return Collections.unmodifiableList(out);
    }

    /**
     * Мій світ відкрито через ретранслятор (адреса з логу гри) або закрито ({@code address == null}). Друзі
     * бачать адресу після найближчого оновлення: його запускаємо одразу.
     */
    public static void setMyWorld(String address, String pack, String mc) {
        World w = address == null ? null : new World(address, pack == null ? "" : pack, mc == null ? "" : mc);
        World old = myWorld;
        if (old == null ? w == null : w != null && old.address.equals(w.address)) return;
        myWorld = w;
        log.info(w == null ? "Friends: my world closed" : "Friends: my world is open at " + w.address);
        refreshNow();
    }

    /** Для {@link FriendTransfer}: той самий клієнт API, що і для стану. */
    static ServerAccount api() {
        return api != null ? api : new ServerAccount(null);
    }

    public static World myWorld() {
        return myWorld;
    }

    private static List<Request> requests(JsonNode arr) {
        List<Request> out = new ArrayList<Request>();
        for (JsonNode r : arr) {
            Request q = new Request(r.path("nick").asText(""), r.path("at").asLong(0));
            q.common = r.path("common").asInt(0);
            out.add(q);
        }
        return Collections.unmodifiableList(out);
    }

    // ------------------------------------------------------------------ диск (29.11.2026)

    private static volatile java.io.File diskFile;
    /** Скільки хвилин збережений стан вважається свіжим: старший показується з усіма друзями «не в мережі». */
    private static final long DISK_FRESH_SEC = 180, DISK_MAX_SEC = 7 * 24 * 3600L;

    /** Збережений стан, якщо ще нічого свіжого: лише свій нік, без запитів у гру, «Хоче грати» лише ще чинне. */
    private static void loadDisk() {
        java.io.File f = diskFile;
        Login l = ServerAccount.saved();
        if (f == null || l == null || !f.isFile() || last != null) return;
        try {
            JsonNode m = new com.fasterxml.jackson.databind.ObjectMapper().readTree(f);
            if (!l.nick.equalsIgnoreCase(m.path("nick").asText("")) || !m.path("state").isObject()) return;
            long now = System.currentTimeMillis() / 1000L, age = now - m.path("at").asLong(0);
            if (age < 0 || age > DISK_MAX_SEC) return;
            com.fasterxml.jackson.databind.node.ObjectNode n = (com.fasterxml.jackson.databind.node.ObjectNode) m.path("state").deepCopy();
            n.put("now", now);
            n.remove("join_in");
            n.remove("join_out");
            n.remove("parties");
            n.remove("lobby");
            n.remove("party_in");
            n.remove("follow_new");
            n.remove("lfg_asks");
            n.remove("lfg_mine");
            if (n.path("want").path("until").asLong(0) <= now) n.remove("want");
            for (JsonNode fr : n.path("friends")) {
                com.fasterxml.jackson.databind.node.ObjectNode o = (com.fasterxml.jackson.databind.node.ObjectNode) fr;
                if (o.path("want").path("until").asLong(0) <= now) o.putNull("want");
                if (age > DISK_FRESH_SEC) {
                    // давній стан: хто був у мережі, той зараз невідомо, тож «не в мережі» до свіжого
                    o.put("online", false);
                    o.putNull("playing");
                    o.putNull("world");
                }
            }
            State s = parse(n);
            s.cached = true;
            synchronized (Friends.class) {
                if (last != null) return; // мережа встигла першою
            }
            set(s, null);
            log.info("Friends state from disk, " + age + " s old");
        } catch (IOException | RuntimeException e) {
            log.log(Level.INFO, "Friends disk cache unreadable", e);
        }
    }

    private static void saveDisk(String nick, JsonNode state) {
        java.io.File f = diskFile;
        if (f == null) return;
        try {
            com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper();
            com.fasterxml.jackson.databind.node.ObjectNode m = om.createObjectNode();
            m.put("nick", nick);
            m.put("at", System.currentTimeMillis() / 1000L);
            m.set("state", state);
            f.getParentFile().mkdirs();
            java.io.File tmp = new java.io.File(f.getPath() + ".tmp");
            java.nio.file.Files.write(tmp.toPath(), om.writeValueAsBytes(m));
            java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Friends disk cache not saved", e);
        }
    }

    private static void dropDisk() {
        java.io.File f = diskFile;
        if (f != null && f.isFile() && !f.delete()) log.fine("Friends disk cache not deleted");
    }

    private static void set(State s, String error) {
        // 01.12.2026: голови друзів з диска в пам'ять ще до того, як вікно намалює список (див. FriendHeads.prefetch)
        if (s != null) {
            try {
                FriendHeads.prefetch(s.friends);
            } catch (RuntimeException e) {
                log.log(Level.FINE, "Friend heads prefetch failed", e);
            }
        }
        last = s;
        lastError = error;
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (RuntimeException e) {
                log.log(Level.INFO, "Friends listener failed", e);
            }
        }
    }

    /** Лаунчер закривається: у друзів одразу «закритий» (без цього червоний буде за ~100 с). Не довше 3 с. */
    public static void bye() {
        Login l = ServerAccount.saved();
        if (l == null || api == null || byeSent || !SAID.any()) return;
        byeSent = true;
        try {
            api.social(l, "bye", 3000);
        } catch (IOException | RuntimeException ignored) {
            // нема мережі: сервер сам покаже «закритий» за ~100 с
        }
    }

    /** Вийшов з акаунта: попрощатись старим токеном до того, як його забудуть. */
    public static void signingOut() {
        final Login l = ServerAccount.saved();
        final ServerAccount a = api;
        if (l != null && a != null) {
            Thread t = new Thread(() -> {
                try {
                    a.social(l, "bye", 3000);
                } catch (IOException | RuntimeException ignored) {
                    // сервер сам покаже «закритий» за ~100 с
                }
            }, "GummerCraft friends bye");
            t.setDaemon(true);
            t.start();
        }
        set(null, null);
    }
}
