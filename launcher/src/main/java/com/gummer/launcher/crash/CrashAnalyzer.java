/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.crash;

import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Розбір вильоту гри (з 1.32): після завершення гри з помилкою лаунчер дивиться у свіжий звіт про збій
 * ({@code crash-reports}), {@code hs_err_pid*.log} JVM, {@code logs/latest.log} і вивід консолі, шукає відомі причини
 * і каже гравцю людською мовою, що сталось і що зробити. Невідома причина: загальна порада і підтримка.
 */
public final class CrashAnalyzer {

    /** Що робити: від цього залежить головна кнопка вікна вильоту. */
    public enum Action {
        /** Відкрити налаштування паку (пам'ять). */
        MEMORY,
        /** Перевстановити пак (зіпсовані або зайві файли, моди). */
        REINSTALL,
        /** 04.12.2026: мод зібрано під новішу Java: збірка запускатиметься на ній ({@link Diagnosis#detail} номер Java). */
        NEWER_JAVA,
        /** Оновити драйвер відеокарти: відкрити інструкцію. */
        DRIVERS,
        /** 17.11.2026: вимкнути мод, який звалив гру ({@link Diagnosis#modFile}). */
        DISABLE_MOD,
        /**
         * 09.12.2026 (тікети #321, #322): мод потребує іншого мода, а гравець його вимкнув (Iris без Sodium): увімкнути
         * {@link Diagnosis#depFile} назад.
         */
        ENABLE_MOD,
        /** 19.11.2026: скинути пошкоджений конфіг мода ({@link Diagnosis#configFile}). */
        RESET_CONFIG,
        /** 19.11.2026: прибрати параметр Java, якого Java не знає ({@link Diagnosis#detail}). */
        JVM_ARG,
        /** 20.11.2026: перейти на безпечну теку даних ({@link com.gummer.launcher.util.DataDirCheck#offerMove}). */
        MOVE_DATA_DIR,
        /** 25.11.2026: вимкнути ранній екран завантаження Forge ({@code earlyWindowControl} у {@link Diagnosis#configFile}). */
        EARLY_WINDOW,
        /** 25.11.2026: відкрити «Захист від програм-вимагачів» у «Безпеці Windows» (Windows не дає писати в теку гри). */
        WINDOWS_PROTECTION,
        /**
         * 25.11.2026 (тікет #122): моди вимагають новіший завантажувач, ніж стоїть у збірці: підняти його до
         * {@link Diagnosis#loaderNeed} ({@link com.gummer.launcher.manage.LoaderVersion#raise}).
         */
        UPDATE_LOADER,
        /**
         * 27.11.2026 (тікет #139): мод A не вставився в інший мод B ({@code modBreaksMod}): поставити стабільну чи
         * попередню версію B ({@link com.gummer.launcher.manage.ModSwap}), запасний варіант вимкнути A із залежними.
         */
        FIX_OTHER_MOD,
        /** 29.11.2026 (тікети #164-#166): мало місця на диску: вікно «Звільнити місце» ({@link DiskCheck#showCleanup}). */
        FREE_DISK,
        /** 29.11.2026 (тікети #164-#166): порожні конфіги модів: докачати з модпака чи прибрати ({@link ConfigRepair#repair}). */
        REPAIR_CONFIG,
        /**
         * 06.12.2026 (тікети #260, #262, #263): драйвер відеокарти впав, коли шейдери (Iris, Oculus, OptiFine) збирали свої
         * програми: вимкнути шейдери в конфігу збірки ({@link Diagnosis#shaderConfig}).
         */
        DISABLE_SHADERS,
        /**
         * 06.12.2026 (тікет #270): «mipLevels must be at most N»: зменшити «Рівні MIP-текстур» у {@code options.txt}
         * до {@link Diagnosis#mipMax}.
         */
        LOWER_MIPMAP,
        /** 16.12.2026 (тікет #453): видалити мод «Vanilla (Rust)», з яким Horizon не запускається ({@link Diagnosis#detail} його id). */
        REMOVE_HORIZON_MOD,
        /**
         * 07.12.2026 (тікет #284): гра 26.x впала у Vulkan (експериментальний у 26.x): «Графічний API» на OpenGL
         * ({@code preferredGraphicsBackend:"opengl"} у {@code options.txt}).
         */
        USE_OPENGL,
        /**
         * 11.12.2026 (тікети #347, #348, #352): Fabric не прочитав свій кеш модів ({@code .fabric/processedMods}, файл
         * недописаний, часто на майже повному диску): прибрати теку {@code .fabric} збірки, Fabric збере її наново.
         */
        CLEAR_FABRIC_CACHE,
        /**
         * 17.12.2026 (тікет #472): Horizon не прочитав junction («os error 448»): лаунчер відкрито з захистом встановлювача.
         * Відкрити лаунчер заново через Провідник ({@link com.gummer.launcher.util.RedirectGuard#reopenNow}), як з ярлика.
         */
        REOPEN_LAUNCHER,
        /** 11.12.2026 (тікет #327): стара Intel HD падає без VBO: {@code useVbo:true} в {@code options.txt} (з копією файлу). */
        USE_VBO,
        /**
         * 14.12.2026 (тікет #413): гра з «Одразу на сервер» зайшла на сервер раніше, ніж завантажила текстури (до 1.20,
         * {@code --server}): зняти галочку «Одразу на сервер» ({@link com.gummer.launcher.prefs.LauncherPrefs#QUICK_JOIN}).
         */
        NO_QUICK_JOIN,
        /** Без особливої дії: лише підтримка. */
        NONE
    }

    /** Результат розбору: ключі текстів у lang (crash.&lt;key&gt;.title / .advice) і дія. */
    public static final class Diagnosis {
        public final String key;
        public final Action action;
        /** Деталь для тексту (ім'я мода, файл), або null. */
        public final String detail;
        /** Файл, з якого взято причину (звіт про збій), або null. */
        public final File source;
        /** 17.11.2026: увімкнений мод, який можна вимкнути кнопкою (для {@link Action#DISABLE_MOD}), або null. */
        public final File modFile;
        /** 18.11.2026: назва мода для кнопки «Вимкнути», якщо деталь довша (missingDep: «мод → залежність»). */
        public final String modName;
        /** 18.11.2026: id залежності, якої бракує чи яка застара (missingDep, depTooOld), або null. */
        public String depId;
        /** 18.11.2026: jar цієї залежності в збірці (depTooOld: його кнопка «Оновити»), або null. */
        public File depFile;
        /** 19.11.2026: пошкоджений файл конфігу (brokenConfig), або null: тоді лише порада. */
        public File configFile;
        /** 25.11.2026: увімкнені моди, що з'явились після останньої вдалої гри ({@link RecentMods}), для порад без винного. */
        public java.util.List<com.gummer.launcher.manage.InstanceMods.Mod> recentMods = java.util.Collections.emptyList();
        /** 25.11.2026: modClassMissing: клас, якого бракує, шляхом у jar ({@code a/b/C.class}), для перевірки після оновлення. */
        public String missingClass;
        /**
         * 25.11.2026: modClassMissing: залежність входить у модпак GummerCraft (позначка «з модпаку»). Її версію лаунчер не
         * міняє (оновлення модпака повернуло б стару): лише порада, винний мод вимкнути.
         */
        public boolean depLocked;
        /** 28.12.2026: modClassMissing: другого мода у збірці немає зовсім, тож це не «версії не підходять», а «бракує мода». */
        public boolean depAbsent;
        /** 25.11.2026: loaderTooOld: завантажувач (fabric, quilt, forge, neoforge) і версія, якої досить усім модам. */
        public String loader;
        public String loaderNeed;
        /** 27.11.2026: modBreaksMod: назва і версія мода B, в який не вставився мод A ({@link #depFile}). */
        public String depName;
        public String depVersion;
        /** 21.12.2026 (тікет #567): depTooNew: яка версія залежності підходить моду («3.2.2+1.20.1» чи «[2.1,2.2)»). */
        public String depNeed;
        /** 27.11.2026: modBreaksMod: B стоїть бетою чи альфою, тож кнопка «Поставити стабільну», інакше «попередню». */
        public boolean depPrerelease;
        /**
         * 03.12.2026 (тікет #200): modBreaksMod: новіша версія мода A на Modrinth під цю збірку, або null. Тоді головна дія
         * «Оновити A» ({@link #lookForUpdate}): старий A найчастіше не знає нової версії B (Fancy World Animations 1.3.1
         * з жовтня і EntityCulling 1.12.2 з листопада, для 26.3 вже є fwa 1.3.12).
         */
        public String modUpdate;
        /** 27.11.2026: modSuspect: для якої версії гри зроблено мод (з його версії, «+mc26.2») і на якій збірка. */
        public String modFor;
        public String gameVersion;
        /** 29.11.2026: disk: вільно на диску збірки (байти, -1 невідомо) і корінь диска. */
        public long freeBytes = -1;
        public String drive;
        /** 29.11.2026: blankConfig і disk: порожні конфіги модів (шляхи від теки гри). */
        public java.util.List<String> blankConfigs = java.util.Collections.emptyList();
        /** 05.12.2026: memoryCommit, грі дано понад 40% оперативної: порада зменшити пам'ять гри (#216, #217: 4 ГБ з 8). */
        public boolean heapHigh;
        /** 05.12.2026 (тікет #240): memoryCommit, файл підкачки Windows вимкнено (TotalPageFile дорівнює оперативній). */
        public boolean pageFileOff;
        /**
         * 30.11.2026 (тікет #171): driver: Java впала в коді OpenGL під час гри (кадр {@code org.lwjgl.opengl} у
         * hs_err), тож порада ширша: чисте встановлення драйвера, Threaded optimization, віртуальні монітори.
         */
        public boolean glCrash;
        /**
         * 05.12.2026 (тікети #234, #241): driver у ig6icd / ig7icd (Intel HD 2000-4000, 2011-2012 роки). Intel більше не
         * випускає для них драйверів, гравець уже на останньому (10.18.10.5161), тож порада «онови драйвер» марна:
         * VBO, менша дальність, без віртуальних моніторів.
         */
        public boolean oldIntel;
        /** 05.12.2026 (тікет #256): зависання (loadHang, playHang), а тека даних в OneDrive: кнопка «Перенести гру». */
        public boolean oneDrive;
        /** 07.12.2026 (тікет #300): loadHang: вікно гри закрив сам гравець, поки вона вантажилась. */
        public boolean closed;
        /** 22.12.2026 (тікет #579): loadHang, playHang: грі вже дано майже половину пам'яті ПК, «дай більше» лише зашкодить. */
        public boolean memoryFull;
        /** 07.12.2026 (тікет #294): accessDenied, а «Контрольований доступ до папок» вимкнено. */
        public boolean cfaOff;
        /** 26.12.2026 (тікети #666, #684): accessDenied, а файл тримає ще одна копія цієї збірки. */
        public boolean otherCopy;
        /**
         * 06.12.2026 (тікети #260, #262, #263): driver, а в Java-кадрах hs_err код шейдерів (Iris, Oculus, OptiFine Shaders):
         * драйвер упав, коли шейдерпак збирав свої програми.
         */
        public boolean shaderCrash;
        /** 06.12.2026: увімкнений шейдерпак збірки (назва файлу), або null. */
        public String shaderPack;
        /** 06.12.2026: конфіг, де шейдери ввімкнено ({@code config/iris.properties}, {@code oculus.properties}, {@code optionsshaders.txt}). */
        public File shaderConfig;
        /**
         * 06.12.2026 (тікет #270): mipLevels: скільки рівнів MIP-текстур найбільше витримує найменша анімована текстура
         * (на один менше, ніж просила гра), і чи прийшла вона з ресурс-пака сервера ({@code server/} у списку паків).
         */
        public int mipMax = -1;
        public boolean serverPack;
        /**
         * 30.11.2026 (тікет #142): worldDataMissing: мод, на який посилаються дані збірки ({@link #modName}), у збірці
         * все ж є (тоді не та його версія), і назва набору даних ({@link #depName}, наприклад «KubeJS Resource Pack»).
         */
        public boolean modPresent;
        /** 04.12.2026 (тікет #210): встановлена і потрібна версії драйвера відеокарти (driverTooOld). */
        public String driverHave;
        public String driverNeed;
        /** 04.12.2026 (тікети #209, #226): пара без «from mod» (Forge): конфіг міксинів мода A і клас мода B, куди він не вставився. */
        public String mixinConfig;
        public String mixinTarget;
        /** 11.12.2026 (тікет #330): Intel HD Graphics 2000 чи 3000 (Sandy Bridge): нові версії гри на ній не підуть. */
        public boolean sandyBridge;
        /** 22.12.2026 (тікет #592): разом з {@link #noGl}: єдина відеокарта ПК «Intel HD Graphics» без номера моделі. */
        public boolean bareIntel;
        /**
         * 14.12.2026 (тікет #409): driver: Windows не дала грі OpenGL зовсім («WGL: The driver does not appear to support
         * OpenGL»), хоча відеокарта не стара: драйвер зламаний чи чекає перезавантаження. Порада почати з нього.
         */
        public boolean noGl;
        /**
         * 23.12.2026 (тікет #618, RX 580, Fabric 26.4): разом з {@link #noGl}: у збірці «Графічний API» = OpenGL (його вмикає
         * і наша кнопка {@link Action#USE_OPENGL} після вильоту на Vulkan), тож на Vulkan гра навіть не пробує перейти.
         */
        public boolean glForced;
        /**
         * 18.12.2026 (тікет #478): driver: драйвер не вміє OpenGL 3.2 («WGL_ARB_create_context_profile is unavailable»), а
         * гра 1.17 і новіша без нього не створить вікна. Найчастіше це вбудована Intel 2010-2011 років без нових драйверів.
         */
        public boolean noGl32;
        /** 24.12.2026 (тікет #627): driver: код виходу 1114, бібліотека драйвера не змогла ініціалізуватись. */
        public boolean dllInit;
        /** 19.12.2026 (тікет #513): driver: для цієї NVIDIA драйвер уже останній ({@link #LAST_NVIDIA}), оновлювати нема куди. */
        public boolean lastDriver;
        /** 11.12.2026 (тікет #329): моди, які вимкнути разом ({@link Action#DISABLE_MOD}): мод з набору і його залежні. */
        public java.util.List<File> modFiles = java.util.Collections.emptyList();

        Diagnosis(String key, Action action, String detail, File source) {
            this(key, action, detail, source, null);
        }

        Diagnosis(String key, Action action, String detail, File source, File modFile) {
            this(key, action, detail, source, modFile, detail);
        }

        Diagnosis(String key, Action action, String detail, File source, File modFile, String modName) {
            this.modName = modName;
            this.key = key;
            this.action = action;
            this.detail = detail;
            this.source = source;
            this.modFile = modFile;
        }
    }

    private static final int TAIL = 512 * 1024;
    /**
     * 19.12.2026 (тікети #448, #503, #513, GeForce 920M): ноутбучні Kepler NVIDIA перестала підтримувати у квітні 2019, і
     * 425.31 для них останній. Гравець двічі оновлював драйвер за нашою порадою, а гра далі закривалась. Лише разом з
     * назвою такої відеокарти: для новішої 425.31 просто старий.
     */
    private static final Pattern LAST_NVIDIA = Pattern.compile("drivers: \\S+ NVIDIA 425\\.31");
    private static final Pattern KEPLER_MOBILE = Pattern.compile(
            "GeForce (?:910M|920M|GT 6[45]\\dM|GTX 6[678]\\dM|GT 7[2-5]\\dM|GTX 7[678]\\dM|GTX 8[78]0M)");

    static boolean lastDriver(String t) {
        return LAST_NVIDIA.matcher(t).find() && KEPLER_MOBILE.matcher(t).find();
    }
    /** 13.12.2026 (тікети #396, #397): «Description: Mod 'sodium_extra' failed while registering config options». */
    /** 13.12.2026 (тікет #394): «FindException: Module A not found, required by B». */
    private static final Pattern MODULE_NOT_FOUND = Pattern.compile("FindException: Module ([A-Za-z0-9_.]+) not found, required by ([A-Za-z0-9_.]+)");
    private static final Pattern DESCRIPTION_MOD_FAILED = Pattern.compile("(?m)^Description: Mod '([a-z0-9_\\-]+)' failed");
    /**
     * «has been compiled by a more recent version of the Java Runtime (class file version 65.0)», старіша Java:
     * «Unsupported major.minor version 52.0». «class file versions up to» (множина) сюди не потрапляє.
     */
    private static final Pattern CLASS_VERSION = Pattern.compile("(?:class file version|major\\.minor version) (\\d{2})");
    /** «...only recognizes class file versions up to 61.0». */
    private static final Pattern CLASS_VERSION_HAVE = Pattern.compile("recognizes class file versions up to (\\d{2})");
    /** Клас, який не прочитався: «de/miraculixx/veinminer/Veinminer has been compiled by». */
    private static final Pattern CLASS_NAME = Pattern.compile("([\\w/$]+) has been compiled by a more recent version");
    /**
     * Драйвери відеокарт AMD, NVIDIA, Intel у стеку вильоту JVM: лише як кадр стеку ({@code [atio6axx.dll+0x192b60]}).
     * 25.11.2026 (тікет #113): без «+0x» шаблон ловив звичайний рядок Minecraft 1.21 «Found graphics adapter: ...
     * openglIcdFilePath='...\nvoglv64.dll'», який є в кожному лозі, і будь-який виліт на новій версії ставав «драйвером».
     */
    private static final Pattern DRIVER_DLL = Pattern.compile(
            "(atio6axx|atioglxx|nvoglv64|nvoglv32|ig[0-9a-z]+icd(64|32)|igxelpicd64)\\.dll\\+0x", Pattern.CASE_INSENSITIVE);
    /**
     * 25.11.2026 (тікети #111, #113): Windows не дає грі писати у свою теку («Контрольований доступ до папок» чи
     * антивірус). Шлях до кінця рядка або до « (Access is denied)», у ньому бувають пробіли.
     */
    private static final Pattern ACCESS_DENIED = Pattern.compile(
            "AccessDeniedException: ([A-Za-z]:\\\\[^\\r\\n]+?|/[^\\r\\n]+?)\\s*$"
                    + "|FileNotFoundException: ([^\\r\\n]+?) \\((?:Access is denied|Відмовлено в доступі|Отказано в доступе)\\)",
            Pattern.MULTILINE);

    /**
     * 26.12.2026 (тікет #689): 0x80000100, код Wine «викликано функцію Windows, якої у Wine немає» (EXCEPTION_WINE_STUB).
     * На справжній Windows його не буває.
     */
    static final int WINE_STUB = 0x80000100;

    /** 26.12.2026 (тікет #688): Rust не отримав від системи оперативної пам'яті і зупинив гру. */
    private static final Pattern RUST_NO_MEMORY = Pattern.compile("memory allocation of \\d+ bytes failed");

    static boolean horizonMemory(String console) {
        return console != null && RUST_NO_MEMORY.matcher(console).find();
    }

    /** Текст помилки Windows іде мовою системи, тому впізнаємо номер: 5 «відмовлено в доступі», 32 «файл зайнято». */
    private static final Pattern OS_DENIED = Pattern.compile("\\(os error (?:5|32)\\)");
    private static final Pattern HORIZON_DENIED_LINE = Pattern.compile("Horizon: .*\\(os error (?:5|32)\\)\\s*$");

    /**
     * 26.12.2026 («Обговорення», тема 9, JudeLov): Horizon закрився, бо Windows не дала доступу до файлу. До якого, звіт
     * не каже. Лише коли гра впала саме на цьому: у звіті це причина, а без звіту останній рядок гри. Сама помилка в
     * лозі буває і без вильоту.
     */
    static boolean horizonDenied(String console, File report) {
        if (report != null && report.isFile()) {
            String t = head(report, 20000);
            int fatal = t == null ? -1 : t.indexOf("Description: Fatal error");
            int details = fatal < 0 ? -1 : t.indexOf("A detailed walkthrough", fatal);
            return details > 0 && OS_DENIED.matcher(t.substring(fatal, details)).find();
        }
        if (console == null) return false;
        String last = "";
        for (String line : console.split("\\R")) {
            if (!line.trim().isEmpty() && !line.contains("crash report saved to")) last = line;
        }
        return HORIZON_DENIED_LINE.matcher(last).find();
    }

    private CrashAnalyzer() {
    }

    /**
     * @param instance пак, що впав
     * @param startedAt коли гру запущено (свіжіші файли належать цьому запуску)
     * @param console вивід консолі гри (може бути порожнім)
     * @param exitCode код виходу процесу
     */
    public static Diagnosis analyze(Instance instance, long startedAt, String console, int exitCode) {
        // 14.12.2026, «Vanilla (Rust)»: Horizon не Java, розбір модів і логів Java йому не підходить. Свої коди виходу
        // (docs/api/launch-reference.md): 1 помилка (звіт у «crash report saved to»), 2 лаунчер дав опцію, якої збірка
        // не знає, 101 паніка Rust
        if (instance.isHorizon()) {
            File report = null;
            if (console != null) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("Horizon: crash report saved to (.+)").matcher(console);
                while (m.find()) report = new File(m.group(1).trim());
            }
            if (untrustedMount(console)) return new Diagnosis("horizonMount", Action.REOPEN_LAUNCHER, null, report != null && report.isFile() ? report : null);
            // 21.12.2026 (тікет #564): ресурсам Horizon бракує файлу, хоча перевірка лаунчера казала «повні»
            String prepText = (console != null ? console : "") + (report != null && report.isFile() ? head(report, 20000) : "");
            if (prepText.contains("Prepare resources with the launcher") && com.gummer.launcher.horizon.Horizon.requestReprepare(instance)) {
                return new Diagnosis("horizonPrepared", Action.NONE, null, report != null && report.isFile() ? report : null);
            }
            Diagnosis refused = horizonRefused(console, com.gummer.launcher.horizon.HorizonMods.installed(instance.getContentDir()));
            if (refused != null) return refused;
            Diagnosis data = horizonModData(console, report, com.gummer.launcher.horizon.HorizonMods.installed(instance.getContentDir()));
            if (data != null) return data;
            if (exitCode == WINE_STUB) return new Diagnosis("horizonWine", Action.NONE, null, report != null && report.isFile() ? report : null);
            if (horizonMemory(console)) return new Diagnosis("horizonMemory", Action.NONE, null, report != null && report.isFile() ? report : null);
            if (horizonGlHang(console) || horizonGlCrash(console, report) || horizonGlDriver(console, exitCode) || horizonGlPanic(console)) return new Diagnosis("horizonGl", Action.NONE, null, report != null && report.isFile() ? report : null);
            boolean vram = console != null && console.contains("Horizon: video memory is full"); // 20.12.2026 (тікет #556, 4 ГБ)
            if (horizonDeviceLost(console) || horizonGpuStuck(console)) return new Diagnosis(vram ? "horizonVram" : "horizonLost", vram ? Action.NONE : Action.DRIVERS, null, report != null && report.isFile() ? report : null);
            if (horizonNoAnswer(console)) return new Diagnosis("horizonDriver", Action.DRIVERS, null, report != null && report.isFile() ? report : null);
            if (horizonDenied(console, report)) {
                return new Diagnosis("horizonDenied", Boolean.TRUE.equals(com.gummer.launcher.util.WindowsSecurityInfo.cfaEnabled())
                        ? Action.WINDOWS_PROTECTION : Action.NONE, null, report != null && report.isFile() ? report : null);
            }
            // 15.12.2026 (тікет #436): не виліт, а зависання (після переходу на весь екран), Windows закрила вікно
            if (exitCode == KILLED_HUNG && report == null) return new Diagnosis("horizonHang", Action.NONE, null, null);
            String why = exitCode == 2 ? "2 (option)" : exitCode == 101 ? "101 (panic)" : String.valueOf(exitCode);
            return new Diagnosis("horizon", Action.NONE, why, report != null && report.isFile() ? report : null);
        }
        File dir = instance.getContentDir();
        File crash = newestCrash(dir, startedAt, false);
        File hsErr = newest(dir, "hs_err_pid", ".log", startedAt);
        File latest = new File(dir, "logs/latest.log");

        // 07.12.2026 (тікет #300): єдиний звіт про збій цього запуску гра написала, бо гравець закрив вікно хрестиком, а вона
        // за 15 с не закрилась. Стек там це чим гра була зайнята (шейдери Iris), а не винний мод
        File closed = crash == null && hsErr == null ? newestCrash(dir, startedAt, true) : null;
        if (closed != null) {
            Diagnosis left = exitHang(null, console, latest.isFile() && latest.lastModified() >= startedAt - 5000 ? tail(latest) : null, exitCode, closed);
            if (left != null) return left;
            left = closedHang(instance, closed);
            Diagnosis space = lowDisk(instance, left, closed);
            return space != null ? space : left;
        }

        StringBuilder text = new StringBuilder();
        if (crash != null) text.append(tail(crash)).append('\n');
        if (hsErr != null) text.append(tail(hsErr)).append('\n');
        if (latest.isFile() && latest.lastModified() >= startedAt - 5000) text.append(tail(latest)).append('\n');
        if (console != null) text.append(console.length() > TAIL ? console.substring(console.length() - TAIL) : console);
        String t = text.toString();
        File source = crash != null ? crash : hsErr;

        // 24.12.2026 (тікет #626): світ не завантажився через помилку мода, гра показувала завантаження без кінця
        if (crash == null && hsErr == null) {
            Diagnosis stuck = worldStuck(instance, t, source);
            if (stuck != null) return stuck;
        }
        // 26.12.2026 (тікет #701): e4mc і Krypton не впускають у власний світ, а далі гра зависає чи падає на другій спробі
        Diagnosis login = hsErr != null ? null : loginClash(instance, t, crash != null ? tail(crash) : null, source);
        if (login != null) return login;
        // 04.12.2026 (тікети #204, #205): гра зависла під час виходу, а світ уже збережено. Це не виліт: вікно без
        // «напиши в підтримку», у статистиці помічника окремий вид exitHang
        Diagnosis hang = exitHang(crash != null ? tail(crash) : null, console, latest.isFile() && latest.lastModified() >= startedAt - 5000 ? tail(latest) : null, exitCode, source);
        if (hang != null) return hang;
        hang = exitCrash(crash != null, hsErr != null ? head(hsErr, 65536) : null, latest.isFile() && latest.lastModified() >= startedAt - 5000 ? tail(latest) : null, console, source);
        if (hang != null) {
            // гравцю кнопка «Оновити Ixeris»: у 4.7.0 автор виправив саме такі падіння
            if (hang.detail != null) for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!m.enabled || m.locked || !com.gummer.launcher.manage.ModInfo.of(m.file).provides.contains("ixeris")) continue;
                Diagnosis named = new Diagnosis("exitCrash", Action.NONE, hang.detail, hang.source, m.file, hang.detail);
                return named;
            }
            return hang;
        }
        // 05.12.2026 (тікет #256): Windows закрила гру, що не відповідала (код 0xCFFFFFFF), без звіту про збій і hs_err.
        // Це зависання, а не виліт: у логах до моменту закриття звичайні WARN, і раніше було «не вдалося визначити»
        Diagnosis frozen = freezeHang(instance, latest.isFile() && latest.lastModified() >= startedAt - 5000 ? tail(latest) : null,
                console, exitCode, crash, hsErr, source,
                latest.isFile() && latest.lastModified() >= startedAt - 5000 && sawWorld(latest));
        if (frozen != null) {
            Diagnosis space = lowDisk(instance, frozen, source);
            return space != null ? space : frozen;
        }

        // 19.11.2026: старий Minecraft і кирилиця в шляху: першим, бо такий виліт інакше схожий на пошкоджені файли
        Diagnosis path = oldGamePath(instance, t, source);
        if (path != null) return path;
        // 06.12.2026: «;» чи «!» у шляху до гри: Java не стартує взагалі (або гра не знаходить своїх файлів), будь-яка
        // інша причина з такої теки лише наслідок
        path = badCharPath(instance, source);
        if (path != null) return path;
        // 30.11.2026 (тікет #142): текст самого звіту про збій окремо: помилки, яких у ньому немає, гра пережила
        String crashText = crash != null ? tail(crash) : null;
        // 11.12.2026 (тікет #338): Windows («Інтелектуальне керування застосунками») не дала моду завантажити його dll
        Diagnosis blocked = appControl(instance, t, crashText, source);
        if (blocked != null) return blocked;
        // 11.12.2026 (тікет #328): мод звернувся до гри, якої в цій версії немає (AppleSkin для 1.21.3 у грі 1.21.1)
        Diagnosis wrongGame = gameMemberMissing(instance, crashText, source);
        if (wrongGame != null) return withRecent(instance, wrongGame);
        // 30.12.2026 (тікет #769): у моді зламаний файл даних, і гра падає на створенні світу
        Diagnosis badData = modBadData(instance, t, crashText, source);
        if (badData != null) return withRecent(instance, badData);
        // 15.12.2026 (тікет #418): мод для новішої гри у збірці 1.12.2
        Diagnosis newMixin = mixinJavaLevel(instance, t, source);
        if (newMixin != null) return withRecent(instance, newMixin);
        // 25.12.2026 (тікет #680): мод назвав файл міксинів, якого в ньому немає
        Diagnosis lostMixin = mixinConfigLost(instance, t, source);
        if (lostMixin != null) return withRecent(instance, lostMixin);
        // 15.12.2026 (тікет #442): мод 1.12.2 хоче Mixin, а MixinBooter немає чи його вимкнено
        Diagnosis noMixin = mixinTweakerMissing(instance, t, source);
        if (noMixin != null) return noMixin;
        // 14.12.2026 (тікет #413): «Одразу на сервер» до 1.20 (--server) підключає гру паралельно з завантаженням
        // ресурсів; на слабкому ПК вхід у світ приходить раніше за текстури, і падає вже сам вхід (Sodium FluidRenderer).
        // Першим, бо далі в лозі десятки NPE, і будь-яке інше правило взяло б наслідок за причину
        Diagnosis tooEarly = joinedTooEarly(latest.isFile() && latest.lastModified() >= startedAt - 5000 ? tail(latest) : console, source);
        if (tooEarly != null) return tooEarly;
        Diagnosis twice = quiltDuplicate(instance, t, source);
        if (twice != null) return withRecent(instance, twice);
        Diagnosis keys = keysScreen(instance, crashText, source);
        if (keys != null) return keys;
        Diagnosis lacks = friendLacksMod(instance, crashText, source);
        if (lacks != null) return lacks;
        Diagnosis move = RareCauses.worldSwitch(instance, crashText, source);
        if (move != null) return move;
        Diagnosis badName = badFileName(instance, crashText, source);
        if (badName != null) return badName;
        Diagnosis cycle = FeatureCycle.find(instance, crashText, source);
        if (cycle != null) return cycle;
        Diagnosis glMod = glCallMod(instance, t, source);
        if (glMod != null) return withRecent(instance, glMod);
        Diagnosis d = match(t, source, crashText);
        // 11.12.2026 (тікети #347, #348, #352): кеш Fabric; скільки вільно на диску, щоб порадити і місце (кеш
        // недописаний, коли місце закінчилось), але головна кнопка прибирає кеш
        if (d != null && "fabricCache".equals(d.key)) {
            d.freeBytes = DiskCheck.free(dir);
            d.drive = DiskCheck.drive(dir);
            return d;
        }
        // 05.12.2026 (тікети #235, #236): звіт про збій є, але винного не назвав. Мод, чий код першим стоїть у стеку звіту
        // (Chunky у Fabric, SmoothGUI у NeoForge), певніший за порожні конфіги і за «причину визначити не вдалося»
        // 28.12.2026 (тікет #741): мод викликав в іншому моді те, чого в його версії немає: винна пара, а не один мод
        if (d == null) d = otherModMember(instance, crashText != null ? crashHead(crashText) : fatal(t), source);
        if (d == null && crashText != null) d = topFrameMod(instance, crashText, source);
        // 05.12.2026 (тікет #238): Java не отримала пам'ять, хоча грі дано небагато: забився файл підкачки Windows
        // (і #216: «драйвер», а насправді пам'ять закінчилась, див. pageFileFull)
        if (d != null && hsErr != null) d = pageFileFull(tail(hsErr), d);
        // 30.12.2026 (тікет #787): Java впала в драйвері під час малювання через Vulkan (26.x). Нестача пам'яті певніша
        if (hsErr != null && (d == null || "driver".equals(d.key))) {
            Diagnosis vulkan = RareCauses.vulkanNative(head(hsErr, 65536), hsErr);
            if (vulkan != null) {
                Diagnosis full = pageFileFull(tail(hsErr), new Diagnosis("driver", Action.DRIVERS, null, source));
                d = "driver".equals(full.key) ? vulkan : full;
            }
        }
        // 26.12.2026 (тікет #705): пам'ять зменшено перед запуском, бо решту зайняли інші програми: «виділи більше» не допоможе
        if (d != null && "memory".equals(d.key) && MemoryCheck.lowered(instance) > 0) {
            d = new Diagnosis("memoryLowered", Action.NONE, DiskCheck.human(MemoryCheck.lowered(instance) * 1024L * 1024), d.source);
        }
        if (d != null && "driver".equals(d.key) && hsErr != null && OLD_INTEL.matcher(head(hsErr, 8192)).find()) {
            Diagnosis o = new Diagnosis("driver", Action.NONE, null, d.source);
            o.oldIntel = true;
            d = o;
            // 11.12.2026 (тікет #327, Forge 1.12.2): стара Intel HD впала, коли гра малювала без VBO
            // (WorldVertexBufferUploader), а в options.txt «useVbo:false»: увімкнути VBO
            if (tail(hsErr).contains("WorldVertexBufferUploader") && vboOff(instance)) {
                Diagnosis v = new Diagnosis("vboOff", Action.USE_VBO, null, d.source);
                v.oldIntel = true;
                return v;
            }
        }
        // 11.12.2026 (тікет #330, Intel HD Graphics 3000, Forge 1.16.5): «WGL: The driver does not appear to support
        // OpenGL». Драйвер цієї відеокарти останній, оновлювати нема куди: пояснення замість «онови драйвер»
        // 19.12.2026 (тікети #496, #497, Intel HD Graphics 3000, Fabric 26.4.1): у нових версіях (SDL, renderpearl) рядка
        // WGL немає: Vulkan не знайдено, гра переходить на OpenGL і LWJGL зупиняє Java на «No context is current» у
        // GlDevice. Лаунчер радив оновити драйвер, а оновлювати нема куди: та сама порада, що і для WGL
        if (d != null && "driver".equals(d.key) && (t.contains(NO_OPENGL) || noGlContext(t)) && sandyBridge(t)) {
            Diagnosis s = new Diagnosis("driver", Action.NONE, null, d.source);
            s.sandyBridge = true;
            try {
                s.gameVersion = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
            } catch (RuntimeException ignored) {
                // без версії гри з збірки: нижче з лога
            }
            if (s.gameVersion == null) {
                Matcher v = SDL_APP_VERSION.matcher(t);
                if (v.find()) s.gameVersion = v.group(1);
            }
            return s;
        }
        // 29.12.2026 (тікет #757, Mobile Intel 4 Series, Minecraft 26.4.1): відеокарта 2008 року має OpenGL 2.1, а порада була
        // оновити драйвер, якого не існує
        if (d != null && "driver".equals(d.key) && !d.oldIntel && hsErr == null && (t.contains(NO_OPENGL) || noGlContext(t))
                && com.gummer.launcher.util.Gpu.adaptersReady() && intelChipset(com.gummer.launcher.util.Gpu.adapters())) {
            String game = null;
            try {
                game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
            } catch (RuntimeException ignored) {
                // без версії гри з збірки: порада для 1.17 і новіших
            }
            if (!preGl32(game)) {
                Diagnosis s = new Diagnosis("driver", Action.NONE, null, d.source);
                s.noGl32 = true;
                s.gameVersion = game;
                return s;
            }
        }
        // 23.12.2026 (тікет #618): у 26.x рядка WGL немає, той самий випадок видно лише за «No context is current» у GlDevice
        if (d != null && "driver".equals(d.key) && !d.oldIntel && hsErr == null && (t.contains(NO_OPENGL) || noGlContext(t))) {
            d.noGl = true;
            d.glForced = noGlContext(t) && GRAPHICS_OPENGL.equals(graphicsApi(new File(instance.getContentDir(), "options.txt")));
            if (com.gummer.launcher.util.Gpu.adaptersReady() && bareIntel(com.gummer.launcher.util.Gpu.adapters())) {
                d.bareIntel = true;
                try {
                    d.gameVersion = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
                } catch (RuntimeException ignored) {
                    // без версії гри: загальна порада про драйвер
                }
            }
        }
        if (d != null && "driver".equals(d.key) && !d.oldIntel && hsErr == null && t.contains(NO_GL32)) d.noGl32 = true;
        if (d != null && "driver".equals(d.key) && !d.noGl && lastDriver(t)) d.lastDriver = true;
        if (d != null && "driver".equals(d.key) && hsErr != null) d = withShaders(instance, d, tail(hsErr));
        // 29.11.2026 (тікети #164-#166): лаунчер сам міряє вільне місце і шукає порожні конфіги модів. На повному диску
        // мод не дописав свій конфіг (WTHIT), а помилки запису в лозі немає: моди її ковтають, і раніше було «невідомо»
        Diagnosis space = lowDisk(instance, d, source);
        if (space != null) return space;
        Diagnosis blank = blankConfig(instance, d, source, crashText);
        if (blank != null) return blank;
        if (d != null && "worldDataMissing".equals(d.key)) return withDataMod(instance, d);
        if (d != null && "moduleMissing".equals(d.key)) return withModuleOwner(instance, d);
        boolean accessViolation = nativeCrash(exitCode);
        if ((d != null && "driver".equals(d.key)) || (d == null && accessViolation)) {
            Diagnosis early = earlyWindow(instance, t, source);
            if (early != null) return early;
        }
        if (d != null && "accessDenied".equals(d.key)) return withRecent(instance, withProtection(instance, d));
        if (d != null && d.action == Action.RESET_CONFIG) return withConfig(instance, d);
        if (d != null && "modClassMissing".equals(d.key)) d = withClassOwner(instance, d);
        // 28.12.2026: «Файли гри пошкоджені» лише коли це показують самі файли
        if (d != null && "corrupt".equals(d.key)) d = RareCauses.proven(instance, d, withoutQuietLines(t), crashText);
        if (d != null && java.util.Arrays.asList("modClassMissing", "depDisabled", "corrupt", "codeMissing", "jarClosed").contains(d.key)) return withRecent(instance, d);
        if (d != null && "modBreaksMod".equals(d.key)) return withRecent(instance, withBreaks(instance, d));
        if (d != null && "packetTwice".equals(d.key)) return withPacketPair(instance, d);
        if (d != null && "libTwice".equals(d.key)) return withRecent(instance, withLibOwner(instance, d));
        if (d != null && ("packageClash".equals(d.key) || "optionClash".equals(d.key) || "modCrash".equals(d.key) && d.missingClass != null)) {
            return withRecent(instance, withFriendOrPair(instance, d));
        }
        if (d != null && "modConflict".equals(d.key)) {
            Diagnosis inside = conflictInside(instance, d);
            if (inside != null) return inside;
        }
        if (d != null) return withRecent(instance, withMod(instance, d));
        // 20.11.2026 (тікет #88): шлях з літерами, яких немає в кодовій сторінці Windows для програм: Java бачить «?»
        // замість них і не знаходить файлів. Будь-яка версія гри; часто гра падає ще до логу, тож без умови на текст,
        // але лише коли відомої причини немає (щоб не підміняти справжню)
        path = badLettersPath(instance, source);
        if (path != null) return path;
        // 24.12.2026 (тікет #627, ноутбук з Radeon HD 7600M і Intel HD 3000): 1114 = ERROR_DLL_INIT_FAILED, гра двічі
        // закрилась з ним на відкритті вікна, без звіту і без помилки в лозі
        if (exitCode == DLL_INIT_FAILED && !windowOpened(t)
                && !(latest.isFile() && latest.lastModified() >= startedAt - 5000 && sawWorld(latest))) {
            Diagnosis dll = new Diagnosis("driver", Action.NONE, null, source);
            dll.dllInit = true;
            return dll;
        }
        // відомі коди виходу Windows: 0xC0000005 (-1073741819) доступ до пам'яті, найчастіше драйвер відеокарти
        if (accessViolation) {
            if (lastDriver(t)) {
                Diagnosis last = new Diagnosis("driver", Action.NONE, null, source);
                last.lastDriver = true;
                return last;
            }
            return new Diagnosis("driver", Action.DRIVERS, null, source);
        }
        // 27.11.2026 (тікет #136): звіт не назвав винного, але в стеку видно мод, зроблений для іншої версії гри
        Diagnosis suspect = suspect(instance, withoutQuietLines(t), source);
        if (suspect != null) return withRecent(instance, suspect);
        Diagnosis nativeOne = hsErr == null ? null : RareCauses.nativeReport(head(hsErr, 16384), hsErr);
        if (nativeOne != null) return withRecent(instance, nativeOne);
        Diagnosis noStart = noStart(instance, crash, hsErr, latest.isFile() && latest.lastModified() >= startedAt - 5000, console);
        if (noStart != null) return noStart;
        return withRecent(instance, new Diagnosis("unknown", Action.NONE, null, source));
    }

    /**
     * Windows закрила гру через збій у нативному коді: 0xC0000005 (доступ до пам'яті), 0xC0000409 (зіпсований стек) і,
     * з 25.12.2026 (тікет #672, RX 580, NeoForge 1.21.1), 0xC000041D: такий самий збій, але під час обробки події вікна
     * (там через 4 с після повернення у гру). Звіту і hs_err тоді немає, і гравець бачив «Причину визначити не вдалось».
     *
     * <p>30.12.2026 (тікет #776, GTX 1660, NeoForge 1.21.1): код 1853227067 = 0x6E76003B, старші два байти це літери «nv».
     * Гра обірвалась на паузі після 3 годин, без звіту, hs_err і «Stopping!». Опису коду від NVIDIA немає, тож «це її
     * драйвер» припущення за літерами та відеокартою.
     */
    static boolean nativeCrash(int exitCode) {
        return exitCode == -1073741819 || exitCode == -1073740791 || exitCode == -1073740771 || exitCode >>> 16 == NVIDIA_EXIT;
    }

    /** Старші два байти коду виходу: «nv». */
    private static final int NVIDIA_EXIT = 0x6E76;

    private static final Pattern LOGIN_CLASH = Pattern.compile("@Redirect conflict\\. Skipping [^\\n]*ServerLogin[^\\n]*already redirected by [^\\n]*ServerLogin");

    /**
     * 26.12.2026 (тікет #701, Cobblemon з e4mc від «Гри з другом»): e4mc від 6.0.0 і Krypton змінюють те саме місце входу
     * у світ. Другий мод Mixin пропускає, і гра пише «Не вдалося під'єднатись до сервера» у власному світі. Перший світ
     * лишається працювати, тож друга спроба це «Multiple servers running at once» або зависання.
     */
    static Diagnosis loginClash(Instance instance, String t, String crashText, File source) {
        if (t == null || !t.contains("@Redirect conflict") || !LOGIN_CLASH.matcher(t).find()) return null;
        if (!t.contains("krypton") && !t.contains("kreno") && !t.contains("kfnp") || !t.contains("e4mc")) return null;
        if (crashText != null && !crashText.contains("Multiple servers running at once")) return null; // своя причина
        com.gummer.launcher.manage.LoginClash.Found f = null;
        try {
            f = com.gummer.launcher.manage.LoginClash.find(instance);
        } catch (RuntimeException ignored) {
            // без кнопки
        }
        String a = f == null ? "e4mc" : com.gummer.launcher.manage.LoginClash.nameOf(f.e4mc);
        String b = f == null ? "Krypton" : com.gummer.launcher.manage.LoginClash.nameOf(f.krypton);
        Diagnosis d = f == null ? new Diagnosis("loginClash", Action.NONE, a + " → " + b, source)
                : new Diagnosis("loginClash", Action.FIX_OTHER_MOD, a + " → " + b, source, f.e4mc, a);
        d.depName = a;
        d.depNeed = b;
        if (f != null) {
            d.depFile = f.e4mc;
            d.depVersion = com.gummer.launcher.manage.ModInfo.of(f.e4mc).version;
        }
        return d;
    }

    static final int DLL_INIT_FAILED = 1114;

    /** Гра вже пройшла створення вікна: далі код 1114 міг дати і мод зі своєю бібліотекою. */
    static boolean windowOpened(String t) {
        return t != null && (t.contains("OpenGL debug") || t.contains("OpenGL Renderer") || t.contains("Reloading ResourceManager") || t.contains("Created: "));
    }

    private static final Pattern QUILT_TWICE = Pattern.compile("Duplicate mandatory mod ids \\[([^\\]\\n]+)\\]");

    /**
     * 19.12.2026 (тікет #508, Quilt 1.20.1): «Duplicate mandatory mod ids [fabric-api, fabric]»: поруч Fabric API і Quilted
     * Fabric API, який сам його надає. Раніше «причину визначити не вдалося». Та сама порада, що для мода всередині іншого
     * мода (packetTwice), кнопка вимикає звичайний Fabric API. Інша пара: просто «мод встановлено двічі».
     */
    static Diagnosis quiltDuplicate(Instance instance, String t, File source) {
        Matcher m = QUILT_TWICE.matcher(t);
        if (!m.find()) return null;
        String[] ids = m.group(1).trim().split(",\\s*");
        if (java.util.Arrays.asList(ids).contains("fabric-api") && t.contains("quilted_fabric_api")) {
            Diagnosis d = new Diagnosis("packetTwice", Action.NONE, "Quilted Fabric API / Fabric API", source, null, "fabric-api");
            d.depName = "Quilted Fabric API";
            d.depId = "quilted_fabric_api";
            return withPacketPair(instance, d);
        }
        return new Diagnosis("duplicateMod", Action.REINSTALL, ids[0], source);
    }

    /**
     * 19.12.2026 (тікет #506, Aged, Fabric 1.21.1): Controlling замінює вікно клавіш своїм, а AdditionZ додає в те саме
     * вікно пошук, якого в заміненому немає: NullPointerException у class_6599 (KeyBindsScreen) щойно гравець відкриє
     * «Призначення клавіш». Жодного з модів у стеку немає, тому винного шукаємо за вікном і списком модів звіту.
     */
    static Diagnosis keysScreen(Instance instance, String crashText, File source) {
        if (crashText == null || !crashText.contains("class_6599.") || !crashText.contains("NullPointerException")) return null;
        com.gummer.launcher.manage.InstanceMods.Mod controlling = null;
        String name = null, other = null;
        try {
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!m.enabled) continue;
                com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(m.file);
                if ("controlling".equalsIgnoreCase(info.id)) {
                    controlling = m;
                    name = info.name != null ? info.name : "Controlling";
                } else if ("additionz".equalsIgnoreCase(info.id)) {
                    other = info.name != null ? info.name : "AdditionZ";
                }
            }
        } catch (RuntimeException e) {
            return null;
        }
        if (controlling == null || other == null) return null;
        Diagnosis d = new Diagnosis("keysScreen", controlling.locked ? Action.NONE : Action.DISABLE_MOD, name + " / " + other, source,
                controlling.locked ? null : controlling.file, name);
        d.depName = other;
        d.depId = "additionz";
        return d;
    }

    /** Рядок логера гри чи завантажувача («[21:15:23] [main/INFO]», «[main/INFO]», «2026-12-07 ... [INFO]») або кадр стеку. */
    private static final Pattern GAME_OUTPUT = Pattern.compile("(?m)^\\[\\d\\d:\\d\\d|/(?:INFO|WARN|ERROR|FATAL)\\]|\\[(?:INFO|WARNING|SEVERE)\\]|^\\s+at [a-zA-Z]");
    /** Чим Java пояснює, чому не стартувала. */
    private static final Pattern JAVA_SAYS = Pattern.compile("(?m)^((?:Error|Exception in thread|java\\.lang\\.|Failed|Could not|Unable)[^\\r\\n]{3,})$");

    /**
     * 07.12.2026 (тікет #301): Java закрилась, навіть не почавши гру: ні звіту, ні hs_err, ні свіжого latest.log, а в консолі
     * жодного рядка гри. Моди тут ні до чого. Відомі причини (пам'ять, параметр запуску) розпізнано раніше за текстом Java.
     */
    static Diagnosis noStart(Instance instance, File crash, File hsErr, boolean freshLog, String console) {
        if (crash != null || hsErr != null || freshLog) return null;
        String c = console == null ? "" : console;
        if (c.length() > 8192 || GAME_OUTPUT.matcher(c).find()) return null;
        Matcher m = JAVA_SAYS.matcher(c);
        String says = null;
        // «Error occurred during initialization of VM» і «Could not create the Java Virtual Machine» самі нічого не кажуть
        while (m.find()) {
            String s = m.group(1).trim();
            if (says == null || says.contains("initialization of") || says.contains("Java Virtual Machine")) says = s;
        }
        if (says != null && says.length() > 160) says = says.substring(0, 160);
        Diagnosis f = frozen(instance, "noStart", null);
        Diagnosis d = new Diagnosis("noStart", f.action, says, null);
        d.oneDrive = f.oneDrive;
        return d;
    }

    /** Див. тікет #210: виробник, встановлена і потрібна версії драйвера. */
    private static final Pattern DRIVER_TOO_OLD = Pattern.compile(
            "currently installed (\\w+) Graphics Driver is not compatible\\.?\\s*Installed version: (\\S+)\\s*Required version: (\\S+)");
    /** Назва відеокарти: «OpenGL Renderer: Intel(R) HD Graphics 4000» чи «Found graphics adapter: ... description='...'». */
    private static final Pattern GPU_NAME = Pattern.compile("OpenGL Renderer: ([^\\r\\n]+)|graphics adapter: [^\\n]*?description='([^']+)'");

    /** Код виходу 0xCFFFFFFF: Windows примусово закрила процес (найчастіше «Не відповідає» і гравець закрив вікно). */
    static final int KILLED_HUNG = -805306369;
    /** Рядки, після яких світ уже збережено і гра виходить: сервер світу зупинено, клієнт «Stopping!». */
    private static final Pattern SAVED_AND_STOPPING = Pattern.compile(
            "All chunks are saved|All dimensions are saved|\\]: Stopping!|\\]: Stopping server");
    /** Помилка після збереження: тоді це справжній виліт під час виходу, а не зависання. */
    private static final Pattern ERROR_AFTER = Pattern.compile("(?m)/(?:ERROR|FATAL)\\]|Exception in thread |^Caused by: |^\\s+at [a-zA-Z]");

    /**
     * 29.12.2026 (тікет #760): скільки рядків написала гра в шматку лога. Однакові рядки сторонніх потоків рахуються за
     * один: мікрофон Simple Voice Chat після «Stopping!» пише «Connection timeout» десятки разів, рядків ставало більше
     * за межу, і звичайний вихід з гри лаунчер називав проблемою драйвера. Рядки самої гри рахуються всі.
     */
    static int messages(String log) {
        java.util.Set<String> seen = new java.util.HashSet<String>();
        int own = 0;
        for (String l : log.split("\n", -1)) {
            if (l.contains("[Render thread/") || l.contains("[Server thread/") || l.contains("[main/")) own++;
            else seen.add(LINE_TIME.matcher(l).replaceFirst("").trim());
        }
        return own + seen.size();
    }

    /** «[18:49:10] » чи «[29Dec2026 18:49:10.123] » на початку рядка. */
    private static final Pattern LINE_TIME = Pattern.compile("^\\[[^\\]\r\n]*[0-9]{2}:[0-9]{2}:[0-9]{2}[^\\]\r\n]*\\] ?");

    /**
     * 04.12.2026 (тікети #204, #205): гра зависла під час закриття. (1) Звіт Minecraft 26.x «Watchdog (Client shutdown
     * from post-main)»: Java не закрилась за ~15 с після виходу, її тримали потоки модів. (2) Код {@link #KILLED_HUNG}, а
     * в кінці лога світ збережено і після того немає помилок. Інакше null.
     */
    static Diagnosis exitHang(String crashText, String console, String latest, int exitCode, File source) {
        if (crashText != null) {
            return crashText.contains("Client shutdown from post-main") || shutdownHang(crashText, latest != null ? latest : console)
                    ? new Diagnosis("exitHang", Action.NONE, null, source) : null;
        }
        if (exitCode != KILLED_HUNG) return null;
        for (String log : new String[]{latest, console}) {
            if (log == null || log.isEmpty()) continue;
            Matcher m = SAVED_AND_STOPPING.matcher(log);
            int last = -1;
            while (m.find()) last = m.end();
            if (last < 0) continue;
            String after = log.substring(last);
            // лише хвіст: збереження далеко від кінця значить, що гра після нього ще працювала (вихід у меню і нова гра)
            if (messages(after) > 40) continue;
            if (!ERROR_AFTER.matcher(after).find()) return new Diagnosis("exitHang", Action.NONE, null, source);
        }
        return null;
    }

    private static final Pattern PLAIN_SHUTDOWN = Pattern.compile("(?m)^Description: Client shutdown\\s*$");
    private static final Pattern WORLD_SAVED = Pattern.compile("All chunks are saved|All dimensions are saved");

    /**
     * 31.12.2026 (тікет #794, Fabric 1.21.11, старий диск): до 26.x звіт сторожа виходу зветься просто «Client shutdown».
     * Гравець вийшов з меню, FlexVisuals дописував налаштування понад 15 с, і лаунчер назвав мод винним у вильоті. Не вихід,
     * якщо відкритий світ ще не зберігся (вікно закрили просто з гри) або «Stopping!» у лозі не видно.
     */
    static boolean shutdownHang(String crashText, String log) {
        if (log == null || !PLAIN_SHUTDOWN.matcher(crashText).find() || crashText.contains("Server Running: true")) return false;
        Matcher m = CLIENT_STOPPING.matcher(log);
        int stop = -1;
        while (m.find()) stop = m.end();
        if (stop < 0) return false;
        int saved = -1;
        for (m = WORLD_SAVED.matcher(log); m.find(); ) saved = m.end();
        String after = log.substring(saved < 0 ? 0 : saved);
        return !after.contains("Starting integrated minecraft server") && !after.contains("[Server thread/");
    }

    /**
     * 23.12.2026 (тікет #600, NeoForge 1.21.1, Ixeris 4.4.4, AMD): гравець вийшов з гри, світ збережено, і Java впала у
     * драйвері аж на закритті вікна ({@code glfwDestroyWindow} у потоці «Ixeris Event Polling Thread»). Лаунчер казав
     * «Проблема з драйвером відеокарти» і радив його оновити. {@code detail}: «Ixeris», якщо вікно закривав він.
     */
    static Diagnosis exitCrash(boolean crashReport, String hsErr, String latest, String console, File source) {
        if (crashReport || hsErr == null || !hsErr.contains("GLFW.glfwDestroyWindow") && !hsErr.contains("GLFW.glfwTerminate")) return null;
        for (String log : new String[]{latest, console}) {
            if (log == null || log.isEmpty()) continue;
            Matcher m = SAVED_AND_STOPPING.matcher(log);
            int last = -1;
            while (m.find()) last = m.end();
            if (last < 0) continue;
            // сама Java дописує в консоль звіт про своє падіння («# A fatal error ...»): це не робота гри після виходу
            String after = log.substring(last);
            int fatal = after.indexOf("# A fatal error has been detected");
            if (fatal >= 0) after = after.substring(0, fatal);
            if (messages(after) > 60) continue;
            return new Diagnosis("exitCrash", Action.NONE, hsErr.contains("Ixeris Event Polling Thread") ? "Ixeris" : null, source);
        }
        return null;
    }

    /** Світ збережено, гра зависла чи впала вже на виході: не виліт для помічника, нових модів і статистики. */
    public static boolean onExit(Diagnosis d) {
        return d != null && ("exitHang".equals(d.key) || "exitCrash".equals(d.key));
    }

    private static final Pattern CLIENT_STOPPING = Pattern.compile("\\]: Stopping!");

    /**
     * 18.12.2026 (тікет #485): гравець вийшов з гри («Stopping!»), а Windows завершила процес з кодом 0xC0000409 чи
     * 0xC0000005 вже після цього (нативна бібліотека впала під час вивантаження). Звіту про збій і hs_err немає, помилок
     * після «Stopping!» теж. Це звичайний вихід: раніше гравець після кожної гри бачив «Проблема з драйвером відеокарти».
     */
    public static boolean diedAfterQuit(Instance instance, long startedAt, String console, int exitCode) {
        if (!nativeCrash(exitCode)) return false;
        File dir = instance.getContentDir();
        if (newestCrash(dir, startedAt, false) != null || newestCrash(dir, startedAt, true) != null
                || newest(dir, "hs_err_pid", ".log", startedAt) != null) return false;
        File latest = new File(dir, "logs/latest.log");
        String log = latest.isFile() && latest.lastModified() >= startedAt - 5000 ? tail(latest) : console;
        if (log == null) return false;
        int last = -1;
        Matcher m = CLIENT_STOPPING.matcher(log);
        while (m.find()) last = m.end();
        if (last < 0) return false;
        String after = log.substring(last);
        return messages(after) <= 40 && !ERROR_AFTER.matcher(after).find();
    }

    /** Код, з яким Windows закриває програми, коли комп'ютер вимикається чи гравець виходить з Windows (0x40010004). */
    public static final int WINDOWS_CLOSED = 0x40010004;

    /**
     * 23.12.2026 (тікет #560, «світло виключили»): ноутбук вимкнувся посеред гри, а після запуску «Помічник» казав, що гра
     * вилетіла, і причину не знайдено. Звіту про збій і hs_err немає: гру закрила Windows.
     */
    public static boolean closedByWindows(Instance instance, long startedAt, int exitCode) {
        if (exitCode != WINDOWS_CLOSED) return false;
        File dir = instance.getContentDir();
        return newestCrash(dir, startedAt, false) == null && newestCrash(dir, startedAt, true) == null
                && newest(dir, "hs_err_pid", ".log", startedAt) == null;
    }

    /** Гра вже у світі чи на сервері: зависання сталося під час гри, а не під час завантаження. */
    private static final Pattern IN_WORLD = Pattern.compile(
            "logged in with entity id|Preparing spawn area|Started serving on|Connecting to [^\\r\\n]*?, ?\\d+|joined the game|Loaded \\d+ advancements");

    /**
     * 05.12.2026 (тікет #256): код {@link #KILLED_HUNG} без звіту про збій і без hs_err. loadHang: лог обривається до
     * входу у світ (TaCZ на NeoForge 1.21.1, лог закінчився через хвилину після старту посеред завантаження ресурсів);
     * playHang: гра вже була у світі. Тека в OneDrive (у #256 «файл зайнятий іншим процесом»): кнопка «Перенести гру».
     */
    static Diagnosis freezeHang(Instance instance, String latest, String console, int exitCode, File crash, File hsErr, File source) {
        return freezeHang(instance, latest, console, exitCode, crash, hsErr, source, false);
    }

    /**
     * 30.12.2026 (тікет #771): з лога береться лише кінець ({@link #TAIL}), а вхід у світ записано на його початку. Після
     * 50 хвилин гри лаунчер писав «гра зависла під час завантаження». Довгий лог читається з початку, до першого збігу.
     */
    static boolean sawWorld(File log) {
        if (log == null || log.length() <= TAIL) return false; // короткий і так прочитано весь
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(
                new java.io.FileInputStream(log), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (IN_WORLD.matcher(line).find()) return true;
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    static Diagnosis freezeHang(Instance instance, String latest, String console, int exitCode, File crash, File hsErr, File source,
                                boolean sawWorld) {
        if (exitCode != KILLED_HUNG || crash != null || hsErr != null) return null;
        String log = latest != null && !latest.isEmpty() ? latest : console;
        boolean inWorld = sawWorld || log != null && IN_WORLD.matcher(log).find();
        Diagnosis d = frozen(instance, inWorld ? "playHang" : "loadHang", source);
        // 22.12.2026 (тікет #579): останній рядок гри за 3 с до закриття, тобто вона ще завантажувалась, а не зависла
        if (!inWorld && stillLoading(log, console, System.currentTimeMillis())) d.closed = true;
        return inWorld && shadersCompiling(log, console, System.currentTimeMillis()) ? withShaderPack(instance, d) : d;
    }

    /** Iris і Oculus почали збирати програми шейдерпака: потік гри зайнятий, вікно «Не відповідає». */
    private static final Pattern SHADER_BUILD = Pattern.compile("Creating pipeline for dimension|Using shaderpack: ");
    /** Скільки останніх рядків логу дивитись: після початку збирання Iris ще пише кілька попереджень. */
    private static final int SHADER_TAIL = 6;
    /** Гравець закриває вікно, що не відповідає, за секунди чи хвилини, а не пізніше. */
    private static final int SHADER_SECONDS = 300;

    /**
     * 27.12.2026 (тікет #719): гравець увімкнув шейдерпак у меню Iris, лог обірвався на «Creating pipeline for dimension»,
     * а за 18 с Windows закрила гру. Причина в шейдерах, а не в OneDrive чи пам'яті.
     */
    static boolean shadersCompiling(String log, String console, long now) {
        if (log == null) return false;
        java.util.ArrayDeque<String> last = new java.util.ArrayDeque<String>();
        for (String line : log.split("\r?\n")) {
            if (!LOG_TIME.matcher(line).find()) continue; // рядки стеку
            last.addLast(line);
            if (last.size() > SHADER_TAIL) last.removeFirst();
        }
        for (String line : last) {
            if (SHADER_BUILD.matcher(line).find()) return silence(log, console, now) <= SHADER_SECONDS;
        }
        return false;
    }

    private static final Pattern LOG_TIME = Pattern.compile("(?m)^\\[(?:\\d{1,2}\\p{L}{3}\\.?\\d{4} )?(\\d{2}):(\\d{2}):(\\d{2})");
    private static final Pattern EXIT_TIME = Pattern.compile("^# GummerCraft Launcher: game console, exit code -?\\d+, \\d{4}-\\d{2}-\\d{2} (\\d{2}):(\\d{2}):(\\d{2})");
    /** Скільки секунд тиші в лозі ще не зависання. */
    private static final int ALIVE_SECONDS = 15;

    /** Гра писала в лог щойно перед закриттям. Час закриття: з шапки збереженої консолі, а одразу після гри це «зараз». */
    static boolean stillLoading(String log, String console, long now) {
        return silence(log, console, now) <= ALIVE_SECONDS;
    }

    /** Скільки секунд минуло від останнього рядка логу до закриття гри. Часу в лозі немає: дуже багато. */
    private static int silence(String log, String console, long now) {
        if (log == null) return Integer.MAX_VALUE;
        int last = -1;
        Matcher m = LOG_TIME.matcher(log);
        while (m.find()) last = seconds(m);
        if (last < 0) return Integer.MAX_VALUE;
        Matcher x = EXIT_TIME.matcher(console == null ? "" : console);
        int end;
        if (x.find()) end = seconds(x);
        else {
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTimeInMillis(now);
            end = c.get(java.util.Calendar.HOUR_OF_DAY) * 3600 + c.get(java.util.Calendar.MINUTE) * 60 + c.get(java.util.Calendar.SECOND);
        }
        return ((end - last) % 86400 + 86400) % 86400;
    }

    private static int seconds(Matcher m) {
        return Integer.parseInt(m.group(1)) * 3600 + Integer.parseInt(m.group(2)) * 60 + Integer.parseInt(m.group(3));
    }

    private static Diagnosis frozen(Instance instance, String key, File source) {
        boolean oneDrive = false;
        try {
            oneDrive = com.gummer.launcher.util.DataDirMove.inOneDrive(instance.getContentDir());
        } catch (RuntimeException ignored) {
            // без OneDrive
        }
        Diagnosis d = new Diagnosis(key, oneDrive ? Action.MOVE_DATA_DIR : Action.NONE, null, source);
        d.oneDrive = oneDrive;
        try {
            com.skcraft.launcher.Launcher l = com.gummer.launcher.curseforge.CurseBrowse.shared();
            if (l != null) d.memoryFull = com.gummer.launcher.manage.MemoryAdvice.nearMost(
                    com.gummer.launcher.manage.MemoryAdvice.effective(l.getConfig(), instance)[0]);
        } catch (RuntimeException ignored) {
            // порада як раніше
        }
        return d;
    }

    /**
     * 07.12.2026 (тікет #300): звіт Minecraft 26.x «Watchdog (Client shutdown from window close callback)». Його пише
     * {@code ClientShutdownWatchdog}, коли гравець закрив вікно хрестиком, а потік гри за 15 с не дійшов до виходу. Гру цей
     * звіт не закриває (на відміну від «post-main»): вона дороблює своє і виходить сама з кодом 0.
     */
    private static final Pattern WINDOW_CLOSE = Pattern.compile("(?m)^Description: Client shutdown from window close callback\\s*$");
    private static final Pattern CLIENT_TICKS = Pattern.compile("Client ticks: (\\d+) ticks");
    /** Менше 30 с роботи після старту: гра ще вантажиться (у #300 було 11 тіків за 143 с). */
    private static final int LOADING_TICKS = 600;

    /** Чи є справжній звіт про збій (не «закрито хрестиком»), новіший за {@code since}. */
    public static boolean crashedAfter(Instance instance, long since) {
        File dir = instance.getContentDir();
        return dir != null && newestCrash(dir, since, false) != null;
    }

    /** Найновіший звіт про збій цього запуску: лише «закрито хрестиком» (windowClose) або лише справжній. */
    private static File newestCrash(File dir, long since, boolean windowClose) {
        File[] files = new File(dir, "crash-reports").listFiles();
        if (files == null) return null;
        File best = null;
        for (File f : files) {
            String n = f.getName();
            if (!f.isFile() || !n.startsWith("crash-") || !n.endsWith(".txt") || f.lastModified() < since - 5000) continue;
            if (best != null && f.lastModified() <= best.lastModified()) continue;
            if (WINDOW_CLOSE.matcher(head(f, 8192)).find() == windowClose) best = f;
        }
        return best;
    }

    /**
     * 07.12.2026 (тікет #300): усі звіти про збій цього запуску лише через хрестик вікна ({@link #WINDOW_CLOSE}). Якщо при
     * цьому гра вийшла з кодом 0, це звичайний вихід, а не виліт.
     */
    public static boolean closedByPlayer(Instance instance, long startedAt) {
        File dir = instance.getContentDir();
        return dir != null && newestCrash(dir, startedAt, true) != null && newestCrash(dir, startedAt, false) == null
                && newest(dir, "hs_err_pid", ".log", startedAt) == null;
    }

    /** Гравець закрив гру, поки вона ще вантажилась: підказка зачекати (loadHang). null: закрив пізніше, казати нічого. */
    public static Diagnosis closedWhileLoading(Instance instance, long startedAt) {
        File f = newestCrash(instance.getContentDir(), startedAt, true);
        if (f == null) return null;
        Diagnosis d = closedHang(instance, f);
        return "loadHang".equals(d.key) ? d : null;
    }

    private static Diagnosis closedHang(Instance instance, File report) {
        String t = tail(report);
        Matcher ticks = CLIENT_TICKS.matcher(t);
        boolean young = false;
        if (ticks.find()) {
            String n = ticks.group(1);
            young = n.length() < 9 && Integer.parseInt(n) < LOADING_TICKS;
        }
        boolean first = t.contains("Reload number: 1") && t.contains("Reload reason: initial");
        boolean loading = first && (young || t.contains("\tFinished: No"));
        Diagnosis d = frozen(instance, loading ? "loadHang" : "playHang", report);
        d.closed = true;
        return d;
    }

    /** Причини, які мало місця на диску (менше {@link DiskCheck#TIGHT}) пояснює краще, ніж вони самі. */
    private static final java.util.Set<String> SPACE_WEAK = new java.util.HashSet<String>(java.util.Arrays.asList(
            "corrupt", "brokenConfig", "brokenFmlConfig", "disk", "modCrash", "unknown"));
    /** Причини, певніші за мало місця навіть на майже повному диску: Java не стартувала з інших причин. */
    private static final java.util.Set<String> SPACE_STRONGER = new java.util.HashSet<String>(java.util.Arrays.asList(
            "jvmArg", "launcherLocked", "memoryTooHigh", "memoryCommit", "javaVersion", "macArch"));

    /**
     * 29.11.2026: мало місця на диску збірки. Менше {@link DiskCheck#LOW}: головна причина (крім {@link #SPACE_STRONGER});
     * менше {@link DiskCheck#TIGHT}: лише замість невизначених причин ({@link #SPACE_WEAK}). Рядок ОС «There is not
     * enough space» у лозі теж стає цією причиною з кнопкою, навіть якщо місце вже звільнили.
     */
    static Diagnosis lowDisk(Instance instance, Diagnosis d, File source) {
        File dir = instance.getContentDir();
        long free = DiskCheck.free(dir);
        boolean text = d != null && "disk".equals(d.key);
        boolean hard = free >= 0 && free < DiskCheck.LOW && (d == null || !SPACE_STRONGER.contains(d.key));
        boolean soft = free >= 0 && free < DiskCheck.TIGHT && (d == null || SPACE_WEAK.contains(d.key));
        if (!text && !hard && !soft) return null;
        Diagnosis out = new Diagnosis("disk", Action.FREE_DISK, null, source);
        out.freeBytes = free;
        out.drive = DiskCheck.drive(dir);
        try {
            out.blankConfigs = ConfigRepair.find(instance);
        } catch (RuntimeException ignored) {
            // без списку конфігів
        }
        return out;
    }

    /**
     * Головна частина останнього звіту про збій: опис і стек до «A detailed walkthrough», без приміток NeoForge і Forge
     * до кадрів ({@code ~[jar]} і {@code {neoforge:mixin[... from mod X, ...]}}: там усі моди, які чіпали клас, а не винні).
     */
    static String crashHead(String crashText) {
        int from = Math.max(0, crashText.lastIndexOf("---- Minecraft Crash Report ----"));
        int to = crashText.indexOf("A detailed walkthrough", from);
        String head = crashText.substring(from, to > from ? to : crashText.length());
        return head.replaceAll("\\{[^}\\n]*\\}", "").replaceAll("~\\[[^\\]\\n]*\\]", "");
    }

    /**
     * Звіт про збій стосується цього конфігу: у головній частині ({@link #crashHead}) є ім'я файлу, його тека в
     * {@code config/} чи початок імені до «-»/«_» (від 4 літер). WTHIT (#164): {@code config/waila/waila_plugins.json5} і
     * {@code mcp.mobius.waila.config.PluginConfig.reload} у стеку.
     */
    static boolean crashMentions(String crashText, String configPath) {
        String head = crashHead(crashText).toLowerCase(java.util.Locale.ROOT);
        String path = configPath.toLowerCase(java.util.Locale.ROOT);
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (head.contains(name)) return true;
        java.util.Set<String> tokens = new java.util.HashSet<String>(java.util.Arrays.asList(head.split("[^a-z0-9_]+")));
        java.util.List<String> keys = new java.util.ArrayList<String>();
        String[] parts = path.split("/");
        if (parts.length > 2) keys.add(parts[1]); // config/<тека>/...
        String base = name.contains(".") ? name.substring(0, name.indexOf('.')) : name;
        keys.add(base);
        keys.add(base.split("[-_]")[0]);
        for (String k : keys) {
            if (k.length() >= 4 && !"config".equals(k) && !"client".equals(k) && !"common".equals(k) && tokens.contains(k)) return true;
        }
        return false;
    }

    /** Причини, які порожній конфіг мода пояснює краще (мод упав, читаючи порожній файл). */
    private static final java.util.Set<String> BLANK_WEAK = new java.util.HashSet<String>(java.util.Arrays.asList(
            "corrupt", "brokenConfig", "brokenFmlConfig", "modCrash", "modStack"));

    /**
     * 29.11.2026: порожні конфіги модів, коли певнішої причини немає: кнопка відновити (з модпака) чи прибрати.
     * 05.12.2026 (тікет #236): якщо є звіт про збій, лише конфіг, про який цей звіт (див. {@link #crashMentions}). У #236
     * гра падала на відкритті інвентаря («Can only blur once per frame»), а помічник тричі поспіль називав порожній
     * gameplay.toml Biomes O' Plenty.
     */
    static Diagnosis blankConfig(Instance instance, Diagnosis d, File source, String crashText) {
        if (d != null && !BLANK_WEAK.contains(d.key)) return null;
        java.util.List<String> blanks;
        try {
            blanks = ConfigRepair.find(instance);
        } catch (RuntimeException e) {
            return null;
        }
        if (crashText != null) {
            java.util.List<String> related = new java.util.ArrayList<String>();
            for (String b : blanks) if (crashMentions(crashText, b)) related.add(b);
            blanks = related;
        }
        if (blanks.isEmpty()) return null;
        String first = blanks.get(0).substring(blanks.get(0).lastIndexOf('/') + 1);
        Diagnosis out = new Diagnosis("blankConfig", Action.REPAIR_CONFIG, blanks.size() > 1 ? first + " +" + (blanks.size() - 1) : first, source);
        out.blankConfigs = blanks;
        return out;
    }

    /** Fabric сам називає потрібну версію: «Replace mod 'Fabric Loader' (fabricloader) 0.16.0 with version 0.17.2 or later.» */
    private static final Pattern FABRIC_REPLACE = Pattern.compile(
            "Replace mod '(?:Fabric Loader|Quilt Loader)' \\((fabricloader|quilt_loader)\\) \\S+ with version ([0-9][0-9A-Za-z.+_-]*?)\\.? or later");
    /** «requires version 0.16.10 or later of mod 'Fabric Loader' (fabricloader)»: кожен мод окремо, береться найбільша. */
    private static final Pattern FABRIC_REQUIRES = Pattern.compile(
            "requires version ([0-9][0-9A-Za-z.+_-]*) or later of mod '(?:Fabric Loader|Quilt Loader)' \\((fabricloader|quilt_loader)\\)");
    /**
     * 23.12.2026: новішого модлоадера хоче мод, вкладений у Sodium, і сам Fabric про це словами не каже («other constraints
     * that can't be automatically determined»), лише рядком «Immediate reason: [... HARD_DEP_NO_CANDIDATE
     * fabric-block-getter-api-v2 2.0.15 {depends fabricloader @ [>=0.20.0]}». Було «Моди не сумісні між собою (Sodium)».
     */
    private static final Pattern FABRIC_REASON = Pattern.compile("(?m)^.*Immediate reason: .*$");
    private static final Pattern FABRIC_REASON_LOADER = Pattern.compile("[{]depends (fabricloader|quilt_loader) @ \\[>=([0-9][0-9A-Za-z.+_-]*)\\][}]");
    private static final Pattern FABRIC_RUNS = Pattern.compile("with (?:Fabric|Quilt) Loader ([0-9][0-9A-Za-z.+_-]*)");
    /** Forge 1.17+ і NeoForge: «Mod ID: 'forge', Requested by: 'create', Expected range: '[47.2.0,)', Actual version: '47.1.0'». */
    private static final Pattern FORGE_RANGE = Pattern.compile(
            "Mod ID: '(forge|neoforge)', Requested by: '[A-Za-z0-9_\\-]+', Expected range: '[\\[(]([0-9][^,'\\]]*)[^']*'(?:, Actual version: '([^'\\[]+)')?");
    /**
     * 17.12.2026 (тікет #468, AztecViper's Sorting System 1.0.4): мод прибив себе до однієї версії NeoForge
     * («Expected range: '[26.4.0.33-beta,26.4.0.33-beta]', Actual version: '26.4.0.34-beta'»). Стоїть новіша, тож
     * «Модам потрібен новіший модлоадер (26.4.0.33-beta+)» було хибним: оновлення модлоадера тут не допоможе.
     */
    private static final Pattern FORGE_PIN = Pattern.compile(
            "Mod ID: '(forge|neoforge)', Requested by: '([A-Za-z0-9_\\-]+)', Expected range: '([\\[(])([0-9][^,'\\]]*)(?:,([^'\\])]*))?([\\])])', Actual version: '([^'\\[]+)'");

    /** 17.12.2026 (тікет #468): мод вимагає старішу версію Forge чи NeoForge, ніж стоїть у збірці. Інакше null. */
    static Diagnosis modPinsLoader(String t, File source) {
        Matcher m = FORGE_PIN.matcher(t);
        while (m.find()) {
            String low = m.group(4).trim(), high = m.group(5), have = m.group(7).trim();
            // «[26.4.0.33-beta,26.4.0.33-beta]» чи «[26.4.0.33-beta]»: рівно одна версія
            boolean exact = "[".equals(m.group(3)) && "]".equals(m.group(6)) && (high == null || high.trim().equals(low));
            if (!exact && (high == null || high.trim().isEmpty())) continue; // «[47.2,)»: верхньої межі немає
            String top = exact ? low : high.trim();
            int c = com.gummer.launcher.manage.ModVersionFix.compare(have, top);
            if (c < 0 || c == 0 && (exact || "]".equals(m.group(6)))) continue; // стоїть не новіша за межу: не наш випадок
            String loader = m.group(1);
            Diagnosis d = new Diagnosis("modPinsLoader", Action.NONE, m.group(2), source);
            d.loader = loader;
            d.depName = com.gummer.launcher.manage.LoaderVersion.title(loader) + " " + (exact ? low : m.group(3) + low + ", " + top + m.group(6));
            d.depVersion = have;
            return d;
        }
        return null;
    }
    /** Forge 1.16: «Mod create requires forge 36.2.0 or above». */
    private static final Pattern FORGE_OLD = Pattern.compile("Mod [A-Za-z0-9_\\-]+ (?:requires|only supports) (forge) (\\S+) or above");

    /**
     * 25.11.2026 (тікет #122, Create 6.0.8 на Fabric Loader 0.16.0): моди вимагають новіший завантажувач, ніж стоїть.
     * Версія, якої досить усім: та, яку назвав сам Fabric, інакше найбільша з вимог модів.
     */
    static Diagnosis loaderTooOld(String t, File source) {
        String loader = null, need = null;
        Matcher m = FABRIC_REPLACE.matcher(t);
        // 21.12.2026 (тікет #570): Embeddium на старому Forge 1.19.2 (див. LoaderVersion.needOf); було «Мод Embeddium не для
        // цієї версії гри»
        if (t.contains("NoSuchMethodError: 'boolean net.minecraft.client.renderer.block.model.BakedQuad.hasAmbientOcclusion()'")
                && t.contains("mc1.19.2")) {
            loader = "forge";
            need = com.gummer.launcher.manage.LoaderVersion.EMBEDDIUM_1192;
        } else if (umlbOld(t)) {
            // 21.12.2026 (тікети #571, #572): дві копії однієї бібліотеки (MixinExtras) від різних модів на Forge 1.18.2 до
            // 40.3.10; було «Причину визначити не вдалось»
            loader = "forge";
            need = com.gummer.launcher.manage.LoaderVersion.UMLB_1182;
        } else if (com.gummer.launcher.manage.LoaderVersion.contextNeed(t) != null) {
            // 27.12.2026 (тікет #711): мод для новішого Forge тієї ж гри; було «Причину визначити не вдалось»
            loader = "forge";
            need = com.gummer.launcher.manage.LoaderVersion.contextNeed(t);
        } else if (m.find()) {
            loader = "quilt_loader".equals(m.group(1)) ? "quilt" : "fabric";
            need = m.group(2);
        } else {
            for (Pattern pt : new Pattern[]{FABRIC_REQUIRES, FORGE_RANGE, FORGE_OLD}) {
                m = pt.matcher(t);
                while (m.find()) {
                    boolean fabricLike = pt == FABRIC_REQUIRES;
                    String l = fabricLike ? ("quilt_loader".equals(m.group(2)) ? "quilt" : "fabric") : m.group(1);
                    String v = fabricLike ? m.group(1) : m.group(2);
                    if (loader != null && !loader.equals(l)) continue;
                    // 17.12.2026 (тікет #468): стоїть уже не старіша за потрібну: мод прибив себе до старої, це modPinsLoader
                    if (pt == FORGE_RANGE && m.group(3) != null
                            && com.gummer.launcher.manage.ModVersionFix.compare(m.group(3).trim(), v.trim()) >= 0) continue;
                    loader = l;
                    if (need == null || com.gummer.launcher.manage.ModVersionFix.compare(v, need) > 0) need = v;
                }
                if (loader != null) break;
            }
        }
        if (loader == null) {
            Matcher why = FABRIC_REASON.matcher(t), runs = FABRIC_RUNS.matcher(t);
            String have = runs.find() ? runs.group(1) : null;
            while (why.find()) {
                m = FABRIC_REASON_LOADER.matcher(why.group());
                while (m.find()) {
                    if (have != null && com.gummer.launcher.manage.ModVersionFix.compare(have, m.group(2)) >= 0) continue;
                    if (need != null && com.gummer.launcher.manage.ModVersionFix.compare(m.group(2), need) <= 0) continue;
                    loader = "quilt_loader".equals(m.group(1)) ? "quilt" : "fabric";
                    need = m.group(2);
                }
            }
        }
        if (loader == null || need == null) return null;
        need = need.trim();
        Diagnosis d = new Diagnosis("loaderTooOld", Action.UPDATE_LOADER,
                com.gummer.launcher.manage.LoaderVersion.title(loader) + " " + need + "+", source);
        d.loader = loader;
        d.loaderNeed = need;
        return d;
    }

    private static final Pattern FML_1182 = Pattern.compile("fmlloader@1\\.18\\.2-(40\\.[0-9.]+)");

    /** Forge 1.18.2 до 40.3.10 впав, бо не зміг узяти версію бібліотеки (IndexOutOfBoundsException в UniqueModListBuilder). */
    static boolean umlbOld(String t) {
        if (!t.contains("UniqueModListBuilder.getVersion") || !t.contains("IndexOutOfBoundsException")) return false;
        Matcher m = FML_1182.matcher(t);
        return m.find() && com.gummer.launcher.manage.ModVersionFix.compare(m.group(1),
                com.gummer.launcher.manage.LoaderVersion.UMLB_1182) < 0;
    }

    /** Значення {@code earlyWindowControl} у fml.toml (рядок цілком, з відступами). */
    private static final Pattern EARLY_WINDOW_LINE = Pattern.compile("(?m)^([ \\t]*)earlyWindowControl[ \\t]*=[ \\t]*([^\\s#]+)[^\\r\\n]*");

    /**
     * 25.11.2026 (тікет #121, moplop290, вбудована AMD Radeon, Forge 1.21.11): гра падає в драйвері ({@code atio6axx.dll})
     * через 2 с після старту, останній рядок лога «EARLYDISPLAY: Trying GL version 4.6». Це ранній екран завантаження
     * Forge і NeoForge (1.20.1+), він сам створює вікно з новим OpenGL; ванільне вікно, як у Fabric на тому ж ПК, працює.
     * Лише коли гра впала саме там: є «Trying GL version», але ще немає «Backend library» (гра ще не створила свого
     * вікна). Кнопка ставить {@code earlyWindowControl = false} у {@code config/fml.toml}; якщо там уже false, звичайна
     * порада про драйвер.
     */
    private static Diagnosis earlyWindow(Instance instance, String t, File source) {
        // 11.12.2026 (тікет #219, NeoForge 1.21.1, GTX 1650 і Vega 8): лог закінчився на «Searching for graphics cards...»
        // і код 0xC0000005. Це той самий ранній екран: він перебирає відеокарти через OpenGL ще до «Trying GL version»
        // 20.12.2026 (тікет #528, Radeon у Ryzen 7 5825U, NeoForge 1.21.8): гра впала ще в glfwCreateWindow раннього
        // екрана, до обох рядків вище; видно лише стек у hs_err (fml.earlydisplay.DisplayWindow.initWindow)
        boolean early = t.contains("Trying GL version") || t.contains("Searching for graphics cards")
                || t.contains("fml.earlydisplay.DisplayWindow.initWindow")
                || (source != null && source.getName().startsWith("hs_err_pid")
                    && head(source, 16384).contains("fml.earlydisplay.DisplayWindow.initWindow")); // стек на початку hs_err, у tail його немає
        // 14.12.2026 (тікет #409): OpenGL немає зовсім, тож без раннього екрана не відкриється і звичайне вікно гри
        if (!early || t.contains("Backend library") || t.contains(NO_OPENGL)) return null;
        File fml = new File(new File(instance.getContentDir(), "config"), "fml.toml");
        if (fml.isFile()) {
            try {
                String cfg = new String(java.nio.file.Files.readAllBytes(fml.toPath()), java.nio.charset.StandardCharsets.UTF_8);
                Matcher m = EARLY_WINDOW_LINE.matcher(cfg);
                if (m.find() && "false".equalsIgnoreCase(m.group(2))) return null; // уже вимкнено, а гра все одно падає
            } catch (java.io.IOException e) {
                return null;
            }
        }
        Diagnosis d = new Diagnosis("earlyWindow", Action.EARLY_WINDOW, null, source);
        d.configFile = fml;
        return d;
    }

    /**
     * Вимкнути ранній екран: рядок {@code earlyWindowControl} стає {@code false}, решта файлу як була. Якщо рядка
     * (чи самого файлу) немає, він дописується, а решту значень Forge доповнить сам.
     */
    public static void disableEarlyWindow(File fml) throws java.io.IOException {
        String cfg = fml.isFile()
                ? new String(java.nio.file.Files.readAllBytes(fml.toPath()), java.nio.charset.StandardCharsets.UTF_8) : "";
        Matcher m = EARLY_WINDOW_LINE.matcher(cfg);
        String nl = cfg.contains("\r\n") ? "\r\n" : "\n";
        if (m.find()) {
            cfg = cfg.substring(0, m.start()) + m.group(1) + "earlyWindowControl = false" + cfg.substring(m.end());
        } else {
            if (!cfg.isEmpty() && !cfg.endsWith("\n")) cfg += nl;
            cfg += "earlyWindowControl = false" + nl;
        }
        fml.getParentFile().mkdirs();
        java.nio.file.Files.write(fml.toPath(), cfg.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * 03.12.2026 (тікет #196): необроблена помилка в головному потоці гри («Render thread», «main»): або рядок
     * обробника потоку, який Forge і NeoForge пишуть через STDERR, або стандартний текст Java.
     */
    private static final Pattern UNCAUGHT_MAIN = Pattern.compile(
            "\\[(?:Render thread|main)/[A-Z]+\\][^\\n]*ThreadGroup:uncaughtException|Exception in thread \"(?:Render thread|main)\" ");

    /**
     * 03.12.2026 (тікет #196): гра закрилась з кодом 0, але це виліт: у консолі необроблена помилка в головному потоці,
     * а звичайного закриття («Stopping!», його пише сама гра при виході) немає. Гравець, який сам закрив гру, завжди
     * має «Stopping!»; помилка під час виходу після нього вильотом не вважається.
     */
    public static boolean silentCrash(String console) {
        if (console == null || console.isEmpty()) return false;
        if (WINDOW_FAILED.matcher(console).find()) return true;
        return UNCAUGHT_MAIN.matcher(console).find() && !console.contains("Stopping!");
    }

    /**
     * 04.12.2026 (тікет #232, Homestead з Not Enough Crashes): гра записала звіт про виліт, але процес закрився з кодом
     * 0. Not Enough Crashes замість вильоту показує свій екран помилки («Minecraft ran into a problem! Report saved
     * to: ...»), гравець закриває його, і гра виходить звичайно, з «Stopping!». Лаунчер рахував це виходом у меню: без
     * вікна вильоту, «Помічник» «0 проблем». Ці рядки гра пише лише після справжнього вильоту, звичайний вихід їх не має.
     * Якщо гравець через «Назад у меню» грав далі, вікно все одно покаже той виліт: він справді був.
     */
    private static final Pattern REPORTED_CRASH = Pattern.compile(
            "/FATAL\\]: Minecraft ran into a problem! Report saved to|#@!@# Game crashed! Crash report saved to");

    /**
     * 04.12.2026 (тікет #232): список «Suspected Mods» (його пише і Not Enough Crashes на Fabric) починається з
     * вбудованого («Minecraft (minecraft), ModernFix (modernfix), Fabric Loader, Perfect Plushie API
     * (perfectplushieapi), ...»), а винний мод далі. Беремо той мод зі списку, чий id є в першому рядку стеку
     * («at knot//com.nyfaria.perfectplushieapi.PlushiesLootTableModifier...»). Немає такого: null, як раніше.
     */
    static String suspectedInTopFrame(String t) {
        Matcher list = Pattern.compile("Suspected Mods?:\\s*([^\\n]+)").matcher(t);
        // 05.12.2026: і кадри NeoForge 1.21+ («at TRANSFORMER/perfectplushieapi@1.1.0/com.nyfaria...»), раніше вони не
        // збігались зовсім, і правило мовчало для NeoForge
        Matcher frame = Pattern.compile("\\n\\s*at (?:[A-Za-z]+/)?(?:[a-z0-9_.\\-]+@[^/\\s]+/)?(?:[a-z]+//)*(?:MC//)?/?([A-Za-z0-9_.$]+)\\.[A-Za-z0-9_$<>]+\\(").matcher(t);
        int report = Math.max(0, t.lastIndexOf("---- Minecraft Crash Report ----")); // стек самого звіту, не ранніх помилок логу
        if (!list.find(report) || !frame.find(report)) return null;
        String cls = frame.group(1).toLowerCase(java.util.Locale.ROOT);
        Matcher one = Pattern.compile("\\(([a-z0-9_\\-]+)\\)").matcher(list.group(1));
        while (one.find()) {
            String id = one.group(1);
            if (BUILTIN.contains(id) || id.startsWith("fabric-") || id.length() < 4) continue;
            String bare = id.replace("_", "").replace("-", "");
            for (String part : cls.split("\\.")) if (part.equals(id) || part.equals(bare)) return id;
        }
        return null;
    }

    public static boolean reportedCrash(String console) {
        return console != null && !console.isEmpty() && REPORTED_CRASH.matcher(console).find();
    }

    /** Причини, де винного мода не названо: до них підказка про нові моди ({@link RecentMods}). */
    private static final java.util.Set<String> RECENT_KEYS = new java.util.HashSet<String>(java.util.Arrays.asList(
            "unknown", "corrupt", "modConflict", "mixin", "modCrash", "worldTick", "duplicateMod", "crashReportBroken"));

    /** 25.11.2026: якщо винного мода з кнопкою «Вимкнути» немає, додати моди, нові з останньої вдалої гри. */
    private static Diagnosis withRecent(Instance instance, Diagnosis d) {
        if (d.modFile != null || !RECENT_KEYS.contains(d.key)) return d;
        d.recentMods = RecentMods.of(instance);
        return d;
    }

    /**
     * 25.11.2026 (власник, Main 26.2: «стався краш фабрік лоадера, лаунчер з ним не впорався і не запропонував нічого, окрім
     * перевстановки»). {@code NoClassDefFoundError: dev/tr7zw/entityculling/.../EntityCullingAPIVersionless} з першим
     * рядком стеку {@code fr.madu59.fwa.compat.entityculling.EntityCullingCompat}: мод Fancy World Animations звертається
     * до класу EntityCulling, якого в цій версії EntityCulling немає. Раніше будь-який NoClassDefFoundError був «файли
     * пошкоджені». Тепер: шукаємо jar, у якому лежить клас з першого рядка стеку (той, хто звертається), і jar з пакетом
     * класу, якого бракує (до кого). Кнопка «Вимкнути» першого, «Оновити» його. Не знайшли того, хто звертається: як
     * раніше, пошкоджені файли.
     */
    /**
     * 13.12.2026 (тікет #395): клас не прочитався, бо Java закрила канал jar мода ({@code ClosedChannelException} у
     * причині помилки класу, часто після {@code ClosedByInterruptException} у {@code ZipFileSystem}). detail: мод з пакета
     * класу, якого бракує («ambientsounds»), або null.
     */
    static Diagnosis jarClosed(String t, File source) {
        if (!t.contains("ClosedChannelException") && !t.contains("ClosedByInterruptException")) return null;
        Matcher cls = Pattern.compile("(?:NoClassDefFoundError|ClassNotFoundException):? ([A-Za-z0-9_$./]+)").matcher(t);
        String missing = null;
        while (cls.find()) {
            String c = cls.group(1).replace('.', '/');
            if (c.startsWith("net/minecraft/") || c.startsWith("com/mojang/") || c.startsWith("java/")) continue;
            missing = c;
            break;
        }
        if (missing == null) return null;
        // помилка класу має йти саме від закритого каналу, а не бути випадковою сусідкою в лозі
        int at = t.indexOf(missing.replace('/', '.'));
        if (at < 0) at = t.indexOf(missing);
        String after = at < 0 ? "" : t.substring(at, Math.min(t.length(), at + 6000));
        if (!after.contains("ClosedChannelException")) return null;
        String[] parts = missing.split("/");
        int keep = Math.min(3, parts.length - 1);
        String mod = keep > 0 ? parts[keep - 1] : null;
        if (keep > 0 && keep < parts.length - 1 && java.util.Arrays.asList("mods", "mod", "common", "api", "client", "core").contains(mod)) {
            mod = parts[keep];
        }
        return new Diagnosis("jarClosed", Action.NONE, mod, source);
    }

    /**
     * 13.12.2026 (тікет #394): мод, що приносить модуль, якому бракує іншого. detail «модуль-що-хоче → модуль-якого-немає».
     * Шукаємо увімкнений jar, у якому є пакет першого модуля: прямо в jar чи у вкладеному jar (META-INF/jarjar, Forge і
     * NeoForge; META-INF/jars, Fabric). Знайшли: detail «мод → модуль-якого-немає», кнопка «Вимкнути», якщо мод не з
     * модпака. Не знайшли: як було, лише назви модулів.
     */
    private static Diagnosis withModuleOwner(Instance instance, Diagnosis d) {
        int arrow = d.detail.indexOf(" → ");
        if (arrow <= 0) return d;
        String need = d.detail.substring(0, arrow), missing = d.detail.substring(arrow + 3);
        String pkg = need.replace('.', '/') + "/";
        try {
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!m.enabled || m.file == null || !m.file.getName().endsWith(".jar")) continue;
                if (!jarHasPackage(m.file, pkg)) continue;
                Diagnosis out = new Diagnosis("moduleMissing", m.locked ? Action.NONE : Action.DISABLE_MOD, m.name + " → " + missing,
                        d.source, m.locked ? null : m.file, m.name);
                return out;
            }
        } catch (RuntimeException ignored) {
            // без списку модів: лише назви модулів
        }
        return d;
    }

    /** Чи є в jar (або в jar, вкладеному в META-INF/jarjar чи META-INF/jars) записи з префіксом pkg. */
    static boolean jarHasPackage(File jar, String pkg) {
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
            java.util.List<java.util.zip.ZipEntry> nested = new java.util.ArrayList<java.util.zip.ZipEntry>();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                String n = e.getName();
                if (n.startsWith(pkg)) return true;
                if ((n.startsWith("META-INF/jarjar/") || n.startsWith("META-INF/jars/")) && n.endsWith(".jar")) nested.add(e);
            }
            for (java.util.zip.ZipEntry e : nested) {
                try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(z.getInputStream(e))) {
                    java.util.zip.ZipEntry x;
                    while ((x = in.getNextEntry()) != null) {
                        if (x.getName().startsWith(pkg)) return true;
                    }
                }
            }
        } catch (java.io.IOException | RuntimeException ignored) {
            // битий jar: не він
        }
        return false;
    }

    private static Diagnosis withClassOwner(Instance instance, Diagnosis d) {
        Diagnosis corrupt = new Diagnosis("corrupt", Action.REINSTALL, null, d.source);
        int arrow = d.detail.indexOf(" → ");
        if (arrow <= 0) return corrupt;
        String frame = d.detail.substring(0, arrow), missing = d.detail.substring(arrow + 3);
        // 09.12.2026 (тікети #321, #322): звертається міксин мода (id), а не клас з jar
        // 12.12.2026 (тікет #369): «mod:id» шукається так само, за id мода
        final boolean modFrame = frame.startsWith(MOD_FRAME);
        final boolean refFrame = frame.startsWith(REF_FRAME);
        final String mixinId = frame.startsWith(MIXIN_FRAME) ? frame.substring(MIXIN_FRAME.length())
                : modFrame ? frame.substring(MOD_FRAME.length()) : null;
        String entry = mixinId != null || refFrame ? "" : classEntry(frame), missingEntry = classEntry(missing);
        String[] parts = missingEntry.split("/");
        int keep = Math.min(3, parts.length - 1); // пакет мода: dev/tr7zw/entityculling/
        StringBuilder pkg = new StringBuilder();
        for (int i = 0; i < keep; i++) pkg.append(parts[i]).append('/');
        String depGuess = keep > 0 ? parts[keep - 1] : missing;
        // net/caffeinemc/mods/sodium: «mods» це не мод, мод на рівень глибше
        if (keep > 0 && keep < parts.length - 1 && java.util.Arrays.asList("mods", "mod", "common", "api", "client", "core").contains(depGuess)) {
            depGuess = parts[keep];
        }
        // 23.12.2026 (тікет #594): пакета baubles.api.expanded у звичайному Baubles немає, він лише у форку Baubles Expanded
        if (missingEntry.startsWith(BAUBLES_EXPANDED_API)) depGuess = BAUBLES_EXPANDED;
        // 28.12.2026 (тікет #729): AutoConfig і меню Cloth Config лежать в одному моді
        if (missingEntry.startsWith("me/shedaniel/autoconfig/") || missingEntry.startsWith("me/shedaniel/clothconfig2/")) depGuess = CLOTH_CONFIG;
        com.gummer.launcher.manage.InstanceMods.Mod culprit = null;
        File depJar = null;
        boolean depLocked = false;
        // 09.12.2026 (тікети #321, #322): потрібний клас є у ВИМКНЕНОМУ моді: гравець вимкнув залежність (Sodium під Iris)
        com.gummer.launcher.manage.InstanceMods.Mod disabledDep = null;
        try {
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!m.enabled) {
                    if (disabledDep == null) {
                        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(m.file)) {
                            if (z.getEntry(missingEntry) != null) disabledDep = m;
                        } catch (IOException | RuntimeException ignored) {
                            // не jar: далі
                        }
                    }
                    continue;
                }
                if (mixinId != null && culprit == null && com.gummer.launcher.manage.ModInfo.of(m.file).provides.contains(mixinId)) {
                    culprit = m;
                    continue;
                }
                // 19.12.2026 (тікет #502): хто посилається на відсутній клас, видно лише з байтів класів мода
                if (refFrame && culprit == null && refersTo(m.file, missingEntry.substring(0, missingEntry.length() - ".class".length()))) {
                    culprit = m;
                    continue;
                }
                try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(m.file)) {
                    final String prefix = pkg.toString();
                    if (mixinId == null && culprit == null && z.getEntry(entry) != null) {
                        culprit = m;
                        // 25.11.2026, тікет #120: AmbientSounds 3.0.3 не знайшов свій же клас AmbientEnviroment$BiomeArea,
                        // хоча він у тому ж jar. Це не «моди не підходять один одному»: другого мода немає, а «Докачати»
                        // поставило б AmbientSounds вдруге. Клас бракує в тому ж моді: як раніше, пошкоджені файли.
                        if (z.getEntry(missingEntry) != null || prefix.length() > 0 && entry.startsWith(prefix)) return corrupt;
                        continue;
                    }
                    if (depJar == null && prefix.length() > 0 && z.stream().anyMatch(e -> e.getName().startsWith(prefix))) {
                        depJar = m.file;
                        depLocked = m.locked;
                    }
                } catch (IOException | RuntimeException ignored) {
                    // не jar чи пошкоджений: далі
                }
                if (culprit != null && depJar != null) break;
            }
        } catch (RuntimeException ignored) {
            culprit = null;
        }
        if (culprit == null && modFrame) {
            // 12.12.2026 (тікет #369): jar мода не знайшовся (чи збірка не читається), але Forge назвав мод сам: все одно
            // «мод не підходить іншому моду», а не «файли пошкоджені»
            // здогад «до кого» з початку пакета (icbm/classic/api/... → icbm), бо «api» вглиб дає «missiles»
            String top = parts.length > 1 && java.util.Arrays.asList("com", "net", "org", "io", "dev", "me", "de", "fr", "ru", "xyz")
                    .contains(parts[0]) && parts.length > 2 ? parts[1] : parts[0];
            if (CLOTH_CONFIG.equals(depGuess)) top = depGuess;
            Diagnosis named = new Diagnosis("modClassMissing", Action.NONE, d.modName + " → " + top, d.source, null, d.modName);
            named.depId = top;
            named.missingClass = missingEntry;
            named.depAbsent = absent(instance, pkg.toString(), top);
            return named;
        }
        if (culprit == null) return corrupt;
        com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(culprit.file);
        String name = info.name != null ? info.name : culprit.name;
        if (depJar == null && disabledDep != null) {
            com.gummer.launcher.manage.ModInfo di = com.gummer.launcher.manage.ModInfo.of(disabledDep.file);
            String depName = di.name != null ? di.name : disabledDep.name;
            Diagnosis off = new Diagnosis("depDisabled", Action.ENABLE_MOD, name + " → " + depName, d.source,
                    culprit.locked ? null : culprit.file, name);
            off.depFile = disabledDep.file;
            off.depName = depName;
            off.depId = depName;
            off.missingClass = missingEntry;
            return off;
        }
        String dep = depJar != null && com.gummer.launcher.manage.ModInfo.of(depJar).name != null ? com.gummer.launcher.manage.ModInfo.of(depJar).name
                : BAUBLES_EXPANDED.equals(depGuess) ? "Baubles Expanded" : CLOTH_CONFIG.equals(depGuess) ? "Cloth Config" : depGuess;
        Diagnosis out = new Diagnosis("modClassMissing", culprit.locked ? Action.NONE : Action.DISABLE_MOD, name + " → " + dep, d.source,
                culprit.locked ? null : culprit.file, name);
        // 25.11.2026: depId для докачування, якщо залежності немає зовсім (здогад за пакетом: entityculling)
        out.depId = depJar != null ? dep : depGuess;
        out.depFile = depJar;
        out.depLocked = depLocked;
        out.missingClass = missingEntry;
        out.depAbsent = depJar == null && absent(instance, pkg.toString(), depGuess);
        return out;
    }

    /** Пакети гри, модлоадерів і бібліотек: якщо бракує їхнього класу, це не «мода немає в збірці». */
    private static final String[] NOT_MODS = {"net/minecraft", "net/fabricmc/", "net/neoforged/", "org/quiltmc/", "com/mojang/", "cpw/mods/",
            "org/spongepowered/", "java/", "javax/", "org/lwjgl/", "org/apache/", "com/google/", "org/joml/"};

    /**
     * 28.12.2026 (сценарій 300, тікет #729): Liberty's Villagers без Cloth Config отримував «версії цих модів не підходять одна
     * одній», хоча другого мода в збірці немає. Так кажемо лише тоді, коли жоден увімкнений мод не має ні цього пакета (і
     * вкладені jar), ні схожого id.
     */
    static boolean absent(Instance instance, String pkg, String dep) {
        String want = plain(dep);
        if (want.length() < 3 || pkg.isEmpty()) return false;
        for (String p : NOT_MODS) if (pkg.startsWith(p)) return false;
        try {
            java.util.List<com.gummer.launcher.manage.InstanceMods.Mod> mods = com.gummer.launcher.manage.InstanceMods.list(instance);
            for (com.gummer.launcher.manage.InstanceMods.Mod m : mods) {
                if (!m.enabled) continue;
                if (plain(m.file.getName()).startsWith(want) || jarHasPackage(m.file, pkg)) return false;
                for (String id : com.gummer.launcher.manage.ModInfo.of(m.file).provides) if (plain(id).equals(want)) return false;
            }
            return !mods.isEmpty();
        } catch (RuntimeException e) {
            return false; // списку модів немає: не стверджувати
        }
    }

    private static String plain(String id) {
        StringBuilder b = new StringBuilder();
        for (char c : id.toCharArray()) if (Character.isLetterOrDigit(c)) b.append(Character.toLowerCase(c));
        return b.toString();
    }

    /** Мод на Modrinth, у якому є пакет {@code baubles.api.expanded} (тікет #594). */
    public static final String BAUBLES_EXPANDED = "baubles-expanded", BAUBLES_EXPANDED_API = "baubles/api/expanded/";

    private static final String CLOTH_CONFIG = "cloth-config";

    /** Ім'я класу (з крапками чи слешами, можливо вкладеного) у шлях усередині jar. */
    private static String classEntry(String cls) {
        String c = cls.replace('.', '/');
        int nested = c.indexOf('$');
        if (nested > 0) c = c.substring(0, nested);
        return c + ".class";
    }

    /**
     * 09.12.2026 (тікети #321, #322): ім'я методу-обробника міксину: Mixin 0.8 додає до нього id мода
     * ({@code handler$blg000$iris$fillSystemDetails}, {@code wrapOperation$zza000$sodium$...}).
     */
    static final Pattern MIXIN_HANDLER = Pattern.compile("^[A-Za-z]+\\$[a-z0-9]{3,8}\\$([a-z][a-z0-9_]{1,63})\\$");
    /** Позначка в {@link Diagnosis#detail} modClassMissing: замість класу звертається міксин мода з цим id. */
    static final String MIXIN_FRAME = "mixin:";
    /** 12.12.2026 (тікет #369): позначка в {@link Diagnosis#detail} modClassMissing: звертається мод з цим id (назвав Forge 1.12). */
    static final String MOD_FRAME = "mod:";
    /**
     * 19.12.2026 (тікет #502): позначка в {@link Diagnosis#detail} modClassMissing: хто посилається, невідомо (міксин,
     * ClassMetadataNotFoundException), шукаємо мод, у класах якого є ім'я відсутнього класу.
     */
    static final String REF_FRAME = "ref:";

    /**
     * 19.12.2026 (тікет #502): чи є в класах-міксинах jar посилання на клас {@code internalName} (dev/x/Y без .class).
     * Лише міксини: сам TaCZ теж згадує Sable, але у своєму блоці сумісності, який вантажиться, лише коли Sable є, і не
     * падає (перевірено на tacz-neoforge-1.21.1-1.2.0-hotfix2 і tacz_aero_compat-1.9.0).
     */
    static boolean refersTo(File jar, String internalName) {
        byte[] needle = internalName.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] mixin = "Lorg/spongepowered/asm/mixin/Mixin;".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                if (e.isDirectory() || !e.getName().endsWith(".class") || e.getSize() > 4L * 1024 * 1024) continue;
                byte[] b;
                try (java.io.InputStream in = z.getInputStream(e)) {
                    java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream((int) Math.max(256, e.getSize()));
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                    b = o.toByteArray();
                }
                if (contains(b, needle) && contains(b, mixin)) return true;
            }
        } catch (IOException | RuntimeException ignored) {
            // не jar чи пошкоджений
        }
        return false;
    }

    private static boolean contains(byte[] b, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= b.length; i++) {
            for (int j = 0; j < needle.length; j++) if (b[i + j] != needle[j]) continue outer;
            return true;
        }
        return false;
    }
    /** 12.12.2026 (тікет #365): «Packet type class_9154[id=marlowcrystal:opt_out] is already registered!». */
    static final Pattern PACKET_TWICE = Pattern.compile("Packet type [^\\[\\r\\n]*\\[id=([a-z0-9_.\\-]+):[^\\]\\r\\n]+\\] is already registered");
    /** Fabric: «Could not execute entrypoint stage 'client' due to errors, provided by 'pvp-essentials-refined'». */
    static final Pattern ENTRYPOINT_BY = Pattern.compile("entrypoint stage '[a-z_]+' due to errors, provided by '([A-Za-z0-9_\\-.]+)'");
    /**
     * 12.12.2026 (тікет #364): «FileSystemException: C:\...\config\xaerominimap-common.txt -> ...backup0: The process cannot
     * access the file because it is being used by another process» (і українська, і російська Windows). Перший шлях до « -> »
     * або до двокрапки з пробілом перед текстом причини.
     * <p>
     * 24.12.2026 (тікет #649, CodeChickenLib на 1.7.10): стара Java пише «FileNotFoundException: asm\\ccl_modular\\dh.txt
     * (Процесс не может получить доступ к файлу...)», шлях від теки гри. Виходило «Файли гри пошкоджені».
     */
    static final Pattern FILE_BUSY = Pattern.compile("(?:FileSystemException: ([A-Za-z]:[^\\r\\n]+?)(?: -> [^\\r\\n]+?)?: |FileNotFoundException: ([^\\r\\n(]+?) \\()(?:The process cannot access the file because it is being used by another process"
            + "|Процес не може отримати доступ до файлу|Процесс не может получить доступ к файлу)");
    /** Forge 1.12: «LoaderExceptionModCrash: Caught exception from ICBM ComputerCraft Addon (icbmcc)». */
    static final Pattern FORGE12_CAUGHT = Pattern.compile("LoaderExceptionModCrash: Caught exception from ([^\\r\\n]+?) \\(([A-Za-z0-9_\\-.]+)\\)");
    /** Forge 1.13+ і NeoForge: «Failed to create mod instance. ModID: dragonrise_reforge, class ...» (тікет #474). */
    static final Pattern FORGE_MOD_INSTANCE = Pattern.compile("Failed to create mod instance\\. ModID: ([A-Za-z0-9_\\-.]+)");

    private static final Pattern ZIP_BROKEN = Pattern.compile("java\\.util\\.zip\\.ZipException(?!: ZipFile closed)(?=[:\\s]|$)");

    /** Код гри, Java, завантажувачів чи спільних бібліотек. */
    static boolean platform(String cls) {
        return platformClass(cls) || libraryClass(cls);
    }

    /** Код гри, Java і завантажувачів: не «мод, який звертається». */
    private static boolean platformClass(String cls) {
        for (String p : new String[]{"java.", "javax.", "jdk.", "sun.", "com.sun.", "net.minecraft.", "com.mojang.", "net.fabricmc.",
                "org.quiltmc.", "cpw.mods.", "net.minecraftforge.", "net.neoforged.", "org.spongepowered.", "com.llamalad7.",
                "org.objectweb.", "kotlin.", "scala."}) {
            if (cls.startsWith(p)) return true;
        }
        return false;
    }

    /** Рядок журналу гри з рівнем INFO, WARN, DEBUG чи TRACE: «[12:00:00] [Render thread/WARN]: ...» чи «[main/INFO]». */
    private static final Pattern QUIET_LINE = Pattern.compile("^(?:\\[[^\\]]*\\] )?\\[[^\\]]*/(?:INFO|WARN|DEBUG|TRACE)\\]");

    /** Рядок стеку необробленого винятку, виведений через STDERR (див. {@link #withoutQuietLines}); кінець збігу це сам текст. */
    private static final Pattern STDERR_TRACE = Pattern.compile(
            // 17.12.2026 (тікет #467, Forge 1.20.1, SuperMartijn642's Core Lib 1.1.24a): Java без номерів рядків пише
            // «uncaughtException:-1» і «printEnclosedStackTrace:-1» (Caused by усередині). Раніше лише «:660» і
            // printStackTrace, тож блок вильоту йшов у шум, і було «Причину визначити не вдалося»
            "\\[STDERR/?\\]: \\[java\\.lang\\.(?:ThreadGroup:uncaughtException|Throwable:(?:locked)?[pP]rint(?:Enclosed)?StackTrace):-?\\d+\\]: ");

    /** 14.12.2026: рядок внутрішнього журналу log4j (StatusLogger): час ISO на початку, «2026-12-14T08:25:56.616Z потік РІВЕНЬ ...». */
    private static final Pattern STATUS_LINE = Pattern.compile("^\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\S* ");

    /** Текст без рядків {@link #QUIET_LINE} і їх продовжень (рядки без «[» на початку), доки не почнеться новий запис. */
    static String withoutQuietLines(String t) {
        StringBuilder out = new StringBuilder(t.length());
        boolean quiet = false, uncaught = false;
        for (String line : t.split("\n", -1)) {
            // 12.12.2026 (тікет #374, Forge 1.20.1 з Connector і TaCZ): необроблений виняток головного потоку Forge пише
            // через STDERR з рівнем INFO («[main/INFO] [STDERR/]: [java.lang.ThreadGroup:uncaughtException:698]: ...», далі
            // «[java.lang.Throwable:printStackTrace:660]: Caused by: ...»). Як INFO він ішов у шум, і «Critical injection
            // failure ... tacz.mixins.json» аналізатор не бачив: «Причину визначити не вдалося». Цей блок це сам виліт:
            // лишаємо його, без префікса, як звичайний стек
            Matcher se = line.startsWith("[") ? STDERR_TRACE.matcher(line) : null;
            if (se != null && se.find() && (uncaught || line.contains("ThreadGroup:uncaughtException"))) {
                uncaught = true;
                quiet = false;
                out.append(line.substring(se.end())).append('\n');
                continue;
            }
            if (line.startsWith("[")) uncaught = false;
            if (line.startsWith("[")) quiet = QUIET_LINE.matcher(line).find();
            // 14.12.2026 (тікет #407, Forge 26.3 на Windows): log4j сам не зміг записати рядок у журнал і пише про це своїм
            // рядком з часом без «[» («2026-12-14T08:25:56Z Server Pinger #0 ERROR An exception occurred processing
            // Appender DebugFile»), далі стек. Там був netty, який пробує мережевий модуль Linux і Mac («Could not
            // initialize class io.netty.channel.epoll.Native», «Only supported on Linux»), а гра працювала далі. Збій запису
            // журналу гру не валить, а його NoClassDefFoundError давав «Файли гри пошкоджені, перевстанови пак»
            else if (STATUS_LINE.matcher(line).find()) quiet = line.contains("ERROR An exception occurred processing Appender");
            // 04.12.2026 (тікет #231): необроблений виняток Java пише в консоль без «[»; це новий запис, а не продовження
            // попереднього WARN (там був «COM exception ... PagingFile», і весь стек вильоту з міксином пропадав)
            else if (line.startsWith("Exception in thread ")) quiet = false;
            if (!quiet) out.append(line).append('\n');
        }
        return out.toString();
    }

    /** Пошук відомих причин у тексті звіту чи лога. Пакетний доступ для перевірки. */
    static Diagnosis match(String t, File source) {
        return match(t, source, null);
    }

    /**
     * 30.11.2026 (тікет #142): мод, на який посилаються дані збірки, у ній таки є (не та версія). Мод шукається і серед
     * модів модпаку, які не можна вимкнути: тут важливо лише, чи він є.
     */
    private static Diagnosis withDataMod(Instance instance, Diagnosis d) {
        try {
            String id = d.modName.toLowerCase(java.util.Locale.ROOT);
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (m.enabled && com.gummer.launcher.manage.ModInfo.of(m.file).provides.contains(id)) {
                    d.modPresent = true;
                    break;
                }
            }
        } catch (RuntimeException ignored) {
            // як «мода немає»
        }
        return d;
    }

    /**
     * 30.11.2026 (тікет #142, Cube Warper: «Failed to get element incision:carrion» у
     * {@code hexahedron:worldgen/configured_feature/carrion_maw.json from pack KubeJS Resource Pack [data]}): дані світу
     * (датапак, KubeJS) посилаються на мод, якого немає, і гра падає на створенні чи завантаженні світу. Мод це простір
     * імен з посилання; «minecraft» і простір імен самого файлу пропускаються.
     */
    private static final Pattern REGISTRY_ELEMENT = Pattern.compile("Failed to get element ([a-z0-9_.\\-]+):([a-z0-9_./\\-]+)");
    private static final Pattern REGISTRY_PACK = Pattern.compile("Failed to parse ([a-z0-9_.\\-]+):\\S+ from pack ([^\\r\\n\\[]+?)\\s*(?:\\[|$)", Pattern.MULTILINE);

    static Diagnosis worldDataMissing(String t, File source) {
        if (!t.contains("Failed to load registries due to above errors") && !t.contains("Registry loading errors")) return null;
        Matcher el = REGISTRY_ELEMENT.matcher(t);
        Matcher pack = REGISTRY_PACK.matcher(t);
        String packName = null, own = null;
        if (pack.find()) {
            own = pack.group(1);
            packName = pack.group(2).trim();
        }
        while (el.find()) {
            String ns = el.group(1);
            if ("minecraft".equals(ns) || ns.equals(own)) continue;
            Diagnosis d = new Diagnosis("worldDataMissing", Action.REINSTALL, ns, source, null, ns);
            d.depName = packName;
            return d;
        }
        return null;
    }

    /**
     * 30.12.2026 (тікет #769, Extra Enchantments 2.1.3 для 1.21.1): «Failed to parse enchants:enchantment/poison_aspect.json
     * from pack mr_extra_enchantments», у файлі бракує двокрапки (MalformedJsonException), і гра падає на створенні будь-якого
     * світу. У стеку звіту мода немає (файл читає сама гра), тож мод беремо з назви пакета: у Fabric це id мода, у Forge і
     * NeoForge «mod:id» чи «mod/id». Лише коли на цьому впала гра: для наявного світу вона показує своє вікно і живе далі.
     */
    static Diagnosis modBadData(Instance instance, String t, String crashText, File source) {
        if (t == null || crashText == null || !crashHead(crashText).contains("Failed to load registries due to above errors")) return null;
        if (worldDataMissing(t, source) != null) return null;
        Matcher pack = REGISTRY_PACK.matcher(t.substring(Math.max(0, t.lastIndexOf("Registry loading errors"))));
        while (pack.find()) {
            String id = pack.group(2).trim().toLowerCase(java.util.Locale.ROOT).replaceFirst("^mod[:/]", "");
            for (com.gummer.launcher.manage.InstanceMods.Mod mod : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!mod.enabled) continue;
                com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(mod.file);
                if (!info.provides.contains(id)) continue;
                String name = info.name != null ? info.name : mod.file.getName();
                return new Diagnosis("modBadData", mod.locked ? Action.NONE : Action.DISABLE_MOD, name, source, mod.locked ? null : mod.file, name);
            }
        }
        return null;
    }

    /**
     * 30.11.2026 (тікет #171): Java впала в нативному коді, а верхній Java-кадр у hs_err це виклик OpenGL чи вікна
     * LWJGL (Sodium малював чанки: {@code GL32C.nglMultiDrawElementsBaseVertex}). Сам драйвер у стеку буває без назви
     * DLL (лише адреса), тож {@link #DRIVER_DLL} його не бачив і причина була «невідомо».
     */
    private static final Pattern HS_FIRST_JAVA_FRAME = Pattern.compile(
            "\\nJava frames:[^\\n]*\\n[Jj]\\s+(?:[0-9]+\\s+)?(?:c[12]\\s+)?(?:\\S+/)?([A-Za-z0-9_$.]+)\\.[A-Za-z0-9_$<>]+\\(");

    /**
     * 02.12.2026 (тікет #193, AMD Radeon HD 7400M / 7520G, Windows 11, ванільний 26.3): драйвер не дав грі контекст
     * OpenGL, і LWJGL зупинив Java вже на першому виклику: «FATAL ERROR in native method: [LWJGL] ... No context is current».
     * Лише коли це сталось під час створення графіки гри (GlDevice, GlBackend.createDevice, вікно, Minecraft.<init>):
     * мод, який малює не з того потоку, дає той самий рядок, і тоді драйвер не винен.
     */
    /**
     * 23.12.2026 (тікет #594, Forge 1.7.10): звіт про збій внутрішнього сервера сам пише «GL info: ~~ERROR~~
     * RuntimeException: No OpenGL context found in the current thread», бо збирається не в потоці малювання. Це є в
     * КОЖНОМУ такому звіті старих версій, і будь-який виліт світу ставав «Проблема з драйвером відеокарти».
     */
    static final Pattern NO_GL_CONTEXT = Pattern.compile("(?m)^(?!.*GL info: ~~ERROR~~).*No OpenGL context found");

    static boolean noGlContext(String t) {
        int i = t.indexOf("No context is current");
        if (i < 0) return false;
        String after = t.substring(i, Math.min(t.length(), i + 1500));
        return after.contains("GlBackend.createDevice") || after.contains("GlDevice.<init>")
                || after.contains("platform.Window.<init>") || after.contains("client.Minecraft.<init>");
    }

    static boolean glFrame(String t) {
        if (!t.contains("EXCEPTION_ACCESS_VIOLATION") && !t.contains("SIGSEGV")) return false;
        Matcher m = HS_FIRST_JAVA_FRAME.matcher(t);
        while (m.find()) {
            String cls = m.group(1);
            if (cls.startsWith("org.lwjgl.opengl.") || cls.startsWith("org.lwjgl.glfw.") || cls.startsWith("org.lwjgl.system.JNI")) return true;
        }
        return false;
    }

    /** @param crashText текст свіжого звіту про збій або null (звіту немає) */
    static Diagnosis match(String t, File source, String crashText) {
        // 20.11.2026: без рядків журналу рівня INFO, WARN, DEBUG і TRACE. Гра пише туди нешкідливі речі, які збігались
        // із причинами: попередження Mixin «... from mod sspb::...» (тест: вбита ззовні гра показала «вбив мод Sodium
        // Shadowy Path Blocks»), необов'язкова сумісність з NoClassDefFoundError. Справжня причина буває в ERROR, FATAL,
        // у стеку (рядки без рівня) або у звіті про збій
        String strict = withoutQuietLines(t);
        // 18.11.2026 (власник обрав: «помічник при вильоті розпізнає цей текст і пише гравцю по-людськи»): модпак, автори
        // якого дозволяють гру лише зі свого лаунчера (Official Grand Theft Warzone, мод GtwNpc: «Invalid minecraft
        // configuration. Unsupported launcher. Stopping.»). Це їхній захист, лаунчер його не обходить. Першим: у такому
        // лозі є й інші помилки (текстури, моделі), але гру зупинила саме ця перевірка
        if (t.contains("Unsupported launcher") || t.contains("unsupported launcher")) {
            return new Diagnosis("launcherLocked", Action.NONE, null, source);
        }
        // 19.11.2026 (власник: «Неправильні аргументи JVM. -- го»): Java не знає параметра запуску і навіть не стартує.
        // Текст самої Java, точний; кнопка «Прибрати» буде, лише якщо цей параметр вписано в налаштуваннях гравцем
        Matcher jvm = Pattern.compile("Unrecognized VM option '([^'\n]+)'|Improperly specified VM option '([^'\n]+)'"
                + "|Missing \\+/- setting for VM option '([^'\n]+)'|VM option '([^'\n]+)' is (?:experimental|diagnostic) and must be enabled"
                + "|Unrecognized option: (\\S+)").matcher(t);
        if (jvm.find()) {
            return new Diagnosis("jvmArg", Action.JVM_ARG, firstGroup(jvm), source);
        }
        // 04.12.2026 (тікет #210): Minecraft 26.x і Sodium самі перевіряють драйвер: «The game failed to start because the
        // currently installed Intel Graphics Driver is not compatible. Installed version: ... Required version: ...»
        Matcher drv = DRIVER_TOO_OLD.matcher(t);
        if (drv.find()) {
            Matcher gpu = GPU_NAME.matcher(t);
            String name = gpu.find() ? (gpu.group(1) != null ? gpu.group(1) : gpu.group(2)).trim() : drv.group(1);
            Diagnosis out = new Diagnosis("driverTooOld", Action.DRIVERS, drv.group(1), source, null, name);
            out.driverHave = drv.group(2);
            out.driverNeed = drv.group(3);
            return out;
        }
        if (t.contains("java.lang.OutOfMemoryError") || t.contains("Java heap space")
                || t.contains("GC overhead limit exceeded")) {
            return new Diagnosis("memory", Action.MEMORY, null, source);
        }
        if (t.contains("Could not reserve enough space for") || t.contains("Invalid maximum heap size")
                || t.contains("There is insufficient memory for the Java Runtime Environment")) {
            return new Diagnosis("memoryTooHigh", Action.MEMORY, null, source);
        }
        // 1.32.2: Mac з Apple Silicon, нативна бібліотека під іншу архітектуру (старий лаунчер чи своя Java в налаштуваннях)
        if (t.contains("incompatible architecture") && t.contains("UnsatisfiedLinkError")) {
            return new Diagnosis("macArch", Action.REINSTALL, null, source);
        }
        if (t.contains("UnsupportedClassVersionError") || t.contains("has been compiled by a more recent version of the Java Runtime")) {
            // 04.12.2026 (тікет #230): мод зібрано під новішу Java, ніж просить версія гри (Veinminer під Java 21, class
            // 65, у збірці Fabric 1.20.1 на Java 17). «Перевстановити» ставило ту саму Java 17, і гравець ходив по колу.
            // Тепер номер потрібної Java (class - 44) і кнопка запускати збірку на ній.
            Matcher cv = CLASS_VERSION.matcher(t);
            int need = 0;
            while (cv.find()) need = Math.max(need, Integer.parseInt(cv.group(1)) - 44);
            Matcher have = CLASS_VERSION_HAVE.matcher(t);
            int known = have.find() ? Integer.parseInt(have.group(1)) - 44 : 0;
            if (need >= 8 && need > known) {
                Matcher who = CLASS_NAME.matcher(t);
                // ім'я класу без пакета («Veinminer»), щоб гравець упізнав мод; повна назва в лозі гри
                String cls = who.find() ? who.group(1).substring(who.group(1).lastIndexOf('/') + 1) : null;
                return new Diagnosis("javaVersion", Action.NEWER_JAVA, String.valueOf(need), source, null, cls);
            }
            return new Diagnosis("javaVersion", Action.REINSTALL, null, source);
        }
        Diagnosis world = worldMods(t, source);
        if (world != null) return world;
        // 06.12.2026 (тікет #270): анімована текстура ресурс-пака (часто ресурс-пака сервера) замала для вибраних «Рівнів
        // MIP-текстур»: «mipLevels must be at most 4 for a texture of width 8 and height 8». Гра падає під час завантаження
        // ресурсів; з меншим значенням у налаштуваннях графіки текстура вантажиться
        Matcher mip = MIP_LEVELS.matcher(t);
        if (mip.find()) {
            Diagnosis m = new Diagnosis("mipLevels", Action.LOWER_MIPMAP, null, source);
            // «at most 4 ... (asked for 5 mipLevels)»: рівнів разом з основним на один більше за «Рівні MIP-текстур»
            m.mipMax = Integer.parseInt(mip.group(1)) - 1;
            m.serverPack = SERVER_PACK.matcher(t).find();
            return m;
        }
        // 07.12.2026 (тікет #284): Minecraft 26.x малює через Vulkan (у налаштуваннях «Графічний API», позначений
        // експериментальним), і гра впала саме в ньому: «VK_ERROR_OUT_OF_DEVICE_MEMORY: Failed to create image» у
        // com.mojang.renderpearl.backend.vulkan. Раніше «невідомо». На OpenGL така гра зазвичай іде. Стек Vulkan рахуємо
        // лише в crash-звіті: у latest.log бувають незламні винятки Vulkan («swapchain out of date»), з якими гра працює.
        // І те, і те без рядків INFO та WARN: «VK_ERROR_OUT_OF_DATE_KHR» у попередженні не причина чужого вильоту
        if (VK_ERROR.matcher(strict).find() || (t.contains("---- Minecraft Crash Report ----") && VULKAN_FRAME.matcher(strict).find())) {
            return new Diagnosis("vulkan", Action.USE_OPENGL, null, source);
        }
        if (t.contains("Pixel format not accelerated") || t.contains("WGL: The driver does not appear to support OpenGL")
                || t.contains("GLFW error 65542") || t.contains("GLFW error 65543") || NO_GL_CONTEXT.matcher(t).find()
                || t.contains("OpenGL 3.2 is required") || t.contains("Couldn't set pixel format")
                // Linux (1.32): Mesa/GLX без потрібного OpenGL або без драйвера
                || t.contains("libGL error") || t.contains("GLXBadFBConfig") || t.contains("GLX: No GLXFBConfigs")
                || t.contains("GLX: Failed to load GLX") || t.contains("Failed to load libGL")
                || DRIVER_DLL.matcher(t).find() || noGlContext(t)) {
            return new Diagnosis("driver", Action.DRIVERS, null, source);
        }
        // 08.12.2026 (тікет #310, AMD Radeon HD 6450, Minecraft 26.2): «IllegalStateException: Failed to wait for frame
        // completion» у GlCommandEncoder.submit: гра пів години працювала, і відеокарта перестала відповідати (драйвер не
        // закінчив кадр). Модів у стеку немає, а було «причину визначити не вдалося»
        if (glFrame(t) || t.contains("---- Minecraft Crash Report ----") && strict.contains("Failed to wait for frame completion")) {
            Diagnosis gl = new Diagnosis("driver", Action.DRIVERS, null, source);
            gl.glCrash = true;
            return gl;
        }
        // 25.11.2026 (тікет #122): моди вимагають новіший завантажувач. Вище «застарілої залежності»: Fabric пише це тими
        // самими словами («requires version 0.17.2 or later of mod 'Fabric Loader'»), і порада оновити мод тут хибна
        // 16.12.2026 (тікет #450, Glow Trims 1.1): автор зібрав jar з незаповненим шаблоном («${version} requires version
        // ${loader_version} of mod 'Fabric Loader'»). Вище за старий завантажувач і конфлікт: винен лише сам файл мода
        Matcher template = UNFILLED_TEMPLATE.matcher(t);
        if (template.find()) return new Diagnosis("modBadFile", Action.NONE, template.group(1).trim(), source);
        // 19.12.2026 (тест 66, NeoForge 21.1.268): «File ...\mods\x.jar is not a valid mod file» на екрані помилок модів.
        // Файл пошкоджений або автор зібрав опис мода з помилкою (тут діапазон версій з однаковими межами, який FML 4 не
        // приймає). Раніше вікна не було зовсім: гравець натискав «Вийти з гри», і причину ніхто не розбирав
        Matcher invalid = INVALID_MOD_FILE.matcher(t);
        if (invalid.find()) return new Diagnosis("modInvalidFile", Action.NONE, invalid.group(1).trim(), source);
        Diagnosis loader = loaderTooOld(t, source);
        if (loader != null) return loader;
        Diagnosis pinned = modPinsLoader(t, source);
        if (pinned != null) return pinned;
        // 17.11.2026: моду бракує іншого мода. Fabric: «Mod 'Sodium Extra' (sodium-extra) 0.5.4 requires any version of
        // sodium, which is missing!»; Forge і NeoForge: «Mod ID: 'architectury', Requested by: 'rei'»
        Matcher fabricMissing = Pattern.compile("Mod '([^'\\n]+)' \\([A-Za-z0-9_\\-]+\\)[^\\n]*? requires [^\\n]*?(?:of (?:mod )?)'?([^'\\n,]+?)'?(?: \\([A-Za-z0-9_\\-]+\\))?, which is missing").matcher(t);
        if (fabricMissing.find()) {
            return new Diagnosis("missingDep", Action.NONE, fabricMissing.group(1).trim() + " → " + fabricMissing.group(2).trim(), source);
        }
        // 13.12.2026 (тікети #388, #389, Zoomify 2.17.2 для 26.4): мод запускається через мовний адаптер Kotlin, а
        // в його fabric.mod.json залежності fabric-language-kotlin немає (на Modrinth вона «required»), тож Fabric не
        // пише «which is missing», а падає «Could not find adapter 'kotlin' (mod zoomify!)». Було «Причину визначити не вдалося»
        Matcher adapter = Pattern.compile("Could not find adapter '(kotlin|scala)' \\(mod ([A-Za-z0-9_\\-]+)!\\)").matcher(t);
        if (adapter.find()) {
            String lang = "kotlin".equals(adapter.group(1)) ? "fabric-language-kotlin" : "fabric-language-scala";
            return new Diagnosis("missingDep", Action.NONE, adapter.group(2) + " → " + lang, source);
        }
        Matcher forgeMissing = Pattern.compile("Mod ID: '([A-Za-z0-9_\\-]+)', Requested by: '([A-Za-z0-9_\\-]+)'").matcher(t);
        if (forgeMissing.find() && t.contains("[MISSING]")) {
            return new Diagnosis("missingDep", Action.NONE, forgeMissing.group(2) + " → " + forgeMissing.group(1), source);
        }
        // 17.11.2026: залежність стоїть, але стара (The Pixelmon Modpack: «Mod pixelmon only supports byg 1.3.4 or above
        // Currently, byg is 1.1.6»). Forge 1.16: «requires/only supports X V or above»; Forge 1.17+: «Expected range»;
        // Fabric: «requires version V or later of ..., but only the wrong version is present»
        Matcher oldForge = Pattern.compile("Mod ([A-Za-z0-9_\\-]+) (?:requires|only supports) ([A-Za-z0-9_\\-]+) (\\S+) or above\\s*Currently, [A-Za-z0-9_\\-]+ is (\\S+)").matcher(t);
        if (oldForge.find()) {
            // «Currently, byg is not installed»: залежності немає зовсім
            if ("not".equals(oldForge.group(4))) return new Diagnosis("missingDep", Action.NONE, oldForge.group(1) + " → " + oldForge.group(2), source);
            return new Diagnosis("depTooOld", Action.NONE, oldForge.group(1) + " → " + oldForge.group(2) + " " + oldForge.group(3) + "+", source);
        }
        Matcher oldForge2 = Pattern.compile("Mod ID: '([A-Za-z0-9_\\-]+)', Requested by: '([A-Za-z0-9_\\-]+)', Expected range: '[\\[(]([^,'\\]]+)[^']*', Actual version: '([^'\\[]+)'").matcher(t);
        if (oldForge2.find()) {
            Diagnosis newer = depTooNew(oldForge2.group(2), oldForge2.group(1), oldForge2.group(), oldForge2.group(4), source);
            if (newer != null) return newer;
            return new Diagnosis("depTooOld", Action.NONE, oldForge2.group(2) + " → " + oldForge2.group(1) + " " + oldForge2.group(3) + "+", source);
        }
        Matcher exactForge = EXACT_DEP.matcher(t);
        if (exactForge.find() && !"not".equals(exactForge.group(4))) {
            Diagnosis newer = depTooNew(exactForge.group(1), exactForge.group(2),
                    "Expected range: '[" + exactForge.group(3) + "]'", exactForge.group(4), source);
            if (newer != null) return newer;
        }
        Matcher oldFabric = Pattern.compile("Mod '([^'\\n]+)' \\([A-Za-z0-9_\\-]+\\)[^\\n]*? requires version (\\S+) or later of (?:mod )?'?([^'\\n,]+?)'?(?: \\([A-Za-z0-9_\\-]+\\))?, but only the wrong version is present").matcher(t);
        if (oldFabric.find()) {
            return new Diagnosis("depTooOld", Action.NONE, oldFabric.group(1).trim() + " → " + oldFabric.group(3).trim() + " " + oldFabric.group(2) + "+", source);
        }
        // 05.12.2026 (тікети #223, #224, #250): два моди несуть ту саму бібліотеку, і Java відмовляється будувати модулі
        // («Modules luna_minecraft and e4all export package io.netty.incubator.codec.quic to module dungeonsdelight»).
        // Гра падає до першого кадру, звіту про збій немає. Кнопку «Вимкнути» дасть withPackageClash
        Matcher clash = PACKAGE_CLASH.matcher(t);
        if (clash.find()) {
            Diagnosis c = new Diagnosis("packageClash", Action.NONE, clash.group(1) + " / " + clash.group(2), source);
            c.depId = clash.group(3);
            return c;
        }
        // 20.12.2026 (тікет #551): мод несе всередині (jar-in-jar) другу копію бібліотеки, яка вже є у Forge: «Module
        // hordes reads more than one module named com.electronwill.nightconfig.toml». Названий модуль (hordes) лише перший,
        // хто читає обидві копії, винний інший: CorgiLib 4.0.2.0 з night-config 3.6.7 поруч з 3.6.4 у Forge 47.2.17.
        // Власника копії шукає withLibOwner за пакетом
        Matcher twice = LIB_TWICE.matcher(t);
        if (twice.find()) {
            Diagnosis c = new Diagnosis("libTwice", Action.NONE, twice.group(2), source, null, null);
            c.depName = twice.group(2);
            return c;
        }
        // 07.12.2026 (тікет #297): на Forge 1.12.2 e4all несе свою бібліотеку Mixin (MixinTweaker у маніфесті), а інший мод
        // збірки (PortalGunFixer) свою: «IMixinServiceBootstrap: Provider ...ModLauncherBootstrap not a subtype», гра падає
        // до меню. Як packageClash: withFriendOrPair дасть friendModClash з кнопкою «Вимкнути» для e4all
        Matcher mixinFriend = MIXIN_FRIEND.matcher(t);
        Matcher mixinOther = MIXIN_OTHER.matcher(t);
        if (t.contains("IMixinServiceBootstrap") && t.contains("not a subtype") && mixinFriend.find() && mixinOther.find()
                && !friendNetMod(mixinOther.group(1))) {
            Diagnosis c = new Diagnosis("packageClash", Action.NONE, mixinFriend.group(1) + " / " + mixinOther.group(1), source);
            c.depId = "org.spongepowered.asm";
            return c;
        }
        // 07.12.2026 (тікет #290): два моди міняють те саме налаштування Sodium («Multiple overlays for option
        // 'sodium:quality.filtering_mode'! Sources: iris and vitrail»), і Sodium зупиняє гру. У стеку лише сам Sodium, тож
        // раніше винним називався він. Є звіт про збій: лише з нього
        // 12.12.2026 (тікет #365, Fabric 1.21.11): «Packet type class_9154[id=marlowcrystal:opt_out] is already registered!»
        // з «provided by 'pvp-essentials-refined'»: PvP Essentials Refined несе в собі код Marlow's Crystal Optimizer, а той
        // стоїть ще й окремим модом, і пакет реєструється вдруге. Раніше «винен pvp-essentials-refined» з порадою вимкнути
        // його, хоча зайвий тут окремий дубль
        Matcher packet = PACKET_TWICE.matcher(crashText != null ? crashText : t);
        if (packet.find()) {
            Matcher by = ENTRYPOINT_BY.matcher(crashText != null ? crashText : t);
            String owner = by.find() ? by.group(1) : null;
            if (owner != null && !owner.equalsIgnoreCase(packet.group(1))) {
                // {1} (modName) окремий мод-дубль: на нього кнопка «Вимкнути»; {2} (depName) мод, що несе його в собі
                Diagnosis c = new Diagnosis("packetTwice", Action.NONE, owner + " / " + packet.group(1), source, null, packet.group(1));
                c.depName = owner;
                c.depId = owner;
                return c;
            }
        }
        // 12.12.2026 (тікет #364, Main 26.2): мод не зміг перейменувати свій конфіг («FileSystemException: ...\config\
        // xaerominimap-common.txt -> ...backup0: The process cannot access the file because it is being used by another
        // process»). Файл тримає інша програма: найчастіше друга копія гри з цієї збірки, що ще не закрилась (у тому ж
        // лозі «Unable to delete file ...\logs\latest.log»), або антивірус. Раніше «винен Xaero's Minimap» з порадою вимкнути
        // мод, який тут ні до чого
        Matcher busy = FILE_BUSY.matcher(crashText != null ? crashText : t);
        if (busy.find()) {
            String file = (busy.group(1) != null ? busy.group(1) : busy.group(2)).trim();
            int slash = Math.max(file.lastIndexOf('\\'), file.lastIndexOf('/'));
            return new Diagnosis("fileBusy", Action.NONE, slash >= 0 ? file.substring(slash + 1) : file, source);
        }
        Matcher option = OPTION_CLASH.matcher(crashText != null ? crashText : t);
        if (option.find()) {
            Diagnosis c = new Diagnosis("optionClash", Action.NONE, option.group(1) + " / " + option.group(2), source, null, option.group(1));
            c.depName = option.group(2);
            return c;
        }
        // 28.12.2026 (тікет #737, Fabric 26.2): два різні AutoTotem з Modrinth, і обидва мають autototem.mixins.json. Fabric
        // Loader зупиняє гру ще до її старту і називає обидва моди. Кнопки «Вимкнути» для кожного, як в optionClash
        Matcher sameConfig = MIXIN_CONFIG_CLASH.matcher(t);
        if (sameConfig.find()) {
            Diagnosis c = new Diagnosis("optionClash", Action.NONE, sameConfig.group(1) + " / " + sameConfig.group(2), source, null, sameConfig.group(1));
            c.depName = sameConfig.group(2);
            c.depId = MIXIN_CONFIG;
            return c;
        }
        // 05.12.2026 (тікет #249): мод викликає метод класу гри, якого в цій версії гри немає (e4all 2.5.5+ на Fabric
        // 1.19: «AbstractMethodError: Receiver class link.e4all.E4allTranslations$FallbackLanguage does not define or
        // inherit an implementation of the resolved method ... of abstract class net.minecraft.class_2477»). Мод зроблено
        // під іншу версію гри; винного шукає withClassJar за класом
        Matcher am = ABSTRACT_GAME.matcher(t);
        if (am.find()) {
            Diagnosis c = new Diagnosis("modCrash", Action.NONE, guessModId(am.group(1)), source);
            c.missingClass = am.group(1).replace('.', '/') + ".class";
            return c;
        }
        Matcher dup = Pattern.compile("Mod ([A-Za-z0-9_\\-]+) is present multiple times|Found duplicate mods?[^\\n]*?([A-Za-z0-9_\\-]+)").matcher(t);
        if (dup.find()) {
            return new Diagnosis("duplicateMod", Action.REINSTALL, firstGroup(dup), source);
        }
        // 15.12.2026 (тікет #439): звичайна мінікарта Xaero і Fair-Play разом
        if (t.contains("Duplicate interface name \"xaero/common/")) {
            return new Diagnosis("duplicateMod", Action.REINSTALL, "Xaero's Minimap", source);
        }
        // 02.12.2026 (тікет #194): NeoForge і Forge, мод сам оголосив несумісність: «Mod sodium is incompatible with iris
        // below 1.12.1 / Currently, iris is 1.11.7+mc26.3». Завантажувач показує екран помилок, і раніше було «невідомо»
        Matcher fmlIncompat = Pattern.compile("Mod ([A-Za-z0-9_\\-]+) is incompatible with ([A-Za-z0-9_\\-]+)[^\\n]*\\n?\\s*Currently, [A-Za-z0-9_\\-]+ is (\\S+)").matcher(t);
        if (fmlIncompat.find()) {
            return new Diagnosis("modConflict", Action.REINSTALL, fmlIncompat.group(1) + " / " + fmlIncompat.group(2) + " " + fmlIncompat.group(3), source);
        }
        Matcher incompatible = Pattern.compile("(?:Incompatible mods? found!|ModResolutionException)[\\s\\S]{0,600}?(?:Mod '([^']+)'|mod ([A-Za-z0-9_\\-]+))").matcher(t);
        if (incompatible.find() || t.contains("Incompatible mods found!") || t.contains("ModResolutionException")) {
            return new Diagnosis("modConflict", Action.REINSTALL, firstGroupOrNull(incompatible), source);
        }
        // 25.11.2026 (тікети #111, #113, JINJI): «Контрольований доступ до папок» не дав модам записати конфіг, далі
        // ланцюжок NoClassDefFoundError і гра не змогла навіть створити crash-reports. Стоїть вище причин у модах, бо ті
        // вильоти лише наслідок, і нижче конфліктів модів, які Forge і Fabric визначають ще до будь-якого запису
        // 06.12.2026 (власник, RLCraft 2.9.2d): мод з LibLoader (TickProfiler) не скачав свою бібліотеку (jcenter закрито,
        // на Maven Central її немає), і Forge 1.12 падає ще до меню з «FileNotFoundException: https://...WhoCalled-1.1.jar».
        // Лаунчер кладе такі бібліотеки сам (LibLoaderLibs); сюди потрапляє, лише коли й дзеркала не відповіли
        if (t.contains("org.minimallycorrect.libloader") && (t.contains("FileNotFoundException") || t.contains("No way to acquire dependency")
                || t.contains("Couldn't extract/download library") || t.contains("UnknownHostException"))) {
            Matcher lib = Pattern.compile("Downloading library ([A-Za-z0-9_.\\-]+)").matcher(t);
            String name = null;
            while (lib.find()) name = lib.group(1);
            Matcher url = Pattern.compile("FileNotFoundException: https?://\\S+/([A-Za-z0-9_.\\-]+)\\.jar").matcher(t);
            if (url.find()) name = url.group(1);
            return new Diagnosis("libDownload", Action.NONE, name, source);
        }
        Matcher denied = ACCESS_DENIED.matcher(t);
        if (denied.find()) {
            String path = firstGroup(denied).trim();
            if (path.endsWith("'") || path.endsWith(",")) path = path.substring(0, path.length() - 1);
            return new Diagnosis("accessDenied", Action.WINDOWS_PROTECTION, path, source);
        }
        // 30.11.2026 (тікет #142): дані світу посилаються на мод, якого немає. Вище помилок класів: у такому лозі буває
        // NoClassDefFoundError, який мод сам зловив, а гра пішла далі
        Diagnosis data = worldDataMissing(t, source);
        if (data != null) return data;
        // 30.11.2026 (тікет #142): є звіт про збій, а NoClassDefFoundError у ньому немає: цю помилку мод зловив сам
        // («[AllTheLeaks/]: Failed to instantiate constructor»), і гра працювала далі. Причиною її не брати
        final boolean classErrorFatal = crashText == null || crashText.contains("NoClassDefFoundError")
                || crashText.contains("ClassNotFoundException");
        // 03.12.2026 (тікет #196): Minecraft не зміг записати навіть звіт про збій (у стеку кадр без імені файлу,
        // NullPointerException у CrashReportCategory), тож справжньої причини в лозі немає. Чесно кажемо, що її сховано.
        // Раніше за правила нижче: решта помилок у такому лозі (попередження міксинів) гру не валила
        if (t.contains("StackTraceElement.getFileName()") && t.contains("CrashReportCategory")) {
            return new Diagnosis("crashReportBroken", Action.NONE, null, source);
        }
        // 27.11.2026 (тікет #139): міксин мода A не вставився в клас іншого мода B («... in veil.neoforge.mixins.json:
        // compat.sodium.DefaultFluidRendererMixin from mod veil failed injection check»): винна пара, а не лише A
        // 08.12.2026 (тікет #306): необов'язковий міксин сумісності («sable ... compat.sodium») не вставився, гра це пережила
        // і впала пізніше на зовсім іншому (NPE у коді самого Sable). Звіт про збій є, а збою міксина в ньому немає: ці
        // рядки лога причиною не брати, інакше «Sable не сумісний з Sodium» і зайва заміна Sodium
        final boolean mixinFatal = crashText == null || MIXIN_FATAL.matcher(crashText).find();
        Diagnosis breaks = mixinFatal ? modBreaksMod(strict, source) : null;
        if (breaks != null) return breaks;
        Matcher mixin = Pattern.compile("Mixin apply(?: for mod ([A-Za-z0-9_\\-]+))? failed").matcher(strict);
        if (mixinFatal && mixin.find()) {
            Diagnosis failed = new Diagnosis("mixin", Action.REINSTALL, mixin.group(1), source);
            if (mixin.group(1) != null) return failed;
            // 18.12.2026 (тікет #484, Oculus, Forge 1.20.1): Forge не пише «for mod X» («Mixin apply failed oculus-batched-
            // entity-rendering.mixins.json:MixinLevelRenderer_EntityListSorting -> ...»), і вікно казало лише «Мод не зміг
            // завантажитись» без назви. Мод той, у чиєму jar лежить цей конфіг міксинів (withMod). Спершу конфіг зі звіту
            // про збій: у лозі раніше бувають збої інших міксинів, з якими гра живе
            String config = mixinConfigOf(crashText != null ? crashText : strict);
            if (config == null) config = mixinConfigOf(strict);
            if (config == null) return failed;
            Diagnosis named = new Diagnosis("mixin", Action.REINSTALL, mixinModId(config.substring(0, config.length() - ".json".length())), source);
            named.mixinConfig = config;
            return named;
        }
        // 04.12.2026 (тікети #231, #226): міксин мода не вставився в код самої гри, а рядка «Mixin apply for mod X failed»
        // немає: «Critical injection failure: ... in immediatelyfast-common.mixins.json:core.MixinGlDebug» (ImmediatelyFast з
        // OptiFine), «MixinApplyError: Mixin [mixins.superbwarfare.json:GeoModelAccessor] ... FAILED during APPLY». Мод
        // береться з назви конфігу міксинів, кнопку «Вимкнути» дасть withMod, якщо такий мод у збірці є
        Matcher inj = MIXIN_CONFIG_FAIL.matcher(strict);
        if (mixinFatal && inj.find()) {
            String id = inj.group(1) != null ? inj.group(1) : inj.group(2);
            Diagnosis named = new Diagnosis("mixin", Action.REINSTALL, mixinModId(id), source);
            named.mixinConfig = id + ".json";
            return named;
        }
        // 13.12.2026 (тікет #395, StalDayZ 1.16.5, Java 8): клас мода не прочитався посеред гри, бо Java закрила сам jar:
        // потік «Sound engine» перервали, поки він читав звук з jar мода (ClosedByInterruptException у ZipFileSystem), і
        // канал усього архіву закрився. Далі «NoClassDefFoundError: team/creative/ambientsounds/...» з «Caused by:
        // ClosedChannelException». Файли цілі, перевстановлення (яке гравець робив щодня) не допомагає; допомагає
        // перезапуск гри. Раніше за «бракує класу» і «пошкоджені файли»
        Diagnosis closedJar = classErrorFatal ? jarClosed(t, source) : null;
        if (closedJar != null) return closedJar;
        // 13.12.2026 (тікет #394, Forge 1.20.1, Create: The Great Zombie Apocalypse): «java.lang.module.FindException:
        // Module com.fasterxml.jackson.annotation not found, required by com.fasterxml.jackson.module.paramnames». Java не
        // зібрала шар модулів ще до вікна гри: модуль приносить мод (jar у jar), а потрібного йому модуля немає. Бібліотек
        // jackson у Forge немає, тож це не «лаунчер не довантажив». Раніше «причину визначити не вдалося»
        Matcher module = MODULE_NOT_FOUND.matcher(t);
        if (module.find()) {
            return new Diagnosis("moduleMissing", Action.NONE, module.group(2) + " → " + module.group(1), source);
        }
        // 25.11.2026: мод звертається до класу іншого мода, якого немає (див. withClassOwner): перший рядок стеку після
        // NoClassDefFoundError у коді мода, а не гри чи завантажувача, і бракує не класу самої гри
        // 09.12.2026 (тікети #321, #322): кадр NeoForge буває з кількома префіксами («TRANSFORMER/minecraft@1.21.1/»), а
        // метод може бути обробником міксину іншого мода в класі гри («SystemReport.handler$blg000$iris$fillSystemDetails»):
        // тоді клас гри не винен, звертається мод iris. Раніше такий кадр не розпізнавався, і було «файли пошкоджені»
        Matcher ncd = Pattern.compile("NoClassDefFoundError: ([A-Za-z0-9_$./]+)[^\\n]*\\n\\s*at (?:[A-Za-z0-9_.@+\\-]+/{1,2})*([A-Za-z0-9_$.]+)\\.([A-Za-z0-9_$<>]+)\\(").matcher(strict);
        while (classErrorFatal && ncd.find()) {
            String missing = ncd.group(1).replace('/', '.');
            Matcher mixinHandler = MIXIN_HANDLER.matcher(ncd.group(3));
            if (mixinHandler.find() && !missing.startsWith("net.minecraft.") && !missing.startsWith("com.mojang.")) {
                return new Diagnosis("modClassMissing", Action.NONE, MIXIN_FRAME + mixinHandler.group(1) + " → " + missing, source);
            }
            // 29.11.2026 (тікет #162): бракує класу самого завантажувача: не «мод не підходить іншому моду», а мод під іншу
            // версію Forge чи NeoForge (правило modLoaderApi нижче)
            if (missing.startsWith("net.minecraft.") || missing.startsWith("com.mojang.") || missing.startsWith("net.minecraftforge.")
                    || missing.startsWith("net.neoforged.")) continue;
            if (platformClass(ncd.group(2))) {
                // 12.12.2026 (тікет #369, Forge 1.12.2): клас шукала сама Java (MethodHandleNatives.resolve), тож кадр не
                // каже, хто звертається. Але Forge 1.12 назвав мод: «LoaderExceptionModCrash: Caught exception from ICBM
                // ComputerCraft Addon (icbmcc)», а бракує класу icbm.classic.api (мод ICBM-classic іншої версії). Раніше
                // «файли пошкоджені» і «Перевстанови пак», що не допомагає
                Matcher caught = FORGE12_CAUGHT.matcher(strict);
                if (caught.find()) {
                    return new Diagnosis("modClassMissing", Action.NONE, MOD_FRAME + caught.group(2) + " → " + missing, source,
                            null, caught.group(1).trim());
                }
                // 17.12.2026 (тікет #474, Forge 1.20.1): DragonRise:Reforge 1.5.1 звертається до класу Superb Warfare
                // (IDyeableSmokeItem), якого немає в її версії 0.8.9 (інший мод збірки, MCSP, тримає саме 0.8.9). Кадр
                // defineClass1 не каже, хто звертається, але Forge назвав мод: «Failed to create mod instance. ModID:
                // dragonrise_reforge». Раніше «файли пошкоджені» і «Перевстанови пак», що не допомагає
                Matcher inst = FORGE_MOD_INSTANCE.matcher(strict);
                if (!inst.find()) {
                    String below = RareCauses.callerBelow(strict, ncd.end());
                    if (below == null || libraryClass(missing)) continue;
                    return new Diagnosis("modClassMissing", Action.NONE, below + " → " + missing, source, null,
                            below.startsWith(MOD_FRAME) ? below.substring(MOD_FRAME.length()) : null);
                }
                return new Diagnosis("modClassMissing", Action.NONE, MOD_FRAME + inst.group(1) + " → " + missing, source,
                        null, inst.group(1));
            }
            return new Diagnosis("modClassMissing", Action.NONE, ncd.group(2) + " → " + missing, source);
        }
        // 19.12.2026 (тікет #502, NeoForge 1.21.1): «MixinTransformerError» з «Caused by: ClassMetadataNotFoundException:
        // dev.ryanhcode.sable.sublevel.SubLevel». Міксин аддона tacz_aero_compat посилається на клас Sable (Create
        // Aeronautics), а Sable в збірці немає. Стек показує лише клас, у який вбудовано міксин (тут NeoForge ClientHooks
        // з міксином Sodium), тож хто посилається, шукаємо по jar увімкнених модів (REF_FRAME, withClassOwner). Раніше
        // «причину визначити не вдалось», а Бодя звинуватив Sodium
        Matcher meta = Pattern.compile("ClassMetadataNotFoundException: ([A-Za-z0-9_$.]+)").matcher(strict);
        if ((crashText == null || crashText.contains("MixinTransformerError") || crashText.contains("ClassMetadataNotFoundException")) && meta.find()) {
            String missing = meta.group(1).replace('/', '.');
            if (!missing.startsWith("net.minecraft.") && !missing.startsWith("com.mojang.") && !missing.startsWith("net.minecraftforge.")
                    && !missing.startsWith("net.neoforged.") && !missing.startsWith("java.")) {
                return new Diagnosis("modClassMissing", Action.NONE, REF_FRAME + " → " + missing, source);
            }
        }
        // 29.11.2026: вище «пошкоджених файлів»: на повному диску файли недописані, і причина саме в місці
        if (t.contains("There is not enough space on the disk") || t.contains("No space left on device")
                || t.contains("Not enough space on the disk")) {
            return new Diagnosis("disk", Action.NONE, null, source);
        }
        // 29.11.2026 (тікет #162, Kotlin For Forge 6.0.0 у Forge 1.21.11-61.2.4): моду бракує класу самого Forge чи
        // NeoForge («ClassNotFoundException: net.minecraftforge.eventbus.api.IEventExceptionHandler»): мод зроблений під
        // іншу версію завантажувача. Раніше будь-який NoClassDefFoundError був «файли пошкоджені». Лише коли завантажувач
        // назвав мод («Kotlin For Forge has class loading errors»), інакше це справді можуть бути пошкоджені файли Forge
        // 18.12.2026 (тікет #492, Mouse Tweaks 2.32 у Forge 68.0.0 для 26.4.1): так само, коли бракує не класу, а методу чи
        // поля Forge («NoSuchMethodError: 'void net.minecraftforge.common.MinecraftForge.registerConfigScreen(...)'»), раніше
        // «причину визначити не вдалося»
        Matcher api = Pattern.compile("(?:NoClassDefFoundError|ClassNotFoundException): (net[./](?:minecraftforge|neoforged)[./][A-Za-z0-9_$./]+)"
                + "|(?:NoSuchMethodError|NoSuchFieldError): '(?:[^'\\s]+ )?(net\\.(?:minecraftforge|neoforged)\\.[A-Za-z0-9_$.]+)").matcher(t);
        if (api.find()) {
            Matcher who = Pattern.compile("ModLoadingException: ([^\r\n]+?) has (?:class loading errors|failed to load correctly)"
                    + "|Failed to create mod instance\\. ModID: ([A-Za-z0-9_\\-]+)").matcher(t);
            if (who.find()) {
                Diagnosis m = new Diagnosis("modLoaderApi", Action.NONE, firstGroup(who).trim(), source);
                m.missingClass = firstGroup(api).replace('/', '.');
                return m;
            }
        }
        // 11.12.2026 (тікет #86, Forge 1.16.5): «ConcurrentModificationException» у HashBiMap під час
        // ModelBakery.processLoading. Forge вантажить моделі в кількох потоках, і два моди одночасно записали свої. Це
        // випадковий збіг у часі: наступний запуск зазвичай проходить. Раніше «причину визначити не вдалося»
        if (t.contains("---- Minecraft Crash Report ----") && strict.contains("java.util.ConcurrentModificationException")
                && strict.contains("ModelBakery")) {
            return new Diagnosis("modelRace", Action.NONE, null, source);
        }
        // 11.12.2026 (тікети #347, #348, #352, Fabric 26.4): «Error accessing file:///.../.fabric/processedMods/pride-...jar:
        // ZipException: zip END header not found». Це не файл збірки, а кеш, який Fabric сам робить з модів при запуску
        // (недописаний, на диску лишалось близько 1 ГБ). Перевстановлення паку його не чіпає, а прибрана тека
        // збирається наново. Тому раніше за «пошкоджені файли»
        Matcher fabricCache = FABRIC_CACHE.matcher(t);
        if (fabricCache.find() && (t.contains("ZipException") || t.contains("zip END header") || t.contains("zip file is empty")
                || t.contains("invalid LOC header") || t.contains("invalid CEN header"))) {
            return new Diagnosis("fabricCache", Action.CLEAR_FABRIC_CACHE, fabricCache.group(1), source);
        }
        // 21.12.2026 (тікет #557, Prominence II): «Could not execute entrypoint stage 'main' ... provided by 'create_questing'»
        // і «NoClassDefFoundError: dev/ftb/mods/ftblibrary/ui/Theme»: моду бракує іншого мода, а виходило «Файли гри
        // пошкоджені» з порадою перевстановити. Моди FTB мають id у назві пакета
        Diagnosis noFtb = entrypointWithoutFtb(crashText != null ? crashText : t, source);
        if (noFtb != null) return noFtb;
        // 28.12.2026 (тікет #468): «ZipException: ZipFile closed» це гра, що вже закривається, а не битий файл
        if (ZIP_BROKEN.matcher(t).find() || t.contains("zip END header not found") || t.contains("Invalid or corrupt jarfile")
                || classErrorFatal && strict.contains("java.lang.NoClassDefFoundError") || strict.contains("java.lang.ClassNotFoundException: net.minecraft")) {
            // 03.12.2026 (тікет #196): strict, а не t: Mixin пише «Error loading class: net/minecraft/... (ClassNotFoundException:
            // net.minecraft...)» попередженням про необов'язкові міксини під іншу версію гри, і це було «пошкоджені файли»
            return new Diagnosis("corrupt", Action.REINSTALL, null, source);
        }
        // 19.11.2026 (власник: «Зламаний конфіг моду. -- імба, давай»): Forge не зміг прочитати файл конфігу (часто
        // порожній після вимкнення світла чи вильоту під час збереження). Лише фатальний ConfigLoadingException: якщо
        // завантажувач сам пересоздав файл, цього рядка немає. Fabric-моди пишуть такі помилки по-різному, їх не чіпаємо
        Matcher cfg = Pattern.compile("ConfigLoadingException: Failed loading config file (\\S+?\\.toml) of type \\w+ for modid ([A-Za-z0-9_\\-]+)").matcher(t);
        if (cfg.find()) {
            Diagnosis c = new Diagnosis("brokenConfig", Action.RESET_CONFIG, cfg.group(1), source);
            c.depId = cfg.group(2);
            return c;
        }
        // 21.11.2026 (тікет #98): пошкоджений головний конфіг самого Forge (config/fml.toml). Forge пише про нього інакше,
        // ніж про конфіги модів («Failed to load FML config from <шлях>», причина ParsingException), і гра закривається
        // з кодом 1 ще до вікна. Рядок іде через STDERR з рівнем INFO, тож шукаємо в повному тексті. У шляху бувають
        // пробіли, тому до кінця рядка, а не \S+
        Matcher fml = Pattern.compile("Failed to load FML config from ([^\\r\\n]+?\\.toml)").matcher(t);
        if (fml.find()) {
            String path = fml.group(1).trim();
            String name = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1);
            Diagnosis c = new Diagnosis("brokenFmlConfig", Action.RESET_CONFIG, name, source);
            File direct = new File(path);
            if (direct.isFile()) c.configFile = direct;
            return c;
        }
        // 08.12.2026 (тікет #312): міксин мода A, вбудований у клас мода B, звертається до поля чи методу, якого в цій версії B
        // немає (Let It Walk Propulsion Fix і Let It Walk 1.0.0: NoSuchFieldError ... 'boolean swimming'). Примітки до кадрів
        // («... from mod letitwalkpropulsionfix») у фігурних дужках, тож правила нижче їх не бачать, і було «Гра падає на
        // істоті чи блоці у світі». Але назва методу-обробника міксина несе id мода A: «wrapOperation$ccb000$<A>$...»
        Diagnosis handler = mixinHandlerBreak(t, source);
        if (handler != null) return handler;
        // 13.12.2026 (тікети #396, #397, NeoForge 1.21.1, TerraFirma Rebirth 2): звіт сам називає мод у Description
        // («Description: Mod 'sodium_extra' failed while registering config options»: Sodium Extra 0.9.3 і Sodium 0.8.13
        // несумісні). Гра закрилась кодом 0xC0000409, і без цього правила виходило «драйвер відеокарти»
        Matcher failedMod = DESCRIPTION_MOD_FAILED.matcher(t);
        if (failedMod.find() && !BUILTIN.contains(failedMod.group(1))) {
            return new Diagnosis("modCrash", Action.NONE, failedMod.group(1), source);
        }
        // 17.11.2026: хто звалив гру. Forge і NeoForge пишуть у звіті «Suspected Mod(s): Назва (modid)», у Fabric
        // помилка в коді мода видна як «... from mod modid» у стеку
        Matcher suspected = Pattern.compile("Suspected Mods?:\\s*([^\\n(]+?)\\s*\\(([a-z0-9_\\-]+)\\)").matcher(t);
        if (suspected.find() && !BUILTIN.contains(suspected.group(2))) {
            return new Diagnosis("modCrash", Action.NONE, suspected.group(2), source);
        }
        String inFrame = suspectedInTopFrame(t);
        if (inFrame != null) return new Diagnosis("modCrash", Action.NONE, inFrame, source);
        // 01.12.2026 (проба пробного запуску помічника): Fabric не зміг запустити мод при старті і сам каже чий
        Matcher entry = Pattern.compile("Could not execute entrypoint stage '[^']+' due to errors, provided by '([a-z0-9_\\-]+)'").matcher(t);
        if (entry.find() && !BUILTIN.contains(entry.group(1))) {
            return new Diagnosis("modCrash", Action.NONE, entry.group(1), source);
        }
        // 05.12.2026 (тікет #236): без приміток NeoForge до кадрів («{neoforge:mixin[APP:blur.mixins.json:X from mod blur,
        // ...]}»): там перелік усіх модів з міксинами в цьому класі, і першим був Blur, хоча він лише читав поле
        Matcher fromMod = Pattern.compile("from mod ([a-z0-9_\\-]+)").matcher(strict.replaceAll("\\{[^}\\n]*\\}", ""));
        while (fromMod.find()) {
            if (!BUILTIN.contains(fromMod.group(1))) return new Diagnosis("modCrash", Action.NONE, fromMod.group(1), source);
        }
        // 19.11.2026 (власник: «Пошкоджений світ. -- ок»): гра падає на конкретній істоті чи блоці у світі, а винного мода
        // звіт не назвав. Координати зі звіту; бекап світу (якщо є) повертається у вікні «Збірка», «Світи»
        if (t.contains("Description: Ticking entity") || t.contains("Description: Ticking block entity")
                || t.contains("Description: Exception ticking world")) {
            Matcher at = Pattern.compile("(?:Entity's Exact location|Block location): (?:World: )?\\(?(-?[0-9]+)(?:\\.[0-9]+)?,\\s*(-?[0-9]+)(?:\\.[0-9]+)?,\\s*(-?[0-9]+)").matcher(t);
            return new Diagnosis("worldTick", Action.NONE, at.find() ? at.group(1) + " " + at.group(2) + " " + at.group(3) : null, source);
        }
        return null;
    }

    /**
     * 19.11.2026 (власник: «Старий Forge і кирилиця в шляху. -- хороша ідея з порадою. Були такі гравці»): Minecraft
     * 1.12.2 і старіші (LaunchWrapper, LWJGL 2) не запускаються з теки, у шляху до якої є не латинські літери (часто
     * ім'я користувача Windows). Лише якщо в шляху справді такі літери і в лозі одна з помилок, якою це закінчується.
     */
    private static Diagnosis oldGamePath(Instance instance, String t, File source) {
        try {
            int[] game = com.gummer.launcher.manage.McRange.parse(com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance));
            if (game == null || com.gummer.launcher.manage.McRange.cmp(game, new int[]{1, 12, 2}) > 0) return null;
            String path = instance.getContentDir().getAbsolutePath();
            boolean ascii = true;
            for (int i = 0; i < path.length(); i++) if (path.charAt(i) > 127) ascii = false;
            if (ascii) return null;
            if (t.contains("UnsatisfiedLinkError") || t.contains("Illegal character in path") || t.contains("URISyntaxException")
                    || t.contains("Could not find or load main class") || t.contains("ClassNotFoundException: net.minecraft.launchwrapper")) {
                return new Diagnosis("oldPath", Action.NONE, path, source);
            }
        } catch (RuntimeException ignored) {
            // без цієї поради
        }
        return null;
    }

    /** 06.12.2026: у шляху до збірки знак, з яким Java не працює ({@link com.gummer.launcher.util.DataDirCheck#badChar}). */
    private static Diagnosis badCharPath(Instance instance, File source) {
        try {
            String path = instance.getContentDir().getAbsolutePath();
            if (com.gummer.launcher.util.DataDirCheck.badChar(path) == null) return null;
            return new Diagnosis("badChar", Action.MOVE_DATA_DIR, path, source);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** 20.11.2026: тека збірки з літерами, яких Windows не передасть Java (лише Windows). */
    private static Diagnosis badLettersPath(Instance instance, File source) {
        try {
            String path = instance.getContentDir().getAbsolutePath();
            if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows")) return null;
            if (com.gummer.launcher.util.DataDirCheck.encodable(path)) return null;
            return new Diagnosis("badLetters", Action.MOVE_DATA_DIR, path, source);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /** Знайти пошкоджений конфіг у теці config збірки (за назвою файлу, до трьох рівнів углиб); один збіг: кнопка. */
    private static Diagnosis withConfig(Instance instance, Diagnosis d) {
        File cfgDir = new File(instance.getContentDir(), "config");
        if (d.configFile != null) return d; // уже знайдено за повним шляхом з лога (fml.toml)
        java.util.List<File> found = new java.util.ArrayList<File>();
        findByName(cfgDir, d.detail, 0, found);
        if (found.size() == 1) d.configFile = found.get(0);
        else if (found.isEmpty()) d.configFile = worldConfig(instance, d.detail);
        return d;
    }

    /**
     * 18.12.2026 (тікет #481): конфіг типу SERVER («Failed loading config file jei-server.toml of type SERVER») Forge
     * тримає у світі: {@code saves/<світ>/serverconfig}. У {@code config} його немає, тож кнопки «Скинути конфіг» не було,
     * хоча порада її називала. Береться світ, який відкривали останнім ({@code session.lock} гра пише на кожному вході).
     */
    private static File worldConfig(Instance instance, String name) {
        File[] worlds = new File(instance.getContentDir(), "saves").listFiles();
        if (worlds == null) return null;
        File best = null;
        long when = -1;
        for (File w : worlds) {
            java.util.List<File> found = new java.util.ArrayList<File>();
            findByName(new File(w, "serverconfig"), name, 0, found);
            long opened = new File(w, "session.lock").lastModified();
            if (found.size() != 1 || opened <= when) continue;
            best = found.get(0);
            when = opened;
        }
        return best;
    }

    private static void findByName(File dir, String name, int depth, java.util.List<File> out) {
        File[] files = dir.listFiles();
        if (files == null || depth > 3 || out.size() > 1) return;
        for (File f : files) {
            if (f.isFile() && f.getName().equals(name)) out.add(f);
            else if (f.isDirectory()) findByName(f, name, depth + 1, out);
        }
    }

    /**
     * 27.11.2026 (тікет #139): «Critical injection failure: ... in veil.neoforge.mixins.json:compat.sodium.X from mod
     * veil». Мод B: з назви міксина ({@code compat.<id>.}, так автори називають сумісність з іншим модом), інакше перший
     * кадр {@code TRANSFORMER/<id>@} одразу після {@code loadClass} (клас, у який вставлявся міксин, завантажував
     * цей мод; лише NeoForge і Forge пишуть id у кадрах). Немає B: null, далі звичайні правила (винним буде A).
     */
    static Diagnosis modBreaksMod(String t, File source) {
        Matcher m = Pattern.compile("(?:Critical injection failure|InjectionError|InvalidInjectionException|InvalidMixinException)"
                + "[^\\n]*? in ([A-Za-z0-9_.\\-]+\\.json):([A-Za-z0-9_.$]+) from mod ([a-z0-9_\\-]+)").matcher(t);
        // 03.12.2026 (тікет #200, Fancy World Animations 1.3.1 і EntityCulling 1.12.2 на Fabric 26.3): Fabric пише
        // спершу міксин, потім помилку: «Mixin apply for mod fwa failed fwa.client.mixins.json:compat.entityculling.
        // CullTaskMixin from mod fwa -> ...: ...InvalidMixinException» (@Shadow field culling was not located), у звіті
        // про збій «Mixin [fwa.client.mixins.json:compat.entityculling.CullTaskMixin from mod fwa] ... FAILED during
        // APPLY». Без цього виходило загальне «Мод не зміг завантажитись (Fancy World Animations)» без кнопки для B
        if (!m.find()) {
            m = Pattern.compile("Mixin apply(?: for mod [a-z0-9_\\-]+)? failed ([A-Za-z0-9_.\\-]+\\.json):([A-Za-z0-9_.$]+) from mod "
                    + "([a-z0-9_\\-]+)[^\\n]*?(?:InvalidMixinException|InvalidInjectionException|InjectionError)").matcher(t);
            if (!m.find()) {
                m = Pattern.compile("Mixin \\[([A-Za-z0-9_.\\-]+\\.json):([A-Za-z0-9_.$]+) from mod ([a-z0-9_\\-]+)\\][^\\n]*FAILED during APPLY").matcher(t);
                if (!m.find()) return forgePair(t, source);
            }
        }
        String a = m.group(3);
        if (BUILTIN.contains(a)) return null;
        String b = null;
        Matcher compat = Pattern.compile("(?:^|\\.)compat\\.([a-z0-9_]+)\\.").matcher(m.group(2));
        if (compat.find()) b = compat.group(1);
        if (b == null) {
            Matcher frame = Pattern.compile("\\.loadClass\\([^\\n]*\\n\\s*at TRANSFORMER/([a-z0-9_\\-]+)@").matcher(t);
            if (frame.find()) b = frame.group(1);
        }
        if (b == null || b.equals(a) || BUILTIN.contains(b)) return null;
        Diagnosis d = new Diagnosis("modBreaksMod", Action.NONE, a + " → " + b, source);
        d.depId = b;
        return d;
    }

    /** Перший кадр стеку звіту: метод-обробник міксина ({@code <тип>$<6 знаків>$<мод>$<назва>}) і, якщо є, мод класу. */
    private static final Pattern MIXIN_HANDLER_FRAME = Pattern.compile(
            "\\n(?:java\\.lang\\.)?(?:NoSuchFieldError|NoSuchMethodError|AbstractMethodError|IncompatibleClassChangeError)[^\\n]*"
                    + "\\n\\s*at (?:[A-Za-z]+/)?(?:([a-z0-9_\\-]+)@[^/\\s]+/)?(?:[a-z]+//)?[A-Za-z0-9_.$/]*?\\.[A-Za-z0-9_]+\\$[a-z0-9]{6}\\$([a-z0-9_]+)\\$");

    /**
     * 08.12.2026 (тікет #312): помилка «бракує поля чи методу» прямо в коді, який мод A вбудував міксином у клас мода B.
     * Є B (кадри NeoForge і Forge з {@code <id>@<версія>/}): {@code modBreaksMod} A → B (кнопки іншої версії B чи
     * вимкнути A); немає (Fabric): {@code modCrash} A.
     */
    static Diagnosis mixinHandlerBreak(String t, File source) {
        int report = Math.max(0, t.lastIndexOf("---- Minecraft Crash Report ----"));
        Matcher m = MIXIN_HANDLER_FRAME.matcher(t);
        if (!m.find(report)) return null;
        String a = m.group(2), b = m.group(1);
        if (BUILTIN.contains(a)) return null;
        if (b == null || b.equals(a) || BUILTIN.contains(b)) return new Diagnosis("modCrash", Action.NONE, a, source);
        Diagnosis d = new Diagnosis("modBreaksMod", Action.NONE, a + " → " + b, source);
        d.depId = b;
        return d;
    }

    /** Міксин без «from mod», що не знайшов ціль у класі мода (група 1 клас «a.b.C» чи «a/b/C», група 2 конфіг міксинів). */
    private static final Pattern MIXIN_NO_TARGET = Pattern.compile(
            "(?:could not find any targets matching '[^']*' in |No candidates were found matching \\S+ in )([A-Za-z0-9_$/]+(?:\\.[A-Za-z0-9_$/]+)*)"
            + "[^\\n]*?(?:Applicator Phase -> |for )([A-Za-z0-9_.\\-]+\\.json):");

    /**
     * 04.12.2026 (тікети #209, #226): Forge 1.20.1 не пише «from mod»: «Critical injection failure: @Inject ... could not
     * find any targets matching 'handleInventoryAmmo' in com.tacz.guns.client.gui.overlay.GunHudOverlay. ... ->
     * fracturepoint.mixins.json:...» чи «No candidates were found matching animTime:D in software/bernie/geckolib/model/
     * GeoModel for mixins.superbwarfare.json:...». Моди A і B за файлами знайде {@link #withBreaks}. Ціль у самій грі: null.
     */
    static Diagnosis forgePair(String t, File source) {
        Matcher m = MIXIN_NO_TARGET.matcher(t);
        if (!m.find()) return null;
        String target = m.group(1).replace('/', '.');
        for (String own : new String[]{"net.minecraft.", "com.mojang.", "java.", "net.minecraftforge.", "net.neoforged.", "net.fabricmc."}) {
            if (target.startsWith(own)) return null;
        }
        String config = m.group(2);
        String a = mixinModId(config.substring(0, config.length() - ".json".length()));
        if (a == null) return null;
        Diagnosis d = new Diagnosis("modBreaksMod", Action.NONE, a + " → " + target.substring(target.lastIndexOf('.') + 1), source);
        d.mixinConfig = config;
        d.mixinTarget = target;
        return d;
    }

    /**
     * Знайти A і B у збірці. B на місці (увімкнений, не з модпака StalDayZ): кнопка поставити іншу версію B, другим
     * варіантом вимкнути A. B немає: як раніше, «Гру, схоже, вбив мод A».
     */
    private static Diagnosis withBreaks(Instance instance, Diagnosis d) {
        String a = d.detail.substring(0, d.detail.indexOf(" → "));
        Diagnosis fallback = withMod(instance, new Diagnosis("modCrash", Action.NONE, a, d.source));
        try {
            com.gummer.launcher.manage.InstanceMods.Mod ma = null, mb = null;
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!m.enabled) continue;
                if (d.mixinConfig != null) {
                    // тікети #209, #226: A той, у чиєму jar цей конфіг міксинів, B той, у чиєму jar клас-ціль
                    if (ma == null && hasAny(m.file, java.util.Collections.singleton(d.mixinConfig))) ma = m;
                    else if (mb == null && hasAny(m.file, java.util.Collections.singleton(d.mixinTarget.replace('.', '/') + ".class"))) mb = m;
                    continue;
                }
                com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(m.file);
                if (ma == null && info.provides.contains(a)) ma = m;
                else if (mb == null && info.provides.contains(d.depId)) mb = m;
            }
            if (ma == null || mb == null || ma.locked || mb.locked) return fallback;
            com.gummer.launcher.manage.ModInfo ia = com.gummer.launcher.manage.ModInfo.of(ma.file);
            com.gummer.launcher.manage.ModInfo ib = com.gummer.launcher.manage.ModInfo.of(mb.file);
            String na = ia.name != null ? ia.name : a;
            // тікети #209, #226: id мода B з його jar (у тексті вильоту лише клас)
            String bId = d.depId != null ? d.depId : ib.id;
            if (bId == null) return fallback;
            String nb = ib.name != null ? ib.name : bId;
            Diagnosis out = new Diagnosis("modBreaksMod", Action.FIX_OTHER_MOD, na + " → " + nb, d.source, ma.file, na);
            out.depId = bId;
            out.depFile = mb.file;
            out.depName = nb;
            out.depVersion = ib.version;
            out.depPrerelease = com.gummer.launcher.manage.ModSwap.isPrerelease(ib.version);
            return out;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * 03.12.2026 (тікет #200): для modBreaksMod з кнопками ({@code FIX_OTHER_MOD}) дізнатись, чи є новіша версія мода A
     * ({@link Diagnosis#modUpdate}). Мережа: лише після вильоту гри, не з потоку інтерфейсу і не в скані «Помічника»
     * (він без мережі). Без інтернету чи мода немає ні на Modrinth, ні на CurseForge: нічого, кнопки як раніше.
     */
    public static void lookForUpdate(Instance instance, Diagnosis d) {
        if (instance == null || d == null || d.modFile == null) return;
        // 24.12.2026 (тікет #626): і мод не для цієї версії гри: якщо для неї вже є версія мода, головна дія «Оновити»
        if (!("modBreaksMod".equals(d.key) && d.action == Action.FIX_OTHER_MOD) && !"modWrongGame".equals(d.key) && !"worldStuck".equals(d.key)
                && !"modBadData".equals(d.key)) return;
        try {
            String game = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
            String[] loaders = com.gummer.launcher.manage.ModrinthBrowse.loadersOf(com.gummer.launcher.manage.ModrinthBrowse.Kind.MOD, instance);
            if (game == null || loaders == null || loaders.length == 0) return;
            com.gummer.launcher.manage.ModUpdates.Update u = com.gummer.launcher.manage.ModUpdates
                    .check(java.util.Collections.singletonList(d.modFile), game, loaders).get(d.modFile);
            if (u == null) u = com.gummer.launcher.manage.ModUpdates
                    .checkCurse(java.util.Collections.singletonList(d.modFile), game, loaders).get(d.modFile);
            if (u != null) d.modUpdate = u.versionNumber;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            // перевірка оновлення не має заважати вікну вильоту
        }
    }

    /** Версія гри, для якої зроблено мод, з його версії: «3.1.5+mc26.2», «1.4.0+26.2», «0.7.0+beta.3+26.3-fabric». */
    private static final Pattern MC_TAG = Pattern.compile("\\+(?:mc)?([0-9]+\\.[0-9]+(?:\\.[0-9]+)?)(?![0-9.])");

    public static String mcTag(String version) {
        if (version == null) return null;
        Matcher m = MC_TAG.matcher(version);
        String last = null;
        while (m.find()) last = m.group(1);
        return last;
    }

    /** Мод для версії tag іде на game: 1.21 і 1.21.1 так (автори часто так позначають), 26.2 і 26.3 ні. */
    static boolean sameGame(String tag, String game, String version) {
        if (tag == null || game == null) return true;
        if (version != null && version.contains(game)) return true;
        return tag.equals(game) || game.startsWith(tag + ".") || tag.startsWith(game + ".");
    }

    /** Ім'я мода з міксин-обгортки в стеку: «handler$zza000$rrls$onTick», «wrapOperation$bkj000$betterblockentities$x». */
    private static final Pattern WRAPPER = Pattern.compile("\\$[a-z]{3}[0-9]{3}\\$([a-z0-9_]+)\\$");

    /**
     * 27.11.2026 (тікет #136, власник: «Помічник збиратиме ці імена і перевірятиме, чи мод зроблений для цієї версії гри.
     * FastQuit для 26.2 у грі 26.3 він позначить першим»). Лише коли інших причин немає. Бали увімкненим модам збірки:
     * мод з обгортки Mixin у першому стеку +2; мод зроблений для іншої версії гри (за «+mc26.2» у версії) +1, і ще +1,
     * якщо його міксин є в розділі «Mixins in Stacktrace». Називаємо мод з балом від 2 (сама лише інша версія гри
     * ще не вина: у збірці тікета 136 таких три). Мод з модпака StalDayZ не пропонуємо.
     */
    static Diagnosis suspect(Instance instance, String t, File source) {
        try {
            Matcher gv = Pattern.compile("Minecraft Version: ([0-9][^\\s]*)").matcher(t);
            String game = gv.find() ? gv.group(1) : com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
            java.util.Set<String> configs = new java.util.HashSet<String>();
            Matcher cfg = Pattern.compile("(?m)^\\t\\t[A-Za-z0-9_.$]+ \\(([A-Za-z0-9_.\\-]+\\.json)\\)\\s*$").matcher(t);
            while (cfg.find()) configs.add(cfg.group(1));
            java.util.Set<String> wrapped = new java.util.LinkedHashSet<String>();
            Matcher first = Pattern.compile("(?:\\n\\s*at [^\\n]+)+").matcher(t);
            if (first.find()) {
                Matcher w = WRAPPER.matcher(first.group());
                while (w.find()) if (!BUILTIN.contains(w.group(1)) && !w.group(1).startsWith("fabric")) wrapped.add(w.group(1));
            }
            com.gummer.launcher.manage.InstanceMods.Mod best = null;
            com.gummer.launcher.manage.ModInfo bestInfo = null;
            int bestScore = 1;
            boolean bestOther = false;
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!m.enabled || m.locked) continue;
                com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(m.file);
                int score = 0;
                for (String id : wrapped) {
                    if (info.provides.contains(id)) {
                        score += 2;
                        break;
                    }
                }
                String tag = mcTag(info.version);
                boolean other = !sameGame(tag, game, info.version);
                if (other) {
                    score += 1;
                    if (!configs.isEmpty() && hasAny(m.file, configs)) score += 1;
                }
                if (score > bestScore) {
                    best = m;
                    bestInfo = info;
                    bestScore = score;
                    bestOther = other;
                }
            }
            if (best == null) return null;
            String name = bestInfo.name != null ? bestInfo.name : best.name;
            Diagnosis d = new Diagnosis(bestOther ? "modSuspect" : "modStack", Action.DISABLE_MOD, name, source, best.file);
            if (bestOther) {
                d.modFor = mcTag(bestInfo.version);
                d.gameVersion = game;
            }
            return d;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Кадр стеку: група 1 id мода з кадру NeoForge і Forge 1.21+ («at TRANSFORMER/smoothgui@2.1.0/com.ezzenix...»), група 2
     * клас. Префікси «knot//», «MC//», «java.base/» пропускаються.
     */
    private static final Pattern STACK_FRAME = Pattern.compile(
            "(?m)^\\s*at (?:[A-Za-z0-9_.\\-]+/)?(?:([a-z0-9_.\\-]+)@[^/\\s]+/)?/?([A-Za-z0-9_$.]+)\\.[A-Za-z0-9_$<>\\-]+\\(");
    /** 16.12.2026 (тікет #450): «Mod 'Glow Trims' (glow_trims) ${version} requires version ${loader_version} of mod ...». */
    /** 19.12.2026 (тест 66): Forge і NeoForge не змогли прочитати файл мода; група 1 = назва файлу. */
    static final Pattern INVALID_MOD_FILE = Pattern.compile("File [^\\r\\n]*?([^/\\\\\\r\\n]+\\.jar) is not a valid mod file");
    private static final Pattern UNFILLED_TEMPLATE = Pattern.compile(
            "Mod '([^'\\n]+)' \\([A-Za-z0-9_\\-]+\\) [^\\n]*?(?:(?<=\\) )\\$\\{\\w+\\}|requires version \\$\\{\\w+\\})");
    /**
     * 16.12.2026 (тікет #445, Player Emotes на NeoForge 26.3): «class A cannot be cast to class B (A is in module
     * playeremotes@2.0.3 of loader ...; B is in module neoforge@...)». Об'єкт мода не підійшов завантажувачу чи грі, а в
     * стеку самого мода немає. Група 1 мод, група 2 чий тип чекали.
     */
    private static final Pattern CAST_MODULE = Pattern.compile("ClassCastException: class \\S+ cannot be cast to class \\S+ "
            + "\\(\\S+ is in module ([a-z0-9_.\\-]+)@[^;\\n]*; \\S+ is in module ([a-z0-9_.\\-]+)@");

    /** Мод, чий об'єкт не підійшов грі чи завантажувачу ({@link #CAST_MODULE}), або null. */
    private static String castMod(String head) {
        Matcher m = CAST_MODULE.matcher(head);
        if (!m.find() || BUILTIN.contains(m.group(1)) || m.group(1).contains(".")) return null;
        return BUILTIN.contains(m.group(2)) ? m.group(1) : null;
    }

    /** Скільки перших кадрів звіту дивитись: далі вже код, що лише викликав місце вильоту. */
    private static final int TOP_FRAMES = 12;

    /**
     * 05.12.2026 (тікети #235, #236): звіт про збій є, а винного мода він не назвав (Fabric «Suspected Mods» не пише,
     * NeoForge 26.x теж не завжди). Беремо перший кадр стеку звіту, що не є кодом гри, Java чи завантажувача: id мода з
     * кадру NeoForge, інакше jar збірки, у якому лежить клас кадру. #235: «IllegalStateException: Chunky is not loaded» у
     * {@code org.popcraft.chunky.ChunkyProvider} (Distant Horizons звернувся до Chunky до його запуску), було «причину
     * визначити не вдалося». #236: «Can only blur once per frame», перший мод у стеку {@code smoothgui}, було «порожній
     * конфіг». Мод з модпака StalDayZ (заблокований) чи мод, якого не знайдено в збірці: null, як раніше.
     */
    static Diagnosis topFrameMod(Instance instance, String crashText, File source) {
        return topFrameMod(instance, crashText, source, true);
    }

    /**
     * 15.12.2026 (тікети #437, #438): помічник назвав TaCZ, гравець його вимкнув, і старий виліт став «причину визначити
     * не вдалося», бо вимкнені моди в стеку не шукаються. Чи перший мод у стеку останнього звіту вже вимкнено.
     */
    public static boolean culpritOff(Instance instance, long since) {
        File crash = newestCrash(instance.getContentDir(), since, false);
        if (crash == null) return false;
        String t = tail(crash);
        return topFrameMod(instance, t, crash, true) == null && (topFrameMod(instance, t, crash, false) != null || culpritGone(instance, t));
    }

    /** Мод зі списку звіту: Fabric і Quilt («id: Назва версія»), Forge і NeoForge («файл.jar |Назва |id |версія»). */
    private static final Pattern LISTED_MOD = Pattern.compile("(?m)^\\s+([a-z][a-z0-9_-]{3,}): [^\\r\\n]+ \\S+\\s*$|\\.jar\\s*\\|[^|\\r\\n]*\\|([a-z][a-z0-9_]{3,})\\s*\\|");

    /**
     * 31.12.2026 (тікет #794): винний мод не вимкнули, а видалили, і старий виліт ставав «Причину визначити не вдалось». Чи
     * кадр стеку належить моду, який звіт ще перелічує, а в збірці його вже немає (id мода є частиною назви класу).
     */
    private static boolean culpritGone(Instance instance, String crashText) {
        try {
            java.util.Set<String> gone = new java.util.HashSet<String>();
            Matcher m = LISTED_MOD.matcher(crashText);
            while (m.find()) gone.add(m.group(1) != null ? m.group(1) : m.group(2));
            for (com.gummer.launcher.manage.InstanceMods.Mod x : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (x.enabled) gone.removeAll(com.gummer.launcher.manage.ModInfo.of(x.file).provides);
            }
            java.util.Set<String> plain = new java.util.HashSet<String>();
            for (String id : gone) {
                if (!BUILTIN.contains(id) && !id.startsWith("fabric") && !id.startsWith("java")) plain.add(id.replace("_", "").replace("-", ""));
            }
            Matcher f = STACK_FRAME.matcher(crashHead(crashText));
            for (int n = 0; f.find() && n < TOP_FRAMES; n++) {
                String cls = f.group(2);
                if (platformClass(cls) || libraryClass(cls)) continue;
                for (String part : cls.toLowerCase(java.util.Locale.ROOT).split("[.$]")) if (plain.contains(part.replace("_", ""))) return true;
            }
        } catch (RuntimeException e) {
            return false;
        }
        return false;
    }

    /** Причини, де {@code detail} називає один мод, який досить вимкнути ({@link #withMod}). */
    private static final java.util.Set<String> NAMED = new java.util.HashSet<String>(java.util.Arrays.asList(
            "mixin", "modCrash", "modSuspect", "modLoaderApi", "modBadFile", "modPinsLoader", "modInvalidFile"));
    /** Forge і NeoForge називають файл кожного мода, що не завантажився. */
    private static final Pattern MOD_FILE = Pattern.compile("(?m)^\\s*Mod File: .*?([^/\\\\\\r\\n]+\\.jar)\\s*$");

    /**
     * 19.12.2026 (тікет #509): чи мод, який назвала причина {@code d}, вже вимкнено або видалено. Увімкнений (і мод з
     * модпака GummerCraft, для якого кнопки немає) чи будь-який ще увімкнений файл зі списку «Mod File» звіту: ні. Мода
     * немає зовсім: так лише коли звіт сам назвав його файл, інакше назву могли просто не впізнати.
     */
    public static boolean namedOff(Instance instance, long since, Diagnosis d) {
        if (d == null || d.detail == null || d.modFile != null || !NAMED.contains(d.key)) return false;
        try {
            String id = d.detail.toLowerCase(java.util.Locale.ROOT);
            java.util.Set<String> on = new java.util.HashSet<String>();
            boolean off = false;
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(m.file);
                boolean same = info.provides.contains(id) || info.name != null && info.name.equalsIgnoreCase(d.detail)
                        || "mixin".equals(d.key) && d.mixinConfig != null && hasAny(m.file, java.util.Collections.singleton(d.mixinConfig));
                if (m.enabled) {
                    if (same) return false;
                    on.add(m.file.getName().toLowerCase(java.util.Locale.ROOT));
                } else {
                    off |= same;
                }
            }
            File crash = newestCrash(instance.getContentDir(), since, false);
            boolean named = false;
            if (crash != null) {
                Matcher f = MOD_FILE.matcher(tail(crash));
                while (f.find()) {
                    if (on.contains(f.group(1).toLowerCase(java.util.Locale.ROOT))) return false;
                    named = true;
                }
            }
            return off || named;
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** {@code enabled}: шукати серед увімкнених модів чи серед вимкнених. */
    private static Diagnosis topFrameMod(Instance instance, String crashText, File source, boolean enabled) {
        try {
            Matcher f = STACK_FRAME.matcher(crashHead(crashText));
            java.util.List<String> ids = new java.util.ArrayList<String>();
            java.util.List<String> classes = new java.util.ArrayList<String>();
            String cast = castMod(crashHead(crashText));
            if (cast != null) {
                ids.add(cast);
                classes.add(null);
            }
            for (int n = 0; cast == null && f.find() && n < TOP_FRAMES; n++) {
                String module = f.group(1), cls = f.group(2);
                if (module != null) {
                    if (BUILTIN.contains(module) || module.startsWith("fabric") || module.contains(".")) continue;
                    ids.add(module);
                    classes.add(null);
                    break; // NeoForge сам назвав мод кадру
                }
                if (platformClass(cls) || libraryClass(cls) || cls.indexOf('.') < 0) continue;
                ids.add(null);
                classes.add(classEntry(cls));
            }
            if (ids.isEmpty()) return null;
            boolean anyClass = false;
            for (String c : classes) anyClass |= c != null;
            com.gummer.launcher.manage.InstanceMods.Mod best = null;
            int bestAt = Integer.MAX_VALUE;
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (m.enabled != enabled) continue;
                int at = -1;
                com.gummer.launcher.manage.ModInfo info = null;
                for (int i = 0; i < ids.size() && i < bestAt && at < 0; i++) {
                    if (ids.get(i) != null) {
                        if (info == null) info = com.gummer.launcher.manage.ModInfo.of(m.file);
                        if (info.provides.contains(ids.get(i))) at = i;
                    }
                }
                if (at < 0 && anyClass) {
                    try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(m.file)) {
                        for (int i = 0; i < classes.size() && i < bestAt && at < 0; i++) {
                            if (classes.get(i) != null && z.getEntry(classes.get(i)) != null) at = i;
                        }
                    } catch (IOException | RuntimeException ignored) {
                        // не jar чи пошкоджений: далі
                    }
                }
                if (at >= 0 && at < bestAt) {
                    best = m;
                    bestAt = at;
                }
            }
            if (best == null && anyClass) best = nestedOwner(instance, classes, enabled);
            if (best == null || best.locked) return null;
            com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(best.file);
            String name = info.name != null ? info.name : best.name;
            return new Diagnosis("modStack", Action.DISABLE_MOD, name, source, best.file);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 23.12.2026 (тікет #611, Polymer на Fabric 26.4): клас першого кадру лежить у модулі всередині мода
     * ({@code META-INF/jars/polymer-sound-patcher.jar} у {@code polymer-bundled.jar}), тому причину не було названо. Лише коли в самих
     * jar збірки жодного класу стеку немає. Модуль несуть кілька модів (спільна бібліотека): null, винного не вгадуємо.
     */
    private static com.gummer.launcher.manage.InstanceMods.Mod nestedOwner(Instance instance, java.util.List<String> classes, boolean enabled) {
        com.gummer.launcher.manage.InstanceMods.Mod best = null;
        int bestAt = Integer.MAX_VALUE;
        boolean two = false;
        for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
            if (m.enabled != enabled) continue;
            int at = Integer.MAX_VALUE;
            try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(m.file)) {
                java.util.Enumeration<? extends java.util.zip.ZipEntry> all = z.entries();
                while (all.hasMoreElements()) {
                    java.util.zip.ZipEntry e = all.nextElement();
                    if (!e.getName().endsWith(".jar") || !e.getName().startsWith("META-INF/jar") || e.getSize() > 16L << 20) continue;
                    try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(z.getInputStream(e))) {
                        for (java.util.zip.ZipEntry c = in.getNextEntry(); c != null; c = in.getNextEntry()) {
                            int i = classes.indexOf(c.getName());
                            if (i >= 0 && i < at) at = i;
                        }
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                // не jar чи пошкоджений: далі
            }
            if (at == Integer.MAX_VALUE || at > bestAt) continue;
            two = at == bestAt;
            best = m;
            bestAt = at;
        }
        return two ? null : best;
    }

    /** «sodium / veil 4.3.2» з правила несумісності FML. */
    private static final Pattern CONFLICT_DETAIL = Pattern.compile("^([A-Za-z0-9_\\-]+) / ([A-Za-z0-9_\\-]+) (\\S+)$");

    /**
     * 11.12.2026 (тікет #329, NeoForge 1.21.1): «Mod sodium is incompatible with veil below 4.5.3, Currently, veil is
     * 4.3.2». Veil окремо в збірці немає: його несе всередині себе Sable, і гравцю нема що оновлювати чи вимикати під
     * назвою veil. Називаємо мод, що несе veil, і пропонуємо вимкнути sodium (з модами, що без нього не працюють, як
     * Iris), якщо він не з модпака. Поставив його набір модів: порада про набір. Інакше null, як раніше.
     */
    static Diagnosis conflictInside(Instance instance, Diagnosis d) {
        try {
            Matcher m = CONFLICT_DETAIL.matcher(d.detail == null ? "" : d.detail);
            if (!m.matches()) return null;
            File holder = com.gummer.launcher.manage.ModClash.holder(instance, m.group(2));
            if (holder == null) return null;
            com.gummer.launcher.manage.InstanceMods.Mod mod = null;
            for (com.gummer.launcher.manage.InstanceMods.Mod x : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (x.enabled && com.gummer.launcher.manage.ModInfo.of(x.file).provides.contains(m.group(1).toLowerCase(java.util.Locale.ROOT))) {
                    mod = x;
                    break;
                }
            }
            if (mod == null || mod.locked) return null;
            boolean fromSet = com.gummer.launcher.manage.ModSets.addedAny(instance).contains(mod.file);
            com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(mod.file);
            com.gummer.launcher.manage.ModInfo hi = com.gummer.launcher.manage.ModInfo.of(holder);
            Diagnosis out = new Diagnosis(fromSet ? "modConflictSet" : "modConflictInside", Action.DISABLE_MOD,
                    hi.name != null ? hi.name : holder.getName(), d.source, mod.file, info.name != null ? info.name : mod.name);
            out.depName = m.group(2);
            out.depVersion = m.group(3);
            return out;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 11.12.2026 (тікет #338, Distant Horizons 3.4.1, NeoForge 1.21.11): «libzstd-jni_dh-...dll: An Application Control
     * policy has blocked this file». Smart App Control («Інтелектуальне керування застосунками») Windows 11 не дав моду
     * завантажити його бібліотеку з Temp. Мод беремо з перших кадрів після помилки; кнопка вимикає його. Мод з модпака
     * чи не знайдений: лише порада (Action NONE).
     */
    static Diagnosis appControl(Instance instance, String t, String crashText, File source) {
        Matcher m = APP_CONTROL.matcher(t);
        if (!m.find()) return null;
        String from = crashText != null && crashText.contains("Application Control policy") ? crashText : t;
        int at = from.indexOf("Application Control policy");
        Diagnosis mod = topFrameMod(instance, "---- Minecraft Crash Report ----\n" + from.substring(at), source);
        if (mod == null) return new Diagnosis("appControl", Action.NONE, m.group(1), source, null, null);
        return new Diagnosis("appControl", Action.DISABLE_MOD, m.group(1), source, mod.modFile, mod.modName);
    }

    /**
     * 11.12.2026 (тікет #328, AppleSkin {@code appleskin-fabric-mc1.21.3-3.0.6.jar} у грі 1.21.1): «NoSuchMethodError:
     * 'net.minecraft.class_1928 net.minecraft.class_3218.method_64395()'» у коді мода. Мод зроблено під іншу версію гри,
     * хоча за своєю умовою він її приймає. Лише в головній частині звіту про збій (у лозі такі помилки бувають
     * незламними) і лише коли мод знайдено в перших кадрах після помилки; раніше було «виліт у світі».
     */
    static Diagnosis gameMemberMissing(Instance instance, String crashText, File source) {
        if (crashText == null) return null;
        String head = crashHead(crashText);
        Matcher m = GAME_MEMBER_MISSING.matcher(head);
        if (!m.find()) return null;
        Diagnosis mod = topFrameMod(instance, "---- Minecraft Crash Report ----\n" + head.substring(m.start()), source);
        if (mod == null) return null;
        Diagnosis d = new Diagnosis("modWrongGame", Action.DISABLE_MOD, mod.modName, source, mod.modFile);
        Matcher gv = Pattern.compile("Minecraft Version: ([0-9][^\\s]*)").matcher(crashText);
        try {
            d.gameVersion = gv.find() ? gv.group(1) : com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
        } catch (RuntimeException ignored) {
            // без версії гри
        }
        String tag = mcTag(com.gummer.launcher.manage.ModInfo.of(mod.modFile).version);
        d.modFor = tag != null ? tag : fileGameTag(mod.modFile.getName());
        return d;
    }

    /** «NoSuchMethodError: 'тип пакет.Клас.метод(...)'», «NoSuchFieldError: Class пакет.Клас does not have member field»; клас: 1 чи 2. */
    private static final Pattern MEMBER_MISSING = Pattern.compile("java\\.lang\\.(?:NoSuchMethodError: '(?:[^'\\s(]+ )?([A-Za-z0-9_$.]+)\\.[A-Za-z0-9_$<>]+\\("
            + "|NoSuchFieldError: Class ([A-Za-z0-9_$.]+) does not have member field)[^\\n]*\\n([^\\n]*)");

    /** Помилка, яка закрила гру без звіту про збій: від останнього «Exception in thread "main"» до кінця. Немає: null. */
    static String fatal(String t) {
        int at = t.lastIndexOf("Exception in thread \"main\"");
        return at < 0 ? null : t.substring(at);
    }

    /**
     * 28.12.2026 (тікет #741, Forge 1.20.1): Palladium викликав у ToadLib метод, якого в новій версії ToadLib немає. Гра
     * закрилась до вікна, без звіту, і лаунчер писав «Причину визначити не вдалось». A: мод першого кадру після помилки, B:
     * мод, у чиєму jar лежить названий клас. Клас гри, Java чи завантажувача, той самий мод або B не знайдено: null.
     */
    static Diagnosis otherModMember(Instance instance, String head, File source) {
        if (head == null) return null;
        Matcher m = MEMBER_MISSING.matcher(head);
        String owner = null, frame = null;
        while (m.find()) { // причина остання: «Caused by» найглибше
            owner = m.group(1) != null ? m.group(1) : m.group(2);
            frame = m.group(3);
        }
        if (owner == null || owner.indexOf('.') < 0 || platformClass(owner) || libraryClass(owner)) return null;
        Diagnosis a = topFrameMod(instance, "---- Minecraft Crash Report ----\n" + frame + "\n", source);
        if (a == null || a.modFile == null) return null;
        java.util.Set<String> entry = java.util.Collections.singleton(owner.replace('.', '/') + ".class");
        if (hasAny(a.modFile, entry)) return null;
        for (com.gummer.launcher.manage.InstanceMods.Mod b : com.gummer.launcher.manage.InstanceMods.list(instance)) {
            if (!b.enabled || b.file.equals(a.modFile) || !hasAny(b.file, entry)) continue;
            com.gummer.launcher.manage.ModInfo ia = com.gummer.launcher.manage.ModInfo.of(a.modFile), ib = com.gummer.launcher.manage.ModInfo.of(b.file);
            if (ia.id == null || ib.id == null) return null;
            Diagnosis d = new Diagnosis("modBreaksMod", Action.NONE, ia.id + " → " + ib.id, source);
            d.depId = ib.id;
            return d;
        }
        return null;
    }

    /**
     * 15.12.2026 (тікети #420, #422): «The path cannot be traversed because it contains an untrusted mount point. (os error
     * 448)». Horizon складає вміст модів через NTFS junction, а наш exe це Inno Setup 6.7+, який вмикає собі RedirectionGuard:
     * лаунчер і гра, запущені з нього, успадковують заборону читати такі посилання. Запуск з ярлика (одразу app/GummerCraft.exe)
     * заборони не має. Номер помилки, бо текст Windows перекладає.
     */
    static boolean untrustedMount(String console) {
        return console != null && console.contains("(os error 448)");
    }

    private static final Pattern HORIZON_BAD_DATA = Pattern.compile("Couldn't parse data file data/([a-z0-9_.-]+)/");

    /**
     * 20.12.2026 (тікет #530): Horizon не прочитав таблиці луту модів (mcwdoors, regions_unexplored: «Unknown
     * minecraft:loot_condition_type minecraft:block_state_property») і закрився на завантаженні світу з «Fatal error».
     * Було «закрився з помилкою (код 1)». Винний мод той, у кого найбільше таких файлів, серед установлених з вікна «Моди».
     */
    static Diagnosis horizonModData(String console, File report, java.util.Map<String, com.fasterxml.jackson.databind.JsonNode> installed) {
        String text = (console != null ? console : "") + (report != null && report.isFile() ? head(report, 200000) : "");
        if (!text.contains("Couldn't parse data file")) return null;
        java.util.Map<String, Integer> count = new java.util.HashMap<String, Integer>();
        java.util.regex.Matcher m = HORIZON_BAD_DATA.matcher(text);
        while (m.find()) count.merge(m.group(1), 1, Integer::sum);
        String best = null;
        for (java.util.Map.Entry<String, Integer> e : count.entrySet()) {
            if ("minecraft".equals(e.getKey())) continue;
            if (best == null || e.getValue() > count.get(best)) best = e.getKey();
        }
        if (best == null) return null;
        com.fasterxml.jackson.databind.JsonNode rec = installed.get(best);
        Diagnosis d = new Diagnosis("horizonModData", rec != null ? Action.REMOVE_HORIZON_MOD : Action.NONE, best, null, null,
                rec != null ? rec.path("name").asText(best) : best);
        return d;
    }

    private static final Pattern HORIZON_REFUSED = Pattern.compile(
            "mod load refused: ([a-z0-9_]+) (requires missing mod|requires|is incompatible with) ([a-z0-9_]+)");

    /**
     * 16.12.2026 (тікет #453): «Horizon: mod load refused: oceansdelight requires missing mod farmersdelight (...)»: Horizon
     * не запускається, поки моду бракує іншого, його версія не та або пара несумісна. Було «закрився з помилкою (код 1)»
     * без причини. Кнопка «Видалити» лише для мода, встановленого з нашого вікна «Моди» ({@code installed}).
     */
    static Diagnosis horizonRefused(String console, java.util.Map<String, com.fasterxml.jackson.databind.JsonNode> installed) {
        if (console == null) return null;
        java.util.regex.Matcher m = HORIZON_REFUSED.matcher(console);
        if (!m.find()) return null;
        String id = m.group(1), other = m.group(3);
        com.fasterxml.jackson.databind.JsonNode rec = installed.get(id), dep = installed.get(other);
        Diagnosis d = new Diagnosis(m.group(2).endsWith("missing mod") ? "horizonModNeeds" : "horizonModClash",
                rec != null ? Action.REMOVE_HORIZON_MOD : Action.NONE, id, null, null, rec != null ? rec.path("name").asText(id) : id);
        d.depName = dep != null ? dep.path("name").asText(other) : other;
        return d;
    }

    /**
     * 15.12.2026 (тікет #433, GeForce GTX 560 Ti, драйвер 391.35): Horizon не знайшов ні Vulkan, ні DirectX 12, перейшов на
     * OpenGL, і за кілька секунд гри wgpu завис: «Could not lock adapter context. This is most-likely a deadlock.»
     */
    static boolean horizonGlHang(String console) {
        return console != null && console.contains("Could not lock adapter context");
    }

    /**
     * 17.12.2026 (тікет #475, Intel HD Graphics 4000 і GeForce 610M): Vulkan немає, DirectX 12 лише програмний, Horizon
     * перейшов на OpenGL і впав на «Surface::configure: Failed to wait for GPU to come idle». Та сама причина, що і
     * {@link #horizonGlHang}: відеокарта без Vulkan і DirectX 12. Раніше «Horizon закрився з помилкою (код 1)».
     */
    static boolean horizonGlCrash(String console, File report) {
        if (console == null || !console.contains("Horizon renderer: trying OpenGL")) return false;
        String text = console;
        if (report != null && report.isFile() && report.length() < 1_000_000) {
            try {
                text = text + "\n" + new String(java.nio.file.Files.readAllBytes(report.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            } catch (IOException | RuntimeException ignored) {
                // звіт не прочитався: лише консоль
            }
        }
        return text.contains("Failed to wait for GPU to come idle") || text.contains("In Surface::configure");
    }

    /**
     * 23.12.2026 (тікет #616, Intel HD Graphics, драйвер 9.17.10.4459): Horizon перейшов на OpenGL, і драйвер упав
     * (0xC0000005) без звіту, на «creating the pipelines». Причина та сама: відеокарта без Vulkan і DirectX 12.
     * 25.12.2026 (тікет #661, GeForce 710M, драйвер 376.54): те саме через 12 хвилин гри з кодом 0xC0000409.
     */
    static boolean horizonGlDriver(String console, int exitCode) {
        return (exitCode == -1073741819 || exitCode == -1073740791) && console != null && console.contains("Horizon renderer: trying OpenGL")
                && console.contains("(Gl, ");
    }

    private static final Pattern HORIZON_GPU_PANIC = Pattern.compile("panicked at \\S*(?:horizon-client-render|wgpu)");

    /**
     * 29.12.2026 (тікет #766, Intel HD Graphics 4000): на OpenGL кадр не домалювався за 30 с, і Horizon закрився з кодом
     * 101. Тексти таких збоїв Horizon міняє щотижня (#433, #475, #616, #661), тому дивимось не на текст: паніка саме в
     * малюванні (horizon-client-render чи wgpu) і відеокарта, для якої залишився лише OpenGL.
     */
    static boolean horizonGlPanic(String console) {
        return console != null && console.contains("Horizon renderer: trying OpenGL") && console.contains("(Gl, ")
                && HORIZON_GPU_PANIC.matcher(console).find();
    }

    /** 29.12.2026 (тікет #766): те саме зависання відеокарти посеред гри, але на Vulkan чи DirectX 12. */
    static boolean horizonGpuStuck(String console) {
        return console != null && console.contains("graphics driver stopped answering: the GPU did not finish its work");
    }

    /**
     * 24.12.2026 (тікет #640, GeForce MX330, драйвер 472.19): Horizon 30 с чекав на драйвер і закрився з кодом 101.
     * З 22.11.2026 наступний запуск Horizon пробує інший графічний API (Vulkan, далі DirectX 12, далі OpenGL).
     */
    static boolean horizonNoAnswer(String console) {
        return console != null && console.contains("Horizon could not get a graphics device") && console.contains("graphics driver stopped answering");
    }

    /**
     * 25.12.2026 (тікет #668, RX 5700, драйвер AMD 26.10.1): посеред гри драйвер скинув відеокарту («driver implementation
     * is at fault»), Horizon почав створювати рендерер заново і закрився з 0xC000041D. Якщо після скидання гра малювала
     * далі, то закрилась вона з іншої причини.
     */
    static boolean horizonDeviceLost(String console) {
        if (console == null) return false;
        int lost = console.lastIndexOf("Horizon renderer: the graphics device was lost");
        return lost >= 0 && !console.substring(lost).contains("Horizon: first frame after");
    }

    private static final Pattern PAYLOAD_REFUSED = Pattern.compile("Payload ([a-z0-9_.\\-]+):\\S+ may not be sent to the client!");

    /**
     * 24.12.2026 (тікет #638, NeoForge 1.21.1, EnhancedVisuals): зомбі вдарив друга, у якого цього мода немає, мод надіслав
     * йому дані, і NeoForge зупинив світ господаря. Було «Гра падає на істоті чи блоці у світі». Лише з самої помилки звіту:
     * в лозі та сама помилка буває і без вильоту.
     */
    static Diagnosis friendLacksMod(Instance instance, String crashText, File source) {
        if (crashText == null) return null;
        Matcher m = PAYLOAD_REFUSED.matcher(crashHead(crashText));
        if (!m.find()) return null;
        String id = m.group(1);
        try {
            for (com.gummer.launcher.manage.InstanceMods.Mod mod : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!mod.enabled) continue;
                com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(mod.file);
                if (!info.provides.contains(id)) continue;
                String name = info.name != null ? info.name : id;
                return mod.locked ? new Diagnosis("friendLacksMod", Action.NONE, name, source)
                        : new Diagnosis("friendLacksMod", Action.DISABLE_MOD, name, source, mod.file);
            }
        } catch (RuntimeException ignored) {
            // без назви і кнопки
        }
        return new Diagnosis("friendLacksMod", Action.NONE, id, source);
    }

    private static final Pattern BAD_FILE_NAME = Pattern.compile("ResourceLocationException: Non \\[a-z0-9/\\._-\\] character in path of location: ([a-z0-9_.\\-]+):(\\S+)");

    /**
     * 24.12.2026 (тікет #642, Forge 1.20.1): у From The Fog є {@code 8bit_Librarian.png} з великою літерою. Гра такі файли
     * пропускає, але AAA Particles з 2.3.0 дозволяє будь-яку назву, коли питає ModernFix (його кеш ресурсів), а на
     * {@code .mcmeta} поруч гра перевіряє вже суворо і падає. Без ModernFix файл знову пропускається. Лише коли гра
     * перелічувала ресурси: погану назву з коду мода видно з його кадру.
     */
    static Diagnosis badFileName(Instance instance, String crashText, File source) {
        if (crashText == null) return null;
        String head = crashHead(crashText);
        Matcher m = BAD_FILE_NAME.matcher(head);
        if (!m.find() || !head.contains("FallbackResourceManager")) return null;
        String path = m.group(2).endsWith(".mcmeta") ? m.group(2).substring(0, m.group(2).length() - 7) : m.group(2);
        com.gummer.launcher.manage.InstanceMods.Mod owner = null, fix = null;
        boolean aaa = false;
        String ownerName = null;
        for (com.gummer.launcher.manage.InstanceMods.Mod mod : com.gummer.launcher.manage.InstanceMods.list(instance)) {
            if (!mod.enabled) continue;
            com.gummer.launcher.manage.ModInfo info;
            boolean has = false;
            try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(mod.file)) {
                for (String root : new String[]{"assets/", "data/"}) has |= z.getEntry(root + m.group(1) + "/" + path) != null;
                info = com.gummer.launcher.manage.ModInfo.of(mod.file);
            } catch (java.io.IOException | RuntimeException e) {
                continue;
            }
            if (has && owner == null) {
                owner = mod;
                ownerName = info.name != null ? info.name : m.group(1);
            }
            if (info.provides.contains("modernfix")) fix = mod;
            aaa |= info.provides.contains("aaa_particles");
        }
        // 24.12.2026 (тікет #647): файл буває у вкладеному jar чи датапаку, а з цією парою модів причина та сама
        if (owner == null && fix != null && aaa && !fix.locked) ownerName = m.group(1);
        else if (owner == null) return null;
        if (fix != null && aaa && !fix.locked) return new Diagnosis("badFileNameFix", Action.DISABLE_MOD, ownerName, source, fix.file, "ModernFix");
        return owner.locked ? new Diagnosis("badFileName", Action.NONE, ownerName, source)
                : new Diagnosis("badFileName", Action.DISABLE_MOD, ownerName, source, owner.file);
    }

    /**
     * 24.12.2026 (тікет #635, Intel HD Graphics 4600, Kerria 1.3.0): «FATAL ERROR in native method: ... No context is current
     * or a function that is not available in the current context was called». Вікно гри вже працювало, а мод викликав функцію
     * OpenGL, якої ця відеокарта не має. Було «Проблема з драйвером відеокарти». Перший кадр після LWJGL має бути з мода:
     * сама гра на тому ж місці це справді драйвер ({@link #noGlContext}).
     */
    static Diagnosis glCallMod(Instance instance, String t, File source) {
        int i = t.lastIndexOf("No context is current");
        if (i < 0 || !windowOpened(t.substring(0, i))) return null;
        String[] lines = t.substring(i, Math.min(t.length(), i + 4000)).split("\\r?\\n");
        for (int n = 1; n < lines.length; n++) {
            String line = lines[n].trim();
            if (!line.startsWith("at ")) return null;
            if (line.contains("org.lwjgl.")) continue;
            return topFrameMod(instance, "---- Minecraft Crash Report ----\n\t" + line + "\n", source);
        }
        return null;
    }

    private static final Pattern MIXIN_JAVA_LEVEL = Pattern.compile("The requested compatibility level JAVA_[0-9]+ could not be set");
    private static final Pattern MIXIN_CONFIG_INIT = Pattern.compile("Error initialising mixin config ([A-Za-z0-9_.\\-]+\\.json)");

    /**
     * 15.12.2026 (тікет #418, MouseTweaks для 1.20.6 у Forge 1.12.2): «MixinInitialisationError: Error initialising mixin config
     * mousetweaks.mixins.json», причина «The requested compatibility level JAVA_17 could not be set». Мод під новішу гру:
     * старий Mixin такої Java не знає. Було «Причину визначити не вдалося». Мод шукаємо за файлом міксинів у корені jar.
     */
    static Diagnosis mixinJavaLevel(Instance instance, String t, File source) {
        if (t == null || !MIXIN_JAVA_LEVEL.matcher(t).find()) return null;
        Matcher m = MIXIN_CONFIG_INIT.matcher(t);
        if (!m.find()) return null;
        for (com.gummer.launcher.manage.InstanceMods.Mod mod : com.gummer.launcher.manage.InstanceMods.list(instance)) {
            if (!mod.enabled) continue;
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(mod.file)) {
                if (zip.getEntry(m.group(1)) == null) continue;
            } catch (IOException | RuntimeException e) {
                continue;
            }
            com.gummer.launcher.manage.ModInfo mi = com.gummer.launcher.manage.ModInfo.of(mod.file);
            Diagnosis d = new Diagnosis("modWrongGame", Action.DISABLE_MOD, mi.name, source, mod.file);
            d.gameVersion = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance);
            String tag = com.gummer.launcher.manage.PreLaunchCheck.modernTag(mod.file.getName(), d.gameVersion);
            if (tag == null) tag = fileGameTag(mod.file.getName());
            d.modFor = tag != null ? tag : mcTag(mi.version);
            return d;
        }
        return null;
    }

    private static final Pattern MIXIN_LOST = Pattern.compile("The specified resource '([^'\\r\\n]+\\.json)' was invalid or could not be read");

    /**
     * 25.12.2026 (тікет #680, Better Shulkers 2.0.0 для Forge 26.1): «Error initialising mixin config
     * bettershulkers.mixins.vanilla.json», причина «The specified resource ... was invalid or could not be read». Файл мода
     * цілий, але його MANIFEST (MixinConfigs) називає файл, якого автор туди не поклав. Повторне встановлення не допоможе.
     */
    static Diagnosis mixinConfigLost(Instance instance, String t, File source) {
        if (t == null) return null;
        Matcher m = MIXIN_LOST.matcher(t);
        if (!m.find() || !t.contains("Error initialising mixin config")) return null;
        String config = m.group(1);
        for (com.gummer.launcher.manage.InstanceMods.Mod mod : com.gummer.launcher.manage.InstanceMods.list(instance)) {
            if (!mod.enabled) continue;
            try (java.util.jar.JarFile jar = new java.util.jar.JarFile(mod.file, false)) {
                java.util.jar.Manifest mf = jar.getManifest();
                String asks = mf == null ? null : mf.getMainAttributes().getValue("MixinConfigs");
                if (asks == null || !java.util.Arrays.asList(asks.trim().split("\\s*,\\s*")).contains(config) || jar.getEntry(config) != null) continue;
            } catch (IOException | RuntimeException e) {
                continue;
            }
            return new Diagnosis("modFileLost", Action.DISABLE_MOD, com.gummer.launcher.manage.ModInfo.of(mod.file).name, source, mod.file);
        }
        return null;
    }

    private static final Pattern FTB_CLASS = Pattern.compile("NoClassDefFoundError: dev/ftb/mods/(ftb[a-z]+)/");

    /** Fabric: мод на старті не знайшов класу мода FTB (тікет #557): «мод → чого бракує». */
    static Diagnosis entrypointWithoutFtb(String t, File source) {
        Matcher by = ENTRYPOINT_BY.matcher(t), ftb = FTB_CLASS.matcher(t);
        if (!by.find() || !ftb.find() || by.group(1).equalsIgnoreCase(ftb.group(1))) return null;
        String must = com.gummer.launcher.manage.FabricOverrides.hard(by.group(1));
        return new Diagnosis("missingDep", Action.NONE, by.group(1) + " → " + (must != null ? must : ftb.group(1)), source);
    }

    private static final Pattern MIXIN_TWEAKER_FROM = Pattern.compile(
            "Loading tweaker org\\.spongepowered\\.asm\\.launch\\.MixinTweaker from ([^\\r\\n]+?\\.jar)");

    /**
     * 15.12.2026 (тікет #442, Immersive Railroading на Forge 1.12.2): «ClassNotFoundException:
     * org.spongepowered.asm.launch.MixinTweaker». UniversalModCore бере Mixin з MixinBooter, а той у збірці вимкнено чи
     * його немає. Вимкнений: кнопка «Увімкнути», інакше «Докачати» (missingDep). Було «Причину визначити не вдалося».
     * <p>
     * 29.12.2026 (тікет #753, Entity Culling 1.6.3): coremod сам є частиною MixinBooter («NoClassDefFoundError:
     * zone/rong/mixinbooter/IEarlyMixinLoader»), і в лозі немає назви jar: винного видно з його класу.
     */
    static Diagnosis mixinTweakerMissing(Instance instance, String t, File source) {
        if (t == null) return null;
        boolean core = t.contains("NoClassDefFoundError: zone/rong/mixinbooter/") || t.contains("ClassNotFoundException: zone.rong.mixinbooter.");
        if (!core && !t.contains("ClassNotFoundException: org.spongepowered.asm.launch.MixinTweaker")) return null;
        Matcher m = MIXIN_TWEAKER_FROM.matcher(t);
        File user = null, off = null;
        String name = m.find() ? m.group(1) : null;
        for (com.gummer.launcher.manage.InstanceMods.Mod mod : com.gummer.launcher.manage.InstanceMods.list(instance)) {
            if (mod.enabled) {
                com.gummer.launcher.manage.ModInfo mi = com.gummer.launcher.manage.ModInfo.of(mod.file);
                if (core && mi.provides.contains("mixinbooter")) return null; // уже стоїть: причина інша
                if (core ? user == null && mi.mixinBooter : name != null && mod.file.getName().equals(name)) {
                    if (mi.name != null) name = mi.name;
                    if (!mod.locked) user = mod.file;
                }
            } else if (mod.file.getName().toLowerCase(java.util.Locale.ROOT).contains("mixinbooter")) {
                off = mod.file;
            }
        }
        if (name == null) name = "Mixin";
        Diagnosis d = new Diagnosis(off != null ? "depDisabled" : "missingDep",
                off != null ? Action.ENABLE_MOD : user != null ? Action.DISABLE_MOD : Action.NONE,
                name + " → MixinBooter", source, user, name);
        d.depFile = off;
        d.depName = "MixinBooter";
        d.depId = off != null ? "MixinBooter" : "mixinbooter";
        return d;
    }

    /** Версія гри в назві файлу мода: «mc1.21.3», «-1.21.1-», «_1.20.1», «+26.4». Кілька різних чи жодної: null. */
    private static final Pattern FILE_GAME_TAG = Pattern.compile(
            "(?i)(?:mc|(?<=[-_+]))(1\\.[0-9]{1,2}(?:\\.[0-9]{1,2})?|2[6-9]\\.[0-9]{1,2}(?:\\.[0-9]{1,2})?)(?=[-_+]|\\.jar|\\.disabled|$)");

    /** 15.12.2026 (тікет #418): усі схожі на версію гри числа з назви («NaturesCompass-1.20.6-1.11.6»: 1.20.6 і 1.11.6). */
    public static java.util.List<String> fileGameTags(String fileName) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (fileName == null) return out;
        Matcher m = FILE_GAME_TAG.matcher(fileName);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    public static String fileGameTag(String fileName) {
        if (fileName == null) return null;
        Matcher m = FILE_GAME_TAG.matcher(fileName);
        String found = null;
        while (m.find()) {
            if (found != null && !found.equals(m.group(1))) return null;
            found = m.group(1);
        }
        return found;
    }

    /** Версія гри до 1.17 (OpenGL 2): «1.16.5», «1.12.2». */
    public static boolean preGl32(String game) {
        if (game == null) return false;
        Matcher m = Pattern.compile("^1\\.([0-9]+)").matcher(game);
        return m.find() && Integer.parseInt(m.group(1)) <= 16;
    }

    /** У {@code options.txt} збірки «useVbo:false». */
    static boolean vboOff(Instance instance) {
        File options = new File(instance.getContentDir(), "options.txt");
        if (!options.isFile()) return false;
        try {
            String cfg = new String(java.nio.file.Files.readAllBytes(options.toPath()), StandardCharsets.UTF_8);
            return Pattern.compile("(?m)^useVbo:false\\s*$").matcher(cfg).find();
        } catch (IOException e) {
            return false;
        }
    }

    /** 11.12.2026 (тікет #327): копія {@code options.txt} у {@code .gummer/}, потім «useVbo:true». Повертає копію. */
    public static File useVbo(File options) throws IOException {
        File backup = new File(new File(options.getParentFile(), ".gummer"), "options-before-vbo-" + System.currentTimeMillis() + ".txt");
        backup.getParentFile().mkdirs();
        java.nio.file.Files.copy(options.toPath(), backup.toPath());
        setProp(options, "useVbo", "true", ":");
        return backup;
    }

    /**
     * Бібліотеки, які гра і завантажувачі вантажать самі, а моди часто вшивають у свій jar (Guava, Netty, LWJGL...).
     * Кадр у них не показує мод: #86, #93, #98 «ConcurrentModificationException» у {@code com.google.common.collect.
     * HashBiMap} (Forge 1.16.5), а jar мода з вшитою Guava інакше став би «винним».
     */
    private static boolean libraryClass(String cls) {
        for (String p : new String[]{"com.google.", "org.apache.", "io.netty.", "org.lwjgl.", "it.unimi.", "org.slf4j.", "com.fasterxml.",
                "org.joml.", "oshi.", "com.electronwill.", "net.jodah.", "com.ibm.icu.", "org.jetbrains.", "org.intellij.", "io.github.llamalad7."}) {
            if (cls.startsWith(p)) return true;
        }
        return false;
    }

    /** hs_err Windows: «TotalPageFile size 18145M (AvailPageFile size 78M)». */
    private static final Pattern PAGE_FILE = Pattern.compile("TotalPageFile size (\\d+)M \\(AvailPageFile size (\\d+)M\\)");
    /** hs_err: «system-wide physical 16113M (572M free)». */
    private static final Pattern PHYSICAL = Pattern.compile("physical (\\d+)M \\((\\d+)M free\\)");
    private static final Pattern XMX = Pattern.compile("-Xmx(\\d+)([mMgG])\\b");
    /** Менше цього вільного на системному диску: Windows не може збільшити файл підкачки (порада звільнити місце). */
    static final long PAGE_FILE_DISK = 5L * 1024 * 1024 * 1024;

    /**
     * 05.12.2026 (тікет #238): «There is insufficient memory for the Java Runtime Environment», а грі дано лише 4 ГБ з 16.
     * Причина не в налаштуванні: у Windows закінчилась уся пам'ять разом з файлом підкачки (hs_err: вільно 572 МБ
     * оперативної, «AvailPageFile size 78M»). Того ж гравця #237: на диску C: 271 МБ, тож файл підкачки не міг вирости.
     * Порада «зменш пам'ять до 4 ГБ» тут хибна. Грі дано до 60% оперативної і файл підкачки майже повний: memoryCommit,
     * з вільним місцем системного диска. Інакше як було.
     *
     * <p>Те саме з «driver» (перевірка всіх hs_err тікетів 05.12): #216, ПК з 8 ГБ, виліт у ig9icd64.dll, а вільно 98 МБ
     * оперативної і 17 МБ файлу підкачки; через день той самий ПК дав #217 (memoryTooHigh, 0 МБ файлу підкачки). Драйвер
     * упав, бо Windows не дала йому пам'яті: оновлення драйвера тут не допоможе. Для driver поріг суворіший (обидва майже
     * на нулі), щоб справжній виліт драйвера на зайнятому ПК лишався драйвером. Понад 40% оперативної грі:
     * {@link Diagnosis#heapHigh}, порада зменшити пам'ять гри (на 8 ГБ віддати 4 разом з браузером не вийде).
     */
    static Diagnosis pageFileFull(String t, Diagnosis d) {
        boolean driver = "driver".equals(d.key) && !d.glCrash;
        if (!driver && !"memoryTooHigh".equals(d.key)) return d;
        Matcher pf = PAGE_FILE.matcher(t);
        Matcher ph = PHYSICAL.matcher(t);
        if (!pf.find() || !ph.find()) return d;
        long avail = Long.parseLong(pf.group(2));
        long physical = Long.parseLong(ph.group(1));
        long physicalFree = Long.parseLong(ph.group(2));
        long xmx = 0;
        Matcher x = XMX.matcher(t);
        while (x.find()) {
            long v = Long.parseLong(x.group(1));
            xmx = Character.toLowerCase(x.group(2).charAt(0)) == 'g' ? v * 1024 : v;
        }
        if (xmx <= 0 || physical <= 0) return d;
        // 05.12.2026 (тікет #240): 16 ГБ, грі 4, «TotalPageFile size 16286M» = оперативна, тобто файлу підкачки немає.
        // Вільно 3,4 ГБ пам'яті з урахуванням зайнятого іншими програмами (і другою копією гри), а гра просить 4 ГБ одразу.
        // Порада «зменш пам'ять» тут хибна: увімкнути файл підкачки
        long total = Long.parseLong(pf.group(1));
        boolean off = !driver && total <= physical + 256 && avail < xmx + 512 && xmx <= physical * 6 / 10;
        // 12.12.2026 (тікети #375-#377): Windows прямо відповіла «файл підкачки замалий» (DOS error/errno=1455, текст
        // буває мовою Windows), а грі дано 4 ГБ з 16. Вільного файлу підкачки в мить звіту вже 2 ГБ (інші програми
        // закрились), тож поріг вище не спрацьовував, і гравець читав «зменш пам'ять до 4 ГБ», маючи 4 ГБ
        // Рядок errno=1455 Java пише в консоль, а не в hs_err; у hs_err те саме видно з цифр: вільного ліміту виділення
        // (AvailPageFile, 2907 МБ у #376) менше, ніж гра просить одразу (4096 МБ)
        boolean dos1455 = !driver && (t.contains("errno=1455") || avail < xmx) && xmx <= physical * 6 / 10;
        if (!off && !dos1455 && (driver ? avail > 64 || physicalFree > 300 : avail > 512 || xmx > physical * 6 / 10)) return d;
        boolean high = !off && xmx > physical * 4 / 10;
        Diagnosis out = new Diagnosis("memoryCommit", high ? Action.MEMORY : Action.NONE, DiskCheck.human(xmx * 1024 * 1024), d.source);
        out.heapHigh = high;
        out.pageFileOff = off;
        String sys = System.getenv("SystemDrive");
        File root = new File((sys != null && !sys.isEmpty() ? sys : "C:") + File.separator);
        out.freeBytes = DiskCheck.free(root);
        out.drive = DiskCheck.drive(root);
        return out;
    }

    /** Див. тікет #250: група 1 і 2 модулі (моди), група 3 пакет. */
    private static final Pattern LIB_TWICE = Pattern.compile("Module (\\S+) reads more than one module named ([A-Za-z0-9_.]+)");
    private static final Pattern PACKAGE_CLASH = Pattern.compile(
            "Modules ([A-Za-z0-9_.\\-]+) and ([A-Za-z0-9_.\\-]+) export package ([A-Za-z0-9_.]+) to module");
    /** Див. тікет #297: мод «Гри з другом», що завантажив свій Mixin; група 1 його id. */
    private static final Pattern MIXIN_FRIEND = Pattern.compile("Loading tweaker org\\.spongepowered\\.asm\\.launch\\.MixinTweaker from (e4all|e4mc)");
    /** Див. тікет #297: jar іншого мода з Mixin у стеку; група 1 назва файлу без версії. */
    private static final Pattern MIXIN_OTHER = Pattern.compile(
            "at org\\.spongepowered\\.asm\\.service\\.MixinService\\.\\w+\\(MixinService\\.java:\\d+\\) ~\\[([A-Za-z][A-Za-z0-9_.]*?)(?:[-_ +][0-9][^\\]:]*)?\\.jar");
    /** Див. тікет #737: група 1 і 2 id модів, у яких файл mixins має однакову назву. */
    private static final Pattern MIXIN_CONFIG_CLASH = Pattern.compile(
            "Non-unique Mixin config name \\S+ used by the mods ([A-Za-z0-9_.\\-]+) and ([A-Za-z0-9_.\\-]+)");
    /** {@link Diagnosis#depId} для optionClash, коли справа в назві файлу, а не в налаштуванні Sodium. */
    static final String MIXIN_CONFIG = "mixins.json";
    /** Див. тікет #290: група 1 і 2 моди, що міняють те саме налаштування Sodium. */
    private static final Pattern OPTION_CLASH = Pattern.compile(
            "Multiple overlays for option '[^'\\n]+'! Sources: ([A-Za-z0-9_.\\-]+) and ([A-Za-z0-9_.\\-]+)");
    /** Див. тікет #249: група 1 клас мода, якому бракує методу класу самої гри. */
    private static final Pattern ABSTRACT_GAME = Pattern.compile(
            "AbstractMethodError: Receiver class ([A-Za-z0-9_.$]+) does not define or inherit an implementation of the resolved method"
            + "[^\\n]*? of (?:abstract class|interface) (?:net\\.minecraft\\.|com\\.mojang\\.)");

    /** id мода з назви класу: «link.e4all.X» -> «e4all», «com.example.coolmod.X» -> «coolmod». */
    static String guessModId(String cls) {
        String[] p = cls.split("\\.");
        if (p.length >= 3 && (p[0].equals("com") || p[0].equals("net") || p[0].equals("org") || p[0].equals("io") || p[0].equals("dev"))) return p[2].toLowerCase(java.util.Locale.ROOT);
        return p.length >= 2 ? p[1].toLowerCase(java.util.Locale.ROOT) : cls.toLowerCase(java.util.Locale.ROOT);
    }

    /** Моди «Гри з другом» через інтернет, які лаунчер ставить сам ({@code FriendPlay.NET_IDS}). */
    static boolean friendNetMod(String id) {
        if (id == null) return false;
        String low = id.toLowerCase(java.util.Locale.ROOT);
        return low.startsWith("e4all") || low.startsWith("e4mc");
    }

    /**
     * 05.12.2026 (тікети #250, #249): знайти jar модулів пари (packageClash) чи власника класу (modCrash з missingClass).
     * Один з них мод «Гри з другом» (e4all, e4mc), якого лаунчер поставив сам: friendModClash чи friendModVersion з
     * кнопкою «Вимкнути» саме його. Пара без нього: packageClash з кнопкою для другого мода пари.
     */
    private static Diagnosis withFriendOrPair(Instance instance, Diagnosis d) {
        try {
            java.util.List<com.gummer.launcher.manage.InstanceMods.Mod> mods = com.gummer.launcher.manage.InstanceMods.list(instance);
            if ("packageClash".equals(d.key) || "optionClash".equals(d.key)) {
                String[] ab = d.detail.split(" / ");
                com.gummer.launcher.manage.InstanceMods.Mod[] found = new com.gummer.launcher.manage.InstanceMods.Mod[2];
                String[] names = new String[2];
                for (int i = 0; i < 2; i++) {
                    String id = ab[i].toLowerCase(java.util.Locale.ROOT);
                    // 07.12.2026: спершу точний id, потім provides, і лише тоді початок назви файлу: інакше «iris» знаходив
                    // iris-flw-compat, який стоїть у списку раніше за сам Iris
                    for (int pass = 0; pass < 3 && found[i] == null; pass++) for (com.gummer.launcher.manage.InstanceMods.Mod m : mods) {
                        if (!m.enabled) continue;
                        com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(m.file);
                        String file = m.file.getName().toLowerCase(java.util.Locale.ROOT);
                        if (pass == 0 ? info.id != null && id.equals(info.id.toLowerCase(java.util.Locale.ROOT))
                                : pass == 1 ? info.provides.contains(id)
                                : file.startsWith(id.replace('_', '-')) || file.startsWith(id)) {
                            found[i] = m;
                            names[i] = info.name != null ? info.name : ab[i];
                            break;
                        }
                    }
                    if (names[i] == null) names[i] = ab[i];
                }
                // тікет #737: «AutoTotem» і «Autototem». Однакові назви без файлу гравець не розрізнить
                if (names[0].equalsIgnoreCase(names[1])) {
                    for (int i = 0; i < 2; i++) names[i] += " (" + (found[i] != null ? found[i].file.getName() : ab[i]) + ")";
                }
                int friend = friendNetMod(ab[0]) ? 0 : friendNetMod(ab[1]) ? 1 : -1;
                int off = friend >= 0 ? friend : found[1] != null && !found[1].locked ? 1 : found[0] != null && !found[0].locked ? 0 : -1;
                Diagnosis out = new Diagnosis(friend >= 0 ? "friendModClash" : d.key,
                        off >= 0 && found[off] != null && !found[off].locked ? Action.DISABLE_MOD : Action.NONE,
                        names[0] + " / " + names[1], d.source, off >= 0 && found[off] != null ? found[off].file : null,
                        off >= 0 ? names[off] : "optionClash".equals(d.key) ? names[0] : null);
                out.depName = off >= 0 ? names[1 - off] : names[1];
                // другий мод пари: кнопка «Вимкнути» і для нього, бо який лишити, вирішує гравець
                if ("optionClash".equals(d.key) && off >= 0 && found[1 - off] != null && !found[1 - off].locked) {
                    out.depFile = found[1 - off].file;
                }
                out.depId = d.depId;
                return out;
            }
            if (d.missingClass != null) {
                for (com.gummer.launcher.manage.InstanceMods.Mod m : mods) {
                    if (!m.enabled || !hasAny(m.file, java.util.Collections.singleton(d.missingClass))) continue;
                    com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(m.file);
                    String name = info.name != null ? info.name : d.detail;
                    boolean friend = friendNetMod(info.id) || friendNetMod(d.detail);
                    Action a = m.locked ? Action.NONE : Action.DISABLE_MOD;
                    Diagnosis out = new Diagnosis(friend ? "friendModVersion" : "modCrash", a, name, d.source, m.file, name);
                    out.missingClass = d.missingClass;
                    return out;
                }
                if (friendNetMod(d.detail)) return new Diagnosis("friendModVersion", Action.NONE, d.detail, d.source, null, d.detail);
            }
        } catch (RuntimeException ignored) {
            // без кнопки
        }
        return withMod(instance, d);
    }

    /**
     * 20.12.2026 (тікет #551): мод, у якого всередині (META-INF/jars, META-INF/jarjar) лежить jar з пакетом модуля
     * {@code d.detail} (com.electronwill.nightconfig.toml → com/electronwill/nightconfig/toml/). Знайшли: кнопка
     * «Вимкнути» для нього; ні: причина без кнопки, з назвою бібліотеки.
     */
    static Diagnosis withLibOwner(Instance instance, Diagnosis d) {
        if (d.detail == null) return d;
        String pkg = d.detail.replace('.', '/') + "/";
        try {
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!m.enabled || !nestsPackage(m.file, pkg)) continue;
                com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(m.file);
                String name = info.name != null ? info.name : m.file.getName();
                Diagnosis out = new Diagnosis("libTwice", m.locked ? Action.NONE : Action.DISABLE_MOD, d.detail, d.source, m.file, name);
                out.depName = d.detail;
                return out;
            }
        } catch (RuntimeException ignored) {
            // без кнопки
        }
        return d;
    }

    /** У jar-in-jar цього мода є класи пакета {@code pkg}. */
    static boolean nestsPackage(File jar, String pkg) {
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                java.util.zip.ZipEntry e = en.nextElement();
                String n = e.getName();
                if (!n.endsWith(".jar") || !(n.startsWith("META-INF/jars/") || n.startsWith("META-INF/jarjar/"))) continue;
                try (java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(z.getInputStream(e))) {
                    for (java.util.zip.ZipEntry ie; (ie = in.getNextEntry()) != null; ) {
                        if (ie.getName().startsWith(pkg) && ie.getName().endsWith(".class")) return true;
                    }
                }
            }
        } catch (java.io.IOException e) {
            // не читається
        }
        return false;
    }

    /** У jar є хоч один з цих файлів міксинів (у корені, як їх пише Mixin). */
    private static boolean hasAny(File jar, java.util.Set<String> names) {
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(jar)) {
            for (String n : names) if (z.getEntry(n) != null) return true;
        } catch (java.io.IOException e) {
            // не читається
        }
        return false;
    }

    /** Конфіг міксинів, що не вставився (див. виклик): група 1 «Critical injection failure», група 2 «MixinApplyError». */
    /** 08.12.2026 (тікет #306): ознаки того, що гру зупинив саме збій міксина (у тексті звіту про збій). */
    private static final Pattern MIXIN_FATAL = Pattern.compile(
            "MixinApplyError|MixinTransformerError|MixinException|InjectionError|InvalidInjection|InvalidMixin"
            + "|Critical injection failure|FAILED during APPLY|Mixin apply");

    private static final Pattern MIXIN_CONFIG_FAIL = Pattern.compile(
            "Critical injection failure:[^\\n]*? in ([A-Za-z0-9_.\\-]+?)\\.json:"
            + "|MixinApplyError: Mixin \\[([A-Za-z0-9_.\\-]+?)\\.json:[^\\]]*\\][^\\n]*FAILED during APPLY");

    private static final Pattern MIXIN_APPLY_FAIL = Pattern.compile("Mixin apply failed ([A-Za-z0-9_.\\-]+\\.json):");

    /** 18.12.2026 (тікет #484): назва конфігу міксинів, що звалив гру ({@code x.mixins.json}), або null. */
    static String mixinConfigOf(String t) {
        Matcher fatal = MIXIN_CONFIG_FAIL.matcher(t);
        if (fatal.find()) return (fatal.group(1) != null ? fatal.group(1) : fatal.group(2)) + ".json";
        Matcher apply = MIXIN_APPLY_FAIL.matcher(t);
        return apply.find() ? apply.group(1) : null;
    }

    /** «immediatelyfast-common.mixins» -> «immediatelyfast», «mixins.superbwarfare» -> «superbwarfare». */
    static String mixinModId(String config) {
        String s = config.toLowerCase(java.util.Locale.ROOT);
        s = s.replaceAll("(^|\\.)mixins?(\\.|$)", "$1$2").replaceAll("^\\.+|\\.+$", "");
        int dot = s.indexOf('.');
        if (dot > 0) s = s.substring(0, dot);
        s = s.replaceAll("[-_](common|forge|fabric|neoforge|quilt|client|core)$", "");
        return s.isEmpty() ? null : s;
    }

    /** id, які не є «винним модом»: сама гра і завантажувачі. */
    private static final java.util.Set<String> BUILTIN = new java.util.HashSet<String>(java.util.Arrays.asList(
            "minecraft", "java", "forge", "neoforge", "fml", "fabricloader", "fabric", "quilt_loader", "mixinextras", "unknown"));

    /**
     * 17.11.2026: якщо причина в конкретному моді (mixin, «звалив мод»), знайти його увімкнений jar у цій збірці: тоді
     * у вікні буде кнопка «Вимкнути». Назва мода замість id. Мод StalDayZ (заблокований) не пропонуємо.
     */
    /**
     * 07.12.2026 (тікет #294): «Контрольований доступ до папок» вимкнено (знає {@link com.gummer.launcher.util.WindowsSecurityInfo},
     * тут фоновий потік), тож кнопка «Відкрити захист Windows» і порада вимкнути його гравцю нічим не допоможуть. Файл тримав
     * антивірус чи, з текою в OneDrive, синхронізація OneDrive: тоді кнопка «Перенести гру». Стан невідомий: як раніше.
     */
    /** 25.12.2026 (тікети #666, #667): недописаний jar, який Fabric готує перед грою: його тримає ще одна запущена копія цієї ж збірки. */
    static boolean heldByOtherCopy(String path) {
        if (path == null) return false;
        String p = path.replace('\\', '/');
        // 26.12.2026 (тікет #684): Sable розпаковує свою бібліотеку в теку гри, а її тримає перша копія гри
        return p.matches("(?s).*/[.]fabric/(?:remappedJars|processedMods)/.*[.]tmp") || p.matches("(?s).*/[.]sable/natives/[^/]+[.]dll");
    }

    /** 26.12.2026 (тікет #684): збірки, другу копію яких гравець запустив, погодившись на це (ставить LaunchSupervisor). */
    private static final java.util.Set<String> SECOND_COPY = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Цей запуск збірки йде поруч з іншою її копією ({@code true}) чи сам ({@code false}). */
    public static void secondCopy(String instanceName, boolean second) {
        if (second) SECOND_COPY.add(instanceName);
        else SECOND_COPY.remove(instanceName);
    }

    /** Файл зайняла інша копія гри: порада про неї, а не про захист Windows. Інакше null. */
    static Diagnosis otherCopy(Instance instance, Diagnosis d) {
        if (!heldByOtherCopy(d.detail) && (instance == null || !SECOND_COPY.contains(instance.getName()))) return null;
        Diagnosis o = new Diagnosis(d.key, Action.NONE, d.detail, d.source);
        o.otherCopy = true;
        return o;
    }

    private static Diagnosis withProtection(Instance instance, Diagnosis d) {
        Diagnosis copy = otherCopy(instance, d);
        if (copy != null) return copy;
        String sec;
        try {
            sec = com.gummer.launcher.util.WindowsSecurityInfo.lines();
        } catch (RuntimeException e) {
            return d;
        }
        if (sec == null || !sec.contains("Контрольований доступ до папок: вимкнено")) return d;
        boolean oneDrive = false;
        try {
            oneDrive = com.gummer.launcher.util.DataDirMove.inOneDrive(instance.getContentDir());
        } catch (RuntimeException ignored) {
            // без OneDrive
        }
        Diagnosis out = new Diagnosis(d.key, oneDrive ? Action.MOVE_DATA_DIR : Action.NONE, d.detail, d.source);
        out.cfaOff = true;
        out.oneDrive = oneDrive;
        return out;
    }

    /**
     * 12.12.2026 (тікет #365): packetTwice «A / B». Назви обох модів, і кнопка «Вимкнути» окремого мода B (дубль того, що
     * вже є в A). Окремого B немає (пакет двічі реєструє сам A чи вкладений мод): без кнопки, лише пояснення.
     */
    private static Diagnosis withPacketPair(Instance instance, Diagnosis d) {
        String owner = d.depId, dup = d.modName;
        try {
            String ownerName = owner, dupName = dup;
            File dupFile = null;
            boolean dupLocked = false;
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!m.enabled) continue;
                com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(m.file);
                String id = info.id == null ? "" : info.id;
                if (id.equalsIgnoreCase(owner)) {
                    if (info.name != null) ownerName = info.name;
                } else if (id.equalsIgnoreCase(dup) && dupFile == null) {
                    dupFile = m.file;
                    dupLocked = m.locked;
                    if (info.name != null) dupName = info.name;
                }
            }
            Diagnosis out = new Diagnosis("packetTwice", dupFile != null && !dupLocked ? Action.DISABLE_MOD : Action.NONE,
                    ownerName + " / " + dupName, d.source, dupFile != null && !dupLocked ? dupFile : null, dupName);
            out.depName = ownerName;
            out.depId = owner;
            return out;
        } catch (RuntimeException ignored) {
            return d;
        }
    }

    /** «Mod soulsweapons requires projectile_damage 3.2.2+1.20.1», далі «Currently, projectile_damage is 3.2.3+1.20.1». */
    private static final Pattern EXACT_DEP = Pattern.compile("Mod ([A-Za-z0-9_\\-]+) (?:requires|only supports) (?!minecraft |forge |neoforge |java )"
            + "([A-Za-z0-9_\\-]+) ([0-9][^\\s]*)\\s*\\n\\s*Currently, [A-Za-z0-9_\\-]+ is (\\S+)");
    private static final Pattern UPPER_DEP = Pattern.compile("Expected range: '[\\[(](?:([^,'\\])]*),)?([^,'\\])]+)[\\])]'");

    /**
     * 21.12.2026 (тікет #567, JoJo's Bizarre Modpack): Marium's Soulslike Weaponry 1.2.4 вимагає projectile_damage рівно
     * 3.2.2+1.20.1, а в збірці 3.2.3+1.20.1, тобто новіша. Лаунчер казав «потрібна новіша версія» і радив оновити. Тут
     * версія вища за верхню межу: потрібна старша. null: не вища або не розібрати (тоді як раніше).
     */
    private static Diagnosis depTooNew(String mod, String dep, String range, String have, File source) {
        Matcher m = UPPER_DEP.matcher(range);
        if (!m.find()) return null;
        String low = m.group(1), up = m.group(2).trim();
        int[] h = com.gummer.launcher.manage.McRange.parse(numbers(have)), u = com.gummer.launcher.manage.McRange.parse(numbers(up));
        if (h == null || u == null) return null;
        int c = com.gummer.launcher.manage.McRange.cmp(h, u);
        boolean open = m.group().endsWith(")'"); // «[2.1.34,2.2)»: 2.2 вже зависока
        if (c < 0 || c == 0 && !open) return null;
        String need = low == null || low.trim().equals(up) ? up : m.group().substring("Expected range: '".length(), m.group().length() - 1);
        Diagnosis d = new Diagnosis("depTooNew", Action.NONE, mod + " → " + dep + " " + need, source);
        d.depId = dep;
        d.depName = dep;
        d.depVersion = have;
        d.depNeed = need;
        return d;
    }

    private static String numbers(String v) {
        int plus = v.indexOf('+');
        return (plus >= 0 ? v.substring(0, plus) : v).trim();
    }

    private static Diagnosis withMod(Instance instance, Diagnosis d) {
        if (d.detail != null && ("missingDep".equals(d.key) || "depTooOld".equals(d.key) || "depTooNew".equals(d.key))) return withDependent(instance, d);
        if (d.detail == null || !("mixin".equals(d.key) || "modCrash".equals(d.key) || "modSuspect".equals(d.key)
                || "modLoaderApi".equals(d.key) || "modBadFile".equals(d.key) || "modPinsLoader".equals(d.key)
                || "modInvalidFile".equals(d.key))) return d;
        try {
            String id = d.detail.toLowerCase(java.util.Locale.ROOT);
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!m.enabled || m.locked) continue;
                com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(m.file);
                if ("modInvalidFile".equals(d.key)) { // тест 66: причина називає файл, а не мод
                    if (m.file.getName().equalsIgnoreCase(d.detail)) {
                        return new Diagnosis(d.key, Action.DISABLE_MOD, info.name != null ? info.name : d.detail, d.source, m.file);
                    }
                    continue;
                }
                if (info.provides.contains(id) || info.name != null && info.name.equalsIgnoreCase(d.detail)
                        || "mixin".equals(d.key) && d.mixinConfig != null && hasAny(m.file, java.util.Collections.singleton(d.mixinConfig))) {
                    Diagnosis out = new Diagnosis(d.key, Action.DISABLE_MOD, info.name != null ? info.name : d.detail, d.source, m.file);
                    out.missingClass = d.missingClass;
                    // тікет #468: яку версію модлоадера хоче мод і яка стоїть
                    out.loader = d.loader;
                    out.depName = d.depName;
                    out.depVersion = d.depVersion;
                    return out;
                }
            }
        } catch (RuntimeException ignored) {
            // без кнопки
        }
        return d;
    }

    /**
     * 18.11.2026 (власник: помічник при вильоті з людською назвою мода і кнопками). «mod → залежність»: мод зліва
     * знайти в збірці, показати його назву замість id і дати кнопку «Вимкнути» саме його: без нього гра запуститься.
     */
    private static Diagnosis withDependent(Instance instance, Diagnosis d) {
        int arrow = d.detail.indexOf(" → ");
        if (arrow <= 0) return d;
        String id = d.detail.substring(0, arrow).trim().toLowerCase(java.util.Locale.ROOT);
        try {
            for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
                if (!m.enabled || m.locked) continue;
                com.gummer.launcher.manage.ModInfo info = com.gummer.launcher.manage.ModInfo.of(m.file);
                if (!id.equals(info.id == null ? null : info.id.toLowerCase(java.util.Locale.ROOT)) && !info.provides.contains(id)) continue;
                String name = info.name != null ? info.name : id;
                Diagnosis out = new Diagnosis(d.key, Action.DISABLE_MOD, name + d.detail.substring(arrow), d.source, m.file, name);
                String dep = d.detail.substring(arrow + 3).trim();
                int sp = dep.indexOf(' ');
                out.depId = sp > 0 ? dep.substring(0, sp) : dep;
                // 25.12.2026 (тікети #651, #675): MixinExtras у збірці є, але його ховає новіша копія в іншому моді (e4mc
                // від «Гри з другом»): «Докачати mixinextras» нічого не дасть, потрібна старша версія того мода
                if ("missingDep".equals(d.key) && "mixinextras".equalsIgnoreCase(out.depId)) {
                    com.gummer.launcher.manage.HiddenMixinExtras.Found hid = com.gummer.launcher.manage.HiddenMixinExtras.find(instance);
                    if (hid != null) {
                        java.io.File h = hid.hiders.get(0);
                        String by = com.gummer.launcher.manage.HiddenMixinExtras.nameOf(h);
                        Diagnosis fix = new Diagnosis("modHidesLib", Action.FIX_OTHER_MOD, by + " → " + name, d.source, h, by);
                        fix.depId = out.depId;
                        fix.depFile = h;
                        fix.depName = by;
                        fix.depVersion = com.gummer.launcher.manage.ModInfo.of(h).version;
                        fix.depNeed = name;
                        return fix;
                    }
                }
                if ("depTooOld".equals(d.key)) out.depFile = providerOf(instance, out.depId);
                if ("depTooNew".equals(d.key)) {
                    // кнопки «Встановити попередню версію» залежності і «Вимкнути» мод, якому вона не підходить
                    Diagnosis fix = new Diagnosis(d.key, Action.FIX_OTHER_MOD, out.detail, d.source, m.file, name);
                    fix.depId = d.depId;
                    fix.depFile = providerOf(instance, d.depId);
                    String title = fix.depFile == null ? null : com.gummer.launcher.manage.ModInfo.of(fix.depFile).name;
                    fix.depName = title != null ? title : d.depName;
                    fix.depVersion = d.depVersion;
                    fix.depNeed = d.depNeed;
                    return fix;
                }
                return out;
            }
        } catch (RuntimeException ignored) {
            // без кнопки
        }
        return d;
    }

    /** Увімкнений jar збірки, що дає id (для оновлення застарілої залежності), або null. */
    private static File providerOf(Instance instance, String id) {
        String low = id.toLowerCase(java.util.Locale.ROOT);
        for (com.gummer.launcher.manage.InstanceMods.Mod m : com.gummer.launcher.manage.InstanceMods.list(instance)) {
            if (!m.enabled || m.locked) continue;
            if (com.gummer.launcher.manage.ModInfo.of(m.file).provides.contains(low)) return m.file;
        }
        return null;
    }

    private static String firstGroup(Matcher m) {
        for (int i = 1; i <= m.groupCount(); i++) {
            if (m.group(i) != null) return m.group(i);
        }
        return null;
    }

    private static String firstGroupOrNull(Matcher m) {
        try {
            return firstGroup(m);
        } catch (IllegalStateException e) {
            return null; // збігу регулярки не було, причина знайдена за простим рядком
        }
    }

    private static File newest(File dir, String prefix, String suffix, long since) {
        File[] files = dir.listFiles();
        if (files == null) return null;
        File best = null;
        for (File f : files) {
            String n = f.getName();
            if (!f.isFile() || !n.startsWith(prefix) || !n.endsWith(suffix)) continue;
            if (f.lastModified() < since - 5000) continue;
            if (best == null || f.lastModified() > best.lastModified()) best = f;
        }
        return best;
    }

    /** 06.12.2026 (тікет #270): «mipLevels must be at most 4 for a texture of width 8 and height 8». */
    static final Pattern MIP_LEVELS = Pattern.compile("mipLevels must be at most (\\d+) for a texture of width \\d+ and height \\d+");
    /** 06.12.2026: ресурс-пак сервера в списку паків звіту про збій («Resource Packs: vanilla, ..., server/1»). */
    static final Pattern SERVER_PACK = Pattern.compile("Resource Packs:[^\\n]*\\bserver/");
    /** 06.12.2026 (тікети #260, #262, #263): Java-кадр hs_err у коді шейдерів Iris (і Oculus, форк Iris) чи OptiFine. */
    static final Pattern SHADER_FRAME = Pattern.compile("(?m)^[Jj]\\s+[^\\n]*?(net\\.irisshaders\\.|net\\.coderbot\\.iris\\.|net\\.optifine\\.shaders\\.)");
    /** Рядок конфігу шейдерів «ключ=значення». */
    private static final Pattern PROP_LINE = Pattern.compile("(?m)^\\s*([A-Za-z]+)\\s*=\\s*(.*?)\\s*$");

    /**
     * 06.12.2026 (тікети #260, #262, #263): виліт у драйвері відеокарти (ig7icd64.dll, Intel HD 4000), а в Java-кадрах
     * hs_err Iris збирав програми шейдерпака MakeUp-UltraFast ({@code glLinkProgram}). Порада «онови драйвер» тут ні до
     * чого: без шейдерів гра на цій відеокарті йде. Позначити {@link Diagnosis#shaderCrash} і знайти конфіг, де шейдери
     * ввімкнено (кнопка «Вимкнути шейдери»). Шейдери, вже вимкнені в конфігу, кнопки не дають.
     */
    static Diagnosis withShaders(Instance instance, Diagnosis d, String hsErr) {
        return hsErr == null || !SHADER_FRAME.matcher(hsErr).find() ? d : withShaderPack(instance, d);
    }

    /** Знайти конфіг, де шейдери ввімкнено, і дати діагнозу кнопку «Вимкнути шейдери». */
    private static Diagnosis withShaderPack(Instance instance, Diagnosis d) {
        d.shaderCrash = true;
        File dir = instance.getContentDir();
        for (String name : new String[]{"config/iris.properties", "config/oculus.properties"}) {
            File f = new File(dir, name);
            java.util.Map<String, String> p = props(f);
            if (p == null) continue;
            String pack = p.get("shaderPack");
            if (!"false".equalsIgnoreCase(p.get("enableShaders")) && pack != null && !pack.isEmpty()) {
                return shadersOff(d, f, pack);
            }
        }
        File of = new File(dir, "optionsshaders.txt");
        java.util.Map<String, String> p = props(of);
        String pack = p != null ? p.get("shaderPack") : null;
        if (pack != null && !pack.isEmpty() && !"OFF".equals(pack)) return shadersOff(d, of, "(internal)".equals(pack) ? null : pack);
        return d;
    }

    /** Той самий діагноз driver, але з кнопкою «Вимкнути шейдери». */
    private static Diagnosis shadersOff(Diagnosis d, File cfg, String pack) {
        Diagnosis o = new Diagnosis(d.key, Action.DISABLE_SHADERS, d.detail, d.source);
        o.glCrash = d.glCrash;
        o.oldIntel = d.oldIntel;
        o.shaderCrash = true;
        o.shaderConfig = cfg;
        o.shaderPack = pack;
        return o;
    }

    /** Ключі файлу «ключ=значення», або null, якщо файлу немає. */
    private static java.util.Map<String, String> props(File f) {
        if (!f.isFile()) return null;
        java.util.Map<String, String> out = new java.util.HashMap<String, String>();
        Matcher m = PROP_LINE.matcher(head(f, 256 * 1024));
        while (m.find()) out.put(m.group(1), m.group(2));
        return out;
    }

    /**
     * Вимкнути шейдери: Iris і Oculus {@code enableShaders=false}, OptiFine {@code shaderPack=OFF}. Решта файлу як була,
     * вибраний шейдерпак Iris лишається вибраним (гравець увімкне його в грі, коли захоче).
     */
    public static void disableShaders(File cfg) throws IOException {
        boolean optifine = cfg.getName().equals("optionsshaders.txt");
        setProp(cfg, optifine ? "shaderPack" : "enableShaders", optifine ? "OFF" : "false", "=");
    }

    /** 07.12.2026 (тікет #284): «Графічний API» гри 26.x на OpenGL (рядок {@code preferredGraphicsBackend:"opengl"}). */
    public static void useOpenGl(File options) throws IOException {
        setGraphicsApi(options, GRAPHICS_OPENGL);
    }

    /** 14.12.2026: значення «Графічного API» гри 26.x ({@code PreferredGraphicsApi}: default, opengl, vulkan). */
    public static final String GRAPHICS_DEFAULT = "default", GRAPHICS_OPENGL = "opengl", GRAPHICS_VULKAN = "vulkan";
    private static final Pattern GRAPHICS_LINE = Pattern.compile("(?m)^[ \\t]*preferredGraphicsBackend[ \\t]*:[ \\t]*\"?([a-z]+)\"?");

    /** 14.12.2026 (тестер Vem): «Графічний API» з {@code options.txt}; файлу чи рядка немає: {@link #GRAPHICS_DEFAULT}. */
    public static String graphicsApi(File options) {
        try {
            if (!options.isFile()) return GRAPHICS_DEFAULT;
            Matcher m = GRAPHICS_LINE.matcher(new String(java.nio.file.Files.readAllBytes(options.toPath()), StandardCharsets.UTF_8));
            return m.find() ? m.group(1) : GRAPHICS_DEFAULT;
        } catch (IOException e) {
            return GRAPHICS_DEFAULT;
        }
    }

    public static void setGraphicsApi(File options, String api) throws IOException {
        setProp(options, "preferredGraphicsBackend", "\"" + api + "\"", ":");
    }

    /** 14.12.2026: вибір «Графічного API» є лише з Minecraft 26.1 (Vulkan); версія невідома: немає. */
    public static boolean hasGraphicsApi(String gameVersion) {
        if (gameVersion == null) return false;
        Matcher m = Pattern.compile("^(\\d+)\\.").matcher(gameVersion.trim());
        return m.find() && Integer.parseInt(m.group(1)) >= 26;
    }

    /** 14.12.2026 (тікет #413): рядок підключення до сервера (1.16 «[main/INFO]: Connecting to», Forge з назвою класу). */
    private static final Pattern CONNECTING = Pattern.compile("(?m)^\\[[^\\r\\n]*\\]: Connecting to [^\\r\\n]+");
    /** Атлас блоків готовий: гра дочитала текстури (кінець завантаження ресурсів). */
    private static final String BLOCK_ATLAS = "textures/atlas/blocks.png-atlas";
    private static final String CLIENT_TASK_ERROR = "Error executing task on Client";

    /**
     * 14.12.2026 (тікет #413, Fabric 1.16.5, Sodium, Intel HD 530): у лозі гри спершу «Connecting to», потім перша
     * помилка обробки пакета сервера, і лише після неї атлас блоків. Тобто гра зайшла на сервер, поки ще вантажила
     * текстури, і впала на вході в світ (у #413 Sodium {@code FluidRenderer.<init>} у вході, далі гравця немає і
     * десятки NPE). Звичайний вхід через меню йде вже після атласу, тож він сюди не потрапляє.
     */
    static Diagnosis joinedTooEarly(String log, File source) {
        if (log == null) return null;
        Matcher c = CONNECTING.matcher(log);
        if (!c.find()) return null;
        int err = log.indexOf(CLIENT_TASK_ERROR, c.end());
        if (err < 0) return null;
        // початок завантаження ресурсів теж має бути в цьому шматку лога (довгий лог лаунчер читає з кінця)
        int reload = log.lastIndexOf(RELOADING, err);
        if (reload < 0) return null;
        int from = Math.min(c.start(), reload);
        int atlas = log.indexOf(BLOCK_ATLAS, from);
        if (atlas >= 0 && atlas < err) return null;
        return new Diagnosis("joinEarly", Action.NO_QUICK_JOIN, null, source);
    }

    private static final String RELOADING = "Reloading ResourceManager";

    /** Кадри завантаження світу до старту його сервера (назви гри 26.x). */
    private static final Pattern WORLD_LOAD_FRAME = Pattern.compile(
            "net\\.minecraft\\.(?:server\\.(?:ReloadableServerResources|WorldLoader)|client\\.gui\\.screens\\.worldselection\\.(?:WorldOpenFlows|CreateWorldScreen))\\b");
    private static final String WORLD_STARTED = "Starting integrated minecraft server version";

    /**
     * 24.12.2026 (тікет #626, Fabric 26.4.1, mcwifipnp для 26.3): клік «Створити світ» впав з NoSuchFieldError у команді
     * мода. Гра 26.x обробляє кліки як задачі, помилку лише пише в лог («Error executing task on Client»), і екран
     * завантаження світу лишається назавжди: гравець чекав годину. Текст цієї помилки (від «Error executing task» до
     * наступного запису лога), якщо після неї світ так і не почав завантажуватись, інакше null.
     */
    static String worldStuckTrace(String log) {
        if (log == null) return null;
        int at = log.lastIndexOf(CLIENT_TASK_ERROR);
        while (at >= 0) {
            int end = log.indexOf("\n[", at);
            String trace = log.substring(at, end < 0 ? log.length() : end);
            if (WORLD_LOAD_FRAME.matcher(trace).find()) return log.indexOf(WORLD_STARTED, at) >= 0 ? null : trace;
            at = at == 0 ? -1 : log.lastIndexOf(CLIENT_TASK_ERROR, at - 1);
        }
        return null;
    }

    /** Світ не завантажився через помилку мода ({@link #worldStuckTrace}), або null. Мод не знайдено: лише порада. */
    public static Diagnosis worldStuck(Instance instance, String log, File source) {
        String trace = worldStuckTrace(log);
        if (trace == null || instance == null) return null;
        Diagnosis mod = gameMemberMissing(instance, trace, source);
        if (mod == null) {
            int cause = trace.lastIndexOf("Caused by: ");
            mod = topFrameMod(instance, cause >= 0 ? trace.substring(cause) : trace, source);
        }
        if (mod == null || mod.modFile == null) return new Diagnosis("worldStuck", Action.NONE, null, source, null, null);
        Diagnosis d = new Diagnosis("worldStuck", Action.DISABLE_MOD, mod.modName, source, mod.modFile, mod.modName);
        d.modFor = mod.modFor;
        d.gameVersion = mod.gameVersion;
        return d;
    }

    /** «	jcraft:stand_type: jcraft_d4clt:d4c_love_train»: реєстр, потім предмет світу, якого в гравця немає. */
    private static final Pattern MISSING_ENTRY = Pattern.compile("^\\s+[a-z0-9_.-]+:[a-z0-9_./-]+: ([a-z0-9_.-]+):[^\\s:]+\\s*$");
    private static final String MISSING_ENTRIES = "Missing registry data for impl connection:";

    /**
     * 22.12.2026 (тікет #585, Forge 1.20.1, вхід у світ друга): моди гравця і світу різні. Forge мав показати вікно з
     * переліком, але впав у ньому самому (NullPointerException у {@code ModMismatchDisconnectedScreen}), і гравець бачив
     * «причину визначити не вдалось». Чиїх предметів бракує, Forge пише в лог перед відмовою: беремо звідти id модів.
     */
    static Diagnosis worldMods(String t, File source) {
        if (!t.contains("ModMismatchDisconnectedScreen$MismatchInfoPanel")) return null;
        java.util.Set<String> mods = new java.util.LinkedHashSet<String>();
        int at = t.lastIndexOf(MISSING_ENTRIES);
        if (at >= 0) {
            String[] lines = t.substring(at).split("\n");
            for (int i = 1; i < lines.length; i++) {
                Matcher m = MISSING_ENTRY.matcher(lines[i]);
                if (!m.matches()) break;
                if (!"minecraft".equals(m.group(1)) && !"forge".equals(m.group(1))) mods.add(m.group(1));
            }
        }
        StringBuilder names = new StringBuilder();
        int n = 0;
        for (String id : mods) {
            if (n++ == 8) {
                names.append("...");
                break;
            }
            names.append(names.length() > 0 ? ", " : "").append(id);
        }
        return new Diagnosis("worldMods", Action.NONE, names.length() == 0 ? null : names.toString(), source);
    }

    /** 07.12.2026 (тікет #284): помилка Vulkan («VK_ERROR_OUT_OF_DEVICE_MEMORY»). */
    static final Pattern VK_ERROR = Pattern.compile("VK_ERROR_[A-Z_]{3,}");
    /** 07.12.2026 (тікет #284): рядок стеку в рушії Vulkan гри 26.x. */
    static final Pattern VULKAN_FRAME = Pattern.compile("(?m)^\\s*at \\S*com\\.mojang\\.renderpearl\\.backend\\.vulkan\\.");

    /** 06.12.2026 (тікет #270): «Рівні MIP-текстур» у {@code options.txt} не більше {@code max} (рядок {@code mipmapLevels:N}). */
    public static void lowerMipmap(File options, int max) throws IOException {
        setProp(options, "mipmapLevels", String.valueOf(Math.max(0, max)), ":");
    }

    /** Замінити значення ключа у файлі «ключ=значення» (чи «ключ:значення»), або дописати рядок; закінчення рядків як були. */
    private static void setProp(File f, String key, String value, String sep) throws IOException {
        String cfg = f.isFile() ? new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : "";
        String nl = cfg.contains("\r\n") ? "\r\n" : "\n";
        Matcher m = Pattern.compile("(?m)^([ \\t]*" + Pattern.quote(key) + "[ \\t]*" + Pattern.quote(sep) + ")[^\\r\\n]*").matcher(cfg);
        if (m.find()) {
            cfg = cfg.substring(0, m.start()) + m.group(1) + value + cfg.substring(m.end());
        } else {
            if (!cfg.isEmpty() && !cfg.endsWith("\n")) cfg += nl;
            cfg += key + sep + value + nl;
        }
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        java.nio.file.Files.write(f.toPath(), cfg.getBytes(StandardCharsets.UTF_8));
    }

    /** 11.12.2026 (тікети #347, #348, #352): файл кешу Fabric, група 1 ім'я jar. */
    static final Pattern FABRIC_CACHE = Pattern.compile(
            "[\\\\/]\\.fabric[\\\\/](?:processedMods|remappedJars)[\\\\/](?:[^\\\\/\\s:]+[\\\\/])*([^\\\\/\\s:]+?\\.jar)");
    /** 11.12.2026 (тікет #338): Smart App Control чи інша політика Windows не дала завантажити dll, група 1 ім'я dll. */
    static final Pattern APP_CONTROL = Pattern.compile("([^\\\\/\\s:\\[]+\\.dll): An Application Control policy has blocked this file");
    /**
     * 11.12.2026 (тікет #328): мод викликав метод чи поле гри, якого в цій версії немає («NoSuchMethodError:
     * 'net.minecraft.class_1928 net.minecraft.class_3218.method_64395()'»): мод зроблено під іншу версію гри.
     */
    // 19.12.2026 (тікет #510): AmbientSounds для 1.21.4 у грі 1.21.11: немає цілого класу гри («NoClassDefFoundError:
    // net/minecraft/class_2960$class_2961»). Було «файли гри пошкоджені», і перевстановлення нічого не міняло
    static final Pattern GAME_MEMBER_MISSING = Pattern.compile("java\\.lang\\.(?:NoSuch(?:Method|Field)Error: [^\\r\\n]*net[./]minecraft[./]"
            + "|NoClassDefFoundError: net/minecraft/)");
    /** GLFW у Windows: драйвер не дав програмі OpenGL жодної версії. */
    static final String NO_OPENGL = "WGL: The driver does not appear to support OpenGL";
    /**
     * 18.12.2026 (тікет #478, Intel HD Graphics, Windows 7, Main 1.21): OpenGL є, але старіший за 3.2: «GLFW error 65543:
     * WGL: OpenGL profile requested but WGL_ARB_create_context_profile is unavailable».
     */
    static final String NO_GL32 = "WGL_ARB_create_context_profile is unavailable";
    /**
     * 14.12.2026 (тікет #409, NeoForge 1.21.11): гра не змогла створити своє вікно, показала системне повідомлення і
     * закрилась з кодом 0 («[Render thread/WARN]: Failed to create window: »). Лаунчер рахував це виходом з гри.
     */
    static final Pattern WINDOW_FAILED = Pattern.compile("(?m)^[^\\r\\n]*/(?:WARN|ERROR|FATAL)\\][^\\r\\n]*: Failed to create window: ");
    /** 19.12.2026: нові версії гри (SDL) пишуть свою версію: «SDL [SYSTEM]: App version: 26.4.1». */
    static final Pattern SDL_APP_VERSION = Pattern.compile("SDL \\[SYSTEM\\]: App version: ([0-9][0-9A-Za-z.\\-]*)");
    /** 11.12.2026 (тікет #330): Intel HD Graphics 2000 чи 3000 (Sandy Bridge, 2011): OpenGL 3.1 і не вище. */
    static final Pattern SANDY_BRIDGE = Pattern.compile("Intel(?:\\(R\\))? HD Graphics [23]000\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern BARE_INTEL = Pattern.compile("Intel(?:\\(R\\))? HD Graphics(?: Family)?", Pattern.CASE_INSENSITIVE);

    /**
     * 22.12.2026 (тікет #592): Windows називає відеокарту просто «Intel(R) HD Graphics». Так підписані вбудовані відеокарти
     * перших Core i і дешевих Pentium та Celeron, серед них ті, чий останній драйвер не дає Java OpenGL. Іншої в ПК немає.
     */
    static boolean bareIntel(java.util.List<String> adapters) {
        for (String a : adapters) if (!BARE_INTEL.matcher(a.trim()).matches()) return false;
        return !adapters.isEmpty();
    }

    /**
     * 29.12.2026 (тікет #757): вбудована графіка чипсетів Intel до 2010 року («Mobile Intel(R) 4 Series Express», «G41 Express»,
     * GMA): OpenGL 2.1 і нижче, нових драйверів немає. Іншої відеокарти в ПК немає.
     */
    static boolean intelChipset(java.util.List<String> adapters) {
        for (String a : adapters) if (!INTEL_CHIPSET.matcher(a).find()) return false;
        return !adapters.isEmpty();
    }

    private static final Pattern INTEL_CHIPSET = Pattern.compile("Intel(?:\\(R\\))? .*(?:\\bExpress\\b|\\bGMA\\b|Media Accelerator)", Pattern.CASE_INSENSITIVE);

    /** Відеокарта ПК (список Windows) чи текст логів називає Intel HD Graphics 2000 чи 3000. */
    static boolean sandyBridge(String t) {
        if (SANDY_BRIDGE.matcher(t).find()) return true;
        try {
            if (com.gummer.launcher.util.Gpu.adaptersReady()) {
                for (String a : com.gummer.launcher.util.Gpu.adapters()) if (SANDY_BRIDGE.matcher(a).find()) return true;
            }
        } catch (RuntimeException | LinkageError ignored) {
            // без списку відеокарт
        }
        return false;
    }

    /** hs_err: «Problematic frame: # C  [ig7icd64.dll+0x22ee7]», драйвер Intel HD 2000-4000 (Sandy і Ivy Bridge). */
    static final Pattern OLD_INTEL = Pattern.compile("Problematic frame:\\s*#\\s*C\\s+\\[ig[67]icd(64|32)\\.dll\\+0x", Pattern.CASE_INSENSITIVE);

    /** Перші {@code max} байт файлу (рядок проблемного кадру hs_err на початку, а {@link #tail} читає кінець). */
    static String head(File f, int max) {
        try (java.io.InputStream in = new java.io.FileInputStream(f)) {
            byte[] b = new byte[max];
            int n = 0, r;
            while (n < max && (r = in.read(b, n, max - n)) > 0) n += r;
            return new String(b, 0, n, java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return "";
        }
    }

    private static String tail(File f) {
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            long len = raf.length();
            long start = Math.max(0, len - TAIL);
            byte[] b = new byte[(int) (len - start)];
            raf.seek(start);
            raf.readFully(b);
            return new String(b, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }
}
