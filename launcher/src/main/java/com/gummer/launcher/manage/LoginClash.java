/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.manage;

import com.skcraft.launcher.Instance;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 26.12.2026 (тікет #701, Cobblemon Official Modpack, Fabric 1.21.1): e4mc від 6.0.0 і Krypton (і його варіанти для Forge
 * та NeoForge: Krypton FNP, Krypton Reno) роблять {@code @Redirect} того самого виклику у вході на сервер, і обидва
 * вимагають, щоб він вдався. Тому гра не впускає навіть у власний світ: «Не вдалося під'єднатись до сервера». Автор
 * Krypton виправляти не буде (e4mc, issue 215 і 256). У e4mc 5.5.4 і старших цього немає, у нашій збірці e4all теж
 * ({@code @WrapOperation}).
 */
public final class LoginClash {

    private static final Logger log = Logger.getLogger(LoginClash.class.getName());
    static final int E4MC = 1, KRYPTON = 2;
    /** Від e4mc 6.2.3 до 5.5.4 чотирнадцять випусків. */
    private static final int TRIES = 20;
    private static final String E4MC_CLASS = "link/e4mc/mixin/ServerLoginPacketListenerImplMixin.class";
    private static final String[] KRYPTON_DIRS = {"me/steinborn/krypton/mixin/shared/network/", "one/pkg/mod/krypton_fnp/mixin/network/",
            "one/pkg/kfnp/mixin/network/", "one/pkg/kreno/mixin/network/"};
    private static final String[] KRYPTON_CLASSES = {"pipeline/encryption/ServerLoginNetworkHandlerMixin.class",
            "pipeline/encryption/ServerLoginPacketListenerImplMixin.class"};

    /** Увімкнена пара, яка разом не працює. */
    public static final class Found {
        public final File e4mc, krypton;

        Found(File e4mc, File krypton) {
            this.e4mc = e4mc;
            this.krypton = krypton;
        }
    }

    private LoginClash() {
    }

    /** Чи змінює цей jar вхід у світ і як хто; решта модів перевіряється лише за id. */
    static int hook(ZipFile zip, String id) {
        String i = id == null ? "" : id.toLowerCase(Locale.ROOT);
        if (i.startsWith("e4mc")) return redirects(zip, E4MC_CLASS) ? E4MC : 0;
        if (!i.startsWith("krypton") && !i.equals("kreno")) return 0;
        for (String d : KRYPTON_DIRS) for (String c : KRYPTON_CLASSES) if (redirects(zip, d + c)) return KRYPTON;
        return 0;
    }

    private static boolean redirects(ZipFile zip, String name) {
        ZipEntry e = zip.getEntry(name);
        if (e == null) return false;
        try (InputStream in = zip.getInputStream(e)) {
            String s = new String(com.google.common.io.ByteStreams.toByteArray(in), StandardCharsets.ISO_8859_1);
            return s.contains("Lorg/spongepowered/asm/mixin/injection/Redirect;");
        } catch (IOException ex) {
            return false;
        }
    }

    /** Те, що зараз не так у збірці, або null. Без мережі. */
    public static Found find(Instance instance) {
        File a = null, b = null;
        for (InstanceMods.Mod m : InstanceMods.list(instance)) {
            if (!m.enabled) continue;
            int h = ModInfo.of(m.file).loginHook;
            if (h == E4MC && a == null) a = m.file;
            if (h == KRYPTON && b == null) b = m.file;
        }
        return a == null || b == null ? null : new Found(a, b);
    }

    /** Чи зламає e4mc {@code jar} (скачаний, ще не в збірці) вхід у світ поруч з Krypton теки {@code dir}: умова або null. */
    static DepRanges.Cond adding(File jar, File dir) {
        if (ModInfo.of(jar).loginHook != E4MC) return null; // майже завжди: теку модів не читаємо
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            String n = f.getName().toLowerCase(Locale.ROOT);
            if (!f.isFile() || !n.endsWith(".jar") || n.startsWith(".") || f.equals(jar)) continue;
            if (ModInfo.of(f).loginHook == KRYPTON) return new DepRanges.Cond(nameOf(f), f, "e4mc", null, "[0,6.0.0)");
        }
        return null;
    }

    /** Замінити e4mc старшою версією, яка працює поруч з Krypton (як {@link HiddenMixinExtras#fix}). Не з потоку інтерфейсу. */
    public static void fix(Instance instance, List<String> done, List<String> failed, Consumer<String> say) throws InterruptedException {
        Found f = find(instance);
        if (f == null) return;
        String name = nameOf(f.e4mc);
        if (say != null) say.accept(SharedLocale.tr("helper.step.hiddenLib", name));
        try {
            String v = swap(f.e4mc, ModrinthBrowse.gameVersionOf(instance),
                    ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, instance), instance.getTitle());
            done.add(SharedLocale.tr("helper.done.hiddenLib", name, v));
            log.info("Login of " + instance.getName() + ": " + f.e4mc.getName() + " -> " + v + " (with " + f.krypton.getName() + ")");
        } catch (IOException e) {
            failed.add(SharedLocale.tr("helper.fail.hiddenLib", name, nameOf(f.krypton)));
            log.info("Login of " + instance.getName() + ": no fitting version of " + f.e4mc.getName() + ": " + e.getMessage());
        }
    }

    /** Старша версія e4mc, яка підходить (кнопка у вікні вильоту і Помічник). */
    public static String swap(File jar, String game, String[] loaders, String buildTitle) throws IOException, InterruptedException {
        return ModSwap.swap(jar, false, game, loaders, buildTitle, TRIES);
    }

    /** Чи не можна встановлювати цей e4mc поруч з модами теки ({@code CurseBrowse}, запасний шлях після Modrinth). */
    public static boolean clashes(File jar, File dir) {
        return adding(jar, dir) != null;
    }

    /** Назва мода для гравця. */
    public static String nameOf(File jar) {
        return HiddenMixinExtras.nameOf(jar);
    }
}
