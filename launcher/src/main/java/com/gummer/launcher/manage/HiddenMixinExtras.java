/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.logging.Logger;

/**
 * 25.12.2026 (тікети #651, #675, The Winter Frontier, Forge 1.18.2): після «Гри з другом» гра писала «Mod initial_house
 * requires mixinextras 0 or above. Currently, mixinextras is not installed», хоча до того збірка працювала.
 *
 * <p>Моди Forge несуть MixinExtras у собі (jarjar, {@code io.github.llamalad7:mixinextras-forge}), і з усіх вкладених
 * копій Forge бере лише найновішу. До 0.5.0-rc.1 включно в тій копії є mods.toml з modId {@code mixinextras}, а з
 * 0.5.0-rc.2 його прибрано (перевірено всі версії з Maven). Тож мод з новою копією (e4mc з 6.0.6, який ставить сама «Гра
 * з другом») ховає стару, і моди, які вимагають {@code mixinextras} як мод, гра не завантажує. Сама бібліотека при цьому
 * працює, бракує лише запису про мод. Лікується старшою версією мода з новою копією (e4mc 6.0.5 її не має).</p>
 */
public final class HiddenMixinExtras {

    private static final Logger log = Logger.getLogger(HiddenMixinExtras.class.getName());
    static final String ID = "mixinextras";
    /** Скільки старших версій пробувати: у e4mc від 6.2.3 до 6.0.5 їх вісім. */
    private static final int TRIES = 12;

    /** Мод, який вимагає mixinextras, і увімкнені моди, чия нова копія його ховає. */
    public static final class Found {
        public final File wants;
        public final String wantsName;
        public final List<File> hiders = new ArrayList<File>();

        Found(File wants, String wantsName) {
            this.wants = wants;
            this.wantsName = wantsName;
        }
    }

    private HiddenMixinExtras() {
    }

    /** Чи ховає ця версія mixinextras-forge старі: 0.5.0-rc.2 і новіші без mods.toml. */
    static boolean hides(String lib) {
        if (lib == null || ModVersionFix.compare(lib, "0.5.0") < 0 && !lib.startsWith("0.5.0")) return false;
        String low = lib.toLowerCase(Locale.ROOT);
        return !(low.startsWith("0.5.0-beta") || low.equals("0.5.0-rc.1"));
    }

    private static boolean forge(String loader) {
        return "forge".equalsIgnoreCase(loader);
    }

    /** Те, що зараз не так у збірці, або null. Без мережі. */
    public static Found find(Instance instance) {
        LoaderVersion lv = LoaderVersion.of(instance);
        if (lv == null || !forge(lv.loader)) return null;
        List<File> jars = new ArrayList<File>();
        for (InstanceMods.Mod m : InstanceMods.list(instance)) if (m.enabled) jars.add(m.file);
        return find(jars, lv.loader, lv.game);
    }

    static Found find(List<File> jars, String loader, String game) {
        if (!forge(loader)) return null;
        Found f = null;
        List<File> hiders = new ArrayList<File>();
        boolean hidden = false; // стара копія, яка без нової дала б мод mixinextras
        for (File j : jars) {
            ModInfo mi = ModInfo.of(j);
            if (mi.mixinExtrasMod && mi.mixinExtrasLib == null) return null; // мод mixinextras дає щось, що нова копія не замінить
            if (hides(mi.mixinExtrasLib)) hiders.add(j);
            else if (mi.mixinExtrasMod) hidden = true;
            if (f == null) {
                ModInfo v = mi.forLoader(loader, game);
                if (v.needsMixinExtras) f = new Found(j, v.name != null ? v.name : j.getName());
            }
        }
        if (f == null || !hidden || hiders.isEmpty()) return null;
        f.hiders.addAll(hiders);
        return f;
    }

    /**
     * Чи сховає мод {@code jar} (скачаний, ще не в збірці) MixinExtras від увімкнених модів теки {@code dir}: умова того
     * мода, якому він потрібен, або null. Стара версія того самого мода в теці не рахується.
     */
    static DepRanges.Cond adding(File jar, File dir, String loader, String game) {
        DepRanges.Cond login = LoginClash.adding(jar, dir); // 26.12.2026 (тікет #701): решта місць ті самі
        if (login != null) return login;
        if (!forge(loader)) return null;
        ModInfo own = ModInfo.of(jar);
        if (!hides(own.mixinExtrasLib)) return null; // майже завжди: теку модів не читаємо
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return null;
        List<File> jars = new ArrayList<File>();
        for (File f : files) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (!f.isFile() || !n.endsWith(".jar") || n.startsWith(".") || f.equals(jar)) continue;
            if (own.id != null && own.id.equalsIgnoreCase(ModInfo.of(f).id)) continue;
            jars.add(f);
        }
        jars.add(jar);
        Found f = find(jars, loader, game);
        return f == null ? null : new DepRanges.Cond(f.wantsName, f.wants, ID, null, "[0,0.5.0)");
    }

    /**
     * Замінити моди, що ховають MixinExtras, старшою версією без нової копії (Modrinth, потім CurseForge; поточна версія
     * йде в {@link ModRollback}). У {@code done} і {@code failed} рядки для гравця. Не з потоку інтерфейсу.
     */
    public static void fix(Instance instance, List<String> done, List<String> failed, Consumer<String> say) throws InterruptedException {
        Found f = find(instance);
        if (f == null) return;
        String game = ModrinthBrowse.gameVersionOf(instance);
        String[] loaders = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance);
        for (File h : f.hiders) {
            String name = nameOf(h);
            if (say != null) say.accept(SharedLocale.tr("helper.step.hiddenLib", name));
            try {
                String v = swap(h, game, loaders, instance.getTitle());
                done.add(SharedLocale.tr("helper.done.hiddenLib", name, v));
                log.info("MixinExtras of " + instance.getName() + ": " + h.getName() + " -> " + v + " (needed by " + f.wantsName + ")");
            } catch (IOException e) {
                failed.add(SharedLocale.tr("helper.fail.hiddenLib", name, f.wantsName));
                log.info("MixinExtras of " + instance.getName() + ": no fitting version of " + h.getName() + ": " + e.getMessage());
            }
        }
    }

    /** Старша версія мода {@code jar} без нової копії MixinExtras; повертає її номер. */
    public static String swap(File jar, String game, String[] loaders, String buildTitle) throws IOException, InterruptedException {
        return ModSwap.swap(jar, false, game, loaders, buildTitle, TRIES);
    }

    /** Назва мода для гравця. */
    public static String nameOf(File jar) {
        String n = ModInfo.of(jar).name;
        return n != null ? n : jar.getName();
    }
}
