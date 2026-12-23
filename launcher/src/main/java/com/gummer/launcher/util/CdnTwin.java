/*
 * Copyright (C) 2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import java.net.MalformedURLException;
import java.net.URL;

/**
 * Дві адреси одного CDN: {@code cdn.gummercraft.fun} і {@code cdn.gummer.cc} віддають ті самі файли.
 *
 * <p>21.12.2026 (тікет #559): список Java лежить на cdn.gummercraft.fun, але всі посилання в ньому ведуть лише на
 * cdn.gummer.cc. У гравця мережа чи захист підміняли саме цю адресу ({@code PKIX path building failed}), решта
 * працювала, і жодна збірка не встановлювалась. Тепер, коли до однієї адреси не вдалось під'єднатись, той самий файл
 * береться з другої (і навпаки), а наступні 10 хвилин запити одразу йдуть туди, де вийшло.</p>
 */
public final class CdnTwin {
    static final String A = "cdn.gummercraft.fun", B = "cdn.gummer.cc";
    private static final long KEEP_MS = 10 * 60 * 1000L;

    private static volatile String bad;
    private static volatile long badAt;

    private CdnTwin() {
    }

    /** Той самий файл на другій адресі CDN; null: це не наш CDN або не спільна його частина. */
    public static URL of(URL url) {
        if (url == null || !"https".equals(url.getProtocol())) return null;
        String host = url.getHost(), other = A.equalsIgnoreCase(host) ? B : B.equalsIgnoreCase(host) ? A : null;
        if (other == null || url.getPort() != -1) return null;
        String file = url.getFile();
        if (!file.startsWith("/v1/") && !file.startsWith("/launcher/")) return null;
        try {
            return new URL("https", other, file);
        } catch (MalformedURLException e) {
            return null;
        }
    }

    /** До цієї адреси щойно не вдавалось під'єднатись, а друга відповіла. */
    public static boolean isBad(URL url) {
        String b = bad;
        return b != null && b.equalsIgnoreCase(url.getHost()) && System.currentTimeMillis() - badAt < KEEP_MS;
    }

    /** Друга адреса відповіла замість цієї; true: раніше про це не знали (рядок у лог). */
    public static boolean markBad(URL url) {
        boolean fresh = !isBad(url);
        bad = url.getHost();
        badAt = System.currentTimeMillis();
        return fresh;
    }

    static void reset() {
        bad = null;
    }
}
