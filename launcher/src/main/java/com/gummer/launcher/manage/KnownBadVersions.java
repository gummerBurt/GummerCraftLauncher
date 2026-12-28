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
            if (!game.matches("1\\.[0-9]+(\\.[0-9]+)?")) return false;
            if (compare(version, "2.5.5") >= 0) return compare(game, "1.18") >= 0 && compare(game, "1.19.3") <= 0;
            // 12.12.2026 (тікети #362, #363, Fabric 1.19): e4all до 2.3.0 включно вимагає мод «fabric-api», а Fabric API
            // для 1.19 і 1.19.1 (до 0.58.x) має id «fabric» і «fabric-api» не надає (перейменовано в 0.59.0+1.19.2,
            // перевірено fabric.mod.json тегів 0.58.0+1.19, 0.58.5+1.19.1, 0.59.0+1.19.2). Помічник бачив «e4all: бракує
            // fabric-api», докачати не міг (Fabric API вже стоїть) і скасовував запуск по колу. Тож на 1.19 і 1.19.1
            // жодна версія e4all не працює: лаунчер переходить до e4mc
            return compare(game, "1.19") >= 0 && compare(game, "1.19.1") <= 0;
        }
        // 12.12.2026 (тікети #162, #345, #346, #349, #350, #366): Kotlin For Forge 6.0.0 на Modrinth позначено для Forge
        // 1.21.11, але він звертається до net.minecraftforge.eventbus.api.IEventExceptionHandler, якого у Forge 61 немає:
        // «Kotlin For Forge has class loading errors», жоден мод не вантажиться. Ставив його сам лаунчер залежністю
        // Inventory Profiles Next з набору «Зручність». Лише Forge (NeoForge інша шина подій) і лише 1.21.11, де це
        // перевірено логами; новіша за 6.0.0 версія вважається виправленою
        if ((low.equals("kotlin-for-forge") || low.equals("kotlinforforge")) && l.equals("forge")) {
            return compare(version, "6.0.0") <= 0 && game.matches("1\\.[0-9]+(\\.[0-9]+)?") && compare(game, "1.21.11") >= 0
                    && compare(game, "1.21.11") <= 0;
        }
        return false;
    }

    /** ToadLib 1.3.5S-2 і 1.3.5S-3 (на Modrinth «1.3.5S-3-1.20.1-forge», у самому jar обидві звуться «1.3.5S-2»). */
    private static final Pattern TOADLIB_NEW = Pattern.compile("^1\\.3\\.5S-[23](?![0-9])");

    /**
     * 28.12.2026 (тікет #741): версія з літерами, яку {@link McRange} не порівнює, а правило {@link #needs} знає. Решта: null.
     */
    static String named(String version) {
        Matcher m = version == null ? null : TOADLIB_NEW.matcher(version.trim());
        return m != null && m.find() ? m.group() : null;
    }

    /**
     * 28.12.2026 (тікет #741, Forge 1.20.1): автор дозволяє залежність «1.2.2 і новіші», а з новою гра не запускається.
     * Palladium від Mr.Toad (до 1.1.6.2 включно) кличе в ToadLib {@code withWarning(HighlightWarning)}, а з 1.3.5S-2
     * (31.05.2026) там {@code withWarning(TooltipSuffix)}: NoSuchMethodError ще до вікна. Перевірено класами всіх версій обох
     * модів для 1.20.1. Лаунчер сам довантажував найновішу. Мод {@code palladium} від Threetag (супергерої) ToadLib не просить.
     *
     * @return версія, яка працює, якщо {@code have} не працює з цим модом; інакше null
     */
    static String needs(String owner, String ownerVersion, String dep, String have) {
        if (owner == null || ownerVersion == null || dep == null || named(have) == null) return null;
        String o = owner.toLowerCase(Locale.ROOT);
        return dep.equalsIgnoreCase("toadlib") && (o.equals("mr_toad_palladium") || o.equals("palladium"))
                && compare(ownerVersion, "1.1.6.2") <= 0 ? "1.3.5S" : null;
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
