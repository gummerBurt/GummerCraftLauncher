/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.lan;

import com.gummer.launcher.manage.FriendPlay;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.auth.Session;
import lombok.extern.java.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * 29.11.2026: java-агент «Гри з другом» (модуль {@code lan-agent}, код відкритий, у jar лаунчера як ресурс).
 *
 * <ul>
 * <li><b>Хост</b> (гра запущена з «Гри з другом» чи після «Запросити в гру»): одиночний світ одразу після входу
 *     відкривається для мережі, як кнопкою «Відкрити для мережі» ({@code autolan}); якщо друг без ліцензії, хост пускає
 *     гравців, яких Mojang не підтвердив, з офлайн-UUID, крім гравця з ніком хоста ({@code admit}). Разово: лише
 *     наступний запуск цієї збірки, звичайні запуски світ не відкривають.</li>
 * <li><b>Гравець з локальним акаунтом</b>: вхід у LAN-світ друга не обривається, коли Mojang відмовив на
 *     {@code joinServer} ({@code join}). Для всіх запусків з локальним акаунтом, крім збірок GummerCraft і StalDayZ
 *     (там свої сервери без перевірки Mojang).</li>
 * </ul>
 *
 * <p>Агент нічого не робить, якщо не знайшов, що міняти: гра працює як без нього.</p>
 */
@Log
public final class LanAgent {

    static final String RESOURCE = "/com/gummer/launcher/lan/gummer-lan-agent.bin";
    /** Разова позначка діє стільки після «Граємо!» чи запрошення. */
    static final long HOST_TTL_MS = 3L * 60 * 60 * 1000;

    /**
     * Помічник «Гра з другом» відкрито з галочки у вікні вибору акаунта: після нього запуск і так продовжиться
     * ({@code LaunchSupervisor}), тож «Граємо!» не запускає гру вдруге.
     */
    public static volatile boolean launchFollows;

    private static final Map<String, Host> PENDING = new ConcurrentHashMap<String, Host>();

    private static final class Host {
        final boolean admit;
        final long until;

        Host(boolean admit) {
            this.admit = admit;
            this.until = System.currentTimeMillis() + HOST_TTL_MS;
        }
    }

    private LanAgent() {
    }

    /**
     * Наступний запуск збірки {@code instanceName} відкриє світ для своєї мережі і дістане адресу в інтернеті ({@link FriendNet}).
     *
     * @param admitOffline пускати гравців без ліцензії (галочка «У друга немає ліцензії»)
     */
    public static void hostOnNextLaunch(String instanceName, boolean admitOffline) {
        if (instanceName == null) return;
        PENDING.put(instanceName, new Host(admitOffline));
        log.info("Friend play: next launch of " + instanceName + " opens the world" + (admitOffline ? ", friends without a license allowed" : ""));
    }

    /** 01.12.2026: запуск обірвався до старту гри ({@link com.gummer.launcher.ui.LaunchAbort}): позначку хоста знято. */
    public static void forgetHost(String instanceName) {
        if (instanceName != null && PENDING.remove(instanceName) != null) {
            log.info("Friend play: the launch of " + instanceName + " was cancelled, the world will not open for LAN");
        }
    }

    /** Чи чекає збірка відкриття світу (для тестів і підказок). */
    public static boolean hostPending(String instanceName) {
        Host h = instanceName == null ? null : PENDING.get(instanceName);
        return h != null && h.until > System.currentTimeMillis();
    }

    /**
     * Прапорець {@code -javaagent:...} для цього запуску; порожньо, якщо агент не потрібен (чи не вдалося його
     * підготувати: тоді гра стартує як завжди). Забирає разову позначку хоста. Плюс скіни ({@link GameSkins}, з 1.44, вимикач на CDN): для них
     * потрібні налаштування лаунчера (адреса сервера скінів). Першим агент, далі прапорці тунелю ({@link FriendNet}).
     *
     * @param joins гра одразу заходить на сервер або до друга: агент стежить, щоб перше з'єднання не зависло (26.12.2026)
     * @param forgeWorld гра на Forge одразу відкриває світ гравця: агент вмикає події Forge до входу (31.12.2026)
     */
    public static List<String> flagsFor(File baseDir, Instance instance, Session session, java.util.Properties launcherProperties,
                                        boolean joins, boolean forgeWorld) {
        boolean own = instance != null && !gummerCraftPack(instance);
        StringBuilder args = new StringBuilder();
        if (joins) args.append("wire=1");
        if (forgeWorld) args.append(args.length() == 0 ? "" : ",").append("world=1");
        Host h = instance == null ? null : PENDING.remove(instance.getName());
        if (h != null && h.until <= System.currentTimeMillis()) h = null;
        // 27.12.2026: збірку налаштовано для гри з другом, а гру запущено звичайною кнопкою: світ гравець відкриє в грі сам
        boolean configured = own && FriendNet.configured(instance);
        if (h != null) args.append(args.length() == 0 ? "" : ",").append("autolan=1");
        if (h != null && h.admit || configured && FriendNet.offline(instance)) args.append(args.length() == 0 ? "" : ",").append("admit=1");
        int hold = own ? EarlyJoin.arm(instance) : 0; // 27.12.2026: гра стартує раніше за світ друга
        if (hold > 0) args.append(args.length() == 0 ? "" : ",").append("hold=").append(hold).append(EarlyJoin.leaves(instance) ? ",leave=1" : "");
        if (session != null && !session.isOnline() && own) {
            args.append(args.length() == 0 ? "" : ",").append("join=1");
        }
        // 29.11.2026: «Попроситись у гру»: з акаунтом GummerCraft агент чекає в кожній своїй збірці, світ відкриває лише
        // кнопка «Пустити» (файл керування в теці гри), і пускає без ліцензії лише схвалених
        boolean standby = own && com.gummer.launcher.account.ServerAccount.saved() != null;
        if (standby) args.append(args.length() == 0 ? "" : ",").append("standby=1");
        if ((h != null || standby) && FriendNet.cheats(instance)) args.append(args.length() == 0 ? "" : ",").append("cheats=1");
        if (standby || hold > 0) {
            File ctl = control(instance);
            if (ctl != null && ctl.isFile() && !ctl.delete()) log.info("Could not remove an old LAN control file: " + ctl);
            APPROVED.remove(instance.getName());
            INTERNET.remove(instance.getName());
            ALL.remove(instance.getName());
            JOIN.remove(instance.getName());
            QUIT.remove(instance.getName());
            String to = hold > 0 ? EarlyJoin.ready(instance) : null;
            if (to != null) join(instance, to);
        }
        boolean internet = h != null || configured;
        List<String> tunnel = own && (internet || standby) ? FriendNet.flags(baseDir, instance, internet) : java.util.Collections.<String>emptyList();
        if (!tunnel.isEmpty()) {
            if (internet) args.append(args.length() == 0 ? "" : ",").append("net=1");
            if (FriendNet.modGives(instance)) args.append(args.length() == 0 ? "" : ",").append("mod=1"); // тунель лише про запас
            FriendNet.armed(instance, standby);
            if (internet && h == null) FriendNet.hosting(instance);
        }
        String skins = GameSkins.prepare(baseDir, instance, session, launcherProperties, gummerCraftPack(instance));
        if (skins != null) args.append(args.length() == 0 ? "" : ",").append(skins);
        if (args.length() == 0) return java.util.Collections.emptyList();
        String nick = session == null ? null : session.getName();
        if (nick != null && nick.matches("[A-Za-z0-9_]{1,32}")) args.append(",host=").append(nick);
        File jar = ensure(baseDir);
        if (jar == null) return java.util.Collections.emptyList();
        log.info("LAN agent for this launch: " + args + (tunnel.isEmpty() ? "" : " " + tunnel));
        List<String> out = new java.util.ArrayList<String>();
        out.add("-javaagent:" + jar.getAbsolutePath() + "=" + args);
        File said = GameLog.fresh(instance);
        if (said != null) out.add("-Dgummer.lan.log=" + said.getAbsolutePath());
        out.addAll(tunnel);
        return out;
    }

    /** Файл керування агентом у теці гри збірки (агент читає його раз на секунду). */
    static final String CONTROL = "gummer-lan-control.txt";
    /** Кого хост уже пустив у цій грі (на збірку): файл щоразу пишеться повністю. */
    private static final Map<String, java.util.Set<String>> APPROVED = new ConcurrentHashMap<String, java.util.Set<String>>();
    /** Збірки, запущеній грі яких уже сказано відкрити світ і для інтернету. */
    private static final java.util.Set<String> INTERNET = ConcurrentHashMap.newKeySet();
    /** Збірки, у світ яких пускаються всі, хто має адресу (кнопка «Відкрити світ для друзів»). */
    private static final java.util.Set<String> ALL = ConcurrentHashMap.newKeySet();

    /** 27.12.2026: гра цієї збірки вміє чекати світ друга ({@link EarlyJoin}): агент є лише у своїх збірках гравця. */
    public static boolean canWait(Instance instance) {
        return instance != null && !gummerCraftPack(instance);
    }

    /** Куди заходить гра, що чекала світ друга ({@link EarlyJoin}). */
    private static final Map<String, String> JOIN = new ConcurrentHashMap<String, String>();

    /** Сказати грі гостя, яка вже чекає, адресу світу друга. */
    static boolean join(Instance instance, String address) {
        if (!address.matches("[A-Za-z0-9.-]{1,253}(:[0-9]{1,5})?")) return false;
        JOIN.put(instance.getName(), address);
        return write(instance, "join " + address);
    }

    private static final java.util.Set<String> QUIT = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Гра, яка чекає світ друга на екрані входу, закриється; деінде рядок нічого не робить. */
    static boolean quit(Instance instance) {
        QUIT.add(instance.getName());
        return write(instance, "stop waiting");
    }

    static File control(Instance instance) {
        File dir = instance == null ? null : instance.getContentDir();
        return dir == null ? null : new File(dir, CONTROL);
    }

    /**
     * 29.11.2026: «Пустити» у відповідь на «Попроситись у гру»: агент у запущеній грі відкриває світ для мережі (якщо ще
     * закритий) і пускає цей нік без підтвердження Mojang.
     *
     * @param internet друг в іншій мережі: світу потрібна і адреса в інтернеті (27.12.2026)
     * @return false, якщо файл не вдалося записати
     */
    public static boolean letIn(Instance instance, String nick, boolean internet) {
        if (nick == null || !nick.matches("[A-Za-z0-9_]{1,32}")) return false;
        return control(instance, nick, internet);
    }

    /** 27.12.2026: відкрити світ запущеної гри для друзів через інтернет (кнопка в оверлеї), без перезапуску гри. */
    public static boolean openNow(Instance instance) {
        if (!control(instance, null, true)) return false;
        FriendNet.hosting(instance);
        return true;
    }

    /** Рядок агента: ця гра може дати світу адресу в інтернеті ({@code Hook.READY}). */
    private static final String READY = "friends over the internet: ready";

    /**
     * 31.12.2026: лаунчер відкрили, коли гра вже йде: пам'ятати, що минулий лаунчер їй сказав. Інакше наступне «Пустити»
     * переписало б файл керування, і вже пущені друзі не змогли б зайти знову.
     */
    public static void resumed(Instance instance) {
        String name = instance.getName(), said = GameLog.agent(instance);
        if (!said.isEmpty()) FriendNet.armed(instance, said.contains(READY + ", listens"));
        File f = control(instance);
        if (f == null || !f.isFile()) return;
        try {
            for (String line : new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
                if (line.equals("net")) INTERNET.add(name);
                else if (line.equals("all")) ALL.add(name);
                else if (line.startsWith("join=")) JOIN.put(name, line.substring(5));
                else if (line.startsWith("admit=")) {
                    java.util.Set<String> set = APPROVED.computeIfAbsent(name, k -> new java.util.concurrent.ConcurrentSkipListSet<String>());
                    for (String n : line.substring(6).split(",")) if (!n.isEmpty()) set.add(n);
                }
            }
        } catch (IOException e) {
            log.log(Level.INFO, "Could not read the LAN control file", e);
        }
    }

    private static boolean control(Instance instance, String nick, boolean internet) {
        java.util.Set<String> set = APPROVED.computeIfAbsent(instance.getName(), k -> new java.util.concurrent.ConcurrentSkipListSet<String>());
        if (nick != null) set.add(nick);
        else ALL.add(instance.getName());
        if (internet) INTERNET.add(instance.getName());
        return write(instance, (nick == null ? "open the world" : "let in " + nick) + (internet ? ", internet" : ""));
    }

    /** Файл щоразу пишеться повністю: усе, що вже сказано цій грі. */
    private static boolean write(Instance instance, String what) {
        File f = control(instance);
        if (f == null) return false;
        String name = instance.getName(), to = JOIN.get(name);
        java.util.Set<String> set = APPROVED.get(name);
        StringBuilder sb = new StringBuilder();
        if (QUIT.contains(name)) sb.append("quit").append((char) 10);
        if (to != null) sb.append("join=").append(to).append('\n');
        if (set != null) {
            sb.append("open\n").append(INTERNET.contains(name) ? "net\n" : "").append(ALL.contains(name) ? "all\n" : "")
                    .append("admit=").append(String.join(",", set)).append('\n');
        }
        try {
            java.nio.file.Files.write(f.toPath(), sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            log.info("LAN agent: " + what + " (" + name + ")");
            return true;
        } catch (IOException e) {
            log.log(Level.INFO, "Could not write the LAN control file", e);
            return false;
        }
    }

    /** Збірки GummerCraft і StalDayZ грають на наших серверах без перевірки Mojang: агент їм не потрібен. */
    private static boolean gummerCraftPack(Instance instance) {
        if (instance == null) return true;
        try {
            return "gummercraft".equals(com.skcraft.launcher.swing.InstanceTableModel.installedSectionOf(instance));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Скопіювати агент з jar лаунчера в {@code <база>/launcher/lan/gummer-lan-agent-<sha1>.jar} (ім'я з хешем: старий
     * агент, який тримає запущена гра, не заважає новому). Null, якщо не вийшло.
     */
    public static File ensure(File baseDir) {
        return ensure(baseDir, RESOURCE, "gummer-lan-agent-");
    }

    static synchronized File ensure(File baseDir, String resource, String name) {
        try {
            byte[] data;
            try (InputStream in = LanAgent.class.getResourceAsStream(resource)) {
                if (in == null) {
                    log.info(resource + " is not in this launcher build");
                    return null;
                }
                data = readAll(in);
            }
            String sha = sha1(data).substring(0, 12);
            File dir = new File(new File(baseDir, "launcher"), "lan");
            File jar = new File(dir, name + sha + ".jar");
            if (jar.isFile() && jar.length() == data.length && sha1(readAll(jar)).startsWith(sha)) return jar;
            dir.mkdirs();
            File tmp = new File(dir, jar.getName() + ".tmp");
            try (OutputStream out = new FileOutputStream(tmp)) {
                out.write(data);
            }
            if (jar.exists() && !jar.delete()) return null;
            if (!tmp.renameTo(jar)) return null;
            return jar;
        } catch (Exception e) {
            log.log(Level.WARNING, "Could not prepare " + resource, e);
            return null;
        }
    }

    private static byte[] readAll(File f) throws IOException {
        try (InputStream in = new java.io.FileInputStream(f)) {
            return readAll(in);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toByteArray();
    }

    private static String sha1(byte[] data) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-1").digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
