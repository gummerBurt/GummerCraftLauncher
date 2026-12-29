/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import com.gummer.launcher.shared.BootstrapConfig;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.SharedLocale;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.logging.Level;

/**
 * 20.11.2026 (тікет #88, власник: «можна якось "помічником" зафіксити цю проблему з вандрайвом?»): тека даних, з якої
 * гра не може запуститись. Лише Windows.
 *
 * <p><b>Що ловимо:</b> шлях з літерами, яких немає в кодовій сторінці Windows для програм ({@code sun.jnu.encoding},
 * наприклад «Документи» при Cp1252). Java отримує такий шлях з «?» замість літер і не знаходить файли, гра закривається
 * з кодом 1 ще до першого рядка логу. Так у гравця з тікета #88: {@code OneDrive\?????????\GummerCraft} у лозі лаунчера.
 * Сам OneDrive (Документи в OneDrive з латинськими літерами) гру не ламає, тож його не чіпаємо.</p>
 *
 * <p><b>Коли:</b> лише після справжнього вильоту ({@code CrashAnalyzer.badLettersPath}, кнопка у вікні вильоту), не перед
 * кожним запуском (власник: «змушувати міняти теку з документів в appdata я б не дуже хотів без нагальної потреби»).
 * Гравці, у яких гра з Документів іде, цього ніколи не побачать.</p>
 *
 * <p><b>Перехід</b> ({@link #offerMove}): з 05.12.2026 повне перенесення ({@link DataDirMoveUi#moveTo}) на безпечну
 * (з 09.12.2026 {@code C:\GummerCraft}, якщо там можна створити теку, інакше {@code %LOCALAPPDATA%\GummerCraft\data};
 * див. {@link #safeDir}): усі збірки, світи, Java, акаунт, налаштування, з розміром, поступом, «Скасувати», відкатом і
 * перезапуском. До того лише дрібні файли гравця і нова тека, а модпаки і свої збірки лишались у старій теці (лаунчер
 * відкривався без них). Портативний лаунчер (тека не з {@code bootstrap.yml}) не чіпається: лише порада.</p>
 */
@Log
public final class DataDirCheck {

    /** Дрібні файли гравця, які переносяться в нову теку (решту лаунчер докачає). */
    static final String[] CARRY = {"accounts.dat", "config.json", "launcher-ui.json", "stats-id.txt", "support.json", "support-accounts.json",
            "game-prefs.json", "news-cache.json", "packages_cache.json"};

    private DataDirCheck() {
    }

    /** Чи Windows передасть цей шлях Java без втрат (кодова сторінка для програм не Unicode). */
    public static boolean encodable(String path) {
        try {
            String enc = System.getProperty("sun.jnu.encoding");
            if (enc == null || enc.isEmpty()) return true;
            return Charset.forName(enc).newEncoder().canEncode(path);
        } catch (RuntimeException e) {
            return true; // невідома кодова сторінка: не вигадуємо
        }
    }

    /**
     * 06.12.2026 (гравець переніс гру в «D:\Gummercraft Minecraft 06.12.2026 3;29 16,6MB», бо Windows не дає двокрапку в
     * назві, і гра падала з «Error occurred during initialization of VM»): знак, з яким Java з цієї теки не запуститься,
     * або null. Крапка з комою (на Linux і macOS двокрапка) розділяє шляхи у списках Java: і її власний шлях до своїх
     * бібліотек ({@code jimage.dll}), і classpath гри ріжуться на ній навпіл. Перевірено: java.exe з теки «a;b» не
     * стартує. Знак оклику ламає адреси файлів усередині jar ({@code jar:file:...!/}), моди і Forge з такої теки не
     * знаходять свої файли.
     */
    public static String badChar(String path) {
        if (path == null) return null;
        if (path.indexOf(File.pathSeparatorChar) >= 0) return String.valueOf(File.pathSeparatorChar);
        if (path.indexOf('!') >= 0) return "!";
        return null;
    }

    /** OneDrive: сам по собі не причина, але нову теку туди не ставимо. */
    static boolean inOneDrive(String path) {
        String p = path.toLowerCase(Locale.ROOT).replace('/', '\\');
        if (p.contains("\\onedrive\\") || p.endsWith("\\onedrive") || p.contains("\\onedrive - ")) return true;
        for (String env : new String[]{"OneDrive", "OneDriveConsumer", "OneDriveCommercial"}) {
            String v = System.getenv(env);
            if (v == null || v.trim().isEmpty()) continue;
            String root = new File(v.trim()).getAbsolutePath().toLowerCase(Locale.ROOT);
            if (p.equals(root) || p.startsWith(root + "\\")) return true;
        }
        return false;
    }

    /**
     * Безпечна тека для даних або null, якщо такої не знайшлось. Нічого не лишає на диску.
     *
     * <p>09.12.2026 (гаммер: «3 + запасний 1»): спершу {@code C:\GummerCraft}: видима (гравець знайде моди і сам, без
     * лаунчера; {@code AppData} Windows ховає), без «Контрольованого доступу», OneDrive і кирилиці з імені користувача в
     * шляху. Якщо в корінь диска писати не можна (шкільні, робочі ПК) чи там чужа тека: {@code %LOCALAPPDATA%\GummerCraft\data}.
     * До того було навпаки. Проби: {@code -Dgummer.bootstrap.root} замість {@code C:\GummerCraft},
     * {@code -Dgummer.bootstrap.local} замість {@code %LOCALAPPDATA%\GummerCraft}.</p>
     */
    static File safeDir() {
        File root = rootDir();
        if (root != null && usable(root) && canCreate(root)) return root;
        String test = System.getProperty("gummer.bootstrap.local");
        String local = test != null && !test.trim().isEmpty() ? test.trim() : System.getenv("LOCALAPPDATA");
        if (local != null && !local.trim().isEmpty()) {
            File data = test != null && !test.trim().isEmpty() ? new File(local, "data")
                    : new File(local.trim(), "GummerCraft" + File.separator + "data");
            if (usable(data) && canCreate(data)) return data;
        }
        return null;
    }

    /** {@code C:\GummerCraft} на системному диску (чи тека з {@code -Dgummer.bootstrap.root}); не Windows: null. */
    static File rootDir() {
        String test = System.getProperty("gummer.bootstrap.root");
        if (test != null && !test.trim().isEmpty()) return new File(test.trim());
        if (!System.getProperty("os.name", "").startsWith("Windows")) return null;
        String drive = System.getenv("SystemDrive");
        if (drive == null || !drive.matches("[A-Za-z]:")) drive = "C:";
        return new File(drive + File.separator + "GummerCraft");
    }

    /**
     * Чи можна створити теку і писати в неї. Тека є: пробний файл. Немає: створити, пробний файл, прибрати створене.
     * Окремо від {@link #probeWrite}, бо в корінь {@code C:} звичайний користувач може створити теку, але не файл.
     */
    static boolean canCreate(File dir) {
        File d = dir.getAbsoluteFile();
        if (d.isDirectory()) return probeWrite(d);
        java.util.List<File> made = new java.util.ArrayList<>();
        for (File f = d; f != null && !f.exists(); f = f.getParentFile()) made.add(f);
        try {
            if (!d.mkdirs()) return false;
            return probeWrite(d);
        } catch (SecurityException e) {
            return false;
        } finally {
            for (File f : made) f.delete(); // від найглибшої: лише порожні, свої
        }
    }

    /** Без запису на диск: чи підходить шлях і чи тека (або найближча наявна батьківська) наша і доступна. */
    static boolean usable(File dir) {
        String path = dir.getAbsolutePath();
        if (!encodable(path) || badChar(path) != null || inOneDrive(path)) return false;
        if (dir.isDirectory()) {
            String[] names = dir.list();
            // чужа непорожня тека: не наша (немає config.json чи instances) - не беремо
            if (names != null && names.length > 0 && !new File(dir, "config.json").isFile() && !new File(dir, "instances").isDirectory()) {
                return false;
            }
            return Files.isWritable(dir.toPath());
        }
        if (dir.exists()) return false; // файл з такою назвою
        File parent = dir.getAbsoluteFile().getParentFile();
        while (parent != null && !parent.exists()) parent = parent.getParentFile();
        return parent != null && parent.isDirectory();
    }

    /**
     * 04.12.2026 (тікет #214): на старті (потік інтерфейсу) перевірити, що в теку даних можна писати. «Контрольований доступ
     * до папок» Windows мовчки не дає створити теку в «Документах», Java потім пише лише «The system cannot find the path
     * specified», налаштування не зберігаються, а збірки «не встановлено». Тоді одразу вікно доступу (ErrorExplainer
     * «access») з кнопками «Відкрити захист Windows» і «Перевстановити до нової теки».
     */
    public static void warnIfNotWritable(Window owner, Launcher launcher) {
        File base = launcher.getBaseDir();
        if (writable(base)) return;
        Block why = diagnose(base);
        File target = safeTarget(launcher);
        log.warning("Data dir is not writable: " + base + ", cause " + why + ", safe folder " + target
                + ", bootstrap " + Launcher.bootstrapVersion);
        com.gummer.launcher.crash.CrashDialog.launcher = launcher;
        String text = SharedLocale.tr("datadir.notWritable." + why.key, base.getAbsolutePath());
        if (target != null) {
            text += "\n\n" + SharedLocale.tr("datadir.notWritable.offer", target.getAbsolutePath());
        } else if (why == Block.CFA || why == Block.UNKNOWN) {
            // перенести не можна (найчастіше старий exe: інше місце для bootstrap.yml він не читає, а в «Документах» його
            // не переписати): лишається дозвіл у захисті Windows. Не обіцяємо «новий лаунчер з сайту», поки його немає
            text += "\n\n" + SharedLocale.tr("datadir.notWritable.noMove");
        }
        // OneDrive: «cloud», без кнопки захисту Windows (як для помилок OneDrive під час встановлення, тікет #307)
        com.skcraft.launcher.swing.SwingHelper.showAccessProblem(owner, why == Block.ONEDRIVE ? "cloud" : "access", text,
                "Data folder is not writable: " + base.getAbsolutePath() + " (" + why + ")");
    }

    /**
     * 09.12.2026: чому Windows не дає писати в теку даних. Від причини залежать текст і кнопки: «Відкрити захист Windows»
     * лише коли «Контрольований доступ» не вимкнено точно, перенесення лише туди, куди писати справді можна.
     */
    public enum Block {
        /** «Контрольований доступ до папок» увімкнено (реєстр). */
        CFA("cfa"),
        /** Тека в OneDrive. */
        ONEDRIVE("oneDrive"),
        /** Захист вимкнено, не OneDrive: антивірус чи права на теку. */
        OTHER("other"),
        /** Стан захисту невідомий (інший антивірус замість Захисника, реєстр не прочитався). */
        UNKNOWN("unknown");

        public final String key;

        Block(String key) {
            this.key = key;
        }
    }

    /** Причина для теки, куди не пишеться (саму можливість запису не перевіряє). Швидко, можна з потоку інтерфейсу. */
    public static Block diagnose(File dir) {
        Boolean cfa = WindowsSecurityInfo.cfaEnabled();
        if (Boolean.TRUE.equals(cfa)) return Block.CFA;
        if (inOneDrive(dir.getAbsolutePath())) return Block.ONEDRIVE;
        return Boolean.FALSE.equals(cfa) ? Block.OTHER : Block.UNKNOWN;
    }

    /**
     * 09.12.2026: куди перенесення справді допоможе, або null. Безпечна тека ({@link #safeDir}), у яку пишеться, лаунчер
     * встановлено через exe (не портативний) і перемкнути теку вдасться ({@link DataDirMove#canSwitch}).
     */
    public static File safeTarget(Launcher launcher) {
        File base = launcher.getBaseDir().getAbsoluteFile();
        File configured = DataDirMoveUi.configuredDir();
        if (configured == null || !DataDirMove.same(configured.getAbsoluteFile(), base)) return null;
        File target = safeDir();
        if (target == null || DataDirMove.same(target, base)) return null; // safeDir уже перевірив запис
        return DataDirMove.canSwitch() ? target : null;
    }

    /** Чи пишеться в теку (або в найближчу наявну батьківську, якщо її ще немає). Нічого не лишає на диску. */
    public static boolean probeWrite(File dir) {
        if (dir == null) return false;
        File d = dir.getAbsoluteFile();
        while (d != null && !d.isDirectory()) d = d.getParentFile();
        if (d == null) return false;
        try {
            File probe = File.createTempFile(".write-check", ".tmp", d);
            if (!probe.delete()) probe.deleteOnExit();
            return true;
        } catch (IOException | SecurityException e) {
            return false;
        }
    }

    /**
     * {@code %LOCALAPPDATA%\GummerCraft\bootstrap.yml} (exe із завантажувачем 2 читає його першим) або null. Шлях тут, а
     * не з {@code BootstrapConfig}: під старим exe працює його старий клас без цього методу.
     */
    static File localBootstrapFile() {
        String t = System.getProperty("gummer.bootstrap.local");
        if (t != null && !t.trim().isEmpty()) return new File(t.trim(), "bootstrap.yml");
        if (!System.getProperty("os.name", "").startsWith("Windows")) return null;
        String lad = System.getenv("LOCALAPPDATA");
        if (lad == null || lad.trim().isEmpty()) return null;
        return new File(new File(lad.trim(), "GummerCraft"), "bootstrap.yml");
    }

    /** Тека є (чи створилась) і в неї записується тимчасовий файл. */
    static boolean writable(File dir) {
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) return false;
        try {
            File probe = File.createTempFile(".write-check", ".tmp", dir);
            if (!probe.delete()) probe.deleteOnExit();
            return true;
        } catch (IOException | SecurityException e) {
            return false;
        }
    }

    /** З вікна вильоту «шлях з літерами, яких Java не бачить» (потік інтерфейсу). */
    public static void offerMove(Window owner, Launcher launcher) {
        offerMove(owner, launcher, true);
    }

    /**
     * Перенести гру на безпечну теку. 05.12.2026: повним перенесенням ({@link DataDirMoveUi#moveTo}: усі збірки, світи,
     * Java, акаунт, з розміром, поступом, «Скасувати» і відкатом). Раніше тут перемикалась лише тека з акаунтом і
     * налаштуваннями, а модпаки і свої збірки гравця лишались у старій теці: лаунчер відкривався без них.
     *
     * @param badLetters true: з вікна вильоту (пояснення про літери в шляху); false: з вікна «Windows не дає писати в
     *                   теку» (пояснення вже у ньому)
     */
    public static void offerMove(Window owner, Launcher launcher, boolean badLetters) {
        final File base = launcher.getBaseDir();
        // 09.12.2026: лише туди, куди справді пишеться і де лаунчер зможе перемкнутись (safeTarget); раніше під
        // «Контрольованим доступом» гігабайти копіювались, а запис нової теки в Документах не вдавався, і все відкочувалось
        File target = safeTarget(launcher);
        String why = badLetters ? SharedLocale.tr("datadir.badLetters", base.getAbsolutePath()) : null;
        if (target != null) {
            DataDirMoveUi.moveTo(owner, launcher, target, why);
            return;
        }

        String what = SharedLocale.tr("datadir.manual");
        JTextArea text = new JTextArea(why == null ? what : why + "\n\n" + what);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setEditable(false);
        text.setOpaque(false);
        text.setBorder(null);
        text.setFont(UIManager.getFont("Label.font"));
        text.setSize(new Dimension(460, 10));
        text.setPreferredSize(new Dimension(460, text.getPreferredSize().height));

        JOptionPane.showMessageDialog(owner, text, SharedLocale.tr("datadir.title"), JOptionPane.WARNING_MESSAGE);
    }
}
