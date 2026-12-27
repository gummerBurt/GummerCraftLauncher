/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.server.ServerPing;
import com.gummer.launcher.util.Json;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 1.33 (13.11.2026): звіт про відключення від сервера, який гравець надсилає кнопкою «Надіслати звіт у техпідтримку» на екрані
 * відключення гри. Кнопку додають наші моди: GummerVibe (StalDayZ, Forge 1.16.5) і міні-мод {@code gcreport} у збірках GummerCraft на
 * Fabric. Мод пише в теку гри файл {@value #FILE_NAME}:
 * <pre>{"v":1,"kind":"disconnect","game":"staldayz"|"gummercraft","time":1731500000000,"server":"play.staldayz.com",
 *  "reason":"текст з екрана відключення","source":"gummervibe 2.x"}</pre>
 * Лаунчер, поки гра запущена, раз на 2 с перевіряє файл ({@code LaunchProcessHandler}), забирає його (видаляє, щоб мод бачив,
 * що звіт прийнято) і відкриває форму підтримки з готовою темою і текстом; лог гри додається галочкою, як завжди. Сам мод у мережу
 * нічого не шле: адреса Chatwoot, ліміти частоти і приховування токенів лишаються в лаунчері.
 * <p>
 * Другий вид запиту (13.11.2026): {@code "kind":"password"} з полем {@code "nick"} від «Забув пароль?» у вікні входу GummerVibe;
 * форма відкривається з текстом «Я забув пароль від акаунта ...». Що лаунчер слухає, мод знає з прапорця JVM
 * {@code -Dgummercraft.report=1} ({@code Runner.addPlatformArgs}); без нього мод одразу веде в Telegram-бот підтримки.
 */
public final class DisconnectReport {

    public static final String FILE_NAME = "gummercraft-report.json";
    /** Старіші запити (гра була запущена не з лаунчера, лаунчер тоді не працював) просто видаляються. */
    private static final long MAX_AGE_MS = 24L * 60 * 60 * 1000;
    private static final int MAX_REASON = 2000;
    private static final Logger log = Logger.getLogger(DisconnectReport.class.getName());

    /** {@code disconnect} (кнопка на екрані відключення) або {@code password} («Забув пароль?» у вікні входу GummerVibe). */
    public final String kind;
    public final String game;
    public final long time;
    public final String server;
    /** Адреса від мода, коли вона розійшлась з рядком {@code Connecting to} у лозі гри (тоді {@link #server} з логу), інакше порожньо. */
    public final String modServer;
    public final String reason;
    public final String source;
    /** Нік гравця (для {@code password}). */
    public final String nick;

    private DisconnectReport(String kind, String nick, String game, long time, String server, String modServer, String reason, String source) {
        this.modServer = modServer;
        this.kind = kind;
        this.nick = nick;
        this.game = game;
        this.time = time;
        this.server = server;
        this.reason = reason;
        this.source = source;
    }

    /** Забирає запит з теки гри: читає і видаляє файл. null, якщо файлу немає, він зіпсований або застарий. */
    public static DisconnectReport take(File gameDir) {
        if (gameDir == null) return null;
        File f = new File(gameDir, FILE_NAME);
        if (!f.isFile()) return null;
        try {
            JsonNode n = Json.newMapper().readTree(f);
            long time = n.path("time").asLong(f.lastModified());
            if (System.currentTimeMillis() - time > MAX_AGE_MS) {
                log.info("Disconnect report is too old, dropped: " + f);
                return null;
            }
            String reason = n.path("reason").asText("").trim();
            if (reason.length() > MAX_REASON) reason = reason.substring(0, MAX_REASON) + "...";
            String kind = n.path("kind").asText("disconnect");
            String server = n.path("server").asText("").trim();
            String modServer = "";
            if (!"password".equalsIgnoreCase(kind)) {
                // 28.11.2026 (тікети #148, #151): мод міг передати адресу попереднього сервера, лог гри знає справжню
                String logged = lastConnected(gameDir);
                if (logged != null && !sameServer(logged, server)) {
                    log.info("Disconnect report: the mod said " + (server.isEmpty() ? "(nothing)" : server) + ", the game log says " + logged);
                    modServer = server;
                    server = logged;
                }
            }
            return new DisconnectReport(kind, n.path("nick").asText("").trim(), n.path("game").asText(""), time, server, modServer, reason,
                    n.path("source").asText(""));
        } catch (IOException | RuntimeException e) {
            log.log(Level.WARNING, "Bad disconnect report " + f, e);
            return null;
        } finally {
            if (!f.delete()) f.deleteOnExit();
        }
    }

    // 07.12.2026 (тікет #278): адреса з комою («Connecting to mc,rpmserver.com, 25565») обривалась на комі, лаунчер її не
    // бачив і брав попередній сервер (наш). Тепер адреса без пробілів до останнього «, порт»
    private static final java.util.regex.Pattern CONNECTING = java.util.regex.Pattern.compile("Connecting to (\\S+), (\\d+)");
    /** Скільки кінця {@code latest.log} читати: рядок підключення завжди недалеко від екрана відключення. */
    private static final int LOG_TAIL = 2 * 1024 * 1024;

    /**
     * 28.11.2026 (тікети #148, #151): адреса останнього сервера, до якого гра підключалась, з рядка {@code Connecting to <host>, <port>}
     * у {@code logs/latest.log} (той самий рядок у 1.16.5 і новіших). Мод {@code gcreport} 1.0.0 брав адресу, запам'ятовану на
     * попередньому сервері: гравець ішов з play.gummercraft.fun на чужий ліцензійний сервер, а звіт писав наш. Порт 25565 не
     * пишемо. null, якщо логу чи рядка немає.
     */
    static String lastConnected(File gameDir) {
        File f = new File(new File(gameDir, "logs"), "latest.log");
        if (!f.isFile()) return null;
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r")) {
            long len = raf.length();
            long from = Math.max(0, len - LOG_TAIL);
            byte[] buf = new byte[(int) (len - from)];
            raf.seek(from);
            raf.readFully(buf);
            return lastConnected(new String(buf, java.nio.charset.StandardCharsets.ISO_8859_1));
        } catch (IOException | RuntimeException e) {
            log.log(Level.FINE, "Cannot read " + f, e);
            return null;
        }
    }

    static String lastConnected(String logText) {
        java.util.regex.Matcher m = CONNECTING.matcher(logText);
        String last = null;
        while (m.find()) last = "25565".equals(m.group(2)) ? m.group(1) : m.group(1) + ":" + m.group(2);
        return last;
    }

    /** Та сама адреса без різниці в регістрі, порту 25565 і крапці в кінці. */
    static boolean sameServer(String a, String b) {
        return norm(a).equals(norm(b));
    }

    private static String norm(String s) {
        String r = s == null ? "" : s.trim().toLowerCase(java.util.Locale.ROOT);
        if (r.endsWith(":25565")) r = r.substring(0, r.length() - 6);
        if (r.endsWith(".")) r = r.substring(0, r.length() - 1);
        return r;
    }

    /** Наш сервер: домени GummerCraft і StalDayZ з будь-якими піддоменами. Невідома адреса теж вважається нашою: вирішувати не нам. */
    public boolean isOurServer() {
        String h = norm(server);
        int colon = h.lastIndexOf(':');
        if (colon > 0 && h.indexOf(':') == colon) h = h.substring(0, colon);
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        if (h.isEmpty()) return true;
        if (h.endsWith(ServerPing.OWN_RELAY)) return false; // світ друга
        for (String d : new String[]{"gummercraft.fun", "staldayz.com"}) {
            if (h.equals(d) || h.endsWith("." + d)) return true;
        }
        return false;
    }

    /**
     * 28.11.2026 (тікети #148, #151): «Недійсна сесія» і схожі відмови: сервер вимагає вхід через Microsoft (ліцензію), а гра
     * запущена без неї або з простроченим входом. Наші сервери так не відмовляють, чужі ліцензійні постійно.
     */
    public boolean isInvalidSession() {
        if (isPassword()) return false;
        String r = reason.toLowerCase(java.util.Locale.ROOT);
        return r.contains("недійсна сесія") || r.contains("недействительная сессия") || r.contains("invalid session")
                || r.contains("verify username") || r.contains("not authenticated with minecraft");
    }

    /**
     * 09.12.2026 (тікет #127): дані від сервера дійшли зіпсованими (DecoderException, «Badly compressed packet»,
     * DataFormatException «incorrect header check»). Сервер тут ні до чого: пакети псує мережа гравця (провайдер, роутер,
     * VPN, антивірус з перевіркою трафіку). Допомагає інший шлях до сервера: Cloudflare WARP чи інша мережа.
     */
    /**
     * 09.12.2026 (тікет #314): «EncoderException: unable to fit 2342813 into 3». Один пакет понад 2 МБ (межа довжини
     * пакета в Minecraft, 3 байти VarInt): найчастіше набитий шалкер, рюкзак чи скриня поруч або велика збірка, найчастіше
     * у світі друга. Лікує мод Packet Fixer в обох гравців (і на сервері, якщо це сервер).
     */
    public boolean isPacketTooBig() {
        String r = reason.toLowerCase(java.util.Locale.ROOT);
        return r.contains("unable to fit") && r.contains("into 3") || r.contains("packet too big") || r.contains("packet was too big");
    }

    public boolean isCorruptStream() {
        if (isPassword()) return false;
        String r = reason.toLowerCase(java.util.Locale.ROOT);
        return r.contains("decoderexception") || r.contains("dataformatexception") || r.contains("badly compressed")
                || r.contains("incorrect header check") || r.contains("invalid stored block") || r.contains("invalid distance")
                || r.contains("invalid block type") || r.contains("invalid code lengths");
    }

    private static final java.util.regex.Pattern HOST_LEFT = java.util.regex.Pattern.compile(
            "\\[(\\d\\d:\\d\\d:\\d\\d)\\] \\[[^\\]\\n]*\\]: \\[System\\] \\[CHAT\\] ([A-Za-z0-9_]{1,16}) ([^\\n]*)\\r?\\n"
                    + "\\[\\1\\] \\[[^\\]\\n]*\\]: Client disconnected with reason");
    private static final java.util.regex.Pattern LAN_CONNECT = java.util.regex.Pattern.compile(
            "Connecting to ((?:10|127)\\.\\d+\\.\\d+\\.\\d+|192\\.168\\.\\d+\\.\\d+|172\\.(?:1[6-9]|2\\d|3[01])\\.\\d+\\.\\d+), \\d+");

    /**
     * 09.12.2026 (тікет #315): гравець у світі друга по локальній мережі (адреса 10.x, 192.168.x, 172.16-31.x), і в ту саму
     * секунду, коли друг «покинув гру», гру відключило: світ закрив сам хост. {@code lanSeen}: у цьому запуску було
     * підключення до адреси локальної мережі (рядок «Connecting to» міг бути в попередньому шматку лога). Шматок лога
     * прочитано як ISO-8859-1. Повертає нік хоста або null.
     */
    public static String lanHostLeft(String isoChunk, boolean lanSeen) {
        if (!lanSeen && !LAN_CONNECT.matcher(isoChunk).find()) return null;
        java.util.regex.Matcher m = HOST_LEFT.matcher(isoChunk);
        String who = null;
        while (m.find()) {
            String rest = new String(m.group(3).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1), java.nio.charset.StandardCharsets.UTF_8)
                    .toLowerCase(java.util.Locale.ROOT);
            if (rest.contains("покинув гру") || rest.contains("left the game") || rest.contains("покинул игру")) who = m.group(2);
        }
        return who;
    }

    /** 09.12.2026: чи є в шматку лога підключення до адреси локальної мережі. */
    public static boolean lanConnect(String isoChunk) {
        return LAN_CONNECT.matcher(isoChunk).find();
    }

    /** 24.12.2026 (тікет #631): зв'язок обірвався, гравець зайшов знову, а проксі ще тримає попередню сесію. */
    public boolean isStillIn() {
        return !isPassword() && reason.toLowerCase(java.util.Locale.ROOT).contains("already connected to this proxy");
    }

    /** 27.12.2026 (тікет #714): антибот нашого проксі не пускає ніки з кирилицею («Нажаль ваш нікнейм недійсний»). */
    public boolean isBadNick() {
        if (isPassword()) return false;
        String r = reason.toLowerCase(java.util.Locale.ROOT);
        return r.contains("нікнейм недійсний") || r.contains("invalid characters in username");
    }

    /** Тема форми підтримки (ті самі, що в {@link SupportService#TOPICS}). */
    public String topic() {
        return "staldayz".equalsIgnoreCase(game) ? "StalDayZ" : "Main (GummerCraft)";
    }

    /** Текст звернення: що сталося, гравець дописує решту. */
    public String text() {
        String when = new SimpleDateFormat("dd.MM.yyyy HH:mm").format(new Date(time));
        String srv = server.isEmpty() ? tr("support.disconnectUnknownServer") : server;
        if (isPassword()) return tr("support.passwordText", nick.isEmpty() ? "?" : nick, srv);
        String why = reason.isEmpty() ? tr("support.disconnectUnknownReason") : reason;
        return tr("support.disconnectText", srv, when, why);
    }

    public boolean isPassword() {
        return "password".equalsIgnoreCase(kind);
    }

    /**
     * 1.41.6 (28.11.2026, тікети #146, #148, #149): сервер (AuthMe) викинув, бо не дочекався {@code /login} чи пароль не
     * той. Нові гравці реєструють нік у лаунчері, а на сервері чекають {@code /register} чи не пам'ятають пароль.
     */
    public boolean isAuthTimeout() {
        if (isPassword()) return false;
        String r = reason.toLowerCase(java.util.Locale.ROOT);
        // «Час для авторизації сплинув»: так пише AuthMe на наших серверах (messages_uk.yml, timeout_error)
        return r.contains("час очікування авторизації") || r.contains("час для авторизації") || r.contains("время авторизации") || r.contains("login timeout")
                || isWrongPassword();
    }

    /** 27.12.2026 (тікет #722): AuthMe на наших серверах пише «Невірний пароль!», а чекали лише «неправильний». */
    public boolean isWrongPassword() {
        if (isPassword()) return false;
        String r = reason.toLowerCase(java.util.Locale.ROOT);
        return r.contains("невірний пароль") || r.contains("неправильний пароль") || r.contains("неверный пароль")
                || r.contains("wrong password");
    }

    private static final java.util.regex.Pattern WRONG_CASE =
            java.util.regex.Pattern.compile("join using username ([A-Za-z0-9_]{1,16}), not ([A-Za-z0-9_]{1,16})", java.util.regex.Pattern.CASE_INSENSITIVE);

    /**
     * 30.11.2026 (тікет #167): AuthMe не пускає нік, що відрізняється від зареєстрованого лише регістром («You should join
     * using username Danik, not danik»). Повертає {правильний нік, нік гравця} або null.
     */
    public String[] wrongCaseNick() {
        String[] en = wrongCaseNick(reason);
        return en != null ? en : otherCase(reason, nick);
    }

    /**
     * 20.12.2026 (тікети #524-#527): чужий сервер відмовив своїм перекладом AuthMe («Поточний регістр: ostap. Валідний
     * регістр: Ostap.»), і фраза англійською не збіглась. Мова і слова можуть бути будь-які, тому дивимось на сам нік: у
     * причині є точний нік гравця і рівно одне таке саме слово з іншими великими літерами. Повертає {правильний нік, нік
     * гравця} або null.
     */
    static String[] otherCase(String reason, String nick) {
        if (reason == null || nick == null || nick.isEmpty()) return null;
        String right = null;
        boolean mine = false;
        // «§a» кольору злипся б з ніком; лог читаємо як ISO_8859_1, там «§» це два знаки
        java.util.regex.Matcher m = NICK_WORD.matcher(reason.replaceAll("\u00C2?\u00A7.", " "));
        while (m.find()) {
            String w = m.group();
            if (w.equals(nick)) mine = true;
            else if (w.equalsIgnoreCase(nick)) {
                if (right != null && !right.equals(w)) return null;
                right = w;
            }
        }
        return mine && right != null ? new String[]{right, nick} : null;
    }

    private static final java.util.regex.Pattern NICK_WORD = java.util.regex.Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final java.util.regex.Pattern KICK = java.util.regex.Pattern.compile(
            "Client disconnected with reason: ([^\\n]*(?:\\n(?!\\[)[^\\n]*){0,20})");

    /**
     * Та сама відмова з нового шматка {@code latest.log}: кнопку звіту на екрані відключення натискають не всі. null, якщо
     * останнє відключення в шматку було через щось інше.
     */
    public static DisconnectReport wrongCaseInLog(File gameDir, String logChunk, String nick) {
        if (logChunk == null || nick == null) return null;
        java.util.regex.Matcher m = KICK.matcher(logChunk);
        String why = null;
        while (m.find()) why = m.group(1).trim();
        if (why == null) return null;
        if (wrongCaseNick(why) == null && otherCase(why, nick) == null) return null;
        why = new String(why.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1), java.nio.charset.StandardCharsets.UTF_8);
        String srv = lastConnected(gameDir);
        if (srv == null) srv = "";
        return new DisconnectReport("disconnect", nick, srv.contains("staldayz") ? "staldayz" : "", System.currentTimeMillis(), srv, "", why, "log");
    }

    /**
     * 24.12.2026 (тікет #650): лобі відмовило «Tornado_63», бо зареєстровано «tornado_63», а гра показала лише
     * «Internal Exception: java.io.IOException», і вікна про нік не було. Лаунчер знає нік свого акаунта так, як його
     * зареєстровано ({@code saved}), тож видно і без тексту сервера. Лише мережа GummerCraft: там AuthMe таке не пускає
     * ніколи. Повертає {правильний нік, нік гравця} або null.
     */
    public static String[] savedCase(String address, String saved, String nick) {
        if (address == null || saved == null || nick == null || saved.equals(nick) || !saved.equalsIgnoreCase(nick)) return null;
        String h = norm(address);
        int colon = h.lastIndexOf(':');
        if (colon > 0) h = h.substring(0, colon);
        if (h.endsWith(ServerPing.OWN_RELAY)) return null; // світ друга
        return h.equals("gummercraft.fun") || h.endsWith(".gummercraft.fun") ? new String[]{saved, nick} : null;
    }

    /** {@link #savedCase} для останнього підключення в новому шматку логу або null. */
    public static DisconnectReport savedCaseInLog(String logChunk, String saved, String nick) {
        String to = logChunk == null ? null : lastConnected(logChunk);
        if (savedCase(to, saved, nick) == null) return null;
        return new DisconnectReport("disconnect", nick, "", System.currentTimeMillis(), to, "", "", "log");
    }

    static String[] wrongCaseNick(String text) {
        if (text == null) return null;
        java.util.regex.Matcher m = WRONG_CASE.matcher(text);
        if (!m.find() || !m.group(1).equalsIgnoreCase(m.group(2)) || m.group(1).equals(m.group(2))) return null;
        return new String[]{m.group(1), m.group(2)};
    }

    private static final java.util.regex.Pattern PORT_ONLY = java.util.regex.Pattern.compile("\\d{1,5}");

    /**
     * 30.11.2026 (тікет #174): у «Гру з другом» чи список серверів ввели лише порт (54778) без адреси. Гра шукає сервер з
     * таким ім'ям і пише «Невідомий хост». true, якщо адреса складається лише з цифр (порт 25565, дописаний грою, не рахуємо).
     */
    public static boolean isPortOnly(String address) {
        if (address == null) return false;
        String a = address.trim();
        if (a.endsWith(":25565")) a = a.substring(0, a.length() - 6);
        return PORT_ONLY.matcher(a).matches();
    }

    /**
     * Остання адреса з {@code Connecting to <host>, <port>} у шматку логу, якщо вона лише з цифр (тікет #174), інакше null.
     * Шматок може бути будь-яким кінцем логу: шукаємо лише повні рядки.
     */
    public static String portOnlyConnect(String logChunk) {
        if (logChunk == null) return null;
        java.util.regex.Matcher m = CONNECTING.matcher(logChunk);
        String found = null;
        while (m.find()) found = PORT_ONLY.matcher(m.group(1)).matches() ? m.group(1) : null;
        return found;
    }

    /**
     * 07.12.2026 (тікет #278): адреса з комою замість крапки («mc,rpmserver.com»). Гра пише «Невідомий вузол», гравець думає,
     * що зламано в нас. Повертає виправлену адресу (коми на крапки, без порту 25565) або null, якщо коми немає.
     */
    public static String commaFixed(String address) {
        if (address == null) return null;
        String a = address.trim();
        if (a.endsWith(":25565")) a = a.substring(0, a.length() - 6);
        if (a.indexOf(',') < 0 || a.indexOf(' ') >= 0) return null;
        String fixed = a.replaceAll(",+", ".");
        return fixed.replace(".", "").isEmpty() ? null : fixed;
    }

    /** Остання адреса з {@code Connecting to} у шматку логу, якщо в ній кома (тікет #278), інакше null. */
    public static String commaConnect(String logChunk) {
        if (logChunk == null) return null;
        java.util.regex.Matcher m = CONNECTING.matcher(logChunk);
        String found = null;
        while (m.find()) found = m.group(1).indexOf(',') >= 0 ? m.group(1) : null;
        return found;
    }

    /** Текст звернення «забув пароль» для цього відключення. */
    public String passwordText(String fallbackNick) {
        String n = !nick.isEmpty() ? nick : (fallbackNick != null && !fallbackNick.trim().isEmpty() ? fallbackNick.trim() : "?");
        return tr("support.passwordText", n, server.isEmpty() ? tr("support.disconnectUnknownServer") : server);
    }

    @Override
    public String toString() {
        return "DisconnectReport{kind=" + kind + ", nick=" + nick + ", game=" + game + ", server=" + server + (modServer.isEmpty() ? "" : " (mod said " + modServer + ")") + ", source=" + source + ", reason=" + reason + "}";
    }
}
