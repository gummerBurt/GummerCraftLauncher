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
    public static void beforeLaunch(Properties launcherProperties, Instance instance, Session session, Map<String, String> env) {
        env.remove(ENV);
        try {
            ServerAccount.Login login = ServerAccount.saved();
            if (login == null || session == null || session.getName() == null || !session.getName().equalsIgnoreCase(login.nick)) return;
            boolean dz = isStalDayZ(instance);
            String ticket = new ServerAccount(launcherProperties).ticket(login, dz ? "dz" : "gc");
            if (dz && !ticket.isEmpty()) env.put(ENV, ticket);
            log.info("Login ticket issued: " + (dz ? "StalDayZ" : "GummerCraft") + " for " + login.nick);
        } catch (ServerAccount.AccountException e) {
            log.info("Login ticket not issued: " + e.code);
        } catch (Throwable t) {
            log.info("Login ticket not issued: " + t);
        }
    }
}
