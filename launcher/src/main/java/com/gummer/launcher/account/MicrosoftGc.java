/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.account;

import com.gummer.launcher.util.LauncherUa;
import com.gummer.launcher.account.ServerAccount.Login;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.AuthenticationException;
import com.skcraft.launcher.auth.SavedSession;
import com.skcraft.launcher.auth.Session;
import com.skcraft.launcher.auth.UserType;
import com.skcraft.launcher.persistence.Persistence;
import com.gummer.launcher.shared.Toolbox;
import lombok.extern.java.Log;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * 05.12.2026 (власник: «щоб гравець в лаунчері міг авторизуватись через Microsoft аккаунт ... в "аккаунт гк - увійти"»;
 * «аккаунти майкрософт мають бути в 1000000% безпеці»): вхід в акаунт ГК через ліцензію Minecraft.
 *
 * <p>Токен Microsoft і Minecraft не йде на наш сервер. Перевірка та сама, якою ліцензійні сервери Minecraft перевіряють
 * гравців: наш сервер дає одноразовий код ({@link ServerAccount#msChallenge}), лаунчер своїм токеном каже Mojang «заходжу
 * на сервер з цим кодом» ({@code sessionserver.mojang.com/session/minecraft/join}), і наш сервер питає Mojang, чи власник
 * цього ніка справді зайшов ({@code hasJoined}). Наш сервер дізнається лише нік і UUID ліцензії.</p>
 *
 * <p>Сесія Microsoft та сама, що для запуску гри: збережений акаунт з «Вибору акаунта» (оновлюється через refresh
 * token) або новий вхід у браузері, який після цього теж з'являється у виборі акаунта.</p>
 */
@Log
public final class MicrosoftGc {

    private static final String JOIN_URL = "https://sessionserver.mojang.com/session/minecraft/join";
    private static final int TIMEOUT_MS = 20000;

    private MicrosoftGc() {
    }

    /** Збережені акаунти Microsoft (останній використаний перший). */
    public static List<SavedSession> saved(Launcher launcher) {
        List<SavedSession> out = new ArrayList<SavedSession>();
        com.skcraft.launcher.auth.AccountList list = launcher.getAccounts();
        for (int i = 0; i < list.getSize(); i++) {
            SavedSession s = list.getElementAt(i);
            if (s != null && s.getType() == UserType.MICROSOFT && s.getRefreshToken() != null) out.add(s);
        }
        return out;
    }

    /**
     * Сесія Microsoft: {@code pick} відновлюється (refresh token), а якщо його немає чи вхід прострочено, новий вхід у
     * браузері. Не на потоці інтерфейсу. Збережений акаунт оновлюється, новий додається у вибір акаунта.
     */
    public static Session session(Launcher launcher, SavedSession pick) throws IOException, InterruptedException, AuthenticationException {
        Session s = null;
        if (pick != null) {
            try {
                s = launcher.getMicrosoftLogin().restore(pick);
            } catch (AuthenticationException e) {
                if (!e.isInvalidatedSession()) throw e;
                log.info("Microsoft session expired, signing in again");
            }
        }
        if (s == null) s = launcher.getMicrosoftLogin().login(() -> { });
        if (s == null) throw new IOException("Microsoft login cancelled");
        launcher.getAccounts().update(s.toSavedSession());
        Persistence.commitAndForget(launcher.getAccounts());
        return s;
    }

    /**
     * Вхід в акаунт ГК цією ліцензією. Успіх: {@link Login} (акаунт уже прив'язано). Інакше
     * {@link ServerAccount.AccountException}: {@code ms_link_needed} / {@code ms_no_account} (з {@code nick} і
     * {@code proof} для наступного кроку), {@code ms_nick_linked_other}, {@code staff}, ...
     */
    public static Login verify(ServerAccount api, Session s) throws IOException {
        String challenge = api.msChallenge();
        if (!challenge.matches("[0-9a-f]{40}")) throw new ServerAccount.AccountException("server_error", 0, null);
        join(s.getAccessToken(), s.getUuid(), challenge);
        return api.msLogin(challenge, s.getName());
    }

    private static final String LINKED = "serverAccount.msLinked.";

    /**
     * 29.12.2026 (гаммер: «ліцензійні аккаунти та аккаунти майкрософт мали бути одним цілим»): увійшли чи зареєструвались
     * паролем, а в лаунчері є ліцензія з тим самим ніком. Пароль щойно введено, тож прив'язуємо одразу і вдруге його не
     * питаємо. У фоні і мовчки: не вийшло, то вхід через Microsoft, як і раніше, сам запропонує прив'язати. Браузер не
     * відкриваємо: прострочена сесія Microsoft чекає на наступний раз.
     */
    public static void linkQuietly(final Launcher launcher, final ServerAccount api, final String nick, final String password) {
        final SavedSession ms = com.skcraft.launcher.auth.MergedAccounts.licence(launcher.getAccounts(), nick);
        if (ms == null || ms.getRefreshToken() == null || com.gummer.launcher.prefs.LauncherPrefs.getBoolean(LINKED + ms.getUuid(), false)) return;
        Thread t = new Thread(() -> {
            try {
                Session s = launcher.getMicrosoftLogin().restore(ms);
                launcher.getAccounts().update(s.toSavedSession());
                Persistence.commitAndForget(launcher.getAccounts());
                if (!nick.equalsIgnoreCase(s.getName())) return; // нік ліцензії змінили
                String challenge = api.msChallenge();
                if (!challenge.matches("[0-9a-f]{40}")) return;
                join(s.getAccessToken(), s.getUuid(), challenge);
                if (!api.linkLicence(challenge, s.getName(), password)) return;
                com.gummer.launcher.prefs.LauncherPrefs.set(LINKED + ms.getUuid(), true);
                log.info("Minecraft licence linked to the GummerCraft account " + nick);
            } catch (Exception e) {
                log.info("Minecraft licence not linked: " + (e instanceof ServerAccount.AccountException ? ((ServerAccount.AccountException) e).code : e.toString()));
            }
        }, "link-licence");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Mojang: «гравець заходить на сервер з кодом {@code serverId}» (як клієнт гри перед входом на ліцензійний сервер).
     * Токен іде лише сюди (HTTPS, Mojang), у лог не пишеться. 204: прийнято.
     */
    static void join(String accessToken, String uuid, String serverId) throws IOException {
        String profile = uuid == null ? "" : uuid.replace("-", "");
        String body = "{\"accessToken\":" + json(accessToken) + ",\"selectedProfile\":" + json(profile) + ",\"serverId\":" + json(serverId) + "}";
        HttpURLConnection c;
        int code;
        try {
            c = (HttpURLConnection) new URL(JOIN_URL).openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setInstanceFollowRedirects(false);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", LauncherUa.USER_AGENT);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
            code = c.getResponseCode();
        } catch (IOException e) {
            log.log(Level.INFO, "Mojang join failed", e);
            throw new ServerAccount.AccountException("ms_mojang", 0, e);
        }
        if (code != 204 && code != 200) {
            log.info("Mojang join answered " + code);
            throw new ServerAccount.AccountException(code == 403 ? "ms_no_game" : "ms_mojang", 0, null);
        }
    }

    private static String json(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char ch : String.valueOf(s).toCharArray()) {
            if (ch == '"' || ch == '\\') b.append('\\').append(ch);
            else if (ch < 0x20) b.append(String.format("\\u%04x", (int) ch));
            else b.append(ch);
        }
        return b.append('"').toString();
    }
}
