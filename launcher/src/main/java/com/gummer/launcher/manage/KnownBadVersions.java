package com.gummer.launcher.manage;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 05.12.2026 (тікет #249): версії модів, які автор на Modrinth позначив сумісними з версією гри, а на ній вони точно не
 * запускаються (перевірено самим jar). Такі версії лаунчер не ставить і, якщо вже стоїть, замінює (помічник «Гра з
 * другом»). Кожне правило з датою і тікетом, щоб було видно, коли його можна прибрати.
 */
public final class KnownBadVersions {
    private KnownBadVersions() {
    }

    private static final Pattern NUM = Pattern.compile("^v?([0-9]+(?:\\.[0-9]+)*)");

    /**
     * true: ця версія мода на цій грі і завантажувачі не працює.
     *
     * @param id      slug чи id мода (e4all)
     * @param version номер версії мода («2.6.0-fabric», «2.5.5»)
     * @param game    версія гри збірки («1.19»)
     * @param loader  завантажувач («fabric», «quilt», ...)
     */
    public static boolean bad(String id, String version, String game, String loader) {
        if (id == null || version == null || game == null || loader == null) return false;
        String low = id.toLowerCase(Locale.ROOT);
        String l = loader.toLowerCase(Locale.ROOT);
        // e4all 2.5.5 і 2.6.0 для Fabric (03-04.12.2026) заявлені для 1.18-1.21.11, але клас E4allTranslations$FallbackLanguage
        // реалізує лише методи Language з 1.19.4 (method_4679(String, String), method_48307). На 1.18-1.19.3 гра падає при
        // старті: AbstractMethodError ... method_4679(java.lang.String). 2.3.0 цього класу ще не має і працює
        if (low.equals("e4all") && (l.equals("fabric") || l.equals("quilt"))) {
            return compare(version, "2.5.5") >= 0 && compare(game, "1.18") >= 0 && compare(game, "1.19.3") <= 0
                    && game.matches("1\\.[0-9]+(\\.[0-9]+)?");
        }
        return false;
    }

    /** Порівняння за числами на початку («2.6.0-fabric» = 2.6.0, «1.19» = 1.19.0). Без чисел: 0. */
    static int compare(String a, String b) {
        int[] x = nums(a), y = nums(b);
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? x[i] : 0, q = i < y.length ? y[i] : 0;
            if (p != q) return p < q ? -1 : 1;
        }
        return 0;
    }

    private static int[] nums(String s) {
        Matcher m = NUM.matcher(s == null ? "" : s.trim());
        if (!m.find()) return new int[0];
        String[] parts = m.group(1).split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }
}
