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
 *     ({@code --quickPlayMultiplayer} з 1.20, {@code --server}/{@code --port} до 1.20). Світ друга з цієї самої мережі він
 *     шукає сам ({@link com.gummer.launcher.lan.NearWorld}).</li>
 * </ul>
 */
public final class FriendJoin {

    static final String KEY = "friendPacks";
    private static final ObjectMapper MAPPER = Json.newMapper();
    private static final Map<String, Target> PENDING = new ConcurrentHashMap<String, Target>();

    private FriendJoin() {
    }

    // ------------------------------------------------------------------ разова адреса

    public static void joinOnNextLaunch(String instanceName, String address) {
        PENDING.put(instanceName, new Target(address, null, false));
    }

    /** 27.12.2026: адреси в інтернеті у світу друга немає, але друг у моїй мережі: знайти світ за ніком. */
    public static void joinNearOnNextLaunch(String instanceName, String nick) {
        PENDING.put(instanceName, new Target(null, nick, false));
    }

    /** 27.12.2026: світ друга ще не відкрито, гра стартує заздалегідь ({@link com.gummer.launcher.lan.EarlyJoin}). */
    public static void waitOnNextLaunch(String instanceName, String nick) {
        PENDING.put(instanceName, new Target(null, nick, true));
    }

    /** Куди заходить запуск: {@code address} або, якщо вона null, світ гравця {@code nick} у цій самій мережі. */
    public static final class Target {
        public final String address, nick;
        public final boolean early;

        Target(String address, String nick, boolean early) {
            this.early = early;
            this.address = address;
            this.nick = nick;
        }
    }

    /** 26.12.2026: цей запуск уже веде на сервер або до друга, помічник гри з другом тут зайвий. */
    public static boolean joins(Instance instance) {
        return instance != null && PENDING.containsKey(instance.getName());
    }

    /** Куди заходить цей запуск (одноразово) або null. */
    public static Target take(Instance instance) {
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

    /**
     * 27.12.2026: збірка друга з цим {@code pack_id} підходить моїй {@code instance} (щойно встановлена з неї або звірена за
     * модами, {@link com.gummer.launcher.manage.SamePack}). Діє, доки в мене ті самі моди.
     */
    public static synchronized void rememberSame(String packId, Instance instance) {
        if (instance == null || BuildId.parse(packId) == null) return;
        ObjectNode m = map();
        m.put(packId, instance.getName() + "|" + BuildId.fingerprint(instance));
        LauncherPrefs.set(KEY, m.toString());
    }

    /** {ім'я моєї збірки, відбиток її модів} або null. */
    static String[] sameAs(String packId) {
        String[] v = map().path(packId).asText("").split("[|]");
        return v.length == 2 ? v : null;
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
