package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.prefs.LauncherPrefs;
import lombok.extern.java.Log;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * 18.12.2026: спільнота в лаунчері (гаммер: «чат беремо в розробку ... лічильник онлайну, картку гравця, список всіх
 * гравців що зараз онлайн в лаунчері (лише залогінених звісно), в кінці списку "анонімних: н людей". І зроби прототип
 * чату ... кнопку "поскаржитись"»).
 *
 * <p>Кожен лаунчер (і без входу) раз на {@link #HELLO_SEC} с шле анонімний сигнал {@code hello}: випадковий id цього
 * встановлення (у налаштуваннях, без ніку), чи ввійшов гравець і чи йде гра. Сервер рахує живі сигнали: «у лаунчері N,
 * у грі M». Ніки онлайн дає сигнал друзів ({@link Friends}, раз на 45 с, лише з акаунтом).</p>
 *
 * <p>Загальний чат читають усі, пишуть лише з акаунтом GummerCraft. Опитується раз на {@link #CHAT_OPEN_SEC} с, поки
 * панель чату відкрита, і раз на {@link #CHAT_IDLE_SEC} с, поки згорнута (лише щоб показати, що є нове). Правила і
 * ліміти на сервері ({@code launcherSocial.php}, node01); тут лише показ. «Не бачити гравця» тільки в цьому лаунчері.</p>
 */
@Log
public final class Community {

    public static final int HELLO_SEC = 60;
    /**
     * 19.12.2026 (гаммер: «комунікація дс-лаунчер просто до неймовірного довга, по секунді-дві між синхроном»): з 4 с до 1 с,
     * поки панель відкрита. Разом з мостом (Discord раз на 0,8 с, лаунчер одразу за сигналом) повідомлення з Discord у
     * лаунчері в середньому за ~1 с замість ~3 с. Того ж дня замінено підказками {@link Push}, а це опитування лише на
     * випадок, коли з'єднання немає: 3 с.
     */
    public static final int CHAT_OPEN_SEC = 3;
    public static final int CHAT_IDLE_SEC = 30;
    /**
     * 19.12.2026 (гаммер: «гравців вже 100+ лол. Чому не зробити запрос/відповідь?»): поки живе з'єднання {@link Push},
     * нове в чаті приходить підказкою, а з вечора того ж дня разом із самим вмістом ({@link #pushedChat(JsonNode)}), тож
     * лаунчер сервера не питає взагалі. Опитування лишається лише страховкою: раз на 5 хв. Без з'єднання як раніше
     * ({@link #CHAT_OPEN_SEC} 3 с, бо 1 с на сотню відкритих панелей це сотня запитів на секунду).
     */
    public static final int CHAT_PUSH_OPEN_SEC = 300;
    public static final int CHAT_PUSH_IDLE_SEC = 300;
    private static final int TIMEOUT_MS = 15000;
    private static final int KEEP = 300;
    static final String PREF_IID = "community.iid", PREF_IGNORE = "community.ignore", PREF_SEEN = "community.seenId";

    /** Скільки зараз: усього з відкритим лаунчером, з них у грі, у списку з ніком, без імені. */
    public static final class Counts {
        public final int launcher, game, listed, anon;

        Counts(JsonNode n) {
            launcher = n.path("launcher").asInt(0);
            game = n.path("game").asInt(0);
            listed = n.path("listed").asInt(0);
            anon = n.path("anon").asInt(0);
        }
    }

    /** Гравець у списку онлайн чи в картці. */
    public static final class Player {
        public final String nick, uuid, avatar;
        public final Friends.Playing playing;
        public final long wantUntil;
        public final String wantWhere;
        /** 18.12.2026: значки mod, tester, donor (їх дає сервер). */
        public final List<String> badges;
        /** Чи відомо, в що грає (зі списку онлайн чи картки); з повідомлення чату чи друзів: лише нік, голова і значки. */
        public final boolean status;

        Player(String nick, String uuid, String avatar, List<String> badges) {
            this.nick = nick;
            this.uuid = uuid == null ? "" : uuid;
            this.avatar = avatar == null ? "" : avatar;
            this.badges = badges;
            playing = null;
            wantUntil = 0;
            wantWhere = "";
            status = false;
        }

        Player(JsonNode n) {
            nick = n.path("nick").asText("");
            badges = Cosmetics.learn(nick, badgesOf(n.has("badges") ? n.path("badges") : n.path("b")));
            uuid = n.path("uuid").asText("");
            avatar = n.path("avatar").asText("");
            playing = Friends.Playing.of(n.path("playing"));
            status = true;
            JsonNode w = n.path("want");
            wantUntil = w.isObject() ? w.path("until").asLong(0) : 0;
            wantWhere = w.isObject() ? w.path("where").asText("") : "";
        }
    }

    /** Картка гравця. */
    public static final class Card {
        public final Player player;
        public final boolean online, usesLauncher, muted;
        /** 27.12.2026: коли був у лаунчері востаннє (с, годинник цього ПК); 0: невідомо, приховано чи старий сервер. */
        public final long lastSeen;
        /** Дата акаунта (с) або 0. */
        public final long registered;
        public final int chatMessages;
        /** 18.12.2026: профіль: статус, улюблена збірка, години на серверах GummerCraft (-1: сховано чи невідомо). */
        public final String about, fav;
        /** 27.12.2026: звідки улюблений модпак ({@link com.gummer.launcher.manage.PackSource}) або порожньо. */
        public final String favSrc;
        public final int hours;
        public final boolean showHours, tester;

        Card(JsonNode n) {
            about = n.path("about").asText("");
            com.gummer.launcher.manage.DescTranslate.wrote(n.path("lang").asText(""), about);
            fav = n.path("fav").asText("");
            favSrc = n.path("fav_src").asText("");
            hours = n.path("hours").asInt(-1);
            showHours = n.path("show_hours").asBoolean(true);
            tester = n.path("tester").asBoolean(false);
            player = new Player(n);
            online = n.path("online").asBoolean(false);
            lastSeen = lastSeen(n);
            usesLauncher = n.path("launcher").asBoolean(false);
            muted = n.path("muted").asBoolean(false);
            registered = n.path("registered").asLong(0);
            chatMessages = n.path("chat").asInt(0);
        }
    }

    /** Сервер каже, скільки секунд тому: годинник ПК може бути збитий. */
    static long lastSeen(JsonNode n) {
        long ago = n.path("ago").asLong(0);
        return ago > 0 ? System.currentTimeMillis() / 1000 - ago : 0;
    }

    static List<String> badgesOf(JsonNode a) {
        List<String> out = new ArrayList<String>();
        for (JsonNode x : a) out.add(x.asText(""));
        return java.util.Collections.unmodifiableList(out);
    }

    /** 18.12.2026: реакції (гаммер обрав 👍❤️😂), ключі як на сервері. */
    public static final String[] REACTIONS = {"up", "heart", "lol"};

    /** Одна реакція під повідомленням: скільки всього (з Discord теж) і хто з лаунчера (до 15 ніків). */
    public static final class Reaction {
        public final int count, fromDiscord;
        public final List<String> who;

        Reaction(JsonNode n) {
            count = n.path("n").asInt(0);
            fromDiscord = n.path("ds").asInt(0);
            List<String> w = new ArrayList<String>();
            for (JsonNode x : n.path("who")) w.add(x.asText(""));
            who = java.util.Collections.unmodifiableList(w);
        }

        Reaction(int count, int fromDiscord, List<String> who) {
            this.count = count;
            this.fromDiscord = fromDiscord;
            this.who = java.util.Collections.unmodifiableList(who);
        }

        /** Я цю реакцію поставив. */
        public boolean mine() {
            ServerAccount.Login l = ServerAccount.saved();
            if (l == null) return false;
            for (String w : who) if (w.equalsIgnoreCase(l.nick)) return true;
            return false;
        }
    }

    private static java.util.Map<String, Reaction> reactionsOf(JsonNode rx) {
        java.util.Map<String, Reaction> out = new java.util.LinkedHashMap<String, Reaction>();
        for (String k : REACTIONS) {
            JsonNode r = rx.path(k);
            if (r.isObject() && r.path("n").asInt(0) > 0) out.put(k, new Reaction(r));
        }
        return java.util.Collections.unmodifiableMap(out);
    }

    /** Повідомлення загального чату. */
    public static final class Message {
        public final long id, at;
        public final String nick, uuid;
        /** Текст; міняється, коли автор редагує повідомлення (20.12.2026). */
        public volatile String text;
        /** 25.12.2026: картинка (номер вкладення, порожньо: немає) і розмір її мініатюри: місце під неї відоме до завантаження. */
        public volatile String img; // 26.12.2026: не final, картинку можуть прибрати з повідомлення в Discord
        public volatile int imgW, imgH;
        /** Коли востаннє змінено (с), 0: не змінювали. */
        public volatile long edited;
        /** Чию голову скіна автор обрав аватаркою, як {@link Player#avatar}. */
        public final String avatar;
        /** 18.12.2026: написано в Discord-каналі #чат-лаунчера (міст на сервері), нік це ім'я в Discord. */
        public final boolean discord;

        /**
         * Ключ «Приховати» (19.12.2026): у людей з Discord свій простір, бо ім'я в Discord може збігтися з ніком гравця
         * (гаммер приховав «gummer» з Discord, і разом зникли б і його повідомлення з лаунчера).
         */
        public String ignoreKey() {
            return discord ? DISCORD_KEY + nick : nick;
        }
        /** 18.12.2026: відповідь на повідомлення {@link #replyId} (0: не відповідь); нік і початок тексту цитати. */
        public final long replyId;
        public final String replyNick, replyText;
        /** 25.12.2026: мова лаунчера автора і того, кому відповідають: {@code uk}, {@code en} або порожньо. */
        public final String lang, replyLang;
        /** 25.12.2026: в тому, на що відповідали, є картинка. */
        public final boolean replyImg;
        /** Те, на що відповідали, вже сховане чи видалене. */
        public final boolean replyGone;
        /** Реакції: ключ з {@link #REACTIONS} → реакція; міняються, поки повідомлення в чаті. */
        public volatile java.util.Map<String, Reaction> reactions;
        /** Значки автора, як у {@link Player#badges}. */
        public final List<String> badges;

        /** 22.12.2026: автор уперше написав у чат менше доби тому. */
        public final boolean fresh;

        Message(JsonNode n) {
            lang = n.path("lang").asText("");
            replyLang = n.path("reply").path("lang").asText("");
            fresh = n.path("new").asBoolean(false);
            badges = "discord".equals(n.path("src").asText("")) ? badgesOf(n.path("b")) : Cosmetics.learn(n.path("nick").asText(""), badgesOf(n.path("b")));
            avatar = n.path("avatar").asText("");
            id = n.path("id").asLong(0);
            at = n.path("at").asLong(0);
            nick = n.path("nick").asText("");
            uuid = n.path("uuid").asText("");
            text = said(n);
            img = n.path("img").asText("");
            imgW = n.path("iw").asInt(0);
            imgH = n.path("ih").asInt(0);
            edited = n.path("edited").asLong(0);
            discord = "discord".equals(n.path("src").asText(""));
            JsonNode r = n.path("reply");
            replyId = r.isObject() ? r.path("id").asLong(0) : 0;
            replyNick = r.isObject() ? r.path("nick").asText("") : "";
            replyText = r.isObject() ? said(r) : "";
            replyImg = r.isObject() && r.path("img").asBoolean(false);
            replyGone = r.isObject() && r.path("gone").asBoolean(false);
            reactions = reactionsOf(n.path("rx"));
        }

        /**
         * 29.12.2026: моє повідомлення, яке ще в дорозі на сервер ({@code id} від'ємний). Нік, голова і значки такі, як у
         * моїх попередніх, тож справжнє стає на його місце непомітно.
         */
        public Message(long id, long at, String text, long replyId, String replyNick, String replyText) {
            Player me = self();
            this.id = id;
            this.at = at;
            this.text = text;
            nick = me.nick;
            uuid = me.uuid;
            avatar = me.avatar;
            badges = me.badges;
            img = "";
            lang = replyLang = "";
            discord = fresh = replyImg = replyGone = false;
            this.replyId = replyId;
            this.replyNick = replyNick;
            this.replyText = replyText;
            reactions = java.util.Collections.<String, Reaction>emptyMap();
        }

        /** Самі слова: у {@code text} до повідомлення з картинкою сервер дописує пояснення для старих лаунчерів. */
        static String said(JsonNode n) {
            return n.path(n.has("txt") ? "txt" : "text").asText("");
        }

        public boolean mine() {
            ServerAccount.Login l = ServerAccount.saved();
            return !discord && l != null && l.nick.equalsIgnoreCase(nick);
        }

        /**
         * 18.12.2026 (гаммер: «Відповідь з цитатою і згадка @нік. Того, кого згадали, лаунчер підсвічує і сповіщає»):
         * у тексті є @мій_нік (без різниці великих літер, далі не буква, цифра чи _) або це відповідь на моє повідомлення.
         */
        public boolean mentionsMe() {
            ServerAccount.Login l = ServerAccount.saved();
            if (l == null || l.nick == null || l.nick.isEmpty() || mine()) return false;
            if (replyId > 0 && l.nick.equalsIgnoreCase(replyNick)) return true;
            return mentions(text, l.nick);
        }
    }

    /** У тексті є згадка @nick як окреме слово. */
    public static boolean mentions(String text, String nick) {
        if (text == null || nick == null || nick.isEmpty()) return false;
        String t = text.toLowerCase(Locale.ROOT), want = "@" + nick.toLowerCase(Locale.ROOT);
        int i = t.indexOf(want);
        while (i >= 0) {
            int end = i + want.length();
            boolean before = i == 0 || !Character.isLetterOrDigit(t.charAt(i - 1));
            boolean after = end >= t.length() || !(Character.isLetterOrDigit(t.charAt(end)) || t.charAt(end) == '_');
            if (before && after) return true;
            i = t.indexOf(want, i + 1);
        }
        return false;
    }

    /** 18.12.2026: закріплене адміністрацією згори чату (події, вайпи, новини). */
    public static final class Pin {
        public final String text, by;
        public final long at;

        Pin(JsonNode n) {
            text = n.path("text").asText("");
            by = n.path("by").asText("");
            at = n.path("at").asLong(0);
        }
    }

    /** Я в чаті (з токеном): модератор, мут, чи сховався зі списку. */
    public static final class Me {
        public final boolean mod, hideOnline;
        public final long mutedUntil;
        /** 21.12.2026: це бан у спільноті, а не мут; покарання назавжди. */
        public final boolean banned, forever;

        Me(JsonNode n) {
            mod = n.path("mod").asBoolean(false);
            hideOnline = n.path("hide_online").asBoolean(false);
            mutedUntil = n.path("muted_until").asLong(0);
            banned = n.path("banned").asBoolean(false);
            forever = n.path("forever").asBoolean(false);
        }
    }

    private static volatile ServerAccount api;
    private static ScheduledExecutorService exec;
    private static volatile Counts counts;
    private static final List<Message> messages = new ArrayList<Message>();
    private static volatile long lastId;
    private static volatile boolean chatOpen;
    private static volatile boolean chatLoaded;
    private static ScheduledFuture<?> chatTask;
    private static volatile String chatError;
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<Runnable>();
    /** 18.12.2026: лічильник змін вмісту чату (нові, сховані, реакції, історія), щоб панель знала, коли перемалювати. */
    private static volatile int version;
    /** Час сервера останньої відповіді: з наступним запитом сервер віддасть реакції, що змінились відтоді. */
    private static volatile long serverNow;
    /** Коли прийшов {@link #serverNow}, за лічильником Java. */
    private static volatile long nowAt;

    /** Котра зараз година на сервері (с): годинник ПК буває неправильний. */
    public static long clock() {
        long s = serverNow;
        return s > 0 ? s + (System.nanoTime() - nowAt) / 1000000000L : System.currentTimeMillis() / 1000L;
    }
    private static volatile Pin pin;
    /** На сервері є старіші за перше повідомлення в пам'яті (історія). */
    private static volatile boolean more;
    private static volatile boolean loadingOlder, historyLoaded;
    /** Скільки максимум тримати разом з підвантаженою історією. */
    private static final int KEEP_WITH_HISTORY = 2000;
    private static final List<java.util.function.Consumer<Message>> mentionListeners = new CopyOnWriteArrayList<java.util.function.Consumer<Message>>();

    private Community() {
    }

    /** Один раз з лаунчера, поруч з {@link Friends#start}. */
    public static synchronized void start(Properties launcherProperties) {
        if (exec != null) return;
        api = new ServerAccount(launcherProperties);
        exec = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "GummerCraft community");
            t.setDaemon(true);
            return t;
        });
        // 23.12.2026 (гаммер: «вийти з відкритим чатом і зайти назад, чат та список онлайн довго прогружається»): чат чекав
        // відповіді «hello», а список онлайн узагалі питали вже з вікна. Тепер чат перший, онлайн поруч з ним, і обидва
        // зазвичай приходять, поки ще стоїть заставка
        reschedule();
        exec.scheduleWithFixedDelay(Community::hello, 0, HELLO_SEC, TimeUnit.SECONDS);
        Thread early = new Thread(() -> {
            try {
                online();
            } catch (IOException | RuntimeException e) {
                log.log(Level.FINE, "Early online list failed", e); // список запитає панель
            }
        }, "GummerCraft community online");
        early.setDaemon(true);
        early.start();
        Push.addStateListener(Community::pushChanged);
        // 19.12.2026: інший акаунт: своє і чуже в чаті, згадки й мої реакції перераховуються одразу
        ServerAccount.addAccountListener(() -> {
            version++;
            changed();
        });
        Runtime.getRuntime().addShutdownHook(new Thread(Community::bye, "GummerCraft community bye"));
    }

    public static void addListener(Runnable r) {
        listeners.add(r);
    }

    public static void removeListener(Runnable r) {
        listeners.remove(r);
    }

    private static void changed() {
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (RuntimeException e) {
                log.log(Level.FINE, "Community listener failed", e);
            }
        }
    }

    /** Останні числа онлайн або null (ще не було відповіді). */
    public static Counts counts() {
        return counts;
    }

    // ------------------------------------------------------------------ онлайн

    /** Випадковий id цього встановлення (не нік, не прив'язаний до акаунта). */
    static String iid() {
        String v = LauncherPrefs.getString(PREF_IID, "");
        if (v.matches("[0-9a-f]{32}")) return v;
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x & 0xff));
        LauncherPrefs.set(PREF_IID, sb.toString());
        return sb.toString();
    }

    private static volatile String wardrobeOf = "";

    private static void hello() {
        ServerAccount a = api;
        if (a == null) return;
        try {
            JsonNode n = a.socialPublic("hello", TIMEOUT_MS, "iid", iid(), "logged", ServerAccount.saved() != null ? "1" : "0",
                    "game", Friends.myPlaying() != null ? "1" : "0");
            setCounts(n.path("counts"));
            Cosmetics.takeGoal(n.path("goal"));
            // 22.12.2026: свої прикраси раз за вхід, щоб і власні повідомлення були мого кольору одразу після запуску
            ServerAccount.Login l = ServerAccount.saved();
            String who = l == null ? "" : l.nick;
            if (!who.equals(wardrobeOf)) {
                wardrobeOf = who;
                if (l != null) Cosmetics.mine();
            }
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Community hello failed", e);
        }
    }

    /** Гра почалась чи закрилась: сказати одразу, а не через хвилину. */
    public static void gameChanged() {
        ScheduledExecutorService e = exec;
        if (e != null) e.execute(Community::hello);
    }

    private static void bye() {
        ServerAccount a = api;
        if (a == null) return;
        try {
            a.socialPublic("hello", 3000, "iid", iid(), "bye", "1");
        } catch (IOException | RuntimeException ignored) {
            // лаунчер закривається: через 2,5 хв сервер і так перестане його рахувати
        }
    }

    private static void setCounts(JsonNode c) {
        if (takeCounts(c)) changed();
    }

    /** Нові числа онлайн; true, якщо вони справді інші (19.12.2026: однакові панель не перемальовують). */
    private static boolean takeCounts(JsonNode c) {
        if (c == null || !c.isObject()) return false;
        Counts now = new Counts(c), was = counts;
        counts = now;
        return was == null || was.launcher != now.launcher || was.game != now.game || was.listed != now.listed || was.anon != now.anon;
    }

    /** Список онлайн (у потоці виклику, мережа): гравці з ніком, у кінці лічильник без імені в {@link #counts()}. */
    public static List<Player> online() throws IOException {
        JsonNode n = api().socialPublic("online", TIMEOUT_MS);
        setCounts(n.path("counts"));
        List<Player> out = new ArrayList<Player>();
        List<String[]> heads = new ArrayList<String[]>();
        for (JsonNode p : n.path("players")) {
            Player pl = new Player(p);
            out.add(pl);
            heads.add(new String[]{pl.uuid, pl.avatar});
        }
        lastOnline = out;
        onlineAt = System.currentTimeMillis();
        FriendHeads.warm(heads); // список з'являється вже з головами
        return out;
    }

    private static volatile List<Player> lastOnline = java.util.Collections.emptyList();
    private static volatile long onlineAt;

    /** Останній список онлайн з пам'яті або null (ще не читали). */
    public static List<Player> onlineNow() {
        return onlineAt == 0 ? null : lastOnline;
    }

    /** Скільки мілісекунд тому його прочитано. */
    public static long onlineAge() {
        return System.currentTimeMillis() - onlineAt;
    }

    private static final java.util.Map<String, Card> cards = new java.util.concurrent.ConcurrentHashMap<String, Card>();

    /**
     * 18.12.2026 (гаммер: «профіль іншого гравця довго прогружається і наче проскакує»): картка, яку вже відкривали в цьому
     * запуску, або null. Показується одразу, поки {@link #card} бере свіжу.
     */
    public static Card cardNow(String nick) {
        return cards.get(nick.toLowerCase(Locale.ROOT));
    }

    /** Я сам, яким мене бачать у чаті. */
    static Player self() {
        String nick = ServerAccount.savedNick();
        Player p = known(nick);
        Friends.State st = Friends.state();
        String avatar = p.avatar.isEmpty() && st != null ? st.avatar : p.avatar;
        return new Player(nick, p.uuid, avatar, p.badges);
    }

    /** Що вже відомо про гравця без мережі: список онлайн, чат, друзі. Ніколи не null. */
    public static Player known(String nick) {
        for (Player p : lastOnline) if (p.nick.equalsIgnoreCase(nick)) return p;
        List<Message> ms = messages();
        for (int i = ms.size() - 1; i >= 0; i--) {
            Message m = ms.get(i);
            if (!m.discord && m.nick.equalsIgnoreCase(nick)) return new Player(m.nick, m.uuid, m.avatar, m.badges);
        }
        Friends.State st = Friends.state();
        if (st != null) for (Friends.Friend f : st.friends) {
            if (f.nick.equalsIgnoreCase(nick)) return new Player(f.nick, f.uuid, f.avatar, java.util.Collections.<String>emptyList());
        }
        return new Player(nick, "", "", java.util.Collections.<String>emptyList());
    }

    /** Картка гравця (мережа). */
    public static Card card(String nick) throws IOException {
        Card c = new Card(api().socialPublic("card", TIMEOUT_MS, "nick", nick));
        FriendHeads.warm(java.util.Collections.singletonList(new String[]{c.player.uuid, c.player.avatar}));
        if (cards.size() > 300) cards.clear();
        cards.put(nick.toLowerCase(Locale.ROOT), c);
        return c;
    }

    static ServerAccount api() {
        ServerAccount a = api;
        return a != null ? a : new ServerAccount(null);
    }

    // ------------------------------------------------------------------ чат

    /** Панель чату відкрита (часте опитування) чи згорнута (рідке, для позначки «є нове»). */
    public static synchronized void setChatOpen(boolean open) {
        if (chatOpen == open && chatTask != null) return;
        chatOpen = open;
        // з живим push чат у пам'яті вже свіжий: відкриття панелі сервера не питає
        reschedule(chatLoaded && Push.connected() ? -1 : 0);
    }

    private static void reschedule() {
        reschedule(0);
    }

    /** @param firstMs через скільки перша перевірка; -1: лише через звичайний інтервал */
    private static synchronized void reschedule(long firstMs) {
        if (exec == null) return;
        if (chatTask != null) chatTask.cancel(false);
        long every = 1000L * (Push.connected() ? (chatOpen ? CHAT_PUSH_OPEN_SEC : CHAT_PUSH_IDLE_SEC) : (chatOpen ? CHAT_OPEN_SEC : CHAT_IDLE_SEC));
        chatTask = exec.scheduleWithFixedDelay(Community::pollChat, firstMs < 0 ? every : firstMs, every, TimeUnit.MILLISECONDS);
    }

    /**
     * 19.12.2026: з'єднання {@link Push} з'явилось чи зникло: інший інтервал страховки і свіжий чат (за час без з'єднання
     * щось могло змінитись). Перезапуск служби push обриває всіх одночасно, тож питати чат усі мають не в одну мить:
     * з відкритою панеллю протягом 1 с, зі згорнутою протягом 10 с.
     */
    public static void pushChanged() {
        reschedule(chatLoaded ? java.util.concurrent.ThreadLocalRandom.current().nextInt(chatOpen ? 1000 : 10_000) : 0);
    }

    /**
     * Оновити чат зараз (після свого повідомлення, за підказкою {@link Push}). Не блокує. 19.12.2026: кілька поспіль дають
     * один запит (реакції, кілька повідомлень з Discord за мить).
     */
    public static void refreshChat() {
        ScheduledExecutorService e = exec;
        if (e == null || !chatQueued.compareAndSet(false, true)) return;
        e.execute(() -> {
            chatQueued.set(false);
            pollChat();
        });
    }

    private static final java.util.concurrent.atomic.AtomicBoolean chatQueued = new java.util.concurrent.atomic.AtomicBoolean();
    private static final java.util.concurrent.atomic.AtomicBoolean chatIdleQueued = new java.util.concurrent.atomic.AtomicBoolean();
    /** Згорнута панель бере нове в чаті за випадковий час до стільки мс. */
    private static final int PUSH_IDLE_SPREAD_MS = 3000;

    /**
     * 19.12.2026: підказка {@link Push} «чат змінився». З відкритою панеллю одразу, зі згорнутою (лише позначка «є нове» і
     * згадки) протягом {@link #PUSH_IDLE_SPREAD_MS}: інакше всі лаунчери питали б сервер в ту саму мить.
     */
    static void pushedChat() {
        if (chatOpen) {
            refreshChat();
            return;
        }
        ScheduledExecutorService e = exec;
        if (e == null || !chatIdleQueued.compareAndSet(false, true)) return;
        e.schedule(() -> {
            chatIdleQueued.set(false);
            pollChat();
        }, java.util.concurrent.ThreadLocalRandom.current().nextInt(PUSH_IDLE_SPREAD_MS), TimeUnit.MILLISECONDS);
    }

    /**
     * 19.12.2026 (гаммер: «патерни обсервер ... Передбачення, як воно буде коли буде 1000+ гравців онлайн»): підказка разом
     * з вмістом. Служба push один раз питає сервер і розсилає ту саму відповідь усім ({@code from}: після якого
     * повідомлення ця порція, {@code since}: час попередньої). Раніше після кожного повідомлення чату питав кожен
     * лаунчер: 1000 онлайн це 1000 запитів. Пропущена порція (обрив, повільна мережа) видна як розрив: тоді питаємо самі.
     */
    static void pushedChat(JsonNode n) {
        ScheduledExecutorService e = exec;
        if (e == null) return;
        e.execute(() -> {
            if (!chatLoaded || gap(lastId, serverNow, n.path("from").asLong(0), n.path("since").asLong(0))) {
                pushedChat();
                return;
            }
            try {
                applyChat(n, lastId);
            } catch (RuntimeException ex) {
                log.log(Level.FINE, "Pushed chat failed", ex);
                pushedChat();
            }
        });
    }

    /** Між тим, що вже маю, і цією порцією щось пропущено. */
    static boolean gap(long lastId, long serverNow, long from, long since) {
        return lastId < from || serverNow < since;
    }

    private static void pollChat() {
        ServerAccount a = api;
        if (a == null) return;
        try {
            long after = lastId;
            long since = serverNow;
            JsonNode n = since > 0
                    ? a.socialPublic("chat_list", TIMEOUT_MS, "rich", "1", "after", String.valueOf(after), "rsince", String.valueOf(since))
                    : a.socialPublic("chat_list", TIMEOUT_MS, "rich", "1", "after", String.valueOf(after));
            applyChat(n, after);
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Community chat failed", e);
            String was = chatError;
            chatError = e instanceof ServerAccount.AccountException ? ((ServerAccount.AccountException) e).code : "network";
            if (was == null) changed();
        }
    }

    /** Відповідь chat_list (своя чи розіслана службою push) у пам'ять; лише в потоці спільноти. */
    static void applyChat(JsonNode n, long after) {
        boolean any = false;
        boolean first = !chatLoaded;
        List<Message> fresh = new ArrayList<Message>();
        synchronized (messages) {
            Set<Long> gone = new TreeSet<Long>();
            for (JsonNode h : n.path("hidden")) gone.add(h.asLong());
            if (!gone.isEmpty() && messages.removeIf(m -> gone.contains(m.id))) any = true;
            for (JsonNode j : n.path("messages")) {
                Message m = new Message(j);
                if (m.id <= lastId) continue;
                messages.add(m);
                fresh.add(m);
                lastId = m.id;
                any = true;
            }
            // 18.12.2026: реакції, що змінились з минулого запиту (і в старіших повідомленнях)
            JsonNode rx = n.path("rx");
            if (rx.isObject() && rx.size() > 0) {
                for (Message m : messages) {
                    JsonNode r = rx.get(String.valueOf(m.id));
                    if (r != null && !wanted.containsKey(m.id)) { // мій клік ще в дорозі: повні числа принесе його відповідь
                        m.reactions = reactionsOf(r);
                        any = true;
                    }
                }
            }
            // 20.12.2026: змінені повідомлення (тут чи в Discord)
            for (JsonNode e : n.path("edits")) {
                long eid = e.path("id").asLong(0);
                for (Message m : messages) {
                    if (m.id != eid || e.path("edited").asLong(0) <= m.edited) continue;
                    m.text = e.has("txt") || e.has("text") ? Message.said(e) : m.text;
                    m.edited = e.path("edited").asLong(0);
                    m.img = e.path("img").asText("");
                    m.imgW = e.path("iw").asInt(0);
                    m.imgH = e.path("ih").asInt(0);
                    any = true;
                }
            }
            int over = messages.size() - (historyLoaded ? KEEP_WITH_HISTORY : KEEP);
            if (over > 0) {
                messages.subList(0, over).clear();
                more = true;
            }
        }
        if (after == 0 && n.has("more")) more = n.path("more").asBoolean(false);
        if (n.has("pin")) {
            Pin p = n.path("pin").isObject() ? new Pin(n.path("pin")) : null;
            Pin was = pin;
            if ((p == null) != (was == null) || p != null && (p.at != was.at || !p.text.equals(was.text))) any = true;
            pin = p;
        }
        if (n.path("now").asLong(0) > 0) {
            serverNow = n.path("now").asLong();
            nowAt = System.nanoTime();
        }
        chatLoaded = true;
        boolean wasError = chatError != null;
        chatError = null;
        boolean newCounts = takeCounts(n.path("counts"));
        if (any) version++;
        if (!first) {
            for (Message m : fresh) {
                if (!m.mentionsMe() || isIgnored(m.ignoreKey())) continue;
                for (java.util.function.Consumer<Message> c : mentionListeners) {
                    try {
                        c.accept(m);
                    } catch (RuntimeException e) {
                        log.log(Level.FINE, "Mention listener failed", e);
                    }
                }
            }
        }
        if (any || first || newCounts || wasError) changed(); // нові повідомлення чи числа онлайн
    }

    public static boolean chatLoaded() {
        return chatLoaded;
    }

    /** Код помилки останнього оновлення чату або null. */
    public static String chatError() {
        return chatError;
    }

    /** Повідомлення без тих, кого я не хочу бачити. */
    public static List<Message> messages() {
        Set<String> ignore = ignored();
        List<Message> out = new ArrayList<Message>();
        synchronized (messages) {
            for (Message m : messages) if (!ignore.contains(m.ignoreKey().toLowerCase(Locale.ROOT))) out.add(m);
        }
        return out;
    }

    /** Скільки нових повідомлень з останнього перегляду (без моїх і тих, кого не бачу). */
    public static int unread() {
        long seen = seenId();
        int n = 0;
        for (Message m : messages()) if (m.id > seen && !m.mine()) n++;
        return n;
    }

    /** Усе, що є, переглянуто. */
    public static void markSeen() {
        long id = lastId;
        if (id > seenId()) LauncherPrefs.set(PREF_SEEN, String.valueOf(id));
    }

    private static long seenId() {
        try {
            return Long.parseLong(LauncherPrefs.getString(PREF_SEEN, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Надіслати (мережа, потік виклику). Помилка: {@link ServerAccount.AccountException} з кодом сервера. */
    public static void send(String text) throws IOException {
        send(text, 0);
    }

    /** 18.12.2026: надіслати відповіддю на повідомлення {@code replyId} (0: просто повідомлення). */
    public static void send(String text, long replyId) throws IOException {
        send(text, replyId, "");
    }

    /**
     * 25.12.2026: разом з картинкою {@code img} (номер з {@link Forum#attach}; порожньо: без неї); текст тоді може бути порожній.
     * Повертає номер повідомлення на сервері.
     */
    public static long send(String text, long replyId, String img) throws IOException {
        JsonNode n = Friends.ask("chat_send", "text", text, "reply", String.valueOf(replyId), "img", img);
        refreshChat();
        return n.path("id").asLong(0);
    }

    /** Найновіше повідомлення, яке прийшло з сервера (і сховане теж). */
    public static long newest() {
        return lastId;
    }

    /** Лічильник змін вмісту чату: змінився, отже треба перемалювати рядки. */
    public static int version() {
        return version;
    }

    /** Закріплене адміністрацією або null. */
    public static Pin pin() {
        return pin;
    }

    /** На сервері є старіші повідомлення, ніж перше в пам'яті. */
    public static boolean hasOlder() {
        return more;
    }

    /**
     * 18.12.2026 (гаммер: «Історія чату: при прокрутці вгору підвантажувати старіші повідомлення ... плюсую»): ще до 50
     * старіших (мережа, потік виклику). Повертає, скільки додано.
     */
    public static int loadOlder() throws IOException {
        if (loadingOlder || !more) return 0;
        loadingOlder = true;
        try {
            long first;
            synchronized (messages) {
                if (messages.size() >= KEEP_WITH_HISTORY) return 0; // досить для однієї панелі; далі не тягнемо
                first = messages.isEmpty() ? 0 : messages.get(0).id;
            }
            if (first <= 0) return 0;
            JsonNode n = api().socialPublic("chat_list", TIMEOUT_MS, "rich", "1", "before", String.valueOf(first));
            List<Message> older = new ArrayList<Message>();
            for (JsonNode j : n.path("messages")) older.add(new Message(j));
            int added = 0;
            synchronized (messages) {
                long now = messages.isEmpty() ? Long.MAX_VALUE : messages.get(0).id;
                List<Message> put = new ArrayList<Message>();
                for (Message m : older) if (m.id < now) put.add(m);
                messages.addAll(0, put);
                added = put.size();
                historyLoaded = true;
            }
            more = n.path("more").asBoolean(false) && added > 0;
            if (added > 0) version++;
            changed();
            return added;
        } finally {
            loadingOlder = false;
        }
    }

    /** Реакції, які я щойно натиснув і сервер ще не підтвердив: повідомлення, ключ, поставити чи зняти. */
    private static final java.util.Map<Long, java.util.Map<String, Boolean>> wanted = new java.util.concurrent.ConcurrentHashMap<Long, java.util.Map<String, Boolean>>();
    private static final Object RX = new Object();

    /**
     * 18.12.2026: поставити чи зняти реакцію (мережа). 29.12.2026: видно одразу, як у Telegram, а відповідь сервера лише
     * уточнює числа; сервер відмовив: усе повертається, як було.
     */
    public static void react(long id, String key, boolean on) throws IOException {
        final java.util.Map<String, Boolean> want = wanted.computeIfAbsent(id, k -> new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
        want.put(key, on);
        java.util.Map<String, Reaction> was = null;
        synchronized (messages) {
            for (Message m : messages) if (m.id == id) {
                was = m.reactions;
                m.reactions = with(was, key, on, ServerAccount.savedNick());
            }
        }
        version++;
        changed();
        try {
            synchronized (RX) { // кілька швидких натискань йдуть на сервер по одному
                if (!Boolean.valueOf(on).equals(want.get(key))) return; // вже передумав: надішле останнє натискання
                JsonNode n = Friends.ask("chat_react", "id", String.valueOf(id), "r", key, "on", on ? "1" : "0");
                if (!Boolean.valueOf(on).equals(want.get(key))) return;
                want.remove(key);
                if (!want.isEmpty()) return; // інша моя реакція на це ж повідомлення ще в дорозі
                wanted.remove(id);
                put(id, reactionsOf(n.path("rx")));
            }
        } catch (IOException | RuntimeException e) {
            if (want.remove(key, on) && was != null) {
                if (want.isEmpty()) wanted.remove(id);
                synchronized (messages) {
                    for (Message m : messages) if (m.id == id) m.reactions = with(m.reactions, key, !on, ServerAccount.savedNick());
                }
                version++;
                changed();
            }
            throw e;
        }
    }

    private static void put(long id, java.util.Map<String, Reaction> rx) {
        boolean any = false;
        synchronized (messages) {
            for (Message m : messages) if (m.id == id && !sameRx(m.reactions, rx)) {
                m.reactions = rx;
                any = true;
            }
        }
        if (!any) return; // показане вже таке саме: чат не перемальовується вдруге
        version++;
        changed();
    }

    private static boolean sameRx(java.util.Map<String, Reaction> a, java.util.Map<String, Reaction> b) {
        if (!a.keySet().equals(b.keySet())) return false;
        for (String k : a.keySet()) {
            Reaction x = a.get(k), y = b.get(k);
            if (x.count != y.count || x.fromDiscord != y.fromDiscord || !x.who.equals(y.who)) return false;
        }
        return true;
    }

    /** Реакції, якими вони стануть після мого натискання. */
    static java.util.Map<String, Reaction> with(java.util.Map<String, Reaction> was, String key, boolean on, String nick) {
        java.util.Map<String, Reaction> out = new java.util.LinkedHashMap<String, Reaction>();
        for (String k : REACTIONS) {
            Reaction r = was.get(k);
            if (k.equals(key)) {
                List<String> who = new ArrayList<String>();
                boolean had = false;
                if (r != null) for (String w : r.who) {
                    if (w.equalsIgnoreCase(nick)) had = true;
                    else who.add(w);
                }
                int n = (r == null ? 0 : r.count) - (had ? 1 : 0) + (on ? 1 : 0);
                if (on) who.add(nick);
                r = n > 0 ? new Reaction(n, r == null ? 0 : r.fromDiscord, who) : null;
            }
            if (r != null) out.put(k, r);
        }
        return java.util.Collections.unmodifiableMap(out);
    }

    /** Модератор: закріпити текст згори чату в усіх (замінює попереднє). */
    public static void modPin(String text) throws IOException {
        JsonNode n = Friends.ask("chat_mod", "op", "pin", "text", text);
        pin = n.path("pin").isObject() ? new Pin(n.path("pin")) : null;
        version++;
        changed();
    }

    /** Модератор: прибрати закріплене. */
    public static void modUnpin() throws IOException {
        Friends.ask("chat_mod", "op", "unpin");
        pin = null;
        version++;
        changed();
    }

    /** 25.12.2026: намалювати чат наново, хоч повідомлення ті самі (гравець перемкнув переклад чату). */
    public static void redraw() {
        version++;
        changed();
    }

    /** 18.12.2026: нове повідомлення зі згадкою @мене чи відповіддю мені (не на першому завантаженні). Потік мережі. */
    public static void addMentionListener(java.util.function.Consumer<Message> c) {
        mentionListeners.add(c);
    }

    /** Скарга на повідомлення: гаммеру в Telegram, після 3 скарг від різних гравців повідомлення ховається. */
    public static void reportMessage(long id, String reason) throws IOException {
        Friends.ask("chat_report", "id", String.valueOf(id), "reason", reason == null ? "" : reason);
    }

    /** Скарга на гравця (з картки). */
    public static void reportPlayer(String nick, String reason) throws IOException {
        Friends.ask("player_report", "nick", nick, "reason", reason == null ? "" : reason);
    }

    // ------------------------------------------------------------------ 18.12.2026: пошук і збірки в чаті

    /** Гравець з пошуку за ніком (і офлайн). */
    public static final class Found {
        public final String nick, uuid;
        public final boolean online, launcher;
        /** 27.12.2026: як {@link Card#lastSeen}. */
        public final long lastSeen;
        /** 19.12.2026: значки і в пошуку (старий сервер їх не віддає: порожньо). */
        public final List<String> badges;

        Found(JsonNode n) {
            nick = n.path("nick").asText("");
            badges = Cosmetics.learn(nick, badgesOf(n.path("b")));
            uuid = n.path("uuid").asText("");
            online = n.path("online").asBoolean(false);
            launcher = n.path("launcher").asBoolean(false);
            lastSeen = lastSeen(n);
        }
    }

    /** До 20 акаунтів GummerCraft, нік яких починається з {@code q} (3-16 знаків). Потрібен вхід. */
    public static List<Found> search(String q) throws IOException {
        List<Found> out = new ArrayList<Found>();
        for (JsonNode n : Friends.ask("search", "q", q).path("players")) out.add(new Found(n));
        return out;
    }

    /**
     * Позначка збірки в тексті повідомлення (чат і особисті): {@code [gcpack:<id>]}. Сервер тримає файл 7 днів
     * ({@code share_new}, той самий {@code upload}, що й у запрошенні в гру), лаунчер показує замість позначки картку.
     */
    public static final java.util.regex.Pattern SHARE = java.util.regex.Pattern.compile("\\[gcpack:([0-9a-f]{24})\\]");

    /**
     * 22.12.2026: усе, що лаунчер малює замість тексту: збірка файлом, наліпка (1-{@link #STICKERS}), публікація, скріншот,
     * тема, гравець, лоббі, з 27.12.2026 скін, схематика чи світ ({@link Drops}). Старим лаунчерам і Discord сервер замість них дає слова.
     */
    public static final java.util.regex.Pattern MARK = java.util.regex.Pattern.compile("\\[gc(pack|pub|shot|topic|user|lobby|st|file):(\\w{1,40})\\]");
    public static final int STICKERS = 16;

    public static String shareTag(String id) {
        return "[gcpack:" + id + "]";
    }

    /** Збірка, якою поділились. */
    public static final class Share {
        public final String id, pack, packId, mc, loader, from, sha;
        public final long size, expires;
        public final boolean ready;

        Share(JsonNode n) {
            id = n.path("id").asText("");
            pack = n.path("pack").asText("");
            packId = n.path("pack_id").asText("");
            mc = n.path("mc").asText("");
            loader = n.path("loader").asText("");
            from = n.path("from").asText("");
            sha = n.path("sha").asText("");
            size = n.path("size").asLong(0);
            expires = n.path("expires").asLong(0);
            ready = n.path("ready").asBoolean(false);
        }

        /** Як запрошення: те саме встановлення (скачати, перевірити, імпорт). */
        public Friends.Invite toInvite() {
            Friends.Invite i = new Friends.Invite(id, from, pack, packId, mc, loader, 0, expires, "accepted", false, null);
            i.packReady = ready;
            i.packSize = size;
            i.packSha = sha;
            return i;
        }
    }

    private static final java.util.Set<String> GONE = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.util.Map<String, Share> SHARES = new java.util.concurrent.ConcurrentHashMap<String, Share>();

    /** Дані збірки (без входу). Готові кешуються. Немає чи минуло 7 днів: {@code share_gone}. */
    public static Share shareInfo(String id) throws IOException {
        Share s = SHARES.get(id);
        if (s != null) return s;
        // 27.12.2026: картку малюють наново з кожним відкриттям чату, а збірка, якої вже немає, не повернеться
        if (GONE.contains(id) || !id.matches("[0-9a-f]{24}")) throw new ServerAccount.AccountException("share_gone", 0, null);
        try {
            s = new Share(api().socialPublic("share_info", TIMEOUT_MS, "id", id));
        } catch (ServerAccount.AccountException e) {
            if ("share_gone".equals(e.code)) GONE.add(id);
            throw e;
        }
        if (s.ready) SHARES.put(id, s);
        return s;
    }

    /** Новий запис для збірки в чаті; далі {@link FriendTransfer#upload} з цим id. */
    public static String shareNew(String pack, String packId, String mc, String loader) throws IOException {
        return Friends.ask("share_new", "pack", pack, "pack_id", packId == null ? "" : packId, "mc", mc == null ? "" : mc,
                "loader", loader == null ? "" : loader).path("id").asText("");
    }

    /** Мої дані чату (модератор, мут, сховався). */
    public static Me me() throws IOException {
        return new Me(Friends.ask("chat_me"));
    }

    /** Не показувати мене в списку онлайн (рахуюсь серед «без імені»). */
    public static void setHideOnline(boolean hide) throws IOException {
        Friends.ask("privacy", "hide_online", hide ? "1" : "0");
    }

    /** 18.12.2026: мій профіль: статус, улюблена збірка (порожньо: не показувати) і чи видно години гри. */
    public static void setProfile(String about, String fav, String favSrc, boolean hours) throws IOException {
        Friends.ask("profile_set", "about", about, "fav", fav, "fav_src", favSrc, "hours", hours ? "1" : "0");
    }

    /** 22.12.2026: які значки (до двох) видно на моїй сторінці одразу. */
    public static void pickBadges(List<String> badges) throws IOException {
        Friends.ask("badge_pick", "pick", String.join("+", badges));
    }

    /** Модератор: дати чи забрати значок «тестер». */
    public static void modTester(String nick, boolean on) throws IOException {
        Friends.ask("chat_mod", "op", "tester", "nick", nick, "on", on ? "1" : "0");
    }

    /**
     * 22.12.2026 (гаммер: «дай можливість модераторам не лише приховувати, але і видаляти будь-який вміст гравців»): один
     * вхід на всі розділи. {@code kind}: chat, post (допис), topic (уся тема), pub, pubc (коментар публікації),
     * shot, shotc, wall, lobby, said (запитання в лоббі), lfg. Сервер перевіряє права і пише в журнал модератора.
     */
    public static void modRemove(String kind, String id) throws IOException {
        Friends.act("mod_delete", "kind", kind, "id", id);
        if (!"chat".equals(kind)) return;
        synchronized (messages) {
            messages.removeIf(m -> String.valueOf(m.id).equals(id));
        }
    }

    /** 22.12.2026: модератор прибирає ім'я, місто та опис профілю. */
    public static void modClearBio(String nick) throws IOException {
        Friends.ask("prof_bio_clear", "nick", nick);
    }

    /** Модератор: прибрати чужий статус і назву улюбленої збірки. */
    /** 21.12.2026: модератор прибирає соцмережі гравця. */
    public static void modClearSoc(String nick) throws IOException {
        Friends.ask("prof_soc_clear", "nick", nick);
    }

    public static void modClearAbout(String nick) throws IOException {
        Friends.ask("chat_mod", "op", "clear_about", "nick", nick);
    }

    /** 18.12.2026: прибрати своє повідомлення з загального чату (ховається в усіх). */
    /** Скільки секунд після надсилання своє повідомлення ще можна змінити (межа сервера). */
    public static final long EDIT_SEC = 86400;

    /** 20.12.2026 (гаммер: «редагування свого повідомлення»): змінити текст свого повідомлення. */
    public static void edit(long id, String text) throws IOException {
        // 29.12.2026: новий текст видно одразу; сервер відмовив: попередній повертається
        String was = null;
        long before = 0;
        synchronized (messages) {
            for (Message m : messages) if (m.id == id) {
                was = m.text;
                before = m.edited;
            }
        }
        if (was != null) edited(id, text, clock());
        try {
            JsonNode r = Friends.ask("chat_edit", "id", String.valueOf(id), "text", text);
            edited(id, r.path("text").asText(text), r.path("edited").asLong(clock()));
        } catch (IOException | RuntimeException e) {
            if (was != null) edited(id, was, before);
            throw e;
        }
    }

    private static void edited(long id, String text, long at) {
        synchronized (messages) {
            for (Message m : messages) if (m.id == id) {
                m.text = text;
                m.edited = at;
                version++;
            }
        }
        changed();
    }

    public static void deleteMine(long id) throws IOException {
        // 29.12.2026: зникає одразу; сервер відмовив: стає назад на своє місце
        Message gone = null;
        synchronized (messages) {
            for (Message m : messages) if (m.id == id) gone = m;
            if (gone != null) messages.remove(gone);
        }
        changed();
        try {
            Friends.ask("chat_delete", "id", String.valueOf(id));
        } catch (IOException | RuntimeException e) {
            if (gone != null) {
                synchronized (messages) {
                    int at = 0;
                    while (at < messages.size() && messages.get(at).id < id) at++;
                    if (at == messages.size() || messages.get(at).id != id) messages.add(at, gone);
                }
                changed();
            }
            throw e;
        }
    }

    /** Модератор: сховати повідомлення. */
    public static void modHide(long id) throws IOException {
        Friends.ask("chat_mod", "op", "hide", "id", String.valueOf(id));
        synchronized (messages) {
            messages.removeIf(m -> m.id == id);
        }
        changed();
    }

    /** 19.12.2026: модератор видаляє повідомлення в усіх (як гравець своє), і в Discord теж. */
    public static void modDelete(long id) throws IOException {
        Friends.ask("chat_mod", "op", "delete", "id", String.valueOf(id));
        synchronized (messages) {
            messages.removeIf(m -> m.id == id);
        }
        changed();
    }

    /** 19.12.2026: модератор видаляє останні {@code n} повідомлень чату (10, 20, 50, 100); повертає, скільки видалено. */
    public static int modClear(int n) throws IOException {
        JsonNode r = Friends.ask("chat_mod", "op", "clear", "n", String.valueOf(n));
        java.util.Set<Long> gone = new java.util.HashSet<Long>();
        for (JsonNode k : r.path("ids")) gone.add(k.asLong());
        synchronized (messages) {
            messages.removeIf(m -> gone.contains(m.id));
        }
        changed();
        return r.path("count").asInt(gone.size());
    }

    /** Модератор: мут на {@code minutes} хв (0: зняти). */
    public static void modMute(String nick, int minutes) throws IOException {
        if (minutes <= 0) Friends.ask("chat_mod", "op", "unmute", "nick", nick);
        else Friends.ask("chat_mod", "op", "mute", "nick", nick, "minutes", String.valueOf(minutes));
    }

    /** Покарання «назавжди» (сервер ставить 01.01.2100). */
    public static final int FOREVER = -1;

    /**
     * 21.12.2026 (гаммер: «можливість мютити на тиждень і назавжди - для злісних довбойобів»): мут ({@code ban} false: не
     * пише в загальне, у темах і коментарях) чи бан у спільноті ({@code ban} true: ще й особисті, друзі, паті, публікації) на
     * {@code minutes} хв до тижня або {@link #FOREVER}. {@code reason} видно на сторінці модератора і в Telegram.
     */
    public static void modPunish(String nick, boolean ban, int minutes, String reason) throws IOException {
        String r = reason == null ? "" : reason.trim();
        if (minutes == FOREVER) Friends.ask("chat_mod", "op", ban ? "ban" : "mute", "nick", nick, "forever", "1", "reason", r);
        else Friends.ask("chat_mod", "op", ban ? "ban" : "mute", "nick", nick, "minutes", String.valueOf(Math.max(1, Math.min(10080, minutes))), "reason", r);
    }

    // ------------------------------------------------------------------ «Не бачити цього гравця» (лише в цьому лаунчері)

    /** Префікс ключа «Приховати» для людей з Discord. */
    public static final String DISCORD_KEY = "discord:";

    public static Set<String> ignored() {
        Set<String> out = new TreeSet<String>();
        for (String s : LauncherPrefs.getString(PREF_IGNORE, "").split(",")) if (!s.trim().isEmpty()) out.add(s.trim().toLowerCase(Locale.ROOT));
        return out;
    }

    public static boolean isIgnored(String nick) {
        return nick != null && ignored().contains(nick.toLowerCase(Locale.ROOT));
    }

    public static void setIgnored(String nick, boolean ignore) {
        Set<String> s = ignored();
        if (ignore) s.add(nick.toLowerCase(Locale.ROOT));
        else s.remove(nick.toLowerCase(Locale.ROOT));
        LauncherPrefs.set(PREF_IGNORE, String.join(",", s));
        changed();
    }
}
