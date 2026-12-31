/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.lan;

import com.gummer.launcher.curseforge.CurseBrowse;
import com.gummer.launcher.manage.FriendPlay;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.util.BundledJava;
import com.gummer.launcher.util.JavaPlace;
import com.gummer.launcher.util.JavaUpdates;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.Environment;
import lombok.extern.java.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 27.12.2026: «Гра з другом» без мода у збірці. Мод e4mc чи e4all ставав частиною збірки і сперечався з іншими модами (14
 * звернень у журналі тікетів), а для нових версій гри його довго не було. Тепер світ відкриває java-агент
 * ({@link LanAgent}), а адресу в інтернеті дає маленька програма поруч із грою (модуль {@code friend-tunnel}), яку агент
 * запускає разом зі світом. Збірка лише пам'ятає у файлі {@value #MARKER}, що її налаштовано.
 */
@Log
public final class FriendNet {

    static final String RESOURCE = "/com/gummer/launcher/lan/gummer-friend-tunnel.bin";
    public static final String MARKER = ".gummer/friend-play.txt";
    /** Java для тунелю, коли гра працює на старішій: будь-яка з цих, що вже є, інакше завантажується перша. */
    private static final int[] JAVAS = {17, 21, 25, 16, 11};
    static final int MIN_JAVA = 11;

    /** Назва збірки -> чи слухає агент запущеної гри прохання лаунчера (standby). Є запис: тунель у цій грі є. */
    private static final Map<String, Boolean> ARMED = new ConcurrentHashMap<String, Boolean>();
    /** Збірки, гра яких запущена без адреси в інтернеті. */
    private static final java.util.Set<String> NEAR_ONLY = ConcurrentHashMap.newKeySet();

    private FriendNet() {
    }

    // ------------------------------------------------------------------ для яких версій гри

    private static final Pattern OLD = Pattern.compile("1\\.(\\d+)(?:\\D.*)?");
    private static final Pattern YEAR = Pattern.compile("(\\d{2})\\.\\d.*");
    private static final Pattern WEEK = Pattern.compile("(\\d{2})w\\d{2}[a-z~].*");

    /** Агент уміє відкривати світ з Minecraft 1.8. */
    public static boolean fits(String game) {
        if (game == null) return false;
        Matcher m = OLD.matcher(game);
        if (m.matches()) return Integer.parseInt(m.group(1)) >= 8;
        m = YEAR.matcher(game);
        if (m.matches()) return Integer.parseInt(m.group(1)) >= 26;
        m = WEEK.matcher(game);
        return m.matches() && Integer.parseInt(m.group(1)) >= 15;
    }

    public static boolean fits(Instance instance) {
        try {
            return instance != null && fits(ModrinthBrowse.gameVersionOf(instance));
        } catch (RuntimeException e) {
            return false; // збірка без опису версії
        }
    }

    // ------------------------------------------------------------------ вибір гравця

    private static File marker(Instance instance) {
        File dir = instance == null ? null : instance.getContentDir();
        return dir == null ? null : new File(dir, MARKER);
    }

    /** Запам'ятати: збірку налаштовано для гри з другом. {@code mode=net} читають лаунчери до 1.48.4. */
    public static void mark(Instance instance, boolean offlineFriend) throws IOException {
        File f = marker(instance);
        if (f == null) throw new IOException("no folder of the build");
        File dir = f.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Could not create " + dir);
        Files.write(f.toPath(), ("mode=net\noffline=" + (offlineFriend ? 1 : 0) + "\n")
                .getBytes(StandardCharsets.UTF_8));
    }

    private static String read(Instance instance) {
        File f = marker(instance);
        if (f == null || !f.isFile()) return "";
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * Збірку налаштовано для гри з другом. До 27.12.2026 гравець обирав, друг поруч чи далеко ({@code mode=lan} або
     * {@code net}); тепер світ відкривається обома шляхами, тож і стара позначка «поруч» значить те саме.
     */
    public static boolean configured(Instance instance) {
        return read(instance).contains("mode=");
    }

    /** Пускати друга без ліцензії і тоді, коли гру запущено звичайною кнопкою «Грати». */
    public static boolean offline(Instance instance) {
        return read(instance).contains("offline=1");
    }

    // ------------------------------------------------------------------ запит після звичайної «Грати»

    /** Відповідь на «Відкрити світ для друзів?», яку гравець попросив запам'ятати: {@code yes} або {@code no}. */
    static final String ANSWER = ".gummer/friend-ask.txt";

    /**
     * 27.12.2026 (гаммер: «після "Грати" варто про це запитувати, і якшо гравець скаже "Так", відкривати автоматично»): чи
     * питати перед цим запуском. Збірка вже вміє гру з другом, а сам запуск ще ні для кого світу не відкриває і не веде
     * на сервер чи до друга. Читає моди збірки (з кешу), не з потоку інтерфейсу.
     */
    public static boolean asks(Instance instance) {
        return instance != null && fits(instance) && FriendPlay.playable(instance) && !LanAgent.hostPending(instance.getName())
                && !com.gummer.launcher.account.FriendJoin.joins(instance) && FriendPlay.existing(instance) != null;
    }

    /** Запам'ятована відповідь або null: питати. */
    public static Boolean answer(Instance instance) {
        File dir = instance == null ? null : instance.getContentDir();
        File f = dir == null ? null : new File(dir, ANSWER);
        if (f == null || !f.isFile()) return null;
        try {
            String s = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
            return s.equals("yes") ? Boolean.TRUE : s.equals("no") ? Boolean.FALSE : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** {@code null}: забути, і лаунчер питатиме знову. */
    public static void answer(Instance instance, Boolean open) {
        File dir = instance == null ? null : instance.getContentDir();
        if (dir == null) return;
        File f = new File(dir, ANSWER);
        try {
            if (open == null) {
                Files.deleteIfExists(f.toPath());
                return;
            }
            Files.createDirectories(f.getParentFile().toPath());
            Files.write(f.toPath(), (open ? "yes" : "no").getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            log.log(Level.INFO, "Friend play: the answer was not saved, will ask again", e);
        }
    }

    /** 28.12.2026: чити у світі, який відкриває лаунчер. Файл є: дозволено. */
    static final String CHEATS = ".gummer/friend-cheats.txt";
    private static final Pattern MENU = Pattern.compile("(\\d+)\\.(\\d+).*");

    /**
     * Чи питати про чити. До 26.1 гра дає їх увімкнути лише в «Відкрити для LAN», а відкритий світ відкрити вдруге не дає
     * (FlyAJok у чаті: «мені не дозволяє це зробити, тому що сервер відкривається ще до того»). З 26.2 те саме меню
     * міняє налаштування і відкритого світу.
     */
    public static boolean asksCheats(String game) {
        if (!fits(game)) return false;
        Matcher m = MENU.matcher(game);
        if (!m.matches()) return false; // знімки
        int year = Integer.parseInt(m.group(1));
        return year == 1 || year == 26 && Integer.parseInt(m.group(2)) < 2;
    }

    public static boolean asksCheats(Instance instance) {
        try {
            return instance != null && asksCheats(ModrinthBrowse.gameVersionOf(instance));
        } catch (RuntimeException e) {
            return false;
        }
    }

    public static boolean cheats(Instance instance) {
        File dir = instance == null ? null : instance.getContentDir();
        return dir != null && new File(dir, CHEATS).isFile();
    }

    public static void cheats(Instance instance, boolean on) {
        File dir = instance == null ? null : instance.getContentDir();
        if (dir == null || on == cheats(instance)) return;
        File f = new File(dir, CHEATS);
        try {
            if (on) {
                Files.createDirectories(f.getParentFile().toPath());
                Files.write(f.toPath(), new byte[]{'1'});
            } else {
                Files.delete(f.toPath());
            }
        } catch (IOException e) {
            log.log(Level.INFO, "Friend play: the cheats choice was not saved", e);
        }
    }

    /** true: позначка була, і її прибрано. */
    public static boolean unmark(Instance instance) {
        answer(instance, null);
        File f = marker(instance);
        return f != null && f.isFile() && f.delete();
    }

    // ------------------------------------------------------------------ запуск гри

    /**
     * Прапорці для гри, з якими агент зможе запустити тунель; порожньо, якщо він цій грі не потрібен чи не підготувався.
     * Мод для гри через інтернет, який уже є у збірці, дає адресу сам ({@link #modGives}); тунель тоді напоготові: з 31.12.2026
     * агент відкриває його, якщо мод адреси не дав або за нею нікого не пускає.
     *
     * @param internet адреса потрібна цьому запуску (інакше лише про запас, і Java заради неї не завантажуємо)
     */
    static List<String> flags(File baseDir, Instance instance, boolean internet) {
        ARMED.put(instance.getName(), false);
        if (internet) {
            try {
                FriendPlay.replaceDirect(instance, null); // 28.12.2026 (тікет #724)
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                log.log(Level.WARNING, "e4all was not replaced", e);
            }
        }
        List<String> f = tunnel(baseDir, instance, internet);
        if (f.isEmpty() && netModFree(instance)) NEAR_ONLY.add(instance.getName());
        else NEAR_ONLY.remove(instance.getName());
        return f;
    }

    /** Адресу має дати мод збірки: він є, а його ретранслятор зараз працює ({@link RelayHealth}). Мережа, не з потоку інтерфейсу. */
    static boolean modGives(Instance instance) {
        try {
            return FriendPlay.netModIn(instance) != null && !RelayHealth.e4mcDown();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean netModFree(Instance instance) {
        try {
            return FriendPlay.netModIn(instance) == null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Гру запущено без тунелю (немає Java для нього чи версія гри надто стара): друг зайде лише з цієї самої мережі. */
    public static boolean nearOnly(Instance instance) {
        return instance != null && NEAR_ONLY.contains(instance.getName());
    }

    private static List<String> tunnel(File baseDir, Instance instance, boolean internet) {
        try {
            if (!fits(instance)) return Collections.emptyList();
            File jar = LanAgent.ensure(baseDir, RESOURCE, "gummer-friend-tunnel-");
            if (jar == null) return Collections.emptyList();
            List<String> out = new ArrayList<String>();
            out.add("-Dgummer.lan.tunnel=" + jar.getAbsolutePath());
            String brokers = com.gummer.launcher.manage.ModSets.relays();
            if (!brokers.isEmpty()) out.add("-Dgummer.lan.broker=" + brokers);
            if (gameJavaOld(instance)) {
                File java = javaFor(baseDir);
                if (java == null && internet && prepareJava(instance)) java = javaFor(baseDir);
                if (java == null) {
                    log.info("No Java " + MIN_JAVA + "+ for the friend play tunnel, " + instance.getName() + " will open for LAN only");
                    return Collections.emptyList();
                }
                out.add("-Dgummer.lan.java=" + java.getAbsolutePath());
            }
            return out;
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "The friend play tunnel is not ready", e);
            return Collections.emptyList();
        }
    }

    static void armed(Instance instance, boolean listens) {
        ARMED.put(instance.getName(), listens);
    }

    /**
     * Запущена гра цієї збірки може дістати адресу в інтернеті посеред гри. Лаунчер відкрили знову, поки гра йде: про її
     * запуск нічого не відомо, відповідає налаштування збірки. Читає диск.
     */
    public static boolean armed(Instance instance) {
        if (instance == null) return false;
        Boolean known = ARMED.get(instance.getName());
        return known != null ? known : fits(instance) && configured(instance);
    }

    /** Гра отримає адресу без вікна «Граємо з другом» (мод писав її в чат): її показує сповіщення лаунчера. */
    public static volatile java.util.function.Consumer<Instance> onHosting;

    static void hosting(Instance instance) {
        java.util.function.Consumer<Instance> c = onHosting;
        if (c == null) return;
        try {
            c.accept(instance);
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Address notification", e);
        }
    }

    // ------------------------------------------------------------------ Java для тунелю

    /** Java гри старша за 11 (Minecraft до 1.16.5): тунелю потрібна інша. */
    static boolean gameJavaOld(Instance instance) {
        String c = instance.getJavaRuntime();
        Matcher m = Pattern.compile("(\\d+).*").matcher(c == null ? "" : c);
        return !m.matches() || Integer.parseInt(m.group(1)) < MIN_JAVA;
    }

    private static File javaFor(File baseDir) {
        String os = os();
        if (os == null) return null;
        for (int v : JAVAS) {
            for (File root : JavaPlace.allRoots(baseDir)) {
                File dir = new File(root, v + "/" + os);
                if (BundledJava.usable(dir)) return executable(dir);
            }
        }
        // Java самого лаунчера, якщо вона новіша за 8
        String spec = System.getProperty("java.specification.version", "1.8");
        File own = new File(System.getProperty("java.home", ""));
        return !spec.startsWith("1.") && BundledJava.usable(own) ? executable(own) : null;
    }

    /** Назва системи в теках Java, null: невідома. */
    private static String os() {
        try {
            return Environment.getInstance().getMojangOs();
        } catch (Exception e) {
            return null;
        }
    }

    private static File executable(File dir) {
        // javaw: java.exe з гри без консолі відкрив би чорне вікно
        for (String n : new String[]{"bin/javaw.exe", "bin/java.exe"}) if (new File(dir, n).isFile()) return new File(dir, n);
        return new File(dir, "bin/java");
    }

    /** Є на чому запустити тунель, без завантажень. */
    public static boolean javaReady(Instance instance) {
        if (!gameJavaOld(instance)) return true;
        Launcher launcher = CurseBrowse.shared();
        return launcher != null && javaFor(launcher.getBaseDir()) != null;
    }

    /** Чи буде на чому запустити тунель; за потреби завантажує Java 17 нашого CDN. Мережа, не з потоку інтерфейсу. */
    public static boolean prepareJava(Instance instance) {
        if (!gameJavaOld(instance)) return true;
        Launcher launcher = CurseBrowse.shared();
        if (launcher == null) return false;
        if (javaFor(launcher.getBaseDir()) != null) return true;
        String os = os();
        if (os == null) return false;
        try {
            JavaUpdates.update(launcher, String.valueOf(JAVAS[0]), os, p -> { });
        } catch (Exception e) {
            log.log(Level.WARNING, "Could not download Java for the friend play tunnel, trying Mojang", e);
            try {
                JavaUpdates.java17FromMojang(launcher, os, p -> { });
            } catch (Exception x) {
                log.log(Level.WARNING, "No Java for the friend play tunnel at Mojang either", x);
            }
        }
        return javaFor(launcher.getBaseDir()) != null;
    }

    /** Мод збірки, що несе в собі весь e4mc (Luna в Otherworld, 05.12.2026, тікет #250), або null. Лише схожі за назвою. */
    public static File carriesE4mc(Instance instance) {
        File[] jars = InstanceMods.modsDir(instance).listFiles((d, n) -> n.toLowerCase(java.util.Locale.ROOT).matches(".*luna.*[.]jar"));
        if (jars == null) return null;
        for (File j : jars) {
            try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(j)) {
                if (z.getEntry("link/e4mc/E4mcClient.class") != null) return j;
            } catch (IOException e) {
                // не читається: не наш випадок
            }
        }
        return null;
    }
}
