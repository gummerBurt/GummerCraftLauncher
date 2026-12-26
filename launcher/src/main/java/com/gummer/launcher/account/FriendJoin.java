package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Instance;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 29.11.2026, друзі етап 3: «Приєднатись до друга».
 *
 * <ul>
 * <li>Яка збірка в мене відповідає збірці друга: після встановлення з запрошення запам'ятовується
 *     «нік друга + назва збірки» і id запрошення → ім'я моєї збірки ({@code launcher-ui.json}, ключ {@value #KEY}).</li>
 * <li>Разова адреса для автовходу: кнопка кладе її сюди, {@code Runner.addQuickJoin} забирає при запуску цієї збірки
 *     ({@code --quickPlayMultiplayer} з 1.20, {@code --server}/{@code --port} до 1.20).</li>
 * </ul>
 */
public final class FriendJoin {

    static final String KEY = "friendPacks";
    private static final ObjectMapper MAPPER = Json.newMapper();
    private static final Map<String, String> PENDING = new ConcurrentHashMap<String, String>();

    private FriendJoin() {
    }

    // ------------------------------------------------------------------ разова адреса

    public static void joinOnNextLaunch(String instanceName, String address) {
        PENDING.put(instanceName, address);
    }

    /** 26.12.2026: цей запуск уже веде на сервер або до друга, помічник гри з другом тут зайвий. */
    public static boolean joins(Instance instance) {
        return instance != null && PENDING.containsKey(instance.getName());
    }

    /** Адреса друга для цього запуску (одноразово) або null. */
    public static String take(Instance instance) {
        return instance == null ? null : PENDING.remove(instance.getName());
    }

    // ------------------------------------------------------------------ збірка друга -> моя збірка

    private static String packKey(String friendNick, String pack) {
        return "p:" + friendNick.toLowerCase(Locale.ROOT) + "|" + pack;
    }

    private static synchronized ObjectNode map() {
        try {
            String s = LauncherPrefs.getString(KEY, "");
            if (!s.isEmpty()) {
                com.fasterxml.jackson.databind.JsonNode n = MAPPER.readTree(s);
                if (n instanceof ObjectNode) return (ObjectNode) n;
            }
        } catch (Exception ignored) {
            // зіпсоване: почнемо заново
        }
        return MAPPER.createObjectNode();
    }

    public static synchronized void remember(String inviteId, String friendNick, String pack, String instanceName) {
        ObjectNode m = map();
        if (inviteId != null) m.put("i:" + inviteId, instanceName);
        m.put(packKey(friendNick, pack), instanceName);
        LauncherPrefs.set(KEY, m.toString());
    }

    /**
     * 03.12.2026: запрошення {@code inviteId} закрито моєю вже наявною збіркою (номер і моди збіглись, {@link BuildId}):
     * запам'ятати лише запрошення, без «нік + назва» (та назва в друга могла б потім означати іншу збірку).
     */
    public static synchronized void rememberInvite(String inviteId, String instanceName) {
        if (inviteId == null || instanceName == null) return;
        ObjectNode m = map();
        m.put("i:" + inviteId, instanceName);
        LauncherPrefs.set(KEY, m.toString());
    }

    /** Ім'я моєї збірки для запрошення чи для «нік + збірка», або null, якщо ще не ставилась (чи її видалили). */
    public static String instanceFor(String inviteId, String friendNick, String pack, java.util.function.Predicate<String> exists) {
        String byInvite = instanceForInvite(inviteId, exists);
        if (byInvite != null) return byInvite;
        String byPack = map().path(packKey(friendNick, pack)).asText(null);
        return byPack != null && exists.test(byPack) ? byPack : null;
    }

    /** Лише за цим запрошенням (його вже встановлено чи закрито наявною збіркою), без «нік + назва». */
    public static String instanceForInvite(String inviteId, java.util.function.Predicate<String> exists) {
        String byInvite = inviteId == null ? null : map().path("i:" + inviteId).asText(null);
        return byInvite != null && exists.test(byInvite) ? byInvite : null;
    }
}
