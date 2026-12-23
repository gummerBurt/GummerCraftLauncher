/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.prefs.LauncherPrefs;

/**
 * 30.11.2026 (власник: «додай в налаштуваннях лаунчера вкладку "сповіщення" з можливістю їх вимикати. усі крім
 * сповіщення про те що підтримка відповіла»): які картки праворуч унизу ({@link Toasts}) показувати. Усе ввімкнено за
 * замовчуванням, зберігається в {@link LauncherPrefs}, вкладка «Сповіщення» в налаштуваннях.
 *
 * <p>Не вимикаються: «Підтримка відповіла» (рішення власника) і картки, що відповідають на щойно натиснуту кнопку
 * («Попросився», «Пустили, світ відкривається», помилка дії, «Збірку надіслано»): це не сповіщення, а відповідь на дію.</p>
 */
public final class NotifyPrefs {

    /** Нова заявка в друзі. */
    public static final String REQUEST = "notify.request";
    /** Друг кличе в гру (запрошення зі збіркою). */
    public static final String INVITE = "notify.invite";
    /** Особисте повідомлення від друга. */
    public static final String MESSAGE = "notify.message";
    /** Друг відкрив свій світ для мережі. */
    public static final String WORLD = "notify.world";
    /** Друг натиснув «Хочу грати». */
    public static final String WANT = "notify.want";
    /** Друг проситься до мене в гру (картка з «Пустити» / «Не зараз»). */
    public static final String JOIN_ASK = "notify.joinAsk";
    /** Як іде мій запит у гру друга (пустив, відмовив, не встиг, світ не відкрився). */
    public static final String JOIN_MINE = "notify.joinMine";
    /** Тиха картка на старті: що прийшло від друзів, поки лаунчер був закритий (30.11.2026). */
    public static final String AWAY = "notify.away";

    /** 18.12.2026: згадка @мене чи відповідь мені в загальному чаті ({@link ChatNotices}). */
    public static final String MENTION = "notify.mention";
    /** 18.12.2026: сповіщення Windows замість картки, коли лаунчер згорнутий чи йде гра (особисті і згадки). */
    public static final String WINDOWS = "notify.windows";

    /** 21.12.2026: нова відповідь у темі форуму, на яку я підписаний (мої теми і ті, де я відповідав). */
    public static final String FORUM = "notify.forum";
    /** 21.12.2026: нова новина в «Новинах ГаммерКрафту». */
    public static final String NEWS = "notify.news";

    /** 21.12.2026: коментар до моєї публікації, скріншота чи на моїй стіні; вподобайки за добу одним підсумком. */
    public static final String COMMENTS = "notify.comments", LIKES = "notify.likes";

    /** Усі вимикані, у порядку вкладки. */
    /** 22.12.2026: нова версія збірки чи публікація автора, за якими стежу; нові скріншоти після гри. */
    public static final String FOLLOW = "notify.follow", SHOTS = "notify.shots";

    public static final String[] ALL = {REQUEST, INVITE, MESSAGE, MENTION, COMMENTS, LIKES, FOLLOW, SHOTS, FORUM, NEWS, WORLD, WANT, JOIN_ASK, JOIN_MINE, AWAY, WINDOWS};

    private NotifyPrefs() {
    }

    public static boolean on(String key) {
        return LauncherPrefs.getBoolean(key, true);
    }
}
