/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.account;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.auth.Session;
import lombok.extern.java.Log;

import java.util.Map;
import java.util.Properties;

/**
 * 30.11.2026 (власник: «Роби вхід без пароля для сталдейзу та гаммеркрафту»): перед запуском гри лаунчер бере на
 * сервері одноразовий дозвіл увійти без {@code /login} ({@link ServerAccount#ticket}).
 *
 * <ul>
 *   <li><b>StalDayZ:</b> секретний дозвіл іде грі змінною середовища {@link #ENV} (не аргументом: аргументи видно в
 *   диспетчері задач і в лозі запуску). Мод GummerVibe при вході на сервер шле його серверу, сервер гасить дозвіл і
 *   впускає через AuthMe.</li>
 *   <li><b>GummerCraft</b> (будь-яка інша збірка): моду в клієнтах немає, тож сервер лише запам'ятовує «цей нік з цієї
 *   адреси», а плагін лобі впускає гравця з тим самим ніком і адресою протягом 10 хв.</li>
 * </ul>
 *
 * <p>Лише якщо гравець увійшов у лаунчер і нік акаунта гри той самий. Персоналу сервер дозволу не дає. Будь-яка
 * помилка (мережа, ліміт, персонал): гра запускається як завжди, і сервер попросить пароль.</p>
 */
@Log
public final class LoginTicket {

    /** Змінна середовища гри з дозволом StalDayZ (читає мод GummerVibe, {@code auth.client.LaunchTicket}). */
    public static final String ENV = "GUMMERCRAFT_LOGIN_TICKET";

    private LoginTicket() {
    }

    /** StalDayZ за назвою збірки (як у списку збірок). */
    public static boolean isStalDayZ(Instance instance) {
        String n = instance == null ? null : instance.getName();
        return n != null && (n.equals("staldayz") || n.startsWith("staldayz-") || n.startsWith("sdayz"));
    }

    /** Перед {@code ProcessBuilder.start()} гри, у фоновому потоці запуску (до ~6 с мережі). */
    public static boolean beforeLaunch(Properties launcherProperties, Instance instance, Session session, Map<String, String> env) {
        env.remove(ENV);
        try {
            ServerAccount.Login login = ServerAccount.saved();
            if (login == null || session == null || session.getName() == null || !session.getName().equalsIgnoreCase(login.nick)) return false;
            boolean dz = isStalDayZ(instance);
            String ticket = new ServerAccount(launcherProperties).ticket(login, dz ? "dz" : "gc");
            if (dz && !ticket.isEmpty()) env.put(ENV, ticket);
            log.info("Login ticket issued: " + (dz ? "StalDayZ" : "GummerCraft") + " for " + login.nick);
            return !dz;
        } catch (ServerAccount.AccountException e) {
            log.info("Login ticket not issued: " + e.code);
        } catch (Throwable t) {
            log.info("Login ticket not issued: " + t);
        }
        return false;
    }

    /** Дозвіл GummerCraft живе 10 хв на сервері ({@code LA_TICKET_TTL['gc']}), оновлюємо трохи раніше. */
    static final long REFRESH_MS = 9 * 60 * 1000L;
    /** Не довше доби: довша гра без перезапуску рідкість, а потік не має жити вічно. */
    static final long REFRESH_MAX_MS = 24 * 60 * 60 * 1000L;
    /** Немає зв'язку: наступна спроба за пів хвилини, а не за 9 хв. */
    static final long RETRY_MS = 30 * 1000L;
    /** Крок годинника. {@code Thread.sleep(9 хв)} не рахує час, поки комп'ютер спить. */
    static final long TICK_MS = 5 * 1000L;

    /** Чи час брати новий дозвіл: за годинником ПК, а не за сном потоку. Годинник перевели назад: теж беремо. */
    static boolean due(long now, long last, boolean failed) {
        return now < last || now - last >= (failed ? RETRY_MS : REFRESH_MS);
    }

    /**
     * 20.12.2026 (тікет #549): дозвіл одноразовий і гасне на першому вході. Гравець вийшов з сервера в одиночну гру,
     * повернувся через пів години (сесія AuthMe вже минула), і сервер просив пароль, хоча лаунчер ще той самий. Поки
     * процес гри живий, лаунчер раз на 9 хв бере новий дозвіл GummerCraft (нік і адреса, без секрету, тож нічого
     * в гру передавати не треба). StalDayZ так не вміє: його дозвіл секретний і йде грі один раз змінною середовища.
     * Сервер дає 20 дозволів на годину, тут до 7. 27.12.2026 (тікет #722): дозвіл не оновлювався 40 хв, бо після сну
     * комп'ютера або обриву наступна спроба була аж за 9 хв, і сервер попросив пароль. Тепер {@link #due}. Вийшов з акаунта лаунчера чи сервер відмовив назавжди: зупиняємось.
     */
    public static void keepFresh(final Properties launcherProperties, final Process process) {
        if (process == null) return;
        final ServerAccount.Login first = ServerAccount.saved();
        if (first == null) return;
        Thread t = new Thread(() -> {
            long last = System.currentTimeMillis(), until = last + REFRESH_MAX_MS;
            boolean failed = false;
            while (System.currentTimeMillis() < until) {
                try {
                    Thread.sleep(TICK_MS);
                } catch (InterruptedException e) {
                    return;
                }
                if (!process.isAlive()) return;
                if (!due(System.currentTimeMillis(), last, failed)) continue;
                last = System.currentTimeMillis();
                failed = false;
                ServerAccount.Login login = ServerAccount.saved();
                if (login == null || !first.nick.equalsIgnoreCase(login.nick)) return;
                try {
                    new ServerAccount(launcherProperties).ticket(login, "gc");
                } catch (ServerAccount.AccountException e) {
                    if ("token_invalid".equals(e.code) || "staff".equals(e.code) || "bad_request".equals(e.code)) {
                        log.info("Login ticket refresh stopped: " + e.code);
                        return;
                    }
                    failed = "network".equals(e.code);
                } catch (Throwable e) {
                    failed = true;
                }
            }
        }, "Login ticket refresh");
        t.setDaemon(true);
        t.start();
    }
}
