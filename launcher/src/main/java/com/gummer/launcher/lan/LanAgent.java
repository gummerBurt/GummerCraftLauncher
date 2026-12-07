/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.lan;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.auth.Session;
import lombok.extern.java.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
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
     * Наступний запуск збірки {@code instanceName} відкриє світ для мережі.
     *
     * @param admitOffline пускати гравців без ліцензії (галочка «У друга немає ліцензії»)
     */
    public static void hostOnNextLaunch(String instanceName, boolean admitOffline) {
        if (instanceName == null) return;
        PENDING.put(instanceName, new Host(admitOffline));
        log.info("Friend play: next launch of " + instanceName + " opens the world for LAN" + (admitOffline ? ", friends without a license allowed" : ""));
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
     * Прапорець {@code -javaagent:...} для цього запуску або null, якщо агент не потрібен (чи не вдалося його
     * підготувати: тоді гра стартує як завжди). Забирає разову позначку хоста.
     */
    public static String flagFor(File baseDir, Instance instance, Session session) {
        return flagFor(baseDir, instance, session, null);
    }

    /**
     * Те саме, плюс скіни ({@link GameSkins}, з 1.44, вимикач на CDN): для них
     * потрібні налаштування лаунчера (адреса сервера скінів).
     */
    public static String flagFor(File baseDir, Instance instance, Session session, java.util.Properties launcherProperties) {
        StringBuilder args = new StringBuilder();
        Host h = instance == null ? null : PENDING.remove(instance.getName());
        if (h != null && h.until > System.currentTimeMillis()) {
            args.append("autolan=1");
            if (h.admit) args.append(",admit=1");
        }
        if (session != null && !session.isOnline() && !gummerCraftPack(instance)) {
            args.append(args.length() == 0 ? "" : ",").append("join=1");
        }
        // 29.11.2026: «Попроситись у гру»: з акаунтом GummerCraft агент чекає в кожній своїй збірці, світ відкриває лише
        // кнопка «Пустити» (файл керування в теці гри), і пускає без ліцензії лише схвалених
        if (instance != null && !gummerCraftPack(instance) && com.gummer.launcher.account.ServerAccount.saved() != null) {
            args.append(args.length() == 0 ? "" : ",").append("standby=1");
            File ctl = control(instance);
            if (ctl != null && ctl.isFile() && !ctl.delete()) log.info("Could not remove an old LAN control file: " + ctl);
            APPROVED.remove(instance.getName());
        }
        String skins = GameSkins.prepare(baseDir, instance, session, launcherProperties, gummerCraftPack(instance));
        if (skins != null) args.append(args.length() == 0 ? "" : ",").append(skins);
        if (args.length() == 0) return null;
        String nick = session == null ? null : session.getName();
        if (nick != null && nick.matches("[A-Za-z0-9_]{1,32}")) args.append(",host=").append(nick);
        File jar = ensure(baseDir);
        if (jar == null) return null;
        log.info("LAN agent for this launch: " + args);
        return "-javaagent:" + jar.getAbsolutePath() + "=" + args;
    }

    /** Файл керування агентом у теці гри збірки (агент читає його раз на секунду). */
    static final String CONTROL = "gummer-lan-control.txt";
    /** Кого хост уже пустив у цій грі (на збірку): файл щоразу пишеться повністю. */
    private static final Map<String, java.util.Set<String>> APPROVED = new ConcurrentHashMap<String, java.util.Set<String>>();

    static File control(Instance instance) {
        File dir = instance == null ? null : instance.getContentDir();
        return dir == null ? null : new File(dir, CONTROL);
    }

    /**
     * 29.11.2026: «Пустити» у відповідь на «Попроситись у гру»: агент у запущеній грі відкриває світ для мережі (якщо ще
     * закритий) і пускає цей нік без підтвердження Mojang.
     *
     * @return false, якщо файл не вдалося записати
     */
    public static boolean letIn(Instance instance, String nick) {
        File f = control(instance);
        if (f == null || nick == null || !nick.matches("[A-Za-z0-9_]{1,32}")) return false;
        java.util.Set<String> set = APPROVED.computeIfAbsent(instance.getName(), k -> new java.util.concurrent.ConcurrentSkipListSet<String>());
        set.add(nick);
        StringBuilder sb = new StringBuilder("open\nadmit=");
        boolean first = true;
        for (String n : set) {
            sb.append(first ? "" : ",").append(n);
            first = false;
        }
        sb.append('\n');
        try {
            java.nio.file.Files.write(f.toPath(), sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            log.info("LAN agent: let in " + nick + " (" + instance.getName() + ")");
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
    public static synchronized File ensure(File baseDir) {
        try {
            byte[] data;
            try (InputStream in = LanAgent.class.getResourceAsStream(RESOURCE)) {
                if (in == null) {
                    log.info("LAN agent is not in this launcher build");
                    return null;
                }
                data = readAll(in);
            }
            String sha = sha1(data).substring(0, 12);
            File dir = new File(new File(baseDir, "launcher"), "lan");
            File jar = new File(dir, "gummer-lan-agent-" + sha + ".jar");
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
            log.log(Level.WARNING, "Could not prepare the LAN agent", e);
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
