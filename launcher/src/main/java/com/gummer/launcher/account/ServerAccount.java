package com.gummer.launcher.account;

import com.gummer.launcher.util.LauncherUa;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.shared.Toolbox;
import com.gummer.launcher.shared.TrustedTls;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.util.SharedLocale;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

/**
 * 1.33: необов'язковий акаунт сервера (AuthMe) у лаунчері: вхід, реєстрація заздалегідь і скіни.
 *
 * <p>Гравець і далі може грати з будь-яким локальним акаунтом без цього. Акаунт сервера потрібен лише для
 * того, щоб завантажити скін на наші сервери (SkinsRestorer) або зареєструвати нік до першого входу в гру
 * (тоді на сервері лишається лише {@code /login пароль}).</p>
 *
 * <p>Сервер: {@code /api/launcher/<дія>} на сайті скінів (node01, {@code resources/server/launcherApi.php}).
 * Хост вибирає сервер скінів: {@code dayz.gummercraft.fun} для StalDayZ, {@code skin.gummercraft.fun} для
 * GummerCraft (Main). Акаунти AuthMe в обох спільні, тож один токен діє на обох.</p>
 *
 * <p>Пароль ніде не зберігається: після входу лишається лише токен (30 днів) у {@code launcher-ui.json}.
 * Зміна пароля в грі чи адміном робить токен недійсним, тоді лаунчер просить увійти знову.</p>
 *
 * <p>30.11.2026 (власник прийняв після розбору безпеки входу в гру без пароля): токен на Windows зберігається
 * зашифрованим DPAPI ({@code CryptProtectData}, ключ облікового запису Windows), тож скопійований на інший ПК чи
 * іншому користувачу файл налаштувань токена не віддає. Старий відкритий токен перешифровується при першому читанні.
 * Не вийшло розшифрувати: як вихід з акаунта.</p>
 *
 * <p>Лише модуль {@code launcher}: класи {@code launcher-shared} старий exe (bootstrap 1.29-1.31) підміняє своїми.</p>
 */
public final class ServerAccount {

    /** Сервери скінів. */
    public enum Target {
        STALDAYZ("serverAccountUrl.staldayz", "https://dayz.gummercraft.fun/api/launcher", "StalDayZ"),
        GUMMERCRAFT("serverAccountUrl.gummercraft", "https://skin.gummercraft.fun/api/launcher", "GummerCraft");

        final String property;
        final String fallback;
        public final String title;

        Target(String property, String fallback, String title) {
            this.property = property;
            this.fallback = fallback;
            this.title = title;
        }
    }

    public static final class Login {
        public final String token;
        public final String nick;
        public final String uuid;
        public final long expires;

        Login(String token, String nick, String uuid, long expires) {
            this.token = token;
            this.nick = nick;
            this.uuid = uuid;
            this.expires = expires;
        }
    }

    public static final class Status {
        public final String nick;
        public final String uuid;
        public final boolean hasSkin;
        /** 24.12.2026: сервер пам'ятає попередній скін, його можна повернути ({@link ServerAccount#undoSkin}). */
        public final boolean hasPrev;

        Status(String nick, String uuid, boolean hasSkin, boolean hasPrev) {
            this.hasPrev = hasPrev;
            this.nick = nick;
            this.uuid = uuid;
            this.hasSkin = hasSkin;
        }
    }

    /** Відмова сервера з кодом ({@code bad_credentials}, {@code nick_taken}...) або {@code network}. */
    public static final class AccountException extends IOException {
        public final String code;
        public final int retryAfter;
        /** 29.11.2026: для {@code upload_offset} скільки байт уже на сервері, інакше -1. */
        public long have = -1;
        /** 05.12.2026: вхід через Microsoft ({@code ms_link_needed}, {@code ms_no_account}): нік акаунта і підписаний результат перевірки. */
        public String nick, proof;
        /** 06.12.2026: {@code bad_credentials} при вході, а такого ніка на сервері немає зовсім (сервер з 06.12 каже {@code account:false}). */
        public boolean noAccount;
        /** 18.12.2026: уся відповідь сервера з помилкою (чат: {@code wait} для chat_slow, {@code hosts} для chat_link) або null. */
        public JsonNode body;

        public AccountException(String code, int retryAfter, Throwable cause) {
            super(code, cause);
            this.code = code;
            this.retryAfter = retryAfter;
        }

        /** Текст для гравця з мовного файлу ({@code serverAccount.error.<код>}). */
        public String text() {
            // 29.12.2026: вхід завжди каже, скільки чекати; без часу це межа іншого запиту, і пароль тут ні до чого
            if ("rate_limited".equals(code) && retryAfter > 0) return SharedLocale.tr("serverAccount.error.rate_limited_for", Math.max(1, (retryAfter + 59) / 60));
            String key = "serverAccount.error." + code;
            String s = SharedLocale.tr(key);
            if (s == null || s.startsWith("${")) s = SharedLocale.tr("serverAccount.error.unknown", code);
            return s;
        }

        public boolean isTokenInvalid() {
            return "token_invalid".equals(code);
        }
    }

    private static final int TIMEOUT_MS = 20000;
    private static final int SKIN_TIMEOUT_MS = 90000;
    private static final ObjectMapper MAPPER = Json.newMapper();

    private static final String K_TOKEN = "serverAccountToken";
    private static final String K_NICK = "serverAccountNick";
    private static final String K_UUID = "serverAccountUuid";
    private static final String K_EXPIRES = "serverAccountExpires";
    /** 27.12.2026: увійшли без «Запам'ятати на цьому ПК»: наступний запуск лаунчера цей вхід забуває. */
    private static final String K_TEMP = "serverAccountTemp";

    private final Properties properties;

    public ServerAccount(Properties launcherProperties) {
        this.properties = launcherProperties;
    }

    // ------------------------------------------------------------------ збережений вхід

    private static final String DPAPI = "dpapi:";
    /** Останній розшифрований токен (DPAPI на кожне читання не смикаємо: saved() питають часто). */
    private static volatile String[] plainCache;

    /** Токен для запису: на Windows зашифрований DPAPI, інакше як є. */
    static String protect(String token) {
        if (token == null || token.isEmpty() || !com.sun.jna.Platform.isWindows()) return token;
        try {
            byte[] enc = com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(token.getBytes(StandardCharsets.UTF_8));
            return DPAPI + java.util.Base64.getEncoder().encodeToString(enc);
        } catch (Throwable t) {
            java.util.logging.Logger.getLogger(ServerAccount.class.getName()).info("DPAPI protect failed: " + t);
            return token;
        }
    }

    /** Токен з налаштувань: розшифрований, або "" (зашифрований іншим ПК чи користувачем). */
    static String unprotect(String stored) {
        if (stored == null || !stored.startsWith(DPAPI)) return stored == null ? "" : stored;
        String[] c = plainCache;
        if (c != null && c[0].equals(stored)) return c[1];
        try {
            byte[] dec = com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(java.util.Base64.getDecoder().decode(stored.substring(DPAPI.length())));
            String plain = new String(dec, StandardCharsets.UTF_8);
            plainCache = new String[]{stored, plain};
            return plain;
        } catch (Throwable t) {
            java.util.logging.Logger.getLogger(ServerAccount.class.getName()).info("DPAPI unprotect failed: " + t);
            return "";
        }
    }

    /** Вхід без «Запам'ятати» зроблено в цьому запуску. */
    private static volatile boolean tempHere;
    private static volatile boolean keepNext = true;

    /** Галочка «Запам'ятати на цьому ПК» для наступного входу чи реєстрації. */
    public static void keepNext(boolean keep) {
        keepNext = keep;
    }

    /** Теперішній вхід діє лише до закриття лаунчера. */
    static boolean temporary() {
        return tempHere;
    }

    private static void dropOldTemporary() {
        if (tempHere || !LauncherPrefs.getBoolean(K_TEMP, false)) return;
        LauncherPrefs.set(K_TEMP, false);
        LauncherPrefs.set(K_TOKEN, "");
        LauncherPrefs.set(K_EXPIRES, "0");
    }

    /** Збережений вхід або null (немає чи прострочений). */
    public static Login saved() {
        dropOldTemporary();
        String stored = LauncherPrefs.getString(K_TOKEN, "");
        if (stored.isEmpty()) return null;
        String token = unprotect(stored);
        if (token.isEmpty()) {
            forget();
            return null;
        }
        if (!stored.startsWith(DPAPI)) {
            String p = protect(token);
            if (!p.equals(token)) LauncherPrefs.set(K_TOKEN, p);
        }
        long exp;
        try {
            exp = Long.parseLong(LauncherPrefs.getString(K_EXPIRES, "0"));
        } catch (NumberFormatException e) {
            exp = 0;
        }
        if (exp * 1000L < System.currentTimeMillis()) {
            forget();
            return null;
        }
        return new Login(token, LauncherPrefs.getString(K_NICK, ""), LauncherPrefs.getString(K_UUID, ""), exp);
    }

    /*
     * 19.12.2026, тест гаммера (147, 158): «Після зміни аккаунту чат лишається так наче я досі на попередньому», «пишу в
     * підтримку - пвд прийшло від теста». Про вхід і вихід ніхто нікого не сповіщав. Тепер один сигнал для всіх, кому
     * важливо, хто зараз в акаунті (чат, push, підтримка): інший нік, вхід чи вихід. Той самий нік ще раз не сигнал.
     */
    private static final java.util.List<Runnable> accountListeners = new java.util.concurrent.CopyOnWriteArrayList<Runnable>();

    /** Кличеться в потоці, що ввійшов чи вийшов (може бути і потік вікна): без мережі і довгої роботи. */
    public static void addAccountListener(Runnable r) {
        accountListeners.add(r);
    }

    public static void removeAccountListener(Runnable r) {
        accountListeners.remove(r);
    }

    /** Нік збереженого входу, без розшифровки токена; порожній: входу немає. */
    public static String savedNick() {
        dropOldTemporary();
        return LauncherPrefs.getString(K_TOKEN, "").isEmpty() ? "" : LauncherPrefs.getString(K_NICK, "");
    }

    /**
     * 30.12.2026 (#772): UUID, за яким сервер знає голову цього ніка. Гравець додав локальний нік Krabova_palocka, а його
     * акаунт KRABOVA_PALOCKA: скін у них один (сервер шукає без регістру), а офлайн-UUID різні, тож у списку був Стів.
     */
    public static String headUuid(String nick) {
        return headUuid(nick, savedNick(), LauncherPrefs.getString(K_UUID, ""));
    }

    static String headUuid(String nick, String account, String accountUuid) {
        if (account.isEmpty() || !account.equalsIgnoreCase(nick)) return com.gummer.launcher.util.OfflineUuid.standard(nick);
        return accountUuid.isEmpty() ? com.gummer.launcher.util.OfflineUuid.standard(account) : accountUuid;
    }

    /** 23.12.2026: ключ налаштування цього акаунта: на спільному ПК брат не бачить чужих сповіщень і чернеток. */
    public static String own(String key) {
        String n = savedNick();
        return n.isEmpty() ? key : key + "@" + n.toLowerCase(java.util.Locale.ROOT);
    }

    private static void accountChanged(String was) {
        if (savedNick().equalsIgnoreCase(was)) return;
        for (Runnable r : accountListeners) {
            try {
                r.run();
            } catch (RuntimeException e) {
                java.util.logging.Logger.getLogger(ServerAccount.class.getName())
                        .log(java.util.logging.Level.WARNING, "Account listener failed", e);
            }
        }
    }

    private static void remember(Login l) {
        String was = savedNick();
        boolean same = was.equalsIgnoreCase(l.nick);
        if (!was.isEmpty() && !same) { // інший акаунт: спершу повний вихід, щоб чат, друзі та прикраси старого не перейшли до нового
            Friends.signingOut();
            forget();
            was = "";
        }
        boolean temp = same ? tempHere : !keepNext;
        tempHere = temp;
        LauncherPrefs.set(K_TEMP, temp);
        if (temp) KnownAccounts.remove(l.nick);
        else KnownAccounts.put(l);
        LauncherPrefs.set(K_NICK, l.nick);
        LauncherPrefs.set(K_UUID, l.uuid);
        LauncherPrefs.set(K_EXPIRES, String.valueOf(l.expires));
        LauncherPrefs.set(K_TOKEN, protect(l.token));
        if (!same) AccountCache.swap(l.nick);
        accountChanged(was);
    }

    /** Вийти з усім, що належить цьому акаунту: друзі бачать, що ти не в мережі, кеш вікна порожній. */
    public static void leave() {
        Friends.signingOut();
        forget();
        AccountCache.clear();
    }

    /**
     * 27.12.2026, «Змінити акаунт»: увійти в акаунт зі списку без пароля.
     *
     * @return null: вхід уже не діє, потрібен пароль
     */
    public static Login use(String nick) {
        KnownAccounts.Entry e = KnownAccounts.find(nick);
        Login l = e == null ? null : e.login();
        if (l == null) return null;
        keepNext = true;
        remember(l);
        return l;
    }

    private static final long RENEW_LEFT_SEC = 23 * 86400L, RENEW_EVERY_MS = 12 * 3600_000L;
    private static final java.util.concurrent.atomic.AtomicLong renewAt = new java.util.concurrent.atomic.AtomicLong();

    /**
     * 27.12.2026: вхід діє 30 днів, але доки лаунчером користуються, раз на тиждень береться новий строк для кожного акаунта
     * цього ПК. Персонал сервер не подовжує. Мережа, у фоні.
     */
    void renew() {
        long now = System.currentTimeMillis(), last = renewAt.get();
        if (now - last < RENEW_EVERY_MS || !renewAt.compareAndSet(last, now)) return;
        java.util.Map<String, Login> all = new java.util.LinkedHashMap<String, Login>();
        for (KnownAccounts.Entry e : KnownAccounts.list()) {
            if (due(e.expires, now) && e.login() != null) all.put(e.nick, e.login());
        }
        for (Login l : all.values()) {
            try {
                renewed(loginFrom(post(Target.GUMMERCRAFT, "s/renew", form("token", l.token), TIMEOUT_MS)), l.token);
            } catch (IOException | RuntimeException e) {
                java.util.logging.Logger.getLogger(ServerAccount.class.getName()).info("Sign-in not renewed: " + e.getMessage());
            }
        }
    }

    static boolean due(long expires, long nowMs) {
        long left = expires - nowMs / 1000L;
        return left > 0 && left < RENEW_LEFT_SEC;
    }

    private static synchronized void renewed(Login l, String was) {
        KnownAccounts.renewed(l, was);
        Login now = saved();
        if (now == null || !now.token.equals(was)) return; // поки сервер відповідав, акаунт змінили
        LauncherPrefs.set(K_EXPIRES, String.valueOf(l.expires));
        LauncherPrefs.set(K_TOKEN, protect(l.token));
    }

    /** Вийти: забути токен (на сервері нічого не міняється). */
    public static void forget() {
        String was = savedNick();
        tempHere = false;
        LauncherPrefs.set(K_TEMP, false);
        LauncherPrefs.set(K_TOKEN, "");
        LauncherPrefs.set(K_EXPIRES, "0");
        accountChanged(was);
    }

    // ------------------------------------------------------------------ запити

    public Login login(String nick, String password) throws IOException {
        JsonNode n = post(Target.STALDAYZ, "login", form("username", nick, "password", password), TIMEOUT_MS);
        Login l = loginFrom(n);
        remember(l);
        return l;
    }

    /** Відповідь дії {@code forgot}: чи є акаунт, чи збігається адреса гравця ({@code last}, {@code reg}, {@code none}), підпис для звернення. */
    public static final class ForgotCheck {
        public final boolean account;
        public final String ip, proof;

        ForgotCheck(boolean account, String ip, String proof) {
            this.account = account;
            this.ip = ip;
            this.proof = proof;
        }

        public boolean ipMatches() {
            return "last".equals(ip) || "reg".equals(ip);
        }
    }

    /**
     * 06.12.2026 (тікети «забув пароль»): перед зверненням спитати сервер, чи є такий акаунт і чи пишемо з тієї ж адреси,
     * з якої в нього заходили. Самі адреси сервер не віддає; підписаний {@code proof} іде в атрибут звернення, і helper
     * Chatwoot показує адміну, збігається адреса чи ні.
     */
    public ForgotCheck forgot(String nick) throws IOException {
        JsonNode n = post(Target.STALDAYZ, "forgot", form("username", nick), TIMEOUT_MS);
        boolean account = n.path("account").asBoolean(true);
        return new ForgotCheck(account, n.path("ip").asText(""), n.hasNonNull("proof") ? n.path("proof").asText() : null);
    }

    public Login register(String nick, String password) throws IOException {
        JsonNode n = post(Target.STALDAYZ, "register", form("username", nick, "password", password), TIMEOUT_MS);
        Login l = loginFrom(n);
        remember(l);
        return l;
    }

    /**
     * 05.12.2026: вхід через ліцензію Minecraft, крок 1: одноразовий код для перевірки (дія {@code ms_challenge}).
     * Токен Microsoft на наш сервер не йде ніколи: з цим кодом лаунчер сам іде до Mojang ({@link MicrosoftGc}).
     */
    public String msChallenge() throws IOException {
        return post(Target.STALDAYZ, "ms_challenge", form(), TIMEOUT_MS).path("challenge").asText("");
    }

    /**
     * Крок 2: сервер питає Mojang, чи власник ліцензії {@code name} щойно зайшов з кодом {@code challenge}. Акаунт уже
     * прив'язано: вхід. Інакше {@link AccountException} {@code ms_link_needed} (є акаунт з цим ніком, потрібен його
     * старий пароль) чи {@code ms_no_account} (створити), обидва з {@code nick} і {@code proof}.
     */
    public Login msLogin(String challenge, String name) throws IOException {
        Login l = loginFrom(post(Target.STALDAYZ, "ms_login", form("challenge", challenge, "name", name), TIMEOUT_MS));
        remember(l);
        return l;
    }

    /** Прив'язати ліцензію до наявного акаунта з тим самим ніком: старий пароль цього акаунта. */
    public Login msLink(String proof, String password) throws IOException {
        Login l = loginFrom(post(Target.STALDAYZ, "ms_link", form("proof", proof, "password", password), TIMEOUT_MS));
        remember(l);
        return l;
    }

    /**
     * 29.12.2026: прив'язати ліцензію до акаунта, в який щойно увійшли паролем. Теперішній вхід не міняється: поки сервер
     * питає Mojang, гравець міг перейти на інший акаунт.
     *
     * @param challenge код, який лаунчер уже підтвердив у Mojang
     * @return чи ліцензія тепер прив'язана (або вже була)
     */
    boolean linkLicence(String challenge, String licenceNick, String password) throws IOException {
        try {
            loginFrom(post(Target.STALDAYZ, "ms_login", form("challenge", challenge, "name", licenceNick), TIMEOUT_MS));
            return true; // уже одне ціле
        } catch (AccountException e) {
            if (!"ms_link_needed".equals(e.code) || e.proof == null) return false;
            loginFrom(post(Target.STALDAYZ, "ms_link", form("proof", e.proof, "password", password), TIMEOUT_MS));
            return true;
        }
    }

    /** Новий акаунт ГК з ніком ліцензії (такого ніка ще немає). */
    public Login msCreate(String proof) throws IOException {
        Login l = loginFrom(post(Target.STALDAYZ, "ms_create", form("proof", proof), TIMEOUT_MS));
        remember(l);
        return l;
    }

    /**
     * 30.11.2026: одноразовий дозвіл увійти в гру без {@code /login} (дія {@code ticket}, {@code launcherApi.php}).
     * {@code kind}: {@code dz} StalDayZ (секрет іде грі, див. {@link LoginTicket}), {@code gc} GummerCraft (сервер
     * запам'ятовує лише нік і адресу). Персоналу сервер дозволу не дає ({@code staff}).
     */
    public String ticket(Login login, String kind) throws IOException {
        JsonNode n = post(Target.STALDAYZ, "ticket", form("token", login.token, "kind", kind), 6000);
        return n.path("ticket").asText("");
    }

    /**
     * 30.11.2026: «Вийти на всіх пристроях»: сервер робить недійсними всі видані раніше токени і дозволи на вхід, цей
     * пристрій отримує новий токен і лишається в акаунті.
     */
    public Login logoutAll(Login login) throws IOException {
        JsonNode n = post(Target.STALDAYZ, "logout_all", form("token", login.token), TIMEOUT_MS);
        Login l = loginFrom(n);
        remember(l);
        return l;
    }

    /**
     * 30.11.2026 (варіант 1 пункту «у гру без пароля»): новий пароль гри за токеном, без старого пароля. Сервер міняє
     * хеш AuthMe (діє на StalDayZ і GummerCraft одразу), старі токени гаснуть, цьому пристрою новий. Персоналу сервер
     * відмовляє ({@code staff_password}): вони міняють пароль у грі зі старим.
     */
    public Login newPassword(Login login, String password) throws IOException {
        JsonNode n = post(Target.STALDAYZ, "password", form("token", login.token, "password", password), TIMEOUT_MS);
        Login l = loginFrom(n);
        remember(l);
        return l;
    }

    public Status status(Target target, Login login) throws IOException {
        JsonNode n = post(target, "status", form("token", login.token), TIMEOUT_MS);
        return new Status(n.path("nick").asText(login.nick), n.path("uuid").asText(login.uuid), n.path("skin").asBoolean(false), n.path("prev").asBoolean(false));
    }

    /**
     * 1.33: «Особистий кабінет» (дія profile, лише дані самого гравця за токеном). Поля: registered, last_login (мс),
     * stats (чи є дані Plan і LuckPerms), first_join, total_ms, servers [{name, ms, last, sessions}], kills, deaths,
     * groups [{net, name, expires (с, 0 = назавжди)}], regions [{server, name}] (якщо сервер їх знає).
     */
    public JsonNode profile(Login login) throws IOException {
        return post(Target.STALDAYZ, "profile", form("token", login.token), TIMEOUT_MS);
    }

    /**
     * 29.11.2026: друзі і запрошення в гру (дії {@code /api/launcher/s/<дія>}, {@code launcherSocial.php} на node01):
     * state, add, answer, cancel, remove, bye. Див. {@link Friends}.
     */
    public JsonNode social(Login login, String action, int timeoutMs, String... kv) throws IOException {
        String[] all = new String[kv.length + 6];
        all[0] = "token";
        all[1] = login.token;
        all[2] = "ui_lang"; // 25.12.2026: якою мовою лаунчер автора, щоб чужий лаунчер знав, чи перекладати його слова
        all[3] = com.gummer.launcher.manage.DescTranslate.ukrainian() ? "uk" : "en";
        all[4] = "skins"; // 27.12.2026: цей лаунчер знає публікації-скіни; без цього сервер їх не показує в стрічці і новинах
        all[5] = "1";
        System.arraycopy(kv, 0, all, 6, kv.length);
        return post(Target.GUMMERCRAFT, "s/" + action, form(all), timeoutMs);
    }

    /**
     * 18.12.2026: дії спільноти без токена ({@code hello}, {@code online}, {@code card}, {@code chat_list}): читати і
     * рахуватись в онлайні можуть і ті, хто не ввійшов. Див. {@link Community}.
     */
    public JsonNode socialPublic(String action, int timeoutMs, String... kv) throws IOException {
        String[] all = java.util.Arrays.copyOf(kv, kv.length + 2);
        all[kv.length] = "skins";
        all[kv.length + 1] = "1";
        return post(Target.GUMMERCRAFT, "s/" + action, form(all), timeoutMs);
    }

    /**
     * 07.12.2026 (скін-система, тест): скіни гравців за ніками з бази SkinsRestorer GummerCraft, без токена:
     * {@code {"skins": {"нік малими": {"value", "signature", "from": "gc" | "dayz"}}}}; ніка без скіна у відповіді немає.
     * {@code from: dayz}: скіна GummerCraft немає, це скін StalDayZ. Див. {@code com.gummer.launcher.lan.GameSkins}.
     */
    public JsonNode textures(String... names) throws IOException {
        return post(Target.GUMMERCRAFT, "textures", form("names", String.join(",", names)), 5000);
    }

    public void uploadSkin(Target target, Login login, byte[] png, boolean slim) throws IOException {
        String boundary = "----GummerCraft" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        part(out, boundary, "token", null, login.token.getBytes(StandardCharsets.UTF_8));
        part(out, boundary, "slim", null, (slim ? "1" : "0").getBytes(StandardCharsets.UTF_8));
        part(out, boundary, "file", "skin.png", png);
        out.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        post(target, "skin", new Body(out.toByteArray(), "multipart/form-data; boundary=" + boundary, login.token), SKIN_TIMEOUT_MS);
        // 14.11.2026: «готово» лише тоді, коли сервер справді прив'язав скін до гравця, а не лише відповів ok
        if (!status(target, login).hasSkin) throw new AccountException("skin_not_saved", 0, null);
        FriendHeads.forget(login.uuid); // своя голова в «Спільноті» і друзях одразу нова
    }

    /**
     * 24.12.2026: вдягнути скін з каталогу ({@link SkinCatalog}): він уже підписаний, тож MineSkin нічого не генерує.
     */
    public void wearSkin(Target target, Login login, String id) throws IOException {
        ready(post(target, "skin", form("token", login.token, "mineskin", id), SKIN_TIMEOUT_MS), login);
    }

    /** 24.12.2026: повернути попередній скін; теперішній стає попереднім. PNG повернутого скіна або null (не завантажився). */
    public byte[] undoSkin(Target target, Login login) throws IOException {
        return SkinCatalog.png(ready(post(target, "skin", form("token", login.token, "undo", "1"), SKIN_TIMEOUT_MS), login));
    }

    /** 24.12.2026 (гаммер: «збереження хоча б 10 останніх скінів»): скіни гравця на цьому сервері, найновіші вгорі. */
    public List<SkinCatalog.Past> skinHistory(Target target, Login login) throws IOException {
        List<SkinCatalog.Past> l = SkinCatalog.history(post(target, "status", form("token", login.token, "history", "1"), TIMEOUT_MS));
        if (l == null) throw new AccountException("not_available", 0, null);
        return l;
    }

    /** 25.12.2026 (тікет #679): прибрати з історії скін {@code tex} або всі ({@code null}), окрім того, що зараз на гравці. Що лишилось. */
    public List<SkinCatalog.Past> forgetSkin(Target target, Login login, String tex) throws IOException {
        List<SkinCatalog.Past> l = SkinCatalog.history(post(target, "status", form("token", login.token, "history", "1", "forget", tex == null ? "all" : tex), TIMEOUT_MS));
        if (l == null) throw new AccountException("not_available", 0, null);
        return l;
    }

    /** Вдягнути скін з історії: підпис Mojang зберігся на сервері, тож MineSkin нічого не генерує. */
    public void wearPast(Target target, Login login, String tex) throws IOException {
        ready(post(target, "skin", form("token", login.token, "hist", tex), SKIN_TIMEOUT_MS), login);
    }

    private static String ready(JsonNode n, Login login) throws AccountException {
        String tex = n.path("tex").asText("");
        if (tex.isEmpty()) throw new AccountException("skin_not_saved", 0, null);
        FriendHeads.forget(login.uuid);
        return tex;
    }

    /**
     * Скін для голови в кабінеті і на кнопці «Акаунт» (14.11.2026): спершу GummerCraft, потім StalDayZ, але лише там,
     * де гравець справді має скін (status). Маршрут download для гравця без скіна віддає стандартного Стіва з кодом 200,
     * тож раніше голова бралась лише зі StalDayZ, і в того, хто ставив скін тільки на GummerCraft, був Стів.
     * Скіна ніде немає: стандартний з GummerCraft (як і раніше), або null без мережі.
     */
    public byte[] ownSkin(Login login) {
        if (login == null) return null;
        for (Target t : new Target[]{Target.GUMMERCRAFT, Target.STALDAYZ}) {
            try {
                Status st = status(t, login);
                if (st.hasSkin) {
                    byte[] png = currentSkin(t, st.uuid);
                    if (png != null) return png;
                }
            } catch (IOException | RuntimeException e) {
                // недійсний токен чи немає мережі: пробуємо далі, у кінці стандартний
            }
        }
        return currentSkin(Target.GUMMERCRAFT, login.uuid);
    }

    /** Поточний скін гравця на сервері (PNG) або null. Той самий маршрут, що «Завантажити» на сайті скінів. */
    public byte[] currentSkin(Target target, String uuid) {
        if (uuid == null || uuid.isEmpty()) return null;
        TrustedTls.install();
        try {
            URL url = new URL(base(target).replaceAll("/api/launcher/?$", "") + "/api/client/skin/download/" + URLEncoder.encode(uuid, "UTF-8"));
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            try {
                conn.setConnectTimeout(TIMEOUT_MS);
                conn.setReadTimeout(TIMEOUT_MS);
                conn.setRequestProperty("User-Agent", LauncherUa.USER_AGENT);
                if (conn.getResponseCode() != 200) return null;
                String type = conn.getContentType();
                if (type == null || !type.toLowerCase().startsWith("image/")) return null;
                return readAll(conn.getInputStream(), 1 << 20);
            } finally {
                conn.disconnect();
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ HTTP

    private static Login loginFrom(JsonNode n) throws AccountException {
        String token = n.path("token").asText("");
        if (token.isEmpty()) throw new AccountException("server_error", 0, null);
        return new Login(token, n.path("nick").asText(""), n.path("uuid").asText(""), n.path("expires").asLong(0));
    }

    /** 29.11.2026: повна адреса дії соцмережі ({@code /api/launcher/s/<дія>}) для {@link FriendTransfer}. */
    String socialUrl(String action) {
        return base(Target.GUMMERCRAFT) + "/s/" + action;
    }

    private String base(Target target) {
        String v = properties == null ? null : properties.getProperty(target.property);
        v = v == null || v.trim().isEmpty() ? target.fallback : v.trim();
        return v.endsWith("/") ? v.substring(0, v.length() - 1) : v;
    }

    private static final class Body {
        final byte[] data;
        final String type;
        /** Токен, з яким пішов запит, або null для публічних дій (див. {@link #post}, {@code token_invalid}). */
        final String token;

        Body(byte[] data, String type, String token) {
            this.data = data;
            this.type = type;
            this.token = token;
        }
    }

    private static Body form(String... kv) throws IOException {
        StringBuilder sb = new StringBuilder();
        String token = null;
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (sb.length() > 0) sb.append('&');
            sb.append(URLEncoder.encode(kv[i], "UTF-8")).append('=').append(URLEncoder.encode(kv[i + 1] == null ? "" : kv[i + 1], "UTF-8"));
            if ("token".equals(kv[i])) token = kv[i + 1];
        }
        return new Body(sb.toString().getBytes(StandardCharsets.UTF_8), "application/x-www-form-urlencoded; charset=UTF-8", token);
    }

    /**
     * 21.12.2026 (гаммер: «пропонує увійти в аккаунт ... коли я туди заходжу - я залогінений»): вхід стирається лише
     * тоді, коли сервер відкинув саме той токен, що зараз збережено. Раніше {@code token_invalid} стирав вхід на будь-
     * якому запиті: публічна дія, якої сервер ще не знає ({@code shots_list} до викладки), падає в перевірку токена без
     * токена і теж дає {@code token_invalid}, тож вкладка «Скріншоти спільноти» розлогінювала гравця. Так само старий
     * фоновий запит з попереднім токеном не має права викинути гравця, який щойно ввійшов заново.
     */
    private static boolean rejectsSaved(Body body) {
        if (body.token == null || body.token.isEmpty()) return false;
        Login now = saved();
        return now != null && body.token.equals(now.token);
    }

    private JsonNode post(Target target, String action, Body body, int timeout) throws IOException {
        HttpURLConnection conn;
        int code;
        byte[] resp;
        TrustedTls.install();
        try {
            conn = (HttpURLConnection) new URL(base(target) + "/" + action).openConnection();
            conn.setConnectTimeout(Math.min(TIMEOUT_MS, timeout));
            conn.setReadTimeout(timeout);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("User-Agent", LauncherUa.USER_AGENT);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("Accept-Encoding", "gzip"); // список онлайн на 1000 гравців: ~200 КБ проти ~25
            conn.setRequestProperty("Content-Type", body.type);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.data);
            }
            code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            if (in != null && "gzip".equalsIgnoreCase(conn.getContentEncoding())) in = new java.util.zip.GZIPInputStream(in);
            resp = in == null ? new byte[0] : readAll(in, 1 << 20);
        } catch (IOException e) {
            throw new AccountException("network", 0, e);
        }
        JsonNode n;
        try {
            n = com.gummer.launcher.util.Json.noHtml(MAPPER.readTree(resp));
        } catch (IOException e) {
            n = null;
        }
        if (n == null || !n.isObject()) {
            throw new AccountException(code >= 500 || code == 0 ? "server_down" : "server_error", 0, null);
        }
        if (!n.path("ok").asBoolean(false)) {
            String err = n.path("error").asText("server_error");
            if ("token_invalid".equals(err)) {
                if (body.token != null) KnownAccounts.stale(body.token);
                if (rejectsSaved(body)) forget();
                else if (body.token == null) err = "server_error"; // публічна дія без токена: сервер її не знає
            }
            // 20.12.2026 (#541): MineSkin відхилив сам файл («Image is banned»), повтор не допоможе: просимо інший PNG
            if ("mineskin_failed".equals(err) && "rejected".equals(n.path("reason").asText(""))) err = "skin_rejected";
            AccountException ae = new AccountException(err, n.path("retryAfter").asInt(0), null);
            ae.nick = n.hasNonNull("nick") ? n.path("nick").asText() : null;
            ae.proof = n.hasNonNull("proof") ? n.path("proof").asText() : null;
            ae.noAccount = n.has("account") && !n.path("account").asBoolean(true);
            ae.body = n;
            throw ae;
        }
        return n;
    }

    private static void part(OutputStream out, String boundary, String name, String filename, byte[] data) throws IOException {
        StringBuilder h = new StringBuilder("--").append(boundary).append("\r\n")
                .append("Content-Disposition: form-data; name=\"").append(name).append('"');
        if (filename != null) h.append("; filename=\"").append(filename).append('"');
        h.append("\r\n");
        if (filename != null) h.append("Content-Type: image/png\r\n");
        h.append("\r\n");
        out.write(h.toString().getBytes(StandardCharsets.UTF_8));
        out.write(data);
        out.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] readAll(InputStream in, int limit) throws IOException {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = is.read(buf)) != -1) {
                out.write(buf, 0, r);
                if (out.size() > limit) throw new IOException("response too large");
            }
            return out.toByteArray();
        }
    }
}
