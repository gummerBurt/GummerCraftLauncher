/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import java.util.regex.Pattern;

/**
 * 26.12.2026 (тест ГК хоста): файли в теках налаштувань, які належать самому гравцю, а не збірці. Деякі моди зберігають
 * там ключі входу (In-Game Account Switcher, ReAuth), адреси серверів і назви світів (Litematica, MiniHUD), ніки тих, з
 * ким він грав. Ні друг, ні «Спільнота», ні сервер їх отримати не мають. Той самий вираз у gc-host, {@code Pack.PERSONAL}.
 */
public final class PersonalFiles {

    private static final Pattern MINE = Pattern.compile("(^|/)config/((ias|iasx|reauth|authme|in-?game-?account-?switcher)([./_-].*)?|(litematica|minihud|tweakeroo|itemscroller|malilib)/[a-z]+_.+|voicechat/(username-cache|player-volumes|category-volumes)\\..+|.*session-history.*)$|(^|/)user-?(name)?-?cache\\.json$|do_not_send_to_anyone", Pattern.CASE_INSENSITIVE);

    private PersonalFiles() {
    }

    /** {@code path}: шлях від теки гри, наприклад {@code config/ias.json}. */
    public static boolean is(String path) {
        return MINE.matcher(path.replace('\\', '/')).find();
    }
}
