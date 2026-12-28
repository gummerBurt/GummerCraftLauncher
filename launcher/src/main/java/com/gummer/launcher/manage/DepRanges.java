/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 03.12.2026 (тікет #199, UaDennis, своя збірка Fabric 1.20): Iris 1.6.11 у {@code depends} вимагає Sodium рівно
 * «0.5.3», Indium для 1.20 вимагає рівно «0.4.10», а лаунчер дивився лише на нижню межу ({@link ModInfo#minVersions}):
 * довантажив для Indium Sodium 0.4.10, перевірка перед запуском показала «0 проблем», гра впала.
 * <p>
 * Тут повні умови версій залежностей ({@link ModInfo#needsFabric}, {@link ModInfo#needsMaven}) і перевірка версії за
 * правилами самого завантажувача ({@link McRange}). Як і там, «не підходить» лише тоді, коли умову і версію розібрано
 * повністю; літери у версії, снапшоти, шаблони дають «не знаю», і такий мод не чіпається.
 */
final class DepRanges {

    private DepRanges() {
    }

    /** Одна умова: мод {@code by} хоче залежність {@code id} такої версії. */
    static final class Cond {
        final String by;
        final File byFile;
        final String id;
        final List<String> fabric;
        final String maven;
        /** 28.12.2026 (тікет #741): чий це опис, для {@link KnownBadVersions#needs}. */
        private String owner, ownerVersion;

        Cond(String by, File byFile, String id, List<String> fabric, String maven) {
            this.by = by;
            this.byFile = byFile;
            this.id = id;
            this.fabric = fabric;
            this.maven = maven;
        }

        /** Умова для гравця: «0.5.3», «>=0.5 <0.6 | 0.4.x», «[1.2,2.0)». */
        String text() {
            String works = KnownBadVersions.needs(owner, ownerVersion, id, "1.3.5S-2");
            if (works != null) return works;
            return fabric != null ? String.join(" | ", fabric).replaceAll("(\\d)-(?=\\s|$)", "$1") : maven;
        }

        /** TRUE, FALSE або null («не знаю»), як {@link McRange}. */
        Boolean accepts(String version) {
            String v = McRange.plainModVersion(version);
            if (v == null || isZero(v)) return null;
            if (KnownBadVersions.needs(owner, ownerVersion, id, v) != null) return Boolean.FALSE;
            return fabric != null ? McRange.fabric(fabric, v) : McRange.maven(maven, v);
        }

        @Override
        public String toString() {
            return by + " needs " + id + " " + text();
        }
    }

    /** Умови одного мода з опису, який читає завантажувач збірки. */
    static List<Cond> of(ModInfo mi, File file, String loader, String game) {
        List<Cond> out = new ArrayList<Cond>();
        if (mi == null) return out;
        ModInfo v = loader == null ? mi : mi.forLoader(loader, game);
        String name = v.name != null ? v.name : mi.name;
        boolean maven = ModVersionFix.maven(loader);
        if (maven) {
            for (Map.Entry<String, String> e : v.needsMaven.entrySet()) out.add(new Cond(name, file, e.getKey(), null, e.getValue()));
        } else {
            for (Map.Entry<String, List<String>> e : v.needsFabric.entrySet()) out.add(new Cond(name, file, e.getKey(), e.getValue(), null));
        }
        for (Cond c : out) {
            c.owner = v.id;
            c.ownerVersion = v.version;
        }
        return out;
    }

    /**
     * Умови всіх увімкнених модів теки на залежність, яку на Modrinth звуть {@code slug} (id мода зазвичай той самий,
     * інакше {@link DepFetch#slugOf}). Порожньо, якщо ніхто нічого не вимагає.
     */
    static List<Cond> forSlug(File modsDir, String slug, String loader, String game) {
        List<Cond> out = new ArrayList<Cond>();
        if (modsDir == null || slug == null) return out;
        File[] files = modsDir.listFiles();
        if (files == null) return out;
        String s = slug.toLowerCase(Locale.ROOT);
        for (File f : files) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (!f.isFile() || !n.endsWith(".jar") || n.startsWith(".")) continue;
            List<Cond> conds = of(ModInfo.of(f), f, loader, game);
            if (LegacyDeps.applies(game, loader)) conds.addAll(LegacyDeps.of(f)); // 15.12.2026 (тікет #442): до 1.13 умови в @Mod
            for (Cond c : conds) {
                if (isApiModule(c.id, s)) continue;
                if (c.id.equals(s) || s.equals(DepFetch.slugOf(c.id)) || c.id.replace('_', '-').equals(s)) out.add(c);
            }
        }
        return out;
    }

    /**
     * 04.12.2026 (тікети #228, #229): умова на модуль Fabric API ({@code fabric-rendering-fluids-v1 >=2.0.0} у Sodium)
     * це версія модуля всередині Fabric API, а не версія самого Fabric API (0.116.x). Звіряти її з версіями Fabric API
     * на Modrinth не можна: відкидались усі 38 версій, і помічник писав «для 1.21.1 такої немає». Модуль з {@code slug}
     * пов'язує лише {@link DepFetch#slugOf} (модулі «fabric-...-vN» це «fabric-api»), тож такі умови тут пропускаються.
     */
    static boolean isApiModule(String id, String slug) {
        return id != null && !id.equals(slug) && id.startsWith("fabric-") && id.matches(".*-v[0-9]+$");
    }

    /** 21.12.2026 (тікет #567): умови інших увімкнених модів тієї ж теки на мод {@code jar} (за його id). */
    static List<Cond> onJar(File jar, String loader, String game) {
        List<Cond> out = new ArrayList<Cond>();
        ModInfo own = ModInfo.of(jar).forLoader(loader, game);
        File[] files = jar.getParentFile() == null ? null : jar.getParentFile().listFiles();
        if (own.id == null || files == null) return out;
        for (File f : files) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (!f.isFile() || !n.endsWith(".jar") || n.startsWith(".") || f.equals(jar)) continue;
            for (Cond c : of(ModInfo.of(f), f, loader, game)) if (own.id.equalsIgnoreCase(c.id)) out.add(c);
        }
        return out;
    }

    /** Перша умова, якій версія точно не підходить, або null. */
    static Cond rejecting(List<Cond> conds, String version) {
        for (Cond c : conds) if (Boolean.FALSE.equals(c.accepts(version))) return c;
        return null;
    }

    /**
     * Номер версії з Modrinth у вигляді для умови: «mc1.20-0.4.10» -> «0.4.10», «1.6.11+1.20.1» -> «1.6.11».
     * Не розібрати: null (така версія не відкидається).
     */
    static String modrinthVersion(String number, String game) {
        if (number == null) return null;
        return McRange.plainModVersion(ModVersionFix.strip(number, game));
    }

    /** «0.0.0»: версію не задано (заглушка, збірка з середовища розробки), порівнювати не можна. */
    private static boolean isZero(String v) {
        return v.matches("0+(\\.0+)*");
    }

    /** 03.12.2026: жодна версія залежності не підходить модам збірки (гравцю пояснення, яку саме пару). */
    static final class NoFit extends java.io.IOException {
        final String dep;
        final List<Cond> conds;
        final String game;

        NoFit(String dep, List<Cond> conds, String game) {
            super(dep + ": no version fits " + conds + " for " + game);
            this.dep = dep;
            this.conds = conds;
            this.game = game;
        }

        /** «Sodium (Iris потребує версію 0.5.3, а для Minecraft 1.20 такої немає)». */
        String explain() {
            StringBuilder b = new StringBuilder();
            int n = 0;
            for (Cond c : conds) {
                if (n++ == 2) break;
                if (b.length() > 0) b.append("; ");
                b.append(com.skcraft.launcher.util.SharedLocale.tr("manage.deps.needs", c.by, c.text()));
            }
            return com.skcraft.launcher.util.SharedLocale.tr("manage.deps.noFit", dep, b.toString(), game);
        }
    }
}
